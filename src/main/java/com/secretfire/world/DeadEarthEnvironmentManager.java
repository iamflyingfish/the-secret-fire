package com.secretfire.world;

import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.EmberLanternBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.entity.BasaltBackEntity;
import com.secretfire.entity.SecretFireEntities;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.sound.SecretFireSounds;
import com.secretfire.worldgen.MainHearthFeature;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Enforces the physical laws of Olü Toprak (secretfire:dead_earth):
 * 1. Ordinary fire (TORCH, WALL_TORCH, CAMPFIRE, FIRE) sputters out in smoke 20 ticks after placement;
 *    water freezes instantly into PACKED_ICE (or OBSIDIAN beside magma/lava).
 *    Only SOUL_FIRE, SOUL_TORCH, SOUL_WALL_TORCH, and EMBER_LANTERN survive.
 * 2. Frozen Matter & Portable Hearth (Seyyar Ocak):
 *    Without a charged EmberLanternItem on the player OR a placed EMBER_LANTERN / SOUL_FIRE within 14 blocks
 *    (or the 128-block rekindled Ana Ocak safe zone), stone & ore are frozen (-28% mining speed)
 *    and the player slowly chills (gentle Slowness + periodic WARDEN_HEARTBEAT).
 */
public final class DeadEarthEnvironmentManager {
    public static final Identifier DEAD_EARTH_ID =
            Identifier.fromNamespaceAndPath("secretfire", "dead_earth");
    public static final ResourceKey<Level> DEAD_EARTH_LEVEL_KEY =
            ResourceKey.create(Registries.DIMENSION, DEAD_EARTH_ID);
    public static final ResourceKey<Biome> DEAD_EARTH_WASTES_BIOME_KEY =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "dead_earth_wastes"));
    public static final ResourceKey<Biome> FROZEN_METHANE_GLACIERS_BIOME_KEY =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "frozen_methane_glaciers"));
    public static final ResourceKey<Biome> MAGNETIC_CANYONS_BIOME_KEY =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "magnetic_canyons"));
    public static final ResourceKey<Biome> SULFUR_ASH_BASINS_BIOME_KEY =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "sulfur_ash_basins"));
    public static final ResourceKey<Biome> THE_CALDERA_BIOME_KEY =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "the_caldera"));

    public static final int PORTABLE_HEARTH_RADIUS = 14;
    public static final int FOUNDRY_WARM_RADIUS = 18;
    public static final int OUTPOST_HEARTH_WARM_RADIUS = 12;
    public static final int FIELD_HEATER_WARM_RADIUS = 10;
    public static final int GEOTHERMAL_THAW_RADIUS = 7;
    public static final int DEEP_GEOTHERMAL_BASE_MAX_Y = 25;
    public static final double MAIN_HEARTH_SAFE_RADIUS = 128.0;
    public static final double MAIN_HEARTH_SAFE_RADIUS_SQ = MAIN_HEARTH_SAFE_RADIUS * MAIN_HEARTH_SAFE_RADIUS;
    public static final float FROZEN_MINING_MULTIPLIER = 0.72f;
    public static final float TORCH_OR_LANTERN_MINING_MULTIPLIER = 1.00f;
    public static final float WARM_THERMAL_BONUS_MULTIPLIER = 1.18f;

    /**
     * Datapack-extensible heat list: vanilla lava/magma plus any mod block packs may add under
     * #secretfire:heat_sources. Blocks exposing LIT only count while burning.
     */
    public static final net.minecraft.tags.TagKey<Block> HEAT_SOURCES_TAG =
            net.minecraft.tags.TagKey.create(Registries.BLOCK,
                    Identifier.fromNamespaceAndPath("secretfire", "heat_sources"));

    private static boolean isTaggedHeatSource(BlockState state) {
        if (!state.is(HEAT_SOURCES_TAG)) {
            return false;
        }
        if (state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT)) {
            return state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT);
        }
        return true;
    }

    private static final Identifier DEAD_EARTH_GRAVITY_ID =
            Identifier.fromNamespaceAndPath("secretfire", "dead_earth_heavy_gravity");
    private static final AttributeModifier DEAD_EARTH_GRAVITY_MODIFIER = new AttributeModifier(
            DEAD_EARTH_GRAVITY_ID,
            0.42,
            AttributeModifier.Operation.ADD_MULTIPLIED_BASE
    );
    private static final Identifier DEAD_EARTH_JUMP_ID =
            Identifier.fromNamespaceAndPath("secretfire", "dead_earth_heavy_jump");
    private static final AttributeModifier DEAD_EARTH_JUMP_MODIFIER = new AttributeModifier(
            DEAD_EARTH_JUMP_ID,
            -0.06,
            AttributeModifier.Operation.ADD_MULTIPLIED_BASE
    );
    private static final Identifier DEAD_EARTH_SPEED_ID =
            Identifier.fromNamespaceAndPath("secretfire", "dead_earth_heavy_speed");
    private static final AttributeModifier DEAD_EARTH_SPEED_MODIFIER = new AttributeModifier(
            DEAD_EARTH_SPEED_ID,
            -0.04,
            AttributeModifier.Operation.ADD_MULTIPLIED_BASE
    );
    private static final Identifier DEAD_EARTH_SAFE_FALL_ID =
            Identifier.fromNamespaceAndPath("secretfire", "dead_earth_heavy_safe_fall");
    private static final AttributeModifier DEAD_EARTH_SAFE_FALL_MODIFIER = new AttributeModifier(
            DEAD_EARTH_SAFE_FALL_ID,
            -0.6,
            AttributeModifier.Operation.ADD_VALUE
    );
    private static final Identifier DEAD_EARTH_FALL_DAMAGE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "dead_earth_heavy_fall_damage");
    private static final AttributeModifier DEAD_EARTH_FALL_DAMAGE_MODIFIER = new AttributeModifier(
            DEAD_EARTH_FALL_DAMAGE_ID,
            0.25,
            AttributeModifier.Operation.ADD_MULTIPLIED_BASE
    );

    private static final Identifier KINETIC_BOOTS_JUMP_ID =
            Identifier.fromNamespaceAndPath("secretfire", "kinetic_boots_jump");
    private static final AttributeModifier KINETIC_BOOTS_JUMP_MODIFIER = new AttributeModifier(
            KINETIC_BOOTS_JUMP_ID,
            0.18,
            AttributeModifier.Operation.ADD_MULTIPLIED_BASE
    );
    private static final Identifier KINETIC_BOOTS_SPEED_ID =
            Identifier.fromNamespaceAndPath("secretfire", "kinetic_boots_speed");
    private static final AttributeModifier KINETIC_BOOTS_SPEED_MODIFIER = new AttributeModifier(
            KINETIC_BOOTS_SPEED_ID,
            0.16,
            AttributeModifier.Operation.ADD_MULTIPLIED_BASE
    );
    private static final Identifier KINETIC_BOOTS_SAFE_FALL_ID =
            Identifier.fromNamespaceAndPath("secretfire", "kinetic_boots_safe_fall");
    private static final AttributeModifier KINETIC_BOOTS_SAFE_FALL_MODIFIER = new AttributeModifier(
            KINETIC_BOOTS_SAFE_FALL_ID,
            2.4,
            AttributeModifier.Operation.ADD_VALUE
    );
    private static final Identifier KINETIC_BOOTS_FALL_DAMAGE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "kinetic_boots_fall_damage");
    private static final AttributeModifier KINETIC_BOOTS_FALL_DAMAGE_MODIFIER = new AttributeModifier(
            KINETIC_BOOTS_FALL_DAMAGE_ID,
            -0.45,
            AttributeModifier.Operation.ADD_MULTIPLIED_BASE
    );

    private static final Object EXTINGUISH_LOCK = new Object();
    private static final Long2LongOpenHashMap SCHEDULED_EXTINGUISH = new Long2LongOpenHashMap();
    private static final BlockPos.MutableBlockPos TICK_CURSOR = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos EXTINGUISH_CURSOR = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos ADJ_CURSOR = new BlockPos.MutableBlockPos();
    private static final ArrayList<ServerPlayer> PLAYER_SCRATCH = new ArrayList<>(16);

    private static final ThreadLocal<BlockPos.MutableBlockPos> TL_HEARTH_CURSOR =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
    private static final ThreadLocal<BlockPos.MutableBlockPos> TL_BELOW_CURSOR =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
    private static final ThreadLocal<BlockPos.MutableBlockPos> TL_NEARBY_CURSOR =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

    private static final Map<UUID, WarmthCache> SERVER_WARMTH_CACHE = new ConcurrentHashMap<>();
    private static final Map<UUID, WarmthCache> CLIENT_WARMTH_CACHE = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> CHILL_EXPOSURE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_FROST_BREATH_TICK = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> CHEMICAL_HEAT_EXPIRY = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> ARRIVAL_GRACE_UNTIL = new ConcurrentHashMap<>();
    private static final Map<UUID, ArrivalGuideState> ARRIVAL_GUIDE_STATES = new ConcurrentHashMap<>();
    private static final Set<UUID> FROST_HINT_SHOWN = ConcurrentHashMap.newKeySet();
    private static final Queue<PendingBasaltBackSpawn> PENDING_VENT_SPAWNS = new ConcurrentLinkedQueue<>();
    /**
     * Planet 9 is not one uniform freezer. Geothermal lava sheets make the caldera survivable without a
     * full thermal suit, sulfuric fumaroles take the edge off the basins, and the methane glaciers bite
     * harder than the rest of the surface. The multiplier scales the hypothermia build-up rate.
     */
    public static float getBiomeColdMultiplier(String biomePath) {
        if (biomePath == null) {
            return 1.0f;
        }
        return switch (biomePath) {
            case "frozen_methane_glaciers" -> 1.30f;
            case "the_caldera" -> 0.55f;
            case "sulfur_ash_basins" -> 0.80f;
            default -> 1.00f;
        };
    }

    public static float getBiomeColdMultiplier(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || !level.isLoaded(pos)) {
            return 1.0f;
        }
        Identifier id = level.getBiome(pos).unwrapKey().map(ResourceKey::identifier).orElse(null);
        return id == null ? 1.0f : getBiomeColdMultiplier(id.getPath());
    }

    private static volatile boolean syncedClientMainHearthLit = false;
    private static volatile BlockPos cachedMainHearthPos = null;

    private static final class ArrivalGuideState {
        final long arrivalTick;
        int stage;

        ArrivalGuideState(long arrivalTick) {
            this.arrivalTick = arrivalTick;
            this.stage = 0;
        }
    }

    static {
        SCHEDULED_EXTINGUISH.defaultReturnValue(Long.MIN_VALUE);
    }

    private static void scheduleExtinguish(BlockPos pos, long targetTick) {
        if (pos == null) {
            return;
        }
        long packed = pos.asLong();
        synchronized (EXTINGUISH_LOCK) {
            if (SCHEDULED_EXTINGUISH.get(packed) == Long.MIN_VALUE) {
                SCHEDULED_EXTINGUISH.put(packed, targetTick);
            }
        }
    }

    private static void snapshotPlayers(List<ServerPlayer> source) {
        PLAYER_SCRATCH.clear();
        for (int i = 0; i < source.size(); i++) {
            PLAYER_SCRATCH.add(source.get(i));
        }
    }

    private record PendingBasaltBackSpawn(BlockPos ventOrigin, int count) {
    }

    public static void enqueueGeothermalBasaltBackSpawn(BlockPos ventOrigin, int count) {
        if (ventOrigin != null && count > 0 && PENDING_VENT_SPAWNS.size() < 256) {
            PENDING_VENT_SPAWNS.add(new PendingBasaltBackSpawn(ventOrigin.immutable(), count));
        }
    }

    public static void setSyncedClientMainHearthLit(boolean lit) {
        syncedClientMainHearthLit = lit;
    }

    public static BlockPos ensureMainHearthReady(ServerLevel level) {
        if (!isDeadEarth(level)) {
            return new BlockPos(0, 68, 0);
        }
        BlockPos cached = cachedMainHearthPos;
        if (cached != null && level.isLoaded(cached) && level.getBlockState(cached).is(SecretFireBlocks.ANCIENT_ALTAR)) {
            return cached;
        }
        BlockPos built = MainHearthFeature.ensureBuiltOnServerThread(level, safeIsMainHearthRekindled());
        cachedMainHearthPos = built;
        return built;
    }

    private static final class WarmthCache {
        long gameTick;
        boolean warm;
        boolean majorHearthNearby;
        boolean torchOrLanternNearby;

        WarmthCache(long gameTick, boolean warm, boolean majorHearthNearby, boolean torchOrLanternNearby) {
            this.gameTick = gameTick;
            this.warm = warm;
            this.majorHearthNearby = majorHearthNearby;
            this.torchOrLanternNearby = torchOrLanternNearby;
        }
    }

    private DeadEarthEnvironmentManager() {
    }

    public static void clearAll() {
        clearAll(null);
    }

    public static void clearAll(MinecraftServer server) {
        if (server != null) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                stripLowGravityModifiers(player);
            }
        }
        synchronized (EXTINGUISH_LOCK) {
            SCHEDULED_EXTINGUISH.clear();
        }
        SERVER_WARMTH_CACHE.clear();
        CLIENT_WARMTH_CACHE.clear();
        CHILL_EXPOSURE.clear();
        CHEMICAL_HEAT_EXPIRY.clear();
        ARRIVAL_GRACE_UNTIL.clear();
        ARRIVAL_GUIDE_STATES.clear();
        FROST_HINT_SHOWN.clear();
        PENDING_VENT_SPAWNS.clear();
        LAST_FROST_BREATH_TICK.clear();
        PLAYER_SCRATCH.clear(); // held ServerPlayer references past server stop
        DeadEarthNaturalPhenomenaManager.resetRuntimeState();
        syncedClientMainHearthLit = false;
        cachedMainHearthPos = null;
    }

    public static void reconcileAllPlayers(MinecraftServer server) {
        if (server == null) {
            return;
        }
        List<ServerPlayer> list = server.getPlayerList().getPlayers();
        for (int i = 0; i < list.size(); i++) {
            reconcilePlayerGravity(list.get(i));
        }
    }

    public static void reconcilePlayerGravity(ServerPlayer player) {
        if (player == null || player.isRemoved()) {
            return;
        }
        boolean inDeadEarth = player.isAlive()
                && isDeadEarth(player.level())
                && !AscensionTransitionManager.isPlayerLifting(player.getUUID());
        boolean hasKineticBoots = player.isAlive()
                && player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET).is(SecretFireItems.KINETIC_BOOTS);
        boolean applyHeavyGravity = inDeadEarth && !hasKineticBoots && !player.getAbilities().flying
                && com.secretfire.config.SecretFireConfig.get().getPlanet9GravityScale() > 0.001f;

        // The config promises 0% = vanilla, 100% = designed pull, up to 150%; it used to be on/off only.
        double gravityScale = com.secretfire.config.SecretFireConfig.get().getPlanet9GravityScale();
        syncScaledModifier(player, Attributes.GRAVITY, DEAD_EARTH_GRAVITY_MODIFIER, gravityScale, applyHeavyGravity);
        syncScaledModifier(player, Attributes.JUMP_STRENGTH, DEAD_EARTH_JUMP_MODIFIER, gravityScale, applyHeavyGravity);
        syncScaledModifier(player, Attributes.MOVEMENT_SPEED, DEAD_EARTH_SPEED_MODIFIER, gravityScale, applyHeavyGravity);
        syncScaledModifier(player, Attributes.SAFE_FALL_DISTANCE, DEAD_EARTH_SAFE_FALL_MODIFIER, gravityScale, applyHeavyGravity);
        syncScaledModifier(player, Attributes.FALL_DAMAGE_MULTIPLIER, DEAD_EARTH_FALL_DAMAGE_MODIFIER, gravityScale, applyHeavyGravity);

        syncModifier(player, Attributes.JUMP_STRENGTH, KINETIC_BOOTS_JUMP_ID, KINETIC_BOOTS_JUMP_MODIFIER, hasKineticBoots);
        syncModifier(player, Attributes.MOVEMENT_SPEED, KINETIC_BOOTS_SPEED_ID, KINETIC_BOOTS_SPEED_MODIFIER, hasKineticBoots);
        syncModifier(player, Attributes.SAFE_FALL_DISTANCE, KINETIC_BOOTS_SAFE_FALL_ID, KINETIC_BOOTS_SAFE_FALL_MODIFIER, hasKineticBoots);
        syncModifier(player, Attributes.FALL_DAMAGE_MULTIPLIER, KINETIC_BOOTS_FALL_DAMAGE_ID, KINETIC_BOOTS_FALL_DAMAGE_MODIFIER, hasKineticBoots);
    }

    /** Like syncModifier, but the amount follows the gravity scale and is replaced when the scale changes. */
    private static void syncScaledModifier(
            LivingEntity entity,
            net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attrHolder,
            AttributeModifier designed,
            double scale,
            boolean shouldHave
    ) {
        AttributeInstance attr = entity.getAttribute(attrHolder);
        if (attr == null) {
            return;
        }
        if (!shouldHave) {
            if (attr.hasModifier(designed.id())) {
                attr.removeModifier(designed.id());
            }
            return;
        }
        double amount = designed.amount() * scale;
        AttributeModifier current = attr.getModifier(designed.id());
        if (current != null && Math.abs(current.amount() - amount) < 1.0e-6) {
            return;
        }
        if (current != null) {
            attr.removeModifier(designed.id());
        }
        attr.addTransientModifier(new AttributeModifier(designed.id(), amount, designed.operation()));
    }

    private static void syncModifier(
            LivingEntity entity,
            net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attrHolder,
            Identifier id,
            AttributeModifier modifier,
            boolean shouldHave
    ) {
        AttributeInstance attr = entity.getAttribute(attrHolder);
        if (attr == null) {
            return;
        }
        if (shouldHave) {
            if (!attr.hasModifier(id)) {
                attr.addTransientModifier(modifier);
            }
        } else if (attr.hasModifier(id)) {
            attr.removeModifier(id);
        }
    }

    private static void stripLowGravityModifiers(LivingEntity entity) {
        if (entity == null) {
            return;
        }
        syncModifier(entity, Attributes.GRAVITY, DEAD_EARTH_GRAVITY_ID, DEAD_EARTH_GRAVITY_MODIFIER, false);
        syncModifier(entity, Attributes.JUMP_STRENGTH, DEAD_EARTH_JUMP_ID, DEAD_EARTH_JUMP_MODIFIER, false);
        syncModifier(entity, Attributes.MOVEMENT_SPEED, DEAD_EARTH_SPEED_ID, DEAD_EARTH_SPEED_MODIFIER, false);
        syncModifier(entity, Attributes.SAFE_FALL_DISTANCE, DEAD_EARTH_SAFE_FALL_ID, DEAD_EARTH_SAFE_FALL_MODIFIER, false);
        syncModifier(entity, Attributes.FALL_DAMAGE_MULTIPLIER, DEAD_EARTH_FALL_DAMAGE_ID, DEAD_EARTH_FALL_DAMAGE_MODIFIER, false);
        syncModifier(entity, Attributes.JUMP_STRENGTH, KINETIC_BOOTS_JUMP_ID, KINETIC_BOOTS_JUMP_MODIFIER, false);
        syncModifier(entity, Attributes.MOVEMENT_SPEED, KINETIC_BOOTS_SPEED_ID, KINETIC_BOOTS_SPEED_MODIFIER, false);
        syncModifier(entity, Attributes.SAFE_FALL_DISTANCE, KINETIC_BOOTS_SAFE_FALL_ID, KINETIC_BOOTS_SAFE_FALL_MODIFIER, false);
        syncModifier(entity, Attributes.FALL_DAMAGE_MULTIPLIER, KINETIC_BOOTS_FALL_DAMAGE_ID, KINETIC_BOOTS_FALL_DAMAGE_MODIFIER, false);
    }

    public static void clearPlayer(UUID uuid) {
        if (uuid != null) {
            SERVER_WARMTH_CACHE.remove(uuid);
            CLIENT_WARMTH_CACHE.remove(uuid);
            CHILL_EXPOSURE.remove(uuid);
            CHEMICAL_HEAT_EXPIRY.remove(uuid);
            ARRIVAL_GRACE_UNTIL.remove(uuid);
            ARRIVAL_GUIDE_STATES.remove(uuid);
            FROST_HINT_SHOWN.remove(uuid);
            LAST_FROST_BREATH_TICK.remove(uuid);
        }
    }

    /**
     * Returns the block whose top the player should stand on (the altar itself when the two blocks above it
     * are free). Falls back to the nearest ring position within 2 blocks with a solid floor and 2 free blocks.
     */
    static BlockPos findSafeAnchorStand(ServerLevel level, BlockPos altarPos) {
        if (isStandable(level, altarPos)) {
            return altarPos;
        }
        for (int r = 1; r <= 2; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    for (int dy = -1; dy <= 1; dy++) {
                        BlockPos floor = altarPos.offset(dx, dy, dz);
                        if (!level.getBlockState(floor).getCollisionShape(level, floor).isEmpty() && isStandable(level, floor)) {
                            return floor;
                        }
                    }
                }
            }
        }
        return altarPos;
    }

    private static boolean isStandable(ServerLevel level, BlockPos floor) {
        BlockPos feet = floor.above();
        BlockPos head = floor.above(2);
        return level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(head).getCollisionShape(level, head).isEmpty()
                && level.getFluidState(feet).isEmpty();
    }

    public static void recordPlayerPlanet9Death(ServerPlayer player) {
        if (player == null || !(player.level() instanceof ServerLevel sl) || !isDeadEarth(sl)) {
            return;
        }
        BlockPos deathPos = player.blockPosition();
        DeadEarthSavedData.get(sl).setPlayerLastDeath(player.getUUID(), deathPos);
        player.sendSystemMessage(
                net.minecraft.network.chat.Component.translatable(
                        "hud.secretfire.death_echo",
                        deathPos.getX(), deathPos.getY(), deathPos.getZ()
                ).withStyle(s -> s.withColor(0xFFE082)),
                false
        );
    }

    public static void handlePlayerRespawnAfterPlanet9(ServerPlayer oldPlayer, ServerPlayer newPlayer) {
        if (oldPlayer == null || newPlayer == null || !(oldPlayer.level() instanceof ServerLevel oldLevel)) {
            return;
        }
        if (!isDeadEarth(oldLevel)) {
            return;
        }
        UUID id = newPlayer.getUUID();
        CHILL_EXPOSURE.put(id, 0);
        newPlayer.setTicksFrozen(0);
        newPlayer.removeEffect(MobEffects.SLOWNESS);

        // Sanctuary anchor: respawn at the player's own lit hearth instead of the Overworld.
        var anchor = DeadEarthSavedData.get(oldLevel).getPlayerRespawnAnchor(id);
        if (anchor.isPresent()) {
            BlockPos altarPos = anchor.get();
            // Stand position: on top of the altar when free, otherwise the nearest free spot beside it.
            // A block built over the hearth used to spawn the player inside it to suffocate.
            BlockPos anchorPos = findSafeAnchorStand(oldLevel, altarPos);
            BlockState anchorState = oldLevel.getBlockState(altarPos);
            boolean stillLit = anchorState.getBlock() instanceof AncientAltarBlock && anchorState.getValue(AncientAltarBlock.LIT);
            if (!stillLit) {
                DeadEarthSavedData.get(oldLevel).clearPlayerRespawnAnchor(id);
                anchorPos = null;
            } else if (newPlayer.level() instanceof ServerLevel newLevel && isDeadEarth(newLevel)) {
                newPlayer.teleportTo(anchorPos.getX() + 0.5, anchorPos.getY() + 1.05, anchorPos.getZ() + 0.5);
            } else {
                // Respawned in the Overworld: send them back to their sanctuary once, with grace.
                newPlayer.teleport(new net.minecraft.world.level.portal.TeleportTransition(
                        oldLevel,
                        new net.minecraft.world.phys.Vec3(anchorPos.getX() + 0.5, anchorPos.getY() + 1.05, anchorPos.getZ() + 0.5),
                        net.minecraft.world.phys.Vec3.ZERO,
                        newPlayer.getYRot(),
                        newPlayer.getXRot(),
                        net.minecraft.world.level.portal.TeleportTransition.PLACE_PORTAL_TICKET
                ));
            }
            reconcilePlayerGravity(newPlayer);
            if (anchorPos != null && newPlayer.level() instanceof ServerLevel nl && isDeadEarth(nl)
                    && newPlayer.distanceToSqr(anchorPos.getX() + 0.5, anchorPos.getY() + 1.05, anchorPos.getZ() + 0.5) < 9.0) {
                long now = nl.getGameTime();
                ARRIVAL_GRACE_UNTIL.put(id, now + 200L);
                newPlayer.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 200, 0, true, false, true));
                newPlayer.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 100, 0, true, false, true));
                WarmthCache sc = SERVER_WARMTH_CACHE.get(id);
                if (sc != null) {
                    sc.gameTick = Long.MIN_VALUE;
                }
                newPlayer.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("event.secretfire.respawn_anchor_used"));
                return;
            }
        }

        if (newPlayer.level() instanceof ServerLevel newLevel) {
            long now = newLevel.getGameTime();
            if (isDeadEarth(newLevel)) {
                // Prevent dimension death loops by guaranteeing thermal grace + minimum lantern rescue charge
                ARRIVAL_GRACE_UNTIL.put(id, now + 700L);
                newPlayer.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 700, 0, true, false, true));
                newPlayer.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 300, 0, true, false, true));
                ItemStack lantern = EmberLanternItem.findHeldOrCarriedLantern(newPlayer, false);
                if (!lantern.isEmpty() && EmberLanternItem.getCharge(lantern) < 25) {
                    EmberLanternItem.setCharge(lantern, 25);
                    newPlayer.getInventory().setChanged();
                }
            } else if (com.secretfire.config.SecretFireConfig.get().enableDeathRecoveryGrace) {
                // First trip back is free within 5 minutes, so dying never taxes progression.
                AscensionTransitionManager.grantDeathRecoveryGrace(id, now);
                newPlayer.sendOverlayMessage(net.minecraft.network.chat.Component.translatable("event.secretfire.death_recovery_grace"));
                ARRIVAL_GRACE_UNTIL.put(id, now + 240L);
                newPlayer.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 240, 0, true, false, true));
            } else {
                ARRIVAL_GRACE_UNTIL.put(id, now + 240L);
                newPlayer.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 240, 0, true, false, true));
            }
            WarmthCache sc = SERVER_WARMTH_CACHE.get(id);
            if (sc != null) {
                sc.gameTick = Long.MIN_VALUE;
            }
        }
    }

    public static void onPlayerArrivalInDeadEarth(ServerPlayer player, ServerLevel deadEarth, net.minecraft.world.phys.Vec3 landingPos) {
        if (player == null || deadEarth == null) {
            return;
        }
        UUID id = player.getUUID();
        long now = deadEarth.getGameTime();
        CHILL_EXPOSURE.put(id, 0);
        player.setTicksFrozen(0);
        player.removeEffect(MobEffects.SLOWNESS);
        ARRIVAL_GRACE_UNTIL.put(id, now + 320L); // 16s clean thermal orientation window
        ARRIVAL_GUIDE_STATES.put(id, new ArrivalGuideState(now));
        WarmthCache sc = SERVER_WARMTH_CACHE.get(id);
        if (sc != null) {
            sc.gameTick = Long.MIN_VALUE;
        }
    }

    public static boolean hasArrivalThermalGrace(Level level, Player player) {
        if (level == null || player == null) {
            return false;
        }
        Long until = ARRIVAL_GRACE_UNTIL.get(player.getUUID());
        return until != null && level.getGameTime() < until;
    }

    public static int getChillExposure(Player player) {
        if (player == null) {
            return 0;
        }
        return CHILL_EXPOSURE.getOrDefault(player.getUUID(), 0);
    }

    private static void tickArrivalGuidance(ServerPlayer player, long now) {
        ArrivalGuideState guide = ARRIVAL_GUIDE_STATES.get(player.getUUID());
        if (guide == null) {
            return;
        }
        long elapsed = now - guide.arrivalTick;
        if (guide.stage == 0 && elapsed >= 35L) {
            guide.stage = 1;
            ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                    "⟦secretfire.world.t065⟧",
                    12, 62, 18, false
            ));
        } else if (guide.stage == 1 && elapsed >= 120L) {
            guide.stage = 2;
            String hearthCue = com.secretfire.item.EmberCompassItem.formatMainHearthHint(player.getX(), player.getZ());
            player.sendSystemMessage(
                    com.secretfire.text.Tx.c(
                            "⟦secretfire.world.t066⟧" + hearthCue
                    ).withStyle(s -> s.withColor(0xFFE082)),
                    false
            );
            ARRIVAL_GUIDE_STATES.remove(player.getUUID());
        }
    }

    public static void activateChemicalHeatPack(ServerPlayer player, long currentTick) {
        if (player == null) {
            return;
        }
        UUID id = player.getUUID();
        CHEMICAL_HEAT_EXPIRY.put(id, currentTick + 1800L);
        CHILL_EXPOSURE.put(id, 0);
        player.setTicksFrozen(0);
        player.removeEffect(MobEffects.SLOWNESS);
        WarmthCache sc = SERVER_WARMTH_CACHE.get(id);
        if (sc != null) {
            sc.gameTick = Long.MIN_VALUE;
        }
    }

    public static boolean hasActiveChemicalHeatPack(Level level, Player player) {
        if (level == null || player == null) {
            return false;
        }
        Long expiry = CHEMICAL_HEAT_EXPIRY.get(player.getUUID());
        return expiry != null && level.getGameTime() < expiry;
    }

    /**
     * Deterministic check for underground pressurized gas / crystal pockets (frozen_methane & sulfur_deposit).
     */
    public static boolean isPressurizedPocketBlock(Level level, BlockPos pos, BlockState state) {
        if (level == null || pos == null || state == null || !isDeadEarth(level) || pos.getY() >= 96) {
            return false;
        }
        if (!state.is(SecretFireBlocks.FROZEN_METHANE) && !state.is(SecretFireBlocks.SULFUR_DEPOSIT)) {
            return false;
        }
        long h = (pos.asLong() * 0x9E3779B97F4A7C15L) ^ 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 30)) * 0x94D049BB133111EBL;
        return ((h ^ (h >>> 31)) & 7L) <= 2L;
    }

    /**
     * Handles block break vibrations (cryo_icicle ceiling collapse within 6 blocks) and pressurized
     * frozen_methane / sulfur_deposit pocket bursts vs controlled Arc Cutter / Pressure Charge harvesting.
     */
    public static void onBlockBrokenInDeadEarth(ServerLevel level, Player player, BlockPos pos, BlockState state) {
        if (level == null || pos == null || state == null || !isDeadEarth(level)) {
            return;
        }
        com.secretfire.block.CryoIcicleBlock.triggerNearbyIcicleCollapse(level, pos, player);
        if (!isPressurizedPocketBlock(level, pos, state)) {
            return;
        }
        ItemStack tool = player != null ? player.getMainHandItem() : ItemStack.EMPTY;
        boolean controlledHarvest = tool.is(SecretFireItems.THERMIC_CUTTER)
                || tool.is(SecretFireItems.TECTONIC_MAUL);
        harvestOrRupturePressurizedPocket(level, pos, state, player, controlledHarvest);
    }

    public static void harvestOrRupturePressurizedPocket(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            LivingEntity actor,
            boolean controlledHarvest
    ) {
        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 0.5;
        double cz = pos.getZ() + 0.5;
        var rng = level.getRandom();
        if (controlledHarvest) {
            level.playSound(null, cx, cy, cz, SecretFireSounds.THERMIC_SLICE, SoundSource.BLOCKS, 0.80f, 1.18f);
            level.sendParticles(ParticleTypes.END_ROD, cx, cy, cz, 12, 0.25, 0.25, 0.25, 0.05);
            level.sendParticles(ParticleTypes.FLAME, cx, cy, cz, 8, 0.22, 0.22, 0.22, 0.03);
            if (state.is(SecretFireBlocks.FROZEN_METHANE)) {
                Block.popResource(level, pos, new ItemStack(SecretFireItems.METHANE_SHARD, 2 + rng.nextInt(2)));
                Block.popResource(level, pos, new ItemStack(SecretFireItems.COSMIC_ICE_SHARD, 1));
            } else if (state.is(SecretFireBlocks.SULFUR_DEPOSIT)) {
                Block.popResource(level, pos, new ItemStack(SecretFireItems.SULFUR_CHUNK, 2 + rng.nextInt(2)));
                Block.popResource(level, pos, new ItemStack(SecretFireItems.RAW_PYRITE, 1));
            }
            return;
        }

        // Uncontrolled pickaxe rupture: small cold/sulfur gas explosion
        level.playSound(null, cx, cy, cz, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.72f, 1.38f);
        level.playSound(null, cx, cy, cz, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.85f, 0.72f);
        level.sendParticles(ParticleTypes.CLOUD, cx, cy, cz, 24, 0.65, 0.55, 0.65, 0.12);
        level.sendParticles(ParticleTypes.SNOWFLAKE, cx, cy, cz, 18, 0.60, 0.50, 0.60, 0.08);
        level.sendParticles(ParticleTypes.WHITE_ASH, cx, cy, cz, 20, 0.70, 0.55, 0.70, 0.09);

        AABB blastBox = new AABB(cx - 3.5, cy - 2.5, cz - 3.5, cx + 3.5, cy + 3.0, cz + 3.5);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, blastBox)) {
            if (!target.isAlive()) {
                continue;
            }
            double dist = Math.sqrt(target.distanceToSqr(cx, cy, cz));
            if (dist <= 3.5) {
                float falloff = 1.0f - (float) (dist / 4.0);
                target.hurtServer(level, level.damageSources().freeze(), 3.5f * falloff + 1.0f);
                target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 0, true, false, true));
                double dx = target.getX() - cx;
                double dz = target.getZ() - cz;
                double h = Math.max(0.2, Math.hypot(dx, dz));
                target.push((dx / h) * 0.48 * falloff, 0.22 * falloff, (dz / h) * 0.48 * falloff);
                target.needsSync = true;
            }
        }
        SeismicSpatialGridManager.enqueueVibration(level, cx, cy, cz, 20.0f, actor instanceof Player p ? p : null);
    }

    public static boolean isDeadEarth(Level level) {
        return level != null && DEAD_EARTH_LEVEL_KEY.equals(level.dimension());
    }

    public static boolean isInsideCalderaSanctuary(Level level, double x, double y, double z) {
        return isDeadEarth(level)
                && y >= 2.0 && y <= 28.5
                && (x * x + z * z) <= 30.0 * 30.0;
    }

    /**
     * Returns 1.18f under full thermal insulation / major hearth / thermal stabilizer / singularity warmth,
     * 1.00f when holding or standing near a soul_torch, charged Portable Lantern, or within safe heat zones,
     * or 0.72f (-28% mining speed) when mining frozen matter in Ölü Toprak without warmth.
     */
    public static float getMiningSpeedMultiplier(Player player) {
        if (player == null) {
            return 1.0f;
        }
        Level level = player.level();
        if (!isDeadEarth(level) || player.isCreative() || player.isSpectator()) {
            return 1.0f;
        }
        // Deep Geothermal Base (Y <= 25), Deep Core Caldera dome (Y <= 28, r <= 30), arrival grace, or active Chemical Heat Pack
        if (player.getY() <= DEEP_GEOTHERMAL_BASE_MAX_Y + 0.5
                || isInsideCalderaSanctuary(level, player.getX(), player.getY(), player.getZ())
                || hasArrivalThermalGrace(level, player)
                || hasActiveChemicalHeatPack(level, player)) {
            return 1.0f;
        }
        boolean mainHearthLit = level.isClientSide()
                ? syncedClientMainHearthLit
                : safeIsMainHearthRekindled();
        if (mainHearthLit) {
            double distSqFromOrigin = player.getX() * player.getX() + player.getZ() * player.getZ();
            if (distSqFromOrigin <= MAIN_HEARTH_SAFE_RADIUS_SQ) {
                return 1.0f;
            }
        }
        if (hasSingularityWarmth(player)
                || getThermalArmorPieceCount(player) >= 4
                || hasActiveThermalStabilizer(player)) {
            return WARM_THERMAL_BONUS_MULTIPLIER;
        }
        WarmthCache cacheEntry = getOrUpdateWarmthCache(level, player);
        if (cacheEntry.majorHearthNearby) {
            return WARM_THERMAL_BONUS_MULTIPLIER;
        }
        if (cacheEntry.warm || hasChargedCarriedLantern(player)) {
            return 1.0f;
        }
        if (!com.secretfire.config.SecretFireConfig.get().enableColdMiningPenalty) {
            return 1.0f;
        }
        if (cacheEntry.torchOrLanternNearby || hasHeldOrHotbarSoulTorch(player)) {
            return TORCH_OR_LANTERN_MINING_MULTIPLIER;
        }
        return FROZEN_MINING_MULTIPLIER;
    }

    public static boolean isPlayerWarm(Level level, Player player, boolean mainHearthLit) {
        if (level == null || player == null || !isDeadEarth(level) || player.isCreative() || player.isSpectator()) {
            return true;
        }
        // 0. Deep Geothermal Base (Y <= 25), Deep Core Caldera dome (Y <= 28, r <= 30), arrival grace, or active Chemical Heat Pack
        if (player.getY() <= DEEP_GEOTHERMAL_BASE_MAX_Y + 0.5
                || isInsideCalderaSanctuary(level, player.getX(), player.getY(), player.getZ())
                || hasArrivalThermalGrace(level, player)
                || hasActiveChemicalHeatPack(level, player)) {
            return true;
        }
        // 1. Rekindled Ana Ocak breaks the freezing cold in a 64-block sanctuary around (0, 0)
        if (mainHearthLit) {
            double distSqFromOrigin = player.getX() * player.getX() + player.getZ() * player.getZ();
            if (distSqFromOrigin <= MAIN_HEARTH_SAFE_RADIUS_SQ) {
                return true;
            }
        }
        // 2. Carried/worn endgame Singularity, full thermal armor, active Geothermal Heat Capsule, or Seyyar Fener
        if (hasSingularityWarmth(player)
                || getThermalArmorPieceCount(player) >= 4
                || hasActiveThermalStabilizer(player)
                || hasChargedCarriedLantern(player)) {
            return true;
        }
        // 3. Cached Portable Hearth / Lit Foundry (18-block) / Geothermal Vent (8-block) warmth scan
        return getOrUpdateWarmthCache(level, player).warm;
    }

    private static WarmthCache getOrUpdateWarmthCache(Level level, Player player) {
        Map<UUID, WarmthCache> cache = level.isClientSide() ? CLIENT_WARMTH_CACHE : SERVER_WARMTH_CACHE;
        long now = level.getGameTime();
        WarmthCache cached = cache.get(player.getUUID());
        if (cached != null && cached.gameTick != Long.MIN_VALUE && Math.abs(now - cached.gameTick) < 16L) {
            return cached;
        }
        int scanFlags = scanNearbyPortableHearthFlags(
                level,
                Mth.floor(player.getX()),
                Mth.floor(player.getY()),
                Mth.floor(player.getZ()),
                FOUNDRY_WARM_RADIUS
        );
        boolean majorHearth = (scanFlags & 1) != 0;
        boolean torchOrLantern = (scanFlags & 2) != 0;
        boolean warmNearby = majorHearth || torchOrLantern;
        if (cached != null) {
            cached.gameTick = now;
            cached.warm = warmNearby;
            cached.majorHearthNearby = majorHearth;
            cached.torchOrLanternNearby = torchOrLantern;
            return cached;
        }
        WarmthCache created = new WarmthCache(now, warmNearby, majorHearth, torchOrLantern);
        cache.put(player.getUUID(), created);
        return created;
    }

    public static boolean hasSingularityAegis(Player player) {
        return player != null && player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST)
                .is(SecretFireItems.SINGULARITY_AEGIS_CHESTPLATE);
    }

    public static boolean hasSingularityCatalyst(Player player) {
        if (player == null) {
            return false;
        }
        if (player.getMainHandItem().is(SecretFireItems.SINGULARITY_CATALYST)
                || player.getOffhandItem().is(SecretFireItems.SINGULARITY_CATALYST)) {
            return true;
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(SecretFireItems.SINGULARITY_CATALYST)) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasSingularityWarmth(Player player) {
        return hasSingularityAegis(player) || hasSingularityCatalyst(player);
    }

    public static int getThermalArmorPieceCount(Player player) {
        if (player == null) {
            return 0;
        }
        int count = 0;
        if (player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(com.secretfire.item.SecretFireItems.THERMAL_HELMET)) count++;
        if (player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(com.secretfire.item.SecretFireItems.THERMAL_CHESTPLATE)
                || player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(com.secretfire.item.SecretFireItems.SINGULARITY_AEGIS_CHESTPLATE)) count++;
        if (player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.LEGS).is(com.secretfire.item.SecretFireItems.THERMAL_LEGGINGS)) count++;
        if (player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET).is(com.secretfire.item.SecretFireItems.THERMAL_BOOTS)
                || player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET).is(com.secretfire.item.SecretFireItems.KINETIC_BOOTS)) count++;
        return count;
    }

    public static boolean hasActiveThermalStabilizer(Player player) {
        if (player == null) {
            return false;
        }
        if (com.secretfire.item.ThermalStabilizerItem.isActive(player.getMainHandItem())
                || com.secretfire.item.ThermalStabilizerItem.isActive(player.getOffhandItem())) {
            return true;
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (com.secretfire.item.ThermalStabilizerItem.isActive(inv.getItem(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasChargedCarriedLantern(Player player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof EmberLanternItem
                && EmberLanternItem.getCharge(main) > 0
                && !EmberLanternItem.isShuttered(main)) {
            return true;
        }
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof EmberLanternItem
                && EmberLanternItem.getCharge(off) > 0
                && !EmberLanternItem.isShuttered(off)) {
            return true;
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.getItem() instanceof EmberLanternItem
                    && EmberLanternItem.getCharge(st) > 0
                    && !EmberLanternItem.isShuttered(st)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasHeldOrHotbarSoulTorch(Player player) {
        if (player == null) {
            return false;
        }
        if (player.getMainHandItem().is(Items.SOUL_TORCH) || player.getOffhandItem().is(Items.SOUL_TORCH)) {
            return true;
        }
        Inventory inv = player.getInventory();
        int hotbarLimit = Math.min(9, inv.getContainerSize());
        for (int i = 0; i < hotbarLimit; i++) {
            if (inv.getItem(i).is(Items.SOUL_TORCH)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Bit 0 (1): Major high-output hearth or 7-block geothermal thaw / 10-block lit Field Heater nearby.
     * Bit 1 (2): Portable soul torch or charged EmberLanternBlock within 14 blocks.
     */
    private static int scanNearbyPortableHearthFlags(Level level, int cx, int cy, int cz, int radius) {
        int portableSq = PORTABLE_HEARTH_RADIUS * PORTABLE_HEARTH_RADIUS;
        int foundrySq = FOUNDRY_WARM_RADIUS * FOUNDRY_WARM_RADIUS;
        int fieldHeaterSq = FIELD_HEATER_WARM_RADIUS * FIELD_HEATER_WARM_RADIUS;
        int geoThawSq = GEOTHERMAL_THAW_RADIUS * GEOTHERMAL_THAW_RADIUS;
        int flags = 0;
        BlockPos.MutableBlockPos cursor = TL_HEARTH_CURSOR.get();
        for (int dx = -radius; dx <= radius; dx++) {
            int dxSq = dx * dx;
            int wx = cx + dx;
            for (int dz = -radius; dz <= radius; dz++) {
                int distSq = dxSq + dz * dz;
                if (distSq > foundrySq) {
                    continue;
                }
                int wz = cz + dz;
                if (!level.hasChunk(wx >> 4, wz >> 4)) {
                    continue;
                }
                int ySpan = distSq <= portableSq ? 7 : 8;
                for (int dy = -ySpan; dy <= ySpan; dy++) {
                    cursor.set(wx, cy + dy, wz);
                    if (!level.isLoaded(cursor)) {
                        continue;
                    }
                    BlockState bs = level.getBlockState(cursor);
                    if (bs.is(SecretFireBlocks.ANCIENT_ALTAR)) {
                        if (bs.hasProperty(AncientAltarBlock.LIT) && bs.getValue(AncientAltarBlock.LIT)) {
                            return 1;
                        }
                        continue;
                    }
                    if (distSq <= portableSq && Math.abs(dy) <= 6 && bs.is(SecretFireBlocks.FIELD_HEATER)) {
                        if (bs.hasProperty(com.secretfire.block.FieldHeaterBlock.LIT)
                                && bs.getValue(com.secretfire.block.FieldHeaterBlock.LIT)) {
                            if (!level.isClientSide()) {
                                ThermalFieldManager.registerLitHeater(level, cursor);
                            }
                            boolean insulated = bs.hasProperty(com.secretfire.block.FieldHeaterBlock.INSULATED)
                                    && bs.getValue(com.secretfire.block.FieldHeaterBlock.INSULATED);
                            if (insulated || distSq <= fieldHeaterSq) {
                                return 1;
                            }
                        }
                    }
                    if (distSq <= geoThawSq && Math.abs(dy) <= GEOTHERMAL_THAW_RADIUS) {
                        if (bs.is(SecretFireBlocks.GEOTHERMAL_VEIN_STONE) || bs.is(Blocks.MAGMA_BLOCK)) {
                            return 1;
                        }
                    }
                    if (distSq <= portableSq && Math.abs(dy) <= 6) {
                        if (bs.is(Blocks.SOUL_FIRE)
                                || (bs.is(Blocks.SOUL_CAMPFIRE) && (!bs.hasProperty(CampfireBlock.LIT) || bs.getValue(CampfireBlock.LIT)))) {
                            return 1;
                        }
                        if (bs.is(Blocks.SOUL_TORCH)
                                || bs.is(Blocks.SOUL_WALL_TORCH)
                                || (bs.is(SecretFireBlocks.EMBER_LANTERN_BLOCK) && bs.getValue(EmberLanternBlock.CHARGE_STAGE) > 0)) {
                            flags |= 2;
                        }
                        if (isTaggedHeatSource(bs)) {
                            flags |= 1;
                        }
                    }
                }
            }
        }
        return flags;
    }

    public static boolean isGeothermalVentCore(Level level, BlockPos pos) {
        if (level == null || pos == null || !isDeadEarth(level) || !level.isLoaded(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.is(Blocks.SOUL_FIRE)) {
            BlockPos.MutableBlockPos below = TL_BELOW_CURSOR.get().set(pos.getX(), pos.getY() - 1, pos.getZ());
            BlockState belowState = level.isLoaded(below) ? level.getBlockState(below) : Blocks.AIR.defaultBlockState();
            if (belowState.is(Blocks.SOUL_SOIL) || belowState.is(Blocks.SOUL_SAND) || belowState.is(Blocks.MAGMA_BLOCK)) {
                return hasNearbyBlock(level, pos, Blocks.MAGMA_BLOCK, 2);
            }
            return false;
        }
        if (state.is(Blocks.MAGMA_BLOCK)) {
            return hasNearbyBlock(level, pos, Blocks.SOUL_FIRE, 2);
        }
        return false;
    }

    public static boolean isNearGeothermalVent(Level level, BlockPos center, int radius) {
        if (level == null || center == null || !isDeadEarth(level)) {
            return false;
        }
        int rSq = radius * radius;
        BlockPos.MutableBlockPos cursor = TL_HEARTH_CURSOR.get();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > rSq) {
                    continue;
                }
                for (int dy = -radius; dy <= radius; dy++) {
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (isGeothermalVentCore(level, cursor)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasNearbyBlock(Level level, BlockPos origin, Block target, int r) {
        BlockPos.MutableBlockPos check = TL_NEARBY_CURSOR.get();
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    check.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (level.isLoaded(check) && level.getBlockState(check).is(target)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static boolean isPersistentWarmBlock(BlockState state) {
        if (state.is(SecretFireBlocks.EMBER_LANTERN_BLOCK)) {
            return state.getValue(EmberLanternBlock.CHARGE_STAGE) > 0;
        }
        if (state.is(Blocks.SOUL_FIRE) || state.is(Blocks.SOUL_TORCH) || state.is(Blocks.SOUL_WALL_TORCH)) {
            return true;
        }
        if (state.is(Blocks.SOUL_CAMPFIRE)) {
            return !state.hasProperty(CampfireBlock.LIT) || state.getValue(CampfireBlock.LIT);
        }
        if (state.is(SecretFireBlocks.ANCIENT_ALTAR)) {
            return state.hasProperty(AncientAltarBlock.LIT) && state.getValue(AncientAltarBlock.LIT);
        }
        return false;
    }

    public static boolean isExtinguishableOrdinaryFire(BlockState state) {
        if (state.is(Blocks.TORCH) || state.is(Blocks.WALL_TORCH) || state.is(Blocks.FIRE)) {
            return true;
        }
        if (state.is(Blocks.CAMPFIRE)) {
            return !state.hasProperty(CampfireBlock.LIT) || state.getValue(CampfireBlock.LIT);
        }
        return false;
    }

    /**
     * Intercepts water bucket placement in Ölü Toprak (freezes instantly into PACKED_ICE / OBSIDIAN)
     * and schedules 20-tick extinguish when ordinary torches/campfires/flint-and-steel are placed.
     */
    public static InteractionResult onUseBlockInDeadEarth(
            ServerPlayer player,
            ServerLevel level,
            InteractionHand hand,
            BlockHitResult hit
    ) {
        if (!isDeadEarth(level)) {
            return InteractionResult.PASS;
        }
        ItemStack held = player.getItemInHand(hand);
        BlockPos placePos = hit.getBlockPos().relative(hit.getDirection());

        // Instant water freezing into PACKED_ICE (or OBSIDIAN next to magma/lava)
        if (held.is(Items.WATER_BUCKET) && level.isLoaded(placePos)) {
            BlockState targetState = level.getBlockState(placePos);
            if (targetState.isAir() || targetState.canBeReplaced()) {
                boolean nearThermal = hasAdjacentMagmaOrLava(level, placePos);
                Block frozen = nearThermal ? Blocks.OBSIDIAN : Blocks.PACKED_ICE;
                level.setBlockAndUpdate(placePos, frozen.defaultBlockState());
                level.sendParticles(
                        ParticleTypes.SMOKE,
                        placePos.getX() + 0.5, placePos.getY() + 0.85, placePos.getZ() + 0.5,
                        8, 0.25, 0.20, 0.25, 0.02
                );
                level.playSound(
                        null, placePos,
                        SoundEvents.BASALT_BREAK, SoundSource.BLOCKS,
                        0.95f, 0.58f
                );
                if (!player.isCreative()) {
                    player.setItemInHand(hand, new ItemStack(Items.BUCKET));
                }
                return InteractionResult.SUCCESS;
            }
        }

        // Schedule 20-tick (1.0s) sputter-out for ordinary torches, campfires, and flint-and-steel fire
        if (held.is(Items.TORCH) || held.is(Items.CAMPFIRE) || held.is(Items.FLINT_AND_STEEL) || held.is(Items.FIRE_CHARGE)) {
            long targetTick = level.getGameTime() + 20L;
            scheduleExtinguish(placePos, targetTick);
            scheduleExtinguish(hit.getBlockPos(), targetTick);
        }
        return InteractionResult.PASS;
    }

    private static boolean hasAdjacentMagmaOrLava(ServerLevel level, BlockPos pos) {
        int px = pos.getX();
        int py = pos.getY();
        int pz = pos.getZ();
        for (Direction dir : Direction.values()) {
            ADJ_CURSOR.set(px + dir.getStepX(), py + dir.getStepY(), pz + dir.getStepZ());
            if (!level.hasChunk(ADJ_CURSOR.getX() >> 4, ADJ_CURSOR.getZ() >> 4) || !level.isLoaded(ADJ_CURSOR)) {
                continue;
            }
            BlockState adj = level.getBlockState(ADJ_CURSOR);
            if (adj.is(Blocks.MAGMA_BLOCK) || adj.is(Blocks.LAVA)) {
                return true;
            }
        }
        return false;
    }

    public static void onWorldTick(ServerLevel level) {
        if (!isDeadEarth(level)) {
            return;
        }
        if (!level.players().isEmpty() && cachedMainHearthPos == null) {
            ensureMainHearthReady(level);
        }
        long now = level.getGameTime();
        snapshotPlayers(level.players());

        // 1. Periodically scan immediate vicinity of players for newly lit ordinary torches/fires/water
        if (now % 10L == 0L) {
            for (int pi = 0; pi < PLAYER_SCRATCH.size(); pi++) {
                ServerPlayer player = PLAYER_SCRATCH.get(pi);
                int bx = Mth.floor(player.getX());
                int by = Mth.floor(player.getY());
                int bz = Mth.floor(player.getZ());
                for (int dx = -6; dx <= 6; dx++) {
                    int wx = bx + dx;
                    for (int dz = -6; dz <= 6; dz++) {
                        int wz = bz + dz;
                        if (!level.hasChunk(wx >> 4, wz >> 4)) {
                            continue;
                        }
                        for (int dy = -3; dy <= 6; dy++) {
                            TICK_CURSOR.set(wx, by + dy, wz);
                            if (!level.isLoaded(TICK_CURSOR)) {
                                continue;
                            }
                            BlockState bs = level.getBlockState(TICK_CURSOR);
                            if (bs.is(Blocks.WATER)) {
                                Block frozen = hasAdjacentMagmaOrLava(level, TICK_CURSOR) ? Blocks.OBSIDIAN : Blocks.PACKED_ICE;
                                level.setBlockAndUpdate(TICK_CURSOR, frozen.defaultBlockState());
                                level.playSound(
                                        null, TICK_CURSOR,
                                        SecretFireSounds.DEAD_EARTH_ICE_CRACK, SoundSource.BLOCKS,
                                        SecretFireSounds.varyVolume(level.getRandom(), 0.42f),
                                        SecretFireSounds.varyPitch(level.getRandom(), 0.98f)
                                );
                            } else if (isExtinguishableOrdinaryFire(bs)) {
                                scheduleExtinguish(TICK_CURSOR, now + 20L);
                            } else if (player.isSprinting() && !player.isSpectator() && bs.is(SecretFireBlocks.CRYO_ICICLE)) {
                                com.secretfire.block.CryoIcicleBlock.scheduleCollapseWithWarning(level, TICK_CURSOR.immutable(), player);
                            } else if (isPressurizedPocketBlock(level, TICK_CURSOR, bs) && ((wx + wz + (int) (now / 10L)) & 3) == 0) {
                                level.sendParticles(
                                        ParticleTypes.SMOKE,
                                        wx + 0.5, by + dy + 0.85, wz + 0.5,
                                        2, 0.22, 0.15, 0.22, 0.015
                                );
                            }
                        }
                    }
                }
            }
        }

        // 2. Process 20-tick scheduled ordinary fire extinguishes (zero boxed Long or BlockPos.immutable allocations)
        synchronized (EXTINGUISH_LOCK) {
            if (!SCHEDULED_EXTINGUISH.isEmpty()) {
                ObjectIterator<Long2LongMap.Entry> it = SCHEDULED_EXTINGUISH.long2LongEntrySet().fastIterator();
                while (it.hasNext()) {
                    Long2LongMap.Entry entry = it.next();
                    if (now < entry.getLongValue()) {
                        continue;
                    }
                    long packed = entry.getLongKey();
                    it.remove();
                    EXTINGUISH_CURSOR.set(
                            BlockPos.getX(packed),
                            BlockPos.getY(packed),
                            BlockPos.getZ(packed)
                    );
                    if (!level.hasChunk(EXTINGUISH_CURSOR.getX() >> 4, EXTINGUISH_CURSOR.getZ() >> 4)
                            || !level.isLoaded(EXTINGUISH_CURSOR)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(EXTINGUISH_CURSOR);
                    if (!isExtinguishableOrdinaryFire(state)) {
                        continue;
                    }
                    if (state.is(Blocks.CAMPFIRE) && state.hasProperty(CampfireBlock.LIT)) {
                        level.setBlockAndUpdate(EXTINGUISH_CURSOR, state.setValue(CampfireBlock.LIT, false));
                    } else if (state.is(Blocks.TORCH) || state.is(Blocks.WALL_TORCH)) {
                        level.destroyBlock(EXTINGUISH_CURSOR, true);
                    } else {
                        level.setBlockAndUpdate(EXTINGUISH_CURSOR, Blocks.AIR.defaultBlockState());
                    }
                    level.sendParticles(
                            ParticleTypes.SMOKE,
                            EXTINGUISH_CURSOR.getX() + 0.5, EXTINGUISH_CURSOR.getY() + 0.45, EXTINGUISH_CURSOR.getZ() + 0.5,
                            9, 0.16, 0.22, 0.16, 0.02
                    );
                    level.playSound(null, EXTINGUISH_CURSOR, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.32f, 0.68f);
                }
            }
        }

        // 3. Player chilling / Portable Hearth relief & staggered arrival guidance every 10 ticks
        if (now % 10L == 0L) {
            boolean mainHearthLit = safeIsMainHearthRekindled();
            for (int pi = 0; pi < PLAYER_SCRATCH.size(); pi++) {
                ServerPlayer player = PLAYER_SCRATCH.get(pi);
                if (player.isCreative() || player.isSpectator() || !player.isAlive()) {
                    CHILL_EXPOSURE.remove(player.getUUID());
                    continue;
                }
                tickArrivalGuidance(player, now);
                // Refresh server warmth cache cleanly without removing/re-allocating entry
                WarmthCache sc = SERVER_WARMTH_CACHE.get(player.getUUID());
                if (sc != null) {
                    sc.gameTick = Long.MIN_VALUE;
                }
                if (now % 40L == 0L) {
                    int setPieces = getThermalArmorPieceCount(player);
                    if (setPieces >= 4) {
                        player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                                net.minecraft.world.effect.MobEffects.SPEED, 65, 0, true, false, true));
                        player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                                net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE, 65, 0, true, false, true));
                    }
                    if (hasSingularityAegis(player)) {
                        player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                                net.minecraft.world.effect.MobEffects.RESISTANCE, 65, 0, true, false, true));
                    }
                }
                boolean warm = isPlayerWarm(level, player, mainHearthLit)
                        || SurfaceMicroEventManager.isNearActiveGeyser(player);
                if (warm) {
                    CHILL_EXPOSURE.put(player.getUUID(), 0);
                    if (player.getTicksFrozen() > 0) {
                        player.setTicksFrozen(Math.max(0, player.getTicksFrozen() - 18));
                    }
                    continue;
                }

                int thermalPieces = getThermalArmorPieceCount(player);
                int baseChillStep = Math.max(1, 10 - thermalPieces * 3);
                String vow = SecretFireBridge.getCosmicVow(player.getUUID().toString());
                int chillStep = "wanderer".equals(vow) ? Math.max(1, baseChillStep / 2) : baseChillStep;
                float coldScale = com.secretfire.config.SecretFireConfig.get().getColdSeverityScale();
                if (coldScale <= 0.001f) {
                    // Cold severity 0%: pack authors get a hazard-free Planet 9 without losing the dimension.
                    CHILL_EXPOSURE.put(player.getUUID(), 0);
                    if (player.getTicksFrozen() > 0) {
                        player.setTicksFrozen(0);
                    }
                    continue;
                }
                if (coldScale != 1.0f) {
                    chillStep = Math.max(0, Math.round(chillStep * coldScale));
                }
                float biomeCold = getBiomeColdMultiplier(level, player.blockPosition());
                if (biomeCold != 1.0f) {
                    chillStep = Math.max(1, Math.round(chillStep * biomeCold));
                }
                if (chillStep == 0) {
                    CHILL_EXPOSURE.put(player.getUUID(), 0);
                    continue;
                }
                int nextChill = Mth.clamp(CHILL_EXPOSURE.getOrDefault(player.getUUID(), 0) + chillStep, 0, 400);
                CHILL_EXPOSURE.put(player.getUUID(), nextChill);

                // Sensory Feedback 1: Progressive frost vignette on viewport via ticksFrozen
                int targetFrozen = Mth.clamp(Math.round((nextChill / 260.0f) * player.getTicksRequiredToFreeze()), 0, player.getTicksRequiredToFreeze() + 30);
                player.setTicksFrozen(targetFrozen);

                // Sensory Feedback 2: Hypothermia movement slowness starts only after visual ice warning builds
                if (nextChill >= 280) {
                    player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 35, 1, true, false, false));
                } else if (nextChill >= 140) {
                    player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 35, 0, true, false, false));
                }

                // Single clean cold-onset alert only after leaving warmth & grace window
                if (nextChill >= 40 && FROST_HINT_SHOWN.add(player.getUUID())) {
                    player.sendOverlayMessage(
                            com.secretfire.text.Tx.c(
                                    "⟦secretfire.world.t067⟧"
                            ).withStyle(s -> s.withColor(0x9BE2FF))
                    );
                }

                // Sensory Feedback 3: Critical hypothermia breath ONLY when body warmth < 25% (chill >= 300/400),
                // with at least 14 seconds (280 ticks) cooldown and volume strictly <= 0.35f (no heartbeat spam).
                if (nextChill >= 300) {
                    long lastBreath = LAST_FROST_BREATH_TICK.getOrDefault(player.getUUID(), -1000L);
                    if (now - lastBreath >= 280L) {
                        LAST_FROST_BREATH_TICK.put(player.getUUID(), now);
                        float breathVol = Mth.clamp(SecretFireSounds.varyVolume(level.getRandom(), 0.30f), 0.20f, 0.35f);
                        float breathPitch = SecretFireSounds.varyPitch(level.getRandom(), 0.96f);
                        level.playSound(
                                null, player.getX(), player.getY() + 1.4, player.getZ(),
                                SecretFireSounds.FROST_BREATH, SoundSource.PLAYERS,
                                breathVol, breathPitch
                        );
                        level.sendParticles(
                                ParticleTypes.WHITE_ASH,
                                player.getX(), player.getY() + 1.35, player.getZ(),
                                3, 0.22, 0.20, 0.22, 0.008
                        );
                    }
                }
            }
        }

        // 4. Drain deferred Geothermal BasaltBack spawns safely on the ServerLevel main thread + low gravity
        com.secretfire.block.CryoIcicleBlock.tickPendingCollapses(level);
        drainPendingVentSpawns(level);
        DeadEarthNaturalPhenomenaManager.tick(level);
        if (com.secretfire.config.SecretFireConfig.get().enableSurfaceAmbientEvents) {
            SurfaceMicroEventManager.tick(level);
        }
        if (now % 20L == 0L && !PLAYER_SCRATCH.isEmpty()) {
            if (level.hasChunk(0, 0)) {
                MainHearthFeature.deduplicateWatchmen(level);
            }
            for (int pi = 0; pi < PLAYER_SCRATCH.size(); pi++) {
                ServerPlayer player = PLAYER_SCRATCH.get(pi);
                var box = player.getBoundingBox().inflate(48.0);
                for (LivingEntity living : level.getEntitiesOfClass(LivingEntity.class, box)) {
                    if (living instanceof Player || living instanceof com.secretfire.entity.EmberKnightBossEntity || !living.isAlive()) {
                        continue;
                    }
                    AttributeInstance grav = living.getAttribute(Attributes.GRAVITY);
                    if (grav != null && !grav.hasModifier(DEAD_EARTH_GRAVITY_ID)) {
                        grav.addTransientModifier(DEAD_EARTH_GRAVITY_MODIFIER);
                    }
                }
                if (now % 160L == 0L
                        && player.getY() <= DEEP_GEOTHERMAL_BASE_MAX_Y + 3
                        && !player.isCreative()
                        && !player.isSpectator()) {
                    trySpawnDeepGeothermalFauna(level, player);
                }
            }
        }
    }

    private static void trySpawnDeepGeothermalFauna(ServerLevel level, ServerPlayer player) {
        // Respect the server's monster spawning rule like vanilla natural spawning does.
        if (level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL
                || !level.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.SPAWN_MONSTERS)) {
            return;
        }
        AABB nearBox = player.getBoundingBox().inflate(24.0, 10.0, 24.0);
        int crustaceans = level.getEntitiesOfClass(com.secretfire.entity.IronSulfideCrustaceanEntity.class, nearBox).size();
        int basaltBacks = level.getEntitiesOfClass(BasaltBackEntity.class, nearBox).size();
        if (crustaceans + basaltBacks >= 3) {
            return;
        }
        var rng = level.getRandom();
        for (int attempt = 0; attempt < 8; attempt++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = 10.0 + rng.nextDouble() * 10.0;
            int sx = Mth.floor(player.getX() + Math.cos(ang) * dist);
            int sz = Mth.floor(player.getZ() + Math.sin(ang) * dist);
            if ((sx * sx + sz * sz) <= 36 * 36 || !level.hasChunk(sx >> 4, sz >> 4)) {
                continue;
            }
            int baseY = Mth.clamp(Mth.floor(player.getY()), 4, DEEP_GEOTHERMAL_BASE_MAX_Y);
            for (int dy = -4; dy <= 4; dy++) {
                int wy = Mth.clamp(baseY + dy, 3, DEEP_GEOTHERMAL_BASE_MAX_Y);
                TICK_CURSOR.set(sx, wy, sz);
                if (EmberLanternAnchorManager.isWithinSanctuary(level, TICK_CURSOR)) {
                    continue;
                }
                BlockPos floor = TICK_CURSOR.below();
                BlockState floorState = level.getBlockState(floor);
                if (!floorState.isAir()
                        && floorState.isRedstoneConductor(level, floor)
                        && level.getFluidState(floor).isEmpty()
                        && level.getFluidState(TICK_CURSOR).isEmpty()
                        && level.getBlockState(TICK_CURSOR).isAir()
                        && level.getBlockState(TICK_CURSOR.above()).isAir()) {
                    var biome = level.getBiome(TICK_CURSOR);
                    boolean nearMagma = com.secretfire.entity.IronSulfideCrustaceanEntity.isNearMagmaHeat(level, TICK_CURSOR, 6);
                    boolean allowCrustacean = nearMagma && !biome.is(FROZEN_METHANE_GLACIERS_BIOME_KEY);
                    if (allowCrustacean && crustaceans <= basaltBacks) {
                        var mob = SecretFireEntities.IRON_SULFIDE_CRUSTACEAN.create(level, EntitySpawnReason.NATURAL);
                        if (mob != null) {
                            mob.setPos(sx + 0.5, wy, sz + 0.5);
                            mob.setYRot(rng.nextFloat() * 360.0f);
                            level.addFreshEntity(mob);
                            return;
                        }
                    } else if (!biome.is(SULFUR_ASH_BASINS_BIOME_KEY)) {
                        var mob = SecretFireEntities.BASALT_BACK.create(level, EntitySpawnReason.NATURAL);
                        if (mob != null) {
                            mob.setPos(sx + 0.5, wy, sz + 0.5);
                            mob.setYRot(rng.nextFloat() * 360.0f);
                            level.addFreshEntity(mob);
                            return;
                        }
                    }
                }
            }
        }
    }

    private static void drainPendingVentSpawns(ServerLevel level) {
        if (PENDING_VENT_SPAWNS.isEmpty()) {
            return;
        }
        java.util.ArrayList<PendingBasaltBackSpawn> deferred = new java.util.ArrayList<>();
        int budget = 4;
        while (budget-- > 0) {
            PendingBasaltBackSpawn req = PENDING_VENT_SPAWNS.poll();
            if (req == null) {
                break;
            }
            BlockPos origin = req.ventOrigin();
            if (!level.hasChunk(origin.getX() >> 4, origin.getZ() >> 4) || !level.isLoaded(origin)) {
                deferred.add(req);
                continue;
            }
            double ox0 = origin.getX() + 0.5;
            double oy0 = origin.getY() + 1.0;
            double oz0 = origin.getZ() + 0.5;
            AABB existingBox = new AABB(ox0 - 8.0, oy0 - 5.0, oz0 - 8.0, ox0 + 8.0, oy0 + 5.0, oz0 + 8.0);
            int already = level.getEntitiesOfClass(BasaltBackEntity.class, existingBox).size();
            int toSpawn = Math.max(0, req.count() - already);
            var rng = level.getRandom();
            for (int i = 0; i < toSpawn; i++) {
                double ox = (i == 0 ? 2.2 : -2.2) + (rng.nextDouble() - 0.5) * 0.8;
                double oz = (i == 0 ? -1.8 : 1.8) + (rng.nextDouble() - 0.5) * 0.8;
                BlockPos spawnPos = BlockPos.containing(origin.getX() + 0.5 + ox, origin.getY() + 1.0, origin.getZ() + 0.5 + oz);
                if (!level.getBlockState(spawnPos).isAir() && level.getBlockState(spawnPos.above()).isAir()) {
                    spawnPos = spawnPos.above();
                }
                BasaltBackEntity creature = SecretFireEntities.BASALT_BACK.create(level, EntitySpawnReason.CHUNK_GENERATION);
                if (creature != null) {
                    creature.setPos(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5);
                    creature.setYRot(rng.nextFloat() * 360.0f);
                    level.addFreshEntity(creature);
                }
            }
        }
        if (!deferred.isEmpty()) {
            PENDING_VENT_SPAWNS.addAll(deferred);
        }
    }

    private static boolean safeIsMainHearthRekindled() {
        try {
            return SecretFireBridge.isMainHearthRekindled();
        } catch (UnsatisfiedLinkError ignored) {
            return false;
        }
    }
}
