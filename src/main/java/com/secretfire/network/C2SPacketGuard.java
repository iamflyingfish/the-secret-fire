package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central guard for client-to-server packets.
 *
 * <p>Servers must never trust a client payload: a modified client can send non-finite movement
 * vectors, far-away block positions (forcing chunk loads), impossible slot indices, or flood a
 * channel with packets. Every custom C2S receiver in {@code SecretFireMod} runs through here first.</p>
 */
public final class C2SPacketGuard {
    /** Query strings from clients are capped well below the 32k protocol limit. */
    public static final int MAX_C2S_QUERY_LENGTH = 256;
    /** Vanilla main inventory size: 9 hotbar + 27 bag slots (armor and offhand are never accepted). */
    public static final int MAX_INVENTORY_SLOT = 36;

    private static final Map<String, Long> LAST_ACTION_TICK = new ConcurrentHashMap<>();
    private static final int MAX_TRACKED_KEYS = 2048;

    private C2SPacketGuard() {
    }

    /** Rejects NaN and Infinity so a spoofed thrust can never corrupt server physics. */
    public static boolean isFiniteVector(float x, float z) {
        return Float.isFinite(x) && Float.isFinite(z);
    }

    /** Only selectable bag and hotbar slots are valid; armor and offhand stay untouched. */
    public static boolean isValidSlotIndex(int slot) {
        return slot >= 0 && slot < MAX_INVENTORY_SLOT;
    }

    /**
     * Per-player, per-channel rate limit. Returns true when the action may run.
     * A clock that moved backwards (world switch, reload) resets the window instead of locking the player out.
     */
    public static boolean allowAction(UUID playerId, String channel, long nowTick, long minIntervalTicks) {
        if (playerId == null || channel == null) {
            return false;
        }
        String key = playerId + ":" + channel;
        if (LAST_ACTION_TICK.size() > MAX_TRACKED_KEYS) {
            LAST_ACTION_TICK.clear();
        }
        Long previous = LAST_ACTION_TICK.put(key, nowTick);
        if (previous == null) {
            return true;
        }
        if (nowTick < previous) {
            return true;
        }
        return (nowTick - previous) >= Math.max(0L, minIntervalTicks);
    }

    /** Blocks unloaded chunks and far-away targets, closing the chunk-loading DoS path. */
    public static boolean isPosLoadedAndInRange(ServerLevel level, ServerPlayer player, BlockPos pos, double maxDist) {
        if (level == null || player == null || pos == null) {
            return false;
        }
        if (!level.isLoaded(pos)) {
            return false;
        }
        double dist = Math.sqrt(player.blockPosition().distSqr(pos));
        return dist <= maxDist;
    }

    public static void clearPlayer(UUID playerId) {
        if (playerId == null) {
            return;
        }
        String prefix = playerId + ":";
        LAST_ACTION_TICK.keySet().removeIf(key -> key.startsWith(prefix));
    }

    public static void clearAll() {
        LAST_ACTION_TICK.clear();
    }

    /** Test hook: current number of tracked channel entries. */
    public static int trackedEntryCount() {
        return LAST_ACTION_TICK.size();
    }
}
