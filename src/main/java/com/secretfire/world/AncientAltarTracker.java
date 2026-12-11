package com.secretfire.world;

import com.secretfire.block.AncientAltarBlock;
import com.secretfire.worldgen.SecretFireWorldgen;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks discovered & generated Ancient Altar coordinates per dimension and caches nearest unlit
 * hearth lookups per player so EmberCompassItem never stalls the main server thread.
 */
public final class AncientAltarTracker {
    private static final long SEARCH_CACHE_TTL_TICKS = 80L;
    private static final Map<ResourceKey<Level>, Map<BlockPos, Boolean>> ALTARS = new ConcurrentHashMap<>();
    private static final Map<UUID, CachedTarget> PLAYER_SEARCH_CACHE = new ConcurrentHashMap<>();

    private record CachedTarget(long expiresAtTick, BlockPos originChunkPos, BlockPos targetPos) {
    }

    private AncientAltarTracker() {
    }

    public static void registerAltar(ResourceKey<Level> dim, BlockPos pos, boolean lit) {
        if (dim == null || pos == null) {
            return;
        }
        ALTARS.computeIfAbsent(dim, k -> new ConcurrentHashMap<>()).put(pos.immutable(), lit);
        PLAYER_SEARCH_CACHE.clear();
    }

    public static void unregisterAltar(ResourceKey<Level> dim, BlockPos pos) {
        if (dim == null || pos == null) {
            return;
        }
        Map<BlockPos, Boolean> map = ALTARS.get(dim);
        if (map != null) {
            map.remove(pos);
        }
    }

    public static void clearAll() {
        ALTARS.clear();
        PLAYER_SEARCH_CACHE.clear();
    }

    public static void clearPlayer(UUID playerUuid) {
        if (playerUuid != null) {
            PLAYER_SEARCH_CACHE.remove(playerUuid);
        }
    }

    public static BlockPos findNearestUnlitHearth(ServerLevel level, BlockPos from, UUID playerUuid) {
        if (level == null || from == null) {
            return null;
        }

        // 1. Check loaded/known tracked altars first (O(N_known), zero chunk generation cost)
        ResourceKey<Level> dim = level.dimension();
        Map<BlockPos, Boolean> map = ALTARS.get(dim);
        BlockPos bestLoaded = null;
        double bestDistSq = Double.MAX_VALUE;
        if (map != null && !map.isEmpty()) {
            for (Map.Entry<BlockPos, Boolean> entry : map.entrySet()) {
                BlockPos pos = entry.getKey();
                boolean lit = Boolean.TRUE.equals(entry.getValue());
                if (level.isLoaded(pos)) {
                    BlockState state = level.getBlockState(pos);
                    if (!state.hasProperty(AncientAltarBlock.LIT)) {
                        map.remove(pos);
                        continue;
                    }
                    lit = state.getValue(AncientAltarBlock.LIT);
                    entry.setValue(lit);
                }
                if (lit) {
                    continue;
                }
                double dSq = pos.distSqr(from);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestLoaded = pos;
                }
            }
        }
        if (bestLoaded != null && bestDistSq <= 160.0 * 160.0) {
            return bestLoaded;
        }

        // 2. Cached native Structure search for distant unloaded desert/badlands sanctuaries
        long now = level.getGameTime();
        BlockPos chunkOrigin = new BlockPos(from.getX() >> 4, 0, from.getZ() >> 4);
        // ConcurrentHashMap rejects null keys; a null caller UUID used to throw here.
        CachedTarget cached = playerUuid != null ? PLAYER_SEARCH_CACHE.get(playerUuid) : null;
        if (cached != null && now < cached.expiresAtTick() && cached.originChunkPos().equals(chunkOrigin)) {
            if (cached.targetPos() != null && !isRecordedAsLit(dim, cached.targetPos())) {
                return cached.targetPos();
            }
        }

        BlockPos structPos = level.findNearestMapStructure(
                SecretFireWorldgen.EXTINGUISHED_HEARTHS_TAG,
                from,
                120,
                false
        );

        BlockPos resolved = bestLoaded;
        if (structPos != null) {
            if (bestLoaded == null || structPos.distSqr(from) < bestDistSq) {
                int y = level.hasChunk(structPos.getX() >> 4, structPos.getZ() >> 4)
                        ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, structPos.getX(), structPos.getZ())
                        : 72;
                BlockPos candidate = new BlockPos(structPos.getX(), y, structPos.getZ());
                if (!isRecordedAsLit(dim, candidate)) {
                    resolved = candidate;
                }
            }
        }

        if (playerUuid != null) PLAYER_SEARCH_CACHE.put(playerUuid, new CachedTarget(now + SEARCH_CACHE_TTL_TICKS, chunkOrigin, resolved));
        return resolved;
    }

    private static boolean isRecordedAsLit(ResourceKey<Level> dim, BlockPos candidate) {
        Map<BlockPos, Boolean> map = ALTARS.get(dim);
        if (map == null || map.isEmpty()) {
            return false;
        }
        for (Map.Entry<BlockPos, Boolean> entry : map.entrySet()) {
            if (Boolean.TRUE.equals(entry.getValue())) {
                BlockPos p = entry.getKey();
                if (Math.abs(p.getX() - candidate.getX()) <= 8 && Math.abs(p.getZ() - candidate.getZ()) <= 8) {
                    return true;
                }
            }
        }
        return false;
    }
}
