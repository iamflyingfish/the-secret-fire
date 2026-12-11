package com.secretfire.client.compat;

import com.secretfire.client.gfx.GfxBridge;
import net.minecraft.resources.Identifier;

import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Holds pre-configured RenderPipeline variants for depth-tested custom shaders:
 * - vanilla: Standard-Z LEQUAL on 26.1, Reverse-Z GEQUAL on 26.2/26.3
 * - irisLevel: WORLD_DEFAULT during Iris ImmediateState.isRenderingLevel
 * - irisPostReverseZ: GEQUAL after finalizeLevelRendering() when mainRenderTarget stays Reverse-Z
 * - irisPostStdZ: LEQUAL fallback when Iris reports Standard-Z depth during shader rendering
 */
public final class DualDepthPipeline {
    private final GfxBridge.GfxPipeline vanillaPipeline;
    private final GfxBridge.GfxPipeline irisLevelPipeline;
    private final GfxBridge.GfxPipeline irisPostReverseZPipeline;
    private final GfxBridge.GfxPipeline irisPostStdZPipeline;

    public DualDepthPipeline(
            Identifier baseLocation,
            BiFunction<Identifier, GfxBridge.DepthOp, GfxBridge.GfxPipeline> factory
    ) {
        this.vanillaPipeline = factory.apply(baseLocation, GfxBridge.DepthOp.WORLD_DEFAULT);

        Identifier irisLevelLocation = Identifier.fromNamespaceAndPath(
                baseLocation.getNamespace(), baseLocation.getPath() + "_iris_level");
        this.irisLevelPipeline = factory.apply(irisLevelLocation, GfxBridge.DepthOp.WORLD_DEFAULT);

        Identifier irisPostRevLocation = Identifier.fromNamespaceAndPath(
                baseLocation.getNamespace(), baseLocation.getPath() + "_iris_post_revz");
        this.irisPostReverseZPipeline = factory.apply(irisPostRevLocation, GfxBridge.DepthOp.WORLD_DEFAULT);

        Identifier irisPostStdLocation = Identifier.fromNamespaceAndPath(
                baseLocation.getNamespace(), baseLocation.getPath() + "_iris_post");
        this.irisPostStdZPipeline = factory.apply(irisPostStdLocation, GfxBridge.DepthOp.LESS_THAN_OR_EQUAL);
    }

    public GfxBridge.GfxPipeline select() {
        if (!IrisCompat.isShaderPackInUse()) {
            return vanillaPipeline;
        }
        if (IrisCompat.isIrisRenderingLevel()) {
            return IrisCompat.isReverseZDuringShaders() ? irisLevelPipeline : irisPostStdZPipeline;
        }
        return IrisCompat.isReverseZDuringShaders() ? irisPostReverseZPipeline : irisPostStdZPipeline;
    }

    public GfxBridge.GfxPipeline selectPostLevel() {
        if (!IrisCompat.isShaderPackInUse()) {
            return vanillaPipeline;
        }
        return IrisCompat.isReverseZDuringShaders() ? irisPostReverseZPipeline : irisPostStdZPipeline;
    }

    public GfxBridge.GfxPipeline vanilla() {
        return vanillaPipeline;
    }

    public GfxBridge.GfxPipeline stdZ() {
        return irisPostStdZPipeline;
    }

    public boolean isUsingStdZ() {
        return IrisCompat.isShaderPackInUse() && !IrisCompat.isReverseZDuringShaders();
    }

    public void forEach(Consumer<GfxBridge.GfxPipeline> action) {
        if (action == null) {
            return;
        }
        action.accept(vanillaPipeline);
        action.accept(irisLevelPipeline);
        action.accept(irisPostReverseZPipeline);
        action.accept(irisPostStdZPipeline);
    }
}
