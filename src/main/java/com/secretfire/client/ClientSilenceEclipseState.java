package com.secretfire.client;

import com.secretfire.network.SilenceEclipsePayload;
import net.minecraft.util.Mth;

/**
 * Client-side smoothed atmospheric state for the Great Eclipse (Büyük Tutulma).
 */
public final class ClientSilenceEclipseState {
    private static String phase = "Dormant";
    private static float targetIntensity = 0.0f;
    private static float smoothIntensity = 0.0f;
    private static int remainingTicks = 0;
    private static boolean cleared = false;
    private static long lastFrameNanos = 0L;

    private ClientSilenceEclipseState() {
    }

    public static void handleSync(SilenceEclipsePayload payload) {
        if (payload == null) {
            return;
        }
        phase = payload.phase() != null ? payload.phase() : "Dormant";
        targetIntensity = Mth.clamp(payload.silenceIntensity(), 0.0f, 1.0f);
        remainingTicks = Math.max(0, payload.remainingTicks());
        cleared = payload.cleared();
    }

    public static void tickClient() {
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.05f : Mth.clamp((now - lastFrameNanos) / 1_000_000_000.0f, 0.0f, 0.1f);
        lastFrameNanos = now;
        float alpha = 1.0f - (float) Math.exp(-dt * 2.2f);
        smoothIntensity = Mth.lerp(alpha, smoothIntensity, targetIntensity);
        if (Math.abs(smoothIntensity) < 0.002f && targetIntensity <= 0.002f) {
            smoothIntensity = 0.0f;
        }
    }

    public static float getSilenceIntensity() {
        return Mth.clamp(smoothIntensity, 0.0f, 1.0f);
    }

    public static String getPhase() {
        return phase;
    }

    public static int getRemainingTicks() {
        return remainingTicks;
    }

    public static boolean isCleared() {
        return cleared;
    }

    public static void reset() {
        phase = "Dormant";
        targetIntensity = 0.0f;
        smoothIntensity = 0.0f;
        remainingTicks = 0;
        cleared = false;
        lastFrameNanos = 0L;
    }
}
