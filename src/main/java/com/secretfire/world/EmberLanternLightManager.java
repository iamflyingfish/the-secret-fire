package com.secretfire.world;

import com.secretfire.item.EmberLanternItem;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dynamically places and cleans up invisible Blocks.LIGHT at hand/lantern height
 * (`player.getY() + 1.15`, 0.6 blocks forward along gaze) while a player holds a charged Seyyar Fener.
 * - Uses 0.65-block spatial hysteresis to eliminate 1-block chunk relight jitter while walking
 * - Keeps server light levels steady (`charge > 30` -> 15, `1..30` -> 12); animated flicker is client-only
 */
public final class EmberLanternLightManager {
    private static final double LANTERN_HEIGHT_OFFSET = 1.15;
    private static final double FORWARD_OFFSET = 0.6;
    private static final double HYSTERESIS_RADIUS_SQ = 0.65 * 0.65;

    private static final Map<UUID, LightEntry> ACTIVE_LIGHTS = new ConcurrentHashMap<>();

    private static final java.util.ArrayList<ServerPlayer> PLAYER_SCRATCH = new java.util.ArrayList<>(16);

    private EmberLanternLightManager() {
    }

    public static void tick(ServerLevel level) {
        List<ServerPlayer> rawPlayers = level.players();
        if (rawPlayers.isEmpty() && ACTIVE_LIGHTS.isEmpty()) {
            return;
        }
        MinecraftServer server = level.getServer();
        ResourceKey<Level> dim = level.dimension();
        long now = level.getGameTime();

        PLAYER_SCRATCH.clear();
        for (int i = 0; i < rawPlayers.size(); i++) {
            PLAYER_SCRATCH.add(rawPlayers.get(i));
        }

        for (int i = 0; i < PLAYER_SCRATCH.size(); i++) {
            ServerPlayer player = PLAYER_SCRATCH.get(i);
            UUID uuid = player.getUUID();
            int charge = resolveHeldCharge(player);
            if (charge <= 0 || !player.isAlive() || player.isSpectator()) {
                clearPlayerLight(server, uuid);
                continue;
            }

            int desiredLevel = charge > 30 ? 15 : 12;
            LightEntry prev = ACTIVE_LIGHTS.get(uuid);
            if (prev != null && prev.dimension.equals(dim)
                    && prev.level == desiredLevel
                    && (now + player.getId()) % 3L != 0L
                    && player.distanceToSqr(prev.pos.getX() + 0.5, prev.pos.getY() + 0.5, prev.pos.getZ() + 0.5) <= 1.25) {
                continue;
            }
            Vec3 targetVec = computeDesiredLightPoint(player);
            BlockPos targetPos = resolveHysteresisHostPos(level, player, dim, targetVec, prev);
            if (targetPos == null) {
                clearPlayerLight(server, uuid);
                continue;
            }

            BlockState currentState = level.getBlockState(targetPos);
            if (prev != null && prev.dimension.equals(dim) && prev.pos.equals(targetPos)
                    && currentState.is(Blocks.LIGHT)) {
                if (currentState.getValue(LightBlock.LEVEL) != desiredLevel) {
                    BlockState updated = currentState.setValue(LightBlock.LEVEL, desiredLevel);
                    level.setBlock(targetPos, updated, 3);
                    ACTIVE_LIGHTS.put(uuid, new LightEntry(dim, targetPos, prev.wasWater, desiredLevel));
                }
                continue;
            }

            // Remove old light before placing new one
            if (prev != null) {
                clearEntryIfUnused(server, uuid, prev);
            }

            // Re-read state in case previous light was adjacent or identical
            currentState = level.getBlockState(targetPos);
            boolean wasWater = currentState.is(Blocks.WATER)
                    || (currentState.is(Blocks.LIGHT) && currentState.getValue(LightBlock.WATERLOGGED));
            if (currentState.isAir() || isSourceWater(currentState)) {
                BlockState lightState = Blocks.LIGHT.defaultBlockState()
                        .setValue(LightBlock.LEVEL, desiredLevel)
                        .setValue(LightBlock.WATERLOGGED, wasWater);
                if (level.setBlock(targetPos, lightState, 3)) {
                    ACTIVE_LIGHTS.put(uuid, new LightEntry(dim, targetPos.immutable(), wasWater, desiredLevel));
                }
            }
        }

        if (ACTIVE_LIGHTS.isEmpty()) {
            return;
        }
        // Cleanup entries belonging to players who left this dimension or went offline
        Iterator<Map.Entry<UUID, LightEntry>> it = ACTIVE_LIGHTS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, LightEntry> entry = it.next();
            UUID uuid = entry.getKey();
            ServerPlayer owner = server.getPlayerList().getPlayer(uuid);
            if (owner == null || !owner.isAlive() || owner.isSpectator()) {
                LightEntry removed = entry.getValue();
                it.remove();
                restoreBlockIfUnused(server, removed);
            } else if (entry.getValue().dimension.equals(dim) && owner.level() != level) {
                LightEntry removed = entry.getValue();
                it.remove();
                restoreBlockIfUnused(server, removed);
            }
        }
    }

    public static void clearPlayerLight(MinecraftServer server, UUID playerUuid) {
        if (playerUuid == null) {
            return;
        }
        LightEntry prev = ACTIVE_LIGHTS.remove(playerUuid);
        if (prev != null && server != null) {
            restoreBlockIfUnused(server, prev);
        }
    }

    public static void clearAll(MinecraftServer server) {
        if (server == null || ACTIVE_LIGHTS.isEmpty()) {
            ACTIVE_LIGHTS.clear();
            return;
        }
        for (LightEntry entry : ACTIVE_LIGHTS.values()) {
            restoreBlock(server, entry);
        }
        ACTIVE_LIGHTS.clear();
    }

    private static int resolveHeldCharge(ServerPlayer player) {
        int best = 0;
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof EmberLanternItem) {
            best = Math.max(best, EmberLanternItem.getCharge(main));
        }
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof EmberLanternItem) {
            best = Math.max(best, EmberLanternItem.getCharge(off));
        }
        return best;
    }

    private static Vec3 computeDesiredLightPoint(ServerPlayer player) {
        Vec3 look = player.getLookAngle();
        return new Vec3(
                player.getX() + look.x * FORWARD_OFFSET,
                player.getY() + LANTERN_HEIGHT_OFFSET,
                player.getZ() + look.z * FORWARD_OFFSET
        );
    }

    private static BlockPos resolveHysteresisHostPos(
            ServerLevel level,
            ServerPlayer player,
            ResourceKey<Level> dim,
            Vec3 targetVec,
            LightEntry prev
    ) {
        if (prev != null && prev.dimension.equals(dim) && level.getBlockState(prev.pos).is(Blocks.LIGHT)) {
            double dx = (prev.pos.getX() + 0.5) - targetVec.x;
            double dy = (prev.pos.getY() + 0.5) - targetVec.y;
            double dz = (prev.pos.getZ() + 0.5) - targetVec.z;
            if (dx * dx + dy * dy + dz * dz < HYSTERESIS_RADIUS_SQ) {
                return prev.pos;
            }
        }
        int fx = (int) Math.floor(targetVec.x);
        int fy = (int) Math.floor(targetVec.y);
        int fz = (int) Math.floor(targetVec.z);
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos(fx, fy, fz);
        if (canHostLight(level, probe, prev)) {
            return probe.immutable();
        }
        int px = (int) Math.floor(player.getX());
        int py = (int) Math.floor(player.getY() + LANTERN_HEIGHT_OFFSET);
        int pz = (int) Math.floor(player.getZ());
        if ((px != fx || py != fy || pz != fz)) {
            probe.set(px, py, pz);
            if (canHostLight(level, probe, prev)) {
                return probe.immutable();
            }
        }
        BlockPos feet = player.blockPosition();
        if ((feet.getX() != px || feet.getY() != py || feet.getZ() != pz) && canHostLight(level, feet, prev)) {
            return feet;
        }
        int ey = (int) Math.floor(player.getEyeY());
        if (ey != py) {
            probe.set(px, ey, pz);
            if (canHostLight(level, probe, prev)) {
                return probe.immutable();
            }
        }
        return null;
    }

    private static boolean canHostLight(ServerLevel level, BlockPos pos, LightEntry prev) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || isSourceWater(state)) {
            return true;
        }
        return prev != null
                && prev.dimension.equals(level.dimension())
                && prev.pos.equals(pos)
                && state.is(Blocks.LIGHT);
    }

    private static boolean isSourceWater(BlockState state) {
        return state.is(Blocks.WATER) && state.getFluidState().isSource();
    }

    private static void clearEntryIfUnused(MinecraftServer server, UUID movingUuid, LightEntry prev) {
        ACTIVE_LIGHTS.remove(movingUuid, prev);
        restoreBlockIfUnused(server, prev);
    }

    private static void restoreBlockIfUnused(MinecraftServer server, LightEntry entry) {
        for (LightEntry active : ACTIVE_LIGHTS.values()) {
            if (active.dimension.equals(entry.dimension) && active.pos.equals(entry.pos)) {
                return;
            }
        }
        restoreBlock(server, entry);
    }

    private static void restoreBlock(MinecraftServer server, LightEntry entry) {
        ServerLevel targetLevel = server.getLevel(entry.dimension);
        if (targetLevel == null || !targetLevel.hasChunk(entry.pos.getX() >> 4, entry.pos.getZ() >> 4)) {
            return;
        }
        if (targetLevel.getBlockState(entry.pos).is(Blocks.LIGHT)) {
            BlockState restore = entry.wasWater ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
            targetLevel.setBlock(entry.pos, restore, 3);
        }
    }

    private record LightEntry(ResourceKey<Level> dimension, BlockPos pos, boolean wasWater, int level) {
    }
}
