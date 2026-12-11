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
import com.secretfire.entity.IronSulfideCrustaceanEntity;
import com.secretfire.entity.SecretFireCreatureBase;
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
 * GeckoLib renderer for Demir-Sulfur Kabuklusu (iron_sulfide_crustacean)
 * driven by {@link EntityKeyframeAnimator}:
 * - Synchronized 6-leg metachronal tripod wave gait with counter-rolling shell inertia.
 * - Pincer / shell-lock telegraph windup (easeOutBack recoil + flared plates & mandibles).
 * - Forward lunge pincer strike (easeInExpo snap + follow-through plate inertia).
 */
public final class IronSulfideCrustaceanRenderer
        extends GeoEntityRenderer<IronSulfideCrustaceanEntity, LivingEntityRenderState> {

    private static final List<String> SHELL_CHAIN = List.of("shell_main", "shell_plates");
    private static final List<String> MANDIBLE_CHAIN = List.of("shell_main", "mandibles");

    private static final KeyframeClip CLIP_IDLE = KeyframeClip.builder(2.4f)
            .loop(true)
            .catmullRom()
            .posCatmull("shell_main", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("shell_main", 1.2f, 0.0f, -0.35f, 0.0f)
            .posCatmull("shell_main", 2.4f, 0.0f, 0.0f, 0.0f)
            .posCatmull("shell_plates", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("shell_plates", 1.2f, 0.0f, 0.45f, 0.0f)
            .posCatmull("shell_plates", 2.4f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("mandibles", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("mandibles", 1.2f, 8.0f, 0.0f, 0.0f)
            .rotCatmullDeg("mandibles", 2.4f, 0.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_WARN = KeyframeClip.builder(0.6f)
            .loop(true)
            .catmullRom()
            .rotCatmullDeg("shell_main", 0.0f, -6.0f, 0.0f, 0.0f)
            .rotCatmullDeg("shell_main", 0.3f, -11.0f, 0.0f, 0.0f)
            .rotCatmullDeg("shell_main", 0.6f, -6.0f, 0.0f, 0.0f)
            .posCatmull("shell_plates", 0.0f, 0.0f, 0.35f, 0.0f)
            .posCatmull("shell_plates", 0.3f, 0.0f, 1.05f, 0.0f)
            .posCatmull("shell_plates", 0.6f, 0.0f, 0.35f, 0.0f)
            .rotCatmullDeg("mandibles", 0.0f, 14.0f, 0.0f, 0.0f)
            .rotCatmullDeg("mandibles", 0.3f, 26.0f, 0.0f, 0.0f)
            .rotCatmullDeg("mandibles", 0.6f, 14.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_PINCER_WINDUP = KeyframeClip.builder(10.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("shell_main", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("shell_main", 7.0f, 0.0f, 0.65f, 2.2f)
            .posCatmull("shell_main", 10.0f, 0.0f, 0.55f, 2.4f)
            .rotCatmullDeg("shell_main", 0.0f, -4.0f, 0.0f, 0.0f)
            .rotCatmullDeg("shell_main", 7.0f, -13.0f, 0.0f, 0.0f)
            .rotCatmullDeg("shell_main", 10.0f, -14.0f, 0.0f, 0.0f)
            .posCatmull("shell_plates", 0.0f, 0.0f, 0.3f, 0.0f)
            .posCatmull("shell_plates", 7.0f, 0.0f, 1.35f, 0.4f)
            .posCatmull("shell_plates", 10.0f, 0.0f, 1.45f, 0.5f)
            .rotCatmullDeg("mandibles", 0.0f, 12.0f, 0.0f, 0.0f)
            .rotCatmullDeg("mandibles", 7.0f, 32.0f, 0.0f, 0.0f)
            .rotCatmullDeg("mandibles", 10.0f, 34.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_PINCER_LUNGE = KeyframeClip.builder(12.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("shell_main", 0.0f, 0.0f, 0.55f, 2.4f)
            .posCatmull("shell_main", 3.5f, 0.0f, 0.45f, -3.5f)
            .posCatmull("shell_main", 7.0f, 0.0f, -0.25f, -2.2f)
            .posCatmull("shell_main", 12.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("shell_main", 0.0f, -14.0f, 0.0f, 0.0f)
            .rotCatmullDeg("shell_main", 3.5f, 14.0f, 0.0f, 0.0f)
            .rotCatmullDeg("shell_main", 7.0f, 6.0f, 0.0f, 0.0f)
            .rotCatmullDeg("shell_main", 12.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("shell_plates", 0.0f, 0.0f, 1.45f, 0.5f)
            .posCatmull("shell_plates", 4.5f, 0.0f, 0.25f, -0.6f)
            .posCatmull("shell_plates", 12.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("mandibles", 0.0f, 34.0f, 0.0f, 0.0f)
            .rotCatmullDeg("mandibles", 3.5f, -16.0f, 0.0f, 0.0f)
            .rotCatmullDeg("mandibles", 7.0f, -6.0f, 0.0f, 0.0f)
            .rotCatmullDeg("mandibles", 12.0f, 0.0f, 0.0f, 0.0f)
            .build();

    private static final KeyframeClip CLIP_DEFENSE_LOCK = KeyframeClip.builder(7.0f)
            .loop(false)
            .catmullRom()
            .posCatmull("shell_main", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("shell_main", 5.0f, 0.0f, -2.85f, 0.0f)
            .posCatmull("shell_main", 7.0f, 0.0f, -2.80f, 0.0f)
            .posCatmull("shell_plates", 0.0f, 0.0f, 0.0f, 0.0f)
            .posCatmull("shell_plates", 7.0f, 0.0f, -0.65f, 0.0f)
            .rotCatmullDeg("leg_fl", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fl", 7.0f, 0.0f, 0.0f, 44.0f)
            .rotCatmullDeg("leg_ml", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_ml", 7.0f, 0.0f, 0.0f, 44.0f)
            .rotCatmullDeg("leg_bl", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_bl", 7.0f, 0.0f, 0.0f, 44.0f)
            .rotCatmullDeg("leg_fr", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_fr", 7.0f, 0.0f, 0.0f, -44.0f)
            .rotCatmullDeg("leg_mr", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_mr", 7.0f, 0.0f, 0.0f, -44.0f)
            .rotCatmullDeg("leg_br", 0.0f, 0.0f, 0.0f, 0.0f)
            .rotCatmullDeg("leg_br", 7.0f, 0.0f, 0.0f, -44.0f)
            .build();

    private static final KeyframeClip CLIP_HURT_FLINCH =
            EntityKeyframeAnimator.buildHurtFlinchClip("shell_main", "mandibles", -10.0f, 18.0f, 8.0f);

    private static final String[] SIX_LEGS = {
            "leg_fl", "leg_ml", "leg_bl", "leg_fr", "leg_mr", "leg_br"
    };
    private static final float[] LEG_PHASE_OFFSETS = {
            0.0f, Mth.PI, 2.0f * Mth.PI / 3.0f,
            Mth.PI, 0.0f, 5.0f * Mth.PI / 3.0f
    };

    private static final Map<Integer, RigMemory> RIG_MEMORIES = new ConcurrentHashMap<>();

    private static final class RigMemory {
        final EntityKeyframeAnimator.ThreeLayerBlender blender = new EntityKeyframeAnimator.ThreeLayerBlender();
        final PoseMap smoothedPose = new PoseMap();
        float laggedTurnRad = 0.0f;
        boolean initialized = false;
    }

    public IronSulfideCrustaceanRenderer(EntityRendererProvider.Context context) {
        super(context, new SimplePlanet9GeoModel<>("iron_sulfide_crustacean", (entity, out) -> {
            out.behaviorState = entity.getBehaviorState();
            out.subFlag = entity.isVulnerableState();
            out.stateStartTick = entity.getStateStartTick();
        }));
        this.shadowRadius = 0.72f;
        this.shadowStrength = 0.85f;
        withRenderLayer(new EmissiveGlowLayer<>(this, "iron_sulfide_crustacean", 0.90f));
    }

    @Override
    protected float getDeathMaxRotation(GeoRenderState renderState) {
        return 0.0f;
    }

    @Override
    public int getPackedOverlay(IronSulfideCrustaceanEntity animatable, Void relatedObject, float u, float partialTick) {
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
                renderPassInfo, entityId, "iron_sulfide_crustacean", activeAttack, "mandibles", "shell_main"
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
                        "iron_sulfide_crustacean", 0.85f, 2.2f, poseStack, collector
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
        int behaviorState = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.BEHAVIOR_STATE, IronSulfideCrustaceanEntity.STATE_ROAM);
        boolean armorBroken = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.SUB_FLAG, false);
        boolean staggered = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.STAGGERED, false);
        float dyingProgress = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.DYING_PROGRESS, 0.0f);
        float stateElapsed = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.STATE_ELAPSED_TICKS, 0.0f);
        float ageSec = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.AGE_SEC, 0.0f);
        float walkPos = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.WALK_POS, 0.0f);
        float walkSpeed = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.WALK_SPEED, 0.0f);
        float headYawDeg = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.HEAD_YAW, 0.0f);
        float headPitchDeg = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.HEAD_PITCH, 0.0f);
        float flinchElapsed = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.FLINCH_ELAPSED_TICKS, -1.0f);
        boolean hitstopActive = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.HITSTOP_ACTIVE, false);

        snapshots.ifPresent("shell_plates", b -> b.skipRender(armorBroken));

        RigMemory mem = RIG_MEMORIES.computeIfAbsent(entityId, id -> new RigMemory());
        EntityKeyframeAnimator.pruneMap(RIG_MEMORIES, 64, entityId);

        EntityKeyframeAnimator.ThreeLayerBlender blender = mem.blender;
        blender.movementPose.resetAll();
        blender.combatPose.resetAll();
        blender.flinchPose.resetAll();

        // Layer 1 (movement, 8t): ambient breathing + real-displacement walk gait
        CLIP_IDLE.evaluateAtTime(ageSec, blender.movementPose);
        if (walkSpeed > 0.01f) {
            applyWaveGait(blender.movementPose, walkPos * 5.6f, walkSpeed, false);
        }
        float lookYaw = Mth.clamp(-headYawDeg * Mth.DEG_TO_RAD * 0.32f, -0.28f, 0.28f);
        float lookPitch = Mth.clamp(-headPitchDeg * Mth.DEG_TO_RAD * 0.25f, -0.18f, 0.18f);
        blender.movementPose.getOrCreate("mandibles").addRot(lookPitch, lookYaw, 0.0f);

        // Layer 2 (combat, 4t): warn / pincer strike / defense lock
        boolean combatActive = behaviorState == IronSulfideCrustaceanEntity.STATE_DEFENSE_LOCK
                || behaviorState == IronSulfideCrustaceanEntity.STATE_WARN
                || behaviorState == IronSulfideCrustaceanEntity.STATE_PINCER_WINDUP
                || behaviorState == IronSulfideCrustaceanEntity.STATE_PINCER_LUNGE;
        switch (behaviorState) {
            case IronSulfideCrustaceanEntity.STATE_DEFENSE_LOCK -> {
                CLIP_DEFENSE_LOCK.evaluateAtTime(stateElapsed, blender.combatPose);
                float steamQuiver = stateElapsed > 6.0f ? Mth.sin(ageSec * 28.0f) * 0.25f : 0.0f;
                blender.combatPose.getOrCreate("shell_plates").addPos(0.0f, steamQuiver * 0.6f, 0.0f);
            }
            case IronSulfideCrustaceanEntity.STATE_WARN -> {
                CLIP_WARN.evaluateAtTime(ageSec, blender.combatPose);
            }
            case IronSulfideCrustaceanEntity.STATE_PINCER_WINDUP -> {
                CLIP_PINCER_WINDUP.evaluateAtTime(stateElapsed, blender.combatPose);
                float quiver = EntityKeyframeAnimator.smoothstep(5.0f, 10.0f, stateElapsed) * Mth.sin(ageSec * 48.0f) * 0.04f;
                blender.combatPose.getOrCreate("mandibles").addRot(0.0f, quiver, 0.0f);
                if (walkSpeed > 0.01f) {
                    applyWaveGait(blender.combatPose, walkPos * 4.4f, walkSpeed * 0.45f, true);
                }
            }
            case IronSulfideCrustaceanEntity.STATE_PINCER_LUNGE -> {
                CLIP_PINCER_LUNGE.evaluateAtTime(stateElapsed, blender.combatPose);
                float lungeFlare = 1.0f - EntityKeyframeAnimator.clamp01(stateElapsed / 10.0f);
                blender.combatPose.getOrCreate("leg_fl").addRot(0.45f * lungeFlare, 0.0f, 0.16f * lungeFlare);
                blender.combatPose.getOrCreate("leg_fr").addRot(0.45f * lungeFlare, 0.0f, -0.16f * lungeFlare);
                blender.combatPose.getOrCreate("leg_bl").addRot(-0.55f * lungeFlare, 0.0f, 0.0f);
                blender.combatPose.getOrCreate("leg_br").addRot(-0.55f * lungeFlare, 0.0f, 0.0f);
            }
            default -> {
            }
        }

        // Layer 3 (flinch, 2t additive): upper carapace recoil on damage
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
            target.getOrCreate("shell_main").addPos(0.0f, -2.9f * sink, 0.0f).addRot(0.22f * sink, 0.0f, 0.0f);
            target.getOrCreate("mandibles").addRot(0.32f * sink, 0.0f, 0.0f);
            for (int i = 0; i < SIX_LEGS.length; i++) {
                float side = (i < 3) ? 1.0f : -1.0f;
                target.getOrCreate(SIX_LEGS[i]).addRot(0.0f, 0.0f, side * 0.58f * sink);
            }
        } else if (staggered) {
            float wobble = Mth.sin(ageSec * 36.0f) * 0.045f;
            target.getOrCreate("shell_main").addPos(0.0f, -1.35f, 0.0f).addRot(0.14f, 0.0f, wobble);
            target.getOrCreate("shell_plates").addPos(0.0f, 1.15f, 0.0f);
        }
        float bodyYawVel = state.getOrDefaultGeckolibData(SimplePlanet9GeoModel.BODY_YAW_VEL, 0.0f);
        if (!sameFrame && !hitstopActive) {
            float dtSec = Math.max(0.001f, dtTicks / 20.0f);
            mem.laggedTurnRad = EntityKeyframeAnimator.dampAngleRad(
                    mem.laggedTurnRad, Mth.clamp(bodyYawVel * 1.45f, -0.35f, 0.35f), 8.5f, dtSec
            );
        }
        target.getOrCreate("shell_plates").addRot(0.0f, mem.laggedTurnRad * 0.55f, -mem.laggedTurnRad * 0.32f);
        target.getOrCreate("mandibles").addRot(0.0f, mem.laggedTurnRad * 0.72f, 0.0f);

        if (mem.initialized) {
            BoneHierarchy.propagateChainFollowThrough(target, blender.previousFinalPose, SHELL_CHAIN, 0.28f, 0.62f);
            BoneHierarchy.propagateChainFollowThrough(target, blender.previousFinalPose, MANDIBLE_CHAIN, 0.24f, 0.56f);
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
            float rate = behaviorState == IronSulfideCrustaceanEntity.STATE_PINCER_LUNGE ? 19.0f : 9.5f;
            float alpha = EntityKeyframeAnimator.dampAlpha(rate, dtSec);
            EntityKeyframeAnimator.stepAndApplyToBoneSnapshots(
                    snapshots, target, mem.smoothedPose, alpha, alpha, hitstopActive || sameFrame, false
            );
        }
    }

    private static void applyWaveGait(PoseMap target, float phaseBase, float weight, boolean braced) {
        float w = EntityKeyframeAnimator.clamp01(weight);
        float swingAmp = braced ? 0.26f : 0.48f;
        float liftAmp = braced ? 0.12f : 0.24f;
        for (int i = 0; i < SIX_LEGS.length; i++) {
            float phase = phaseBase + LEG_PHASE_OFFSETS[i];
            float swing = Mth.sin(phase);
            float lift = Math.max(0.0f, Mth.cos(phase));
            float easedLift = EntityKeyframeAnimator.easeOutCubic(lift);
            boolean left = i < 3;
            BonePose leg = target.getOrCreate(SIX_LEGS[i]);
            // Sideways +/-X legs sweep forward/backward around Y and lift vertically around Z.
            leg.addRot(
                    swing * 0.10f * w,
                    (left ? 1.0f : -1.0f) * swing * swingAmp * w,
                    (left ? 1.0f : -1.0f) * easedLift * liftAmp * w
            );
            leg.addPos(0.0f, easedLift * 0.55f * w, 0.0f);
        }
        float bob = Math.abs(Mth.sin(phaseBase)) * (braced ? 0.18f : 0.36f) * w;
        target.getOrCreate("shell_main").addPos(0.0f, bob, 0.0f).addRot(0.0f, 0.0f, Mth.cos(phaseBase) * 0.06f * w);
        target.getOrCreate("shell_plates").addPos(0.0f, bob * 0.45f, 0.0f);
    }

    /** Entity ids restart in every world; clears per-entity rig memory so a new mob never inherits an old pose. */
    public static void resetClientState() {
        RIG_MEMORIES.clear();
    }
}
