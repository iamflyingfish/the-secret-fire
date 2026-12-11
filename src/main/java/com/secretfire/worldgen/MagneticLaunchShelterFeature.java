package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.block.entity.AncientAltarBlockEntity;
import com.secretfire.world.DeadEarthSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Magnetic Canyons Launch Rail Shelter (secretfire:magnetic_launch_shelter):
 * Deterministic expedition ruin housing a damaged Magnetic Launch Rail pad ready to be
 * repaired with Plated Iridium Panels and Thermonite Crystals for return transit.
 */
public final class MagneticLaunchShelterFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<MagneticLaunchShelterFeature> CODEC =
            MapCodec.unit(MagneticLaunchShelterFeature::new);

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
        if (Math.hypot(origin.getX(), origin.getZ()) < 78.0) {
            return false;
        }
        int baseY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ()) - 1;
        if (baseY < 48 || baseY > 110) {
            return false;
        }
        // Slope check to prevent awkward cliff overhangs
        int maxDelta = 0;
        for (int dx = -3; dx <= 3; dx += 3) {
            for (int dz = -3; dz <= 3; dz += 3) {
                int hy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX() + dx, origin.getZ() + dz) - 1;
                maxDelta = Math.max(maxDelta, Math.abs(hy - baseY));
            }
        }
        if (maxDelta > 4) {
            return false;
        }

        BlockPos center = new BlockPos(origin.getX(), baseY, origin.getZ());
        if (!WorldGenSafety.isWritable(level, center)) {
            return false;
        }

        RandomSource rng = RandomSource.create(random.nextLong() ^ origin.asLong() ^ 0xA49E71CL);
        BlockPos altarPos = buildShelterLayout(level, center, rng, true);

        // During generation level is a WorldGenRegion on a worker thread, so the old ServerLevel check never
        // matched and natural shelters were never registered. Queue for the server thread instead.
        WorldGenSafety.queueLaunchShelter(level, altarPos);
        return true;
    }

    /**
     * Ensures a Magnetic Canyons Return Altar Shelter exists on the server thread at or near {@code targetPos},
     * returning the exact {@code ancient_altar} block position.
     */
    public static BlockPos ensureShelterOnServerThread(ServerLevel level, int targetX, int targetZ) {
        for (int cx = (targetX - 8) >> 4; cx <= (targetX + 8) >> 4; cx++) {
            for (int cz = (targetZ - 8) >> 4; cz <= (targetZ + 8) >> 4; cz++) {
                level.getChunk(cx, cz);
            }
        }
        int baseY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, targetX, targetZ) - 1;
        baseY = Math.clamp(baseY, 50, 108);

        // Reuse any already-generated shelter altar within 16 blocks
        BlockPos.MutableBlockPos scan = new BlockPos.MutableBlockPos();
        for (int dx = -16; dx <= 16; dx++) {
            for (int dz = -16; dz <= 16; dz++) {
                for (int dy = -8; dy <= 8; dy++) {
                    scan.set(targetX + dx, baseY + dy, targetZ + dz);
                    if (level.getBlockState(scan).is(SecretFireBlocks.ANCIENT_ALTAR)) {
                        BlockPos found = scan.immutable();
                        DeadEarthSavedData.get(level).registerLaunchShelter(found);
                        return found;
                    }
                }
            }
        }

        BlockPos center = new BlockPos(targetX, baseY, targetZ);
        RandomSource rng = RandomSource.create(level.getSeed() ^ center.asLong() ^ 0xA49E71CL);
        BlockPos altarPos = buildShelterLayout(level, center, rng, false);

        DeadEarthSavedData.get(level).setLastLaunchShelter(altarPos);
        return altarPos;
    }

    private static BlockPos buildShelterLayout(
            WorldGenLevel level,
            BlockPos center,
            RandomSource rng,
            boolean checkWritableFloor
    ) {
        Direction launchDir = Direction.from2DDataValue(rng.nextInt(4));
        Direction sideDir = launchDir.getClockWise();

        BlockState brick = SecretFireBlocks.BASALT_ALLOY_BRICKS.defaultBlockState();
        BlockState panel = SecretFireBlocks.PLATED_IRIDIUM_PANEL.defaultBlockState();
        BlockState column = SecretFireBlocks.CHISELED_CRYO_MONOLITH.defaultBlockState();
        BlockState slab = Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState deckLamp = SecretFireBlocks.THERMONITE_BEACON_LAMP.defaultBlockState();

        // 1. Level compacted 7x7 launch apron & clear open flight headroom above pad
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                BlockPos floorPos = center.offset(dx, 0, dz);
                if (checkWritableFloor && !WorldGenSafety.isWritable(level, floorPos)) {
                    continue;
                }
                boolean centerStrip = Math.abs(dx * launchDir.getStepX() + dz * launchDir.getStepZ()) <= 2
                        && Math.abs(dx * sideDir.getStepX() + dz * sideDir.getStepZ()) <= 1;
                BlockState padBlock = centerStrip ? panel : (rng.nextInt(3) == 0 ? basalt : brick);
                WorldGenSafety.safeSetBlock(level, floorPos, padBlock);
                WorldGenSafety.fillFoundationDown(level, floorPos.below(), brick, 7);
                WorldGenSafety.clearAirColumn(level, floorPos, 1, 7);
            }
        }

        // 2. Stepped rear blast-deflector wall (opposite to launch direction)
        BlockPos backOrigin = center.relative(launchDir.getOpposite(), 3);
        for (int w = -2; w <= 2; w++) {
            BlockPos colBase = backOrigin.relative(sideDir, w);
            int wallH = Math.abs(w) == 2 ? 2 : 3;
            for (int h = 1; h <= wallH; h++) {
                if (h == wallH && rng.nextInt(4) == 0) {
                    continue;
                }
                WorldGenSafety.safeSetBlock(level, colBase.above(h), Math.abs(w) == 2 ? column : brick);
            }
        }

        // 3. Flank guide stanchions, flush deck guide lights & weathered debris slabs
        for (int side : new int[]{-2, 2}) {
            BlockPos pBack = center.relative(sideDir, side).relative(launchDir.getOpposite(), 1);
            BlockPos pFront = center.relative(sideDir, side).relative(launchDir, 1);
            WorldGenSafety.safeSetBlock(level, pBack.above(1), column);
            WorldGenSafety.safeSetBlock(level, pBack.above(2), slab);
            WorldGenSafety.safeSetBlock(level, pFront.above(1), rng.nextBoolean() ? column : basalt);
            WorldGenSafety.safeSetBlock(level, center.relative(sideDir, side).relative(launchDir, 2), deckLamp);
        }

        // 4. Awakened Return Ancient Altar Gateway along central shelter terrace
        BlockPos altarPos = center.above(1);
        BlockPos altarFore = altarPos.relative(launchDir, 1);
        WorldGenSafety.safeSetBlock(level, center.relative(launchDir, 1), panel);
        BlockState returnAltar = SecretFireBlocks.ANCIENT_ALTAR.defaultBlockState().setValue(AncientAltarBlock.LIT, true);
        WorldGenSafety.safeSetBlock(level, altarPos, returnAltar);
        if (level.getBlockEntity(altarPos) instanceof AncientAltarBlockEntity altarBe) {
            altarBe.setAscensionColumn(true);
        }
        WorldGenSafety.safeSetBlock(level, altarFore, slab);

        // 5. Beacon guide pylon anchored down into canyon slope
        BlockPos post = center.relative(sideDir, -3).relative(launchDir.getOpposite(), 2);
        WorldGenSafety.fillFoundationDown(level, post.below(), brick, 7);
        WorldGenSafety.safeSetBlock(level, post.above(1), column);
        WorldGenSafety.safeSetBlock(level, post.above(2), SecretFireBlocks.CRYO_CRYSTAL_LAMP.defaultBlockState());
        return altarPos;
    }
}
