package com.secretfire.client;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-only "visual blocks" for settled voxel disguises. The chunk mesher draws the disguise
 * block at the player's cell with the game's own model, lighting and ambient occlusion, so it is
 * indistinguishable from a real block. Nothing changes in the world: no collision, no server state.
 *
 * Sodium replaces the vanilla chunk mesher, so with Sodium installed this stays off and the voxel
 * faces keep drawing the disguise instead.
 */
public final class ClientDisguiseVisuals {
    private static final boolean SUPPORTED = !FabricLoader.getInstance().isModLoaded("sodium");
    private static final Map<Long, BlockState> VISUALS = new ConcurrentHashMap<>();

    private ClientDisguiseVisuals() {
    }

    public static boolean isSupported() {
        return SUPPORTED;
    }

    /** Called from chunk meshing threads. */
    public static BlockState get(BlockPos pos) {
        return VISUALS.isEmpty() ? null : VISUALS.get(pos.asLong());
    }

    public static void put(BlockPos pos, BlockState state) {
        if (!SUPPORTED || pos == null || state == null) {
            return;
        }
        VISUALS.put(pos.asLong(), state);
        markDirty(pos);
    }

    public static void remove(BlockPos pos) {
        if (pos != null && VISUALS.remove(pos.asLong()) != null) {
            markDirty(pos);
        }
    }

    public static void clearAll() {
        for (Long key : VISUALS.keySet()) {
            markDirty(BlockPos.of(key));
        }
        VISUALS.clear();
    }

    private static void markDirty(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.level != null) {
            mc.level.setSectionDirtyWithNeighbors(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
        }
    }
}
