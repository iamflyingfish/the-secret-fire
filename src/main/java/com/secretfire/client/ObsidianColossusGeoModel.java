package com.secretfire.client;

import com.geckolib.constant.DataTickets;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import com.secretfire.client.particle.AshFlakeParticle;
import com.secretfire.entity.EmberKnightBossEntity;
import com.secretfire.entity.FirstWatchmanEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * GeckoLib 5.5.7 model definition for Eldur and Eski Nobetci ("obsidian_colossus").
 * Populates render-state {@link DataTicket} snapshots used by non-linear attack easing curves,
 * 2-3 tick Hit-Stop freezes, layered upper/lower body bone animation, posture shard visibility,
 * armor plate venting, and weapon trails.
 */
public class ObsidianColossusGeoModel<T extends EmberKnightBossEntity> extends GeoModel<T> {
    private static final Identifier MODEL_RESOURCE =
            Identifier.fromNamespaceAndPath("secretfire", "obsidian_colossus");
    private static final Identifier TEXTURE_RESOURCE =
            Identifier.fromNamespaceAndPath("secretfire", "textures/entity/kor_zirhi.png");
    private static final Identifier ANIMATION_RESOURCE =
            Identifier.fromNamespaceAndPath("secretfire", "obsidian_colossus");

    public static final DataTicket<Integer> ENTITY_ID =
            DataTicket.create("secretfire_colossus_entity_id", Integer.class);
    public static final DataTicket<Integer> ANIM_STATE =
            DataTicket.create("secretfire_colossus_anim_state", Integer.class);
    public static final DataTicket<Integer> ATTACK_PHASE =
            DataTicket.create("secretfire_colossus_attack_phase", Integer.class);
    public static final DataTicket<Integer> POSTURE_SHARDS =
            DataTicket.create("secretfire_colossus_posture_shards", Integer.class);
    public static final DataTicket<Float> SHARD_SHUDDER_SEC =
            DataTicket.create("secretfire_colossus_shard_shudder_sec", Float.class);
    public static final DataTicket<Float> CORE_CHARGE =
            DataTicket.create("secretfire_colossus_core_charge", Float.class);
    public static final DataTicket<Float> RAGE_RATIO =
            DataTicket.create("secretfire_colossus_rage_ratio", Float.class);
    public static final DataTicket<Float> HEAD_YAW =
            DataTicket.create("secretfire_colossus_head_yaw", Float.class);
    public static final DataTicket<Float> HEAD_PITCH =
            DataTicket.create("secretfire_colossus_head_pitch", Float.class);
    public static final DataTicket<Boolean> DORMANT_VIGIL =
            DataTicket.create("secretfire_colossus_dormant_vigil", Boolean.class);
    public static final DataTicket<Boolean> PETRIFIED =
            DataTicket.create("secretfire_colossus_petrified", Boolean.class);
    public static final DataTicket<Boolean> EMBER_CLAIMED =
            DataTicket.create("secretfire_colossus_ember_claimed", Boolean.class);
    public static final DataTicket<Boolean> EXHAUSTED =
            DataTicket.create("secretfire_colossus_exhausted", Boolean.class);
    public static final DataTicket<Boolean> RECOGNITION_WARM =
            DataTicket.create("secretfire_colossus_recognition_warm", Boolean.class);
    public static final DataTicket<Boolean> RECOGNITION_LOCKED =
            DataTicket.create("secretfire_colossus_recognition_locked", Boolean.class);
    public static final DataTicket<Float> AGE_SEC =
            DataTicket.create("secretfire_colossus_age_sec", Float.class);
    public static final DataTicket<Float> DISSOLVE_PROGRESS =
            DataTicket.create("secretfire_colossus_dissolve_progress", Float.class);
    public static final DataTicket<Integer> LOCOMOTION_STATE =
            DataTicket.create("secretfire_colossus_locomotion_state", Integer.class);
    public static final DataTicket<Integer> PHASE =
            DataTicket.create("secretfire_colossus_phase", Integer.class);
    public static final DataTicket<Float> ANIM_ELAPSED_SEC =
            DataTicket.create("secretfire_colossus_anim_elapsed_sec", Float.class);
    public static final DataTicket<float[]> WHIP_SEG_OFFSETS =
            DataTicket.create("secretfire_colossus_whip_seg_offsets", float[].class);
    public static final DataTicket<Boolean> IS_WATCHMAN =
            DataTicket.create("secretfire_colossus_is_watchman", Boolean.class);
    public static final DataTicket<Integer> TACTIC_VARIANT =
            DataTicket.create("secretfire_colossus_tactic_variant", Integer.class);
    public static final DataTicket<Integer> ANTICIPATION_TICKS =
            DataTicket.create("secretfire_colossus_anticipation_ticks", Integer.class);
    public static final DataTicket<Integer> ACTION_DURATION_TICKS =
            DataTicket.create("secretfire_colossus_action_duration_ticks", Integer.class);
    public static final DataTicket<Float> ACTION_TICKS_F =
            DataTicket.create("secretfire_colossus_action_ticks_f", Float.class);
    public static final DataTicket<Boolean> HITSTOP_ACTIVE =
            DataTicket.create("secretfire_colossus_hitstop_active", Boolean.class);
    public static final DataTicket<Float> WALK_POS =
            DataTicket.create("secretfire_colossus_walk_pos", Float.class);
    public static final DataTicket<Float> WALK_SPEED =
            DataTicket.create("secretfire_colossus_walk_speed", Float.class);
    public static final DataTicket<Float> BODY_YAW_VEL =
            DataTicket.create("secretfire_colossus_body_yaw_vel", Float.class);
    public static final DataTicket<Float> FLINCH_ELAPSED_TICKS =
            DataTicket.create("secretfire_colossus_flinch_elapsed_ticks", Float.class);
    public static final DataTicket<Boolean> LOCKDOWN_PROTOCOL =
            DataTicket.create("secretfire_colossus_lockdown_protocol", Boolean.class);
    public static final DataTicket<net.minecraft.core.BlockPos> TETHER_ANCHOR_POS =
            DataTicket.create("secretfire_colossus_tether_anchor_pos", net.minecraft.core.BlockPos.class);
    public static final DataTicket<net.minecraft.world.phys.Vec3> WORLD_ORIGIN =
            DataTicket.create("secretfire_colossus_world_origin", net.minecraft.world.phys.Vec3.class);
    public static final DataTicket<Float> BODY_YAW_DEG =
            DataTicket.create("secretfire_colossus_body_yaw_deg", Float.class);
    public static final DataTicket<String> ACTIVE_ATTACK_ID =
            DataTicket.create("secretfire_colossus_active_attack_id", String.class);
    public static final DataTicket<String> BOSS_DEF_ID =
            DataTicket.create("secretfire_colossus_boss_def_id", String.class);
    public static final DataTicket<Integer> STATE_TICK =
            DataTicket.create("secretfire_colossus_state_tick", Integer.class);
    public static final DataTicket<Boolean> EXPOSED_WEAKPOINT =
            DataTicket.create("secretfire_colossus_exposed_weakpoint", Boolean.class);
    public static final DataTicket<Boolean> WEAPON_STUCK_RECOVERY =
            DataTicket.create("secretfire_colossus_weapon_stuck_recovery", Boolean.class);
    public static final DataTicket<Float> THERMAL_INSTABILITY =
            DataTicket.create("secretfire_colossus_thermal_instability", Float.class);
    public static final DataTicket<Boolean> OVERHEATED =
            DataTicket.create("secretfire_colossus_overheated", Boolean.class);
    public static final DataTicket<Boolean> OVERCHARGED_TIER =
            DataTicket.create("secretfire_colossus_overcharged_tier", Boolean.class);

    public static net.minecraft.world.phys.Vec3 getWeaponBaseWorldPos(int entityId) {
        return WeaponSlashTrailRenderer.getLatestWeaponBase(entityId);
    }

    public static net.minecraft.world.phys.Vec3 getWeaponTipWorldPos(int entityId) {
        return WeaponSlashTrailRenderer.getLatestWeaponTip(entityId);
    }

    private static final float SELF_CAPSULE_RADIUS = 0.85f;
    private static final float WHIP_SEG_LEN_BLOCKS = 4.5f / 16.0f;
    private static final Map<Integer, WhipPhysicsState> WHIP_PHYSICS = new ConcurrentHashMap<>();

    public static void resetClientState() {
        WHIP_PHYSICS.clear();
    }

    private static final class WhipPhysicsState {
        int lastTick = Integer.MIN_VALUE;
        float prevBodyYaw = Float.NaN;
        float smoothedBodyYawVel = 0.0f;
        float swayYaw = 0.0f;
        float swayYawVel = 0.0f;
        float swayPitch = 0.0f;
        float swayPitchVel = 0.0f;
        final float[] prevOffsets = new float[18];
        final float[] curOffsets = new float[18];
    }

    @Override
    public Identifier getModelResource(GeoRenderState renderState) {
        return MODEL_RESOURCE;
    }

    @Override
    public Identifier getTextureResource(GeoRenderState renderState) {
        return TEXTURE_RESOURCE;
    }

    @Override
    public Identifier getAnimationResource(T animatable) {
        return ANIMATION_RESOURCE;
    }

    @Override
    public void addAdditionalStateData(T animatable, Object relatedObject, GeoRenderState renderState) {
        super.addAdditionalStateData(animatable, relatedObject, renderState);

        boolean hitstopActive = animatable.getHitstopTicks() > 0 || CombatFeelManager.isHitstopFrozen();
        float rawPartialTick = renderState.getOrDefaultGeckolibData(DataTickets.PARTIAL_TICK, 0.0f);
        float partialTick = hitstopActive ? CombatFeelManager.adjustPartialTick(rawPartialTick) : rawPartialTick;
        int animState = animatable.getAnimState();

        float bodyRot = Mth.rotLerp(partialTick, animatable.yBodyRotO, animatable.yBodyRot);
        float headYaw = Mth.rotLerp(partialTick, animatable.yHeadRotO, animatable.yHeadRot);
        float relHeadYaw = Mth.wrapDegrees(headYaw - bodyRot);
        float headPitch = Mth.clamp(Mth.lerp(partialTick, animatable.xRotO, animatable.getXRot()), -40.0f, 40.0f);

        float shudderSec = Math.max(0.0f, (animatable.tickCount - animatable.getShardShudderTick()) + partialTick) / 20.0f;
        float coreCharge = Mth.clamp(animatable.getCoreCharge() / 100.0f, 0.0f, 1.0f);
        float rageRatio = Mth.clamp(animatable.getRagePct() / 100.0f, 0.0f, 1.0f);
        float ageSec = Math.max(0.0f, (animatable.tickCount + partialTick) / 20.0f);

        boolean isWatchman = animatable instanceof FirstWatchmanEntity;
        boolean dormantVigil = animState == EmberKnightBossEntity.ANIM_DORMANT_KNEEL;
        boolean petrified = animState == EmberKnightBossEntity.ANIM_PETRIFIED_MONUMENT;
        boolean emberClaimed = false;
        if (animatable instanceof FirstWatchmanEntity watchman) {
            petrified = petrified || watchman.isPetrifiedMonument();
            emberClaimed = watchman.isEmberClaimed();
        }

        // Smooth entity world position so bone position listeners emit jitter-free weapon arcs during lunges
        net.minecraft.world.phys.Vec3 lerpedOrigin = animatable.getPosition(partialTick);
        renderState.addGeckolibData(DataTickets.POSITION, lerpedOrigin);
        renderState.addGeckolibData(WORLD_ORIGIN, lerpedOrigin);

        renderState.addGeckolibData(ENTITY_ID, animatable.getId());
        renderState.addGeckolibData(BODY_YAW_DEG, bodyRot);
        renderState.addGeckolibData(ACTIVE_ATTACK_ID, animatable.getActiveAttackId());
        renderState.addGeckolibData(BOSS_DEF_ID, animatable.getBossDefinitionId());
        renderState.addGeckolibData(STATE_TICK, animatable.getStateTick());
        renderState.addGeckolibData(EXPOSED_WEAKPOINT, animatable.isExposedWeakpointActive());
        renderState.addGeckolibData(WEAPON_STUCK_RECOVERY, animatable.isWeaponStuckRecovery());
        renderState.addGeckolibData(THERMAL_INSTABILITY, animatable.getThermalInstability());
        renderState.addGeckolibData(OVERHEATED, animatable.isOverheated());
        renderState.addGeckolibData(OVERCHARGED_TIER, animatable.isOverchargedTier());
        renderState.addGeckolibData(ANIM_STATE, animState);
        renderState.addGeckolibData(ATTACK_PHASE, animatable.getAttackPhase());
        renderState.addGeckolibData(POSTURE_SHARDS, Mth.clamp(animatable.getPostureShards(), 0, 6));
        renderState.addGeckolibData(SHARD_SHUDDER_SEC, shudderSec);
        renderState.addGeckolibData(CORE_CHARGE, coreCharge);
        renderState.addGeckolibData(RAGE_RATIO, rageRatio);
        renderState.addGeckolibData(HEAD_YAW, relHeadYaw);
        renderState.addGeckolibData(HEAD_PITCH, headPitch);
        boolean recognitionStruggle = animatable.isRecognitionStruggle()
                || animState == EmberKnightBossEntity.ANIM_HESITATE_RECOGNITION;
        boolean recognitionLocked = animatable.isRecognitionArmorLocked();

        int dissolveTicks = animatable.getDissolveTicks();
        boolean dissolving = !isWatchman && (animState == EmberKnightBossEntity.ANIM_DEATH || dissolveTicks > 0);
        float dissolveProgress = dissolving
                ? Mth.clamp((dissolveTicks + partialTick) / (float) EmberKnightBossEntity.DISSOLVE_DURATION_TICKS, 0.004f, 1.0f)
                : 0.0f;

        renderState.addGeckolibData(DORMANT_VIGIL, dormantVigil);
        renderState.addGeckolibData(PETRIFIED, petrified);
        renderState.addGeckolibData(EMBER_CLAIMED, emberClaimed);
        renderState.addGeckolibData(EXHAUSTED, animatable.isExhaustedVigil());
        renderState.addGeckolibData(RECOGNITION_WARM, recognitionStruggle && !recognitionLocked);
        renderState.addGeckolibData(RECOGNITION_LOCKED, recognitionStruggle && recognitionLocked);
        renderState.addGeckolibData(AGE_SEC, ageSec);
        renderState.addGeckolibData(DISSOLVE_PROGRESS, dissolveProgress);
        renderState.addGeckolibData(LOCOMOTION_STATE, animatable.getLocomotionState());
        int phase = animatable.getPhase();
        float animElapsedSec = Math.max(0.0f, (animatable.tickCount - animatable.getAnimStartTick()) + partialTick) / 20.0f;
        renderState.addGeckolibData(PHASE, phase);
        renderState.addGeckolibData(ANIM_ELAPSED_SEC, animElapsedSec);
        renderState.addGeckolibData(IS_WATCHMAN, isWatchman);
        renderState.addGeckolibData(TACTIC_VARIANT, animatable.getTacticVariant());
        renderState.addGeckolibData(ANTICIPATION_TICKS, Math.max(8, animatable.getAnticipationTicks()));
        renderState.addGeckolibData(ACTION_DURATION_TICKS, Math.max(12, animatable.getActionDurationTicks()));
        float actionTicksF = Math.max(0.0f, animatable.getSyncedActionTicks() + (hitstopActive ? 0.0f : partialTick));
        renderState.addGeckolibData(ACTION_TICKS_F, actionTicksF);
        renderState.addGeckolibData(HITSTOP_ACTIVE, hitstopActive);
        renderState.addGeckolibData(WALK_POS, animatable.getRenderWalkPos(partialTick));
        renderState.addGeckolibData(WALK_SPEED, animatable.getRenderWalkWeight(partialTick));
        renderState.addGeckolibData(FLINCH_ELAPSED_TICKS, animatable.getRenderFlinchElapsedTicks(partialTick));
        renderState.addGeckolibData(LOCKDOWN_PROTOCOL, animatable.isLockdownProtocolActive());
        renderState.addGeckolibData(TETHER_ANCHOR_POS, animatable.getTetherAnchorPos());

        if (animState == EmberKnightBossEntity.ANIM_PHASE_SHIFT) {
            if (animElapsedSec <= 1.38f) {
                AshFlakeParticle.setImplosionTarget(
                        animatable.getX(), animatable.getY() + 1.35, animatable.getZ(), 120_000_000L
                );
                SecretFireWorldVisuals.triggerBossShadowAwakening(
                        Mth.clamp(animElapsedSec / 1.25f, 0.15f, 1.0f), 0.0f
                );
            } else if (animElapsedSec <= 2.30f) {
                float flash = Mth.clamp(1.0f - (animElapsedSec - 1.38f) / 0.85f, 0.0f, 1.0f);
                SecretFireWorldVisuals.triggerBossShadowAwakening(0.0f, flash);
            }
        }

        float[] whipOffsets = computeLiveWhipPhysics(
                animatable, partialTick, bodyRot, animState, animatable.getAttackPhase(),
                ageSec, dormantVigil || petrified, hitstopActive
        );
        WhipPhysicsState physicsState = WHIP_PHYSICS.get(animatable.getId());
        renderState.addGeckolibData(BODY_YAW_VEL, physicsState != null ? physicsState.smoothedBodyYawVel : 0.0f);
        renderState.addGeckolibData(WHIP_SEG_OFFSETS, whipOffsets);
    }

    private float[] computeLiveWhipPhysics(
            T animatable,
            float partialTick,
            float bodyRotDeg,
            int animState,
            int attackPhase,
            float ageSec,
            boolean staticPose,
            boolean hitstopActive
    ) {
        if (staticPose || animState == EmberKnightBossEntity.ANIM_DEATH) {
            return new float[18];
        }
        WhipPhysicsState st = WHIP_PHYSICS.computeIfAbsent(animatable.getId(), id -> new WhipPhysicsState());
        if (WHIP_PHYSICS.size() > 32) {
            WHIP_PHYSICS.clear();
            WHIP_PHYSICS.put(animatable.getId(), st);
        }

        if (!hitstopActive && st.lastTick != animatable.tickCount) {
            st.lastTick = animatable.tickCount;
            System.arraycopy(st.curOffsets, 0, st.prevOffsets, 0, 18);

            float dYaw = Float.isNaN(st.prevBodyYaw) ? 0.0f : Mth.wrapDegrees(bodyRotDeg - st.prevBodyYaw);
            st.prevBodyYaw = bodyRotDeg;
            st.smoothedBodyYawVel = Mth.lerp(0.35f, st.smoothedBodyYawVel, Mth.clamp(dYaw * Mth.DEG_TO_RAD, -0.35f, 0.35f));
            float horizSpeed = (float) Math.hypot(animatable.getX() - animatable.xo, animatable.getZ() - animatable.zo);

            float targetYaw = Mth.clamp(-dYaw * 0.048f, -0.48f, 0.48f);
            float targetPitch = Mth.clamp(horizSpeed * 0.65f, 0.0f, 0.22f);

            final float stiffness = 0.24f;
            final float damping = 0.44f;
            st.swayYawVel = (st.swayYawVel + (targetYaw - st.swayYaw) * stiffness) * (1.0f - damping);
            st.swayYaw = Mth.clamp(st.swayYaw + st.swayYawVel, -0.58f, 0.58f);

            st.swayPitchVel = (st.swayPitchVel + (targetPitch - st.swayPitch) * stiffness) * (1.0f - damping);
            st.swayPitch = Mth.clamp(st.swayPitch + st.swayPitchVel, -0.35f, 0.40f);

            boolean activeWhipStrike = animState == EmberKnightBossEntity.ANIM_WHIP_LASH
                    && attackPhase == EmberKnightBossEntity.ATTACK_PHASE_ACTIVE;
            float swayScale = activeWhipStrike ? 0.20f : 1.0f;

            double yawRad = Math.toRadians(bodyRotDeg);
            double fx = -Math.sin(yawRad);
            double fz = Math.cos(yawRad);
            double sideX = Math.cos(yawRad);
            double sideZ = Math.sin(yawRad);

            double ex = animatable.getX();
            double ey = animatable.getY();
            double ez = animatable.getZ();
            Level level = animatable.level();

            double wx = ex + sideX * 0.72 + fx * 0.28;
            double wy = ey + 1.05;
            double wz = ez + sideZ * 0.72 + fz * 0.28;

            double dirX = fx * 0.85 + sideX * 0.42;
            double dirY = -0.34;
            double dirZ = fz * 0.85 + sideZ * 0.42;
            double dLen = Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
            if (dLen > 1.0e-5) {
                dirX /= dLen;
                dirY /= dLen;
                dirZ /= dLen;
            }

            for (int i = 0; i < 6; i++) {
                float tipFrac = (i + 1) / 6.0f;
                float lagWaveYaw = Mth.sin(ageSec * 2.35f - i * 0.62f) * (0.025f + 0.065f * tipFrac);
                float lagWavePitch = Mth.cos(ageSec * 1.90f - i * 0.55f) * (0.018f + 0.045f * tipFrac);

                float dRx = (st.swayPitch * (0.14f + 0.16f * tipFrac) + lagWavePitch) * swayScale;
                float dRy = (st.swayYaw * (0.18f + 0.22f * tipFrac) + lagWaveYaw) * swayScale;
                float dRz = (-st.swayYaw * 0.10f * tipFrac) * swayScale;

                wx += dirX * WHIP_SEG_LEN_BLOCKS;
                wy += dirY * WHIP_SEG_LEN_BLOCKS;
                wz += dirZ * WHIP_SEG_LEN_BLOCKS;

                BlockPos segPos = BlockPos.containing(wx, wy, wz);
                double floorTop = Double.NEGATIVE_INFINITY;
                for (int dy = 0; dy >= -1; dy--) {
                    BlockPos check = segPos.offset(0, dy, 0);
                    BlockState bs = level.getBlockState(check);
                    VoxelShape shape = bs.getCollisionShape(level, check);
                    if (!shape.isEmpty()) {
                        floorTop = Math.max(floorTop, check.getY() + shape.max(net.minecraft.core.Direction.Axis.Y));
                    }
                }
                if (floorTop > Double.NEGATIVE_INFINITY) {
                    double clearance = floorTop + 0.14 - wy;
                    if (clearance > 0.0) {
                        float lift = Mth.clamp((float) (clearance * 1.25), 0.0f, 0.42f);
                        dRx += lift;
                        wy = floorTop + 0.14;
                        dirY = Math.max(0.05, dirY + lift * 0.45);
                    }
                }

                BlockState atSeg = level.getBlockState(segPos);
                if (!atSeg.getCollisionShape(level, segPos).isEmpty()) {
                    float wallDeflect = 0.26f * tipFrac;
                    dRy += wallDeflect;
                    dRz += wallDeflect * 0.5f;
                }

                double relX = wx - ex;
                double relZ = wz - ez;
                double rHoriz = Math.hypot(relX, relZ);
                if (wy >= ey - 0.1 && wy <= ey + 2.55 && rHoriz < SELF_CAPSULE_RADIUS) {
                    float pen = (float) ((SELF_CAPSULE_RADIUS - rHoriz) / SELF_CAPSULE_RADIUS);
                    float pushOut = Mth.clamp(pen * 0.48f, 0.08f, 0.52f);
                    dRz += pushOut;
                    dRy -= pushOut * 0.65f;
                    dRx += pushOut * 0.25f;
                    wx += sideX * (SELF_CAPSULE_RADIUS - rHoriz);
                    wz += sideZ * (SELF_CAPSULE_RADIUS - rHoriz);
                }

                st.curOffsets[i] = dRx;
                st.curOffsets[6 + i] = dRy;
                st.curOffsets[12 + i] = dRz;
            }
        }

        float[] out = new float[18];
        for (int i = 0; i < 18; i++) {
            out[i] = Mth.lerp(partialTick, st.prevOffsets[i], st.curOffsets[i]);
        }
        return out;
    }
}
