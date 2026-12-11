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
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Spawns and renders pooled 16x16 textured 3D mini-voxel ground shards that erupt around
 * boss overhead slam points, briefly stall near apex, and sink cleanly back into the earth.
 */
public final class TectonicDebrisManager {
    private static final int MAX_ACTIVE_SHARDS = 72;
    private static final int FACES_PER_CUBE = 6;
    private static final int VERTS_PER_CUBE = FACES_PER_CUBE * 4;
    private static final int VERTEX_SIZE = DefaultVertexFormat.ENTITY.getVertexSize();
    private static final int BUFFER_CAPACITY_BYTES = MAX_ACTIVE_SHARDS * VERTS_PER_CUBE * VERTEX_SIZE;

    private static final DualDepthPipeline DEBRIS_CUTOUT_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/tectonic_debris"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader("core/entity")
                    .fragmentShader("core/entity")
                    .globals()
                    .projection()
                    .dynamicTransforms()
                    .fog()
                    .sampler0()
                    .sampler2()
                    .vertexFormat(DefaultVertexFormat.ENTITY)
                    .topology(GfxBridge.Topology.QUADS)
                    .shaderDefine("ALPHA_CUTOUT", 0.1f)
                    .shaderDefine("NO_OVERLAY")
                    .shaderDefine("NO_CARDINAL_LIGHTING")
                    .depth(depthOp, true)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.DEFAULT)
                    .build()
    );

    private static final List<DebrisShard> ACTIVE_SHARDS = new ArrayList<>(MAX_ACTIVE_SHARDS);
    private static final Set<Identifier> SCRATCH_ATLASES = new LinkedHashSet<>(2);
    private static final List<AtlasBatch> SCRATCH_BATCHES = new ArrayList<>(2);
    private static final Matrix4f SCRATCH_MV = new Matrix4f();
    private static final Matrix4f SCRATCH_IDENTITY = new Matrix4f();
    private static final Vector4f SCRATCH_COLOR = new Vector4f(1.0f, 1.0f, 1.0f, 1.0f);
    private static final Vector3f SCRATCH_ZERO = new Vector3f();
    private static GfxBridge.GfxSlice preparedVertexSlice;
    private static int prewarmStage = 0;
    private static long lastRenderNanos = 0L;
    private static int preparedMaxBatchIndexCount = 0;
    private static final Matrix4f PREPARED_BASE_VIEW_ROT = new Matrix4f();

    private TectonicDebrisManager() {
    }

    public static void registerIrisMapping() {
        DEBRIS_CUTOUT_PIPELINE.forEach(IrisCompat::registerDebrisPipelineMapping);
    }

    public static void prewarmStep() {
        if (prewarmStage >= 1 || !RenderSystem.isOnRenderThread()) {
            return;
        }
        registerIrisMapping();
        if (!IrisCompat.isShaderPackInUse()) {
            GfxBridge.prewarmPipeline(DEBRIS_CUTOUT_PIPELINE.vanilla());
        }
        prewarmStage = 1;
    }

    public static void spawnGroundEruption(double x, double y, double z, int blockStateId, float intensity) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc != null ? mc.level : null;
        if (level == null) {
            return;
        }

        BlockState ground = resolveGroundState(level, x, y, z, blockStateId);
        TextureAtlasSprite sprite = resolveParticleSprite(mc, ground);
        if (sprite == null) {
            return;
        }

        int tintRgb = resolveBlockTintRgb(mc, level, ground, BlockPos.containing(x, y - 0.5, z));
        RandomSource rng = level.getRandom();
        float clampedIntensity = intensity > 0.01f ? Mth.clamp(intensity, 0.65f, 1.4f) : 1.0f;
        int count = Mth.clamp(10 + rng.nextInt(5) + (clampedIntensity > 1.15f ? 1 : 0), 10, 14);

        while (ACTIVE_SHARDS.size() + count > MAX_ACTIVE_SHARDS && !ACTIVE_SHARDS.isEmpty()) {
            ACTIVE_SHARDS.remove(0);
        }

        double baseAngleOffset = rng.nextDouble() * Mth.TWO_PI;
        for (int i = 0; i < count; i++) {
            double angle = baseAngleOffset + (i / (double) count) * Mth.TWO_PI + (rng.nextDouble() - 0.5) * 0.48;
            float radius = 1.2f + rng.nextFloat() * 2.8f;
            double sx = x + Math.cos(angle) * radius;
            double sz = z + Math.sin(angle) * radius;
            double groundY = snapSurfaceY(level, sx, y, sz);

            float size = 0.22f + rng.nextFloat() * 0.16f;
            float radialBoost = 1.0f - Mth.clamp((radius - 1.2f) / 2.8f, 0.0f, 0.55f);
            float peakOffset = (0.14f + rng.nextFloat() * 0.34f) * (0.75f + 0.25f * clampedIntensity) * radialBoost;

            float riseSec = 0.11f + rng.nextFloat() * 0.06f;
            float stallSec = 0.12f + rng.nextFloat() * 0.16f;
            float sinkSec = 0.65f + rng.nextFloat() * 0.30f;

            float yaw = rng.nextFloat() * Mth.TWO_PI;
            float pitch = (rng.nextFloat() - 0.5f) * 1.15f;
            float roll = (rng.nextFloat() - 0.5f) * 1.15f;

            ACTIVE_SHARDS.add(new DebrisShard(
                    sx,
                    groundY,
                    sz,
                    size,
                    peakOffset,
                    riseSec,
                    stallSec,
                    sinkSec,
                    yaw,
                    pitch,
                    roll,
                    (rng.nextFloat() - 0.5f) * 0.45f,
                    sprite,
                    tintRgb
            ));
        }
    }

    public static void tickClient(Minecraft client) {
        if (ACTIVE_SHARDS.isEmpty() || client == null || client.level == null) {
            return;
        }
        long now = System.nanoTime();
        Iterator<DebrisShard> it = ACTIVE_SHARDS.iterator();
        while (it.hasNext()) {
            DebrisShard shard = it.next();
            if ((now - shard.spawnNanos) / 1_000_000_000.0f >= shard.totalDurationSec + 0.15f) {
                it.remove();
            }
        }
    }

    public static void onEndMain(LevelRenderContext context) {
        if (!prepareEndMain(
                GfxBridge.mainRenderTarget(context),
                context.levelState().cameraRenderState.pos,
                context.levelState().cameraRenderState.viewRotationMatrix
        )) {
            return;
        }
        RenderTarget mainTarget = GfxBridge.mainRenderTarget(context);
        try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(
                () -> "SecretFire Tectonic Debris",
                mainTarget,
                true
        )) {
            if (pass != null) {
                drawEndMain(pass);
            }
        }
    }

    public static boolean prepareEndMain(RenderTarget mainTarget, Vec3 camPos, Matrix4f baseViewRot) {
        preparedVertexSlice = null;
        preparedMaxBatchIndexCount = 0;
        if (IrisCompat.isRenderingShadowPass()) {
            return false;
        }
        registerIrisMapping();
        if (ACTIVE_SHARDS.isEmpty() || ClientCosmicVisionState.isActive()) {
            lastRenderNanos = 0L;
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc != null ? mc.level : null;
        if (level == null || !IrisCompat.isRenderTargetValid(mainTarget)) {
            return false;
        }
        if (camPos == null || baseViewRot == null) {
            return false;
        }

        long now = System.nanoTime();
        if (lastRenderNanos == 0L) {
            lastRenderNanos = now;
        }
        float dt = Mth.clamp((now - lastRenderNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastRenderNanos = now;

        Iterator<DebrisShard> it = ACTIVE_SHARDS.iterator();
        while (it.hasNext()) {
            DebrisShard shard = it.next();
            if (!mc.isPaused()) {
                shard.ageSec += dt;
            }
            if (shard.ageSec >= shard.totalDurationSec) {
                it.remove();
            }
        }
        if (ACTIVE_SHARDS.isEmpty()) {
            return false;
        }

        SCRATCH_ATLASES.clear();
        for (DebrisShard shard : ACTIVE_SHARDS) {
            SCRATCH_ATLASES.add(shard.atlasLocation);
        }

        SCRATCH_BATCHES.clear();
        int totalCubes = 0;
        int maxBatchIndexCount = 0;

        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                Math.min(MAX_ACTIVE_SHARDS, ACTIVE_SHARDS.size()) * VERTS_PER_CUBE * VERTEX_SIZE
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.ENTITY
        );
        for (Identifier atlasId : SCRATCH_ATLASES) {
            AbstractTexture atlasTex = mc.getTextureManager().getTexture(atlasId);
            if (atlasTex == null) {
                continue;
            }
            int batchStartCube = totalCubes;
            int batchCubes = 0;
            for (DebrisShard shard : ACTIVE_SHARDS) {
                if (!shard.atlasLocation.equals(atlasId) || totalCubes >= MAX_ACTIVE_SHARDS) {
                    continue;
                }
                if (emitShardCube(builder, level, camPos, shard)) {
                    batchCubes++;
                    totalCubes++;
                }
            }
            if (batchCubes > 0) {
                int indexCount = batchCubes * FACES_PER_CUBE * 6;
                maxBatchIndexCount = Math.max(maxBatchIndexCount, indexCount);
                SCRATCH_BATCHES.add(new AtlasBatch(atlasTex, batchStartCube * VERTS_PER_CUBE, indexCount));
            }
        }
        if (totalCubes == 0 || SCRATCH_BATCHES.isEmpty()) {
            GfxBridge.discardScratchBuilder(builder);
            return false;
        }
        try (MeshData mesh = builder.buildOrThrow()) {
            java.nio.ByteBuffer vertexData = mesh.vertexBuffer();
            if (vertexData.remaining() <= 0) {
                return false;
            }
            preparedVertexSlice = GfxBridge.uploadTransientVertexBuffer(
                    "SecretFire Tectonic Debris VBO",
                    vertexData,
                    VERTEX_SIZE
            );
        }
        if (preparedVertexSlice == null) {
            return false;
        }
        preparedMaxBatchIndexCount = maxBatchIndexCount;
        PREPARED_BASE_VIEW_ROT.set(baseViewRot);
        return true;
    }

    public static void drawEndMain(GfxBridge.GfxPass pass) {
        GfxBridge.GfxSlice vertexSlice = preparedVertexSlice;
        preparedVertexSlice = null;
        if (pass == null || vertexSlice == null || SCRATCH_BATCHES.isEmpty()) {
            return;
        }
        pass.bindDefaultUniforms();
        pass.setPipeline(DEBRIS_CUTOUT_PIPELINE.select());
        pass.setDynamicTransforms(SCRATCH_MV.set(PREPARED_BASE_VIEW_ROT), SCRATCH_COLOR, SCRATCH_ZERO, SCRATCH_IDENTITY);
        pass.bindLightmap("Sampler2");
        pass.setVertexBuffer(0, vertexSlice);
        pass.setQuadIndexBuffer(preparedMaxBatchIndexCount);

        for (int i = 0; i < SCRATCH_BATCHES.size(); i++) {
            AtlasBatch batch = SCRATCH_BATCHES.get(i);
            pass.bindTexture("Sampler0", batch.texture(), false);
            pass.drawIndexed(batch.indexCount(), 1, 0, batch.baseVertex(), 0);
        }
    }

    public static void reset() {
        ACTIVE_SHARDS.clear();
        lastRenderNanos = 0L;
    }

    private record AtlasBatch(AbstractTexture texture, int baseVertex, int indexCount) {
    }

    private static boolean emitShardCube(
            BufferBuilder builder,
            ClientLevel level,
            Vec3 camPos,
            DebrisShard shard
    ) {
        float yWorld = computeShardY(shard);
        float half = shard.size * 0.5f;
        float cx = (float) (shard.x - camPos.x);
        float cy = (float) (yWorld - camPos.y);
        float cz = (float) (shard.z - camPos.z);

        // Quick distance cull beyond 64 blocks
        if ((cx * cx + cy * cy + cz * cz) > 64.0f * 64.0f) {
            return false;
        }

        float riseK = Mth.clamp(shard.ageSec / shard.riseDurationSec, 0.0f, 1.0f);
        float settleTilt = shard.tiltVelocity * easeOutCubic(riseK);

        Quaternionf rot = new Quaternionf()
                .rotateY(shard.yaw)
                .rotateX(shard.pitch + settleTilt)
                .rotateZ(shard.roll - settleTilt * 0.6f);

        BlockPos lightPos = BlockPos.containing(shard.x, shard.groundY + 0.55, shard.z);
        int packedLight = level.isLoaded(lightPos)
                ? GfxBridge.lightCoords(level, lightPos)
                : LightCoordsUtil.FULL_SKY;

        float baseR = ((shard.tintRgb >> 16) & 0xFF) / 255.0f;
        float baseG = ((shard.tintRgb >> 8) & 0xFF) / 255.0f;
        float baseB = (shard.tintRgb & 0xFF) / 255.0f;

        float u0 = shard.sprite.getU0();
        float u1 = shard.sprite.getU1();
        float v0 = shard.sprite.getV0();
        float v1 = shard.sprite.getV1();

        Vector3f[] corners = new Vector3f[]{
                transformCorner(rot, -half, -half, -half, cx, cy, cz), // 0: L B Back
                transformCorner(rot,  half, -half, -half, cx, cy, cz), // 1: R B Back
                transformCorner(rot,  half,  half, -half, cx, cy, cz), // 2: R T Back
                transformCorner(rot, -half,  half, -half, cx, cy, cz), // 3: L T Back
                transformCorner(rot, -half, -half,  half, cx, cy, cz), // 4: L B Front
                transformCorner(rot,  half, -half,  half, cx, cy, cz), // 5: R B Front
                transformCorner(rot,  half,  half,  half, cx, cy, cz), // 6: R T Front
                transformCorner(rot, -half,  half,  half, cx, cy, cz)  // 7: L T Front
        };

        // +Y Top
        emitFace(builder, corners[3], corners[2], corners[6], corners[7], rot, 0.0f, 1.0f, 0.0f,
                u0, v0, u1, v1, 1.00f, baseR, baseG, baseB, packedLight);
        // -Y Bottom
        emitFace(builder, corners[4], corners[5], corners[1], corners[0], rot, 0.0f, -1.0f, 0.0f,
                u0, v0, u1, v1, 0.52f, baseR, baseG, baseB, packedLight);
        // -Z North
        emitFace(builder, corners[1], corners[0], corners[3], corners[2], rot, 0.0f, 0.0f, -1.0f,
                u0, v0, u1, v1, 0.82f, baseR, baseG, baseB, packedLight);
        // +Z South
        emitFace(builder, corners[4], corners[5], corners[6], corners[7], rot, 0.0f, 0.0f, 1.0f,
                u0, v0, u1, v1, 0.82f, baseR, baseG, baseB, packedLight);
        // -X West
        emitFace(builder, corners[0], corners[4], corners[7], corners[3], rot, -1.0f, 0.0f, 0.0f,
                u0, v0, u1, v1, 0.68f, baseR, baseG, baseB, packedLight);
        // +X East
        emitFace(builder, corners[5], corners[1], corners[2], corners[6], rot, 1.0f, 0.0f, 0.0f,
                u0, v0, u1, v1, 0.68f, baseR, baseG, baseB, packedLight);

        return true;
    }

    private static float computeShardY(DebrisShard shard) {
        float startY = (float) shard.groundY - 0.35f;
        float peakY = (float) shard.groundY + shard.peakOffset;
        float endY = (float) shard.groundY - shard.size - 0.12f;

        float t = shard.ageSec;
        if (t <= shard.riseDurationSec) {
            float k = Mth.clamp(t / shard.riseDurationSec, 0.0f, 1.0f);
            return Mth.lerp(easeOutBack(k), startY, peakY);
        }
        float tAfterRise = t - shard.riseDurationSec;
        if (tAfterRise <= shard.stallDurationSec) {
            float k = Mth.clamp(tAfterRise / shard.stallDurationSec, 0.0f, 1.0f);
            float settle = easeInOutSine(k) * 0.035f;
            return peakY - settle;
        }
        float tSink = tAfterRise - shard.stallDurationSec;
        float k = Mth.clamp(tSink / shard.sinkDurationSec, 0.0f, 1.0f);
        return Mth.lerp(easeInCubic(k), peakY - 0.035f, endY);
    }

    private static Vector3f transformCorner(
            Quaternionf rot,
            float lx,
            float ly,
            float lz,
            float cx,
            float cy,
            float cz
    ) {
        Vector3f v = new Vector3f(lx, ly, lz).rotate(rot);
        v.add(cx, cy, cz);
        return v;
    }

    private static void emitFace(
            BufferBuilder builder,
            Vector3f a,
            Vector3f b,
            Vector3f c,
            Vector3f d,
            Quaternionf rot,
            float lnx,
            float lny,
            float lnz,
            float u0,
            float v0,
            float u1,
            float v1,
            float shade,
            float baseR,
            float baseG,
            float baseB,
            int packedLight
    ) {
        Vector3f n = new Vector3f(lnx, lny, lnz).rotate(rot).normalize();
        // World-space ambient boost from upward normal so angled top corners read crisp
        float worldShade = Mth.clamp(shade * (0.94f + 0.10f * n.y), 0.45f, 1.0f);
        int cr = Mth.clamp(Math.round(baseR * worldShade * 255.0f), 0, 255);
        int cg = Mth.clamp(Math.round(baseG * worldShade * 255.0f), 0, 255);
        int cb = Mth.clamp(Math.round(baseB * worldShade * 255.0f), 0, 255);

        emitVertex(builder, a, u0, v1, cr, cg, cb, packedLight, n);
        emitVertex(builder, b, u1, v1, cr, cg, cb, packedLight, n);
        emitVertex(builder, c, u1, v0, cr, cg, cb, packedLight, n);
        emitVertex(builder, d, u0, v0, cr, cg, cb, packedLight, n);
    }

    private static void emitVertex(
            BufferBuilder builder,
            Vector3f p,
            float u,
            float v,
            int r,
            int g,
            int b,
            int packedLight,
            Vector3f n
    ) {
        builder.addVertex(p.x, p.y, p.z)
                .setColor(r, g, b, 255)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(packedLight)
                .setNormal(n.x, n.y, n.z);
    }

    // Pooled buffer managed via GfxBridge.ensurePooledDynamicVertexBuffer.

    private static BlockState resolveGroundState(
            ClientLevel level,
            double x,
            double y,
            double z,
            int blockStateId
    ) {
        if (blockStateId > 0) {
            BlockState decoded = Block.stateById(blockStateId);
            if (isUsableDebrisState(decoded)) {
                return decoded;
            }
        }
        BlockPos probe = BlockPos.containing(x, y - 0.35, z);
        if (level.isLoaded(probe)) {
            BlockState atProbe = level.getBlockState(probe);
            if (isUsableDebrisState(atProbe)) {
                return atProbe;
            }
            BlockState below = level.getBlockState(probe.below());
            if (isUsableDebrisState(below)) {
                return below;
            }
        }
        return Blocks.BASALT.defaultBlockState();
    }

    private static boolean isUsableDebrisState(BlockState state) {
        return state != null && !state.isAir() && !state.liquid();
    }

    private static TextureAtlasSprite resolveParticleSprite(Minecraft mc, BlockState ground) {
        var modelManager = mc.getModelManager();
        if (modelManager == null) {
            return null;
        }
        var modelSet = modelManager.getBlockStateModelSet();
        if (modelSet == null) {
            return null;
        }
        var mat = modelSet.getParticleMaterial(ground);
        if (mat != null && mat.sprite() != null) {
            return mat.sprite();
        }
        var basaltMat = modelSet.getParticleMaterial(Blocks.BASALT.defaultBlockState());
        if (basaltMat != null && basaltMat.sprite() != null) {
            return basaltMat.sprite();
        }
        var obsidianMat = modelSet.getParticleMaterial(Blocks.OBSIDIAN.defaultBlockState());
        if (obsidianMat != null && obsidianMat.sprite() != null) {
            return obsidianMat.sprite();
        }
        if (mc.getTextureManager() != null) {
            AbstractTexture blockTex = mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
            if (blockTex instanceof TextureAtlas atlas) {
                return atlas.missingSprite();
            }
        }
        return null;
    }

    private static int resolveBlockTintRgb(
            Minecraft mc,
            ClientLevel level,
            BlockState state,
            BlockPos pos
    ) {
        if (mc.getBlockColors() == null || !level.isLoaded(pos)) {
            return 0xFFFFFF;
        }
        BlockTintSource tintSource = mc.getBlockColors().getTintSource(state, 0);
        if (tintSource == null) {
            return 0xFFFFFF;
        }
        return tintSource.colorAsTerrainParticle(state, level, pos) & 0xFFFFFF;
    }

    private static double snapSurfaceY(ClientLevel level, double x, double refY, double z) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        int baseY = Mth.floor(refY);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dy = 1; dy >= -2; dy--) {
            cursor.set(bx, baseY + dy, bz);
            if (!level.isLoaded(cursor)) {
                return refY;
            }
            BlockState s = level.getBlockState(cursor);
            if (s.isSolidRender()) {
                return baseY + dy + 1.0;
            }
        }
        return refY;
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0f - Mth.clamp(t, 0.0f, 1.0f);
        return 1.0f - inv * inv * inv;
    }

    private static float easeOutBack(float t) {
        float x = Mth.clamp(t, 0.0f, 1.0f);
        float c1 = 1.35f;
        float c3 = c1 + 1.0f;
        float m = x - 1.0f;
        return 1.0f + c3 * m * m * m + c1 * m * m;
    }

    private static float easeInCubic(float t) {
        float x = Mth.clamp(t, 0.0f, 1.0f);
        return x * x * x;
    }

    private static float easeInOutSine(float t) {
        float x = Mth.clamp(t, 0.0f, 1.0f);
        return -(Mth.cos(Mth.PI * x) - 1.0f) * 0.5f;
    }

    private static final class DebrisShard {
        final double x;
        final double groundY;
        final double z;
        final float size;
        final float peakOffset;
        final float riseDurationSec;
        final float stallDurationSec;
        final float sinkDurationSec;
        final float totalDurationSec;
        final float yaw;
        final float pitch;
        final float roll;
        final float tiltVelocity;
        final TextureAtlasSprite sprite;
        final Identifier atlasLocation;
        final int tintRgb;
        final long spawnNanos;
        float ageSec = 0.0f;

        DebrisShard(
                double x,
                double groundY,
                double z,
                float size,
                float peakOffset,
                float riseDurationSec,
                float stallDurationSec,
                float sinkDurationSec,
                float yaw,
                float pitch,
                float roll,
                float tiltVelocity,
                TextureAtlasSprite sprite,
                int tintRgb
        ) {
            this.x = x;
            this.groundY = groundY;
            this.z = z;
            this.size = size;
            this.peakOffset = peakOffset;
            this.riseDurationSec = riseDurationSec;
            this.stallDurationSec = stallDurationSec;
            this.sinkDurationSec = sinkDurationSec;
            this.totalDurationSec = riseDurationSec + stallDurationSec + sinkDurationSec;
            this.yaw = yaw;
            this.pitch = pitch;
            this.roll = roll;
            this.tiltVelocity = tiltVelocity;
            this.sprite = sprite;
            this.atlasLocation = sprite.atlasLocation();
            this.tintRgb = tintRgb;
            this.spawnNanos = System.nanoTime();
        }
    }
}
