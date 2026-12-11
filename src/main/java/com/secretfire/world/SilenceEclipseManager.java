package com.secretfire.world;

import com.secretfire.SecretFireMod;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.SilenceEclipsePayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates the atmospheric Great Eclipse ("Büyük Tutulma") state machine and
 * environmental whispers from "Sessizlik" (the unnamed Great Cold) on Overworld ticks.
 */
public final class SilenceEclipseManager {
    private static final int POLL_INTERVAL_TICKS = 40;
    private static final Set<UUID> PENDING_COLD_DEATHS = ConcurrentHashMap.newKeySet();

    private static String lastPhase = "Dormant";
    private static float lastIntensity = -1.0f;
    private static boolean lastCleared = false;
    private static long lastSyncTick = -100L;

    private SilenceEclipseManager() {
    }

    public static void clearAll() {
        PENDING_COLD_DEATHS.clear();
        lastPhase = "Dormant";
        lastIntensity = -1.0f;
        lastCleared = false;
        lastSyncTick = -100L;
    }

    public static void onPlayerDisconnect(UUID uuid) {
        if (uuid != null) {
            PENDING_COLD_DEATHS.remove(uuid);
        }
    }

    public static void onPlayerDeath(ServerPlayer player) {
        if (player != null) {
            PENDING_COLD_DEATHS.add(player.getUUID());
        }
    }

    public static void onPlayerJoin(ServerPlayer player) {
        if (player == null || !(player.level() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) {
            return;
        }
        SecretFireBridge.EclipseStateSnapshot state =
                SecretFireBridge.parseEclipseState(SecretFireBridge.getSilenceEclipseState());
        if (state != null) {
            ServerPlayNetworking.send(player, new SilenceEclipsePayload(
                    state.phase != null ? state.phase : "Dormant",
                    state.silence_intensity,
                    Math.max(0, state.phase_ticks),
                    state.cleared
            ));
        }
    }

    public static void onWorldTick(ServerLevel level) {
        if (level == null || level.dimension() != Level.OVERWORLD) {
            return;
        }
        long worldTime = level.getGameTime();
        if (worldTime % POLL_INTERVAL_TICKS != 0L) {
            return;
        }

        List<ServerPlayer> players = List.copyOf(level.players());
        if (players.isEmpty()) {
            return;
        }

        int maxBondOnline = 0;
        ServerPlayer focusPlayer = null;
        for (ServerPlayer player : players) {
            maxBondOnline = Math.max(maxBondOnline, SecretFireBridge.getBondScore(player.getStringUUID()));
            if (focusPlayer == null && player.isAlive()) {
                focusPlayer = player;
            }
        }
        if (focusPlayer == null) {
            focusPlayer = players.getFirst();
        }

        String eclipseJson = SecretFireBridge.tickSilenceEclipse(
                worldTime,
                focusPlayer.getStringUUID(),
                maxBondOnline,
                focusPlayer.getX(),
                focusPlayer.getY(),
                focusPlayer.getZ()
        );
        SecretFireBridge.EclipseTickOutcome outcome = SecretFireBridge.parseEclipseTick(eclipseJson);
        if (outcome != null) {
            if (outcome.commands != null && !outcome.commands.isEmpty()) {
                CommandExecutor.executeAll(level, outcome.commands);
            }
            if (outcome.state != null) {
                syncEclipseIfNeeded(level, worldTime, outcome.state);
            }
        }

        long timeOfDay = level.getOverworldClockTime() % 24000L;
        boolean isNight = timeOfDay >= 13000L && timeOfDay <= 23000L;
        boolean isStormy = level.isRaining() || level.isThundering();

        boolean eclipseChillActive = outcome != null
                && outcome.state != null
                && outcome.state.active
                && outcome.state.silence_intensity >= 0.45f;

        for (ServerPlayer player : players) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            if (eclipseChillActive && !player.isCreative()) {
                int lantern = EmberLanternItem.resolveLanternState(player);
                if (lantern <= 0) {
                    String vow = SecretFireBridge.getCosmicVow(player.getUUID().toString());
                    int chillStep = "wanderer".equals(vow) ? 2 : 7;
                    int nextFrozen = Math.min(player.getTicksRequiredToFreeze() + 10, player.getTicksFrozen() + chillStep);
                    player.setTicksFrozen(nextFrozen);
                }
            }
            boolean diedCold = PENDING_COLD_DEATHS.remove(player.getUUID());
            int lanternCharge = EmberLanternItem.resolveLanternState(player);
            String whisperJson = SecretFireBridge.pollEnvironmentalWhisper(
                    player.getStringUUID(),
                    lanternCharge,
                    isNight,
                    isStormy,
                    worldTime,
                    diedCold,
                    player.getX(),
                    player.getY(),
                    player.getZ()
            );
            List<SecretFireBridge.ModCommand> cmds = SecretFireBridge.parseCommands(whisperJson);
            if (!cmds.isEmpty()) {
                CommandExecutor.executeAll(level, cmds);
            }
        }
    }

    private static void syncEclipseIfNeeded(
            ServerLevel level,
            long worldTime,
            SecretFireBridge.EclipseStateSnapshot state
    ) {
        String phase = state.phase != null ? state.phase : "Dormant";
        boolean phaseChanged = !phase.equals(lastPhase) || state.cleared != lastCleared;
        boolean intensityChanged = Math.abs(state.silence_intensity - lastIntensity) >= 0.02f;
        boolean periodicActive = state.active && (worldTime - lastSyncTick >= 80L);

        if (!phaseChanged && !intensityChanged && !periodicActive) {
            return;
        }

        lastPhase = phase;
        lastIntensity = state.silence_intensity;
        lastCleared = state.cleared;
        lastSyncTick = worldTime;

        SilenceEclipsePayload payload = new SilenceEclipsePayload(
                phase,
                state.silence_intensity,
                Math.max(0, state.phase_ticks),
                state.cleared
        );
        for (ServerPlayer player : List.copyOf(level.players())) {
            ServerPlayNetworking.send(player, payload);
        }

        if (phaseChanged) {
            SecretFireMod.saveMemoryNow();
        }
    }
}
