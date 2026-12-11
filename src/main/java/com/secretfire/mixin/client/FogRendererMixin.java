package com.secretfire.mixin.client;

import com.secretfire.client.ClientDeadEarthState;
import com.secretfire.client.ClientOrbitalTransitState;
import com.secretfire.client.ClientSilenceEclipseState;
import com.secretfire.client.ClientTranceState;
import com.secretfire.client.OpeningMeteorRenderer;
import com.secretfire.client.SecretFireWorldVisuals;
import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.util.Mth;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Enforces an aggressive 0.5-5.0 block void fog in pitch-black space tone (#020206)
 * during the Secret Fire trance, and caches steady Planet 9 atmosphere fog state
 * at priority 900 so Sodium captures updated FogData cleanly without redundant frame work.
 */
@Mixin(value = FogRenderer.class, priority = 900)
public abstract class FogRendererMixin {
    @Unique
    private static long secretfire$lastFogNanos = 0L;
    @Unique
    private static float secretfire$smoothAtmoWeight = 0.0f;
    @Unique
    private static float secretfire$smoothR = 0.30f;
    @Unique
    private static float secretfire$smoothG = 0.22f;
    @Unique
    private static float secretfire$smoothB = 0.18f;
    @Unique
    private static float secretfire$smoothStart = 14.0f;
    @Unique
    private static float secretfire$smoothEnd = 96.0f;
    @Unique
    private static float secretfire$smoothSky = 84.0f;
    @Unique
    private static final Vector3f secretfire$tmpHorizon = new Vector3f();
    @Unique
    private static final Vector4f secretfire$tmpMeteor = new Vector4f();
    @Unique
    private static boolean secretfire$deCacheValid = false;
    @Unique
    private static int secretfire$deCacheRenderDist = -1;
    @Unique
    private static int secretfire$deCacheSubBiome = -1;
    @Unique
    private static boolean secretfire$deCacheWarm = false;
    @Unique
    private static boolean secretfire$deCacheCatalyst = false;
    @Unique
    private static double secretfire$deCacheX = 0.0;
    @Unique
    private static double secretfire$deCacheY = 0.0;
    @Unique
    private static double secretfire$deCacheZ = 0.0;
    @Unique
    private static long secretfire$deCacheTick = Long.MIN_VALUE;
    @Unique
    private static float secretfire$deCacheAurora = -1.0f;
    @Unique
    private static float secretfire$deCacheTargetStart = 14.0f;
    @Unique
    private static float secretfire$deCacheTargetEnd = 96.0f;
    @Unique
    private static float secretfire$deCacheTargetSky = 84.0f;
    @Unique
    private static float secretfire$deCacheTargetR = 0.050f;
    @Unique
    private static float secretfire$deCacheTargetG = 0.062f;
    @Unique
    private static float secretfire$deCacheTargetB = 0.098f;

    @Inject(method = "setupFog", at = @At("RETURN"))
    private void secretfire$darkenOuterWorldFog(
            Camera camera,
            int renderDistance,
            DeltaTracker deltaTracker,
            float darkenWorldAmount,
            ClientLevel level,
            CallbackInfoReturnable<FogData> cir
    ) {
        float intensity = ClientTranceState.getIntensity();
        FogData fog = cir.getReturnValue();
        if (fog == null) {
            return;
        }

        long now = System.nanoTime();
        float dt = secretfire$lastFogNanos == 0L
                ? 0.016f
                : Math.max(0.0f, Math.min(0.05f, (now - secretfire$lastFogNanos) / 1_000_000_000.0f));
        secretfire$lastFogNanos = now;

        if (intensity <= 0.001f) {
            float meteorFog = OpeningMeteorRenderer.getDoomSkyIntensity();
            float trialFog = SecretFireWorldVisuals.getTrialFogIntensity();
            float silenceFog = ClientSilenceEclipseState.getSilenceIntensity();
            float bossShadowFog = SecretFireWorldVisuals.getBossShadowIntensity();
            float bossShadowFlash = SecretFireWorldVisuals.getBossShadowFlash();
            float orbitalDark = ClientOrbitalTransitState.getAtmosphereDarkness();
            float targetWeight = 0.0f;
            float targetStart = secretfire$smoothStart;
            float targetEnd = secretfire$smoothEnd;
            float targetSky = secretfire$smoothSky;
            float targetR = secretfire$smoothR;
            float targetG = secretfire$smoothG;
            float targetB = secretfire$smoothB;

            float fogColorScale = 0.74f;
            boolean inDeadEarth = ClientDeadEarthState.isInDeadEarth();
            if (orbitalDark > 0.005f) {
                targetWeight = orbitalDark;
                fogColorScale = 1.0f;
                targetStart = lerp(24.0f, 4.0f, orbitalDark);
                targetEnd = lerp(110.0f, 22.0f, orbitalDark);
                targetSky = lerp(96.0f, 16.0f, orbitalDark);
                targetR = 0.015f;
                targetG = 0.018f;
                targetB = 0.036f;
            } else if (inDeadEarth) {
                boolean warm = ClientDeadEarthState.isLocalPlayerWarm();
                float fogWave = ClientDeadEarthState.getFogWaveIntensity();
                float lightning = ClientDeadEarthState.getVolcanicLightningIntensity();
                float aurora = ClientDeadEarthState.sampleAuroraIntensity();
                int subBiome = ClientDeadEarthState.getCachedSubBiomeId();
                Minecraft mc = Minecraft.getInstance();
                long nowTick = mc.level != null ? mc.level.getGameTime() : 0L;
                double px = mc.player != null ? mc.player.getX() : 0.0;
                double py = mc.player != null ? mc.player.getY() : 0.0;
                double pz = mc.player != null ? mc.player.getZ() : 0.0;

                boolean hasActiveTransient = fogWave > 0.002f
                        || lightning > 0.002f
                        || SecretFireWorldVisuals.hasActiveSkyMeteors();
                boolean playerSteady = mc.player == null
                        || (Math.abs(px - secretfire$deCacheX)
                        + Math.abs(py - secretfire$deCacheY)
                        + Math.abs(pz - secretfire$deCacheZ)) < 0.75;
                boolean canReuseCache = secretfire$deCacheValid
                        && !hasActiveTransient
                        && playerSteady
                        && secretfire$deCacheRenderDist == renderDistance
                        && secretfire$deCacheSubBiome == subBiome
                        && secretfire$deCacheWarm == warm
                        && Math.abs(aurora - secretfire$deCacheAurora) <= 0.002f
                        // >= 0: after a world switch the clock is smaller and the stale cache was reused for good.
                        && (nowTick - secretfire$deCacheTick) >= 0L
                        && (nowTick - secretfire$deCacheTick) < 4L;

                if (canReuseCache) {
                    targetWeight = 1.0f;
                    fogColorScale = 1.0f;
                    targetStart = secretfire$deCacheTargetStart;
                    targetEnd = secretfire$deCacheTargetEnd;
                    targetSky = secretfire$deCacheTargetSky;
                    targetR = secretfire$deCacheTargetR;
                    targetG = secretfire$deCacheTargetG;
                    targetB = secretfire$deCacheTargetB;
                } else {
                    float auroraPhase = ClientDeadEarthState.getAuroraSpectralPhase();
                    ClientDeadEarthState.sampleSmoothedHorizonTint(secretfire$tmpHorizon);

                    if (mc.player != null) {
                        SecretFireWorldVisuals.fillActiveSkyMeteorLight(
                                mc.player.getX(), mc.player.getEyeY(), mc.player.getZ(), secretfire$tmpMeteor);
                    } else {
                        secretfire$tmpMeteor.set(0.0f, 0.35f, -0.94f, 0.0f);
                    }
                    float meteorGlow = secretfire$tmpMeteor.w;

                    float viewBlocks = Math.max(48.0f, renderDistance * 16.0f);
                    targetWeight = 1.0f;
                    fogColorScale = 1.0f;
                    boolean hasCatalyst = mc.player != null
                            && DeadEarthEnvironmentManager.hasSingularityCatalyst(mc.player);

                    // Biome-coupled atmospheric haze: distinct readability per sub-biome while keeping close combat crisp
                    float biomeStartMult = switch (subBiome) {
                        case ClientDeadEarthState.SUB_BIOME_SULFUR_ASH -> 0.72f;
                        case ClientDeadEarthState.SUB_BIOME_THE_CALDERA -> 0.84f;
                        case ClientDeadEarthState.SUB_BIOME_MAGNETIC -> 0.88f;
                        case ClientDeadEarthState.SUB_BIOME_FROZEN_METHANE -> 0.96f;
                        default -> 1.0f;
                    };
                    float biomeEndMult = switch (subBiome) {
                        case ClientDeadEarthState.SUB_BIOME_SULFUR_ASH -> 0.82f;
                        case ClientDeadEarthState.SUB_BIOME_THE_CALDERA -> 0.88f;
                        case ClientDeadEarthState.SUB_BIOME_MAGNETIC -> 0.92f;
                        case ClientDeadEarthState.SUB_BIOME_FROZEN_METHANE -> 0.98f;
                        default -> 1.0f;
                    };
                    float baseStart = Mth.clamp(viewBlocks * (warm ? 0.14f : 0.085f) * biomeStartMult, 10.0f, 26.0f);
                    float baseEnd = Mth.clamp(viewBlocks * 0.72f * biomeEndMult, 78.0f, 142.0f);
                    float baseSky = Mth.clamp(viewBlocks * 0.86f * biomeEndMult, 96.0f, 168.0f);
                    float stormEnd = hasCatalyst ? 32.0f : 16.0f;
                    targetStart = Mth.lerp(fogWave, baseStart, hasCatalyst ? 6.0f : 2.8f);
                    targetEnd = Mth.lerp(fogWave, baseEnd, stormEnd);
                    targetSky = Mth.lerp(fogWave, baseSky, hasCatalyst ? 38.0f : 20.0f);

                    // Biome-coupled dark H2-He horizon mist + scattered aurora, lightning, and meteor light
                    float baseR = secretfire$tmpHorizon.x + (warm ? 0.008f : 0.0f);
                    float baseG = secretfire$tmpHorizon.y + (warm ? 0.003f : 0.0f);
                    float baseB = secretfire$tmpHorizon.z - (warm ? 0.004f : 0.0f);
                    float aCyan = aurora > 0.001f ? 0.5f + 0.5f * Mth.sin(auroraPhase * Mth.TWO_PI) : 0.0f;
                    targetR = Mth.lerp(fogWave, baseR, Mth.lerp(0.55f, 0.048f, baseR))
                            + aurora * Mth.lerp(aCyan, 0.014f, 0.028f)
                            + lightning * 0.21f
                            + meteorGlow * 0.095f;
                    targetG = Mth.lerp(fogWave, baseG, Mth.lerp(0.55f, 0.045f, baseG))
                            + aurora * Mth.lerp(aCyan, 0.052f, 0.042f)
                            + lightning * 0.072f
                            + meteorGlow * 0.068f;
                    targetB = Mth.lerp(fogWave, baseB, Mth.lerp(0.55f, 0.036f, baseB))
                            + aurora * Mth.lerp(aCyan, 0.048f, 0.068f)
                            + lightning * 0.028f
                            + meteorGlow * 0.088f;

                    if (lightning > 0.20f) {
                        targetEnd = Math.max(targetEnd, baseEnd + lightning * 6.0f);
                        targetSky = Math.max(targetSky, baseSky + lightning * 8.0f);
                    }

                    secretfire$deCacheValid = !hasActiveTransient && meteorGlow <= 0.001f;
                    secretfire$deCacheRenderDist = renderDistance;
                    secretfire$deCacheSubBiome = subBiome;
                    secretfire$deCacheWarm = warm;
                    secretfire$deCacheCatalyst = hasCatalyst;
                    secretfire$deCacheX = px;
                    secretfire$deCacheY = py;
                    secretfire$deCacheZ = pz;
                    secretfire$deCacheTick = nowTick;
                    secretfire$deCacheAurora = aurora;
                    secretfire$deCacheTargetStart = targetStart;
                    secretfire$deCacheTargetEnd = targetEnd;
                    secretfire$deCacheTargetSky = targetSky;
                    secretfire$deCacheTargetR = targetR;
                    secretfire$deCacheTargetG = targetG;
                    secretfire$deCacheTargetB = targetB;
                }
            } else {
                secretfire$deCacheValid = false;
                if (meteorFog > 0.002f) {
                float airburstPhase = OpeningMeteorRenderer.getInterventionPhase();
                float touchFlash = OpeningMeteorRenderer.getCosmicTouchFlashPulse();
                float postHaze = OpeningMeteorRenderer.getPostImpactHazePhase();
                float thermalGlow = OpeningMeteorRenderer.getPostImpactThermalGlow();

                targetWeight = meteorFog;
                fogColorScale = 0.42f;
                targetStart = lerp(16.0f, 12.0f, postHaze);
                targetEnd = lerp(lerp(96.0f, 134.0f, airburstPhase), 56.0f, postHaze);
                targetSky = lerp(lerp(84.0f, 130.0f, airburstPhase), 64.0f, postHaze);

                // Neutral smoky ash-dusk with gentle muted amber -> airburst supernova gleam
                float hazeR = lerp(0.22f, 0.30f, thermalGlow);
                float hazeG = lerp(0.20f, 0.25f, thermalGlow);
                float hazeB = lerp(0.22f, 0.21f, thermalGlow);
                targetR = lerp(lerp(0.18f, 0.28f, airburstPhase), hazeR, postHaze);
                targetG = lerp(lerp(0.15f, 0.24f, airburstPhase), hazeG, postHaze);
                targetB = lerp(lerp(0.16f, 0.22f, airburstPhase), hazeB, postHaze);
                targetR = lerp(targetR, 0.78f, touchFlash * 0.36f);
                targetG = lerp(targetG, 0.72f, touchFlash * 0.34f);
                targetB = lerp(targetB, 0.62f, touchFlash * 0.30f);
            } else if (bossShadowFog > 0.005f || bossShadowFlash > 0.005f) {
                targetWeight = Math.max(bossShadowFog * 0.92f, bossShadowFlash * 0.65f);
                fogColorScale = 0.85f;
                targetStart = lerp(16.0f, 6.0f, bossShadowFog);
                targetEnd = lerp(84.0f, 26.0f, bossShadowFog);
                targetSky = lerp(78.0f, 24.0f, bossShadowFog);
                targetR = lerp(0.045f, 0.92f, bossShadowFlash * 0.65f);
                targetG = lerp(0.040f, 0.84f, bossShadowFlash * 0.65f);
                targetB = lerp(0.055f, 0.56f, bossShadowFlash * 0.65f);
            } else if (trialFog > 0.005f) {
                targetWeight = trialFog;
                targetStart = 9.0f;
                targetEnd = 44.0f;
                targetSky = 40.0f;
                targetR = 0.145f;
                targetG = 0.128f;
                targetB = 0.162f;
            } else if (silenceFog > 0.005f) {
                targetWeight = silenceFog * 0.85f;
                targetStart = lerp(22.0f, 10.0f, silenceFog);
                targetEnd = lerp(98.0f, 52.0f, silenceFog);
                targetSky = lerp(92.0f, 46.0f, silenceFog);
                targetR = 0.24f;
                targetG = 0.29f;
                targetB = 0.37f;
            }
            }

            boolean converged = Math.abs(secretfire$smoothAtmoWeight - targetWeight) < 1.0e-4f
                    && Math.abs(secretfire$smoothR - targetR) < 1.0e-4f
                    && Math.abs(secretfire$smoothG - targetG) < 1.0e-4f
                    && Math.abs(secretfire$smoothB - targetB) < 1.0e-4f
                    && Math.abs(secretfire$smoothStart - targetStart) < 1.0e-3f
                    && Math.abs(secretfire$smoothEnd - targetEnd) < 1.0e-3f
                    && Math.abs(secretfire$smoothSky - targetSky) < 1.0e-3f;
            if (converged) {
                secretfire$smoothR = targetR;
                secretfire$smoothG = targetG;
                secretfire$smoothB = targetB;
                secretfire$smoothStart = targetStart;
                secretfire$smoothEnd = targetEnd;
                secretfire$smoothSky = targetSky;
                secretfire$smoothAtmoWeight = targetWeight;
            } else {
                float alpha = 1.0f - (float) Math.exp(-dt * 5.8f);
                if (secretfire$smoothAtmoWeight <= 0.001f && targetWeight > 0.001f) {
                    secretfire$smoothR = targetR;
                    secretfire$smoothG = targetG;
                    secretfire$smoothB = targetB;
                    secretfire$smoothStart = targetStart;
                    secretfire$smoothEnd = targetEnd;
                    secretfire$smoothSky = targetSky;
                } else {
                    secretfire$smoothR = lerp(secretfire$smoothR, targetR, alpha);
                    secretfire$smoothG = lerp(secretfire$smoothG, targetG, alpha);
                    secretfire$smoothB = lerp(secretfire$smoothB, targetB, alpha);
                    secretfire$smoothStart = lerp(secretfire$smoothStart, targetStart, alpha);
                    secretfire$smoothEnd = lerp(secretfire$smoothEnd, targetEnd, alpha);
                    secretfire$smoothSky = lerp(secretfire$smoothSky, targetSky, alpha);
                }
                secretfire$smoothAtmoWeight = lerp(secretfire$smoothAtmoWeight, targetWeight, alpha);
            }

            if (secretfire$smoothAtmoWeight > 0.002f) {
                float w = secretfire$smoothAtmoWeight;
                fog.environmentalStart = lerp(fog.environmentalStart, secretfire$smoothStart, inDeadEarth ? w : w * 0.58f);
                fog.environmentalEnd = lerp(fog.environmentalEnd, secretfire$smoothEnd, inDeadEarth ? w : w * 0.68f);
                fog.skyEnd = lerp(fog.skyEnd, secretfire$smoothSky, inDeadEarth ? w : w * 0.74f);
                if (fog.color != null) {
                    fog.color.x = lerp(fog.color.x, secretfire$smoothR, w * fogColorScale);
                    fog.color.y = lerp(fog.color.y, secretfire$smoothG, w * fogColorScale);
                    fog.color.z = lerp(fog.color.z, secretfire$smoothB, w * fogColorScale);
                }
            }
            return;
        }

        // Smooth cubic-eased trance island transition with a subtle warm hearth-gold rim at mid-blend
        float smoothTrance = intensity * intensity * (3.0f - 2.0f * intensity);
        float hearthBridge = intensity * (1.0f - intensity) * 0.22f;
        fog.environmentalStart = lerp(fog.environmentalStart, 0.5f, smoothTrance);
        fog.environmentalEnd = lerp(fog.environmentalEnd, 5.0f, smoothTrance);
        fog.skyEnd = lerp(fog.skyEnd, 5.0f, smoothTrance);
        fog.cloudEnd = lerp(fog.cloudEnd, 5.0f, smoothTrance);

        // Pitch-black deep space (#020206) bridged through warm sanctuary dusk
        if (fog.color != null) {
            float spaceR = 0.00784f + hearthBridge * 0.32f;
            float spaceG = 0.00784f + hearthBridge * 0.18f;
            float spaceB = 0.02353f + hearthBridge * 0.06f;
            fog.color.x = lerp(fog.color.x, spaceR, smoothTrance);
            fog.color.y = lerp(fog.color.y, spaceG, smoothTrance);
            fog.color.z = lerp(fog.color.z, spaceB, smoothTrance);
        }
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
