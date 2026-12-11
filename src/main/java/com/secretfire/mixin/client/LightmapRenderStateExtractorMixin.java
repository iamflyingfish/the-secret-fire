package com.secretfire.mixin.client;

import com.secretfire.client.ClientDeadEarthState;
import com.secretfire.client.ClientTranceState;
import com.secretfire.client.OpeningMeteorRenderer;
import com.secretfire.client.SecretFireWorldVisuals;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.util.Mth;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Softly dims skylight during the Secret Fire trance, Opening Meteor atmospheric approach,
 * and Wrath Trial without compounding between ticks or strobing.
 */
@Mixin(LightmapRenderStateExtractor.class)
public abstract class LightmapRenderStateExtractorMixin {
    @Shadow
    private boolean needsUpdate;

    @Unique
    private boolean secretfire$vanillaUpdated = false;

    @Unique
    private float secretfire$baseSkyFactor = 1.0f;

    @Unique
    private boolean secretfire$wasModulating = false;

    @Unique
    private boolean secretfire$wasDeadEarth = false;

    @Unique
    private float secretfire$lastAppliedFactor = 1.0f;

    @Unique
    private float secretfire$lastGeoWarmth = -1.0f;

    @Unique
    private final Vector3f secretfire$baseSkyColor = new Vector3f(1.0f, 1.0f, 1.0f);

    @Unique
    private final Vector3f secretfire$baseAmbientColor = new Vector3f(0.05f, 0.05f, 0.05f);

    @Unique
    private final Vector3f secretfire$baseBlockTint = new Vector3f(1.0f, 1.0f, 1.0f);

    @Unique
    private final Vector3f secretfire$deadSkyColor = new Vector3f();

    @Unique
    private final Vector3f secretfire$deadAmbientColor = new Vector3f();

    @Unique
    private final Vector3f secretfire$deadBlockTint = new Vector3f();

    @Unique
    private final Vector3f secretfire$restoreSkyColor = new Vector3f();

    @Unique
    private final Vector3f secretfire$restoreAmbientColor = new Vector3f();

    @Unique
    private final Vector3f secretfire$restoreBlockTint = new Vector3f();

    @Inject(method = "extract", at = @At("HEAD"))
    private void secretfire$captureVanillaUpdateFlag(
            LightmapRenderState state,
            float partialTick,
            CallbackInfo ci
    ) {
        this.secretfire$vanillaUpdated = this.needsUpdate;
    }

    @Inject(method = "extract", at = @At("RETURN"))
    private void secretfire$softSkyDimDuringTrance(
            LightmapRenderState state,
            float partialTick,
            CallbackInfo ci
    ) {
        if (state == null) {
            return;
        }
        if (this.secretfire$vanillaUpdated) {
            this.secretfire$baseSkyFactor = state.skyFactor;
            if (state.skyLightColor != null) {
                this.secretfire$baseSkyColor.set(state.skyLightColor);
            }
            if (state.ambientColor != null) {
                this.secretfire$baseAmbientColor.set(state.ambientColor);
            }
            if (state.blockLightTint != null) {
                this.secretfire$baseBlockTint.set(state.blockLightTint);
            }
        }

        if (ClientDeadEarthState.isInDeadEarth()) {
            float geoWarmth = ClientDeadEarthState.getGeothermalWarmth();
            boolean rekindled = ClientDeadEarthState.isMainHearthRekindled();
            float desiredSkyFactor = Math.max(this.secretfire$baseSkyFactor, rekindled ? 0.28f : 0.22f);
            if (this.secretfire$vanillaUpdated
                    || !this.secretfire$wasDeadEarth
                    || Math.abs(geoWarmth - this.secretfire$lastGeoWarmth) >= 0.03f) {
                state.needsUpdate = true;
                this.secretfire$lastGeoWarmth = geoWarmth;
            }
            state.skyFactor = desiredSkyFactor;
            // Low cool ash-blue ambient fill (0.08 scale) with crisp ridge/crater shadows and vivid warm orange-gold block light
            state.skyLightColor = this.secretfire$deadSkyColor.set(
                    Mth.lerp(rekindled ? 0.25f : 0.0f, 0.46f, 0.68f),
                    Mth.lerp(rekindled ? 0.25f : 0.0f, 0.56f, 0.72f),
                    0.82f
            );
            state.ambientColor = this.secretfire$deadAmbientColor.set(
                    Mth.lerp(geoWarmth, 0.056f, 0.092f),
                    Mth.lerp(geoWarmth, 0.072f, 0.078f),
                    Mth.lerp(geoWarmth, 0.098f, 0.084f)
            );
            state.blockLightTint = this.secretfire$deadBlockTint.set(
                    Mth.lerp(geoWarmth, 1.24f, 1.34f),
                    Mth.lerp(geoWarmth, 0.82f, 0.88f),
                    Mth.lerp(geoWarmth, 0.40f, 0.46f)
            );
            this.secretfire$wasDeadEarth = true;
            this.secretfire$wasModulating = false;
            return;
        }
        if (this.secretfire$wasDeadEarth) {
            state.needsUpdate = true;
            state.skyFactor = this.secretfire$baseSkyFactor;
            state.skyLightColor = this.secretfire$restoreSkyColor.set(this.secretfire$baseSkyColor);
            state.ambientColor = this.secretfire$restoreAmbientColor.set(this.secretfire$baseAmbientColor);
            state.blockLightTint = this.secretfire$restoreBlockTint.set(this.secretfire$baseBlockTint);
            this.secretfire$wasDeadEarth = false;
            this.secretfire$lastGeoWarmth = -1.0f;
        }

        float factor = 1.0f;
        float intensity = ClientTranceState.getIntensity();
        if (intensity > 0.001f) {
            factor = 1.0f - (0.55f * intensity);
        } else {
            float meteorDoom = OpeningMeteorRenderer.getDoomSkyIntensity();
            if (meteorDoom > 0.005f) {
                float airburstPhase = OpeningMeteorRenderer.getInterventionPhase();
                float touchFlash = OpeningMeteorRenderer.getCosmicTouchFlashPulse();
                float dimAmount = meteorDoom * Mth.lerp(airburstPhase, 0.28f, 0.14f);
                float lift = touchFlash * 0.24f;
                factor = Mth.clamp(1.0f - dimAmount + lift, 0.65f, 1.14f);
            } else {
                float bossShadowFog = SecretFireWorldVisuals.getBossShadowIntensity();
                float bossShadowFlash = SecretFireWorldVisuals.getBossShadowFlash();
                if (bossShadowFog > 0.01f || bossShadowFlash > 0.01f) {
                    factor = Mth.clamp(1.0f - 0.42f * bossShadowFog + 0.22f * bossShadowFlash, 0.54f, 1.15f);
                } else {
                    float trialFog = SecretFireWorldVisuals.getTrialFogIntensity();
                    if (trialFog > 0.01f) {
                        factor = 1.0f - (0.24f * trialFog);
                    }
                }
            }
        }

        if (Math.abs(factor - 1.0f) > 0.001f) {
            if (this.secretfire$vanillaUpdated || Math.abs(factor - this.secretfire$lastAppliedFactor) >= 0.008f) {
                state.needsUpdate = true;
                this.secretfire$lastAppliedFactor = factor;
            }
            state.skyFactor = this.secretfire$baseSkyFactor * factor;
            this.secretfire$wasModulating = true;
        } else if (this.secretfire$wasModulating) {
            state.needsUpdate = true;
            state.skyFactor = this.secretfire$baseSkyFactor;
            this.secretfire$lastAppliedFactor = 1.0f;
            this.secretfire$wasModulating = false;
        }
    }
}
