package com.secretfire.client;

import com.geckolib.renderer.GeoEntityRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.EntityKeyframeAnimator.BoneHierarchy;
import com.secretfire.client.EntityKeyframeAnimator.BonePose;
import com.secretfire.client.EntityKeyframeAnimator.KeyframeClip;
import com.secretfire.client.EntityKeyframeAnimator.PoseMap;
import com.secretfire.entity.SecretFireCreatureBase;
import com.secretfire.entity.SeismicHunterEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * GeckoLib renderer for Sismik Avci (seismic_hunter) driven by {@link EntityKeyframeAnimator}:
 * - Low predatory stance during prowling and stalking.
 * - Rapid saccadic head/torso twitching during echolocation/sound scan ({@code STATE_LISTEN}).
 * - Coiled easeOutBack windup, explosive easeInExpo pounce extension, and damped landing recoil.
 */
public final class SeismicHunterRenderer
        extends GeoEntityRenderer<SeismicHunterEntity, LivingEntityRenderState> {

    private static final List<String> HEAD_CHAIN = List.of("body", "head", "head_sensor");
    private static final List<String> TAIL_CHAIN = List.of("body", "tail");

    private static final KeyframeClip CLIP_PROWL_IDLE = KeyframeClip.builder(2.0f)
            .loop(true)
            .catmullRom()
            .posCatmull("body", 0.0f, 0.0f, -0.95f, 0.0f)
            .posCatmull("body", 1.0f, 0.0f, -1.45f, 0.0f)
            .posCatmull("body", 2.0f, 0.0f, -0.95f, 0.0f)
            .rotCatmullDeg("body", 0.0f, -4.0f, 0.0f, 0.0f)
            .rotCatmullDeg("body", 1.0f, -6.0f, 0.0f, 0.0f)
            .rotCatmullDeg("body", 2.0f, -4.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 0.0f, 5.0f, -7.0f, 0.0f)
            .rotCatmullDeg("head", 1.0f, 7.0f, 7.0f, 0.0f)
            .rotCatmullDeg("head", 2.0f, 5.0f, -7.0f, 0.0f)
            .rotCatmullDeg("head_sensor", 0.0f, 0.0f, 0.0f, -8.0f)
            .rotCatmullDeg("head_sensor", 0.5f, 0.0f, 0.0f, 10.0f)
            .rotCatmullDeg("head_sensor", 1.0f, 0.0f, 0.0f, -10.0f)
            .rotCatmullDeg("head_sensor", 1.5f, 0.0f, 0.0f, 8.0f)
            .rotCatmullDeg("head_sensor", 2.0f, 0.0f, 0.0f, -8.0f)
            .rotCatmullDeg("tail", 0.0f, -8.0f, -9.0f, 0.0f)
            .rotCatmullDeg("tail", 1.0f, -12.0f, 9.0f, 0.0f)
            .rotCatmullDeg("tail", 2.0f, -8.0f, -9.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_LISTEN_SCAN = KeyframeClip.builder(10.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("body", 0.0f, 0.0f, -1.1f, 0.0f)
            .posCatmull("body", 3.0f, 0.0f, -1.75f, 0.0f)
            .posCatmull("body", 10.0f, 0.0f, -1.55f, 0.0f)
            .rotCatmullDeg("body", 0.0f, -6.0f, 0.0f, 0.0f)
            .rotCatmullDeg("body", 2.5f, -10.0f, -6.0f, -4.0f)
            .rotCatmullDeg("body", 5.5f, -9.0f, 7.0f, 5.0f)
            .rotCatmullDeg("body", 8.5f, -11.0f, -2.0f, -2.0f)
            .rotCatmullDeg("body", 10.0f, -10.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 0.0f, 6.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 2.0f, 16.0f, -18.0f, -12.0f)
            .rotCatmullDeg("head", 5.0f, 14.0f, 20.0f, 14.0f)
            .rotCatmullDeg("head", 8.0f, 18.0f, -6.0f, -6.0f)
            .rotCatmullDeg("head", 10.0f, 15.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head_sensor", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head_sensor", 2.0f, 0.0f, 0.0f, 18.0f)
            .rotCatmullDeg("head_sensor", 5.0f, 0.0f, 0.0f, -20.0f)
            .rotCatmullDeg("head_sensor", 8.0f, 0.0f, 0.0f, 14.0f)
            .rotCatmullDeg("head_sensor", 10.0f, 0.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_POUNCE_WINDUP = KeyframeClip.builder(10.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("body", 0.0f, 0.0f, -1.2f, 0.0f)
            .posCatmull("body", 7.5f, 0.0f, -2.85f, 1.85f)
            .posCatmull("body", 10.0f, 0.0f, -2.95f, 2.0f)
            .rotCatmullDeg("body", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("body", 7.5f, 15.0f, 0.0f, 0.0f)
            .rotCatmullDeg("body", 10.0f, 16.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 8.0f, -16.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head_sensor", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head_sensor", 8.0f, -14.0f, 0.0f, 0.0f)
            .rotCatmullDeg("tail", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("tail", 8.0f, -18.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fl", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fl", 8.0f, 24.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 8.0f, 24.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_bl", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_bl", 8.0f, -28.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_br", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_br", 8.0f, -28.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_POUNCE_STRIKE = KeyframeClip.builder(10.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("body", 0.0f, 0.0f, -2.0f, 1.4f)
            .posCatmull("body", 3.5f, 0.0f, 1.2f, -1.5f)
            .posCatmull("body", 10.0f, 0.0f, -0.4f, 0.0f)
            .rotCatmullDeg("body", 0.0f, 14.0f, 0.0f, 0.0f)
            .rotCatmullDeg("body", 3.5f, -24.0f, 0.0f, 0.0f)
            .rotCatmullDeg("body", 7.0f, 18.0f, 0.0f, 0.0f)
            .rotCatmullDeg("body", 10.0f, 4.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fl", 0.0f, 20.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fl", 3.5f, -52.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fl", 7.0f, 36.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fl", 10.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 0.0f, 20.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 3.5f, -52.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 7.0f, 36.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 10.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_bl", 0.0f, -24.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_bl", 3.5f, 48.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_bl", 10.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_br", 0.0f, -24.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_br", 3.5f, 48.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_br", 10.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("tail", 0.0f, -14.0f, 0.0f, 0.0f)
            .rotCatmullDeg("tail", 4.0f, 18.0f, 0.0f, 0.0f)
            .rotCatmullDeg("tail", 10.0f, -4.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_RECOVER = KeyframeClip.builder(14.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("body", 0.0f, 0.0f, -2.5f, 0.0f)
            .posCatmull("body", 5.0f, 0.0f, -2.1f, 0.0f)
            .posCatmull("body", 14.0f, 0.0f, -1.0f, 0.0f)
            .rotCatmullDeg("body", 0.0f, 10.0f, 0.0f, -4.0f)
            .rotCatmullDeg("body", 5.0f, 4.0f, 0.0f, 5.0f)
            .rotCatmullDeg("body", 14.0f, -4.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head_sensor", 0.0f, 0.0f, 0.0f, -16.0f)
            .rotCatmullDeg("head_sensor", 5.0f, 0.0f, 0.0f, 15.0f)
            .rotCatmullDeg("head_sensor", 10.0f, 0.0f, 0.0f, -7.0f)
            .rotCatmullDeg("head_sensor", 14.0f, 0.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_HURT_FLINCH =
            EntityKeyframeAnimator.buildHurtFlinchClip("body", "head", -12.0f, -18.0f, 12.0f);

    private static final Map<Integer, RigMemory> RIG_MEMORIES = new ConcurrentHashMap<>();

    private static final class RigMemory {
        final EntityKeyframeAnimator.ThreeLayerBlender blender = new EntityKeyframeAnimator.ThreeLayerBlender();
        final PoseMap smoothedPose = new PoseMap();
        float laggedTurnRad = 0.0f;
        boolean initialized = false;
    }

    public SeismicHunterRenderer(EntityRendererProvider.Context context) {
        super(context, new SimplePlanet9GeoModel<>("seismic_hunter", (entity, out) -> {
            out.behaviorState = entity.getBehaviorState();
            out.stateStartTick = entity.getStateStartTick();
        }));
        this.shadowRadius = 0.56f;
        this.shadowStrength = 0.72f;
        withRenderLayer(new EmissiveGlowLayer<>(this, "seismic_hunter", 0.95f));
    }

    @Override
    protected float getDeathMaxRotation(GeoRenderState renderState) {
        return 0.0f;
    }

    @Override
    public int getPackedOverlay(SeismicHunterEntity animatable, Void relatedObject, float u, float partialTick) {
        boolean hurtFlash = animatable.hurtTime > 0 && !animatable.isDyingCollapse();
        return net.minecraft.client.renderer.texture.OverlayTexture.pack(
                net.minecraft.client.renderer.texture.OverlayTexture.u(u),
                net.minecraft.client.renderer.texture.OverlayTexture.v(hurtFlash)
        );
    }

    @Override
    public void preRenderPass(RenderPassInfo<LivingEntityRenderState> renderPassInfo, SubmitNodeCollector collector) {
        super.preRenderPass(renderPassInfo, collector);
        if (!BossDebugRenderer.isEnabled() || !renderPassInfo.willRender() || IrisCompat.isRenderingShadowPass()) {
            return;
        }
        GeoRenderState state = renderPassInfo.renderState();
        int entityId = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.ENTITY_ID, -1);
        String activeAttack = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.ACTIVE_ATTACK_ID, "");
        BossDebugRenderer.captureGeoCreatureBones(
                renderPassInfo, entityId, "seismic_hunter", activeAttack, "head", "body"
        );
    }

    @Override
    public void submit(
            LivingEntityRenderState renderState,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState cameraRenderState
    ) {
        super.submit(renderState, poseStack, collector, cameraRenderState);
        if (BossDebugRenderer.isEnabled() && renderState instanceof GeoRenderState geoState) {
            int entityId = geoState.getOrDefaultGeckolibData(SimplePlanet9GeoModel.ENTITY_ID, -1);
            Vec3 worldPos = geoState.getOrDefaultGeckolibData(SimplePlanet9GeoModel.WORLD_ORIGIN, (Vec3) null);
            if (entityId >= 0 && worldPos != null) {
                float yawDeg = geoState.getOrDefaultGeckolibData(SimplePlanet9GeoModel.BODY_YAW_DEG, 0.0f);
                int phase = geoState.getOrDefaultGeckolibData(SimplePlanet9GeoModel.ATTACK_PHASE, SecretFireCreatureBase.PHASE_NONE);
                int stateTick = geoState.getOrDefaultGeckolibData(SimplePlanet9GeoModel.STATE_TICK, 0);
                boolean weak = geoState.getOrDefaultGeckolibData(SimplePlanet9GeoModel.EXPOSED_WEAKPOINT, false);
                String activeAttack = geoState.getOrDefaultGeckolibData(SimplePlanet9GeoModel.ACTIVE_ATTACK_ID, "");
                BossDebugRenderer.submitCreatureDebugOverlay(
                        entityId, worldPos, yawDeg, phase, stateTick, weak, activeAttack,
                        "seismic_hunter", 1.05f, 2.6f, poseStack, collector
                );
            }
        }
    }

    @Override
    public void adjustModelBonesForRender(
            RenderPassInfo<LivingEntityRenderState> renderPassInfo,
            BoneSnapshots snapshots
    ) {
        super.adjustModelBonesForRender(renderPassInfo, snapshots);
        GeoRenderState state = renderPassInfo.renderState();

        int entityId = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.ENTITY_ID, 0);
        int behaviorState = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.BEHAVIOR_STATE, SeismicHunterEntity.STATE_PROWL);
        float stateElapsed = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.STATE_ELAPSED_TICKS, 0.0f);
        float ageSec = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.AGE_SEC, 0.0f);
        float walkPos = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.WALK_POS, 0.0f);
        float walkSpeed = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.WALK_SPEED, 0.0f);
        float flinchElapsed = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.FLINCH_ELAPSED_TICKS, -1.0f);
        float headYawDeg = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.HEAD_YAW, 0.0f);
        float headPitchDeg = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.HEAD_PITCH, 0.0f);
        float dyingProgress = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.DYING_PROGRESS, 0.0f);
        boolean staggered = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.STAGGERED, false);
        boolean hitstopActive = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.HITSTOP_ACTIVE, false);

        RigMemory mem = RIG_MEMORIES.computeIfAbsent(entityId, id -> new RigMemory());
        EntityKeyframeAnimator.pruneMap(RIG_MEMORIES, 64, entityId);

        EntityKeyframeAnimator.ThreeLayerBlender blender = mem.blender;
        blender.movementPose.resetAll();
        blender.combatPose.resetAll();
        blender.flinchPose.resetAll();

        // Layer 1 (movement, 8t): prowl idle + crouch + real-displacement stalk gait + head tracking
        CLIP_PROWL_IDLE.evaluateAtTime(ageSec, blender.movementPose);
        boolean stalking = behaviorState == SeismicHunterEntity.STATE_STALK;
        if (stalking) {
            blender.movementPose.getOrCreate("body").addPos(0.0f, -0.75f, 0.0f);
            blender.movementPose.getOrCreate("body").addRot(-0.08f, 0.0f, 0.0f);
            blender.movementPose.getOrCreate("head").addRot(0.12f, 0.0f, 0.0f);
        }
        if (walkSpeed > 0.01f) {
            applyPredatoryStalkGait(blender.movementPose, walkPos * (stalking ? 6.2f : 4.8f), walkSpeed, stalking);
        }
        float headTrackYaw = Mth.clamp(-headYawDeg * Mth.DEG_TO_RAD * 0.55f, -0.45f, 0.45f);
        float headTrackPitch = Mth.clamp(-headPitchDeg * Mth.DEG_TO_RAD * 0.45f, -0.30f, 0.30f);
        blender.movementPose.getOrCreate("head").addRot(headTrackPitch, headTrackYaw, 0.0f);

        // Layer 2 (combat, 4t): acoustic listen scan, pounce windup, strike, recovery
        boolean combatActive = behaviorState == SeismicHunterEntity.STATE_LISTEN
                || behaviorState == SeismicHunterEntity.STATE_POUNCE_WINDUP
                || behaviorState == SeismicHunterEntity.STATE_POUNCE_STRIKE
                || behaviorState == SeismicHunterEntity.STATE_RECOVER;
        switch (behaviorState) {
            case SeismicHunterEntity.STATE_LISTEN -> {
                CLIP_LISTEN_SCAN.evaluateAtTime(stateElapsed, blender.combatPose);
                float echolocationQuiver = Mth.sin(ageSec * 42.0f) * 0.05f;
                blender.combatPose.getOrCreate("head_sensor").addRot(0.0f, 0.0f, echolocationQuiver);
                blender.combatPose.getOrCreate("tail").setRot(0.10f, Mth.sin(ageSec * 14.0f) * 0.14f, 0.0f);
            }
            case SeismicHunterEntity.STATE_POUNCE_WINDUP -> {
                CLIP_POUNCE_WINDUP.evaluateAtTime(stateElapsed, blender.combatPose);
                float coilTremor = EntityKeyframeAnimator.smoothstep(4.0f, 10.0f, stateElapsed) * Mth.sin(ageSec * 46.0f) * 0.03f;
                blender.combatPose.getOrCreate("body").addRot(coilTremor, 0.0f, coilTremor * 0.6f);
            }
            case SeismicHunterEntity.STATE_POUNCE_STRIKE -> {
                CLIP_POUNCE_STRIKE.evaluateAtTime(stateElapsed, blender.combatPose);
            }
            case SeismicHunterEntity.STATE_RECOVER -> {
                CLIP_RECOVER.evaluateAtTime(stateElapsed, blender.combatPose);
            }
            default -> {
            }
        }

        // Layer 3 (flinch, 2t additive): agile spine & head recoil on damage
        boolean flinchActive = flinchElapsed >= 0.0f && flinchElapsed <= 6.5f;
        if (flinchActive) {
            CLIP_HURT_FLINCH.evaluateAtTime(flinchElapsed, blender.flinchPose);
        }

        boolean sameFrame = mem.initialized && Math.abs(ageSec - blender.lastAgeSec) <= 1.0e-5f;
        float dtTicks = !mem.initialized
                ? 1.0f
                : (sameFrame || hitstopActive ? 0.0f : Mth.clamp((ageSec - blender.lastAgeSec) * 20.0f, 0.0f, 2.5f));
        PoseMap target = blender.composite(dtTicks, combatActive && dyingProgress <= 0.001f, flinchActive && dyingProgress <= 0.001f);
        if (dyingProgress > 0.001f) {
            float sink = EntityKeyframeAnimator.easeOutCubic(dyingProgress);
            target.getOrCreate("body").addPos(0.0f, -3.5f * sink, 0.0f).addRot(0.18f * sink, 0.0f, 0.0f);
            target.getOrCreate("head").addRot(0.28f * sink, 0.0f, 0.0f);
            target.getOrCreate("tail").addRot(-0.24f * sink, 0.0f, 0.0f);
            target.getOrCreate("leg_fl").addRot(0.0f, 0.0f, 0.72f * sink);
            target.getOrCreate("leg_bl").addRot(0.0f, 0.0f, 0.72f * sink);
            target.getOrCreate("leg_fr").addRot(0.0f, 0.0f, -0.72f * sink);
            target.getOrCreate("leg_br").addRot(0.0f, 0.0f, -0.72f * sink);
        } else if (staggered) {
            float wobble = Mth.sin(ageSec * 34.0f) * 0.055f;
            target.getOrCreate("body").addPos(0.0f, -1.6f, 0.0f).addRot(0.16f, 0.0f, wobble);
            target.getOrCreate("head").addRot(0.24f, -wobble * 1.5f, 0.0f);
            target.getOrCreate("tail").addRot(-0.18f, wobble * 1.2f, 0.0f);
        }
        float bodyYawVel = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.BODY_YAW_VEL, 0.0f);
        if (!sameFrame && !hitstopActive) {
            float dtSec = Math.max(0.001f, dtTicks / 20.0f);
            mem.laggedTurnRad = EntityKeyframeAnimator.dampAngleRad(
                    mem.laggedTurnRad, Mth.clamp(bodyYawVel * 1.70f, -0.44f, 0.44f), 11.0f, dtSec
            );
        }
        target.getOrCreate("head").addRot(0.0f, -mem.laggedTurnRad * 0.42f, 0.0f);
        target.getOrCreate("tail").addRot(0.0f, mem.laggedTurnRad * 0.95f, mem.laggedTurnRad * 0.25f);

        if (mem.initialized) {
            BoneHierarchy.propagateChainFollowThrough(target, blender.previousFinalPose, HEAD_CHAIN, 0.26f, 0.56f);
            BoneHierarchy.propagateChainFollowThrough(target, blender.previousFinalPose, TAIL_CHAIN, 0.32f, 0.62f);
        }

        if (!mem.initialized) {
            mem.smoothedPose.copyFrom(target);
            blender.previousFinalPose.copyFrom(target);
            blender.lastAgeSec = ageSec;
            mem.initialized = true;
            EntityKeyframeAnimator.applyToBoneSnapshots(snapshots, mem.smoothedPose, false);
        } else {
            if (!sameFrame && !hitstopActive) {
                blender.previousFinalPose.copyFrom(mem.smoothedPose);
                blender.lastAgeSec = ageSec;
            }
            float dtSec = Math.max(0.001f, dtTicks / 20.0f);
            float rate = (behaviorState == SeismicHunterEntity.STATE_POUNCE_STRIKE
                    || behaviorState == SeismicHunterEntity.STATE_LISTEN) ? 18.0f : 10.5f;
            float alpha = EntityKeyframeAnimator.dampAlpha(rate, dtSec);
            EntityKeyframeAnimator.stepAndApplyToBoneSnapshots(
                    snapshots, target, mem.smoothedPose, alpha, alpha, hitstopActive || sameFrame, false
            );
        }
    }

    private static void applyPredatoryStalkGait(PoseMap target, float phase, float walkSpeed, boolean stalking) {
        float w = EntityKeyframeAnimator.clamp01(walkSpeed);
        float amp = (stalking ? 0.68f : 0.54f) * w;
        float strideA = Mth.sin(phase) * amp;
        float strideB = -strideA;
        float liftA = Math.max(0.0f, Mth.cos(phase)) * (stalking ? 0.90f : 0.65f) * w;
        float liftB = Math.max(0.0f, -Mth.cos(phase)) * (stalking ? 0.90f : 0.65f) * w;

        target.getOrCreate("leg_fl").addPos(0.0f, liftA, 0.0f).addRot(strideA, 0.0f, 0.0f);
        target.getOrCreate("leg_br").addPos(0.0f, liftA, 0.0f).addRot(strideA, 0.0f, 0.0f);
        target.getOrCreate("leg_fr").addPos(0.0f, liftB, 0.0f).addRot(strideB, 0.0f, 0.0f);
        target.getOrCreate("leg_bl").addPos(0.0f, liftB, 0.0f).addRot(strideB, 0.0f, 0.0f);

        float bob = Math.abs(Mth.sin(phase)) * (stalking ? 0.72f : 0.48f) * w;
        BonePose body = target.getOrCreate("body");
        body.addPos(0.0f, bob, 0.0f);
        body.addRot(0.0f, Mth.cos(phase) * 0.06f * w, Mth.sin(phase) * 0.06f * w);

        target.getOrCreate("tail").setRot(0.10f, Mth.cos(phase) * (stalking ? 0.28f : 0.18f) * w, 0.0f);
    }

    /** Entity ids restart in every world; clears per-entity rig memory so a new mob never inherits an old pose. */
    public static void resetClientState() {
        RIG_MEMORIES.clear();
    }
}
