package com.secretfire.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.entity.BossCombatGraphRegistry;
import com.secretfire.entity.EmberKnightBossEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Renders Iris-compatible ground AoE warning rings during the {@code windup} (anticipation) phase
 * of heavy slam and radial pulse attacks ({@code overhead_slam}, {@code heavy_slam},
 * {@code gravity_slam}, {@code magnetic_pulse}, {@code tremor_slam}).
 * <p>
 * Draws an outer danger boundary perimeter plus an accelerating inner charge ring
 * ({@link EntityKeyframeAnimator#easeInCubic(float)}) centered on the predicted impact spot,
 * using {@link RenderTypes#entityTranslucentEmissive(Identifier)} ({@code DefaultVertexFormat.ENTITY})
 * and a strict {@code try/finally} {@link PoseStack} guard so proximity to the boss body never
 * hides the dodge perimeter.
 */
public final class BossTelegraphRenderer {
    public static final Identifier TELEGRAPH_RING_TEXTURE =
            Identifier.fromNamespaceAndPath("secretfire", "textures/entity/boss_telegraph_ring.png");

    private static final int RING_SEGMENTS = 36;
    private static final float GROUND_Y_OFFSET = 0.045f;

    public record TelegraphSpec(double centerOffsetX, double centerOffsetZ, float maxRadius, float progress, int colorRgb) {
    }

    private BossTelegraphRenderer() {
    }

    public static TelegraphSpec resolveSpec(
            String defId,
            String activeAttackId,
            int attackPhase,
            int stateTick,
            float bodyYawDeg
    ) {
        if (attackPhase != EmberKnightBossEntity.ATTACK_PHASE_ANTICIPATION
                || activeAttackId == null
                || activeAttackId.isEmpty()) {
            return null;
        }
        BossCombatGraphRegistry.BossDefinition def = BossCombatGraphRegistry.getOrDefault(defId);
        BossCombatGraphRegistry.AttackNode node = def.getAttack(activeAttackId);
        String anim = node != null ? node.animation() : "";

        boolean isForwardSlam = "overhead_slam".equals(activeAttackId)
                || "heavy_slam".equals(activeAttackId)
                || "crusher_slam".equals(activeAttackId)
                || "gravity_slam".equals(activeAttackId)
                || "feint_overhead_slam".equals(activeAttackId)
                || "overhead_slam".equals(anim)
                || "crusher_slam".equals(anim)
                || "delayed_overhead_feint".equals(anim);
        boolean isRadialPulse = "magnetic_pulse".equals(activeAttackId)
                || "tremor_slam".equals(activeAttackId)
                || "vent_eruption".equals(activeAttackId)
                || "tremor_slam".equals(anim)
                || "vent_eruption".equals(anim)
                || (!isForwardSlam && node != null && node.shockwaveRadius() > 0.5f);
        if (!isForwardSlam && !isRadialPulse) {
            return null;
        }

        double forwardDist;
        float maxRadius;
        if ("magnetic_pulse".equals(activeAttackId)) {
            forwardDist = 0.0;
            maxRadius = node != null ? Math.max(4.4f, (float) (node.hitboxRadius() * 3.6)) : 4.8f;
        } else if ("vent_eruption".equals(activeAttackId) || "vent_eruption".equals(anim)) {
            forwardDist = 0.0;
            maxRadius = node != null && node.shockwaveRadius() > 0.5f ? node.shockwaveRadius() : 5.5f;
        } else if ("crusher_slam".equals(activeAttackId) || "crusher_slam".equals(anim)) {
            forwardDist = 2.65;
            maxRadius = node != null && node.shockwaveRadius() > 0.5f ? node.shockwaveRadius() : 6.0f;
        } else if ("tremor_slam".equals(activeAttackId) || "tremor_slam".equals(anim)) {
            forwardDist = 0.0;
            maxRadius = node != null ? Math.max(2.6f, (float) (node.hitboxRadius() * 2.0)) : 3.8f;
        } else {
            forwardDist = 2.25;
            maxRadius = node != null ? Math.max(3.6f, (float) (node.hitboxRadius() * 2.85)) : 4.0f;
        }

        double rad = Math.toRadians(bodyYawDeg);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        int windupEnd = node != null ? Math.max(1, node.windupEnd()) : 16;
        float progress = Mth.clamp(stateTick / (float) windupEnd, 0.0f, 1.0f);
        int trailColor = node != null && node.trailColor() != 0 ? node.trailColor() : 0xFFFF8C24;

        return new TelegraphSpec(fx * forwardDist, fz * forwardDist, maxRadius, progress, trailColor);
    }

    public static void submitGroundTelegraph(
            Vec3 entityWorldPos,
            float bodyYawDeg,
            int attackPhase,
            int stateTick,
            String activeAttackId,
            String defId,
            PoseStack poseStack,
            SubmitNodeCollector collector
    ) {
        if (entityWorldPos == null || poseStack == null || collector == null
                || ClientCosmicVisionState.isActive() || IrisCompat.isRenderingShadowPass()) {
            return;
        }
        TelegraphSpec spec = resolveSpec(defId, activeAttackId, attackPhase, stateTick, bodyYawDeg);
        if (spec == null) {
            return;
        }

        final float cxRel = (float) spec.centerOffsetX();
        final float czRel = (float) spec.centerOffsetZ();
        final float maxR = spec.maxRadius();
        final float u = spec.progress();
        final float eased = EntityKeyframeAnimator.easeInCubic(u);
        final float innerR = Mth.lerp(eased, Math.max(0.45f, maxR * 0.24f), maxR);

        int baseRgb = spec.colorRgb();
        final int rBase = (baseRgb >>> 16) & 0xFF;
        final int gBase = (baseRgb >>> 8) & 0xFF;
        final int bBase = baseRgb & 0xFF;
        final int rHot = Mth.clamp(Math.round(Mth.lerp(0.55f, rBase, 255.0f)), 0, 255);
        final int gHot = Mth.clamp(Math.round(Mth.lerp(0.55f, gBase, 245.0f)), 0, 255);
        final int bHot = Mth.clamp(Math.round(Mth.lerp(0.55f, bBase, 225.0f)), 0, 255);

        final int outerAlpha = Mth.clamp(Math.round((0.40f + 0.36f * u) * 255.0f), 96, 220);
        final int innerAlpha = Mth.clamp(Math.round((0.42f + 0.52f * eased) * 255.0f), 102, 242);

        collector.order(2).submitCustomGeometry(poseStack, RenderTypes.entityTranslucentEmissive(TELEGRAPH_RING_TEXTURE), (pose, vc) -> {
            poseStack.pushPose();
            try {
                poseStack.last().set(pose);
                PoseStack.Pose activePose = poseStack.last();
                // 1. Static outer dodge boundary perimeter ring
                emitGroundAnnulus(
                        activePose, vc,
                        cxRel, GROUND_Y_OFFSET, czRel,
                        Math.max(0.25f, maxR - 0.20f), maxR + 0.04f,
                        rBase, gBase, bBase, outerAlpha
                );
                // 2. Expanding anticipation charge ring approaching the perimeter
                emitGroundAnnulus(
                        activePose, vc,
                        cxRel, GROUND_Y_OFFSET + 0.008f, czRel,
                        Math.max(0.18f, innerR - 0.34f), innerR + 0.05f,
                        rHot, gHot, bHot, innerAlpha
                );
            } finally {
                poseStack.popPose();
            }
        });
    }

    private static void emitGroundAnnulus(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float cx,
            float cy,
            float cz,
            float innerRadius,
            float outerRadius,
            int r,
            int g,
            int b,
            int alpha
    ) {
        if (outerRadius <= innerRadius + 0.01f) {
            return;
        }
        for (int i = 0; i < RING_SEGMENTS; i++) {
            double a0 = (i / (double) RING_SEGMENTS) * Math.PI * 2.0;
            double a1 = ((i + 1) / (double) RING_SEGMENTS) * Math.PI * 2.0;
            float cos0 = (float) Math.cos(a0);
            float sin0 = (float) Math.sin(a0);
            float cos1 = (float) Math.cos(a1);
            float sin1 = (float) Math.sin(a1);

            float ix0 = cx + cos0 * innerRadius;
            float iz0 = cz + sin0 * innerRadius;
            float ox0 = cx + cos0 * outerRadius;
            float oz0 = cz + sin0 * outerRadius;

            float ix1 = cx + cos1 * innerRadius;
            float iz1 = cz + sin1 * innerRadius;
            float ox1 = cx + cos1 * outerRadius;
            float oz1 = cz + sin1 * outerRadius;

            float u0 = (i / (float) RING_SEGMENTS) * 4.0f;
            float u1 = ((i + 1) / (float) RING_SEGMENTS) * 4.0f;

            // Top face
            vc.addVertex(pose, ix0, cy, iz0).setColor(r, g, b, alpha).setUv(u0, 0.0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0f, 1.0f, 0.0f);
            vc.addVertex(pose, ox0, cy, oz0).setColor(r, g, b, alpha).setUv(u0, 1.0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0f, 1.0f, 0.0f);
            vc.addVertex(pose, ox1, cy, oz1).setColor(r, g, b, alpha).setUv(u1, 1.0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0f, 1.0f, 0.0f);
            vc.addVertex(pose, ix1, cy, iz1).setColor(r, g, b, alpha).setUv(u1, 0.0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0f, 1.0f, 0.0f);

            // Reverse winding so camera angles grazing the floor never cull out
            vc.addVertex(pose, ix1, cy, iz1).setColor(r, g, b, alpha).setUv(u1, 0.0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0f, 1.0f, 0.0f);
            vc.addVertex(pose, ox1, cy, oz1).setColor(r, g, b, alpha).setUv(u1, 1.0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0f, 1.0f, 0.0f);
            vc.addVertex(pose, ox0, cy, oz0).setColor(r, g, b, alpha).setUv(u0, 1.0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0f, 1.0f, 0.0f);
            vc.addVertex(pose, ix0, cy, iz0).setColor(r, g, b, alpha).setUv(u0, 0.0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0.0f, 1.0f, 0.0f);
        }
    }
}
