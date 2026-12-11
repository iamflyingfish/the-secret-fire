package com.secretfire.client;

import net.minecraft.util.Mth;

/**
 * Tracks the currently active Secret Fire HUD subtitle with smooth frame-rate
 * fade-in, hold, and fade-out timing, and immediate fade-out on fire break/extinguish.
 */
public final class ClientWhisperSubtitle {
    private static String currentText = "";
    private static long startNanos = 0L;
    private static double fadeInSec = 0.7;
    private static double staySec = 2.0;
    private static double fadeOutSec = 0.7;

    private ClientWhisperSubtitle() {
    }

    public static void show(String text, int fadeInTicks, int stayTicks, int fadeOutTicks) {
        text = com.secretfire.text.Tx.resolve(text);
        if (text == null || text.isBlank()) {
            clear();
            return;
        }
        currentText = text.trim();
        startNanos = System.nanoTime();
        fadeInSec = Math.max(0.15, fadeInTicks / 20.0);
        staySec = Math.max(0.25, stayTicks / 20.0);
        fadeOutSec = Math.max(0.20, fadeOutTicks / 20.0);
    }

    public static void clear() {
        if (currentText.isEmpty()) {
            return;
        }
        // If still visible, transition smoothly to a quick 0.25s fade-out rather than snapping
        double elapsedSec = (System.nanoTime() - startNanos) / 1_000_000_000.0;
        double currentAlpha = computeAlphaAt(elapsedSec);
        if (currentAlpha <= 0.02) {
            reset();
            return;
        }
        startNanos = System.nanoTime();
        fadeInSec = 0.0;
        staySec = 0.0;
        fadeOutSec = Math.max(0.12, 0.25 * currentAlpha);
    }

    public static void reset() {
        currentText = "";
        startNanos = 0L;
    }

    public static String getCurrentText() {
        if (currentText.isEmpty()) {
            return "";
        }
        double elapsedSec = (System.nanoTime() - startNanos) / 1_000_000_000.0;
        if (elapsedSec >= fadeInSec + staySec + fadeOutSec) {
            currentText = "";
            return "";
        }
        return currentText;
    }

    public static float getAlpha() {
        if (currentText.isEmpty()) {
            return 0.0f;
        }
        double elapsedSec = (System.nanoTime() - startNanos) / 1_000_000_000.0;
        float alpha = (float) computeAlphaAt(elapsedSec);
        if (elapsedSec >= fadeInSec + staySec + fadeOutSec) {
            currentText = "";
            return 0.0f;
        }
        return alpha;
    }

    /** Returns smooth 0..1 cubic ease-out entrance progress over the first 0.24s for subtle vertical settle. */
    public static float getEntranceProgress() {
        if (currentText.isEmpty() || startNanos == 0L) {
            return 1.0f;
        }
        double elapsedSec = (System.nanoTime() - startNanos) / 1_000_000_000.0;
        double duration = Math.max(0.20, Math.min(0.36, fadeInSec));
        float t = Mth.clamp((float) (elapsedSec / duration), 0.0f, 1.0f);
        float inv = 1.0f - t;
        return 1.0f - inv * inv * inv;
    }

    private static double computeAlphaAt(double elapsedSec) {
        if (elapsedSec <= 0.0) {
            return fadeInSec <= 0.0 ? 1.0 : 0.0;
        }
        if (fadeInSec > 0.0 && elapsedSec < fadeInSec) {
            double t = elapsedSec / fadeInSec;
            // Smooth cubic ease-out entrance
            return 1.0 - Math.pow(1.0 - Mth.clamp(t, 0.0, 1.0), 3.0);
        }
        double afterFadeIn = elapsedSec - fadeInSec;
        if (afterFadeIn < staySec) {
            return 1.0;
        }
        double afterStay = afterFadeIn - staySec;
        if (fadeOutSec > 0.0 && afterStay < fadeOutSec) {
            double t = Mth.clamp(afterStay / fadeOutSec, 0.0, 1.0);
            return 1.0 - t * t * t;
        }
        return 0.0;
    }
}
