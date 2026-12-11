package com.secretfire.entity;

import com.geckolib.animatable.GeoEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.object.PlayState;
import com.geckolib.animation.state.AnimationTest;
import com.geckolib.util.GeckoLibUtil;
import com.secretfire.network.GroundShockwavePayload;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * Shared data-driven GeckoLib 5.5.7 boss foundation for Gizli Ates:
 * <ul>
 *   <li>Real horizontal displacement walk lock ({@link MobMotionState}, zero {@code limbSwing} skating,
 *       4-tick decay below {@code 0.015} blocks/tick, instant {@code Navigation.stop()} + {@code MoveControl.setWait()}
 *       when {@code getTarget() == null} or target enters Creative/Spectator).</li>
 *   <li>3-layer GeckoLib controller topology ({@code movement_controller}, {@code combat_controller},
 *       5-tick additive {@code flinch_controller}).</li>
 *   <li>Server-client synchronized {@code DATA_ACTIVE_ATTACK_ID} and {@code DATA_STATE_TICK} bound to
 *       {@link BossCombatGraphRegistry} JSON definitions with hot-reload support.</li>
 * </ul>
 */
public abstract class SecretFireBossBase extends Monster implements GeoEntity {
    public static final int BASE_FLINCH_TICKS = 5;
    public static final int OVERLOAD_TRANSITION_DURATION_TICKS = 25;

    private static final EntityDataAccessor<String> DATA_ACTIVE_ATTACK_ID =
            SynchedEntityData.defineId(SecretFireBossBase.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_STATE_TICK =
            SynchedEntityData.defineId(SecretFireBossBase.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_THERMAL_INSTABILITY =
            SynchedEntityData.defineId(SecretFireBossBase.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DATA_WEAPON_STUCK_RECOVERY =
            SynchedEntityData.defineId(SecretFireBossBase.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_OVERHEATED =
            SynchedEntityData.defineId(SecretFireBossBase.class, EntityDataSerializers.BOOLEAN);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    protected final MobMotionState motionState = new MobMotionState(0.22, BASE_FLINCH_TICKS);
    private float lockedStrikeBodyYaw = Float.NaN;
    protected boolean overloadTriggered = false;
    protected int overloadTransitionTicks = 0;

    protected SecretFireBossBase(EntityType<? extends Monster> entityType, Level level) {
        super(entityType, level);
        applyConfiguredBossScaling();
    }

    /**
     * Applies configured boss scaling once after attributes exist, and
     * heals a full-health boss up to the new maximum so old saves are never left at half bar.
     */
    protected void applyConfiguredBossScaling() {
        if (level().isClientSide()) {
            return;
        }
        var cfg = com.secretfire.config.SecretFireConfig.get();
        AttributeInstance maxHp = getAttribute(Attributes.MAX_HEALTH);
        if (maxHp != null) {
            float target = (float) maxHp.getBaseValue() * cfg.getBossHealthScale();
            boolean wasFull = getHealth() >= maxHp.getValue() - 0.01f;
            if (Math.abs(target - maxHp.getBaseValue()) > 0.01f) {
                maxHp.setBaseValue(target);
                if (wasFull) {
                    setHealth((float) maxHp.getValue());
                } else {
                    setHealth(Math.min(getHealth(), (float) maxHp.getValue()));
                }
            }
        }
        AttributeInstance atk = getAttribute(Attributes.ATTACK_DAMAGE);
        if (atk != null && Math.abs(cfg.getBossDamageScale() - 1.0f) > 0.001f) {
            atk.setBaseValue(atk.getBaseValue() * cfg.getBossDamageScale());
        }
    }

    /** Single gate for every boss block mutation: pack config AND the server's own mob-griefing rule. */
    protected boolean canBreakBlockForBoss(ServerLevel level) {
        if (!com.secretfire.config.SecretFireConfig.get().enableBossBlockGriefing) {
            return false;
        }
        return level.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.MOB_GRIEFING);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_ACTIVE_ATTACK_ID, "");
        builder.define(DATA_STATE_TICK, 0);
        builder.define(DATA_THERMAL_INSTABILITY, 0.0f);
        builder.define(DATA_WEAPON_STUCK_RECOVERY, false);
        builder.define(DATA_OVERHEATED, false);
    }

    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putBoolean("ThermalOverloadDone", overloadTriggered);
        output.putBoolean("ThermalOverheated", isOverheated());
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        overloadTriggered = input.getBooleanOr("ThermalOverloadDone", false);
        setOverheated(input.getBooleanOr("ThermalOverheated", overloadTriggered));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    public void tick() {
        super.tick();
        motionState.tick(this);
        enforceStrikeBodyYawLock();
        if (!level().isClientSide() && overloadTransitionTicks > 0) {
            overloadTransitionTicks--;
            if (level() instanceof ServerLevel sl) {
                onThermalOverloadTick(sl, overloadTransitionTicks);
            }
        }
    }

    public boolean isStrikeOrientationLocked() {
        int phase = getSyncedAttackPhase();
        if (phase == 2) {
            return true;
        }
        BossCombatGraphRegistry.AttackNode node = getActiveAttackNode();
        if (node != null && phase == 1) {
            int st = getStateTick();
            return st >= node.strikeStart() && st <= node.strikeEnd();
        }
        return false;
    }

    protected float enforceStrikeBodyYawLock() {
        if (isStrikeOrientationLocked()) {
            if (Float.isNaN(lockedStrikeBodyYaw)) {
                lockedStrikeBodyYaw = getYRot();
            }
            setYRot(lockedStrikeBodyYaw);
            yBodyRot = lockedStrikeBodyYaw;
            return lockedStrikeBodyYaw;
        }
        lockedStrikeBodyYaw = Float.NaN;
        return Float.NaN;
    }

    public boolean isOverheated() {
        return entityData.get(DATA_OVERHEATED);
    }

    protected void setOverheated(boolean value) {
        if (entityData.get(DATA_OVERHEATED) != value) {
            entityData.set(DATA_OVERHEATED, value);
        }
    }

    public boolean isOverloadTransitionActive() {
        return overloadTransitionTicks > 0;
    }

    public float getCooldownSpeedMultiplier() {
        return isOverheated() ? 1.15f : 1.0f;
    }

    protected boolean isOverloadEligible() {
        return isAlive() && getMaxHealth() > 0.0f && getHealth() <= getMaxHealth() * 0.5f;
    }

    protected void tryTriggerHalfHpOverload(ServerLevel level) {
        if (overloadTriggered || !isOverloadEligible()) {
            return;
        }
        overloadTriggered = true;
        overloadTransitionTicks = OVERLOAD_TRANSITION_DURATION_TICKS;
        setOverheated(true);
        onThermalOverloadStart(level);
    }

    protected void onThermalOverloadStart(ServerLevel level) {
    }

    protected void onThermalOverloadTick(ServerLevel level, int remainingTicks) {
    }

    /**
     * Broadcasts a non-destructive client-only ground surface shockwave ripple in {@code [2..6]} block rings.
     */
    public static void broadcastGroundShockwave(
            ServerLevel level,
            double x,
            double y,
            double z,
            float minRadius,
            float maxRadius,
            float intensity
    ) {
        if (level == null) {
            return;
        }
        GroundShockwavePayload payload = new GroundShockwavePayload(
                x, y, z,
                Mth.clamp(minRadius, 1.5f, 4.0f),
                Mth.clamp(maxRadius, 2.0f, 6.0f),
                Mth.clamp(intensity, 0.5f, 1.5f)
        );
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(x, y, z) <= 44.0 * 44.0) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    /**
     * When {@code DATA_OVERHEATED} is active, reflects ordinary arrows and tridents ({@link AbstractArrow})
     * hitting the 45-degree frontal armor cone without taking damage, emitting spark & pressurized steam FX.
     */
    protected boolean tryDeflectOverheatedProjectile(ServerLevel level, DamageSource source) {
        if (!isOverheated() || source == null || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return false;
        }
        double frontDot = computeBossIncomingFrontDot(source);
        if (!(source.getDirectEntity() instanceof AbstractArrow arrow) || frontDot < 0.7071) {
            return false;
        }
        double yawRad = Math.toRadians(getYRot());
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double hx = getX() + fx * 0.85;
        double hy = getY() + 1.55;
        double hz = getZ() + fz * 0.85;

        Vec3 vel = arrow.getDeltaMovement();
        double speed = Math.max(1.15, vel.length() * 1.15);
        Vec3 reflectDir = new Vec3(
                fx + (random.nextDouble() - 0.5) * 0.35,
                0.22 + random.nextDouble() * 0.16,
                fz + (random.nextDouble() - 0.5) * 0.35
        ).normalize();
        /*? if >= 26.3 {*/
        arrow.deflect(ProjectileDeflection.REVERSE, this, EntityReference.of(this), true, 1.15);
        /*?} else {*/
        /*arrow.deflect(ProjectileDeflection.REVERSE, this, EntityReference.of(this), true);*/
        /*?}*/
        arrow.setPos(hx + reflectDir.x * 0.4, hy, hz + reflectDir.z * 0.4);
        arrow.setDeltaMovement(reflectDir.scale(speed));
        arrow.needsSync = true;

        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, hx, hy, hz, 12, 0.24, 0.20, 0.24, 0.16);
        level.sendParticles(ParticleTypes.CLOUD, hx, hy, hz, 6, 0.20, 0.16, 0.20, 0.05);
        level.playSound(null, hx, hy, hz, SoundEvents.SHIELD_BLOCK.value(), SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.86f), SecretFireSounds.varyPitch(random, 1.38f));
        level.playSound(null, hx, hy, hz, SecretFireSounds.CRUSTACEAN_STEAM, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.58f), SecretFireSounds.varyPitch(random, 1.12f));
        return true;
    }

    protected double computeBossIncomingFrontDot(DamageSource source) {
        Vec3 origin = source.getSourcePosition();
        if (origin == null && source.getEntity() != null) {
            origin = source.getEntity().position();
        }
        if (origin == null) {
            return 0.0;
        }
        double dx = origin.x - getX();
        double dz = origin.z - getZ();
        double len = Math.hypot(dx, dz);
        if (len < 1.0e-4) {
            return 0.0;
        }
        double rad = Math.toRadians(getYRot());
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        return fx * (dx / len) + fz * (dz / len);
    }

    /**
     * Enforces target validity: immediately drops Creative/Spectator/dead targets and halts
     * pathfinding + MoveControl ({@code Operation.WAIT}) when no valid target exists.
     */
    protected boolean enforceValidTargetOrWait(boolean stopIfNull) {
        return MobMotionState.resetIfTargetInvalidOrNull(this, stopIfNull);
    }

    protected void stopNavigationAndMoveControl() {
        getNavigation().stop();
        getMoveControl().setWait();
        setZza(0.0f);
        setXxa(0.0f);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(
                new AnimationController<>("movement_controller", 8, this::handleBaseMovementAnimation),
                new AnimationController<>("combat_controller", 4, this::handleBaseCombatAnimation),
                new AnimationController<>("flinch_controller", 2, this::handleBaseFlinchAnimation).additiveAnimations()
        );
    }

    protected abstract PlayState handleBaseMovementAnimation(AnimationTest<SecretFireBossBase> state);

    protected abstract PlayState handleBaseCombatAnimation(AnimationTest<SecretFireBossBase> state);

    protected abstract PlayState handleBaseFlinchAnimation(AnimationTest<SecretFireBossBase> state);

    public abstract String getBossDefinitionId();

    public BossCombatGraphRegistry.BossDefinition getBossDefinition() {
        return BossCombatGraphRegistry.getOrDefault(getBossDefinitionId());
    }

    public BossCombatGraphRegistry.BossStats getBossStats() {
        return getBossDefinition().stats();
    }

    public BossCombatGraphRegistry.AttackNode getActiveAttackNode() {
        String id = getActiveAttackId();
        if (id == null || id.isEmpty()) {
            return null;
        }
        return getBossDefinition().getAttack(id);
    }

    public void applyBossStatsFromRegistry(boolean preserveHealthRatio) {
        BossCombatGraphRegistry.BossStats stats = getBossStats();
        if (stats == null) {
            return;
        }
        float oldMax = getMaxHealth();
        float oldHp = getHealth();
        AttributeInstance maxHpAttr = getAttribute(Attributes.MAX_HEALTH);
        // The registry value is pre-scale: writing it raw undid the pack's boss health scale.
        double scaledMax = stats.maxHealth() * com.secretfire.config.SecretFireConfig.get().getBossHealthScale();
        if (maxHpAttr != null && Math.abs(maxHpAttr.getBaseValue() - scaledMax) > 1.0e-4) {
            maxHpAttr.setBaseValue(scaledMax);
            if (preserveHealthRatio && oldMax > 0.0f) {
                float ratio = Math.max(0.01f, Math.min(1.0f, oldHp / oldMax));
                setHealth(Math.max(1.0f, Math.min(getMaxHealth(), (float) (getMaxHealth() * ratio))));
            } else if (!preserveHealthRatio) {
                setHealth(getMaxHealth());
            }
        }
        AttributeInstance speedAttr = getAttribute(Attributes.MOVEMENT_SPEED);
        if (speedAttr != null && Math.abs(speedAttr.getBaseValue() - stats.moveSpeed()) > 1.0e-5) {
            speedAttr.setBaseValue(stats.moveSpeed());
        }
    }

    public String getActiveAttackId() {
        return entityData.get(DATA_ACTIVE_ATTACK_ID);
    }

    protected void setActiveAttackId(String attackId) {
        String safe = attackId != null ? attackId : "";
        if (!safe.equals(entityData.get(DATA_ACTIVE_ATTACK_ID))) {
            entityData.set(DATA_ACTIVE_ATTACK_ID, safe);
        }
    }

    public int getStateTick() {
        return entityData.get(DATA_STATE_TICK);
    }

    protected void setStateTick(int tick) {
        int clamped = Math.max(0, tick);
        if (entityData.get(DATA_STATE_TICK) != clamped) {
            entityData.set(DATA_STATE_TICK, clamped);
        }
    }

    public float getThermalInstability() {
        return net.minecraft.util.Mth.clamp(entityData.get(DATA_THERMAL_INSTABILITY), 0.0f, 100.0f);
    }

    protected void setThermalInstability(float value) {
        float clamped = net.minecraft.util.Mth.clamp(value, 0.0f, 100.0f);
        if (Math.abs(entityData.get(DATA_THERMAL_INSTABILITY) - clamped) >= 0.05f || (clamped == 0.0f && entityData.get(DATA_THERMAL_INSTABILITY) != 0.0f)) {
            entityData.set(DATA_THERMAL_INSTABILITY, clamped);
        }
    }

    public boolean isWeaponStuckRecovery() {
        return entityData.get(DATA_WEAPON_STUCK_RECOVERY);
    }

    protected void setWeaponStuckRecovery(boolean stuck) {
        if (entityData.get(DATA_WEAPON_STUCK_RECOVERY) != stuck) {
            entityData.set(DATA_WEAPON_STUCK_RECOVERY, stuck);
        }
    }

    /**
     * Returns true while the current attack is inside the first 4 ticks of its {@code strike_start}
     * window, allowing timely shield parries/clashes to spike thermal instability.
     */
    public boolean isWithinStrikeStartParryWindow() {
        BossCombatGraphRegistry.AttackNode node = getActiveAttackNode();
        if (node == null) {
            return getSyncedAttackPhase() == 2 && getStateTick() <= 22;
        }
        int st = getStateTick();
        return st >= node.strikeStart() && st <= node.strikeStart() + 4;
    }

    public float getRenderWalkWeight(float partialTick) {
        return motionState.getRenderWalkWeight(partialTick);
    }

    public float getRenderWalkPos(float partialTick) {
        return motionState.getRenderWalkPos(partialTick);
    }

    public float getRenderFlinchElapsedTicks(float partialTick) {
        return motionState.getRenderFlinchElapsedTicks(partialTick);
    }

    public int getSyncedHitstopTicks() {
        return 0;
    }

    public int getSyncedAttackPhase() {
        return 0;
    }

    public boolean isExposedWeakpointActive() {
        return false;
    }
}
