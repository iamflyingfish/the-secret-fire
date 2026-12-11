package com.secretfire.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import com.secretfire.journal.EngineerJournalBrain;
import com.secretfire.journal.EngineerJournalData;
import com.secretfire.journal.JournalTelemetry;
import com.secretfire.network.AskEngineerJournalPayload;
import com.secretfire.network.CloseEngineerJournalPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Mühendisin Günlüğü (secretfire:engineer_journal):
 * Scorched leather-bound pocket journal (420x270 base, 82% responsive fit, crisp 1.0f native Minecraft font).
 * Uses Minecraft's native borderless EditBox for full Turkish/IME/cursor input directly on ruled parchment:
 * - 420ms horizontal 0°->180° cover-fold opening
 * - Auto-focused borderless EditBox (#281B12 ink, shadowless) + right-page full-area click focus
 * - 12px horizontal parchment ruling aligned cleanly beneath 12px text rows
 * - Submit (Enter) -> 950ms ink bleed absorption -> 1100ms silent pause -> 28ms/char Engineer reply
 */
public class EngineerJournalScreen extends Screen {
    private static final Identifier JOURNAL_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/gui/engineer_journal_sheet.png");
    private static final int TEX_W = 640;
    private static final int TEX_H = 320;
    private static final int COVER_U = 428;
    private static final int BASE_BOOK_W = 420;
    private static final int BASE_BOOK_H = 270;
    private static final int LINE_STEP = 12;

    private static final float COVER_OPEN_MS = 480.0f;
    private static final float PAGE_SWEEP_MS = 280.0f;
    private static final float INK_ABSORB_MS = 950.0f;
    private static final float SILENT_WAIT_MS = 1100.0f;
    private static final float SEEP_BLUR_MS = 180.0f;
    private static final long IDLE_GHOST_MS = 16_000L;

    private static final int INK_TITLE = 0xFF1A100A;
    private static final int INK_INPUT = 0xFF281B12;
    private static final int INK_BODY = 0xFF23160E;
    private static final int INK_FADED = 0xFF6B523A;
    private static final int INK_AMBER = 0xFF9A4D14;
    private static final int INK_CHARCOAL = 0x99382E26;

    private static final int PHASE_IDLE = 0;
    private static final int PHASE_ABSORB = 1;
    private static final int PHASE_SILENCE = 2;
    private static final long SILENCE_TIMEOUT_MS = 10_000L;
    private static final int PHASE_SEEP_REPLY = 3;

    /** Words inked in amber; one '|' separated list per language. */
    private static String[] highlightTerms() {
        return com.secretfire.text.Tx.s("secretfire.journalui.highlight_terms").split("\\|");
    }

    private final InteractionHand hand;
    private EngineerJournalData journalData;
    private JournalTelemetry telemetry;
    private final boolean tr;
    private String openingRelicQuote;

    // Responsive native-1.0f layout coordinates
    private int bookW = BASE_BOOK_W;
    private int bookH = BASE_BOOK_H;
    private int halfW = BASE_BOOK_W / 2;
    private int leftPos;
    private int topPos;
    private int leftColX;
    private int rightColX;
    private int pageColW;
    private int pageTopY;
    private int pageMaxTextY;
    private int rulingRows;
    private int topInputY;

    // Native borderless EditBox for right-page typing
    private EditBox inputBox;
    private String preservedDraft = "";
    private boolean wasInputAllowed = false;
    private boolean hintDismissed = false;
    private boolean updatingInputProgrammatically = false;

    // Fixed Left Page cursor & sweep
    private int leftPageIndex = 0;
    private long pageTurnAtNanos = 0L;
    private int pageTurnDir = 0;

    // Opening & interaction timers
    private long openedAtNanos = 0L;
    private boolean playedOpenRustle = false;
    private long lastFrameNanos = 0L;
    private long lastInteractionNanos = 0L;

    // Right Page 3-stage response state machine
    private int rightPhase = PHASE_IDLE;
    private long phaseStartNanos = 0L;
    private String absorbingText = "";
    private int absorbOriginY = 0;
    private EngineerJournalData.ArchiveEntry queuedReplyEntry = null;
    private boolean showingLiveReplyOnRight = false;

    private String rightReplyText = "";
    private String rightSketchId = "";
    private double[] charRevealMs = new double[0];
    private boolean typingFinished = true;
    private int lastSoundCharIndex = -1;
    private long lastQuillSoundNanos = 0L;

    // Environmental effects
    private float frostProgress = 0.0f;
    private long shakeStartNanos = 0L;
    private boolean closedSentToServer = false;

    public EngineerJournalScreen(
            InteractionHand hand,
            EngineerJournalData data,
            JournalTelemetry telemetry,
            String openingRelicQuote
    ) {
        super(Component.translatable("item.secretfire.engineer_journal"));
        this.hand = hand != null ? hand : InteractionHand.MAIN_HAND;
        this.journalData = data != null ? data : EngineerJournalData.EMPTY;
        this.telemetry = telemetry;
        this.tr = detectTurkishLocale();
        if (openingRelicQuote != null && openingRelicQuote.startsWith("__relic__:")) {
            String relicKey = openingRelicQuote.substring("__relic__:".length());
            this.openingRelicQuote = com.secretfire.text.Tx.resolve(EngineerJournalBrain.getRelicQuote(relicKey, this.tr));
        } else {
            this.openingRelicQuote = com.secretfire.text.Tx.resolve(openingRelicQuote != null ? openingRelicQuote : "");
        }

        int totalArchived = this.journalData.entries().size();
        int preCount = EngineerJournalBrain.getPreRecordedPages().size();
        this.leftPageIndex = totalArchived == 0 ? 0 : (Math.max(0, preCount - 1) + totalArchived);
    }

    private static boolean detectTurkishLocale() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.options != null && mc.options.languageCode != null) {
            return mc.options.languageCode.toLowerCase(Locale.ROOT).startsWith("tr");
        }
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    public void triggerSeismicShake() {
        this.shakeStartNanos = System.nanoTime();
    }

    public void onServerReply(
            EngineerJournalData.ArchiveEntry entry,
            EngineerJournalData updatedData,
            JournalTelemetry updatedTelemetry
    ) {
        this.journalData = updatedData != null ? updatedData : this.journalData;
        this.telemetry = updatedTelemetry != null ? updatedTelemetry : this.telemetry;
        this.queuedReplyEntry = entry;
        this.leftPageIndex = Mth.clamp(this.leftPageIndex, 0, getMaxLeftPageIndex());
    }

    public void onInterruptedByDamage() {
        this.closedSentToServer = true;
        super.onClose();
    }

    @Override
    protected void init() {
        super.init();
        if (this.inputBox != null) {
            this.preservedDraft = this.inputBox.getValue();
        }
        clearWidgets();

        long now = System.nanoTime();
        if (openedAtNanos == 0L) {
            openedAtNanos = now;
            lastInteractionNanos = now;
        }
        lastFrameNanos = now;

        int maxFitW = Math.max(296, Math.round(this.width * 0.82f));
        int maxFitH = Math.max(204, this.height - 20);
        if (maxFitW >= BASE_BOOK_W && maxFitH >= BASE_BOOK_H) {
            this.bookW = BASE_BOOK_W;
            this.bookH = BASE_BOOK_H;
        } else {
            float ratio = Math.min(maxFitW / (float) BASE_BOOK_W, maxFitH / (float) BASE_BOOK_H);
            this.bookW = Math.max(296, Math.round(BASE_BOOK_W * ratio));
            this.bookH = Math.max(204, Math.round(BASE_BOOK_H * ratio));
        }

        // Keep bookW even so spine splits symmetrically
        this.bookW &= ~1;
        this.halfW = this.bookW / 2;
        this.leftPos = (this.width - this.bookW) / 2;
        this.topPos = (this.height - this.bookH) / 2;

        this.leftColX = this.leftPos + 24;
        this.rightColX = this.leftPos + this.halfW + 14;
        this.pageColW = Math.max(104, this.halfW - 38);
        this.pageTopY = this.topPos + 22;
        this.pageMaxTextY = this.topPos + this.bookH - 34;
        this.rulingRows = Math.max(8, (this.pageMaxTextY - this.pageTopY) / LINE_STEP);

        // Top 2nd parchment line so long sentences sit naturally from the upper edge
        this.topInputY = this.pageTopY + LINE_STEP;

        this.inputBox = new EditBox(this.font, this.rightColX, this.topInputY, this.pageColW, 12,
                Component.literal(( com.secretfire.text.Tx.s("secretfire.journalui.t027") ))) {
            @Override
            public boolean keyPressed(KeyEvent event) {
                int key = event.key();
                if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                    if (!this.getValue().isBlank()) {
                        submitDraft();
                    }
                    return true;
                }
                return super.keyPressed(event);
            }
        };
        this.inputBox.setBordered(false);
        this.inputBox.setTextShadow(false);
        this.inputBox.setTextColor(INK_INPUT);
        this.inputBox.setTextColorUneditable(INK_FADED);
        this.inputBox.setMaxLength(160);
        this.inputBox.setCanLoseFocus(false);
        this.inputBox.setHint(Component.empty());
        this.updatingInputProgrammatically = true;
        this.inputBox.setValue(this.preservedDraft);
        this.updatingInputProgrammatically = false;

        this.inputBox.setResponder(text -> {
            if (updatingInputProgrammatically) {
                return;
            }
            recordUserActivity();
            this.preservedDraft = text;
            if (!text.isEmpty()) {
                this.hintDismissed = true;
                this.openingRelicQuote = "";
                if (this.showingLiveReplyOnRight) {
                    archiveActiveRightReplyBeforeDrafting();
                }
            }
        });

        this.addRenderableWidget(this.inputBox);
        syncInputBoxState(now);
    }

    private void focusInputBox() {
        if (this.inputBox != null && this.inputBox.visible && this.inputBox.active) {
            this.setFocused(this.inputBox);
            this.inputBox.setFocused(true);
        }
    }

    private int getMaxLeftPageIndex() {
        int entriesCount = journalData.entries().size();
        int archiveVisible = showingLiveReplyOnRight ? Math.max(0, entriesCount - 1) : entriesCount;
        int preCount = EngineerJournalBrain.getPreRecordedPages().size();
        return Math.max(0, preCount - 1) + archiveVisible;
    }

    private void recordUserActivity() {
        lastInteractionNanos = System.nanoTime();
    }

    private float getElapsedOpenMs(long now) {
        return Math.max(0.0f, (now - openedAtNanos) / 1_000_000.0f);
    }

    private float getPhaseElapsedMs(long now) {
        return Math.max(0.0f, (now - phaseStartNanos) / 1_000_000.0f);
    }

    private void submitDraft() {
        if (this.inputBox == null) {
            return;
        }
        submitQuestionText(this.inputBox.getValue().trim());
    }

    private void submitQuestionText(String question) {
        if (question == null || question.isBlank() || rightPhase == PHASE_ABSORB || rightPhase == PHASE_SILENCE) {
            return;
        }
        recordUserActivity();
        this.absorbingText = com.secretfire.text.Tx.resolve(question);
        this.absorbOriginY = this.inputBox != null ? this.inputBox.getY() : this.topInputY;

        if (this.inputBox != null) {
            this.updatingInputProgrammatically = true;
            this.inputBox.setValue("");
            this.updatingInputProgrammatically = false;
        }
        this.preservedDraft = "";

        this.rightReplyText = "";
        this.rightSketchId = "";
        this.openingRelicQuote = "";
        this.queuedReplyEntry = null;
        this.showingLiveReplyOnRight = false;
        this.hintDismissed = true;
        this.rightPhase = PHASE_ABSORB;
        this.phaseStartNanos = System.nanoTime();

        playSoundUI(SoundEvents.FIRE_EXTINGUISH, 0.10f, 1.66f);
        playSoundUI(SoundEvents.BOOK_PAGE_TURN, 0.28f, 1.12f);

        com.secretfire.client.ClientNet.send(new AskEngineerJournalPayload(this.hand, question, this.tr));
        syncInputBoxState(this.phaseStartNanos);
    }

    private void advancePhaseMachine(long now) {
        if (rightPhase == PHASE_ABSORB) {
            if (getPhaseElapsedMs(now) >= INK_ABSORB_MS) {
                this.absorbingText = "";
                this.rightPhase = PHASE_SILENCE;
                this.phaseStartNanos = now;
            }
        } else if (rightPhase == PHASE_SILENCE) {
            if (getPhaseElapsedMs(now) >= SILENT_WAIT_MS && queuedReplyEntry != null) {
                startSurfaceSeepReply(now);
            } else if (queuedReplyEntry == null && getPhaseElapsedMs(now) >= SILENCE_TIMEOUT_MS) {
                // No reply ever came (rate limit, lost packet, disconnect): unlock the input instead of
                // waiting in silence forever.
                this.rightPhase = PHASE_IDLE;
                this.phaseStartNanos = now;
                syncInputBoxState(now);
            }
        }
    }

    private void startSurfaceSeepReply(long now) {
        if (queuedReplyEntry == null) {
            rightPhase = PHASE_IDLE;
            return;
        }
        this.rightReplyText = com.secretfire.text.Tx.resolve(queuedReplyEntry.reply());
        this.rightSketchId = queuedReplyEntry.sketchId();
        this.queuedReplyEntry = null;
        this.showingLiveReplyOnRight = true;
        this.leftPageIndex = Mth.clamp(this.leftPageIndex, 0, getMaxLeftPageIndex());
        this.charRevealMs = buildTypeSchedule(this.rightReplyText);
        this.rightPhase = PHASE_SEEP_REPLY;
        this.phaseStartNanos = now;
        this.typingFinished = this.rightReplyText.isEmpty();
        this.lastSoundCharIndex = -1;
    }

    private static double[] buildTypeSchedule(String text) {
        int n = text != null ? text.length() : 0;
        double[] schedule = new double[n];
        double cursor = 0.0;
        for (int i = 0; i < n; i++) {
            schedule[i] = cursor;
            char c = text.charAt(i);
            if (c == '.' || c == ',' || c == '!' || c == '?' || c == ':' || c == '\n') {
                cursor += 240.0;
            } else {
                cursor += 28.0;
            }
        }
        return schedule;
    }

    private int computeRevealedCharCount(long now) {
        if (rightReplyText == null || rightReplyText.isEmpty()) {
            return 0;
        }
        if (typingFinished) {
            return rightReplyText.length();
        }
        double elapsedMs = getPhaseElapsedMs(now);
        int lo = 0;
        int hi = charRevealMs.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (charRevealMs[mid] <= elapsedMs) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        if (lo >= rightReplyText.length()) {
            typingFinished = true;
            lo = rightReplyText.length();
        }
        if (lo > lastSoundCharIndex && lo > 0) {
            char latest = rightReplyText.charAt(lo - 1);
            if (!Character.isWhitespace(latest)
                    && (lo - lastSoundCharIndex >= 2)
                    && (now - lastQuillSoundNanos) >= 65_000_000L) {
                lastSoundCharIndex = lo;
                lastQuillSoundNanos = now;
                float pitch = 1.44f + ((lo * 29) % 9) * 0.03f;
                playSoundUI(SoundEvents.CHISELED_BOOKSHELF_PICKUP, 0.07f, pitch);
            }
        }
        return lo;
    }

    private void turnLeftPage(int delta) {
        if (showingLiveReplyOnRight) {
            showingLiveReplyOnRight = false;
            rightReplyText = "";
            rightSketchId = "";
            rightPhase = PHASE_IDLE;
            typingFinished = true;
            queuedReplyEntry = null;
            syncInputBoxState(System.nanoTime());
        }
        int next = Mth.clamp(leftPageIndex + delta, 0, getMaxLeftPageIndex());
        if (next == leftPageIndex) {
            return;
        }
        recordUserActivity();
        leftPageIndex = next;
        pageTurnDir = delta;
        pageTurnAtNanos = System.nanoTime();
        playSoundUI(SoundEvents.BOOK_PAGE_TURN, 0.56f, delta > 0 ? 1.05f : 0.90f);
    }

    private void archiveActiveRightReplyBeforeDrafting() {
        if (showingLiveReplyOnRight) {
            showingLiveReplyOnRight = false;
            rightReplyText = "";
            rightSketchId = "";
            rightPhase = PHASE_IDLE;
            typingFinished = true;
            leftPageIndex = getMaxLeftPageIndex();
        }
    }

    private void syncInputBoxState(long now) {
        if (this.inputBox == null) {
            return;
        }
        float openMs = getElapsedOpenMs(now);
        boolean openReady = openMs >= COVER_OPEN_MS;
        boolean inputAllowed = openReady
                && rightPhase != PHASE_ABSORB
                && rightPhase != PHASE_SILENCE
                && (rightPhase != PHASE_SEEP_REPLY || typingFinished);

        this.inputBox.visible = inputAllowed;
        this.inputBox.active = inputAllowed;
        this.inputBox.setX(this.rightColX);
        this.inputBox.setWidth(this.pageColW);

        if (inputAllowed && !this.wasInputAllowed) {
            focusInputBox();
        }
        this.wasInputAllowed = inputAllowed;
    }

    @Override
    public void tick() {
        super.tick();
        long now = System.nanoTime();
        advancePhaseMachine(now);
        syncInputBoxState(now);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        // Subtle ambient dimmer only (never overwrite parchment with vanilla blurred menu tint)
        guiGraphics.fill(0, 0, this.width, this.height, 0x6E070608);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        advancePhaseMachine(now);

        float dtSec = lastFrameNanos == 0L ? 0.016f : Mth.clamp((now - lastFrameNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastFrameNanos = now;

        boolean freezing = isClientFreezing();
        float targetFrost = freezing ? 1.0f : 0.0f;
        float frostRate = 1.0f - (float) Math.exp(-dtSec * (freezing ? 0.65f : 2.2f));
        frostProgress = Mth.lerp(frostRate, frostProgress, targetFrost);

        float openMs = getElapsedOpenMs(now);
        if (!playedOpenRustle && openMs >= 90.0f) {
            playedOpenRustle = true;
            playSoundUI(SoundEvents.BOOK_PAGE_TURN, 0.42f, 1.02f);
        }

        int shakeX = 0;
        int shakeY = 0;
        if (shakeStartNanos != 0L) {
            float shakeMs = (now - shakeStartNanos) / 1_000_000.0f;
            if (shakeMs < 360.0f) {
                float decay = 1.0f - (shakeMs / 360.0f);
                shakeX = Math.round((float) Math.sin(shakeMs * 0.14f) * 4.0f * decay);
                shakeY = Math.round((float) Math.cos(shakeMs * 0.19f) * 2.5f * decay);
            } else {
                shakeStartNanos = 0L;
            }
        }

        int bx = this.leftPos + shakeX;
        int by = this.topPos + shakeY;

        if (openMs < COVER_OPEN_MS) {
            syncInputBoxState(now);
            renderCoverFlipOpening(guiGraphics, bx, by, openMs / COVER_OPEN_MS);
            super.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
            return;
        }

        syncInputBoxState(now);
        float revealAlpha = Mth.clamp((openMs - COVER_OPEN_MS + 70.0f) / 140.0f, 0.25f, 1.0f);
        renderOpenPocketJournal(guiGraphics, bx, by, now, mouseX, mouseY, revealAlpha);

        // Render native borderless EditBox cleanly on top of ruled parchment at 1.0f native scale
        if (this.inputBox != null && this.inputBox.visible) {
            this.inputBox.setX(this.rightColX + shakeX);
            int curInputY = this.inputBox.getY();
            if (curInputY < this.pageTopY || curInputY > this.pageMaxTextY - LINE_STEP) {
                this.inputBox.setY(this.topInputY);
            }
        }
        super.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);

        if (isOverLeftPrevCurl(mouseX, mouseY) || isOverLeftNextCurl(mouseX, mouseY) || getHoveredMarginaliaIndex(mouseX, mouseY) >= 0) {
            guiGraphics.requestCursor(CursorTypes.POINTING_HAND);
        }
    }

    /**
     * Tactile 3-stage opening: (1) anticipation lift + clasp unlatch & thermal seal flash,
     * (2) weighted 3D cover hinge swing with bevel thickness & sweeping parchment shadow,
     * (3) spine crease settle into ruled open spread.
     */
    private void renderCoverFlipOpening(GuiGraphicsExtractor g, int bx, int by, float rawT) {
        float clamped = Mth.clamp(rawT, 0.0f, 1.0f);
        float claspPhase = Mth.clamp(clamped / 0.24f, 0.0f, 1.0f);
        float swingPhase = Mth.clamp((clamped - 0.24f) / 0.76f, 0.0f, 1.0f);

        float settle = easeOutBack(claspPhase);
        float liftY = (1.0f - Mth.clamp(claspPhase, 0.0f, 1.0f)) * 11.0f;
        float coverScale = Mth.lerp(settle, 0.84f, 1.0f);
        float spineX = bx + halfW;

        if (swingPhase <= 0.001f) {
            // Closed notebook centered smoothly over its desk shadow with brass clasp sliding open
            g.pose().pushMatrix();
            g.pose().translate(bx + halfW * 0.5f + halfW * 0.5f, by + bookH * 0.5f + liftY);
            g.pose().scale(coverScale, coverScale);
            g.pose().translate(-halfW * 0.5f, -bookH * 0.5f);

            g.fill(6, 7, halfW + 10, bookH + 9, withAlpha(0x52000000, claspPhase));
            g.fill(halfW - 1, 7, halfW + 6, bookH - 7, withAlpha(0xFFD6C39B, claspPhase));
            for (int row = 9; row < bookH - 9; row += 4) {
                g.fill(halfW, row, halfW + 5, row + 1, withAlpha(0xFFAE976E, claspPhase));
            }
            drawLeatherHalf(g, 0, 0, halfW, false, 1.0f);
            float ignite = (float) Math.sin(claspPhase * Math.PI);
            drawCoverAmberSeal(g, halfW / 2 + 2, bookH / 2, 0.25f + 0.75f * ignite);

            int claspSlide = Math.round(easeOutCubic(claspPhase) * 10.0f);
            int claspAlpha = Mth.clamp(Math.round((1.0f - claspPhase * 0.85f) * 255.0f), 0, 255);
            g.fill(halfW - 8 + claspSlide, bookH / 2 - 11, halfW + 8 + claspSlide, bookH / 2 + 11, (claspAlpha << 24) | 0xB8823A);
            g.fill(halfW - 4 + claspSlide, bookH / 2 - 4, halfW + 4 + claspSlide, bookH / 2 + 4, (claspAlpha << 24) | 0xF5CB72);
            g.pose().popMatrix();
            return;
        }

        float p = easeInOutCubic(swingPhase);
        double angle = p * Math.PI;
        double cosA = Math.cos(angle);
        double sinA = Math.sin(angle);

        // Reveal settled right parchment base beneath the swinging cover
        g.fill(bx + halfW + 4, by + 5, bx + bookW + 5, by + bookH + 5, withAlpha(0x4E000000, Math.min(1.0f, p * 2.2f)));
        g.blit(
                RenderPipelines.GUI_TEXTURED,
                JOURNAL_TEX,
                bx + halfW,
                by,
                (float) (BASE_BOOK_W / 2),
                0.0f,
                halfW,
                bookH,
                BASE_BOOK_W / 2,
                BASE_BOOK_H,
                TEX_W,
                TEX_H,
                0xFFFFFFFF
        );
        renderRulingLines(g, bx + halfW + 14, by + 22 + 10, pageColW, rulingRows);

        if (p > 0.50f) {
            float leftA = Mth.clamp((p - 0.50f) * 2.0f, 0.0f, 1.0f);
            g.fill(bx + 4, by + 5, bx + halfW, by + bookH + 5, withAlpha(0x46000000, leftA));
            g.blit(
                    RenderPipelines.GUI_TEXTURED,
                    JOURNAL_TEX,
                    bx,
                    by,
                    0.0f,
                    0.0f,
                    halfW,
                    bookH,
                    BASE_BOOK_W / 2,
                    BASE_BOOK_H,
                    TEX_W,
                    TEX_H,
                    0xFFFFFFFF
            );
            renderRulingLines(g, bx + 24, by + 22 + 10, pageColW, rulingRows);
        }

        if (cosA >= 0.0) {
            int shadowW = Math.max(6, Math.round((halfW - 14) * (float) cosA));
            g.fill(bx + halfW, by + 10, Math.min(bx + bookW - 10, bx + halfW + shadowW), by + bookH - 10,
                    withAlpha(0x70120B07, (float) (0.58 * (1.0 - swingPhase * 0.65))));

            float wingScale = Math.max(0.03f, (float) cosA);
            g.pose().pushMatrix();
            g.pose().translate(spineX, (float) by);
            g.pose().scale(wingScale, 1.0f);
            g.fill(3, 5, halfW + 5, bookH + 5, 0x4A000000);
            drawLeatherHalf(g, 0, 0, halfW, false, 1.0f);
            drawCoverAmberSeal(g, halfW / 2 + 2, bookH / 2, (float) (0.35 + 0.55 * sinA));
            g.pose().popMatrix();

            // 3D beveled leather lip thickness moving along the front edge
            int edgeX = Math.round(spineX + halfW * wingScale);
            int thick = Math.max(2, Math.round(5.0f * (float) sinA));
            g.fill(edgeX, by + 2, edgeX + thick, by + bookH - 2, 0xFF3E2B1E);
            g.fill(edgeX + thick - 1, by + 3, edgeX + thick, by + bookH - 3, 0xFFC59348);
        } else {
            float openLeft = (float) (-cosA);
            float wingScale = Math.max(0.03f, openLeft);
            float revealFade = Mth.clamp((p - 0.5f) * 2.0f, 0.0f, 1.0f);
            g.pose().pushMatrix();
            g.pose().translate(spineX, (float) by);
            g.pose().scale(wingScale, 1.0f);
            drawLeatherHalf(g, -halfW, 0, halfW, true, 1.0f);
            g.fill(-halfW + 10, 10, 0, bookH - 10, withAlpha(0xFFDFCA9F, 0.35f + 0.65f * revealFade));
            g.pose().popMatrix();

            if (openLeft < 0.96f) {
                int creaseW = Math.max(4, Math.round(28.0f * (1.0f - openLeft)));
                g.fill(bx + halfW - creaseW, by + 12, bx + halfW, by + bookH - 12,
                        withAlpha(0x88140C07, (1.0f - openLeft) * 0.45f));
            }
        }
    }

    private void renderOpenPocketJournal(GuiGraphicsExtractor g, int bx, int by, long now, int mouseX, int mouseY, float revealAlpha) {
        // Soft shadow underneath diary
        g.fill(bx + 4, by + 5, bx + bookW + 5, by + bookH + 5, 0x4E000000);

        // Textured charred leather binding, page fore-edges, aged sepia parchment & stitched spine
        g.blit(
                RenderPipelines.GUI_TEXTURED,
                JOURNAL_TEX,
                bx,
                by,
                0.0f,
                0.0f,
                bookW,
                bookH,
                BASE_BOOK_W,
                BASE_BOOK_H,
                TEX_W,
                TEX_H,
                0xFFFFFFFF
        );

        // Horizontal 12px notebook ruling lines placed neatly below each 12px text row (baseline + 10)
        int lCol = bx + 24;
        int rCol = bx + halfW + 14;
        int topRowY = by + 22;
        renderRulingLines(g, lCol, topRowY + 10, pageColW, rulingRows);
        renderRulingLines(g, rCol, topRowY + 10, pageColW, rulingRows);

        // Fixed Left Page (Past logs & archived replies)
        renderFixedLeftPage(g, bx, by, lCol, topRowY, revealAlpha);

        // 280ms 3D curved cylindrical page-turn sweep across Left Page
        if (pageTurnAtNanos != 0L) {
            float sweepMs = (now - pageTurnAtNanos) / 1_000_000.0f;
            if (sweepMs < PAGE_SWEEP_MS) {
                float sp = easeInOutCubic(Mth.clamp(sweepMs / PAGE_SWEEP_MS, 0.0f, 1.0f));
                float theta = sp * Mth.PI;
                float sinT = Mth.sin(theta);
                float cosT = Mth.cos(theta);
                int spineX = bx + halfW - 4;
                int outerSpan = halfW - 18;
                float sweepPos = pageTurnDir > 0 ? (1.0f - sp) : sp;
                int tipX = spineX - Math.round(sweepPos * outerSpan);
                int leafW = Math.max(8, Math.round(14.0f + sinT * 18.0f));
                int lx0 = Math.max(bx + 12, tipX - leafW / 2);
                int lx1 = Math.min(spineX + 2, tipX + leafW / 2);
                int archLift = Math.round(sinT * 4.0f);

                g.fill(Math.max(bx + 12, lx0 - 5), by + 13, Math.min(spineX + 2, lx1 + 4), by + bookH - 12,
                        withAlpha(0x4C26180E, sinT));
                g.fill(lx0, by + 12 - archLift, lx1, by + bookH - 12 - archLift,
                        withAlpha(cosT >= 0.0f ? 0xFFE5D2A9 : 0xFFD9C396, 0.88f * Math.max(0.25f, sinT)));
                int highlightX = Mth.clamp(tipX, lx0 + 1, Math.max(lx0 + 1, lx1 - 2));
                g.fill(highlightX, by + 12 - archLift, highlightX + 2, by + bookH - 12 - archLift,
                        withAlpha(0xFFFFF6DC, 0.72f * sinT));
                g.fill(lx0, by + 12 - archLift, lx0 + 1, by + bookH - 12 - archLift,
                        withAlpha(0xFF7B5B3B, 0.65f * sinT));
            } else {
                pageTurnAtNanos = 0L;
            }
        }

        // Bottom-corner page-turn curls placed strictly outside text area
        renderLeftCornerCurls(g, bx, by, mouseX, mouseY);

        // Fixed Right Page (Native EditBox input, 3-stage bleed, response, margin doodles)
        renderFixedRightPage(g, bx, by, rCol, topRowY, now, mouseX, mouseY);

        // -225°C Dead Earth corner frost crystals
        if (frostProgress > 0.02f) {
            renderCornerFrostCrystals(g, bx, by, frostProgress);
        }
    }

    private void drawLeatherHalf(GuiGraphicsExtractor g, int x, int y, int w, boolean leftSide, float alpha) {
        g.blit(
                RenderPipelines.GUI_TEXTURED,
                JOURNAL_TEX,
                x,
                y,
                (float) COVER_U,
                0.0f,
                w,
                bookH,
                BASE_BOOK_W / 2,
                BASE_BOOK_H,
                TEX_W,
                TEX_H,
                withAlpha(0xFFFFFFFF, alpha)
        );
    }

    private void drawCoverAmberSeal(GuiGraphicsExtractor g, int cx, int cy, float glow) {
        int r = 15;
        int stage = journalData.visualStage();
        int ring = stage == 2 ? 0xFFA66424 : (stage == 1 ? 0xFF7D4822 : 0xFF4A4240);
        int fill = stage == 2
                ? blendColor(0xFFD97820, 0xFFFFC954, glow)
                : (stage == 1 ? blendColor(0xFF9C541C, 0xFFE59E3A, glow) : 0xFF635D5A);
        for (int dy = -r; dy <= r; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                int d2 = dx * dx + dy * dy;
                if (d2 <= r * r && d2 >= (r - 2) * (r - 2)) {
                    g.fill(cx + dx, cy + dy, cx + dx + 1, cy + dy + 1, ring);
                } else if (d2 < (r - 2) * (r - 2)) {
                    g.fill(cx + dx, cy + dy, cx + dx + 1, cy + dy + 1, withAlpha(fill, 0.55f + 0.35f * glow));
                }
            }
        }
    }

    private static void renderRulingLines(GuiGraphicsExtractor g, int px, int firstRuleY, int w, int count) {
        for (int i = 0; i < count; i++) {
            int ly = firstRuleY + i * LINE_STEP;
            g.fill(px, ly, px + w, ly + 1, 0x207C6242);
        }
    }

    private void renderFixedLeftPage(GuiGraphicsExtractor g, int bx, int by, int lCol, int topRowY, float revealAlpha) {
        List<EngineerJournalBrain.PreRecordedPage> pre = EngineerJournalBrain.getPreRecordedPages();
        int maxBottom = by + bookH - 36;
        int titleColA = withAlpha(INK_TITLE, revealAlpha);
        int amberColA = withAlpha(INK_AMBER, revealAlpha);
        int bodyColA = withAlpha(INK_BODY, revealAlpha);

        if (leftPageIndex < pre.size()) {
            EngineerJournalBrain.PreRecordedPage page = pre.get(leftPageIndex);
            g.text(font, com.secretfire.text.Tx.c(page.dayHeader()), lCol, topRowY, titleColA, false);
            g.text(font, com.secretfire.text.Tx.c(page.subtitle()), lCol, topRowY + LINE_STEP, amberColA, false);

            int textMax = page.sketchId().isEmpty() ? maxBottom : (maxBottom - 44);
            int endY = drawWrappedParchmentText(
                    g, com.secretfire.text.Tx.resolve(page.body()), lCol, topRowY + LINE_STEP * 2, pageColW, textMax, bodyColA, LINE_STEP, false, 0.0
            );
            if (!page.sketchId().isEmpty() && revealAlpha > 0.35f) {
                int sketchY = Math.min(maxBottom - 36, endY + 6);
                renderFramelessCharcoalDoodle(g, lCol + 4, sketchY, page.sketchId());
            }
        } else {
            int archiveIdx = leftPageIndex - pre.size();
            if (archiveIdx >= 0 && archiveIdx < journalData.entries().size()) {
                EngineerJournalData.ArchiveEntry entry = journalData.entries().get(archiveIdx);
                boolean isDeathEntry = "SKETCH_LAST_FALL".equals(entry.sketchId())
                        || com.secretfire.text.Tx.s("secretfire.journalui.t028").equals(com.secretfire.text.Tx.resolve(entry.question()))
                        || com.secretfire.text.Tx.s("secretfire.journalui.t029").equals(com.secretfire.text.Tx.resolve(entry.question()));
                int titleCol = withAlpha(isDeathEntry ? 0xFF6E1E1A : INK_FADED, revealAlpha);
                int bodyCol = withAlpha(isDeathEntry ? 0xFF6E1E1A : INK_BODY, revealAlpha);
                int y = topRowY;
                if (entry.relicQuote() != null && !entry.relicQuote().isEmpty()) {
                    y = drawWrappedParchmentText(
                            g, com.secretfire.text.Tx.resolve(entry.relicQuote()), lCol, y, pageColW, y + LINE_STEP * 3, amberColA, LINE_STEP, false, 0.0
                    );
                }
                y = drawWrappedParchmentText(
                        g, com.secretfire.text.Tx.resolve(entry.question()), lCol, y, pageColW, y + LINE_STEP * 3, titleCol, LINE_STEP, false, 0.0
                );
                y = alignDownToRow(topRowY, y);

                int textMax = (entry.sketchId() == null || entry.sketchId().isEmpty()) ? maxBottom : (maxBottom - 44);
                int endY = drawWrappedParchmentText(
                        g, com.secretfire.text.Tx.resolve(entry.reply()), lCol, y, pageColW, textMax, bodyCol, LINE_STEP, false, 0.0
                );
                if (entry.sketchId() != null && !entry.sketchId().isEmpty() && revealAlpha > 0.35f) {
                    int sketchY = Math.min(maxBottom - 36, endY + 6);
                    renderFramelessCharcoalDoodle(g, lCol + 4, sketchY, entry.sketchId());
                }
            }
        }

        // Crisp 1.0f page index centered strictly in bottom footer strip below text
        int maxLeft = getMaxLeftPageIndex();
        String pg = (leftPageIndex + 1) + " / " + (maxLeft + 1);
        int pw = font.width(pg);
        g.text(font, Component.literal(pg), lCol + (pageColW - pw) / 2, by + bookH - 22, withAlpha(INK_FADED, revealAlpha), false);
    }

    private void renderLeftCornerCurls(GuiGraphicsExtractor g, int bx, int by, int mx, int my) {
        int maxLeft = getMaxLeftPageIndex();
        if (leftPageIndex > 0) {
            drawDogEarCurl(g, bx + 12, by + bookH - 12, false, isOverLeftPrevCurl(mx, my));
        }
        if (leftPageIndex < maxLeft) {
            drawDogEarCurl(g, bx + halfW - 11, by + bookH - 12, true, isOverLeftNextCurl(mx, my));
        }
    }

    private static void drawDogEarCurl(GuiGraphicsExtractor g, int cornerX, int bottomY, boolean rightCorner, boolean hover) {
        int foldCol = hover ? 0xFFE9D8B4 : 0xFFCDB588;
        int shadowCol = hover ? 0x606E5034 : 0x4558402A;
        int s = hover ? 10 : 8;
        for (int row = 0; row < s; row++) {
            int span = s - row;
            int y = bottomY - s + row;
            if (rightCorner) {
                g.fill(cornerX - span, y, cornerX, y + 1, foldCol);
                g.fill(cornerX - span - 1, y, cornerX - span, y + 1, shadowCol);
            } else {
                g.fill(cornerX, y, cornerX + span, y + 1, foldCol);
                g.fill(cornerX + span, y, cornerX + span + 1, y + 1, shadowCol);
            }
        }
    }

    private boolean isOverLeftPrevCurl(double mx, double my) {
        return leftPageIndex > 0
                && mx >= leftPos + 8 && mx <= leftPos + 30
                && my >= topPos + bookH - 28 && my <= topPos + bookH - 6;
    }

    private boolean isOverLeftNextCurl(double mx, double my) {
        return leftPageIndex < getMaxLeftPageIndex()
                && mx >= leftPos + halfW - 30 && mx <= leftPos + halfW - 6
                && my >= topPos + bookH - 28 && my <= topPos + bookH - 6;
    }

    private void renderFixedRightPage(GuiGraphicsExtractor g, int bx, int by, int rCol, int topRowY, long now, int mouseX, int mouseY) {
        int maxBottom = by + bookH - 36;

        if (rightPhase == PHASE_ABSORB) {
            renderInkBleedAbsorption(g, rCol, now);
            return;
        }
        if (rightPhase == PHASE_SILENCE) {
            float sp = Mth.clamp(getPhaseElapsedMs(now) / SILENT_WAIT_MS, 0.0f, 1.0f);
            float pulse = (float) Math.sin(sp * Math.PI);
            g.fill(rCol + 26, by + 94, rCol + pageColW - 26, by + 138, withAlpha(0x28E28A26, pulse));
            g.fill(rCol + 46, by + 106, rCol + pageColW - 46, by + 126, withAlpha(0x20FFBA48, pulse));
            return;
        }
        if (rightPhase == PHASE_SEEP_REPLY && !rightReplyText.isEmpty()) {
            double elapsedMs = getPhaseElapsedMs(now);
            int replyMaxBottom = rightSketchId.isEmpty() ? (maxBottom - LINE_STEP * 2) : (maxBottom - 54);
            int endY = drawWrappedParchmentText(
                    g, rightReplyText, rCol, topRowY, pageColW, replyMaxBottom, INK_BODY, LINE_STEP, true, elapsedMs
            );
            int afterBlockY = alignDownToRow(topRowY, endY);
            if (!rightSketchId.isEmpty() && typingFinished) {
                renderFramelessCharcoalDoodle(g, rCol + 4, afterBlockY + 2, rightSketchId);
                afterBlockY = alignDownToRow(topRowY, afterBlockY + 40);
            }
            if (typingFinished && this.inputBox != null) {
                int followY = Mth.clamp(afterBlockY + LINE_STEP, topRowY, maxBottom - LINE_STEP);
                this.inputBox.setY(followY);
            }
            return;
        }

        // Idle state on Right Page: place EditBox cleanly on upper 2nd line
        if (this.inputBox != null) {
            this.inputBox.setY(this.topInputY);
        }

        String currentVal = this.inputBox != null ? this.inputBox.getValue() : "";
        if (currentVal.isEmpty()) {
            if (!hintDismissed) {
                String hint = ( com.secretfire.text.Tx.s("secretfire.journalui.t030") );
                g.text(font, Component.literal(hint), rCol, this.topInputY, 0x725E4732, false);
            }

            int noteStartY = this.topInputY + LINE_STEP * 3;
            if (openingRelicQuote != null && !openingRelicQuote.isEmpty()) {
                drawWrappedParchmentText(
                        g, openingRelicQuote, rCol, noteStartY, pageColW, maxBottom - 26, INK_AMBER, LINE_STEP, false, 0.0
                );
            } else {
                long idleMs = (now - lastInteractionNanos) / 1_000_000L;
                if (idleMs >= IDLE_GHOST_MS) {
                    int rotIdx = (int) ((idleMs - IDLE_GHOST_MS) / 7000L);
                    String ghostLine = com.secretfire.text.Tx.resolve(EngineerJournalBrain.getIdleGhostLine(rotIdx, telemetry, tr));
                    float fadeIn = Mth.clamp((idleMs - IDLE_GHOST_MS) / 1200.0f, 0.0f, 1.0f);
                    float breath = 0.32f + 0.24f * (float) Math.sin((idleMs / 1000.0) * 2.1);
                    int tremX = Math.round((float) Math.sin(now / 180_000_000.0) * 0.5f);
                    drawWrappedParchmentText(
                            g,
                            ghostLine,
                            rCol + tremX,
                            noteStartY,
                            pageColW,
                            maxBottom - 26,
                            withAlpha(0xFF422F1F, fadeIn * breath),
                            LINE_STEP,
                            false,
                            0.0
                    );
                }
            }
            renderQuickLoreMarginalia(g, bx, by, rCol, mouseX, mouseY);
        }
    }

    private String[] getMarginaliaTopics() {
        return ( new String[]{com.secretfire.text.Tx.s("secretfire.journalui.t031"), com.secretfire.text.Tx.s("secretfire.journalui.t032"), com.secretfire.text.Tx.s("secretfire.journalui.t033"), com.secretfire.text.Tx.s("secretfire.journalui.t034")}
                );
    }

    private void renderQuickLoreMarginalia(GuiGraphicsExtractor g, int bx, int by, int rCol, int mouseX, int mouseY) {
        String[] topics = getMarginaliaTopics();
        int rowY = by + bookH - 27;
        int curX = rCol;
        int hoveredIdx = getHoveredMarginaliaIndex(mouseX, mouseY);
        for (int i = 0; i < topics.length; i++) {
            String chip = "[" + topics[i] + "]";
            int cw = font.width(chip);
            if (curX + cw > bx + bookW - 14) {
                break;
            }
            boolean hov = (i == hoveredIdx);
            g.text(font, Component.literal(chip), curX, rowY, hov ? INK_AMBER : 0x8A5D442C, false);
            if (hov) {
                g.fill(curX, rowY + 9, curX + cw, rowY + 10, 0x809A4D14);
            }
            curX += cw + 5;
        }
    }

    private int getHoveredMarginaliaIndex(double mx, double my) {
        if (this.inputBox == null || !this.inputBox.visible || !this.inputBox.getValue().isEmpty()) {
            return -1;
        }
        int rowY = this.topPos + this.bookH - 27;
        if (my < rowY - 2 || my > rowY + 11) {
            return -1;
        }
        String[] topics = getMarginaliaTopics();
        int curX = this.rightColX;
        for (int i = 0; i < topics.length; i++) {
            int cw = font.width("[" + topics[i] + "]");
            if (curX + cw > this.leftPos + this.bookW - 14) {
                break;
            }
            if (mx >= curX - 1 && mx <= curX + cw + 1) {
                return i;
            }
            curX += cw + 5;
        }
        return -1;
    }

    private void renderInkBleedAbsorption(GuiGraphicsExtractor g, int rCol, long now) {
        if (absorbingText.isEmpty()) {
            return;
        }
        float p = Mth.clamp(getPhaseElapsedMs(now) / INK_ABSORB_MS, 0.0f, 1.0f);
        List<LineSlice> lines = wrapWithIndices(absorbingText, pageColW - 4);
        int totalChars = Math.max(1, absorbingText.length());
        int startY = this.absorbOriginY > 0 ? this.absorbOriginY : this.topInputY;
        int curY = startY;

        int maxLines = Math.min(lines.size(), Math.max(1, (this.pageMaxTextY - startY) / LINE_STEP));
        for (int li = 0; li < maxLines; li++) {
            LineSlice slice = lines.get(li);
            int curX = rCol;
            for (int idx = slice.start(); idx < slice.end(); idx++) {
                float charStart = (idx / (float) totalChars) * 0.48f;
                float ct = Mth.clamp((p - charStart) / 0.52f, 0.0f, 1.0f);
                float alpha = 1.0f - easeOutCubic(ct);
                String ch = absorbingText.substring(idx, idx + 1);
                if (alpha > 0.02f) {
                    int sinkY = Math.round(ct * 1.6f);
                    float bleedAlpha = (float) Math.sin(ct * Math.PI) * 0.35f;
                    if (bleedAlpha > 0.02f) {
                        g.text(font, Component.literal(ch), curX - 1, curY + sinkY, withAlpha(0xFF4D2B14, bleedAlpha), false);
                        g.text(font, Component.literal(ch), curX + 1, curY + sinkY + 1, withAlpha(0xFF4D2B14, bleedAlpha), false);
                    }
                    g.text(font, Component.literal(ch), curX, curY + sinkY, withAlpha(INK_INPUT, alpha), false);
                }
                curX += font.width(ch);
            }
            curY += LINE_STEP;
        }
    }

    private int drawWrappedParchmentText(
            GuiGraphicsExtractor g,
            String text,
            int x,
            int y,
            int width,
            int maxBottom,
            int baseInk,
            int lineHeight,
            boolean seepTypewriter,
            double elapsedMs
    ) {
        if (text == null || text.isEmpty()) {
            return y;
        }
        int visibleCount = seepTypewriter ? computeRevealedCharCount(System.nanoTime()) : text.length();
        boolean[] underlineMask = computeUnderlineMask(text);
        List<LineSlice> lines = wrapWithIndices(text, width);

        int cursorY = y;
        for (LineSlice slice : lines) {
            if (cursorY + 9 > maxBottom) {
                break;
            }
            if (seepTypewriter && slice.start() >= visibleCount) {
                break;
            }
            int visibleEnd = seepTypewriter ? Math.min(slice.end(), visibleCount) : slice.end();
            int curX = x;

            for (int idx = slice.start(); idx < visibleEnd; idx++) {
                if (text.startsWith("[is lekesi]", idx) || text.startsWith("[soot stain]", idx)) {
                    int tokLen = text.startsWith("[is lekesi]", idx) ? 11 : 12;
                    g.fill(curX, cursorY + 1, curX + 30, cursorY + 8, 0xCC241C18);
                    g.fill(curX + 2, cursorY, curX + 27, cursorY + 9, 0x80362B25);
                    curX += 32;
                    idx += tokLen - 1;
                    continue;
                }

                String ch = text.substring(idx, idx + 1);
                int cw = font.width(ch);
                int charColor = baseInk;

                if (seepTypewriter && idx < charRevealMs.length) {
                    double ageMs = Math.max(0.0, elapsedMs - charRevealMs[idx]);
                    if (ageMs < SEEP_BLUR_MS) {
                        float t = (float) (ageMs / SEEP_BLUR_MS);
                        float stainAlpha = (1.0f - t) * 0.42f;
                        int stainCol = withAlpha(0xFF7D451B, stainAlpha);
                        g.text(font, Component.literal(ch), curX - 1, cursorY, stainCol, false);
                        g.text(font, Component.literal(ch), curX + 1, cursorY + 1, stainCol, false);
                        charColor = blendColor(withAlpha(0xFF8C5420, 0.28f), baseInk, easeOutCubic(t));
                    }
                }

                g.text(font, Component.literal(ch), curX, cursorY, charColor, false);
                if (underlineMask[idx] && cw > 0 && (!seepTypewriter || idx + 4 < visibleCount)) {
                    int wave = ((idx / 2) % 2 == 0) ? 0 : 1;
                    g.fill(curX, cursorY + 8 + wave, curX + cw, cursorY + 9 + wave, 0x7A3D3228);
                }
                curX += cw;
            }
            cursorY += lineHeight;
        }
        return cursorY;
    }

    private void renderFramelessCharcoalDoodle(GuiGraphicsExtractor g, int x, int y, String sketchId) {
        sketchId = EngineerJournalData.ArchiveEntry.normalizeLegacySketchId(sketchId);
        if (sketchId.isEmpty()) {
            return;
        }
        if (sketchId.startsWith("SKETCH_ORIGIN_COMPASS")) {
            int sector = 0;
            int us = sketchId.lastIndexOf('_');
            if (us >= 0 && us + 1 < sketchId.length()) {
                try {
                    sector = Math.floorMod(Integer.parseInt(sketchId.substring(us + 1)), 8);
                } catch (NumberFormatException ignored) {
                }
            }
            int cx = x + 15;
            int cy = y + 16;
            drawCharcoalCircle(g, cx, cy, 11);
            // Tiny North cardinal notch at ring top
            drawCharcoalStroke(g, cx, cy - 13, cx, cy - 11);
            // Directional arrow toward (0, 0) using standard MC North=-Z(up), East=+X(right)
            double rad = Math.toRadians(sector * 45.0);
            double ux = Math.sin(rad);
            double uy = -Math.cos(rad);
            int tipX = cx + (int) Math.round(ux * 9.0);
            int tipY = cy + (int) Math.round(uy * 9.0);
            int tailX = cx - (int) Math.round(ux * 5.0);
            int tailY = cy - (int) Math.round(uy * 5.0);
            drawCharcoalDiagonalLine(g, tailX, tailY, tipX, tipY);
            // Ember dot on arrowhead pointing toward Main Hearth (0, 0)
            g.fill(tipX - 1, tipY - 1, tipX + 2, tipY + 2, 0xCC9A4D14);
            g.text(font, Component.literal(( com.secretfire.text.Tx.s("secretfire.journalui.t035") )), x + 33, y + 12, 0x99382E26, false);
            return;
        }
        switch (sketchId) {
            case "SKETCH_LAST_FALL" -> {
                int cx = x + 14;
                int cy = y + 15;
                int crimson = 0xCC6E1E1A;
                for (int i = -6; i <= 6; i++) {
                    g.fill(cx + i, cy + i, cx + i + 2, cy + i + 2, crimson);
                    g.fill(cx + i, cy - i, cx + i + 2, cy - i + 2, crimson);
                }
                g.text(font, Component.literal(( com.secretfire.text.Tx.s("secretfire.journalui.t036") )), x + 30, y + 11, 0xCC6E1E1A, false);
            }
            case "SKETCH_CALDERA_SHAFT" -> {
                drawCharcoalStroke(g, x + 6, y, x + 6, y + 32);
                drawCharcoalStroke(g, x + 22, y, x + 22, y + 32);
                for (int r = 0; r < 3; r++) {
                    drawCharcoalStroke(g, x + 8, y + 6 + r * 9, x + 20, y + 6 + r * 9);
                }
                drawCharcoalStroke(g, x + 23, y + 16, x + 33, y + 16);
                drawCharcoalStroke(g, x + 23, y + 25, x + 33, y + 25);
                g.text(font, Component.literal(com.secretfire.text.Tx.s("secretfire.journalui.t037")), x + 38, y + 6, 0x99382E26, false);
                g.text(font, Component.literal(( com.secretfire.text.Tx.s("secretfire.journalui.t038") )), x + 38, y + 18, 0x805C4634, false);
            }
            case "SKETCH_CRUSTACEAN_CHAIN" -> {
                drawCharcoalCircle(g, x + 14, y + 14, 9);
                drawCharcoalStroke(g, x + 27, y + 14, x + 42, y + 14);
                g.fill(x + 39, y + 12, x + 42, y + 13, INK_CHARCOAL);
                g.fill(x + 39, y + 15, x + 42, y + 16, INK_CHARCOAL);
                drawCharcoalCircle(g, x + 56, y + 14, 6);
                g.fill(x + 54, y + 12, x + 58, y + 16, 0x80A8541A);
                g.text(font, Component.literal(( com.secretfire.text.Tx.s("secretfire.journalui.t039") )), x + 70, y + 10, 0x99382E26, false);
            }
            case "SKETCH_SMITH_VIGIL" -> {
                drawCharcoalCircle(g, x + 14, y + 15, 10);
                g.fill(x + 13, y + 14, x + 16, y + 17, 0x889C4B16);
                g.text(font, Component.literal(( com.secretfire.text.Tx.s("secretfire.journalui.t040") )), x + 30, y + 11, 0x99382E26, false);
            }
            case "SKETCH_SEISMIC_STEALTH" -> {
                drawCharcoalCircle(g, x + 14, y + 15, 5);
                drawCharcoalCircle(g, x + 14, y + 15, 11);
                g.text(font, Component.literal(( com.secretfire.text.Tx.s("secretfire.journalui.t041") )), x + 32, y + 11, 0x99382E26, false);
            }
            case "SKETCH_THERMAL_SURVIVAL" -> {
                drawCharcoalCircle(g, x + 14, y + 15, 9);
                g.fill(x + 13, y + 14, x + 16, y + 17, 0x99B5621E);
                g.text(font, Component.literal(( com.secretfire.text.Tx.s("secretfire.journalui.t042") )), x + 30, y + 11, 0x99382E26, false);
            }
            case "SKETCH_ELDUR_SEAL" -> {
                drawCharcoalStroke(g, x + 6, y + 8, x + 26, y + 8);
                drawCharcoalStroke(g, x + 6, y + 22, x + 26, y + 22);
                g.fill(x + 14, y + 13, x + 18, y + 17, 0x88A44A18);
                g.text(font, Component.literal(( com.secretfire.text.Tx.s("secretfire.journalui.t043") )), x + 32, y + 11, 0x99382E26, false);
            }
            case "SKETCH_RETURN_HEARTH" -> {
                drawCharcoalCircle(g, x + 14, y + 15, 10);
                drawCharcoalStroke(g, x + 14, y + 2, x + 14, y + 28);
                g.text(font, Component.literal(( com.secretfire.text.Tx.s("secretfire.journalui.t044") )), x + 30, y + 11, 0x99382E26, false);
            }
            case "SKETCH_PORTAL_GATE" -> {
                drawCharcoalStroke(g, x + 7, y + 4, x + 7, y + 26);
                drawCharcoalStroke(g, x + 23, y + 4, x + 23, y + 26);
                drawCharcoalStroke(g, x + 7, y + 4, x + 23, y + 4);
                g.fill(x + 13, y + 10, x + 17, y + 24, 0x88A44A18);
                g.text(font, Component.literal(com.secretfire.text.Tx.s("secretfire.journalui.sketch_portal_gate")), x + 30, y + 11, 0x99382E26, false);
            }
            default -> {
                drawCharcoalCircle(g, x + 12, y + 16, 7);
                drawCharcoalStroke(g, x + 22, y + 16, x + 40, y + 16);
                g.fill(x + 37, y + 14, x + 40, y + 15, INK_CHARCOAL);
                g.fill(x + 37, y + 17, x + 40, y + 18, INK_CHARCOAL);
                drawCharcoalCircle(g, x + 52, y + 16, 7);
                g.text(font, Component.literal(( com.secretfire.text.Tx.s("secretfire.journalui.t045") )), x + 66, y + 12, 0x99382E26, false);
            }
        }
    }

    private static void drawCharcoalStroke(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2) {
        g.fill(Math.min(x1, x2), Math.min(y1, y2), Math.max(x1, x2) + 1, Math.max(y1, y2) + 1, INK_CHARCOAL);
    }

    private static void drawCharcoalDiagonalLine(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2) {
        int steps = Math.max(1, Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1)));
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            int px = Math.round(Mth.lerp(t, x1, x2));
            int py = Math.round(Mth.lerp(t, y1, y2));
            g.fill(px, py, px + 1, py + 1, INK_CHARCOAL);
        }
    }

    private static void drawCharcoalCircle(GuiGraphicsExtractor g, int cx, int cy, int r) {
        for (int dy = -r; dy <= r; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                int d2 = dx * dx + dy * dy;
                if (d2 >= (r - 1) * (r - 1) && d2 <= r * r + 1) {
                    g.fill(cx + dx, cy + dy, cx + dx + 1, cy + dy + 1, INK_CHARCOAL);
                }
            }
        }
    }

    private void renderCornerFrostCrystals(GuiGraphicsExtractor g, int bx, int by, float p) {
        int reach = Math.max(2, Math.round(22.0f * p));
        int iceCyan = withAlpha(0xFF7DE2F0, 0.56f * p);
        int iceWhite = withAlpha(0xFFE9FBFF, 0.72f * p);
        int[][] corners = {
                {bx + 12, by + 11, 1, 1},
                {bx + bookW - 13, by + 11, -1, 1},
                {bx + 12, by + bookH - 12, 1, -1},
                {bx + bookW - 13, by + bookH - 12, -1, -1}
        };
        for (int[] c : corners) {
            for (int i = 0; i < reach; i++) {
                int px = c[0] + c[2] * i;
                int py = c[1] + c[3] * (i / 2);
                g.fill(px, py, px + 2, py + 2, iceCyan);
                if (i % 4 == 0 && i < reach - 2) {
                    g.fill(px, py + c[3] * 2, px + 2, py + c[3] * 3, iceWhite);
                }
                int px2 = c[0] + c[2] * (i / 2);
                int py2 = c[1] + c[3] * i;
                g.fill(px2, py2, px2 + 2, py2 + 2, iceCyan);
            }
        }
    }

    private boolean isClientFreezing() {
        if (telemetry == null || !telemetry.inDeadEarth()) {
            return false;
        }
        return !ClientDeadEarthState.isLocalPlayerWarm() || !telemetry.isWarm();
    }

    private static int alignDownToRow(int baseY, int curY) {
        int delta = Math.max(0, curY - baseY);
        int rows = (delta + LINE_STEP - 1) / LINE_STEP;
        return baseY + rows * LINE_STEP;
    }

    private record LineSlice(int start, int end) {}

    private List<LineSlice> wrapWithIndices(String text, int maxWidth) {
        List<LineSlice> result = new ArrayList<>();
        int n = text.length();
        int i = 0;
        while (i < n) {
            if (text.charAt(i) == '\n') {
                i++;
                continue;
            }
            int lineStart = i;
            int lastSpace = -1;
            int lineEnd = i;
            boolean inBracket = false;
            while (lineEnd < n && text.charAt(lineEnd) != '\n') {
                char c = text.charAt(lineEnd);
                if (c == '[') {
                    inBracket = true;
                } else if (c == ']') {
                    inBracket = false;
                }
                if (c == ' ' && !inBracket) {
                    lastSpace = lineEnd;
                }
                if (font.width(text.substring(lineStart, lineEnd + 1)) > maxWidth) {
                    if (lastSpace > lineStart) {
                        lineEnd = lastSpace;
                    }
                    break;
                }
                lineEnd++;
            }
            if (lineEnd == lineStart && lineEnd < n) {
                lineEnd++;
            }
            result.add(new LineSlice(lineStart, lineEnd));
            i = lineEnd;
            while (i < n && text.charAt(i) == ' ') {
                i++;
            }
        }
        return result;
    }

    private static boolean[] computeUnderlineMask(String text) {
        boolean[] mask = new boolean[text.length()];
        String lower = text.toLowerCase(Locale.ROOT);
        for (String term : highlightTerms()) {
            String tLower = term.toLowerCase(Locale.ROOT);
            int from = 0;
            while (from < lower.length()) {
                int hit = lower.indexOf(tLower, from);
                if (hit < 0) {
                    break;
                }
                for (int k = hit; k < hit + term.length() && k < mask.length; k++) {
                    mask[k] = true;
                }
                from = hit + term.length();
            }
        }
        return mask;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        recordUserActivity();
        double mx = event.x();
        double my = event.y();

        // Clicking outside the journal closes it cleanly
        if (mx < leftPos || mx > leftPos + bookW || my < topPos || my > topPos + bookH) {
            onClose();
            return true;
        }
        if (event.button() == 0 && getElapsedOpenMs(System.nanoTime()) >= COVER_OPEN_MS) {
            if (isOverLeftPrevCurl(mx, my)) {
                turnLeftPage(-1);
                focusInputBox();
                return true;
            }
            if (isOverLeftNextCurl(mx, my)) {
                turnLeftPage(1);
                focusInputBox();
                return true;
            }
            int margIdx = getHoveredMarginaliaIndex(mx, my);
            if (margIdx >= 0) {
                String[] topics = getMarginaliaTopics();
                submitQuestionText(com.secretfire.journal.JournalChips.marker(margIdx));
                return true;
            }
            // Clicking anywhere on the right page focuses the native EditBox & dismisses hint
            if (mx >= leftPos + halfW && mx <= leftPos + bookW) {
                this.hintDismissed = true;
                if (rightPhase == PHASE_SEEP_REPLY && !typingFinished) {
                    typingFinished = true;
                    syncInputBoxState(System.nanoTime());
                }
                focusInputBox();
                boolean handled = super.mouseClicked(event, doubleClick);
                focusInputBox();
                return handled || true;
            }
        }
        boolean handled = super.mouseClicked(event, doubleClick);
        focusInputBox();
        return handled;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        recordUserActivity();
        if (scrollY < -0.1) {
            turnLeftPage(1);
            return true;
        }
        if (scrollY > 0.1) {
            turnLeftPage(-1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        recordUserActivity();
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (key == InputConstants.KEY_PAGEUP) {
            turnLeftPage(-1);
            return true;
        }
        if (key == InputConstants.KEY_PAGEDOWN) {
            turnLeftPage(1);
            return true;
        }
        if (rightPhase == PHASE_ABSORB || rightPhase == PHASE_SILENCE) {
            return true;
        }
        if (rightPhase == PHASE_SEEP_REPLY && typingFinished && showingLiveReplyOnRight
                && key != InputConstants.KEY_LEFT && key != InputConstants.KEY_RIGHT
                && key != InputConstants.KEY_UP && key != InputConstants.KEY_DOWN
                && key != InputConstants.KEY_TAB) {
            archiveActiveRightReplyBeforeDrafting();
            if (this.inputBox != null) {
                this.inputBox.setY(this.topInputY);
            }
        }
        focusInputBox();
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        if (!closedSentToServer) {
            closedSentToServer = true;
            if (Minecraft.getInstance().getConnection() != null) {
                com.secretfire.client.ClientNet.send(new CloseEngineerJournalPayload(false));
            }
        }
        playSoundUI(SoundEvents.BOOK_PAGE_TURN, 0.45f, 0.84f);
        super.onClose();
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0f - Mth.clamp(t, 0.0f, 1.0f);
        return 1.0f - inv * inv * inv;
    }

    private static float easeInOutCubic(float t) {
        float x = Mth.clamp(t, 0.0f, 1.0f);
        return x < 0.5f ? 4.0f * x * x * x : 1.0f - (float) Math.pow(-2.0 * x + 2.0, 3.0) * 0.5f;
    }

    private static float easeOutBack(float t) {
        float x = Mth.clamp(t, 0.0f, 1.0f);
        float c1 = 1.70158f;
        float c3 = c1 + 1.0f;
        float u = x - 1.0f;
        return 1.0f + c3 * u * u * u + c1 * u * u;
    }

    private static int withAlpha(int argb, float alpha) {
        int a = Mth.clamp(Math.round(((argb >>> 24) & 0xFF) * alpha), 0, 255);
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private static int blendColor(int aArgb, int bArgb, float t) {
        float k = Mth.clamp(t, 0.0f, 1.0f);
        int aa = (aArgb >>> 24) & 0xFF;
        int ar = (aArgb >>> 16) & 0xFF;
        int ag = (aArgb >>> 8) & 0xFF;
        int ab = aArgb & 0xFF;
        int ba = (bArgb >>> 24) & 0xFF;
        int br = (bArgb >>> 16) & 0xFF;
        int bg = (bArgb >>> 8) & 0xFF;
        int bb = bArgb & 0xFF;
        int a = Math.round(Mth.lerp(k, aa, ba));
        int r = Math.round(Mth.lerp(k, ar, br));
        int g = Math.round(Mth.lerp(k, ag, bg));
        int b = Math.round(Mth.lerp(k, ab, bb));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static void playSoundUI(net.minecraft.sounds.SoundEvent event, float vol, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSoundManager() != null && event != null) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, vol));
        }
    }
}
