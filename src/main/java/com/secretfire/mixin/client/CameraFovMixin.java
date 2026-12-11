package com.secretfire.mixin.client;

import com.secretfire.client.ClientCameraFocus;
import com.secretfire.client.ClientCosmicVisionState;
import com.secretfire.client.ClientOrbitalTransitState;
import com.secretfire.client.ClientScreenShake;
import com.secretfire.client.ClientTranceState;
import com.secretfire.client.CombatFeelManager;
import com.secretfire.client.OpeningMeteorRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Smoothly glides the camera toward the Secret Fire core (0.56s quintic ease-out) while applying
 * trauma-based shake, impact FOV punches, trance breathing, and Cosmic Vision warp.
 */
@Mixin(Camera.class)
public abstract class CameraFovMixin {
    @Unique
    private static final long SECRETFIRE_START_NANOS = System.nanoTime();

    @Shadow
    public abstract Vec3 position();

    @Shadow
    public abstract float yRot();

    @Shadow
    public abstract float xRot();

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Shadow
    public abstract Quaternionf rotation();

    @Inject(method = "isDetached", at = @At("RETURN"), cancellable = true)
    private void secretfire$detachCameraDuringOrbitalTransit(CallbackInfoReturnable<Boolean> cir) {
        if (ClientOrbitalTransitState.isActive()) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getCameraEntityPartialTicks", at = @At("RETURN"), cancellable = true, require = 0)
    private void secretfire$applyHitstopCameraPartialTick(
            DeltaTracker deltaTracker,
            CallbackInfoReturnable<Float> cir
    ) {
        if (ClientCosmicVisionState.isActive()) {
            return;
        }
        float raw = cir.getReturnValue();
        float adjusted = CombatFeelManager.adjustPartialTick(raw);
        if (adjusted != raw) {
            cir.setReturnValue(adjusted);
        }
    }

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void secretfire$applySmoothCommunionFocus(float partialTick, CallbackInfo ci) {
        float yaw = this.yRot();
        float pitch = this.xRot();
        boolean changed = false;

        if (!ClientCosmicVisionState.isActive() && ClientOrbitalTransitState.isActive()) {
            double[] camXyz = new double[3];
            float[] camYp = new float[2];
            if (ClientOrbitalTransitState.computeCameraPose(this.position(), camXyz, camYp)) {
                this.setPosition(camXyz[0], camXyz[1], camXyz[2]);
                yaw = camYp[0];
                pitch = camYp[1];
                changed = true;
            }
        } else if (!ClientCosmicVisionState.isActive() && OpeningMeteorRenderer.isCinematicCameraLocked()) {
            float[] cinematicRot = OpeningMeteorRenderer.computeCinematicRotation(this.position(), yaw, pitch);
            if (cinematicRot != null) {
                yaw = cinematicRot[0];
                pitch = cinematicRot[1];
                changed = true;
            }
        } else {
            ClientCameraFocus.RotationResult result = ClientCameraFocus.computeInterpolatedRotation(
                    this.position(),
                    yaw,
                    pitch
            );
            if (result != null) {
                yaw = result.yaw();
                pitch = result.pitch();
                changed = true;
            }
        }

        if (!ClientCosmicVisionState.isActive()) {
            float[] shake = ClientScreenShake.sampleAndDecay();
            if (shake != null) {
                yaw += shake[0];
                pitch = Math.max(-89.5f, Math.min(89.5f, pitch + shake[1]));
                changed = true;
            }
        }

        float roll = ClientCosmicVisionState.isActive() ? 0.0f : ClientScreenShake.sampleRollDeg();
        if (changed || Math.abs(roll) > 0.005f) {
            this.setRotation(yaw, pitch);
            if (Math.abs(roll) > 0.005f) {
                this.rotation().rotateZ((float) Math.toRadians(roll));
            }
        }
    }

    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void secretfire$applySmoothTranceFovZoom(
            float partialTick,
            CallbackInfoReturnable<Float> cir
    ) {
        if (ClientCosmicVisionState.isActive()) {
            float warpDelta = ClientCosmicVisionState.getFovWarpDelta();
            if (Math.abs(warpDelta) > 0.01f) {
                float warped = Math.max(30.0f, Math.min(115.0f, cir.getReturnValue() + warpDelta));
                cir.setReturnValue(warped);
            }
            return;
        }
        float intensity = ClientTranceState.advanceFrame();
        float smoothTrance = intensity * intensity * (3.0f - 2.0f * intensity);
        float tSec = (System.nanoTime() - SECRETFIRE_START_NANOS) / 1_000_000_000.0f;
        float tranceBreath = smoothTrance > 0.001f ? Mth.sin(tSec * 1.9f) * 0.42f * smoothTrance : 0.0f;
        float thermalSettle = OpeningMeteorRenderer.getPostImpactThermalGlow() * Mth.sin(tSec * 2.6f) * 0.48f;
        float fovKick = ClientScreenShake.sampleFovKick();
        float meteorFov = OpeningMeteorRenderer.getMeteorFovDelta();
        float orbitalFov = ClientOrbitalTransitState.getFovDelta();
        float totalDelta = (-12.0f * smoothTrance) + tranceBreath + thermalSettle + fovKick + meteorFov + orbitalFov;
        if (Math.abs(totalDelta) <= 0.005f) {
            return;
        }
        float adjusted = Math.max(20.0f, Math.min(115.0f, cir.getReturnValue() + totalDelta));
        cir.setReturnValue(adjusted);
    }
}
