package com.secretfire.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Provides a gentle initial 0.56s quintic ease-out turn toward the Secret Fire core
 * when Communion starts, unlocking immediately whenever the player moves the mouse.
 * Camera FOV narrowing follows ClientTranceState's unified 1.2s cubic ease-in-out curve.
 */
public final class ClientCameraFocus {
    private static final double FOCUS_DURATION_MS = 560.0;
    private static final float DEADBAND_DEG = 1.25f;

    private static boolean focusing = false;
    private static BlockPos focusedFirePos = null;
    private static Vec3 targetWorldPos = null;
    private static long rotStartNanos = 0L;
    private static boolean hasStartAngles = false;
    private static float startYaw = 0.0f;
    private static float startPitch = 0.0f;

    private ClientCameraFocus() {}

    public static void beginFocus(BlockPos firePos) {
        if (firePos == null) {
            return;
        }
        focusedFirePos = firePos.immutable();
        targetWorldPos = Vec3.atCenterOf(firePos).add(0.0, 0.58, 0.0);
        focusing = true;
        rotStartNanos = System.nanoTime();
        hasStartAngles = false;
    }

    public static void unlockOnMouseMove() {
        if (focusing) {
            focusing = false;
            hasStartAngles = false;
        }
    }

    public static void endFocus() {
        focusing = false;
        focusedFirePos = null;
        hasStartAngles = false;
    }

    public static void reset() {
        focusing = false;
        focusedFirePos = null;
        targetWorldPos = null;
        hasStartAngles = false;
    }

    public static boolean isFocusing() {
        return focusing;
    }

    public static RotationResult computeInterpolatedRotation(
            Vec3 cameraPos,
            float currentYaw,
            float currentPitch
    ) {
        if (!focusing || targetWorldPos == null) {
            return null;
        }
        double elapsedMs = Math.max(0.0, (System.nanoTime() - rotStartNanos) / 1_000_000.0);
        if (elapsedMs >= FOCUS_DURATION_MS) {
            // Release after initial orientation so free look works without constraint
            focusing = false;
            hasStartAngles = false;
            return null;
        }

        double dx = targetWorldPos.x - cameraPos.x;
        double dy = targetWorldPos.y - cameraPos.y;
        double dz = targetWorldPos.z - cameraPos.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        float targetPitch = Mth.clamp((float) (-Mth.atan2(dy, horiz) * (180.0 / Math.PI)), -89.0f, 89.0f);

        if (!hasStartAngles) {
            float initialYawDiff = Math.abs(Mth.wrapDegrees(targetYaw - currentYaw));
            float initialPitchDiff = Math.abs(targetPitch - currentPitch);
            if (initialYawDiff < DEADBAND_DEG && initialPitchDiff < DEADBAND_DEG) {
                focusing = false;
                return null;
            }
            startYaw = currentYaw;
            startPitch = currentPitch;
            hasStartAngles = true;
        }

        float t = (float) Mth.clamp(elapsedMs / FOCUS_DURATION_MS, 0.0, 1.0);
        float eased = easeOutQuint(t);

        float deltaYaw = Mth.wrapDegrees(targetYaw - startYaw);
        float yaw = startYaw + deltaYaw * eased;
        float pitch = Mth.lerp(eased, startPitch, targetPitch);

        Minecraft mc = Minecraft.getInstance();
        Entity player = mc.player;
        if (player != null) {
            player.setYRot(yaw);
            player.setXRot(pitch);
            player.yRotO = yaw;
            player.xRotO = pitch;
        }
        return new RotationResult(yaw, pitch);
    }

    private static float easeOutQuint(float t) {
        float inv = 1.0f - Mth.clamp(t, 0.0f, 1.0f);
        float inv2 = inv * inv;
        return 1.0f - (inv2 * inv2 * inv);
    }

    public record RotationResult(float yaw, float pitch) {}
}
