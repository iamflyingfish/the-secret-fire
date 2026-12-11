package com.secretfire.mixin.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import com.secretfire.client.ClientCameraFocus;
import com.secretfire.client.ClientCommunionState;
import com.secretfire.client.ClientCosmicVisionState;
import com.secretfire.client.ClientOrbitalTransitState;
import com.secretfire.client.OpeningMeteorRenderer;
import com.secretfire.client.gfx.GfxBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Unlocks initial Communion camera focus as soon as the player moves the mouse,
 * and allows left-clicking HUD dialogue options when ALT frees the cursor.
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private double accumulatedDX;

    @Shadow
    private double accumulatedDY;

    @Shadow
    public abstract double xpos();

    @Shadow
    public abstract double ypos();

    @Shadow
    public abstract boolean isMouseGrabbed();

    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void secretfire$unlockFocusOnMouseMove(double movementTime, CallbackInfo ci) {
        if (ClientCosmicVisionState.isActive()) {
            ClientCosmicVisionState.onMouseDelta(this.accumulatedDX, this.accumulatedDY);
            this.accumulatedDX = 0.0;
            this.accumulatedDY = 0.0;
            ci.cancel();
            return;
        }
        if (OpeningMeteorRenderer.isCinematicCameraLocked() || ClientOrbitalTransitState.isActive()) {
            this.accumulatedDX = 0.0;
            this.accumulatedDY = 0.0;
            ci.cancel();
            return;
        }
        if (this.isMouseGrabbed() && ClientCameraFocus.isFocusing()
                && (Math.abs(this.accumulatedDX) > 0.01 || Math.abs(this.accumulatedDY) > 0.01)) {
            ClientCameraFocus.unlockOnMouseMove();
        }
    }

    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void secretfire$clickHudDialogueWhenCursorUnlocked(
            long window,
            MouseButtonInfo button,
            int action,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.isActive() && GfxBridge.currentScreen(this.minecraft) == null) {
            if (button.button() == InputConstants.MOUSE_BUTTON_LEFT && action == InputConstants.PRESS) {
                Window win = this.minecraft.getWindow();
                double guiX = ClientCommunionState.toGuiX(win, this.xpos());
                double guiY = ClientCommunionState.toGuiY(win, this.ypos());
                int hit = ClientCosmicVisionState.hitTestOption(guiX, guiY);
                if (hit >= 1) {
                    ClientCosmicVisionState.chooseVow(hit);
                } else if (!ClientCosmicVisionState.isChoicesVisible()) {
                    ClientCosmicVisionState.fastCompleteCurrentLine();
                }
            }
            ci.cancel();
            return;
        }
        if (!ClientCommunionState.isActive() || GfxBridge.currentScreen(this.minecraft) != null) {
            return;
        }
        if (!ClientCommunionState.isCursorUnlocked()) {
            if (button.button() == InputConstants.MOUSE_BUTTON_LEFT && !ClientCommunionState.isReplyFullyTyped()) {
                if (action == InputConstants.PRESS) {
                    ClientCommunionState.fastCompleteReply();
                }
                ci.cancel();
            }
            return;
        }
        if (button.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (action == InputConstants.PRESS) {
                Window win = this.minecraft.getWindow();
                double guiX = ClientCommunionState.toGuiX(win, this.xpos());
                double guiY = ClientCommunionState.toGuiY(win, this.ypos());
                int hit = ClientCommunionState.hitTestOption(guiX, guiY, win.getGuiScaledWidth(), win.getGuiScaledHeight());
                if (hit >= 0) {
                    ClientCommunionState.triggerOption(hit + 1);
                } else if (!ClientCommunionState.isReplyFullyTyped()) {
                    ClientCommunionState.fastCompleteReply();
                }
            }
            // Prevent vanilla from re-grabbing cursor or attacking while TAB cursor is active
            ci.cancel();
        }
    }
}
