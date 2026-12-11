package com.secretfire.client;

import com.secretfire.network.BossCombatFxPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Client-side combat game-feel coordinator for boss impacts:
 * - Smooth distance-attenuated trauma shake, directional camera roll, vertical slam dip, and FOV punch
 * - Overlapping-safe 3-render-frame (<= 55ms wall-clock capped) camera hitstop while shake decays in real time
 * - Delegates overhead ground slams to TectonicDebrisManager for 16x16 voxel earth eruptions
 */
public final class CombatFeelManager {
    private static final double MAX_ATTEN_DIST = 38.0;
    private static final float ATTEN_POWER = 1.3f;
    private static final long HITSTOP_COOLDOWN_NANOS = 120_000_000L;

    private static int hitstopFramesRemaining = 0;
    private static long hitstopDeadlineNanos = 0L;
    private static long lastHitstopTriggerNanos = 0L;
    private static float frozenPartialTick = -1.0f;
    private static float alternatingRollSign = 1.0f;

    private CombatFeelManager() {
    }

    public static void onCombatFxPacket(BossCombatFxPayload payload) {
        if (payload == null || ClientCosmicVisionState.isActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        LocalPlayer player = mc.player;
        double dist = Math.sqrt(player.distanceToSqr(payload.x(), payload.y(), payload.z()));
        float linear = Mth.clamp(1.0f - (float) (dist / MAX_ATTEN_DIST), 0.0f, 1.0f);
        float atten = (float) Math.pow(linear, ATTEN_POWER);

        float rawIntensity = payload.intensity();
        float intensityScale = rawIntensity > 0.001f ? Mth.clamp(rawIntensity, 0.5f, 1.5f) : 1.0f;
        float rollDir = computeDirectionalRollSign(player, payload.x(), payload.z());

        switch (payload.eventKind()) {
            case BossCombatFxPayload.EVENT_HEAVY_STEP -> {
                if (atten > 0.005f) {
                    ClientScreenShake.trigger(0.08f * intensityScale * atten);
                }
            }
            case BossCombatFxPayload.EVENT_WHIP_CRACK -> {
                if (atten > 0.005f) {
                    ClientScreenShake.triggerDirectionalImpact(
                            0.18f * atten,
                            -0.8f * atten,
                            rollDir * 0.8f * atten
                    );
                }
            }
            case BossCombatFxPayload.EVENT_WIDE_CLEAVE -> {
                if (atten > 0.005f) {
                    ClientScreenShake.triggerDirectionalImpact(
                            0.30f * atten,
                            1.2f * atten,
                            rollDir * 1.4f * atten
                    );
                }
            }
            case BossCombatFxPayload.EVENT_OVERHEAD_SLAM -> {
                if (atten > 0.005f) {
                    ClientScreenShake.triggerDirectionalImpact(
                            0.65f * atten,
                            2.6f * atten,
                            rollDir * 1.25f * atten
                    );
                    ClientScreenShake.triggerVerticalDip(2.2f * atten);
                }
                if (dist <= 16.0) {
                    triggerHitstop(2, 42_000_000L);
                }
                if (dist <= 48.0) {
                    TectonicDebrisManager.spawnGroundEruption(
                            payload.x(),
                            payload.y(),
                            payload.z(),
                            payload.blockStateId(),
                            payload.intensity()
                    );
                }
            }
            case BossCombatFxPayload.EVENT_STAGGER_BREAK -> {
                if (atten > 0.005f) {
                    ClientScreenShake.triggerImpact(0.55f * atten, -2.2f * atten);
                }
                if (dist <= 18.0) {
                    triggerHitstop(2, 42_000_000L);
                }
            }
            case BossCombatFxPayload.EVENT_SHIELD_CLASH -> {
                if (atten > 0.005f) {
                    ClientScreenShake.triggerImpact(0.42f * atten, -1.8f * atten);
                }
                if (dist <= 10.0) {
                    triggerHitstop(2, 42_000_000L);
                }
            }
            default -> {
            }
        }
    }

    /**
     * Initiates a brief camera partial-tick freeze capped strictly by both frame count and real-time deadline.
     * Overlapping hits inside the active window or cooldown are ignored so multi-hits never lock the game.
     */
    public static void triggerHitstop(int frames, long maxDurationNanos) {
        if (frames <= 0 || maxDurationNanos <= 0L) {
            return;
        }
        long now = System.nanoTime();
        if (isHitstopFrozen() || (lastHitstopTriggerNanos != 0L && (now - lastHitstopTriggerNanos) < HITSTOP_COOLDOWN_NANOS)) {
            return;
        }
        hitstopFramesRemaining = frames;
        hitstopDeadlineNanos = now + maxDurationNanos;
        lastHitstopTriggerNanos = now;
        frozenPartialTick = -1.0f;
    }

    public static void tickClient() {
        if (hitstopFramesRemaining > 0 && System.nanoTime() >= hitstopDeadlineNanos) {
            clearHitstop();
        }
    }

    public static void onRenderFrame() {
        if (hitstopFramesRemaining <= 0) {
            return;
        }
        if (System.nanoTime() >= hitstopDeadlineNanos) {
            clearHitstop();
            return;
        }
        hitstopFramesRemaining--;
        if (hitstopFramesRemaining <= 0) {
            clearHitstop();
        }
    }

    public static boolean isHitstopFrozen() {
        if (hitstopFramesRemaining <= 0) {
            return false;
        }
        if (System.nanoTime() >= hitstopDeadlineNanos) {
            clearHitstop();
            return false;
        }
        return true;
    }

    public static float adjustPartialTick(float rawPartialTick) {
        if (!isHitstopFrozen()) {
            return rawPartialTick;
        }
        if (frozenPartialTick < 0.0f) {
            frozenPartialTick = Mth.clamp(rawPartialTick, 0.0f, 1.0f);
        }
        return frozenPartialTick;
    }

    public static void reset() {
        clearHitstop();
        lastHitstopTriggerNanos = 0L;
        alternatingRollSign = 1.0f;
    }

    private static void clearHitstop() {
        hitstopFramesRemaining = 0;
        hitstopDeadlineNanos = 0L;
        frozenPartialTick = -1.0f;
    }

    private static float computeDirectionalRollSign(LocalPlayer player, double fxX, double fxZ) {
        Vec3 look = player.getLookAngle();
        double flatLenSq = look.x * look.x + look.z * look.z;
        if (flatLenSq > 1.0E-4) {
            double invLen = 1.0 / Math.sqrt(flatLenSq);
            double rightX = -look.z * invLen;
            double rightZ = look.x * invLen;
            double dx = fxX - player.getX();
            double dz = fxZ - player.getZ();
            double dLenSq = dx * dx + dz * dz;
            if (dLenSq > 0.25) {
                double dInv = 1.0 / Math.sqrt(dLenSq);
                double rightDot = rightX * dx * dInv + rightZ * dz * dInv;
                if (Math.abs(rightDot) > 0.22) {
                    return rightDot >= 0.0 ? 1.0f : -1.0f;
                }
            }
        }
        float sign = alternatingRollSign;
        alternatingRollSign = -alternatingRollSign;
        return sign;
    }
}
