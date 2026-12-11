package com.secretfire.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.secretfire.client.compat.DualDepthPipeline;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.gfx.GfxBridge;
import com.secretfire.network.OpeningMeteorPayload;
import com.secretfire.particle.SecretFireParticles;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Cinema-grade 4-act renderer for the world-opening apocalyptic meteoroid atmospheric airburst & impact:
 * - Act I (0..9.7s, u = 0.00..0.22): Cold deep-space approach growing from a distant starlight glint into an
 *   atmospheric fireball as upper-air compression begins.
 * - Act II (9.7..21.5s, u = 0.22..0.488): Dense stratospheric Max-Q heating with widening molten magma fissures,
 *   bow-shock plasma crescent, fiery-smoke ablation ribbons, and early flaming crust flakes.
 * - Act III (21.5..30.0s, u = 0.488..0.68): Critical atmospheric airburst detonation — blinding supernova flash,
 *   expanding 3D Fresnel shockwave dome, dual Mach blast rings, high-altitude pyroclastic ash crown, and 40+
 *   tumbling fractured boulders blown outward as the 7.0-block crust strips down to a 2.25-block molten core.
 * - Act IV (30.0..44.0s + impact tail): Relentless C1-continuous supersonic core plunge with white Wilson vapor
 *   condensation collar until server MeteorImpactPayload triggers earthquake, ground blast, and 64m Light Pillar.
 */
public final class OpeningMeteorRenderer {
    private static final Identifier IRIS_GLOW_ORB_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/particle/glow_orb.png");
    private static final Identifier IRIS_STAR_SPARK_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/particle/star_spark.png");
    private static final Identifier IRIS_SECRET_FLAME_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/particle/secret_flame.png");
    private static final Identifier IRIS_METEORITE_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/block/ember_meteorite.png");

    private static final PoseStack IRIS_POSE_STACK = new PoseStack();
    private static final Matrix4f IRIS_ROCK_ROT = new Matrix4f();
    private static final Vector3f IRIS_CAM_RIGHT = new Vector3f();
    private static final Vector3f IRIS_CAM_UP = new Vector3f();
    private static final Vector3f IRIS_WAKE_RIGHT = new Vector3f();
    private static final Vector3f IRIS_WAKE_UP = new Vector3f();

    private static final DualDepthPipeline METEOR_SOLID_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/opening_meteor_solid"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/opening_meteor"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/opening_meteor"))
                    .globals().projection().dynamicTransforms()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, true)
                    .cull(true)
                    .blend(GfxBridge.BlendMode.TRANSLUCENT)
                    .build()
    );

    private static final DualDepthPipeline PROCEDURAL_FX_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/opening_meteor_proc_fx"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/opening_meteor_fx"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/opening_meteor_fx"))
                    .globals().projection().dynamicTransforms()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.ADDITIVE)
                    .build()
    );

    private static final DualDepthPipeline DUST_SMOKE_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/opening_meteor_dust"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/opening_meteor_fx"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/opening_meteor_fx"))
                    .globals().projection().dynamicTransforms()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.TRANSLUCENT)
                    .build()
    );

    private static final int MAIN_ROCK_RES = 22;
    private static final int DEBRIS_ROCK_RES = 5;
    private static final int WAKE_SEGMENTS = 16;
    private static final int WAKE_INDEX_COUNT = WAKE_SEGMENTS * 2 * 6;

    private static final int DOME_LON = 32;
    private static final int DOME_LAT = 14;
    private static final int DOME_INDEX_COUNT = DOME_LON * DOME_LAT * 6;

    private static final int CONE_LON = 28;
    private static final int CONE_LAT = 10;
    private static final int CONE_INDEX_COUNT = CONE_LON * CONE_LAT * 6;

    private static final int WALL_LON = 28;
    private static final int WALL_LAT = 6;
    private static final int WALL_INDEX_COUNT = WALL_LON * WALL_LAT * 6;

    private static final int RING_SEGMENTS = 48;
    private static final int RING_INDEX_COUNT = RING_SEGMENTS * 6;

    private static final float POST_IMPACT_TAIL_SEC = 13.0f;
    private static final float CINEMATIC_LETTERBOX_EXIT_SEC = 1.4f;
    private static final int MAX_ACTIVE_DEBRIS_CHUNKS = 28;
    private static final double CLIENT_PARTICLE_RANGE_SQ = 210.0 * 210.0;

    private static boolean active = false;
    private static double sx, sy, sz;
    private static double ex, ey, ez;
    private static double impactX, impactY, impactZ;
    private static float initialRadius = 7.0f;
    private static float finalRadius = 2.25f;
    private static float durationSec = 44.0f;
    private static float elapsedSec = 0.0f;
    private static float impactTimeSec = -1.0f;
    private static float airburstTimeSec = -1.0f;
    private static double airburstX, airburstY, airburstZ;
    private static long lastFrameNanos = 0L;
    private static boolean interventionTriggered = false;
    private static boolean impactTriggered = false;
    private static boolean cameraUnlockedByPlayer = false;
    private static float nextDebrisSpawnSec = 15.84f;
    private static boolean hasCinematicStartAngles = false;
    private static float cinematicStartYaw = 0.0f;
    private static float cinematicStartPitch = 0.0f;
    private static final List<DebrisChunk> DEBRIS_CHUNKS = new ArrayList<>();
    private static final List<SmokePuff> MUSHROOM_PUFFS = new ArrayList<>(40);

    private static VoxelMesh mainAsteroidMesh;
    private static final VoxelMesh[] DEBRIS_MESHES = new VoxelMesh[3];
    private static GfxBridge.GfxBuffer smoothDomeBuffer;
    private static GfxBridge.GfxBuffer bowShockConeBuffer;
    private static GfxBridge.GfxBuffer dustShockWallBuffer;
    private static GfxBridge.GfxBuffer astrolabeRingBuffer;
    private static GfxBridge.GfxBuffer unitQuadBuffer;
    private static GfxBridge.GfxBuffer verticalRibbonBuffer;
    private static GfxBridge.GfxBuffer helicalWakeBuffer;
    private static boolean buffersBuilt = false;
    private static int prewarmStage = 0;

    private OpeningMeteorRenderer() {
    }

    /**
     * Staggers fractured rock mesh generation, FX VBO creation, and RenderPearl
     * pipeline compilation across idle client ticks at world join so Frame-1 never stalls.
     */
    public static void prewarmStep() {
        if (prewarmStage >= 10 || !RenderSystem.isOnRenderThread()) {
            return;
        }
        switch (prewarmStage) {
            case 0 -> {
                if (mainAsteroidMesh == null) {
                    mainAsteroidMesh = buildFracturedRockBuffer(MAIN_ROCK_RES, 1.37f, true, "SecretFire Main Fractured Meteoroid");
                }
            }
            case 1 -> {
                if (DEBRIS_MESHES[0] == null) {
                    DEBRIS_MESHES[0] = buildFracturedRockBuffer(DEBRIS_ROCK_RES, 4.19f, false, "SecretFire Rock Debris A");
                }
            }
            case 2 -> {
                if (DEBRIS_MESHES[1] == null) {
                    DEBRIS_MESHES[1] = buildFracturedRockBuffer(DEBRIS_ROCK_RES, 7.83f, false, "SecretFire Rock Debris B");
                }
            }
            case 3 -> {
                if (DEBRIS_MESHES[2] == null) {
                    DEBRIS_MESHES[2] = buildFracturedRockBuffer(DEBRIS_ROCK_RES, 11.41f, false, "SecretFire Rock Debris C");
                }
            }
            case 4 -> {
                if (smoothDomeBuffer == null) smoothDomeBuffer = buildSmoothDomeBuffer();
                if (bowShockConeBuffer == null) bowShockConeBuffer = buildBowShockConeBuffer();
            }
            case 5 -> {
                if (dustShockWallBuffer == null) dustShockWallBuffer = buildDustShockWallBuffer();
                if (astrolabeRingBuffer == null) astrolabeRingBuffer = buildRingBuffer();
            }
            case 6 -> {
                if (unitQuadBuffer == null) unitQuadBuffer = buildUnitQuadBuffer();
                if (verticalRibbonBuffer == null) verticalRibbonBuffer = buildVerticalRibbonBuffer();
                if (helicalWakeBuffer == null) helicalWakeBuffer = buildHelicalWakeBuffer();
                buffersBuilt = true;
            }
            case 7 -> {
                if (!IrisCompat.isShaderPackInUse()) {
                    GfxBridge.prewarmPipeline(METEOR_SOLID_PIPELINE.vanilla());
                }
            }
            case 8 -> {
                if (!IrisCompat.isShaderPackInUse()) {
                    GfxBridge.prewarmPipeline(PROCEDURAL_FX_PIPELINE.vanilla());
                }
            }
            case 9 -> {
                if (!IrisCompat.isShaderPackInUse()) {
                    GfxBridge.prewarmPipeline(DUST_SMOKE_PIPELINE.vanilla());
                }
            }
            default -> {
            }
        }
        prewarmStage++;
    }

    private static float prevTickU = 0.0f;
    private static float curTickU = 0.0f;
    private static long lastTimelineGameTime = Long.MIN_VALUE;
    private static boolean pendingImpactPacket = false;
    private static double pendingImpactX = 0.0;
    private static double pendingImpactY = 0.0;
    private static double pendingImpactZ = 0.0;

    private static final double[] INTERP_POS_SCRATCH = new double[3];
    private static final double[] AUDIO_METEOR_POS_SCRATCH = new double[3];
    private static final double[] AUDIO_CRATER_POS_SCRATCH = new double[3];

    public static void onMeteorPacket(OpeningMeteorPayload p) {
        if (p == null) {
            return;
        }
        active = true;
        sx = p.startX();
        sy = p.startY();
        sz = p.startZ();
        ex = p.endX();
        ey = p.endY();
        ez = p.endZ();
        impactX = ex;
        impactY = ey;
        impactZ = ez;
        initialRadius = Math.max(3.0f, p.initialRadius());
        finalRadius = Math.max(0.4f, p.finalRadius());
        durationSec = Math.max(8.0f, p.durationSec());
        elapsedSec = 0.0f;
        impactTimeSec = -1.0f;
        airburstTimeSec = -1.0f;
        airburstX = 0.0;
        airburstY = 0.0;
        airburstZ = 0.0;
        lastFrameNanos = System.nanoTime();
        prevTickU = 0.0f;
        curTickU = 0.0f;
        lastTimelineGameTime = Long.MIN_VALUE;
        pendingImpactPacket = false;
        interventionTriggered = false;
        impactTriggered = false;
        cameraUnlockedByPlayer = false;
        nextDebrisSpawnSec = durationSec * 0.360f;
        hasCinematicStartAngles = false;
        DEBRIS_CHUNKS.clear();
        com.secretfire.SecretFireMod.LOGGER.info(
                "Client received OpeningMeteorPayload: end=({}, {}, {}), duration={}s",
                Math.round(ex), Math.round(ey), Math.round(ez), durationSec
        );
    }

    public static void onImpactPacket(double x, double y, double z) {
        if (!active || impactTriggered) {
            return;
        }
        ex = x;
        ey = y;
        ez = z;
        float u = durationSec > 0.0f ? Mth.clamp(elapsedSec / durationSec, 0.0f, 1.0f) : 1.0f;
        if (u >= 0.994f) {
            curTickU = 1.0f;
            prevTickU = 1.0f;
            elapsedSec = Math.max(elapsedSec, durationSec);
            pendingImpactPacket = false;
            triggerExplosionSequence(Minecraft.getInstance(), x, y, z);
        } else {
            pendingImpactPacket = true;
            pendingImpactX = x;
            pendingImpactY = y;
            pendingImpactZ = z;
            impactX = x;
            impactY = y;
            impactZ = z;
        }
    }

    public static void reset() {
        active = false;
        elapsedSec = 0.0f;
        impactTimeSec = -1.0f;
        airburstTimeSec = -1.0f;
        airburstX = 0.0;
        airburstY = 0.0;
        airburstZ = 0.0;
        lastFrameNanos = 0L;
        prevTickU = 0.0f;
        curTickU = 0.0f;
        lastTimelineGameTime = Long.MIN_VALUE;
        pendingImpactPacket = false;
        interventionTriggered = false;
        impactTriggered = false;
        cameraUnlockedByPlayer = false;
        nextDebrisSpawnSec = 0.0f;
        hasCinematicStartAngles = false;
        DEBRIS_CHUNKS.clear();
        MUSHROOM_PUFFS.clear();
        ClientScreenShake.setAmbientTraumaFloor(0.0f);
        SecretFireSoundManager.resetMeteorAudio();
    }

    public static boolean isCinematicCameraLocked() {
        if (!active || ClientCosmicVisionState.isActive() || cameraUnlockedByPlayer) {
            return false;
        }
        if (!com.secretfire.config.SecretFireConfig.get().enableOpeningMeteorCameraLock) {
            return false;
        }
        return !impactTriggered || (elapsedSec - impactTimeSec) < 1.65f;
    }

    public static boolean canUnlockCameraByPlayer() {
        // Short debounce only, so a key held from the loading screen does not skip it by accident.
        return isCinematicCameraLocked() && elapsedSec >= 0.5f;
    }

    public static void unlockCameraByPlayer() {
        cameraUnlockedByPlayer = true;
    }

    public static float getScreenFlashAlpha() {
        if (!active || ClientCosmicVisionState.isActive()
                || !com.secretfire.config.SecretFireConfig.get().enableCinematicScreenFlashes) {
            return 0.0f;
        }
        float flash = 0.0f;
        if (interventionTriggered && airburstTimeSec >= 0.0f) {
            float age = elapsedSec - airburstTimeSec;
            if (age >= 0.0f && age <= 0.95f) {
                float rise = smoothstep(0.0f, 0.04f, age);
                float decay = 1.0f - smoothstep(0.06f, 0.95f, age);
                float atten = computeShakeAttenuation(Minecraft.getInstance(), airburstX, airburstY, airburstZ, 260.0f);
                flash = Math.max(flash, rise * decay * 0.32f * atten);
            }
        }
        if (impactTriggered && impactTimeSec >= 0.0f) {
            float post = elapsedSec - impactTimeSec;
            if (post >= 0.0f && post <= 1.40f) {
                float rise = smoothstep(0.0f, 0.03f, post);
                float decay = 1.0f - smoothstep(0.08f, 1.40f, post);
                float atten = computeShakeAttenuation(Minecraft.getInstance(), impactX, impactY, impactZ, 260.0f);
                flash = Math.max(flash, rise * decay * 0.48f * atten);
            }
        }
        return Mth.clamp(flash, 0.0f, 0.52f);
    }

    public static int getScreenFlashRgb() {
        if (impactTriggered && impactTimeSec >= 0.0f && (elapsedSec - impactTimeSec) <= 1.55f) {
            return 0xFFE9A8;
        }
        return 0xD8ECFF;
    }

    public static float getCinematicLetterboxAlpha() {
        if (!active || ClientCosmicVisionState.isActive()) {
            return 0.0f;
        }
        float fadeIn = smoothstep(0.0f, 0.85f, elapsedSec);
        float fadeOut = !impactTriggered
                ? 1.0f
                : (1.0f - smoothstep(0.35f, CINEMATIC_LETTERBOX_EXIT_SEC, elapsedSec - impactTimeSec));
        return Mth.clamp(fadeIn * fadeOut, 0.0f, 1.0f);
    }

    /**
     * Smoothly steers the player camera across the deep-space emergence, atmospheric airburst detonation,
     * condensed core plunge, and earthquake impact so the player sees every beat without fighting mouse controls.
     */
    public static float[] computeCinematicRotation(Vec3 cameraPos, float currentYaw, float currentPitch) {
        if (!isCinematicCameraLocked() || cameraPos == null || durationSec <= 0.0f) {
            return null;
        }
        float u = Mth.clamp(elapsedSec / durationSec, 0.0f, 1.0f);
        Minecraft mc = Minecraft.getInstance();
        double[] basePos = computeInterpolatedMeteorCoords(mc, u);
        double baseMx = basePos[0];
        double baseMy = basePos[1];
        double baseMz = basePos[2];

        double targetX = !impactTriggered ? baseMx : impactX;
        double targetY = !impactTriggered ? baseMy : impactY + 2.2;
        double targetZ = !impactTriggered ? baseMz : impactZ;

        // Frame atmospheric airburst & high-altitude ash crown cleanly (u=0.468..0.640), then track plunging core directly
        float burstFrame = smoothstep(0.468f, 0.495f, u) * (1.0f - smoothstep(0.560f, 0.640f, u));
        if (!impactTriggered) {
            targetY += burstFrame * 5.5 + (1.0f - burstFrame) * 2.5;
        } else {
            float postSec = Math.max(0.0f, elapsedSec - impactTimeSec);
            targetY += smoothstep(0.35f, 5.2f, postSec) * 18.0;
        }

        double dx = targetX - cameraPos.x;
        double dy = targetY - cameraPos.y;
        double dz = targetZ - cameraPos.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0f;
        float targetPitch = Mth.clamp((float) (-Mth.atan2(dy, horiz) * (180.0 / Math.PI)), -85.0f, 82.0f);

        if (!hasCinematicStartAngles) {
            cinematicStartYaw = currentYaw;
            cinematicStartPitch = currentPitch;
            hasCinematicStartAngles = true;
        }

        float enterBlend = easeInOutCubic(smoothstep(0.0f, 1.35f, elapsedSec));
        float exitRelease = !impactTriggered
                ? 1.0f
                : (1.0f - easeInOutCubic(smoothstep(0.95f, 1.65f, elapsedSec - impactTimeSec)));
        float trackWeight = enterBlend * exitRelease;
        float deltaFromStart = Mth.wrapDegrees(targetYaw - cinematicStartYaw);
        float yaw = !impactTriggered
                ? (cinematicStartYaw + deltaFromStart * trackWeight)
                : (currentYaw + Mth.wrapDegrees(targetYaw - currentYaw) * (0.18f * exitRelease));
        float pitch = !impactTriggered
                ? Mth.lerp(trackWeight, cinematicStartPitch, targetPitch)
                : Mth.lerp(0.18f * exitRelease, currentPitch, targetPitch);

        if (mc != null && mc.player != null) {
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
            mc.player.yRotO = yaw;
            mc.player.xRotO = pitch;
        }
        return new float[]{yaw, pitch};
    }

    public static boolean isActive() {
        return active;
    }

    public static float getElapsedSec() {
        return elapsedSec;
    }

    public static float getDurationSec() {
        return durationSec;
    }

    public static boolean isImpactTriggered() {
        return impactTriggered;
    }

    /** Carpmaya 3.2 sn kala yumusak yukselip temas aninda kesilen on uyari zarfi [0..1]. */
    private static float computePreImpactWarning() {
        if (impactTriggered || durationSec <= 0.0f) {
            return 0.0f;
        }
        float warnStart = Math.max(0.0f, durationSec - 3.2f);
        return smoothstep(warnStart, warnStart + 0.85f, elapsedSec);
    }

    /** Mesafeye bagli karesel sarsinti azalmasi (en az 0.14 ile uzak taniklik hissi korunur). */
    private static float computeShakeAttenuation(Minecraft mc, double wx, double wy, double wz, float maxRange) {
        if (mc == null || mc.player == null) {
            return 0.65f;
        }
        double dx = wx - mc.player.getX();
        double dy = wy - mc.player.getY();
        double dz = wz - mc.player.getZ();
        float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float t = smoothstep(14.0f, Math.max(24.0f, maxRange), dist);
        float inv = 1.0f - t;
        return Mth.clamp(inv * inv, 0.14f, 1.0f);
    }

    /** Returns live 3D world-space (x, y, z) coordinates of the descending meteoroid. */
    public static double[] getCurrentMeteorCoords(Minecraft mc) {
        if (!active || durationSec <= 0.0f) {
            AUDIO_METEOR_POS_SCRATCH[0] = ex;
            AUDIO_METEOR_POS_SCRATCH[1] = ey;
            AUDIO_METEOR_POS_SCRATCH[2] = ez;
            return AUDIO_METEOR_POS_SCRATCH;
        }
        if (impactTriggered) {
            AUDIO_METEOR_POS_SCRATCH[0] = impactX;
            AUDIO_METEOR_POS_SCRATCH[1] = impactY;
            AUDIO_METEOR_POS_SCRATCH[2] = impactZ;
            return AUDIO_METEOR_POS_SCRATCH;
        }
        float u = Mth.clamp(elapsedSec / durationSec, 0.0f, 1.0f);
        double[] pos = computeInterpolatedMeteorCoords(mc, u);
        AUDIO_METEOR_POS_SCRATCH[0] = pos[0];
        AUDIO_METEOR_POS_SCRATCH[1] = pos[1];
        AUDIO_METEOR_POS_SCRATCH[2] = pos[2];
        return AUDIO_METEOR_POS_SCRATCH;
    }

    /** Returns target 3D world-space (x, y, z) crater coordinates for the final meteor_impact detonation. */
    public static double[] getCraterImpactCoords() {
        AUDIO_CRATER_POS_SCRATCH[0] = impactTriggered ? impactX : ex;
        AUDIO_CRATER_POS_SCRATCH[1] = impactTriggered ? impactY : ey;
        AUDIO_CRATER_POS_SCRATCH[2] = impactTriggered ? impactZ : ez;
        return AUDIO_CRATER_POS_SCRATCH;
    }

    /**
     * Smoothly suppresses vanilla clouds [0..1] immediately upon meteor spawn (u = 0.0..0.025)
     * until post-impact settle so clouds never obscure the fireball or airburst dome.
     */
    public static float getCloudSuppressionAlpha() {
        if (!active || durationSec <= 0.0f) {
            return 0.0f;
        }
        float u = elapsedSec / durationSec;
        float fadeOut = smoothstep(0.0f, 0.025f, u);
        float fadeBackStart = impactTriggered ? impactTimeSec + 2.0f : durationSec + 2.0f;
        float fadeBackEnd = fadeBackStart + 6.0f;
        float fadeBack = 1.0f - smoothstep(fadeBackStart, fadeBackEnd, elapsedSec);
        return Mth.clamp(fadeOut * fadeBack, 0.0f, 1.0f);
    }

    public static float getDoomSkyIntensity() {
        if (!active) {
            return 0.0f;
        }
        if (!impactTriggered) {
            float rise = smoothstep(durationSec * 0.06f, durationSec * 0.34f, elapsedSec);
            float preImpactSettle = 1.0f - 0.52f * smoothstep(durationSec - 1.4f, durationSec, elapsedSec);
            return Mth.clamp(rise * preImpactSettle, 0.0f, 1.0f);
        }
        float postSec = Math.max(0.0f, elapsedSec - impactTimeSec);
        float postTail = 1.0f - smoothstep(0.0f, 8.0f, postSec);
        return Mth.clamp(0.48f * postTail, 0.0f, 0.48f);
    }

    public static float getInterventionPhase() {
        if (!active) {
            return 0.0f;
        }
        return smoothstep(durationSec * 0.488f, durationSec * 0.565f, elapsedSec);
    }

    public static float getPostImpactHazePhase() {
        if (!active || (!impactTriggered && elapsedSec < durationSec - 0.8f)) {
            return 0.0f;
        }
        if (impactTriggered) {
            float postSec = Math.max(0.0f, elapsedSec - impactTimeSec);
            return smoothstep(-0.3f, 0.45f, elapsedSec - impactTimeSec) * (1.0f - 0.30f * smoothstep(3.2f, 8.2f, postSec));
        }
        return smoothstep(durationSec - 0.8f, durationSec, elapsedSec) * 0.65f;
    }

    /**
     * Warm molten-gold thermal glow envelope [0..1] radiating from the freshly carved crater for ~4.5s after impact.
     */
    public static float getPostImpactThermalGlow() {
        if (!active || !impactTriggered) {
            return 0.0f;
        }
        float postSec = Math.max(0.0f, elapsedSec - impactTimeSec);
        return smoothstep(0.0f, 0.22f, postSec) * (1.0f - smoothstep(0.65f, 4.6f, postSec));
    }

    /**
     * Single smooth non-strobing supernova flash envelope as the bolide outer crust detonates at u = 0.488..0.590.
     */
    public static float getCosmicTouchFlashPulse() {
        if (!active || durationSec <= 0.0f) {
            return 0.0f;
        }
        float u = elapsedSec / durationSec;
        if (u < 0.488f || u > 0.590f) {
            return 0.0f;
        }
        float rise = smoothstep(0.488f, 0.496f, u);
        float decay = 1.0f - smoothstep(0.496f, 0.590f, u);
        return Mth.clamp(rise * decay, 0.0f, 1.0f);
    }

    /**
     * Subtle camera FOV choreography for stratospheric airburst concussion (+4.2 deg), supersonic core plunge
     * focus (-2.2 deg), and crater impact shockwave (+3.8 deg).
     */
    public static float getMeteorFovDelta() {
        if (!active || durationSec <= 0.0f) {
            return 0.0f;
        }
        float u = elapsedSec / durationSec;
        float strikeWiden = smoothstep(0.488f, 0.502f, u) * (1.0f - smoothstep(0.515f, 0.600f, u)) * 4.8f;
        float plungeTighten = !impactTriggered
                ? smoothstep(0.610f, 0.965f, u) * -3.2f
                : (1.0f - smoothstep(0.0f, 0.28f, elapsedSec - impactTimeSec)) * -3.2f;
        float blastFov = !impactTriggered
                ? 0.0f
                : smoothstep(0.0f, 0.12f, elapsedSec - impactTimeSec)
                        * (1.0f - smoothstep(0.20f, 2.35f, elapsedSec - impactTimeSec)) * 5.8f;
        return strikeWiden + plungeTighten + blastFov;
    }

    private static void triggerExplosionSequence(Minecraft mc, double ix, double iy, double iz) {
        if (impactTriggered) {
            return;
        }
        impactTriggered = true;
        impactTimeSec = elapsedSec;
        impactX = ix;
        impactY = iy;
        impactZ = iz;

        float impactAtten = computeShakeAttenuation(mc, ix, iy, iz, 220.0f);
        ClientScreenShake.triggerImpact(0.95f * impactAtten, 2.2f);
        ClientScreenShake.triggerVerticalDip(3.2f * impactAtten);
        ClientScreenShake.triggerEarthquake(1.12f * impactAtten, 3.4f);
        SecretFireSoundManager.triggerMeteorImpactNow();

        if (mc == null || mc.level == null) {
            return;
        }
        var rand = mc.level.getRandom();
        for (int i = 0; i < 22 && DEBRIS_CHUNKS.size() < MAX_ACTIVE_DEBRIS_CHUNKS; i++) {
            double ang = (i / 22.0) * Math.PI * 2.0 + (rand.nextDouble() - 0.5) * 0.22;
            float speed = 6.8f + rand.nextFloat() * 12.2f;
            float vy = 10.0f + rand.nextFloat() * 11.5f;
            double radOff = 0.6 + rand.nextDouble() * 2.1;
            DEBRIS_CHUNKS.add(new DebrisChunk(
                    ix + Math.cos(ang) * radOff,
                    iy + 0.6,
                    iz + Math.sin(ang) * radOff,
                    (float) Math.cos(ang) * speed,
                    vy,
                    (float) Math.sin(ang) * speed,
                    0.32f + rand.nextFloat() * 0.46f,
                    2.6f + rand.nextFloat() * 1.8f,
                    rand.nextInt(3),
                    (rand.nextFloat() - 0.5f) * 9.0f,
                    (rand.nextFloat() - 0.5f) * 9.0f,
                    (rand.nextFloat() - 0.5f) * 9.0f
            ));
        }
        if (mc.player != null && mc.player.distanceToSqr(ix, iy, iz) > CLIENT_PARTICLE_RANGE_SQ) {
            return;
        }
        ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
        ColorParticleOption ivory = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        // Merkezden disa hizla yayilan yatay sok dalgasi partikul halkasi
        for (int i = 0; i < 22; i++) {
            double ang = (i / 22.0) * Math.PI * 2.0 + (rand.nextDouble() - 0.5) * 0.14;
            double hSpeed = 0.46 + rand.nextDouble() * 0.22;
            mc.level.addParticle(i % 2 == 0 ? ivory : gold,
                    ix + Math.cos(ang) * 0.9, iy + 0.25, iz + Math.sin(ang) * 0.9,
                    Math.cos(ang) * hSpeed, 0.015 + rand.nextDouble() * 0.030, Math.sin(ang) * hSpeed);
            if (i % 2 == 0) {
                mc.level.addParticle(ParticleTypes.LARGE_SMOKE,
                        ix + Math.cos(ang) * 1.2, iy + 0.22, iz + Math.sin(ang) * 1.2,
                        Math.cos(ang) * (hSpeed * 0.72), 0.03, Math.sin(ang) * (hSpeed * 0.72));
            }
        }
        // Dikey sacilan kivilcim ve sicak duman
        for (int i = 0; i < 18; i++) {
            double ang = (i / 18.0) * Math.PI * 2.0 + (rand.nextDouble() - 0.5) * 0.26;
            double spd = 0.12 + rand.nextDouble() * 0.24;
            double ox = (rand.nextDouble() - 0.5) * 3.4;
            double oz = (rand.nextDouble() - 0.5) * 3.4;
            mc.level.addParticle(i % 2 == 0 ? gold : ivory, ix + ox, iy + 0.5, iz + oz,
                    Math.cos(ang) * spd, 0.22 + rand.nextDouble() * 0.30, Math.sin(ang) * spd);
            if (i % 3 == 0) {
                mc.level.addParticle(ParticleTypes.LAVA, ix + ox * 0.6, iy + 0.7, iz + oz * 0.6,
                        Math.cos(ang) * spd * 0.45, 0.28 + rand.nextDouble() * 0.26, Math.sin(ang) * spd * 0.45);
            }
        }
    }

    public static void tickClient(Minecraft mc) {
        if (!active || mc == null || mc.level == null || mc.isPaused()) {
            return;
        }
        float u = Mth.clamp(elapsedSec / durationSec, 0.0f, 1.0f);
        float travel = computeTravelFraction(u);
        double mx = Mth.lerp(travel, sx, ex);
        double my = Mth.lerp(travel, sy, ey);
        double mz = Mth.lerp(travel, sz, ez);
        float shrink = computeShrinkPhase(elapsedSec);
        float curR = computeCurrentRadius(u, shrink);
        float atmoIgnite = smoothstep(0.14f, 0.38f, u);
        var rand = mc.level.getRandom();
        long tick = mc.level.getGameTime();
        boolean withinParticleView = mc.player == null || mc.player.distanceToSqr(mx, my, mz) <= CLIENT_PARTICLE_RANGE_SQ;

        int densityMode = com.secretfire.config.SecretFireConfig.get().getParticleDensityMode();
        // Act I-II: FPS dostu dengeli gokyuzu duman ve ates izi (2 tick'te bir ve mesafe filtreli)
        int trailInterval = densityMode == 0 ? 4 : 2;
        if (!impactTriggered && withinParticleView && u < 0.488f && atmoIgnite > 0.04f && tick % trailInterval == 0) {
            int maxTrail = densityMode == 0 ? 1 : (densityMode == 1 ? 2 : 3);
            int trailCount = Math.min(maxTrail, 1 + Math.round(2.0f * atmoIgnite));
            ColorParticleOption ember = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFF6D1A);
            for (int i = 0; i < trailCount; i++) {
                double ox = (rand.nextDouble() - 0.5) * curR * 0.95;
                double oy = (rand.nextDouble() - 0.5) * curR * 0.95;
                double oz = (rand.nextDouble() - 0.5) * curR * 0.95;
                if (densityMode >= 1 || i == 0) {
                    mc.level.addParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, mx + ox, my + oy, mz + oz, 0.0, 0.045, 0.0);
                }
                mc.level.addParticle(ember, mx + ox, my + oy, mz + oz,
                        (rand.nextDouble() - 0.5) * 0.12, 0.06, (rand.nextDouble() - 0.5) * 0.12);
            }
        }

        // Act II Max-Q Aerodynamic Stress (u = 0.360..0.486): Early superheated crust flakes peel off prior to airburst
        if (!impactTriggered && u >= 0.360f && u < 0.486f && elapsedSec >= nextDebrisSpawnSec && DEBRIS_CHUNKS.size() < 5) {
            nextDebrisSpawnSec += (durationSec * 0.125f) / 5.0f;
            double theta = rand.nextDouble() * Math.PI * 2.0;
            double phi = (rand.nextDouble() - 0.35) * Math.PI * 0.7;
            float dirX = (float) (Math.cos(theta) * Math.cos(phi));
            float dirY = (float) Math.sin(phi);
            float dirZ = (float) (Math.sin(theta) * Math.cos(phi));
            double spawnDist = curR * (0.90 + rand.nextDouble() * 0.20);
            float speed = 2.4f + rand.nextFloat() * 2.2f;
            DEBRIS_CHUNKS.add(new DebrisChunk(
                    mx + dirX * spawnDist,
                    my + dirY * spawnDist,
                    mz + dirZ * spawnDist,
                    dirX * speed,
                    dirY * speed + 1.4f,
                    dirZ * speed,
                    0.26f + rand.nextFloat() * 0.20f,
                    2.0f + rand.nextFloat() * 0.9f,
                    rand.nextInt(3),
                    (rand.nextFloat() - 0.5f) * 5.2f,
                    (rand.nextFloat() - 0.5f) * 5.2f,
                    (rand.nextFloat() - 0.5f) * 5.2f
            ));
        }

        // Act III Cue (u = 0.488): Critical Atmospheric Airburst Detonation — blows outer silicate shell apart into 42 radial chunks
        float interStart = durationSec * 0.488f;
        if (!interventionTriggered && elapsedSec >= interStart) {
            interventionTriggered = true;
            airburstTimeSec = elapsedSec;
            airburstX = mx;
            airburstY = my;
            airburstZ = mz;
            float burstAtten = computeShakeAttenuation(mc, mx, my, mz, 220.0f);
            ClientScreenShake.triggerImpact(0.72f * burstAtten, 2.2f * burstAtten);

            ColorParticleOption whiteSpark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
            ColorParticleOption amberOrb = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFF9422);
            int ringSparks = densityMode == 0 ? 8 : (densityMode == 1 ? 12 : 16);
            int shellSparks = densityMode == 0 ? 8 : (densityMode == 1 ? 14 : 20);
            int smokePuffs = densityMode == 0 ? 3 : 6;
            for (int i = 0; i < ringSparks; i++) {
                double ang = (i / (double) ringSparks) * Math.PI * 2.0;
                double spd = 0.65 + rand.nextDouble() * 0.45;
                mc.level.addParticle(i % 2 == 0 ? whiteSpark : amberOrb,
                        mx, my, mz,
                        Math.cos(ang) * spd, (rand.nextDouble() - 0.35) * 0.24, Math.sin(ang) * spd);
            }
            for (int i = 0; i < shellSparks; i++) {
                double theta = rand.nextDouble() * Math.PI * 2.0;
                double phi = rand.nextDouble() * Math.PI - Math.PI * 0.5;
                double spd = 0.35 + rand.nextDouble() * 0.62;
                mc.level.addParticle(i % 2 == 0 ? whiteSpark : amberOrb,
                        mx, my, mz,
                        Math.cos(theta) * Math.cos(phi) * spd,
                        Math.sin(phi) * spd,
                        Math.sin(theta) * Math.cos(phi) * spd);
            }
            for (int i = 0; i < smokePuffs; i++) {
                mc.level.addParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                        mx + (rand.nextDouble() - 0.5) * curR * 1.4,
                        my + (rand.nextDouble() - 0.5) * curR * 1.2,
                        mz + (rand.nextDouble() - 0.5) * curR * 1.4,
                        (rand.nextDouble() - 0.5) * 0.16, 0.08 + rand.nextDouble() * 0.08, (rand.nextDouble() - 0.5) * 0.16);
            }

            Vector3f trajDir = new Vector3f((float) (ex - sx), (float) (ey - sy), (float) (ez - sz));
            if (trajDir.lengthSquared() > 1.0E-4f) {
                trajDir.normalize();
            } else {
                trajDir.set(0.0f, -1.0f, 0.0f);
            }
            Vector3f refAxis = Math.abs(trajDir.y) > 0.90f ? new Vector3f(1.0f, 0.0f, 0.0f) : new Vector3f(0.0f, 1.0f, 0.0f);
            Vector3f perpU = new Vector3f(trajDir).cross(refAxis).normalize();
            Vector3f perpV = new Vector3f(trajDir).cross(perpU).normalize();

            for (int c = 0; c < 22 && DEBRIS_CHUNKS.size() < MAX_ACTIVE_DEBRIS_CHUNKS; c++) {
                double ang = rand.nextDouble() * Math.PI * 2.0;
                float clusterJitter = 0.45f + rand.nextFloat() * 0.85f;
                float forwardBias = -0.25f + rand.nextFloat() * 1.45f; // mostly forward/outward shatter cone along trajectory
                float dirX = perpU.x * (float) Math.cos(ang) * clusterJitter + perpV.x * (float) Math.sin(ang) * clusterJitter + trajDir.x * forwardBias;
                float dirY = perpU.y * (float) Math.cos(ang) * clusterJitter + perpV.y * (float) Math.sin(ang) * clusterJitter + trajDir.y * forwardBias;
                float dirZ = perpU.z * (float) Math.cos(ang) * clusterJitter + perpV.z * (float) Math.sin(ang) * clusterJitter + trajDir.z * forwardBias;
                float len = (float) Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
                if (len > 1.0E-4f) {
                    dirX /= len;
                    dirY /= len;
                    dirZ /= len;
                }
                double spawnDist = curR * (0.45 + rand.nextDouble() * 0.65);
                float speed = 9.0f + rand.nextFloat() * 19.0f;
                float chunkRad = (c < 8)
                        ? (1.15f + rand.nextFloat() * 0.65f)   // heavy jagged crust slabs
                        : (0.65f + rand.nextFloat() * 0.55f);  // secondary burning fragments
                DEBRIS_CHUNKS.add(new DebrisChunk(
                        mx + dirX * spawnDist,
                        my + dirY * spawnDist,
                        mz + dirZ * spawnDist,
                        dirX * speed,
                        dirY * speed + 1.5f + rand.nextFloat() * 3.0f,
                        dirZ * speed,
                        chunkRad,
                        2.6f + rand.nextFloat() * 1.4f,
                        rand.nextInt(3),
                        (rand.nextFloat() - 0.5f) * 9.5f,
                        (rand.nextFloat() - 0.5f) * 9.5f,
                        (rand.nextFloat() - 0.5f) * 9.5f
                ));
            }
        }

        // Post-Airburst Stripping Tail (u = 0.490..0.560): lingering molten slag shedding around the liberated core
        if (!impactTriggered && u >= 0.490f && u <= 0.560f) {
            ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
            ColorParticleOption white = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
            for (int i = 0; i < 4; i++) {
                double ang = rand.nextDouble() * Math.PI * 2.0;
                double rOff = curR * (0.78 + rand.nextDouble() * 0.45);
                double px = mx + Math.cos(ang) * rOff;
                double py = my + (rand.nextDouble() - 0.4) * curR;
                double pz = mz + Math.sin(ang) * rOff;
                mc.level.addParticle(ParticleTypes.LAVA, px, py, pz, Math.cos(ang) * 0.24, 0.12, Math.sin(ang) * 0.24);
                mc.level.addParticle(i % 2 == 0 ? gold : white, px, py, pz, Math.cos(ang) * 0.18, 0.10, Math.sin(ang) * 0.18);
            }
        }

        // Act IV Supersonic Condensed-Core Plunge Trail (until server impact, distance-filtered & capped)
        if (!impactTriggered && withinParticleView && u >= 0.495f) {
            ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
            ColorParticleOption white = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
            for (int i = 0; i < 2; i++) {
                double ox = (rand.nextDouble() - 0.5) * curR * 0.85;
                double oy = (rand.nextDouble() - 0.5) * curR * 0.85;
                double oz = (rand.nextDouble() - 0.5) * curR * 0.85;
                mc.level.addParticle(i == 0 ? white : gold, mx + ox, my + oy, mz + oz,
                        (rand.nextDouble() - 0.5) * 0.09, 0.075, (rand.nextDouble() - 0.5) * 0.09);
            }
            if (tick % 2 == 0) {
                mc.level.addParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                        mx + (rand.nextDouble() - 0.5) * curR * 0.6,
                        my + curR * 0.35,
                        mz + (rand.nextDouble() - 0.5) * curR * 0.6,
                        0.0, 0.05, 0.0);
            }

            // Darbeden 3.2 sn once ust atmosfer gokyuzu yaklasim izi ve hafif zemin pariltisi (FPS korumali cap)
            float preWarn = computePreImpactWarning();
            if (preWarn > 0.04f && tick % 2 == 0) {
                double tdx = ex - sx;
                double tdy = ey - sy;
                double tdz = ez - sz;
                double tLen = Math.max(1.0, Math.sqrt(tdx * tdx + tdy * tdy + tdz * tdz));
                double ux = tdx / tLen;
                double uy = tdy / tLen;
                double uz = tdz / tLen;
                double backDist = 6.0 + rand.nextDouble() * 28.0;
                double gx = mx - ux * backDist + (rand.nextDouble() - 0.5) * 1.4;
                double gy = my - uy * backDist + (rand.nextDouble() - 0.5) * 1.4;
                double gz = mz - uz * backDist + (rand.nextDouble() - 0.5) * 1.4;
                ColorParticleOption guideGlow = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFE29A);
                ColorParticleOption groundShimmer = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFAA44);
                mc.level.addParticle(guideGlow, gx, gy, gz, -ux * 0.02, 0.03, -uz * 0.02);
                mc.level.addParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, gx, gy, gz, 0.0, 0.035, 0.0);
                if (tick % 4 == 0) {
                    double ang = rand.nextDouble() * Math.PI * 2.0;
                    double rad = 0.6 + rand.nextDouble() * 2.4;
                    mc.level.addParticle(groundShimmer,
                            ex + Math.cos(ang) * rad, ey + 0.45 + rand.nextDouble() * 0.35, ez + Math.sin(ang) * rad,
                            0.0, 0.025, 0.0);
                }
            }
        }

        // Emit blazing flame & smoke contrails behind tumbling fractured boulders (capped for FPS)
        if (tick % 2 == 0 && !DEBRIS_CHUNKS.isEmpty()) {
            ColorParticleOption shardAmber = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFF8C24);
            int emitted = 0;
            for (DebrisChunk chunk : DEBRIS_CHUNKS) {
                if (chunk.ageSec < chunk.maxAgeSec * 0.78f && emitted++ < 10) {
                    if (!impactTriggered) {
                        mc.level.addParticle(ParticleTypes.FLAME,
                                chunk.x, chunk.y, chunk.z,
                                -chunk.vx * 0.012, -chunk.vy * 0.012 + 0.02, -chunk.vz * 0.012);
                        mc.level.addParticle(shardAmber,
                                chunk.x, chunk.y, chunk.z,
                                -chunk.vx * 0.010, -chunk.vy * 0.010 + 0.03, -chunk.vz * 0.010);
                        if (emitted % 2 == 0) {
                            mc.level.addParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                                    chunk.x, chunk.y, chunk.z, 0.0, 0.04, 0.0);
                        }
                    } else {
                        mc.level.addParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                                chunk.x, chunk.y, chunk.z, 0.0, 0.04, 0.0);
                    }
                }
            }
        }

        // 10-15 sn (0.2s .. 12.8s) krater uzerinden yavasca yukselen ince duman ve kivilcim soguma izi
        boolean withinImpactView = mc.player == null || mc.player.distanceToSqr(impactX, impactY, impactZ) <= (140.0 * 140.0);
        if (impactTriggered && withinImpactView && tick % 3 == 0) {
            float postSec = Math.max(0.0f, elapsedSec - impactTimeSec);
            if (postSec >= 0.20f && postSec <= 12.8f) {
                float coolFactor = 1.0f - smoothstep(1.5f, 12.8f, postSec);
                int sparkCount = Math.max(1, Math.round(1.0f + coolFactor));
                ColorParticleOption amber = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFF9E2C);
                ColorParticleOption star = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFF6D6);
                for (int i = 0; i < sparkCount; i++) {
                    double ang = rand.nextDouble() * Math.PI * 2.0;
                    double rad = (0.35 + Math.sqrt(rand.nextDouble()) * 3.8) * (0.45 + 0.55 * coolFactor);
                    double sxPos = impactX + Math.cos(ang) * rad;
                    double syPos = impactY + 0.25 + rand.nextDouble() * 0.40;
                    double szPos = impactZ + Math.sin(ang) * rad;
                    double riseY = 0.045 + rand.nextDouble() * 0.065 * (0.4 + 0.6 * coolFactor);
                    mc.level.addParticle(i == 0 ? amber : star, sxPos, syPos, szPos,
                            (rand.nextDouble() - 0.5) * 0.02, riseY, (rand.nextDouble() - 0.5) * 0.02);
                }
                if (tick % 6 == 0) {
                    mc.level.addParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                            impactX + (rand.nextDouble() - 0.5) * 1.6,
                            impactY + 0.35,
                            impactZ + (rand.nextDouble() - 0.5) * 1.6,
                            0.0, 0.032 + 0.018 * coolFactor, 0.0);
                }
            }
        }

        // Detonate only on exact physical ground contact once pending impact packet has arrived or after 2.5s safety fallback
        if (!impactTriggered && ((pendingImpactPacket && (curTickU >= 0.999f || elapsedSec >= durationSec - 0.005f))
                || elapsedSec >= durationSec + 2.5f)) {
            double tx = pendingImpactPacket ? pendingImpactX : ex;
            double ty = pendingImpactPacket ? pendingImpactY : ey;
            double tz = pendingImpactPacket ? pendingImpactZ : ez;
            pendingImpactPacket = false;
            triggerExplosionSequence(mc, tx, ty, tz);
        }
    }

    public static void onEndMain(LevelRenderContext context) {
        if (IrisCompat.isShaderPackInUse()) {
            return;
        }
        renderInternal(
                GfxBridge.mainRenderTarget(context),
                context.levelState().cameraRenderState
        );
    }

    /**
     * Renders the full procedural GLSL Opening Meteor (solid core, plasma coma, helical wake,
     * and shockwave rings) after Iris finalizeLevelRendering() using DualDepthPipeline so
     * shaderpack volumetric clouds/fog and TAA never erase the meteor's fire trail.
     */
    public static void renderPostIris(RenderTarget mainTarget, CameraRenderState cameraState) {
        if (!IrisCompat.isRenderTargetValid(mainTarget)) {
            return;
        }
        renderInternal(mainTarget, cameraState);
    }

    /**
     * Stages all 4 acts of the Opening Meteor into IrisCompat.IrisBatch before the level RenderPass
     * opens (depthTest=true, depthMask=false for FX, exempt from any distance cap or chunk-light
     * culling, with extended head-to-tail AABB check).
     */
    public static void prepareIrisTranslucentFeatures(CameraRenderState cameraState) {
        if (!IrisCompat.isShaderPackInUse() || !active || ClientCosmicVisionState.isActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || cameraState == null) {
            return;
        }
        if (cameraState.pos == null || cameraState.viewRotationMatrix == null) {
            return;
        }

        float dt = advanceTimelineClock(mc);
        if ((impactTriggered && elapsedSec >= impactTimeSec + POST_IMPACT_TAIL_SEC)
                || elapsedSec >= durationSec + 20.0f) {
            reset();
            return;
        }
        updateDebrisPhysics(dt);

        Vec3 camPos = cameraState.pos;
        IrisCompat.extractCameraAxes(cameraState.viewRotationMatrix, IRIS_CAM_RIGHT, IRIS_CAM_UP);

        float u = Mth.clamp(elapsedSec / durationSec, 0.0f, 1.0f);
        float travel = computeTravelFraction(u);
        float shrinkPhase = computeShrinkPhase(elapsedSec);
        float curRadius = computeCurrentRadius(u, shrinkPhase);
        float atmoIgnite = smoothstep(0.06f, 0.34f, u);
        float preWarn = computePreImpactWarning();
        float preImpactProx = (!impactTriggered) ? smoothstep(0.986f, 0.999f, u) : 0.0f;

        float preBurstStress = (!impactTriggered && u >= 0.360f && u < 0.488f) ? smoothstep(0.360f, 0.488f, u) : 0.0f;
        float airburstAge = (interventionTriggered && airburstTimeSec >= 0.0f) ? Math.max(0.0f, elapsedSec - airburstTimeSec) : -1.0f;

        float ambientFloor = 0.0f;
        if (!impactTriggered) {
            if (u < 0.488f) {
                ambientFloor = smoothstep(0.14f, 0.488f, u) * 0.34f;
            } else if (u < 0.600f) {
                ambientFloor = Mth.lerp(smoothstep(0.488f, 0.600f, u), 0.38f, 0.16f);
            } else {
                ambientFloor = 0.16f + smoothstep(0.600f, 0.905f, u) * 0.18f + preImpactProx * 0.48f;
            }
        }
        ClientScreenShake.setAmbientTraumaFloor(ambientFloor);

        float shudderWindow = smoothstep(durationSec * 0.360f, durationSec * 0.488f, elapsedSec)
                * (1.0f - smoothstep(durationSec * 0.505f, durationSec * 0.600f, elapsedSec));
        float strikePulse = getCosmicTouchFlashPulse();
        double[] basePos = computeInterpolatedMeteorCoords(mc, u);
        double mx = basePos[0] + shudderWindow * Mth.sin(elapsedSec * 33.0f) * 0.28;
        double my = basePos[1] + shudderWindow * Mth.cos(elapsedSec * 29.0f) * 0.22 - strikePulse * 0.42;
        double mz = basePos[2] + shudderWindow * Mth.sin(elapsedSec * 24.0f) * 0.28;
        float meteorAlpha = !impactTriggered ? smoothstep(0.0f, 0.06f, u) : 0.0f;
        float solidRockAlpha = !impactTriggered ? smoothstep(0.035f, 0.220f, u) : 0.0f;

        Vector3f dir = new Vector3f((float) (ex - sx), (float) (ey - sy), (float) (ez - sz));
        if (dir.lengthSquared() > 1.0E-4f) {
            dir.normalize();
        } else {
            dir.set(0.0f, -1.0f, 0.0f);
        }

        double maxWakeLen = (curRadius * 6.2 + 24.0 * (1.0 - shrinkPhase)) * Math.max(0.25f, atmoIgnite) + 12.0;
        boolean meteorSpanVisible = IrisCompat.isSpanVisible(
                cameraState,
                mx, my, mz,
                mx - dir.x * maxWakeLen, my - dir.y * maxWakeLen, mz - dir.z * maxWakeLen,
                Math.max(curRadius * 3.0, 18.0)
        );

        float crustStrip = smoothstep(durationSec * 0.488f, durationSec * 0.548f, elapsedSec);
        float finalPlunge = smoothstep(durationSec * 0.620f, durationSec * 0.900f, elapsedSec);
        float wakeIntensity = Mth.clamp(meteorAlpha * atmoIgnite * (0.94f - 0.18f * crustStrip + 0.24f * finalPlunge), 0.0f, 1.0f);
        float postSec = impactTriggered ? Math.max(0.0f, elapsedSec - impactTimeSec) : -1.0f;

        IrisCompat.IrisBatch batch = IrisCompat.getSharedBatch();
        batch.beginGroup(IrisCompat.GROUP_OPENING_METEOR);

        // 1. Solid 3D Meteoroid Core & Tumbling Ejecta Chunks (only materialize once blazing coma hides pop-in)
        boolean drawMainMeteor = (!impactTriggered && solidRockAlpha > 0.03f && meteorSpanVisible);
        if (drawMainMeteor || !DEBRIS_CHUNKS.isEmpty()) {
            RenderType rockType = RenderTypes.entityTranslucent(IRIS_METEORITE_TEX, false);
            VertexConsumer rockVc = batch.getBuffer(rockType);
            if (drawMainMeteor) {
                float glowBoost = Mth.clamp(atmoIgnite * 0.65f + strikePulse * 0.35f + preBurstStress * 0.35f, 0.25f, 1.0f);
                float axialSpin = 0.42f + 1.65f * u + 1.45f * shrinkPhase;
                emitIrisMeteoroidCube(rockVc, camPos, mx, my, mz, curRadius,
                        elapsedSec * axialSpin, elapsedSec * (0.24f + 0.45f * u),
                        1.0f, Mth.lerp(glowBoost, 0.48f, 0.82f), Mth.lerp(glowBoost, 0.36f, 0.45f), solidRockAlpha);
            }
            for (DebrisChunk chunk : DEBRIS_CHUNKS) {
                float life = chunk.ageSec / chunk.maxAgeSec;
                if (life >= 1.0f) {
                    continue;
                }
                float chunkScale = chunk.radius * (1.0f - 0.60f * easeInOutCubic(life));
                if (chunkScale <= 0.04f) {
                    continue;
                }
                emitIrisMeteoroidCube(rockVc, camPos, chunk.x, chunk.y, chunk.z, chunkScale,
                        chunk.ry, chunk.rx,
                        0.95f, 0.56f * (1.0f - life * 0.6f) + 0.22f, 0.28f * (1.0f - life * 0.7f) + 0.14f, 1.0f);
            }
            batch.finishSegment();
        }

        // 2. Translucent Pyroclastic Smoke, Ablation Wake & Airburst Shockwave (depthTest=true, depthMask=false)
        CosmicTextures.ensureSkyBaseRegistered();
        RenderType glowTrans = IrisCompat.particleTranslucent(IRIS_GLOW_ORB_TEX);
        RenderType flameAdd = IrisCompat.particleAdditive(IRIS_SECRET_FLAME_TEX);
        RenderType glowAdd = IrisCompat.particleAdditive(IRIS_GLOW_ORB_TEX);
        RenderType sparkAdd = IrisCompat.particleAdditive(IRIS_STAR_SPARK_TEX);
        RenderType rayAdd = IrisCompat.particleAdditive(CosmicTextures.SOFT_GLOW);

        VertexConsumer smokeVc = batch.getBuffer(glowTrans);
        VertexConsumer flameVc = batch.getBuffer(flameAdd);
        VertexConsumer addGlowVc = batch.getBuffer(glowAdd);
        VertexConsumer sparkVc = batch.getBuffer(sparkAdd);
        VertexConsumer rayVc = batch.getBuffer(rayAdd);

        if (!impactTriggered && u < 0.30f) {
            float gleamEnv = smoothstep(0.0f, 0.08f, u) * (1.0f - smoothstep(0.18f, 0.30f, u));
            if (gleamEnv > 0.01f) {
                float mrx = (float) (mx - camPos.x);
                float mry = (float) (my - camPos.y);
                float mrz = (float) (mz - camPos.z);
                float warmShift = smoothstep(0.06f, 0.24f, u);
                float starRad = Mth.lerp(easeOutCubic(u / 0.30f), 0.55f, curRadius * 1.45f + 2.2f);
                IrisCompat.emitBillboardQuad(sparkVc, mrx, mry, mrz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                        starRad, starRad, elapsedSec * 0.25f,
                        Mth.lerp(warmShift, 0.86f, 1.0f), Mth.lerp(warmShift, 0.92f, 0.78f), Mth.lerp(warmShift, 1.0f, 0.38f),
                        Math.max(0.12f, gleamEnv * 0.85f));
            }
        }

        if (!impactTriggered && meteorAlpha > 0.01f && meteorSpanVisible) {
            float mrx = (float) (mx - camPos.x);
            float mry = (float) (my - camPos.y);
            float mrz = (float) (mz - camPos.z);

            // Outer fiery coma & white-hot hypersonic shock core
            float comaHalf = curRadius * 1.75f + 2.2f * atmoIgnite + 2.4f * preBurstStress;
            IrisCompat.emitBillboardQuad(addGlowVc, mrx, mry, mrz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                    comaHalf, comaHalf, elapsedSec * 1.1f, 1.0f, 0.56f, 0.14f, Math.max(0.12f, meteorAlpha * atmoIgnite * 0.82f));
            IrisCompat.emitBillboardQuad(sparkVc, mrx, mry, mrz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                    curRadius * 1.18f + 0.6f, curRadius * 1.18f + 0.6f, elapsedSec * 2.4f, 1.0f, 0.94f, 0.78f, Math.max(0.12f, meteorAlpha * 0.92f));

            // Helical fire & smoke ablation tail spanning up to 40+ blocks cleanly even if head exits screen
            if (wakeIntensity > 0.005f) {
                emitIrisHelicalWake(smokeVc, flameVc, camPos, mx, my, mz, dir, curRadius, maxWakeLen - 12.0, elapsedSec, wakeIntensity);
            }

            if (u >= 0.488f) {
                float pA = Math.max(0.12f, meteorAlpha * (0.45f + 0.40f * finalPlunge));
                IrisCompat.emitBillboardQuad(addGlowVc, mrx, mry, mrz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                        3.1f, 3.1f, elapsedSec * 0.9f, 1.0f, 0.93f, 0.66f, pA);
            }
            if (u >= 0.540f && u <= 0.950f) {
                float wilsonEnv = smoothstep(0.540f, 0.610f, u) * (1.0f - smoothstep(0.860f, 0.950f, u));
                if (wilsonEnv > 0.02f) {
                    IrisCompat.emitBillboardQuad(smokeVc, mrx - dir.x * curRadius * 0.7f, mry - dir.y * curRadius * 0.7f, mrz - dir.z * curRadius * 0.7f,
                            IRIS_CAM_RIGHT, IRIS_CAM_UP, curRadius * 1.75f, curRadius * 1.45f, elapsedSec * 0.5f,
                            0.88f, 0.91f, 0.96f, Math.max(0.12f, wilsonEnv * 0.48f));
                }
            }
        }

        if (!impactTriggered && preWarn > 0.01f) {
            if (meteorSpanVisible) {
                float headX = (float) (mx - camPos.x);
                float headY = (float) (my - camPos.y);
                float headZ = (float) (mz - camPos.z);
                float tailX = headX - dir.x * 66.0f;
                float tailY = headY - dir.y * 66.0f;
                float tailZ = headZ - dir.z * 66.0f;
                emitIrisBeamQuad(smokeVc, headX, headY, headZ, tailX, tailY, tailZ,
                        2.5f, 0.32f, 0.27f, 0.25f, preWarn * 0.26f);
                emitIrisBeamQuad(addGlowVc, headX, headY, headZ, tailX, tailY, tailZ,
                        1.35f, 1.0f, 0.86f, 0.56f, preWarn * 0.22f);
            }
            float gx = (float) (ex - camPos.x);
            float gy = (float) (ey + 0.38 - camPos.y);
            float gz = (float) (ez - camPos.z);
            float shimmerPulse = 0.88f + 0.12f * Mth.sin(elapsedSec * 4.0f);
            float shimmerRad = Mth.lerp(preWarn, 1.3f, 3.6f);
            IrisCompat.emitBillboardQuad(addGlowVc, gx, gy, gz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                    shimmerRad, shimmerRad * 0.65f, elapsedSec * 0.45f,
                    1.0f, 0.72f, 0.28f, Math.max(0.12f, preWarn * 0.22f * shimmerPulse));
            if (preImpactProx > 0.01f) {
                float rPre = Mth.lerp(preImpactProx, 1.2f, 4.8f);
                IrisCompat.emitBillboardQuad(smokeVc, gx, gy, gz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                        rPre, rPre * 0.65f, elapsedSec * 0.45f, 0.42f, 0.36f, 0.32f, Math.max(0.12f, preImpactProx * 0.36f));
            }
        }

        // Act III: Fiery Pyroclastic Airburst Detonation (Thermal Fireball Core, Jagged Flame Plumes & Rolling Ash Crown)
        if (airburstAge >= 0.0f && airburstAge <= 7.50f) {
            float bx = (float) (airburstX - camPos.x);
            float by = (float) (airburstY - camPos.y);
            float bz = (float) (airburstZ - camPos.z);

            if (airburstAge <= 1.10f) {
                float fp = airburstAge / 1.10f;
                float flashA = smoothstep(0.0f, 0.05f, fp) * (1.0f - smoothstep(0.16f, 1.0f, fp));
                if (flashA > 0.02f) {
                    float fRad = Mth.lerp(easeOutCubic(fp), 10.0f, 34.0f);
                    IrisCompat.emitBillboardQuad(sparkVc, bx, by, bz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                            fRad * 0.85f, fRad * 0.85f, airburstAge * 0.5f, 1.0f, 0.96f, 0.84f, Math.max(0.12f, flashA * 0.92f));
                    IrisCompat.emitBillboardQuad(addGlowVc, bx, by, bz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                            fRad * 1.25f, fRad * 1.25f, -airburstAge * 0.35f, 1.0f, 0.60f, 0.16f, Math.max(0.12f, flashA * 0.82f));
                }
            }

            if (airburstAge <= 1.25f) {
                float jp = airburstAge / 1.25f;
                float jetA = smoothstep(0.0f, 0.05f, jp) * (1.0f - smoothstep(0.22f, 1.0f, jp)) * 0.85f;
                if (jetA > 0.02f) {
                    float safeJA = Math.max(0.12f, jetA);
                    for (int j = 0; j < 8; j++) {
                        float a = j * (Mth.TWO_PI / 8.0f) + (j % 2) * 0.28f;
                        float dist = Mth.lerp(easeOutCubic(jp), 4.0f, 14.0f + (j % 3) * 4.5f);
                        float jx = bx + Mth.cos(a) * dist;
                        float jy = by + Mth.sin(a * 1.7f) * dist * 0.55f;
                        float jz = bz + Mth.sin(a) * dist;
                        IrisCompat.emitBillboardQuad(flameVc, jx, jy, jz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                                5.5f, 5.5f, elapsedSec * 1.8f + j, 1.0f, 0.66f, 0.18f, safeJA);
                    }
                }
            }

            if (airburstAge >= 0.04f && airburstAge <= 7.50f) {
                float ap = airburstAge / 7.50f;
                float ashFade = smoothstep(0.0f, 0.16f, airburstAge) * (1.0f - smoothstep(0.32f, 1.0f, ap));
                if (ashFade > 0.02f) {
                    float safeAshA = Math.max(0.12f, ashFade * 0.78f);
                    float drift = easeOutCubic(ap);
                    float emberHeat = 1.0f - smoothstep(0.05f, 2.40f, airburstAge);
                    for (int p = 0; p < 9; p++) {
                        float ang = p * (Mth.TWO_PI / 9.0f) + 0.35f;
                        float r = p < 2 ? 1.8f : Mth.lerp(drift, 3.5f, 11.5f + (p % 3) * 3.8f);
                        float ox = Mth.cos(ang) * r;
                        float oz = Mth.sin(ang) * r;
                        float oy = Mth.lerp(drift, 0.6f, 7.2f) + ((p % 3) - 1) * 2.2f;
                        float size = Mth.lerp(drift, 5.2f, 11.2f);
                        float cr = Mth.lerp(emberHeat, 0.22f, 0.96f);
                        float cg = Mth.lerp(emberHeat, 0.18f, 0.44f);
                        float cb = Mth.lerp(emberHeat, 0.17f, 0.12f);
                        IrisCompat.emitBillboardQuad(smokeVc, bx + ox, by + oy, bz + oz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                                size, size, elapsedSec * 0.09f + p, cr, cg, cb, safeAshA);
                    }
                }
            }
        }

        // Act IV: Explosion Fireball, Shockwave, Mushroom Smoke Plume, & 64m Light Pillar
        if (impactTriggered && postSec >= 0.0f && postSec <= POST_IMPACT_TAIL_SEC) {
            float ix = (float) (impactX - camPos.x);
            float iy = (float) (impactY + 0.35 - camPos.y);
            float iz = (float) (impactZ - camPos.z);

            if (postSec <= 0.12f) {
                float contactP = postSec / 0.12f;
                float contactA = (1.0f - contactP) * 0.82f;
                if (contactA > 0.02f) {
                    float cRad = Mth.lerp(easeOutCubic(contactP), finalRadius * 2.0f, 14.0f);
                    IrisCompat.emitBillboardQuad(sparkVc, ix, iy + 0.55f, iz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                            cRad, cRad * 0.72f, elapsedSec * 0.4f, 1.0f, 0.96f, 0.84f, Math.max(0.12f, contactA));
                }
            }
            if (postSec <= 0.95f) {
                float fbP = postSec / 0.95f;
                float fbRad = Mth.lerp(easeOutCubic(Mth.clamp(postSec / 0.50f, 0.0f, 1.0f)), finalRadius, 15.0f);
                float fbAlpha = smoothstep(0.0f, 0.04f, postSec) * (1.0f - smoothstep(0.22f, 1.0f, fbP)) * 0.82f;
                if (fbAlpha > 0.02f) {
                    IrisCompat.emitBillboardQuad(addGlowVc, ix, iy + fbRad * 0.18f, iz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                            fbRad * 1.25f, fbRad * 0.62f, elapsedSec * 0.42f,
                            1.0f, Mth.lerp(fbP, 0.96f, 0.48f), Mth.lerp(fbP, 0.84f, 0.14f), Math.max(0.12f, fbAlpha));
                }
            }
            if (postSec <= 2.4f) {
                float sw = postSec / 2.4f;
                float groundRad = Mth.lerp(easeOutCubic(sw), 2.5f, 42.0f);
                float groundA = (1.0f - sw) * 0.92f;
                if (groundA > 0.02f) {
                    float rSafeA = Math.max(0.12f, groundA);
                    float rIn = Math.max(0.5f, groundRad - 2.6f);
                    float rOut = groundRad + 2.6f;
                    final int segs = 36;
                    for (int i = 0; i < segs; i++) {
                        float a0 = (i / (float) segs) * Mth.TWO_PI;
                        float a1 = ((i + 1) / (float) segs) * Mth.TWO_PI;
                        float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
                        float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
                        IrisCompat.emitParticleVertex(addGlowVc, ix + c0 * rIn, iy, iz + s0 * rIn, 0.5f, 0.35f, 1.0f, 0.92f, 0.62f, rSafeA);
                        IrisCompat.emitParticleVertex(addGlowVc, ix + c1 * rIn, iy, iz + s1 * rIn, 0.5f, 0.35f, 1.0f, 0.92f, 0.62f, rSafeA);
                        IrisCompat.emitParticleVertex(addGlowVc, ix + c1 * rOut, iy, iz + s1 * rOut, 0.5f, 0.65f, 1.0f, 0.92f, 0.62f, rSafeA);
                        IrisCompat.emitParticleVertex(addGlowVc, ix + c0 * rOut, iy, iz + s0 * rOut, 0.5f, 0.65f, 1.0f, 0.92f, 0.62f, rSafeA);
                    }
                }
            }
            if (postSec <= 5.6f) {
                float riseEase = easeOutCubic(Mth.clamp(postSec / 5.4f, 0.0f, 1.0f));
                float cloudFade = smoothstep(0.0f, 0.16f, postSec) * (1.0f - smoothstep(3.0f, 5.6f, postSec));
                if (cloudFade > 0.02f) {
                    float a = Math.max(0.12f, cloudFade * 0.78f);
                    float stemY = (float) (impactY + 3.2 + riseEase * 10.5 - camPos.y);
                    float capY = (float) (impactY + 6.2 + riseEase * 18.0 - camPos.y);
                    IrisCompat.emitBillboardQuad(smokeVc, ix, stemY, iz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                            5.2f, 7.0f, postSec * 0.12f, 0.24f, 0.20f, 0.18f, a);
                    IrisCompat.emitBillboardQuad(smokeVc, ix - 3.2f, capY, iz + 2.2f, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                            8.2f, 5.8f, postSec * 0.08f, 0.28f, 0.22f, 0.19f, a);
                    IrisCompat.emitBillboardQuad(smokeVc, ix + 3.2f, capY + 0.8f, iz - 2.2f, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                            8.2f, 5.8f, -postSec * 0.08f, 0.30f, 0.24f, 0.20f, a);
                }
            }
            float pillarProgress = postSec / 4.2f;
            if (pillarProgress < 1.0f) {
                float riseEnv = smoothstep(0.0f, 0.10f, pillarProgress);
                float fadeEnv = 1.0f - smoothstep(0.20f, 1.0f, pillarProgress);
                float pillarAlpha = riseEnv * fadeEnv * 0.48f;
                if (pillarAlpha > 0.02f) {
                    float pillarWidth = Mth.lerp(pillarProgress, 8.5f, 3.0f);
                    float pillarHeight = 52.0f * (0.45f + 0.55f * easeOutCubic(Math.min(1.0f, postSec / 0.70f)));
                    float safeA = Math.max(0.12f, pillarAlpha);
                    VertexConsumer pillarVc = batch.getBuffer(RenderTypes.entityTranslucentEmissive(CosmicTextures.SOFT_GLOW));
                    IrisCompat.emitEntityVertex(pillarVc, ix - pillarWidth, iy - 0.5f, iz, 0.25f, 0.9f, 1.0f, 0.88f, 0.62f, safeA, 0.0f, 0.0f, 1.0f);
                    IrisCompat.emitEntityVertex(pillarVc, ix + pillarWidth, iy - 0.5f, iz, 0.75f, 0.9f, 1.0f, 0.88f, 0.62f, safeA, 0.0f, 0.0f, 1.0f);
                    IrisCompat.emitEntityVertex(pillarVc, ix + pillarWidth, iy + pillarHeight, iz, 0.75f, 0.1f, 1.0f, 0.88f, 0.62f, safeA, 0.0f, 0.0f, 1.0f);
                    IrisCompat.emitEntityVertex(pillarVc, ix - pillarWidth, iy + pillarHeight, iz, 0.25f, 0.1f, 1.0f, 0.88f, 0.62f, safeA, 0.0f, 0.0f, 1.0f);
                    IrisCompat.emitEntityVertex(pillarVc, ix, iy - 0.5f, iz - pillarWidth, 0.25f, 0.9f, 1.0f, 0.88f, 0.62f, safeA, 1.0f, 0.0f, 0.0f);
                    IrisCompat.emitEntityVertex(pillarVc, ix, iy - 0.5f, iz + pillarWidth, 0.75f, 0.9f, 1.0f, 0.88f, 0.62f, safeA, 1.0f, 0.0f, 0.0f);
                    IrisCompat.emitEntityVertex(pillarVc, ix, iy + pillarHeight, iz + pillarWidth, 0.75f, 0.1f, 1.0f, 0.88f, 0.62f, safeA, 1.0f, 0.0f, 0.0f);
                    IrisCompat.emitEntityVertex(pillarVc, ix, iy + pillarHeight, iz - pillarWidth, 0.25f, 0.1f, 1.0f, 0.88f, 0.62f, safeA, 1.0f, 0.0f, 0.0f);
                }
            }
        }

        batch.finishSegment();
    }

    private static float advanceTimelineClock(Minecraft mc) {
        long now = System.nanoTime();
        if (lastFrameNanos == 0L) {
            lastFrameNanos = now;
        }
        float wallDt = mc.isPaused() ? 0.0f : Mth.clamp((now - lastFrameNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastFrameNanos = now;
        float prevElapsed = elapsedSec;

        if (!mc.isPaused() && mc.level != null && !impactTriggered) {
            long gameTime = mc.level.getGameTime();
            if (lastTimelineGameTime == Long.MIN_VALUE) {
                lastTimelineGameTime = gameTime;
                float safeDur = Math.max(8.0f, durationSec);
                prevTickU = elapsedSec / safeDur;
                curTickU = prevTickU;
            } else if (gameTime != lastTimelineGameTime) {
                long ticks = Mth.clamp(gameTime - lastTimelineGameTime, 0L, 4L);
                lastTimelineGameTime = gameTime;
                if (ticks > 0L) {
                    prevTickU = curTickU;
                    float baseStepU = ticks / Math.max(160.0f, durationSec * 20.0f);
                    if (pendingImpactPacket) {
                        // Server has cratered; accelerate smoothly through final altitude to physical contact without mid-air vanish
                        float remaining = Math.max(0.0f, 1.0f - curTickU);
                        float catchupStep = Math.max(baseStepU * 2.8f, remaining * Math.min(0.45f, ticks * 0.14f));
                        curTickU = Math.min(1.0f, curTickU + catchupStep);
                    } else if (curTickU + baseStepU < 0.999f) {
                        curTickU += baseStepU;
                    } else {
                        // Hold right at ground contact until MeteorImpactPayload arrives
                        curTickU = 0.9995f;
                    }
                }
            }
            float tickDelta = Mth.clamp(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false), 0.0f, 1.0f);
            float smoothU = Mth.clamp(Mth.lerp(tickDelta, prevTickU, curTickU), 0.0f, 1.0f);
            float candidateSec = smoothU * durationSec;
            if (candidateSec > elapsedSec) {
                elapsedSec = candidateSec;
            } else if (curTickU >= 0.999f && !pendingImpactPacket) {
                elapsedSec += wallDt;
            }

            if (pendingImpactPacket && (curTickU >= 0.999f || elapsedSec >= durationSec - 0.005f)) {
                pendingImpactPacket = false;
                triggerExplosionSequence(mc, pendingImpactX, pendingImpactY, pendingImpactZ);
            }
        } else if (!mc.isPaused()) {
            elapsedSec += wallDt;
        }

        return Math.max(0.0f, elapsedSec - prevElapsed);
    }

    private static void emitIrisMeteoroidCube(
            VertexConsumer vc,
            Vec3 camPos,
            double wx, double wy, double wz,
            float halfRadius,
            float rotY, float rotX,
            float r, float g, float b, float alpha
    ) {
        if (!Float.isFinite(halfRadius) || halfRadius <= 0.001f) {
            return;
        }
        IRIS_POSE_STACK.pushPose();
        try {
            IRIS_POSE_STACK.translate((float) (wx - camPos.x), (float) (wy - camPos.y), (float) (wz - camPos.z));
            IRIS_POSE_STACK.mulPose(IRIS_ROCK_ROT.identity().rotateY(rotY).rotateX(rotX));
            PoseStack.Pose pose = IRIS_POSE_STACK.last();
            int ri = Mth.clamp(Math.round(r * 255.0f), 0, 255);
            int gi = Mth.clamp(Math.round(g * 255.0f), 0, 255);
            int bi = Mth.clamp(Math.round(b * 255.0f), 0, 255);
            int ai = Mth.clamp(Math.round(alpha * 255.0f), 0, 255);
            float s = halfRadius;
            float[][] faces = {
                    {-s, -s, s, s, -s, s, s, s, s, -s, s, s, 0, 0, 1},
                    {s, -s, -s, -s, -s, -s, -s, s, -s, s, s, -s, 0, 0, -1},
                    {-s, s, s, s, s, s, s, s, -s, -s, s, -s, 0, 1, 0},
                    {-s, -s, -s, s, -s, -s, s, -s, s, -s, -s, s, 0, -1, 0},
                    {s, -s, s, s, -s, -s, s, s, -s, s, s, s, 1, 0, 0},
                    {-s, -s, -s, -s, -s, s, -s, s, s, -s, s, -s, -1, 0, 0}
            };
            for (float[] f : faces) {
                vc.addVertex(pose, f[0], f[1], f[2]).setColor(ri, gi, bi, ai).setUv(0.0f, 0.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, f[12], f[13], f[14]);
                vc.addVertex(pose, f[3], f[4], f[5]).setColor(ri, gi, bi, ai).setUv(1.0f, 0.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, f[12], f[13], f[14]);
                vc.addVertex(pose, f[6], f[7], f[8]).setColor(ri, gi, bi, ai).setUv(1.0f, 1.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, f[12], f[13], f[14]);
                vc.addVertex(pose, f[9], f[10], f[11]).setColor(ri, gi, bi, ai).setUv(0.0f, 1.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, f[12], f[13], f[14]);
            }
        } finally {
            IRIS_POSE_STACK.popPose();
        }
    }

    private static void emitIrisBeamQuad(
            VertexConsumer vc,
            float sx, float sy, float sz,
            float ex, float ey, float ez,
            float halfW,
            float r, float g, float b, float alpha
    ) {
        IRIS_WAKE_RIGHT.set(ex - sx, ey - sy, ez - sz);
        if (IRIS_WAKE_RIGHT.lengthSquared() < 1.0E-4f) {
            return;
        }
        IRIS_WAKE_UP.set((sx + ex) * 0.5f, (sy + ey) * 0.5f, (sz + ez) * 0.5f).cross(IRIS_WAKE_RIGHT);
        if (IRIS_WAKE_UP.lengthSquared() < 1.0E-5f) {
            IRIS_WAKE_UP.set(IRIS_CAM_RIGHT);
        } else {
            IRIS_WAKE_UP.normalize();
        }
        float safeA = Math.max(0.12f, Mth.clamp(alpha, 0.0f, 1.0f));
        float gain = alpha / safeA;
        float rg = r * gain, gg = g * gain, bg = b * gain;
        float ox = IRIS_WAKE_UP.x * halfW;
        float oy = IRIS_WAKE_UP.y * halfW;
        float oz = IRIS_WAKE_UP.z * halfW;
        IrisCompat.emitParticleVertex(vc, sx - ox, sy - oy, sz - oz, 0.25f, 0.9f, rg, gg, bg, safeA);
        IrisCompat.emitParticleVertex(vc, sx + ox, sy + oy, sz + oz, 0.75f, 0.9f, rg, gg, bg, safeA);
        IrisCompat.emitParticleVertex(vc, ex + ox, ey + oy, ez + oz, 0.75f, 0.1f, rg, gg, bg, safeA);
        IrisCompat.emitParticleVertex(vc, ex - ox, ey - oy, ez - oz, 0.25f, 0.1f, rg, gg, bg, safeA);
    }

    private static void emitIrisHelicalWake(
            VertexConsumer smokeVc,
            VertexConsumer flameVc,
            Vec3 camPos,
            double mx, double my, double mz,
            Vector3f dir,
            float curRadius,
            double tailLen,
            float timeSec,
            float wakeIntensity
    ) {
        final int steps = 14;
        for (int i = 1; i <= steps; i++) {
            float k = i / (float) steps;
            double d = k * tailLen;
            double spin = timeSec * 7.5 + i * 0.85;
            double spiralR = curRadius * (0.25 + k * 0.85);
            double wx = mx - dir.x * d + Math.cos(spin) * spiralR * 0.45;
            double wy = my - dir.y * d + k * 2.2;
            double wz = mz - dir.z * d + Math.sin(spin) * spiralR * 0.45;
            float rx = (float) (wx - camPos.x);
            float ry = (float) (wy - camPos.y);
            float rz = (float) (wz - camPos.z);

            float fireRaw = wakeIntensity * (1.0f - k * 0.92f) * 0.78f;
            if (fireRaw > 0.02f) {
                float fa = Math.max(0.12f, fireRaw);
                float gain = fireRaw / fa;
                float size = curRadius * Mth.lerp(k, 0.95f, 0.42f);
                IrisCompat.emitBillboardQuad(flameVc, rx, ry, rz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                        size, size, timeSec * 3.0f + i,
                        1.0f * gain, Mth.lerp(k, 0.84f, 0.42f) * gain, Mth.lerp(k, 0.36f, 0.12f) * gain, fa);
            }
            float smokeRaw = wakeIntensity * (1.0f - k * 0.75f) * 0.56f;
            if (smokeRaw > 0.02f) {
                float sa = Math.max(0.12f, smokeRaw);
                float gain = smokeRaw / sa;
                float sSize = curRadius * Mth.lerp(k, 1.15f, 2.25f);
                IrisCompat.emitBillboardQuad(smokeVc, rx, ry + 0.5f, rz, IRIS_CAM_RIGHT, IRIS_CAM_UP,
                        sSize, sSize, -timeSec * 0.8f + i,
                        0.28f * gain, 0.22f * gain, 0.18f * gain, sa);
            }
        }
    }

    private static CameraRenderState preparedCameraState;
    private static final Matrix4f PREPARED_BASE_VIEW_ROT = new Matrix4f();
    private static Vec3 preparedCamPos;
    private static boolean preparedAny = false;

    private static void renderInternal(RenderTarget mainTarget, CameraRenderState cameraState) {
        if (!prepareEndMain(mainTarget, cameraState)) {
            return;
        }
        try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                () -> "SecretFire Opening Meteor",
                mainTarget,
                true
        )) {
            if (pass != null) {
                drawEndMain(pass);
            }
        }
    }

    public static boolean prepareEndMain(RenderTarget mainTarget, CameraRenderState cameraState) {
        preparedAny = false;
        if (!active || ClientCosmicVisionState.isActive()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mainTarget == null || mainTarget.getColorTextureView() == null || cameraState == null) {
            return false;
        }
        Vec3 camPos = cameraState.pos;
        Matrix4f baseViewRot = cameraState.viewRotationMatrix;
        if (baseViewRot == null || camPos == null) {
            return false;
        }

        float dt = advanceTimelineClock(mc);

        if ((impactTriggered && elapsedSec >= impactTimeSec + POST_IMPACT_TAIL_SEC)
                || elapsedSec >= durationSec + 20.0f) {
            reset();
            return false;
        }

        updateDebrisPhysics(dt);
        ensureGeometryBuilt();

        preparedCameraState = cameraState;
        PREPARED_BASE_VIEW_ROT.set(baseViewRot);
        preparedCamPos = camPos;
        preparedAny = true;
        return true;
    }

    public static void drawEndMain(GfxBridge.GfxPass pass) {
        if (pass == null || !preparedAny || preparedCameraState == null || preparedCamPos == null) {
            return;
        }
        preparedAny = false;
        CameraRenderState cameraState = preparedCameraState;
        Matrix4f baseViewRot = PREPARED_BASE_VIEW_ROT;
        Vec3 camPos = preparedCamPos;

        float u = Mth.clamp(elapsedSec / durationSec, 0.0f, 1.0f);
        float shrinkPhase = computeShrinkPhase(elapsedSec);
        float curRadius = computeCurrentRadius(u, shrinkPhase);
        float atmoIgnite = smoothstep(0.06f, 0.34f, u);

        float preBurstStress = (!impactTriggered && u >= 0.360f && u < 0.488f) ? smoothstep(0.360f, 0.488f, u) : 0.0f;
        float airburstAge = (interventionTriggered && airburstTimeSec >= 0.0f) ? Math.max(0.0f, elapsedSec - airburstTimeSec) : -1.0f;

        // Smooth continuous ambient tremor floor rising through Max-Q & airburst shock into crater touchdown
        float preWarn = computePreImpactWarning();
        float preImpactProx = (!impactTriggered) ? smoothstep(0.986f, 0.999f, u) : 0.0f;
        float ambientFloor = 0.0f;
        if (!impactTriggered) {
            if (u < 0.488f) {
                ambientFloor = smoothstep(0.14f, 0.488f, u) * 0.26f;
            } else if (u < 0.600f) {
                ambientFloor = Mth.lerp(smoothstep(0.488f, 0.600f, u), 0.30f, 0.14f);
            } else {
                ambientFloor = 0.14f + smoothstep(0.600f, 0.905f, u) * 0.14f + preImpactProx * 0.24f;
            }
        }
        ClientScreenShake.setAmbientTraumaFloor(ambientFloor);

        // Max-Q aerodynamic turbulence vibration building right through airburst shell shatter (0.360 .. 0.600)
        float shudderWindow = smoothstep(durationSec * 0.360f, durationSec * 0.488f, elapsedSec)
                * (1.0f - smoothstep(durationSec * 0.505f, durationSec * 0.600f, elapsedSec));
        float strikePulse = getCosmicTouchFlashPulse();
        double shudderX = shudderWindow * Mth.sin(elapsedSec * 33.0f) * 0.28;
        double shudderY = shudderWindow * Mth.cos(elapsedSec * 29.0f) * 0.22 - strikePulse * 0.42;
        double shudderZ = shudderWindow * Mth.sin(elapsedSec * 24.0f) * 0.28;

        double[] basePos = computeInterpolatedMeteorCoords(Minecraft.getInstance(), u);
        double baseMx = basePos[0];
        double baseMy = basePos[1];
        double baseMz = basePos[2];

        double mx = baseMx + shudderX;
        double my = baseMy + shudderY;
        double mz = baseMz + shudderZ;

        float dx = (float) (mx - camPos.x);
        float dy = (float) (my - camPos.y);
        float dz = (float) (mz - camPos.z);

        // Core materializes smoothly from inside luminous starlight & fiery coma (u = 0.035..0.220, zero dark-rock pop-in)
        float meteorAlpha = !impactTriggered ? smoothstep(0.0f, 0.06f, u) : 0.0f;
        float rockMaterializeAlpha = !impactTriggered ? smoothstep(0.035f, 0.220f, u) : 0.0f;

        Vector3f dir = new Vector3f((float) (ex - sx), (float) (ey - sy), (float) (ez - sz));
        if (dir.lengthSquared() > 1.0E-4f) {
            dir.normalize();
        } else {
            dir.set(0.0f, -1.0f, 0.0f);
        }
        Vector3f viewTravelDir = baseViewRot.transformDirection(dir, new Vector3f()).normalize();

        double maxWakeLen = (curRadius * 6.2 + 24.0 * (1.0 - shrinkPhase)) * Math.max(0.25f, atmoIgnite) + 12.0;
        boolean meteorSpanVisible = IrisCompat.isSpanVisible(
                cameraState,
                mx, my, mz,
                mx - dir.x * maxWakeLen, my - dir.y * maxWakeLen, mz - dir.z * maxWakeLen,
                Math.max(curRadius * 3.0, 18.0)
        );

        pass.bindDefaultUniforms();

            // PASS 1: 3D Iron-Silicate Meteoroid seamlessly emerging from starlight & coma haze + Airburst Boulders
            boolean drawMainMeteor = (!impactTriggered && rockMaterializeAlpha > 0.01f && meteorSpanVisible);
            boolean drawAnySolid = drawMainMeteor || !DEBRIS_CHUNKS.isEmpty();
            if (drawAnySolid) {
                pass.setPipeline(METEOR_SOLID_PIPELINE.select());

                if (drawMainMeteor && mainAsteroidMesh != null) {
                    float squashY = 1.0f - 0.08f * strikePulse;
                    float stretchXZ = 1.0f + 0.04f * strikePulse;
                    float axialSpin = 0.42f + 1.65f * u + 1.45f * shrinkPhase;
                    Matrix4f meteorMv = new Matrix4f(baseViewRot)
                            .translate(dx, dy, dz)
                            .rotateY(elapsedSec * axialSpin)
                            .rotateX(elapsedSec * (0.24f + 0.45f * u))
                            .rotateZ(elapsedSec * 0.18f)
                            .scale(curRadius * stretchXZ, curRadius * squashY, curRadius * stretchXZ);
                    Matrix4f meteorParams = new Matrix4f();
                    meteorParams.m00(elapsedSec);
                    meteorParams.m01(Math.max(shrinkPhase, preBurstStress * 0.65f));
                    meteorParams.m02(strikePulse * 0.48f + preBurstStress * 0.38f);
                    meteorParams.m03(atmoIgnite);

                    pass.setDynamicTransforms(
                            meteorMv,
                            new Vector4f(1.0f, 1.0f, 1.0f, rockMaterializeAlpha),
                            viewTravelDir,
                            meteorParams
                    );
                    pass.setVertexBuffer(0, mainAsteroidMesh.buffer());
                    pass.setQuadIndexBuffer(mainAsteroidMesh.indexCount());
                    pass.drawIndexed(mainAsteroidMesh.indexCount(), 1, 0, 0, 0);
                }

                // Draw all active shattering 3D rock chunks & post-impact crater ejecta blocks
                for (DebrisChunk chunk : DEBRIS_CHUNKS) {
                    float life = chunk.ageSec / chunk.maxAgeSec;
                    if (life >= 1.0f) {
                        continue;
                    }
                    float chunkScale = chunk.radius * (1.0f - 0.60f * easeInOutCubic(life));
                    if (chunkScale <= 0.04f) {
                        continue;
                    }
                    float cx = (float) (chunk.x - camPos.x);
                    float cy = (float) (chunk.y - camPos.y);
                    float cz = (float) (chunk.z - camPos.z);

                    Matrix4f chunkMv = new Matrix4f(baseViewRot)
                            .translate(cx, cy, cz)
                            .rotateX(chunk.rx)
                            .rotateY(chunk.ry)
                            .rotateZ(chunk.rz)
                            .scale(chunkScale);
                    Matrix4f chunkParams = new Matrix4f();
                    chunkParams.m00(elapsedSec);
                    chunkParams.m01(0.35f * (1.0f - life));
                    chunkParams.m02(0.75f * (1.0f - life * 0.7f));
                    chunkParams.m03(1.0f);

                    pass.setDynamicTransforms(
                            chunkMv,
                            new Vector4f(1.0f, 1.0f, 1.0f, 1.0f),
                            viewTravelDir,
                            chunkParams
                    );
                    VoxelMesh mesh = DEBRIS_MESHES[chunk.variant];
                    pass.setVertexBuffer(0, mesh.buffer());
                    pass.setQuadIndexBuffer(mesh.indexCount());
                    pass.drawIndexed(mesh.indexCount(), 1, 0, 0, 0);
                }
            }

            float crustStrip = smoothstep(durationSec * 0.488f, durationSec * 0.548f, elapsedSec);
            float finalPlunge = smoothstep(durationSec * 0.620f, durationSec * 0.900f, elapsedSec);
            float wakeIntensity = Mth.clamp(meteorAlpha * atmoIgnite * (0.94f - 0.18f * crustStrip + 0.24f * finalPlunge), 0.0f, 1.0f);
            float postSecGlobal = impactTriggered ? Math.max(0.0f, elapsedSec - impactTimeSec) : -1.0f;
            Matrix4f alignWithDir = basisAlongUp(dir);

            // PASS 2.5 (BlendFunction.TRANSLUCENT): Ablation Smoke Wake, Airburst Prandtl-Glauert Vapor Cone & Ash Crown,
            // Condensed Core Wilson Vapor Condensation Collar, Subtle Final Dust Swirl, Ground Surge Rings, & Volcanic Plume
            boolean drawAshTrail = (!impactTriggered && meteorAlpha > 0.01f && wakeIntensity > 0.005f && meteorSpanVisible);
            boolean drawAirburstVapor = (airburstAge >= 0.0f && airburstAge <= 1.65f && bowShockConeBuffer != null);
            boolean drawAirburstCloud = (airburstAge >= 0.05f && airburstAge <= 7.50f && unitQuadBuffer != null);
            boolean drawWilsonCollar = (!impactTriggered && meteorAlpha > 0.01f && u >= 0.540f && u <= 0.950f && bowShockConeBuffer != null);
            boolean drawApproachSmokeTrail = (!impactTriggered && preWarn > 0.01f && meteorSpanVisible && verticalRibbonBuffer != null);
            boolean drawPreImpactDust = (!impactTriggered && preImpactProx > 0.01f && dustShockWallBuffer != null);
            boolean drawPyroclastic = (impactTriggered && postSecGlobal >= 0.0f && postSecGlobal <= POST_IMPACT_TAIL_SEC);
            if (drawAshTrail || drawApproachSmokeTrail || drawAirburstVapor || drawAirburstCloud || drawWilsonCollar || drawPreImpactDust || drawPyroclastic) {
                pass.setPipeline(DUST_SMOKE_PIPELINE.select());

                if (drawAshTrail) {
                    double ashTailLen = (curRadius * 6.2 + 24.0 * (1.0 - shrinkPhase)) * atmoIgnite;
                    drawHelicalWakeRibbons(pass, baseViewRot, camPos, mx, my, mz, dir,
                            curRadius, ashTailLen, elapsedSec,
                            5, 5.0f, 1.0f, 0.48f,
                            new Vector4f(1.0f, 1.0f, 1.0f, wakeIntensity * 0.72f));
                }

                if (drawApproachSmokeTrail) {
                    Matrix4f trailAlign = basisAlongUp(new Vector3f(dir).negate());
                    for (int vane = 0; vane < 2; vane++) {
                        Matrix4f trailMv = new Matrix4f(baseViewRot)
                                .translate(dx, dy, dz)
                                .mul(trailAlign)
                                .rotateY(vane * Mth.HALF_PI + 0.35f)
                                .scale(4.6f, 66.0f, 1.0f);
                        drawProceduralBuffer(pass, verticalRibbonBuffer, 6, trailMv,
                                5.0f, 1.0f, 0.22f,
                                new Vector4f(1.0f, 1.0f, 1.0f, preWarn * 0.28f));
                    }
                }

                // Brief inner pressure cone hugging the shatter fireball (no oversized glass dome)
                if (drawAirburstVapor && airburstAge <= 0.72f) {
                    float vp = airburstAge / 0.72f;
                    float vaporRad = Mth.lerp(easeOutCubic(vp), 4.5f, 17.0f);
                    float vaporAlpha = smoothstep(0.0f, 0.08f, vp) * (1.0f - smoothstep(0.24f, 1.0f, vp)) * 0.34f;
                    if (vaporAlpha > 0.008f) {
                        Matrix4f airVaporMv = new Matrix4f(baseViewRot)
                                .translate((float) (airburstX - camPos.x), (float) (airburstY - camPos.y), (float) (airburstZ - camPos.z))
                                .mul(alignWithDir)
                                .rotateY(elapsedSec * 0.45f)
                                .scale(vaporRad, vaporRad * 0.72f, vaporRad);
                        drawProceduralBuffer(pass, bowShockConeBuffer, CONE_INDEX_COUNT, airVaporMv,
                                5.0f, -1.0f, vp,
                                new Vector4f(0.96f, 0.88f, 0.76f, vaporAlpha));
                    }
                }

                // Supersonic White Wilson Vapor Condensation Shrouds + Pulsing Mach Rings on plunging core
                if (drawWilsonCollar) {
                    float wilsonEnv = smoothstep(0.540f, 0.610f, u) * (1.0f - smoothstep(0.860f, 0.950f, u));
                    if (wilsonEnv > 0.01f) {
                        Matrix4f wilsonMv = new Matrix4f(baseViewRot)
                                .translate(dx - dir.x * curRadius * 0.25f, dy - dir.y * curRadius * 0.25f, dz - dir.z * curRadius * 0.25f)
                                .mul(alignWithDir)
                                .rotateY(-elapsedSec * 0.75f)
                                .scale(curRadius * 1.75f, curRadius * 1.38f, curRadius * 1.75f);
                        drawProceduralBuffer(pass, bowShockConeBuffer, CONE_INDEX_COUNT, wilsonMv,
                                5.0f, -1.0f, 0.0f,
                                new Vector4f(0.94f, 0.96f, 1.0f, wilsonEnv * 0.62f));

                        for (int m = 0; m < 2; m++) {
                            float machCycle = ((elapsedSec * 2.4f) + m * 0.5f) % 1.0f;
                            float machBack = curRadius * (0.4f + machCycle * 3.8f);
                            float machScale = curRadius * (1.25f + machCycle * 1.35f);
                            float machAlpha = wilsonEnv * (1.0f - machCycle) * 0.42f;
                            Matrix4f machMv = new Matrix4f(baseViewRot)
                                    .translate(dx - dir.x * machBack, dy - dir.y * machBack, dz - dir.z * machBack)
                                    .mul(alignWithDir)
                                    .rotateY(elapsedSec * 1.1f)
                                    .scale(machScale, machScale * 0.65f, machScale);
                            drawProceduralBuffer(pass, bowShockConeBuffer, CONE_INDEX_COUNT, machMv,
                                    5.0f, -1.0f, machCycle * 0.6f,
                                    new Vector4f(0.76f, 0.90f, 1.0f, machAlpha));
                        }
                    }
                }

                // Asymmetric Pyroclastic Fiery Fireball & Rolling Ash Plume Crown lingering as core plunges below
                if (drawAirburstCloud) {
                    float ap = airburstAge / 7.50f;
                    float ashFade = smoothstep(0.02f, 0.14f, airburstAge) * (1.0f - smoothstep(0.38f, 1.0f, ap));
                    if (ashFade > 0.008f) {
                        float spread = easeOutCubic(ap);
                        float emberHeat = 1.0f - smoothstep(0.05f, 2.80f, airburstAge);
                        MUSHROOM_PUFFS.clear();
                        for (int p = 0; p < 10; p++) {
                            float ang = p * (Mth.TWO_PI / 10.0f) + airburstAge * 0.04f + (p % 3) * 0.31f;
                            float radial = p < 2 ? (1.2f * (p + 1)) : Mth.lerp(spread, 2.6f, 12.5f + (p % 3) * 4.2f);
                            double px = airburstX + (p == 0 ? 0.0 : Math.cos(ang) * radial);
                            double pz = airburstZ + (p == 0 ? 0.0 : Math.sin(ang) * radial);
                            double py = airburstY + Mth.lerp(spread, 0.4f, 7.8f) + ((p % 3) - 1) * 2.4f;
                            float puffHeat = p < 3 ? Math.max(0.28f, emberHeat * 0.92f) : emberHeat * 0.74f;
                            MUSHROOM_PUFFS.add(new SmokePuff(
                                    px, py, pz, Mth.lerp(spread, 4.8f, 10.8f + (p % 2) * 2.4f),
                                    p * 1.15f + airburstAge * 0.06f, puffHeat, (p + 1) / 10.0f,
                                    ashFade * (p < 3 ? 0.86f : 0.76f), camPos.distanceToSqr(px, py, pz)));
                        }
                        MUSHROOM_PUFFS.sort((a, b) -> Double.compare(b.distSq(), a.distSq()));
                        for (SmokePuff puff : MUSHROOM_PUFFS) {
                            drawBillboardFx(pass, baseViewRot, camPos, puff.x(), puff.y(), puff.z(),
                                    puff.rad(), puff.roll(), 10.0f, puff.heat(), puff.seed(),
                                    new Vector4f(1.0f, 1.0f, 1.0f, puff.alpha()));
                        }
                    }
                }

                // Subtle last-second ground wind dust swirl strictly within <0.6s of touchdown (never 3s early!)
                if (drawPreImpactDust) {
                    float gxOff = (float) (ex - camPos.x);
                    float gyOff = (float) (ey - 0.15 - camPos.y);
                    float gzOff = (float) (ez - camPos.z);
                    float preRad = Mth.lerp(easeOutCubic(preImpactProx), 1.2f, 5.5f);
                    float preAlpha = preImpactProx * 0.36f;
                    Matrix4f preWallMv = new Matrix4f(baseViewRot)
                            .translate(gxOff, gyOff, gzOff)
                            .rotateY(elapsedSec * 0.35f)
                            .scale(preRad, 0.30f + 0.35f * preImpactProx, preRad);
                    drawProceduralBuffer(pass, dustShockWallBuffer, WALL_INDEX_COUNT, preWallMv,
                            5.0f, 0.0f, 0.12f * preImpactProx,
                            new Vector4f(1.0f, 1.0f, 1.0f, preAlpha));
                }

                // Ground Surge Mist & 8-Puff Volcanic Pyroclastic Smoke Plume
                if (drawPyroclastic) {
                    float ixOff = (float) (impactX - camPos.x);
                    float iyOff = (float) (impactY - 0.25 - camPos.y);
                    float izOff = (float) (impactZ - camPos.z);

                    // 1. Wide Rolling Ash & Dust Ground Surge Ring (0 .. 3.0s, r up to 36)
                    if (postSecGlobal <= 3.0f) {
                        float sw = Mth.clamp(postSecGlobal / 3.0f, 0.0f, 1.0f);
                        float rad = Mth.lerp(easeOutCubic(sw), 2.4f, 36.0f);
                        float alpha = smoothstep(0.0f, 0.08f, sw) * (1.0f - smoothstep(0.30f, 1.0f, sw)) * 0.68f;
                        if (alpha > 0.008f) {
                            Matrix4f wallMv = new Matrix4f(baseViewRot)
                                    .translate(ixOff, iyOff, izOff)
                                    .rotateY(elapsedSec * 0.16f)
                                    .scale(rad, 1.35f, rad);
                            drawProceduralBuffer(pass, dustShockWallBuffer, WALL_INDEX_COUNT, wallMv,
                                    5.0f, 0.0f, sw,
                                    new Vector4f(1.0f, 1.0f, 1.0f, alpha));
                        }
                    }

                    // 2. Rich 8-Puff Volcanic Pyroclastic Plume (3 base + 2 stem + 3 anvil cap, <= 5.6s)
                    if (postSecGlobal <= 5.6f && unitQuadBuffer != null) {
                        float riseEase = easeOutCubic(Mth.clamp(postSecGlobal / 5.4f, 0.0f, 1.0f));
                        float surgeEase = easeOutCubic(Mth.clamp(postSecGlobal / 4.4f, 0.0f, 1.0f));
                        float fireCooling = 1.0f - smoothstep(0.4f, 4.0f, postSecGlobal);
                        float cloudFade = smoothstep(0.0f, 0.16f, postSecGlobal)
                                * (1.0f - smoothstep(3.0f, 5.6f, postSecGlobal));

                        if (cloudFade > 0.008f) {
                            double capBaseY = impactY + 5.2 + riseEase * 18.0;
                            MUSHROOM_PUFFS.clear();

                            for (int p = 0; p < 3; p++) {
                                float ang = p * (Mth.TWO_PI / 3.0f) + 0.45f + postSecGlobal * 0.05f;
                                float radial = Mth.lerp(surgeEase, 2.2f, 9.2f);
                                double px = impactX + Math.cos(ang) * radial;
                                double pz = impactZ + Math.sin(ang) * radial;
                                double py = impactY + 1.5 + surgeEase * 2.2;
                                MUSHROOM_PUFFS.add(new SmokePuff(
                                        px, py, pz, Mth.lerp(surgeEase, 3.2f, 5.2f),
                                        p * 1.1f + postSecGlobal * 0.06f, fireCooling * 0.46f, (p + 1) / 8.0f,
                                        cloudFade * 0.72f, camPos.distanceToSqr(px, py, pz)));
                            }

                            for (int s = 0; s < 2; s++) {
                                double stemY = impactY + 3.2 + riseEase * (6.2 + s * 4.5);
                                MUSHROOM_PUFFS.add(new SmokePuff(
                                        impactX + (s == 0 ? 0.5 : -0.5), stemY, impactZ + (s == 0 ? -0.4 : 0.4),
                                        4.2f * (0.65f + 0.45f * riseEase),
                                        (s == 0 ? -1.0f : 1.0f) * postSecGlobal * 0.08f, fireCooling * 0.60f, (4 + s) / 8.0f,
                                        cloudFade * 0.80f, camPos.distanceToSqr(impactX, stemY, impactZ)));
                            }

                            for (int p = 0; p < 3; p++) {
                                float ang = p * (Mth.TWO_PI / 3.0f) - 0.35f + postSecGlobal * 0.04f;
                                float capR = Mth.lerp(surgeEase, 1.8f, 6.4f);
                                double px = impactX + Math.cos(ang) * capR;
                                double pz = impactZ + Math.sin(ang) * capR;
                                double py = capBaseY + (p == 0 ? 1.4 : (p == 1 ? -0.4 : 0.5));
                                MUSHROOM_PUFFS.add(new SmokePuff(
                                        px, py, pz, Mth.lerp(surgeEase, 4.0f, 6.8f),
                                        p * 0.9f + postSecGlobal * 0.05f, fireCooling * 0.65f, (6 + p) / 8.0f,
                                        cloudFade * 0.82f, camPos.distanceToSqr(px, py, pz)));
                            }

                            MUSHROOM_PUFFS.sort((a, b) -> Double.compare(b.distSq(), a.distSq()));
                            for (SmokePuff puff : MUSHROOM_PUFFS) {
                                drawBillboardFx(pass, baseViewRot, camPos, puff.x(), puff.y(), puff.z(),
                                        puff.rad(), puff.roll(), 10.0f, puff.heat(), puff.seed(),
                                        new Vector4f(1.0f, 1.0f, 1.0f, puff.alpha()));
                            }
                        }
                    }
                }
            }

            // PASS 3 (BlendFunction.ADDITIVE): Blazing Fireball Core, Bow-Shock, Fiery Ablation Wake,
            // Stratospheric Airburst Supernova Flash, Turbulent Supersonic Shockwave Shell, Mach Blast Rings, & Impact Climax
            pass.setPipeline(PROCEDURAL_FX_PIPELINE.select());

            // 4A. Cold Distant Starlight Glint & Early Sky Fracture Ribbon (u = 0.00 .. 0.36)
            if (!impactTriggered && u < 0.36f) {
                float gleamEnv = smoothstep(0.0f, 0.05f, u) * (1.0f - smoothstep(0.18f, 0.36f, u));
                if (gleamEnv > 0.005f) {
                    float warmShift = smoothstep(0.05f, 0.24f, u);
                    float auraRad = Mth.lerp(easeOutCubic(u / 0.36f), 1.45f, curRadius * 1.95f + 3.2f);
                    drawBillboardFx(pass, baseViewRot, camPos, mx, my, mz,
                            auraRad, elapsedSec * 0.14f,
                            1.0f, 0.20f + warmShift * 0.80f, -1.0f,
                            new Vector4f(
                                    Mth.lerp(warmShift, 0.72f, 1.00f),
                                    Mth.lerp(warmShift, 0.90f, 0.82f),
                                    Mth.lerp(warmShift, 1.00f, 0.42f),
                                    gleamEnv * 0.95f
                            ));
                }
            }
            if (!impactTriggered && u >= 0.05f && u < 0.98f && verticalRibbonBuffer != null && meteorSpanVisible) {
                float skyEntryEnv = smoothstep(0.05f, 0.16f, u) * (1.0f - smoothstep(0.86f, 0.98f, u));
                if (skyEntryEnv > 0.01f) {
                    Matrix4f skyWakeAlign = basisAlongUp(new Vector3f(dir).negate());
                    float wakeLen = Mth.lerp(smoothstep(0.05f, 0.48f, u), 55.0f, 138.0f);
                    for (int vane = 0; vane < 2; vane++) {
                        Matrix4f skyWakeMv = new Matrix4f(baseViewRot)
                                .translate(dx, dy, dz)
                                .mul(skyWakeAlign)
                                .rotateY(vane * Mth.HALF_PI + 0.35f)
                                .scale(4.6f, wakeLen, 1.0f);
                        drawProceduralBuffer(pass, verticalRibbonBuffer, 6, skyWakeMv,
                                1.0f, 0.65f, 1.0f,
                                new Vector4f(Mth.lerp(atmoIgnite, 0.56f, 1.0f), Mth.lerp(atmoIgnite, 0.84f, 0.72f), Mth.lerp(atmoIgnite, 1.0f, 0.34f), skyEntryEnv * 0.52f));
                    }
                }
            }

            // 4B. Enveloping Fiery Coma Sphere, Windward Bow-Shock Crescent, Fiery Ablation Ribbons & Condensed-Core Corona
            if (!impactTriggered && meteorAlpha > 0.01f) {
                float comaEnv = Mth.clamp(meteorAlpha * (0.28f + 0.72f * atmoIgnite), 0.0f, 1.0f);
                float comaRad = Math.max(curRadius * 1.65f + 0.45f, 0.75f) + 1.8f * atmoIgnite + 2.2f * preBurstStress;
                drawBillboardFx(pass, baseViewRot, camPos, mx, my, mz,
                        comaRad, elapsedSec * 0.85f,
                        1.0f, Mth.clamp(0.18f + 0.82f * atmoIgnite, 0.0f, 1.0f), 0.0f,
                        new Vector4f(
                                Mth.lerp(atmoIgnite, 0.96f, 1.00f),
                                Mth.lerp(atmoIgnite, 0.88f, 0.62f),
                                Mth.lerp(atmoIgnite, 0.72f, 0.20f),
                                comaEnv * 0.62f
                        ));
                if (wakeIntensity > 0.005f) {
                    Matrix4f innerCrescentMv = new Matrix4f(baseViewRot)
                            .translate(dx, dy, dz)
                            .mul(alignWithDir)
                            .rotateY(elapsedSec * 1.3f)
                            .scale(curRadius * 1.06f, curRadius * 1.04f, curRadius * 1.06f);
                    drawProceduralBuffer(pass, bowShockConeBuffer, CONE_INDEX_COUNT, innerCrescentMv,
                            0.0f, shrinkPhase, 0.0f,
                            new Vector4f(1.0f, 0.92f, 0.72f, wakeIntensity * 0.56f));

                    Matrix4f outerCrescentMv = new Matrix4f(baseViewRot)
                            .translate(dx, dy, dz)
                            .mul(alignWithDir)
                            .rotateY(-elapsedSec * 0.9f)
                            .scale(curRadius * 1.13f, curRadius * 1.08f, curRadius * 1.13f);
                    drawProceduralBuffer(pass, bowShockConeBuffer, CONE_INDEX_COUNT, outerCrescentMv,
                            0.0f, shrinkPhase * 0.6f, 0.0f,
                            new Vector4f(1.0f, 0.56f, 0.18f, wakeIntensity * 0.34f));

                    double tailLength = (curRadius * 5.6 + 21.0 * (1.0 - shrinkPhase)) * atmoIgnite;
                    drawHelicalWakeRibbons(pass, baseViewRot, camPos, mx, my, mz, dir,
                            curRadius, tailLength, elapsedSec + 0.4f,
                            5, 4.0f, 0.0f, 0.0f,
                            new Vector4f(1.0f, 0.62f, 0.16f, wakeIntensity * 0.64f));
                }

                // Intense incandescent halo around the condensed 2.25-block core plunging at hypersonic velocity
                if (u >= 0.488f || preBurstStress > 0.01f) {
                    float coreIntensity = u >= 0.488f ? (0.45f + 0.45f * finalPlunge) : preBurstStress * 0.42f;
                    drawBillboardFx(pass, baseViewRot, camPos, mx, my, mz,
                            (3.2f + 1.4f * finalPlunge + 1.8f * preBurstStress) * meteorAlpha, elapsedSec * 0.9f,
                            1.0f, 1.0f, 0.0f,
                            new Vector4f(1.0f, 0.90f, 0.58f, meteorAlpha * coreIntensity));
                }
            }

            // 4C. Act III Fiery Stratospheric Airburst Detonation FX (u >= 0.488):
            // Blazing Plasma Fireball Flash + Asymmetric Shattering Flame Plumes + Glowing Shattered Boulders (Zero Smooth Soap-Bubble)
            if (airburstAge >= 0.0f && airburstAge <= 1.85f) {
                float bxOff = (float) (airburstX - camPos.x);
                float byOff = (float) (airburstY - camPos.y);
                float bzOff = (float) (airburstZ - camPos.z);

                if (airburstAge <= 1.15f && unitQuadBuffer != null) {
                    float flashP = airburstAge / 1.15f;
                    float flashScale = Mth.lerp(easeOutCubic(flashP), 11.0f, 36.0f);
                    float flashAlpha = smoothstep(0.0f, 0.04f, flashP) * (1.0f - smoothstep(0.16f, 1.0f, flashP)) * 0.94f;
                    if (flashAlpha > 0.008f) {
                        drawBillboardFx(pass, baseViewRot, camPos, airburstX, airburstY, airburstZ,
                                flashScale, airburstAge * 0.35f,
                                8.0f, flashP, 1.0f - flashP * 0.45f,
                                new Vector4f(1.0f, 0.88f, 0.64f, flashAlpha));
                    }
                }

                // Asymmetric jagged fiery plasma plumes & shatter jets blasting outward with burning boulders
                if (airburstAge <= 1.25f && helicalWakeBuffer != null) {
                    float jetP = airburstAge / 1.25f;
                    float jetAlpha = smoothstep(0.0f, 0.04f, jetP) * (1.0f - smoothstep(0.22f, 1.0f, jetP)) * 0.88f;
                    Vector3f refAx = Math.abs(dir.y) > 0.90f ? new Vector3f(1.0f, 0.0f, 0.0f) : new Vector3f(0.0f, 1.0f, 0.0f);
                    Vector3f pu = new Vector3f(dir).cross(refAx).normalize();
                    Vector3f pv = new Vector3f(dir).cross(pu).normalize();
                    for (int j = 0; j < 10; j++) {
                        float a = j * (Mth.TWO_PI / 10.0f) + (j % 3) * 0.24f;
                        float forwardSkew = -0.15f + (j % 4) * 0.32f;
                        double jetLen = Mth.lerp(easeOutCubic(jetP), 5.0, 18.0 + (j % 3) * 7.5);
                        float jetThick = 1.45f + (j % 3) * 0.55f;
                        Vector3f jDir = new Vector3f(
                                pu.x * Mth.cos(a) + pv.x * Mth.sin(a) + dir.x * forwardSkew,
                                pu.y * Mth.cos(a) + pv.y * Mth.sin(a) + dir.y * forwardSkew,
                                pu.z * Mth.cos(a) + pv.z * Mth.sin(a) + dir.z * forwardSkew
                        ).normalize();
                        Matrix4f jAlign = basisAlongUp(jDir);
                        Matrix4f jetMv = new Matrix4f(baseViewRot)
                                .translate(bxOff, byOff, bzOff)
                                .mul(jAlign)
                                .scale(jetThick, (float) jetLen, jetThick);
                        drawProceduralBuffer(pass, helicalWakeBuffer, WAKE_INDEX_COUNT, jetMv,
                                4.0f, 0.0f, 0.0f,
                                new Vector4f(1.0f, j % 2 == 0 ? 0.72f : 0.48f, 0.16f, jetAlpha));
                    }
                }
            }

            // Blazing molten glow envelopes around airborne fractured boulders during shatter flight
            if (!impactTriggered && !DEBRIS_CHUNKS.isEmpty() && unitQuadBuffer != null) {
                for (DebrisChunk chunk : DEBRIS_CHUNKS) {
                    if (chunk.ageSec < 1.65f && chunk.radius >= 0.65f) {
                        float glowA = (1.0f - smoothstep(0.55f, 1.65f, chunk.ageSec)) * 0.52f;
                        if (glowA > 0.02f) {
                            drawBillboardFx(pass, baseViewRot, camPos, chunk.x, chunk.y, chunk.z,
                                    chunk.radius * 2.1f, chunk.ry,
                                    1.0f, 0.75f, 0.0f,
                                    new Vector4f(1.0f, 0.58f, 0.14f, glowA));
                        }
                    }
                }
            }

            // 2-4 sn on uyari gokyuzu parlak izi + carpma noktasina yakin hafif isi pariltisi
            if (!impactTriggered && preWarn > 0.01f) {
                if (meteorSpanVisible && verticalRibbonBuffer != null) {
                    Matrix4f glowTrailAlign = basisAlongUp(new Vector3f(dir).negate());
                    for (int vane = 0; vane < 2; vane++) {
                        Matrix4f glowTrailMv = new Matrix4f(baseViewRot)
                                .translate(dx, dy, dz)
                                .mul(glowTrailAlign)
                                .rotateY(vane * Mth.HALF_PI + 0.35f)
                                .scale(2.4f, 64.0f, 1.0f);
                        drawProceduralBuffer(pass, verticalRibbonBuffer, 6, glowTrailMv,
                                1.0f, 0.5f, 1.0f,
                                new Vector4f(1.0f, 0.86f, 0.54f, preWarn * 0.22f));
                    }
                }
                float shimmerPulse = 0.88f + 0.12f * Mth.sin(elapsedSec * 4.0f);
                float shimmerAlpha = Math.max(preWarn * 0.22f * shimmerPulse, preImpactProx * 0.32f);
                float shimmerRad = Mth.lerp(Math.max(preWarn * 0.65f, preImpactProx), 1.4f, 4.4f);
                drawBillboardFx(pass, baseViewRot, camPos, ex, ey + 0.38, ez,
                        shimmerRad, elapsedSec * 0.55f,
                        1.0f, 0.85f, 0.0f,
                        new Vector4f(1.0f, 0.70f, 0.26f, shimmerAlpha));
            }

            // 4D. Act IV Ground Impact Climax (synced to MeteorImpactPayload):
            // Contact Flash -> Compressed Violent Blast Crown -> 6 Radial Terrain Jets -> Ground Shockwave -> Diffused Heat Pillar
            if (impactTriggered && postSecGlobal >= 0.0f) {
                float postSec = postSecGlobal;
                float ixOff = (float) (impactX - camPos.x);
                float iyOff = (float) (impactY + 0.35 - camPos.y);
                float izOff = (float) (impactZ - camPos.z);

                // 1-2 tick kisa ilk temas isik parlamasi (0.0 .. 0.10s, Iris bloom guvenli)
                if (postSec <= 0.10f) {
                    float flashP = postSec / 0.10f;
                    float contactA = (1.0f - flashP) * 0.82f;
                    float contactScale = Mth.lerp(easeOutCubic(flashP), finalRadius * 2.0f, 15.0f);
                    drawBillboardFx(pass, baseViewRot, camPos, impactX, impactY + 0.65, impactZ,
                            contactScale, elapsedSec * 0.4f,
                            8.0f, flashP, 1.0f,
                            new Vector4f(1.0f, 0.96f, 0.84f, contactA));
                }

                // Seamless ground-contact supernova corona bridging core dive into blast eruption (0.0 .. 0.45s)
                if (postSec <= 0.45f) {
                    float flashEnv = 1.0f - smoothstep(0.0f, 0.45f, postSec);
                    float flashScale = Mth.lerp(easeOutCubic(postSec / 0.45f), finalRadius * 2.4f, 22.0f);
                    drawBillboardFx(pass, baseViewRot, camPos, impactX, impactY + 0.9, impactZ,
                            flashScale, elapsedSec * 0.3f,
                            8.0f, postSec / 0.45f, 1.0f,
                            new Vector4f(1.0f, 0.94f, 0.74f, flashEnv * 0.80f));
                }

                // Low-profile compressed atmospheric blast shell hugging ground terrain (no giant glass marble!)
                if (postSec <= 0.95f && smoothDomeBuffer != null) {
                    float fbP = postSec / 0.95f;
                    float fbRad = Mth.lerp(easeOutCubic(Mth.clamp(postSec / 0.50f, 0.0f, 1.0f)), finalRadius, 17.0f);
                    float fbAlpha = smoothstep(0.0f, 0.04f, postSec) * (1.0f - smoothstep(0.22f, 1.0f, fbP)) * 0.68f;
                    if (fbAlpha > 0.008f) {
                        Matrix4f fbMv = new Matrix4f(baseViewRot)
                                .translate(ixOff, iyOff - 0.3f, izOff)
                                .rotateY(elapsedSec * 0.42f)
                                .scale(fbRad * 1.12f, fbRad * 0.46f, fbRad * 1.12f);
                        Matrix4f fbParams = new Matrix4f();
                        fbParams.m00(elapsedSec);
                        fbParams.m01(2.0f);
                        fbParams.m02(fbP);
                        fbParams.m03(fbP * 0.75f);
                        pass.setDynamicTransforms(
                                fbMv,
                                new Vector4f(1.0f, Mth.lerp(fbP, 0.96f, 0.56f), Mth.lerp(fbP, 0.84f, 0.20f), fbAlpha),
                                new Vector3f(0.0f, 1.0f, 0.0f),
                                fbParams
                        );
                        pass.setVertexBuffer(0, smoothDomeBuffer);
                        pass.setQuadIndexBuffer(DOME_INDEX_COUNT);
                        pass.drawIndexed(DOME_INDEX_COUNT, 1, 0, 0, 0);
                    }
                }

                // 10 Radial Fiery Ground Blast Jets tearing outward over terrain (0.0 .. 1.50s)
                if (postSec <= 1.50f) {
                    float blastP = postSec / 1.50f;
                    float blastAlpha = (1.0f - smoothstep(0.15f, 1.0f, blastP)) * 0.88f;
                    double blastLen = Mth.lerp(easeOutCubic(blastP), 5.0, 28.0);
                    for (int b = 0; b < 10; b++) {
                        float ang = b * (Mth.TWO_PI / 10.0f) + 0.25f;
                        Vector3f blastDir = new Vector3f(Mth.cos(ang), 0.10f + (b % 3) * 0.08f, Mth.sin(ang)).normalize();
                        Matrix4f bAlign = basisAlongUp(blastDir);
                        Matrix4f blastMv = new Matrix4f(baseViewRot)
                                .translate(ixOff, iyOff + 0.35f, izOff)
                                .mul(bAlign)
                                .scale(1.65f, (float) blastLen, 1.65f);
                        drawProceduralBuffer(pass, helicalWakeBuffer, WAKE_INDEX_COUNT, blastMv,
                                4.0f, 0.0f, 0.0f,
                                new Vector4f(1.0f, b % 2 == 0 ? 0.78f : 0.56f, 0.22f, blastAlpha));
                    }
                }

                // Dual Ground Shockwave Rings: Primary Concussion Wave (46m) + Secondary Thermal Wave (58m)
                if (postSec <= 2.5f) {
                    float sw = postSec / 2.5f;
                    float groundRad = Mth.lerp(easeOutCubic(sw), 2.5f, 46.0f);
                    float groundA = (1.0f - sw) * 0.90f;
                    Matrix4f shockMv = new Matrix4f(baseViewRot)
                            .translate(ixOff, iyOff, izOff)
                            .scale(groundRad);
                    drawProceduralBuffer(pass, astrolabeRingBuffer, RING_INDEX_COUNT, shockMv,
                            3.0f, 1.0f, 0.0f,
                            new Vector4f(1.0f, 0.92f, 0.62f, groundA));
                    if (postSec >= 0.18f) {
                        float sw2 = (postSec - 0.18f) / 2.32f;
                        float rad2 = Mth.lerp(easeOutCubic(sw2), 3.0f, 58.0f);
                        float a2 = (1.0f - sw2) * 0.52f;
                        Matrix4f shockMv2 = new Matrix4f(baseViewRot)
                                .translate(ixOff, iyOff + 0.2f, izOff)
                                .scale(rad2);
                        drawProceduralBuffer(pass, astrolabeRingBuffer, RING_INDEX_COUNT, shockMv2,
                                3.0f, 0.8f, 0.0f,
                                new Vector4f(0.76f, 0.88f, 1.0f, a2));
                    }
                }

                // Diffused Atmospheric Ionization & Thermal Light Column (wider soft shaft fading cleanly over 4.2s)
                float pillarProgress = postSec / 4.2f;
                if (pillarProgress < 1.0f) {
                    float riseEnv = smoothstep(0.0f, 0.10f, pillarProgress);
                    float fadeEnv = 1.0f - smoothstep(0.20f, 1.0f, pillarProgress);
                    float pillarWidth = Mth.lerp(pillarProgress, 9.0f, 3.2f);
                    float pillarHeight = 54.0f * (0.45f + 0.55f * easeOutCubic(Math.min(1.0f, postSec / 0.70f)));

                    for (int vane = 0; vane < 2; vane++) {
                        Matrix4f pillarMv = new Matrix4f(baseViewRot)
                                .translate(ixOff, iyOff - 0.5f, izOff)
                                .rotateY(vane * Mth.HALF_PI + elapsedSec * 0.22f)
                                .scale(pillarWidth, pillarHeight, 1.0f);
                        drawProceduralBuffer(pass, verticalRibbonBuffer, 6, pillarMv,
                                1.0f, 0.5f, 1.0f,
                                new Vector4f(1.0f, 0.90f, 0.64f, riseEnv * fadeEnv * 0.48f));
                    }
                }

                // Cooling Magma-Amber Hearth Halo (0.0 .. 6.5s)
                if (postSec <= 6.5f) {
                    float coolP = postSec / 6.5f;
                    float thermalEnv = smoothstep(0.0f, 0.06f, coolP) * (1.0f - smoothstep(0.32f, 1.0f, coolP));
                    float pulse = 0.90f + 0.10f * Mth.sin(elapsedSec * 3.2f);
                    float bedRad = Mth.lerp(coolP, 5.5f, 2.5f);
                    Matrix4f bedRingMv = new Matrix4f(baseViewRot)
                            .translate(ixOff, iyOff - 0.18f, izOff)
                            .rotateY(elapsedSec * 0.16f)
                            .scale(bedRad);
                    drawProceduralBuffer(pass, astrolabeRingBuffer, RING_INDEX_COUNT, bedRingMv,
                            3.0f, 1.0f - coolP * 0.5f, 0.0f,
                            new Vector4f(1.0f, 0.64f, 0.20f, thermalEnv * pulse * 0.62f));
                }
            }
    }

    private static void updateDebrisPhysics(float dt) {
        if (dt <= 0.0f || DEBRIS_CHUNKS.isEmpty()) {
            return;
        }
        double floorY = impactTriggered ? impactY : ey;
        Iterator<DebrisChunk> it = DEBRIS_CHUNKS.iterator();
        while (it.hasNext()) {
            DebrisChunk c = it.next();
            c.ageSec += dt;
            if (c.ageSec >= c.maxAgeSec || c.y < floorY - 14.0) {
                it.remove();
                continue;
            }
            c.vy -= 9.8f * dt;
            c.vx *= (1.0f - 0.16f * dt);
            c.vz *= (1.0f - 0.16f * dt);
            c.x += c.vx * dt;
            c.y += c.vy * dt;
            c.z += c.vz * dt;
            if (impactTriggered && c.y <= floorY + c.radius * 0.35 && c.vy < -1.0f && !c.bounced) {
                c.bounced = true;
                c.y = floorY + c.radius * 0.35;
                c.vy = -c.vy * 0.34f;
                c.vx *= 0.66f;
                c.vz *= 0.66f;
            }
            c.rx += c.spinX * dt;
            c.ry += c.spinY * dt;
            c.rz += c.spinZ * dt;
        }
    }

    private static double[] computeInterpolatedMeteorCoords(Minecraft mc, float fallbackU) {
        float tickDelta = (mc != null && !mc.isPaused())
                ? Mth.clamp(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false), 0.0f, 1.0f)
                : 0.0f;
        float u0 = (lastTimelineGameTime != Long.MIN_VALUE && !impactTriggered)
                ? Mth.clamp(prevTickU, 0.0f, 1.0f)
                : fallbackU;
        float u1 = (lastTimelineGameTime != Long.MIN_VALUE && !impactTriggered)
                ? Mth.clamp(curTickU, 0.0f, 1.0f)
                : fallbackU;
        float tr0 = computeTravelFraction(u0);
        float tr1 = computeTravelFraction(u1);
        double x0 = Mth.lerp(tr0, sx, ex);
        double y0 = Mth.lerp(tr0, sy, ey) + getParabolicArcYOffset(tr0);
        double z0 = Mth.lerp(tr0, sz, ez);
        double x1 = Mth.lerp(tr1, sx, ex);
        double y1 = Mth.lerp(tr1, sy, ey) + getParabolicArcYOffset(tr1);
        double z1 = Mth.lerp(tr1, sz, ez);
        INTERP_POS_SCRATCH[0] = Mth.lerp(tickDelta, x0, x1);
        INTERP_POS_SCRATCH[1] = Mth.lerp(tickDelta, y0, y1);
        INTERP_POS_SCRATCH[2] = Mth.lerp(tickDelta, z0, z1);
        return INTERP_POS_SCRATCH;
    }

    private static double getParabolicArcYOffset(float travel) {
        float t = Mth.clamp(travel, 0.0f, 1.0f);
        return 9.5 * t * (1.0f - t);
    }

    /**
     * C1-continuous trajectory fraction combining dense upper-atmosphere drag approach, critical airburst at u=0.488,
     * and relentless supersonic core acceleration straight into crater contact at u = 1.0 (zero mid-air pause).
     */
    private static float computeTravelFraction(float u) {
        float clamped = Mth.clamp(u, 0.0f, 1.0f);
        if (clamped <= 0.488f) {
            float p = clamped / 0.488f;
            return 0.46f * p * (1.40f - 0.40f * p);
        }
        float q = (clamped - 0.488f) / 0.512f;
        return 0.46f + 0.23f * q + 0.31f * q * q;
    }

    private static float computeShrinkPhase(float tSec) {
        return smoothstep(durationSec * 0.488f, durationSec * 0.548f, tSec);
    }

    private static float computeCurrentRadius(float u, float shrinkPhase) {
        float ramp = Mth.clamp(u / 0.42f, 0.0f, 1.0f);
        float easeIn = ramp * ramp;
        float smooth = smoothstep(0.0f, 1.0f, ramp);
        float perspectiveApproach = Mth.lerp(0.45f, smooth, easeIn);
        float approachScale = Mth.lerp(perspectiveApproach, 0.012f, 1.0f);
        float approachedRadius = initialRadius * approachScale;
        return Mth.lerp(easeInOutCubic(shrinkPhase), approachedRadius, finalRadius);
    }

    private static float easeOutQuint(float t) {
        float inv = 1.0f - Mth.clamp(t, 0.0f, 1.0f);
        float inv2 = inv * inv;
        return 1.0f - inv2 * inv2 * inv;
    }

    private static float easeInOutCubic(float t) {
        float c = Mth.clamp(t, 0.0f, 1.0f);
        return c < 0.5f ? 4.0f * c * c * c : 1.0f - (float) Math.pow(-2.0f * c + 2.0f, 3) * 0.5f;
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0f - Mth.clamp(t, 0.0f, 1.0f);
        return 1.0f - inv * inv * inv;
    }

    private static float smoothstep(float lo, float hi, float x) {
        if (hi <= lo) {
            return x >= hi ? 1.0f : 0.0f;
        }
        float t = Mth.clamp((x - lo) / (hi - lo), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static Matrix4f basisAlongUp(Vector3f axis) {
        Vector3f y = new Vector3f(axis);
        if (y.lengthSquared() < 1.0E-6f) {
            return new Matrix4f();
        }
        y.normalize();
        Vector3f helper = Math.abs(y.y) < 0.9f ? new Vector3f(0.0f, 1.0f, 0.0f) : new Vector3f(1.0f, 0.0f, 0.0f);
        Vector3f x = y.cross(helper, new Vector3f()).normalize();
        Vector3f z = x.cross(y, new Vector3f()).normalize();
        return new Matrix4f(
                x.x, x.y, x.z, 0.0f,
                y.x, y.y, y.z, 0.0f,
                z.x, z.y, z.z, 0.0f,
                0.0f, 0.0f, 0.0f, 1.0f
        );
    }

    private static void drawHelicalWakeRibbons(
            GfxBridge.GfxPass pass,
            Matrix4f baseViewRot,
            Vec3 camPos,
            double mx,
            double my,
            double mz,
            Vector3f travelDir,
            float curRadius,
            double tailLength,
            float timeSec,
            int count,
            float mode,
            float paramA,
            float paramB,
            Vector4f tint
    ) {
        if (helicalWakeBuffer == null || tailLength <= 0.5) {
            return;
        }
        Vector3f wakeAxis = new Vector3f(travelDir).negate().normalize();
        Matrix4f wakeAlign = basisAlongUp(wakeAxis);
        float ribbonW = Math.max(0.28f, curRadius * 0.24f);
        for (int s = 0; s < count; s++) {
            float a = s * (Mth.TWO_PI / count) + timeSec * (mode > 4.5f ? -0.62f : 0.85f);
            float radialOff = curRadius * (0.48f + 0.14f * (s % 2));
            float offX = Mth.cos(a) * radialOff;
            float offZ = Mth.sin(a) * radialOff;
            Matrix4f mv = new Matrix4f(baseViewRot)
                    .translate((float) (mx - camPos.x), (float) (my - camPos.y), (float) (mz - camPos.z))
                    .mul(wakeAlign)
                    .translate(offX, -curRadius * 0.15f, offZ)
                    .rotateY(a + timeSec * 0.35f)
                    .scale(ribbonW, (float) tailLength, ribbonW);
            drawProceduralBuffer(pass, helicalWakeBuffer, WAKE_INDEX_COUNT, mv, mode, paramA, paramB, tint);
        }
    }

    private static void drawBillboardFx(
            GfxBridge.GfxPass pass,
            Matrix4f baseViewRot,
            Vec3 camPos,
            double wx,
            double wy,
            double wz,
            float halfRadius,
            float rollRad,
            float mode,
            float paramA,
            float paramB,
            Vector4f col
    ) {
        Vector3f eye = baseViewRot.transformPosition(
                (float) (wx - camPos.x),
                (float) (wy - camPos.y),
                (float) (wz - camPos.z),
                new Vector3f()
        );
        Matrix4f mv = new Matrix4f().translate(eye.x, eye.y, eye.z).rotateZ(rollRad).scale(halfRadius);
        drawProceduralBuffer(pass, unitQuadBuffer, 6, mv, mode, paramA, paramB, col);
    }

    private static void drawProceduralBuffer(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxBuffer buf,
            int indexCount,
            Matrix4f mv,
            float mode,
            float paramA,
            float paramB,
            Vector4f col
    ) {
        Matrix4f params = new Matrix4f();
        params.m00(elapsedSec);
        params.m01(mode);
        params.m02(paramA);
        params.m03(paramB);
        pass.setDynamicTransforms(mv, col, new Vector3f(), params);
        pass.setVertexBuffer(0, buf);
        pass.setQuadIndexBuffer(indexCount);
        pass.drawIndexed(indexCount, 1, 0, 0, 0);
    }

    private static synchronized void ensureGeometryBuilt() {
        if (buffersBuilt) {
            return;
        }
        if (mainAsteroidMesh == null) mainAsteroidMesh = buildFracturedRockBuffer(MAIN_ROCK_RES, 1.37f, true, "SecretFire Main Fractured Meteoroid");
        if (DEBRIS_MESHES[0] == null) DEBRIS_MESHES[0] = buildFracturedRockBuffer(DEBRIS_ROCK_RES, 4.19f, false, "SecretFire Rock Debris A");
        if (DEBRIS_MESHES[1] == null) DEBRIS_MESHES[1] = buildFracturedRockBuffer(DEBRIS_ROCK_RES, 7.83f, false, "SecretFire Rock Debris B");
        if (DEBRIS_MESHES[2] == null) DEBRIS_MESHES[2] = buildFracturedRockBuffer(DEBRIS_ROCK_RES, 11.41f, false, "SecretFire Rock Debris C");
        if (smoothDomeBuffer == null) smoothDomeBuffer = buildSmoothDomeBuffer();
        if (bowShockConeBuffer == null) bowShockConeBuffer = buildBowShockConeBuffer();
        if (dustShockWallBuffer == null) dustShockWallBuffer = buildDustShockWallBuffer();
        if (astrolabeRingBuffer == null) astrolabeRingBuffer = buildRingBuffer();
        if (unitQuadBuffer == null) unitQuadBuffer = buildUnitQuadBuffer();
        if (verticalRibbonBuffer == null) verticalRibbonBuffer = buildVerticalRibbonBuffer();
        if (helicalWakeBuffer == null) helicalWakeBuffer = buildHelicalWakeBuffer();
        buffersBuilt = true;
        prewarmStage = Math.max(prewarmStage, 7);
    }

    /**
     * Builds a high-detail craggy fractured iron-silicate meteoroid (or debris chunk) using a displaced
     * cube-sphere with outward CCW winding for withCull(true), sharp faceted normals packed into Color.rgb,
     * and deep ablation fissure / crater heat packed into Color.a.
     */
    private static VoxelMesh buildFracturedRockBuffer(int faceRes, float seed, boolean isMain, String label) {
        int quadCount = 6 * faceRes * faceRes;
        int grid = faceRes + 1;

        float[][] craters = {
                { 0.68f,  0.38f,  0.62f, 0.52f, 0.24f},
                {-0.72f,  0.22f,  0.66f, 0.48f, 0.22f},
                { 0.20f, -0.76f,  0.62f, 0.54f, 0.25f},
                {-0.46f, -0.50f, -0.73f, 0.46f, 0.21f},
                { 0.76f, -0.32f, -0.56f, 0.50f, 0.23f}
        };
        int craterCount = isMain ? craters.length : 2;

        // 6 faces with orthonormal (right, up, outNormal) such that right x up == outNormal (outward CCW)
        float[][][] faceBases = {
                {{ 1, 0, 0}, { 0, 0,-1}, { 0, 1, 0}}, // +X
                {{-1, 0, 0}, { 0, 0, 1}, { 0, 1, 0}}, // -X
                {{ 0, 1, 0}, { 1, 0, 0}, { 0, 0,-1}}, // +Y
                {{ 0,-1, 0}, { 1, 0, 0}, { 0, 0, 1}}, // -Y
                {{ 0, 0, 1}, { 1, 0, 0}, { 0, 1, 0}}, // +Z
                {{ 0, 0,-1}, {-1, 0, 0}, { 0, 1, 0}}  // -Z
        };

        Vector3f[][] posGrid = new Vector3f[grid][grid];
        float[][] heatGrid = new float[grid][grid];

        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(
                quadCount * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder b = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (int f = 0; f < 6; f++) {
                float[] nOut = faceBases[f][0];
                float[] rAx  = faceBases[f][1];
                float[] uAx  = faceBases[f][2];

                for (int i = 0; i < grid; i++) {
                    float s = (i / (float) faceRes) * 2.0f - 1.0f;
                    for (int j = 0; j < grid; j++) {
                        float t = (j / (float) faceRes) * 2.0f - 1.0f;
                        float cx = nOut[0] + rAx[0] * s + uAx[0] * t;
                        float cy = nOut[1] + rAx[1] * s + uAx[1] * t;
                        float cz = nOut[2] + rAx[2] * s + uAx[2] * t;
                        float len = Mth.sqrt(cx * cx + cy * cy + cz * cz);
                        float dx = cx / len;
                        float dy = cy / len;
                        float dz = cz / len;

                        // Broad angular volcanic facets + clean impact craters (heat isolated strictly inside deep craters)
                        float w1 = Mth.sin(dx * 2.2f + dy * 1.8f + seed) * Mth.cos(dz * 2.1f - dx * 1.4f + seed * 0.7f);
                        float w2 = Mth.sin(dx * 4.3f - dz * 3.6f + seed * 1.9f) * Mth.cos(dy * 3.9f + dz * 2.8f);
                        float ridgeA = 1.0f - Math.abs(Mth.sin(dx * 2.8f + dz * 2.5f + w1 * 0.9f + seed));
                        float cleavage = Math.abs(Mth.sin((dx * 0.7f - dy * 0.5f + dz * 0.6f) * 2.6f + seed));
                        float baseR = isMain
                                ? (0.86f + 0.13f * w1 + 0.06f * w2 + ridgeA * ridgeA * 0.11f - cleavage * 0.08f)
                                : (0.80f + 0.22f * w1 + 0.12f * w2 + ridgeA * 0.14f);

                        float gouge = 0.0f;
                        float rim = 0.0f;
                        float heat = 0.0f;
                        for (int c = 0; c < craterCount; c++) {
                            float ccx = craters[c][0] * (1.0f + 0.12f * Mth.sin(seed + c));
                            float ccy = craters[c][1] * (1.0f + 0.12f * Mth.cos(seed * 1.3f + c));
                            float ccz = craters[c][2];
                            float inv = 1.0f / Mth.sqrt(ccx * ccx + ccy * ccy + ccz * ccz);
                            float dist = Mth.sqrt(
                                    (dx - ccx * inv) * (dx - ccx * inv)
                                            + (dy - ccy * inv) * (dy - ccy * inv)
                                            + (dz - ccz * inv) * (dz - ccz * inv)
                            );
                            float cr = craters[c][3];
                            float cd = craters[c][4];
                            if (dist < cr) {
                                float q = 1.0f - (dist / cr);
                                gouge += q * q * cd;
                                heat = Math.max(heat, q * q * 0.98f);
                            } else if (isMain && dist < cr * 1.26f) {
                                float lip = 1.0f - Math.abs(dist - cr * 1.10f) / (cr * 0.18f);
                                rim += Math.max(0.0f, lip) * 0.07f;
                            }
                        }

                        float r = Math.max(0.52f, baseR + rim - gouge);
                        posGrid[i][j] = new Vector3f(dx * r * 1.12f, dy * r * 0.84f, dz * r * 0.98f);
                        heatGrid[i][j] = Mth.clamp(heat, 0.0f, 1.0f);
                    }
                }

                // Compute smooth-faceted normals & emit outward CCW quads
                for (int i = 0; i < faceRes; i++) {
                    float u0 = i / (float) faceRes;
                    float u1 = (i + 1) / (float) faceRes;
                    for (int j = 0; j < faceRes; j++) {
                        float v0 = j / (float) faceRes;
                        float v1 = (j + 1) / (float) faceRes;

                        Vector3f p00 = posGrid[i][j];
                        Vector3f p10 = posGrid[i + 1][j];
                        Vector3f p11 = posGrid[i + 1][j + 1];
                        Vector3f p01 = posGrid[i][j + 1];

                        Vector3f e1 = new Vector3f(p10).sub(p00);
                        Vector3f e2 = new Vector3f(p01).sub(p00);
                        Vector3f flatN = e1.cross(e2, new Vector3f());
                        if (flatN.lengthSquared() < 1.0E-8f) {
                            flatN.set(p00);
                        }
                        flatN.normalize();
                        if (flatN.dot(p00) < 0.0f) {
                            flatN.negate();
                        }

                        emitRockVertex(b, p00, flatN, u0, v0, heatGrid[i][j]);
                        emitRockVertex(b, p10, flatN, u1, v0, heatGrid[i + 1][j]);
                        emitRockVertex(b, p11, flatN, u1, v1, heatGrid[i + 1][j + 1]);
                        emitRockVertex(b, p01, flatN, u0, v1, heatGrid[i][j + 1]);
                    }
                }
            }
            try (MeshData mesh = b.buildOrThrow()) {
                GfxBridge.GfxBuffer buf = GfxBridge.createStaticVertexBuffer(label, mesh.vertexBuffer());
                return new VoxelMesh(buf, quadCount * 6);
            }
    }

    private static void emitRockVertex(BufferBuilder b, Vector3f pos, Vector3f flatN, float u, float v, float heat) {
        Vector3f radN = new Vector3f(pos);
        if (radN.lengthSquared() > 1.0E-6f) {
            radN.normalize();
        } else {
            radN.set(flatN);
        }
        // Blend 70% crisp faceted normal with 30% radial normal so cleavage edges read sharply
        Vector3f n = new Vector3f(flatN).mul(0.70f).fma(0.30f, radN).normalize();
        int cr = Mth.clamp(Math.round((n.x * 0.5f + 0.5f) * 255.0f), 0, 255);
        int cg = Mth.clamp(Math.round((n.y * 0.5f + 0.5f) * 255.0f), 0, 255);
        int cb = Mth.clamp(Math.round((n.z * 0.5f + 0.5f) * 255.0f), 0, 255);
        int ca = Mth.clamp(Math.round(heat * 255.0f), 0, 255);
        b.addVertex(pos.x, pos.y, pos.z).setUv(u, v).setColor(cr, cg, cb, ca);
    }

    private static GfxBridge.GfxBuffer buildHelicalWakeBuffer() {
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(
                WAKE_SEGMENTS * 2 * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder b = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int i = 0; i < WAKE_SEGMENTS; i++) {
            float y0 = i / (float) WAKE_SEGMENTS;
            float y1 = (i + 1) / (float) WAKE_SEGMENTS;
            float ang0 = y0 * 4.8f;
            float ang1 = y1 * 4.8f;
            float amp0 = 0.55f * y0;
            float amp1 = 0.55f * y1;
            float cx0 = Mth.sin(ang0) * amp0;
            float cz0 = Mth.cos(ang0) * amp0 - amp0;
            float cx1 = Mth.sin(ang1) * amp1;
            float cz1 = Mth.cos(ang1) * amp1 - amp1;
            float w0 = 0.72f + 0.78f * Mth.sin(y0 * Mth.PI);
            float w1 = 0.72f + 0.78f * Mth.sin(y1 * Mth.PI);

            // Crossed plane A (width along X)
            b.addVertex(cx0 - w0, y0, cz0).setUv(0.0f, y0).setColor(255, 255, 255, 255);
            b.addVertex(cx0 + w0, y0, cz0).setUv(1.0f, y0).setColor(255, 255, 255, 255);
            b.addVertex(cx1 + w1, y1, cz1).setUv(1.0f, y1).setColor(255, 255, 255, 255);
            b.addVertex(cx1 - w1, y1, cz1).setUv(0.0f, y1).setColor(255, 255, 255, 255);

            // Crossed plane B (width along Z)
            b.addVertex(cx0, y0, cz0 - w0).setUv(0.0f, y0).setColor(255, 255, 255, 255);
            b.addVertex(cx0, y0, cz0 + w0).setUv(1.0f, y0).setColor(255, 255, 255, 255);
            b.addVertex(cx1, y1, cz1 + w1).setUv(1.0f, y1).setColor(255, 255, 255, 255);
            b.addVertex(cx1, y1, cz1 - w1).setUv(0.0f, y1).setColor(255, 255, 255, 255);
        }
        try (MeshData mesh = b.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Helical Wake", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildSmoothDomeBuffer() {
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(
                DOME_LON * DOME_LAT * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder b = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int lat = 0; lat < DOME_LAT; lat++) {
            float v0 = lat / (float) DOME_LAT;
            float v1 = (lat + 1) / (float) DOME_LAT;
            float phi0 = (v0 - 0.5f) * Mth.PI;
            float phi1 = (v1 - 0.5f) * Mth.PI;

            for (int lon = 0; lon < DOME_LON; lon++) {
                float u0 = lon / (float) DOME_LON;
                float u1 = (lon + 1) / (float) DOME_LON;
                float th0 = u0 * Mth.TWO_PI;
                float th1 = u1 * Mth.TWO_PI;

                emitDomeVertex(b, phi1, th0, u0, 1.0f - v1);
                emitDomeVertex(b, phi0, th0, u0, 1.0f - v0);
                emitDomeVertex(b, phi0, th1, u1, 1.0f - v0);
                emitDomeVertex(b, phi1, th1, u1, 1.0f - v1);
            }
        }
        try (MeshData mesh = b.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Opening Dome", mesh.vertexBuffer());
        }
    }

    private static void emitDomeVertex(BufferBuilder b, float phi, float theta, float u, float v) {
        float nx = Mth.cos(phi) * Mth.sin(theta);
        float ny = Mth.sin(phi);
        float nz = Mth.cos(phi) * Mth.cos(theta);
        b.addVertex(nx, ny, nz).setUv(u, v).setColor(255, 255, 255, 255);
    }

    private static GfxBridge.GfxBuffer buildBowShockConeBuffer() {
        // Parabolic reentry shroud aligned along +Y apex down to -Y trailing flame wake
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(
                CONE_LON * CONE_LAT * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder b = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int lat = 0; lat < CONE_LAT; lat++) {
            float v0 = lat / (float) CONE_LAT;
            float v1 = (lat + 1) / (float) CONE_LAT;

            float y0 = coneY(v0);
            float r0 = coneR(v0);
            float y1 = coneY(v1);
            float r1 = coneR(v1);

            for (int lon = 0; lon < CONE_LON; lon++) {
                float u0 = lon / (float) CONE_LON;
                float u1 = (lon + 1) / (float) CONE_LON;
                float a0 = u0 * Mth.TWO_PI;
                float a1 = u1 * Mth.TWO_PI;

                b.addVertex(r0 * Mth.sin(a0), y0, r0 * Mth.cos(a0)).setUv(u0, v0).setColor(255, 255, 255, 255);
                b.addVertex(r1 * Mth.sin(a0), y1, r1 * Mth.cos(a0)).setUv(u0, v1).setColor(255, 255, 255, 255);
                b.addVertex(r1 * Mth.sin(a1), y1, r1 * Mth.cos(a1)).setUv(u1, v1).setColor(255, 255, 255, 255);
                b.addVertex(r0 * Mth.sin(a1), y0, r0 * Mth.cos(a1)).setUv(u1, v0).setColor(255, 255, 255, 255);
            }
        }
        try (MeshData mesh = b.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Bow Shock Cone", mesh.vertexBuffer());
        }
    }

    private static float coneY(float v) {
        // Tight windward leading-edge shock-crescent cap (+1.06 down to -0.28 around front shoulder, never behind rock)
        return 1.06f - 1.34f * Mth.clamp(v, 0.0f, 1.0f);
    }

    private static float coneR(float v) {
        float c = Mth.clamp(v, 0.0f, 1.0f);
        return 0.05f + 1.08f * Mth.sqrt(c);
    }

    private static GfxBridge.GfxBuffer buildDustShockWallBuffer() {
        // Low ground-hugging scalloped billowing pyroclastic surge torus profile (height 0..3.0 blocks)
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(
                WALL_LON * WALL_LAT * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder b = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int lat = 0; lat < WALL_LAT; lat++) {
            float v0 = lat / (float) WALL_LAT;
            float v1 = (lat + 1) / (float) WALL_LAT;

            float y0 = 3.0f * (float) Math.pow(v0, 0.85);
            float y1 = 3.0f * (float) Math.pow(v1, 0.85);
            float baseR0 = 0.82f + 0.30f * Mth.sin(v0 * Mth.PI) - 0.14f * v0;
            float baseR1 = 0.82f + 0.30f * Mth.sin(v1 * Mth.PI) - 0.14f * v1;

            for (int lon = 0; lon < WALL_LON; lon++) {
                float u0 = lon / (float) WALL_LON;
                float u1 = (lon + 1) / (float) WALL_LON;
                float a0 = u0 * Mth.TWO_PI;
                float a1 = u1 * Mth.TWO_PI;

                float lobe0 = 1.0f + 0.14f * Mth.sin(a0 * 5.0f + v0 * 2.5f) + 0.08f * Mth.cos(a0 * 9.0f);
                float lobe1 = 1.0f + 0.14f * Mth.sin(a1 * 5.0f + v0 * 2.5f) + 0.08f * Mth.cos(a1 * 9.0f);
                float r0a = baseR0 * lobe0;
                float r0b = baseR0 * lobe1;
                float r1a = baseR1 * (1.0f + 0.14f * Mth.sin(a0 * 5.0f + v1 * 2.5f) + 0.08f * Mth.cos(a0 * 9.0f));
                float r1b = baseR1 * (1.0f + 0.14f * Mth.sin(a1 * 5.0f + v1 * 2.5f) + 0.08f * Mth.cos(a1 * 9.0f));

                b.addVertex(r0a * Mth.sin(a0), y0, r0a * Mth.cos(a0)).setUv(u0, v0).setColor(255, 255, 255, 255);
                b.addVertex(r1a * Mth.sin(a0), y1, r1a * Mth.cos(a0)).setUv(u0, v1).setColor(255, 255, 255, 255);
                b.addVertex(r1b * Mth.sin(a1), y1, r1b * Mth.cos(a1)).setUv(u1, v1).setColor(255, 255, 255, 255);
                b.addVertex(r0b * Mth.sin(a1), y0, r0b * Mth.cos(a1)).setUv(u1, v0).setColor(255, 255, 255, 255);
            }
        }
        try (MeshData mesh = b.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Pyroclastic Surge", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildRingBuffer() {
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(
                RING_SEGMENTS * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder b = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        float innerR = 0.58f;
        float outerR = 1.00f;
        for (int i = 0; i < RING_SEGMENTS; i++) {
            float u0 = i / (float) RING_SEGMENTS;
            float u1 = (i + 1) / (float) RING_SEGMENTS;
            float a0 = u0 * Mth.TWO_PI;
            float a1 = u1 * Mth.TWO_PI;
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            b.addVertex(c0 * innerR, 0.0f, s0 * innerR).setUv(u0, 0.0f).setColor(255, 255, 255, 255);
            b.addVertex(c0 * outerR, 0.0f, s0 * outerR).setUv(u0, 1.0f).setColor(255, 255, 255, 255);
            b.addVertex(c1 * outerR, 0.0f, s1 * outerR).setUv(u1, 1.0f).setColor(255, 255, 255, 255);
            b.addVertex(c1 * innerR, 0.0f, s1 * innerR).setUv(u1, 0.0f).setColor(255, 255, 255, 255);
        }
        try (MeshData mesh = b.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Meteor Ring", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildUnitQuadBuffer() {
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize());
        BufferBuilder b = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        b.addVertex(-1.0f,  1.0f, 0.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        b.addVertex(-1.0f, -1.0f, 0.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        b.addVertex( 1.0f, -1.0f, 0.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        b.addVertex( 1.0f,  1.0f, 0.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);
        try (MeshData mesh = b.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Meteor Unit Quad", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildVerticalRibbonBuffer() {
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize());
        BufferBuilder b = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        b.addVertex(-0.5f, 0.0f, 0.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        b.addVertex( 0.5f, 0.0f, 0.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);
        b.addVertex( 0.5f, 1.0f, 0.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        b.addVertex(-0.5f, 1.0f, 0.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        try (MeshData mesh = b.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Meteor Pillar", mesh.vertexBuffer());
        }
    }

    private record SmokePuff(double x, double y, double z, float rad, float roll, float heat, float seed, float alpha, double distSq) {
    }

    private record VoxelMesh(GfxBridge.GfxBuffer buffer, int indexCount) {
    }

    private static final class DebrisChunk {
        double x, y, z;
        float vx, vy, vz;
        final float radius;
        final float maxAgeSec;
        final int variant;
        final float spinX, spinY, spinZ;
        float rx, ry, rz;
        float ageSec = 0.0f;
        boolean bounced = false;

        DebrisChunk(
                double x, double y, double z,
                float vx, float vy, float vz,
                float radius, float maxAgeSec, int variant,
                float spinX, float spinY, float spinZ
        ) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.radius = radius;
            this.maxAgeSec = maxAgeSec;
            this.variant = variant;
            this.spinX = spinX;
            this.spinY = spinY;
            this.spinZ = spinZ;
        }
    }
}
