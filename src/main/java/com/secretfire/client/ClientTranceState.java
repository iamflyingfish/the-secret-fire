package com.secretfire.client;

import net.minecraft.util.Mth;

/**
 * Tracks the client-side Secret Fire trance progress (0.0f..1.0f) over a smooth 1.2s
 * cubic ease-in-out curve synchronized across fog density, golden sky dome opacity,
 * camera FOV zoom, and layered cosmic resonance audio.
 */
public final class ClientTranceState {
    private static final float TRANSITION_SECONDS = 1.2f;

    private static boolean persistent = false;
    private static int remainingTicks = 0;
    private static int stuckPersistentTicks = 0;
    private static float tranceProgress = 0.0f;
    private static float easedIntensity = 0.0f;
    private static long lastFrameNanos = 0L;

    private ClientTranceState() {
    }

    public static void begin(int durationTicks) {
        stuckPersistentTicks = 0;
        if (durationTicks < 0) {
            persistent = true;
            remainingTicks = 0;
        } else if (durationTicks == 0) {
            persistent = false;
            remainingTicks = 0;
        } else {
            persistent = false;
            remainingTicks = durationTicks;
        }
    }

    public static void reset() {
        persistent = false;
        remainingTicks = 0;
        stuckPersistentTicks = 0;
        tranceProgress = 0.0f;
        easedIntensity = 0.0f;
        lastFrameNanos = 0L;
    }

    public static void tick() {
        if (!persistent && remainingTicks > 0) {
            remainingTicks--;
        }
        if (persistent && !ClientCommunionState.isActive() && !ClientCosmicVisionState.isActive()) {
            stuckPersistentTicks++;
            if (stuckPersistentTicks > 10) {
                persistent = false;
                stuckPersistentTicks = 0;
            }
        } else {
            stuckPersistentTicks = 0;
        }
    }

    /**
     * Advances linear tranceProgress over 1.2s and maps it via cubic ease-in-out.
     */
    public static float advanceFrame() {
        long now = System.nanoTime();
        float dtSeconds;
        if (lastFrameNanos == 0L) {
            dtSeconds = 1.0f / 60.0f;
        } else {
            dtSeconds = (now - lastFrameNanos) / 1_000_000_000.0f;
        }
        lastFrameNanos = now;
        dtSeconds = Mth.clamp(dtSeconds, 0.0f, 0.1f);

        float step = dtSeconds / TRANSITION_SECONDS;
        if (isTranceActive()) {
            tranceProgress = Math.min(1.0f, tranceProgress + step);
        } else {
            tranceProgress = Math.max(0.0f, tranceProgress - step);
        }
        easedIntensity = easeInOutCubic(tranceProgress);
        return easedIntensity;
    }

    public static float getProgress() {
        return tranceProgress;
    }

    public static float getIntensity() {
        return easedIntensity;
    }

    public static boolean isTranceActive() {
        return persistent || remainingTicks > 0 || ClientCommunionState.isActive() || ClientCosmicVisionState.isActive();
    }

    public static boolean isMutedWorld() {
        return isTranceActive();
    }

    private static float easeInOutCubic(float t) {
        float x = Mth.clamp(t, 0.0f, 1.0f);
        if (x < 0.5f) {
            return 4.0f * x * x * x;
        }
        float inv = -2.0f * x + 2.0f;
        return 1.0f - (inv * inv * inv) * 0.5f;
    }
}
