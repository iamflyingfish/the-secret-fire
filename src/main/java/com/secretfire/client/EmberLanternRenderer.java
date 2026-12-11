package com.secretfire.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.secretfire.client.compat.DualDepthPipeline;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.gfx.GfxBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/**
 * Renders the living 3D Seyyar Fener flame rising from its forged-iron wick cup:
 * - 8 horizontal segments along 2 crossed camera-oriented 3D ribbons (FULL_BRIGHT, depthMask=false)
 * - Non-harmonic S-wave tip undulation + smooth movement/rotation inertia bending
 * - Balanced 4-layer color progression (#FF7A1A outer -> #FFCA28 main -> #FFFDF5 lower core, or #FF4500 when charge < 30%)
 * - Detaching micro-flame wisps rising and shrinking over 0.4s from the flame tip when well-charged
 */
public final class EmberLanternRenderer {

    private static GfxBridge.PipelineBuilder createAdditiveFlameBuilder(
            Identifier loc,
            GfxBridge.DepthOp depthOp,
            boolean oit
    ) {
        GfxBridge.PipelineBuilder builder = GfxBridge.pipeline(loc)
                .vertexShader("core/entity")
                .fragmentShader("core/entity")
                .globals()
                .projection()
                .dynamicTransforms()
                .fog()
                .sampler0()
                .vertexFormat(DefaultVertexFormat.ENTITY)
                .topology(GfxBridge.Topology.QUADS)
                .shaderDefine("EMISSIVE")
                .shaderDefine("NO_OVERLAY")
                .shaderDefine("NO_CARDINAL_LIGHTING")
                .depth(depthOp, false)
                .cull(false);
        if (oit) {
            builder.shaderDefine("ALPHA_CUTOUT", 0.004f)
                    .shaderDefine("OIT_ADDITIVE");
        } else {
            builder.blend(GfxBridge.BlendMode.LIGHTNING);
        }
        return builder;
    }

    private static final DualDepthPipeline FLAME_ADDITIVE_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/ember_lantern_flame"),
            (loc, depthOp) -> createAdditiveFlameBuilder(loc, depthOp, false).build()
    );

    private static final GfxBridge.PipelineBuilder OIT_FLAME_BUILDER =
            createAdditiveFlameBuilder(null, GfxBridge.DepthOp.WORLD_DEFAULT, true);
    private static final GfxBridge.PipelineBuilder OIT_FLAME_STDZ_BUILDER =
            createAdditiveFlameBuilder(null, GfxBridge.DepthOp.LESS_THAN_OR_EQUAL, true);

    private static final RenderType FLAME_OUTER_TYPE = GfxBridge.createEntityRenderType(
            "secretfire_lantern_flame_outer",
            FLAME_ADDITIVE_PIPELINE.vanilla(),
            CosmicTextures.LANTERN_FLAME_OUTER,
            true,
            false,
            OIT_FLAME_BUILDER
    );
    private static final RenderType FLAME_OUTER_STDZ_TYPE = GfxBridge.createEntityRenderType(
            "secretfire_lantern_flame_outer_stdz",
            FLAME_ADDITIVE_PIPELINE.stdZ(),
            CosmicTextures.LANTERN_FLAME_OUTER,
            true,
            false,
            OIT_FLAME_STDZ_BUILDER
    );

    private static final RenderType FLAME_CORE_TYPE = GfxBridge.createEntityRenderType(
            "secretfire_lantern_flame_core",
            FLAME_ADDITIVE_PIPELINE.vanilla(),
            CosmicTextures.LANTERN_FLAME_CORE,
            true,
            false,
            OIT_FLAME_BUILDER
    );
    private static final RenderType FLAME_CORE_STDZ_TYPE = GfxBridge.createEntityRenderType(
            "secretfire_lantern_flame_core_stdz",
            FLAME_ADDITIVE_PIPELINE.stdZ(),
            CosmicTextures.LANTERN_FLAME_CORE,
            true,
            false,
            OIT_FLAME_STDZ_BUILDER
    );

    private static final DualDepthPipeline HALO_ADDITIVE_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/ember_lantern_halo"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader("core/rendertype_lightning")
                    .fragmentShader("core/rendertype_lightning")
                    .globals()
                    .projection()
                    .dynamicTransforms()
                    .fog()
                    .vertexFormat(DefaultVertexFormat.POSITION_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.LIGHTNING)
                    .build()
    );

    private static final RenderType HALO_ADDITIVE_TYPE = GfxBridge.createEntityRenderType(
            "secretfire_lantern_halo",
            HALO_ADDITIVE_PIPELINE.vanilla(),
            null,
            true,
            true,
            null
    );
    private static final RenderType HALO_ADDITIVE_STDZ_TYPE = GfxBridge.createEntityRenderType(
            "secretfire_lantern_halo_stdz",
            HALO_ADDITIVE_PIPELINE.stdZ(),
            null,
            true,
            true,
            null
    );

    private static RenderType selectHaloType() {
        return HALO_ADDITIVE_PIPELINE.isUsingStdZ() ? HALO_ADDITIVE_STDZ_TYPE : HALO_ADDITIVE_TYPE;
    }

    private static RenderType selectFlameOuterType() {
        return FLAME_ADDITIVE_PIPELINE.isUsingStdZ() ? FLAME_OUTER_STDZ_TYPE : FLAME_OUTER_TYPE;
    }

    private static RenderType selectFlameCoreType() {
        return FLAME_ADDITIVE_PIPELINE.isUsingStdZ() ? FLAME_CORE_STDZ_TYPE : FLAME_CORE_TYPE;
    }

    private static final int HALO_SEGMENTS = 24;
    private static final int RIBBON_SEGMENTS = 10;
    private static final int GROUND_POOL_SEGMENTS = 36;
    private static final float GROUND_POOL_RADIUS = 1.48f;
    private static final float GROUND_POOL_Y = 0.005f;
    private static final float MAX_INERTIA_OFFSET = 0.068f;
    private static final float SPRING_STIFFNESS = 88.0f;
    private static final float SPRING_DAMPING = 10.5f;
    private static final float WISP_LIFETIME_SEC = 0.40f;
    private static final int FULL_BRIGHT = 15728880;
    private static final long START_NANOS = System.nanoTime();

    private static boolean hasPrevHeadYaw = false;
    private static float prevHeadYawDeg = 0.0f;
    private static float targetBendX = 0.0f;
    private static float targetBendZ = 0.0f;
    private static float springBendX = 0.0f;
    private static float springBendZ = 0.0f;
    private static float springVelX = 0.0f;
    private static float springVelZ = 0.0f;
    private static long lastSpringNanos = 0L;

    private static final ThreadLocal<Matrix3f> TL_INV_VIEW_ROT = ThreadLocal.withInitial(Matrix3f::new);
    private static final ThreadLocal<Vector3f> TL_RIGHT_AXIS = ThreadLocal.withInitial(Vector3f::new);
    private static final ThreadLocal<Vector3f> TL_UP_AXIS = ThreadLocal.withInitial(Vector3f::new);

    private EmberLanternRenderer() {
    }

    /**
     * Samples the local player's walking velocity (deltaMovement) and camera rotation rate once per client tick
     * to bend the upper flame segments smoothly in the opposite direction.
     */
    public static void tickClientInertia(Minecraft client) {
        if (client == null || client.player == null || client.level == null) {
            hasPrevHeadYaw = false;
            targetBendX = 0.0f;
            targetBendZ = 0.0f;
            springBendX = 0.0f;
            springBendZ = 0.0f;
            springVelX = 0.0f;
            springVelZ = 0.0f;
            lastSpringNanos = 0L;
            return;
        }
        LocalPlayer player = client.player;
        float headYaw = player.getYHeadRot();
        float yawDelta = hasPrevHeadYaw ? Mth.wrapDegrees(headYaw - prevHeadYawDeg) : 0.0f;
        prevHeadYawDeg = headYaw;
        hasPrevHeadYaw = true;

        float yawRad = headYaw * Mth.DEG_TO_RAD;
        float fx = -Mth.sin(yawRad);
        float fz = Mth.cos(yawRad);
        float rx = -Mth.cos(yawRad);
        float rz = -Mth.sin(yawRad);

        Vec3 vel = player.getDeltaMovement();
        double forwardSpeed = vel.x * fx + vel.z * fz;
        double rightSpeed = vel.x * rx + vel.z * rz;

        // Opposite bend when walking or turning camera
        targetBendX = Mth.clamp((float) (-rightSpeed * 0.24 - yawDelta * 0.0022), -MAX_INERTIA_OFFSET, MAX_INERTIA_OFFSET);
        targetBendZ = Mth.clamp((float) (-forwardSpeed * 0.24 - vel.y * 0.08), -MAX_INERTIA_OFFSET, MAX_INERTIA_OFFSET);
    }

    private static void advanceInertiaSpring() {
        long now = System.nanoTime();
        if (lastSpringNanos == 0L) {
            lastSpringNanos = now;
            return;
        }
        float dtSec = (now - lastSpringNanos) / 1_000_000_000.0f;
        if (dtSec < 0.001f) {
            return;
        }
        lastSpringNanos = now;
        float dt = Math.min(dtSec, 0.05f);

        float ax = SPRING_STIFFNESS * (targetBendX - springBendX) - SPRING_DAMPING * springVelX;
        springVelX += ax * dt;
        springBendX = Mth.clamp(springBendX + springVelX * dt, -MAX_INERTIA_OFFSET, MAX_INERTIA_OFFSET);

        float az = SPRING_STIFFNESS * (targetBendZ - springBendZ) - SPRING_DAMPING * springVelZ;
        springVelZ += az * dt;
        springBendZ = Mth.clamp(springBendZ + springVelZ * dt, -MAX_INERTIA_OFFSET, MAX_INERTIA_OFFSET);
    }

    public static void submitMiniFlame(
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int charge,
            float seedOffset
    ) {
        submitMiniFlame(poseStack, collector, charge, seedOffset, false, false);
    }

    public static void submitMiniFlame(
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int charge,
            float seedOffset,
            boolean applyPlayerInertia,
            boolean drawGroundPool
    ) {
        if (charge <= 0 || IrisCompat.isRenderingShadowPass()) {
            return;
        }

        float lowFuelFlicker = com.secretfire.item.EmberLanternItem.computeLowFuelFlicker(charge, System.currentTimeMillis());
        if (lowFuelFlicker < 0.03f) {
            return;
        }

        CosmicTextures.ensureLanternFlameRegistered();

        float chargeRatio = Mth.clamp(charge / 100.0f, 0.25f, 1.0f);
        float timeSec = (float) ((System.nanoTime() - START_NANOS) * 1.0e-9);
        float t = timeSec + seedOffset;

        // Multi-frequency organic breathing + <25% irregular wick sputter
        float flicker = (0.94f
                + 0.035f * Mth.sin(t * 2.3f)
                + 0.018f * Mth.sin(t * 5.7f)
                + 0.009f * Mth.cos(t * 11.3f)) * lowFuelFlicker;

        // Continuous 3-tier radiance progression: low crimson-amber (1..30) -> hearth gold (30..72) -> radiant white-gold (72..100)
        float emberMix = charge < 30 ? Mth.clamp((30 - charge) / 28.0f, 0.22f, 1.0f) : 0.0f;
        float radT = Mth.clamp((charge - 70.0f) / 30.0f, 0.0f, 1.0f);
        float radianceMix = radT * radT * (3.0f - 2.0f * radT);
        float flameScale = (0.76f + 0.20f * chargeRatio + 0.08f * radianceMix) * flicker;

        // Layer 1: Outer envelope (#FF4206 low -> #FF7A1A mid -> #FFA738 radiant)
        int outR = 255;
        int outG = Mth.lerpInt(radianceMix, Mth.lerpInt(emberMix, 122, 62), 167);
        int outB = Mth.lerpInt(radianceMix, Mth.lerpInt(emberMix, 26, 4), 56);
        int outAlpha = Mth.clamp(Math.round((0.23f + 0.05f * radianceMix) * flicker * 255.0f), 0, 255);

        // Layer 2: Main flame tongue (#FF571C low -> #FFCA28 mid -> #FFE57F radiant)
        int mainR = 255;
        int mainG = Mth.lerpInt(radianceMix, Mth.lerpInt(emberMix, 202, 92), 229);
        int mainB = Mth.lerpInt(radianceMix, Mth.lerpInt(emberMix, 40, 14), 127);
        int mainAlpha = Mth.clamp(Math.round((0.64f + 0.07f * radianceMix) * flicker * 255.0f), 0, 255);

        // Layer 3: Inner core (#FFD54F low -> #FFFDF5 mid -> #FFFFFF pure celestial heart)
        int coreR = 255;
        int coreG = Mth.lerpInt(radianceMix, Mth.lerpInt(emberMix, 253, 213), 255);
        int coreB = Mth.lerpInt(radianceMix, Mth.lerpInt(emberMix, 245, 96), 255);
        int coreAlpha = Mth.clamp(Math.round((0.84f + 0.08f * radianceMix) * flicker * 255.0f), 0, 255);

        if (drawGroundPool) {
            submitGroundLightPool(poseStack, collector, flicker, chargeRatio, emberMix, radianceMix);
        }

        if (applyPlayerInertia) {
            advanceInertiaSpring();
        }
        final float inertiaX = applyPlayerInertia ? springBendX : 0.0f;
        final float inertiaZ = applyPlayerInertia ? springBendZ : 0.0f;

        // 1. Subtle volumetric chamber glow anchored at [0.5, 0.305, 0.5] inside arched chamber
        final boolean shaderActive = IrisCompat.isShaderPackInUse();
        poseStack.pushPose();
        poseStack.translate(0.5f, 0.305f, 0.5f);
        collector.submitCustomGeometry(
                poseStack,
                shaderActive ? RenderTypes.lightning() : selectHaloType(),
                (pose, consumer) -> {
                    Matrix3f invViewRot = TL_INV_VIEW_ROT.get().set(pose.pose());
                    if (Math.abs(invViewRot.determinant()) > 1.0E-6f) {
                        invViewRot.invert();
                    } else {
                        invViewRot.identity();
                    }
                    Vector3f right = invViewRot.transform(TL_RIGHT_AXIS.get().set(1.0f, 0.0f, 0.0f));
                    Vector3f up = invViewRot.transform(TL_UP_AXIS.get().set(0.0f, 1.0f, 0.0f));
                    if (right.lengthSquared() > 1.0E-8f && up.lengthSquared() > 1.0E-8f) {
                        right.normalize();
                        up.normalize();

                        float outerRad = (0.21f + 0.04f * radianceMix) * flicker;
                        int outerHaloA = Mth.clamp(Math.round((0.08f + 0.03f * radianceMix) * flicker * chargeRatio * 255.0f), 0, 255);
                        emitBillboardRadialHalo(pose, consumer, right, up, 0.0f, 0.0f, 0.0f, outerRad, outR, outG, outB, outerHaloA);

                        float innerRad = (0.11f + 0.025f * radianceMix) * flicker;
                        int innerHaloA = Mth.clamp(Math.round((0.18f + 0.06f * radianceMix) * flicker * chargeRatio * 255.0f), 0, 255);
                        emitBillboardRadialHalo(pose, consumer, right, up, 0.0f, 0.0f, 0.0f, innerRad, mainR, mainG, mainB, innerHaloA);

                        if (radianceMix > 0.05f) {
                            float starRad = 0.058f * flicker;
                            int starA = Mth.clamp(Math.round(0.22f * radianceMix * flicker * 255.0f), 0, 255);
                            emitBillboardRadialHalo(pose, consumer, right, up, 0.0f, -0.02f, 0.0f, starRad, coreR, coreG, coreB, starA);
                        }
                    }
                }
        );
        poseStack.popPose();

        // 2. 8-Segment 3D Flame Ribbons rising directly out of the lotus chalice wick bed [6.75..9.25] (y = 2.56/16 = 0.160f)
        poseStack.pushPose();
        poseStack.translate(0.5f, 0.160f, 0.5f);

        final float baseW = 0.088f * flameScale;
        final float baseH = 0.285f * flameScale;

        // Outer envelope (scale 1.0, alpha 0.24) + Main flame tongue (scale 0.72, alpha 0.65) + Detaching Wisps
        collector.submitCustomGeometry(
                poseStack,
                shaderActive
                        ? RenderTypes.entityTranslucent(CosmicTextures.LANTERN_FLAME_OUTER, false)
                        : selectFlameOuterType(),
                (pose, consumer) -> {
                    float viewYaw = resolveCameraFacingYaw(pose);
                    float yawA = viewYaw + 0.66f;
                    float yawB = viewYaw - 0.66f;

                    // Outer envelope (scale 1.0, alpha 0.24, #FF7A1A)
                    emitSegmentedFlameRibbon(pose, consumer, yawA, baseW, baseH, timeSec, seedOffset, inertiaX, inertiaZ, outR, outG, outB, outAlpha);
                    emitSegmentedFlameRibbon(pose, consumer, yawB, baseW, baseH, timeSec, seedOffset + 0.55f, inertiaX, inertiaZ, outR, outG, outB, outAlpha);

                    // Main flame tongue (scale 0.72, alpha 0.65, #FFCA28)
                    float mainW = baseW * 0.72f;
                    float mainH = baseH * 0.86f;
                    emitSegmentedFlameRibbon(pose, consumer, yawA, mainW, mainH, timeSec, seedOffset + 0.15f, inertiaX * 0.9f, inertiaZ * 0.9f, mainR, mainG, mainB, mainAlpha);
                    emitSegmentedFlameRibbon(pose, consumer, yawB, mainW, mainH, timeSec, seedOffset + 0.70f, inertiaX * 0.9f, inertiaZ * 0.9f, mainR, mainG, mainB, mainAlpha);

                    // Micro-flame wisps & rising sparks detaching from the flame tip
                    if (charge >= 18) {
                        emitDetachingTipWisps(pose, consumer, yawA, yawB, baseW, mainH, timeSec, seedOffset, inertiaX, inertiaZ,
                                charge, outR, outG, outB, mainR, mainG, mainB, coreR, coreG, coreB);
                    }
                }
        );

        // Inner core (scale 0.36, focused in lower half, alpha 0.85, #FFFDF5)
        collector.submitCustomGeometry(
                poseStack,
                shaderActive
                        ? RenderTypes.entityTranslucent(CosmicTextures.LANTERN_FLAME_CORE, false)
                        : selectFlameCoreType(),
                (pose, consumer) -> {
                    float viewYaw = resolveCameraFacingYaw(pose);
                    float yawA = viewYaw + 0.66f;
                    float yawB = viewYaw - 0.66f;
                    float coreW = baseW * 0.36f;
                    float coreH = baseH * 0.48f;

                    emitSegmentedFlameRibbon(pose, consumer, yawA, coreW, coreH, timeSec, seedOffset + 0.25f, inertiaX * 0.5f, inertiaZ * 0.5f, coreR, coreG, coreB, coreAlpha);
                    emitSegmentedFlameRibbon(pose, consumer, yawB, coreW, coreH, timeSec, seedOffset + 0.80f, inertiaX * 0.5f, inertiaZ * 0.5f, coreR, coreG, coreB, coreAlpha);
                }
        );

        poseStack.popPose();
    }

    /**
     * Extracts the camera-facing horizontal yaw angle in the lantern's local space so the two crossed
     * 3D flame ribbons always angle gently toward the viewer without ever turning edge-on.
     */
    private static float resolveCameraFacingYaw(PoseStack.Pose pose) {
        Matrix3f rot = new Matrix3f(pose.pose());
        if (Math.abs(rot.determinant()) > 1.0E-6f) {
            rot.invert();
        } else {
            return 0.0f;
        }
        Vector3f camForward = rot.transform(new Vector3f(0.0f, 0.0f, 1.0f));
        if (camForward.x * camForward.x + camForward.z * camForward.z < 1.0E-5f) {
            return 0.0f;
        }
        return (float) Math.atan2(camForward.x, camForward.z);
    }

    /**
     * Renders an 8-segment 3D flame ribbon with anchored base (segment 0) and non-harmonic vertical S-wave
     * + movement inertia bending toward the tip.
     */
    private static void emitSegmentedFlameRibbon(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            float yaw,
            float halfWidth,
            float totalHeight,
            float time,
            float seed,
            float inertiaX,
            float inertiaZ,
            int r,
            int g,
            int b,
            int alpha
    ) {
        float cosY = Mth.cos(yaw);
        float sinY = Mth.sin(yaw);

        for (int seg = 0; seg < RIBBON_SEGMENTS; seg++) {
            float t0 = seg / (float) RIBBON_SEGMENTS;
            float t1 = (seg + 1) / (float) RIBBON_SEGMENTS;

            float y0 = t0 * totalHeight;
            float y1 = t1 * totalHeight;

            // Segment 0 (t=0) stays strictly fixed in the wick cup; upper segments follow smooth S-curl + helical twist + inertia
            float p0 = (float) Math.pow(t0, 1.55);
            float p1 = (float) Math.pow(t1, 1.55);

            float curl0 = Mth.sin(time * 5.8f - t0 * 4.6f + seed) * 0.032f + Mth.sin(time * 11.4f - t0 * 7.2f + seed * 1.7f) * 0.008f * t0;
            float curl1 = Mth.sin(time * 5.8f - t1 * 4.6f + seed) * 0.032f + Mth.sin(time * 11.4f - t1 * 7.2f + seed * 1.7f) * 0.008f * t1;

            float dx0 = curl0 * p0 + inertiaX * p0;
            float dz0 = Mth.cos(time * 8.4f - t0 * 5.4f + seed * 1.3f) * 0.021f * p0 + inertiaZ * p0;

            float dx1 = curl1 * p1 + inertiaX * p1;
            float dz1 = Mth.cos(time * 8.4f - t1 * 5.4f + seed * 1.3f) * 0.021f * p1 + inertiaZ * p1;

            // Gentle helical yaw curl toward the flame tip
            float twist0 = yaw + 0.20f * p0 * Mth.sin(time * 4.1f + seed);
            float twist1 = yaw + 0.20f * p1 * Mth.sin(time * 4.1f + seed);
            float cos0 = Mth.cos(twist0);
            float sin0 = Mth.sin(twist0);
            float cos1 = Mth.cos(twist1);
            float sin1 = Mth.sin(twist1);

            float w0 = halfWidth * (1.0f - 0.22f * t0 * t0);
            float w1 = halfWidth * (1.0f - 0.22f * t1 * t1);

            float xL0 = -w0 * cos0 + dx0;
            float zL0 = -w0 * sin0 + dz0;
            float xR0 =  w0 * cos0 + dx0;
            float zR0 =  w0 * sin0 + dz0;

            float xL1 = -w1 * cos1 + dx1;
            float zL1 = -w1 * sin1 + dz1;
            float xR1 =  w1 * cos1 + dx1;
            float zR1 =  w1 * sin1 + dz1;

            // Vertical temperature gradient: white-hot base -> saturated middle -> warm ember tip
            int g0 = Mth.clamp(Math.round(g * (1.08f - 0.20f * t0)), 0, 255);
            int b0 = Mth.clamp(Math.round(b * (1.15f - 0.45f * t0)), 0, 255);
            int a0 = Mth.clamp(Math.round(alpha * (1.0f - 0.26f * t0 * t0)), 0, 255);

            int g1 = Mth.clamp(Math.round(g * (1.08f - 0.20f * t1)), 0, 255);
            int b1 = Mth.clamp(Math.round(b * (1.15f - 0.45f * t1)), 0, 255);
            int a1 = Mth.clamp(Math.round(alpha * (1.0f - 0.26f * t1 * t1)), 0, 255);

            float v0 = 1.0f - t0;
            float v1 = 1.0f - t1;

            emitDoubleSidedQuad(
                    pose, consumer,
                    xL0, y0, zL0, 0.0f, v0, r, g0, b0, a0,
                    xR0, y0, zR0, 1.0f, v0, r, g0, b0, a0,
                    xR1, y1, zR1, 1.0f, v1, r, g1, b1, a1,
                    xL1, y1, zL1, 0.0f, v1, r, g1, b1, a1
            );
        }
    }

    /**
     * Emits tiny golden micro-flame wisps & pinpoint ember sparks detaching from the flame tip
     * and curling upward while shrinking and fading smoothly.
     */
    private static void emitDetachingTipWisps(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            float yawA,
            float yawB,
            float baseW,
            float flameHeight,
            float time,
            float seed,
            float inertiaX,
            float inertiaZ,
            int charge,
            int outR, int outG, int outB,
            int mainR, int mainG, int mainB,
            int coreR, int coreG, int coreB
    ) {
        int wispCount = charge >= 75 ? 3 : (charge >= 42 ? 2 : 1);
        float[] periods = new float[]{1.32f, 1.78f, 1.08f};
        for (int w = 0; w < wispCount; w++) {
            float period = periods[w];
            float lifeDur = (w == 2) ? 0.48f : WISP_LIFETIME_SEC;
            float localClock = time + seed * 1.7f + w * 0.74f;
            float cyclePhase = localClock % period;
            if (cyclePhase > lifeDur) {
                continue;
            }
            float lifeNorm = cyclePhase / lifeDur;
            float detachTime = time - cyclePhase;
            float wispSeed = seed + w * 0.55f;

            // Anchor at the exact tip position when the wisp detached, then float upward in a gentle spiral curl
            float spiralAng = time * 8.5f + w * 2.2f + lifeNorm * 2.4f;
            float spiralRad = (0.011f + 0.008f * w) * lifeNorm;
            float tipX = Mth.sin(detachTime * 5.8f - 4.6f + wispSeed) * 0.032f + inertiaX
                    + Mth.cos(spiralAng) * spiralRad;
            float tipZ = Mth.cos(detachTime * 8.4f - 5.4f + wispSeed * 1.3f) * 0.021f + inertiaZ
                    + Mth.sin(spiralAng) * spiralRad;

            float riseSpan = (w == 2) ? 0.145f : 0.118f;
            float baseY = flameHeight * 0.86f + lifeNorm * riseSpan;
            float shrink = (1.0f - lifeNorm) * (1.0f - 0.32f * lifeNorm);
            float sizeMul = (w == 2) ? 0.24f : 0.34f;
            float wispW = baseW * sizeMul * shrink;
            float wispH = ((w == 2) ? 0.052f : 0.068f) * shrink;
            if (wispW <= 0.002f || wispH <= 0.002f) {
                continue;
            }

            float fadeIn = Mth.clamp(lifeNorm / 0.16f, 0.0f, 1.0f);
            float fadeOut = (1.0f - lifeNorm) * (1.0f - lifeNorm);
            int wispAlpha = Mth.clamp(Math.round(fadeIn * fadeOut * 225.0f), 0, 255);
            int r = Mth.lerpInt(lifeNorm, coreR, w == 0 ? outR : mainR);
            int g = Mth.lerpInt(lifeNorm, coreG, w == 0 ? outG : mainG);
            int b = Mth.lerpInt(lifeNorm, coreB, w == 0 ? outB : mainB);

            float cosA = Mth.cos(yawA);
            float sinA = Mth.sin(yawA);
            emitDoubleSidedQuad(
                    pose, consumer,
                    tipX - wispW * cosA, baseY,         tipZ - wispW * sinA, 0.0f, 1.0f, r, g, b, wispAlpha,
                    tipX + wispW * cosA, baseY,         tipZ + wispW * sinA, 1.0f, 1.0f, r, g, b, wispAlpha,
                    tipX + wispW * cosA, baseY + wispH, tipZ + wispW * sinA, 1.0f, 0.0f, r, g, b, wispAlpha,
                    tipX - wispW * cosA, baseY + wispH, tipZ - wispW * sinA, 0.0f, 0.0f, r, g, b, wispAlpha
            );

            float cosB = Mth.cos(yawB);
            float sinB = Mth.sin(yawB);
            emitDoubleSidedQuad(
                    pose, consumer,
                    tipX - wispW * cosB, baseY,         tipZ - wispW * sinB, 0.0f, 1.0f, r, g, b, wispAlpha,
                    tipX + wispW * cosB, baseY,         tipZ + wispW * sinB, 1.0f, 1.0f, r, g, b, wispAlpha,
                    tipX + wispW * cosB, baseY + wispH, tipZ + wispW * sinB, 1.0f, 0.0f, r, g, b, wispAlpha,
                    tipX - wispW * cosB, baseY + wispH, tipZ - wispW * sinB, 0.0f, 0.0f, r, g, b, wispAlpha
            );
        }
    }

    private static void submitGroundLightPool(
            PoseStack poseStack,
            SubmitNodeCollector collector,
            float flicker,
            float chargeRatio,
            float emberMix,
            float radianceMix
    ) {
        final int cR = 255;
        final int cG = Mth.lerpInt(radianceMix, Mth.lerpInt(emberMix, 218, 108), 242);
        final int cB = Mth.lerpInt(radianceMix, Mth.lerpInt(emberMix, 92, 30), 168);
        final int mG = Mth.lerpInt(radianceMix, Mth.lerpInt(emberMix, 196, 84), 220);
        final int mB = Mth.lerpInt(radianceMix, Mth.lerpInt(emberMix, 48, 14), 96);
        final int oG = Mth.lerpInt(emberMix, 168, 58);
        final float strength = (0.52f + 0.48f * chargeRatio + 0.14f * radianceMix);
        final float maxRadius = GROUND_POOL_RADIUS * (0.78f + 0.22f * chargeRatio);

        if (IrisCompat.isRenderingShadowPass()) {
            return;
        }
        collector.submitCustomGeometry(
                poseStack,
                IrisCompat.isShaderPackInUse() ? RenderTypes.lightning() : selectHaloType(),
                (pose, consumer) -> {
                    int a0 = Mth.clamp(Math.round(0.12f * flicker * strength * 255.0f), 0, 32);
                    int a1 = Math.round(a0 * 0.64f);
                    int a2 = Math.round(a0 * 0.30f);
                    int a3 = Math.round(a0 * 0.09f);
                    float cx = 0.5f;
                    float cz = 0.5f;
                    float r1 = maxRadius * 0.28f;
                    float r2 = maxRadius * 0.56f;
                    float r3 = maxRadius * 0.82f;

                    for (int i = 0; i < GROUND_POOL_SEGMENTS; i++) {
                        double ang0 = (i / (double) GROUND_POOL_SEGMENTS) * Mth.TWO_PI;
                        double ang1 = ((i + 1) / (double) GROUND_POOL_SEGMENTS) * Mth.TWO_PI;
                        float c0 = (float) Math.cos(ang0);
                        float s0 = (float) Math.sin(ang0);
                        float c1 = (float) Math.cos(ang1);
                        float s1 = (float) Math.sin(ang1);

                        emitPoolVertex(pose, consumer, cx, GROUND_POOL_Y, cz, cR, cG, cB, a0);
                        emitPoolVertex(pose, consumer, cx + c0 * r1, GROUND_POOL_Y, cz + s0 * r1, cR, cG, cB, a1);
                        emitPoolVertex(pose, consumer, cx + c1 * r1, GROUND_POOL_Y, cz + s1 * r1, cR, cG, cB, a1);
                        emitPoolVertex(pose, consumer, cx, GROUND_POOL_Y, cz, cR, cG, cB, a0);

                        emitPoolVertex(pose, consumer, cx + c0 * r1, GROUND_POOL_Y, cz + s0 * r1, cR, cG, cB, a1);
                        emitPoolVertex(pose, consumer, cx + c0 * r2, GROUND_POOL_Y, cz + s0 * r2, cR, mG, mB, a2);
                        emitPoolVertex(pose, consumer, cx + c1 * r2, GROUND_POOL_Y, cz + s1 * r2, cR, mG, mB, a2);
                        emitPoolVertex(pose, consumer, cx + c1 * r1, GROUND_POOL_Y, cz + s1 * r1, cR, cG, cB, a1);

                        emitPoolVertex(pose, consumer, cx + c0 * r2, GROUND_POOL_Y, cz + s0 * r2, cR, mG, mB, a2);
                        emitPoolVertex(pose, consumer, cx + c0 * r3, GROUND_POOL_Y, cz + s0 * r3, cR, oG, 18, a3);
                        emitPoolVertex(pose, consumer, cx + c1 * r3, GROUND_POOL_Y, cz + s1 * r3, cR, oG, 18, a3);
                        emitPoolVertex(pose, consumer, cx + c1 * r2, GROUND_POOL_Y, cz + s1 * r2, cR, mG, mB, a2);

                        emitPoolVertex(pose, consumer, cx + c0 * r3, GROUND_POOL_Y, cz + s0 * r3, cR, oG, 18, a3);
                        emitPoolVertex(pose, consumer, cx + c0 * maxRadius, GROUND_POOL_Y, cz + s0 * maxRadius, cR, oG, 0, 0);
                        emitPoolVertex(pose, consumer, cx + c1 * maxRadius, GROUND_POOL_Y, cz + s1 * maxRadius, cR, oG, 0, 0);
                        emitPoolVertex(pose, consumer, cx + c1 * r3, GROUND_POOL_Y, cz + s1 * r3, cR, oG, 18, a3);
                    }
                }
        );
    }

    private static void emitPoolVertex(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            float x,
            float y,
            float z,
            int r,
            int g,
            int b,
            int a
    ) {
        consumer.addVertex(pose, x, y, z).setColor(r, g, b, a);
    }

    private static void emitBillboardRadialHalo(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            Vector3f right,
            Vector3f up,
            float cx,
            float cy,
            float cz,
            float radius,
            int r,
            int g,
            int b,
            int centerAlpha
    ) {
        if (centerAlpha <= 0 || radius <= 0.0f) {
            return;
        }
        float r1 = radius * 0.42f;
        float r2 = radius * 0.78f;
        int a1 = Math.round(centerAlpha * 0.45f);
        int a2 = Math.round(centerAlpha * 0.12f);

        for (int i = 0; i < HALO_SEGMENTS; i++) {
            double ang0 = (i / (double) HALO_SEGMENTS) * Mth.TWO_PI;
            double ang1 = ((i + 1) / (double) HALO_SEGMENTS) * Mth.TWO_PI;
            float cos0 = (float) Math.cos(ang0);
            float sin0 = (float) Math.sin(ang0);
            float cos1 = (float) Math.cos(ang1);
            float sin1 = (float) Math.sin(ang1);

            float dir0x = right.x * cos0 + up.x * sin0;
            float dir0y = right.y * cos0 + up.y * sin0;
            float dir0z = right.z * cos0 + up.z * sin0;

            float dir1x = right.x * cos1 + up.x * sin1;
            float dir1y = right.y * cos1 + up.y * sin1;
            float dir1z = right.z * cos1 + up.z * sin1;

            emitPoolVertex(pose, consumer, cx, cy, cz, r, g, b, centerAlpha);
            emitPoolVertex(pose, consumer, cx + dir0x * r1, cy + dir0y * r1, cz + dir0z * r1, r, g, b, a1);
            emitPoolVertex(pose, consumer, cx + dir1x * r1, cy + dir1y * r1, cz + dir1z * r1, r, g, b, a1);
            emitPoolVertex(pose, consumer, cx, cy, cz, r, g, b, centerAlpha);

            emitPoolVertex(pose, consumer, cx + dir0x * r1, cy + dir0y * r1, cz + dir0z * r1, r, g, b, a1);
            emitPoolVertex(pose, consumer, cx + dir0x * r2, cy + dir0y * r2, cz + dir0z * r2, r, g, b, a2);
            emitPoolVertex(pose, consumer, cx + dir1x * r2, cy + dir1y * r2, cz + dir1z * r2, r, g, b, a2);
            emitPoolVertex(pose, consumer, cx + dir1x * r1, cy + dir1y * r1, cz + dir1z * r1, r, g, b, a1);

            emitPoolVertex(pose, consumer, cx + dir0x * r2, cy + dir0y * r2, cz + dir0z * r2, r, g, b, a2);
            emitPoolVertex(pose, consumer, cx + dir0x * radius, cy + dir0y * radius, cz + dir0z * radius, r, g, b, 0);
            emitPoolVertex(pose, consumer, cx + dir1x * radius, cy + dir1y * radius, cz + dir1z * radius, r, g, b, 0);
            emitPoolVertex(pose, consumer, cx + dir1x * r2, cy + dir1y * r2, cz + dir1z * r2, r, g, b, a2);
        }
    }

    private static void emitDoubleSidedQuad(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            float x0, float y0, float z0, float u0, float v0, int r0, int g0, int b0, int a0,
            float x1, float y1, float z1, float u1, float v1, int r1, int g1, int b1, int a1,
            float x2, float y2, float z2, float u2, float v2, int r2, int g2, int b2, int a2,
            float x3, float y3, float z3, float u3, float v3, int r3, int g3, int b3, int a3
    ) {
        // Front face
        addVertex(pose, consumer, x0, y0, z0, u0, v0, r0, g0, b0, a0);
        addVertex(pose, consumer, x1, y1, z1, u1, v1, r1, g1, b1, a1);
        addVertex(pose, consumer, x2, y2, z2, u2, v2, r2, g2, b2, a2);
        addVertex(pose, consumer, x3, y3, z3, u3, v3, r3, g3, b3, a3);

        // Back face
        addVertex(pose, consumer, x3, y3, z3, u3, v3, r3, g3, b3, a3);
        addVertex(pose, consumer, x2, y2, z2, u2, v2, r2, g2, b2, a2);
        addVertex(pose, consumer, x1, y1, z1, u1, v1, r1, g1, b1, a1);
        addVertex(pose, consumer, x0, y0, z0, u0, v0, r0, g0, b0, a0);
    }

    private static void addVertex(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            float x,
            float y,
            float z,
            float u,
            float v,
            int r,
            int g,
            int b,
            int a
    ) {
        consumer.addVertex(pose, x, y, z)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(FULL_BRIGHT)
                .setNormal(pose, 0.0f, 1.0f, 0.0f);
    }
}
