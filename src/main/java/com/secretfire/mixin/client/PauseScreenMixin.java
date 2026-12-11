package com.secretfire.mixin.client;

import com.secretfire.client.SecretFireConfigScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds one quiet corner button to the vanilla pause menu so Secret Fire settings stay one click away in-game.
 * No vanilla button is moved, hidden or restyled.
 */
@Mixin(PauseScreen.class)
public abstract class PauseScreenMixin extends Screen {
    protected PauseScreenMixin() {
        super(Component.empty());
    }

    @Inject(method = "init()V", at = @At("TAIL"))
    private void secretfire$addSettingsShortcut(CallbackInfo ci) {
        int size = 17;
        int x = Math.max(4, this.width - size - 8);
        AbstractButton button = new AbstractButton(x, 8, size, size,
                Component.translatable("screen.secretfire.config.title")) {
            @Override
            public void onPress(InputWithModifiers input) {
                Minecraft mc = minecraft != null ? minecraft : Minecraft.getInstance();
                mc.setScreenAndShow(new SecretFireConfigScreen(PauseScreenMixin.this));
            }

            @Override
            protected void extractContents(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
                boolean hovered = this.isHoveredOrFocused();
                int x0 = this.getX();
                int y0 = this.getY();
                int x1 = x0 + this.getWidth();
                int y1 = y0 + this.getHeight();
                int bg = hovered ? 0xCC121926 : 0x940A0E16;
                int border = hovered ? 0xFFD6A044 : 0x4E6884A6;
                int gearCol = hovered ? 0xFFFFE082 : 0xFFD0DFEE;
                guiGraphics.fill(x0, y0, x1, y1, bg);
                guiGraphics.outline(x0, y0, this.getWidth(), this.getHeight(), border);
                int cx = x0 + 8;
                int cy = y0 + 8;
                guiGraphics.fill(cx - 3, cy - 3, cx + 4, cy + 4, gearCol);
                guiGraphics.fill(cx - 1, cy - 5, cx + 2, cy + 6, gearCol);
                guiGraphics.fill(cx - 5, cy - 1, cx + 6, cy + 2, gearCol);
                guiGraphics.fill(cx - 1, cy - 1, cx + 2, cy + 2, bg);
            }

            @Override
            protected void updateWidgetNarration(NarrationElementOutput output) {
                this.defaultButtonNarrationText(output);
            }
        };
        button.setTooltip(Tooltip.create(Component.translatable("screen.secretfire.config.title")));
        this.addRenderableWidget(button);
    }
}
