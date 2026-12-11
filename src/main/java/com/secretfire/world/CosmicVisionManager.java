package com.secretfire.world;

import com.secretfire.SecretFireMod;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.nativebridge.SecretFireBridge.ModCommand;
import com.secretfire.network.CosmicVisionActionPayload;
import com.secretfire.network.OpenCommunionPayload;
import com.secretfire.network.StartCosmicVisionPayload;
import com.secretfire.network.TranceStatePayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks server-side Cosmic Vision sessions, protecting the player from all damage
 * while in the vision and persisting their chosen cosmic vow via Rust memory.
 */
public final class CosmicVisionManager {
    private static final long SESSION_TIMEOUT_MS = 180_000L;
    private static final Map<UUID, VisionSession> ACTIVE_SESSIONS = new ConcurrentHashMap<>();

    private CosmicVisionManager() {
    }

    public static void clearAll() {
        ACTIVE_SESSIONS.clear();
    }

    public static void startFromCommand(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null) {
            return;
        }
        BlockPos firePos = new BlockPos((int) Math.round(cmd.x), (int) Math.round(cmd.y), (int) Math.round(cmd.z));
        String existingVow = cmd.existing_vow != null ? cmd.existing_vow : "";
        VisionSession session = new VisionSession(
                firePos,
                cmd.remote,
                cmd.open_communion_after,
                System.currentTimeMillis() + SESSION_TIMEOUT_MS,
                "",
                cmd.bond_score
        );
        ACTIVE_SESSIONS.put(player.getUUID(), session);
        player.clearFire();
        player.setAirSupply(player.getMaxAirSupply());
        ServerPlayNetworking.send(
                player,
                new StartCosmicVisionPayload(firePos, existingVow, cmd.bond_score, cmd.open_communion_after, cmd.remote)
        );
    }

    public static boolean isInvulnerable(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player)) {
            return false;
        }
        VisionSession session = ACTIVE_SESSIONS.get(player.getUUID());
        if (session == null) {
            return false;
        }
        if (System.currentTimeMillis() > session.expiresAtMs || !player.isAlive()) {
            ACTIVE_SESSIONS.remove(player.getUUID());
            return false;
        }
        return true;
    }

    public static void onWorldTick(ServerLevel level) {
        if (ACTIVE_SESSIONS.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (ServerPlayer player : List.copyOf(level.players())) {
            VisionSession session = ACTIVE_SESSIONS.get(player.getUUID());
            if (session == null) {
                continue;
            }
            if (now > session.expiresAtMs || !player.isAlive()) {
                ACTIVE_SESSIONS.remove(player.getUUID());
                continue;
            }
            player.clearFire();
            player.setAirSupply(player.getMaxAirSupply());
        }
    }

    public static void clearPlayer(UUID playerUuid) {
        if (playerUuid != null) {
            ACTIVE_SESSIONS.remove(playerUuid);
        }
    }

    public static void handleAction(ServerLevel level, ServerPlayer player, CosmicVisionActionPayload payload) {
        String action = payload.action() != null ? payload.action() : "";
        UUID uuid = player.getUUID();
        VisionSession session = ACTIVE_SESSIONS.get(uuid);
        // Only a session the server opened may act. A client-made session used to grant 30 s of
        // invulnerability per packet, unlock progress and close arbitrary communions.
        if (session == null || System.currentTimeMillis() > session.expiresAtMs || !player.isAlive()) {
            if (session != null) {
                ACTIVE_SESSIONS.remove(uuid);
            }
            return;
        }

        switch (action) {
            case "choose_vow" -> {
                int choice = payload.choice();
                if (choice < 1 || choice > 3 || session.vowChosen) {
                    return; // one vow per vision; a repeat would extend the invulnerability window forever
                }
                session.vowChosen = true;
                BlockPos firePos = session.firePos;
                boolean remote = session.remote;
                long dimHash = level.dimension().identifier().toString().hashCode();
                String json = SecretFireBridge.onCosmicVisionChoice(
                        dimHash,
                        firePos.getX(),
                        firePos.getY(),
                        firePos.getZ(),
                        player.getStringUUID(),
                        choice,
                        level.getGameTime(),
                        remote
                );
                List<ModCommand> commands = SecretFireBridge.parseCommands(json);
                List<ModCommand> nonOpenCommands = new ArrayList<>(commands.size());
                String replyText = "";
                int updatedBond = session.bondScore;
                for (ModCommand cmd : commands) {
                    if (cmd == null || cmd.type == null) {
                        continue;
                    }
                    if ("OpenCommunion".equals(cmd.type)) {
                        replyText = cmd.display_text != null ? cmd.display_text.trim() : "";
                        updatedBond = cmd.bond_score;
                    } else {
                        nonOpenCommands.add(cmd);
                    }
                }
                if (!nonOpenCommands.isEmpty()) {
                    CommandExecutor.executeAll(level, nonOpenCommands);
                }
                SecretFireMod.saveMemoryNow();
                session.pendingReply = replyText;
                session.bondScore = updatedBond;
                session.expiresAtMs = System.currentTimeMillis() + 30_000L;
            }
            case "complete" -> {
                ACTIVE_SESSIONS.remove(uuid);
                SecretFireProgressManager.onCosmicVisionFinished(player);
                if (!session.openCommunionAfter) {
                    return;
                }
                BlockPos firePos = session.firePos;
                boolean canOpen = session.remote
                        || (level.isLoaded(firePos) && level.getBlockState(firePos).is(Blocks.SOUL_FIRE));
                if (!canOpen) {
                    return;
                }
                FireObserver.setRemoteCommunionActive(uuid, session.remote);
                if (!session.remote) {
                    ServerPlayNetworking.send(player, new TranceStatePayload(-1));
                }
                ServerPlayNetworking.send(
                        player,
                        new OpenCommunionPayload(firePos, session.pendingReply, session.bondScore, session.remote)
                );
            }
            case "skip" -> {
                ACTIVE_SESSIONS.remove(uuid);
                SecretFireProgressManager.onCosmicVisionFinished(player);
                FireObserver.handleCommunionClose(level, player, session.firePos, session.remote);
            }
            default -> {
            }
        }
    }

    private static ServerPlayer findPlayer(ServerLevel level, String uuidStr) {
        if (uuidStr == null || uuidStr.isBlank()) {
            return null;
        }
        try {
            UUID uuid = UUID.fromString(uuidStr);
            ServerPlayer inLevel = level.getPlayerByUUID(uuid) instanceof ServerPlayer sp ? sp : null;
            if (inLevel != null) {
                return inLevel;
            }
            return level.getServer().getPlayerList().getPlayer(uuid);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static final class VisionSession {
        final BlockPos firePos;
        final boolean remote;
        final boolean openCommunionAfter;
        long expiresAtMs;
        String pendingReply;
        int bondScore;
        boolean vowChosen;

        VisionSession(
                BlockPos firePos,
                boolean remote,
                boolean openCommunionAfter,
                long expiresAtMs,
                String pendingReply,
                int bondScore
        ) {
            this.firePos = firePos;
            this.remote = remote;
            this.openCommunionAfter = openCommunionAfter;
            this.expiresAtMs = expiresAtMs;
            this.pendingReply = pendingReply;
            this.bondScore = bondScore;
        }
    }
}
