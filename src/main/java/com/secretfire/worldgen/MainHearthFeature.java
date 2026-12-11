package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.InscribedTabletBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.block.entity.AncientAltarBlockEntity;
import com.secretfire.entity.FirstWatchmanEntity;
import com.secretfire.entity.SecretFireEntities;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.world.DeadEarthSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * Ana Ocak (secretfire:main_hearth):
 * Builds the ~32-block diameter sunken open-air basalt amphitheater at (0, 0) in Ölü Toprak,
 * placing the extinguished Ana Ocak altar at its center and spawning Eski Nöbetçi kneeling in front of it.
 *
 * Executed deterministically on the ServerLevel main thread via {@link #ensureBuiltOnServerThread}
 * so multithreaded chunk generators (including C2ME's strict LegacyRandomSource guard) never encounter
 * off-thread Entity construction or cross-chunk write hazards.
 */
public final class MainHearthFeature extends SecretFireFeatureBase {
    /*? if >= 26.3 {*/
    public static final MapCodec<MainHearthFeature> CODEC = MapCodec.unit(MainHearthFeature::new);
    /*?}*/
    public static final int ARENA_RADIUS = 16; // 32-block diameter sunken basalt circle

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
        // Handled safely on the main ServerLevel thread via ensureBuiltOnServerThread.
        return false;
    }

    public static BlockPos ensureBuiltOnServerThread(ServerLevel level, boolean alreadyRekindled) {
        // Ensure the 3x3 chunk neighborhood around (0, 0) is loaded on the server thread
        for (int cx = -1; cx <= 1; cx++) {
            for (int cz = -1; cz <= 1; cz++) {
                level.getChunk(cx, cz);
            }
        }

        DeadEarthSavedData saved = DeadEarthSavedData.get(level);
        if (saved.isMainHearthBuilt()) {
            BlockPos savedPos = saved.getMainHearthPos();
            if (!level.getBlockState(savedPos).is(SecretFireBlocks.ANCIENT_ALTAR)) {
                level.setBlock(savedPos, SecretFireBlocks.ANCIENT_ALTAR.defaultBlockState().setValue(AncientAltarBlock.LIT, alreadyRekindled), 2);
            }
            if (level.getBlockEntity(savedPos) instanceof AncientAltarBlockEntity hearthBe) {
                hearthBe.setMainHearth(true, alreadyRekindled);
            }
            ensureSouthEntranceAndWarningTablet(level, savedPos.getY() - 2);
            reconcileSingletonWatchman(level, saved, savedPos.getY() - 2, alreadyRekindled);
            return savedPos;
        }

        // Adopt pre-existing Ana Ocak from legacy saves before DeadEarthSavedData existed
        for (int y = 32; y <= 116; y++) {
            BlockPos check = new BlockPos(0, y, 0);
            BlockState bs = level.getBlockState(check);
            if (bs.is(SecretFireBlocks.ANCIENT_ALTAR)) {
                saved.markMainHearthBuilt(check);
                if (level.getBlockEntity(check) instanceof AncientAltarBlockEntity hearthBe) {
                    hearthBe.setMainHearth(true, alreadyRekindled);
                }
                ensureSouthEntranceAndWarningTablet(level, y - 2);
                reconcileSingletonWatchman(level, saved, y - 2, alreadyRekindled);
                return check;
            }
        }

        int rawSurfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 0, 0);
        int rimY = Mth.clamp(rawSurfaceY, 48, 92);
        int floorY = rimY - 3;

        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState smoothBasalt = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState tuff = Blocks.TUFF.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        for (int dx = -ARENA_RADIUS; dx <= ARENA_RADIUS; dx++) {
            for (int dz = -ARENA_RADIUS; dz <= ARENA_RADIUS; dz++) {
                double dist = Math.hypot(dx, dz);
                if (dist > ARENA_RADIUS + 0.5) {
                    continue;
                }

                int targetY;
                if (dist <= 11.5) {
                    targetY = floorY;
                } else if (dist <= 13.5) {
                    targetY = floorY + 1;
                } else if (dist <= 15.0) {
                    targetY = floorY + 2;
                } else {
                    targetY = rimY;
                }

                for (int y = targetY - 5; y < targetY; y++) {
                    level.setBlock(new BlockPos(dx, y, dz), y == targetY - 1 ? blackstone : basalt, 2);
                }

                BlockState surfaceBlock;
                if (dist <= 2.4) {
                    surfaceBlock = obsidian;
                } else if (Math.abs(dist - 7.5) < 0.65) {
                    surfaceBlock = obsidian;
                } else if (((dx * 31 + dz * 17) & 3) == 0) {
                    surfaceBlock = blackstone;
                } else if (((dx + dz) & 1) == 0) {
                    surfaceBlock = smoothBasalt;
                } else {
                    surfaceBlock = dist > 13.0 ? tuff : basalt;
                }
                level.setBlock(new BlockPos(dx, targetY, dz), surfaceBlock, 2);

                for (int y = targetY + 1; y <= rimY + 16; y++) {
                    BlockPos airPos = new BlockPos(dx, y, dz);
                    if (!level.getBlockState(airPos).isAir()) {
                        level.setBlock(airPos, air, 2);
                    }
                }
            }
        }

        int[][] pillarDirs = {
                {14, 0}, {-14, 0}, {0, 14}, {0, -14},
                {10, 10}, {-10, 10}, {10, -10}, {-10, -10}
        };
        for (int i = 0; i < pillarDirs.length; i++) {
            int px = pillarDirs[i][0];
            int pz = pillarDirs[i][1];
            int pillarH = 3 + (i % 2);
            int baseY = floorY + 2;
            for (int h = 0; h < pillarH; h++) {
                level.setBlock(new BlockPos(px, baseY + h, pz), h == pillarH - 1 ? smoothBasalt : basalt, 2);
            }
        }

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlock(new BlockPos(dx, floorY + 1, dz), (dx == 0 && dz == 0) ? obsidian : blackstone, 2);
            }
        }
        BlockPos hearthPos = new BlockPos(0, floorY + 2, 0);
        level.setBlock(hearthPos, SecretFireBlocks.ANCIENT_ALTAR.defaultBlockState().setValue(AncientAltarBlock.LIT, alreadyRekindled), 2);
        if (level.getBlockEntity(hearthPos) instanceof AncientAltarBlockEntity hearthBe) {
            hearthBe.setMainHearth(true, alreadyRekindled);
        }
        saved.markMainHearthBuilt(hearthPos);

        ensureSouthEntranceAndWarningTablet(level, floorY);
        reconcileSingletonWatchman(level, saved, floorY, alreadyRekindled);
        return hearthPos;
    }

    private static void ensureSouthEntranceAndWarningTablet(ServerLevel level, int floorY) {
        int rimY = floorY + 3;
        BlockPos tabletPos = new BlockPos(2, rimY + 1, 15);
        if (level.getBlockState(tabletPos).is(SecretFireBlocks.INSCRIBED_TABLET)) {
            return;
        }

        BlockState stairNorth = Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.NORTH);
        BlockState brick = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
        BlockState chiseled = Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState();
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = 12; dz <= 16; dz++) {
                int stepY = switch (dz) {
                    case 16, 15 -> rimY;
                    case 14 -> floorY + 2;
                    case 13 -> floorY + 1;
                    default -> floorY;
                };
                for (int y = floorY - 3; y < stepY; y++) {
                    level.setBlock(new BlockPos(dx, y, dz), basalt, 2);
                }
                BlockState stepState = (dz == 15 || dz == 14 || dz == 13) ? stairNorth : brick;
                level.setBlock(new BlockPos(dx, stepY, dz), stepState, 2);
                for (int y = stepY + 1; y <= rimY + 5; y++) {
                    BlockPos clearPos = new BlockPos(dx, y, dz);
                    if (!level.getBlockState(clearPos).isAir()) {
                        level.setBlock(clearPos, air, 2);
                    }
                }
            }
        }

        // Flanking basalt plinths + Tablet 6 (Son Uyarı) at the south stair threshold
        level.setBlock(new BlockPos(-2, rimY, 15), chiseled, 2);
        level.setBlock(new BlockPos(-2, rimY + 1, 15), Blocks.POLISHED_BLACKSTONE_WALL.defaultBlockState(), 2);
        level.setBlock(new BlockPos(2, rimY - 1, 15), basalt, 2);
        level.setBlock(new BlockPos(2, rimY, 15), chiseled, 2);
        level.setBlock(
                tabletPos,
                SecretFireBlocks.INSCRIBED_TABLET.defaultBlockState()
                        .setValue(InscribedTabletBlock.TABLET_ID, 6)
                        .setValue(InscribedTabletBlock.FACING, Direction.SOUTH),
                2
        );
    }

    public static void onWatchmanEntityLoaded(ServerLevel level, FirstWatchmanEntity watchman) {
        if (level == null || watchman == null || watchman.isRemoved()) {
            return;
        }
        DeadEarthSavedData saved = DeadEarthSavedData.get(level);
        var savedUuid = saved.getWatchmanUuid();
        if (savedUuid.isEmpty()) {
            if (!saved.isWatchmanSpawned()) {
                saved.markWatchmanSpawned(watchman.getUUID());
            } else {
                watchman.discard();
            }
        } else if (!savedUuid.get().equals(watchman.getUUID())) {
            watchman.remove(net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
        }
    }

    public static void deduplicateWatchmen(ServerLevel level) {
        if (level == null) {
            return;
        }
        DeadEarthSavedData saved = DeadEarthSavedData.get(level);
        if (!saved.isMainHearthBuilt()) {
            ensureBuiltOnServerThread(level, safeIsRekindled());
            return;
        }
        reconcileSingletonWatchman(level, saved, saved.getMainHearthPos().getY() - 2, safeIsRekindled());
    }

    private static void reconcileSingletonWatchman(
            ServerLevel level,
            DeadEarthSavedData saved,
            int floorY,
            boolean alreadyRekindled
    ) {
        List<FirstWatchmanEntity> existing = level.getEntitiesOfClass(
                FirstWatchmanEntity.class,
                new AABB(-64.0, 0.0, -64.0, 64.0, 192.0, 64.0)
        );
        FirstWatchmanEntity keeper = null;
        var canonicalUuid = saved.getWatchmanUuid();
        if (canonicalUuid.isPresent()) {
            for (FirstWatchmanEntity w : existing) {
                if (canonicalUuid.get().equals(w.getUUID())) {
                    keeper = w;
                    break;
                }
            }
            for (FirstWatchmanEntity w : existing) {
                if (w != keeper) {
                    w.discard();
                }
            }
        } else if (!existing.isEmpty()) {
            keeper = existing.get(0);
            saved.markWatchmanSpawned(keeper.getUUID());
            for (int i = 1; i < existing.size(); i++) {
                existing.get(i).discard();
            }
        }

        if (keeper != null || saved.isWatchmanSpawned() || alreadyRekindled || safeIsWatchmanDefeated()) {
            return;
        }
        FirstWatchmanEntity watchman = SecretFireEntities.FIRST_WATCHMAN.create(
                level,
                EntitySpawnReason.STRUCTURE
        );
        if (watchman != null) {
            watchman.setPos(0.5, floorY + 1.0, 5.5);
            watchman.setYRot(0.0f);
            watchman.setYHeadRot(0.0f);
            watchman.yBodyRot = 0.0f;
            watchman.setPersistenceRequired();
            watchman.initializeArenaVigil();
            level.addFreshEntity(watchman);
            saved.markWatchmanSpawned(watchman.getUUID());
        }
    }

    private static boolean safeIsRekindled() {
        try {
            return SecretFireBridge.isMainHearthRekindled();
        } catch (UnsatisfiedLinkError ignored) {
            return false;
        }
    }

    private static boolean safeIsWatchmanDefeated() {
        try {
            return SecretFireBridge.isWatchmanDefeated();
        } catch (UnsatisfiedLinkError ignored) {
            return false;
        }
    }
}
