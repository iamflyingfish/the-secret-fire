package com.secretfire.client;

import com.geckolib.animatable.GeoEntity;
import com.geckolib.constant.DataTickets;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import com.secretfire.entity.IronSulfideCrustaceanEntity;
import com.secretfire.entity.SecretFireCreatureBase;
import com.secretfire.entity.SeismicHunterEntity;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Shared GeckoLib GeoModel for Planet 9 creatures, resolving:
 * - assets/secretfire/geckolib/models/<id>.geo.json
 * - assets/secretfire/textures/entity/<id>.png
 * - assets/secretfire/geckolib/animations/<id>.animation.json
 * <p>
 * Populates common real-displacement locomotion, head-tracking, flinch, hit-stop, and behavior-state
 * {@link DataTicket}s so renderers can drive 3-layer Catmull-Rom choreography via {@link EntityKeyframeAnimator}.
 */
public final class SimplePlanet9GeoModel<T extends LivingEntity & GeoEntity> extends GeoModel<T> {
    public static final DataTicket<Integer> ENTITY_ID =
            DataTicket.create("secretfire_p9_entity_id", Integer.class);
    public static final DataTicket<Integer> BEHAVIOR_STATE =
            DataTicket.create("secretfire_p9_behavior_state", Integer.class);
    public static final DataTicket<Integer> ACTION_ID =
            DataTicket.create("secretfire_p9_action_id", Integer.class);
    public static final DataTicket<Boolean> SUB_FLAG =
            DataTicket.create("secretfire_p9_sub_flag", Boolean.class);
    public static final DataTicket<Float> STATE_ELAPSED_TICKS =
            DataTicket.create("secretfire_p9_state_elapsed_ticks", Float.class);
    public static final DataTicket<Float> AGE_SEC =
            DataTicket.create("secretfire_p9_age_sec", Float.class);
    public static final DataTicket<Float> WALK_POS =
            DataTicket.create("secretfire_p9_walk_pos", Float.class);
    public static final DataTicket<Float> WALK_SPEED =
            DataTicket.create("secretfire_p9_walk_speed", Float.class);
    public static final DataTicket<Float> HEAD_YAW =
            DataTicket.create("secretfire_p9_head_yaw", Float.class);
    public static final DataTicket<Float> HEAD_PITCH =
            DataTicket.create("secretfire_p9_head_pitch", Float.class);
    public static final DataTicket<Float> FLINCH_ELAPSED_TICKS =
            DataTicket.create("secretfire_p9_flinch_elapsed_ticks", Float.class);
    public static final DataTicket<Boolean> HITSTOP_ACTIVE =
            DataTicket.create("secretfire_p9_hitstop_active", Boolean.class);
    public static final DataTicket<Vec3> WORLD_ORIGIN =
            DataTicket.create("secretfire_p9_world_origin", Vec3.class);
    public static final DataTicket<Float> BODY_YAW_DEG =
            DataTicket.create("secretfire_p9_body_yaw_deg", Float.class);
    public static final DataTicket<String> DEF_ID =
            DataTicket.create("secretfire_p9_def_id", String.class);
    public static final DataTicket<String> ACTIVE_ATTACK_ID =
            DataTicket.create("secretfire_p9_active_attack_id", String.class);
    public static final DataTicket<Integer> ATTACK_PHASE =
            DataTicket.create("secretfire_p9_attack_phase", Integer.class);
    public static final DataTicket<Boolean> EXPOSED_WEAKPOINT =
            DataTicket.create("secretfire_p9_exposed_weakpoint", Boolean.class);
    public static final DataTicket<Integer> STATE_TICK =
            DataTicket.create("secretfire_p9_state_tick", Integer.class);
    public static final DataTicket<Float> BODY_YAW_VEL =
            DataTicket.create("secretfire_p9_body_yaw_vel", Float.class);
    public static final DataTicket<Boolean> STAGGERED =
            DataTicket.create("secretfire_p9_staggered", Boolean.class);
    public static final DataTicket<Float> DYING_PROGRESS =
            DataTicket.create("secretfire_p9_dying_progress", Float.class);

    private static final java.util.Map<Integer, EntityKeyframeAnimator.YawVelTracker> YAW_TRACKERS =
            new java.util.concurrent.ConcurrentHashMap<>();

    @FunctionalInterface
    public interface StateExtractor<E extends LivingEntity> {
        void extract(E entity, StateOut out);
    }

    public static final class StateOut {
        public int behaviorState;
        public int actionId;
        public boolean subFlag;
        public int stateStartTick;
    }

    private final Identifier modelResource;
    private final Identifier textureResource;
    private final Identifier animationResource;
    private final StateExtractor<T> stateExtractor;

    public SimplePlanet9GeoModel(String entityName) {
        this(entityName, null);
    }

    public SimplePlanet9GeoModel(String entityName, StateExtractor<T> stateExtractor) {
        this.modelResource = Identifier.fromNamespaceAndPath("secretfire", entityName);
        this.textureResource = Identifier.fromNamespaceAndPath("secretfire", "textures/entity/" + entityName + ".png");
        this.animationResource = Identifier.fromNamespaceAndPath("secretfire", entityName);
        this.stateExtractor = stateExtractor;
    }

    @Override
    public Identifier getModelResource(GeoRenderState renderState) {
        return modelResource;
    }

    @Override
    public Identifier getTextureResource(GeoRenderState renderState) {
        return textureResource;
    }

    @Override
    public Identifier getAnimationResource(T animatable) {
        return animationResource;
    }

    @Override
    public void addAdditionalStateData(T animatable, Object relatedObject, GeoRenderState renderState) {
        super.addAdditionalStateData(animatable, relatedObject, renderState);
        boolean hitstopActive = CombatFeelManager.isHitstopFrozen();
        float rawPt = renderState.getOrDefaultGeckolibData(DataTickets.PARTIAL_TICK, 0.0f);
        float partialTick = hitstopActive ? CombatFeelManager.adjustPartialTick(rawPt) : rawPt;

        float bodyRot = Mth.rotLerp(partialTick, animatable.yBodyRotO, animatable.yBodyRot);
        float headRot = Mth.rotLerp(partialTick, animatable.yHeadRotO, animatable.yHeadRot);
        float relHeadYaw = Mth.wrapDegrees(headRot - bodyRot);
        float headPitch = Mth.clamp(Mth.lerp(partialTick, animatable.xRotO, animatable.getXRot()), -40.0f, 40.0f);

        float walkPos;
        float walkSpeed;
        float flinchElapsed;
        if (animatable instanceof IronSulfideCrustaceanEntity crust) {
            walkPos = crust.getRenderWalkPos(partialTick);
            walkSpeed = crust.getRenderWalkWeight(partialTick);
            flinchElapsed = crust.getRenderFlinchElapsedTicks(partialTick);
        } else if (animatable instanceof SeismicHunterEntity hunter) {
            walkPos = hunter.getRenderWalkPos(partialTick);
            walkSpeed = hunter.getRenderWalkWeight(partialTick);
            flinchElapsed = hunter.getRenderFlinchElapsedTicks(partialTick);
        } else {
            walkPos = animatable.walkAnimation.position(partialTick);
            walkSpeed = Mth.clamp(animatable.walkAnimation.speed(partialTick), 0.0f, 1.0f);
            flinchElapsed = -1.0f;
        }
        float ageSec = Math.max(0.0f, (animatable.tickCount + partialTick) / 20.0f);

        StateOut out = new StateOut();
        if (stateExtractor != null) {
            stateExtractor.extract(animatable, out);
        }
        float stateElapsedTicks = Math.max(0.0f, (animatable.tickCount - out.stateStartTick) + partialTick);

        Vec3 lerpedOrigin = animatable.getPosition(partialTick);
        renderState.addGeckolibData(DataTickets.POSITION, lerpedOrigin);
        renderState.addGeckolibData(WORLD_ORIGIN, lerpedOrigin);
        renderState.addGeckolibData(BODY_YAW_DEG, bodyRot);

        if (YAW_TRACKERS.size() > 64) {
            YAW_TRACKERS.clear();
        }
        float bodyYawVel = YAW_TRACKERS.computeIfAbsent(animatable.getId(), id -> new EntityKeyframeAnimator.YawVelTracker())
                .sample(animatable.tickCount, bodyRot, hitstopActive);
        renderState.addGeckolibData(BODY_YAW_VEL, bodyYawVel);

        if (animatable instanceof SecretFireCreatureBase creature) {
            renderState.addGeckolibData(DEF_ID, creature.getCreatureDefinitionId());
            renderState.addGeckolibData(ACTIVE_ATTACK_ID, creature.getActiveAttackId());
            renderState.addGeckolibData(ATTACK_PHASE, creature.getAttackPhase());
            renderState.addGeckolibData(EXPOSED_WEAKPOINT, creature.isExposedWeakpointActive());
            renderState.addGeckolibData(STATE_TICK, creature.getStateTick());
            renderState.addGeckolibData(STAGGERED, creature.isCreatureStaggered());
            renderState.addGeckolibData(DYING_PROGRESS, creature.getRenderDeathProgress(partialTick));
        } else {
            renderState.addGeckolibData(DEF_ID, "");
            renderState.addGeckolibData(ACTIVE_ATTACK_ID, "");
            renderState.addGeckolibData(ATTACK_PHASE, 0);
            renderState.addGeckolibData(EXPOSED_WEAKPOINT, false);
            renderState.addGeckolibData(STATE_TICK, 0);
            renderState.addGeckolibData(STAGGERED, false);
            renderState.addGeckolibData(DYING_PROGRESS, 0.0f);
        }

        renderState.addGeckolibData(ENTITY_ID, animatable.getId());
        renderState.addGeckolibData(BEHAVIOR_STATE, out.behaviorState);
        renderState.addGeckolibData(ACTION_ID, out.actionId);
        renderState.addGeckolibData(SUB_FLAG, out.subFlag);
        renderState.addGeckolibData(STATE_ELAPSED_TICKS, stateElapsedTicks);
        renderState.addGeckolibData(AGE_SEC, ageSec);
        renderState.addGeckolibData(WALK_POS, walkPos);
        renderState.addGeckolibData(WALK_SPEED, walkSpeed);
        renderState.addGeckolibData(HEAD_YAW, relHeadYaw);
        renderState.addGeckolibData(HEAD_PITCH, headPitch);
        renderState.addGeckolibData(FLINCH_ELAPSED_TICKS, flinchElapsed);
        renderState.addGeckolibData(HITSTOP_ACTIVE, hitstopActive);
    }
}
