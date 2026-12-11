package com.secretfire.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.secretfire.client.compat.DualDepthPipeline;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.gfx.GfxBridge;
import com.secretfire.network.GroundShockwavePayload;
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
 * Renders transient, non-destructive concentric ground shockwave block ripples from
 * {@code 2.0} to {@code 6.0} blocks when slam attacks ({@code overhead_slam}, {@code heavy_slam},
 * {@code gravity_slam}, {@code tremor_slam}) hit {@code strike_start}.
 * <p>
 * Samples actual world ground surface textures in rings without ever modifying or breaking blocks.
 */
public final class ClientShockwaveBlockRenderer {
    private static final int MAX_ACTIVE_TILES = 144;
    private static final int FACES_PER_CUBE = 6;
    private static final int VERTS_PER_CUBE = FACES_PER_CUBE * 4;
    private static final int VERTEX_SIZE = DefaultVertexFormat.ENTITY.getVertexSize();
    private static final int BUFFER_CAPACITY_BYTES = MAX_ACTIVE_TILES * VERTS_PER_CUBE * VERTEX_SIZE;

    private static final DualDepthPipeline SHOCKWAVE_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/shockwave_blocks"),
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

    private static final List<ShockwaveTile> ACTIVE_TILES = new ArrayList<>(MAX_ACTIVE_TILES);
    private static final Set<Identifier> SCRATCH_ATLASES = new LinkedHashSet<>(2);
    private static final List<AtlasBatch> SCRATCH_BATCHES = new ArrayList<>(2);
    private static final Matrix4f SCRATCH_MV = new Matrix4f();
    private static final Matrix4f SCRATCH_IDENTITY = new Matrix4f();
    private static final Vector4f SCRATCH_COLOR = new Vector4f(1.0f, 1.0f, 1.0f, 1.0f);
    private static final Vector3f SCRATCH_ZERO = new Vector3f();
    private static GfxBridge.GfxSlice preparedVertexSlice;
    private static boolean pipelineRegistered = false;
    private static long lastRenderNanos = 0L;
    private static int preparedMaxBatchIndexCount = 0;
    private static final Matrix4f PREPARED_BASE_VIEW_ROT = new Matrix4f();

    private ClientShockwaveBlockRenderer() {
    }

    public static void ensureIrisMapping() {
        if (!pipelineRegistered) {
            SHOCKWAVE_PIPELINE.forEach(IrisCompat::registerDebrisPipelineMapping);
            pipelineRegistered = true;
        }
    }

    public static void onGroundShockwavePacket(GroundShockwavePayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc != null ? mc.level : null;
        if (level == null || payload == null) {
            return;
        }
        ensureIrisMapping();

        float minR = Mth.clamp(payload.minRadius(), 1.5f, 4.0f);
        float maxR = Mth.clamp(payload.maxRadius(), minR + 0.5f, 6.0f);
        float intensity = Mth.clamp(payload.intensity(), 0.5f, 1.5f);

        int bxCenter = Mth.floor(payload.x());
        int bzCenter = Mth.floor(payload.z());
        int ceilR = Mth.ceil(maxR);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        for (int dx = -ceilR; dx <= ceilR; dx++) {
            for (int dz = -ceilR; dz <= ceilR; dz++) {
                double cx = bxCenter + dx + 0.5;
                double cz = bzCenter + dz + 0.5;
                double dist = Math.hypot(cx - payload.x(), cz - payload.z());
                if (dist < minR || dist > maxR) {
                    continue;
                }
                if (((dx + dz) & 1) != 0 && dist > minR + 1.4f) {
                    continue;
                }
                int surfY = findSurfaceY(level, bxCenter + dx, Mth.floor(payload.y()), bzCenter + dz, cursor);
                if (surfY == Integer.MIN_VALUE) {
                    continue;
                }
                cursor.set(bxCenter + dx, surfY, bzCenter + dz);
                BlockState state = level.getBlockState(cursor);
                TextureAtlasSprite sprite = resolveSprite(mc, state);
                if (sprite == null) {
                    continue;
                }
                int tintRgb = resolveTintRgb(mc, level, state, cursor);
                float radialFrac = (float) ((dist - minR) / Math.max(0.5, maxR - minR));
                float delaySec = radialFrac * 0.19f;
                float liftHeight = (0.30f + 0.44f * (1.0f - radialFrac * 0.55f)) * intensity;
                float tiltAngle = (0.14f + 0.16f * (1.0f - radialFrac)) * intensity;
                double outX = (cx - payload.x()) / Math.max(0.1, dist);
                double outZ = (cz - payload.z()) / Math.max(0.1, dist);

                while (ACTIVE_TILES.size() >= MAX_ACTIVE_TILES && !ACTIVE_TILES.isEmpty()) {
                    ACTIVE_TILES.remove(0);
                }
                ACTIVE_TILES.add(new ShockwaveTile(
                        cx, surfY + 1.0, cz,
                        liftHeight,
                        delaySec,
                        0.13f,
                        0.28f,
                        (float) (-outZ * tiltAngle),
                        (float) (outX * tiltAngle),
                        sprite,
                        tintRgb
                ));
            }
        }
    }

    public static void tickClient(Minecraft client) {
        if (ACTIVE_TILES.isEmpty() || client == null || client.level == null) {
            return;
        }
        Iterator<ShockwaveTile> it = ACTIVE_TILES.iterator();
        while (it.hasNext()) {
            ShockwaveTile tile = it.next();
            if (tile.ageSec >= tile.delaySec + tile.totalDurationSec + 0.05f) {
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
                () -> "SecretFire Ground Shockwave Ripples",
                mainTarget,
                true
        )) {
            if (pass != null) {
                drawEndMain(pass);
            }
        }
    }

    public static boolean prepareEndMain(RenderTarget mainTarget, Vec3 camPos, Matrix4f baseViewRot) {
        ensureIrisMapping();
        preparedVertexSlice = null;
        preparedMaxBatchIndexCount = 0;
        // Same guards as TectonicDebrisManager: never draw into the Iris shadow pass or a zero-size target.
        if (IrisCompat.isRenderingShadowPass()) {
            return false;
        }
        if (ACTIVE_TILES.isEmpty() || ClientCosmicVisionState.isActive()) {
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

        Iterator<ShockwaveTile> it = ACTIVE_TILES.iterator();
        while (it.hasNext()) {
            ShockwaveTile tile = it.next();
            if (!mc.isPaused()) {
                tile.ageSec += dt;
            }
            if (tile.ageSec >= tile.delaySec + tile.totalDurationSec) {
                it.remove();
            }
        }
        if (ACTIVE_TILES.isEmpty()) {
            return false;
        }

        SCRATCH_ATLASES.clear();
        for (int i = 0; i < ACTIVE_TILES.size(); i++) {
            SCRATCH_ATLASES.add(ACTIVE_TILES.get(i).atlasLocation);
        }

        SCRATCH_BATCHES.clear();
        int totalCubes = 0;
        int maxBatchIndexCount = 0;

        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                Math.min(MAX_ACTIVE_TILES, ACTIVE_TILES.size()) * VERTS_PER_CUBE * VERTEX_SIZE
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(byteBuilder, GfxBridge.Topology.QUADS, DefaultVertexFormat.ENTITY);
        for (Identifier atlasId : SCRATCH_ATLASES) {
            AbstractTexture atlasTex = mc.getTextureManager().getTexture(atlasId);
            if (atlasTex == null) {
                continue;
            }
            int batchStart = totalCubes;
            int count = 0;
            for (int i = 0; i < ACTIVE_TILES.size(); i++) {
                ShockwaveTile tile = ACTIVE_TILES.get(i);
                if (!tile.atlasLocation.equals(atlasId) || totalCubes >= MAX_ACTIVE_TILES) {
                    continue;
                }
                if (emitTileCube(builder, level, camPos, tile)) {
                    count++;
                    totalCubes++;
                }
            }
            if (count > 0) {
                int idxCount = count * FACES_PER_CUBE * 6;
                maxBatchIndexCount = Math.max(maxBatchIndexCount, idxCount);
                SCRATCH_BATCHES.add(new AtlasBatch(atlasTex, batchStart * VERTS_PER_CUBE, idxCount));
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
                    "SecretFire Ground Shockwave Pool",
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
        pass.setPipeline(SHOCKWAVE_PIPELINE.select());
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
        ACTIVE_TILES.clear();
        lastRenderNanos = 0L;
    }

    private static boolean emitTileCube(BufferBuilder builder, ClientLevel level, Vec3 camPos, ShockwaveTile tile) {
        float activeT = tile.ageSec - tile.delaySec;
        if (activeT <= 0.0f) {
            return false;
        }
        float waveU;
        if (activeT <= tile.riseSec) {
            waveU = EntityKeyframeAnimator.easeOutBack(activeT / tile.riseSec);
        } else {
            float settleT = (activeT - tile.riseSec) / tile.settleSec;
            if (settleT >= 1.0f) {
                return false;
            }
            waveU = 1.0f - EntityKeyframeAnimator.easeInOutSine(settleT);
        }
        if (waveU <= 0.01f) {
            return false;
        }

        double centerWorldY = (tile.surfaceTopY - 0.50) + waveU * tile.liftHeight;
        float cx = (float) (tile.x - camPos.x);
        float cy = (float) (centerWorldY - camPos.y);
        float cz = (float) (tile.z - camPos.z);
        if ((cx * cx + cy * cy + cz * cz) > 64.0f * 64.0f) {
            return false;
        }

        float halfXZ = 0.46f;
        float halfY = 0.50f;
        Quaternionf rot = new Quaternionf()
                .rotateX(tile.tiltX * waveU)
                .rotateZ(tile.tiltZ * waveU);

        BlockPos lightPos = BlockPos.containing(tile.x, tile.surfaceTopY + 0.5, tile.z);
        int packedLight = level.isLoaded(lightPos)
                ? GfxBridge.lightCoords(level, lightPos)
                : LightCoordsUtil.FULL_SKY;

        float baseR = ((tile.tintRgb >> 16) & 0xFF) / 255.0f;
        float baseG = ((tile.tintRgb >> 8) & 0xFF) / 255.0f;
        float baseB = (tile.tintRgb & 0xFF) / 255.0f;

        float u0 = tile.sprite.getU0();
        float u1 = tile.sprite.getU1();
        float v0 = tile.sprite.getV0();
        float v1 = tile.sprite.getV1();

        Vector3f[] c = new Vector3f[]{
                transformCorner(rot, -halfXZ, -halfY, -halfXZ, cx, cy, cz),
                transformCorner(rot,  halfXZ, -halfY, -halfXZ, cx, cy, cz),
                transformCorner(rot,  halfXZ,  halfY, -halfXZ, cx, cy, cz),
                transformCorner(rot, -halfXZ,  halfY, -halfXZ, cx, cy, cz),
                transformCorner(rot, -halfXZ, -halfY,  halfXZ, cx, cy, cz),
                transformCorner(rot,  halfXZ, -halfY,  halfXZ, cx, cy, cz),
                transformCorner(rot,  halfXZ,  halfY,  halfXZ, cx, cy, cz),
                transformCorner(rot, -halfXZ,  halfY,  halfXZ, cx, cy, cz)
        };

        emitFace(builder, c[3], c[2], c[6], c[7], rot, 0.0f, 1.0f, 0.0f, u0, v0, u1, v1, 1.00f, baseR, baseG, baseB, packedLight);
        emitFace(builder, c[4], c[5], c[1], c[0], rot, 0.0f, -1.0f, 0.0f, u0, v0, u1, v1, 0.52f, baseR, baseG, baseB, packedLight);
        emitFace(builder, c[1], c[0], c[3], c[2], rot, 0.0f, 0.0f, -1.0f, u0, v0, u1, v1, 0.82f, baseR, baseG, baseB, packedLight);
        emitFace(builder, c[4], c[5], c[6], c[7], rot, 0.0f, 0.0f, 1.0f, u0, v0, u1, v1, 0.82f, baseR, baseG, baseB, packedLight);
        emitFace(builder, c[0], c[4], c[7], c[3], rot, -1.0f, 0.0f, 0.0f, u0, v0, u1, v1, 0.68f, baseR, baseG, baseB, packedLight);
        emitFace(builder, c[5], c[1], c[2], c[6], rot, 1.0f, 0.0f, 0.0f, u0, v0, u1, v1, 0.68f, baseR, baseG, baseB, packedLight);
        return true;
    }

    private static Vector3f transformCorner(Quaternionf rot, float lx, float ly, float lz, float cx, float cy, float cz) {
        Vector3f v = new Vector3f(lx, ly, lz);
        rot.transform(v);
        v.add(cx, cy, cz);
        return v;
    }

    private static void emitFace(
            BufferBuilder builder,
            Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3,
            Quaternionf rot, float lnx, float lny, float lnz,
            float u0, float v0, float u1, float v1,
            float shade, float baseR, float baseG, float baseB,
            int packedLight
    ) {
        Vector3f n = new Vector3f(lnx, lny, lnz);
        rot.transform(n);
        int r = Mth.clamp(Math.round(baseR * shade * 255.0f), 0, 255);
        int g = Mth.clamp(Math.round(baseG * shade * 255.0f), 0, 255);
        int b = Mth.clamp(Math.round(baseB * shade * 255.0f), 0, 255);
        builder.addVertex(p0.x, p0.y, p0.z).setColor(r, g, b, 255).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(n.x, n.y, n.z);
        builder.addVertex(p1.x, p1.y, p1.z).setColor(r, g, b, 255).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(n.x, n.y, n.z);
        builder.addVertex(p2.x, p2.y, p2.z).setColor(r, g, b, 255).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(n.x, n.y, n.z);
        builder.addVertex(p3.x, p3.y, p3.z).setColor(r, g, b, 255).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(n.x, n.y, n.z);
    }

    private static int findSurfaceY(ClientLevel level, int bx, int refY, int bz, BlockPos.MutableBlockPos cursor) {
        for (int dy = 2; dy >= -3; dy--) {
            cursor.set(bx, refY + dy, bz);
            if (!level.isLoaded(cursor)) {
                return Integer.MIN_VALUE;
            }
            BlockState s = level.getBlockState(cursor);
            if (s.isSolidRender() && !level.getBlockState(cursor.above()).isSolidRender()) {
                return refY + dy;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static TextureAtlasSprite resolveSprite(Minecraft mc, BlockState ground) {
        var modelManager = mc.getModelManager();
        if (modelManager == null || modelManager.getBlockStateModelSet() == null) {
            return null;
        }
        var mat = modelManager.getBlockStateModelSet().getParticleMaterial(ground);
        if (mat != null && mat.sprite() != null) {
            return mat.sprite();
        }
        var basaltMat = modelManager.getBlockStateModelSet().getParticleMaterial(Blocks.BASALT.defaultBlockState());
        return basaltMat != null ? basaltMat.sprite() : null;
    }

    private static int resolveTintRgb(Minecraft mc, ClientLevel level, BlockState state, BlockPos pos) {
        if (mc.getBlockColors() == null || !level.isLoaded(pos)) {
            return 0xFFFFFF;
        }
        BlockTintSource src = mc.getBlockColors().getTintSource(state, 0);
        return src != null ? (src.colorAsTerrainParticle(state, level, pos) & 0xFFFFFF) : 0xFFFFFF;
    }

    // Pooled buffer managed via GfxBridge.ensurePooledDynamicVertexBuffer.

    private record AtlasBatch(AbstractTexture texture, int baseVertex, int indexCount) {
    }

    private static final class ShockwaveTile {
        final double x;
        final double surfaceTopY;
        final double z;
        final float liftHeight;
        final float delaySec;
        final float riseSec;
        final float settleSec;
        final float totalDurationSec;
        final float tiltX;
        final float tiltZ;
        final TextureAtlasSprite sprite;
        final Identifier atlasLocation;
        final int tintRgb;
        float ageSec = 0.0f;

        ShockwaveTile(
                double x, double surfaceTopY, double z,
                float liftHeight, float delaySec, float riseSec, float settleSec,
                float tiltX, float tiltZ, TextureAtlasSprite sprite, int tintRgb
        ) {
            this.x = x;
            this.surfaceTopY = surfaceTopY;
            this.z = z;
            this.liftHeight = liftHeight;
            this.delaySec = delaySec;
            this.riseSec = riseSec;
            this.settleSec = settleSec;
            this.totalDurationSec = riseSec + settleSec;
            this.tiltX = tiltX;
            this.tiltZ = tiltZ;
            this.sprite = sprite;
            this.atlasLocation = sprite.atlasLocation();
            this.tintRgb = tintRgb;
        }
    }
}
