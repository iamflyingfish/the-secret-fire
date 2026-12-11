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
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.sound.SecretFireSounds;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.network.AcousticWavePayload;
import com.secretfire.network.MeteorStrikePayload;
import com.secretfire.network.SeekerPulsePayload;
import com.secretfire.network.TrialVisualPayload;
import com.secretfire.particle.SecretFireParticles;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Client-side world visuals for:
 * - Long-arc shooting meteor streaks (MeteorStrikePayload)
 * - Arayici subterranean through-wall ore star beacons (SeekerPulsePayload)
 * - Wrath Trial ash-twilight sky haze & mor-kul altar arena rings (TrialVisualPayload)
 * - Ak Alevin Lutfu subtle behind-shoulder embers & Seyyar Fener warm hand aura
 */
public final class SecretFireWorldVisuals {
    private static final Identifier GLOW_ORB_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/particle/glow_orb.png");
    private static final Identifier STAR_SPARK_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/particle/star_spark.png");

    private static final DualDepthPipeline DEPTH_ADDITIVE_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/world_visual_depth"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader("core/position_tex_color")
                    .fragmentShader("core/position_tex_color")
                    .globals()
                    .projection()
                    .dynamicTransforms()
                    .sampler0()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.ADDITIVE)
                    .build()
    );

    private static final GfxBridge.GfxPipeline XRAY_ADDITIVE_PIPELINE = GfxBridge.pipeline(
                    Identifier.fromNamespaceAndPath("secretfire", "pipeline/seeker_xray"))
            .vertexShader("core/position_tex_color")
            .fragmentShader("core/position_tex_color")
            .globals()
            .projection()
            .dynamicTransforms()
            .sampler0()
            .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
            .topology(GfxBridge.Topology.QUADS)
            .depth(GfxBridge.DepthOp.ALWAYS_PASS, false)
            .cull(false)
            .blend(GfxBridge.BlendMode.ADDITIVE)
            .build();

    private static final int RING_SEGMENTS = 64;
    private static final List<MeteorArc> METEOR_ARCS = new ArrayList<>();
    private static final List<ShockwaveRing> SHOCKWAVE_RINGS = new ArrayList<>();
    private static final List<AcousticWave> ACOUSTIC_WAVES = new ArrayList<>();
    private static final List<SeekerBeacon> SEEKER_BEACONS = new ArrayList<>();

    private static boolean trialActive = false;
    private static boolean hasGrace = false;
    private static BlockPos trialAltarPos = BlockPos.ZERO;
    private static float trialIntensity = 0.0f;
    private static float bossShadowTarget = 0.0f;
    private static float bossShadowIntensity = 0.0f;
    private static float bossShadowFlash = 0.0f;
    private static long bossShadowUntilNanos = 0L;
    private static float visualTimeSec = 0.0f;
    private static long lastRenderNanos = 0L;

    private static GfxBridge.GfxBuffer unitQuadBuffer;
    private static GfxBridge.GfxBuffer meteorRibbonBuffer;
    private static GfxBridge.GfxBuffer arenaRingBuffer;
    private static boolean buffersBuilt = false;
    private static int prewarmStage = 0;
    private static long nextDeadEarthMeteorTick = 0L;
    private static long nextDeadEarthTremorTick = 0L;
    private static int quadThermalAccum = 0;

    // Reusable zero-allocation scratch state (client render / client tick threads)
    private static final BlockPos.MutableBlockPos SCAN_CURSOR = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos NEIGHBOR_CURSOR = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos COLD_CURSOR = new BlockPos.MutableBlockPos();
    private static final Vector3f SCRATCH_EYE_HEAD = new Vector3f();
    private static final Vector3f SCRATCH_EYE_TAIL = new Vector3f();
    private static final Vector3f SCRATCH_DIR = new Vector3f();
    private static final Vector3f SCRATCH_FWD = new Vector3f();
    private static final Vector3f SCRATCH_MID = new Vector3f();
    private static final Vector3f SCRATCH_VIEW = new Vector3f();
    private static final Vector3f SCRATCH_RIGHT = new Vector3f();
    private static final Vector3f SCRATCH_UP = new Vector3f();
    private static final Vector3f SCRATCH_EYE_POS = new Vector3f();
    private static final Vector3f SCRATCH_ZERO_VEC3 = new Vector3f();
    private static final Matrix4f SCRATCH_MV = new Matrix4f();
    private static final Matrix4f SCRATCH_IDENTITY_MAT = new Matrix4f();
    private static final Matrix4f SCRATCH_SHADER_MAT = new Matrix4f();
    private static final Vector4f SCRATCH_COLOR = new Vector4f();
    private static final Quaternionf SCRATCH_ORIENT = new Quaternionf();

    private SecretFireWorldVisuals() {
    }

    /**
     * Staggers VBO creation and shader pipeline compilation across idle ticks.
     */
    public static void prewarmStep() {
        if (prewarmStage >= 2 || !RenderSystem.isOnRenderThread()) {
            return;
        }
        switch (prewarmStage) {
            case 0 -> ensureGeometryBuilt();
            case 1 -> {
                if (!IrisCompat.isShaderPackInUse()) {
                    GfxBridge.prewarmPipeline(DEPTH_ADDITIVE_PIPELINE.vanilla());
                    GfxBridge.prewarmPipeline(XRAY_ADDITIVE_PIPELINE);
                }
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.getTextureManager() != null) {
                    mc.getTextureManager().getTexture(GLOW_ORB_TEX);
                    mc.getTextureManager().getTexture(STAR_SPARK_TEX);
                }
            }
            default -> {
            }
        }
        prewarmStage++;
    }

    public static void reset() {
        METEOR_ARCS.clear();
        SHOCKWAVE_RINGS.clear();
        ACOUSTIC_WAVES.clear();
        SEEKER_BEACONS.clear();
        trialActive = false;
        hasGrace = false;
        trialAltarPos = BlockPos.ZERO;
        trialIntensity = 0.0f;
        lastRenderNanos = 0L;
        nextDeadEarthMeteorTick = 0L;
        nextDeadEarthTremorTick = 0L;
        quadThermalAccum = 0;
    }

    public static void onAcousticWave(AcousticWavePayload payload) {
        if (payload == null) {
            return;
        }
        if (ACOUSTIC_WAVES.size() > 32) {
            ACOUSTIC_WAVES.remove(0);
        }
        ACOUSTIC_WAVES.add(new AcousticWave(
                payload.sx(), payload.sy(), payload.sz(),
                payload.tx(), payload.ty(), payload.tz(),
                payload.hunterEntityId(), 0.0f, 0.44f
        ));
        ACOUSTIC_WAVES.add(new AcousticWave(
                payload.sx(), payload.sy(), payload.sz(),
                payload.tx(), payload.ty(), payload.tz(),
                payload.hunterEntityId(), 0.11f, 0.44f
        ));
    }

    public static void onMeteorStrike(MeteorStrikePayload payload) {
        if (payload == null) {
            return;
        }
        while (METEOR_ARCS.size() >= 8) {
            METEOR_ARCS.remove(0);
        }
        float durationSec = Math.max(1.2f, payload.durationTicks() / 20.0f);
        METEOR_ARCS.add(new MeteorArc(
                payload.startX(), payload.startY(), payload.startZ(),
                payload.endX(), payload.endY(), payload.endZ(),
                durationSec,
                true
        ));
    }

    public static void onSeekerPulse(SeekerPulsePayload payload) {
        if (payload == null) {
            return;
        }
        SEEKER_BEACONS.clear();
        float durationSec = Math.max(2.0f, payload.durationTicks() / 20.0f);
        if (payload.targets() != null) {
            for (BlockPos pos : payload.targets()) {
                SEEKER_BEACONS.add(new SeekerBeacon(pos, durationSec));
            }
        }
    }

    public static void onTrialVisualSync(TrialVisualPayload payload) {
        if (payload == null) {
            return;
        }
        trialActive = payload.trialActive();
        hasGrace = payload.hasGrace();
        if (payload.trialActive() && payload.altarPos() != null && !payload.altarPos().equals(BlockPos.ZERO)) {
            trialAltarPos = payload.altarPos();
        }
    }

    public static float getTrialFogIntensity() {
        return trialIntensity;
    }

    public static void triggerBossShadowAwakening(float shadowIntensity, float goldFlash) {
        bossShadowTarget = Mth.clamp(shadowIntensity, 0.0f, 1.0f);
        bossShadowFlash = Math.max(bossShadowFlash, Mth.clamp(goldFlash, 0.0f, 1.0f));
        bossShadowUntilNanos = System.nanoTime() + 180_000_000L;
    }

    public static float getBossShadowIntensity() {
        return System.nanoTime() <= bossShadowUntilNanos ? bossShadowIntensity : Math.max(0.0f, bossShadowIntensity);
    }

    public static float getBossShadowFlash() {
        return bossShadowFlash;
    }

    public static void tickClient(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null || mc.isPaused()) {
            return;
        }
        trialIntensity = Mth.lerp(0.08f, trialIntensity, trialActive ? 1.0f : 0.0f);
        if (System.nanoTime() > bossShadowUntilNanos) {
            bossShadowTarget = 0.0f;
        }
        bossShadowIntensity = Mth.lerp(bossShadowTarget > bossShadowIntensity ? 0.24f : 0.10f, bossShadowIntensity, bossShadowTarget);
        bossShadowFlash = Math.max(0.0f, bossShadowFlash - 0.08f);

        Player player = mc.player;
        long gameTime = mc.level.getGameTime();
        if (hasGrace && !ClientCosmicVisionState.isActive() && gameTime % 3 == 0) {
            Vec3 look = player.getLookAngle();
            Vec3 flatFwd = new Vec3(look.x, 0.0, look.z);
            if (flatFwd.lengthSqr() < 1.0E-4) {
                flatFwd = new Vec3(0.0, 0.0, 1.0);
            } else {
                flatFwd = flatFwd.normalize();
            }
            Vec3 side = new Vec3(-flatFwd.z, 0.0, flatFwd.x);
            double sideSign = (gameTime / 3) % 2 == 0 ? 1.0 : -1.0;
            Vec3 spawn = player.position()
                    .add(flatFwd.scale(-0.42))
                    .add(side.scale(sideSign * 0.34))
                    .add(0.0, 1.32 + (gameTime % 5) * 0.05, 0.0);
            mc.level.addParticle(ParticleTypes.SMALL_FLAME, spawn.x, spawn.y, spawn.z, 0.0, 0.015, 0.0);
        }

        // Subtle warm breathing spark inside the held third-person Seyyar Fener hand (never floating on chest)
        if (!ClientCosmicVisionState.isActive()
                && !mc.options.getCameraType().isFirstPerson()
                && gameTime % 12 == 0) {
            ItemStack main = player.getMainHandItem();
            ItemStack off = player.getOffhandItem();
            boolean mainLit = main.getItem() instanceof EmberLanternItem && EmberLanternItem.getCharge(main) > 0;
            boolean offLit = off.getItem() instanceof EmberLanternItem && EmberLanternItem.getCharge(off) > 0;
            if (mainLit || offLit) {
                boolean rightArm = (player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT) == mainLit;
                float sideSign = rightArm ? 1.0f : -1.0f;
                float bodyYawRad = player.yBodyRot * net.minecraft.util.Mth.DEG_TO_RAD;
                double fwdX = -net.minecraft.util.Mth.sin(bodyYawRad);
                double fwdZ = net.minecraft.util.Mth.cos(bodyYawRad);
                double rightX = -fwdZ;
                double rightZ = fwdX;
                Vec3 handPos = player.position().add(
                        rightX * (sideSign * 0.38) + fwdX * 0.24,
                        0.72,
                        rightZ * (sideSign * 0.38) + fwdZ * 0.24
                );
                mc.level.addParticle(ParticleTypes.SMOKE, handPos.x, handPos.y, handPos.z, 0.0, 0.012, 0.0);
            }
        }

        if (ClientDeadEarthState.isInDeadEarth() && !ClientCosmicVisionState.isActive()) {
            tickDeadEarthMicroClimate(mc, player, gameTime);
        }
    }

    private static void tickDeadEarthMicroClimate(Minecraft mc, Player player, long gameTime) {
        var rng = mc.level.getRandom();
        boolean rekindled = ClientDeadEarthState.isMainHearthRekindled();
        boolean skyExposed = !ClientDeadEarthState.isSkyCompletelyOccluded();
        int subBiome = ClientDeadEarthState.getCachedSubBiomeId();

        float yawRad = -player.getYRot() * Mth.DEG_TO_RAD;
        double camFwdX = Math.sin(yawRad);
        double camFwdZ = Math.cos(yawRad);
        double camFwdYaw = Math.atan2(camFwdZ, camFwdX);

        // 1. <=24m viewing-cone culled suspended biome atmospheric motes; skipped inside closed shelters
        double windAngle = Math.sin(gameTime * 0.0025) * 0.35 + 0.55;
        double windDirX = Math.cos(windAngle);
        double windDirZ = Math.sin(windAngle);

        int densityMode = com.secretfire.config.SecretFireConfig.get().getParticleDensityMode();
        if (skyExposed) {
            int ambientMod = densityMode == 0 ? 8 : (densityMode == 1 ? 4 : 2);
            int ashSamples = (gameTime % ambientMod == 0)
                    ? (densityMode == 0 ? 1 : (densityMode == 1 ? 2 : (gameTime % 4 == 0 ? 3 : 2)))
                    : 0;
            for (int i = 0; i < ashSamples; i++) {
                double ang = (i == 0 && rng.nextInt(5) == 0)
                        ? rng.nextDouble() * Math.PI * 2.0
                        : camFwdYaw + (rng.nextDouble() - 0.5) * 2.16;
                double maxR = (i == 0 && Math.cos(ang - camFwdYaw) < 0.0) ? 6.0 : 24.0;
                double rad = Math.sqrt(rng.nextDouble()) * maxR;
                double rx = player.getX() + Math.cos(ang) * rad;
                double ry = player.getY() + 0.5 + rng.nextDouble() * 11.0;
                double rz = player.getZ() + Math.sin(ang) * rad;
                double windSpeed = 0.012 + rng.nextDouble() * 0.010;
                if (subBiome == ClientDeadEarthState.SUB_BIOME_FROZEN_METHANE) {
                    var type = (i == 0 && rng.nextInt(3) == 0) ? ParticleTypes.SNOWFLAKE : ParticleTypes.WHITE_ASH;
                    mc.level.addParticle(
                            type, rx, ry, rz,
                            windDirX * windSpeed * 0.75, -0.005, windDirZ * windSpeed * 0.75
                    );
                } else if (subBiome == ClientDeadEarthState.SUB_BIOME_MAGNETIC) {
                    mc.level.addParticle(
                            ColorParticleOption.create(SecretFireParticles.ASH_FLAKE, 0x9C92B8),
                            rx, ry, rz,
                            (rng.nextDouble() - 0.5) * 0.004,
                            (rng.nextDouble() - 0.5) * 0.002 - 0.0015,
                            (rng.nextDouble() - 0.5) * 0.004
                    );
                } else if (subBiome == ClientDeadEarthState.SUB_BIOME_SULFUR_ASH) {
                    mc.level.addParticle(
                            ColorParticleOption.create(SecretFireParticles.ASH_FLAKE, 0xC8A842),
                            rx, ry, rz,
                            windDirX * windSpeed * 0.55, 0.009 + rng.nextDouble() * 0.005, windDirZ * windSpeed * 0.55
                    );
                } else if (subBiome == ClientDeadEarthState.SUB_BIOME_THE_CALDERA) {
                    mc.level.addParticle(
                            ColorParticleOption.create(SecretFireParticles.ASH_FLAKE, 0xA45A4A),
                            rx, ry, rz,
                            windDirX * windSpeed * 0.60, 0.011 + rng.nextDouble() * 0.006, windDirZ * windSpeed * 0.60
                    );
                } else {
                    var ashType = rng.nextInt(5) < (rekindled ? 2 : 3) ? ParticleTypes.WHITE_ASH : ParticleTypes.ASH;
                    mc.level.addParticle(
                            ashType, rx, ry, rz,
                            windDirX * windSpeed + (rng.nextDouble() - 0.5) * 0.004,
                            rng.nextDouble() * 0.006 - 0.002,
                            windDirZ * windSpeed + (rng.nextDouble() - 0.5) * 0.004
                    );
                }
            }

            // 1b. Signature sub-biome microclimate effects within 16m viewing cone
            int microMod = densityMode == 0 ? 6 : (densityMode == 1 ? 4 : 2);
            if (subBiome == ClientDeadEarthState.SUB_BIOME_FROZEN_METHANE) {
                if (gameTime % microMod == 0) {
                    double ang = camFwdYaw + (rng.nextDouble() - 0.5) * 2.05;
                    double rad = 2.5 + rng.nextDouble() * 13.5;
                    double dx = player.getX() + Math.cos(ang) * rad;
                    double dz = player.getZ() + Math.sin(ang) * rad;
                    int surfY = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(dx), Mth.floor(dz));
                    // Cold crystal sparkles aloft
                    mc.level.addParticle(
                            ColorParticleOption.create(SecretFireParticles.STAR_SPARK, rng.nextBoolean() ? 0xA8F2FF : 0xDCF9FF),
                            dx, surfY + 1.2 + rng.nextDouble() * 5.0, dz,
                            (rng.nextDouble() - 0.5) * 0.006, 0.004, (rng.nextDouble() - 0.5) * 0.006
                    );
                    if (densityMode >= 1) {
                        // Low ground-hugging drifting frozen methane vapor
                        mc.level.addParticle(
                                ParticleTypes.CLOUD,
                                dx, surfY + 0.15 + rng.nextDouble() * 0.45, dz,
                                windDirX * 0.022, 0.001, windDirZ * 0.022
                        );
                    }
                }
            } else if (subBiome == ClientDeadEarthState.SUB_BIOME_MAGNETIC) {
                if (gameTime % (densityMode == 0 ? 10 : 5) == 0) {
                    // Occasional violet-blue static magnetic arc sparks flashing on canyon rock walls
                    double ang = camFwdYaw + (rng.nextDouble() - 0.5) * 1.9;
                    double rad = 4.0 + rng.nextDouble() * 13.0;
                    int wx = Mth.floor(player.getX() + Math.cos(ang) * rad);
                    int wz = Mth.floor(player.getZ() + Math.sin(ang) * rad);
                    int wy = Mth.floor(player.getY() + 0.5 + rng.nextDouble() * 6.0);
                    SCAN_CURSOR.set(wx, wy, wz);
                    BlockState bs = mc.level.getBlockState(SCAN_CURSOR);
                    if (!bs.isAir() && !bs.liquid()) {
                        int sparkCount = densityMode == 0 ? 2 : (densityMode == 1 ? 3 : 4);
                        for (int s = 0; s < sparkCount; s++) {
                            double sx = wx + 0.5 + (rng.nextDouble() - 0.5) * 1.1;
                            double sy = wy + 0.5 + (rng.nextDouble() - 0.5) * 1.1;
                            double sz = wz + 0.5 + (rng.nextDouble() - 0.5) * 1.1;
                            mc.level.addParticle(
                                    s == 0 ? ParticleTypes.ELECTRIC_SPARK
                                            : ColorParticleOption.create(SecretFireParticles.STAR_SPARK, (s & 1) == 0 ? 0xA86BFF : 0x6AA8FF),
                                    sx, sy, sz,
                                    (rng.nextDouble() - 0.5) * 0.08, (rng.nextDouble() - 0.5) * 0.08, (rng.nextDouble() - 0.5) * 0.08
                            );
                        }
                    }
                }
            } else if (subBiome == ClientDeadEarthState.SUB_BIOME_SULFUR_ASH) {
                if (gameTime % microMod == 0) {
                    double ang = camFwdYaw + (rng.nextDouble() - 0.5) * 2.05;
                    double rad = 2.0 + rng.nextDouble() * 13.0;
                    double dx = player.getX() + Math.cos(ang) * rad;
                    double dz = player.getZ() + Math.sin(ang) * rad;
                    int surfY = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(dx), Mth.floor(dz));
                    // Rising warm sulfur steam wisps
                    mc.level.addParticle(
                            ParticleTypes.CAMPFIRE_COSY_SMOKE,
                            dx, surfY + 0.15, dz,
                            (rng.nextDouble() - 0.5) * 0.008, 0.028 + rng.nextDouble() * 0.014, (rng.nextDouble() - 0.5) * 0.008
                    );
                    if (densityMode >= 1 && rng.nextInt(3) == 0) {
                        mc.level.addParticle(
                                ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xE4C244),
                                dx, surfY + 0.12, dz,
                                (rng.nextDouble() - 0.5) * 0.015, 0.040 + rng.nextDouble() * 0.025, (rng.nextDouble() - 0.5) * 0.015
                        );
                    }
                }
            } else if (subBiome == ClientDeadEarthState.SUB_BIOME_THE_CALDERA) {
                if (gameTime % 3 == 0) {
                    double ang = camFwdYaw + (rng.nextDouble() - 0.5) * 1.95;
                    double rad = 2.5 + rng.nextDouble() * 13.0;
                    double dx = player.getX() + Math.cos(ang) * rad;
                    double dz = player.getZ() + Math.sin(ang) * rad;
                    int surfY = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(dx), Mth.floor(dz));
                    mc.level.addParticle(
                            ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xD85A2A),
                            dx, surfY + 0.35 + rng.nextDouble() * 2.5, dz,
                            (rng.nextDouble() - 0.5) * 0.010, 0.022 + rng.nextDouble() * 0.014, (rng.nextDouble() - 0.5) * 0.010
                    );
                    if (rng.nextInt(3) == 0) {
                        mc.level.addParticle(
                                ParticleTypes.SMALL_FLAME,
                                dx, surfY + 0.18, dz,
                                (rng.nextDouble() - 0.5) * 0.006, 0.018, (rng.nextDouble() - 0.5) * 0.006
                        );
                    }
                }
            } else if (gameTime % 2 == 0) {
                double ang = camFwdYaw + (rng.nextDouble() - 0.5) * 2.05;
                double rad = 2.0 + rng.nextDouble() * 14.0;
                double dx = player.getX() + Math.cos(ang) * rad;
                double dy = player.getY() + 2.5 + rng.nextDouble() * 6.0;
                double dz = player.getZ() + Math.sin(ang) * rad;
                mc.level.addParticle(
                        ColorParticleOption.create(SecretFireParticles.ASH_FLAKE, 0x8C929C),
                        dx, dy, dz,
                        windDirX * 0.014, -0.008, windDirZ * 0.014
                );
            }
        }

        // 2. Frequent silent high-altitude Kuiper shooting stars (razor-thin distant streaks)
        if (nextDeadEarthMeteorTick == 0L) {
            nextDeadEarthMeteorTick = gameTime + 40L + rng.nextInt(45);
        } else if (gameTime >= nextDeadEarthMeteorTick && METEOR_ARCS.size() < 7) {
            boolean fastGrazer = rng.nextInt(3) != 0;
            boolean twinPair = fastGrazer && rng.nextInt(3) == 0;
            nextDeadEarthMeteorTick = gameTime + (fastGrazer ? (45L + rng.nextInt(50)) : (80L + rng.nextInt(60)));
            double angle = rng.nextDouble() * Math.PI * 2.0;
            double dist = 85.0 + rng.nextDouble() * 55.0;
            double sx = player.getX() + Math.cos(angle) * dist;
            double sz = player.getZ() + Math.sin(angle) * dist;
            double sy = player.getY() + 92.0 + rng.nextDouble() * 28.0;
            double dirAngle = angle + Math.PI * (0.42 + rng.nextDouble() * 0.56);
            double span = 34.0 + rng.nextDouble() * 26.0;
            double ex = sx + Math.cos(dirAngle) * span;
            double ez = sz + Math.sin(dirAngle) * span;
            double ey = sy - (10.0 + rng.nextDouble() * 12.0);
            float durSec = fastGrazer ? (0.65f + rng.nextFloat() * 0.30f) : (0.95f + rng.nextFloat() * 0.35f);
            METEOR_ARCS.add(new MeteorArc(sx, sy, sz, ex, ey, ez, durSec, false));
            if (twinPair && METEOR_ARCS.size() < 8) {
                double offX = -Math.sin(dirAngle) * 4.5;
                double offZ = Math.cos(dirAngle) * 4.5;
                METEOR_ARCS.add(new MeteorArc(sx + offX, sy + 2.0, sz + offZ, ex + offX, ey + 1.8, ez + offZ, durSec + 0.12f, false));
            }
        }

        // 3. Occasional subtle planetary crustal micro-tremors (purely mineral/basalt soundscape, zero wind/chime)
        if (nextDeadEarthTremorTick == 0L) {
            nextDeadEarthTremorTick = gameTime + 320L + rng.nextInt(240);
        } else if (gameTime >= nextDeadEarthTremorTick) {
            nextDeadEarthTremorTick = gameTime + 540L + rng.nextInt(320);
            ClientScreenShake.trigger(0.065f);
            double sx = player.getX() + (rng.nextDouble() - 0.5) * 14.0;
            double sz = player.getZ() + (rng.nextDouble() - 0.5) * 14.0;
            mc.level.playLocalSound(sx, player.getY() - 1.5, sz, SoundEvents.DEEPSLATE_STEP, SoundSource.AMBIENT, 0.20f, 0.48f, false);
            mc.level.playLocalSound(sx, player.getY() - 1.5, sz, SoundEvents.BASALT_BREAK, SoundSource.AMBIENT, 0.13f, 0.52f, false);
            for (int c = 0; c < 10; c++) {
                double px = player.getX() + (rng.nextDouble() - 0.5) * 18.0;
                double pz = player.getZ() + (rng.nextDouble() - 0.5) * 18.0;
                double py = player.getY() + 0.08 + rng.nextDouble() * 0.25;
                mc.level.addParticle(
                        ParticleTypes.ASH,
                        px, py, pz,
                        (rng.nextDouble() - 0.5) * 0.018,
                        0.022 + rng.nextDouble() * 0.020,
                        (rng.nextDouble() - 0.5) * 0.018
                );
            }
        }

        // 4. Staggered 16-block full-parity quadrant scan (zero BlockPos allocations + density-scaled cadence)
        int scanMod = densityMode == 0 ? 10 : (densityMode == 1 ? 6 : 4);
        if (gameTime % scanMod == 0) {
            int baseX = Mth.floor(player.getX());
            int baseY = Mth.floor(player.getY());
            int baseZ = Mth.floor(player.getZ());
            long slot = gameTime / scanMod;
            int quad = (int) (slot & 3L);
            int paritySlot = (int) ((slot >> 2) & 3L);
            int oxParity = paritySlot & 1;
            int ozParity = (paritySlot >> 1) & 1;
            int xStart = ((quad & 1) == 0 ? -16 : 0) + oxParity;
            int xEnd = (quad & 1) == 0 ? -1 : 16;
            int zStart = ((quad & 2) == 0 ? -16 : 0) + ozParity;
            int zEnd = (quad & 2) == 0 ? -1 : 16;

            int thermalHits = 0;
            int steamBudget = densityMode == 0 ? 3 : (densityMode == 1 ? 6 : 10);
            int frostBudget = densityMode == 0 ? 2 : (densityMode == 1 ? 4 : 6);
            int cliffPebbleBudget = densityMode == 0 ? 1 : (densityMode == 1 ? 2 : 3);
            boolean soundPlayed = false;
            for (int dx = xStart; dx <= xEnd; dx += 2) {
                for (int dz = zStart; dz <= zEnd; dz += 2) {
                    int wx = baseX + dx;
                    int wz = baseZ + dz;
                    boolean inViewCone = (dx * dx + dz * dz) <= 16 || (dx * camFwdX + dz * camFwdZ) >= -1.5;
                    int surfY = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz) - 1;
                    for (int passIdx = 0; passIdx < 4; passIdx++) {
                        int y = switch (passIdx) {
                            case 0 -> surfY;
                            case 1 -> surfY - 1;
                            case 2 -> surfY + 1;
                            default -> baseY - 1;
                        };
                        if (passIdx == 3 && Math.abs(y - surfY) <= 1) {
                            continue;
                        }
                        SCAN_CURSOR.set(wx, y, wz);
                        BlockState bs = mc.level.getBlockState(SCAN_CURSOR);
                        boolean lavaSurface = bs.is(Blocks.LAVA);
                        boolean hotVent = bs.is(Blocks.MAGMA_BLOCK) || bs.is(Blocks.SOUL_FIRE) || lavaSurface;
                        boolean warmRock = bs.is(SecretFireBlocks.GEOTHERMAL_VEIN_STONE) || bs.is(Blocks.CRYING_OBSIDIAN);
                        boolean frostPatch = bs.is(SecretFireBlocks.FROST_CRUST) || bs.is(Blocks.PACKED_ICE) || bs.is(Blocks.BLUE_ICE);
                        boolean starIron = bs.is(SecretFireBlocks.EMBER_METEORITE);
                        if (!hotVent && !warmRock && !frostPatch && !starIron) {
                            if (inViewCone && cliffPebbleBudget > 0 && rng.nextInt(32) == 0
                                    && (bs.is(Blocks.BASALT) || bs.is(Blocks.SMOOTH_BASALT) || bs.is(Blocks.DEEPSLATE) || bs.is(Blocks.TUFF))) {
                                int dirIdx = rng.nextInt(4);
                                int offX = dirIdx == 0 ? 1 : (dirIdx == 1 ? -1 : 0);
                                int offZ = dirIdx == 2 ? 1 : (dirIdx == 3 ? -1 : 0);
                                NEIGHBOR_CURSOR.set(wx + offX, y, wz + offZ);
                                if (mc.level.getBlockState(NEIGHBOR_CURSOR).isAir()) {
                                    NEIGHBOR_CURSOR.set(wx + offX, y - 1, wz + offZ);
                                    if (mc.level.getBlockState(NEIGHBOR_CURSOR).isAir()) {
                                        cliffPebbleBudget--;
                                        mc.level.addParticle(
                                                ParticleTypes.ASH,
                                                wx + 0.5 + offX * 0.58,
                                                y + 0.35,
                                                wz + 0.5 + offZ * 0.58,
                                                offX * 0.008, -0.022, offZ * 0.008
                                        );
                                        if (!soundPlayed && rng.nextInt(3) == 0) {
                                            soundPlayed = true;
                                            mc.level.playLocalSound(
                                                    wx + 0.5, y + 0.5, wz + 0.5,
                                                    SoundEvents.DEEPSLATE_STEP, SoundSource.AMBIENT,
                                                    0.09f, 0.48f, false
                                            );
                                        }
                                    }
                                }
                            }
                            continue;
                        }
                        if (hotVent || warmRock) {
                            thermalHits += hotVent ? 3 : 1;
                            if (!inViewCone) {
                                continue;
                            }
                            double ventPulse = Math.sin(gameTime * 0.08 + wx * 0.41 + wz * 0.59);
                            boolean geyserSurge = hotVent && ventPulse > 0.60;
                            if (steamBudget > 0 && rng.nextInt(geyserSurge ? 1 : (hotVent ? 2 : 5)) == 0) {
                                NEIGHBOR_CURSOR.set(wx, y + 1, wz);
                                if (mc.level.getBlockState(NEIGHBOR_CURSOR).isAir()) {
                                    steamBudget--;
                                    if (hotVent) {
                                        // Ground-hugging boiling white steam sheet when cryogenic drizzle hits hot volcanic rock
                                        boolean coldBoundary = isColdSurfaceNeighbor(mc, SCAN_CURSOR);
                                        if (coldBoundary || geyserSurge || rng.nextInt(2) == 0) {
                                            mc.level.addParticle(
                                                    ParticleTypes.CLOUD,
                                                    wx + 0.20 + rng.nextDouble() * 0.60,
                                                    y + 1.02,
                                                    wz + 0.20 + rng.nextDouble() * 0.60,
                                                    (rng.nextDouble() - 0.5) * 0.028,
                                                    0.002,
                                                    (rng.nextDouble() - 0.5) * 0.028
                                            );
                                            if (!soundPlayed && rng.nextInt(6) == 0) {
                                                soundPlayed = true;
                                                mc.level.playLocalSound(
                                                        wx + 0.5, y + 1.0, wz + 0.5,
                                                        SoundEvents.FIRE_EXTINGUISH, SoundSource.AMBIENT,
                                                        0.08f, 1.35f + rng.nextFloat() * 0.30f, false
                                                );
                                            }
                                        }
                                        // Subtle thermal heat-shimmer micro-sparks wavering directly above magma cracks
                                        if (rng.nextInt(5) == 0) {
                                            double heatSway = Math.sin(gameTime * 0.42 + wx) * 0.009;
                                            mc.level.addParticle(
                                                    ParticleTypes.SMALL_FLAME,
                                                    wx + 0.25 + rng.nextDouble() * 0.50,
                                                    y + 1.08 + rng.nextDouble() * 0.45,
                                                    wz + 0.25 + rng.nextDouble() * 0.50,
                                                    heatSway, 0.012, -heatSway
                                            );
                                        }
                                        if (coldBoundary && rng.nextInt(3) == 0) {
                                            mc.level.addParticle(
                                                    ParticleTypes.WHITE_ASH,
                                                    wx + 0.25 + rng.nextDouble() * 0.5,
                                                    y + 1.05,
                                                    wz + 0.25 + rng.nextDouble() * 0.5,
                                                    0.006 + (rng.nextDouble() - 0.5) * 0.006,
                                                    0.018 + rng.nextDouble() * 0.010,
                                                    (rng.nextDouble() - 0.5) * 0.006
                                            );
                                        }
                                        if ((geyserSurge && rng.nextInt(4) == 0) || (!lavaSurface && rng.nextInt(8) == 0)) {
                                            mc.level.addParticle(
                                                    bs.is(Blocks.SOUL_FIRE) ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.SMALL_FLAME,
                                                    wx + 0.3 + rng.nextDouble() * 0.4,
                                                    y + 0.96,
                                                    wz + 0.3 + rng.nextDouble() * 0.4,
                                                    (rng.nextDouble() - 0.5) * 0.004,
                                                    0.008 + rng.nextDouble() * 0.006,
                                                    (rng.nextDouble() - 0.5) * 0.004
                                            );
                                        }
                                        // Suppress phantom BASALT_STEP ambient footsteps over geothermal floor vents
                                    } else {
                                        mc.level.addParticle(
                                                bs.is(Blocks.CRYING_OBSIDIAN) ? ParticleTypes.WHITE_ASH : ParticleTypes.ASH,
                                                wx + 0.2 + rng.nextDouble() * 0.6,
                                                y + 1.04,
                                                wz + 0.2 + rng.nextDouble() * 0.6,
                                                0.0,
                                                0.0055,
                                                0.0
                                        );
                                    }
                                }
                            }
                        } else if (inViewCone && frostPatch && frostBudget > 0 && rng.nextInt(7) == 0) {
                            NEIGHBOR_CURSOR.set(wx, y + 1, wz);
                            if (mc.level.getBlockState(NEIGHBOR_CURSOR).isAir()) {
                                frostBudget--;
                                mc.level.addParticle(
                                        ParticleTypes.WHITE_ASH,
                                        wx + 0.2 + rng.nextDouble() * 0.6,
                                        y + (bs.is(SecretFireBlocks.FROST_CRUST) ? 0.16 : 1.04),
                                        wz + 0.2 + rng.nextDouble() * 0.6,
                                        (rng.nextDouble() - 0.5) * 0.003,
                                        0.0045 + rng.nextDouble() * 0.0035,
                                        (rng.nextDouble() - 0.5) * 0.003
                                );
                            }
                        } else if (inViewCone && starIron && rng.nextInt(7) == 0) {
                            NEIGHBOR_CURSOR.set(wx, y + 1, wz);
                            if (mc.level.getBlockState(NEIGHBOR_CURSOR).isAir()) {
                                mc.level.addParticle(
                                        ParticleTypes.WHITE_ASH,
                                        wx + 0.25 + rng.nextDouble() * 0.5,
                                        y + 1.05,
                                        wz + 0.25 + rng.nextDouble() * 0.5,
                                        0.0,
                                        0.0055,
                                        0.0
                                );
                            }
                        }
                    }
                }
            }
            if (quad == 0) {
                quadThermalAccum = thermalHits;
            } else {
                quadThermalAccum += thermalHits;
            }
            if (quad == 3) {
                float targetWarmth = Mth.clamp(quadThermalAccum / 14.0f, 0.0f, 1.0f);
                ClientDeadEarthState.updateGeothermalWarmth(targetWarmth);
            }
        }
    }

    private static boolean isColdSurfaceNeighbor(Minecraft mc, BlockPos pos) {
        int px = pos.getX();
        int py = pos.getY();
        int pz = pos.getZ();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                COLD_CURSOR.set(px + dx, py, pz + dz);
                BlockState adj = mc.level.getBlockState(COLD_CURSOR);
                if (adj.is(Blocks.PACKED_ICE)
                        || adj.is(Blocks.BLUE_ICE)
                        || adj.is(SecretFireBlocks.FROST_CRUST)
                        || adj.is(SecretFireBlocks.FROZEN_BASALT_REGOLITH)
                        || adj.is(Blocks.BASALT)) {
                    return true;
                }
            }
        }
        return false;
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
     * Stages bolides, meteor trails, shockwaves, trial rings, and seeker beacons into
     * IrisCompat.IrisBatch before the level RenderPass opens when an Iris shader pack is active.
     */
    public static void prepareIrisTranslucentFeatures(CameraRenderState cameraState) {
        if (!IrisCompat.isShaderPackInUse() || ClientCosmicVisionState.isActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || cameraState == null) {
            return;
        }
        if (cameraState.pos == null || cameraState.viewRotationMatrix == null) {
            return;
        }
        float dt = stepVisualClock();
        advanceTimedCollections(dt);
        if (METEOR_ARCS.isEmpty() && SHOCKWAVE_RINGS.isEmpty() && ACOUSTIC_WAVES.isEmpty() && SEEKER_BEACONS.isEmpty() && trialIntensity <= 0.01f) {
            return;
        }

        IrisCompat.IrisBatch batch = IrisCompat.getSharedBatch();
        batch.beginGroup(IrisCompat.GROUP_WORLD_VISUALS);
        Vec3 camPos = cameraState.pos;
        Matrix4f baseViewRot = cameraState.viewRotationMatrix;
        IrisCompat.extractCameraAxes(baseViewRot, SCRATCH_RIGHT, SCRATCH_UP);

        if (!METEOR_ARCS.isEmpty() || !SHOCKWAVE_RINGS.isEmpty() || !ACOUSTIC_WAVES.isEmpty() || trialIntensity > 0.01f) {
            RenderType glowAdd = IrisCompat.particleAdditive(GLOW_ORB_TEX);
            RenderType sparkAdd = IrisCompat.particleAdditive(STAR_SPARK_TEX);
            VertexConsumer glowVc = batch.getBuffer(glowAdd);
            VertexConsumer sparkVc = batch.getBuffer(sparkAdd);
            renderMeteorStreaksIris(glowVc, sparkVc, cameraState, camPos);
            renderShockwaveRingsIris(glowVc, sparkVc, camPos);
            renderAcousticWavesIris(glowVc, camPos);
            renderTrialArenaRingsIris(glowVc, camPos);
            batch.finishSegment();
        }
        if (!SEEKER_BEACONS.isEmpty()) {
            RenderType glowXray = IrisCompat.particleXrayAdditive(GLOW_ORB_TEX);
            RenderType sparkXray = IrisCompat.particleXrayAdditive(STAR_SPARK_TEX);
            renderSeekerBeaconsIris(batch.getBuffer(glowXray), batch.getBuffer(sparkXray), camPos);
            batch.finishSegment();
        }
    }

    private static float stepVisualClock() {
        long now = System.nanoTime();
        if (lastRenderNanos == 0L) {
            lastRenderNanos = now;
        }
        float dt = Mth.clamp((now - lastRenderNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastRenderNanos = now;
        visualTimeSec += dt;
        return dt;
    }

    private static CameraRenderState preparedCameraState;
    private static final Matrix4f PREPARED_BASE_VIEW_ROT = new Matrix4f();
    private static Vec3 preparedCamPos;
    private static AbstractTexture preparedGlowTex;
    private static AbstractTexture preparedSparkTex;
    private static boolean preparedAny = false;

    private static void renderInternal(RenderTarget mainTarget, CameraRenderState cameraState) {
        if (!prepareEndMain(mainTarget, cameraState)) {
            return;
        }
        try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                () -> "SecretFire World Visuals",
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
        preparedGlowTex = null;
        preparedSparkTex = null;
        if (ClientCosmicVisionState.isActive()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mainTarget == null || mainTarget.getColorTextureView() == null || cameraState == null) {
            return false;
        }
        Matrix4f baseViewRot = cameraState.viewRotationMatrix;
        Vec3 camPos = cameraState.pos;
        if (baseViewRot == null || camPos == null) {
            return false;
        }

        float dt = stepVisualClock();
        advanceTimedCollections(dt);
        if (METEOR_ARCS.isEmpty() && SHOCKWAVE_RINGS.isEmpty() && ACOUSTIC_WAVES.isEmpty() && SEEKER_BEACONS.isEmpty() && trialIntensity <= 0.01f) {
            return false;
        }

        ensureGeometryBuilt();
        TextureManager textures = mc.getTextureManager();
        preparedGlowTex = textures.getTexture(GLOW_ORB_TEX);
        preparedSparkTex = textures.getTexture(STAR_SPARK_TEX);
        preparedCameraState = cameraState;
        PREPARED_BASE_VIEW_ROT.set(baseViewRot);
        preparedCamPos = camPos;
        preparedAny = true;
        return true;
    }

    public static void drawEndMain(GfxBridge.GfxPass pass) {
        if (pass == null || !preparedAny || preparedCameraState == null || preparedCamPos == null
                || preparedGlowTex == null || preparedSparkTex == null) {
            return;
        }
        preparedAny = false;
        pass.bindDefaultUniforms();
        if (!METEOR_ARCS.isEmpty() || !SHOCKWAVE_RINGS.isEmpty() || !ACOUSTIC_WAVES.isEmpty() || trialIntensity > 0.01f) {
            pass.setPipeline(DEPTH_ADDITIVE_PIPELINE.select());
            renderMeteorStreaks(pass, preparedCameraState, PREPARED_BASE_VIEW_ROT, preparedCamPos, preparedGlowTex, preparedSparkTex);
            renderShockwaveRings(pass, PREPARED_BASE_VIEW_ROT, preparedCamPos, preparedGlowTex, preparedSparkTex);
            renderAcousticWaves(pass, PREPARED_BASE_VIEW_ROT, preparedCamPos, preparedGlowTex);
            renderTrialArenaRings(pass, PREPARED_BASE_VIEW_ROT, preparedCamPos, preparedGlowTex);
        }
        if (!SEEKER_BEACONS.isEmpty()) {
            pass.setPipeline(XRAY_ADDITIVE_PIPELINE);
            renderSeekerBeacons(pass, PREPARED_BASE_VIEW_ROT, preparedCamPos, preparedSparkTex, preparedGlowTex);
        }
    }

    private static void advanceTimedCollections(float dt) {
        Iterator<MeteorArc> mit = METEOR_ARCS.iterator();
        while (mit.hasNext()) {
            MeteorArc m = mit.next();
            m.ageSec += dt;
            if (m.ageSec >= m.durationSec + 0.45f) {
                mit.remove();
            }
        }
        Iterator<ShockwaveRing> swit = SHOCKWAVE_RINGS.iterator();
        while (swit.hasNext()) {
            ShockwaveRing ring = swit.next();
            ring.ageSec += dt;
            if (ring.ageSec >= ring.durationSec) {
                swit.remove();
            }
        }
        Minecraft mc = Minecraft.getInstance();
        Iterator<AcousticWave> awit = ACOUSTIC_WAVES.iterator();
        while (awit.hasNext()) {
            AcousticWave w = awit.next();
            w.ageSec += dt;
            if (w.ageSec >= w.delaySec + w.durationSec) {
                awit.remove();
                continue;
            }
            if (mc.level != null && w.hunterEntityId >= 0) {
                Entity hunter = mc.level.getEntity(w.hunterEntityId);
                if (hunter != null && hunter.isAlive()) {
                    w.tx = hunter.getX();
                    w.ty = hunter.getEyeY();
                    w.tz = hunter.getZ();
                }
            }
            if (mc.level != null && w.ageSec >= w.delaySec) {
                float p = Mth.clamp((w.ageSec - w.delaySec) / w.durationSec, 0.0f, 1.0f);
                int stepBucket = (int) (p * 4.0f);
                if (stepBucket > w.lastParticleBucket && stepBucket < 4) {
                    w.lastParticleBucket = stepBucket;
                    double px = Mth.lerp(p, w.sx, w.tx);
                    double py = Mth.lerp(p, w.sy, w.ty);
                    double pz = Mth.lerp(p, w.sz, w.tz);
                    mc.level.addParticle(
                            ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0x7AE8FF),
                            px, py, pz,
                            (w.tx - w.sx) * 0.015, (w.ty - w.sy) * 0.015, (w.tz - w.sz) * 0.015
                    );
                }
            }
        }
        Iterator<SeekerBeacon> sit = SEEKER_BEACONS.iterator();
        while (sit.hasNext()) {
            SeekerBeacon b = sit.next();
            b.ageSec += dt;
            if (b.ageSec >= b.durationSec) {
                sit.remove();
            }
        }
    }

    public static boolean hasActiveSkyMeteors() {
        return !METEOR_ARCS.isEmpty();
    }

    /**
     * Computes the unit sky direction and atmospheric scattering intensity of the brightest
     * active meteor or high-energy bolide currently crossing Planet 9's sky.
     */
    public static void fillActiveSkyMeteorLight(Vec3 camPos, Vector4f outDirAndGlow) {
        if (camPos == null) {
            outDirAndGlow.set(0.0f, 0.35f, -0.94f, 0.0f);
            return;
        }
        fillActiveSkyMeteorLight(camPos.x, camPos.y, camPos.z, outDirAndGlow);
    }

    public static void fillActiveSkyMeteorLight(double camX, double camY, double camZ, Vector4f outDirAndGlow) {
        outDirAndGlow.set(0.0f, 0.35f, -0.94f, 0.0f);
        if (METEOR_ARCS.isEmpty()) {
            return;
        }
        float bestGlow = 0.0f;
        float bestX = 0.0f;
        float bestY = 0.35f;
        float bestZ = -0.94f;
        for (int i = 0; i < METEOR_ARCS.size(); i++) {
            MeteorArc arc = METEOR_ARCS.get(i);
            float postWindow = 0.25f;
            if (arc.ageSec > arc.durationSec + postWindow) {
                continue;
            }
            float u = Mth.clamp(arc.ageSec / arc.durationSec, 0.0f, 1.0f);
            float ease = u * (0.30f + 0.70f * u);
            float env = arc.ageSec < arc.durationSec
                    ? Mth.clamp(u / 0.14f, 0.0f, 1.0f)
                    : Mth.clamp(1.0f - (arc.ageSec - arc.durationSec) / postWindow, 0.0f, 1.0f);
            double hx = Mth.lerp(ease, arc.sx, arc.ex);
            double hy = Mth.lerp(ease, arc.sy, arc.ey) + 5.5 * ease * (1.0f - ease);
            double hz = Mth.lerp(ease, arc.sz, arc.ez);
            float dx = (float) (hx - camX);
            float dy = (float) Math.max(4.0, hy - camY);
            float dz = (float) (hz - camZ);
            float distSq = dx * dx + dy * dy + dz * dz;
            if (distSq < 1.0E-4f) {
                continue;
            }
            float baseWeight = arc.isImpactMeteor ? 0.55f : 0.24f;
            float glow = baseWeight * env * (0.55f + 0.45f * Mth.sin(u * Mth.PI));
            if (glow > bestGlow) {
                float inv = 1.0f / Mth.sqrt(distSq);
                bestGlow = glow;
                bestX = dx * inv;
                bestY = dy * inv;
                bestZ = dz * inv;
            }
        }
        outDirAndGlow.set(bestX, bestY, bestZ, Mth.clamp(bestGlow, 0.0f, 1.35f));
    }

    private static void renderMeteorStreaks(
            GfxBridge.GfxPass pass,
            CameraRenderState cameraState,
            Matrix4f baseViewRot,
            Vec3 camPos,
            AbstractTexture glowTex,
            AbstractTexture sparkTex
    ) {
        boolean inDeadEarth = ClientDeadEarthState.isInDeadEarth();
        float fogWave = inDeadEarth ? ClientDeadEarthState.getFogWaveIntensity() : 0.0f;
        float coreAtmoAtten = inDeadEarth ? (1.0f - fogWave * 0.42f) : 1.0f;
        float haloExpand = inDeadEarth ? (1.0f + fogWave * 0.45f) : 1.0f;

        for (MeteorArc arc : METEOR_ARCS) {
            float u = Mth.clamp(arc.ageSec / arc.durationSec, 0.0f, 1.0f);
            float ease = u * (0.30f + 0.70f * u);
            float alpha = arc.ageSec < arc.durationSec
                    ? Mth.clamp(u / 0.12f, 0.0f, 1.0f)
                    : Mth.clamp(1.0f - (arc.ageSec - arc.durationSec) / 0.45f, 0.0f, 1.0f);
            if (alpha <= 0.01f) {
                continue;
            }
            double hx = Mth.lerp(ease, arc.sx, arc.ex);
            double hy = Mth.lerp(ease, arc.sy, arc.ey) + 5.5 * ease * (1.0f - ease);
            double hz = Mth.lerp(ease, arc.sz, arc.ez);

            double vx = arc.ex - arc.sx;
            double vy = arc.ey - arc.sy;
            double vz = arc.ez - arc.sz;
            double len = Math.max(1.0, Math.sqrt(vx * vx + vy * vy + vz * vz));
            vx /= len;
            vy /= len;
            vz /= len;

            double tailLen = arc.isImpactMeteor ? 28.0 : 12.0;
            double tx = hx - vx * tailLen;
            double ty = hy - vy * tailLen;
            double tz = hz - vz * tailLen;

            double boundsExpand = arc.isImpactMeteor ? 8.0 : 3.5;
            if (!IrisCompat.isSpanVisible(cameraState, hx, hy, hz, tx, ty, tz, boundsExpand)) {
                continue;
            }

            baseViewRot.transformPosition((float) (hx - camPos.x), (float) (hy - camPos.y), (float) (hz - camPos.z), SCRATCH_EYE_HEAD);
            baseViewRot.transformPosition((float) (tx - camPos.x), (float) (ty - camPos.y), (float) (tz - camPos.z), SCRATCH_EYE_TAIL);
            baseViewRot.transformDirection((float) vx, (float) vy, (float) vz, SCRATCH_FWD).normalize();
            SCRATCH_DIR.set(SCRATCH_EYE_HEAD).sub(SCRATCH_EYE_TAIL);
            float segLen = SCRATCH_DIR.length();

            if (segLen > 0.05f) {
                SCRATCH_FWD.set(SCRATCH_DIR).div(segLen);
                SCRATCH_MID.set(SCRATCH_EYE_HEAD).add(SCRATCH_EYE_TAIL).mul(0.5f);
                if (SCRATCH_MID.lengthSquared() > 1.0E-4f) {
                    SCRATCH_VIEW.set(SCRATCH_MID).negate().normalize();
                } else {
                    SCRATCH_VIEW.set(0.0f, 0.0f, 1.0f);
                }
                SCRATCH_RIGHT.set(SCRATCH_FWD).cross(SCRATCH_VIEW);
                if (SCRATCH_RIGHT.lengthSquared() < 1.0E-5f) {
                    SCRATCH_RIGHT.set(0.0f, 1.0f, 0.0f);
                } else {
                    SCRATCH_RIGHT.normalize();
                }
                SCRATCH_UP.set(SCRATCH_RIGHT).cross(SCRATCH_FWD).normalize();

                if (inDeadEarth) {
                    // Broad soft gas-scatter sheath around regular sky meteors so they glow through haze
                    float scatterW = (arc.isImpactMeteor ? 6.2f : 1.55f) * haloExpand;
                    setRibbonMv(SCRATCH_MV, SCRATCH_FWD, SCRATCH_RIGHT, SCRATCH_UP, SCRATCH_MID, segLen, scatterW);
                    if (arc.isImpactMeteor) {
                        SCRATCH_COLOR.set(0.96f, 0.54f, 0.24f, alpha * 0.22f);
                    } else {
                        SCRATCH_COLOR.set(0.54f, 0.72f, 0.92f, alpha * 0.16f);
                    }
                    drawRawBuffer(pass, meteorRibbonBuffer, 6, glowTex, SCRATCH_MV, SCRATCH_COLOR);

                    SCRATCH_MV.translation(SCRATCH_EYE_HEAD.x, SCRATCH_EYE_HEAD.y, SCRATCH_EYE_HEAD.z)
                            .scale((arc.isImpactMeteor ? 6.8f : 3.2f) * haloExpand);
                    if (arc.isImpactMeteor) {
                        SCRATCH_COLOR.set(1.00f, 0.62f, 0.28f, alpha * 0.26f);
                    } else {
                        SCRATCH_COLOR.set(0.62f, 0.80f, 0.98f, alpha * 0.20f);
                    }
                    drawRawBuffer(pass, unitQuadBuffer, 6, glowTex, SCRATCH_MV, SCRATCH_COLOR);
                }

                float outerW = arc.isImpactMeteor ? 2.50f : 0.26f;
                float innerW = arc.isImpactMeteor ? 1.05f : 0.08f;

                setRibbonMv(SCRATCH_MV, SCRATCH_FWD, SCRATCH_RIGHT, SCRATCH_UP, SCRATCH_MID, segLen, outerW);
                if (arc.isImpactMeteor) {
                    SCRATCH_COLOR.set(1.0f, 0.54f, 0.14f, alpha * 0.50f * coreAtmoAtten);
                } else {
                    SCRATCH_COLOR.set(0.68f, 0.82f, 0.98f, alpha * 0.34f * coreAtmoAtten);
                }
                drawRawBuffer(pass, meteorRibbonBuffer, 6, glowTex, SCRATCH_MV, SCRATCH_COLOR);

                setRibbonMv(SCRATCH_MV, SCRATCH_FWD, SCRATCH_RIGHT, SCRATCH_UP, SCRATCH_MID, segLen, innerW);
                if (arc.isImpactMeteor) {
                    SCRATCH_COLOR.set(1.0f, 0.94f, 0.74f, alpha * 0.88f * coreAtmoAtten);
                } else {
                    SCRATCH_COLOR.set(0.90f, 0.94f, 1.00f, alpha * 0.72f * coreAtmoAtten);
                }
                drawRawBuffer(pass, meteorRibbonBuffer, 6, glowTex, SCRATCH_MV, SCRATCH_COLOR);

                if (arc.isImpactMeteor) {
                    SCRATCH_MV.translation(SCRATCH_EYE_HEAD.x, SCRATCH_EYE_HEAD.y, SCRATCH_EYE_HEAD.z).scale(3.0f);
                    drawRawBuffer(pass, unitQuadBuffer, 6, glowTex, SCRATCH_MV,
                            SCRATCH_COLOR.set(1.0f, 0.52f, 0.12f, alpha * 0.72f * coreAtmoAtten));
                    SCRATCH_MV.translation(SCRATCH_EYE_HEAD.x, SCRATCH_EYE_HEAD.y, SCRATCH_EYE_HEAD.z).scale(1.25f);
                    drawRawBuffer(pass, unitQuadBuffer, 6, glowTex, SCRATCH_MV,
                            SCRATCH_COLOR.set(1.0f, 0.96f, 0.82f, alpha * coreAtmoAtten));
                }
            }

            // Fragmented plasma + fiery ablation nodes along wake (regular meteors / trial strikes)
            int wakeNodes = 3;
            double nodeSpacing = 5.2;
            for (int seg = 1; seg <= wakeNodes; seg++) {
                float k = seg / (wakeNodes + 0.5f);
                double distBack = seg * nodeSpacing;
                double px = hx - vx * distBack;
                double py = hy - vy * distBack;
                double pz = hz - vz * distBack;
                float segAlpha = alpha * (1.0f - k) * 0.54f * coreAtmoAtten;
                float size = Mth.lerp(k, 1.15f, 0.55f);
                SCRATCH_COLOR.set(1.0f, Mth.lerp(k, 0.88f, 0.48f), Mth.lerp(k, 0.50f, 0.14f), segAlpha);
                drawEyeBillboard(pass, unitQuadBuffer, sparkTex,
                        baseViewRot, camPos, px, py, pz, size, visualTimeSec * 3.0f + seg, SCRATCH_COLOR);
            }

            // Blazing comet head flare (slightly muted when atmospheric haze thickens)
            drawEyeBillboard(pass, unitQuadBuffer, sparkTex, baseViewRot, camPos,
                    hx, hy, hz, 2.15f, visualTimeSec * 4.5f,
                    SCRATCH_COLOR.set(1.0f, 0.96f, 0.86f, alpha * coreAtmoAtten));
        }
    }

    private static void renderMeteorStreaksIris(
            VertexConsumer glowVc,
            VertexConsumer sparkVc,
            CameraRenderState cameraState,
            Vec3 camPos
    ) {
        boolean inDeadEarth = ClientDeadEarthState.isInDeadEarth();
        float fogWave = inDeadEarth ? ClientDeadEarthState.getFogWaveIntensity() : 0.0f;
        float coreAtmoAtten = inDeadEarth ? (1.0f - fogWave * 0.42f) : 1.0f;
        float haloExpand = inDeadEarth ? (1.0f + fogWave * 0.45f) : 1.0f;

        for (MeteorArc arc : METEOR_ARCS) {
            float u = Mth.clamp(arc.ageSec / arc.durationSec, 0.0f, 1.0f);
            float ease = u * (0.30f + 0.70f * u);
            float alpha = arc.ageSec < arc.durationSec
                    ? Mth.clamp(u / 0.12f, 0.0f, 1.0f)
                    : Mth.clamp(1.0f - (arc.ageSec - arc.durationSec) / 0.45f, 0.0f, 1.0f);
            if (alpha <= 0.01f) {
                continue;
            }
            double hx = Mth.lerp(ease, arc.sx, arc.ex);
            double hy = Mth.lerp(ease, arc.sy, arc.ey) + 5.5 * ease * (1.0f - ease);
            double hz = Mth.lerp(ease, arc.sz, arc.ez);

            double vx = arc.ex - arc.sx;
            double vy = arc.ey - arc.sy;
            double vz = arc.ez - arc.sz;
            double len = Math.max(1.0, Math.sqrt(vx * vx + vy * vy + vz * vz));
            vx /= len;
            vy /= len;
            vz /= len;

            double tailLen = arc.isImpactMeteor ? 28.0 : 12.0;
            double tx = hx - vx * tailLen;
            double ty = hy - vy * tailLen;
            double tz = hz - vz * tailLen;

            double boundsExpand = arc.isImpactMeteor ? 8.0 : 3.5;
            if (!IrisCompat.isSpanVisible(cameraState, hx, hy, hz, tx, ty, tz, boundsExpand)) {
                continue;
            }

            float hrx = (float) (hx - camPos.x);
            float hry = (float) (hy - camPos.y);
            float hrz = (float) (hz - camPos.z);
            float trx = (float) (tx - camPos.x);
            float tryY = (float) (ty - camPos.y);
            float trz = (float) (tz - camPos.z);

            SCRATCH_DIR.set(hrx - trx, hry - tryY, hrz - trz);
            float segLen = SCRATCH_DIR.length();
            if (segLen > 0.05f) {
                SCRATCH_FWD.set(SCRATCH_DIR).div(segLen);
                SCRATCH_MID.set(hrx + trx, hry + tryY, hrz + trz).mul(0.5f);
                if (SCRATCH_MID.lengthSquared() > 1.0E-4f) {
                    SCRATCH_VIEW.set(SCRATCH_MID).negate().normalize();
                } else {
                    SCRATCH_VIEW.set(0.0f, 0.0f, 1.0f);
                }
                Vector3f side = SCRATCH_EYE_POS.set(SCRATCH_FWD).cross(SCRATCH_VIEW);
                if (side.lengthSquared() < 1.0E-5f) {
                    side.set(0.0f, 1.0f, 0.0f);
                } else {
                    side.normalize();
                }

                if (inDeadEarth) {
                    float scatterW = (arc.isImpactMeteor ? 6.2f : 1.55f) * haloExpand;
                    if (arc.isImpactMeteor) {
                        emitIrisTaperedStreak(glowVc, hrx, hry, hrz, trx, tryY, trz, side, scatterW, 0.96f, 0.54f, 0.24f, alpha * 0.22f);
                        IrisCompat.emitBillboardQuad(glowVc, hrx, hry, hrz, SCRATCH_RIGHT, SCRATCH_UP,
                                3.4f * haloExpand, 3.4f * haloExpand, 0.0f, 1.00f, 0.62f, 0.28f, Math.max(0.12f, alpha * 0.26f));
                    } else {
                        emitIrisTaperedStreak(glowVc, hrx, hry, hrz, trx, tryY, trz, side, scatterW, 0.54f, 0.72f, 0.92f, alpha * 0.16f);
                        IrisCompat.emitBillboardQuad(glowVc, hrx, hry, hrz, SCRATCH_RIGHT, SCRATCH_UP,
                                1.6f * haloExpand, 1.6f * haloExpand, 0.0f, 0.62f, 0.80f, 0.98f, Math.max(0.12f, alpha * 0.20f));
                    }
                }
                float outerW = arc.isImpactMeteor ? 2.50f : 0.28f;
                float innerW = arc.isImpactMeteor ? 1.05f : 0.10f;
                if (arc.isImpactMeteor) {
                    emitIrisTaperedStreak(glowVc, hrx, hry, hrz, trx, tryY, trz, side, outerW, 1.0f, 0.54f, 0.14f, alpha * 0.50f * coreAtmoAtten);
                    emitIrisTaperedStreak(glowVc, hrx, hry, hrz, trx, tryY, trz, side, innerW, 1.0f, 0.94f, 0.74f, alpha * 0.88f * coreAtmoAtten);
                    IrisCompat.emitBillboardQuad(glowVc, hrx, hry, hrz, SCRATCH_RIGHT, SCRATCH_UP,
                            1.5f, 1.5f, 0.0f, 1.0f, 0.52f, 0.12f, Math.max(0.12f, alpha * 0.72f * coreAtmoAtten));
                    IrisCompat.emitBillboardQuad(glowVc, hrx, hry, hrz, SCRATCH_RIGHT, SCRATCH_UP,
                            0.65f, 0.65f, 0.0f, 1.0f, 0.96f, 0.82f, Math.max(0.12f, alpha * coreAtmoAtten));
                } else {
                    emitIrisTaperedStreak(glowVc, hrx, hry, hrz, trx, tryY, trz, side, outerW, 0.68f, 0.82f, 0.98f, alpha * 0.34f * coreAtmoAtten);
                    emitIrisTaperedStreak(glowVc, hrx, hry, hrz, trx, tryY, trz, side, innerW, 0.90f, 0.94f, 1.00f, alpha * 0.72f * coreAtmoAtten);
                }
            }

            int wakeNodes = 3;
            double nodeSpacing = 5.2;
            for (int seg = 1; seg <= wakeNodes; seg++) {
                float k = seg / (wakeNodes + 0.5f);
                double distBack = seg * nodeSpacing;
                float px = (float) (hx - vx * distBack - camPos.x);
                float py = (float) (hy - vy * distBack - camPos.y);
                float pz = (float) (hz - vz * distBack - camPos.z);
                float rawA = alpha * (1.0f - k) * 0.54f * coreAtmoAtten;
                if (rawA <= 0.02f) {
                    continue;
                }
                float segA = Math.max(0.12f, rawA);
                float gain = rawA / segA;
                float half = Mth.lerp(k, 0.58f, 0.28f);
                float r = 1.0f * gain;
                float g = Mth.lerp(k, 0.82f, 0.42f) * gain;
                float b = Mth.lerp(k, 0.42f, 0.12f) * gain;
                IrisCompat.emitBillboardQuad(sparkVc, px, py, pz, SCRATCH_RIGHT, SCRATCH_UP,
                        half, half, visualTimeSec * 3.0f + seg, r, g, b, segA);
            }

            float headHalf = 1.08f;
            float headAlpha = Math.max(0.12f, alpha * coreAtmoAtten);
            IrisCompat.emitBillboardQuad(sparkVc, hrx, hry, hrz, SCRATCH_RIGHT, SCRATCH_UP,
                    headHalf, headHalf, visualTimeSec * 4.5f, 1.0f, 0.88f, 0.62f, headAlpha);
        }
    }

    private static void emitIrisTaperedStreak(
            VertexConsumer vc,
            float hx, float hy, float hz,
            float tx, float ty, float tz,
            Vector3f side,
            float halfWidth,
            float r, float g, float b, float alpha
    ) {
        if (alpha <= 0.02f) {
            return;
        }
        float safeA = Math.max(0.12f, Mth.clamp(alpha, 0.0f, 1.0f));
        float gain = alpha / safeA;
        float rg = r * gain;
        float gg = g * gain;
        float bg = b * gain;
        float tw = halfWidth * 0.18f;
        float hw = halfWidth * 0.72f;
        IrisCompat.emitParticleVertex(vc, tx - side.x * tw, ty - side.y * tw, tz - side.z * tw, 0.22f, 0.5f, rg * 0.35f, gg * 0.35f, bg * 0.35f, safeA);
        IrisCompat.emitParticleVertex(vc, hx - side.x * hw, hy - side.y * hw, hz - side.z * hw, 0.78f, 0.32f, rg, gg, bg, safeA);
        IrisCompat.emitParticleVertex(vc, hx + side.x * hw, hy + side.y * hw, hz + side.z * hw, 0.78f, 0.68f, rg, gg, bg, safeA);
        IrisCompat.emitParticleVertex(vc, tx + side.x * tw, ty + side.y * tw, tz + side.z * tw, 0.22f, 0.5f, rg * 0.35f, gg * 0.35f, bg * 0.35f, safeA);
    }

    private static void renderShockwaveRingsIris(VertexConsumer glowVc, VertexConsumer sparkVc, Vec3 camPos) {
        for (int i = 0; i < SHOCKWAVE_RINGS.size(); i++) {
            ShockwaveRing ring = SHOCKWAVE_RINGS.get(i);
            float p = Mth.clamp(ring.ageSec / ring.durationSec, 0.0f, 1.0f);
            float easeOutExpo = p >= 1.0f ? 1.0f : 1.0f - (float) Math.pow(2.0, -7.5 * p);
            float dx = (float) (ring.x - camPos.x);
            float dy = (float) (ring.y - camPos.y);
            float dz = (float) (ring.z - camPos.z);
            if (dx * dx + dy * dy + dz * dz > 260.0f * 260.0f) {
                continue;
            }
            if (ring.primary && ring.ageSec < 0.38f) {
                float fp = ring.ageSec / 0.38f;
                float flashAlpha = (1.0f - fp) * (1.0f - fp) * ring.intensity;
                float flashRadius = Mth.lerp(fp, 3.5f, 16.5f) * 0.5f;
                if (flashAlpha > 0.02f) {
                    float a = Math.max(0.12f, flashAlpha);
                    IrisCompat.emitBillboardQuad(glowVc, dx, dy + 1.4f, dz, SCRATCH_RIGHT, SCRATCH_UP,
                            flashRadius, flashRadius, fp * 2.0f, 0.88f, 0.96f, 1.0f, a);
                    IrisCompat.emitBillboardQuad(sparkVc, dx, dy + 1.1f, dz, SCRATCH_RIGHT, SCRATCH_UP,
                            flashRadius * 0.78f, flashRadius * 0.78f, -fp * 3.0f, 1.0f, 0.92f, 0.72f, a);
                }
            }
            float radius = Mth.lerp(easeOutExpo, 1.2f, ring.maxRadius);
            float ringAlpha = (1.0f - p) * (1.0f - p) * (ring.primary ? 0.85f : 0.56f) * ring.intensity;
            if (ringAlpha > 0.02f) {
                emitFlatGroundRingIris(glowVc, dx, dy, dz, radius, radius * 0.16f,
                        ring.primary ? 0.66f : 1.0f, ring.primary ? 0.92f : 0.68f, ring.primary ? 1.0f : 0.28f, ringAlpha);
            }
        }
    }

    private static void renderAcousticWavesIris(VertexConsumer glowVc, Vec3 camPos) {
        if (ACOUSTIC_WAVES.isEmpty()) {
            return;
        }
        Vector3f dir = SCRATCH_DIR;
        Vector3f upRef = SCRATCH_FWD;
        Vector3f uAxis = SCRATCH_RIGHT;
        Vector3f vAxis = SCRATCH_UP;
        for (int i = 0; i < ACOUSTIC_WAVES.size(); i++) {
            AcousticWave w = ACOUSTIC_WAVES.get(i);
            if (w.ageSec < w.delaySec) {
                continue;
            }
            float p = Mth.clamp((w.ageSec - w.delaySec) / w.durationSec, 0.0f, 1.0f);
            float fadeIn = Mth.clamp(p / 0.16f, 0.0f, 1.0f);
            float fadeOut = Mth.clamp((1.0f - p) / 0.30f, 0.0f, 1.0f);
            float alpha = fadeIn * fadeOut * 0.62f;
            if (alpha <= 0.02f) {
                continue;
            }
            double wx = Mth.lerp(p, w.sx, w.tx);
            double wy = Mth.lerp(p, w.sy, w.ty);
            double wz = Mth.lerp(p, w.sz, w.tz);
            float dx = (float) (wx - camPos.x);
            float dy = (float) (wy - camPos.y);
            float dz = (float) (wz - camPos.z);
            if (dx * dx + dy * dy + dz * dz > 64.0f * 64.0f) {
                continue;
            }
            dir.set((float) (w.tx - w.sx), (float) (w.ty - w.sy), (float) (w.tz - w.sz));
            if (dir.lengthSquared() < 1.0E-4f) {
                dir.set(0.0f, 1.0f, 0.0f);
            } else {
                dir.normalize();
            }
            upRef.set(Math.abs(dir.y) < 0.90f ? 0.0f : 1.0f, Math.abs(dir.y) < 0.90f ? 1.0f : 0.0f, 0.0f);
            dir.cross(upRef, uAxis).normalize();
            dir.cross(uAxis, vAxis).normalize();

            float radius = 0.44f + Mth.sin(p * Mth.PI) * 0.72f;
            float band = 0.11f;
            float rIn = Math.max(0.10f, radius - band);
            float rOut = radius + band;
            float safeA = Math.max(0.12f, alpha);
            float gain = alpha / safeA;
            final int segs = 24;
            for (int s = 0; s < segs; s++) {
                float a0 = (s / (float) segs) * Mth.TWO_PI;
                float a1 = ((s + 1) / (float) segs) * Mth.TWO_PI;
                float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
                float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
                float x0i = dx + (uAxis.x * c0 + vAxis.x * s0) * rIn;
                float y0i = dy + (uAxis.y * c0 + vAxis.y * s0) * rIn;
                float z0i = dz + (uAxis.z * c0 + vAxis.z * s0) * rIn;
                float x1i = dx + (uAxis.x * c1 + vAxis.x * s1) * rIn;
                float y1i = dy + (uAxis.y * c1 + vAxis.y * s1) * rIn;
                float z1i = dz + (uAxis.z * c1 + vAxis.z * s1) * rIn;
                float x1o = dx + (uAxis.x * c1 + vAxis.x * s1) * rOut;
                float y1o = dy + (uAxis.y * c1 + vAxis.y * s1) * rOut;
                float z1o = dz + (uAxis.z * c1 + vAxis.z * s1) * rOut;
                float x0o = dx + (uAxis.x * c0 + vAxis.x * s0) * rOut;
                float y0o = dy + (uAxis.y * c0 + vAxis.y * s0) * rOut;
                float z0o = dz + (uAxis.z * c0 + vAxis.z * s0) * rOut;
                IrisCompat.emitParticleVertex(glowVc, x0i, y0i, z0i, 0.5f, 0.35f, 0.42f * gain, 0.92f * gain, 1.0f * gain, safeA);
                IrisCompat.emitParticleVertex(glowVc, x1i, y1i, z1i, 0.5f, 0.35f, 0.42f * gain, 0.92f * gain, 1.0f * gain, safeA);
                IrisCompat.emitParticleVertex(glowVc, x1o, y1o, z1o, 0.5f, 0.65f, 0.42f * gain, 0.92f * gain, 1.0f * gain, safeA);
                IrisCompat.emitParticleVertex(glowVc, x0o, y0o, z0o, 0.5f, 0.65f, 0.42f * gain, 0.92f * gain, 1.0f * gain, safeA);
            }
        }
    }

    private static void renderTrialArenaRingsIris(VertexConsumer glowVc, Vec3 camPos) {
        if (trialIntensity <= 0.01f || trialAltarPos.equals(BlockPos.ZERO)) {
            return;
        }
        float dx = (float) (trialAltarPos.getX() + 0.5 - camPos.x);
        float dy = (float) (trialAltarPos.getY() + 0.12 - camPos.y);
        float dz = (float) (trialAltarPos.getZ() + 0.5 - camPos.z);
        if (dx * dx + dy * dy + dz * dz > 64.0f * 64.0f) {
            return;
        }
        float pulse = 0.88f + 0.12f * Mth.sin(visualTimeSec * 2.6f);
        float alpha = trialIntensity * 0.46f * pulse;
        emitFlatGroundRingIris(glowVc, dx, dy, dz, 6.5f, 0.55f, 0.58f, 0.44f, 0.72f, alpha);
        emitFlatGroundRingIris(glowVc, dx, dy, dz, 11.8f, 0.75f, 0.86f, 0.42f, 0.18f, alpha * 0.72f);
    }

    private static void emitFlatGroundRingIris(
            VertexConsumer vc,
            float cx, float cy, float cz,
            float radius, float bandHalfWidth,
            float r, float g, float b, float alpha
    ) {
        if (alpha <= 0.02f) {
            return;
        }
        float safeA = Math.max(0.12f, Mth.clamp(alpha, 0.0f, 1.0f));
        float gain = alpha / safeA;
        float rIn = Math.max(0.2f, radius - bandHalfWidth);
        float rOut = radius + bandHalfWidth;
        final int segs = 36;
        for (int i = 0; i < segs; i++) {
            float a0 = (i / (float) segs) * Mth.TWO_PI;
            float a1 = ((i + 1) / (float) segs) * Mth.TWO_PI;
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            IrisCompat.emitParticleVertex(vc, cx + c0 * rIn, cy, cz + s0 * rIn, 0.5f, 0.35f, r * gain, g * gain, b * gain, safeA);
            IrisCompat.emitParticleVertex(vc, cx + c1 * rIn, cy, cz + s1 * rIn, 0.5f, 0.35f, r * gain, g * gain, b * gain, safeA);
            IrisCompat.emitParticleVertex(vc, cx + c1 * rOut, cy, cz + s1 * rOut, 0.5f, 0.65f, r * gain, g * gain, b * gain, safeA);
            IrisCompat.emitParticleVertex(vc, cx + c0 * rOut, cy, cz + s0 * rOut, 0.5f, 0.65f, r * gain, g * gain, b * gain, safeA);
        }
    }

    private static void renderSeekerBeaconsIris(VertexConsumer glowVc, VertexConsumer sparkVc, Vec3 camPos) {
        for (int i = 0; i < SEEKER_BEACONS.size(); i++) {
            SeekerBeacon b = SEEKER_BEACONS.get(i);
            float u = Mth.clamp(b.ageSec / b.durationSec, 0.0f, 1.0f);
            float fade = Math.min(Mth.clamp(u / 0.12f, 0.0f, 1.0f), Mth.clamp((1.0f - u) / 0.25f, 0.0f, 1.0f));
            if (fade <= 0.02f) {
                continue;
            }
            float bx = (float) (b.pos.getX() + 0.5 - camPos.x);
            float by = (float) (b.pos.getY() + 0.5 - camPos.y);
            float bz = (float) (b.pos.getZ() + 0.5 - camPos.z);
            float dist = (float) Math.sqrt(bx * bx + by * by + bz * bz);
            float size = Mth.clamp(dist * 0.045f, 0.28f, 0.92f) * 0.5f;
            float pulse = 0.85f + 0.15f * Mth.sin(visualTimeSec * 5.2f + i * 1.1f);
            float safeA = Math.max(0.12f, fade * 0.85f);
            IrisCompat.emitBillboardQuad(glowVc, bx, by, bz, SCRATCH_RIGHT, SCRATCH_UP,
                    size * 0.34f, size * 2.85f * pulse, 0.0f, 1.0f, 0.86f, 0.48f, Math.max(0.12f, fade * 0.42f));
            IrisCompat.emitBillboardQuad(glowVc, bx, by, bz, SCRATCH_RIGHT, SCRATCH_UP,
                    size * 1.35f * pulse, size * 1.35f * pulse, 0.0f, 1.0f, 0.74f, 0.22f, Math.max(0.12f, fade * 0.55f));
            IrisCompat.emitBillboardQuad(sparkVc, bx, by, bz, SCRATCH_RIGHT, SCRATCH_UP,
                    size * pulse, size * pulse, visualTimeSec * 1.4f + i, 1.0f, 0.96f, 0.78f, safeA);
        }
    }

    private static void setRibbonMv(
            Matrix4f out,
            Vector3f fwd,
            Vector3f right,
            Vector3f up,
            Vector3f mid,
            float segLen,
            float width
    ) {
        out.set(
                fwd.x * segLen, fwd.y * segLen, fwd.z * segLen, 0.0f,
                right.x * width, right.y * width, right.z * width, 0.0f,
                up.x, up.y, up.z, 0.0f,
                mid.x, mid.y, mid.z, 1.0f
        );
    }

    private static void renderShockwaveRings(
            GfxBridge.GfxPass pass,
            Matrix4f baseViewRot,
            Vec3 camPos,
            AbstractTexture glowTex,
            AbstractTexture sparkTex
    ) {
        for (int i = 0; i < SHOCKWAVE_RINGS.size(); i++) {
            ShockwaveRing ring = SHOCKWAVE_RINGS.get(i);
            float p = Mth.clamp(ring.ageSec / ring.durationSec, 0.0f, 1.0f);
            float easeOutExpo = p >= 1.0f ? 1.0f : 1.0f - (float) Math.pow(2.0, -7.5 * p);
            float dx = (float) (ring.x - camPos.x);
            float dy = (float) (ring.y - camPos.y);
            float dz = (float) (ring.z - camPos.z);
            if (dx * dx + dy * dy + dz * dz > 260.0f * 260.0f) {
                continue;
            }

            // Brief blinding ground-zero volumetric flash dome during initial 380ms
            if (ring.primary && ring.ageSec < 0.38f) {
                float fp = ring.ageSec / 0.38f;
                float flashAlpha = (1.0f - fp) * (1.0f - fp) * ring.intensity;
                float flashRadius = Mth.lerp(fp, 3.5f, 16.5f);
                drawEyeBillboard(pass, unitQuadBuffer, glowTex, baseViewRot, camPos,
                        ring.x, ring.y + 1.4, ring.z, flashRadius, fp * 2.0f,
                        SCRATCH_COLOR.set(0.88f, 0.96f, 1.00f, flashAlpha * 0.92f));
                drawEyeBillboard(pass, unitQuadBuffer, sparkTex, baseViewRot, camPos,
                        ring.x, ring.y + 1.1, ring.z, flashRadius * 0.78f, -fp * 3.0f,
                        SCRATCH_COLOR.set(1.00f, 0.92f, 0.72f, flashAlpha));
            }

            float radius = Mth.lerp(easeOutExpo, 1.2f, ring.maxRadius);
            float ringAlpha = (1.0f - p) * (1.0f - p) * (ring.primary ? 0.85f : 0.56f) * ring.intensity;
            if (ringAlpha > 0.01f) {
                SCRATCH_MV.set(baseViewRot).translate(dx, dy, dz).scale(radius, 1.0f, radius);
                if (ring.primary) {
                    SCRATCH_COLOR.set(0.66f, 0.92f, 1.00f, ringAlpha);
                } else {
                    SCRATCH_COLOR.set(1.00f, 0.68f, 0.28f, ringAlpha);
                }
                drawRawBuffer(pass, arenaRingBuffer, RING_SEGMENTS * 6, glowTex, SCRATCH_MV, SCRATCH_COLOR);
            }
        }
    }

    private static void renderAcousticWaves(
            GfxBridge.GfxPass pass,
            Matrix4f baseViewRot,
            Vec3 camPos,
            AbstractTexture glowTex
    ) {
        if (ACOUSTIC_WAVES.isEmpty()) {
            return;
        }
        Vector3f dir = SCRATCH_DIR;
        Quaternionf orient = SCRATCH_ORIENT;
        for (int i = 0; i < ACOUSTIC_WAVES.size(); i++) {
            AcousticWave w = ACOUSTIC_WAVES.get(i);
            if (w.ageSec < w.delaySec) {
                continue;
            }
            float p = Mth.clamp((w.ageSec - w.delaySec) / w.durationSec, 0.0f, 1.0f);
            float fadeIn = Mth.clamp(p / 0.16f, 0.0f, 1.0f);
            float fadeOut = Mth.clamp((1.0f - p) / 0.30f, 0.0f, 1.0f);
            float alpha = fadeIn * fadeOut * 0.62f;
            if (alpha <= 0.01f) {
                continue;
            }
            double wx = Mth.lerp(p, w.sx, w.tx);
            double wy = Mth.lerp(p, w.sy, w.ty);
            double wz = Mth.lerp(p, w.sz, w.tz);
            float dx = (float) (wx - camPos.x);
            float dy = (float) (wy - camPos.y);
            float dz = (float) (wz - camPos.z);
            if (dx * dx + dy * dy + dz * dz > 64.0f * 64.0f) {
                continue;
            }
            dir.set((float) (w.tx - w.sx), (float) (w.ty - w.sy), (float) (w.tz - w.sz));
            if (dir.lengthSquared() < 1.0E-4f) {
                dir.set(0.0f, 1.0f, 0.0f);
            } else {
                dir.normalize();
            }
            orient.rotationTo(0.0f, 1.0f, 0.0f, dir.x, dir.y, dir.z);
            float radius = 0.44f + Mth.sin(p * Mth.PI) * 0.72f;
            SCRATCH_MV.set(baseViewRot).translate(dx, dy, dz).rotate(orient).scale(radius, 1.0f, radius);
            SCRATCH_COLOR.set(0.45f, 0.92f, 1.00f, alpha);
            drawRawBuffer(pass, arenaRingBuffer, RING_SEGMENTS * 6, glowTex, SCRATCH_MV, SCRATCH_COLOR);
        }
    }

    private static void renderTrialArenaRings(
            GfxBridge.GfxPass pass,
            Matrix4f baseViewRot,
            Vec3 camPos,
            AbstractTexture glowTex
    ) {
        if (trialIntensity <= 0.01f || trialAltarPos.equals(BlockPos.ZERO)) {
            return;
        }
        float dx = (float) (trialAltarPos.getX() + 0.5 - camPos.x);
        float dy = (float) (trialAltarPos.getY() + 0.12 - camPos.y);
        float dz = (float) (trialAltarPos.getZ() + 0.5 - camPos.z);
        if (dx * dx + dy * dy + dz * dz > 64.0f * 64.0f) {
            return;
        }

        float pulse = 0.88f + 0.12f * Mth.sin(visualTimeSec * 2.6f);
        float alpha = trialIntensity * 0.46f * pulse;
        SCRATCH_MV.set(baseViewRot).translate(dx, dy, dz).rotateY(visualTimeSec * 0.25f).scale(6.5f, 1.0f, 6.5f);
        drawRawBuffer(pass, arenaRingBuffer, RING_SEGMENTS * 6, glowTex, SCRATCH_MV,
                SCRATCH_COLOR.set(0.58f, 0.44f, 0.72f, alpha));

        SCRATCH_MV.set(baseViewRot).translate(dx, dy, dz).rotateY(-visualTimeSec * 0.16f).scale(11.8f, 1.0f, 11.8f);
        drawRawBuffer(pass, arenaRingBuffer, RING_SEGMENTS * 6, glowTex, SCRATCH_MV,
                SCRATCH_COLOR.set(0.86f, 0.42f, 0.18f, alpha * 0.72f));
    }

    private static void renderSeekerBeacons(
            GfxBridge.GfxPass pass,
            Matrix4f baseViewRot,
            Vec3 camPos,
            AbstractTexture sparkTex,
            AbstractTexture glowTex
    ) {
        for (int i = 0; i < SEEKER_BEACONS.size(); i++) {
            SeekerBeacon b = SEEKER_BEACONS.get(i);
            float u = Mth.clamp(b.ageSec / b.durationSec, 0.0f, 1.0f);
            float fade = Math.min(Mth.clamp(u / 0.12f, 0.0f, 1.0f), Mth.clamp((1.0f - u) / 0.25f, 0.0f, 1.0f));
            if (fade <= 0.02f) {
                continue;
            }
            double wx = b.pos.getX() + 0.5;
            double wy = b.pos.getY() + 0.5;
            double wz = b.pos.getZ() + 0.5;
            float dist = (float) Math.sqrt(camPos.distanceToSqr(wx, wy, wz));
            float size = Mth.clamp(dist * 0.045f, 0.28f, 0.92f);
            float pulse = 0.85f + 0.15f * Mth.sin(visualTimeSec * 5.2f + i * 1.1f);

            // Subtle vertical starlight spire so ore depth reads cleanly through stone
            baseViewRot.transformPosition(
                    (float) (wx - camPos.x),
                    (float) (wy - camPos.y),
                    (float) (wz - camPos.z),
                    SCRATCH_EYE_POS
            );
            SCRATCH_MV.translation(SCRATCH_EYE_POS.x, SCRATCH_EYE_POS.y, SCRATCH_EYE_POS.z)
                    .scale(size * 0.34f, size * 2.85f * pulse, 1.0f);
            drawRawBuffer(pass, unitQuadBuffer, 6, glowTex, SCRATCH_MV,
                    SCRATCH_COLOR.set(1.0f, 0.86f, 0.48f, fade * 0.42f));

            drawEyeBillboard(pass, unitQuadBuffer, glowTex, baseViewRot, camPos,
                    wx, wy, wz, size * 1.35f * pulse, 0.0f,
                    SCRATCH_COLOR.set(1.0f, 0.74f, 0.22f, fade * 0.55f));
            drawEyeBillboard(pass, unitQuadBuffer, sparkTex, baseViewRot, camPos,
                    wx, wy, wz, size * pulse, visualTimeSec * 1.4f + i,
                    SCRATCH_COLOR.set(1.0f, 0.96f, 0.78f, fade * 0.85f));
            drawEyeBillboard(pass, unitQuadBuffer, sparkTex, baseViewRot, camPos,
                    wx, wy, wz, size * 0.62f * pulse, -visualTimeSec * 0.9f + 0.785f + i,
                    SCRATCH_COLOR.set(1.0f, 0.99f, 0.92f, fade * 0.58f));
        }
    }

    private static void drawEyeBillboard(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxBuffer buf,
            AbstractTexture tex,
            Matrix4f baseViewRot,
            Vec3 camPos,
            double wx,
            double wy,
            double wz,
            float size,
            float rollRad,
            Vector4f col
    ) {
        baseViewRot.transformPosition(
                (float) (wx - camPos.x),
                (float) (wy - camPos.y),
                (float) (wz - camPos.z),
                SCRATCH_EYE_POS
        );
        SCRATCH_MV.translation(SCRATCH_EYE_POS.x, SCRATCH_EYE_POS.y, SCRATCH_EYE_POS.z).rotateZ(rollRad).scale(size);
        drawRawBuffer(pass, buf, 6, tex, SCRATCH_MV, col);
    }

    private static void drawRawBuffer(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxBuffer buf,
            int indexCount,
            AbstractTexture tex,
            Matrix4f mv,
            Vector4f col
    ) {
        pass.setDynamicTransforms(mv, col, SCRATCH_ZERO_VEC3, SCRATCH_IDENTITY_MAT);
        pass.bindTexture("Sampler0", tex, true);
        pass.setVertexBuffer(0, buf);
        pass.setQuadIndexBuffer(indexCount);
        pass.drawIndexed(indexCount, 1, 0, 0, 0);
    }

    private static void drawProceduralBuffer(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxBuffer buf,
            int indexCount,
            Matrix4f mv,
            Vector4f col,
            float uTime,
            float uMode,
            float uHeat,
            float uCollapse
    ) {
        SCRATCH_SHADER_MAT.identity()
                .m00(uTime)
                .m01(uMode)
                .m02(uHeat)
                .m03(uCollapse);
        pass.setDynamicTransforms(mv, col, SCRATCH_ZERO_VEC3, SCRATCH_SHADER_MAT);
        pass.setVertexBuffer(0, buf);
        pass.setQuadIndexBuffer(indexCount);
        pass.drawIndexed(indexCount, 1, 0, 0, 0);
    }

    private static void ensureGeometryBuilt() {
        if (buffersBuilt) {
            return;
        }
        unitQuadBuffer = buildUnitQuadBuffer();
        meteorRibbonBuffer = buildMeteorRibbonBuffer();
        arenaRingBuffer = buildArenaRingBuffer();
        buffersBuilt = true;
        prewarmStage = Math.max(prewarmStage, 1);
    }

    private static GfxBridge.GfxBuffer buildMeteorRibbonBuffer() {
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize());
        BufferBuilder b = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        // Tapered streak from tail (-0.5, u=0.0) to blazing head (+0.5, u=0.5)
        b.addVertex(-0.5f, -0.14f, 0.0f).setUv(0.0f, 0.0f).setColor(255, 130, 30, 12);
        b.addVertex(0.5f, -0.50f, 0.0f).setUv(0.5f, 0.0f).setColor(255, 250, 225, 255);
        b.addVertex(0.5f, 0.50f, 0.0f).setUv(0.5f, 1.0f).setColor(255, 250, 225, 255);
        b.addVertex(-0.5f, 0.14f, 0.0f).setUv(0.0f, 1.0f).setColor(255, 130, 30, 12);
        try (MeshData mesh = b.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Meteor Ribbon", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildUnitQuadBuffer() {
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize());
        BufferBuilder b = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        b.addVertex(-0.5f, -0.5f, 0.0f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        b.addVertex(0.5f, -0.5f, 0.0f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);
        b.addVertex(0.5f, 0.5f, 0.0f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        b.addVertex(-0.5f, 0.5f, 0.0f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        try (MeshData mesh = b.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire World Quad", mesh.vertexBuffer());
        }
    }

    private static GfxBridge.GfxBuffer buildArenaRingBuffer() {
        ByteBufferBuilder bb = GfxBridge.borrowScratchByteBuffer(RING_SEGMENTS * 4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize());
        BufferBuilder b = GfxBridge.newBufferBuilder(bb, GfxBridge.Topology.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        float innerR = 0.94f;
        float outerR = 1.00f;
        for (int i = 0; i < RING_SEGMENTS; i++) {
            float a0 = (i / (float) RING_SEGMENTS) * Mth.TWO_PI;
            float a1 = ((i + 1) / (float) RING_SEGMENTS) * Mth.TWO_PI;
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            b.addVertex(c0 * innerR, 0.0f, s0 * innerR).setUv(0.25f, 0.25f).setColor(255, 255, 255, 255);
            b.addVertex(c0 * outerR, 0.0f, s0 * outerR).setUv(0.75f, 0.25f).setColor(255, 255, 255, 255);
            b.addVertex(c1 * outerR, 0.0f, s1 * outerR).setUv(0.75f, 0.75f).setColor(255, 255, 255, 255);
            b.addVertex(c1 * innerR, 0.0f, s1 * innerR).setUv(0.25f, 0.75f).setColor(255, 255, 255, 255);
        }
        try (MeshData mesh = b.buildOrThrow()) {
            return GfxBridge.createStaticVertexBuffer("SecretFire Trial Ring", mesh.vertexBuffer());
        }
    }

    private static final class MeteorArc {
        final double sx, sy, sz;
        final double ex, ey, ez;
        final float durationSec;
        final boolean isImpactMeteor;
        float ageSec = 0.0f;

        MeteorArc(double sx, double sy, double sz, double ex, double ey, double ez, float durationSec, boolean isImpactMeteor) {
            this.sx = sx;
            this.sy = sy;
            this.sz = sz;
            this.ex = ex;
            this.ey = ey;
            this.ez = ez;
            this.durationSec = durationSec;
            this.isImpactMeteor = isImpactMeteor;
        }
    }

    private static final class ShockwaveRing {
        final double x, y, z;
        final float maxRadius;
        final float durationSec;
        final boolean primary;
        final float intensity;
        float ageSec = 0.0f;

        ShockwaveRing(double x, double y, double z, float maxRadius, float durationSec, boolean primary, float intensity) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.maxRadius = maxRadius;
            this.durationSec = durationSec;
            this.primary = primary;
            this.intensity = intensity;
        }
    }

    private static final class AcousticWave {
        final double sx, sy, sz;
        double tx, ty, tz;
        final int hunterEntityId;
        final float delaySec;
        final float durationSec;
        float ageSec = 0.0f;
        int lastParticleBucket = -1;

        AcousticWave(double sx, double sy, double sz, double tx, double ty, double tz,
                     int hunterEntityId, float delaySec, float durationSec) {
            this.sx = sx;
            this.sy = sy;
            this.sz = sz;
            this.tx = tx;
            this.ty = ty;
            this.tz = tz;
            this.hunterEntityId = hunterEntityId;
            this.delaySec = delaySec;
            this.durationSec = durationSec;
        }
    }

    private static final class SeekerBeacon {
        final BlockPos pos;
        final float durationSec;
        float ageSec = 0.0f;

        SeekerBeacon(BlockPos pos, float durationSec) {
            this.pos = pos.immutable();
            this.durationSec = durationSec;
        }
    }
}
