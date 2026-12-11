package com.secretfire.client;

import com.secretfire.config.SecretFireConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * In-game basalt-and-brass settings screen for SecretFire QoL, visual comfort,
 * and exploration clarity toggles. Persists immediately to config/secretfire.json.
 */
public final class SecretFireConfigScreen extends Screen {
    private static final int ROW_H = 40;
    private static final int ROW_GAP = 6;
    private static final int PAD_X = 16;

    private static final int COL_BACKDROP = 0x9E090706;
    private static final int COL_PANEL_BG = 0xF51A1714;
    private static final int COL_WELL_BG = 0xFF13110F;
    private static final int COL_ROW_ALT = 0x44221D19;
    private static final int COL_ROW_HOVER = 0xFF25201B;
    private static final int COL_BORDER_OUTER = 0xFF0A0807;
    private static final int COL_BORDER_LIGHT = 0xFF38312B;
    private static final int COL_BORDER_DARK = 0xFF0F0D0B;
    private static final int COL_DIVIDER = 0xFF26211C;
    private static final int COL_BORDER_GOLD = 0xFFC9933E;
    private static final int COL_GOLD_BRIGHT = 0xFFE9BC62;
    private static final int COL_BORDER_MUTED = 0xFF302A24;
    private static final int COL_TITLE = 0xFFF5EBD6;
    private static final int COL_TEXT = 0xFFEDE1CA;
    private static final int COL_SUBTEXT = 0xFFA79B88;
    private static final int COL_TAB_IDLE = 0xFF9C907E;

    private final Screen parent;
    private final List<ConfigRow> visualOptions = new ArrayList<>();
    private final List<ConfigRow> gameplayOptions = new ArrayList<>();
    private final List<OptionRowWidget> rowWidgets = new ArrayList<>();
    private int activeTab = 0;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    private int viewportTop = 0;
    private int viewportBottom = 0;
    private final long openedAtNanos = System.nanoTime();
    private int panelW = 340;
    private int panelX;
    private int panelY;
    private int panelH;

    @FunctionalInterface
    private interface BooleanConsumer {
        void accept(boolean value);
    }

    private record ConfigRow(
            String keyPrefix,
            Supplier<Component> badgeText,
            BooleanSupplier isActiveTone,
            Runnable onActivate,
            BooleanSupplier nextSoundPositive
    ) {
        static ConfigRow toggle(String keyPrefix, BooleanSupplier getter, BooleanConsumer setter) {
            return new ConfigRow(
                    keyPrefix,
                    () -> Component.translatable(getter.getAsBoolean() ? "screen.secretfire.config.on" : "screen.secretfire.config.off"),
                    getter,
                    () -> setter.accept(!getter.getAsBoolean()),
                    getter
            );
        }
    }

    public SecretFireConfigScreen(Screen parent) {
        super(Component.translatable("screen.secretfire.config.title"));
        this.parent = parent;
        SecretFireConfig cfg = SecretFireConfig.get();
        visualOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.cold_mining",
                () -> cfg.enableColdMiningPenalty,
                v -> cfg.enableColdMiningPenalty = v
        ));
        visualOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.meteor_lock",
                () -> cfg.enableOpeningMeteorCameraLock,
                v -> cfg.enableOpeningMeteorCameraLock = v
        ));
        visualOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.screen_flashes",
                () -> cfg.enableCinematicScreenFlashes,
                v -> cfg.enableCinematicScreenFlashes = v
        ));
        visualOptions.add(new ConfigRow(
                "screen.secretfire.config.shake_scale",
                () -> cfg.cameraShakePercent <= 0
                        ? Component.translatable("screen.secretfire.config.off")
                        : Component.translatable("screen.secretfire.config.percent", cfg.cameraShakePercent),
                () -> cfg.cameraShakePercent > 0,
                () -> cfg.cameraShakePercent = switch (cfg.cameraShakePercent) {
                    case 100 -> 60;
                    case 60 -> 25;
                    case 25 -> 0;
                    default -> 100;
                },
                () -> cfg.cameraShakePercent > 0
        ));
        visualOptions.add(new ConfigRow(
                "screen.secretfire.config.particle_density",
                () -> switch (cfg.getParticleDensityMode()) {
                    case 0 -> Component.translatable("screen.secretfire.config.density.low");
                    case 1 -> Component.translatable("screen.secretfire.config.density.balanced");
                    default -> Component.translatable("screen.secretfire.config.density.high");
                },
                () -> cfg.getParticleDensityMode() > 0,
                () -> cfg.particleDensityMode = (cfg.getParticleDensityMode() + 2) % 3,
                () -> cfg.getParticleDensityMode() >= 1
        ));
        visualOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.surface_events",
                () -> cfg.enableSurfaceAmbientEvents,
                v -> cfg.enableSurfaceAmbientEvents = v
        ));
        visualOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.biome_banners",
                () -> cfg.enableBiomeArrivalBanners,
                v -> cfg.enableBiomeArrivalBanners = v
        ));
        visualOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.crit_feedback",
                () -> cfg.enableCombatCritFeedback,
                v -> cfg.enableCombatCritFeedback = v
        ));
        visualOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.quest_hud",
                QuestTrackerState::isHudEnabled,
                v -> {
                    if (QuestTrackerState.isHudEnabled() != v) {
                        QuestTrackerState.toggleHudEnabled();
                    }
                }
        ));
        visualOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.panorama",
                () -> cfg.enablePlanet9Panorama,
                v -> {
                    cfg.enablePlanet9Panorama = v;
                    SecretFirePanorama.setEnabled(v, net.minecraft.client.Minecraft.getInstance());
                }
        ));

        // --- Gameplay & Balance tab: the knobs pack authors and hardcore servers actually need ---
        gameplayOptions.add(new ConfigRow(
                "screen.secretfire.config.boss_health",
                () -> Component.translatable("screen.secretfire.config.percent", clampPercent(cfg.bossHealthPercent, 50, 300)),
                () -> cfg.bossHealthPercent > 100,
                () -> cfg.bossHealthPercent = cycleInt(cfg.bossHealthPercent, 50, 300,
                        new int[]{50, 75, 100, 150, 200, 300}),
                () -> clampPercent(cfg.bossHealthPercent, 50, 300) < 100
        ));
        gameplayOptions.add(new ConfigRow(
                "screen.secretfire.config.boss_damage",
                () -> Component.translatable("screen.secretfire.config.percent", clampPercent(cfg.bossDamagePercent, 50, 200)),
                () -> cfg.bossDamagePercent > 100,
                () -> cfg.bossDamagePercent = cycleInt(cfg.bossDamagePercent, 50, 200,
                        new int[]{50, 75, 100, 125, 150, 200}),
                () -> clampPercent(cfg.bossDamagePercent, 50, 200) < 100
        ));
        gameplayOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.boss_griefing",
                () -> cfg.enableBossBlockGriefing,
                v -> cfg.enableBossBlockGriefing = v
        ));
        gameplayOptions.add(new ConfigRow(
                "screen.secretfire.config.gravity_scale",
                () -> Component.translatable("screen.secretfire.config.percent", clampPercent(cfg.planet9GravityPercent, 0, 150)),
                () -> cfg.planet9GravityPercent > 0,
                () -> cfg.planet9GravityPercent = cycleInt(cfg.planet9GravityPercent, 0, 150,
                        new int[]{0, 50, 100, 150}),
                () -> clampPercent(cfg.planet9GravityPercent, 0, 150) > 0
        ));
        gameplayOptions.add(new ConfigRow(
                "screen.secretfire.config.cold_severity",
                () -> Component.translatable("screen.secretfire.config.percent", clampPercent(cfg.coldSeverityPercent, 0, 200)),
                () -> cfg.coldSeverityPercent > 0,
                () -> cfg.coldSeverityPercent = cycleInt(cfg.coldSeverityPercent, 0, 200,
                        new int[]{0, 50, 100, 150, 200}),
                () -> clampPercent(cfg.coldSeverityPercent, 0, 200) > 0
        ));
        gameplayOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.forge_boost",
                () -> cfg.enableOverworldForgeBoost,
                v -> cfg.enableOverworldForgeBoost = v
        ));
        gameplayOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.death_grace",
                () -> cfg.enableDeathRecoveryGrace,
                v -> cfg.enableDeathRecoveryGrace = v
        ));
        gameplayOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.codex_unlock_lore",
                () -> cfg.codexUnlockAllLore,
                v -> cfg.codexUnlockAllLore = v
        ));
        gameplayOptions.add(ConfigRow.toggle(
                "screen.secretfire.config.survival_voxel_morph",
                () -> cfg.enableSurvivalVoxelMorph,
                v -> cfg.enableSurvivalVoxelMorph = v
        ));
    }

    private static int clampPercent(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Truncates a label to the width it will actually occupy once bold is applied. Never returns a string
     * that overflows into the toggle badge; adds an ellipsis only when it actually cut something.
     */
    private String fitBold(Component label, int maxWidth) {
        String text = label.getString();
        if (font.width(label) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        int budget = Math.max(0, maxWidth - font.width(Component.literal(ellipsis).withStyle(s -> s.withBold(true))));
        StringBuilder clipped = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (font.width(Component.literal(clipped.toString() + c).withStyle(s -> s.withBold(true))) > budget) {
                break;
            }
            clipped.append(c);
        }
        return clipped.length() == 0 ? "" : clipped + ellipsis;
    }

    /** Cycles through an explicit preset ladder so every stored value is always one of the safe stops. */
    private static int cycleInt(int current, int min, int max, int[] ladder) {
        int value = clampPercent(current, min, max);
        for (int i = 0; i < ladder.length; i++) {
            if (ladder[i] == value) {
                return ladder[(i + 1) % ladder.length];
            }
        }
        return ladder[0];
    }

    private List<ConfigRow> activeOptions() {
        return activeTab == 0 ? visualOptions : gameplayOptions;
    }

    /** Wide windows get two columns; narrow or Large-GUI-scale windows fall back to one readable column. */
    public static int computeColumnCount(int screenWidth) {
        return screenWidth < 440 ? 1 : 2;
    }

    /** Extra content height that must be reachable by scrolling (0 when everything fits). */
    public static int computeMaxScroll(int contentHeight, int viewportHeight) {
        return Math.max(0, contentHeight - Math.max(1, viewportHeight));
    }

    private static final int ROW_MIN_H = 34;

    @Override
    protected void init() {
        super.init();
        this.clearWidgets();
        rowWidgets.clear();

        int maxPanelH = Math.max(200, this.height - 14);
        List<ConfigRow> shown = activeOptions();
        boolean twoColumns = computeColumnCount(this.width) == 2 && shown.size() > 5;
        int cols = twoColumns ? 2 : 1;
        this.panelW = twoColumns ? Math.min(580, this.width - 16) : Math.min(380, this.width - 16);
        int colGap = 10;
        int colCountRows = (shown.size() + cols - 1) / cols;
        int gap = maxPanelH < 320 ? 3 : ROW_GAP;
        // Rows keep a readable height; overflow scrolls instead of crushing the text.
        int rowH = ROW_H;
        int rowsH = colCountRows * (rowH + gap) - gap;
        this.panelH = Math.min(maxPanelH, 62 + rowsH + 38);
        this.panelX = (this.width - panelW) / 2;
        this.panelY = Math.max(7, (this.height - panelH) / 2);

        this.viewportTop = panelY + 60;
        this.viewportBottom = panelY + panelH - 36;
        this.maxScroll = computeMaxScroll(rowsH, viewportBottom - viewportTop);
        this.scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll);

        int innerW = panelW - PAD_X * 2;
        int cellW = twoColumns ? (innerW - colGap) / 2 : innerW;
        for (int i = 0; i < shown.size(); i++) {
            int col = twoColumns ? (i % 2) : 0;
            int row = twoColumns ? (i / 2) : i;
            int rx = panelX + PAD_X + col * (cellW + colGap);
            int ry = viewportTop + row * (rowH + gap) - scrollOffset;
            OptionRowWidget widget = new OptionRowWidget(rx, ry, cellW, rowH, shown.get(i), row, row < colCountRows - 1);
            widget.visible = ry >= viewportTop - 2 && ry + rowH <= viewportBottom + 2;
            rowWidgets.add(widget);
            addRenderableWidget(widget);
        }

        int tabW = Math.max(84, (innerW - 6) / 2);
        int tabY = panelY + 37;
        addRenderableWidget(new TabButton(panelX + PAD_X, tabY, tabW, 20, 0,
                Component.translatable("screen.secretfire.config.tab.visual")));
        addRenderableWidget(new TabButton(panelX + PAD_X + tabW + 6, tabY, tabW, 20, 1,
                Component.translatable("screen.secretfire.config.tab.gameplay")));

        int btnY = panelY + panelH - 30;
        int halfW = (innerW - 8) / 2;
        addRenderableWidget(new FooterButton(
                panelX + PAD_X, btnY, halfW, 22,
                Component.translatable("screen.secretfire.config.reset"),
                false,
                () -> {
                    SecretFireConfig cfg = SecretFireConfig.get();
                    cfg.enableColdMiningPenalty = true;
                    cfg.enableOpeningMeteorCameraLock = true;
                    cfg.enableCinematicScreenFlashes = true;
                    cfg.cameraShakePercent = 100;
                    cfg.particleDensityMode = 2;
                    cfg.enableSurfaceAmbientEvents = true;
                    cfg.enableBiomeArrivalBanners = true;
                    cfg.enableCombatCritFeedback = true;
                    cfg.enablePlanet9Panorama = true;
                    SecretFirePanorama.setEnabled(true, net.minecraft.client.Minecraft.getInstance());
                    cfg.bossHealthPercent = 100;
                    cfg.bossDamagePercent = 100;
                    cfg.enableBossBlockGriefing = true;
                    cfg.planet9GravityPercent = 100;
                    cfg.coldSeverityPercent = 100;
                    cfg.enableOverworldForgeBoost = true;
                    cfg.enableDeathRecoveryGrace = true;
                    cfg.codexUnlockAllLore = false;
                    cfg.enableSurvivalVoxelMorph = false;
                    if (!QuestTrackerState.isHudEnabled()) {
                        QuestTrackerState.toggleHudEnabled();
                    }
                    SecretFireConfig.save();
                    rebuildWidgets();
                }
        ));
        addRenderableWidget(new FooterButton(
                panelX + PAD_X + halfW + 8, btnY, halfW, 22,
                Component.translatable("screen.secretfire.config.done"),
                true,
                this::onClose
        ));
    }

    @Override
    public void onClose() {
        SecretFireConfig.save();
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(this.parent);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll <= 0) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        int next = Mth.clamp(scrollOffset - (int) Math.round(scrollY * 22.0), 0, maxScroll);
        if (next != scrollOffset) {
            scrollOffset = next;
            applyScrollToRows();
        }
        return true;
    }

    /** Moves existing widgets instead of pose-translating, so click hitboxes stay aligned with what is drawn. */
    private void applyScrollToRows() {
        List<ConfigRow> shown = activeOptions();
        boolean twoColumns = computeColumnCount(this.width) == 2 && shown.size() > 5;
        int cols = twoColumns ? 2 : 1;
        int colCountRows = (shown.size() + cols - 1) / cols;
        int gap = (this.height - 14) < 320 ? 3 : ROW_GAP;
        int rowH = ROW_H;
        for (int i = 0; i < rowWidgets.size(); i++) {
            int row = twoColumns ? (i / 2) : i;
            int ry = viewportTop + row * (rowH + gap) - scrollOffset;
            OptionRowWidget widget = rowWidgets.get(i);
            widget.setY(ry);
            widget.visible = ry >= viewportTop - 2 && ry + rowH <= viewportBottom + 2;
        }
        if (colCountRows <= 0) {
            maxScroll = 0;
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == com.mojang.blaze3d.platform.InputConstants.KEY_1 && activeTab != 0) {
            activeTab = 0;
            scrollOffset = 0;
            rebuildWidgets();
            return true;
        }
        if (key == com.mojang.blaze3d.platform.InputConstants.KEY_2 && activeTab != 1) {
            activeTab = 1;
            scrollOffset = 0;
            rebuildWidgets();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        guiGraphics.fill(0, 0, this.width, this.height, COL_BACKDROP);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        float t = Mth.clamp((System.nanoTime() - openedAtNanos) / 180_000_000.0f, 0.0f, 1.0f);
        float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);

        // Basalt stone slab frame with subtle drop shadow, stone bevel, and corner brass rivets.
        g.fill(panelX + 3, panelY + 3, panelX + panelW + 3, panelY + panelH + 3, 0x55000000);
        g.fill(panelX - 1, panelY - 1, panelX + panelW + 1, panelY + panelH + 1, COL_BORDER_OUTER);
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, COL_PANEL_BG);

        // Subtle deterministic basalt mineral grain across the outer frame
        for (int gy = panelY + 4; gy < panelY + panelH - 4; gy += 12) {
            for (int gx = panelX + 5; gx < panelX + panelW - 5; gx += 16) {
                int h = (gx * 73856093) ^ (gy * 19349663);
                if ((h & 7) == 0) {
                    g.fill(gx, gy, gx + 2, gy + 1, 0x183C342D);
                } else if ((h & 7) == 4) {
                    g.fill(gx, gy, gx + 2, gy + 1, 0x16090807);
                }
            }
        }

        // Stone bevel highlight (top/left) & shadow (bottom/right)
        g.fill(panelX, panelY, panelX + panelW, panelY + 1, COL_BORDER_LIGHT);
        g.fill(panelX, panelY, panelX + 1, panelY + panelH, COL_BORDER_LIGHT);
        g.fill(panelX, panelY + panelH - 1, panelX + panelW, panelY + panelH, COL_BORDER_DARK);
        g.fill(panelX + panelW - 1, panelY, panelX + panelW, panelY + panelH, COL_BORDER_DARK);

        // Brass L-corner fittings
        int arm = 6;
        g.fill(panelX, panelY, panelX + arm, panelY + 1, COL_BORDER_GOLD);
        g.fill(panelX, panelY, panelX + 1, panelY + arm, COL_BORDER_GOLD);
        g.fill(panelX + panelW - arm, panelY, panelX + panelW, panelY + 1, COL_BORDER_GOLD);
        g.fill(panelX + panelW - 1, panelY, panelX + panelW, panelY + arm, COL_BORDER_GOLD);
        g.fill(panelX, panelY + panelH - 1, panelX + arm, panelY + panelH, COL_BORDER_GOLD);
        g.fill(panelX, panelY + panelH - arm, panelX + 1, panelY + panelH, COL_BORDER_GOLD);
        g.fill(panelX + panelW - arm, panelY + panelH - 1, panelX + panelW, panelY + panelH, COL_BORDER_GOLD);
        g.fill(panelX + panelW - 1, panelY + panelH - arm, panelX + panelW, panelY + panelH, COL_BORDER_GOLD);

        int midX = panelX + panelW / 2;
        int goldSpan = Math.max(18, Math.round((panelW - 44) * ease));
        g.fill(midX - goldSpan / 2, panelY, midX + goldSpan / 2, panelY + 1, COL_GOLD_BRIGHT);

        Component titleComp = Component.translatable("screen.secretfire.config.title")
                .withStyle(s -> s.withBold(true));
        g.text(this.font, titleComp, midX - this.font.width(titleComp) / 2, panelY + 9, COL_TITLE, true);
        Component subComp = Component.translatable(activeTab == 0
                ? "screen.secretfire.config.tab.visual.hint"
                : "screen.secretfire.config.tab.gameplay.hint");
        String subText = this.font.plainSubstrByWidth(subComp.getString(), Math.max(40, panelW - 24));
        g.text(this.font, Component.literal(subText), midX - this.font.width(subText) / 2, panelY + 22, COL_SUBTEXT, false);

        // Recessed basalt well containing all option rows (replaces separate floating SaaS cards)
        int wellX = panelX + PAD_X - 4;
        int wellY = viewportTop - 3;
        int wellW = panelW - PAD_X * 2 + 8;
        int wellH = Math.max(16, viewportBottom - viewportTop + 6);
        g.fill(wellX, wellY, wellX + wellW, wellY + wellH, COL_WELL_BG);
        g.fill(wellX, wellY, wellX + wellW, wellY + 1, 0xFF0A0807);
        g.fill(wellX, wellY, wellX + 1, wellY + wellH, 0xFF0A0807);
        g.fill(wellX, wellY + wellH - 1, wellX + wellW, wellY + wellH, 0xFF2B2520);
        g.fill(wellX + wellW - 1, wellY, wellX + wellW, wellY + wellH, 0xFF2B2520);

        List<ConfigRow> shown = activeOptions();
        if (computeColumnCount(this.width) == 2 && shown.size() > 5) {
            int seamX = panelX + panelW / 2;
            g.fill(seamX, viewportTop + 3, seamX + 1, viewportBottom - 3, COL_DIVIDER);
        }

        super.extractRenderState(g, mouseX, mouseY, partialTick);

        // Thin brass scrollbar along the right rim of the basalt well when rows overflow.
        if (maxScroll > 0 && viewportBottom > viewportTop) {
            int trackX = panelX + panelW - PAD_X + 7;
            int trackH = viewportBottom - viewportTop;
            g.fill(trackX, viewportTop, trackX + 2, viewportBottom, 0x662B241E);
            int thumbH = Math.max(16, (int) ((long) trackH * trackH / (trackH + maxScroll)));
            float ratio = maxScroll > 0 ? (float) scrollOffset / maxScroll : 0.0f;
            int thumbY = viewportTop + Math.round((trackH - thumbH) * ratio);
            g.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, COL_BORDER_GOLD);
            g.fill(trackX, thumbY, trackX + 1, thumbY + thumbH, COL_GOLD_BRIGHT);
        }
    }

    /** Handcrafted Minecraft-style beveled stone/amber button with top catchlight and bottom shadow. */
    private static void drawBeveledStoneButton(
            GuiGraphicsExtractor g, int x, int y, int w, int h, boolean amberLit, boolean hovered
    ) {
        int outer = amberLit ? 0xFF140D06 : 0xFF0D0B09;
        int fill = amberLit
                ? (hovered ? 0xFF7B521A : 0xFF613E13)
                : (hovered ? 0xFF3A342F : 0xFF2B2723);
        int hi = amberLit
                ? (hovered ? 0xFFF2C56B : 0xFFD0983E)
                : (hovered ? 0xFF5A5149 : 0xFF474039);
        int lo = amberLit ? 0xFF351F08 : 0xFF161311;

        g.fill(x, y, x + w, y + h, outer);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
        g.fill(x + 1, y + 1, x + w - 1, y + 2, hi);
        g.fill(x + 1, y + 1, x + 2, y + h - 1, hi);
        g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, lo);
        g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, lo);
    }

    private final class OptionRowWidget extends AbstractWidget {
        private final ConfigRow option;
        private final int rowIndex;
        private final boolean hasDividerBelow;

        OptionRowWidget(int x, int y, int w, int h, ConfigRow option, int rowIndex, boolean hasDividerBelow) {
            super(x, y, w, h, Component.translatable(option.keyPrefix() + ".name"));
            this.option = option;
            this.rowIndex = rowIndex;
            this.hasDividerBelow = hasDividerBelow;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            boolean hovered = this.isHoveredOrFocused();
            boolean activeTone = option.isActiveTone().getAsBoolean();
            int x0 = getX();
            int y0 = getY();
            if (hovered) {
                g.fill(x0, y0, x0 + width, y0 + height, COL_ROW_HOVER);
                g.fill(x0, y0, x0 + width, y0 + 1, 0xFF42382E);
                g.fill(x0, y0 + height - 1, x0 + width, y0 + height, 0x88C9933E);
            } else {
                if ((rowIndex & 1) == 1) {
                    g.fill(x0, y0, x0 + width, y0 + height, COL_ROW_ALT);
                }
                if (hasDividerBelow) {
                    g.fill(x0 + 4, y0 + height - 1, x0 + width - 4, y0 + height, COL_DIVIDER);
                }
            }

            Component badge = option.badgeText().get();
            int badgeW = Math.max(48, font.width(badge) + 14);
            int badgeH = 18;
            int bx = x0 + width - badgeW - 6;
            int by = y0 + (height - badgeH) / 2;
            int maxTextW = Math.max(40, bx - (x0 + 8) - 6);

            // Every string renders at the native 1.0x font scale: no fractional scaling, no blur.
            // Measure the bold form: plainSubstrByWidth measures the unbolded glyphs, so a long title
            // widened after truncation and ran under the toggle badge.
            Component label = Component.translatable(option.keyPrefix() + ".name").withStyle(s -> s.withBold(true));
            String labelText = fitBold(label, maxTextW);
            boolean titleClipped = !labelText.equals(label.getString());
            Component labelComp = Component.literal(labelText).withStyle(s -> s.withBold(true));
            Component desc = Component.translatable(option.keyPrefix() + ".desc");
            boolean descClipped = false;

            if (height >= 36) {
                g.text(font, labelComp, x0 + 8, y0 + 5, COL_TEXT, true);
                List<FormattedCharSequence> lines = font.split(desc, maxTextW);
                int drawn = 0;
                for (int i = 0; i < lines.size() && drawn < 2; i++, drawn++) {
                    g.text(font, lines.get(i), x0 + 8, y0 + 17 + drawn * 10, COL_SUBTEXT, false);
                }
                descClipped = lines.size() > 2;
            } else if (height >= 28) {
                g.text(font, labelComp, x0 + 8, y0 + 5, COL_TEXT, true);
                String descText = font.plainSubstrByWidth(desc.getString(), Math.max(8, maxTextW - font.width("..."))) + "...";
                g.text(font, Component.literal(descText), x0 + 8, y0 + 17, COL_SUBTEXT, false);
                descClipped = true;
            } else {
                g.text(font, labelComp, x0 + 8, y0 + (height - 8) / 2, COL_TEXT, true);
                descClipped = true;
            }
            if (titleClipped || descClipped) {
                setTooltip(Tooltip.create(Component.literal(label.getString()).append("\n").append(desc)));
            } else {
                setTooltip(null);
            }

            drawBeveledStoneButton(g, bx, by, badgeW, badgeH, activeTone, hovered);
            Component badgeBold = badge.copy().withStyle(s -> s.withBold(true));
            int badgeTextCol = activeTone
                    ? 0xFFFFF2D0
                    : (hovered ? 0xFFE6DCCB : 0xFFB8AEA0);
            g.text(font, badgeBold, bx + (badgeW - font.width(badgeBold)) / 2, by + 5, badgeTextCol, true);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            option.onActivate().run();
            SecretFireConfig.save();
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
            boolean positive = option.nextSoundPositive().getAsBoolean();
            soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, positive ? 1.18f : 0.88f));
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    /** Header tab: selected tab carries the brass underline, the other stays quiet until hovered. */
    private final class TabButton extends AbstractWidget {
        private final int tabIndex;

        TabButton(int x, int y, int w, int h, int tabIndex, Component message) {
            super(x, y, w, h, message);
            this.tabIndex = tabIndex;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            boolean selected = activeTab == tabIndex;
            boolean hovered = this.isHoveredOrFocused();
            int x0 = getX();
            int y0 = getY();
            int bg = selected ? 0xFF241F1A : (hovered ? 0xFF201C18 : 0xFF151210);
            int fg = selected ? COL_TITLE : (hovered ? COL_TEXT : COL_TAB_IDLE);
            g.fill(x0, y0, x0 + width, y0 + height, COL_BORDER_OUTER);
            g.fill(x0 + 1, y0 + 1, x0 + width - 1, y0 + height - (selected ? 0 : 1), bg);
            // Stone/brass top bevel
            int topRim = selected ? COL_BORDER_GOLD : (hovered ? 0xFF4B423A : 0xFF2E2823);
            g.fill(x0 + 1, y0 + 1, x0 + width - 1, y0 + 2, topRim);
            g.fill(x0 + 1, y0 + 1, x0 + 2, y0 + height - 1, selected ? COL_BORDER_GOLD : 0xFF29241F);
            g.fill(x0 + width - 2, y0 + 1, x0 + width - 1, y0 + height - 1, selected ? 0xFF8A652A : 0xFF110E0C);
            if (selected) {
                g.fill(x0 + 6, y0 + height - 2, x0 + width - 6, y0 + height, COL_GOLD_BRIGHT);
            }
            Component msg = selected ? getMessage().copy().withStyle(s -> s.withBold(true)) : getMessage();
            g.text(font, msg, x0 + (width - font.width(msg)) / 2, y0 + (height - 8) / 2, fg, selected);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            if (activeTab == tabIndex) {
                return;
            }
            activeTab = tabIndex;
            rebuildWidgets();
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
            soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.06f));
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private final class FooterButton extends AbstractWidget {        private final boolean primary;
        private final Runnable action;

        FooterButton(int x, int y, int w, int h, Component message, boolean primary, Runnable action) {
            super(x, y, w, h, message);
            this.primary = primary;
            this.action = action;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            boolean hovered = this.isHoveredOrFocused();
            drawBeveledStoneButton(g, getX(), getY(), width, height, primary, hovered);
            int fg = primary ? 0xFFFFF4D8 : (hovered ? 0xFFEDE2CE : 0xFFC8BEAC);
            Component msg = getMessage();
            Component shownMsg = primary ? msg.copy().withStyle(s -> s.withBold(true)) : msg;
            g.text(font, shownMsg, getX() + (width - font.width(shownMsg)) / 2, getY() + (height - 8) / 2, fg, true);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            if (action != null) {
                action.run();
            }
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
            soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, primary ? 1.10f : 0.94f));
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
