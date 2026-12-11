package com.secretfire.mixin.client;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.pipeline.RenderTarget;
/*? if >= 26.3 {*/
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
/*?} else {*/
/*import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.secretfire.client.ClientDeadEarthState;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.DeltaTracker;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
*//*?}*/
/*? if 26.2 {*/
/*import com.mojang.blaze3d.resource.ResourceHandle;
import com.secretfire.client.SecretFireSpaceDomeRenderer;
*//*?}*/
/*? if < 26.2 {*/
/*import net.minecraft.client.renderer.culling.Frustum;
*//*?}*/
import com.secretfire.client.ClientCosmicVisionState;
import com.secretfire.client.ClientOrbitalTransitState;
import com.secretfire.client.SecretFireClient;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.gfx.GfxBridge;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Eliminates world block, entity, weather, cloud, and vanilla sky render overhead while Cosmic Vision
 * is active (Scenes 1-4 and early Scene 5), and dispatches Iris-compatible atmospheric/meteor
 * rendering directly inside executeClassicTransparency right after translucent features.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Shadow
    private LevelRenderState levelRenderState;

    @Inject(method = "addSkyPass", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipSkyPassDuringVision(
            FrameGraphBuilder frameGraphBuilder,
            CameraRenderState cameraRenderState,
            GpuBufferSlice fogBuffer,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()
                /*? if < 26.3 {*/
                /*|| (ClientDeadEarthState.isInDeadEarth() && !IrisCompat.isShaderPackInUse())*/
                /*?}*/
        ) {
            ci.cancel();
        }
    }

    /*? if >= 26.3 {*/
    @Inject(method = "executeSolid", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipSolidDuringVision(
            ChunkSectionsToRender sections,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            RenderPass renderPass,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }

    @Inject(method = "executeClassicTransparency", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipClassicTransparencyDuringVision(
            ChunkSectionsToRender sections,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            RenderPass renderPass,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }

    @Inject(method = "prepareTranslucents", at = @At("HEAD"), require = 0)
    private void secretfire$prepareTranslucentsForIris(CallbackInfo ci) {
        if (!IrisCompat.isShaderPackInUse() || ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            return;
        }
        CameraRenderState cameraState = this.levelRenderState != null ? this.levelRenderState.cameraRenderState : null;
        if (cameraState != null) {
            SecretFireClient.onIrisPrepareTranslucents(cameraState);
        }
    }

    @Inject(
            method = "executeClassicTransparency",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeTranslucent(Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
                    shift = At.Shift.AFTER
            ),
            require = 0
    )
    private void secretfire$afterTranslucentFeaturesForIris(
            ChunkSectionsToRender sections,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            RenderPass renderPass,
            CallbackInfo ci
    ) {
        if (!IrisCompat.isShaderPackInUse() || ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            return;
        }
        CameraRenderState cameraState = this.levelRenderState != null ? this.levelRenderState.cameraRenderState : null;
        if (cameraState != null) {
            SecretFireClient.onIrisAfterTranslucentFeatures(GfxBridge.wrapPass(renderPass), cameraState);
        }
    }

    @Inject(method = "executeOit", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipOitDuringVision(
            ChunkSectionsToRender sections,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }

    @Inject(method = "executeOutline", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipOutlineDuringVision(
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }

    @Inject(method = "executeSeeThrough", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipSeeThroughDuringVision(
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            RenderTarget renderTarget,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }

    @Inject(method = "executeAlwaysOnTop", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipAlwaysOnTopDuringVision(
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            RenderTarget renderTarget,
            boolean separateDepth,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }
    /*?} else {*/
    /*@Inject(method = "addCloudsPass", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipCloudsPassDuringVision(
            FrameGraphBuilder frameGraphBuilder,
            CloudStatus cloudStatus,
            Vec3 cameraPos,
            long seed,
            float partialTicks,
            int cloudColor,
            float cloudHeight,
            int cloudDistance,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }

    @Inject(method = "addWeatherPass", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipWeatherPassDuringVision(
            FrameGraphBuilder frameGraphBuilder,
            GpuBufferSlice fogBuffer,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }
    *//*?}*/
    /*? if 26.2 {*/
    /*@Inject(method = "addMainPass", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipMainPassDuringVision(
            FrameGraphBuilder frameGraphBuilder,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            GpuBufferSlice fogBuffer,
            LevelRenderState levelRenderState,
            ProfilerFiller profiler,
            ChunkSectionsToRender sections,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }

    @Inject(method = "render", at = @At("RETURN"), require = 0)
    private void secretfire$renderHiddenWorldFallback(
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
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            SecretFireClient.onSkippedMainPassRender();
        }
    }

    @Inject(method = "addAlwaysOnTopPass", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipAlwaysOnTopDuringVision(
            FrameGraphBuilder frameGraphBuilder,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            GpuBufferSlice fogBuffer,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }

    @Inject(method = "lambda$addMainPass$0", at = @At("HEAD"), require = 0)
    private void secretfire$beforeMainPassDeadEarthSky(
            GpuBufferSlice fogBuffer,
            LevelRenderState levelRenderState,
            ProfilerFiller profiler,
            ChunkSectionsToRender sections,
            ResourceHandle<?> outlineHandle,
            FeatureRenderDispatcher.PreparedFrame preparedFrame,
            ResourceHandle<?> mainHandle,
            ResourceHandle<?> translucentHandle,
            ResourceHandle<?> itemEntityHandle,
            ResourceHandle<?> particlesHandle,
            CallbackInfo ci
    ) {
        if (!ClientCosmicVisionState.shouldHideWorld() && !ClientOrbitalTransitState.shouldHideWorld()) {
            SecretFireSpaceDomeRenderer.onBeforeMainPass(levelRenderState);
        }
    }
    *//*?} elif < 26.2 {*/
    /*@Inject(method = "addMainPass", at = @At("HEAD"), cancellable = true, require = 0)
    private void secretfire$skipMainPassDuringVision(
            FrameGraphBuilder frameGraphBuilder,
            Frustum frustum,
            Matrix4fc modelView,
            GpuBufferSlice fogBuffer,
            boolean renderBlockOutline,
            LevelRenderState levelRenderState,
            DeltaTracker deltaTracker,
            ProfilerFiller profiler,
            ChunkSectionsToRender sections,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderLevel", at = @At("RETURN"), require = 0)
    private void secretfire$renderHiddenWorldFallback(
            GraphicsResourceAllocator graphicsResourceAllocator,
            DeltaTracker deltaTracker,
            boolean renderBlockOutline,
            CameraRenderState cameraRenderState,
            Matrix4fc modelView,
            GpuBufferSlice gpuBufferSlice,
            Vector4f vector4f,
            boolean b1,
            ChunkSectionsToRender chunks,
            CallbackInfo ci
    ) {
        if (ClientCosmicVisionState.shouldHideWorld() || ClientOrbitalTransitState.shouldHideWorld()) {
            SecretFireClient.onSkippedMainPassRender();
        }
    }
    *//*?}*/
}
