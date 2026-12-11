package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.FieldHeaterBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.block.entity.AncientAltarBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.BlastFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Gömülü Demirhane (secretfire:buried_foundry):
 * Partially slope-buried stone-iron smithy along canyon & ridge flanks featuring a 7-block chimney,
 * frozen obsidian/smooth-basalt slag channels, Star-Iron meteorite shelves, mineral supply chest,
 * Tablet 3 or 4, and a relightable Foundry Hearth (Döküm Ocağı).
 */
public final class BuriedFoundryFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<BuriedFoundryFeature> CODEC =
            MapCodec.unit(BuriedFoundryFeature::new);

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
        if (Math.hypot(origin.getX(), origin.getZ()) < 52.0) {
            return false;
        }
        int centerSurface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ()) - 1;
        if (centerSurface < 40 || centerSurface > 98) {
            return false;
        }
        int northH = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ() - 4) - 1;
        int southH = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ() + 4) - 1;
        // Fit cleanly into crater walls & tectonic canyon margins with hillside slope burial
        if (Math.abs(northH - southH) > 12) {
            return false;
        }

        int floorY = Math.min(centerSurface, southH + 1);
        floorY = Math.max(36, Math.min(92, floorY));
        BlockPos center = new BlockPos(origin.getX(), floorY, origin.getZ());
        if (!WorldGenSafety.isWritable(level, center)) {
            return false;
        }

        RandomSource rng = RandomSource.create(random.nextLong() ^ origin.asLong() ^ 0xF00D47L);

        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState polishedBasalt = Blocks.POLISHED_BASALT.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState deepslateTiles = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState chiseledDeepslate = Blocks.CHISELED_DEEPSLATE.defaultBlockState();
        BlockState blackstoneBrick = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState deepslateWall = Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState tuff = Blocks.TUFF.defaultBlockState();
        BlockState slabTop = Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        BlockState stepIn = Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH);

        // 1. Workshop terrace floor + solid foundation + frozen obsidian slag channels
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                BlockPos floorPos = center.offset(dx, 0, dz);
                WorldGenSafety.fillFoundationDown(level, floorPos.below(), basalt, 10);
                WorldGenSafety.clearAirColumn(level, floorPos, 1, 7);

                // Frozen slag channel recessed along the western smithing trench (-3 <= dx <= -1, dz in -2..2)
                if (dx == -2 && dz >= -2 && dz <= 2) {
                    WorldGenSafety.safeSetBlock(level, floorPos.below(), smoothBasalt);
                    WorldGenSafety.safeSetBlock(level, floorPos, obsidian);
                } else if ((dx == -3 || dx == -1) && dz >= -2 && dz <= 2) {
                    WorldGenSafety.safeSetBlock(level, floorPos, smoothBasalt);
                } else if (((dx * 19 + dz * 11) & 3) == 0) {
                    WorldGenSafety.safeSetBlock(level, floorPos, blackstoneBrick);
                } else {
                    WorldGenSafety.safeSetBlock(level, floorPos, deepslateTiles);
                }
            }
        }

        // Front apron steps (+Z) with cleared south entrance headroom
        for (int dx = -2; dx <= 2; dx++) {
            BlockPos frontPos = center.offset(dx, 0, 5);
            WorldGenSafety.fillFoundationDown(level, frontPos.below(), basalt, 4);
            WorldGenSafety.clearAirColumn(level, frontPos, 1, 4);
            WorldGenSafety.safeSetBlock(level, frontPos, stepIn);
        }

        // 2. Retaining back & side walls partially buried under hillside tuff & ash
        for (int dx = -5; dx <= 5; dx++) {
            for (int h = 1; h <= 4; h++) {
                BlockState wallMat = (h == 4 && rng.nextInt(3) == 0) ? tuff : blackstoneBrick;
                WorldGenSafety.safeSetBlock(level, center.offset(dx, h, -4), wallMat);
            }
            // Buried ash/tuff berm mounding over back roof lip
            if (Math.abs(dx) <= 4) {
                WorldGenSafety.safeSetBlock(level, center.offset(dx, 5, -4), tuff);
                WorldGenSafety.safeSetBlock(level, center.offset(dx, 5, -3), (dx & 1) == 0 ? tuff : smoothBasalt);
                if (dx >= -2 && dx <= 2) {
                    WorldGenSafety.safeSetBlock(level, center.offset(dx, 5, -2), blackstoneBrick);
                }
            }
        }
        for (int dz = -3; dz <= 4; dz++) {
            int maxLeftH = dz <= 0 ? 4 : (dz <= 2 ? 3 : 2);
            for (int h = 1; h <= maxLeftH; h++) {
                WorldGenSafety.safeSetBlock(level, center.offset(-5, h, dz), (dz == -3 || dz == 4) ? polishedBasalt : blackstoneBrick);
            }
            int maxRightH = dz <= 1 ? 4 : 2;
            for (int h = 1; h <= maxRightH; h++) {
                WorldGenSafety.safeSetBlock(level, center.offset(5, h, dz), (dz == -3 || dz == 4) ? polishedBasalt : deepslateTiles);
            }
        }
        // Broken front piers flanking entrance
        for (int h = 1; h <= 3; h++) {
            WorldGenSafety.safeSetBlock(level, center.offset(-3, h, 4), h == 3 ? deepslateWall : polishedBasalt);
            WorldGenSafety.safeSetBlock(level, center.offset(3, h, 4), h == 3 ? deepslateWall : polishedBasalt);
        }

        // 3. Extinguished tall furnace chimney in NW corner (-4..-3, -3..-2)
        for (int dx = -4; dx <= -2; dx++) {
            for (int dz = -3; dz <= -2; dz++) {
                for (int h = 1; h <= 4; h++) {
                    if (dx == -3 && dz == -2 && h == 1) {
                        WorldGenSafety.safeSetBlock(level, center.offset(dx, h, dz), Blocks.BLAST_FURNACE.defaultBlockState()
                                .setValue(BlastFurnaceBlock.FACING, Direction.SOUTH));
                    } else if (dx == -3 && dz == -3 && h <= 2) {
                        WorldGenSafety.safeSetBlock(level, center.offset(dx, h, dz), h == 1 ? Blocks.MAGMA_BLOCK.defaultBlockState() : obsidian);
                    } else {
                        WorldGenSafety.safeSetBlock(level, center.offset(dx, h, dz), h == 4 ? chiseledDeepslate : blackstoneBrick);
                    }
                }
            }
        }
        for (int h = 5; h <= 7; h++) {
            WorldGenSafety.safeSetBlock(level, center.offset(-3, h, -3), h == 7 ? deepslateWall : polishedBasalt);
            if (h <= 6) {
                WorldGenSafety.safeSetBlock(level, center.offset(-4, h, -3), deepslateTiles);
            }
        }
        // Subtle geothermal chimney ember glow & side iron-bar exhaust grate
        WorldGenSafety.safeSetBlock(level, center.offset(-3, 4, -2), SecretFireBlocks.THERMONITE_BEACON_LAMP.defaultBlockState());
        WorldGenSafety.safeSetBlock(level, center.offset(-2, -1, -2), SecretFireBlocks.GEOTHERMAL_VEIN_STONE.defaultBlockState());
        WorldGenSafety.safeSetBlock(level, center.offset(5, 3, -1), Blocks.IRON_BARS.defaultBlockState());

        // 4. Stone workbenches + rich Star-Iron meteorite vein embedded in masonry
        WorldGenSafety.safeSetBlock(level, center.offset(3, 1, -1), chiseledDeepslate);
        WorldGenSafety.safeSetBlock(level, center.offset(3, 1, 0), slabTop);
        WorldGenSafety.safeSetBlock(level, center.offset(3, 1, 1), Blocks.ANVIL.defaultBlockState());
        WorldGenSafety.safeSetBlock(level, center.offset(4, 1, -2), SecretFireBlocks.EMBER_METEORITE.defaultBlockState());
        WorldGenSafety.safeSetBlock(level, center.offset(4, 2, -2), SecretFireBlocks.EMBER_METEORITE.defaultBlockState());
        WorldGenSafety.safeSetBlock(level, center.offset(-4, 1, 1), SecretFireBlocks.EMBER_METEORITE.defaultBlockState());

        // 5. Rich foundry supply chest + Tablet 3 or 4 + Central Foundry Hearth + active shelter heat source
        BlockPos supplyChestPos = center.offset(2, 1, -3);
        WorldGenSafety.placeMineralSupplyChest(level, supplyChestPos, Direction.SOUTH, rng, true);
        if (rng.nextInt(4) < 3
                && level.getBlockEntity(supplyChestPos) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest) {
            chest.setItem(8, new net.minecraft.world.item.ItemStack(com.secretfire.item.SecretFireItems.ENGINEER_JOURNAL));
            chest.setChanged();
        }
        WorldGenSafety.safeSetBlock(level, center.offset(-1, 0, -3), Blocks.SOUL_SOIL.defaultBlockState());
        WorldGenSafety.safeSetBlock(
                level,
                center.offset(-1, 1, -3),
                Blocks.SOUL_CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true)
        );
        WorldGenSafety.safeSetBlock(
                level,
                center.offset(1, 1, -3),
                SecretFireBlocks.FIELD_HEATER.defaultBlockState()
                        .setValue(FieldHeaterBlock.LIT, true)
                        .setValue(FieldHeaterBlock.FUEL, 4)
        );

        int chunkParity = Math.floorMod((origin.getX() >> 4) * 23 + (origin.getZ() >> 4) * 41, 2);
        int tabletId = (chunkParity == 0) ? 3 : 4;
        WorldGenSafety.safeSetBlock(level, center.offset(4, 1, 2), chiseledDeepslate);
        WorldGenSafety.placeTabletStele(level, center.offset(4, 2, 2), tabletId, Direction.WEST);

        // Central Foundry Hearth pedestal
        WorldGenSafety.safeSetBlock(level, center.offset(0, 0, 0), chiseledDeepslate);
        BlockPos hearthPos = center.offset(0, 1, 0);
        if (WorldGenSafety.safeSetBlock(
                level,
                hearthPos,
                SecretFireBlocks.ANCIENT_ALTAR.defaultBlockState().setValue(AncientAltarBlock.LIT, false)
        ) && level.getBlockEntity(hearthPos) instanceof AncientAltarBlockEntity altarBe) {
            altarBe.setFoundryHearth(true);
        }
        return true;
    }
}
