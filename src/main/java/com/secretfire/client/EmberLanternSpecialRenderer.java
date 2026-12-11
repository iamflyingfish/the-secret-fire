package com.secretfire.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.MapCodec;
import com.secretfire.item.EmberLanternItem;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.function.Consumer;

/**
 * Renders the live 3D inner flame inside held/dropped Seyyar Fener items
 * via Minecraft's SpecialModelRenderer pipeline so it inherits first-person, third-person,
 * swing, block-channeling, and display transforms seamlessly.
 */
public final class EmberLanternSpecialRenderer implements SpecialModelRenderer<Integer> {
    @Override
    public Integer extractArgument(ItemStack stack) {
        return EmberLanternItem.getCharge(stack);
    }

    @Override
    public void submit(
            Integer charge,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int packedLight,
            int packedOverlay,
            boolean hasFoil,
            int outlineColor
    ) {
        int val = charge != null ? charge : 0;
        if (val > 0) {
            EmberLanternRenderer.submitMiniFlame(poseStack, collector, val, 0.35f, true, false);
        }
    }

    @Override
    public void getExtents(Consumer<Vector3fc> output) {
        output.accept(new Vector3f(0.26f, 0.15f, 0.26f));
        output.accept(new Vector3f(0.74f, 0.72f, 0.74f));
    }

    public record Unbaked() implements SpecialModelRenderer.Unbaked<Integer> {
        public static final MapCodec<Unbaked> MAP_CODEC = MapCodec.unit(new Unbaked());

        @Override
        public SpecialModelRenderer<Integer> bake(SpecialModelRenderer.BakingContext context) {
            return new EmberLanternSpecialRenderer();
        }

        @Override
        public MapCodec<Unbaked> type() {
            return MAP_CODEC;
        }
    }
}
