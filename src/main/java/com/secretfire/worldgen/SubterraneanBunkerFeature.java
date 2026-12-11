package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.item.SecretFireItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.BlastFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Yeraltı Keşif Sığınağı (secretfire:subterranean_bunker):
 * Reinforced cryo-research shelter accessed through a frosted basalt-alloy surface airlock collar,
 * stepped stairwell down into a pressurized subterranean chamber with specimen containment racks and gear chest.
 */
public final class SubterraneanBunkerFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<SubterraneanBunkerFeature> CODEC =
            MapCodec.unit(SubterraneanBunkerFeature::new);

    @Override
    public MapCodec<? extends Feature> codec() {
        return CODEC;
    }
    /*?}*/

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (Math.hypot(origin.getX(), origin.getZ()) < 88.0) {
            return false;
        }
        int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ()) - 1;
        if (surfY < 56 || surfY > 106) {
            return false;
        }
        BlockPos surfaceCenter = new BlockPos(origin.getX(), surfY, origin.getZ());
        if (!WorldGenSafety.isWritable(level, surfaceCenter)) {
            return false;
        }
        BlockState ground = WorldGenSafety.safeGetBlockState(level, surfaceCenter);
        if (ground.isAir() || ground.is(Blocks.BEDROCK) || ground.is(SecretFireBlocks.ANCIENT_ALTAR)) {
            return false;
        }

        RandomSource rng = RandomSource.create(random.nextLong() ^ origin.asLong() ^ 0xB041E5L);
        BlockState brick = SecretFireBlocks.BASALT_ALLOY_BRICKS.defaultBlockState();
        BlockState panel = SecretFireBlocks.PLATED_IRIDIUM_PANEL.defaultBlockState();
        BlockState lampWarm = SecretFireBlocks.THERMONITE_BEACON_LAMP.defaultBlockState();
        BlockState lampCryo = SecretFireBlocks.CRYO_CRYSTAL_LAMP.defaultBlockState();
        BlockState wall = Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState();
        BlockState bars = Blocks.IRON_BARS.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        // 1. Reinforced underground vault centered 7 blocks below surface (surfY - 7)
        BlockPos chamber = surfaceCenter.below(7);
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dy = -1; dy <= 4; dy++) {
                    BlockPos p = chamber.offset(dx, dy, dz);
                    if (!WorldGenSafety.isWritable(level, p)) {
                        continue;
                    }
                    boolean edgeX = Math.abs(dx) == 4;
                    boolean edgeZ = Math.abs(dz) == 4;
                    boolean isBoundary = dy == -1 || dy == 4 || edgeX || edgeZ;
                    if (isBoundary) {
                        if (dy == 4 && Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                            WorldGenSafety.safeSetBlock(level, p, air);
                        } else if (edgeX && edgeZ && dy >= 0 && dy <= 3) {
                            WorldGenSafety.safeSetBlock(level, p, panel);
                        } else if (dy == 3 && (dx == 0 || dz == 0) && (edgeX || edgeZ)) {
                            WorldGenSafety.safeSetBlock(level, p, lampWarm);
                        } else {
                            WorldGenSafety.safeSetBlock(level, p, brick);
                        }
                    } else {
                        WorldGenSafety.safeSetBlock(level, p, air);
                    }
                }
            }
        }

        // 2. Vertical airlock access shaft climbing from chamber roof up to surface hatch collar
        for (int wy = chamber.getY() + 1; wy <= surfY + 2; wy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos p = new BlockPos(surfaceCenter.getX() + dx, wy, surfaceCenter.getZ() + dz);
                    boolean collarWall = wy >= surfY && (Math.abs(dx) == 1 || Math.abs(dz) == 1);
                    if (collarWall) {
                        if (dx == 0 && dz == 1 && wy <= surfY + 1) {
                            WorldGenSafety.safeSetBlock(level, p, air); // South entry opening
                        } else if (wy == surfY + 2 && Math.abs(dx) == 1 && Math.abs(dz) == 1) {
                            WorldGenSafety.safeSetBlock(level, p, wall);
                        } else {
                            WorldGenSafety.safeSetBlock(level, p, wy == surfY ? panel : brick);
                        }
                    } else if (wy > surfY + 1) {
                        if (Math.abs(dx) == 0 && Math.abs(dz) == 0) {
                            WorldGenSafety.safeSetBlock(level, p, air);
                        }
                    } else {
                        // Shaft interior: stepped ladder & spiral descent blocks
                        WorldGenSafety.safeSetBlock(level, p, air);
                    }
                }
            }
        }

        // Surface airlock marker beacon, foundation skirt & bridged spiral descent ledges inside shaft
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (Math.abs(dx) == 1 || Math.abs(dz) == 1) {
                    WorldGenSafety.fillFoundationDown(level, surfaceCenter.offset(dx, -1, dz), brick, 6);
                }
            }
        }
        WorldGenSafety.safeSetBlock(level, surfaceCenter.offset(-1, 2, -1), lampCryo);
        WorldGenSafety.safeSetBlock(level, surfaceCenter.offset(1, 2, 1), lampWarm);
        Direction[] spiralDirs = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        int stepIdx = 0;
        for (int wy = surfY; wy >= chamber.getY(); wy--) {
            Direction d = spiralDirs[stepIdx & 3];
            Direction corner = d.getClockWise();
            BlockPos stairPos = new BlockPos(surfaceCenter.getX() + d.getStepX(), wy, surfaceCenter.getZ() + d.getStepZ());
            BlockPos bridgePos = stairPos.relative(corner);
            WorldGenSafety.safeSetBlock(level, stairPos, Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
            WorldGenSafety.safeSetBlock(level, bridgePos, Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
            stepIdx++;
        }

        // 3. Specimen containment alcoves + field smelting station + bunker supply chest
        WorldGenSafety.safeSetBlock(level, chamber.offset(-3, 0, -3), SecretFireBlocks.FROZEN_METHANE.defaultBlockState());
        WorldGenSafety.safeSetBlock(level, chamber.offset(-3, 1, -3), Blocks.TINTED_GLASS.defaultBlockState());
        WorldGenSafety.safeSetBlock(level, chamber.offset(-3, 0, -2), SecretFireBlocks.COSMIC_ICE.defaultBlockState());
        WorldGenSafety.safeSetBlock(level, chamber.offset(-3, 1, -2), bars);

        WorldGenSafety.safeSetBlock(level, chamber.offset(3, 0, -3),
                Blocks.BLAST_FURNACE.defaultBlockState().setValue(BlastFurnaceBlock.FACING, Direction.SOUTH));
        WorldGenSafety.safeSetBlock(level, chamber.offset(2, 0, -3), Blocks.ANVIL.defaultBlockState());
        WorldGenSafety.safeSetBlock(level, chamber.offset(3, 0, -2), lampCryo);
        WorldGenSafety.safeSetBlock(level, chamber.offset(0, 0, -3),
                Blocks.POLISHED_DEEPSLATE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));

        WorldGenSafety.placeCustomLootChest(
                level,
                chamber.offset(-3, 0, 2),
                Direction.EAST,
                rng,
                new ItemStack(SecretFireItems.METHANE_SHARD, 3 + rng.nextInt(4)),
                new ItemStack(SecretFireItems.THERMONITE_CRYSTAL, 1 + rng.nextInt(3)),
                new ItemStack(SecretFireItems.PYRITE_INGOT, 2 + rng.nextInt(3)),
                new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE, 1 + rng.nextInt(2)),
                new ItemStack(SecretFireItems.PYROCLASTIC_GLAND, 1 + rng.nextInt(2)),
                new ItemStack(SecretFireItems.ACOUSTIC_CHITIN, 1 + rng.nextInt(2)),
                new ItemStack(SecretFireItems.IRIDIUM_FRAGMENT, 1),
                new ItemStack(Items.SOUL_TORCH, 4 + rng.nextInt(5))
        );
        return true;
    }
}
