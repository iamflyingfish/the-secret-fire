package com.secretfire.client;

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
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Renders resolution-independent procedural GLSL shooting stars curving smoothly across the Overworld
 * night sky during Spark Shower events (analytical pinpoint core, aligned optical glint, and plasma wake).
 */
public final class SparkShowerRenderer {
    private static final DualDepthPipeline SHOOTING_STAR_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/spark_shower_stars"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/shooting_star_fx"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/shooting_star_fx"))
                    .globals()
                    .projection()
                    .dynamicTransforms()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.ADDITIVE)
                    .build()
    );

    private static final int TRAIL_SEGMENTS = 24;
    private static final int MAX_ACTIVE_STARS = 20;
    private static final float SKY_RADIUS = 86.0f;

    private static final List<ShootingStar> ACTIVE_STARS = new ArrayList<>();
    private static final RandomSource RANDOM = RandomSource.create();
    private static final Matrix4f SCRATCH_MV = new Matrix4f();
    private static final Matrix4f SCRATCH_PARAMS = new Matrix4f();
    private static final Vector4f SCRATCH_COLOR = new Vector4f();
    private static final Vector3f SCRATCH_ZERO = new Vector3f();
    private static GfxBridge.GfxBuffer curvedRibbonBuffer;
    private static boolean buffersBuilt = false;
    private static int prewarmStage = 0;
    private static long lastFrameNanos = 0L;
    private static float spawnCooldownSec = 0.08f;
    private static final Matrix4f PREPARED_BASE_VIEW_ROT = new Matrix4f();
    private static float preparedGlobalTimeSec = 0.0f;

    private SparkShowerRenderer() {
    }

    /**
     * Staggers VBO creation and shader pipeline compilation across idle ticks so Frame 1 never stalls.
     */
    public static void prewarmStep() {
        if (prewarmStage >= 2 || !RenderSystem.isOnRenderThread()) {
            return;
        }
        switch (prewarmStage) {
            case 0 -> ensureGeometryBuilt();
            case 1 -> {
                if (!IrisCompat.isShaderPackInUse()) {
                    GfxBridge.prewarmPipeline(SHOOTING_STAR_PIPELINE.vanilla());
                }
            }
            default -> {
            }
        }
        prewarmStage++;
    }

    public static void reset() {
        ACTIVE_STARS.clear();
        lastFrameNanos = 0L;
        spawnCooldownSec = 0.08f;
    }

    public static void onEndMain(LevelRenderContext context) {
        if (IrisCompat.isShaderPackInUse()) {
            return;
        }
        renderInternal(
                GfxBridge.mainRenderTarget(context),
                context.levelState().cameraRenderState.viewRotationMatrix
        );
    }

    public static void renderPostIris(RenderTarget mainTarget, Matrix4f baseViewRot) {
        renderInternal(mainTarget, baseViewRot);
    }

    private static void renderInternal(RenderTarget mainTarget, Matrix4f baseViewRot) {
        if (!prepareEndMain(mainTarget, baseViewRot)) {
            return;
        }
        try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(() -> "SecretFire Spark Shower Stars", mainTarget, true)) {
            if (pass != null) {
                drawEndMain(pass);
            }
        }
    }

    public static boolean prepareEndMain(RenderTarget mainTarget, Matrix4f baseViewRot) {
        if (!ClientSparkShowerState.isActive() || ClientCosmicVisionState.isActive()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !IrisCompat.isRenderTargetValid(mainTarget)
                || level.dimension() != Level.OVERWORLD) {
            return false;
        }
        if (baseViewRot == null) {
            return false;
        }

        long now = System.nanoTime();
        if (lastFrameNanos == 0L) {
            lastFrameNanos = now;
        }
        float dt = Mth.clamp((now - lastFrameNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastFrameNanos = now;

        updateShootingStars(dt);
        if (ACTIVE_STARS.isEmpty()) {
            return false;
        }

        ensureGeometryBuilt();
        if (curvedRibbonBuffer == null) {
            return false;
        }
        PREPARED_BASE_VIEW_ROT.set(baseViewRot);
        preparedGlobalTimeSec = (now % 1_000_000_000_000L) / 1_000_000_000.0f;
        return true;
    }

    public static void drawEndMain(GfxBridge.GfxPass pass) {
        if (pass == null || ACTIVE_STARS.isEmpty() || curvedRibbonBuffer == null) {
            return;
        }
        int indexCount = TRAIL_SEGMENTS * 6;
        pass.setPipeline(SHOOTING_STAR_PIPELINE.select());
        pass.bindDefaultUniforms();
        pass.setVertexBuffer(0, curvedRibbonBuffer);
        pass.setQuadIndexBuffer(indexCount);

        for (ShootingStar star : ACTIVE_STARS) {
            float progress = Mth.clamp(star.ageSec / star.lifetimeSec, 0.0f, 1.0f);
            // Smooth ease-in entry + long atmospheric fade-out
            float fadeIn = Mth.clamp(progress / 0.16f, 0.0f, 1.0f);
            float fadeOut = Mth.clamp((1.0f - progress) / 0.34f, 0.0f, 1.0f);
            float envelope = (fadeIn * fadeIn * (3.0f - 2.0f * fadeIn))
                    * (fadeOut * fadeOut * (3.0f - 2.0f * fadeOut));
            float alpha = Mth.clamp(envelope, 0.0f, 1.0f) * star.brightness;
            if (alpha <= 0.015f) {
                continue;
            }

            // Dynamic length stretches smoothly during peak velocity then collapses softly
            float stretch = star.lengthScale * (0.55f + 0.55f * Mth.sin(progress * Mth.PI));

            SCRATCH_MV.set(PREPARED_BASE_VIEW_ROT)
                    .rotateY(star.yaw)
                    .rotateX(star.pitch)
                    .rotateZ(star.roll)
                    .rotateY(-progress * star.arcSpan)
                    .translate(0.0f, 0.0f, -SKY_RADIUS)
                    .scale(stretch, star.widthScale, 1.0f);

            SCRATCH_PARAMS.identity();
            SCRATCH_PARAMS.m00(preparedGlobalTimeSec);
            SCRATCH_PARAMS.m01(progress);
            SCRATCH_PARAMS.m02(star.brightness);
            SCRATCH_PARAMS.m03(star.seed);

            pass.setDynamicTransforms(
                    SCRATCH_MV,
                    SCRATCH_COLOR.set(star.tintR, star.tintG, star.tintB, alpha),
                    SCRATCH_ZERO,
                    SCRATCH_PARAMS
            );
            pass.drawIndexed(indexCount, 1, 0, 0, 0);
        }
    }

    private static void updateShootingStars(float dt) {
        Iterator<ShootingStar> it = ACTIVE_STARS.iterator();
        while (it.hasNext()) {
            ShootingStar star = it.next();
            star.ageSec += dt;
            if (star.ageSec >= star.lifetimeSec) {
                it.remove();
            }
        }

        spawnCooldownSec -= dt;
        if (spawnCooldownSec <= 0.0f && ACTIVE_STARS.size() < MAX_ACTIVE_STARS) {
            spawnCooldownSec = 0.20f + RANDOM.nextFloat() * 0.42f;
            int tempPick = RANDOM.nextInt(10);
            float tintR = tempPick < 2 ? 0.90f : 1.0f;
            float tintG = tempPick < 2 ? 0.96f : (tempPick < 7 ? 0.94f : 0.84f);
            float tintB = tempPick < 2 ? 1.0f : (tempPick < 7 ? 0.82f : 0.52f);
            ACTIVE_STARS.add(new ShootingStar(
                    RANDOM.nextFloat() * Mth.TWO_PI,
                    Mth.lerp(RANDOM.nextFloat(), 0.28f, 1.30f),
                    (RANDOM.nextFloat() - 0.5f) * 1.15f + 0.35f,
                    0.46f + RANDOM.nextFloat() * 0.48f,
                    0.95f + RANDOM.nextFloat() * 0.90f,
                    0.95f + RANDOM.nextFloat() * 0.90f,
                    0.80f + RANDOM.nextFloat() * 0.65f,
                    0.68f + RANDOM.nextFloat() * 0.32f,
                    tintR, tintG, tintB,
                    RANDOM.nextFloat() * 100.0f
            ));
        }
    }

    private static void ensureGeometryBuilt() {
        if (buffersBuilt) {
            return;
        }
        curvedRibbonBuffer = buildCurvedRibbonBuffer();
        buffersBuilt = true;
        prewarmStage = Math.max(prewarmStage, 1);
    }

    /**
     * Builds a 24-segment curved atmospheric ribbon with UV.x = 0 (tail end) -> 1 (star leading edge)
     * and slight downward sky curvature so streaks arc gracefully rather than forming straight sticks.
     */
    private static GfxBridge.GfxBuffer buildCurvedRibbonBuffer() {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                TRAIL_SEGMENTS * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );

            float totalLen = 18.0f;
            float headX = 1.4f;
            for (int i = 0; i < TRAIL_SEGMENTS; i++) {
                float u0 = i / (float) TRAIL_SEGMENTS;
                float u1 = (i + 1) / (float) TRAIL_SEGMENTS;

                float tail0 = 1.0f - u0;
                float tail1 = 1.0f - u1;
                float x0 = headX - tail0 * totalLen;
                float x1 = headX - tail1 * totalLen;

                // Subtle sky-dome arc dip along the trail
                float arcY0 = -1.35f * tail0 * tail0;
                float arcY1 = -1.35f * tail1 * tail1;

                // Sufficient cross-section height around head for smooth coma + diffraction spikes
                float halfH0 = Mth.lerp(u0 * u0, 0.55f, 1.45f);
                float halfH1 = Mth.lerp(u1 * u1, 0.55f, 1.45f);

                builder.addVertex(x1, arcY1 - halfH1, 0.0f).setUv(u1, 0.0f).setColor(255, 255, 255, 255);
                builder.addVertex(x0, arcY0 - halfH0, 0.0f).setUv(u0, 0.0f).setColor(255, 255, 255, 255);
                builder.addVertex(x0, arcY0 + halfH0, 0.0f).setUv(u0, 1.0f).setColor(255, 255, 255, 255);
                builder.addVertex(x1, arcY1 + halfH1, 0.0f).setUv(u1, 1.0f).setColor(255, 255, 255, 255);
            }

            try (MeshData mesh = builder.buildOrThrow()) {
                return GfxBridge.createStaticVertexBuffer(
                        "SecretFire Shooting Star Curved Ribbon",
                        mesh.vertexBuffer()
                );
            }
        }

    private static final class ShootingStar {
        final float yaw;
        final float pitch;
        final float roll;
        final float arcSpan;
        final float lifetimeSec;
        final float lengthScale;
        final float widthScale;
        final float brightness;
        final float tintR;
        final float tintG;
        final float tintB;
        final float seed;
        float ageSec = 0.0f;

        ShootingStar(
                float yaw,
                float pitch,
                float roll,
                float arcSpan,
                float lifetimeSec,
                float lengthScale,
                float widthScale,
                float brightness,
                float tintR,
                float tintG,
                float tintB,
                float seed
        ) {
            this.yaw = yaw;
            this.pitch = pitch;
            this.roll = roll;
            this.arcSpan = arcSpan;
            this.lifetimeSec = lifetimeSec;
            this.lengthScale = lengthScale;
            this.widthScale = widthScale;
            this.brightness = brightness;
            this.tintR = tintR;
            this.tintG = tintG;
            this.tintB = tintB;
            this.seed = seed;
        }
    }
}
