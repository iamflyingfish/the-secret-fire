package com.secretfire.client;

import com.geckolib.animatable.GeoEntity;
import com.geckolib.renderer.base.GeoRenderer;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.renderer.layer.GeoRenderLayer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.compat.NormalBiasVertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.LivingEntity;

/**
 * Emissive glowmask GeoRenderLayer rendering a secondary *_glowmask.png texture via RenderTypes.eyes.
 */
public final class EmissiveGlowLayer<T extends LivingEntity & GeoEntity>
        extends GeoRenderLayer<T, Void, LivingEntityRenderState> {

    private static final float IRIS_BLOOM_ALPHA_CAP = 0.84f;
    private static final ThreadLocal<NormalBiasVertexConsumer> TL_BIAS_CONSUMER =
            ThreadLocal.withInitial(NormalBiasVertexConsumer::new);

    private final Identifier glowTexture;
    private final float baseAlpha;

    public EmissiveGlowLayer(GeoRenderer<T, Void, LivingEntityRenderState> renderer, String entityName, float alpha) {
        super(renderer);
        this.glowTexture = Identifier.fromNamespaceAndPath("secretfire", "textures/entity/" + entityName + "_glowmask.png");
        this.baseAlpha = alpha;
    }

    @Override
    public void submitRenderTask(RenderPassInfo<LivingEntityRenderState> renderPassInfo, SubmitNodeCollector collector) {
        if (!renderPassInfo.willRender()) {
            return;
        }
        float dyingProgress = renderPassInfo.renderState().getOrDefaultGeckolibData(SimplePlanet9GeoModel.DYING_PROGRESS, 0.0f);
        float fade = 1.0f - EntityKeyframeAnimator.smoothstep(0.0f, 0.85f, dyingProgress);
        float effectiveAlpha = baseAlpha * fade;
        if (effectiveAlpha <= 0.02f) {
            return;
        }
        submitEmissiveModelPass(
                renderPassInfo,
                collector,
                glowTexture,
                ARGB.colorFromFloat(effectiveAlpha, 1.0f, 1.0f, 1.0f),
                0.002f
        );
    }

    /**
     * Submits a shadow-safe, Z-fighting-free GeckoLib emissive model pass with Iris bloom clamping
     * and zero per-frame NormalBiasVertexConsumer allocations.
     */
    public static void submitEmissiveModelPass(
            RenderPassInfo<LivingEntityRenderState> renderPassInfo,
            SubmitNodeCollector collector,
            Identifier emissiveTex,
            int argb,
            float irisNormalBias
    ) {
        if (IrisCompat.isRenderingShadowPass() || ARGB.alpha(argb) <= 2) {
            return;
        }
        boolean shaderActive = IrisCompat.isShaderPackInUse();
        int finalArgb = argb;
        if (shaderActive) {
            int cappedAlpha = Math.round(ARGB.alpha(argb) * IRIS_BLOOM_ALPHA_CAP);
            if (cappedAlpha <= 2) {
                return;
            }
            finalArgb = ARGB.color(cappedAlpha, ARGB.red(argb), ARGB.green(argb), ARGB.blue(argb));
        }

        final int renderTint = finalArgb;
        PoseStack poseStack = renderPassInfo.poseStack();
        RenderType layerType = shaderActive
                ? RenderTypes.entityTranslucentEmissive(emissiveTex)
                : RenderTypes.eyes(emissiveTex);
        collector.order(1).submitCustomGeometry(poseStack, layerType, (pose, vc) -> {
            NormalBiasVertexConsumer biasVc = shaderActive
                    ? TL_BIAS_CONSUMER.get().rebind(vc, irisNormalBias)
                    : null;
            VertexConsumer targetVc = biasVc != null ? biasVc : vc;
            poseStack.pushPose();
            try {
                poseStack.last().set(pose);
                renderPassInfo.renderPosed(() -> renderPassInfo.model().render(
                        renderPassInfo,
                        targetVc,
                        LightCoordsUtil.FULL_BRIGHT,
                        OverlayTexture.NO_OVERLAY,
                        renderTint
                ));
            } finally {
                try {
                    if (biasVc != null) {
                        biasVc.flush();
                    }
                } finally {
                    poseStack.popPose();
                }
            }
        });
    }
}
