package com.secretfire.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.secretfire.block.EmberLanternBlock;
import com.secretfire.block.EmberLanternBlockEntity;
import com.secretfire.client.compat.IrisCompat;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;

/**
 * Renders the live floating 3D white-gold flame inside placed Seyyar Fener sanctuary blocks.
 */
public final class EmberLanternBlockEntityRenderer
        implements BlockEntityRenderer<EmberLanternBlockEntity, EmberLanternBlockEntityRenderer.LanternRenderState> {

    public EmberLanternBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public LanternRenderState createRenderState() {
        return new LanternRenderState();
    }

    @Override
    public void extractRenderState(
            EmberLanternBlockEntity blockEntity,
            LanternRenderState renderState,
            float partialTick,
            Vec3 cameraPos,
            ModelFeatureRenderer.CrumblingOverlay breakProgress
    ) {
        BlockEntityRenderState.extractBase(blockEntity, renderState, breakProgress);
        int stage = blockEntity.getBlockState().hasProperty(EmberLanternBlock.CHARGE_STAGE)
                ? blockEntity.getBlockState().getValue(EmberLanternBlock.CHARGE_STAGE)
                : 0;
        int beCharge = blockEntity.getCharge();
        renderState.charge = beCharge > 0 ? beCharge : stage * 33;
        var bp = blockEntity.getBlockPos();
        int hash = bp.getX() * 3129871 ^ bp.getZ() * 116129781 ^ bp.getY() * 42317861;
        renderState.seedOffset = ((hash & 0x7FFF) / 32767.0f) * 6.2831855f;
    }

    @Override
    public void submit(
            LanternRenderState renderState,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState cameraRenderState
    ) {
        if (renderState.charge > 0 && !IrisCompat.isRenderingShadowPass()) {
            EmberLanternRenderer.submitMiniFlame(poseStack, collector, renderState.charge, renderState.seedOffset, false, true);
        }
    }

    public static final class LanternRenderState extends BlockEntityRenderState {
        public int charge = 0;
        public float seedOffset = 0.0f;
    }
}
