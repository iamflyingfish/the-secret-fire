package com.secretfire.client.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.secretfire.SecretFireMod;
import com.secretfire.client.gfx.GfxBridge;
import com.secretfire.mixin.client.RenderTypeAccessor;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/*? if >= 26.3 {*/
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.StagedVertexBuffer;
/*?} elif >= 26.2 {*/
/*import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.BlendFactor;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.systems.RenderPass;
import net.minecraft.client.renderer.StagedVertexBuffer;
*//*?} else {*/
/*import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import com.mojang.blaze3d.systems.RenderPass;
*//*?}*/

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Optional, zero-hard-dependency integration bridge for Iris Shaders on MC 26.3.
 * Uses FabricLoader detection and cached reflection/MethodHandles so the mod compiles
 * and runs cleanly even when Iris is absent.
 */
public final class IrisCompat {
    private static final boolean IRIS_LOADED = FabricLoader.getInstance().isModLoaded("iris");

    private static volatile boolean apiInitialized = false;
    private static volatile boolean cachedShaderPackInUse = false;
    private static volatile long lastShaderCheckNanos = 0L;
    private static final long SHADER_STATE_TTL_NANOS = 50_000_000L;
    private static volatile boolean apiUnavailable = false;
    private static Object irisApiInstance;
    private static MethodHandle mhIsShaderPackInUse;
    private static MethodHandle mhIsRenderingShadowPass;
    private static MethodHandle mhIsReverseZDuringShaders;
    private static MethodHandle mhAssignPipeline;
    private static MethodHandle mhAssignPipelineShadow;
    private static Class<?> clsIrisProgram;
    private static Class<?> clsIrisShadowProgram;
    private static Field fldImmediateIsRenderingLevel;
    private static Object capturedRenderingStateInstance;
    private static MethodHandle mhGetGbufferProjection;

    private static final Set<RenderPipeline> MAPPED_DEBRIS_PIPELINES = ConcurrentHashMap.newKeySet();

    /*? if >= 26.2 {*/
    private static final BlendFunction ADDITIVE_RGB_PRESERVE_ALPHA = new BlendFunction(
            BlendFactor.SRC_ALPHA,
            BlendFactor.ONE,
            BlendFactor.ONE,
            BlendFactor.ONE_MINUS_SRC_ALPHA
    );
    /*?} else {*/
    /*private static final BlendFunction ADDITIVE_RGB_PRESERVE_ALPHA = new BlendFunction(
            SourceFactor.SRC_ALPHA,
            DestFactor.ONE,
            SourceFactor.ONE,
            DestFactor.ONE_MINUS_SRC_ALPHA
    );
    *//*?}*/

    private static RenderPipeline irisParticleTranslucentPipeline;
    private static RenderPipeline irisParticleTranslucentStdZPipeline;
    private static RenderPipeline irisParticleAdditivePipeline;
    private static RenderPipeline irisParticleAdditiveStdZPipeline;
    private static RenderPipeline irisParticleXrayAdditivePipeline;
    private static ProjectionMatrixBuffer skyProjectionBuffer;
    private static IrisBatch sharedIrisBatch;
    private static final Matrix4f SCRATCH_SKY_PROJ = new Matrix4f();
    private static final Map<Identifier, RenderType> IRIS_PARTICLE_TRANSLUCENT_TYPES = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderType> IRIS_PARTICLE_TRANSLUCENT_STDZ_TYPES = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderType> IRIS_PARTICLE_ADDITIVE_TYPES = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderType> IRIS_PARTICLE_ADDITIVE_STDZ_TYPES = new ConcurrentHashMap<>();
    private static final Map<Identifier, RenderType> IRIS_PARTICLE_XRAY_ADDITIVE_TYPES = new ConcurrentHashMap<>();

    private IrisCompat() {
    }

    public static boolean isIrisLoaded() {
        return IRIS_LOADED;
    }

    public static boolean isShaderPackInUse() {
        if (!IRIS_LOADED || !ensureApi()) {
            return false;
        }
        // Every sky/entity/particle draw asks this question, many times per frame. One volatile read
        // instead of hundreds of reflective invokes; refreshShaderPackState() keeps it under 50ms old.
        if (System.nanoTime() - lastShaderCheckNanos > SHADER_STATE_TTL_NANOS) {
            refreshShaderPackState();
        }
        return cachedShaderPackInUse;
    }

    /** Re-reads Iris's shaderpack state. Cheap enough to call once a tick and once per render frame. */
    public static void refreshShaderPackState() {
        if (!IRIS_LOADED || !ensureApi()) {
            return;
        }
        try {
            cachedShaderPackInUse = (boolean) mhIsShaderPackInUse.invoke(irisApiInstance);
        } catch (Throwable ignored) {
            cachedShaderPackInUse = false;
        }
        lastShaderCheckNanos = System.nanoTime();
    }

    /** Whether the target has usable colour and depth views; a null check is not enough during a resize. */
    public static boolean isRenderTargetValid(com.mojang.blaze3d.pipeline.RenderTarget target) {
        return target != null
                && target.width > 0
                && target.height > 0
                && target.getColorTextureView() != null
                && target.getDepthTextureView() != null;
    }

    public static boolean isRenderingShadowPass() {
        if (!IRIS_LOADED || !ensureApi()) {
            return false;
        }
        try {
            return (boolean) mhIsRenderingShadowPass.invoke(irisApiInstance);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isIrisRenderingLevel() {
        if (!isShaderPackInUse() || fldImmediateIsRenderingLevel == null) {
            return false;
        }
        try {
            return fldImmediateIsRenderingLevel.getBoolean(null);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isReverseZDuringShaders() {
        if (!IRIS_LOADED || !ensureApi()) {
            return GfxBridge.isReverseZPlatform();
        }
        if (mhIsReverseZDuringShaders != null) {
            try {
                return (boolean) mhIsReverseZDuringShaders.invoke(irisApiInstance);
            } catch (Throwable ignored) {
            }
        }
        return GfxBridge.isReverseZPlatform() && !isRenderingShadowPass();
    }

    public static double farClearDepth() {
        return (isShaderPackInUse() && !isReverseZDuringShaders()) ? 1.0 : 0.0;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void assignPipeline(RenderPipeline pipeline, String irisProgramName) {
        if (!IRIS_LOADED || pipeline == null || !ensureApi()) {
            return;
        }
        try {
            Object enumVal = Enum.valueOf((Class<Enum>) clsIrisProgram, irisProgramName);
            mhAssignPipeline.invoke(irisApiInstance, pipeline, enumVal);
        } catch (IllegalStateException ignored) {
            // Already assigned
        } catch (Throwable t) {
            SecretFireMod.LOGGER.warn("Failed to assign Iris program {} for pipeline {}", irisProgramName, pipeline.getLocation(), t);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void assignPipelineShadow(RenderPipeline pipeline, String irisShadowProgramName) {
        if (!IRIS_LOADED || pipeline == null || !ensureApi()) {
            return;
        }
        try {
            Object enumVal = Enum.valueOf((Class<Enum>) clsIrisShadowProgram, irisShadowProgramName);
            mhAssignPipelineShadow.invoke(irisApiInstance, pipeline, enumVal);
        } catch (IllegalStateException ignored) {
            // Already assigned
        } catch (Throwable t) {
            SecretFireMod.LOGGER.warn("Failed to assign Iris shadow program {} for pipeline {}", irisShadowProgramName, pipeline.getLocation(), t);
        }
    }

    public static void assignPipeline(GfxBridge.GfxPipeline pipeline, String irisProgramName) {
        if (pipeline != null) {
            assignPipeline(pipeline.raw(), irisProgramName);
        }
    }

    public static void assignPipelineShadow(GfxBridge.GfxPipeline pipeline, String irisShadowProgramName) {
        if (pipeline != null) {
            assignPipelineShadow(pipeline.raw(), irisShadowProgramName);
        }
    }

    public static void registerDebrisPipelineMapping(GfxBridge.GfxPipeline debrisPipeline) {
        if (debrisPipeline != null) {
            registerDebrisPipelineMapping(debrisPipeline.raw());
        }
    }

    public static void registerDebrisPipelineMapping(RenderPipeline debrisPipeline) {
        if (!IRIS_LOADED || debrisPipeline == null || !MAPPED_DEBRIS_PIPELINES.add(debrisPipeline)) {
            return;
        }
        assignPipeline(debrisPipeline, "ENTITIES_TRANSLUCENT");
        assignPipelineShadow(debrisPipeline, "SHADOW_ENTITIES");
    }

    public static void invalidateCachedSkyTargets() {
        // Legacy proxy cache removed; Iris effects render via native BufferSource + RenderType in AFTER_TRANSLUCENT_FEATURES.
    }

    /**
     * Copies Iris's active gbuffer Standard-Z projection matrix when a shader pack is active.
     */
    public static boolean copyActiveProjectionMatrix(Matrix4f out) {
        if (!IRIS_LOADED || out == null || !ensureApi() || mhGetGbufferProjection == null || capturedRenderingStateInstance == null) {
            return false;
        }
        try {
            Object proj = mhGetGbufferProjection.invoke(capturedRenderingStateInstance);
            if (proj instanceof Matrix4fc m) {
                out.set(m);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * Iris-compatible translucent RenderType with depthTest=true, depthMask=false, cull=false,
     * mapped to Iris PARTICLES_TRANSLUCENT so all major packs composite and tone-map cleanly.
     */
    public static RenderType particleTranslucent(Identifier texture) {
        boolean reverseZ = GfxBridge.isReverseZPlatform() && isReverseZDuringShaders();
        Map<Identifier, RenderType> cache = reverseZ
                ? IRIS_PARTICLE_TRANSLUCENT_TYPES
                : IRIS_PARTICLE_TRANSLUCENT_STDZ_TYPES;
        return cache.computeIfAbsent(texture, tex -> RenderTypeAccessor.secretfire$create(
                (reverseZ ? "secretfire_iris_particle_translucent_" : "secretfire_iris_particle_translucent_stdz_")
                        + tex.getPath().replace('/', '_'),
                RenderSetup.builder(getOrCreateParticlePipeline(false, true, reverseZ))
                        .withTexture("Sampler0", tex)
                        .useLightmap()
                        .sortOnUpload()
                        .createRenderSetup()
        ));
    }

    /**
     * Iris-compatible additive glow RenderType with depthTest=true, depthMask=false, cull=false,
     * preserving alpha accumulation across translucent G-buffer targets (e.g. Photon colortex13).
     */
    public static RenderType particleAdditive(Identifier texture) {
        boolean reverseZ = GfxBridge.isReverseZPlatform() && isReverseZDuringShaders();
        Map<Identifier, RenderType> cache = reverseZ
                ? IRIS_PARTICLE_ADDITIVE_TYPES
                : IRIS_PARTICLE_ADDITIVE_STDZ_TYPES;
        return cache.computeIfAbsent(texture, tex -> RenderTypeAccessor.secretfire$create(
                (reverseZ ? "secretfire_iris_particle_additive_" : "secretfire_iris_particle_additive_stdz_")
                        + tex.getPath().replace('/', '_'),
                RenderSetup.builder(getOrCreateParticlePipeline(true, true, reverseZ))
                        .withTexture("Sampler0", tex)
                        .useLightmap()
                        // No sortOnUpload: additive blending is commutative, so sorting 700+ stars on the
                        // CPU every frame bought nothing but frame time.
                        .createRenderSetup()
        ));
    }

    /**
     * Iris-compatible X-ray additive glow RenderType (depthTest ALWAYS, depthMask=false)
     * for through-wall seeker beacons.
     */
    public static RenderType particleXrayAdditive(Identifier texture) {
        return IRIS_PARTICLE_XRAY_ADDITIVE_TYPES.computeIfAbsent(texture, tex -> RenderTypeAccessor.secretfire$create(
                "secretfire_iris_particle_xray_" + tex.getPath().replace('/', '_'),
                RenderSetup.builder(getOrCreateParticlePipeline(true, false, false))
                        .withTexture("Sampler0", tex)
                        .useLightmap()
                        .createRenderSetup()
        ));
    }

    private static synchronized RenderPipeline getOrCreateParticlePipeline(boolean additive, boolean depthTest, boolean reverseZ) {
        if (additive && !depthTest) {
            if (irisParticleXrayAdditivePipeline == null) {
                irisParticleXrayAdditivePipeline = buildParticlePipeline("pipeline/iris_particle_xray", true, false, false);
            }
            return irisParticleXrayAdditivePipeline;
        }
        if (additive) {
            if (reverseZ) {
                if (irisParticleAdditivePipeline == null) {
                    irisParticleAdditivePipeline = buildParticlePipeline("pipeline/iris_particle_additive", true, true, true);
                }
                return irisParticleAdditivePipeline;
            }
            if (irisParticleAdditiveStdZPipeline == null) {
                irisParticleAdditiveStdZPipeline = buildParticlePipeline("pipeline/iris_particle_additive_stdz", true, true, false);
            }
            return irisParticleAdditiveStdZPipeline;
        }
        if (reverseZ) {
            if (irisParticleTranslucentPipeline == null) {
                irisParticleTranslucentPipeline = buildParticlePipeline("pipeline/iris_particle_translucent", false, true, true);
            }
            return irisParticleTranslucentPipeline;
        }
        if (irisParticleTranslucentStdZPipeline == null) {
            irisParticleTranslucentStdZPipeline = buildParticlePipeline("pipeline/iris_particle_translucent_stdz", false, true, false);
        }
        return irisParticleTranslucentStdZPipeline;
    }

    private static RenderPipeline buildParticlePipeline(String locationPath, boolean additive, boolean depthTest, boolean reverseZ) {
        boolean useReverseZ = reverseZ && GfxBridge.isReverseZPlatform() && IrisCompat.isReverseZDuringShaders();
        RenderPipeline pipeline = RenderPipeline.builder(RenderPipelines.PARTICLE_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("secretfire", locationPath))
                .withCull(false)
                .withColorTargetState(new ColorTargetState(additive ? ADDITIVE_RGB_PRESERVE_ALPHA : BlendFunction.TRANSLUCENT))
                .withDepthStencilState(new DepthStencilState(
                        depthTest
                                ? (useReverseZ ? CompareOp.GREATER_THAN_OR_EQUAL : CompareOp.LESS_THAN_OR_EQUAL)
                                : CompareOp.ALWAYS_PASS,
                        false))
                .build();
        assignPipeline(pipeline, "PARTICLES_TRANSLUCENT");
        return pipeline;
    }

    /**
     * Emits a camera-facing billboard quad using DefaultVertexFormat.PARTICLE layout (Pos, UV0, Color, UV2).
     */
    public static void emitBillboardQuad(
            VertexConsumer vc,
            float cx,
            float cy,
            float cz,
            Vector3f right,
            Vector3f up,
            float halfW,
            float halfH,
            float rollRad,
            float r,
            float g,
            float b,
            float a
    ) {
        float cos = rollRad == 0.0f ? 1.0f : Mth.cos(rollRad);
        float sin = rollRad == 0.0f ? 0.0f : Mth.sin(rollRad);
        float rx = (right.x * cos + up.x * sin) * halfW;
        float ry = (right.y * cos + up.y * sin) * halfW;
        float rz = (right.z * cos + up.z * sin) * halfW;
        float ux = (up.x * cos - right.x * sin) * halfH;
        float uy = (up.y * cos - right.y * sin) * halfH;
        float uz = (up.z * cos - right.z * sin) * halfH;

        emitParticleVertex(vc, cx - rx - ux, cy - ry - uy, cz - rz - uz, 0.0f, 0.0f, r, g, b, a);
        emitParticleVertex(vc, cx + rx - ux, cy + ry - uy, cz + rz - uz, 1.0f, 0.0f, r, g, b, a);
        emitParticleVertex(vc, cx + rx + ux, cy + ry + uy, cz + rz + uz, 1.0f, 1.0f, r, g, b, a);
        emitParticleVertex(vc, cx - rx + ux, cy - ry + uy, cz - rz + uz, 0.0f, 1.0f, r, g, b, a);
    }

    public static void emitParticleVertex(
            VertexConsumer vc,
            float x,
            float y,
            float z,
            float u,
            float v,
            float r,
            float g,
            float b,
            float a
    ) {
        int ri = Mth.clamp(Math.round(r * 255.0f), 0, 255);
        int gi = Mth.clamp(Math.round(g * 255.0f), 0, 255);
        int bi = Mth.clamp(Math.round(b * 255.0f), 0, 255);
        int ai = Mth.clamp(Math.round(a * 255.0f), 0, 255);
        vc.addVertex(x, y, z)
                .setUv(u, v)
                .setColor(ri, gi, bi, ai)
                .setLight(LightCoordsUtil.FULL_BRIGHT);
    }

    /**
     * Emits a camera-facing billboard quad using DefaultVertexFormat.ENTITY layout
     * (Pos, Color, UV0, Overlay, UV2, Normal) for RenderTypes.entityTranslucent / entityTranslucentEmissive.
     */
    public static void emitEntityBillboardQuad(
            VertexConsumer vc,
            float cx,
            float cy,
            float cz,
            Vector3f right,
            Vector3f up,
            float halfW,
            float halfH,
            float rollRad,
            float r,
            float g,
            float b,
            float a
    ) {
        if (!Float.isFinite(cx) || !Float.isFinite(cy) || !Float.isFinite(cz)
                || !Float.isFinite(halfW) || !Float.isFinite(halfH)) {
            return;
        }
        float cos = rollRad == 0.0f ? 1.0f : Mth.cos(rollRad);
        float sin = rollRad == 0.0f ? 0.0f : Mth.sin(rollRad);
        float rx = (right.x * cos + up.x * sin) * halfW;
        float ry = (right.y * cos + up.y * sin) * halfW;
        float rz = (right.z * cos + up.z * sin) * halfW;
        float ux = (up.x * cos - right.x * sin) * halfH;
        float uy = (up.y * cos - right.y * sin) * halfH;
        float uz = (up.z * cos - right.z * sin) * halfH;

        // Point billboard normal back toward the camera origin (view-aligned, finite)
        float nx = -cx;
        float ny = -cy;
        float nz = -cz;
        float nLenSq = nx * nx + ny * ny + nz * nz;
        if (nLenSq > 1.0E-8f && Float.isFinite(nLenSq)) {
            float inv = 1.0f / (float) Math.sqrt(nLenSq);
            nx *= inv;
            ny *= inv;
            nz *= inv;
        } else {
            nx = right.y * up.z - right.z * up.y;
            ny = right.z * up.x - right.x * up.z;
            nz = right.x * up.y - right.y * up.x;
        }

        emitEntityVertex(vc, cx - rx - ux, cy - ry - uy, cz - rz - uz, 0.0f, 1.0f, r, g, b, a, nx, ny, nz);
        emitEntityVertex(vc, cx + rx - ux, cy + ry - uy, cz + rz - uz, 1.0f, 1.0f, r, g, b, a, nx, ny, nz);
        emitEntityVertex(vc, cx + rx + ux, cy + ry + uy, cz + rz + uz, 1.0f, 0.0f, r, g, b, a, nx, ny, nz);
        emitEntityVertex(vc, cx - rx + ux, cy - ry + uy, cz - rz + uz, 0.0f, 0.0f, r, g, b, a, nx, ny, nz);
    }

    /**
     * Emits a vertex in DefaultVertexFormat.ENTITY layout with normalized finite normals
     * and LightCoordsUtil.FULL_BRIGHT so Iris shadow and G-buffer entity passes accept it cleanly.
     */
    public static void emitEntityVertex(
            VertexConsumer vc,
            float x,
            float y,
            float z,
            float u,
            float v,
            float r,
            float g,
            float b,
            float a,
            float nx,
            float ny,
            float nz
    ) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
            return;
        }
        float nLenSq = nx * nx + ny * ny + nz * nz;
        if (nLenSq > 1.0E-8f && Float.isFinite(nLenSq)) {
            float inv = 1.0f / (float) Math.sqrt(nLenSq);
            nx *= inv;
            ny *= inv;
            nz *= inv;
        } else {
            nx = 0.0f;
            ny = 1.0f;
            nz = 0.0f;
        }
        int ri = Mth.clamp(Math.round(r * 255.0f), 0, 255);
        int gi = Mth.clamp(Math.round(g * 255.0f), 0, 255);
        int bi = Mth.clamp(Math.round(b * 255.0f), 0, 255);
        int ai = Mth.clamp(Math.round(a * 255.0f), 0, 255);
        vc.addVertex(x, y, z)
                .setColor(ri, gi, bi, ai)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightCoordsUtil.FULL_BRIGHT)
                .setNormal(nx, ny, nz);
    }

    /**
     * Extracts world-space camera right (+X view) and up (+Y view) unit vectors from an
     * orthonormal view rotation matrix.
     */
    public static void extractCameraAxes(Matrix4fc viewRot, Vector3f outRight, Vector3f outUp) {
        outRight.set(viewRot.m00(), viewRot.m10(), viewRot.m20());
        if (outRight.lengthSquared() > 1.0E-8f) {
            outRight.normalize();
        } else {
            outRight.set(1.0f, 0.0f, 0.0f);
        }
        outUp.set(viewRot.m01(), viewRot.m11(), viewRot.m21());
        if (outUp.lengthSquared() > 1.0E-8f) {
            outUp.normalize();
        } else {
            outUp.set(0.0f, 1.0f, 0.0f);
        }
    }

    /**
     * Builds a Standard-Z sky projection slice that maps local sky geometry (at {@code skyRadius})
     * behind loaded chunk terrain while preserving short ModelView distance so shader fog/cutoffs
     * do not erase distant sky domes, stars, or auroras.
     */
    public static IrisBatch getSharedBatch() {
        if (sharedIrisBatch == null) {
            sharedIrisBatch = new IrisBatch();
        }
        return sharedIrisBatch;
    }

    public static final String GROUP_SKY_DOME = "sky_dome";
    public static final String GROUP_OPENING_METEOR = "opening_meteor";
    public static final String GROUP_WORLD_VISUALS = "world_visuals";
    public static final String GROUP_SECRET_FIRE_CORE = "secret_fire_core";

    public static void beginIrisFrame() {
        refreshShaderPackState();
        if (sharedIrisBatch != null) {
            sharedIrisBatch.beginFrame();
        }
    }

    /**
     * Reusable staged vertex batch for drawing MC RenderTypes inside an active level RenderPass.
     * Vertices are staged and uploaded BEFORE the RenderPass begins, then drawn during the pass
     * without calling StagedVertexBuffer.upload() while a RenderPass is open.
     */
    /*? if >= 26.2 {*/
    public static final class IrisBatch {
        private final StagedVertexBuffer buffer =
                new StagedVertexBuffer(() -> "SecretFire Iris Translucent Batch", 1 << 20);
        private final Map<String, List<Map<RenderType, StagedVertexBuffer.Draw>>> stagedGroups = new LinkedHashMap<>();
        private final Set<RenderType> preparedRenderTypes = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        private static boolean loggedDrawGroupFailure = false;
        private final Map<RenderType, DrawVertexConsumer> activeSegmentConsumers = new LinkedHashMap<>();
        private String activeGroup = null;
        private Map<RenderType, StagedVertexBuffer.Draw> currentSegment = null;
        private boolean uploaded = false;

        public void beginFrame() {
            stagedGroups.clear();
            activeSegmentConsumers.clear();
            activeGroup = null;
            currentSegment = null;
            uploaded = false;
            buffer.endFrame();
        }

        public void beginGroup(String groupId) {
            activeGroup = groupId;
            currentSegment = null;
            activeSegmentConsumers.clear();
        }

        public VertexConsumer getBuffer(RenderType rt) {
            if (activeGroup == null) {
                activeGroup = "default";
            }
            if (currentSegment == null) {
                currentSegment = new LinkedHashMap<>();
                activeSegmentConsumers.clear();
                stagedGroups.computeIfAbsent(activeGroup, k -> new ArrayList<>()).add(currentSegment);
            }
            DrawVertexConsumer consumer = activeSegmentConsumers.get(rt);
            if (consumer == null) {
                VertexSorting sorting = rt.sortOnUpload()
                        ? RenderSystem.getProjectionType().vertexSorting()
                        : null;
                StagedVertexBuffer.Draw draw = buffer.appendDraw(rt.format(), rt.primitiveTopology(), sorting);
                currentSegment.put(rt, draw);
                consumer = new DrawVertexConsumer(buffer, draw);
                activeSegmentConsumers.put(rt, consumer);
            }
            return consumer;
        }

        public void finishSegment() {
            currentSegment = null;
            activeSegmentConsumers.clear();
        }

        public void uploadAll() {
            if (stagedGroups.isEmpty() || uploaded) {
                return;
            }
            prepareStagedRenderTypes();
            buffer.upload();
            uploaded = true;
        }

        private void prepareStagedRenderTypes() {
            preparedRenderTypes.clear();
            for (List<Map<RenderType, StagedVertexBuffer.Draw>> segments : stagedGroups.values()) {
                for (Map<RenderType, StagedVertexBuffer.Draw> segment : segments) {
                    for (RenderType rt : segment.keySet()) {
                        if (!preparedRenderTypes.add(rt)) {
                            continue;
                        }
                        try {
                            rt.prepare();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        }

        public boolean hasGroup(String groupId) {
            return uploaded && stagedGroups.containsKey(groupId);
        }

        public void drawGroup(String groupId, GfxBridge.GfxPass pass) {
            drawGroup(groupId, pass != null ? pass.raw() : null);
        }

        public void drawGroup(String groupId, RenderPass pass) {
            if (!uploaded) {
                return;
            }
            /*? if >= 26.3 {*/
            if (pass == null) {
                return;
            }
            /*?}*/
            List<Map<RenderType, StagedVertexBuffer.Draw>> segments = stagedGroups.get(groupId);
            if (segments == null || segments.isEmpty()) {
                return;
            }
            for (int s = 0; s < segments.size(); s++) {
                Map<RenderType, StagedVertexBuffer.Draw> segment = segments.get(s);
                for (Map.Entry<RenderType, StagedVertexBuffer.Draw> entry : segment.entrySet()) {
                    StagedVertexBuffer.ExecuteInfo info = buffer.getExecuteInfo(entry.getValue());
                    if (info != null) {
                        try {
                            /*? if >= 26.3 {*/
                            entry.getKey().prepare().drawFromBuffer(info, pass);
                            /*?} else {*/
                            /*entry.getKey().prepare().drawFromBuffer(info);
                            *//*?}*/
                        } catch (Throwable t) {
                            if (!loggedDrawGroupFailure) {
                                loggedDrawGroupFailure = true;
                                SecretFireMod.LOGGER.warn(
                                        "Iris draw group {} skipped a RenderType; further failures stay silent", groupId, t);
                            }
                        }
                    }
                }
            }
        }

        public void endExecute() {
            stagedGroups.clear();
            activeSegmentConsumers.clear();
            activeGroup = null;
            currentSegment = null;
            uploaded = false;
            buffer.endDraw();
        }
    }

    private static final class DrawVertexConsumer implements VertexConsumer {
        private final StagedVertexBuffer buffer;
        private final StagedVertexBuffer.Draw draw;

        private DrawVertexConsumer(StagedVertexBuffer buffer, StagedVertexBuffer.Draw draw) {
            this.buffer = buffer;
            this.draw = draw;
        }

        private VertexConsumer active() {
            return buffer.getVertexBuilder(draw);
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            active().addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            active().setColor(r, g, b, a);
            return this;
        }

        @Override
        public VertexConsumer setColor(int packedColor) {
            active().setColor(packedColor);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            active().setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            active().setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            active().setUv2(u, v);
            return this;
        }

        /*? if >= 26.3 {*/
        @Override
        public VertexConsumer setUv3(float u, float v) {
            active().setUv3(u, v);
            return this;
        }
        /*?}*/

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            active().setNormal(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            active().setLineWidth(width);
            return this;
        }

        @Override
        public void addVertex(
                float x, float y, float z,
                int color,
                float u, float v,
                int packedOverlay,
                int packedLight,
                float nx, float ny, float nz
        ) {
            active().addVertex(x, y, z, color, u, v, packedOverlay, packedLight, nx, ny, nz);
        }
    }
    /*?} else {*/
    /*public static final class IrisBatch {
        private static final class BuiltDraw {
            final RenderType type;
            final MeshData mesh;
            BuiltDraw(RenderType type, MeshData mesh) {
                this.type = type;
                this.mesh = mesh;
            }
        }

        private final Map<String, List<Map<RenderType, BufferBuilder>>> stagedGroups = new LinkedHashMap<>();
        private final List<ByteBufferBuilder> frameByteBuilders = new ArrayList<>();
        private final Map<String, List<BuiltDraw>> builtGroups = new LinkedHashMap<>();
        private final Map<RenderType, BufferBuilder> activeSegmentConsumers = new LinkedHashMap<>();
        private static boolean loggedDrawGroupFailure = false;
        private String activeGroup = null;
        private Map<RenderType, BufferBuilder> currentSegment = null;
        private boolean uploaded = false;

        public void beginFrame() {
            endExecute();
        }

        public void beginGroup(String groupId) {
            activeGroup = groupId;
            currentSegment = null;
            activeSegmentConsumers.clear();
        }

        public VertexConsumer getBuffer(RenderType rt) {
            if (activeGroup == null) {
                activeGroup = "default";
            }
            if (currentSegment == null) {
                currentSegment = new LinkedHashMap<>();
                activeSegmentConsumers.clear();
                stagedGroups.computeIfAbsent(activeGroup, k -> new ArrayList<>()).add(currentSegment);
            }
            BufferBuilder builder = activeSegmentConsumers.get(rt);
            if (builder == null) {
                ByteBufferBuilder byteBuf = new ByteBufferBuilder(Math.max(4096, rt.bufferSize()));
                frameByteBuilders.add(byteBuf);
                builder = new BufferBuilder(byteBuf, rt.mode(), rt.format());
                currentSegment.put(rt, builder);
                activeSegmentConsumers.put(rt, builder);
            }
            return builder;
        }

        public void finishSegment() {
            currentSegment = null;
            activeSegmentConsumers.clear();
        }

        public void uploadAll() {
            if (stagedGroups.isEmpty() || uploaded) {
                return;
            }
            for (Map.Entry<String, List<Map<RenderType, BufferBuilder>>> groupEntry : stagedGroups.entrySet()) {
                List<BuiltDraw> draws = new ArrayList<>();
                for (Map<RenderType, BufferBuilder> seg : groupEntry.getValue()) {
                    for (Map.Entry<RenderType, BufferBuilder> drawEntry : seg.entrySet()) {
                        MeshData mesh = drawEntry.getValue().build();
                        if (mesh != null) {
                            draws.add(new BuiltDraw(drawEntry.getKey(), mesh));
                        }
                    }
                }
                if (!draws.isEmpty()) {
                    builtGroups.put(groupEntry.getKey(), draws);
                }
            }
            uploaded = true;
        }

        public boolean hasGroup(String groupId) {
            return uploaded && builtGroups.containsKey(groupId);
        }

        public void drawGroup(String groupId, GfxBridge.GfxPass pass) {
            drawGroup(groupId, pass != null ? pass.raw() : null);
        }

        public void drawGroup(String groupId, RenderPass pass) {
            if (!uploaded) {
                return;
            }
            List<BuiltDraw> draws = builtGroups.get(groupId);
            if (draws == null) {
                return;
            }
            for (BuiltDraw d : draws) {
                try {
                    d.type.draw(d.mesh);
                } catch (Throwable t) {
                    if (!loggedDrawGroupFailure) {
                        loggedDrawGroupFailure = true;
                        SecretFireMod.LOGGER.warn("Iris draw group {} skipped a RenderType; further failures stay silent", groupId, t);
                    }
                }
            }
        }

        public void endExecute() {
            for (List<BuiltDraw> draws : builtGroups.values()) {
                for (BuiltDraw d : draws) {
                    d.mesh.close();
                }
            }
            builtGroups.clear();
            for (ByteBufferBuilder bb : frameByteBuilders) {
                bb.close();
            }
            frameByteBuilders.clear();
            stagedGroups.clear();
            activeSegmentConsumers.clear();
            activeGroup = null;
            currentSegment = null;
            uploaded = false;
        }
    }
    *//*?}*/

    /**
     * Updates and returns the sky projection UBO slice. Must be called outside any open
     * RenderPass (for example during {@code prepareTranslucents}) because
     * {@link ProjectionMatrixBuffer#getBuffer} writes GPU commands to the CommandEncoder.
     */
    public static GfxBridge.GfxSlice createSkyProjectionGfxSlice(CameraRenderState cameraState, float skyRadius) {
        GpuBufferSlice raw = createSkyProjectionSlice(cameraState, skyRadius);
        return raw != null ? new GfxBridge.GfxSlice(raw) : null;
    }

    public static GpuBufferSlice createSkyProjectionSlice(CameraRenderState cameraState, float skyRadius) {
        if (cameraState == null) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        float renderDist = mc != null && mc.options != null
                ? Math.max(64.0f, mc.options.getEffectiveRenderDistance() * 16.0f)
                : 192.0f;
        float safeFar = Math.max(renderDist + 48.0f,
                cameraState.depthFar > 64.0f ? cameraState.depthFar : renderDist * 4.0f);
        float virtualDist = Mth.clamp(renderDist * 2.0f + 24.0f, renderDist + 16.0f, safeFar * 0.92f);

        // Start from MC 26.3's live Reverse-Z frame projection matrix so m22/m32/m23 match the
        // mainRenderTarget depth buffer convention; scaling m32 by 1/skyScale maps skyRadius to
        // virtualDist (behind loaded terrain, strictly inside the far clear plane) with identical FOV.
        if (cameraState.projectionMatrix != null
                && Math.abs(cameraState.projectionMatrix.m23()) > 0.5f
                && isReverseZDuringShaders()) {
            SCRATCH_SKY_PROJ.set(cameraState.projectionMatrix);
            float skyScale = virtualDist / Math.max(1.0f, skyRadius);
            SCRATCH_SKY_PROJ.m32(cameraState.projectionMatrix.m32() / skyScale);
        } else if (copyActiveProjectionMatrix(SCRATCH_SKY_PROJ)) {
            if (isReverseZDuringShaders()) {
                float near = 0.05f;
                float denom = Math.max(1.0f, safeFar - near);
                float m22 = near / denom;
                float m32 = (safeFar * near) / denom;
                float skyScale = virtualDist / Math.max(1.0f, skyRadius);
                SCRATCH_SKY_PROJ.m22(m22);
                SCRATCH_SKY_PROJ.m32(m32 / skyScale);
            } else {
                float near = 0.05f;
                float targetNdc = ((safeFar + near) / (safeFar - near))
                        - (2.0f * safeFar * near) / ((safeFar - near) * virtualDist);
                SCRATCH_SKY_PROJ.m32(-0.0008f);
                SCRATCH_SKY_PROJ.m22(-(targetNdc + 0.0008f / Math.max(1.0f, skyRadius)));
            }
        } else {
            return null;
        }
        if (!Float.isFinite(SCRATCH_SKY_PROJ.m22()) || !Float.isFinite(SCRATCH_SKY_PROJ.m32())) {
            return null;
        }
        if (skyProjectionBuffer == null) {
            skyProjectionBuffer = new ProjectionMatrixBuffer("SecretFire Iris Sky");
        }
        return skyProjectionBuffer.getBuffer(SCRATCH_SKY_PROJ);
    }

    /**
     * Checks an axis-aligned box spanning start/end endpoints (plus margin) against MC's view frustum.
     */
    public static boolean isSpanVisible(
            CameraRenderState cameraState,
            double ax,
            double ay,
            double az,
            double bx,
            double by,
            double bz,
            double expand
    ) {
        if (cameraState == null || cameraState.isPanoramicMode || cameraState.cullFrustum == null) {
            return true;
        }
        double minX = Math.min(ax, bx) - expand;
        double minY = Math.min(ay, by) - expand;
        double minZ = Math.min(az, bz) - expand;
        double maxX = Math.max(ax, bx) + expand;
        double maxY = Math.max(ay, by) + expand;
        double maxZ = Math.max(az, bz) + expand;
        return cameraState.cullFrustum.isVisible(new AABB(minX, minY, minZ, maxX, maxY, maxZ));
    }

    private static boolean ensureApi() {
        if (apiInitialized) {
            return !apiUnavailable;
        }
        apiInitialized = true;
        try {
            Class<?> clsApi = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            irisApiInstance = clsApi.getMethod("getInstance").invoke(null);

            clsIrisProgram = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            clsIrisShadowProgram = Class.forName("net.irisshaders.iris.api.v0.IrisShadowProgram");

            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            mhIsShaderPackInUse = lookup.findVirtual(clsApi, "isShaderPackInUse", MethodType.methodType(boolean.class));
            mhIsRenderingShadowPass = lookup.findVirtual(clsApi, "isRenderingShadowPass", MethodType.methodType(boolean.class));
            try {
                mhIsReverseZDuringShaders = lookup.findVirtual(clsApi, "isReverseZDuringShaders", MethodType.methodType(boolean.class));
            } catch (Throwable ignored) {
                mhIsReverseZDuringShaders = null;
            }
            mhAssignPipeline = lookup.findVirtual(clsApi, "assignPipeline",
                    MethodType.methodType(void.class, RenderPipeline.class, clsIrisProgram));
            mhAssignPipelineShadow = lookup.findVirtual(clsApi, "assignPipelineShadow",
                    MethodType.methodType(void.class, RenderPipeline.class, clsIrisShadowProgram));

            Class<?> clsImmediate = Class.forName("net.irisshaders.iris.vertices.ImmediateState");
            Field fRenderingLevel = clsImmediate.getDeclaredField("isRenderingLevel");
            fRenderingLevel.setAccessible(true);
            fldImmediateIsRenderingLevel = fRenderingLevel;

            try {
                Class<?> clsCaptured = Class.forName("net.irisshaders.iris.uniforms.CapturedRenderingState");
                capturedRenderingStateInstance = clsCaptured.getField("INSTANCE").get(null);
                mhGetGbufferProjection = lookup.findVirtual(
                        clsCaptured, "getGbufferProjection", MethodType.methodType(Matrix4fc.class));
            } catch (Throwable ignored) {
                capturedRenderingStateInstance = null;
                mhGetGbufferProjection = null;
            }
            return true;
        } catch (Throwable t) {
            apiUnavailable = true;
            SecretFireMod.LOGGER.warn("Iris mod detected but API bridge could not initialize; disabling shader compat hooks", t);
            return false;
        }
    }
}
