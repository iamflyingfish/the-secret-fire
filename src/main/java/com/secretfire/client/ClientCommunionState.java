package com.secretfire.client;

import com.secretfire.client.gfx.GfxBridge;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.network.AskFirePayload;
import com.secretfire.network.CloseCommunionPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Manages the non-modal live HUD Communion session with breathing punctuation-aware text flow,
 * #FFD54F keyword emphasis, 4-character crystal/ember audio sync, and natural conversational options.
 */
public final class ClientCommunionState {
    public static final int EMBER_BEARER_THRESHOLD = 70;
    public static final double BASE_CHAR_MS = 34.0;
    public static final double KEYWORD_CHAR_MS = 48.0;
    public static final double PAUSE_COMMA_DASH_MS = 180.0;
    public static final double PAUSE_SENTENCE_MS = 420.0;
    public static final double PAUSE_ELLIPSIS_MS = 650.0;

    private static final double MAX_DISTANCE_SQ = 10.0 * 10.0;
    private static final FontDescription WHISPER_FONT =
            new FontDescription.Resource(Identifier.fromNamespaceAndPath("secretfire", "whisper"));
    private static final Style WHISPER_STYLE = Style.EMPTY.withFont(WHISPER_FONT);

    /** Words glowing gold in the fire's replies; one '|' separated list per language. */
    private static String[] sacredKeywords() {
        return com.secretfire.text.Tx.s("secretfire.communion.highlight_terms").split("\\|");
    }

    public static final int PANEL_PADDING_X = 8;
    public static final int PANEL_PADDING_Y = 7;
    public static final int OPTION_GAP = 3;
    public static final int DIVIDER_EXTRA_GAP = 6;
    public static final int REPLY_GAP = 24;

    private static boolean active = false;
    private static BlockPos firePos = null;
    private static String fullReplyText = "";
    private static double[] charRevealScheduleMs = new double[0];
    private static boolean[] charKeywordMask = new boolean[0];
    private static boolean replyCompleted = false;
    private static int lastSpokenCharBucket = 0;
    private static long lastCharAdvanceNanos = 0L;

    private static int bondScore = 0;
    private static long replyStartNanos = 0L;
    private static long openedAtNanos = 0L;
    private static boolean awaitingReply = false;
    private static boolean cursorUnlocked = false;
    private static boolean remote = false;

    private ClientCommunionState() {
    }

    public static void open(BlockPos pos, String initialText, int score, boolean isRemote) {
        initialText = com.secretfire.text.Tx.resolve(initialText);
        if (pos == null) {
            return;
        }
        boolean alreadyOpenSame = active && remote == isRemote && (isRemote || pos.equals(firePos));
        active = true;
        remote = isRemote;
        firePos = pos.immutable();
        bondScore = score;
        prepareReplySchedule(initialText != null ? initialText.trim() : "");
        awaitingReply = false;
        if (!alreadyOpenSame) {
            openedAtNanos = System.nanoTime();
            if (!isRemote) {
                ClientCameraFocus.beginFocus(pos);
            }
        } else if (openedAtNanos == 0L) {
            openedAtNanos = System.nanoTime();
        }
        Minecraft mc = Minecraft.getInstance();
        SecretFireSoundManager.ensureResonanceLoopPlaying(mc.getSoundManager());
    }

    public static void setReply(String text) {
        text = com.secretfire.text.Tx.resolve(text);
        if (!active) {
            return;
        }
        prepareReplySchedule(text != null ? text.trim() : "");
        awaitingReply = false;
    }

    private static void prepareReplySchedule(String text) {
        fullReplyText = text;
        replyStartNanos = System.nanoTime();
        lastCharAdvanceNanos = replyStartNanos;
        replyCompleted = text.isEmpty();
        lastSpokenCharBucket = 0;
        charKeywordMask = computeKeywordMask(text);
        charRevealScheduleMs = computeRevealScheduleMs(text, charKeywordMask);
    }

    public static void fastCompleteReply() {
        if (!active || fullReplyText.isEmpty()) {
            return;
        }
        replyCompleted = true;
        lastSpokenCharBucket = fullReplyText.length() / 4;
    }

    public static boolean isReplyFullyTyped() {
        if (!active || fullReplyText.isEmpty()) {
            return true;
        }
        return replyCompleted;
    }

    /**
     * Returns true when the Fire is actively outputting characters (pauses at commas/periods return false).
     */
    public static boolean isSpeakingNow() {
        if (!active || fullReplyText.isEmpty() || replyCompleted) {
            return false;
        }
        return (System.nanoTime() - lastCharAdvanceNanos) < 95_000_000L;
    }

    public static String getSpeakerTitle(int score) {
        if (score >= 70) {
            return com.secretfire.text.Tx.s("secretfire.communion.t007");
        }
        if (score >= 30) {
            return com.secretfire.text.Tx.s("secretfire.communion.t008");
        }
        return com.secretfire.text.Tx.s("secretfire.communion.t009");
    }

    public static void closeFromServer(String finalReply) {
        finalReply = com.secretfire.text.Tx.resolve(finalReply);
        releaseCursorIfUnlocked();
        active = false;
        remote = false;
        firePos = null;
        fullReplyText = "";
        replyCompleted = true;
        awaitingReply = false;
        ClientTranceState.begin(0);
        ClientCameraFocus.endFocus();
        if (finalReply != null && !finalReply.isBlank()) {
            ClientWhisperSubtitle.show(finalReply, 10, 48, 22);
        }
    }

    public static void closeAndNotifyServer() {
        BlockPos prevPos = firePos;
        boolean wasRemote = remote;
        releaseCursorIfUnlocked();
        active = false;
        remote = false;
        firePos = null;
        fullReplyText = "";
        replyCompleted = true;
        awaitingReply = false;
        ClientTranceState.begin(0);
        ClientCameraFocus.endFocus();

        Minecraft mc = Minecraft.getInstance();
        if (prevPos != null && mc.getConnection() != null) {
            com.secretfire.client.ClientNet.send(new CloseCommunionPayload(prevPos, wasRemote));
        }
    }

    public static void reset() {
        releaseCursorIfUnlocked();
        active = false;
        remote = false;
        firePos = null;
        fullReplyText = "";
        charRevealScheduleMs = new double[0];
        charKeywordMask = new boolean[0];
        replyCompleted = true;
        lastSpokenCharBucket = 0;
        bondScore = 0;
        replyStartNanos = 0L;
        openedAtNanos = 0L;
        awaitingReply = false;
    }

    public static float getOpenProgress() {
        if (!active || openedAtNanos == 0L) {
            return 1.0f;
        }
        double elapsedMs = Math.max(0.0, (System.nanoTime() - openedAtNanos) / 1_000_000.0);
        float t = Mth.clamp((float) (elapsedMs / 170.0), 0.0f, 1.0f);
        return 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
    }

    public static void tick(Minecraft mc) {
        if (!active) {
            releaseCursorIfUnlocked();
            return;
        }
        if (mc.level == null || mc.player == null || mc.player.isRemoved()) {
            reset();
            return;
        }

        if (!remote) {
            double dx = mc.player.getX() - (firePos.getX() + 0.5);
            double dy = mc.player.getY() - (firePos.getY() + 0.5);
            double dz = mc.player.getZ() - (firePos.getZ() + 0.5);
            if (dx * dx + dy * dy + dz * dz > MAX_DISTANCE_SQ) {
                closeAndNotifyServer();
                return;
            }
        }

        SecretFireSoundManager.ensureResonanceLoopPlaying(mc.getSoundManager());

        boolean screenOpen = GfxBridge.currentScreen(mc) != null;
        if (screenOpen) {
            cursorUnlocked = false;
            return;
        }
        boolean tabDown = GfxBridge.isKeyDown(InputConstants.KEY_TAB);
        setCursorUnlocked(mc, tabDown);
    }

    public static void setCursorUnlocked(Minecraft mc, boolean unlocked) {
        if (!active || GfxBridge.currentScreen(mc) != null) {
            unlocked = false;
        }
        if (unlocked == cursorUnlocked) {
            return;
        }
        cursorUnlocked = unlocked;
        if (unlocked) {
            mc.mouseHandler.releaseMouse();
        } else {
            mc.mouseHandler.grabMouse();
        }
    }

    private static void releaseCursorIfUnlocked() {
        if (!cursorUnlocked) {
            return;
        }
        cursorUnlocked = false;
        Minecraft mc = Minecraft.getInstance();
        if (GfxBridge.currentScreen(mc) == null) {
            mc.mouseHandler.grabMouse();
        }
    }

    public static boolean isActive() {
        return active;
    }

    public static boolean isCursorUnlocked() {
        return active && cursorUnlocked;
    }

    public static double toGuiX(Window win, double rawX) {
        return (rawX * win.getGuiScaledWidth()) / Math.max(1, win.getScreenWidth());
    }

    public static double toGuiY(Window win, double rawY) {
        return (rawY * win.getGuiScaledHeight()) / Math.max(1, win.getScreenHeight());
    }

    public static BlockPos getFirePos() {
        return firePos;
    }

    public static int getBondScore() {
        return bondScore;
    }

    private enum OptionId {
        ORIGIN,
        STRUCTURES,
        LANTERN,
        TRIAL,
        TRANSIT,
        EMBER_BEARER
    }

    private static List<OptionId> getVisibleOptions() {
        List<OptionId> list = new ArrayList<>(6);
        list.add(OptionId.ORIGIN);
        list.add(OptionId.STRUCTURES);
        if (resolveClientLanternState() >= 0) {
            list.add(OptionId.LANTERN);
        }
        list.add(OptionId.TRIAL);
        list.add(OptionId.TRANSIT);
        if (bondScore >= EMBER_BEARER_THRESHOLD) {
            list.add(OptionId.EMBER_BEARER);
        }
        return list;
    }

    public static int getOptionCount() {
        return getVisibleOptions().size();
    }

    public static int resolveClientLanternState() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null ? EmberLanternItem.resolveLanternState(mc.player) : -1;
    }

    public static String getOptionText(int index0) {
        List<OptionId> opts = getVisibleOptions();
        if (index0 < 0 || index0 >= opts.size()) {
            return "";
        }
        return switch (opts.get(index0)) {
            case ORIGIN -> com.secretfire.text.Tx.s("secretfire.communion.t010");
            case STRUCTURES -> com.secretfire.text.Tx.s("secretfire.communion.t011");
            case LANTERN -> com.secretfire.text.Tx.s("secretfire.communion.t012");
            case TRIAL -> com.secretfire.text.Tx.s("secretfire.communion.t013");
            case TRANSIT -> ClientDeadEarthState.isInDeadEarth()
                    ? com.secretfire.text.Tx.s("secretfire.communion.t014")
                    : com.secretfire.text.Tx.s("secretfire.communion.t015");
            case EMBER_BEARER -> com.secretfire.text.Tx.s("secretfire.communion.t017");
        };
    }

    public static String getOptionLabel(int index0) {
        String text = getOptionText(index0);
        return text.isEmpty() ? "" : "[" + (index0 + 1) + "] " + text;
    }

    public static boolean isTransitOption(int index0) {
        List<OptionId> opts = getVisibleOptions();
        return index0 >= 0 && index0 < opts.size() && opts.get(index0) == OptionId.TRANSIT;
    }

    public static boolean isLeaveOption(int index0) {
        return false;
    }

    public static boolean isEmberBearerOption(int index0) {
        List<OptionId> opts = getVisibleOptions();
        return index0 >= 0 && index0 < opts.size() && opts.get(index0) == OptionId.EMBER_BEARER;
    }

    public static boolean triggerOption(int oneBased) {
        if (!active || firePos == null) {
            return false;
        }
        List<OptionId> opts = getVisibleOptions();
        if (oneBased < 1 || oneBased > opts.size()) {
            return false;
        }

        SecretFireSoundManager.playOptionConfirmChime();
        SecretFireCoreRenderer.triggerChoiceSparkHalo(firePos);

        String preset = switch (opts.get(oneBased - 1)) {
            case ORIGIN -> "__PRESET_ORIGIN__";
            case STRUCTURES -> "__PRESET_STRUCTURES__";
            case LANTERN -> "__PRESET_LANTERN_ACTION__";
            case TRIAL -> "__PRESET_TRIAL__";
            case TRANSIT -> "__PRESET_ORBITAL_TRANSIT__";
            case EMBER_BEARER -> "__PRESET_EQUIP_GRACE__";
        };
        if (preset == null) {
            return false;
        }

        // Immediate 1-sentence living acknowledgment before server response arrives
        String immediateAck = switch (oneBased) {
            case 1 -> "Dinle...";
            case 2 -> com.secretfire.text.Tx.s("secretfire.communion.t018");
            case 3 -> com.secretfire.text.Tx.s("secretfire.communion.t019");
            case 4 -> com.secretfire.text.Tx.s("secretfire.communion.t020");
            case 5 -> com.secretfire.text.Tx.s("secretfire.communion.t021");
            case 7 -> com.secretfire.text.Tx.s("secretfire.communion.t022");
            default -> "...";
        };
        prepareReplySchedule(immediateAck);
        awaitingReply = true;

        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) {
            com.secretfire.client.ClientNet.send(new AskFirePayload(firePos, preset, remote));
        }
        return true;
    }

    public static String getFullReplyText() {
        return fullReplyText;
    }

    /**
     * Advances the punctuation-aware character reveal counter and fire pulse.
     */
    public static int computeVisibleCharCount() {
        if (fullReplyText.isEmpty()) {
            return 0;
        }
        if (replyCompleted) {
            return fullReplyText.length();
        }
        double elapsedMs = Math.max(0.0, (System.nanoTime() - replyStartNanos) / 1_000_000.0);
        int count = countRevealedChars(charRevealScheduleMs, elapsedMs);
        if (count >= fullReplyText.length()) {
            replyCompleted = true;
            count = fullReplyText.length();
        }
        int bucket = count / 4;
        if (bucket > lastSpokenCharBucket) {
            lastSpokenCharBucket = bucket;
            lastCharAdvanceNanos = System.nanoTime();
        }
        return count;
    }

    public static String computeVisibleReply() {
        if (awaitingReply && fullReplyText.isEmpty()) {
            return "...";
        }
        if (fullReplyText.isEmpty()) {
            return "";
        }
        int chars = computeVisibleCharCount();
        return fullReplyText.substring(0, Mth.clamp(chars, 0, fullReplyText.length()));
    }

    /**
     * Builds a styled Component with WHISPER_FONT where sacred concepts (İlk Kıvılcım, Sessiz Boşluk,
     * Gizli Ateş, Yemin, Kül, Ak Siper) are highlighted in warm gold (#FFD54F).
     */
    public static Component buildHighlightedComponent(String text, int baseRgb, int highlightRgb) {
        if (text == null || text.isEmpty()) {
            return Component.empty();
        }
        boolean[] mask = (text.equals(fullReplyText) && charKeywordMask.length == text.length())
                ? charKeywordMask
                : computeKeywordMask(text);

        Style baseStyle = WHISPER_STYLE.withColor(baseRgb & 0xFFFFFF);
        Style goldStyle = WHISPER_STYLE.withColor(highlightRgb & 0xFFFFFF);

        MutableComponent root = Component.empty();
        int n = text.length();
        int i = 0;
        while (i < n) {
            boolean isGold = mask[i];
            int j = i + 1;
            while (j < n && mask[j] == isGold) {
                j++;
            }
            root.append(Component.literal(text.substring(i, j)).withStyle(isGold ? goldStyle : baseStyle));
            i = j;
        }
        return root;
    }

    /**
     * Wraps the full highlighted text once so words never jump lines mid-word, then slices
     * the FormattedCharSequence list up to `visibleCharCount`.
     */
    public static List<FormattedCharSequence> buildStreamingWrappedLines(
            Font font,
            String fullText,
            int visibleCharCount,
            int maxWidth,
            int baseRgb,
            int highlightRgb
    ) {
        if (fullText == null || fullText.isEmpty() || visibleCharCount <= 0) {
            return List.of();
        }
        Component fullComp = buildHighlightedComponent(fullText, baseRgb, highlightRgb);
        List<FormattedCharSequence> fullLines = font.split(fullComp, maxWidth);
        if (visibleCharCount >= fullText.length()) {
            return fullLines;
        }
        int targetCodePoints = fullText.codePointCount(0, Mth.clamp(visibleCharCount, 0, fullText.length()));
        List<FormattedCharSequence> result = new ArrayList<>(fullLines.size());
        int[] remaining = new int[]{targetCodePoints};

        for (FormattedCharSequence line : fullLines) {
            if (remaining[0] <= 0) {
                break;
            }
            int lineCap = remaining[0];
            // Count how many code points this line has
            int[] lineCount = new int[]{0};
            line.accept((idx, style, cp) -> {
                lineCount[0]++;
                return true;
            });
            if (lineCap >= lineCount[0]) {
                result.add(line);
                remaining[0] -= lineCount[0];
            } else {
                final int limit = lineCap;
                result.add(sink -> {
                    int[] seen = new int[]{0};
                    return line.accept((idx, style, cp) -> {
                        if (seen[0] >= limit) {
                            return false;
                        }
                        seen[0]++;
                        return sink.accept(idx, style, cp);
                    });
                });
                remaining[0] = 0;
                break;
            }
        }
        return result;
    }

    public static boolean[] computeKeywordMask(String text) {
        int n = text != null ? text.length() : 0;
        boolean[] mask = new boolean[n];
        if (n == 0) {
            return mask;
        }
        String lower = normalizeTurkishLower(text);
        if (lower.length() != n) {
            lower = text.toLowerCase(Locale.ROOT);
        }

        for (String kw : sacredKeywords()) {
            int from = 0;
            while (from < lower.length()) {
                int idx = lower.indexOf(kw, from);
                if (idx < 0) {
                    break;
                }
                boolean validStart = (idx == 0) || !Character.isLetterOrDigit(text.charAt(idx - 1));
                if (validStart) {
                    int end = idx + kw.length();
                    // Extend across attached Turkish suffixes or apostrophes (e.g. Ateş'in, Küllerin)
                    while (end < n && (Character.isLetter(text.charAt(end)) || text.charAt(end) == '\'' || text.charAt(end) == '’')) {
                        end++;
                    }
                    for (int k = idx; k < end && k < n; k++) {
                        mask[k] = true;
                    }
                    from = end;
                } else {
                    from = idx + 1;
                }
            }
        }
        return mask;
    }

    private static String normalizeTurkishLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == 'İ') {
                sb.append('i');
            } else if (ch == 'I') {
                sb.append('ı');
            } else {
                sb.append(Character.toLowerCase(ch));
            }
        }
        return sb.toString();
    }

    public static double[] computeRevealScheduleMs(String text, boolean[] keywordMask) {
        int n = text != null ? text.length() : 0;
        double[] schedule = new double[n];
        double accMs = 0.0;
        for (int i = 0; i < n; i++) {
            boolean isKw = keywordMask != null && i < keywordMask.length && keywordMask[i];
            accMs += isKw ? KEYWORD_CHAR_MS : BASE_CHAR_MS;
            schedule[i] = accMs;

            char ch = text.charAt(i);
            if (ch == ',' || ch == '—' || ch == ';') {
                accMs += PAUSE_COMMA_DASH_MS;
            } else if (ch == '.') {
                boolean nextIsDot = (i + 1 < n) && text.charAt(i + 1) == '.';
                if (!nextIsDot) {
                    boolean isEllipsis = (i >= 2 && text.charAt(i - 1) == '.' && text.charAt(i - 2) == '.');
                    accMs += isEllipsis ? PAUSE_ELLIPSIS_MS : PAUSE_SENTENCE_MS;
                }
            } else if (ch == '?' || ch == '!') {
                accMs += PAUSE_SENTENCE_MS;
            }
        }
        return schedule;
    }

    public static int countRevealedChars(double[] schedule, double elapsedMs) {
        if (schedule == null || schedule.length == 0) {
            return 0;
        }
        int count = 0;
        while (count < schedule.length && schedule[count] <= elapsedMs) {
            count++;
        }
        return Math.max(1, count);
    }

    public static HudDialogueLayout computeLayout(int screenWidth, int screenHeight) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc != null ? mc.font : null;
        int optionCount = getOptionCount();
        int bottomMargin = Math.min(58, Math.max(26, screenHeight / 7));

        int maxTextWidth = 220;
        if (font != null) {
            maxTextWidth = 0;
            for (int i = 0; i < optionCount; i++) {
                int w = font.width(Component.literal(getOptionText(i)).withStyle(WHISPER_STYLE));
                if (w > maxTextWidth) {
                    maxTextWidth = w;
                }
            }
        }

        int desiredRowWidth = Math.max(280, maxTextWidth + 60);
        int maxAllowedInner = Math.max(1, screenWidth - PANEL_PADDING_X * 2 - 16);
        int innerWidth = Math.min(desiredRowWidth, maxAllowedInner);
        int panelWidth = innerWidth + PANEL_PADDING_X * 2;
        int panelLeftX = (screenWidth - panelWidth) / 2;

        int extraDividers = optionCount >= 7 ? 2 : 1;
        int fixedHeight = (optionCount - 1) * OPTION_GAP
                + extraDividers * DIVIDER_EXTRA_GAP + PANEL_PADDING_Y * 2;
        int availableHeight = Math.max(0, screenHeight - bottomMargin - 30 - fixedHeight);
        int rowHeight = Mth.clamp(availableHeight / optionCount, 14, 22);
        int optionsBlockHeight = optionCount * rowHeight
                + (optionCount - 1) * OPTION_GAP
                + extraDividers * DIVIDER_EXTRA_GAP;
        int panelHeight = optionsBlockHeight + PANEL_PADDING_Y * 2;
        int panelTopY = screenHeight - bottomMargin - panelHeight;
        int optionsTopY = panelTopY + PANEL_PADDING_Y;
        int replyBottomY = panelTopY - REPLY_GAP;

        return new HudDialogueLayout(
                panelLeftX,
                panelTopY,
                panelWidth,
                panelHeight,
                innerWidth,
                optionsTopY,
                rowHeight,
                replyBottomY,
                optionCount
        );
    }

    public static int hitTestOption(double mouseGuiX, double mouseGuiY, int screenWidth, int screenHeight) {
        if (!active) {
            return -1;
        }
        HudDialogueLayout layout = computeLayout(screenWidth, screenHeight);
        int rowLeft = layout.rowLeftX();
        if (mouseGuiX < rowLeft || mouseGuiX > rowLeft + layout.rowWidth()) {
            return -1;
        }
        for (int i = 0; i < layout.optionCount(); i++) {
            int rowY = layout.rowTopY(i);
            if (mouseGuiY >= rowY && mouseGuiY <= rowY + layout.rowHeight()) {
                return i;
            }
        }
        return -1;
    }

    public record HudDialogueLayout(
            int panelLeftX,
            int panelTopY,
            int panelWidth,
            int panelHeight,
            int rowWidth,
            int optionsTopY,
            int rowHeight,
            int replyBottomY,
            int optionCount
    ) {
        public int rowLeftX() {
            return panelLeftX + PANEL_PADDING_X;
        }

        public int panelBottomY() {
            return panelTopY + panelHeight;
        }

        public int rowTopY(int index) {
            int gapsBefore = index;
            int dividerBefore = 0;
            if (index >= 5) {
                dividerBefore++;
            }
            if (index >= 6) {
                dividerBefore++;
            }
            return optionsTopY
                    + index * rowHeight
                    + gapsBefore * OPTION_GAP
                    + dividerBefore * DIVIDER_EXTRA_GAP;
        }
    }
}
