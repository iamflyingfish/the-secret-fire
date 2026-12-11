package com.secretfire.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.secretfire.network.SubmitFocusTributePayload;
import com.secretfire.world.FocusTributeValidator;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Single-slot "Odak Bedel Penceresi" for Gizli Ateş orbital transitions.
 * Players choose an item manually from their bag/hotbar (armor slots are never exposed or drained);
 * trash items are rejected immediately with Gizli Ateş's warning, while stranded Planet 9 players
 * without any accepted valuable item can use "Can Bedeli Ver (Son Çare)".
 */
public class FocusTributeScreen extends Screen {
    private static final String DEFAULT_PROMPT = "screen.secretfire.focus.prompt";
    private static final String REJECT_TRASH_PROMPT = "screen.secretfire.focus.reject_trash";
    private static final String HEALTH_FALLBACK_NOTE = "screen.secretfire.focus.health_fallback";

    private static final int PANEL_W = 296;
    private static final int PANEL_PAD_X = 20;
    private static final int SLOT_STEP = 18;
    private static final int FOCUS_SLOT_SIZE = 24;
    private static final int BTN_H = 22;
    private static final int BTN_GAP = 10;
    private static final float ENTER_ANIM_MS = 210.0f;

    // Obsidian-and-amber visual tokens (high contrast >= 4.5:1)
    private static final int COL_BACKDROP = 0x8E05070D;
    private static final int COL_PANEL_BG = 0xF510141E;
    private static final int COL_PANEL_INNER = 0xFF161C29;
    private static final int COL_BORDER_OUTER = 0xFF07090F;
    private static final int COL_BORDER_GOLD = 0xFFD6A044;
    private static final int COL_BORDER_MUTED = 0xFF3A4357;
    private static final int COL_BORDER_REJECT = 0xFFD15447;
    private static final int COL_SLOT_BG = 0xFF0D1119;
    private static final int COL_TITLE = 0xFFF4ECDC;
    private static final int COL_BODY = 0xFFC8C2B6;
    private static final int COL_ACCEPTED = 0xFFFFE082;
    private static final int COL_REJECT = 0xFFF28B7D;
    private static final int COL_MUTED = 0xFF8F99AD;

    private final BlockPos gatewayPos;
    private final boolean toPlanet9;
    private final boolean initialHealthFallback;
    private final String basePromptText;
    private final long openedAtNanos;

    private int panelX;
    private int panelY;
    private int panelH;
    private int focusSlotX;
    private int focusSlotY;
    private int bagGridX;
    private int bagGridY;
    private int hotbarGridY;

    private int selectedInvSlot = -1;
    private boolean submitted = false;
    private boolean hasTrashInFocus = false;

    private FocusActionButton confirmBtn;
    private FocusActionButton cancelBtn;
    private HealthSacrificeButton healthFallbackBtn;

    public FocusTributeScreen(
            BlockPos gatewayPos,
            boolean toPlanet9,
            boolean canUseHealthFallback,
            String promptText
    ) {
        super(Component.translatable(toPlanet9
                ? "screen.secretfire.focus.title_to_planet9"
                : "screen.secretfire.focus.title_to_overworld"));
        this.gatewayPos = gatewayPos.immutable();
        this.toPlanet9 = toPlanet9;
        this.initialHealthFallback = canUseHealthFallback;
        this.basePromptText = com.secretfire.text.Tx.resolve((promptText != null && !promptText.isBlank()) ? promptText : DEFAULT_PROMPT);
        this.openedAtNanos = System.nanoTime();
    }

    @Override
    protected void init() {
        super.init();
        computeLayout();
        this.clearWidgets();

        int innerW = PANEL_W - PANEL_PAD_X * 2;
        int btnW = (innerW - BTN_GAP) / 2;
        int mainRowY = Math.min(hotbarGridY + SLOT_STEP + 10, this.height - (toPlanet9 ? (BTN_H + 8) : (BTN_H * 2 + 14)));

        this.confirmBtn = new FocusActionButton(
                panelX + PANEL_PAD_X,
                mainRowY,
                btnW,
                BTN_H,
                Component.translatable("screen.secretfire.tribute.confirm"),
                true,
                this::confirmItemSacrifice
        );
        this.cancelBtn = new FocusActionButton(
                panelX + PANEL_PAD_X + btnW + BTN_GAP,
                mainRowY,
                btnW,
                BTN_H,
                Component.translatable("screen.secretfire.tribute.cancel"),
                false,
                this::cancelAndClose
        );
        this.addRenderableWidget(this.confirmBtn);
        this.addRenderableWidget(this.cancelBtn);

        if (!toPlanet9) {
            this.healthFallbackBtn = new HealthSacrificeButton(
                    panelX + PANEL_PAD_X,
                    mainRowY + BTN_H + 8,
                    innerW,
                    BTN_H,
                    Component.translatable("screen.secretfire.tribute.health_fallback"),
                    this::confirmHealthSacrifice
            );
            this.addRenderableWidget(this.healthFallbackBtn);
        } else {
            this.healthFallbackBtn = null;
        }
        refreshInteractiveState();
    }

    private void computeLayout() {
        int innerW = PANEL_W - PANEL_PAD_X * 2;
        List<FormattedCharSequence> promptLines = this.font.split(
                resolvePromptComponent(getActivePromptText()), innerW - 14);
        int promptBlockH = Math.max(22, promptLines.size() * 11 + 10);

        boolean compact = this.height < 276;
        int headerH = compact ? 30 : 38;
        int focusBlockH = compact ? 34 : 42;
        int invGridH = SLOT_STEP * 3 + 5 + SLOT_STEP;
        int buttonsBlockH = toPlanet9 ? (BTN_H + (compact ? 10 : 16)) : (BTN_H * 2 + (compact ? 20 : 34));
        this.panelH = Math.min(this.height - 8, (compact ? 10 : 18) + headerH + promptBlockH + focusBlockH + invGridH + buttonsBlockH);

        this.panelX = (this.width - PANEL_W) / 2;
        this.panelY = Math.max(4, (this.height - panelH) / 2);

        int afterPromptY = panelY + (compact ? 8 : 14) + headerH + promptBlockH;
        this.focusSlotX = panelX + (PANEL_W - FOCUS_SLOT_SIZE) / 2;
        this.focusSlotY = afterPromptY;

        int gridWidth = SLOT_STEP * 9;
        this.bagGridX = panelX + (PANEL_W - gridWidth) / 2;
        this.bagGridY = focusSlotY + focusBlockH;
        this.hotbarGridY = bagGridY + SLOT_STEP * 3 + 5;
    }

    private String getActivePromptText() {
        return hasTrashInFocus ? REJECT_TRASH_PROMPT : basePromptText;
    }

    /** Prompt strings are translation keys (or already-localized text from the server); resolve either form. */
    private static Component resolvePromptComponent(String raw) {
        if (raw != null && raw.startsWith("screen.secretfire.")) {
            return Component.translatable(raw);
        }
        return Component.literal(raw != null ? raw : "");
    }

    private ItemStack getSelectedStack() {
        if (this.minecraft == null || this.minecraft.player == null || selectedInvSlot < 0) {
            return ItemStack.EMPTY;
        }
        Inventory inv = this.minecraft.player.getInventory();
        if (selectedInvSlot >= FocusTributeValidator.MAIN_INVENTORY_SLOTS || selectedInvSlot >= inv.getContainerSize()) {
            return ItemStack.EMPTY;
        }
        return inv.getItem(selectedInvSlot);
    }

    private boolean canUseHealthFallbackNow() {
        if (toPlanet9 || this.minecraft == null || this.minecraft.player == null) {
            return false;
        }
        return initialHealthFallback || !FocusTributeValidator.hasAnyAcceptedTribute(this.minecraft.player);
    }

    private void refreshInteractiveState() {
        ItemStack placed = getSelectedStack();
        if (placed.isEmpty()) {
            selectedInvSlot = -1;
            hasTrashInFocus = false;
        } else {
            hasTrashInFocus = !FocusTributeValidator.isAcceptedTribute(placed);
        }

        if (this.confirmBtn != null) {
            this.confirmBtn.active = !submitted && !placed.isEmpty() && !hasTrashInFocus;
        }
        if (this.healthFallbackBtn != null) {
            this.healthFallbackBtn.active = !submitted && canUseHealthFallbackNow();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTicks) {
        g.fill(0, 0, this.width, this.height, COL_BACKDROP);
        refreshInteractiveState();

        float elapsedMs = Math.max(0.0f, (System.nanoTime() - openedAtNanos) / 1_000_000.0f);
        float t = Mth.clamp(elapsedMs / ENTER_ANIM_MS, 0.0f, 1.0f);
        float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);

        int px = panelX;
        int py = panelY;

        // Obsidian frame & gold hairline
        g.fill(px - 2, py - 2, px + PANEL_W + 2, py + panelH + 2, COL_BORDER_OUTER);
        g.fill(px, py, px + PANEL_W, py + panelH, COL_PANEL_BG);
        g.outline(px, py, PANEL_W, panelH, COL_BORDER_MUTED);
        int goldSpan = Math.max(12, Math.round((PANEL_W - 28) * ease));
        int goldMid = px + PANEL_W / 2;
        g.fill(goldMid - goldSpan / 2, py, goldMid + goldSpan / 2, py + 1, COL_BORDER_GOLD);

        // Title & destination subtitle
        int cx = px + PANEL_W / 2;
        Component titleComp = Component.translatable(toPlanet9 ? "screen.secretfire.tribute.to_p9" : "screen.secretfire.tribute.to_overworld");
        g.text(this.font, titleComp, cx - this.font.width(titleComp) / 2, py + 12, COL_TITLE, false);
        Component subComp = Component.translatable("screen.secretfire.tribute.subtitle");
        g.text(this.font, subComp, cx - this.font.width(subComp) / 2, py + 24, COL_MUTED, false);

        // Gizli Ateş spoken prompt / rejection warning box
        int innerW = PANEL_W - PANEL_PAD_X * 2;
        int promptX = px + PANEL_PAD_X;
        int promptY = py + 38;
        List<FormattedCharSequence> lines = this.font.split(resolvePromptComponent(getActivePromptText()), innerW - 14);
        int promptBoxH = Math.max(22, lines.size() * 11 + 10);
        g.fill(promptX, promptY, promptX + innerW, promptY + promptBoxH, COL_PANEL_INNER);
        g.outline(promptX, promptY, innerW, promptBoxH, hasTrashInFocus ? COL_BORDER_REJECT : COL_BORDER_MUTED);
        int lineY = promptY + 5;
        int promptTextColor = hasTrashInFocus ? COL_REJECT : COL_BODY;
        for (FormattedCharSequence line : lines) {
            g.text(this.font, line, promptX + 7, lineY, promptTextColor, false);
            lineY += 11;
        }

        // Single center Focus Crucible Slot
        int fX = focusSlotX;
        int fY = focusSlotY;
        boolean hoverFocus = isInside(mouseX, mouseY, fX, fY, FOCUS_SLOT_SIZE, FOCUS_SLOT_SIZE);
        ItemStack placed = getSelectedStack();
        int focusBorder = placed.isEmpty()
                ? (hoverFocus ? COL_BORDER_GOLD : COL_BORDER_MUTED)
                : (hasTrashInFocus ? COL_BORDER_REJECT : COL_BORDER_GOLD);
        g.fill(fX - 1, fY - 1, fX + FOCUS_SLOT_SIZE + 1, fY + FOCUS_SLOT_SIZE + 1, focusBorder);
        g.fill(fX, fY, fX + FOCUS_SLOT_SIZE, fY + FOCUS_SLOT_SIZE, COL_SLOT_BG);

        ItemStack hoveredStack = ItemStack.EMPTY;
        if (!placed.isEmpty()) {
            ItemStack singlePreview = placed.copyWithCount(1);
            g.item(singlePreview, fX + 4, fY + 4);
            if (hoverFocus) {
                hoveredStack = singlePreview;
            }
            Component statusComp = hasTrashInFocus
                    ? Component.translatable("screen.secretfire.tribute.rejected")
                    : Component.translatable("screen.secretfire.tribute.accepted_suffix", singlePreview.getHoverName());
            int statusColor = hasTrashInFocus ? COL_REJECT : COL_ACCEPTED;
            g.text(this.font, statusComp, cx - this.font.width(statusComp) / 2, fY + FOCUS_SLOT_SIZE + 4, statusColor, false);
        } else {
            Component emptyHint = Component.translatable("screen.secretfire.tribute.empty_hint");
            g.text(this.font, emptyHint, cx - this.font.width(emptyHint) / 2, fY + FOCUS_SLOT_SIZE + 4, COL_MUTED, false);
        }

        // Player 9x4 inventory selector grid (slots 9..35 bag, then 0..8 hotbar; never armor slots)
        Inventory inv = (this.minecraft != null && this.minecraft.player != null) ? this.minecraft.player.getInventory() : null;
        if (inv != null) {
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 9; col++) {
                    int invSlot = 9 + row * 9 + col;
                    int sx = bagGridX + col * SLOT_STEP;
                    int sy = bagGridY + row * SLOT_STEP;
                    ItemStack st = renderInvSlot(g, inv, invSlot, sx, sy, mouseX, mouseY);
                    if (!st.isEmpty()) {
                        hoveredStack = st;
                    }
                }
            }
            for (int col = 0; col < 9; col++) {
                int invSlot = col;
                int sx = bagGridX + col * SLOT_STEP;
                int sy = hotbarGridY;
                ItemStack st = renderInvSlot(g, inv, invSlot, sx, sy, mouseX, mouseY);
                if (!st.isEmpty()) {
                    hoveredStack = st;
                }
            }
        }

        super.extractRenderState(g, mouseX, mouseY, partialTicks);

        if (!toPlanet9 && this.healthFallbackBtn != null) {
            Component noteComp = canUseHealthFallbackNow()
                    ? Component.translatable(HEALTH_FALLBACK_NOTE)
                    : Component.translatable("screen.secretfire.tribute.fallback_locked");
            int noteColor = canUseHealthFallbackNow() ? COL_REJECT : COL_MUTED;
            int noteY = this.healthFallbackBtn.getY() + BTN_H + 5;
            g.text(this.font, noteComp, cx - this.font.width(noteComp) / 2, noteY, noteColor, false);
        }

        if (!hoveredStack.isEmpty()) {
            g.setTooltipForNextFrame(this.font, hoveredStack, mouseX, mouseY);
        }
    }

    private ItemStack renderInvSlot(
            GuiGraphicsExtractor g,
            Inventory inv,
            int invSlot,
            int sx,
            int sy,
            int mouseX,
            int mouseY
    ) {
        ItemStack stack = invSlot < inv.getContainerSize() ? inv.getItem(invSlot) : ItemStack.EMPTY;
        boolean selected = invSlot == selectedInvSlot;
        boolean accepted = FocusTributeValidator.isAcceptedTribute(stack);
        boolean hovered = isInside(mouseX, mouseY, sx, sy, 16, 16);

        int bg = selected ? 0xFF282012 : (hovered ? 0xFF1F2738 : COL_SLOT_BG);
        int border = selected
                ? (accepted ? COL_BORDER_GOLD : COL_BORDER_REJECT)
                : (accepted ? 0xFF5D5132 : (hovered ? 0xFF56627A : 0xFF252D3D));
        g.fill(sx, sy, sx + 16, sy + 16, bg);
        g.outline(sx, sy, 16, 16, border);

        if (!stack.isEmpty()) {
            g.item(stack, sx, sy);
            g.itemDecorations(this.font, stack, sx, sy);
            if (hovered) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        if (submitted || event.button() != InputConstants.MOUSE_BUTTON_LEFT || this.minecraft == null || this.minecraft.player == null) {
            return false;
        }
        double mx = event.x();
        double my = event.y();

        if (isInside(mx, my, focusSlotX, focusSlotY, FOCUS_SLOT_SIZE, FOCUS_SLOT_SIZE)) {
            if (selectedInvSlot >= 0) {
                selectedInvSlot = -1;
                playUiClick(0.92f);
                refreshInteractiveState();
                return true;
            }
            return false;
        }

        int clickedSlot = hitTestInventorySlot(mx, my);
        if (clickedSlot >= 0) {
            Inventory inv = this.minecraft.player.getInventory();
            ItemStack st = inv.getItem(clickedSlot);
            if (st.isEmpty()) {
                selectedInvSlot = -1;
                playUiClick(0.88f);
            } else if (clickedSlot == selectedInvSlot) {
                selectedInvSlot = -1;
                playUiClick(0.92f);
            } else {
                selectedInvSlot = clickedSlot;
                playUiClick(FocusTributeValidator.isAcceptedTribute(st) ? 1.16f : 0.72f);
            }
            refreshInteractiveState();
            return true;
        }
        return false;
    }

    private int hitTestInventorySlot(double mx, double my) {
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int sx = bagGridX + col * SLOT_STEP;
                int sy = bagGridY + row * SLOT_STEP;
                if (isInside(mx, my, sx, sy, 16, 16)) {
                    return 9 + row * 9 + col;
                }
            }
        }
        for (int col = 0; col < 9; col++) {
            int sx = bagGridX + col * SLOT_STEP;
            int sy = hotbarGridY;
            if (isInside(mx, my, sx, sy, 16, 16)) {
                return col;
            }
        }
        return -1;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) {
            cancelAndClose();
            return true;
        }
        if ((key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER)
                && this.confirmBtn != null && this.confirmBtn.active) {
            confirmItemSacrifice();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void confirmItemSacrifice() {
        ItemStack placed = getSelectedStack();
        if (submitted || placed.isEmpty() || !FocusTributeValidator.isAcceptedTribute(placed)) {
            return;
        }
        if (this.minecraft != null && this.minecraft.getConnection() != null) {
            submitted = true;
            Identifier itemId = BuiltInRegistries.ITEM.getKey(placed.getItem());
            com.secretfire.client.ClientNet.send(new SubmitFocusTributePayload(
                    gatewayPos,
                    SubmitFocusTributePayload.MODE_ITEM_SACRIFICE,
                    selectedInvSlot,
                    itemId
            ));
        }
        this.onClose();
    }

    private void confirmHealthSacrifice() {
        if (submitted || !canUseHealthFallbackNow()) {
            return;
        }
        if (this.minecraft != null && this.minecraft.getConnection() != null) {
            submitted = true;
            com.secretfire.client.ClientNet.send(new SubmitFocusTributePayload(
                    gatewayPos,
                    SubmitFocusTributePayload.MODE_HEALTH_SACRIFICE,
                    -1,
                    Identifier.withDefaultNamespace("air")
            ));
        }
        this.onClose();
    }

    private void cancelAndClose() {
        this.onClose();
    }

    private void playUiClick(float pitch) {
        if (this.minecraft != null) {
            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, pitch));
        }
    }

    private static boolean isInside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private final class FocusActionButton extends AbstractWidget {
        private final boolean primary;
        private final Runnable onPress;

        FocusActionButton(int x, int y, int w, int h, Component message, boolean primary, Runnable onPress) {
            super(x, y, w, h, message);
            this.primary = primary;
            this.onPress = onPress;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTicks) {
            boolean hovered = this.active && this.isHovered();
            int bg;
            int border;
            int textCol;
            if (!this.active) {
                bg = 0xFF141822;
                border = 0xFF283040;
                textCol = 0xFF697284;
            } else if (primary) {
                bg = hovered ? 0xFF533915 : 0xFF39270F;
                border = hovered ? 0xFFF2C15A : COL_BORDER_GOLD;
                textCol = 0xFFFFF4D6;
            } else {
                bg = hovered ? 0xFF232B3D : 0xFF181E2B;
                border = hovered ? 0xFF7B89A6 : COL_BORDER_MUTED;
                textCol = hovered ? 0xFFF0F3F8 : 0xFFD2D8E4;
            }
            g.fill(getX(), getY(), getX() + width, getY() + height, bg);
            g.outline(getX(), getY(), width, height, border);
            if (primary && this.active) {
                g.fill(getX() + 1, getY() + 1, getX() + width - 1, getY() + 2, hovered ? 0x80FFE082 : 0x44FFE082);
            }
            Component msg = getMessage();
            g.text(font, msg, getX() + (width - font.width(msg)) / 2, getY() + (height - 8) / 2, textCol, false);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            if (this.active && onPress != null) {
                onPress.run();
            }
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
            soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, primary ? 1.12f : 0.94f));
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private final class HealthSacrificeButton extends AbstractWidget {
        private final Runnable onPress;

        HealthSacrificeButton(int x, int y, int w, int h, Component message, Runnable onPress) {
            super(x, y, w, h, message);
            this.onPress = onPress;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTicks) {
            boolean hovered = this.active && this.isHovered();
            int bg = !this.active ? 0xFF141822 : (hovered ? 0xFF511B19 : 0xFF361414);
            int border = !this.active ? 0xFF283040 : (hovered ? 0xFFEA7265 : 0xFFB24940);
            int textCol = !this.active ? 0xFF697284 : (hovered ? 0xFFFFECEA : 0xFFF3C6C0);
            g.fill(getX(), getY(), getX() + width, getY() + height, bg);
            g.outline(getX(), getY(), width, height, border);
            Component msg = getMessage();
            g.text(font, msg, getX() + (width - font.width(msg)) / 2, getY() + (height - 8) / 2, textCol, false);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            if (this.active && onPress != null) {
                onPress.run();
            }
        }

        @Override
        public void playDownSound(SoundManager soundManager) {
            soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 0.84f));
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
