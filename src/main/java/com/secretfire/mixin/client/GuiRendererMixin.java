package com.secretfire.mixin.client;

import com.secretfire.client.SecretFirePanorama;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.CubeMap;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Registers and swaps in the custom Planet 9 cubemap panorama when enabled on TitleScreen.
 */
@Mixin(GuiRenderer.class)
public abstract class GuiRendererMixin {
    @Unique
    private final CubeMap secretfire$planet9CubeMap =
            new CubeMap(Identifier.fromNamespaceAndPath("secretfire", "textures/gui/title/background/panorama"));

    @Inject(method = "registerPanoramaTextures", at = @At("TAIL"))
    private void secretfire$registerPlanet9Panorama(TextureManager textureManager, CallbackInfo ci) {
        this.secretfire$planet9CubeMap.registerTextures(textureManager);
    }

    // WrapOperation instead of @Redirect: stays compatible with other mods that touch the panorama call.
    /*? if >= 26.2 {*/
    @WrapOperation(
            method = "render()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/CubeMap;render(FF)V"
            )
    )
    /*?} else {*/
    /*@WrapOperation(
            method = "render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/CubeMap;render(FF)V"
            )
    )
    *//*?}*/
    private void secretfire$renderSelectedPanorama(CubeMap vanillaCubeMap, float xRot, float yRot, Operation<Void> original) {
        if (SecretFirePanorama.isEnabled()) {
            this.secretfire$planet9CubeMap.render(xRot, yRot);
        } else {
            original.call(vanillaCubeMap, xRot, yRot);
        }
    }

    @Inject(method = "close", at = @At("TAIL"))
    private void secretfire$closePlanet9Panorama(CallbackInfo ci) {
        this.secretfire$planet9CubeMap.close();
    }
}
