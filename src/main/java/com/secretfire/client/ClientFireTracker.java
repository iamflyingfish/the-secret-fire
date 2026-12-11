package com.secretfire.client;

import com.secretfire.block.SecretFireBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side tracker of active awakened Secret Fire blocks so the layered translucent flame
 * stays synchronized and vanilla Soul Fire block faces remain hidden at active coordinates
 * from ignition until the block truly transitions to AIR.
 */
public final class ClientFireTracker {
    public record ActiveFire(BlockPos pos, long anchorGameTime, long lastSyncMillis) {}

    private static final Map<BlockPos, ActiveFire> ACTIVE_FIRES = new ConcurrentHashMap<>();
    private static final Set<BlockPos> HIDDEN_UNTIL_AIR = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<BlockPos.MutableBlockPos> TL_BELOW_POS =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
    private static final long STALE_TIMEOUT_MS = 5000L;

    private ClientFireTracker() {
    }

    public static void update(ClientLevel level, BlockPos pos, boolean active, long serverElapsedTicks) {
        BlockPos immutable = pos.immutable();
        if (!active) {
            boolean removedActive = ACTIVE_FIRES.remove(immutable) != null;
            boolean alreadyAir = level != null && level.isLoaded(immutable) && level.getBlockState(immutable).isAir();
            if (!alreadyAir) {
                HIDDEN_UNTIL_AIR.add(immutable);
            } else {
                HIDDEN_UNTIL_AIR.remove(immutable);
            }
            if (removedActive) {
                markSectionDirty(immutable);
            }
            return;
        }
        HIDDEN_UNTIL_AIR.remove(immutable);
        long nowMs = System.currentTimeMillis();
        long candidateAnchor = level.getGameTime() - Math.max(0L, serverElapsedTicks);
        boolean wasTracked = ACTIVE_FIRES.containsKey(immutable);
        ACTIVE_FIRES.compute(immutable, (key, existing) -> {
            if (existing == null || Math.abs(existing.anchorGameTime() - candidateAnchor) > 3L) {
                return new ActiveFire(immutable, candidateAnchor, nowMs);
            }
            return new ActiveFire(immutable, existing.anchorGameTime(), nowMs);
        });
        if (!wasTracked) {
            markSectionDirty(immutable);
        }
    }

    public static boolean isActiveFire(BlockPos pos) {
        if (pos == null || ACTIVE_FIRES.isEmpty()) {
            return false;
        }
        ActiveFire fire = ACTIVE_FIRES.get(pos);
        if (fire == null) {
            return false;
        }
        return System.currentTimeMillis() - fire.lastSyncMillis() <= STALE_TIMEOUT_MS;
    }

    public static boolean shouldHideVanillaSoulFire(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        if (pos == null || state == null || !state.is(Blocks.SOUL_FIRE)) {
            return false;
        }
        if ((!ACTIVE_FIRES.isEmpty() && ACTIVE_FIRES.containsKey(pos))
                || (!HIDDEN_UNTIL_AIR.isEmpty() && HIDDEN_UNTIL_AIR.contains(pos))) {
            return true;
        }
        if (level != null) {
            BlockPos.MutableBlockPos belowPos = TL_BELOW_POS.get().set(pos.getX(), pos.getY() - 1, pos.getZ());
            BlockState below = level.getBlockState(belowPos);
            return below.is(Blocks.SOUL_SOIL)
                    || below.is(Blocks.SOUL_SAND)
                    || below.is(SecretFireBlocks.ANCIENT_ALTAR);
        }
        return false;
    }

    public static void tickPendingAir(ClientLevel level) {
        if (level == null || HIDDEN_UNTIL_AIR.isEmpty()) {
            return;
        }
        Iterator<BlockPos> it = HIDDEN_UNTIL_AIR.iterator();
        while (it.hasNext()) {
            BlockPos pos = it.next();
            if (level.isLoaded(pos) && level.getBlockState(pos).isAir()) {
                it.remove();
                markSectionDirty(pos);
            }
        }
    }

    public static void clearAll() {
        ACTIVE_FIRES.clear();
        HIDDEN_UNTIL_AIR.clear();
    }

    public static List<ActiveFire> snapshotActiveFires(ClientLevel level) {
        if (level == null || ACTIVE_FIRES.isEmpty()) {
            return List.of();
        }
        List<ActiveFire> result = new ArrayList<>(ACTIVE_FIRES.size());
        fillActiveFires(level, result);
        return result;
    }

    public static void fillActiveFires(ClientLevel level, List<ActiveFire> out) {
        out.clear();
        if (level == null || ACTIVE_FIRES.isEmpty()) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        Iterator<Map.Entry<BlockPos, ActiveFire>> it = ACTIVE_FIRES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, ActiveFire> entry = it.next();
            BlockPos pos = entry.getKey();
            ActiveFire fire = entry.getValue();
            if (nowMs - fire.lastSyncMillis() > STALE_TIMEOUT_MS) {
                it.remove();
                if (!level.isLoaded(pos) || !level.getBlockState(pos).isAir()) {
                    HIDDEN_UNTIL_AIR.add(pos);
                } else {
                    markSectionDirty(pos);
                }
                continue;
            }
            if (level.isLoaded(pos) && !level.getBlockState(pos).is(Blocks.SOUL_FIRE)) {
                it.remove();
                if (level.getBlockState(pos).isAir()) {
                    HIDDEN_UNTIL_AIR.remove(pos);
                }
                markSectionDirty(pos);
                continue;
            }
            out.add(fire);
        }
    }

    private static void markSectionDirty(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.level != null) {
            mc.level.setSectionDirtyWithNeighbors(
                    pos.getX() >> 4,
                    pos.getY() >> 4,
                    pos.getZ() >> 4
            );
        }
    }
}
