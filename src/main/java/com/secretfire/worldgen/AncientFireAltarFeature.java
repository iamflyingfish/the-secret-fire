package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import com.secretfire.block.SecretFireBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Generates rare ancient concentric stone/sandstone/terracotta sanctuaries in
 * desert and badlands biomes, crowned by a central Secret Fire ancient altar pedestal
 * with weathered asymmetric colonnade pillars and terrain-blended perimeter rubble.
 */
public final class AncientFireAltarFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<AncientFireAltarFeature> CODEC =
            MapCodec.unit(AncientFireAltarFeature::new);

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
        if (!level.getFluidState(origin.below()).isEmpty() || !level.getFluidState(origin).isEmpty()) {
            return false;
        }
        int groundY = origin.getY() - 1;
        if (groundY <= level.getMinY() + 5) {
            return false;
        }
        BlockState centerBase = level.getBlockState(origin.below());
        if (centerBase.isAir() || centerBase.is(Blocks.WATER) || centerBase.is(Blocks.LAVA)) {
            return false;
        }

        // Dedicated deterministic child RNG stream for architectural weathering
        RandomSource localRng = RandomSource.create(random.nextLong() ^ origin.asLong());
        boolean isDesert = level.getBiome(origin).is(Biomes.DESERT);

        Block primaryStone = isDesert ? Blocks.SANDSTONE : Blocks.RED_SANDSTONE;
        Block cutStone = isDesert ? Blocks.CUT_SANDSTONE : Blocks.CUT_RED_SANDSTONE;
        Block smoothStone = isDesert ? Blocks.SMOOTH_SANDSTONE : Blocks.SMOOTH_RED_SANDSTONE;
        Block chiseledStone = isDesert ? Blocks.CHISELED_SANDSTONE : Blocks.CHISELED_RED_SANDSTONE;
        Block stairBlock = isDesert ? Blocks.SANDSTONE_STAIRS : Blocks.RED_SANDSTONE_STAIRS;
        Block wallBlock = isDesert ? Blocks.SANDSTONE_WALL : Blocks.RED_SANDSTONE_WALL;
        Block slabBlock = isDesert ? Blocks.SANDSTONE_SLAB : Blocks.RED_SANDSTONE_SLAB;
        Block driftBlock = isDesert ? Blocks.SAND : Blocks.RED_SAND;

        BlockPos center = new BlockPos(origin.getX(), groundY, origin.getZ());

        // 1. Lay concentric sanctuary rings, foundation support, and scattered outer perimeter rubble
        for (int dx = -7; dx <= 7; dx++) {
            for (int dz = -7; dz <= 7; dz++) {
                double dist = Math.hypot(dx, dz);
                if (dist > 7.4) {
                    continue;
                }

                BlockPos floorPos = center.offset(dx, 0, dz);
                if (dist > 6.6) {
                    placeOuterBlendingRubble(level, localRng, floorPos, slabBlock, driftBlock);
                    continue;
                }

                // Solidify desert dune gaps under the sanctuary floor using chunk-safe foundation skirt
                WorldGenSafety.fillFoundationDown(level, floorPos.below(), primaryStone.defaultBlockState(), 7);
                WorldGenSafety.clearAirColumn(level, floorPos, 1, 5);

                BlockState ringBlock;
                if (dist >= 5.2) {
                    if (dx == 0 && Math.abs(dz) >= 5) {
                        Direction inward = dz < 0 ? Direction.NORTH : Direction.SOUTH;
                        ringBlock = stairBlock.defaultBlockState().setValue(StairBlock.FACING, inward);
                    } else if (dz == 0 && Math.abs(dx) >= 5) {
                        Direction inward = dx < 0 ? Direction.WEST : Direction.EAST;
                        ringBlock = stairBlock.defaultBlockState().setValue(StairBlock.FACING, inward);
                    } else if ((Math.abs(dx) + Math.abs(dz)) % 4 == 0 && localRng.nextInt(3) == 0) {
                        ringBlock = Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
                    } else if ((Math.abs(dx) + Math.abs(dz)) % 3 == 0) {
                        ringBlock = primaryStone.defaultBlockState();
                    } else if ((dx ^ dz) % 2 == 0) {
                        ringBlock = cutStone.defaultBlockState();
                    } else {
                        ringBlock = Blocks.TERRACOTTA.defaultBlockState();
                    }
                } else if (dist >= 3.0 && dist <= 4.3) {
                    if (Math.abs(dx) <= 1 || Math.abs(dz) <= 1) {
                        ringBlock = smoothStone.defaultBlockState();
                    } else if ((Math.abs(dx) == 3 || Math.abs(dz) == 3) && (dx + dz) % 2 == 0) {
                        ringBlock = chiseledStone.defaultBlockState();
                    } else {
                        ringBlock = Blocks.CHISELED_SANDSTONE.defaultBlockState();
                    }
                } else if (dist < 3.0) {
                    if (dist <= 1.55) {
                        boolean cardinalEmber = (Math.abs(dx) + Math.abs(dz) == 1) && localRng.nextInt(3) == 0;
                        if (cardinalEmber) {
                            ringBlock = Blocks.GILDED_BLACKSTONE.defaultBlockState();
                        } else {
                            ringBlock = ((dx + dz) & 1) == 0
                                    ? Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState()
                                    : Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
                        }
                    } else if (dist <= 2.35) {
                        // Gradual volcanic basalt-to-deepslate hearth collar
                        int mix = Math.floorMod(dx * 31 ^ dz * 17, 4);
                        ringBlock = switch (mix) {
                            case 0 -> Blocks.BASALT.defaultBlockState();
                            case 1 -> Blocks.POLISHED_DEEPSLATE.defaultBlockState();
                            case 2 -> Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
                            default -> Blocks.BLACKSTONE.defaultBlockState();
                        };
                    } else {
                        // Natural stone-to-basalt outer transition ring
                        ringBlock = ((Math.abs(dx) + Math.abs(dz)) % 2 == 0)
                                ? Blocks.POLISHED_DEEPSLATE.defaultBlockState()
                                : smoothStone.defaultBlockState();
                    }
                } else {
                    ringBlock = ((dx + dz) & 1) == 0
                            ? smoothStone.defaultBlockState()
                            : Blocks.TERRACOTTA.defaultBlockState();
                }

                WorldGenSafety.safeSetBlock(level, floorPos, ringBlock);
            }
        }

        // 2. Low weathered entrance flanking plinths beside the 4 cardinal stairways
        int[][] stairFlanks = {{-1, -5}, {1, -5}, {-1, 5}, {1, 5}, {-5, -1}, {-5, 1}, {5, -1}, {5, 1}};
        for (int[] flank : stairFlanks) {
            if (localRng.nextInt(3) == 0) {
                continue; // Asymmetric ruin wear
            }
            BlockPos plinthPos = center.offset(flank[0], 1, flank[1]);
            if (WorldGenSafety.safeGetBlockState(level, plinthPos).isAir()) {
                Block plinth = localRng.nextBoolean() ? wallBlock : slabBlock;
                WorldGenSafety.safeSetBlock(level, plinthPos, plinth.defaultBlockState());
            }
        }

        // 3. Four asymmetric weathered colonnade pillars on diagonal outer corners with embedded ember veins
        int[][] corners = {{-4, -4}, {-4, 4}, {4, -4}, {4, 4}};
        for (int[] corner : corners) {
            BlockPos basePos = center.offset(corner[0], 0, corner[1]);
            // Embed gilded/magma ember detail into the floor beneath & beside each ruined pillar
            Block floorEmber = localRng.nextInt(3) == 0 ? Blocks.MAGMA_BLOCK : Blocks.GILDED_BLACKSTONE;
            WorldGenSafety.safeSetBlock(level, basePos, floorEmber.defaultBlockState());
            BlockPos inwardToe = basePos.offset(-Integer.signum(corner[0]), 0, 0);
            WorldGenSafety.safeSetBlock(level, inwardToe, Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());

            int height = 2 + localRng.nextInt(3); // 2..4 blocks tall
            Block pedestalBlock = localRng.nextBoolean()
                    ? Blocks.CHISELED_POLISHED_BLACKSTONE
                    : Blocks.CHISELED_STONE_BRICKS;
            WorldGenSafety.safeSetBlock(level, basePos.above(1), pedestalBlock.defaultBlockState());
            for (int h = 2; h < height; h++) {
                Block shaft = (h == 2 && localRng.nextBoolean()) ? Blocks.BASALT : cutStone;
                WorldGenSafety.safeSetBlock(level, basePos.above(h), shaft.defaultBlockState());
            }
            Block crown = height >= 4 ? wallBlock : (localRng.nextBoolean() ? wallBlock : slabBlock);
            WorldGenSafety.safeSetBlock(level, basePos.above(height), crown.defaultBlockState());

            // Subtle charred & sandstone fallen rubble around shorter broken pillars
            if (height <= 3) {
                BlockPos rubblePos = basePos.offset(Integer.signum(corner[0]), 1, Integer.signum(corner[1]));
                if (WorldGenSafety.safeGetBlockState(level, rubblePos).isAir() && !WorldGenSafety.safeGetBlockState(level, rubblePos.below()).isAir()) {
                    Block fallen = localRng.nextBoolean() ? Blocks.BLACKSTONE_SLAB : slabBlock;
                    WorldGenSafety.safeSetBlock(level, rubblePos, fallen.defaultBlockState());
                }
            }
        }

        // 4. Central ancient pedestal base + carved secretfire:ancient_altar 1 block above ground (initially extinguished)
        WorldGenSafety.safeSetBlock(level, center, Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState());
        BlockPos altarPos = center.above();
        WorldGenSafety.safeSetBlock(
                level,
                altarPos,
                SecretFireBlocks.ANCIENT_ALTAR.defaultBlockState().setValue(com.secretfire.block.AncientAltarBlock.LIT, false)
        );
        if (level.getLevel() != null) {
            com.secretfire.world.AncientAltarTracker.registerAltar(level.getLevel().dimension(), altarPos, false);
        }
        return true;
    }

    private static void placeOuterBlendingRubble(
            WorldGenLevel level,
            RandomSource rng,
            BlockPos floorPos,
            Block slabBlock,
            Block driftBlock
    ) {
        int roll = rng.nextInt(10);
        if (roll >= 4) {
            return;
        }
        int localTopY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                floorPos.getX(), floorPos.getZ()) - 1;
        if (Math.abs(localTopY - floorPos.getY()) > 2) {
            return;
        }
        BlockPos grounded = new BlockPos(floorPos.getX(), localTopY, floorPos.getZ());
        BlockPos above = grounded.above();
        if (!WorldGenSafety.isWritable(level, above)) {
            return;
        }
        BlockState floorState = WorldGenSafety.safeGetBlockState(level, grounded);
        BlockState aboveState = WorldGenSafety.safeGetBlockState(level, above);
        if (floorState.isAir() || floorState.liquid() || !aboveState.isAir()) {
            return;
        }
        Block accent = roll == 0 ? slabBlock : (roll == 1 ? Blocks.TERRACOTTA : driftBlock);
        WorldGenSafety.safeSetBlock(level, above, accent.defaultBlockState());
    }
}
