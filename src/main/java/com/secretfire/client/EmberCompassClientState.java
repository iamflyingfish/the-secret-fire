package com.secretfire.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemStack;

/**
 * Client-side spring-damped angular state for the Polar Needle (secretfire:ember_compass).
 * Maps relative bearing to [0.0, 1.0), where 0.0 points straight ahead (frame 00)
 * and increases clockwise over 32 rendered frames.
 */
public final class EmberCompassClientState {
    private static final float MAX_MAGNETIC_DEVIATION_TURNS = 25.0f / 360.0f;
    private static final float SPRING_STIFFNESS = 0.26f;
    private static final float SPRING_DAMPING = 0.68f;
    private static final float IDLE_SPIN_SPEED = 0.014f;

    private static volatile boolean hasTarget = false;
    private static volatile double targetX = 0.0;
    private static volatile double targetZ = 0.0;
    private static volatile String targetLabel = "";

    private static float currentAngle = 0.0f;
    private static float prevAngle = 0.0f;
    private static float angularVelocity = 0.0f;
    private static float idleSpinAngle = 0.0f;
    private static long tickCounter = 0L;
    private static double noisePhase = 0.37;

    private EmberCompassClientState() {
    }

    public static void updateTarget(boolean active, double x, double z, String label) {
        label = com.secretfire.text.Tx.resolve(label);
        hasTarget = active;
        targetX = x;
        targetZ = z;
        targetLabel = label != null ? label : "";
    }

    public static void reset() {
        hasTarget = false;
        targetX = 0.0;
        targetZ = 0.0;
        targetLabel = "";
        angularVelocity = 0.0f;
    }

    public static String getTargetLabel() {
        return targetLabel;
    }

    public static void tickClient(Minecraft client) {
        if (client == null || client.player == null || client.level == null) {
            return;
        }
        tickCounter++;
        prevAngle = currentAngle;

        if (!hasTarget) {
            idleSpinAngle = Mth.positiveModulo(idleSpinAngle + IDLE_SPIN_SPEED, 1.0f);
            currentAngle = idleSpinAngle;
            angularVelocity = 0.0f;
            return;
        }

        float desired = computeRelativeAngle(
                client.player.getX(),
                client.player.getZ(),
                client.player.getYRot(),
                targetX,
                targetZ
        );

        float magneticInterference = ClientDeadEarthState.getMagneticInterference();
        boolean inMagneticCanyons = ClientDeadEarthState.isInSubBiome(ClientDeadEarthState.MAGNETIC_CANYONS_KEY);
        if (inMagneticCanyons || magneticInterference > 0.35f) {
            float strength = inMagneticCanyons ? Math.max(0.88f, magneticInterference) : Mth.clamp(magneticInterference, 0.45f, 1.0f);
            float sine = Mth.sin(tickCounter * 0.31f) * 0.62f + Mth.sin(tickCounter * 0.79f + 1.3f) * 0.23f;
            noisePhase = (noisePhase * 1.61803398875 + 0.37) % 1.0;
            float jitter = ((float) noisePhase * 2.0f - 1.0f) * 0.15f;
            desired = Mth.positiveModulo(desired + (sine + jitter) * (MAX_MAGNETIC_DEVIATION_TURNS * strength), 1.0f);
        }

        float diff = shortestSignedDelta(currentAngle, desired);
        angularVelocity = angularVelocity * SPRING_DAMPING + diff * SPRING_STIFFNESS;
        currentAngle = Mth.positiveModulo(currentAngle + angularVelocity, 1.0f);
    }

    public static float getNormalizedAngle(ItemStack stack, ClientLevel level, ItemOwner owner, int seed) {
        Minecraft mc = Minecraft.getInstance();
        if (owner == null || owner == mc.player) {
            float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
            float delta = shortestSignedDelta(prevAngle, currentAngle);
            return Mth.positiveModulo(prevAngle + delta * pt, 1.0f);
        }

        if (!hasTarget) {
            float offset = ((seed * 1327217883) & 0xFFFF) / 65536.0f;
            return Mth.positiveModulo(idleSpinAngle + offset, 1.0f);
        }

        var pos = owner.position();
        float yaw = owner.getVisualRotationYInDegrees();
        return computeRelativeAngle(pos.x, pos.z, yaw, targetX, targetZ);
    }

    private static float computeRelativeAngle(double posX, double posZ, float yawDeg, double dstX, double dstZ) {
        double dx = dstX - posX;
        double dz = dstZ - posZ;
        if (dx * dx + dz * dz < 1.0E-5) {
            return 0.0f;
        }
        double yawRad = Math.toRadians(yawDeg);
        // Forward horizontal vector in Minecraft: (-sin(yaw), cos(yaw))
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        // Clockwise 90-degree right vector: (-fz, fx)
        double rx = -fz;
        double rz = fx;

        double forwardDot = dx * fx + dz * fz;
        double rightDot = dx * rx + dz * rz;
        double relTurns = Math.atan2(rightDot, forwardDot) / (Math.PI * 2.0);
        return Mth.positiveModulo((float) relTurns, 1.0f);
    }

    private static float shortestSignedDelta(float from, float to) {
        float diff = to - from;
        if (diff > 0.5f) {
            diff -= 1.0f;
        } else if (diff < -0.5f) {
            diff += 1.0f;
        }
        return diff;
    }
}
