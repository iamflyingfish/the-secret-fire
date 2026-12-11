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
 * Renders 16x16 voxel-quantized obsidian ash & ember weapon sweep trails for
 * Kor Zirhli Savasci and Eski Nobetci using an 8-frame ring buffer subdivided with
 * Catmull-Rom spline interpolation.
 */
public final class BossWeaponTrailRenderer {
    private static final int RING_CAPACITY = 8;
    private static final int SPLINE_SUBDIVISIONS = 4;
    private static final int WEAPON_SWORD = 0;
    private static final int WEAPON_WHIP = 1;
    private static final float TRAIL_FADE_OUT_SEC = 0.20f;
    private static final long STALE_NANOS = 500_000_000L;
    private static final double MIN_RIBBON_WIDTH_SQ = 0.0025;
    private static final double MIN_WHIP_SPAN = 0.55;

    private static final DualDepthPipeline TRAIL_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/boss_weapon_trail"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/boss_weapon_trail"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/boss_weapon_trail"))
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

    private static final Map<Long, TrailHistory> TRAILS = new ConcurrentHashMap<>();
    private static final List<TrailHistory> SCRATCH_DRAWABLE = new ArrayList<>();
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

    private BossWeaponTrailRenderer() {
    }

    public static void prewarmStep() {
        if (prewarmed || !RenderSystem.isOnRenderThread()) {
            return;
        }
        if (!IrisCompat.isShaderPackInUse()) {
            GfxBridge.prewarmPipeline(TRAIL_PIPELINE.vanilla());
        }
        prewarmed = true;
    }

    public static void recordSwordSample(int entityId, Vec3 baseWorld, Vec3 tipWorld, boolean active, float intensity) {
        recordSample(entityId, WEAPON_SWORD, baseWorld, tipWorld, active, intensity);
    }

    public static void recordWhipSample(int entityId, Vec3 midWorld, Vec3 tipWorld, boolean active, float intensity) {
        if (midWorld == null || tipWorld == null) {
            recordSample(entityId, WEAPON_WHIP, midWorld, tipWorld, active, intensity);
            return;
        }
        // Keep magma whip ribbon clearly readable even when whip_seg_5..whip_seg_6 span is tight
        Vec3 span = midWorld.subtract(tipWorld);
        double lenSq = span.lengthSqr();
        Vec3 adjustedMid = midWorld;
        if (lenSq > 1.0E-5 && lenSq < MIN_WHIP_SPAN * MIN_WHIP_SPAN) {
            adjustedMid = tipWorld.add(span.scale(MIN_WHIP_SPAN / Math.sqrt(lenSq)));
        }
        recordSample(entityId, WEAPON_WHIP, adjustedMid, tipWorld, active, intensity);
    }

    private static void recordSample(
            int entityId,
            int weaponKind,
            Vec3 baseWorld,
            Vec3 tipWorld,
            boolean active,
            float intensity
    ) {
        long key = (((long) entityId) << 1) | (weaponKind & 1L);
        TrailHistory history = TRAILS.computeIfAbsent(key, k -> new TrailHistory(weaponKind));
        history.push(baseWorld, tipWorld, active, Mth.clamp(intensity, 0.0f, 1.5f), System.nanoTime());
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
                () -> "SecretFire Boss Weapon Trails",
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
        if (ClientCosmicVisionState.isActive() || TRAILS.isEmpty()) {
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

        List<TrailHistory> drawableTrails = SCRATCH_DRAWABLE;
        drawableTrails.clear();
        int totalQuads = 0;

        Iterator<Map.Entry<Long, TrailHistory>> it = TRAILS.entrySet().iterator();
        while (it.hasNext()) {
            TrailHistory history = it.next().getValue();
            if (now - history.lastSampleNanos > STALE_NANOS) {
                it.remove();
                continue;
            }
            if (history.active) {
                history.tailAlpha = Math.min(1.0f, history.tailAlpha + dtSec * 12.0f);
            } else {
                history.tailAlpha = Math.max(0.0f, history.tailAlpha - dtSec / TRAIL_FADE_OUT_SEC);
                if (history.tailAlpha <= 0.01f) {
                    history.clearSamples();
                    continue;
                }
            }
            if (history.count >= 2) {
                drawableTrails.add(history);
                totalQuads += (history.count - 1) * SPLINE_SUBDIVISIONS;
            }
        }

        if (totalQuads <= 0) {
            return false;
        }

        float timeSec = ((gameTime & 0xFFFFFL) + partialTicks) / 20.0f;

        int vertexFormatSize = DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(totalQuads * 4 * vertexFormatSize);
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );

        int emittedQuads = 0;
        for (TrailHistory history : drawableTrails) {
            emittedQuads += emitSplineTrailQuads(builder, history, camPos);
        }
        if (emittedQuads <= 0) {
            GfxBridge.discardScratchBuilder(builder);
            return false;
        }

        try (MeshData mesh = builder.buildOrThrow()) {
            preparedVertexSlice = GfxBridge.uploadTransientVertexBuffer(
                    "SecretFire Boss Weapon Trails",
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
        pass.setPipeline(TRAIL_PIPELINE.select());
        pass.setDynamicTransforms(SCRATCH_MV.set(PREPARED_BASE_VIEW_ROT), SCRATCH_COLOR, SCRATCH_ZERO, SCRATCH_PARAMS);
        pass.setVertexBuffer(0, vertexSlice);
        pass.setQuadIndexBuffer(indexCount);
        pass.drawIndexed(indexCount, 1, 0, 0, 0);
    }

    public static void reset() {
        TRAILS.clear();
        lastRenderNanos = 0L;
    }

    private static int emitSplineTrailQuads(BufferBuilder builder, TrailHistory history, Vec3 camPos) {
        int n = history.count;
        if (n < 2) {
            return 0;
        }
        TrailSample[] ordered = history.orderedScratch;
        history.copyOrderedTo(ordered);

        boolean isWhip = history.weaponKind == WEAPON_WHIP;
        int tintR = 255;
        int tintG = isWhip ? 156 : 196;
        int tintB = isWhip ? 96 : 132;

        int totalSteps = (n - 1) * SPLINE_SUBDIVISIONS;
        int quads = 0;

        Vec3 prevBase = ordered[0].base;
        Vec3 prevTip = ordered[0].tip;
        float prevIntensity = ordered[0].intensity;

        for (int span = 0; span < n - 1; span++) {
            TrailSample s0 = ordered[Math.max(0, span - 1)];
            TrailSample s1 = ordered[span];
            TrailSample s2 = ordered[span + 1];
            TrailSample s3 = ordered[Math.min(n - 1, span + 2)];

            for (int sub = 1; sub <= SPLINE_SUBDIVISIONS; sub++) {
                float t = sub / (float) SPLINE_SUBDIVISIONS;
                Vec3 nextBase = evalCatmullRom(s0.base, s1.base, s2.base, s3.base, t);
                Vec3 nextTip = evalCatmullRom(s0.tip, s1.tip, s2.tip, s3.tip, t);
                float nextIntensity = Mth.lerp(t, s1.intensity, s2.intensity);

                int stepIndex = span * SPLINE_SUBDIVISIONS + sub;
                float u0 = (stepIndex - 1) / (float) totalSteps;
                float u1 = stepIndex / (float) totalSteps;

                int alpha0 = Mth.clamp(Math.round(history.tailAlpha * prevIntensity * (0.18f + 0.82f * u0) * 235.0f), 0, 255);
                int alpha1 = Mth.clamp(Math.round(history.tailAlpha * nextIntensity * (0.18f + 0.82f * u1) * 235.0f), 0, 255);

                float b0x = (float) (prevBase.x - camPos.x);
                float b0y = (float) (prevBase.y - camPos.y);
                float b0z = (float) (prevBase.z - camPos.z);
                float t0x = (float) (prevTip.x - camPos.x);
                float t0y = (float) (prevTip.y - camPos.y);
                float t0z = (float) (prevTip.z - camPos.z);

                float b1x = (float) (nextBase.x - camPos.x);
                float b1y = (float) (nextBase.y - camPos.y);
                float b1z = (float) (nextBase.z - camPos.z);
                float t1x = (float) (nextTip.x - camPos.x);
                float t1y = (float) (nextTip.y - camPos.y);
                float t1z = (float) (nextTip.z - camPos.z);

                builder.addVertex(b0x, b0y, b0z).setUv(u0, 0.0f).setColor(tintR, tintG, tintB, alpha0);
                builder.addVertex(t0x, t0y, t0z).setUv(u0, 1.0f).setColor(tintR, tintG, tintB, alpha0);
                builder.addVertex(t1x, t1y, t1z).setUv(u1, 1.0f).setColor(tintR, tintG, tintB, alpha1);
                builder.addVertex(b1x, b1y, b1z).setUv(u1, 0.0f).setColor(tintR, tintG, tintB, alpha1);
                quads++;

                prevBase = nextBase;
                prevTip = nextTip;
                prevIntensity = nextIntensity;
            }
        }
        return quads;
    }

    private static Vec3 evalCatmullRom(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float t) {
        double t2 = t * t;
        double t3 = t2 * t;
        double x = 0.5 * ((2.0 * p1.x)
                + (-p0.x + p2.x) * t
                + (2.0 * p0.x - 5.0 * p1.x + 4.0 * p2.x - p3.x) * t2
                + (-p0.x + 3.0 * p1.x - 3.0 * p2.x + p3.x) * t3);
        double y = 0.5 * ((2.0 * p1.y)
                + (-p0.y + p2.y) * t
                + (2.0 * p0.y - 5.0 * p1.y + 4.0 * p2.y - p3.y) * t2
                + (-p0.y + 3.0 * p1.y - 3.0 * p2.y + p3.y) * t3);
        double z = 0.5 * ((2.0 * p1.z)
                + (-p0.z + p2.z) * t
                + (2.0 * p0.z - 5.0 * p1.z + 4.0 * p2.z - p3.z) * t2
                + (-p0.z + 3.0 * p1.z - 3.0 * p2.z + p3.z) * t3);
        return new Vec3(x, y, z);
    }

    private static final class TrailSample {
        Vec3 base = Vec3.ZERO;
        Vec3 tip = Vec3.ZERO;
        float intensity = 0.0f;
    }

    private static final class TrailHistory {
        final int weaponKind;
        final TrailSample[] ring = new TrailSample[RING_CAPACITY];
        final TrailSample[] orderedScratch = new TrailSample[RING_CAPACITY];
        int head = 0; // next write slot
        int count = 0;
        boolean active = false;
        float tailAlpha = 0.0f;
        long lastSampleNanos = 0L;

        TrailHistory(int weaponKind) {
            this.weaponKind = weaponKind;
            for (int i = 0; i < RING_CAPACITY; i++) {
                this.ring[i] = new TrailSample();
            }
        }

        void push(Vec3 baseWorld, Vec3 tipWorld, boolean newActive, float intensity, long nowNanos) {
            this.lastSampleNanos = nowNanos;
            boolean validWidth = baseWorld != null && tipWorld != null
                    && baseWorld.distanceToSqr(tipWorld) >= MIN_RIBBON_WIDTH_SQ;

            if (newActive && !this.active) {
                clearSamples();
                this.tailAlpha = 1.0f;
            }
            this.active = newActive;

            if (!newActive || !validWidth) {
                return;
            }

            if (this.count >= 2) {
                TrailSample latest = this.ring[(this.head - 1 + RING_CAPACITY) % RING_CAPACITY];
                if (latest.base.distanceToSqr(baseWorld) < 1.0E-5 && latest.tip.distanceToSqr(tipWorld) < 1.0E-5) {
                    latest.intensity = Math.max(latest.intensity, intensity);
                    return;
                }
            }

            TrailSample slot = this.ring[this.head];
            slot.base = baseWorld;
            slot.tip = tipWorld;
            slot.intensity = intensity;
            this.head = (this.head + 1) % RING_CAPACITY;
            if (this.count < RING_CAPACITY) {
                this.count++;
            }
        }

        void clearSamples() {
            this.head = 0;
            this.count = 0;
            this.tailAlpha = 0.0f;
        }

        void copyOrderedTo(TrailSample[] out) {
            int start = (this.head - this.count + RING_CAPACITY) % RING_CAPACITY;
            for (int i = 0; i < this.count; i++) {
                out[i] = this.ring[(start + i) % RING_CAPACITY];
            }
        }
    }
}
