package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import com.secretfire.block.SecretFireBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Rich exoplanetary surface geology & environmental storytelling for 9th Planet (secretfire:dead_earth_surface_details):
 * - Layered frost_crust drifts & blue-ice/obsidian cryo-shards
 * - Sculpted basalt outcrops with slab rubble skirts & organ-pipe basalt columns
 * - Glowing geothermal fumarole chimneys & magma/vein fissures
 * - Oblique meteorite impact scars & ejecta debris fans
 * - Fallen ancient monoliths, buried conduit trenches, wayfinder cairns, and half-buried flagstone roads
 */
public final class DeadEarthSurfaceDetailsFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<DeadEarthSurfaceDetailsFeature> CODEC =
            MapCodec.unit(DeadEarthSurfaceDetailsFeature::new);
    /*?}*/
    private static final ThreadLocal<BlockPos.MutableBlockPos> TL_TOP =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
    private static final ThreadLocal<BlockPos.MutableBlockPos> TL_AUX =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

    private static final ResourceKey<Biome> FROZEN_METHANE_GLACIERS =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "frozen_methane_glaciers"));
    private static final ResourceKey<Biome> MAGNETIC_CANYONS =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "magnetic_canyons"));
    private static final ResourceKey<Biome> SULFUR_ASH_BASINS =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "sulfur_ash_basins"));
    private static final ResourceKey<Biome> THE_CALDERA =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "the_caldera"));

    /*? if >= 26.3 {*/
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
        if (Math.hypot(origin.getX(), origin.getZ()) < 24.0) {
            return false;
        }
        int baseY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ()) - 1;
        if (baseY < 24 || baseY > 118) {
            return false;
        }
        BlockPos.MutableBlockPos anchor = TL_TOP.get().set(origin.getX(), baseY, origin.getZ());
        if (!WorldGenSafety.isWritable(level, anchor) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, anchor))) {
            return false;
        }

        RandomSource rng = RandomSource.create(random.nextLong() ^ origin.asLong() ^ 0xDEADEA77L);
        int roll = rng.nextInt(100);
        BlockPos center = anchor.immutable();

        // Every Planet 9 biome owns its own silhouette: the frost plains grow crystal spires, the canyons
        // thrust up obsidian teeth, the basins smoke, the caldera splits open, and the wastes keep the
        // ruined colony trail. Biome keys are declared here so this server-side feature never touches a
        // client class.
        if (level.getBiome(anchor).is(FROZEN_METHANE_GLACIERS)) {
            if (roll < 7) {
                return placeCryoGeyserSpire(level, center, rng);
            }
            if (roll < 15) {
                return placeCryoIceVein(level, center, rng);
            }
            if (roll < 23) {
                return placeFrostCrustPatch(level, center, rng);
            }
            if (roll == 24) {
                return placeShatteredMonolith(level, center, rng);
            }
            return false;
        }

        if (level.getBiome(anchor).is(MAGNETIC_CANYONS)) {
            if (roll < 8) {
                return placeJaggedObsidianOutcrop(level, center, rng);
            }
            if (roll < 15) {
                return placeBasaltColumnCluster(level, center, rng);
            }
            if (roll < 20) {
                return placeAncientConduitRemnant(level, center, rng);
            }
            if (roll < 28 && baseY <= 44) {
                return placeWindingLavaFissure(level, center, rng);
            }
            return false;
        }

        if (level.getBiome(anchor).is(SULFUR_ASH_BASINS)) {
            if (roll < 9) {
                return placeGeothermalFumarole(level, center, rng);
            }
            if (roll < 17) {
                return placeBasaltOutcrop(level, center, rng);
            }
            if (roll < 24) {
                return placeScreeAndBoulderField(level, center, rng);
            }
            if (roll == 25) {
                return placeMeteoriteDebrisField(level, center, rng);
            }
            return false;
        }

        if (level.getBiome(anchor).is(THE_CALDERA)) {
            if (roll < 9) {
                return placeGeothermalFumarole(level, center, rng);
            }
            if (roll < 17) {
                return placeWindingLavaFissure(level, center, rng);
            }
            if (roll < 23) {
                return placeShatteredMonolith(level, center, rng);
            }
            if (roll < 28) {
                return placeBasaltColumnCluster(level, center, rng);
            }
            return false;
        }

        // dead_earth_wastes: the abandoned colony trail and its meteor scars
        if (roll < 6) {
            return placeWayfinderCairn(level, center, rng);
        }
        if (roll < 10) {
            return placeBrokenCausewayArch(level, center, rng);
        }
        if (roll < 15) {
            return placeBuriedFlagstoneRemnant(level, center, rng);
        }
        if (roll < 21) {
            return placeMeteoriteDebrisField(level, center, rng);
        }
        if (roll == 22) {
            return placeWideScorchedCrater(level, center, rng);
        }
        if (roll < 27 && baseY <= 44) {
            return placeWindingLavaFissure(level, center, rng);
        }
        // Leave open plains and mountain slopes clean dark basalt & volcanic rock
        return false;
    }

    private static boolean isProtectedBlock(BlockState bs) {
        return bs.is(SecretFireBlocks.ANCIENT_ALTAR)
                || bs.is(SecretFireBlocks.INSCRIBED_TABLET)
                || bs.is(Blocks.CHEST)
                || bs.is(Blocks.BLAST_FURNACE)
                || bs.is(Blocks.POLISHED_BLACKSTONE_BRICKS)
                || bs.is(Blocks.DEEPSLATE_TILES);
    }

    private static boolean placeFrostCrustPatch(WorldGenLevel level, BlockPos center, RandomSource rng) {
        BlockState crust = Blocks.BASALT.defaultBlockState();
        BlockState regolith = SecretFireBlocks.FROZEN_BASALT_REGOLITH.defaultBlockState();
        BlockState packedIce = Blocks.PACKED_ICE.defaultBlockState();
        int radius = 2 + rng.nextInt(3);
        int placed = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius + rng.nextInt(2)) {
                    continue;
                }
                int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + dx, center.getZ() + dz) - 1;
                if (Math.abs(sy - center.getY()) > 2) {
                    continue;
                }
                BlockPos top = new BlockPos(center.getX() + dx, sy, center.getZ() + dz);
                BlockPos above = top.above();
                if (!WorldGenSafety.isWritable(level, above)) {
                    continue;
                }
                BlockState floor = WorldGenSafety.safeGetBlockState(level, top);
                if (isProtectedBlock(floor) || floor.is(Blocks.MAGMA_BLOCK) || floor.is(SecretFireBlocks.GEOTHERMAL_VEIN_STONE)) {
                    continue;
                }
                if (WorldGenSafety.safeGetBlockState(level, above).isAir()) {
                    if (dx == 0 && dz == 0 && rng.nextInt(3) == 0) {
                        WorldGenSafety.safeSetBlock(level, top, packedIce);
                    } else if (rng.nextInt(3) == 0) {
                        WorldGenSafety.safeSetBlock(level, top, regolith);
                    }
                    if (WorldGenSafety.safeSetBlock(level, above, crust)) {
                        placed++;
                    }
                }
            }
        }
        return placed > 0;
    }

    private static boolean placeBasaltOutcrop(WorldGenLevel level, BlockPos center, RandomSource rng) {
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState tuff = Blocks.TUFF.defaultBlockState();
        BlockState slab = Blocks.BLACKSTONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        BlockState regolith = SecretFireBlocks.FROZEN_BASALT_REGOLITH.defaultBlockState();

        int rocks = 2 + rng.nextInt(4);
        int placed = 0;
        for (int i = 0; i < rocks; i++) {
            int ox = rng.nextInt(6) - 3;
            int oz = rng.nextInt(6) - 3;
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + ox, center.getZ() + oz) - 1;
            if (Math.abs(sy - center.getY()) > 3) {
                continue;
            }
            BlockPos base = new BlockPos(center.getX() + ox, sy, center.getZ() + oz);
            if (!WorldGenSafety.isWritable(level, base) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, base))) {
                continue;
            }
            WorldGenSafety.fillFoundationDown(level, base, basalt, 3);
            int h = 1 + rng.nextInt(3);
            for (int y = 1; y <= h; y++) {
                BlockState mat = (y == h && h >= 2) ? smoothBasalt : (rng.nextInt(3) == 0 ? blackstone : (rng.nextInt(4) == 0 ? tuff : basalt));
                if (WorldGenSafety.safeSetBlock(level, base.above(y), mat)) {
                    placed++;
                }
            }
            if (h >= 2 && rng.nextInt(2) == 0) {
                WorldGenSafety.safeSetBlock(level, base.above(h + 1), slab);
            }
            if (rng.nextBoolean() && WorldGenSafety.safeGetBlockState(level, base.east().above()).isAir()
                    && !WorldGenSafety.safeGetBlockState(level, base.east()).isAir()) {
                WorldGenSafety.safeSetBlock(level, base.east().above(), slab);
            }
            if (rng.nextBoolean()) {
                WorldGenSafety.safeSetBlock(level, base.west(), regolith);
            }
        }
        return placed > 0;
    }

    /**
     * Cryovolcanic frost vein of packed_ice and blue_ice embedded along high basalt ridges and shelves.
     */
    private static boolean placeCryoIceVein(WorldGenLevel level, BlockPos center, RandomSource rng) {
        BlockState packedIce = Blocks.PACKED_ICE.defaultBlockState();
        BlockState blueIce = Blocks.BLUE_ICE.defaultBlockState();
        BlockState crust = Blocks.BASALT.defaultBlockState();
        double angle = rng.nextDouble() * Math.PI * 2.0;
        double dx = Math.cos(angle);
        double dz = Math.sin(angle);
        double phase = rng.nextDouble() * Math.PI * 2.0;
        int halfLen = 3 + rng.nextInt(3);
        int placed = 0;

        for (int t = -halfLen; t <= halfLen; t++) {
            double curve = Math.sin(t * 0.55 + phase) * 1.1;
            int wx = center.getX() + (int) Math.round(dx * t - dz * curve);
            int wz = center.getZ() + (int) Math.round(dz * t + dx * curve);
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz) - 1;
            if (Math.abs(sy - center.getY()) > 3) {
                continue;
            }
            BlockPos top = new BlockPos(wx, sy, wz);
            if (!WorldGenSafety.isWritable(level, top) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, top))) {
                continue;
            }
            BlockState existing = WorldGenSafety.safeGetBlockState(level, top);
            if (existing.is(Blocks.LAVA) || existing.is(Blocks.MAGMA_BLOCK)) {
                continue;
            }
            BlockState veinMat = (Math.abs(t) <= 1 || rng.nextInt(3) == 0) ? blueIce : packedIce;
            if (WorldGenSafety.safeSetBlock(level, top, veinMat)) {
                placed++;
            }
            if (rng.nextInt(2) == 0 && WorldGenSafety.safeGetBlockState(level, top.above()).isAir()) {
                WorldGenSafety.safeSetBlock(level, top.above(), crust);
            }
        }
        return placed > 0;
    }

    /**
     * Sharp clustered Obsidian Rock Outcrops & Jagged Volcanic Spires jutting naturally from basalt ridges.
     */
    private static boolean placeJaggedObsidianOutcrop(WorldGenLevel level, BlockPos center, RandomSource rng) {
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState cryingObsidian = Blocks.BLACKSTONE.defaultBlockState();
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState basalt = Blocks.BASALT.defaultBlockState();

        int blades = 2 + rng.nextInt(3);
        int placed = 0;
        double baseAngle = rng.nextDouble() * Math.PI * 2.0;

        for (int b = 0; b < blades; b++) {
            int bx = center.getX() + (b == 0 ? 0 : rng.nextInt(5) - 2);
            int bz = center.getZ() + (b == 0 ? 0 : rng.nextInt(5) - 2);
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz) - 1;
            if (Math.abs(sy - center.getY()) > 4) {
                continue;
            }
            BlockPos foot = new BlockPos(bx, sy, bz);
            if (!WorldGenSafety.isWritable(level, foot) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, foot))) {
                continue;
            }
            WorldGenSafety.fillFoundationDown(level, foot, blackstone, 4);
            int height = (b == 0 ? 3 : 2) + rng.nextInt(3);
            double tiltAngle = baseAngle + (rng.nextDouble() - 0.5) * 0.65;
            int skewX = (int) Math.round(Math.cos(tiltAngle));
            int skewZ = (int) Math.round(Math.sin(tiltAngle));

            for (int y = 0; y <= height; y++) {
                int ox = (y >= height - 1) ? skewX : 0;
                int oz = (y >= height - 1) ? skewZ : 0;
                BlockPos spire = foot.offset(ox, y, oz);
                if (!WorldGenSafety.isWritable(level, spire)) {
                    continue;
                }
                if (y >= height - 1 && (ox != 0 || oz != 0)) {
                    WorldGenSafety.fillFoundationDown(level, spire.below(), obsidian, 2);
                }
                BlockState mat = (y == height && rng.nextInt(3) == 0)
                        ? cryingObsidian
                        : (y == 0 && rng.nextBoolean() ? basalt : obsidian);
                if (WorldGenSafety.safeSetBlock(level, spire, mat)) {
                    placed++;
                }
            }
        }
        return placed > 0;
    }

    private static boolean placeBuriedFlagstoneRemnant(WorldGenLevel level, BlockPos center, RandomSource rng) {
        double dist = Math.hypot(center.getX(), center.getZ());
        if (dist < 28.0) {
            return false;
        }
        double fx = -center.getX() / dist;
        double fz = -center.getZ() / dist;
        BlockState cracked = Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState brick = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState slab = Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        BlockState regolith = SecretFireBlocks.FROZEN_BASALT_REGOLITH.defaultBlockState();

        int placed = 0;
        for (int t = -3; t <= 3; t++) {
            for (int w = -1; w <= 1; w++) {
                if (rng.nextInt(5) == 0) {
                    continue;
                }
                int wx = center.getX() + (int) Math.round(fx * t - fz * w);
                int wz = center.getZ() + (int) Math.round(fz * t + fx * w);
                int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz) - 1;
                if (Math.abs(sy - center.getY()) > 2) {
                    continue;
                }
                BlockPos pos = new BlockPos(wx, sy, wz);
                if (!WorldGenSafety.isWritable(level, pos) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, pos))) {
                    continue;
                }
                BlockState tile = (Math.abs(w) == 1 && rng.nextBoolean())
                        ? regolith
                        : (rng.nextInt(3) == 0 ? brick : (rng.nextBoolean() ? cracked : slab));
                if (WorldGenSafety.safeSetBlock(level, pos, tile)) {
                    placed++;
                }
            }
        }
        return placed > 0;
    }

    private static boolean placeBasaltColumnCluster(WorldGenLevel level, BlockPos center, RandomSource rng) {
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState polishedBasalt = Blocks.POLISHED_BASALT.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState slab = Blocks.DEEPSLATE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        int columns = 4 + rng.nextInt(4);
        int placed = 0;
        for (int i = 0; i < columns; i++) {
            int ox = rng.nextInt(6) - 3;
            int oz = rng.nextInt(6) - 3;
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + ox, center.getZ() + oz) - 1;
            if (Math.abs(sy - center.getY()) > 3) {
                continue;
            }
            BlockPos base = new BlockPos(center.getX() + ox, sy, center.getZ() + oz);
            if (!WorldGenSafety.isWritable(level, base) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, base))) {
                continue;
            }
            WorldGenSafety.fillFoundationDown(level, base, basalt, 4);
            int height = 2 + rng.nextInt(4);
            for (int y = 1; y <= height; y++) {
                BlockState colState = (y == height)
                        ? smoothBasalt
                        : (y % 2 == 0 ? polishedBasalt : basalt);
                if (WorldGenSafety.safeSetBlock(level, base.above(y), colState)) {
                    placed++;
                }
            }
            if (rng.nextInt(3) == 0 && WorldGenSafety.safeGetBlockState(level, base.east().above()).isAir()
                    && !WorldGenSafety.safeGetBlockState(level, base.east()).isAir()) {
                WorldGenSafety.safeSetBlock(level, base.east().above(), rng.nextBoolean() ? slab : Blocks.BASALT.defaultBlockState());
            }
        }
        return placed > 0;
    }

    /**
     * Sinuous winding lava & magma fissure crack carved organically through basalt valleys (never a donut ring).
     */
    private static boolean placeWindingLavaFissure(WorldGenLevel level, BlockPos center, RandomSource rng) {
        BlockState vein = SecretFireBlocks.GEOTHERMAL_VEIN_STONE.defaultBlockState();
        BlockState magma = Blocks.MAGMA_BLOCK.defaultBlockState();
        BlockState lava = Blocks.LAVA.defaultBlockState();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();

        double angle = rng.nextDouble() * Math.PI * 2.0;
        double dirX = Math.cos(angle);
        double dirZ = Math.sin(angle);
        double latX = -dirZ;
        double latZ = dirX;
        double phase = rng.nextDouble() * Math.PI * 2.0;
        double waveFreq = 0.34 + rng.nextDouble() * 0.22;
        double waveAmp = 1.6 + rng.nextDouble() * 1.4;
        int halfLen = 5 + rng.nextInt(4);
        int placed = 0;

        BlockPos.MutableBlockPos top = TL_TOP.get();
        BlockPos.MutableBlockPos aux = TL_AUX.get();
        for (int t = -halfLen; t <= halfLen; t++) {
            double meander = Math.sin(t * waveFreq + phase) * waveAmp;
            int wx = center.getX() + (int) Math.round(dirX * t + latX * meander);
            int wz = center.getZ() + (int) Math.round(dirZ * t + latZ * meander);
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz) - 1;
            if (Math.abs(sy - center.getY()) > 3) {
                continue;
            }
            top.set(wx, sy, wz);
            if (!WorldGenSafety.isWritable(level, top) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, top))) {
                continue;
            }

            // Seal sides & bed around the crack first so lava never leaks into open air
            for (int side = -1; side <= 1; side += 2) {
                int lx = wx + (int) Math.round(latX * side);
                int lz = wz + (int) Math.round(latZ * side);
                aux.set(lx, sy, lz);
                if (WorldGenSafety.isWritable(level, aux) && !isProtectedBlock(WorldGenSafety.safeGetBlockState(level, aux))) {
                    WorldGenSafety.fillFoundationDown(level, aux.set(lx, sy - 1, lz), blackstone, 3);
                    aux.set(lx, sy, lz);
                    WorldGenSafety.safeSetBlock(level, aux, rng.nextInt(4) == 0 ? obsidian : (rng.nextBoolean() ? vein : blackstone));
                }
            }
            WorldGenSafety.fillFoundationDown(level, aux.set(wx, sy - 2, wz), obsidian, 3);
            WorldGenSafety.safeSetBlock(level, aux.set(wx, sy - 1, wz), rng.nextInt(3) == 0 ? vein : magma);

            boolean interior = Math.abs(t) <= halfLen - 2;
            boolean sealedBed = !WorldGenSafety.safeGetBlockState(level, aux.set(wx, sy - 1, wz)).isAir()
                    && !WorldGenSafety.safeGetBlockState(level, aux.set(wx, sy, wz - 1)).isAir()
                    && !WorldGenSafety.safeGetBlockState(level, aux.set(wx, sy, wz + 1)).isAir()
                    && !WorldGenSafety.safeGetBlockState(level, aux.set(wx + 1, sy, wz)).isAir()
                    && !WorldGenSafety.safeGetBlockState(level, aux.set(wx - 1, sy, wz)).isAir();
            if (interior && sealedBed && rng.nextInt(4) != 0) {
                if (WorldGenSafety.safeSetBlock(level, top, lava)) {
                    placed++;
                }
            } else {
                if (WorldGenSafety.safeSetBlock(level, top, Blocks.AIR.defaultBlockState())) {
                    placed++;
                }
            }
        }
        return placed > 0;
    }

    /**
     * Surface Geothermal Fumarole Chimney: grounded tuff/basalt mound with glowing MAGMA_BLOCK + SOUL_FIRE throat.
     * Creates dramatic warm visual beacons across dark regolith plains and vents rhythmic steam/embers live!
     */
    private static boolean placeGeothermalFumarole(WorldGenLevel level, BlockPos center, RandomSource rng) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + dx, center.getZ() + dz) - 1;
                if (Math.abs(sy - center.getY()) > 2) {
                    return false;
                }
                if (isProtectedBlock(WorldGenSafety.safeGetBlockState(level, new BlockPos(center.getX() + dx, sy, center.getZ() + dz)))) {
                    return false;
                }
            }
        }

        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState tuff = Blocks.TUFF.defaultBlockState();
        BlockState vein = SecretFireBlocks.GEOTHERMAL_VEIN_STONE.defaultBlockState();
        BlockState magma = Blocks.MAGMA_BLOCK.defaultBlockState();
        BlockState soulSoil = Blocks.SOUL_SOIL.defaultBlockState();
        BlockState soulFire = Blocks.SOUL_FIRE.defaultBlockState();
        BlockState slab = Blocks.BLACKSTONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);

        WorldGenSafety.fillFoundationDown(level, center.below(), basalt, 4);
        WorldGenSafety.safeSetBlock(level, center, soulSoil);
        WorldGenSafety.safeSetBlock(level, center.below(), magma);
        WorldGenSafety.safeSetBlock(level, center.above(), rng.nextInt(2) == 0 ? soulFire : Blocks.AIR.defaultBlockState());
        if (!WorldGenSafety.safeGetBlockState(level, center.above()).is(Blocks.SOUL_FIRE)) {
            WorldGenSafety.safeSetBlock(level, center, magma);
        }

        int[][] rim = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int i = 0; i < rim.length; i++) {
            int ox = rim[i][0];
            int oz = rim[i][1];
            BlockPos p = center.offset(ox, 0, oz);
            WorldGenSafety.fillFoundationDown(level, p.below(), basalt, 3);
            WorldGenSafety.safeSetBlock(level, p, i % 2 == 0 ? vein : tuff);
            int coneH = 1 + (rng.nextInt(3) == 0 ? 1 : 0);
            for (int y = 1; y <= coneH; y++) {
                WorldGenSafety.safeSetBlock(level, p.above(y), y == 2 ? slab : (rng.nextBoolean() ? basalt : tuff));
            }
        }
        for (int[] diag : new int[][]{{1, 1}, {-1, 1}, {1, -1}, {-1, -1}}) {
            BlockPos dp = center.offset(diag[0], 0, diag[1]);
            WorldGenSafety.fillFoundationDown(level, dp.below(), basalt, 2);
            WorldGenSafety.safeSetBlock(level, dp, rng.nextBoolean() ? tuff : vein);
            if (rng.nextBoolean() && WorldGenSafety.safeGetBlockState(level, dp.above()).isAir()) {
                WorldGenSafety.safeSetBlock(level, dp.above(), slab);
            }
        }
        return true;
    }

    /**
     * Oblique Meteorite Debris Fan: directional impact scar with exposed Star-Iron meteorite, obsidian glass, and tuff boulders.
     */
    private static boolean placeMeteoriteDebrisField(WorldGenLevel level, BlockPos center, RandomSource rng) {
        double angle = rng.nextDouble() * Math.PI * 2.0;
        double dx = Math.cos(angle);
        double dz = Math.sin(angle);
        BlockState meteorite = SecretFireBlocks.EMBER_METEORITE.defaultBlockState();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState tuff = Blocks.TUFF.defaultBlockState();
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState slab = Blocks.TUFF_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);

        int placed = 0;
        for (int step = 0; step < 5; step++) {
            int spread = step >= 2 ? (rng.nextInt(3) - 1) : 0;
            int wx = center.getX() + (int) Math.round(dx * step - dz * spread);
            int wz = center.getZ() + (int) Math.round(dz * step + dx * spread);
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz) - 1;
            if (Math.abs(sy - center.getY()) > 2) {
                continue;
            }
            BlockPos pos = new BlockPos(wx, sy, wz);
            if (!WorldGenSafety.isWritable(level, pos) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, pos))) {
                continue;
            }
            WorldGenSafety.fillFoundationDown(level, pos.below(), blackstone, 3);
            if (step == 0) {
                WorldGenSafety.safeSetBlock(level, pos, Blocks.AIR.defaultBlockState());
                WorldGenSafety.safeSetBlock(level, pos.below(), meteorite);
                placed++;
            } else if (step == 1) {
                WorldGenSafety.safeSetBlock(level, pos, obsidian);
                if (rng.nextBoolean()) {
                    WorldGenSafety.safeSetBlock(level, pos.above(), meteorite);
                }
                placed++;
            } else {
                BlockState debris = rng.nextInt(3) == 0 ? obsidian : (rng.nextBoolean() ? tuff : blackstone);
                WorldGenSafety.safeSetBlock(level, pos, debris);
                if (WorldGenSafety.safeGetBlockState(level, pos.above()).isAir() && rng.nextInt(2) == 0) {
                    WorldGenSafety.safeSetBlock(level, pos.above(), step == 2 ? tuff : slab);
                }
                placed++;
            }
        }
        return placed > 0;
    }

    /**
     * Fallen Ancient Monolith: standing fractured pedestal + toppled segmented basalt/blackstone pillar drums lying half-buried.
     */
    private static boolean placeShatteredMonolith(WorldGenLevel level, BlockPos center, RandomSource rng) {
        BlockState chiseled = Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
        BlockState brick = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState cracked = Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState polishedBasalt = Blocks.POLISHED_BASALT.defaultBlockState();
        BlockState wall = Blocks.POLISHED_BLACKSTONE_WALL.defaultBlockState();
        BlockState crust = Blocks.BASALT.defaultBlockState();

        WorldGenSafety.fillFoundationDown(level, center, Blocks.BLACKSTONE.defaultBlockState(), 4);
        WorldGenSafety.clearAirColumn(level, center, 1, 4);
        WorldGenSafety.safeSetBlock(level, center, chiseled);
        WorldGenSafety.safeSetBlock(level, center.above(1), brick);
        WorldGenSafety.safeSetBlock(level, center.above(2), rng.nextBoolean() ? wall : cracked);

        Direction fallDir = Direction.Plane.HORIZONTAL.getRandomDirection(rng);
        for (int dist = 2; dist <= 4; dist++) {
            BlockPos drumGround = center.relative(fallDir, dist);
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, drumGround.getX(), drumGround.getZ()) - 1;
            if (Math.abs(sy - center.getY()) > 2) {
                break;
            }
            BlockPos top = new BlockPos(drumGround.getX(), sy, drumGround.getZ());
            if (!WorldGenSafety.isWritable(level, top) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, top))) {
                break;
            }
            WorldGenSafety.fillFoundationDown(level, top, Blocks.BASALT.defaultBlockState(), 3);
            WorldGenSafety.safeSetBlock(level, top, dist == 3 ? chiseled : cracked);
            if (dist <= 3 && WorldGenSafety.safeGetBlockState(level, top.above()).isAir()) {
                WorldGenSafety.safeSetBlock(level, top.above(), dist == 2 ? polishedBasalt : crust);
            }
        }
        return true;
    }

    /**
     * Half-buried ancient stone conduit trench with a GEOTHERMAL_VEIN_STONE spine and flanking brick lips.
     */
    private static boolean placeAncientConduitRemnant(WorldGenLevel level, BlockPos center, RandomSource rng) {
        Direction dir = rng.nextBoolean() ? Direction.NORTH : Direction.EAST;
        Direction side = dir.getClockWise();
        BlockState vein = SecretFireBlocks.GEOTHERMAL_VEIN_STONE.defaultBlockState();
        BlockState brick = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState deepslateTile = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState wall = Blocks.POLISHED_BLACKSTONE_WALL.defaultBlockState();
        BlockState stair = Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, dir);

        int placed = 0;
        for (int t = -2; t <= 2; t++) {
            BlockPos p = center.relative(dir, t);
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()) - 1;
            if (Math.abs(sy - center.getY()) > 2) {
                continue;
            }
            BlockPos spine = new BlockPos(p.getX(), sy, p.getZ());
            if (!WorldGenSafety.isWritable(level, spine) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, spine))) {
                continue;
            }
            WorldGenSafety.fillFoundationDown(level, spine.below(), Blocks.BASALT.defaultBlockState(), 3);
            WorldGenSafety.safeSetBlock(level, spine, (t % 2 == 0) ? vein : deepslateTile);
            placed++;

            for (int s : new int[]{-1, 1}) {
                BlockPos flank = spine.relative(side, s);
                if (WorldGenSafety.isWritable(level, flank) && !isProtectedBlock(WorldGenSafety.safeGetBlockState(level, flank))) {
                    WorldGenSafety.fillFoundationDown(level, flank.below(), Blocks.BASALT.defaultBlockState(), 2);
                    WorldGenSafety.safeSetBlock(level, flank, brick);
                    if (Math.abs(t) == 1 && s == 1 && WorldGenSafety.safeGetBlockState(level, flank.above()).isAir()) {
                        WorldGenSafety.safeSetBlock(level, flank.above(), t == 1 ? wall : stair);
                    }
                }
            }
        }
        return placed > 0;
    }

    /**
     * Compact stone Wayfinder Cairn oriented gently toward Ana Ocak (0, 0), giving explorers natural sightline breadcrumbs.
     */
    private static boolean placeWayfinderCairn(WorldGenLevel level, BlockPos center, RandomSource rng) {
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState chiseled = Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
        BlockState wall = Blocks.POLISHED_BLACKSTONE_WALL.defaultBlockState();
        BlockState cap = rng.nextInt(3) == 0
                ? Blocks.BLACKSTONE.defaultBlockState()
                : SecretFireBlocks.GEOTHERMAL_VEIN_STONE.defaultBlockState();

        WorldGenSafety.fillFoundationDown(level, center, blackstone, 3);
        WorldGenSafety.clearAirColumn(level, center, 1, 4);
        WorldGenSafety.safeSetBlock(level, center, chiseled);
        WorldGenSafety.safeSetBlock(level, center.above(1), blackstone);
        WorldGenSafety.safeSetBlock(level, center.above(2), wall);
        WorldGenSafety.safeSetBlock(level, center.above(3), cap);

        // Pointer stone slab directed toward Ana Ocak (0, 0)
        Direction towardHearth = Math.abs(center.getX()) >= Math.abs(center.getZ())
                ? (center.getX() > 0 ? Direction.WEST : Direction.EAST)
                : (center.getZ() > 0 ? Direction.NORTH : Direction.SOUTH);
        BlockPos pointer = center.relative(towardHearth);
        int psy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pointer.getX(), pointer.getZ()) - 1;
        if (Math.abs(psy - center.getY()) <= 1) {
            BlockPos pTop = new BlockPos(pointer.getX(), psy, pointer.getZ());
            if (WorldGenSafety.safeGetBlockState(level, pTop.above()).isAir()) {
                WorldGenSafety.safeSetBlock(level, pTop.above(),
                        Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM));
            }
        }
        return true;
    }

    /**
     * Jagged meteorite fracture scar with buried Star-Iron ore, obsidian glass, and basalt rubble (no circular rings).
     */
    private static boolean placeImpactMicroCrater(WorldGenLevel level, BlockPos center, RandomSource rng) {
        return placeJaggedObsidianOutcrop(level, center, rng);
    }

    /**
     * Low-profile stepped basalt/tuff/blackstone scree & boulder clusters breaking up flat regolith expanses
     * without obstructing combat movement.
     */
    private static boolean placeScreeAndBoulderField(WorldGenLevel level, BlockPos center, RandomSource rng) {
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState tuff = Blocks.TUFF.defaultBlockState();
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState slabBlackstone = Blocks.BLACKSTONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        BlockState slabTuff = Blocks.TUFF_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        BlockState crust = Blocks.BASALT.defaultBlockState();

        int count = 6 + rng.nextInt(5);
        int placed = 0;
        for (int i = 0; i < count; i++) {
            int ox = rng.nextInt(9) - 4;
            int oz = rng.nextInt(9) - 4;
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + ox, center.getZ() + oz) - 1;
            if (Math.abs(sy - center.getY()) > 2) {
                continue;
            }
            BlockPos top = new BlockPos(center.getX() + ox, sy, center.getZ() + oz);
            BlockPos above = top.above();
            if (!WorldGenSafety.isWritable(level, above) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, top))) {
                continue;
            }
            if (!WorldGenSafety.safeGetBlockState(level, above).isAir()) {
                continue;
            }
            int roll = rng.nextInt(10);
            if (roll < 5) {
                if (WorldGenSafety.safeSetBlock(level, above, rng.nextBoolean() ? slabBlackstone : slabTuff)) {
                    placed++;
                }
            } else if (roll < 8) {
                BlockState rock = switch (rng.nextInt(4)) {
                    case 0 -> smoothBasalt;
                    case 1 -> tuff;
                    case 2 -> blackstone;
                    default -> basalt;
                };
                if (WorldGenSafety.safeSetBlock(level, above, rock)) {
                    placed++;
                }
                if (rng.nextInt(3) == 0 && WorldGenSafety.safeGetBlockState(level, above.above()).isAir()) {
                    WorldGenSafety.safeSetBlock(level, above.above(), slabBlackstone);
                }
            } else {
                if (WorldGenSafety.safeSetBlock(level, above, crust)) {
                    placed++;
                }
            }
        }
        return placed > 0;
    }

    /**
     * Fractured Cryo-Geyser Spire: frozen packed-ice & blue-ice vent rimmed with basalt slabs and frost crust
     * that emits twinkling frost glints in the low-gravity exosphere.
     */
    private static boolean placeCryoGeyserSpire(WorldGenLevel level, BlockPos center, RandomSource rng) {
        BlockState packedIce = Blocks.PACKED_ICE.defaultBlockState();
        BlockState blueIce = Blocks.BLUE_ICE.defaultBlockState();
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState crust = Blocks.BASALT.defaultBlockState();
        BlockState slab = Blocks.BLACKSTONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);

        WorldGenSafety.fillFoundationDown(level, center, basalt, 3);
        WorldGenSafety.clearAirColumn(level, center, 1, 5);
        int spireH = 2 + rng.nextInt(3);
        for (int y = 0; y <= spireH; y++) {
            BlockState mat = (y >= spireH - 1) ? blueIce : packedIce;
            WorldGenSafety.safeSetBlock(level, center.above(y), mat);
        }
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos adj = center.relative(dir);
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, adj.getX(), adj.getZ()) - 1;
            if (Math.abs(sy - center.getY()) <= 2) {
                BlockPos rim = new BlockPos(adj.getX(), sy, adj.getZ());
                if (WorldGenSafety.isWritable(level, rim) && !isProtectedBlock(WorldGenSafety.safeGetBlockState(level, rim))) {
                    WorldGenSafety.fillFoundationDown(level, rim.below(), basalt, 2);
                    WorldGenSafety.safeSetBlock(level, rim, rng.nextBoolean() ? smoothBasalt : packedIce);
                    if (WorldGenSafety.safeGetBlockState(level, rim.above()).isAir()) {
                        WorldGenSafety.safeSetBlock(level, rim.above(), rng.nextBoolean() ? crust : slab);
                    }
                }
            }
        }
        return true;
    }

    /**
     * Broken Ancient Causeway Arch: half-buried weathered blackstone buttress & fractured lintel.
     */
    private static boolean placeBrokenCausewayArch(WorldGenLevel level, BlockPos center, RandomSource rng) {
        Direction axis = rng.nextBoolean() ? Direction.NORTH : Direction.EAST;
        Direction span = axis.getClockWise();
        BlockState brick = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState cracked = Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState chiseled = Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
        BlockState wall = Blocks.POLISHED_BLACKSTONE_WALL.defaultBlockState();
        BlockState stairPos = Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, span);
        BlockState stairNeg = Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, span.getOpposite());
        BlockState crust = Blocks.BASALT.defaultBlockState();

        BlockPos leftBase = center.relative(span, -1);
        BlockPos rightBase = center.relative(span, 2);
        int leftY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, leftBase.getX(), leftBase.getZ()) - 1;
        int rightY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, rightBase.getX(), rightBase.getZ()) - 1;
        if (Math.abs(leftY - center.getY()) > 2 || Math.abs(rightY - center.getY()) > 2) {
            return false;
        }
        BlockPos lb = new BlockPos(leftBase.getX(), leftY, leftBase.getZ());
        BlockPos rb = new BlockPos(rightBase.getX(), rightY, rightBase.getZ());
        if (!WorldGenSafety.isWritable(level, lb) || !WorldGenSafety.isWritable(level, rb)
                || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, lb))
                || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, rb))) {
            return false;
        }

        WorldGenSafety.fillFoundationDown(level, lb, Blocks.BLACKSTONE.defaultBlockState(), 4);
        WorldGenSafety.fillFoundationDown(level, rb, Blocks.BLACKSTONE.defaultBlockState(), 4);
        WorldGenSafety.clearAirColumn(level, lb, 1, 5);
        WorldGenSafety.clearAirColumn(level, rb, 1, 5);

        // Left intact pillar + broken top
        WorldGenSafety.safeSetBlock(level, lb, chiseled);
        WorldGenSafety.safeSetBlock(level, lb.above(1), brick);
        WorldGenSafety.safeSetBlock(level, lb.above(2), cracked);
        WorldGenSafety.safeSetBlock(level, lb.above(3), brick);
        WorldGenSafety.safeSetBlock(level, lb.above(3).relative(span), stairNeg);

        // Right shorter ruined pier
        WorldGenSafety.safeSetBlock(level, rb, chiseled);
        WorldGenSafety.safeSetBlock(level, rb.above(1), cracked);
        WorldGenSafety.safeSetBlock(level, rb.above(2), rng.nextBoolean() ? wall : stairPos);

        // Fallen rubble between piers
        BlockPos mid = center.relative(span, 0);
        int midY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, mid.getX(), mid.getZ()) - 1;
        if (Math.abs(midY - center.getY()) <= 2) {
            BlockPos mTop = new BlockPos(mid.getX(), midY, mid.getZ());
            if (WorldGenSafety.isWritable(level, mTop) && !isProtectedBlock(WorldGenSafety.safeGetBlockState(level, mTop))) {
                WorldGenSafety.safeSetBlock(level, mTop, cracked);
            }
        }
        return true;
    }

    /**
     * Rare, wide, smooth bowl meteorite crater lined purely with dark scorched volcanic rock
     * (blackstone, smooth basalt, basalt) and zero bright white or purple clutter.
     */
    private static boolean placeWideScorchedCrater(WorldGenLevel level, BlockPos center, RandomSource rng) {
        if (Math.hypot(center.getX(), center.getZ()) < 40.0) {
            return false;
        }
        int radius = 5 + rng.nextInt(3); // 5..7 blocks wide smooth bowl
        int outer = radius + 2;
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState basalt = Blocks.BASALT.defaultBlockState();

        BlockPos.MutableBlockPos top = TL_TOP.get();
        BlockPos.MutableBlockPos aux = TL_AUX.get();
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > outer + 0.3) {
                    continue;
                }
                int wx = center.getX() + dx;
                int wz = center.getZ() + dz;
                int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz) - 1;
                if (Math.abs(sy - center.getY()) > 3) {
                    continue;
                }
                top.set(wx, sy, wz);
                if (!WorldGenSafety.isWritable(level, top) || isProtectedBlock(WorldGenSafety.safeGetBlockState(level, top))) {
                    continue;
                }
                if (d <= radius) {
                    int depth = d <= radius * 0.45 ? 2 : 1;
                    for (int k = 0; k < depth; k++) {
                        WorldGenSafety.safeSetBlock(level, aux.set(wx, sy - k, wz), Blocks.AIR.defaultBlockState());
                    }
                    aux.set(wx, sy - depth, wz);
                    BlockState mat = d <= radius * 0.45
                            ? (rng.nextInt(3) == 0 ? smoothBasalt : blackstone)
                            : (rng.nextBoolean() ? blackstone : basalt);
                    WorldGenSafety.safeSetBlock(level, aux, mat);
                } else if (rng.nextFloat() < 0.55f) {
                    WorldGenSafety.safeSetBlock(level, top, rng.nextBoolean() ? blackstone : basalt);
                }
            }
        }
        return true;
    }
}
