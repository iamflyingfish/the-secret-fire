package com.secretfire.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.secretfire.client.compat.IrisCompat;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Captures world-space {@code weapon_base} and {@code weapon_tip} matrix coordinates from
 * GeckoLib {@code GeoBone} render passes every frame into fixed-size primitive {@code float[]}
 * ring buffers (zero per-frame allocations) and emits a double-sided Catmull-Rom 3D slash ribbon
 * via {@link RenderTypes#entityTranslucentEmissive(Identifier)} ({@code DefaultVertexFormat.ENTITY}),
 * tinted by the active attack's JSON {@code trail_color}.
 */
public final class WeaponSlashTrailRenderer {
    public static final Identifier TRAIL_TEXTURE =
            Identifier.fromNamespaceAndPath("secretfire", "textures/entity/weapon_slash_trail.png");

    private static final int RING_CAPACITY = 12;
    private static final int SPLINE_SUBDIVISIONS = 6;
    private static final float TRAIL_FADE_OUT_SEC = 0.24f;
    private static final long STALE_NANOS = 750_000_000L;
    private static final float MIN_RIBBON_SPAN_SQ = 0.003f;
    private static final int DEFAULT_TRAIL_COLOR = 0xFFFF8C24;

    private static final Map<Integer, TrailState> TRAILS = new ConcurrentHashMap<>();

    private WeaponSlashTrailRenderer() {
    }

    public static void recordSample(
            int entityId,
            Vec3 weaponBaseWorld,
            Vec3 weaponTipWorld,
            boolean activeStrike,
            boolean hitstopActive,
            float intensity
    ) {
        recordSample(entityId, weaponBaseWorld, weaponTipWorld, activeStrike, hitstopActive, intensity, DEFAULT_TRAIL_COLOR);
    }

    public static void recordSample(
            int entityId,
            Vec3 weaponBaseWorld,
            Vec3 weaponTipWorld,
            boolean activeStrike,
            boolean hitstopActive,
            float intensity,
            int trailColorRgb
    ) {
        if (weaponBaseWorld == null || weaponTipWorld == null) {
            return;
        }
        TrailState state = TRAILS.computeIfAbsent(entityId, id -> new TrailState());
        EntityKeyframeAnimator.pruneMap(TRAILS, 32, entityId);
        state.latestBaseX = (float) weaponBaseWorld.x;
        state.latestBaseY = (float) weaponBaseWorld.y;
        state.latestBaseZ = (float) weaponBaseWorld.z;
        state.latestTipX = (float) weaponTipWorld.x;
        state.latestTipY = (float) weaponTipWorld.y;
        state.latestTipZ = (float) weaponTipWorld.z;
        state.hasLatest = true;
        state.hitstopFrozen = hitstopActive;
        if (activeStrike && trailColorRgb != 0) {
            state.trailColorRgb = trailColorRgb;
        }
        state.push(
                (float) weaponBaseWorld.x, (float) weaponBaseWorld.y, (float) weaponBaseWorld.z,
                (float) weaponTipWorld.x, (float) weaponTipWorld.y, (float) weaponTipWorld.z,
                activeStrike, Mth.clamp(intensity, 0.0f, 1.4f), System.nanoTime()
        );
    }

    public static Vec3 getLatestWeaponBase(int entityId) {
        TrailState st = TRAILS.get(entityId);
        return (st != null && st.hasLatest) ? new Vec3(st.latestBaseX, st.latestBaseY, st.latestBaseZ) : null;
    }

    public static Vec3 getLatestWeaponTip(int entityId) {
        TrailState st = TRAILS.get(entityId);
        return (st != null && st.hasLatest) ? new Vec3(st.latestTipX, st.latestTipY, st.latestTipZ) : null;
    }

    public static void submitSwordTrail(
            int entityId,
            Vec3 entityWorldPos,
            PoseStack poseStack,
            SubmitNodeCollector collector
    ) {
        if (entityWorldPos == null || poseStack == null || collector == null || ClientCosmicVisionState.isActive()) {
            return;
        }
        TrailState state = TRAILS.get(entityId);
        if (state == null) {
            return;
        }

        long now = System.nanoTime();
        if (now - state.lastSampleNanos > STALE_NANOS) {
            TRAILS.remove(entityId);
            return;
        }

        float dtSec = state.lastRenderNanos == 0L
                ? (1.0f / 60.0f)
                : Mth.clamp((now - state.lastRenderNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        state.lastRenderNanos = now;

        if (!state.hitstopFrozen) {
            if (state.active) {
                state.tailAlpha = Math.min(1.0f, state.tailAlpha + dtSec * 14.0f);
            } else {
                state.tailAlpha = Math.max(0.0f, state.tailAlpha - dtSec / TRAIL_FADE_OUT_SEC);
                if (state.tailAlpha <= 0.015f) {
                    state.clearSamples();
                    return;
                }
            }
        }

        if (state.count < 2) {
            return;
        }

        final int sampleCount = state.copyOrderedIntoScratch();
        final float[] snapBX = state.snapBaseX;
        final float[] snapBY = state.snapBaseY;
        final float[] snapBZ = state.snapBaseZ;
        final float[] snapTX = state.snapTipX;
        final float[] snapTY = state.snapTipY;
        final float[] snapTZ = state.snapTipZ;
        final float[] snapInt = state.snapIntensity;
        final float tailAlpha = state.tailAlpha;
        final int trailRgb = state.trailColorRgb;
        final float ox = (float) entityWorldPos.x;
        final float oy = (float) entityWorldPos.y;
        final float oz = (float) entityWorldPos.z;

        collector.order(2).submitCustomGeometry(poseStack, RenderTypes.entityTranslucentEmissive(TRAIL_TEXTURE), (pose, vc) -> {
            poseStack.pushPose();
            try {
                poseStack.last().set(pose);
                emitDoubleSidedCatmullRibbon(
                        poseStack.last(), vc,
                        snapBX, snapBY, snapBZ,
                        snapTX, snapTY, snapTZ,
                        snapInt, sampleCount,
                        tailAlpha, trailRgb,
                        ox, oy, oz
                );
            } finally {
                poseStack.popPose();
            }
        });
    }

    public static void reset() {
        TRAILS.clear();
    }

    private static void emitDoubleSidedCatmullRibbon(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float[] bxArr, float[] byArr, float[] bzArr,
            float[] txArr, float[] tyArr, float[] tzArr,
            float[] intArr, int n,
            float tailAlpha,
            int trailRgb,
            float originX,
            float originY,
            float originZ
    ) {
        if (n < 2) {
            return;
        }
        float baseR = (float) ((trailRgb >>> 16) & 0xFF);
        float baseG = (float) ((trailRgb >>> 8) & 0xFF);
        float baseB = (float) (trailRgb & 0xFF);

        float tailR = baseR * 0.45f;
        float tailG = baseG * 0.36f;
        float tailB = baseB * 0.28f;

        float hotR = Mth.lerp(0.45f, baseR, 255.0f);
        float hotG = Mth.lerp(0.45f, baseG, 242.0f);
        float hotB = Mth.lerp(0.45f, baseB, 200.0f);

        final float bloomScale = IrisCompat.isShaderPackInUse() ? 0.78f : 1.0f;
        final float tipHotR = Mth.lerp(0.62f, baseR, 255.0f);
        final float tipHotG = Mth.lerp(0.62f, baseG, 246.0f);
        final float tipHotB = Mth.lerp(0.62f, baseB, 212.0f);

        int totalSteps = (n - 1) * SPLINE_SUBDIVISIONS;
        float prevBX = bxArr[0];
        float prevBY = byArr[0];
        float prevBZ = bzArr[0];
        float prevTX = txArr[0];
        float prevTY = tyArr[0];
        float prevTZ = tzArr[0];
        float prevIntensity = intArr[0];

        for (int span = 0; span < n - 1; span++) {
            int i0 = Math.max(0, span - 1);
            int i1 = span;
            int i2 = span + 1;
            int i3 = Math.min(n - 1, span + 2);

            for (int sub = 1; sub <= SPLINE_SUBDIVISIONS; sub++) {
                float t = sub / (float) SPLINE_SUBDIVISIONS;
                float nextBX = evalCatmull(bxArr[i0], bxArr[i1], bxArr[i2], bxArr[i3], t);
                float nextBY = evalCatmull(byArr[i0], byArr[i1], byArr[i2], byArr[i3], t);
                float nextBZ = evalCatmull(bzArr[i0], bzArr[i1], bzArr[i2], bzArr[i3], t);
                float nextTX = evalCatmull(txArr[i0], txArr[i1], txArr[i2], txArr[i3], t);
                float nextTY = evalCatmull(tyArr[i0], tyArr[i1], tyArr[i2], tyArr[i3], t);
                float nextTZ = evalCatmull(tzArr[i0], tzArr[i1], tzArr[i2], tzArr[i3], t);
                float nextIntensity = Mth.lerp(t, intArr[i1], intArr[i2]);

                int stepIndex = span * SPLINE_SUBDIVISIONS + sub;
                float u0 = (stepIndex - 1) / (float) totalSteps;
                float u1 = stepIndex / (float) totalSteps;

                float fade0 = Mth.clamp(tailAlpha * prevIntensity * (0.16f + 0.84f * u0 * u0), 0.0f, 1.0f);
                float fade1 = Mth.clamp(tailAlpha * nextIntensity * (0.16f + 0.84f * u1 * u1), 0.0f, 1.0f);

                // Keep alpha >= 0.14 on visible ribbon spans while clamping peak under Iris bloom
                int a0 = Mth.clamp(Math.round((0.14f + 0.82f * fade0) * 255.0f * bloomScale), 36, 245);
                int a1 = Mth.clamp(Math.round((0.14f + 0.82f * fade1) * 255.0f * bloomScale), 36, 245);
                int baseA0 = Math.max(36, Math.round(a0 * 0.62f));
                int baseA1 = Math.max(36, Math.round(a1 * 0.62f));

                int r0 = Mth.clamp(Math.round(Mth.lerp(fade0, tailR, hotR)), 0, 255);
                int g0 = Mth.clamp(Math.round(Mth.lerp(fade0, tailG, hotG)), 0, 255);
                int b0 = Mth.clamp(Math.round(Mth.lerp(fade0, tailB, hotB)), 0, 255);
                int tr0 = Mth.clamp(Math.round(Mth.lerp(fade0, tailR, tipHotR)), 0, 255);
                int tg0 = Mth.clamp(Math.round(Mth.lerp(fade0, tailG, tipHotG)), 0, 255);
                int tb0 = Mth.clamp(Math.round(Mth.lerp(fade0, tailB, tipHotB)), 0, 255);

                int r1 = Mth.clamp(Math.round(Mth.lerp(fade1, tailR, hotR)), 0, 255);
                int g1 = Mth.clamp(Math.round(Mth.lerp(fade1, tailG, hotG)), 0, 255);
                int b1 = Mth.clamp(Math.round(Mth.lerp(fade1, tailB, hotB)), 0, 255);
                int tr1 = Mth.clamp(Math.round(Mth.lerp(fade1, tailR, tipHotR)), 0, 255);
                int tg1 = Mth.clamp(Math.round(Mth.lerp(fade1, tailG, tipHotG)), 0, 255);
                int tb1 = Mth.clamp(Math.round(Mth.lerp(fade1, tailB, tipHotB)), 0, 255);

                float b0x = prevBX - originX;
                float b0y = prevBY - originY;
                float b0z = prevBZ - originZ;
                float t0x = prevTX - originX;
                float t0y = prevTY - originY;
                float t0z = prevTZ - originZ;

                float b1x = nextBX - originX;
                float b1y = nextBY - originY;
                float b1z = nextBZ - originZ;
                float t1x = nextTX - originX;
                float t1y = nextTY - originY;
                float t1z = nextTZ - originZ;

                // Normal from blade span x motion tangent
                float sx = t0x - b0x;
                float sy = t0y - b0y;
                float sz = t0z - b0z;
                float mx = t1x - t0x;
                float my = t1y - t0y;
                float mz = t1z - t0z;
                float nx = sy * mz - sz * my;
                float ny = sz * mx - sx * mz;
                float nz = sx * my - sy * mx;
                float nLen = Mth.sqrt(nx * nx + ny * ny + nz * nz);
                if (nLen > 1.0e-5f) {
                    nx /= nLen;
                    ny /= nLen;
                    nz /= nLen;
                } else {
                    nx = 0.0f;
                    ny = 1.0f;
                    nz = 0.0f;
                }

                // Front winding (hotter outer blade tip fading smoothly into softer base edge)
                emitVertex(vc, pose, b0x, b0y, b0z, r0, g0, b0, baseA0, u0, 0.0f, nx, ny, nz);
                emitVertex(vc, pose, t0x, t0y, t0z, tr0, tg0, tb0, a0, u0, 1.0f, nx, ny, nz);
                emitVertex(vc, pose, t1x, t1y, t1z, tr1, tg1, tb1, a1, u1, 1.0f, nx, ny, nz);
                emitVertex(vc, pose, b1x, b1y, b1z, r1, g1, b1, baseA1, u1, 0.0f, nx, ny, nz);

                // Back winding (prevents face-culling invisibility from reverse camera angles)
                emitVertex(vc, pose, b1x, b1y, b1z, r1, g1, b1, baseA1, u1, 0.0f, -nx, -ny, -nz);
                emitVertex(vc, pose, t1x, t1y, t1z, tr1, tg1, tb1, a1, u1, 1.0f, -nx, -ny, -nz);
                emitVertex(vc, pose, t0x, t0y, t0z, tr0, tg0, tb0, a0, u0, 1.0f, -nx, -ny, -nz);
                emitVertex(vc, pose, b0x, b0y, b0z, r0, g0, b0, baseA0, u0, 0.0f, -nx, -ny, -nz);

                prevBX = nextBX;
                prevBY = nextBY;
                prevBZ = nextBZ;
                prevTX = nextTX;
                prevTY = nextTY;
                prevTZ = nextTZ;
                prevIntensity = nextIntensity;
            }
        }
    }

    private static void emitVertex(
            VertexConsumer vc,
            PoseStack.Pose pose,
            float x, float y, float z,
            int r, int g, int b, int a,
            float u, float v,
            float nx, float ny, float nz
    ) {
        vc.addVertex(pose, x, y, z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightCoordsUtil.FULL_BRIGHT)
                .setNormal(pose, nx, ny, nz);
    }

    private static float evalCatmull(float p0, float p1, float p2, float p3, float t) {
        float t2 = t * t;
        float t3 = t2 * t;
        return 0.5f * ((2.0f * p1)
                + (-p0 + p2) * t
                + (2.0f * p0 - 5.0f * p1 + 4.0f * p2 - p3) * t2
                + (-p0 + 3.0f * p1 - 3.0f * p2 + p3) * t3);
    }

    private static final class TrailState {
        final float[] baseX = new float[RING_CAPACITY];
        final float[] baseY = new float[RING_CAPACITY];
        final float[] baseZ = new float[RING_CAPACITY];
        final float[] tipX = new float[RING_CAPACITY];
        final float[] tipY = new float[RING_CAPACITY];
        final float[] tipZ = new float[RING_CAPACITY];
        final float[] ringIntensity = new float[RING_CAPACITY];

        final float[] snapBaseX = new float[RING_CAPACITY];
        final float[] snapBaseY = new float[RING_CAPACITY];
        final float[] snapBaseZ = new float[RING_CAPACITY];
        final float[] snapTipX = new float[RING_CAPACITY];
        final float[] snapTipY = new float[RING_CAPACITY];
        final float[] snapTipZ = new float[RING_CAPACITY];
        final float[] snapIntensity = new float[RING_CAPACITY];

        int head = 0;
        int count = 0;
        boolean active = false;
        boolean hitstopFrozen = false;
        float tailAlpha = 0.0f;
        int trailColorRgb = DEFAULT_TRAIL_COLOR;
        long lastSampleNanos = 0L;
        long lastRenderNanos = 0L;

        float latestBaseX = 0.0f;
        float latestBaseY = 0.0f;
        float latestBaseZ = 0.0f;
        float latestTipX = 0.0f;
        float latestTipY = 0.0f;
        float latestTipZ = 0.0f;
        boolean hasLatest = false;

        void push(
                float bx, float by, float bz,
                float tx, float ty, float tz,
                boolean newActive,
                float intensity,
                long nowNanos
        ) {
            this.lastSampleNanos = nowNanos;
            float dx = tx - bx;
            float dy = ty - by;
            float dz = tz - bz;
            boolean validWidth = (dx * dx + dy * dy + dz * dz) >= MIN_RIBBON_SPAN_SQ;
            if (newActive && !this.active) {
                clearSamples();
                this.tailAlpha = 1.0f;
            }
            this.active = newActive;

            if (!newActive || !validWidth) {
                return;
            }
            if (this.count >= 2) {
                int lastIdx = (this.head - 1 + RING_CAPACITY) % RING_CAPACITY;
                float bdx = this.baseX[lastIdx] - bx;
                float bdy = this.baseY[lastIdx] - by;
                float bdz = this.baseZ[lastIdx] - bz;
                float tdx = this.tipX[lastIdx] - tx;
                float tdy = this.tipY[lastIdx] - ty;
                float tdz = this.tipZ[lastIdx] - tz;
                if ((bdx * bdx + bdy * bdy + bdz * bdz) < 1.0e-5f
                        && (tdx * tdx + tdy * tdy + tdz * tdz) < 1.0e-5f) {
                    this.ringIntensity[lastIdx] = Math.max(this.ringIntensity[lastIdx], intensity);
                    return;
                }
            }
            int idx = this.head;
            this.baseX[idx] = bx;
            this.baseY[idx] = by;
            this.baseZ[idx] = bz;
            this.tipX[idx] = tx;
            this.tipY[idx] = ty;
            this.tipZ[idx] = tz;
            this.ringIntensity[idx] = intensity;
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

        int copyOrderedIntoScratch() {
            int n = this.count;
            int start = (this.head - n + RING_CAPACITY) % RING_CAPACITY;
            for (int i = 0; i < n; i++) {
                int src = (start + i) % RING_CAPACITY;
                snapBaseX[i] = baseX[src];
                snapBaseY[i] = baseY[src];
                snapBaseZ[i] = baseZ[src];
                snapTipX[i] = tipX[src];
                snapTipY[i] = tipY[src];
                snapTipZ[i] = tipZ[src];
                snapIntensity[i] = ringIntensity[src];
            }
            return n;
        }
    }
}
