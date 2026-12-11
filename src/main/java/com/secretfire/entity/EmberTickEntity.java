package com.secretfire.entity;

import com.geckolib.animatable.GeoEntity;
import com.geckolib.animatable.instance.AnimatableInstanceCache;
import com.geckolib.animatable.manager.AnimatableManager;
import com.geckolib.animation.AnimationController;
import com.geckolib.animation.RawAnimation;
import com.geckolib.animation.object.LoopType;
import com.geckolib.animation.object.PlayState;
import com.geckolib.animation.state.AnimationTest;
import com.geckolib.util.GeckoLibUtil;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.sound.SecretFireSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Ateş Kenesi (secretfire:ember_tick):
 * Cold-rock ambush parasite with anti-freeze search recovery:
 * When hit or losing sight of a fleeing player, it actively skitters in search before
 * smoothly settling back to dormant ambush pose (never stalls playing run in place).
 */
public class EmberTickEntity extends SecretFireCreatureBase implements net.minecraft.world.entity.monster.Enemy {
    public static final int ACTION_NONE = 0;
    public static final int ACTION_WAKE_UP = 1;
    public static final int ACTION_LATCH = 2;
    public static final int ACTION_WINDUP = 3;

    /** Fair melee reach: bloated ambusher speed instead of Vex-grade 0.40 chase speed. */
    public static final double BASE_MOVE_SPEED = 0.31;
    /** An engorged tick is heavy and glowing: it flees noticeably slower, so the player can finish it. */
    public static final double ENGORGED_FLEE_SPEED_MOD = 0.68;
    /** Frames the tick spends reeling after a shield block rejects its latch. */
    public static final int SHIELD_BLOCK_STAGGER_TICKS = 42;

    private static final RawAnimation ANIM_DORMANT = RawAnimation.begin().then("dormant", LoopType.LOOP);
    private static final RawAnimation ANIM_IDLE_AWAKE = RawAnimation.begin().then("idle_awake", LoopType.LOOP);
    private static final RawAnimation ANIM_RUN = RawAnimation.begin().then("run", LoopType.LOOP);
    private static final RawAnimation ANIM_WINDUP = RawAnimation.begin().then("windup", LoopType.HOLD_ON_LAST_FRAME);
    private static final RawAnimation ANIM_LATCH = RawAnimation.begin().then("latch", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_HURT_FLINCH = RawAnimation.begin().then("hurt_flinch", LoopType.PLAY_ONCE);

    private static final EntityDataAccessor<Boolean> DATA_AWAKE =
            SynchedEntityData.defineId(EmberTickEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_ACTION =
            SynchedEntityData.defineId(EmberTickEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ACTION_START_TICK =
            SynchedEntityData.defineId(EmberTickEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_TARGET_LOCKED =
            SynchedEntityData.defineId(EmberTickEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_ENGORGED =
            SynchedEntityData.defineId(EmberTickEntity.class, EntityDataSerializers.BOOLEAN);

    private int calmTicks = 0;
    private int attackCooldown = 0;
    private int leapCooldown = 0;
    private int actionTicks = 0;
    private int attackElapsed = 0;
    private int engorgedStoredHeat = 0;
    private int engorgedTimerTicks = 0;
    private double windupDirX = 0.0;
    private double windupDirZ = 1.0;
    private boolean latchStrikeHitDealt = false;
    private BossCombatGraphRegistry.AttackNode activeLeapNode = null;

    public EmberTickEntity(EntityType<? extends EmberTickEntity> entityType, Level level) {
        super(entityType, level, 0.24);
        this.xpReward = 5;
        applyCreatureStatsFromRegistry(false);
    }

    @Override
    public String getCreatureDefinitionId() {
        return "ember_tick";
    }

    /** A skittering ambusher blends almost instantly so its scuttle never looks mushy. */
    @Override
    protected int getMovementTransitionTicks() {
        return 3;
    }

    @Override
    protected int getCombatTransitionTicks() {
        return 2;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 14.0)
                .add(Attributes.MOVEMENT_SPEED, BASE_MOVE_SPEED)
                .add(Attributes.ATTACK_DAMAGE, 1.5)
                .add(Attributes.ARMOR, 2.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.10)
                .add(Attributes.STEP_HEIGHT, 1.0)
                .add(Attributes.FOLLOW_RANGE, 16.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_AWAKE, false);
        builder.define(DATA_ACTION, ACTION_NONE);
        builder.define(DATA_ACTION_START_TICK, 0);
        builder.define(DATA_TARGET_LOCKED, false);
        builder.define(DATA_ENGORGED, false);
    }

    @Override
    protected PlayState handleCreatureMovementAnimation(AnimationTest<SecretFireCreatureBase> state) {
        if (!isAwake()) {
            return state.setAndContinue(ANIM_DORMANT);
        }
        if (motionState.getWalkWeight() > 0.03f) {
            return state.setAndContinue(ANIM_RUN);
        }
        return state.setAndContinue(ANIM_IDLE_AWAKE);
    }

    @Override
    protected PlayState handleCreatureCombatAnimation(AnimationTest<SecretFireCreatureBase> state) {
        if (isDyingCollapse()) {
            return PlayState.STOP;
        }
        int action = entityData.get(DATA_ACTION);
        if (action == ACTION_WINDUP) {
            return state.setAndContinue(ANIM_WINDUP);
        }
        if (action == ACTION_LATCH) {
            return state.setAndContinue(ANIM_LATCH);
        }
        return PlayState.STOP;
    }

    @Override
    protected PlayState handleCreatureFlinchAnimation(AnimationTest<SecretFireCreatureBase> state) {
        if (!isDyingCollapse() && motionState.isFlinching()) {
            return state.setAndContinue(ANIM_HURT_FLINCH);
        }
        return PlayState.STOP;
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
    }

    public boolean isAwake() {
        return entityData.get(DATA_AWAKE);
    }

    public int getActionState() {
        return entityData.get(DATA_ACTION);
    }

    public int getActionStartTick() {
        return entityData.get(DATA_ACTION_START_TICK);
    }

    public boolean isTargetLocked() {
        return entityData.get(DATA_TARGET_LOCKED);
    }

    public boolean isEngorged() {
        return entityData.get(DATA_ENGORGED);
    }

    private void setEngorged(boolean engorged) {
        if (entityData.get(DATA_ENGORGED) != engorged) {
            entityData.set(DATA_ENGORGED, engorged);
        }
    }

    private void setTargetLocked(boolean locked) {
        if (entityData.get(DATA_TARGET_LOCKED) != locked) {
            entityData.set(DATA_TARGET_LOCKED, locked);
        }
    }

    private void setActionState(int action, int durationTicks) {
        entityData.set(DATA_ACTION, action);
        entityData.set(DATA_ACTION_START_TICK, this.tickCount);
        this.actionTicks = durationTicks;
    }

    private void setAwake(boolean awake) {
        entityData.set(DATA_AWAKE, awake);
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (isDyingCollapse() || isCreatureStaggered()) {
            stopNavigationAndMoveControl();
            setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
            return;
        }
        tickThermotropicBehavior(level, false, 18.0f);

        if (isEngorged()) {
            if (engorgedTimerTicks > 0) {
                engorgedTimerTicks--;
                if ((tickCount & 7) == 0) {
                    level.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.35, getZ(), 2, 0.16, 0.10, 0.16, 0.02);
                    level.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 0.35, getZ(), 1, 0.14, 0.08, 0.14, 0.015);
                }
                if (engorgedTimerTicks == 0) {
                    setEngorged(false);
                    engorgedStoredHeat = 0;
                }
            }
        }

        if (attackCooldown > 0) {
            attackCooldown--;
        }
        if (leapCooldown > 0) {
            leapCooldown--;
        }

        int curAction = getActionState();
        if (actionTicks > 0) {
            actionTicks--;
            attackElapsed++;
            if (curAction == ACTION_WINDUP) {
                advanceJsonAttackPhase(activeLeapNode, attackElapsed, latchStrikeHitDealt);
                stopNavigationAndMoveControl();
                setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
                faceTarget(windupDirX, windupDirZ, 30.0f);
                if (actionTicks == 0) {
                    int strikeTicks = activeLeapNode != null
                            ? Math.max(7, resolveAttackDuration(activeLeapNode, false, 18) - activeLeapNode.windupEnd())
                            : 11;
                    double impulse = activeLeapNode != null && activeLeapNode.forwardImpulse() > 0.0
                            ? activeLeapNode.forwardImpulse() : 0.66;
                    setActionState(ACTION_LATCH, strikeTicks);
                    latchStrikeHitDealt = false;
                    setDeltaMovement(windupDirX * impulse, 0.34, windupDirZ * impulse);
                    this.needsSync = true;
                    com.secretfire.sound.CombatFoleyDispatcher.playStrike(level, this, activeLeapNode, 0.66f);
                }
                return;
            }
            if (curAction == ACTION_LATCH) {
                advanceJsonAttackPhase(activeLeapNode, attackElapsed, latchStrikeHitDealt);
                faceTarget(windupDirX, windupDirZ, 16.0f);
                double hitReach = activeLeapNode != null ? Math.max(1.8, activeLeapNode.hitboxRadius() + 1.15) : 2.2;
                if (!latchStrikeHitDealt && actionTicks >= 4) {
                    Player victim = DeadEarthEntityHelper.findNearestActivePlayer(level, this, hitReach);
                    if (victim != null) {
                        latchStrikeHitDealt = true;
                        if (isVictimShieldBlocking(victim)) {
                            rejectLatchOnShield(level, victim);
                        } else {
                            doHurtTarget(level, victim);
                            drainEmberCharge(level, victim, 10);
                        }
                    }
                }
                if (actionTicks == 0) {
                    entityData.set(DATA_ACTION, ACTION_NONE);
                    clearJsonAttackState();
                    activeLeapNode = null;
                    attackCooldown = 18;
                }
                return;
            }
            if (actionTicks == 0) {
                entityData.set(DATA_ACTION, ACTION_NONE);
                clearJsonAttackState();
            }
        }

        if (!isAwake()) {
            setTargetLocked(false);
            clearJsonAttackState();
            enforceValidTargetOrWait(true);
            setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
            if (hurtTime == 0 && ((tickCount + getId()) & 3) != 0) {
                return;
            }
        }

        double detectRange = isAwake() ? 16.0 : 7.0;
        Player target = findNearestThermallyDetectablePlayer(level, detectRange);
        if (target != null) {
            setTarget(target);
        } else {
            setTarget(null);
        }

        if (!isAwake()) {
            if (target != null || hurtTime > 0) {
                setAwake(true);
                setTargetLocked(target != null);
                setActionState(ACTION_WAKE_UP, 8);
                calmTicks = 0;
                level.playSound(null, getX(), getY() + 0.3, getZ(),
                        SecretFireSounds.TICK_WAKE, SoundSource.HOSTILE,
                        SecretFireSounds.varyVolume(random, 0.62f),
                        SecretFireSounds.varyPitch(random, 1.00f));
            }
            return;
        }

        if (enforceValidTargetOrWait(true)) {
            setTargetLocked(false);
            clearJsonAttackState();
            setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
            if (++calmTicks >= 24) {
                setAwake(false);
                calmTicks = 0;
            }
            return;
        }
        calmTicks = 0;
        setTargetLocked(true);

        double dx = target.getX() - getX();
        double dz = target.getZ() - getZ();
        double dy = target.getY() - getY();
        double distSq = dx * dx + dy * dy + dz * dz;

        if (isEngorged()) {
            setTargetLocked(false);
            clearJsonAttackState();
            if (distSq <= 10.5 * 10.5) {
                Vec3 away = DefaultRandomPos.getPosAway(this, 10, 5, target.position());
                if (away != null) {
                    // Bloated and glowing: it waddles away slowly, giving the player a real window to recover the heat.
                    getNavigation().moveTo(away.x, away.y, away.z, ENGORGED_FLEE_SPEED_MOD);
                    faceTarget(away.x - getX(), away.z - getZ(), 28.0f);
                } else {
                    faceTarget(-dx, -dz, 28.0f);
                }
                if ((tickCount & 3) == 0) {
                    level.sendParticles(ParticleTypes.LAVA, getX(), getY() + 0.30, getZ(), 1, 0.14, 0.08, 0.14, 0.01);
                }
            }
            return;
        }

        faceTarget(dx, dz, 28.0f);
        if (!getNavigation().isInProgress() || tickCount % 4 == 0) {
            getNavigation().moveTo(target, 1.0);
        }

        if (attackCooldown <= 0 && onGround() && distSq <= 4.6 * 4.6) {
            double hLen = Math.max(0.001, Math.hypot(dx, dz));
            windupDirX = dx / hLen;
            windupDirZ = dz / hLen;
            activeLeapNode = beginJsonAttack("thermal_leap");
            attackElapsed = 0;
            int windupTicks = activeLeapNode != null ? activeLeapNode.windupEnd() : 7;
            setActionState(ACTION_WINDUP, windupTicks);
            leapCooldown = 28;
            com.secretfire.sound.CombatFoleyDispatcher.playWindup(level, this, activeLeapNode, 0.60f);
            return;
        }

        if (leapCooldown <= 0 && onGround() && distSq >= 5.5 && distSq <= 36.0) {
            leapCooldown = 32;
            double hLen = Math.max(0.001, Math.hypot(dx, dz));
            setDeltaMovement((dx / hLen) * 0.58, 0.38, (dz / hLen) * 0.58);
            level.playSound(null, getX(), getY() + 0.25, getZ(),
                    SecretFireSounds.TICK_CHITTER, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.56f),
                    SecretFireSounds.varyPitch(random, 1.02f));
        }

        if (attackCooldown <= 0 && distSq <= 2.3) {
            attackCooldown = 16;
            if (isVictimShieldBlocking(target)) {
                rejectLatchOnShield(level, target);
            } else if (doHurtTarget(level, target)) {
                setActionState(ACTION_LATCH, 11);
                drainEmberCharge(level, target, 10);
            }
        }
    }

    /**
     * A raised shield that faces the tick rejects the latch: no lantern drain, no chill gain.
     * This is the primary, vanilla-friendly counterplay so the tick never becomes a mosquito-style nuisance.
     */
    private boolean isVictimShieldBlocking(Player victim) {
        if (victim == null || !victim.isBlocking()) {
            return false;
        }
        Vec3 look = victim.getLookAngle();
        Vec3 toTick = new Vec3(getX() - victim.getX(), 0.0, getZ() - victim.getZ());
        double len = toTick.horizontalDistance();
        if (len < 1.0e-4) {
            return true;
        }
        double front = look.x * (toTick.x / len) + look.z * (toTick.z / len);
        return front >= 0.35;
    }

    /**
     * Pure, headless-testable shield rejection rule (no entity state needed).
     */
    public static boolean doesShieldRejectLatch(boolean blocking, double facingHorizontalDot) {
        return blocking && facingHorizontalDot >= 0.35;
    }

    private void rejectLatchOnShield(ServerLevel level, Player victim) {
        setEngorged(false);
        engorgedStoredHeat = 0;
        attackCooldown = 24;
        leapCooldown = 34;
        double hLen = Math.max(0.001, Math.hypot(victim.getX() - getX(), victim.getZ() - getZ()));
        double awayX = (getX() - victim.getX()) / hLen;
        double awayZ = (getZ() - victim.getZ()) / hLen;
        setDeltaMovement(awayX * 0.42, 0.24, awayZ * 0.42);
        this.needsSync = true;
        level.playSound(null, getX(), getY() + 0.3, getZ(),
                net.minecraft.sounds.SoundEvents.SHIELD_BLOCK, SoundSource.HOSTILE, 0.85f, 1.24f);
        level.playSound(null, getX(), getY() + 0.3, getZ(),
                SecretFireSounds.TICK_LATCH, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.42f), SecretFireSounds.varyPitch(random, 1.32f));
        if (victim instanceof net.minecraft.server.level.ServerPlayer sp) {
            sp.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(
                    "hint.secretfire.tick_shield_reject"));
        }
        triggerCreatureStagger(level, SHIELD_BLOCK_STAGGER_TICKS);
    }

    @Override
    public boolean doHurtTarget(ServerLevel level, Entity target) {
        return super.doHurtTarget(level, target);
    }

    private void drainEmberCharge(ServerLevel level, Player player, int drainAmount) {
        if (com.secretfire.world.DeadEarthEnvironmentManager.hasSingularityAegis(player)) {
            level.playSound(null, player.getX(), player.getY() + 0.8, player.getZ(),
                    SecretFireSounds.TICK_LATCH, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.45f), SecretFireSounds.varyPitch(random, 1.38f));
            return;
        }
        int thermalArmor = com.secretfire.world.DeadEarthEnvironmentManager.getThermalArmorPieceCount(player);
        int effectiveDrain = Math.max(1, drainAmount - thermalArmor * 2);
        Inventory inv = player.getInventory();
        int remaining = effectiveDrain;
        boolean drainedAny = false;

        for (int i = 0; i < inv.getContainerSize() && remaining > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.getItem() instanceof EmberLanternItem && !EmberLanternItem.hasEternalEmber(stack)) {
                int current = EmberLanternItem.getCharge(stack);
                if (current > 0) {
                    int take = Math.min(current, remaining);
                    EmberLanternItem.setCharge(stack, current - take);
                    remaining -= take;
                    drainedAny = true;
                }
            }
        }
        if (drainedAny) {
            inv.setChanged();
        }

        int chillGain = Math.max(8, Math.round(65.0f * (1.0f - 0.22f * thermalArmor)));
        int targetFreeze = Math.min(player.getTicksRequiredToFreeze() + 40, player.getTicksFrozen() + chillGain);
        player.setTicksFrozen(targetFreeze);

        setEngorged(true);
        engorgedStoredHeat = Math.max(8, effectiveDrain + 6);
        engorgedTimerTicks = 240;

        level.playSound(null, player.getX(), player.getY() + 0.8, player.getZ(),
                SecretFireSounds.TICK_LATCH, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.66f),
                SecretFireSounds.varyPitch(random, 0.98f));
        level.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.35, getZ(), 8, 0.22, 0.16, 0.22, 0.04);
        level.sendParticles(ParticleTypes.SNOWFLAKE, player.getX(), player.getY() + 0.9, player.getZ(),
                10, 0.3, 0.35, 0.3, 0.03);
        level.sendParticles(ParticleTypes.SMOKE, player.getX(), player.getY() + 0.8, player.getZ(),
                6, 0.25, 0.25, 0.25, 0.02);
    }

    private Player findNearestThermallyDetectablePlayer(ServerLevel level, double maxDist) {
        java.util.List<net.minecraft.server.level.ServerPlayer> players = level.players();
        double bestDistSq = maxDist * maxDist;
        Player best = null;
        for (int i = 0; i < players.size(); i++) {
            net.minecraft.server.level.ServerPlayer p = players.get(i);
            if (!p.isAlive() || p.isCreative() || p.isSpectator()) {
                continue;
            }
            double d2 = distanceToSqr(p);
            if (d2 > bestDistSq) {
                continue;
            }
            if (d2 > 6.25 && (com.secretfire.world.ThermalFieldManager.isHypothermicStealth(p)
                    || !isPlayerThermallyDetectable(p, maxDist))) {
                continue;
            }
            bestDistSq = d2;
            best = p;
        }
        return best;
    }

    private void faceTarget(double dx, double dz, float maxDeg) {
        faceCreatureTargetLockedAware(dx, dz, maxDeg);
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (isDyingCollapse()) {
            return false;
        }
        return super.hurtServer(level, source, evaluateArmoredWeaponHit(level, source, amount, false));
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource damageSource, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, damageSource, recentlyHit);
        if (isEngorged()) {
            int bonusHeat = Math.max(14, engorgedStoredHeat * 2);
            level.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 0.35, getZ(), 18, 0.45, 0.25, 0.45, 0.06);
            level.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.35, getZ(), 14, 0.35, 0.22, 0.35, 0.05);
            level.playSound(null, getX(), getY() + 0.4, getZ(),
                    SecretFireSounds.CRUSTACEAN_STEAM, SoundSource.HOSTILE, 0.72f, 1.18f);
            if (damageSource.getEntity() instanceof Player killer) {
                Inventory inv = killer.getInventory();
                int toGrant = bonusHeat;
                for (int i = 0; i < inv.getContainerSize() && toGrant > 0; i++) {
                    ItemStack stack = inv.getItem(i);
                    if (stack.getItem() instanceof EmberLanternItem && !EmberLanternItem.hasEternalEmber(stack)) {
                        int current = EmberLanternItem.getCharge(stack);
                        if (current < EmberLanternItem.MAX_CHARGE) {
                            int add = Math.min(toGrant, EmberLanternItem.MAX_CHARGE - current);
                            EmberLanternItem.setCharge(stack, current + add);
                            toGrant -= add;
                        }
                    }
                }
                inv.setChanged();
                killer.setTicksFrozen(Math.max(0, killer.getTicksFrozen() - 90));
            }
            setEngorged(false);
            engorgedStoredHeat = 0;
        }
    }

    @Override
    protected boolean canRide(Entity vehicle) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return isAwake() ? SecretFireSounds.TICK_CHITTER : null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SecretFireSounds.TICK_WAKE;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SecretFireSounds.TICK_WAKE;
    }

    @Override
    public float getVoicePitch() {
        return SecretFireSounds.varyPitch(random, 1.00f);
    }
}
