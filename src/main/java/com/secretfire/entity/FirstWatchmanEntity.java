package com.secretfire.entity;

import com.secretfire.SecretFireMod;
import com.secretfire.item.CinderGreatswordItem;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.item.StarIronSwordItem;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.BossCombatFxPayload;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.sound.SecretFireSounds;
import com.secretfire.world.DeadEarthSavedData;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Eski Nöbetçi (secretfire:first_watchman):
 * Last guardian of Ana Ocak on the 9th Planet (Ölü Toprak).
 * - Sighted guardian with normal visual tracking + Warden-style Sniff (Koklama) when players hide behind arena monoliths
 *   and Lockdown Protocol (Ocak Bağı) energy tethers linking its chest core to Ana Ocak and surrounding basalt pillars.
 * - Defensive Vigil anchored to Ana Ocak: rises softly when approached in the outer ring (11..16 blocks),
 *   warns once by planting/slamming its cleaver into the stone without attacking, and only initiates combat
 *   if the player trespasses within <= 9.5 blocks of Ana Ocak or strikes first.
 * - Never chases players across the map: stays tethered around Ana Ocak (17.5m leash) and returns to post if left alone.
 * - Below 22% HP, succumbs to exhaustion rather than rage (-20% speed, dropped posture shards, elongated cleaver recovery, faint irregular core glow).
 */
public class FirstWatchmanEntity extends EmberKnightBossEntity {
    private static final double OUTER_VIGIL_RADIUS = 16.0;
    private static final double ARENA_AWAKEN_RADIUS = 10.5;
    private static final double INNER_TRESPASS_RADIUS = 9.5;
    private static final double ANCHOR_EDGE_THRESHOLD = 15.5;
    private static final double ANCHOR_LEASH_RADIUS = 18.5;
    private static final double COMBAT_ABANDON_RADIUS = 22.5;
    private static final float EXHAUSTED_HP_THRESHOLD = 0.22f;
    private static final int AWAKEN_RISE_TICKS = 35;
    private static final int BASE_RECOGNITION_SCENE_TICKS = 110;
    private static final int PROTECTOR_RECOGNITION_BONUS_TICKS = 50;
    private static final int TETHER_PILLARS_REQUIRED = 3;

    private static final EntityDataAccessor<Boolean> DATA_DORMANT_VIGIL =
            SynchedEntityData.defineId(FirstWatchmanEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_PETRIFIED_MONUMENT =
            SynchedEntityData.defineId(FirstWatchmanEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_EMBER_CLAIMED =
            SynchedEntityData.defineId(FirstWatchmanEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_SENTINEL_WARNING =
            SynchedEntityData.defineId(FirstWatchmanEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_EXHAUSTED =
            SynchedEntityData.defineId(FirstWatchmanEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_RECOGNITION_STRUGGLE =
            SynchedEntityData.defineId(FirstWatchmanEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_RECOGNITION_ARMOR_LOCKED =
            SynchedEntityData.defineId(FirstWatchmanEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_BROKEN_TETHERS =
            SynchedEntityData.defineId(FirstWatchmanEntity.class, EntityDataSerializers.INT);

    private boolean awakening = false;
    private boolean awakeningForCombat = false;
    private int awakenTicks = 0;
    private int recognitionTicks = 0;
    private boolean recognitionEvaluated = false;
    private boolean warningSlamActive = false;
    private boolean warningSlamDone = false;
    private int warningSlamTicks = 0;
    private int warningAwayTicks = 0;
    private int combatAbandonTicks = 0;
    private boolean returningHome = false;
    private int petrifiedTicks = 0;
    private int brokenPillarTethers = 0;
    private int brokenPillarMask = 0;
    private boolean watchmanLootDropped = false;
    private boolean exhaustionTriggered = false;
    private long lastClaimInteractionTick = -100L;
    private long peacefulAccidentExpireTick = -100L;
    private boolean watchmanCoopScaled = false;
    private BlockPos hearthAnchorPos = null;
    private final Map<UUID, Long> proximityPromptCooldowns = new HashMap<>();

    public FirstWatchmanEntity(EntityType<? extends Monster> entityType, Level level) {
        super(entityType, level);
        this.xpReward = 0;
        this.bossEvent.setName(Component.translatable("entity.secretfire.first_watchman"));
        this.bossEvent.setVisible(false);
        this.introDone = true;
        setAnimState(ANIM_DORMANT_KNEEL);
        setSyncedCoreCharge(0);
        applyBossStatsFromRegistry(false);
    }

    @Override
    public String getBossDefinitionId() {
        return "first_watchman";
    }

    @Override
    protected String getDefaultSweepAttackId(boolean delayed) {
        return delayed ? "delayed_cleave" : "sentinel_sweep";
    }

    @Override
    protected String getDefaultHeavySlamAttackId() {
        return "gravity_slam";
    }

    @Override
    protected String getDefaultWaveAttackId() {
        return "magnetic_pulse";
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_DORMANT_VIGIL, true);
        builder.define(DATA_PETRIFIED_MONUMENT, false);
        builder.define(DATA_EMBER_CLAIMED, false);
        builder.define(DATA_SENTINEL_WARNING, false);
        builder.define(DATA_EXHAUSTED, false);
        builder.define(DATA_RECOGNITION_STRUGGLE, false);
        builder.define(DATA_RECOGNITION_ARMOR_LOCKED, false);
        builder.define(DATA_BROKEN_TETHERS, 0);
    }

    public static AttributeSupplier.Builder createWatchmanAttributes() {
        return EmberKnightBossEntity.createAttributes()
                .add(Attributes.MAX_HEALTH, 360.0)
                .add(Attributes.ATTACK_DAMAGE, 11.0)
                .add(Attributes.ARMOR, 12.0);
    }

    public void initializeArenaVigil() {
        setDormantVigil(true);
        this.awakening = false;
        this.awakeningForCombat = false;
        this.awakenTicks = 0;
        this.recognitionTicks = 0;
        this.recognitionEvaluated = false;
        this.warningSlamActive = false;
        this.warningSlamDone = false;
        this.warningSlamTicks = 0;
        this.warningAwayTicks = 0;
        this.combatAbandonTicks = 0;
        this.returningHome = false;
        this.exhaustionTriggered = false;
        this.brokenPillarTethers = 0;
        this.brokenPillarMask = 0;
        setBrokenPillarTethers(0);
        setSentinelWarning(false);
        setExhaustedVigil(false);
        setRecognitionStruggle(false);
        setRecognitionArmorLocked(false);
        setPetrifiedMonument(false);
        setEmberClaimed(false);
        this.introDone = true;
        this.bossEvent.setVisible(false);
        setAnimState(ANIM_DORMANT_KNEEL);
        setSyncedCoreCharge(0);
        setSyncedPostureShards(EmberKnightBlackboard.MAX_POSTURE_SHARDS);
    }

    @Override
    public boolean isDormantVigil() {
        return entityData.get(DATA_DORMANT_VIGIL);
    }

    @Override
    public boolean isPetrifiedMonument() {
        return entityData.get(DATA_PETRIFIED_MONUMENT);
    }

    @Override
    public boolean isEmberClaimed() {
        return entityData.get(DATA_EMBER_CLAIMED);
    }

    public boolean isSentinelWarning() {
        return entityData.get(DATA_SENTINEL_WARNING);
    }

    @Override
    public boolean isExhaustedVigil() {
        return entityData.get(DATA_EXHAUSTED);
    }

    @Override
    public boolean isRecognitionStruggle() {
        return entityData.get(DATA_RECOGNITION_STRUGGLE);
    }

    @Override
    public boolean isRecognitionArmorLocked() {
        return entityData.get(DATA_RECOGNITION_ARMOR_LOCKED);
    }

    public int getBrokenPillarTethers() {
        return entityData.get(DATA_BROKEN_TETHERS);
    }

    private void setBrokenPillarTethers(int count) {
        int clamped = Mth.clamp(count, 0, TETHER_PILLARS_REQUIRED);
        this.brokenPillarTethers = clamped;
        entityData.set(DATA_BROKEN_TETHERS, clamped);
    }

    private void setDormantVigil(boolean dormant) {
        entityData.set(DATA_DORMANT_VIGIL, dormant);
    }

    private void setPetrifiedMonument(boolean petrified) {
        entityData.set(DATA_PETRIFIED_MONUMENT, petrified);
    }

    private void setEmberClaimed(boolean claimed) {
        entityData.set(DATA_EMBER_CLAIMED, claimed);
    }

    private void setSentinelWarning(boolean warning) {
        entityData.set(DATA_SENTINEL_WARNING, warning);
    }

    private void setExhaustedVigil(boolean exhausted) {
        entityData.set(DATA_EXHAUSTED, exhausted);
    }

    private void setRecognitionStruggle(boolean active) {
        entityData.set(DATA_RECOGNITION_STRUGGLE, active);
    }

    private void setRecognitionArmorLocked(boolean locked) {
        entityData.set(DATA_RECOGNITION_ARMOR_LOCKED, locked);
    }

    @Override
    protected boolean isRootMotionPinned() {
        return isDormantVigil() || isSentinelWarning() || isRecognitionStruggle() || isPetrifiedMonument() || awakening || super.isRootMotionPinned();
    }

    @Override
    public boolean isPushable() {
        return !isDormantVigil() && !isSentinelWarning() && !isRecognitionStruggle() && !awakening && !isPetrifiedMonument();
    }

    @Override
    protected boolean isAnchorLeashed() {
        return true;
    }

    @Override
    protected boolean isAtAnchorEdge() {
        if (!(level() instanceof ServerLevel sl)) {
            return false;
        }
        BlockPos anchor = resolveHearthAnchor(sl);
        double bossDistSq = horizDistToAnchorSq(getX(), getZ(), anchor);
        if (bossDistSq < ANCHOR_EDGE_THRESHOLD * ANCHOR_EDGE_THRESHOLD) {
            return false;
        }
        LivingEntity target = getTarget();
        if (target == null) {
            return true;
        }
        double targetDistSq = horizDistToAnchorSq(target.getX(), target.getZ(), anchor);
        return targetDistSq > bossDistSq;
    }

    @Override
    protected void clampToAnchorStep(ServerLevel level) {
        BlockPos anchor = resolveHearthAnchor(level);
        double cx = anchor.getX() + 0.5;
        double cz = anchor.getZ() + 0.5;
        double dx = getX() - cx;
        double dz = getZ() - cz;
        double dist = Math.hypot(dx, dz);
        if (dist > ANCHOR_LEASH_RADIUS && dist > 1.0e-4) {
            // Soft radial velocity containment instead of hard setPos() teleporting
            double nx = dx / dist;
            double nz = dz / dist;
            Vec3 vel = getDeltaMovement();
            double radialOut = vel.x * nx + vel.z * nz;
            double vx = vel.x;
            double vz = vel.z;
            if (radialOut > 0.0) {
                vx -= nx * radialOut;
                vz -= nz * radialOut;
            }
            double pullIn = Mth.clamp((dist - ANCHOR_LEASH_RADIUS) * 0.14, 0.04, 0.22);
            vx -= nx * pullIn;
            vz -= nz * pullIn;
            setDeltaMovement(vx, vel.y, vz);
            this.needsSync = true;
            getNavigation().stop();
        }
    }

    @Override
    protected double computePursuitSpeedScale() {
        double baseSpeed = super.computePursuitSpeedScale();
        if (isExhaustedVigil()) {
            return baseSpeed * 0.80;
        }
        return baseSpeed;
    }

    @Override
    protected double computeStrafeSpeedScale(boolean strafe) {
        if (isExhaustedVigil()) {
            return (strafe ? 0.105 : 0.125) * 0.80;
        }
        return super.computeStrafeSpeedScale(strafe);
    }

    @Override
    protected int extraCleaverRecoveryTicks(boolean overheadSlam) {
        if (overheadSlam) {
            // 24 base + 4 (or 6 when exhausted) = 28..30 ticks of ground-embedded cleaver wrenching!
            return isExhaustedVigil() ? 6 : 4;
        }
        return isExhaustedVigil() ? 8 : 2;
    }

    @Override
    protected int extraCooldownMaskFlags() {
        int mask = 0;
        if (isAtAnchorEdge()) {
            mask |= SecretFireBridge.BOSS_CD_FLAG_ANCHOR_EDGE;
        }
        if (isExhaustedVigil()) {
            mask |= SecretFireBridge.BOSS_CD_FLAG_EXHAUSTED;
        }
        return mask;
    }

    @Override
    protected void onAttackRecoveryTick(ServerLevel level, int animState, int recoveryElapsedTicks) {
        if (isExhaustedVigil() && recoveryElapsedTicks == 7) {
            playBossSound(SecretFireSounds.HEAVY_BOOT_IMPACT, 0.70f, 0.72f);
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                    BossHitboxGeometry.snapVoxel16(getX()),
                    BossHitboxGeometry.snapVoxel16(getY() + 0.35),
                    BossHitboxGeometry.snapVoxel16(getZ()),
                    4, 0.22, 0.10, 0.22, 0.03
            );
        }
    }

    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putBoolean("DormantVigil", isDormantVigil());
        output.putBoolean("PetrifiedMonument", isPetrifiedMonument());
        output.putBoolean("EmberClaimed", isEmberClaimed());
        output.putBoolean("SentinelWarning", isSentinelWarning());
        output.putBoolean("ExhaustedVigil", isExhaustedVigil());
        output.putBoolean("WarningSlamDone", this.warningSlamDone);
        output.putBoolean("RecognitionEvaluated", this.recognitionEvaluated);
        output.putInt("PetrifiedTicks", this.petrifiedTicks);
        output.putInt("BrokenPillarTethers", this.brokenPillarTethers);
        output.putInt("BrokenPillarMask", this.brokenPillarMask);
        output.putBoolean("WatchmanLootDropped", this.watchmanLootDropped);
        if (this.hearthAnchorPos != null) {
            output.putInt("HearthX", this.hearthAnchorPos.getX());
            output.putInt("HearthY", this.hearthAnchorPos.getY());
            output.putInt("HearthZ", this.hearthAnchorPos.getZ());
        }
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        boolean savedDormant = input.getBooleanOr("DormantVigil", false);
        boolean savedPetrified = input.getBooleanOr("PetrifiedMonument", false);
        boolean savedClaimed = input.getBooleanOr("EmberClaimed", false);
        boolean savedWarning = input.getBooleanOr("SentinelWarning", false);
        boolean savedExhausted = input.getBooleanOr("ExhaustedVigil", false);
        this.warningSlamDone = input.getBooleanOr("WarningSlamDone", false);
        this.recognitionEvaluated = input.getBooleanOr("RecognitionEvaluated", !savedDormant);
        this.petrifiedTicks = input.getIntOr("PetrifiedTicks", savedPetrified ? 40 : 0);
        setBrokenPillarTethers(input.getIntOr("BrokenPillarTethers", 0));
        this.brokenPillarMask = input.getIntOr("BrokenPillarMask", 0);
        this.watchmanLootDropped = input.getBooleanOr("WatchmanLootDropped", savedPetrified);
        this.exhaustionTriggered = savedExhausted;
        int hx = input.getIntOr("HearthX", Integer.MIN_VALUE);
        if (hx != Integer.MIN_VALUE) {
            this.hearthAnchorPos = new BlockPos(hx, input.getIntOr("HearthY", 68), input.getIntOr("HearthZ", 0));
        }
        setDormantVigil(savedDormant);
        setPetrifiedMonument(savedPetrified);
        setEmberClaimed(savedClaimed);
        setSentinelWarning(savedWarning);
        setExhaustedVigil(savedExhausted);
        setRecognitionStruggle(false);
        setRecognitionArmorLocked(false);
        this.awakening = false;
        this.awakeningForCombat = false;
        this.warningSlamActive = false;
        this.awakenTicks = 0;
        this.recognitionTicks = 0;
        this.returningHome = false;
        this.introDone = true;
        if (!hasCustomName()) {
            this.bossEvent.setName(Component.translatable("entity.secretfire.first_watchman"));
        }
        if (savedPetrified) {
            this.bossEvent.setVisible(false);
            setAnimState(ANIM_PETRIFIED_MONUMENT);
            setSyncedCoreCharge(savedClaimed ? 0 : 85);
            setSyncedPostureShards(0);
        } else if (savedDormant) {
            this.bossEvent.setVisible(false);
            setAnimState(ANIM_DORMANT_KNEEL);
            setSyncedCoreCharge(0);
        } else if (savedWarning) {
            this.bossEvent.setVisible(false);
            setAnimState(ANIM_IDLE);
            setSyncedCoreCharge(26);
        } else {
            this.bossEvent.setVisible(true);
            if (savedExhausted) {
                this.bossEvent.setColor(BossEvent.BossBarColor.WHITE);
                setSyncedPostureShards(0);
            }
            int curAnim = getAnimState();
            if (curAnim == ANIM_DORMANT_KNEEL || curAnim == ANIM_AWAKEN_RISE || curAnim == ANIM_INTRO) {
                setAnimState(ANIM_IDLE);
            }
        }
    }

    @Override
    protected BlockPos resolveLockdownAnchorPos(ServerLevel level) {
        return resolveHearthAnchor(level);
    }

    private BlockPos resolveHearthAnchor(ServerLevel level) {
        if (this.hearthAnchorPos != null) {
            return this.hearthAnchorPos;
        }
        DeadEarthSavedData saved = DeadEarthSavedData.get(level);
        BlockPos pos = saved.isMainHearthBuilt() ? saved.getMainHearthPos() : new BlockPos(0, Mth.floor(getY()) + 1, 0);
        this.hearthAnchorPos = pos.immutable();
        return this.hearthAnchorPos;
    }

    private static double horizDistToAnchorSq(double x, double z, BlockPos anchor) {
        double dx = x - (anchor.getX() + 0.5);
        double dz = z - (anchor.getZ() + 0.5);
        return dx * dx + dz * dz;
    }

    private ServerPlayer findNearestEligiblePlayerNearAnchor(ServerLevel level, BlockPos anchor, double radius) {
        double rSq = radius * radius;
        ServerPlayer closest = null;
        double closestSq = rSq;
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isCreative() || sp.isSpectator()) {
                continue;
            }
            double dSq = horizDistToAnchorSq(sp.getX(), sp.getZ(), anchor);
            if (dSq <= closestSq) {
                closestSq = dSq;
                closest = sp;
            }
        }
        return closest;
    }

    public static boolean isNearPetrifiedWatchman(ServerLevel level, Vec3 pos, double radius) {
        if (level == null || pos == null) {
            return false;
        }
        AABB box = AABB.ofSize(pos, radius * 2.0, radius * 2.0, radius * 2.0);
        double rSq = radius * radius;
        for (FirstWatchmanEntity w : level.getEntitiesOfClass(FirstWatchmanEntity.class, box)) {
            if (w.isPetrifiedMonument() && w.position().distanceToSqr(pos) <= rSq) {
                return true;
            }
        }
        return false;
    }

    private int magneticPinTicks = 0;

    public void applyMagneticPin(int ticks) {
        if (ticks <= 0) return;
        this.magneticPinTicks = Math.max(this.magneticPinTicks, ticks);
        this.bb.staggerTicks = Math.max(this.bb.staggerTicks, ticks);
        if (level() instanceof ServerLevel sl) {
            sl.playSound(null, getX(), getY() + 1.0, getZ(),
                    net.minecraft.sounds.SoundEvents.ANVIL_LAND, SoundSource.HOSTILE, 0.95f, 0.68f);
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    getX(), getY() + 1.2, getZ(), 18, 0.75, 0.6, 0.75, 0.08);
            for (int i = 0; i < 16; i++) {
                double ang = (i / 16.0) * Math.PI * 2.0;
                sl.sendParticles(
                        net.minecraft.core.particles.ColorParticleOption.create(
                                com.secretfire.particle.SecretFireParticles.GLOW_ORB, 0x4CE4FF),
                        getX() + Math.cos(ang) * 1.1, getY() + 0.35, getZ() + Math.sin(ang) * 1.1,
                        0, Math.cos(ang) * 0.32, 0.02, Math.sin(ang) * 0.32, 1.0
                );
            }
            com.secretfire.network.BossCombatFxPayload fx = new com.secretfire.network.BossCombatFxPayload(
                    getX(), getY() + 0.8, getZ(),
                    com.secretfire.network.BossCombatFxPayload.EVENT_STAGGER_BREAK,
                    0.65f,
                    0
            );
            for (ServerPlayer sp : sl.players()) {
                if (sp.distanceToSqr(this) <= 28.0 * 28.0) {
                    ServerPlayNetworking.send(sp, fx);
                }
            }
        }
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        if (isPetrifiedMonument()) {
            BossRootMotionController.pinHorizontalMotion(this);
            this.bossEvent.setProgress(0.0f);
            this.bossEvent.setVisible(false);
            if (getAnimState() != ANIM_PETRIFIED_MONUMENT) {
                setAnimState(ANIM_PETRIFIED_MONUMENT);
            }
            this.petrifiedTicks = Math.min(1000, this.petrifiedTicks + 1);
            boolean claimed = isEmberClaimed();
            setSyncedCoreCharge(claimed ? 0 : 85);

            // 2.5-second (50-tick) kneeling & petrifying monument transition:
            if (this.petrifiedTicks == 18 && !claimed) {
                String finalWhisper = "subtitle.secretfire.boss.watchman_final";
                try {
                    String fetched = SecretFireBridge.getWatchmanFinalWhisper();
                    if (fetched != null && !fetched.isBlank()) {
                        finalWhisper = fetched;
                    }
                } catch (UnsatisfiedLinkError ignored) {
                }
                if (!SecretFireBridge.isWatchmanUnlockedViaTethers()) {
                    for (ServerPlayer sp : level.players()) {
                        if (sp.distanceToSqr(this) <= 32.0 * 32.0) {
                            ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(
                                    finalWhisper,
                                    14, 100, 28, false
                            ));
                        }
                    }
                }
            }
            if (this.petrifiedTicks == 34 && !claimed) {
                level.playSound(null, getX(), getY() + 1.1, getZ(),
                        SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                        SecretFireSounds.varyVolume(random, 0.34f), SecretFireSounds.varyPitch(random, 0.68f));
            }

            if (!claimed) {
                if (tickCount % 16 == 0) {
                    level.sendParticles(
                            ParticleTypes.SNOWFLAKE,
                            BossHitboxGeometry.snapVoxel16(getX()),
                            BossHitboxGeometry.snapVoxel16(getY() + 1.15),
                            BossHitboxGeometry.snapVoxel16(getZ()),
                            2, 0.16, 0.14, 0.16, 0.006
                    );
                }
                if (this.petrifiedTicks >= 20 && tickCount % 10 == 0) {
                    long now = level.getGameTime();
                    for (ServerPlayer sp : level.players()) {
                        double dSq = sp.distanceToSqr(this);
                        if (dSq <= 6.0 * 6.0) {
                            long lastPrompt = proximityPromptCooldowns.getOrDefault(sp.getUUID(), -200L);
                            if (now - lastPrompt >= 100L) {
                                proximityPromptCooldowns.put(sp.getUUID(), now);
                                sp.sendSystemMessage(
                                        com.secretfire.text.Tx.c("⟦secretfire.world.t034⟧"),
                                        true
                                );
                            }
                        } else if (dSq > 8.5 * 8.5) {
                            proximityPromptCooldowns.remove(sp.getUUID());
                        }
                    }
                }
            }
            return;
        }

        if (isRecognitionStruggle()) {
            runRecognitionStruggle(level);
            return;
        }

        if (magneticPinTicks > 0) {
            magneticPinTicks--;
            BossRootMotionController.pinHorizontalMotion(this);
            if ((tickCount & 3) == 0) {
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                        getX(), getY() + 1.1, getZ(), 6, 0.65, 0.55, 0.65, 0.05);
            }
            return;
        }

        if (isDormantVigil()) {
            BossRootMotionController.pinHorizontalMotion(this);
            if (getAnimState() != ANIM_DORMANT_KNEEL) {
                setAnimState(ANIM_DORMANT_KNEEL);
                setSyncedCoreCharge(0);
            }
            if (tickCount % 6 == 0) {
                BlockPos anchor = resolveHearthAnchor(level);
                if (!this.recognitionEvaluated) {
                    ServerPlayer envoy = findNearestEligiblePlayerNearAnchor(level, anchor, ARENA_AWAKEN_RADIUS);
                    if (envoy == null) {
                        Player nearBoss = level.getNearestPlayer(this, ARENA_AWAKEN_RADIUS);
                        if (nearBoss instanceof ServerPlayer sp && !sp.isSpectator() && !sp.isCreative() && sp.isAlive()) {
                            envoy = sp;
                        }
                    }
                    if (envoy != null) {
                        this.recognitionEvaluated = true;
                        if (isArmedThreat(envoy)) {
                            beginWatchmanAwakening(level, envoy, true);
                        } else {
                            beginRecognitionStruggle(level, envoy);
                        }
                    }
                } else {
                    ServerPlayer trespasser = findNearestEligiblePlayerNearAnchor(level, anchor, INNER_TRESPASS_RADIUS);
                    if (trespasser == null) {
                        Player crowd = level.getNearestPlayer(this, 3.5);
                        if (crowd instanceof ServerPlayer sp && !sp.isSpectator() && !sp.isCreative() && sp.isAlive()) {
                            trespasser = sp;
                        }
                    }
                    if (trespasser != null) {
                        beginWatchmanAwakening(level, trespasser, true);
                    } else {
                        ServerPlayer outerVisitor = findNearestEligiblePlayerNearAnchor(level, anchor, OUTER_VIGIL_RADIUS);
                        if (outerVisitor != null) {
                            beginWatchmanAwakening(level, outerVisitor, false);
                        }
                    }
                }
            }
            return;
        }

        if (awakening) {
            awakenTicks++;
            BossRootMotionController.pinHorizontalMotion(this);
            int targetCharge = awakeningForCombat ? 88 : 30;
            int charge = Mth.clamp((awakenTicks * targetCharge) / AWAKEN_RISE_TICKS, 8, targetCharge);
            setSyncedCoreCharge(charge);
            if ((awakenTicks & 1) == 0 && awakenTicks <= 34) {
                level.sendParticles(
                        ParticleTypes.ELECTRIC_SPARK,
                        getX(), getY() + 1.35, getZ(),
                        3, 0.42, 0.35, 0.42, 0.05
                );
                // Expanding heat wave pulse ring as Watchman rises and draws weapon
                double waveR = 1.4 + (awakenTicks / 35.0) * 4.2;
                for (int i = 0; i < 6; i++) {
                    double ang = (awakenTicks * 0.28) + i * (Math.PI / 3.0);
                    level.sendParticles(
                            ParticleTypes.FLAME,
                            getX() + Math.cos(ang) * waveR,
                            getY() + 0.35,
                            getZ() + Math.sin(ang) * waveR,
                            1, 0.06, 0.08, 0.06, 0.02
                    );
                }
            }
            if (awakenTicks == 14) {
                level.playSound(null, getX(), getY() + 1.2, getZ(),
                        SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                        SecretFireSounds.varyVolume(random, 0.72f), SecretFireSounds.varyPitch(random, 0.74f));
                level.sendParticles(
                        new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BLACKSTONE.defaultBlockState()),
                        getX(), getY() + 0.9, getZ(),
                        14, 0.5, 0.4, 0.5, 0.08
                );
            }
            if (awakenTicks >= AWAKEN_RISE_TICKS) {
                awakening = false;
                if (awakeningForCombat) {
                    beginCombatDefense(level, getTarget());
                } else {
                    enterSentinelWarningState(level);
                }
            }
            return;
        }

        if (isSentinelWarning()) {
            runSentinelWarningState(level);
            return;
        }

        if (this.returningHome) {
            runReturnToHearthPost(level);
            return;
        }

        // Check Ana Ocak exhaustion below 22% HP (replaces artificial late-fight rage)
        if (isAlive() && getMaxHealth() > 0.0f && (getHealth() / getMaxHealth()) <= EXHAUSTED_HP_THRESHOLD) {
            if (!this.exhaustionTriggered) {
                enterExhaustionState(level);
            }
        }

        // Exhaustion Phase (< 22% HP): dragging the heavy cleaver along the basalt floor leaves a continuous trail of sparks & stone dust!
        if (isExhaustedVigil() && isAlive()
                && (getAnimState() == ANIM_WALK || getDeltaMovement().horizontalDistanceSqr() > 0.0002)) {
            BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
            double fx = bb.scratchBasis6[0];
            double fz = bb.scratchBasis6[1];
            double rx = bb.scratchBasis6[4];
            double rz = bb.scratchBasis6[5];
            double dragX = getX() - fx * 0.92 + rx * 0.68;
            double dragY = getY() + 0.08;
            double dragZ = getZ() - fz * 0.92 + rz * 0.68;
            if ((tickCount & 1) == 0) {
                level.sendParticles(
                        ParticleTypes.ELECTRIC_SPARK,
                        dragX, dragY + 0.04, dragZ,
                        4, 0.14, 0.06, 0.14, 0.06
                );
                level.sendParticles(
                        new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                        dragX, dragY, dragZ,
                        4, 0.18, 0.05, 0.18, 0.04
                );
                level.sendParticles(
                        ParticleTypes.SNOWFLAKE,
                        dragX, dragY + 0.08, dragZ,
                        2, 0.16, 0.06, 0.16, 0.012
                );
                level.sendParticles(
                        ParticleTypes.WHITE_ASH,
                        dragX, dragY + 0.08, dragZ,
                        2, 0.16, 0.06, 0.16, 0.015
                );
            }
            if (tickCount % 16 == 0) {
                level.playSound(null, dragX, dragY, dragZ,
                        SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                        SecretFireSounds.varyVolume(random, 0.44f), SecretFireSounds.varyPitch(random, 0.72f));
            }
        }

        // Arena Abandon Check: never chase fleeing players forever away from Ana Ocak
        BlockPos anchor = resolveHearthAnchor(level);
        ServerPlayer nearbyPlayer = findNearestEligiblePlayerNearAnchor(level, anchor, COMBAT_ABANDON_RADIUS);
        if (nearbyPlayer == null) {
            MobMotionState.resetIfTargetInvalidOrNull(this, true);
            combatAbandonTicks++;
            if (combatAbandonTicks >= 160 && getAnimState() == ANIM_IDLE) {
                beginReturnToHearthPost();
                return;
            }
        } else {
            combatAbandonTicks = 0;
        }

        if (getTarget() instanceof Player tp && (tp.isCreative() || tp.isSpectator())) {
            MobMotionState.resetIfTargetInvalidOrNull(this, true);
        }

        super.customServerAiStep(level);
    }

    private static boolean isArmedThreat(ServerPlayer player) {
        if (player == null) {
            return true;
        }
        return isWeaponStack(player.getMainHandItem()) || isWeaponStack(player.getOffhandItem());
    }

    private static boolean isWeaponStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (stack.getItem() instanceof EmberLanternItem
                || stack.is(SecretFireItems.EMBER_CODEX)
                || stack.is(SecretFireItems.EMBER_COMPASS)) {
            return false;
        }
        if (stack.is(ItemTags.SWORDS)
                || stack.is(ItemTags.AXES)
                || stack.getItem() instanceof StarIronSwordItem
                || stack.getItem() instanceof CinderGreatswordItem
                || stack.getItem() instanceof ProjectileWeaponItem
                || stack.getItem() instanceof TridentItem
                || stack.getItem() instanceof MaceItem) {
            return true;
        }
        return stack.has(DataComponents.WEAPON)
                && !stack.is(ItemTags.PICKAXES)
                && !stack.is(ItemTags.SHOVELS)
                && !stack.is(ItemTags.HOES);
    }

    private void beginRecognitionStruggle(ServerLevel level, ServerPlayer envoy) {
        setDormantVigil(false);
        setSentinelWarning(false);
        setRecognitionStruggle(true);
        setRecognitionArmorLocked(false);
        this.awakening = false;
        this.awakeningForCombat = false;
        this.returningHome = false;
        this.recognitionTicks = 0;
        if (envoy != null) {
            setTarget(envoy);
        }
        this.bossEvent.setVisible(false);
        boolean protectorVow = envoy != null
                && "protector".equals(SecretFireBridge.getCosmicVow(envoy.getUUID().toString()));
        int totalTicks = protectorVow
                ? (BASE_RECOGNITION_SCENE_TICKS + PROTECTOR_RECOGNITION_BONUS_TICKS)
                : BASE_RECOGNITION_SCENE_TICKS;
        setSyncedActionDuration(totalTicks);
        setSyncedCoreCharge(36);
        setAnimState(ANIM_HESITATE_RECOGNITION);

        level.playSound(null, getX(), getY() + 0.8, getZ(),
                SecretFireSounds.BOSS_STEP, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.58f), SecretFireSounds.varyPitch(random, 0.78f));
        level.playSound(null, getX(), getY() + 1.4, getZ(),
                SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.54f), SecretFireSounds.varyPitch(random, 0.72f));
    }

    private void runRecognitionStruggle(ServerLevel level) {
        BossRootMotionController.pinHorizontalMotion(this);
        this.bossEvent.setVisible(false);
        this.recognitionTicks++;

        LivingEntity target = getTarget();
        boolean protectorVow = target instanceof ServerPlayer sp
                && "protector".equals(SecretFireBridge.getCosmicVow(sp.getUUID().toString()));
        int totalTicks = protectorVow
                ? (BASE_RECOGNITION_SCENE_TICKS + PROTECTOR_RECOGNITION_BONUS_TICKS)
                : BASE_RECOGNITION_SCENE_TICKS;
        int lockTick = protectorVow ? 115 : 75;

        if (target != null && target.isAlive() && this.recognitionTicks < lockTick) {
            faceTargetClamped(target.getX(), target.getZ(), 1.6f, 3.2f);
        }

        if (this.recognitionTicks == 18) {
            setSyncedCoreCharge(56);
            level.playSound(null, getX(), getY() + 1.6, getZ(),
                    SecretFireSounds.INDUCTION_HUM, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.48f), SecretFireSounds.varyPitch(random, 0.88f));
            level.playSound(null, getX(), getY() + 1.4, getZ(),
                    SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.52f), SecretFireSounds.varyPitch(random, 0.76f));
            level.sendParticles(
                    ParticleTypes.SNOWFLAKE,
                    BossHitboxGeometry.snapVoxel16(getX()),
                    BossHitboxGeometry.snapVoxel16(getY() + 1.65),
                    BossHitboxGeometry.snapVoxel16(getZ()),
                    5, 0.22, 0.22, 0.22, 0.010
            );
            level.sendParticles(
                    ParticleTypes.WHITE_ASH,
                    BossHitboxGeometry.snapVoxel16(getX()),
                    BossHitboxGeometry.snapVoxel16(getY() + 1.65),
                    BossHitboxGeometry.snapVoxel16(getZ()),
                    4, 0.20, 0.20, 0.20, 0.010
            );
            WhisperSubtitlePayload whisper1 = new WhisperSubtitlePayload(
                    com.secretfire.text.Tx.m("subtitle.secretfire.boss.watchman_heat_of_blue_world"),
                    10, 48, 14, false
            );
            for (ServerPlayer sp : level.players()) {
                if (sp.distanceToSqr(this) <= 26.0 * 26.0) {
                    ServerPlayNetworking.send(sp, whisper1);
                }
            }
        } else if (this.recognitionTicks == 46) {
            level.playSound(null, getX(), getY() + 1.4, getZ(),
                    SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.56f), SecretFireSounds.varyPitch(random, 0.70f));
        } else if (this.recognitionTicks == lockTick) {
            setRecognitionArmorLocked(true);
            setSyncedCoreCharge(92);
            triggerShardShudder();
            level.playSound(null, getX(), getY() + 1.6, getZ(),
                    SecretFireSounds.INDUCTION_HUM, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.62f), SecretFireSounds.varyPitch(random, 0.72f));
            level.playSound(null, getX(), getY() + 1.5, getZ(),
                    SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.76f), SecretFireSounds.varyPitch(random, 0.68f));
            level.playSound(null, getX(), getY() + 1.2, getZ(),
                    SecretFireSounds.BOSS_STEP, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.68f), SecretFireSounds.varyPitch(random, 0.74f));
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, Blocks.POLISHED_BLACKSTONE.defaultBlockState()),
                    BossHitboxGeometry.snapVoxel16(getX()),
                    BossHitboxGeometry.snapVoxel16(getY() + 1.9),
                    BossHitboxGeometry.snapVoxel16(getZ()),
                    16, 0.45, 0.35, 0.45, 0.07
            );
            WhisperSubtitlePayload whisper2 = new WhisperSubtitlePayload(
                    com.secretfire.text.Tx.m("subtitle.secretfire.boss.watchman_armor_wont_stop"),
                    6, 62, 20, false
            );
            for (ServerPlayer sp : level.players()) {
                if (sp.distanceToSqr(this) <= 26.0 * 26.0) {
                    ServerPlayNetworking.send(sp, whisper2);
                }
            }
        }

        if (this.recognitionTicks > lockTick && (this.recognitionTicks & 1) == 0) {
            // Autonomous armor lock overriding hesitation: right shoulder & forearm violently shudder and spray sparks!
            BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
            double armX = getX() + bb.scratchBasis6[0] * 0.45 + bb.scratchBasis6[4] * 0.65;
            double armY = getY() + 1.65;
            double armZ = getZ() + bb.scratchBasis6[1] * 0.45 + bb.scratchBasis6[5] * 0.65;
            level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    armX, armY, armZ,
                    5, 0.18, 0.22, 0.18, 0.08
            );
        }

        if (this.recognitionTicks >= totalTicks) {
            setRecognitionStruggle(false);
            setRecognitionArmorLocked(false);
            try {
                SecretFireBridge.setWitnessedWatchmanHesitation(true);
            } catch (UnsatisfiedLinkError ignored) {
            }
            SecretFireMod.saveMemoryNow();
            beginCombatDefense(level, getTarget());
        }
    }

    public void beginWatchmanAwakening(ServerLevel level, LivingEntity visitor, boolean forCombat) {
        setDormantVigil(false);
        this.awakening = true;
        this.awakeningForCombat = forCombat;
        this.awakenTicks = 0;
        this.returningHome = false;
        this.warningSlamActive = false;
        this.warningSlamTicks = 0;
        if (visitor != null) {
            setTarget(visitor);
        }
        setSyncedActionDuration(AWAKEN_RISE_TICKS);
        setSyncedCoreCharge(forCombat ? 25 : 14);
        setAnimState(ANIM_AWAKEN_RISE);

        level.playSound(null, getX(), getY() + 1.5, getZ(),
                SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, forCombat ? 0.78f : 0.62f),
                SecretFireSounds.varyPitch(random, forCombat ? 0.74f : 0.68f));
        if (forCombat) {
            level.playSound(null, getX(), getY() + 1.5, getZ(),
                    SecretFireSounds.INDUCTION_HUM, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.58f), SecretFireSounds.varyPitch(random, 0.78f));
        }
        level.playSound(null, getX(), getY() + 0.8, getZ(),
                SecretFireSounds.BOSS_STEP, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.70f), SecretFireSounds.varyPitch(random, 0.72f));
    }

    private void enterSentinelWarningState(ServerLevel level) {
        setSentinelWarning(true);
        this.bossEvent.setVisible(false);
        this.warningAwayTicks = 0;
        setSyncedCoreCharge(26);
        if (!this.warningSlamDone) {
            this.warningSlamActive = true;
            this.warningSlamTicks = 0;
            setSyncedActionDuration(44);
            setAnimState(ANIM_OBSIDIAN_SLAM);
        } else {
            setAnimState(ANIM_IDLE);
        }
    }

    private void runSentinelWarningState(ServerLevel level) {
        BossRootMotionController.pinHorizontalMotion(this);
        this.bossEvent.setVisible(false);
        setSyncedCoreCharge(24);
        BlockPos anchor = resolveHearthAnchor(level);

        // Slow head & upper-torso tracking in the outer ring with authentic turn-in-place stepping
        ServerPlayer visitor = findNearestEligiblePlayerNearAnchor(level, anchor, OUTER_VIGIL_RADIUS + 2.0);
        float warningYawErr = 0.0f;
        if (visitor != null) {
            double dx = visitor.getX() - getX();
            double dz = visitor.getZ() - getZ();
            if (dx * dx + dz * dz > 1.0e-4) {
                float desiredYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
                warningYawErr = Mth.wrapDegrees(desiredYaw - getYRot());
            }
            faceTargetClamped(visitor.getX(), visitor.getZ(), 2.2f, 4.2f);
            warningAwayTicks = 0;
        } else {
            warningAwayTicks++;
        }

        // Single non-damaging warning slam embedding the cleaver into the basalt arena floor
        if (this.warningSlamActive) {
            this.warningSlamTicks++;
            BossHitboxGeometry.computeHorizontalBasis(getYRot(), bb.scratchBasis6);
            double sx = BossHitboxGeometry.snapVoxel16(getX() + bb.scratchBasis6[0] * 1.95);
            double sz = BossHitboxGeometry.snapVoxel16(getZ() + bb.scratchBasis6[1] * 1.95);
            if (this.warningSlamTicks == 16) {
                this.warningSlamDone = true;
                level.playSound(null, getX(), getY() + 0.8, getZ(),
                        SecretFireSounds.BOSS_SLAM, SoundSource.HOSTILE,
                        SecretFireSounds.varyVolume(random, 0.78f), SecretFireSounds.varyPitch(random, 0.80f));
                level.playSound(null, getX(), getY() + 1.3, getZ(),
                        SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                        SecretFireSounds.varyVolume(random, 0.64f), SecretFireSounds.varyPitch(random, 0.74f));
                triggerBossHitstop(level, 3, sx, getY() + 0.22, sz);
                level.sendParticles(
                        new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                        sx, getY() + 0.25, sz,
                        18, 0.45, 0.15, 0.45, 0.08
                );
                broadcastCombatFx(level, sx, getY(), sz, BossCombatFxPayload.EVENT_OVERHEAD_SLAM, 0.42f, Block.getId(Blocks.BASALT.defaultBlockState()));
                for (ServerPlayer sp : level.players()) {
                    if (sp.distanceToSqr(this) <= 26.0 * 26.0) {
                        ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(
                                com.secretfire.text.Tx.m("subtitle.secretfire.boss.watchman_warning_slam"),
                                10, 82, 22, false
                        ));
                    }
                }
            } else if (this.warningSlamTicks > 16 && this.warningSlamTicks <= 38 && (this.warningSlamTicks % 3 == 0)) {
                level.sendParticles(
                        ParticleTypes.ELECTRIC_SPARK,
                        sx, getY() + 0.20, sz,
                        4, 0.16, 0.12, 0.16, 0.05
                );
            }
            if (this.warningSlamTicks >= 44) {
                this.warningSlamActive = false;
                setAnimState(ANIM_IDLE);
            }
        } else {
            if (getAnimState() != ANIM_IDLE) {
                setAnimState(ANIM_IDLE);
            }
            if (Math.abs(warningYawErr) >= 12.0f) {
                int turnLoco = warningYawErr < 0.0f ? LOCO_TURN_LEFT : LOCO_TURN_RIGHT;
                updateServerLocomotionState(turnLoco, false);
                BossRootMotionController.applyTurnInPlaceCadence(this, level, rootMotionState, Math.min(2.2f, Math.abs(warningYawErr)));
            } else {
                updateServerLocomotionState(LOCO_IDLE, false);
            }
        }

        if (level.getGameTime() <= this.peacefulAccidentExpireTick) {
            return;
        }
        // Transition to combat ONLY if player crosses <= 9.5 blocks of Ana Ocak or crowds within 3.5m
        ServerPlayer trespasser = findNearestEligiblePlayerNearAnchor(level, anchor, INNER_TRESPASS_RADIUS);
        if (trespasser == null) {
            Player crowd = level.getNearestPlayer(this, 3.5);
            if (crowd instanceof ServerPlayer sp && !sp.isSpectator() && !sp.isCreative() && sp.isAlive()) {
                trespasser = sp;
            }
        }
        if (trespasser != null) {
            beginCombatDefense(level, trespasser);
            return;
        }

        // Retreat back into dormant vigil if visitor steps out of the arena ring calmly
        if (!this.warningSlamActive && this.warningAwayTicks >= 80) {
            setSentinelWarning(false);
            setDormantVigil(true);
            setTarget(null);
            setSyncedCoreCharge(0);
            setAnimState(ANIM_DORMANT_KNEEL);
        }
    }

    private void beginCombatDefense(ServerLevel level, LivingEntity trespasser) {
        setDormantVigil(false);
        setSentinelWarning(false);
        this.awakening = false;
        this.awakeningForCombat = false;
        this.warningSlamActive = false;
        this.returningHome = false;
        this.combatAbandonTicks = 0;
        if (!this.watchmanCoopScaled) {
            this.watchmanCoopScaled = true;
            com.secretfire.world.CoopProgressHandler.applyDynamicBossScaling(this, level, position());
            com.secretfire.world.CoopProgressHandler.recordNearbyParticipants(this.coopParticipants, level, position(), 48.0);
        }
        if (trespasser != null) {
            setTarget(trespasser);
        }
        this.bossEvent.setVisible(true);
        setSyncedCoreCharge(68);
        setAnimState(ANIM_IDLE);

        // Engage visible arena monolith tether protocol so unarmed envoys see the external lock
        setTetherAnchorPos(resolveHearthAnchor(level));
        if (!isLockdownProtocolActive()) {
            bb.posture = Math.min(bb.posture, EmberKnightBlackboard.MAX_POSTURE * 0.45f);
            setSyncedPostureShards(bb.computeShardCount());
            setLockdownProtocolActive(true);
            bb.lockdownIntegrity = 100.0f;
        }

        level.playSound(null, getX(), getY() + 1.5, getZ(),
                SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.76f), SecretFireSounds.varyPitch(random, 0.74f));
        level.playSound(null, getX(), getY() + 1.4, getZ(),
                SecretFireSounds.INDUCTION_HUM, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.56f), SecretFireSounds.varyPitch(random, 0.82f));
    }

    public boolean tryBreakArenaMonolithTether(ServerLevel level, BlockPos brokenPos, ServerPlayer breaker) {
        return tryBreakArenaMonolithTether(level, brokenPos, null, breaker);
    }

    /**
     * Allows breaking arena monolith blocks around Ana Ocak to snap the external armor energy tethers
     * without requiring the player to strike Watchman's body with a sword.
     */
    public boolean tryBreakArenaMonolithTether(
            ServerLevel level,
            BlockPos brokenPos,
            BlockState brokenState,
            ServerPlayer breaker
    ) {
        if (level == null || brokenPos == null || !isAlive() || isDormantVigil() || isPetrifiedMonument()) {
            return false;
        }
        if (brokenState != null && !isArenaMonolithBlock(brokenState)) {
            return false;
        }
        BlockPos anchor = resolveHearthAnchor(level);
        int pillarIndex = findArenaMonolithPillarIndex(anchor, brokenPos);
        if (pillarIndex < 0) {
            return false;
        }
        int pillarBit = 1 << pillarIndex;
        if ((this.brokenPillarMask & pillarBit) != 0) {
            return false;
        }
        this.brokenPillarMask |= pillarBit;

        setBrokenPillarTethers(this.brokenPillarTethers + 1);
        double bx = brokenPos.getX() + 0.5;
        double by = brokenPos.getY() + 0.5;
        double bz = brokenPos.getZ() + 0.5;
        double cx = getX();
        double cy = getY() + 1.45;
        double cz = getZ();

        level.playSound(null, bx, by, bz,
                SecretFireSounds.BOSS_SHIELD_BREAK, SoundSource.BLOCKS,
                SecretFireSounds.varyVolume(random, 0.78f), SecretFireSounds.varyPitch(random, 0.84f));
        level.playSound(null, cx, cy, cz,
                SecretFireSounds.INDUCTION_HUM, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.54f), SecretFireSounds.varyPitch(random, 0.72f));
        var spark = net.minecraft.core.particles.ColorParticleOption.create(
                com.secretfire.particle.SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        var ember = net.minecraft.core.particles.ColorParticleOption.create(
                com.secretfire.particle.SecretFireParticles.GLOW_ORB, 0xFFB300);
        for (int i = 0; i <= 14; i++) {
            double t = i / 14.0;
            double px = Mth.lerp(t, bx, cx);
            double py = Mth.lerp(t, by, cy) + Math.sin(t * Math.PI) * 0.45;
            double pz = Mth.lerp(t, bz, cz);
            level.sendParticles((i & 1) == 0 ? spark : ember, px, py, pz, 1, 0.04, 0.04, 0.04, 0.01);
        }

        if (this.brokenPillarTethers < TETHER_PILLARS_REQUIRED) {
            if (breaker != null) {
                breaker.sendSystemMessage(com.secretfire.text.Tx.c(
                        com.secretfire.text.Tx.m("secretfire.world.t035", this.brokenPillarTethers, TETHER_PILLARS_REQUIRED)
                ), true);
            }
            if (isLockdownProtocolActive()) {
                weakenOrSeverLockdownTether(level, 42.0f, breaker);
            }
            return true;
        }

        // All external tether locks severed -> release armor lock peacefully without lethal combat!
        setLockdownProtocolActive(false);
        bb.lockdownIntegrity = 0.0f;
        try {
            SecretFireBridge.setWatchmanUnlockedViaTethers(true);
        } catch (UnsatisfiedLinkError ignored) {
        }
        enterPetrifiedMonument(level);

        String releaseWhisper = "subtitle.secretfire.boss.watchman_release";
        try {
            String fetched = SecretFireBridge.getWatchmanFinalWhisper();
            if (fetched != null && !fetched.isBlank()) {
                releaseWhisper = fetched;
            }
        } catch (UnsatisfiedLinkError ignored) {
        }
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(this) <= 32.0 * 32.0) {
                ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(releaseWhisper, 14, 104, 28, false));
            }
        }
        return true;
    }

    private void beginReturnToHearthPost() {
        this.returningHome = true;
        this.combatAbandonTicks = 0;
        setTarget(null);
        this.bossEvent.setVisible(false);
        bb.actionTicks = 0;
        setAnimState(ANIM_WALK);
        updateServerLocomotionState(LOCO_WALK_FORWARD, false);
    }

    private void runReturnToHearthPost(ServerLevel level) {
        BlockPos anchor = resolveHearthAnchor(level);
        ServerPlayer inner = findNearestEligiblePlayerNearAnchor(level, anchor, INNER_TRESPASS_RADIUS);
        if (inner != null) {
            beginCombatDefense(level, inner);
            return;
        }
        double postX = anchor.getX() + 0.5;
        double postY = Math.max(level.getMinY() + 2, anchor.getY() - 1.0);
        double postZ = anchor.getZ() + 5.5;
        double distSq = distanceToSqr(postX, getY(), postZ);
        if (distSq <= 0.65 * 0.65) {
            this.returningHome = false;
            getNavigation().stop();
            BossRootMotionController.pinHorizontalMotion(this);
            setDormantVigil(true);
            setSentinelWarning(false);
            this.warningSlamDone = false;
            setCrouchingStance(false);
            updateServerLocomotionState(LOCO_IDLE, true);
            setSyncedCoreCharge(0);
            setAnimState(ANIM_DORMANT_KNEEL);
            return;
        }
        if (distSq <= 2.4 * 2.4) {
            float yaw = Mth.rotLerp(0.18f, getYRot(), 0.0f);
            setYRot(yaw);
            yBodyRot = yaw;
            setYHeadRot(yaw);
        }
        faceTargetClamped(postX, postZ, 3.2f, 6.0f);
        driveGroundedPursuitStep(level, postX, postY, postZ, 0.78);
    }

    private void enterExhaustionState(ServerLevel level) {
        this.exhaustionTriggered = true;
        setExhaustedVigil(true);
        bb.posture = 0.0f;
        bb.postureRegenDelayTicks = 999999;
        setSyncedPostureShards(0);
        setSyncedCoreCharge(22);
        this.bossEvent.setColor(BossEvent.BossBarColor.WHITE);
        this.bossEvent.setOverlay(BossEvent.BossBarOverlay.PROGRESS);

        level.playSound(null, getX(), getY() + 1.2, getZ(),
                SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.74f), SecretFireSounds.varyPitch(random, 0.70f));
        level.playSound(null, getX(), getY() + 0.9, getZ(),
                SecretFireSounds.BOSS_STEP, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.68f), SecretFireSounds.varyPitch(random, 0.74f));
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                BossHitboxGeometry.snapVoxel16(getX()),
                BossHitboxGeometry.snapVoxel16(getY() + 1.5),
                BossHitboxGeometry.snapVoxel16(getZ()),
                18, 0.55, 0.45, 0.55, 0.06
        );
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, Blocks.PACKED_ICE.defaultBlockState()),
                BossHitboxGeometry.snapVoxel16(getX()),
                BossHitboxGeometry.snapVoxel16(getY() + 1.65),
                BossHitboxGeometry.snapVoxel16(getZ()),
                16, 0.50, 0.42, 0.50, 0.07
        );
        level.sendParticles(
                ParticleTypes.SNOWFLAKE,
                BossHitboxGeometry.snapVoxel16(getX()),
                BossHitboxGeometry.snapVoxel16(getY() + 1.60),
                BossHitboxGeometry.snapVoxel16(getZ()),
                12, 0.45, 0.35, 0.45, 0.02
        );
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(this) <= 28.0 * 28.0) {
                ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(
                        com.secretfire.text.Tx.m("subtitle.secretfire.boss.watchman_armor_shed"),
                        8, 68, 20, false
                ));
            }
        }
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return super.hurtServer(level, source, amount);
        }
        if (isPetrifiedMonument() || awakening) {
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
        if (source.getEntity() instanceof ServerPlayer attacker
                && com.secretfire.world.CoopProgressHandler.hasNearbyTruthAndWhiteWard(
                        level, position(), com.secretfire.world.CoopProgressHandler.PEACEFUL_GUARD_RADIUS)) {
            long now = level.getGameTime();
            if (now > this.peacefulAccidentExpireTick) {
                this.peacefulAccidentExpireTick = now + com.secretfire.world.CoopProgressHandler.PEACEFUL_ACCIDENT_WINDOW_TICKS;
                setRecognitionStruggle(false);
                setDormantVigil(false);
                setSentinelWarning(true);
                setTarget(attacker);
                level.playSound(null, getX(), getY() + 1.3, getZ(),
                        SoundEvents.SHIELD_BLOCK.value(), SoundSource.HOSTILE, 0.85f, 0.78f);
                level.playSound(null, getX(), getY() + 1.4, getZ(),
                        SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                        SecretFireSounds.varyVolume(random, 0.65f), SecretFireSounds.varyPitch(random, 0.76f));
                for (ServerPlayer sp : level.players()) {
                    if (sp.distanceToSqr(this) <= 32.0 * 32.0) {
                        ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(
                                com.secretfire.text.Tx.m("subtitle.secretfire.boss.watchman_peace_retreat"),
                                6, 56, 16, false
                        ));
                    }
                }
                return false;
            }
            this.peacefulAccidentExpireTick = -100L;
        }
        if (isRecognitionStruggle()) {
            if (source.getEntity() instanceof LivingEntity attacker && attacker.isAlive()) {
                setRecognitionStruggle(false);
                setRecognitionArmorLocked(false);
                beginCombatDefense(level, attacker);
            } else {
                return false;
            }
        }
        if (isDormantVigil()) {
            this.recognitionEvaluated = true;
            if (source.getEntity() instanceof LivingEntity attacker && attacker.isAlive()) {
                beginWatchmanAwakening(level, attacker, true);
            }
            return false;
        }
        if (isSentinelWarning()) {
            LivingEntity attacker = source.getEntity() instanceof LivingEntity liv ? liv : getTarget();
            beginCombatDefense(level, attacker);
        }

        // Evaluate petrification strictly after invulnerability frames and actual damage mitigation.
        boolean hit = super.hurtServer(level, source, amount);
        if (hit && !isPetrifiedMonument() && (!isAlive() || getHealth() <= 1.0f)) {
            setHealth(2.0f);
            enterPetrifiedMonument(level);
        }
        return hit;
    }

    private static boolean isArenaMonolithBlock(BlockState state) {
        if (state == null) {
            return false;
        }
        return state.is(Blocks.BASALT)
                || state.is(Blocks.SMOOTH_BASALT)
                || state.is(Blocks.POLISHED_BASALT)
                || state.is(Blocks.BLACKSTONE)
                || state.is(Blocks.POLISHED_BLACKSTONE)
                || state.is(com.secretfire.block.SecretFireBlocks.CHISELED_CRYO_MONOLITH);
    }

    public static boolean isOnArenaMonolithPillar(BlockPos anchor, BlockPos brokenPos) {
        return findArenaMonolithPillarIndex(anchor, brokenPos) >= 0;
    }

    private static int findArenaMonolithPillarIndex(BlockPos anchor, BlockPos brokenPos) {
        if (anchor == null || brokenPos == null) {
            return -1;
        }
        return EmberKnightAiCore.findArenaMonolithPillarIndex(
                anchor.getX(), anchor.getY(), anchor.getZ(),
                brokenPos.getX(), brokenPos.getY(), brokenPos.getZ()
        );
    }

    @Override
    public void die(DamageSource source) {
        if (!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                && !level().isClientSide()
                && level() instanceof ServerLevel sl
                && !isPetrifiedMonument()) {
            setHealth(2.0f);
            enterPetrifiedMonument(sl);
            return;
        }
        super.die(source);
    }

    @Override
    protected boolean isOverloadEligible() {
        return super.isOverloadEligible()
                && !isPetrifiedMonument()
                && !isDormantVigil()
                && !isRecognitionStruggle()
                && !awakening
                && !isEmberClaimed()
                && !isExhaustedVigil();
    }

    @Override
    protected void onDissolveDeathTick(ServerLevel level, int dissolveTick) {
        if (dissolveTick == 1) {
            setDormantVigil(false);
            setPetrifiedMonument(false);
            this.awakening = false;
            this.awakenTicks = 0;

            try {
                SecretFireBridge.setWatchmanDefeated(true);
                SecretFireBridge.removeBossAiState(getId());
            } catch (UnsatisfiedLinkError ignored) {
            }
            dropWatchmanLootCoop(level);
            SecretFireMod.saveMemoryNow();
            com.secretfire.world.CoopProgressHandler.unlockMilestoneForCoop(
                    level, position(), this.coopParticipants, "first_watchman"
            );

            level.playSound(null, getX(), getY() + 1.4, getZ(),
                    SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.76f), SecretFireSounds.varyPitch(random, 0.68f));
            level.playSound(null, getX(), getY() + 0.6, getZ(),
                    SecretFireSounds.BOSS_STEP, SoundSource.HOSTILE,
                    SecretFireSounds.varyVolume(random, 0.72f), SecretFireSounds.varyPitch(random, 0.72f));
        } else if (dissolveTick == 18) {
            String finalWhisper = "subtitle.secretfire.boss.watchman_final";
            try {
                String fetched = SecretFireBridge.getWatchmanFinalWhisper();
                if (fetched != null && !fetched.isBlank()) {
                    finalWhisper = fetched;
                }
            } catch (UnsatisfiedLinkError ignored) {
            }

            for (ServerPlayer sp : level.players()) {
                if (sp.distanceToSqr(this) <= 32.0 * 32.0) {
                    ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(
                            finalWhisper,
                            14, 100, 28, false
                    ));
                }
            }
        } else if (dissolveTick == 72 && !isEmberClaimed()) {
            grantLastEmberToNearbyPlayers(level);
        }
    }

    private void grantLastEmberToNearbyPlayers(ServerLevel serverLevel) {
        if (isEmberClaimed()) {
            return;
        }
        setEmberClaimed(true);
        setSyncedCoreCharge(0);

        serverLevel.playSound(null, getX(), getY() + 1.4, getZ(),
                SecretFireSounds.EMBER_WHISPER, SoundSource.BLOCKS,
                SecretFireSounds.varyVolume(random, 0.68f), SecretFireSounds.varyPitch(random, 0.88f));
        serverLevel.playSound(null, getX(), getY() + 1.3, getZ(),
                SecretFireSounds.COSMIC_SWELL, SoundSource.BLOCKS,
                SecretFireSounds.varyVolume(random, 0.44f), SecretFireSounds.varyPitch(random, 0.82f));
        serverLevel.sendParticles(
                ParticleTypes.WHITE_ASH,
                BossHitboxGeometry.snapVoxel16(getX()),
                BossHitboxGeometry.snapVoxel16(getY() + 1.35),
                BossHitboxGeometry.snapVoxel16(getZ()),
                16, 0.28, 0.35, 0.28, 0.03
        );
        serverLevel.sendParticles(
                ParticleTypes.SNOWFLAKE,
                BossHitboxGeometry.snapVoxel16(getX()),
                BossHitboxGeometry.snapVoxel16(getY() + 1.35),
                BossHitboxGeometry.snapVoxel16(getZ()),
                10, 0.26, 0.30, 0.26, 0.02
        );

        boolean grantedToAny = false;
        for (ServerPlayer sp : serverLevel.players()) {
            if (sp.distanceToSqr(this) <= 36.0 * 36.0) {
                grantLastEmberToPlayer(serverLevel, sp);
                grantedToAny = true;
            }
        }
        if (!grantedToAny) {
            for (ServerPlayer sp : serverLevel.players()) {
                grantLastEmberToPlayer(serverLevel, sp);
            }
        }
    }

    private void grantLastEmberToPlayer(ServerLevel serverLevel, ServerPlayer sp) {
        ItemStack targetLantern = sp.getMainHandItem().getItem() instanceof EmberLanternItem
                ? sp.getMainHandItem()
                : (sp.getOffhandItem().getItem() instanceof EmberLanternItem
                        ? sp.getOffhandItem()
                        : EmberLanternItem.findHeldOrCarriedLantern(sp, false));

        if (!targetLantern.isEmpty()) {
            EmberLanternItem.setLastEmber(targetLantern, true);
            EmberLanternItem.setCharge(targetLantern, EmberLanternItem.MAX_CHARGE);
        } else {
            ItemStack grantedLantern = new ItemStack(SecretFireItems.EMBER_LANTERN);
            EmberLanternItem.setLastEmber(grantedLantern, true);
            EmberLanternItem.setCharge(grantedLantern, EmberLanternItem.MAX_CHARGE);
            if (!sp.getInventory().add(grantedLantern)) {
                spawnAtLocation(serverLevel, grantedLantern);
            }
        }
        sp.getInventory().setChanged();
        sp.sendSystemMessage(com.secretfire.text.Tx.c("⟦secretfire.world.t036⟧"), true);
    }

    private void dropWatchmanLootCoop(ServerLevel level) {
        if (this.watchmanLootDropped) {
            return;
        }
        this.watchmanLootDropped = true;
        com.secretfire.world.CoopProgressHandler.recordNearbyParticipants(this.coopParticipants, level, position(), 64.0);
        int ingots = 2 + random.nextInt(2);
        spawnAtLocation(level, new ItemStack(SecretFireItems.STAR_IRON_INGOT, ingots));
        com.secretfire.world.CoopProgressHandler.distributeCriticalDrop(
                level, position(), this.coopParticipants, new ItemStack(SecretFireItems.SEAL_EMBLEM)
        );
    }

    private void enterPetrifiedMonument(ServerLevel level) {
        setPetrifiedMonument(true);
        setDormantVigil(false);
        setLockdownProtocolActive(false);
        bb.lockdownIntegrity = 0.0f;
        this.awakening = false;
        this.awakenTicks = 0;
        this.petrifiedTicks = 0;
        setEmberClaimed(false);
        bb.staggerTicks = 0;
        bb.actionTicks = 0;
        setStrafeGuarding(false);
        setHealth(2.0f);
        clearFire();
        setTarget(null);
        BossRootMotionController.pinHorizontalMotion(this);
        this.bossEvent.setProgress(0.0f);
        this.bossEvent.setVisible(false);

        try {
            SecretFireBridge.setWatchmanDefeated(true);
            SecretFireBridge.removeBossAiState(getId());
        } catch (UnsatisfiedLinkError ignored) {
        }

        dropWatchmanLootCoop(level);

        setSyncedPostureShards(0);
        setSyncedCoreCharge(85);
        setSyncedActionDuration(50); // 2.5-second (50-tick) smooth kneeling petrified monument transition
        setAnimState(ANIM_PETRIFIED_MONUMENT);

        SecretFireMod.saveMemoryNow();
        com.secretfire.world.CoopProgressHandler.unlockMilestoneForCoop(
                level, position(), this.coopParticipants, "first_watchman"
        );
        boolean unlockedPeacefully = false;
        try {
            unlockedPeacefully = SecretFireBridge.isWatchmanUnlockedViaTethers();
        } catch (UnsatisfiedLinkError ignored) {
        }
        if (unlockedPeacefully) {
            com.secretfire.world.CoopProgressHandler.unlockMilestoneForCoop(
                    level, position(), this.coopParticipants, "watchman_monument"
            );
        }

        level.playSound(null, getX(), getY() + 1.4, getZ(),
                SecretFireSounds.CRUSTACEAN_CREAK, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.76f), SecretFireSounds.varyPitch(random, 0.68f));
        level.playSound(null, getX(), getY() + 0.6, getZ(),
                SecretFireSounds.BOSS_STEP, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(random, 0.74f), SecretFireSounds.varyPitch(random, 0.70f));
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                getX(), getY() + 0.35, getZ(),
                22, 0.65, 0.20, 0.65, 0.08
        );
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        boolean dissolving = getAnimState() == ANIM_DEATH || isDeadOrDying();
        if (!isPetrifiedMonument() && !dissolving) {
            return super.mobInteract(player, hand);
        }
        if (level().isClientSide() || !(level() instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.SUCCESS;
        }

        long now = serverLevel.getGameTime();
        if (now - this.lastClaimInteractionTick <= 4L) {
            return InteractionResult.SUCCESS;
        }

        if (isEmberClaimed()) {
            if (hand == InteractionHand.MAIN_HAND) {
                sp.sendSystemMessage(com.secretfire.text.Tx.c("⟦secretfire.world.t037⟧"), true);
            }
            return InteractionResult.SUCCESS;
        }

        this.lastClaimInteractionTick = now;
        this.petrifiedTicks = Math.max(this.petrifiedTicks, 40);
        grantLastEmberToNearbyPlayers(serverLevel);
        return InteractionResult.SUCCESS;
    }

    // Sentinel acoustics (joint creaks, stone friction, tether hum, and cleaver strike)

    @Override
    protected void playBossSound(SoundEvent sound, float volume, float pitch) {
        float v = SecretFireSounds.varyVolume(random, Math.min(0.84f, volume));
        float p = SecretFireSounds.varyPitch(random, pitch * 0.94f);
        level().playSound(null, getX(), getY() + 1.3, getZ(), sound, SoundSource.HOSTILE, v, p);
    }

    @Override
    protected void playGaitStepSound() {
        boolean running = getLocomotionState() == LOCO_RUN_FORWARD;
        float vol = SecretFireSounds.varyVolume(random, running ? 0.76f : 0.66f);
        float pitch = SecretFireSounds.varyPitch(random, running ? 0.88f : 0.80f);
        playSound(SecretFireSounds.HEAVY_BOOT_IMPACT, vol, pitch);
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        // Driven exclusively by BossRootMotionController gait heel-strike callbacks at 0 & PI.
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SecretFireSounds.BOSS_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SecretFireSounds.BOSS_DEATH;
    }

    @Override
    public float getVoicePitch() {
        return 0.82f + (random.nextFloat() - 0.5f) * 0.08f;
    }
}
