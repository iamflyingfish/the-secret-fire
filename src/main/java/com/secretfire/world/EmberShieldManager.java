package com.secretfire.world;

import com.secretfire.entity.EmberKnightBossEntity;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.nativebridge.SecretFireBridge.ModCommand;
import com.secretfire.network.BossCombatFxPayload;
import com.secretfire.network.ShieldImpactPayload;
import com.secretfire.network.ShieldStatePayload;
import com.secretfire.particle.SecretFireParticles;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages active "Ak Siper" spherical light shields for Seyyar Fener bearers:
 * - Bond-tiered protective radius (1.65 / 1.85 / 2.10), hold cost, projectile reflection, & Regen aura
 * - 7-tick "Şafak Parlaması" perfect parry (+5 charge, 4.0-block Blindness + knockback, white shock ring)
 * - Absorption counter (>= 3 blocked hits releases a 3.5-block horizontal golden fire wave on release)
 * - Allied player & pet protection + 40-tick Poison/Wither/Slowness purification inside the dome
 */
public final class EmberShieldManager {
    public static final double DOME_RADIUS = 1.65;
    public static final double REPULSION_RADIUS = 1.85;
    public static final double ACTIVATION_BLAST_RADIUS = 2.8;
    public static final double CENTER_Y_OFFSET = 1.05;
    public static final int MIN_CHARGE = 15;
    public static final int ACTIVATION_COST = 15;
    public static final int HOLD_DRAIN_PER_SECOND = 3;
    public static final int MELEE_BLOCK_COST = 2;
    public static final int EXPLOSION_BLOCK_COST = 5;

    private static final long PARRY_WINDOW_TICKS = 7L;
    private static final int PARRY_CHARGE_GAIN = 5;
    private static final double PARRY_RADIUS = 4.0;
    private static final double PARRY_RADIUS_SQ = PARRY_RADIUS * PARRY_RADIUS;
    private static final int PARRY_BLINDNESS_TICKS = 40;
    private static final int DISCHARGE_MIN_HITS = 3;
    private static final double DISCHARGE_RADIUS = 3.5;
    private static final double DISCHARGE_RADIUS_SQ = DISCHARGE_RADIUS * DISCHARGE_RADIUS;
    private static final long CLEANSE_INTERVAL_TICKS = 40L;
    private static final double ACTIVATION_BLAST_SQ = ACTIVATION_BLAST_RADIUS * ACTIVATION_BLAST_RADIUS;
    private static final float SEARING_LIGHT_DAMAGE = 1.5f;
    private static final long MOB_SEAR_INTERVAL_TICKS = 10L;
    private static final long MELEE_REACT_COOLDOWN_TICKS = 4L;

    private static final Map<UUID, ShieldSession> ACTIVE_SHIELDS = new ConcurrentHashMap<>();

    private EmberShieldManager() {
    }

    public static void clearAll(MinecraftServer server) {
        if (server != null) {
            for (UUID uuid : ACTIVE_SHIELDS.keySet()) {
                ServerPlayer holder = server.getPlayerList().getPlayer(uuid);
                if (holder != null) {
                    broadcastDeactivateToAll(server, holder.getId());
                }
            }
        }
        ACTIVE_SHIELDS.clear();
    }

    public static boolean isShieldActive(ServerPlayer player) {
        return player != null && ACTIVE_SHIELDS.containsKey(player.getUUID());
    }

    public static int getHoldDrainPerSec(ServerPlayer player) {
        if (player == null) {
            return HOLD_DRAIN_PER_SECOND;
        }
        ShieldSession session = ACTIVE_SHIELDS.get(player.getUUID());
        return session != null ? session.holdCostPerSec : HOLD_DRAIN_PER_SECOND;
    }

    public static boolean shouldCancelDamage(LivingEntity entity, DamageSource source) {
        if (entity == null || !(entity.level() instanceof ServerLevel level)) {
            return false;
        }

        ShieldMatch match = findProtectingShield(entity, source);
        if (match == null) {
            return false;
        }
        ServerPlayer holder = match.holder;
        ShieldSession session = match.session;

        boolean isFire = source.is(DamageTypeTags.IS_FIRE);
        boolean isExplosion = source.is(DamageTypeTags.IS_EXPLOSION);
        boolean isProjectile = source.is(DamageTypeTags.IS_PROJECTILE);
        LivingEntity attacker = resolveAttacker(source, entity);

        if (!isFire && !isExplosion && !isProjectile && attacker == null) {
            return false;
        }

        Vec3 center = new Vec3(holder.getX(), holder.getY() + CENTER_Y_OFFSET, holder.getZ());
        long now = level.getGameTime();
        String vow = SecretFireBridge.getCosmicVow(holder.getUUID().toString());
        long parryWindow = "protector".equals(vow) ? (PARRY_WINDOW_TICKS + 5L) : PARRY_WINDOW_TICKS;
        boolean inParryWindow = (now - session.activatedTick) <= parryWindow;

        Vec3 origin = source.getSourcePosition() != null
                ? source.getSourcePosition()
                : (attacker != null ? attacker.getBoundingBox().getCenter() : entity.getBoundingBox().getCenter());
        Vec3 rel = origin.subtract(center);
        Vec3 normal = rel.lengthSqr() > 1.0E-4 ? rel.normalize() : holder.getLookAngle().normalize();
        Vec3 impactPoint = center.add(normal.scale(session.domeRadius));

        if (inParryWindow) {
            triggerParry(level, holder, session, center, impactPoint, normal, attacker);
            if (attacker != null && attacker.isAlive() && attacker != holder) {
                pushLivingOutward(attacker, center, 1.65, 0.45);
                if (attacker instanceof EmberKnightBossEntity boss) {
                    float clashSpike = boss.isWithinStrikeStartParryWindow() ? 48.0f : 34.0f;
                    boss.addThermalInstability(level, clashSpike, holder);
                    boss.damagePosture(level, 34.0f, holder);
                    boss.onAkSiperParried(level, holder);
                    sendBossClashFx(level, holder, impactPoint, true);
                }
            }
            if (isFire) {
                entity.clearFire();
            }
            return true;
        }

        if (isExplosion) {
            session.absorbedHits++;
            emitImpact(level, center, impactPoint, normal, false);

            if (attacker != null && attacker.isAlive() && attacker != holder) {
                pushLivingOutward(attacker, center, 1.45, 0.42);
                attacker.igniteForSeconds(2.0f);
                attacker.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 20, 2, false, false, false));
                if (attacker instanceof EmberKnightBossEntity boss) {
                    boss.damagePosture(level, 20.0f, holder);
                    boss.notifyAkSiperBlocked(level, holder);
                    sendBossClashFx(level, holder, impactPoint, false);
                }
            }
            drainShieldCharge(level, holder, EXPLOSION_BLOCK_COST);
            return true;
        }

        if (attacker != null && attacker != holder) {
            long lastReact = session.lastMeleeBlockTick.getOrDefault(attacker.getId(), Long.MIN_VALUE);
            if (now - lastReact >= MELEE_REACT_COOLDOWN_TICKS) {
                session.lastMeleeBlockTick.put(attacker.getId(), now);
                session.absorbedHits++;

                emitImpact(level, center, impactPoint, normal, false);

                if (attacker.isAlive()) {
                    pushLivingOutward(attacker, center, 1.35, 0.36);
                    attacker.igniteForSeconds(2.0f);
                    attacker.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 16, 2, false, false, false));
                    if (attacker instanceof EmberKnightBossEntity boss) {
                        boss.damagePosture(level, 20.0f, holder);
                        boss.notifyAkSiperBlocked(level, holder);
                        if (boss.isLockdownProtocolActive()) {
                            boss.weakenOrSeverLockdownTether(level, 46.0f, holder);
                        }
                        sendBossClashFx(level, holder, impactPoint, false);
                    }
                }
                drainShieldCharge(level, holder, MELEE_BLOCK_COST);
            }
            return true;
        }

        if (isProjectile) {
            session.absorbedHits++;
            emitImpact(level, center, impactPoint, normal, false);
            return true;
        }

        if (isFire) {
            entity.clearFire();
        }
        return true;
    }

    private static ShieldMatch findProtectingShield(LivingEntity entity, DamageSource source) {
        if (entity instanceof ServerPlayer self && hasValidShieldConditions(self)) {
            ShieldSession own = ACTIVE_SHIELDS.get(self.getUUID());
            if (own != null) {
                return new ShieldMatch(self, own);
            }
        }
        if (ACTIVE_SHIELDS.isEmpty() || !(entity.level() instanceof ServerLevel level)) {
            return null;
        }
        Vec3 entityPos = entity.getBoundingBox().getCenter();
        for (Map.Entry<UUID, ShieldSession> entry : ACTIVE_SHIELDS.entrySet()) {
            ServerPlayer holder = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (holder == null || holder == entity || holder.level() != level || !hasValidShieldConditions(holder)) {
                continue;
            }
            if (!isFriendlyProtectedEntity(holder, entity, source)) {
                continue;
            }
            ShieldSession session = entry.getValue();
            Vec3 center = new Vec3(holder.getX(), holder.getY() + CENTER_Y_OFFSET, holder.getZ());
            if (entityPos.distanceToSqr(center) <= session.domeRadius * session.domeRadius) {
                return new ShieldMatch(holder, session);
            }
        }
        return null;
    }

    private static boolean isFriendlyProtectedEntity(ServerPlayer holder, LivingEntity entity, DamageSource source) {
        if (entity == holder) {
            return true;
        }
        if (source != null && source.getEntity() == holder) {
            return false;
        }
        if (entity instanceof ServerPlayer otherPlayer) {
            return holder.getTeam() == null || otherPlayer.isAlliedTo(holder);
        }
        if (entity instanceof TamableAnimal tame) {
            if (!tame.isTame()) {
                return false;
            }
            LivingEntity owner = tame.getOwner();
            return owner == holder || (owner instanceof ServerPlayer p && (holder.getTeam() == null || p.isAlliedTo(holder)));
        }
        if (entity instanceof OwnableEntity ownable) {
            LivingEntity owner = ownable.getOwner();
            return owner == holder;
        }
        return false;
    }

    private static LivingEntity resolveAttacker(DamageSource source, LivingEntity defender) {
        if (source.getEntity() instanceof LivingEntity living && living != defender) {
            return living;
        }
        if (source.getDirectEntity() instanceof LivingEntity direct && direct != defender) {
            return direct;
        }
        return null;
    }

    private static ItemStack findActiveLanternStack(ServerPlayer player) {
        ItemStack stack = player.getItemInHand(player.getUsedItemHand());
        if (stack.getItem() instanceof EmberLanternItem) {
            return stack;
        }
        if (player.getMainHandItem().getItem() instanceof EmberLanternItem) {
            return player.getMainHandItem();
        }
        if (player.getOffhandItem().getItem() instanceof EmberLanternItem) {
            return player.getOffhandItem();
        }
        return ItemStack.EMPTY;
    }

    private static void triggerParry(
            ServerLevel level,
            ServerPlayer holder,
            ShieldSession session,
            Vec3 center,
            Vec3 impactPoint,
            Vec3 normal
    ) {
        triggerParry(level, holder, session, center, impactPoint, normal, null);
    }

    private static void triggerParry(
            ServerLevel level,
            ServerPlayer holder,
            ShieldSession session,
            Vec3 center,
            Vec3 impactPoint,
            Vec3 normal,
            LivingEntity directAttacker
    ) {
        if (session.parryTriggered) {
            emitImpact(level, center, impactPoint, normal, true);
            return;
        }
        session.parryTriggered = true;

        ItemStack stack = findActiveLanternStack(holder);
        if (!stack.isEmpty()) {
            int nextCharge = Math.min(EmberLanternItem.MAX_CHARGE, EmberLanternItem.getCharge(stack) + PARRY_CHARGE_GAIN);
            EmberLanternItem.setCharge(stack, nextCharge);
            holder.getInventory().setChanged();
        }

        String parryJson = SecretFireBridge.onLanternShieldParry(
                impactPoint.x,
                impactPoint.y,
                impactPoint.z,
                center.x,
                center.y,
                center.z
        );
        List<ModCommand> parryCmds = SecretFireBridge.parseCommands(parryJson);
        if (!parryCmds.isEmpty()) {
            CommandExecutor.executeAll(level, parryCmds);
        }

        AABB parryBox = AABB.ofSize(center, PARRY_RADIUS * 2.2, PARRY_RADIUS * 2.2, PARRY_RADIUS * 2.2);
        for (Monster monster : level.getEntitiesOfClass(Monster.class, parryBox)) {
            if (!monster.isAlive() || monster.distanceToSqr(center) > PARRY_RADIUS_SQ) {
                continue;
            }
            pushLivingOutward(monster, center, 1.65, 0.48);
            monster.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, PARRY_BLINDNESS_TICKS, 0, false, false, true));
            if (monster instanceof EmberKnightBossEntity boss && monster != directAttacker) {
                boss.damagePosture(level, 34.0f, holder);
                sendBossClashFx(level, holder, impactPoint, true);
            }
        }

        // Oriented 3D tangent parry halo at impactPoint + radial dawn shock-ring on the ground
        ColorParticleOption ivorySpark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption goldOrb = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFE082);
        Vec3 refUp = Math.abs(normal.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
        Vec3 tangentA = normal.cross(refUp).normalize();
        Vec3 tangentB = normal.cross(tangentA).normalize();
        for (int i = 0; i < 14; i++) {
            double ang = (i / 14.0) * Math.PI * 2.0;
            Vec3 tangent = tangentA.scale(Math.cos(ang)).add(tangentB.scale(Math.sin(ang)));
            Vec3 p = impactPoint.add(tangent.scale(0.18));
            Vec3 v = tangent.scale(0.24).add(normal.scale(0.10));
            level.sendParticles(ivorySpark, p.x, p.y, p.z, 0, v.x, v.y, v.z, 1.0);
        }
        double groundY = holder.getY() + 0.14;
        for (int i = 0; i < 16; i++) {
            double ang = (i / 16.0) * Math.PI * 2.0;
            double cos = Math.cos(ang);
            double sin = Math.sin(ang);
            level.sendParticles(goldOrb, center.x + cos * 0.65, groundY, center.z + sin * 0.65,
                    0, cos * 0.28, 0.03, sin * 0.28, 1.0);
        }

        sendImpactPayload(level, center, impactPoint, normal, true);
    }

    private static void drainShieldCharge(ServerLevel level, ServerPlayer player, int amount) {
        if (amount <= 0) {
            return;
        }
        ItemStack stack = findActiveLanternStack(player);
        if (stack.isEmpty()) {
            return;
        }
        int nextCharge = Math.max(0, EmberLanternItem.getCharge(stack) - amount);
        EmberLanternItem.setCharge(stack, nextCharge);
        player.getInventory().setChanged();
        if (nextCharge <= 0) {
            deactivate(level, player, false);
            player.stopUsingItem();
        }
    }

    public static void activate(ServerLevel level, ServerPlayer player, int chargeBeforeSpend) {
        UUID uuid = player.getUUID();
        String uuidStr = uuid.toString();
        long now = level.getGameTime();

        double rawRadius = SecretFireBridge.getShieldRadius(uuidStr);
        double domeRadius = rawRadius > 0.5 ? rawRadius : DOME_RADIUS;
        int rawHoldCost = SecretFireBridge.getShieldHoldCostPerSec(uuidStr);
        int holdCostPerSec = rawHoldCost > 0 ? rawHoldCost : HOLD_DRAIN_PER_SECOND;
        boolean reflectProjectiles = SecretFireBridge.canShieldReflect(uuidStr);
        boolean regenAura = SecretFireBridge.hasShieldRegenAura(uuidStr);

        ACTIVE_SHIELDS.put(uuid, new ShieldSession(now, domeRadius, holdCostPerSec, reflectProjectiles, regenAura, level.dimension().identifier().toString()));

        player.clearFire();

        String json = SecretFireBridge.onLanternShieldActivate(
                uuidStr,
                chargeBeforeSpend,
                player.getX(),
                player.getY(),
                player.getZ()
        );
        List<ModCommand> cmds = SecretFireBridge.parseCommands(json);
        if (!cmds.isEmpty()) {
            CommandExecutor.executeAll(level, cmds);
        }

        // Initial 2.8-block outward blast against nearby hostile mobs + crisp ground ward ring
        Vec3 center = new Vec3(player.getX(), player.getY() + CENTER_Y_OFFSET, player.getZ());
        ColorParticleOption activateGold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFE082);
        double groundY = player.getY() + 0.12;
        for (int i = 0; i < 14; i++) {
            double ang = (i / 14.0) * Math.PI * 2.0;
            level.sendParticles(activateGold, center.x + Math.cos(ang) * 0.5, groundY, center.z + Math.sin(ang) * 0.5,
                    0, Math.cos(ang) * 0.22, 0.025, Math.sin(ang) * 0.22, 1.0);
        }
        AABB blastBox = AABB.ofSize(center, ACTIVATION_BLAST_RADIUS * 2.2, ACTIVATION_BLAST_RADIUS * 2.2, ACTIVATION_BLAST_RADIUS * 2.2);
        for (Monster monster : level.getEntitiesOfClass(Monster.class, blastBox)) {
            if (!monster.isAlive() || monster.distanceToSqr(center) > ACTIVATION_BLAST_SQ) {
                continue;
            }
            pushLivingOutward(monster, center, 1.15, 0.36);
            monster.igniteForSeconds(2.0f);
        }

        broadcastState(level, player, true, (float) domeRadius);
    }

    public static void deactivate(ServerLevel level, ServerPlayer player) {
        deactivate(level, player, false);
    }

    public static void deactivate(ServerLevel level, ServerPlayer player, boolean triggerDischarge) {
        if (player == null) {
            return;
        }
        ShieldSession session = ACTIVE_SHIELDS.remove(player.getUUID());
        if (session == null) {
            return;
        }
        if (triggerDischarge
                && session.absorbedHits >= DISCHARGE_MIN_HITS
                && player.isAlive()
                && !player.isRemoved()) {
            Vec3 center = new Vec3(player.getX(), player.getY() + CENTER_Y_OFFSET, player.getZ());
            AABB dischargeBox = AABB.ofSize(center, DISCHARGE_RADIUS * 2.2, DISCHARGE_RADIUS * 2.0, DISCHARGE_RADIUS * 2.2);
            for (Monster monster : level.getEntitiesOfClass(Monster.class, dischargeBox)) {
                if (!monster.isAlive() || monster.distanceToSqr(center) > DISCHARGE_RADIUS_SQ) {
                    continue;
                }
                pushLivingOutward(monster, center, 1.60, 0.44);
                monster.igniteForSeconds(4.0f);
                monster.hurtServer(level, level.damageSources().inFire(), 4.0f);
            }
            String dischargeJson = SecretFireBridge.onLanternShieldDischarge(player.getX(), player.getY(), player.getZ());
            List<ModCommand> dischargeCmds = SecretFireBridge.parseCommands(dischargeJson);
            if (!dischargeCmds.isEmpty()) {
                CommandExecutor.executeAll(level, dischargeCmds);
            }
            ColorParticleOption dischargeAmber = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
            ColorParticleOption dischargeIvory = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
            double waveY = player.getY() + 0.35;
            for (int i = 0; i < 20; i++) {
                double ang = (i / 20.0) * Math.PI * 2.0;
                double cos = Math.cos(ang);
                double sin = Math.sin(ang);
                level.sendParticles(dischargeAmber, center.x + cos * 0.75, waveY, center.z + sin * 0.75,
                        0, cos * 0.34, 0.03, sin * 0.34, 1.0);
                if ((i & 1) == 0) {
                    level.sendParticles(dischargeIvory, center.x + cos * 0.6, waveY + 0.35, center.z + sin * 0.6,
                            0, cos * 0.38, 0.05, sin * 0.38, 1.0);
                }
            }
            sendImpactPayload(level, center, new Vec3(center.x, player.getY() + 1.0, center.z), new Vec3(0.0, 1.0, 0.0), true);
            ThermalFieldManager.triggerThermalFlash(level, center, 14.0f);
        }
        broadcastDeactivateToAll(level.getServer(), player.getId());
    }

    public static void onPlayerDisconnect(ServerPlayer player) {
        if (player != null && ACTIVE_SHIELDS.remove(player.getUUID()) != null
                && player.level() instanceof ServerLevel sl) {
            // Observers keyed the dome by entity id; without this it lingered on their screens.
            broadcastDeactivateToAll(sl.getServer(), player.getId());
        }
    }

    /**
     * Immediately clears any active Ak Siper session for {@code player}, cancels lingering lantern use,
     * and broadcasts a hard deactivate reset ({@code radius = 0.0f}) to the player and observers.
     */
    public static void forceResetPlayer(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ACTIVE_SHIELDS.remove(player.getUUID());
        if (player.isUsingItem() && player.getUseItem().getItem() instanceof EmberLanternItem) {
            player.stopUsingItem();
        }
        ShieldStatePayload resetPayload = new ShieldStatePayload(player.getId(), false, 0.0f);
        ServerPlayNetworking.send(player, resetPayload);
        if (player.level() instanceof ServerLevel sl) {
            broadcastDeactivateToAll(sl.getServer(), player.getId());
        }
    }

    /**
     * END_SERVER_TICK validation: enforces all 4 active-shield conditions across the entire server
     * (alive & online, Seyyar Fener in main/off-hand, ember_charge > 0, and actively using item).
     */
    public static void validateAllActiveShields(MinecraftServer server) {
        if (server == null || ACTIVE_SHIELDS.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<UUID, ShieldSession>> it = ACTIVE_SHIELDS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ShieldSession> entry = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (!hasValidShieldConditions(player)) {
                it.remove();
                if (player != null) {
                    if (player.isUsingItem() && player.getUseItem().getItem() instanceof EmberLanternItem) {
                        player.stopUsingItem();
                    }
                    broadcastDeactivateToAll(server, player.getId());
                }
            }
        }
    }

    private static boolean hasValidShieldConditions(ServerPlayer player) {
        if (player == null || player.isRemoved() || !player.isAlive() || !player.isUsingItem()) {
            return false;
        }
        ItemStack activeHandStack = player.getItemInHand(player.getUsedItemHand());
        ItemStack main = player.getMainHandItem();
        ItemStack off = player.getOffhandItem();
        boolean lanternInHand = (main.getItem() instanceof EmberLanternItem && EmberLanternItem.getCharge(main) > 0)
                || (off.getItem() instanceof EmberLanternItem && EmberLanternItem.getCharge(off) > 0);
        return lanternInHand
                && activeHandStack.getItem() instanceof EmberLanternItem
                && EmberLanternItem.getCharge(activeHandStack) > 0;
    }

    public static void tick(ServerLevel level) {
        if (ACTIVE_SHIELDS.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        Iterator<Map.Entry<UUID, ShieldSession>> it = ACTIVE_SHIELDS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ShieldSession> entry = it.next();
            UUID uuid = entry.getKey();
            ShieldSession session = entry.getValue();
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(uuid);
            if (!hasValidShieldConditions(player)) {
                it.remove();
                if (player != null) {
                    if (player.isUsingItem() && player.getUseItem().getItem() instanceof EmberLanternItem) {
                        player.stopUsingItem();
                    }
                    broadcastDeactivateToAll(level.getServer(), player.getId());
                }
                continue;
            }
            if (player.level() != level) {
                continue;
            }
            if (!session.lastDimensionKey.equals(level.dimension().identifier().toString())) {
                it.remove();
                if (player.isUsingItem() && player.getUseItem().getItem() instanceof EmberLanternItem) {
                    player.stopUsingItem();
                }
                broadcastDeactivateToAll(level.getServer(), player.getId());
                continue;
            }

            if (player.getRemainingFireTicks() > 0) {
                player.clearFire();
            }
            if ((now & 63L) == 0L) {
                long cutoff = now - 200L;
                session.lastMobBurnTick.values().removeIf(t -> t < cutoff);
                session.lastMeleeBlockTick.values().removeIf(t -> t < cutoff);
                session.recentlyDeflectedTick.values().removeIf(t -> t < cutoff);
            }

            ItemStack lantern = findActiveLanternStack(player);
            int currentCharge = lantern.isEmpty() ? 0 : EmberLanternItem.getCharge(lantern);
            double domeRadius = session.domeRadius;
            double repulsionRadius = Math.max(REPULSION_RADIUS, domeRadius + 0.15);
            double repulsionRadiusSq = repulsionRadius * repulsionRadius;
            Vec3 center = new Vec3(player.getX(), player.getY() + CENTER_Y_OFFSET, player.getZ());

            // 1. Rust periodic dome resonance, low-charge audio tension, & ambient light sparks
            String tickJson = SecretFireBridge.onLanternShieldTick(
                    player.getX(),
                    player.getY(),
                    player.getZ(),
                    now,
                    currentCharge,
                    domeRadius
            );
            List<ModCommand> tickCmds = SecretFireBridge.parseCommands(tickJson);
            if (!tickCmds.isEmpty()) {
                CommandExecutor.executeAll(level, tickCmds);
            }

            // 2. Purification aura every 40 ticks (2s) + Tier-3 Regeneration I inside the dome
            boolean cleanseTick = (now - session.activatedTick) % CLEANSE_INTERVAL_TICKS == 0L;
            if (cleanseTick || session.regenAura) {
                AABB auraBox = AABB.ofSize(center, domeRadius * 2.2, domeRadius * 2.2, domeRadius * 2.2);
                double domeRadiusSq = domeRadius * domeRadius;
                for (LivingEntity ally : level.getEntitiesOfClass(LivingEntity.class, auraBox)) {
                    if (!ally.isAlive() || !isFriendlyProtectedEntity(player, ally, null)) {
                        continue;
                    }
                    if (ally != player && ally.getBoundingBox().getCenter().distanceToSqr(center) > domeRadiusSq) {
                        continue;
                    }
                    if (cleanseTick) {
                        boolean cleansed = ally.removeEffect(MobEffects.POISON)
                                | ally.removeEffect(MobEffects.WITHER)
                                | ally.removeEffect(MobEffects.SLOWNESS);
                        if (cleansed) {
                            ColorParticleOption cleanseSpark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
                            level.sendParticles(cleanseSpark, ally.getX(), ally.getY() + ally.getBbHeight() * 0.5, ally.getZ(), 6, 0.25, 0.35, 0.25, 0.03);
                        }
                    }
                    if (session.regenAura && (!ally.hasEffect(MobEffects.REGENERATION) || cleanseTick)) {
                        ally.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 55, 0, true, false, true));
                        if (cleanseTick && ally != player) {
                            ColorParticleOption wardGlow = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFE082);
                            level.sendParticles(wardGlow, ally.getX(), ally.getY() + ally.getBbHeight() * 0.5, ally.getZ(), 3, 0.2, 0.25, 0.2, 0.02);
                        }
                    }
                }
            }

            // 3. Physical outward repulsion & light searing damage on hostile Monsters
            AABB mobBox = AABB.ofSize(center, (repulsionRadius + 0.6) * 2.0, (repulsionRadius + 0.8) * 2.0, (repulsionRadius + 0.6) * 2.0);
            for (Monster monster : level.getEntitiesOfClass(Monster.class, mobBox)) {
                if (!monster.isAlive()) {
                    continue;
                }
                Vec3 mobCenter = monster.getBoundingBox().getCenter();
                double dx = mobCenter.x - center.x;
                double dz = mobCenter.z - center.z;
                double horizDistSq = dx * dx + dz * dz;
                double distSq = mobCenter.distanceToSqr(center);
                boolean insideRepulsion = monster instanceof EmberKnightBossEntity
                        ? distSq <= (domeRadius * 0.90) * (domeRadius * 0.90)
                        : (distSq <= repulsionRadiusSq
                                || (horizDistSq <= repulsionRadiusSq && Math.abs(mobCenter.y - center.y) <= repulsionRadius + 0.5));
                if (insideRepulsion) {
                    pushLivingOutward(monster, center, monster instanceof EmberKnightBossEntity ? 0.10 : 1.05, monster instanceof EmberKnightBossEntity ? 0.0 : 0.24);
                    long lastSear = session.lastMobBurnTick.getOrDefault(monster.getId(), Long.MIN_VALUE);
                    if (now - lastSear >= MOB_SEAR_INTERVAL_TICKS) {
                        session.lastMobBurnTick.put(monster.getId(), now);
                        monster.igniteForSeconds(2.0f);
                        monster.hurtServer(level, level.damageSources().magic(), SEARING_LIGHT_DAMAGE);

                        Vec3 rel = mobCenter.subtract(center);
                        Vec3 normal = rel.lengthSqr() > 1.0E-4 ? rel.normalize() : new Vec3(0.0, 0.2, 1.0).normalize();
                        Vec3 impactPoint = center.add(normal.scale(domeRadius));
                        emitImpact(level, center, impactPoint, normal, false);
                    }
                }
            }

            // 4. Intercept & reverse/reflect incoming projectiles (arrows, tridents, fireballs, skulls) without discarding
            AABB projBox = AABB.ofSize(center, (domeRadius + 1.1) * 2.0, (domeRadius + 1.1) * 2.0, (domeRadius + 1.1) * 2.0);
            for (Projectile projectile : level.getEntitiesOfClass(Projectile.class, projBox)) {
                if (!projectile.isAlive() || projectile.getOwner() == player) {
                    continue;
                }
                long lastDeflect = session.recentlyDeflectedTick.getOrDefault(projectile.getId(), Long.MIN_VALUE);
                if (now - lastDeflect < 4L) {
                    continue;
                }

                Vec3 rel = projectile.position().subtract(center);
                double distSq = rel.lengthSqr();
                if (distSq > (domeRadius + 0.45) * (domeRadius + 0.45)) {
                    continue;
                }

                Vec3 vel = projectile.getDeltaMovement();
                if (vel.lengthSqr() < 0.002 && distSq > (domeRadius - 0.5) * (domeRadius - 0.5)) {
                    continue;
                }
                if (distSq >= (domeRadius - 0.25) * (domeRadius - 0.25) && vel.dot(rel) >= 0.0) {
                    continue;
                }

                Vec3 normal = distSq > 1.0E-4
                        ? rel.normalize()
                        : new Vec3(player.getLookAngle().x, 0.25, player.getLookAngle().z).normalize();
                Vec3 impactPoint = center.add(normal.scale(domeRadius));

                session.recentlyDeflectedTick.put(projectile.getId(), now);
                boolean inParryWindow = (now - session.activatedTick) <= PARRY_WINDOW_TICKS;
                if (inParryWindow) {
                    triggerParry(level, player, session, center, impactPoint, normal);
                } else {
                    session.absorbedHits++;
                    emitImpact(level, center, impactPoint, normal, false);
                }

                Entity originalShooter = projectile.getOwner();
                Vec3 spawnPos = center.add(normal.scale(domeRadius + 0.35));
                projectile.setPos(spawnPos);
                double speed = Math.max(1.15, vel.length() * (inParryWindow ? 1.45 : 1.2));

                Vec3 reflectDir;
                if ((session.reflectProjectiles || inParryWindow)
                        && originalShooter != null
                        && originalShooter.isAlive()
                        && originalShooter != player) {
                    Vec3 toShooter = originalShooter.getBoundingBox().getCenter().subtract(spawnPos);
                    reflectDir = toShooter.lengthSqr() > 1.0E-4 ? toShooter.normalize() : normal;
                } else {
                    Vec3 reversed = vel.lengthSqr() > 1.0E-4 ? vel.scale(-1.0).normalize() : normal;
                    reflectDir = reversed.dot(normal) > 0.2 ? reversed : normal;
                }

                /*? if >= 26.3 {*/
                projectile.deflect(
                        ProjectileDeflection.REVERSE,
                        player,
                        EntityReference.of(player),
                        true,
                        1.15
                );
                /*?} else {*/
                /*projectile.deflect(
                        ProjectileDeflection.REVERSE,
                        player,
                        EntityReference.of(player),
                        true
                );*/
                /*?}*/
                projectile.setOwner(player);
                projectile.setDeltaMovement(reflectDir.scale(speed));
                projectile.needsSync = true;
            }
        }
    }

    private static void emitImpact(ServerLevel level, Vec3 center, Vec3 impactPoint, Vec3 normal, boolean parry) {
        String deflectJson = SecretFireBridge.onLanternShieldDeflect(
                impactPoint.x,
                impactPoint.y,
                impactPoint.z,
                normal.x,
                normal.y,
                normal.z
        );
        List<ModCommand> deflectCmds = SecretFireBridge.parseCommands(deflectJson);
        if (!deflectCmds.isEmpty()) {
            CommandExecutor.executeAll(level, deflectCmds);
        }
        sendImpactPayload(level, center, impactPoint, normal, parry);
    }

    private static void sendBossClashFx(ServerLevel level, ServerPlayer holder, Vec3 impactPoint, boolean parry) {
        BossCombatFxPayload fx = new BossCombatFxPayload(
                impactPoint.x,
                impactPoint.y,
                impactPoint.z,
                BossCombatFxPayload.EVENT_SHIELD_CLASH,
                parry ? 0.50f : 0.42f,
                0
        );
        for (ServerPlayer viewer : List.copyOf(level.players())) {
            if (viewer == holder || viewer.distanceToSqr(impactPoint) <= 24.0 * 24.0) {
                ServerPlayNetworking.send(viewer, fx);
            }
        }
    }

    private static void sendImpactPayload(ServerLevel level, Vec3 center, Vec3 impactPoint, Vec3 normal, boolean parry) {
        ShieldImpactPayload impactPayload = new ShieldImpactPayload(
                impactPoint.x,
                impactPoint.y,
                impactPoint.z,
                (float) normal.x,
                (float) normal.y,
                (float) normal.z,
                parry
        );
        for (ServerPlayer viewer : level.players()) {
            if (viewer.distanceToSqr(center) <= 64.0 * 64.0) {
                ServerPlayNetworking.send(viewer, impactPayload);
            }
        }
    }

    private static void pushLivingOutward(LivingEntity entity, Vec3 center, double minOutwardSpeed, double verticalLift) {
        if (entity instanceof EmberKnightBossEntity) {
            // Unmovable obsidian colossus: never shoved backward or lifted by Ak Siper barriers
            return;
        }
        double dx = entity.getX() - center.x;
        double dz = entity.getZ() - center.z;
        double horizDist = Math.sqrt(dx * dx + dz * dz);
        double nx = horizDist > 0.001 ? dx / horizDist : 1.0;
        double nz = horizDist > 0.001 ? dz / horizDist : 0.0;

        // Zero any inward radial velocity before applying outward repulsion
        Vec3 curVel = entity.getDeltaMovement();
        double radialVel = curVel.x * nx + curVel.z * nz;
        double vx = curVel.x;
        double vz = curVel.z;
        if (radialVel < 0.0) {
            vx -= nx * radialVel;
            vz -= nz * radialVel;
        }
        double updatedRadial = vx * nx + vz * nz;
        if (updatedRadial < minOutwardSpeed) {
            double boost = minOutwardSpeed - updatedRadial;
            vx += nx * boost;
            vz += nz * boost;
        }

        double nextY = entity instanceof EmberKnightBossEntity ? curVel.y : Math.max(curVel.y, verticalLift);
        entity.setDeltaMovement(vx, nextY, vz);
        entity.needsSync = true;
    }

    private static void broadcastDeactivateToAll(MinecraftServer server, int entityId) {
        if (server == null) {
            return;
        }
        ShieldStatePayload payload = new ShieldStatePayload(entityId, false, 0.0f);
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(viewer, payload);
        }
    }

    private static void broadcastState(ServerLevel level, ServerPlayer shieldedPlayer, boolean active, float radius) {
        ShieldStatePayload payload = new ShieldStatePayload(shieldedPlayer.getId(), active, radius);
        for (ServerPlayer viewer : level.players()) {
            if (viewer == shieldedPlayer || viewer.distanceToSqr(shieldedPlayer) <= 96.0 * 96.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    private record ShieldMatch(ServerPlayer holder, ShieldSession session) {
    }

    private static final class ShieldSession {
        final long activatedTick;
        final double domeRadius;
        final int holdCostPerSec;
        final boolean reflectProjectiles;
        final boolean regenAura;
        String lastDimensionKey;
        int absorbedHits = 0;
        boolean parryTriggered = false;
        final Map<Integer, Long> lastMobBurnTick = new HashMap<>();
        final Map<Integer, Long> lastMeleeBlockTick = new HashMap<>();
        final Map<Integer, Long> recentlyDeflectedTick = new HashMap<>();

        ShieldSession(
                long activatedTick,
                double domeRadius,
                int holdCostPerSec,
                boolean reflectProjectiles,
                boolean regenAura,
                String lastDimensionKey
        ) {
            this.activatedTick = activatedTick;
            this.domeRadius = domeRadius;
            this.holdCostPerSec = holdCostPerSec;
            this.reflectProjectiles = reflectProjectiles;
            this.regenAura = regenAura;
            this.lastDimensionKey = lastDimensionKey;
        }
    }
}
