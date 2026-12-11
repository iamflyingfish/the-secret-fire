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
import com.secretfire.entity.BossHitboxGeometry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders 16x16 voxel-quantized dying-ember (#B84A14) and dark basalt ash (#4A4A52)
 * energy tethers ("Kilitlenme Protokolü: Ocak Bağı") from the boss's chest core
 * ({@code core_heart}) to Ana Ocak and the nearest embedded arena monolith pillars.
 */
public final class BossHearthTetherRenderer {
    private static final int SEGMENTS_PER_STRAND = 14;
    private static final float FADE_IN_RATE = 3.2f;
    private static final float FADE_OUT_RATE = 4.0f;
    private static final long STALE_NANOS = 600_000_000L;

    private static final int[][] ARENA_MONOLITH_OFFSETS = {
            {14, 0}, {-14, 0}, {0, 14}, {0, -14},
            {10, 10}, {-10, 10}, {10, -10}, {-10, -10}
    };

    private static final DualDepthPipeline TETHER_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/boss_hearth_tether"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/boss_hearth_tether"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/boss_hearth_tether"))
                    .globals()
                    .projection()
                    .dynamicTransforms()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.TRANSLUCENT)
                    .build()
    );

    private static final Map<Integer, TetherInstance> INSTANCES = new ConcurrentHashMap<>();
    private static final List<TetherInstance> SCRATCH_DRAWABLE = new ArrayList<>();
    private static final Matrix4f SCRATCH_MV = new Matrix4f();
    private static final Matrix4f SCRATCH_PARAMS = new Matrix4f();
    private static final Vector4f SCRATCH_COL0 = new Vector4f();
    private static final Vector4f SCRATCH_COLOR = new Vector4f(1.0f, 1.0f, 1.0f, 1.0f);
    private static final Vector3f SCRATCH_ZERO = new Vector3f();
    private static volatile boolean prewarmed = false;
    private static long lastRenderNanos = 0L;
    private static GfxBridge.GfxSlice preparedVertexSlice;
    private static int preparedEmittedQuads = 0;
    private static float preparedTimeSec = 0.0f;
    private static final Matrix4f PREPARED_BASE_VIEW_ROT = new Matrix4f();

    private BossHearthTetherRenderer() {
    }

    public static void prewarmStep() {
        if (prewarmed || !RenderSystem.isOnRenderThread()) {
            return;
        }
        if (!IrisCompat.isShaderPackInUse()) {
            GfxBridge.prewarmPipeline(TETHER_PIPELINE.vanilla());
        }
        prewarmed = true;
    }

    public static void recordCoreTetherSample(
            int entityId,
            Vec3 coreWorldPos,
            BlockPos anchorPos,
            boolean active
    ) {
        if (coreWorldPos == null || anchorPos == null) {
            return;
        }
        TetherInstance inst = INSTANCES.computeIfAbsent(entityId, k -> new TetherInstance());
        inst.corePos = coreWorldPos;
        inst.anchorPos = anchorPos;
        inst.active = active;
        inst.lastUpdateNanos = System.nanoTime();
    }

    public static void reset() {
        INSTANCES.clear();
        lastRenderNanos = 0L;
    }

    public static void onEndMain(LevelRenderContext context) {
        if (IrisCompat.isShaderPackInUse()) {
            return;
        }
        renderInternal(
                GfxBridge.mainRenderTarget(context),
                context.levelState().cameraRenderState.pos,
                context.levelState().cameraRenderState.viewRotationMatrix,
                context.levelState().gameTime,
                GfxBridge.partialTicks(context)
        );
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
                () -> "SecretFire Boss Hearth Tethers",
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
        preparedVertexSlice = null;
        preparedEmittedQuads = 0;
        if (ClientCosmicVisionState.isActive() || INSTANCES.isEmpty()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !IrisCompat.isRenderTargetValid(mainTarget)) {
            return false;
        }
        if (camPos == null || baseViewRot == null) {
            return false;
        }

        long now = System.nanoTime();
        float dtSec = lastRenderNanos == 0L
                ? (1.0f / 60.0f)
                : Mth.clamp((now - lastRenderNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastRenderNanos = now;

        List<TetherInstance> drawable = SCRATCH_DRAWABLE;
        drawable.clear();
        Iterator<Map.Entry<Integer, TetherInstance>> it = INSTANCES.entrySet().iterator();
        while (it.hasNext()) {
            TetherInstance inst = it.next().getValue();
            if (now - inst.lastUpdateNanos > STALE_NANOS) {
                it.remove();
                continue;
            }
            if (inst.active) {
                inst.alpha = Math.min(1.0f, inst.alpha + dtSec * FADE_IN_RATE);
            } else {
                inst.alpha = Math.max(0.0f, inst.alpha - dtSec * FADE_OUT_RATE);
                if (inst.alpha <= 0.01f) {
                    continue;
                }
            }
            if (inst.corePos != null && inst.anchorPos != null) {
                drawable.add(inst);
            }
        }

        if (drawable.isEmpty()) {
            return false;
        }

        float timeSec = ((gameTime & 0xFFFFFL) + partialTicks) / 20.0f;

        // Each instance renders 3 strands (1 primary to Ana Ocak + 2 secondary to nearest arena monoliths),
        // each strand composed of 2 crossed orthogonal ribbons * SEGMENTS_PER_STRAND quads
        int maxQuads = drawable.size() * 3 * 2 * SEGMENTS_PER_STRAND;
        int vertexFormatSize = DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();

        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(maxQuads * 4 * vertexFormatSize);
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );

        int emittedQuads = 0;
        for (TetherInstance inst : drawable) {
            emittedQuads += emitBossTetherStrands(builder, inst, camPos, timeSec);
        }
        if (emittedQuads <= 0) {
            GfxBridge.discardScratchBuilder(builder);
            return false;
        }

        try (MeshData mesh = builder.buildOrThrow()) {
            preparedVertexSlice = GfxBridge.uploadTransientVertexBuffer(
                    "SecretFire Boss Hearth Tethers",
                    mesh.vertexBuffer(),
                    vertexFormatSize
            );
        }
        if (preparedVertexSlice == null) {
            return false;
        }
        preparedEmittedQuads = emittedQuads;
        preparedTimeSec = timeSec;
        PREPARED_BASE_VIEW_ROT.set(baseViewRot);
        return true;
    }

    public static void drawEndMain(GfxBridge.GfxPass pass) {
        GfxBridge.GfxSlice vertexSlice = preparedVertexSlice;
        preparedVertexSlice = null;
        if (pass == null || vertexSlice == null || preparedEmittedQuads <= 0) {
            return;
        }
        int indexCount = preparedEmittedQuads * 6;
        SCRATCH_PARAMS.identity().setColumn(0, SCRATCH_COL0.set(preparedTimeSec, 0.0f, 0.0f, 0.0f));
        pass.bindDefaultUniforms();
        pass.setPipeline(TETHER_PIPELINE.select());
        pass.setDynamicTransforms(SCRATCH_MV.set(PREPARED_BASE_VIEW_ROT), SCRATCH_COLOR, SCRATCH_ZERO, SCRATCH_PARAMS);
        pass.setVertexBuffer(0, vertexSlice);
        pass.setQuadIndexBuffer(indexCount);
        pass.drawIndexed(indexCount, 1, 0, 0, 0);
    }

    private static int emitBossTetherStrands(
            BufferBuilder builder,
            TetherInstance inst,
            Vec3 camPos,
            float timeSec
    ) {
        Vec3 core = inst.corePos;
        BlockPos anchor = inst.anchorPos;
        Vec3 primaryTarget = new Vec3(anchor.getX() + 0.5, anchor.getY() + 0.85, anchor.getZ() + 0.5);

        int quads = 0;
        // 1. Primary Ocak Bağı strand from chest core directly to Ana Ocak / altar center
        quads += emitVoxelCatenaryStrand(builder, core, primaryTarget, camPos, 0.24f, inst.alpha, timeSec, 0.0f);

        // 2. Two secondary strands to the two closest embedded basalt monolith pillars around the arena
        int bestIdx1 = -1;
        int bestIdx2 = -1;
        double bestDist1 = Double.MAX_VALUE;
        double bestDist2 = Double.MAX_VALUE;

        for (int i = 0; i < ARENA_MONOLITH_OFFSETS.length; i++) {
            double px = anchor.getX() + ARENA_MONOLITH_OFFSETS[i][0] + 0.5;
            double pz = anchor.getZ() + ARENA_MONOLITH_OFFSETS[i][1] + 0.5;
            double dSq = (core.x - px) * (core.x - px) + (core.z - pz) * (core.z - pz);
            if (dSq < bestDist1) {
                bestDist2 = bestDist1;
                bestIdx2 = bestIdx1;
                bestDist1 = dSq;
                bestIdx1 = i;
            } else if (dSq < bestDist2) {
                bestDist2 = dSq;
                bestIdx2 = i;
            }
        }

        if (bestIdx1 >= 0 && bestDist1 <= 24.0 * 24.0) {
            Vec3 m1 = new Vec3(
                    anchor.getX() + ARENA_MONOLITH_OFFSETS[bestIdx1][0] + 0.5,
                    anchor.getY() + 2.25,
                    anchor.getZ() + ARENA_MONOLITH_OFFSETS[bestIdx1][1] + 0.5
            );
            quads += emitVoxelCatenaryStrand(builder, core, m1, camPos, 0.17f, inst.alpha * 0.84f, timeSec, 1.7f);
        }
        if (bestIdx2 >= 0 && bestDist2 <= 24.0 * 24.0) {
            Vec3 m2 = new Vec3(
                    anchor.getX() + ARENA_MONOLITH_OFFSETS[bestIdx2][0] + 0.5,
                    anchor.getY() + 2.25,
                    anchor.getZ() + ARENA_MONOLITH_OFFSETS[bestIdx2][1] + 0.5
            );
            quads += emitVoxelCatenaryStrand(builder, core, m2, camPos, 0.17f, inst.alpha * 0.84f, timeSec, 3.4f);
        }

        return quads;
    }

    private static int emitVoxelCatenaryStrand(
            BufferBuilder builder,
            Vec3 start,
            Vec3 end,
            Vec3 camPos,
            float halfWidth,
            float alpha,
            float timeSec,
            float phaseOffset
    ) {
        double totalDist = start.distanceTo(end);
        if (totalDist < 0.35 || totalDist > 34.0) {
            return 0;
        }

        Vec3 dir = end.subtract(start).normalize();
        Vec3 refUp = Math.abs(dir.y) > 0.92 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
        Vec3 sideA = dir.cross(refUp).normalize().scale(halfWidth);
        Vec3 sideB = dir.cross(sideA).normalize().scale(halfWidth);

        double sag = Math.min(0.85, totalDist * 0.075);
        int aInt = Mth.clamp(Math.round(alpha * 238.0f), 0, 255);
        int quads = 0;

        Vec3 prevPt = sampleSnappedCatenaryPoint(start, end, 0.0, sag, timeSec, phaseOffset);
        float prevU = 0.0f;

        for (int s = 1; s <= SEGMENTS_PER_STRAND; s++) {
            double t = s / (double) SEGMENTS_PER_STRAND;
            Vec3 nextPt = sampleSnappedCatenaryPoint(start, end, t, sag, timeSec, phaseOffset);
            float nextU = (float) (t * totalDist);

            quads += emitRibbonQuad(builder, prevPt, nextPt, sideA, camPos, prevU, nextU, aInt);
            quads += emitRibbonQuad(builder, prevPt, nextPt, sideB, camPos, prevU, nextU, aInt);

            prevPt = nextPt;
            prevU = nextU;
        }
        return quads;
    }

    private static Vec3 sampleSnappedCatenaryPoint(
            Vec3 start,
            Vec3 end,
            double t,
            double sag,
            float timeSec,
            float phaseOffset
    ) {
        double sinPi = Math.sin(t * Math.PI);
        double wave = Math.sin(t * Math.PI * 2.0 + timeSec * 2.8 + phaseOffset) * 0.06 * sinPi;
        double x = Mth.lerp(t, start.x, end.x) + wave;
        double y = Mth.lerp(t, start.y, end.y) - sag * sinPi;
        double z = Mth.lerp(t, start.z, end.z) - wave;
        if (t > 0.02 && t < 0.98) {
            // Snap intermediate tether control points onto the 16x16 voxel grid
            x = BossHitboxGeometry.snapVoxel16(x);
            y = BossHitboxGeometry.snapVoxel16(y);
            z = BossHitboxGeometry.snapVoxel16(z);
        }
        return new Vec3(x, y, z);
    }

    private static int emitRibbonQuad(
            BufferBuilder builder,
            Vec3 p0,
            Vec3 p1,
            Vec3 halfOffset,
            Vec3 camPos,
            float u0,
            float u1,
            int alpha
    ) {
        float x0a = (float) (p0.x - halfOffset.x - camPos.x);
        float y0a = (float) (p0.y - halfOffset.y - camPos.y);
        float z0a = (float) (p0.z - halfOffset.z - camPos.z);

        float x0b = (float) (p0.x + halfOffset.x - camPos.x);
        float y0b = (float) (p0.y + halfOffset.y - camPos.y);
        float z0b = (float) (p0.z + halfOffset.z - camPos.z);

        float x1b = (float) (p1.x + halfOffset.x - camPos.x);
        float y1b = (float) (p1.y + halfOffset.y - camPos.y);
        float z1b = (float) (p1.z + halfOffset.z - camPos.z);

        float x1a = (float) (p1.x - halfOffset.x - camPos.x);
        float y1a = (float) (p1.y - halfOffset.y - camPos.y);
        float z1a = (float) (p1.z - halfOffset.z - camPos.z);

        builder.addVertex(x0a, y0a, z0a).setUv(u0, 0.0f).setColor(255, 255, 255, alpha);
        builder.addVertex(x0b, y0b, z0b).setUv(u0, 1.0f).setColor(255, 255, 255, alpha);
        builder.addVertex(x1b, y1b, z1b).setUv(u1, 1.0f).setColor(255, 255, 255, alpha);
        builder.addVertex(x1a, y1a, z1a).setUv(u1, 0.0f).setColor(255, 255, 255, alpha);
        return 1;
    }

    private static final class TetherInstance {
        Vec3 corePos;
        BlockPos anchorPos;
        boolean active;
        float alpha = 0.0f;
        long lastUpdateNanos;
    }
}
