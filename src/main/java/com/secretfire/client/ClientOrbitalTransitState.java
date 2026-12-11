package com.secretfire.client;

import com.secretfire.network.OrbitalTransitPayload;
import com.secretfire.sound.SecretFireSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Client-side choreographer for the 5-phase GTA-style orbital sky-zoom & interplanetary flight:
 * - Phase 1 (0.00..1.10s): Smooth lift off the altar with anticipation pull & gaze lock downward.
 * - Phase 2 (1.10..4.95s): Three fluid GTA-style upward zoom surges above the clouds into upper orbit.
 * - Phase 3 (3.75..9.55s): Continuous 3D orbital departure -> deep-space flyby -> destination approach
 *                          while the server silently transfers dimensions during full space cover (5.05..8.15s).
 * - Phase 4 (8.45..12.15s): Three fluid downward zoom-in tiers descending smoothly from orbit over the altar.
 * - Phase 5 (12.15..13.20s): C1 ease-in-out glide straight into level player eye control.
 */
public final class ClientOrbitalTransitState {
    public static final float TOTAL_DURATION_SEC = 13.20f;

    public static final float SPACE_FADE_IN_START = 3.75f;
    public static final float SPACE_FULL_START = 5.05f;
    public static final float SPACE_FULL_END = 8.15f;
    public static final float SPACE_FADE_OUT_END = 9.55f;

    private static final float ANTICIPATION_END = 1.10f;
    private static final float ASCENT_STEP_1_END = 2.30f;
    private static final float ASCENT_STEP_2_END = 3.60f;
    private static final float ASCENT_STEP_3_END = 4.95f;

    private static final float DESCENT_STEP_1_START = 8.45f;
    private static final float DESCENT_STEP_1_END = 9.65f;
    private static final float DESCENT_STEP_2_END = 10.90f;
    private static final float DESCENT_STEP_3_END = 12.15f;

    private static boolean active = false;
    private static boolean toPlanet9 = true;
    private static long lastClockNanos = 0L;
    private static float virtualElapsedSec = 0.0f;
    private static boolean fastLandActive = false;
    private static double originX = 0.0;
    private static double originY = 64.0;
    private static double originZ = 0.0;
    private static float lockedYaw = 0.0f;
    private static float lockedStartPitch = 10.0f;
    private static int playedCueStage = 0;

    private ClientOrbitalTransitState() {
    }

    public static void start(OrbitalTransitPayload payload) {
        if (payload == null) {
            return;
        }
        active = true;
        toPlanet9 = payload.toPlanet9();
        lastClockNanos = System.nanoTime();
        virtualElapsedSec = 0.0f;
        fastLandActive = false;
        originX = payload.originX();
        originY = payload.originY();
        originZ = payload.originZ();
        lockedYaw = payload.startYaw();
        Minecraft mc = Minecraft.getInstance();
        lockedStartPitch = (mc != null && mc.player != null)
                ? Mth.clamp(mc.player.getXRot(), -80.0f, 85.0f)
                : 10.0f;
        playedCueStage = 0;
        ClientCameraFocus.reset();
        ClientScreenShake.triggerImpact(0.18f, 1.1f);
        playCleanCue(SecretFireSounds.SANCTUARY_PULSE, 0.44f, 0.94f);
    }

    public static void reset() {
        active = false;
        playedCueStage = 0;
        lastClockNanos = 0L;
        virtualElapsedSec = 0.0f;
        fastLandActive = false;
    }

    private static void advanceClock() {
        if (!active || lastClockNanos == 0L) {
            return;
        }
        long now = System.nanoTime();
        float dt = Mth.clamp((now - lastClockNanos) / 1_000_000_000.0f, 0.0f, 0.08f);
        lastClockNanos = now;
        virtualElapsedSec += dt * (fastLandActive ? 3.5f : 1.0f);
    }

    public static boolean isActive() {
        if (!active) {
            return false;
        }
        advanceClock();
        if (virtualElapsedSec >= TOTAL_DURATION_SEC) {
            active = false;
            return false;
        }
        return true;
    }

    public static boolean isToPlanet9() {
        return toPlanet9;
    }

    public static boolean canFastLand() {
        return active && !fastLandActive && virtualElapsedSec >= 8.20f && virtualElapsedSec < TOTAL_DURATION_SEC - 0.8f;
    }

    public static void requestFastLand() {
        if (canFastLand()) {
            fastLandActive = true;
            playCleanCue(SecretFireSounds.KINETIC_THRUST, 0.45f, 1.25f);
        }
    }

    public static float getElapsedSec() {
        if (!active) {
            return 0.0f;
        }
        advanceClock();
        return Math.max(0.0f, virtualElapsedSec);
    }

    public static float getSpaceBlend() {
        if (!isActive()) {
            return 0.0f;
        }
        float t = getElapsedSec();
        if (t <= SPACE_FADE_IN_START || t >= SPACE_FADE_OUT_END) {
            return 0.0f;
        }
        if (t < SPACE_FULL_START) {
            return smoothstep(SPACE_FADE_IN_START, SPACE_FULL_START, t);
        }
        if (t <= SPACE_FULL_END) {
            return 1.0f;
        }
        return 1.0f - smoothstep(SPACE_FULL_END, SPACE_FADE_OUT_END, t);
    }

    public static boolean shouldHideWorld() {
        return isActive() && getSpaceBlend() >= 0.992f;
    }

    public static float getAtmosphereDarkness() {
        if (!isActive()) {
            return 0.0f;
        }
        float t = getElapsedSec();
        if (t < 2.35f) {
            return 0.0f;
        }
        if (t < 4.70f) {
            return smoothstep(2.35f, 4.70f, t);
        }
        if (t <= 8.35f) {
            return 1.0f;
        }
        if (t < 10.75f) {
            return 1.0f - smoothstep(8.35f, 10.75f, t);
        }
        return 0.0f;
    }

    public static float getFovDelta() {
        if (!isActive()) {
            return 0.0f;
        }
        float t = getElapsedSec();
        float baseFov;
        if (t < ANTICIPATION_END) {
            baseFov = -4.5f * easeInOutCubic(t / ANTICIPATION_END);
        } else if (t < ASCENT_STEP_3_END) {
            float climb = smoothstep(ANTICIPATION_END, ASCENT_STEP_3_END, t);
            baseFov = Mth.lerp(climb, -4.5f, 16.5f);
        } else if (t < DESCENT_STEP_1_START) {
            float midBoost = Mth.sin(smoothstep(ASCENT_STEP_3_END, DESCENT_STEP_1_START, t) * Mth.PI);
            baseFov = 16.5f + midBoost * 6.0f;
        } else if (t < TOTAL_DURATION_SEC) {
            float settle = smoothstep(DESCENT_STEP_1_START, TOTAL_DURATION_SEC, t);
            baseFov = Mth.lerp(settle, 16.5f, 0.0f);
        } else {
            baseFov = 0.0f;
        }
        // Subtle rhythmic GTA tier FOV pulse on each of the 3 ascent & 3 descent zoom beats
        float stepPulse = tierFovPulse(t, ANTICIPATION_END, 2.4f)
                + tierFovPulse(t, ASCENT_STEP_1_END, 2.8f)
                + tierFovPulse(t, ASCENT_STEP_2_END, 3.2f)
                - tierFovPulse(t, DESCENT_STEP_1_START, 2.8f)
                - tierFovPulse(t, DESCENT_STEP_1_END, 2.5f)
                - tierFovPulse(t, DESCENT_STEP_2_END, 2.2f);
        return baseFov + stepPulse;
    }

    private static float tierFovPulse(float t, float triggerSec, float amp) {
        float dt = t - triggerSec;
        if (dt <= 0.0f || dt >= 0.55f) {
            return 0.0f;
        }
        return Mth.sin((dt / 0.55f) * Mth.PI) * amp;
    }

    public static void tickClient(Minecraft mc) {
        if (!isActive() || mc == null || mc.player == null) {
            return;
        }
        float t = getElapsedSec();
        if (playedCueStage == 0 && t >= ANTICIPATION_END) {
            playedCueStage = 1;
            playCleanCue(SecretFireSounds.KINETIC_THRUST, 0.36f, 0.78f);
            ClientScreenShake.triggerDirectionalImpact(0.14f, 0.45f, toPlanet9 ? 1.4f : -1.4f);
        } else if (playedCueStage == 1 && t >= ASCENT_STEP_1_END) {
            playedCueStage = 2;
            playCleanCue(SecretFireSounds.KINETIC_THRUST, 0.40f, 0.90f);
            playCleanCue(SecretFireSounds.COSMIC_SWELL, 0.36f, 0.92f);
            ClientScreenShake.triggerDirectionalImpact(0.16f, 0.52f, toPlanet9 ? -1.6f : 1.6f);
        } else if (playedCueStage == 2 && t >= ASCENT_STEP_2_END) {
            playedCueStage = 3;
            playCleanCue(SecretFireSounds.KINETIC_THRUST, 0.44f, 1.04f);
            ClientScreenShake.triggerDirectionalImpact(0.18f, 0.56f, toPlanet9 ? 1.8f : -1.8f);
        } else if (playedCueStage == 3 && t >= 6.00f) {
            playedCueStage = 4;
            playCleanCue(SecretFireSounds.COSMIC_SWELL, 0.38f, 0.80f);
        } else if (playedCueStage == 4 && t >= DESCENT_STEP_1_START) {
            playedCueStage = 5;
            playCleanCue(SecretFireSounds.KINETIC_THRUST, 0.40f, 1.02f);
            ClientScreenShake.triggerDirectionalImpact(0.16f, 0.48f, toPlanet9 ? -1.6f : 1.6f);
        } else if (playedCueStage == 5 && t >= DESCENT_STEP_1_END) {
            playedCueStage = 6;
            playCleanCue(SecretFireSounds.KINETIC_THRUST, 0.38f, 0.88f);
            ClientScreenShake.triggerDirectionalImpact(0.14f, 0.40f, toPlanet9 ? 1.4f : -1.4f);
        } else if (playedCueStage == 6 && t >= DESCENT_STEP_2_END) {
            playedCueStage = 7;
            playCleanCue(SecretFireSounds.KINETIC_THRUST, 0.36f, 0.74f);
            ClientScreenShake.triggerDirectionalImpact(0.12f, 0.36f, toPlanet9 ? -1.1f : 1.1f);
        } else if (playedCueStage == 7 && t >= DESCENT_STEP_3_END) {
            playedCueStage = 8;
            playCleanCue(SecretFireSounds.SANCTUARY_PULSE, 0.44f, 1.04f);
            ClientScreenShake.triggerImpact(0.20f, 0.55f);
        }
    }

    /**
     * The transit no longer blinks white at each zoom tier: the six full-screen shutter pulses read as
     * flicker instead of film grain. Kept as a zero-returning hook for the HUD compositor.
     */
    public static float getShutterFlashAlpha() {
        return 0.0f;
    }

    private static float stepFlashPulse(float t, float triggerSec) {
        float dt = t - triggerSec;
        if (dt < 0.0f || dt > 0.22f) {
            return 0.0f;
        }
        float rise = smoothstep(0.0f, 0.025f, dt);
        float fall = 1.0f - smoothstep(0.04f, 0.22f, dt);
        return rise * fall * 0.28f;
    }

    public static float getReentryEdgeAlpha() {
        if (!isActive()) {
            return 0.0f;
        }
        float t = getElapsedSec();
        if (t <= 8.05f || t >= 11.45f) {
            return 0.0f;
        }
        return smoothstep(8.05f, 8.85f, t) * (1.0f - smoothstep(10.15f, 11.45f, t));
    }

    public static int getSimulatedAltitudeKm() {
        float t = getElapsedSec();
        if (t <= ANTICIPATION_END) {
            return Math.round(Mth.lerp(easeInOutCubic(t / ANTICIPATION_END), 0.0f, 12.0f));
        }
        if (t <= ASCENT_STEP_3_END) {
            return Math.round(Mth.lerp(smoothstep(ANTICIPATION_END, ASCENT_STEP_3_END, t), 12.0f, 420.0f));
        }
        if (t <= DESCENT_STEP_1_START) {
            return 420;
        }
        if (t <= DESCENT_STEP_3_END) {
            return Math.round(Mth.lerp(smoothstep(DESCENT_STEP_1_START, DESCENT_STEP_3_END, t), 420.0f, 8.0f));
        }
        return Math.round(Mth.lerp(easeInOutCubic((t - DESCENT_STEP_3_END) / (TOTAL_DURATION_SEC - DESCENT_STEP_3_END)), 8.0f, 0.0f));
    }

    /**
     * Computes continuous camera world position and yaw/pitch across lift-off, orbital climb,
     * deep-space transfer, and landing glide with zero discrete height or angle snaps.
     */
    public static boolean computeCameraPose(Vec3 playerEyePos, double[] outXYZ, float[] outYawPitch) {
        if (!isActive() || playerEyePos == null) {
            return false;
        }
        float t = getElapsedSec();
        double anchorX = t < 6.80f ? originX : playerEyePos.x;
        double anchorY = t < 6.80f ? originY : playerEyePos.y;
        double anchorZ = t < 6.80f ? originZ : playerEyePos.z;

        double heightOffset;
        double backPull = 0.0;
        float pitchDeg;

        if (t < ANTICIPATION_END) {
            float u = easeInOutCubic(t / ANTICIPATION_END);
            heightOffset = Mth.lerp(u, 0.0, 9.5);
            backPull = Mth.lerp(u, 0.0, 1.8);
            pitchDeg = Mth.lerp(u, lockedStartPitch, 86.0f);
        } else if (t < ASCENT_STEP_1_END) {
            float u = smoothSteppedSurge((t - ANTICIPATION_END) / (ASCENT_STEP_1_END - ANTICIPATION_END));
            heightOffset = Mth.lerp(u, 9.5, 48.0);
            backPull = Mth.lerp(u, 1.8, 1.0);
            pitchDeg = Mth.lerp(u, 86.0f, 88.0f);
        } else if (t < ASCENT_STEP_2_END) {
            float u = smoothSteppedSurge((t - ASCENT_STEP_1_END) / (ASCENT_STEP_2_END - ASCENT_STEP_1_END));
            heightOffset = Mth.lerp(u, 48.0, 150.0);
            backPull = Mth.lerp(u, 1.0, 0.4);
            pitchDeg = Mth.lerp(u, 88.0f, 88.6f);
        } else if (t < ASCENT_STEP_3_END) {
            float u = smoothSteppedSurge((t - ASCENT_STEP_2_END) / (ASCENT_STEP_3_END - ASCENT_STEP_2_END));
            heightOffset = Mth.lerp(u, 150.0, 340.0);
            backPull = Mth.lerp(u, 0.4, 0.0);
            pitchDeg = Mth.lerp(u, 88.6f, 89.0f);
        } else if (t < DESCENT_STEP_1_START) {
            heightOffset = 340.0;
            pitchDeg = 89.0f;
        } else if (t < DESCENT_STEP_1_END) {
            float u = smoothSteppedSurge((t - DESCENT_STEP_1_START) / (DESCENT_STEP_1_END - DESCENT_STEP_1_START));
            heightOffset = Mth.lerp(u, 340.0, 136.0);
            backPull = Mth.lerp(u, 0.0, 0.4);
            pitchDeg = Mth.lerp(u, 89.0f, 88.5f);
        } else if (t < DESCENT_STEP_2_END) {
            float u = smoothSteppedSurge((t - DESCENT_STEP_1_END) / (DESCENT_STEP_2_END - DESCENT_STEP_1_END));
            heightOffset = Mth.lerp(u, 136.0, 42.0);
            backPull = Mth.lerp(u, 0.4, 0.9);
            pitchDeg = Mth.lerp(u, 88.5f, 85.0f);
        } else if (t < DESCENT_STEP_3_END) {
            float u = smoothSteppedSurge((t - DESCENT_STEP_2_END) / (DESCENT_STEP_3_END - DESCENT_STEP_2_END));
            heightOffset = Mth.lerp(u, 42.0, 8.5);
            backPull = Mth.lerp(u, 0.9, 1.2);
            pitchDeg = Mth.lerp(u, 85.0f, 72.0f);
        } else {
            float u = easeInOutCubic((t - DESCENT_STEP_3_END) / (TOTAL_DURATION_SEC - DESCENT_STEP_3_END));
            heightOffset = Mth.lerp(u, 8.5, 0.0);
            backPull = Mth.lerp(u, 1.2, 0.0);
            pitchDeg = Mth.lerp(u, 72.0f, 0.0f);
        }

        float altitudeRatio = Mth.clamp((float) (heightOffset / 340.0), 0.0f, 1.0f);
        float orbitalYawSweep = (toPlanet9 ? 7.5f : -7.5f) * Mth.sin(altitudeRatio * Mth.PI);
        float currentYaw = lockedYaw + orbitalYawSweep;
        float yawRad = (float) Math.toRadians(currentYaw);
        double offsetX = Math.sin(yawRad) * backPull;
        double offsetZ = -Math.cos(yawRad) * backPull;

        outXYZ[0] = anchorX + offsetX;
        outXYZ[1] = anchorY + heightOffset;
        outXYZ[2] = anchorZ + offsetZ;
        outYawPitch[0] = currentYaw;
        outYawPitch[1] = pitchDeg;
        return true;
    }

    private static void playCleanCue(SoundEvent sound, float volume, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.level != null && mc.player != null) {
            mc.level.playLocalSound(
                    mc.player.getX(), mc.player.getY() + 1.0, mc.player.getZ(),
                    sound, SoundSource.AMBIENT,
                    volume, pitch, false
            );
        }
    }

    /**
     * Velvety GTA-style orbital tier impulse: rhythmic surge followed by a gentle aerial float
     * without harsh staccato cuts or screen shake jolts.
     */
    private static float smoothSteppedSurge(float raw) {
        float x = Mth.clamp(raw, 0.0f, 1.0f);
        float impulse = smoothstep(0.0f, 0.80f, x);
        float expSurge = 1.0f - (float) Math.pow(1.0f - impulse, 3.0f);
        float gentleFloat = x;
        return Mth.clamp(0.76f * expSurge + 0.24f * gentleFloat, 0.0f, 1.0f);
    }

    private static float easeInOutCubic(float t) {
        float x = Mth.clamp(t, 0.0f, 1.0f);
        return x < 0.5f ? 4.0f * x * x * x : 1.0f - (float) Math.pow(-2.0f * x + 2.0f, 3.0) * 0.5f;
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = Mth.clamp((x - edge0) / Math.max(1.0e-5f, edge1 - edge0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }
}
