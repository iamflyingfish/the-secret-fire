package com.secretfire.world;

import com.secretfire.mixin.TextDisplayAccessor;
import com.secretfire.network.FireSyncPayload;
import com.secretfire.particle.SecretFireParticles;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Manages temporary cosmic low-gravity fields around active Secret Fire blocks,
 * syncs core animation state to clients, and purges legacy Display entities from old saves.
 */
public final class CosmicEffectsManager {
    public static final String LEGACY_ORB_TAG = "secretfire_orb";
    public static final String LEGACY_WHISPER_TAG = "secretfire_whisper";
    private static final FontDescription WHISPER_FONT =
            new FontDescription.Resource(Identifier.fromNamespaceAndPath("secretfire", "whisper"));

    private static final Identifier COSMIC_GRAVITY_ID =
            Identifier.fromNamespaceAndPath("secretfire", "cosmic_gravity");
    private static final AttributeModifier COSMIC_GRAVITY_MODIFIER = new AttributeModifier(
            COSMIC_GRAVITY_ID,
            -0.65,
            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
    );

    private static final double PLAYER_GRAVITY_RADIUS_SQ = 16.0 * 16.0;
    private static final double SYNC_RANGE_SQ = 144.0 * 144.0;
    private static final double ITEM_MIN_DIST_SQ = 0.85 * 0.85;
    private static final double ITEM_MAX_DIST_SQ = 12.0 * 12.0;

    private record FireKey(ResourceKey<Level> dimension, BlockPos pos) {}

    private static final class TemporaryLight {
        final FireKey key;
        final double cx;
        final double cy;
        final double cz;
        long expiresAtTick;

        TemporaryLight(FireKey key, double cx, double cy, double cz, long expiresAtTick) {
            this.key = key;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.expiresAtTick = expiresAtTick;
        }
    }

    private static final Map<FireKey, Long> ACTIVE_FIRE_TIMES = new HashMap<>();
    private static final Set<FireKey> ACTIVE_GRAVITY_FIELDS = new HashSet<>();
    private static final Map<FireKey, TemporaryLight> TEMPORARY_LIGHTS = new HashMap<>();

    private CosmicEffectsManager() {
    }

    /**
     * Enables or disables the cosmic low-gravity field centered on a fire block.
     */
    public static void setGravityField(ServerLevel level, BlockPos firePos, boolean active) {
        if (level == null || firePos == null) {
            return;
        }
        FireKey key = new FireKey(level.dimension(), firePos.immutable());
        if (active) {
            boolean newlyTracked = !ACTIVE_FIRE_TIMES.containsKey(key);
            ACTIVE_FIRE_TIMES.putIfAbsent(key, level.getGameTime());
            ACTIVE_GRAVITY_FIELDS.add(key);
            if (newlyTracked) {
                syncFireToClients(level, firePos, true);
            }
        } else {
            ACTIVE_GRAVITY_FIELDS.remove(key);
        }
        reconcilePlayers(level);
    }

    /**
     * Disables cosmic low-gravity/aura effects around a still-burning Secret Fire without removing the fire block.
     */
    public static void clearCosmicEffects(ServerLevel level, BlockPos firePos) {
        FireKey key = new FireKey(level.dimension(), firePos.immutable());
        ACTIVE_GRAVITY_FIELDS.remove(key);
        reconcilePlayers(level);
    }

    /**
     * Immediately clears cosmic state and client fire tracking when a Secret Fire block has disappeared.
     */
    public static void clearAt(ServerLevel level, BlockPos firePos) {
        FireKey key = new FireKey(level.dimension(), firePos.immutable());
        ACTIVE_FIRE_TIMES.remove(key);
        ACTIVE_GRAVITY_FIELDS.remove(key);
        syncFireToClients(level, firePos, false);
        reconcilePlayers(level);
    }

    /**
     * Restores temporary light blocks and clears all cached dimension effects on server stop.
     */
    public static void clearAll(MinecraftServer server) {
        if (server != null) {
            for (TemporaryLight entry : TEMPORARY_LIGHTS.values()) {
                ServerLevel level = server.getLevel(entry.key.dimension());
                if (level != null && level.isLoaded(entry.key.pos())
                        && level.getBlockState(entry.key.pos()).is(Blocks.LIGHT)) {
                    level.removeBlock(entry.key.pos(), false);
                }
            }
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                AttributeInstance grav = player.getAttribute(Attributes.GRAVITY);
                if (grav != null && grav.hasModifier(COSMIC_GRAVITY_ID)) {
                    grav.removeModifier(COSMIC_GRAVITY_ID);
                }
            }
        }
        ACTIVE_FIRE_TIMES.clear();
        ACTIVE_GRAVITY_FIELDS.clear();
        TEMPORARY_LIGHTS.clear();
    }

    /**
     * Broadcasts an active Secret Fire's elapsed tick so clients render its subtle core pulse smoothly.
     */
    public static void syncFireToClients(ServerLevel level, BlockPos firePos, boolean active) {
        FireKey key = new FireKey(level.dimension(), firePos.immutable());
        long startTick = active
                ? ACTIVE_FIRE_TIMES.computeIfAbsent(key, k -> level.getGameTime())
                : ACTIVE_FIRE_TIMES.getOrDefault(key, level.getGameTime());
        long elapsed = active ? Math.max(0L, level.getGameTime() - startTick) : 0L;
        FireSyncPayload payload = new FireSyncPayload(key.pos(), active, elapsed);
        double cx = key.pos().getX() + 0.5;
        double cy = key.pos().getY() + 0.5;
        double cz = key.pos().getZ() + 0.5;
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(cx, cy, cz) <= SYNC_RANGE_SQ) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    /**
     * Returns true if the entity is a leftover world Display entity spawned by earlier mod builds
     * (either tagged, using secretfire:whisper font, or containing legacy Secret Fire whisper text).
     */
    public static boolean isLegacyDisplay(Entity entity) {
        if (!(entity instanceof Display display)) {
            return false;
        }
        if (display.entityTags().contains(LEGACY_ORB_TAG)
                || display.entityTags().contains(LEGACY_WHISPER_TAG)) {
            return true;
        }
        if (display instanceof Display.TextDisplay textDisplay) {
            return isSecretFireLegacyText(((TextDisplayAccessor) textDisplay).secretfire$getText());
        }
        return false;
    }

    private static boolean isSecretFireLegacyText(Component component) {
        if (component == null) {
            return false;
        }
        if (WHISPER_FONT.equals(component.getStyle().getFont())) {
            return true;
        }
        for (Component sibling : component.getSiblings()) {
            if (isSecretFireLegacyText(sibling)) {
                return true;
            }
        }
        String plain = component.getString();
        return plain != null && (plain.contains("Aradığın")
                || plain.contains("adım ötede")
                || plain.contains("Gizli Ateş"));
    }

    /**
     * Discards leftover TextDisplay/ItemDisplay entities from earlier versions stored in chunk NBT.
     */
    public static void discardIfLegacyDisplay(Entity entity) {
        if (isLegacyDisplay(entity)) {
            entity.remove(Entity.RemovalReason.DISCARDED);
        }
    }

    /**
     * Per-tick maintenance: purges extinguished fires, reconciles player gravity modifiers,
     * and applies gentle buoyancy to nearby dropped items.
     */
    public static void tick(ServerLevel level) {
        ResourceKey<Level> dim = level.dimension();

        Iterator<FireKey> fieldIt = ACTIVE_GRAVITY_FIELDS.iterator();
        while (fieldIt.hasNext()) {
            FireKey key = fieldIt.next();
            if (!key.dimension().equals(dim)) {
                continue;
            }
            if (!level.isLoaded(key.pos())) {
                fieldIt.remove();
                continue;
            }
            if (!level.getBlockState(key.pos()).is(Blocks.SOUL_FIRE)) {
                ACTIVE_FIRE_TIMES.remove(key);
                fieldIt.remove();
                syncFireToClients(level, key.pos(), false);
            }
        }

        if ((level.getGameTime() & 63L) == 0L && !ACTIVE_FIRE_TIMES.isEmpty()) {
            Iterator<FireKey> syncIt = ACTIVE_FIRE_TIMES.keySet().iterator();
            while (syncIt.hasNext()) {
                FireKey key = syncIt.next();
                if (!key.dimension().equals(dim)) {
                    continue;
                }
                if (level.isLoaded(key.pos())) {
                    if (!level.getBlockState(key.pos()).is(Blocks.SOUL_FIRE)) {
                        syncIt.remove();
                        syncFireToClients(level, key.pos(), false);
                    }
                    continue;
                }
                double cx = key.pos().getX() + 0.5;
                double cy = key.pos().getY() + 0.5;
                double cz = key.pos().getZ() + 0.5;
                boolean anyNear = false;
                for (ServerPlayer player : level.players()) {
                    if (player.distanceToSqr(cx, cy, cz) <= 256.0 * 256.0) {
                        anyNear = true;
                        break;
                    }
                }
                if (!anyNear) {
                    syncIt.remove();
                }
            }
        }

        reconcilePlayers(level);
        applyItemBuoyancy(level);
        tickTemporaryLights(level);
    }

    /**
     * Places a temporary level-15 invisible light block and floating golden orb near (x, y, z).
     */
    public static void placeTemporaryLight(ServerLevel level, double x, double y, double z, int durationTicks) {
        BlockPos base = BlockPos.containing(x, y, z);
        BlockPos targetPos = findAirSlot(level, base);
        if (targetPos == null) {
            return;
        }
        BlockState lightState = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15);
        level.setBlockAndUpdate(targetPos, lightState);
        FireKey key = new FireKey(level.dimension(), targetPos.immutable());
        long expires = level.getGameTime() + Math.max(20, durationTicks);
        TEMPORARY_LIGHTS.put(key, new TemporaryLight(
                key,
                targetPos.getX() + 0.5,
                targetPos.getY() + 0.5,
                targetPos.getZ() + 0.5,
                expires
        ));
    }

    private static BlockPos findAirSlot(ServerLevel level, BlockPos origin) {
        BlockPos[] candidates = new BlockPos[] {
                origin,
                origin.above(),
                origin.below(),
                origin.north(),
                origin.south(),
                origin.east(),
                origin.west()
        };
        for (BlockPos candidate : candidates) {
            if (!level.isInWorldBounds(candidate) || !level.isLoaded(candidate)) {
                continue;
            }
            BlockState state = level.getBlockState(candidate);
            if (state.isAir() || state.is(Blocks.LIGHT)) {
                return candidate;
            }
        }
        return null;
    }

    private static void tickTemporaryLights(ServerLevel level) {
        if (TEMPORARY_LIGHTS.isEmpty()) {
            return;
        }
        ResourceKey<Level> dim = level.dimension();
        long now = level.getGameTime();
        Iterator<Map.Entry<FireKey, TemporaryLight>> it = TEMPORARY_LIGHTS.entrySet().iterator();
        while (it.hasNext()) {
            TemporaryLight entry = it.next().getValue();
            if (!entry.key.dimension().equals(dim)) {
                continue;
            }
            BlockPos pos = entry.key.pos();
            if (!level.isLoaded(pos)) {
                continue;
            }
            if (now >= entry.expiresAtTick) {
                if (level.getBlockState(pos).is(Blocks.LIGHT)) {
                    level.removeBlock(pos, false);
                }
                level.sendParticles(
                        ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFE082),
                        entry.cx,
                        entry.cy,
                        entry.cz,
                        4,
                        0.08,
                        0.08,
                        0.08,
                        0.01
                );
                it.remove();
                continue;
            }
            if (!level.getBlockState(pos).is(Blocks.LIGHT)) {
                it.remove();
                continue;
            }
            if (now % 3 == 0) {
                int color = (now % 6 == 0) ? 0xFFFDF5 : 0xFFE082;
                double bob = Math.sin(now * 0.12 + pos.getX() * 0.7) * 0.08;
                level.sendParticles(
                        ColorParticleOption.create(SecretFireParticles.GLOW_ORB, color),
                        entry.cx,
                        entry.cy + bob,
                        entry.cz,
                        0,
                        0.0,
                        0.008,
                        0.0,
                        1.0
                );
                if (now % 9 == 0) {
                    double orbit = now * 0.22 + pos.getZ() * 0.5;
                    level.sendParticles(
                            ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5),
                            entry.cx + Math.cos(orbit) * 0.22,
                            entry.cy + bob + 0.06,
                            entry.cz + Math.sin(orbit) * 0.22,
                            0,
                            0.0,
                            0.015,
                            0.0,
                            1.0
                    );
                }
            }
        }
    }

    private static void reconcilePlayers(ServerLevel level) {
        ResourceKey<Level> dim = level.dimension();
        boolean anyFieldInDim = false;
        for (FireKey key : ACTIVE_GRAVITY_FIELDS) {
            if (key.dimension().equals(dim)) {
                anyFieldInDim = true;
                break;
            }
        }
        for (ServerPlayer player : level.players()) {
            AttributeInstance grav = player.getAttribute(Attributes.GRAVITY);
            if (grav == null) {
                continue;
            }
            boolean insideAny = false;
            if (anyFieldInDim) {
                for (FireKey key : ACTIVE_GRAVITY_FIELDS) {
                    if (!key.dimension().equals(dim)) {
                        continue;
                    }
                    double dx = player.getX() - (key.pos().getX() + 0.5);
                    double dy = player.getY() - (key.pos().getY() + 0.5);
                    double dz = player.getZ() - (key.pos().getZ() + 0.5);
                    if (dx * dx + dy * dy + dz * dz <= PLAYER_GRAVITY_RADIUS_SQ) {
                        insideAny = true;
                        break;
                    }
                }
            }

            if (insideAny) {
                if (!grav.hasModifier(COSMIC_GRAVITY_ID)) {
                    grav.addTransientModifier(COSMIC_GRAVITY_MODIFIER);
                }
            } else if (grav.hasModifier(COSMIC_GRAVITY_ID)) {
                grav.removeModifier(COSMIC_GRAVITY_ID);
            }
        }
    }

    private static void applyItemBuoyancy(ServerLevel level) {
        if (ACTIVE_GRAVITY_FIELDS.isEmpty()) {
            return;
        }
        ResourceKey<Level> dim = level.dimension();
        for (FireKey key : ACTIVE_GRAVITY_FIELDS) {
            if (!key.dimension().equals(dim) || !level.isLoaded(key.pos())) {
                continue;
            }
            BlockPos firePos = key.pos();
            double cx = firePos.getX() + 0.5;
            double cy = firePos.getY() + 0.5;
            double cz = firePos.getZ() + 0.5;

            AABB box = new AABB(firePos).inflate(12.0);
            List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, box);
            for (ItemEntity item : items) {
                if (!item.isAlive()) {
                    continue;
                }
                double dx = item.getX() - cx;
                double dy = item.getY() - cy;
                double dz = item.getZ() - cz;
                double distSq = dx * dx + dy * dy + dz * dz;
                // Skip items thrown directly into the fire core so catalyst detection stays crisp.
                if (distSq < ITEM_MIN_DIST_SQ || distSq > ITEM_MAX_DIST_SQ) {
                    continue;
                }
                if (item.getY() > firePos.getY() + 2.4) {
                    continue;
                }

                Vec3 vel = item.getDeltaMovement();
                double nextVy = item.onGround()
                        ? 0.045
                        : Math.max(-0.03, Math.min(0.06, vel.y + 0.028));
                item.setDeltaMovement(vel.x * 0.96, nextVy, vel.z * 0.96);
                item.needsSync = true;
                if ((level.getGameTime() + item.getId()) % 6 == 0) {
                    level.sendParticles(
                            ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFE082),
                            item.getX(),
                            item.getY() + 0.08,
                            item.getZ(),
                            0,
                            0.0,
                            0.025,
                            0.0,
                            1.0
                    );
                }
            }
        }
    }
}
