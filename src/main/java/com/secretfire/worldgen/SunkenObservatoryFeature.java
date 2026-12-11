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
 * Sönmüş Gözlemevi (secretfire:sunken_observatory):
 * High-ridge basalt & polished-blackstone astronomical observatory with a half-collapsed stone dome,
 * skyward stone reticle, extinguished parapet beacon altar, mineral supply chest,
 * and Tablet 1 (Kopuş Kaydı) or Tablet 2 (Fırlatma Kaydı).
 */
public final class SunkenObservatoryFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<SunkenObservatoryFeature> CODEC =
            MapCodec.unit(SunkenObservatoryFeature::new);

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
        if (Math.hypot(origin.getX(), origin.getZ()) < 56.0) {
            return false;
        }
        int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ()) - 1;
        if (groundY < 64 || groundY > 124) {
            return false;
        }
        BlockPos center = new BlockPos(origin.getX(), groundY, origin.getZ());
        if (!WorldGenSafety.isWritable(level, center)) {
            return false;
        }
        BlockState groundState = WorldGenSafety.safeGetBlockState(level, center);
        if (groundState.isAir() || groundState.canBeReplaced()) {
            return false;
        }

        // Prefer raised crater rims & basalt plateau edges while avoiding bottomless sheer drops
        int minSampleY = groundY;
        int maxSampleY = groundY;
        for (int[] sample : new int[][]{{-4, 0}, {4, 0}, {0, -4}, {0, 4}}) {
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + sample[0], center.getZ() + sample[1]) - 1;
            minSampleY = Math.min(minSampleY, sy);
            maxSampleY = Math.max(maxSampleY, sy);
        }
        if (maxSampleY - minSampleY > 9) {
            return false;
        }

        RandomSource rng = RandomSource.create(random.nextLong() ^ origin.asLong() ^ 0x51A943L);

        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState polishedBasalt = Blocks.POLISHED_BASALT.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState blackstoneBrick = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState crackedBrick = Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState chiseled = Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
        BlockState wall = Blocks.POLISHED_BLACKSTONE_WALL.defaultBlockState();
        BlockState tuff = Blocks.TUFF.defaultBlockState();
        BlockState topSlab = Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        BlockState bottomSlab = Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);

        // 1. Concentric foundation skirt & sunken floor terrace + weathered ash drift
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                double dist = Math.hypot(dx, dz);
                if (dist > 6.3) {
                    continue;
                }
                BlockPos pos = center.offset(dx, 0, dz);
                if (dist > 5.3) {
                    if (rng.nextInt(3) == 0) {
                        int edgeY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()) - 1;
                        if (Math.abs(edgeY - groundY) <= 2) {
                            BlockPos edgePos = new BlockPos(pos.getX(), edgeY, pos.getZ());
                            if (!WorldGenSafety.safeGetBlockState(level, edgePos).isAir()
                                    && WorldGenSafety.safeGetBlockState(level, edgePos.above()).isAir()) {
                                WorldGenSafety.safeSetBlock(level, edgePos.above(),
                                        (rng.nextBoolean() ? bottomSlab : SecretFireBlocks.FROST_CRUST.defaultBlockState()));
                            }
                        }
                    }
                    continue;
                }
                WorldGenSafety.fillFoundationDown(level, pos.below(), basalt, 12);
                WorldGenSafety.clearAirColumn(level, pos, 1, 9);

                BlockState floor;
                if (dist <= 1.2) {
                    floor = chiseled;
                } else if (Math.abs(dist - 2.8) < 0.55) {
                    floor = smoothBasalt;
                } else if (((dx * 17 + dz * 29) & 3) == 0) {
                    floor = crackedBrick;
                } else {
                    floor = blackstoneBrick;
                }
                WorldGenSafety.safeSetBlock(level, pos, floor);
            }
        }

        // 2. Stepped south entry threshold cutting through the outer wall
        for (int dx = -1; dx <= 1; dx++) {
            BlockPos stepPos = center.offset(dx, 1, 5);
            WorldGenSafety.safeSetBlock(level, stepPos, bottomSlab);
        }

        // 3. Circular perimeter masonry + ribbed basalt pilasters + half-collapsed skyward dome
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                double dist = Math.hypot(dx, dz);
                if (dist < 4.15 || dist > 5.35) {
                    continue;
                }
                // South entry portal gap
                if (dz >= 4 && Math.abs(dx) <= 1) {
                    continue;
                }

                boolean pilaster = (Math.abs(dx) == 3 && Math.abs(dz) == 3)
                        || (dx == 0 && dz == -5)
                        || (Math.abs(dx) == 5 && dz == 0);
                // Asymmetric collapse: north/west half rises higher into a half-dome, southeast is lower/ruined
                int wallHeight;
                if (dz <= 0 && dx <= 2) {
                    wallHeight = pilaster ? 4 : 3;
                } else if (dz <= 2) {
                    wallHeight = pilaster ? 3 : 2;
                } else {
                    wallHeight = (Math.abs(dx) + Math.abs(dz)) % 2 == 0 ? 2 : 1;
                }

                for (int h = 1; h <= wallHeight; h++) {
                    BlockState wallMat;
                    if (pilaster) {
                        wallMat = polishedBasalt;
                    } else if (h == 1 && rng.nextInt(4) == 0) {
                        wallMat = crackedBrick;
                    } else if (h == 2 && (Math.abs(dx) + Math.abs(dz)) % 3 == 0) {
                        wallMat = tuff;
                    } else {
                        wallMat = blackstoneBrick;
                    }
                    WorldGenSafety.safeSetBlock(level, center.offset(dx, h, dz), wallMat);
                }

                // Weathered parapet crown & ash wind-drift on NW flank
                if (dx <= -3 && dz <= -2 && WorldGenSafety.safeGetBlockState(level, center.offset(dx - 1, 1, dz)).isAir()) {
                    WorldGenSafety.safeSetBlock(level, center.offset(dx - 1, 1, dz), tuff);
                }
            }
        }

        // 4. Stepped partial stone dome arching over the northern/western arc, opening toward zenith
        for (int dx = -4; dx <= 3; dx++) {
            for (int dz = -4; dz <= 1; dz++) {
                double dist = Math.hypot(dx, dz);
                if (dist < 2.25 || dist > 4.25) {
                    continue;
                }
                if (dx > 1 && dz > -2) {
                    continue; // Broken dome aperture revealing sky
                }
                int roofY = dist >= 3.3 ? 4 : 5;
                Direction facingCenter = Math.abs(dx) >= Math.abs(dz)
                        ? (dx < 0 ? Direction.WEST : Direction.EAST)
                        : (dz < 0 ? Direction.NORTH : Direction.SOUTH);
                BlockState arch = roofY == 4
                        ? Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, facingCenter)
                        : topSlab;
                WorldGenSafety.safeSetBlock(level, center.offset(dx, roofY, dz), arch);
            }
        }

        // 5. Central stone astronomical sighting reticle aimed toward sky
        WorldGenSafety.safeSetBlock(level, center.offset(0, 1, -1), chiseled);
        WorldGenSafety.safeSetBlock(level, center.offset(0, 2, -1), wall);
        WorldGenSafety.safeSetBlock(level, center.offset(0, 3, 0), wall);

        // 6. Tablet 1 or 2 + Mineral Supply Chest + Parapet Beacon Altar
        int chunkSum = Math.floorMod((origin.getX() >> 4) * 31 + (origin.getZ() >> 4) * 17, 2);
        int tabletId = (chunkSum == 0) ? 1 : 2;
        WorldGenSafety.safeSetBlock(level, center.offset(-2, 0, -2), chiseled);
        WorldGenSafety.placeTabletStele(level, center.offset(-2, 1, -2), tabletId, Direction.SOUTH);

        WorldGenSafety.placeMineralSupplyChest(level, center.offset(2, 1, -2), Direction.SOUTH, rng, false);

        // Sheltered Soul Campfire + working Field Heater under the northern half-dome roof
        WorldGenSafety.safeSetBlock(level, center.offset(-3, 0, -1), Blocks.SOUL_SOIL.defaultBlockState());
        WorldGenSafety.safeSetBlock(
                level,
                center.offset(-3, 1, -1),
                Blocks.SOUL_CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true)
        );
        WorldGenSafety.safeSetBlock(
                level,
                center.offset(3, 1, -1),
                SecretFireBlocks.FIELD_HEATER.defaultBlockState()
                        .setValue(FieldHeaterBlock.LIT, true)
                        .setValue(FieldHeaterBlock.FUEL, 4)
        );

        // Recessed Cryo Lamp in western pilaster base + stepped north-west outer buttress stairs to reach parapet beacon
        WorldGenSafety.safeSetBlock(level, center.offset(-3, 2, -3), SecretFireBlocks.CRYO_CRYSTAL_LAMP.defaultBlockState());
        for (int s = 1; s <= 4; s++) {
            BlockPos stepCol = center.offset(-4 + s, 0, -6);
            WorldGenSafety.fillFoundationDown(level, stepCol, basalt, 8);
            WorldGenSafety.clearAirColumn(level, stepCol, 1, 6);
            for (int h = 1; h < s; h++) {
                WorldGenSafety.safeSetBlock(level, stepCol.above(h), polishedBasalt);
            }
            WorldGenSafety.safeSetBlock(level, stepCol.above(s),
                    Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST));
        }

        // Extinguished Beacon Altar mounted on north pier crown
        BlockPos altarPos = center.offset(0, 5, -5);
        WorldGenSafety.safeSetBlock(level, center.offset(0, 4, -5), chiseled);
        if (WorldGenSafety.safeSetBlock(
                level,
                altarPos,
                SecretFireBlocks.ANCIENT_ALTAR.defaultBlockState().setValue(AncientAltarBlock.LIT, false)
        ) && level.getBlockEntity(altarPos) instanceof AncientAltarBlockEntity altarBe) {
            altarBe.setObservatoryBeacon(true);
        }
        return true;
    }
}
