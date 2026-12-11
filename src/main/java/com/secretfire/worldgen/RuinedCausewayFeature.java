package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Kırık Taş Yollar ve Yol Sığınağı (secretfire:ruined_causeway):
 * Polished-blackstone pavement fragments partially buried beneath tuff/ash drifts,
 * oriented directly toward Ana Ocak at (0, 0) as an environmental wayfinder.
 * Deterministic segments spawn a compact stone watch shelter containing Tablet 5 (Kırık Yol Kaydı).
 */
public final class RuinedCausewayFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<RuinedCausewayFeature> CODEC =
            MapCodec.unit(RuinedCausewayFeature::new);

    @Override
    public MapCodec<? extends Feature> codec() {
        return CODEC;
    }
    /*?}*/

    @Override
    public boolean place(
            WorldGenLevel level,
            ChunkGenerator chunkGenerator,
            RandomSource random,
            BlockPos origin
    ) {
        double distFromHearth = Math.hypot(origin.getX(), origin.getZ());
        if (distFromHearth < 28.0 || distFromHearth > 520.0) {
            return false;
        }
        int baseY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ()) - 1;
        if (baseY < 46 || baseY > 112) {
            return false;
        }

        // Vector oriented strictly toward (0, 0) Ana Ocak
        double forwardX = -origin.getX() / distFromHearth;
        double forwardZ = -origin.getZ() / distFromHearth;
        double sideX = -forwardZ;
        double sideZ = forwardX;

        RandomSource rng = RandomSource.create(random.nextLong() ^ origin.asLong() ^ 0xCA05E5L);
        BlockState brick = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState cracked = Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState chiseled = Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState tuff = Blocks.TUFF.defaultBlockState();
        BlockState regolith = com.secretfire.block.SecretFireBlocks.FROZEN_BASALT_REGOLITH.defaultBlockState();
        BlockState wall = Blocks.POLISHED_BLACKSTONE_WALL.defaultBlockState();
        BlockState slab = Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);

        // 1. Lay 11-block weathered 3-wide road strip aligned toward (0, 0), partly buried under frozen regolith
        for (int t = -5; t <= 5; t++) {
            for (int w = -1; w <= 1; w++) {
                // Deliberate gaps where regolith & frost shattered flagstones
                if (Math.abs(w) == 1 && rng.nextInt(4) == 0) {
                    continue;
                }
                if (w == 0 && Math.abs(t) >= 4 && rng.nextInt(3) == 0) {
                    continue;
                }
                int wx = origin.getX() + (int) Math.round(forwardX * t + sideX * w);
                int wz = origin.getZ() + (int) Math.round(forwardZ * t + sideZ * w);
                int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz) - 1;
                if (Math.abs(sy - baseY) > 4 || sy < 36) {
                    continue;
                }
                BlockPos roadPos = new BlockPos(wx, sy, wz);
                if (!WorldGenSafety.isWritable(level, roadPos)) {
                    continue;
                }
                BlockState flagstone;
                if (w == 0 && (t & 1) == 0) {
                    flagstone = brick;
                } else if (rng.nextInt(3) == 0) {
                    flagstone = Math.abs(w) == 1 ? regolith : tuff; // Frozen regolith encroaching over ancient road edges
                } else if (rng.nextInt(3) == 0) {
                    flagstone = cracked;
                } else {
                    flagstone = slab;
                }
                WorldGenSafety.fillFoundationDown(level, roadPos.below(), basalt, 3);
                WorldGenSafety.safeSetBlock(level, roadPos, flagstone);
                WorldGenSafety.clearAirColumn(level, roadPos, 1, 3);
            }
        }

        // 2. Deterministic roadside Watch Shelter (~1 in 3 causeways beyond 46 blocks) holding Tablet 5
        int shelterRoll = Math.floorMod((origin.getX() >> 4) * 13 ^ (origin.getZ() >> 4) * 29, 3);
        if (distFromHearth >= 46.0 && shelterRoll == 0) {
            int sx = origin.getX() + (int) Math.round(sideX * 3.5);
            int sz = origin.getZ() + (int) Math.round(sideZ * 3.5);
            int shY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sx, sz) - 1;
            if (Math.abs(shY - baseY) <= 3 && shY >= 46) {
                BlockPos shOrigin = new BlockPos(sx, shY, sz);
                Direction towardRoad = Math.abs(sideX) >= Math.abs(sideZ)
                        ? (sideX > 0 ? Direction.WEST : Direction.EAST)
                        : (sideZ > 0 ? Direction.NORTH : Direction.SOUTH);
                Direction backDir = towardRoad.getOpposite();
                Direction sideDir = backDir.getClockWise();

                // 3x3 shelter floor
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos p = shOrigin.offset(dx, 0, dz);
                        WorldGenSafety.fillFoundationDown(level, p.below(), basalt, 4);
                        WorldGenSafety.clearAirColumn(level, p, 1, 4);
                        WorldGenSafety.safeSetBlock(level, p,
                                (dx == 0 && dz == 0) ? chiseled : (rng.nextInt(4) == 0 ? cracked : brick));
                    }
                }
                // Compact 3-wall stone alcove with weathered overhang opening toward the road
                for (int s = -1; s <= 1; s++) {
                    BlockPos backWall = shOrigin.relative(backDir).relative(sideDir, s);
                    int hMax = (s == 1) ? 2 : 3;
                    for (int h = 1; h <= hMax; h++) {
                        WorldGenSafety.safeSetBlock(level, backWall.above(h), (h == 3 ? tuff : basalt));
                    }
                }
                BlockPos cornerPost = shOrigin.relative(towardRoad).relative(sideDir, -1);
                WorldGenSafety.safeSetBlock(level, cornerPost.above(1), basalt);
                WorldGenSafety.safeSetBlock(level, cornerPost.above(2), wall);
                // Partial shelter roof lintel
                WorldGenSafety.safeSetBlock(level, shOrigin.above(3), smoothBasalt);
                WorldGenSafety.safeSetBlock(level, shOrigin.relative(backDir).above(3), slab);

                // Tablet 5 (Kırık Yol Kaydı) facing toward the causeway + sheltered Soul Campfire warmth
                WorldGenSafety.placeTabletStele(level, shOrigin.above(1), 5, towardRoad);
                BlockPos hearthBase = shOrigin.relative(sideDir, 1);
                WorldGenSafety.safeSetBlock(level, hearthBase, Blocks.SOUL_SOIL.defaultBlockState());
                WorldGenSafety.safeSetBlock(
                        level,
                        hearthBase.above(1),
                        Blocks.SOUL_CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true)
                );
            }
        }
        return true;
    }
}
