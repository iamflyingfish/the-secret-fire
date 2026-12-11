package com.secretfire.client.gfx;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.secretfire.mixin.client.RenderTypeAccessor;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.BlockAndLightGetter;
import org.joml.Matrix4fc;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Supplier;

/*? if >= 26.3 {*/
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.oit.OitPipelineSet;
/*?} elif >= 26.2 {*/
/*import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.BlendFactor;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.renderer.BindGroupLayouts;
*//*?} else {*/
/*import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
*//*?}*/

/**
 * Cross-version graphics abstraction bridging Minecraft 26.1 (Blaze3D Standard-Z),
 * 26.2 (Blaze3D Reverse-Z + BindGroupLayout), and 26.3 (RenderPearl + OIT).
 * <p>
 * Also provides render-thread pooled {@link ByteBufferBuilder} and {@link GfxPass} reuse
 * to eliminate per-frame native heap churn.
 */
public final class GfxBridge {
    private static final int SCRATCH_POOL_MAX_BYTES = 4 * 1024 * 1024;
    private static ByteBufferBuilder pooledByteBuffer;
    private static int pooledByteBufferCapacity = 0;

    /*? if < 26.2 {*/
    /*private static final int TRANSIENT_POOL_SLOTS = 48;
    private static final GpuBuffer[] transientVertexPool = new GpuBuffer[TRANSIENT_POOL_SLOTS];
    private static final int[] transientVertexPoolCapacities = new int[TRANSIENT_POOL_SLOTS];
    private static int transientVertexPoolCursor = 0;
    *//*?}*/

    private static final GfxPass SHARED_PASS = new GfxPass();
    private static final GfxPass EXTERNAL_PASS = new GfxPass();

    public enum DepthOp {
        /** Standard-Z LEQUAL on 26.1, Reverse-Z GEQUAL on 26.2/26.3. */
        WORLD_DEFAULT,
        LESS_THAN_OR_EQUAL,
        GREATER_THAN_OR_EQUAL,
        ALWAYS_PASS
    }

    public enum BlendMode {
        DEFAULT,
        TRANSLUCENT,
        ADDITIVE,
        LIGHTNING,
        ADDITIVE_RGB_PRESERVE_ALPHA
    }

    public enum Topology {
        QUADS,
        TRIANGLES,
        LINES
    }

    public static final class GfxPipeline {
        final RenderPipeline raw;

        GfxPipeline(RenderPipeline raw) {
            this.raw = raw;
        }

        public RenderPipeline raw() {
            return raw;
        }

        public Identifier location() {
            return raw.getLocation();
        }
    }

    public static final class GfxBuffer implements AutoCloseable {
        GpuBuffer raw;
        int capacityBytes;

        GfxBuffer(GpuBuffer raw, int capacityBytes) {
            this.raw = raw;
            this.capacityBytes = capacityBytes;
        }

        public GpuBuffer raw() {
            return raw;
        }

        public GfxSlice slice() {
            return new GfxSlice(raw.slice());
        }

        public GfxSlice slice(long offset, long length) {
            return new GfxSlice(raw.slice(offset, length));
        }

        public boolean isUsable() {
            return raw != null && !raw.isClosed();
        }

        public long size() {
            return raw != null ? raw.size() : 0L;
        }

        @Override
        public void close() {
            if (raw != null) {
                raw.close();
                raw = null;
                capacityBytes = 0;
            }
        }
    }

    public static final class GfxSlice {
        final GpuBufferSlice raw;

        public GfxSlice(GpuBufferSlice raw) {
            this.raw = raw;
        }

        public GpuBufferSlice raw() {
            return raw;
        }
    }

    public static final class GfxPass implements AutoCloseable {
        private RenderPass pass;
        private final org.joml.Matrix4f[] tmpMv = {new org.joml.Matrix4f(), new org.joml.Matrix4f()};
        private final Vector4f[] tmpColor = {new Vector4f(), new Vector4f()};
        private final org.joml.Vector3f[] tmpOffset = {new org.joml.Vector3f(), new org.joml.Vector3f()};
        private final org.joml.Matrix4f[] tmpTex = {new org.joml.Matrix4f(), new org.joml.Matrix4f()};
        private int activeDynSlot = 0;
        private boolean hasLastTransform = false;
        private GpuBufferSlice lastDynamicSlice = null;

        void attach(RenderPass pass) {
            this.pass = pass;
            this.hasLastTransform = false;
            this.lastDynamicSlice = null;
        }

        public RenderPass raw() {
            return pass;
        }

        public void setPipeline(GfxPipeline pipeline) {
            if (pass == null || pipeline == null) {
                return;
            }
            /*? if >= 26.3 {*/
            CompiledRenderPipeline compiled = RenderSystem.getCompiledPipeline(pipeline.raw);
            pass.setPipeline(compiled);
            /*?} else {*/
            /*pass.setPipeline(pipeline.raw);
            *//*?}*/
        }

        public void bindDefaultUniforms() {
            if (pass != null) {
                RenderSystem.bindDefaultUniforms(pass);
            }
        }

        public void setDynamicTransforms(Matrix4fc mv, Vector4fc color, Vector3fc modelOffset, Matrix4fc texMat) {
            if (pass == null) {
                return;
            }
            if (hasLastTransform && lastDynamicSlice != null
                    && tmpMv[activeDynSlot].equals(mv)
                    && tmpColor[activeDynSlot].equals(color)
                    && tmpOffset[activeDynSlot].equals(modelOffset)
                    && tmpTex[activeDynSlot].equals(texMat)) {
                pass.setUniform("DynamicTransforms", lastDynamicSlice);
                return;
            }
            int nextSlot = activeDynSlot ^ 1;
            tmpMv[nextSlot].set(mv);
            tmpColor[nextSlot].set(color);
            tmpOffset[nextSlot].set(modelOffset);
            tmpTex[nextSlot].set(texMat);
            GpuBufferSlice slice = RenderSystem.getDynamicUniforms().writeTransform(
                    tmpMv[nextSlot],
                    tmpColor[nextSlot],
                    tmpOffset[nextSlot],
                    tmpTex[nextSlot]
            );
            activeDynSlot = nextSlot;
            lastDynamicSlice = slice;
            hasLastTransform = true;
            pass.setUniform("DynamicTransforms", slice);
        }

        public void setDynamicTransformsSlice(GfxSlice slice) {
            if (pass != null && slice != null) {
                pass.setUniform("DynamicTransforms", slice.raw);
            }
        }

        public void setProjection(GfxSlice slice) {
            if (pass != null && slice != null) {
                pass.setUniform("Projection", slice.raw);
            }
        }

        public void bindTexture(String samplerName, AbstractTexture tex, boolean linearClamp) {
            if (pass == null || tex == null) {
                return;
            }
            GpuTextureView view = tex.getTextureView();
            if (view == null) {
                return;
            }
            GpuSampler sampler = linearClamp
                    ? RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
                    : tex.getSampler();
            bindTextureView(samplerName, view, sampler);
        }

        public void bindTextureNearest(String samplerName, AbstractTexture tex) {
            if (pass == null || tex == null) {
                return;
            }
            GpuTextureView view = tex.getTextureView();
            if (view == null) {
                return;
            }
            GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            bindTextureView(samplerName, view, sampler);
        }

        public void bindTextureView(String samplerName, GpuTextureView view, GpuSampler sampler) {
            if (pass == null || view == null) {
                return;
            }
            /*? if >= 26.3 {*/
            pass.setUniform(samplerName, view, sampler);
            /*?} else {*/
            /*pass.bindTexture(samplerName, view, sampler);
            *//*?}*/
        }

        public void bindLightmap(String samplerName) {
            if (pass == null) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.gameRenderer == null) {
                return;
            }
            GpuTextureView lightmap = mc.gameRenderer.levelLightmap();
            if (lightmap != null) {
                GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
                bindTextureView(samplerName, lightmap, sampler);
            }
        }

        public void setVertexBuffer(int slot, GfxBuffer buffer) {
            if (pass == null || buffer == null || buffer.raw == null) {
                return;
            }
            /*? if >= 26.2 {*/
            pass.setVertexBuffer(slot, buffer.raw.slice());
            /*?} else {*/
            /*pass.setVertexBuffer(slot, buffer.raw);
            *//*?}*/
        }

        public void setVertexBuffer(int slot, GfxBuffer buffer, long offset, long length) {
            if (pass == null || buffer == null || buffer.raw == null) {
                return;
            }
            /*? if >= 26.2 {*/
            pass.setVertexBuffer(slot, buffer.raw.slice(offset, length));
            /*?} else {*/
            /*pass.setVertexBuffer(slot, buffer.raw);
            *//*?}*/
        }

        public void setVertexBuffer(int slot, GfxSlice slice) {
            if (pass == null || slice == null || slice.raw == null) {
                return;
            }
            /*? if >= 26.2 {*/
            pass.setVertexBuffer(slot, slice.raw);
            /*?} else {*/
            /*pass.setVertexBuffer(slot, slice.raw.buffer());
            *//*?}*/
        }

        public void setQuadIndexBuffer(int maxIndexCount) {
            if (pass == null || maxIndexCount <= 0) {
                return;
            }
            /*? if >= 26.2 {*/
            RenderSystem.AutoStorageIndexBuffer quadIndices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
            /*?} else {*/
            /*RenderSystem.AutoStorageIndexBuffer quadIndices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
            *//*?}*/
            pass.setIndexBuffer(quadIndices.getBuffer(maxIndexCount), quadIndices.type());
        }

        public void setTriangleIndexBuffer(int maxIndexCount) {
            if (pass == null || maxIndexCount <= 0) {
                return;
            }
            /*? if >= 26.2 {*/
            RenderSystem.AutoStorageIndexBuffer triIndices = RenderSystem.getSequentialBuffer(PrimitiveTopology.TRIANGLES);
            /*?} else {*/
            /*RenderSystem.AutoStorageIndexBuffer triIndices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.TRIANGLES);
            *//*?}*/
            pass.setIndexBuffer(triIndices.getBuffer(maxIndexCount), triIndices.type());
        }

        public void drawIndexed(int indexCount, int instanceCount, int firstIndex, int baseVertex, int firstInstance) {
            if (pass == null || indexCount <= 0 || instanceCount <= 0) {
                return;
            }
            /*? if >= 26.2 {*/
            pass.drawIndexed(indexCount, instanceCount, firstIndex, baseVertex, firstInstance);
            /*?} else {*/
            /*pass.drawIndexed(baseVertex, firstIndex, indexCount, instanceCount);
            *//*?}*/
        }

        @Override
        public void close() {
            if (pass != null) {
                pass.close();
                pass = null;
            }
            hasLastTransform = false;
            lastDynamicSlice = null;
        }
    }

    public static final class PipelineBuilder {
        private Identifier location;
        private Identifier vertexShaderId;
        private Identifier fragmentShaderId;
        private String vertexShaderName;
        private String fragmentShaderName;
        private boolean useGlobals;
        private boolean useProjection;
        private boolean useDynamicTransforms;
        private boolean useFog;
        private boolean useLighting;
        private boolean useSampler0;
        private boolean useSampler1;
        private boolean useSampler2;
        private VertexFormat vertexFormat;
        private Topology topology = Topology.QUADS;
        private DepthOp depthOp = DepthOp.WORLD_DEFAULT;
        private boolean writeDepth = true;
        private boolean useDefaultDepthStencil = false;
        private boolean cull = true;
        private BlendMode blendMode = BlendMode.DEFAULT;
        private final List<String> flagDefines = new ArrayList<>(4);
        private final List<String> floatDefineNames = new ArrayList<>(2);
        private final List<Float> floatDefineValues = new ArrayList<>(2);

        PipelineBuilder(Identifier location) {
            this.location = location;
        }

        public PipelineBuilder vertexShader(Identifier id) {
            this.vertexShaderId = id;
            this.vertexShaderName = null;
            return this;
        }

        public PipelineBuilder vertexShader(String name) {
            this.vertexShaderName = name;
            this.vertexShaderId = null;
            return this;
        }

        public PipelineBuilder fragmentShader(Identifier id) {
            this.fragmentShaderId = id;
            this.fragmentShaderName = null;
            return this;
        }

        public PipelineBuilder fragmentShader(String name) {
            this.fragmentShaderName = name;
            this.fragmentShaderId = null;
            return this;
        }

        public PipelineBuilder globals() {
            this.useGlobals = true;
            return this;
        }

        public PipelineBuilder projection() {
            this.useProjection = true;
            return this;
        }

        public PipelineBuilder dynamicTransforms() {
            this.useDynamicTransforms = true;
            return this;
        }

        public PipelineBuilder fog() {
            this.useFog = true;
            return this;
        }

        public PipelineBuilder lighting() {
            this.useLighting = true;
            return this;
        }

        public PipelineBuilder sampler0() {
            this.useSampler0 = true;
            return this;
        }

        public PipelineBuilder sampler1() {
            this.useSampler1 = true;
            return this;
        }

        public PipelineBuilder sampler2() {
            this.useSampler2 = true;
            return this;
        }

        public PipelineBuilder vertexFormat(VertexFormat format) {
            this.vertexFormat = format;
            return this;
        }

        public PipelineBuilder topology(Topology topology) {
            this.topology = topology;
            return this;
        }

        public PipelineBuilder shaderDefine(String name) {
            this.flagDefines.add(name);
            return this;
        }

        public PipelineBuilder shaderDefine(String name, float value) {
            this.floatDefineNames.add(name);
            this.floatDefineValues.add(value);
            return this;
        }

        public PipelineBuilder depth(DepthOp op, boolean writeDepth) {
            this.depthOp = op;
            this.writeDepth = writeDepth;
            this.useDefaultDepthStencil = false;
            return this;
        }

        public PipelineBuilder depthDefault() {
            this.useDefaultDepthStencil = true;
            return this;
        }

        public PipelineBuilder cull(boolean cull) {
            this.cull = cull;
            return this;
        }

        public PipelineBuilder blend(BlendMode blendMode) {
            this.blendMode = blendMode;
            return this;
        }

        public GfxPipeline build() {
            return new GfxPipeline(buildRaw(false));
        }

        /*? if >= 26.3 {*/
        RenderPipeline.Builder buildRawBuilder(boolean oit) {
            RenderPipeline.Builder b = RenderPipeline.builder();
            if (location != null && !oit) {
                b.withLocation(location);
            }
            if (vertexShaderId != null) b.withVertexShader(vertexShaderId);
            else if (vertexShaderName != null) b.withVertexShader(vertexShaderName);
            if (fragmentShaderId != null) b.withFragmentShader(fragmentShaderId);
            else if (fragmentShaderName != null) b.withFragmentShader(fragmentShaderName);
            if (useGlobals) b.withBindGroupLayout(BindGroupLayouts.GLOBALS);
            if (useProjection) b.withBindGroupLayout(BindGroupLayouts.PROJECTION);
            if (useDynamicTransforms) b.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS);
            if (useFog) b.withBindGroupLayout(BindGroupLayouts.FOG);
            if (useLighting) b.withBindGroupLayout(BindGroupLayouts.LIGHTING);
            if (useSampler0) b.withBindGroupLayout(BindGroupLayouts.SAMPLER0);
            if (useSampler1) b.withBindGroupLayout(BindGroupLayouts.SAMPLER1);
            if (useSampler2) b.withBindGroupLayout(BindGroupLayouts.SAMPLER2);
            if (vertexFormat != null) b.withVertexBinding(0, vertexFormat);
            b.withPrimitiveTopology(toTopology(topology));
            for (String def : flagDefines) b.withShaderDefine(def);
            for (int i = 0; i < floatDefineNames.size(); i++) {
                b.withShaderDefine(floatDefineNames.get(i), floatDefineValues.get(i));
            }
            b.withDepthStencilState(useDefaultDepthStencil
                    ? DepthStencilState.DEFAULT
                    : new DepthStencilState(toCompareOp(depthOp), writeDepth));
            b.withCull(cull);
            if (!oit) {
                b.withColorTargetState(toColorTargetState(blendMode));
            }
            return b;
        }
        /*?}*/

        private RenderPipeline buildRaw(boolean oit) {
            /*? if >= 26.3 {*/
            return buildRawBuilder(oit).build();
            /*?} elif >= 26.2 {*/
            /*RenderPipeline.Builder b = RenderPipeline.builder();
            if (location != null) b.withLocation(location);
            if (vertexShaderId != null) b.withVertexShader(vertexShaderId);
            else if (vertexShaderName != null) b.withVertexShader(vertexShaderName);
            if (fragmentShaderId != null) b.withFragmentShader(fragmentShaderId);
            else if (fragmentShaderName != null) b.withFragmentShader(fragmentShaderName);
            if (useGlobals) b.withBindGroupLayout(BindGroupLayouts.GLOBALS);
            if (useProjection) b.withBindGroupLayout(BindGroupLayouts.PROJECTION);
            if (useDynamicTransforms) b.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS);
            if (useFog) b.withBindGroupLayout(BindGroupLayouts.FOG);
            if (useLighting) b.withBindGroupLayout(BindGroupLayouts.LIGHTING);
            if (useSampler0) b.withBindGroupLayout(BindGroupLayouts.SAMPLER0);
            if (useSampler1) b.withBindGroupLayout(BindGroupLayouts.SAMPLER1);
            if (useSampler2) b.withBindGroupLayout(BindGroupLayouts.SAMPLER2);
            if (vertexFormat != null) b.withVertexBinding(0, vertexFormat);
            b.withPrimitiveTopology(toTopology(topology));
            for (String def : flagDefines) b.withShaderDefine(def);
            for (int i = 0; i < floatDefineNames.size(); i++) {
                b.withShaderDefine(floatDefineNames.get(i), floatDefineValues.get(i));
            }
            b.withDepthStencilState(useDefaultDepthStencil
                    ? DepthStencilState.DEFAULT
                    : new DepthStencilState(toCompareOp(depthOp), writeDepth));
            b.withCull(cull);
            b.withColorTargetState(toColorTargetState(blendMode));
            return b.build();
            *//*?} else {*/
            /*RenderPipeline.Builder b = RenderPipeline.builder();
            if (location != null) b.withLocation(location);
            if (vertexShaderId != null) b.withVertexShader(vertexShaderId);
            else if (vertexShaderName != null) b.withVertexShader(vertexShaderName);
            if (fragmentShaderId != null) b.withFragmentShader(fragmentShaderId);
            else if (fragmentShaderName != null) b.withFragmentShader(fragmentShaderName);
            if (useGlobals) b.withUniform("Globals", UniformType.UNIFORM_BUFFER);
            if (useProjection) b.withUniform("Projection", UniformType.UNIFORM_BUFFER);
            if (useDynamicTransforms) b.withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER);
            if (useFog) b.withUniform("Fog", UniformType.UNIFORM_BUFFER);
            if (useLighting) b.withUniform("Lighting", UniformType.UNIFORM_BUFFER);
            if (useSampler0) b.withSampler("Sampler0");
            if (useSampler1) b.withSampler("Sampler1");
            if (useSampler2) b.withSampler("Sampler2");
            if (vertexFormat != null) b.withVertexFormat(vertexFormat, toVertexMode(topology));
            for (String def : flagDefines) b.withShaderDefine(def);
            for (int i = 0; i < floatDefineNames.size(); i++) {
                b.withShaderDefine(floatDefineNames.get(i), floatDefineValues.get(i));
            }
            b.withDepthStencilState(useDefaultDepthStencil
                    ? DepthStencilState.DEFAULT
                    : new DepthStencilState(toCompareOp(depthOp), writeDepth));
            b.withCull(cull);
            b.withColorTargetState(toColorTargetState(blendMode));
            return b.build();
            *//*?}*/
        }
    }

    private GfxBridge() {
    }

    public static PipelineBuilder pipeline(Identifier location) {
        return new PipelineBuilder(location);
    }

    public static boolean isReverseZPlatform() {
        /*? if >= 26.2 {*/
        return true;
        /*?} else {*/
        /*return false;
        *//*?}*/
    }

    public static double clearFarDepth(boolean irisPackInUse, boolean reverseZDuringShaders) {
        boolean reverseZ = irisPackInUse ? reverseZDuringShaders : isReverseZPlatform();
        return reverseZ ? 0.0 : 1.0;
    }

    public static RenderTarget mainRenderTarget(LevelRenderContext context) {
        /*? if >= 26.2 {*/
        if (context != null) {
            return context.gameRenderer().mainRenderTarget();
        }
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.gameRenderer != null ? mc.gameRenderer.mainRenderTarget() : null;
        /*?} else {*/
        /*Minecraft mc = Minecraft.getInstance();
        return mc != null ? mc.getMainRenderTarget() : null;
        *//*?}*/
    }

    public static RenderTarget mainRenderTarget(Minecraft mc) {
        if (mc == null) {
            return null;
        }
        /*? if >= 26.2 {*/
        return mc.gameRenderer != null ? mc.gameRenderer.mainRenderTarget() : null;
        /*?} else {*/
        /*return mc.getMainRenderTarget();
        *//*?}*/
    }

    public static void prewarmPipeline(GfxPipeline pipeline) {
        if (pipeline == null || !RenderSystem.isOnRenderThread()) {
            return;
        }
        /*? if >= 26.3 {*/
        RenderSystem.getCompiledPipeline(pipeline.raw);
        /*?} else {*/
        /*RenderSystem.getDevice().precompilePipeline(pipeline.raw, null);
        *//*?}*/
    }

    /**
     * Borrows a cleared render-thread {@link ByteBufferBuilder} to avoid per-frame native malloc/free.
     * Callers must close the returned {@link MeshData} before the next frame borrows this buffer.
     */
    public static ByteBufferBuilder borrowScratchByteBuffer(int minCapacity) {
        int desired = Math.max(262144, minCapacity);
        if (pooledByteBuffer == null || pooledByteBufferCapacity < desired) {
            if (pooledByteBuffer != null) {
                pooledByteBuffer.close();
            }
            int alloc = Integer.highestOneBit(Math.max(1, desired - 1)) << 1;
            if (alloc <= 0 || alloc < desired) {
                alloc = desired;
            }
            pooledByteBuffer = new ByteBufferBuilder(alloc);
            pooledByteBufferCapacity = alloc;
        } else {
            pooledByteBuffer.discard();
        }
        return pooledByteBuffer;
    }

    /**
     * Resets writeOffset when a caller aborts mesh building early without calling {@code buildOrThrow()}.
     * Calling {@link ByteBufferBuilder#discard()} directly is a no-op when {@code resultCount == 0}.
     */
    public static void discardScratchBuilder(BufferBuilder builder) {
        if (builder == null) {
            return;
        }
        MeshData unused = builder.build();
        if (unused != null) {
            unused.close();
        }
    }

    public static BufferBuilder newBufferBuilder(ByteBufferBuilder byteBuffer, Topology topology, VertexFormat format) {
        /*? if >= 26.2 {*/
        return new BufferBuilder(byteBuffer, toTopology(topology), format);
        /*?} else {*/
        /*return new BufferBuilder(byteBuffer, toVertexMode(topology), format);
        *//*?}*/
    }

    public static GfxBuffer createStaticVertexBuffer(String debugName, ByteBuffer data) {
        GpuBuffer buf = RenderSystem.getDevice().createBuffer(
                () -> debugName,
                GpuBuffer.USAGE_VERTEX,
                data
        );
        return new GfxBuffer(buf, data.remaining());
    }

    public static GfxBuffer ensurePooledDynamicVertexBuffer(GfxBuffer existing, String debugName, int requiredBytes, ByteBuffer data) {
        int needed = Math.max(requiredBytes, data.remaining());
        if (existing == null || existing.raw == null || existing.capacityBytes < needed) {
            if (existing != null) {
                existing.close();
            }
            int alloc = Math.max(needed, 4096);
            GpuBuffer buf = RenderSystem.getDevice().createBuffer(
                    () -> debugName,
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                    alloc
            );
            existing = new GfxBuffer(buf, alloc);
        }
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(existing.raw.slice(0, data.remaining()), data);
        return existing;
    }

    public static GfxSlice uploadTransientVertexBuffer(String debugName, ByteBuffer data, int vertexSize) {
        /*? if >= 26.2 {*/
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        GpuBufferSlice slice = encoder.transientMemory().uploadGpu(data, vertexSize, GpuBuffer.USAGE_VERTEX);
        return new GfxSlice(slice);
        /*?} else {*/
        /*int slot = transientVertexPoolCursor;
        transientVertexPoolCursor = (transientVertexPoolCursor + 1) % TRANSIENT_POOL_SLOTS;
        int bytes = data.remaining();
        if (transientVertexPool[slot] == null || transientVertexPool[slot].isClosed() || transientVertexPoolCapacities[slot] < bytes) {
            if (transientVertexPool[slot] != null) {
                transientVertexPool[slot].close();
            }
            int alloc = Math.max(bytes, 65536);
            transientVertexPool[slot] = RenderSystem.getDevice().createBuffer(
                    () -> debugName + " Transient Pool #" + slot,
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                    alloc
            );
            transientVertexPoolCapacities[slot] = alloc;
        }
        GpuBufferSlice slice = transientVertexPool[slot].slice(0, bytes);
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(slice, data);
        return new GfxSlice(slice);
        *//*?}*/
    }

    public static GfxPass openRenderPass(
            Supplier<String> name,
            RenderTarget target,
            boolean withDepth
    ) {
        if (target == null) {
            return null;
        }
        GpuTextureView colorView = target.getColorTextureView();
        GpuTextureView depthView = withDepth ? target.getDepthTextureView() : null;
        if (colorView == null || (withDepth && depthView == null)) {
            return null;
        }
        return openRenderPass(name, colorView, Optional.empty(), depthView, OptionalDouble.empty());
    }

    public static GfxPass openRenderPass(
            Supplier<String> name,
            GpuTextureView colorView,
            Optional<Vector4f> clearColor,
            GpuTextureView depthView,
            OptionalDouble clearDepth
    ) {
        if (colorView == null) {
            return null;
        }
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        /*? if >= 26.3 {*/
        Optional<Vector4fc> clearFc = clearColor.map(v -> v);
        RenderPass rawPass = depthView != null
                ? encoder.createRenderPass(name, colorView, clearFc, depthView, clearDepth)
                : encoder.createRenderPass(name, colorView, clearFc);
        /*?} elif >= 26.2 {*/
        /*RenderPass rawPass = depthView != null
                ? encoder.createRenderPass(name, colorView, Optional.ofNullable(clearColor.orElse(null)), depthView, clearDepth)
                : encoder.createRenderPass(name, colorView, Optional.ofNullable(clearColor.orElse(null)));
        *//*?} else {*/
        /*OptionalInt argb = clearColor.isPresent()
                ? OptionalInt.of(packClearColor(clearColor.get()))
                : OptionalInt.empty();
        RenderPass rawPass = depthView != null
                ? encoder.createRenderPass(name, colorView, argb, depthView, clearDepth)
                : encoder.createRenderPass(name, colorView, argb);
        *//*?}*/
        SHARED_PASS.attach(rawPass);
        return SHARED_PASS;
    }

    public static GfxPass wrapPass(RenderPass rawPass) {
        if (rawPass == null) {
            return null;
        }
        EXTERNAL_PASS.attach(rawPass);
        return EXTERNAL_PASS;
    }

    public static RenderType createEntityRenderType(
            String name,
            GfxPipeline pipeline,
            Identifier texture,
            boolean sortOnUpload,
            boolean useOitLightning,
            PipelineBuilder oitFlameBuilder
    ) {
        RenderSetup.RenderSetupBuilder setup = RenderSetup.builder(pipeline.raw);
        if (texture != null) {
            setup.withTexture("Sampler0", texture);
        }
        /*? if >= 26.3 {*/
        if (useOitLightning) {
            setup.setOitPipelines(RenderPipelines.OIT_LIGHTNING);
        } else if (oitFlameBuilder != null) {
            OitPipelineSet oitSet = OitPipelineSet.builder(
                    name + "_oit",
                    oitFlameBuilder.buildRawBuilder(true)
            ).build();
            setup.setOitPipelines(oitSet);
        }
        /*?}*/
        if (sortOnUpload) {
            setup.sortOnUpload();
        }
        return RenderTypeAccessor.secretfire$create(name, setup.createRenderSetup());
    }

    public static RenderType createSimpleRenderType(
            String name,
            GfxPipeline pipeline,
            Identifier texture,
            boolean useLightmap,
            boolean useOverlay,
            boolean affectsCrumbling,
            boolean sortOnUpload
    ) {
        RenderSetup.RenderSetupBuilder setup = RenderSetup.builder(pipeline.raw);
        if (texture != null) {
            setup.withTexture("Sampler0", texture);
        }
        if (useLightmap) setup.useLightmap();
        if (useOverlay) setup.useOverlay();
        if (affectsCrumbling) setup.affectsCrumbling();
        if (sortOnUpload) setup.sortOnUpload();
        return RenderTypeAccessor.secretfire$create(name, setup.createRenderSetup());
    }

    public static GfxSlice getProjectionBuffer(ProjectionMatrixBuffer buf, org.joml.Matrix4f mat) {
        return new GfxSlice(buf.getBuffer(mat));
    }

    public static GfxSlice getProjectionBuffer(ProjectionMatrixBuffer buf, Projection proj) {
        return new GfxSlice(buf.getBuffer(proj));
    }

    public static GfxSlice getCurrentProjectionSlice() {
        return new GfxSlice(RenderSystem.getProjectionMatrixBuffer());
    }

    public static ProjectionType getCurrentProjectionType() {
        return RenderSystem.getProjectionType();
    }

    public static void setProjection(GfxSlice slice, ProjectionType type) {
        if (slice != null && slice.raw != null && type != null) {
            RenderSystem.setProjectionMatrix(slice.raw, type);
        }
    }

    public static void backupAndSetProjection(GfxSlice slice, ProjectionType type) {
        RenderSystem.backupProjectionMatrix();
        if (slice != null && slice.raw != null) {
            RenderSystem.setProjectionMatrix(slice.raw, type);
        }
    }

    public static void restoreProjection() {
        RenderSystem.restoreProjectionMatrix();
    }

    public static void releaseSharedPools() {
        if (pooledByteBuffer != null) {
            pooledByteBuffer.close();
            pooledByteBuffer = null;
            pooledByteBufferCapacity = 0;
        }
        /*? if < 26.2 {*/
        /*for (int i = 0; i < TRANSIENT_POOL_SLOTS; i++) {
            if (transientVertexPool[i] != null) {
                transientVertexPool[i].close();
                transientVertexPool[i] = null;
                transientVertexPoolCapacities[i] = 0;
            }
        }
        transientVertexPoolCursor = 0;
        *//*?}*/
    }

    private static CompareOp toCompareOp(DepthOp op) {
        return switch (op) {
            case WORLD_DEFAULT -> isReverseZPlatform() ? CompareOp.GREATER_THAN_OR_EQUAL : CompareOp.LESS_THAN_OR_EQUAL;
            case LESS_THAN_OR_EQUAL -> CompareOp.LESS_THAN_OR_EQUAL;
            case GREATER_THAN_OR_EQUAL -> CompareOp.GREATER_THAN_OR_EQUAL;
            case ALWAYS_PASS -> CompareOp.ALWAYS_PASS;
        };
    }

    private static ColorTargetState toColorTargetState(BlendMode mode) {
        return switch (mode) {
            case DEFAULT -> ColorTargetState.DEFAULT;
            case TRANSLUCENT -> new ColorTargetState(BlendFunction.TRANSLUCENT);
            case ADDITIVE -> new ColorTargetState(BlendFunction.ADDITIVE);
            case LIGHTNING -> new ColorTargetState(BlendFunction.LIGHTNING);
            case ADDITIVE_RGB_PRESERVE_ALPHA -> {
                /*? if >= 26.2 {*/
                yield new ColorTargetState(new BlendFunction(
                        BlendFactor.SRC_ALPHA,
                        BlendFactor.ONE,
                        BlendFactor.ONE,
                        BlendFactor.ONE_MINUS_SRC_ALPHA
                ));
                /*?} else {*/
                /*yield new ColorTargetState(new BlendFunction(
                        SourceFactor.SRC_ALPHA,
                        DestFactor.ONE,
                        SourceFactor.ONE,
                        DestFactor.ONE_MINUS_SRC_ALPHA
                ));
                *//*?}*/
            }
        };
    }

    /*? if >= 26.2 {*/
    private static PrimitiveTopology toTopology(Topology topology) {
        return switch (topology) {
            case QUADS -> PrimitiveTopology.QUADS;
            case TRIANGLES -> PrimitiveTopology.TRIANGLES;
            case LINES -> PrimitiveTopology.LINES;
        };
    }
    /*?} else {*/
    /*private static VertexFormat.Mode toVertexMode(Topology topology) {
        return switch (topology) {
            case QUADS -> VertexFormat.Mode.QUADS;
            case TRIANGLES -> VertexFormat.Mode.TRIANGLES;
            case LINES -> VertexFormat.Mode.LINES;
        };
    }

    private static int packClearColor(Vector4f v) {
        if (v.x() == 0.0f && v.y() == 0.0f && v.z() == 0.0f && v.w() == 0.0f) {
            return 0;
        }
        return ((int) (v.w() * 255.0f) << 24)
                | ((int) (v.x() * 255.0f) << 16)
                | ((int) (v.y() * 255.0f) << 8)
                | (int) (v.z() * 255.0f);
    }
    *//*?}*/

    public static Screen currentScreen(Minecraft mc) {
        if (mc == null) {
            return null;
        }
        /*? if >= 26.2 {*/
        return mc.gui != null ? mc.gui.screen() : null;
        /*?} else {*/
        /*return mc.screen;*/
        /*?}*/
    }

    public static BossHealthOverlay bossOverlay(Minecraft mc) {
        if (mc == null || mc.gui == null) {
            return null;
        }
        /*? if >= 26.2 {*/
        return mc.gui.hud != null ? mc.gui.hud.getBossOverlay() : null;
        /*?} else {*/
        /*return mc.gui.getBossOverlay();*/
        /*?}*/
    }

    public static float partialTicks(LevelTerrainRenderContext context) {
        /*? if >= 26.3 {*/
        return context.levelState().worldPartialTicks;
        /*?} else {*/
        /*return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);*/
        /*?}*/
    }

    public static int lightCoords(BlockAndLightGetter level, BlockPos pos) {
        /*? if >= 26.2 {*/
        return LightCoordsUtil.getLightCoords(level, pos);
        /*?} else {*/
        /*return net.minecraft.client.renderer.LevelRenderer.getLightCoords(level, pos);*/
        /*?}*/
    }

    public static boolean isKeyDown(int keyCode) {
        /*? if >= 26.3 {*/
        return InputConstants.isKeyDown(keyCode);
        /*?} else {*/
        /*Minecraft mc = Minecraft.getInstance();
        return mc.getWindow() != null && InputConstants.isKeyDown(mc.getWindow(), keyCode);*/
        /*?}*/
    }
}
