package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Jeotermal Çatlak ve Sıcak Mağara Cebi (secretfire:geothermal_vent):
 * Subterranean (y = 16..48) basalt heat pocket heated by central MAGMA_BLOCK + eternal SOUL_FIRE vents,
 * surrounded by rich EMBER_METEORITE ore veins and 1-2 warming BasaltBackEntity (spawned safely on ServerLevel).
 * Thaws nearby stone (-28% freeze penalty lifted) and recharges placed Seyyar Fener within 3 blocks.
 */
public final class GeothermalVentFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<GeothermalVentFeature> CODEC =
            MapCodec.unit(GeothermalVentFeature::new);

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
        if (origin.getY() < 16 || origin.getY() > 48 || Math.hypot(origin.getX(), origin.getZ()) < 28.0) {
            return false;
        }
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ());
        boolean tectonicFissureFloor = false;
        if (surfaceY - origin.getY() < 8) {
            return false; // Strictly subterranean pockets so no circular rings appear on the surface
        }
        BlockState anchor = WorldGenSafety.safeGetBlockState(level, origin.below(2));
        if (anchor.isAir()) {
            return false;
        }

        RandomSource rng = RandomSource.create(random.nextLong() ^ origin.asLong() ^ 0x6E07EA1L);

        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState geoVein = SecretFireBlocks.GEOTHERMAL_VEIN_STONE.defaultBlockState();
        BlockState magma = Blocks.MAGMA_BLOCK.defaultBlockState();
        BlockState soulSoil = Blocks.SOUL_SOIL.defaultBlockState();
        BlockState soulFire = Blocks.SOUL_FIRE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState meteorite = SecretFireBlocks.EMBER_METEORITE.defaultBlockState();

        // 1. Carve vaulted basalt & geothermal-vein pocket or fissure hearth
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                double horiz = Math.hypot(dx, dz);
                if (horiz > 5.4) {
                    continue;
                }
                for (int dy = -2; dy <= 5; dy++) {
                    double norm = (dx * dx + dz * dz) / 26.0 + (dy * dy) / 22.0;
                    BlockPos pos = origin.offset(dx, dy, dz);
                    if (dy <= -1) {
                        if (horiz <= 4.4) {
                            BlockState floor = rng.nextInt(4) == 0 ? geoVein : (((dx + dz) & 1) == 0 ? smoothBasalt : basalt);
                            WorldGenSafety.safeSetBlock(level, pos, floor);
                        }
                    } else if (norm <= 0.72) {
                        if (!tectonicFissureFloor || dy <= 2) {
                            WorldGenSafety.safeSetBlock(level, pos, air);
                        }
                    } else if (norm <= 1.05 && dy >= 0 && (!tectonicFissureFloor || dy <= 1)) {
                        BlockState shell = rng.nextInt(3) == 0 ? geoVein : (rng.nextInt(4) == 0 ? blackstone : basalt);
                        WorldGenSafety.safeSetBlock(level, pos, shell);
                    }
                }
            }
        }

        // 2. Central thermal vent core (MAGMA_BLOCK collar + SOUL_SOIL + eternal SOUL_FIRE)
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos ventBase = origin.offset(dx, -1, dz);
                if (dx == 0 && dz == 0) {
                    WorldGenSafety.safeSetBlock(level, ventBase.below(), magma);
                    WorldGenSafety.safeSetBlock(level, ventBase, soulSoil);
                    WorldGenSafety.safeSetBlock(level, origin, soulFire);
                } else {
                    WorldGenSafety.safeSetBlock(level, ventBase, magma);
                    if (Math.abs(dx) + Math.abs(dz) == 1 && rng.nextBoolean()) {
                        WorldGenSafety.safeSetBlock(level, ventBase.above(), basalt);
                    }
                }
            }
        }

        // Flanking low basalt vent rim chimneys
        for (int[] chimney : new int[][]{{-2, -2}, {2, -2}, {-2, 2}, {2, 2}}) {
            int h = 1 + rng.nextInt(2);
            for (int y = 0; y < h; y++) {
                WorldGenSafety.safeSetBlock(level, origin.offset(chimney[0], y, chimney[1]), smoothBasalt);
            }
        }

        // 3. Rich EMBER_METEORITE ore veins around warm pocket rim
        int[][] veinOffsets = {
                {4, 0, -1}, {4, 1, 0}, {-4, 0, 1}, {-4, 1, 1},
                {0, 0, 4}, {1, 1, 4}, {-1, 0, -4}, {1, 0, -4}
        };
        int placedVeins = 0;
        for (int[] vo : veinOffsets) {
            if (placedVeins < 6 || rng.nextBoolean()) {
                WorldGenSafety.safeSetBlock(level, origin.offset(vo[0], vo[1], vo[2]), meteorite);
                placedVeins++;
            }
        }

        // 4. Deferred ServerLevel main-thread spawn for 1-2 warming Kaya Sırtlı (C2ME safe)
        DeadEarthEnvironmentManager.enqueueGeothermalBasaltBackSpawn(origin.immutable(), 1 + rng.nextInt(2));
        return true;
    }
}
