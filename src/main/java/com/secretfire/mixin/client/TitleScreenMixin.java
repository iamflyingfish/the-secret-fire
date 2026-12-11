package com.secretfire.mixin.client;

import com.secretfire.client.SecretFirePanorama;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Enhances TitleScreen with:
 * - Planet 9 drifting foreground ash/frost specks above the cubemap panorama
 * - Quiet deep-space cryogenic wind ambience lifecycle
 * - A restrained matte top-right corner toggle between Planet 9 and Vanilla panoramas
 */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin extends Screen {
    @Unique
    private AbstractButton secretfire$panoramaToggleBtn;
    @Unique
    private AbstractButton secretfire$configBtn;

    protected TitleScreenMixin() {
        super(Component.empty());
    }

    @Inject(method = "init()V", at = @At("TAIL"))
    private void secretfire$addPanoramaToggle(CallbackInfo ci) {
        Component initialLabel = secretfire$label();
        int btnW = Math.max(114, this.font.width(initialLabel) + 16);
        if (this.width < 400) {
            // Narrow windows or large GUI scales: keep the corner bar compact so it never meets the logo.
            btnW = Math.min(btnW, 88);
        }
        int btnH = 17;
        int bx = Math.max(8, this.width - btnW - 8);
        int by = 8;
        this.secretfire$panoramaToggleBtn = new AbstractButton(bx, by, btnW, btnH, initialLabel) {
            @Override
            public void onPress(InputWithModifiers input) {
                SecretFirePanorama.toggle(minecraft != null ? minecraft : Minecraft.getInstance());
                Component next = secretfire$label();
                this.setMessage(next);
                int nextW = Math.max(114, TitleScreenMixin.this.font.width(next) + 16);
                if (TitleScreenMixin.this.width < 400) {
                    nextW = Math.min(nextW, 88); // same narrow-window cap as init, or a toggle overlapped the logo
                }
                this.setWidth(nextW);
                int nextBx = Math.max(8, TitleScreenMixin.this.width - nextW - 8);
                this.setX(nextBx);
                if (secretfire$configBtn != null) {
                    secretfire$configBtn.setX(Math.max(8, nextBx - 21));
                }
            }

            @Override
            protected void extractContents(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
                boolean hovered = this.isHoveredOrFocused();
                int x0 = this.getX();
                int y0 = this.getY();
                int x1 = x0 + this.getWidth();
                int y1 = y0 + this.getHeight();
                int bg = hovered ? 0xCC121926 : 0x940A0E16;
                int border = hovered ? 0x8A98C4EE : 0x4E6884A6;
                int textCol = hovered ? 0xFFF0F6FF : 0xFFD0DFEE;

                guiGraphics.fill(x0, y0, x1, y1, bg);
                guiGraphics.fill(x0, y0, x1, y0 + 1, border);
                guiGraphics.fill(x0, y1 - 1, x1, y1, border);
                guiGraphics.fill(x0, y0 + 1, x0 + 1, y1 - 1, border);
                guiGraphics.fill(x1 - 1, y0 + 1, x1, y1 - 1, border);
                guiGraphics.fill(x0, y0, x1, y0 + 1, hovered ? 0xFFD6A044 : border);

                Font font = Minecraft.getInstance().font;
                String shown = font.plainSubstrByWidth(this.getMessage().getString(), this.getWidth() - 8);
                Component shownComp = Component.literal(shown);
                int textW = font.width(shownComp);
                int tx = x0 + (this.getWidth() - textW) / 2;
                int ty = y0 + (this.getHeight() - 8) / 2;
                guiGraphics.text(font, shownComp, tx, ty, textCol, false);
            }

            @Override
            protected void updateWidgetNarration(NarrationElementOutput output) {
                this.defaultButtonNarrationText(output);
            }
        };
        this.secretfire$panoramaToggleBtn.setTooltip(
                net.minecraft.client.gui.components.Tooltip.create(
                        Component.translatable("menu.secretfire.panorama.tooltip")));
        this.addRenderableWidget(this.secretfire$panoramaToggleBtn);

        int cfgX = Math.max(8, bx - 21);
        this.secretfire$configBtn = new AbstractButton(cfgX, by, 17, btnH, Component.translatable("screen.secretfire.config.title")) {
            @Override
            public void onPress(InputWithModifiers input) {
                Minecraft mc = minecraft != null ? minecraft : Minecraft.getInstance();
                mc.setScreenAndShow(new com.secretfire.client.SecretFireConfigScreen(TitleScreenMixin.this));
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
        this.secretfire$configBtn.setTooltip(
                net.minecraft.client.gui.components.Tooltip.create(
                        Component.translatable("screen.secretfire.config.title")));
        this.addRenderableWidget(this.secretfire$configBtn);
    }

    @Inject(
            method = "extractRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"
            )
    )
    private void secretfire$renderForegroundSpecks(
            GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci
    ) {
        SecretFirePanorama.renderForegroundSpecks(guiGraphics, this.width, this.height);
    }

    @Inject(method = "tick()V", at = @At("TAIL"))
    private void secretfire$tickPanoramaAmbience(CallbackInfo ci) {
        SecretFirePanorama.tickClient(this.minecraft != null ? this.minecraft : Minecraft.getInstance());
    }

    @Inject(method = "removed()V", at = @At("HEAD"))
    private void secretfire$stopPanoramaAmbience(CallbackInfo ci) {
        SecretFirePanorama.stopMenuAmbient(this.minecraft != null ? this.minecraft : Minecraft.getInstance());
    }

    @Unique
    private static Component secretfire$label() {
        return SecretFirePanorama.isEnabled()
                ? Component.translatable("menu.secretfire.panorama.planet9")
                : Component.translatable("menu.secretfire.panorama.vanilla");
    }
}
