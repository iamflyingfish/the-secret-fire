package com.secretfire.entity;

import com.secretfire.item.SecretFireItems;
import com.secretfire.sound.SecretFireSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Kaya Sırtlı (secretfire:basalt_back):
 * Heavy 4-legged stone creature native to Ölü Toprak with a layered basalt carapace.
 * Normally rests completely motionless like a boulder; ignores calm passersby (> 3 blocks),
 * waking only when approached within 3 blocks, struck, or when EMBER_METEORITE is mined within 10 blocks,
 * charging in a heavy straight-line ram.
 */
public class BasaltBackEntity extends SecretFireCreatureBase implements net.minecraft.world.entity.monster.Enemy {
    public static final int STATE_DORMANT = 0;
    public static final int STATE_ALERT_STALK = 1;
    public static final int STATE_RAM_WINDUP = 2;
    public static final int STATE_RAM_CHARGE = 3;
    public static final int STATE_RAM_RECOVERY = 4;
    public static final int STATE_TREMOR_WINDUP = 5;
    public static final int STATE_TREMOR_SLAM = 6;

    private static final EntityDataAccessor<Integer> DATA_STATE =
            SynchedEntityData.defineId(BasaltBackEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_BACK_CRACKED =
            SynchedEntityData.defineId(BasaltBackEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_STATE_START_TICK =
            SynchedEntityData.defineId(BasaltBackEntity.class, EntityDataSerializers.INT);

    private int stateTicks = 0;
    private int ramCooldown = 0;
    private int calmReturnTicks = 0;
    private double chargeDirX = 0.0;
    private double chargeDirZ = 1.0;
    private boolean ramHitDealt = false;
    private boolean tremorHitDealt = false;
    private BossCombatGraphRegistry.AttackNode activeAttackNode = null;

    public BasaltBackEntity(EntityType<? extends BasaltBackEntity> entityType, Level level) {
        super(entityType, level, 0.24);
        this.xpReward = 14;
        applyCreatureStatsFromRegistry(false);
    }

    @Override
    public String getCreatureDefinitionId() {
        return "basalt_back";
    }

    /** A heavy charging brute: slow, weighty blends so the ram reads as tons of stone. */
    @Override
    protected int getMovementTransitionTicks() {
        return 8;
    }

    @Override
    protected int getCombatTransitionTicks() {
        return 5;
    }

    /** Charge must have real momentum before a wall stop counts as a self-inflicted crash. */
    public static final int MIN_CHARGE_TICKS_FOR_CRASH = 5;
    /** Long stagger window after smashing into terrain: the player's clean punish. */
    public static final int WALL_CRASH_STAGGER_TICKS = 44;

    /** Pure rule so the crash window is testable without an entity. */
    public static boolean shouldCrashIntoWall(boolean collided, int chargeTicks, boolean alreadyHitPlayer) {
        return collided && !alreadyHitPlayer && chargeTicks >= MIN_CHARGE_TICKS_FOR_CRASH;
    }

    /**
     * The charge met stone instead of flesh: the brute stops dead, shatters sparks off the wall and
     * spends a long stagger exposing its cracked shell.
     */
    private void crashIntoWall(ServerLevel level) {
        setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
        ramCooldown = 70;
        level.playSound(null, getX(), getY() + 0.5, getZ(), SecretFireSounds.TECTONIC_SLAM,
                SoundSource.HOSTILE, SecretFireSounds.varyVolume(random, 0.86f),
                SecretFireSounds.varyPitch(random, 0.94f));
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.CAMPFIRE_COSY_SMOKE,
                getX(), getY() + 0.5, getZ(), 8, 0.42, 0.22, 0.42, 0.02);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.LAVA,
                getX(), getY() + 0.65, getZ(), 6, 0.38, 0.20, 0.38, 0.02);
        triggerCreatureStagger(level, WALL_CRASH_STAGGER_TICKS);
        // Leave the charge: staying in RAM_CHARGE re-hit the same wall after every stagger, forever.
        clearJsonAttackState();
        activeAttackNode = null;
        setBehaviorState(STATE_ALERT_STALK);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 56.0)
                .add(Attributes.MOVEMENT_SPEED, 0.24)
                .add(Attributes.ATTACK_DAMAGE, 9.5)
                .add(Attributes.ARMOR, 12.0)
                .add(Attributes.ARMOR_TOUGHNESS, 4.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.90)
                .add(Attributes.STEP_HEIGHT, 1.1)
                .add(Attributes.WATER_MOVEMENT_EFFICIENCY, 1.0)
                .add(Attributes.FOLLOW_RANGE, 20.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_STATE, STATE_DORMANT);
        builder.define(DATA_BACK_CRACKED, false);
        builder.define(DATA_STATE_START_TICK, 0);
    }

    @Override
    protected void registerGoals() {
        // Explicit territorial boulder-camouflage & straight-line ramming FSM in customServerAiStep.
    }

    @Override
    protected com.geckolib.animation.object.PlayState handleCreatureMovementAnimation(
            com.geckolib.animation.state.AnimationTest<SecretFireCreatureBase> state
    ) {
        return com.geckolib.animation.object.PlayState.STOP;
    }

    @Override
    protected com.geckolib.animation.object.PlayState handleCreatureCombatAnimation(
            com.geckolib.animation.state.AnimationTest<SecretFireCreatureBase> state
    ) {
        return com.geckolib.animation.object.PlayState.STOP;
    }

    @Override
    protected com.geckolib.animation.object.PlayState handleCreatureFlinchAnimation(
            com.geckolib.animation.state.AnimationTest<SecretFireCreatureBase> state
    ) {
        return com.geckolib.animation.object.PlayState.STOP;
    }

    @Override
    protected boolean canRide(Entity vehicle) {
        return false;
    }

    public int getBehaviorState() {
        return entityData.get(DATA_STATE);
    }

    public int getStateStartTick() {
        return entityData.get(DATA_STATE_START_TICK);
    }

    public boolean isBackCracked() {
        return entityData.get(DATA_BACK_CRACKED);
    }

    private void setBehaviorState(int s) {
        entityData.set(DATA_STATE, s);
        entityData.set(DATA_STATE_START_TICK, this.tickCount);
        stateTicks = 0;
    }

    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putBoolean("BackCracked", isBackCracked());
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        entityData.set(DATA_BACK_CRACKED, input.getBooleanOr("BackCracked", false));
    }

    /**
     * Alerts all dormant Kaya Sırtlı within 10 blocks when a player mines EMBER_METEORITE.
     */
    public static void alertNearbyMeteoriteMining(ServerLevel level, BlockPos orePos, Player miner) {
        if (level == null || orePos == null || miner == null || miner.isCreative() || miner.isSpectator()) {
            return;
        }
        AABB box = new AABB(orePos).inflate(10.0);
        for (BasaltBackEntity creature : level.getEntitiesOfClass(BasaltBackEntity.class, box)) {
            if (creature.isAlive() && creature.distanceToSqr(orePos.getX() + 0.5, orePos.getY() + 0.5, orePos.getZ() + 0.5) <= 100.0) {
                creature.awakenAgainst(level, miner);
            }
        }
    }

    public void awakenAgainst(ServerLevel level, LivingEntity intruder) {
        if (intruder == null || !intruder.isAlive()) {
            return;
        }
        if (intruder instanceof Player p && (p.isCreative() || p.isSpectator())) {
            return;
        }
        setTarget(intruder);
        calmReturnTicks = 180;
        if (getBehaviorState() == STATE_DORMANT) {
            setBehaviorState(STATE_ALERT_STALK);
            level.playSound(null, getX(), getY() + 0.6, getZ(), SecretFireSounds.BASALT_BACK_CRUNCH, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.80f), SecretFireSounds.varyPitch(random, 0.96f));
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                    getX(), getY() + 0.7, getZ(),
                    14, 0.45, 0.25, 0.45, 0.08
            );
        }
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (isDyingCollapse()) {
            return false;
        }
        float adjusted = getBehaviorState() == STATE_DORMANT
                ? amount * 0.65f
                : evaluateArmoredWeaponHit(level, source, amount, !isBackCracked());
        boolean hit = super.hurtServer(level, source, adjusted);
        if (hit) {
            if (!isBackCracked() && getHealth() > 0.0f && getHealth() <= getMaxHealth() * 0.40f) {
                entityData.set(DATA_BACK_CRACKED, true);
                level.playSound(null, getX(), getY() + 0.8, getZ(), SecretFireSounds.BASALT_BACK_CRUNCH, SoundSource.HOSTILE,
                        SecretFireSounds.varyVolume(random, 0.86f), SecretFireSounds.varyPitch(random, 0.92f));
                level.sendParticles(
                        new BlockParticleOption(ParticleTypes.BLOCK, Blocks.SMOOTH_BASALT.defaultBlockState()),
                        getX(), getY() + 0.9, getZ(),
                        16, 0.45, 0.25, 0.45, 0.10
                );
                spawnAtLocation(level, new ItemStack(Items.BASALT));
                spawnAtLocation(level, new ItemStack(SecretFireItems.RAW_STAR_IRON));
            }
            if (source.getEntity() instanceof LivingEntity attacker && attacker.isAlive()) {
                awakenAgainst(level, attacker);
            }
        }
        return hit;
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (isDyingCollapse() || isCreatureStaggered()) {
            stopNavigationAndMoveControl();
            setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
            return;
        }
        if (ramCooldown > 0) {
            ramCooldown--;
        }
        stateTicks++;

        int state = getBehaviorState();
        if (state == STATE_DORMANT) {
            clearJsonAttackState();
            stopNavigationAndMoveControl();
            setDeltaMovement(0.0, getDeltaMovement().y, 0.0);
            if ((tickCount + getId()) % 5 == 0) {
                // Yalnizca 3 bloktan yakina giren oyuncuda uyanir, uzak gecisleri yok sayar.
                Player closePlayer = DeadEarthEntityHelper.findNearestActivePlayer(level, this, 3.0);
                if (closePlayer != null) {
                    awakenAgainst(level, closePlayer);
                }
            }
            return;
        }

        tickThermotropicBehavior(level, true, 20.0f);
        LivingEntity target = getTarget();
        if (enforceValidTargetOrWait(true) || distanceToSqr(target) > 20.0 * 20.0) {
            setTarget(null);
            stopNavigationAndMoveControl();
            clearJsonAttackState();
            if (calmReturnTicks > 0) {
                calmReturnTicks--;
            } else {
                setBehaviorState(STATE_DORMANT);
            }
            return;
        }

        calmReturnTicks = 160;
        double dx = target.getX() - getX();
        double dz = target.getZ() - getZ();
        double dist = Math.hypot(dx, dz);

        switch (state) {
            case STATE_ALERT_STALK -> {
                clearJsonAttackState();
                activeAttackNode = null;
                faceDirectionClamped(dx, dz, 6.0f);
                if (ramCooldown <= 0 && dist <= 3.8 && Math.abs(target.getY() - getY()) <= 2.0) {
                    tremorHitDealt = false;
                    activeAttackNode = beginJsonAttack("tremor_slam");
                    setBehaviorState(STATE_TREMOR_WINDUP);
                } else if (ramCooldown <= 0 && dist <= 11.5 && Math.abs(target.getY() - getY()) <= 2.2 && getSensing().hasLineOfSight(target)) {
                    double h = Math.max(0.05, dist);
                    chargeDirX = dx / h;
                    chargeDirZ = dz / h;
                    ramHitDealt = false;
                    activeAttackNode = beginJsonAttack("ram_charge");
                    setBehaviorState(STATE_RAM_WINDUP);
                } else if (tickCount % 8 == 0) {
                    getNavigation().moveTo(target, 0.92);
                }
            }
            case STATE_TREMOR_WINDUP -> {
                int windupEnd = activeAttackNode != null ? activeAttackNode.windupEnd() : 14;
                advanceJsonAttackPhase(activeAttackNode, stateTicks, tremorHitDealt);
                getNavigation().stop();
                faceDirectionClamped(dx, dz, 6.0f);
                setDeltaMovement(0.0, getDeltaMovement().y, 0.0);
                if (stateTicks == 1) {
                    com.secretfire.sound.CombatFoleyDispatcher.playWindup(level, this, activeAttackNode, 0.84f);
                }
                if (stateTicks == 6) {
                    level.sendParticles(
                            new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                            getX(), getY() + 0.25, getZ(),
                            8, 0.45, 0.12, 0.45, 0.05
                    );
                }
                if (stateTicks >= windupEnd) {
                    setBehaviorState(STATE_TREMOR_SLAM);
                }
            }
            case STATE_TREMOR_SLAM -> {
                int windupEnd = activeAttackNode != null ? activeAttackNode.windupEnd() : 14;
                int totalTick = windupEnd + stateTicks;
                int totalDur = resolveAttackDuration(activeAttackNode, tremorHitDealt, windupEnd + 18);
                float dmgMult = activeAttackNode != null ? activeAttackNode.damageMultiplier() : 1.0f;
                double radius = activeAttackNode != null ? Math.max(2.6, activeAttackNode.hitboxRadius() * 2.0) : 3.8;
                advanceJsonAttackPhase(activeAttackNode, totalTick, tremorHitDealt);
                getNavigation().stop();
                setDeltaMovement(0.0, getDeltaMovement().y, 0.0);
                if (stateTicks == 1) {
                    float shockR = (activeAttackNode != null && activeAttackNode.shockwaveRadius() > 0.0f)
                            ? activeAttackNode.shockwaveRadius()
                            : getCreatureStats().shockwaveRadius();
                    SecretFireBossBase.broadcastGroundShockwave(level, getX(), getY(), getZ(), 2.0f, shockR, 1.0f);
                }
                if (!tremorHitDealt && stateTicks >= 4) {
                    tremorHitDealt = true;
                    com.secretfire.sound.CombatFoleyDispatcher.playStrike(level, this, activeAttackNode, 0.88f);
                    level.playSound(null, getX(), getY() + 0.4, getZ(), SecretFireSounds.BASALT_BACK_CRUNCH, SoundSource.HOSTILE,
                            SecretFireSounds.varyVolume(random, 0.62f), SecretFireSounds.varyPitch(random, 0.78f));
                    level.sendParticles(
                            new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                            getX(), getY() + 0.20, getZ(),
                            26, 1.45, 0.25, 1.45, 0.14
                    );
                    level.sendParticles(
                            ParticleTypes.CAMPFIRE_COSY_SMOKE,
                            getX(), getY() + 0.22, getZ(),
                            12, 1.25, 0.15, 1.25, 0.04
                    );
                    for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(radius, 1.5, radius))) {
                        if (victim == this || !victim.isAlive() || victim instanceof BasaltBackEntity) continue;
                        if (victim instanceof Player p && (p.isCreative() || p.isSpectator())) continue;
                        if (victim.distanceToSqr(this) <= radius * radius) {
                            if (victim.hurtServer(level, level.damageSources().mobAttack(this), 8.5f * dmgMult)) {
                                double kx = victim.getX() - getX();
                                double kz = victim.getZ() - getZ();
                                double len = Math.max(0.2, Math.hypot(kx, kz));
                                victim.push((kx / len) * 0.92, 0.42, (kz / len) * 0.92);
                                victim.needsSync = true;
                            }
                        }
                    }
                }
                if (totalTick >= totalDur) {
                    ramCooldown = 50;
                    clearJsonAttackState();
                    activeAttackNode = null;
                    setBehaviorState(STATE_ALERT_STALK);
                }
            }
            case STATE_RAM_WINDUP -> {
                int windupEnd = activeAttackNode != null ? activeAttackNode.windupEnd() : 14;
                advanceJsonAttackPhase(activeAttackNode, stateTicks, ramHitDealt);
                // Heavy forefoot stamp before straight-line charge
                getNavigation().stop();
                faceDirectionClamped(chargeDirX, chargeDirZ, 5.0f);
                setDeltaMovement(0.0, getDeltaMovement().y, 0.0);
                if (stateTicks == 1) {
                    com.secretfire.sound.CombatFoleyDispatcher.playWindup(level, this, activeAttackNode, 0.84f);
                }
                if (stateTicks == 6) {
                    level.sendParticles(
                            new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                            getX(), getY() + 0.15, getZ(),
                            8, 0.35, 0.08, 0.35, 0.06
                    );
                }
                if (stateTicks >= windupEnd) {
                    setBehaviorState(STATE_RAM_CHARGE);
                    com.secretfire.sound.CombatFoleyDispatcher.playStrike(level, this, activeAttackNode, 0.84f);
                }
            }
            case STATE_RAM_CHARGE -> {
                int windupEnd = activeAttackNode != null ? activeAttackNode.windupEnd() : 14;
                int strikeSpan = activeAttackNode != null ? Math.max(10, activeAttackNode.strikeSpan()) : 16;
                double chargeSpeed = activeAttackNode != null && activeAttackNode.forwardImpulse() > 0.0
                        ? activeAttackNode.forwardImpulse() : 0.56;
                float dmgMult = activeAttackNode != null ? activeAttackNode.damageMultiplier() : 1.0f;
                advanceJsonAttackPhase(activeAttackNode, windupEnd + stateTicks, ramHitDealt);
                // Locked straight-line charge with heavy stone momentum
                getNavigation().stop();
                setDeltaMovement(chargeDirX * chargeSpeed, getDeltaMovement().y, chargeDirZ * chargeSpeed);
                needsSync = true;

                if (stateTicks % 3 == 0) {
                    level.playSound(null, getX(), getY() + 0.2, getZ(), SecretFireSounds.BASALT_BACK_STEP, SoundSource.HOSTILE,
                            SecretFireSounds.varyVolume(random, 0.68f), SecretFireSounds.varyPitch(random, 0.98f));
                }

                if (!ramHitDealt) {
                    double lx = -chargeDirZ;
                    double lz = chargeDirX;
                    double cx = getX() + chargeDirX * 0.65;
                    double cy = getY() + 0.60;
                    double cz = getZ() + chargeDirZ * 0.65;
                    for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(1.1))) {
                        if (victim == this || !victim.isAlive()) continue;
                        if (victim instanceof BasaltBackEntity) continue;
                        if (victim instanceof Player p && (p.isCreative() || p.isSpectator())) continue;
                        AABB vb = victim.getBoundingBox();
                        if (BossHitboxGeometry.testObbVsAabb(
                                cx, cy, cz,
                                lx, 0.0, lz,
                                0.0, 1.0, 0.0,
                                chargeDirX, 0.0, chargeDirZ,
                                0.72, 0.65, 0.88,
                                vb.minX, vb.minY, vb.minZ, vb.maxX, vb.maxY, vb.maxZ
                        )) {
                            ramHitDealt = true;
                            if (victim.hurtServer(level, level.damageSources().mobAttack(this), 9.0f * dmgMult)) {
                                victim.push(chargeDirX * 1.18, 0.36, chargeDirZ * 1.18);
                                victim.needsSync = true;
                            }
                            level.playSound(null, getX(), getY() + 0.6, getZ(), SecretFireSounds.BASALT_BACK_CRUNCH, SoundSource.HOSTILE,
                                    SecretFireSounds.varyVolume(random, 0.84f), SecretFireSounds.varyPitch(random, 0.96f));
                        }
                    }
                }

                if (horizontalCollision || stateTicks >= strikeSpan) {
                    if (horizontalCollision && stateTicks >= MIN_CHARGE_TICKS_FOR_CRASH && !ramHitDealt) {
                        // Matador payoff: side-stepping a charge into stone leaves the brute reeling.
                        crashIntoWall(level);
                        return;
                    }
                    setBehaviorState(STATE_RAM_RECOVERY);
                    ramCooldown = 55;
                }
            }
            case STATE_RAM_RECOVERY -> {
                int strikeEnd = activeAttackNode != null ? activeAttackNode.strikeEnd() : 30;
                int recTotal = activeAttackNode != null
                        ? Math.max(8, resolveAttackDuration(activeAttackNode, ramHitDealt, 48) - strikeEnd)
                        : 18;
                advanceJsonAttackPhase(activeAttackNode, strikeEnd + stateTicks, ramHitDealt);
                Vec3 cur = getDeltaMovement();
                setDeltaMovement(cur.x * 0.55, cur.y, cur.z * 0.55);
                if (stateTicks >= recTotal) {
                    clearJsonAttackState();
                    activeAttackNode = null;
                    setBehaviorState(STATE_ALERT_STALK);
                }
            }
            default -> {
                clearJsonAttackState();
                setBehaviorState(STATE_ALERT_STALK);
            }
        }
    }

    private void faceDirectionClamped(double dx, double dz, float maxDeg) {
        faceCreatureTargetLockedAware(dx, dz, maxDeg);
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SecretFireSounds.BASALT_BACK_CRUNCH;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SecretFireSounds.BASALT_BACK_CRUNCH;
    }

    @Override
    public float getVoicePitch() {
        return 0.56f + random.nextFloat() * 0.10f;
    }
}
