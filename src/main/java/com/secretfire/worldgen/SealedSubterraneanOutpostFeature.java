package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.FieldHeaterBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.item.SecretFireItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Mühürlü Yeraltı İleri Karakolu (secretfire:sealed_subterranean_outpost):
 * Heavy steel-doored shelter room carved into underground rock walls (Y: 28 - 62).
 * Houses an extinguished Ancient Hearth (ancient_altar) that turns the room into a
 * 12-block warm underground camp point when rekindled with a charged Portable Lantern.
 */
public final class SealedSubterraneanOutpostFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<SealedSubterraneanOutpostFeature> CODEC =
            MapCodec.unit(SealedSubterraneanOutpostFeature::new);

    @Override
    public MapCodec<? extends Feature> codec() {
        return CODEC;
    }
    /*?}*/

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (Math.hypot(origin.getX(), origin.getZ()) < 84.0) {
            return false;
        }
        int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ()) - 1;
        if (surfY < 54) {
            return false;
        }
        int outpostY = 30 + random.nextInt(Math.max(1, Math.min(60, surfY - 12) - 29));
        BlockPos center = new BlockPos(origin.getX(), outpostY, origin.getZ());
        if (!WorldGenSafety.isWritable(level, center)) {
            return false;
        }

        RandomSource rng = RandomSource.create(random.nextLong() ^ origin.asLong() ^ 0x4F55545039L);
        BlockState brick = SecretFireBlocks.BASALT_ALLOY_BRICKS.defaultBlockState();
        BlockState panel = SecretFireBlocks.PLATED_IRIDIUM_PANEL.defaultBlockState();
        BlockState pillar = SecretFireBlocks.CHISELED_CRYO_MONOLITH.defaultBlockState();
        BlockState cryoLamp = SecretFireBlocks.CRYO_CRYSTAL_LAMP.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        // 1. Sealed 7x5x7 subterranean shelter room
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -1; dy <= 4; dy++) {
                    BlockPos p = center.offset(dx, dy, dz);
                    boolean wallX = Math.abs(dx) == 3;
                    boolean wallZ = Math.abs(dz) == 3;
                    boolean boundary = dy == -1 || dy == 4 || wallX || wallZ;
                    if (boundary) {
                        if (dy == -1) {
                            WorldGenSafety.fillFoundationDown(level, p.below(), Blocks.BASALT.defaultBlockState(), 6);
                        }
                        if (wallX && wallZ && dy >= 0 && dy <= 3) {
                            WorldGenSafety.safeSetBlock(level, p, pillar);
                        } else if (dy == -1 || dy == 4) {
                            WorldGenSafety.safeSetBlock(level, p,
                                    (dx == 0 && dz == 0 && dy == 4) ? SecretFireBlocks.THERMONITE_BEACON_LAMP.defaultBlockState()
                                            : ((Math.abs(dx) <= 1 && Math.abs(dz) <= 1) ? panel : brick));
                        } else if (dy == 3 && dx == 0 && Math.abs(dz) == 3) {
                            WorldGenSafety.safeSetBlock(level, p, cryoLamp);
                        } else {
                            WorldGenSafety.safeSetBlock(level, p, brick);
                        }
                    } else {
                        WorldGenSafety.safeSetBlock(level, p, air);
                    }
                }
            }
        }

        // 2. Heavy steel door (IRON_DOOR) on the South wall (dz = 3) with stone buttons inside & outside + framed approach alcove
        BlockPos doorLower = center.offset(0, 0, 3);
        BlockPos doorUpper = center.offset(0, 1, 3);
        for (int az = 4; az <= 6; az++) {
            for (int ax = -2; ax <= 2; ax++) {
                if (Math.abs(ax) == 2 && az <= 5) {
                    WorldGenSafety.safeSetBlock(level, center.offset(ax, -1, az), brick);
                    WorldGenSafety.safeSetBlock(level, center.offset(ax, 0, az), brick);
                    WorldGenSafety.safeSetBlock(level, center.offset(ax, 1, az), brick);
                    WorldGenSafety.safeSetBlock(level, center.offset(ax, 2, az), brick);
                } else if (Math.abs(ax) <= 1) {
                    WorldGenSafety.fillFoundationDown(level, center.offset(ax, -2, az), Blocks.BASALT.defaultBlockState(), 4);
                    WorldGenSafety.safeSetBlock(level, center.offset(ax, -1, az), brick);
                    WorldGenSafety.safeSetBlock(level, center.offset(ax, 0, az), air);
                    WorldGenSafety.safeSetBlock(level, center.offset(ax, 1, az), air);
                    WorldGenSafety.safeSetBlock(level, center.offset(ax, 2, az), ax == 0 ? cryoLamp : panel);
                }
            }
        }
        WorldGenSafety.safeSetBlock(
                level,
                doorLower,
                Blocks.IRON_DOOR.defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.NORTH)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)
        );
        WorldGenSafety.safeSetBlock(
                level,
                doorUpper,
                Blocks.IRON_DOOR.defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.NORTH)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER)
        );
        BlockState outerButton = Blocks.STONE_BUTTON.defaultBlockState()
                .setValue(ButtonBlock.FACE, AttachFace.WALL)
                .setValue(ButtonBlock.FACING, Direction.SOUTH);
        BlockState innerButton = Blocks.STONE_BUTTON.defaultBlockState()
                .setValue(ButtonBlock.FACE, AttachFace.WALL)
                .setValue(ButtonBlock.FACING, Direction.NORTH);
        WorldGenSafety.safeSetBlock(level, center.offset(1, 1, 4), outerButton);
        WorldGenSafety.safeSetBlock(level, center.offset(1, 1, 2), innerButton);

        // 3. Central extinguished hearth (rekindled with Portable Lantern for a 12-block warm camp), Field Heater & supply chest
        WorldGenSafety.safeSetBlock(
                level,
                center,
                SecretFireBlocks.ANCIENT_ALTAR.defaultBlockState().setValue(AncientAltarBlock.LIT, false)
        );
        WorldGenSafety.safeSetBlock(
                level,
                center.offset(-2, 0, -2),
                SecretFireBlocks.FIELD_HEATER.defaultBlockState()
                        .setValue(FieldHeaterBlock.LIT, false)
                        .setValue(FieldHeaterBlock.FUEL, 0)
        );
        WorldGenSafety.safeSetBlock(level, center.offset(2, 0, -2), Blocks.CRAFTING_TABLE.defaultBlockState());

        WorldGenSafety.placeCustomLootChest(
                level,
                center.offset(-2, 0, 1),
                Direction.EAST,
                rng,
                new ItemStack(SecretFireItems.METHANE_SHARD, 3 + rng.nextInt(4)),
                new ItemStack(SecretFireItems.CHEMICAL_HEAT_PACK, 2 + rng.nextInt(2)),
                new ItemStack(SecretFireItems.SULFUR_CHUNK, 2 + rng.nextInt(4)),
                new ItemStack(SecretFireItems.PYRITE_INGOT, 2 + rng.nextInt(3)),
                new ItemStack(Items.SOUL_TORCH, 4 + rng.nextInt(4))
        );
        return true;
    }
}
