package com.secretfire.client;

import net.minecraft.util.Mth;

/**
 * Lightweight dependency-free trauma-based camera shake, visual FOV impact punch, and
 * Ak Siper shield recoil controller for dramatic Secret Fire moments.
 */
public final class ClientScreenShake {
    private static float trauma = 0.0f;
    private static float ambientFloor = 0.0f;
    private static float quakeIntensity = 0.0f;
    private static float quakeElapsedSec = 0.0f;
    private static float quakeDurationSec = 0.0f;
    private static float fovKickDeg = 0.0f;
    private static float rollImpulseDeg = 0.0f;
    private static float pitchDipDeg = 0.0f;
    private static float shieldRecoil = 0.0f;
    private static long lastShakeNanos = 0L;
    private static long lastFovNanos = 0L;
    private static long lastRollNanos = 0L;
    private static long lastPitchDipNanos = 0L;
    private static long lastRecoilNanos = 0L;
    private static float elapsedSec = 0.0f;

    private ClientScreenShake() {
    }

    public static void trigger(float amount) {
        if (amount <= 0.0f) {
            return;
        }
        trauma = Mth.clamp(trauma + amount, 0.0f, 1.0f);
        if (lastShakeNanos == 0L) {
            lastShakeNanos = System.nanoTime();
        }
    }

    /**
     * Smoothly sets a continuous minimum trauma floor (e.g. meteor atmospheric entry rumble)
     * without discrete sawtooth spikes. Pass 0 to release.
     */
    public static void setAmbientTraumaFloor(float floor) {
        ambientFloor = Mth.clamp(floor, 0.0f, 0.65f);
        if (ambientFloor > 0.002f && lastShakeNanos == 0L) {
            lastShakeNanos = System.nanoTime();
        }
    }

    /**
     * Fires a trauma pulse paired with a brief visual-only FOV impulse (negative = zoom punch,
     * positive = shockwave widen) that decays independently over real time.
     */
    public static void triggerImpact(float traumaAmount, float fovImpulseDeg) {
        trigger(traumaAmount);
        if (Math.abs(fovImpulseDeg) > 0.001f) {
            fovKickDeg = Mth.clamp(fovKickDeg + fovImpulseDeg, -8.5f, 8.5f);
            if (lastFovNanos == 0L) {
                lastFovNanos = System.nanoTime();
            }
        }
    }

    /**
     * Fires a trauma pulse paired with a visual-only FOV impulse and directional camera roll
     * impulse (degrees) that all decay independently over real wall-clock time.
     */
    public static void triggerDirectionalImpact(float traumaAmount, float fovImpulseDeg, float rollDeg) {
        triggerImpact(traumaAmount, fovImpulseDeg);
        if (Math.abs(rollDeg) > 0.001f) {
            rollImpulseDeg = Mth.clamp(rollImpulseDeg + rollDeg, -4.5f, 4.5f);
            if (lastRollNanos == 0L) {
                lastRollNanos = System.nanoTime();
            }
        }
    }

    /**
     * Triggers a sharp downward pitch dip impulse (positive degrees = camera dips down)
     * for heavy ground-slam impacts, decaying exponentially back to zero.
     */
    public static void triggerVerticalDip(float pitchDownDeg) {
        if (Math.abs(pitchDownDeg) <= 0.001f) {
            return;
        }
        pitchDipDeg = Mth.clamp(pitchDipDeg + pitchDownDeg, -6.0f, 6.0f);
        if (lastPitchDipNanos == 0L) {
            lastPitchDipNanos = System.nanoTime();
        }
    }

    /**
     * Triggers a massive multi-phase seismic earthquake (initial P-wave jolt, rolling S-wave heave,
     * and secondary aftershocks) paired with a heavy FOV shockwave punch.
     */
    public static void triggerEarthquake(float intensity, float durationSec) {
        if (intensity <= 0.0f || durationSec <= 0.05f) {
            return;
        }
        quakeIntensity = Mth.clamp(Math.max(quakeIntensity, intensity), 0.0f, 1.15f);
        quakeDurationSec = Math.max(quakeDurationSec - quakeElapsedSec, durationSec);
        quakeElapsedSec = 0.0f;
        triggerImpact(Math.min(1.0f, 0.80f * intensity), 5.2f * Math.min(1.1f, intensity));
        if (lastShakeNanos == 0L) {
            lastShakeNanos = System.nanoTime();
        }
    }

    /**
     * Triggers a brief first-person Ak Siper shield block/parry recoil pulse.
     */
    public static void triggerShieldRecoil(boolean parry) {
        shieldRecoil = Mth.clamp(Math.max(shieldRecoil, parry ? 1.0f : 0.52f), 0.0f, 1.0f);
        if (lastRecoilNanos == 0L) {
            lastRecoilNanos = System.nanoTime();
        }
    }

    public static void reset() {
        trauma = 0.0f;
        ambientFloor = 0.0f;
        quakeIntensity = 0.0f;
        quakeElapsedSec = 0.0f;
        quakeDurationSec = 0.0f;
        fovKickDeg = 0.0f;
        rollImpulseDeg = 0.0f;
        pitchDipDeg = 0.0f;
        shieldRecoil = 0.0f;
        lastShakeNanos = 0L;
        lastFovNanos = 0L;
        lastRollNanos = 0L;
        lastPitchDipNanos = 0L;
        lastRecoilNanos = 0L;
        elapsedSec = 0.0f;
    }

    /**
     * Returns [yawOffsetDeg, pitchOffsetDeg] and decays trauma + earthquake waves smoothly over real time.
     */
    public static float[] sampleAndDecay() {
        long now = System.nanoTime();
        if (lastShakeNanos == 0L) {
            lastShakeNanos = now;
        }
        float dt = Mth.clamp((now - lastShakeNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastShakeNanos = now;

        float dipOffset = sampleVerticalDip(now);

        float quakeAmp = 0.0f;
        if (quakeDurationSec > 0.0f && quakeIntensity > 0.001f) {
            quakeElapsedSec += dt;
            if (quakeElapsedSec >= quakeDurationSec) {
                quakeIntensity = 0.0f;
                quakeElapsedSec = 0.0f;
                quakeDurationSec = 0.0f;
            } else {
                float p = quakeElapsedSec / quakeDurationSec;
                float mainFade = (1.0f - p) * (1.0f - p);
                float aftershock1 = (float) Math.exp(-Math.pow((p - 0.24f) / 0.08f, 2.0)) * 0.62f;
                float aftershock2 = (float) Math.exp(-Math.pow((p - 0.56f) / 0.09f, 2.0)) * 0.38f;
                quakeAmp = quakeIntensity * Mth.clamp(mainFade + aftershock1 + aftershock2, 0.0f, 1.35f);
            }
        }

        float effectiveTrauma = Math.max(trauma, ambientFloor);
        if (effectiveTrauma <= 0.002f && quakeAmp <= 0.002f) {
            trauma = 0.0f;
            float scale = com.secretfire.config.SecretFireConfig.get().getCameraShakeScale();
            if (scale > 0.001f && Math.abs(dipOffset) > 0.005f) {
                return new float[]{0.0f, dipOffset * scale};
            }
            return null;
        }

        elapsedSec += dt;
        float shake = effectiveTrauma * effectiveTrauma;
        float maxAngleDeg = 2.75f * shake;
        float yawOffset = (Mth.sin(elapsedSec * 43.0f) * 0.55f
                + Mth.cos(elapsedSec * 71.0f) * 0.30f
                + Mth.sin(elapsedSec * 113.0f) * 0.15f) * maxAngleDeg;
        float pitchOffset = (Mth.cos(elapsedSec * 49.0f) * 0.55f
                + Mth.sin(elapsedSec * 83.0f) * 0.30f
                + Mth.cos(elapsedSec * 127.0f) * 0.15f) * maxAngleDeg + dipOffset;

        if (quakeAmp > 0.002f) {
            float quakeDeg = 3.6f * quakeAmp;
            yawOffset += (Mth.sin(elapsedSec * 14.5f) * 0.50f
                    + Mth.cos(elapsedSec * 27.0f) * 0.32f
                    + Mth.sin(elapsedSec * 51.0f) * 0.18f) * quakeDeg;
            pitchOffset += (Mth.cos(elapsedSec * 11.5f) * 0.55f
                    + Mth.sin(elapsedSec * 23.0f) * 0.28f
                    + Mth.cos(elapsedSec * 44.0f) * 0.17f) * quakeDeg;
        }

        trauma = Math.max(0.0f, trauma - dt * 1.85f);
        float scale = com.secretfire.config.SecretFireConfig.get().getCameraShakeScale();
        if (scale <= 0.001f) {
            return null;
        }
        return new float[]{yawOffset * scale, pitchOffset * scale};
    }

    /**
     * Samples and exponentially decays the directional camera roll impulse in degrees.
     */
    public static float sampleRollDeg() {
        long now = System.nanoTime();
        if (lastRollNanos == 0L) {
            lastRollNanos = now;
        }
        float dt = Mth.clamp((now - lastRollNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastRollNanos = now;

        if (Math.abs(rollImpulseDeg) <= 0.005f) {
            rollImpulseDeg = 0.0f;
            return 0.0f;
        }
        float current = rollImpulseDeg;
        rollImpulseDeg *= (float) Math.exp(-dt * 11.5);
        if (Math.abs(rollImpulseDeg) <= 0.005f) {
            rollImpulseDeg = 0.0f;
        }
        return current * com.secretfire.config.SecretFireConfig.get().getCameraShakeScale();
    }

    private static float sampleVerticalDip(long now) {
        if (lastPitchDipNanos == 0L) {
            lastPitchDipNanos = now;
        }
        float dt = Mth.clamp((now - lastPitchDipNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastPitchDipNanos = now;

        if (Math.abs(pitchDipDeg) <= 0.008f) {
            pitchDipDeg = 0.0f;
            return 0.0f;
        }
        float current = pitchDipDeg;
        pitchDipDeg *= (float) Math.exp(-dt * 14.5);
        if (Math.abs(pitchDipDeg) <= 0.008f) {
            pitchDipDeg = 0.0f;
        }
        return current;
    }

    /**
     * Samples and exponentially decays the visual-only impact FOV kick in degrees.
     */
    public static float sampleFovKick() {
        long now = System.nanoTime();
        if (lastFovNanos == 0L) {
            lastFovNanos = now;
        }
        float dt = Mth.clamp((now - lastFovNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastFovNanos = now;

        if (Math.abs(fovKickDeg) <= 0.02f) {
            fovKickDeg = 0.0f;
            return 0.0f;
        }
        float current = fovKickDeg;
        fovKickDeg *= (float) Math.exp(-dt * 12.5);
        return current * com.secretfire.config.SecretFireConfig.get().getCameraShakeScale();
    }

    /**
     * Samples and decays the Ak Siper first-person block/parry recoil envelope [0..1].
     */
    public static float sampleShieldRecoil() {
        long now = System.nanoTime();
        if (lastRecoilNanos == 0L) {
            lastRecoilNanos = now;
        }
        float dt = Mth.clamp((now - lastRecoilNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastRecoilNanos = now;

        if (shieldRecoil <= 0.005f) {
            shieldRecoil = 0.0f;
            return 0.0f;
        }
        float current = shieldRecoil;
        shieldRecoil = Math.max(0.0f, shieldRecoil - dt * 4.4f);
        return current;
    }
}
