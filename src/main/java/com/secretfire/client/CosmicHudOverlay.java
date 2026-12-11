package com.secretfire.client;

import com.secretfire.client.gfx.GfxBridge;

import com.mojang.blaze3d.platform.Window;
import com.secretfire.item.EmberLanternItem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders the cosmic void edge vignette during active trance, world subtitles, and the live
 * non-modal HUD Communion dialogue options above the hotbar with whisper.ttf typography.
 */
public final class CosmicHudOverlay {
    private static final Identifier VIGNETTE_TEXTURE =
            Identifier.fromNamespaceAndPath("secretfire", "textures/misc/cosmic_vignette.png");
    private static final FontDescription WHISPER_FONT =
            new FontDescription.Resource(Identifier.fromNamespaceAndPath("secretfire", "whisper"));
    private static final Style WHISPER_STYLE = Style.EMPTY.withFont(WHISPER_FONT);
    private static final Component LABEL_SHIELD = Component.translatable("hud.secretfire.shield").withStyle(WHISPER_STYLE);
    private static final Component LABEL_EMPTY = Component.translatable("hud.secretfire.empty").withStyle(WHISPER_STYLE);
    private static final Component LABEL_EMBER = Component.translatable("hud.secretfire.ember").withStyle(WHISPER_STYLE);

    private static final int REPLY_LINE_HEIGHT = 20;
    private static final float[] HOVER_PROGRESS = new float[7];
    private static final float[] VISION_HOVER_PROGRESS = new float[3];

    private static float phaseSeconds = 0.0f;
    private static float lanternHudVisibility = 0.0f;
    private static float displayedLanternRatio = -1.0f;
    private static ItemStack lastDisplayedLantern = ItemStack.EMPTY;
    private static long lastVisionNanos = 0L;
    private static int activeChapterBanner = 0;
    private static long chapterBannerStartNanos = 0L;
    private static String activeBiomeBannerKey = null;
    private static long biomeBannerStartNanos = 0L;

    private CosmicHudOverlay() {
    }

    public static void showChapterBanner(int chapter) {
        if (chapter < 1 || chapter > com.secretfire.network.ChapterBannerPayload.FINALE_CHAPTER) {
            return;
        }
        activeChapterBanner = chapter;
        chapterBannerStartNanos = System.nanoTime();
    }

    public static void resetChapterBanner() {
        activeChapterBanner = 0;
        chapterBannerStartNanos = 0L;
        activeBiomeBannerKey = null;
        biomeBannerStartNanos = 0L;
    }

    public static void render(GuiGraphicsExtractor guiGraphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || ClientCosmicVisionState.isActive()) {
            return;
        }

        int width = guiGraphics.guiWidth();
        int height = guiGraphics.guiHeight();
        float dt = Mth.clamp(deltaTracker.getRealtimeDeltaTicks() * 0.05f, 0.0f, 0.1f);

        float intensity = ClientTranceState.advanceFrame();
        if (intensity > 0.002f) {
            phaseSeconds += dt;

            // Soft neutral outer-edge vignette during active trance (no full-screen orange/amber filter wash)
            int vigColor = ARGB.colorFromFloat(
                    Mth.clamp(intensity * (0.82f + 0.06f * Mth.sin(phaseSeconds * 1.4f)), 0.0f, 0.88f),
                    0.92f,
                    0.94f,
                    0.98f
            );
            guiGraphics.blit(
                    RenderPipelines.GUI_TEXTURED,
                    VIGNETTE_TEXTURE,
                    0,
                    0,
                    0.0f,
                    0.0f,
                    width,
                    height,
                    width,
                    height,
                    vigColor
            );
        }

        // First-person helmet frost crystals, cyan peripheral vignette, and cold breath vapor
        DeadEarthHudOverlay.render(guiGraphics, mc, width, height, dt, intensity);

        // Top-left compact active quest strip synchronized with the 4-chapter progression tree
        ActiveQuestHudOverlay.render(guiGraphics, mc, dt);

        // Centered animated chapter title banner (Chapter I - IV) & Planet 9 biome discovery banner
        if (GfxBridge.currentScreen(mc) == null) {
            renderChapterBanner(guiGraphics, mc, width, height);
            renderBiomeArrivalBanner(guiGraphics, mc, width, height);
        }

        if (ClientCommunionState.isActive() && GfxBridge.currentScreen(mc) == null) {
            renderLiveCommunionHud(guiGraphics, mc, mc.font, width, height, dt);
        } else {
            resetHoverStates();
            renderWhisperSubtitle(guiGraphics, mc.font, width, height);
            if (GfxBridge.currentScreen(mc) == null) {
                renderSecretFireLookHint(guiGraphics, mc, mc.font, width, height);
            }
            if (GfxBridge.currentScreen(mc) == null) {
                renderLanternChargeHud(guiGraphics, mc, mc.font, height, dt);
                renderKineticBootsCooldownHud(guiGraphics, mc, mc.font, height);
            } else {
                lanternHudVisibility = 0.0f;
            }
        }
    }

    private static void resetHoverStates() {
        for (int i = 0; i < HOVER_PROGRESS.length; i++) {
            HOVER_PROGRESS[i] = 0.0f;
        }
        for (int i = 0; i < VISION_HOVER_PROGRESS.length; i++) {
            VISION_HOVER_PROGRESS[i] = 0.0f;
        }
        lastVisionNanos = 0L;
    }

    private static void renderChapterBanner(
            GuiGraphicsExtractor guiGraphics,
            Minecraft mc,
            int screenWidth,
            int screenHeight
    ) {
        if (activeChapterBanner < 1 || activeChapterBanner > 4 || mc.font == null) {
            return;
        }
        float t = Math.max(0.0f, (System.nanoTime() - chapterBannerStartNanos) / 1_000_000_000.0f);
        if (t >= 4.20f) {
            activeChapterBanner = 0;
            return;
        }
        float fadeIn = Mth.clamp(t / 0.65f, 0.0f, 1.0f);
        fadeIn = fadeIn * fadeIn * (3.0f - 2.0f * fadeIn);
        float fadeOut = 1.0f - Mth.clamp((t - 3.20f) / 1.00f, 0.0f, 1.0f);
        fadeOut = fadeOut * fadeOut * (3.0f - 2.0f * fadeOut);
        float alpha = fadeIn * fadeOut;
        if (alpha <= 0.02f) {
            return;
        }

        float riseEase = 1.0f - (float) Math.exp(-t * 6.5f);
        float slideY = (1.0f - riseEase) * 8.0f;
        float ruleProg = Mth.clamp((t - 0.08f) / 0.55f, 0.0f, 1.0f);
        float ruleEase = 1.0f - (1.0f - ruleProg) * (1.0f - ruleProg) * (1.0f - ruleProg);

        Font font = mc.font;
        Component titleComp = Component.translatable("hud.secretfire.chapter." + activeChapterBanner + ".title");
        Component subComp = Component.translatable("hud.secretfire.chapter." + activeChapterBanner + ".subtitle");

        int centerX = screenWidth / 2;
        int baseY = Math.max(46, Math.round(screenHeight * 0.16f));
        float titleScale = 1.72f;
        int rawTitleW = font.width(titleComp);
        int subW = font.width(subComp);
        int blockHalfW = Math.max(96, Math.max(Math.round(rawTitleW * titleScale * 0.5f), subW / 2) + 26);

        drawFeatheredDialogueVeil(
                guiGraphics,
                centerX - blockHalfW,
                Math.round(baseY + slideY) - 6,
                blockHalfW * 2,
                40,
                0x0C0907,
                0x0C0907,
                84,
                alpha
        );

        int titleColor = scaleAlpha(0xFFF7ECD6, alpha);
        guiGraphics.pose().pushMatrix();
        try {
            guiGraphics.pose().translate(centerX - (rawTitleW * titleScale) * 0.5f, baseY + slideY);
            guiGraphics.pose().scale(titleScale, titleScale);
            guiGraphics.text(font, titleComp, 0, 0, titleColor, true);
        } finally {
            guiGraphics.pose().popMatrix();
        }

        int ruleY = Math.round(baseY + slideY) + 19;
        int halfRule = Math.max(12, Math.round(84.0f * ruleEase));
        guiGraphics.fill(centerX - halfRule, ruleY, centerX + halfRule, ruleY + 1, scaleAlpha(0xC8E09F3E, alpha));
        guiGraphics.fill(centerX - Math.max(6, halfRule / 3), ruleY, centerX + Math.max(6, halfRule / 3), ruleY + 1, scaleAlpha(0xFFFFE082, alpha));

        int subColor = scaleAlpha(0xFFD9C5A5, alpha);
        guiGraphics.text(font, subComp, centerX - subW / 2, ruleY + 6, subColor, true);
    }

    private static void renderLiveCommunionHud(
            GuiGraphicsExtractor guiGraphics,
            Minecraft mc,
            Font font,
            int screenWidth,
            int screenHeight,
            float dt
    ) {
        ClientCommunionState.HudDialogueLayout layout = ClientCommunionState.computeLayout(screenWidth, screenHeight);
        float openEase = ClientCommunionState.getOpenProgress();
        int openOffsetY = Math.round((1.0f - openEase) * 6.0f);

        int hoveredIdx = -1;
        if (ClientCommunionState.isCursorUnlocked()) {
            Window win = mc.getWindow();
            double guiX = ClientCommunionState.toGuiX(win, mc.mouseHandler.xpos());
            double guiY = ClientCommunionState.toGuiY(win, mc.mouseHandler.ypos());
            hoveredIdx = ClientCommunionState.hitTestOption(guiX, guiY, win.getGuiScaledWidth(), win.getGuiScaledHeight());
        }

        float hoverStep = Math.min(1.0f, Math.max(0.08f, dt * 16.0f));
        for (int i = 0; i < HOVER_PROGRESS.length; i++) {
            float target = (i == hoveredIdx) ? 1.0f : 0.0f;
            HOVER_PROGRESS[i] = Mth.lerp(hoverStep, HOVER_PROGRESS[i], target);
        }

        // Fire speech strictly above panel expanding upward with subtle atmospheric scrim for bright terrain contrast
        String fullReply = ClientCommunionState.getFullReplyText();
        int visibleReplyChars = ClientCommunionState.computeVisibleCharCount();
        if (!fullReply.isEmpty() && visibleReplyChars > 0) {
            int maxTextWidth = Math.max(1, Math.min(440, screenWidth - 48));
            List<FormattedCharSequence> lines = ClientCommunionState.buildStreamingWrappedLines(
                    font,
                    fullReply,
                    visibleReplyChars,
                    maxTextWidth,
                    0xFFFDFBF7,
                    0xFFFFD54F
            );
            int maxReplyHeight = Math.max(REPLY_LINE_HEIGHT, layout.replyBottomY() - 14);
            int maxVisibleLines = Math.max(1, maxReplyHeight / REPLY_LINE_HEIGHT);
            int firstLine = Math.max(0, lines.size() - maxVisibleLines);
            int visibleCount = lines.size() - firstLine;
            int totalHeight = visibleCount * REPLY_LINE_HEIGHT - 4;
            int textTopY = layout.replyBottomY() + openOffsetY - totalHeight;
            int centerX = screenWidth / 2;

            int scrimHalfW = Math.min(screenWidth / 2 - 12, (maxTextWidth / 2) + 28);
            int scrimTop = Math.max(4, textTopY - 6);
            int scrimH = Math.max(8, totalHeight + 10);
            drawFeatheredDialogueVeil(guiGraphics, centerX - scrimHalfW, scrimTop, scrimHalfW * 2, scrimH,
                    0x090603, 0x090603, 86, openEase);

            int y = textTopY;
            int replyTextColor = scaleAlpha(0xFFFDFBF7, openEase);
            for (int i = firstLine; i < lines.size(); i++) {
                FormattedCharSequence line = lines.get(i);
                int lw = font.width(line);
                guiGraphics.text(font, line, centerX - lw / 2, y, replyTextColor, true);
                y += REPLY_LINE_HEIGHT;
            }

            // Soft horizontal gold hairline rule between Fire voice and choices
            int ruleHalfW = Math.min(layout.panelWidth() / 2 - 16, 128);
            int ruleY = layout.panelTopY() + openOffsetY - 17;
            guiGraphics.fill(centerX - ruleHalfW, ruleY, centerX + ruleHalfW, ruleY + 1, scaleAlpha(0x48D4AF37, openEase));
            guiGraphics.fill(centerX - 32, ruleY, centerX + 32, ruleY + 1, scaleAlpha(0xAAFFE082, openEase));
        }

        // Borderless four-edge feathered obsidian mist panel anchored cleanly above hotbar
        int px = layout.panelLeftX();
        int py = layout.panelTopY() + openOffsetY;
        int pw = layout.panelWidth();
        int ph = layout.panelHeight();

        drawFeatheredDialogueVeil(guiGraphics, px, py, pw, ph, 0x090806, 0x0E0B08, 172, openEase);

        // Minimal centered golden crown beam (zero rigid walls or outer wireframes)
        int topHalf = Math.min(pw / 2 - 16, 132);
        int midX = px + pw / 2;
        guiGraphics.fill(midX - topHalf, py - 1, midX + topHalf, py, scaleAlpha(0x4CB89242, openEase));
        guiGraphics.fill(midX - 34, py - 1, midX + 34, py, scaleAlpha(0xB4FFE082, openEase));

        // Crisp speaker header centered softly above the choices
        String speakerTitle = ClientCommunionState.getSpeakerTitle(ClientCommunionState.getBondScore());
        Component speakerComp = Component.literal(speakerTitle).withStyle(WHISPER_STYLE);
        float titleScale = 0.70f;
        float titleW = font.width(speakerComp) * titleScale;
        guiGraphics.pose().pushMatrix();
        try {
            guiGraphics.pose().translate(midX - titleW / 2.0f, py - 16.0f);
            guiGraphics.pose().scale(titleScale, titleScale);
            guiGraphics.text(font, speakerComp, 0, 0, scaleAlpha(0xFFFFD54F, openEase), true);
        } finally {
            guiGraphics.pose().popMatrix();
        }

        int rowX = layout.rowLeftX();
        int rowW = layout.rowWidth();
        int rowH = layout.rowHeight();
        int badgeSize = Math.min(18, Math.max(1, rowH - 4));
        int maxAllowedTextW = Math.max(1, rowW - badgeSize - 24);

        for (int i = 0; i < layout.optionCount(); i++) {
            int rowY = layout.rowTopY(i) + openOffsetY;
            float hover = HOVER_PROGRESS[i];
            boolean transitRow = ClientCommunionState.isTransitOption(i);
            boolean leaveRow = ClientCommunionState.isLeaveOption(i);
            boolean emberRow = ClientCommunionState.isEmberBearerOption(i);

            if (leaveRow || emberRow) {
                int divColor = emberRow ? scaleAlpha(0x52FFE082, openEase) : scaleAlpha(0x2EA07A38, openEase);
                guiGraphics.fill(rowX + 12, rowY - 4, rowX + rowW - 12, rowY - 3, divColor);
            }

            // Borderless open rows with smooth hover wash & molten-gold left light rail
            float washStrength = (emberRow || transitRow) ? Math.max(0.24f, hover) : hover;
            if (washStrength > 0.015f) {
                int washLeft = scaleAlpha(
                        leaveRow ? 0x467E4420 : (emberRow ? 0x5CC89B34 : (transitRow ? 0x52267A8C : 0x52BA882C)),
                        washStrength * openEase
                );
                int washRight = scaleAlpha(0x04120C06, washStrength * openEase);
                guiGraphics.fillGradient(rowX, rowY, rowX + rowW, rowY + rowH, washLeft, washRight);

                int railColor = scaleAlpha(leaveRow ? 0xFFE6BD82 : (transitRow ? 0xFF7BE3EE : 0xFFFFE082), washStrength * openEase);
                int railPad = Math.max(2, Math.round((1.0f - washStrength) * (rowH * 0.25f)));
                guiGraphics.fill(rowX, rowY + railPad, rowX + 2, rowY + rowH - railPad, railColor);
            }

            int bx = rowX + 8;
            int by = rowY + 2;
            Component numComp = Component.literal(Integer.toString(i + 1)).withStyle(WHISPER_STYLE);
            int numRestColor = leaveRow ? 0xFF9C8460 : (emberRow ? 0xFFFFEEAA : (transitRow ? 0xFF7BE3EE : 0xFFD9B462));
            int numColor = scaleAlpha(lerpArgb(numRestColor, 0xFFFFF5D0, hover), openEase);
            int numW = font.width(numComp);
            float numberScale = Math.min(0.84f, (badgeSize - 2.0f) / Math.max(16, numW));
            guiGraphics.pose().pushMatrix();
            try {
                guiGraphics.pose().translate(bx + (badgeSize - numW * numberScale) / 2.0f,
                        by + (badgeSize - 16.0f * numberScale) / 2.0f + 5.0f * numberScale);
                guiGraphics.pose().scale(numberScale, numberScale);
                guiGraphics.text(font, numComp, 0, 0, numColor, true);
            } finally {
                guiGraphics.pose().popMatrix();
            }

            String text = ClientCommunionState.getOptionText(i);
            Component styledText = Component.literal(text).withStyle(WHISPER_STYLE);
            int textRestColor = leaveRow ? 0xFFB8A27E : (emberRow ? 0xFFFFF2C4 : (transitRow ? 0xFFD8F6FA : 0xFFEFE6D6));
            int textHoverColor = leaveRow ? 0xFFFFE6BE : (transitRow ? 0xFFFFFFFF : 0xFFFFF9E2);
            int textColor = scaleAlpha(lerpArgb(textRestColor, textHoverColor, hover), openEase);
            float textScale = Math.min(1.0f, Math.min(maxAllowedTextW / (float) Math.max(1, font.width(styledText)),
                    (rowH - 4.0f) / 16.0f));
            float slideX = hover * 3.5f;
            guiGraphics.pose().pushMatrix();
            try {
                guiGraphics.pose().translate(bx + badgeSize + 10 + slideX,
                        rowY + (rowH - 16.0f * textScale) / 2.0f + 5.0f * textScale);
                guiGraphics.pose().scale(textScale, textScale);
                guiGraphics.text(font, styledText, 0, 0, textColor, true);
            } finally {
                guiGraphics.pose().popMatrix();
            }
        }

        // Crisp 0.72x subtle navigation cue spaced cleanly below panel
        int hintY = py + ph + 10;
        String hint = "1-" + layout.optionCount() + com.secretfire.text.Tx.s("secretfire.ui.t002");
        Component styledHint = Component.literal(hint).withStyle(WHISPER_STYLE);
        float hintScale = 0.76f;
        int hintWidth = Math.round(font.width(styledHint) * hintScale);
        guiGraphics.pose().pushMatrix();
        try {
            guiGraphics.pose().translate(screenWidth / 2.0f - hintWidth / 2.0f, hintY);
            guiGraphics.pose().scale(hintScale, hintScale);
            guiGraphics.text(font, styledHint, 0, 0, scaleAlpha(0xB8CBB58A, openEase), true);
        } finally {
            guiGraphics.pose().popMatrix();
        }
    }

    private static void renderSecretFireLookHint(
            GuiGraphicsExtractor guiGraphics,
            Minecraft mc,
            Font font,
            int screenWidth,
            int screenHeight
    ) {
        if (mc.level == null || mc.player == null) {
            return;
        }
        if (!(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bhr)
                || bhr.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) {
            return;
        }
        var pos = bhr.getBlockPos();
        if (!mc.level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.SOUL_FIRE)) {
            return;
        }
        if (mc.player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 20.25) {
            return;
        }
        Component hint = Component.translatable("hud.secretfire.fire_commune_hint").withStyle(WHISPER_STYLE);
        float scale = 0.78f;
        int w = Math.round(font.width(hint) * scale);
        int x = (screenWidth - w) / 2;
        int y = screenHeight - 54;
        guiGraphics.fill(x - 8, y - 3, x + w + 8, y + 13, 0x99100C08);
        guiGraphics.pose().pushMatrix();
        try {
            guiGraphics.pose().translate(x, y);
            guiGraphics.pose().scale(scale, scale);
            guiGraphics.text(font, hint, 0, 0, 0xFFEFE0B8, true);
        } finally {
            guiGraphics.pose().popMatrix();
        }
    }

    private static int scaleAlpha(int argb, float factor) {
        int a = Math.round(ARGB.alpha(argb) * Mth.clamp(factor, 0.0f, 1.0f));
        return ARGB.color(a, ARGB.red(argb), ARGB.green(argb), ARGB.blue(argb));
    }

    private static int lerpArgb(int a, int b, float t) {
        float k = Mth.clamp(t, 0.0f, 1.0f);
        int alpha = Math.round(Mth.lerp(k, ARGB.alpha(a), ARGB.alpha(b)));
        int red = Math.round(Mth.lerp(k, ARGB.red(a), ARGB.red(b)));
        int green = Math.round(Mth.lerp(k, ARGB.green(a), ARGB.green(b)));
        int blue = Math.round(Mth.lerp(k, ARGB.blue(a), ARGB.blue(b)));
        return ARGB.color(alpha, red, green, blue);
    }

    /**
     * Renders a soft four-edge feathered obsidian backdrop mist without harsh vertical or rectangular box walls.
     */
    private static void drawFeatheredDialogueVeil(
            GuiGraphicsExtractor guiGraphics,
            int x,
            int y,
            int w,
            int h,
            int topRgb,
            int botRgb,
            int maxAlpha,
            float visibility
    ) {
        if (visibility <= 0.004f || w <= 0 || h <= 0) {
            return;
        }
        int wingW = 32;
        int slices = 6;
        int fadeBand = 9;
        int rgbT = topRgb & 0x00FFFFFF;
        int rgbB = botRgb & 0x00FFFFFF;

        for (int s = 0; s < slices; s++) {
            float t0 = (float) s / slices;
            float t1 = (float) (s + 1) / slices;
            float mid = (t0 + t1) * 0.5f;
            float ease = mid * mid * (3.0f - 2.0f * mid);
            int aTop = Mth.clamp(Math.round(maxAlpha * ease * visibility), 0, 255);
            int aBot = Mth.clamp(Math.round(maxAlpha * 1.12f * ease * visibility), 0, 255);
            if (aTop <= 1 && aBot <= 1) {
                continue;
            }
            int colT = (aTop << 24) | rgbT;
            int colB = (aBot << 24) | rgbB;
            int zeroT = rgbT;
            int zeroB = rgbB;

            int lx0 = x - wingW + Math.round(wingW * t0);
            int lx1 = x - wingW + Math.round(wingW * t1);
            if (lx1 > lx0) {
                guiGraphics.fillGradient(lx0, y - fadeBand, lx1, y, zeroT, colT);
                guiGraphics.fillGradient(lx0, y, lx1, y + h, colT, colB);
                guiGraphics.fillGradient(lx0, y + h, lx1, y + h + fadeBand, colB, zeroB);
            }

            int rx0 = x + w + wingW - Math.round(wingW * t1);
            int rx1 = x + w + wingW - Math.round(wingW * t0);
            if (rx1 > rx0) {
                guiGraphics.fillGradient(rx0, y - fadeBand, rx1, y, zeroT, colT);
                guiGraphics.fillGradient(rx0, y, rx1, y + h, colT, colB);
                guiGraphics.fillGradient(rx0, y + h, rx1, y + h + fadeBand, colB, zeroB);
            }
        }

        int coreAlphaT = Mth.clamp(Math.round(maxAlpha * visibility), 0, 255);
        int coreAlphaB = Mth.clamp(Math.round(maxAlpha * 1.12f * visibility), 0, 255);
        int coreT = (coreAlphaT << 24) | rgbT;
        int coreB = (coreAlphaB << 24) | rgbB;
        guiGraphics.fillGradient(x, y - fadeBand, x + w, y, rgbT, coreT);
        guiGraphics.fillGradient(x, y, x + w, y + h, coreT, coreB);
        guiGraphics.fillGradient(x, y + h, x + w, y + h + fadeBand, coreB, rgbB);
    }

    private static void renderWhisperSubtitle(
            GuiGraphicsExtractor guiGraphics,
            Font font,
            int screenWidth,
            int screenHeight
    ) {
        String text = ClientWhisperSubtitle.getCurrentText();
        float alpha = ClientWhisperSubtitle.getAlpha();
        if (text.isEmpty() || alpha <= 0.01f) {
            return;
        }

        Component styled = Component.literal(text).withStyle(WHISPER_STYLE);

        int maxLineWidth = Math.max(180, Math.min(460, screenWidth - 48));
        List<FormattedCharSequence> lines = font.split(styled, maxLineWidth);
        if (lines.isEmpty()) {
            return;
        }

        int widestLine = 0;
        for (FormattedCharSequence line : lines) {
            widestLine = Math.max(widestLine, font.width(line));
        }

        float entrance = ClientWhisperSubtitle.getEntranceProgress();
        int riseOffset = Math.round((1.0f - entrance) * 4.0f);
        int lineStep = 20;
        int totalTextHeight = lines.size() * lineStep - 4;
        int bottomY = screenHeight - 66 + riseOffset;
        int topY = bottomY - totalTextHeight;
        int centerX = screenWidth / 2;

        // Soft borderless feathered dark scrim so ivory subtitles stay legible over snow, sand, and bright sky
        int scrimW = Math.min(screenWidth - 24, widestLine + 24);
        drawFeatheredDialogueVeil(
                guiGraphics,
                centerX - scrimW / 2,
                Math.max(4, topY - 4),
                scrimW,
                totalTextHeight + 6,
                0x080604,
                0x080604,
                68,
                alpha
        );

        // Crisp 1.0x ivory-white typography (0xFFFDFBF7) with drop shadow and generous 20px line spacing
        int textAlpha = Mth.clamp(Math.round(alpha * 255.0f), 4, 255);
        int textColor = ARGB.color(textAlpha, 253, 251, 247);
        int y = topY;
        for (FormattedCharSequence line : lines) {
            int lineWidth = font.width(line);
            int x = centerX - lineWidth / 2;
            guiGraphics.text(font, line, x, y, textColor, true);
            y += lineStep;
        }
    }

    private static void renderLanternChargeHud(
            GuiGraphicsExtractor guiGraphics,
            Minecraft mc,
            Font font,
            int screenHeight,
            float dt
    ) {
        if (mc.player == null) {
            lanternHudVisibility = 0.0f;
            displayedLanternRatio = -1.0f;
            lastDisplayedLantern = ItemStack.EMPTY;
            return;
        }
        ItemStack lantern = EmberLanternItem.findHeldOrCarriedLantern(mc.player, false);
        if (lantern.isEmpty()) {
            lanternHudVisibility = Math.max(0.0f, lanternHudVisibility - dt * 6.5f);
            if (lanternHudVisibility <= 0.01f || lastDisplayedLantern.isEmpty()) {
                displayedLanternRatio = -1.0f;
                lastDisplayedLantern = ItemStack.EMPTY;
                return;
            }
            lantern = lastDisplayedLantern;
        } else {
            lastDisplayedLantern = lantern.copy();
            lanternHudVisibility = Math.min(1.0f, lanternHudVisibility + dt * 6.5f);
        }

        float invVis = 1.0f - lanternHudVisibility;
        float visEase = 1.0f - invVis * invVis * invVis;
        int slideX = Math.round((1.0f - visEase) * -8.0f);

        int charge = EmberLanternItem.getCharge(lantern);
        float targetRatio = Mth.clamp(charge / (float) EmberLanternItem.MAX_CHARGE, 0.0f, 1.0f);
        if (displayedLanternRatio < 0.0f) {
            displayedLanternRatio = targetRatio;
        } else {
            displayedLanternRatio = Mth.lerp(Math.min(1.0f, Math.max(0.12f, dt * 10.0f)), displayedLanternRatio, targetRatio);
        }
        float ratio = displayedLanternRatio;
        boolean shielding = EmberShieldRenderer.isShieldActive(mc.player.getId());
        boolean lowCharge = charge > 0 && charge < 15;

        Component stateComp = shielding ? LABEL_SHIELD : (charge <= 0 ? LABEL_EMPTY : LABEL_EMBER);
        String pctText = charge + "%";
        Component pctComp = Component.literal(pctText).withStyle(WHISPER_STYLE);

        float labelScale = 0.62f;
        int stateW = Math.round(font.width(stateComp) * labelScale);
        int pctW = Math.round(font.width(pctComp) * labelScale);
        int contentColW = Math.max(70, stateW + 10 + pctW);

        int boxW = 30 + contentColW + 8;
        int boxH = 28;
        int boxX = 12 + slideX;
        int boxY = Math.max(12, screenHeight - boxH - 12);

        float pulse = lowCharge ? (0.65f + 0.35f * Mth.sin((System.nanoTime() / 1_000_000_000.0f) * 6.0f)) : 1.0f;
        int borderColor = scaleAlpha(
                shielding ? 0xE6FFE082 : (lowCharge ? scaleAlpha(0xD8FF6B2B, pulse) : 0x969E7630),
                visEase
        );

        // Shadow, translucent obsidian backing, and antique brass rim
        guiGraphics.fill(boxX + 2, boxY + 2, boxX + boxW + 2, boxY + boxH + 2, scaleAlpha(0x50000000, visEase));
        guiGraphics.fillGradient(boxX, boxY, boxX + boxW, boxY + boxH,
                scaleAlpha(0xCC0D0A06, visEase), scaleAlpha(0xDE161009, visEase));
        guiGraphics.outline(boxX, boxY, boxW, boxH, borderColor);

        // Recessed 18x18 pedestal well anchoring the 16x16 Seyyar Fener icon
        guiGraphics.fill(boxX + 5, boxY + 5, boxX + 23, boxY + 23, scaleAlpha(0x9C1B130A, visEase));
        guiGraphics.outline(boxX + 5, boxY + 5, 18, 18, scaleAlpha(0x70634824, visEase));
        if (visEase > 0.35f) {
            guiGraphics.item(lantern, boxX + 6, boxY + 6);
        }

        int colX = boxX + 28;
        int stateColor = scaleAlpha(
                shielding ? 0xFFFFF4D2 : (charge <= 0 ? 0xFFE2C999 : (lowCharge ? 0xFFFF9E5E : 0xFFF6EFE0)),
                visEase
        );
        int pctColor = scaleAlpha(
                shielding ? 0xFFFFE57F : (charge <= 0 ? 0xFFCDB07E : (lowCharge ? 0xFFFF7A3B : 0xFFFFD54F)),
                visEase
        );

        // Crisp scaled WHISPER_FONT row aligned flush with top of icon well (bar aligns flush with bottom)
        guiGraphics.pose().pushMatrix();
        try {
            guiGraphics.pose().translate(colX, boxY + 8.0f);
            guiGraphics.pose().scale(labelScale, labelScale);
            guiGraphics.text(font, stateComp, 0, 0, stateColor, true);
            float pctUnscaledX = (contentColW - pctW) / labelScale;
            guiGraphics.text(font, pctComp, Math.round(pctUnscaledX), 0, pctColor, true);
        } finally {
            guiGraphics.pose().popMatrix();
        }

        // Framed 4px ember gauge aligned cleanly at the bottom edge of the 16x16 icon band
        int barX = colX;
        int barY = boxY + 19;
        int barW = contentColW;
        int barH = 4;
        guiGraphics.fill(barX, barY, barX + barW, barY + barH, scaleAlpha(0xE61C140B, visEase));
        guiGraphics.outline(barX, barY, barW, barH, scaleAlpha(charge > 0 ? 0xA88A652E : 0x8C573F22, visEase));
        int innerMaxW = barW - 2;
        int fillW = (charge > 0 || ratio > 0.02f) ? Math.max(charge > 0 ? 2 : 0, Math.round(innerMaxW * ratio)) : 0;
        if (fillW > 0) {
            int barTop = scaleAlpha(shielding ? 0xFFFFF7D4 : (lowCharge ? 0xFFFF8F4A : 0xFFFFE27A), visEase);
            int barBot = scaleAlpha(shielding ? 0xFFFFD970 : (lowCharge ? 0xFFE64A19 : 0xFFFF9E1B), visEase);
            guiGraphics.fillGradient(barX + 1, barY + 1, barX + 1 + fillW, barY + barH - 1, barTop, barBot);
        }
    }

    private static void renderBiomeArrivalBanner(
            GuiGraphicsExtractor g,
            Minecraft mc,
            int screenWidth,
            int screenHeight
    ) {
        if (mc.font == null
                || activeChapterBanner != 0
                || ClientOrbitalTransitState.isActive()
                || OpeningMeteorRenderer.isCinematicCameraLocked()
                || !com.secretfire.config.SecretFireConfig.get().enableBiomeArrivalBanners) {
            return;
        }
        String nextBiome = ClientDeadEarthState.pollEnteredBiomeKey(mc);
        if (nextBiome != null) {
            activeBiomeBannerKey = nextBiome;
            biomeBannerStartNanos = System.nanoTime();
        }
        if (activeBiomeBannerKey == null) {
            return;
        }
        float t = Math.max(0.0f, (System.nanoTime() - biomeBannerStartNanos) / 1_000_000_000.0f);
        if (t >= 3.40f) {
            activeBiomeBannerKey = null;
            return;
        }
        float fadeIn = Mth.clamp(t / 0.45f, 0.0f, 1.0f);
        fadeIn = fadeIn * fadeIn * (3.0f - 2.0f * fadeIn);
        float fadeOut = 1.0f - Mth.clamp((t - 2.55f) / 0.85f, 0.0f, 1.0f);
        float alpha = fadeIn * (fadeOut * fadeOut * (3.0f - 2.0f * fadeOut));
        if (alpha <= 0.02f) {
            return;
        }

        Component title = Component.translatable("hud.secretfire.biome." + activeBiomeBannerKey + ".title");
        Component sub = Component.translatable("hud.secretfire.biome." + activeBiomeBannerKey + ".subtitle");
        int titleCol = switch (activeBiomeBannerKey) {
            case "magnetic" -> 0xFF7BE8FF;
            case "methane" -> 0xFFA4DCFF;
            case "sulfur" -> 0xFFF3D56E;
            case "caldera" -> 0xFFFF904E;
            default -> 0xFFE5DFD5;
        };
        int ruleRgb = titleCol & 0x00FFFFFF;
        float slideY = (1.0f - fadeIn) * 6.0f;
        int centerX = screenWidth / 2;
        int baseY = Math.round(screenHeight * 0.22f - slideY);

        int maxW = Math.max(mc.font.width(title), mc.font.width(sub));
        int halfRule = Math.round(Mth.clamp(maxW * 0.56f + 16.0f, 44.0f, 128.0f) * fadeIn);
        g.fill(centerX - halfRule, baseY + 12, centerX + halfRule, baseY + 13, scaleAlpha((0xAA << 24) | ruleRgb, alpha));
        g.text(mc.font, title, centerX - mc.font.width(title) / 2, baseY, scaleAlpha(titleCol, alpha), true);
        g.text(mc.font, sub, centerX - mc.font.width(sub) / 2, baseY + 16, scaleAlpha(0xFFD8D0C5, alpha), true);
    }

    private static void renderKineticBootsCooldownHud(
            GuiGraphicsExtractor g,
            Minecraft mc,
            Font font,
            int screenHeight
    ) {
        if (mc.player == null) {
            return;
        }
        ItemStack boots = mc.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET);
        if (!boots.is(com.secretfire.item.SecretFireItems.KINETIC_BOOTS)) {
            return;
        }
        float cdFrac = mc.player.getCooldowns().getCooldownPercent(boots, 0.0f);
        if (cdFrac <= 0.005f) {
            return;
        }
        float readyFrac = 1.0f - Mth.clamp(cdFrac, 0.0f, 1.0f);
        int bx = 12;
        int by = Math.max(12, screenHeight - (lanternHudVisibility > 0.05f ? 58 : 30));
        int bw = 82;
        int bh = 16;

        g.fill(bx + 1, by + 1, bx + bw + 1, by + bh + 1, 0x48000000);
        g.fill(bx, by, bx + bw, by + bh, 0xCC0C121B);
        g.outline(bx, by, bw, bh, 0x904C789E);

        int innerW = bw - 6;
        int fillW = Math.max(2, Math.round(innerW * readyFrac));
        g.fill(bx + 3, by + 11, bx + 3 + innerW, by + 13, 0xCC131B26);
        g.fillGradient(bx + 3, by + 11, bx + 3 + fillW, by + 13, 0xFF8BE8FF, 0xFF4BA3D6);

        Component tag = Component.translatable("hud.secretfire.kinetic_recharge");
        // Pixel-aligned 1.0x text: fractional downscaling blurred Turkish glyphs (g, s, i, o, u, c).
        g.text(font, tag, bx + 4, by + 3, 0xFFD0EDFA, true);
    }

    public static void renderIrisOrbitalTransitBackdrop(GuiGraphicsExtractor g, int w, int h) {
        float spaceBlend = ClientOrbitalTransitState.getSpaceBlend();
        if (spaceBlend <= 0.004f) {
            return;
        }
        float sec = ClientOrbitalTransitState.getElapsedSec();
        boolean toP9 = ClientOrbitalTransitState.isToPlanet9();
        float progress = Mth.clamp(sec / ClientOrbitalTransitState.TOTAL_DURATION_SEC, 0.0f, 1.0f);

        g.nextStratum();
        int topBg = ARGB.color(Mth.clamp(Math.round(spaceBlend * 255.0f), 0, 255), 3, 4, 11);
        int botBg = ARGB.color(Mth.clamp(Math.round(spaceBlend * 255.0f), 0, 255), toP9 ? 10 : 7, toP9 ? 8 : 13, toP9 ? 20 : 28);
        g.fillGradient(0, 0, w, h, topBg, botBg);

        // Solar photosphere core arc passing smoothly across the upper horizon
        int sunX = Math.round(w * (0.24f + 0.42f * progress));
        int sunY = Math.round(h * (0.28f - 0.08f * Mth.sin(progress * Mth.PI)));
        int sunA = Mth.clamp(Math.round(spaceBlend * 92.0f), 0, 120);
        if (sunA > 3) {
            g.fill(sunX - 24, sunY - 24, sunX + 24, sunY + 24, ARGB.color(sunA / 3, 255, 168, 54));
            g.fill(sunX - 11, sunY - 11, sunX + 11, sunY + 11, ARGB.color(sunA, 255, 224, 126));
            g.fill(sunX - 4, sunY - 4, sunX + 4, sunY + 4, ARGB.color(Math.min(255, sunA * 2), 255, 252, 232));
        }

        // Parallax starfield & hyperspace streaks aligned to center
        int cx = w / 2;
        int cy = h / 2;
        int streakCount = 46;
        float warpDrive = Mth.clamp((sec - 3.9f) / 3.8f, 0.0f, 1.0f) * (1.0f - Mth.clamp((sec - 8.4f) / 1.4f, 0.0f, 1.0f));
        for (int i = 0; i < streakCount; i++) {
            float angle = i * 2.39996f + sec * 0.06f;
            float phase = ((i * 0.173f) + sec * (0.45f + 0.85f * warpDrive)) % 1.0f;
            float dist = (0.08f + phase * phase * 0.72f) * Math.max(w, h) * 0.78f;
            int sx = cx + Math.round(Mth.cos(angle) * dist);
            int sy = cy + Math.round(Mth.sin(angle) * dist * 0.72f);
            int len = 1 + Math.round(warpDrive * 9.0f * phase);
            int ex = cx + Math.round(Mth.cos(angle) * (dist + len));
            int ey = cy + Math.round(Mth.sin(angle) * (dist + len) * 0.72f);
            int sa = Mth.clamp(Math.round(spaceBlend * (110 + 135 * phase)), 0, 245);
            int col = (i & 3) == 0 ? ARGB.color(sa, 255, 224, 140) : ARGB.color(sa, 185, 226, 255);
            g.fill(Math.min(sx, ex), Math.min(sy, ey), Math.max(sx, ex) + 1, Math.max(sy, ey) + 1, col);
        }

        // Approaching destination planet silhouette + luminous crescent rim
        float approach = Mth.clamp((sec - 4.4f) / 5.1f, 0.0f, 1.0f);
        if (approach > 0.02f) {
            int radius = Math.round(14.0f + approach * 54.0f);
            int px = Math.round(w * 0.50f);
            int py = Math.round(h * (0.76f - approach * 0.22f));
            int rimCol = ARGB.color(
                    Mth.clamp(Math.round(spaceBlend * approach * 215.0f), 0, 220),
                    toP9 ? 235 : 96, toP9 ? 116 : 196, toP9 ? 62 : 255
            );
            int bodyCol = ARGB.color(Mth.clamp(Math.round(spaceBlend * 245.0f), 0, 248), 9, 10, 18);
            for (int dy = -radius; dy <= radius; dy += 2) {
                int halfSpan = Math.round((float) Math.sqrt(Math.max(0.0f, radius * radius - dy * dy)));
                g.fill(px - halfSpan, py + dy, px + halfSpan, py + dy + 2, bodyCol);
                if (dy < -radius / 3) {
                    g.fill(px - halfSpan, py + dy, px + halfSpan, py + dy + 1, rimCol);
                }
            }
        }
    }

    /**
     * Renders the interactive Cosmic Vision creation monologue, vow choice rows [1..3],
     * and the soft 1.2s golden atmospheric descent transition.
     */
    public static void renderCosmicVisionHud(GuiGraphicsExtractor guiGraphics) {
        if (!ClientCosmicVisionState.isActive()) {
            return;
        }
        ClientCosmicVisionState.advanceFrame();
        if (!ClientCosmicVisionState.isActive()) {
            renderCosmicVisionExitFade(guiGraphics);
            return;
        }
        renderCosmicVisionExitFade(guiGraphics);
        guiGraphics.nextStratum();

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int screenW = guiGraphics.guiWidth();
        int screenH = guiGraphics.guiHeight();
        float scale = Math.min(1.0f, screenW / 600.0f);
        int layoutWidth = Math.max(1, Math.round(screenW / scale));
        int boxWidth = Math.max(1, Math.min(520, layoutWidth - 24));
        int padX = 16;
        int textWidth = Math.max(1, boxWidth - padX * 2);
        int lineHeight = 19;

        String fullText = ClientCosmicVisionState.getStageFullText();
        int visibleChars = ClientCosmicVisionState.computeStageVisibleChars();
        List<FormattedCharSequence> fullLines = fullText.isEmpty() ? List.of()
                : font.split(ClientCosmicVisionState.buildCosmicHighlightedComponent(
                        fullText, 0xFFFDF5E6, 0xFFFFD54F), textWidth);
        List<FormattedCharSequence> lines = fullText.isEmpty() ? List.of()
                : ClientCosmicVisionState.buildCosmicStreamingWrappedLines(
                        font, fullText, visibleChars, textWidth, 0xFFFDF5E6, 0xFFFFD54F);
        int textHeight = fullLines.size() * lineHeight;

        boolean showChoices = ClientCosmicVisionState.isChoicesVisible();
        List<List<FormattedCharSequence>> optionLines = new ArrayList<>();
        List<Integer> optionHeights = new ArrayList<>();
        int choiceHeight = 0;
        if (showChoices) {
            choiceHeight = 8;
            for (String optionMarker : ClientCosmicVisionState.VOW_OPTIONS) {
                String option = com.secretfire.text.Tx.resolve(optionMarker);
                Component label = Component.literal(option).withStyle(WHISPER_STYLE);
                List<FormattedCharSequence> wrapped = font.split(label, Math.max(1, textWidth - 38));
                int height = Math.max(30, wrapped.size() * 17 + 14);
                optionLines.add(wrapped);
                optionHeights.add(height);
                choiceHeight += height + 4;
            }
        }

        String hint;
        if (ClientCosmicVisionState.getChosenChoice() != 0) {
            hint = ClientCosmicVisionState.isDescentStarted() ? com.secretfire.text.Tx.s("secretfire.ui.t003")
                    : ClientCosmicVisionState.isLineCompleted() ? com.secretfire.text.Tx.s("secretfire.ui.t004")
                    : com.secretfire.text.Tx.s("secretfire.ui.t005");
        } else {
            hint = showChoices ? com.secretfire.text.Tx.s("secretfire.ui.t006") : com.secretfire.text.Tx.s("secretfire.ui.t007");
        }
        List<FormattedCharSequence> hintLines = font.split(
                Component.literal(hint).withStyle(WHISPER_STYLE), textWidth);

        // Borderless cinematic subtitle mode while flying through space (zero rectangle cage blocking planets!)
        if (!showChoices) {
            ClientCosmicVisionState.clearOptionBounds();
            for (int i = 0; i < VISION_HOVER_PROGRESS.length; i++) {
                VISION_HOVER_PROGRESS[i] = 0.0f;
            }
            if (lines.isEmpty()) {
                return;
            }

            float stageAlpha = ClientCosmicVisionState.getStageTextAlpha();
            int scrimTop = Math.max(0, screenH - Math.round((textHeight + 56) * scale));
            guiGraphics.fillGradient(0, scrimTop, screenW, screenH,
                    scaleAlpha(0x00040406, stageAlpha), scaleAlpha(0xBE040406, stageAlpha));

            int subVirtualW = Math.round(screenW / scale);
            int subVirtualH = Math.round(screenH / scale);
            int subBottomY = subVirtualH - 26;
            int subTopY = subBottomY - textHeight;

            guiGraphics.pose().pushMatrix();
            try {
                guiGraphics.pose().scale(scale, scale);
                int curY = subTopY;
                int lineColor = scaleAlpha(0xFFFDF5E6, stageAlpha);
                for (FormattedCharSequence line : lines) {
                    int lw = font.width(line);
                    guiGraphics.text(font, line, (subVirtualW - lw) / 2, curY, lineColor, true);
                    curY += lineHeight;
                }

                float cueScale = 0.72f;
                Component cueComp = Component.literal(hint).withStyle(WHISPER_STYLE);
                int cueW = Math.round(font.width(cueComp) * cueScale);
                guiGraphics.pose().pushMatrix();
                try {
                    guiGraphics.pose().translate((subVirtualW - cueW) / 2.0f, subBottomY + 6.0f);
                    guiGraphics.pose().scale(cueScale, cueScale);
                    guiGraphics.text(font, cueComp, 0, 0, scaleAlpha(0xB4D6C49A, stageAlpha), true);
                } finally {
                    guiGraphics.pose().popMatrix();
                }
            } finally {
                guiGraphics.pose().popMatrix();
            }
            return;
        }

        // Scene 4 Vow Choice: Sleek borderless atmospheric veil animated smoothly in below Earth
        float choiceAlpha = ClientCosmicVisionState.getChoiceRevealAlpha();
        int slideOffset = Math.round((1.0f - choiceAlpha) * 8.0f);

        int footerHeight = Math.max(1, hintLines.size()) * 14;
        int headerPad = 14;
        int topPad = 12;
        int bottomPad = 8;
        int boxHeight = topPad + headerPad + textHeight + choiceHeight + 6 + footerHeight + bottomPad;
        float availablePanelHeight = Math.max(1.0f, screenH * 0.48f - 10.0f);
        scale = Math.max(0.1f, Math.min(scale, availablePanelHeight / (boxHeight + 10.0f)));
        int virtualWidth = Math.round(screenW / scale);
        int virtualHeight = Math.round(screenH / scale);
        int boxX = (virtualWidth - boxWidth) / 2;
        int boxY = Math.max(16, virtualHeight - boxHeight - 6) + slideOffset;

        guiGraphics.pose().pushMatrix();
        try {
            guiGraphics.pose().scale(scale, scale);

            // Soft borderless four-edge feathered veil (zero boxy silhouette over cosmic backdrop)
            drawFeatheredDialogueVeil(guiGraphics, boxX, boxY, boxWidth, boxHeight, 0x070606, 0x0C0A08, 178, choiceAlpha);

            // Minimal centered golden crown beam above speaker header
            int midX = boxX + boxWidth / 2;
            int beamHalf = Math.min(boxWidth / 2 - 18, 140);
            guiGraphics.fill(midX - beamHalf, boxY - 1, midX + beamHalf, boxY, scaleAlpha(0x4CB89242, choiceAlpha));
            guiGraphics.fill(midX - 40, boxY - 1, midX + 40, boxY, scaleAlpha(0xBAFFE082, choiceAlpha));

            // Integrated warm gold Gizli Ates title (explicit FF alpha so it stays bright and clear)
            String speakerTitle = ClientCommunionState.getSpeakerTitle(ClientCosmicVisionState.getBondScore());
            Component speakerComp = Component.literal(speakerTitle).withStyle(WHISPER_STYLE);
            guiGraphics.text(font, speakerComp, boxX + padX, boxY + 5, scaleAlpha(0xFFFFD54F, choiceAlpha), true);

            int textY = boxY + topPad + headerPad;
            int lineColor = scaleAlpha(0xFFFDF5E6, choiceAlpha);
            for (FormattedCharSequence line : lines) {
                guiGraphics.text(font, line, boxX + padX, textY, lineColor, true);
                textY += lineHeight;
            }

            int sepY = textY + 3;
            guiGraphics.fill(boxX + padX, sepY, boxX + boxWidth - padX, sepY + 1, scaleAlpha(0x3CD4AF37, choiceAlpha));

            ClientCosmicVisionState.clearOptionBounds();
            double mouseX = ClientCommunionState.toGuiX(mc.getWindow(), mc.mouseHandler.xpos()) / scale;
            double mouseY = ClientCommunionState.toGuiY(mc.getWindow(), mc.mouseHandler.ypos()) / scale;
            int rowX = boxX + padX;
            int rowW = textWidth;
            int rowY = boxY + topPad + headerPad + textHeight + 8;

            long nowVisionNanos = System.nanoTime();
            float visionDt = lastVisionNanos == 0L ? (1.0f / 60.0f)
                    : Mth.clamp((nowVisionNanos - lastVisionNanos) / 1_000_000_000.0f, 0.0f, 0.1f);
            lastVisionNanos = nowVisionNanos;
            float visionHoverStep = Math.min(1.0f, Math.max(0.08f, visionDt * 16.0f));

            for (int i = 0; i < optionLines.size(); i++) {
                int rowHeight = optionHeights.get(i);
                boolean hovered = mouseX >= rowX && mouseX <= rowX + rowW
                        && mouseY >= rowY && mouseY <= rowY + rowHeight;
                VISION_HOVER_PROGRESS[i] = Mth.lerp(visionHoverStep, VISION_HOVER_PROGRESS[i], hovered ? 1.0f : 0.0f);
                float h = VISION_HOVER_PROGRESS[i];

                ClientCosmicVisionState.setOptionBounds(i,
                        Math.round(rowX * scale), Math.round(rowY * scale),
                        Math.round((rowX + rowW) * scale), Math.round((rowY + rowHeight) * scale));

                // Borderless row highlight + molten gold left light rail on hover
                if (h > 0.015f) {
                    guiGraphics.fillGradient(rowX, rowY, rowX + rowW, rowY + rowHeight,
                            scaleAlpha(0x52BA882C, h * choiceAlpha), scaleAlpha(0x04120C06, h * choiceAlpha));
                    int railPad = Math.max(2, Math.round((1.0f - h) * (rowHeight * 0.22f)));
                    guiGraphics.fill(rowX, rowY + railPad, rowX + 2, rowY + rowHeight - railPad,
                            scaleAlpha(0xFFFFE082, h * choiceAlpha));
                }

                Component number = Component.literal(Integer.toString(i + 1)).withStyle(WHISPER_STYLE);
                int numColor = scaleAlpha(lerpArgb(0xFFD9B462, 0xFFFFF5D0, h), choiceAlpha);
                guiGraphics.pose().pushMatrix();
                try {
                    guiGraphics.pose().translate(rowX + 8.0f, rowY + 8.5f);
                    guiGraphics.pose().scale(0.84f, 0.84f);
                    guiGraphics.text(font, number, 0, 0, numColor, true);
                } finally {
                    guiGraphics.pose().popMatrix();
                }

                int labelY = rowY + 8;
                int optColor = scaleAlpha(lerpArgb(0xFFEFE6D6, 0xFFFFF9E2, h), choiceAlpha);
                int slideX = Math.round(h * 3.5f);
                for (FormattedCharSequence optionLine : optionLines.get(i)) {
                    guiGraphics.text(font, optionLine, rowX + 26 + slideX, labelY, optColor, true);
                    labelY += 17;
                }
                rowY += rowHeight + 4;
            }

            int hintY = boxY + boxHeight - bottomPad - footerHeight;
            for (FormattedCharSequence hintLine : hintLines) {
                guiGraphics.pose().pushMatrix();
                try {
                    guiGraphics.pose().translate(boxX + boxWidth - padX - font.width(hintLine) * 0.76f, hintY);
                    guiGraphics.pose().scale(0.76f, 0.76f);
                    guiGraphics.text(font, hintLine, 0, 0, scaleAlpha(0xB8CBB58A, choiceAlpha), true);
                } finally {
                    guiGraphics.pose().popMatrix();
                }
                hintY += 14;
            }
        } finally {
            guiGraphics.pose().popMatrix();
        }
    }

    public static void renderCosmicVisionExitFade(GuiGraphicsExtractor guiGraphics) {
        if (!ClientCosmicVisionState.isActive()) {
            ClientCosmicVisionState.advanceFrame();
        }
        float alpha = ClientCosmicVisionState.getWhiteGoldExitFadeAlpha();
        if (alpha <= 0.004f) {
            return;
        }
        int width = guiGraphics.guiWidth();
        int height = guiGraphics.guiHeight();
        int topA = Mth.clamp(Math.round(alpha * 255.0f), 0, 255);
        int botA = Mth.clamp(Math.round(alpha * 255.0f), 0, 255);
        int topCol = ARGB.color(topA, 255, 244, 208);
        int botCol = ARGB.color(botA, 255, 210, 122);
        guiGraphics.fillGradient(0, 0, width, height, topCol, botCol);
    }

    private static float displayedBossInstability = 0.0f;

    private static void renderBossThermalPostureBar(
            GuiGraphicsExtractor guiGraphics,
            Minecraft mc,
            Font font,
            int screenWidth,
            float dt
    ) {
        if (mc.level == null || mc.player == null) {
            displayedBossInstability = 0.0f;
            return;
        }
        var overlay = GfxBridge.bossOverlay(mc);
        if (!(overlay instanceof com.secretfire.mixin.client.BossHealthOverlayAccessor accessor)) {
            displayedBossInstability = 0.0f;
            return;
        }
        var events = accessor.secretfire$getEvents();
        if (events == null || events.isEmpty()) {
            displayedBossInstability = 0.0f;
            return;
        }

        com.secretfire.entity.SecretFireBossBase activeBoss = null;
        double bestDistSq = 48.0 * 48.0;
        for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof com.secretfire.entity.SecretFireBossBase boss && boss.isAlive()) {
                double dSq = boss.distanceToSqr(mc.player);
                if (dSq <= bestDistSq) {
                    bestDistSq = dSq;
                    activeBoss = boss;
                }
            }
        }
        if (activeBoss == null) {
            displayedBossInstability = 0.0f;
            return;
        }

        int rowIndex = -1;
        int idx = 0;
        String bossName = activeBoss.getDisplayName().getString();
        for (var entry : events.values()) {
            if (entry != null && bossName.equals(entry.getName().getString())) {
                rowIndex = idx;
                break;
            }
            idx++;
        }
        if (rowIndex < 0) {
            if (events.size() == 1) {
                rowIndex = 0;
            } else {
                return;
            }
        }

        float targetInstability = activeBoss.getThermalInstability();
        boolean staggered = activeBoss instanceof com.secretfire.entity.EmberKnightBossEntity ek && ek.isStaggered();
        boolean weakpointOpen = activeBoss.isExposedWeakpointActive();
        if (staggered) {
            targetInstability = 100.0f;
        }
        displayedBossInstability = Mth.lerp(Math.min(1.0f, Math.max(0.16f, dt * 11.0f)), displayedBossInstability, targetInstability);
        float ratio = Mth.clamp(displayedBossInstability / 100.0f, 0.0f, 1.0f);

        int barW = 182;
        int barH = 4;
        int barX = (screenWidth - barW) / 2;
        int barY = 12 + Math.max(rowIndex + 1, events.size()) * 19 - 2;

        float nowSec = System.nanoTime() / 1_000_000_000.0f;
        float staggerPulse = staggered ? (0.65f + 0.35f * Mth.sin(nowSec * 9.0f)) : 1.0f;

        guiGraphics.pose().pushMatrix();
        try {
            guiGraphics.fill(barX + 1, barY + 1, barX + barW + 1, barY + barH + 1, 0x66000000);
            guiGraphics.fill(barX, barY, barX + barW, barY + barH, 0xE0100C09);
            int outlineCol = staggered
                    ? scaleAlpha(0xFFFFE082, staggerPulse)
                    : (weakpointOpen ? 0xD8D97706 : 0xB86A4D28);
            guiGraphics.outline(barX, barY, barW, barH, outlineCol);

            int innerW = barW - 2;
            int fillW = ratio > 0.008f ? Math.max(2, Math.round(innerW * ratio)) : 0;
            if (fillW > 0) {
                int fillLeft = staggered
                        ? 0xFFFFF5CC
                        : (ratio >= 0.75f ? 0xFFFDE047 : 0xFFEA580C);
                int fillRight = staggered
                        ? 0xFFF59E0B
                        : (ratio >= 0.75f ? 0xFFF59E0B : 0xFFFBBF24);
                guiGraphics.fillGradient(barX + 1, barY + 1, barX + 1 + fillW, barY + barH - 1, fillLeft, fillRight);
            }

            // Crisp 20% posture calibration notches
            for (int seg = 1; seg <= 4; seg++) {
                int tickX = barX + (barW * seg) / 5;
                guiGraphics.fill(tickX, barY + 1, tickX + 1, barY + barH - 1, 0x781A120C);
            }

            if (staggered || ratio >= 0.04f) {
                Component tag = Component.translatable(
                        staggered ? "hud.secretfire.thermal_posture_broken" : "hud.secretfire.thermal_posture"
                ).withStyle(WHISPER_STYLE);
                float tagScale = 0.58f;
                int scaledW = Math.round(font.width(tag) * tagScale);
                int textCol = staggered ? 0xFFFFF3C4 : 0xFFE5C99E;
                guiGraphics.pose().pushMatrix();
                try {
                    guiGraphics.pose().translate((screenWidth - scaledW) * 0.5f, barY + 6.0f);
                    guiGraphics.pose().scale(tagScale, tagScale);
                    guiGraphics.text(font, tag, 0, 0, textCol, true);
                } finally {
                    guiGraphics.pose().popMatrix();
                }
            }
        } finally {
            guiGraphics.pose().popMatrix();
        }
    }
}
