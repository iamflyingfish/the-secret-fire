package com.secretfire.client;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.secretfire.client.compat.DualDepthPipeline;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.gfx.GfxBridge;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Custom RenderPearl GLSL shader-driven 5-scene Cosmic Vision renderer featuring:
 * - Zero hard cuts: unified continuous time-driven master Catmull-Rom spline + smooth cross-faded layers
 * - Complete 3D concentric Heliocentric Solar System (Sun, all 8 revolving planets, Saturn & Uranus rings,
 *   Asteroid Belt, Moon orbiting Earth, and gossamer 3D orbital tracks)
 * - Dynamic orbital plunge into Earth's spinning clouds & atmospheric plasma reentry veil
 */
public final class CosmicVisionRenderer {

    private static final GfxBridge.GfxPipeline BACKDROP_PIPELINE = GfxBridge.pipeline(
                    Identifier.fromNamespaceAndPath("secretfire", "pipeline/cosmic_backdrop"))
            .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_backdrop"))
            .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_backdrop"))
            .globals().projection().dynamicTransforms()
            .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
            .topology(GfxBridge.Topology.QUADS)
            .depth(GfxBridge.DepthOp.ALWAYS_PASS, false)
            .cull(false)
            .blend(GfxBridge.BlendMode.DEFAULT)
            .build();

    private static final DualDepthPipeline SUN_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/cosmic_sun"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_sun"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_sun"))
                    .globals().projection().dynamicTransforms()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, true)
                    .cull(true)
                    .blend(GfxBridge.BlendMode.DEFAULT)
                    .build()
    );

    private static final DualDepthPipeline PLANET_SOLID_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/cosmic_planet_solid"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_planet"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_planet"))
                    .globals().projection().dynamicTransforms().sampler0()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, true)
                    .cull(true)
                    .blend(GfxBridge.BlendMode.DEFAULT)
                    .build()
    );

    private static final DualDepthPipeline PLANET_CLOUDS_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/cosmic_planet_clouds"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_planet"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_planet"))
                    .globals().projection().dynamicTransforms().sampler0()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(true)
                    .blend(GfxBridge.BlendMode.TRANSLUCENT)
                    .build()
    );

    private static final DualDepthPipeline PLANET_RING_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/cosmic_planet_ring"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_planet"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_planet"))
                    .globals().projection().dynamicTransforms().sampler0()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.TRANSLUCENT)
                    .build()
    );

    private static final DualDepthPipeline PLANET_ATMOS_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/cosmic_planet_atmos"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_planet"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_planet"))
                    .globals().projection().dynamicTransforms().sampler0()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(true)
                    .blend(GfxBridge.BlendMode.ADDITIVE)
                    .build()
    );

    private static final DualDepthPipeline FX_ADDITIVE_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/cosmic_fx_additive"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_fx"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_fx"))
                    .globals().projection().dynamicTransforms().sampler0()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.ADDITIVE)
                    .build()
    );

    private static final GfxBridge.GfxPipeline FX_OVERLAY_PIPELINE = GfxBridge.pipeline(
                    Identifier.fromNamespaceAndPath("secretfire", "pipeline/cosmic_fx_overlay"))
            .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_fx"))
            .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_fx"))
            .globals().projection().dynamicTransforms().sampler0()
            .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
            .topology(GfxBridge.Topology.QUADS)
            .depth(GfxBridge.DepthOp.ALWAYS_PASS, false)
            .cull(false)
            .blend(GfxBridge.BlendMode.ADDITIVE)
            .build();

    private static final int SPHERE_LON = 72;
    private static final int SPHERE_LAT = 48;
    private static final int SPHERE_INDEX_COUNT = SPHERE_LON * SPHERE_LAT * 6;
    private static final int ORBIT_SEGMENTS = 160;
    private static final int ORBIT_INDEX_COUNT = ORBIT_SEGMENTS * 6;
    private static final int ASTEROID_COUNT = 340;
    private static final int SKYBOX_INDEX_COUNT = 6 * 6;
    private static final int QUAD_INDEX_COUNT = 6;
    private static final int VOID_DUST_COUNT = 160;
    private static final int ENTRY_SPARK_COUNT = 320;

    // Central Solar System Coordinate Frame (shared package-private with OrbitalTransitRenderer)
    static final Vector3f SOLAR_CENTER = new Vector3f(0.0f, 0.0f, -118.0f);
    static final float SUN_RADIUS = 9.0f;

    // All 8 Heliocentric Orbits + Planet 9 arranged across 360° around the central Sun
    record OrbitBody(
            float orbitRadius,
            float bodyRadius,
            float baseAngleRad,
            float angularSpeed,
            float inclRad,
            float axialTiltRad,
            float spinSpeed,
            float planetKind,
            float glowStrength,
            float atmosR,
            float atmosG,
            float atmosB
    ) {}

    static final OrbitBody MERCURY = new OrbitBody(17.0f, 1.05f, 2.75f, 0.072f, 0.122f, 0.001f, 0.04f, 2.0f, 0.0f, 0.7f, 0.7f, 0.7f);
    static final OrbitBody VENUS   = new OrbitBody(25.5f, 2.15f, 2.02f, 0.052f, -0.059f, 0.05f, -0.03f, 0.0f, 0.56f, 1.00f, 0.72f, 0.28f);
    static final OrbitBody EARTH   = new OrbitBody(37.0f, 2.35f, 1.28f, 0.036f, 0.00f, -0.409f, 0.085f, 3.0f, 1.18f, 0.30f, 0.65f, 1.00f);
    static final OrbitBody MARS    = new OrbitBody(49.0f, 1.45f, 0.58f, 0.028f, 0.032f, -0.440f, 0.095f, 1.0f, 0.36f, 0.92f, 0.42f, 0.18f);
    static final OrbitBody JUPITER = new OrbitBody(78.0f, 5.80f, 0.05f, 0.016f, -0.023f, -0.055f, 0.135f, 4.0f, 0.32f, 0.94f, 0.78f, 0.56f);
    static final OrbitBody SATURN  = new OrbitBody(99.0f, 4.80f, -0.68f, 0.011f, 0.043f, -0.467f, 0.115f, 4.0f, 0.28f, 0.96f, 0.86f, 0.64f);
    static final OrbitBody URANUS  = new OrbitBody(117.0f, 3.55f, -1.75f, 0.008f, -0.013f, 1.706f, 0.090f, 4.0f, 0.48f, 0.58f, 0.92f, 0.96f);
    static final OrbitBody NEPTUNE = new OrbitBody(134.0f, 3.40f, -2.85f, 0.006f, 0.031f, -0.494f, 0.105f, 4.0f, 0.58f, 0.28f, 0.54f, 1.00f);
    static final OrbitBody NINTH_PLANET = new OrbitBody(166.0f, 2.85f, -2.10f, 0.0032f, -0.28f, 0.52f, 0.028f, 5.0f, 0.52f, 0.28f, 0.58f, 0.96f);

    static final OrbitBody[] ORBIT_BODIES = {
            MERCURY, VENUS, EARTH, MARS, JUPITER, SATURN, URANUS, NEPTUNE, NINTH_PLANET
    };

    // Single unified C1-continuous camera track across Scenes 1 -> 2 -> 3 (Panoroma) -> 4 (Ecliptic Sweep -> Earth)
    private static final Vector3f[] MASTER_CAM_TRACK = new Vector3f[]{
            new Vector3f(0.0f, 0.0f, 16.0f),     // Pre-tangent
            new Vector3f(0.0f, 0.0f, 10.0f),     // t=0.0: Mutlak Hiçlik
            new Vector3f(0.0f, 0.6f, 0.0f),      // t=4.6: İlk Kıvılcım -> Doğuş
            new Vector3f(-4.0f, 6.0f, -32.0f),   // t=9.2: Kozmik Bulutsu Tüneli
            new Vector3f(-16.0f, 34.0f, -42.0f), // t=13.8: Samanyolu üstünden çıkış
            new Vector3f(-26.0f, 52.0f, -22.0f), // t=18.4: Tüm Güneş Sistemi 360° Kuşbakışı Panorama!
            new Vector3f(82.0f, 20.0f, -54.0f),  // t=23.0: Satürn Halkaları & Jüpiter & Asteroit süpürüşü
            new Vector3f(42.0f, 8.0f, -68.0f)    // Post-tangent (smoothly blends to live Earth showcase!)
    };

    private static final Vector3f[] MASTER_LOOK_TRACK = new Vector3f[]{
            new Vector3f(0.0f, 0.0f, -118.0f),
            new Vector3f(0.0f, 0.0f, -118.0f),
            new Vector3f(0.0f, 0.0f, -118.0f),
            new Vector3f(0.0f, 0.5f, -118.0f),
            new Vector3f(0.0f, -1.0f, -118.0f),
            new Vector3f(6.0f, -4.0f, -118.0f),
            new Vector3f(28.0f, -2.0f, -110.0f),
            new Vector3f(10.0f, 0.0f, -92.0f)
    };

    private static final Projection COSMIC_PROJECTION = new Projection();
    private static final ProjectionMatrixBuffer COSMIC_PROJECTION_BUFFER = new ProjectionMatrixBuffer("SecretFire Cosmic");

    private static GfxBridge.GfxBuffer skyBoxBuffer;
    private static GfxBridge.GfxBuffer sphereBuffer;
    private static GfxBridge.GfxBuffer unitQuadBuffer;
    private static GfxBridge.GfxBuffer xzRingQuadBuffer;
    private static GfxBridge.GfxBuffer orbitRingBuffer;
    private static GfxBridge.GfxBuffer asteroidBeltBuffer;
    private static GfxBridge.GfxBuffer voidDustBuffer;
    private static GfxBridge.GfxBuffer entrySparksBuffer;
    private static boolean buffersBuilt = false;
    private static int prewarmStage = 0;

    private static final Vector3f lastPreDescentCam = new Vector3f(0.0f, 0.0f, 10.0f);
    private static final Vector3f lastPreDescentLook = new Vector3f(0.0f, 0.0f, -118.0f);

    private CosmicVisionRenderer() {
    }

    /**
     * Staggers GPU buffer creation and RenderPearl GLSL pipeline compilation one step per idle client tick
     * so starting Cosmic Vision causes zero Frame-1 shader/VBO compilation stutter.
     */
    public static void prewarmStep() {
        if (prewarmStage >= 16 || !RenderSystem.isOnRenderThread()) {
            return;
        }
        switch (prewarmStage) {
            case 0 -> { if (skyBoxBuffer == null) skyBoxBuffer = buildSkyboxBuffer(); }
            case 1 -> { if (sphereBuffer == null) sphereBuffer = buildOutwardSphereBuffer("SecretFire Shader Sphere"); }
            case 2 -> { if (unitQuadBuffer == null) unitQuadBuffer = buildUnitQuadBuffer(); }
            case 3 -> { if (xzRingQuadBuffer == null) xzRingQuadBuffer = buildXzRingQuadBuffer(); }
            case 4 -> { if (orbitRingBuffer == null) orbitRingBuffer = buildOrbitRingBuffer(); }
            case 5 -> { if (asteroidBeltBuffer == null) asteroidBeltBuffer = buildAsteroidBeltBuffer(55717L); }
            case 6 -> { if (voidDustBuffer == null) voidDustBuffer = buildVoidDustBuffer(99013L); }
            case 7 -> {
                if (entrySparksBuffer == null) entrySparksBuffer = buildEntrySparksBuffer(44197L);
                buffersBuilt = true;
            }
            case 8 -> GfxBridge.prewarmPipeline(BACKDROP_PIPELINE);
            case 9 -> GfxBridge.prewarmPipeline(SUN_PIPELINE.vanilla());
            case 10 -> GfxBridge.prewarmPipeline(PLANET_SOLID_PIPELINE.vanilla());
            case 11 -> GfxBridge.prewarmPipeline(PLANET_CLOUDS_PIPELINE.vanilla());
            case 12 -> GfxBridge.prewarmPipeline(PLANET_RING_PIPELINE.vanilla());
            case 13 -> GfxBridge.prewarmPipeline(PLANET_ATMOS_PIPELINE.vanilla());
            case 14 -> GfxBridge.prewarmPipeline(FX_ADDITIVE_PIPELINE.vanilla());
            case 15 -> GfxBridge.prewarmPipeline(FX_OVERLAY_PIPELINE);
            default -> {
            }
        }
        prewarmStage++;
    }

    public static void onEndMain(LevelRenderContext context) {
        if (IrisCompat.isShaderPackInUse()) {
            return;
        }
        renderInternal(GfxBridge.mainRenderTarget(context));
    }

    public static void renderPostIris(RenderTarget mainTarget) {
        renderInternal(mainTarget);
    }

    private static void renderInternal(RenderTarget mainTarget) {
        if (!ClientCosmicVisionState.isActive() || IrisCompat.isIrisRenderingLevel()) {
            return;
        }
        if (mainTarget == null || mainTarget.getColorTextureView() == null) {
            return;
        }

        CosmicTextures.ensureRegistered();
        ensureGeometryBuilt();

        boolean hideWorld = ClientCosmicVisionState.shouldHideWorld();
        float t = ClientCosmicVisionState.getElapsedSec();
        float postSec = ClientCosmicVisionState.getPostChoiceElapsedSec();
        boolean descentStarted = ClientCosmicVisionState.isDescentStarted();

        if (!hideWorld) {
            renderWorldTransitionEmbers(mainTarget, postSec, t);
            return;
        }

        AbstractTexture whiteTex = CosmicTextures.get(CosmicTextures.WHITE_PIXEL);
        AbstractTexture nebulaBlueGold = CosmicTextures.get(CosmicTextures.NEBULA_BLUE_GOLD);
        AbstractTexture nebulaTealEmber = CosmicTextures.get(CosmicTextures.NEBULA_TEAL_EMBER);
        AbstractTexture mercuryTex = CosmicTextures.get(CosmicTextures.MERCURY_HD);
        AbstractTexture venusTex = CosmicTextures.get(CosmicTextures.VENUS_HD);
        AbstractTexture earthTex = CosmicTextures.get(CosmicTextures.EARTH_HD);
        AbstractTexture earthCloudsTex = CosmicTextures.get(CosmicTextures.EARTH_CLOUDS_HD);
        AbstractTexture moonTex = CosmicTextures.get(CosmicTextures.MOON_HD);
        AbstractTexture marsTex = CosmicTextures.get(CosmicTextures.MARS_HD);
        AbstractTexture jupiterTex = CosmicTextures.get(CosmicTextures.JUPITER_HD);
        AbstractTexture saturnTex = CosmicTextures.get(CosmicTextures.SATURN_HD);
        AbstractTexture saturnRingsTex = CosmicTextures.get(CosmicTextures.SATURN_RINGS_HD);
        AbstractTexture uranusTex = CosmicTextures.get(CosmicTextures.URANUS_HD);
        AbstractTexture uranusRingsTex = CosmicTextures.get(CosmicTextures.URANUS_RINGS_HD);
        AbstractTexture neptuneTex = CosmicTextures.get(CosmicTextures.NEPTUNE_HD);
        AbstractTexture ninthPlanetTex = CosmicTextures.get(CosmicTextures.NINTH_PLANET_HD);
        AbstractTexture ninthBeltTex = CosmicTextures.get(CosmicTextures.NINTH_PLANET_BELT_HD);
        AbstractTexture ninthHazeTex = CosmicTextures.get(CosmicTextures.NINTH_PLANET_HAZE_HD);

        // Continuous cross-fading visibility weights across 45s timeline (1:1 synced with LINE_1..4_TEXT)
        float dustVis = smoothstep(0.20f, 1.8f, t) * (1.0f - 0.78f * smoothstep(6.8f, 10.2f, t));
        float nebulaVis = smoothstep(7.2f, 9.8f, t) * (1.0f - smoothstep(17.5f, 21.2f, t));
        float milkyWayVis = smoothstep(8.2f, 11.8f, t) * (1.0f - 0.85f * smoothstep(21.5f, 28.0f, t));
        float solarSystemVis = smoothstep(8.2f, 11.2f, t);
        float orbitTrackVis = smoothstep(10.4f, 12.8f, t) * (1.0f - smoothstep(22.0f, 27.5f, t));

        Vector3f earthPos = getOrbitPosition(EARTH, t);
        Vector3f camPos = computeContinuousCameraPosition(t, postSec, descentStarted, earthPos);
        Vector3f lookTarget = computeContinuousLookTarget(t, postSec, descentStarted, earthPos);
        if (!descentStarted) {
            lastPreDescentCam.set(camPos);
            lastPreDescentLook.set(lookTarget);
        }

        float parallaxYawRad = ClientCosmicVisionState.getParallaxYawRad();
        float parallaxPitchRad = ClientCosmicVisionState.getParallaxPitchRad();
        float bankRad = computeCameraBankRad(t, postSec, descentStarted);

        Matrix4f baseLook = new Matrix4f().lookAt(camPos, lookTarget, new Vector3f(0.0f, 1.0f, 0.0f));
        Matrix4f worldView = new Matrix4f()
                .rotateZ(bankRad)
                .rotateX(parallaxPitchRad)
                .rotateY(parallaxYawRad)
                .mul(baseLook);
        Matrix4f skyRotationView = new Matrix4f(worldView).setTranslation(0.0f, 0.0f, 0.0f);

        Minecraft mc = Minecraft.getInstance();
        float baseFov = mc != null ? mc.options.fov().get() : 70.0f;
        float fovDeg = Mth.clamp(baseFov + ClientCosmicVisionState.getFovWarpDelta(), 26.0f, 118.0f);

        OptionalDouble clearDepth = mainTarget.getDepthTextureView() != null
                ? OptionalDouble.of(GfxBridge.clearFarDepth(IrisCompat.isShaderPackInUse(), IrisCompat.isReverseZDuringShaders()))
                : OptionalDouble.empty();

        COSMIC_PROJECTION.setupPerspective(0.05f, 2400.0f, fovDeg, (float) mainTarget.width, (float) mainTarget.height);
        GfxBridge.backupAndSetProjection(GfxBridge.getProjectionBuffer(COSMIC_PROJECTION_BUFFER, COSMIC_PROJECTION), ProjectionType.PERSPECTIVE);
        try {
            try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                    () -> "SecretFire Heliocentric Cosmic Vision",
                    mainTarget.getColorTextureView(),
                    Optional.of(new Vector4f(0.008f, 0.012f, 0.031f, 1.0f)),
                    mainTarget.getDepthTextureView(),
                    clearDepth
            )) {
                if (pass == null) {
                    return;
                }
                renderBackdrop(pass, skyRotationView, camPos, earthPos,
                        t, postSec, descentStarted, dustVis, nebulaVis, milkyWayVis, solarSystemVis);

                if (t <= 11.2f && !descentStarted) {
                    renderFirstSparkSingularity(pass, worldView, whiteTex, t);
                }
                if (dustVis > 0.01f && !descentStarted) {
                    renderVoidDust(pass, skyRotationView, whiteTex, dustVis,
                            parallaxYawRad, parallaxPitchRad, t);
                }
                if (nebulaVis > 0.01f && !descentStarted) {
                    renderVolumetricNebulae(pass, worldView, nebulaBlueGold, nebulaTealEmber, nebulaVis, t);
                }

                if (solarSystemVis > 0.01f) {
                    renderFullSolarSystem(
                            pass,
                            skyRotationView,
                            worldView,
                            whiteTex,
                            mercuryTex,
                            venusTex,
                            earthTex,
                            earthCloudsTex,
                            moonTex,
                            marsTex,
                            jupiterTex,
                            saturnTex,
                            saturnRingsTex,
                            uranusTex,
                            uranusRingsTex,
                            neptuneTex,
                            ninthPlanetTex,
                            ninthBeltTex,
                            ninthHazeTex,
                            solarSystemVis,
                            orbitTrackVis,
                            postSec,
                            descentStarted,
                            t
                    );
                }
            }
        } finally {
            GfxBridge.restoreProjection();
        }
    }

    private static void renderBackdrop(
            GfxBridge.GfxPass pass,
            Matrix4f skyRotationView,
            Vector3f camPos,
            Vector3f earthPos,
            float t,
            float postSec,
            boolean descentStarted,
            float dustVis,
            float nebulaVis,
            float milkyWayVis,
            float solarSystemVis
    ) {
        float sparkIgnition = 0.48f * smoothstep(3.4f, 5.2f, t) * (1.0f - smoothstep(8.2f, 10.2f, t))
                * (0.88f + 0.12f * Mth.sin(t * 4.2f));
        float burst = (float) Math.exp(-Math.pow((t - 8.5f) / 1.45f, 2.0));
        float coreIgnition = sparkIgnition + 0.92f * burst * (1.0f - smoothstep(10.8f, 14.5f, t));
        float shockwave = t >= 7.8f && t <= 14.5f ? smoothstep(7.8f, 13.8f, t) * 1.35f : 0.0f;

        float warp = 0.0f;
        float reentry = 0.0f;
        float whiteGoldVeil = 0.0f;
        if (descentStarted) {
            float p = Mth.clamp(postSec / ClientCosmicVisionState.SCENE_5_DURATION_SEC, 0.0f, 1.0f);
            warp = smoothstep(0.04f, 0.48f, p) * 0.85f;
            reentry = smoothstep(0.18f, 0.50f, p);
            whiteGoldVeil = ClientCosmicVisionState.getWhiteGoldExitFadeAlpha();
        } else {
            float warp2 = smoothstep(8.2f, 10.8f, t) * (1.0f - smoothstep(13.5f, 16.5f, t));
            float warp3 = smoothstep(20.2f, 22.6f, t) * (1.0f - smoothstep(23.8f, 25.8f, t));
            warp = Math.min(0.88f, warp2 * 0.68f + warp3 * 0.44f);
        }

        float starVis = descentStarted
                ? Mth.lerp(smoothstep(0.0f, 0.50f, Mth.clamp(postSec / ClientCosmicVisionState.SCENE_5_DURATION_SEC, 0.0f, 1.0f)), 1.20f, 0.12f)
                : (0.16f + 1.04f * smoothstep(2.0f, 12.5f, t));

        Vector3f keyDir = descentStarted
                ? new Vector3f(earthPos).sub(camPos).normalize()
                : new Vector3f(SOLAR_CENTER).sub(camPos).normalize();

        float solarGlow = solarSystemVis * 0.42f;
        float vowType = mapVowType();
        float continuousScene = 1.0f + Math.min(4.0f, t / 8.5f);

        Matrix4f params = packMat4(
                t, continuousScene, warp, coreIgnition,
                nebulaVis, milkyWayVis, reentry, starVis,
                vowType, solarGlow, dustVis, whiteGoldVeil,
                keyDir.x, keyDir.y, keyDir.z, shockwave
        );

        pass.setPipeline(BACKDROP_PIPELINE);
        pass.bindDefaultUniforms();
        pass.setDynamicTransforms(
                new Matrix4f(skyRotationView).scale(100.0f),
                new Vector4f(1.0f, 1.0f, 1.0f, 1.0f),
                new Vector3f(0.0f, 0.0f, 0.0f),
                params
        );
        pass.setVertexBuffer(0, skyBoxBuffer);
        pass.setQuadIndexBuffer(SKYBOX_INDEX_COUNT);
        pass.drawIndexed(SKYBOX_INDEX_COUNT, 1, 0, 0, 0);
    }

    private static void renderFirstSparkSingularity(
            GfxBridge.GfxPass pass,
            Matrix4f worldView,
            AbstractTexture whiteTex,
            float t
    ) {
        float introEnv = smoothstep(0.15f, 1.85f, t) * (1.0f - smoothstep(8.75f, 11.0f, t));
        if (introEnv <= 0.01f) {
            return;
        }
        float converge = easeInOutCubic(smoothstep(0.4f, 8.4f, t));
        float pulse = 0.85f + 0.15f * Mth.sin(t * 4.5f);
        float coreRad = Mth.lerp(converge, 1.25f, 4.6f) * pulse;
        Matrix4f coreMv = billboardMatrix(worldView, SOLAR_CENTER.x, SOLAR_CENTER.y, SOLAR_CENTER.z, coreRad, coreRad, t * 0.25f);
        Matrix4f coreParams = packMat4(t, 2.0f, 1.35f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, QUAD_INDEX_COUNT, whiteTex, coreMv,
                new Vector4f(0.86f, 0.94f, 1.0f, introEnv * 0.92f), coreParams);

        // Expanding radial Genesis Wave right as the Sun ignites at t >= 8.2s
        if (t >= 8.2f) {
            Matrix4f ringParams = packMat4(t, 2.0f, 1.15f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            float waveP = Mth.clamp((t - 8.2f) / 2.8f, 0.0f, 1.0f);
            float waveRad = Mth.lerp(easeOutCubic(waveP), 2.0f, 78.0f);
            float waveAlpha = smoothstep(0.0f, 0.10f, waveP) * (1.0f - waveP) * 0.78f;
            if (waveAlpha > 0.01f) {
                Matrix4f waveMv = new Matrix4f(worldView)
                        .translate(SOLAR_CENTER.x, SOLAR_CENTER.y, SOLAR_CENTER.z)
                        .rotateX(0.18f)
                        .scale(waveRad, 1.0f, waveRad);
                drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), orbitRingBuffer, ORBIT_INDEX_COUNT, whiteTex, waveMv,
                        new Vector4f(1.0f, 0.88f, 0.56f, waveAlpha), ringParams);
            }
        }
    }

    private static void renderVoidDust(
            GfxBridge.GfxPass pass,
            Matrix4f skyRotationView,
            AbstractTexture whiteTex,
            float visibility,
            float parallaxYawRad,
            float parallaxPitchRad,
            float t
    ) {
        // Near parallax star-dust shell
        Matrix4f nearMv = new Matrix4f(skyRotationView)
                .translate(-parallaxYawRad * 2.35f, parallaxPitchRad * 1.75f, (t * 0.42f) % 6.0f)
                .rotateY(t * 0.024f);
        Matrix4f nearParams = packMat4(t, 2.0f, 1.0f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), voidDustBuffer, VOID_DUST_COUNT * 6, whiteTex, nearMv,
                new Vector4f(0.86f, 0.91f, 1.0f, visibility * 0.72f), nearParams);

        // Deep background counter-drifting micro-dust shell for smooth depth parallax
        Matrix4f farMv = new Matrix4f(skyRotationView)
                .translate(-parallaxYawRad * 0.85f, parallaxPitchRad * 0.65f, ((t * 0.18f) + 2.7f) % 6.0f)
                .rotateY(1.92f - t * 0.012f)
                .scale(1.68f);
        Matrix4f farParams = packMat4(t + 17.0f, 2.0f, 0.82f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), voidDustBuffer, VOID_DUST_COUNT * 6, whiteTex, farMv,
                new Vector4f(0.98f, 0.92f, 0.82f, visibility * 0.38f), farParams);
    }

    private static void renderVolumetricNebulae(
            GfxBridge.GfxPass pass,
            Matrix4f worldView,
            AbstractTexture nebulaBlueGold,
            AbstractTexture nebulaTealEmber,
            float visibility,
            float t
    ) {
        for (int i = 0; i < 12; i++) {
            float lane = i * 5.2f;
            float zWorld = -((lane + t * 7.8f) % 60.0f) - 10.0f;
            float angle = i * 1.94f + t * 0.07f;
            float radius = 10.0f + (i % 3) * 4.2f;
            float px = Mth.cos(angle) * radius;
            float py = Mth.sin(angle) * (radius * 0.65f);
            float distFade = smoothstep(-68.0f, -42.0f, zWorld) * (1.0f - smoothstep(-18.0f, -6.0f, zWorld));
            float alpha = visibility * distFade * 0.46f;
            if (alpha <= 0.015f) {
                continue;
            }
            AbstractTexture tex = (i % 2 == 0) ? nebulaBlueGold : nebulaTealEmber;
            float scale = 12.5f + (i % 4) * 3.4f;
            Matrix4f bb = billboardMatrix(worldView, px, py, zWorld, scale, scale, angle * 0.7f);
            Matrix4f params = packMat4(t, 1.0f, 1.15f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, QUAD_INDEX_COUNT, tex, bb,
                    new Vector4f(1.0f, 1.0f, 1.0f, alpha), params);
        }
    }

    private static void renderFullSolarSystem(
            GfxBridge.GfxPass pass,
            Matrix4f skyRotationView,
            Matrix4f worldView,
            AbstractTexture whiteTex,
            AbstractTexture mercuryTex,
            AbstractTexture venusTex,
            AbstractTexture earthTex,
            AbstractTexture earthCloudsTex,
            AbstractTexture moonTex,
            AbstractTexture marsTex,
            AbstractTexture jupiterTex,
            AbstractTexture saturnTex,
            AbstractTexture saturnRingsTex,
            AbstractTexture uranusTex,
            AbstractTexture uranusRingsTex,
            AbstractTexture neptuneTex,
            AbstractTexture ninthPlanetTex,
            AbstractTexture ninthBeltTex,
            AbstractTexture ninthHazeTex,
            float solarSystemVis,
            float orbitTrackVis,
            float postSec,
            boolean descentStarted,
            float t
    ) {
        // Staggered cosmic genesis windows during Scene 2 (11.0..19.1s) so all 9 worlds crystallize cleanly
        float[] birthStarts = {11.0f, 12.0f, 13.1f, 14.2f, 15.3f, 16.3f, 17.4f, 18.3f, 19.1f};
        float[] birthDurs   = { 1.6f,  1.6f,  1.8f,  1.7f,  1.8f,  1.9f,  1.8f,  1.8f,  1.9f};

        // 1. Sequential Gossamer Concentric 3D Orbit Rings around Sun
        if (orbitTrackVis > 0.015f) {
            Matrix4f ringParams = packMat4(t, 2.0f, 0.85f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            for (int i = 0; i < ORBIT_BODIES.length; i++) {
                float trackReveal = smoothstep(birthStarts[i] - 1.6f, birthStarts[i] + 0.5f, t);
                float trackAlpha = orbitTrackVis * trackReveal;
                if (trackAlpha <= 0.015f) {
                    continue;
                }
                OrbitBody body = ORBIT_BODIES[i];
                float radialExpand = Mth.lerp(trackReveal, 0.55f, 1.0f);
                Matrix4f orbitMv = new Matrix4f(worldView)
                        .translate(SOLAR_CENTER.x, SOLAR_CENTER.y, SOLAR_CENTER.z)
                        .rotateX(body.inclRad())
                        .scale(body.orbitRadius() * radialExpand, 1.0f, body.orbitRadius() * radialExpand);
                boolean isEarth = body == EARTH;
                boolean isNinth = body == NINTH_PLANET;
                Vector4f orbitColor = isEarth
                        ? new Vector4f(0.38f, 0.76f, 1.0f, trackAlpha * 0.44f)
                        : (isNinth
                                ? new Vector4f(0.48f, 0.42f, 0.40f, trackAlpha * 0.16f)
                                : new Vector4f(0.88f, 0.76f, 0.54f, trackAlpha * 0.24f));
                drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), orbitRingBuffer, ORBIT_INDEX_COUNT, whiteTex,
                        orbitMv, orbitColor, ringParams);
            }
        }

        // 2. Central Turbulent Boiling Sun + Corona swelling smoothly out of cosmic fire seed (Scene 2: 8.5..12.8s)
        float sunGrowth = easeOutCubic(smoothstep(8.5f, 12.8f, t));
        float sunRadiusAnimated = SUN_RADIUS * Mth.lerp(sunGrowth, 0.14f, 1.0f);
        renderSunWithCorona(pass, worldView, whiteTex,
                SOLAR_CENTER, sunRadiusAnimated, solarSystemVis * smoothstep(0.0f, 0.25f, sunGrowth), t);

        // 3. Revolving Asteroid Belt fanning outward between Mars & Jupiter
        float beltReveal = easeOutCubic(smoothstep(14.8f, 17.8f, t));
        if (beltReveal > 0.01f) {
            float beltScaleXZ = Mth.lerp(beltReveal, 0.42f, 1.0f);
            Matrix4f beltMv = new Matrix4f(worldView)
                    .translate(SOLAR_CENTER.x, SOLAR_CENTER.y, SOLAR_CENTER.z)
                    .rotateY(t * 0.022f)
                    .scale(beltScaleXZ, 1.0f, beltScaleXZ);
            Matrix4f beltParams = packMat4(t, 2.0f, 1.15f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), asteroidBeltBuffer, ASTEROID_COUNT * 6, whiteTex,
                    beltMv, new Vector4f(0.86f, 0.78f, 0.68f, solarSystemVis * beltReveal * 0.72f), beltParams);
        }

        // 4. Staggered Planetary Genesis (Mercury -> Venus -> Earth+Moon -> Mars -> Jupiter -> Saturn -> Uranus -> Neptune)
        renderAnimatedOrbitPlanet(pass, skyRotationView, worldView, MERCURY, mercuryTex, null, null, 0.0f,
                birthStarts[0], birthDurs[0], solarSystemVis, t);
        renderAnimatedOrbitPlanet(pass, skyRotationView, worldView, VENUS, venusTex, null, null, 0.0f,
                birthStarts[1], birthDurs[1], solarSystemVis, t);

        // Earth + Rotating Clouds + Scene 4 Horizon Vow Resonance + Orbiting Moon
        float vowRes = ClientCosmicVisionState.getVowResonanceStrength();
        float vowR = ClientCosmicVisionState.getVowResonanceR();
        float vowG = ClientCosmicVisionState.getVowResonanceG();
        float vowB = ClientCosmicVisionState.getVowResonanceB();
        Vector3f earthPos = getOrbitPosition(EARTH, t);
        float earthRaw = smoothstep(birthStarts[2], birthStarts[2] + birthDurs[2], t);
        if (earthRaw > 0.008f) {
            float earthGrowth = easeOutCubic(earthRaw);
            float earthOpacity = solarSystemVis * smoothstep(0.0f, 0.28f, earthRaw);
            float earthRad = EARTH.bodyRadius() * (0.08f + 0.92f * earthGrowth);
            float resAtmosBlend = vowRes * 0.30f;
            float eAtmosR = Mth.lerp(resAtmosBlend, EARTH.atmosR(), vowR);
            float eAtmosG = Mth.lerp(resAtmosBlend, EARTH.atmosG(), vowG);
            float eAtmosB = Mth.lerp(resAtmosBlend, EARTH.atmosB(), vowB);
            float eGlow = EARTH.glowStrength() + (1.0f - earthRaw) * 0.55f + vowRes * 0.22f;

            if (vowRes > 0.015f && !descentStarted) {
                Vector3f toSunDir = new Vector3f(SOLAR_CENTER).sub(earthPos).normalize();
                float resBreath = 0.90f + 0.10f * Mth.sin(t * 2.15f);
                float haloRad = earthRad * (2.65f + 0.36f * vowRes) * resBreath;
                Matrix4f vowHaloMv = billboardMatrix(
                        worldView,
                        earthPos.x + toSunDir.x * 0.42f,
                        earthPos.y + 0.32f,
                        earthPos.z + toSunDir.z * 0.42f,
                        haloRad, haloRad,
                        t * 0.05f
                );
                Matrix4f vowHaloParams = packMat4(t, 2.0f, 1.15f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, QUAD_INDEX_COUNT, whiteTex, vowHaloMv,
                        new Vector4f(vowR, vowG, vowB, earthOpacity * vowRes * 0.52f), vowHaloParams);

                // Resonant glowing equatorial crown ring around Earth matching hovered/chosen Vow
                Matrix4f vowRingMv = new Matrix4f(worldView)
                        .translate(earthPos.x, earthPos.y, earthPos.z)
                        .rotateX(EARTH.axialTiltRad() + 0.25f)
                        .rotateZ(-0.22f)
                        .rotateY(t * 0.28f)
                        .scale(earthRad * (1.85f + 0.25f * resBreath), 1.0f, earthRad * (1.85f + 0.25f * resBreath));
                Matrix4f vowRingParams = packMat4(t, 2.0f, 1.25f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), orbitRingBuffer, ORBIT_INDEX_COUNT, whiteTex, vowRingMv,
                        new Vector4f(vowR, vowG, vowB, earthOpacity * vowRes * 0.68f), vowRingParams);
            }

            renderPlanetSystem(
                    pass, skyRotationView, worldView,
                    earthTex, earthCloudsTex, null, 0.0f, EARTH.axialTiltRad(),
                    earthPos, earthRad, t * EARTH.spinSpeed(), EARTH.axialTiltRad(),
                    EARTH.planetKind(), eGlow,
                    eAtmosR, eAtmosG, eAtmosB,
                    earthOpacity, t
            );
        }
        float moonBirth = easeOutCubic(smoothstep(14.5f, 16.6f, t));
        if (moonBirth > 0.01f) {
            float moonAngle = 2.4f + t * 0.24f;
            float moonDist = Mth.lerp(moonBirth, 4.2f, 7.2f);
            if (orbitTrackVis > 0.015f) {
                Matrix4f moonOrbitMv = new Matrix4f(worldView)
                        .translate(earthPos.x, earthPos.y, earthPos.z)
                        .rotateX(0.09f)
                        .scale(moonDist, 1.0f, moonDist);
                Matrix4f moonRingParams = packMat4(t, 2.0f, 0.72f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), orbitRingBuffer, ORBIT_INDEX_COUNT, whiteTex,
                        moonOrbitMv, new Vector4f(0.72f, 0.84f, 1.0f, orbitTrackVis * moonBirth * 0.22f), moonRingParams);
            }
            Vector3f moonPos = new Vector3f(
                    earthPos.x + Mth.cos(moonAngle) * moonDist,
                    earthPos.y + Mth.sin(moonAngle * 0.7f) * 0.9f,
                    earthPos.z + Mth.sin(moonAngle) * moonDist
            );
            renderPlanetSystem(pass, skyRotationView, worldView, moonTex, null, null, 0.0f, 0.0f,
                    moonPos, 0.98f * moonBirth, t * 0.03f, 0.08f, 2.0f, 0.15f * (1.0f - moonBirth), 0.8f, 0.8f, 0.9f,
                    solarSystemVis * smoothstep(0.0f, 0.25f, moonBirth), t);
        }

        renderAnimatedOrbitPlanet(pass, skyRotationView, worldView, MARS, marsTex, null, null, 0.0f,
                birthStarts[3], birthDurs[3], solarSystemVis, t);
        renderAnimatedOrbitPlanet(pass, skyRotationView, worldView, JUPITER, jupiterTex, null, null, 0.0f,
                birthStarts[4], birthDurs[4], solarSystemVis, t);

        float saturnRingGrow = easeOutCubic(smoothstep(birthStarts[5] + 0.65f, birthStarts[5] + birthDurs[5] + 0.55f, t));
        renderAnimatedOrbitPlanet(pass, skyRotationView, worldView, SATURN, saturnTex, null,
                saturnRingGrow > 0.02f ? saturnRingsTex : null, 2.38f * saturnRingGrow,
                birthStarts[5], birthDurs[5], solarSystemVis, t);

        float uranusRingGrow = easeOutCubic(smoothstep(birthStarts[6] + 0.45f, birthStarts[6] + birthDurs[6] + 0.35f, t));
        renderAnimatedOrbitPlanet(pass, skyRotationView, worldView, URANUS, uranusTex, null,
                uranusRingGrow > 0.02f ? uranusRingsTex : null, 1.85f * uranusRingGrow,
                birthStarts[6], birthDurs[6], solarSystemVis, t);

        renderAnimatedOrbitPlanet(pass, skyRotationView, worldView, NEPTUNE, neptuneTex, null, null, 0.0f,
                birthStarts[7], birthDurs[7], solarSystemVis, t);

        float ninthBeltGrow = easeOutCubic(smoothstep(birthStarts[8] + 0.45f, birthStarts[8] + birthDurs[8] + 0.45f, t));
        Vector3f p9Pos = renderAnimatedOrbitPlanet(pass, skyRotationView, worldView, NINTH_PLANET, ninthPlanetTex, ninthHazeTex,
                ninthBeltGrow > 0.02f ? ninthBeltTex : null, 2.15f * ninthBeltGrow,
                birthStarts[8], birthDurs[8], solarSystemVis, t);
        if (ninthBeltGrow > 0.05f && !descentStarted) {
            float p9Pulse = 0.82f + 0.18f * Mth.sin(t * 2.6f);
            Matrix4f p9AuraMv = billboardMatrix(worldView, p9Pos.x, p9Pos.y, p9Pos.z,
                    NINTH_PLANET.bodyRadius() * 4.2f * p9Pulse, NINTH_PLANET.bodyRadius() * 4.2f * p9Pulse, t * 0.08f);
            Matrix4f p9Params = packMat4(t, 2.0f, 1.0f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, QUAD_INDEX_COUNT, whiteTex, p9AuraMv,
                    new Vector4f(0.28f, 0.78f, 1.0f, solarSystemVis * ninthBeltGrow * 0.36f), p9Params);
        }

        // 5. Scene 5 Layered Atmospheric Reentry Plasma Veil & Dual-Speed Spark Streams
        if (descentStarted) {
            float p = Mth.clamp(postSec / ClientCosmicVisionState.SCENE_5_DURATION_SEC, 0.0f, 1.0f);
            float upperIonGlow = smoothstep(0.08f, 0.30f, p) * (1.0f - smoothstep(0.42f, 0.72f, p));
            float thermalPlasma = smoothstep(0.18f, 0.44f, p);
            if (upperIonGlow > 0.01f) {
                float ionScale = 2.6f + p * 1.4f;
                Matrix4f ionMv = new Matrix4f().translate(0.0f, 0.0f, -2.25f).rotateZ(postSec * 0.28f).scale(ionScale, ionScale, 1.0f);
                Matrix4f ionParams = packMat4(t, 2.0f, 0.92f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, QUAD_INDEX_COUNT, whiteTex, ionMv,
                        new Vector4f(0.44f, 0.80f, 1.0f, upperIonGlow * 0.38f), ionParams);
            }
            if (thermalPlasma > 0.01f) {
                float plasmaScale = 2.15f + p * 1.55f;
                Matrix4f plasmaMv = new Matrix4f().translate(0.0f, 0.0f, -1.65f).rotateZ(-postSec * 0.36f).scale(plasmaScale, plasmaScale, 1.0f);
                Matrix4f plasmaParams = packMat4(t + 4.0f, 0.0f, 0.78f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, QUAD_INDEX_COUNT, whiteTex, plasmaMv,
                        new Vector4f(1.0f, 0.82f, 0.46f, thermalPlasma * 0.44f), plasmaParams);
            }

            float sparkFade = smoothstep(0.12f, 0.36f, p);
            if (sparkFade > 0.01f) {
                float cycleA = (postSec * 23.0f) % 12.0f;
                Matrix4f sparkMvA = new Matrix4f().translate(0.0f, 0.0f, cycleA).scale(1.0f + p * 0.5f, 1.0f + p * 0.5f, 1.65f);
                Matrix4f paramsA = packMat4(t, 2.0f, 1.65f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), entrySparksBuffer, ENTRY_SPARK_COUNT * 6, whiteTex, sparkMvA,
                        new Vector4f(1.0f, 0.90f, 0.66f, sparkFade * 0.95f), paramsA);

                float cycleB = ((postSec * 14.5f) + 5.5f) % 12.0f;
                Matrix4f sparkMvB = new Matrix4f().translate(0.0f, 0.0f, cycleB).rotateZ(1.05f).scale(1.45f + p * 0.45f, 1.45f + p * 0.45f, 1.35f);
                Matrix4f paramsB = packMat4(t + 9.0f, 2.0f, 1.25f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), entrySparksBuffer, ENTRY_SPARK_COUNT * 6, whiteTex, sparkMvB,
                        new Vector4f(1.0f, 0.68f, 0.34f, sparkFade * 0.56f), paramsB);
            }
        }
    }

    private static float easeOutCubic(float u) {
        float c = Mth.clamp(u, 0.0f, 1.0f);
        float inv = 1.0f - c;
        return 1.0f - inv * inv * inv;
    }

    private static Vector3f renderAnimatedOrbitPlanet(
            GfxBridge.GfxPass pass,
            Matrix4f skyRotationView,
            Matrix4f worldView,
            OrbitBody body,
            AbstractTexture surfaceTex,
            AbstractTexture cloudTex,
            AbstractTexture ringTex,
            float ringRadiusScale,
            float birthStartSec,
            float birthDurationSec,
            float solarSystemVis,
            float t
    ) {
        Vector3f pos = getOrbitPosition(body, t);
        float rawProgress = smoothstep(birthStartSec, birthStartSec + birthDurationSec, t);
        if (rawProgress <= 0.008f) {
            return pos;
        }
        float growth = easeOutCubic(rawProgress);
        float opacity = solarSystemVis * smoothstep(0.0f, 0.28f, rawProgress);
        float birthShimmer = (1.0f - rawProgress) * 0.55f;
        float animatedRadius = body.bodyRadius() * (0.08f + 0.92f * growth);
        renderPlanetSystem(
                pass, skyRotationView, worldView,
                surfaceTex, cloudTex, ringTex, ringRadiusScale, body.axialTiltRad(),
                pos, animatedRadius, t * body.spinSpeed(), body.axialTiltRad(),
                body.planetKind(), body.glowStrength() + birthShimmer,
                body.atmosR(), body.atmosG(), body.atmosB(),
                opacity, t
        );
        return pos;
    }

    private static void renderWorldTransitionEmbers(RenderTarget mainTarget, float postSec, float t) {
        float span = Math.max(0.5f, ClientCosmicVisionState.SCENE_5_DURATION_SEC - 2.85f);
        float p = Mth.clamp((postSec - 2.85f) / span, 0.0f, 1.0f);
        float alpha = (1.0f - p) * 0.78f;
        if (alpha <= 0.02f) {
            return;
        }
        AbstractTexture whiteTex = CosmicTextures.get(CosmicTextures.WHITE_PIXEL);

        Minecraft mc = Minecraft.getInstance();
        float baseFov = mc != null ? mc.options.fov().get() : 70.0f;
        float fovDeg = Mth.clamp(baseFov + ClientCosmicVisionState.getFovWarpDelta(), 26.0f, 118.0f);
        COSMIC_PROJECTION.setupPerspective(0.05f, 400.0f, fovDeg, (float) mainTarget.width, (float) mainTarget.height);
        GfxBridge.backupAndSetProjection(GfxBridge.getProjectionBuffer(COSMIC_PROJECTION_BUFFER, COSMIC_PROJECTION), ProjectionType.PERSPECTIVE);
        try {
            try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                    () -> "SecretFire Reentry Embers",
                    mainTarget.getColorTextureView(),
                    Optional.empty(),
                    mainTarget.getDepthTextureView(),
                    OptionalDouble.empty()
            )) {
                if (pass == null) {
                    return;
                }
                float afterglowAlpha = (1.0f - smoothstep(0.0f, 0.72f, p)) * 0.38f;
                if (afterglowAlpha > 0.01f) {
                    Matrix4f veilMv = new Matrix4f().translate(0.0f, 0.0f, -1.8f).scale(2.6f, 2.6f, 1.0f);
                    Matrix4f veilParams = packMat4(t, 2.0f, 0.85f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                    drawFxMesh(pass, FX_OVERLAY_PIPELINE, unitQuadBuffer, QUAD_INDEX_COUNT, whiteTex, veilMv,
                            new Vector4f(1.0f, 0.86f, 0.54f, afterglowAlpha), veilParams);
                }

                float cycle = (postSec * 18.0f) % 12.0f;
                Matrix4f sparkMv = new Matrix4f().translate(0.0f, 0.0f, cycle).scale(1.35f, 1.35f, 1.5f);
                Matrix4f params = packMat4(t, 2.0f, 1.4f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                drawFxMesh(pass, FX_OVERLAY_PIPELINE, entrySparksBuffer, ENTRY_SPARK_COUNT * 6, whiteTex, sparkMv,
                        new Vector4f(1.0f, 0.88f, 0.56f, alpha), params);
            }
        } finally {
            GfxBridge.restoreProjection();
        }
    }

    private static void renderSunWithCorona(
            GfxBridge.GfxPass pass,
            Matrix4f worldView,
            AbstractTexture whiteTex,
            Vector3f sunPos,
            float radius,
            float opacity,
            float t
    ) {
        Matrix4f sunMv = new Matrix4f(worldView)
                .translate(sunPos.x, sunPos.y, sunPos.z)
                .rotateY(t * 0.045f)
                .scale(radius);
        Matrix4f sunParams = packMat4(t, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

        pass.setPipeline(SUN_PIPELINE.select());
        pass.bindDefaultUniforms();
        pass.setDynamicTransforms(
                sunMv,
                new Vector4f(1.0f, 1.0f, 1.0f, opacity),
                new Vector3f(0.0f, 0.0f, 0.0f),
                sunParams
        );
        pass.setVertexBuffer(0, sphereBuffer);
        pass.setQuadIndexBuffer(SPHERE_INDEX_COUNT);
        pass.drawIndexed(SPHERE_INDEX_COUNT, 1, 0, 0, 0);

        // 1. Wide Outer Solar Atmospheric Scatter Halo (heliocentric scale depth)
        float outerHaloSize = radius * 4.85f;
        Matrix4f outerHaloMv = billboardMatrix(worldView, sunPos.x, sunPos.y, sunPos.z, outerHaloSize, outerHaloSize, -t * 0.009f);
        Matrix4f outerHaloParams = packMat4(t, 2.0f, 0.52f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, QUAD_INDEX_COUNT, whiteTex, outerHaloMv,
                new Vector4f(1.0f, 0.58f, 0.18f, opacity * 0.24f), outerHaloParams);

        // 2. Primary Magnetic Streamer & Prominence Corona
        float coronaSize = radius * 3.15f;
        Matrix4f coronaMv = billboardMatrix(worldView, sunPos.x, sunPos.y, sunPos.z, coronaSize, coronaSize, t * 0.022f);
        Matrix4f coronaParams = packMat4(t, 0.0f, 0.78f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, QUAD_INDEX_COUNT, whiteTex, coronaMv,
                new Vector4f(1.0f, 0.82f, 0.48f, opacity * 0.34f), coronaParams);

        // 3. Counter-Rotating Inner Chromosphere Flare Filaments
        float innerFlareSize = radius * 1.95f;
        float flarePulse = 0.92f + 0.08f * Mth.sin(t * 2.3f);
        Matrix4f innerFlareMv = billboardMatrix(worldView, sunPos.x, sunPos.y, sunPos.z, innerFlareSize, innerFlareSize, -t * 0.036f + 0.78f);
        Matrix4f innerFlareParams = packMat4(t + 6.4f, 0.0f, 0.62f * flarePulse, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        drawFxMesh(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, QUAD_INDEX_COUNT, whiteTex, innerFlareMv,
                new Vector4f(1.0f, 0.90f, 0.68f, opacity * 0.22f), innerFlareParams);
    }

    private static void renderPlanetSystem(
            GfxBridge.GfxPass pass,
            Matrix4f skyRotationView,
            Matrix4f worldView,
            AbstractTexture surfaceTex,
            AbstractTexture cloudTex,
            AbstractTexture ringTex,
            float ringRadiusScale,
            float ringTiltRad,
            Vector3f planetPos,
            float radius,
            float spinRad,
            float axialTiltRad,
            float planetKind,
            float glowStrength,
            float atmosR, float atmosG, float atmosB,
            float opacity,
            float t
    ) {
        Vector3f worldToSun = new Vector3f(SOLAR_CENTER).sub(planetPos).normalize();
        Vector3f viewToSun = skyRotationView.transformDirection(worldToSun, new Vector3f()).normalize();

        // 1. Solid Multi-Biome Sphere Surface + Lighting
        Matrix4f surfMv = new Matrix4f(worldView)
                .translate(planetPos.x, planetPos.y, planetPos.z)
                .rotateZ(axialTiltRad)
                .rotateY(spinRad)
                .scale(radius);
        Matrix4f surfParams = packMat4(
                t, 0.0f, planetKind, glowStrength,
                atmosR, atmosG, atmosB, 1.0f,
                0, 0, 0, 0, 0, 0, 0, 0
        );
        drawPlanetMesh(pass, PLANET_SOLID_PIPELINE.select(), sphereBuffer, SPHERE_INDEX_COUNT, surfaceTex, surfMv, viewToSun,
                new Vector4f(1.0f, 1.0f, 1.0f, opacity), surfParams);

        // 2. Rotating Cloud Layer (Earth)
        if (cloudTex != null) {
            Matrix4f cloudMv = new Matrix4f(worldView)
                    .translate(planetPos.x, planetPos.y, planetPos.z)
                    .rotateZ(axialTiltRad)
                    .rotateY(spinRad * 1.38f + 0.45f)
                    .scale(radius * 1.018f);
            Matrix4f cloudParams = packMat4(
                    t, 1.0f, planetKind, glowStrength,
                    atmosR, atmosG, atmosB, 1.0f,
                    0, 0, 0, 0, 0, 0, 0, 0
            );
            drawPlanetMesh(pass, PLANET_CLOUDS_PIPELINE.select(), sphereBuffer, SPHERE_INDEX_COUNT, cloudTex, cloudMv, viewToSun,
                    new Vector4f(1.0f, 1.0f, 1.0f, opacity * 0.94f), cloudParams);
        }

        // 3. 3D Outer Atmosphere Rim Shell
        if (glowStrength > 0.01f) {
            Matrix4f atmosMv = new Matrix4f(worldView)
                    .translate(planetPos.x, planetPos.y, planetPos.z)
                    .scale(radius * 1.11f);
            Matrix4f atmosParams = packMat4(
                    t, 2.0f, planetKind, glowStrength,
                    atmosR, atmosG, atmosB, 1.0f,
                    0, 0, 0, 0, 0, 0, 0, 0
            );
            drawPlanetMesh(pass, PLANET_ATMOS_PIPELINE.select(), sphereBuffer, SPHERE_INDEX_COUNT, surfaceTex, atmosMv, viewToSun,
                    new Vector4f(1.0f, 1.0f, 1.0f, opacity), atmosParams);
        }

        // 4. 3D Tilted Planetary Rings (Saturn & Uranus)
        if (ringTex != null && ringRadiusScale > 1.0f) {
            float ringOuter = radius * ringRadiusScale;
            Matrix4f ringMv = new Matrix4f(worldView)
                    .translate(planetPos.x, planetPos.y, planetPos.z)
                    .rotateZ(ringTiltRad)
                    .rotateX(0.18f)
                    .scale(ringOuter, 1.0f, ringOuter);
            Matrix4f ringParams = packMat4(
                    t, 3.0f, planetKind, glowStrength,
                    atmosR, atmosG, atmosB, 1.0f,
                    0, 0, 0, 0, 0, 0, 0, 0
            );
            drawPlanetMesh(pass, PLANET_RING_PIPELINE.select(), xzRingQuadBuffer, QUAD_INDEX_COUNT, ringTex, ringMv, viewToSun,
                    new Vector4f(1.0f, 1.0f, 1.0f, opacity), ringParams);
        }
    }

    private static void drawPlanetMesh(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxPipeline pipeline,
            GfxBridge.GfxBuffer vertexBuf,
            int indexCount,
            AbstractTexture tex,
            Matrix4f modelView,
            Vector3f viewSunDir,
            Vector4f colorModulator,
            Matrix4f params
    ) {
        pass.setPipeline(pipeline);
        pass.bindDefaultUniforms();
        if (tex != null) {
            pass.bindTexture("Sampler0", tex, true);
        }
        pass.setDynamicTransforms(modelView, colorModulator, viewSunDir, params);
        pass.setVertexBuffer(0, vertexBuf);
        pass.setQuadIndexBuffer(indexCount);
        pass.drawIndexed(indexCount, 1, 0, 0, 0);
    }

    private static void drawFxMesh(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxPipeline pipeline,
            GfxBridge.GfxBuffer vertexBuf,
            int indexCount,
            AbstractTexture tex,
            Matrix4f modelView,
            Vector4f colorModulator,
            Matrix4f params
    ) {
        pass.setPipeline(pipeline);
        pass.bindDefaultUniforms();
        if (tex != null) {
            pass.bindTexture("Sampler0", tex, true);
        }
        pass.setDynamicTransforms(modelView, colorModulator, new Vector3f(0.0f, 0.0f, 0.0f), params);
        pass.setVertexBuffer(0, vertexBuf);
        pass.setQuadIndexBuffer(indexCount);
        pass.drawIndexed(indexCount, 1, 0, 0, 0);
    }

    private static Matrix4f billboardMatrix(
            Matrix4f worldView,
            float worldX, float worldY, float worldZ,
            float scaleX, float scaleY,
            float rollRad
    ) {
        Vector3f viewCenter = worldView.transformPosition(worldX, worldY, worldZ, new Vector3f());
        return new Matrix4f()
                .translate(viewCenter)
                .rotateZ(rollRad)
                .scale(scaleX, scaleY, 1.0f);
    }

    static Vector3f getOrbitPosition(OrbitBody body, float t) {
        float angle = body.baseAngleRad() + t * body.angularSpeed();
        float xLocal = Mth.cos(angle) * body.orbitRadius();
        float zLocal = Mth.sin(angle) * body.orbitRadius();
        float yLocal = Mth.sin(angle) * Mth.sin(body.inclRad()) * body.orbitRadius();
        return new Vector3f(
                SOLAR_CENTER.x + xLocal,
                SOLAR_CENTER.y + yLocal,
                SOLAR_CENTER.z + zLocal
        );
    }

    private static Vector3f computeEarthShowcaseCamPos(Vector3f earthPos, float t) {
        Vector3f toSun = new Vector3f(SOLAR_CENTER).sub(earthPos).normalize();
        Vector3f sideTangent = new Vector3f(-toSun.z, 0.0f, toSun.x).normalize();
        // Scene 3: sunlit ~48 deg diagonal framing Earth + Clouds + Moon.
        // Scene 4 (33..45s): gentle orbital glide above Earth's horizon for the Vow choice.
        float scene4Orbit = smoothstep(32.5f, 36.5f, t);
        float orbitDrift = (t - 32.5f) * 0.056f * scene4Orbit;
        float cosD = Mth.cos(orbitDrift);
        float sinD = Mth.sin(orbitDrift);
        Vector3f rotToSun = new Vector3f(toSun).mul(cosD).fma(sinD, sideTangent);
        Vector3f rotSide = new Vector3f(sideTangent).mul(cosD).fma(-sinD, toSun);
        float zeroGBob = 0.14f * Mth.sin(t * 0.55f);
        return new Vector3f(earthPos)
                .fma(4.8f - 0.42f * scene4Orbit, rotToSun)
                .fma(7.8f + 0.65f * scene4Orbit, rotSide)
                .add(0.0f, 1.85f + 0.95f * scene4Orbit + zeroGBob, 0.0f);
    }

    private static float computeCameraBankRad(float t, float postSec, boolean descentStarted) {
        if (descentStarted) {
            float p = Mth.clamp(postSec / ClientCosmicVisionState.SCENE_5_DURATION_SEC, 0.0f, 1.0f);
            // Anticipation lean (-0.6 deg) followed by sweeping plunge tilt (+3.4 deg) and damped settle
            float anticipation = p < 0.18f ? -Mth.sin((p / 0.18f) * Mth.PI) * (float) Math.toRadians(0.65) : 0.0f;
            float swell = easeInOutCubic(smoothstep(0.08f, 0.46f, p)) * (1.0f - easeInOutCubic(smoothstep(0.70f, 0.98f, p)));
            float settleFollow = p > 0.72f ? (float) Math.toRadians(0.45) * Mth.sin((p - 0.72f) * 14.0f) * (1.0f - smoothstep(0.72f, 1.0f, p)) : 0.0f;
            return anticipation + (float) Math.toRadians(3.3) * swell + settleFollow;
        }
        float floatIdle = 0.012f * Mth.sin(t * 0.42f) * (1.0f - easeInOutCubic(smoothstep(21.0f, 26.0f, t)));
        float nebulaBank = (float) Math.toRadians(3.4)
                * easeInOutCubic(smoothstep(7.5f, 10.5f, t))
                * (1.0f - easeInOutCubic(smoothstep(15.5f, 19.5f, t)))
                * Mth.sin((t - 7.5f) * 0.55f);
        float eclipticBank = (float) Math.toRadians(-4.0)
                * easeInOutCubic(smoothstep(16.0f, 20.5f, t))
                * (1.0f - easeInOutCubic(smoothstep(21.5f, 25.8f, t)));
        float earthLockBank = (float) Math.toRadians(1.6)
                * smoothstep(23.5f, 26.5f, t)
                * (1.0f - smoothstep(28.5f, 32.0f, t));
        return floatIdle + nebulaBank + eclipticBank + earthLockBank;
    }

    private static Vector3f computeContinuousCameraPosition(
            float t, float postSec, boolean descentStarted, Vector3f earthPos
    ) {
        if (descentStarted) {
            float p = Mth.clamp(postSec / ClientCosmicVisionState.SCENE_5_DURATION_SEC, 0.0f, 1.0f);
            // Motion-design anticipation pullback before ease-in-out quintic atmospheric plunge
            float pullback = p < 0.15f ? -0.055f * Mth.sin((p / 0.15f) * Mth.PI) : 0.0f;
            float plungeEase = easeInOutQuint(smoothstep(0.03f, 0.88f, p));
            float travel = pullback + plungeEase;
            Vector3f diveCenter = new Vector3f(earthPos).add(0.4f, 0.1f, 0.8f);
            Vector3f pos = new Vector3f(lastPreDescentCam).lerp(diveCenter, travel);
            // Subtle orbital arc offset during midpoint of plunge
            float arcBell = Mth.sin(Mth.clamp(plungeEase, 0.0f, 1.0f) * Mth.PI);
            pos.add(0.95f * arcBell, 0.55f * arcBell, -0.45f * arcBell);
            return pos;
        }

        float splineU = warpMasterSplineProgress(t);
        Vector3f splinePos = evalSpline(MASTER_CAM_TRACK, splineU);
        Vector3f earthShowcasePos = computeEarthShowcaseCamPos(earthPos, t);
        float blendToEarth = easeInOutQuint(smoothstep(20.5f, 25.5f, t));
        Vector3f blended = splinePos.lerp(earthShowcasePos, blendToEarth);
        // Perpendicular orbital arc during showcase lock-in + subtle gentle follow-through settle
        float showcaseArc = Mth.sin(blendToEarth * Mth.PI);
        blended.add(-2.4f * showcaseArc, 1.45f * showcaseArc, 1.1f * showcaseArc);
        return blended;
    }

    private static Vector3f computeContinuousLookTarget(
            float t, float postSec, boolean descentStarted, Vector3f earthPos
    ) {
        if (descentStarted) {
            float p = Mth.clamp(postSec / ClientCosmicVisionState.SCENE_5_DURATION_SEC, 0.0f, 1.0f);
            // Look leads position slightly (overlapping action / follow-through)
            float lookEase = easeInOutCubic(smoothstep(0.0f, 0.58f, p));
            return new Vector3f(lastPreDescentLook).lerp(earthPos, lookEase);
        }

        float splineU = warpMasterSplineProgress(t);
        Vector3f splineLook = evalSpline(MASTER_LOOK_TRACK, splineU);
        // Frame Earth slightly higher on viewport so lower UI never blocks Earth; drop look slightly more in Scene 4
        float scene4LookDrop = 0.25f * smoothstep(32.5f, 36.5f, t);
        Vector3f earthLookTarget = new Vector3f(earthPos).add(0.0f, -0.55f - scene4LookDrop, 0.0f);
        // Look trails/settles ~200ms softly behind camera position blend for organic follow-through
        float blendToEarth = easeInOutCubic(smoothstep(20.8f, 25.7f, t));
        return splineLook.lerp(earthLookTarget, blendToEarth);
    }

    private static float warpMasterSplineProgress(float t) {
        float linearU = Mth.clamp(t / 22.0f, 0.0f, 1.0f);
        // Blend gentle ease-in-out curve with monotonic progress so Scene 1-2 flows cleanly into Earth glide
        return Mth.lerp(0.32f, linearU, easeInOutCubic(linearU));
    }

    private static float easeInOutCubic(float t) {
        float c = Mth.clamp(t, 0.0f, 1.0f);
        return c < 0.5f ? 4.0f * c * c * c : 1.0f - (float) Math.pow(-2.0f * c + 2.0f, 3) * 0.5f;
    }

    private static float easeInOutQuint(float t) {
        float c = Mth.clamp(t, 0.0f, 1.0f);
        return c < 0.5f ? 16.0f * c * c * c * c * c : 1.0f - (float) Math.pow(-2.0f * c + 2.0f, 5) * 0.5f;
    }

    private static Vector3f evalSpline(Vector3f[] ctrl, float t) {
        int spans = ctrl.length - 3;
        float scaled = Mth.clamp(t, 0.0f, 1.0f) * spans;
        int idx = Math.min(spans - 1, Math.max(0, (int) scaled));
        float u = scaled - idx;
        Vector3f p0 = ctrl[idx];
        Vector3f p1 = ctrl[idx + 1];
        Vector3f p2 = ctrl[idx + 2];
        Vector3f p3 = ctrl[idx + 3];
        float u2 = u * u;
        float u3 = u2 * u;

        float x = 0.5f * ((2.0f * p1.x)
                + (-p0.x + p2.x) * u
                + (2.0f * p0.x - 5.0f * p1.x + 4.0f * p2.x - p3.x) * u2
                + (-p0.x + 3.0f * p1.x - 3.0f * p2.x + p3.x) * u3);
        float y = 0.5f * ((2.0f * p1.y)
                + (-p0.y + p2.y) * u
                + (2.0f * p0.y - 5.0f * p1.y + 4.0f * p2.y - p3.y) * u2
                + (-p0.y + 3.0f * p1.y - 3.0f * p2.y + p3.y) * u3);
        float z = 0.5f * ((2.0f * p1.z)
                + (-p0.z + p2.z) * u
                + (2.0f * p0.z - 5.0f * p1.z + 4.0f * p2.z - p3.z) * u2
                + (-p0.z + 3.0f * p1.z - 3.0f * p2.z + p3.z) * u3);
        return new Vector3f(x, y, z);
    }

    private static float mapVowType() {
        int chosen = ClientCosmicVisionState.getChosenChoice();
        if (chosen == 0 && ClientCosmicVisionState.isChoicesVisible()) {
            int hovered = ClientCosmicVisionState.getHoveredOption();
            if (hovered >= 1 && hovered <= 3) {
                return (float) hovered;
            }
        }
        if (chosen == 1 || "protector".equalsIgnoreCase(ClientCosmicVisionState.getExistingVow())) {
            return 1.0f;
        }
        if (chosen == 2 || "seeker".equalsIgnoreCase(ClientCosmicVisionState.getExistingVow())) {
            return 2.0f;
        }
        if (chosen == 3 || "wanderer".equalsIgnoreCase(ClientCosmicVisionState.getExistingVow())) {
            return 3.0f;
        }
        return 0.0f;
    }

    private static Matrix4f packMat4(
            float c0x, float c0y, float c0z, float c0w,
            float c1x, float c1y, float c1z, float c1w,
            float c2x, float c2y, float c2z, float c2w,
            float c3x, float c3y, float c3z, float c3w
    ) {
        return new Matrix4f()
                .setColumn(0, new Vector4f(c0x, c0y, c0z, c0w))
                .setColumn(1, new Vector4f(c1x, c1y, c1z, c1w))
                .setColumn(2, new Vector4f(c2x, c2y, c2z, c2w))
                .setColumn(3, new Vector4f(c3x, c3y, c3z, c3w));
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / (e1 - e0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static synchronized void ensureGeometryBuilt() {
        if (buffersBuilt) {
            return;
        }
        if (skyBoxBuffer == null) skyBoxBuffer = buildSkyboxBuffer();
        if (sphereBuffer == null) sphereBuffer = buildOutwardSphereBuffer("SecretFire Shader Sphere");
        if (unitQuadBuffer == null) unitQuadBuffer = buildUnitQuadBuffer();
        if (xzRingQuadBuffer == null) xzRingQuadBuffer = buildXzRingQuadBuffer();
        if (orbitRingBuffer == null) orbitRingBuffer = buildOrbitRingBuffer();
        if (asteroidBeltBuffer == null) asteroidBeltBuffer = buildAsteroidBeltBuffer(55717L);
        if (voidDustBuffer == null) voidDustBuffer = buildVoidDustBuffer(99013L);
        if (entrySparksBuffer == null) entrySparksBuffer = buildEntrySparksBuffer(44197L);
        buffersBuilt = true;
        prewarmStage = Math.max(prewarmStage, 8);
    }

    private static GfxBridge.GfxBuffer buildSkyboxBuffer() {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                24 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(byteBuilder, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        builder.addVertex(-1.0f,  1.0f, -1.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f, -1.0f, -1.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f, -1.0f, -1.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f,  1.0f, -1.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);

        builder.addVertex( 1.0f,  1.0f,  1.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f, -1.0f,  1.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f, -1.0f,  1.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f,  1.0f,  1.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);

        builder.addVertex(-1.0f,  1.0f,  1.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f, -1.0f,  1.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f, -1.0f, -1.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f,  1.0f, -1.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);

        builder.addVertex( 1.0f,  1.0f, -1.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f, -1.0f, -1.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f, -1.0f,  1.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f,  1.0f,  1.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);

        builder.addVertex(-1.0f,  1.0f,  1.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f,  1.0f, -1.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f,  1.0f, -1.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f,  1.0f,  1.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);

        builder.addVertex(-1.0f, -1.0f, -1.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f, -1.0f,  1.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f, -1.0f,  1.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f, -1.0f, -1.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);

        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Shader Skybox", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildOutwardSphereBuffer(String label) {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                SPHERE_LON * SPHERE_LAT * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(byteBuilder, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int lat = 0; lat < SPHERE_LAT; lat++) {
            float v0 = lat / (float) SPHERE_LAT;
            float v1 = (lat + 1) / (float) SPHERE_LAT;
            float phi0 = (v0 - 0.5f) * Mth.PI;
            float phi1 = (v1 - 0.5f) * Mth.PI;
            for (int lon = 0; lon < SPHERE_LON; lon++) {
                float u0 = lon / (float) SPHERE_LON;
                float u1 = (lon + 1) / (float) SPHERE_LON;
                float theta0 = u0 * Mth.TWO_PI;
                float theta1 = u1 * Mth.TWO_PI;

                emitSphereVertex(builder, phi1, theta0, u0, 1.0f - v1);
                emitSphereVertex(builder, phi0, theta0, u0, 1.0f - v0);
                emitSphereVertex(builder, phi0, theta1, u1, 1.0f - v0);
                emitSphereVertex(builder, phi1, theta1, u1, 1.0f - v1);
            }
        }
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer(label, mesh.vertexBuffer());
        }
    }

    private static void emitSphereVertex(BufferBuilder builder, float phi, float theta, float u, float v) {
        float nx = Mth.cos(phi) * Mth.sin(theta);
        float ny = Mth.sin(phi);
        float nz = Mth.cos(phi) * Mth.cos(theta);
        builder.addVertex(nx, ny, nz).setUv(u, v).setColor(255, 255, 255, 255);
    }

    private static GfxBridge.GfxBuffer buildUnitQuadBuffer() {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize());
        BufferBuilder builder = GfxBridge.newBufferBuilder(byteBuilder, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        builder.addVertex(-1.0f,  1.0f, 0.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f, -1.0f, 0.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f, -1.0f, 0.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f,  1.0f, 0.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Shader Unit Quad", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildXzRingQuadBuffer() {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize());
        BufferBuilder builder = GfxBridge.newBufferBuilder(byteBuilder, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        builder.addVertex(-1.0f, 0.0f, -1.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f, 0.0f,  1.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f, 0.0f,  1.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex( 1.0f, 0.0f, -1.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Shader XZ Ring Quad", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildOrbitRingBuffer() {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                ORBIT_SEGMENTS * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(byteBuilder, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        float inner = 0.994f;
        float outer = 1.006f;
        for (int i = 0; i < ORBIT_SEGMENTS; i++) {
            float a0 = (i / (float) ORBIT_SEGMENTS) * Mth.TWO_PI;
            float a1 = ((i + 1) / (float) ORBIT_SEGMENTS) * Mth.TWO_PI;
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            builder.addVertex(c0 * inner, 0.0f, s0 * inner).setUv(0.5f, 0.0f).setColor(255, 255, 255, 255);
            builder.addVertex(c0 * outer, 0.0f, s0 * outer).setUv(0.5f, 1.0f).setColor(255, 255, 255, 255);
            builder.addVertex(c1 * outer, 0.0f, s1 * outer).setUv(0.5f, 1.0f).setColor(255, 255, 255, 255);
            builder.addVertex(c1 * inner, 0.0f, s1 * inner).setUv(0.5f, 0.0f).setColor(255, 255, 255, 255);
        }
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Orbit Track Ring", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildAsteroidBeltBuffer(long seed) {
        RandomSource random = RandomSource.create(seed);
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                ASTEROID_COUNT * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(byteBuilder, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int i = 0; i < ASTEROID_COUNT; i++) {
            float angle = random.nextFloat() * Mth.TWO_PI;
            float r = 56.5f + random.nextFloat() * 9.5f;
            float x = Mth.cos(angle) * r;
            float z = Mth.sin(angle) * r;
            float y = (random.nextFloat() - 0.5f) * 2.8f;
            float half = 0.14f + random.nextFloat() * 0.24f;
            int shade = 140 + random.nextInt(95);
            int warmth = Mth.clamp(shade - 18, 80, 255);
            builder.addVertex(x - half, y + half, z).setUv(0.0f, 0.0f).setColor(shade, warmth, warmth - 16, 210);
            builder.addVertex(x - half, y - half, z).setUv(0.0f, 1.0f).setColor(shade, warmth, warmth - 16, 210);
            builder.addVertex(x + half, y - half, z).setUv(1.0f, 1.0f).setColor(shade, warmth, warmth - 16, 210);
            builder.addVertex(x + half, y + half, z).setUv(1.0f, 0.0f).setColor(shade, warmth, warmth - 16, 210);
        }
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Asteroid Belt", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildVoidDustBuffer(long seed) {
        RandomSource random = RandomSource.create(seed);
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                VOID_DUST_COUNT * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(byteBuilder, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int i = 0; i < VOID_DUST_COUNT; i++) {
            float x = (random.nextFloat() - 0.5f) * 28.0f;
            float y = (random.nextFloat() - 0.5f) * 18.0f;
            float z = -3.0f - random.nextFloat() * 18.0f;
            float half = 0.045f + random.nextFloat() * 0.04f;
            int a = 55 + random.nextInt(95);
            builder.addVertex(x - half, y + half, z).setUv(0.0f, 0.0f).setColor(225, 232, 255, a);
            builder.addVertex(x - half, y - half, z).setUv(0.0f, 1.0f).setColor(225, 232, 255, a);
            builder.addVertex(x + half, y - half, z).setUv(1.0f, 1.0f).setColor(225, 232, 255, a);
            builder.addVertex(x + half, y + half, z).setUv(1.0f, 0.0f).setColor(225, 232, 255, a);
        }
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Shader Void Dust", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildEntrySparksBuffer(long seed) {
        RandomSource random = RandomSource.create(seed);
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                ENTRY_SPARK_COUNT * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(byteBuilder, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int i = 0; i < ENTRY_SPARK_COUNT; i++) {
            float angle = random.nextFloat() * Mth.TWO_PI;
            float radius = 1.4f + random.nextFloat() * 3.8f;
            float x = Mth.cos(angle) * radius;
            float y = Mth.sin(angle) * radius;
            float z = -14.0f + random.nextFloat() * 13.0f;
            float halfW = 0.032f;
            float len = 0.55f + random.nextFloat() * 0.90f;
            int g = 190 + random.nextInt(60);
            int b = 75 + random.nextInt(155);
            builder.addVertex(x - halfW, y - halfW, z).setUv(0.0f, 0.0f).setColor(255, g, b, 245);
            builder.addVertex(x + halfW, y + halfW, z).setUv(1.0f, 0.0f).setColor(255, g, b, 245);
            builder.addVertex(x + halfW, y + halfW, z - len).setUv(1.0f, 1.0f).setColor(255, 130, 22, 0);
            builder.addVertex(x - halfW, y - halfW, z - len).setUv(0.0f, 1.0f).setColor(255, 130, 22, 0);
        }
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Shader Entry Sparks", mesh.vertexBuffer());
        }
    }
}
