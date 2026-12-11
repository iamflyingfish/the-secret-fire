package com.secretfire.mixin.client.iris;

import com.secretfire.client.ClientCosmicVisionState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks Iris's world rendering pipeline to skip shadow-map generation while the
 * fullscreen cosmic vision hides world geometry.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.IrisRenderingPipeline", remap = false)
public abstract class IrisRenderingPipelineMixin {
    @Inject(method = "renderShadows", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipShadowsDuringCosmicVision(CallbackInfo ci) {
        // Orbital transit hides the world too; rendering its shadow pass was wasted work under Iris.
        if (ClientCosmicVisionState.shouldHideWorld()
                || com.secretfire.client.ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }
}
