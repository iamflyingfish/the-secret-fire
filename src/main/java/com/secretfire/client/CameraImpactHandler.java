package com.secretfire.client;

import com.secretfire.item.SecretFireItems;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Handles Planet 9's 1.42x heavy-gravity first-person landing impact feel:
 * - Drops > 2.5 blocks trigger speed-proportional camera pitch dip, brief trauma recoil,
 *   heavy steel-boot basalt crunch audio, and kicked-up basalt dust/chips.
 * - Wearing SecretFireItems.KINETIC_BOOTS smoothly cushions the shock into a magnetic
 *   suspension hum (KINETIC_THRUST / INDUCTION_HUM) and a blue-amber thrust ring at the feet.
 */
public final class CameraImpactHandler {
    private static final double MIN_TRIGGER_DROP_BLOCKS = 2.5;

    private static boolean initialized = false;
    private static boolean wasOnGround = true;
    private static double prevY = 0.0;
    private static double peakFallDistance = 0.0;
    private static double trackedDropBlocks = 0.0;
    private static double peakDownSpeed = 0.0;
    private static long lastImpactMillis = 0L;

    private CameraImpactHandler() {
    }

    public static void reset() {
        initialized = false;
        wasOnGround = true;
        prevY = 0.0;
        peakFallDistance = 0.0;
        trackedDropBlocks = 0.0;
        peakDownSpeed = 0.0;
        lastImpactMillis = 0L;
    }

    public static void tickClient(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null || mc.isPaused()) {
            return;
        }
        LocalPlayer player = mc.player;
        if (!ClientDeadEarthState.isInDeadEarth()
                || player.isSpectator()
                || player.isUnderWater()
                || player.isInLava()
                || player.getAbilities().flying
                || player.isFallFlying()
                || player.onClimbable()
                || ClientCosmicVisionState.isActive()) {
            initialized = false;
            peakFallDistance = 0.0;
            trackedDropBlocks = 0.0;
            peakDownSpeed = 0.0;
            wasOnGround = true;
            return;
        }

        double curY = player.getY();
        if (!initialized) {
            initialized = true;
            wasOnGround = player.onGround();
            prevY = curY;
            return;
        }

        boolean onGround = player.onGround();
        if (!onGround) {
            double dy = prevY - curY;
            if (dy > 0.0) {
                trackedDropBlocks += dy;
            }
            peakFallDistance = Math.max(peakFallDistance, player.fallDistance);
            peakDownSpeed = Math.max(peakDownSpeed, -player.getDeltaMovement().y);
        } else if (!wasOnGround) {
            double totalDrop = Math.max(peakFallDistance, trackedDropBlocks);
            if (totalDrop > MIN_TRIGGER_DROP_BLOCKS && isSolidLandingSurface(mc, player)) {
                long nowMs = System.currentTimeMillis();
                if (nowMs - lastImpactMillis >= 220L) {
                    lastImpactMillis = nowMs;
                    triggerLandingFeedback(mc, player, totalDrop, peakDownSpeed);
                }
            }
            peakFallDistance = 0.0;
            trackedDropBlocks = 0.0;
            peakDownSpeed = 0.0;
        } else {
            peakFallDistance = 0.0;
            trackedDropBlocks = 0.0;
            peakDownSpeed = 0.0;
        }

        wasOnGround = onGround;
        prevY = curY;
    }

    private static boolean isSolidLandingSurface(Minecraft mc, LocalPlayer player) {
        BlockPos below = BlockPos.containing(player.getX(), player.getY() - 0.15, player.getZ());
        BlockState state = mc.level.getBlockState(below);
        return !state.is(Blocks.SLIME_BLOCK) && !state.is(Blocks.HONEY_BLOCK) && !state.is(Blocks.WATER);
    }

    private static void triggerLandingFeedback(Minecraft mc, LocalPlayer player, double dropBlocks, double downSpeed) {
        float speedFactor = Mth.clamp(
                (float) ((dropBlocks - MIN_TRIGGER_DROP_BLOCKS) / 6.2 + Math.max(0.0, downSpeed - 0.55) * 0.42),
                0.16f,
                1.0f
        );
        boolean hasKineticBoots = player.getItemBySlot(EquipmentSlot.FEET).is(SecretFireItems.KINETIC_BOOTS);
        double px = player.getX();
        double py = player.getY() + 0.06;
        double pz = player.getZ();
        RandomSource rng = player.getRandom();

        if (hasKineticBoots) {
            // Smooth magnetic suspension cushion: subtle dip, soft hum, and blue-amber thrust ring
            ClientScreenShake.triggerVerticalDip(0.55f + 0.65f * speedFactor);
            ClientScreenShake.triggerImpact(0.08f + 0.10f * speedFactor, -0.45f * speedFactor);
            if (mc.getSoundManager() != null) {
                mc.getSoundManager().play(new SecretFireSoundInstance(
                        SecretFireSounds.KINETIC_THRUST,
                        px, py, pz,
                        0.36f + 0.20f * speedFactor,
                        SecretFireSounds.varyPitch(0.88f),
                        false
                ));
                mc.getSoundManager().play(new SecretFireSoundInstance(
                        SecretFireSounds.INDUCTION_HUM,
                        px, py, pz,
                        0.18f + 0.10f * speedFactor,
                        0.92f,
                        false
                ));
            }
            ColorParticleOption cyanRing = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0x62E8FF);
            ColorParticleOption amberRing = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFA23A);
            int count = 14 + Math.round(8.0f * speedFactor);
            for (int i = 0; i < count; i++) {
                double ang = (i / (double) count) * Math.PI * 2.0;
                double rad = 0.45 + rng.nextDouble() * 0.25;
                double spd = 0.08 + 0.06 * speedFactor;
                mc.level.addParticle(
                        i % 2 == 0 ? cyanRing : amberRing,
                        px + Math.cos(ang) * rad,
                        py + 0.05,
                        pz + Math.sin(ang) * rad,
                        Math.cos(ang) * spd,
                        0.025 + rng.nextDouble() * 0.02,
                        Math.sin(ang) * spd
                );
            }
        } else {
            // Uncushioned 1.42x gravity slam: pronounced pitch dip, trauma recoil, heavy metallic boot thud, basalt dust
            ClientScreenShake.triggerVerticalDip(1.65f + 3.15f * speedFactor);
            ClientScreenShake.triggerImpact(0.24f + 0.44f * speedFactor, 1.15f * speedFactor);
            if (mc.getSoundManager() != null) {
                mc.getSoundManager().play(new SecretFireSoundInstance(
                        SecretFireSounds.HEAVY_BOOT_IMPACT,
                        px, py, pz,
                        0.55f + 0.35f * speedFactor,
                        SecretFireSounds.varyPitch(0.95f),
                        false
                ));
            }
            BlockParticleOption basaltChips = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState());
            int chipCount = 10 + Math.round(14.0f * speedFactor);
            for (int i = 0; i < chipCount; i++) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double rad = 0.22 + rng.nextDouble() * 0.48;
                double spd = 0.06 + rng.nextDouble() * (0.09 + 0.11 * speedFactor);
                mc.level.addParticle(
                        basaltChips,
                        px + Math.cos(ang) * rad,
                        py + 0.04,
                        pz + Math.sin(ang) * rad,
                        Math.cos(ang) * spd,
                        0.08 + rng.nextDouble() * 0.14 * speedFactor,
                        Math.sin(ang) * spd
                );
                if (i % 2 == 0) {
                    mc.level.addParticle(
                            ParticleTypes.ASH,
                            px + Math.cos(ang) * rad * 1.15,
                            py + 0.08,
                            pz + Math.sin(ang) * rad * 1.15,
                            Math.cos(ang) * spd * 0.45,
                            0.025 + rng.nextDouble() * 0.03,
                            Math.sin(ang) * spd * 0.45
                    );
                }
            }
        }
    }
}
