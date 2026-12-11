package com.secretfire.mixin.client;

import com.secretfire.client.ClientOrbitalTransitState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Suppresses Minecraft's LevelLoadingScreen during the seamless GTA-style orbital transit
 * so dimension swaps happen silently behind the 3D deep-space flight.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftOrbitalMixin {

    @Inject(method = "setScreenAndShow", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$hideLoadingScreenDuringOrbitalTransit(Screen screen, CallbackInfo ci) {
        if (ClientOrbitalTransitState.isActive() && screen instanceof LevelLoadingScreen) {
            ci.cancel();
        }
    }
}
