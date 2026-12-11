package com.secretfire.client;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.secretfire.client.compat.DualDepthPipeline;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.gfx.GfxBridge;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
/*? if 26.2 {*/
/*import net.minecraft.client.renderer.state.level.LevelRenderState;
*//*?}*/
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Renders the slow-motion Rings-of-Power golden cosmic nebula storm during active trance:
 * - Two counter-rotating fog-immune 360-degree nebula cloud shells tinted in gold (#D4AF37),
 *   bronze (#8D5524), and deep amber (#3E2723)
 * - Soft golden/bronze cosmic dust motes (glow_orb) drifting serenely through the dark void sky,
 *   fading out smoothly to 0 within 1 second when the trance concludes.
 */
public final class SecretFireSpaceDomeRenderer {
    private static final Identifier COSMIC_NEBULA_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/misc/cosmic_nebula.png");
    private static final Identifier GLOW_ORB_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/particle/glow_orb.png");
    private static final Identifier STAR_PINPOINT_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/particle/star_pinpoint.png");

    // BindGroupLayouts.FOG intentionally omitted so 5m void fog never hides the distant cosmic storm
    private static final DualDepthPipeline COSMIC_NEBULA_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/cosmic_starfield"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/space_dome"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/space_dome"))
                    .globals()
                    .projection()
                    .dynamicTransforms()
                    .sampler0()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.TRANSLUCENT)
                    .build()
    );

    private static final DualDepthPipeline COSMIC_ADDITIVE_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/cosmic_additive_sky"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/space_dome"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/space_dome"))
                    .globals()
                    .projection()
                    .dynamicTransforms()
                    .sampler0()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.ADDITIVE)
                    .build()
    );

    // Reusable per-frame scratch transforms & uniforms (single render thread, zero heap churn)
    private static final Matrix4f SCRATCH_MV = new Matrix4f();
    private static final Matrix4f SCRATCH_PARAMS = new Matrix4f();
    private static final Matrix4f SCRATCH_DUST_PARAMS = new Matrix4f();
    private static final Vector3f SCRATCH_ZERO_OFFSET = new Vector3f();
    private static final Vector3f SCRATCH_BOLT_DIR = new Vector3f();
    private static final Vector3f SCRATCH_HORIZON_TINT = new Vector3f();
    private static final Vector3f SCRATCH_FLASH_DIR = new Vector3f();
    private static final Vector3f SCRATCH_NORM = new Vector3f();
    private static final Vector4f SCRATCH_METEOR_DIR_GLOW = new Vector4f();
    private static final Vector4f SCRATCH_COLOR = new Vector4f();
    private static final Vector4f SCRATCH_COL0 = new Vector4f();
    private static final Vector4f SCRATCH_COL1 = new Vector4f();
    private static final Vector4f SCRATCH_COL3 = new Vector4f();

    private static final int SPHERE_LON_SEGMENTS = 96;
    private static final int SPHERE_LAT_SEGMENTS = 48;
    private static final int DEAD_EARTH_STAR_COUNT = 1800;

    private static final float IRIS_SKY_RADIUS = 16.0f;
    private static final int IRIS_STAR_COUNT = 720;
    private static final int IRIS_DUST_MOTES_TOTAL = 192;
    private static float[] irisStarData;
    private static float[] irisDustData;
    private static GfxBridge.GfxSlice preparedIrisSkyProjSlice;
    private static final Vector3f SCRATCH_CAM_RIGHT = new Vector3f();
    private static final Vector3f SCRATCH_CAM_UP = new Vector3f();
    private static final Vector3f SCRATCH_TEMP_A = new Vector3f();
    private static final Vector3f SCRATCH_TEMP_B = new Vector3f();
    private static final Vector3f SCRATCH_TEMP_C = new Vector3f();
    private static final Matrix4f SCRATCH_ROT = new Matrix4f();
    private static final int DUST_GROUP_COUNT = 4;
    private static final int DUST_MOTES_PER_GROUP = 48;

    private static GfxBridge.GfxBuffer outerAmberNebulaBuffer;
    private static GfxBridge.GfxBuffer innerGoldNebulaBuffer;
    private static GfxBridge.GfxBuffer deadEarthSkyBuffer;
    private static GfxBridge.GfxBuffer deadEarthStarBuffer;
    private static GfxBridge.GfxBuffer deadEarthPlanetQuadBuffer;
    private static final GfxBridge.GfxBuffer[] DUST_GROUP_BUFFERS = new GfxBridge.GfxBuffer[DUST_GROUP_COUNT];
    private static boolean buffersBuilt = false;
    private static int prewarmStage = 0;
    private static float deadEarthRekindledSmooth = 0.0f;

    private SecretFireSpaceDomeRenderer() {
    }

    /**
     * Staggers VBO creation, pipeline compilation, and texture lookup across idle ticks
     * so entering Cosmic Trance or Dead Earth never stalls on Frame 1.
     */
    public static void prewarmStep() {
        if (prewarmStage >= 8 || !RenderSystem.isOnRenderThread()) {
            return;
        }
        switch (prewarmStage) {
            case 0 -> {
                if (outerAmberNebulaBuffer == null) {
                    outerAmberNebulaBuffer = buildNebulaSphereBuffer(
                            212, 138, 36, 170,
                            184, 107, 27, 200,
                            "SecretFire deep amber dome"
                    );
                }
            }
            case 1 -> {
                if (innerGoldNebulaBuffer == null) {
                    innerGoldNebulaBuffer = buildNebulaSphereBuffer(
                            255, 213, 107, 155,
                            212, 175, 55, 125,
                            "SecretFire gold storm dome"
                    );
                }
            }
            case 2 -> {
                if (deadEarthSkyBuffer == null) {
                    deadEarthSkyBuffer = buildDeadEarthAtmosphereDomeBuffer();
                }
                if (deadEarthStarBuffer == null) {
                    deadEarthStarBuffer = buildDeadEarthStarfieldBuffer(0x5E2E7F19L, DEAD_EARTH_STAR_COUNT);
                }
                if (deadEarthPlanetQuadBuffer == null) {
                    deadEarthPlanetQuadBuffer = buildDeadEarthPlanetQuadBuffer();
                }
            }
            case 3, 4, 5, 6 -> {
                int g = prewarmStage - 3;
                if (DUST_GROUP_BUFFERS[g] == null) {
                    DUST_GROUP_BUFFERS[g] = buildDustGroupBuffer(0xA4F91C31L + g * 0x9E3779B9L, DUST_MOTES_PER_GROUP);
                }
                if (g == DUST_GROUP_COUNT - 1 && deadEarthSkyBuffer != null) {
                    buffersBuilt = true;
                }
            }
            case 7 -> {
                if (!IrisCompat.isShaderPackInUse()) {
                    GfxBridge.prewarmPipeline(COSMIC_NEBULA_PIPELINE.vanilla());
                    GfxBridge.prewarmPipeline(COSMIC_ADDITIVE_PIPELINE.vanilla());
                }
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.getTextureManager() != null) {
                    mc.getTextureManager().getTexture(COSMIC_NEBULA_TEX);
                    mc.getTextureManager().getTexture(GLOW_ORB_TEX);
                }
                buffersBuilt = true;
            }
            default -> {
            }
        }
        prewarmStage++;
    }

    /**
     * Renders Ölü Toprak's outer-orbit sky dome at BEFORE_RENDER_PASS (before the main RenderPass opens,
     * and before terrain, entities, and particles) so texture uploads never collide with an active pass
     * and smoke/ash flakes draw cleanly over the night sky.
     */
    public static void onBeforeRenderPass(LevelTerrainRenderContext context) {
        if (!ClientDeadEarthState.isInDeadEarth() || IrisCompat.isShaderPackInUse()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        RenderTarget mainTarget = GfxBridge.mainRenderTarget(mc);
        if (mc.level == null || mainTarget == null) {
            return;
        }
        Matrix4f baseViewRot = context.levelState().cameraRenderState.viewRotationMatrix;
        if (baseViewRot == null) {
            return;
        }
        float timeSec = ((context.levelState().gameTime & 0xFFFFFL) + GfxBridge.partialTicks(context)) / 20.0f;
        Vec3 camPos = context.levelState().cameraRenderState.pos;
        if (mainTarget.getColorTextureView() == null || mainTarget.getDepthTextureView() == null) {
            return;
        }
        renderDeadEarthLayers(mc, mainTarget, baseViewRot, camPos, timeSec);
    }

    /*? if 26.2 {*/
    /*public static void onBeforeMainPass(LevelRenderState levelState) {
        if (levelState == null || !ClientDeadEarthState.isInDeadEarth() || IrisCompat.isShaderPackInUse()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        RenderTarget mainTarget = GfxBridge.mainRenderTarget(mc);
        if (mc == null || mc.level == null || mainTarget == null || levelState.cameraRenderState == null) {
            return;
        }
        Matrix4f baseViewRot = levelState.cameraRenderState.viewRotationMatrix;
        Vec3 camPos = levelState.cameraRenderState.pos;
        if (baseViewRot == null || camPos == null) {
            return;
        }
        if (mainTarget.getColorTextureView() == null || mainTarget.getDepthTextureView() == null) {
            return;
        }
        float partialTicks = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float timeSec = ((levelState.gameTime & 0xFFFFFL) + partialTicks) / 20.0f;
        renderDeadEarthLayers(mc, mainTarget, baseViewRot, camPos, timeSec);
    }
    *//*?}*/

    /**
     * Renders Planet 9 sky/aurora/stars or Overworld cosmic trance domes cleanly during
     * LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES when an Iris shader pack is active,
     * using Iris-compatible PARTICLES_TRANSLUCENT RenderTypes and sky-depth projection so
    /**
     * Stages Dead Earth and Cosmic Trance sky domes into IrisCompat.IrisBatch before the
     * level RenderPass opens so StagedVertexBuffer.upload() never runs inside an active RenderPass.
     */
    private static final int IRIS_DOME_LAT_SEGMENTS = 14;
    private static final int IRIS_DOME_LON_SEGMENTS = 32;
    private static final Vector3f SCRATCH_CAM_FORWARD = new Vector3f();
    // Behind-the-camera stars and dome quads are never visible; the cone test drops them before they
    // ever reach the buffer. -0.25 keeps a wide margin so no edge star or horizon band is clipped.
    private static final float IRIS_STAR_CULL_DOT = -0.25f;
    private static final float IRIS_DOME_CULL_DOT = -0.35f;
    /** Unit-sphere ring directions for the dome, built once instead of ~900 sin/cos calls a frame. */
    private static float[] irisDomeLatY;
    private static float[] irisDomeLatXz;
    private static float[] irisDomeLonCos;
    private static float[] irisDomeLonSin;
    private static boolean irisDomeGridBuilt = false;

    private static void ensureIrisDomeGridCache() {
        if (irisDomeGridBuilt) {
            return;
        }
        irisDomeLatY = new float[IRIS_DOME_LAT_SEGMENTS + 1];
        irisDomeLatXz = new float[IRIS_DOME_LAT_SEGMENTS + 1];
        for (int lat = 0; lat <= IRIS_DOME_LAT_SEGMENTS; lat++) {
            float v = lat / (float) IRIS_DOME_LAT_SEGMENTS;
            float theta = (v - 0.16f) * Mth.PI * 0.56f;
            irisDomeLatY[lat] = Mth.sin(theta);
            irisDomeLatXz[lat] = Mth.cos(theta);
        }
        irisDomeLonCos = new float[IRIS_DOME_LON_SEGMENTS];
        irisDomeLonSin = new float[IRIS_DOME_LON_SEGMENTS];
        for (int lon = 0; lon < IRIS_DOME_LON_SEGMENTS; lon++) {
            float p = (lon / (float) IRIS_DOME_LON_SEGMENTS) * Mth.TWO_PI;
            irisDomeLonCos[lon] = Mth.cos(p);
            irisDomeLonSin[lon] = Mth.sin(p);
        }
        irisDomeGridBuilt = true;
    }

    private static int scaledIrisStarCount() {
        int mode = com.secretfire.config.SecretFireConfig.get().getParticleDensityMode();
        return switch (mode) {
            case 0 -> Math.max(120, Math.round(IRIS_STAR_COUNT * 0.40f));
            case 1 -> Math.round(IRIS_STAR_COUNT * 0.65f);
            default -> IRIS_STAR_COUNT;
        };
    }

    private static int scaledIrisDustCount() {
        int mode = com.secretfire.config.SecretFireConfig.get().getParticleDensityMode();
        return switch (mode) {
            case 0 -> Math.max(48, Math.round(IRIS_DUST_MOTES_TOTAL * 0.40f));
            case 1 -> Math.round(IRIS_DUST_MOTES_TOTAL * 0.65f);
            default -> IRIS_DUST_MOTES_TOTAL;
        };
    }

    public static void prepareIrisTranslucentFeatures(
            CameraRenderState cameraState,
            long gameTime,
            float partialTicks
    ) {
        preparedIrisSkyProjSlice = null;
        if (!IrisCompat.isShaderPackInUse() || ClientCosmicVisionState.shouldHideWorld()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || cameraState == null) {
            return;
        }
        if (cameraState.pos == null || cameraState.viewRotationMatrix == null) {
            return;
        }

        boolean inDeadEarth = ClientDeadEarthState.isInDeadEarth();
        float skyVisibility = inDeadEarth ? ClientDeadEarthState.sampleSkyVisibility() : 0.0f;

        float tranceIntensity = ClientTranceState.getIntensity();
        float silenceIntensity = ClientSilenceEclipseState.getSilenceIntensity();
        float skySealEcho = ClientDeadEarthState.sampleSkySealEchoIntensity();
        float stormIntensity = Math.max(Math.max(tranceIntensity, silenceIntensity * 0.68f), skySealEcho * 0.42f);

        if ((inDeadEarth && skyVisibility <= 0.01f) && stormIntensity <= 0.002f) {
            return;
        }
        if (!inDeadEarth && stormIntensity <= 0.002f) {
            return;
        }

        CosmicTextures.ensureSkyBaseRegistered();
        // Resolve every particle texture this batch uses while we are still outside the level RenderPass:
        // a lazy first-time upload inside drawGroup() would abort with "Close the existing render pass".
        Minecraft texMc = Minecraft.getInstance();
        if (texMc != null && texMc.getTextureManager() != null) {
            texMc.getTextureManager().getTexture(STAR_PINPOINT_TEX);
            texMc.getTextureManager().getTexture(GLOW_ORB_TEX);
            texMc.getTextureManager().getTexture(COSMIC_NEBULA_TEX);
        }
        IrisCompat.IrisBatch batch = IrisCompat.getSharedBatch();
        batch.beginGroup(IrisCompat.GROUP_SKY_DOME);
        float timeSec = ((gameTime & 0xFFFFFL) + partialTicks) / 20.0f;
        Matrix4f viewRot = cameraState.viewRotationMatrix;
        Vec3 camPos = cameraState.pos;
        IrisCompat.extractCameraAxes(viewRot, SCRATCH_CAM_RIGHT, SCRATCH_CAM_UP);
        // viewRotationMatrix: columns are right, up and back, so the camera looks along -Z.
        SCRATCH_CAM_FORWARD.set(-viewRot.m02(), -viewRot.m12(), -viewRot.m22());
        if (SCRATCH_CAM_FORWARD.lengthSquared() > 1.0E-8f) {
            SCRATCH_CAM_FORWARD.normalize();
        } else {
            SCRATCH_CAM_FORWARD.set(0.0f, 0.0f, -1.0f);
        }
        ensureIrisDomeGridCache();

        if (inDeadEarth && skyVisibility > 0.01f) {
            renderDeadEarthIrisLayers(batch, camPos, skyVisibility, timeSec);
        } else if (!inDeadEarth && stormIntensity > 0.002f) {
            renderCosmicTranceIrisLayers(batch, stormIntensity, timeSec);
        }
        // Upload SkyProjection UBO before the level RenderPass opens; RenderPearl forbids
        // ProjectionMatrixBuffer.getBuffer()/writeBuffer() while a RenderPass is active.
        preparedIrisSkyProjSlice = IrisCompat.createSkyProjectionGfxSlice(cameraState, IRIS_SKY_RADIUS);
    }

    /**
     * Draws pre-uploaded Dead Earth / Cosmic Trance sky dome layers inside executeClassicTransparency
     * using the pre-uploaded SkyProjection slice so deferred/composite passes never erase them and
     * terrain occludes them accurately without writing GPU buffers during an active RenderPass.
     */
    public static void executeIrisTranslucentFeatures(GfxBridge.GfxPass renderPass, CameraRenderState cameraState) {
        if (cameraState == null) {
            preparedIrisSkyProjSlice = null;
            return;
        }
        /*? if >= 26.3 {*/
        if (renderPass == null) {
            preparedIrisSkyProjSlice = null;
            return;
        }
        /*?}*/
        GfxBridge.GfxSlice skyProj = preparedIrisSkyProjSlice;
        preparedIrisSkyProjSlice = null;
        IrisCompat.IrisBatch batch = IrisCompat.getSharedBatch();
        if (!batch.hasGroup(IrisCompat.GROUP_SKY_DOME)) {
            return;
        }
        GfxBridge.GfxSlice prevProj = GfxBridge.getCurrentProjectionSlice();
        ProjectionType prevType = GfxBridge.getCurrentProjectionType();
        boolean switchedProj = false;
        try {
            if (skyProj != null) {
                GfxBridge.setProjection(skyProj, ProjectionType.PERSPECTIVE);
                switchedProj = true;
            }
            batch.drawGroup(IrisCompat.GROUP_SKY_DOME, renderPass);
        } finally {
            if (switchedProj) {
                GfxBridge.setProjection(prevProj, prevType);
            }
        }
    }

    private static void renderDeadEarthIrisLayers(
            IrisCompat.IrisBatch batch,
            Vec3 camPos,
            float skyVisibility,
            float timeSec
    ) {
        deadEarthRekindledSmooth = Mth.lerp(0.05f, deadEarthRekindledSmooth, ClientDeadEarthState.isMainHearthRekindled() ? 1.0f : 0.0f);
        float fogWave = ClientDeadEarthState.getFogWaveIntensity();
        float starVisibility = fogWave >= 0.94f
                ? 0.0f
                : Mth.clamp(1.0f - fogWave * 0.90f, 0.0f, 1.0f) * skyVisibility;
        float lightning = ClientDeadEarthState.getVolcanicLightningIntensity();
        float auroraIntensity = ClientDeadEarthState.getAuroraIntensity() * skyVisibility;
        float auroraPhase = ClientDeadEarthState.getAuroraSpectralPhase();
        ClientDeadEarthState.getHorizonTint(SCRATCH_HORIZON_TINT);

        // 1. Self-lit deep indigo-slate / rekindled horizon twilight shell via full ENTITY format
        RenderType domeType = RenderTypes.entityTranslucentEmissive(CosmicTextures.WHITE_PIXEL);
        VertexConsumer domeVc = batch.getBuffer(domeType);
        final int latSeg = IRIS_DOME_LAT_SEGMENTS;
        final int lonSeg = IRIS_DOME_LON_SEGMENTS;
        for (int lat = 0; lat < latSeg; lat++) {
            float v0 = lat / (float) latSeg;
            float v1 = (lat + 1) / (float) latSeg;
            float y0 = irisDomeLatY[lat];
            float y1 = irisDomeLatY[lat + 1];
            float xz0 = irisDomeLatXz[lat];
            float xz1 = irisDomeLatXz[lat + 1];
            int[] c0 = sampleAtmosphereColor(y0);
            int[] c1 = sampleAtmosphereColor(y1);
            float a0 = Mth.clamp((0.84f - Math.max(0.0f, y0) * 0.24f + fogWave * 0.14f) * skyVisibility, 0.12f, 0.94f);
            float a1 = Mth.clamp((0.84f - Math.max(0.0f, y1) * 0.24f + fogWave * 0.14f) * skyVisibility, 0.12f, 0.94f);
            float r0 = Mth.clamp(c0[0] / 255.0f + SCRATCH_HORIZON_TINT.x * 0.14f * (1.0f - Math.abs(y0)), 0.0f, 1.0f);
            float g0 = Mth.clamp(c0[1] / 255.0f + SCRATCH_HORIZON_TINT.y * 0.11f * (1.0f - Math.abs(y0)), 0.0f, 1.0f);
            float b0 = Mth.clamp(c0[2] / 255.0f + SCRATCH_HORIZON_TINT.z * 0.10f * (1.0f - Math.abs(y0)), 0.0f, 1.0f);
            float r1 = Mth.clamp(c1[0] / 255.0f + SCRATCH_HORIZON_TINT.x * 0.14f * (1.0f - Math.abs(y1)), 0.0f, 1.0f);
            float g1 = Mth.clamp(c1[1] / 255.0f + SCRATCH_HORIZON_TINT.y * 0.11f * (1.0f - Math.abs(y1)), 0.0f, 1.0f);
            float b1 = Mth.clamp(c1[2] / 255.0f + SCRATCH_HORIZON_TINT.z * 0.10f * (1.0f - Math.abs(y1)), 0.0f, 1.0f);
            float midY = (y0 + y1) * 0.5f;

            for (int lon = 0; lon < lonSeg; lon++) {
                int lonNext = (lon + 1) % lonSeg;
                float cp0 = irisDomeLonCos[lon], sp0 = irisDomeLonSin[lon];
                float cp1 = irisDomeLonCos[lonNext], sp1 = irisDomeLonSin[lonNext];
                float xzMid = (xz0 + xz1) * 0.5f;
                float cpMid = (cp0 + cp1) * 0.5f;
                float spMid = (sp0 + sp1) * 0.5f;
                // Drop quads that sit fully behind the camera: they can never contribute a pixel.
                if (xzMid * cpMid * SCRATCH_CAM_FORWARD.x
                        + midY * SCRATCH_CAM_FORWARD.y
                        + xzMid * spMid * SCRATCH_CAM_FORWARD.z < IRIS_DOME_CULL_DOT) {
                    continue;
                }
                float x00 = xz0 * cp0 * IRIS_SKY_RADIUS;
                float z00 = xz0 * sp0 * IRIS_SKY_RADIUS;
                float x10 = xz0 * cp1 * IRIS_SKY_RADIUS;
                float z10 = xz0 * sp1 * IRIS_SKY_RADIUS;
                float x11 = xz1 * cp1 * IRIS_SKY_RADIUS;
                float z11 = xz1 * sp1 * IRIS_SKY_RADIUS;
                float x01 = xz1 * cp0 * IRIS_SKY_RADIUS;
                float z01 = xz1 * sp0 * IRIS_SKY_RADIUS;
                IrisCompat.emitEntityVertex(domeVc, x00, y0 * IRIS_SKY_RADIUS, z00, 0.5f, 0.5f, r0, g0, b0, a0, -xz0 * cp0, -y0, -xz0 * sp0);
                IrisCompat.emitEntityVertex(domeVc, x10, y0 * IRIS_SKY_RADIUS, z10, 0.5f, 0.5f, r0, g0, b0, a0, -xz0 * cp1, -y0, -xz0 * sp1);
                IrisCompat.emitEntityVertex(domeVc, x11, y1 * IRIS_SKY_RADIUS, z11, 0.5f, 0.5f, r1, g1, b1, a1, -xz1 * cp1, -y1, -xz1 * sp1);
                IrisCompat.emitEntityVertex(domeVc, x01, y1 * IRIS_SKY_RADIUS, z01, 0.5f, 0.5f, r1, g1, b1, a1, -xz1 * cp0, -y1, -xz1 * sp0);
            }
        }
        batch.finishSegment();

        // 2. Twinkling 3D Starfield
        if (starVisibility > 0.02f) {
            ensureIrisSkyCaches();
            RenderType starType = IrisCompat.particleAdditive(STAR_PINPOINT_TEX);
            VertexConsumer starVc = batch.getBuffer(starType);
            final float starDist = IRIS_SKY_RADIUS - 0.25f;
            int activeStars = scaledIrisStarCount();
            for (int i = 0; i < activeStars; i++) {
                int base = i * 7;
                float dx = irisStarData[base];
                float dy = irisStarData[base + 1];
                float dz = irisStarData[base + 2];
                // Stars behind the player pay for a full billboard quad they never show; skip them.
                if (dx * SCRATCH_CAM_FORWARD.x + dy * SCRATCH_CAM_FORWARD.y + dz * SCRATCH_CAM_FORWARD.z < IRIS_STAR_CULL_DOT) {
                    continue;
                }
                float half = irisStarData[base + 3];
                float r = irisStarData[base + 4];
                float g = irisStarData[base + 5];
                float b = irisStarData[base + 6];
                float twinkle = 0.65f + 0.35f * Mth.sin(timeSec * (1.8f + (i & 7) * 0.25f) + i * 1.37f);
                float alpha = Mth.clamp(starVisibility * twinkle, 0.12f, 1.0f);
                float gain = (starVisibility * twinkle) / alpha;
                IrisCompat.emitBillboardQuad(
                        starVc,
                        dx * starDist, dy * starDist, dz * starDist,
                        SCRATCH_CAM_RIGHT, SCRATCH_CAM_UP,
                        half, half, 0.0f,
                        Mth.clamp(r * gain, 0.0f, 1.0f),
                        Mth.clamp(g * gain, 0.0f, 1.0f),
                        Mth.clamp(b * gain, 0.0f, 1.0f),
                        alpha
                );
            }
            batch.finishSegment();

            // 3. Horizon Ringed Crescent Planet
            renderDeadEarthPlanetIris(batch, starVisibility);
        }

        // 5. Volcanic Lightning & Meteor Sky Scatter
        SecretFireWorldVisuals.fillActiveSkyMeteorLight(camPos.x, camPos.y, camPos.z, SCRATCH_METEOR_DIR_GLOW);
        if (lightning > 0.04f || SCRATCH_METEOR_DIR_GLOW.w > 0.04f) {
            RenderType glowType = IrisCompat.particleAdditive(GLOW_ORB_TEX);
            VertexConsumer glowVc = batch.getBuffer(glowType);
            final float scatterDist = IRIS_SKY_RADIUS - 0.9f;
            if (lightning > 0.04f) {
                ClientDeadEarthState.getVolcanicBoltSkyDir(SCRATCH_BOLT_DIR);
                if (SCRATCH_BOLT_DIR.lengthSquared() < 1.0E-4f) {
                    SCRATCH_BOLT_DIR.set(0.68f, 0.18f, -0.71f);
                } else {
                    SCRATCH_BOLT_DIR.normalize();
                }
                float lAlpha = Mth.clamp(lightning * 0.65f * skyVisibility, 0.12f, 0.90f);
                IrisCompat.emitBillboardQuad(
                        glowVc,
                        SCRATCH_BOLT_DIR.x * scatterDist,
                        SCRATCH_BOLT_DIR.y * scatterDist,
                        SCRATCH_BOLT_DIR.z * scatterDist,
                        SCRATCH_CAM_RIGHT, SCRATCH_CAM_UP,
                        4.8f, 3.2f, 0.0f,
                        0.76f, 0.66f, 1.0f, lAlpha
                );
            }
            float mGlow = SCRATCH_METEOR_DIR_GLOW.w * skyVisibility;
            if (mGlow > 0.04f) {
                SCRATCH_NORM.set(SCRATCH_METEOR_DIR_GLOW.x, SCRATCH_METEOR_DIR_GLOW.y, SCRATCH_METEOR_DIR_GLOW.z);
                if (SCRATCH_NORM.lengthSquared() > 1.0E-4f) {
                    SCRATCH_NORM.normalize();
                    float mAlpha = Mth.clamp(mGlow * 0.58f, 0.12f, 0.88f);
                    IrisCompat.emitBillboardQuad(
                            glowVc,
                            SCRATCH_NORM.x * scatterDist,
                            SCRATCH_NORM.y * scatterDist,
                            SCRATCH_NORM.z * scatterDist,
                            SCRATCH_CAM_RIGHT, SCRATCH_CAM_UP,
                            4.6f, 4.2f, 0.0f,
                            0.62f, 0.88f, 1.0f, mAlpha
                    );
                }
            }
            batch.finishSegment();
        }
    }

    private static void renderDeadEarthPlanetIris(IrisCompat.IrisBatch batch, float visibility) {
        Vector3f dir = SCRATCH_TEMP_A.set(-0.58f, 0.21f, -0.78f).normalize();
        float dist = IRIS_SKY_RADIUS - 0.45f;
        float cx = dir.x * dist;
        float cy = dir.y * dist;
        float cz = dir.z * dist;
        Vector3f right = SCRATCH_TEMP_B.set(0.0f, 1.0f, 0.0f).cross(dir).normalize();
        Vector3f up = SCRATCH_TEMP_C.set(dir).cross(right).normalize();

        // Atmospheric rim glow
        RenderType haloType = IrisCompat.particleAdditive(GLOW_ORB_TEX);
        VertexConsumer haloVc = batch.getBuffer(haloType);
        float haloA = Mth.clamp(0.45f * visibility, 0.12f, 0.72f);
        IrisCompat.emitBillboardQuad(haloVc, cx, cy, cz, right, up, 2.35f, 2.35f, 0.0f, 0.42f, 0.64f, 0.96f, haloA);
        batch.finishSegment();

        // Ring + shaded ice giant crescent
        RenderType ringType = IrisCompat.particleTranslucent(CosmicTextures.SOFT_GLOW);
        VertexConsumer ringVc = batch.getBuffer(ringType);
        float bodyRadius = 1.48f;
        float ringTiltCos = 0.91f;
        float ringTiltSin = 0.41f;
        final int ringSegs = 28;
        // Back half of icy ring
        for (int i = 0; i < ringSegs / 2; i++) {
            float a0 = Mth.PI + (i / (float) (ringSegs / 2)) * Mth.PI;
            float a1 = Mth.PI + ((i + 1) / (float) (ringSegs / 2)) * Mth.PI;
            emitPlanetRingQuad(ringVc, cx, cy, cz, right, up, ringTiltCos, ringTiltSin, a0, a1, 2.1f, 3.35f, visibility * 0.48f);
        }
        batch.finishSegment();

        // Crescent planet face (bright icy limb + dark night side silhouette)
        RenderType discType = IrisCompat.particleTranslucent(GLOW_ORB_TEX);
        VertexConsumer discVc = batch.getBuffer(discType);
        IrisCompat.emitBillboardQuad(discVc, cx, cy, cz, right, up, bodyRadius * 1.15f, bodyRadius * 1.15f, 0.0f,
                0.08f, 0.12f, 0.22f, Mth.clamp(visibility * 0.92f, 0.12f, 0.98f));
        IrisCompat.emitBillboardQuad(discVc,
                cx - right.x * bodyRadius * 0.28f + up.x * bodyRadius * 0.18f,
                cy - right.y * bodyRadius * 0.28f + up.y * bodyRadius * 0.18f,
                cz - right.z * bodyRadius * 0.28f + up.z * bodyRadius * 0.18f,
                right, up, bodyRadius * 0.88f, bodyRadius * 0.88f, 0.0f,
                0.68f, 0.84f, 1.0f, Mth.clamp(visibility * 0.88f, 0.12f, 0.95f));
        batch.finishSegment();

        // Front half of icy ring crossing planet disc
        VertexConsumer frontVc = batch.getBuffer(ringType);
        for (int i = 0; i < ringSegs / 2; i++) {
            float a0 = (i / (float) (ringSegs / 2)) * Mth.PI;
            float a1 = ((i + 1) / (float) (ringSegs / 2)) * Mth.PI;
            emitPlanetRingQuad(frontVc, cx, cy, cz, right, up, ringTiltCos, ringTiltSin, a0, a1, 2.1f, 3.35f, visibility * 0.62f);
        }
        batch.finishSegment();
    }

    private static void emitPlanetRingQuad(
            VertexConsumer vc,
            float cx, float cy, float cz,
            Vector3f right, Vector3f up,
            float tiltCos, float tiltSin,
            float a0, float a1,
            float rIn, float rOut,
            float alpha
    ) {
        float c0 = Mth.cos(a0), s0 = Mth.sin(a0) * 0.28f;
        float c1 = Mth.cos(a1), s1 = Mth.sin(a1) * 0.28f;
        float rx0 = c0 * tiltCos - s0 * tiltSin;
        float ry0 = c0 * tiltSin + s0 * tiltCos;
        float rx1 = c1 * tiltCos - s1 * tiltSin;
        float ry1 = c1 * tiltSin + s1 * tiltCos;
        float aSafe = Mth.clamp(alpha, 0.12f, 0.85f);
        IrisCompat.emitParticleVertex(vc, cx + right.x * rx0 * rIn + up.x * ry0 * rIn, cy + right.y * rx0 * rIn + up.y * ry0 * rIn, cz + right.z * rx0 * rIn + up.z * ry0 * rIn, 0.5f, 0.1f, 0.72f, 0.84f, 1.0f, aSafe);
        IrisCompat.emitParticleVertex(vc, cx + right.x * rx1 * rIn + up.x * ry1 * rIn, cy + right.y * rx1 * rIn + up.y * ry1 * rIn, cz + right.z * rx1 * rIn + up.z * ry1 * rIn, 0.5f, 0.1f, 0.72f, 0.84f, 1.0f, aSafe);
        IrisCompat.emitParticleVertex(vc, cx + right.x * rx1 * rOut + up.x * ry1 * rOut, cy + right.y * rx1 * rOut + up.y * ry1 * rOut, cz + right.z * rx1 * rOut + up.z * ry1 * rOut, 0.5f, 0.9f, 0.54f, 0.70f, 0.92f, aSafe * 0.75f);
        IrisCompat.emitParticleVertex(vc, cx + right.x * rx0 * rOut + up.x * ry0 * rOut, cy + right.y * rx0 * rOut + up.y * ry0 * rOut, cz + right.z * rx0 * rOut + up.z * ry0 * rOut, 0.5f, 0.9f, 0.54f, 0.70f, 0.92f, aSafe * 0.75f);
    }

    private static void renderDeadEarthAuroraIris(
            IrisCompat.IrisBatch batch,
            float auroraIntensity,
            float auroraPhase,
            float timeSec
    ) {
        RenderType auroraType = IrisCompat.particleAdditive(CosmicTextures.SOFT_GLOW);
        VertexConsumer vc = batch.getBuffer(auroraType);
        final float dist = IRIS_SKY_RADIUS - 0.7f;
        final int segs = 28;
        for (int ribbon = 0; ribbon < 2; ribbon++) {
            float azBase = ribbon == 0 ? -1.85f : -0.95f;
            float azSpan = ribbon == 0 ? 2.4f : 1.9f;
            float baseElev = ribbon == 0 ? 0.24f : 0.36f;
            float height = ribbon == 0 ? 0.28f : 0.22f;
            float rBot = Mth.lerp(deadEarthRekindledSmooth, 0.18f + 0.18f * Mth.sin(auroraPhase + ribbon), 0.95f);
            float gBot = Mth.lerp(deadEarthRekindledSmooth, 0.86f, 0.56f);
            float bBot = Mth.lerp(deadEarthRekindledSmooth, 0.68f, 0.26f);
            float rTop = Mth.lerp(deadEarthRekindledSmooth, 0.42f, 0.68f);
            float gTop = Mth.lerp(deadEarthRekindledSmooth, 0.24f, 0.28f);
            float bTop = Mth.lerp(deadEarthRekindledSmooth, 0.92f, 0.64f);

            for (int i = 0; i < segs; i++) {
                float t0 = i / (float) segs;
                float t1 = (i + 1) / (float) segs;
                float env0 = Mth.sin(t0 * Mth.PI);
                float env1 = Mth.sin(t1 * Mth.PI);
                float a0 = Mth.clamp(auroraIntensity * env0 * 0.55f, 0.0f, 0.72f);
                float a1 = Mth.clamp(auroraIntensity * env1 * 0.55f, 0.0f, 0.72f);
                if (a0 < 0.04f && a1 < 0.04f) {
                    continue;
                }
                float safeA0 = Math.max(0.12f, a0);
                float safeA1 = Math.max(0.12f, a1);
                float gain0 = a0 / safeA0;
                float gain1 = a1 / safeA1;

                float az0 = azBase + t0 * azSpan + 0.12f * Mth.sin(timeSec * 0.28f + t0 * 5.2f + ribbon);
                float az1 = azBase + t1 * azSpan + 0.12f * Mth.sin(timeSec * 0.28f + t1 * 5.2f + ribbon);
                float el0 = baseElev + 0.06f * Mth.cos(timeSec * 0.35f + t0 * 6.0f + ribbon);
                float el1 = baseElev + 0.06f * Mth.cos(timeSec * 0.35f + t1 * 6.0f + ribbon);

                float x0b = Mth.cos(el0) * Mth.cos(az0) * dist;
                float y0b = Mth.sin(el0) * dist;
                float z0b = Mth.cos(el0) * Mth.sin(az0) * dist;
                float x1b = Mth.cos(el1) * Mth.cos(az1) * dist;
                float y1b = Mth.sin(el1) * dist;
                float z1b = Mth.cos(el1) * Mth.sin(az1) * dist;

                float x0t = Mth.cos(el0 + height) * Mth.cos(az0) * dist;
                float y0t = Mth.sin(el0 + height) * dist;
                float z0t = Mth.cos(el0 + height) * Mth.sin(az0) * dist;
                float x1t = Mth.cos(el1 + height) * Mth.cos(az1) * dist;
                float y1t = Mth.sin(el1 + height) * dist;
                float z1t = Mth.cos(el1 + height) * Mth.sin(az1) * dist;

                IrisCompat.emitParticleVertex(vc, x0b, y0b, z0b, 0.5f, 0.55f, rBot * gain0, gBot * gain0, bBot * gain0, safeA0);
                IrisCompat.emitParticleVertex(vc, x1b, y1b, z1b, 0.5f, 0.55f, rBot * gain1, gBot * gain1, bBot * gain1, safeA1);
                IrisCompat.emitParticleVertex(vc, x1t, y1t, z1t, 0.5f, 0.12f, rTop * gain1, gTop * gain1, bTop * gain1, safeA1 * 0.7f);
                IrisCompat.emitParticleVertex(vc, x0t, y0t, z0t, 0.5f, 0.12f, rTop * gain0, gTop * gain0, bTop * gain0, safeA0 * 0.7f);
            }
        }
        batch.finishSegment();
    }

    private static void renderCosmicTranceIrisLayers(
            IrisCompat.IrisBatch batch,
            float stormIntensity,
            float timeSec
    ) {
        ensureIrisSkyCaches();
        // Outer swirling bronze/gold nebula sphere shell
        RenderType nebulaType = IrisCompat.particleTranslucent(COSMIC_NEBULA_TEX);
        VertexConsumer nebulaVc = batch.getBuffer(nebulaType);
        emitIrisNebulaShell(nebulaVc, IRIS_SKY_RADIUS - 1.2f, timeSec * 0.016f, 0.24f,
                0.83f, 0.68f, 0.22f, Mth.clamp(stormIntensity * 0.72f, 0.12f, 0.85f));
        emitIrisNebulaShell(nebulaVc, IRIS_SKY_RADIUS - 1.8f, -timeSec * 0.022f + 1.1f, -0.32f,
                1.00f, 0.82f, 0.40f, Mth.clamp(stormIntensity * 0.56f, 0.12f, 0.72f));
        batch.finishSegment();

        // Drifting golden & amber cosmic dust motes
        RenderType dustType = IrisCompat.particleAdditive(GLOW_ORB_TEX);
        VertexConsumer dustVc = batch.getBuffer(dustType);
        final float moteDist = IRIS_SKY_RADIUS - 2.3f;
        int activeMotes = scaledIrisDustCount();
        for (int i = 0; i < activeMotes; i++) {
            int g = i & 3;
            float speed = (g % 2 == 0 ? 1.0f : -0.8f) * (0.018f + g * 0.005f);
            SCRATCH_ROT.identity().rotateY(timeSec * speed + g * 0.9f).rotateZ((g - 1.5f) * 0.14f);
            int base = i * 7;
            SCRATCH_TEMP_A.set(irisDustData[base], irisDustData[base + 1], irisDustData[base + 2]).mulDirection(SCRATCH_ROT);
            float half = irisDustData[base + 3] * 1.4f;
            float breathe = 0.58f + 0.42f * Mth.sin(timeSec * (1.1f + g * 0.3f) + g * 1.6f);
            float alpha = Mth.clamp(stormIntensity * breathe * 0.75f, 0.12f, 0.92f);
            IrisCompat.emitBillboardQuad(
                    dustVc,
                    SCRATCH_TEMP_A.x * moteDist,
                    SCRATCH_TEMP_A.y * moteDist,
                    SCRATCH_TEMP_A.z * moteDist,
                    SCRATCH_CAM_RIGHT, SCRATCH_CAM_UP,
                    half, half, 0.0f,
                    irisDustData[base + 4], irisDustData[base + 5], irisDustData[base + 6], alpha
            );
        }
        batch.finishSegment();
    }

    private static void emitIrisNebulaShell(
            VertexConsumer vc,
            float radius,
            float rotY,
            float tiltZ,
            float tintR,
            float tintG,
            float tintB,
            float alpha
    ) {
        SCRATCH_ROT.identity().rotateY(rotY).rotateZ(tiltZ);
        final int latSeg = 12;
        final int lonSeg = 24;
        for (int lat = 0; lat < latSeg; lat++) {
            float v0 = lat / (float) latSeg;
            float v1 = (lat + 1) / (float) latSeg;
            float theta0 = (v0 - 0.5f) * Mth.PI;
            float theta1 = (v1 - 0.5f) * Mth.PI;
            float y0 = Mth.sin(theta0);
            float y1 = Mth.sin(theta1);
            float xz0 = Mth.cos(theta0);
            float xz1 = Mth.cos(theta1);
            for (int lon = 0; lon < lonSeg; lon++) {
                float u0 = lon / (float) lonSeg;
                float u1 = (lon + 1) / (float) lonSeg;
                float p0 = u0 * Mth.TWO_PI;
                float p1 = u1 * Mth.TWO_PI;
                emitRotatedSphereVertex(vc, radius, xz0 * Mth.cos(p0), y0, xz0 * Mth.sin(p0), u0, v0, tintR, tintG, tintB, alpha);
                emitRotatedSphereVertex(vc, radius, xz0 * Mth.cos(p1), y0, xz0 * Mth.sin(p1), u1, v0, tintR, tintG, tintB, alpha);
                emitRotatedSphereVertex(vc, radius, xz1 * Mth.cos(p1), y1, xz1 * Mth.sin(p1), u1, v1, tintR, tintG, tintB, alpha);
                emitRotatedSphereVertex(vc, radius, xz1 * Mth.cos(p0), y1, xz1 * Mth.sin(p0), u0, v1, tintR, tintG, tintB, alpha);
            }
        }
    }

    private static void emitRotatedSphereVertex(
            VertexConsumer vc,
            float radius,
            float lx, float ly, float lz,
            float u, float v,
            float r, float g, float b, float a
    ) {
        SCRATCH_TEMP_A.set(lx, ly, lz).mulDirection(SCRATCH_ROT);
        IrisCompat.emitParticleVertex(vc, SCRATCH_TEMP_A.x * radius, SCRATCH_TEMP_A.y * radius, SCRATCH_TEMP_A.z * radius, u, v, r, g, b, a);
    }

    private static synchronized void ensureIrisSkyCaches() {
        if (irisStarData == null) {
            irisStarData = new float[IRIS_STAR_COUNT * 7];
            RandomSource rand = RandomSource.create(0x5E2E7F19L);
            for (int i = 0; i < IRIS_STAR_COUNT; i++) {
                double zDir = -0.04 + rand.nextDouble() * 1.04;
                double phi = rand.nextDouble() * Math.PI * 2.0;
                double radial = Math.sqrt(Math.max(0.0, 1.0 - zDir * zDir));
                float dx = (float) (radial * Math.cos(phi));
                float dy = (float) zDir;
                float dz = (float) (radial * Math.sin(phi));
                float invLen = 1.0f / Math.max(1.0E-4f, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
                float sizeT = rand.nextFloat();
                float half = Mth.lerp(sizeT * sizeT, 0.048f, 0.13f);
                int roll = rand.nextInt(100);
                float r = roll < 46 ? 0.93f : (roll < 78 ? 0.65f : 1.0f);
                float g = roll < 46 ? 0.96f : (roll < 78 ? 0.80f : 0.82f);
                float b = roll < 46 ? 1.0f : (roll < 78 ? 1.0f : 0.56f);
                float lum = Mth.lerp(rand.nextFloat(), 0.55f, 1.0f);
                int base = i * 7;
                irisStarData[base] = dx * invLen;
                irisStarData[base + 1] = dy * invLen;
                irisStarData[base + 2] = dz * invLen;
                irisStarData[base + 3] = half;
                irisStarData[base + 4] = r * lum;
                irisStarData[base + 5] = g * lum;
                irisStarData[base + 6] = b * lum;
            }
        }
        if (irisDustData == null) {
            irisDustData = new float[IRIS_DUST_MOTES_TOTAL * 7];
            RandomSource rand = RandomSource.create(0xA4F91C31L);
            for (int i = 0; i < IRIS_DUST_MOTES_TOTAL; i++) {
                double zDir = rand.nextDouble() * 2.0 - 1.0;
                double phi = rand.nextDouble() * Math.PI * 2.0;
                double radial = Math.sqrt(Math.max(0.0, 1.0 - zDir * zDir));
                float dx = (float) (radial * Math.cos(phi));
                float dy = (float) zDir;
                float dz = (float) (radial * Math.sin(phi));
                float sizeT = rand.nextFloat();
                float half = Mth.lerp(sizeT * sizeT, 0.045f, 0.12f);
                int pick = rand.nextInt(100);
                float r = pick < 45 ? 1.0f : (pick < 82 ? 0.83f : 1.0f);
                float g = pick < 45 ? 0.88f : (pick < 82 ? 0.68f : 0.70f);
                float b = pick < 45 ? 0.51f : (pick < 82 ? 0.22f : 0.0f);
                int base = i * 7;
                irisDustData[base] = dx;
                irisDustData[base + 1] = dy;
                irisDustData[base + 2] = dz;
                irisDustData[base + 3] = half;
                irisDustData[base + 4] = r;
                irisDustData[base + 5] = g;
                irisDustData[base + 6] = b;
            }
        }
    }

    private static void renderDeadEarthLayers(
            Minecraft mc,
            RenderTarget mainTarget,
            Matrix4f baseViewRot,
            Vec3 camPos,
            float timeSec
    ) {
        float skyVisibility = ClientDeadEarthState.sampleSkyVisibility();
        if (skyVisibility <= 0.01f) {
            return;
        }
        ensureGeometryBuilt();
        if (deadEarthSkyBuffer == null || deadEarthStarBuffer == null || deadEarthPlanetQuadBuffer == null) {
            return;
        }
        deadEarthRekindledSmooth = Mth.lerp(0.05f, deadEarthRekindledSmooth, ClientDeadEarthState.isMainHearthRekindled() ? 1.0f : 0.0f);

        TextureManager texManager = mc.getTextureManager();
        AbstractTexture nebulaTex = texManager.getTexture(COSMIC_NEBULA_TEX);
        int sphereIndexCount = SPHERE_LON_SEGMENTS * SPHERE_LAT_SEGMENTS * 6;
        int starIndexCount = DEAD_EARTH_STAR_COUNT * 6;

        GfxBridge.GfxPipeline nebulaPipeline = COSMIC_NEBULA_PIPELINE.select();
        GfxBridge.GfxPipeline additivePipeline = COSMIC_ADDITIVE_PIPELINE.select();

        try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                () -> "SecretFire Dead Earth layered atmosphere",
                mainTarget,
                true
        )) {
            if (pass == null) {
                return;
            }
            float fogWave = ClientDeadEarthState.getFogWaveIntensity();
            float starVisibility = fogWave >= 0.94f
                    ? 0.0f
                    : Mth.clamp(1.0f - fogWave * 0.90f, 0.0f, 1.0f) * skyVisibility;
            float lightning = ClientDeadEarthState.getVolcanicLightningIntensity();
            float auroraIntensity = ClientDeadEarthState.getAuroraIntensity() * skyVisibility;
            float auroraPhase = ClientDeadEarthState.getAuroraSpectralPhase();
            float bolideFlash = 0.0f;
            float boltSeed = ClientDeadEarthState.getVolcanicBoltSeed();

            ClientDeadEarthState.getVolcanicBoltSkyDir(SCRATCH_BOLT_DIR);
            if (SCRATCH_BOLT_DIR.lengthSquared() < 1.0E-4f) {
                SCRATCH_BOLT_DIR.set(0.68f, 0.18f, -0.71f);
            } else {
                SCRATCH_BOLT_DIR.normalize();
            }
            // Encode skyVisibility smoothly in ModelOffset vector length (shader safeNormalize keeps direction intact)
            SCRATCH_BOLT_DIR.mul(skyVisibility);

            ClientDeadEarthState.getHorizonTint(SCRATCH_HORIZON_TINT);

            SecretFireWorldVisuals.fillActiveSkyMeteorLight(camPos.x, camPos.y, camPos.z, SCRATCH_METEOR_DIR_GLOW);

            // Layer 1: Dense H2-He atmospheric column + horizon turbidity + hazy Sun + deep background scatter
            pass.setPipeline(nebulaPipeline);
            drawIndexedQuads(
                    pass,
                    deadEarthSkyBuffer,
                    nebulaTex,
                    false,
                    SCRATCH_MV.set(baseViewRot).scale(120.0f),
                    SCRATCH_BOLT_DIR,
                    packDeadEarthParams(timeSec, 3.0f, lightning, fogWave, auroraIntensity, auroraPhase, bolideFlash, starVisibility, SCRATCH_METEOR_DIR_GLOW, SCRATCH_HORIZON_TINT, boltSeed),
                    SCRATCH_COLOR.set(1.0f, 1.0f, 1.0f, 1.0f),
                    sphereIndexCount
            );

            // Layers 2-4: Veiled cosmic dust band, muted diffused 3D starfield & diffused magnetosphere aurora behind clouds
            boolean drawBackgroundCosmos = starVisibility > 0.015f || auroraIntensity > 0.005f;
            if (drawBackgroundCosmos) {
                pass.setPipeline(additivePipeline);
                if (starVisibility > 0.015f) {
                    drawIndexedQuads(
                            pass,
                            deadEarthSkyBuffer,
                            nebulaTex,
                            false,
                            SCRATCH_MV.set(baseViewRot).scale(118.0f),
                            SCRATCH_BOLT_DIR,
                            packDeadEarthParams(timeSec, 4.0f, lightning, fogWave, auroraIntensity, auroraPhase, bolideFlash, starVisibility, SCRATCH_METEOR_DIR_GLOW, SCRATCH_HORIZON_TINT, boltSeed),
                            SCRATCH_COLOR.set(1.0f, 1.0f, 1.0f, starVisibility),
                            sphereIndexCount
                    );
                    drawIndexedQuads(
                            pass,
                            deadEarthStarBuffer,
                            nebulaTex,
                            false,
                            SCRATCH_MV.set(baseViewRot),
                            SCRATCH_BOLT_DIR,
                            packDeadEarthParams(timeSec, 5.0f, lightning, fogWave, auroraIntensity, auroraPhase, bolideFlash, starVisibility, SCRATCH_METEOR_DIR_GLOW, SCRATCH_HORIZON_TINT, boltSeed),
                            SCRATCH_COLOR.set(1.0f, 1.0f, 1.0f, starVisibility),
                            starIndexCount
                    );
                }
                if (auroraIntensity > 0.005f) {
                    drawIndexedQuads(
                            pass,
                            deadEarthSkyBuffer,
                            nebulaTex,
                            false,
                            SCRATCH_MV.set(baseViewRot).scale(115.0f),
                            SCRATCH_BOLT_DIR,
                            packDeadEarthParams(timeSec, 7.0f, lightning, fogWave, auroraIntensity, auroraPhase, bolideFlash, starVisibility, SCRATCH_METEOR_DIR_GLOW, SCRATCH_HORIZON_TINT, boltSeed),
                            SCRATCH_COLOR.set(1.0f, 1.0f, 1.0f, auroraIntensity),
                            sphereIndexCount
                    );
                }
            }

            // Layer 5 (Foreground Translucent Dark Stratospheric Gas & Cloud Deck drawn AFTER stars/aurora):
            // Physically occludes and diffuses space behind rolling clouds while scattering aurora, lightning, & meteor light
            pass.setPipeline(nebulaPipeline);
            drawIndexedQuads(
                    pass,
                    deadEarthSkyBuffer,
                    nebulaTex,
                    false,
                    SCRATCH_MV.set(baseViewRot).scale(114.0f),
                    SCRATCH_BOLT_DIR,
                    packDeadEarthParams(timeSec, 8.0f, lightning, fogWave, auroraIntensity, auroraPhase, bolideFlash, starVisibility, SCRATCH_METEOR_DIR_GLOW, SCRATCH_HORIZON_TINT, boltSeed),
                    SCRATCH_COLOR.set(1.0f, 1.0f, 1.0f, 1.0f),
                    sphereIndexCount
            );
        }
    }

    public static void onEndMain(LevelRenderContext context) {
        if (ClientDeadEarthState.isInDeadEarth() || IrisCompat.isShaderPackInUse()) {
            return;
        }
        renderCosmicTranceIfActive(
                GfxBridge.mainRenderTarget(context),
                context.levelState().cameraRenderState.viewRotationMatrix,
                ((context.levelState().gameTime & 0xFFFFFL) + GfxBridge.partialTicks(context)) / 20.0f
        );
    }

    private static void renderCosmicTranceIfActive(RenderTarget mainTarget, Matrix4f baseViewRot, float timeSec) {
        float tranceIntensity = ClientTranceState.getIntensity();
        float silenceIntensity = ClientSilenceEclipseState.getSilenceIntensity();
        float skySealEcho = ClientDeadEarthState.sampleSkySealEchoIntensity();
        float stormIntensity = Math.max(Math.max(tranceIntensity, silenceIntensity * 0.68f), skySealEcho * 0.42f);
        float effectiveSilence = (tranceIntensity <= 0.002f && silenceIntensity <= 0.002f) ? 0.0f : silenceIntensity;
        if (stormIntensity <= 0.002f) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mainTarget == null || baseViewRot == null) {
            return;
        }
        if (mainTarget.getColorTextureView() == null || mainTarget.getDepthTextureView() == null) {
            return;
        }

        ensureGeometryBuilt();
        if (outerAmberNebulaBuffer == null || innerGoldNebulaBuffer == null || deadEarthSkyBuffer == null) {
            return;
        }

        deadEarthRekindledSmooth = Mth.lerp(0.05f, deadEarthRekindledSmooth, ClientDeadEarthState.isMainHearthRekindled() ? 1.0f : 0.0f);

        TextureManager texManager = mc.getTextureManager();
        AbstractTexture nebulaTex = texManager.getTexture(COSMIC_NEBULA_TEX);
        AbstractTexture glowOrbTex = texManager.getTexture(GLOW_ORB_TEX);

        int sphereIndexCount = SPHERE_LON_SEGMENTS * SPHERE_LAT_SEGMENTS * 6;
        int dustIndexCount = DUST_MOTES_PER_GROUP * 6;

        try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                () -> "SecretFire golden nebula storm",
                mainTarget,
                true
        )) {
            if (pass == null) {
                return;
            }
            pass.bindDefaultUniforms();
            pass.setPipeline(COSMIC_NEBULA_PIPELINE.select());

            if (stormIntensity <= 0.002f) {
                return;
            }
            // During active trance / silence eclipse ONLY: overlay swirling nebula clouds
            SCRATCH_MV.set(baseViewRot)
                    .rotateY(timeSec * 0.016f)
                    .rotateZ(0.24f)
                    .scale(5.78f);
            drawIndexedQuads(
                    pass,
                    outerAmberNebulaBuffer,
                    nebulaTex,
                    false,
                    SCRATCH_MV,
                    packDomeParams(timeSec, 0.0f, stormIntensity, effectiveSilence),
                    SCRATCH_COLOR.set(1.0f, 1.0f, 1.0f, Mth.clamp(stormIntensity * 0.72f, 0.0f, 1.0f)),
                    sphereIndexCount
            );

            SCRATCH_MV.set(baseViewRot)
                    .rotateY(-timeSec * 0.022f + 1.1f)
                    .rotateX(0.32f)
                    .scale(5.52f);
            drawIndexedQuads(
                    pass,
                    innerGoldNebulaBuffer,
                    nebulaTex,
                    false,
                    SCRATCH_MV,
                    packDomeParams(timeSec, 1.0f, stormIntensity, effectiveSilence),
                    SCRATCH_COLOR.set(1.0f, 1.0f, 1.0f, Mth.clamp(stormIntensity * 0.56f, 0.0f, 1.0f)),
                    sphereIndexCount
            );

            // Crisp voxel spark motes during active Overworld trance/eclipse (never blurry passive blobs in Dead Earth)
            SCRATCH_DUST_PARAMS.set(packDomeParams(timeSec, 2.0f, stormIntensity, effectiveSilence));
            for (int g = 0; g < DUST_GROUP_COUNT; g++) {
                GfxBridge.GfxBuffer groupBuffer = DUST_GROUP_BUFFERS[g];
                if (groupBuffer == null) {
                    continue;
                }
                float speed = (g % 2 == 0 ? 1.0f : -0.8f) * (0.018f + g * 0.005f);
                SCRATCH_MV.set(baseViewRot)
                        .rotateY(timeSec * speed + g * 0.9f)
                        .rotateZ((g - 1.5f) * 0.14f);
                float breathe = 0.58f + 0.42f * Mth.sin(timeSec * (1.1f + g * 0.3f) + g * 1.6f);
                drawIndexedQuads(
                        pass,
                        groupBuffer,
                        glowOrbTex,
                        true,
                        SCRATCH_MV,
                        SCRATCH_DUST_PARAMS,
                        SCRATCH_COLOR.set(1.0f, 1.0f, 1.0f, Mth.clamp(stormIntensity * breathe * 0.65f, 0.0f, 1.0f)),
                        dustIndexCount
                );
            }
        }
    }

    private static Matrix4f packDomeParams(float timeSec, float mode, float intensity, float silenceOrRekindled) {
        return SCRATCH_PARAMS.identity().setColumn(0, SCRATCH_COL0.set(timeSec, mode, intensity, silenceOrRekindled));
    }

    private static Matrix4f packDeadEarthParams(
            float timeSec,
            float mode,
            float lightning,
            float fogWave,
            float auroraIntensity,
            float auroraPhase,
            float bolideFlash,
            float starVisibility,
            Vector4f meteorDirGlow,
            Vector3f horizonTint,
            float boltSeed
    ) {
        return SCRATCH_PARAMS.identity()
                .setColumn(0, SCRATCH_COL0.set(timeSec, mode, lightning, fogWave))
                .setColumn(1, SCRATCH_COL1.set(auroraIntensity, auroraPhase, bolideFlash, starVisibility))
                .setColumn(2, meteorDirGlow)
                .setColumn(3, SCRATCH_COL3.set(horizonTint.x, horizonTint.y, horizonTint.z, boltSeed));
    }

    private static void drawIndexedQuads(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxBuffer vertexBuffer,
            AbstractTexture texture,
            boolean nearestSampler,
            Matrix4f modelView,
            Matrix4f domeParams,
            Vector4f colorModulator,
            int indexCount
    ) {
        drawIndexedQuads(pass, vertexBuffer, texture, nearestSampler, modelView, SCRATCH_ZERO_OFFSET, domeParams, colorModulator, indexCount);
    }

    private static void drawIndexedQuads(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxBuffer vertexBuffer,
            AbstractTexture texture,
            boolean nearestSampler,
            Matrix4f modelView,
            Vector3f modelOffset,
            Matrix4f domeParams,
            Vector4f colorModulator,
            int indexCount
    ) {
        pass.bindDefaultUniforms();
        pass.setDynamicTransforms(modelView, colorModulator, modelOffset, domeParams);
        if (nearestSampler) {
            pass.bindTextureNearest("Sampler0", texture);
        } else {
            pass.bindTexture("Sampler0", texture, false);
        }
        pass.setVertexBuffer(0, vertexBuffer);
        pass.setQuadIndexBuffer(indexCount);
        pass.drawIndexed(indexCount, 1, 0, 0, 0);
    }

    private static void ensureGeometryBuilt() {
        if (buffersBuilt) {
            return;
        }
        if (outerAmberNebulaBuffer == null) {
            // Luminous warm amber (#D48A24 -> 212, 138, 36) to deep golden-amber (#B86B1B -> 184, 107, 27)
            outerAmberNebulaBuffer = buildNebulaSphereBuffer(
                    212, 138, 36, 170,
                    184, 107, 27, 200,
                    "SecretFire deep amber dome"
            );
        }
        if (innerGoldNebulaBuffer == null) {
            // Antique gold (#FFD56B -> 255, 213, 107) to rich gold (#D4AF37 -> 212, 175, 55)
            innerGoldNebulaBuffer = buildNebulaSphereBuffer(
                    255, 213, 107, 155,
                    212, 175, 55, 125,
                    "SecretFire gold storm dome"
            );
        }
        if (deadEarthSkyBuffer == null) {
            deadEarthSkyBuffer = buildDeadEarthAtmosphereDomeBuffer();
        }
        if (deadEarthStarBuffer == null) {
            deadEarthStarBuffer = buildDeadEarthStarfieldBuffer(0x5E2E7F19L, DEAD_EARTH_STAR_COUNT);
        }
        if (deadEarthPlanetQuadBuffer == null) {
            deadEarthPlanetQuadBuffer = buildDeadEarthPlanetQuadBuffer();
        }
        for (int g = 0; g < DUST_GROUP_COUNT; g++) {
            if (DUST_GROUP_BUFFERS[g] == null) {
                DUST_GROUP_BUFFERS[g] = buildDustGroupBuffer(0xA4F91C31L + g * 0x9E3779B9L, DUST_MOTES_PER_GROUP);
            }
        }
        buffersBuilt = true;
        prewarmStage = Math.max(prewarmStage, 7);
    }

    private static GfxBridge.GfxBuffer buildNebulaSphereBuffer(
            int eqR, int eqG, int eqB, int eqA,
            int poleR, int poleG, int poleB, int poleA,
            String label
    ) {
        int quadCount = SPHERE_LON_SEGMENTS * SPHERE_LAT_SEGMENTS;
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                quadCount * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );

            for (int latIdx = 0; latIdx < SPHERE_LAT_SEGMENTS; latIdx++) {
                float v0 = latIdx / (float) SPHERE_LAT_SEGMENTS;
                float v1 = (latIdx + 1) / (float) SPHERE_LAT_SEGMENTS;
                float theta0 = (v0 - 0.5f) * Mth.PI;
                float theta1 = (v1 - 0.5f) * Mth.PI;

                float band0 = Mth.abs(Mth.cos(theta0));
                float band1 = Mth.abs(Mth.cos(theta1));
                int r0 = lerpByte(poleR, eqR, band0);
                int g0 = lerpByte(poleG, eqG, band0);
                int b0 = lerpByte(poleB, eqB, band0);
                int a0 = lerpByte(poleA, eqA, band0);
                int r1 = lerpByte(poleR, eqR, band1);
                int g1 = lerpByte(poleG, eqG, band1);
                int b1 = lerpByte(poleB, eqB, band1);
                int a1 = lerpByte(poleA, eqA, band1);

                float y0 = Mth.sin(theta0);
                float y1 = Mth.sin(theta1);
                float xz0 = Mth.cos(theta0);
                float xz1 = Mth.cos(theta1);

                for (int lonIdx = 0; lonIdx < SPHERE_LON_SEGMENTS; lonIdx++) {
                    float u0 = lonIdx / (float) SPHERE_LON_SEGMENTS;
                    float u1 = (lonIdx + 1) / (float) SPHERE_LON_SEGMENTS;
                    float phi0 = u0 * Mth.TWO_PI;
                    float phi1 = u1 * Mth.TWO_PI;

                    float x00 = xz0 * Mth.cos(phi0);
                    float z00 = xz0 * Mth.sin(phi0);
                    float x10 = xz0 * Mth.cos(phi1);
                    float z10 = xz0 * Mth.sin(phi1);
                    float x11 = xz1 * Mth.cos(phi1);
                    float z11 = xz1 * Mth.sin(phi1);
                    float x01 = xz1 * Mth.cos(phi0);
                    float z01 = xz1 * Mth.sin(phi0);

                    builder.addVertex(x00, y0, z00).setUv(u0, v0).setColor(r0, g0, b0, a0);
                    builder.addVertex(x10, y0, z10).setUv(u1, v0).setColor(r0, g0, b0, a0);
                    builder.addVertex(x11, y1, z11).setUv(u1, v1).setColor(r1, g1, b1, a1);
                    builder.addVertex(x01, y1, z01).setUv(u0, v1).setColor(r1, g1, b1, a1);
                }
            }

            try (MeshData mesh = builder.buildOrThrow()) {
                return GfxBridge.createStaticVertexBuffer(label, mesh.vertexBuffer());
            }
    }

    private static GfxBridge.GfxBuffer buildDustGroupBuffer(long seed, int moteCount) {
        RandomSource random = RandomSource.create(seed);
        int vertexCount = moteCount * 4;
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                vertexCount * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );

            Vector3f dir = new Vector3f();
            Vector3f refUp = new Vector3f();
            Vector3f right = new Vector3f();
            Vector3f up = new Vector3f();

            for (int i = 0; i < moteCount; i++) {
                double zDir = random.nextDouble() * 2.0 - 1.0;
                double phi = random.nextDouble() * Math.PI * 2.0;
                double radialXY = Math.sqrt(Math.max(0.0, 1.0 - zDir * zDir));
                dir.set((float) (radialXY * Math.cos(phi)), (float) zDir, (float) (radialXY * Math.sin(phi)));

                if (Math.abs(dir.y) > 0.92f) {
                    refUp.set(1.0f, 0.0f, 0.0f);
                } else {
                    refUp.set(0.0f, 1.0f, 0.0f);
                }
                right.set(dir).cross(refUp).normalize();
                up.set(right).cross(dir).normalize();

                // Soft glowing golden & bronze cosmic dust motes (never cold white pinpoints)
                float sizeT = random.nextFloat();
                float halfSize = Mth.lerp(sizeT * sizeT, 0.015f, 0.044f);
                float radius = 5.18f + random.nextFloat() * 0.28f;
                float cx = dir.x * radius;
                float cy = dir.y * radius;
                float cz = dir.z * radius;

                int pick = random.nextInt(100);
                int rCol;
                int gCol;
                int bCol;
                if (pick < 45) {
                    rCol = 255;
                    gCol = 224;
                    bCol = 130; // #FFE082 White-Gold
                } else if (pick < 82) {
                    rCol = 212;
                    gCol = 175;
                    bCol = 55; // #D4AF37 Gold
                } else {
                    rCol = 255;
                    gCol = 179;
                    bCol = 0; // #FFB300 Warm Amber
                }
                int baseAlpha = 135 + random.nextInt(85);

                addBillboardVertex(builder, cx, cy, cz, right, up, -halfSize, -halfSize, 0.0f, 0.0f, rCol, gCol, bCol, baseAlpha);
                addBillboardVertex(builder, cx, cy, cz, right, up, halfSize, -halfSize, 1.0f, 0.0f, rCol, gCol, bCol, baseAlpha);
                addBillboardVertex(builder, cx, cy, cz, right, up, halfSize, halfSize, 1.0f, 1.0f, rCol, gCol, bCol, baseAlpha);
                addBillboardVertex(builder, cx, cy, cz, right, up, -halfSize, halfSize, 0.0f, 1.0f, rCol, gCol, bCol, baseAlpha);
            }

            try (MeshData mesh = builder.buildOrThrow()) {
                return GfxBridge.createStaticVertexBuffer("SecretFire golden dust group", mesh.vertexBuffer());
            }
    }

    private static GfxBridge.GfxBuffer buildDeadEarthAtmosphereDomeBuffer() {
        int quadCount = SPHERE_LON_SEGMENTS * SPHERE_LAT_SEGMENTS;
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                quadCount * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );

            for (int latIdx = 0; latIdx < SPHERE_LAT_SEGMENTS; latIdx++) {
                float v0 = latIdx / (float) SPHERE_LAT_SEGMENTS;
                float v1 = (latIdx + 1) / (float) SPHERE_LAT_SEGMENTS;
                float theta0 = (v0 - 0.5f) * Mth.PI;
                float theta1 = (v1 - 0.5f) * Mth.PI;

                float y0 = Mth.sin(theta0);
                float y1 = Mth.sin(theta1);
                float xz0 = Mth.cos(theta0);
                float xz1 = Mth.cos(theta1);

                int[] col0 = sampleAtmosphereColor(y0);
                int[] col1 = sampleAtmosphereColor(y1);

                for (int lonIdx = 0; lonIdx < SPHERE_LON_SEGMENTS; lonIdx++) {
                    float u0 = lonIdx / (float) SPHERE_LON_SEGMENTS;
                    float u1 = (lonIdx + 1) / (float) SPHERE_LON_SEGMENTS;
                    float phi0 = u0 * Mth.TWO_PI;
                    float phi1 = u1 * Mth.TWO_PI;

                    float x00 = xz0 * Mth.cos(phi0);
                    float z00 = xz0 * Mth.sin(phi0);
                    float x10 = xz0 * Mth.cos(phi1);
                    float z10 = xz0 * Mth.sin(phi1);
                    float x11 = xz1 * Mth.cos(phi1);
                    float z11 = xz1 * Mth.sin(phi1);
                    float x01 = xz1 * Mth.cos(phi0);
                    float z01 = xz1 * Mth.sin(phi0);

                    builder.addVertex(x00, y0, z00).setUv(u0, v0).setColor(col0[0], col0[1], col0[2], 255);
                    builder.addVertex(x10, y0, z10).setUv(u1, v0).setColor(col0[0], col0[1], col0[2], 255);
                    builder.addVertex(x11, y1, z11).setUv(u1, v1).setColor(col1[0], col1[1], col1[2], 255);
                    builder.addVertex(x01, y1, z01).setUv(u0, v1).setColor(col1[0], col1[1], col1[2], 255);
                }
            }

            try (MeshData mesh = builder.buildOrThrow()) {
                return GfxBridge.createStaticVertexBuffer("SecretFire Dead Earth smooth atmosphere dome", mesh.vertexBuffer());
            }
    }

    private static int[] sampleAtmosphereColor(float y) {
        // Dense dark pressurized H2-He slate-indigo horizon (#101624) -> mid stratosphere (#070A13) -> zenith (#03050B)
        if (y < 0.0f) {
            float tFog = Mth.clamp(-y / 0.16f, 0.0f, 1.0f);
            return new int[]{
                    lerpByte(16, 11, tFog),
                    lerpByte(22, 15, tFog),
                    lerpByte(36, 25, tFog)
            };
        } else if (y < 0.28f) {
            float t = Mth.clamp(y / 0.28f, 0.0f, 1.0f);
            float smooth = t * t * (3.0f - 2.0f * t);
            return new int[]{
                    lerpByte(16, 7, smooth),
                    lerpByte(22, 10, smooth),
                    lerpByte(36, 19, smooth)
            };
        } else {
            float t = Mth.clamp((y - 0.28f) / 0.72f, 0.0f, 1.0f);
            float smooth = t * t * (3.0f - 2.0f * t);
            return new int[]{
                    lerpByte(7, 3, smooth),
                    lerpByte(10, 5, smooth),
                    lerpByte(19, 11, smooth)
            };
        }
    }

    private static GfxBridge.GfxBuffer buildDeadEarthStarfieldBuffer(long seed, int starCount) {
        RandomSource random = RandomSource.create(seed);
        int vertexCount = starCount * 4;
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                vertexCount * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );

            Vector3f dir = new Vector3f();
            Vector3f refUp = new Vector3f();
            Vector3f right = new Vector3f();
            Vector3f up = new Vector3f();

            final float sphereRadius = 116.0f;
            for (int i = 0; i < starCount; i++) {
                // Unstructured 3D sphere distribution (uniform over upper sky & horizon, zero grid lines)
                double zDir = -0.06 + random.nextDouble() * 1.06;
                double phi = random.nextDouble() * Math.PI * 2.0;
                double radialXY = Math.sqrt(Math.max(0.0, 1.0 - zDir * zDir));
                dir.set((float) (radialXY * Math.cos(phi)), (float) zDir, (float) (radialXY * Math.sin(phi))).normalize();

                if (Math.abs(dir.y) > 0.92f) {
                    refUp.set(1.0f, 0.0f, 0.0f);
                } else {
                    refUp.set(0.0f, 1.0f, 0.0f);
                }
                right.set(dir).cross(refUp).normalize();
                up.set(right).cross(dir).normalize();

                // Power-law size distribution spanning ~0.8px to 2.2px crisp pinpoints at r = 116
                float sizeSample = random.nextFloat();
                float halfSize = Mth.lerp(sizeSample * sizeSample, 0.16f, 0.44f);
                float cx = dir.x * sphereRadius;
                float cy = dir.y * sphereRadius;
                float cz = dir.z * sphereRadius;

                // Realistic star temperature palette (cool white, pale blue, warm amber)
                int tempRoll = random.nextInt(100);
                int rCol;
                int gCol;
                int bCol;
                if (tempRoll < 46) {
                    rCol = 238;
                    gCol = 244;
                    bCol = 255; // Cool white
                } else if (tempRoll < 78) {
                    rCol = 166;
                    gCol = 204;
                    bCol = 255; // Pale blue
                } else {
                    rCol = 255;
                    gCol = 208;
                    bCol = 144; // Warm amber
                }
                float lumScale = Mth.lerp(random.nextFloat(), 0.55f, 1.0f);
                rCol = Math.round(rCol * lumScale);
                gCol = Math.round(gCol * lumScale);
                bCol = Math.round(bCol * lumScale);
                int twinkleSeed = 1 + random.nextInt(255);

                addBillboardVertex(builder, cx, cy, cz, right, up, -halfSize, -halfSize, 0.0f, 0.0f, rCol, gCol, bCol, twinkleSeed);
                addBillboardVertex(builder, cx, cy, cz, right, up, halfSize, -halfSize, 1.0f, 0.0f, rCol, gCol, bCol, twinkleSeed);
                addBillboardVertex(builder, cx, cy, cz, right, up, halfSize, halfSize, 1.0f, 1.0f, rCol, gCol, bCol, twinkleSeed);
                addBillboardVertex(builder, cx, cy, cz, right, up, -halfSize, halfSize, 0.0f, 1.0f, rCol, gCol, bCol, twinkleSeed);
            }

            try (MeshData mesh = builder.buildOrThrow()) {
                return GfxBridge.createStaticVertexBuffer("SecretFire Dead Earth 1800-star field", mesh.vertexBuffer());
            }
    }

    private static GfxBridge.GfxBuffer buildDeadEarthPlanetQuadBuffer() {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );
            Vector3f dir = new Vector3f(-0.58f, 0.21f, -0.78f).normalize();
            Vector3f right = new Vector3f(0.0f, 1.0f, 0.0f).cross(dir).normalize();
            Vector3f up = new Vector3f(dir).cross(right).normalize();
            float dist = 112.0f;
            float halfSpan = dist * 0.34f;
            float cx = dir.x * dist;
            float cy = dir.y * dist;
            float cz = dir.z * dist;

            addBillboardVertex(builder, cx, cy, cz, right, up, -halfSpan, -halfSpan, 0.0f, 0.0f, 255, 255, 255, 255);
            addBillboardVertex(builder, cx, cy, cz, right, up, halfSpan, -halfSpan, 1.0f, 0.0f, 255, 255, 255, 255);
            addBillboardVertex(builder, cx, cy, cz, right, up, halfSpan, halfSpan, 1.0f, 1.0f, 255, 255, 255, 255);
            addBillboardVertex(builder, cx, cy, cz, right, up, -halfSpan, halfSpan, 0.0f, 1.0f, 255, 255, 255, 255);

            try (MeshData mesh = builder.buildOrThrow()) {
                return GfxBridge.createStaticVertexBuffer("SecretFire Dead Earth horizon ringed planet", mesh.vertexBuffer());
            }
    }

    private static int lerpByte(int a, int b, float t) {
        return Mth.clamp(Math.round(Mth.lerp(t, a, b)), 0, 255);
    }

    private static void addBillboardVertex(
            BufferBuilder builder,
            float cx,
            float cy,
            float cz,
            Vector3f right,
            Vector3f up,
            float rx,
            float uy,
            float u,
            float v,
            int r,
            int g,
            int b,
            int a
    ) {
        float x = cx + right.x * rx + up.x * uy;
        float y = cy + right.y * rx + up.y * uy;
        float z = cz + right.z * rx + up.z * uy;
        builder.addVertex(x, y, z).setUv(u, v).setColor(r, g, b, a);
    }
}
