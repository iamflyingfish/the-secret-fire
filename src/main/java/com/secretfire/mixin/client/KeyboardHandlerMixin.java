package com.secretfire.mixin.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.secretfire.client.ClientCommunionState;
import com.secretfire.client.ClientCosmicVisionState;
import com.secretfire.client.ClientOrbitalTransitState;
import com.secretfire.client.gfx.GfxBridge;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts hotbar number keys 1-6 (and 7 when Ember Bearer option is unlocked) during an active
 * HUD Communion session so they trigger Secret Fire dialogue options instead of switching hotbar slots.
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void secretfire$handleHudCommunionKeys(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (this.minecraft != null && GfxBridge.currentScreen(this.minecraft) == null) {
            if (action == InputConstants.PRESS
                    && event.key() == InputConstants.KEY_X
                    && com.secretfire.client.OpeningMeteorRenderer.canUnlockCameraByPlayer()) {
                com.secretfire.client.OpeningMeteorRenderer.unlockCameraByPlayer();
                ci.cancel();
                return;
            }
            if (action == InputConstants.PRESS
                    && event.key() == InputConstants.KEY_SPACE
                    && ClientOrbitalTransitState.canFastLand()) {
                ClientOrbitalTransitState.requestFastLand();
                ci.cancel();
                return;
            }
        }
        if (ClientOrbitalTransitState.isActive()
                && this.minecraft != null
                && this.minecraft.options.keyTogglePerspective.matches(event)) {
            ci.cancel();
            return;
        }
        if (ClientCosmicVisionState.isActive() && GfxBridge.currentScreen(this.minecraft) == null) {
            int key = event.key();
            if (key == InputConstants.KEY_ESCAPE) {
                if (action == InputConstants.PRESS) {
                    ClientCosmicVisionState.cancelByEsc();
                }
                ci.cancel();
                return;
            }
            if (key == InputConstants.KEY_SPACE) {
                if (action == InputConstants.PRESS) {
                    ClientCosmicVisionState.fastCompleteCurrentLine();
                }
                ci.cancel();
                return;
            }
            if (key == InputConstants.KEY_TAB) {
                if (action == InputConstants.PRESS) {
                    ClientCosmicVisionState.toggleCursor();
                }
                ci.cancel();
                return;
            }
            if (key == InputConstants.KEY_1 || key == InputConstants.KEY_2 || key == InputConstants.KEY_3) {
                if (action == InputConstants.PRESS) {
                    int choice = key == InputConstants.KEY_1 ? 1 : (key == InputConstants.KEY_2 ? 2 : 3);
                    ClientCosmicVisionState.chooseVow(choice);
                }
                ci.cancel();
                return;
            }
            return;
        }
        if (!ClientCommunionState.isActive() || GfxBridge.currentScreen(this.minecraft) != null) {
            return;
        }
        int key = event.key();
        if (key == InputConstants.KEY_SPACE && !ClientCommunionState.isReplyFullyTyped()) {
            if (action == InputConstants.PRESS) {
                ClientCommunionState.fastCompleteReply();
            }
            ci.cancel();
            return;
        }
        if (key == InputConstants.KEY_TAB) {
            // Suppress multiplayer player list overlay while TAB unlocks HUD cursor
            ClientCommunionState.setCursorUnlocked(this.minecraft, action != 0);
            ci.cancel();
            return;
        }
        int option;
        if (key == InputConstants.KEY_1) {
            option = 1;
        } else if (key == InputConstants.KEY_2) {
            option = 2;
        } else if (key == InputConstants.KEY_3) {
            option = 3;
        } else if (key == InputConstants.KEY_4) {
            option = 4;
        } else if (key == InputConstants.KEY_5) {
            option = 5;
        } else if (key == InputConstants.KEY_6) {
            option = 6;
        } else if (key == InputConstants.KEY_7 && ClientCommunionState.getOptionCount() >= 7) {
            option = 7;
        } else {
            return;
        }
        if (action == InputConstants.PRESS) {
            ClientCommunionState.triggerOption(option);
        }
        ci.cancel();
    }
}
