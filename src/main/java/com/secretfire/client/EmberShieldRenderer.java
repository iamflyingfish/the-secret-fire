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
import com.secretfire.item.EmberLanternItem;
import com.secretfire.particle.SecretFireParticles;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders the character-proportioned (1.65-block radius) Fresnel-rim additive energy dome ("Ak Siper"):
 * - View-angle Fresnel rim glow with backface culling: completely clear center (alpha 0.0), luminous rim (max 0.22)
 * - Full-sphere geometry smoothly faded to 0.0 below player center (dy < -0.3) so no floor cut seam appears
 * - Ultra-thin surface energy arcs (alpha 0.18) + brief 0.25s opening crown gleam + shockwave + 0.3s impact ripples
 */
public final class EmberShieldRenderer {
    private static final Identifier DOME_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/misc/ember_shield_dome.png");
    private static final Identifier BEAM_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/misc/ember_shield_beam.png");

    private static final DualDepthPipeline SHIELD_ADDITIVE_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/ember_shield_fresnel"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/ember_shield"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/ember_shield"))
                    .globals()
                    .projection()
                    .dynamicTransforms()
                    .sampler0()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.LIGHTNING)
                    .build()
    );

    private static final float DOME_RADIUS = 1.65f;
    private static final float CENTER_Y_OFFSET = 1.05f;
    private static final float OPEN_DURATION_SEC = 0.25f;
    private static final float SHOCKWAVE_DURATION_SEC = 0.35f;
    private static final float CLOSE_DURATION_SEC = 0.22f;
    private static final float IMPACT_DURATION_SEC = 0.30f;

    private static final int SPHERE_LON_SEGMENTS = 48;
    private static final int SPHERE_LAT_SEGMENTS = 32;
    private static final int SPHERE_QUAD_COUNT = SPHERE_LON_SEGMENTS * SPHERE_LAT_SEGMENTS;
    private static final int SPHERE_VERTEX_BYTES = SPHERE_QUAD_COUNT * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize();

    private static final int ARC_SEGMENTS = 64;
    private static final int SHOCK_RING_SEGMENTS = 48;

    private static final Map<Integer, ShieldVisualState> SHIELD_VISUALS = new ConcurrentHashMap<>();
    private static final List<ImpactRipple> IMPACT_RIPPLES = new ArrayList<>();
    private static final float[] SCRATCH_TINT = new float[4];
    private static final Vector3f SCRATCH_IMPACT_DIR = new Vector3f();
    private static final Vector3f SCRATCH_ZERO = new Vector3f();
    private static final Vector3f SCRATCH_UP = new Vector3f(0.0f, 1.0f, 0.0f);
    private static final Vector3f SCRATCH_NORM = new Vector3f();
    private static final Matrix4f SCRATCH_MV = new Matrix4f();
    private static final Matrix4f SCRATCH_PARAMS = new Matrix4f();
    private static final Vector4f SCRATCH_COL0 = new Vector4f();
    private static final Vector4f SCRATCH_COLOR = new Vector4f();
    private static final Quaternionf SCRATCH_QUAT = new Quaternionf();

    private static GfxBridge.GfxBuffer staticSphereBuffer;
    private static GfxBridge.GfxBuffer swirlArcBufferA;
    private static GfxBridge.GfxBuffer swirlArcBufferB;
    private static GfxBridge.GfxBuffer swirlArcBufferC;
    private static GfxBridge.GfxBuffer horizontalRingBuffer;
    private static GfxBridge.GfxBuffer centralBeamBuffer;
    private static boolean buffersBuilt = false;
    private static int prewarmStage = 0;
    private static long lastRenderNanos = 0L;

    private EmberShieldRenderer() {
    }

    /**
     * Staggers VBO allocation, shader compilation, and texture binding across idle ticks
     * so raising Ak Siper never stalls Frame 1.
     */
    public static void prewarmStep() {
        if (prewarmStage >= 2 || !RenderSystem.isOnRenderThread()) {
            return;
        }
        switch (prewarmStage) {
            case 0 -> ensureGeometryBuilt();
            case 1 -> {
                if (!IrisCompat.isShaderPackInUse()) {
                    GfxBridge.prewarmPipeline(SHIELD_ADDITIVE_PIPELINE.vanilla());
                }
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.getTextureManager() != null) {
                    mc.getTextureManager().getTexture(DOME_TEX);
                    mc.getTextureManager().getTexture(BEAM_TEX);
                }
            }
            default -> {
            }
        }
        prewarmStage++;
    }

    public static void onShieldStatePacket(int entityId, boolean active, float radius) {
        if (!active && radius <= 0.01f) {
            SHIELD_VISUALS.remove(entityId);
            return;
        }
        final float safeRadius = radius > 0.2f ? radius : DOME_RADIUS;
        if (active) {
            SHIELD_VISUALS.compute(entityId, (id, prev) -> {
                if (prev == null) {
                    return new ShieldVisualState(true, safeRadius);
                }
                if (!prev.active) {
                    prev.openProgress = 0.0f;
                    prev.shockProgress = 0.0f;
                }
                prev.active = true;
                prev.radius = safeRadius;
                return prev;
            });
        } else {
            ShieldVisualState state = SHIELD_VISUALS.get(entityId);
            if (state != null) {
                state.active = false;
            }
        }
    }

    public static void onShieldImpactPacket(double x, double y, double z, float nx, float ny, float nz, boolean parry) {
        synchronized (IMPACT_RIPPLES) {
            IMPACT_RIPPLES.add(new ImpactRipple(x, y, z, nx, ny, nz, parry));
            if (IMPACT_RIPPLES.size() > 24) {
                IMPACT_RIPPLES.remove(0);
            }
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            int count = parry ? 16 : 8;
            for (int i = 0; i < count; i++) {
                double a = (i / (double) count) * Mth.TWO_PI;
                int rgb = parry ? 0xFFFDF5 : (i % 2 == 0 ? 0xFFFDF5 : 0xFFD54F);
                double spread = parry ? 0.14 : 0.07;
                mc.level.addParticle(
                        ColorParticleOption.create(SecretFireParticles.GLOW_ORB, rgb),
                        x + Math.cos(a) * 0.08,
                        y + (i % 3 - 1) * 0.04,
                        z + Math.sin(a) * 0.08,
                        nx * 0.11 + Math.cos(a) * spread,
                        ny * 0.08 + 0.04,
                        nz * 0.11 + Math.sin(a) * spread
                );
                if (parry && i % 2 == 0) {
                    mc.level.addParticle(
                            ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFFE082),
                            x + Math.cos(a) * 0.10,
                            y + 0.04,
                            z + Math.sin(a) * 0.10,
                            nx * 0.16 + Math.cos(a) * 0.18,
                            ny * 0.12 + 0.06,
                            nz * 0.16 + Math.sin(a) * 0.18
                    );
                }
            }
        }
    }

    public static boolean isShieldActive(int entityId) {
        ShieldVisualState state = SHIELD_VISUALS.get(entityId);
        return state != null && state.active && state.alphaFactor > 0.05f;
    }

    public static void reset() {
        SHIELD_VISUALS.clear();
        synchronized (IMPACT_RIPPLES) {
            IMPACT_RIPPLES.clear();
        }
    }

    public static void tickClientParticles(Minecraft client) {
        enforceLocalScreenAndItemStop(client);
        if (client.level == null || client.isPaused() || SHIELD_VISUALS.isEmpty()) {
            return;
        }
        long gameTime = client.level.getGameTime();
        Iterator<Map.Entry<Integer, ShieldVisualState>> it = SHIELD_VISUALS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, ShieldVisualState> entry = it.next();
            Entity holder = client.level.getEntity(entry.getKey());
            if (!(holder instanceof Player player) || !player.isAlive() || !hasValidClientLantern(player)) {
                it.remove();
                continue;
            }
            if (player == client.player && (!player.isUsingItem() || GfxBridge.currentScreen(client) != null)) {
                it.remove();
                continue;
            }
            ShieldVisualState state = entry.getValue();
            if (!state.active || state.alphaFactor < 0.25f) {
                continue;
            }
            if (player == client.player && client.options.getCameraType().isFirstPerson()) {
                continue;
            }

            // Inside-dome rising fine golden ember particles for third-person / remote observers
            double angle = (gameTime * 0.37) + entry.getKey() * 1.1;
            double radial = 0.45 + ((gameTime % 7L) / 7.0) * 0.78;
            double px = holder.getX() + Math.cos(angle) * radial;
            double py = holder.getY() + 0.45 + ((gameTime % 5L) / 5.0) * 0.45;
            double pz = holder.getZ() + Math.sin(angle) * radial;
            int rgb = (gameTime & 1L) == 0L ? 0xFFFDF5 : 0xFFD54F;
            client.level.addParticle(
                    ColorParticleOption.create(SecretFireParticles.GLOW_ORB, rgb),
                    px, py, pz,
                    -Math.sin(angle) * 0.015,
                    0.048,
                    Math.cos(angle) * 0.015
            );
        }
    }

    public static void enforceLocalScreenAndItemStop(Minecraft mc) {
        if (mc == null || mc.player == null) {
            return;
        }
        boolean screenOpen = GfxBridge.currentScreen(mc) != null;
        boolean validLantern = hasValidClientLantern(mc.player);
        if (screenOpen || !validLantern || !mc.player.isAlive()) {
            if (mc.player.isUsingItem() && mc.player.getUseItem().getItem() instanceof EmberLanternItem) {
                if (mc.options != null) {
                    mc.options.keyUse.setDown(false);
                }
                if (screenOpen && mc.gameMode != null) {
                    mc.gameMode.releaseUsingItem(mc.player);
                }
                mc.player.stopUsingItem();
            }
            SHIELD_VISUALS.remove(mc.player.getId());
        }
    }

    private static boolean hasValidClientLantern(Player player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof EmberLanternItem && EmberLanternItem.getCharge(main) > 0) {
            return true;
        }
        ItemStack off = player.getOffhandItem();
        return off.getItem() instanceof EmberLanternItem && EmberLanternItem.getCharge(off) > 0;
    }

    public static void onEndMain(LevelRenderContext context) {
        Minecraft mc = Minecraft.getInstance();
        enforceLocalScreenAndItemStop(mc);
        if (IrisCompat.isShaderPackInUse()) {
            return;
        }
        renderInternal(
                mc,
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
        renderInternal(Minecraft.getInstance(), mainTarget, camPos, baseViewRot, gameTime, partialTicks);
    }

    private static final List<PreparedShieldDraw> PREPARED_SHIELDS = new ArrayList<>(4);
    private static final Matrix4f PREPARED_BASE_VIEW_ROT = new Matrix4f();
    private static Vec3 preparedCamPos;
    private static AbstractTexture preparedDomeTex;
    private static AbstractTexture preparedBeamTex;
    private static float preparedTimeSec = 0.0f;
    private static float preparedDtSec = 0.0f;
    private static boolean preparedHasRipples = false;
    private static boolean preparedLocalFirstPerson = false;

    private record PreparedShieldDraw(
            float dx,
            float dy,
            float dz,
            float groundDy,
            float beltDy,
            float radius,
            float openScale,
            float openProgress,
            float shockProgress,
            float alphaFactor,
            float tintR,
            float tintG,
            float tintB,
            float tintA,
            boolean localFirstPerson,
            float impactX,
            float impactY,
            float impactZ,
            float impactAge
    ) {
    }

    private static void renderInternal(
            Minecraft mc,
            RenderTarget mainTarget,
            Vec3 camPos,
            Matrix4f baseViewRot,
            long gameTime,
            float partialTicks
    ) {
        if (!prepareEndMain(mc, mainTarget, camPos, baseViewRot, gameTime, partialTicks)) {
            return;
        }
        try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                () -> "SecretFire Ak Siper Fresnel dome",
                mainTarget,
                true
        )) {
            if (pass != null) {
                drawEndMain(pass);
            }
        }
    }

    public static boolean prepareEndMain(
            Minecraft mc,
            RenderTarget mainTarget,
            Vec3 camPos,
            Matrix4f baseViewRot,
            long gameTime,
            float partialTicks
    ) {
        PREPARED_SHIELDS.clear();
        preparedDomeTex = null;
        preparedBeamTex = null;
        preparedHasRipples = false;

        boolean hasRipples;
        synchronized (IMPACT_RIPPLES) {
            hasRipples = !IMPACT_RIPPLES.isEmpty();
        }
        if (SHIELD_VISUALS.isEmpty() && !hasRipples) {
            return false;
        }

        if (mc == null || mc.level == null || !IrisCompat.isRenderTargetValid(mainTarget)) {
            return false;
        }
        if (camPos == null || baseViewRot == null) {
            return false;
        }

        ensureGeometryBuilt();
        if (!buffersBuilt || staticSphereBuffer == null || swirlArcBufferA == null || horizontalRingBuffer == null || centralBeamBuffer == null) {
            return false;
        }

        long now = System.nanoTime();
        float dtSec = lastRenderNanos == 0L ? (1.0f / 60.0f) : Mth.clamp((now - lastRenderNanos) / 1_000_000_000.0f, 0.0f, 0.1f);
        lastRenderNanos = now;

        float timeSec = ((gameTime & 0xFFFFFL) + partialTicks) / 20.0f;

        TextureManager texManager = mc.getTextureManager();
        preparedDomeTex = texManager.getTexture(DOME_TEX);
        preparedBeamTex = texManager.getTexture(BEAM_TEX);
        if (preparedDomeTex == null || preparedBeamTex == null) {
            return false;
        }

        Iterator<Map.Entry<Integer, ShieldVisualState>> it = SHIELD_VISUALS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, ShieldVisualState> entry = it.next();
            ShieldVisualState state = entry.getValue();

            if (state.active) {
                state.openProgress = Math.min(1.0f, state.openProgress + dtSec / OPEN_DURATION_SEC);
                state.shockProgress = Math.min(1.0f, state.shockProgress + dtSec / SHOCKWAVE_DURATION_SEC);
                state.alphaFactor = Math.min(1.0f, state.alphaFactor + dtSec / 0.14f);
            } else {
                state.alphaFactor = Math.max(0.0f, state.alphaFactor - dtSec / CLOSE_DURATION_SEC);
                if (state.alphaFactor <= 0.002f) {
                    it.remove();
                    continue;
                }
            }

            Entity holder = mc.level.getEntity(entry.getKey());
            if (!(holder instanceof Player player) || !player.isAlive() || !hasValidClientLantern(player)) {
                it.remove();
                continue;
            }
            if (player == mc.player && (!player.isUsingItem()
                    || !(player.getUseItem().getItem() instanceof EmberLanternItem)
                    || EmberLanternItem.getCharge(player.getUseItem()) <= 0
                    || GfxBridge.currentScreen(mc) != null)) {
                it.remove();
                continue;
            }

            boolean localFirstPerson = (player == mc.player && mc.options.getCameraType().isFirstPerson());

            Vec3 pos = holder.getPosition(partialTicks);
            float dx = (float) (pos.x - camPos.x);
            float dy = (float) ((pos.y + CENTER_Y_OFFSET) - camPos.y);
            float dz = (float) (pos.z - camPos.z);

            if (dx * dx + dy * dy + dz * dz > 96.0f * 96.0f) {
                continue;
            }

            float openScale = easeOutBack(state.openProgress);
            float breathe = 1.0f + 0.016f * Mth.sin(timeSec * 3.6f + entry.getKey() * 0.5f);
            float radius = Math.max(0.05f, state.radius * openScale * breathe);
            int heldCharge = getHeldLanternCharge(holder);
            float[] tint = resolveChargeTint(heldCharge, timeSec);

            float impactX = 0.0f;
            float impactY = 1.0f;
            float impactZ = 0.0f;
            float impactAge = 0.0f;
            synchronized (IMPACT_RIPPLES) {
                double maxDistSq = (radius + 1.25f) * (radius + 1.25f);
                double centerY = pos.y + CENTER_Y_OFFSET;
                for (int i = IMPACT_RIPPLES.size() - 1; i >= 0; i--) {
                    ImpactRipple rip = IMPACT_RIPPLES.get(i);
                    double rx = rip.x - pos.x;
                    double ry = rip.y - centerY;
                    double rz = rip.z - pos.z;
                    double dSq = rx * rx + ry * ry + rz * rz;
                    if (dSq > 1.0E-4 && dSq <= maxDistSq) {
                        double inv = 1.0 / Math.sqrt(dSq);
                        impactX = (float) (rx * inv);
                        impactY = (float) (ry * inv);
                        impactZ = (float) (rz * inv);
                        impactAge = Mth.clamp(1.0f - (rip.ageSec / IMPACT_DURATION_SEC), 0.0f, 1.0f);
                        break;
                    }
                }
            }

            PREPARED_SHIELDS.add(new PreparedShieldDraw(
                    dx, dy, dz,
                    (float) ((pos.y + 0.08) - camPos.y),
                    (float) ((pos.y + 1.0) - camPos.y),
                    radius, openScale,
                    state.openProgress, state.shockProgress, state.alphaFactor,
                    tint[0], tint[1], tint[2], tint[3],
                    localFirstPerson,
                    impactX, impactY, impactZ, impactAge
            ));
        }

        synchronized (IMPACT_RIPPLES) {
            Iterator<ImpactRipple> ripIt = IMPACT_RIPPLES.iterator();
            while (ripIt.hasNext()) {
                ImpactRipple rip = ripIt.next();
                rip.ageSec += dtSec;
                if (rip.ageSec >= IMPACT_DURATION_SEC) {
                    ripIt.remove();
                }
            }
            preparedHasRipples = !IMPACT_RIPPLES.isEmpty();
        }

        if (PREPARED_SHIELDS.isEmpty() && !preparedHasRipples) {
            return false;
        }
        PREPARED_BASE_VIEW_ROT.set(baseViewRot);
        preparedCamPos = camPos;
        preparedTimeSec = timeSec;
        preparedDtSec = dtSec;
        preparedLocalFirstPerson = mc.options.getCameraType().isFirstPerson();
        return true;
    }

    public static void drawEndMain(GfxBridge.GfxPass pass) {
        if (pass == null || (PREPARED_SHIELDS.isEmpty() && !preparedHasRipples)
                || preparedDomeTex == null || preparedBeamTex == null || preparedCamPos == null) {
            return;
        }
        int sphereIndexCount = SPHERE_QUAD_COUNT * 6;
        int arcIndexCount = ARC_SEGMENTS * 6;
        int ringIndexCount = SHOCK_RING_SEGMENTS * 2 * 6;
        int beamIndexCount = 4 * 6;
        Matrix4f baseViewRot = PREPARED_BASE_VIEW_ROT;
        Vec3 camPos = preparedCamPos;
        float timeSec = preparedTimeSec;
        AbstractTexture domeTex = preparedDomeTex;
        AbstractTexture beamTex = preparedBeamTex;

        pass.bindDefaultUniforms();
        pass.setPipeline(SHIELD_ADDITIVE_PIPELINE.select());

        for (int s = 0; s < PREPARED_SHIELDS.size(); s++) {
            PreparedShieldDraw d = PREPARED_SHIELDS.get(s);
            float rimAlphaFactor = d.alphaFactor() * d.tintA();
            Vector3f impactDir = SCRATCH_IMPACT_DIR.set(d.impactX(), d.impactY(), d.impactZ());

            // A. Per-pixel GPU Fresnel rim-lit main energy sphere (Mode 4 keeps FP center clear; Mode 0 shows full translucent dome in TP)
            if (!d.localFirstPerson() || d.radius() >= 0.95f) {
                SCRATCH_MV.set(baseViewRot)
                        .translate(d.dx(), d.dy(), d.dz())
                        .scale(d.radius());
                float domeMode = d.localFirstPerson() ? 4.0f : 0.0f;
                float domeAlpha = d.localFirstPerson() ? rimAlphaFactor * 0.72f : rimAlphaFactor;
                drawIndexedQuads(
                        pass,
                        staticSphereBuffer,
                        domeTex,
                        SCRATCH_MV,
                        impactDir,
                        packShieldParams(timeSec, domeMode, d.radius(), d.impactAge()),
                        SCRATCH_COLOR.set(d.tintR(), d.tintG(), d.tintB(), domeAlpha),
                        sphereIndexCount
                );
            }

            // B. 3 luminous orbital energy ribbons & subtle terrain perimeter ring (third-person / remote observers)
            if (!d.localFirstPerson()) {
                float arcAlpha = d.alphaFactor() * 0.46f * d.tintA();
                Matrix4f arcParams = packShieldParams(timeSec, 1.0f, d.radius(), 0.0f);
                drawIndexedQuads(
                        pass,
                        swirlArcBufferA,
                        domeTex,
                        SCRATCH_MV.set(baseViewRot)
                                .translate(d.dx(), d.dy(), d.dz())
                                .rotateY(timeSec * 1.15f)
                                .rotateZ(0.24f)
                                .scale(d.radius() * 1.004f),
                        SCRATCH_ZERO,
                        arcParams,
                        SCRATCH_COLOR.set(d.tintR(), d.tintG(), d.tintB(), arcAlpha),
                        arcIndexCount
                );
                drawIndexedQuads(
                        pass,
                        swirlArcBufferB,
                        domeTex,
                        SCRATCH_MV.set(baseViewRot)
                                .translate(d.dx(), d.dy(), d.dz())
                                .rotateY(-timeSec * 0.88f + 2.1f)
                                .rotateX(-0.26f)
                                .scale(d.radius() * 1.006f),
                        SCRATCH_ZERO,
                        arcParams,
                        SCRATCH_COLOR.set(d.tintR(), Math.max(0.25f, d.tintG() * 0.90f), Math.max(0.10f, d.tintB() * 0.72f), arcAlpha * 0.90f),
                        arcIndexCount
                );
                drawIndexedQuads(
                        pass,
                        swirlArcBufferC,
                        domeTex,
                        SCRATCH_MV.set(baseViewRot)
                                .translate(d.dx(), d.dy(), d.dz())
                                .rotateY(timeSec * 0.62f + 4.0f)
                                .rotateX(0.16f)
                                .rotateZ(-0.20f)
                                .scale(d.radius() * 1.003f),
                        SCRATCH_ZERO,
                        arcParams,
                        SCRATCH_COLOR.set(Math.min(1.0f, d.tintR() + 0.05f), Math.min(1.0f, d.tintG() + 0.08f), Math.min(1.0f, d.tintB() + 0.12f), arcAlpha * 0.82f),
                        arcIndexCount
                );

                // Ground boundary halo anchoring the 1.65-block sanctuary dome on grass/terrain
                float groundRingAlpha = d.alphaFactor() * 0.36f * d.tintA();
                SCRATCH_MV.set(baseViewRot)
                        .translate(d.dx(), d.groundDy(), d.dz())
                        .rotateY(-timeSec * 0.45f)
                        .scale(d.radius() * 0.92f);
                drawIndexedQuads(
                        pass,
                        horizontalRingBuffer,
                        domeTex,
                        SCRATCH_MV,
                        SCRATCH_ZERO,
                        packShieldParams(timeSec, 2.0f, d.radius(), 0.0f),
                        SCRATCH_COLOR.set(d.tintR(), d.tintG(), d.tintB(), groundRingAlpha),
                        ringIndexCount
                );

                // C. Ultra-thin crown glint visible only during opening (0.25s) in third-person
                if (d.openProgress() < 0.995f) {
                    float beamFade = (1.0f - d.openProgress()) * d.alphaFactor();
                    SCRATCH_MV.set(baseViewRot)
                            .translate(d.dx(), d.dy() + d.radius() * 0.86f, d.dz())
                            .rotateY(timeSec * 0.85f)
                            .scale(0.08f, 1.15f * Math.min(1.0f, d.openScale()), 0.08f);
                    drawIndexedQuads(
                            pass,
                            centralBeamBuffer,
                            beamTex,
                            SCRATCH_MV,
                            SCRATCH_ZERO,
                            packShieldParams(timeSec, 3.0f, d.radius(), 0.0f),
                            SCRATCH_COLOR.set(1.0f, 0.96f, 0.82f, beamFade),
                            beamIndexCount
                    );
                }
            }

            // D. Horizontal belt-height golden shockwave expanding on activation (third-person / observers only so FP stays clear)
            if (!d.localFirstPerson() && d.shockProgress() < 0.995f) {
                float st = d.shockProgress();
                float shockRadius = Mth.lerp(easeOutCubic(st), 0.35f, 2.80f);
                float shockAlpha = (1.0f - st) * (1.0f - st) * 0.88f;
                SCRATCH_MV.set(baseViewRot)
                        .translate(d.dx(), d.beltDy(), d.dz())
                        .scale(shockRadius);
                drawIndexedQuads(
                        pass,
                        horizontalRingBuffer,
                        domeTex,
                        SCRATCH_MV,
                        SCRATCH_ZERO,
                        packShieldParams(timeSec, 2.0f, d.radius(), 0.0f),
                        SCRATCH_COLOR.set(1.0f, 0.92f, 0.55f, shockAlpha),
                        ringIndexCount
                );
            }
        }
        PREPARED_SHIELDS.clear();

        // 2. Render active 0.3s projectile/mob impact ripple rings at collision coordinates
        if (preparedHasRipples) {
            Matrix4f ringParams = packShieldParams(timeSec, 2.0f, DOME_RADIUS, 0.0f);
            synchronized (IMPACT_RIPPLES) {
                for (int i = 0; i < IMPACT_RIPPLES.size(); i++) {
                    ImpactRipple rip = IMPACT_RIPPLES.get(i);
                    float t = rip.ageSec / IMPACT_DURATION_SEC;
                    float ringRadius = rip.parry
                            ? Mth.lerp(easeOutCubic(t), 0.22f, 1.40f)
                            : Mth.lerp(easeOutCubic(t), 0.14f, 0.85f);
                    float ringAlpha = (1.0f - t) * (rip.parry ? 1.0f : 0.95f);
                    if (preparedLocalFirstPerson && camPos.distanceToSqr(rip.x, rip.y, rip.z) < 2.2 * 2.2) {
                        ringAlpha *= 0.24f;
                    }
                    if (rip.parry) {
                        SCRATCH_COLOR.set(1.0f, 0.992f, 0.961f, ringAlpha);
                    } else {
                        SCRATCH_COLOR.set(1.0f, 0.93f, 0.58f, ringAlpha);
                    }
                    SCRATCH_QUAT.identity().rotationTo(
                            SCRATCH_UP,
                            SCRATCH_NORM.set(rip.nx, rip.ny, rip.nz).normalize()
                    );
                    SCRATCH_MV.set(baseViewRot)
                            .translate((float) (rip.x - camPos.x), (float) (rip.y - camPos.y), (float) (rip.z - camPos.z))
                            .rotate(SCRATCH_QUAT)
                            .scale(ringRadius);
                    drawIndexedQuads(
                            pass,
                            horizontalRingBuffer,
                            domeTex,
                            SCRATCH_MV,
                            SCRATCH_ZERO,
                            ringParams,
                            SCRATCH_COLOR,
                            ringIndexCount
                    );
                }
            }
            preparedHasRipples = false;
        }
    }

    private static int getHeldLanternCharge(Entity holder) {
        if (!(holder instanceof Player player)) {
            return EmberLanternItem.MAX_CHARGE;
        }
        ItemStack useItem = player.getUseItem();
        if (useItem.getItem() instanceof EmberLanternItem) {
            return EmberLanternItem.getCharge(useItem);
        }
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof EmberLanternItem) {
            return EmberLanternItem.getCharge(main);
        }
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof EmberLanternItem) {
            return EmberLanternItem.getCharge(off);
        }
        return EmberLanternItem.MAX_CHARGE;
    }

    private static float[] resolveChargeTint(int charge, float timeSec) {
        int max = Math.max(1, EmberLanternItem.MAX_CHARGE);
        float ratio = charge / (float) max;
        if (ratio > 0.50f) {
            SCRATCH_TINT[0] = 1.0f;
            SCRATCH_TINT[1] = 0.992f;
            SCRATCH_TINT[2] = 0.961f;
            SCRATCH_TINT[3] = 1.0f;
            return SCRATCH_TINT;
        }
        if (ratio >= 0.20f) {
            SCRATCH_TINT[0] = 1.0f;
            SCRATCH_TINT[1] = 0.702f;
            SCRATCH_TINT[2] = 0.0f;
            SCRATCH_TINT[3] = 1.0f;
            return SCRATCH_TINT;
        }
        SCRATCH_TINT[0] = 1.0f;
        SCRATCH_TINT[1] = 0.341f;
        SCRATCH_TINT[2] = 0.133f;
        SCRATCH_TINT[3] = 0.68f + 0.32f * Mth.sin(timeSec * 18.0f);
        return SCRATCH_TINT;
    }

    private static Matrix4f packShieldParams(float timeSec, float mode, float radius, float impactAge) {
        return SCRATCH_PARAMS.identity().setColumn(0, SCRATCH_COL0.set(timeSec, mode, radius, impactAge));
    }

    private static GfxBridge.GfxBuffer buildStaticShieldSphereBuffer() {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(SPHERE_VERTEX_BYTES);
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );

        for (int latIdx = 0; latIdx < SPHERE_LAT_SEGMENTS; latIdx++) {
            float v0 = latIdx / (float) SPHERE_LAT_SEGMENTS;
            float v1 = (latIdx + 1) / (float) SPHERE_LAT_SEGMENTS;
            float theta0 = (v0 - 0.5f) * Mth.PI;
            float theta1 = (v1 - 0.5f) * Mth.PI;

            float ny0 = Mth.sin(theta0);
            float ny1 = Mth.sin(theta1);
            float xz0 = Mth.cos(theta0);
            float xz1 = Mth.cos(theta1);

            for (int lonIdx = 0; lonIdx < SPHERE_LON_SEGMENTS; lonIdx++) {
                float u0 = lonIdx / (float) SPHERE_LON_SEGMENTS;
                float u1 = (lonIdx + 1) / (float) SPHERE_LON_SEGMENTS;
                float phi0 = u0 * Mth.TWO_PI;
                float phi1 = u1 * Mth.TWO_PI;

                float nx00 = xz0 * Mth.cos(phi0);
                float nz00 = xz0 * Mth.sin(phi0);
                float nx10 = xz0 * Mth.cos(phi1);
                float nz10 = xz0 * Mth.sin(phi1);
                float nx11 = xz1 * Mth.cos(phi1);
                float nz11 = xz1 * Mth.sin(phi1);
                float nx01 = xz1 * Mth.cos(phi0);
                float nz01 = xz1 * Mth.sin(phi0);

                // Outward-facing CCW winding
                builder.addVertex(nx00, ny0, nz00).setUv(u0, v0).setColor(255, 255, 255, 255);
                builder.addVertex(nx01, ny1, nz01).setUv(u0, v1).setColor(255, 255, 255, 255);
                builder.addVertex(nx11, ny1, nz11).setUv(u1, v1).setColor(255, 255, 255, 255);
                builder.addVertex(nx10, ny0, nz10).setUv(u1, v0).setColor(255, 255, 255, 255);
            }
        }

        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer(
                    "SecretFire Ak Siper static Fresnel sphere",
                    mesh.vertexBuffer()
            );
        }
    }

    private static void drawIndexedQuads(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxBuffer vertexBuffer,
            AbstractTexture texture,
            Matrix4f modelView,
            Vector3f modelOffset,
            Matrix4f shieldParams,
            Vector4f colorModulator,
            int indexCount
    ) {
        pass.setDynamicTransforms(modelView, colorModulator, modelOffset, shieldParams);
        pass.bindTexture("Sampler0", texture, false);
        pass.setVertexBuffer(0, vertexBuffer);
        pass.setQuadIndexBuffer(indexCount);
        pass.drawIndexed(indexCount, 1, 0, 0, 0);
    }

    private static void ensureGeometryBuilt() {
        if (buffersBuilt) {
            return;
        }
        staticSphereBuffer = buildStaticShieldSphereBuffer();
        swirlArcBufferA = buildSwirlArcBuffer(0.030f, 0.16f, "SecretFire Ak Siper arc A");
        swirlArcBufferB = buildSwirlArcBuffer(0.025f, -0.04f, "SecretFire Ak Siper arc B");
        swirlArcBufferC = buildSwirlArcBuffer(0.022f, 0.30f, "SecretFire Ak Siper arc C");
        horizontalRingBuffer = buildFlatRingBuffer("SecretFire Ak Siper shock/impact ring");
        centralBeamBuffer = buildCrossedBeamBuffer("SecretFire Ak Siper crown beam");
        buffersBuilt = true;
        prewarmStage = Math.max(prewarmStage, 1);
    }

    private static GfxBridge.GfxBuffer buildSwirlArcBuffer(float halfLatWidth, float latCenter, String label) {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                ARC_SEGMENTS * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );

        for (int i = 0; i < ARC_SEGMENTS; i++) {
            float u0 = i / (float) ARC_SEGMENTS;
            float u1 = (i + 1) / (float) ARC_SEGMENTS;
            float phi0 = u0 * Mth.TWO_PI;
            float phi1 = u1 * Mth.TWO_PI;

            // Two-lobed gentle wave along the orbital ribbon + smooth fade along arc phase
            float w0 = 0.5f + 0.5f * Mth.sin(phi0 * 2.0f);
            float w1 = 0.5f + 0.5f * Mth.sin(phi1 * 2.0f);
            int a0 = Mth.clamp(Math.round((0.18f + 0.82f * w0) * 190.0f), 0, 255);
            int a1 = Mth.clamp(Math.round((0.18f + 0.82f * w1) * 190.0f), 0, 255);

            float theta0A = latCenter - halfLatWidth;
            float theta0B = latCenter + halfLatWidth;

            float yA = Mth.sin(theta0A);
            float yB = Mth.sin(theta0B);
            float rA = Mth.cos(theta0A);
            float rB = Mth.cos(theta0B);

            builder.addVertex(rA * Mth.cos(phi0), yA, rA * Mth.sin(phi0)).setUv(u0, 0.0f).setColor(255, 224, 130, a0);
            builder.addVertex(rB * Mth.cos(phi0), yB, rB * Mth.sin(phi0)).setUv(u0, 1.0f).setColor(255, 253, 245, a0);
            builder.addVertex(rB * Mth.cos(phi1), yB, rB * Mth.sin(phi1)).setUv(u1, 1.0f).setColor(255, 253, 245, a1);
            builder.addVertex(rA * Mth.cos(phi1), yA, rA * Mth.sin(phi1)).setUv(u1, 0.0f).setColor(255, 224, 130, a1);
        }

        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer(label, mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildFlatRingBuffer(String label) {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                SHOCK_RING_SEGMENTS * 8 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );
        float inner = 0.72f;
        float outer = 1.00f;
        for (int i = 0; i < SHOCK_RING_SEGMENTS; i++) {
            float u0 = i / (float) SHOCK_RING_SEGMENTS;
            float u1 = (i + 1) / (float) SHOCK_RING_SEGMENTS;
            float phi0 = u0 * Mth.TWO_PI;
            float phi1 = u1 * Mth.TWO_PI;

            float c0 = Mth.cos(phi0);
            float s0 = Mth.sin(phi0);
            float c1 = Mth.cos(phi1);
            float s1 = Mth.sin(phi1);

            builder.addVertex(c0 * inner, 0.0f, s0 * inner).setUv(u0, 0.0f).setColor(255, 253, 245, 20);
            builder.addVertex(c1 * inner, 0.0f, s1 * inner).setUv(u1, 0.0f).setColor(255, 253, 245, 20);
            builder.addVertex(c1 * outer, 0.0f, s1 * outer).setUv(u1, 1.0f).setColor(255, 213, 79, 170);
            builder.addVertex(c0 * outer, 0.0f, s0 * outer).setUv(u0, 1.0f).setColor(255, 213, 79, 170);

            builder.addVertex(c0 * outer, 0.0f, s0 * outer).setUv(u0, 1.0f).setColor(255, 213, 79, 170);
            builder.addVertex(c1 * outer, 0.0f, s1 * outer).setUv(u1, 1.0f).setColor(255, 213, 79, 170);
            builder.addVertex(c1 * inner, 0.0f, s1 * inner).setUv(u1, 0.0f).setColor(255, 253, 245, 20);
            builder.addVertex(c0 * inner, 0.0f, s0 * inner).setUv(u0, 0.0f).setColor(255, 253, 245, 20);
        }
        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer(label, mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildCrossedBeamBuffer(String label) {
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                16 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );

        // Quad 1 front + back (alpha fades 0.15 -> 0.0 upward)
        builder.addVertex(-0.5f, 0.0f, 0.0f).setUv(0.0f, 1.0f).setColor(255, 253, 245, 38);
        builder.addVertex(0.5f, 0.0f, 0.0f).setUv(1.0f, 1.0f).setColor(255, 253, 245, 38);
        builder.addVertex(0.5f, 1.0f, 0.0f).setUv(1.0f, 0.0f).setColor(255, 213, 79, 0);
        builder.addVertex(-0.5f, 1.0f, 0.0f).setUv(0.0f, 0.0f).setColor(255, 213, 79, 0);

        builder.addVertex(-0.5f, 1.0f, 0.0f).setUv(0.0f, 0.0f).setColor(255, 213, 79, 0);
        builder.addVertex(0.5f, 1.0f, 0.0f).setUv(1.0f, 0.0f).setColor(255, 213, 79, 0);
        builder.addVertex(0.5f, 0.0f, 0.0f).setUv(1.0f, 1.0f).setColor(255, 253, 245, 38);
        builder.addVertex(-0.5f, 0.0f, 0.0f).setUv(0.0f, 1.0f).setColor(255, 253, 245, 38);

        // Quad 2 front + back
        builder.addVertex(0.0f, 0.0f, -0.5f).setUv(0.0f, 1.0f).setColor(255, 253, 245, 38);
        builder.addVertex(0.0f, 0.0f, 0.5f).setUv(1.0f, 1.0f).setColor(255, 253, 245, 38);
        builder.addVertex(0.0f, 1.0f, 0.5f).setUv(1.0f, 0.0f).setColor(255, 213, 79, 0);
        builder.addVertex(0.0f, 1.0f, -0.5f).setUv(0.0f, 0.0f).setColor(255, 213, 79, 0);

        builder.addVertex(0.0f, 1.0f, -0.5f).setUv(0.0f, 0.0f).setColor(255, 213, 79, 0);
        builder.addVertex(0.0f, 1.0f, 0.5f).setUv(1.0f, 0.0f).setColor(255, 213, 79, 0);
        builder.addVertex(0.0f, 0.0f, 0.5f).setUv(1.0f, 1.0f).setColor(255, 253, 245, 38);
        builder.addVertex(0.0f, 0.0f, -0.5f).setUv(0.0f, 1.0f).setColor(255, 253, 245, 38);

        try (MeshData mesh = builder.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer(label, mesh.vertexBuffer());
        }
    }

    private static float easeOutBack(float t) {
        float x = Mth.clamp(t, 0.0f, 1.0f);
        float c1 = 1.70158f;
        float c3 = c1 + 1.0f;
        float u = x - 1.0f;
        return Math.max(0.0f, 1.0f + c3 * u * u * u + c1 * u * u);
    }

    private static float easeOutCubic(float t) {
        float clamped = Mth.clamp(t, 0.0f, 1.0f);
        float inv = 1.0f - clamped;
        return 1.0f - inv * inv * inv;
    }

    private static final class ShieldVisualState {
        boolean active;
        float radius;
        float openProgress = 0.0f;
        float shockProgress = 0.0f;
        float alphaFactor = 0.0f;

        ShieldVisualState(boolean active, float radius) {
            this.active = active;
            this.radius = radius;
        }
    }

    private static final class ImpactRipple {
        final double x;
        final double y;
        final double z;
        final float nx;
        final float ny;
        final float nz;
        final boolean parry;
        float ageSec = 0.0f;

        ImpactRipple(double x, double y, double z, float nx, float ny, float nz, boolean parry) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
            this.parry = parry;
        }
    }
}
