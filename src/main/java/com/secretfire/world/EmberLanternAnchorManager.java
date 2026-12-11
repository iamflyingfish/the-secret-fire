package com.secretfire.world;

import com.secretfire.block.SecretFireBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks placed Seyyar Fener sanctuary anchors per dimension so hostile mob spawning
 * within 6 blocks is prevented cheaply without scanning chunk blocks on every spawn attempt.
 */
public final class EmberLanternAnchorManager {
    private static final double SANCTUARY_SPAWN_RADIUS_SQ = 6.0 * 6.0;
    private static final Map<ResourceKey<Level>, Set<BlockPos>> ANCHORS = new ConcurrentHashMap<>();

    private EmberLanternAnchorManager() {
    }

    public static void clearAll() {
        ANCHORS.clear();
    }

    public static void register(ServerLevel level, BlockPos pos) {
        ANCHORS.computeIfAbsent(level.dimension(), k -> ConcurrentHashMap.newKeySet()).add(pos.immutable());
    }

    public static void unregister(ServerLevel level, BlockPos pos) {
        Set<BlockPos> set = ANCHORS.get(level.dimension());
        if (set != null) {
            set.remove(pos);
        }
    }

    public static boolean isWithinSanctuary(ServerLevel level, BlockPos spawnPos) {
        Set<BlockPos> set = ANCHORS.get(level.dimension());
        if (set == null || set.isEmpty()) {
            return false;
        }
        Iterator<BlockPos> it = set.iterator();
        while (it.hasNext()) {
            BlockPos anchor = it.next();
            if (level.isLoaded(anchor) && !level.getBlockState(anchor).is(SecretFireBlocks.EMBER_LANTERN_BLOCK)) {
                it.remove();
                continue;
            }
            if (anchor.distSqr(spawnPos) <= SANCTUARY_SPAWN_RADIUS_SQ) {
                return true;
            }
        }
        return false;
    }
}
