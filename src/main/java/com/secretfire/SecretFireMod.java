package com.secretfire;

import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.entity.BasaltBackEntity;
import com.secretfire.entity.EmberKnightBossEntity;
import com.secretfire.entity.SecretFireEntities;
import com.secretfire.item.EmberCompassItem;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.nativebridge.NativeLoader;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.AcousticWavePayload;
import com.secretfire.network.AltarRekindlePayload;
import com.secretfire.network.AscensionStatePayload;
import com.secretfire.network.AskEngineerJournalPayload;
import com.secretfire.network.AskFirePayload;
import com.secretfire.network.BossCombatFxPayload;
import com.secretfire.network.BossShockwavePayload;
import com.secretfire.network.CloseCommunionPayload;
import com.secretfire.network.CloseEngineerJournalPayload;
import com.secretfire.network.CommunionReplyPayload;
import com.secretfire.network.CosmicAuroraPayload;
import com.secretfire.network.CosmicVisionActionPayload;
import com.secretfire.network.EmberCompassTargetPayload;
import com.secretfire.network.EngineerJournalReplyPayload;
import com.secretfire.network.FireSyncPayload;
import com.secretfire.network.KineticThrustPayload;
import com.secretfire.network.LocalStormPayload;
import com.secretfire.network.MeteorImpactPayload;
import com.secretfire.network.MeteorStrikePayload;
import com.secretfire.network.OpenEngineerJournalPayload;
import com.secretfire.network.OpenFocusTributePayload;
import com.secretfire.network.OpeningMeteorPayload;
import com.secretfire.network.OpenCommunionPayload;
import com.secretfire.network.OpenCodexPayload;
import com.secretfire.network.OrbitalTransitPayload;
import com.secretfire.network.QuestProgressSyncPayload;
import com.secretfire.network.SeekerPulsePayload;
import com.secretfire.network.ShieldImpactPayload;
import com.secretfire.network.ShieldStatePayload;
import com.secretfire.network.SilenceEclipsePayload;
import com.secretfire.network.SparkShowerStatePayload;
import com.secretfire.network.StartCosmicVisionPayload;
import com.secretfire.network.SubmitFocusTributePayload;
import com.secretfire.network.TranceSoundPayload;
import com.secretfire.network.TranceStatePayload;
import com.secretfire.network.TrialVisualPayload;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.world.VowAbilityManager;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import com.secretfire.world.AncientAltarTracker;
import com.secretfire.world.AscensionTransitionManager;
import com.secretfire.world.CommandExecutor;
import com.secretfire.world.CosmicEffectsManager;
import com.secretfire.world.CosmicVisionManager;
import com.secretfire.world.DeadEarthEnvironmentManager;
import com.secretfire.world.EmberLanternAnchorManager;
import com.secretfire.world.EmberLanternLightManager;
import com.secretfire.world.EmberShieldManager;
import com.secretfire.world.FireObserver;
import com.secretfire.world.OpeningMeteorManager;
import com.secretfire.world.SecretFireProtection;
import com.secretfire.world.SignalRelayManager;
import com.secretfire.world.SilenceEclipseManager;
import com.secretfire.world.SparkShowerManager;
import com.secretfire.worldgen.SecretFireWorldgen;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public class SecretFireMod implements ModInitializer {
    public static final String MOD_ID = "secretfire";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final Object MEMORY_IO_LOCK = new Object();
    private static final AtomicLong MEMORY_SAVE_GENERATION = new AtomicLong();
    private static final ExecutorService MEMORY_SAVE_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "SecretFire-MemorySave");
        thread.setDaemon(true);
        return thread;
    });

    private static volatile String activeMemoryPath = "";
    private static final java.util.Set<java.util.UUID> BOSS_DEBUG_VIEWERS =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private final FireObserver fireObserver = new FireObserver();

    private static boolean toggleBossDebugViewer(java.util.UUID uuid) {
        if (BOSS_DEBUG_VIEWERS.contains(uuid)) {
            BOSS_DEBUG_VIEWERS.remove(uuid);
            return false;
        }
        BOSS_DEBUG_VIEWERS.add(uuid);
        return true;
    }

    public static void saveMemoryNow() {
        String path = activeMemoryPath;
        if (path == null || path.isBlank()) {
            return;
        }
        final long generation = MEMORY_SAVE_GENERATION.incrementAndGet();
        MEMORY_SAVE_EXECUTOR.execute(() -> {
            if (generation != MEMORY_SAVE_GENERATION.get()) {
                return;
            }
            synchronized (MEMORY_IO_LOCK) {
                if (generation != MEMORY_SAVE_GENERATION.get()) {
                    return;
                }
                if (!SecretFireBridge.onSaveMemory(path)) {
                    LOGGER.warn("Failed to flush Secret Fire memory to {}", path);
                }
            }
        });
    }

    /** Ticks after which a world counts as already played (same window as the opening meteor). */
    private static final long LEGACY_IMPORT_MIN_WORLD_TICKS = 6000L;

    /**
     * Per-world memory file. A world created under older save layouts without a file yet takes a
     * one-time copy of the old global file so its progress is kept; a brand-new world starts clean.
     */
    static String resolveWorldMemoryPath(net.minecraft.server.MinecraftServer server, java.nio.file.Path legacy) {
        java.nio.file.Path worldFile = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.DATA)
                .resolve("secretfire_memory.json")
                .toAbsolutePath();
        try {
            if (!java.nio.file.Files.exists(worldFile) && legacy != null && java.nio.file.Files.isRegularFile(legacy)
                    && server.overworld().getGameTime() > LEGACY_IMPORT_MIN_WORLD_TICKS) {
                java.nio.file.Files.createDirectories(worldFile.getParent());
                java.nio.file.Files.copy(legacy, worldFile);
                LOGGER.info("Imported legacy Secret Fire memory into {}", worldFile);
            }
        } catch (java.io.IOException ex) {
            LOGGER.warn("Could not import legacy Secret Fire memory: {}", ex.toString());
        }
        return worldFile.toString();
    }

    /**
     * Loads the story file and keeps a backup of the last readable one. A damaged file is set aside and the
     * backup restored; if the damaged file cannot even be set aside, saving stays off so it is not lost.
     * Returns the path to save to, or an empty string to disable saving for this session.
     */
    static String loadStoryMemory(String memoryPath) {
        java.nio.file.Path file = java.nio.file.Path.of(memoryPath);
        java.nio.file.Path backup = java.nio.file.Path.of(memoryPath + ".bak");
        try {
            boolean present = java.nio.file.Files.exists(file);
            if (!present && java.nio.file.Files.exists(backup)) {
                java.nio.file.Files.copy(backup, file);
                present = true;
            }
            if (SecretFireBridge.onLoadMemory(memoryPath)) {
                if (present) {
                    java.nio.file.Files.copy(file, backup, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                return memoryPath;
            }
            java.nio.file.Path aside = java.nio.file.Path.of(memoryPath + ".corrupt-" + System.currentTimeMillis());
            java.nio.file.Files.copy(file, aside);
            LOGGER.error("Secret Fire memory {} could not be read; a copy was kept at {}", memoryPath, aside);
            if (java.nio.file.Files.exists(backup)) {
                SecretFireBridge.onResetRuntimeState();
                if (SecretFireBridge.onLoadMemory(backup.toString())) {
                    java.nio.file.Files.copy(backup, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    LOGGER.warn("Restored Secret Fire memory from the backup {}", backup);
                    return memoryPath;
                }
            }
            SecretFireBridge.onResetRuntimeState();
            return memoryPath;
        } catch (java.io.IOException ex) {
            LOGGER.error("Secret Fire memory {} is unreadable and could not be preserved; saving is disabled "
                    + "for this session: {}", memoryPath, ex.toString());
            return "";
        }
    }

    private static void saveMemorySync(String path, String context) {
        if (path == null || path.isBlank()) {
            return;
        }
        MEMORY_SAVE_GENERATION.incrementAndGet();
        synchronized (MEMORY_IO_LOCK) {
            if (!SecretFireBridge.onSaveMemory(path)) {
                LOGGER.warn("Failed to save Secret Fire memory {} to {}", context, path);
            }
        }
    }

    @Override
    public void onInitialize() {
        com.secretfire.config.SecretFireConfig.load();
        NativeLoader.load();
        SecretFireBlocks.register();
        SecretFireEntities.register();
        SecretFireItems.register();
        SecretFireParticles.register();
        SecretFireSounds.register();
        SecretFireWorldgen.register();

        // Previously, story memory lived in one global config file, so bond, tablets, the lit Main
        // Hearth, the opening meteor and the finale leaked from one world into every other world.
        // It now lives inside each world folder; the old file is only imported into worlds that predate it.
        java.nio.file.Path legacyMemoryPath = FabricLoader.getInstance()
                .getConfigDir()
                .resolve("secretfire_memory.json")
                .toAbsolutePath();
        activeMemoryPath = "";

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            com.secretfire.entity.BossCombatGraphRegistry.reloadFromServer(server);
            String memoryPath = resolveWorldMemoryPath(server, legacyMemoryPath);
            activeMemoryPath = memoryPath;
            MEMORY_SAVE_GENERATION.incrementAndGet();
            synchronized (MEMORY_IO_LOCK) {
                SecretFireBridge.onResetRuntimeState();
                activeMemoryPath = loadStoryMemory(memoryPath);
            }
        });
        ServerLifecycleEvents.AFTER_SAVE.register((server, flush, force) -> saveMemorySync(activeMemoryPath, "on world save"));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            // Apply worldgen registrations still queued so they reach the final save.
            com.secretfire.worldgen.WorldGenSafety.drainPendingRegistrations(server);
            com.secretfire.worldgen.WorldGenSafety.clearPendingRegistrations();
            BOSS_DEBUG_VIEWERS.clear();
            com.secretfire.world.CommandExecutor.clearTrialSession();
            EmberLanternLightManager.clearAll(server);
            EmberLanternAnchorManager.clearAll();
            EmberShieldManager.clearAll(server);
            CosmicVisionManager.clearAll();
            CosmicEffectsManager.clearAll(server);
            SparkShowerManager.clearAll();
            OpeningMeteorManager.clearAll();
            SignalRelayManager.clearAll();
            SilenceEclipseManager.clearAll();
            AncientAltarTracker.clearAll();
            AscensionTransitionManager.refundAllPendingTributes(server);
            AscensionTransitionManager.clearAll();
            SecretFireProtection.clearAll();
            DeadEarthEnvironmentManager.clearAll(server);
            com.secretfire.block.CryoIcicleBlock.clearAll();
            com.secretfire.block.BrittleMethaneIceBlock.clearAll();
            com.secretfire.entity.DeadEarthEntityHelper.clearHints();
            com.secretfire.world.SeismicSpatialGridManager.clearAll();
            com.secretfire.world.ThermalFieldManager.clearAll();
            com.secretfire.world.MagneticFieldManager.clearAll();
            com.secretfire.journal.EngineerJournalManager.clearAll();
            com.secretfire.world.SecretFireProgressManager.clearAll();
            com.secretfire.world.SurfaceMicroEventManager.clearAll();
            EmberCompassItem.clearAll();
            com.secretfire.item.StarIronSwordItem.clearAll();
            com.secretfire.item.ThermicCutterItem.clearAll();
            VowAbilityManager.clearAll();
            com.secretfire.world.VoxelFormServer.clearAll();
            com.secretfire.entity.SecretFireCreatureBase.clearAllSessions();
            fireObserver.clearAll();
            saveMemorySync(activeMemoryPath, "on shutdown");
            activeMemoryPath = "";
            SecretFireBridge.onResetRuntimeState();
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            SparkShowerManager.onPlayerJoin(handler.player);
            // 12) Without the native core the story does nothing: say so instead of failing silently.
            if (!NativeLoader.isLoaded()) {
                handler.player.sendSystemMessage(Component.translatable("message.secretfire.native_missing")
                        .withStyle(net.minecraft.ChatFormatting.RED));
            }
            OpeningMeteorManager.onPlayerJoin(handler.player);
            SilenceEclipseManager.onPlayerJoin(handler.player);
            AscensionTransitionManager.onPlayerJoin(handler.player);
            EmberShieldManager.forceResetPlayer(handler.player);
            DeadEarthEnvironmentManager.reconcilePlayerGravity(handler.player);
            com.secretfire.world.SecretFireProgressManager.syncToPlayer(handler.player);
            ServerPlayNetworking.send(
                    handler.player,
                    new com.secretfire.network.BossDebugStatePayload(BOSS_DEBUG_VIEWERS.contains(handler.player.getUUID()))
            );
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            BOSS_DEBUG_VIEWERS.remove(handler.player.getUUID());
            com.secretfire.world.VoxelFormServer.onDisconnect(handler.player);
            EmberLanternLightManager.clearPlayerLight(server, handler.player.getUUID());
            EmberShieldManager.onPlayerDisconnect(handler.player);
            CosmicVisionManager.clearPlayer(handler.player.getUUID());
            SilenceEclipseManager.onPlayerDisconnect(handler.player.getUUID());
            AscensionTransitionManager.refundPendingTribute(handler.player);
            AscensionTransitionManager.clearPlayer(handler.player.getUUID());
            DeadEarthEnvironmentManager.clearPlayer(handler.player.getUUID());
            com.secretfire.journal.EngineerJournalManager.clearPlayer(handler.player.getUUID());
            com.secretfire.world.SecretFireProgressManager.clearPlayer(handler.player.getUUID());
            EmberCompassItem.clearPlayer(handler.player.getUUID());
            com.secretfire.item.StarIronSwordItem.clearPlayer(handler.player.getUUID());
            com.secretfire.item.ThermicCutterItem.clearPlayer(handler.player.getUUID());
            com.secretfire.entity.DeadEarthEntityHelper.clearPlayer(handler.player.getUUID());
            VowAbilityManager.onPlayerDisconnect(handler.player.getUUID());
            FireObserver.clearPlayer(handler.player.getUUID());
            com.secretfire.world.SurfaceMicroEventManager.clearPlayer(handler.player.getUUID());
            com.secretfire.world.AncientAltarTracker.clearPlayer(handler.player.getUUID());
            SecretFireProtection.clearPlayer(handler.player.getUUID());
            OpeningMeteorManager.clearPlayer(handler.player.getUUID());
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("secretfire")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("event")
                                .then(Commands.literal("spark_shower")
                                        .executes(ctx -> {
                                            ServerLevel overworld = ctx.getSource().getServer().overworld();
                                            SparkShowerManager.forceStart(overworld);
                                            ctx.getSource().sendSuccess(
                                                    () -> com.secretfire.text.Tx.c("⟦secretfire.world.t001⟧"),
                                                    true
                                            );
                                            return 1;
                                        }))
                                .then(Commands.literal("opening_meteor")
                                        .executes(ctx -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            ServerLevel lvl = ctx.getSource().getLevel();
                                            OpeningMeteorManager.forceTrigger(lvl, sp);
                                            ctx.getSource().sendSuccess(
                                                    () -> com.secretfire.text.Tx.c("⟦secretfire.world.t002⟧"),
                                                    true
                                            );
                                            return 1;
                                        })))
                        .then(Commands.literal("chapter")
                                .then(Commands.argument("num", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 4))
                                        .executes(ctx -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            int num = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "num");
                                            ServerPlayNetworking.send(sp, new com.secretfire.network.ChapterBannerPayload(num));
                                            ctx.getSource().sendSuccess(
                                                    () -> com.secretfire.text.Tx.c(com.secretfire.text.Tx.m("secretfire.world.t003", num)),
                                                    false
                                            );
                                            return 1;
                                        })))
                        .then(Commands.literal("dead_earth")
                                .executes(ctx -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    ServerLevel deadEarth = ctx.getSource().getServer()
                                            .getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
                                    if (deadEarth == null) {
                                        return 0;
                                    }
                                    BlockPos hearthPos = DeadEarthEnvironmentManager.ensureMainHearthReady(deadEarth);
                                    EmberShieldManager.forceResetPlayer(sp);
                                    sp.teleport(new net.minecraft.world.level.portal.TeleportTransition(
                                            deadEarth,
                                            new net.minecraft.world.phys.Vec3(0.5, hearthPos.getY() + 1.0, 14.5),
                                            net.minecraft.world.phys.Vec3.ZERO,
                                            180.0f,
                                            0.0f,
                                            net.minecraft.world.level.portal.TeleportTransition.PLACE_PORTAL_TICKET
                                    ));
                                    DeadEarthEnvironmentManager.reconcilePlayerGravity(sp);
                                    ctx.getSource().sendSuccess(
                                            () -> com.secretfire.text.Tx.c("⟦secretfire.world.t005⟧"),
                                            true
                                    );
                                    return 1;
                                }))
                        .then(Commands.literal("boss")
                                .then(Commands.literal("spawn")
                                        .executes(ctx -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            ServerLevel lvl = ctx.getSource().getLevel();
                                            EmberKnightBossEntity boss = SecretFireEntities.EMBER_KNIGHT_BOSS.create(
                                                    lvl, net.minecraft.world.entity.EntitySpawnReason.COMMAND
                                            );
                                            if (boss != null) {
                                                var look = sp.getLookAngle().multiply(1.0, 0.0, 1.0);
                                                double len = Math.max(0.01, Math.hypot(look.x, look.z));
                                                double bx = sp.getX() + (look.x / len) * 6.0;
                                                double bz = sp.getZ() + (look.z / len) * 6.0;
                                                boss.setPos(bx, sp.getY(), bz);
                                                boss.setYRot(sp.getYRot() + 180.0f);
                                                boss.setYHeadRot(sp.getYRot() + 180.0f);
                                                boss.yBodyRot = sp.getYRot() + 180.0f;
                                                boss.beginSummonIntro();
                                                lvl.addFreshEntity(boss);
                                                ctx.getSource().sendSuccess(
                                                        () -> com.secretfire.text.Tx.c("⟦secretfire.world.t006⟧"),
                                                        true
                                                );
                                                return 1;
                                            }
                                            return 0;
                                        }))
                                .then(Commands.literal("caldera")
                                        .executes(ctx -> {
                                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                            ServerLevel deadEarth = ctx.getSource().getServer()
                                                    .getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
                                            if (deadEarth == null) {
                                                return 0;
                                            }
                                            BlockPos hearthPos = DeadEarthEnvironmentManager.ensureMainHearthReady(deadEarth);
                                            com.secretfire.worldgen.DeepCoreCalderaBuilder.openCalderaAndShaft(deadEarth, hearthPos);
                                            // An active Ak Siper dome would otherwise follow the player across dimensions.
                                            EmberShieldManager.forceResetPlayer(sp);
                                            sp.teleport(new net.minecraft.world.level.portal.TeleportTransition(
                                                    deadEarth,
                                                    new net.minecraft.world.phys.Vec3(0.5, 7.0, 14.5),
                                                    net.minecraft.world.phys.Vec3.ZERO,
                                                    180.0f,
                                                    0.0f,
                                                    net.minecraft.world.level.portal.TeleportTransition.PLACE_PORTAL_TICKET
                                            ));
                                            DeadEarthEnvironmentManager.reconcilePlayerGravity(sp);
                                            ctx.getSource().sendSuccess(
                                                    () -> com.secretfire.text.Tx.c("⟦secretfire.world.t007⟧"),
                                                    true
                                            );
                                            return 1;
                                        })))
                        .then(Commands.literal("aurora")
                                .executes(ctx -> {
                                    ServerLevel lvl = ctx.getSource().getLevel();
                                    if (!DeadEarthEnvironmentManager.isDeadEarth(lvl)) {
                                        ctx.getSource().sendFailure(com.secretfire.text.Tx.c("⟦secretfire.world.t008⟧"));
                                        return 0;
                                    }
                                    com.secretfire.world.DeadEarthNaturalPhenomenaManager.triggerAuroraNow(lvl);
                                    ctx.getSource().sendSuccess(() -> com.secretfire.text.Tx.c("⟦secretfire.world.t009⟧"), true);
                                    return 1;
                                }))
                        .then(Commands.literal("bossreload")
                                .executes(ctx -> {
                                    var server = ctx.getSource().getServer();
                                    int defs = com.secretfire.entity.BossCombatGraphRegistry.reloadFromServer(server);
                                    int updated = 0;
                                    for (ServerLevel lvl : server.getAllLevels()) {
                                        for (var entity : lvl.getAllEntities()) {
                                            if (entity instanceof com.secretfire.entity.SecretFireBossBase boss) {
                                                boss.applyBossStatsFromRegistry(true);
                                                updated++;
                                            } else if (entity instanceof com.secretfire.entity.SecretFireCreatureBase creature) {
                                                creature.applyCreatureStatsFromRegistry(true);
                                                updated++;
                                            }
                                        }
                                    }
                                    final int fDefs = defs;
                                    final int fUpdated = updated;
                                    ctx.getSource().sendSuccess(
                                            () -> com.secretfire.text.Tx.c(com.secretfire.text.Tx.m("secretfire.world.t010", fDefs, fUpdated)),
                                            true
                                    );
                                    return 1;
                                }))
                        .then(Commands.literal("bossdebug")
                                .executes(ctx -> {
                                    ServerPlayer sp = ctx.getSource().getPlayerOrException();
                                    boolean next = toggleBossDebugViewer(sp.getUUID());
                                    ServerPlayNetworking.send(sp, new com.secretfire.network.BossDebugStatePayload(next));
                                    ctx.getSource().sendSuccess(
                                            () -> com.secretfire.text.Tx.c(next ? "⟦secretfire.world.t013⟧" : "⟦secretfire.world.t014⟧"),
                                            false
                                    );
                                    return 1;
                                }))
                        .then(Commands.literal("voxel")
                                .then(Commands.literal("normal").executes(ctx -> setVoxelModeCmd(ctx.getSource(), com.secretfire.world.VoxelForms.MODE_NORMAL, "normal")))
                                .then(Commands.literal("body").executes(ctx -> setVoxelModeCmd(ctx.getSource(), com.secretfire.world.VoxelForms.MODE_BODY, "body")))
                                .then(Commands.literal("swarm").executes(ctx -> setVoxelModeCmd(ctx.getSource(), com.secretfire.world.VoxelForms.MODE_SWARM, "swarm")))
                                .then(Commands.literal("cube").executes(ctx -> setVoxelModeCmd(ctx.getSource(), com.secretfire.world.VoxelForms.MODE_CUBE, "cube"))))
        ));

        PayloadTypeRegistry.clientboundPlay().register(TranceStatePayload.TYPE, TranceStatePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(TranceSoundPayload.TYPE, TranceSoundPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(FireSyncPayload.TYPE, FireSyncPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(WhisperSubtitlePayload.TYPE, WhisperSubtitlePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(OpenCommunionPayload.TYPE, OpenCommunionPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(OpenCodexPayload.TYPE, OpenCodexPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(CommunionReplyPayload.TYPE, CommunionReplyPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ShieldStatePayload.TYPE, ShieldStatePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ShieldImpactPayload.TYPE, ShieldImpactPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(StartCosmicVisionPayload.TYPE, StartCosmicVisionPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SparkShowerStatePayload.TYPE, SparkShowerStatePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SeekerPulsePayload.TYPE, SeekerPulsePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(MeteorStrikePayload.TYPE, MeteorStrikePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(CosmicAuroraPayload.TYPE, CosmicAuroraPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(TrialVisualPayload.TYPE, TrialVisualPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(OpeningMeteorPayload.TYPE, OpeningMeteorPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(MeteorImpactPayload.TYPE, MeteorImpactPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(AltarRekindlePayload.TYPE, AltarRekindlePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(AscensionStatePayload.TYPE, AscensionStatePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SilenceEclipsePayload.TYPE, SilenceEclipsePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(BossShockwavePayload.TYPE, BossShockwavePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(BossCombatFxPayload.TYPE, BossCombatFxPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(AcousticWavePayload.TYPE, AcousticWavePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(OpenFocusTributePayload.TYPE, OpenFocusTributePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(OrbitalTransitPayload.TYPE, OrbitalTransitPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(OpenEngineerJournalPayload.TYPE, OpenEngineerJournalPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(EngineerJournalReplyPayload.TYPE, EngineerJournalReplyPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(CloseEngineerJournalPayload.TYPE, CloseEngineerJournalPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(QuestProgressSyncPayload.TYPE, QuestProgressSyncPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(LocalStormPayload.TYPE, LocalStormPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(EmberCompassTargetPayload.TYPE, EmberCompassTargetPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(com.secretfire.network.BossDebugStatePayload.TYPE, com.secretfire.network.BossDebugStatePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(com.secretfire.network.GroundShockwavePayload.TYPE, com.secretfire.network.GroundShockwavePayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(com.secretfire.network.ChapterBannerPayload.TYPE, com.secretfire.network.ChapterBannerPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(com.secretfire.network.FinaleCreditsPayload.TYPE, com.secretfire.network.FinaleCreditsPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(com.secretfire.network.VoxelFormSyncPayload.TYPE, com.secretfire.network.VoxelFormSyncPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(com.secretfire.network.VoxelImpactPayload.TYPE, com.secretfire.network.VoxelImpactPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(com.secretfire.network.VoxelFormRequestPayload.TYPE, com.secretfire.network.VoxelFormRequestPayload.STREAM_CODEC);

        PayloadTypeRegistry.serverboundPlay().register(AskFirePayload.TYPE, AskFirePayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(CloseCommunionPayload.TYPE, CloseCommunionPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(CosmicVisionActionPayload.TYPE, CosmicVisionActionPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(KineticThrustPayload.TYPE, KineticThrustPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SubmitFocusTributePayload.TYPE, SubmitFocusTributePayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(AskEngineerJournalPayload.TYPE, AskEngineerJournalPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(CloseEngineerJournalPayload.TYPE, CloseEngineerJournalPayload.STREAM_CODEC);

        ServerPlayNetworking.registerGlobalReceiver(AskFirePayload.TYPE, (payload, context) ->
                context.server().execute(() -> {
                    ServerPlayer player = context.player();
                    if (player.level() instanceof ServerLevel serverLevel) {
                        if (!com.secretfire.network.C2SPacketGuard.allowAction(
                                player.getUUID(), "ask_fire", serverLevel.getGameTime(), 8L)) {
                            return;
                        }
                        if (!payload.remote() && !com.secretfire.network.C2SPacketGuard.isPosLoadedAndInRange(
                                serverLevel, player, payload.firePos(), 12.0)) {
                            return;
                        }
                        FireObserver.handleCommunionQuery(
                                serverLevel,
                                player,
                                payload.firePos(),
                                payload.question(),
                                payload.remote()
                        );
                    }
                })
        );

        ServerPlayNetworking.registerGlobalReceiver(CloseCommunionPayload.TYPE, (payload, context) ->
                context.server().execute(() -> {
                    ServerPlayer player = context.player();
                    if (player.level() instanceof ServerLevel serverLevel) {
                        if (!com.secretfire.network.C2SPacketGuard.allowAction(
                                player.getUUID(), "close_communion", serverLevel.getGameTime(), 4L)) {
                            return;
                        }
                        // A remote close is only valid while the server has a remote communion open for this player.
                        if (payload.remote() && !FireObserver.isRemoteCommunionActive(player.getUUID())) {
                            return;
                        }
                        if (!payload.remote() && !com.secretfire.network.C2SPacketGuard.isPosLoadedAndInRange(
                                serverLevel, player, payload.firePos(), 16.0)) {
                            return;
                        }
                        FireObserver.handleCommunionClose(serverLevel, player, payload.firePos(), payload.remote());
                    }
                })
        );

        ServerPlayNetworking.registerGlobalReceiver(CosmicVisionActionPayload.TYPE, (payload, context) ->
                context.server().execute(() -> {
                    ServerPlayer player = context.player();
                    if (player.level() instanceof ServerLevel serverLevel) {
                        if (!com.secretfire.network.C2SPacketGuard.allowAction(
                                player.getUUID(), "cosmic_vision", serverLevel.getGameTime(), 4L)) {
                            return;
                        }
                        CosmicVisionManager.handleAction(serverLevel, player, payload);
                    }
                })
        );

        ServerPlayNetworking.registerGlobalReceiver(KineticThrustPayload.TYPE, (payload, context) ->
                context.server().execute(() -> {
                    ServerPlayer sp = context.player();
                    if (!sp.isAlive() || sp.isSpectator() || sp.getAbilities().flying) {
                        return;
                    }
                    ItemStack boots = sp.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET);
                    if (!boots.is(SecretFireItems.KINETIC_BOOTS) || sp.getCooldowns().isOnCooldown(boots)) {
                        return;
                    }
                    if (!com.secretfire.network.C2SPacketGuard.isFiniteVector(payload.dirX(), payload.dirZ())
                            || !com.secretfire.network.C2SPacketGuard.allowAction(
                            sp.getUUID(), "kinetic_thrust",
                            sp.level() instanceof ServerLevel thrustLevel ? thrustLevel.getGameTime() : 0L, 6L)) {
                        return;
                    }
                    double len = Math.max(0.01, Math.hypot(payload.dirX(), payload.dirZ()));
                    double dx = payload.dirX() / len;
                    double dz = payload.dirZ() / len;
                    double hBoost = payload.forwardBoost() ? 0.56 : 0.24;
                    var cur = sp.getDeltaMovement();
                    var nextVel = new net.minecraft.world.phys.Vec3(
                            cur.x * 0.55 + dx * hBoost,
                            Math.max(0.72, cur.y * 0.25 + 0.72),
                            cur.z * 0.55 + dz * hBoost
                    );
                    sp.setDeltaMovement(nextVel);
                    sp.resetFallDistance();
                    sp.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(sp));
                    sp.getCooldowns().addCooldown(boots, 34);
                    if (sp.level() instanceof ServerLevel sl) {
                        sl.playSound(null, sp.getX(), sp.getY(), sp.getZ(),
                                SecretFireSounds.KINETIC_THRUST, SoundSource.PLAYERS, 0.85f, 1.02f);
                        sl.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
                                sp.getX(), sp.getY() + 0.15, sp.getZ(), 10, 0.24, 0.08, 0.24, 0.06);
                        sl.sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD,
                                sp.getX(), sp.getY() + 0.1, sp.getZ(), 8, 0.28, 0.06, 0.28, 0.04);
                    }
                })
        );

        ServerPlayNetworking.registerGlobalReceiver(com.secretfire.network.VoxelFormRequestPayload.TYPE, (payload, context) ->
                context.server().execute(() -> {
                    ServerPlayer sp = context.player();
                    if (!(sp.level() instanceof ServerLevel sl)
                            || !com.secretfire.network.C2SPacketGuard.allowAction(
                            sp.getUUID(), "voxel_form", sl.getGameTime(), 4L)) {
                        return;
                    }
                    com.secretfire.world.VoxelFormServer.handleRequest(sp, payload.mode(), payload.blockStateId());
                })
        );
        net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents.START_TRACKING.register(
                com.secretfire.world.VoxelFormServer::onStartTracking
        );
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register(
                (oldPlayer, newPlayer, alive) -> com.secretfire.world.VoxelFormServer.onRespawn(newPlayer)
        );
        ServerTickEvents.END_SERVER_TICK.register(com.secretfire.world.VoxelFormServer::tick);
        ServerTickEvents.END_SERVER_TICK.register(com.secretfire.worldgen.WorldGenSafety::drainPendingRegistrations);
        ServerPlayNetworking.registerGlobalReceiver(SubmitFocusTributePayload.TYPE, (payload, context) ->
                context.server().execute(() -> {
                    ServerPlayer sp = context.player();
                    if (sp.level() instanceof ServerLevel serverLevel) {
                        boolean isItemMode = payload.mode() == SubmitFocusTributePayload.MODE_ITEM_SACRIFICE;
                        boolean isHealthMode = payload.mode() == SubmitFocusTributePayload.MODE_HEALTH_SACRIFICE;
                        if ((!isItemMode && !isHealthMode)
                                || (isItemMode && !com.secretfire.network.C2SPacketGuard.isValidSlotIndex(payload.inventorySlot()))
                                || !com.secretfire.network.C2SPacketGuard.allowAction(
                                sp.getUUID(), "focus_tribute", serverLevel.getGameTime(), 10L)
                                || !com.secretfire.network.C2SPacketGuard.isPosLoadedAndInRange(
                                serverLevel, sp, payload.gatewayPos(), 12.0)) {
                            return;
                        }
                        AscensionTransitionManager.submitFocusTribute(
                                serverLevel,
                                sp,
                                payload.gatewayPos(),
                                payload.mode(),
                                payload.inventorySlot(),
                                payload.expectedItemId()
                        );
                    }
                })
        );

        ServerPlayNetworking.registerGlobalReceiver(AskEngineerJournalPayload.TYPE, (payload, context) ->
                context.server().execute(() -> {
                    ServerPlayer sp = context.player();
                    if (sp.level() instanceof ServerLevel serverLevel) {
                        if (!com.secretfire.network.C2SPacketGuard.allowAction(
                                sp.getUUID(), "ask_journal", serverLevel.getGameTime(), 8L)) {
                            return;
                        }
                        com.secretfire.journal.EngineerJournalManager.handleQuestion(
                                sp, serverLevel, payload.hand(), payload.question(), payload.turkishLocale()
                        );
                    }
                })
        );

        ServerPlayNetworking.registerGlobalReceiver(CloseEngineerJournalPayload.TYPE, (payload, context) ->
                context.server().execute(() -> {
                    ServerPlayer sp = context.player();
                    if (sp.level() instanceof ServerLevel serverLevel
                            && com.secretfire.network.C2SPacketGuard.allowAction(
                            sp.getUUID(), "close_journal", serverLevel.getGameTime(), 4L)) {
                        com.secretfire.journal.EngineerJournalManager.closeFromClient(sp);
                    }
                })
        );

        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> {
                    if (handler.player != null) {
                        com.secretfire.network.C2SPacketGuard.clearPlayer(handler.player.getUUID());
                        com.secretfire.entity.SecretFireCreatureBase.clearPlayerSession(handler.player.getUUID());
                    }
                }
        );
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(
                server -> com.secretfire.network.C2SPacketGuard.clearAll()
        );

        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world.isClientSide() || hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer sp)) {
                return InteractionResult.PASS;
            }
            if (!(world instanceof ServerLevel serverLevel)) {
                return InteractionResult.PASS;
            }
            BlockPos hitPos = hitResult.getBlockPos();
            var hitState = serverLevel.getBlockState(hitPos);
            BlockPos abovePos = hitPos.above();

            InteractionResult deadEarthBlockRule = DeadEarthEnvironmentManager.onUseBlockInDeadEarth(sp, serverLevel, hand, hitResult);
            if (deadEarthBlockRule != InteractionResult.PASS) {
                return deadEarthBlockRule;
            }

            if (hitState.is(SecretFireBlocks.ANCIENT_ALTAR) && !sp.isShiftKeyDown()) {
                if (serverLevel.getBlockEntity(hitPos) instanceof com.secretfire.block.entity.AncientAltarBlockEntity mainBe
                        && mainBe.isMainHearth()
                        && com.secretfire.journal.EngineerJournalManager.tryRecoverAtMainHearth(serverLevel, hitPos, sp)) {
                    return InteractionResult.SUCCESS;
                }
                if (hitState.hasProperty(AncientAltarBlock.LIT)
                        && !hitState.getValue(AncientAltarBlock.LIT)
                        && AncientAltarBlock.tryRekindleFromPlayer(serverLevel, hitPos, hitState, sp, sp.getItemInHand(hand))) {
                    return InteractionResult.SUCCESS;
                }
                if (serverLevel.getBlockState(abovePos).is(Blocks.SOUL_FIRE)) {
                    FireObserver.handleRightClickSoulFire(serverLevel, sp, abovePos);
                    return InteractionResult.SUCCESS;
                }
                if (serverLevel.getBlockState(abovePos).isAir() || !serverLevel.getBlockState(abovePos).getFluidState().isEmpty()) {
                    ItemStack held = sp.getItemInHand(hand);
                    boolean isCoal = held.is(Items.COAL) || held.is(Items.CHARCOAL);
                    boolean isFlintSteel = held.is(Items.FLINT_AND_STEEL);
                    boolean isLantern = held.is(SecretFireItems.EMBER_LANTERN);
                    if (isCoal || isFlintSteel || isLantern) {
                        serverLevel.setBlockAndUpdate(abovePos, Blocks.SOUL_FIRE.defaultBlockState());
                        SecretFireProtection.cancelPendingReignite(serverLevel, abovePos);
                        serverLevel.playSound(
                                null,
                                abovePos,
                                isFlintSteel ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.FIRECHARGE_USE,
                                SoundSource.BLOCKS,
                                1.0f,
                                1.0f
                        );
                        if (!sp.isCreative()) {
                            if (isCoal) {
                                held.shrink(1);
                            } else if (isFlintSteel) {
                                held.hurtAndBreak(1, sp, hand);
                            }
                        }
                        FireObserver.igniteAltar(serverLevel, sp, abovePos, isCoal);
                        return InteractionResult.SUCCESS;
                    }
                }
            }

            if (serverLevel.dimension() == Level.OVERWORLD) {
                BlockPos craterFire = SecretFireProtection.resolveOverworldCraterFire(serverLevel);
                if (craterFire != null
                        && hitPos.equals(craterFire.below())
                        && !serverLevel.getBlockState(craterFire).is(Blocks.SOUL_FIRE)) {
                    ItemStack held = sp.getItemInHand(hand);
                    boolean isFlintSteel = held.is(Items.FLINT_AND_STEEL);
                    boolean isLantern = held.is(SecretFireItems.EMBER_LANTERN);
                    if (isFlintSteel || isLantern) {
                        BlockState aboveState = serverLevel.getBlockState(craterFire);
                        if (aboveState.isAir() || !aboveState.getFluidState().isEmpty() || aboveState.canBeReplaced()) {
                            serverLevel.setBlockAndUpdate(craterFire, Blocks.SOUL_FIRE.defaultBlockState());
                            SecretFireProtection.cancelPendingReignite(serverLevel, craterFire);
                            FireObserver.registerCraterFire(serverLevel, craterFire);
                            AscensionTransitionManager.registerCraterGateway(serverLevel, craterFire);
                            serverLevel.playSound(
                                    null, craterFire,
                                    isFlintSteel ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.FIRECHARGE_USE,
                                    SoundSource.BLOCKS, 1.0f, 1.0f
                            );
                            if (!sp.isCreative() && isFlintSteel) {
                                held.hurtAndBreak(1, sp, hand);
                            }
                            FireObserver.igniteAltar(serverLevel, sp, craterFire, isFlintSteel);
                            return InteractionResult.SUCCESS;
                        }
                    }
                }
            }

            BlockPos firePos = null;
            if (hitState.is(Blocks.SOUL_FIRE)) {
                firePos = hitPos;
            } else if (!sp.isShiftKeyDown()
                    && hitResult.getDirection() == Direction.UP
                    && serverLevel.getBlockState(abovePos).is(Blocks.SOUL_FIRE)) {
                firePos = abovePos;
            }
            if (firePos == null) {
                return InteractionResult.PASS;
            }
            if (serverLevel.dimension() == Level.OVERWORLD
                    && !sp.isShiftKeyDown()
                    && AscensionTransitionManager.isCraterGatewayFire(serverLevel, firePos)) {
                com.secretfire.journal.EngineerJournalManager.tryGrantOverworldRecoveryCopy(serverLevel, firePos, sp);
            }
            if (!sp.isShiftKeyDown()
                    && com.secretfire.journal.EngineerJournalManager.tryAwakenAtFocus(serverLevel, firePos, sp, sp.getItemInHand(hand))) {
                return InteractionResult.SUCCESS;
            }
            if (OpeningMeteorManager.consumeAwaitingCraterFire(firePos)) {
                FireObserver.igniteAltar(serverLevel, sp, firePos, true);
                return InteractionResult.SUCCESS;
            }
            FireObserver.handleRightClickSecretFire(serverLevel, sp, firePos);
            return InteractionResult.SUCCESS;
        });

        ServerEntityCombatEvents.AFTER_KILLED_OTHER_ENTITY.register((level, killer, killedEntity, damageSource) -> {
            if (killer instanceof ServerPlayer player && killedEntity instanceof Enemy) {
                ItemStack lantern = EmberLanternItem.findHeldOrCarriedLantern(player, true);
                if (!lantern.isEmpty()) {
                    int currentCharge = EmberLanternItem.getCharge(lantern);
                    String json = SecretFireBridge.onLanternKill(
                            player.getUUID().toString(),
                            currentCharge,
                            player.getX(),
                            player.getY(),
                            player.getZ()
                    );
                    var cmds = SecretFireBridge.parseCommands(json);
                    if (!cmds.isEmpty()) {
                        CommandExecutor.executeAll(level, cmds);
                    }
                }
            }
        });

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !CosmicVisionManager.isInvulnerable(entity)
                        && !OpeningMeteorManager.isInvulnerable(entity)
                        && !AscensionTransitionManager.isInvulnerable(entity)
                        && !EmberShieldManager.shouldCancelDamage(entity, source)
        );
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
            if (entity instanceof ServerPlayer sp && damageTaken > 0.0f) {
                com.secretfire.journal.EngineerJournalManager.onPlayerDamaged(sp, source, damageTaken);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(com.secretfire.world.CommandExecutor::tickOrphans);
        ServerTickEvents.END_SERVER_TICK.register(com.secretfire.world.VoxelFormServer::tickOrphanBoats);
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            com.secretfire.world.CommandExecutor.onEntityDeath(entity);
            if (entity instanceof ServerPlayer sp) {
                SilenceEclipseManager.onPlayerDeath(sp);
                DeadEarthEnvironmentManager.recordPlayerPlanet9Death(sp);
                if (sp.level() instanceof ServerLevel sl) {
                    com.secretfire.journal.EngineerJournalManager.recordDeadEarthDeath(sl, sp);
                }
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) ->
                DeadEarthEnvironmentManager.handlePlayerRespawnAfterPlanet9(oldPlayer, newPlayer));

        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) ->
                SecretFireProtection.onAttackBlock(player, world, pos));

        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (world instanceof ServerLevel serverLevel) {
                if (state.is(SecretFireBlocks.EMBER_METEORITE)) {
                    BasaltBackEntity.alertNearbyMeteoriteMining(serverLevel, pos, player);
                }
                if (DeadEarthEnvironmentManager.isDeadEarth(serverLevel) && player instanceof ServerPlayer sp) {
                    var box = new net.minecraft.world.phys.AABB(pos).inflate(26.0);
                    for (var watchman : serverLevel.getEntitiesOfClass(com.secretfire.entity.FirstWatchmanEntity.class, box)) {
                        if (watchman.tryBreakArenaMonolithTether(serverLevel, pos, state, sp)) {
                            break;
                        }
                    }
                }
                com.secretfire.entity.IronSulfideCrustaceanEntity.alertNearbyBlockBreak(serverLevel, pos);
                com.secretfire.entity.SeismicHunterEntity.alertVibration(serverLevel, pos, player, 18.0);
                DeadEarthEnvironmentManager.onBlockBrokenInDeadEarth(serverLevel, player, pos, state);
            }
        });

        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            CosmicEffectsManager.discardIfLegacyDisplay(entity);
            com.secretfire.world.CommandExecutor.onEntityLoad(entity, world);
            com.secretfire.world.VoxelFormServer.onEntityLoad(entity);
            if (entity instanceof com.secretfire.entity.FirstWatchmanEntity watchman
                    && DeadEarthEnvironmentManager.isDeadEarth(world)) {
                com.secretfire.worldgen.MainHearthFeature.onWatchmanEntityLoaded(world, watchman);
            } else if (entity instanceof com.secretfire.entity.SeismicHunterEntity hunter) {
                com.secretfire.world.SeismicSpatialGridManager.trackHunter(world, hunter);
            }
        });
        ServerTickEvents.START_LEVEL_TICK.register(com.secretfire.world.SeismicSpatialGridManager::onLevelTick);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents.UNLOAD.register(
                com.secretfire.world.SeismicSpatialGridManager::onLevelUnload
        );
        ServerTickEvents.START_LEVEL_TICK.register(com.secretfire.world.ThermalFieldManager::onLevelTick);
        ServerTickEvents.START_LEVEL_TICK.register(com.secretfire.world.MagneticFieldManager::onLevelTick);
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            SparkShowerManager.onWorldTick(level);
            OpeningMeteorManager.onWorldTick(level);
            SignalRelayManager.onWorldTick(level);
            CosmicVisionManager.onWorldTick(level);
            SilenceEclipseManager.onWorldTick(level);
            DeadEarthEnvironmentManager.onWorldTick(level);
            AscensionTransitionManager.onWorldTick(level);
            SecretFireProtection.tickServer(level);
            fireObserver.onWorldTick(level);
        });
        ServerTickEvents.END_SERVER_TICK.register(EmberShieldManager::validateAllActiveShields);
        ServerTickEvents.END_SERVER_TICK.register(AscensionTransitionManager::processPendingTransitions);
        ServerTickEvents.END_SERVER_TICK.register(DeadEarthEnvironmentManager::reconcileAllPlayers);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if ((server.getTickCount() % 20) == 0) {
                for (ServerPlayer sp : java.util.List.copyOf(server.getPlayerList().getPlayers())) {
                    if (sp.level() instanceof ServerLevel sl) {
                        com.secretfire.world.SecretFireProgressManager.tickPlayerSecond(sl, sp);
                        EmberCompassItem.syncCompassTargetIfCarried(sl, sp);
                    }
                }
            }
        });
        LOGGER.info("The Secret Fire awakened.");
    }

    private static int setVoxelModeCmd(net.minecraft.commands.CommandSourceStack source, int mode, String label)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer sp = source.getPlayerOrException();
        com.secretfire.world.VoxelFormServer.setFormFromCommand(sp, mode, 0);
        source.sendSuccess(() -> net.minecraft.network.chat.Component.translatable("command.secretfire.voxel.set", label), false);
        return 1;
    }
}
