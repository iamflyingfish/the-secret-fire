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
import com.secretfire.item.SecretFireItems;
import com.secretfire.item.StarIronSwordItem;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.BossCombatFxPayload;
import com.secretfire.network.BossShockwavePayload;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
/*? if >= 26.2 {*/
import net.minecraft.world.entity.EntityTypes;
/*?}*/
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/**
 * Eldur ("Ember Knight Boss"):
 * Biomechanical armored boss driven by the zero-allocation Rust Utility AI + 60-tick Player Telemetry engine,
 * anatomy-bound dual weapons (Left-Hand Obsidian Cleaver & Right-Hand Magma Whip),
 * 6-shard Posture & Exposed Core Stagger system, Swept OBB / 6-segment Capsule hitboxes,
 * and anti-cheese environmental mastery.
 */
public class EmberKnightBossEntity extends SecretFireBossBase {
    public static final int ANIM_IDLE = 0;
    public static final int ANIM_WALK = 1;
    public static final int ANIM_SWORD_CLEAVE = 2;
    public static final int ANIM_WHIP_LASH = 3;
    public static final int ANIM_OBSIDIAN_SLAM = 4;
    public static final int ANIM_PHASE_SHIFT = 5;
    public static final int ANIM_CORE_NOVA = 6;
    public static final int ANIM_INTRO = 7;
    public static final int ANIM_DEATH = 8;
    public static final int ANIM_POMMEL_SHOVE = 9;
    public static final int ANIM_STAGGER = 10;
    public static final int ANIM_DORMANT_KNEEL = 11;
    public static final int ANIM_AWAKEN_RISE = 12;
    public static final int ANIM_PETRIFIED_MONUMENT = 13;
    public static final int ANIM_HESITATE_RECOGNITION = 14;
    public static final int ANIM_SNIFF = 18;
    public static final int ANIM_FIRESTORM_VORTEX = 19;
    public static final int ANIM_PARRY_STAGGER = 20;

    public static final int SNIFF_DURATION_TICKS = 38;
    public static final int PARRY_STAGGER_DURATION_TICKS = 26;

    public static final int LOCO_IDLE = 0;
    public static final int LOCO_WALK_FORWARD = 1;
    public static final int LOCO_STRAFE_LEFT = 2;
    public static final int LOCO_STRAFE_RIGHT = 3;
    public static final int LOCO_RUN_FORWARD = 4;
    public static final int LOCO_TURN_LEFT = 5;
    public static final int LOCO_TURN_RIGHT = 6;
    public static final int LOCO_CROUCH_IDLE = 7;
    public static final int LOCO_CROUCH_WALK = 8;

    private static final EntityDimensions STANDING_BOSS_DIMENSIONS =
            EntityDimensions.scalable(1.45f, 3.25f).withEyeHeight(2.78f);
    private static final EntityDimensions CROUCH_BOSS_DIMENSIONS =
            EntityDimensions.scalable(1.45f, 2.45f).withEyeHeight(2.05f);

    public static final int ATTACK_PHASE_NONE = 0;
    public static final int ATTACK_PHASE_ANTICIPATION = 1;
    public static final int ATTACK_PHASE_ACTIVE = 2;
    public static final int ATTACK_PHASE_RECOVERY = 3;

    // Whip tactic variants on ANIM_WHIP_LASH
    public static final int WHIP_VARIANT_MOLTEN_SNAG = 0;
    public static final int WHIP_VARIANT_LOW_ARC_LASH = 1;
    public static final int WHIP_VARIANT_ANTI_PILLAR = 2;
    public static final int WHIP_VARIANT_TUNNEL_THRUST = 3;
    public static final int WHIP_VARIANT_ANTI_AIR = 4;

    // Cleave tactic variants on ANIM_SWORD_CLEAVE (3-Stage Heavy Combo Stage 1 & Stage 2 + 360 Spin)
    public static final int CLEAVE_VARIANT_STAGE1_HORIZONTAL = 0;
    public static final int CLEAVE_VARIANT_DELAYED_HORIZONTAL = 1;
    public static final int CLEAVE_VARIANT_STAGE2_BACKHAND = 2;
    public static final int CLEAVE_VARIANT_SPIN_360 = 3;

    // Slam tactic variants on ANIM_OBSIDIAN_SLAM (including Stage 3 Lunge Ground Slam & Long-Range Magma Wave)
    public static final int SLAM_VARIANT_OVERHEAD = 0;
    public static final int SLAM_VARIANT_FEINT_OVERHEAD = 1;
    public static final int SLAM_VARIANT_PILLAR_TREMOR = 2;
    public static final int SLAM_VARIANT_STAGE3_LUNGE_SLAM = 3;
    public static final int SLAM_VARIANT_MAGMA_WAVE = 4;

    public static final int STAGGER_DURATION_TICKS = 60; // 3.0 seconds stagger_kneel
    public static final int DISSOLVE_DURATION_TICKS = 100; // 5.0 seconds Voldemort ash-flake disintegration

    private static final float BOSS_MAX_HEALTH = 350.0f;
    private static final double AGGRO_RANGE = 40.0;
    private static final double SHOCKWAVE_SYNC_RADIUS_SQ = 38.0 * 38.0;
    private static final double COMBAT_FX_RADIUS_SQ = 42.0 * 42.0;

    private static final RawAnimation ANIM_CLIP_IDLE =
            RawAnimation.begin().then("idle_breathing", LoopType.LOOP);
    private static final RawAnimation ANIM_CLIP_WALK =
            RawAnimation.begin().then("heavy_walk", LoopType.LOOP);
    private static final RawAnimation ANIM_CLIP_STRAFE =
            RawAnimation.begin().then("strafe_guard", LoopType.LOOP);
    private static final RawAnimation ANIM_CLIP_STRAFE_RIGHT =
            RawAnimation.begin().then("strafe_guard_right", LoopType.LOOP);
    private static final RawAnimation ANIM_CLIP_AWAKEN =
            RawAnimation.begin().then("awakening_rise", LoopType.HOLD_ON_LAST_FRAME);
    private static final RawAnimation ANIM_CLIP_OVERHEAD_SLAM =
            RawAnimation.begin().then("overhead_slam", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_CLIP_DELAYED_FEINT =
            RawAnimation.begin().then("delayed_overhead_feint", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_CLIP_WEAPON_STUCK_RECOVERY =
            RawAnimation.begin().then("weapon_stuck_recovery", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_CLIP_WIDE_CLEAVE =
            RawAnimation.begin().then("wide_cleave", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_CLIP_POMMEL_SHOVE =
            RawAnimation.begin().then("pommel_shove", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_CLIP_WHIP_SNAG =
            RawAnimation.begin().then("whip_snag_pull", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_CLIP_LOW_WHIP =
            RawAnimation.begin().then("low_whip_sweep", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_CLIP_STAGGER =
            RawAnimation.begin().then("stagger_kneel", LoopType.HOLD_ON_LAST_FRAME);
    private static final RawAnimation ANIM_CLIP_DORMANT =
            RawAnimation.begin().then("dormant_kneel", LoopType.LOOP);
    private static final RawAnimation ANIM_CLIP_PETRIFY =
            RawAnimation.begin().then("petrify_monument", LoopType.HOLD_ON_LAST_FRAME);
    private static final RawAnimation ANIM_CLIP_PHASE_SHIFT =
            RawAnimation.begin().then("secret_fire_awakening", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_CLIP_CORE_NOVA =
            RawAnimation.begin().then("core_nova", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_CLIP_FIRESTORM_VORTEX =
            RawAnimation.begin().then("firestorm_vortex", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_CLIP_DEATH =
            RawAnimation.begin().then("death_collapse", LoopType.HOLD_ON_LAST_FRAME);
    private static final RawAnimation ANIM_CLIP_CORE_PULSE =
            RawAnimation.begin().then("core_pulse", LoopType.LOOP);
    private static final RawAnimation ANIM_CLIP_HURT_FLINCH =
            RawAnimation.begin().then("hurt_flinch", LoopType.PLAY_ONCE);
    private static final RawAnimation ANIM_CLIP_HESITATE_RECOGNITION =
            RawAnimation.begin().then("hesitate_recognition", LoopType.HOLD_ON_LAST_FRAME);
    private static final RawAnimation ANIM_CLIP_TURN_LEFT =
            RawAnimation.begin().then("turn_left", LoopType.LOOP);
    private static final RawAnimation ANIM_CLIP_TURN_RIGHT =
            RawAnimation.begin().then("turn_right", LoopType.LOOP);
    private static final RawAnimation ANIM_CLIP_CROUCH_IDLE =
            RawAnimation.begin().then("crouch_idle", LoopType.LOOP);
    private static final RawAnimation ANIM_CLIP_CROUCH_WALK =
            RawAnimation.begin().then("crouch_walk", LoopType.LOOP);
    private static final RawAnimation ANIM_CLIP_SNIFF =
            RawAnimation.begin().then("sniff", LoopType.PLAY_ONCE);

    /** Maximum hip/body yaw turn speed in degrees per tick (~110 deg/sec) outside Active strike lock. */
    private static final float MAX_BODY_TURN_DEG_PER_TICK = 5.5f;
    /** 85% turn-rate lock during Active strike frames (only 15% of base turn speed allowed). */
    private static final float ACTIVE_STRIKE_TURN_MULTIPLIER = 0.15f;

    private static final EntityDataAccessor<Integer> DATA_ANIM_STATE =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ANIM_START_TICK =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_PHASE =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_CORE_CHARGE =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ACTION_DURATION =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ANTICIPATION_TICKS =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_TACTIC_VARIANT =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_RAGE_PCT =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ATTACK_PHASE =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_POSTURE_SHARDS =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_SHARD_SHUDDER_TICK =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_STRAFE_GUARDING =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_LOCOMOTION_STATE =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_MOVE_SPEED_SCALE =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_DISSOLVE_TICKS =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_CROUCHING_STANCE =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_LOCKDOWN_PROTOCOL =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<BlockPos> DATA_TETHER_ANCHOR_POS =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<Integer> DATA_HITSTOP_TICKS =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_ACTION_TICKS =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_OVERCHARGED_TIER =
            SynchedEntityData.defineId(EmberKnightBossEntity.class, EntityDataSerializers.BOOLEAN);

    protected final ServerBossEvent bossEvent = new ServerBossEvent(
            UUID.randomUUID(),
            Component.translatable("entity.secretfire.ember_knight_boss"),
            BossEvent.BossBarColor.YELLOW,
            BossEvent.BossBarOverlay.PROGRESS
    );

    protected final EmberKnightBlackboard bb = new EmberKnightBlackboard();
    protected final BossRootMotionController.GaitState rootMotionState = new BossRootMotionController.GaitState();
    protected boolean introDone = false;
    protected final java.util.Set<UUID> coopParticipants = new java.util.LinkedHashSet<>();
    private boolean coopScaled = false;
    private boolean phaseTransitionTriggered = false;
    private boolean eldurFlinchEmitted = false;
    private int customDeathTicks = 0;
    private int lastSyncedRageTier = 0;
    private int staggerHeartbeatCountdown = 0;
    private int clientLastActionStartTick = -1;
    private int locomotionHoldTicks = 0;
    private int actionTimeoutTicks = 0;
    private int hitstopTicks = 0;
    private int activeExtraRecoveryTicks = 0;

    public EmberKnightBossEntity(EntityType<? extends Monster> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 140;
        this.moveControl = new BossMoveControl(this);
        applyBossStatsFromRegistry(false);
    }

    @Override
    public String getBossDefinitionId() {
        return "eldur";
    }

    @Override
    public int getSyncedHitstopTicks() {
        return getHitstopTicks();
    }

    @Override
    public int getSyncedAttackPhase() {
        return getAttackPhase();
    }

    @Override
    public boolean isExposedWeakpointActive() {
        return getAttackPhase() == ATTACK_PHASE_RECOVERY
                || isStaggered()
                || getAnimState() == ANIM_SNIFF;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, BOSS_MAX_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0.215)
                .add(Attributes.ATTACK_DAMAGE, 12.0)
                .add(Attributes.ARMOR, 10.0)
                .add(Attributes.ARMOR_TOUGHNESS, 6.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.STEP_HEIGHT, 1.25)
                .add(Attributes.WATER_MOVEMENT_EFFICIENCY, 1.0)
                .add(Attributes.FOLLOW_RANGE, AGGRO_RANGE);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_ANIM_STATE, ANIM_INTRO);
        builder.define(DATA_ANIM_START_TICK, 0);
        builder.define(DATA_PHASE, 1);
        builder.define(DATA_CORE_CHARGE, 38);
        builder.define(DATA_ACTION_DURATION, 28);
        builder.define(DATA_ANTICIPATION_TICKS, 11);
        builder.define(DATA_TACTIC_VARIANT, 0);
        builder.define(DATA_RAGE_PCT, 0);
        builder.define(DATA_ATTACK_PHASE, ATTACK_PHASE_NONE);
        builder.define(DATA_POSTURE_SHARDS, EmberKnightBlackboard.MAX_POSTURE_SHARDS);
        builder.define(DATA_SHARD_SHUDDER_TICK, -100);
        builder.define(DATA_STRAFE_GUARDING, false);
        builder.define(DATA_LOCOMOTION_STATE, LOCO_IDLE);
        builder.define(DATA_MOVE_SPEED_SCALE, 1.0f);
        builder.define(DATA_DISSOLVE_TICKS, 0);
        builder.define(DATA_CROUCHING_STANCE, false);
        builder.define(DATA_LOCKDOWN_PROTOCOL, false);
        builder.define(DATA_TETHER_ANCHOR_POS, BlockPos.ZERO);
        builder.define(DATA_HITSTOP_TICKS, 0);
        builder.define(DATA_ACTION_TICKS, 0);
        builder.define(DATA_OVERCHARGED_TIER, false);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        if (DATA_CROUCHING_STANCE.equals(key) || DATA_ANIM_STATE.equals(key)) {
            refreshDimensions();
        }
        super.onSyncedDataUpdated(key);
    }

    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        if (pose == Pose.CROUCHING || isCrouchingStance()) {
            return CROUCH_BOSS_DIMENSIONS;
        }
        return STANDING_BOSS_DIMENSIONS;
    }

    @Override
    public void jumpFromGround() {
        // Unstoppable heavy walk: never hop or jump; 1.6m ledges are cleared directly via STEP_HEIGHT.
    }

    @Override
    public void setJumping(boolean jumping) {
        // Suppress vanilla MoveControl/JumpControl jump triggers permanently.
    }

    /*? if >= 26.2 {*/
    @Override
    public void knockback(double strength, double x, double z, DamageSource source, float attackDamage) {
        // Unstoppable obsidian colossus: zero knockback or flinch impulses on hit.
    }

    @Override
    public void knockback(double strength, double x, double z, DamageSource source, float attackDamage, boolean sync) {
        // Unstoppable obsidian colossus: zero knockback or flinch impulses on hit.
    }
    /*?} else {*/
    /*@Override
    public void knockback(double strength, double x, double z) {
        // Unstoppable obsidian colossus: zero knockback or flinch impulses on hit.
    }*/
    /*?}*/

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void push(double x, double y, double z) {
        // Unmovable basalt colossus: ignore all external push impulses.
    }

    @Override
    public void push(net.minecraft.world.entity.Entity entity) {
        // Unmovable basalt colossus: ignore entity collision shoves.
    }

    @Override
    public boolean ignoreExplosion(net.minecraft.world.level.Explosion explosion) {
        return true;
    }

    @Override
    protected PlayState handleBaseMovementAnimation(AnimationTest<SecretFireBossBase> state) {
        EmberKnightBossEntity boss = (EmberKnightBossEntity) state.animatable();
        int anim = boss.getAnimState();
        if (boss.getHitstopTicks() > 0) {
            state.setControllerSpeed(0.0f);
            return PlayState.CONTINUE;
        }
        if (boss.isDormantVigil() || anim == ANIM_DORMANT_KNEEL) {
            state.setControllerSpeed(1.0f);
            return state.setAndContinue(ANIM_CLIP_DORMANT);
        }
        if (boss.isPetrifiedMonument() || anim == ANIM_PETRIFIED_MONUMENT) {
            state.setControllerSpeed(1.0f);
            return state.setAndContinue(ANIM_CLIP_PETRIFY);
        }
        if (anim == ANIM_DEATH) {
            state.setControllerSpeed(1.0f);
            return state.setAndContinue(ANIM_CLIP_DEATH);
        }

        double clientHorizStep = Math.hypot(boss.getX() - boss.xo, boss.getZ() - boss.zo);
        double clientBps = Math.min(0.55, clientHorizStep) * 20.0;
        boolean realMoving = boss.motionState.getWalkWeight() > 0.03f;
        int loco = boss.getLocomotionState();
        float syncedScale = boss.getMoveSpeedScale();

        if (realMoving && (loco == LOCO_CROUCH_WALK || (boss.isCrouchingStance() && anim == ANIM_WALK))) {
            float clientScale = (float) (clientBps / BossRootMotionController.CROUCH_WALK_STRIDE_BLOCKS_PER_SEC);
            float speed = clientBps > 0.10 ? Mth.lerp(0.45f, syncedScale, clientScale) : syncedScale;
            state.setControllerSpeed(Mth.clamp(speed, 0.72f, 1.45f));
            return state.setAndContinue(ANIM_CLIP_CROUCH_WALK);
        }
        if (realMoving && (loco == LOCO_STRAFE_LEFT || loco == LOCO_STRAFE_RIGHT)) {
            float clientScale = (float) (clientBps / BossRootMotionController.STRAFE_GUARD_STRIDE_BLOCKS_PER_SEC);
            float speed = clientBps > 0.12 ? Mth.lerp(0.45f, syncedScale, clientScale) : syncedScale;
            state.setControllerSpeed(Mth.clamp(speed, 0.72f, 1.50f));
            return state.setAndContinue(loco == LOCO_STRAFE_RIGHT ? ANIM_CLIP_STRAFE_RIGHT : ANIM_CLIP_STRAFE);
        }
        if ((loco == LOCO_TURN_LEFT || loco == LOCO_TURN_RIGHT) && !realMoving) {
            state.setControllerSpeed(Mth.clamp(syncedScale, 0.72f, 1.45f));
            return state.setAndContinue(loco == LOCO_TURN_RIGHT ? ANIM_CLIP_TURN_RIGHT : ANIM_CLIP_TURN_LEFT);
        }
        if (realMoving) {
            float clientScale = (float) (clientBps / BossRootMotionController.HEAVY_WALK_STRIDE_BLOCKS_PER_SEC);
            float speed = clientBps > 0.15 ? Mth.lerp(0.45f, syncedScale, clientScale) : syncedScale;
            state.setControllerSpeed(Mth.clamp(speed, 0.75f, 1.38f));
            return state.setAndContinue(ANIM_CLIP_WALK);
        }
        if (loco == LOCO_CROUCH_IDLE || boss.isCrouchingStance()) {
            state.setControllerSpeed(1.0f);
            return state.setAndContinue(ANIM_CLIP_CROUCH_IDLE);
        }
        state.setControllerSpeed(1.0f);
        return state.setAndContinue(ANIM_CLIP_IDLE);
    }

    @Override
    protected PlayState handleBaseCombatAnimation(AnimationTest<SecretFireBossBase> state) {
        EmberKnightBossEntity boss = (EmberKnightBossEntity) state.animatable();
        int anim = boss.getAnimState();
        if (boss.getHitstopTicks() > 0) {
            state.setControllerSpeed(0.0f);
            return PlayState.CONTINUE;
        }
        if (boss.isDormantVigil() || boss.isPetrifiedMonument()
                || anim == ANIM_DORMANT_KNEEL || anim == ANIM_PETRIFIED_MONUMENT || anim == ANIM_DEATH) {
            clientLastActionStartTick = -1;
            return PlayState.STOP;
        }

        RawAnimation actionClip = switch (anim) {
            case ANIM_INTRO, ANIM_AWAKEN_RISE -> ANIM_CLIP_AWAKEN;
            case ANIM_OBSIDIAN_SLAM -> {
                if (boss.isWeaponStuckRecovery()) {
                    yield ANIM_CLIP_WEAPON_STUCK_RECOVERY;
                }
                yield boss.getTacticVariant() == SLAM_VARIANT_FEINT_OVERHEAD
                        ? ANIM_CLIP_DELAYED_FEINT
                        : ANIM_CLIP_OVERHEAD_SLAM;
            }
            case ANIM_SWORD_CLEAVE -> ANIM_CLIP_WIDE_CLEAVE;
            case ANIM_POMMEL_SHOVE -> ANIM_CLIP_POMMEL_SHOVE;
            case ANIM_WHIP_LASH -> boss.getTacticVariant() == WHIP_VARIANT_LOW_ARC_LASH
                    ? ANIM_CLIP_LOW_WHIP
                    : ANIM_CLIP_WHIP_SNAG;
            case ANIM_STAGGER, ANIM_PARRY_STAGGER -> ANIM_CLIP_STAGGER;
            case ANIM_PHASE_SHIFT -> ANIM_CLIP_PHASE_SHIFT;
            case ANIM_CORE_NOVA -> ANIM_CLIP_CORE_NOVA;
            case ANIM_HESITATE_RECOGNITION -> ANIM_CLIP_HESITATE_RECOGNITION;
            case ANIM_SNIFF -> ANIM_CLIP_SNIFF;
            case ANIM_FIRESTORM_VORTEX -> ANIM_CLIP_FIRESTORM_VORTEX;
            default -> null;
        };

        boolean holdLastFrameClip = anim == ANIM_INTRO
                || anim == ANIM_AWAKEN_RISE
                || anim == ANIM_STAGGER
                || anim == ANIM_PARRY_STAGGER
                || anim == ANIM_HESITATE_RECOGNITION;

        if (actionClip != null) {
            int startTick = boss.getAnimStartTick();
            if (startTick != clientLastActionStartTick && state.isCurrentAnimation(actionClip)) {
                state.controller().reset();
            }
            clientLastActionStartTick = startTick;

            if (holdLastFrameClip
                    || !state.isCurrentAnimation(actionClip)
                    || !state.controller().hasAnimationFinished()) {
                float speed = switch (anim) {
                    case ANIM_INTRO -> 1.20f;
                    case ANIM_PARRY_STAGGER -> 1.35f;
                    case ANIM_OBSIDIAN_SLAM, ANIM_SWORD_CLEAVE -> {
                        int actTick = boss.getSyncedActionTicks();
                        int syncedAnt = Math.max(10, boss.getAnticipationTicks());
                        int phase = boss.getAttackPhase();
                        if (phase == ATTACK_PHASE_ANTICIPATION) {
                            int holdStart = Math.max(6, syncedAnt - 6);
                            if (actTick >= holdStart) {
                                yield 0.16f;
                            }
                            float nativeAnt = anim == ANIM_SWORD_CLEAVE ? 10.0f : 12.0f;
                            yield Mth.clamp(nativeAnt / Math.max(6.0f, holdStart), 0.78f, 1.48f);
                        } else if (phase == ATTACK_PHASE_ACTIVE) {
                            yield 1.75f;
                        } else if (phase == ATTACK_PHASE_RECOVERY) {
                            yield anim == ANIM_OBSIDIAN_SLAM ? 0.82f : 0.90f;
                        }
                        yield 1.0f;
                    }
                    default -> 1.0f;
                };
                state.setControllerSpeed(speed);
                return state.setAndContinue(actionClip);
            }
        }
        clientLastActionStartTick = -1;
        return PlayState.STOP;
    }

    @Override
    protected PlayState handleBaseFlinchAnimation(AnimationTest<SecretFireBossBase> state) {
        EmberKnightBossEntity boss = (EmberKnightBossEntity) state.animatable();
        int anim = boss.getAnimState();
        if (boss.isDormantVigil()
                || (boss.isPetrifiedMonument() && boss.isEmberClaimed())
                || anim == ANIM_DORMANT_KNEEL
                || anim == ANIM_DEATH) {
            return PlayState.STOP;
        }
        if (boss.motionState.isFlinching() || boss.hurtTime > 0) {
            return state.setAndContinue(ANIM_CLIP_HURT_FLINCH);
        }
        return state.setAndContinue(ANIM_CLIP_CORE_PULSE);
    }

    @Override
    protected void registerGoals() {
        // Driven explicitly by the deterministic Rust Utility AI + Biomechanical FSM in customServerAiStep.
    }

    // Anti-boat, anti-water, and anti-cobweb arena handling

    @Override
    protected boolean canRide(Entity vehicle) {
        return false;
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    public void makeStuckInBlock(BlockState state, Vec3 motionMultiplier) {
        // Colossal heated armor tears straight through cobwebs & bushes without slowing down
        if (!level().isClientSide() && level() instanceof ServerLevel sl) {
            if ((state.is(Blocks.COBWEB) || state.is(Blocks.SWEET_BERRY_BUSH)) && canBreakBlockForBoss(sl)) {
                BlockPos pos = blockPosition();
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = 0; dy <= 2; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            BlockPos p = pos.offset(dx, dy, dz);
                            BlockState bs = sl.getBlockState(p);
                            if (bs.is(Blocks.COBWEB) || bs.is(Blocks.SWEET_BERRY_BUSH)) {
                                sl.destroyBlock(p, false, this);
                            }
                        }
                    }
                }
            }
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide()) {
            safeRemoveRustState(getId());
            this.bossEvent.setVisible(false);
            this.bossEvent.removeAllPlayers();
        }
        super.remove(reason);
    }

    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putInt("Phase", bb.phase);
        output.putBoolean("IntroDone", introDone);
        output.putBoolean("PhaseShiftDone", phaseTransitionTriggered);
        output.putBoolean("EldurFlinchEmitted", eldurFlinchEmitted);
        output.putFloat("Posture", bb.posture);
        output.putBoolean("OverchargedTier", isOverchargedTier());
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        bb.phase = Mth.clamp(input.getIntOr("Phase", 1), 1, 2);
        introDone = input.getBooleanOr("IntroDone", false);
        phaseTransitionTriggered = input.getBooleanOr("PhaseShiftDone", bb.phase >= 2);
        eldurFlinchEmitted = input.getBooleanOr("EldurFlinchEmitted", false);
        bb.posture = Mth.clamp(input.getFloatOr("Posture", EmberKnightBlackboard.MAX_POSTURE), 10.0f, EmberKnightBlackboard.MAX_POSTURE);
        entityData.set(DATA_PHASE, bb.phase);
        entityData.set(DATA_POSTURE_SHARDS, bb.computeShardCount());
        boolean savedOvercharged = input.getBooleanOr("OverchargedTier", false);
        if (savedOvercharged && !(this instanceof FirstWatchmanEntity)) {
            restoreOverchargedTierOnLoad();
        }
        if (bb.phase >= 2) {
            bossEvent.setColor(BossEvent.BossBarColor.RED);
            bossEvent.setOverlay(savedOvercharged ? BossEvent.BossBarOverlay.NOTCHED_12 : BossEvent.BossBarOverlay.NOTCHED_10);
        }
        if (introDone && getAnimState() == ANIM_INTRO) {
            setAnimState(ANIM_IDLE);
        }
        if (hasCustomName()) {
            bossEvent.setName(getDisplayName());
        }
    }

    @Override
    public void setCustomName(Component name) {
        super.setCustomName(name);
        bossEvent.setName(getDisplayName());
    }

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        bossEvent.addPlayer(player);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        bossEvent.removePlayer(player);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean isPersistenceRequired() {
        return true;
    }

    @Override
    public boolean causeFallDamage(double fallDistance, float damageMultiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        if (target == null || !target.isAlive() || target == this) {
            return false;
        }
        if (target instanceof Player p) {
            if (p.isSpectator()) {
                return false;
            }
            if (p.isCreative()) {
                return getLastHurtByMob() == p || getTarget() == p;
            }
        }
        return true;
    }

    // Synced accessors for renderer and combat systems

    public int getAnimState() {
        return entityData.get(DATA_ANIM_STATE);
    }

    public int getAnimStartTick() {
        return entityData.get(DATA_ANIM_START_TICK);
    }

    public int getPhase() {
        return entityData.get(DATA_PHASE);
    }

    public boolean isPhase2() {
        return entityData.get(DATA_PHASE) >= 2;
    }

    public int getCoreCharge() {
        return entityData.get(DATA_CORE_CHARGE);
    }

    public int getActionDurationTicks() {
        return entityData.get(DATA_ACTION_DURATION);
    }

    public int getAnticipationTicks() {
        return entityData.get(DATA_ANTICIPATION_TICKS);
    }

    public int getTacticVariant() {
        return entityData.get(DATA_TACTIC_VARIANT);
    }

    public int getRagePct() {
        return entityData.get(DATA_RAGE_PCT);
    }

    public int getAttackPhase() {
        return entityData.get(DATA_ATTACK_PHASE);
    }

    public int getPostureShards() {
        return entityData.get(DATA_POSTURE_SHARDS);
    }

    public int getShardShudderTick() {
        return entityData.get(DATA_SHARD_SHUDDER_TICK);
    }

    public boolean isStaggered() {
        return getAnimState() == ANIM_STAGGER || bb.staggerTicks > 0;
    }

    public boolean isStrafeGuarding() {
        return entityData.get(DATA_STRAFE_GUARDING);
    }

    protected void setStrafeGuarding(boolean strafing) {
        if (entityData.get(DATA_STRAFE_GUARDING) != strafing) {
            entityData.set(DATA_STRAFE_GUARDING, strafing);
        }
    }

    public int getLocomotionState() {
        return entityData.get(DATA_LOCOMOTION_STATE);
    }

    protected void setLocomotionState(int locoState) {
        int clamped = Mth.clamp(locoState, LOCO_IDLE, LOCO_CROUCH_WALK);
        if (entityData.get(DATA_LOCOMOTION_STATE) != clamped) {
            entityData.set(DATA_LOCOMOTION_STATE, clamped);
        }
    }

    public boolean isCrouchingStance() {
        return entityData.get(DATA_CROUCHING_STANCE);
    }

    protected void setCrouchingStance(boolean crouching) {
        if (entityData.get(DATA_CROUCHING_STANCE) != crouching) {
            entityData.set(DATA_CROUCHING_STANCE, crouching);
            setPose(crouching ? Pose.CROUCHING : Pose.STANDING);
            refreshDimensions();
        }
    }

    public boolean isLockdownProtocolActive() {
        return this instanceof FirstWatchmanEntity && entityData.get(DATA_LOCKDOWN_PROTOCOL);
    }

    protected void setLockdownProtocolActive(boolean active) {
        boolean next = active && (this instanceof FirstWatchmanEntity);
        if (entityData.get(DATA_LOCKDOWN_PROTOCOL) != next) {
            entityData.set(DATA_LOCKDOWN_PROTOCOL, next);
        }
    }

    public BlockPos getTetherAnchorPos() {
        return entityData.get(DATA_TETHER_ANCHOR_POS);
    }

    protected void setTetherAnchorPos(BlockPos pos) {
        BlockPos safePos = pos != null ? pos.immutable() : BlockPos.ZERO;
        if (!entityData.get(DATA_TETHER_ANCHOR_POS).equals(safePos)) {
            entityData.set(DATA_TETHER_ANCHOR_POS, safePos);
        }
    }

    public float getMoveSpeedScale() {
        return entityData.get(DATA_MOVE_SPEED_SCALE);
    }

    public int getDissolveTicks() {
        return entityData.get(DATA_DISSOLVE_TICKS);
    }

    public int getHitstopTicks() {
        return entityData.get(DATA_HITSTOP_TICKS);
    }

    public int getSyncedActionTicks() {
        return entityData.get(DATA_ACTION_TICKS);
    }

    public void triggerBossHitstop(ServerLevel level, int ticks, double sparkX, double sparkY, double sparkZ) {
        int clamped = Mth.clamp(ticks, 2, 4);
        this.hitstopTicks = Math.max(this.hitstopTicks, clamped);
        entityData.set(DATA_HITSTOP_TICKS, this.hitstopTicks);
        if (level != null) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, sparkX, sparkY, sparkZ, 16, 0.32, 0.25, 0.32, 0.14);
            level.sendParticles(ParticleTypes.CRIT, sparkX, sparkY + 0.1, sparkZ, 10, 0.28, 0.22, 0.28, 0.12);
        }
    }

    protected void setDissolveTicks(int ticks) {
        int clamped = Mth.clamp(ticks, 0, DISSOLVE_DURATION_TICKS);
        if (entityData.get(DATA_DISSOLVE_TICKS) != clamped) {
            entityData.set(DATA_DISSOLVE_TICKS, clamped);
        }
    }

    @Override
    public void handleEntityEvent(byte id) {
        // Suppress vanilla death poof white smoke clouds (event 60)
        if (id == 60) {
            return;
        }
        super.handleEntityEvent(id);
    }

    protected void setMoveSpeedScale(float speedScale) {
        float clamped = Mth.clamp(speedScale, 0.40f, 2.00f);
        if (Math.abs(entityData.get(DATA_MOVE_SPEED_SCALE) - clamped) >= 0.015f) {
            entityData.set(DATA_MOVE_SPEED_SCALE, clamped);
        }
    }

    /**
     * Latches active walk/strafe states on the server so low-velocity foot-plant frames or
     * navigation repaths never reset the GeckoLib locomotion controller back to idle mid-stride.
     */
    protected void updateServerLocomotionState(int desiredLoco, boolean immediate) {
        if (desiredLoco != LOCO_IDLE) {
            locomotionHoldTicks = 5;
            setLocomotionState(desiredLoco);
            return;
        }
        if (immediate) {
            locomotionHoldTicks = 0;
            setLocomotionState(LOCO_IDLE);
            setMoveSpeedScale(1.0f);
            return;
        }
        if (locomotionHoldTicks > 0) {
            locomotionHoldTicks--;
        }
        if (locomotionHoldTicks <= 0) {
            setLocomotionState(LOCO_IDLE);
            setMoveSpeedScale(1.0f);
        }
    }

    protected void applyThermalBurn(LivingEntity victim, float seconds) {
        if (this instanceof FirstWatchmanEntity || victim == null || seconds <= 0.0f) {
            return;
        }
        victim.igniteForSeconds(Math.min(1.2f, seconds));
    }

    public boolean isDormantVigil() {
        return false;
    }

    public boolean isPetrifiedMonument() {
        return false;
    }

    public boolean isEmberClaimed() {
        return false;
    }

    public boolean isExhaustedVigil() {
        return false;
    }

    public boolean isRecognitionStruggle() {
        return false;
    }

    public boolean isRecognitionArmorLocked() {
        return false;
    }

    protected void triggerShardShudder() {
        entityData.set(DATA_SHARD_SHUDDER_TICK, tickCount);
    }

    protected boolean isAnchorLeashed() {
        return false;
    }

    protected boolean isAtAnchorEdge() {
        return false;
    }

    protected void clampToAnchorStep(ServerLevel level) {
    }

    protected double computePursuitSpeedScale() {
        // Weighty, deliberate colossus walk — never sprints or bursts ahead
        double baseSpeed = bb.phase >= 2 ? 0.98 : 0.92;
        return Math.min(1.04, baseSpeed * (1.0 + bb.rageRatio * 0.05));
    }

    protected double computeStrafeSpeedScale(boolean strafe) {
        return (strafe ? 0.105 : 0.125) + bb.rageRatio * 0.022;
    }

    protected int extraCleaverRecoveryTicks(boolean overheadSlam) {
        return 0;
    }

    protected int extraCooldownMaskFlags() {
        return 0;
    }

    protected void onAttackRecoveryTick(ServerLevel level, int animState, int recoveryElapsedTicks) {
    }

    protected boolean isRootMotionPinned() {
        int state = getAnimState();
        return state == ANIM_STAGGER
                || state == ANIM_DORMANT_KNEEL
                || state == ANIM_AWAKEN_RISE
                || state == ANIM_PETRIFIED_MONUMENT
                || state == ANIM_DEATH
                || state == ANIM_INTRO
                || state == ANIM_PHASE_SHIFT
                || state == ANIM_CORE_NOVA
                || state == ANIM_FIRESTORM_VORTEX
                || state == ANIM_SNIFF
                || getAttackPhase() == ATTACK_PHASE_RECOVERY;
    }

    private boolean overchargedTier = false;

    public boolean isOverchargedTier() {
        return overchargedTier || entityData.get(DATA_OVERCHARGED_TIER);
    }

    private void restoreOverchargedTierOnLoad() {
        this.overchargedTier = true;
        entityData.set(DATA_OVERCHARGED_TIER, true);
        var cfg = com.secretfire.config.SecretFireConfig.get();
        float hpScale = cfg.getBossHealthScale();
        float dmgScale = cfg.getBossDamageScale();
        var maxHp = getAttribute(Attributes.MAX_HEALTH);
        if (maxHp != null && maxHp.getBaseValue() < 459.0 * hpScale) {
            maxHp.setBaseValue(460.0);
            if (Math.abs(hpScale - 1.0f) > 0.001f) {
                maxHp.setBaseValue(460.0 * hpScale);
            }
        }
        var armor = getAttribute(Attributes.ARMOR);
        if (armor != null && armor.getBaseValue() < 13.5) {
            armor.setBaseValue(14.0);
        }
        var atk = getAttribute(Attributes.ATTACK_DAMAGE);
        if (atk != null && atk.getBaseValue() < 15.0 * dmgScale) {
            atk.setBaseValue(15.5);
            if (Math.abs(dmgScale - 1.0f) > 0.001f) {
                atk.setBaseValue(15.5 * dmgScale);
            }
        }
        Component overchargedName = Component.translatable("entity.secretfire.overcharged_eldur");
        if (!hasCustomName()) {
            setCustomName(overchargedName);
        }
        this.bossEvent.setName(overchargedName);
        this.bossEvent.setColor(BossEvent.BossBarColor.RED);
        this.bossEvent.setOverlay(BossEvent.BossBarOverlay.NOTCHED_12);
    }

    public void enableOverchargedTier() {
        if (this instanceof FirstWatchmanEntity) {
            return;
        }
        this.overchargedTier = true;
        entityData.set(DATA_OVERCHARGED_TIER, true);
        var cfg = com.secretfire.config.SecretFireConfig.get();
        float hpScale = cfg.getBossHealthScale();
        float dmgScale = cfg.getBossDamageScale();
        var maxHp = getAttribute(Attributes.MAX_HEALTH);
        if (maxHp != null) {
            maxHp.setBaseValue(460.0);
            if (Math.abs(hpScale - 1.0f) > 0.001f) {
                maxHp.setBaseValue(460.0 * hpScale);
            }
        }
        var armor = getAttribute(Attributes.ARMOR);
        if (armor != null) {
            armor.setBaseValue(14.0);
        }
        var atk = getAttribute(Attributes.ATTACK_DAMAGE);
        if (atk != null) {
            atk.setBaseValue(15.5 * dmgScale);
        }
        setHealth(460.0f);
        if (maxHp != null && Math.abs(hpScale - 1.0f) > 0.001f) {
            setHealth((float) maxHp.getValue());
        }
        Component overchargedName = Component.translatable("entity.secretfire.overcharged_eldur");
        setCustomName(overchargedName);
        this.bossEvent.setName(overchargedName);
        this.bossEvent.setColor(BossEvent.BossBarColor.RED);
        this.bossEvent.setOverlay(BossEvent.BossBarOverlay.NOTCHED_12);
    }

    public void beginSummonIntro() {
        introDone = false;
        setStrafeGuarding(false);
        setAnimState(ANIM_INTRO);
        bb.actionTicks = 0;
        bb.actionDuration = 35;
        entityData.set(DATA_ACTION_DURATION, 35);
        entityData.set(DATA_ANTICIPATION_TICKS, 14);
        entityData.set(DATA_TACTIC_VARIANT, 0);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_NONE);
        bb.actionImpactFired = false;
        entityData.set(DATA_CORE_CHARGE, 80);
        if (!level().isClientSide() && level() instanceof ServerLevel sl && !(this instanceof FirstWatchmanEntity) && !this.coopScaled) {
            this.coopScaled = true;
            com.secretfire.world.CoopProgressHandler.applyDynamicBossScaling(this, sl, position());
            com.secretfire.world.CoopProgressHandler.recordNearbyParticipants(this.coopParticipants, sl, position(), 48.0);
        }
    }

    protected void setAnimState(int state) {
        entityData.set(DATA_ANIM_STATE, state);
        entityData.set(DATA_ANIM_START_TICK, tickCount);
        if (state != ANIM_WALK && state != ANIM_IDLE) {
            setStrafeGuarding(false);
            updateServerLocomotionState(LOCO_IDLE, true);
        }
        if (state == ANIM_IDLE || state == ANIM_WALK || state == ANIM_DEATH || state == ANIM_STAGGER
                || state == ANIM_DORMANT_KNEEL || state == ANIM_PETRIFIED_MONUMENT) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_NONE);
        }
    }

    protected void setSyncedCoreCharge(int charge) {
        entityData.set(DATA_CORE_CHARGE, Mth.clamp(charge, 0, 100));
    }

    protected void setSyncedActionDuration(int ticks) {
        entityData.set(DATA_ACTION_DURATION, Math.max(1, ticks));
    }

    protected void setSyncedPostureShards(int shards) {
        entityData.set(DATA_POSTURE_SHARDS, Mth.clamp(shards, 0, EmberKnightBlackboard.MAX_POSTURE_SHARDS));
    }

    private double computeHitFrontDot(DamageSource source) {
        Vec3 hitOrigin = source.getSourcePosition();
        if (hitOrigin == null && source.getEntity() != null) {
            hitOrigin = source.getEntity().position();
        }
        if (hitOrigin == null) {
            return 0.0;
        }
        double dx = hitOrigin.x - getX();
        double dz = hitOrigin.z - getZ();
        double len = Math.hypot(dx, dz);
        if (len <= 1.0e-4) {
            return 0.0;
        }
        BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
        return bb.scratchBasis6[0] * (dx / len) + bb.scratchBasis6[1] * (dz / len);
    }

    protected float computeIncomingCombatDamage(ServerLevel level, DamageSource source, float amount) {
        LivingEntity attacker = source.getEntity() instanceof LivingEntity liv ? liv : null;
        boolean isProjectile = source.is(DamageTypeTags.IS_PROJECTILE);
        boolean starIronBlade = attacker != null
                && !isProjectile
                && attacker.getMainHandItem().getItem() instanceof StarIronSwordItem;
        BossCombatGraphRegistry.BossStats stats = getBossStats();
        float armorMult = 1.0f - Mth.clamp(stats.frontArmorReduction(), 0.0f, 0.95f);
        float weakspotMult = Math.max(1.0f, stats.exposedWeakspotMultiplier());

        if (getAnimState() == ANIM_PHASE_SHIFT) {
            return amount * 0.15f;
        }
        if (isStaggered()) {
            return amount * (starIronBlade ? Math.max(2.00f, weakspotMult + 0.35f) : Math.max(1.75f, weakspotMult + 0.15f));
        }
        if (getAnimState() == ANIM_SNIFF) {
            return amount * (starIronBlade ? 1.55f : Math.max(1.35f, weakspotMult * 0.90f));
        }
        double dotFront = computeHitFrontDot(source);
        int attackPhase = getAttackPhase();
        if (attackPhase == ATTACK_PHASE_RECOVERY) {
            if (dotFront <= 0.10) {
                return amount * (starIronBlade ? Math.max(1.65f, weakspotMult + 0.15f) : weakspotMult)
                        * (isLockdownProtocolActive() ? 0.75f : 1.0f);
            }
            return amount * (starIronBlade ? 1.20f : 1.05f) * (isLockdownProtocolActive() ? 0.65f : 1.0f);
        }
        if ((attackPhase == ATTACK_PHASE_NONE || attackPhase == ATTACK_PHASE_ANTICIPATION) && dotFront >= 0.7071) {
            // Mowzie's Wroughtnaut style 45-degree frontal armor deflection (data-driven reduction)
            return amount * armorMult;
        }
        if (isProjectile) {
            return amount * (isLockdownProtocolActive() ? 0.18f : 0.28f);
        }
        return amount * (isLockdownProtocolActive() ? 0.34f : 0.65f);
    }

    // Posture break and exposed-core weak-point damage resolution

    /**
     * Erodes the boss's 6-shard Posture bar and raises the synced 0..100 Thermal Instability meter
     * in lockstep (called on Recovery counter-hits, parry clashes, and Ak Siper blocks).
     */
    public void damagePosture(ServerLevel level, float postureLoss, LivingEntity sourceEntity) {
        if (!isAlive() || isStaggered() || isExhaustedVigil() || postureLoss <= 0.0f) {
            return;
        }
        int state = getAnimState();
        if (state == ANIM_INTRO || state == ANIM_PHASE_SHIFT || state == ANIM_DEATH) {
            return;
        }

        // If Lockdown Protocol (Ocak Bağı) is active and player lands a strong Ak Siper parry or exposed Sniff strike,
        // erode or rupture the hearth tether!
        if (isLockdownProtocolActive() && (postureLoss >= 30.0f || state == ANIM_SNIFF)) {
            weakenOrSeverLockdownTether(level, postureLoss >= 30.0f ? 105.0f : postureLoss * 1.35f, sourceEntity);
            if (!isLockdownProtocolActive()) {
                return;
            }
        }

        float instabilityGain = (postureLoss / EmberKnightBlackboard.MAX_POSTURE) * 100.0f;
        addThermalInstabilityInternal(level, instabilityGain, postureLoss, sourceEntity);
    }

    /**
     * Raises the synced 0..100 Thermal Instability gauge (e.g. dorsal weakpoint hits during
     * {@code weapon_stuck_recovery} or timed parries within 4 ticks of {@code strike_start}),
     * triggering the 60-tick {@code stagger_kneel} collapse once reaching 100%.
     */
    public void addThermalInstability(ServerLevel level, float instabilityGain, LivingEntity sourceEntity) {
        if (!isAlive() || isStaggered() || isExhaustedVigil() || instabilityGain <= 0.0f) {
            return;
        }
        int state = getAnimState();
        if (state == ANIM_INTRO || state == ANIM_PHASE_SHIFT || state == ANIM_DEATH) {
            return;
        }
        float postureEquiv = (instabilityGain / 100.0f) * EmberKnightBlackboard.MAX_POSTURE;
        addThermalInstabilityInternal(level, instabilityGain, postureEquiv, sourceEntity);
    }

    private void addThermalInstabilityInternal(
            ServerLevel level,
            float instabilityGain,
            float postureLoss,
            LivingEntity sourceEntity
    ) {
        int shardsBefore = bb.computeShardCount();
        float nextInstability = Mth.clamp(getThermalInstability() + instabilityGain, 0.0f, 100.0f);
        bb.posture = Math.max(0.0f, Math.min(bb.posture - postureLoss,
                EmberKnightBlackboard.MAX_POSTURE * (1.0f - nextInstability / 100.0f)));
        bb.postureRegenDelayTicks = 140; // 7 seconds before posture begins slowly recovering
        setThermalInstability(nextInstability);

        int shardsAfter = bb.computeShardCount();
        if (shardsAfter != shardsBefore) {
            entityData.set(DATA_POSTURE_SHARDS, shardsAfter);
            entityData.set(DATA_SHARD_SHUDDER_TICK, tickCount);
            emitVoxelShardCrackParticles(level);
            if (shardsAfter > 0) {
                playBossSound(SecretFireSounds.BOSS_HURT, 0.90f, 0.72f);
            }
        }

        if (nextInstability >= 99.9f || bb.posture <= 0.01f) {
            enterStaggerState(level, sourceEntity);
        }
    }

    /**
     * Weakens or severs the Lockdown Protocol (Ocak Bağı) energy tether when the player parries with Ak Siper
     * or strikes the exposed chest core during Sniff / Recovery.
     */
    public void weakenOrSeverLockdownTether(ServerLevel level, float tetherDamage, LivingEntity breaker) {
        if (!isLockdownProtocolActive() || tetherDamage <= 0.0f) {
            return;
        }
        bb.lockdownIntegrity = Math.max(0.0f, bb.lockdownIntegrity - tetherDamage);
        emitExposedCoreCritSparks(level);
        if (bb.lockdownIntegrity <= 0.01f) {
            severLockdownProtocolOverload(level, breaker);
        }
    }

    private void severLockdownProtocolOverload(ServerLevel level, LivingEntity breaker) {
        setLockdownProtocolActive(false);
        bb.lockdownIntegrity = 0.0f;
        bb.lockdownCooldownTicks = 180; // 9 seconds before Lockdown Protocol can re-latch

        // Massive posture fracture + overload stun
        bb.posture = Math.max(0.0f, bb.posture - 68.0f);
        entityData.set(DATA_POSTURE_SHARDS, bb.computeShardCount());
        entityData.set(DATA_SHARD_SHUDDER_TICK, tickCount);

        playBossSound(SecretFireSounds.BOSS_SHIELD_BREAK, 0.84f, 0.78f);
        playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.68f, 0.82f);
        emitVoxelShardCrackParticles(level);
        emitVoxelGridPulse(level, 3.6, 0xB84A14);
        broadcastShockwave(level, 0.76f, BossShockwavePayload.KIND_SLAM);

        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(this) <= 28.0 * 28.0) {
                sp.sendSystemMessage(
                        com.secretfire.text.Tx.c("⟦secretfire.world.t032⟧"),
                        true
                );
            }
        }

        if (bb.posture <= 18.0f) {
            enterStaggerState(level, breaker);
        } else {
            // Brief overload stun window even if posture didn't hit 0 yet
            enterStaggerState(level, breaker);
        }
    }

    protected BlockPos resolveLockdownAnchorPos(ServerLevel level) {
        if (bb.patrolCenter != null) {
            return bb.patrolCenter;
        }
        return blockPosition();
    }

    private void tickLockdownProtocol(ServerLevel level) {
        if (!isAlive()
                || isDormantVigil()
                || isPetrifiedMonument()
                || isExhaustedVigil()
                || isStaggered()
                || getTarget() == null) {
            if (isLockdownProtocolActive()) {
                setLockdownProtocolActive(false);
            }
            return;
        }

        BlockPos anchor = resolveLockdownAnchorPos(level);
        setTetherAnchorPos(anchor);

        if (!isLockdownProtocolActive()) {
            // Activate Lockdown Protocol when 6-shard Posture drops below 50% (< 60.0f) and cooldown is ready
            if (bb.lockdownCooldownTicks <= 0
                    && bb.posture > 0.01f
                    && bb.posture < EmberKnightBlackboard.MAX_POSTURE * 0.50f) {
                setLockdownProtocolActive(true);
                bb.lockdownIntegrity = 100.0f;
                entityData.set(DATA_CORE_CHARGE, 92);
                playBossSound(SecretFireSounds.HATCH_SEAL, 0.76f, 0.80f);
                emitVoxelGridPulse(level, 2.8, 0xB84A14);

                for (ServerPlayer sp : level.players()) {
                    if (sp.distanceToSqr(this) <= 28.0 * 28.0) {
                        sp.sendSystemMessage(
                                com.secretfire.text.Tx.c("⟦secretfire.world.t033⟧"),
                                true
                        );
                    }
                }
            }
            return;
        }

        // While Lockdown Protocol is active, steadily regenerate Posture from the hearth/monoliths
        if (getAnimState() != ANIM_SNIFF) {
            bb.posture = Math.min(EmberKnightBlackboard.MAX_POSTURE, bb.posture + 0.42f);
        }

        // Disengage cleanly once posture has been restored above 88%
        if (bb.posture >= EmberKnightBlackboard.MAX_POSTURE * 0.88f) {
            setLockdownProtocolActive(false);
            bb.lockdownCooldownTicks = 120;
        }
    }

    private void enterStaggerState(ServerLevel level, LivingEntity breaker) {
        bb.posture = 0.0f;
        bb.staggerTicks = STAGGER_DURATION_TICKS;
        bb.actionTicks = 0;
        bb.actionDuration = STAGGER_DURATION_TICKS;
        bb.actionImpactFired = false;
        staggerHeartbeatCountdown = 2;

        getNavigation().stop();
        setDeltaMovement(0.0, getDeltaMovement().y, 0.0);
        setWeaponStuckRecovery(false);
        setActiveAttackId("");
        setStateTick(0);
        setThermalInstability(100.0f);
        entityData.set(DATA_POSTURE_SHARDS, 0);
        entityData.set(DATA_SHARD_SHUDDER_TICK, tickCount);
        entityData.set(DATA_ACTION_DURATION, STAGGER_DURATION_TICKS);
        entityData.set(DATA_TACTIC_VARIANT, 0);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_RECOVERY);
        entityData.set(DATA_CORE_CHARGE, 100);
        setAnimState(ANIM_STAGGER);

        playBossSound(SecretFireSounds.HATCH_SEAL, 0.74f, 0.72f);
        playBossSound(SecretFireSounds.BOSS_SLAM, 0.82f, 0.78f);
        broadcastShockwave(level, 0.65f, BossShockwavePayload.KIND_SLAM);
        broadcastCombatFx(level, getX(), getY() + 1.4, getZ(), BossCombatFxPayload.EVENT_STAGGER_BREAK, 0.55f, 0);
        emitVoxelGridPulse(level, 2.6, 0xFF8F00);
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        int state = getAnimState();
        if (state == ANIM_DEATH) {
            return false;
        }
        if ((state == ANIM_INTRO || state == ANIM_AWAKEN_RISE) && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return false;
        }
        if (isOverloadTransitionActive() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            emitOverloadShieldPulse(level, source);
            return false;
        }
        if (tryDeflectOverheatedProjectile(level, source)) {
            return false;
        }
        com.secretfire.world.CoopProgressHandler.recordParticipant(this.coopParticipants, source);
        if (!(this instanceof FirstWatchmanEntity) && !this.coopScaled) {
            this.coopScaled = true;
            com.secretfire.world.CoopProgressHandler.applyDynamicBossScaling(this, level, position());
        }
        if (state == ANIM_PHASE_SHIFT && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            // Secret Fire Awakening: 85% damage resistance and uninterruptible posture during cast
            return super.hurtServer(level, source, amount * 0.15f);
        }

        LivingEntity attacker = source.getEntity() instanceof LivingEntity liv ? liv : null;
        boolean isProjectile = source.is(DamageTypeTags.IS_PROJECTILE);
        boolean starIronBlade = attacker != null
                && !isProjectile
                && attacker.getMainHandItem().getItem() instanceof StarIronSwordItem;
        float temperPostureMult = (starIronBlade && StarIronSwordItem.hasFoundryTemper(attacker.getMainHandItem()))
                ? 1.35f : 1.0f;

        double dotFront = computeHitFrontDot(source);
        int attackPhase = getAttackPhase();
        BossCombatGraphRegistry.BossStats stats = getBossStats();
        float armorMult = 1.0f - Mth.clamp(stats.frontArmorReduction(), 0.0f, 0.95f);
        float weakspotMult = Math.max(1.0f, stats.exposedWeakspotMultiplier());
        float modifiedAmount = amount;
        float postureDamage = 0.0f;
        boolean frontalDeflected = false;
        boolean backWeakpointCrit = false;

        if (isStaggered()) {
            // Exposed Thermal Core weak-point during 60-tick stagger_kneel: 2.0x critical damage!
            float critMult = starIronBlade ? Math.max(2.15f, weakspotMult + 0.25f) : weakspotMult;
            modifiedAmount = amount * critMult;
            backWeakpointCrit = true;
            emitExposedCoreCritSparks(level);
        } else if (state == ANIM_SNIFF) {
            modifiedAmount = amount * (starIronBlade ? 1.55f : Math.max(1.35f, weakspotMult * 0.90f));
            postureDamage = (starIronBlade ? 42.0f : 28.0f) * temperPostureMult;
            backWeakpointCrit = true;
            emitExposedCoreCritSparks(level);
            if (isLockdownProtocolActive()) {
                weakenOrSeverLockdownTether(level, starIronBlade ? 60.0f : 45.0f, attacker);
            }
        } else if (isWeaponStuckRecovery() || attackPhase == ATTACK_PHASE_RECOVERY) {
            // Heavy attack miss / weapon_stuck_recovery window: exposed dorsal thermal core takes 2.0x critical weakpoint hits & rapid posture buildup!
            if (dotFront <= 0.10) {
                modifiedAmount = amount * (starIronBlade ? Math.max(2.15f, weakspotMult + 0.15f) : weakspotMult)
                        * (isLockdownProtocolActive() ? 0.75f : 1.0f);
                postureDamage = (isWeaponStuckRecovery() ? (starIronBlade ? 52.0f : 40.0f) : (starIronBlade ? 46.0f : 32.0f)) * temperPostureMult;
                backWeakpointCrit = true;
                emitExposedCoreCritSparks(level);
            } else {
                modifiedAmount = amount * (starIronBlade ? 1.25f : 1.10f) * (isLockdownProtocolActive() ? 0.65f : 1.0f);
                postureDamage = (starIronBlade ? 34.0f : 22.0f) * temperPostureMult;
            }
            if (isLockdownProtocolActive()) {
                boolean critStrike = backWeakpointCrit || starIronBlade || amount >= 9.0f;
                weakenOrSeverLockdownTether(level, critStrike ? 65.0f : 38.0f, attacker);
            }
        } else if ((attackPhase == ATTACK_PHASE_NONE || attackPhase == ATTACK_PHASE_ANTICIPATION) && dotFront >= 0.7071) {
            // Mowzie's Wroughtnaut style frontal armor deflection (<= 45 degrees): data-driven reduction, metallic sparks & clank!
            modifiedAmount = amount * armorMult;
            postureDamage = isProjectile ? 1.0f : 3.0f;
            frontalDeflected = true;
        } else if (isProjectile) {
            modifiedAmount = amount * (isLockdownProtocolActive() ? 0.18f : 0.28f);
            postureDamage = isLockdownProtocolActive() ? 1.5f : 3.0f;
        } else {
            modifiedAmount = amount * (isLockdownProtocolActive() ? 0.34f : 0.65f);
            postureDamage = (starIronBlade ? 14.0f : 8.0f) * temperPostureMult * (isLockdownProtocolActive() ? 0.55f : 1.0f);
            if (isLockdownProtocolActive() && starIronBlade && amount >= 10.0f) {
                weakenOrSeverLockdownTether(level, 35.0f, attacker);
            }
        }

        Vec3 preHitVel = getDeltaMovement();
        if (!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            // Per-hit ceiling keeps the posture/telegraph loop meaningful against late-game weapons.
            modifiedAmount = EmberKnightAiCore.applyBossDamageCap(
                    modifiedAmount, getMaxHealth(), isStaggered() || backWeakpointCrit);
        }
        boolean hit = super.hurtServer(level, source, modifiedAmount);
        if (hit) {
            setDeltaMovement(0.0, Math.min(preHitVel.y, 0.0), 0.0);
            this.needsSync = true;
            BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
            double fx = bb.scratchBasis6[0];
            double fz = bb.scratchBasis6[1];

            if (frontalDeflected) {
                double sx = getX() + fx * 0.78;
                double sy = getY() + 1.58;
                double sz = getZ() + fz * 0.78;
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, sx, sy, sz, 14, 0.24, 0.22, 0.24, 0.14);
                level.sendParticles(ParticleTypes.CRIT, sx, sy, sz, 8, 0.20, 0.18, 0.20, 0.10);
                level.playSound(null, sx, sy, sz, SoundEvents.ANVIL_PLACE, SoundSource.HOSTILE,
                        SecretFireSounds.varyVolume(random, 0.56f), SecretFireSounds.varyPitch(random, 1.48f));
                level.playSound(null, sx, sy, sz, SoundEvents.SHIELD_BLOCK.value(), SoundSource.HOSTILE,
                        SecretFireSounds.varyVolume(random, 0.76f), SecretFireSounds.varyPitch(random, 1.24f));
                playBossSound(SecretFireSounds.CRUSTACEAN_CREAK, 0.58f, 0.86f);
            } else if (backWeakpointCrit) {
                double cx = getX() - fx * 0.55;
                double cy = getY() + 1.55;
                double cz = getZ() - fz * 0.55;
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, 16, 0.28, 0.26, 0.28, 0.14);
                level.sendParticles(ParticleTypes.CRIT, cx, cy, cz, 12, 0.24, 0.22, 0.24, 0.12);
                playBossSound(SecretFireSounds.BOSS_HURT, 0.68f, 1.22f);
                com.secretfire.sound.CombatFoleyDispatcher.playWeakspotHit(level, this, getActiveAttackNode(), cx, cy, cz);
                if (!isProjectile && amount >= 6.0f) {
                    triggerBossHitstop(level, 2, cx, cy, cz);
                }
            }

            if (postureDamage > 0.0f) {
                damagePosture(level, postureDamage, attacker);
            }
            if (attacker != null && attacker.isAlive() && canAttack(attacker)) {
                bb.recordDamageTaken(attacker, modifiedAmount, tickCount);
                LivingEntity current = getTarget();
                boolean shouldSwitch = current == null
                        || !current.isAlive()
                        || current == attacker
                        || EmberKnightAiCore.shouldSwitchThreatTarget(
                                bb.getThreatScore(current.getUUID()),
                                bb.getThreatScore(attacker.getUUID())
                        );
                if (shouldSwitch) {
                    boolean wasTarget = current == attacker;
                    setTarget(attacker);
                    bb.sampleTargetTelemetry(this, attacker, level.getGameTime());
                    bb.updateLineOfSightAndMemory(this, attacker);
                    if (!wasTarget && !isStaggered()) {
                        playBossSound(SecretFireSounds.HATCH_SEAL, 0.72f, 0.86f);
                        playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.68f, 0.92f);
                    }
                }
            }
        }
        return hit;
    }

    // Weightless ash-flake disintegration on defeat (100 ticks)

    @Override
    protected void tickDeath() {
        this.deathTime = 0; // Prevent vanilla 20-tick death timer & sideways tipping
        if (!level().isClientSide()) {
            if (getAnimState() != ANIM_DEATH) {
                setAnimState(ANIM_DEATH);
                entityData.set(DATA_ACTION_DURATION, DISSOLVE_DURATION_TICKS);
                entityData.set(DATA_TACTIC_VARIANT, 0);
                entityData.set(DATA_CORE_CHARGE, 88);
                entityData.set(DATA_POSTURE_SHARDS, 0);
                this.bossEvent.setProgress(0.0f);
                this.bossEvent.setVisible(false);
                this.setNoGravity(true);
                BossRootMotionController.pinHorizontalMotion(this);
                if (isEldurAudioProfile()) {
                    playEldurDeathCollapse();
                } else {
                    playBossSound(SecretFireSounds.BOSS_DEATH, 1.30f, 0.90f);
                }
            }
            customDeathTicks++;
            setDissolveTicks(customDeathTicks);
            BossRootMotionController.pinHorizontalMotion(this);
            setDeltaMovement(0.0, 0.0, 0.0);

            int remainingCharge = Math.max(0, Math.round(88.0f * (1.0f - (customDeathTicks / (float) DISSOLVE_DURATION_TICKS))));
            entityData.set(DATA_CORE_CHARGE, remainingCharge);

            if (level() instanceof ServerLevel sl) {
                onDissolveDeathTick(sl, customDeathTicks);
                spawnServerAshDissolveFlakes(sl, customDeathTicks);

                if (isEldurAudioProfile()) {
                    if (customDeathTicks == 24 || customDeathTicks == 48 || customDeathTicks == 72) {
                        playEldurDeathAftershock(customDeathTicks);
                    }
                } else if (customDeathTicks == 34 || customDeathTicks == 68) {
                    playBossSound(SecretFireSounds.INDUCTION_HUM, 0.45f, customDeathTicks == 34 ? 0.72f : 0.62f);
                }

                if (customDeathTicks >= DISSOLVE_DURATION_TICKS) {
                    remove(RemovalReason.KILLED);
                }
            }
        }
    }

    protected void onDissolveDeathTick(ServerLevel level, int dissolveTick) {
    }

    private void spawnServerAshDissolveFlakes(ServerLevel level, int dissolveTick) {
        float progress = Mth.clamp(dissolveTick / (float) DISSOLVE_DURATION_TICKS, 0.0f, 1.0f);

        // Extremities-to-core erosion bands: outer hands/feet/weapons first, torso/head/heart last
        double bandY = Mth.lerp(progress, 0.45, 1.65);
        double bandSpreadXZ = Mth.lerp(progress, 0.88, 0.24);
        double bandSpreadY = Mth.lerp(progress, 0.78, 0.30);

        int count = (dissolveTick % 3 == 0) ? 2 : 1;
        for (int i = 0; i < count; i++) {
            double ox = (random.nextDouble() - 0.5) * 2.0 * bandSpreadXZ;
            double oy = bandY + (random.nextDouble() - 0.5) * 2.0 * bandSpreadY;
            double oz = (random.nextDouble() - 0.5) * 2.0 * bandSpreadXZ;
            var opt = (i == 0 && (dissolveTick % 4 == 0)) ? ParticleTypes.ASH : ParticleTypes.ASH;
            // Send 1 crisp ash flake per call with upward drift (yd = +0.02)
            level.sendParticles(
                    opt,
                    getX() + ox,
                    getY() + Math.max(0.15, oy),
                    getZ() + oz,
                    0,
                    (random.nextDouble() - 0.5) * 0.010,
                    0.020,
                    (random.nextDouble() - 0.5) * 0.010,
                    1.0
            );
        }
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        if (this instanceof FirstWatchmanEntity) {
            return;
        }
        com.secretfire.world.CoopProgressHandler.recordNearbyParticipants(this.coopParticipants, level, position(), 64.0);
        spawnAtLocation(level, new ItemStack(SecretFireItems.CINDER_GREATSWORD));
        com.secretfire.world.CoopProgressHandler.distributeCriticalDrop(
                level, position(), this.coopParticipants, new ItemStack(SecretFireItems.COMMANDER_INSIGNIA)
        );
        com.secretfire.world.CoopProgressHandler.distributeCriticalDrop(
                level, position(), this.coopParticipants, new ItemStack(SecretFireItems.ABYSSAL_CORE)
        );
        int ingotCount = 1 + random.nextInt(2);
        spawnAtLocation(level, new ItemStack(SecretFireItems.STAR_IRON_INGOT, ingotCount));
        // eldur_awakened is now the finale advancement ("Son: Ateşin İmtihanı").
        com.secretfire.world.CoopProgressHandler.unlockMilestoneForCoop(
                level, position(), this.coopParticipants, "eldur_awakened"
        );
        for (ServerPlayer sp : com.secretfire.world.CoopProgressHandler.collectCoopRecipients(
                level, position(), this.coopParticipants, com.secretfire.world.CoopProgressHandler.REWARD_SHARE_RADIUS)) {
            SecretFireBridge.setTyrantDefeated(sp.getUUID().toString(), true);
        }
        if (entityTags().contains(com.secretfire.world.CommandExecutor.TRIAL_ENEMY_TAG)) {
            com.secretfire.world.CommandExecutor.recordTrialCoopParticipants(this.coopParticipants, position());
        }
    }

    private void maybeEmitEldurFlinch(ServerLevel level) {
        if (this.eldurFlinchEmitted || (this instanceof FirstWatchmanEntity)) {
            return;
        }
        this.eldurFlinchEmitted = true;
        playBossSound(SecretFireSounds.INDUCTION_HUM, 0.58f, 0.74f);
        playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.62f, 0.84f);
        var whisper = new com.secretfire.network.WhisperSubtitlePayload(
                com.secretfire.text.Tx.m("subtitle.secretfire.boss.eldur_core_overheat"),
                10, 76, 22, false
        );
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(this) <= 32.0 * 32.0) {
                ServerPlayNetworking.send(sp, whisper);
            }
        }
    }

    // Main server AI pipeline

    private int thermalBlindedTicks = 0;
    private Vec3 thermalBlindGhostPos = null;
    private int arenaNoPlayerTicks = 0;
    private int arenaRegenTick = 0;

    /** No survival player inside the arena for this long ends the encounter cleanly. */
    public static final int ARENA_RESET_IDLE_TICKS = 200;
    /** Players further than this are not considered "in the arena". */
    public static final double ARENA_RESET_PLAYER_RANGE = 48.0;

    /** Pure anti-stall rule used by headless tests. */
    public static boolean shouldResetArena(int idleTicksWithoutPlayer, boolean inCombat) {
        return inCombat && idleTicksWithoutPlayer >= ARENA_RESET_IDLE_TICKS;
    }

    /**
     * Anti-stall arena reset: when an abandoned arena has no players, Eldur walks his combat state back
     * to neutral and slowly rekindles so a re-entering player never meets a half-broken fight.
     */
    private void tickEldurArenaReset(ServerLevel level) {
        if (this instanceof FirstWatchmanEntity) {
            return;
        }
        boolean inCombat = getAnimState() != ANIM_INTRO && getAnimState() != ANIM_DEATH && isAlive();
        boolean anyPlayerNear = false;
        for (ServerPlayer sp : level.players()) {
            if (sp.isCreative() || sp.isSpectator() || !sp.isAlive()) {
                continue;
            }
            if (sp.distanceToSqr(this) <= ARENA_RESET_PLAYER_RANGE * ARENA_RESET_PLAYER_RANGE) {
                anyPlayerNear = true;
                break;
            }
        }
        if (!inCombat || anyPlayerNear) {
            arenaNoPlayerTicks = 0;
            arenaRegenTick = 0;
            return;
        }
        arenaNoPlayerTicks++;
        if (!shouldResetArena(arenaNoPlayerTicks, true)) {
            return;
        }
        setTarget(null);
        bossEvent.setProgress(getMaxHealth() > 0.0f ? Mth.clamp(getHealth() / getMaxHealth(), 0.0f, 1.0f) : 0.0f);
        if (++arenaRegenTick % 20 == 0) {
            float regen = Math.max(getMaxHealth() * 0.01f, 1.0f);
            if (getHealth() < getMaxHealth()) {
                setHealth(Math.min(getMaxHealth(), getHealth() + regen));
            }
            level.sendParticles(ParticleTypes.ASH,
                    BossHitboxGeometry.snapVoxel16(getX()),
                    BossHitboxGeometry.snapVoxel16(getY() + 1.9),
                    BossHitboxGeometry.snapVoxel16(getZ()),
                    4, 0.32, 0.34, 0.32, 0.008);
            level.sendParticles(ParticleTypes.FLAME,
                    BossHitboxGeometry.snapVoxel16(getX()),
                    BossHitboxGeometry.snapVoxel16(getY() + 1.55),
                    BossHitboxGeometry.snapVoxel16(getZ()),
                    2, 0.26, 0.22, 0.26, 0.010);
        }
    }

    private final com.secretfire.world.ThermalFieldManager.ThermalReading bossThermalScratch =
            new com.secretfire.world.ThermalFieldManager.ThermalReading();

    public void applyThermalBlind(int ticks, Vec3 flashOrigin) {
        if (ticks <= 0) return;
        this.thermalBlindedTicks = Math.max(this.thermalBlindedTicks, ticks);
        this.thermalBlindGhostPos = flashOrigin;
        if (level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 1.8, getZ(), 10, 0.45, 0.35, 0.45, 0.03);
        }
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);

        if (thermalBlindedTicks > 0) {
            thermalBlindedTicks--;
            if ((tickCount & 7) == 0) {
                if (com.secretfire.world.ThermalFieldManager.queryBestHeatFor(this, 22.0f, bossThermalScratch)) {
                    thermalBlindGhostPos = new Vec3(bossThermalScratch.x, bossThermalScratch.y, bossThermalScratch.z);
                }
                level.sendParticles(ParticleTypes.WHITE_ASH, getX(), getY() + 1.9, getZ(), 3, 0.35, 0.25, 0.35, 0.01);
            }
            if (thermalBlindGhostPos != null) {
                bb.lastKnownPos = thermalBlindGhostPos;
                bb.heardThreatPos = thermalBlindGhostPos;
                if (getNavigation() != null && (tickCount & 7) == 0) {
                    getNavigation().moveTo(thermalBlindGhostPos.x, thermalBlindGhostPos.y, thermalBlindGhostPos.z, 1.0);
                }
            }
            return;
        }

        if (enforceValidTargetOrWait(false)) {
            clearPendingMoveControl();
            bb.searchTicksRemaining = 0;
            bb.heardThreatPos = null;
            bb.lastKnownPos = Vec3.ZERO; // blackboard reads lastKnownPos without a null check
            if (getAnimState() == ANIM_WALK) {
                updateServerLocomotionState(LOCO_IDLE, true);
                setAnimState(ANIM_IDLE);
            }
        }

        if (!(this instanceof FirstWatchmanEntity) && !this.eldurFlinchEmitted && getTarget() instanceof ServerPlayer) {
            maybeEmitEldurFlinch(level);
        }

        if (isPassenger()) {
            stopRiding();
        }
        // Never fly, hop, or catapult upward; 1.6m ledges are climbed directly via STEP_HEIGHT.
        Vec3 curMotion = getDeltaMovement();
        if (curMotion.y > 0.0) {
            setDeltaMovement(curMotion.x, 0.0, curMotion.z);
            this.needsSync = true;
        }

        float healthRatio = getMaxHealth() > 0.0f ? Mth.clamp(getHealth() / getMaxHealth(), 0.0f, 1.0f) : 0.0f;
        bb.healthRatio = healthRatio;
        bb.rageRatio = Mth.clamp(1.0f - healthRatio, 0.0f, 1.0f);
        bb.rageTier = EmberKnightAiCore.rageTier(bb.rageRatio);
        int ragePct = Math.round(bb.rageRatio * 100.0f);
        if (getRagePct() != ragePct) {
            entityData.set(DATA_RAGE_PCT, ragePct);
        }
        if (!isExhaustedVigil() && bb.rageTier != lastSyncedRageTier) {
            lastSyncedRageTier = bb.rageTier;
            if (bb.rageTier >= 3) {
                bossEvent.setColor(BossEvent.BossBarColor.RED);
                bossEvent.setOverlay(BossEvent.BossBarOverlay.NOTCHED_12);
                playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.78f, 0.86f);
                playBossSound(SecretFireSounds.INDUCTION_HUM, 0.62f, 0.74f);
            } else if (bb.rageTier == 2) {
                bossEvent.setColor(BossEvent.BossBarColor.RED);
                bossEvent.setOverlay(BossEvent.BossBarOverlay.NOTCHED_10);
            } else if (bb.rageTier == 1) {
                bossEvent.setColor(BossEvent.BossBarColor.YELLOW);
                bossEvent.setOverlay(BossEvent.BossBarOverlay.NOTCHED_6);
            }
        }
        bossEvent.setProgress(healthRatio);

        tickEldurArenaReset(level);

        // Posture readability: armor seams glow hot right before the core collapses.
        if (!(this instanceof FirstWatchmanEntity) && !isStaggered() && isAlive()
                && bb.posture > 0.01f
                && bb.posture <= EmberKnightBlackboard.MAX_POSTURE * 0.30f
                && (tickCount & 3) == 0) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    getX(), getY() + 1.82, getZ(), 2, 0.42, 0.34, 0.42, 0.05);
            level.sendParticles(ParticleTypes.FLAME,
                    getX(), getY() + 1.42, getZ(), 1, 0.36, 0.28, 0.36, 0.01);
        }

        // Restrained voxel-snapped core embers for Eldur; cold frost dust and joint friction sparks for Eski Nobetci
        boolean isWatchman = this instanceof FirstWatchmanEntity;
        boolean reduceCoreClutter = bb.phase >= 2
                || bb.firestormTicks > 0
                || getAnimState() == ANIM_PHASE_SHIFT
                || getAnimState() == ANIM_FIRESTORM_VORTEX;
        int coreInterval = reduceCoreClutter ? 16 : 8;
        if (tickCount % coreInterval == 0 && isAlive()) {
            int count = isStaggered() ? 3 : (reduceCoreClutter ? 1 : (1 + bb.rageTier / 2));
            if (isWatchman) {
                level.sendParticles(
                        (tickCount & 16) == 0 ? ParticleTypes.SNOWFLAKE : ParticleTypes.WHITE_ASH,
                        BossHitboxGeometry.snapVoxel16(getX()),
                        BossHitboxGeometry.snapVoxel16(getY() + (isStaggered() ? 1.25 : 1.75)),
                        BossHitboxGeometry.snapVoxel16(getZ()),
                        1,
                        0.26, 0.30, 0.26, 0.008
                );
                if (getAttackPhase() != ATTACK_PHASE_NONE || getDeltaMovement().horizontalDistanceSqr() > 0.0004) {
                    level.sendParticles(
                            ParticleTypes.ELECTRIC_SPARK,
                            BossHitboxGeometry.snapVoxel16(getX()),
                            BossHitboxGeometry.snapVoxel16(getY() + 1.45),
                            BossHitboxGeometry.snapVoxel16(getZ()),
                            1,
                            0.28, 0.25, 0.28, 0.03
                    );
                }
            } else {
                level.sendParticles(
                        ParticleTypes.ASH,
                        BossHitboxGeometry.snapVoxel16(getX()),
                        BossHitboxGeometry.snapVoxel16(getY() + (isStaggered() ? 1.25 : 1.80)),
                        BossHitboxGeometry.snapVoxel16(getZ()),
                        count,
                        0.22, 0.28, 0.22, 0.010
                );
                if (isOverchargedTier()) {
                    level.sendParticles(
                            ParticleTypes.FLAME,
                            BossHitboxGeometry.snapVoxel16(getX()),
                            BossHitboxGeometry.snapVoxel16(getY() + 1.55),
                            BossHitboxGeometry.snapVoxel16(getZ()),
                            2,
                            0.36, 0.42, 0.36, 0.018
                    );
                }
            }
        }

        tickVoxelEmberTrace(level);
        tickScorchZone(level);
        tickFirestormVortex(level);
        tickMagmaWave(level);
        handleEnvironmentalObstacles(level);

        // 60-tick high-frequency target telemetry every tick; world scan & LOS every 2 ticks
        LivingEntity activeTarget = getTarget();
        if (activeTarget != null && activeTarget.isAlive()) {
            bb.sampleTargetTelemetry(this, activeTarget, level.getGameTime());
            updateHearthFlankTelemetry(level, activeTarget);
        }
        if (tickCount % 2 == 0) {
            perceiveEnvironment(level);
        }

        if (isExhaustedVigil()) {
            bb.posture = 0.0f;
            bb.postureRegenDelayTicks = 200;
        } else {
            bb.tickCooldowns(bb.phase, bb.rageTier, getCooldownSpeedMultiplier());
        }
        tryTriggerHalfHpOverload(level);
        if (this instanceof FirstWatchmanEntity) {
            tickLockdownProtocol(level);
        } else {
            setLockdownProtocolActive(false);
        }
        int desiredShards = isExhaustedVigil() ? 0 : bb.computeShardCount();
        if (getPostureShards() != desiredShards) {
            entityData.set(DATA_POSTURE_SHARDS, desiredShards);
        }
        if (!isStaggered() && !isExhaustedVigil()) {
            float syncedInstab = 100.0f * (1.0f - Mth.clamp(bb.posture / EmberKnightBlackboard.MAX_POSTURE, 0.0f, 1.0f));
            setThermalInstability(syncedInstab);
        }

        int state = getAnimState();
        updateDynamicCrouchStance(level, state);

        // 2-3 tick Hit-Stop freeze on heavy cleaver ground impact or Ak Siper parry clash
        if (this.hitstopTicks > 0) {
            this.hitstopTicks--;
            entityData.set(DATA_HITSTOP_TICKS, this.hitstopTicks);
            entityData.set(DATA_ACTION_TICKS, bb.actionTicks);
            setStateTick(bb.actionTicks);
            BossRootMotionController.pinHorizontalMotion(this);
            return;
        } else if (entityData.get(DATA_HITSTOP_TICKS) != 0) {
            entityData.set(DATA_HITSTOP_TICKS, 0);
        }

        // Mandatory state-lock watchdog: force IDLE + recomputePath if any non-idle/walk state exceeds 95 ticks or finishes without clearing.
        boolean transientActionState = state != ANIM_IDLE
                && state != ANIM_WALK
                && state != ANIM_DORMANT_KNEEL
                && state != ANIM_PETRIFIED_MONUMENT
                && state != ANIM_DEATH
                && !(state == ANIM_INTRO && bb.actionTicks == 0);
        if (transientActionState) {
            actionTimeoutTicks++;
            boolean exceededHardTimeout = actionTimeoutTicks > 95;
            boolean expiredCompletedClip = bb.actionDuration > 0
                    && bb.actionTicks >= bb.actionDuration
                    && state != ANIM_INTRO
                    && state != ANIM_STAGGER;
            if (exceededHardTimeout || expiredCompletedClip) {
                actionTimeoutTicks = 0;
                bb.actionTicks = 0;
                bb.actionDuration = 0;
                bb.postAttackPauseTicks = 0;
                bb.evasiveStrafeTicks = 0;
                bb.tunnelRepositionTicks = 0;
                activeExtraRecoveryTicks = 0;
                setWeaponStuckRecovery(false);
                setActiveAttackId("");
                setStateTick(0);
                entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_NONE);
                entityData.set(DATA_ACTION_TICKS, 0);
                setAnimState(ANIM_IDLE);
                getNavigation().recomputePath();
                state = ANIM_IDLE;
            }
        } else {
            actionTimeoutTicks = 0;
            setWeaponStuckRecovery(false);
            setActiveAttackId("");
            setStateTick(0);
            if (entityData.get(DATA_ACTION_TICKS) != 0) {
                entityData.set(DATA_ACTION_TICKS, 0);
            }
        }

        boolean phaseShiftNeeded = !phaseTransitionTriggered
                && isAlive()
                && !isStaggered()
                && getHealth() <= getMaxHealth() * 0.5f
                && state != ANIM_INTRO;

        if (phaseTransitionTriggered && (bb.phase < 2 || entityData.get(DATA_PHASE) < 2)) {
            bb.phase = 2;
            entityData.set(DATA_PHASE, 2);
        }

        EmberKnightAiCore.AiSnapshot snap = bb.toSnapshot(this, getTarget(), phaseShiftNeeded);
        EmberKnightAiCore.TopMode mode = EmberKnightAiCore.decideTopMode(snap);

        switch (mode) {
            case DEAD -> { }
            case INTRO -> runIntroState(level);
            case STAGGERED -> runStaggerState(level);
            case PHASE_SHIFT -> {
                if (state != ANIM_PHASE_SHIFT) {
                    startPhaseTransition(level);
                } else {
                    runPhaseTransition(level);
                }
            }
            case COMMITTED_ATTACK -> {
                switch (state) {
                    case ANIM_OBSIDIAN_SLAM -> runOverheadSlam(level);
                    case ANIM_SWORD_CLEAVE -> runWideCleave(level);
                    case ANIM_POMMEL_SHOVE -> runPommelShove(level);
                    case ANIM_WHIP_LASH -> runMagmaWhip(level);
                    case ANIM_CORE_NOVA -> runCoreNova(level);
                    case ANIM_FIRESTORM_VORTEX -> runFirestormVortex(level);
                    case ANIM_SNIFF -> runSniffTrack(level);
                    case ANIM_PARRY_STAGGER -> runParryStagger(level);
                    default -> setAnimState(ANIM_IDLE);
                }
            }
            case COMBAT -> runRustUtilityCombat(level);
            case SEARCH -> updateSearchAndHunt(level);
            case PATROL -> updatePatrol(level);
        }
        entityData.set(DATA_ACTION_TICKS, bb.actionTicks);
        setStateTick(bb.actionTicks);
    }

    // Rust utility AI dispatch and tactical spacing

    private void runRustUtilityCombat(ServerLevel level) {
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive()) {
            updatePatrol(level);
            return;
        }

        bb.tunnelRepositionTicks = 0;
        bb.evasiveStrafeTicks = 0;

        int cdMask = 0;
        if (bb.cleaverCooldown <= 0) cdMask |= SecretFireBridge.BOSS_CD_READY_CLEAVER;
        if (bb.shoveCooldown <= 0) cdMask |= SecretFireBridge.BOSS_CD_READY_SHOVE;
        if (bb.whipCooldown <= 0) cdMask |= SecretFireBridge.BOSS_CD_READY_WHIP;
        if (bb.phase >= 2 && bb.novaCooldown <= 0) cdMask |= SecretFireBridge.BOSS_CD_READY_NOVA;
        if (bb.firestormCooldown <= 0) cdMask |= SecretFireBridge.BOSS_CD_READY_FIRESTORM;
        if (bb.sniffCooldown <= 0 && (!bb.canSeeTarget || isLockdownProtocolActive())) {
            cdMask |= SecretFireBridge.BOSS_CD_READY_SNIFF;
        }
        if (isLockdownProtocolActive()) {
            cdMask |= SecretFireBridge.BOSS_CD_FLAG_LOCKDOWN_TETHER;
        }
        if (bb.sniffRevealedTicks > 0) {
            cdMask |= SecretFireBridge.BOSS_CD_FLAG_SNIFF_REVEALED;
        }
        if (bb.postAttackPauseTicks > 0) cdMask |= SecretFireBridge.BOSS_CD_FLAG_POST_PAUSE;
        if (bb.canSeeTarget) cdMask |= SecretFireBridge.BOSS_CD_FLAG_CAN_SEE;
        if (bb.targetAirborneNow) cdMask |= SecretFireBridge.BOSS_CD_FLAG_PLAYER_AIRBORNE;
        if (bb.airborneTicksRolling >= 14) cdMask |= SecretFireBridge.BOSS_CD_FLAG_HABITUAL_JUMPER;
        if (bb.targetFlankingNow) cdMask |= SecretFireBridge.BOSS_CD_FLAG_PLAYER_FLANKING;
        if (bb.lastHitOutcome == EmberKnightBlackboard.HIT_OUTCOME_BLOCKED) cdMask |= SecretFireBridge.BOSS_CD_FLAG_LAST_BLOCKED;
        if (bb.lastHitOutcome == EmberKnightBlackboard.HIT_OUTCOME_MISSED) cdMask |= SecretFireBridge.BOSS_CD_FLAG_LAST_MISSED;
        if (bb.hearthFlankedNow) cdMask |= SecretFireBridge.BOSS_CD_FLAG_HEARTH_FLANKED;
        if (isWhipSweepArcClear(level)) cdMask |= SecretFireBridge.BOSS_CD_FLAG_WHIP_SWEEP_CLEAR;
        if (isPhase2() || phaseTransitionTriggered) cdMask |= SecretFireBridge.BOSS_CD_FLAG_PHASE2_LOCKED;
        if (!phaseTransitionTriggered && getHealth() <= getMaxHealth() * 0.5f && getAnimState() != ANIM_INTRO) {
            cdMask |= SecretFireBridge.BOSS_CD_FLAG_AWAKENING_READY;
        }
        cdMask |= extraCooldownMaskFlags();

        long packed = safeEvaluateBossTactic(
                getId(),
                level.getGameTime(),
                (float) bb.dist,
                (float) bb.targetDeltaY,
                bb.strafeVel,
                bb.radialVel,
                bb.shieldUpTicks,
                bb.isUsingItem,
                bb.emberLanternActive,
                bb.emberShieldActive,
                bb.healthRatio,
                bb.posture / EmberKnightBlackboard.MAX_POSTURE,
                bb.tunnelBlocked,
                cdMask
        );

        int action = SecretFireBridge.unpackBossAction(packed);
        int anticipationPct = SecretFireBridge.unpackBossAnticipationPct(packed);
        int strafeDir = SecretFireBridge.unpackBossStrafeDir(packed);
        int subvariant = SecretFireBridge.unpackBossSubvariant(packed);
        if (SecretFireBridge.unpackBossIsPhase2(packed)) {
            bb.phase = 2;
            if (entityData.get(DATA_PHASE) < 2) {
                entityData.set(DATA_PHASE, 2);
            }
        }
        if (strafeDir != 0 && bb.strafeSwapTicks <= 0) {
            bb.strafeSign = strafeDir;
            bb.strafeSwapTicks = 40;
        }

        // Pillar / Height Protection: if target climbed > 2.5 blocks above boss, punish immediately with ground Magma/Magnetic Wave
        boolean distancePunishWave = (this instanceof FirstWatchmanEntity)
                && bb.dist > 6.0
                && bb.dist <= 20.0
                && bb.canSeeTarget
                && action != SecretFireBridge.BOSS_ACTION_CORE_NOVA
                && action != SecretFireBridge.BOSS_ACTION_FIRESTORM_VORTEX;
        if ((target.getY() - this.getY() > 2.5 || distancePunishWave)
                && bb.cleaverCooldown <= 0
                && !isExhaustedVigil()
                && action != SecretFireBridge.BOSS_ACTION_CORE_NOVA
                && action != SecretFireBridge.BOSS_ACTION_FIRESTORM_VORTEX
                && action != SecretFireBridge.BOSS_ACTION_SECRET_FIRE_AWAKENING) {
            startMagmaWaveSlam(target);
            return;
        }

        switch (action) {
            case SecretFireBridge.BOSS_ACTION_OVERHEAD_SLAM ->
                    startOverheadSlam(target, anticipationPct, false);
            case SecretFireBridge.BOSS_ACTION_WIDE_CLEAVE ->
                    startWideCleave(target, anticipationPct);
            case SecretFireBridge.BOSS_ACTION_POMMEL_SHOVE ->
                    startPommelShove(target);
            case SecretFireBridge.BOSS_ACTION_MOLTEN_SNAG ->
                    startMagmaWhip(target, subvariant == 2 ? WHIP_VARIANT_ANTI_AIR : WHIP_VARIANT_MOLTEN_SNAG);
            case SecretFireBridge.BOSS_ACTION_LOW_ARC_LASH ->
                    startMagmaWhip(target, WHIP_VARIANT_LOW_ARC_LASH);
            case SecretFireBridge.BOSS_ACTION_ANTI_PILLAR -> {
                if (subvariant == 0) {
                    startMagmaWhip(target, WHIP_VARIANT_ANTI_PILLAR);
                } else {
                    startOverheadSlam(target, 100, true);
                }
            }
            case SecretFireBridge.BOSS_ACTION_TUNNEL_RESPONSE -> {
                if (subvariant == 0) {
                    startMagmaWhip(target, WHIP_VARIANT_TUNNEL_THRUST);
                } else {
                    updatePursuit(level, target);
                }
            }
            case SecretFireBridge.BOSS_ACTION_CORE_NOVA -> startCoreNova();
            case SecretFireBridge.BOSS_ACTION_FIRESTORM_VORTEX -> startFirestormVortex(target);
            case SecretFireBridge.BOSS_ACTION_SECRET_FIRE_AWAKENING -> startPhaseTransition(level);
            case SecretFireBridge.BOSS_ACTION_SNIFF_TRACK -> startSniffTrack(level, target, subvariant);
            case SecretFireBridge.BOSS_ACTION_STRAFE_PRESSURE,
                 SecretFireBridge.BOSS_ACTION_HOLD_GUARD,
                 SecretFireBridge.BOSS_ACTION_PURSUE -> updatePursuit(level, target);
            default -> updatePursuit(level, target);
        }
    }

    /**
     * Evaluates whether the player has slipped closer to Ana Ocak than the boss or laterally outflanked
     * the defensive centerline between Ana Ocak and the arena perimeter (pure tactical geometry, no beam render).
     */
    private void updateHearthFlankTelemetry(ServerLevel level, LivingEntity target) {
        BlockPos anchor = resolveLockdownAnchorPos(level);
        if (anchor == null) {
            bb.hearthFlankedNow = false;
            return;
        }
        double ax = anchor.getX() + 0.5;
        double az = anchor.getZ() + 0.5;
        double pdx = target.getX() - ax;
        double pdz = target.getZ() - az;
        double bdx = getX() - ax;
        double bdz = getZ() - az;
        double pDist = Math.hypot(pdx, pdz);
        double bDist = Math.hypot(bdx, bdz);
        if (pDist < 1.2) {
            bb.hearthFlankedNow = bDist > 3.2;
            return;
        }
        double dirX = pdx / pDist;
        double dirZ = pdz / pDist;
        // Lateral offset from the Hearth -> Player ray
        double perpOffset = Math.abs(bdx * (-dirZ) + bdz * dirX);
        double dotAlongRay = bdx * dirX + bdz * dirZ;
        boolean playerInsideGuard = pDist + 1.1 < bDist;
        boolean bossOffCenterline = dotAlongRay < 1.0 || perpOffset > 3.6;
        bb.hearthFlankedNow = pDist <= 18.0 && (playerInsideGuard || bossOffCenterline);
    }

    /**
     * Called by EmberShieldManager when an Ak Siper barrier absorbs or parries one of the boss's attacks.
     * Triggers a 3-tick Hit-Stop, metal clash sparks, and if parried within the perfect parry window,
     * forces the boss into a 26-tick Parry Stagger with opened armor plates and backward recoil.
     */
    public void notifyAkSiperBlocked(ServerLevel level, LivingEntity blocker) {
        bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_BLOCKED;
        bb.swingHitLanded = true;
        bb.pendingWhipFollowupCleave = false;
        bb.comboChainCount = 0;
        bb.evasiveStrafeTicks = 0;
        bb.postAttackPauseTicks = 0;
        if (blocker != null) {
            setTarget(blocker);
        }
        BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
        double sx = getX() + bb.scratchBasis6[0] * 1.45;
        double sy = getY() + 1.35;
        double sz = getZ() + bb.scratchBasis6[1] * 1.45;
        triggerBossHitstop(level, 3, sx, sy, sz);
    }

    /**
     * Triggered when the player lands a timely Ak Siper parry against a heavy attack:
     * freezes for 3 ticks (Hit-Stop), vents armor plates outward, and stumbles backward off-balance.
     */
    public void onAkSiperParried(ServerLevel level, LivingEntity parrier) {
        notifyAkSiperBlocked(level, parrier);
        if (!isAlive() || isStaggered() || getAnimState() == ANIM_PHASE_SHIFT || getAnimState() == ANIM_DEATH) {
            return;
        }
        actionTimeoutTicks = 0;
        bb.actionTicks = 0;
        bb.anticipationTicks = 6;
        bb.activeEndTick = 16;
        bb.actionDuration = PARRY_STAGGER_DURATION_TICKS;
        bb.actionImpactFired = false;
        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, 0);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_RECOVERY);
        entityData.set(DATA_SHARD_SHUDDER_TICK, tickCount);
        setAnimState(ANIM_PARRY_STAGGER);

        playBossSound(SecretFireSounds.BOSS_SHIELD_BREAK, 0.82f, 0.92f);
        playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.68f, 0.88f);
    }

    private void runParryStagger(ServerLevel level) {
        bb.actionTicks++;
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_RECOVERY);
        entityData.set(DATA_CORE_CHARGE, 84);

        BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
        double fx = bb.scratchBasis6[0];
        double fz = bb.scratchBasis6[1];

        // First 10 ticks after Hit-Stop: heavy backward boot scrape & joint steam from opened armor plates
        if (bb.actionTicks <= 10) {
            double recoilSpeed = 0.085 * (1.0 - (bb.actionTicks / 11.0));
            setDeltaMovement(-fx * recoilSpeed, getDeltaMovement().y, -fz * recoilSpeed);
            this.needsSync = true;
            if ((bb.actionTicks & 1) == 0) {
                level.sendParticles(
                        ParticleTypes.ELECTRIC_SPARK,
                        getX() + fx * 0.4, getY() + 1.5, getZ() + fz * 0.4,
                        5, 0.35, 0.30, 0.35, 0.06
                );
                level.sendParticles(
                        ParticleTypes.CLOUD,
                        getX(), getY() + 1.65, getZ(),
                        2, 0.42, 0.25, 0.42, 0.02
                );
                level.sendParticles(
                        new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                        getX() - fx * 0.35, getY() + 0.08, getZ() - fz * 0.35,
                        4, 0.28, 0.05, 0.28, 0.04
                );
            }
        } else {
            BossRootMotionController.pinHorizontalMotion(this);
        }

        if (bb.actionTicks == 18) {
            // Armor plates slam back into lock position
            playBossSound(SecretFireSounds.HATCH_SEAL, 0.70f, 0.86f);
        }

        if (bb.actionTicks >= bb.actionDuration) {
            bb.cleaverCooldown = Math.max(bb.cleaverCooldown, 16);
            bb.whipCooldown = Math.max(bb.whipCooldown, 14);
            bb.postAttackPauseTicks = 8;
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_NONE);
            setAnimState(ANIM_IDLE);
            getNavigation().recomputePath();
        }
    }

    /**
     * Never retreats or steps backward; closes distance steadily toward target and holds ground in melee range.
     */
    private void updateTacticalSpacing(ServerLevel level, LivingEntity target, boolean strafe) {
        faceTargetClamped(target.getX(), target.getZ(), MAX_BODY_TURN_DEG_PER_TICK, 13.0f);
        entityData.set(DATA_CORE_CHARGE, bb.phase >= 2 ? 62 : 42);
        bb.stuckSampleTicks = 0;
        bb.stuckEscalationLevel = 0;
        bb.spacingModeActive = false;
        bb.pursuitRunActive = false;
        bb.evasiveStrafeTicks = 0;

        double horiz = Math.hypot(getX() - target.getX(), getZ() - target.getZ());
        if (horiz > 2.6 && !isAtAnchorEdge()) {
            updatePursuit(level, target);
            return;
        }

        getNavigation().stop();
        float yawErrorToTarget = computeDesiredYawDelta(target.getX(), target.getZ());
        BossRootMotionController.applyLocomotionGait(
                this, level, rootMotionState, 0.0, 0.0, false, false, false, 0.0
        );
        setStrafeGuarding(false);
        applyStationaryTurnOrIdle(level, yawErrorToTarget);
    }

    private void updatePursuit(ServerLevel level, LivingEntity target) {
        if (isAtAnchorEdge()) {
            bb.navStallTicks = 0;
            updateTacticalSpacing(level, target, false);
            return;
        }
        if (bb.dist <= 2.35 && bb.canSeeTarget && Math.abs(bb.targetDeltaY) < 2.2) {
            bb.navStallTicks = 0;
            updateTacticalSpacing(level, target, false);
            return;
        }
        bb.spacingModeActive = false;
        bb.pursuitRunActive = false;
        entityData.set(DATA_CORE_CHARGE, bb.phase >= 2 ? 64 : 42);

        double goalX;
        double goalY;
        double goalZ;
        if (bb.canSeeTarget) {
            goalX = target.getX();
            goalY = target.getY();
            goalZ = target.getZ();
        } else {
            Vec3 lastKnown = bb.lastKnownPos != null ? bb.lastKnownPos : position();
            goalX = lastKnown.x;
            goalY = lastKnown.y;
            goalZ = lastKnown.z;
        }

        faceTargetClamped(goalX, goalZ, MAX_BODY_TURN_DEG_PER_TICK, 13.5f);

        double rageSpeed = computePursuitSpeedScale();
        driveGroundedPursuitStep(level, goalX, goalY, goalZ, rageSpeed);
        if (isAnchorLeashed()) {
            clampToAnchorStep(level);
        }
        handleStuckRecovery(level, goalX, goalY, goalZ);
    }

    /**
     * Unified pathing + direct obstacle-slide steering helper for combat pursuit and hearth return.
     * Avoids repath thrashing every few ticks and prevents the boss from playing walk animations
     * in place when GroundPathNavigation stalls against pedestals, stairs, or pillars.
     */
    protected boolean driveGroundedPursuitStep(
            ServerLevel level,
            double goalX,
            double goalY,
            double goalZ,
            double speedScale
    ) {
        double goalDx = goalX - getX();
        double goalDz = goalZ - getZ();
        double goalHoriz = Math.hypot(goalDx, goalDz);
        if (goalHoriz < 0.55) {
            bb.navStallTicks = 0;
            BossRootMotionController.applyLocomotionGait(
                    this, level, rootMotionState, 0.0, 0.0, false, false, false, 0.0
            );
            return false;
        }

        double targetDriftSq = bb.lastNavGoal != null
                ? ((goalX - bb.lastNavGoal.x) * (goalX - bb.lastNavGoal.x)
                   + (goalZ - bb.lastNavGoal.z) * (goalZ - bb.lastNavGoal.z))
                : 999.0;
        if (getNavigation().isDone() || getNavigation().getPath() == null
                || (bb.repathCooldown <= 0 && targetDriftSq > 1.96)) {
            getNavigation().moveTo(goalX, goalY, goalZ, speedScale);
            bb.lastNavGoal = new Vec3(goalX, goalY, goalZ);
            bb.repathCooldown = 14;
        }

        double lastStep = Double.isNaN(rootMotionState.prevX)
                ? 0.05
                : Math.hypot(getX() - rootMotionState.prevX, getZ() - rootMotionState.prevZ);
        boolean navIdle = getNavigation().isDone() || getNavigation().getPath() == null;
        if (navIdle || this.horizontalCollision || lastStep < 0.016) {
            bb.navStallTicks++;
            if (bb.navStallTicks % 18 == 0 && this.horizontalCollision) {
                bb.wallSlideSign = -bb.wallSlideSign;
            }
        } else {
            bb.navStallTicks = Math.max(0, bb.navStallTicks - 2);
        }

        if (bb.navStallTicks >= 3 && Math.abs(goalY - getY()) <= 3.0) {
            if (bb.navStallTicks >= 28 && lastStep < 0.010) {
                updateServerLocomotionState(LOCO_IDLE, true);
                if (getAnimState() != ANIM_IDLE) {
                    setAnimState(ANIM_IDLE);
                }
                BossRootMotionController.applyLocomotionGait(
                        this, level, rootMotionState, 0.0, 0.0, false, false, false, 0.0
                );
                getNavigation().recomputePath();
                return false;
            }
            double nx = goalDx / goalHoriz;
            double nz = goalDz / goalHoriz;
            if (this.horizontalCollision) {
                double cos = 0.615;
                double sin = 0.788 * bb.wallSlideSign;
                double sx = nx * cos - nz * sin;
                double sz = nx * sin + nz * cos;
                nx = sx;
                nz = sz;
            }
            double steerSpeed = 0.112 * Math.max(0.75, speedScale);
            if (getAnimState() != ANIM_WALK) {
                setAnimState(ANIM_WALK);
            }
            updateServerLocomotionState(isCrouchingStance() ? LOCO_CROUCH_WALK : LOCO_WALK_FORWARD, false);
            BossRootMotionController.applyLocomotionGait(
                    this, level, rootMotionState, nx * steerSpeed, nz * steerSpeed,
                    true, false, false, speedScale
            );
            return true;
        }

        if (getAnimState() != ANIM_WALK) {
            setAnimState(ANIM_WALK);
        }
        updateServerLocomotionState(isCrouchingStance() ? LOCO_CROUCH_WALK : LOCO_WALK_FORWARD, false);
        BossRootMotionController.applyLocomotionGait(
                this, level, rootMotionState, 0.0, 0.0, true, false, true, speedScale
        );
        return true;
    }

    // Dual-weapon kinematics and swept OBB / capsule attacks

    /**
     * Aborts an in-progress Cleaver/Slam preparation if the player keeps a shield raised or Ak Siper active,
     * chaining directly into a Whip punish (`low_whip_sweep` or `whip_snag_pull`).
     */
    private boolean tryMidPreparationFeint(ServerLevel level, LivingEntity target) {
        if (bb.feintUsedThisSwing || bb.feintCooldownTicks > 0 || bb.whipCooldown > 0) {
            return false;
        }
        if (bb.actionTicks < 5 || bb.actionTicks > bb.anticipationTicks - 3) {
            return false;
        }
        if (target == null || !target.isAlive() || !bb.canSeeTarget || bb.dist < 3.0 || bb.dist > 11.0) {
            return false;
        }
        boolean guardHeld = bb.shieldUpTicks >= 8
                || bb.emberShieldActive
                || (target instanceof Player p && p.isBlocking());
        if (!guardHeld) {
            return false;
        }
        boolean canLowSweep = bb.dist >= 3.0 && bb.dist <= 6.5 && isWhipSweepArcClear(level);
        boolean canSnagPull = bb.dist >= 4.5 && bb.dist <= 11.0
                && (bb.radialVel > 0.04f || bb.isUsingItem || bb.targetAirborneNow);
        if (!canLowSweep && !canSnagPull) {
            return false;
        }
        int whipVariant = canLowSweep ? WHIP_VARIANT_LOW_ARC_LASH : WHIP_VARIANT_MOLTEN_SNAG;
        bb.feintUsedThisSwing = true;
        bb.feintCooldownTicks = 75;
        playBossSound(SecretFireSounds.BOSS_WHIP, 0.90f, 1.22f);
        level.sendParticles(
                ParticleTypes.ASH,
                getX(), getY() + 1.8, getZ(), 6, 0.25, 0.20, 0.25, 0.04
        );
        startMagmaWhip(target, whipVariant);
        return true;
    }

    /**
     * Checks left/center/right horizontal arc raycasts at waist height (y + 0.95) so low_whip_sweep
     * only triggers when no solid wall blocks the wide ground-level whip swing.
     */
    private boolean isWhipSweepArcClear(ServerLevel level) {
        Vec3 start = new Vec3(getX(), getY() + 0.95, getZ());
        float baseYaw = getYRot();
        double reach = Math.min(4.2, Math.max(2.6, bb.dist * 0.85));
        for (float angleOffset : new float[]{-36.0f, 0.0f, 36.0f}) {
            double rad = Math.toRadians(baseYaw + angleOffset);
            Vec3 end = start.add(-Math.sin(rad) * reach, 0.0, Math.cos(rad) * reach);
            BlockHitResult hit = level.clip(new ClipContext(
                    start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this
            ));
            if (hit.getType() == HitResult.Type.BLOCK) {
                return false;
            }
        }
        return true;
    }

    private void recordVictimHitOutcome(LivingEntity victim, boolean hurt) {
        if (hurt) {
            if (bb.lastHitOutcome != EmberKnightBlackboard.HIT_OUTCOME_BLOCKED) {
                bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_LANDED;
            }
        } else if (victim instanceof Player p && p.isBlocking()) {
            bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_BLOCKED;
            bb.pendingWhipFollowupCleave = false;
            bb.comboChainCount = 0;
            bb.evasiveStrafeTicks = 0;
        }
    }

    private void finalizeAttackOutcome(ServerLevel level, LivingEntity target, int defaultPauseTicks) {
        bb.evasiveStrafeTicks = 0;
        bb.comboChainCount = 0;
        activeExtraRecoveryTicks = 0;
        setWeaponStuckRecovery(false);
        if (bb.lastHitOutcome == EmberKnightBlackboard.HIT_OUTCOME_NONE) {
            bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_MISSED;
            bb.postAttackPauseTicks = 0;
        } else if (bb.lastHitOutcome == EmberKnightBlackboard.HIT_OUTCOME_BLOCKED) {
            bb.postAttackPauseTicks = 0;
        } else {
            bb.postAttackPauseTicks = defaultPauseTicks;
        }
        setActiveAttackId("");
        setStateTick(0);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_NONE);
        entityData.set(DATA_ACTION_TICKS, 0);
        setAnimState(ANIM_IDLE);
        getNavigation().recomputePath();
    }

    private boolean isShieldFacingBoss(Player player) {
        Vec3 look = player.getLookAngle();
        double lx = look.x;
        double lz = look.z;
        double len = Math.hypot(lx, lz);
        if (len < 1.0e-4) {
            return true;
        }
        double toBossX = getX() - player.getX();
        double toBossZ = getZ() - player.getZ();
        double bLen = Math.hypot(toBossX, toBossZ);
        if (bLen < 1.0e-4) {
            return true;
        }
        return ((lx / len) * (toBossX / bLen) + (lz / len) * (toBossZ / bLen)) > 0.15;
    }

    /**
     * Checks if the struck victim landed a timed shield block/parry within the first 4 ticks of
     * {@code strike_start}. Emits metallic clash sparks & sounds, preserves shield integrity,
     * applies 3-tick Hit-Stop, and spikes Thermal Instability (+46.0).
     */
    protected boolean tryTimedShieldParryClash(
            ServerLevel level,
            LivingEntity victim,
            double contactX,
            double contactY,
            double contactZ
    ) {
        if (!(victim instanceof Player p) || !p.isBlocking() || !isShieldFacingBoss(p) || !isWithinStrikeStartParryWindow()) {
            return false;
        }
        bb.swingHitLanded = true;
        bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_BLOCKED;
        bb.pendingWhipFollowupCleave = false;
        bb.comboChainCount = 0;
        bb.evasiveStrafeTicks = 0;
        bb.postAttackPauseTicks = 0;

        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, contactX, contactY, contactZ, 18, 0.28, 0.26, 0.28, 0.16);
        level.sendParticles(ParticleTypes.CRIT, contactX, contactY, contactZ, 10, 0.22, 0.20, 0.22, 0.12);
        level.playSound(null, contactX, contactY, contactZ, SoundEvents.ANVIL_PLACE, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.64f), SecretFireSounds.varyPitch(random, 1.46f));
        level.playSound(null, contactX, contactY, contactZ, SoundEvents.SHIELD_BLOCK.value(), SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.78f), SecretFireSounds.varyPitch(random, 1.18f));
        playBossSound(SecretFireSounds.BOSS_SHIELD_BREAK, 0.74f, 1.32f);

        triggerBossHitstop(level, 3, contactX, contactY, contactZ);
        double dx = p.getX() - getX();
        double dz = p.getZ() - getZ();
        double h = Math.max(0.05, Math.hypot(dx, dz));
        p.push((dx / h) * 0.42, 0.14, (dz / h) * 0.42);
        p.needsSync = true;

        addThermalInstability(level, 46.0f, p);
        return true;
    }

    protected void applyAttackNodeFromGraph(
            String attackId,
            int extraRecovery,
            int fallbackAnt,
            int fallbackActiveSpan,
            int fallbackDur
    ) {
        BossCombatGraphRegistry.AttackNode node = getBossDefinition().getAttack(attackId);
        this.activeExtraRecoveryTicks = Math.max(0, extraRecovery);
        setWeaponStuckRecovery(false);
        setActiveAttackId(attackId);
        setStateTick(0);
        if (node != null) {
            bb.anticipationTicks = Math.max(4, node.windupEnd());
            bb.activeEndTick = Math.max(bb.anticipationTicks + 1, node.strikeEnd());
            bb.actionDuration = Math.max(bb.activeEndTick + 4, node.durationTicks() + this.activeExtraRecoveryTicks);
        } else {
            bb.anticipationTicks = fallbackAnt;
            bb.activeEndTick = bb.anticipationTicks + Math.max(1, fallbackActiveSpan);
            bb.actionDuration = Math.max(bb.activeEndTick + 4, fallbackDur + this.activeExtraRecoveryTicks);
        }
    }

    private void applyMissRecoveryExtensionIfMissed() {
        if (bb.swingHitLanded) {
            return;
        }
        BossCombatGraphRegistry.AttackNode node = getActiveAttackNode();
        if (node != null && node.onMissRecoveryTicks() > 0) {
            int desiredDur = bb.activeEndTick + Math.max(4, node.onMissRecoveryTicks() + activeExtraRecoveryTicks);
            if (desiredDur != bb.actionDuration) {
                bb.actionDuration = desiredDur;
                entityData.set(DATA_ACTION_DURATION, desiredDur);
            }
        }
    }

    protected String getDefaultSweepAttackId(boolean delayed) {
        return delayed ? "delayed_cleave" : "cleave_1";
    }

    protected String getDefaultHeavySlamAttackId() {
        return "heavy_slam";
    }

    protected String getDefaultWaveAttackId() {
        return "magma_wave";
    }

    private boolean dispatchAttackById(String attackId, LivingEntity target) {
        if (attackId == null || attackId.isEmpty() || target == null) {
            return false;
        }
        return switch (attackId) {
            case "cleave_1", "wide_cleave", "sentinel_sweep" -> { startWideCleave(target, 100); yield true; }
            case "delayed_cleave" -> { startWideCleave(target, 118); yield true; }
            case "cleave_2", "backhand_cleave" -> { startStage2BackhandCleave(target); yield true; }
            case "heavy_slam", "stage3_lunge_slam", "gravity_slam" -> { startStage3LungeSlam(target); yield true; }
            case "spin_slash_360" -> { startSpinSlash360(target); yield true; }
            case "overhead_slam" -> { startOverheadSlam(target, 100, false); yield true; }
            case "feint_overhead_slam" -> { startOverheadSlam(target, 118, false); yield true; }
            case "magma_wave", "magnetic_pulse" -> { startMagmaWaveSlam(target); yield true; }
            case "pommel_shove" -> { startPommelShove(target); yield true; }
            default -> false;
        };
    }

    /**
     * Evaluates live target distance, relative angle, and the JSON {@code on_hit_next} edge at the end
     * of a melee swing to seamlessly chain combos without resetting to Idle.
     */
    private boolean tryChainComboOrFinish(
            ServerLevel level,
            LivingEntity target,
            int finishedState,
            int finishedVariant,
            int defaultPauseTicks
    ) {
        if (!isExhaustedVigil()
                && bb.comboChainCount < 3
                && bb.lastHitOutcome != EmberKnightBlackboard.HIT_OUTCOME_BLOCKED
                && target != null
                && target.isAlive()
                && canAttack(target)) {
            double dx = target.getX() - getX();
            double dz = target.getZ() - getZ();
            double liveDist = Math.hypot(dx, dz);
            float targetYawDeg = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
            float relAngleDeg = Math.abs(Mth.wrapDegrees(targetYawDeg - getYRot()));

            if (liveDist > 7.0 && liveDist <= 22.0 && finishedVariant != SLAM_VARIANT_MAGMA_WAVE) {
                bb.comboChainCount++;
                startMagmaWaveSlam(target);
                return true;
            }
            if (relAngleDeg > 55.0f && liveDist <= 5.8 && !(finishedState == ANIM_SWORD_CLEAVE && finishedVariant == CLEAVE_VARIANT_SPIN_360)) {
                bb.comboChainCount++;
                startSpinSlash360(target);
                return true;
            }
            if (relAngleDeg <= 55.0f && liveDist <= 7.2) {
                BossCombatGraphRegistry.AttackNode activeNode = getActiveAttackNode();
                if ((bb.swingHitLanded || liveDist <= 4.4)
                        && activeNode != null
                        && !activeNode.onHitNext().isEmpty()
                        && dispatchAttackById(activeNode.onHitNext(), target)) {
                    bb.comboChainCount++;
                    return true;
                }
                if (liveDist <= 6.2) {
                    if (finishedState == ANIM_SWORD_CLEAVE && finishedVariant == CLEAVE_VARIANT_STAGE2_BACKHAND) {
                        bb.comboChainCount++;
                        startStage3LungeSlam(target);
                        return true;
                    }
                    if (finishedState == ANIM_SWORD_CLEAVE && finishedVariant != CLEAVE_VARIANT_STAGE2_BACKHAND) {
                        bb.comboChainCount++;
                        startStage2BackhandCleave(target);
                        return true;
                    }
                    if (bb.comboChainCount < 2) {
                        bb.comboChainCount++;
                        startStage2BackhandCleave(target);
                        return true;
                    }
                }
            }
        }
        finalizeAttackOutcome(level, target, defaultPauseTicks);
        return false;
    }

    private void startOverheadSlam(LivingEntity target, int anticipationScalePct, boolean pillarTremor) {
        getNavigation().stop();
        actionTimeoutTicks = 0;
        bb.actionTicks = 0;
        bb.actionImpactFired = false;
        bb.swingHitLanded = false;
        bb.swingOutcomeRecorded = false;
        bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_NONE;
        bb.feintUsedThisSwing = false;
        bb.pendingWhipFollowupCleave = false;
        bb.playerStartedInThreatRange = bb.dist <= 5.5;

        int variant = pillarTremor
                ? SLAM_VARIANT_PILLAR_TREMOR
                : (anticipationScalePct > 105 ? SLAM_VARIANT_FEINT_OVERHEAD : SLAM_VARIANT_OVERHEAD);
        String attackId = variant == SLAM_VARIANT_FEINT_OVERHEAD ? "feint_overhead_slam" : "overhead_slam";
        int extraRec = extraCleaverRecoveryTicks(true);
        applyAttackNodeFromGraph(attackId, extraRec, 16, 4, 32);
        if (!pillarTremor && variant == SLAM_VARIANT_OVERHEAD && anticipationScalePct != 100) {
            bb.anticipationTicks = Math.max(12, Math.round(bb.anticipationTicks * (anticipationScalePct / 100.0f)));
            bb.activeEndTick = bb.anticipationTicks + 4;
            bb.actionDuration = bb.activeEndTick + 12 + extraRec;
        }

        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, variant);
        entityData.set(DATA_ACTION_TICKS, 0);
        setAnimState(ANIM_OBSIDIAN_SLAM);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);

        // Smooth anticipation tell — never snap rotation instantly
        if (target != null) {
            faceTargetClamped(target.getX(), target.getZ(), MAX_BODY_TURN_DEG_PER_TICK, 14.0f);
        }
        bb.lockedAttackYaw = getYRot();
        playBossSound(SecretFireSounds.CRUSTACEAN_CREAK, 0.78f, anticipationScalePct > 105 ? 0.76f : 0.84f);
    }

    /**
     * Stage 3 of Eldur's 3-Stage Heavy Combo: Forward-Lunge Heavy Ground Slam + Shockwave.
     */
    private void startStage3LungeSlam(LivingEntity target) {
        getNavigation().stop();
        actionTimeoutTicks = 0;
        bb.actionTicks = 0;
        bb.actionImpactFired = false;
        bb.swingHitLanded = false;
        bb.swingOutcomeRecorded = false;
        bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_NONE;
        bb.feintUsedThisSwing = false;
        bb.pendingWhipFollowupCleave = false;
        bb.playerStartedInThreatRange = bb.dist <= 6.8;

        applyAttackNodeFromGraph(getDefaultHeavySlamAttackId(), 0, 16, 4, 32);

        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, SLAM_VARIANT_STAGE3_LUNGE_SLAM);
        entityData.set(DATA_ACTION_TICKS, 0);
        setAnimState(ANIM_OBSIDIAN_SLAM);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);

        if (target != null) {
            faceTargetClamped(target.getX(), target.getZ(), MAX_BODY_TURN_DEG_PER_TICK * 1.35f, 16.0f);
        }
        bb.lockedAttackYaw = getYRot();
        playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.74f, 0.86f);
    }

    /**
     * Long-range distance punish: plunges cleaver into the ground and sends a traveling magma shockwave
     * toward the fleeing player (> 7 blocks).
     */
    private void startMagmaWaveSlam(LivingEntity target) {
        getNavigation().stop();
        actionTimeoutTicks = 0;
        bb.actionTicks = 0;
        bb.actionImpactFired = false;
        bb.swingHitLanded = false;
        bb.swingOutcomeRecorded = false;
        bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_NONE;
        bb.feintUsedThisSwing = false;
        bb.pendingWhipFollowupCleave = false;
        bb.playerStartedInThreatRange = bb.dist <= 16.0;

        applyAttackNodeFromGraph(getDefaultWaveAttackId(), 0, 14, 4, 30);

        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, SLAM_VARIANT_MAGMA_WAVE);
        entityData.set(DATA_ACTION_TICKS, 0);
        setAnimState(ANIM_OBSIDIAN_SLAM);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);

        if (target != null) {
            faceTargetClamped(target.getX(), target.getZ(), MAX_BODY_TURN_DEG_PER_TICK * 1.6f, 18.0f);
        }
        bb.lockedAttackYaw = getYRot();
        playBossSound(SecretFireSounds.CRUSTACEAN_CREAK, 0.78f, 0.74f);
        playBossSound(SecretFireSounds.INDUCTION_HUM, 0.65f, 0.82f);
    }

    /**
     * Reactive flank/back punish: 360-degree full-circle cleaver spin slash chained without resetting to Idle.
     */
    private void startSpinSlash360(LivingEntity target) {
        getNavigation().stop();
        actionTimeoutTicks = 0;
        bb.actionTicks = 0;
        bb.actionImpactFired = false;
        bb.swingHitLanded = false;
        bb.swingOutcomeRecorded = false;
        bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_NONE;
        bb.feintUsedThisSwing = false;
        bb.pendingWhipFollowupCleave = false;
        bb.playerStartedInThreatRange = bb.dist <= 5.8;

        applyAttackNodeFromGraph("spin_slash_360", 0, 10, 10, 32);

        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, CLEAVE_VARIANT_SPIN_360);
        entityData.set(DATA_ACTION_TICKS, 0);
        setAnimState(ANIM_SWORD_CLEAVE);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);

        if (target != null) {
            faceTargetClamped(target.getX(), target.getZ(), MAX_BODY_TURN_DEG_PER_TICK * 1.35f, 15.0f);
        }
        bb.lockedAttackYaw = getYRot();
        playBossSound(SecretFireSounds.CRUSTACEAN_CREAK, 0.74f, 0.90f);
    }

    private void runOverheadSlam(ServerLevel level) {
        bb.actionTicks++;
        LivingEntity target = getTarget();
        int variant = getTacticVariant();

        if (bb.actionTicks <= bb.anticipationTicks) {
            // Phase 1 (Telegraph): heavy windup + weapon glow charging, zero horizontal root motion
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
            int charge = 64 + (bb.actionTicks * 36) / Math.max(1, bb.anticipationTicks);
            entityData.set(DATA_CORE_CHARGE, Mth.clamp(charge, 64, 100));
            int holdStart = Math.max(6, bb.anticipationTicks - 6);
            if (target != null) {
                float trackMult = bb.actionTicks >= holdStart ? 0.55f : 1.0f;
                bb.computeLeadPoint(getX(), getZ(), 7.0, 2.2, 24.0);
                faceTargetClamped(
                        bb.scratchLeadPoint3[0], bb.scratchLeadPoint3[2],
                        MAX_BODY_TURN_DEG_PER_TICK * trackMult, 13.0f * trackMult
                );
            }
            bb.lockedAttackYaw = getYRot();

            if (variant != SLAM_VARIANT_PILLAR_TREMOR
                    && variant != SLAM_VARIANT_STAGE3_LUNGE_SLAM
                    && variant != SLAM_VARIANT_MAGMA_WAVE
                    && tryMidPreparationFeint(level, target)) {
                return;
            }

            if (bb.actionTicks == 1) {
                com.secretfire.sound.CombatFoleyDispatcher.playWindup(level, this, getActiveAttackNode(), 0.72f);
            }
            if (bb.actionTicks == holdStart) {
                playBossSound(SecretFireSounds.HATCH_SEAL, 0.66f, 0.78f);
            }
            if ((bb.actionTicks & 1) == 0) {
                BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
                float liftFrac = Mth.clamp(bb.actionTicks / (float) Math.max(1, bb.anticipationTicks), 0.0f, 1.0f);
                double gx = BossHitboxGeometry.snapVoxel16(getX() - bb.scratchBasis6[0] * (0.18 + liftFrac * 0.14) + bb.scratchBasis6[4] * 0.55);
                double gy = getY() + 1.85 + liftFrac * 1.15;
                double gz = BossHitboxGeometry.snapVoxel16(getZ() - bb.scratchBasis6[1] * (0.18 + liftFrac * 0.14) + bb.scratchBasis6[5] * 0.55);
                level.sendParticles(
                        ParticleTypes.ELECTRIC_SPARK,
                        gx, gy, gz, 2 + (bb.actionTicks >= holdStart ? 2 : 0), 0.14, 0.16, 0.14, 0.04
                );
                if (!(this instanceof FirstWatchmanEntity)) {
                    level.sendParticles(
                            ParticleTypes.FLAME,
                            gx, gy, gz, 2, 0.12, 0.12, 0.12, 0.015
                    );
                }
            }
            if (bb.actionTicks == bb.anticipationTicks) {
                playBossSound(SecretFireSounds.BOSS_CLEAVE, 0.80f, 0.82f);
            }
            BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);
            return;
        }

        if (bb.actionTicks <= bb.activeEndTick) {
            // Phase 2 (Strike): accelerating slam + bone-bound weapon_tip hitbox + 2-tick hitstop + basalt debris
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ACTIVE);
            entityData.set(DATA_CORE_CHARGE, 100);
            if (target != null) {
                faceTargetClamped(
                        target.getX(), target.getZ(),
                        MAX_BODY_TURN_DEG_PER_TICK * ACTIVE_STRIKE_TURN_MULTIPLIER,
                        5.0f
                );
            }
            bb.lockedAttackYaw = getYRot();
            BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);

            if (bb.actionTicks == bb.anticipationTicks + 1
                    && variant != SLAM_VARIANT_PILLAR_TREMOR
                    && variant != SLAM_VARIANT_MAGMA_WAVE) {
                BossHitboxGeometry.computeHorizontalBasis(bb.lockedAttackYaw, bb.scratchBasis6);
                double shockX = getX() + bb.scratchBasis6[0] * 2.25;
                double shockZ = getZ() + bb.scratchBasis6[1] * 2.25;
                BossCombatGraphRegistry.AttackNode node = getActiveAttackNode();
                float shockR = (node != null && node.shockwaveRadius() > 0.0f)
                        ? node.shockwaveRadius()
                        : getBossStats().shockwaveRadius();
                broadcastGroundShockwave(level, shockX, getY(), shockZ, 2.0f, shockR, variant == SLAM_VARIANT_STAGE3_LUNGE_SLAM ? 1.15f : 1.0f);
            }

            if (!bb.actionImpactFired && bb.actionTicks >= bb.anticipationTicks + 2) {
                bb.actionImpactFired = true;
                BossCombatGraphRegistry.AttackNode activeNode = getActiveAttackNode();
                com.secretfire.sound.CombatFoleyDispatcher.playStrike(level, this, activeNode, 0.86f);
                playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.42f, 0.84f);
                emitConicalVoxelFissure(level, bb.lockedAttackYaw, variant == SLAM_VARIANT_STAGE3_LUNGE_SLAM ? 5.0 : 4.2);
                broadcastShockwave(level, variant == SLAM_VARIANT_STAGE3_LUNGE_SLAM ? 0.94f : 0.84f, BossShockwavePayload.KIND_SLAM);

                BossHitboxGeometry.computeHorizontalBasis(bb.lockedAttackYaw, bb.scratchBasis6);
                double impactX = getX() + bb.scratchBasis6[0] * 2.25;
                double impactZ = getZ() + bb.scratchBasis6[1] * 2.25;
                BlockPos impactPos = BlockPos.containing(impactX, getY() - 0.5, impactZ);
                BlockState ground = level.getBlockState(impactPos);
                if (ground.isAir()) {
                    ground = level.getBlockState(blockPosition().below());
                }
                if (ground.isAir()) {
                    ground = Blocks.BASALT.defaultBlockState();
                }
                emitSlamShockwaveParticles(level, impactX, getY() + 0.18, impactZ, ground);
                float shake = (activeNode != null && activeNode.cameraShake() > 0.0f)
                        ? activeNode.cameraShake()
                        : (variant == SLAM_VARIANT_STAGE3_LUNGE_SLAM ? 0.82f : 0.70f);
                broadcastCombatFx(
                        level, impactX, getY(), impactZ,
                        BossCombatFxPayload.EVENT_OVERHEAD_SLAM,
                        shake,
                        Block.getId(ground)
                );
                // 2-tick Hit-Stop + radial bouncing basalt debris rings
                triggerBossHitstop(level, 2, impactX, getY() + 0.22, impactZ);
                if (variant == SLAM_VARIANT_OVERHEAD
                        || variant == SLAM_VARIANT_FEINT_OVERHEAD
                        || variant == SLAM_VARIANT_STAGE3_LUNGE_SLAM
                        || variant == SLAM_VARIANT_MAGMA_WAVE) {
                    spawnShockwaveFallingBlocks(level, impactX, getY(), impactZ, variant == SLAM_VARIANT_STAGE3_LUNGE_SLAM ? 14 : 12);
                }
                if (variant == SLAM_VARIANT_MAGMA_WAVE) {
                    launchMagmaWave(level, target, impactX, impactZ);
                }
            }

            if (variant == SLAM_VARIANT_PILLAR_TREMOR) {
                evaluatePillarTremorColumn(level);
            } else {
                evaluateOverheadSlamSweptObb(level);
            }
            return;
        }

        // Phase 3 (Recovery): pulling embedded weapon free, exposing back thermal core for weakpoint hits
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_RECOVERY);
        entityData.set(DATA_CORE_CHARGE, 48);
        if (bb.actionTicks == bb.activeEndTick + 1) {
            applyMissRecoveryExtensionIfMissed();
            if (!bb.swingHitLanded && variant != SLAM_VARIANT_PILLAR_TREMOR && variant != SLAM_VARIANT_MAGMA_WAVE) {
                setWeaponStuckRecovery(true);
                playBossSound(SecretFireSounds.CRUSTACEAN_CREAK, 0.80f, 0.72f);
                playBossSound(SecretFireSounds.HATCH_SEAL, 0.70f, 0.78f);
            }
        }
        BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);
        int recoveryElapsed = bb.actionTicks - bb.activeEndTick;
        int totalRecovery = Math.max(12, bb.actionDuration - bb.activeEndTick);
        onAttackRecoveryTick(level, ANIM_OBSIDIAN_SLAM, recoveryElapsed);

        BossHitboxGeometry.computeHorizontalBasis(bb.lockedAttackYaw, bb.scratchBasis6);
        double embedX = getX() + bb.scratchBasis6[0] * 2.15;
        double embedZ = getZ() + bb.scratchBasis6[1] * 2.15;
        if (isWeaponStuckRecovery() && (recoveryElapsed % 2 == 0)) {
            double coreBackX = getX() - bb.scratchBasis6[0] * 0.55;
            double coreBackZ = getZ() - bb.scratchBasis6[1] * 0.55;
            level.sendParticles(ParticleTypes.FLAME, coreBackX, getY() + 1.55, coreBackZ, 3, 0.16, 0.18, 0.16, 0.02);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, coreBackX, getY() + 1.55, coreBackZ, 2, 0.18, 0.16, 0.18, 0.03);
        }
        if (recoveryElapsed <= (totalRecovery * 3) / 4 && (recoveryElapsed % 2 == 0)) {
            level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    embedX, getY() + 0.20, embedZ,
                    4, 0.18, 0.12, 0.18, 0.05
            );
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                    embedX, getY() + 0.14, embedZ,
                    3, 0.22, 0.08, 0.22, 0.04
            );
        }
        if (recoveryElapsed == (totalRecovery * 2) / 3) {
            playBossSound(SecretFireSounds.CRUSTACEAN_CREAK, 0.72f, 0.76f);
            level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    embedX, getY() + 0.35, embedZ,
                    10, 0.25, 0.20, 0.25, 0.08
            );
        }

        if (!bb.swingOutcomeRecorded) {
            bb.swingOutcomeRecorded = true;
            boolean dodged = !bb.swingHitLanded && bb.playerStartedInThreatRange;
            safeRecordSwingOutcome(getId(), level.getGameTime(), bb.swingHitLanded, dodged);
        }

        if (bb.actionTicks >= bb.actionDuration) {
            setWeaponStuckRecovery(false);
            bb.cleaverCooldown = bb.phase >= 2 ? 20 : 28;
            tryChainComboOrFinish(level, target, ANIM_OBSIDIAN_SLAM, variant, bb.rageTier >= 3 ? 6 : 12);
        }
    }

    private void evaluateOverheadSlamSweptObb(ServerLevel level) {
        if (bb.swingHitLanded) {
            return;
        }
        BossCombatGraphRegistry.AttackNode node = getActiveAttackNode();
        float dmgMult = (node != null && node.damageMultiplier() > 0.0f) ? (node.damageMultiplier() / 1.25f) : 1.0f;
        double tipRadius = (node != null && node.hitboxRadius() > 0.1) ? node.hitboxRadius() : 1.25;

        AABB broad = getBoundingBox().inflate(5.4, 2.8, 5.4);
        float damage = (bb.phase >= 2 ? 16.0f : 13.0f) * (1.0f + bb.rageRatio * 0.15f) * dmgMult;
        BossHitboxGeometry.computeHorizontalBasis(bb.lockedAttackYaw, bb.scratchBasis6);
        double fx = bb.scratchBasis6[0];
        double fz = bb.scratchBasis6[1];

        float strikeSpan = Math.max(1.0f, bb.activeEndTick - bb.anticipationTicks);
        int step = Math.max(1, bb.actionTicks - bb.anticipationTicks);
        float u0 = Mth.clamp((step - 1) / strikeSpan, 0.0f, 1.0f);
        float u1 = Mth.clamp(step / strikeSpan, 0.0f, 1.0f);

        for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, broad)) {
            if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                continue;
            }
            AABB vb = victim.getBoundingBox();
            boolean hitTip = BossHitboxGeometry.testWeaponTipSweptObb(
                    getX(), getY(), getZ(), bb.lockedAttackYaw,
                    ANIM_OBSIDIAN_SLAM, getTacticVariant(),
                    u0, u1, 4, tipRadius * 0.52, tipRadius * 0.44, tipRadius,
                    vb.minX, vb.minY, vb.minZ, vb.maxX, vb.maxY, vb.maxZ
            );
            boolean hitFissure = bb.actionImpactFired && BossHitboxGeometry.testOverheadTectonicSlamObb(
                    getX(), getY(), getZ(), bb.lockedAttackYaw,
                    vb.minX, vb.minY, vb.minZ, vb.maxX, vb.maxY, vb.maxZ
            );
            if (!hitTip && !hitFissure) {
                continue;
            }

            if (tryTimedShieldParryClash(level, victim, victim.getX(), victim.getY() + 1.1, victim.getZ())) {
                return;
            }

            bb.swingHitLanded = true;
            if (victim instanceof Player p) {
                if (p.isBlocking()) {
                    addThermalInstability(level, 14.0f, p);
                }
                disablePlayerShield(p, 100);
                playBossSound(SecretFireSounds.BOSS_SHIELD_BREAK, 1.25f, 0.80f);
            }
            boolean hurt = victim.hurtServer(level, level.damageSources().mobAttack(this), damage);
            recordVictimHitOutcome(victim, hurt);
            if (hurt) {
                victim.push(fx * 0.85, 0.36, fz * 0.85);
                victim.needsSync = true;
            }
        }
    }

    private void evaluatePillarTremorColumn(ServerLevel level) {
        if (bb.swingHitLanded) {
            return;
        }
        AABB column = new AABB(
                getX() - 4.8, getY() - 0.5, getZ() - 4.8,
                getX() + 4.8, getY() + 7.2, getZ() + 4.8
        );
        float damage = (bb.phase >= 2 ? 12.0f : 9.5f);
        for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, column)) {
            if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                continue;
            }
            double dx = victim.getX() - getX();
            double dz = victim.getZ() - getZ();
            double h = Math.hypot(dx, dz);
            if (h <= 4.6 && victim.getY() >= getY() + 2.0) {
                bb.swingHitLanded = true;
                victim.hurtServer(level, level.damageSources().mobAttack(this), damage);
                // Shake elevated player off pillar toward the boss's arena floor
                double pullX = h > 0.1 ? (-dx / h) * 0.65 : 0.45;
                double pullZ = h > 0.1 ? (-dz / h) * 0.65 : 0.0;
                victim.push(pullX, 0.32, pullZ);
                victim.needsSync = true;
            }
        }
    }

    private void startWideCleave(LivingEntity target, int anticipationScalePct) {
        getNavigation().stop();
        actionTimeoutTicks = 0;
        bb.actionTicks = 0;
        bb.actionImpactFired = false;
        bb.swingHitLanded = false;
        bb.swingOutcomeRecorded = false;
        bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_NONE;
        bb.feintUsedThisSwing = false;
        bb.pendingWhipFollowupCleave = false;
        bb.playerStartedInThreatRange = bb.dist <= 5.2;

        boolean delayedVariant = anticipationScalePct > 105;
        int variant = delayedVariant ? CLEAVE_VARIANT_DELAYED_HORIZONTAL : CLEAVE_VARIANT_STAGE1_HORIZONTAL;
        String attackId = getDefaultSweepAttackId(delayedVariant);
        int extraRec = extraCleaverRecoveryTicks(false);
        applyAttackNodeFromGraph(attackId, extraRec, delayedVariant ? 16 : 14, 5, delayedVariant ? 33 : 31);

        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, variant);
        entityData.set(DATA_ACTION_TICKS, 0);
        setAnimState(ANIM_SWORD_CLEAVE);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);

        if (target != null) {
            faceTargetClamped(target.getX(), target.getZ(), MAX_BODY_TURN_DEG_PER_TICK, 14.0f);
        }
        bb.lockedAttackYaw = getYRot();
        playBossSound(SecretFireSounds.CRUSTACEAN_CREAK, 0.72f, 0.82f);
    }

    /**
     * Stage 2 of Eldur's 3-Stage Heavy Combo: Torso-Twist Delayed Backhand Cleave + Forward Lunge.
     */
    private void startStage2BackhandCleave(LivingEntity target) {
        getNavigation().stop();
        actionTimeoutTicks = 0;
        bb.actionTicks = 0;
        bb.actionImpactFired = false;
        bb.swingHitLanded = false;
        bb.swingOutcomeRecorded = false;
        bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_NONE;
        bb.feintUsedThisSwing = false;
        bb.pendingWhipFollowupCleave = false;
        bb.playerStartedInThreatRange = bb.dist <= 5.6;

        applyAttackNodeFromGraph("cleave_2", 0, 16, 5, 33);

        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, CLEAVE_VARIANT_STAGE2_BACKHAND);
        entityData.set(DATA_ACTION_TICKS, 0);
        setAnimState(ANIM_SWORD_CLEAVE);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);

        if (target != null) {
            faceTargetClamped(target.getX(), target.getZ(), MAX_BODY_TURN_DEG_PER_TICK * 1.25f, 15.0f);
        }
        bb.lockedAttackYaw = getYRot();
        playBossSound(SecretFireSounds.CRUSTACEAN_CREAK, 0.76f, 0.76f);
        playBossSound(SecretFireSounds.HATCH_SEAL, 0.68f, 0.84f);
    }

    private void runWideCleave(ServerLevel level) {
        bb.actionTicks++;
        LivingEntity target = getTarget();
        int variant = getTacticVariant();

        if (bb.actionTicks <= bb.anticipationTicks) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
            entityData.set(DATA_CORE_CHARGE, 84);
            if (bb.actionTicks == 1) {
                com.secretfire.sound.CombatFoleyDispatcher.playWindup(level, this, getActiveAttackNode(), 0.70f);
            }
            int holdStart = Math.max(6, bb.anticipationTicks - 5);
            if (target != null) {
                float trackMult = bb.actionTicks >= holdStart ? 0.60f : 1.0f;
                bb.computeLeadPoint(getX(), getZ(), 6.0, 2.0, 26.0);
                faceTargetClamped(
                        bb.scratchLeadPoint3[0], bb.scratchLeadPoint3[2],
                        MAX_BODY_TURN_DEG_PER_TICK * trackMult, 13.5f * trackMult
                );
            }
            bb.lockedAttackYaw = getYRot();
            if (variant != CLEAVE_VARIANT_STAGE2_BACKHAND
                    && variant != CLEAVE_VARIANT_SPIN_360
                    && tryMidPreparationFeint(level, target)) {
                return;
            }
            if (bb.actionTicks >= holdStart && (bb.actionTicks & 1) == 0) {
                BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
                double sideSign = variant == CLEAVE_VARIANT_STAGE2_BACKHAND ? -0.65 : 0.65;
                double gx = BossHitboxGeometry.snapVoxel16(getX() + bb.scratchBasis6[2] * sideSign);
                double gz = BossHitboxGeometry.snapVoxel16(getZ() + bb.scratchBasis6[3] * sideSign);
                level.sendParticles(
                        ParticleTypes.ELECTRIC_SPARK,
                        gx, getY() + 1.85, gz, 2, 0.14, 0.14, 0.14, 0.04
                );
            }
            BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);
            return;
        }

        if (bb.actionTicks <= bb.activeEndTick) {
            // Active sweep (180 wide / backhand / 360 spin) driven by BossRootMotionController + weapon_tip OBB
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ACTIVE);
            entityData.set(DATA_CORE_CHARGE, 96);
            if (target != null && variant != CLEAVE_VARIANT_SPIN_360) {
                float flankMult = Math.abs(bb.strafeVel) > 0.14f ? 1.75f : 1.0f;
                faceTargetClamped(
                        target.getX(), target.getZ(),
                        MAX_BODY_TURN_DEG_PER_TICK * ACTIVE_STRIKE_TURN_MULTIPLIER * flankMult,
                        5.2f
                );
                bb.lockedAttackYaw = getYRot();
            }

            BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);

            BossCombatGraphRegistry.AttackNode activeNode = getActiveAttackNode();
            if (!bb.actionImpactFired) {
                bb.actionImpactFired = true;
                if (activeNode != null && activeNode.strikeSound() != null && !activeNode.strikeSound().isEmpty()) {
                    com.secretfire.sound.CombatFoleyDispatcher.playStrike(level, this, activeNode, 0.82f);
                } else {
                    float pitch = variant == CLEAVE_VARIANT_SPIN_360
                            ? 0.78f
                            : (variant == CLEAVE_VARIANT_STAGE2_BACKHAND ? 0.88f : 0.96f);
                    playBossSound(SecretFireSounds.BOSS_CLEAVE, variant == CLEAVE_VARIANT_SPIN_360 ? 0.85f : 0.80f, pitch);
                }
                emitVoxelArcSparks(level, bb.lockedAttackYaw, variant == CLEAVE_VARIANT_SPIN_360 ? 4.2 : 3.4, 1.32);
                float shake = (activeNode != null && activeNode.cameraShake() > 0.0f)
                        ? activeNode.cameraShake()
                        : (variant == CLEAVE_VARIANT_SPIN_360 ? 0.54f : 0.36f);
                broadcastCombatFx(level, getX(), getY() + 1.3, getZ(), BossCombatFxPayload.EVENT_WIDE_CLEAVE,
                        shake, 0);
            }

            if (!bb.swingHitLanded) {
                float strikeSpan = Math.max(1.0f, bb.activeEndTick - bb.anticipationTicks);
                int activeStep = Math.max(1, bb.actionTicks - bb.anticipationTicks);
                float u0 = Mth.clamp((activeStep - 1) / strikeSpan, 0.0f, 1.0f);
                float u1 = Mth.clamp(activeStep / strikeSpan, 0.0f, 1.0f);

                double tipRadius = (activeNode != null && activeNode.hitboxRadius() > 0.1) ? activeNode.hitboxRadius() : 1.20;
                float nodeMult = (activeNode != null && activeNode.damageMultiplier() > 0.0f) ? activeNode.damageMultiplier() : 1.0f;

                AABB broad = getBoundingBox().inflate(5.4, 2.2, 5.4);
                float baseDmg = (bb.phase >= 2 ? 13.5f : 11.0f) * nodeMult;
                float damage = baseDmg * (1.0f + bb.rageRatio * 0.14f);
                for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, broad)) {
                    if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                        continue;
                    }
                    AABB vb = victim.getBoundingBox();
                    if (!BossHitboxGeometry.testWeaponTipSweptObb(
                            getX(), getY(), getZ(), bb.lockedAttackYaw,
                            ANIM_SWORD_CLEAVE, variant,
                            u0, u1, 5, tipRadius * 0.52, tipRadius * 0.46, tipRadius * 1.12,
                            vb.minX, vb.minY, vb.minZ, vb.maxX, vb.maxY, vb.maxZ
                    )) {
                        continue;
                    }
                    if (tryTimedShieldParryClash(level, victim, victim.getX(), victim.getY() + 1.1, victim.getZ())) {
                        return;
                    }
                    bb.swingHitLanded = true;
                    boolean hurt = victim.hurtServer(level, level.damageSources().mobAttack(this), damage);
                    recordVictimHitOutcome(victim, hurt);
                    if (!hurt && victim instanceof Player p && p.isBlocking()) {
                        addThermalInstability(level, 14.0f, p);
                    }
                    if (hurt) {
                        double dx = victim.getX() - getX();
                        double dz = victim.getZ() - getZ();
                        double h = Math.max(0.05, Math.hypot(dx, dz));
                        double knock = variant == CLEAVE_VARIANT_SPIN_360 ? 1.05 : 0.72;
                        victim.push((dx / h) * knock, variant == CLEAVE_VARIANT_SPIN_360 ? 0.34 : 0.26, (dz / h) * knock);
                        victim.needsSync = true;
                        if (variant == CLEAVE_VARIANT_SPIN_360 || variant == CLEAVE_VARIANT_STAGE2_BACKHAND) {
                            triggerBossHitstop(level, 2, victim.getX(), victim.getY() + 1.1, victim.getZ());
                        }
                    }
                }
            }
            return;
        }

        // Recovery (thermal core exposed) & Combo Chaining (close combo / 360 spin / long-range magma wave)
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_RECOVERY);
        entityData.set(DATA_CORE_CHARGE, 48);
        if (bb.actionTicks == bb.activeEndTick + 1) {
            applyMissRecoveryExtensionIfMissed();
        }
        BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);
        int recoveryElapsed = bb.actionTicks - bb.activeEndTick;
        onAttackRecoveryTick(level, ANIM_SWORD_CLEAVE, recoveryElapsed);
        if (!bb.swingOutcomeRecorded) {
            bb.swingOutcomeRecorded = true;
            boolean dodged = !bb.swingHitLanded && bb.playerStartedInThreatRange;
            safeRecordSwingOutcome(getId(), level.getGameTime(), bb.swingHitLanded, dodged);
        }

        if (recoveryElapsed >= 7 && target != null && target.isAlive() && !isExhaustedVigil() && bb.comboChainCount < 3) {
            double liveDist = Math.hypot(target.getX() - getX(), target.getZ() - getZ());
            if ((variant != CLEAVE_VARIANT_STAGE2_BACKHAND && liveDist <= 5.8)
                    || (variant == CLEAVE_VARIANT_STAGE2_BACKHAND && liveDist <= 7.2)) {
                if (tryChainComboOrFinish(level, target, ANIM_SWORD_CLEAVE, variant, bb.rageTier >= 3 ? 6 : 11)) {
                    return;
                }
            }
        }

        if (bb.actionTicks >= bb.actionDuration) {
            bb.cleaverCooldown = bb.phase >= 2 ? 18 : 24;
            tryChainComboOrFinish(level, target, ANIM_SWORD_CLEAVE, variant, bb.rageTier >= 3 ? 6 : 11);
        }
    }

    private void startPommelShove(LivingEntity target) {
        getNavigation().stop();
        bb.actionTicks = 0;
        bb.actionImpactFired = false;
        bb.swingHitLanded = false;
        bb.swingOutcomeRecorded = false;
        bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_NONE;
        bb.feintUsedThisSwing = false;
        bb.pendingWhipFollowupCleave = false;
        bb.playerStartedInThreatRange = bb.dist <= 2.3;

        applyAttackNodeFromGraph("pommel_shove", 0, 5, 3, 16);

        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, 0);
        entityData.set(DATA_ACTION_TICKS, 0);
        setAnimState(ANIM_POMMEL_SHOVE);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);

        faceTargetClamped(target.getX(), target.getZ(), MAX_BODY_TURN_DEG_PER_TICK * 1.25f, 15.0f);
        bb.lockedAttackYaw = getYRot();
    }

    private void runPommelShove(ServerLevel level) {
        bb.actionTicks++;
        LivingEntity target = getTarget();

        if (bb.actionTicks <= bb.anticipationTicks) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
            if (target != null) {
                faceTargetClamped(target.getX(), target.getZ(), MAX_BODY_TURN_DEG_PER_TICK, 14.0f);
            }
            bb.lockedAttackYaw = getYRot();
            BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);
            return;
        }

        if (bb.actionTicks <= bb.activeEndTick) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ACTIVE);
            if (target != null) {
                faceTargetClamped(
                        target.getX(), target.getZ(),
                        MAX_BODY_TURN_DEG_PER_TICK * ACTIVE_STRIKE_TURN_MULTIPLIER,
                        4.0f
                );
            }
            if (!bb.actionImpactFired) {
                bb.actionImpactFired = true;
                playBossSound(SecretFireSounds.BOSS_CLEAVE, 0.74f, 0.84f);
            }
            if (!bb.swingHitLanded) {
                BossCombatGraphRegistry.AttackNode node = getActiveAttackNode();
                float shoveDamage = (node != null && node.damageMultiplier() > 0.0f)
                        ? 5.0f * (node.damageMultiplier() / 0.45f)
                        : 5.0f;
                AABB box = getBoundingBox().inflate(2.4, 1.5, 2.4);
                for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, box)) {
                    if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                        continue;
                    }
                    AABB vb = victim.getBoundingBox();
                    if (!BossHitboxGeometry.testPommelShoveObb(
                            getX(), getY(), getZ(), bb.lockedAttackYaw,
                            vb.minX, vb.minY, vb.minZ, vb.maxX, vb.maxY, vb.maxZ
                    )) {
                        continue;
                    }
                    if (tryTimedShieldParryClash(level, victim, victim.getX(), victim.getY() + 1.1, victim.getZ())) {
                        return;
                    }
                    bb.swingHitLanded = true;
                    boolean hurt = victim.hurtServer(level, level.damageSources().mobAttack(this), shoveDamage);
                    recordVictimHitOutcome(victim, hurt);
                    double dx = victim.getX() - getX();
                    double dz = victim.getZ() - getZ();
                    double h = Math.max(0.05, Math.hypot(dx, dz));
                    // Re-establishes 3.5..5.5 block duel spacing
                    victim.push((dx / h) * 1.25, 0.28, (dz / h) * 1.25);
                    victim.needsSync = true;
                    if (victim instanceof Player p && p.isBlocking()) {
                        addThermalInstability(level, 10.0f, p);
                        disablePlayerShield(p, 40);
                    }
                }
            }
            BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);
            return;
        }

        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_RECOVERY);
        if (bb.actionTicks == bb.activeEndTick + 1) {
            applyMissRecoveryExtensionIfMissed();
        }
        BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);
        if (bb.actionTicks >= bb.actionDuration) {
            bb.shoveCooldown = 36;
            if (bb.lastHitOutcome == EmberKnightBlackboard.HIT_OUTCOME_LANDED) {
                bb.whipCooldown = Math.min(bb.whipCooldown, 4);
                tryChainComboOrFinish(level, target, ANIM_POMMEL_SHOVE, 0, 3);
            } else {
                tryChainComboOrFinish(level, target, ANIM_POMMEL_SHOVE, 0, 6);
            }
        }
    }

    private void startMagmaWhip(LivingEntity target, int variant) {
        getNavigation().stop();
        bb.actionTicks = 0;
        bb.actionImpactFired = false;
        bb.swingHitLanded = false;
        bb.swingOutcomeRecorded = false;
        bb.lastHitOutcome = EmberKnightBlackboard.HIT_OUTCOME_NONE;
        bb.feintUsedThisSwing = false;
        bb.pendingWhipFollowupCleave = false;
        bb.playerStartedInThreatRange = bb.dist <= 12.8;

        bb.anticipationTicks = variant == WHIP_VARIANT_LOW_ARC_LASH ? 10 : 10;
        bb.activeEndTick = bb.anticipationTicks + (variant == WHIP_VARIANT_LOW_ARC_LASH ? 5 : 4);
        bb.actionDuration = bb.activeEndTick + 14;

        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, variant);
        setAnimState(ANIM_WHIP_LASH);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);

        bb.computeLeadPoint(getX(), getZ(), 7.0, 2.8, 28.0);
        bb.lockedAimX = bb.scratchLeadPoint3[0];
        bb.lockedAimY = bb.scratchLeadPoint3[1] + target.getBbHeight() * (variant == WHIP_VARIANT_ANTI_AIR ? 0.72 : 0.52);
        bb.lockedAimZ = bb.scratchLeadPoint3[2];
        faceTargetClamped(bb.lockedAimX, bb.lockedAimZ, MAX_BODY_TURN_DEG_PER_TICK, 14.0f);
        bb.lockedAttackYaw = getYRot();
        playBossSound(SecretFireSounds.CRUSTACEAN_CREAK, 0.60f, 0.92f);
    }

    private void runMagmaWhip(ServerLevel level) {
        bb.actionTicks++;
        LivingEntity target = getTarget();
        int variant = getTacticVariant();

        if (bb.actionTicks <= bb.anticipationTicks) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
            entityData.set(DATA_CORE_CHARGE, 82);
            if (target != null) {
                // 0.35s (7 ticks) velocity-predicted Lead Targeting clamped to +/-28 deg
                bb.computeLeadPoint(getX(), getZ(), 7.0, 2.8, 28.0);
                faceTargetClamped(bb.scratchLeadPoint3[0], bb.scratchLeadPoint3[2], MAX_BODY_TURN_DEG_PER_TICK, 14.0f);
                bb.lockedAimX = bb.scratchLeadPoint3[0];
                bb.lockedAimY = bb.scratchLeadPoint3[1] + target.getBbHeight() * (variant == WHIP_VARIANT_ANTI_AIR ? 0.72 : 0.52);
                bb.lockedAimZ = bb.scratchLeadPoint3[2];
            }
            bb.lockedAttackYaw = getYRot();
            BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);
            return;
        }

        if (bb.actionTicks <= bb.activeEndTick) {
            // Active Whip Frames — 85% Turn-Rate Lock + 6-Segment 3D Capsule Evaluation!
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ACTIVE);
            if (target != null) {
                faceTargetClamped(
                        target.getX(), target.getZ(),
                        MAX_BODY_TURN_DEG_PER_TICK * ACTIVE_STRIKE_TURN_MULTIPLIER,
                        4.0f
                );
            }

            if (!bb.actionImpactFired) {
                bb.actionImpactFired = true;
                if (variant == WHIP_VARIANT_LOW_ARC_LASH) {
                    playBossSound(SecretFireSounds.BOSS_WHIP, 0.82f, 0.96f);
                    spawnLowArcEmberTrace(level, bb.lockedAttackYaw, 7.6);
                } else {
                    playBossSound(SecretFireSounds.BOSS_WHIP, 0.84f, 1.02f);
                    playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.56f, 0.96f);
                }
                broadcastShockwave(level, 0.36f, BossShockwavePayload.KIND_WHIP);
                broadcastCombatFx(level, getX(), getY() + 1.35, getZ(), BossCombatFxPayload.EVENT_WHIP_CRACK, 0.18f, 0);
            }

            if (variant == WHIP_VARIANT_LOW_ARC_LASH) {
                evaluateLowArcWhipCapsule(level);
            } else {
                evaluateLinearWhipCapsule(level, variant);
            }
            BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);
            return;
        }

        // Recovery window
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_RECOVERY);
        entityData.set(DATA_CORE_CHARGE, 50);
        BossRootMotionController.applyAttackRootMotion(this, bb, target != null ? bb.dist : 999.0);
        if (!bb.swingOutcomeRecorded) {
            bb.swingOutcomeRecorded = true;
            boolean dodged = !bb.swingHitLanded && bb.playerStartedInThreatRange;
            safeRecordSwingOutcome(getId(), level.getGameTime(), bb.swingHitLanded, dodged);
        }

        // Hit-Confirm combo: whip_snag_pull -> immediate close-range Cleaver once pulled within 3.25 blocks
        if (bb.pendingWhipFollowupCleave
                && bb.lastHitOutcome == EmberKnightBlackboard.HIT_OUTCOME_LANDED
                && target != null
                && target.isAlive()
                && bb.actionTicks >= bb.activeEndTick + 2
                && distanceTo(target) <= 3.25) {
            bb.pendingWhipFollowupCleave = false;
            bb.whipCooldown = bb.phase >= 2 ? 48 : 66;
            bb.cleaverCooldown = 0;
            bb.postAttackPauseTicks = 0;
            bb.comboChainCount++;
            if (bb.shieldUpTicks >= 6 || (target instanceof Player p && p.isBlocking())) {
                startOverheadSlam(target, 90, false);
            } else {
                startWideCleave(target, 92);
            }
            return;
        }

        if (bb.actionTicks >= bb.actionDuration) {
            bb.whipCooldown = bb.phase >= 2 ? 48 : 66;
            finalizeAttackOutcome(level, target, bb.swingHitLanded ? 2 : 10);
        }
    }

    /**
     * Clips the 6-segment whip chain segment-by-segment against solid world blocks so no segment behind a wall
     * deals phantom damage. Returns the highest unblocked segment index (0..6).
     */
    private int clipWhipChainAgainstWalls(ServerLevel level, double[] points21) {
        int maxUnblocked = 0;
        for (int s = 1; s <= BossHitboxGeometry.WHIP_SEGMENTS; s++) {
            int pIdx = (s - 1) * 3;
            int cIdx = s * 3;
            Vec3 from = new Vec3(points21[pIdx], points21[pIdx + 1], points21[pIdx + 2]);
            Vec3 to = new Vec3(points21[cIdx], points21[cIdx + 1], points21[cIdx + 2]);
            BlockHitResult clip = level.clip(new ClipContext(
                    from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this
            ));
            if (clip.getType() == HitResult.Type.BLOCK) {
                Vec3 hitLoc = clip.getLocation();
                points21[cIdx] = hitLoc.x;
                points21[cIdx + 1] = hitLoc.y;
                points21[cIdx + 2] = hitLoc.z;
                for (int rem = s + 1; rem <= BossHitboxGeometry.WHIP_SEGMENTS; rem++) {
                    int rIdx = rem * 3;
                    points21[rIdx] = hitLoc.x;
                    points21[rIdx + 1] = hitLoc.y;
                    points21[rIdx + 2] = hitLoc.z;
                }
                return s - 1;
            }
            maxUnblocked = s;
        }
        return maxUnblocked;
    }

    private void evaluateLinearWhipCapsule(ServerLevel level, int variant) {
        if (bb.swingHitLanded) {
            return;
        }
        BossHitboxGeometry.computeHorizontalBasis(bb.lockedAttackYaw, bb.scratchBasis6);
        // Whip handle sits on arm_left / forearm_left (-X in BBModel = scratchBasis6[4..5])
        double handX = getX() + bb.scratchBasis6[4] * 0.65 + bb.scratchBasis6[0] * 0.25;
        double handY = getY() + 1.35;
        double handZ = getZ() + bb.scratchBasis6[5] * 0.65 + bb.scratchBasis6[1] * 0.25;

        double dx = bb.lockedAimX - handX;
        double dy = bb.lockedAimY - handY;
        double dz = bb.lockedAimZ - handZ;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double maxReach = variant == WHIP_VARIANT_ANTI_PILLAR ? 13.2 : 12.5;
        if (len > maxReach && len > 1.0e-4) {
            double s = maxReach / len;
            dx *= s;
            dy *= s;
            dz *= s;
        }

        // Track whip_seg_1..6 animated lash progression (extends rapidly to full whip tip on strike peak!)
        int activeSpan = Math.max(1, bb.activeEndTick - bb.anticipationTicks);
        double strikeFrac = Mth.clamp((bb.actionTicks - bb.anticipationTicks) / (double) activeSpan, 0.0, 1.0);
        double ext = Mth.lerp(Math.min(1.0, strikeFrac * 1.25), 0.52, 1.0);

        double tipX = handX + dx * ext;
        double tipY = handY + dy * ext;
        double tipZ = handZ + dz * ext;

        double arcLift = variant == WHIP_VARIANT_TUNNEL_THRUST ? 0.04 : (variant == WHIP_VARIANT_ANTI_PILLAR ? 0.45 : 0.28);
        BossHitboxGeometry.computeWhipChainPoints6(
                handX, handY, handZ,
                tipX, tipY, tipZ,
                arcLift,
                bb.scratchBasis6[2], bb.scratchBasis6[3],
                variant == WHIP_VARIANT_TUNNEL_THRUST ? 0.04 : 0.16,
                bb.scratchWhipPoints21
        );

        int maxUnblockedSeg = clipWhipChainAgainstWalls(level, bb.scratchWhipPoints21);
        if (maxUnblockedSeg <= 0) {
            return;
        }

        // Sync visual magma sparks strictly onto the active unblocked whip_seg_1..maxUnblockedSeg positions
        emitWhipSegmentVoxelSparks(level, bb.scratchWhipPoints21, maxUnblockedSeg);

        int tipIdx = maxUnblockedSeg * 3;
        AABB searchBox = new AABB(
                handX, handY, handZ,
                bb.scratchWhipPoints21[tipIdx], bb.scratchWhipPoints21[tipIdx + 1], bb.scratchWhipPoints21[tipIdx + 2]
        ).inflate(1.35);
        float damage = (bb.phase >= 2 ? 10.5f : 8.5f) * (1.0f + bb.rageRatio * 0.12f);

        for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, searchBox)) {
            if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                continue;
            }
            AABB vb = victim.getBoundingBox();
            if (!BossHitboxGeometry.testWhipSegmentNodesAabb(
                    bb.scratchWhipPoints21, maxUnblockedSeg, 0.75,
                    vb.minX, vb.minY, vb.minZ, vb.maxX, vb.maxY, vb.maxZ
            )) {
                continue;
            }

            bb.swingHitLanded = true;
            if (victim.isUsingItem()) {
                victim.stopUsingItem();
            }
            boolean hurt = victim.hurtServer(level, level.damageSources().mobAttack(this), damage);
            recordVictimHitOutcome(victim, hurt);
            if (hurt) {
                applyThermalBurn(victim, 1.2f);
                // Pull caught target toward the boss's 3.2m sword range (or downward off a pillar / 0.18g jump!)
                double pullDx = getX() - victim.getX();
                double pullDz = getZ() - victim.getZ();
                double h = Math.max(0.5, Math.hypot(pullDx, pullDz));
                double pullMag = Mth.clamp((h - 2.6) * 0.28, 0.85, 1.56);
                boolean pullDown = variant == WHIP_VARIANT_ANTI_PILLAR
                        || variant == WHIP_VARIANT_ANTI_AIR
                        || victim.getY() > getY() + 0.85;
                double pullVy = pullDown ? -0.40 : 0.34;
                victim.push((pullDx / h) * pullMag, pullVy, (pullDz / h) * pullMag);
                victim.needsSync = true;
                // Flag immediate hit-confirm close-range Cleaver combo!
                bb.pendingWhipFollowupCleave = true;
                bb.comboFollowupTicks = 34;
                bb.cleaverCooldown = Math.min(bb.cleaverCooldown, 3);
            }
        }
    }

    private void evaluateLowArcWhipCapsule(ServerLevel level) {
        if (bb.swingHitLanded) {
            return;
        }
        double reach = 6.8;
        int activeSpan = Math.max(1, bb.activeEndTick - bb.anticipationTicks);
        int elapsed = Math.max(1, bb.actionTicks - bb.anticipationTicks);
        double f0 = Mth.clamp((elapsed - 1) / (double) activeSpan, 0.0, 1.0);
        double f1 = Mth.clamp(elapsed / (double) activeSpan, 0.0, 1.0);

        double baseRad = Math.toRadians(bb.lockedAttackYaw);
        // Whip handle origin on arm_left (-X in BBModel) lowered during horizontal sweep
        double handX = getX() - Math.cos(baseRad) * 0.62 - Math.sin(baseRad) * 0.25;
        double handY = getY() + 0.54;
        double handZ = getZ() - Math.sin(baseRad) * 0.62 + Math.cos(baseRad) * 0.25;

        AABB broad = getBoundingBox().inflate(reach + 1.0, 1.8, reach + 1.0);
        float damage = (bb.phase >= 2 ? 9.5f : 7.5f) * (1.0f + bb.rageRatio * 0.12f);

        // Evaluate 2 tight angular sub-steps covering ONLY the whip's visual arc traversed on this tick (+46 deg -> -48 deg)
        for (int sub = 0; sub <= 1; sub++) {
            double f = Mth.lerp(sub * 0.5, f0, f1);
            double sweepDeg = bb.lockedAttackYaw + Mth.lerp(f, 46.0, -48.0);
            double angRad = Math.toRadians(sweepDeg);
            double dirX = -Math.sin(angRad);
            double dirZ = Math.cos(angRad);
            double sideX = Math.cos(angRad);
            double sideZ = Math.sin(angRad);

            double tipX = getX() + dirX * reach;
            double tipY = getY() + 0.28;
            double tipZ = getZ() + dirZ * reach;

            BossHitboxGeometry.computeWhipChainPoints6(
                    handX, handY, handZ,
                    tipX, tipY, tipZ,
                    -0.06,
                    sideX, sideZ, 0.18,
                    bb.scratchWhipPoints21
            );

            int maxUnblockedSeg = clipWhipChainAgainstWalls(level, bb.scratchWhipPoints21);
            if (maxUnblockedSeg <= 0) {
                continue;
            }
            if (sub == 1) {
                emitWhipSegmentVoxelSparks(level, bb.scratchWhipPoints21, maxUnblockedSeg);
            }

            for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, broad)) {
                if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                    continue;
                }
                AABB vb = victim.getBoundingBox();
                if (!BossHitboxGeometry.testWhipSegmentNodesAabb(
                        bb.scratchWhipPoints21, maxUnblockedSeg, 0.75,
                        vb.minX, vb.minY, vb.minZ, vb.maxX, vb.maxY, vb.maxZ
                )) {
                    continue;
                }

                bb.swingHitLanded = true;
                boolean hurt = victim.hurtServer(level, level.damageSources().mobAttack(this), damage);
                recordVictimHitOutcome(victim, hurt);
                if (hurt) {
                    applyThermalBurn(victim, 1.2f);
                    double dx = victim.getX() - getX();
                    double dz = victim.getZ() - getZ();
                    double h = Math.max(0.1, Math.hypot(dx, dz));
                    victim.push((dx / h) * 0.55, 0.22, (dz / h) * 0.55);
                    victim.needsSync = true;
                }
                return;
            }
        }
    }

    // Stagger state (70 ticks single-knee collapse and exposed core)

    private void runStaggerState(ServerLevel level) {
        bb.actionTicks++;
        if (bb.staggerTicks > 0) {
            bb.staggerTicks--;
        }
        BossRootMotionController.pinHorizontalMotion(this);
        entityData.set(DATA_CORE_CHARGE, 100);

        // Low-frequency hearth resonance & steam vent while the exposed core is overloaded
        staggerHeartbeatCountdown--;
        if (staggerHeartbeatCountdown <= 0 && bb.staggerTicks > 6) {
            float progress = 1.0f - (bb.staggerTicks / (float) STAGGER_DURATION_TICKS);
            staggerHeartbeatCountdown = Math.max(10, Math.round(Mth.lerp(progress, 18.0f, 10.0f)));
            float pitch = Mth.lerp(progress, 0.82f, 1.06f);
            playBossSound(SecretFireSounds.INDUCTION_HUM, 0.42f, pitch);
        }

        // Recovery stand-up thermal wave at tick 64 (re-aligning all 6 obsidian shard pairs)
        if (!bb.actionImpactFired && bb.staggerTicks <= 6) {
            bb.actionImpactFired = true;
            playBossSound(SecretFireSounds.BOSS_SLAM, 1.15f, 0.88f);
            emitVoxelGridPulse(level, 3.8, 0xFF8F00);
            broadcastShockwave(level, 0.62f, BossShockwavePayload.KIND_SLAM);

            // Short-range thermal push wave clearing huggers while shards realign
            AABB thermalBox = getBoundingBox().inflate(3.9, 2.2, 3.9);
            for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, thermalBox)) {
                if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                    continue;
                }
                double dx = victim.getX() - getX();
                double dz = victim.getZ() - getZ();
                double h = Math.hypot(dx, dz);
                if (h <= 3.85) {
                    victim.hurtServer(level, level.damageSources().onFire(), 4.0f);
                    double invH = h > 0.05 ? 1.0 / h : 1.0;
                    victim.push(dx * invH * 1.12, 0.32, dz * invH * 1.12);
                    victim.needsSync = true;
                }
            }
        }

        if (bb.staggerTicks <= 0) {
            bb.posture = EmberKnightBlackboard.MAX_POSTURE;
            bb.postureRegenDelayTicks = 60;
            setThermalInstability(0.0f);
            entityData.set(DATA_POSTURE_SHARDS, EmberKnightBlackboard.MAX_POSTURE_SHARDS);
            entityData.set(DATA_CORE_CHARGE, bb.phase >= 2 ? 68 : 44);
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_NONE);
            bb.cleaverCooldown = 10;
            bb.whipCooldown = 18;
            setAnimState(ANIM_IDLE);
        }
    }

    // Intro, phase shift, and Phase 2 Core Nova

    private void runIntroState(ServerLevel level) {
        BossRootMotionController.pinHorizontalMotion(this);
        // Wait in invulnerable kneel until a player approaches within 28 blocks (or if hurt/triggered)
        if (bb.actionTicks == 0) {
            Player nearest = level.getNearestPlayer(this, 28.0);
            if (nearest == null || nearest.isSpectator()) {
                return;
            }
        }
        bb.actionTicks++;
        if (bb.actionTicks % 2 == 0) {
            double waveR = 1.3 + (bb.actionTicks / 35.0) * 4.5;
            for (int i = 0; i < 6; i++) {
                double ang = (bb.actionTicks * 0.28) + i * (Math.PI / 3.0);
                double px = getX() + Math.cos(ang) * waveR;
                double pz = getZ() + Math.sin(ang) * waveR;
                level.sendParticles(ParticleTypes.FLAME, px, getY() + 0.35, pz, 1, 0.08, 0.06, 0.08, 0.02);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, px, getY() + 0.85, pz, 1, 0.12, 0.14, 0.12, 0.04);
            }
        }
        if (!bb.actionImpactFired && bb.actionTicks == 16) {
            bb.actionImpactFired = true;
            maybeEmitEldurFlinch(level);
            if (isEldurAudioProfile()) {
                playEldurRoar(0.82f);
                playEldurHeavySlam(0.76f);
            } else {
                playBossSound(SecretFireSounds.HATCH_SEAL, 0.82f, 0.84f);
                playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.80f, 0.88f);
                playBossSound(SecretFireSounds.BOSS_SLAM, 0.84f, 0.82f);
            }
            emitVoxelGridPulse(level, 4.2, 0xFFB300);
            emitRadialHeatWaveBurst(level, 5.2);
            damageSquarePulse(level, 5.2, 4.0f, 0.95, 0.25);
            broadcastShockwave(level, 0.86f, BossShockwavePayload.KIND_INTRO);
        }
        if (bb.actionTicks == 28) {
            // Weapon draw ignition burst
            playBossSound(SecretFireSounds.BOSS_CLEAVE, 0.78f, 0.88f);
            emitRadialHeatWaveBurst(level, 4.8);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 1.6, getZ(), 18, 0.6, 0.4, 0.6, 0.12);
        }
        if (bb.actionTicks >= 35) {
            introDone = true;
            bb.actionTicks = 0;
            bb.actionDuration = 0;
            setAnimState(ANIM_IDLE);
            entityData.set(DATA_CORE_CHARGE, 48);
        }
    }

    private void startPhaseTransition(ServerLevel level) {
        phaseTransitionTriggered = true;
        bb.phase = 2;
        bb.posture = EmberKnightBlackboard.MAX_POSTURE;
        entityData.set(DATA_PHASE, 2);
        entityData.set(DATA_POSTURE_SHARDS, EmberKnightBlackboard.MAX_POSTURE_SHARDS);
        entityData.set(DATA_CORE_CHARGE, 100);
        bossEvent.setColor(BossEvent.BossBarColor.RED);
        bossEvent.setOverlay(BossEvent.BossBarOverlay.NOTCHED_10);

        BossRootMotionController.pinHorizontalMotion(this);
        getNavigation().stop();
        actionTimeoutTicks = 0;
        setAnimState(ANIM_PHASE_SHIFT);
        bb.actionTicks = 0;
        bb.actionDuration = 56; // 2.80s: Kneeling Armor Vent -> Steam/Heat Wave -> chains into Firestorm Vortex
        entityData.set(DATA_ACTION_DURATION, 56);
        entityData.set(DATA_TACTIC_VARIANT, 0);
        entityData.set(DATA_ACTION_TICKS, 0);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
        bb.actionImpactFired = false;

        if (isEldurAudioProfile()) {
            playEldurEnergyDraw(0.76f);
        } else {
            playBossSound(SecretFireSounds.HATCH_SEAL, 0.80f, 0.74f);
        }
    }

    private void runPhaseTransition(ServerLevel level) {
        bb.actionTicks++;
        BossRootMotionController.pinHorizontalMotion(this);
        getNavigation().stop();
        setYRot(yRotO);
        yBodyRot = getYRot();

        BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
        double fx = bb.scratchBasis6[0];
        double fz = bb.scratchBasis6[1];
        double lx = bb.scratchBasis6[2];
        double lz = bb.scratchBasis6[3];
        double coreX = getX() + fx * 0.14;
        double coreY = getY() + 1.35;
        double coreZ = getZ() + fz * 0.14;

        // Ticks 1..27: Eldur kneels heavily onto one knee; chest & shoulder armor plates physically unlatch & open outward,
        // venting pressurized steam and sparks from his shoulder and ribcage joints!
        if (bb.actionTicks <= 27) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
            entityData.set(DATA_CORE_CHARGE, Math.min(100, 72 + (bb.actionTicks * 28) / 27));

            if (bb.actionTicks == 10) {
                playBossSound(SecretFireSounds.HATCH_SEAL, 0.78f, 0.68f);
                playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.76f, 0.82f);
            }
            if ((bb.actionTicks & 1) == 0) {
                // Pressurized steam & joint sparks venting outward from both shoulders and opened chest plates
                for (int side = -1; side <= 1; side += 2) {
                    double jx = coreX + lx * (0.68 * side);
                    double jy = getY() + 1.55;
                    double jz = coreZ + lz * (0.68 * side);
                    level.sendParticles(
                            ParticleTypes.CLOUD,
                            jx, jy, jz,
                            0, (lx * side) * 0.18 + fx * 0.06, 0.07, (lz * side) * 0.18 + fz * 0.06, 1.0
                    );
                    level.sendParticles(
                            ParticleTypes.WHITE_SMOKE,
                            jx, jy - 0.15, jz,
                            0, (lx * side) * 0.14, 0.05, (lz * side) * 0.14, 1.0
                    );
                }
                level.sendParticles(
                        ParticleTypes.ELECTRIC_SPARK,
                        coreX, coreY, coreZ,
                        4, 0.45, 0.35, 0.45, 0.08
                );
            }
            return;
        }

        // Ticks 28..42: Peak Armor Thermal & Steam Purge Burst (wingless grounded mechanical pressure wave)
        if (bb.actionTicks <= 42) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ACTIVE);
            if (!bb.actionImpactFired && bb.actionTicks >= 28) {
                bb.actionImpactFired = true;
                if (isEldurAudioProfile()) {
                    playEldurRoar(0.84f);
                } else {
                    playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.85f, 0.78f);
                    playBossSound(SecretFireSounds.SANCTUARY_PULSE, 0.78f, 0.84f);
                }
                incinerateIncomingProjectiles(level, 14.0);
                spawnShockwaveFallingBlocks(level, getX(), getY(), getZ(), 12);
                emitVoxelGridPulse(level, 6.2, 0xFFF0B8);
                damageSquarePulse(level, 8.0, 11.0f, 1.55, 0.48);
                broadcastShockwave(level, 1.05f, BossShockwavePayload.KIND_PHASE_SHIFT);
                broadcastCombatFx(level, getX(), getY(), getZ(), BossCombatFxPayload.EVENT_OVERHEAD_SLAM, 0.78f, 0);
                level.sendParticles(ParticleTypes.CLOUD, coreX, coreY, coreZ, 28, 1.4, 0.6, 1.4, 0.14);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, coreX, coreY, coreZ, 22, 1.1, 0.5, 1.1, 0.16);
            }
            return;
        }

        // Ticks 43..56: Armor plates lock shut with heavy inertia and Eldur rises directly into Firestorm Vortex!
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_RECOVERY);
        if (bb.actionTicks == 45) {
            playBossSound(SecretFireSounds.HATCH_SEAL, 0.76f, 0.86f);
        }
        if (bb.actionTicks >= bb.actionDuration) {
            bb.cleaverCooldown = 10;
            bb.whipCooldown = 20;
            bb.novaCooldown = 75;
            if (!(this instanceof FirstWatchmanEntity)) {
                startFirestormVortex(getTarget());
            } else {
                bb.firestormCooldown = 28;
                setAnimState(ANIM_IDLE);
                entityData.set(DATA_CORE_CHARGE, 78);
            }
        }
    }

    private void launchMagmaWave(ServerLevel level, LivingEntity target, double startX, double startZ) {
        double dx;
        double dz;
        if (target != null && target.isAlive()) {
            dx = target.getX() - startX;
            dz = target.getZ() - startZ;
        } else {
            BossHitboxGeometry.computeHorizontalBasis(bb.lockedAttackYaw, bb.scratchBasis6);
            dx = bb.scratchBasis6[0];
            dz = bb.scratchBasis6[1];
        }
        double len = Math.hypot(dx, dz);
        if (len < 1.0e-4) {
            BossHitboxGeometry.computeHorizontalBasis(bb.lockedAttackYaw, bb.scratchBasis6);
            dx = bb.scratchBasis6[0];
            dz = bb.scratchBasis6[1];
            len = 1.0;
        }
        bb.magmaWaveX = startX;
        bb.magmaWaveY = getY();
        bb.magmaWaveZ = startZ;
        bb.magmaWaveDirX = dx / len;
        bb.magmaWaveDirZ = dz / len;
        bb.magmaWaveTicks = 24;
        bb.magmaWaveHit = false;
        bb.magmaWaveDamage = (bb.phase >= 2 ? 15.0f : 12.0f) * (1.0f + bb.rageRatio * 0.12f);
    }

    private void tickMagmaWave(ServerLevel level) {
        if (bb.magmaWaveTicks <= 0) {
            return;
        }
        bb.magmaWaveTicks--;
        double step = 0.78;
        bb.magmaWaveX += bb.magmaWaveDirX * step;
        bb.magmaWaveZ += bb.magmaWaveDirZ * step;

        // Track ground elevation along the magma fissure path
        int bx = Mth.floor(bb.magmaWaveX);
        int bz = Mth.floor(bb.magmaWaveZ);
        int baseY = Mth.floor(bb.magmaWaveY);
        BlockState ground = Blocks.BASALT.defaultBlockState();
        for (int y = baseY + 2; y >= baseY - 3; y--) {
            BlockPos p = new BlockPos(bx, y, bz);
            BlockState s = level.getBlockState(p);
            if (!s.isAir() && !s.getCollisionShape(level, p).isEmpty()
                    && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) {
                bb.magmaWaveY = y + 1.0;
                ground = s;
                break;
            }
        }

        if (this instanceof FirstWatchmanEntity) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, bb.magmaWaveX, bb.magmaWaveY + 0.30, bb.magmaWaveZ, 8, 0.42, 0.20, 0.42, 0.08);
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, bb.magmaWaveX, bb.magmaWaveY + 0.25, bb.magmaWaveZ, 4, 0.36, 0.16, 0.36, 0.03);
        } else {
            level.sendParticles(ParticleTypes.FLAME, bb.magmaWaveX, bb.magmaWaveY + 0.25, bb.magmaWaveZ, 6, 0.36, 0.18, 0.36, 0.04);
            level.sendParticles(ParticleTypes.LAVA, bb.magmaWaveX, bb.magmaWaveY + 0.30, bb.magmaWaveZ, 3, 0.28, 0.14, 0.28, 0.02);
        }
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground),
                bb.magmaWaveX, bb.magmaWaveY + 0.18, bb.magmaWaveZ, 5, 0.35, 0.12, 0.35, 0.08);
        if ((bb.magmaWaveTicks % 3) == 0) {
            playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.56f, 0.85f);
            spawnShockwaveFallingBlocks(level, bb.magmaWaveX, bb.magmaWaveY, bb.magmaWaveZ, 2);
        }

        if (!bb.magmaWaveHit) {
            LivingEntity activeTarget = getTarget();
            double topY = (activeTarget != null && activeTarget.getY() - getY() > 2.5)
                    ? bb.magmaWaveY + 6.2
                    : bb.magmaWaveY + 2.2;
            AABB waveBox = new AABB(
                    bb.magmaWaveX - 1.55, bb.magmaWaveY - 0.6, bb.magmaWaveZ - 1.55,
                    bb.magmaWaveX + 1.55, topY, bb.magmaWaveZ + 1.55
            );
            for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, waveBox)) {
                if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                    continue;
                }
                bb.magmaWaveHit = true;
                if (victim.getY() > bb.magmaWaveY + 1.5) {
                    level.sendParticles(ParticleTypes.LAVA, bb.magmaWaveX, bb.magmaWaveY + 1.6, bb.magmaWaveZ, 10, 0.28, 1.4, 0.28, 0.08);
                    level.sendParticles(ParticleTypes.FLAME, bb.magmaWaveX, bb.magmaWaveY + 2.2, bb.magmaWaveZ, 12, 0.30, 1.6, 0.30, 0.06);
                }
                boolean hurt = victim.hurtServer(level, level.damageSources().mobAttack(this), bb.magmaWaveDamage);
                recordVictimHitOutcome(victim, hurt);
                if (hurt) {
                    applyThermalBurn(victim, 2.5f);
                    victim.push(bb.magmaWaveDirX * 0.85, 0.44, bb.magmaWaveDirZ * 0.85);
                    victim.needsSync = true;
                    triggerBossHitstop(level, 2, victim.getX(), victim.getY() + 0.9, victim.getZ());
                    broadcastCombatFx(level, victim.getX(), victim.getY(), victim.getZ(), BossCombatFxPayload.EVENT_OVERHEAD_SLAM, 0.65f, Block.getId(ground));
                    bb.magmaWaveTicks = 0;
                    break;
                }
            }
        }
    }

    /**
     * Spawns non-griefing FallingBlockEntity terrain chunks in expanding concentric rings (inner 2.0..3.4m,
     * outer 3.6..5.8m) bouncing outward & upward at 0.38..0.58 y-vel and shattering cleanly on landing.
     */
    private void spawnShockwaveFallingBlocks(ServerLevel level, double centerX, double groundY, double centerZ, int count) {
        int spawned = 0;
        for (int attempt = 0; attempt < count * 2 && spawned < count; attempt++) {
            boolean outerRing = (spawned % 2) == 1 && count >= 6;
            double ang = (spawned / (double) Math.max(1, count)) * (Math.PI * 2.0) + (random.nextDouble() - 0.5) * 0.42;
            double radius = outerRing ? (3.6 + random.nextDouble() * 2.2) : (2.0 + random.nextDouble() * 1.4);
            int bx = Mth.floor(centerX + Math.cos(ang) * radius);
            int bz = Mth.floor(centerZ + Math.sin(ang) * radius);

            BlockPos surfacePos = null;
            BlockState surfaceState = Blocks.BASALT.defaultBlockState();
            int startScanY = Mth.floor(groundY) + 2;
            for (int y = startScanY; y >= startScanY - 5; y--) {
                BlockPos candidate = new BlockPos(bx, y, bz);
                BlockState state = level.getBlockState(candidate);
                BlockPos above = candidate.above();
                if (!state.isAir()
                        && state.getFluidState().isEmpty()
                        && !state.hasBlockEntity()
                        && !state.getCollisionShape(level, candidate).isEmpty()
                        && level.getBlockState(above).getCollisionShape(level, above).isEmpty()) {
                    surfacePos = candidate;
                    surfaceState = state;
                    break;
                }
            }
            if (surfacePos == null) {
                continue;
            }

            FallingBlockEntity shard = /*? if >= 26.2 {*/ EntityTypes.FALLING_BLOCK /*?} else {*/ /*EntityType.FALLING_BLOCK*/ /*?}*/.create(level, EntitySpawnReason.COMMAND);
            if (shard == null) {
                continue;
            }
            ((ShockwaveFallingBlockExt) shard).secretfire$initShockwaveVisual(surfaceState);
            shard.dropItem = false;
            shard.disableDrop();

            double sx = bx + 0.5;
            double sy = surfacePos.getY() + 0.18;
            double sz = bz + 0.5;
            shard.setPos(sx, sy, sz);
            shard.setStartPos(surfacePos);

            double outSpeed = outerRing ? (0.10 + random.nextDouble() * 0.11) : (0.06 + random.nextDouble() * 0.08);
            double upVy = (outerRing ? 0.42 : 0.36) + random.nextDouble() * 0.18;
            shard.setDeltaMovement(Math.cos(ang) * outSpeed, upVy, Math.sin(ang) * outSpeed);
            shard.needsSync = true;
            if (level.addFreshEntity(shard)) {
                spawned++;
            }
        }
    }

    /**
     * Burns and discards all incoming airborne projectiles within radius during the golden shockwave blast.
     */
    private void incinerateIncomingProjectiles(ServerLevel level, double radius) {
        AABB box = getBoundingBox().inflate(radius, radius * 0.65, radius);
        double rSq = radius * radius;
        for (Projectile proj : level.getEntitiesOfClass(Projectile.class, box)) {
            if (!proj.isAlive() || proj.distanceToSqr(this) > rSq) {
                continue;
            }
            level.sendParticles(ParticleTypes.ASH, proj.getX(), proj.getY(), proj.getZ(), 6, 0.14, 0.14, 0.14, 0.04);
            level.sendParticles(ParticleTypes.ASH, proj.getX(), proj.getY(), proj.getZ(), 4, 0.12, 0.12, 0.12, 0.02);
            proj.discard();
        }
    }

    // Signature vortex attack (`firestorm_vortex`, 2.60s)

    private void startFirestormVortex(LivingEntity target) {
        getNavigation().stop();
        bb.actionTicks = 0;
        bb.anticipationTicks = 12; // 0.60s ignition frame
        bb.activeEndTick = 40;     // 2.00s (right after 1.95s whip crack)
        bb.actionDuration = 52;    // 2.60s clip duration
        bb.actionImpactFired = false;
        bb.swingHitLanded = false;
        if (target != null) {
            bb.lockedAttackYaw = getYRot() + computeDesiredYawDelta(target.getX(), target.getZ());
            setYRot(bb.lockedAttackYaw);
            yBodyRot = bb.lockedAttackYaw;
            bb.lockedAimX = target.getX();
            bb.lockedAimY = target.getY() + target.getBbHeight() * 0.5;
            bb.lockedAimZ = target.getZ();
        } else {
            bb.lockedAttackYaw = getYRot();
        }
        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, 0);
        setAnimState(ANIM_FIRESTORM_VORTEX);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
        // 0.00s: full synchronized swirling fire-wind & whip-crack audio
        playBossSound(SecretFireSounds.FIRESTORM_VORTEX, 1.40f, 1.0f);
    }

    private void runFirestormVortex(ServerLevel level) {
        bb.actionTicks++;
        BossRootMotionController.pinHorizontalMotion(this);
        getNavigation().stop();

        if (bb.actionTicks < bb.anticipationTicks) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
            entityData.set(DATA_CORE_CHARGE, Math.min(100, 62 + (bb.actionTicks * 34) / bb.anticipationTicks));
            return;
        }

        if (bb.actionTicks <= bb.activeEndTick) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ACTIVE);

            // 0.60s (tick 12): Ignite the 8-second, 9-block radius x 6-block high spiral fire wall
            if (bb.actionTicks == 12) {
                LivingEntity target = getTarget();
                Vec3 center = (target != null && target.isAlive() && target.distanceToSqr(this) <= 12.0 * 12.0)
                        ? position().lerp(target.position(), 0.35)
                        : position();
                bb.firestormCenter = new Vec3(center.x, getY(), center.z);
                bb.firestormTicks = 160; // 8 seconds
                broadcastShockwave(level, 0.56f, BossShockwavePayload.KIND_WHIP);
                emitVoxelGridPulse(level, 5.2, 0xFF8F00);
            }

            // Overhead lasso ember halo kept high & 45% thinner so boss telegraphs stay clear
            if (bb.actionTicks >= 12 && bb.actionTicks <= 37 && bb.actionTicks % 4 == 0) {
                double ang = (bb.actionTicks - 12) * 0.52;
                double rx = getX() + Math.cos(ang) * 2.55;
                double ry = getY() + 3.65;
                double rz = getZ() + Math.sin(ang) * 2.55;
                level.sendParticles(ParticleTypes.ASH, rx, ry, rz, 1, 0.10, 0.05, 0.10, 0.02);
                level.sendParticles(ParticleTypes.ASH, rx, ry, rz, 1, 0.08, 0.05, 0.08, 0.02);
            }

            // 1.95s (tick 39): Whip cracks down onto stone, launching a ground-tracking ember wave + front lash
            if (!bb.actionImpactFired && bb.actionTicks >= 39) {
                bb.actionImpactFired = true;
                broadcastCombatFx(level, getX(), getY(), getZ(), BossCombatFxPayload.EVENT_WHIP_CRACK, 0.52f, 0);
                broadcastShockwave(level, 0.68f, BossShockwavePayload.KIND_WHIP);

                BossHitboxGeometry.computeHorizontalBasis(bb.lockedAttackYaw, bb.scratchBasis6);
                double waveStartX = getX() + bb.scratchBasis6[0] * 1.8;
                double waveStartZ = getZ() + bb.scratchBasis6[1] * 1.8;
                bb.spawnVortexWave(waveStartX, getY(), waveStartZ, 68);
                emitConicalVoxelFissure(level, bb.lockedAttackYaw, 5.2);
                damageSquarePulse(level, 4.4, 9.5f, 0.85, 0.30);
            }
            return;
        }

        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_RECOVERY);
        if (bb.actionTicks >= bb.actionDuration) {
            bb.firestormCooldown = 190; // ~9.5s base (faster in Phase 2)
            bb.whipCooldown = Math.max(bb.whipCooldown, 24);
            bb.postAttackPauseTicks = 12;
            setAnimState(ANIM_IDLE);
            entityData.set(DATA_CORE_CHARGE, bb.phase >= 2 ? 78 : 52);
        }
    }

    private void tickFirestormVortex(ServerLevel level) {
        if (bb.firestormTicks <= 0 || bb.firestormCenter == null) {
            return;
        }
        bb.firestormTicks--;

        Vec3 center = bb.firestormCenter;
        final double wallRadius = 9.0;
        final double wallHeight = 6.0;

        // Helical rising flame & ember vortex columns along the 9.0-block radius x 6.0-block height arena perimeter
        if (bb.firestormTicks % 2 == 0) {
            int columns = 12;
            double basePhase = (160 - bb.firestormTicks) * 0.14;
            for (int c = 0; c < columns; c++) {
                double ang = basePhase + c * ((Math.PI * 2.0) / columns);
                double px = center.x + Math.cos(ang) * wallRadius;
                double pz = center.z + Math.sin(ang) * wallRadius;
                double tangVx = -Math.sin(ang) * 0.16;
                double tangVz = Math.cos(ang) * 0.16;

                for (int hStep = 0; hStep < 3; hStep++) {
                    double yFrac = ((hStep / 3.0) + ((160 - bb.firestormTicks) * 0.035) + c * 0.09) % 1.0;
                    double py = center.y + 0.25 + yFrac * wallHeight;
                    level.sendParticles(ParticleTypes.ASH, px, py, pz, 0, tangVx, 0.11, tangVz, 1.0);
                    if ((c + hStep + bb.firestormTicks) % 3 == 0) {
                        level.sendParticles(ParticleTypes.ASH, px, py, pz, 0, tangVx * 1.15, 0.13, tangVz * 1.15, 1.0);
                    }
                    if (hStep == 2 && (c & 1) == 0) {
                        level.sendParticles(ParticleTypes.WHITE_ASH, px, py, pz, 0, tangVx * 0.6, 0.08, tangVz * 0.6, 1.0);
                    }
                }
            }
        }

        // Wall containment (8.2 .. 9.8 blocks): bounce entities back toward center & ignite for 3 seconds
        AABB arenaBox = new AABB(
                center.x - 10.2, center.y - 1.2, center.z - 10.2,
                center.x + 10.2, center.y + wallHeight + 1.0, center.z + 10.2
        );
        for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, arenaBox)) {
            if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                continue;
            }
            double relX = victim.getX() - center.x;
            double relZ = victim.getZ() - center.z;
            double horizDist = Math.hypot(relX, relZ);
            if (horizDist >= 8.2 && horizDist <= 9.8) {
                double invH = horizDist > 0.05 ? (1.0 / horizDist) : 1.0;
                double inX = -relX * invH;
                double inZ = -relZ * invH;
                victim.setDeltaMovement(inX * 0.72, Math.max(0.18, victim.getDeltaMovement().y + 0.12), inZ * 0.72);
                victim.needsSync = true;
                victim.igniteForSeconds(3.0f);
                if (victim.tickCount % 12 == 0) {
                    victim.hurtServer(level, level.damageSources().onFire(), 2.5f);
                }
            }
        }

        // Periodic ground-tracking ember wave inside the vortex launched with the whip while fighting inside
        if (isAlive() && !isStaggered() && bb.firestormTicks % 48 == 16 && bb.firestormTicks > 12) {
            LivingEntity insideTarget = getTarget();
            if (insideTarget != null && insideTarget.isAlive()) {
                double targetDistCenter = Math.hypot(insideTarget.getX() - center.x, insideTarget.getZ() - center.z);
                if (targetDistCenter <= 9.2) {
                    BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
                    bb.spawnVortexWave(getX() + bb.scratchBasis6[0] * 1.4, getY(), getZ() + bb.scratchBasis6[1] * 1.4, 56);
                    playBossSound(SecretFireSounds.BOSS_WHIP, 0.90f, 1.06f);
                }
            }
        }

        // Advance active ground-tracking ember waves
        LivingEntity waveTarget = getTarget();
        for (int i = 0; i < bb.vortexWaveTicks.length; i++) {
            if (bb.vortexWaveTicks[i] <= 0) {
                continue;
            }
            bb.vortexWaveTicks[i]--;

            double wx = bb.vortexWaveX[i];
            double wz = bb.vortexWaveZ[i];
            if (waveTarget != null && waveTarget.isAlive()) {
                double dx = waveTarget.getX() - wx;
                double dz = waveTarget.getZ() - wz;
                double h = Math.hypot(dx, dz);
                if (h > 0.25) {
                    double step = 0.42;
                    wx += (dx / h) * step;
                    wz += (dz / h) * step;
                }
            }
            int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(wx), Mth.floor(wz));
            double wy = Math.abs(groundY - center.y) <= 4.0 ? groundY : bb.vortexWaveY[i];
            bb.vortexWaveX[i] = wx;
            bb.vortexWaveY[i] = wy;
            bb.vortexWaveZ[i] = wz;

            double sx = BossHitboxGeometry.snapVoxel16(wx);
            double sz = BossHitboxGeometry.snapVoxel16(wz);
            // Reduce visual clutter within 2.5 blocks of boss core chest so player always reads telegraphs
            double distToBossXZ = Math.hypot(wx - getX(), wz - getZ());
            if (distToBossXZ >= 2.5 || (bb.vortexWaveTicks[i] & 1) == 0) {
                level.sendParticles(ParticleTypes.ASH, sx, wy + 0.22, sz, distToBossXZ < 2.5 ? 2 : 3, 0.20, 0.12, 0.20, 0.02);
                level.sendParticles(ParticleTypes.ASH, sx, wy + 0.36, sz, distToBossXZ < 2.5 ? 1 : 2, 0.16, 0.16, 0.16, 0.02);
            }

            AABB hitBox = new AABB(wx - 1.15, wy - 0.5, wz - 1.15, wx + 1.15, wy + 2.0, wz + 1.15);
            for (LivingEntity hit : level.getEntitiesOfClass(LivingEntity.class, hitBox)) {
                if (hit != this && hit.isAlive() && canAttack(hit)) {
                    if (hit.hurtServer(level, level.damageSources().onFire(), 6.5f)) {
                        hit.igniteForSeconds(2.0f);
                        double kdx = hit.getX() - wx;
                        double kdz = hit.getZ() - wz;
                        double kh = Math.max(0.1, Math.hypot(kdx, kdz));
                        hit.push((kdx / kh) * 0.45, 0.26, (kdz / kh) * 0.45);
                        hit.needsSync = true;
                        bb.vortexWaveTicks[i] = 0;
                        break;
                    }
                }
            }
        }

        if (bb.firestormTicks == 0) {
            bb.firestormCenter = null;
        }
    }

    private void startCoreNova() {
        getNavigation().stop();
        bb.actionTicks = 0;
        // Meltdown / Rage Burst: 16-tick short core charge -> 6-tick radial heat wave -> 12-tick recovery
        bb.anticipationTicks = 16;
        bb.activeEndTick = 22;
        bb.actionDuration = 34;
        bb.actionImpactFired = false;
        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, 0);
        entityData.set(DATA_ACTION_TICKS, 0);
        setAnimState(ANIM_CORE_NOVA);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
        playBossSound(SecretFireSounds.INDUCTION_HUM, 0.72f, 0.76f);
        playBossSound(SecretFireSounds.HATCH_SEAL, 0.68f, 0.82f);
    }

    private void runCoreNova(ServerLevel level) {
        bb.actionTicks++;
        BossRootMotionController.pinHorizontalMotion(this);

        if (bb.actionTicks <= bb.anticipationTicks) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
            entityData.set(DATA_CORE_CHARGE, Math.min(100, 68 + (bb.actionTicks * 32) / Math.max(1, bb.anticipationTicks)));
            if ((bb.actionTicks & 1) == 0) {
                double ringR = Math.max(0.9, 3.6 * (1.0 - (bb.actionTicks / (double) bb.anticipationTicks)));
                for (int i = 0; i < 6; i++) {
                    double ang = (bb.actionTicks * 0.45) + i * (Math.PI / 3.0);
                    double sx = getX() + Math.cos(ang) * ringR;
                    double sz = getZ() + Math.sin(ang) * ringR;
                    level.sendParticles(
                            ParticleTypes.FLAME,
                            sx, getY() + 1.45, sz,
                            0, (getX() - sx) * 0.14, 0.02, (getZ() - sz) * 0.14, 1.0
                    );
                }
            }
            if (bb.actionTicks % 5 == 0) {
                double halfExtent = Math.max(1.2, 5.5 * (1.0 - (bb.actionTicks / 18.0)));
                emitVoxelGridPulse(level, halfExtent, 0xFFF4D8);
            }
            return;
        }

        if (bb.actionTicks <= bb.activeEndTick) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ACTIVE);
            entityData.set(DATA_CORE_CHARGE, 100);
            if (!bb.actionImpactFired) {
                bb.actionImpactFired = true;
                playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.84f, 0.82f);
                playBossSound(SecretFireSounds.BOSS_SLAM, 0.84f, 0.78f);
                emitVoxelGridPulse(level, 6.4, 0xFF4500);
                emitRadialHeatWaveBurst(level, 6.8);
                damageRadialHeatWave(level, 6.8, 15.0f * (1.0f + bb.rageRatio * 0.14f));
                broadcastShockwave(level, 1.12f, BossShockwavePayload.KIND_CORE_NOVA);
                broadcastCombatFx(level, getX(), getY() + 1.3, getZ(), BossCombatFxPayload.EVENT_STAGGER_BREAK, 0.72f, 0);

                bb.scorchZoneCenter = position();
                bb.scorchZoneTicks = 70;
            }
            return;
        }

        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_RECOVERY);
        if (bb.actionTicks == bb.activeEndTick + 4) {
            playBossSound(SecretFireSounds.HATCH_SEAL, 0.68f, 0.88f);
        }
        if (bb.actionTicks >= bb.actionDuration) {
            bb.novaCooldown = 150;
            bb.postAttackPauseTicks = 14;
            setAnimState(ANIM_IDLE);
            entityData.set(DATA_CORE_CHARGE, 68);
        }
    }

    // Turn-in-place, low-clearance crouch brace, and 3-phase jump / leap

    private float computeDesiredYawDelta(double tx, double tz) {
        double dx = tx - getX();
        double dz = tz - getZ();
        if (dx * dx + dz * dz < 1.0e-4) {
            return 0.0f;
        }
        float desiredYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        return Mth.wrapDegrees(desiredYaw - getYRot());
    }

    /**
     * Drives turn_left / turn_right when stationary and pivoting toward a flanking player,
     * or settles into crouch_idle / idle_breathing when already aligned.
     */
    private void applyStationaryTurnOrIdle(ServerLevel level, float yawDeltaDeg) {
        int curLoco = getLocomotionState();
        boolean currentlyTurning = curLoco == LOCO_TURN_LEFT || curLoco == LOCO_TURN_RIGHT;
        float threshold = currentlyTurning ? 5.5f : 12.0f;

        if (Math.abs(yawDeltaDeg) >= threshold && !isCrouchingStance()) {
            // In Minecraft yaw degrees, negative delta turns anatomical left (+X), positive delta turns anatomical right (-X)
            int turnLoco = yawDeltaDeg < 0.0f ? LOCO_TURN_LEFT : LOCO_TURN_RIGHT;
            updateServerLocomotionState(turnLoco, false);
            float appliedStep = Math.min(Math.abs(yawDeltaDeg), MAX_BODY_TURN_DEG_PER_TICK);
            BossRootMotionController.applyTurnInPlaceCadence(this, level, rootMotionState, appliedStep);
            if (getAnimState() != ANIM_IDLE) {
                setAnimState(ANIM_IDLE);
            }
            return;
        }

        int idleLoco = isCrouchingStance() ? LOCO_CROUCH_IDLE : LOCO_IDLE;
        updateServerLocomotionState(idleLoco, false);
        if (getAnimState() != ANIM_IDLE) {
            setAnimState(ANIM_IDLE);
        }
    }

    /**
     * Evaluates low-overhead block clearance (2.5..3.25m) and defensive core-guard brace posture,
     * dynamically toggling {@code DATA_CROUCHING_STANCE} and resizing the entity AABB between 3.25m and 2.45m.
     */
    private void updateDynamicCrouchStance(ServerLevel level, int animState) {
        if (!isAlive()
                || isDormantVigil()
                || isPetrifiedMonument()
                || isStaggered()
                || animState == ANIM_DEATH
                || animState == ANIM_INTRO
                || animState == ANIM_AWAKEN_RISE) {
            if (isCrouchingStance()) {
                setCrouchingStance(false);
            }
            return;
        }

        boolean lowOverhead = hasLowOverheadClearance(level);
        boolean defensiveCoreBrace = (animState == ANIM_IDLE || animState == ANIM_WALK)
                && getTarget() != null
                && bb.dist <= 7.8
                && ((bb.posture <= EmberKnightBlackboard.MAX_POSTURE * 0.34f || isExhaustedVigil()) && bb.postAttackPauseTicks > 0);
        boolean heavyCoil = (animState == ANIM_OBSIDIAN_SLAM && bb.actionTicks <= 5);

        boolean shouldCrouch = lowOverhead || defensiveCoreBrace || heavyCoil;
        if (!shouldCrouch && isCrouchingStance()) {
            // Verify 3.25m standing headroom is clear before standing back up
            if (!canStandUpClearance(level)) {
                shouldCrouch = true;
            }
        }
        setCrouchingStance(shouldCrouch);
    }

    private boolean hasLowOverheadClearance(ServerLevel level) {
        BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
        int baseY = Mth.floor(getY());
        for (int step = 0; step <= 1; step++) {
            int cx = Mth.floor(getX() + bb.scratchBasis6[0] * (step * 0.95));
            int cz = Mth.floor(getZ() + bb.scratchBasis6[1] * (step * 0.95));
            BlockPos topBlock = new BlockPos(cx, baseY + 3, cz);
            BlockPos midBlock = new BlockPos(cx, baseY + 2, cz);
            boolean topBlocked = !level.getBlockState(topBlock).getCollisionShape(level, topBlock).isEmpty();
            boolean midOpen = level.getBlockState(midBlock).getCollisionShape(level, midBlock).isEmpty();
            if (topBlocked && midOpen) {
                return true;
            }
        }
        return false;
    }

    private boolean canStandUpClearance(ServerLevel level) {
        AABB standingBox = STANDING_BOSS_DIMENSIONS.makeBoundingBox(getX(), getY(), getZ()).deflate(0.08);
        return level.noCollision(this, standingBox);
    }

    // Sniff tracking (38-tick inhalation, scent stream, and cover reveal)

    private void startSniffTrack(ServerLevel level, LivingEntity target, int subvariant) {
        getNavigation().stop();
        clearPendingMoveControl();
        BossRootMotionController.pinHorizontalMotion(this);
        bb.actionTicks = 0;
        bb.anticipationTicks = 12;
        bb.activeEndTick = 28;
        bb.actionDuration = SNIFF_DURATION_TICKS;
        bb.actionImpactFired = false;

        entityData.set(DATA_ANTICIPATION_TICKS, bb.anticipationTicks);
        entityData.set(DATA_ACTION_DURATION, bb.actionDuration);
        entityData.set(DATA_TACTIC_VARIANT, subvariant);
        setCrouchingStance(false);
        setAnimState(ANIM_SNIFF);
        entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
        entityData.set(DATA_CORE_CHARGE, 90);

        if (target != null) {
            faceTargetClamped(target.getX(), target.getZ(), MAX_BODY_TURN_DEG_PER_TICK, 12.0f);
        }
        playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.58f, 0.82f);
    }

    private void runSniffTrack(ServerLevel level) {
        bb.actionTicks++;
        BossRootMotionController.pinHorizontalMotion(this);
        LivingEntity target = getTarget();

        if (bb.actionTicks <= bb.anticipationTicks) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ANTICIPATION);
        } else if (bb.actionTicks <= bb.activeEndTick) {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_ACTIVE);
        } else {
            entityData.set(DATA_ATTACK_PHASE, ATTACK_PHASE_RECOVERY);
        }

        if (bb.actionTicks == 15) {
            playBossSound(SecretFireSounds.EMBER_WHISPER, 0.56f, 0.88f);
        }

        if (target != null && target.isAlive()) {
            faceTargetClamped(target.getX(), target.getZ(), 2.8f, 7.5f);
            // Draw 16x16 pixel ash & dying-ember scent particles from the player's hiding position toward the boss's helm!
            if (bb.actionTicks >= 4 && bb.actionTicks <= 32 && bb.actionTicks % 2 == 0) {
                emitSniffScentParticles(level, target);
            }
        }

        if (bb.actionTicks >= bb.actionDuration) {
            bb.sniffCooldown = 140; // 7 seconds cooldown
            bb.sniffRevealedTicks = 90; // 4.5 seconds cover reveal window for Utility AI
            if (target != null && target.isAlive()) {
                bb.lastKnownPos = target.position();
                bb.timeSinceSeenTicks = 0;
                bb.searchTicksRemaining = 160;
                bb.sampleTargetTelemetry(this, target, level.getGameTime());
                // Immediately ready Magma Whip to punish the revealed cover spot (strictly grounded)
                bb.whipCooldown = Math.min(bb.whipCooldown, 2);
                bb.postAttackPauseTicks = 0;
            }
            setAnimState(ANIM_IDLE);
            entityData.set(DATA_CORE_CHARGE, isLockdownProtocolActive() ? 88 : (bb.phase >= 2 ? 68 : 44));
        }
    }

    private void emitSniffScentParticles(ServerLevel level, LivingEntity target) {
        double startX = target.getX();
        double startY = target.getY() + target.getBbHeight() * 0.58;
        double startZ = target.getZ();

        double helmX = getX();
        double helmY = getY() + 2.68;
        double helmZ = getZ();

        double dx = helmX - startX;
        double dy = helmY - startY;
        double dz = helmZ - startZ;
        double dist = Math.max(0.5, Math.sqrt(dx * dx + dy * dy + dz * dz));

        // Emit 3 staggered scent motes along the path from the player's hiding spot to the boss's horned helm
        for (int i = 0; i < 3; i++) {
            double frac = Mth.clamp((i * 0.30) + random.nextDouble() * 0.18, 0.04, 0.86);
            double px = BossHitboxGeometry.snapVoxel16(startX + dx * frac + (random.nextDouble() - 0.5) * 0.28);
            double py = BossHitboxGeometry.snapVoxel16(startY + dy * frac + Math.sin(frac * Math.PI) * 0.32);
            double pz = BossHitboxGeometry.snapVoxel16(startZ + dz * frac + (random.nextDouble() - 0.5) * 0.28);

            double remX = helmX - px;
            double remY = helmY - py;
            double remZ = helmZ - pz;
            double remLen = Math.max(0.25, Math.sqrt(remX * remX + remY * remY + remZ * remZ));
            double pullSpeed = Mth.clamp(dist * 0.016, 0.065, 0.175);

            double vx = (remX / remLen) * pullSpeed;
            double vy = (remY / remLen) * pullSpeed;
            double vz = (remZ / remLen) * pullSpeed;

            var opt = ((i + bb.actionTicks) & 1) == 0 ? ParticleTypes.ASH : ParticleTypes.ASH;
            level.sendParticles(opt, px, py, pz, 0, vx, vy, vz, 1.0);
        }
    }

    private void damageSquarePulse(ServerLevel level, double halfExtent, float damage, double pushH, double pushY) {
        AABB box = new AABB(
                getX() - halfExtent, getY() - 1.2, getZ() - halfExtent,
                getX() + halfExtent, getY() + 3.0, getZ() + halfExtent
        );
        for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                continue;
            }
            // Octagonal voxel distance metric (max(|dx|,|dz|) + 0.4*min(|dx|,|dz|)) matching 16x16 voxel pulse
            double adx = Math.abs(victim.getX() - getX());
            double adz = Math.abs(victim.getZ() - getZ());
            double octDist = Math.max(adx, adz) + 0.35 * Math.min(adx, adz);
            if (octDist > halfExtent * 1.12) {
                continue;
            }
            float falloff = (float) Mth.clamp(1.0 - octDist / (halfExtent * 1.45), 0.48, 1.0);
            if (victim.hurtServer(level, level.damageSources().mobAttack(this), damage * falloff)) {
                applyThermalBurn(victim, 1.2f);
                double dx = victim.getX() - getX();
                double dz = victim.getZ() - getZ();
                double h = Math.max(0.05, Math.hypot(dx, dz));
                victim.push((dx / h) * pushH, pushY, (dz / h) * pushH);
                victim.needsSync = true;
            }
        }
    }

    // Anti-cheese perception, 1x2 tunnel cover checks, and weak-block crushing

    private void perceiveEnvironment(ServerLevel level) {
        if (bb.patrolCenter == null) {
            bb.patrolCenter = blockPosition();
        }
        bb.decayThreats(tickCount);

        LivingEntity current = getTarget();
        if (current != null && (!current.isAlive()
                || !canAttack(current)
                || (current instanceof Player cp && (cp.isCreative() || cp.isSpectator()))
                || distanceToSqr(current) > (AGGRO_RANGE + 16.0) * (AGGRO_RANGE + 16.0))) {
            setTarget(null);
            getNavigation().stop();
            getMoveControl().setWait();
            clearPendingMoveControl();
            setZza(0.0f);
            setXxa(0.0f);
            current = null;
        }

        LivingEntity bestCandidate = current;
        float bestUtility = current != null ? bb.getThreatScore(current.getUUID()) + 12.0f : 0.0f;
        BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
        double fx = bb.scratchBasis6[0];
        double fz = bb.scratchBasis6[1];

        for (ServerPlayer player : List.copyOf(level.players())) {
            if (!canAttack(player) || player.isCreative()) {
                continue;
            }
            double dSq = distanceToSqr(player);
            if (dSq > AGGRO_RANGE * AGGRO_RANGE) {
                continue;
            }
            double dist = Math.sqrt(Math.max(1.0, dSq));
            double dirX = (player.getX() - getX()) / dist;
            double dirZ = (player.getZ() - getZ()) / dist;
            // Keep combat awareness of nearby/circling players without losing aggro behind his back
            boolean inCone = dirX * fx + dirZ * fz > -0.35 || dist <= 18.0 || player == current;
            boolean los = (inCone || bb.getThreatScore(player.getUUID()) > 0.0f) && getSensing().hasLineOfSight(player);
            if (!los && dist > 14.0 && bb.sniffRevealedTicks <= 0 && bb.getThreatScore(player.getUUID()) <= 1.0f) {
                continue;
            }

            float proxScore = 24.0f * (1.0f - (float) Math.min(1.0, dist / AGGRO_RANGE));
            float candidateUtility = bb.getThreatScore(player.getUUID()) + proxScore + (los ? 8.0f : 0.0f);
            if (current == null || player == current) {
                if (candidateUtility > bestUtility) {
                    bestUtility = candidateUtility;
                    bestCandidate = player;
                }
            } else if (EmberKnightAiCore.shouldSwitchThreatTarget(bestUtility, candidateUtility)) {
                bestUtility = candidateUtility;
                bestCandidate = player;
            }
        }

        if (bestCandidate != current && bestCandidate != null) {
            boolean wasIdle = current == null;
            setTarget(bestCandidate);
            current = bestCandidate;
            if (wasIdle) {
                playBossSound(SecretFireSounds.HATCH_SEAL, 0.74f, 0.86f);
                playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.70f, 0.90f);
            }
        }

        if (current != null) {
            bb.sampleTargetTelemetry(this, current, level.getGameTime());
            bb.updateLineOfSightAndMemory(this, current);
            bb.tunnelBlocked = detectNarrowTunnelCheese(level, current);
            if (!bb.canSeeTarget && bb.sniffRevealedTicks <= 0 && bb.timeSinceSeenTicks > 240 && bb.dist > 16.0) {
                setTarget(null);
                bb.resetPerception();
            }
        } else {
            bb.resetPerception();
        }
    }

    /**
     * Detects when the target is sheltering inside a 1x2 hole / low doorway that the 2.9m boss cannot enter.
     */
    private boolean detectNarrowTunnelCheese(ServerLevel level, LivingEntity target) {
        if (bb.dist < 2.1 || bb.dist > 12.5) {
            return false;
        }
        BlockPos tPos = target.blockPosition();
        BlockPos ceiling2 = tPos.above(2);
        boolean lowCeilingAtTarget = !level.getBlockState(ceiling2).getCollisionShape(level, ceiling2).isEmpty();
        if (!lowCeilingAtTarget) {
            // Also check the block directly in front of the target toward the boss (1x2 doorway lip)
            double dx = getX() - target.getX();
            double dz = getZ() - target.getZ();
            double h = Math.hypot(dx, dz);
            if (h > 0.5) {
                BlockPos lip = BlockPos.containing(
                        target.getX() + (dx / h) * 0.95,
                        target.getY() + 2.05,
                        target.getZ() + (dz / h) * 0.95
                );
                lowCeilingAtTarget = !level.getBlockState(lip).getCollisionShape(level, lip).isEmpty();
            }
        }
        if (!lowCeilingAtTarget) {
            return false;
        }
        Path path = getNavigation().getPath();
        boolean pathCannotReach = path != null && !path.canReach();
        return pathCannotReach || bb.stuckEscalationLevel > 0 || bb.dist <= 4.5;
    }

    private void beginTunnelCoverReposition(ServerLevel level, LivingEntity target) {
        bb.tunnelRepositionTicks = 0;
        updatePursuit(level, target);
    }

    private void runTunnelCoverReposition(ServerLevel level, LivingEntity target) {
        faceTargetClamped(target.getX(), target.getZ(), MAX_BODY_TURN_DEG_PER_TICK, 13.0f);
        double dSq = (getX() - bb.tunnelCoverGoalX) * (getX() - bb.tunnelCoverGoalX)
                + (getZ() - bb.tunnelCoverGoalZ) * (getZ() - bb.tunnelCoverGoalZ);
        if (dSq <= 1.8 || getNavigation().isDone()) {
            bb.tunnelRepositionTicks = 0;
            updateServerLocomotionState(LOCO_IDLE, true);
            BossRootMotionController.applyLocomotionGait(
                    this, level, rootMotionState, 0.0, 0.0, false, false, false, 0.0
            );
            setAnimState(ANIM_IDLE);
        } else {
            if (getAnimState() != ANIM_WALK) {
                setAnimState(ANIM_WALK);
            }
            updateServerLocomotionState(LOCO_WALK_FORWARD, false);
            BossRootMotionController.applyLocomotionGait(
                    this, level, rootMotionState, 0.0, 0.0, true, false, true, 1.08
            );
        }
    }

    /**
     * Phase 5.3: Evaporates shallow water traps at feet and crushes weak blocking blocks (leaves, cobweb, fences, vines).
     */
    private void handleEnvironmentalObstacles(ServerLevel level) {
        if (!isAlive() || tickCount % 6 != 0) {
            return;
        }
        BlockPos base = blockPosition();
        boolean mayGrief = canBreakBlockForBoss(level);

        // 1. Evaporate water directly at feet so water buckets cannot bog down the boss
        if (mayGrief && isInWater()) {
            int evaporated = 0;
            for (int dx = -1; dx <= 1 && evaporated < 2; dx++) {
                for (int dz = -1; dz <= 1 && evaporated < 2; dz++) {
                    BlockPos wp = base.offset(dx, 0, dz);
                    BlockState ws = level.getBlockState(wp);
                    if (ws.is(Blocks.WATER)) {
                        level.setBlock(wp, Blocks.AIR.defaultBlockState(), 3);
                        level.sendParticles(
                                ParticleTypes.SMOKE,
                                wp.getX() + 0.5, wp.getY() + 0.4, wp.getZ() + 0.5,
                                4, 0.25, 0.2, 0.25, 0.02
                        );
                        evaporated++;
                    }
                }
            }
        }

        // 2. Crush weak foliage/cobweb/fence traps in forward stride volume when engaged in combat
        if (getTarget() == null || !mayGrief) {
            return;
        }
        BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
        int stepX = Mth.floor(getX() + bb.scratchBasis6[0] * 1.15);
        int stepZ = Mth.floor(getZ() + bb.scratchBasis6[1] * 1.15);
        int crushed = 0;
        for (int ox = -1; ox <= 1 && crushed < 3; ox++) {
            for (int oz = -1; oz <= 1 && crushed < 3; oz++) {
                for (int oy = 0; oy <= 2 && crushed < 3; oy++) {
                    BlockPos check = new BlockPos(stepX + ox, base.getY() + oy, stepZ + oz);
                    BlockState bs = level.getBlockState(check);
                    if (isCrushableWeakObstacle(bs)) {
                        level.destroyBlock(check, true, this);
                        crushed++;
                    }
                }
            }
        }
    }

    private static boolean isCrushableWeakObstacle(BlockState state) {
        if (state.isAir()) {
            return false;
        }
        return state.is(Blocks.COBWEB)
                || state.is(Blocks.VINE)
                || state.is(Blocks.BAMBOO)
                || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(BlockTags.LEAVES)
                || state.is(BlockTags.FENCES)
                || state.is(BlockTags.FENCE_GATES);
    }

    // Patrol, search, and unstuck helpers

    private void updatePatrol(ServerLevel level) {
        if (bb.patrolCenter == null) {
            bb.patrolCenter = blockPosition();
        }
        entityData.set(DATA_CORE_CHARGE, bb.phase >= 2 ? 58 : 38);
        bb.stuckEscalationLevel = 0;

        if (MobMotionState.resetIfTargetInvalidOrNull(this, true)) {
            bb.wanderMoveTicks = 0;
            bb.wanderTarget = null;
            BossRootMotionController.pinHorizontalMotion(this);
            if (getAnimState() == ANIM_WALK) {
                setAnimState(ANIM_IDLE);
            }
            Player nearest = level.getNearestPlayer(this, 18.0);
            if (nearest != null && !nearest.isSpectator() && !nearest.isCreative()) {
                faceTargetClamped(nearest.getX(), nearest.getZ(), 2.8f, 9.0f);
            }
            return;
        }
    }

    private void updateSearchAndHunt(ServerLevel level) {
        Vec3 searchGoal = bb.heardThreatPos != null ? bb.heardThreatPos : bb.lastKnownPos;
        if (searchGoal == null || bb.searchTicksRemaining <= 0) {
            bb.searchTicksRemaining = 0;
            bb.heardThreatPos = null;
            updatePatrol(level);
            return;
        }
        bb.searchTicksRemaining--;
        entityData.set(DATA_CORE_CHARGE, bb.phase >= 2 ? 70 : 50);

        double distSq = position().distanceToSqr(searchGoal);
        if (distSq > 6.5) {
            faceTargetClamped(searchGoal.x, searchGoal.z, MAX_BODY_TURN_DEG_PER_TICK, 11.0f);
            double searchSpeed = bb.phase >= 2 ? 1.08 : 0.96;
            driveGroundedPursuitStep(level, searchGoal.x, searchGoal.y, searchGoal.z, searchSpeed);
            handleStuckRecovery(level, searchGoal.x, searchGoal.y, searchGoal.z);
        } else {
            BossRootMotionController.applyLocomotionGait(
                    this, level, rootMotionState, 0.0, 0.0, false, false, false, 0.0
            );
            bb.searchSweepPhase++;
            double sweepAngle = Math.toRadians(getYRot() + Math.sin(bb.searchSweepPhase * 0.10) * 55.0);
            double lookX = getX() - Math.sin(sweepAngle) * 6.0;
            double lookZ = getZ() + Math.cos(sweepAngle) * 6.0;
            float sweepDelta = computeDesiredYawDelta(lookX, lookZ);
            faceTargetClamped(lookX, lookZ, 3.0f, 9.0f);
            applyStationaryTurnOrIdle(level, sweepDelta);
        }
    }

    private void handleStuckRecovery(ServerLevel level, double goalX, double goalY, double goalZ) {
        if (getAnimState() != ANIM_WALK) {
            bb.stuckSampleTicks = 0;
            return;
        }
        bb.stuckSampleTicks++;
        if (bb.stuckSampleTicks == 1) {
            bb.stuckSamplePos = position();
            return;
        }
        if (bb.stuckSampleTicks < 45) {
            return;
        }
        double movedSq = position().distanceToSqr(bb.stuckSamplePos);
        bb.stuckSampleTicks = 0;

        if (movedSq >= 0.035) {
            bb.stuckEscalationLevel = 0;
            return;
        }

        bb.stuckEscalationLevel++;
        getNavigation().stop();
        bb.repathCooldown = 0;

        // Grounded anti-elevation / obstacle recovery (never flanks away or catapults into the sky)
        LivingEntity target = getTarget();
        if (target != null && target.isAlive()
                && horizontalCollision
                && bb.targetDeltaY >= 2.0
                && bb.stuckEscalationLevel >= 2
                && bb.whipCooldown <= 0
                && bb.dist <= 13.0
                && bb.canSeeTarget) {
            startMagmaWhip(target, WHIP_VARIANT_ANTI_PILLAR);
            return;
        }

        getNavigation().recomputePath();
    }

    private boolean isWalkableSurface(ServerLevel level, int tx, int ty, int tz, int maxStepDelta) {
        if (Math.abs(ty - Mth.floor(getY())) > maxStepDelta) {
            return false;
        }
        BlockPos footPos = new BlockPos(tx, ty - 1, tz);
        BlockState floor = level.getBlockState(footPos);
        if (floor.isAir() || floor.is(Blocks.LAVA)) {
            return false;
        }
        BlockPos bodyPos = new BlockPos(tx, ty, tz);
        BlockPos headPos = new BlockPos(tx, ty + 1, tz);
        return level.getBlockState(bodyPos).getCollisionShape(level, bodyPos).isEmpty()
                && level.getBlockState(headPos).getCollisionShape(level, headPos).isEmpty();
    }

    // Voxel-snapped ember effects and floor traces

    private void emitConicalVoxelFissure(ServerLevel level, float yawDeg, double lengthBlocks) {
        BossHitboxGeometry.computeHorizontalBasis(yawDeg, bb.scratchBasis6);
        double fx = bb.scratchBasis6[0];
        double fz = bb.scratchBasis6[1];
        double lx = bb.scratchBasis6[2];
        double lz = bb.scratchBasis6[3];

        for (int step = 1; step <= 4; step++) {
            double dist = step * (lengthBlocks / 4.0);
            int halfCells = step >= 3 ? 1 : 0;
            for (int side = -halfCells; side <= halfCells; side++) {
                double wx = getX() + fx * dist + lx * (side * 0.75);
                double wz = getZ() + fz * dist + lz * (side * 0.75);
                int bx = Mth.floor(wx);
                int bz = Mth.floor(wz);
                BlockPos groundPos = new BlockPos(bx, Mth.floor(getY()) - 1, bz);
                BlockState groundState = level.getBlockState(groundPos);
                if (groundState.isAir()) {
                    groundState = Blocks.BLACKSTONE.defaultBlockState();
                }
                double sx = BossHitboxGeometry.snapVoxel16(wx);
                double sz = BossHitboxGeometry.snapVoxel16(wz);
                level.sendParticles(
                        new BlockParticleOption(ParticleTypes.BLOCK, groundState),
                        sx, getY() + 0.15, sz,
                        6, 0.18, 0.08, 0.18, 0.08
                );
                level.sendParticles(ParticleTypes.ASH, sx, getY() + 0.22, sz, 4, 0.12, 0.08, 0.12, 0.02);
            }
        }
    }

    private void emitVoxelGridPulse(ServerLevel level, double halfExtent, int rgb) {
        int r = Math.max(1, Mth.floor(halfExtent));
        int baseX = Mth.floor(getX());
        int baseZ = Mth.floor(getZ());
        double py = BossHitboxGeometry.snapVoxel16(getY() + 0.25);

        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int cheb = Math.max(Math.abs(dx), Math.abs(dz));
                int manh = Math.abs(dx) + Math.abs(dz);
                // Stepped voxel perimeter (octagonal block border, never a smooth circle)
                if (cheb == r && manh <= r * 2 - 1) {
                    double px = (baseX + dx) + 0.5;
                    double pz = (baseZ + dz) + 0.5;
                    level.sendParticles(ParticleTypes.ASH, px, py, pz, 2, 0.12, 0.06, 0.12, 0.02);
                }
            }
        }
    }

    private static boolean testWideCleave180SweptObb(
            double bossX, double bossY, double bossZ,
            float lockedBodyYawDeg,
            AABB victimBox
    ) {
        if (BossHitboxGeometry.testWideCleaveSweptObb(
                bossX, bossY, bossZ, lockedBodyYawDeg,
                victimBox.minX, victimBox.minY, victimBox.minZ,
                victimBox.maxX, victimBox.maxY, victimBox.maxZ
        )) {
            return true;
        }
        // Extend outer flanks to cover full 180-degree wide horizontal sweep (-90 .. +90 deg)
        double baseRad = Math.toRadians(lockedBodyYawDeg);
        double leftOffX = Math.cos(baseRad) * 0.28;
        double leftOffZ = Math.sin(baseRad) * 0.28;
        for (double wingAngle : new double[]{-88.0, 88.0}) {
            double rad = Math.toRadians(lockedBodyYawDeg + wingAngle);
            double wx = -Math.sin(rad);
            double wz = Math.cos(rad);
            double ux = Math.cos(rad);
            double uz = Math.sin(rad);
            double cx = bossX + leftOffX + wx * 2.42;
            double cy = bossY + 1.28;
            double cz = bossZ + leftOffZ + wz * 2.42;
            if (BossHitboxGeometry.testObbVsAabb(
                    cx, cy, cz,
                    ux, 0.0, uz,
                    0.0, 1.0, 0.0,
                    wx, 0.0, wz,
                    0.46, 0.48, 2.32,
                    victimBox.minX, victimBox.minY, victimBox.minZ,
                    victimBox.maxX, victimBox.maxY, victimBox.maxZ
            )) {
                return true;
            }
        }
        return false;
    }

    private void emitSlamShockwaveParticles(
            ServerLevel level,
            double impactX,
            double impactY,
            double impactZ,
            BlockState ground
    ) {
        BlockParticleOption blockOpt = new BlockParticleOption(ParticleTypes.BLOCK, ground);
        for (int i = 0; i < 16; i++) {
            double ang = (i / 16.0) * (Math.PI * 2.0);
            double cos = Math.cos(ang);
            double sin = Math.sin(ang);
            double px = BossHitboxGeometry.snapVoxel16(impactX + cos * 1.15);
            double pz = BossHitboxGeometry.snapVoxel16(impactZ + sin * 1.15);
            level.sendParticles(blockOpt, px, impactY + 0.08, pz, 2, 0.14, 0.06, 0.14, 0.10);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, px, impactY + 0.16, pz, 0, cos * 0.24, 0.10, sin * 0.24, 1.0);
            if ((i & 1) == 0) {
                level.sendParticles(ParticleTypes.FLAME, px, impactY + 0.14, pz, 0, cos * 0.20, 0.06, sin * 0.20, 1.0);
            } else {
                level.sendParticles(ParticleTypes.ASH, px, impactY + 0.20, pz, 2, 0.16, 0.08, 0.16, 0.04);
            }
        }
    }

    private void emitRadialHeatWaveBurst(ServerLevel level, double radius) {
        double cy = getY() + 1.25;
        for (int i = 0; i < 24; i++) {
            double ang = (i / 24.0) * (Math.PI * 2.0);
            double cos = Math.cos(ang);
            double sin = Math.sin(ang);
            double px = getX() + cos * 1.25;
            double pz = getZ() + sin * 1.25;
            level.sendParticles(ParticleTypes.FLAME, px, cy, pz, 0, cos * 0.42, 0.06, sin * 0.42, 1.0);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, px, cy + 0.15, pz, 0, cos * 0.48, 0.10, sin * 0.48, 1.0);
            if ((i % 3) == 0) {
                level.sendParticles(ParticleTypes.ASH, px + cos * (radius * 0.35), getY() + 0.35, pz + sin * (radius * 0.35), 2, 0.18, 0.10, 0.18, 0.05);
            }
        }
    }

    private void damageRadialHeatWave(ServerLevel level, double radius, float baseDamage) {
        AABB box = getBoundingBox().inflate(radius, 2.8, radius);
        double rSq = radius * radius;
        for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                continue;
            }
            double dx = victim.getX() - getX();
            double dz = victim.getZ() - getZ();
            double dSq = dx * dx + dz * dz;
            if (dSq > rSq) {
                continue;
            }
            double dist = Math.sqrt(Math.max(0.01, dSq));
            float falloff = (float) Mth.clamp(1.0 - (dist / (radius * 1.35)), 0.45, 1.0);
            if (victim.hurtServer(level, level.damageSources().mobAttack(this), baseDamage * falloff)) {
                applyThermalBurn(victim, 2.0f);
                double knockH = Mth.lerp(dist / radius, 1.55, 0.95);
                victim.push((dx / dist) * knockH, 0.50, (dz / dist) * knockH);
                victim.needsSync = true;
            }
        }
    }

    private void emitVoxelArcSparks(ServerLevel level, float yawDeg, double reach, double yOffset) {
        for (int i = -4; i <= 4; i++) {
            double rad = Math.toRadians(yawDeg + i * 18.0);
            double px = BossHitboxGeometry.snapVoxel16(getX() - Math.sin(rad) * reach);
            double py = BossHitboxGeometry.snapVoxel16(getY() + yOffset);
            double pz = BossHitboxGeometry.snapVoxel16(getZ() + Math.cos(rad) * reach);
            level.sendParticles(ParticleTypes.ASH, px, py, pz, (i & 1) == 0 ? 2 : 1, 0.06, 0.06, 0.06, 0.02);
        }
    }

    private void emitWhipSegmentVoxelSparks(ServerLevel level, double[] points21, int maxSegments) {
        int segs = Math.min(BossHitboxGeometry.WHIP_SEGMENTS, Math.max(0, maxSegments));
        if (segs <= 0) {
            return;
        }
        for (int i = 1; i <= segs; i++) {
            if (i < segs && ((i + bb.actionTicks) & 1) == 0) {
                continue;
            }
            int base = i * 3;
            double sx = BossHitboxGeometry.snapVoxel16(points21[base]);
            double sy = BossHitboxGeometry.snapVoxel16(points21[base + 1]);
            double sz = BossHitboxGeometry.snapVoxel16(points21[base + 2]);
            level.sendParticles(ParticleTypes.ASH, sx, sy, sz, i == segs ? 2 : 1, 0.05, 0.05, 0.05, 0.015);
        }
    }

    private void spawnLowArcEmberTrace(ServerLevel level, float yawDeg, double traceDist) {
        for (int i = 0; i < EmberKnightBlackboard.EMBER_TRACE_CELLS; i++) {
            double f = i / (double) (EmberKnightBlackboard.EMBER_TRACE_CELLS - 1);
            double ang = Math.toRadians(yawDeg - 44.0 + 88.0 * f);
            int bx = Mth.floor(getX() - Math.sin(ang) * traceDist);
            int bz = Mth.floor(getZ() + Math.cos(ang) * traceDist);
            int by = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            bb.emberTraceX[i] = bx + 0.5;
            bb.emberTraceY[i] = Math.abs(by - getY()) <= 3.0 ? by : getY();
            bb.emberTraceZ[i] = bz + 0.5;
        }
        bb.emberTraceTicks = 36; // 1.8 seconds short-lived voxel ember trace
    }

    private void tickVoxelEmberTrace(ServerLevel level) {
        if (bb.emberTraceTicks <= 0) {
            return;
        }
        bb.emberTraceTicks--;
        if (bb.emberTraceTicks % 4 == 0) {
            for (int i = 0; i < EmberKnightBlackboard.EMBER_TRACE_CELLS; i++) {
                level.sendParticles(
                        ParticleTypes.ASH,
                        bb.emberTraceX[i], bb.emberTraceY[i] + 0.12, bb.emberTraceZ[i],
                        2, 0.18, 0.03, 0.18, 0.01
                );
                level.sendParticles(
                        ParticleTypes.ASH,
                        bb.emberTraceX[i], bb.emberTraceY[i] + 0.16, bb.emberTraceZ[i],
                        1, 0.18, 0.04, 0.18, 0.01
                );
            }
        }
        if (bb.emberTraceTicks % 12 == 0) {
            for (int i = 0; i < EmberKnightBlackboard.EMBER_TRACE_CELLS; i++) {
                double cx = bb.emberTraceX[i];
                double cy = bb.emberTraceY[i];
                double cz = bb.emberTraceZ[i];
                AABB tile = new AABB(cx - 0.5, cy - 0.2, cz - 0.5, cx + 0.5, cy + 0.75, cz + 0.5);
                for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, tile)) {
                    if (victim != this && victim.isAlive() && canAttack(victim)) {
                        victim.hurtServer(level, level.damageSources().onFire(), 2.0f);
                        applyThermalBurn(victim, 1.2f);
                    }
                }
            }
        }
    }

    private void tickScorchZone(ServerLevel level) {
        if (bb.scorchZoneTicks <= 0 || bb.scorchZoneCenter == null) {
            return;
        }
        bb.scorchZoneTicks--;
        double half = 4.5;
        if (bb.scorchZoneTicks % 6 == 0) {
            int cx = Mth.floor(bb.scorchZoneCenter.x);
            int cz = Mth.floor(bb.scorchZoneCenter.z);
            for (int dx = -4; dx <= 4; dx += 2) {
                for (int dz = -4; dz <= 4; dz += 2) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) >= 3) {
                        level.sendParticles(
                                ParticleTypes.ASH,
                                cx + dx + 0.5, bb.scorchZoneCenter.y + 0.14, cz + dz + 0.5,
                                1, 0.12, 0.04, 0.12, 0.01
                        );
                    }
                }
            }
        }
        if (bb.scorchZoneTicks % 14 == 0) {
            AABB zoneBox = new AABB(
                    bb.scorchZoneCenter.x - half, bb.scorchZoneCenter.y - 1.2, bb.scorchZoneCenter.z - half,
                    bb.scorchZoneCenter.x + half, bb.scorchZoneCenter.y + 2.4, bb.scorchZoneCenter.z + half
            );
            for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, zoneBox)) {
                if (victim != this && victim.isAlive() && canAttack(victim)) {
                    victim.hurtServer(level, level.damageSources().onFire(), 2.0f);
                    applyThermalBurn(victim, 1.2f);
                }
            }
        }
        if (bb.scorchZoneTicks == 0) {
            bb.scorchZoneCenter = null;
        }
    }

    private void emitVoxelShardCrackParticles(ServerLevel level) {
        double sx = BossHitboxGeometry.snapVoxel16(getX());
        double sy = BossHitboxGeometry.snapVoxel16(getY() + 2.55);
        double sz = BossHitboxGeometry.snapVoxel16(getZ());
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OBSIDIAN.defaultBlockState()),
                sx, sy, sz, 10, 0.55, 0.25, 0.55, 0.08
        );
        level.sendParticles(
                ParticleTypes.ASH,
                sx, sy, sz, 6, 0.45, 0.25, 0.45, 0.05
        );
    }

    private void emitExposedCoreCritSparks(ServerLevel level) {
        double sx = BossHitboxGeometry.snapVoxel16(getX());
        double sy = BossHitboxGeometry.snapVoxel16(getY() + 1.35);
        double sz = BossHitboxGeometry.snapVoxel16(getZ());
        level.sendParticles(
                ParticleTypes.ASH,
                sx, sy, sz, 12, 0.25, 0.25, 0.25, 0.10
        );
    }

    // Turn-rate clamping, shield disable, and JNI safety wrappers

    /**
     * Separates agile head tracking from heavy hip/body turn-rate clamping using smooth rotLerp
     * body-follows-head turn lag. During Active weapon frames, {@code maxBodyDegPerTick} is clamped by 85%.
     */
    protected void faceTargetClamped(double tx, double tz, float maxBodyDegPerTick, float maxHeadDegPerTick) {
        double dx = tx - getX();
        double dz = tz - getZ();
        if (dx * dx + dz * dz < 1.0e-4) {
            return;
        }
        float desiredYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;

        float turnRatio = Mth.clamp(getBossStats().turnRateDeg() / MAX_BODY_TURN_DEG_PER_TICK, 0.35f, 2.25f);
        float scaledBodyTurn = maxBodyDegPerTick * turnRatio;
        float scaledHeadTurn = maxHeadDegPerTick * turnRatio;

        float headDelta = Mth.wrapDegrees(desiredYaw - getYHeadRot());
        float nextHeadYaw = getYHeadRot() + Mth.clamp(headDelta, -scaledHeadTurn, scaledHeadTurn);

        if (isStrikeOrientationLocked()) {
            float lockedYaw = enforceStrikeBodyYawLock();
            float baseBody = Float.isNaN(lockedYaw) ? getYRot() : lockedYaw;
            float neckOffset = Mth.clamp(Mth.wrapDegrees(nextHeadYaw - baseBody), -24.0f, 24.0f);
            setYRot(baseBody);
            yBodyRot = baseBody;
            setYHeadRot(baseBody + neckOffset);
            return;
        }

        float currentBody = getYRot();
        float laggedTarget = Mth.rotLerp(0.32f, currentBody, nextHeadYaw);
        float bodyDelta = Mth.wrapDegrees(laggedTarget - currentBody);
        float nextBodyYaw = currentBody + Mth.clamp(bodyDelta, -scaledBodyTurn, scaledBodyTurn);

        // Keep head yaw within natural anatomical neck twist (+/- 52 deg) relative to torso
        float neckOffset = Mth.clamp(Mth.wrapDegrees(nextHeadYaw - nextBodyYaw), -52.0f, 52.0f);
        setYRot(nextBodyYaw);
        yBodyRot = nextBodyYaw;
        setYHeadRot(nextBodyYaw + neckOffset);
    }

    @Override
    protected boolean isOverloadEligible() {
        int st = getAnimState();
        return super.isOverloadEligible()
                && st != ANIM_INTRO
                && st != ANIM_DORMANT_KNEEL
                && st != ANIM_PETRIFIED_MONUMENT
                && st != ANIM_HESITATE_RECOGNITION
                && st != ANIM_DEATH;
    }

    @Override
    protected void onThermalOverloadStart(ServerLevel level) {
        boolean isWatchman = this instanceof FirstWatchmanEntity;
        entityData.set(DATA_CORE_CHARGE, 100);
        bb.postAttackPauseTicks = Math.min(bb.postAttackPauseTicks, 4);
        incinerateIncomingProjectiles(level, 12.0);
        emitOverloadRadialPush(level, 6.4, 6.5f);
        emitVoxelGridPulse(level, 5.4, isWatchman ? 0x60A5FA : 0xFF6B00);
        broadcastShockwave(level, 1.02f, BossShockwavePayload.KIND_CORE_NOVA);
        broadcastCombatFx(level, getX(), getY() + 1.35, getZ(), BossCombatFxPayload.EVENT_STAGGER_BREAK, 0.72f, 0);
        playBossSound(SecretFireSounds.INDUCTION_HUM, 0.85f, isWatchman ? 0.92f : 0.78f);
        playBossSound(SecretFireSounds.CRUSTACEAN_STEAM, 0.82f, 0.86f);
        playBossSound(SecretFireSounds.BOSS_SLAM, 0.76f, 0.84f);
    }

    @Override
    protected void onThermalOverloadTick(ServerLevel level, int remainingTicks) {
        if (!isAlive()) {
            return;
        }
        entityData.set(DATA_CORE_CHARGE, 100);
        if (remainingTicks == 14) {
            emitOverloadRadialPush(level, 5.2, 4.0f);
            emitVoxelGridPulse(level, 4.2, (this instanceof FirstWatchmanEntity) ? 0x93C5FD : 0xFF9E2C);
        }
        if ((remainingTicks & 1) == 0) {
            boolean isWatchman = this instanceof FirstWatchmanEntity;
            double sx = getX();
            double sy = getY() + 1.45;
            double sz = getZ();
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, sx, sy, sz, 6, 0.55, 0.45, 0.55, 0.14);
            level.sendParticles(isWatchman ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.FLAME,
                    sx, sy, sz, 4, 0.48, 0.36, 0.48, 0.05);
            level.sendParticles(ParticleTypes.CLOUD, sx, sy + 0.1, sz, 3, 0.42, 0.25, 0.42, 0.06);
        }
    }

    protected void emitOverloadShieldPulse(ServerLevel level, DamageSource source) {
        Vec3 srcPos = source.getSourcePosition();
        if (srcPos == null && source.getEntity() != null) {
            srcPos = source.getEntity().getEyePosition();
        }
        double sx = srcPos != null ? Mth.lerp(0.45, getX(), srcPos.x) : getX();
        double sy = getY() + 1.45;
        double sz = srcPos != null ? Mth.lerp(0.45, getZ(), srcPos.z) : getZ();
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, sx, sy, sz, 10, 0.22, 0.22, 0.22, 0.12);
        level.playSound(null, sx, sy, sz, SoundEvents.SHIELD_BLOCK.value(), SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.78f), SecretFireSounds.varyPitch(random, 1.32f));
    }

    private void emitOverloadRadialPush(ServerLevel level, double radius, float damage) {
        double rSq = radius * radius;
        for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(radius, 2.2, radius))) {
            if (victim == this || !victim.isAlive() || !canAttack(victim)) {
                continue;
            }
            if (victim instanceof Player p && (p.isCreative() || p.isSpectator())) {
                continue;
            }
            double dSq = victim.distanceToSqr(getX(), getY(), getZ());
            if (dSq > rSq) {
                continue;
            }
            double dx = victim.getX() - getX();
            double dz = victim.getZ() - getZ();
            double len = Math.max(0.15, Math.hypot(dx, dz));
            victim.hurtServer(level, level.damageSources().mobAttack(this), damage);
            victim.push((dx / len) * 1.15, 0.42, (dz / len) * 1.15);
            victim.needsSync = true;
        }
    }

    private static void disablePlayerShield(Player player, int cooldownTicks) {
        ItemStack active = player.getUseItem();
        if (!active.isEmpty()) {
            player.getCooldowns().addCooldown(active, cooldownTicks);
        }
        ItemStack off = player.getOffhandItem();
        if (off.is(Items.SHIELD)) {
            player.getCooldowns().addCooldown(off, cooldownTicks);
        }
        ItemStack main = player.getMainHandItem();
        if (main.is(Items.SHIELD)) {
            player.getCooldowns().addCooldown(main, cooldownTicks);
        }
        player.stopUsingItem();
    }

    private void broadcastShockwave(ServerLevel level, float intensity, int kind) {
        BossShockwavePayload payload = new BossShockwavePayload(getX(), getY(), getZ(), intensity, kind);
        for (ServerPlayer player : List.copyOf(level.players())) {
            if (player.distanceToSqr(this) <= SHOCKWAVE_SYNC_RADIUS_SQ) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    protected void broadcastCombatFx(
            ServerLevel level,
            double x,
            double y,
            double z,
            int eventKind,
            float intensity,
            int blockStateId
    ) {
        BossCombatFxPayload payload = new BossCombatFxPayload(x, y, z, eventKind, intensity, blockStateId);
        for (ServerPlayer player : List.copyOf(level.players())) {
            if (player.distanceToSqr(x, y, z) <= COMBAT_FX_RADIUS_SQ) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    public void onGaitHeelStrike(ServerLevel level) {
        playGaitStepSound();
        broadcastCombatFx(
                level, getX(), getY(), getZ(),
                BossCombatFxPayload.EVENT_HEAVY_STEP, 0.08f, 0
        );

        // Emit subtle 16x16 basalt dust & block chips right under the planting boot
        BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
        double fx = bb.scratchBasis6[0];
        double fz = bb.scratchBasis6[1];
        double lx = bb.scratchBasis6[2];
        double lz = bb.scratchBasis6[3];
        double side = (rootMotionState.phaseRad < Math.PI) ? 0.38 : -0.38;
        double footX = BossHitboxGeometry.snapVoxel16(getX() + lx * side + fx * 0.24);
        double footY = getY() + 0.08;
        double footZ = BossHitboxGeometry.snapVoxel16(getZ() + lz * side + fz * 0.24);

        BlockPos belowPos = BlockPos.containing(footX, getY() - 0.15, footZ);
        BlockState ground = level.getBlockState(belowPos);
        if (ground.isAir()) {
            ground = Blocks.BASALT.defaultBlockState();
        }
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, ground),
                footX, footY, footZ,
                3, 0.16, 0.04, 0.16, 0.032
        );
        if (this instanceof FirstWatchmanEntity) {
            level.sendParticles(
                    ParticleTypes.SNOWFLAKE,
                    footX, footY + 0.05, footZ,
                    2,
                    0.12, 0.04, 0.12, 0.012
            );
            level.sendParticles(
                    ParticleTypes.WHITE_ASH,
                    footX, footY + 0.06, footZ,
                    2,
                    0.10, 0.03, 0.10, 0.010
            );
            level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    footX, footY + 0.35, footZ,
                    2,
                    0.14, 0.12, 0.14, 0.04
            );
        } else {
            level.sendParticles(
                    ParticleTypes.ASH,
                    footX, footY + 0.04, footZ,
                    2,
                    0.08, 0.02, 0.08, 0.01
            );
        }
    }

    public boolean isEldurAudioProfile() {
        return !(this instanceof FirstWatchmanEntity);
    }

    private float varyLowPitch(float minPitch, float maxPitch) {
        float lo = Math.max(0.45f, minPitch);
        float hi = Math.min(0.75f, Math.max(lo + 0.01f, maxPitch));
        return lo + random.nextFloat() * (hi - lo);
    }

    private float varyControlledVol(float baseVol) {
        return Mth.clamp(SecretFireSounds.varyVolume(random, baseVol), 0.05f, 0.90f);
    }

    private void playVanillaLayer(SoundEvent event, double yOffset, float volume, float minPitch, float maxPitch) {
        level().playSound(null, getX(), getY() + yOffset, getZ(), event, SoundSource.HOSTILE,
                varyControlledVol(volume), varyLowPitch(minPitch, maxPitch));
    }

    public void playEldurFootstep(float scale) {
        float s = Mth.clamp(scale, 0.5f, 1.1f);
        playVanillaLayer(SoundEvents.RAVAGER_STEP, 0.25, 0.64f * s, 0.46f, 0.55f);
        playVanillaLayer(SoundEvents.WARDEN_STEP, 0.25, 0.42f * s, 0.48f, 0.58f);
        playVanillaLayer(SoundEvents.BASALT_STEP, 0.15, 0.48f * s, 0.52f, 0.64f);
        playVanillaLayer(SoundEvents.ANCIENT_DEBRIS_STEP, 0.15, 0.34f * s, 0.54f, 0.66f);
    }

    public void playEldurEnergyDraw(float scale) {
        float s = Mth.clamp(scale, 0.5f, 1.1f);
        playVanillaLayer(SoundEvents.WARDEN_SONIC_CHARGE, 1.6, 0.62f * s, 0.48f, 0.56f);
        playVanillaLayer(SoundEvents.RESPAWN_ANCHOR_CHARGE, 1.5, 0.36f * s, 0.46f, 0.54f);
        playVanillaLayer(SoundEvents.BASALT_PLACE, 1.2, 0.32f * s, 0.52f, 0.62f);
    }

    public void playEldurRoar(float scale) {
        float s = Mth.clamp(scale, 0.6f, 1.1f);
        playVanillaLayer(SoundEvents.WARDEN_ROAR, 2.1, 0.76f * s, 0.46f, 0.54f);
        playVanillaLayer(SoundEvents.RAVAGER_ROAR, 2.0, 0.52f * s, 0.50f, 0.58f);
        playVanillaLayer(SoundEvents.ENDER_DRAGON_GROWL, 2.0, 0.34f * s, 0.45f, 0.52f);
    }

    public void playEldurHeavySlam(float scale) {
        float s = Mth.clamp(scale, 0.6f, 1.1f);
        playVanillaLayer(SoundEvents.LIGHTNING_BOLT_THUNDER, 1.4, 0.56f * s, 0.46f, 0.54f);
        playVanillaLayer(SoundEvents.GENERIC_EXPLODE.value(), 0.8, 0.48f * s, 0.48f, 0.56f);
        playVanillaLayer(SoundEvents.BASALT_BREAK, 0.4, 0.68f * s, 0.50f, 0.60f);
        playVanillaLayer(SoundEvents.ANCIENT_DEBRIS_BREAK, 0.5, 0.50f * s, 0.52f, 0.62f);
    }

    public void playEldurCleave(float scale) {
        float s = Mth.clamp(scale, 0.6f, 1.1f);
        playVanillaLayer(SoundEvents.RAVAGER_ATTACK, 1.5, 0.60f * s, 0.50f, 0.60f);
        playVanillaLayer(SoundEvents.IRON_GOLEM_ATTACK, 1.5, 0.52f * s, 0.48f, 0.56f);
        playVanillaLayer(SoundEvents.BASALT_HIT, 1.2, 0.44f * s, 0.56f, 0.66f);
    }

    private void playEldurHurtLayer(float scale, boolean weakpointCrit) {
        float s = Mth.clamp(scale, 0.6f, 1.1f);
        playVanillaLayer(SoundEvents.BASALT_HIT, 1.4, 0.60f * s, 0.48f, 0.58f);
        playVanillaLayer(SoundEvents.IRON_GOLEM_HURT, 1.4, 0.40f * s, 0.46f, 0.54f);
        if (weakpointCrit) {
            playVanillaLayer(SoundEvents.ANCIENT_DEBRIS_BREAK, 1.5, 0.56f * s, 0.62f, 0.72f);
        }
    }

    private void playEldurDeathCollapse() {
        playVanillaLayer(SoundEvents.WARDEN_DEATH, 1.7, 0.82f, 0.46f, 0.52f);
        playVanillaLayer(SoundEvents.LIGHTNING_BOLT_THUNDER, 1.4, 0.60f, 0.45f, 0.50f);
        playVanillaLayer(SoundEvents.ANCIENT_DEBRIS_BREAK, 1.0, 0.64f, 0.48f, 0.56f);
    }

    private void playEldurDeathAftershock(int tick) {
        float fade = tick <= 24 ? 1.0f : (tick <= 48 ? 0.68f : 0.40f);
        float basePitch = tick <= 24 ? 0.56f : (tick <= 48 ? 0.50f : 0.45f);
        playVanillaLayer(SoundEvents.BASALT_BREAK, 0.8, 0.52f * fade, basePitch, basePitch + 0.06f);
        playVanillaLayer(SoundEvents.DEEPSLATE_BREAK, 0.6, 0.44f * fade, basePitch, basePitch + 0.05f);
        playVanillaLayer(SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), 1.2, 0.34f * fade, 0.45f, 0.52f);
    }

    protected void playGaitStepSound() {
        if (isEldurAudioProfile()) {
            if (!level().isClientSide()) {
                playEldurFootstep(1.0f);
            }
            return;
        }
        if (level() instanceof ServerLevel sl) {
            com.secretfire.sound.CombatFoleyDispatcher.playFootstep(sl, this, getBossStats(), 0.25);
        } else {
            float vol = SecretFireSounds.varyVolume(random, 0.68f);
            float pitch = SecretFireSounds.varyPitch(random, 0.88f);
            playSound(SecretFireSounds.BOSS_STEP, vol, pitch);
        }
    }

    void clearPendingMoveControl() {
        stopNavigationAndMoveControl();
        if (this.moveControl instanceof BossMoveControl bmc) {
            bmc.cancelPendingMove();
        }
    }

    protected void playBossSound(SoundEvent sound, float volume, float pitch) {
        if (isEldurAudioProfile()) {
            if (sound == SecretFireSounds.BOSS_STEP) {
                playEldurFootstep(volume);
            } else if (sound == SecretFireSounds.BOSS_SLAM) {
                playEldurHeavySlam(volume);
            } else if (sound == SecretFireSounds.BOSS_CLEAVE) {
                playEldurCleave(volume);
            } else if (sound == SecretFireSounds.BOSS_HURT) {
                playEldurHurtLayer(volume, pitch > 1.0f);
            } else if (sound == SecretFireSounds.BOSS_DEATH) {
                playEldurDeathCollapse();
            } else if (sound == SecretFireSounds.BOSS_WHIP) {
                playVanillaLayer(SoundEvents.RAVAGER_ATTACK, 1.4, 0.54f, 0.56f, 0.66f);
                playVanillaLayer(SoundEvents.BASALT_HIT, 1.3, 0.42f, 0.62f, 0.72f);
            } else if (sound == SecretFireSounds.BOSS_SHIELD_BREAK) {
                playVanillaLayer(SoundEvents.ANCIENT_DEBRIS_BREAK, 1.5, 0.66f, 0.52f, 0.62f);
                playVanillaLayer(SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), 1.5, 0.48f, 0.48f, 0.56f);
            } else if (sound == SecretFireSounds.HATCH_SEAL || sound == SecretFireSounds.INDUCTION_HUM) {
                playEldurEnergyDraw(volume);
            } else if (sound == SecretFireSounds.FIRESTORM_VORTEX) {
                playEldurRoar(volume);
                playVanillaLayer(SoundEvents.LIGHTNING_BOLT_THUNDER, 1.8, 0.48f, 0.48f, 0.56f);
            } else if (sound == SecretFireSounds.CRUSTACEAN_CREAK || sound == SecretFireSounds.CRUSTACEAN_STEAM) {
                playVanillaLayer(SoundEvents.BASALT_HIT, 1.3, 0.44f, 0.50f, 0.62f);
                playVanillaLayer(SoundEvents.WARDEN_ANGRY, 1.5, 0.34f, 0.46f, 0.54f);
            } else {
                playVanillaLayer(sound, 1.5, Math.min(0.80f, volume), 0.48f, 0.62f);
            }
            return;
        }
        float v = SecretFireSounds.varyVolume(random, Math.min(0.85f, volume));
        float p = SecretFireSounds.varyPitch(random, pitch);
        level().playSound(null, getX(), getY() + 1.5, getZ(), sound, SoundSource.HOSTILE, v, p);
        if (sound == SecretFireSounds.BOSS_SLAM) {
            level().playSound(null, getX(), getY() + 1.2, getZ(),
                    SecretFireSounds.CRUSTACEAN_STEAM, SoundSource.HOSTILE, v * 0.42f, p * 0.92f);
        }
    }

    private static long safeEvaluateBossTactic(
            int bossId, long worldTick, float dist, float dy, float strafeVel, float radialVel,
            int shieldUpTicks, boolean isUsingItem, boolean lanternActive, boolean shieldActive,
            float hpRatio, float postureRatio, boolean tunnelBlocked, int cdMask
    ) {
        try {
            return SecretFireBridge.evaluateBossTactic(
                    bossId, worldTick, dist, dy, strafeVel, radialVel,
                    shieldUpTicks, isUsingItem, lanternActive, shieldActive,
                    hpRatio, postureRatio, tunnelBlocked, cdMask
            );
        } catch (UnsatisfiedLinkError ignored) {
            return dist <= 4.5f ? SecretFireBridge.BOSS_ACTION_WIDE_CLEAVE : SecretFireBridge.BOSS_ACTION_PURSUE;
        }
    }

    private static void safeRecordSwingOutcome(int bossId, long worldTick, boolean hitLanded, boolean playerDodged) {
        try {
            SecretFireBridge.recordBossSwingOutcome(bossId, worldTick, hitLanded, playerDodged);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    private static void safeRemoveRustState(int bossId) {
        try {
            SecretFireBridge.removeBossAiState(bossId);
        } catch (UnsatisfiedLinkError ignored) {
        }
    }

    @Override
    protected float getSoundVolume() {
        return isEldurAudioProfile() ? 0.72f : 0.95f;
    }

    @Override
    public float getVoicePitch() {
        if (isEldurAudioProfile()) {
            return varyLowPitch(0.48f, 0.60f);
        }
        return 0.94f + (random.nextFloat() - 0.5f) * 0.06f;
    }

    @Override
    public int getAmbientSoundInterval() {
        return isEldurAudioProfile() ? 110 : super.getAmbientSoundInterval();
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return isEldurAudioProfile() ? SoundEvents.WARDEN_AMBIENT : null;
    }

    @Override
    public void playAmbientSound() {
        if (isEldurAudioProfile()) {
            int state = getAnimState();
            if (!isAlive() || isDormantVigil() || isPetrifiedMonument() || state == ANIM_DEATH) {
                return;
            }
            playVanillaLayer(SoundEvents.WARDEN_AMBIENT, 1.8, 0.58f, 0.46f, 0.54f);
            playVanillaLayer(SoundEvents.RESPAWN_ANCHOR_AMBIENT, 1.5, 0.28f, 0.46f, 0.54f);
            playVanillaLayer(SoundEvents.WARDEN_HEARTBEAT, 1.5, 0.36f, 0.50f, 0.60f);
            return;
        }
        super.playAmbientSound();
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        // Driven exclusively by BossRootMotionController gait heel-strike callbacks at 0 & PI.
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return isEldurAudioProfile() ? SoundEvents.ANCIENT_DEBRIS_HIT : SecretFireSounds.BOSS_HURT;
    }

    @Override
    protected void playHurtSound(DamageSource source) {
        super.playHurtSound(source);
        if (isEldurAudioProfile() && !level().isClientSide()) {
            playEldurHurtLayer(0.82f, false);
        }
    }

    @Override
    protected SoundEvent getDeathSound() {
        return isEldurAudioProfile() ? SoundEvents.WARDEN_DEATH : SecretFireSounds.BOSS_DEATH;
    }

    private static final class BossMoveControl extends MoveControl {
        private final EmberKnightBossEntity boss;

        BossMoveControl(EmberKnightBossEntity boss) {
            super(boss);
            this.boss = boss;
        }

        void cancelPendingMove() {
            this.operation = Operation.WAIT;
        }

        @Override
        public void tick() {
            if (boss.isRootMotionPinned()
                    || boss.isStrikeOrientationLocked()
                    || boss.getAttackPhase() != ATTACK_PHASE_NONE
                    || boss.getAnimState() != ANIM_WALK) {
                this.operation = Operation.WAIT;
                boss.setZza(0.0f);
                boss.setXxa(0.0f);
                return;
            }
            float prevYaw = boss.getYRot();
            super.tick();
            if (boss.rootMotionState.gaitActive) {
                boss.setSpeed((float) (boss.getAttributeValue(Attributes.MOVEMENT_SPEED)
                        * boss.rootMotionState.activeGaitMultiplier));
            }
            float maxTurn = MAX_BODY_TURN_DEG_PER_TICK;
            float lagged = Mth.rotLerp(0.45f, prevYaw, boss.getYRot());
            float delta = Mth.wrapDegrees(lagged - prevYaw);
            boss.setYRot(prevYaw + Mth.clamp(delta, -maxTurn, maxTurn));
            boss.yBodyRot = boss.getYRot();
        }
    }
}
