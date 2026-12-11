package com.secretfire.world;

import com.secretfire.network.VoxelFormSyncPayload;
import com.secretfire.network.VoxelImpactPayload;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
/*? if >= 26.2 {*/
import net.minecraft.world.entity.EntityTypes;
/*?} else {*/
/*import net.minecraft.world.entity.EntityType;*/
/*?}*/
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server side of the voxel forms: validates form requests, syncs them to the player and everyone
 * tracking them, sends the "scatter" impact on hard landings, and runs the voxel boat.
 *
 * Boat: a BODY/SWARM/CUBE player who is swimming at the surface of deep water rides a real (hidden,
 * invulnerable, drop-free) oak boat, so it moves exactly like a boat; clients draw a voxel hull.
 * The boat is removed when the player dismounts, leaves the form, or the boat runs aground.
 */
public final class VoxelFormServer {
    public static final String BOAT_TAG = "secretfire_voxel_boat";
    private static final int BOAT_COOLDOWN_TICKS = 40;
    private static final int BEACHED_TICKS_TO_LEAVE = 10;
    private static final double MIN_SCATTER_FALL = 3.0;

    private static final Map<UUID, Integer> DISGUISE_STATE = new ConcurrentHashMap<>();
    private static final java.util.Set<UUID> COMMAND_GRANTED = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Boat> BOATS = new HashMap<>();
    private static final Map<UUID, Long> BOAT_COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Integer> BEACHED_TICKS = new HashMap<>();

    private static final java.util.Queue<Entity> LOADED_BOATS = new java.util.concurrent.ConcurrentLinkedQueue<>();

    private VoxelFormServer() {
    }

    public static void onEntityLoad(Entity entity) {
        if (entity instanceof Boat && entity.entityTags().contains(BOAT_TAG)) {
            LOADED_BOATS.add(entity);
        }
    }

    /** A voxel boat nobody is riding in this session was left behind by a crash or an old save. */
    public static void tickOrphanBoats(MinecraftServer server) {
        Entity boat;
        while ((boat = LOADED_BOATS.poll()) != null) {
            if (!boat.isRemoved() && !BOATS.containsValue(boat)) {
                boat.discard();
            }
        }
    }

    public static boolean canUseInSurvival(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        return player.isCreative()
                || com.secretfire.config.SecretFireConfig.get().enableSurvivalVoxelMorph
                || COMMAND_GRANTED.contains(player.getUUID());
    }

    public static void setFormFromCommand(ServerPlayer player, int mode, int blockStateId) {
        if (player == null || mode < VoxelForms.MODE_NORMAL || mode >= VoxelForms.MODE_COUNT) {
            return;
        }
        if (mode == VoxelForms.MODE_NORMAL) {
            COMMAND_GRANTED.remove(player.getUUID());
        } else {
            COMMAND_GRANTED.add(player.getUUID());
        }
        setForm(player, mode, blockStateId);
    }

    public static void handleRequest(ServerPlayer player, int mode, int blockStateId) {
        if (player == null || player.isSpectator() || mode < VoxelForms.MODE_NORMAL || mode >= VoxelForms.MODE_COUNT) {
            return;
        }
        if (mode != VoxelForms.MODE_NORMAL && !canUseInSurvival(player)) {
            return;
        }
        if (mode == VoxelForms.MODE_NORMAL) {
            COMMAND_GRANTED.remove(player.getUUID());
        }
        int stateId = 0;
        if (mode == VoxelForms.MODE_DISGUISED) {
            BlockState state = Block.stateById(blockStateId);
            if (state == null || state.isAir()) {
                return;
            }
            stateId = blockStateId;
        }
        setForm(player, mode, stateId);
    }

    public static void setForm(ServerPlayer player, int mode, int blockStateId) {
        UUID uuid = player.getUUID();
        VoxelForms.set(uuid, mode);
        if (mode == VoxelForms.MODE_DISGUISED) {
            DISGUISE_STATE.put(uuid, blockStateId);
        } else {
            DISGUISE_STATE.remove(uuid);
        }
        player.refreshDimensions();
        broadcast(player, new VoxelFormSyncPayload(player.getId(), VoxelForms.mode(player), blockStateId));
    }

    /** A player we are newly tracking: tell the watcher about their current form. */
    public static void onStartTracking(Entity tracked, ServerPlayer watcher) {
        if (tracked instanceof ServerPlayer target && VoxelForms.isActive(target)) {
            ServerPlayNetworking.send(watcher, new VoxelFormSyncPayload(
                    target.getId(), VoxelForms.mode(target), DISGUISE_STATE.getOrDefault(target.getUUID(), 0)));
        }
    }

    /** Called from the fall-damage hook: a hard landing scatters the voxel body. */
    public static void onLanding(ServerPlayer player, double fallDistance) {
        if (!VoxelForms.isActive(player) || fallDistance < MIN_SCATTER_FALL) {
            return;
        }
        float strength = (float) Mth.clamp((fallDistance - MIN_SCATTER_FALL) / 12.0, 0.05, 1.0);
        broadcast(player, new VoxelImpactPayload(player.getId(), strength));
    }

    public static void onRespawn(ServerPlayer player) {
        COMMAND_GRANTED.remove(player.getUUID());
        if (VoxelForms.isActive(player)) {
            setForm(player, VoxelForms.MODE_NORMAL, 0);
        }
    }

    public static void onDisconnect(ServerPlayer player) {
        UUID uuid = player.getUUID();
        COMMAND_GRANTED.remove(uuid);
        removeBoat(uuid, player);
        VoxelForms.clear(uuid);
        DISGUISE_STATE.remove(uuid);
        BOAT_COOLDOWN_UNTIL.remove(uuid);
        BEACHED_TICKS.remove(uuid);
    }

    public static void clearAll() {
        for (Boat boat : BOATS.values()) {
            if (boat != null && !boat.isRemoved()) {
                boat.discard();
            }
        }
        BOATS.clear();
        LOADED_BOATS.clear();
        BOAT_COOLDOWN_UNTIL.clear();
        BEACHED_TICKS.clear();
        DISGUISE_STATE.clear();
        COMMAND_GRANTED.clear();
        VoxelForms.clearAll();
    }

    public static void tick(MinecraftServer server) {
        // Drop boats whose rider is gone.
        Iterator<Map.Entry<UUID, Boat>> it = BOATS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Boat> entry = it.next();
            if (server.getPlayerList().getPlayer(entry.getKey()) == null) {
                Boat boat = entry.getValue();
                if (boat != null && !boat.isRemoved()) {
                    boat.discard();
                }
                it.remove();
            }
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (VoxelForms.isActive(player) && !canUseInSurvival(player)) {
                setForm(player, VoxelForms.MODE_NORMAL, 0);
            }
            tickBoat(player);
        }
    }

    private static void tickBoat(ServerPlayer player) {
        UUID uuid = player.getUUID();
        int mode = VoxelForms.mode(player);
        Boat boat = BOATS.get(uuid);
        long now = player.level().getGameTime();

        if (boat != null) {
            boolean riding = player.getVehicle() == boat;
            if (!VoxelForms.allowsBoat(mode) || boat.isRemoved() || !riding || boat.level() != player.level()) {
                removeBoat(uuid, player);
                BOAT_COOLDOWN_UNTIL.put(uuid, now + BOAT_COOLDOWN_TICKS);
                return;
            }
            int beached = (!boat.isInWater() && boat.onGround()) ? BEACHED_TICKS.getOrDefault(uuid, 0) + 1 : 0;
            BEACHED_TICKS.put(uuid, beached);
            if (beached >= BEACHED_TICKS_TO_LEAVE) {
                // Ran aground: step out onto land and walk on as a voxel body.
                removeBoat(uuid, player);
                BOAT_COOLDOWN_UNTIL.put(uuid, now + BOAT_COOLDOWN_TICKS);
            }
            return;
        }

        if (!VoxelForms.allowsBoat(mode) || player.isPassenger() || player.isSpectator()
                || !player.isInWater() || player.onGround() || player.isUnderWater()
                || now < BOAT_COOLDOWN_UNTIL.getOrDefault(uuid, 0L)
                || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        Boat newBoat = /*? if >= 26.2 {*/ EntityTypes.OAK_BOAT /*?} else {*/ /*EntityType.OAK_BOAT*/ /*?}*/.create(level, EntitySpawnReason.EVENT);
        if (newBoat == null) {
            return;
        }
        newBoat.setPos(player.getX(), player.getY(), player.getZ());
        newBoat.setYRot(player.getYRot());
        newBoat.addTag(BOAT_TAG);
        level.addFreshEntity(newBoat);
        if (player.startRiding(newBoat)) {
            BOATS.put(uuid, newBoat);
            BEACHED_TICKS.put(uuid, 0);
        } else {
            newBoat.discard();
            BOAT_COOLDOWN_UNTIL.put(uuid, now + BOAT_COOLDOWN_TICKS);
        }
    }

    private static void removeBoat(UUID uuid, ServerPlayer player) {
        Boat boat = BOATS.remove(uuid);
        BEACHED_TICKS.remove(uuid);
        if (boat == null) {
            return;
        }
        if (player != null && player.getVehicle() == boat) {
            player.stopRiding();
        }
        if (!boat.isRemoved()) {
            boat.discard();
        }
    }

    private static void broadcast(ServerPlayer player, CustomPacketPayload payload) {
        ServerPlayNetworking.send(player, payload);
        for (ServerPlayer watcher : PlayerLookup.tracking(player)) {
            if (watcher != player) {
                ServerPlayNetworking.send(watcher, payload);
            }
        }
    }
}
