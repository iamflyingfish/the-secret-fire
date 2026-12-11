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
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.item.SecretFireItems;
import com.secretfire.sound.SecretFireSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Demir-Sülfür Kabuklusu (secretfire:iron_sulfide_crustacean):
 * 3-stage defensive FSM with anti-freeze unlock recovery:
 * Always unlocks back to STATE_ROAM after defense_lock (or early if threat flees) and immediately
 * dispatches a fresh roam destination so it never freezes after being hit.
 */
public class IronSulfideCrustaceanEntity extends SecretFireCreatureBase implements net.minecraft.world.entity.monster.Enemy {
    public static final int STATE_ROAM = 0;
    public static final int STATE_WARN = 1;
    public static final int STATE_DEFENSE_LOCK = 2;
    public static final int STATE_PINCER_WINDUP = 3;
    public static final int STATE_PINCER_LUNGE = 4;

    /** One shed plate per 60 seconds of feeding, so pacifying is a real option but never a farm. */
    public static final long FEED_SHED_COOLDOWN_TICKS = 1200L;
    /** How long a fed crawler stays docile (60s). */
    public static final int PACIFIED_TICKS = 1200;

    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().then("idle", LoopType.LOOP);
    private static final RawAnimation ANIM_WARN = RawAnimation.begin().then("warn", LoopType.LOOP);
    private static final RawAnimation ANIM_WALK = RawAnimation.begin().then("walk", LoopType.LOOP);
    private static final RawAnimation ANIM_DEFENSE_LOCK = RawAnimation.begin().then("defense_lock", LoopType.HOLD_ON_LAST_FRAME);
    private static final RawAnimation ANIM_HURT_FLINCH = RawAnimation.begin().then("hurt_flinch", LoopType.PLAY_ONCE);

    private static final EntityDataAccessor<Integer> DATA_STATE =
            SynchedEntityData.defineId(IronSulfideCrustaceanEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ARMOR_INTEGRITY_PCT =
            SynchedEntityData.defineId(IronSulfideCrustaceanEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_STATE_START_TICK =
            SynchedEntityData.defineId(IronSulfideCrustaceanEntity.class, EntityDataSerializers.INT);

    private int stateTicks = 0;
    private int lockCooldown = 0;
    private int pincerCooldown = 0;
    private int steamBurstCooldown = 0;
    private int roamIdleTicks = 0;
    private int carapaceBrokenTicks = 0;
    private double lungeDirX = 0.0;
    private double lungeDirZ = 1.0;
    private boolean pincerHitDealt = false;
    private boolean shellSlamDealt = false;
    private BossCombatGraphRegistry.AttackNode activeNode = null;
    private long lastFedTick = -20000L;
    private int pacifiedTicks = 0;

    public IronSulfideCrustaceanEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level, 0.16);
        this.xpReward = 7;
        applyCreatureStatsFromRegistry(false);
    }

    @Override
    public String getCreatureDefinitionId() {
        return "iron_sulfide_crustacean";
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 34.0)
                .add(Attributes.MOVEMENT_SPEED, 0.16)
                .add(Attributes.ARMOR, 14.0)
                .add(Attributes.ARMOR_TOUGHNESS, 4.0)
                .add(Attributes.ATTACK_DAMAGE, 6.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.92)
                .add(Attributes.STEP_HEIGHT, 1.0)
                .add(Attributes.FOLLOW_RANGE, 16.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_STATE, STATE_ROAM);
        builder.define(DATA_ARMOR_INTEGRITY_PCT, 100);
        builder.define(DATA_STATE_START_TICK, 0);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new WaterAvoidingRandomStrollGoal(this, 1.0, 20) {
            @Override
            public boolean canUse() {
                return getBehaviorState() == STATE_ROAM && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return getBehaviorState() == STATE_ROAM && super.canContinueToUse();
            }
        });
    }

    @Override
    protected PlayState handleCreatureMovementAnimation(AnimationTest<SecretFireCreatureBase> state) {
        if (motionState.getWalkWeight() > 0.03f && getBehaviorState() == STATE_ROAM) {
            return state.setAndContinue(ANIM_WALK);
        }
        return state.setAndContinue(ANIM_IDLE);
    }

    @Override
    protected PlayState handleCreatureCombatAnimation(AnimationTest<SecretFireCreatureBase> state) {
        if (isDyingCollapse()) {
            return PlayState.STOP;
        }
        int s = getBehaviorState();
        if (s == STATE_DEFENSE_LOCK) {
            return state.setAndContinue(ANIM_DEFENSE_LOCK);
        }
        if (s == STATE_WARN || s == STATE_PINCER_WINDUP || s == STATE_PINCER_LUNGE) {
            return state.setAndContinue(ANIM_WARN);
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

    public int getBehaviorState() {
        return entityData.get(DATA_STATE);
    }

    public int getStateStartTick() {
        return entityData.get(DATA_STATE_START_TICK);
    }

    public boolean isAnchored() {
        return getBehaviorState() == STATE_DEFENSE_LOCK;
    }

    /** Pure cooldown rule for the pacifying feed loop (headless-testable). */
    public static boolean canShedPlateFromFeeding(long nowTick, long lastFedTick) {
        return (nowTick - lastFedTick) >= FEED_SHED_COOLDOWN_TICKS;
    }

    public boolean isPacified() {
        return pacifiedTicks > 0;
    }

    // Saved so a chunk reload no longer resets the feed cooldown (repeatable plate farm) or the calm state.
    @Override
    public void addAdditionalSaveData(net.minecraft.world.level.storage.ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putLong("LastFedTick", lastFedTick);
        output.putInt("PacifiedTicks", pacifiedTicks);
    }

    @Override
    public void readAdditionalSaveData(net.minecraft.world.level.storage.ValueInput input) {
        super.readAdditionalSaveData(input);
        lastFedTick = input.getLongOr("LastFedTick", -20000L);
        pacifiedTicks = Math.max(0, input.getIntOr("PacifiedTicks", 0));
    }

    public int getPacifiedTicks() {
        return pacifiedTicks;
    }

    @Override
    protected net.minecraft.world.InteractionResult mobInteract(Player player, net.minecraft.world.InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        boolean sulfur = held.is(SecretFireItems.SULFUR_CHUNK);
        boolean magma = held.is(net.minecraft.world.item.Items.MAGMA_CREAM);
        if ((!sulfur && !magma) || !isAlive() || isDyingCollapse() || isCreatureStaggered()
                || getBehaviorState() == STATE_DEFENSE_LOCK) {
            return super.mobInteract(player, hand);
        }
        if (!(level() instanceof ServerLevel level)) {
            return net.minecraft.world.InteractionResult.SUCCESS;
        }
        if (!player.isCreative()) {
            held.shrink(1);
        }
        pacifiedTicks = PACIFIED_TICKS;
        setTarget(null);
        clearJsonAttackState();
        activeNode = null;
        if (getBehaviorState() != STATE_ROAM) {
            setBehaviorState(STATE_ROAM);
        }
        level.playSound(null, getX(), getY() + 0.4, getZ(), SecretFireSounds.CRUSTACEAN_STEAM,
                SoundSource.NEUTRAL, 0.70f, 1.14f);
        level.sendParticles(ParticleTypes.HEART, getX(), getY() + 0.55, getZ(), 3, 0.28, 0.20, 0.28, 0.01);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, getX(), getY() + 0.40, getZ(), 5, 0.26, 0.18, 0.26, 0.012);
        long now = level.getGameTime();
        if (canShedPlateFromFeeding(now, lastFedTick)) {
            lastFedTick = now;
            spawnAtLocation(level, new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE));
            if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
                sp.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(
                        "hint.secretfire.crustacean_pacified"));
            }
        } else if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
            sp.sendOverlayMessage(net.minecraft.network.chat.Component.translatable(
                    "hint.secretfire.crustacean_already_fed"));
        }
        return net.minecraft.world.InteractionResult.SUCCESS;
    }

    public int getArmorPlateIntegrityPct() {
        return entityData.get(DATA_ARMOR_INTEGRITY_PCT);
    }

    public boolean isVulnerableState() {
        return getArmorPlateIntegrityPct() == 0;
    }

    private void setBehaviorState(int state) {
        entityData.set(DATA_STATE, state);
        entityData.set(DATA_STATE_START_TICK, this.tickCount);
        stateTicks = 0;
    }

    public static boolean isNearMagmaHeat(LevelAccessor level, BlockPos center, int radius) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    BlockState state = level.getBlockState(cursor);
                    if (state.is(Blocks.MAGMA_BLOCK)
                            || state.is(Blocks.LAVA)
                            || state.is(SecretFireBlocks.GEOTHERMAL_VEIN_STONE)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static void alertNearbyBlockBreak(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return;
        }
        AABB box = new AABB(pos).inflate(6.0);
        for (IronSulfideCrustaceanEntity crustacean : level.getEntitiesOfClass(IronSulfideCrustaceanEntity.class, box)) {
            if (crustacean.isAlive() && crustacean.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 36.0) {
                crustacean.enterDefenseLock(level);
            }
        }
    }

    private void enterDefenseLock(ServerLevel level) {
        if (getBehaviorState() != STATE_DEFENSE_LOCK) {
            activeNode = beginJsonAttack("shell_slam");
            shellSlamDealt = false;
            setBehaviorState(STATE_DEFENSE_LOCK);
            level.playSound(null, getX(), getY() + 0.4, getZ(),
                    SecretFireSounds.CRUSTACEAN_HISS, SoundSource.NEUTRAL,
                    SecretFireSounds.varyVolume(random, 0.72f),
                    SecretFireSounds.varyPitch(random, 0.92f));
        }
        lockCooldown = 140;
        if (steamBurstCooldown <= 0) {
            ventScaldingSteam(level);
        }
    }

    /**
     * Forcibly shatters the crustacean's locked defense carapace when struck by superheated thermic cutters.
     */
    public void shatterDefenseLock(ServerLevel level) {
        lockCooldown = 180;
        carapaceBrokenTicks = 240;
        entityData.set(DATA_ARMOR_INTEGRITY_PCT, 0);
        if (getBehaviorState() == STATE_DEFENSE_LOCK || getBehaviorState() == STATE_WARN) {
            level.playSound(null, getX(), getY() + 0.5, getZ(),
                    SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.NEUTRAL,
                    SecretFireSounds.varyVolume(random, 0.78f),
                    SecretFireSounds.varyPitch(random, 1.06f));
            level.sendParticles(ParticleTypes.LAVA, getX(), getY() + 0.5, getZ(), 10, 0.35, 0.25, 0.35, 0.05);
            resumeRoamingImmediately();
        }
    }

    private void resumeRoamingImmediately() {
        clearJsonAttackState();
        activeNode = null;
        setBehaviorState(STATE_ROAM);
        roamIdleTicks = 0;
        Vec3 roam = DefaultRandomPos.getPos(this, 8, 4);
        if (roam != null) {
            getNavigation().moveTo(roam.x, roam.y, roam.z, 1.0);
        }
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (isDyingCollapse() || isCreatureStaggered()) {
            stopNavigationAndMoveControl();
            setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
            return;
        }

        stateTicks++;
        if (pacifiedTicks > 0) {
            // Fed and content: no aggro, no defense lock, just a slow magma-grazing wander.
            pacifiedTicks--;
            setTarget(null);
            clearJsonAttackState();
            activeNode = null;
            if (getBehaviorState() != STATE_ROAM) {
                setBehaviorState(STATE_ROAM);
            }
            if (!getNavigation().isInProgress() && (tickCount & 15) == 0) {
                Vec3 roam = DefaultRandomPos.getPos(this, 8, 4);
                if (roam != null) {
                    getNavigation().moveTo(roam.x, roam.y, roam.z, 0.7);
                }
            }
            if ((tickCount & 31) == 0) {
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                        getX(), getY() + 0.45, getZ(), 2, 0.20, 0.14, 0.20, 0.008);
            }
            return;
        }
        if (steamBurstCooldown > 0) {
            steamBurstCooldown--;
        }
        if (lockCooldown > 0) {
            lockCooldown--;
        }
        if (pincerCooldown > 0) {
            pincerCooldown--;
        }
        if (carapaceBrokenTicks > 0) {
            carapaceBrokenTicks--;
            if (carapaceBrokenTicks == 0) {
                entityData.set(DATA_ARMOR_INTEGRITY_PCT, 100);
            }
        }

        int curState = getBehaviorState();
        // Dolasma sirasinda 4 tickte bir cevre taramasi yaparak gereksiz alan yukunu onler.
        if (curState == STATE_ROAM && hurtTime == 0 && ((tickCount + getId()) & 3) != 0) {
            if (getTarget() != null && (!getTarget().isAlive() || getTarget() instanceof Player p && (p.isCreative() || p.isSpectator()))) {
                setTarget(null);
            }
            return;
        }

        tickThermotropicBehavior(level, false, 18.0f);
        Player nearby = DeadEarthEntityHelper.findNearestActivePlayer(level, this, 5.5);
        enforceValidTargetOrWait(false);

        switch (getBehaviorState()) {
            case STATE_ROAM -> {
                clearJsonAttackState();
                if (getTarget() == null && !getNavigation().isInProgress()) {
                    stopNavigationAndMoveControl();
                    if (++roamIdleTicks >= 18) {
                        resumeRoamingImmediately();
                    }
                } else {
                    roamIdleTicks = 0;
                }

                if (nearby != null && lockCooldown <= 0) {
                    setTarget(nearby);
                    double d2 = distanceToSqr(nearby);
                    if (d2 <= 2.3 * 2.3) {
                        enterDefenseLock(level);
                    } else if (d2 <= 4.8 * 4.8) {
                        setBehaviorState(STATE_WARN);
                        stopNavigationAndMoveControl();
                        level.playSound(null, getX(), getY() + 0.4, getZ(),
                                SecretFireSounds.CRUSTACEAN_WARN, SoundSource.NEUTRAL,
                                SecretFireSounds.varyVolume(random, 0.68f),
                                SecretFireSounds.varyPitch(random, 1.00f));
                        level.sendParticles(ParticleTypes.WHITE_SMOKE, getX(), getY() + 0.55, getZ(), 6, 0.3, 0.15, 0.3, 0.03);
                    }
                }
            }
            case STATE_WARN -> {
                stopNavigationAndMoveControl();
                if (nearby == null || distanceToSqr(nearby) > 5.4 * 5.4) {
                    setTarget(null);
                    stopNavigationAndMoveControl();
                    resumeRoamingImmediately();
                    return;
                }
                double dx = nearby.getX() - getX();
                double dz = nearby.getZ() - getZ();
                faceTowards(dx, dz, 12.0f);
                if (tickCount % 6 == 0) {
                    level.sendParticles(ParticleTypes.WHITE_SMOKE, getX(), getY() + 0.55, getZ(), 2, 0.25, 0.12, 0.25, 0.02);
                }
                double d2 = distanceToSqr(nearby);
                if (stateTicks >= 18 && d2 >= 2.0 * 2.0 && d2 <= 4.6 * 4.6 && pincerCooldown <= 0) {
                    double len = Math.max(0.001, Math.hypot(dx, dz));
                    lungeDirX = dx / len;
                    lungeDirZ = dz / len;
                    pincerHitDealt = false;
                    activeNode = beginJsonAttack("pincer_snap");
                    setBehaviorState(STATE_PINCER_WINDUP);
                    com.secretfire.sound.CombatFoleyDispatcher.playWindup(level, this, activeNode, 0.72f);
                } else if (d2 <= 2.3 * 2.3 || stateTicks >= 30) {
                    enterDefenseLock(level);
                }
            }
            case STATE_PINCER_WINDUP -> {
                int windupEnd = activeNode != null ? activeNode.windupEnd() : 10;
                double impulse = activeNode != null && activeNode.forwardImpulse() > 0.0 ? activeNode.forwardImpulse() : 0.58;
                advanceJsonAttackPhase(activeNode, stateTicks, pincerHitDealt);
                getNavigation().stop();
                setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
                faceTowards(lungeDirX, lungeDirZ, 26.0f);
                if (stateTicks == 4) {
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX() + lungeDirX * 0.55, getY() + 0.42,
                            getZ() + lungeDirZ * 0.55, 5, 0.18, 0.10, 0.18, 0.04);
                }
                if (stateTicks >= windupEnd) {
                    setBehaviorState(STATE_PINCER_LUNGE);
                    setDeltaMovement(lungeDirX * impulse, 0.15, lungeDirZ * impulse);
                    this.needsSync = true;
                    com.secretfire.sound.CombatFoleyDispatcher.playStrike(level, this, activeNode, 0.78f);
                }
            }
            case STATE_PINCER_LUNGE -> {
                int windupEnd = activeNode != null ? activeNode.windupEnd() : 10;
                int totalTick = windupEnd + stateTicks;
                int strikeSpan = activeNode != null ? activeNode.strikeSpan() : 6;
                int totalDur = resolveAttackDuration(activeNode, pincerHitDealt, windupEnd + 12);
                double hitRadius = activeNode != null ? Math.max(1.8, activeNode.hitboxRadius() + 1.25) : 2.35;
                float mult = activeNode != null ? activeNode.damageMultiplier() : 1.0f;

                advanceJsonAttackPhase(activeNode, totalTick, pincerHitDealt);
                faceTowards(lungeDirX, lungeDirZ, 10.0f);
                if (!pincerHitDealt && stateTicks <= strikeSpan) {
                    Player victim = DeadEarthEntityHelper.findNearestActivePlayer(level, this, hitRadius);
                    if (victim != null) {
                        pincerHitDealt = true;
                        if (victim.hurtServer(level, damageSources().mobAttack(this), 5.0f * mult)) {
                            victim.push(lungeDirX * 0.62, 0.20, lungeDirZ * 0.62);
                            victim.needsSync = true;
                        }
                        level.playSound(null, victim.getX(), victim.getY() + 0.6, victim.getZ(),
                                SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                                SecretFireSounds.varyVolume(random, 0.80f),
                                SecretFireSounds.varyPitch(random, 0.90f));
                        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, victim.getX(), victim.getY() + 0.7, victim.getZ(),
                                8, 0.25, 0.20, 0.25, 0.06);
                    }
                }
                if (totalTick >= totalDur || (horizontalCollision && stateTicks >= 4)) {
                    pincerCooldown = 65;
                    if (nearby != null && distanceToSqr(nearby) <= 3.2 * 3.2 && lockCooldown <= 0) {
                        enterDefenseLock(level);
                    } else {
                        resumeRoamingImmediately();
                    }
                }
            }
            case STATE_DEFENSE_LOCK -> {
                getNavigation().stop();
                setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
                advanceJsonAttackPhase(activeNode, stateTicks, shellSlamDealt);
                if (tickCount % 3 == 0) {
                    level.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 0.45, getZ(), 2, 0.55, 0.18, 0.55, 0.03);
                }
                if (stateTicks == 40 && steamBurstCooldown <= 0 && nearby != null) {
                    shellSlamDealt = true;
                    ventScaldingSteam(level);
                }
                // Unlock early at 45 ticks (~2.25s) if player already fled > 7 blocks away, max 80 ticks (4s)
                boolean threatGone = nearby == null;
                if (stateTicks >= 80 || (threatGone && stateTicks >= 45)) {
                    resumeRoamingImmediately();
                }
            }
            default -> resumeRoamingImmediately();
        }
    }

    private void ventScaldingSteam(ServerLevel level) {
        steamBurstCooldown = 28;
        level.playSound(null, getX(), getY() + 0.45, getZ(),
                SecretFireSounds.CRUSTACEAN_STEAM, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.74f),
                SecretFireSounds.varyPitch(random, 1.00f));
        level.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 0.45, getZ(), 26, 0.90, 0.35, 0.90, 0.08);
        level.sendParticles(ParticleTypes.WHITE_SMOKE, getX(), getY() + 0.50, getZ(), 16, 0.75, 0.25, 0.75, 0.05);

        AABB scaldBox = getBoundingBox().inflate(3.0, 1.5, 3.0);
        for (Player player : level.getEntitiesOfClass(Player.class, scaldBox)) {
            if (!player.isAlive() || player.isCreative() || player.isSpectator()) {
                continue;
            }
            if (player.distanceToSqr(this) <= 3.1 * 3.1) {
                player.hurtServer(level, damageSources().mobAttack(this), 2.5f);
                double dx = player.getX() - getX();
                double dz = player.getZ() - getZ();
                double len = Math.max(0.15, Math.hypot(dx, dz));
                player.push((dx / len) * 0.55, 0.22, (dz / len) * 0.55);
                player.needsSync = true;
            }
        }
    }

    private void faceTowards(double dx, double dz, float maxDeg) {
        faceCreatureTargetLockedAware(dx, dz, maxDeg);
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (isDyingCollapse()) {
            return false;
        }
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.hurtServer(level, source, amount);
        }
        LivingEntity attacker = source.getEntity() instanceof LivingEntity liv ? liv : null;
        boolean isArcCutter = attacker != null && attacker.getMainHandItem().is(SecretFireItems.THERMIC_CUTTER);
        boolean depletedArcCutter = isArcCutter
                && com.secretfire.item.ThermicCutterItem.isEdgeDepleted(attacker.getMainHandItem());
        if (isArcCutter && !depletedArcCutter) {
            shatterDefenseLock(level);
            return super.hurtServer(level, source, amount * 1.15f);
        }
        if (depletedArcCutter) {
            com.secretfire.item.ThermicCutterItem.warnEdgeDepleted(attacker);
        }

        boolean armoredShell = carapaceBrokenTicks <= 0;
        float baseEffective = evaluateArmoredWeaponHit(level, source, amount, armoredShell);
        if (attacker instanceof Player) {
            // A fed crawler drops its docility the instant it is struck.
            pacifiedTicks = 0;
        }
        if (isCreatureStaggered() && carapaceBrokenTicks <= 0) {
            carapaceBrokenTicks = 48;
            entityData.set(DATA_ARMOR_INTEGRITY_PCT, 0);
        }
        float effectiveAmount = isAnchored() ? baseEffective * 0.50f : baseEffective;
        boolean hurt = super.hurtServer(level, source, effectiveAmount);
        boolean ricocheted = hurt
                && armoredShell
                && !isCreatureStaggered()
                && !source.is(DamageTypeTags.IS_FIRE)
                && !source.is(DamageTypeTags.IS_FREEZING)
                && !isArmorPiercingHit(attacker, source)
                && computeIncomingFrontDot(source) >= 0.7071;
        if (ricocheted) {
            Vec3 center = position().add(0.0, getBbHeight() * 0.55, 0.0);
            Vec3 origin = attacker != null ? attacker.getEyePosition() : source.getSourcePosition();
            Vec3 toOrigin = origin != null ? origin.subtract(center) : getLookAngle();
            Vec3 hitPos = toOrigin.lengthSqr() > 1.0e-4
                    ? center.add(toOrigin.normalize().scale(getBbWidth() * 0.45))
                    : center;
            DeadEarthEntityHelper.emitArmorRicochet(level, hitPos, attacker);
        }
        if (hurt && isAlive() && carapaceBrokenTicks <= 0) {
            enterDefenseLock(level);
        }
        return hurt;
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource damageSource, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, damageSource, recentlyHit);
    }

    @Override
    public boolean fireImmune() {
        return true;
    }

    @Override
    protected boolean canRide(Entity vehicle) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SecretFireSounds.CRUSTACEAN_CREAK;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SecretFireSounds.CRUSTACEAN_CREAK;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SecretFireSounds.CRUSTACEAN_CREAK;
    }

    @Override
    public float getVoicePitch() {
        return SecretFireSounds.varyPitch(random, 0.94f);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return distanceToClosestPlayer > 96.0 * 96.0;
    }
}
