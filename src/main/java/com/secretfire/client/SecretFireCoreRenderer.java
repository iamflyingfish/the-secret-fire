package com.secretfire.client;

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
import com.secretfire.particle.SecretFireParticles;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Renders the Rings-of-Power-inspired Secret Fire in LevelRenderEvents.END_MAIN (fog-free):
 * - Voluminous roaring flame levitating 0.25 blocks above the block in blinding white-gold-amber (#FFFDF5 -> #FFB300 -> #E65100)
 * - Articulated upper flame bands curving dynamically toward the player's hand/gaze when near or in Communion
 */
public final class SecretFireCoreRenderer {
    private static final Identifier SECRET_FLAME_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/particle/secret_flame.png");
    private static final Identifier HEART_ORB_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/particle/glow_orb.png");

    // Fog-free translucent pipeline (full self-lit brightness, Reversed-Z depth tested, no depth write)
    private static final DualDepthPipeline COSMIC_FLAME_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/cosmic_flame_core"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/secret_flame"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/secret_flame"))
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

    private static final int BAND_COUNT = 7;

    private static final GfxBridge.GfxBuffer[] OUTER_AMBER_BANDS = new GfxBridge.GfxBuffer[BAND_COUNT];
    private static final GfxBridge.GfxBuffer[] MID_GOLD_BANDS = new GfxBridge.GfxBuffer[BAND_COUNT];
    private static final GfxBridge.GfxBuffer[] INNER_WHITE_BANDS = new GfxBridge.GfxBuffer[BAND_COUNT];
    private static final Map<BlockPos, float[]> SMOOTH_REACH = new HashMap<>();
    private static GfxBridge.GfxBuffer innerHeartOrbBuffer;
    private static GfxBridge.GfxBuffer groundHaloBuffer;
    private static boolean buffersBuilt = false;
    private static int prewarmStage = 0;
    private static long lastRenderNanos = 0L;
    private static final Vector3f IRIS_CAM_RIGHT = new Vector3f();
    private static final Vector3f IRIS_CAM_UP = new Vector3f();
    private static final List<ClientFireTracker.ActiveFire> SCRATCH_FIRES = new java.util.ArrayList<>(8);
    private static final Vector3f SCRATCH_VIEW_CHECK = new Vector3f();
    private static final Vector3f SCRATCH_ZERO = new Vector3f();
    private static final Matrix4f SCRATCH_MV = new Matrix4f();
    private static final Matrix4f SCRATCH_SHEAR = new Matrix4f();
    private static final Matrix4f SCRATCH_PARAMS = new Matrix4f();
    private static final Vector4f SCRATCH_PARAM_COL0 = new Vector4f();
    private static final Vector4f SCRATCH_COLOR = new Vector4f();
    private static final org.joml.Quaternionf SCRATCH_QUAT = new org.joml.Quaternionf();

    private SecretFireCoreRenderer() {
    }

    /**
     * Staggers VBO creation, shader pipeline compilation, and texture lookup across idle ticks
     * so lighting or approaching a Secret Fire never stalls Frame 1.
     */
    public static void prewarmStep() {
        if (prewarmStage >= 4 || !RenderSystem.isOnRenderThread()) {
            return;
        }
        switch (prewarmStage) {
            case 0 -> {
                if (OUTER_AMBER_BANDS[0] == null) {
                    buildSegmentedFlame(OUTER_AMBER_BANDS, 255, 255, 255, 235, 255, 255, 255, 155, "SecretFire outer amber");
                }
            }
            case 1 -> {
                if (MID_GOLD_BANDS[0] == null) {
                    buildSegmentedFlame(MID_GOLD_BANDS, 255, 255, 255, 250, 255, 255, 255, 210, "SecretFire mid gold");
                }
            }
            case 2 -> {
                if (INNER_WHITE_BANDS[0] == null) {
                    buildSegmentedFlame(INNER_WHITE_BANDS, 255, 255, 255, 255, 255, 255, 255, 240, "SecretFire inner white-gold");
                }
                if (innerHeartOrbBuffer == null) {
                    innerHeartOrbBuffer = buildBillboardQuad(255, 253, 245, 255, "SecretFire heart orb quad");
                }
                if (groundHaloBuffer == null) {
                    groundHaloBuffer = buildGroundHaloQuad("SecretFire altar ground halo");
                }
                buffersBuilt = true;
            }
            case 3 -> {
                if (!IrisCompat.isShaderPackInUse()) {
                    GfxBridge.prewarmPipeline(COSMIC_FLAME_PIPELINE.vanilla());
                }
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.getTextureManager() != null) {
                    mc.getTextureManager().getTexture(SECRET_FLAME_TEX);
                    mc.getTextureManager().getTexture(HEART_ORB_TEX);
                }
                buffersBuilt = true;
            }
            default -> {
            }
        }
        prewarmStage++;
    }

    public static void onEndMain(LevelRenderContext context) {
        if (IrisCompat.isShaderPackInUse()) {
            return;
        }
        RenderTarget mainTarget = GfxBridge.mainRenderTarget(context);
        Vec3 camPos = context.levelState().cameraRenderState.pos;
        Matrix4f baseViewRot = context.levelState().cameraRenderState.viewRotationMatrix;
        renderInternal(mainTarget, camPos, baseViewRot, context.levelState().gameTime, GfxBridge.partialTicks(context));
    }

    public static void renderPostIris(
            RenderTarget mainTarget,
            Vec3 camPos,
            Matrix4f baseViewRot,
            long gameTime,
            float partialTicks
    ) {
        renderInternal(mainTarget, camPos, baseViewRot, gameTime, partialTicks);
    }

    /**
     * Stages the Secret Fire altar halo, inner white-gold orb heart, and player-tracking curved flame
     * ribbons into IrisCompat.IrisBatch using standard RenderTypes.entityTranslucentEmissive (full
     * ENTITY vertex format) so shader packs composite, bloom, and depth-test the core cleanly.
     */
    public static void prepareIrisTranslucentFeatures(CameraRenderState cameraState, long gameTime, float partialTicks) {
        if (!IrisCompat.isShaderPackInUse() || ClientCosmicVisionState.isActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc != null ? mc.level : null;
        if (level == null || cameraState == null || cameraState.pos == null || cameraState.viewRotationMatrix == null) {
            return;
        }
        List<ClientFireTracker.ActiveFire> fires = ClientFireTracker.snapshotActiveFires(level);
        if (fires.isEmpty()) {
            return;
        }

        Vec3 camPos = cameraState.pos;
        Matrix4f baseViewRot = cameraState.viewRotationMatrix;
        IrisCompat.extractCameraAxes(baseViewRot, IRIS_CAM_RIGHT, IRIS_CAM_UP);

        float timeSec = ((gameTime & 0xFFFFFL) + partialTicks) / 20.0f;
        long now = System.nanoTime();
        float dtSec = lastRenderNanos == 0L ? (1.0f / 60.0f) : Mth.clamp((now - lastRenderNanos) / 1_000_000_000.0f, 0.0f, 0.1f);
        lastRenderNanos = now;
        float smoothStep = 1.0f - (float) Math.exp(-7.5f * dtSec);

        LocalPlayer player = mc.player;
        Vec3 playerHandTarget = null;
        if (player != null) {
            Vec3 eye = player.getEyePosition(partialTicks);
            Vec3 look = player.getViewVector(partialTicks);
            Vec3 right = look.cross(new Vec3(0.0, 1.0, 0.0));
            right = right.lengthSqr() > 1.0e-5 ? right.normalize() : Vec3.ZERO;
            playerHandTarget = eye.add(0.0, -0.34, 0.0).add(right.scale(0.24));
        }
        boolean inCommunion = ClientCommunionState.isActive();

        IrisCompat.IrisBatch batch = IrisCompat.getSharedBatch();
        batch.beginGroup(IrisCompat.GROUP_SECRET_FIRE_CORE);
        VertexConsumer orbVc = batch.getBuffer(RenderTypes.entityTranslucentEmissive(HEART_ORB_TEX));
        VertexConsumer flameVc = batch.getBuffer(RenderTypes.entityTranslucentEmissive(SECRET_FLAME_TEX));

        for (ClientFireTracker.ActiveFire fire : fires) {
            double bx = fire.pos().getX() + 0.5;
            double flameBy = fire.pos().getY() + 0.25;
            double bz = fire.pos().getZ() + 0.5;

            double distSq = camPos.distanceToSqr(bx, flameBy, bz);
            if (distSq > 144.0 * 144.0) {
                continue;
            }
            float dist = (float) Math.sqrt(distSq);
            float beaconBoost = 1.0f + 0.28f * Mth.clamp((dist - 48.0f) / 96.0f, 0.0f, 1.0f);

            float dx = (float) (bx - camPos.x);
            float dyFlame = (float) (flameBy - camPos.y)
                    + 0.020f * Mth.sin(timeSec * 2.5f)
                    + 0.010f * Mth.cos(timeSec * 4.7f);
            float dz = (float) (bz - camPos.z);

            if (dist > 4.5f) {
                Vector3f viewCheck = baseViewRot.transformPosition(dx, dyFlame + 1.0f, dz, SCRATCH_VIEW_CHECK);
                if (viewCheck.z > 2.2f) {
                    continue;
                }
            }
            float seed = (fire.pos().getX() * 13 + fire.pos().getZ() * 31) * 0.17f;

            float targetReachX = 0.0f;
            float targetReachZ = 0.0f;
            if (playerHandTarget != null) {
                double hx = playerHandTarget.x - bx;
                double hz = playerHandTarget.z - bz;
                double hDist = Math.sqrt(hx * hx + hz * hz);
                if (hDist > 0.05 && hDist < 12.0) {
                    float proximity = Mth.clamp((float) ((10.5 - hDist) / 7.5), 0.0f, 1.0f);
                    float reachWeight = Mth.clamp(proximity * 0.85f + (inCommunion ? 0.35f : 0.0f), 0.0f, 1.0f);
                    float reachMag = reachWeight * 0.62f * (0.93f + 0.07f * Mth.sin(timeSec * 3.8f + seed));
                    targetReachX = (float) ((hx / hDist) * reachMag);
                    targetReachZ = (float) ((hz / hDist) * reachMag);
                }
            }

            float[] smoothed = SMOOTH_REACH.computeIfAbsent(fire.pos(), k -> new float[] {0.0f, 0.0f});
            smoothed[0] = Mth.lerp(smoothStep, smoothed[0], targetReachX);
            smoothed[1] = Mth.lerp(smoothStep, smoothed[1], targetReachZ);
            float reachX = smoothed[0] + 0.045f * Mth.sin(timeSec * 2.8f + seed);
            float reachZ = smoothed[1] + 0.045f * Mth.cos(timeSec * 2.4f + seed + 0.7f);

            float speechPulse = (inCommunion && ClientCommunionState.isSpeakingNow())
                    ? (1.0f + 0.14f * (0.5f + 0.5f * Mth.sin(timeSec * 19.5f)))
                    : 1.0f;

            float heartScale = (0.39f + 0.045f * Mth.sin(timeSec * 5.2f + seed) + 0.02f * Mth.cos(timeSec * 8.1f)) * speechPulse * beaconBoost;
            IrisCompat.emitEntityBillboardQuad(
                    orbVc,
                    dx, dyFlame + 0.24f, dz,
                    IRIS_CAM_RIGHT, IRIS_CAM_UP,
                    heartScale * 0.5f, heartScale * 0.575f, 0.0f,
                    1.0f, 0.99f, 0.94f, 0.92f
            );

            float outerW = (0.66f + 0.06f * Mth.cos(timeSec * 3.3f + seed)) * speechPulse * beaconBoost;
            float outerH = (1.62f + 0.14f * Mth.sin(timeSec * 4.4f + seed)) * speechPulse * beaconBoost;
            for (int i = 0; i < 4; i++) {
                float yaw = i * (Mth.PI / 4.0f) + timeSec * 0.28f;
                emitIrisCurvedFlame(flameVc, dx, dyFlame, dz, yaw, outerW, outerH, reachX * 1.08f, reachZ * 1.08f,
                        timeSec, seed + i * 0.9f, 1.0f, 0.70f, 0.0f, 0.90f, 0.32f, 0.0f, 0.62f);
            }

            float midW = (0.49f + 0.05f * Mth.sin(timeSec * 4.6f + seed + 0.8f)) * speechPulse * beaconBoost;
            float midH = (1.40f + 0.12f * Mth.cos(timeSec * 5.1f + seed)) * speechPulse * beaconBoost;
            for (int i = 0; i < 3; i++) {
                float yaw = i * (Mth.PI / 3.0f) + 0.35f - timeSec * 0.36f;
                emitIrisCurvedFlame(flameVc, dx, dyFlame, dz, yaw, midW, midH, reachX, reachZ,
                        timeSec, seed + 2.1f + i * 1.1f, 1.0f, 0.96f, 0.77f, 1.0f, 0.70f, 0.0f, 0.86f);
            }

            float coreW = (0.34f + 0.04f * Mth.sin(timeSec * 5.9f + seed)) * speechPulse * beaconBoost;
            float coreH = (1.14f + 0.10f * Mth.sin(timeSec * 6.4f + seed + 1.4f)) * speechPulse * beaconBoost;
            for (int i = 0; i < 3; i++) {
                float yaw = i * (Mth.PI / 3.0f) + 0.72f + timeSec * 0.44f;
                emitIrisCurvedFlame(flameVc, dx, dyFlame, dz, yaw, coreW, coreH, reachX * 0.94f, reachZ * 0.94f,
                        timeSec, seed + 4.3f + i * 1.3f, 1.0f, 0.99f, 0.96f, 1.0f, 0.77f, 0.22f, 0.96f);
            }
        }
        batch.finishSegment();
    }

    private static void emitIrisCurvedFlame(
            VertexConsumer vc,
            float dx, float dyFlame, float dz,
            float yaw,
            float width, float height,
            float reachX, float reachZ,
            float timeSec, float seed,
            float rBot, float gBot, float bBot,
            float rTop, float gTop, float bTop,
            float baseAlpha
    ) {
        float step = 1.0f / BAND_COUNT;
        float cosY = Mth.cos(yaw);
        float sinY = Mth.sin(yaw);
        float wx = cosY * width;
        float wz = -sinY * width;
        float nx = sinY;
        float nz = cosY;

        for (int b = 0; b < BAND_COUNT; b++) {
            float t0 = b * step;
            float t1 = (b + 1) * step;
            float c0 = t0 * t0;
            float c1 = t1 * t1;

            float waveX0 = (0.048f * t0) * (Mth.sin(timeSec * 3.1f + t0 * 4.2f + seed)
                    + 0.55f * Mth.cos(timeSec * 5.8f - t0 * 6.4f + seed * 1.3f)
                    + 0.25f * Mth.sin(timeSec * 8.4f + t0 * 8.0f));
            float waveX1 = (0.048f * t1) * (Mth.sin(timeSec * 3.1f + t1 * 4.2f + seed)
                    + 0.55f * Mth.cos(timeSec * 5.8f - t1 * 6.4f + seed * 1.3f)
                    + 0.25f * Mth.sin(timeSec * 8.4f + t1 * 8.0f));
            float waveZ0 = (0.048f * t0) * (Mth.cos(timeSec * 2.7f + t0 * 3.9f + seed * 0.7f)
                    + 0.50f * Mth.sin(timeSec * 5.1f + t0 * 5.7f));
            float waveZ1 = (0.048f * t1) * (Mth.cos(timeSec * 2.7f + t1 * 3.9f + seed * 0.7f)
                    + 0.50f * Mth.sin(timeSec * 5.1f + t1 * 5.7f));

            float p0x = dx + reachX * c0 + waveX0;
            float p0y = dyFlame + t0 * height;
            float p0z = dz + reachZ * c0 + waveZ0;
            float p1x = dx + reachX * c1 + waveX1;
            float p1y = dyFlame + t1 * height;
            float p1z = dz + reachZ * c1 + waveZ1;

            float r0 = Mth.lerp(t0, rBot, rTop);
            float g0 = Mth.lerp(t0, gBot, gTop);
            float b0 = Mth.lerp(t0, bBot, bTop);
            float r1 = Mth.lerp(t1, rBot, rTop);
            float g1 = Mth.lerp(t1, gBot, gTop);
            float b1 = Mth.lerp(t1, bBot, bTop);
            float a0 = Mth.clamp(baseAlpha * Mth.lerp(t0, 0.96f, 0.55f), 0.12f, 1.0f);
            float a1 = Mth.clamp(baseAlpha * Mth.lerp(t1, 0.96f, 0.35f), 0.12f, 1.0f);

            float v0 = 1.0f - t0;
            float v1 = 1.0f - t1;
            IrisCompat.emitEntityVertex(vc, p0x - wx, p0y, p0z - wz, 0.0f, v0, r0, g0, b0, a0, nx, 0.0f, nz);
            IrisCompat.emitEntityVertex(vc, p0x + wx, p0y, p0z + wz, 1.0f, v0, r0, g0, b0, a0, nx, 0.0f, nz);
            IrisCompat.emitEntityVertex(vc, p1x + wx, p1y, p1z + wz, 1.0f, v1, r1, g1, b1, a1, nx, 0.0f, nz);
            IrisCompat.emitEntityVertex(vc, p1x - wx, p1y, p1z - wz, 0.0f, v1, r1, g1, b1, a1, nx, 0.0f, nz);
        }
    }

    private static final Matrix4f PREPARED_BASE_VIEW_ROT = new Matrix4f();
    private static Vec3 preparedCamPos;
    private static float preparedTimeSec;
    private static float preparedSmoothStep;
    private static boolean preparedHasHandTarget;
    private static double preparedHandTargetX;
    private static double preparedHandTargetZ;
    private static boolean preparedInCommunion;
    private static AbstractTexture preparedFlameTex;
    private static AbstractTexture preparedHeartOrbTex;
    private static boolean preparedAny = false;

    private static void renderInternal(
            RenderTarget mainTarget,
            Vec3 camPos,
            Matrix4f baseViewRot,
            long gameTime,
            float partialTicks
    ) {
        if (!prepareEndMain(mainTarget, camPos, baseViewRot, gameTime, partialTicks)) {
            return;
        }
        try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                () -> "SecretFire Rings-of-Power layered flame",
                mainTarget,
                true
        )) {
            if (pass != null) {
                drawEndMain(pass);
            }
        }
    }

    public static boolean prepareEndMain(
            RenderTarget mainTarget,
            Vec3 camPos,
            Matrix4f baseViewRot,
            long gameTime,
            float partialTicks
    ) {
        preparedAny = false;
        preparedFlameTex = null;
        preparedHeartOrbTex = null;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !IrisCompat.isRenderTargetValid(mainTarget) || camPos == null || baseViewRot == null) {
            return false;
        }

        ClientFireTracker.fillActiveFires(level, SCRATCH_FIRES);
        if (SCRATCH_FIRES.isEmpty()) {
            return false;
        }

        ensureGeometryBuilt();
        if (!buffersBuilt || innerHeartOrbBuffer == null) {
            return false;
        }

        float timeSec = ((gameTime % 72000L) + partialTicks) / 20.0f;

        long now = System.nanoTime();
        float dtSec = lastRenderNanos == 0L ? (1.0f / 60.0f) : Mth.clamp((now - lastRenderNanos) / 1_000_000_000.0f, 0.0f, 0.1f);
        lastRenderNanos = now;
        float smoothStep = 1.0f - (float) Math.exp(-7.5f * dtSec);

        LocalPlayer player = mc.player;
        boolean hasHandTarget = false;
        double handTargetX = 0.0;
        double handTargetZ = 0.0;
        if (player != null) {
            Vec3 eye = player.getEyePosition(partialTicks);
            Vec3 look = player.getViewVector(partialTicks);
            // right = look x (0,1,0) = (-look.z, 0, look.x)
            double rx = -look.z;
            double rz = look.x;
            double rLenSq = rx * rx + rz * rz;
            if (rLenSq > 1.0e-5) {
                double invLen = 0.24 / Math.sqrt(rLenSq);
                handTargetX = eye.x + rx * invLen;
                handTargetZ = eye.z + rz * invLen;
            } else {
                handTargetX = eye.x;
                handTargetZ = eye.z;
            }
            hasHandTarget = true;
        }

        TextureManager texManager = mc.getTextureManager();
        preparedFlameTex = texManager.getTexture(SECRET_FLAME_TEX);
        preparedHeartOrbTex = texManager.getTexture(HEART_ORB_TEX);
        PREPARED_BASE_VIEW_ROT.set(baseViewRot);
        preparedCamPos = camPos;
        preparedTimeSec = timeSec;
        preparedSmoothStep = smoothStep;
        preparedHasHandTarget = hasHandTarget;
        preparedHandTargetX = handTargetX;
        preparedHandTargetZ = handTargetZ;
        preparedInCommunion = ClientCommunionState.isActive();
        preparedAny = true;
        return true;
    }

    public static void drawEndMain(GfxBridge.GfxPass pass) {
        if (pass == null || !preparedAny || preparedCamPos == null || preparedFlameTex == null || preparedHeartOrbTex == null) {
            return;
        }
        preparedAny = false;
        Matrix4f baseViewRot = PREPARED_BASE_VIEW_ROT;
        Vec3 camPos = preparedCamPos;
        float timeSec = preparedTimeSec;
        float smoothStep = preparedSmoothStep;
        boolean hasHandTarget = preparedHasHandTarget;
        double handTargetX = preparedHandTargetX;
        double handTargetZ = preparedHandTargetZ;
        boolean inCommunion = preparedInCommunion;
        AbstractTexture flameTex = preparedFlameTex;
        AbstractTexture heartOrbTex = preparedHeartOrbTex;

        pass.bindDefaultUniforms();
        pass.setPipeline(COSMIC_FLAME_PIPELINE.select());
        pass.setQuadIndexBuffer(6);

            for (int fIdx = 0; fIdx < SCRATCH_FIRES.size(); fIdx++) {
                ClientFireTracker.ActiveFire fire = SCRATCH_FIRES.get(fIdx);
                double bx = fire.pos().getX() + 0.5;
                double flameBy = fire.pos().getY() + 0.25;
                double bz = fire.pos().getZ() + 0.5;

                double distSq = camPos.distanceToSqr(bx, flameBy, bz);
                if (distSq > 144.0 * 144.0) {
                    continue;
                }
                float dist = (float) Math.sqrt(distSq);
                // Subtle distant beacon legibility boost between 48..144 blocks without bloating close-up scale
                float beaconBoost = 1.0f + 0.28f * Mth.clamp((dist - 48.0f) / 96.0f, 0.0f, 1.0f);

                float dx = (float) (bx - camPos.x);
                float dyFlame = (float) (flameBy - camPos.y)
                        + 0.020f * Mth.sin(timeSec * 2.5f)
                        + 0.010f * Mth.cos(timeSec * 4.7f);
                float dz = (float) (bz - camPos.z);

                // Fast view-space frustum cull: skip all flame/halo draw calls when fire is behind camera
                if (dist > 4.5f) {
                    baseViewRot.transformPosition(dx, dyFlame + 1.0f, dz, SCRATCH_VIEW_CHECK);
                    if (SCRATCH_VIEW_CHECK.z > 2.2f) {
                        continue;
                    }
                }
                float seed = (fire.pos().getX() * 13 + fire.pos().getZ() * 31) * 0.17f;

                // Smooth real-time player-tracking bend + organic harmonic sway
                float targetReachX = 0.0f;
                float targetReachZ = 0.0f;
                if (hasHandTarget) {
                    double hx = handTargetX - bx;
                    double hz = handTargetZ - bz;
                    double hDist = Math.sqrt(hx * hx + hz * hz);
                    if (hDist > 0.05 && hDist < 12.0) {
                        float proximity = Mth.clamp((float) ((10.5 - hDist) / 7.5), 0.0f, 1.0f);
                        float reachWeight = Mth.clamp(proximity * 0.85f + (inCommunion ? 0.35f : 0.0f), 0.0f, 1.0f);
                        float reachMag = reachWeight * 0.62f * (0.93f + 0.07f * Mth.sin(timeSec * 3.8f + seed));
                        targetReachX = (float) ((hx / hDist) * reachMag);
                        targetReachZ = (float) ((hz / hDist) * reachMag);
                    }
                }

                float[] smoothed = SMOOTH_REACH.computeIfAbsent(fire.pos(), k -> new float[] {0.0f, 0.0f});
                smoothed[0] = Mth.lerp(smoothStep, smoothed[0], targetReachX);
                smoothed[1] = Mth.lerp(smoothStep, smoothed[1], targetReachZ);
                float reachX = smoothed[0] + 0.045f * Mth.sin(timeSec * 2.8f + seed);
                float reachZ = smoothed[1] + 0.045f * Mth.cos(timeSec * 2.4f + seed + 0.7f);

                // Smooth speech-rhythm pulse when the Fire is actively speaking in Communion
                float speechPulse = (inCommunion && ClientCommunionState.isSpeakingNow())
                        ? (1.0f + 0.14f * (0.5f + 0.5f * Mth.sin(timeSec * 19.5f)))
                        : 1.0f;

                // Distance LOD: cut redundant overlapping flame bands at mid/far distance (saves 40-60% draw calls)
                int outerCount = dist > 28.0f ? 2 : 4;
                int midCount = dist > 64.0f ? 1 : (dist > 28.0f ? 2 : 3);
                int innerCount = dist > 64.0f ? 1 : (dist > 28.0f ? 2 : 3);

                // 2. Outer voluminous deep amber-orange roaring aura (#FFB300 -> #E65100)
                float outerW = (0.66f + 0.06f * Mth.cos(timeSec * 3.3f + seed)) * speechPulse * beaconBoost;
                float outerH = (1.62f + 0.14f * Mth.sin(timeSec * 4.4f + seed)) * speechPulse * beaconBoost;
                SCRATCH_COLOR.set(1.0f, 1.0f, 1.0f, 0.62f);
                for (int i = 0; i < outerCount; i++) {
                    float yaw = i * (Mth.PI / outerCount) + timeSec * 0.28f;
                    drawCurvedFlame(pass, OUTER_AMBER_BANDS, flameTex, baseViewRot, dx, dyFlame, dz,
                            yaw, outerW, outerH, reachX * 1.08f, reachZ * 1.08f,
                            timeSec, seed + i * 0.9f, 0.0f, speechPulse,
                            SCRATCH_COLOR);
                }

                // 3. Mid incandescent bright gold flame volume (#FFF4C4 -> #FFB300)
                float midW = (0.49f + 0.05f * Mth.sin(timeSec * 4.6f + seed + 0.8f)) * speechPulse * beaconBoost;
                float midH = (1.40f + 0.12f * Mth.cos(timeSec * 5.1f + seed)) * speechPulse * beaconBoost;
                SCRATCH_COLOR.set(1.0f, 1.0f, 1.0f, 0.88f);
                for (int i = 0; i < midCount; i++) {
                    float yaw = i * (Mth.PI / midCount) + 0.35f - timeSec * 0.36f;
                    drawCurvedFlame(pass, MID_GOLD_BANDS, flameTex, baseViewRot, dx, dyFlame, dz,
                            yaw, midW, midH, reachX, reachZ,
                            timeSec, seed + 2.1f + i * 1.1f, 1.0f, speechPulse,
                            SCRATCH_COLOR);
                }

                // 4. Levitating inner blinding White-Gold orb heart at +0.25 blocks (drawn over outer/mid so it stays vivid)
                float heartScale = (0.39f + 0.045f * Mth.sin(timeSec * 5.2f + seed) + 0.02f * Mth.cos(timeSec * 8.1f)) * speechPulse * beaconBoost;
                SCRATCH_MV.set(baseViewRot)
                        .translate(dx, dyFlame + 0.24f, dz)
                        .rotate(baseViewRot.getNormalizedRotation(SCRATCH_QUAT).invert())
                        .scale(heartScale, heartScale * 1.15f, 1.0f);
                drawLayer(pass, innerHeartOrbBuffer, heartOrbTex, SCRATCH_MV,
                        SCRATCH_COLOR.set(1.0f, 0.99f, 0.94f, 0.92f),
                        packFlameParams(timeSec, 3.0f, speechPulse, seed));

                // 5. Inner blinding white-gold core reaching upward & curving smoothly toward player (#FFFDF5 -> #FFB300)
                float coreW = (0.34f + 0.04f * Mth.sin(timeSec * 5.9f + seed)) * speechPulse * beaconBoost;
                float coreH = (1.14f + 0.10f * Mth.sin(timeSec * 6.4f + seed + 1.4f)) * speechPulse * beaconBoost;
                SCRATCH_COLOR.set(1.0f, 1.0f, 1.0f, 1.0f);
                for (int i = 0; i < innerCount; i++) {
                    float yaw = i * (Mth.PI / innerCount) + 0.72f + timeSec * 0.44f;
                    drawCurvedFlame(pass, INNER_WHITE_BANDS, flameTex, baseViewRot, dx, dyFlame, dz,
                            yaw, coreW, coreH, reachX * 0.94f, reachZ * 0.94f,
                            timeSec, seed + 4.3f + i * 1.3f, 2.0f, speechPulse,
                            SCRATCH_COLOR);
                }
            }
    }

    /**
     * Emits an upward-rising circular halo of golden sparks around the 3D Secret Fire when the player selects a dialogue option.
     */
    public static void triggerChoiceSparkHalo(BlockPos firePos) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc != null ? mc.level : null;
        if (level == null || firePos == null) {
            return;
        }
        double cx = firePos.getX() + 0.5;
        double cy = firePos.getY() + 0.38;
        double cz = firePos.getZ() + 0.5;
        int ringCount = 20;
        for (int i = 0; i < ringCount; i++) {
            double angle = (i / (double) ringCount) * Math.PI * 2.0;
            double radius = 0.42;
            double px = cx + Math.cos(angle) * radius;
            double pz = cz + Math.sin(angle) * radius;
            double vx = Math.cos(angle) * 0.025;
            double vy = 0.065 + (i % 3) * 0.018;
            double vz = Math.sin(angle) * 0.025;
            int color = (i % 2 == 0) ? 0xFFFDF5 : 0xFFD54F;
            var type = (i % 3 == 0) ? SecretFireParticles.STAR_SPARK : SecretFireParticles.GLOW_ORB;
            level.addParticle(ColorParticleOption.create(type, color), px, cy, pz, vx, vy, vz);
        }
    }

    /**
     * Emits delicate rising white-gold and amber ember motes circling active flames at 20 TPS.
     */
    public static void tickClientEmbers(Minecraft mc) {
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level == null || player == null || mc.isPaused()) {
            return;
        }
        List<ClientFireTracker.ActiveFire> fires = ClientFireTracker.snapshotActiveFires(level);
        if (fires.isEmpty()) {
            SMOOTH_REACH.clear();
            return;
        }
        var rng = level.getRandom();
        Vec3 camPos = player.position();
        long tick = level.getGameTime();
        boolean speaking = ClientCommunionState.isActive() && ClientCommunionState.isSpeakingNow();

        if (SMOOTH_REACH.size() > fires.size()) {
            var it = SMOOTH_REACH.keySet().iterator();
            while (it.hasNext()) {
                BlockPos pos = it.next();
                boolean found = false;
                for (int i = 0; i < fires.size(); i++) {
                    if (fires.get(i).pos().equals(pos)) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    it.remove();
                }
            }
        }

        for (ClientFireTracker.ActiveFire fire : fires) {
            double bx = fire.pos().getX() + 0.5;
            double by = fire.pos().getY() + 0.25;
            double bz = fire.pos().getZ() + 0.5;
            if (camPos.distanceToSqr(bx, by, bz) > 36.0 * 36.0) {
                continue;
            }
            if (!speaking && (tick + fire.pos().getX() + fire.pos().getZ()) % 2 != 0) {
                continue;
            }

            double angle = (tick * 0.22) + rng.nextDouble() * Math.PI * 2.0;
            double radius = 0.14 + rng.nextDouble() * 0.36;
            double px = bx + Math.cos(angle) * radius;
            double py = by + rng.nextDouble() * 0.62;
            double pz = bz + Math.sin(angle) * radius;

            double swirlSpeed = speaking ? 0.024 : 0.015;
            double vx = -Math.sin(angle) * swirlSpeed + (rng.nextDouble() - 0.5) * 0.008;
            double vy = (speaking ? 0.042 : 0.028) + rng.nextDouble() * 0.036;
            double vz = Math.cos(angle) * swirlSpeed + (rng.nextDouble() - 0.5) * 0.008;

            int pick = rng.nextInt(10);
            int color = pick < 3 ? 0xFFFDF5 : (pick < 7 ? 0xFFE082 : (pick < 9 ? 0xFFB300 : 0xFFE65100));
            var type = (pick % 3 == 0) ? SecretFireParticles.STAR_SPARK : SecretFireParticles.GLOW_ORB;
            level.addParticle(ColorParticleOption.create(type, color), px, py, pz, vx, vy, vz);

            // Occasional rising crown star-ember spark above the inner white-gold flame tip
            if ((tick + fire.pos().getY()) % 5 == 0 && rng.nextFloat() < (speaking ? 0.85f : 0.45f)) {
                double crownX = bx + (rng.nextDouble() - 0.5) * 0.22;
                double crownY = by + 0.92 + rng.nextDouble() * 0.35;
                double crownZ = bz + (rng.nextDouble() - 0.5) * 0.22;
                level.addParticle(
                        ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5),
                        crownX, crownY, crownZ,
                        (rng.nextDouble() - 0.5) * 0.012,
                        0.045 + rng.nextDouble() * 0.030,
                        (rng.nextDouble() - 0.5) * 0.012
                );
            }
        }
    }

    private static Matrix4f packFlameParams(float timeSec, float layerKind, float speechPulse, float seed) {
        return SCRATCH_PARAMS.identity().setColumn(0, SCRATCH_PARAM_COL0.set(timeSec, layerKind, speechPulse, seed));
    }

    private static void drawCurvedFlame(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxBuffer[] bands,
            AbstractTexture flameTex,
            Matrix4f baseViewRot,
            float dx,
            float dyFlame,
            float dz,
            float yaw,
            float width,
            float height,
            float reachX,
            float reachZ,
            float timeSec,
            float seed,
            float layerKind,
            float speechPulse,
            Vector4f colorModulator
    ) {
        Matrix4f flameParams = packFlameParams(timeSec, layerKind, speechPulse, seed);
        float step = 1.0f / BAND_COUNT;
        float dhWorld = step * height;
        for (int b = 0; b < BAND_COUNT; b++) {
            float t0 = b * step;
            float t1 = (b + 1) * step;
            float c0 = t0 * t0;
            float c1 = t1 * t1;

            // Multi-frequency organic wave displacement along the rising height of the flame
            float waveX0 = (0.048f * t0) * (Mth.sin(timeSec * 3.1f + t0 * 4.2f + seed)
                    + 0.55f * Mth.cos(timeSec * 5.8f - t0 * 6.4f + seed * 1.3f)
                    + 0.25f * Mth.sin(timeSec * 8.4f + t0 * 8.0f));
            float waveX1 = (0.048f * t1) * (Mth.sin(timeSec * 3.1f + t1 * 4.2f + seed)
                    + 0.55f * Mth.cos(timeSec * 5.8f - t1 * 6.4f + seed * 1.3f)
                    + 0.25f * Mth.sin(timeSec * 8.4f + t1 * 8.0f));
            float waveZ0 = (0.048f * t0) * (Mth.cos(timeSec * 2.7f + t0 * 3.9f + seed * 0.7f)
                    + 0.50f * Mth.sin(timeSec * 5.1f + t0 * 5.7f));
            float waveZ1 = (0.048f * t1) * (Mth.cos(timeSec * 2.7f + t1 * 3.9f + seed * 0.7f)
                    + 0.50f * Mth.sin(timeSec * 5.1f + t1 * 5.7f));

            float p0x = reachX * c0 + waveX0;
            float p0z = reachZ * c0 + waveZ0;
            float p1x = reachX * c1 + waveX1;
            float p1z = reachZ * c1 + waveZ1;

            SCRATCH_SHEAR.set(
                    1.0f, 0.0f, 0.0f, 0.0f,
                    (p1x - p0x) / dhWorld, 1.0f, (p1z - p0z) / dhWorld, 0.0f,
                    0.0f, 0.0f, 1.0f, 0.0f,
                    p0x, t0 * height, p0z, 1.0f
            );

            SCRATCH_MV.set(baseViewRot)
                    .translate(dx, dyFlame, dz)
                    .mul(SCRATCH_SHEAR)
                    .rotateY(yaw)
                    .scale(width, dhWorld, width);

            drawLayer(pass, bands[b], flameTex, SCRATCH_MV, colorModulator, flameParams);
        }
    }

    private static void drawLayer(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxBuffer vertexBuffer,
            AbstractTexture texture,
            Matrix4f modelView,
            Vector4f colorModulator,
            Matrix4f flameParams
    ) {
        pass.setDynamicTransforms(modelView, colorModulator, SCRATCH_ZERO, flameParams);
        pass.bindTexture("Sampler0", texture, true);
        pass.setVertexBuffer(0, vertexBuffer);
        pass.drawIndexed(6, 1, 0, 0, 0);
    }

    private static void ensureGeometryBuilt() {
        if (buffersBuilt) {
            return;
        }
        // White vertex RGB preserves full 4-stop temperature gradient inside secret_flame.fsh without double-tinting
        if (OUTER_AMBER_BANDS[0] == null) {
            buildSegmentedFlame(OUTER_AMBER_BANDS, 255, 255, 255, 235, 255, 255, 255, 155, "SecretFire outer amber");
        }
        if (MID_GOLD_BANDS[0] == null) {
            buildSegmentedFlame(MID_GOLD_BANDS, 255, 255, 255, 250, 255, 255, 255, 210, "SecretFire mid gold");
        }
        if (INNER_WHITE_BANDS[0] == null) {
            buildSegmentedFlame(INNER_WHITE_BANDS, 255, 255, 255, 255, 255, 255, 255, 240, "SecretFire inner white-gold");
        }
        if (innerHeartOrbBuffer == null) {
            innerHeartOrbBuffer = buildBillboardQuad(255, 253, 245, 255, "SecretFire heart orb quad");
        }
        if (groundHaloBuffer == null) {
            groundHaloBuffer = buildGroundHaloQuad("SecretFire altar ground halo");
        }
        buffersBuilt = true;
        prewarmStage = Math.max(prewarmStage, 3);
    }

    private static GfxBridge.GfxBuffer buildGroundHaloQuad(String label) {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );
        builder.addVertex(-1.0f, 0.0f, -1.0f).setUv(0.0f, 0.0f).setColor(255, 236, 179, 255);
        builder.addVertex(-1.0f, 0.0f,  1.0f).setUv(0.0f, 1.0f).setColor(255, 236, 179, 255);
        builder.addVertex( 1.0f, 0.0f,  1.0f).setUv(1.0f, 1.0f).setColor(255, 236, 179, 255);
        builder.addVertex( 1.0f, 0.0f, -1.0f).setUv(1.0f, 0.0f).setColor(255, 236, 179, 255);
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer(label, mesh.vertexBuffer());
        }
    }

    private static void buildSegmentedFlame(
            GfxBridge.GfxBuffer[] targetBands,
            int r0, int g0, int b0, int a0,
            int r1, int g1, int b1, int a1,
            String labelPrefix
    ) {
        float step = 1.0f / BAND_COUNT;
        for (int b = 0; b < BAND_COUNT; b++) {
            float t0 = b * step;
            float t1 = (b + 1) * step;
            float v0 = 1.0f - t0;
            float v1 = 1.0f - t1;

            int br0 = lerpByte(r0, r1, t0);
            int bg0 = lerpByte(g0, g1, t0);
            int bb0 = lerpByte(b0, b1, t0);
            int ba0 = lerpByte(a0, a1, t0);

            int br1 = lerpByte(r0, r1, t1);
            int bg1 = lerpByte(g0, g1, t1);
            int bb1 = lerpByte(b0, b1, t1);
            int ba1 = lerpByte(a0, a1, t1);

            ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                    4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
            );
            BufferBuilder builder = GfxBridge.newBufferBuilder(
                    byteBuilder,
                    GfxBridge.Topology.QUADS,
                    DefaultVertexFormat.POSITION_TEX_COLOR
            );
            builder.addVertex(-1.0f, 0.0f, 0.0f).setUv(0.0f, v0).setColor(br0, bg0, bb0, ba0);
            builder.addVertex(1.0f, 0.0f, 0.0f).setUv(1.0f, v0).setColor(br0, bg0, bb0, ba0);
            builder.addVertex(1.0f, 1.0f, 0.0f).setUv(1.0f, v1).setColor(br1, bg1, bb1, ba1);
            builder.addVertex(-1.0f, 1.0f, 0.0f).setUv(0.0f, v1).setColor(br1, bg1, bb1, ba1);

            try (MeshData mesh = builder.buildOrThrow()) {
                targetBands[b] = GfxBridge.createStaticVertexBuffer(
                        labelPrefix + " band " + b,
                        mesh.vertexBuffer()
                );
            }
        }
    }

    private static int lerpByte(int a, int b, float t) {
        return Mth.clamp(Math.round(Mth.lerp(t, a, b)), 0, 255);
    }

    private static GfxBridge.GfxBuffer buildBillboardQuad(int r, int g, int b, int a, String label) {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );
        builder.addVertex(-0.5f, -0.5f, 0.0f).setUv(0.0f, 1.0f).setColor(r, g, b, a);
        builder.addVertex(0.5f, -0.5f, 0.0f).setUv(1.0f, 1.0f).setColor(r, g, b, a);
        builder.addVertex(0.5f, 0.5f, 0.0f).setUv(1.0f, 0.0f).setColor(r, g, b, a);
        builder.addVertex(-0.5f, 0.5f, 0.0f).setUv(0.0f, 0.0f).setColor(r, g, b, a);

        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer(label, mesh.vertexBuffer());
        }
    }
}
