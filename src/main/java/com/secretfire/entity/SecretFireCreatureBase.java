package com.secretfire.entity;

import com.geckolib.animatable.GeoEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.object.PlayState;
import com.geckolib.animation.state.AnimationTest;
import com.geckolib.util.GeckoLibUtil;
import com.secretfire.item.CinderGreatswordItem;
import com.secretfire.item.StarIronSwordItem;
import com.secretfire.item.ThermicCutterItem;
import com.secretfire.sound.CombatFoleyDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Shared combat and motion base for non-boss Planet 9 fauna (without boss HUD bars):
 * <ul>
 *   <li>Real horizontal displacement walk lock ({@link MobMotionState}, 4-tick decay below {@code 0.015}
 *       blocks/tick, zero skating in place).</li>
 *   <li>Instant Creative/Spectator/dead target clearance with {@code Navigation.stop()} + {@code MoveControl.setWait()}.</li>
 *   <li>Unified 3-layer GeckoLib controller layout ({@code movement_controller}, {@code combat_controller},
 *       additive {@code flinch_controller}).</li>
 *   <li>Synchronized JSON attack state and phase ({@link BossCombatGraphRegistry}) for live reload and debug overlay.</li>
 * </ul>
 */
public abstract class SecretFireCreatureBase extends PathfinderMob implements GeoEntity {
    public static final int PHASE_NONE = 0;
    public static final int PHASE_ANTICIPATION = 1;
    public static final int PHASE_ACTIVE = 2;
    public static final int PHASE_RECOVERY = 3;
    public static final int DEATH_COLLAPSE_TICKS = 24;

    private static final EntityDataAccessor<String> DATA_ACTIVE_ATTACK_ID =
            SynchedEntityData.defineId(SecretFireCreatureBase.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_ATTACK_PHASE =
            SynchedEntityData.defineId(SecretFireCreatureBase.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_STATE_TICK =
            SynchedEntityData.defineId(SecretFireCreatureBase.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_EXPOSED_WEAKPOINT =
            SynchedEntityData.defineId(SecretFireCreatureBase.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_STAGGERED =
            SynchedEntityData.defineId(SecretFireCreatureBase.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_DYING_COLLAPSE =
            SynchedEntityData.defineId(SecretFireCreatureBase.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_DEATH_TICKS =
            SynchedEntityData.defineId(SecretFireCreatureBase.class, EntityDataSerializers.INT);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    /** Per-player frontal deflection streak, used to deliver a single, non-spammy counter-play hint. */
    private static final java.util.Map<java.util.UUID, Integer> DEFLECT_STREAK = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<java.util.UUID> ARMOR_HINT_SENT = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Half of the stagger posture pool: from here on the carapace visibly cracks open. */
    public static final float ARMOR_CRACK_THRESHOLD = 50.0f;
    protected final MobMotionState motionState;
    private float lockedStrikeBodyYaw = Float.NaN;
    private int footstepCycleTick = 0;
    protected int creatureStaggerTicks = 0;
    protected float armorPostureAccum = 0.0f;
    private int serverDeathTicks = 0;
    private int prevClientDeathTicks = 0;

    protected SecretFireCreatureBase(
            EntityType<? extends PathfinderMob> entityType,
            Level level,
            double refMaxStepPerTick
    ) {
        super(entityType, level);
        this.motionState = new MobMotionState(refMaxStepPerTick, 6);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_ACTIVE_ATTACK_ID, "");
        builder.define(DATA_ATTACK_PHASE, PHASE_NONE);
        builder.define(DATA_STATE_TICK, 0);
        builder.define(DATA_EXPOSED_WEAKPOINT, false);
        builder.define(DATA_STAGGERED, false);
        builder.define(DATA_DYING_COLLAPSE, false);
        builder.define(DATA_DEATH_TICKS, 0);
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    public void tick() {
        prevClientDeathTicks = entityData.get(DATA_DEATH_TICKS);
        super.tick();
        if (isDyingCollapse()) {
            this.deathTime = 0;
            this.hurtTime = 0;
        }
        motionState.tick(this);
        enforceStrikeBodyYawLock();

        if (!level().isClientSide() && level() instanceof ServerLevel sl) {
            if (isAlive() && !isDyingCollapse()) {
                if (creatureStaggerTicks > 0) {
                    creatureStaggerTicks--;
                    stopNavigationAndMoveControl();
                    setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
                    if ((creatureStaggerTicks & 3) == 0) {
                        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + getBbHeight() * 0.65, getZ(),
                                3, 0.25, 0.18, 0.25, 0.04);
                    }
                    if (creatureStaggerTicks == 0) {
                        entityData.set(DATA_STAGGERED, false);
                        setExposedWeakpointActive(false);
                    }
                } else {
                    tickJsonFootsteps(sl);
                }
            }
        }
    }

    @Override
    protected void tickDeath() {
        this.deathTime = 0;
        this.hurtTime = 0;
        if (!level().isClientSide()) {
            if (!isDyingCollapse()) {
                entityData.set(DATA_DYING_COLLAPSE, true);
                entityData.set(DATA_STAGGERED, false);
                clearJsonAttackState();
            }
            stopNavigationAndMoveControl();
            setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
            serverDeathTicks++;
            entityData.set(DATA_DEATH_TICKS, Math.min(DEATH_COLLAPSE_TICKS, serverDeathTicks));
            if (level() instanceof ServerLevel sl && (serverDeathTicks == 1 || (serverDeathTicks % 3) == 0)) {
                double py = getY() + Math.max(0.15, getBbHeight() * 0.45 * (1.0 - (serverDeathTicks / (double) DEATH_COLLAPSE_TICKS)));
                sl.sendParticles(ParticleTypes.CLOUD, getX(), py, getZ(), 3, 0.26, 0.08, 0.26, 0.035);
                sl.sendParticles(ParticleTypes.ASH, getX(), py + 0.08, getZ(), 4, 0.28, 0.14, 0.28, 0.025);
            }
            if (serverDeathTicks >= DEATH_COLLAPSE_TICKS) {
                remove(RemovalReason.KILLED);
            }
        }
    }

    private void tickJsonFootsteps(ServerLevel level) {
        double stepSpeed = Math.hypot(getX() - xo, getZ() - zo);
        if (motionState.getWalkWeight() > 0.10f && stepSpeed >= MobMotionState.WALK_THRESHOLD_BLOCKS_PER_TICK && onGround()) {
            footstepCycleTick = (footstepCycleTick + 1) % 24;
            BossCombatGraphRegistry.BossStats stats = getCreatureStats();
            int[] frames = stats.footstepFrames();
            if (frames != null) {
                for (int frame : frames) {
                    if (footstepCycleTick == (frame % 24)) {
                        CombatFoleyDispatcher.playFootstep(level, this, stats, 0.15);
                        break;
                    }
                }
            }
        } else {
            footstepCycleTick = 0;
        }
    }

    public boolean isCreatureStaggered() {
        return entityData.get(DATA_STAGGERED);
    }

    /**
     * Angle-based armor bypass: strikes landing on the flank or the back ({@code frontDot <= 0.15})
     * ignore frontal plating entirely, so vanilla swords remain a skill-based answer.
     */
    public static boolean isFlankOrBackHit(double frontDot) {
        return frontDot <= 0.15;
    }

    /**
     * Pure armor multiplier used by headless balance tests:
     * only hits inside the front 45-degree cone are reduced; flank/back hits take full damage.
     */
    public static float computeFlankOrArmorMultiplier(boolean armored, double frontDot, float frontArmorReduction) {
        if (!armored || isFlankOrBackHit(frontDot) || frontDot < 0.7071) {
            return 1.0f;
        }
        return 1.0f - Mth.clamp(frontArmorReduction, 0.0f, 0.90f);
    }

    /** Applies one frontal deflection to the shared counter-play hint bookkeeping (opens the u0298 rate limit). */
    public static void recordArmorDeflection(java.util.UUID playerId) {
        if (playerId == null) {
            return;
        }
        DEFLECT_STREAK.merge(playerId, 1, Integer::sum);
    }

    /** True once the player has been deflected {@code requiredStreak} times and never shown the hint. */
    public static boolean claimArmorCounterplayHint(java.util.UUID playerId, int requiredStreak) {
        if (playerId == null) {
            return false;
        }
        Integer streak = DEFLECT_STREAK.get(playerId);
        if (streak == null || streak < requiredStreak) {
            return false;
        }
        return ARMOR_HINT_SENT.add(playerId);
    }

    public static void clearArmorCounterplayHintOnSuccess(java.util.UUID playerId) {
        if (playerId == null) {
            return;
        }
        DEFLECT_STREAK.remove(playerId);
        ARMOR_HINT_SENT.remove(playerId);
    }

    /** Drops every per-player hint record on disconnect so long servers never leak memory. */
    public static void clearPlayerSession(java.util.UUID playerId) {
        if (playerId == null) {
            return;
        }
        DEFLECT_STREAK.remove(playerId);
        ARMOR_HINT_SENT.remove(playerId);
    }

    public static void clearAllSessions() {
        DEFLECT_STREAK.clear();
        ARMOR_HINT_SENT.clear();
    }

    public boolean isDyingCollapse() {
        return entityData.get(DATA_DYING_COLLAPSE);
    }

    public int getDeathCollapseTicks() {
        return entityData.get(DATA_DEATH_TICKS);
    }

    public float getRenderDeathProgress(float partialTick) {
        if (!isDyingCollapse()) {
            return 0.0f;
        }
        float cur = getDeathCollapseTicks();
        float lerped = Mth.lerp(partialTick, prevClientDeathTicks, cur);
        return Mth.clamp(lerped / (float) DEATH_COLLAPSE_TICKS, 0.0f, 1.0f);
    }

    public void triggerCreatureStagger(ServerLevel level, int durationTicks) {
        creatureStaggerTicks = Math.max(creatureStaggerTicks, durationTicks);
        entityData.set(DATA_STAGGERED, true);
        setExposedWeakpointActive(true);
        stopNavigationAndMoveControl();
        clearJsonAttackState();
        CombatFoleyDispatcher.playWeakspotHit(level, this, getActiveAttackNode(), getX(), getY() + getBbHeight() * 0.65, getZ());
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + getBbHeight() * 0.65, getZ(), 14, 0.35, 0.25, 0.35, 0.12);
    }

    protected static boolean isArmorPiercingHit(LivingEntity attacker, DamageSource source) {
        if (source.is(DamageTypeTags.IS_PROJECTILE) || attacker == null) {
            return false;
        }
        ItemStack weapon = attacker.getMainHandItem();
        return !weapon.isEmpty() && (
                weapon.is(ItemTags.PICKAXES)
                        || weapon.is(ItemTags.AXES)
                        || weapon.getItem() instanceof MaceItem
                        || weapon.getItem() instanceof StarIronSwordItem
                        || weapon.getItem() instanceof CinderGreatswordItem
                        || weapon.getItem() instanceof ThermicCutterItem
        );
    }

    /**
     * Evaluates incoming weapon impacts against armored creatures: pickaxes ({@code ItemTags.PICKAXES})
     * and heavy weapons ({@code MaceItem}, axes, greatswords, cutters) punch through frontal plating,
     * accumulate stagger posture loss, and trigger a weakpoint stagger window.
     */
    protected float evaluateArmoredWeaponHit(ServerLevel level, DamageSource source, float amount, boolean armored) {
        LivingEntity attacker = source.getEntity() instanceof LivingEntity liv ? liv : null;
        ItemStack weapon = attacker != null ? attacker.getMainHandItem() : ItemStack.EMPTY;
        boolean isPickaxe = !weapon.isEmpty() && weapon.is(ItemTags.PICKAXES);
        boolean isHeavy = isArmorPiercingHit(attacker, source) && !isPickaxe;
        if (isCreatureStaggered()) {
            CombatFoleyDispatcher.playWeakspotHit(level, this, getActiveAttackNode(), getX(), getY() + getBbHeight() * 0.65, getZ());
            return amount * Math.max(1.75f, getCreatureStats().exposedWeakspotMultiplier());
        }
        if (armored && !source.is(DamageTypeTags.IS_PROJECTILE) && (isPickaxe || isHeavy)) {
            float bonusMult = isPickaxe ? 1.38f : 1.18f;
            float postureDamage = isPickaxe ? 65.0f : 44.0f;
            armorPostureAccum += postureDamage;
            level.sendParticles(ParticleTypes.CRIT, getX(), getY() + getBbHeight() * 0.65, getZ(), 10, 0.28, 0.22, 0.28, 0.10);
            if (armorPostureAccum >= ARMOR_CRACK_THRESHOLD) {
                // Carapace visibly cracks open before the collapse window lands.
                level.sendParticles(ParticleTypes.LAVA, getX(), getY() + getBbHeight() * 0.55, getZ(), 4, 0.30, 0.20, 0.30, 0.02);
            }
            if (attacker instanceof net.minecraft.server.level.ServerPlayer sp) {
                clearArmorCounterplayHintOnSuccess(sp.getUUID());
            }
            if (armorPostureAccum >= 100.0f || isPickaxe) {
                armorPostureAccum = 0.0f;
                triggerCreatureStagger(level, isPickaxe ? 48 : 38);
            }
            return amount * bonusMult;
        }
        double dot = computeIncomingFrontDot(source);
        if (armored && !source.is(DamageTypeTags.IS_PROJECTILE) && dot >= 0.7071) {
            // Frontal plating ate the blow: computeJsonIncomingDamage already plays the clank + sparks,
            // so here we only track the fair-play counter hint (flank/back hits bypass plating entirely).
            if (attacker instanceof net.minecraft.server.level.ServerPlayer sp) {
                recordArmorDeflection(sp.getUUID());
                if (claimArmorCounterplayHint(sp.getUUID(), 2)) {
                    sp.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(
                            "hint.secretfire.armored_creature_counterplay"));
                }
            }
        } else if (isFlankOrBackHit(dot) && attacker instanceof net.minecraft.server.level.ServerPlayer sp) {
            clearArmorCounterplayHintOnSuccess(sp.getUUID());
        }
        float result = computeJsonIncomingDamage(source, amount, armored);
        if (isExposedWeakpointActive()) {
            CombatFoleyDispatcher.playWeakspotHit(level, this, getActiveAttackNode(), getX(), getY() + getBbHeight() * 0.65, getZ());
        }
        return result;
    }

    public boolean isStrikeOrientationLocked() {
        int phase = getAttackPhase();
        if (phase == PHASE_ACTIVE) {
            return true;
        }
        BossCombatGraphRegistry.AttackNode node = getActiveAttackNode();
        if (node != null && phase != PHASE_NONE && phase != PHASE_RECOVERY) {
            int st = getStateTick();
            return st >= node.strikeStart() && st <= node.strikeEnd();
        }
        return false;
    }

    protected void enforceStrikeBodyYawLock() {
        if (isStrikeOrientationLocked()) {
            if (Float.isNaN(lockedStrikeBodyYaw)) {
                lockedStrikeBodyYaw = getYRot();
            }
            setYRot(lockedStrikeBodyYaw);
            yBodyRot = lockedStrikeBodyYaw;
        } else {
            lockedStrikeBodyYaw = Float.NaN;
        }
    }

    /**
     * Rotates the creature smoothly toward {@code (dx, dz)}, clamping body yaw rotation completely
     * while the active attack is inside {@code [strike_start .. strike_end]} so dodging laterally
     * cannot be tracked by turret-like snapping.
     */
    protected void faceCreatureTargetLockedAware(double dx, double dz, float maxDeg) {
        if (isStrikeOrientationLocked()) {
            enforceStrikeBodyYawLock();
            return;
        }
        lockedStrikeBodyYaw = Float.NaN;
        if (dx * dx + dz * dz < 1.0e-4) {
            return;
        }
        float desired = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        float delta = Mth.wrapDegrees(desired - getYRot());
        float next = getYRot() + Mth.clamp(delta, -maxDeg, maxDeg);
        setYRot(next);
        yBodyRot = next;
        setYHeadRot(next);
    }

    @Override
    public SoundSource getSoundSource() {
        return (this instanceof Enemy) ? SoundSource.HOSTILE : SoundSource.NEUTRAL;
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        // Driven exclusively by tickJsonFootsteps(...) gait frames to avoid double footsteps.
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(
                new AnimationController<>("movement_controller", getMovementTransitionTicks(), this::handleCreatureMovementAnimation),
                new AnimationController<>("combat_controller", getCombatTransitionTicks(), this::handleCreatureCombatAnimation),
                new AnimationController<>("flinch_controller", 2, this::handleCreatureFlinchAnimation).additiveAnimations()
        );
    }

    /**
     * Blend length between locomotion poses. Fast skitters blend near-instantly, heavy brutes ease slowly.
     * Higher values = longer cross-fade, which reads as more mass.
     */
    protected int getMovementTransitionTicks() {
        return 6;
    }

    /** Blend length into and out of attack poses. Snappy for predators, heavier for armored brutes. */
    protected int getCombatTransitionTicks() {
        return 3;
    }

    protected abstract PlayState handleCreatureMovementAnimation(AnimationTest<SecretFireCreatureBase> state);

    protected abstract PlayState handleCreatureCombatAnimation(AnimationTest<SecretFireCreatureBase> state);

    protected abstract PlayState handleCreatureFlinchAnimation(AnimationTest<SecretFireCreatureBase> state);

    public abstract String getCreatureDefinitionId();

    public BossCombatGraphRegistry.BossDefinition getCreatureDefinition() {
        return BossCombatGraphRegistry.getOrDefault(getCreatureDefinitionId());
    }

    public BossCombatGraphRegistry.BossStats getCreatureStats() {
        return getCreatureDefinition().stats();
    }

    public BossCombatGraphRegistry.AttackNode getActiveAttackNode() {
        String id = getActiveAttackId();
        if (id == null || id.isEmpty()) {
            return null;
        }
        return getCreatureDefinition().getAttack(id);
    }

    public void applyCreatureStatsFromRegistry(boolean preserveHealthRatio) {
        BossCombatGraphRegistry.BossStats stats = getCreatureStats();
        if (stats == null) {
            return;
        }
        float oldMax = getMaxHealth();
        float oldHp = getHealth();
        AttributeInstance maxHpAttr = getAttribute(Attributes.MAX_HEALTH);
        if (maxHpAttr != null && Math.abs(maxHpAttr.getBaseValue() - stats.maxHealth()) > 1.0e-4) {
            maxHpAttr.setBaseValue(stats.maxHealth());
            if (preserveHealthRatio && oldMax > 0.0f) {
                float ratio = Mth.clamp(oldHp / oldMax, 0.01f, 1.0f);
                setHealth(Math.max(1.0f, Math.min((float) stats.maxHealth(), (float) (stats.maxHealth() * ratio))));
            }
        }
        AttributeInstance speedAttr = getAttribute(Attributes.MOVEMENT_SPEED);
        if (speedAttr != null && Math.abs(speedAttr.getBaseValue() - stats.moveSpeed()) > 1.0e-5) {
            speedAttr.setBaseValue(stats.moveSpeed());
        }
    }

    protected boolean enforceValidTargetOrWait(boolean stopIfNull) {
        return MobMotionState.resetIfTargetInvalidOrNull(this, stopIfNull);
    }

    protected void stopNavigationAndMoveControl() {
        getNavigation().stop();
        getMoveControl().setWait();
        setZza(0.0f);
        setXxa(0.0f);
    }

    protected BossCombatGraphRegistry.AttackNode beginJsonAttack(String attackId) {
        setActiveAttackId(attackId);
        setAttackPhase(PHASE_ANTICIPATION);
        setStateTick(0);
        setExposedWeakpointActive(false);
        stopNavigationAndMoveControl();
        return getCreatureDefinition().getAttack(attackId);
    }

    protected void advanceJsonAttackPhase(BossCombatGraphRegistry.AttackNode node, int stateTick, boolean hitDealt) {
        setStateTick(stateTick);
        if (node == null) {
            return;
        }
        if (stateTick <= node.windupEnd()) {
            setAttackPhase(PHASE_ANTICIPATION);
            setExposedWeakpointActive(false);
        } else if (stateTick <= node.strikeEnd()) {
            setAttackPhase(PHASE_ACTIVE);
            setExposedWeakpointActive(false);
        } else {
            setAttackPhase(PHASE_RECOVERY);
            setExposedWeakpointActive(!hitDealt);
        }
    }

    protected void clearJsonAttackState() {
        setActiveAttackId("");
        setAttackPhase(PHASE_NONE);
        setStateTick(0);
        setExposedWeakpointActive(false);
    }

    protected int resolveAttackDuration(BossCombatGraphRegistry.AttackNode node, boolean hitDealt, int fallbackDuration) {
        if (node == null) {
            return fallbackDuration;
        }
        if (!hitDealt && node.onMissRecoveryTicks() > 0) {
            return Math.max(node.strikeEnd() + 4, node.strikeEnd() + node.onMissRecoveryTicks());
        }
        return node.durationTicks();
    }

    protected float computeJsonIncomingDamage(DamageSource source, float baseAmount, boolean armored) {
        BossCombatGraphRegistry.BossStats stats = getCreatureStats();
        if (isExposedWeakpointActive()) {
            return baseAmount * Math.max(1.0f, stats.exposedWeakspotMultiplier());
        }
        if (armored && computeIncomingFrontDot(source) >= 0.7071) {
            float mult = 1.0f - Mth.clamp(stats.frontArmorReduction(), 0.0f, 0.90f);
            if (!(this instanceof IronSulfideCrustaceanEntity)
                    && level() instanceof net.minecraft.server.level.ServerLevel sl) {
                sl.playSound(null, getX(), getY() + getBbHeight() * 0.6, getZ(),
                        net.minecraft.sounds.SoundEvents.SHIELD_BLOCK,
                        net.minecraft.sounds.SoundSource.HOSTILE, 0.72f, 1.18f + (getRandom().nextFloat() - 0.5f) * 0.16f);
                sl.sendParticles(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK,
                        getX(), getY() + getBbHeight() * 0.55, getZ(), 6, 0.35, 0.25, 0.35, 0.08);
                if (source.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
                    net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(
                            sp,
                            new com.secretfire.network.BossCombatFxPayload(
                                    getX(), getY() + getBbHeight() * 0.55, getZ(),
                                    com.secretfire.network.BossCombatFxPayload.EVENT_SHIELD_CLASH,
                                    0.22f,
                                    0
                            )
                    );
                }
            }
            return baseAmount * mult;
        }
        return baseAmount;
    }

    protected double computeIncomingFrontDot(DamageSource source) {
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

    public String getActiveAttackId() {
        return entityData.get(DATA_ACTIVE_ATTACK_ID);
    }

    protected void setActiveAttackId(String attackId) {
        String safe = attackId != null ? attackId : "";
        if (!safe.equals(entityData.get(DATA_ACTIVE_ATTACK_ID))) {
            entityData.set(DATA_ACTIVE_ATTACK_ID, safe);
        }
    }

    public int getAttackPhase() {
        return entityData.get(DATA_ATTACK_PHASE);
    }

    protected void setAttackPhase(int phase) {
        if (entityData.get(DATA_ATTACK_PHASE) != phase) {
            entityData.set(DATA_ATTACK_PHASE, phase);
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

    public boolean isExposedWeakpointActive() {
        return entityData.get(DATA_EXPOSED_WEAKPOINT);
    }

    protected void setExposedWeakpointActive(boolean open) {
        if (entityData.get(DATA_EXPOSED_WEAKPOINT) != open) {
            entityData.set(DATA_EXPOSED_WEAKPOINT, open);
        }
    }

    private final com.secretfire.world.ThermalFieldManager.ThermalReading thermalScratch =
            new com.secretfire.world.ThermalFieldManager.ThermalReading();
    private long thermalSwitchLockUntilTick = 0L;
    private int heaterStrikeCooldown = 0;
    private int currentThermalIntent = ThermalUtilityScorer.INTENT_NONE;
    private double stuckCheckX = Double.NaN;
    private double stuckCheckZ = Double.NaN;
    private int decoyStuckChecks = 0;
    private long decoyAbandonUntilTick = 0L;

    protected boolean isPlayerThermallyDetectable(net.minecraft.world.entity.player.Player player, double baseRange) {
        if (player == null || player.isCreative() || player.isSpectator()) {
            return false;
        }
        double distSq = this.distanceToSqr(player);
        // Fair close-contact bump guard (2.5m)
        if (distSq <= 6.25) {
            return true;
        }
        float sig = com.secretfire.world.ThermalFieldManager.computePlayerThermalSignature(player);
        double effRange = baseRange * Mth.clamp(sig * 1.25f, 0.16f, 1.35f);
        return distSq <= effRange * effRange;
    }

    /**
     * Thermotropic Utility AI sensor step (runs every 8 ticks with 20-tick hysteresis & 40-tick stuck guard):
     * - Drops lock on players who enter Hypothermic Stealth beyond close range.
     * - Scores PURSUE_PLAYER vs ATTACK_DECOY vs WARM_AT_HEATER using compensated [0..1] curves.
     * - Abandons unreachable decoys if progress stalls (< 0.5m over ~40 ticks).
     */
    protected void tickThermotropicBehavior(ServerLevel level, boolean aggressiveDecoyHunter, float senseRange) {
        if (heaterStrikeCooldown > 0) {
            heaterStrikeCooldown--;
        }
        if ((this.tickCount & 7) != 0) {
            return;
        }
        long now = level.getGameTime();
        net.minecraft.world.entity.player.Player activePlayer =
                (getTarget() instanceof net.minecraft.world.entity.player.Player p) ? p : null;
        if (activePlayer != null && !isPlayerThermallyDetectable(activePlayer, senseRange)) {
            setTarget(null);
            activePlayer = null;
        }
        if (now < thermalSwitchLockUntilTick) {
            return;
        }

        boolean foundHeat = now >= decoyAbandonUntilTick
                && com.secretfire.world.ThermalFieldManager.queryBestHeatFor(this, senseRange, thermalScratch)
                && thermalScratch.kind == com.secretfire.world.ThermalFieldManager.SOURCE_HEATER_DECOY;

        float pursueScore = 0.0f;
        if (activePlayer != null) {
            float pDist = (float) Math.sqrt(this.distanceToSqr(activePlayer));
            float pSig = com.secretfire.world.ThermalFieldManager.computePlayerThermalSignature(activePlayer);
            pursueScore = ThermalUtilityScorer.scorePursuePlayer(pDist, senseRange, pSig);
        }
        float decoyDist = foundHeat ? (float) Math.sqrt(this.distanceToSqr(thermalScratch.x, thermalScratch.y, thermalScratch.z)) : Float.MAX_VALUE;
        float attackDecoyScore = (foundHeat && aggressiveDecoyHunter)
                ? ThermalUtilityScorer.scoreAttackDecoy(decoyDist, senseRange, thermalScratch.heat)
                : 0.0f;
        float warmScore = (foundHeat && !aggressiveDecoyHunter)
                ? ThermalUtilityScorer.scoreWarmAtHeater(decoyDist, senseRange, thermalScratch.heat, activePlayer != null)
                : 0.0f;

        int nextIntent = ThermalUtilityScorer.selectIntent(currentThermalIntent, pursueScore, attackDecoyScore, warmScore);
        if (nextIntent != currentThermalIntent) {
            currentThermalIntent = nextIntent;
            decoyStuckChecks = 0;
            stuckCheckX = getX();
            stuckCheckZ = getZ();
            thermalSwitchLockUntilTick = now + 20L;
        }

        if (nextIntent == ThermalUtilityScorer.INTENT_ATTACK_DECOY && foundHeat) {
            if (activePlayer != null && pursueScore < attackDecoyScore) {
                setTarget(null);
            }
            if (decoyDist > 2.3f) {
                double movedSq = Double.isNaN(stuckCheckX) ? 1.0
                        : ((getX() - stuckCheckX) * (getX() - stuckCheckX) + (getZ() - stuckCheckZ) * (getZ() - stuckCheckZ));
                if (movedSq < 0.25) {
                    decoyStuckChecks++;
                    if (decoyStuckChecks >= 5) { // ~40 ticks stalled
                        decoyAbandonUntilTick = now + 100L;
                        currentThermalIntent = ThermalUtilityScorer.INTENT_NONE;
                        decoyStuckChecks = 0;
                        return;
                    }
                } else {
                    decoyStuckChecks = 0;
                    stuckCheckX = getX();
                    stuckCheckZ = getZ();
                }
                getNavigation().moveTo(thermalScratch.x, thermalScratch.y, thermalScratch.z, 1.05);
            } else if (heaterStrikeCooldown == 0) {
                heaterStrikeCooldown = 50;
                net.minecraft.core.BlockPos hPos = findLitHeaterInThermalCell(level,
                        thermalScratch.x, thermalScratch.y, thermalScratch.z);
                net.minecraft.world.level.block.state.BlockState bs = hPos != null
                        ? level.getBlockState(hPos)
                        : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                if (hPos != null && bs.is(com.secretfire.block.SecretFireBlocks.FIELD_HEATER)
                        && bs.getValue(com.secretfire.block.FieldHeaterBlock.LIT)) {
                    int fuel = bs.getValue(com.secretfire.block.FieldHeaterBlock.FUEL);
                    int nextFuel = Math.max(0, fuel - 1);
                    level.setBlock(hPos, bs.setValue(com.secretfire.block.FieldHeaterBlock.FUEL, nextFuel)
                            .setValue(com.secretfire.block.FieldHeaterBlock.LIT, nextFuel > 0), 3);
                    if (nextFuel == 0) {
                        com.secretfire.world.ThermalFieldManager.unregisterHeater(level, hPos);
                    }
                    level.playSound(null, hPos, net.minecraft.sounds.SoundEvents.ANVIL_LAND,
                            net.minecraft.sounds.SoundSource.HOSTILE, 0.52f, 0.85f);
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME,
                            hPos.getX() + 0.5, hPos.getY() + 0.8, hPos.getZ() + 0.5, 8, 0.25, 0.2, 0.25, 0.04);
                }
            }
        } else if (nextIntent == ThermalUtilityScorer.INTENT_WARM_AT_HEATER && foundHeat) {
            getNavigation().moveTo(thermalScratch.x, thermalScratch.y, thermalScratch.z, 0.92);
        }
    }

    /**
     * The thermal field reports the centre of a 2x2x2 cell (cell minimum + 1), not the heater block, so
     * BlockPos.containing(centre) hit the heater only about one time in eight and decoy strikes mostly
     * did nothing. Searches the eight blocks of that cell instead.
     */
    static net.minecraft.core.BlockPos findLitHeaterInThermalCell(
            net.minecraft.server.level.ServerLevel level, double cx, double cy, double cz) {
        int minX = Mth.floor(cx) - 1;
        int minY = Mth.floor(cy) - 1;
        int minZ = Mth.floor(cz) - 1;
        net.minecraft.core.BlockPos.MutableBlockPos cursor = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int dy = 1; dy >= 0; dy--) {
            for (int dx = 0; dx <= 1; dx++) {
                for (int dz = 0; dz <= 1; dz++) {
                    cursor.set(minX + dx, minY + dy, minZ + dz);
                    if (!level.isLoaded(cursor)) {
                        continue;
                    }
                    net.minecraft.world.level.block.state.BlockState bs = level.getBlockState(cursor);
                    if (bs.is(com.secretfire.block.SecretFireBlocks.FIELD_HEATER)
                            && bs.getValue(com.secretfire.block.FieldHeaterBlock.LIT)) {
                        return cursor.immutable();
                    }
                }
            }
        }
        return null;
    }

    public MobMotionState getMotionState() {
        return motionState;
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
}
