package com.secretfire.worldgen;

import com.secretfire.block.InscribedTabletBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.item.SecretFireItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Shared chunk-safe worldgen utilities for Dead Earth structures:
 * - Guards every read/write against WorldGenRegion write-zone bounds so multithreaded generators (C2ME)
 *   never log "Detected setBlock in a far chunk".
 * - Keeps all Dead Earth ruins strictly in stone/basalt/mineral aesthetics (zero paper books or wood signs).
 */
public final class WorldGenSafety {
    private static final ThreadLocal<BlockPos.MutableBlockPos> TL_CURSOR =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

    /**
     * Saved-data registrations found while generating. Worldgen runs on worker threads, where touching
     * {@code DimensionDataStorage} is a data race, so they are queued and applied on the server thread.
     */
    private record PendingRegistration(
            net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
            int tabletId,
            BlockPos pos
    ) {}

    /** tabletId value used for a magnetic launch shelter altar instead of a tablet. */
    private static final int LAUNCH_SHELTER_ENTRY = -1;
    private static final java.util.concurrent.ConcurrentLinkedQueue<PendingRegistration> PENDING =
            new java.util.concurrent.ConcurrentLinkedQueue<>();

    private WorldGenSafety() {
    }

    static void queueLaunchShelter(WorldGenLevel level, BlockPos altarPos) {
        if (level != null && altarPos != null && level.getLevel() != null) {
            PENDING.add(new PendingRegistration(level.getLevel().dimension(), LAUNCH_SHELTER_ENTRY, altarPos.immutable()));
        }
    }

    /** Server thread only: applies every registration queued by worldgen workers. */
    public static void drainPendingRegistrations(net.minecraft.server.MinecraftServer server) {
        PendingRegistration entry;
        while ((entry = PENDING.poll()) != null) {
            net.minecraft.server.level.ServerLevel sl = server.getLevel(entry.dimension());
            if (sl == null || !com.secretfire.world.DeadEarthEnvironmentManager.isDeadEarth(sl)) {
                continue;
            }
            com.secretfire.world.DeadEarthSavedData data = com.secretfire.world.DeadEarthSavedData.get(sl);
            if (entry.tabletId() == LAUNCH_SHELTER_ENTRY) {
                data.registerLaunchShelter(entry.pos());
            } else {
                data.registerTabletPosition(entry.tabletId(), entry.pos());
            }
        }
    }

    public static void clearPendingRegistrations() {
        PENDING.clear();
    }

    public static BlockPos.MutableBlockPos scratchCursor() {
        return TL_CURSOR.get();
    }

    public static boolean isWritable(WorldGenLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        int minY = level.getMinY();
        int maxY = minY + level.getHeight();
        if (pos.getY() < minY || pos.getY() >= maxY) {
            return false;
        }
        /*? if >= 26.2 {*/
        return !(level instanceof WorldGenRegion region) || region.isWithinWriteZone(pos);
        /*?} else {*/
        /*return !(level instanceof WorldGenRegion region)
                || (Math.abs((pos.getX() >> 4) - region.getCenter().x()) <= 1
                && Math.abs((pos.getZ() >> 4) - region.getCenter().z()) <= 1);*/
        /*?}*/
    }

    public static BlockState safeGetBlockState(WorldGenLevel level, BlockPos pos) {
        if (!isWritable(level, pos)) {
            return Blocks.AIR.defaultBlockState();
        }
        return level.getBlockState(pos);
    }

    public static boolean safeSetBlock(WorldGenLevel level, BlockPos pos, BlockState state) {
        if (!isWritable(level, pos) || state == null) {
            return false;
        }
        return level.setBlock(pos, state, 2);
    }

    public static void fillFoundationDown(
            WorldGenLevel level,
            BlockPos startBelow,
            BlockState filler,
            int maxDepth
    ) {
        BlockPos.MutableBlockPos pos = TL_CURSOR.get();
        int x = startBelow.getX();
        int startY = startBelow.getY();
        int z = startBelow.getZ();
        for (int d = 0; d < maxDepth; d++) {
            pos.set(x, startY - d, z);
            if (!isWritable(level, pos)) {
                break;
            }
            BlockState existing = level.getBlockState(pos);
            if (existing.isAir() || existing.canBeReplaced() || !level.getFluidState(pos).isEmpty()) {
                level.setBlock(pos, filler, 2);
            } else {
                break;
            }
        }
    }

    public static void clearAirColumn(WorldGenLevel level, BlockPos base, int fromDy, int toDy) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = TL_CURSOR.get();
        int x = base.getX();
        int baseY = base.getY();
        int z = base.getZ();
        for (int dy = fromDy; dy <= toDy; dy++) {
            pos.set(x, baseY + dy, z);
            if (isWritable(level, pos) && !level.getBlockState(pos).isAir()) {
                level.setBlock(pos, air, 2);
            }
        }
    }

    public static void placeTabletStele(
            WorldGenLevel level,
            BlockPos pos,
            int tabletId,
            Direction facing
    ) {
        int clampedId = Math.max(1, Math.min(6, tabletId));
        Direction safeFacing = facing.getAxis().isHorizontal() ? facing : Direction.SOUTH;
        BlockState tabletState = SecretFireBlocks.INSCRIBED_TABLET.defaultBlockState()
                .setValue(InscribedTabletBlock.TABLET_ID, clampedId)
                .setValue(InscribedTabletBlock.FACING, safeFacing);
        safeSetBlock(level, pos, tabletState);
        if (level.getLevel() != null) {
            PENDING.add(new PendingRegistration(level.getLevel().dimension(), clampedId, pos.immutable()));
        }
    }

    public static void placeMineralSupplyChest(
            WorldGenLevel level,
            BlockPos pos,
            Direction facing,
            RandomSource rng,
            boolean foundryRich
    ) {
        Direction safeFacing = facing.getAxis().isHorizontal() ? facing : Direction.SOUTH;
        BlockState chestState = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, safeFacing);
        if (!safeSetBlock(level, pos, chestState)) {
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof ChestBlockEntity chest)) {
            return;
        }
        chest.setItem(3, new ItemStack(SecretFireItems.RAW_STAR_IRON,
                foundryRich ? (3 + rng.nextInt(3)) : (1 + rng.nextInt(2))));
        chest.setItem(11, new ItemStack(Items.COAL, 4 + rng.nextInt(5)));
        chest.setItem(14, new ItemStack(Items.SOUL_TORCH, 2 + rng.nextInt(3)));
        chest.setItem(16, new ItemStack(Items.OBSIDIAN, 1 + rng.nextInt(3)));
        if (foundryRich || rng.nextInt(2) == 0) {
            chest.setItem(20, new ItemStack(SecretFireItems.STAR_IRON_INGOT, foundryRich ? (1 + rng.nextInt(2)) : 1));
        }
        if (rng.nextInt(3) == 0) {
            chest.setItem(22, new ItemStack(Items.AMETHYST_SHARD, 1 + rng.nextInt(2)));
        } else {
            chest.setItem(22, new ItemStack(Items.GOLD_INGOT, 1 + rng.nextInt(2)));
        }
        chest.setItem(24, new ItemStack(Items.IRON_INGOT, foundryRich ? (3 + rng.nextInt(3)) : (1 + rng.nextInt(3))));
        chest.setChanged();
    }

    public static void placeCustomLootChest(
            WorldGenLevel level,
            BlockPos pos,
            Direction facing,
            RandomSource rng,
            ItemStack... lootItems
    ) {
        Direction safeFacing = facing.getAxis().isHorizontal() ? facing : Direction.SOUTH;
        BlockState chestState = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, safeFacing);
        if (!safeSetBlock(level, pos, chestState)) {
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof ChestBlockEntity chest)) {
            return;
        }
        int[] slots = {2, 4, 6, 10, 12, 14, 16, 20, 22, 24};
        int idx = 0;
        for (ItemStack item : lootItems) {
            if (item == null || item.isEmpty() || idx >= slots.length) {
                continue;
            }
            int slot = slots[(idx + rng.nextInt(2)) % slots.length];
            while (!chest.getItem(slot).isEmpty()) {
                slot = (slot + 1) % 27;
            }
            chest.setItem(slot, item);
            idx++;
        }
        chest.setChanged();
    }
}
