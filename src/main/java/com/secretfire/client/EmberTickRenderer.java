package com.secretfire.client;

import com.geckolib.renderer.GeoEntityRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.GeoRenderer;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.renderer.layer.GeoRenderLayer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.secretfire.client.EntityKeyframeAnimator.BonePose;
import com.secretfire.client.EntityKeyframeAnimator.KeyframeClip;
import com.secretfire.client.EntityKeyframeAnimator.PoseMap;
import com.secretfire.client.EntityKeyframeAnimator.ThreeLayerBlender;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.compat.NormalBiasVertexConsumer;
import com.secretfire.entity.EmberTickEntity;
import com.secretfire.entity.SecretFireCreatureBase;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * GeckoLib 5.5.7 renderer for Ates Kenesi ({@link EmberTickEntity}) powered by a 3-layer
 * Catmull-Rom {@link ThreeLayerBlender} ({@code movement}, {@code combat}, {@code flinch}):
 * <ul>
 *   <li>Articulated skeleton: {@code root -> thorax -> abdomen -> thermal_sac},
 *       {@code head -> proboscis + left_mandible + right_mandible}, and 6 two-segment legs
 *       ({@code leg_* -> upper_leg_* -> lower_leg_*}).</li>
 *   <li>Dedicated {@link RenderTypes#entityTranslucentEmissive} overlay using
 *       {@code ember_tick_emissive.png} whose thermal pulse speeds up when locked onto a target
 *       or actively siphoning heat.</li>
 * </ul>
 */
public final class EmberTickRenderer
        extends GeoEntityRenderer<EmberTickEntity, LivingEntityRenderState> {

    private static final Identifier EMBER_TICK_EMISSIVE_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/entity/ember_tick_emissive.png");

    private static final KeyframeClip CLIP_DORMANT = KeyframeClip.builder(2.4f)
            .loop(true)
            .catmullRom()
            .posCatmull("thorax", 0.0f, 0.0f, -1.35f, 0.0f)
            .posCatmull("thorax", 1.2f, 0.0f, -1.16f, 0.0f)
            .posCatmull("thorax", 2.4f, 0.0f, -1.35f, 0.0f)
            .rotCatmullDeg("abdomen", 0.0f, -6.0f, 0.0f, 0.0f)
            .rotCatmullDeg("abdomen", 1.2f, -2.0f, 0.0f, 0.0f)
            .rotCatmullDeg("abdomen", 2.4f, -6.0f, 0.0f, 0.0f)
            .rotCatmullDeg("proboscis", 0.0f, 26.0f, 0.0f, 0.0f)
            .rotCatmullDeg("proboscis", 1.2f, 22.0f, 0.0f, 0.0f)
            .rotCatmullDeg("proboscis", 2.4f, 26.0f, 0.0f, 0.0f)
            .rotCatmullDeg("upper_leg_fl", 0.0f, 0.0f, 0.0f, 28.0f)
            .rotCatmullDeg("upper_leg_ml", 0.0f, 0.0f, 0.0f, 28.0f)
            .rotCatmullDeg("upper_leg_bl", 0.0f, 0.0f, 0.0f, 28.0f)
            .rotCatmullDeg("upper_leg_fr", 0.0f, 0.0f, 0.0f, -28.0f)
            .rotCatmullDeg("upper_leg_mr", 0.0f, 0.0f, 0.0f, -28.0f)
            .rotCatmullDeg("upper_leg_br", 0.0f, 0.0f, 0.0f, -28.0f)
            .rotCatmullDeg("lower_leg_fl", 0.0f, 0.0f, 0.0f, -34.0f)
            .rotCatmullDeg("lower_leg_ml", 0.0f, 0.0f, 0.0f, -34.0f)
            .rotCatmullDeg("lower_leg_bl", 0.0f, 0.0f, 0.0f, -34.0f)
            .rotCatmullDeg("lower_leg_fr", 0.0f, 0.0f, 0.0f, 34.0f)
            .rotCatmullDeg("lower_leg_mr", 0.0f, 0.0f, 0.0f, 34.0f)
            .rotCatmullDeg("lower_leg_br", 0.0f, 0.0f, 0.0f, 34.0f)
            .build();

    private static final KeyframeClip CLIP_IDLE_AWAKE = KeyframeClip.builder(1.6f)
            .loop(true)
            .catmullRom()
            .posCatmull("thorax", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("thorax", 0.8f, 0.0f, 0.24f, 0.0f)
            .posCatmull("thorax", 1.6f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("abdomen", 0.0f, -4.0f, 0.0f, 0.0f)
            .rotCatmullDeg("abdomen", 0.8f, 3.0f, 0.0f, 0.0f)
            .rotCatmullDeg("abdomen", 1.6f, -4.0f, 0.0f, 0.0f)
            .rotCatmullDeg("left_mandible", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("left_mandible", 0.8f, 0.0f, 10.0f, 0.0f)
            .rotCatmullDeg("left_mandible", 1.6f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("right_mandible", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("right_mandible", 0.8f, 0.0f, -10.0f, 0.0f)
            .rotCatmullDeg("right_mandible", 1.6f, 0.0f, 0.0f, 0.0f)
            .build();

    /** Attack Telegraph (7 ticks): press thorax flat to ground, coil abdomen, spread mandibles wide. */
    private static final KeyframeClip CLIP_WINDUP = KeyframeClip.builder(7.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("thorax", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("thorax", 4.5f, 0.0f, -1.25f, 1.35f)
            .posCatmull("thorax", 7.0f, 0.0f, -1.40f, 1.55f)
            .rotCatmullDeg("thorax", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("thorax", 7.0f, -14.0f, 0.0f, 0.0f)
            .rotCatmullDeg("abdomen", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("abdomen", 7.0f, 16.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 7.0f, 14.0f, 0.0f, 0.0f)
            .rotCatmullDeg("left_mandible", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("left_mandible", 7.0f, 0.0f, 26.0f, 0.0f)
            .rotCatmullDeg("right_mandible", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("right_mandible", 7.0f, 0.0f, -26.0f, 0.0f)
            .rotCatmullDeg("proboscis", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("proboscis", 7.0f, 12.0f, 0.0f, 0.0f)
            .build();

    /** Attack Strike + Recovery (11 ticks): explosive forward lunge, thrusting proboscis & snapping mandibles. */
    private static final KeyframeClip CLIP_LATCH = KeyframeClip.builder(11.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("thorax", 0.0f, 0.0f, -1.40f, 1.55f)
            .posCatmull("thorax", 3.2f, 0.0f, 0.85f, -1.85f)
            .posCatmull("thorax", 6.5f, 0.0f, 0.35f, -0.85f)
            .posCatmull("thorax", 11.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("thorax", 0.0f, -14.0f, 0.0f, 0.0f)
            .rotCatmullDeg("thorax", 3.2f, 18.0f, 0.0f, 0.0f)
            .rotCatmullDeg("thorax", 11.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("proboscis", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("proboscis", 3.5f, 0.0f, 0.0f, -1.55f)
            .posCatmull("proboscis", 7.5f, 0.0f, 0.0f, -0.90f)
            .posCatmull("proboscis", 11.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("proboscis", 0.0f, 12.0f, 0.0f, 0.0f)
            .rotCatmullDeg("proboscis", 3.5f, -6.0f, 0.0f, 0.0f)
            .rotCatmullDeg("proboscis", 11.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("left_mandible", 0.0f, 0.0f, 26.0f, 0.0f)
            .rotCatmullDeg("left_mandible", 3.2f, 0.0f, -20.0f, 0.0f)
            .rotCatmullDeg("left_mandible", 11.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("right_mandible", 0.0f, 0.0f, -26.0f, 0.0f)
            .rotCatmullDeg("right_mandible", 3.2f, 0.0f, 20.0f, 0.0f)
            .rotCatmullDeg("right_mandible", 11.0f, 0.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_HURT_FLINCH =
            EntityKeyframeAnimator.buildHurtFlinchClip("thorax", "head", -16.0f, -20.0f, 14.0f);

    private static final List<String> ABDOMEN_CHAIN = List.of("thorax", "abdomen", "thermal_sac");
    private static final List<String> HEAD_CHAIN = List.of("thorax", "head", "proboscis");
    private static final String[] LEG_SUFFIXES = {"fl", "mr", "bl", "fr", "ml", "br"};
    private static final Map<Integer, ThreeLayerBlender> BLENDERS = new ConcurrentHashMap<>();
    private static final Map<Integer, Float> LAGGED_TURN_RAD = new ConcurrentHashMap<>();

    public EmberTickRenderer(EntityRendererProvider.Context context) {
        super(context, new EmberTickModel());
        this.shadowRadius = 0.36f;
        this.shadowStrength = 0.62f;
        withRenderLayer(new EmberTickEmissiveLayer(this));
    }

    @Override
    protected float getDeathMaxRotation(GeoRenderState renderState) {
        return 0.0f;
    }

    @Override
    public int getPackedOverlay(EmberTickEntity animatable, Void relatedObject, float u, float partialTick) {
        boolean hurtFlash = animatable.hurtTime > 0 && !animatable.isDyingCollapse();
        return OverlayTexture.pack(OverlayTexture.u(u), OverlayTexture.v(hurtFlash));
    }

    @Override
    public void preRenderPass(RenderPassInfo<LivingEntityRenderState> renderPassInfo, SubmitNodeCollector collector) {
        super.preRenderPass(renderPassInfo, collector);
        if (!BossDebugRenderer.isEnabled() || !renderPassInfo.willRender()) {
            return;
        }
        GeoRenderState state = renderPassInfo.renderState();
        int entityId = state.getOrDefaultGeckolibData(EmberTickModel.ENTITY_ID, -1);
        String activeAttack = state.getOrDefaultGeckolibData(EmberTickModel.ACTIVE_ATTACK_ID, "");
        BossDebugRenderer.captureGeoCreatureBones(
                renderPassInfo, entityId, "ember_tick", activeAttack, "proboscis", "thermal_sac"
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
            int entityId = geoState.getOrDefaultGeckolibData(EmberTickModel.ENTITY_ID, -1);
            Vec3 worldPos = geoState.getOrDefaultGeckolibData(EmberTickModel.WORLD_ORIGIN, (Vec3) null);
            if (entityId >= 0 && worldPos != null) {
                float yawDeg = geoState.getOrDefaultGeckolibData(EmberTickModel.BODY_YAW_DEG, 0.0f);
                int phase = geoState.getOrDefaultGeckolibData(EmberTickModel.ATTACK_PHASE, SecretFireCreatureBase.PHASE_NONE);
                int stateTick = geoState.getOrDefaultGeckolibData(EmberTickModel.STATE_TICK, 0);
                boolean weak = geoState.getOrDefaultGeckolibData(EmberTickModel.EXPOSED_WEAKPOINT, false);
                String activeAttack = geoState.getOrDefaultGeckolibData(EmberTickModel.ACTIVE_ATTACK_ID, "");
                BossDebugRenderer.submitCreatureDebugOverlay(
                        entityId, worldPos, yawDeg, phase, stateTick, weak, activeAttack,
                        "ember_tick", 0.35f, 1.4f, poseStack, collector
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

        int entityId = state.getOrDefaultGeckolibData(EmberTickModel.ENTITY_ID, 0);
        boolean awake = state.getOrDefaultGeckolibData(EmberTickModel.AWAKE, false);
        int action = state.getOrDefaultGeckolibData(EmberTickModel.ACTION_ID, EmberTickEntity.ACTION_NONE);
        boolean targetLocked = state.getOrDefaultGeckolibData(EmberTickModel.TARGET_LOCKED, false);
        float actionElapsed = state.getOrDefaultGeckolibData(EmberTickModel.STATE_ELAPSED_TICKS, 0.0f);
        float ageSec = state.getOrDefaultGeckolibData(EmberTickModel.AGE_SEC, 0.0f);
        float walkPos = state.getOrDefaultGeckolibData(EmberTickModel.WALK_POS, 0.0f);
        float walkSpeed = state.getOrDefaultGeckolibData(EmberTickModel.WALK_SPEED, 0.0f);
        float headYawDeg = state.getOrDefaultGeckolibData(EmberTickModel.HEAD_YAW, 0.0f);
        float headPitchDeg = state.getOrDefaultGeckolibData(EmberTickModel.HEAD_PITCH, 0.0f);
        float flinchElapsed = state.getOrDefaultGeckolibData(EmberTickModel.FLINCH_ELAPSED_TICKS, -1.0f);
        boolean engorged = state.getOrDefaultGeckolibData(EmberTickModel.ENGORGED, false);
        float dyingProgress = state.getOrDefaultGeckolibData(EmberTickModel.DYING_PROGRESS, 0.0f);
        boolean hitstopActive = state.getOrDefaultGeckolibData(EmberTickModel.HITSTOP_ACTIVE, false);

        ThreeLayerBlender blender = BLENDERS.computeIfAbsent(entityId, ignored -> new ThreeLayerBlender());
        EntityKeyframeAnimator.pruneMap(BLENDERS, 64, entityId);
        float dtTicks = blender.lastAgeSec < 0.0f ? 1.0f : Mth.clamp((ageSec - blender.lastAgeSec) * 20.0f, 0.0f, 3.0f);
        boolean sameFrame = blender.initialized && dtTicks <= 1.0e-4f;
        if (!sameFrame && !hitstopActive) {
            blender.lastAgeSec = ageSec;
        }

        // Layer 1: movement (8-tick crossfade between idle and real-displacement 6-leg skitter)
        blender.movementPose.resetAll();
        if (!awake) {
            CLIP_DORMANT.evaluateAtTime(ageSec, blender.movementPose);
        } else {
            CLIP_IDLE_AWAKE.evaluateAtTime(ageSec, blender.movementPose);
            if (walkSpeed > 0.01f) {
                float phase = walkPos * 8.6f;
                float w = EntityKeyframeAnimator.clamp01(walkSpeed);
                for (int i = 0; i < LEG_SUFFIXES.length; i++) {
                    String sfx = LEG_SUFFIXES[i];
                    boolean groupA = i < 3;
                    float sign = groupA ? 1.0f : -1.0f;
                    boolean leftSide = sfx.endsWith("l");
                    float swing = Mth.sin(phase) * sign;
                    float lift = Math.max(0.0f, Mth.cos(phase) * sign);
                    float kneeFlex = EntityKeyframeAnimator.easeOutCubic(lift);

                    blender.movementPose.getOrCreate("leg_" + sfx)
                            .setRot(swing * 0.10f * w, swing * 0.56f * w, (leftSide ? 1.0f : -1.0f) * lift * 0.22f * w);
                    blender.movementPose.getOrCreate("upper_leg_" + sfx)
                            .setRot(0.0f, 0.0f, (leftSide ? 1.0f : -1.0f) * kneeFlex * 0.42f * w);
                    blender.movementPose.getOrCreate("lower_leg_" + sfx)
                            .setRot(0.0f, 0.0f, (leftSide ? -1.0f : 1.0f) * kneeFlex * 0.52f * w);
                }
                BonePose thorax = blender.movementPose.getOrCreate("thorax");
                thorax.addPos(0.0f, Math.abs(Mth.sin(phase)) * 0.36f * w, 0.0f);
                thorax.addRot(0.06f * w, 0.0f, Mth.cos(phase) * 0.085f * w);
                blender.movementPose.getOrCreate("abdomen").addRot(-0.04f * w, Mth.sin(phase) * 0.08f * w, 0.0f);
            }
            float yawFactor = targetLocked ? 0.70f : 0.45f;
            float pitchFactor = targetLocked ? 0.55f : 0.38f;
            float yawRad = Mth.clamp(-headYawDeg * Mth.DEG_TO_RAD * yawFactor, -0.50f, 0.50f);
            float pitchRad = Mth.clamp(-headPitchDeg * Mth.DEG_TO_RAD * pitchFactor, -0.32f, 0.32f);
            blender.movementPose.getOrCreate("head").addRot(pitchRad, yawRad, 0.0f);
        }

        // Layer 2: combat (4-tick transition for Wake-up / Telegraph windup -> Strike/Latch)
        boolean combatActive = awake && (action == EmberTickEntity.ACTION_WAKE_UP
                || action == EmberTickEntity.ACTION_WINDUP
                || action == EmberTickEntity.ACTION_LATCH);
        if (action == EmberTickEntity.ACTION_WAKE_UP) {
            float wakeT = EntityKeyframeAnimator.easeOutCubic(EntityKeyframeAnimator.clamp01(actionElapsed / 8.0f));
            blender.combatPose.getOrCreate("thorax").addPos(0.0f, Mth.lerp(wakeT, -1.2f, 0.35f), 0.0f)
                    .addRot(Mth.lerp(wakeT, 0.18f, -0.06f), 0.0f, 0.0f);
            blender.combatPose.getOrCreate("head").addRot(Mth.lerp(wakeT, 0.25f, -0.10f), 0.0f, 0.0f);
            blender.combatPose.getOrCreate("abdomen").addRot(Mth.lerp(wakeT, -0.14f, 0.06f), 0.0f, 0.0f);
        } else if (action == EmberTickEntity.ACTION_WINDUP) {
            CLIP_WINDUP.evaluateAtTime(actionElapsed, blender.combatPose);
        } else if (action == EmberTickEntity.ACTION_LATCH) {
            CLIP_LATCH.evaluateAtTime(actionElapsed, blender.combatPose);
        }

        // Layer 3: flinch (2-tick transition, 6-tick additive upper-body + head recoil)
        boolean flinchActive = flinchElapsed >= 0.0f;
        if (flinchActive) {
            CLIP_HURT_FLINCH.evaluateAtTime(flinchElapsed, blender.flinchPose);
        }

        PoseMap target = blender.composite((sameFrame || hitstopActive) ? 0.0f : dtTicks, combatActive && dyingProgress <= 0.001f, flinchActive && dyingProgress <= 0.001f);

        // Organic angular turn inertia and chain follow-through for abdomen/thermal sac and proboscis
        float bodyYawVel = state.getOrDefaultGeckolibData(EmberTickModel.BODY_YAW_VEL, 0.0f);
        EntityKeyframeAnimator.pruneMap(LAGGED_TURN_RAD, 64, entityId);
        float prevTurn = LAGGED_TURN_RAD.getOrDefault(entityId, 0.0f);
        float laggedTurn = (!sameFrame && !hitstopActive)
                ? EntityKeyframeAnimator.dampAngleRad(prevTurn, Mth.clamp(bodyYawVel * 1.50f, -0.38f, 0.38f), 12.0f, Math.max(0.001f, dtTicks / 20.0f))
                : prevTurn;
        LAGGED_TURN_RAD.put(entityId, laggedTurn);
        target.getOrCreate("abdomen").addRot(0.0f, laggedTurn * 0.65f, -laggedTurn * 0.25f);
        target.getOrCreate("proboscis").addRot(0.0f, -laggedTurn * 0.40f, 0.0f);

        if (blender.initialized) {
            EntityKeyframeAnimator.BoneHierarchy.propagateChainFollowThrough(
                    target, blender.previousFinalPose, ABDOMEN_CHAIN, 0.26f, 0.58f
            );
            EntityKeyframeAnimator.BoneHierarchy.propagateChainFollowThrough(
                    target, blender.previousFinalPose, HEAD_CHAIN, 0.22f, 0.54f
            );
        }

        // Thermal sac scale pulse: swollen urgent glow when engorged, sinks cleanly during death collapse
        if (dyingProgress > 0.001f) {
            float sink = EntityKeyframeAnimator.easeOutCubic(dyingProgress);
            target.getOrCreate("thorax").addPos(0.0f, -2.1f * sink, 0.0f).addRot(0.16f * sink, 0.0f, 0.0f);
            target.getOrCreate("proboscis").addRot(0.55f * sink, 0.0f, 0.0f);
            float sacShrink = Math.max(0.45f, 1.0f - 0.50f * sink);
            target.getOrCreate("thermal_sac").setScale(sacShrink, sacShrink * 0.85f, sacShrink);
            for (String sfx : LEG_SUFFIXES) {
                float side = sfx.endsWith("l") ? 1.0f : -1.0f;
                target.getOrCreate("upper_leg_" + sfx).addRot(0.0f, 0.0f, side * 0.55f * sink);
            }
        } else {
            float sacRate = engorged ? 14.5f : ((action == EmberTickEntity.ACTION_LATCH) ? 18.0f : (targetLocked ? 11.5f : 2.6f));
            float sacWave = 0.5f + 0.5f * Mth.sin(ageSec * sacRate);
            float sacScale = engorged
                    ? (1.24f + sacWave * 0.16f)
                    : ((action == EmberTickEntity.ACTION_LATCH || targetLocked) ? (0.98f + sacWave * 0.16f) : (0.95f + sacWave * 0.08f));
            target.getOrCreate("thermal_sac").setScale(sacScale, sacScale * 1.06f, sacScale);
        }

        if (!blender.initialized) {
            blender.previousFinalPose.copyFrom(target);
            blender.initialized = true;
            EntityKeyframeAnimator.applyToBoneSnapshots(snapshots, target, false);
        } else {
            float dtSec = Math.max(0.001f, dtTicks / 20.0f);
            float alpha = EntityKeyframeAnimator.dampAlpha(combatActive ? 19.0f : 11.5f, dtSec);
            EntityKeyframeAnimator.stepAndApplyToBoneSnapshots(
                    snapshots, target, blender.previousFinalPose, alpha, alpha, hitstopActive || sameFrame, false
            );
        }
    }

    /**
     * Dedicated {@link RenderTypes#entityTranslucentEmissive} overlay for Ateş Kenesi's glowing dorsal
     * thermal sac and compound eyes. Pulse frequency and brightness accelerate on target lock or siphon.
     */
    private static final class EmberTickEmissiveLayer
            extends GeoRenderLayer<EmberTickEntity, Void, LivingEntityRenderState> {

        private EmberTickEmissiveLayer(GeoRenderer<EmberTickEntity, Void, LivingEntityRenderState> renderer) {
            super(renderer);
        }

        @Override
        public void submitRenderTask(RenderPassInfo<LivingEntityRenderState> renderPassInfo, SubmitNodeCollector collector) {
            if (!renderPassInfo.willRender() || IrisCompat.isRenderingShadowPass()) {
                return;
            }
            GeoRenderState state = renderPassInfo.renderState();
            boolean awake = state.getOrDefaultGeckolibData(EmberTickModel.AWAKE, false);
            int action = state.getOrDefaultGeckolibData(EmberTickModel.ACTION_ID, EmberTickEntity.ACTION_NONE);
            boolean targetLocked = state.getOrDefaultGeckolibData(EmberTickModel.TARGET_LOCKED, false);
            boolean engorged = state.getOrDefaultGeckolibData(EmberTickModel.ENGORGED, false);
            float dyingProgress = state.getOrDefaultGeckolibData(EmberTickModel.DYING_PROGRESS, 0.0f);
            float ageSec = state.getOrDefaultGeckolibData(EmberTickModel.AGE_SEC, 0.0f);

            float freq = engorged
                    ? 14.5f
                    : ((action == EmberTickEntity.ACTION_LATCH) ? 18.0f : (targetLocked ? 11.5f : (awake ? 3.8f : 1.8f)));
            float pulse = 0.5f + 0.5f * Mth.sin(ageSec * freq);
            float baseMin = engorged ? 0.84f : ((action == EmberTickEntity.ACTION_LATCH) ? 0.72f : (targetLocked ? 0.62f : (awake ? 0.42f : 0.24f)));
            float baseMax = engorged ? 1.00f : ((action == EmberTickEntity.ACTION_LATCH) ? 1.00f : (targetLocked ? 0.96f : (awake ? 0.74f : 0.46f)));
            float deathFade = 1.0f - EntityKeyframeAnimator.smoothstep(0.0f, 0.85f, dyingProgress);
            float alpha = Mth.clamp(Mth.lerp(pulse, baseMin, baseMax) * deathFade, 0.0f, 1.0f);
            if (alpha <= 0.02f) {
                return;
            }
            int argb = engorged
                    ? ARGB.colorFromFloat(alpha, 1.0f, 0.82f, 0.28f)
                    : ARGB.colorFromFloat(alpha, 1.0f, 0.96f, 0.88f);

            EmissiveGlowLayer.submitEmissiveModelPass(
                    renderPassInfo, collector, EMBER_TICK_EMISSIVE_TEX, argb, 0.002f
            );
        }
    }

    /** Entity ids restart in every world; clears per-entity rig memory so a new mob never inherits an old pose. */
    public static void resetClientState() {
        BLENDERS.clear();
        LAGGED_TURN_RAD.clear();
    }
}
