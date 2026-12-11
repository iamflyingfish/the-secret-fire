package com.secretfire.client;

import com.geckolib.animation.state.BoneSnapshot;
import com.geckolib.cache.model.GeoBone;
import com.geckolib.renderer.base.BoneSnapshots;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Shared hierarchical keyframe animation engine for The Secret Fire (MC 26.3 Fabric + GeckoLib 5.5.7).
 * <p>
 * Supports:
 * <ul>
 *   <li>Parent-child bone hierarchies (e.g. {@code root -> pelvis -> torso -> shoulder -> forearm -> weapon})
 *       with cumulative pivot/rotation propagation and chain follow-through lag.</li>
 *   <li>Motion-design easing curves ({@link #EASE_IN_CUBIC}, {@link #EASE_OUT_BACK}, {@link #EASE_IN_OUT},
 *       {@link #EASE_IN_OUT_SINE}, {@link #EASE_IN_EXPO}, {@link #EASE_OUT_EXPO}, {@link #SMOOTHSTEP}).</li>
 *   <li>Shortest-path angular interpolation ({@link #rotLerp(float, float, float)} / {@link #rotLerpDeg}) and
 *       frame-rate independent damping ({@link #damp}, {@link #dampAngleRad}).</li>
 *   <li>Reusable {@link KeyframeClip} evaluation by raw time or normalized progress {@code [0..1]}.</li>
 *   <li>Unified application to both vanilla {@link ModelPart} rigs / {@link PoseStack} custom renderers and
 *       GeckoLib {@link BoneSnapshots} / {@link GeoBone} trees.</li>
 * </ul>
 */
public final class EntityKeyframeAnimator {

    private EntityKeyframeAnimator() {
    }

    // Easing curves

    @FunctionalInterface
    public interface Easing {
        float apply(float t);
    }

    public static final Easing EASE_LINEAR = EntityKeyframeAnimator::easeLinear;
    public static final Easing EASE_IN_CUBIC = EntityKeyframeAnimator::easeInCubic;
    public static final Easing EASE_OUT_CUBIC = EntityKeyframeAnimator::easeOutCubic;
    public static final Easing EASE_IN_OUT = EntityKeyframeAnimator::easeInOut;
    public static final Easing EASE_IN_OUT_SINE = EntityKeyframeAnimator::easeInOutSine;
    public static final Easing EASE_OUT_BACK = EntityKeyframeAnimator::easeOutBack;
    public static final Easing EASE_IN_EXPO = EntityKeyframeAnimator::easeInExpo;
    public static final Easing EASE_OUT_EXPO = EntityKeyframeAnimator::easeOutExpo;
    public static final Easing SMOOTHSTEP = EntityKeyframeAnimator::smoothstep;

    public static float clamp01(float t) {
        return Mth.clamp(t, 0.0f, 1.0f);
    }

    public static float easeLinear(float t) {
        return clamp01(t);
    }

    /** Accelerating anticipation or heavy drop onset (cubic). */
    public static float easeInCubic(float t) {
        float x = clamp01(t);
        return x * x * x;
    }

    /** Decelerating settle into rest pose (cubic). */
    public static float easeOutCubic(float t) {
        float inv = 1.0f - clamp01(t);
        return 1.0f - inv * inv * inv;
    }

    /** Symmetric acceleration and deceleration for transitions and recovery. */
    public static float easeInOut(float t) {
        float x = clamp01(t);
        if (x < 0.5f) {
            return 4.0f * x * x * x;
        }
        float inv = -2.0f * x + 2.0f;
        return 1.0f - (inv * inv * inv) * 0.5f;
    }

    /** Seamless sinusoidal ease for ambient breathing and idle loops. */
    public static float easeInOutSine(float t) {
        float x = clamp01(t);
        return 0.5f - 0.5f * Mth.cos(Mth.PI * x);
    }

    /** Deceleration with tactile overshoot (~10% back bounce) for telegraphs and impact pops. */
    public static float easeOutBack(float t) {
        float x = clamp01(t);
        final float c1 = 1.70158f;
        final float c3 = c1 + 1.0f;
        float u = x - 1.0f;
        return 1.0f + c3 * u * u * u + c1 * u * u;
    }

    /** Snap acceleration curve for high-energy strike impacts. */
    public static float easeInExpo(float t) {
        float x = clamp01(t);
        return x <= 0.001f ? 0.0f : (float) Math.pow(2.0, 10.0 * (x - 1.0));
    }

    /** Rapid initial release with long settle tail. */
    public static float easeOutExpo(float t) {
        float x = clamp01(t);
        return x >= 0.999f ? 1.0f : 1.0f - (float) Math.pow(2.0, -10.0 * x);
    }

    public static float smoothstep(float t) {
        float x = clamp01(t);
        return x * x * (3.0f - 2.0f * x);
    }

    public static float smoothstep(float edge0, float edge1, float x) {
        float span = Math.max(1.0e-5f, edge1 - edge0);
        return smoothstep((x - edge0) / span);
    }

    // Angular and damped interpolation helpers

    /** Wraps an angle in radians into {@code [-PI, PI)}. */
    public static float wrapRadians(float rad) {
        float wrapped = (rad + Mth.PI) % Mth.TWO_PI;
        if (wrapped < 0.0f) {
            wrapped += Mth.TWO_PI;
        }
        return wrapped - Mth.PI;
    }

    /** Shortest-path angular interpolation in radians. */
    public static float rotLerp(float alpha, float fromRad, float toRad) {
        return fromRad + wrapRadians(toRad - fromRad) * alpha;
    }

    /** Shortest-path angular interpolation in degrees. */
    public static float rotLerpDeg(float alpha, float fromDeg, float toDeg) {
        return Mth.rotLerp(alpha, fromDeg, toDeg);
    }

    /** Standard uniform Catmull-Rom cubic spline across 4 scalar control points. */
    public static float catmullRom(float p0, float p1, float p2, float p3, float t) {
        float u = clamp01(t);
        float u2 = u * u;
        float u3 = u2 * u;
        return 0.5f * ((2.0f * p1)
                + (-p0 + p2) * u
                + (2.0f * p0 - 5.0f * p1 + 4.0f * p2 - p3) * u2
                + (-p0 + 3.0f * p1 - 3.0f * p2 + p3) * u3);
    }

    /** Shortest-path wrapped Catmull-Rom spline in radians (unwraps neighbors around p1). */
    public static float catmullRomAngleRad(float p0, float p1, float p2, float p3, float t) {
        float a0 = p1 + wrapRadians(p0 - p1);
        float a2 = p1 + wrapRadians(p2 - p1);
        float a3 = a2 + wrapRadians(p3 - a2);
        return wrapRadians(catmullRom(a0, p1, a2, a3, t));
    }

    /** Converts delta-time and exponential rate into a frame-rate independent lerp alpha. */
    public static float dampAlpha(float rate, float dtSec) {
        if (dtSec <= 0.0f || rate <= 0.0f) {
            return 0.0f;
        }
        return clamp01(1.0f - (float) Math.exp(-rate * dtSec));
    }

    /** Frame-rate independent scalar damping toward {@code target}. */
    public static float damp(float current, float target, float rate, float dtSec) {
        return Mth.lerp(dampAlpha(rate, dtSec), current, target);
    }

    /** Frame-rate independent shortest-path angular damping in radians. */
    public static float dampAngleRad(float currentRad, float targetRad, float rate, float dtSec) {
        return rotLerp(dampAlpha(rate, dtSec), currentRad, targetRad);
    }

    /** Per-entity yaw velocity tracker shared cleanly by creature GeoModels & renderers. */
    public static final class YawVelTracker {
        private int lastTick = Integer.MIN_VALUE;
        private float prevBodyYawDeg = Float.NaN;
        private float smoothedYawVelRad = 0.0f;

        public float sample(int entityTick, float bodyYawDeg, boolean hitstopActive) {
            if (!hitstopActive && this.lastTick != entityTick) {
                this.lastTick = entityTick;
                float dYaw = Float.isNaN(this.prevBodyYawDeg)
                        ? 0.0f
                        : Mth.wrapDegrees(bodyYawDeg - this.prevBodyYawDeg);
                this.prevBodyYawDeg = bodyYawDeg;
                this.smoothedYawVelRad = Mth.lerp(
                        0.38f,
                        this.smoothedYawVelRad,
                        Mth.clamp(dYaw * Mth.DEG_TO_RAD, -0.38f, 0.38f)
                );
            }
            return this.smoothedYawVelRad;
        }
    }

    // Pose data containers

    /**
     * Mutable transform for a single bone (translations in model units / 16ths of a block,
     * Euler rotations in radians applied in Z-Y-X order matching Minecraft and GeckoLib).
     */
    public static final class BonePose {
        public float tx;
        public float ty;
        public float tz;
        public float rx;
        public float ry;
        public float rz;
        public float sx = 1.0f;
        public float sy = 1.0f;
        public float sz = 1.0f;

        public BonePose() {
        }

        public BonePose(float tx, float ty, float tz, float rx, float ry, float rz, float sx, float sy, float sz) {
            this.tx = tx;
            this.ty = ty;
            this.tz = tz;
            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
            this.sx = sx;
            this.sy = sy;
            this.sz = sz;
        }

        public static BonePose identity() {
            return new BonePose();
        }

        public BonePose reset() {
            this.tx = 0.0f;
            this.ty = 0.0f;
            this.tz = 0.0f;
            this.rx = 0.0f;
            this.ry = 0.0f;
            this.rz = 0.0f;
            this.sx = 1.0f;
            this.sy = 1.0f;
            this.sz = 1.0f;
            return this;
        }

        public BonePose copyFrom(BonePose other) {
            this.tx = other.tx;
            this.ty = other.ty;
            this.tz = other.tz;
            this.rx = other.rx;
            this.ry = other.ry;
            this.rz = other.rz;
            this.sx = other.sx;
            this.sy = other.sy;
            this.sz = other.sz;
            return this;
        }

        public BonePose setPos(float x, float y, float z) {
            this.tx = x;
            this.ty = y;
            this.tz = z;
            return this;
        }

        public BonePose addPos(float dx, float dy, float dz) {
            this.tx += dx;
            this.ty += dy;
            this.tz += dz;
            return this;
        }

        public BonePose setRot(float xRad, float yRad, float zRad) {
            this.rx = xRad;
            this.ry = yRad;
            this.rz = zRad;
            return this;
        }

        public BonePose setRotDeg(float xDeg, float yDeg, float zDeg) {
            this.rx = xDeg * Mth.DEG_TO_RAD;
            this.ry = yDeg * Mth.DEG_TO_RAD;
            this.rz = zDeg * Mth.DEG_TO_RAD;
            return this;
        }

        public BonePose addRot(float dxRad, float dyRad, float dzRad) {
            this.rx += dxRad;
            this.ry += dyRad;
            this.rz += dzRad;
            return this;
        }

        public BonePose setScale(float x, float y, float z) {
            this.sx = x;
            this.sy = y;
            this.sz = z;
            return this;
        }

        /** Interpolates this pose from {@code a} to {@code b} using shortest-path {@link #rotLerp}. */
        public BonePose lerpFrom(BonePose a, BonePose b, float alpha) {
            this.tx = Mth.lerp(alpha, a.tx, b.tx);
            this.ty = Mth.lerp(alpha, a.ty, b.ty);
            this.tz = Mth.lerp(alpha, a.tz, b.tz);
            this.rx = rotLerp(alpha, a.rx, b.rx);
            this.ry = rotLerp(alpha, a.ry, b.ry);
            this.rz = rotLerp(alpha, a.rz, b.rz);
            this.sx = Mth.lerp(alpha, a.sx, b.sx);
            this.sy = Mth.lerp(alpha, a.sy, b.sy);
            this.sz = Mth.lerp(alpha, a.sz, b.sz);
            return this;
        }

        /** Smoothly steps this pose toward {@code target} with separate position/scale and rotation alphas. */
        public BonePose stepTowards(BonePose target, float posAlpha, float rotAlpha) {
            this.tx = Mth.lerp(posAlpha, this.tx, target.tx);
            this.ty = Mth.lerp(posAlpha, this.ty, target.ty);
            this.tz = Mth.lerp(posAlpha, this.tz, target.tz);
            this.rx = rotLerp(rotAlpha, this.rx, target.rx);
            this.ry = rotLerp(rotAlpha, this.ry, target.ry);
            this.rz = rotLerp(rotAlpha, this.rz, target.rz);
            this.sx = Mth.lerp(posAlpha, this.sx, target.sx);
            this.sy = Mth.lerp(posAlpha, this.sy, target.sy);
            this.sz = Mth.lerp(posAlpha, this.sz, target.sz);
            return this;
        }

        /** Adds {@code delta} scaled by {@code weight} (for layered upper-body or impact overlays). */
        public BonePose addScaled(BonePose delta, float weight) {
            this.tx += delta.tx * weight;
            this.ty += delta.ty * weight;
            this.tz += delta.tz * weight;
            this.rx += delta.rx * weight;
            this.ry += delta.ry * weight;
            this.rz += delta.rz * weight;
            this.sx += (delta.sx - 1.0f) * weight;
            this.sy += (delta.sy - 1.0f) * weight;
            this.sz += (delta.sz - 1.0f) * weight;
            return this;
        }
    }

    /**
     * Reusable per-bone pose buffer that resets existing {@link BonePose} entries without reallocating.
     */
    public static final class PoseMap {
        private final Map<String, BonePose> poses = new LinkedHashMap<>();

        public BonePose getOrCreate(String boneName) {
            return poses.computeIfAbsent(boneName, ignored -> new BonePose());
        }

        public BonePose get(String boneName) {
            return poses.get(boneName);
        }

        public boolean hasBone(String boneName) {
            return poses.containsKey(boneName);
        }

        public Map<String, BonePose> asMap() {
            return Collections.unmodifiableMap(poses);
        }

        /** Resets all tracked bone poses back to identity without dropping map capacity. */
        public PoseMap resetAll() {
            for (BonePose pose : poses.values()) {
                pose.reset();
            }
            return this;
        }

        public PoseMap copyFrom(PoseMap other) {
            resetAll();
            for (Map.Entry<String, BonePose> entry : other.poses.entrySet()) {
                getOrCreate(entry.getKey()).copyFrom(entry.getValue());
            }
            return this;
        }

        /** Blends this pose map toward {@code target} by {@code weight} in {@code [0..1]}. */
        public PoseMap blendWith(PoseMap target, float weight) {
            float w = clamp01(weight);
            for (Map.Entry<String, BonePose> entry : poses.entrySet()) {
                BonePose t = target.poses.get(entry.getKey());
                if (t != null) {
                    entry.getValue().stepTowards(t, w, w);
                } else {
                    BonePose id = TEMP_IDENTITY;
                    entry.getValue().stepTowards(id, w, w);
                }
            }
            for (Map.Entry<String, BonePose> entry : target.poses.entrySet()) {
                if (!poses.containsKey(entry.getKey())) {
                    getOrCreate(entry.getKey()).lerpFrom(TEMP_IDENTITY, entry.getValue(), w);
                }
            }
            return this;
        }

        /** Adds {@code additive} deltas scaled by {@code weight} onto matching bones. */
        public PoseMap addFrom(PoseMap additive, float weight) {
            if (Math.abs(weight) <= 1.0e-5f) {
                return this;
            }
            for (Map.Entry<String, BonePose> entry : additive.poses.entrySet()) {
                getOrCreate(entry.getKey()).addScaled(entry.getValue(), weight);
            }
            return this;
        }

        /** Smoothly steps every bone in this pose map toward {@code target}. */
        public PoseMap stepTowards(PoseMap target, float posAlpha, float rotAlpha) {
            for (Map.Entry<String, BonePose> entry : poses.entrySet()) {
                BonePose dest = target.poses.get(entry.getKey());
                entry.getValue().stepTowards(dest != null ? dest : TEMP_IDENTITY, posAlpha, rotAlpha);
            }
            for (Map.Entry<String, BonePose> entry : target.poses.entrySet()) {
                if (!poses.containsKey(entry.getKey())) {
                    getOrCreate(entry.getKey()).lerpFrom(TEMP_IDENTITY, entry.getValue(), rotAlpha);
                }
            }
            return this;
        }

        private static final BonePose TEMP_IDENTITY = new BonePose();
    }

    /**
     * Removes one stale entry other than {@code keepKey} when {@code map} exceeds {@code maxEntries}
     * instead of wiping the whole cache and causing neighboring entities to snap for one frame.
     */
    public static <K, V> void pruneMap(Map<K, V> map, int maxEntries, K keepKey) {
        if (map.size() <= maxEntries) {
            return;
        }
        for (K key : map.keySet()) {
            if (!key.equals(keepKey)) {
                map.remove(key);
                if (map.size() <= maxEntries) {
                    return;
                }
            }
        }
    }

    // Keyframe clips and track evaluation

    public enum InterpolationMode {
        EASED,
        CATMULL_ROM
    }

    public record Keyframe(float time, float x, float y, float z, Easing easing) {
        public Keyframe {
            if (easing == null) {
                easing = EASE_IN_OUT;
            }
        }
    }

    /** Evaluates a sorted 3-channel track of {@link Keyframe}s with eased or Catmull-Rom spline interpolation. */
    public static final class ChannelTrack {
        private final List<Keyframe> keyframes;
        private final boolean rotation;
        private final float defaultVal;

        public ChannelTrack(List<Keyframe> keyframes, boolean rotation, float defaultVal) {
            List<Keyframe> sorted = new ArrayList<>(keyframes);
            sorted.sort(Comparator.comparingDouble(Keyframe::time));
            this.keyframes = Collections.unmodifiableList(sorted);
            this.rotation = rotation;
            this.defaultVal = defaultVal;
        }

        public boolean isEmpty() {
            return keyframes.isEmpty();
        }

        public void evaluate(float time, float[] out3) {
            evaluate(time, out3, InterpolationMode.EASED, false);
        }

        public void evaluate(float time, float[] out3, InterpolationMode mode, boolean loop) {
            int n = keyframes.size();
            if (n == 0) {
                out3[0] = defaultVal;
                out3[1] = defaultVal;
                out3[2] = defaultVal;
                return;
            }
            Keyframe first = keyframes.get(0);
            if (n == 1 || time <= first.time()) {
                out3[0] = first.x();
                out3[1] = first.y();
                out3[2] = first.z();
                return;
            }
            Keyframe last = keyframes.get(n - 1);
            if (time >= last.time()) {
                out3[0] = last.x();
                out3[1] = last.y();
                out3[2] = last.z();
                return;
            }
            for (int i = 0; i < n - 1; i++) {
                Keyframe a = keyframes.get(i);
                Keyframe b = keyframes.get(i + 1);
                if (time <= b.time()) {
                    float span = b.time() - a.time();
                    float rawU = span > 1.0e-5f ? (time - a.time()) / span : 1.0f;
                    if (mode == InterpolationMode.CATMULL_ROM && n >= 3) {
                        Keyframe k0 = i > 0 ? keyframes.get(i - 1) : (loop ? keyframes.get(n - 2) : a);
                        Keyframe k3 = (i + 2 < n) ? keyframes.get(i + 2) : (loop ? keyframes.get(1) : b);
                        if (rotation) {
                            out3[0] = catmullRomAngleRad(k0.x(), a.x(), b.x(), k3.x(), rawU);
                            out3[1] = catmullRomAngleRad(k0.y(), a.y(), b.y(), k3.y(), rawU);
                            out3[2] = catmullRomAngleRad(k0.z(), a.z(), b.z(), k3.z(), rawU);
                        } else {
                            out3[0] = catmullRom(k0.x(), a.x(), b.x(), k3.x(), rawU);
                            out3[1] = catmullRom(k0.y(), a.y(), b.y(), k3.y(), rawU);
                            out3[2] = catmullRom(k0.z(), a.z(), b.z(), k3.z(), rawU);
                        }
                        return;
                    }
                    float eased = b.easing().apply(rawU);
                    if (rotation) {
                        out3[0] = rotLerp(eased, a.x(), b.x());
                        out3[1] = rotLerp(eased, a.y(), b.y());
                        out3[2] = rotLerp(eased, a.z(), b.z());
                    } else {
                        out3[0] = Mth.lerp(eased, a.x(), b.x());
                        out3[1] = Mth.lerp(eased, a.y(), b.y());
                        out3[2] = Mth.lerp(eased, a.z(), b.z());
                    }
                    return;
                }
            }
        }
    }

    public static final class BoneTrack {
        private final ChannelTrack rotation;
        private final ChannelTrack position;
        private final ChannelTrack scale;

        public BoneTrack(ChannelTrack rotation, ChannelTrack position, ChannelTrack scale) {
            this.rotation = rotation;
            this.position = position;
            this.scale = scale;
        }

        public void evaluate(float time, BonePose outPose, float[] scratch3) {
            evaluate(time, outPose, scratch3, InterpolationMode.EASED, false);
        }

        public void evaluate(float time, BonePose outPose, float[] scratch3, InterpolationMode mode, boolean loop) {
            if (!rotation.isEmpty()) {
                rotation.evaluate(time, scratch3, mode, loop);
                outPose.rx = scratch3[0];
                outPose.ry = scratch3[1];
                outPose.rz = scratch3[2];
            } else {
                outPose.rx = 0.0f;
                outPose.ry = 0.0f;
                outPose.rz = 0.0f;
            }
            if (!position.isEmpty()) {
                position.evaluate(time, scratch3, mode, loop);
                outPose.tx = scratch3[0];
                outPose.ty = scratch3[1];
                outPose.tz = scratch3[2];
            } else {
                outPose.tx = 0.0f;
                outPose.ty = 0.0f;
                outPose.tz = 0.0f;
            }
            if (!scale.isEmpty()) {
                scale.evaluate(time, scratch3, mode, loop);
                outPose.sx = scratch3[0];
                outPose.sy = scratch3[1];
                outPose.sz = scratch3[2];
            } else {
                outPose.sx = 1.0f;
                outPose.sy = 1.0f;
                outPose.sz = 1.0f;
            }
        }
    }

    /**
     * Reusable multi-bone keyframe clip evaluated either by raw clip time (e.g. ticks or seconds)
     * or normalized progress {@code [0..1]}, supporting eased or Catmull-Rom spline interpolation.
     */
    public static final class KeyframeClip {
        private final float duration;
        private final boolean loop;
        private final InterpolationMode mode;
        private final Map<String, BoneTrack> tracks;

        private KeyframeClip(float duration, boolean loop, InterpolationMode mode, Map<String, BoneTrack> tracks) {
            this.duration = Math.max(1.0e-4f, duration);
            this.loop = loop;
            this.mode = mode != null ? mode : InterpolationMode.EASED;
            this.tracks = Collections.unmodifiableMap(tracks);
        }

        public float duration() {
            return duration;
        }

        public boolean isLoop() {
            return loop;
        }

        public InterpolationMode mode() {
            return mode;
        }

        public static Builder builder(float duration) {
            return new Builder(duration);
        }

        public float resolveTime(float rawTime) {
            if (loop) {
                float mod = rawTime % duration;
                return mod < 0.0f ? mod + duration : mod;
            }
            return Mth.clamp(rawTime, 0.0f, duration);
        }

        /** Evaluates the clip at {@code time} (in clip units) and writes the result into {@code outPose}. */
        public void evaluateAtTime(float time, PoseMap outPose) {
            outPose.resetAll();
            float t = resolveTime(time);
            float[] scratch = new float[3];
            for (Map.Entry<String, BoneTrack> entry : tracks.entrySet()) {
                BonePose bonePose = outPose.getOrCreate(entry.getKey());
                entry.getValue().evaluate(t, bonePose, scratch, mode, loop);
            }
        }

        /** Evaluates the clip at normalized progress {@code progress01} in {@code [0..1]}. */
        public void evaluateAtProgress(float progress01, PoseMap outPose) {
            float p = loop ? (progress01 - (float) Math.floor(progress01)) : clamp01(progress01);
            evaluateAtTime(p * duration, outPose);
        }

        /** Evaluates a single bone track at {@code time} directly into {@code outPose}. */
        public boolean evaluateBone(String boneName, float time, BonePose outPose) {
            BoneTrack track = tracks.get(boneName);
            if (track == null) {
                outPose.reset();
                return false;
            }
            track.evaluate(resolveTime(time), outPose, new float[3], mode, loop);
            return true;
        }

        public static final class Builder {
            private final float duration;
            private boolean loop = false;
            private InterpolationMode mode = InterpolationMode.EASED;
            private final Map<String, List<Keyframe>> rotMap = new LinkedHashMap<>();
            private final Map<String, List<Keyframe>> posMap = new LinkedHashMap<>();
            private final Map<String, List<Keyframe>> scaleMap = new LinkedHashMap<>();

            private Builder(float duration) {
                this.duration = duration;
            }

            public Builder loop(boolean loop) {
                this.loop = loop;
                return this;
            }

            public Builder catmullRom() {
                this.mode = InterpolationMode.CATMULL_ROM;
                return this;
            }

            public Builder interpolationMode(InterpolationMode mode) {
                this.mode = mode != null ? mode : InterpolationMode.EASED;
                return this;
            }

            public Builder rot(String bone, float time, float rxRad, float ryRad, float rzRad, Easing easing) {
                rotMap.computeIfAbsent(bone, ignored -> new ArrayList<>())
                        .add(new Keyframe(time, rxRad, ryRad, rzRad, easing));
                return this;
            }

            public Builder rotCatmullDeg(String bone, float time, float rxDeg, float ryDeg, float rzDeg) {
                this.mode = InterpolationMode.CATMULL_ROM;
                return rotDeg(bone, time, rxDeg, ryDeg, rzDeg, EASE_LINEAR);
            }

            public Builder posCatmull(String bone, float time, float tx, float ty, float tz) {
                this.mode = InterpolationMode.CATMULL_ROM;
                return pos(bone, time, tx, ty, tz, EASE_LINEAR);
            }

            public Builder scaleCatmull(String bone, float time, float sx, float sy, float sz) {
                this.mode = InterpolationMode.CATMULL_ROM;
                return scale(bone, time, sx, sy, sz, EASE_LINEAR);
            }

            public Builder rotDeg(String bone, float time, float rxDeg, float ryDeg, float rzDeg, Easing easing) {
                return rot(
                        bone,
                        time,
                        rxDeg * Mth.DEG_TO_RAD,
                        ryDeg * Mth.DEG_TO_RAD,
                        rzDeg * Mth.DEG_TO_RAD,
                        easing
                );
            }

            public Builder pos(String bone, float time, float tx, float ty, float tz, Easing easing) {
                posMap.computeIfAbsent(bone, ignored -> new ArrayList<>())
                        .add(new Keyframe(time, tx, ty, tz, easing));
                return this;
            }

            public Builder scale(String bone, float time, float sx, float sy, float sz, Easing easing) {
                scaleMap.computeIfAbsent(bone, ignored -> new ArrayList<>())
                        .add(new Keyframe(time, sx, sy, sz, easing));
                return this;
            }

            public KeyframeClip build() {
                Map<String, BoneTrack> compiled = new LinkedHashMap<>();
                for (String bone : collectBoneNames()) {
                    ChannelTrack rot = new ChannelTrack(rotMap.getOrDefault(bone, List.of()), true, 0.0f);
                    ChannelTrack pos = new ChannelTrack(posMap.getOrDefault(bone, List.of()), false, 0.0f);
                    ChannelTrack scale = new ChannelTrack(scaleMap.getOrDefault(bone, List.of()), false, 1.0f);
                    compiled.put(bone, new BoneTrack(rot, pos, scale));
                }
                return new KeyframeClip(duration, loop, mode, compiled);
            }

            private List<String> collectBoneNames() {
                List<String> names = new ArrayList<>();
                for (String k : rotMap.keySet()) {
                    if (!names.contains(k)) names.add(k);
                }
                for (String k : posMap.keySet()) {
                    if (!names.contains(k)) names.add(k);
                }
                for (String k : scaleMap.keySet()) {
                    if (!names.contains(k)) names.add(k);
                }
                return names;
            }
        }
    }

    // Hierarchical bone tree and cumulative follow-through propagation

    public static final class BoneNode {
        private final String name;
        private final String parentName;
        private final float pivotX;
        private final float pivotY;
        private final float pivotZ;
        private final float baseRx;
        private final float baseRy;
        private final float baseRz;
        private final List<BoneNode> children = new ArrayList<>();

        private BoneNode(
                String name,
                String parentName,
                float pivotX, float pivotY, float pivotZ,
                float baseRx, float baseRy, float baseRz
        ) {
            this.name = name;
            this.parentName = parentName;
            this.pivotX = pivotX;
            this.pivotY = pivotY;
            this.pivotZ = pivotZ;
            this.baseRx = baseRx;
            this.baseRy = baseRy;
            this.baseRz = baseRz;
        }

        public String name() {
            return name;
        }

        public String parentName() {
            return parentName;
        }

        public float pivotX() {
            return pivotX;
        }

        public float pivotY() {
            return pivotY;
        }

        public float pivotZ() {
            return pivotZ;
        }

        public float baseRx() {
            return baseRx;
        }

        public float baseRy() {
            return baseRy;
        }

        public float baseRz() {
            return baseRz;
        }

        public List<BoneNode> children() {
            return Collections.unmodifiableList(children);
        }
    }

    /**
     * Defines a parent-child skeletal hierarchy (e.g. {@code root -> pelvis -> torso -> shoulder -> forearm -> weapon})
     * and evaluates cumulative pivot/rotation propagation as well as follow-through inertia along bone chains.
     */
    public static final class BoneHierarchy {
        private final List<BoneNode> roots;
        private final Map<String, BoneNode> byName;

        private BoneHierarchy(List<BoneNode> roots, Map<String, BoneNode> byName) {
            this.roots = Collections.unmodifiableList(roots);
            this.byName = Collections.unmodifiableMap(byName);
        }

        public static Builder builder() {
            return new Builder();
        }

        public BoneNode getBone(String name) {
            return byName.get(name);
        }

        public List<BoneNode> roots() {
            return roots;
        }

        /**
         * Evaluates cumulative parent-to-child world/model transforms for every bone in the hierarchy.
         * <p>
         * Each child pivot offset is rotated and scaled by its parent's accumulated transform, matching
         * Minecraft's {@code Z -> Y -> X} Euler rotation order. Useful for driving flat {@link ModelPart}
         * siblings or querying world-space weapon tips without nested {@code ModelPart} trees.
         */
        public void evaluateCumulativeTransforms(PoseMap localPose, PoseMap outWorldPose) {
            outWorldPose.resetAll();
            Quaternionf rootRot = new Quaternionf();
            Vector3f scratchVec = new Vector3f();
            Quaternionf scratchQuat = new Quaternionf();
            for (BoneNode root : roots) {
                evalNodeRecursive(root, 0.0f, 0.0f, 0.0f, rootRot, 1.0f, 1.0f, 1.0f,
                        localPose, outWorldPose, scratchVec, scratchQuat);
            }
        }

        private void evalNodeRecursive(
                BoneNode node,
                float parentX, float parentY, float parentZ,
                Quaternionf parentRot,
                float parentSx, float parentSy, float parentSz,
                PoseMap localPose,
                PoseMap outWorldPose,
                Vector3f scratchVec,
                Quaternionf scratchQuat
        ) {
            BonePose local = localPose != null ? localPose.get(node.name()) : null;
            float ltx = local != null ? local.tx : 0.0f;
            float lty = local != null ? local.ty : 0.0f;
            float ltz = local != null ? local.tz : 0.0f;
            float lrx = node.baseRx() + (local != null ? local.rx : 0.0f);
            float lry = node.baseRy() + (local != null ? local.ry : 0.0f);
            float lrz = node.baseRz() + (local != null ? local.rz : 0.0f);
            float lsx = local != null ? local.sx : 1.0f;
            float lsy = local != null ? local.sy : 1.0f;
            float lsz = local != null ? local.sz : 1.0f;

            scratchVec.set(
                    (node.pivotX() + ltx) * parentSx,
                    (node.pivotY() + lty) * parentSy,
                    (node.pivotZ() + ltz) * parentSz
            ).rotate(parentRot);

            float worldX = parentX + scratchVec.x;
            float worldY = parentY + scratchVec.y;
            float worldZ = parentZ + scratchVec.z;

            scratchQuat.rotationZYX(lrz, lry, lrx);
            Quaternionf worldRot = new Quaternionf(parentRot).mul(scratchQuat);
            Vector3f eulerZYX = worldRot.getEulerAnglesZYX(new Vector3f());

            float worldSx = parentSx * lsx;
            float worldSy = parentSy * lsy;
            float worldSz = parentSz * lsz;

            BonePose out = outWorldPose.getOrCreate(node.name());
            out.tx = worldX;
            out.ty = worldY;
            out.tz = worldZ;
            out.rx = eulerZYX.x;
            out.ry = eulerZYX.y;
            out.rz = eulerZYX.z;
            out.sx = worldSx;
            out.sy = worldSy;
            out.sz = worldSz;

            for (BoneNode child : node.children()) {
                evalNodeRecursive(child, worldX, worldY, worldZ, worldRot,
                        worldSx, worldSy, worldSz, localPose, outWorldPose, scratchVec, scratchQuat);
            }
        }

        /**
         * Propagates secondary follow-through rotation lag along an ordered chain
         * (e.g. {@code ["pelvis", "waist", "chest", "arm_right", "forearm_right", "cleaver_grip"]}).
         * Child bones inherit a damped fraction of their parent's current rotation delta so heavy limbs
         * and weapons carry weight and settle after the torso stops.
         */
        public static void propagateChainFollowThrough(
                PoseMap currentPose,
                PoseMap previousPose,
                List<String> chain,
                float velocityInheritFactor,
                float dampingPerLink
        ) {
            if (chain == null || chain.size() < 2) {
                return;
            }
            float carryRx = 0.0f;
            float carryRy = 0.0f;
            float carryRz = 0.0f;
            for (int i = 0; i < chain.size(); i++) {
                String bone = chain.get(i);
                BonePose cur = currentPose.getOrCreate(bone);
                BonePose prev = previousPose != null ? previousPose.get(bone) : null;
                if (i > 0) {
                    cur.rx += carryRx;
                    cur.ry += carryRy;
                    cur.rz += carryRz;
                }
                float velRx = prev != null ? wrapRadians(cur.rx - prev.rx) : cur.rx * 0.15f;
                float velRy = prev != null ? wrapRadians(cur.ry - prev.ry) : cur.ry * 0.15f;
                float velRz = prev != null ? wrapRadians(cur.rz - prev.rz) : cur.rz * 0.15f;
                carryRx = (carryRx * dampingPerLink) + velRx * velocityInheritFactor;
                carryRy = (carryRy * dampingPerLink) + velRy * velocityInheritFactor;
                carryRz = (carryRz * dampingPerLink) + velRz * velocityInheritFactor;
            }
        }

        public static final class Builder {
            private final Map<String, BoneNode> nodes = new LinkedHashMap<>();

            public Builder addRoot(String name, float pivotX, float pivotY, float pivotZ) {
                return addBone(name, null, pivotX, pivotY, pivotZ, 0.0f, 0.0f, 0.0f);
            }

            public Builder addBone(String name, String parentName, float pivotX, float pivotY, float pivotZ) {
                return addBone(name, parentName, pivotX, pivotY, pivotZ, 0.0f, 0.0f, 0.0f);
            }

            public Builder addBone(
                    String name,
                    String parentName,
                    float pivotX, float pivotY, float pivotZ,
                    float baseRx, float baseRy, float baseRz
            ) {
                nodes.put(name, new BoneNode(name, parentName, pivotX, pivotY, pivotZ, baseRx, baseRy, baseRz));
                return this;
            }

            /** Registers a sequential parent-child bone chain with zero rest offsets if not already defined. */
            public Builder chain(String... boneNames) {
                for (int i = 0; i < boneNames.length; i++) {
                    String name = boneNames[i];
                    if (!nodes.containsKey(name)) {
                        String parent = i == 0 ? null : boneNames[i - 1];
                        addBone(name, parent, 0.0f, 0.0f, 0.0f);
                    }
                }
                return this;
            }

            public BoneHierarchy build() {
                List<BoneNode> roots = new ArrayList<>();
                for (BoneNode node : nodes.values()) {
                    if (node.parentName() == null || !nodes.containsKey(node.parentName())) {
                        roots.add(node);
                    } else {
                        nodes.get(node.parentName()).children.add(node);
                    }
                }
                return new BoneHierarchy(roots, nodes);
            }
        }
    }

    // ModelPart and PoseStack application (MC 26.3)

    /**
     * Applies a {@link PoseMap} directly to a named map of Minecraft {@link ModelPart} bones.
     * For nested {@link ModelPart} hierarchies created via {@code PartDefinition.addOrReplaceChild},
     * Minecraft propagates parent transforms automatically during {@code ModelPart.render}.
     */
    public static void applyToModelParts(
            Map<String, ModelPart> parts,
            PoseMap poseMap,
            boolean resetToInitialPose
    ) {
        if (parts == null || poseMap == null) {
            return;
        }
        for (Map.Entry<String, ModelPart> entry : parts.entrySet()) {
            ModelPart part = entry.getValue();
            if (part == null) {
                continue;
            }
            if (resetToInitialPose) {
                part.resetPose();
            }
            BonePose pose = poseMap.get(entry.getKey());
            if (pose != null) {
                part.x += pose.tx;
                part.y += pose.ty;
                part.z += pose.tz;
                part.xRot += pose.rx;
                part.yRot += pose.ry;
                part.zRot += pose.rz;
                part.xScale *= pose.sx;
                part.yScale *= pose.sy;
                part.zScale *= pose.sz;
            }
        }
    }

    /**
     * Evaluates cumulative parent-child transforms through {@code hierarchy} and applies the
     * resulting model-space poses onto flat (sibling) {@link ModelPart} instances.
     */
    public static void applyHierarchyToFlatModelParts(
            BoneHierarchy hierarchy,
            Map<String, ModelPart> flatParts,
            PoseMap localPose,
            boolean resetToInitialPose
    ) {
        if (hierarchy == null || flatParts == null) {
            return;
        }
        PoseMap worldPose = new PoseMap();
        hierarchy.evaluateCumulativeTransforms(localPose, worldPose);
        for (Map.Entry<String, ModelPart> entry : flatParts.entrySet()) {
            ModelPart part = entry.getValue();
            if (part == null) {
                continue;
            }
            if (resetToInitialPose) {
                part.resetPose();
            }
            BonePose wp = worldPose.get(entry.getKey());
            if (wp != null) {
                PartPose init = resetToInitialPose ? PartPose.ZERO : part.getInitialPose();
                part.x = init.x() + wp.tx;
                part.y = init.y() + wp.ty;
                part.z = init.z() + wp.tz;
                part.xRot = wp.rx;
                part.yRot = wp.ry;
                part.zRot = wp.rz;
                part.xScale = wp.sx;
                part.yScale = wp.sy;
                part.zScale = wp.sz;
            }
        }
    }

    /**
     * Recursively pushes {@link PoseStack} transforms down a {@link BoneHierarchy} in model units
     * (caller should scale {@code PoseStack} by {@code 1/16} if drawing in Blockbench pixel units),
     * invoking {@code boneDrawer.accept(boneName)} at each node with guaranteed balanced {@code popPose()}.
     */
    public static void renderHierarchyWithPoseStack(
            BoneHierarchy hierarchy,
            PoseMap localPose,
            PoseStack poseStack,
            Consumer<String> boneDrawer
    ) {
        if (hierarchy == null || poseStack == null || boneDrawer == null) {
            return;
        }
        for (BoneNode root : hierarchy.roots()) {
            renderBoneNodeRecursive(root, localPose, poseStack, boneDrawer);
        }
    }

    private static void renderBoneNodeRecursive(
            BoneNode node,
            PoseMap localPose,
            PoseStack poseStack,
            Consumer<String> boneDrawer
    ) {
        BonePose pose = localPose != null ? localPose.get(node.name()) : null;
        poseStack.pushPose();
        try {
            float tx = node.pivotX() + (pose != null ? pose.tx : 0.0f);
            float ty = node.pivotY() + (pose != null ? pose.ty : 0.0f);
            float tz = node.pivotZ() + (pose != null ? pose.tz : 0.0f);
            if (tx != 0.0f || ty != 0.0f || tz != 0.0f) {
                poseStack.translate(tx, ty, tz);
            }
            float rx = node.baseRx() + (pose != null ? pose.rx : 0.0f);
            float ry = node.baseRy() + (pose != null ? pose.ry : 0.0f);
            float rz = node.baseRz() + (pose != null ? pose.rz : 0.0f);
            if (rx != 0.0f || ry != 0.0f || rz != 0.0f) {
                poseStack.mulPose(new Matrix4f().rotationZYX(rz, ry, rx));
            }
            if (pose != null && (pose.sx != 1.0f || pose.sy != 1.0f || pose.sz != 1.0f)) {
                poseStack.scale(pose.sx, pose.sy, pose.sz);
            }
            boneDrawer.accept(node.name());
            for (BoneNode child : node.children()) {
                renderBoneNodeRecursive(child, localPose, poseStack, boneDrawer);
            }
        } finally {
            poseStack.popPose();
        }
    }

    // GeckoLib GeoBone / BoneSnapshots bridge

    /**
     * Applies a {@link PoseMap} onto GeckoLib {@link BoneSnapshots} during
     * {@code adjustModelBonesForRender(RenderPassInfo, BoneSnapshots)}.
     *
     * @param additive if true, offsets are added onto any active {@code .animation.json} clip pose;
     *                 if false, bone snapshot fields are overwritten directly.
     */
    public static void applyToBoneSnapshots(BoneSnapshots snapshots, PoseMap poseMap, boolean additive) {
        applyToBoneSnapshots(snapshots, poseMap, 1.0f, additive);
    }

    /**
     * Applies a weighted {@link PoseMap} onto GeckoLib {@link BoneSnapshots}.
     */
    public static void applyToBoneSnapshots(
            BoneSnapshots snapshots,
            PoseMap poseMap,
            float weight,
            boolean additive
    ) {
        if (snapshots == null || poseMap == null || Math.abs(weight) <= 1.0e-5f) {
            return;
        }
        for (Map.Entry<String, BonePose> entry : poseMap.asMap().entrySet()) {
            BonePose pose = entry.getValue();
            snapshots.ifPresent(entry.getKey(), snap -> applyPoseToSnapshot(snap, pose, weight, additive));
        }
    }

    /**
     * Smoothly damps {@code smoothedState} toward {@code targetPose} using {@link #rotLerp} for rotations
     * and {@link Mth#lerp} for translation/scale, then applies the result to {@link BoneSnapshots}.
     */
    public static void stepAndApplyToBoneSnapshots(
            BoneSnapshots snapshots,
            PoseMap targetPose,
            PoseMap smoothedState,
            float posAlpha,
            float rotAlpha,
            boolean hitstopFrozen,
            boolean additive
    ) {
        if (snapshots == null || smoothedState == null) {
            return;
        }
        if (!hitstopFrozen && targetPose != null) {
            smoothedState.stepTowards(targetPose, posAlpha, rotAlpha);
        }
        applyToBoneSnapshots(snapshots, smoothedState, 1.0f, additive);
    }

    /**
     * Applies a {@link BonePose} directly to a {@link GeoBone}'s {@code frameSnapshot} if present.
     */
    public static void applyToGeoBone(GeoBone bone, BonePose pose, float weight, boolean additive) {
        if (bone == null || pose == null || bone.frameSnapshot == null) {
            return;
        }
        applyPoseToSnapshot(bone.frameSnapshot, pose, weight, additive);
    }

    /**
     * Recursively walks a {@link GeoBone} tree and applies matching poses from {@code poseMap} to each bone's
     * {@code frameSnapshot}. GeckoLib handles parent-child pivot/rotation inheritance during rendering.
     */
    public static void applyHierarchyToGeoBones(GeoBone rootBone, PoseMap poseMap, float weight, boolean additive) {
        if (rootBone == null || poseMap == null) {
            return;
        }
        BonePose pose = poseMap.get(rootBone.name());
        if (pose != null) {
            applyToGeoBone(rootBone, pose, weight, additive);
        }
        for (GeoBone child : rootBone.children()) {
            applyHierarchyToGeoBones(child, poseMap, weight, additive);
        }
    }

    /**
     * Mirrors a GeckoLib {@link GeoBone} parent-child tree into an {@link EntityKeyframeAnimator.BoneHierarchy}
     * so chain follow-through or cumulative world-space queries can operate on the exact model rig.
     */
    public static BoneHierarchy buildHierarchyFromGeoBones(GeoBone... rootBones) {
        BoneHierarchy.Builder builder = BoneHierarchy.builder();
        if (rootBones != null) {
            for (GeoBone root : rootBones) {
                addGeoBoneRecursive(builder, root, null);
            }
        }
        return builder.build();
    }

    private static void addGeoBoneRecursive(BoneHierarchy.Builder builder, GeoBone bone, String parentName) {
        if (bone == null) {
            return;
        }
        builder.addBone(
                bone.name(),
                parentName,
                bone.pivotX(), bone.pivotY(), bone.pivotZ(),
                bone.baseRotX(), bone.baseRotY(), bone.baseRotZ()
        );
        for (GeoBone child : bone.children()) {
            addGeoBoneRecursive(builder, child, bone.name());
        }
    }

    private static void applyPoseToSnapshot(BoneSnapshot snap, BonePose pose, float weight, boolean additive) {
        if (additive) {
            if (pose.tx != 0.0f) snap.setTranslateX(snap.getTranslateX() + pose.tx * weight);
            if (pose.ty != 0.0f) snap.setTranslateY(snap.getTranslateY() + pose.ty * weight);
            if (pose.tz != 0.0f) snap.setTranslateZ(snap.getTranslateZ() + pose.tz * weight);
            if (pose.rx != 0.0f) snap.setRotX(snap.getRotX() + pose.rx * weight);
            if (pose.ry != 0.0f) snap.setRotY(snap.getRotY() + pose.ry * weight);
            if (pose.rz != 0.0f) snap.setRotZ(snap.getRotZ() + pose.rz * weight);
            if (pose.sx != 1.0f) snap.setScaleX(snap.getScaleX() * Mth.lerp(weight, 1.0f, pose.sx));
            if (pose.sy != 1.0f) snap.setScaleY(snap.getScaleY() * Mth.lerp(weight, 1.0f, pose.sy));
            if (pose.sz != 1.0f) snap.setScaleZ(snap.getScaleZ() * Mth.lerp(weight, 1.0f, pose.sz));
        } else {
            snap.setTranslateX(Mth.lerp(weight, snap.getTranslateX(), pose.tx));
            snap.setTranslateY(Mth.lerp(weight, snap.getTranslateY(), pose.ty));
            snap.setTranslateZ(Mth.lerp(weight, snap.getTranslateZ(), pose.tz));
            snap.setRotX(rotLerp(weight, snap.getRotX(), pose.rx));
            snap.setRotY(rotLerp(weight, snap.getRotY(), pose.ry));
            snap.setRotZ(rotLerp(weight, snap.getRotZ(), pose.rz));
            snap.setScaleX(Mth.lerp(weight, snap.getScaleX(), pose.sx));
            snap.setScaleY(Mth.lerp(weight, snap.getScaleY(), pose.sy));
            snap.setScaleZ(Mth.lerp(weight, snap.getScaleZ(), pose.sz));
        }
    }

    // 3-layer Catmull-Rom blending stack (movement / combat / flinch)

    /**
     * Reusable 3-layer Catmull-Rom animation mixer matching:
     * <ul>
     *   <li>{@code movement}: 8-tick crossfade between {@code idle} and real-displacement {@code walk}.</li>
     *   <li>{@code combat}: 4-tick crossfade for 3-phase (Telegraph -> Strike -> Recovery) attacks.</li>
     *   <li>{@code flinch}: 2-tick crossfade additive 6-tick upper-body and head recoil on damage.</li>
     * </ul>
     */
    public static final class ThreeLayerBlender {
        public final PoseMap movementPose = new PoseMap();
        public final PoseMap combatPose = new PoseMap();
        public final PoseMap flinchPose = new PoseMap();
        public final PoseMap finalPose = new PoseMap();
        public final PoseMap previousFinalPose = new PoseMap();
        public float movementWeight = 0.0f;
        public float combatWeight = 0.0f;
        public float flinchWeight = 0.0f;
        public float lastAgeSec = -1.0f;
        public boolean initialized = false;

        /**
         * Updates transition envelopes (8t movement, 4t combat, 2t flinch) and composites the 3 layers
         * into {@link #finalPose} with {@link BonePose} shortest-path angular interpolation.
         */
        public PoseMap composite(float dtTicks, boolean combatActive, boolean flinchActive) {
            if (dtTicks > 0.0f) {
                float moveRate = dtTicks / 8.0f;
                float combatStep = dtTicks / 4.0f;
                float flinchStep = dtTicks / 2.0f;
                movementWeight = clamp01(Mth.lerp(Math.min(1.0f, moveRate * 2.0f), movementWeight, 1.0f));
                combatWeight = clamp01(combatActive ? combatWeight + combatStep : combatWeight - combatStep);
                flinchWeight = clamp01(flinchActive ? flinchWeight + flinchStep : flinchWeight - flinchStep);
            }
            finalPose.resetAll();
            finalPose.copyFrom(movementPose);
            if (combatWeight > 1.0e-4f) {
                finalPose.blendWith(combatPose, easeInOut(combatWeight));
            }
            if (flinchWeight > 1.0e-4f) {
                finalPose.addFrom(flinchPose, easeOutCubic(flinchWeight));
            }
            return finalPose;
        }
    }

    /** Builds a reusable 6-tick Catmull-Rom upper-body + head hurt_flinch clip for the given bone names. */
    public static KeyframeClip buildHurtFlinchClip(
            String torsoBone,
            String headBone,
            float torsoPitchDeg,
            float headPitchDeg,
            float headYawDeg
    ) {
        return KeyframeClip.builder(6.0f)
                .catmullRom()
                .rotCatmullDeg(torsoBone, 0.0f, 0.0f, 0.0f, 0.0f)
                .rotCatmullDeg(torsoBone, 1.5f, torsoPitchDeg, -headYawDeg * 0.35f, torsoPitchDeg * 0.25f)
                .rotCatmullDeg(torsoBone, 3.8f, torsoPitchDeg * 0.38f, headYawDeg * 0.12f, -torsoPitchDeg * 0.10f)
                .rotCatmullDeg(torsoBone, 6.0f, 0.0f, 0.0f, 0.0f)
                .rotCatmullDeg(headBone, 0.0f, 0.0f, 0.0f, 0.0f)
                .rotCatmullDeg(headBone, 1.5f, headPitchDeg, headYawDeg, -headYawDeg * 0.25f)
                .rotCatmullDeg(headBone, 4.0f, headPitchDeg * 0.30f, -headYawDeg * 0.20f, 0.0f)
                .rotCatmullDeg(headBone, 6.0f, 0.0f, 0.0f, 0.0f)
                .build();
    }
}
