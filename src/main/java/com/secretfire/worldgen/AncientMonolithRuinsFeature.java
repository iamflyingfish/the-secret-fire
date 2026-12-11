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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Kadim Manyetik Kalıntılar (secretfire:ancient_monolith_ruins):
 * Monumental sunken obsidian & chiseled cryo-monolith colonnade built around an energized lodestone core,
 * concealing a buried basalt-alloy vault chest beneath the central keystone.
 */
public final class AncientMonolithRuinsFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<AncientMonolithRuinsFeature> CODEC =
            MapCodec.unit(AncientMonolithRuinsFeature::new);

    @Override
    public MapCodec<? extends Feature> codec() {
        return CODEC;
    }
    /*?}*/

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
        if (Math.hypot(origin.getX(), origin.getZ()) < 96.0) {
            return false;
        }
        int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, origin.getX(), origin.getZ()) - 1;
        if (groundY < 36 || groundY > 106) {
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

        RandomSource rng = RandomSource.create(random.nextLong() ^ origin.asLong() ^ 0xA4C1E7L);
        BlockState brick = SecretFireBlocks.BASALT_ALLOY_BRICKS.defaultBlockState();
        BlockState monolith = SecretFireBlocks.CHISELED_CRYO_MONOLITH.defaultBlockState();
        BlockState cryoLamp = SecretFireBlocks.CRYO_CRYSTAL_LAMP.defaultBlockState();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState lodestone = Blocks.LODESTONE.defaultBlockState();
        BlockState tuff = Blocks.TUFF.defaultBlockState();

        // 1. Sunken circular ring court (radius 6)
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                double d = Math.hypot(dx, dz);
                if (d > 6.3) {
                    continue;
                }
                BlockPos pos = center.offset(dx, 0, dz);
                WorldGenSafety.fillFoundationDown(level, pos.below(), Blocks.BLACKSTONE.defaultBlockState(), 10);
                WorldGenSafety.clearAirColumn(level, pos, 1, 9);

                BlockState floor;
                if (d <= 1.5) {
                    floor = monolith;
                } else if (Math.abs(d - 3.6) < 0.65) {
                    floor = obsidian;
                } else if (rng.nextInt(4) == 0) {
                    floor = tuff;
                } else {
                    floor = brick;
                }
                WorldGenSafety.safeSetBlock(level, pos, floor);
            }
        }

        // 2. Central magnetized keystone altar pylon + lit sunken relic vault with tinted-glass inspection skylight
        WorldGenSafety.safeSetBlock(level, center.offset(0, 1, 0), lodestone);
        WorldGenSafety.safeSetBlock(level, center.offset(0, 2, 0), monolith);
        WorldGenSafety.safeSetBlock(level, center.offset(0, 3, 0), cryoLamp);
        WorldGenSafety.safeSetBlock(level, center.offset(0, 0, 1), Blocks.TINTED_GLASS.defaultBlockState());

        // 3x3x2 sub-vault directly south of central pylon (dz: 0..2, dy: -2..-1) so chest opens freely under clear air
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = 0; dz <= 2; dz++) {
                boolean interior = (dx == 0 && dz == 1) || (dx == 0 && dz == 2);
                WorldGenSafety.safeSetBlock(level, center.offset(dx, -1, dz),
                        interior ? Blocks.AIR.defaultBlockState() : brick);
                WorldGenSafety.safeSetBlock(level, center.offset(dx, -2, dz),
                        interior ? Blocks.AIR.defaultBlockState() : brick);
                WorldGenSafety.safeSetBlock(level, center.offset(dx, -3, dz), obsidian);
            }
        }
        WorldGenSafety.safeSetBlock(level, center.offset(0, -2, 2), cryoLamp);
        WorldGenSafety.placeCustomLootChest(
                level,
                center.offset(0, -2, 1),
                Direction.SOUTH,
                rng,
                new ItemStack(SecretFireItems.IRIDIUM_FRAGMENT, 2 + rng.nextInt(2)),
                new ItemStack(SecretFireItems.STAR_IRON_INGOT, 1 + rng.nextInt(2)),
                new ItemStack(SecretFireItems.COSMIC_ICE_SHARD, 3 + rng.nextInt(3)),
                new ItemStack(SecretFireItems.ACOUSTIC_CHITIN, 2 + rng.nextInt(3)),
                new ItemStack(SecretFireItems.THERMONITE_CRYSTAL, 2 + rng.nextInt(2)),
                new ItemStack(Items.DIAMOND, 1 + rng.nextInt(2)),
                new ItemStack(Items.LODESTONE, 1)
        );

        // 3. Six fractured perimeter magnetic monolith pillars spiraling around ring + weathered fallen fragments
        BlockState blackstoneWall = Blocks.POLISHED_BLACKSTONE_WALL.defaultBlockState();
        int[][] pillarOffsets = {
                {5, 0}, {-5, 0}, {3, 4}, {-3, 4}, {3, -4}, {-3, -4}
        };
        for (int i = 0; i < pillarOffsets.length; i++) {
            int px = pillarOffsets[i][0];
            int pz = pillarOffsets[i][1];
            int h = 3 + rng.nextInt(4);
            for (int dy = 1; dy <= h; dy++) {
                BlockState colMat = dy == h && rng.nextBoolean()
                        ? monolith
                        : (dy == 2 ? obsidian : brick);
                WorldGenSafety.safeSetBlock(level, center.offset(px, dy, pz), colMat);
            }
            if (rng.nextBoolean()) {
                WorldGenSafety.safeSetBlock(level, center.offset(px, h + 1, pz),
                        i % 2 == 0 ? cryoLamp : tuff);
            }
            if (h <= 4) {
                BlockPos rubblePos = center.offset(px - Integer.signum(px), 1, pz);
                if (WorldGenSafety.safeGetBlockState(level, rubblePos).isAir()) {
                    WorldGenSafety.safeSetBlock(level, rubblePos, i % 2 == 0 ? blackstoneWall : monolith);
                }
            }
        }
        return true;
    }
}
