package com.secretfire.world;

import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.nativebridge.SecretFireBridge.ModCommand;
import com.secretfire.network.TrialVisualPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Observes Soul Fire blocks, offerings, trial enemies, and blessed players, forwarding raw state to Rust.
 */
public final class FireObserver {
    private static final int FIRE_SCAN_RADIUS = 12;
    private static final int NOISE_RADIUS = 8;
    private static final int ORE_SCAN_RADIUS = 64;
    private static final int STRUCTURE_SCAN_RADIUS_CHUNKS = 48;
    private static final long REDSTONE_CHECK_INTERVAL_TICKS = 40L;
    private static final long DIVINATION_CACHE_TTL_TICKS = 600L;
    private static final int DIVINATION_CACHE_MAX_ENTRIES = 256;

    private static final Map<ResourceKey<Level>, Set<BlockPos>> ACTIVE_FIRES = new HashMap<>();
    private static final Set<UUID> ACTIVE_REMOTE_COMMUNIONS = ConcurrentHashMap.newKeySet();
    private static final Map<DivinationCacheKey, CachedDivinationResult> DIVINATION_CACHE = new ConcurrentHashMap<>();
    private static final Predicate<BlockState> IS_SOUL_FIRE = s -> s.is(Blocks.SOUL_FIRE);
    private static final ArrayList<ServerPlayer> PLAYER_SCRATCH = new ArrayList<>(16);
    private static final BlockPos.MutableBlockPos REDSTONE_CURSOR = new BlockPos.MutableBlockPos();
    private static final Map<UUID, String> UUID_STR_CACHE = new ConcurrentHashMap<>();
    private final Set<Integer> recentlyProcessedItems = new HashSet<>();
    private final Map<BlockPos, NoiseCache> redstoneNoiseCache = new HashMap<>();
    private final Map<BlockPos, MobCountCache> mobCountCache = new HashMap<>();

    private enum DivinationKind {
        ANCIENT_CITY,
        STRONGHOLD,
        VALUABLE_ORE
    }

    private record DivinationCacheKey(
            ResourceKey<Level> dimension,
            int cellX,
            int cellY,
            int cellZ,
            DivinationKind kind
    ) {}

    private record CachedDivinationResult(long expiresAtTick, BlockPos targetPos) {}

    private record NoiseCache(long tick, boolean noisy) {
    }

    private record MobCountCache(long tick, int nearbyMobs, int trialEnemies) {
    }

    public static void clearPlayer(UUID playerUuid) {
        if (playerUuid != null) {
            ACTIVE_REMOTE_COMMUNIONS.remove(playerUuid);
        }
    }

    public void clearAll() {
        PLAYER_SCRATCH.clear();
        ACTIVE_FIRES.clear();
        ACTIVE_REMOTE_COMMUNIONS.clear();
        DIVINATION_CACHE.clear();
        recentlyProcessedItems.clear();
        redstoneNoiseCache.clear();
        mobCountCache.clear();
        UUID_STR_CACHE.clear();
    }

    private static String cachedUuidString(UUID uuid) {
        if (UUID_STR_CACHE.size() > 64) {
            UUID_STR_CACHE.clear();
        }
        return UUID_STR_CACHE.computeIfAbsent(uuid, UUID::toString);
    }

    public static void setRemoteCommunionActive(UUID playerUuid, boolean active) {
        if (playerUuid == null) {
            return;
        }
        if (active) {
            ACTIVE_REMOTE_COMMUNIONS.add(playerUuid);
        } else {
            ACTIVE_REMOTE_COMMUNIONS.remove(playerUuid);
        }
    }

    public void onWorldTick(ServerLevel level) {
        long dimHash = level.dimension().identifier().toString().hashCode();
        long worldTime = level.getGameTime();
        boolean isStormy = level.isRaining() || level.isThundering();

        CosmicEffectsManager.tick(level);
        EmberShieldManager.tick(level);
        EmberLanternLightManager.tick(level);
        VowAbilityManager.tick(level);

        List<ServerPlayer> rawPlayers = level.players();
        PLAYER_SCRATCH.clear();
        for (int i = 0; i < rawPlayers.size(); i++) {
            PLAYER_SCRATCH.add(rawPlayers.get(i));
        }

        // Per-tick Grace update for any blessed players in this dimension
        for (int i = 0; i < PLAYER_SCRATCH.size(); i++) {
            ServerPlayer player = PLAYER_SCRATCH.get(i);
            String playerUuidStr = cachedUuidString(player.getUUID());
            String graceJson = SecretFireBridge.onPlayerGraceTick(
                    playerUuidStr,
                    worldTime,
                    player.getX(),
                    player.getY(),
                    player.getZ()
            );
            List<ModCommand> graceCmds = SecretFireBridge.parseCommands(graceJson);
            if (!graceCmds.isEmpty()) {
                CommandExecutor.executeAll(level, graceCmds);
            }
        }

        Set<BlockPos> fires = ACTIVE_FIRES.computeIfAbsent(level.dimension(), k -> new HashSet<>());
        BlockPos activeTrialAltar = null;

        if (worldTime % 4 == 0) {
            for (int i = 0; i < PLAYER_SCRATCH.size(); i++) {
                ServerPlayer player = PLAYER_SCRATCH.get(i);
                scanNearbySoulFires(
                        level,
                        Mth.floor(player.getX()),
                        Mth.floor(player.getY()),
                        Mth.floor(player.getZ()),
                        fires
                );
            }
        }

        Iterator<BlockPos> it = fires.iterator();
        while (it.hasNext()) {
            BlockPos firePos = it.next();
            if (!level.isLoaded(firePos) || !level.getBlockState(firePos).is(Blocks.SOUL_FIRE)) {
                if (level.isLoaded(firePos)) {
                    SecretFireProtection.onTrackedSoulFireVanished(level, firePos);
                    CommandExecutor.discardWhispersAt(level, firePos);
                } else if (CommandExecutor.isOpenTrial(firePos)) {
                    int trialEnemiesAlive = CommandExecutor.trialEnemiesAlive(firePos, 0);
                    String tickJson = SecretFireBridge.onFireTick(
                            dimHash,
                            firePos.getX(),
                            firePos.getY(),
                            firePos.getZ(),
                            worldTime,
                            isStormy,
                            false,
                            0,
                            false,
                            "",
                            "",
                            firePos.getX() + 0.5,
                            firePos.getY(),
                            firePos.getZ() + 0.5,
                            trialEnemiesAlive,
                            999.0
                    );
                    CommandExecutor.executeAll(level, SecretFireBridge.parseCommands(tickJson));
                    CommandExecutor.discardWhispersAt(level, firePos);
                    if (CommandExecutor.isOpenTrial(firePos)) {
                        CommandExecutor.forceCloseUnloadedTrial(level, firePos);
                    }
                }
                redstoneNoiseCache.remove(firePos);
                mobCountCache.remove(firePos);
                CosmicEffectsManager.clearAt(level, firePos);
                it.remove();
                continue;
            }

            if (worldTime % 20 == 0) {
                CosmicEffectsManager.syncFireToClients(level, firePos, true);
            }

            ServerPlayer nearestPlayer12 = findNearestPlayer(level, firePos, 12.0);
            ServerPlayer nearestPlayerAny = nearestPlayer12 != null ? nearestPlayer12 : findNearestPlayer(level, firePos, 64.0);
            boolean playerNearby = nearestPlayer12 != null;

            ServerPlayer activePlayer = nearestPlayer12 != null ? nearestPlayer12 : nearestPlayerAny;
            String nearestUuid = activePlayer != null ? cachedUuidString(activePlayer.getUUID()) : "";
            String nearestName = activePlayer != null ? activePlayer.getName().getString() : "";
            double px = activePlayer != null ? activePlayer.getX() : firePos.getX() + 0.5;
            double py = activePlayer != null ? activePlayer.getY() : firePos.getY();
            double pz = activePlayer != null ? activePlayer.getZ() : firePos.getZ() + 0.5;

            double trialPlayerDist = activePlayer != null
                    ? Math.sqrt(activePlayer.distanceToSqr(firePos.getX() + 0.5, firePos.getY() + 0.5, firePos.getZ() + 0.5))
                    : 999.0;

            boolean redstoneNoise = isRedstoneNoisyCached(level, firePos, worldTime);
            MobCountCache mobCounts = getCachedMobCounts(level, firePos, worldTime);
            int nearbyMobs = mobCounts.nearbyMobs();
            int trialEnemiesAlive = CommandExecutor.trialEnemiesAlive(firePos, mobCounts.trialEnemies());
            if (trialEnemiesAlive > 0 && activeTrialAltar == null) {
                activeTrialAltar = firePos;
            }

            if (((worldTime + firePos.asLong()) & 1L) == 0L) {
                AABB fireBox = new AABB(firePos).inflate(0.35);
                List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, fireBox);
                for (ItemEntity itemEntity : items) {
                    if (!itemEntity.isAlive() || recentlyProcessedItems.contains(itemEntity.getId())) {
                        continue;
                    }
                    String itemId = BuiltInRegistries.ITEM.getKey(itemEntity.getItem().getItem()).toString();
                    ServerPlayer thrower = resolveThrower(itemEntity, activePlayer);
                    String throwerUuid = thrower != null ? thrower.getUUID().toString() : "";
                    String throwerName = thrower != null ? thrower.getName().getString() : "";
                    double tpx = thrower != null ? thrower.getX() : px;
                    double tpz = thrower != null ? thrower.getZ() : pz;

                    BlockPos targetPos = resolveDivinationTarget(level, firePos, itemId);
                    boolean hasTarget = targetPos != null;
                    double tdx = hasTarget ? (targetPos.getX() - firePos.getX()) : 0.0;
                    double tdy = hasTarget ? (targetPos.getY() - firePos.getY()) : 0.0;
                    double tdz = hasTarget ? (targetPos.getZ() - firePos.getZ()) : 0.0;

                    String json = SecretFireBridge.onItemThrownInFire(
                            dimHash,
                            firePos.getX(),
                            firePos.getY(),
                            firePos.getZ(),
                            itemEntity.getId(),
                            itemId,
                            throwerUuid,
                            throwerName,
                            worldTime,
                            isStormy,
                            redstoneNoise,
                            nearbyMobs,
                            hasTarget,
                            tdx,
                            tdy,
                            tdz,
                            tpx,
                            tpz
                    );
                    List<ModCommand> cmds = SecretFireBridge.parseCommands(json);
                    if (!cmds.isEmpty()) {
                        recentlyProcessedItems.add(itemEntity.getId());
                        CommandExecutor.executeAll(level, cmds);
                    }
                }
            }

            String tickJson = SecretFireBridge.onFireTick(
                    dimHash,
                    firePos.getX(),
                    firePos.getY(),
                    firePos.getZ(),
                    worldTime,
                    isStormy,
                    redstoneNoise,
                    nearbyMobs,
                    playerNearby,
                    nearestUuid,
                    nearestName,
                    px,
                    py,
                    pz,
                    trialEnemiesAlive,
                    trialPlayerDist
            );
            CommandExecutor.executeAll(level, SecretFireBridge.parseCommands(tickJson));
        }

        if (worldTime % 10 == 0 && !PLAYER_SCRATCH.isEmpty()) {
            for (int i = 0; i < PLAYER_SCRATCH.size(); i++) {
                ServerPlayer player = PLAYER_SCRATCH.get(i);
                boolean hasGrace = SecretFireBridge.hasWhiteFlameGrace(player.getUUID().toString(), worldTime);
                boolean inTrial = activeTrialAltar != null
                        && player.distanceToSqr(activeTrialAltar.getX() + 0.5, activeTrialAltar.getY() + 0.5, activeTrialAltar.getZ() + 0.5) <= 34.0 * 34.0;
                BlockPos syncAltar = inTrial ? activeTrialAltar : BlockPos.ZERO;
                ServerPlayNetworking.send(player, new TrialVisualPayload(inTrial, hasGrace, syncAltar));
            }
        }

        if (worldTime % 200 == 0) {
            recentlyProcessedItems.clear();
        }
    }

    private static BlockPos resolveDivinationTarget(ServerLevel level, BlockPos firePos, String itemId) {
        return switch (itemId) {
            case "minecraft:amethyst_shard" ->
                    getCachedStructure(
                            level,
                            firePos,
                            DivinationKind.ANCIENT_CITY,
                            /*? if >= 26.3 {*/ StructureTags.ON_ANCIENT_CITY_MAPS /*?} else {*/ /*null*/ /*?}*/
                    );
            case "minecraft:ender_pearl" ->
                    getCachedStructure(level, firePos, DivinationKind.STRONGHOLD, StructureTags.EYE_OF_ENDER_LOCATED);
            case "minecraft:lapis_lazuli" ->
                    getCachedValuableOre(level, firePos);
            default -> null;
        };
    }

    private static BlockPos getCachedStructure(
            ServerLevel level,
            BlockPos origin,
            DivinationKind kind,
            TagKey<Structure> tag
    ) {
        long now = level.getGameTime();
        DivinationCacheKey key = new DivinationCacheKey(
                level.dimension(),
                origin.getX() >> 6,
                0,
                origin.getZ() >> 6,
                kind
        );
        CachedDivinationResult cached = DIVINATION_CACHE.get(key);
        if (cached != null && now < cached.expiresAtTick()) {
            return cached.targetPos();
        }
        pruneDivinationCacheIfNeeded(now);
        BlockPos found = (tag != null)
                ? level.findNearestMapStructure(tag, origin, STRUCTURE_SCAN_RADIUS_CHUNKS, false)
                : findNearestAncientCity(level, origin, STRUCTURE_SCAN_RADIUS_CHUNKS);
        BlockPos immutable = found != null ? found.immutable() : null;
        DIVINATION_CACHE.put(key, new CachedDivinationResult(now + DIVINATION_CACHE_TTL_TICKS, immutable));
        return immutable;
    }

    public static BlockPos findNearestAncientCity(ServerLevel level, BlockPos origin, int radiusChunks) {
        /*? if >= 26.3 {*/
        return level.findNearestMapStructure(StructureTags.ON_ANCIENT_CITY_MAPS, origin, radiusChunks, false);
        /*?} else {*/
        /*return level.registryAccess()
                .lookupOrThrow(net.minecraft.core.registries.Registries.STRUCTURE)
                .get(net.minecraft.world.level.levelgen.structure.BuiltinStructures.ANCIENT_CITY)
                .map(holder -> level.getChunkSource().getGenerator().findNearestMapStructure(
                        level, net.minecraft.core.HolderSet.direct(holder), origin, radiusChunks, false))
                .map(com.mojang.datafixers.util.Pair::getFirst)
                .orElse(null);*/
        /*?}*/
    }

    private static BlockPos getCachedValuableOre(ServerLevel level, BlockPos origin) {
        long now = level.getGameTime();
        DivinationCacheKey key = new DivinationCacheKey(
                level.dimension(),
                origin.getX() >> 6,
                origin.getY() >> 4,
                origin.getZ() >> 6,
                DivinationKind.VALUABLE_ORE
        );
        CachedDivinationResult cached = DIVINATION_CACHE.get(key);
        if (cached != null && now < cached.expiresAtTick()) {
            BlockPos cachedPos = cached.targetPos();
            if (cachedPos == null || !level.isLoaded(cachedPos) || isDivinableOre(level.getBlockState(cachedPos))) {
                return cachedPos;
            }
        }
        pruneDivinationCacheIfNeeded(now);
        BlockPos found = findNearestValuableOre(level, origin, ORE_SCAN_RADIUS);
        BlockPos immutable = found != null ? found.immutable() : null;
        DIVINATION_CACHE.put(key, new CachedDivinationResult(now + DIVINATION_CACHE_TTL_TICKS, immutable));
        return immutable;
    }

    private static void pruneDivinationCacheIfNeeded(long now) {
        if (DIVINATION_CACHE.size() < DIVINATION_CACHE_MAX_ENTRIES) {
            return;
        }
        DIVINATION_CACHE.entrySet().removeIf(entry -> now >= entry.getValue().expiresAtTick());
        if (DIVINATION_CACHE.size() >= DIVINATION_CACHE_MAX_ENTRIES) {
            DIVINATION_CACHE.clear();
        }
    }

    /**
     * Immediately registers a newly created crater Secret Fire and broadcasts its active state
     * so distant players see the 3D Secret Flame at full view distance.
     */
    public static void registerCraterFire(ServerLevel level, BlockPos firePos) {
        if (level == null || firePos == null || !level.isLoaded(firePos) || !level.getBlockState(firePos).is(Blocks.SOUL_FIRE)) {
            return;
        }
        ACTIVE_FIRES.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(firePos.immutable());
        CosmicEffectsManager.syncFireToClients(level, firePos, true);
    }

    public static boolean isRemoteCommunionActive(UUID playerUuid) {
        return playerUuid != null && ACTIVE_REMOTE_COMMUNIONS.contains(playerUuid);
    }

    public static boolean isValidCommunionFire(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || !level.isLoaded(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.is(Blocks.SOUL_FIRE)) {
            return true;
        }
        if (state.is(SecretFireBlocks.ANCIENT_ALTAR)) {
            return state.hasProperty(AncientAltarBlock.LIT) && state.getValue(AncientAltarBlock.LIT);
        }
        return false;
    }

    public static void igniteAltar(ServerLevel level, ServerPlayer player, BlockPos firePos, boolean usedCoal) {
        if (!level.isLoaded(firePos) || !isValidCommunionFire(level, firePos)) {
            return;
        }
        if (level.getBlockState(firePos).is(Blocks.SOUL_FIRE)) {
            ACTIVE_FIRES.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(firePos.immutable());
            CosmicEffectsManager.syncFireToClients(level, firePos, true);
        }

        long dimHash = level.dimension().identifier().toString().hashCode();
        String json = SecretFireBridge.onAltarIgnited(
                dimHash,
                firePos.getX(),
                firePos.getY(),
                firePos.getZ(),
                player.getUUID().toString(),
                player.getName().getString(),
                usedCoal,
                level.getGameTime()
        );
        List<ModCommand> cmds = SecretFireBridge.parseCommands(json);
        if (!cmds.isEmpty()) {
            CommandExecutor.executeAll(level, cmds);
        }
    }

    public static void handleRightClickSoulFire(ServerLevel level, ServerPlayer player, BlockPos firePos) {
        handleRightClickSecretFire(level, player, firePos);
    }

    public static void handleRightClickSecretFire(ServerLevel level, ServerPlayer player, BlockPos firePos) {
        if (!isValidCommunionFire(level, firePos)) {
            return;
        }
        long dimHash = level.dimension().identifier().toString().hashCode();
        var main = player.getMainHandItem();
        var off = player.getOffhandItem();
        boolean holdingRelayOrEmblem = main.is(com.secretfire.block.SecretFireBlocks.INSCRIBED_TABLET_ITEM)
                || off.is(com.secretfire.block.SecretFireBlocks.INSCRIBED_TABLET_ITEM)
                || main.is(SecretFireItems.SEAL_EMBLEM)
                || off.is(SecretFireItems.SEAL_EMBLEM);
        if (holdingRelayOrEmblem) {
            double fx = firePos.getX() + 0.5;
            double fy = firePos.getY() + 0.45;
            double fz = firePos.getZ() + 0.5;
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.SMOKE, fx, fy, fz, 10, 0.16, 0.22, 0.16, 0.015);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.ASH, fx, fy + 0.1, fz, 8, 0.20, 0.25, 0.20, 0.01);
            level.playSound(null, fx, fy, fz, com.secretfire.sound.SecretFireSounds.EMBER_WHISPER,
                    net.minecraft.sounds.SoundSource.BLOCKS, 0.36f, 0.86f);
            ServerPlayNetworking.send(player, new com.secretfire.network.WhisperSubtitlePayload("...", 6, 44, 16, false));
            return;
        }
        boolean holdingChargeableLantern =
                (main.is(SecretFireItems.EMBER_LANTERN) && EmberLanternItem.getCharge(main) < EmberLanternItem.MAX_CHARGE)
                || (off.is(SecretFireItems.EMBER_LANTERN) && EmberLanternItem.getCharge(off) < EmberLanternItem.MAX_CHARGE);
        float maxHealth = Math.max(1.0f, player.getMaxHealth());
        float healthRatio = Math.max(0.0f, Math.min(1.0f, player.getHealth() / maxHealth));
        ItemStack carriedLantern = EmberLanternItem.findHeldOrCarriedLantern(player, false);
        int lanternCharge = carriedLantern.isEmpty() ? -1 : EmberLanternItem.getCharge(carriedLantern);
        boolean isNight = level.isDarkOutside();
        boolean isRaining = level.isRaining() || level.isThundering();
        boolean tyrantDefeated = hasDefeatedTyrant(level, player);

        String json = holdingChargeableLantern
                ? SecretFireBridge.onLanternFillAtFire(
                        dimHash,
                        firePos.getX(),
                        firePos.getY(),
                        firePos.getZ(),
                        player.getUUID().toString(),
                        player.getName().getString(),
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        level.getGameTime()
                )
                : SecretFireBridge.onRightClickFire(
                        dimHash,
                        firePos.getX(),
                        firePos.getY(),
                        firePos.getZ(),
                        player.getUUID().toString(),
                        player.getName().getString(),
                        level.getGameTime(),
                        healthRatio,
                        lanternCharge,
                        isNight,
                        isRaining,
                        tyrantDefeated
                );
        List<ModCommand> cmds = SecretFireBridge.parseCommands(json);
        if (!cmds.isEmpty()) {
            CommandExecutor.executeAll(level, cmds);
        }
    }

    public static void handleCommunionQuery(
            ServerLevel level,
            ServerPlayer player,
            BlockPos firePos,
            String question,
            boolean remote
    ) {
        if (question == null || question.isBlank()) {
            return;
        }
        if (remote) {
            if (!ACTIVE_REMOTE_COMMUNIONS.contains(player.getUUID())) {
                return;
            }
        } else {
            if (!isValidCommunionFire(level, firePos)) {
                return;
            }
            if (player.distanceToSqr(firePos.getX() + 0.5, firePos.getY() + 0.5, firePos.getZ() + 0.5) > 10.5 * 10.5) {
                return;
            }
        }

        BlockPos scanOrigin = remote ? player.blockPosition() : firePos;
        boolean needsScan = needsDivinationScan(question);
        BlockPos cityPos = needsScan
                ? getCachedStructure(
                        level,
                        scanOrigin,
                        DivinationKind.ANCIENT_CITY,
                        /*? if >= 26.3 {*/ StructureTags.ON_ANCIENT_CITY_MAPS /*?} else {*/ /*null*/ /*?}*/
                )
                : null;
        BlockPos strongholdPos = needsScan
                ? getCachedStructure(level, scanOrigin, DivinationKind.STRONGHOLD, StructureTags.EYE_OF_ENDER_LOCATED)
                : null;
        BlockPos orePos = needsScan
                ? getCachedValuableOre(level, scanOrigin)
                : null;

        float maxHealth = Math.max(1.0f, player.getMaxHealth());
        float healthRatio = Math.max(0.0f, Math.min(1.0f, player.getHealth() / maxHealth));
        boolean isRaining = level.isRaining() || level.isThundering();
        boolean isNight = level.isDarkOutside();
        int lanternState = EmberLanternItem.resolveLanternState(player);
        // The Eldur finale can only start in person at the fire, with a Yarık Mührü on hand.
        SecretFireBridge.setPlayerHoldsRiftSeal(
                player.getUUID().toString(),
                !remote && carriesRiftSeal(player)
        );
        String playerUuid = player.getUUID().toString();
        int bondScore = SecretFireBridge.getBondScore(playerUuid);

        long dimHash = level.dimension().identifier().toString().hashCode();
        String json = SecretFireBridge.onCommunionQuery(
                dimHash,
                scanOrigin.getX(),
                scanOrigin.getY(),
                scanOrigin.getZ(),
                playerUuid,
                player.getName().getString(),
                player.getHealth(),
                player.getMaxHealth(),
                healthRatio,
                isRaining,
                isNight,
                lanternState,
                remote,
                bondScore,
                level.getGameTime(),
                question.trim(),
                cityPos != null,
                cityPos != null ? cityPos.getX() - scanOrigin.getX() : 0.0,
                cityPos != null ? cityPos.getY() - scanOrigin.getY() : 0.0,
                cityPos != null ? cityPos.getZ() - scanOrigin.getZ() : 0.0,
                strongholdPos != null,
                strongholdPos != null ? strongholdPos.getX() - scanOrigin.getX() : 0.0,
                strongholdPos != null ? strongholdPos.getY() - scanOrigin.getY() : 0.0,
                strongholdPos != null ? strongholdPos.getZ() - scanOrigin.getZ() : 0.0,
                orePos != null,
                orePos != null ? orePos.getX() - scanOrigin.getX() : 0.0,
                orePos != null ? orePos.getY() - scanOrigin.getY() : 0.0,
                orePos != null ? orePos.getZ() - scanOrigin.getZ() : 0.0,
                player.getX(),
                player.getZ()
        );
        List<ModCommand> cmds = SecretFireBridge.parseCommands(json);
        if (!cmds.isEmpty()) {
            CommandExecutor.executeAll(level, cmds);
        }
    }

    public static void handleCommunionClose(ServerLevel level, ServerPlayer player, BlockPos firePos, boolean remote) {
        if (remote) {
            ACTIVE_REMOTE_COMMUNIONS.remove(player.getUUID());
        }
        long dimHash = level.dimension().identifier().toString().hashCode();
        String json = SecretFireBridge.onCommunionClose(
                dimHash,
                firePos.getX(),
                firePos.getY(),
                firePos.getZ(),
                player.getUUID().toString(),
                remote
        );
        List<ModCommand> cmds = SecretFireBridge.parseCommands(json);
        if (!cmds.isEmpty()) {
            CommandExecutor.executeAll(level, cmds);
        }
    }

    private static boolean hasDefeatedTyrant(ServerLevel level, ServerPlayer player) {
        if (level == null || player == null) {
            return false;
        }
        return SecretFireBridge.isTyrantDefeated(player.getUUID().toString());
    }

    private static boolean needsDivinationScan(String question) {
        if ("__PRESET_STRUCTURES__".equals(question.trim())) {
            return true;
        }
        String q = question.toLowerCase(Locale.ROOT);
        return q.contains("elmas") || q.contains("maden") || q.contains("cevher")
                || q.contains("değer") || q.contains("deger") || q.contains("kalıntı")
                || q.contains("kalinti") || q.contains("netherite") || q.contains("zümrüt")
                || q.contains("zumrut") || q.contains("altın") || q.contains("altin")
                || q.contains("kale") || q.contains("stronghold") || q.contains("geçit")
                || q.contains("gecit") || q.contains("portal") || q.contains("antik")
                || q.contains("kent") || q.contains("şehir") || q.contains("sehir")
                || q.contains("harabe") || q.contains("sculk") || q.contains("yapı")
                || q.contains("yapi") || q.contains("göster") || q.contains("goster")
                || q.contains("nerede") || q.contains("yol") || q.contains("hazine")
                || q.contains("bul") || q.contains("rehber")
                || q.contains("diamond") || q.contains("ore") || q.contains("mineral")
                || q.contains("valuable") || q.contains("debris") || q.contains("ancient")
                || q.contains("emerald") || q.contains("gold") || q.contains("fortress")
                || q.contains("gate") || q.contains("city") || q.contains("ruin")
                || q.contains("structure") || q.contains("show") || q.contains("where")
                || q.contains("path") || q.contains("way") || q.contains("treasure")
                || q.contains("find") || q.contains("guide");
    }

    private static void scanNearbySoulFires(ServerLevel level, int cx0, int cy0, int cz0, Set<BlockPos> fires) {
        int minX = cx0 - FIRE_SCAN_RADIUS;
        int maxX = cx0 + FIRE_SCAN_RADIUS;
        int minY = Math.max(level.getMinY(), cy0 - 4);
        int maxY = Math.min(level.getMaxY() - 1, cy0 + 4);
        int minZ = cz0 - FIRE_SCAN_RADIUS;
        int maxZ = cz0 + FIRE_SCAN_RADIUS;

        int minChunkX = minX >> 4;
        int maxChunkX = maxX >> 4;
        int minChunkZ = minZ >> 4;
        int maxChunkZ = maxZ >> 4;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            int cxMin = Math.max(minX, cx << 4);
            int cxMax = Math.min(maxX, (cx << 4) + 15);
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                var chunk = level.getChunk(cx, cz);
                var sections = chunk.getSections();
                int minSec = chunk.getSectionIndex(minY);
                int maxSec = chunk.getSectionIndex(maxY);
                int czMin = Math.max(minZ, cz << 4);
                int czMax = Math.min(maxZ, (cz << 4) + 15);

                for (int secIdx = minSec; secIdx <= maxSec; secIdx++) {
                    var section = sections[secIdx];
                    if (section == null || section.hasOnlyAir() || !section.maybeHas(IS_SOUL_FIRE)) {
                        continue;
                    }
                    int secBaseY = chunk.getSectionYFromSectionIndex(secIdx) << 4;
                    int syMin = Math.max(minY, secBaseY);
                    int syMax = Math.min(maxY, secBaseY + 15);
                    for (int x = cxMin; x <= cxMax; x++) {
                        for (int z = czMin; z <= czMax; z++) {
                            for (int y = syMin; y <= syMax; y++) {
                                if (section.getBlockState(x & 15, y & 15, z & 15).is(Blocks.SOUL_FIRE)) {
                                    BlockPos pos = new BlockPos(x, y, z);
                                    if (fires.add(pos)) {
                                        CosmicEffectsManager.syncFireToClients(level, pos, true);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private boolean isRedstoneNoisyCached(ServerLevel level, BlockPos firePos, long worldTime) {
        NoiseCache cached = redstoneNoiseCache.get(firePos);
        if (cached != null && (worldTime - cached.tick()) < REDSTONE_CHECK_INTERVAL_TICKS) {
            return cached.noisy();
        }
        boolean noisy = hasRedstoneNoise(level, firePos);
        redstoneNoiseCache.put(firePos, new NoiseCache(worldTime, noisy));
        return noisy;
    }

    private static boolean isDivinableOre(BlockState state) {
        return state.is(Blocks.DIAMOND_ORE)
                || state.is(Blocks.DEEPSLATE_DIAMOND_ORE)
                || state.is(Blocks.ANCIENT_DEBRIS);
    }

    private static int clampAxisDist(int coord, int min, int max) {
        if (coord < min) return min - coord;
        if (coord > max) return coord - max;
        return 0;
    }

    private static BlockPos findNearestValuableOre(ServerLevel level, BlockPos center, int radius) {
        BlockPos best = null;
        int bestDistSq = Integer.MAX_VALUE;
        int minY = Math.max(level.getMinY(), center.getY() - radius);
        int maxY = Math.min(level.getMaxY() - 1, center.getY() + radius);
        int minChunkX = (center.getX() - radius) >> 4;
        int maxChunkX = (center.getX() + radius) >> 4;
        int minChunkZ = (center.getZ() - radius) >> 4;
        int maxChunkZ = (center.getZ() + radius) >> 4;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            int cxMin = Math.max(center.getX() - radius, cx << 4);
            int cxMax = Math.min(center.getX() + radius, (cx << 4) + 15);
            int minDx = clampAxisDist(center.getX(), cxMin, cxMax);
            if (minDx * minDx >= bestDistSq) {
                continue;
            }
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                int czMin = Math.max(center.getZ() - radius, cz << 4);
                int czMax = Math.min(center.getZ() + radius, (cz << 4) + 15);
                int minDz = clampAxisDist(center.getZ(), czMin, czMax);
                if (minDx * minDx + minDz * minDz >= bestDistSq) {
                    continue;
                }

                var chunk = level.getChunk(cx, cz);
                var sections = chunk.getSections();
                int minSec = chunk.getSectionIndex(minY);
                int maxSec = chunk.getSectionIndex(maxY);

                for (int secIdx = minSec; secIdx <= maxSec; secIdx++) {
                    var section = sections[secIdx];
                    if (section == null || section.hasOnlyAir() || !section.maybeHas(FireObserver::isDivinableOre)) {
                        continue;
                    }
                    int secBaseY = chunk.getSectionYFromSectionIndex(secIdx) << 4;
                    int syMin = Math.max(minY, secBaseY);
                    int syMax = Math.min(maxY, secBaseY + 15);
                    int minDy = clampAxisDist(center.getY(), syMin, syMax);
                    if (minDx * minDx + minDz * minDz + minDy * minDy >= bestDistSq) {
                        continue;
                    }

                    for (int x = cxMin; x <= cxMax; x++) {
                        int dx = x - center.getX();
                        int dx2 = dx * dx;
                        if (dx2 >= bestDistSq) continue;
                        for (int z = czMin; z <= czMax; z++) {
                            int dz = z - center.getZ();
                            int xz2 = dx2 + dz * dz;
                            if (xz2 >= bestDistSq) continue;
                            for (int y = syMin; y <= syMax; y++) {
                                int dy = y - center.getY();
                                int d2 = xz2 + dy * dy;
                                if (d2 >= bestDistSq) continue;

                                BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
                                if (isDivinableOre(state)) {
                                    bestDistSq = d2;
                                    best = new BlockPos(x, y, z);
                                }
                            }
                        }
                    }
                }
            }
        }
        return best;
    }

    static boolean carriesRiftSeal(ServerPlayer player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(SecretFireItems.CINDER_CREST)) {
                return true;
            }
        }
        return false;
    }

    private static int countTrialEnemies(ServerLevel level, BlockPos center) {
        // Eldur roams during the fight, so the trial arena is wider than the old wave arena.
        AABB arena = new AABB(center).inflate(64.0);
        int count = 0;
        for (Mob mob : level.getEntitiesOfClass(Mob.class, arena)) {
            if (mob.isAlive() && mob.entityTags().contains(CommandExecutor.TRIAL_ENEMY_TAG)) {
                count++;
            }
        }
        return count;
    }

    private static ServerPlayer findNearestPlayer(ServerLevel level, BlockPos pos, double maxDist) {
        ServerPlayer best = null;
        double bestSq = maxDist * maxDist;
        List<ServerPlayer> players = level.players();
        double px = pos.getX() + 0.5;
        double py = pos.getY() + 0.5;
        double pz = pos.getZ() + 0.5;
        for (int i = 0; i < players.size(); i++) {
            ServerPlayer player = players.get(i);
            if (!player.isAlive() || player.isDeadOrDying()) {
                continue;
            }
            double dSq = player.distanceToSqr(px, py, pz);
            if (dSq <= bestSq) {
                bestSq = dSq;
                best = player;
            }
        }
        return best;
    }

    private static ServerPlayer resolveThrower(ItemEntity itemEntity, ServerPlayer fallback) {
        Entity owner = itemEntity.getOwner();
        if (owner instanceof ServerPlayer sp) {
            return sp;
        }
        return fallback;
    }

    private static boolean hasRedstoneNoise(ServerLevel level, BlockPos center) {
        if (!hasNearbySignalSourceSection(level, center)) {
            return false;
        }
        int cx = center.getX();
        int cy = center.getY();
        int cz = center.getZ();
        for (int dx = -NOISE_RADIUS; dx <= NOISE_RADIUS; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                for (int dz = -NOISE_RADIUS; dz <= NOISE_RADIUS; dz++) {
                    REDSTONE_CURSOR.set(cx + dx, cy + dy, cz + dz);
                    if (level.getBestNeighborSignal(REDSTONE_CURSOR) > 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasNearbySignalSourceSection(ServerLevel level, BlockPos center) {
        int padRadius = NOISE_RADIUS + 2;
        int minY = Math.max(level.getMinY(), center.getY() - 5);
        int maxY = Math.min(level.getMaxY() - 1, center.getY() + 5);
        int minChunkX = (center.getX() - padRadius) >> 4;
        int maxChunkX = (center.getX() + padRadius) >> 4;
        int minChunkZ = (center.getZ() - padRadius) >> 4;
        int maxChunkZ = (center.getZ() + padRadius) >> 4;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                var chunk = level.getChunk(cx, cz);
                var sections = chunk.getSections();
                int minSec = Math.max(0, chunk.getSectionIndex(minY));
                int maxSec = Math.min(sections.length - 1, chunk.getSectionIndex(maxY));
                for (int secIdx = minSec; secIdx <= maxSec; secIdx++) {
                    var section = sections[secIdx];
                    if (section != null && !section.hasOnlyAir() && section.maybeHas(BlockBehaviour.BlockStateBase::isSignalSource)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static BlockPos findNearestActiveFire(ServerLevel level, BlockPos origin) {
        if (level == null || origin == null) {
            return null;
        }
        Set<BlockPos> fires = ACTIVE_FIRES.get(level.dimension());
        if (fires == null || fires.isEmpty()) {
            return null;
        }
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (BlockPos pos : fires) {
            double dSq = pos.distSqr(origin);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = pos;
            }
        }
        return best;
    }

    private MobCountCache getCachedMobCounts(ServerLevel level, BlockPos center, long worldTime) {
        MobCountCache cached = mobCountCache.get(center);
        long stagger = Math.abs(center.hashCode()) % 10L;
        if (cached != null && (worldTime - cached.tick() < 10L) && (worldTime % 10L) != stagger) {
            return cached;
        }
        AABB arena = new AABB(center).inflate(64.0);
        double noiseRadiusSq = NOISE_RADIUS * NOISE_RADIUS;
        double cx = center.getX() + 0.5;
        double cy = center.getY() + 0.5;
        double cz = center.getZ() + 0.5;
        int nearbyMobs = 0;
        int trialEnemies = 0;
        for (Mob mob : level.getEntitiesOfClass(Mob.class, arena)) {
            if (!mob.isAlive()) {
                continue;
            }
            if (mob.distanceToSqr(cx, cy, cz) <= noiseRadiusSq) {
                nearbyMobs++;
            }
            if (mob.entityTags().contains(CommandExecutor.TRIAL_ENEMY_TAG)) {
                trialEnemies++;
            }
        }
        MobCountCache updated = new MobCountCache(worldTime, nearbyMobs, trialEnemies);
        mobCountCache.put(center, updated);
        return updated;
    }
}
