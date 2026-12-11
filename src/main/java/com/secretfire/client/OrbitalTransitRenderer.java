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
 * Renders the continuous 3D interplanetary flight inside the GTA-style orbital transition:
 * - Smoothly reveals Low Earth Orbit beneath the receding clouds (no instant planet pop-in),
 * - Accelerates past Moon, Sun corona, Mars, and ringed Saturn with Milky Way, nebula veil, and warp star streaks,
 * - Smoothly approaches and dives toward Planet 9 (with its fractured basalt debris ring), or mirrors cleanly back to Earth.
 */
public final class OrbitalTransitRenderer {
    private static final GfxBridge.GfxPipeline VOID_BACKDROP_PIPELINE = GfxBridge.pipeline(
                    Identifier.fromNamespaceAndPath("secretfire", "pipeline/orbital_transit_backdrop"))
            .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_backdrop"))
            .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_backdrop"))
            .globals().projection().dynamicTransforms()
            .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
            .topology(GfxBridge.Topology.QUADS)
            .depth(GfxBridge.DepthOp.ALWAYS_PASS, false)
            .cull(false)
            .blend(GfxBridge.BlendMode.TRANSLUCENT)
            .build();

    private static final DualDepthPipeline PLANET_SOLID_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/orbital_transit_planet"),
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

    private static final DualDepthPipeline PLANET_OVERLAY_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/orbital_transit_overlay"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_planet"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/cosmic_planet"))
                    .globals().projection().dynamicTransforms().sampler0()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.ADDITIVE)
                    .build()
    );

    private static final DualDepthPipeline RING_TRANSLUCENT_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/orbital_transit_ring"),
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

    private static final DualDepthPipeline SUN_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/orbital_transit_sun"),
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

    private static final DualDepthPipeline FX_ADDITIVE_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/orbital_transit_fx"),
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
                    Identifier.fromNamespaceAndPath("secretfire", "pipeline/orbital_transit_fx_overlay"))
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
    private static final int RING_INDEX_COUNT = 6;
    private static final int ORBIT_SEGMENTS = 144;
    private static final int ORBIT_INDEX_COUNT = ORBIT_SEGMENTS * 6;
    private static final int ASTEROID_COUNT = 340;
    private static final int STAR_COUNT = 280;
    private static final int WARP_STREAK_COUNT = 320;

    private static GfxBridge.GfxBuffer sphereBuffer;
    private static GfxBridge.GfxBuffer ringQuadBuffer;
    private static GfxBridge.GfxBuffer unitQuadBuffer;
    private static GfxBridge.GfxBuffer warpStreaksBuffer;
    private static GfxBridge.GfxBuffer backdropDomeBuffer;
    private static GfxBridge.GfxBuffer orbitRingBuffer;
    private static GfxBridge.GfxBuffer asteroidBeltBuffer;
    private static int backdropDomeIndexCount = 0;
    private static ProjectionMatrixBuffer projMatrixBuf;
    private static Projection projection;
    private static boolean resourcesBuilt = false;
    private static int prewarmStage = 0;

    private OrbitalTransitRenderer() {
    }

    /**
     * Incrementally warms GPU buffers and compiled shader pipelines (1 item per idle tick)
     * so the first frame of the GTA orbital transition never stalls the render thread.
     */
    public static void prewarmStep() {
        if (prewarmStage >= 14 || !RenderSystem.isOnRenderThread()) {
            return;
        }
        switch (prewarmStage) {
            case 0 -> {
                ensureCoreObjects();
                if (sphereBuffer == null) sphereBuffer = buildSphereBuffer();
            }
            case 1 -> { if (ringQuadBuffer == null) ringQuadBuffer = buildRingQuadBuffer(); }
            case 2 -> { if (backdropDomeBuffer == null) backdropDomeBuffer = buildBackdropDomeBuffer(); }
            case 3 -> { if (unitQuadBuffer == null) unitQuadBuffer = buildUnitQuadBuffer(); }
            case 4 -> { if (warpStreaksBuffer == null) warpStreaksBuffer = buildWarpStreaksBuffer(); }
            case 5 -> { if (orbitRingBuffer == null) orbitRingBuffer = buildOrbitRingBuffer(); }
            case 6 -> {
                if (asteroidBeltBuffer == null) asteroidBeltBuffer = buildAsteroidBeltBuffer(55717L);
                resourcesBuilt = true;
            }
            case 7 -> GfxBridge.prewarmPipeline(VOID_BACKDROP_PIPELINE);
            case 8 -> GfxBridge.prewarmPipeline(PLANET_SOLID_PIPELINE.select());
            case 9 -> GfxBridge.prewarmPipeline(PLANET_OVERLAY_PIPELINE.select());
            case 10 -> GfxBridge.prewarmPipeline(RING_TRANSLUCENT_PIPELINE.select());
            case 11 -> GfxBridge.prewarmPipeline(SUN_PIPELINE.select());
            case 12 -> GfxBridge.prewarmPipeline(FX_ADDITIVE_PIPELINE.select());
            case 13 -> GfxBridge.prewarmPipeline(FX_OVERLAY_PIPELINE);
            default -> {
            }
        }
        prewarmStage++;
    }

    public static void onEndMain(LevelRenderContext context) {
        if (!ClientOrbitalTransitState.isActive() || IrisCompat.isShaderPackInUse()) {
            return;
        }
        renderTransit(GfxBridge.mainRenderTarget(context));
    }

    /** Iris path: onEndMain bails out under a shaderpack, so without this the transit was never drawn. */
    public static void renderPostIris(RenderTarget mainTarget) {
        if (!ClientOrbitalTransitState.isActive() || !IrisCompat.isRenderTargetValid(mainTarget)) {
            return;
        }
        renderTransit(mainTarget);
    }

    private static void renderTransit(RenderTarget target) {
        float alpha = ClientOrbitalTransitState.getSpaceBlend();
        if (alpha <= 0.004f) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || target == null) {
            return;
        }
        var colorView = target.getColorTextureView();
        var depthView = target.getDepthTextureView();
        if (colorView == null || depthView == null) {
            return;
        }
        CosmicTextures.ensureRegistered();
        ensureResources();
        if (!resourcesBuilt) {
            return;
        }

        int width = Math.max(1, target.width);
        int height = Math.max(1, target.height);

        float elapsed = ClientOrbitalTransitState.getElapsedSec();
        float span = ClientOrbitalTransitState.SPACE_FADE_OUT_END - ClientOrbitalTransitState.SPACE_FADE_IN_START;
        float rawU = Mth.clamp((elapsed - ClientOrbitalTransitState.SPACE_FADE_IN_START) / span, 0.0f, 1.0f);
        float glideU = smoothstep(0.0f, 1.0f, rawU);
        boolean toP9 = ClientOrbitalTransitState.isToPlanet9();

        // Live heliocentric positions matching CosmicVisionRenderer
        Vector3f solarCenter = CosmicVisionRenderer.SOLAR_CENTER;
        Vector3f earthPos = CosmicVisionRenderer.getOrbitPosition(CosmicVisionRenderer.EARTH, elapsed);
        Vector3f p9Pos = CosmicVisionRenderer.getOrbitPosition(CosmicVisionRenderer.NINTH_PLANET, elapsed);

        // Smooth C1 planetary departure -> solar ecliptic arc flyby -> destination approach
        Vector3f toSunFromEarth = new Vector3f(solarCenter).sub(earthPos).normalize();
        Vector3f sideEarth = new Vector3f(-toSunFromEarth.z, 0.0f, toSunFromEarth.x).normalize();
        Vector3f camEarthOrbit = new Vector3f(earthPos)
                .add(new Vector3f(toSunFromEarth).mul(6.5f))
                .add(new Vector3f(sideEarth).mul(6.5f))
                .add(0.0f, 4.5f, 0.0f);

        Vector3f toSunFromP9 = new Vector3f(solarCenter).sub(p9Pos).normalize();
        Vector3f sideP9 = new Vector3f(-toSunFromP9.z, 0.0f, toSunFromP9.x).normalize();
        Vector3f camP9Orbit = new Vector3f(p9Pos)
                .add(new Vector3f(toSunFromP9).mul(8.5f))
                .add(new Vector3f(sideP9).mul(7.5f))
                .add(0.0f, 6.0f, 0.0f);

        Vector3f camStart = toP9 ? camEarthOrbit : camP9Orbit;
        Vector3f camEnd = toP9 ? camP9Orbit : camEarthOrbit;
        Vector3f midControl = new Vector3f(
                solarCenter.x + (toP9 ? 28.0f : -28.0f),
                solarCenter.y + 42.0f,
                solarCenter.z + 24.0f
        );

        float invU = 1.0f - glideU;
        float arcSin = Mth.sin(glideU * Mth.PI);
        Vector3f camPos = new Vector3f(
                invU * invU * camStart.x + 2.0f * invU * glideU * midControl.x + glideU * glideU * camEnd.x,
                invU * invU * camStart.y + 2.0f * invU * glideU * midControl.y + glideU * glideU * camEnd.y,
                invU * invU * camStart.z + 2.0f * invU * glideU * midControl.z + glideU * glideU * camEnd.z
        );

        Vector3f lookEarth = new Vector3f(earthPos.x, earthPos.y - 0.3f, earthPos.z);
        Vector3f lookMid = new Vector3f(solarCenter.x, solarCenter.y, solarCenter.z);
        Vector3f lookP9 = new Vector3f(p9Pos.x, p9Pos.y - 0.3f, p9Pos.z);
        Vector3f lookStart = toP9 ? lookEarth : lookP9;
        Vector3f lookEnd = toP9 ? lookP9 : lookEarth;

        // Smooth gaze sweep: stay locked looking down at departure world initially, sweep cleanly across Solar system, lock onto destination world
        Vector3f lookAt;
        if (glideU < 0.42f) {
            float k = smoothstep(0.06f, 0.42f, glideU);
            lookAt = new Vector3f(lookStart).lerp(lookMid, k);
        } else {
            float k = smoothstep(0.42f, 0.86f, glideU);
            lookAt = new Vector3f(lookMid).lerp(lookEnd, k);
        }

        float bankRad = arcSin * (toP9 ? 0.14f : -0.14f) * Mth.cos((glideU - 0.5f) * 1.15f);
        Matrix4f viewMat = new Matrix4f()
                .rotateZ(bankRad)
                .lookAt(camPos, lookAt, new Vector3f(0.0f, 1.0f, 0.0f));
        Vector3f forwardDir = new Vector3f(lookAt).sub(camPos).normalize();
        Matrix4f skyRotView = new Matrix4f()
                .rotateZ(bankRad * 0.45f)
                .lookAt(new Vector3f(), forwardDir, new Vector3f(0.0f, 1.0f, 0.0f));

        // Mid-flight warp streaks + nebula tunnel swelling cleanly between planets and fading before orbital arrival
        float warpBell = smoothstep(0.12f, 0.38f, rawU) * (1.0f - smoothstep(0.60f, 0.88f, rawU));
        float nebulaBell = smoothstep(0.16f, 0.42f, rawU) * (1.0f - smoothstep(0.58f, 0.86f, rawU));
        float baseFov = mc.options.fov().get();
        float fovDeg = Mth.clamp(baseFov * 0.85f + 6.0f + warpBell * 8.0f, 55.0f, 78.0f);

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
        AbstractTexture p9Tex = CosmicTextures.get(CosmicTextures.NINTH_PLANET_HD);
        AbstractTexture p9BeltTex = CosmicTextures.get(CosmicTextures.NINTH_PLANET_BELT_HD);
        AbstractTexture p9HazeTex = CosmicTextures.get(CosmicTextures.NINTH_PLANET_HAZE_HD);

        projection.setupPerspective(0.15f, 900.0f, fovDeg, width, height);
        GfxBridge.GfxSlice projSlice = GfxBridge.getProjectionBuffer(projMatrixBuf, projection);
        GfxBridge.backupAndSetProjection(projSlice, ProjectionType.PERSPECTIVE);
        try {
            double clearDepth = GfxBridge.clearFarDepth(IrisCompat.isShaderPackInUse(), IrisCompat.isReverseZDuringShaders());
            try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                    () -> "SecretFire Orbital Interplanetary Glide",
                    colorView,
                    Optional.empty(),
                    depthView,
                    OptionalDouble.of(clearDepth)
            )) {
                if (pass == null) {
                    return;
                }
                pass.bindDefaultUniforms();

                Vector3f toSunWorld = new Vector3f(solarCenter).sub(camPos).normalize();
                float solarFacing = Mth.clamp(forwardDir.dot(toSunWorld), 0.0f, 1.0f);
                float reentryFactor = smoothstep(0.68f, 0.90f, rawU);

                // 1. Deep-space starfield + Milky Way river + mid-cruise nebula & relativistic warp streaks
                Matrix4f domeMv = new Matrix4f(skyRotView).scale(260.0f);
                pass.setPipeline(VOID_BACKDROP_PIPELINE);
                pass.bindDefaultUniforms();
                pass.setDynamicTransforms(
                        domeMv,
                        new Vector4f(1.0f, 1.0f, 1.0f, alpha),
                        new Vector3f(),
                        packColMat4(
                                elapsed, 2.5f + glideU * 1.8f, warpBell * 0.92f, 0.0f,
                                nebulaBell * 0.72f, 0.86f, reentryFactor * 0.78f, 1.30f,
                                0.0f, 0.56f * solarFacing + 0.16f, 0.28f * (1.0f - warpBell * 0.45f), 0.0f,
                                toSunWorld.x, toSunWorld.y, toSunWorld.z, 0.0f
                        )
                );
                pass.setVertexBuffer(0, backdropDomeBuffer);
                pass.setQuadIndexBuffer(backdropDomeIndexCount);
                pass.drawIndexed(backdropDomeIndexCount, 1, 0, 0, 0);

                // 1B. Volumetric Corridor Nebula Clouds flanking the heliocentric transit arc
                if (nebulaBell > 0.02f && unitQuadBuffer != null) {
                    drawCorridorNebulae(pass, viewMat, camStart, midControl, camEnd, nebulaBlueGold, nebulaTealEmber, alpha * nebulaBell, elapsed);
                }

                // 1C. Concentric 3D Orbit Rings around Sun (identical to CosmicVisionRenderer)
                if (orbitRingBuffer != null) {
                    Matrix4f ringParams = packColMat4(elapsed, 2.0f, 0.85f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                    for (CosmicVisionRenderer.OrbitBody body : CosmicVisionRenderer.ORBIT_BODIES) {
                        Matrix4f orbitMv = new Matrix4f(viewMat)
                                .translate(solarCenter.x, solarCenter.y, solarCenter.z)
                                .rotateX(body.inclRad())
                                .scale(body.orbitRadius(), 1.0f, body.orbitRadius());
                        boolean isEarth = body == CosmicVisionRenderer.EARTH;
                        boolean isNinth = body == CosmicVisionRenderer.NINTH_PLANET;
                        Vector4f orbitColor = isEarth
                                ? new Vector4f(0.38f, 0.76f, 1.0f, alpha * 0.44f)
                                : (isNinth
                                        ? new Vector4f(0.48f, 0.42f, 0.40f, alpha * 0.16f)
                                        : new Vector4f(0.88f, 0.76f, 0.54f, alpha * 0.24f));
                        submitMeshPass(pass, FX_ADDITIVE_PIPELINE.select(), orbitRingBuffer, ORBIT_INDEX_COUNT, whiteTex,
                                orbitMv, new Vector3f(), orbitColor, ringParams);
                    }
                }

                // 2. Central Boiling Solar Photosphere + Corona Flares
                drawSun(pass, viewMat, whiteTex, solarCenter, CosmicVisionRenderer.SUN_RADIUS, alpha, elapsed);

                // 2B. Revolving Asteroid Belt between Mars & Jupiter
                if (asteroidBeltBuffer != null) {
                    Matrix4f beltMv = new Matrix4f(viewMat)
                            .translate(solarCenter.x, solarCenter.y, solarCenter.z)
                            .rotateY(elapsed * 0.022f);
                    Matrix4f beltParams = packColMat4(elapsed, 2.0f, 1.15f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                    submitMeshPass(pass, FX_ADDITIVE_PIPELINE.select(), asteroidBeltBuffer, ASTEROID_COUNT * 6, whiteTex,
                            beltMv, new Vector3f(), new Vector4f(0.86f, 0.78f, 0.68f, alpha * 0.72f), beltParams);
                }

                // 3. Full Heliocentric Solar System: Mercury -> Venus -> Earth (+Moon) -> Mars -> Jupiter -> Saturn -> Uranus -> Neptune -> Planet 9
                drawOrbitBody(pass, viewMat, skyRotView, CosmicVisionRenderer.MERCURY, mercuryTex, null, null, alpha, elapsed);
                drawOrbitBody(pass, viewMat, skyRotView, CosmicVisionRenderer.VENUS, venusTex, null, null, alpha, elapsed);
                drawOrbitBody(pass, viewMat, skyRotView, CosmicVisionRenderer.EARTH, earthTex, earthCloudsTex, null, alpha, elapsed);

                // Dynamic Orbiting Moon + lunar track ring around Earth
                float moonDist = 5.4f;
                float moonAngle = 0.85f + elapsed * 0.19f;
                if (orbitRingBuffer != null) {
                    Matrix4f moonOrbitMv = new Matrix4f(viewMat)
                            .translate(earthPos.x, earthPos.y, earthPos.z)
                            .rotateX(0.09f)
                            .scale(moonDist, 1.0f, moonDist);
                    Matrix4f moonRingParams = packColMat4(elapsed, 2.0f, 0.72f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
                    submitMeshPass(pass, FX_ADDITIVE_PIPELINE.select(), orbitRingBuffer, ORBIT_INDEX_COUNT, whiteTex,
                            moonOrbitMv, new Vector3f(), new Vector4f(0.72f, 0.84f, 1.0f, alpha * 0.22f), moonRingParams);
                }
                Vector3f moonPos = new Vector3f(
                        earthPos.x + Mth.cos(moonAngle) * moonDist,
                        earthPos.y + Mth.sin(moonAngle * 0.7f) * 0.9f,
                        earthPos.z + Mth.sin(moonAngle) * moonDist
                );
                drawPlanet(pass, viewMat, skyRotView, moonTex, null, null, moonPos,
                        0.98f, elapsed * 0.03f, 0.08f, 2.0f, 0.8f, 0.8f, 0.9f, 0.0f, alpha, elapsed);

                drawOrbitBody(pass, viewMat, skyRotView, CosmicVisionRenderer.MARS, marsTex, null, null, alpha, elapsed);
                drawOrbitBody(pass, viewMat, skyRotView, CosmicVisionRenderer.JUPITER, jupiterTex, null, null, alpha, elapsed);
                drawOrbitBody(pass, viewMat, skyRotView, CosmicVisionRenderer.SATURN, saturnTex, null, saturnRingsTex, alpha, elapsed);
                drawOrbitBody(pass, viewMat, skyRotView, CosmicVisionRenderer.URANUS, uranusTex, null, uranusRingsTex, alpha, elapsed);
                drawOrbitBody(pass, viewMat, skyRotView, CosmicVisionRenderer.NEPTUNE, neptuneTex, null, null, alpha, elapsed);
                drawOrbitBody(pass, viewMat, skyRotView, CosmicVisionRenderer.NINTH_PLANET, p9Tex, p9HazeTex, p9BeltTex, alpha, elapsed);

                // 6. Blazing 3D Hyperspace Warp Streaks & Atmospheric Reentry Plasma Needles rushing past camera
                if (warpStreaksBuffer != null) {
                    drawWarpSpeedStreaks(pass, whiteTex, alpha, warpBell, reentryFactor, elapsed);
                }
            }
        } finally {
            GfxBridge.restoreProjection();
        }
    }

    private static void drawOrbitBody(
            GfxBridge.GfxPass pass,
            Matrix4f viewMat,
            Matrix4f skyRotView,
            CosmicVisionRenderer.OrbitBody body,
            AbstractTexture surfTex,
            AbstractTexture cloudTex,
            AbstractTexture ringTex,
            float alpha,
            float elapsed
    ) {
        Vector3f pos = CosmicVisionRenderer.getOrbitPosition(body, elapsed);
        drawPlanet(pass, viewMat, skyRotView, surfTex, cloudTex, ringTex, pos,
                body.bodyRadius(), elapsed * body.spinSpeed(), body.axialTiltRad(), body.planetKind(),
                body.atmosR(), body.atmosG(), body.atmosB(), body.glowStrength(), alpha, elapsed);
    }

    private static void drawCorridorNebulae(
            GfxBridge.GfxPass pass,
            Matrix4f viewMat,
            Vector3f camStart,
            Vector3f midControl,
            Vector3f camEnd,
            AbstractTexture nebulaA,
            AbstractTexture nebulaB,
            float visibility,
            float elapsed
    ) {
        for (int i = 0; i < 8; i++) {
            float u = 0.14f + (i / 7.0f) * 0.72f;
            float invU = 1.0f - u;
            float side = (i % 2 == 0) ? -1.0f : 1.0f;
            float bx = invU * invU * camStart.x + 2.0f * invU * u * midControl.x + u * u * camEnd.x;
            float by = invU * invU * camStart.y + 2.0f * invU * u * midControl.y + u * u * camEnd.y;
            float bz = invU * invU * camStart.z + 2.0f * invU * u * midControl.z + u * u * camEnd.z;
            float x = bx + side * (14.0f + (i % 3) * 5.0f);
            float y = by + ((i % 3) - 1) * 5.5f;
            Vector3f vc = viewMat.transformPosition(x, y, bz, new Vector3f());
            if (vc.z > -1.0f) {
                continue;
            }
            Matrix4f mv = new Matrix4f().translate(vc).rotateZ(i * 0.9f + elapsed * 0.08f).scale(16.0f, 16.0f, 1.0f);
            Matrix4f params = packColMat4(elapsed, 1.0f, 1.25f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            submitMeshPass(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, 6, i % 2 == 0 ? nebulaA : nebulaB, mv,
                    new Vector3f(), new Vector4f(1.0f, 1.0f, 1.0f, visibility * 0.42f), params);
        }
    }

    private static void drawWarpSpeedStreaks(
            GfxBridge.GfxPass pass,
            AbstractTexture whiteTex,
            float spaceAlpha,
            float warpBell,
            float reentryFactor,
            float elapsed
    ) {
        float streakAlpha = spaceAlpha * Math.max(0.28f, Math.max(warpBell * 0.95f, reentryFactor * 0.98f));
        if (streakAlpha <= 0.02f) {
            return;
        }
        float speedRate = Mth.lerp(Math.max(warpBell, reentryFactor), 12.0f, 34.0f);
        float cycleA = (elapsed * speedRate) % 14.0f;
        Matrix4f mvA = new Matrix4f().translate(0.0f, 0.0f, cycleA).scale(1.0f + reentryFactor * 0.35f, 1.0f + reentryFactor * 0.35f, 1.65f + warpBell * 1.15f);
        Matrix4f paramsA = packColMat4(elapsed, 2.0f, 1.85f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        float rA = Mth.lerp(reentryFactor, 0.62f, 1.00f);
        float gA = Mth.lerp(reentryFactor, 0.88f, 0.82f);
        float bA = Mth.lerp(reentryFactor, 1.00f, 0.44f);
        submitMeshPass(pass, FX_OVERLAY_PIPELINE, warpStreaksBuffer, WARP_STREAK_COUNT * 6, whiteTex, mvA,
                new Vector3f(), new Vector4f(rA, gA, bA, streakAlpha), paramsA);

        float cycleB = ((elapsed * speedRate * 0.72f) + 6.5f) % 14.0f;
        Matrix4f mvB = new Matrix4f().translate(0.0f, 0.0f, cycleB).rotateZ(1.1f).scale(1.42f, 1.42f, 1.45f + warpBell * 0.9f);
        Matrix4f paramsB = packColMat4(elapsed + 5.0f, 2.0f, 1.45f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        submitMeshPass(pass, FX_OVERLAY_PIPELINE, warpStreaksBuffer, WARP_STREAK_COUNT * 6, whiteTex, mvB,
                new Vector3f(), new Vector4f(1.0f, Mth.lerp(reentryFactor, 0.82f, 0.56f), Mth.lerp(reentryFactor, 0.52f, 0.20f), streakAlpha * 0.65f),
                paramsB);
    }

    private static void drawSun(
            GfxBridge.GfxPass pass,
            Matrix4f viewMat,
            AbstractTexture whiteTex,
            Vector3f pos,
            float radius,
            float alpha,
            float elapsed
    ) {
        Matrix4f mv = new Matrix4f(viewMat).translate(pos.x, pos.y, pos.z).rotateY(elapsed * 0.055f).scale(radius);
        Matrix4f sunParams = packColMat4(elapsed, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        submitMeshPass(pass, SUN_PIPELINE.select(), sphereBuffer, SPHERE_INDEX_COUNT, null, mv,
                new Vector3f(), new Vector4f(1.0f, 1.0f, 1.0f, alpha), sunParams);

        if (unitQuadBuffer != null) {
            Vector3f vc = viewMat.transformPosition(pos.x, pos.y, pos.z, new Vector3f());
            if (vc.z < -0.5f) {
                Matrix4f outerMv = new Matrix4f().translate(vc).rotateZ(-elapsed * 0.015f).scale(radius * 4.8f, radius * 4.8f, 1.0f);
                submitMeshPass(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, 6, whiteTex, outerMv,
                        new Vector3f(), new Vector4f(1.0f, 0.60f, 0.18f, alpha * 0.28f),
                        packColMat4(elapsed, 2.0f, 0.60f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));

                Matrix4f coronaMv = new Matrix4f().translate(vc).rotateZ(elapsed * 0.03f).scale(radius * 3.15f, radius * 3.15f, 1.0f);
                submitMeshPass(pass, FX_ADDITIVE_PIPELINE.select(), unitQuadBuffer, 6, whiteTex, coronaMv,
                        new Vector3f(), new Vector4f(1.0f, 0.84f, 0.50f, alpha * 0.38f),
                        packColMat4(elapsed, 0.0f, 0.82f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
            }
        }
    }

    private static void drawPlanet(
            GfxBridge.GfxPass pass,
            Matrix4f viewMat,
            Matrix4f skyRotView,
            AbstractTexture surfTex,
            AbstractTexture cloudTex,
            AbstractTexture ringTex,
            Vector3f pos,
            float radius,
            float spin,
            float tilt,
            float kind,
            float ar, float ag, float ab,
            float glowStrength,
            float alpha,
            float elapsed
    ) {
        Vector3f worldToSun = new Vector3f(CosmicVisionRenderer.SOLAR_CENTER).sub(pos).normalize();
        Vector3f viewSunDir = skyRotView.transformDirection(worldToSun, new Vector3f()).normalize();

        Matrix4f mv = new Matrix4f(viewMat).translate(pos.x, pos.y, pos.z).rotateZ(tilt).rotateY(spin).scale(radius);
        Matrix4f surfParams = packColMat4(
                elapsed, 0.0f, kind, glowStrength,
                ar, ag, ab, 1.0f,
                0, 0, 0, 0,
                0, 0, 0, 0
        );
        submitMeshPass(pass, PLANET_SOLID_PIPELINE.select(), sphereBuffer, SPHERE_INDEX_COUNT, surfTex, mv, viewSunDir,
                new Vector4f(1f, 1f, 1f, alpha), surfParams);

        if (cloudTex != null) {
            Matrix4f cmv = new Matrix4f(viewMat).translate(pos.x, pos.y, pos.z).rotateZ(tilt).rotateY(spin * 1.38f + 0.45f).scale(radius * 1.018f);
            Matrix4f cloudParams = packColMat4(
                    elapsed, 1.0f, kind, glowStrength,
                    ar, ag, ab, 1.0f,
                    0, 0, 0, 0,
                    0, 0, 0, 0
            );
            submitMeshPass(pass, RING_TRANSLUCENT_PIPELINE.select(), sphereBuffer, SPHERE_INDEX_COUNT, cloudTex, cmv, viewSunDir,
                    new Vector4f(1f, 1f, 1f, alpha * 0.94f), cloudParams);
        }

        if (ringTex != null && ringQuadBuffer != null) {
            float ringScale = radius * (kind > 4.5f ? 2.15f : 2.35f);
            Matrix4f rmv = new Matrix4f(viewMat).translate(pos.x, pos.y, pos.z).rotateZ(tilt).rotateY(spin * 0.35f).scale(ringScale, 1.0f, ringScale);
            Matrix4f ringParams = packColMat4(
                    elapsed, 3.0f, kind, glowStrength,
                    ar, ag, ab, 1.0f,
                    0, 0, 0, 0,
                    0, 0, 0, 0
            );
            submitMeshPass(pass, RING_TRANSLUCENT_PIPELINE.select(), ringQuadBuffer, RING_INDEX_COUNT, ringTex, rmv, viewSunDir,
                    new Vector4f(1f, 1f, 1f, alpha * 0.92f), ringParams);
        }

        if (glowStrength > 0.01f) {
            Matrix4f amv = new Matrix4f(viewMat).translate(pos.x, pos.y, pos.z).scale(radius * 1.11f);
            Matrix4f atmosParams = packColMat4(
                    elapsed, 2.0f, kind, glowStrength,
                    ar, ag, ab, 1.0f,
                    0, 0, 0, 0,
                    0, 0, 0, 0
            );
            submitMeshPass(pass, PLANET_OVERLAY_PIPELINE.select(), sphereBuffer, SPHERE_INDEX_COUNT, surfTex, amv, viewSunDir,
                    new Vector4f(1f, 1f, 1f, alpha), atmosParams);
        }
    }

    private static void submitMeshPass(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxPipeline pipeline,
            GfxBridge.GfxBuffer vertexBuffer,
            int indexCount,
            AbstractTexture tex,
            Matrix4f mv,
            Vector3f sunDir,
            Vector4f colMod,
            Matrix4f params
    ) {
        pass.setPipeline(pipeline);
        pass.bindDefaultUniforms();
        if (tex != null) {
            pass.bindTexture("Sampler0", tex, true);
        }
        pass.setDynamicTransforms(mv, colMod, sunDir, params);
        pass.setVertexBuffer(0, vertexBuffer);
        pass.setQuadIndexBuffer(indexCount);
        pass.drawIndexed(indexCount, 1, 0, 0, 0);
    }

    private static Matrix4f packColMat4(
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
        float t = Mth.clamp((x - e0) / Math.max(1.0e-5f, e1 - e0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static void ensureCoreObjects() {
        if (projection == null) {
            projection = new Projection();
        }
        if (projMatrixBuf == null) {
            projMatrixBuf = new ProjectionMatrixBuffer("SecretFire Orbital Transit Proj");
        }
    }

    private static void ensureResources() {
        if (resourcesBuilt) {
            return;
        }
        ensureCoreObjects();
        if (sphereBuffer == null) sphereBuffer = buildSphereBuffer();
        if (ringQuadBuffer == null) ringQuadBuffer = buildRingQuadBuffer();
        if (backdropDomeBuffer == null) backdropDomeBuffer = buildBackdropDomeBuffer();
        if (unitQuadBuffer == null) unitQuadBuffer = buildUnitQuadBuffer();
        if (warpStreaksBuffer == null) warpStreaksBuffer = buildWarpStreaksBuffer();
        if (orbitRingBuffer == null) orbitRingBuffer = buildOrbitRingBuffer();
        if (asteroidBeltBuffer == null) asteroidBeltBuffer = buildAsteroidBeltBuffer(55717L);
        resourcesBuilt = true;
    }

    private static GfxBridge.GfxBuffer buildSphereBuffer() {
        int vSize = DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(SPHERE_LON * SPHERE_LAT * 4 * vSize);
        BufferBuilder builder = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int lat = 0; lat < SPHERE_LAT; lat++) {
            float v0 = lat / (float) SPHERE_LAT;
            float v1 = (lat + 1) / (float) SPHERE_LAT;
            float th0 = (v0 - 0.5f) * Mth.PI;
            float th1 = (v1 - 0.5f) * Mth.PI;
            float y0 = Mth.sin(th0), y1 = Mth.sin(th1);
            float xz0 = Mth.cos(th0), xz1 = Mth.cos(th1);
            for (int lon = 0; lon < SPHERE_LON; lon++) {
                float u0 = lon / (float) SPHERE_LON;
                float u1 = (lon + 1) / (float) SPHERE_LON;
                float ph0 = u0 * Mth.TWO_PI, ph1 = u1 * Mth.TWO_PI;
                builder.addVertex(xz0 * Mth.cos(ph0), y0, xz0 * Mth.sin(ph0)).setUv(u0, v0).setColor(255, 255, 255, 255);
                builder.addVertex(xz0 * Mth.cos(ph1), y0, xz0 * Mth.sin(ph1)).setUv(u1, v0).setColor(255, 255, 255, 255);
                builder.addVertex(xz1 * Mth.cos(ph1), y1, xz1 * Mth.sin(ph1)).setUv(u1, v1).setColor(255, 255, 255, 255);
                builder.addVertex(xz1 * Mth.cos(ph0), y1, xz1 * Mth.sin(ph0)).setUv(u0, v1).setColor(255, 255, 255, 255);
            }
        }
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Orbital Transit Sphere", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildRingQuadBuffer() {
        int vSize = DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(4 * vSize);
        BufferBuilder builder = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        builder.addVertex(-1.0f, 0.0f, -1.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex(1.0f, 0.0f, -1.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex(1.0f, 0.0f, 1.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f, 0.0f, 1.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Orbital Transit Ring Quad", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildBackdropDomeBuffer() {
        int vSize = DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();
        int starQuads = STAR_COUNT;
        int dLon = 16, dLat = 8;
        int totalQuads = dLon * dLat + starQuads;
        backdropDomeIndexCount = totalQuads * 6;
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(totalQuads * 4 * vSize);
        BufferBuilder builder = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int lat = 0; lat < dLat; lat++) {
            float v0 = lat / (float) dLat, v1 = (lat + 1) / (float) dLat;
            float th0 = (v0 - 0.5f) * Mth.PI, th1 = (v1 - 0.5f) * Mth.PI;
            float y0 = Mth.sin(th0), y1 = Mth.sin(th1), xz0 = Mth.cos(th0), xz1 = Mth.cos(th1);
            for (int lon = 0; lon < dLon; lon++) {
                float u0 = lon / (float) dLon, u1 = (lon + 1) / (float) dLon;
                float ph0 = u0 * Mth.TWO_PI, ph1 = u1 * Mth.TWO_PI;
                builder.addVertex(xz0 * Mth.cos(ph0), y0, xz0 * Mth.sin(ph0)).setUv(u0, v0).setColor(5, 6, 12, 255);
                builder.addVertex(xz1 * Mth.cos(ph0), y1, xz1 * Mth.sin(ph0)).setUv(u0, v1).setColor(5, 6, 12, 255);
                builder.addVertex(xz1 * Mth.cos(ph1), y1, xz1 * Mth.sin(ph1)).setUv(u1, v1).setColor(5, 6, 12, 255);
                builder.addVertex(xz0 * Mth.cos(ph1), y0, xz0 * Mth.sin(ph1)).setUv(u1, v0).setColor(5, 6, 12, 255);
            }
        }
        RandomSource rng = RandomSource.create(9091337L);
        for (int s = 0; s < starQuads; s++) {
            float u = rng.nextFloat() * 2.0f - 1.0f;
            float phi = rng.nextFloat() * Mth.TWO_PI;
            float r = Mth.sqrt(Math.max(0.0f, 1.0f - u * u));
            Vector3f dir = new Vector3f(r * Mth.cos(phi), u, r * Mth.sin(phi)).normalize();
            Vector3f up = Math.abs(dir.y) > 0.9f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
            Vector3f right = new Vector3f(up).cross(dir).normalize().mul(0.0040f);
            Vector3f orthoUp = new Vector3f(dir).cross(right).normalize().mul(0.0040f);
            Vector3f c = new Vector3f(dir).mul(0.95f);
            int bright = 180 + rng.nextInt(75);
            builder.addVertex(c.x - right.x - orthoUp.x, c.y - right.y - orthoUp.y, c.z - right.z - orthoUp.z).setUv(0, 0).setColor(bright, bright, 255, 255);
            builder.addVertex(c.x + right.x - orthoUp.x, c.y + right.y - orthoUp.y, c.z + right.z - orthoUp.z).setUv(1, 0).setColor(bright, bright, 255, 255);
            builder.addVertex(c.x + right.x + orthoUp.x, c.y + right.y + orthoUp.y, c.z + right.z + orthoUp.z).setUv(1, 1).setColor(bright, bright, 255, 255);
            builder.addVertex(c.x - right.x + orthoUp.x, c.y - right.y + orthoUp.y, c.z - right.z + orthoUp.z).setUv(0, 1).setColor(bright, bright, 255, 255);
        }
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Orbital Transit Backdrop", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildUnitQuadBuffer() {
        int vSize = DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(4 * vSize);
        BufferBuilder builder = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        builder.addVertex(-1.0f, -1.0f, 0.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-1.0f, 1.0f, 0.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex(1.0f, 1.0f, 0.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex(1.0f, -1.0f, 0.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Orbital Transit Unit Quad", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildWarpStreaksBuffer() {
        int vSize = DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();
        RandomSource streakRng = RandomSource.create(77123L);
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(WARP_STREAK_COUNT * 4 * vSize);
        BufferBuilder builder = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int i = 0; i < WARP_STREAK_COUNT; i++) {
            float angle = streakRng.nextFloat() * Mth.TWO_PI;
            float radius = 1.15f + streakRng.nextFloat() * 4.2f;
            float x = Mth.cos(angle) * radius;
            float y = Mth.sin(angle) * radius;
            float z = -16.0f + streakRng.nextFloat() * 14.5f;
            float halfW = 0.036f;
            float len = 0.85f + streakRng.nextFloat() * 1.45f;
            int g = 200 + streakRng.nextInt(55);
            int b = 120 + streakRng.nextInt(135);
            builder.addVertex(x - halfW, y - halfW, z).setUv(0.0f, 0.0f).setColor(255, g, b, 248);
            builder.addVertex(x + halfW, y + halfW, z).setUv(1.0f, 0.0f).setColor(255, g, b, 248);
            builder.addVertex(x + halfW, y + halfW, z - len).setUv(1.0f, 1.0f).setColor(160, 215, 255, 0);
            builder.addVertex(x - halfW, y - halfW, z - len).setUv(0.0f, 1.0f).setColor(160, 215, 255, 0);
        }
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Orbital Transit Warp Streaks", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildOrbitRingBuffer() {
        int vSize = DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(ORBIT_SEGMENTS * 4 * vSize);
        BufferBuilder builder = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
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
            return GfxBridge.createStaticVertexBuffer("SecretFire Orbital Transit Orbit Ring", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildAsteroidBeltBuffer(long seed) {
        int vSize = DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();
        RandomSource random = RandomSource.create(seed);
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(ASTEROID_COUNT * 4 * vSize);
        BufferBuilder builder = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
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
            return GfxBridge.createStaticVertexBuffer("SecretFire Orbital Transit Asteroid Belt", mesh.vertexBuffer());
        }
    }
}
