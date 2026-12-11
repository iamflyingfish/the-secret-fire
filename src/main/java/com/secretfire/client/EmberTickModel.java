package com.secretfire.client;

import com.geckolib.constant.DataTickets;
import com.geckolib.constant.dataticket.DataTicket;
import com.geckolib.model.GeoModel;
import com.geckolib.renderer.base.GeoRenderState;
import com.secretfire.entity.EmberTickEntity;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/**
 * Dedicated GeckoLib GeoModel for Ateş Kenesi ({@link EmberTickEntity}).
 * Resolves {@code ember_tick.geo.json}, {@code textures/entity/ember_tick.png}, and
 * {@code ember_tick.animation.json}, populating real-displacement walk weight, target-lock /
 * thermal-siphon pulse flags, and 6-tick hurt flinch progress.
 */
public final class EmberTickModel extends GeoModel<EmberTickEntity> {
    private static final Identifier MODEL_RESOURCE =
            Identifier.fromNamespaceAndPath("secretfire", "ember_tick");
    private static final Identifier TEXTURE_RESOURCE =
            Identifier.fromNamespaceAndPath("secretfire", "textures/entity/ember_tick.png");
    private static final Identifier ANIMATION_RESOURCE =
            Identifier.fromNamespaceAndPath("secretfire", "ember_tick");

    public static final DataTicket<Integer> ENTITY_ID =
            DataTicket.create("secretfire_tick_entity_id", Integer.class);
    public static final DataTicket<Boolean> AWAKE =
            DataTicket.create("secretfire_tick_awake", Boolean.class);
    public static final DataTicket<Integer> ACTION_ID =
            DataTicket.create("secretfire_tick_action_id", Integer.class);
    public static final DataTicket<Boolean> TARGET_LOCKED =
            DataTicket.create("secretfire_tick_target_locked", Boolean.class);
    public static final DataTicket<Float> STATE_ELAPSED_TICKS =
            DataTicket.create("secretfire_tick_state_elapsed_ticks", Float.class);
    public static final DataTicket<Float> AGE_SEC =
            DataTicket.create("secretfire_tick_age_sec", Float.class);
    public static final DataTicket<Float> WALK_POS =
            DataTicket.create("secretfire_tick_walk_pos", Float.class);
    public static final DataTicket<Float> WALK_SPEED =
            DataTicket.create("secretfire_tick_walk_speed", Float.class);
    public static final DataTicket<Float> HEAD_YAW =
            DataTicket.create("secretfire_tick_head_yaw", Float.class);
    public static final DataTicket<Float> HEAD_PITCH =
            DataTicket.create("secretfire_tick_head_pitch", Float.class);
    public static final DataTicket<Float> FLINCH_ELAPSED_TICKS =
            DataTicket.create("secretfire_tick_flinch_elapsed_ticks", Float.class);
    public static final DataTicket<Boolean> HITSTOP_ACTIVE =
            DataTicket.create("secretfire_tick_hitstop_active", Boolean.class);
    public static final DataTicket<net.minecraft.world.phys.Vec3> WORLD_ORIGIN =
            DataTicket.create("secretfire_tick_world_origin", net.minecraft.world.phys.Vec3.class);
    public static final DataTicket<Float> BODY_YAW_DEG =
            DataTicket.create("secretfire_tick_body_yaw_deg", Float.class);
    public static final DataTicket<String> ACTIVE_ATTACK_ID =
            DataTicket.create("secretfire_tick_active_attack_id", String.class);
    public static final DataTicket<Integer> ATTACK_PHASE =
            DataTicket.create("secretfire_tick_attack_phase", Integer.class);
    public static final DataTicket<Boolean> EXPOSED_WEAKPOINT =
            DataTicket.create("secretfire_tick_exposed_weakpoint", Boolean.class);
    public static final DataTicket<Integer> STATE_TICK =
            DataTicket.create("secretfire_tick_state_tick", Integer.class);
    public static final DataTicket<Float> BODY_YAW_VEL =
            DataTicket.create("secretfire_tick_body_yaw_vel", Float.class);
    public static final DataTicket<Boolean> ENGORGED =
            DataTicket.create("secretfire_tick_engorged", Boolean.class);
    public static final DataTicket<Float> DYING_PROGRESS =
            DataTicket.create("secretfire_tick_dying_progress", Float.class);

    private static final java.util.Map<Integer, EntityKeyframeAnimator.YawVelTracker> YAW_TRACKERS =
            new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public Identifier getModelResource(GeoRenderState renderState) {
        return MODEL_RESOURCE;
    }

    @Override
    public Identifier getTextureResource(GeoRenderState renderState) {
        return TEXTURE_RESOURCE;
    }

    @Override
    public Identifier getAnimationResource(EmberTickEntity animatable) {
        return ANIMATION_RESOURCE;
    }

    @Override
    public void addAdditionalStateData(EmberTickEntity animatable, Object relatedObject, GeoRenderState renderState) {
        super.addAdditionalStateData(animatable, relatedObject, renderState);
        boolean hitstopActive = CombatFeelManager.isHitstopFrozen();
        float rawPt = renderState.getOrDefaultGeckolibData(DataTickets.PARTIAL_TICK, 0.0f);
        float partialTick = hitstopActive ? CombatFeelManager.adjustPartialTick(rawPt) : rawPt;

        float bodyRot = Mth.rotLerp(partialTick, animatable.yBodyRotO, animatable.yBodyRot);
        float headRot = Mth.rotLerp(partialTick, animatable.yHeadRotO, animatable.yHeadRot);
        float relHeadYaw = Mth.wrapDegrees(headRot - bodyRot);
        float headPitch = Mth.clamp(Mth.lerp(partialTick, animatable.xRotO, animatable.getXRot()), -35.0f, 35.0f);

        float ageSec = Math.max(0.0f, (animatable.tickCount + partialTick) / 20.0f);
        float stateElapsed = Math.max(0.0f, (animatable.tickCount - animatable.getActionStartTick()) + partialTick);

        net.minecraft.world.phys.Vec3 lerpedOrigin = animatable.getPosition(partialTick);
        renderState.addGeckolibData(DataTickets.POSITION, lerpedOrigin);
        renderState.addGeckolibData(WORLD_ORIGIN, lerpedOrigin);
        renderState.addGeckolibData(BODY_YAW_DEG, bodyRot);
        if (YAW_TRACKERS.size() > 64) {
            YAW_TRACKERS.clear();
        }
        float bodyYawVel = YAW_TRACKERS.computeIfAbsent(animatable.getId(), id -> new EntityKeyframeAnimator.YawVelTracker())
                .sample(animatable.tickCount, bodyRot, hitstopActive);
        renderState.addGeckolibData(BODY_YAW_VEL, bodyYawVel);
        renderState.addGeckolibData(STATE_TICK, animatable.getStateTick());
        renderState.addGeckolibData(ENGORGED, animatable.isEngorged());
        renderState.addGeckolibData(DYING_PROGRESS, animatable.getRenderDeathProgress(partialTick));
        renderState.addGeckolibData(ACTIVE_ATTACK_ID, animatable.getActiveAttackId());
        renderState.addGeckolibData(ATTACK_PHASE, animatable.getAttackPhase());
        renderState.addGeckolibData(EXPOSED_WEAKPOINT, animatable.isExposedWeakpointActive());

        renderState.addGeckolibData(ENTITY_ID, animatable.getId());
        renderState.addGeckolibData(AWAKE, animatable.isAwake());
        renderState.addGeckolibData(ACTION_ID, animatable.getActionState());
        renderState.addGeckolibData(TARGET_LOCKED, animatable.isTargetLocked());
        renderState.addGeckolibData(STATE_ELAPSED_TICKS, stateElapsed);
        renderState.addGeckolibData(AGE_SEC, ageSec);
        renderState.addGeckolibData(WALK_POS, animatable.getRenderWalkPos(partialTick));
        renderState.addGeckolibData(WALK_SPEED, animatable.getRenderWalkWeight(partialTick));
        renderState.addGeckolibData(HEAD_YAW, relHeadYaw);
        renderState.addGeckolibData(HEAD_PITCH, headPitch);
        renderState.addGeckolibData(FLINCH_ELAPSED_TICKS, animatable.getRenderFlinchElapsedTicks(partialTick));
        renderState.addGeckolibData(HITSTOP_ACTIVE, hitstopActive);
    }
}
