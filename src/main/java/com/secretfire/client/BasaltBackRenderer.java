package com.secretfire.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.secretfire.client.EntityKeyframeAnimator.BoneHierarchy;
import com.secretfire.client.EntityKeyframeAnimator.BonePose;
import com.secretfire.client.EntityKeyframeAnimator.KeyframeClip;
import com.secretfire.client.EntityKeyframeAnimator.PoseMap;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.entity.BasaltBackEntity;
import com.secretfire.entity.SecretFireCreatureBase;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hierarchical keyframe renderer for Bazalt Sirt ({@link BasaltBackEntity}) powered by {@link EntityKeyframeAnimator}:
 * - Heavy rock footsteps with staggered stone impact compression and chassis sway.
 * - Dorsal basalt plates gently rising and falling with breathing via hierarchical bone follow-through.
 * - Crouch-and-slam tremor strike ({@code STATE_TREMOR_WINDUP} -> {@code STATE_TREMOR_SLAM}) and straight-line ram.
 */
public final class BasaltBackRenderer extends EntityRenderer<BasaltBackEntity, BasaltBackRenderer.BasaltBackRenderState> {

    private static final Identifier BASALT_TEX =
            Identifier.withDefaultNamespace("textures/block/basalt_side.png");
    private static final Identifier SMOOTH_BASALT_TEX =
            Identifier.withDefaultNamespace("textures/block/smooth_basalt.png");

    private static final List<String> DORSAL_CHAIN = List.of("pelvis", "torso", "dorsal_mid", "dorsal_crown");

    private static final BoneHierarchy HIERARCHY = BoneHierarchy.builder()
            .addRoot("root", 0.0f, 0.0f, 0.0f)
            .addBone("leg_fr", "root", -5.8f, 6.5f, 6.2f)
            .addBone("leg_fl", "root", 5.8f, 6.5f, 6.2f)
            .addBone("leg_br", "root", -5.8f, 6.5f, -6.2f)
            .addBone("leg_bl", "root", 5.8f, 6.5f, -6.2f)
            .addBone("pelvis", "root", 0.0f, 6.0f, 0.0f)
            .addBone("torso", "pelvis", 0.0f, 0.0f, 0.0f)
            .addBone("dorsal_mid", "torso", 0.0f, 5.5f, 0.0f)
            .addBone("dorsal_crown", "dorsal_mid", 0.0f, 3.7f, 0.0f)
            .addBone("plate_right", "torso", -8.75f, 2.6f, 0.0f)
            .addBone("plate_left", "torso", 8.75f, 2.6f, 0.0f)
            .addBone("head", "torso", 0.0f, 2.4f, 9.2f)
            .build();

    private static final KeyframeClip CLIP_DORMANT = KeyframeClip.builder(4.0f)
            .loop(true)
            .catmullRom()
            .posCatmull("pelvis", 0.0f, 0.0f, -4.8f, 0.0f)
            .posCatmull("pelvis", 2.0f, 0.0f, -4.72f, 0.0f)
            .posCatmull("pelvis", 4.0f, 0.0f, -4.8f, 0.0f)
            .posCatmull("dorsal_mid", 0.0f, 0.0f, -0.25f, 0.0f)
            .posCatmull("dorsal_mid", 2.0f, 0.0f, -0.15f, 0.0f)
            .posCatmull("dorsal_mid", 4.0f, 0.0f, -0.25f, 0.0f)
            .posCatmull("leg_fr", 0.0f, 0.0f, -3.3f, 0.0f)
            .posCatmull("leg_fl", 0.0f, 0.0f, -3.3f, 0.0f)
            .posCatmull("leg_br", 0.0f, 0.0f, -3.3f, 0.0f)
            .posCatmull("leg_bl", 0.0f, 0.0f, -3.3f, 0.0f)
            .rotCatmullDeg("head", 0.0f, 16.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_RAM_WINDUP = KeyframeClip.builder(14.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("pelvis", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("pelvis", 10.0f, 0.0f, -1.9f, -1.2f)
            .posCatmull("pelvis", 14.0f, 0.0f, -1.8f, -1.4f)
            .rotCatmullDeg("torso", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("torso", 10.0f, 8.0f, 0.0f, 0.0f)
            .rotCatmullDeg("torso", 14.0f, 10.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 0.0f, 4.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 14.0f, 22.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 5.0f, -26.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 7.0f, 6.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 14.0f, 0.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_RAM_RECOVERY = KeyframeClip.builder(18.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("pelvis", 0.0f, 0.0f, -1.6f, 0.8f)
            .posCatmull("pelvis", 6.0f, 0.0f, -2.1f, 0.4f)
            .posCatmull("pelvis", 18.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("torso", 0.0f, 12.0f, 0.0f, 0.0f)
            .rotCatmullDeg("torso", 18.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 0.0f, 18.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 18.0f, 4.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_TREMOR_WINDUP = KeyframeClip.builder(14.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("pelvis", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("pelvis", 4.0f, 0.0f, -1.5f, 0.0f)
            .posCatmull("pelvis", 11.0f, 0.0f, 2.2f, -0.8f)
            .posCatmull("pelvis", 14.0f, 0.0f, 2.4f, -0.9f)
            .rotCatmullDeg("torso", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("torso", 4.0f, 6.0f, 0.0f, 0.0f)
            .rotCatmullDeg("torso", 11.0f, -13.0f, 0.0f, 0.0f)
            .rotCatmullDeg("torso", 14.0f, -14.0f, 0.0f, 0.0f)
            .posCatmull("dorsal_mid", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("dorsal_mid", 12.0f, 0.0f, 0.85f, 0.0f)
            .posCatmull("dorsal_crown", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("dorsal_crown", 12.0f, 0.0f, 0.95f, 0.0f)
            .rotCatmullDeg("head", 0.0f, 4.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 12.0f, -16.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 12.0f, -24.0f, 0.0f, -10.0f)
            .rotCatmullDeg("leg_fl", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fl", 12.0f, -24.0f, 0.0f, 10.0f)
            .build();

    private static final KeyframeClip CLIP_TREMOR_SLAM = KeyframeClip.builder(18.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("pelvis", 0.0f, 0.0f, 2.4f, -0.9f)
            .posCatmull("pelvis", 4.0f, 0.0f, -3.2f, 0.6f)
            .posCatmull("pelvis", 8.0f, 0.0f, -2.5f, 0.3f)
            .posCatmull("pelvis", 18.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("torso", 0.0f, -14.0f, 0.0f, 0.0f)
            .rotCatmullDeg("torso", 4.0f, 10.0f, 0.0f, 0.0f)
            .rotCatmullDeg("torso", 8.0f, 5.0f, 0.0f, 0.0f)
            .rotCatmullDeg("torso", 18.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("dorsal_mid", 0.0f, 0.0f, 0.85f, 0.0f)
            .posCatmull("dorsal_mid", 4.0f, 0.0f, -0.35f, 0.0f)
            .posCatmull("dorsal_mid", 7.0f, 0.0f, 0.55f, 0.0f)
            .posCatmull("dorsal_mid", 18.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("dorsal_crown", 0.0f, 0.0f, 0.95f, 0.0f)
            .posCatmull("dorsal_crown", 4.5f, 0.0f, -0.40f, 0.0f)
            .posCatmull("dorsal_crown", 8.0f, 0.0f, 0.70f, 0.0f)
            .posCatmull("dorsal_crown", 18.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 0.0f, -16.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 4.0f, 20.0f, 0.0f, 0.0f)
            .rotCatmullDeg("head", 18.0f, 4.0f, 0.0f, 0.0f)
            .posCatmull("leg_fr", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("leg_fr", 4.0f, 0.0f, -2.2f, 0.0f)
            .posCatmull("leg_fr", 18.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("leg_fl", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("leg_fl", 4.0f, 0.0f, -2.2f, 0.0f)
            .posCatmull("leg_fl", 18.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("leg_br", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("leg_br", 4.0f, 0.0f, -2.0f, 0.0f)
            .posCatmull("leg_br", 18.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("leg_bl", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("leg_bl", 4.0f, 0.0f, -2.0f, 0.0f)
            .posCatmull("leg_bl", 18.0f, 0.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_HURT_FLINCH =
            EntityKeyframeAnimator.buildHurtFlinchClip("torso", "head", -8.0f, -14.0f, 10.0f);

    private static final List<String> LATERAL_PLATES_CHAIN = List.of("torso", "plate_left", "plate_right");
    private static final Map<Integer, EntityKeyframeAnimator.YawVelTracker> YAW_TRACKERS = new ConcurrentHashMap<>();
    private static final Map<Integer, RigMemory> RIG_MEMORIES = new ConcurrentHashMap<>();
    private static final ThreadLocal<PoseStack> TL_HIERARCHY_POSE = ThreadLocal.withInitial(PoseStack::new);

    private static final class RigMemory {
        final EntityKeyframeAnimator.ThreeLayerBlender blender = new EntityKeyframeAnimator.ThreeLayerBlender();
        final PoseMap smoothedPose = new PoseMap();
        float laggedTurnRad = 0.0f;
        boolean initialized = false;
    }

    public BasaltBackRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.78f;
        this.shadowStrength = 0.80f;
    }

    @Override
    public BasaltBackRenderState createRenderState() {
        return new BasaltBackRenderState();
    }

    @Override
    public void extractRenderState(BasaltBackEntity entity, BasaltBackRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        boolean hitstopActive = CombatFeelManager.isHitstopFrozen();
        float pt = hitstopActive ? CombatFeelManager.adjustPartialTick(partialTick) : partialTick;
        state.entityId = entity.getId();
        state.worldOrigin = entity.getPosition(pt);
        state.bodyRot = Mth.rotLerp(pt, entity.yBodyRotO, entity.yBodyRot);
        float headRot = Mth.rotLerp(pt, entity.yHeadRotO, entity.yHeadRot);
        state.headYaw = Mth.wrapDegrees(headRot - state.bodyRot);
        state.headPitch = Mth.clamp(Mth.lerp(pt, entity.xRotO, entity.getXRot()), -28.0f, 28.0f);
        state.walkPos = entity.getRenderWalkPos(pt);
        state.walkSpeed = entity.getRenderWalkWeight(pt);
        state.behaviorState = entity.getBehaviorState();
        state.backCracked = entity.isBackCracked();
        state.hurtOverlay = entity.hurtTime > 0 && !entity.isDyingCollapse();
        state.ageSec = (entity.tickCount + pt) / 20.0f;
        state.stateElapsedTicks = Math.max(0.0f, (entity.tickCount - entity.getStateStartTick()) + pt);
        state.flinchElapsedTicks = entity.getRenderFlinchElapsedTicks(pt);
        state.hitstopActive = hitstopActive;
        state.attackPhase = entity.getAttackPhase();
        state.stateTick = entity.getStateTick();
        state.staggered = entity.isCreatureStaggered();
        state.dyingProgress = entity.getRenderDeathProgress(pt);
        state.weakpointOpen = entity.isExposedWeakpointActive() || entity.isBackCracked();
        state.activeAttackId = entity.getActiveAttackId();
        state.bodyYawVel = YAW_TRACKERS.computeIfAbsent(entity.getId(), id -> new EntityKeyframeAnimator.YawVelTracker())
                .sample(entity.tickCount, state.bodyRot, hitstopActive);
        EntityKeyframeAnimator.pruneMap(YAW_TRACKERS, 64, entity.getId());
    }

    @Override
    public void submit(
            BasaltBackRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState cameraRenderState
    ) {
        super.submit(state, poseStack, collector, cameraRenderState);

        RigMemory mem = RIG_MEMORIES.computeIfAbsent(state.entityId, id -> new RigMemory());
        EntityKeyframeAnimator.pruneMap(RIG_MEMORIES, 64, state.entityId);

        boolean sameFrame = mem.initialized && Math.abs(state.ageSec - mem.blender.lastAgeSec) <= 1.0e-5f;
        float dtTicks = !mem.initialized
                ? 1.0f
                : (sameFrame || state.hitstopActive ? 0.0f : Mth.clamp((state.ageSec - mem.blender.lastAgeSec) * 20.0f, 0.0f, 2.5f));
        PoseMap target = evaluateThreeLayerPose(state, mem.blender, dtTicks);
        if (!sameFrame && !state.hitstopActive) {
            float dtSec = Math.max(0.001f, dtTicks / 20.0f);
            mem.laggedTurnRad = EntityKeyframeAnimator.dampAngleRad(
                    mem.laggedTurnRad, Mth.clamp(state.bodyYawVel * 1.35f, -0.30f, 0.30f), 7.5f, dtSec
            );
        }
        target.getOrCreate("dorsal_mid").addRot(0.0f, mem.laggedTurnRad * 0.45f, -mem.laggedTurnRad * 0.25f);
        target.getOrCreate("dorsal_crown").addRot(0.0f, mem.laggedTurnRad * 0.65f, -mem.laggedTurnRad * 0.35f);
        if (mem.initialized) {
            BoneHierarchy.propagateChainFollowThrough(target, mem.blender.previousFinalPose, DORSAL_CHAIN, 0.26f, 0.60f);
            BoneHierarchy.propagateChainFollowThrough(target, mem.blender.previousFinalPose, LATERAL_PLATES_CHAIN, 0.22f, 0.56f);
        }

        if (!mem.initialized) {
            mem.smoothedPose.copyFrom(target);
            mem.blender.previousFinalPose.copyFrom(target);
            mem.blender.lastAgeSec = state.ageSec;
            mem.initialized = true;
        } else if (!state.hitstopActive && !sameFrame) {
            mem.blender.previousFinalPose.copyFrom(mem.smoothedPose);
            mem.blender.lastAgeSec = state.ageSec;
            float dtSec = Math.max(0.001f, dtTicks / 20.0f);
            float rate = (state.behaviorState == BasaltBackEntity.STATE_TREMOR_SLAM
                    || state.behaviorState == BasaltBackEntity.STATE_RAM_CHARGE) ? 16.5f : 9.0f;
            float alpha = EntityKeyframeAnimator.dampAlpha(rate, dtSec);
            mem.smoothedPose.stepTowards(target, alpha, alpha);
        }

        final PoseMap activePose = mem.smoothedPose;
        final boolean dormant = state.behaviorState == BasaltBackEntity.STATE_DORMANT;
        final int overlay = OverlayTexture.pack(0.0f, state.hurtOverlay);
        final float emissiveFade = 1.0f - EntityKeyframeAnimator.smoothstep(0.0f, 0.85f, state.dyingProgress);

        poseStack.pushPose();
        try {
            poseStack.mulPose(new Matrix4f().rotationY((float) Math.toRadians(-state.bodyRot)));
            // Subtle squash-and-stretch recoil when slamming ground in TREMOR_SLAM
            if (state.behaviorState == BasaltBackEntity.STATE_TREMOR_SLAM && state.stateElapsedTicks < 6.0f && state.dyingProgress <= 0.001f) {
                float slamRecoil = 1.0f - EntityKeyframeAnimator.easeOutCubic(state.stateElapsedTicks / 6.0f);
                float xzScale = 1.0f + 0.055f * slamRecoil;
                float yScale = 1.0f - 0.075f * slamRecoil;
                poseStack.scale(xzScale / 16.0f, yScale / 16.0f, xzScale / 16.0f);
            } else {
                poseStack.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
            }

            // Pass 1: Layered Basalt Carapace, Dorsal Plates & Heavy Legs via BoneHierarchy
            collector.submitCustomGeometry(poseStack, RenderTypes.entityCutout(BASALT_TEX), (basePose, vc) -> {
                PoseStack s = TL_HIERARCHY_POSE.get();
                s.last().pose().set(basePose.pose());
                s.last().normal().set(basePose.normal());
                EntityKeyframeAnimator.renderHierarchyWithPoseStack(HIERARCHY, activePose, s, bone -> {
                    switch (bone) {
                        case "leg_fr", "leg_fl", "leg_br", "leg_bl" ->
                                emitBox(s.last(), vc, -2.2f, -6.5f, -2.2f, 2.2f, 1.0f, 2.2f, 210, 210, 214, state.lightCoords, overlay);
                        case "torso" ->
                                emitBox(s.last(), vc, -8.5f, 0.0f, -9.5f, 8.5f, 5.5f, 9.5f, 235, 235, 238, state.lightCoords, overlay);
                        case "dorsal_mid" ->
                                emitBox(s.last(), vc, -6.8f, 0.0f, -7.6f, 6.8f, 3.7f, 7.2f, 220, 220, 225, state.lightCoords, overlay);
                        case "dorsal_crown" -> {
                            if (!state.backCracked) {
                                emitBox(s.last(), vc, -4.4f, 0.0f, -5.2f, 4.4f, 2.6f, 4.6f, 205, 205, 212, state.lightCoords, overlay);
                            } else {
                                // Dark basalt rim surrounding the cracked dorsal core socket
                                emitBox(s.last(), vc, -2.8f, -0.2f, -3.6f, 2.8f, 0.55f, 3.2f, 74, 72, 78, state.lightCoords, overlay);
                            }
                        }
                        case "head" ->
                                emitBox(s.last(), vc, -4.6f, -2.4f, -1.0f, 4.6f, 3.0f, 5.2f, 196, 196, 202, state.lightCoords, overlay);
                        default -> {
                        }
                    }
                });
            });

            // Pass 2: Smooth Basalt lateral dorsal plates breathing and flexing with hierarchy
            collector.submitCustomGeometry(poseStack, RenderTypes.entityCutout(SMOOTH_BASALT_TEX), (basePose, vc) -> {
                PoseStack s = TL_HIERARCHY_POSE.get();
                s.last().pose().set(basePose.pose());
                s.last().normal().set(basePose.normal());
                EntityKeyframeAnimator.renderHierarchyWithPoseStack(HIERARCHY, activePose, s, bone -> {
                    if ("plate_right".equals(bone) || "plate_left".equals(bone)) {
                        emitBox(s.last(), vc, -0.45f, -1.8f, -6.5f, 0.45f, 1.8f, 6.5f, 225, 225, 230, state.lightCoords, overlay);
                    }
                });
            });

            // Pass 3: Dedicated Iris-safe emissive magma core & glowing eyes (skipped on shadow pass, bloom-clamped)
            if (!IrisCompat.isRenderingShadowPass() && emissiveFade > 0.04f && (state.backCracked || !dormant)) {
                final float irisBloomCap = IrisCompat.isShaderPackInUse() ? 0.84f : 1.0f;
                final float corePulse = 0.82f + 0.18f * Mth.sin(state.ageSec * 4.2f);
                collector.order(1).submitCustomGeometry(poseStack, RenderTypes.entityTranslucentEmissive(CosmicTextures.WHITE_PIXEL), (basePose, vc) -> {
                    PoseStack s = TL_HIERARCHY_POSE.get();
                    s.last().pose().set(basePose.pose());
                    s.last().normal().set(basePose.normal());
                    EntityKeyframeAnimator.renderHierarchyWithPoseStack(HIERARCHY, activePose, s, bone -> {
                        if ("dorsal_crown".equals(bone) && state.backCracked) {
                            int alpha = Mth.clamp(Math.round(emissiveFade * corePulse * 235.0f * irisBloomCap), 8, 240);
                            int r = Math.round(Mth.lerp(corePulse, 232.0f, 255.0f));
                            int g = Math.round(Mth.lerp(corePulse, 138.0f, 198.0f));
                            int b = Math.round(Mth.lerp(corePulse, 48.0f, 92.0f));
                            emitBoxAlpha(s.last(), vc, -2.1f, -0.35f, -3.05f, 2.1f, 0.95f, 2.65f, r, g, b, alpha, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
                        } else if ("head".equals(bone) && !dormant) {
                            int alpha = Mth.clamp(Math.round(emissiveFade * 230.0f * irisBloomCap), 8, 235);
                            emitBoxAlpha(s.last(), vc, -2.8f, 0.2f, 5.06f, 2.8f, 0.9f, 5.32f, 255, 166, 52, alpha, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
                        }
                    });
                });
            }
        } finally {
            poseStack.popPose();
        }

        if (state.worldOrigin != null) {
            BossTelegraphRenderer.submitGroundTelegraph(
                    state.worldOrigin,
                    state.bodyRot,
                    state.attackPhase,
                    state.stateTick,
                    state.activeAttackId,
                    "basalt_back",
                    poseStack,
                    collector
            );
            if (BossDebugRenderer.isEnabled()) {
                BossDebugRenderer.submitCreatureDebugOverlay(
                        state.entityId,
                        state.worldOrigin,
                        state.bodyRot,
                        state.attackPhase,
                        state.stateTick,
                        state.weakpointOpen,
                        state.activeAttackId,
                        "basalt_back",
                        1.25f,
                        2.8f,
                        poseStack,
                        collector
                );
            }
        }
    }

    private static PoseMap evaluateThreeLayerPose(
            BasaltBackRenderState state,
            EntityKeyframeAnimator.ThreeLayerBlender blender,
            float dtTicks
    ) {
        blender.movementPose.resetAll();
        blender.combatPose.resetAll();
        blender.flinchPose.resetAll();

        // Layer 1 (movement, 8t): dormant repose or heavy dorsal-breathing walk cycle
        if (state.behaviorState == BasaltBackEntity.STATE_DORMANT) {
            CLIP_DORMANT.evaluateAtTime(state.ageSec, blender.movementPose);
        } else {
            float headYawRad = Mth.clamp(-state.headYaw * Mth.DEG_TO_RAD * 0.45f, -0.38f, 0.38f);
            float headPitchRad = Mth.clamp(-state.headPitch * Mth.DEG_TO_RAD * 0.35f, -0.22f, 0.22f);
            blender.movementPose.getOrCreate("head").setRot(4.0f * Mth.DEG_TO_RAD + headPitchRad, headYawRad, 0.0f);
            applyDorsalBreathing(blender.movementPose, state.ageSec, 1.0f);
            if (state.walkSpeed > 0.01f) {
                applyHeavyRockFootsteps(blender.movementPose, state.walkPos * 3.8f, state.walkSpeed);
            }
        }

        // Layer 2 (combat, 4t): heavy basalt ram or tremor slam
        boolean combatActive = state.behaviorState == BasaltBackEntity.STATE_RAM_WINDUP
                || state.behaviorState == BasaltBackEntity.STATE_RAM_CHARGE
                || state.behaviorState == BasaltBackEntity.STATE_RAM_RECOVERY
                || state.behaviorState == BasaltBackEntity.STATE_TREMOR_WINDUP
                || state.behaviorState == BasaltBackEntity.STATE_TREMOR_SLAM;
        switch (state.behaviorState) {
            case BasaltBackEntity.STATE_RAM_WINDUP ->
                    CLIP_RAM_WINDUP.evaluateAtTime(state.stateElapsedTicks, blender.combatPose);
            case BasaltBackEntity.STATE_RAM_CHARGE -> {
                float gallop = state.ageSec * 14.0f;
                float drive = Mth.sin(gallop);
                blender.combatPose.getOrCreate("pelvis").setPos(0.0f, Math.abs(drive) * 0.65f, 0.0f);
                blender.combatPose.getOrCreate("torso").setRotDeg(10.0f + drive * 4.0f, 0.0f, Mth.cos(gallop) * 3.5f);
                blender.combatPose.getOrCreate("head").setRotDeg(18.0f, 0.0f, 0.0f);
                blender.combatPose.getOrCreate("leg_fr").setRot(drive * 0.56f, 0.0f, 0.0f);
                blender.combatPose.getOrCreate("leg_fl").setRot(drive * 0.56f, 0.0f, 0.0f);
                blender.combatPose.getOrCreate("leg_br").setRot(-drive * 0.56f, 0.0f, 0.0f);
                blender.combatPose.getOrCreate("leg_bl").setRot(-drive * 0.56f, 0.0f, 0.0f);
                applyDorsalBreathing(blender.combatPose, state.ageSec, 1.35f);
            }
            case BasaltBackEntity.STATE_RAM_RECOVERY -> {
                CLIP_RAM_RECOVERY.evaluateAtTime(state.stateElapsedTicks, blender.combatPose);
                applyDorsalBreathing(blender.combatPose, state.ageSec, 1.15f);
            }
            case BasaltBackEntity.STATE_TREMOR_WINDUP -> {
                CLIP_TREMOR_WINDUP.evaluateAtTime(state.stateElapsedTicks, blender.combatPose);
                float rumble = EntityKeyframeAnimator.smoothstep(6.0f, 14.0f, state.stateElapsedTicks)
                        * Mth.sin(state.ageSec * 44.0f) * 0.03f;
                blender.combatPose.getOrCreate("dorsal_mid").addRot(rumble, 0.0f, rumble * 0.8f);
            }
            case BasaltBackEntity.STATE_TREMOR_SLAM ->
                    CLIP_TREMOR_SLAM.evaluateAtTime(state.stateElapsedTicks, blender.combatPose);
            default -> {
            }
        }

        // Layer 3 (flinch, 2t additive): heavy carapace/head recoil without halting stride
        boolean flinchActive = state.flinchElapsedTicks >= 0.0f
                && state.flinchElapsedTicks <= 6.5f
                && state.behaviorState != BasaltBackEntity.STATE_DORMANT;
        if (flinchActive) {
            CLIP_HURT_FLINCH.evaluateAtTime(state.flinchElapsedTicks, blender.flinchPose);
        }

        PoseMap out = blender.composite(dtTicks, combatActive && state.dyingProgress <= 0.001f, flinchActive && state.dyingProgress <= 0.001f);
        if (state.dyingProgress > 0.001f) {
            float sink = EntityKeyframeAnimator.easeOutCubic(state.dyingProgress);
            out.getOrCreate("torso").addPos(0.0f, -5.4f * sink, 0.0f).addRot(0.14f * sink, 0.0f, 0.0f);
            out.getOrCreate("head").addRot(0.42f * sink, 0.0f, 0.0f);
            out.getOrCreate("leg_fr").addRot(0.0f, 0.0f, -0.64f * sink);
            out.getOrCreate("leg_br").addRot(0.0f, 0.0f, -0.64f * sink);
            out.getOrCreate("leg_fl").addRot(0.0f, 0.0f, 0.64f * sink);
            out.getOrCreate("leg_bl").addRot(0.0f, 0.0f, 0.64f * sink);
        } else if (state.staggered) {
            float wobble = Mth.sin(state.ageSec * 34.0f) * 0.035f;
            out.getOrCreate("torso").addPos(0.0f, -1.8f, 0.0f).addRot(0.0f, 0.0f, wobble);
            out.getOrCreate("head").addRot(0.36f, 0.0f, 0.0f);
        }
        return out;
    }

    private static void applyDorsalBreathing(PoseMap target, float ageSec, float intensity) {
        // Gentle EASE_IN_OUT_SINE breathing cycle on dorsal basalt plates
        float breathU = 0.5f - 0.5f * Mth.cos(ageSec * 2.1f);
        float breathMid = EntityKeyframeAnimator.easeInOutSine(breathU) * 0.55f * intensity;
        float breathCrown = EntityKeyframeAnimator.easeInOutSine(0.5f - 0.5f * Mth.cos(ageSec * 2.1f - 0.55f)) * 0.42f * intensity;
        target.getOrCreate("dorsal_mid").addPos(0.0f, breathMid, 0.0f);
        target.getOrCreate("dorsal_crown").addPos(0.0f, breathCrown, 0.0f);
        target.getOrCreate("plate_right").addPos(-breathMid * 0.35f, breathMid * 0.45f, 0.0f);
        target.getOrCreate("plate_left").addPos(breathMid * 0.35f, breathMid * 0.45f, 0.0f);
    }

    private static void applyHeavyRockFootsteps(PoseMap target, float phase, float walkSpeed) {
        float w = EntityKeyframeAnimator.clamp01(walkSpeed);
        // Heavy quadruped gait: crisp diagonal plant with weight transfer
        float rawSin = Mth.sin(phase);
        float shapedA = Mth.lerp(0.45f, rawSin, Math.signum(rawSin) * EntityKeyframeAnimator.easeInCubic(Math.abs(rawSin)));
        float shapedB = -shapedA;
        float maxAngle = 30.0f * Mth.DEG_TO_RAD * w;

        float liftA = EntityKeyframeAnimator.easeOutCubic(Math.max(0.0f, Mth.cos(phase))) * 1.15f * w;
        float liftB = EntityKeyframeAnimator.easeOutCubic(Math.max(0.0f, -Mth.cos(phase))) * 1.15f * w;

        target.getOrCreate("leg_fr").setPos(0.0f, liftA, 0.0f).setRot(shapedA * maxAngle, 0.0f, 0.0f);
        target.getOrCreate("leg_bl").setPos(0.0f, liftA, 0.0f).setRot(shapedA * maxAngle, 0.0f, 0.0f);
        target.getOrCreate("leg_fl").setPos(0.0f, liftB, 0.0f).setRot(shapedB * maxAngle, 0.0f, 0.0f);
        target.getOrCreate("leg_br").setPos(0.0f, liftB, 0.0f).setRot(shapedB * maxAngle, 0.0f, 0.0f);

        // Chassis settles downward on each heavy footfall impact
        float impactThump = (1.0f - Math.abs(rawSin)) * -0.58f * w;
        BonePose pelvis = target.getOrCreate("pelvis");
        pelvis.addPos(0.0f, impactThump, 0.0f);
        pelvis.addRot(0.0f, 0.0f, rawSin * 0.065f * w);
    }

    private static void emitBox(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            int r, int g, int b,
            int light, int overlay
    ) {
        emitBoxAlpha(pose, vc, x0, y0, z0, x1, y1, z1, r, g, b, 255, light, overlay);
    }

    private static void emitBoxAlpha(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            int r, int g, int b, int a,
            int light, int overlay
    ) {
        float w = Math.abs(x1 - x0);
        float h = Math.abs(y1 - y0);
        float d = Math.abs(z1 - z0);
        float uX = Mth.clamp(w / 16.0f, 0.18f, 1.0f);
        float vY = Mth.clamp(h / 16.0f, 0.18f, 1.0f);
        float uZ = Mth.clamp(d / 16.0f, 0.18f, 1.0f);
        quad(pose, vc, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0, 0, 0, -1, r, g, b, a, uX, vY, light, overlay);
        quad(pose, vc, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1, 0, 0, 1, r, g, b, a, uX, vY, light, overlay);
        quad(pose, vc, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0, 1, 0, 0, r, g, b, a, uZ, vY, light, overlay);
        quad(pose, vc, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1, -1, 0, 0, r, g, b, a, uZ, vY, light, overlay);
        quad(pose, vc, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0, 1, 0, r, g, b, a, uX, uZ, light, overlay);
        quad(pose, vc, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, 0, -1, 0, r, g, b, a, uX, uZ, light, overlay);
    }

    private static void quad(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float nx, float ny, float nz,
            int r, int g, int b, int a,
            float uMax, float vMax,
            int light, int overlay
    ) {
        vc.addVertex(pose, x0, y0, z0).setColor(r, g, b, a).setUv(0.0f, 0.0f).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x1, y1, z1).setColor(r, g, b, a).setUv(0.0f, vMax).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x2, y2, z2).setColor(r, g, b, a).setUv(uMax, vMax).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x3, y3, z3).setColor(r, g, b, a).setUv(uMax, 0.0f).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
    }

    public static final class BasaltBackRenderState extends EntityRenderState {
        public int entityId = 0;
        public Vec3 worldOrigin = null;
        public float bodyRot = 0.0f;
        public float headYaw = 0.0f;
        public float headPitch = 0.0f;
        public float walkPos = 0.0f;
        public float walkSpeed = 0.0f;
        public int behaviorState = BasaltBackEntity.STATE_DORMANT;
        public boolean backCracked = false;
        public boolean hurtOverlay = false;
        public float ageSec = 0.0f;
        public float stateElapsedTicks = 0.0f;
        public float flinchElapsedTicks = -1.0f;
        public boolean hitstopActive = false;
        public int attackPhase = SecretFireCreatureBase.PHASE_NONE;
        public int stateTick = 0;
        public float bodyYawVel = 0.0f;
        public boolean staggered = false;
        public float dyingProgress = 0.0f;
        public boolean weakpointOpen = false;
        public String activeAttackId = "";
    }

    /** Entity ids restart in every world; clears per-entity rig memory so a new mob never inherits an old pose. */
    public static void resetClientState() {
        YAW_TRACKERS.clear();
        RIG_MEMORIES.clear();
    }
}
