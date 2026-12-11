package com.secretfire.world;

import com.secretfire.SecretFireMod;
import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.EmberLanternBlock;
import com.secretfire.block.EmberLanternBlockEntity;
import com.secretfire.block.FieldHeaterBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.block.entity.AncientAltarBlockEntity;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.AscensionStatePayload;
import com.secretfire.network.OpenFocusTributePayload;
import com.secretfire.network.OrbitalTransitPayload;
import com.secretfire.network.SubmitFocusTributePayload;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Frameless "Göğe Yükseliş" (Ascension) transition between Overworld and Ölü Toprak (secretfire:dead_earth):
 * - Awakens when an EmberBearer (Bond >= 70) places a charged EMBER_LANTERN_BLOCK on top of ANCIENT_ALTAR
 *   and right-clicks with StarIronIngotItem.
 * - Standing in the 3-block reverse-gravity column for 4 seconds (80 ticks) reverses gravity
 *   with smooth easeInCubic acceleration, fades into #050507 starlight darkness, and seamlessly lands
 *   the player on a stone ReturnAltarPlatform in Ölü Toprak (or back to the Overworld).
 */
public final class AscensionTransitionManager {
    private static final int STAND_CHANNEL_TICKS = 80; // 4.0 seconds
    private static final int LIFT_DURATION_TICKS = 32; // 1.6 seconds smooth easeInCubic rise
    private static final int TOTAL_ASCENSION_TICKS = STAND_CHANNEL_TICKS + LIFT_DURATION_TICKS;
    private static final double COLUMN_RADIUS = 1.55; // ~3-block diameter column
    private static final int MIN_LANTERN_CHARGE_FOR_ASCENSION = 40;

    private static final int ORBITAL_TELEPORT_DELAY_TICKS = 132; // 6.60s -> executes silently centered inside deep-space flight (5.05..8.15s)
    private static final int ORBITAL_PREWARM_DELAY_TICKS = 20;   // 1.00s -> prewarm target dimension chunks while camera is rising
    private static final int TRANSIT_INVULN_TICKS = 290;

    private static final Map<ResourceKey<Level>, Set<BlockPos>> ACTIVE_COLUMNS = new ConcurrentHashMap<>();
    private static final Map<UUID, AscensionSession> PLAYER_SESSIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, BlockPos> LAST_OVERWORLD_ALTAR = new ConcurrentHashMap<>();
    private static final Map<UUID, BlockPos> ACTIVE_TRIBUTE_GATEWAYS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> ARRIVAL_COOLDOWN_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> ACTIVE_TRANSIT_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> DEATH_RECOVERY_UNTIL = new ConcurrentHashMap<>();

    /** Five real minutes to walk back to your corpse without paying the gate again. */
    public static final long DEATH_RECOVERY_GRACE_TICKS = 6000L;

    public static void grantDeathRecoveryGrace(UUID uuid, long nowTick) {
        if (uuid != null) {
            DEATH_RECOVERY_UNTIL.put(uuid, nowTick + DEATH_RECOVERY_GRACE_TICKS);
        }
    }

    public static boolean hasDeathRecoveryGrace(UUID uuid, long nowTick) {
        if (uuid == null) {
            return false;
        }
        Long until = DEATH_RECOVERY_UNTIL.get(uuid);
        if (until == null) {
            return false;
        }
        if (nowTick >= until) {
            DEATH_RECOVERY_UNTIL.remove(uuid);
            return false;
        }
        return true;
    }

    public static boolean consumeDeathRecoveryGrace(UUID uuid) {
        return uuid != null && DEATH_RECOVERY_UNTIL.remove(uuid) != null;
    }

    public static void clearDeathRecoveryGrace(UUID uuid) {
        if (uuid != null) {
            DEATH_RECOVERY_UNTIL.remove(uuid);
        }
    }
    private static final ConcurrentLinkedQueue<PendingTransition> PENDING_TRANSITIONS = new ConcurrentLinkedQueue<>();
    private static final Set<UUID> QUEUED_PLAYERS = ConcurrentHashMap.newKeySet();
    private static final Set<BlockPos> CRATER_GATEWAYS = ConcurrentHashMap.newKeySet();
    private static volatile long pendingSkySealClosureTick = -1L;

    private record PendingTransition(UUID playerUuid, ResourceKey<Level> sourceDim, BlockPos sourceAltar, long executeAtTick,
                                     ItemStack tribute, boolean prewarmed) {
    }

    private static final class AscensionSession {
        BlockPos altarPos;
        int ticksInColumn;
        long lastUpdatedTick;
    }

    private AscensionTransitionManager() {
    }

    public static void clearAll() {
        ACTIVE_COLUMNS.clear();
        PLAYER_SESSIONS.clear();
        LAST_OVERWORLD_ALTAR.clear();
        ACTIVE_TRIBUTE_GATEWAYS.clear();
        ARRIVAL_COOLDOWN_UNTIL.clear();
        ACTIVE_TRANSIT_UNTIL.clear();
        PENDING_TRANSITIONS.clear();
        QUEUED_PLAYERS.clear();
        CRATER_GATEWAYS.clear();
        DEATH_RECOVERY_UNTIL.clear();
        pendingSkySealClosureTick = -1L;
    }

    /** Gives back the tribute of a transit that will never happen. Call while the player is still online. */
    public static void refundPendingTribute(ServerPlayer player) {
        if (player == null) {
            return;
        }
        for (PendingTransition pt : PENDING_TRANSITIONS) {
            if (player.getUUID().equals(pt.playerUuid()) && PENDING_TRANSITIONS.remove(pt)) {
                QUEUED_PLAYERS.remove(pt.playerUuid());
                giveBack(player, pt.tribute());
            }
        }
    }

    public static void refundAllPendingTributes(MinecraftServer server) {
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            refundPendingTribute(player);
        }
    }

    private static void giveBack(ServerPlayer player, ItemStack tribute) {
        if (tribute == null || tribute.isEmpty()) {
            return;
        }
        ItemStack stack = tribute.copy();
        if (player.isAlive() && player.getInventory().add(stack)) {
            player.getInventory().setChanged();
            return;
        }
        if (player.level() instanceof ServerLevel level) {
            var drop = new net.minecraft.world.entity.item.ItemEntity(level, player.getX(), player.getY() + 0.5, player.getZ(), stack);
            drop.setUnlimitedLifetime();
            level.addFreshEntity(drop);
        }
    }

    public static void clearPlayer(UUID uuid) {
        if (uuid != null) {
            PLAYER_SESSIONS.remove(uuid);
            ACTIVE_TRIBUTE_GATEWAYS.remove(uuid);
            ARRIVAL_COOLDOWN_UNTIL.remove(uuid);
            ACTIVE_TRANSIT_UNTIL.remove(uuid);
            QUEUED_PLAYERS.remove(uuid);
            PENDING_TRANSITIONS.removeIf(pt -> uuid.equals(pt.playerUuid()));
            DEATH_RECOVERY_UNTIL.remove(uuid);
        }
    }

    public static boolean isInvulnerable(net.minecraft.world.entity.LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || ACTIVE_TRANSIT_UNTIL.isEmpty() || player.level().getServer() == null) {
            return false;
        }
        Long until = ACTIVE_TRANSIT_UNTIL.get(player.getUUID());
        if (until == null) {
            return false;
        }
        long now = player.level().getServer().overworld().getGameTime();
        if (now > until || !player.isAlive()) {
            ACTIVE_TRANSIT_UNTIL.remove(player.getUUID());
            return false;
        }
        return true;
    }

    public static boolean isPlayerLifting(UUID uuid) {
        if (uuid == null) {
            return false;
        }
        AscensionSession session = PLAYER_SESSIONS.get(uuid);
        return session != null && session.ticksInColumn > STAND_CHANNEL_TICKS;
    }

    public static void onPlayerJoin(ServerPlayer player) {
        if (player != null && player.level() instanceof ServerLevel level
                && level.dimension() == Level.OVERWORLD
                && player.getY() <= level.getMinY() + 2) {
            BlockPos remembered = LAST_OVERWORLD_ALTAR.get(player.getUUID());
            if (remembered == null) {
                ServerLevel deadEarth = level.getServer().getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
                if (deadEarth != null) {
                    remembered = DeadEarthSavedData.get(deadEarth).getLastOverworldAltar().orElse(null);
                }
            }
            Vec3 rescued = resolveSafeOverworldReturnPos(level, remembered);
            player.fallDistance = 0.0f;
            player.teleportTo(rescued.x, rescued.y, rescued.z);
        }
        syncClientState(player, 0.0f);
    }

    public static void registerColumn(ResourceKey<Level> dimension, BlockPos pos) {
        if (dimension == null || pos == null) {
            return;
        }
        ACTIVE_COLUMNS.computeIfAbsent(dimension, k -> ConcurrentHashMap.newKeySet()).add(pos.immutable());
    }

    public static void unregisterColumn(ResourceKey<Level> dimension, BlockPos pos) {
        if (dimension == null || pos == null) {
            return;
        }
        Set<BlockPos> set = ACTIVE_COLUMNS.get(dimension);
        if (set != null) {
            set.remove(pos);
        }
    }

    public static void registerCraterGateway(ServerLevel level, BlockPos firePos) {
        if (level == null || firePos == null || level.dimension() != Level.OVERWORLD) {
            return;
        }
        BlockPos imm = firePos.immutable();
        CRATER_GATEWAYS.add(imm);
        if (level.getServer() != null) {
            ServerLevel deadEarth = level.getServer().getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
            if (deadEarth != null) {
                DeadEarthSavedData.get(deadEarth).setCraterFirePos(imm);
            }
        }
    }

    public static boolean isCraterGatewayFire(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || level.dimension() != Level.OVERWORLD
                || !level.isLoaded(pos) || !level.getBlockState(pos).is(Blocks.SOUL_FIRE)) {
            return false;
        }
        if (CRATER_GATEWAYS.contains(pos)) {
            return true;
        }
        if (level.getServer() != null) {
            ServerLevel deadEarth = level.getServer().getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
            if (deadEarth != null) {
                BlockPos saved = DeadEarthSavedData.get(deadEarth).getCraterFirePos().orElse(null);
                if (saved != null) {
                    if (saved.equals(pos)) {
                        CRATER_GATEWAYS.add(saved);
                        return true;
                    }
                    return false;
                }
            }
        }
        // Fallback for pre-update worlds where meteor crater pedestal already stands
        if (level.getBlockState(pos.below()).is(Blocks.SOUL_SOIL)
                && level.getBlockState(pos.below(2)).is(Blocks.BASALT)) {
            registerCraterGateway(level, pos);
            return true;
        }
        return false;
    }

    /**
     * Opens the player-chosen single-slot Focus Tribute Window requested through Gizli Ateş Communion.
     */
    public static void openFocusTributePrompt(
            ServerLevel level,
            ServerPlayer player,
            BlockPos gatewayPos,
            String promptText
    ) {
        if (level == null || gatewayPos == null || player == null || !player.isAlive()) {
            return;
        }
        UUID uuid = player.getUUID();
        if (QUEUED_PLAYERS.contains(uuid) || isInvulnerable(player)) {
            return;
        }
        Long cooldownUntil = ARRIVAL_COOLDOWN_UNTIL.get(uuid);
        if (cooldownUntil != null && level.getGameTime() < cooldownUntil) {
            return;
        }

        boolean toPlanet9 = !DeadEarthEnvironmentManager.isDeadEarth(level);
        BlockPos immutablePos = gatewayPos.immutable();
        if (toPlanet9 && consumeDeathRecoveryGrace(uuid)) {
            // The death-recovery trip back costs nothing and demands nothing.
            ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                    com.secretfire.text.Tx.m("event.secretfire.death_recovery_used"), 8, 74, 20, false));
            playFocusRiftFlare(level, immutablePos, false);
            beginOrbitalTransit(level, player, immutablePos);
            return;
        }
        boolean canUseHealthFallback = !toPlanet9 && !FocusTributeValidator.hasAnyAcceptedTribute(player);
        ACTIVE_TRIBUTE_GATEWAYS.put(uuid, immutablePos);
        FireObserver.setRemoteCommunionActive(uuid, false);
        ServerPlayNetworking.send(player, new OpenFocusTributePayload(
                immutablePos,
                toPlanet9,
                canUseHealthFallback,
                promptText != null ? promptText : ""
        ));
    }

    /**
     * Server-validated execution of the player's item sacrifice or Planet 9 health-cost fallback.
     * Consumes only the exact inventory slot chosen by the player (never armor) and triggers GTA Sky-Cam transit.
     */
    public static void submitFocusTribute(
            ServerLevel level,
            ServerPlayer player,
            BlockPos gatewayPos,
            int mode,
            int inventorySlot,
            Identifier expectedItemId
    ) {
        if (level == null || player == null || gatewayPos == null || !player.isAlive()) {
            return;
        }
        UUID uuid = player.getUUID();
        if (QUEUED_PLAYERS.contains(uuid) || isInvulnerable(player)) {
            return;
        }
        Long cooldownUntil = ARRIVAL_COOLDOWN_UNTIL.get(uuid);
        if (cooldownUntil != null && level.getGameTime() < cooldownUntil) {
            return;
        }
        BlockPos authorized = ACTIVE_TRIBUTE_GATEWAYS.get(uuid);
        if (authorized == null || !authorized.equals(gatewayPos)) {
            return;
        }
        if (player.distanceToSqr(gatewayPos.getX() + 0.5, gatewayPos.getY() + 0.5, gatewayPos.getZ() + 0.5) > 196.0) {
            ACTIVE_TRIBUTE_GATEWAYS.remove(uuid);
            return;
        }

        boolean inDeadEarth = DeadEarthEnvironmentManager.isDeadEarth(level);
        if (mode == SubmitFocusTributePayload.MODE_ITEM_SACRIFICE) {
            if (inventorySlot < 0 || inventorySlot >= FocusTributeValidator.MAIN_INVENTORY_SLOTS) {
                return;
            }
            ItemStack chosen = player.getInventory().getItem(inventorySlot);
            if (chosen.isEmpty()) {
                return;
            }
            Identifier actualId = BuiltInRegistries.ITEM.getKey(chosen.getItem());
            if (!actualId.equals(expectedItemId)) {
                return;
            }
            if (!FocusTributeValidator.isAcceptedTribute(chosen)) {
                ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                        "⟦secretfire.world.t052⟧",
                        8, 66, 18, false
                ));
                level.playSound(null, gatewayPos.getX() + 0.5, gatewayPos.getY() + 0.8, gatewayPos.getZ() + 0.5,
                        SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.55f, 0.72f);
                return;
            }
            ACTIVE_TRIBUTE_GATEWAYS.remove(uuid);
            ItemStack paid = ItemStack.EMPTY;
            if (!player.isCreative()) {
                paid = chosen.copyWithCount(1);
                chosen.shrink(1);
                player.getInventory().setChanged();
            }
            playFocusRiftFlare(level, gatewayPos, false);
            beginOrbitalTransit(level, player, gatewayPos, paid);
            return;
        }

        if (mode == SubmitFocusTributePayload.MODE_HEALTH_SACRIFICE) {
            if (!inDeadEarth || FocusTributeValidator.hasAnyAcceptedTribute(player)) {
                return;
            }
            ACTIVE_TRIBUTE_GATEWAYS.remove(uuid);
            ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                    "⟦secretfire.world.t053⟧",
                    8, 76, 22, false
            ));
            player.setHealth(Math.min(player.getMaxHealth(), 1.0f));
            player.setTicksFrozen(Math.max(player.getTicksFrozen(), 100));
            player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 120, 1, false, true, true));
            player.addEffect(new MobEffectInstance(MobEffects.MINING_FATIGUE, 120, 0, false, true, true));
            playFocusRiftFlare(level, gatewayPos, true);
            beginOrbitalTransit(level, player, gatewayPos);
        }
    }

    private static void playFocusRiftFlare(ServerLevel level, BlockPos anchorPos, boolean healthCost) {
        double fx = anchorPos.getX() + 0.5;
        double fy = anchorPos.getY() + 0.9;
        double fz = anchorPos.getZ() + 0.5;
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, fx, fy, fz, 22, 0.35, 0.45, 0.35, 0.06);
        level.sendParticles(
                ColorParticleOption.create(SecretFireParticles.STAR_SPARK, healthCost ? 0xFF6B5A : 0xFFE082),
                fx, fy + 0.25, fz, 20, 0.38, 0.55, 0.38, 0.08
        );
        level.playSound(null, fx, fy, fz, SecretFireSounds.SANCTUARY_PULSE, SoundSource.BLOCKS, 0.85f, healthCost ? 0.78f : 1.04f);
        level.playSound(null, fx, fy, fz, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.75f, 0.92f);
        level.playSound(null, fx, fy, fz, SecretFireSounds.COSMIC_SWELL, SoundSource.BLOCKS, 0.70f, 0.96f);
    }

    public static void beginOrbitalTransit(ServerLevel sourceLevel, ServerPlayer player, BlockPos altarPos) {
        beginOrbitalTransit(sourceLevel, player, altarPos, ItemStack.EMPTY);
    }

    private static void beginOrbitalTransit(ServerLevel sourceLevel, ServerPlayer player, BlockPos altarPos, ItemStack tribute) {
        if (sourceLevel == null || player == null || altarPos == null || sourceLevel.getServer() == null) {
            return;
        }
        UUID uuid = player.getUUID();
        if (!QUEUED_PLAYERS.add(uuid)) {
            return;
        }
        boolean toPlanet9 = !DeadEarthEnvironmentManager.isDeadEarth(sourceLevel);
        long nowTick = sourceLevel.getServer().overworld().getGameTime();
        ACTIVE_TRANSIT_UNTIL.put(uuid, nowTick + TRANSIT_INVULN_TICKS);

        ServerPlayNetworking.send(player, new OrbitalTransitPayload(
                toPlanet9,
                player.getX(),
                player.getEyeY(),
                player.getZ(),
                player.getYRot()
        ));
        PENDING_TRANSITIONS.add(new PendingTransition(
                uuid,
                sourceLevel.dimension(),
                altarPos.immutable(),
                nowTick + ORBITAL_TELEPORT_DELAY_TICKS,
                tribute,
                false
        ));
    }

    public static boolean tryAwakenAscensionAltar(
            ServerLevel level,
            ServerPlayer player,
            BlockPos clickedPos,
            InteractionHand hand
    ) {
        return false;
    }

    public static void onWorldTick(ServerLevel level) {
        // Handled cleanly by timed orbital cross-dimension queue in processPendingTransitions.
    }

    /**
     * Executes deferred dimension teleports outside {@code END_LEVEL_TICK} once the GTA orbital camera
     * reaches deep space so chunks load silently behind the interplanetary glide.
     */
    public static void processPendingTransitions(MinecraftServer server) {
        if (server == null) {
            return;
        }
        long nowTick = server.overworld().getGameTime();
        if (pendingSkySealClosureTick > 0L && nowTick >= pendingSkySealClosureTick) {
            pendingSkySealClosureTick = -1L;
            WhisperSubtitlePayload sealMsg = new WhisperSubtitlePayload(
                    "⟦secretfire.world.t054⟧",
                    14, 92, 26, false
            );
            for (ServerPlayer sp : List.copyOf(server.getPlayerList().getPlayers())) {
                ServerPlayNetworking.send(sp, sealMsg);
                if (sp.level() instanceof ServerLevel sl) {
                    sl.playSound(null, sp.getX(), sp.getY() + 1.5, sp.getZ(),
                            SecretFireSounds.COSMIC_SWELL, SoundSource.PLAYERS, 0.58f, 0.96f);
                    sl.playSound(null, sp.getX(), sp.getY() + 1.2, sp.getZ(),
                            SecretFireSounds.COMPASS_PULSE, SoundSource.PLAYERS, 0.46f, 0.88f);
                }
            }
        }
        int count = PENDING_TRANSITIONS.size();
        for (int i = 0; i < count; i++) {
            PendingTransition pt = PENDING_TRANSITIONS.poll();
            if (pt == null) {
                break;
            }
            if (nowTick < pt.executeAtTick()) {
                long prewarmTick = pt.executeAtTick() - (ORBITAL_TELEPORT_DELAY_TICKS - ORBITAL_PREWARM_DELAY_TICKS);
                if (!pt.prewarmed() && nowTick >= prewarmTick) {
                    prewarmDestinationDimension(server, pt);
                    PENDING_TRANSITIONS.add(new PendingTransition(
                            pt.playerUuid(), pt.sourceDim(), pt.sourceAltar(), pt.executeAtTick(), pt.tribute(), true
                    ));
                } else {
                    PENDING_TRANSITIONS.add(pt);
                }
                continue;
            }
            QUEUED_PLAYERS.remove(pt.playerUuid());
            ServerPlayer player = server.getPlayerList().getPlayer(pt.playerUuid());
            ServerLevel sourceLevel = server.getLevel(pt.sourceDim());
            if (player != null && sourceLevel != null && player.isAlive() && player.level() == sourceLevel) {
                completeDimensionTransition(sourceLevel, player, pt.sourceAltar());
            } else if (player != null) {
                giveBack(player, pt.tribute());
                syncClientState(player, 0.0f);
            }
        }
    }

    private static void prewarmDestinationDimension(MinecraftServer server, PendingTransition pt) {
        if (!DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY.equals(pt.sourceDim())) {
            ServerLevel deadEarth = server.getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
            if (deadEarth != null) {
                DeadEarthEnvironmentManager.ensureMainHearthReady(deadEarth);
                ensureReturnAltarPlatform(deadEarth, pt.sourceAltar());
            }
        } else {
            ServerLevel overworld = server.overworld();
            ServerLevel deadEarth = server.getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
            BlockPos remembered = LAST_OVERWORLD_ALTAR.get(pt.playerUuid());
            if (remembered == null && deadEarth != null) {
                remembered = DeadEarthSavedData.get(deadEarth).getLastOverworldAltar().orElse(null);
            }
            if (overworld != null) {
                resolveSafeOverworldReturnPos(overworld, remembered);
            }
        }
    }

    private static void resetSessionIfInDimension(ServerPlayer player) {
        if (PLAYER_SESSIONS.remove(player.getUUID()) != null) {
            syncClientState(player, 0.0f);
        }
    }

    private static BlockPos findContainingColumn(ServerLevel level, Set<BlockPos> columns, ServerPlayer player) {
        if (columns == null || columns.isEmpty()) {
            return null;
        }
        for (BlockPos col : columns) {
            double dx = player.getX() - (col.getX() + 0.5);
            double dz = player.getZ() - (col.getZ() + 0.5);
            double dy = player.getY() - col.getY();
            if (dx * dx + dz * dz <= COLUMN_RADIUS * COLUMN_RADIUS && dy >= -0.5 && dy <= 18.0) {
                if (level.isLoaded(col) && level.getBlockState(col).is(SecretFireBlocks.ANCIENT_ALTAR)) {
                    return col;
                }
            }
        }
        return null;
    }

    public static void triggerInstantPhaseTransit(ServerPlayer player) {
        // Transitions are initiated via Gizli Ateş Communion and Focus Tribute confirmation.
    }

    private static void completeDimensionTransition(ServerLevel sourceLevel, ServerPlayer player, BlockPos sourceAltar) {
        MinecraftServer server = sourceLevel.getServer();
        boolean fromDeadEarth = DeadEarthEnvironmentManager.isDeadEarth(sourceLevel);

        if (!fromDeadEarth) {
            ServerLevel deadEarth = server.getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
            if (deadEarth == null) {
                syncClientState(player, 0.0f);
                return;
            }
            LAST_OVERWORLD_ALTAR.put(player.getUUID(), sourceAltar.immutable());
            DeadEarthSavedData.get(deadEarth).setLastOverworldAltar(sourceAltar.immutable());
            DeadEarthEnvironmentManager.ensureMainHearthReady(deadEarth);
            BlockPos landingAltar = ensureReturnAltarPlatform(deadEarth, sourceAltar);
            Vec3 landingPos = new Vec3(landingAltar.getX() + 2.5, landingAltar.getY(), landingAltar.getZ() + 0.5);

            ARRIVAL_COOLDOWN_UNTIL.put(player.getUUID(), deadEarth.getGameTime() + 90L);
            EmberShieldManager.forceResetPlayer(player);
            player.fallDistance = 0.0f;
            player.teleport(new TeleportTransition(
                    deadEarth,
                    landingPos,
                    Vec3.ZERO,
                    player.getYRot(),
                    0.0f,
                    TeleportTransition.PLACE_PORTAL_TICKET
            ));
            DeadEarthEnvironmentManager.reconcilePlayerGravity(player);

            SecretFireBridge.setVisitedDeadEarth(true);
            SecretFireMod.saveMemoryNow();

            syncClientState(player, 0.0f);
            DeadEarthEnvironmentManager.onPlayerArrivalInDeadEarth(player, deadEarth, landingPos);
            SecretFireProgressManager.unlock(player, "induction_shaft");
        } else {
            ServerLevel overworld = server.overworld();
            BlockPos remembered = LAST_OVERWORLD_ALTAR.get(player.getUUID());
            if (remembered == null) {
                remembered = DeadEarthSavedData.get(sourceLevel).getLastOverworldAltar().orElse(null);
            }
            Vec3 returnPos = resolveSafeOverworldReturnPos(overworld, remembered);

            ARRIVAL_COOLDOWN_UNTIL.put(player.getUUID(), overworld.getGameTime() + 90L);
            EmberShieldManager.forceResetPlayer(player);
            player.fallDistance = 0.0f;
            player.teleport(new TeleportTransition(
                    overworld,
                    returnPos,
                    Vec3.ZERO,
                    player.getYRot(),
                    0.0f,
                    TeleportTransition.PLACE_PORTAL_TICKET
            ));
            DeadEarthEnvironmentManager.reconcilePlayerGravity(player);
            if (DeadEarthSavedData.get(sourceLevel).isCalderaOpened() || SecretFireBridge.isMainHearthRekindled()) {
                SecretFireProgressManager.unlock(player, "awakened_hearth");
            }

            syncClientState(player, 0.0f);
        }
    }

    /**
     * Resolves a guaranteed safe above-ground Overworld return coordinate:
     * Force-loads the target chunk BEFORE querying {@code getHeight(...)} so unloaded Overworld chunks
     * never return {@code minY = -64} (which previously dropped returning players under the world).
     */
    private static Vec3 resolveSafeOverworldReturnPos(ServerLevel overworld, BlockPos rememberedAltar) {
        if (rememberedAltar != null) {
            overworld.getChunk(rememberedAltar.getX() >> 4, rememberedAltar.getZ() >> 4);
            int[][] offsets = {
                    {2, 0}, {-2, 0}, {0, 2}, {0, -2},
                    {2, 1}, {2, -1}, {-2, 1}, {-2, -1},
                    {1, 2}, {-1, 2}, {1, -2}, {-1, -2}
            };
            for (int[] off : offsets) {
                int cx = rememberedAltar.getX() + off[0];
                int cz = rememberedAltar.getZ() + off[1];
                overworld.getChunk(cx >> 4, cz >> 4);
                for (int dy = 0; dy <= 3; dy++) {
                    for (int sign : new int[]{1, -1}) {
                        int candidateY = rememberedAltar.getY() + dy * sign;
                        if (candidateY <= overworld.getMinY() + 4) {
                            continue;
                        }
                        BlockPos feet = new BlockPos(cx, candidateY, cz);
                        if (isSafeStandingSpot(overworld, feet)) {
                            return new Vec3(cx + 0.5, candidateY + 0.1, cz + 0.5);
                        }
                    }
                }
            }
            int surfaceY = queryLoadedSurfaceY(overworld, rememberedAltar.getX() + 2, rememberedAltar.getZ());
            return new Vec3(rememberedAltar.getX() + 2.5, surfaceY + 0.1, rememberedAltar.getZ() + 0.5);
        }

        BlockPos spawn = overworld.getRespawnData().pos();
        int sx = spawn.getX();
        int sz = spawn.getZ();
        int surfaceY = queryLoadedSurfaceY(overworld, sx, sz);
        return new Vec3(sx + 0.5, surfaceY + 0.1, sz + 0.5);
    }

    private static int queryLoadedSurfaceY(ServerLevel level, int x, int z) {
        // Force-load destination chunk so Heightmap is populated and never returns level.getMinY() (-64)
        var chunk = level.getChunk(x >> 4, z >> 4);
        int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (sy <= level.getMinY() + 1) {
            sy = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
        }
        if (sy <= level.getMinY() + 1) {
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            for (int y = level.getMaxY() - 2; y > level.getMinY() + 1; y--) {
                cursor.set(x, y, z);
                BlockState st = level.getBlockState(cursor);
                if (!st.isAir() && (hasCollision(level, cursor, st) || st.liquid())) {
                    sy = y + 1;
                    break;
                }
            }
        }
        if (sy <= level.getMinY() + 1) {
            sy = Math.max(64, level.getSeaLevel() + 1);
            BlockPos pad = new BlockPos(x, sy - 1, z);
            if (level.getBlockState(pad).isAir()) {
                level.setBlock(pad, Blocks.BASALT.defaultBlockState(), 2);
            }
        }
        // Ensure 2 blocks of breathable headroom at landing spot
        BlockPos feet = new BlockPos(x, sy, z);
        BlockPos head = feet.above();
        BlockState feetState = level.getBlockState(feet);
        if (hasCollision(level, feet, feetState) && feetState.getDestroySpeed(level, feet) >= 0.0f) {
            level.setBlock(feet, Blocks.AIR.defaultBlockState(), 2);
        }
        BlockState headState = level.getBlockState(head);
        if (hasCollision(level, head, headState) && headState.getDestroySpeed(level, head) >= 0.0f) {
            level.setBlock(head, Blocks.AIR.defaultBlockState(), 2);
        }
        return sy;
    }

    private static boolean hasCollision(ServerLevel level, BlockPos pos, BlockState state) {
        return !state.isAir() && !state.getCollisionShape(level, pos).isEmpty();
    }

    private static boolean isSafeStandingSpot(ServerLevel level, BlockPos feet) {
        BlockPos below = feet.below();
        BlockPos head = feet.above();
        BlockState belowState = level.getBlockState(below);
        BlockState feetState = level.getBlockState(feet);
        BlockState headState = level.getBlockState(head);
        return hasCollision(level, below, belowState)
                && !belowState.liquid()
                && !feetState.is(Blocks.SOUL_FIRE)
                && !hasCollision(level, feet, feetState)
                && !feetState.liquid()
                && !hasCollision(level, head, headState)
                && !headState.liquid();
    }

    /**
     * Builds or locates a weathered 7x7 basalt/blackstone ReturnAltarPlatform in Ölü Toprak
     * positioned 56..84 blocks outside (0,0) so it overlooks the region without overlapping the Ana Ocak arena.
     */
    private static BlockPos ensureReturnAltarPlatform(ServerLevel deadEarth, BlockPos overworldAltar) {
        double rawX = Mth.clamp(overworldAltar.getX() * 0.25, -84.0, 84.0);
        double rawZ = Mth.clamp(overworldAltar.getZ() * 0.25, -84.0, 84.0);
        double radial = Math.hypot(rawX, rawZ);
        int tx;
        int tz;
        if (radial < 56.0) {
            double ang = radial > 0.5 ? Math.atan2(rawZ, rawX) : 0.785398;
            tx = Mth.floor(Math.cos(ang) * 62.0);
            tz = Mth.floor(Math.sin(ang) * 62.0);
        } else {
            tx = Mth.floor(rawX);
            tz = Mth.floor(rawZ);
        }

        // Force-load destination chunk before reading heightmap
        deadEarth.getChunk(tx >> 4, tz >> 4);
        int surfY = Mth.clamp(
                deadEarth.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, tx, tz),
                36,
                128
        );
        BlockPos center = new BlockPos(tx, surfY, tz);

        // If already built, ensure the landing shelter & heat source are intact and reuse
        if (deadEarth.getBlockState(center).is(SecretFireBlocks.ANCIENT_ALTAR)) {
            registerColumn(deadEarth.dimension(), center);
            ensureLandingShelterAndCache(deadEarth, center);
            return center;
        }

        // Carve headroom & lay weathered basalt/blackstone landing terrace + west shelter apron
        for (int dx = -5; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                int cheb = Math.max(Math.abs(dx), Math.abs(dz));
                if (dx >= -3 && cheb == 3 && Math.abs(dx) == 3 && Math.abs(dz) == 3) {
                    continue; // Octagonal stone corner trim on east side
                }
                if (dx < -3 && Math.abs(dz) == 3) {
                    continue;
                }
                BlockPos floorPos = new BlockPos(tx + dx, surfY - 1, tz + dz);
                BlockState floorBlock = cheb <= 1
                        ? Blocks.OBSIDIAN.defaultBlockState()
                        : (dx <= -2 ? SecretFireBlocks.BASALT_ALLOY_BRICKS.defaultBlockState()
                                : ((dx + dz) % 2 == 0 ? Blocks.SMOOTH_BASALT.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState()));
                deadEarth.setBlock(floorPos, floorBlock, 2);

                // Solidify underside foundation against cliffs
                for (int sub = 2; sub <= 5; sub++) {
                    BlockPos under = new BlockPos(tx + dx, surfY - sub, tz + dz);
                    if (deadEarth.getBlockState(under).isAir()) {
                        deadEarth.setBlock(under, Blocks.BASALT.defaultBlockState(), 2);
                    }
                }
                // Clear 6 blocks of headroom
                for (int up = 0; up <= 5; up++) {
                    BlockPos airPos = new BlockPos(tx + dx, surfY + up, tz + dz);
                    if (!deadEarth.getBlockState(airPos).isAir()) {
                        deadEarth.setBlock(airPos, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }

        // Place awakened Return Altar + warm landmarks and sheltered supply alcove
        deadEarth.setBlock(center, SecretFireBlocks.ANCIENT_ALTAR.defaultBlockState().setValue(AncientAltarBlock.LIT, true), 2);
        if (deadEarth.getBlockEntity(center) instanceof AncientAltarBlockEntity altarBe) {
            altarBe.setAscensionColumn(true);
        }
        BlockPos torchPostA = center.offset(2, 0, -2);
        deadEarth.setBlock(torchPostA, Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), 2);
        deadEarth.setBlock(torchPostA.above(), Blocks.SOUL_TORCH.defaultBlockState(), 2);
        BlockPos torchPostB = center.offset(2, 0, 2);
        deadEarth.setBlock(torchPostB, Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), 2);
        deadEarth.setBlock(torchPostB.above(), Blocks.SOUL_TORCH.defaultBlockState(), 2);
        ensureLandingShelterAndCache(deadEarth, center);
        registerColumn(deadEarth.dimension(), center);
        return center;
    }

    private static void ensureLandingShelterAndCache(ServerLevel deadEarth, BlockPos center) {
        BlockPos heaterPos = center.offset(-3, 0, -1);
        BlockPos hearthPos = center.offset(-4, 0, 0);
        BlockPos chestPos = center.offset(-3, 0, 1);

        // Build compact 3-wall stone windbreak & roof canopy if missing
        if (!deadEarth.getBlockState(center.offset(-5, 0, 0)).is(SecretFireBlocks.BASALT_ALLOY_BRICKS)) {
            BlockState bricks = SecretFireBlocks.BASALT_ALLOY_BRICKS.defaultBlockState();
            BlockState pillar = SecretFireBlocks.CHISELED_CRYO_MONOLITH.defaultBlockState();
            BlockState smooth = Blocks.SMOOTH_BASALT.defaultBlockState();
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 2; dy++) {
                    deadEarth.setBlock(center.offset(-5, dy, dz), Math.abs(dz) == 2 ? pillar : bricks, 2);
                }
            }
            for (int dx = -4; dx <= -2; dx++) {
                for (int dy = 0; dy <= 2; dy++) {
                    if (dx == -2 && dy < 2) {
                        continue; // Open sides near front posts
                    }
                    deadEarth.setBlock(center.offset(dx, dy, -2), dx == -2 ? pillar : bricks, 2);
                    deadEarth.setBlock(center.offset(dx, dy, 2), dx == -2 ? pillar : bricks, 2);
                }
            }
            deadEarth.setBlock(center.offset(-2, 0, -2), pillar, 2);
            deadEarth.setBlock(center.offset(-2, 1, -2), pillar, 2);
            deadEarth.setBlock(center.offset(-2, 0, 2), pillar, 2);
            deadEarth.setBlock(center.offset(-2, 1, 2), pillar, 2);
            for (int dx = -5; dx <= -2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    deadEarth.setBlock(center.offset(dx, 3, dz), (dx == -2 || Math.abs(dz) == 2) ? smooth : bricks, 2);
                }
            }
            deadEarth.setBlock(center.offset(-4, 2, 0), SecretFireBlocks.THERMONITE_BEACON_LAMP.defaultBlockState(), 2);
        }

        // Active Field Heater + permanent sheltered Soul Campfire hearth
        if (!deadEarth.getBlockState(heaterPos).is(SecretFireBlocks.FIELD_HEATER)) {
            deadEarth.setBlock(heaterPos, SecretFireBlocks.FIELD_HEATER.defaultBlockState()
                    .setValue(FieldHeaterBlock.LIT, true)
                    .setValue(FieldHeaterBlock.FUEL, 4), 2);
            deadEarth.scheduleTick(heaterPos, SecretFireBlocks.FIELD_HEATER, FieldHeaterBlock.TICKS_PER_FUEL_SHARD);
        }
        if (!deadEarth.getBlockState(hearthPos).is(Blocks.SOUL_CAMPFIRE)) {
            deadEarth.setBlock(hearthPos.below(), Blocks.SOUL_SOIL.defaultBlockState(), 2);
            deadEarth.setBlock(hearthPos, Blocks.SOUL_CAMPFIRE.defaultBlockState()
                    .setValue(CampfireBlock.LIT, true)
                    .setValue(CampfireBlock.FACING, Direction.EAST), 2);
        }
        // Starter Logistics Chest with charged lantern / spare heat capsule, field note, and soul torches
        if (!deadEarth.getBlockState(chestPos).is(Blocks.CHEST)) {
            deadEarth.setBlock(chestPos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.EAST), 2);
            if (deadEarth.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
                ItemStack chargedLantern = new ItemStack(SecretFireItems.EMBER_LANTERN);
                EmberLanternItem.setCharge(chargedLantern, EmberLanternItem.MAX_CHARGE);
                chargedLantern.set(DataComponents.CUSTOM_MODEL_DATA,
                        new CustomModelData(List.of((float) EmberLanternItem.MAX_CHARGE), List.of(), List.of(), List.of()));
                chest.setItem(1, chargedLantern);
                chest.setItem(3, new ItemStack(SecretFireItems.THERMAL_STABILIZER));
                chest.setItem(5, createLandingFieldNoteBook());
                chest.setItem(10, new ItemStack(Items.SOUL_TORCH, 8));
                chest.setItem(12, new ItemStack(SecretFireItems.METHANE_SHARD, 4));
                chest.setItem(14, new ItemStack(SecretFireItems.CHEMICAL_HEAT_PACK, 2));
                chest.setChanged();
            }
        }
    }

    private static ItemStack createLandingFieldNoteBook() {
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        List<Filterable<Component>> pages = List.of(
                Filterable.passThrough(com.secretfire.text.Tx.c(
                        "⟦secretfire.world.t055⟧"
                                + "⟦secretfire.world.t056⟧"
                                + "⟦secretfire.world.t057⟧"
                )),
                Filterable.passThrough(com.secretfire.text.Tx.c(
                        "⟦secretfire.world.t058⟧"
                                + "⟦secretfire.world.t059⟧"
                                + "⟦secretfire.world.t060⟧"
                                + "⟦secretfire.world.t061⟧"
                                + "⟦secretfire.world.t062⟧"
                ))
        );
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                // Written book title and author are plain strings; the translatable name goes on CUSTOM_NAME below.
                Filterable.passThrough("Planet 9 Field Note"),
                "Secret Fire",
                0,
                pages,
                true
        ));
        book.set(DataComponents.CUSTOM_NAME,
                com.secretfire.text.Tx.c("⟦secretfire.world.t063⟧").withStyle(s -> s.withItalic(false)));
        return book;
    }

    private static boolean isAscensionUnlockedSafe() {
        try {
            return SecretFireBridge.isAscensionUnlocked();
        } catch (UnsatisfiedLinkError ignored) {
            return false;
        }
    }

    private static int getRekindledCountSafe() {
        try {
            return SecretFireBridge.getRekindledAltarCount();
        } catch (UnsatisfiedLinkError ignored) {
            return 0;
        }
    }

    private static boolean isMainHearthRekindledSafe() {
        try {
            return SecretFireBridge.isMainHearthRekindled();
        } catch (UnsatisfiedLinkError ignored) {
            return false;
        }
    }

    public static void syncClientState(ServerPlayer player, float veilAlpha) {
        boolean rekindled = isMainHearthRekindledSafe();
        ServerPlayNetworking.send(player, new AscensionStatePayload(veilAlpha, rekindled));
    }

    public static void broadcastMainHearthRekindled(MinecraftServer server) {
        if (server == null) {
            return;
        }
        pendingSkySealClosureTick = server.overworld().getGameTime() + 118L;
        AscensionStatePayload payload = new AscensionStatePayload(0.0f, true);
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(sp, payload);
        }
    }
}
