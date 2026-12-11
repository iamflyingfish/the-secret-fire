package com.secretfire.mixin.client;

/*? if >= 26.3 {*/
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
/*?}*/
import com.secretfire.client.ClientDeadEarthState;
import com.secretfire.client.compat.IrisCompat;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips vanilla SkyRenderer state extraction and empty GPU RenderPass allocation on Planet 9
 * when vanilla/Sodium renders the custom space dome directly. Preserves full hooks when an
 * Iris shader pack owns the sky pass.
 */
@Mixin(SkyRenderer.class)
public abstract class SkyRendererMixin {

    @Inject(
            method = "extractRenderState(Lnet/minecraft/client/multiplayer/ClientLevel;FLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/state/level/SkyRenderState;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipSkyExtractInDeadEarth(
            ClientLevel level,
            float partialTick,
            Camera camera,
            SkyRenderState state,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth() && !IrisCompat.isShaderPackInUse()) {
            ci.cancel();
        }
    }

    /*? if >= 26.3 {*/
    @Inject(
            method = "render(Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lnet/minecraft/client/renderer/state/level/SkyRenderState;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipSkyRenderInDeadEarth(
            GpuBufferSlice fogUniforms,
            SkyRenderState state,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth() && !IrisCompat.isShaderPackInUse()) {
            ci.cancel();
        }
    }
    /*?}*/
}
