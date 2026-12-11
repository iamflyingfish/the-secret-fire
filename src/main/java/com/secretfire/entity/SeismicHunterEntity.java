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
import com.secretfire.network.AcousticWavePayload;
import com.secretfire.sound.SecretFireSounds;
import com.secretfire.world.SeismicSpatialGridManager;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Sismik Avcı (secretfire:seismic_hunter):
 * 6-stage reactive FSM with anti-freeze target-loss watchdog & Spatial Vibration Grid integration:
 * Matches sound/vibration emitters via Rust core spatial grid in batches and throttles calm
 * scans beyond 24 blocks while preserving instant full-rate wakeups on close proximity or impacts.
 */
public class SeismicHunterEntity extends SecretFireCreatureBase implements net.minecraft.world.entity.monster.Enemy {
    public static final int STATE_PROWL = 0;
    public static final int STATE_LISTEN = 1;
    public static final int STATE_STALK = 2;
    public static final int STATE_POUNCE_WINDUP = 3;
    public static final int STATE_POUNCE_STRIKE = 4;
    public static final int STATE_RECOVER = 5;

    /** Beyond this radius from its spawn anchor, the hunter abandons a cold trail and walks home. */
    public static final double TERRITORY_LEASH_RADIUS = 34.0;
    /** Ticks without any audible contact after which a cold trail is dropped (12s). */
    public static final int TERRITORY_LEASH_TIMEOUT_TICKS = 240;
    /** Decoy scanning radius for arrows, snowballs and pressure crystals. */
    public static final double DECOY_SCAN_RADIUS = 18.0;
    /** How far ahead the pounce aims at a moving target (max 1.4 blocks of lead). */
    public static final int POUNCE_LEAD_TICKS = 4;
    public static final double POUNCE_MAX_LEAD_BLOCKS = 1.4;

    private static final RawAnimation ANIM_IDLE_LISTEN = RawAnimation.begin().then("idle_listen", LoopType.LOOP);
    private static final RawAnimation ANIM_ALERT = RawAnimation.begin().then("alert", LoopType.HOLD_ON_LAST_FRAME);
    private static final RawAnimation ANIM_STALK = RawAnimation.begin().then("stalk", LoopType.LOOP);
    private static final RawAnimation ANIM_POUNCE_WINDUP = RawAnimation.begin().then("pounce_windup", LoopType.HOLD_ON_LAST_FRAME);
    private static final RawAnimation ANIM_POUNCE = RawAnimation.begin().then("pounce", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_RECOVER = RawAnimation.begin().then("recover", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_HURT_FLINCH = RawAnimation.begin().then("hurt_flinch", LoopType.PLAY_ONCE);

    private static final EntityDataAccessor<Integer> DATA_STATE =
            SynchedEntityData.defineId(SeismicHunterEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_STATE_START_TICK =
            SynchedEntityData.defineId(SeismicHunterEntity.class, EntityDataSerializers.INT);

    private double vibX = 0.0;
    private double vibY = 0.0;
    private double vibZ = 0.0;
    private boolean hasVibrationTarget = false;
    private boolean lastVibrationFromPlayer = false;
    private boolean audiblePlayerMatchedThisTick = false;
    private double cachedNearestPlayerDistSq = Double.MAX_VALUE;
    private boolean registeredInSpatialGrid = false;
    private double lungeDirX = 0.0;
    private double lungeDirZ = 1.0;
    private boolean strikeHitDealt = false;
    private int stateTicks = 0;
    private int investigationTicks = 0;
    private int clickCooldown = 0;
    private int prowlIdleTicks = 0;
    private int stalkStuckTicks = 0;
    private long lastAcousticRingTick = -100L;
    private BossCombatGraphRegistry.AttackNode activeAttackNode = null;
    private BlockPos homeAnchorPos = null;
    private int ticksWithoutAudibleContact = 0;
    private int decoyScanCooldown = 0;

    public SeismicHunterEntity(EntityType<? extends SeismicHunterEntity> entityType, Level level) {
        super(entityType, level, 0.24);
        this.xpReward = 12;
        applyCreatureStatsFromRegistry(false);
    }

    @Override
    public String getCreatureDefinitionId() {
        return "seismic_hunter";
    }

    /** A lean predator: quick locomotion blends, near-instant snap into the pounce. */
    @Override
    protected int getMovementTransitionTicks() {
        return 4;
    }

    @Override
    protected int getCombatTransitionTicks() {
        return 2;
    }

    /**
     * Predictive aim: a blind hunter that tracks vibrations still leads a fleeing target slightly, so
     * strafing in a straight line is punished while a real direction change still breaks the pounce.
     * Returns a normalized {@code [dirX, dirZ]}.
     */
    public static double[] computeLeadDirection(
            double selfX, double selfZ,
            double targetX, double targetZ,
            double targetVx, double targetVz,
            int leadTicks
    ) {
        if (!isFiniteValue(selfX) || !isFiniteValue(selfZ) || !isFiniteValue(targetX) || !isFiniteValue(targetZ)) {
            return new double[]{0.0, 1.0};
        }
        double vx = isFiniteValue(targetVx) ? targetVx : 0.0;
        double vz = isFiniteValue(targetVz) ? targetVz : 0.0;
        int ticks = Math.max(0, Math.min(leadTicks, POUNCE_LEAD_TICKS));
        double leadX = vx * ticks;
        double leadZ = vz * ticks;
        double leadLen = Math.hypot(leadX, leadZ);
        if (leadLen > POUNCE_MAX_LEAD_BLOCKS) {
            double scale = POUNCE_MAX_LEAD_BLOCKS / leadLen;
            leadX *= scale;
            leadZ *= scale;
        }
        double dx = (targetX + leadX) - selfX;
        double dz = (targetZ + leadZ) - selfZ;
        double len = Math.hypot(dx, dz);
        if (len < 1.0e-4) {
            return new double[]{0.0, 1.0};
        }
        return new double[]{dx / len, dz / len};
    }

    private static boolean isFiniteValue(double v) {
        return Double.isFinite(v);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 38.0)
                .add(Attributes.MOVEMENT_SPEED, 0.20)
                .add(Attributes.ATTACK_DAMAGE, 7.5)
                .add(Attributes.ARMOR, 5.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.35)
                .add(Attributes.STEP_HEIGHT, 1.2)
                .add(Attributes.FOLLOW_RANGE, 24.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_STATE, STATE_PROWL);
        builder.define(DATA_STATE_START_TICK, 0);
    }

    @Override
    protected PlayState handleCreatureMovementAnimation(AnimationTest<SecretFireCreatureBase> state) {
        if (motionState.getWalkWeight() > 0.03f) {
            return state.setAndContinue(ANIM_STALK);
        }
        return state.setAndContinue(ANIM_IDLE_LISTEN);
    }

    @Override
    protected PlayState handleCreatureCombatAnimation(AnimationTest<SecretFireCreatureBase> state) {
        if (isDyingCollapse()) {
            return PlayState.STOP;
        }
        return switch (getBehaviorState()) {
            case STATE_LISTEN -> state.setAndContinue(ANIM_ALERT);
            case STATE_POUNCE_WINDUP -> state.setAndContinue(ANIM_POUNCE_WINDUP);
            case STATE_POUNCE_STRIKE -> state.setAndContinue(ANIM_POUNCE);
            case STATE_RECOVER -> state.setAndContinue(ANIM_RECOVER);
            default -> PlayState.STOP;
        };
    }

    @Override
    protected PlayState handleCreatureFlinchAnimation(AnimationTest<SecretFireCreatureBase> state) {
        if (!isDyingCollapse() && motionState.isFlinching()) {
            return state.setAndContinue(ANIM_HURT_FLINCH);
        }
        return PlayState.STOP;
    }

    public float getRenderFlinchElapsedTicks(float partialTick) {
        return motionState.getRenderFlinchElapsedTicks(partialTick);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(3, new WaterAvoidingRandomStrollGoal(this, 1.0, 15) {
            @Override
            public boolean canUse() {
                return getBehaviorState() == STATE_PROWL && super.canUse();
            }

            @Override
            public boolean canContinueToUse() {
                return getBehaviorState() == STATE_PROWL && super.canContinueToUse();
            }
        });
    }

    public int getBehaviorState() {
        return entityData.get(DATA_STATE);
    }

    public int getStateStartTick() {
        return entityData.get(DATA_STATE_START_TICK);
    }

    private void setBehaviorState(int state) {
        entityData.set(DATA_STATE, state);
        entityData.set(DATA_STATE_START_TICK, this.tickCount);
        stateTicks = 0;
        stalkStuckTicks = 0;
    }

    /**
     * Pure leash rule used by headless tests: a cold trail outside the home territory is dropped.
     */
    public static boolean shouldReturnToTerritory(double distSqFromHome, int ticksWithoutContact) {
        return distSqFromHome > TERRITORY_LEASH_RADIUS * TERRITORY_LEASH_RADIUS
                && ticksWithoutContact >= TERRITORY_LEASH_TIMEOUT_TICKS;
    }

    /** Abandons a cold, distant trail and walks back to its spawn anchor instead of chasing forever. */
    private void returnToTerritory(ServerLevel level) {
        hasVibrationTarget = false;
        lastVibrationFromPlayer = false;
        audiblePlayerMatchedThisTick = false;
        investigationTicks = 0;
        ticksWithoutAudibleContact = 0;
        stalkStuckTicks = 0;
        clearJsonAttackState();
        activeAttackNode = null;
        setTarget(null);
        setBehaviorState(STATE_PROWL);
        prowlIdleTicks = 0;
        if (homeAnchorPos != null) {
            getNavigation().moveTo(homeAnchorPos.getX() + 0.5, homeAnchorPos.getY(), homeAnchorPos.getZ() + 0.5, 1.0);
        } else {
            returnToProwlAndMove();
        }
    }

    /**
     * Blind hunters can be baited: arrows, snowballs or pressure crystals that thud nearby are heard
     * as a fresh vibration target, so a quiet player can pull the hunter away from their path.
     */
    private void tickProjectileDecoy(ServerLevel level) {
        if (decoyScanCooldown > 0) {
            return;
        }
        int cur = getBehaviorState();
        if (cur == STATE_POUNCE_WINDUP || cur == STATE_POUNCE_STRIKE || cur == STATE_RECOVER) {
            return;
        }
        if (audiblePlayerMatchedThisTick) {
            return;
        }
        decoyScanCooldown = 4;
        AABB box = getBoundingBox().inflate(DECOY_SCAN_RADIUS);
        for (Projectile projectile : level.getEntitiesOfClass(Projectile.class, box)) {
            if (!projectile.isAlive()) {
                continue;
            }
            if (!projectile.onGround() && projectile.tickCount > 12) {
                continue;
            }
            hearVibration(level, projectile.getX(), projectile.getY(), projectile.getZ());
            lastVibrationFromPlayer = false;
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    projectile.getX(), projectile.getY() + 0.15, projectile.getZ(), 6, 0.22, 0.16, 0.22, 0.05);
            decoyScanCooldown = 20;
            return;
        }
    }

    private void returnToProwlAndMove() {
        hasVibrationTarget = false;
        lastVibrationFromPlayer = false;
        audiblePlayerMatchedThisTick = false;
        investigationTicks = 0;
        setTarget(null);
        setBehaviorState(STATE_PROWL);
        prowlIdleTicks = 0;
        Vec3 roam = DefaultRandomPos.getPos(this, 12, 6);
        if (roam != null) {
            getNavigation().moveTo(roam.x, roam.y, roam.z, 1.0);
        }
    }

    public static boolean isThunderMasking(ServerLevel level) {
        long t = level.getGameTime();
        long thunderCycle = t % 280L;
        float stormProgress = com.secretfire.world.DeadEarthNaturalPhenomenaManager.getSulfurAshStormProgress(t);
        // Volcanic thunder bursts OR peak sulfur-ash storm winds mask footsteps & tremors
        return (thunderCycle >= 20L && thunderCycle <= 105L) || (stormProgress >= 0.15f && stormProgress <= 0.88f);
    }

    public static void alertVibration(ServerLevel level, BlockPos pos, Player source, double radius) {
        if (level == null || pos == null) {
            return;
        }
        SeismicSpatialGridManager.enqueueVibration(
                level,
                pos.getX() + 0.5,
                pos.getY() + 0.5,
                pos.getZ() + 0.5,
                (float) radius,
                source
        );
    }

    public void setCachedNearestPlayerDistSq(double distSq) {
        this.cachedNearestPlayerDistSq = distSq;
    }

    public void clearAudibleDetectionThisTick() {
        this.audiblePlayerMatchedThisTick = false;
    }

    public void clearVibrationTarget() {
        this.hasVibrationTarget = false;
        this.lastVibrationFromPlayer = false;
        this.audiblePlayerMatchedThisTick = false;
        this.investigationTicks = 0;
        setTarget(null);
    }

    public void onSpatialVibrationMatched(ServerLevel level, double vx, double vy, double vz, boolean fromPlayer) {
        int prevState = getBehaviorState();
        this.audiblePlayerMatchedThisTick = fromPlayer;
        this.lastVibrationFromPlayer = fromPlayer;
        hearVibration(level, vx, vy, vz);
        if (fromPlayer && !isThunderMasking(level)) {
            long now = level.getGameTime();
            if (prevState == STATE_PROWL || now - lastAcousticRingTick >= 8L) {
                lastAcousticRingTick = now;
                double hx = getX();
                double hy = getEyeY();
                double hz = getZ();
                AcousticWavePayload payload = new AcousticWavePayload(vx, vy + 0.18, vz, hx, hy, hz, getId());
                for (ServerPlayer sp : level.players()) {
                    if (sp.distanceToSqr(hx, hy, hz) <= 38.0 * 38.0 || sp.distanceToSqr(vx, vy, vz) <= 38.0 * 38.0) {
                        ServerPlayNetworking.send(sp, payload);
                    }
                }
            }
        }
    }

    public void hearVibration(ServerLevel level, Vec3 pos) {
        if (pos != null) {
            hearVibration(level, pos.x, pos.y, pos.z);
        }
    }

    public void hearVibration(ServerLevel level, double vx, double vy, double vz) {
        this.vibX = vx;
        this.vibY = vy;
        this.vibZ = vz;
        this.hasVibrationTarget = true;
        this.investigationTicks = 80;
        int cur = getBehaviorState();
        if (cur == STATE_PROWL) {
            activeAttackNode = beginJsonAttack("echolocation_lock");
            setBehaviorState(STATE_LISTEN);
            emitSensorClick(level);
            level.playSound(null, getX(), getY() + 0.7, getZ(),
                    SecretFireSounds.STALKER_GROWL, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.68f),
                    SecretFireSounds.varyPitch(random, 0.98f));
        }
    }

    private void emitSensorClick(ServerLevel level) {
        if (clickCooldown > 0) {
            return;
        }
        clickCooldown = 14;
        level.playSound(null, getX(), getY() + 0.8, getZ(),
                SecretFireSounds.SEISMIC_HUNTER_CLICK, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.70f),
                SecretFireSounds.varyPitch(random, 0.98f));
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);

        if (!registeredInSpatialGrid) {
            registeredInSpatialGrid = true;
            SeismicSpatialGridManager.trackHunter(level, this);
        }

        if (isDyingCollapse() || isCreatureStaggered()) {
            stopNavigationAndMoveControl();
            setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
            return;
        }

        stateTicks++;
        if (clickCooldown > 0) {
            clickCooldown--;
        }
        if (homeAnchorPos == null) {
            homeAnchorPos = blockPosition().immutable();
        }
        if (decoyScanCooldown > 0) {
            decoyScanCooldown--;
        }
        if (audiblePlayerMatchedThisTick) {
            ticksWithoutAudibleContact = 0;
        } else {
            ticksWithoutAudibleContact++;
        }

        if (enforceValidTargetOrWait(false)) {
            clearVibrationTarget();
            clearJsonAttackState();
            activeAttackNode = null;
            if (getBehaviorState() != STATE_PROWL) {
                setBehaviorState(STATE_PROWL);
            }
            return;
        }
        if (hasVibrationTarget && lastVibrationFromPlayer && !audiblePlayerMatchedThisTick) {
            boolean shouldClearForStealth = false;
            if (getTarget() instanceof Player targetPlayer) {
                shouldClearForStealth = com.secretfire.world.ThermalFieldManager.isHypothermicStealth(targetPlayer);
            } else {
                boolean anyNearbyActive = false;
                boolean anyNonStealth = false;
                for (ServerPlayer sp : level.players()) {
                    if (!sp.isAlive() || sp.isCreative() || sp.isSpectator()) {
                        continue;
                    }
                    if (sp.distanceToSqr(this) <= 24.0 * 24.0) {
                        anyNearbyActive = true;
                        if (!com.secretfire.world.ThermalFieldManager.isHypothermicStealth(sp)) {
                            anyNonStealth = true;
                            break;
                        }
                    }
                }
                shouldClearForStealth = anyNearbyActive && !anyNonStealth;
            }
            if (shouldClearForStealth) {
                clearVibrationTarget();
                clearJsonAttackState();
                activeAttackNode = null;
                if (getBehaviorState() != STATE_PROWL) {
                    returnToProwlAndMove();
                }
                return;
            }
        }
        if (getTarget() == null && !hasVibrationTarget) {
            if (getNavigation().isDone() || !getNavigation().isInProgress()) {
                stopNavigationAndMoveControl();
            }
        }
        tickThermotropicBehavior(level, true, 24.0f);

        int curState = getBehaviorState();
        // Beyond 24 blocks and calmly prowling without an active target: throttle idle AI updates to 4-tick cadence
        if (curState == STATE_PROWL
                && !hasVibrationTarget
                && cachedNearestPlayerDistSq > DeadEarthEntityHelper.FULL_AI_RADIUS_SQ
                && ((tickCount + getId()) & 3) != 0) {
            return;
        }

        boolean thunderMask = isThunderMasking(level);
        boolean audibleThisTick = !thunderMask && audiblePlayerMatchedThisTick;

        tickProjectileDecoy(level);

        // Territory leash: a cold trail far from home is abandoned instead of a map-wide chase.
        if ((curState == STATE_STALK || curState == STATE_LISTEN) && homeAnchorPos != null
                && shouldReturnToTerritory(distanceToSqr(homeAnchorPos.getX() + 0.5, homeAnchorPos.getY() + 0.5, homeAnchorPos.getZ() + 0.5), ticksWithoutAudibleContact)) {
            returnToTerritory(level);
            return;
        }

        switch (curState) {
            case STATE_PROWL -> {
                clearJsonAttackState();
                activeAttackNode = null;
                if (!getNavigation().isInProgress()) {
                    if (++prowlIdleTicks >= 14) {
                        prowlIdleTicks = 0;
                        Vec3 roam = DefaultRandomPos.getPos(this, 12, 6);
                        if (roam != null) {
                            getNavigation().moveTo(roam.x, roam.y, roam.z, 1.0);
                        }
                    }
                } else {
                    prowlIdleTicks = 0;
                }
            }
            case STATE_LISTEN -> {
                stopNavigationAndMoveControl();
                advanceJsonAttackPhase(activeAttackNode, stateTicks, false);
                // Readable stealth states: cold cyan sensor pulse while merely suspicious.
                if ((tickCount & 5) == 0) {
                    level.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY() + 0.12, getZ(), 2, 0.16, 0.10, 0.16, 0.008);
                }
                if (thunderMask) {
                    // Storm noise drowns the trail: the hunter loses the scent faster and vents steam.
                    investigationTicks = Math.max(0, investigationTicks - 2);
                    if ((tickCount & 7) == 0) {
                        level.sendParticles(ParticleTypes.SMOKE, getX(), getEyeY(), getZ(), 2, 0.18, 0.12, 0.18, 0.012);
                    }
                }
                if (hasVibrationTarget) {
                    faceTarget(vibX - getX(), vibZ - getZ(), 24.0f);
                }
                int listenDur = activeAttackNode != null ? Math.max(8, activeAttackNode.durationTicks() - 2) : 10;
                if (stateTicks >= listenDur) {
                    if (hasVibrationTarget && investigationTicks > 0) {
                        clearJsonAttackState();
                        setBehaviorState(STATE_STALK);
                    } else {
                        clearJsonAttackState();
                        returnToProwlAndMove();
                    }
                }
            }
            case STATE_STALK -> {
                if (investigationTicks <= 0 || !hasVibrationTarget) {
                    returnToProwlAndMove();
                    return;
                }
                // Locked on: hot amber pulse so the player knows the hunter is committed to this line.
                if ((tickCount & 5) == 0) {
                    level.sendParticles(ParticleTypes.FLAME, getX(), getEyeY() + 0.10, getZ(), 2, 0.14, 0.09, 0.14, 0.006);
                }
                investigationTicks--;

                double dx = vibX - getX();
                double dz = vibZ - getZ();
                double horizDistSq = dx * dx + dz * dz;
                if (horizDistSq <= 3.2 * 3.2 && audibleThisTick) {
                    double len = Math.max(0.001, Math.hypot(dx, dz));
                    LivingEntity hunted = getTarget();
                    if (hunted == null) {
                        // Blind hunter: usually no vanilla target, so the lead never applied. The source
                        // within pounce reach is the nearest active player.
                        hunted = DeadEarthEntityHelper.findNearestActivePlayer(level, this, 4.5);
                    }
                    if (hunted != null) {
                        // Lead the pounce slightly so a sprinting target cannot outrun the lunge axis.
                        double[] lead = computeLeadDirection(
                                getX(), getZ(), hunted.getX(), hunted.getZ(),
                                hunted.getDeltaMovement().x, hunted.getDeltaMovement().z, POUNCE_LEAD_TICKS);
                        lungeDirX = lead[0];
                        lungeDirZ = lead[1];
                    } else {
                        lungeDirX = dx / len;
                        lungeDirZ = dz / len;
                    }
                    strikeHitDealt = false;
                    activeAttackNode = beginJsonAttack("predator_pounce");
                    setBehaviorState(STATE_POUNCE_WINDUP);
                    level.playSound(null, getX(), getY() + 0.7, getZ(),
                            SecretFireSounds.STALKER_GROWL, SoundSource.HOSTILE,
                            SecretFireSounds.varyVolume(random, 0.74f),
                            SecretFireSounds.varyPitch(random, 0.92f));
                    return;
                }

                // If arrived at last heard spot or navigation stalled while silent, abandon immediately and prowl
                if (horizDistSq <= 1.8 * 1.8) {
                    if (!audibleThisTick) {
                        returnToProwlAndMove();
                        return;
                    }
                    getNavigation().stop();
                } else {
                    if ((!getNavigation().isInProgress() && stateTicks > 4) || (tickCount % 5 == 0)) {
                        getNavigation().moveTo(vibX, vibY, vibZ, 1.85);
                    }
                    faceTarget(dx, dz, 22.0f);
                }

                // Anti-freeze watchdog: if horizontal speed stays ~0 for 18 ticks, target is unreachable -> return to prowl
                if (getDeltaMovement().horizontalDistanceSqr() < 1.0E-4) {
                    if (++stalkStuckTicks >= 18) {
                        returnToProwlAndMove();
                        return;
                    }
                } else {
                    stalkStuckTicks = 0;
                }

                if (tickCount % 20 == 0) {
                    emitSensorClick(level);
                }
            }
            case STATE_POUNCE_WINDUP -> {
                int windupEnd = activeAttackNode != null ? activeAttackNode.windupEnd() : 10;
                double impulse = activeAttackNode != null && activeAttackNode.forwardImpulse() > 0.0
                        ? activeAttackNode.forwardImpulse() : 0.68;
                advanceJsonAttackPhase(activeAttackNode, stateTicks, strikeHitDealt);
                getNavigation().stop();
                setDeltaMovement(0.0, Math.min(getDeltaMovement().y, 0.0), 0.0);
                faceTarget(lungeDirX, lungeDirZ, 30.0f);
                if (stateTicks == 1) {
                    com.secretfire.sound.CombatFoleyDispatcher.playWindup(level, this, activeAttackNode, 0.72f);
                }
                if (stateTicks >= windupEnd) {
                    setBehaviorState(STATE_POUNCE_STRIKE);
                    setDeltaMovement(lungeDirX * impulse, 0.24, lungeDirZ * impulse);
                    this.needsSync = true;
                    com.secretfire.sound.CombatFoleyDispatcher.playStrike(level, this, activeAttackNode, 0.78f);
                }
            }
            case STATE_POUNCE_STRIKE -> {
                int windupEnd = activeAttackNode != null ? activeAttackNode.windupEnd() : 10;
                int strikeSpan = activeAttackNode != null ? Math.max(6, activeAttackNode.strikeSpan()) : 10;
                double reach = activeAttackNode != null ? Math.max(1.8, activeAttackNode.hitboxRadius() + 1.0) : 2.15;
                advanceJsonAttackPhase(activeAttackNode, windupEnd + stateTicks, strikeHitDealt);
                faceTarget(lungeDirX, lungeDirZ, 12.0f);
                if (!strikeHitDealt) {
                    Player victim = DeadEarthEntityHelper.findNearestActivePlayer(level, this, reach);
                    if (victim != null) {
                        strikeHitDealt = true;
                        doHurtTarget(level, victim);
                        level.sendParticles(ParticleTypes.SMOKE, victim.getX(), victim.getY() + 0.9, victim.getZ(),
                                8, 0.28, 0.28, 0.28, 0.03);
                    }
                }
                if (stateTicks >= strikeSpan || horizontalCollision) {
                    setBehaviorState(STATE_RECOVER);
                }
            }
            case STATE_RECOVER -> {
                int strikeEnd = activeAttackNode != null ? activeAttackNode.strikeEnd() : 20;
                int recTotal = activeAttackNode != null
                        ? Math.max(8, resolveAttackDuration(activeAttackNode, strikeHitDealt, 30) - strikeEnd)
                        : 14;
                advanceJsonAttackPhase(activeAttackNode, strikeEnd + stateTicks, strikeHitDealt);
                Vec3 cur = getDeltaMovement();
                setDeltaMovement(cur.x * 0.6, cur.y, cur.z * 0.6);
                if (stateTicks >= recTotal) {
                    clearJsonAttackState();
                    activeAttackNode = null;
                    if (audibleThisTick) {
                        setBehaviorState(STATE_STALK);
                    } else {
                        returnToProwlAndMove();
                    }
                }
            }
            default -> {
                clearJsonAttackState();
                returnToProwlAndMove();
            }
        }
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (isDyingCollapse()) {
            return false;
        }
        float scaledAmount = evaluateArmoredWeaponHit(level, source, amount, false);
        boolean hurt = super.hurtServer(level, source, scaledAmount);
        if (hurt && source.getEntity() instanceof LivingEntity attacker && !isThunderMasking(level)) {
            // Only investigate attacker if within 20 blocks and not sneaking/fled far away
            if (attacker.distanceToSqr(this) <= 20.0 * 20.0 && !(attacker instanceof Player p && (p.isCreative() || p.isSpectator()))) {
                hearVibration(level, attacker.getX(), attacker.getY(), attacker.getZ());
            } else {
                // Fleeing/distant shooter: scatter to a new roam spot instead of freezing
                returnToProwlAndMove();
            }
        }
        return hurt;
    }

    private void faceTarget(double dx, double dz, float maxDeg) {
        faceCreatureTargetLockedAware(dx, dz, maxDeg);
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource damageSource, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, damageSource, recentlyHit);
    }

    @Override
    protected boolean canRide(Entity vehicle) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SecretFireSounds.STALKER_CLICK;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SecretFireSounds.STALKER_GROWL;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SecretFireSounds.STALKER_GROWL;
    }

    @Override
    public float getVoicePitch() {
        return SecretFireSounds.varyPitch(random, 0.96f);
    }
}
