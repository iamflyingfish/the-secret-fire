package com.secretfire.client;

import com.secretfire.block.AncientAltarBlock;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight client-side set of loaded Ancient Altar blocks so AltarTraceRenderer locates
 * nearby extinguished hearths in O(N_loaded_altars) instead of scanning surrounding chunks each frame.
 */
public final class ClientAltarTracker {
    private static final Set<BlockPos> LOADED_ALTARS = ConcurrentHashMap.newKeySet();

    private ClientAltarTracker() {
    }

    public static void register(BlockPos pos) {
        if (pos != null) {
            LOADED_ALTARS.add(pos.immutable());
        }
    }

    public static void unregister(BlockPos pos) {
        if (pos != null) {
            LOADED_ALTARS.remove(pos);
        }
    }

    public static void clearAll() {
        LOADED_ALTARS.clear();
    }

    public static boolean isUnlitAltar(ClientLevel level, BlockPos pos) {
        if (level == null || pos == null || !level.isLoaded(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        return state.hasProperty(AncientAltarBlock.LIT) && !state.getValue(AncientAltarBlock.LIT);
    }

    public static Set<BlockPos> getLoadedAltars() {
        return LOADED_ALTARS;
    }
}
