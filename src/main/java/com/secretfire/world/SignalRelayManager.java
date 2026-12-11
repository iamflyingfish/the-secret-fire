package com.secretfire.world;

import com.secretfire.SecretFireMod;
import com.secretfire.block.InscribedTabletBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.entity.BossHitboxGeometry;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.MeteorStrikePayload;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.List;

/**
 * Mid-game (Bond >= 30) Overworld narrative milestone: "İşaret Rölesi Enkazı".
 * Drops a single symmetrical carved polished-blackstone/basalt relay pod 48..72 blocks from the player
 * with a quiet ember streak (no fires, no griefing, strictly audio-policy compliant), containing a dim
 * Pre-Record INSCRIBED_TABLET (tablet_id = 0) and embedded EMBER_METEORITE / RAW_STAR_IRON veins.
 */
public final class SignalRelayManager {
    private static final int REQUIRED_BOND = 30;
    private static final int DESCENT_DURATION_TICKS = 48; // 2.4 seconds quiet ember arc
    private static final double MIN_DROP_DIST = 48.0;
    private static final double MAX_DROP_DIST = 72.0;

    private static ActiveRelayDescent activeDescent = null;
    private static volatile BlockPos uninspectedRelayPos = null;

    private SignalRelayManager() {
    }

    public static void clearAll() {
        activeDescent = null;
        uninspectedRelayPos = null;
    }

    public static BlockPos getUninspectedRelayPos() {
        return uninspectedRelayPos;
    }

    public static void onRelayTabletInspected() {
        uninspectedRelayPos = null;
    }

    public static void onWorldTick(ServerLevel level) {
        if (level == null || level.dimension() != Level.OVERWORLD) {
            return;
        }

        if (activeDescent != null) {
            tickActiveDescent(level);
            return;
        }

        if (level.getGameTime() % 20L != 0L) {
            return;
        }

        boolean alreadyDropped;
        try {
            alreadyDropped = SecretFireBridge.isRelayPodDropped();
        } catch (UnsatisfiedLinkError ignored) {
            return;
        }
        if (alreadyDropped) {
            return;
        }

        ServerPlayer eligible = null;
        for (ServerPlayer sp : List.copyOf(level.players())) {
            if (!sp.isAlive() || sp.isSpectator()) {
                continue;
            }
            int bond = SecretFireBridge.getBondScore(sp.getStringUUID());
            if (bond >= REQUIRED_BOND) {
                eligible = sp;
                break;
            }
        }
        if (eligible == null) {
            return;
        }

        RandomSource rand = level.getRandom();
        BlockPos landing = findSafeRelayLandingSpot(level, eligible.blockPosition(), rand);
        if (landing == null) {
            return;
        }

        // Not claimed yet: activeDescent is the in-flight lock. The persistent claim happens on touchdown,
        // so an unloaded chunk or a server stop mid-descent no longer loses the relay (and Tablet #0) forever.

        double endX = landing.getX() + 0.5;
        double endY = landing.getY() + 0.5;
        double endZ = landing.getZ() + 0.5;
        double startX = endX + (rand.nextDouble() - 0.5) * 32.0;
        double startY = endY + 86.0;
        double startZ = endZ + (rand.nextDouble() - 0.5) * 32.0;

        Direction facingPlayer = Direction.getApproximateNearest(
                eligible.getX() - endX,
                0.0,
                eligible.getZ() - endZ
        );
        if (!facingPlayer.getAxis().isHorizontal()) {
            facingPlayer = Direction.NORTH;
        }

        activeDescent = new ActiveRelayDescent(landing.immutable(), facingPlayer, startX, startY, startZ);
        uninspectedRelayPos = landing.above().immutable();

        MeteorStrikePayload streakPayload = new MeteorStrikePayload(
                startX, startY, startZ, endX, endY, endZ, DESCENT_DURATION_TICKS
        );
        for (ServerPlayer viewer : List.copyOf(level.players())) {
            if (viewer.distanceToSqr(endX, endY, endZ) <= 192.0 * 192.0) {
                ServerPlayNetworking.send(viewer, streakPayload);
            }
        }
    }

    private static void tickActiveDescent(ServerLevel level) {
        ActiveRelayDescent descent = activeDescent;
        if (descent == null) {
            return;
        }
        descent.elapsedTicks++;

        double t = Math.min(1.0, descent.elapsedTicks / (double) DESCENT_DURATION_TICKS);
        double tx = descent.impactPos.getX() + 0.5;
        double ty = descent.impactPos.getY() + 0.5;
        double tz = descent.impactPos.getZ() + 0.5;
        double px = descent.startX + (tx - descent.startX) * t;
        double py = descent.startY + (ty - descent.startY) * t;
        double pz = descent.startZ + (tz - descent.startZ) * t;

        if (descent.elapsedTicks % 2 == 0) {
            ColorParticleOption spark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
            ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
            level.sendParticles(spark, BossHitboxGeometry.snapVoxel16(px), BossHitboxGeometry.snapVoxel16(py), BossHitboxGeometry.snapVoxel16(pz), 2, 0.08, 0.08, 0.08, 0.015);
            level.sendParticles(gold, BossHitboxGeometry.snapVoxel16(px), BossHitboxGeometry.snapVoxel16(py), BossHitboxGeometry.snapVoxel16(pz), 2, 0.12, 0.12, 0.12, 0.01);
        }

        if (descent.elapsedTicks >= DESCENT_DURATION_TICKS) {
            completeRelayTouchdown(level, descent.impactPos, descent.facingPlayer);
            activeDescent = null;
        }
    }

    private static void completeRelayTouchdown(ServerLevel level, BlockPos center, Direction facingPlayer) {
        level.getChunk(center.getX() >> 4, center.getZ() >> 4); // keep the landing chunk loaded for the build
        if (!SecretFireBridge.tryClaimRelayPodDrop()) {
            uninspectedRelayPos = null;
            return;
        }
        SecretFireMod.saveMemoryNow();
        buildCarvedSignalRelayPod(level, center, facingPlayer);
        uninspectedRelayPos = center.above().immutable();

        double cx = center.getX() + 0.5;
        double cy = center.getY() + 0.8;
        double cz = center.getZ() + 0.5;

        level.playSound(null, cx, cy, cz, SecretFireSounds.COSMIC_SWELL, SoundSource.BLOCKS, 0.78f, 0.82f);
        level.playSound(null, cx, cy, cz, SoundEvents.BASALT_BREAK, SoundSource.BLOCKS, 0.90f, 0.56f);
        level.playSound(null, cx, cy, cz, SoundEvents.BASALT_STEP, SoundSource.BLOCKS, 0.80f, 0.54f);
        level.playSound(null, cx, cy, cz, SecretFireSounds.COMPASS_PULSE, SoundSource.BLOCKS, 0.60f, 0.84f);

        ColorParticleOption ivorySpark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption goldOrb = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
        level.sendParticles(ivorySpark, cx, cy + 0.5, cz, 18, 0.85, 0.55, 0.85, 0.06);
        level.sendParticles(goldOrb, cx, cy + 0.4, cz, 14, 0.75, 0.45, 0.75, 0.04);

        WhisperSubtitlePayload msg = new WhisperSubtitlePayload(
                "⟦secretfire.world.t100⟧",
                12, 86, 24, false
        );
        for (ServerPlayer viewer : List.copyOf(level.players())) {
            if (viewer.distanceToSqr(cx, cy, cz) <= 160.0 * 160.0) {
                ServerPlayNetworking.send(viewer, msg);
            }
        }
    }

    /**
     * Builds a symmetrical, clearly engineered 3x3 carved polished-blackstone & basalt relay pod
     * (zero raw asteroid clutter, zero fire blocks) with dim Pre-Record Tablet 0 in the center
     * and two recessed EMBER_METEORITE star-iron veins on opposite flanks.
     */
    private static void buildCarvedSignalRelayPod(ServerLevel level, BlockPos center, Direction facingPlayer) {
        BlockState bricks = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState chiseled = Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
        BlockState basaltPillar = Blocks.POLISHED_BASALT.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        BlockState slab = Blocks.POLISHED_BLACKSTONE_SLAB.defaultBlockState();
        BlockState meteorite = SecretFireBlocks.EMBER_METEORITE.defaultBlockState();

        // 1. Level foundation and clear 3 blocks of headroom across the 3x3 pod footprint
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos basePos = center.offset(dx, -1, dz);
                if (level.getBlockState(basePos).getDestroySpeed(level, basePos) >= 0.0f) {
                    boolean isCardinal = (Math.abs(dx) + Math.abs(dz)) == 1;
                    level.setBlock(basePos, isCardinal ? chiseled : bricks, Block.UPDATE_ALL);
                }
                BlockPos subPos = center.offset(dx, -2, dz);
                if (level.getBlockState(subPos).isAir()) {
                    level.setBlock(subPos, Blocks.BASALT.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                for (int up = 0; up <= 2; up++) {
                    BlockPos clearPos = center.offset(dx, up, dz);
                    BlockState st = level.getBlockState(clearPos);
                    if (!st.isAir() && st.getDestroySpeed(level, clearPos) >= 0.0f) {
                        level.setBlock(clearPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    }
                }
            }
        }

        // 2. Symmetrical 4 corner basalt casing ribs
        level.setBlock(center.offset(-1, 0, -1), basaltPillar, Block.UPDATE_ALL);
        level.setBlock(center.offset(1, 0, -1), basaltPillar, Block.UPDATE_ALL);
        level.setBlock(center.offset(-1, 0, 1), basaltPillar, Block.UPDATE_ALL);
        level.setBlock(center.offset(1, 0, 1), basaltPillar, Block.UPDATE_ALL);

        // 3. Opposite recessed star-iron meteorite veins & symmetrical cardinal slabs
        Direction sideAxis = facingPlayer.getClockWise();
        level.setBlock(center.relative(sideAxis), meteorite, Block.UPDATE_ALL);
        level.setBlock(center.relative(sideAxis.getOpposite()), meteorite, Block.UPDATE_ALL);
        level.setBlock(center.relative(facingPlayer), slab, Block.UPDATE_ALL);
        level.setBlock(center.relative(facingPlayer.getOpposite()), chiseled, Block.UPDATE_ALL);

        // 4. Center pedestal + dim Pre-Record INSCRIBED_TABLET (tablet_id = 0)
        level.setBlock(center, chiseled, Block.UPDATE_ALL);
        BlockState preTablet = SecretFireBlocks.INSCRIBED_TABLET.defaultBlockState()
                .setValue(InscribedTabletBlock.FACING, facingPlayer)
                .setValue(InscribedTabletBlock.TABLET_ID, 0);
        level.setBlock(center.above(), preTablet, Block.UPDATE_ALL);
    }

    private static BlockPos findSafeRelayLandingSpot(ServerLevel level, BlockPos origin, RandomSource rand) {
        for (int attempt = 0; attempt < 24; attempt++) {
            double angle = rand.nextDouble() * Math.PI * 2.0;
            double dist = MIN_DROP_DIST + rand.nextDouble() * (MAX_DROP_DIST - MIN_DROP_DIST);
            int mx = origin.getX() + (int) Math.round(Math.cos(angle) * dist);
            int mz = origin.getZ() + (int) Math.round(Math.sin(angle) * dist);
            if (!level.hasChunk(mx >> 4, mz >> 4)) {
                continue;
            }
            int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, mx, mz);
            if (surfY <= level.getMinY() + 2 || surfY >= level.getMaxY() - 8) {
                continue;
            }

            BlockPos groundPos = new BlockPos(mx, surfY - 1, mz);
            BlockPos impactPos = new BlockPos(mx, surfY, mz);
            BlockState ground = level.getBlockState(groundPos);
            BlockState current = level.getBlockState(impactPos);
            if (!isNaturalSurfaceGround(ground)) {
                continue;
            }
            if (!current.isAir() && !current.is(Blocks.SNOW) && !current.canBeReplaced()) {
                continue;
            }
            if (!level.canSeeSky(impactPos)) {
                continue;
            }
            if (!isGentleAndClearFootprint(level, mx, surfY, mz)) {
                continue;
            }
            return impactPos;
        }
        return null;
    }

    private static boolean isGentleAndClearFootprint(ServerLevel level, int cx, int centerY, int cz) {
        int minY = centerY;
        int maxY = centerY;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int wx = cx + dx;
                int wz = cz + dz;
                if (!level.hasChunk(wx >> 4, wz >> 4)) {
                    return false;
                }
                int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz);
                minY = Math.min(minY, sy);
                maxY = Math.max(maxY, sy);
                if (maxY - minY > 2) {
                    return false;
                }
                cursor.set(wx, sy - 1, wz);
                BlockState g = level.getBlockState(cursor);
                if (g.liquid() || (!isNaturalSurfaceGround(g) && !g.is(Blocks.TUFF) && !g.is(Blocks.ANDESITE)
                        && !g.is(Blocks.DIORITE) && !g.is(Blocks.GRANITE))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isNaturalSurfaceGround(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.GRASS_BLOCK
                || block == Blocks.DIRT
                || block == Blocks.COARSE_DIRT
                || block == Blocks.PODZOL
                || block == Blocks.MYCELIUM
                || block == Blocks.SAND
                || block == Blocks.RED_SAND
                || block == Blocks.STONE
                || block == Blocks.DEEPSLATE
                || block == Blocks.SNOW_BLOCK
                || block == Blocks.GRAVEL
                || block == Blocks.TERRACOTTA
                || block == Blocks.RED_SANDSTONE
                || block == Blocks.SANDSTONE
                || block == Blocks.MOSS_BLOCK;
    }

    private static final class ActiveRelayDescent {
        final BlockPos impactPos;
        final Direction facingPlayer;
        final double startX;
        final double startY;
        final double startZ;
        int elapsedTicks = 0;

        ActiveRelayDescent(BlockPos impactPos, Direction facingPlayer, double startX, double startY, double startZ) {
            this.impactPos = impactPos;
            this.facingPlayer = facingPlayer;
            this.startX = startX;
            this.startY = startY;
            this.startZ = startZ;
        }
    }
}
