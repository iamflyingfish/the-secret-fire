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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightningRodBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Yörünge Sondası Enkazı (secretfire:orbital_probe_wreck):
 * Crashed reconnaissance satellite leaving a scorched impact trench, tilted iridium hull plates,
 * fractured solar collector fins, cryo-crystal telemetry beacon core, snapped antenna mast, and cargo locker.
 */
public final class OrbitalProbeWreckFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<OrbitalProbeWreckFeature> CODEC =
            MapCodec.unit(OrbitalProbeWreckFeature::new);

    @Override
    public MapCodec<? extends Feature> codec() {
        return CODEC;
    }
    /*?}*/

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (Math.hypot(origin.getX(), origin.getZ()) < 72.0) {
            return false;
        }
        int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ()) - 1;
        if (groundY < 48 || groundY > 118) {
            return false;
        }
        BlockPos center = new BlockPos(origin.getX(), groundY, origin.getZ());
        if (!WorldGenSafety.isWritable(level, center)) {
            return false;
        }
        BlockState ground = WorldGenSafety.safeGetBlockState(level, center);
        if (ground.isAir() || ground.is(Blocks.BEDROCK) || ground.is(SecretFireBlocks.ANCIENT_ALTAR)) {
            return false;
        }

        RandomSource rng = RandomSource.create(random.nextLong() ^ origin.asLong() ^ 0x90B347L);

        // 1. Scorched skid trench trailing behind crash axis (-Z)
        for (int s = 1; s <= 6; s++) {
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX(), center.getZ() - s) - 1;
            if (Math.abs(sy - groundY) > 4) {
                continue;
            }
            for (int w = -1; w <= 1; w++) {
                BlockPos tp = new BlockPos(center.getX() + w, sy, center.getZ() - s);
                if (w == 0) {
                    WorldGenSafety.fillFoundationDown(level, tp.below(2), Blocks.BLACKSTONE.defaultBlockState(), 3);
                    WorldGenSafety.safeSetBlock(level, tp, Blocks.AIR.defaultBlockState());
                    WorldGenSafety.safeSetBlock(level, tp.below(),
                            rng.nextInt(5) == 0 ? Blocks.OBSIDIAN.defaultBlockState()
                                    : (rng.nextInt(4) == 0 ? Blocks.SMOOTH_BASALT.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState()));
                } else if (rng.nextBoolean()) {
                    WorldGenSafety.safeSetBlock(level, tp, Blocks.BLACKSTONE.defaultBlockState());
                }
            }
        }

        // 2. Impact basin bed beneath main probe capsule
        BlockState panel = SecretFireBlocks.PLATED_IRIDIUM_PANEL.defaultBlockState();
        BlockState alloyBrick = SecretFireBlocks.BASALT_ALLOY_BRICKS.defaultBlockState();
        BlockState glass = Blocks.TINTED_GLASS.defaultBlockState();
        BlockState grate = /*? if >= 26.2 {*/ Blocks.COPPER_GRATE.weathering().exposed() /*?} else {*/ /*Blocks.EXPOSED_COPPER_GRATE*/ /*?}*/.defaultBlockState();
        BlockState coreLamp = SecretFireBlocks.CRYO_CRYSTAL_LAMP.defaultBlockState();

        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -1; dz <= 2; dz++) {
                BlockPos bed = center.offset(dx, -1, dz);
                WorldGenSafety.fillFoundationDown(level, bed.below(), Blocks.BLACKSTONE.defaultBlockState(), 8);
                WorldGenSafety.clearAirColumn(level, bed, 1, 6);
                WorldGenSafety.safeSetBlock(level, bed,
                        Math.abs(dx) <= 1 && dz >= 0 ? alloyBrick : Blocks.SMOOTH_BASALT.defaultBlockState());
            }
        }

        // 3. Tilted crashed octagonal alloy fuselage with torn south access breach
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = 0; dz <= 2; dz++) {
                if (dx == 0 && dz == 2) {
                    WorldGenSafety.safeSetBlock(level, center.offset(dx, 0, dz), Blocks.AIR.defaultBlockState());
                    WorldGenSafety.safeSetBlock(level, center.offset(dx, 1, dz), glass);
                    continue;
                }
                WorldGenSafety.safeSetBlock(level, center.offset(dx, 0, dz), panel);
                WorldGenSafety.safeSetBlock(level, center.offset(dx, 1, dz),
                        (dx == 0 && dz == 0) ? coreLamp : ((dx == 0 && dz == 1) ? glass : panel));
            }
        }
        WorldGenSafety.safeSetBlock(level, center.offset(0, 2, 0), panel);
        WorldGenSafety.safeSetBlock(level, center.offset(0, 2, 1),
                Blocks.POLISHED_DEEPSLATE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));

        // 4. Bent port/starboard solar collector wing fins + telemetry antenna mast
        WorldGenSafety.safeSetBlock(level, center.offset(-2, 1, 1), grate);
        WorldGenSafety.safeSetBlock(level, center.offset(-3, 2, 1), grate);
        WorldGenSafety.safeSetBlock(level, center.offset(2, 0, 1), grate);
        WorldGenSafety.safeSetBlock(level, center.offset(3, 1, 1), grate);
        WorldGenSafety.safeSetBlock(level, center.offset(0, 3, 0),
                /*? if >= 26.2 {*/ Blocks.LIGHTNING_ROD.weathering().exposed() /*?} else {*/ /*Blocks.EXPOSED_LIGHTNING_ROD*/ /*?}*/.defaultBlockState().setValue(LightningRodBlock.FACING, Direction.UP));
        WorldGenSafety.safeSetBlock(level, center.offset(0, 4, 0),
                /*? if >= 26.2 {*/ Blocks.LIGHTNING_ROD.weathering().exposed() /*?} else {*/ /*Blocks.EXPOSED_LIGHTNING_ROD*/ /*?}*/.defaultBlockState().setValue(LightningRodBlock.FACING, Direction.UP));

        // 5. Internal telemetry supply locker directly reachable through torn south breach & non-occluding glass roof
        WorldGenSafety.safeSetBlock(level, center.offset(0, 0, 1), Blocks.AIR.defaultBlockState());
        boolean includeJournal = rng.nextInt(4) < 3; // 75% chance in probe wreck locker
        WorldGenSafety.placeCustomLootChest(
                level,
                center.offset(0, 0, 1),
                Direction.SOUTH,
                rng,
                new ItemStack(SecretFireItems.IRIDIUM_FRAGMENT, 1 + rng.nextInt(2)),
                new ItemStack(SecretFireItems.METHANE_SHARD, 2 + rng.nextInt(4)),
                new ItemStack(SecretFireItems.COSMIC_ICE_SHARD, 2 + rng.nextInt(3)),
                new ItemStack(SecretFireItems.PYRITE_INGOT, 1 + rng.nextInt(3)),
                new ItemStack(SecretFireItems.METEORIC_CARBON, 2 + rng.nextInt(3)),
                new ItemStack(Items.IRON_INGOT, 2 + rng.nextInt(4)),
                new ItemStack(Items.REDSTONE, 3 + rng.nextInt(5)),
                new ItemStack(rng.nextBoolean() ? Items.COMPASS : Items.MAP, 1),
                includeJournal ? new ItemStack(SecretFireItems.ENGINEER_JOURNAL) : ItemStack.EMPTY
        );
        return true;
    }
}
