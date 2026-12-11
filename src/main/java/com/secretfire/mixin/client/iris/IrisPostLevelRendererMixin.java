package com.secretfire.mixin.client.iris;

import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.secretfire.client.SecretFireClient;
import com.secretfire.client.compat.IrisCompat;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/*? if >= 26.3 {*/
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
/*?} else {*/
/*import com.mojang.blaze3d.buffers.GpuBufferSlice;
import net.minecraft.client.DeltaTracker;
*//*?}*/

/**
 * Runs custom non-mapped GLSL world overlays and fullscreen visions strictly after Iris's
 * {@code finalizeLevelRendering()} (and after ImmediateState.isRenderingLevel resets to false),
 * protecting them from being erased by FinalPassRenderer or blurred/distorted by pack DOF/TAA.
 */
@Mixin(value = LevelRenderer.class, priority = 1200)
public abstract class IrisPostLevelRendererMixin {
    /*? if >= 26.3 {*/
    @Inject(method = "render", at = @At("RETURN"), require = 0)
    private void secretfire$renderPostIrisEffects(
            GraphicsResourceAllocator graphicsResourceAllocator,
            boolean renderBlockOutline,
            CameraRenderState cameraRenderState,
            GpuBufferSlice gpuBufferSlice,
            Vector4f vector4f,
            boolean b1,
            boolean b2,
            CallbackInfo ci
    ) {
        if (IrisCompat.isShaderPackInUse()) {
            SecretFireClient.onPostIrisLevelRender(cameraRenderState);
        }
    }
    /*?} elif >= 26.2 {*/
    /*@Inject(method = "render", at = @At("RETURN"), require = 0)
    private void secretfire$renderPostIrisEffects(
            GraphicsResourceAllocator graphicsResourceAllocator,
            DeltaTracker deltaTracker,
            boolean renderBlockOutline,
            CameraRenderState cameraRenderState,
            Matrix4fc modelView,
            GpuBufferSlice gpuBufferSlice,
            Vector4f vector4f,
            boolean b1,
            CallbackInfo ci
    ) {
        if (IrisCompat.isShaderPackInUse()) {
            SecretFireClient.onPostIrisLevelRender(cameraRenderState);
        }
    }
    *//*?} else {*/
    /*@Inject(method = "renderLevel", at = @At("RETURN"), require = 0)
    private void secretfire$renderPostIrisEffects(
            GraphicsResourceAllocator graphicsResourceAllocator,
            DeltaTracker deltaTracker,
            boolean renderBlockOutline,
            CameraRenderState cameraRenderState,
            Matrix4fc modelView,
            GpuBufferSlice gpuBufferSlice,
            Vector4f vector4f,
            boolean b1,
            net.minecraft.client.renderer.chunk.ChunkSectionsToRender chunks,
            CallbackInfo ci
    ) {
        if (IrisCompat.isShaderPackInUse()) {
            SecretFireClient.onPostIrisLevelRender(cameraRenderState);
        }
    }
    *//*?}*/
}
