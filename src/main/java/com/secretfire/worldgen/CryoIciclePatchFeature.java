package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import com.secretfire.block.SecretFireBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Üst Permafrost Buz Mağarası ve Buz Sarkıtı Kümesi (secretfire:cryo_icicle_patch):
 * Carves wide permafrost ice tunnel pockets in Y: 65 - 120 lined with frozen_methane and
 * cosmic_ice veins, and hangs fragile cryo_icicle stalactites from the tunnel ceiling.
 */
public final class CryoIciclePatchFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<CryoIciclePatchFeature> CODEC =
            MapCodec.unit(CryoIciclePatchFeature::new);

    @Override
    public MapCodec<? extends Feature> codec() {
        return CODEC;
    }
    /*?}*/

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (Math.hypot(origin.getX(), origin.getZ()) < 72.0) {
            return false;
        }
        int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ()) - 1;
        int maxCaveY = Math.min(116, surfY - 5);
        if (maxCaveY < 68) {
            return false;
        }
        int centerY = 66 + random.nextInt(Math.max(1, maxCaveY - 65));
        BlockPos center = new BlockPos(origin.getX(), centerY, origin.getZ());
        if (!WorldGenSafety.isWritable(level, center)) {
            return false;
        }

        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState packedIce = Blocks.PACKED_ICE.defaultBlockState();
        BlockState blueIce = Blocks.BLUE_ICE.defaultBlockState();
        BlockState methane = SecretFireBlocks.FROZEN_METHANE.defaultBlockState();
        BlockState cosmicIce = SecretFireBlocks.COSMIC_ICE.defaultBlockState();
        BlockState icicle = SecretFireBlocks.CRYO_ICICLE.defaultBlockState();

        int rx = 4 + random.nextInt(3);
        int ry = 3;
        int rz = 4 + random.nextInt(3);

        // 1. Carve wide permafrost ice tunnel pocket and line walls/ceiling with frozen_methane & cosmic_ice veins
        for (int dx = -rx - 1; dx <= rx + 1; dx++) {
            for (int dz = -rz - 1; dz <= rz + 1; dz++) {
                for (int dy = -ry - 1; dy <= ry + 1; dy++) {
                    double norm = (dx * dx) / (double) (rx * rx)
                            + (dy * dy) / (double) (ry * ry)
                            + (dz * dz) / (double) (rz * rz);
                    if (norm > 1.38) {
                        continue;
                    }
                    BlockPos p = center.offset(dx, dy, dz);
                    if (p.getY() < 65 || p.getY() > 120 || p.getY() >= surfY - 2) {
                        continue;
                    }
                    BlockState existing = WorldGenSafety.safeGetBlockState(level, p);
                    if (existing.is(Blocks.BEDROCK)
                            || existing.is(SecretFireBlocks.ANCIENT_ALTAR)
                            || existing.is(SecretFireBlocks.BASALT_ALLOY_BRICKS)
                            || existing.is(SecretFireBlocks.PLATED_IRIDIUM_PANEL)) {
                        continue;
                    }
                    if (norm <= 0.92) {
                        WorldGenSafety.safeSetBlock(level, p, air);
                    } else if (!existing.isAir()) {
                        int roll = random.nextInt(10);
                        BlockState lining = roll < 3 ? methane : (roll < 5 ? cosmicIce : (roll < 8 ? packedIce : blueIce));
                        WorldGenSafety.safeSetBlock(level, p, lining);
                    }
                }
            }
        }

        // 2. Hang fragile cryo_icicle stalactites from the ice cave ceiling
        int placedIcicles = 0;
        for (int dx = -rx + 1; dx <= rx - 1; dx++) {
            for (int dz = -rz + 1; dz <= rz - 1; dz++) {
                if (random.nextInt(3) != 0) {
                    continue;
                }
                for (int dy = ry + 1; dy >= 0; dy--) {
                    BlockPos ceil = center.offset(dx, dy, dz);
                    BlockPos below = ceil.below();
                    if (ceil.getY() < 66 || ceil.getY() > 120) {
                        continue;
                    }
                    BlockState ceilState = WorldGenSafety.safeGetBlockState(level, ceil);
                    BlockState belowState = WorldGenSafety.safeGetBlockState(level, below);
                    if (!ceilState.isAir() && !ceilState.is(SecretFireBlocks.CRYO_ICICLE) && belowState.isAir()) {
                        WorldGenSafety.safeSetBlock(level, below, icicle);
                        placedIcicles++;
                        if (random.nextBoolean() && WorldGenSafety.safeGetBlockState(level, below.below()).isAir()) {
                            WorldGenSafety.safeSetBlock(level, below.below(), icicle);
                        }
                        break;
                    }
                }
            }
        }
        return placedIcicles > 0;
    }
}
