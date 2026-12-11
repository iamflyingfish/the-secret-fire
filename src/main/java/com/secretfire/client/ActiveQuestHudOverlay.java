package com.secretfire.client;

import com.secretfire.client.gfx.GfxBridge;
import com.secretfire.mixin.client.BossHealthOverlayAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;

/**
 * Compact volcanic-basalt top-left active quest tracker synchronized with the 4-chapter progression tree.
 * Automatically yields to F3 debug overlay, active Boss Bars, cinematics, and open GUI screens.
 */
public final class ActiveQuestHudOverlay {
    private static final int HUD_X = 10;
    private static final int HUD_Y = 10;
    private static final int MIN_BOX_W = 180;
    private static final int MAX_BOX_W = 216;
    private static final int BOX_H = 34;

    private static final int BG_BASALT = 0x8C141110;
    private static final int STRIPE_AMBER = 0xFFE09F3E;
    private static final int STRIPE_GOLD = 0xFFFFD166;
    private static final int BORDER_SUBTLE = 0x38E09F3E;
    private static final int BORDER_GOLD = 0x70FFD166;
    private static final int COLOR_TITLE = 0xFFF7EFE0;
    private static final int COLOR_TITLE_GOLD = 0xFFFFECAA;
    private static final int COLOR_SUBTITLE = 0xFFD9C5A5;

    private static String cachedNodeId = null;
    private static boolean cachedCompleting = false;
    private static long cachedGameTick = Long.MIN_VALUE;
    private static int cachedBoxW = MIN_BOX_W;
    private static Component cachedTitleComp = Component.empty();
    private static Component cachedSubComp = Component.empty();

    private ActiveQuestHudOverlay() {
    }

    public static void render(GuiGraphicsExtractor guiGraphics, Minecraft mc, float dt) {
        if (mc == null || mc.level == null || mc.player == null || mc.font == null) {
            return;
        }

        boolean debugOpen = isDebugOverlayOpen(mc);
        boolean bossVisible = hasActiveBossBar(mc);
        boolean allowVisible = GfxBridge.currentScreen(mc) == null
                && !debugOpen
                && !bossVisible
                && !ClientCosmicVisionState.isActive()
                && !OpeningMeteorRenderer.isCinematicCameraLocked()
                && !ClientOrbitalTransitState.isActive();

        QuestTrackerState.updateAnimations(dt, allowVisible);

        // Immediately skip drawing when F3 debug overlay, a screen, or the quest HUD toggle is off
        if (debugOpen || GfxBridge.currentScreen(mc) != null || !QuestTrackerState.isHudEnabled()) {
            return;
        }

        float alpha = QuestTrackerState.getMasterAlpha();
        if (alpha <= 0.01f) {
            return;
        }

        QuestTreeCatalog.QuestNode node = QuestTrackerState.getCurrentRenderNode();
        if (node == null) {
            return;
        }

        float swapAlpha = QuestTrackerState.getSwapFadeAlpha();
        float textAlpha = alpha * swapAlpha;
        boolean completing = QuestTrackerState.isShowingCompletionFlash();
        boolean pinned = !completing && QuestTrackerState.isNodePinned(node.id());
        float completionP = QuestTrackerState.getCompletionProgress();

        Font font = mc.font;
        long gameTick = mc.level.getGameTime();
        if (!node.id().equals(cachedNodeId) || completing != cachedCompleting || (gameTick - cachedGameTick) >= 5L || gameTick < cachedGameTick) {
            cachedNodeId = node.id();
            cachedCompleting = completing;
            cachedGameTick = gameTick;
            String rawTitle = node.title();
            String rawSub = completing
                    ? Component.translatable("hud.secretfire.quest.completed").getString()
                    : QuestTreeCatalog.formatHudObjective(node, QuestTrackerState.getSnapshot(), mc.player);

            int titleW = font.width(rawTitle);
            int subW = completing ? (10 + font.width(rawSub)) : font.width(rawSub);
            cachedBoxW = Mth.clamp(Math.max(titleW, subW) + 38, MIN_BOX_W, MAX_BOX_W);
            int maxTextW = cachedBoxW - 38;

            cachedTitleComp = Component.literal(fitToWidth(font, rawTitle, maxTextW));
            cachedSubComp = Component.literal(fitToWidth(font, rawSub, completing ? Math.max(16, maxTextW - 10) : maxTextW));
        }
        int boxW = cachedBoxW;

        // 1. Dark volcanic basalt backdrop (0x8C141110)
        int bgColor = scaleAlpha(BG_BASALT, alpha);
        guiGraphics.fill(HUD_X, HUD_Y, HUD_X + boxW, HUD_Y + BOX_H, bgColor);

        // Subtle completion warm gold wash sweeping gently across the left edge without harsh strobe
        if (completing) {
            float glowFade = Mth.clamp(1.0f - (completionP * 1.15f), 0.16f, 0.55f);
            int washLeft = scaleAlpha(0x52FFD166, glowFade * alpha * swapAlpha);
            int washRight = scaleAlpha(0x00FFD166, alpha);
            guiGraphics.fillGradient(HUD_X + 2, HUD_Y + 1, HUD_X + boxW - 1, HUD_Y + BOX_H - 1, washLeft, washRight);
        }

        // Crisp 1px quiet outline separating dark basalt card from obsidian biomes
        int outlineColor = scaleAlpha((completing || pinned) ? BORDER_GOLD : BORDER_SUBTLE, alpha);
        guiGraphics.outline(HUD_X, HUD_Y, boxW, BOX_H, outlineColor);

        // 2. Left 2px accent stripe (warm amber 0xFFE09F3E -> bright gold 0xFFFFD166 on completion/pinned)
        int stripeColor = scaleAlpha((completing || pinned) ? STRIPE_GOLD : STRIPE_AMBER, alpha);
        guiGraphics.fill(HUD_X, HUD_Y, HUD_X + 2, HUD_Y + BOX_H, stripeColor);

        // 1px brass rivets in the card's right corners: quiet handcrafted detail, never a glow.
        int rivetCol = scaleAlpha(pinned ? BORDER_GOLD : 0x66E09F3E, alpha);
        int rivetX = HUD_X + boxW - 4;
        guiGraphics.fill(rivetX, HUD_Y + 2, rivetX + 1, HUD_Y + 3, rivetCol);
        guiGraphics.fill(rivetX, HUD_Y + BOX_H - 3, rivetX + 1, HUD_Y + BOX_H - 2, rivetCol);

        if (pinned && textAlpha > 0.20f) {
            int pinCol = scaleAlpha(STRIPE_GOLD, textAlpha);
            guiGraphics.fill(HUD_X + boxW - 6, HUD_Y + 4, HUD_X + boxW - 3, HUD_Y + 7, pinCol);
        }

        // 3. 16x16 Quest item icon on the left
        if (textAlpha > 0.30f && !node.icon().isEmpty()) {
            guiGraphics.item(node.icon(), HUD_X + 8, HUD_Y + 9);
        }

        // 4. Crisp 1.0f vanilla font text rows (title + single-line concrete objective or checkmark)
        if (textAlpha > 0.04f) {
            int textX = HUD_X + 30;
            int titleY = HUD_Y + 7;
            int subY = HUD_Y + 19;

            int titleCol = scaleAlpha(completing ? COLOR_TITLE_GOLD : COLOR_TITLE, textAlpha);
            guiGraphics.text(font, cachedTitleComp, textX, titleY, titleCol, true);

            if (completing) {
                int goldCol = scaleAlpha(STRIPE_GOLD, textAlpha);
                drawPixelCheckmark(guiGraphics, textX, subY + 1, goldCol);
                guiGraphics.text(font, cachedSubComp, textX + 10, subY, goldCol, true);
            } else {
                int subCol = scaleAlpha(COLOR_SUBTITLE, textAlpha);
                guiGraphics.text(font, cachedSubComp, textX, subY, subCol, true);
            }
        }
    }

    private static void drawPixelCheckmark(GuiGraphicsExtractor g, int x, int y, int color) {
        g.fill(x, y + 3, x + 1, y + 5, color);
        g.fill(x + 1, y + 4, x + 2, y + 6, color);
        g.fill(x + 2, y + 3, x + 3, y + 5, color);
        g.fill(x + 3, y + 2, x + 4, y + 4, color);
        g.fill(x + 4, y + 1, x + 5, y + 3, color);
        g.fill(x + 5, y, x + 6, y + 2, color);
    }

    private static String fitToWidth(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || font.width(text) <= maxWidth) {
            return text != null ? text : "";
        }
        String ellipsis = "...";
        int allow = Math.max(8, maxWidth - font.width(ellipsis));
        return font.plainSubstrByWidth(text, allow) + ellipsis;
    }

    private static boolean isDebugOverlayOpen(Minecraft mc) {
        try {
            if (mc.getDebugOverlay() != null && mc.getDebugOverlay().showDebugScreen()) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            if (mc.debugEntries != null && mc.debugEntries.isOverlayVisible()) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean hasActiveBossBar(Minecraft mc) {
        BossHealthOverlay overlay = GfxBridge.bossOverlay(mc);
        if (overlay instanceof BossHealthOverlayAccessor accessor) {
            var events = accessor.secretfire$getEvents();
            return events != null && !events.isEmpty();
        }
        return false;
    }

    private static int scaleAlpha(int argb, float factor) {
        int baseAlpha = (argb >>> 24) & 0xFF;
        int scaled = Mth.clamp(Math.round(baseAlpha * Mth.clamp(factor, 0.0f, 1.0f)), 0, 255);
        return (scaled << 24) | (argb & 0x00FFFFFF);
    }
}
