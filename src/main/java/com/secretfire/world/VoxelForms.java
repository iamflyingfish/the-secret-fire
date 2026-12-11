package com.secretfire.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Voxel form of each player (shared by server and client logic). In singleplayer the integrated
 * server and the client share this map, and both always write the same value for a player.
 *
 * Forms: BODY (walking voxel player), SWARM (loose cloud), CUBE (1x1x1), DISGUISED (a block).
 * BOAT is not a form of its own: a BODY/SWARM/CUBE player who enters deep water rides a hidden
 * real boat and is drawn as a voxel hull (see VoxelFormServer).
 */
public final class VoxelForms {
    public static final int MODE_NORMAL = 0;
    public static final int MODE_BODY = 1;
    public static final int MODE_SWARM = 2;
    public static final int MODE_CUBE = 3;
    public static final int MODE_DISGUISED = 4;
    public static final int MODE_COUNT = 5;

    /** Hitbox of the cube and disguise forms: just under one block, so they fit 1x1 gaps. */
    public static final EntityDimensions COMPACT = EntityDimensions.scalable(0.9f, 0.9f).withEyeHeight(0.72f);

    private static final Map<UUID, Integer> MODES = new ConcurrentHashMap<>();

    private VoxelForms() {
    }

    public static int mode(Entity entity) {
        return entity == null ? MODE_NORMAL : MODES.getOrDefault(entity.getUUID(), MODE_NORMAL);
    }

    public static void set(UUID uuid, int mode) {
        if (uuid == null) {
            return;
        }
        if (mode <= MODE_NORMAL || mode >= MODE_COUNT) {
            MODES.remove(uuid);
        } else {
            MODES.put(uuid, mode);
        }
    }

    public static void clear(UUID uuid) {
        if (uuid != null) {
            MODES.remove(uuid);
        }
    }

    public static void clearAll() {
        MODES.clear();
    }

    public static boolean isActive(Entity entity) {
        return mode(entity) != MODE_NORMAL;
    }

    public static boolean isCompact(Entity entity) {
        int m = mode(entity);
        return m == MODE_CUBE || m == MODE_DISGUISED;
    }

    /** Forms that turn into a voxel boat in deep water. */
    public static boolean allowsBoat(int mode) {
        return mode == MODE_BODY || mode == MODE_SWARM || mode == MODE_CUBE;
    }

    /** Body and swarm forms can squeeze through one-block-high gaps. */
    public static boolean allowsSquish(Player player) {
        int m = mode(player);
        return (m == MODE_BODY || m == MODE_SWARM) && !player.isPassenger() && !player.isInWater()
                && !player.getAbilities().flying;
    }

    public static int nextMode(int mode) {
        return (mode + 1) % MODE_COUNT;
    }

    /**
     * True when the player walks into a one-block-high gap: the space ahead is free at the feet
     * but blocked at head height.
     */
    public static boolean gapAhead(Player player) {
        Level level = player.level();
        double yawRad = Math.toRadians(player.getYRot());
        double dx = -Math.sin(yawRad) * 0.65;
        double dz = Math.cos(yawRad) * 0.65;
        BlockPos feet = BlockPos.containing(player.getX() + dx, player.getY() + 0.3, player.getZ() + dz);
        BlockPos head = BlockPos.containing(player.getX() + dx, player.getY() + 1.3, player.getZ() + dz);
        return isPassable(level, feet) && !isPassable(level, head);
    }

    private static boolean isPassable(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getCollisionShape(level, pos).isEmpty();
    }
}
