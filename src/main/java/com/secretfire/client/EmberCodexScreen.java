package com.secretfire.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 9. Gezegen Rehber Kitabı (secretfire:ember_codex):
 * Responsive obsidian-bound field atlas (456x286 base pixel canvas) featuring:
 * - Native MC 26.3 AbstractWidget controls registered via addRenderableWidget(...) for left spine tabs,
 *   4x2 item slots, pagination buttons, and close button with settled hitboxes active immediately
 * - 3-stage physical tome opening animation (0-90ms sealed cover, 90-240ms hinge unfold, 180-320ms staggered tabs)
 *   plus 140ms shaded page-flip sweep across the central spine
 * - Single-source responsive layout fitting within (width - 56) x (height - 32) without text overflow
 */
public class EmberCodexScreen extends Screen {
    private static final Identifier SHEET_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/gui/planet9_codex_sheet.png");

    private static final int SHEET_W = 640;
    private static final int SHEET_H = 320;
    private static final int BOOK_W = 456;
    private static final int BOOK_H = 286;
    private static final int HALF_BOOK_W = BOOK_W / 2;

    private static final int UI_SLOT28_U = 480;
    private static final int UI_SLOT18_U = 512;
    private static final int UI_CLOSE_U = 534;
    private static final int UI_ICON16_U = 554;

    private static final int GRID_COLS = 4;
    private static final int GRID_ROWS = 4;
    private static final int ITEMS_PER_PAGE = GRID_COLS * GRID_ROWS;

    private static final int LEFT_PAGE_X = 22;
    private static final int LEFT_PAGE_W = 190;
    private static final int RIGHT_PAGE_X = 244;
    private static final int RIGHT_PAGE_W = 190;

    private static final int GRID_LEFT = LEFT_PAGE_X + 16;
    private static final int GRID_TOP = 76;
    private static final int GRID_PITCH_X = 43;
    private static final int GRID_PITCH_Y = 36;
    private static final int GRID_SLOT_SIZE = 28;
    private static final int GRID_BOTTOM = GRID_TOP + (GRID_ROWS - 1) * GRID_PITCH_Y + GRID_SLOT_SIZE;

    private static final int TAB_TOP_START = 14;
    private static final int TAB_PITCH = 28;
    private static final int TAB_H = 24;
    private static final int TAB_BASE_W = 24;
    private static final int TAB_HOVER_EXT = 4;
    private static final int TAB_ACTIVE_EXT = 6;

    private static final int NAV_Y = 246;
    private static final int NAV_W = 28;
    private static final int NAV_H = 18;

    // Search plate: catalog tabs sit under the header, the quest tree gets it under its own footer.
    static final int SEARCH_CATALOG_Y = 53;
    static final int SEARCH_QUEST_Y = 250;
    static final int SEARCH_H = 16;
    static final int BACK_BTN_X = LEFT_PAGE_X;
    static final int BACK_BTN_Y = 18;
    static final int BACK_BTN_W = 16;
    static final int BACK_BTN_H = 14;

    // Computed rather than inlined so every derived rectangle (EditBox, frame, layout tests) agrees with the renderer.
    static final int CLOSE_BTN_X = BOOK_W - 22;
    static final int CLOSE_BTN_Y = -16;
    static final int CLOSE_BTN_SIZE = 16;
    static final int CORNER_BRACKET_BOTTOM = 18;
    private static final int PIN_BTN_Y = 252;
    private static final int PIN_BTN_H = 17;

    // Cinematic first open: land -> frost melts into an amber shockwave -> 3D cover swing -> 3-leaf fan-out.
    private static final float OPEN_DURATION_MS = 1080.0f;
    private static final float STAGE1_END_MS = 360.0f;
    private static final float STAGE2_END_MS = 820.0f;
    private static final float STAGE3_START_MS = 700.0f;
    static final float FAST_REOPEN_END_MS = 260.0f;
    private static final float TAB_STAGGER_MS = 28.0f;
    private static final float PAGE_DURATION_MS = 300.0f;

    private static final float IMPACT_MS = 145.0f;
    private static final float CLASP_SPARK_MS = 235.0f;
    private static final float RIFT_BURST_MS = STAGE1_END_MS + 45.0f;
    private static final float SECOND_RUSTLE_MS = 740.0f;
    private static final float TRAUMA_DECAY_PER_SEC = 2.6f;

    // Single authored shake: trauma-squared so small taps barely move and the cover slam punches.
    private static final float SHAKE_AMP_X = 3.2f;
    private static final float SHAKE_AMP_Y = 2.4f;
    private static final float SHAKE_FREQ_X = 38.0f;
    private static final float SHAKE_FREQ_Y = 47.0f;

    private static final int MAX_PARTICLES = 72;

    private static final int INK_TITLE = 0xFF1A120B;
    private static final int INK_BODY = 0xFF281E14;
    private static final int INK_MUTED = 0xFF624A32;
    private static final int INK_ACCENT = 0xFF8C5112;

    private final int bondScore;
    private final String cosmicVow;
    private final boolean tyrantDefeated;
    private final boolean hasGrace;
    private final int starIronForged;
    private final Set<Integer> unlockedRecords;
    private final int rekindledCount;
    private final boolean eclipseCleared;
    private final Set<Integer> discoveredTablets;
    private final boolean watchmanKilledBeforeTruth;
    private final boolean mainHearthRekindled;
    private final int progressMask;
    private final int surfaceHearthsCount;
    private final QuestTreeCatalog.ProgressSnapshot questSnapshot;

    private List<CategoryData> categories;
    private boolean builtWithUnlockAllLore = com.secretfire.config.SecretFireConfig.get().codexUnlockAllLore;
    private final List<QuestTreeCatalog.QuestNode> questNodes;
    private final Map<Item, EntryRef> itemLookupMap = new HashMap<>();
    private final Set<Item> playerOwnedItems = new HashSet<>();
    private long lastOwnershipScanNanos = 0L;
    private final float[] tabHoverProgress;
    private final float[] slotHoverLift = new float[ITEMS_PER_PAGE];

    // Session memory: the codex re-opens exactly where the player left it, without replaying the full cover lift.
    private static int savedCategory = 0;
    private static int savedGridPage = 0;
    private static int savedSelectedSlot = 0;
    private static int savedQuestNodeIndex = -1;
    private static boolean hasOpenedInSession = false;

    private final ArrayDeque<NavState> navHistory = new ArrayDeque<>();

    private final List<CategoryTabWidget> tabWidgets = new ArrayList<>();
    private final List<CodexGridSlotWidget> slotWidgets = new ArrayList<>();
    private CodexPageNavWidget prevPageBtn;
    private CodexPageNavWidget nextPageBtn;
    private CodexCloseButtonWidget closeBtn;
    private CodexConfigButtonWidget configBtn;
    private CodexHudPinWidget hudPinBtn;
    private CodexBackButtonWidget backBtn;
    private EditBox searchBox;

    private int activeCategory = 0;
    private int gridPage = 0;
    private int selectedSlot = 0;
    private int selectedQuestNodeIndex = 0;
    private int nextActiveQuestNodeIndex = 0;
    private int activeRecipeVariant = 0;

    private String activeSearchQuery = "";
    private final List<SearchMatch> searchResults = new ArrayList<>();
    private int searchPage = 0;
    private int searchSelectedSlot = 0;
    private boolean suppressingSearchResponder = false;

    // Single source of truth for final settled screen bounds & responsive scale
    private int leftPos = 0;
    private int topPos = 0;
    private float uiScale = 1.0f;

    private long openedAtNanos = 0L;
    private long pageTurnAtNanos = 0L;
    private int pageTurnDir = 0;
    private int pageTurnLeafCount = 1;
    private long lastFrameNanos = 0L;
    private boolean playedOpenSound = false;
    private boolean playedClaspSound = false;
    private boolean playedSwingSound = false;

    // Opening choreography state: one-shot triggers so a re-render never double-fires a beat.
    private boolean triggeredImpactFx = false;
    private boolean triggeredClaspSparks = false;
    private boolean triggeredRiftBurst = false;
    private boolean playedSecondRustle = false;
    private boolean isFastReopen = false;
    private float bookTrauma = 0.0f;
    private float shakeClockSec = 0.0f;
    private float shakeX = 0.0f;
    private float shakeY = 0.0f;
    private float contentReveal = 0.0f;
    private float pageFlipSlideX = 0.0f;

    // Fixed pool + xorshift: zero allocation per frame, no GC hitches mid-animation.
    private final CodexParticle[] particles = new CodexParticle[MAX_PARTICLES];
    private final int[] freeParticles = new int[MAX_PARTICLES];
    private int freeParticleCount = MAX_PARTICLES;
    private int particleRng = 0x2F6E2B1;
    private float ambientSpawnAccumSec = 0.0f;

    private final HoverTarget frameTooltip = new HoverTarget();

    public EmberCodexScreen(
            int bondScore,
            String cosmicVow,
            boolean tyrantDefeated,
            boolean hasGrace,
            int starIronForged,
            List<Integer> unlockedRecords,
            int rekindledCount,
            boolean eclipseCleared,
            List<Integer> discoveredTablets,
            boolean watchmanKilledBeforeTruth,
            boolean mainHearthRekindled
    ) {
        this(bondScore, cosmicVow, tyrantDefeated, hasGrace, starIronForged, unlockedRecords,
                rekindledCount, eclipseCleared, discoveredTablets, watchmanKilledBeforeTruth, mainHearthRekindled, 0, 0);
    }

    public EmberCodexScreen(
            int bondScore,
            String cosmicVow,
            boolean tyrantDefeated,
            boolean hasGrace,
            int starIronForged,
            List<Integer> unlockedRecords,
            int rekindledCount,
            boolean eclipseCleared,
            List<Integer> discoveredTablets,
            boolean watchmanKilledBeforeTruth,
            boolean mainHearthRekindled,
            int progressMask,
            int surfaceHearthsCount
    ) {
        super(Component.translatable("item.secretfire.ember_codex"));
        this.bondScore = Math.max(0, bondScore);
        this.cosmicVow = cosmicVow != null ? cosmicVow : "";
        this.tyrantDefeated = tyrantDefeated;
        this.hasGrace = hasGrace;
        this.starIronForged = Math.max(0, starIronForged);
        this.unlockedRecords = unlockedRecords != null ? new HashSet<>(unlockedRecords) : new HashSet<>();
        this.rekindledCount = Math.min(3, Math.max(this.unlockedRecords.size(), Math.max(0, rekindledCount)));
        this.eclipseCleared = eclipseCleared;
        this.discoveredTablets = discoveredTablets != null ? new HashSet<>(discoveredTablets) : new HashSet<>();
        this.watchmanKilledBeforeTruth = watchmanKilledBeforeTruth;
        this.mainHearthRekindled = mainHearthRekindled;
        this.progressMask = progressMask;
        this.surfaceHearthsCount = Math.max(0, surfaceHearthsCount);
        boolean ch1Started = this.progressMask != 0
                || this.hasGrace
                || this.tyrantDefeated
                || this.mainHearthRekindled
                || !this.unlockedRecords.isEmpty()
                || !this.discoveredTablets.isEmpty()
                || this.surfaceHearthsCount > 0
                || QuestTrackerState.getSnapshot().chapterOneStarted();
        this.questSnapshot = new QuestTreeCatalog.ProgressSnapshot(
                this.progressMask,
                this.discoveredTablets.size(),
                this.surfaceHearthsCount,
                this.rekindledCount,
                this.tyrantDefeated,
                this.hasGrace,
                this.mainHearthRekindled,
                !this.unlockedRecords.isEmpty(),
                ch1Started
        );
        QuestTrackerState.syncFromCodex(
                this.progressMask,
                this.discoveredTablets.size(),
                this.surfaceHearthsCount,
                this.rekindledCount,
                this.tyrantDefeated,
                this.hasGrace,
                this.mainHearthRekindled,
                !this.unlockedRecords.isEmpty(),
                ch1Started
        );
        this.categories = buildCategories();
        this.questNodes = QuestTreeCatalog.getNodes();
        this.nextActiveQuestNodeIndex = QuestTreeCatalog.computeCodexHighlightIndex(this.questSnapshot);
        int pinnedIdx = QuestTreeCatalog.indexOfId(QuestTrackerState.getPinnedNodeId());
        this.selectedQuestNodeIndex = (pinnedIdx >= 0 && !isNodeDone(this.questNodes.get(pinnedIdx)))
                ? pinnedIdx
                : this.nextActiveQuestNodeIndex;
        this.tabHoverProgress = new float[this.categories.size()];
        initParticlePool();
        restoreSessionState();
        this.tabHoverProgress[Math.max(0, Math.min(activeCategory, this.tabHoverProgress.length - 1))] = 1.0f;
        indexItemNavigationTargets();
    }

    /**
     * Restores the last visited page of this play session, clamping every value against the current
     * catalog so content edits between visits can never throw or point at a missing slot.
     */
    private void restoreSessionState() {
        int cat = Mth.clamp(savedCategory, 0, Math.max(0, categories.size() - 1));
        this.activeCategory = cat;
        this.gridPage = 0;
        this.selectedSlot = 0;
        if (cat > 0) {
            CategoryData catData = categories.get(cat);
            int totalPages = Math.max(1, (catData.entries.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
            this.gridPage = Mth.clamp(savedGridPage, 0, totalPages - 1);
            int pageStart = this.gridPage * ITEMS_PER_PAGE;
            int pageCount = Math.min(ITEMS_PER_PAGE, catData.entries.size() - pageStart);
            this.selectedSlot = Mth.clamp(savedSelectedSlot, 0, Math.max(0, pageCount - 1));
        }
        if (savedQuestNodeIndex >= 0 && savedQuestNodeIndex < this.questNodes.size()
                && !isNodeDone(this.questNodes.get(savedQuestNodeIndex))) {
            this.selectedQuestNodeIndex = savedQuestNodeIndex;
        }
    }

    private NavState currentNavState() {
        return new NavState(activeCategory, gridPage, selectedSlot, selectedQuestNodeIndex);
    }

    private void pushHistory() {
        if (getElapsedOpenMs() < OPEN_DURATION_MS) {
            return;
        }
        NavState cur = currentNavState();
        NavState top = navHistory.peek();
        if (top == null || !top.equals(cur)) {
            navHistory.push(cur);
            while (navHistory.size() > 32) {
                navHistory.removeLast();
            }
        }
    }

    private boolean navigateBack() {
        if (navHistory.isEmpty()) {
            return false;
        }
        clearSearchStateQuietly(true);
        NavState prev = navHistory.pop();
        int cat = Mth.clamp(prev.category(), 0, categories.size() - 1);
        activeCategory = cat;
        if (cat > 0) {
            CategoryData catData = categories.get(cat);
            int totalPages = Math.max(1, (catData.entries.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
            gridPage = Mth.clamp(prev.gridPage(), 0, totalPages - 1);
            int pageStart = gridPage * ITEMS_PER_PAGE;
            int pageCount = Math.min(ITEMS_PER_PAGE, catData.entries.size() - pageStart);
            selectedSlot = Mth.clamp(prev.selectedSlot(), 0, Math.max(0, pageCount - 1));
        }
        selectedQuestNodeIndex = Mth.clamp(prev.questNodeIndex(), 0, Math.max(0, questNodes.size() - 1));
        activeRecipeVariant = 0;
        syncPageWidgets();
        triggerPageMotion(-1, prev.category() != cat ? 3 : 1);
        playPageSound(0.94f);
        return true;
    }

    private void saveSessionState() {
        savedCategory = activeCategory;
        savedGridPage = gridPage;
        savedSelectedSlot = selectedSlot;
        savedQuestNodeIndex = selectedQuestNodeIndex;
    }

    @Override
    public void onClose() {
        saveSessionState();
        super.onClose();
    }

    private void indexItemNavigationTargets() {
        for (int c = 0; c < categories.size(); c++) {
            List<CodexEntry> entries = categories.get(c).entries;
            for (int e = 0; e < entries.size(); e++) {
                CodexEntry entry = entries.get(e);
                if (entry.recipeTarget != null && entry.recipeTarget != Items.AIR) {
                    itemLookupMap.putIfAbsent(entry.recipeTarget, new EntryRef(c, e / ITEMS_PER_PAGE, e % ITEMS_PER_PAGE));
                }
                if (!entry.icon.isEmpty()) {
                    itemLookupMap.putIfAbsent(entry.icon.getItem(), new EntryRef(c, e / ITEMS_PER_PAGE, e % ITEMS_PER_PAGE));
                }
            }
        }
    }

    @Override
    protected void init() {
        super.init();
        String preservedSearch = this.searchBox != null ? this.searchBox.getValue() : this.activeSearchQuery;
        boolean hadSearchFocus = this.searchBox != null && this.searchBox.isFocused();
        int preservedSearchPage = this.searchPage;
        int preservedSearchSlot = this.searchSelectedSlot;
        boolean catalogRebuilt = false;

        // The settings gear restores this same screen instance, so a toggle of the lore switch is
        // picked up here: rebuild the catalog, then clamp every index instead of resetting the reader.
        boolean currentUnlockAllLore = com.secretfire.config.SecretFireConfig.get().codexUnlockAllLore;
        if (currentUnlockAllLore != this.builtWithUnlockAllLore) {
            this.builtWithUnlockAllLore = currentUnlockAllLore;
            this.categories = buildCategories();
            this.itemLookupMap.clear();
            indexItemNavigationTargets();
            this.activeCategory = Mth.clamp(this.activeCategory, 0, Math.max(0, this.categories.size() - 1));
            int entryCount = this.categories.get(this.activeCategory).entries.size();
            int maxPage = Math.max(0, (entryCount - 1) / ITEMS_PER_PAGE);
            this.gridPage = Mth.clamp(this.gridPage, 0, maxPage);
            int onPage = Math.max(1, Math.min(ITEMS_PER_PAGE, entryCount - this.gridPage * ITEMS_PER_PAGE));
            this.selectedSlot = Mth.clamp(this.selectedSlot, 0, onPage - 1);
            catalogRebuilt = true;
        }
        clearWidgets();
        tabWidgets.clear();
        slotWidgets.clear();

        if (openedAtNanos == 0L) {
            if (hasOpenedInSession) {
                // Re-open in the same session: skip the cover lift, keep a lively ember flare + one leaf (~260ms).
                isFastReopen = true;
                openedAtNanos = System.nanoTime() - (long) (STAGE2_END_MS * 1_000_000.0f);
                playedClaspSound = true;
                playedSwingSound = true;
                triggeredImpactFx = true;
                triggeredClaspSparks = true;
                triggeredRiftBurst = true;
                playedSecondRustle = true;
                spawnRiftEmberBurst(10);
            } else {
                isFastReopen = false;
                openedAtNanos = System.nanoTime();
            }
            hasOpenedInSession = true;
        }
        lastFrameNanos = System.nanoTime();

        updateLayoutMetrics();

        // Register 7 native left-spine category tab widgets via addRenderableWidget(...)
        for (int i = 0; i < categories.size(); i++) {
            CategoryTabWidget tab = new CategoryTabWidget(i);
            tab.setTooltipDelay(Duration.ZERO);
            tabWidgets.add(tab);
            addRenderableWidget(tab);
        }

        // Register 4x2 grid slot widgets
        for (int i = 0; i < ITEMS_PER_PAGE; i++) {
            CodexGridSlotWidget slot = new CodexGridSlotWidget(i);
            slotWidgets.add(slot);
            addRenderableWidget(slot);
        }

        // Register pagination, close, settings gear, and HUD-pin widgets
        this.prevPageBtn = addRenderableWidget(new CodexPageNavWidget(-1, Component.translatable("codex.secretfire.prev_page")));
        this.nextPageBtn = addRenderableWidget(new CodexPageNavWidget(1, Component.translatable("codex.secretfire.next_page")));
        this.closeBtn = addRenderableWidget(new CodexCloseButtonWidget());
        this.configBtn = addRenderableWidget(new CodexConfigButtonWidget());
        this.hudPinBtn = addRenderableWidget(new CodexHudPinWidget());
        this.backBtn = addRenderableWidget(new CodexBackButtonWidget());
        syncBackButtonState();

        this.searchBox = new EditBox(this.font, 0, 0, 100, 14, Component.translatable("codex.secretfire.search_hint"));
        this.searchBox.setMaxLength(32);
        this.searchBox.setBordered(false);
        this.searchBox.setTextShadow(false);
        this.searchBox.setTextColor(0xFF281A0E);
        this.searchBox.setTextColorUneditable(0xFF6B5237);
        // Keep vanilla hint empty because EditBox draws hints with a forced drop shadow; we render it shadowless.
        this.searchBox.setHint(Component.empty());
        this.searchBox.setResponder(this::onSearchQueryChanged);
        addRenderableWidget(this.searchBox);

        if (preservedSearch != null && !preservedSearch.isEmpty()) {
            this.suppressingSearchResponder = true;
            try {
                this.searchBox.setValue(preservedSearch);
            } finally {
                this.suppressingSearchResponder = false;
            }
            if (!preservedSearch.isBlank()) {
                this.activeSearchQuery = preservedSearch.trim();
                if (catalogRebuilt || this.searchResults.isEmpty()) {
                    rebuildSearchResults(this.activeSearchQuery);
                }
                this.searchPage = preservedSearchPage;
                this.searchSelectedSlot = preservedSearchSlot;
            }
        }
        if (hadSearchFocus) {
            this.setFocused(this.searchBox);
            this.searchBox.setFocused(true);
        }

        syncWidgetBounds();
        syncPageWidgets();

        if (!playedOpenSound) {
            playedOpenSound = true;
            playClickSound(0.74f);
        }
    }

    @Override
    protected void repositionElements() {
        super.repositionElements();
        updateLayoutMetrics();
        syncPageWidgets();
    }

    /**
     * Computes responsive book size bounded within (width - 56) x (height - 32),
     * locking settled widget hitboxes even while the opening animation is in flight.
     */
    private void updateLayoutMetrics() {
        float availW = Math.max(200.0f, this.width - 56.0f);
        float availH = Math.max(150.0f, this.height - 32.0f);
        this.uiScale = Mth.clamp(Math.min(availW / BOOK_W, availH / BOOK_H), 0.50f, 1.0f);
        int scaledW = Math.round(BOOK_W * this.uiScale);
        int scaledH = Math.round(BOOK_H * this.uiScale);
        int minLeft = Math.round(32.0f * this.uiScale);
        this.leftPos = Math.max(minLeft, Math.round(34.0f + (availW - scaledW) * 0.5f));
        this.topPos = Math.round(16.0f + (availH - scaledH) * 0.5f);
        syncWidgetBounds();
    }

    private void syncWidgetBounds() {
        if (tabWidgets.isEmpty()) {
            return;
        }
        int hitLocalX = -(TAB_BASE_W + TAB_ACTIVE_EXT);
        int hitLocalW = TAB_BASE_W + TAB_ACTIVE_EXT;
        for (int i = 0; i < tabWidgets.size(); i++) {
            int localY = TAB_TOP_START + i * TAB_PITCH;
            tabWidgets.get(i).setRectangle(
                    Math.max(2, Math.round(hitLocalW * uiScale)),
                    Math.max(2, Math.round(TAB_H * uiScale)),
                    toScreenX(hitLocalX),
                    toScreenY(localY)
            );
        }
        for (int i = 0; i < slotWidgets.size(); i++) {
            int col = i % GRID_COLS;
            int row = i / GRID_COLS;
            int sx = GRID_LEFT + col * GRID_PITCH_X;
            int sy = GRID_TOP + row * GRID_PITCH_Y;
            slotWidgets.get(i).setRectangle(
                    Math.max(4, Math.round(28 * uiScale)),
                    Math.max(4, Math.round(28 * uiScale)),
                    toScreenX(sx),
                    toScreenY(sy)
            );
        }
        int navY = getEffectiveNavY();
        if (prevPageBtn != null) {
            prevPageBtn.setRectangle(
                    Math.max(4, Math.round(NAV_W * uiScale)),
                    Math.max(4, Math.round(NAV_H * uiScale)),
                    toScreenX(LEFT_PAGE_X + 6),
                    toScreenY(navY)
            );
        }
        if (nextPageBtn != null) {
            nextPageBtn.setRectangle(
                    Math.max(4, Math.round(NAV_W * uiScale)),
                    Math.max(4, Math.round(NAV_H * uiScale)),
                    toScreenX(LEFT_PAGE_X + LEFT_PAGE_W - NAV_W - 6),
                    toScreenY(navY)
            );
        }
        if (closeBtn != null) {
            closeBtn.setRectangle(
                    Math.max(4, Math.round(CLOSE_BTN_SIZE * uiScale)),
                    Math.max(4, Math.round(CLOSE_BTN_SIZE * uiScale)),
                    toScreenX(CLOSE_BTN_X),
                    toScreenY(CLOSE_BTN_Y)
            );
        }
        if (configBtn != null) {
            configBtn.setRectangle(
                    Math.max(4, Math.round(CLOSE_BTN_SIZE * uiScale)),
                    Math.max(4, Math.round(CLOSE_BTN_SIZE * uiScale)),
                    toScreenX(CLOSE_BTN_X - 20),
                    toScreenY(CLOSE_BTN_Y)
            );
        }
        if (hudPinBtn != null) {
            hudPinBtn.setRectangle(
                    Math.max(8, Math.round(RIGHT_PAGE_W * uiScale)),
                    Math.max(4, Math.round(PIN_BTN_H * uiScale)),
                    toScreenX(RIGHT_PAGE_X),
                    toScreenY(PIN_BTN_Y)
            );
        }
        if (searchBox != null) {
            // Single source of truth shared by the EditBox itself, its plate frame and the layout tests.
            int[] searchBounds = getSearchBoxLocalBounds(activeCategory);
            int iconPad = 15;
            int rightPad = 16;
            int textYOffset = Math.max(0, Math.round((SEARCH_H * uiScale - 8.0f) * 0.5f));
            searchBox.setRectangle(
                    Math.max(24, Math.round((searchBounds[2] - iconPad - rightPad) * uiScale)),
                    Math.max(8, Math.round(10 * uiScale)),
                    toScreenX(searchBounds[0] + iconPad),
                    toScreenY(searchBounds[1]) + textYOffset
            );
            searchBox.visible = getElapsedOpenMs() >= STAGE3_START_MS + 80.0f;
            searchBox.active = searchBox.visible;
        }
        if (backBtn != null) {
            backBtn.setRectangle(
                    Math.max(6, Math.round(BACK_BTN_W * uiScale)),
                    Math.max(6, Math.round(BACK_BTN_H * uiScale)),
                    toScreenX(BACK_BTN_X),
                    toScreenY(BACK_BTN_Y)
            );
        }
    }

    /**
     * Book-local rectangle of the search plate as {x, y, w, h}. Catalog tabs keep it directly under the
     * header; the quest tree gets it under its own footer so it never covers a node or the progress line.
     */
    static int[] getSearchBoxLocalBounds(int category) {
        return new int[]{LEFT_PAGE_X, category == 0 ? SEARCH_QUEST_Y : SEARCH_CATALOG_Y, LEFT_PAGE_W, SEARCH_H};
    }

    /** Vertical offset from the search plate top to its centered text baseline. */
    private int searchPlateTextOffset() {
        return 4;
    }

    private void syncBackButtonState() {
        if (backBtn == null) {
            return;
        }
        boolean show = !navHistory.isEmpty();
        backBtn.visible = show;
        backBtn.active = show;
    }

    /**
     * Rebuilds the set of item types the player carries at most four times a second, so recipe
     * ingredients can be marked as already owned without scanning the inventory every frame.
     */
    private void refreshPlayerOwnedItems(long nowNanos) {
        if (nowNanos - lastOwnershipScanNanos < 250_000_000L) {
            return;
        }
        lastOwnershipScanNanos = nowNanos;
        playerOwnedItems.clear();
        LocalPlayer player = this.minecraft != null ? this.minecraft.player : null;
        if (player == null) {
            return;
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty()) {
                playerOwnedItems.add(st.getItem());
            }
        }
    }

    private void drawOwnedPip(GuiGraphicsExtractor g, int x, int y, float alpha) {
        g.fill(x, y, x + 4, y + 4, withAlpha(0xFF142A1E, alpha));
        g.fill(x + 1, y + 1, x + 4, y + 4, withAlpha(0xFF4BE08A, alpha));
    }

    private void drawCrossLinkDot(GuiGraphicsExtractor g, int x, int y, float alpha) {
        g.fill(x, y, x + 2, y + 2, withAlpha(0xFF6B4A18, alpha));
        g.fill(x, y, x + 2, y + 1, withAlpha(0xFFE5B34A, alpha));
    }

    /** Catalog items are navigable when the lookup map knows them; feedback must match that truth. */
    private boolean isCrossLinkable(ItemStack stack) {
        return stack != null && !stack.isEmpty() && itemLookupMap.containsKey(stack.getItem());
    }

    private QuestTreeCatalog.QuestNode getSelectedQuestNode() {
        if (questNodes.isEmpty()) {
            return null;
        }
        int idx = Mth.clamp(selectedQuestNodeIndex, 0, questNodes.size() - 1);
        return questNodes.get(idx);
    }

    private boolean isSearchActive() {
        return activeSearchQuery != null && !activeSearchQuery.isBlank();
    }

    private int getEffectiveNavY() {
        return (activeCategory == 0 && isSearchActive()) ? 230 : NAV_Y;
    }

    private SearchMatch getSelectedSearchMatch() {
        if (!isSearchActive() || searchResults.isEmpty()) {
            return null;
        }
        int idx = searchPage * ITEMS_PER_PAGE + searchSelectedSlot;
        return (idx >= 0 && idx < searchResults.size()) ? searchResults.get(idx) : null;
    }

    private QuestTreeCatalog.QuestNode getActiveDisplayedQuestNode() {
        if (isSearchActive()) {
            SearchMatch match = getSelectedSearchMatch();
            return match != null ? match.questNode() : null;
        }
        return activeCategory == 0 ? getSelectedQuestNode() : null;
    }

    private void clearSearchStateQuietly(boolean dropFocus) {
        activeSearchQuery = "";
        searchResults.clear();
        searchPage = 0;
        searchSelectedSlot = 0;
        activeRecipeVariant = 0;
        if (searchBox != null) {
            if (!searchBox.getValue().isEmpty()) {
                suppressingSearchResponder = true;
                try {
                    searchBox.setValue("");
                } finally {
                    suppressingSearchResponder = false;
                }
            }
            if (dropFocus) {
                searchBox.setFocused(false);
                if (this.getFocused() == searchBox) {
                    this.setFocused(null);
                }
            }
        }
    }

    private void clearSearchQuery() {
        clearSearchStateQuietly(true);
        syncPageWidgets();
    }

    private void syncHudPinWidgetState() {
        if (hudPinBtn == null) {
            return;
        }
        QuestTreeCatalog.QuestNode node = getActiveDisplayedQuestNode();
        boolean showPin = node != null && !isNodeDone(node);
        hudPinBtn.visible = showPin;
        hudPinBtn.active = showPin;
    }

    private void syncPageWidgets() {
        syncBackButtonState();
        syncWidgetBounds();
        if (isSearchActive()) {
            syncHudPinWidgetState();
            int totalPages = Math.max(1, (searchResults.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
            searchPage = Mth.clamp(searchPage, 0, totalPages - 1);
            int pageStart = searchPage * ITEMS_PER_PAGE;
            int pageCount = searchResults.isEmpty() ? 0 : Math.min(ITEMS_PER_PAGE, searchResults.size() - pageStart);
            searchSelectedSlot = Mth.clamp(searchSelectedSlot, 0, Math.max(0, pageCount - 1));

            for (int i = 0; i < slotWidgets.size(); i++) {
                boolean present = i < pageCount;
                slotWidgets.get(i).visible = present;
                slotWidgets.get(i).active = present;
            }
            if (prevPageBtn != null) {
                prevPageBtn.visible = totalPages > 1;
                prevPageBtn.active = searchPage > 0;
            }
            if (nextPageBtn != null) {
                nextPageBtn.visible = totalPages > 1;
                nextPageBtn.active = searchPage < totalPages - 1;
            }
            return;
        }
        if (activeCategory == 0) {
            for (CodexGridSlotWidget slotWidget : slotWidgets) {
                slotWidget.visible = false;
                slotWidget.active = false;
            }
            if (prevPageBtn != null) {
                prevPageBtn.visible = false;
                prevPageBtn.active = false;
            }
            if (nextPageBtn != null) {
                nextPageBtn.visible = false;
                nextPageBtn.active = false;
            }
            syncHudPinWidgetState();
            return;
        }

        syncHudPinWidgetState();

        CategoryData cat = categories.get(activeCategory);
        int totalPages = Math.max(1, (cat.entries.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
        gridPage = Mth.clamp(gridPage, 0, totalPages - 1);
        int pageStart = gridPage * ITEMS_PER_PAGE;
        int pageCount = Math.min(ITEMS_PER_PAGE, cat.entries.size() - pageStart);
        selectedSlot = Mth.clamp(selectedSlot, 0, Math.max(0, pageCount - 1));

        for (int i = 0; i < slotWidgets.size(); i++) {
            boolean present = i < pageCount;
            slotWidgets.get(i).visible = present;
            slotWidgets.get(i).active = present;
        }
        if (prevPageBtn != null) {
            prevPageBtn.visible = totalPages > 1;
            prevPageBtn.active = gridPage > 0;
        }
        if (nextPageBtn != null) {
            nextPageBtn.visible = totalPages > 1;
            nextPageBtn.active = gridPage < totalPages - 1;
        }
    }

    private int toScreenX(float localX) {
        return this.leftPos + Math.round(localX * this.uiScale);
    }

    private int toScreenY(float localY) {
        return this.topPos + Math.round(localY * this.uiScale);
    }

    private double toSettledLocalX(double screenX) {
        return (screenX - this.leftPos) / Math.max(0.1f, this.uiScale);
    }

    private double toSettledLocalY(double screenY) {
        return (screenY - this.topPos) / Math.max(0.1f, this.uiScale);
    }

    private float getElapsedOpenMs() {
        if (openedAtNanos == 0L) {
            return OPEN_DURATION_MS;
        }
        return Math.max(0.0f, (System.nanoTime() - openedAtNanos) / 1_000_000.0f);
    }

    /** Total length of the opening currently in flight (short on session re-opens). */
    private float getOpenDurationMs() {
        return OPEN_DURATION_MS;
    }

    private boolean isOpening() {
        return getElapsedOpenMs() < getOpenDurationMs();
    }

    private void skipOpeningAnimation() {
        if (isOpening()) {
            // Any click or key lands the book instantly; the settle frame is already authored.
            openedAtNanos = System.nanoTime() - (long) ((getOpenDurationMs() + 120.0f) * 1_000_000.0f);
            playedClaspSound = true;
            playedSwingSound = true;
            triggeredImpactFx = true;
            triggeredClaspSparks = true;
            triggeredRiftBurst = true;
            playedSecondRustle = true;
            bookTrauma = 0.0f;
            shakeX = 0.0f;
            shakeY = 0.0f;
        }
    }

    private void addBookTrauma(float amount) {
        bookTrauma = Mth.clamp(bookTrauma + amount, 0.0f, 1.0f);
    }

    /** Trauma-squared sine shake: returns 0 the instant trauma is gone, so nothing jitters at rest. */
    static float computeTraumaShakeOffset(float trauma, float timeSec, float freq, float maxAmplitude) {
        float t = Mth.clamp(trauma, 0.0f, 1.0f);
        return t * t * maxAmplitude * Mth.sin(timeSec * freq);
    }

    /**
     * How far a cover strip lifts toward the camera mid-swing. 0 at the tips (flat), max 16px at the
     * outer edge mid-rotation, and always 0 at the spine so the hinge never detaches.
     */
    static float computePerspectiveFlare(float theta, float normalizedDistFromSpine) {
        double pastHalf = Mth.clamp(theta, 0.0f, Mth.PI) - Mth.HALF_PI;
        double distortion = Mth.clamp(1.0 - pastHalf * pastHalf / (1.4 * 1.4), 0.0, 1.0);
        return (float) (Math.sin(theta) * distortion * Mth.clamp(normalizedDistFromSpine, 0.0f, 1.0f) * 16.0);
    }

    /** Diagonal entrance ripple for the 4x4 grid; visual only, hitboxes never move. */
    static float computeSlotEntranceProgress(float elapsedMs, int slotIndex) {
        if (elapsedMs >= OPEN_DURATION_MS) {
            return 1.0f;
        }
        int col = slotIndex % GRID_COLS;
        int row = slotIndex / GRID_COLS;
        float startMs = STAGE3_START_MS + (col + row) * 14.0f;
        return easeOutCubic(Mth.clamp((elapsedMs - startMs) / 160.0f, 0.0f, 1.0f));
    }

    /** Golden light sweep running outward from the spine as the content inks in. */
    static float computeInkSweepProgress(float elapsedMs) {
        return easeOutCubic(Mth.clamp((elapsedMs - STAGE3_START_MS) / (OPEN_DURATION_MS - STAGE3_START_MS), 0.0f, 1.0f));
    }

    private float getOpenProgress() {
        return Mth.clamp(getElapsedOpenMs() / OPEN_DURATION_MS, 0.0f, 1.0f);
    }

    private float getContentAlpha() {
        return Mth.clamp(contentReveal, 0.0f, 1.0f);
    }

    private float getTabSlideProgress(int index) {
        float elapsedMs = getElapsedOpenMs();
        float startMs = STAGE3_START_MS + index * TAB_STAGGER_MS;
        if (elapsedMs <= startMs) {
            return 0.0f;
        }
        float p = Mth.clamp((elapsedMs - startMs) / 140.0f, 0.0f, 1.0f);
        return easeOutCubic(p);
    }

    private float getPageFlipProgress() {
        if (pageTurnAtNanos == 0L) {
            return 1.0f;
        }
        float elapsedMs = Math.max(0.0f, (System.nanoTime() - pageTurnAtNanos) / 1_000_000.0f);
        return Mth.clamp(elapsedMs / PAGE_DURATION_MS, 0.0f, 1.0f);
    }

    // Ember / frost particle system (fixed pool, book-local space)

    private static final class CodexParticle {
        private boolean active;
        private float x;
        private float y;
        private float vx;
        private float vy;
        private float age;
        private float life;
        private float size;
        private int color;
        private boolean ambient;
    }

    private void initParticlePool() {
        for (int i = 0; i < MAX_PARTICLES; i++) {
            particles[i] = new CodexParticle();
            freeParticles[i] = i;
        }
        freeParticleCount = MAX_PARTICLES;
    }

    /** Xorshift32 in [0, 1): deterministic, branch-light and completely allocation free. */
    private float nextRandFloat() {
        int x = particleRng;
        x ^= x << 13;
        x ^= x >>> 17;
        x ^= x << 5;
        particleRng = x;
        return (x >>> 8) / 16777216.0f;
    }

    private float nextRandRange(float min, float max) {
        return min + (max - min) * nextRandFloat();
    }

    private void spawnParticle(float x, float y, float vx, float vy, float life, float size, int color, boolean ambient) {
        if (freeParticleCount <= 0) {
            return;
        }
        int idx = freeParticles[--freeParticleCount];
        CodexParticle p = particles[idx];
        p.active = true;
        p.x = x;
        p.y = y;
        p.vx = vx;
        p.vy = vy;
        p.age = 0.0f;
        p.life = life;
        p.size = size;
        p.color = color;
        p.ambient = ambient;
    }

    private void recycleParticle(int idx) {
        particles[idx].active = false;
        freeParticles[freeParticleCount++] = idx;
    }

    /** Cold frost ring kicked out when the heavy tome lands. */
    private void spawnImpactFrostBurst(int cx, int cy) {
        for (int ring = 0; ring < 2; ring++) {
            int count = ring == 0 ? 12 : 9;
            for (int i = 0; i < count; i++) {
                float ang = (float) (i * Mth.TWO_PI / count) + nextRandRange(-0.08f, 0.08f);
                float speed = (ring == 0 ? 0.12f : 0.19f) * nextRandRange(0.75f, 1.25f);
                int color = ring == 0 ? 0xFFC4E8FF : 0xFF8FCBF2;
                spawnParticle(cx, cy, Mth.cos(ang) * speed, Mth.sin(ang) * speed * 0.55f,
                        nextRandRange(0.32f, 0.52f), nextRandRange(1.0f, 2.0f), color, false);
            }
        }
    }

    /** Brass splinters spraying off the clasp lip as it pops open. */
    private void spawnClaspSparks(int x, int y) {
        for (int i = 0; i < 10; i++) {
            float ang = nextRandRange(-0.55f, 0.55f);
            float speed = nextRandRange(0.34f, 0.62f);
            spawnParticle(x, y + i * 2.4f - 12.0f, speed, Mth.sin(ang) * speed * 0.45f,
                    nextRandRange(0.24f, 0.42f), nextRandRange(1.0f, 2.0f),
                    i % 3 == 0 ? 0xFFFFF0B0 : 0xFFFFC457, false);
        }
    }

    /** Rift eruption: embers climb out of the spine crack and drift up past the top edge. */
    private void spawnRiftEmberBurst(int count) {
        for (int i = 0; i < count; i++) {
            float y = nextRandRange(24.0f, BOOK_H - 40.0f);
            float vx = nextRandRange(-0.075f, 0.075f);
            float vy = nextRandRange(-0.34f, -0.13f);
            float life = nextRandRange(0.55f, 1.05f);
            int color = i % 4 == 0 ? 0xFFFFF3C0 : (i % 3 == 0 ? 0xFFFFB246 : 0xFFE27A22);
            spawnParticle(HALF_BOOK_W + nextRandRange(-7.0f, 7.0f), y, vx, vy, life, nextRandRange(1.0f, 2.0f), color, false);
        }
    }

    /**
     * Ambient motes ride a closed loop strictly OUTSIDE the book rectangle, so the parchment,
     * the 4x4 grid and every tooltip stay pixel-clean.
     */
    private void spawnAmbientMote() {
        float x;
        float y;
        float vx;
        float vy;
        float life = nextRandRange(0.9f, 1.6f);
        float size = nextRandRange(1.0f, 2.0f);
        int color = nextRandFloat() < 0.22f ? 0xFF9CC9D8 : 0xFFE9A552;
        if (nextRandFloat() < 0.5f) {
            // Outer margins to the left or right of the tome.
            boolean left = nextRandFloat() < 0.5f;
            x = left ? nextRandRange(-44.0f, -10.0f) : nextRandRange(BOOK_W + 10.0f, BOOK_W + 44.0f);
            y = nextRandRange(-20.0f, BOOK_H + 34.0f);
            vx = left ? nextRandRange(-0.04f, -0.012f) : nextRandRange(0.012f, 0.04f);
            vy = nextRandRange(-0.12f, -0.03f);
        } else {
            // Above or below the rim.
            boolean above = nextRandFloat() < 0.5f;
            x = nextRandRange(-40.0f, BOOK_W + 40.0f);
            y = above ? nextRandRange(-36.0f, -10.0f) : nextRandRange(BOOK_H + 10.0f, BOOK_H + 40.0f);
            vx = nextRandRange(-0.03f, 0.03f);
            vy = above ? nextRandRange(-0.11f, -0.04f) : nextRandRange(0.03f, 0.09f);
        }
        spawnParticle(x, y, vx, vy, life, size, color, true);
    }

    private void tickParticles(float dt, float elapsedMs) {
        float step = Math.min(dt, 0.05f);
        for (int i = 0; i < MAX_PARTICLES; i++) {
            CodexParticle p = particles[i];
            if (!p.active) {
                continue;
            }
            p.age += step;
            if (p.age >= p.life) {
                recycleParticle(i);
                continue;
            }
            float drift = p.ambient ? 1.6f : 1.9f;
            p.x += p.vx * step * 60.0f + (float) Math.sin(p.age * 5.2f + i) * drift * step * 60.0f * 0.12f;
            p.y += p.vy * step * 60.0f;
            if (p.ambient) {
                p.vy = Mth.lerp(step * 2.4f, p.vy, p.vy - 0.012f);
            } else {
                p.vy = Mth.lerp(step * 1.8f, p.vy, p.vy - 0.035f);
            }
        }

        ambientSpawnAccumSec += step;
        float interval = isOpening() ? 0.035f : 0.13f;
        while (ambientSpawnAccumSec >= interval) {
            ambientSpawnAccumSec -= interval;
            float budget = 0.34f;
            float used = 0.0f;
            for (int i = 0; i < MAX_PARTICLES && used < budget; i++) {
                if (particles[i].active && particles[i].ambient) {
                    used += 1.0f;
                }
            }
            if (used < budget * MAX_PARTICLES) {
                spawnAmbientMote();
            }
        }
    }

    private void renderParticles(GuiGraphicsExtractor g, boolean ambientOnly, float alpha) {
        for (int i = 0; i < MAX_PARTICLES; i++) {
            CodexParticle p = particles[i];
            if (!p.active || p.ambient != ambientOnly) {
                continue;
            }
            float t = Mth.clamp(p.age / Math.max(0.001f, p.life), 0.0f, 1.0f);
            float fadeIn = smoothstep(0.0f, 0.14f, t);
            float fadeOut = 1.0f - smoothstep(0.6f, 1.0f, t);
            float a = fadeIn * fadeOut * alpha;
            if (a <= 0.02f) {
                continue;
            }
            int col = withAlpha(p.color, a);
            int x = Math.round(p.x);
            int y = Math.round(p.y);
            if (ambientOnly) {
                if (p.size > 1.5f) {
                    g.fill(x - 1, y, x + 1, y + 1, withAlpha(p.color, a * 0.28f));
                }
                g.fill(x, y, x + 1, y + 1, col);
            } else {
                // Rising embers leave a one-pixel trail instead of a hard dot.
                g.fill(x, y + 1, x + 1, y + 3, withAlpha(p.color, a * 0.25f));
                if (p.size > 1.5f) {
                    g.fill(x - 1, y, x + 2, y + 1, col);
                } else {
                    g.fill(x, y, x + 1, y + 1, col);
                }
            }
        }
    }

    /** Authored 7x7 magnifier on the pixel grid: ring, one-pixel gap, then a diagonal handle. */
    private void drawSearchGlyph(GuiGraphicsExtractor g, int x, int y, int color, float alpha) {
        g.fill(x + 1, y, x + 5, y + 1, withAlpha(color, alpha));
        g.fill(x + 1, y + 4, x + 5, y + 5, withAlpha(color, alpha));
        g.fill(x, y + 1, x + 1, y + 4, withAlpha(color, alpha));
        g.fill(x + 5, y + 1, x + 6, y + 4, withAlpha(color, alpha));
        int tip = withAlpha(blendColor(color, 0xFFFFFFFF, 0.25f), alpha);
        g.fill(x + 2, y + 1, x + 4, y + 2, tip);
        g.fill(x + 1, y + 2, x + 2, y + 3, tip);
        g.fill(x + 5, y + 5, x + 6, y + 6, withAlpha(color, alpha));
        g.fill(x + 6, y + 6, x + 8, y + 8, withAlpha(color, alpha));
        g.fill(x + 7, y + 7, x + 8, y + 8, withAlpha(color, alpha));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * Advances the opening timeline: one-shot beats (thud, clasp, ember eruption, second rustle),
     * trauma decay, shake offsets, particle life and the content/leaf easing the renderer reads.
     */
    private void updateOpeningChoreography(float elapsedMs, float dt) {
        boolean full = !isFastReopen;
        float durationMs = getOpenDurationMs();

        if (full && !triggeredImpactFx && elapsedMs >= IMPACT_MS) {
            triggeredImpactFx = true;
            addBookTrauma(0.20f);
            spawnImpactFrostBurst(HALF_BOOK_W, BOOK_H / 2);
            playClickSound(0.58f);
        }
        if (full && !triggeredClaspSparks && elapsedMs >= CLASP_SPARK_MS) {
            triggeredClaspSparks = true;
            spawnClaspSparks(HALF_BOOK_W + 8, BOOK_H / 2);
            playClickSound(1.44f);
        }
        if (full && !triggeredRiftBurst && elapsedMs >= RIFT_BURST_MS) {
            triggeredRiftBurst = true;
            addBookTrauma(0.13f);
            spawnRiftEmberBurst(14);
        }
        if (!playedClaspSound && elapsedMs >= 175.0f) {
            playedClaspSound = true;
            playClickSound(1.36f);
        }
        if (!playedSwingSound && elapsedMs >= STAGE1_END_MS) {
            playedSwingSound = true;
            playBookOpenSound();
        }
        if (full && !playedSecondRustle && elapsedMs >= SECOND_RUSTLE_MS) {
            playedSecondRustle = true;
            playPageSound(1.16f);
        }

        if (bookTrauma > 0.0f) {
            shakeClockSec += dt;
            bookTrauma = Mth.clamp(bookTrauma - TRAUMA_DECAY_PER_SEC * dt, 0.0f, 1.0f);
            shakeX = Math.round(computeTraumaShakeOffset(bookTrauma, shakeClockSec, SHAKE_FREQ_X, SHAKE_AMP_X));
            shakeY = Math.round(computeTraumaShakeOffset(bookTrauma, shakeClockSec, SHAKE_FREQ_Y, SHAKE_AMP_Y));
        } else {
            shakeX = 0.0f;
            shakeY = 0.0f;
        }

        tickParticles(dt, elapsedMs);

        float flipP = getPageFlipProgress();
        pageFlipSlideX = (1.0f - easeOutCubic(flipP)) * pageTurnDir * 3.0f;
        if (isFastReopen) {
            // Re-open starts at the settled spread, so the ink only needs a short soft fade.
            contentReveal = easeOutCubic(Mth.clamp((elapsedMs - STAGE2_END_MS) / (FAST_REOPEN_END_MS + 100.0f), 0.0f, 1.0f));
        } else {
            contentReveal = elapsedMs >= durationMs
                    ? 1.0f
                    : easeOutCubic(Mth.clamp((elapsedMs - STAGE3_START_MS) / (durationMs - STAGE3_START_MS), 0.0f, 1.0f));
        }
    }

    /** Three leaves peel away from the spine in a quick fan, each one 50ms behind the last. */
    private void renderOpeningLeafFan(GuiGraphicsExtractor g, float elapsedMs) {
        float[] starts = {650.0f, 700.0f, 750.0f};
        for (int i = 0; i < starts.length; i++) {
            float p = Mth.clamp((elapsedMs - starts[i]) / 250.0f, 0.0f, 1.0f);
            if (p <= 0.002f || p >= 0.998f) {
                continue;
            }
            g.pose().pushMatrix();
            // Slight per-leaf tilt spreads the fan so the leaves read as separate sheets, not one blur.
            g.pose().translate(HALF_BOOK_W, (i - 1) * 2.0f);
            g.pose().rotate((i - 1) * 0.012f);
            g.pose().translate(-HALF_BOOK_W, -(i - 1) * 2.0f);
            renderCylindricalTurningLeaf(g, p, 1);
            g.pose().popMatrix();
        }
    }

    /** Warm light band gliding from the spine out across both pages as the ink settles. */
    private void renderInkSweep(GuiGraphicsExtractor g, float elapsedMs) {
        if (isFastReopen || elapsedMs < STAGE3_START_MS || elapsedMs >= OPEN_DURATION_MS) {
            return;
        }
        float sweep = computeInkSweepProgress(elapsedMs);
        float fade = Mth.sin(Mth.clamp((elapsedMs - STAGE3_START_MS) / (OPEN_DURATION_MS - STAGE3_START_MS), 0.0f, 1.0f) * Mth.PI);
        if (fade <= 0.02f) {
            return;
        }
        int center = Math.round(Mth.lerp(sweep, (float) HALF_BOOK_W, (float) (BOOK_W - 24)));
        int left = Math.round(Mth.lerp(sweep, (float) HALF_BOOK_W, 24.0f));
        g.fill(center - 9, 16, center + 9, BOOK_H - 16, withAlpha(0x1EFFE296, fade));
        g.fill(center - 1, 16, center + 2, BOOK_H - 16, withAlpha(0x2AFFF7D8, fade));
        g.fill(left - 9, 16, left + 9, BOOK_H - 16, withAlpha(0x14FFE296, fade));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        float dimAlpha = Mth.clamp(getElapsedOpenMs() / 220.0f, 0.0f, 1.0f);
        guiGraphics.fill(0, 0, this.width, this.height, withAlpha(0x9407090F, easeOutCubic(dimAlpha)));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        updateLayoutMetrics();

        long nowNanos = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.016f : Mth.clamp((nowNanos - lastFrameNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastFrameNanos = nowNanos;

        float elapsedMs = getElapsedOpenMs();
        updateOpeningChoreography(elapsedMs, dt);
        if (searchBox != null) {
            boolean showSearch = elapsedMs >= STAGE3_START_MS + 80.0f;
            searchBox.visible = showSearch;
            searchBox.active = showSearch;
        }

        float contentAlpha = getContentAlpha();
        float flipP = getPageFlipProgress();
        float flipEase = easeOutCubic(flipP);
        float tabRate = 1.0f - (float) Math.exp(-dt * 24.0);
        for (int i = 0; i < tabWidgets.size(); i++) {
            boolean act = (i == activeCategory);
            boolean hov = tabWidgets.get(i).isHoveredOrFocused();
            float target = act ? 1.0f : (hov ? 1.0f : 0.0f);
            tabHoverProgress[i] = Mth.lerp(tabRate, tabHoverProgress[i], target);
        }

        boolean searching = isSearchActive();
        CategoryData cat = categories.get(activeCategory);
        int totalPages = searching
                ? Math.max(1, (searchResults.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE)
                : Math.max(1, (cat.entries.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
        int pageStart = (searching ? searchPage : gridPage) * ITEMS_PER_PAGE;
        int pageCount = searching
                ? (searchResults.isEmpty() ? 0 : Math.min(ITEMS_PER_PAGE, searchResults.size() - pageStart))
                : Math.min(ITEMS_PER_PAGE, cat.entries.size() - pageStart);

        double lx = toSettledLocalX(mouseX);
        double ly = toSettledLocalY(mouseY);

        int hoveredSlot = -1;
        for (int i = 0; i < pageCount && i < slotWidgets.size(); i++) {
            if (slotWidgets.get(i).isHovered()) {
                hoveredSlot = i;
                break;
            }
        }
        int activeSlotIdx = searching ? searchSelectedSlot : selectedSlot;
        float slotRate = 1.0f - (float) Math.exp(-dt * 24.0);
        for (int i = 0; i < ITEMS_PER_PAGE; i++) {
            float target = (i == hoveredSlot || i == activeSlotIdx) ? 1.0f : 0.0f;
            slotHoverLift[i] = Mth.lerp(slotRate, slotHoverLift[i], target);
        }

        SearchMatch activeMatch = searching ? getSelectedSearchMatch() : null;
        CodexEntry activeEntry = searching
                ? (activeMatch != null ? activeMatch.entry() : null)
                : (pageCount > 0 ? cat.entries.get(pageStart + selectedSlot) : null);
        List<CodexRecipeResolver.CodexRecipeView> activeRecipes = (activeEntry != null && activeEntry.recipeTarget != null)
                ? CodexRecipeResolver.resolveAllForItem(this.minecraft, activeEntry.recipeTarget)
                : List.of();
        if (!activeRecipes.isEmpty()) {
            activeRecipeVariant = Mth.clamp(activeRecipeVariant, 0, activeRecipes.size() - 1);
        } else {
            activeRecipeVariant = 0;
        }

        this.frameTooltip.reset();
        syncHudPinWidgetState();
        syncBackButtonState();

        // 1. Transform to settled local book space for 3-stage book spread & typography rendering
        guiGraphics.pose().pushMatrix();
        guiGraphics.pose().translate((float) this.leftPos + shakeX, (float) this.topPos + shakeY);
        guiGraphics.pose().scale(this.uiScale, this.uiScale);

        renderParticles(guiGraphics, true, 1.0f);
        if (elapsedMs < STAGE1_END_MS) {
            renderStage1ClosedTome(guiGraphics, elapsedMs);
        } else if (elapsedMs < STAGE2_END_MS) {
            renderStage2UnfoldingSpread(guiGraphics, elapsedMs);
        } else {
            renderSettledBookSpread(guiGraphics);
        }

        renderParticles(guiGraphics, false, 1.0f);

        if (contentAlpha > 0.04f) {
            int slideY = elapsedMs < getOpenDurationMs() ? Math.round((1.0f - contentAlpha) * 3.0f) : 0;
            int rightSlideX = Math.round(pageFlipSlideX);

            guiGraphics.pose().pushMatrix();
            if (slideY != 0) {
                guiGraphics.pose().translate(0.0f, (float) slideY);
            }
            if (searching) {
                renderSearchResultsLeftPage(guiGraphics, pageStart, pageCount, totalPages, hoveredSlot, contentAlpha);
                if (activeMatch != null) {
                    if (activeMatch.entry() != null) {
                        renderRightPage(guiGraphics, categories.get(activeMatch.categoryIndex()), activeMatch.entry(), activeRecipes, lx, ly, contentAlpha, rightSlideX, this.frameTooltip);
                    } else if (activeMatch.questNode() != null) {
                        renderQuestNodeRightPageFor(guiGraphics, activeMatch.questNode(), lx, ly, contentAlpha, rightSlideX, this.frameTooltip);
                    }
                }
            } else if (activeCategory == 0) {
                renderQuestTreeLeftPage(guiGraphics, lx, ly, contentAlpha, this.frameTooltip);
                renderQuestNodeRightPage(guiGraphics, lx, ly, contentAlpha, rightSlideX, this.frameTooltip);
            } else {
                renderLeftPageTexts(guiGraphics, cat, pageStart, pageCount, totalPages, hoveredSlot, contentAlpha);
                if (activeEntry != null) {
                    renderRightPage(guiGraphics, cat, activeEntry, activeRecipes, lx, ly, contentAlpha, rightSlideX, this.frameTooltip);
                }
            }
            guiGraphics.pose().popMatrix();
        }

        renderInkSweep(guiGraphics, elapsedMs);

        if (contentAlpha > 0.04f && searchBox != null && searchBox.visible) {
            int[] sb = getSearchBoxLocalBounds(activeCategory);
            int sx = sb[0];
            int sw = sb[2];
            int sy = sb[1];
            int sh = sb[3];
            boolean focused = searchBox.isFocused();
            // Parchment-embedded sepia writing strip; warm amber underline when focused.
            guiGraphics.fill(sx, sy, sx + sw, sy + sh, withAlpha(focused ? 0x2670502C : 0x16684C2C, contentAlpha));
            guiGraphics.fill(sx + 1, sy, sx + sw - 1, sy + 1, withAlpha(focused ? 0x24483018 : 0x14483018, contentAlpha));
            if (focused) {
                guiGraphics.fill(sx, sy + sh - 2, sx + sw, sy + sh - 1, withAlpha(0x40D49238, contentAlpha));
                guiGraphics.fill(sx, sy + sh - 1, sx + sw, sy + sh, withAlpha(0xFFD49238, contentAlpha));
            } else {
                guiGraphics.fill(sx, sy + sh - 1, sx + sw, sy + sh, withAlpha(0x7A735636, contentAlpha));
            }
            int tickCol = withAlpha(focused ? 0xCCD49238 : 0x52735636, contentAlpha);
            guiGraphics.fill(sx, sy + sh - 3, sx + 1, sy + sh - 1, tickCol);
            guiGraphics.fill(sx + sw - 1, sy + sh - 3, sx + sw, sy + sh - 1, tickCol);
            drawSearchGlyph(guiGraphics, sx + 4, sy + (sh - 8) / 2, focused ? 0xFF9C5C18 : 0xCC6B5032, contentAlpha);

            if (!searchBox.getValue().isEmpty()) {
                int cx = sx + sw - 12;
                int cy = sy + (sh - 10) / 2;
                boolean hoverClear = isInside(lx, ly, sx + sw - 14, sy, 14, sh);
                if (hoverClear) {
                    guiGraphics.fill(cx, cy, cx + 10, cy + 10, withAlpha(0x288C5112, contentAlpha));
                    this.frameTooltip.interactive = true;
                    this.frameTooltip.itemStack = ItemStack.EMPTY;
                    this.frameTooltip.customLines = List.of(Component.translatable("codex.secretfire.search_clear"));
                }
                int xCol = withAlpha(hoverClear ? 0xFF281A0E : 0xFF7A5D3E, contentAlpha);
                int ox = cx + 2;
                int oy = cy + 2;
                for (int d = 0; d < 5; d++) {
                    guiGraphics.fill(ox + d, oy + d, ox + d + 1, oy + d + 1, xCol);
                    guiGraphics.fill(ox + 4 - d, oy + d, ox + 5 - d, oy + d + 1, xCol);
                }
            }
        }
        refreshPlayerOwnedItems(nowNanos);

        guiGraphics.pose().popMatrix();

        // 2. Render all native registered AbstractWidgets (tabs, grid slots, < / >, search, [X])
        super.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);

        if (contentAlpha > 0.25f && searchBox != null && searchBox.visible && searchBox.getValue().isEmpty()) {
            int hintCol = withAlpha(searchBox.isFocused() ? 0x99785D3E : 0xFF6E5538, contentAlpha);
            guiGraphics.text(this.font, Component.translatable("codex.secretfire.search_hint"),
                    searchBox.getX(), searchBox.getY(), hintCol, false);
        }

        // 3. Opening flyleaf fan: three staggered leaves on the first open, one swift leaf on a re-open.
        boolean openingFlyleaf = !isFastReopen && elapsedMs >= 650.0f && elapsedMs < 1000.0f;
        boolean reopeningFlyleaf = isFastReopen && elapsedMs >= STAGE2_END_MS && elapsedMs < OPEN_DURATION_MS;
        if (openingFlyleaf || reopeningFlyleaf) {
            guiGraphics.enableScissor(toScreenX(8.0f), toScreenY(8.0f), toScreenX(BOOK_W - 8.0f), toScreenY(BOOK_H - 8.0f));
            guiGraphics.pose().pushMatrix();
            guiGraphics.pose().translate((float) this.leftPos, (float) this.topPos);
            guiGraphics.pose().scale(this.uiScale, this.uiScale);

            if (reopeningFlyleaf) {
                renderCylindricalTurningLeaf(guiGraphics,
                        Mth.clamp((elapsedMs - STAGE2_END_MS) / (OPEN_DURATION_MS - STAGE2_END_MS), 0.0f, 1.0f), 1);
            } else {
                renderOpeningLeafFan(guiGraphics, elapsedMs);
            }

            guiGraphics.pose().popMatrix();
            guiGraphics.disableScissor();
        }

        // 4. Active page turn owns the leaf layer whenever the player flips a page.
        boolean userTurning = (elapsedMs >= STAGE2_END_MS && contentAlpha > 0.04f && flipP < 0.996f);
        if (userTurning) {
            guiGraphics.enableScissor(toScreenX(8.0f), toScreenY(8.0f), toScreenX(BOOK_W - 8.0f), toScreenY(BOOK_H - 8.0f));
            guiGraphics.pose().pushMatrix();
            guiGraphics.pose().translate((float) this.leftPos, (float) this.topPos);
            guiGraphics.pose().scale(this.uiScale, this.uiScale);
            renderPageFlipSweep(guiGraphics, flipP, pageTurnDir);            guiGraphics.pose().popMatrix();
            guiGraphics.disableScissor();
        }

        // 5. Anticipatory dog-ear: hovering < or > peels the page corner before the turn even starts.
        if (!isOpening() && contentAlpha > 0.9f && flipP >= 0.996f) {
            if (nextPageBtn != null && nextPageBtn.visible && nextPageBtn.active && nextPageBtn.isHovered()) {
                guiGraphics.pose().pushMatrix();
                guiGraphics.pose().translate((float) this.leftPos, (float) this.topPos);
                guiGraphics.pose().scale(this.uiScale, this.uiScale);
                drawCornerPeelHint(guiGraphics, true, contentAlpha);
                guiGraphics.pose().popMatrix();
            } else if (prevPageBtn != null && prevPageBtn.visible && prevPageBtn.active && prevPageBtn.isHovered()) {
                guiGraphics.pose().pushMatrix();
                guiGraphics.pose().translate((float) this.leftPos, (float) this.topPos);
                guiGraphics.pose().scale(this.uiScale, this.uiScale);
                drawCornerPeelHint(guiGraphics, false, contentAlpha);
                guiGraphics.pose().popMatrix();
            }
        }

        // 6. Apply screen-space pointer cursor & immediate cursor tooltip (tooltips stay in pure screen space)
        if (this.frameTooltip.interactive) {
            guiGraphics.requestCursor(CursorTypes.POINTING_HAND);
        }
        if (this.frameTooltip.itemStack != null && !this.frameTooltip.itemStack.isEmpty()) {
            guiGraphics.setTooltipForNextFrame(this.font, this.frameTooltip.itemStack, mouseX, mouseY);
        } else if (this.frameTooltip.customLines != null && !this.frameTooltip.customLines.isEmpty()) {
            guiGraphics.setComponentTooltipForNextFrame(this.font, this.frameTooltip.customLines, mouseX, mouseY);
        }
    }

    /** 9x9 folded dog-ear: a lit parchment triangle with a shadowed fold, hinting "this edge lifts". */
    private void drawCornerPeelHint(GuiGraphicsExtractor g, boolean rightSide, float alpha) {
        int cx = rightSide ? BOOK_W - 24 : 16;
        int cy = BOOK_H - 25;
        int dir = rightSide ? 1 : -1;
        for (int row = 0; row < 9; row++) {
            int len = 9 - row;
            int x0 = rightSide ? cx + row : cx + (9 - len);
            g.fill(x0, cy + row, x0 + len, cy + row + 1, withAlpha(0xFFE9D9BA, alpha * 0.92f));
        }
        // Fold line: the crease the sheet bends along, plus the cast shadow beneath the lifted flap.
        for (int row = 0; row < 9; row++) {
            int x = rightSide ? cx + 9 - row : cx + row;
            g.fill(x, cy + row, x + 1, cy + row + 1, withAlpha(0xFFBFA682, alpha * 0.85f));
        }
        g.fill(rightSide ? cx + 9 : cx - 1, cy + 1, rightSide ? cx + 11 : cx + 1, cy + 10,
                withAlpha(0x40000000, alpha * 0.5f));
        g.fill(cx + (rightSide ? 0 : 9) - 1, cy + 8, cx + (rightSide ? 10 : -1), cy + 10,
                withAlpha(0x3A000000, alpha * 0.45f));
        // Tiny lift tick on the outer tip so the affordance reads at 1x pixel scale.
        g.fill(rightSide ? cx + 8 : cx, cy, rightSide ? cx + 9 : cx + 1, cy + 1, withAlpha(0xFFFFF2D0, alpha));
        g.fill(cx + (rightSide ? 4 : 5) + dir * 0, cy + 4, cx + (rightSide ? 5 : 6), cy + 5,
                withAlpha(0xFFFFF2D0, alpha * 0.6f));
    }

    /**
     * Stage 1 (0-360ms): the sealed tome drops onto the desk with weight, its -225C frost rim melts into an
     * amber shockwave, golden circuits run to the fittings and the brass clasp pops open.
     */
    private void renderStage1ClosedTome(GuiGraphicsExtractor g, float elapsedMs) {
        float p = Mth.clamp(elapsedMs / STAGE1_END_MS, 0.0f, 1.0f);
        float landP = Mth.clamp(p / 0.52f, 0.0f, 1.0f);
        float settle = easeOutBack(landP);
        float scale = Mth.lerp(settle, 0.78f, 1.0f);
        float alpha = Mth.clamp(0.24f + 0.76f * easeOutCubic(landP), 0.0f, 1.0f);
        float riseY = (1.0f - easeOutCubic(landP)) * 18.0f;

        // Smooth spine-alignment glide during final 32% of Stage 1 (eliminates 114px jump into Stage 2!)
        float alignShift = easeInOutCubic(Mth.clamp((p - 0.68f) / 0.32f, 0.0f, 1.0f));
        int coverW = HALF_BOOK_W;
        int centerCoverX = (BOOK_W - coverW) / 2;
        int coverX = Math.round(Mth.lerp(alignShift, (float) centerCoverX, (float) HALF_BOOK_W));

        g.pose().pushMatrix();
        g.pose().translate(coverX + coverW * 0.5f, BOOK_H * 0.5f + riseY);
        g.pose().scale(scale, scale);
        g.pose().translate(-(coverX + coverW * 0.5f), -BOOK_H * 0.5f);

        // Soft cast desk shadow under heavy tome
        g.fill(coverX + 8, 9, coverX + coverW + 14, BOOK_H + 10, withAlpha(0x58000000, alpha));

        // Layered parchment page-block thickness peeking out the right fore-edge
        int foreX = coverX + coverW - 1;
        g.fill(foreX, 6, foreX + 7, BOOK_H - 6, withAlpha(0xFFCBBBA0, alpha));
        for (int s = 1; s < 7; s += 2) {
            g.fill(foreX + s, 7, foreX + s + 1, BOOK_H - 7, withAlpha(0xFFA79579, alpha));
        }
        g.outline(foreX, 6, 8, BOOK_H - 12, withAlpha(0xFF423220, alpha));

        // Front obsidian leather cover body + inner gold tooling
        g.fill(coverX, 0, coverX + coverW, BOOK_H, withAlpha(0xFF101521, alpha));
        g.outline(coverX, 0, coverW, BOOK_H, withAlpha(0xFF0A0D15, alpha));
        g.outline(coverX + 1, 1, coverW - 2, BOOK_H - 2, withAlpha(0xFF21293E, alpha));
        g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, coverX, 0, 214.0f, 0.0f, 22, BOOK_H, SHEET_W, SHEET_H, withAlpha(0xFFFFFFFF, alpha));

        float goldGlow = smoothstep(0.22f, 0.88f, p);
        g.outline(coverX + 24, 14, coverW - 38, BOOK_H - 28, withAlpha(0xFF564023, alpha));
        g.outline(coverX + 27, 17, coverW - 44, BOOK_H - 34, withAlpha(blendColor(0xFF8F6E3C, 0xFFFFD878, goldGlow * 0.55f), alpha * 0.88f));

        // Right corner brass fittings
        g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, coverX + coverW - 18, 0, BOOK_W - 18.0f, 0.0f, 18, 18, SHEET_W, SHEET_H, withAlpha(0xFFFFFFFF, alpha));
        g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, coverX + coverW - 18, BOOK_H - 18, BOOK_W - 18.0f, BOOK_H - 18.0f, 18, 18, SHEET_W, SHEET_H, withAlpha(0xFFFFFFFF, alpha));

        // Brass fore-edge clasp visibly unlatching across 46%..95% of Stage 1
        float claspSlide = easeOutCubic(Mth.clamp((p - 0.46f) / 0.49f, 0.0f, 1.0f));
        int claspX = coverX + coverW - 10 + Math.round(claspSlide * 14.0f);
        float claspA = alpha * (1.0f - claspSlide * 0.85f);
        g.fill(claspX, BOOK_H / 2 - 14, claspX + 18, BOOK_H / 2 + 14, withAlpha(0xFFD6A044, claspA));
        g.outline(claspX, BOOK_H / 2 - 14, 18, 28, withAlpha(0xFF4F3412, claspA));
        g.fill(claspX + 4, BOOK_H / 2 - 5, claspX + 13, BOOK_H / 2 + 5, withAlpha(0xFFFFE28A, claspA));

        // Warm Gizli Ates medallion seal igniting before unfold + 6 orbiting amber dust motes
        int sealX = coverX + coverW / 2 + 4;
        int sealY = BOOK_H / 2;
        float igniteEnv = Mth.sin(Mth.clamp((p - 0.14f) / 0.86f, 0.0f, 1.0f) * Mth.PI);

        // -225C frost rim that the medallion's heat melts away as the amber wave travels outward.
        float frostMelt = smoothstep(0.28f, 0.72f, p);
        float frostAlpha = (1.0f - frostMelt) * (0.35f + 0.65f * smoothstep(0.02f, 0.22f, p));
        if (frostAlpha > 0.02f) {
            int ix0 = coverX + 3;
            int iy0 = 4;
            int ix1 = coverX + coverW - 4;
            int iy1 = BOOK_H - 5;
            g.fill(ix0, iy0, ix1, iy0 + 1, withAlpha(0xFFB9E4FF, frostAlpha * 0.75f));
            g.fill(ix0, iy1 - 1, ix1, iy1, withAlpha(0xFFB9E4FF, frostAlpha * 0.55f));
            g.fill(ix0, iy0, ix0 + 1, iy1, withAlpha(0xFFCFEEFF, frostAlpha * 0.6f));
            g.fill(ix1 - 1, iy0, ix1, iy1, withAlpha(0xFFCFEEFF, frostAlpha * 0.6f));
            g.fill(ix0 + 1, iy0 + 1, ix1 - 1, iy0 + 2, withAlpha(0x806FC6F0, frostAlpha * 0.5f));
            g.fill(ix0 + 1, iy1 - 2, ix1 - 1, iy1 - 1, withAlpha(0x806FC6F0, frostAlpha * 0.4f));
            // Frozen spurs biting inward from the corners.
            for (int c = 0; c < 6; c++) {
                int sx = (c % 2 == 0) ? ix0 + 2 + c * 3 : ix1 - 4 - c * 3;
                int sy = (c < 3) ? iy0 + 2 : iy1 - 3;
                g.fill(sx, sy, sx + 1, sy + 3, withAlpha(0xFFE4F6FF, frostAlpha * 0.45f));
            }
        }

        // Amber diamond shockwave radiating off the seal (iconic beat of the whole opening).
        float waveP = Mth.clamp((p - 0.20f) / 0.58f, 0.0f, 1.0f);
        if (waveP > 0.02f && waveP < 0.998f) {
            float waveEase = easeOutCubic(waveP);
            int radius = Math.round(12.0f + 126.0f * waveEase);
            float waveAlpha = (1.0f - waveP) * 0.55f;
            g.outline(sealX - radius, sealY - radius, radius * 2, radius * 2, withAlpha(0xFFB8711E, waveAlpha * 0.5f));
            int innerR = Math.max(6, radius - 5);
            g.outline(sealX - innerR, sealY - innerR, innerR * 2, innerR * 2, withAlpha(0xFFFFD06A, waveAlpha));
            if (radius > 18) {
                int tipR = Math.max(4, radius - 16);
                g.outline(sealX - tipR, sealY - tipR, tipR * 2, tipR * 2, withAlpha(0x66FFE9AE, waveAlpha * 0.6f));
            }
            int half = Math.round(radius * 0.62f);
            int hy = Math.round(half * 0.5f);
            g.fill(sealX - half, sealY - 1, sealX + half, sealY + 1, withAlpha(0x40FFC866, waveAlpha * 0.55f));
            g.fill(sealX - 1, sealY - hy, sealX + 1, sealY + hy, withAlpha(0x40FFC866, waveAlpha * 0.45f));
        }

        // Golden circuit traces racing from the medallion to the four corner fittings and the clasp.
        float circuitP = smoothstep(0.18f, 0.56f, p);
        if (circuitP > 0.02f) {
            int gx0 = coverX + 28;
            int gx1 = coverX + coverW - 16;
            int gy0 = 16;
            int gy1 = BOOK_H - 16;
            drawGoldTrace(g, sealX, sealY, gx0, sealY, circuitP, alpha);
            drawGoldTrace(g, sealX, sealY, gx1, sealY, circuitP, alpha);
            drawGoldTrace(g, sealX, sealY, sealX, gy0, circuitP, alpha);
            drawGoldTrace(g, sealX, sealY, sealX, gy1, circuitP, alpha);
            drawGoldTrace(g, sealX, sealY, coverX + coverW - 2, sealY, circuitP, alpha);
        }

        if (igniteEnv > 0.03f) {
            g.fill(sealX - 30, sealY - 30, sealX + 30, sealY + 30, withAlpha(0x30FFB038, igniteEnv));
            for (int e = 0; e < 6; e++) {
                float ang = elapsedMs * 0.0055f + e * (Mth.TWO_PI / 6.0f);
                int ex = sealX + Math.round(Mth.cos(ang) * (22.0f + 12.0f * igniteEnv));
                int ey = sealY + Math.round(Mth.sin(ang) * (22.0f + 12.0f * igniteEnv)) - Math.round(igniteEnv * 5.0f);
                g.fill(ex - 1, ey - 1, ex + 1, ey + 1, withAlpha(0xFFFFDF85, igniteEnv * 0.92f));
            }
        }
        // Compass halo: eight brass pips turning slowly around the seal as it wakes.
        if (igniteEnv > 0.05f) {
            float haloAng = elapsedMs * 0.0011f;
            for (int h = 0; h < 8; h++) {
                float a = haloAng + h * (Mth.TWO_PI / 8.0f);
                int hx = sealX + Math.round(Mth.cos(a) * 24.0f);
                int hy = sealY + Math.round(Mth.sin(a) * 24.0f);
                boolean cardinal = (h & 1) == 0;
                g.fill(hx, hy, hx + 1, hy + (cardinal ? 2 : 1),
                        withAlpha(cardinal ? 0xFFF3C86A : 0xC08C6A2E, igniteEnv * (cardinal ? 0.85f : 0.6f)));
            }
        }
        // Warm flash as the brass latch lets go.
        float latchFlash = Mth.sin(Mth.clamp((p - 0.56f) / 0.20f, 0.0f, 1.0f) * Mth.PI);
        if (latchFlash > 0.03f) {
            int fax = coverX + coverW - 1;
            g.fill(fax - 16, sealY - 18, fax + 8, sealY + 18, withAlpha(0x30FFE9A0, latchFlash * 0.7f));
            g.fill(fax - 8, sealY - 12, fax + 2, sealY + 12, withAlpha(0x66FFF3C4, latchFlash * 0.8f));
        }
        drawSecretFireSeal(g, sealX, sealY, alpha * (0.76f + 0.24f * igniteEnv));

        g.pose().popMatrix();
    }

    /** Cheap deterministic gate so ember shedding never allocates a Random per frame. */
    private boolean randomShed(float leafP, float rate) {
        int bucket = (int) (leafP * 900.0f);
        return (bucket % 3) == 0 && nextRandFloat() < rate * 0.45f;
    }

    /** Draws a 1px stepped gold trace from (x0,y0) toward (x1,y1) revealed up to {@code progress}. */
    private void drawGoldTrace(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, float progress, float alpha) {
        int length = Math.abs(x1 - x0) + Math.abs(y1 - y0);
        if (length <= 0) {
            return;
        }
        int revealed = Math.min(length, Math.round(length * progress));
        if (revealed <= 0) {
            return;
        }
        int dx = Integer.signum(x1 - x0);
        int dy = Integer.signum(y1 - y0);
        int travelled = 0;
        int x = x0;
        int y = y0;
        int spineHalf = Math.abs(x1 - x0) / 2;
        while (travelled < revealed) {
            g.fill(x, y, x + 1, y + 1, withAlpha(travelled >= revealed - 3 ? 0xFFFFD878 : 0xAAEA9E34, alpha * 0.9f));
            if (Math.abs(x - x0) < spineHalf) {
                x += dx;
            } else {
                y += dy;
            }
            if ((dx != 0 && x == x1) && dy != 0) {
                y += dy;
            }
            travelled++;
            if (x == x1 && y == y1) {
                break;
            }
        }
    }

    /** Corner fitting that stretches vertically with the cover flare, so it stays glued to the 3D plate. */
    private void drawForeshortenedBlit(
            GuiGraphicsExtractor g, Identifier tex, int destX, float u, float v, int size, float flare
    ) {
        int extra = Math.max(2, Math.round(flare * (size / (float) BOOK_H)) * 2 + 1);
        int height = size + extra;
        g.pose().pushMatrix();
        g.pose().translate((float) destX, v - extra / 2.0f);
        g.pose().scale(1.0f, height / (float) size);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 0, u, v, size, size, SHEET_W, SHEET_H, 0xFFFFFFFF);
        g.pose().popMatrix();
    }

    /**
     * Stage 2 (340-860ms): True 3D foreshortened hardcover swing around the central spine (cos(theta)),
     * smoothly unfolding right cover onto left side while casting angled leather shadow across parchment.
     */
    private void renderStage2UnfoldingSpread(GuiGraphicsExtractor g, float elapsedMs) {
        float leafP = Mth.clamp((elapsedMs - STAGE1_END_MS) / (STAGE2_END_MS - STAGE1_END_MS), 0.0f, 1.0f);
        float theta = easeInOutCubic(leafP) * Mth.PI;
        float cosT = Mth.cos(theta);
        float sinT = Mth.sin(theta);

        // Right cover & clean right parchment sheet rest flat while front cover swings left
        float rightReveal = Mth.clamp(leafP * 1.65f, 0.0f, 1.0f);
        g.fill(HALF_BOOK_W + 4, 6, BOOK_W + 6, BOOK_H + 6, withAlpha(0x48000000, rightReveal));
        g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, HALF_BOOK_W, 0, (float) HALF_BOOK_W, 0.0f, HALF_BOOK_W, BOOK_H, SHEET_W, SHEET_H, 0xFFFFFFFF);

        if (cosT >= 0.0f) {
            float openLeft = Math.max(0.0f, cosT);
            int wingW = Math.max(4, Math.round(HALF_BOOK_W * openLeft));
            int coverX = HALF_BOOK_W;

            // Cast swinging cover shadow across the gleaming right parchment beneath
            int shadRight = Math.min(BOOK_W - 12, HALF_BOOK_W + wingW + 22);
            g.fill(HALF_BOOK_W, 12, shadRight, BOOK_H - 12, withAlpha(0x5A120C06, 0.36f + 0.48f * sinT));

            // 24 vertical strips: each one flares toward the viewer so the cover reads as a 3D plate
            // hinged on the spine instead of a flat card being squeezed.
            final int strips = 24;
            for (int i = 0; i < strips; i++) {
                float u0 = i / (float) strips;
                float u1 = (i + 1) / (float) strips;
                int sx0 = coverX + Math.round(wingW * u0);
                int sx1 = i == strips - 1 ? coverX + wingW : coverX + Math.round(wingW * u1);
                int w = Math.max(1, sx1 - sx0);
                int flare = Math.round(computePerspectiveFlare(theta, (u0 + u1) * 0.5f));
                int top = -flare;
                int bot = BOOK_H + flare;

                float sheen = 0.82f + 0.18f * u0 + 0.14f * sinT * (1.0f - u0);
                int leather = blendColor(0xFF0C111B, 0xFF1B2333, Mth.clamp(sheen, 0.0f, 1.0f));
                g.fill(sx0, top, sx0 + w, bot, leather);
                g.fill(sx0, top, sx0 + w, top + 1, 0xFF243049);
                g.fill(sx0, bot - 1, sx0 + w, bot, 0xFF060911);
                if (i % 4 == 0) {
                    // Stitched panel seams give the leather a real surface under perspective.
                    g.fill(sx0, top + 5, sx0 + 1, bot - 5, withAlpha(0xFF2B1F10, 0.55f));
                }
                if (u0 > 0.10f && u0 < 0.92f) {
                    g.fill(sx0, top + 16, sx0 + w, top + 17, withAlpha(0xFF564023, 0.9f));
                    g.fill(sx0, bot - 18, sx0 + w, bot - 17, withAlpha(0xFF564023, 0.9f));
                }
                // Specular band sweeping the leather as the plate turns past the overhead light.
                float glint = 1.0f - Math.min(1.0f, Math.abs(u0 - (1.0f - leafP * 1.8f)) / 0.14f);
                if (glint > 0.02f) {
                    g.fill(sx0, top, sx0 + w, top + 3 + Math.round(glint * 5.0f),
                            withAlpha(0xFFFFD98A, glint * 0.16f));
                    g.fill(sx0, top + 20, sx0 + w, bot - 20, withAlpha(0xFFE8B85A, glint * 0.07f));
                }
            }

            // Corner fittings and medallion ride the flared plate (their y stretches with the strips).
            float outerFlare = computePerspectiveFlare(theta, 1.0f);
            drawForeshortenedBlit(g, SHEET_TEX, coverX + wingW - 18, BOOK_W - 18.0f, 0.0f, 18, outerFlare);
            drawForeshortenedBlit(g, SHEET_TEX, coverX + wingW - 18, BOOK_W - 18.0f, BOOK_H - 18.0f, 18, outerFlare);
            float spineFlare = computePerspectiveFlare(theta, 0.35f);
            drawSecretFireSeal(g, coverX + wingW / 2, BOOK_H / 2 + Math.round(spineFlare * 0.25f),
                    Math.max(0.0f, 1.0f - (leafP * 2.15f)));

            // 3D fore-edge cover thickness strip at the swinging lip
            int thick = Math.max(2, Math.round(6.0f * sinT));
            g.fill(coverX + wingW, -Math.round(outerFlare), coverX + wingW + thick, BOOK_H + Math.round(outerFlare), 0xFF283044);
            g.fill(coverX + wingW + thick - 1, -Math.round(outerFlare), coverX + wingW + thick,
                    BOOK_H + Math.round(outerFlare), 0xFFD0A04A);
        } else {
            float openLeft = -cosT;
            int shadowHalf = Math.round(HALF_BOOK_W * openLeft);
            g.fill(HALF_BOOK_W - shadowHalf + 4, 6, HALF_BOOK_W, BOOK_H + 6, withAlpha(0x46000000, openLeft));

            // Landing half: vertical slices of the real left page artwork, stretched with the same
            // perspective flare, so the spread visibly warps down into place instead of swapping.
            final int strips = 24;
            for (int i = 0; i < strips; i++) {
                float u0 = i / (float) strips;
                float u1 = (i + 1) / (float) strips;
                int sx0 = HALF_BOOK_W - Math.round(HALF_BOOK_W * openLeft * u1);
                int sx1 = i == strips - 1 ? HALF_BOOK_W : HALF_BOOK_W - Math.round(HALF_BOOK_W * openLeft * u0);
                int w = Math.max(1, sx1 - sx0);
                int flare = Math.round(computePerspectiveFlare(theta, (u0 + u1) * 0.5f));
                int height = BOOK_H + flare * 2;
                float depthShade = (1.0f - openLeft) * 0.55f * (1.0f - u0);
                g.pose().pushMatrix();
                g.pose().translate((float) sx0, (float) -flare);
                g.pose().scale(1.0f, height / (float) BOOK_H);
                g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, 0, 0, (float) sx0, 0.0f, w, BOOK_H, SHEET_W, SHEET_H, 0xFFFFFFFF);
                g.pose().popMatrix();
                if (depthShade > 0.03f) {
                    g.fill(sx0, -flare, sx0 + w, BOOK_H + flare, withAlpha(0x40140E08, depthShade));
                }
                if (u0 > 0.06f && u0 < 0.94f) {
                    // Gilded inner margin so the landing page already looks finished while it flattens.
                    g.fill(sx0, 14, sx0 + w, 15, withAlpha(0xFFC79A4E, 0.55f * openLeft));
                    g.fill(sx0, BOOK_H - 15, sx0 + w, BOOK_H - 14, withAlpha(0xFFC79A4E, 0.45f * openLeft));
                }
            }

            // Embers shed off the swinging gilded lip leave a delicate fiery wake.
            if (sinT > 0.45f) {
                float shedRate = (sinT - 0.45f) / 0.55f;
                if (randomShed(leafP, shedRate)) {
                    spawnParticle(HALF_BOOK_W + nextRandRange(-4.0f, 4.0f), nextRandRange(24.0f, BOOK_H - 24.0f),
                            nextRandRange(-0.02f, 0.02f), nextRandRange(-0.10f, -0.04f),
                            nextRandRange(0.30f, 0.55f), 1.0f, 0xFFE9A552, false);
                }
            }

            // Soft spine crease shadow trough as left side settles flat
            if (openLeft < 0.96f && shadowHalf > 10) {
                float depthShade = (1.0f - openLeft) * 0.44f;
                int shadeW = Math.min(34, shadowHalf);
                g.fill(HALF_BOOK_W - shadeW, 14, HALF_BOOK_W, BOOK_H - 14, withAlpha(0x88140E08, depthShade));
            }
        }

        // Warm golden light seam escaping from the opening book crack during mid-swing
        if (sinT > 0.25f) {
            float seamA = (sinT - 0.25f) / 0.75f;
            int seamW = Math.round(14.0f + 22.0f * seamA);
            g.fill(HALF_BOOK_W - seamW / 2, 16, HALF_BOOK_W + seamW, BOOK_H - 16, withAlpha(0x36FFB84C, seamA));
            g.fill(HALF_BOOK_W - 2, 22, HALF_BOOK_W + 4, BOOK_H - 22, withAlpha(0x52FFE89C, seamA));
        }

        // Fixed central riveted obsidian spine column
        g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, HALF_BOOK_W - 14, 0, (float) (HALF_BOOK_W - 14), 0.0f, 28, BOOK_H, SHEET_W, SHEET_H, 0xFFFFFFFF);
        if (cosT < 0.0f && -cosT > 0.72f) {
            drawBookSpreadDepth(g, (-cosT - 0.72f) / 0.28f);
        }
    }

    private void renderSettledBookSpread(GuiGraphicsExtractor g) {
        g.fill(5, 6, BOOK_W + 5, BOOK_H + 6, 0x46000000);
        g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, 0, 0, 0.0f, 0.0f, BOOK_W, BOOK_H, SHEET_W, SHEET_H, 0xFFFFFFFF);
        drawBookSpreadDepth(g, 1.0f);
    }

    /**
     * Adds warm outer page vignette, soft central spine fold curvature shadow, and subtle 2x2 pixel-art
     * parchment flecks so the spread reads as physical paper rather than flat single-tone fills.
     */
    private void drawBookSpreadDepth(GuiGraphicsExtractor g, float alpha) {
        if (alpha <= 0.02f) {
            return;
        }
        int top = 15;
        int bot = BOOK_H - 15;
        int l0 = 16;
        int l1 = 216;
        int r0 = 240;
        int r1 = BOOK_W - 16;

        // 1. Warm outer edge vignette & subtle top paper catchlight
        int[] edgeDepth = {2, 4, 6};
        int[] edgeCols = {0x164C341A, 0x0E4C341A, 0x064C341A};
        for (int s = 0; s < edgeDepth.length; s++) {
            int d = edgeDepth[s];
            int col = withAlpha(edgeCols[s], alpha);
            g.fill(l0, top, l1, top + d, col);
            g.fill(l0, bot - d, l1, bot, col);
            g.fill(l0, top, l0 + d, bot, col);
            g.fill(r0, top, r1, top + d, col);
            g.fill(r0, bot - d, r1, bot, col);
            g.fill(r1 - d, top, r1, bot, col);
        }
        g.fill(l0 + 2, top, l1 - 6, top + 1, withAlpha(0x1CFFF6DE, alpha));
        g.fill(r0 + 6, top, r1 - 2, top + 1, withAlpha(0x1CFFF6DE, alpha));

        // 2. Soft stepped central spine fold shadow on both pages + paper crest highlight
        int[] foldWidths = {18, 13, 9, 5, 2};
        int[] foldCols = {0x05221508, 0x08221508, 0x0D221508, 0x14221508, 0x1E1A0F05};
        for (int s = 0; s < foldWidths.length; s++) {
            int fw = foldWidths[s];
            int col = withAlpha(foldCols[s], alpha);
            g.fill(l1 - fw, top, l1, bot, col);
            g.fill(r0, top, r0 + fw, bot, col);
        }
        g.fill(l1 - 15, top + 2, l1 - 14, bot - 2, withAlpha(0x10FFF8E6, alpha));
        g.fill(r0 + 14, top + 2, r0 + 15, bot - 2, withAlpha(0x10FFF8E6, alpha));

        // 3. Deterministic sparse 2x2 / 2x1 pixel-art paper grain (zero allocation, high text contrast)
        int darkFleck = withAlpha(0x0A5E4224, alpha);
        int lightFleck = withAlpha(0x0CFFF8E6, alpha);
        for (int gy = top + 4; gy < bot - 4; gy += 11) {
            for (int gx = l0 + 5; gx < l1 - 10; gx += 13) {
                int h = (gx * 73856093) ^ (gy * 19349663);
                int m = h & 7;
                if (m == 0) {
                    g.fill(gx, gy, gx + 2, gy + 2, darkFleck);
                } else if (m == 3) {
                    g.fill(gx, gy, gx + 2, gy + 1, lightFleck);
                }
            }
            for (int gx = r0 + 10; gx < r1 - 5; gx += 13) {
                int h = (gx * 83492791) ^ (gy * 297121507);
                int m = h & 7;
                if (m == 1) {
                    g.fill(gx, gy, gx + 2, gy + 2, darkFleck);
                } else if (m == 5) {
                    g.fill(gx, gy, gx + 2, gy + 1, lightFleck);
                }
            }
        }
    }

    private void drawSecretFireSeal(GuiGraphicsExtractor g, int cx, int cy, float alpha) {
        if (alpha <= 0.02f) {
            return;
        }
        // Soft warm obsidian-amber medallion seal at Tome center
        g.fill(cx - 22, cy - 22, cx + 22, cy + 22, withAlpha(0x36FF9D2A, alpha));
        g.fill(cx - 18, cy - 18, cx + 18, cy + 18, withAlpha(0xFF1A1E2B, alpha));
        g.outline(cx - 18, cy - 18, 36, 36, withAlpha(0xFFD6A044, alpha));
        g.outline(cx - 15, cy - 15, 30, 30, withAlpha(0xAA8C5D1E, alpha));

        // Central faceted Gizli Ateş diamond crest
        for (int dy = -11; dy <= 11; dy++) {
            int half = 11 - Math.abs(dy);
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, withAlpha(0xFFB56E1C, alpha));
        }
        for (int dy = -7; dy <= 7; dy++) {
            int half = 7 - Math.abs(dy);
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, withAlpha(0xFFFFA830, alpha));
        }
        for (int dy = -3; dy <= 3; dy++) {
            int half = 3 - Math.abs(dy);
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, withAlpha(0xFFFFF0A8, alpha));
        }
        // Cardinal compass notches
        g.fill(cx - 1, cy - 21, cx + 1, cy - 15, withAlpha(0xFFF3C86A, alpha));
        g.fill(cx - 1, cy + 15, cx + 1, cy + 21, withAlpha(0xFFF3C86A, alpha));
        g.fill(cx - 21, cy - 1, cx - 15, cy + 1, withAlpha(0xFFF3C86A, alpha));
        g.fill(cx + 15, cy - 1, cx + 21, cy + 1, withAlpha(0xFFF3C86A, alpha));
    }

    /**
     * Renders a physical cylindrical 3D curved page flip hinged at the central spine across both spreads,
     * complete with foreshortened perspective arch, cast drop shadow, specular highlight crest, and ink lines.
     */
    private void renderPageFlipSweep(GuiGraphicsExtractor g, float flipP, int dir) {
        if (pageTurnLeafCount <= 1) {
            renderCylindricalTurningLeaf(g, flipP, dir, 0.0f, 1.0f);
            return;
        }
        // Chapter jumps riffle a short stack: trailing sheets ride slightly behind and dimmer.
        for (int leaf = 0; leaf < pageTurnLeafCount; leaf++) {
            float leafP = computeRiffleLeafProgress(flipP, leaf, pageTurnLeafCount);
            float depth = leaf / (float) pageTurnLeafCount;
            renderCylindricalTurningLeaf(g, leafP, dir, leaf * 1.6f, 1.0f - depth * 0.32f);
        }
    }

    /**
     * Staggers N trailing sheets across one flip: leaf 0 leads, later leaves start later and still all
     * land by flipP == 1, so a whole stack settles together instead of queueing behind each other.
     */
    static float computeRiffleLeafProgress(float flipP, int leafIndex, int leafCount) {
        if (leafCount <= 1) {
            return Mth.clamp(flipP, 0.0f, 1.0f);
        }
        float stagger = 0.14f;
        float span = Math.max(0.25f, 1.0f - stagger * (leafCount - 1));
        return Mth.clamp((flipP - leafIndex * stagger) / span, 0.0f, 1.0f);
    }

    private void renderCylindricalTurningLeaf(GuiGraphicsExtractor g, float flipP, int dir) {
        renderCylindricalTurningLeaf(g, flipP, dir, 0.0f, 1.0f);
    }

    private void renderCylindricalTurningLeaf(
            GuiGraphicsExtractor g, float flipP, int dir, float verticalShift, float depthTint
    ) {
        if (flipP <= 0.004f || flipP >= 0.996f) {
            return;
        }
        float ease = easeInOutCubic(flipP);
        float theta = ease * Mth.PI;
        float cosT = Mth.cos(theta);
        float sinT = Mth.sin(theta);

        // Full inner page span from central spine (HALF_BOOK_W) out to inner leather rim (15 / BOOK_W - 15)
        float leafDir = dir >= 0 ? cosT : -cosT;
        float pageMaxW = HALF_BOOK_W - 15.0f;
        int spineX = HALF_BOOK_W;
        int outerX = spineX + Math.round(leafDir * pageMaxW);

        int pageTop = 16;
        int pageBot = BOOK_H - 16;
        int archLift = Math.round(sinT * 11.0f);
        int shift = Math.round(verticalShift);

        int xMin = Math.min(spineX, outerX);
        int xMax = Math.max(spineX, outerX);
        int leafWidth = Math.max(4, xMax - xMin);

        // Smooth edge opacity ease at very start & end of flip so settle into page has zero pop
        float settleAlpha = smoothstep(0.0f, 0.08f, flipP) * (1.0f - smoothstep(0.90f, 1.0f, flipP)) * depthTint;
        if (settleAlpha <= 0.01f) {
            return;
        }
        // Front face while cos > 0; a slightly warmer, darker reverse vellum after it passes the spine.
        float faceShade = cosT >= 0.0f ? 1.0f : 0.94f;

        // 1. Multi-step soft cast drop shadow falling onto the flat parchment beneath
        int shadowSpread = Math.round(12.0f + 18.0f * sinT);
        float shadowAlpha = Mth.clamp((0.40f * sinT + 0.14f * (1.0f - Math.abs(cosT))) * settleAlpha, 0.0f, 0.52f);
        for (int s = 0; s < 6; s++) {
            int pad = (s + 1) * (shadowSpread / 6);
            float sa = shadowAlpha * (1.0f - s * 0.16f);
            int shL = leafDir >= 0 ? Math.max(spineX, xMin) : Math.max(15, xMin - pad);
            int shR = leafDir >= 0 ? Math.min(BOOK_W - 15, xMax + pad) : Math.min(spineX, xMax);
            if (shR > shL) {
                g.fill(shL, pageTop + 1 + shift, shR, pageBot - 1 + shift, withAlpha(0x3C140C05, sa));
            }
        }

        // 2. Foreshortened turning parchment sheet in 24 smooth cylindrical slices, bowed toward the viewer
        final int strips = 24;
        for (int i = 0; i < strips; i++) {
            float t0 = i / (float) strips;
            float t1 = (i + 1) / (float) strips;
            int sx0 = Math.round(Mth.lerp(t0, (float) spineX, (float) outerX));
            int sx1 = Math.round(Mth.lerp(t1, (float) spineX, (float) outerX));
            int left = Math.min(sx0, sx1);
            int right = Math.max(sx0, sx1);
            if (right == left) {
                right = left + 1;
            }

            float midT = (t0 + t1) * 0.5f;
            // Parabolic crown plus a small bottom-corner lift reads as a curling sheet, not a flat bar.
            int liftOffset = Math.round(archLift * (midT * midT));
            int stripTop = Math.max(12, pageTop - liftOffset + shift);
            int stripBot = Math.min(BOOK_H - 12, pageBot - (liftOffset / 3) + shift + Math.round(2.0f * midT * midT));

            // Cylindrical directional illumination + spine fold ambient occlusion + warm cream specular crest
            float surfAngle = midT * 1.18f * sinT;
            float spineShadow = 0.84f + 0.16f * smoothstep(0.0f, 0.26f, midT);
            float lit = (0.79f + 0.21f * Mth.cos(surfAngle - 0.35f) - 0.14f * (1.0f - midT) * sinT) * spineShadow * faceShade;
            int baseR = Mth.clamp(Math.round(236.0f * lit), 140, 250);
            int baseG = Mth.clamp(Math.round(221.0f * lit), 126, 238);
            int baseB = Mth.clamp(Math.round(191.0f * lit), 102, 212);
            int paperCol = ((Mth.clamp(Math.round(settleAlpha * 255.0f), 0, 255)) << 24) | (baseR << 16) | (baseG << 8) | baseB;

            g.fill(left, stripTop, right, stripBot, paperCol);

            // 3. Faint manuscript rules travelling with the sheet, so the turning page visibly carries ink.
            if (midT > 0.16f && midT < 0.86f && Math.abs(cosT) > 0.14f) {
                float inkA = settleAlpha * Math.abs(cosT) * 0.55f;
                g.fill(left, 44 + shift, right, 45 + shift, withAlpha(0x4A5C4428, inkA));
                for (int ly = 66; ly <= 138; ly += 18) {
                    g.fill(left, ly + shift, right, ly + 1 + shift, withAlpha(0x365C4428, inkA));
                }
                g.fill(left, 224 + shift, right, 225 + shift, withAlpha(0x2E5C4428, inkA));
            }

            g.fill(left, stripTop, right, stripTop + 1, withAlpha(0xFF9E8766, settleAlpha));
            g.fill(left, stripBot - 1, right, stripBot, withAlpha(0xFF8C7554, settleAlpha));
        }

        // 4. Gilded fore-edge highlight with an inner shadow, and a rolling specular crest
        int outerTop = Math.max(12, pageTop - archLift);
        int outerBot = Math.min(BOOK_H - 12, pageBot - (archLift / 3));
        int edgeLineX = leafDir >= 0 ? Math.max(spineX, outerX - 2) : Math.min(spineX, outerX);
        g.fill(edgeLineX, outerTop + shift, edgeLineX + 1, outerBot + shift, withAlpha(0xFFE6C886, settleAlpha));
        g.fill(edgeLineX + 1, outerTop + shift, edgeLineX + 2, outerBot + shift, withAlpha(0xFF7B6448, settleAlpha));

        int crestX = Math.round(Mth.lerp(0.68f, (float) spineX, (float) outerX));
        g.fill(crestX - 3, Math.max(12, pageTop - Math.round(archLift * 0.45f) + shift),
                crestX + 3, Math.min(BOOK_H - 12, pageBot - Math.round(archLift * 0.25f) + shift),
                withAlpha(0x52FFFBF0, sinT * settleAlpha));

        // 5. Re-stamp central riveted obsidian spine sliver cleanly over leaf hinge so spine never shears
        g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, HALF_BOOK_W - 12, 14, (float) (HALF_BOOK_W - 12), 14.0f, 24, BOOK_H - 28, SHEET_W, SHEET_H, 0xFFFFFFFF);
    }

    private void renderLeftPageTexts(
            GuiGraphicsExtractor g,
            CategoryData cat,
            int pageStart,
            int pageCount,
            int totalPages,
            int hoveredSlot,
            float alpha
    ) {
        if (alpha < 0.06f) {
            return;
        }
        int px = LEFT_PAGE_X;
        int py = 20;
        int pw = LEFT_PAGE_W;

        int titleW = this.font.width(cat.title);
        g.text(this.font, Component.literal(cat.title), px + Math.max(0, (pw - titleW) / 2), py, withAlpha(INK_TITLE, alpha), false);

        ProgressSummary prog = computeCategoryProgress(cat);
        int progW = this.font.width(prog.label);
        int barY = py + 22;
        g.text(this.font, Component.literal(prog.label), px + Math.max(0, (pw - progW) / 2), py + 11, withAlpha(INK_MUTED, alpha), false);

        if (prog.hasProgress()) {
            int barW = pw - 16;
            g.fill(px + 8, barY, px + pw - 8, barY + 3, withAlpha(0xFF8C795D, alpha));
            int fillW = Math.round(barW * Mth.clamp(prog.ratio, 0.0f, 1.0f));
            if (fillW > 0) {
                g.fill(px + 8, barY, px + 8 + fillW, barY + 3, withAlpha(cat.tabColor, alpha));
            }
        } else {
            // Reference shelves are not a checklist: an ornamental rule replaces the always-full bar.
            g.fill(px + 8, barY + 1, px + pw - 8, barY + 2, withAlpha(0x667C6446, alpha));
            int mid = px + pw / 2;
            g.fill(mid - 1, barY, mid + 2, barY + 1, withAlpha(cat.tabColor, alpha * 0.7f));
            g.fill(mid, barY - 1, mid + 1, barY + 2, withAlpha(cat.tabColor, alpha * 0.7f));
        }

        // 4x4 slot grid occupies y = 76..212; caption names the hovered/selected entry so the two pages never repeat text.
        if (pageCount > 0) {
            int previewIdx = Mth.clamp(hoveredSlot >= 0 ? hoveredSlot : selectedSlot, 0, pageCount - 1);
            CodexEntry preview = cat.entries.get(pageStart + previewIdx);
            g.fill(px + 12, GRID_BOTTOM + 6, px + pw - 12, GRID_BOTTOM + 7, withAlpha(0x457C6446, alpha));
            String caption = this.font.plainSubstrByWidth(preview.title, pw - 8);
            int captionW = this.font.width(caption);
            g.text(this.font, Component.literal(caption), px + Math.max(0, (pw - captionW) / 2),
                    GRID_BOTTOM + 11, withAlpha(INK_TITLE, alpha), false);
        }

        // Only show footer divider and "Sayfa X / Y" when there are multiple pages to browse.
        if (totalPages > 1) {
            g.fill(px + 8, 240, px + pw - 8, 241, withAlpha(0x427C6446, alpha));
            String pageStr = com.secretfire.text.Tx.s("secretfire.codex.w29") + (gridPage + 1) + " / " + totalPages;
            int pwText = this.font.width(pageStr);
            g.text(this.font, Component.literal(pageStr), px + (pw - pwText) / 2, NAV_Y + 5, withAlpha(INK_MUTED, alpha), false);
        }
    }

    private void renderSearchResultsLeftPage(
            GuiGraphicsExtractor g,
            int pageStart,
            int pageCount,
            int totalPages,
            int hoveredSlot,
            float alpha
    ) {
        if (alpha < 0.06f) {
            return;
        }
        int px = LEFT_PAGE_X;
        int py = 20;
        int pw = LEFT_PAGE_W;

        Component titleComp = Component.translatable("codex.secretfire.search_results_title");
        int titleW = this.font.width(titleComp);
        g.text(this.font, titleComp, px + Math.max(0, (pw - titleW) / 2), py, withAlpha(INK_TITLE, alpha), false);

        Component countComp = Component.translatable("codex.secretfire.search_results_count", searchResults.size());
        int countW = this.font.width(countComp);
        g.text(this.font, countComp, px + Math.max(0, (pw - countW) / 2), py + 11, withAlpha(INK_MUTED, alpha), false);

        int barY = py + 22;
        g.fill(px + 8, barY + 1, px + pw - 8, barY + 2, withAlpha(0x667C6446, alpha));
        int mid = px + pw / 2;
        g.fill(mid - 1, barY, mid + 2, barY + 1, withAlpha(0xFFC9933E, alpha * 0.85f));
        g.fill(mid, barY - 1, mid + 1, barY + 2, withAlpha(0xFFC9933E, alpha * 0.85f));

        if (pageCount <= 0) {
            Component emptyComp = Component.translatable("codex.secretfire.search_no_results");
            int ew = this.font.width(emptyComp);
            g.text(this.font, emptyComp, px + Math.max(0, (pw - ew) / 2), GRID_TOP + 54, withAlpha(INK_MUTED, alpha), false);
            return;
        }

        int previewIdx = Mth.clamp(hoveredSlot >= 0 ? hoveredSlot : searchSelectedSlot, 0, pageCount - 1);
        SearchMatch preview = searchResults.get(pageStart + previewIdx);
        String title = preview.entry() != null ? preview.entry().title : preview.questNode().title();
        int capLineY = activeCategory == 0 ? GRID_BOTTOM + 4 : GRID_BOTTOM + 6;
        int capTextY = activeCategory == 0 ? GRID_BOTTOM + 7 : GRID_BOTTOM + 11;
        g.fill(px + 12, capLineY, px + pw - 12, capLineY + 1, withAlpha(0x457C6446, alpha));
        String caption = this.font.plainSubstrByWidth(title, pw - 8);
        int captionW = this.font.width(caption);
        g.text(this.font, Component.literal(caption), px + Math.max(0, (pw - captionW) / 2),
                capTextY, withAlpha(INK_TITLE, alpha), false);

        if (totalPages > 1) {
            int navY = getEffectiveNavY();
            if (activeCategory != 0) {
                g.fill(px + 8, 240, px + pw - 8, 241, withAlpha(0x427C6446, alpha));
            }
            String pageStr = com.secretfire.text.Tx.s("secretfire.codex.w29") + (searchPage + 1) + " / " + totalPages;
            int pwText = this.font.width(pageStr);
            g.text(this.font, Component.literal(pageStr), px + (pw - pwText) / 2, navY + 5, withAlpha(INK_MUTED, alpha), false);
        }
    }

    private void renderRightPage(
            GuiGraphicsExtractor g,
            CategoryData cat,
            CodexEntry entry,
            List<CodexRecipeResolver.CodexRecipeView> recipes,
            double lx,
            double ly,
            float alpha,
            int slideX,
            HoverTarget hoverTooltip
    ) {
        if (alpha < 0.06f) {
            return;
        }
        int rx = RIGHT_PAGE_X + slideX;
        int ry = 20;
        int rw = RIGHT_PAGE_W;

        // Top showcase pedestal (30x30) + completely unobstructed header
        g.fill(rx, ry, rx + 30, ry + 30, withAlpha(0xFF1E1915, alpha));
        g.outline(rx, ry, 30, 30, withAlpha(0xFF6B563B, alpha));
        g.outline(rx + 1, ry + 1, 28, 28, withAlpha(cat.tabColor, alpha * 0.85f));
        if (alpha > 0.30f && !entry.icon.isEmpty()) {
            g.pose().pushMatrix();
            g.pose().translate(rx + 3.0f, ry + 3.0f);
            g.pose().scale(1.5f);
            g.item(entry.icon, 0, 0);
            g.pose().popMatrix();
            if (isInside(lx, ly, rx, ry, 30, 30)) {
                hoverTooltip.interactive = true;
                hoverTooltip.itemStack = entry.icon;
            }
        }

        int headTextX = rx + 36;
        int headTextW = rw - 36;
        int textY = drawWrappedTextClean(g, entry.title, headTextX, ry, headTextW, ry + 26, 9, withAlpha(INK_TITLE, alpha), 2);
        int inkCategoryCol = blendColor(cat.tabColor, INK_TITLE, 0.45f);
        textY = drawWrappedTextClean(g, entry.kindLabel, headTextX, textY + 1, headTextW, ry + 42, 9, withAlpha(inkCategoryCol, alpha), 2);

        int ruleY = Math.max(ry + 33, textY + 4);
        g.fill(rx, ruleY, rx + rw, ruleY + 1, withAlpha(0x66826846, alpha));

        // Bottom Acquisition / Visual Recipe Box pinned cleanly at bottom (y: 192..266, h = 74)
        int acqTop = 192;
        int acqH = 74;

        List<List<FormattedCharSequence>> wrappedStats = new ArrayList<>(entry.stats.size());
        int totalStatRows = 0;
        for (int s = 0; s < Math.min(2, entry.stats.size()); s++) {
            StatLine st = entry.stats.get(s);
            List<FormattedCharSequence> lines = this.font.split(FormattedText.of(st.label + ": " + st.value), rw - 10);
            int capped = Math.min(2, Math.max(1, lines.size()));
            wrappedStats.add(lines.subList(0, capped));
            totalStatRows += capped;
        }
        int statsHeight = totalStatRows > 0 ? totalStatRows * 9 + 4 : 0;

        // Body flows straight out of the rule; stats follow the text instead of floating in a dead middle gap.
        int bodyY = ruleY + 6;
        int bodyLimit = acqTop - 6;
        int descEndY = drawWrappedTextWithEllipsis(g, entry.description, rx, bodyY, rw, bodyLimit, 9, withAlpha(INK_BODY, alpha));
        int statsTop = Math.max(bodyY + 12, descEndY + 4);

        if (!wrappedStats.isEmpty() && statsTop + statsHeight <= acqTop - 4) {
            g.fill(rx, statsTop - 3, rx + rw, statsTop - 2, withAlpha(0x557C6446, alpha));
            int sy = statsTop;
            for (int s = 0; s < wrappedStats.size(); s++) {
                StatLine st = entry.stats.get(s);
                List<FormattedCharSequence> lines = wrappedStats.get(s);
                g.fill(rx, sy + 2, rx + 5, sy + 7, withAlpha(0xFF281F15, alpha));
                g.fill(rx + 1, sy + 3, rx + 4, sy + 6, withAlpha(st.dotColor, alpha));
                for (int li = 0; li < lines.size(); li++) {
                    g.text(this.font, lines.get(li), rx + 8, sy, withAlpha(INK_BODY, alpha), false);
                    sy += 9;
                }
            }
            statsTop = sy;
        }

        // Field note: a short acquisition line only when it truly fits between stats and the bottom plate.
        if (entry.howToObtain != null && !entry.howToObtain.isBlank() && !recipes.isEmpty()
                && !recipes.get(Mth.clamp(activeRecipeVariant, 0, recipes.size() - 1)).smelting()) {
            int noteY = statsTop + 3;
            if (acqTop - 4 - noteY >= 20) {
                g.fill(rx, noteY - 3, rx + rw, noteY - 2, withAlpha(0x3A7C6446, alpha));
                g.text(this.font, Component.literal(com.secretfire.text.Tx.s("secretfire.codex.t001")), rx, noteY, withAlpha(INK_ACCENT, alpha), false);
                drawWrappedTextWithEllipsis(g, entry.howToObtain, rx, noteY + 10, rw, acqTop - 4, 9, withAlpha(INK_MUTED, alpha));
            }
        }

        renderRightBottomBox(g, entry, recipes, rx, acqTop, rw, acqH, lx, ly, alpha, hoverTooltip);
    }

    /** Soft parchment tint with delicate brass corner ticks instead of heavy full-border nested boxes. */
    private void drawParchmentInsetPanel(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
        g.fill(x, y, x + w, y + h, withAlpha(0x146E5232, alpha));
        g.fill(x + 4, y, x + w - 4, y + 1, withAlpha(0x347C603E, alpha));
        g.fill(x + 4, y + h - 1, x + w - 4, y + h, withAlpha(0x267C603E, alpha));
        int corner = withAlpha(0x969C7746, alpha);
        g.fill(x, y, x + 4, y + 1, corner);
        g.fill(x, y, x + 1, y + 4, corner);
        g.fill(x + w - 4, y, x + w, y + 1, corner);
        g.fill(x + w - 1, y, x + w, y + 4, corner);
        g.fill(x, y + h - 1, x + 4, y + h, corner);
        g.fill(x, y + h - 4, x + 1, y + h, corner);
        g.fill(x + w - 4, y + h - 1, x + w, y + h, corner);
        g.fill(x + w - 1, y + h - 4, x + w, y + h, corner);
    }

    private void renderRightBottomBox(
            GuiGraphicsExtractor g,
            CodexEntry entry,
            List<CodexRecipeResolver.CodexRecipeView> recipes,
            int rx,
            int boxTop,
            int rw,
            int boxH,
            double lx,
            double ly,
            float alpha,
            HoverTarget hoverTooltip
    ) {
        drawParchmentInsetPanel(g, rx, boxTop, rw, boxH, alpha);

        if (!recipes.isEmpty()) {
            CodexRecipeResolver.CodexRecipeView recipe = recipes.get(activeRecipeVariant);
            String title = recipe.stationLabel();
            // stationLabel is a translation key now; the hard-coded Turkish label also showed in English.
            g.text(this.font, Component.translatable(title), rx + 5, boxTop + 4, withAlpha(INK_ACCENT, alpha), false);

            if (recipes.size() > 1) {
                String vLabel = (activeRecipeVariant + 1) + "/" + recipes.size();
                int switchW = 28;
                int switchX = rx + rw - switchW - 4;
                int switchY = boxTop + 3;
                boolean hoverSwitch = isInside(lx, ly, switchX, switchY, switchW, 11);
                if (hoverSwitch) {
                    hoverTooltip.interactive = true;
                }
                g.fill(switchX, switchY, switchX + switchW, switchY + 11, withAlpha(hoverSwitch ? 0x45B07A28 : 0x265B482E, alpha));
                g.outline(switchX, switchY, switchW, 11, withAlpha(hoverSwitch ? 0xFFD99E38 : 0xFF7D6545, alpha));
                int vw = this.font.width(vLabel);
                g.text(this.font, Component.literal(vLabel), switchX + (switchW - vw) / 2, switchY + 2, withAlpha(INK_TITLE, alpha), false);
            }

            long cycleMs = System.currentTimeMillis();
            if (!recipe.smelting()) {
                int cellPitch = 18;
                int gridStartX = rx + 8;
                int gridStartY = boxTop + 16;
                for (int r = 0; r < 3; r++) {
                    for (int c = 0; c < 3; c++) {
                        int cx = gridStartX + c * cellPitch;
                        int cy = gridStartY + r * cellPitch;
                        ItemStack stack = recipe.pickSlotStack(r * 3 + c, cycleMs);
                        boolean hoverCell = !stack.isEmpty() && isInside(lx, ly, cx, cy, 18, 18);
                        g.blit(
                                RenderPipelines.GUI_TEXTURED,
                                SHEET_TEX,
                                cx,
                                cy,
                                (float) UI_SLOT18_U,
                                hoverCell ? 20.0f : 0.0f,
                                18,
                                18,
                                SHEET_W,
                                SHEET_H,
                                withAlpha(0xFFFFFFFF, alpha)
                        );
                        if (!stack.isEmpty() && alpha > 0.30f) {
                            g.item(stack, cx + 1, cy + 1);
                            if (playerOwnedItems.contains(stack.getItem())) {
                                drawOwnedPip(g, cx + 13, cy + 13, alpha);
                            }
                            if (hoverCell) {
                                hoverTooltip.interactive = true;
                                hoverTooltip.itemStack = stack;
                                if (isCrossLinkable(stack)) {
                                    drawCrossLinkDot(g, cx + 2, cy + 14, alpha);
                                }
                            }
                        }
                    }
                }

                int arrowX = gridStartX + 60;
                int arrowY = gridStartY + 19;
                g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, arrowX, arrowY, (float) UI_ICON16_U, 0.0f, 16, 16, SHEET_W, SHEET_H, withAlpha(0xFFFFFFFF, alpha));

                int outX = arrowX + 22;
                int outY = gridStartY + 18;
                boolean hoverOut = isInside(lx, ly, outX, outY, 18, 18);
                g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, outX, outY, (float) UI_SLOT18_U, hoverOut ? 20.0f : 40.0f, 18, 18, SHEET_W, SHEET_H, withAlpha(0xFFFFFFFF, alpha));
                if (alpha > 0.30f) {
                    g.item(recipe.output(), outX + 1, outY + 1);
                    if (recipe.output().getCount() > 1) {
                        g.itemDecorations(this.font, recipe.output(), outX + 1, outY + 1);
                    }
                    if (hoverOut) {
                        hoverTooltip.interactive = true;
                        hoverTooltip.itemStack = recipe.output();
                    }
                }

                int noteX = outX + 23;
                int noteW = rx + rw - noteX - 4;
                if (noteW >= 34) {
                    String badge = entry.statusTag != null ? entry.statusTag : (recipe.output().getCount() > 1 ? recipe.output().getCount() + com.secretfire.text.Tx.s("secretfire.codex.t002") : "");
                    if (!badge.isEmpty()) {
                        int badgeCol = entry.statusTag != null ? 0xFF236E48 : INK_MUTED;
                        drawWrappedTextClean(g, badge, noteX, gridStartY + 14, noteW, gridStartY + 46, 9, withAlpha(badgeCol, alpha), 3);
                    }
                }
            } else {
                int rowY = boxTop + 20;
                int inX = rx + 10;
                ItemStack inStack = recipe.pickSlotStack(0, cycleMs);
                boolean hoverIn = !inStack.isEmpty() && isInside(lx, ly, inX, rowY, 18, 18);
                g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, inX, rowY, (float) UI_SLOT18_U, hoverIn ? 20.0f : 0.0f, 18, 18, SHEET_W, SHEET_H, withAlpha(0xFFFFFFFF, alpha));
                if (!inStack.isEmpty() && alpha > 0.30f) {
                    g.item(inStack, inX + 1, rowY + 1);
                    if (playerOwnedItems.contains(inStack.getItem())) {
                        drawOwnedPip(g, inX + 13, rowY + 13, alpha);
                    }
                    if (hoverIn) {
                        hoverTooltip.interactive = true;
                        hoverTooltip.itemStack = inStack;
                        if (isCrossLinkable(inStack)) {
                            drawCrossLinkDot(g, inX + 2, rowY + 14, alpha);
                        }
                    }
                }

                int flameX = inX + 23;
                g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, flameX, rowY + 1, (float) UI_ICON16_U, 18.0f, 16, 16, SHEET_W, SHEET_H, withAlpha(0xFFFFFFFF, alpha));

                int outX = flameX + 22;
                boolean hoverOut = isInside(lx, ly, outX, rowY, 18, 18);
                g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, outX, rowY, (float) UI_SLOT18_U, hoverOut ? 20.0f : 40.0f, 18, 18, SHEET_W, SHEET_H, withAlpha(0xFFFFFFFF, alpha));
                if (alpha > 0.30f) {
                    g.item(recipe.output(), outX + 1, rowY + 1);
                    if (recipe.output().getCount() > 1) {
                        g.itemDecorations(this.font, recipe.output(), outX + 1, rowY + 1);
                    }
                    if (hoverOut) {
                        hoverTooltip.interactive = true;
                        hoverTooltip.itemStack = recipe.output();
                    }
                }

                drawWrappedTextWithEllipsis(g, entry.howToObtain, rx + 5, boxTop + 44, rw - 10, boxTop + boxH - 4, 9, withAlpha(INK_BODY, alpha));
            }
            return;
        }

        // Natural Resource / Location / Boss Loot Strip View
        String headerLabel = entry.statusTag != null ? entry.statusTag : com.secretfire.text.Tx.s("secretfire.codex.t003");
        int headerCol = entry.statusTag != null
                ? (entry.statusPositive ? 0xFF236E48 : INK_ACCENT)
                : INK_ACCENT;
        g.text(this.font, Component.literal(headerLabel), rx + 5, boxTop + 4, withAlpha(headerCol, alpha), false);

        boolean hasLootIcons = entry.relatedItems != null && !entry.relatedItems.isEmpty();
        int textBottom = hasLootIcons ? (boxTop + boxH - 27) : (boxTop + boxH - 4);
        drawWrappedTextWithEllipsis(g, entry.howToObtain, rx + 5, boxTop + 16, rw - 10, textBottom, 9, withAlpha(INK_BODY, alpha));

        if (hasLootIcons) {
            int iconY = boxTop + boxH - 23;
            int maxIcons = Math.min(7, entry.relatedItems.size());
            for (int r = 0; r < maxIcons; r++) {
                ItemStack dropStack = entry.relatedItems.get(r);
                int ix = rx + 6 + r * 24;
                boolean hoverDrop = isInside(lx, ly, ix, iconY, 18, 18);
                g.blit(
                        RenderPipelines.GUI_TEXTURED,
                        SHEET_TEX,
                        ix,
                        iconY,
                        (float) UI_SLOT18_U,
                        hoverDrop ? 20.0f : 0.0f,
                        18,
                        18,
                        SHEET_W,
                        SHEET_H,
                        withAlpha(0xFFFFFFFF, alpha)
                );
                if (!dropStack.isEmpty() && alpha > 0.30f) {
                    g.item(dropStack, ix + 1, iconY + 1);
                    if (hoverDrop) {
                        hoverTooltip.interactive = true;
                        hoverTooltip.itemStack = dropStack;
                        if (isCrossLinkable(dropStack)) {
                            drawCrossLinkDot(g, ix + 2, iconY + 14, alpha);
                        }
                    }
                }
            }
        }
    }

    private int drawWrappedTextClean(
            GuiGraphicsExtractor g,
            String text,
            int x,
            int y,
            int maxW,
            int maxBottomY,
            int linePitch,
            int color,
            int maxLines
    ) {
        if (text == null || text.isEmpty()) {
            return y;
        }
        List<FormattedCharSequence> lines = this.font.split(FormattedText.of(text), maxW);
        int cursorY = y;
        int limit = Math.min(maxLines, lines.size());
        for (int i = 0; i < limit; i++) {
            if (cursorY + linePitch > maxBottomY) {
                break;
            }
            g.text(this.font, lines.get(i), x, cursorY, color, false);
            cursorY += linePitch;
        }
        return cursorY;
    }

    /**
     * Wraps text cleanly by word boundaries and ends the last visible line with "..." if overflowing maxBottomY,
     * guaranteeing zero clipped half-clauses or footer overlap. Returns the cursor Y after the last drawn line.
     */
    private int drawWrappedTextWithEllipsis(
            GuiGraphicsExtractor g,
            String text,
            int x,
            int y,
            int maxW,
            int maxBottomY,
            int linePitch,
            int color
    ) {
        if (text == null || text.isEmpty() || maxBottomY <= y) {
            return y;
        }
        int maxRows = Math.max(1, (maxBottomY - y) / linePitch);
        String[] words = text.trim().split("\\s+");
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean truncated = false;

        for (int i = 0; i < words.length; i++) {
            String w = words[i];
            String candidate = current.length() == 0 ? w : current + " " + w;
            if (this.font.width(candidate) <= maxW) {
                current.setLength(0);
                current.append(candidate);
            } else {
                if (lines.size() + 1 >= maxRows) {
                    truncated = true;
                    break;
                }
                if (current.length() > 0) {
                    lines.add(current.toString());
                    current.setLength(0);
                    current.append(w);
                } else {
                    lines.add(this.font.plainSubstrByWidth(w, maxW));
                }
            }
        }
        if (current.length() > 0 && lines.size() < maxRows) {
            lines.add(current.toString());
        } else if (current.length() > 0) {
            truncated = true;
        }

        if (truncated && !lines.isEmpty()) {
            int lastIdx = lines.size() - 1;
            String last = lines.get(lastIdx);
            String ell = "...";
            int allowW = Math.max(8, maxW - this.font.width(ell));
            while (!last.isEmpty() && this.font.width(last) > allowW) {
                int sp = last.lastIndexOf(' ');
                if (sp > 0) {
                    last = last.substring(0, sp);
                } else {
                    last = this.font.plainSubstrByWidth(last, allowW);
                    break;
                }
            }
            lines.set(lastIdx, last + ell);
        }

        for (int i = 0; i < lines.size(); i++) {
            g.text(this.font, Component.literal(lines.get(i)), x, y + i * linePitch, color, false);
        }
        return y + lines.size() * linePitch;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        updateLayoutMetrics();
        if (isOpening()) {
            skipOpeningAnimation();
            return true;
        }
        double lx = toSettledLocalX(event.x());
        double ly = toSettledLocalY(event.y());
        if (event.button() == 0 && searchBox != null && searchBox.visible) {
            int[] sb = getSearchBoxLocalBounds(activeCategory);
            if (!searchBox.getValue().isEmpty() && isInside(lx, ly, sb[0] + sb[2] - 14, sb[1], 14, sb[3])) {
                clearSearchQuery();
                playClickSound(0.92f);
                return true;
            }
        }
        if (super.mouseClicked(event, doubleClick)) {
            saveSessionState();
            return true;
        }
        if (event.button() == 0 && searchBox != null && searchBox.visible) {
            int[] sb = getSearchBoxLocalBounds(activeCategory);
            if (isInside(lx, ly, sb[0], sb[1], sb[2], sb[3])) {
                this.setFocused(searchBox);
                searchBox.setFocused(true);
                return true;
            }
        }
        if (event.button() == 3) {
            // Dedicated mouse back button mirrors the on-page ← control.
            if (navigateBack()) {
                saveSessionState();
                return true;
            }
            return false;
        }
        if (event.button() == 0) {
            if (isSearchActive()) {
                SearchMatch match = getSelectedSearchMatch();
                if (match != null) {
                    if (match.entry() != null) {
                        return handleRightBottomClick(match.entry(), lx, ly);
                    }
                    if (match.questNode() != null) {
                        return handleQuestGearClick(match.questNode(), lx, ly);
                    }
                }
                return false;
            }

            if (activeCategory == 0) {
                if (handleQuestTreeClick(lx, ly)) {
                    return true;
                }
                return false;
            }

            CategoryData cat = categories.get(activeCategory);
            int pageStart = gridPage * ITEMS_PER_PAGE;
            int pageCount = Math.min(ITEMS_PER_PAGE, cat.entries.size() - pageStart);
            if (pageCount > 0) {
                CodexEntry entry = cat.entries.get(pageStart + selectedSlot);
                if (handleRightBottomClick(entry, lx, ly)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean handleRightBottomClick(CodexEntry entry, double lx, double ly) {
        int rx = RIGHT_PAGE_X;
        int rw = RIGHT_PAGE_W;
        int boxTop = 192;
        int boxH = 74;

        List<CodexRecipeResolver.CodexRecipeView> recipes = entry.recipeTarget != null
                ? CodexRecipeResolver.resolveAllForItem(this.minecraft, entry.recipeTarget)
                : List.of();

        if (!recipes.isEmpty()) {
            if (recipes.size() > 1) {
                int switchW = 28;
                int switchX = rx + rw - switchW - 4;
                int switchY = boxTop + 3;
                if (isInside(lx, ly, switchX, switchY, switchW, 11)) {
                    activeRecipeVariant = (activeRecipeVariant + 1) % recipes.size();
                    playClickSound(1.18f);
                    return true;
                }
            }

            CodexRecipeResolver.CodexRecipeView recipe = recipes.get(activeRecipeVariant);
            long cycleMs = System.currentTimeMillis();
            if (!recipe.smelting()) {
                int cellPitch = 18;
                int gridStartX = rx + 8;
                int gridStartY = boxTop + 16;
                for (int r = 0; r < 3; r++) {
                    for (int c = 0; c < 3; c++) {
                        int cx = gridStartX + c * cellPitch;
                        int cy = gridStartY + r * cellPitch;
                        if (isInside(lx, ly, cx, cy, 18, 18)) {
                            ItemStack stack = recipe.pickSlotStack(r * 3 + c, cycleMs);
                            if (tryNavigateToItem(stack)) {
                                return true;
                            }
                        }
                    }
                }
            } else {
                int rowY = boxTop + 20;
                int inX = rx + 10;
                if (isInside(lx, ly, inX, rowY, 18, 18)) {
                    ItemStack inStack = recipe.pickSlotStack(0, cycleMs);
                    if (tryNavigateToItem(inStack)) {
                        return true;
                    }
                }
            }
            return false;
        }

        if (entry.relatedItems != null && !entry.relatedItems.isEmpty()) {
            int iconY = boxTop + boxH - 23;
            int maxIcons = Math.min(7, entry.relatedItems.size());
            for (int r = 0; r < maxIcons; r++) {
                int ix = rx + 6 + r * 24;
                if (isInside(lx, ly, ix, iconY, 18, 18)) {
                    if (tryNavigateToItem(entry.relatedItems.get(r))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void selectCategory(int tabIdx) {
        if (tabIdx < 0 || tabIdx >= categories.size()) {
            return;
        }
        if (isSearchActive() || (searchBox != null && searchBox.isFocused())) {
            clearSearchStateQuietly(true);
        }
        if (tabIdx != activeCategory) {
            pushHistory();
            // Chapter jumps riffle a stack; page-internal turns keep the single crisp leaf.
            triggerPageMotion(tabIdx > activeCategory ? 1 : -1, 3);
            activeCategory = tabIdx;
            gridPage = 0;
            selectedSlot = 0;
            activeRecipeVariant = 0;
            syncPageWidgets();
            saveSessionState();
            playPageSound(1.06f);
        } else {
            gridPage = 0;
            selectedSlot = 0;
            syncPageWidgets();
            saveSessionState();
            playClickSound(1.02f);
        }
    }

    private void changeGridPage(int targetPage, int dir) {
        if (isSearchActive()) {
            int totalPages = Math.max(1, (searchResults.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
            int clamped = Mth.clamp(targetPage, 0, totalPages - 1);
            if (clamped == searchPage) {
                return;
            }
            searchPage = clamped;
            searchSelectedSlot = 0;
            activeRecipeVariant = 0;
            syncPageWidgets();
            triggerPageMotion(dir);
            playPageSound(dir >= 0 ? 1.04f : 0.96f);
            return;
        }
        CategoryData cat = categories.get(activeCategory);
        int totalPages = Math.max(1, (cat.entries.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
        int clamped = Mth.clamp(targetPage, 0, totalPages - 1);
        if (clamped == gridPage) {
            return;
        }
        gridPage = clamped;
        selectedSlot = 0;
        activeRecipeVariant = 0;
        syncPageWidgets();
        triggerPageMotion(dir);
        playPageSound(dir >= 0 ? 1.04f : 0.96f);
    }

    private boolean tryNavigateToItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        EntryRef ref = itemLookupMap.get(stack.getItem());
        if (ref == null) {
            return false;
        }
        boolean wasSearching = isSearchActive();
        if (wasSearching) {
            clearSearchStateQuietly(true);
        }
        boolean pageOrCatChanged = wasSearching || (ref.categoryIndex != activeCategory || ref.pageIndex != gridPage);
        pushHistory();
        activeCategory = ref.categoryIndex;
        gridPage = ref.pageIndex;
        selectedSlot = ref.slotIndex;
        activeRecipeVariant = 0;
        syncPageWidgets();
        saveSessionState();
        triggerPageMotion(1);
        if (pageOrCatChanged) {
            playPageSound(1.06f);
        } else {
            playClickSound(1.15f);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        boolean searching = isSearchActive();
        if (!searching && activeCategory == 0) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        CategoryData cat = categories.get(activeCategory);
        int totalPages = searching
                ? Math.max(1, (searchResults.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE)
                : Math.max(1, (cat.entries.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
        int curPage = searching ? searchPage : gridPage;
        if (totalPages > 1) {
            if (scrollY < -0.1 && curPage < totalPages - 1) {
                changeGridPage(curPage + 1, 1);
                return true;
            }
            if (scrollY > 0.1 && curPage > 0) {
                changeGridPage(curPage - 1, -1);
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (isOpening() && key != InputConstants.KEY_ESCAPE) {
            skipOpeningAnimation();
            return true;
        }
        if (searchBox != null && searchBox.isFocused()) {
            if (key == InputConstants.KEY_ESCAPE) {
                clearSearchQuery();
                searchBox.setFocused(false);
                this.setFocused(null);
                playClickSound(0.90f);
                return true;
            }
            if (searchBox.keyPressed(event)) {
                return true;
            }
            if (key != InputConstants.KEY_TAB) {
                return true;
            }
        }
        if (key == InputConstants.KEY_SLASH && searchBox != null && searchBox.visible) {
            this.setFocused(searchBox);
            searchBox.setFocused(true);
            return true;
        }
        if (key == InputConstants.KEY_BACKSPACE && (searchBox == null || !searchBox.isFocused())) {
            // Never steal backspace while the player is editing a query.
            if (navigateBack()) {
                saveSessionState();
                return true;
            }
        }
        if (key == InputConstants.KEY_ESCAPE
                || key == InputConstants.KEY_E
                || (this.minecraft != null && this.minecraft.options.keyInventory.matches(event))) {
            playClickSound(0.95f);
            this.onClose();
            return true;
        }

        CategoryData cat = categories.get(activeCategory);
        int totalPages = Math.max(1, (cat.entries.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);

        if (isSearchActive()) {
            int searchTotalPages = Math.max(1, (searchResults.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE);
            if (key == InputConstants.KEY_LEFT) {
                if (searchPage > 0) {
                    changeGridPage(searchPage - 1, -1);
                }
                return true;
            }
            if (key == InputConstants.KEY_RIGHT) {
                if (searchPage + 1 < searchTotalPages) {
                    changeGridPage(searchPage + 1, 1);
                }
                return true;
            }
        }

        if (key == InputConstants.KEY_LEFT) {
            if (gridPage > 0) {
                changeGridPage(gridPage - 1, -1);
            } else if (activeCategory > 0) {
                activeCategory--;
                CategoryData prevCat = categories.get(activeCategory);
                gridPage = Math.max(0, (prevCat.entries.size() + ITEMS_PER_PAGE - 1) / ITEMS_PER_PAGE - 1);
                selectedSlot = 0;
                activeRecipeVariant = 0;
                syncPageWidgets();
                triggerPageMotion(-1, 3);
                playPageSound(0.96f);
            }
            return true;
        }
        if (key == InputConstants.KEY_RIGHT) {
            if (gridPage + 1 < totalPages) {
                changeGridPage(gridPage + 1, 1);
            } else if (activeCategory + 1 < categories.size()) {
                selectCategory(activeCategory + 1);
            }
            return true;
        }
        if (key == InputConstants.KEY_UP && activeCategory > 0) {
            selectCategory(activeCategory - 1);
            return true;
        }
        if (key == InputConstants.KEY_DOWN && activeCategory + 1 < categories.size()) {
            selectCategory(activeCategory + 1);
            return true;
        }
        if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_9) {
            int idx = key - InputConstants.KEY_1;
            if (idx < categories.size()) {
                selectCategory(idx);
                return true;
            }
        }
        return super.keyPressed(event);
    }

    private void triggerPageMotion(int dir) {
        triggerPageMotion(dir, 1);
    }

    /** {@code leafCount > 1} riffles a short stack, used for chapter jumps so browsing reads heavier. */
    private void triggerPageMotion(int dir, int leafCount) {
        pageTurnDir = dir;
        pageTurnLeafCount = Math.max(1, leafCount);
        pageTurnAtNanos = System.nanoTime();
        spawnPageFlipDust(dir);
    }

    /** A few parchment-coloured motes kicked off the sweeping fore-edge so the paper feels physical. */
    private void spawnPageFlipDust(int dir) {
        float edgeX = HALF_BOOK_W + (dir >= 0 ? 52.0f : -52.0f);
        for (int i = 0; i < 4; i++) {
            float y = 80.0f + i * 46.0f + nextRandRange(-8.0f, 8.0f);
            spawnParticle(edgeX + nextRandRange(-6.0f, 6.0f), y,
                    dir * nextRandRange(0.010f, 0.030f), nextRandRange(-0.03f, -0.01f),
                    nextRandRange(0.22f, 0.38f), 1.0f, i % 2 == 0 ? 0xFFE8D9BC : 0xFFE9A552, false);
        }
    }

    private static void playBookOpenSound() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSoundManager() != null) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 0.84f));
        }
    }

    private static void playPageSound(float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSoundManager() != null) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, pitch));
        }
    }

    private static void playClickSound(float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSoundManager() != null) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch));
        }
    }

    private ProgressSummary computeCategoryProgress(CategoryData cat) {
        return computeProgressSummary(cat.id, cat.entries.size(), bondScore, rekindledCount,
                discoveredTablets.size(), tyrantDefeated, mainHearthRekindled);
    }

    /**
     * Reference shelves earn no bar: a permanent 100% bar fakes progress that does not exist.
     * Only the three tracks with real, tracked state get a measurable summary.
     */
    static ProgressSummary computeProgressSummary(
            String id,
            int entryCount,
            int bond,
            int rekindled,
            int tablets,
            boolean tyrantDown,
            boolean hearthRekindled
    ) {
        if ("transition".equals(id)) {
            float ratio = (rekindled + tablets) / 9.0f;
            return new ProgressSummary(com.secretfire.text.Tx.s("secretfire.codex.t004") + rekindled + com.secretfire.text.Tx.s("secretfire.codex.t005") + tablets + "/6", ratio, true);
        }
        if ("tablets".equals(id)) {
            return new ProgressSummary(com.secretfire.text.Tx.s("secretfire.codex.t006") + tablets + " / 6", tablets / 6.0f, true);
        }
        if ("bosses".equals(id)) {
            if (hearthRekindled) {
                return new ProgressSummary(com.secretfire.text.Tx.s("secretfire.codex.t007"), 1.0f, true);
            }
            if (tyrantDown) {
                return new ProgressSummary(com.secretfire.text.Tx.s("secretfire.codex.t008"), 0.72f, true);
            }
            return new ProgressSummary(com.secretfire.text.Tx.s("secretfire.codex.t009") + bond + " / 70", Math.min(1.0f, bond / 70.0f), true);
        }
        return new ProgressSummary(com.secretfire.text.Tx.s("secretfire.codex.w32") + entryCount + com.secretfire.text.Tx.s("secretfire.codex.t010"), 0.0f, false);
    }

    // Turkish-aware search normalization

    /**
     * Locale-independent lowercase plus removal of the dotted-capital combining mark, so İ, I and i all
     * normalize to "i" and "İtici" / "ITICI" / "itici" collapse to the same key.
     */
    static String normalizeTurkishSearch(String input) {
        if (input == null) {
            return "";
        }
        String nfc = Normalizer.normalize(input, Normalizer.Form.NFC);
        return nfc.toLowerCase(Locale.ROOT).replace("\u0307", "").trim();
    }

    /** Folds Turkish letters to ASCII so "isik" finds "Işık" and "iticI" finds "İtici". */
    static String foldTurkishAscii(String normalized) {
        if (normalized == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            sb.append(switch (c) {
                case 'ı' -> 'i';
                case 'ş' -> 's';
                case 'ğ' -> 'g';
                case 'ü' -> 'u';
                case 'ö' -> 'o';
                case 'ç' -> 'c';
                case 'â' -> 'a';
                case 'î' -> 'i';
                case 'û' -> 'u';
                default -> c;
            });
        }
        return sb.toString();
    }

    /**
     * Normalizes text for natural, typo-tolerant search:
     * Turkish-safe lowercase + ASCII folding (İ/I/ı->i, Ş->s, Ğ->g, Ü->u, Ö->o, Ç->c),
     * punctuation converted to spaces, and repeated whitespace collapsed to single spaces.
     */
    static String normalizeSearchText(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String folded = foldTurkishAscii(normalizeTurkishSearch(input));
        StringBuilder sb = new StringBuilder(folded.length());
        boolean prevSpace = true;
        for (int i = 0; i < folded.length(); i++) {
            char c = folded.charAt(i);
            if (isSearchSeparator(c)) {
                if (!prevSpace) {
                    sb.append(' ');
                    prevSpace = true;
                }
            } else {
                sb.append(c);
                prevSpace = false;
            }
        }
        int len = sb.length();
        if (len > 0 && sb.charAt(len - 1) == ' ') {
            sb.setLength(len - 1);
        }
        return sb.toString();
    }

    private static boolean isSearchSeparator(char c) {
        return Character.isWhitespace(c)
                || c == '.' || c == ':' || c == '-' || c == '_'
                || c == '\'' || c == '/' || c == ',' || c == ';'
                || c == '(' || c == ')' || c == '[' || c == ']'
                || c == '•' || c == '·' || c == '—' || c == '–';
    }

    /**
     * Tolerant match supporting Turkish folding, punctuation-insensitive and compact ("9.gezegen"/"anaocak")
     * spelling, plus order-independent multi-word queries ("gezegen 9", "termonit y25").
     */
    static boolean matchesSearchQuery(String haystack, String rawQuery) {
        if (haystack == null || rawQuery == null) {
            return false;
        }
        String qNorm = normalizeSearchText(rawQuery);
        if (qNorm.isEmpty()) {
            return false;
        }
        String hNorm = normalizeSearchText(haystack);
        if (hNorm.isEmpty()) {
            return false;
        }
        if (hNorm.contains(qNorm)) {
            return true;
        }
        String hCompact = hNorm.replace(" ", "");
        String qCompact = qNorm.replace(" ", "");
        if (!qCompact.isEmpty() && hCompact.contains(qCompact)) {
            return true;
        }
        String[] tokens = qNorm.split(" ");
        if (tokens.length > 1) {
            for (String tok : tokens) {
                if (tok.isEmpty()) {
                    continue;
                }
                if (!hNorm.contains(tok) && !hCompact.contains(tok)) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    /** Scores a codex record across title (3), subtitle/category (2), and body/combined keywords (1). */
    static int scoreSearchFields(String title, String subtitle, String body, String rawQuery) {
        if (matchesSearchQuery(title, rawQuery)) {
            return 3;
        }
        if (matchesSearchQuery(subtitle, rawQuery)) {
            return 2;
        }
        if (matchesSearchQuery(body, rawQuery)) {
            return 1;
        }
        String combined = (title != null ? title : "")
                + " " + (subtitle != null ? subtitle : "")
                + " " + (body != null ? body : "");
        return matchesSearchQuery(combined, rawQuery) ? 1 : 0;
    }

    private int scoreCatalogMatch(String categoryTitle, CodexEntry entry, String query) {
        StringBuilder subtitle = new StringBuilder();
        if (entry.kindLabel != null) {
            subtitle.append(entry.kindLabel).append(' ');
        }
        if (categoryTitle != null) {
            subtitle.append(categoryTitle).append(' ');
        }
        if (entry.statusTag != null) {
            subtitle.append(entry.statusTag).append(' ');
        }
        if (!entry.icon.isEmpty()) {
            subtitle.append(entry.icon.getHoverName().getString());
        }

        StringBuilder body = new StringBuilder();
        if (entry.description != null) {
            body.append(entry.description).append(' ');
        }
        if (entry.howToObtain != null) {
            body.append(entry.howToObtain).append(' ');
        }
        if (entry.stats != null) {
            for (StatLine st : entry.stats) {
                body.append(st.label).append(' ').append(st.value).append(' ');
            }
        }
        if (entry.relatedItems != null) {
            for (ItemStack rel : entry.relatedItems) {
                if (!rel.isEmpty()) {
                    body.append(rel.getHoverName().getString()).append(' ');
                }
            }
        }
        return scoreSearchFields(entry.title, subtitle.toString(), body.toString(), query);
    }

    private int scoreQuestNodeMatch(String categoryTitle, QuestTreeCatalog.QuestNode node, String query) {
        StringBuilder subtitle = new StringBuilder();
        if (node.chapterTitle() != null) {
            subtitle.append(node.chapterTitle()).append(' ');
        }
        if (categoryTitle != null) {
            subtitle.append(categoryTitle).append(' ');
        }
        if (!node.icon().isEmpty()) {
            subtitle.append(node.icon().getHoverName().getString());
        }

        StringBuilder body = new StringBuilder();
        if (node.engineerNote() != null) {
            body.append(node.engineerNote()).append(' ');
        }
        if (node.concreteStep() != null) {
            body.append(node.concreteStep()).append(' ');
        }
        if (node.requiredGear() != null) {
            for (ItemStack gear : node.requiredGear()) {
                if (!gear.isEmpty()) {
                    body.append(gear.getHoverName().getString()).append(' ');
                }
            }
        }
        return scoreSearchFields(node.title(), subtitle.toString(), body.toString(), query);
    }

    private void rebuildSearchResults(String trimmed) {
        this.searchResults.clear();
        if (trimmed == null || trimmed.isEmpty()) {
            return;
        }
        for (int ci = 1; ci < categories.size(); ci++) {
            CategoryData cat = categories.get(ci);
            List<CodexEntry> entries = cat.entries;
            for (int ei = 0; ei < entries.size(); ei++) {
                CodexEntry entry = entries.get(ei);
                int score = scoreCatalogMatch(cat.title, entry, trimmed);
                if (score > 0) {
                    searchResults.add(new SearchMatch(ci, ei, score, entry, null));
                }
            }
        }
        String questCatTitle = categories.isEmpty() ? "" : categories.get(0).title;
        for (int ni = 0; ni < questNodes.size(); ni++) {
            QuestTreeCatalog.QuestNode node = questNodes.get(ni);
            int score = scoreQuestNodeMatch(questCatTitle, node, trimmed);
            if (score > 0) {
                searchResults.add(new SearchMatch(0, ni, score, null, node));
            }
        }
        searchResults.sort((a, b) -> Integer.compare(b.score(), a.score()));
    }

    private void onSearchQueryChanged(String rawQuery) {
        if (suppressingSearchResponder) {
            return;
        }
        String trimmed = rawQuery == null ? "" : rawQuery.trim();
        this.activeSearchQuery = trimmed;
        this.searchPage = 0;
        this.searchSelectedSlot = 0;
        this.activeRecipeVariant = 0;

        rebuildSearchResults(trimmed);
        syncPageWidgets();
    }

    private static float easeOutCubic(float x) {
        float t = 1.0f - Mth.clamp(x, 0.0f, 1.0f);
        return 1.0f - t * t * t;
    }

    private static float easeOutBack(float x) {
        float t = Mth.clamp(x, 0.0f, 1.0f) - 1.0f;
        float c1 = 1.35f;
        float c3 = c1 + 1.0f;
        return 1.0f + c3 * t * t * t + c1 * t * t;
    }

    private static float easeInOutCubic(float x) {
        float t = Mth.clamp(x, 0.0f, 1.0f);
        return t < 0.5f ? 4.0f * t * t * t : 1.0f - (float) Math.pow(-2.0f * t + 2.0f, 3) * 0.5f;
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = Mth.clamp((x - edge0) / Math.max(1.0e-5f, edge1 - edge0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static boolean isInside(double px, double py, int x, int y, int w, int h) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    private static int withAlpha(int argb, float alpha) {
        int baseA = (argb >>> 24) & 0xFF;
        int scaledA = Mth.clamp(Math.round(baseA * Mth.clamp(alpha, 0.0f, 1.0f)), 0, 255);
        if (scaledA > 0 && scaledA < 5) {
            scaledA = 5;
        }
        return (scaledA << 24) | (argb & 0x00FFFFFF);
    }

    private static int blendColor(int a, int b, float t) {
        int ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        int r = Math.round(Mth.lerp(t, ar, br));
        int g = Math.round(Mth.lerp(t, ag, bg));
        int bl = Math.round(Mth.lerp(t, ab, bb));
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    // Native MC 26.3 interactive widget components

    private final class CategoryTabWidget extends AbstractWidget {
        private final int categoryIndex;

        private CategoryTabWidget(int categoryIndex) {
            super(0, 0, 28, TAB_H, Component.literal(categories.get(categoryIndex).title));
            this.categoryIndex = categoryIndex;
            this.setTooltip(Tooltip.create(Component.literal(categories.get(categoryIndex).title)));
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            float slide = getTabSlideProgress(categoryIndex);
            if (slide <= 0.01f) {
                return;
            }
            CategoryData cat = categories.get(categoryIndex);
            boolean isActive = (categoryIndex == activeCategory);
            boolean isHovered = this.isHovered();

            if (isHovered) {
                frameTooltip.interactive = true;
                frameTooltip.itemStack = ItemStack.EMPTY;
                String countLine = categoryIndex == 0
                        ? questNodes.size() + com.secretfire.text.Tx.s("secretfire.codex.t011")
                        : cat.entries.size() + com.secretfire.text.Tx.s("secretfire.codex.t012");
                frameTooltip.customLines = List.of(
                        Component.literal(cat.title).withStyle(s -> s.withColor(0xFFF3D48A)),
                        Component.literal(countLine).withStyle(s -> s.withColor(0xFFB5A890))
                );
                // Suppress redundant widget tooltip while custom cursor tooltip is active
                setTooltip(null);
            } else if (isFocused()) {
                setTooltip(Tooltip.create(Component.literal(cat.title)));
            } else {
                setTooltip(null);
            }

            float hoverAnim = tabHoverProgress[categoryIndex];
            int extPx = isActive
                    ? TAB_ACTIVE_EXT
                    : (Math.round(hoverAnim * (TAB_HOVER_EXT + 2)) - 2);
            int w = TAB_BASE_W + extPx;
            int ty = TAB_TOP_START + categoryIndex * TAB_PITCH;
            int txTarget = -w;
            // Smooth staggered slide-out from behind left cover rim (x = 0)
            int tx = Math.round(Mth.lerp(slide, 2.0f, (float) txTarget));

            // Unified leather/basalt & brass palette across every category tab
            int bodyCol = isActive
                    ? 0xFF5A3D19
                    : (isHovered ? 0xFF2E261E : 0xFF211C18);
            int outerEdge = 0xFF0D0A08;
            int topBevel = isActive ? 0xFFE8C472 : (isHovered ? 0xFF9C763B : 0xFF342C25);
            int botBevel = isActive ? 0xFF33200B : 0xFF14100D;

            // Clip strictly to the outer left edge of the book (x <= 0) so tabs never bleed onto the cover frame
            int spineRightPx = toScreenX(0.0f);
            g.enableScissor(0, topPos, spineRightPx, topPos + Math.round(BOOK_H * uiScale));
            g.pose().pushMatrix();
            g.pose().translate((float) leftPos, (float) topPos);
            g.pose().scale(uiScale, uiScale);

            int rightX = tx + w;
            // Outer 1px border on top, left, and bottom; right edge joins seamlessly at x = 0
            g.fill(tx, ty, rightX, ty + TAB_H, withAlpha(outerEdge, slide));
            g.fill(tx + 1, ty + 1, rightX, ty + TAB_H - 1, withAlpha(bodyCol, slide));
            // Top highlight bevel & bottom depth shadow
            g.fill(tx + 1, ty + 1, rightX, ty + 2, withAlpha(topBevel, slide));
            g.fill(tx + 1, ty + 1, tx + 2, ty + TAB_H - 1, withAlpha(isActive ? 0xFFD9B05B : 0xFF2A231C, slide));
            g.fill(tx + 1, ty + TAB_H - 2, rightX, ty + TAB_H - 1, withAlpha(botBevel, slide));

            if (!isActive) {
                // Subtle shadow where passive bookmarks tuck beneath the left cover edge
                g.fill(-2, ty + 1, 0, ty + TAB_H - 1, withAlpha(isHovered ? 0x44000000 : 0x70000000, slide));
            }

            if (slide > 0.35f) {
                int iconX = tx + Math.max(3, (w - 16) / 2);
                int iconY = ty + (TAB_H - 16) / 2;
                g.item(cat.icon, iconX, iconY);
            }

            g.pose().popMatrix();
            g.disableScissor();
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            selectCategory(categoryIndex);
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
            // Audio handled in selectCategory() via crisp BOOK_PAGE_TURN sound
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    private final class CodexGridSlotWidget extends AbstractWidget {
        private final int slotIndex;

        private CodexGridSlotWidget(int slotIndex) {
            super(0, 0, 28, 28, Component.empty());
            this.slotIndex = slotIndex;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            float alpha = getContentAlpha();
            if (!this.visible || alpha <= 0.04f) {
                return;
            }
            boolean searching = isSearchActive();
            int pageStart = (searching ? searchPage : gridPage) * ITEMS_PER_PAGE;
            int idx = pageStart + slotIndex;
            ItemStack iconStack;
            String title;
            String subtitle;
            String statusTag = null;
            boolean statusPositive = false;

            if (searching) {
                if (idx < 0 || idx >= searchResults.size()) {
                    return;
                }
                SearchMatch match = searchResults.get(idx);
                if (match.entry() != null) {
                    iconStack = match.entry().icon;
                    title = match.entry().title;
                    subtitle = categories.get(match.categoryIndex()).title;
                    statusTag = match.entry().statusTag;
                    statusPositive = match.entry().statusPositive;
                } else {
                    QuestTreeCatalog.QuestNode qn = match.questNode();
                    iconStack = qn.icon();
                    title = qn.title();
                    subtitle = qn.chapterTitle();
                    if (isNodeDone(qn)) {
                        statusTag = "done";
                        statusPositive = true;
                    }
                }
            } else {
                CategoryData cat = categories.get(activeCategory);
                if (idx < 0 || idx >= cat.entries.size()) {
                    return;
                }
                CodexEntry itemEntry = cat.entries.get(idx);
                iconStack = itemEntry.icon;
                title = itemEntry.title;
                subtitle = itemEntry.kindLabel;
                statusTag = itemEntry.statusTag;
                statusPositive = itemEntry.statusPositive;
            }

            int col = slotIndex % GRID_COLS;
            int row = slotIndex / GRID_COLS;
            int sx = GRID_LEFT + col * GRID_PITCH_X;
            int sy = GRID_TOP + row * GRID_PITCH_Y;

            // Diagonal ripple while the tome opens; hitboxes stay on the settled rectangle.
            float slotEntrance = computeSlotEntranceProgress(getElapsedOpenMs(), slotIndex);
            if (slotEntrance < 0.999f) {
                sy -= Math.round((1.0f - slotEntrance) * 3.0f);
                alpha *= slotEntrance;
                if (alpha <= 0.04f) {
                    return;
                }
            }

            boolean isSelected = slotIndex == (searching ? searchSelectedSlot : selectedSlot);
            boolean isHovered = this.isHovered();
            int spriteV = isSelected ? 60 : (isHovered ? 30 : 0);

            g.pose().pushMatrix();
            g.pose().translate((float) leftPos, (float) topPos);
            g.pose().scale(uiScale, uiScale);

            if (isHovered && !isSelected) {
                g.fill(sx - 1, sy - 1, sx + 29, sy + 29, withAlpha(0x45FFD26A, alpha));
            }
            g.blit(
                    RenderPipelines.GUI_TEXTURED,
                    SHEET_TEX,
                    sx,
                    sy,
                    (float) UI_SLOT28_U,
                    (float) spriteV,
                    28,
                    28,
                    SHEET_W,
                    SHEET_H,
                    withAlpha(0xFFFFFFFF, alpha)
            );

            int liftPx = isHovered ? Math.round(slotHoverLift[slotIndex] * 1.5f) : 0;
            if (alpha > 0.30f && !iconStack.isEmpty()) {
                g.item(iconStack, sx + 6, sy + 6 - liftPx);
            }
            if (statusTag != null) {
                int dotCol = statusPositive ? 0xFF28A866 : 0xFFCC7824;
                g.fill(sx + 21, sy + 21, sx + 25, sy + 25, withAlpha(0xFF1A120B, alpha));
                g.fill(sx + 22, sy + 22, sx + 24, sy + 24, withAlpha(dotCol, alpha));
            }

            g.pose().popMatrix();

            if (isHovered) {
                frameTooltip.interactive = true;
                frameTooltip.itemStack = ItemStack.EMPTY;
                frameTooltip.customLines = List.of(
                        Component.literal(title).withStyle(s -> s.withColor(0xFFF6D88C)),
                        Component.literal(subtitle).withStyle(s -> s.withColor(0xFFB5A890))
                );
            }
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            if (isSearchActive()) {
                if (slotIndex != searchSelectedSlot) {
                    searchSelectedSlot = slotIndex;
                    activeRecipeVariant = 0;
                    syncHudPinWidgetState();
                    triggerPageMotion(1);
                }
                playClickSound(1.14f);
                return;
            }
            if (slotIndex != selectedSlot) {
                selectedSlot = slotIndex;
                activeRecipeVariant = 0;
                triggerPageMotion(1);
            }
            playClickSound(1.14f);
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    private final class CodexPageNavWidget extends AbstractWidget {
        private final int delta;

        private CodexPageNavWidget(int delta, Component label) {
            super(0, 0, NAV_W, NAV_H, label);
            this.delta = delta;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            float alpha = getContentAlpha();
            if (!this.visible || alpha <= 0.04f) {
                return;
            }
            boolean enabled = this.active;
            boolean hover = enabled && this.isHovered();
            if (hover) {
                frameTooltip.interactive = true;
            }
            int x = delta < 0 ? LEFT_PAGE_X + 6 : LEFT_PAGE_X + LEFT_PAGE_W - NAV_W - 6;
            int y = getEffectiveNavY();
            String symbol = delta < 0 ? "<" : ">";

            int bg = !enabled ? 0x16000000 : (hover ? 0x45A87528 : 0x286C5538);
            int brd = !enabled ? 0x408A7860 : (hover ? 0xFFD9A344 : 0xFF7D6545);
            int fg = !enabled ? 0xFFA2927A : (hover ? INK_TITLE : INK_MUTED);

            g.pose().pushMatrix();
            g.pose().translate((float) leftPos, (float) topPos);
            g.pose().scale(uiScale, uiScale);

            g.fill(x, y, x + NAV_W, y + NAV_H, withAlpha(bg, alpha));
            g.outline(x, y, NAV_W, NAV_H, withAlpha(brd, alpha));
            int lw = font.width(symbol);
            g.text(font, Component.literal(symbol), x + (NAV_W - lw) / 2, y + 5, withAlpha(fg, alpha), false);

            g.pose().popMatrix();
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            if (this.active) {
                int curPage = isSearchActive() ? searchPage : gridPage;
                changeGridPage(curPage + delta, delta);
            }
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    private final class CodexCloseButtonWidget extends AbstractWidget {
        private CodexCloseButtonWidget() {
            super(0, 0, CLOSE_BTN_SIZE, CLOSE_BTN_SIZE, Component.literal(com.secretfire.text.Tx.s("secretfire.codex.w18")));
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            float alpha = Mth.clamp((getElapsedOpenMs() - STAGE2_END_MS) / 200.0f, 0.0f, 1.0f);
            if (alpha <= 0.04f) {
                return;
            }
            boolean hover = this.isHovered();
            if (hover) {
                frameTooltip.interactive = true;
                frameTooltip.itemStack = ItemStack.EMPTY;
                frameTooltip.customLines = List.of(Component.literal(com.secretfire.text.Tx.s("secretfire.codex.t013")));
            }

            g.pose().pushMatrix();
            g.pose().translate((float) leftPos, (float) topPos);
            g.pose().scale(uiScale, uiScale);

            g.blit(
                    RenderPipelines.GUI_TEXTURED,
                    SHEET_TEX,
                    CLOSE_BTN_X,
                    CLOSE_BTN_Y,
                    (float) UI_CLOSE_U,
                    hover ? 18.0f : 0.0f,
                    CLOSE_BTN_SIZE,
                    CLOSE_BTN_SIZE,
                    SHEET_W,
                    SHEET_H,
                    withAlpha(0xFFFFFFFF, alpha)
            );

            g.pose().popMatrix();
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            playClickSound(0.95f);
            EmberCodexScreen.this.onClose();
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    private final class CodexConfigButtonWidget extends AbstractWidget {
        private CodexConfigButtonWidget() {
            super(0, 0, CLOSE_BTN_SIZE, CLOSE_BTN_SIZE, Component.translatable("screen.secretfire.config.title"));
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            float alpha = Mth.clamp((getElapsedOpenMs() - STAGE2_END_MS) / 200.0f, 0.0f, 1.0f);
            if (alpha <= 0.04f) {
                return;
            }
            boolean hover = this.isHovered();
            if (hover) {
                frameTooltip.interactive = true;
                frameTooltip.itemStack = ItemStack.EMPTY;
                frameTooltip.customLines = List.of(Component.translatable("screen.secretfire.config.title"));
            }

            int x = CLOSE_BTN_X - 20;
            int y = CLOSE_BTN_Y;
            g.pose().pushMatrix();
            g.pose().translate((float) leftPos, (float) topPos);
            g.pose().scale(uiScale, uiScale);

            int bg = hover ? 0xFF3A2914 : 0xFF1E1710;
            int brd = hover ? 0xFFD9A344 : 0xFF7D6545;
            int gear = hover ? 0xFFFFE594 : 0xFFD4BE98;
            g.fill(x, y, x + CLOSE_BTN_SIZE, y + CLOSE_BTN_SIZE, withAlpha(bg, alpha));
            g.outline(x, y, CLOSE_BTN_SIZE, CLOSE_BTN_SIZE, withAlpha(brd, alpha));
            int cx = x + 8;
            int cy = y + 8;
            g.fill(cx - 3, cy - 3, cx + 4, cy + 4, withAlpha(gear, alpha));
            g.fill(cx - 1, cy - 5, cx + 2, cy + 6, withAlpha(gear, alpha));
            g.fill(cx - 5, cy - 1, cx + 6, cy + 2, withAlpha(gear, alpha));
            g.fill(cx - 1, cy - 1, cx + 2, cy + 2, withAlpha(bg, alpha));

            g.pose().popMatrix();
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            playClickSound(1.12f);
            if (EmberCodexScreen.this.minecraft != null) {
                EmberCodexScreen.this.minecraft.setScreenAndShow(new SecretFireConfigScreen(EmberCodexScreen.this));
            }
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    private final class CodexHudPinWidget extends AbstractWidget {
        private CodexHudPinWidget() {
            super(0, 0, RIGHT_PAGE_W, PIN_BTN_H, Component.literal(com.secretfire.text.Tx.s("secretfire.codex.t014")));
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            float alpha = getContentAlpha();
            if (!this.visible || alpha <= 0.04f) {
                return;
            }
            QuestTreeCatalog.QuestNode node = getActiveDisplayedQuestNode();
            if (node == null || isNodeDone(node)) {
                return;
            }
            boolean isPinned = QuestTrackerState.isNodePinned(node.id());
            boolean hoverPin = this.active && this.isHovered();

            float flipP = getPageFlipProgress();
            float flipEase = easeOutCubic(flipP);
            int slideX = Math.round((1.0f - flipEase) * pageTurnDir * 3.0f);
            float elapsedMs = getElapsedOpenMs();
            int slideY = elapsedMs < getOpenDurationMs() ? Math.round((1.0f - alpha) * 3.0f) : 0;

            int rx = RIGHT_PAGE_X + slideX;
            int rw = RIGHT_PAGE_W;
            int pinY = PIN_BTN_Y + slideY;
            int pinH = PIN_BTN_H;

            int fillCol = isPinned
                    ? (hoverPin ? 0xFF473014 : 0xFF362410)
                    : (hoverPin ? 0x427E5625 : 0x245C4529);
            int outlineCol = isPinned
                    ? (hoverPin ? 0xFFF2C462 : 0xFFC9933E)
                    : (hoverPin ? 0xFF9C6E2E : 0x7A7C6446);
            int textCol = isPinned ? 0xFFFCE4A6 : (hoverPin ? INK_TITLE : INK_BODY);

            g.pose().pushMatrix();
            g.pose().translate((float) leftPos, (float) topPos);
            g.pose().scale(uiScale, uiScale);

            g.fill(rx, pinY, rx + rw, pinY + pinH, withAlpha(fillCol, alpha));
            g.outline(rx, pinY, rw, pinH, withAlpha(outlineCol, alpha));
            g.fill(rx + 1, pinY + 1, rx + rw - 1, pinY + 2, withAlpha(isPinned ? 0x48FFE8A8 : 0x22FFF4D6, alpha));
            g.fill(rx + 1, pinY + pinH - 2, rx + rw - 1, pinY + pinH - 1, withAlpha(0x28000000, alpha));

            String btnLabel = isPinned ? com.secretfire.text.Tx.s("secretfire.codex.t015") : com.secretfire.text.Tx.s("secretfire.codex.t014");
            int lw = font.width(btnLabel);
            g.text(font, Component.literal(btnLabel), rx + Math.max(4, (rw - lw) / 2), pinY + 5, withAlpha(textCol, alpha), isPinned);

            g.pose().popMatrix();

            if (hoverPin) {
                frameTooltip.interactive = true;
                frameTooltip.itemStack = ItemStack.EMPTY;
                frameTooltip.customLines = List.of(
                        Component.literal(isPinned ? com.secretfire.text.Tx.s("secretfire.codex.t016") : com.secretfire.text.Tx.s("secretfire.codex.t017"))
                                .withStyle(s -> s.withColor(0xFFF6D88C))
                );
            }
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            QuestTreeCatalog.QuestNode node = getActiveDisplayedQuestNode();
            if (node == null || isNodeDone(node)) {
                return;
            }
            boolean nowPinned = QuestTrackerState.togglePinNode(node.id());
            playClickSound(nowPinned ? 1.24f : 0.90f);
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    private final class CodexBackButtonWidget extends AbstractWidget {
        private CodexBackButtonWidget() {
            super(0, 0, BACK_BTN_W, BACK_BTN_H, Component.translatable("codex.secretfire.back"));
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            float alpha = getContentAlpha();
            if (!this.visible || alpha <= 0.04f) {
                return;
            }
            boolean hover = this.active && this.isHovered();
            if (hover) {
                frameTooltip.interactive = true;
                frameTooltip.itemStack = ItemStack.EMPTY;
                frameTooltip.customLines = List.of(
                        Component.translatable("codex.secretfire.back").withStyle(s -> s.withColor(0xFFF3D48A)),
                        Component.translatable("codex.secretfire.back_key").withStyle(s -> s.withColor(0xFFB5A890))
                );
            }

            int bg = hover ? 0x45A87528 : 0x286C5538;
            int brd = hover ? 0xFFD9A344 : 0xFF7D6545;
            int fg = hover ? INK_TITLE : INK_MUTED;

            g.pose().pushMatrix();
            g.pose().translate((float) leftPos, (float) topPos);
            g.pose().scale(uiScale, uiScale);

            g.fill(BACK_BTN_X, BACK_BTN_Y, BACK_BTN_X + BACK_BTN_W, BACK_BTN_Y + BACK_BTN_H, withAlpha(bg, alpha));
            g.outline(BACK_BTN_X, BACK_BTN_Y, BACK_BTN_W, BACK_BTN_H, withAlpha(brd, alpha));
            // Authored chevron arrow: shaft plus a two-step head, drawn on the pixel grid instead of a font glyph.
            int cy = BACK_BTN_Y + BACK_BTN_H / 2;
            g.fill(BACK_BTN_X + 4, cy, BACK_BTN_X + 12, cy + 1, withAlpha(fg, alpha));
            g.fill(BACK_BTN_X + 4, cy - 1, BACK_BTN_X + 5, cy + 2, withAlpha(fg, alpha));
            g.fill(BACK_BTN_X + 5, cy - 2, BACK_BTN_X + 6, cy + 3, withAlpha(fg, alpha));
            g.fill(BACK_BTN_X + 6, cy - 3, BACK_BTN_X + 7, cy + 4, withAlpha(fg, alpha));
            g.fill(BACK_BTN_X + 3, cy, BACK_BTN_X + 4, cy + 1, withAlpha(fg, alpha));

            g.pose().popMatrix();
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            if (navigateBack()) {
                saveSessionState();
            }
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            this.defaultButtonNarrationText(output);
        }
    }

    private static final class HoverTarget {
        boolean interactive = false;
        ItemStack itemStack = ItemStack.EMPTY;
        List<Component> customLines = null;

        void reset() {
            this.interactive = false;
            this.itemStack = ItemStack.EMPTY;
            this.customLines = null;
        }
    }

    // Category and survival guide definitions (8 categories)

    private List<CategoryData> buildCategories() {
        ItemStack chargedLantern = new ItemStack(SecretFireItems.EMBER_LANTERN);
        EmberLanternItem.setCharge(chargedLantern, EmberLanternItem.MAX_CHARGE);
        // Spoiler policy: gameplay data is always open; tablets and chapters gate on discovery unless the
        // reader flipped the settings switch to read the whole story up front.
        boolean unlockAllLore = com.secretfire.config.SecretFireConfig.get().codexUnlockAllLore;
        boolean watchmanTruth = unlockAllLore || discoveredTablets.size() >= 3;

        List<CategoryData> list = new ArrayList<>();

        // 0. Görev Ağacı (İnteraktif 4 Bölümlü Hikâye Haritası)
        list.add(new CategoryData("progression", com.secretfire.text.Tx.s("secretfire.codex.t018"), 0xFFE5A032, new ItemStack(SecretFireItems.EMBER_COMPASS), List.of(
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t019"),
                        com.secretfire.text.Tx.s("secretfire.codex.t020"),
                        new ItemStack(SecretFireItems.ENGINEER_JOURNAL),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t021"),
                        List.of(),
                        "",
                        List.of(),
                        null, false
                )
        )));

        // 1. Boyuta Geçiş
        list.add(new CategoryData("transition", com.secretfire.text.Tx.s("secretfire.codex.t022"), 0xFFC67A28, new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM), List.of(
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t023"),
                        com.secretfire.text.Tx.s("secretfire.codex.t024"),
                        new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM),
                        SecretFireBlocks.ANCIENT_ALTAR_ITEM,
                        com.secretfire.text.Tx.s("secretfire.codex.t025"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t026"), com.secretfire.text.Tx.s("secretfire.codex.t027"), 0xFF56D4EC),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w04"), com.secretfire.text.Tx.s("secretfire.codex.t028"), 0xFFE8A438)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t029"),
                        List.of(
                                new ItemStack(SecretFireItems.THERMONITE_CRYSTAL),
                                new ItemStack(SecretFireItems.STAR_IRON_INGOT),
                                new ItemStack(Items.DIAMOND)
                        ),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t030"),
                        com.secretfire.text.Tx.s("secretfire.codex.t031"),
                        chargedLantern,
                        SecretFireItems.EMBER_LANTERN,
                        com.secretfire.text.Tx.s("secretfire.codex.t032"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t033"), com.secretfire.text.Tx.s("secretfire.codex.t034"), 0xFFE89E32),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w28"), com.secretfire.text.Tx.s("secretfire.codex.t035"), 0xFFFFE082)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t036"),
                        List.of(),
                        hasGrace ? com.secretfire.text.Tx.s("secretfire.codex.t037") : null, hasGrace
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t038"),
                        com.secretfire.text.Tx.s("secretfire.codex.t039"),
                        new ItemStack(SecretFireItems.EMBER_CODEX),
                        SecretFireItems.EMBER_CODEX,
                        com.secretfire.text.Tx.s("secretfire.codex.t040"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w31"), com.secretfire.text.Tx.s("secretfire.codex.t041"), 0xFFE8A438),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w23"), com.secretfire.text.Tx.s("secretfire.codex.t042"), 0xFF56D4EC)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t043"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t044"),
                        com.secretfire.text.Tx.s("secretfire.codex.t045"),
                        new ItemStack(SecretFireItems.ENGINEER_JOURNAL),
                        SecretFireItems.ENGINEER_JOURNAL,
                        com.secretfire.text.Tx.s("secretfire.codex.t046"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w20"), com.secretfire.text.Tx.s("secretfire.codex.t047"), 0xFFE8A438),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t048"), com.secretfire.text.Tx.s("secretfire.codex.t049"), 0xFF56D4EC)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t050"),
                        List.of(new ItemStack(SecretFireItems.ENGINEER_JOURNAL), new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM), new ItemStack(SecretFireItems.COMMANDER_INSIGNIA)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t051"),
                        com.secretfire.text.Tx.s("secretfire.codex.t052"),
                        new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t053"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t054"), rekindledCount + com.secretfire.text.Tx.s("secretfire.codex.t055"), 0xFFE89E32),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t056"), String.valueOf(bondScore), 0xFF7BE3EE)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t057"),
                        List.of(new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM), chargedLantern, new ItemStack(SecretFireBlocks.GEOTHERMAL_VEIN_STONE_ITEM)),
                        rekindledCount >= 3 ? com.secretfire.text.Tx.s("secretfire.codex.t058") : com.secretfire.text.Tx.s("secretfire.codex.t059") + rekindledCount + "/3", rekindledCount >= 3
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t060"),
                        com.secretfire.text.Tx.s("secretfire.codex.t061"),
                        new ItemStack(Items.BASALT),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t062"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t063"), mainHearthRekindled ? com.secretfire.text.Tx.s("secretfire.codex.t064") : com.secretfire.text.Tx.s("secretfire.codex.t065"), mainHearthRekindled ? 0xFFFF9E38 : 0xFF7BE3EE),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t066"), com.secretfire.text.Tx.s("secretfire.codex.t067"), 0xFFE89E32)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t068"),
                        List.of(new ItemStack(Items.BASALT), new ItemStack(SecretFireBlocks.GEOTHERMAL_VEIN_STONE_ITEM), new ItemStack(SecretFireBlocks.FROST_CRUST_ITEM)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t069"),
                        com.secretfire.text.Tx.s("secretfire.codex.t070"),
                        new ItemStack(SecretFireBlocks.FROZEN_METHANE_ITEM),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t071"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t072"), com.secretfire.text.Tx.s("secretfire.codex.t073"), 0xFF56D4EC),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t074"), com.secretfire.text.Tx.s("secretfire.codex.t075"), 0xFFE8A438)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t076"),
                        List.of(new ItemStack(SecretFireBlocks.FROZEN_METHANE_ITEM), new ItemStack(Items.LODESTONE), new ItemStack(Items.IRON_DOOR), new ItemStack(SecretFireBlocks.PLATED_IRIDIUM_PANEL_ITEM)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t077"),
                        com.secretfire.text.Tx.s("secretfire.codex.t078"),
                        new ItemStack(Items.PACKED_ICE),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t079"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t080"), com.secretfire.text.Tx.s("secretfire.codex.t081"), 0xFF5CE2F6),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t082"), com.secretfire.text.Tx.s("secretfire.codex.t083"), 0xFFE86A48),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t084"), com.secretfire.text.Tx.s("secretfire.codex.t085"), 0xFF9CEFFF),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t086"), com.secretfire.text.Tx.s("secretfire.codex.t087"), 0xFFFF9E38)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t088"),
                        List.of(new ItemStack(Items.PACKED_ICE), new ItemStack(SecretFireItems.THERMAL_STABILIZER), new ItemStack(SecretFireItems.KINETIC_BOOTS), new ItemStack(SecretFireItems.CHEMICAL_HEAT_PACK)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t089"),
                        com.secretfire.text.Tx.s("secretfire.codex.t090"),
                        new ItemStack(SecretFireBlocks.BRITTLE_METHANE_ICE_ITEM),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t091"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t092"), com.secretfire.text.Tx.s("secretfire.codex.t093"), 0xFF9CA6B8),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t094"), com.secretfire.text.Tx.s("secretfire.codex.t095"), 0xFF5CE2F6),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t096"), com.secretfire.text.Tx.s("secretfire.codex.t097"), 0xFFE8C86A),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w16"), com.secretfire.text.Tx.s("secretfire.codex.t098"), 0xFFFF9E38)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t099"),
                        List.of(new ItemStack(SecretFireBlocks.BRITTLE_METHANE_ICE_ITEM), new ItemStack(SecretFireBlocks.FROZEN_METHANE_ITEM), new ItemStack(SecretFireBlocks.FROST_CRUST_ITEM)),
                        com.secretfire.text.Tx.s("secretfire.codex.t001"), true
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t100"),
                        com.secretfire.text.Tx.s("secretfire.codex.t101"),
                        new ItemStack(SecretFireBlocks.CARBON_CHONDRITE_ITEM),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t102"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t103"), com.secretfire.text.Tx.s("secretfire.codex.t104"), 0xFFFF9E38),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t105"), com.secretfire.text.Tx.s("secretfire.codex.t106"), 0xFF42E8B0)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t107"),
                        List.of(new ItemStack(SecretFireBlocks.CARBON_CHONDRITE_ITEM), new ItemStack(Items.AMETHYST_SHARD), new ItemStack(SecretFireItems.RIFT_SCANNER)),
                        null, false
                )
        )));

        // 2. Madenler
        list.add(new CategoryData("mines", com.secretfire.text.Tx.s("secretfire.codex.t108"), 0xFF3A8AB4, new ItemStack(SecretFireItems.IRIDIUM_FRAGMENT), List.of(
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t109"),
                        com.secretfire.text.Tx.s("secretfire.codex.t110"),
                        new ItemStack(SecretFireBlocks.CRYO_ICICLE_ITEM),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t111"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t112"), com.secretfire.text.Tx.s("secretfire.codex.t113"), 0xFF7BE3EE),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t114"), com.secretfire.text.Tx.s("secretfire.codex.t115"), 0xFFFF8C38)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t116"),
                        List.of(new ItemStack(SecretFireBlocks.CRYO_ICICLE_ITEM), new ItemStack(SecretFireBlocks.FROST_CRUST_ITEM), new ItemStack(SecretFireBlocks.GEOTHERMAL_VEIN_STONE_ITEM), new ItemStack(SecretFireItems.RIFT_SCANNER)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t117"),
                        com.secretfire.text.Tx.s("secretfire.codex.t118"),
                        new ItemStack(SecretFireItems.PYRITE_INGOT),
                        SecretFireItems.PYRITE_INGOT,
                        com.secretfire.text.Tx.s("secretfire.codex.t119"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w07"), com.secretfire.text.Tx.s("secretfire.codex.t120"), 0xFFD9B24C),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t121"), com.secretfire.text.Tx.s("secretfire.codex.t122"), 0xFF56D4EC)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t123"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t124"),
                        com.secretfire.text.Tx.s("secretfire.codex.t125"),
                        new ItemStack(SecretFireItems.STAR_IRON_INGOT),
                        SecretFireItems.STAR_IRON_INGOT,
                        com.secretfire.text.Tx.s("secretfire.codex.t126"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t127"), starIronForged + com.secretfire.text.Tx.s("secretfire.codex.t128"), 0xFFE8C87A),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w19"), com.secretfire.text.Tx.s("secretfire.codex.t129"), 0xFF9CA6B8)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t130"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t131"),
                        com.secretfire.text.Tx.s("secretfire.codex.t132"),
                        new ItemStack(SecretFireItems.THERMONITE_CRYSTAL),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t133"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w19"), com.secretfire.text.Tx.s("secretfire.codex.t134"), 0xFFFF8C38),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w21"), com.secretfire.text.Tx.s("secretfire.codex.t135"), 0xFF9CA6B8)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t136"),
                        List.of(new ItemStack(SecretFireBlocks.THERMONITE_ORE_ITEM), new ItemStack(SecretFireItems.THERMONITE_CRYSTAL), new ItemStack(SecretFireItems.THERMAL_STABILIZER)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t137"),
                        com.secretfire.text.Tx.s("secretfire.codex.t138"),
                        new ItemStack(SecretFireItems.IRIDIUM_FRAGMENT),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t139"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w20"), com.secretfire.text.Tx.s("secretfire.codex.t140"), 0xFFE8D08C),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t141"), com.secretfire.text.Tx.s("secretfire.codex.t142"), 0xFF56D4EC)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t143"),
                        List.of(new ItemStack(SecretFireBlocks.HEAVY_CORE_ORE_ITEM), new ItemStack(SecretFireItems.IRIDIUM_FRAGMENT), new ItemStack(SecretFireBlocks.PLATED_IRIDIUM_PANEL_ITEM)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t144"),
                        com.secretfire.text.Tx.s("secretfire.codex.t145"),
                        new ItemStack(SecretFireItems.SULFUR_CHUNK),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t146"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w14"), com.secretfire.text.Tx.s("secretfire.codex.t147"), 0xFFE8C86A),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t141"), com.secretfire.text.Tx.s("secretfire.codex.t148"), 0xFFFF9E38)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t149"),
                        List.of(new ItemStack(SecretFireBlocks.SULFUR_DEPOSIT_ITEM), new ItemStack(SecretFireItems.SULFUR_CHUNK), new ItemStack(SecretFireItems.CHEMICAL_HEAT_PACK)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t150"),
                        com.secretfire.text.Tx.s("secretfire.codex.t151"),
                        new ItemStack(SecretFireItems.PRESSURE_CRYSTAL),
                        SecretFireItems.PRESSURE_CRYSTAL,
                        com.secretfire.text.Tx.s("secretfire.codex.t152"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w20"), com.secretfire.text.Tx.s("secretfire.codex.t153"), 0xFFE8C86A),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t141"), com.secretfire.text.Tx.s("secretfire.codex.t154"), 0xFF56D4EC)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t155"),
                        List.of(new ItemStack(SecretFireItems.PRESSURE_CRYSTAL), new ItemStack(SecretFireItems.SULFUR_CHUNK), new ItemStack(SecretFireItems.TECTONIC_MAUL)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t156"),
                        com.secretfire.text.Tx.s("secretfire.codex.t157"),
                        new ItemStack(SecretFireItems.METHANE_SHARD),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t158"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w25"), com.secretfire.text.Tx.s("secretfire.codex.t159"), 0xFF5CE2F6),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t160"), com.secretfire.text.Tx.s("secretfire.codex.t161"), 0xFF9CEFFF)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t162"),
                        List.of(new ItemStack(SecretFireBlocks.FROZEN_METHANE_ITEM), new ItemStack(SecretFireItems.METHANE_SHARD), new ItemStack(SecretFireBlocks.COSMIC_ICE_ITEM), new ItemStack(SecretFireItems.COSMIC_ICE_SHARD)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t163"),
                        com.secretfire.text.Tx.s("secretfire.codex.t164"),
                        new ItemStack(SecretFireItems.METEORIC_CARBON),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t165"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t166"), com.secretfire.text.Tx.s("secretfire.codex.t167"), 0xFF8C94A4),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t168"), com.secretfire.text.Tx.s("secretfire.codex.t169"), 0xFFE8A438)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t170"),
                        List.of(new ItemStack(SecretFireBlocks.CARBON_CHONDRITE_ITEM), new ItemStack(SecretFireItems.METEORIC_CARBON), new ItemStack(SecretFireBlocks.BASALT_ALLOY_BRICKS_ITEM)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t171"),
                        com.secretfire.text.Tx.s("secretfire.codex.t172"),
                        new ItemStack(SecretFireBlocks.PLATED_IRIDIUM_PANEL_ITEM),
                        SecretFireBlocks.PLATED_IRIDIUM_PANEL_ITEM,
                        com.secretfire.text.Tx.s("secretfire.codex.t173"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t141"), com.secretfire.text.Tx.s("secretfire.codex.t174"), 0xFFE8A438),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t175"), com.secretfire.text.Tx.s("secretfire.codex.t176"), 0xFF7BE3EE)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t177"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t178"),
                        com.secretfire.text.Tx.s("secretfire.codex.t179"),
                        new ItemStack(SecretFireBlocks.BASALT_ALLOY_BRICKS_ITEM),
                        SecretFireBlocks.BASALT_ALLOY_BRICKS_ITEM,
                        com.secretfire.text.Tx.s("secretfire.codex.t180"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t181"), com.secretfire.text.Tx.s("secretfire.codex.t182"), 0xFF9CA6B8),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t175"), com.secretfire.text.Tx.s("secretfire.codex.t183"), 0xFF7BE3EE)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t184"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t185"),
                        com.secretfire.text.Tx.s("secretfire.codex.t186"),
                        new ItemStack(SecretFireBlocks.CHISELED_CRYO_MONOLITH_ITEM),
                        SecretFireBlocks.CHISELED_CRYO_MONOLITH_ITEM,
                        com.secretfire.text.Tx.s("secretfire.codex.t187"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t188"), "4 / 15", 0xFF7BE3EE),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t175"), com.secretfire.text.Tx.s("secretfire.codex.t189"), 0xFFE8A438)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t190"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t191"),
                        com.secretfire.text.Tx.s("secretfire.codex.t192"),
                        new ItemStack(SecretFireBlocks.CRYO_CRYSTAL_LAMP_ITEM),
                        SecretFireBlocks.CRYO_CRYSTAL_LAMP_ITEM,
                        com.secretfire.text.Tx.s("secretfire.codex.t193"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t188"), "14 / 15", 0xFF9CEFFF),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t175"), com.secretfire.text.Tx.s("secretfire.codex.t194"), 0xFFE8A438)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t195"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t196"),
                        com.secretfire.text.Tx.s("secretfire.codex.t197"),
                        new ItemStack(SecretFireBlocks.THERMONITE_BEACON_LAMP_ITEM),
                        SecretFireBlocks.THERMONITE_BEACON_LAMP_ITEM,
                        com.secretfire.text.Tx.s("secretfire.codex.t198"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t188"), "15 / 15", 0xFFFF9E38),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t175"), com.secretfire.text.Tx.s("secretfire.codex.t194"), 0xFFE8C87A)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t199"),
                        List.of(),
                        null, false
                )
        )));

        // 3. Ekipmanlar
        list.add(new CategoryData("gear", com.secretfire.text.Tx.s("secretfire.codex.t200"), 0xFFB6463A, new ItemStack(SecretFireItems.THERMIC_CUTTER), List.of(
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t201"),
                        com.secretfire.text.Tx.s("secretfire.codex.t202"),
                        new ItemStack(SecretFireItems.THERMIC_CUTTER),
                        SecretFireItems.THERMIC_CUTTER,
                        com.secretfire.text.Tx.s("secretfire.codex.t203"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w13"), com.secretfire.text.Tx.s("secretfire.codex.t204"), 0xFFE86A48),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t205"), com.secretfire.text.Tx.s("secretfire.codex.t206"), 0xFFFFD06B)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t207"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t208"),
                        com.secretfire.text.Tx.s("secretfire.codex.t209"),
                        new ItemStack(SecretFireItems.TECTONIC_MAUL),
                        SecretFireItems.TECTONIC_MAUL,
                        com.secretfire.text.Tx.s("secretfire.codex.t210"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w13"), com.secretfire.text.Tx.s("secretfire.codex.t211"), 0xFFD99038),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t212"), com.secretfire.text.Tx.s("secretfire.codex.t213"), 0xFFE86A48)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t214"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t215"),
                        com.secretfire.text.Tx.s("secretfire.codex.t216"),
                        new ItemStack(SecretFireItems.STAR_IRON_SWORD),
                        SecretFireItems.STAR_IRON_SWORD,
                        com.secretfire.text.Tx.s("secretfire.codex.t217"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w13"), com.secretfire.text.Tx.s("secretfire.codex.t218"), 0xFFE8C87A),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t181"), com.secretfire.text.Tx.s("secretfire.codex.t219"), 0xFFFF9E38)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t220"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t221"),
                        com.secretfire.text.Tx.s("secretfire.codex.t222"),
                        new ItemStack(SecretFireItems.CINDER_GREATSWORD),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t223"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w13"), com.secretfire.text.Tx.s("secretfire.codex.t224"), 0xFFFF8C38),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t181"), com.secretfire.text.Tx.s("secretfire.codex.t225"), 0xFFE8C86A)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t226"),
                        List.of(new ItemStack(SecretFireItems.CINDER_GREATSWORD), new ItemStack(SecretFireItems.COMMANDER_INSIGNIA), new ItemStack(SecretFireItems.ABYSSAL_CORE)),
                        tyrantDefeated ? com.secretfire.text.Tx.s("secretfire.codex.t227") : null, tyrantDefeated
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t228"),
                        com.secretfire.text.Tx.s("secretfire.codex.t229"),
                        new ItemStack(SecretFireItems.RIFT_SCANNER),
                        SecretFireItems.RIFT_SCANNER,
                        com.secretfire.text.Tx.s("secretfire.codex.t230"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t072"), com.secretfire.text.Tx.s("secretfire.codex.t231"), 0xFF56D4EC),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t074"), com.secretfire.text.Tx.s("secretfire.codex.t232"), 0xFF88D8EB)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t233"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t234"),
                        com.secretfire.text.Tx.s("secretfire.codex.t235"),
                        new ItemStack(SecretFireItems.EMBER_COMPASS),
                        SecretFireItems.EMBER_COMPASS,
                        com.secretfire.text.Tx.s("secretfire.codex.t236"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t237"), com.secretfire.text.Tx.s("secretfire.codex.t238"), 0xFFE8C86A),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t239"), com.secretfire.text.Tx.s("secretfire.codex.t240"), 0xFF9EC486)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t241"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t242"),
                        com.secretfire.text.Tx.s("secretfire.codex.t243"),
                        new ItemStack(SecretFireItems.THERMAL_STABILIZER),
                        SecretFireItems.THERMAL_STABILIZER,
                        com.secretfire.text.Tx.s("secretfire.codex.t244"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w17"), com.secretfire.text.Tx.s("secretfire.codex.t245"), 0xFFE89E32),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w08"), com.secretfire.text.Tx.s("secretfire.codex.t246"), 0xFF5CE2F6)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t247"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t248"),
                        com.secretfire.text.Tx.s("secretfire.codex.t249"),
                        new ItemStack(SecretFireItems.SINGULARITY_CATALYST),
                        SecretFireItems.SINGULARITY_CATALYST,
                        com.secretfire.text.Tx.s("secretfire.codex.t250"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w27"), com.secretfire.text.Tx.s("secretfire.codex.t251"), 0xFFFFD06B),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w01"), com.secretfire.text.Tx.s("secretfire.codex.t252"), 0xFFE86A48)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t253"),
                        List.of(),
                        tyrantDefeated ? com.secretfire.text.Tx.s("secretfire.codex.t254") : null, tyrantDefeated
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t255"),
                        com.secretfire.text.Tx.s("secretfire.codex.t256"),
                        new ItemStack(SecretFireItems.CHEMICAL_HEAT_PACK),
                        SecretFireItems.CHEMICAL_HEAT_PACK,
                        com.secretfire.text.Tx.s("secretfire.codex.t257"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t258"), com.secretfire.text.Tx.s("secretfire.codex.t259"), 0xFFFF9E38),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t141"), com.secretfire.text.Tx.s("secretfire.codex.t260"), 0xFF7BE3EE)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t261"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t262"),
                        com.secretfire.text.Tx.s("secretfire.codex.t263"),
                        new ItemStack(SecretFireBlocks.FIELD_HEATER_ITEM),
                        SecretFireBlocks.FIELD_HEATER_ITEM,
                        com.secretfire.text.Tx.s("secretfire.codex.t264"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w02"), com.secretfire.text.Tx.s("secretfire.codex.t265"), 0xFFE89E32),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t266"), com.secretfire.text.Tx.s("secretfire.codex.t267"), 0xFF5CE2F6)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t268"),
                        List.of(),
                        null, false
                )
        )));

        // 4. Zırhlar
        list.add(new CategoryData("armors", com.secretfire.text.Tx.s("secretfire.codex.t269"), 0xFFD98432, new ItemStack(SecretFireItems.KINETIC_BOOTS), List.of(
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t270"),
                        com.secretfire.text.Tx.s("secretfire.codex.t271"),
                        new ItemStack(SecretFireItems.THERMAL_HELMET),
                        SecretFireItems.THERMAL_HELMET,
                        com.secretfire.text.Tx.s("secretfire.codex.t272"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t273"), com.secretfire.text.Tx.s("secretfire.codex.t274"), 0xFFE89E32),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t275"), com.secretfire.text.Tx.s("secretfire.codex.t276"), 0xFF7BE3EE)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t277"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t278"),
                        com.secretfire.text.Tx.s("secretfire.codex.t271"),
                        new ItemStack(SecretFireItems.THERMAL_CHESTPLATE),
                        SecretFireItems.THERMAL_CHESTPLATE,
                        com.secretfire.text.Tx.s("secretfire.codex.t279"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t273"), com.secretfire.text.Tx.s("secretfire.codex.t280"), 0xFFE89E32),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t281"), com.secretfire.text.Tx.s("secretfire.codex.t282"), 0xFFA26EF0)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t283"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t284"),
                        com.secretfire.text.Tx.s("secretfire.codex.t271"),
                        new ItemStack(SecretFireItems.THERMAL_LEGGINGS),
                        SecretFireItems.THERMAL_LEGGINGS,
                        com.secretfire.text.Tx.s("secretfire.codex.t285"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t273"), com.secretfire.text.Tx.s("secretfire.codex.t286"), 0xFFE89E32),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w12"), com.secretfire.text.Tx.s("secretfire.codex.t287"), 0xFF56D4EC)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t288"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t289"),
                        com.secretfire.text.Tx.s("secretfire.codex.t271"),
                        new ItemStack(SecretFireItems.THERMAL_BOOTS),
                        SecretFireItems.THERMAL_BOOTS,
                        com.secretfire.text.Tx.s("secretfire.codex.t290"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t273"), com.secretfire.text.Tx.s("secretfire.codex.t274"), 0xFFE89E32),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t281"), com.secretfire.text.Tx.s("secretfire.codex.t291"), 0xFF56D4EC)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t292"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t291"),
                        com.secretfire.text.Tx.s("secretfire.codex.t293"),
                        new ItemStack(SecretFireItems.KINETIC_BOOTS),
                        SecretFireItems.KINETIC_BOOTS,
                        com.secretfire.text.Tx.s("secretfire.codex.t294"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t295"), com.secretfire.text.Tx.s("secretfire.codex.t296"), 0xFF56D4EC),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w28"), com.secretfire.text.Tx.s("secretfire.codex.t274"), 0xFFE89E32)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t297"),
                        List.of(),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t282"),
                        com.secretfire.text.Tx.s("secretfire.codex.t298"),
                        new ItemStack(SecretFireItems.SINGULARITY_AEGIS_CHESTPLATE),
                        SecretFireItems.SINGULARITY_AEGIS_CHESTPLATE,
                        com.secretfire.text.Tx.s("secretfire.codex.t299"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t273"), com.secretfire.text.Tx.s("secretfire.codex.t300"), 0xFFE8C86A),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t301"), com.secretfire.text.Tx.s("secretfire.codex.t302"), 0xFFA26EF0)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t303"),
                        List.of(),
                        tyrantDefeated ? com.secretfire.text.Tx.s("secretfire.codex.t254") : null, tyrantDefeated
                )
        )));

        // 5. Yaratıklar
        list.add(new CategoryData("creatures", com.secretfire.text.Tx.s("secretfire.codex.t304"), 0xFF7A56B0, new ItemStack(SecretFireItems.SEISMIC_HUNTER_SPAWN_EGG), List.of(
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t305"),
                        com.secretfire.text.Tx.s("secretfire.codex.t306"),
                        new ItemStack(SecretFireItems.IRON_SULFIDE_CRUSTACEAN_SPAWN_EGG),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t307"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w11"), com.secretfire.text.Tx.s("secretfire.codex.t308"), 0xFFD9A648),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t309"), com.secretfire.text.Tx.s("secretfire.codex.t310"), 0xFFE86A48)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t311"),
                        List.of(new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE), new ItemStack(SecretFireItems.PYRITE_INGOT), new ItemStack(SecretFireItems.THERMIC_CUTTER)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t312"),
                        com.secretfire.text.Tx.s("secretfire.codex.t313"),
                        new ItemStack(SecretFireItems.SEISMIC_HUNTER_SPAWN_EGG),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t314"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w11"), com.secretfire.text.Tx.s("secretfire.codex.t315"), 0xFFA26EF0),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t316"), com.secretfire.text.Tx.s("secretfire.codex.t317"), 0xFF56D4EC)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t318"),
                        List.of(new ItemStack(SecretFireItems.ACOUSTIC_CHITIN), new ItemStack(SecretFireItems.THERMAL_LEGGINGS), new ItemStack(SecretFireItems.RIFT_SCANNER)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t319"),
                        com.secretfire.text.Tx.s("secretfire.codex.t320"),
                        new ItemStack(SecretFireItems.EMBER_TICK_SPAWN_EGG),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t321"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w11"), com.secretfire.text.Tx.s("secretfire.codex.t322"), 0xFFE87832),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t323"), com.secretfire.text.Tx.s("secretfire.codex.t208"), 0xFFE8C86A)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t324"),
                        List.of(new ItemStack(SecretFireItems.PYROCLASTIC_GLAND), new ItemStack(SecretFireItems.TECTONIC_MAUL), new ItemStack(SecretFireItems.THERMAL_STABILIZER)),
                        null, false
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t325"),
                        com.secretfire.text.Tx.s("secretfire.codex.t326"),
                        new ItemStack(SecretFireItems.BASALT_BACK_SPAWN_EGG),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t327"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w11"), com.secretfire.text.Tx.s("secretfire.codex.t328"), 0xFF9CA6B8),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t329"), com.secretfire.text.Tx.s("secretfire.codex.t330"), 0xFFE86A48)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t331"),
                        List.of(new ItemStack(SecretFireItems.RAW_STAR_IRON), new ItemStack(SecretFireItems.THERMONITE_CRYSTAL), new ItemStack(Items.BASALT)),
                        null, false
                )
        )));

        // 6. Bosslar
        list.add(new CategoryData("bosses", com.secretfire.text.Tx.s("secretfire.codex.w06"), 0xFFBA8828, new ItemStack(SecretFireItems.CINDER_CREST), List.of(
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t332"),
                        com.secretfire.text.Tx.s("secretfire.codex.t333"),
                        new ItemStack(SecretFireItems.FIRST_WATCHMAN_SPAWN_EGG),
                        null,
                        watchmanTruth
                                ? com.secretfire.text.Tx.s("secretfire.codex.t334")
                                : com.secretfire.text.Tx.s("secretfire.codex.t335"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w24"), com.secretfire.text.Tx.s("secretfire.codex.t336"), 0xFFE8C87A),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w10"), watchmanKilledBeforeTruth ? com.secretfire.text.Tx.s("secretfire.codex.t337")
                                        : (watchmanTruth ? com.secretfire.text.Tx.s("secretfire.codex.t338") : com.secretfire.text.Tx.s("secretfire.codex.w30") + discoveredTablets.size() + "/3"), 0xFFA26EF0)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t339"),
                        List.of(new ItemStack(SecretFireItems.SEAL_EMBLEM), chargedLantern, new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM), new ItemStack(SecretFireItems.EMBER_COMPASS)),
                        null, false
                ),
                new CodexEntry(
                        "Eldur",
                        com.secretfire.text.Tx.s("secretfire.codex.t340"),
                        new ItemStack(SecretFireItems.CINDER_CREST),
                        SecretFireItems.CINDER_CREST,
                        com.secretfire.text.Tx.s("secretfire.codex.t341"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t342"), com.secretfire.text.Tx.s("secretfire.codex.t343"), 0xFFE8C86A),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t344"), com.secretfire.text.Tx.s("secretfire.codex.t345"), 0xFFE86A48),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w28"), com.secretfire.text.Tx.s("secretfire.codex.t346"), 0xFF56D4EC)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t347"),
                        List.of(),
                        tyrantDefeated ? com.secretfire.text.Tx.s("secretfire.codex.w09") : null, tyrantDefeated
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t348"),
                        com.secretfire.text.Tx.s("secretfire.codex.t349"),
                        new ItemStack(SecretFireItems.GEOTHERMAL_CORE),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t350"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t351"), tyrantDefeated ? com.secretfire.text.Tx.s("secretfire.codex.t352") : com.secretfire.text.Tx.s("secretfire.codex.t353"), tyrantDefeated ? 0xFF3CB878 : 0xFFD99038),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t354"), mainHearthRekindled ? com.secretfire.text.Tx.s("secretfire.codex.t355") : com.secretfire.text.Tx.s("secretfire.codex.t356"), mainHearthRekindled ? 0xFF3CB878 : 0xFFFF8C38)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t357"),
                        List.of(new ItemStack(SecretFireItems.ABYSSAL_CORE), new ItemStack(SecretFireItems.GEOTHERMAL_CORE), new ItemStack(SecretFireItems.SINGULARITY_CATALYST), new ItemStack(SecretFireItems.SINGULARITY_AEGIS_CHESTPLATE)),
                        mainHearthRekindled ? com.secretfire.text.Tx.s("secretfire.codex.t358") : null, mainHearthRekindled
                )
        )));

        // 7. Tabletler
        boolean tablet1 = unlockAllLore || discoveredTablets.contains(1);
        boolean tablet2 = unlockAllLore || discoveredTablets.contains(2);
        boolean tablet3 = unlockAllLore || discoveredTablets.contains(3);
        boolean tablet4 = unlockAllLore || discoveredTablets.contains(4);
        boolean tablet5 = unlockAllLore || discoveredTablets.contains(5);
        boolean tablet6 = unlockAllLore || discoveredTablets.contains(6);

        list.add(new CategoryData("tablets", com.secretfire.text.Tx.s("secretfire.codex.t359"), 0xFF7B9AB5, new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM), List.of(
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t360"),
                        com.secretfire.text.Tx.s("secretfire.codex.t239"),
                        new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t361"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w20"), com.secretfire.text.Tx.s("secretfire.codex.t362"), 0xFF56D4EC),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w10"), hasGrace ? com.secretfire.text.Tx.s("secretfire.codex.w26") : com.secretfire.text.Tx.s("secretfire.codex.t363"), hasGrace ? 0xFF3CB878 : 0xFFE8A438)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t364"),
                        List.of(new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM), new ItemStack(SecretFireItems.EMBER_CODEX)),
                        com.secretfire.text.Tx.s("secretfire.codex.t365"), hasGrace
                ),
                new CodexEntry(
                        tablet1 ? com.secretfire.text.Tx.s("secretfire.codex.t366") : com.secretfire.text.Tx.s("secretfire.codex.t367"),
                        com.secretfire.text.Tx.s("secretfire.codex.t368"),
                        new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM),
                        null,
                        tablet1
                                ? com.secretfire.text.Tx.s("secretfire.codex.t369")
                                : com.secretfire.text.Tx.s("secretfire.codex.t370"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w24"), com.secretfire.text.Tx.s("secretfire.codex.t368"), 0xFF88D8EB),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t371"), tablet1 ? com.secretfire.text.Tx.s("secretfire.codex.t372") : com.secretfire.text.Tx.s("secretfire.codex.t373"), tablet1 ? 0xFF3CB878 : 0xFFE8A438)
                        ),
                        tablet1 ? com.secretfire.text.Tx.s("secretfire.codex.t374") : com.secretfire.text.Tx.s("secretfire.codex.t375"),
                        List.of(new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM), new ItemStack(SecretFireBlocks.CHISELED_CRYO_MONOLITH_ITEM)),
                        tablet1 ? com.secretfire.text.Tx.s("secretfire.codex.t376") : com.secretfire.text.Tx.s("secretfire.codex.t377"), tablet1
                ),
                new CodexEntry(
                        tablet2 ? com.secretfire.text.Tx.s("secretfire.codex.t378") : com.secretfire.text.Tx.s("secretfire.codex.t379"),
                        com.secretfire.text.Tx.s("secretfire.codex.t368"),
                        new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM),
                        null,
                        tablet2
                                ? com.secretfire.text.Tx.s("secretfire.codex.t380")
                                : com.secretfire.text.Tx.s("secretfire.codex.t381"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w24"), com.secretfire.text.Tx.s("secretfire.codex.t368"), 0xFF88D8EB),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w10"), tablet2 ? com.secretfire.text.Tx.s("secretfire.codex.t382") : com.secretfire.text.Tx.s("secretfire.codex.t373"), tablet2 ? 0xFF3CB878 : 0xFFE8A438)
                        ),
                        tablet2 ? com.secretfire.text.Tx.s("secretfire.codex.t383") : com.secretfire.text.Tx.s("secretfire.codex.t384"),
                        List.of(new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM), new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM)),
                        tablet2 ? com.secretfire.text.Tx.s("secretfire.codex.t385") : com.secretfire.text.Tx.s("secretfire.codex.t377"), tablet2
                ),
                new CodexEntry(
                        tablet3 ? com.secretfire.text.Tx.s("secretfire.codex.t386") : com.secretfire.text.Tx.s("secretfire.codex.t387"),
                        com.secretfire.text.Tx.s("secretfire.codex.t388"),
                        new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM),
                        null,
                        tablet3
                                ? com.secretfire.text.Tx.s("secretfire.codex.t389")
                                : com.secretfire.text.Tx.s("secretfire.codex.t390"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w24"), com.secretfire.text.Tx.s("secretfire.codex.t388"), 0xFFE8A438),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t391"), tablet3 ? com.secretfire.text.Tx.s("secretfire.codex.t392") : com.secretfire.text.Tx.s("secretfire.codex.t393"), tablet3 ? 0xFF3CB878 : 0xFFE8A438)
                        ),
                        tablet3 ? com.secretfire.text.Tx.s("secretfire.codex.t394") : com.secretfire.text.Tx.s("secretfire.codex.t395"),
                        List.of(new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM), new ItemStack(SecretFireItems.CINDER_CREST)),
                        tablet3 ? com.secretfire.text.Tx.s("secretfire.codex.t396") : com.secretfire.text.Tx.s("secretfire.codex.t377"), tablet3
                ),
                new CodexEntry(
                        tablet4 ? com.secretfire.text.Tx.s("secretfire.codex.t397") : com.secretfire.text.Tx.s("secretfire.codex.t398"),
                        com.secretfire.text.Tx.s("secretfire.codex.t399"),
                        new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM),
                        null,
                        tablet4
                                ? com.secretfire.text.Tx.s("secretfire.codex.t400")
                                : com.secretfire.text.Tx.s("secretfire.codex.t401"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w24"), com.secretfire.text.Tx.s("secretfire.codex.t399"), 0xFF88D8EB),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w10"), tablet4 ? com.secretfire.text.Tx.s("secretfire.codex.t382") : com.secretfire.text.Tx.s("secretfire.codex.t373"), tablet4 ? 0xFF3CB878 : 0xFFE8A438)
                        ),
                        tablet4 ? com.secretfire.text.Tx.s("secretfire.codex.t402") : com.secretfire.text.Tx.s("secretfire.codex.t403"),
                        List.of(new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM), new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM)),
                        tablet4 ? com.secretfire.text.Tx.s("secretfire.codex.t404") : com.secretfire.text.Tx.s("secretfire.codex.t377"), tablet4
                ),
                new CodexEntry(
                        tablet5 ? com.secretfire.text.Tx.s("secretfire.codex.t405") : com.secretfire.text.Tx.s("secretfire.codex.t406"),
                        com.secretfire.text.Tx.s("secretfire.codex.t399"),
                        new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM),
                        null,
                        tablet5
                                ? com.secretfire.text.Tx.s("secretfire.codex.t407")
                                : com.secretfire.text.Tx.s("secretfire.codex.t408"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w24"), com.secretfire.text.Tx.s("secretfire.codex.t399"), 0xFF88D8EB),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w10"), tablet5 ? com.secretfire.text.Tx.s("secretfire.codex.t382") : com.secretfire.text.Tx.s("secretfire.codex.t373"), tablet5 ? 0xFF3CB878 : 0xFFE8A438)
                        ),
                        tablet5 ? com.secretfire.text.Tx.s("secretfire.codex.t409") : com.secretfire.text.Tx.s("secretfire.codex.t410"),
                        List.of(new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM), chargedLantern),
                        tablet5 ? com.secretfire.text.Tx.s("secretfire.codex.t411") : com.secretfire.text.Tx.s("secretfire.codex.t377"), tablet5
                ),
                new CodexEntry(
                        tablet6 ? com.secretfire.text.Tx.s("secretfire.codex.t412") : com.secretfire.text.Tx.s("secretfire.codex.t413"),
                        com.secretfire.text.Tx.s("secretfire.codex.t414"),
                        new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM),
                        null,
                        tablet6
                                ? com.secretfire.text.Tx.s("secretfire.codex.t415")
                                : com.secretfire.text.Tx.s("secretfire.codex.t416"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w24"), com.secretfire.text.Tx.s("secretfire.codex.t336"), 0xFFFF9E38),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w10"), tablet6 ? com.secretfire.text.Tx.s("secretfire.codex.t382") : com.secretfire.text.Tx.s("secretfire.codex.t373"), tablet6 ? 0xFF3CB878 : 0xFFE8A438)
                        ),
                        tablet6 ? com.secretfire.text.Tx.s("secretfire.codex.t417") : com.secretfire.text.Tx.s("secretfire.codex.t418"),
                        List.of(new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM), new ItemStack(SecretFireItems.SEAL_EMBLEM)),
                        tablet6 ? com.secretfire.text.Tx.s("secretfire.codex.t419") : com.secretfire.text.Tx.s("secretfire.codex.t377"), tablet6
                )
        )));

        // 8. 9. Gezegen Hikâyesi (Aşamalı Lore Bölümleri)
        boolean ch1Open = unlockAllLore || this.questSnapshot.chapterOneStarted();
        boolean ch2Open = unlockAllLore || (this.progressMask & (1 << 2)) != 0 || this.surfaceHearthsCount > 0 || !this.discoveredTablets.isEmpty();
        boolean ch3Open = unlockAllLore || this.discoveredTablets.size() >= 3 || this.watchmanKilledBeforeTruth || (this.progressMask & (1 << 9)) != 0 || (this.progressMask & (1 << 13)) != 0;
        boolean ch4Open = unlockAllLore || this.mainHearthRekindled;
        boolean ch5Open = unlockAllLore || this.tyrantDefeated;
        list.add(new CategoryData("chronicle", com.secretfire.text.Tx.s("secretfire.codex.t420"), 0xFFD08C34, new ItemStack(SecretFireItems.EMBER_CODEX), List.of(
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t421"),
                        com.secretfire.text.Tx.s("secretfire.codex.t422"),
                        new ItemStack(SecretFireItems.EMBER_CODEX),
                        null,
                        ch1Open
                                ? com.secretfire.text.Tx.s("secretfire.codex.t423")
                                : com.secretfire.text.Tx.s("secretfire.codex.t424"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t026"), ch1Open ? com.secretfire.text.Tx.s("secretfire.codex.t425") : com.secretfire.text.Tx.s("secretfire.codex.t426"), 0xFF56D4EC),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w20"), com.secretfire.text.Tx.s("secretfire.codex.t427"), 0xFFE8A438)
                        ),
                        ch1Open ? com.secretfire.text.Tx.s("secretfire.codex.t428") : com.secretfire.text.Tx.s("secretfire.codex.t429"),
                        List.of(new ItemStack(SecretFireItems.ENGINEER_JOURNAL), new ItemStack(SecretFireItems.EMBER_CODEX)),
                        ch1Open ? com.secretfire.text.Tx.s("secretfire.codex.t430") : com.secretfire.text.Tx.s("secretfire.codex.w05"), ch1Open
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t431"),
                        com.secretfire.text.Tx.s("secretfire.codex.t432"),
                        new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM),
                        null,
                        ch2Open
                                ? com.secretfire.text.Tx.s("secretfire.codex.t433")
                                : com.secretfire.text.Tx.s("secretfire.codex.t434"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t435"), com.secretfire.text.Tx.s("secretfire.codex.t436"), 0xFF88D8EB),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t437"), com.secretfire.text.Tx.s("secretfire.codex.t438"), 0xFFE8A438)
                        ),
                        ch2Open ? com.secretfire.text.Tx.s("secretfire.codex.t439") : com.secretfire.text.Tx.s("secretfire.codex.t440"),
                        List.of(new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM), chargedLantern),
                        ch2Open ? com.secretfire.text.Tx.s("secretfire.codex.t382") : com.secretfire.text.Tx.s("secretfire.codex.t377"), ch2Open
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t441"),
                        com.secretfire.text.Tx.s("secretfire.codex.t442"),
                        new ItemStack(SecretFireItems.SEAL_EMBLEM),
                        null,
                        ch3Open ? com.secretfire.text.Tx.s("secretfire.codex.t443")
                                : com.secretfire.text.Tx.s("secretfire.codex.t444"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w03"), com.secretfire.text.Tx.s("secretfire.codex.t445"), 0xFFA26EF0),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t105"), com.secretfire.text.Tx.s("secretfire.codex.t446"), 0xFF56D4EC)
                        ),
                        ch3Open ? com.secretfire.text.Tx.s("secretfire.codex.t447") : com.secretfire.text.Tx.s("secretfire.codex.t448"),
                        List.of(new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM), new ItemStack(SecretFireItems.SEAL_EMBLEM)),
                        ch3Open ? com.secretfire.text.Tx.s("secretfire.codex.t449") : com.secretfire.text.Tx.s("secretfire.codex.w22"), ch3Open
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t450"),
                        com.secretfire.text.Tx.s("secretfire.codex.t451"),
                        new ItemStack(SecretFireItems.GEOTHERMAL_CORE),
                        null,
                        ch4Open
                                ? com.secretfire.text.Tx.s("secretfire.codex.t452")
                                : com.secretfire.text.Tx.s("secretfire.codex.t453"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t454"), ch4Open ? com.secretfire.text.Tx.s("secretfire.codex.t455") : com.secretfire.text.Tx.s("secretfire.codex.t456"), ch4Open ? 0xFF3CB878 : 0xFFE8A438),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t457"), com.secretfire.text.Tx.s("secretfire.codex.t458"), 0xFFFF9E38)
                        ),
                        mainHearthRekindled ? com.secretfire.text.Tx.s("secretfire.codex.t459") : com.secretfire.text.Tx.s("secretfire.codex.t460"),
                        List.of(new ItemStack(SecretFireItems.GEOTHERMAL_CORE), new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM)),
                        mainHearthRekindled ? com.secretfire.text.Tx.s("secretfire.codex.t461") : com.secretfire.text.Tx.s("secretfire.codex.w22"), ch4Open
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t462"),
                        com.secretfire.text.Tx.s("secretfire.codex.t463"),
                        new ItemStack(SecretFireItems.CINDER_CREST),
                        null,
                        ch5Open
                                ? com.secretfire.text.Tx.s("secretfire.codex.t464")
                                : com.secretfire.text.Tx.s("secretfire.codex.t465"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t466"), com.secretfire.text.Tx.s("secretfire.codex.t467"), 0xFFE86A48),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.w10"), ch5Open ? com.secretfire.text.Tx.s("secretfire.codex.t468") : com.secretfire.text.Tx.s("secretfire.codex.t469"), ch5Open ? 0xFF3CB878 : 0xFFE8A438)
                        ),
                        ch5Open ? com.secretfire.text.Tx.s("secretfire.codex.t470") : com.secretfire.text.Tx.s("secretfire.codex.t471"),
                        List.of(new ItemStack(SecretFireItems.CINDER_CREST), new ItemStack(SecretFireItems.COMMANDER_INSIGNIA)),
                        ch5Open ? com.secretfire.text.Tx.s("secretfire.codex.t430") : com.secretfire.text.Tx.s("secretfire.codex.t377"), ch5Open
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t472"),
                        com.secretfire.text.Tx.s("secretfire.codex.t473"),
                        chargedLantern,
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t474"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t475"), com.secretfire.text.Tx.s("secretfire.codex.t476"), 0xFF7EC8E3),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t477"), com.secretfire.text.Tx.s("secretfire.codex.t478"), 0xFFFFB038)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t479"),
                        List.of(chargedLantern, new ItemStack(SecretFireBlocks.FIELD_HEATER_ITEM), new ItemStack(SecretFireItems.CHEMICAL_HEAT_PACK)),
                        com.secretfire.text.Tx.s("secretfire.codex.t480"), true
                ),
                new CodexEntry(
                        com.secretfire.text.Tx.s("secretfire.codex.t481"),
                        com.secretfire.text.Tx.s("secretfire.codex.t482"),
                        new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE),
                        null,
                        com.secretfire.text.Tx.s("secretfire.codex.t483"),
                        List.of(
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t484"), com.secretfire.text.Tx.s("secretfire.codex.t485"), 0xFF4CE4FF),
                                new StatLine(com.secretfire.text.Tx.s("secretfire.codex.t486"), com.secretfire.text.Tx.s("secretfire.codex.t487"), 0xFFFFA73B)
                        ),
                        com.secretfire.text.Tx.s("secretfire.codex.t488"),
                        List.of(new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE), new ItemStack(SecretFireItems.RIFT_SCANNER)),
                        com.secretfire.text.Tx.s("secretfire.codex.t480"), true
                )
        )));

        return list;
    }

    private record SearchMatch(
            int categoryIndex,
            int itemIndex,
            int score,
            CodexEntry entry,
            QuestTreeCatalog.QuestNode questNode
    ) {
    }

    private record EntryRef(int categoryIndex, int pageIndex, int slotIndex) {
    }

    /** One restorable reading position; the ← control and Backspace replay these in order. */
    private record NavState(int category, int gridPage, int selectedSlot, int questNodeIndex) {
    }

    private record CategoryData(String id, String title, int tabColor, ItemStack icon, List<CodexEntry> entries) {
    }

    private record CodexEntry(
            String title,
            String kindLabel,
            ItemStack icon,
            Item recipeTarget,
            String description,
            List<StatLine> stats,
            String howToObtain,
            List<ItemStack> relatedItems,
            String statusTag,
            boolean statusPositive
    ) {
    }

    private record StatLine(String label, String value, int dotColor) {
    }

    static final class ProgressSummary {
        private final String label;
        private final float ratio;
        private final boolean hasProgress;

        private ProgressSummary(String label, float ratio, boolean hasProgress) {
            this.label = label;
            this.ratio = ratio;
            this.hasProgress = hasProgress;
        }

        String label() {
            return label;
        }

        float ratio() {
            return ratio;
        }

        boolean hasProgress() {
            return hasProgress;
        }
    }

    private boolean isNodeDone(QuestTreeCatalog.QuestNode node) {
        return QuestTreeCatalog.isNodeDone(node, this.questSnapshot);
    }

    private void renderQuestTreeLeftPage(
            GuiGraphicsExtractor g,
            double lx,
            double ly,
            float alpha,
            HoverTarget hoverTooltip
    ) {
        if (alpha < 0.06f) {
            return;
        }
        int px = LEFT_PAGE_X;
        int py = 18;
        int pw = LEFT_PAGE_W;

        String head = com.secretfire.text.Tx.s("secretfire.codex.t018");
        Component headComp = Component.literal(head).withStyle(s -> s.withBold(true));
        int hw = this.font.width(headComp);
        g.text(this.font, headComp, px + Math.max(0, (pw - hw) / 2), py - 1, withAlpha(INK_TITLE, alpha), false);

        int tabletCount = Math.min(6, discoveredTablets.size());
        int hearthCount = Math.min(3, Math.max(rekindledCount, surfaceHearthsCount));
        String summary = com.secretfire.text.Tx.s("secretfire.codex.w30") + tabletCount + com.secretfire.text.Tx.s("secretfire.codex.t489") + hearthCount + "/3";
        int sw = this.font.width(summary);
        g.text(this.font, Component.literal(summary), px + Math.max(0, (pw - sw) / 2), py + 11, withAlpha(INK_MUTED, alpha), false);

        // Ornamental double rule with a centred brass diamond, echoing the book's corner fittings.
        int ruleMid = px + pw / 2;
        g.fill(px + 4, 41, px + pw - 4, 42, withAlpha(0x667C6446, alpha));
        g.fill(px + 4, 43, ruleMid - 5, 44, withAlpha(0x3A7C6446, alpha));
        g.fill(ruleMid + 5, 43, px + pw - 4, 44, withAlpha(0x3A7C6446, alpha));
        for (int dy = -1; dy <= 1; dy++) {
            int half = 1 - Math.abs(dy);
            g.fill(ruleMid - half, 42 + dy, ruleMid + half + 1, 43 + dy, withAlpha(0xFFD6A044, alpha));
        }

        // Cartographic chapter ribbons: a warm parchment band with brass anchor dots at both ends.
        drawChapterRibbon(g, px, pw, 45, alpha);
        drawChapterRibbon(g, px, pw, 89, alpha);
        drawChapterRibbon(g, px, pw, 137, alpha);
        drawChapterRibbon(g, px, pw, 193, alpha);
        g.fill(px + 86, 46, px + 87, 53, withAlpha(0x557C6446, alpha));

        // Micro chapter headers aligned to each row band and pushed clear of the vertical/Z-route conduits (x = 50 / x = 42)
        g.text(this.font, Component.literal(com.secretfire.text.Tx.s("secretfire.codex.t490")), px + 10, 46, withAlpha(INK_ACCENT, alpha), false);
        g.text(this.font, Component.literal(com.secretfire.text.Tx.s("secretfire.codex.t491")), px + 96, 46, withAlpha(INK_ACCENT, alpha), false);
        g.text(this.font, Component.literal(com.secretfire.text.Tx.s("secretfire.codex.t492")), px + 34, 90, withAlpha(INK_ACCENT, alpha), false);
        g.text(this.font, Component.literal(com.secretfire.text.Tx.s("secretfire.codex.t493")), px + 34, 138, withAlpha(INK_ACCENT, alpha), false);
        g.text(this.font, Component.literal(com.secretfire.text.Tx.s("secretfire.codex.t494")), px + 34, 194, withAlpha(INK_ACCENT, alpha), false);

        // Draw connecting conduits between parent and child nodes
        float conduitPulse = 0.5f + 0.5f * Mth.sin((System.nanoTime() / 1_000_000_000.0f) * 3.8f);
        for (int i = 0; i < questNodes.size(); i++) {
            QuestTreeCatalog.QuestNode node = questNodes.get(i);
            if (node.parentIndex() < 0 || node.parentIndex() >= questNodes.size()) {
                continue;
            }
            QuestTreeCatalog.QuestNode parent = questNodes.get(node.parentIndex());
            boolean parentDone = isNodeDone(parent);
            boolean selfDone = isNodeDone(node);
            int pCx = parent.x() + 10;
            int pCy = parent.y() + 10;
            int cCx = node.x() + 10;
            int cCy = node.y() + 10;

            if (pCy == cCy) {
                drawQuestConduit(g, Math.min(pCx, cCx), pCy, Math.max(pCx, cCx) + 1, pCy + 1,
                        selfDone, parentDone, node.sideBranch(), conduitPulse, alpha);
            } else if ("watchman_monument".equals(node.id())) {
                // Branch cleanly right-down from [9] (Ana Ocak Muhafızı) to the peaceful monument
                int turnX = pCx + 22;
                drawQuestConduit(g, pCx, pCy, turnX + 1, pCy + 1, selfDone, parentDone, true, conduitPulse, alpha);
                drawQuestConduit(g, turnX, Math.min(pCy, cCy), turnX + 1, Math.max(pCy, cCy) + 1,
                        selfDone, parentDone, true, conduitPulse, alpha);
                drawQuestConduit(g, turnX, cCy, cCx + 1, cCy + 1, selfDone, parentDone, true, conduitPulse, alpha);
                drawConduitJoint(g, turnX, pCy, selfDone, parentDone, true, alpha);
                drawConduitJoint(g, turnX, cCy, selfDone, parentDone, true, alpha);
            } else {
                // Inter-chapter Z-route from the chapter-end node down to the next chapter's first node
                int midY = pCy + (cCy - pCy) / 2;
                if ("unquenched_light".equals(node.id())) {
                    midY = 83;
                } else if ("basalt_tablets".equals(node.id())) {
                    midY = 130;
                } else if ("core_breakers".equals(node.id())) {
                    midY = 186;
                }
                drawQuestConduit(g, pCx, Math.min(pCy, midY), pCx + 1, Math.max(pCy, midY) + 1,
                        selfDone, parentDone, node.sideBranch(), conduitPulse, alpha);
                drawQuestConduit(g, Math.min(pCx, cCx), midY, Math.max(pCx, cCx) + 1, midY + 1,
                        selfDone, parentDone, node.sideBranch(), conduitPulse, alpha);
                drawQuestConduit(g, cCx, Math.min(midY, cCy), cCx + 1, Math.max(midY, cCy) + 1,
                        selfDone, parentDone, node.sideBranch(), conduitPulse, alpha);
                drawConduitJoint(g, pCx, midY, selfDone, parentDone, node.sideBranch(), alpha);
                drawConduitJoint(g, cCx, midY, selfDone, parentDone, node.sideBranch(), alpha);
            }
        }

        // Draw interactive 20x20 quest nodes
        float pulse = 0.5f + 0.5f * Mth.sin((System.nanoTime() / 1_000_000_000.0f) * 3.8f);
        int doneTotal = 0;
        for (int i = 0; i < questNodes.size(); i++) {
            QuestTreeCatalog.QuestNode node = questNodes.get(i);
            boolean done = isNodeDone(node);
            if (done) {
                doneTotal++;
            }
            boolean isNext = (i == nextActiveQuestNodeIndex && !done);
            boolean isSelected = (i == selectedQuestNodeIndex);
            boolean isPinned = !done && QuestTrackerState.isNodePinned(node.id());
            boolean isHovered = isInside(lx, ly, node.x(), node.y(), 20, 20);

            int bgCol;
            int borderCol;
            if (done) {
                bgCol = 0xFF202A1E;
                borderCol = isSelected ? 0xFFF2D480 : 0xFF4AA870;
            } else if (isPinned) {
                bgCol = blendColor(0xFF2B1F10, 0xFF3E2C15, pulse);
                borderCol = 0xFFE6A540;
            } else if (isNext) {
                bgCol = blendColor(0xFF2C1E0E, 0xFF422C12, pulse);
                borderCol = blendColor(0xFFD08C28, 0xFFF4C55E, pulse);
            } else {
                bgCol = 0xFF231F1B;
                borderCol = isSelected ? 0xFFC0AA84 : 0xFF5A4E40;
            }

            if (isHovered && !isSelected) {
                g.outline(node.x() - 1, node.y() - 1, 22, 22, withAlpha(0xAADFB864, alpha));
            }

            drawQuestMedallion(g, node, bgCol, borderCol, done, isNext, isPinned, isSelected, conduitPulse, alpha);

            if (alpha > 0.30f && !node.icon().isEmpty()) {
                g.item(node.icon(), node.x() + 2, node.y() + 2);
                if (!done && !isNext && !isPinned) {
                    // Weathered sepia veil so locked nodes clearly recede behind active and done quests
                    g.fill(node.x() + 1, node.y() + 1, node.x() + 19, node.y() + 19, withAlpha(0x941E1812, alpha));
                }
            }

            if (done) {
                // 8x8 corner-aligned badge flush at bottom-right with a crisp 1px diagonal checkmark.
                int bx = node.x() + 12;
                int by = node.y() + 12;
                g.fill(bx, by, bx + 8, by + 8, withAlpha(0xFF0F2618, alpha));
                g.outline(bx, by, 8, 8, withAlpha(0xFF44A86C, alpha));
                int tick = withAlpha(0xFF8EF0B2, alpha);
                g.fill(bx + 1, by + 3, bx + 2, by + 4, tick);
                g.fill(bx + 2, by + 4, bx + 3, by + 5, tick);
                g.fill(bx + 3, by + 5, bx + 4, by + 6, tick);
                g.fill(bx + 4, by + 4, bx + 5, by + 5, tick);
                g.fill(bx + 5, by + 3, bx + 6, by + 4, tick);
                g.fill(bx + 6, by + 2, bx + 7, by + 3, tick);
            } else if (isPinned) {
                g.fill(node.x() + 14, node.y() + 1, node.x() + 19, node.y() + 6, withAlpha(0xFF281A08, alpha));
                g.fill(node.x() + 15, node.y() + 2, node.x() + 18, node.y() + 5, withAlpha(0xFFFFD166, alpha));
            } else if (!isNext) {
                // 7x8 pixel padlock flush at bottom-right: 3x2 steel shackle + 5x4 metallic body + 1px keyhole.
                int lx0 = node.x() + 13;
                int ly0 = node.y() + 12;
                int dark = withAlpha(0xFF0E0C0A, alpha);
                g.fill(lx0 + 1, ly0, lx0 + 6, ly0 + 3, dark);
                g.fill(lx0, ly0 + 2, lx0 + 7, ly0 + 8, dark);
                // Upper 3x2 shackle arch with 1px hollow gap
                g.fill(lx0 + 2, ly0 + 1, lx0 + 5, ly0 + 2, withAlpha(0xFFB8C0CC, alpha));
                g.fill(lx0 + 2, ly0 + 2, lx0 + 3, ly0 + 3, withAlpha(0xFF9EA6B2, alpha));
                g.fill(lx0 + 4, ly0 + 2, lx0 + 5, ly0 + 3, withAlpha(0xFF9EA6B2, alpha));
                // Lower 5x4 metallic body with top highlight, bottom bevel, and 1px keyhole
                g.fill(lx0 + 1, ly0 + 3, lx0 + 6, ly0 + 7, withAlpha(0xFF7D8592, alpha));
                g.fill(lx0 + 1, ly0 + 3, lx0 + 6, ly0 + 4, withAlpha(0xFFAEB7C4, alpha));
                g.fill(lx0 + 1, ly0 + 6, lx0 + 6, ly0 + 7, withAlpha(0xFF565D68, alpha));
                g.fill(lx0 + 3, ly0 + 4, lx0 + 4, ly0 + 6, withAlpha(0xFF14110E, alpha));
            }

            if (isHovered) {
                hoverTooltip.interactive = true;
                String statusStr = done ? com.secretfire.text.Tx.s("secretfire.codex.t430") : (isPinned ? com.secretfire.text.Tx.s("secretfire.codex.t495") : (isNext ? com.secretfire.text.Tx.s("secretfire.codex.t496") : (node.sideBranch() ? com.secretfire.text.Tx.s("secretfire.codex.t497") : com.secretfire.text.Tx.s("secretfire.codex.w22"))));
                int stCol = done ? 0xFF56DF92 : (isPinned ? 0xFFFFD166 : (isNext ? 0xFFFFCA54 : 0xFFA2AAB8));
                hoverTooltip.customLines = List.of(
                        Component.literal(node.title()).withStyle(s -> s.withColor(0xFFF6D88C)),
                        Component.literal(statusStr).withStyle(s -> s.withColor(stCol))
                );
            }
        }

        // Footer: centred count, then a slim carved progress rail riding just above the search plate.
        g.fill(px, 231, px + pw, 232, withAlpha(0x4A7C6446, alpha));
        String compStr = com.secretfire.text.Tx.s("secretfire.codex.t498") + doneTotal + " / " + questNodes.size() + com.secretfire.text.Tx.s("secretfire.codex.t499");
        int cw = this.font.width(compStr);
        g.text(this.font, Component.literal(compStr), px + Math.max(0, (pw - cw) / 2), 234, withAlpha(INK_MUTED, alpha), false);
        drawQuestProgressRail(g, px + 10, px + pw - 10, 244, doneTotal, questNodes.size(), alpha);
    }

    /** Slim recessed rail with a brass-gold fill and a bright head where progress currently reaches. */
    private void drawQuestProgressRail(GuiGraphicsExtractor g, int x0, int x1, int y, int done, int total, float alpha) {
        int w = Math.max(8, x1 - x0);
        g.fill(x0, y + 1, x0 + w, y + 5, withAlpha(0x1A000000, alpha));
        g.outline(x0, y, w, 5, withAlpha(0x667C6446, alpha));
        g.fill(x0 + 1, y + 1, x0 + w - 1, y + 2, withAlpha(0x66000000, alpha));
        float ratio = total <= 0 ? 0.0f : Mth.clamp(done / (float) total, 0.0f, 1.0f);
        int fillW = Math.round((w - 2) * ratio);
        if (fillW > 0) {
            g.fill(x0 + 1, y + 2, x0 + 1 + fillW, y + 4, withAlpha(0xFFB87B28, alpha));
            g.fill(x0 + 1, y + 2, x0 + 1 + fillW, y + 3, withAlpha(0xFFE6AD3A, alpha));
            int headX = x0 + 1 + fillW;
            g.fill(Math.max(x0 + 1, headX - 1), y + 1, headX, y + 5, withAlpha(0xFFFFF0A8, alpha));
        }
    }

    /** Faint parchment band with brass anchor dots, so each chapter reads as a map row, not a stray label. */
    private void drawChapterRibbon(GuiGraphicsExtractor g, int px, int pw, int y, float alpha) {
        g.fill(px + 2, y, px + pw - 2, y + 9, withAlpha(0x186C4F2C, alpha));
        g.fill(px + 2, y, px + pw - 2, y + 1, withAlpha(0x2A8B6A3A, alpha));
        g.fill(px + 2, y + 8, px + pw - 2, y + 9, withAlpha(0x2A8B6A3A, alpha));
        g.fill(px + 2, y + 1, px + 4, y + 8, withAlpha(0xFFC79A4E, alpha * 0.55f));
        g.fill(px + pw - 4, y + 1, px + pw - 2, y + 8, withAlpha(0xFFC79A4E, alpha * 0.55f));
    }

    private void drawConduitJoint(
            GuiGraphicsExtractor g, int cx, int cy, boolean selfDone, boolean parentDone, boolean sideBranch, float alpha
    ) {
        if (!selfDone && !parentDone) {
            return;
        }
        int rim = withAlpha(0x48382410, alpha);
        int dot = withAlpha(selfDone ? 0xFFF2C25E : (sideBranch ? 0xCC5B8FA3 : 0xFFD09030), alpha);
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, rim);
        g.fill(cx, cy, cx + 1, cy + 1, dot);
    }

    /**
     * Layered parent -> child conduit: a carved channel, a lit core, and a dashed ink line while locked.
     * Completed runs shimmer in burnished gold, unlocked runs glow amber (or teal-bronze for optional side branches).
     */
    private void drawQuestConduit(
            GuiGraphicsExtractor g,
            int x0, int y0, int x1, int y1,
            boolean selfDone, boolean parentDone, boolean sideBranch, float pulse, float alpha
    ) {
        int left = Math.min(x0, x1);
        int right = Math.max(x0, x1);
        int top = Math.min(y0, y1);
        int bottom = Math.max(y0, y1);
        int w = Math.max(1, right - left);
        int h = Math.max(1, bottom - top);
        boolean horizontal = w >= h;

        if (selfDone) {
            int crest = blendColor(0xFFD69A32, 0xFFFFEBA0, pulse * 0.40f);
            if (horizontal) {
                g.fill(left, top - 1, right, bottom + 1, withAlpha(0x363A2410, alpha));
                g.fill(left, top, right, bottom, withAlpha(crest, alpha));
            } else {
                g.fill(left - 1, top, right + 1, bottom, withAlpha(0x363A2410, alpha));
                g.fill(left, top, right, bottom, withAlpha(crest, alpha));
            }
            return;
        }
        if (parentDone) {
            int core = sideBranch ? 0xB84E7D8E : 0xD8A86E24;
            if (horizontal) {
                g.fill(left, top - 1, right, bottom + 1, withAlpha(0x28382410, alpha));
                g.fill(left, top, right, bottom, withAlpha(core, alpha));
            } else {
                g.fill(left - 1, top, right + 1, bottom, withAlpha(0x28382410, alpha));
                g.fill(left, top, right, bottom, withAlpha(core, alpha));
            }
            return;
        }
        // Locked: quiet dashed sepia ink thread so unlocked and completed routes dominate.
        int len = Math.max(w, h);
        for (int d = 0; d < len; d += 5) {
            if (horizontal) {
                int seg = Math.min(2, len - d);
                g.fill(left + d, top, left + d + seg, top + 1, withAlpha(0x4668543C, alpha));
            } else {
                int seg = Math.min(2, len - d);
                g.fill(left, top + d, left + 1, top + d + seg, withAlpha(0x4668543C, alpha));
            }
        }
    }

    /**
     * Hand-drawn quest medallion: chamfered side-branch silhouette or beveled obsidian main frame,
     * with rivets, target brackets for the next objective, a check badge when done and a padlock when locked.
     */
    private void drawQuestMedallion(
            GuiGraphicsExtractor g,
            QuestTreeCatalog.QuestNode node,
            int bgCol, int borderCol,
            boolean done, boolean isNext, boolean isPinned, boolean isSelected,
            float pulse, float alpha
    ) {
        int x = node.x();
        int y = node.y();
        boolean side = node.sideBranch();

        if (side) {
            // Chamfered octagon: drop the four outer corners, keep the cross solid.
            g.fill(x + 1, y, x + 19, y + 20, withAlpha(bgCol, alpha));
            g.fill(x, y + 1, x + 20, y + 19, withAlpha(bgCol, alpha));
            g.fill(x + 1, y, x + 19, y + 1, withAlpha(borderCol, alpha));
            g.fill(x + 1, y + 19, x + 19, y + 20, withAlpha(borderCol, alpha));
            g.fill(x, y + 1, x + 1, y + 19, withAlpha(borderCol, alpha));
            g.fill(x + 19, y + 1, x + 20, y + 19, withAlpha(borderCol, alpha));
            g.fill(x + 1, y + 1, x + 2, y + 2, withAlpha(borderCol, alpha));
            g.fill(x + 18, y + 1, x + 19, y + 2, withAlpha(borderCol, alpha));
            g.fill(x + 1, y + 18, x + 2, y + 19, withAlpha(borderCol, alpha));
            g.fill(x + 18, y + 18, x + 19, y + 19, withAlpha(borderCol, alpha));
        } else {
            g.fill(x, y, x + 20, y + 20, withAlpha(bgCol, alpha));
            g.outline(x, y, 20, 20, withAlpha(borderCol, alpha));
            // Inner bevel: light on the top-left, shadow on the bottom-right.
            g.fill(x + 1, y + 1, x + 19, y + 2, withAlpha(0x33FFFFFF, alpha));
            g.fill(x + 1, y + 1, x + 2, y + 19, withAlpha(0x22FFFFFF, alpha));
            g.fill(x + 1, y + 18, x + 19, y + 19, withAlpha(0x55000000, alpha));
            g.fill(x + 18, y + 1, x + 19, y + 19, withAlpha(0x44000000, alpha));
            int rivet = done ? 0xFF5EC284 : (isPinned ? 0xFFFFD166 : (isNext ? 0xFFE6AC48 : 0xFF7D6B54));
            g.fill(x + 1, y + 1, x + 2, y + 2, withAlpha(rivet, alpha));
            g.fill(x + 18, y + 1, x + 19, y + 2, withAlpha(rivet, alpha));
            g.fill(x + 1, y + 18, x + 2, y + 19, withAlpha(rivet, alpha));
            g.fill(x + 18, y + 18, x + 19, y + 19, withAlpha(rivet, alpha));
        }

        if (isSelected) {
            // Crisp cartographic double-ring selection frame + corner pips (no fuzzy translucent block)
            g.outline(x - 1, y - 1, 22, 22, withAlpha(0xCC1A120B, alpha));
            g.outline(x - 2, y - 2, 24, 24, withAlpha(0xFFFFE696, alpha));
            int pip = withAlpha(0xFFFFF4C8, alpha);
            g.fill(x - 2, y - 2, x, y, pip);
            g.fill(x + 20, y - 2, x + 22, y, pip);
            g.fill(x - 2, y + 20, x, y + 22, pip);
            g.fill(x + 20, y + 20, x + 22, y + 22, pip);
        }

        if (isNext) {
            // Crisp corner reticle brackets: the next objective is unmistakable without muddying the icon.
            int c = withAlpha(blendColor(0xFFF4C55E, 0xFFFFF0C0, pulse * 0.4f), alpha);
            int off = isSelected ? 3 : 2;
            g.fill(x - off, y - off, x - off + 3, y - off + 1, c);
            g.fill(x - off, y - off, x - off + 1, y - off + 3, c);
            g.fill(x + 20 + off - 3, y - off, x + 20 + off, y - off + 1, c);
            g.fill(x + 20 + off - 1, y - off, x + 20 + off, y - off + 3, c);
            g.fill(x - off, y + 20 + off - 1, x - off + 3, y + 20 + off, c);
            g.fill(x - off, y + 20 + off - 3, x - off + 1, y + 20 + off, c);
            g.fill(x + 20 + off - 3, y + 20 + off - 1, x + 20 + off, y + 20 + off, c);
            g.fill(x + 20 + off - 1, y + 20 + off - 3, x + 20 + off, y + 20 + off, c);
        }
    }

    private void renderQuestNodeRightPage(
            GuiGraphicsExtractor g,
            double lx,
            double ly,
            float alpha,
            int slideX,
            HoverTarget hoverTooltip
    ) {
        if (alpha < 0.06f || questNodes.isEmpty()) {
            return;
        }
        int idx = Mth.clamp(selectedQuestNodeIndex, 0, questNodes.size() - 1);
        renderQuestNodeRightPageFor(g, questNodes.get(idx), lx, ly, alpha, slideX, hoverTooltip);
    }

    private void renderQuestNodeRightPageFor(
            GuiGraphicsExtractor g,
            QuestTreeCatalog.QuestNode node,
            double lx,
            double ly,
            float alpha,
            int slideX,
            HoverTarget hoverTooltip
    ) {
        if (alpha < 0.06f || node == null) {
            return;
        }
        int idx = QuestTreeCatalog.indexOfId(node.id());
        boolean done = isNodeDone(node);
        boolean isNext = (idx == nextActiveQuestNodeIndex && !done);
        boolean isPinned = !done && QuestTrackerState.isNodePinned(node.id());

        int rx = RIGHT_PAGE_X + slideX;
        int ry = 20;
        int rw = RIGHT_PAGE_W;

        // 1. Selected Quest Icon Pedestal + Title + Chapter Tag
        g.fill(rx, ry, rx + 30, ry + 30, withAlpha(0xFF1E1915, alpha));
        g.outline(rx, ry, 30, 30, withAlpha(0xFF6B563B, alpha));
        int frameCol = done ? 0xFF4AA870 : (isPinned ? 0xFFE6A540 : (isNext ? 0xFFE8A438 : 0xFF6B563B));
        g.outline(rx + 1, ry + 1, 28, 28, withAlpha(frameCol, alpha * 0.9f));
        if (alpha > 0.30f && !node.icon().isEmpty()) {
            g.pose().pushMatrix();
            g.pose().translate(rx + 3.0f, ry + 3.0f);
            g.pose().scale(1.5f);
            g.item(node.icon(), 0, 0);
            g.pose().popMatrix();
            if (isInside(lx, ly, rx, ry, 30, 30)) {
                hoverTooltip.interactive = true;
                hoverTooltip.itemStack = node.icon();
            }
        }

        int headX = rx + 36;
        int headW = rw - 36;
        int curY = drawWrappedTextClean(g, node.title(), headX, ry, headW, ry + 22, 10, withAlpha(INK_TITLE, alpha), 2);
        curY = drawWrappedTextClean(g, node.chapterTitle(), headX, curY + 1, headW, ry + 36, 9, withAlpha(INK_ACCENT, alpha), 2);

        String badge = done ? com.secretfire.text.Tx.s("secretfire.codex.t500") : (isPinned ? com.secretfire.text.Tx.s("secretfire.codex.t501") : (isNext ? com.secretfire.text.Tx.s("secretfire.codex.t502") : (node.sideBranch() ? com.secretfire.text.Tx.s("secretfire.codex.t503") : com.secretfire.text.Tx.s("secretfire.codex.t504"))));
        int badgeCol = done ? 0xFF236E48 : (isPinned ? 0xFF9C5408 : (isNext ? 0xFFA65B12 : INK_MUTED));
        curY = drawWrappedTextClean(g, badge, headX, curY + 1, headW, ry + 48, 9, withAlpha(badgeCol, alpha), 1);

        int ruleY = Math.max(ry + 36, curY + 4);
        g.fill(rx, ruleY, rx + rw, ruleY + 1, withAlpha(0x66826846, alpha));

        // 2. Engineer's concise field note
        int noteY = ruleY + 5;
        drawWrappedTextWithEllipsis(g, node.engineerNote(), rx, noteY, rw, 126, 9, withAlpha(INK_BODY, alpha));

        // 3. Concrete action step + required tools/materials
        g.fill(rx, 129, rx + rw, 130, withAlpha(0x457C6446, alpha));
        g.text(this.font, Component.literal(com.secretfire.text.Tx.s("secretfire.codex.w15")), rx, 133, withAlpha(INK_ACCENT, alpha), false);
        drawWrappedTextWithEllipsis(g, node.concreteStep(), rx, 144, rw, 170, 9, withAlpha(INK_TITLE, alpha));

        // Required items strip (y: 173..191)
        if (!node.requiredGear().isEmpty()) {
            int maxGear = Math.min(5, node.requiredGear().size());
            for (int gIdx = 0; gIdx < maxGear; gIdx++) {
                ItemStack st = node.requiredGear().get(gIdx);
                int ix = rx + gIdx * 24;
                int iy = 173;
                boolean hoverGear = isInside(lx, ly, ix, iy, 18, 18);
                g.blit(RenderPipelines.GUI_TEXTURED, SHEET_TEX, ix, iy, (float) UI_SLOT18_U, hoverGear ? 20.0f : 0.0f,
                        18, 18, SHEET_W, SHEET_H, withAlpha(0xFFFFFFFF, alpha));
                if (!st.isEmpty() && alpha > 0.30f) {
                    g.item(st, ix + 1, iy + 1);
                    if (playerOwnedItems.contains(st.getItem())) {
                        drawOwnedPip(g, ix + 13, iy + 13, alpha);
                    }
                    if (hoverGear) {
                        hoverTooltip.interactive = true;
                        hoverTooltip.itemStack = st;
                        if (isCrossLinkable(st)) {
                            drawCrossLinkDot(g, ix + 2, iy + 14, alpha);
                        }
                    }
                }
            }
        }

        // 4. Live anti-stuck guidance box (y: 195..248, full 3-line height)
        int hintBoxY = 195;
        int hintBoxH = 53;
        drawParchmentInsetPanel(g, rx, hintBoxY, rw, hintBoxH, alpha);
        g.text(this.font, Component.literal(com.secretfire.text.Tx.s("secretfire.codex.t505")), rx + 5, hintBoxY + 4, withAlpha(INK_ACCENT, alpha), false);
        drawWrappedTextWithEllipsis(g, buildLiveHintText(), rx + 5, hintBoxY + 15, rw - 10, hintBoxY + hintBoxH - 4, 9, withAlpha(INK_BODY, alpha));

        // 5. Completed action badge at bottom (interactive [HUD'a Sabitle / Takibi Bırak] is handled by CodexHudPinWidget)
        int pinY = PIN_BTN_Y;
        int pinH = PIN_BTN_H;
        if (done) {
            g.fill(rx, pinY, rx + rw, pinY + pinH, withAlpha(0x22236E48, alpha));
            g.outline(rx, pinY, rw, pinH, withAlpha(0x663CB878, alpha));
            String doneLabel = com.secretfire.text.Tx.s("secretfire.codex.t430");
            int lw = this.font.width(doneLabel);
            g.text(this.font, Component.literal(doneLabel), rx + Math.max(4, (rw - lw) / 2), pinY + 5, withAlpha(0xFF1F6642, alpha), false);
        }
    }

    private String buildLiveHintText() {
        if (tyrantDefeated) {
            return com.secretfire.text.Tx.s("secretfire.codex.t506");
        }
        if (mainHearthRekindled && (progressMask & (1 << 15)) != 0) {
            return com.secretfire.text.Tx.s("secretfire.codex.t507");
        }
        if (mainHearthRekindled) {
            return com.secretfire.text.Tx.s("secretfire.codex.t508");
        }
        int disc = discoveredTablets.size();
        if ((progressMask & (1 << 13)) != 0 || ((progressMask & (1 << 9)) != 0)) {
            return com.secretfire.text.Tx.s("secretfire.codex.t509");
        }
        if (disc >= 3) {
            return com.secretfire.text.Tx.s("secretfire.codex.t510");
        }
        if ((progressMask & (1 << 2)) != 0) {
            return com.secretfire.text.Tx.s("secretfire.codex.t511");
        }
        return com.secretfire.text.Tx.s("secretfire.codex.t512");
    }

    private boolean handleQuestTreeClick(double lx, double ly) {
        for (int i = 0; i < questNodes.size(); i++) {
            QuestTreeCatalog.QuestNode n = questNodes.get(i);
            if (isInside(lx, ly, n.x(), n.y(), 20, 20)) {
                if (selectedQuestNodeIndex != i) {
                    pushHistory();
                    selectedQuestNodeIndex = i;
                    saveSessionState();
                    syncHudPinWidgetState();
                    triggerPageMotion(1);
                }
                playClickSound(1.16f);
                return true;
            }
        }
        QuestTreeCatalog.QuestNode node = getSelectedQuestNode();
        return handleQuestGearClick(node, lx, ly);
    }

    private boolean handleQuestGearClick(QuestTreeCatalog.QuestNode node, double lx, double ly) {
        if (node != null) {
            int maxGear = Math.min(5, node.requiredGear().size());
            for (int gIdx = 0; gIdx < maxGear; gIdx++) {
                int ix = RIGHT_PAGE_X + gIdx * 24;
                if (isInside(lx, ly, ix, 173, 18, 18)) {
                    if (tryNavigateToItem(node.requiredGear().get(gIdx))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
