package com.secretfire.worldgen;

import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.world.AncientAltarTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.ScatteredFeaturePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/**
 * Single-piece surface ruin holding an extinguished Ancient Altar ("Sönmüş Ocak")
 * discoverable via /locate structure and EmberCompassItem's native structure search.
 */
public class AncientFireAltarPiece extends ScatteredFeaturePiece {
    public static final int WIDTH = 11;
    public static final int HEIGHT = 9;
    public static final int DEPTH = 11;

    public AncientFireAltarPiece(RandomSource random, int x, int z) {
        super(SecretFireWorldgen.ANCIENT_FIRE_ALTAR_PIECE_TYPE, x, 64, z, WIDTH, HEIGHT, DEPTH, Direction.Plane.HORIZONTAL.getRandomDirection(random));
    }

    public AncientFireAltarPiece(CompoundTag tag) {
        super(SecretFireWorldgen.ANCIENT_FIRE_ALTAR_PIECE_TYPE, tag);
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        super.addAdditionalSaveData(context, tag);
    }

    @Override
    public void postProcess(
            WorldGenLevel level,
            StructureManager structureManager,
            ChunkGenerator generator,
            RandomSource random,
            BoundingBox chunkBox,
            ChunkPos chunkPos,
            BlockPos pivot
    ) {
        if (!updateAverageGroundHeight(level, chunkBox, 0)) {
            return;
        }

        int cx = boundingBox.minX() + WIDTH / 2;
        int cz = boundingBox.minZ() + DEPTH / 2;
        // postProcess runs once per overlapped chunk. Re-reading the heightmap here saw the blocks an earlier
        // chunk already placed and shifted the ring; the box Y fixed by updateAverageGroundHeight is stable.
        int surfaceY = boundingBox.minY();
        if (surfaceY <= level.getMinY() + 8) {
            return;
        }
        BlockPos center = new BlockPos(cx, surfaceY - 1, cz);
        if (!level.getBlockState(center).isSolid()
                || !level.getFluidState(center).isEmpty()
                || !level.getFluidState(center.above()).isEmpty()) {
            return;
        }

        // Scorched crater clearing, terrain skirt foundation & stepped basalt-blackstone hearth ring
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                double distSq = dx * dx + dz * dz;
                if (distSq > 20.25) {
                    continue;
                }
                BlockPos floorPos = center.offset(dx, 0, dz);
                if (!chunkBox.isInside(floorPos)) {
                    continue;
                }
                if (level.getBlockState(floorPos).is(BlockTags.FEATURES_CANNOT_REPLACE)) {
                    continue;
                }
                if (distSq <= 12.25) {
                    WorldGenSafety.fillFoundationDown(level, floorPos.below(), basalt, 6);
                }
                if (distSq <= 6.25) {
                    boolean cardinalEmber = (Math.abs(dx) + Math.abs(dz) == 1) && random.nextInt(3) == 0;
                    BlockState slab = cardinalEmber
                            ? Blocks.GILDED_BLACKSTONE.defaultBlockState()
                            : ((Math.abs(dx) + Math.abs(dz)) % 2 == 0
                                    ? Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState()
                                    : Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
                    level.setBlock(floorPos, slab, 2);
                } else if (distSq <= 12.25) {
                    level.setBlock(floorPos, random.nextFloat() < 0.35f
                            ? Blocks.TUFF.defaultBlockState()
                            : Blocks.SMOOTH_BASALT.defaultBlockState(), 2);
                } else if (random.nextFloat() < 0.45f) {
                    WorldGenSafety.fillFoundationDown(level, floorPos.below(), basalt, 3);
                    level.setBlock(floorPos, Blocks.COBBLED_DEEPSLATE.defaultBlockState(), 2);
                }

                for (int dy = 1; dy <= 4; dy++) {
                    BlockPos clearPos = floorPos.above(dy);
                    if (chunkBox.isInside(clearPos) && !level.getBlockState(clearPos).is(BlockTags.FEATURES_CANNOT_REPLACE)) {
                        level.setBlock(clearPos, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }

        // Four broken corner pillars marking the vigil circle
        int[][] corners = {{-3, -3}, {3, -3}, {-3, 3}, {3, 3}};
        for (int[] offset : corners) {
            BlockPos base = center.offset(offset[0], 1, offset[1]);
            if (!chunkBox.isInside(base)) {
                continue;
            }
            int pillarH = 1 + random.nextInt(3);
            for (int h = 0; h < pillarH; h++) {
                level.setBlock(base.above(h), Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), 2);
            }
            if (pillarH < 3 && random.nextFloat() < 0.6f) {
                Direction facing = Direction.from2DDataValue(random.nextInt(4));
                level.setBlock(
                        base.above(pillarH),
                        Blocks.POLISHED_BLACKSTONE_STAIRS.defaultBlockState()
                                .setValue(StairBlock.FACING, facing)
                                .setValue(StairBlock.HALF, Half.BOTTOM),
                        2
                );
            }
        }

        // Central extinguished Ancient Altar ("Sönmüş Ocak")
        if (chunkBox.isInside(center)) {
            WorldGenSafety.fillFoundationDown(level, center.below(2), basalt, 6);
            if (chunkBox.isInside(center.below())) {
                level.setBlock(center.below(), Blocks.MAGMA_BLOCK.defaultBlockState(), 2);
            }
            level.setBlock(center, Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState(), 2);
        }
        BlockPos altarPos = center.above();
        if (chunkBox.isInside(altarPos)) {
            level.setBlock(
                    altarPos,
                    SecretFireBlocks.ANCIENT_ALTAR.defaultBlockState().setValue(AncientAltarBlock.LIT, false),
                    2
            );
            if (level.getLevel() != null) {
                AncientAltarTracker.registerAltar(level.getLevel().dimension(), altarPos, false);
            }
        }
    }
}
