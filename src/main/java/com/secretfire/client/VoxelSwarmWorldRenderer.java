package com.secretfire.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.secretfire.client.compat.DualDepthPipeline;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.gfx.GfxBridge;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Single-draw-call RenderPearl 3D micro-cube renderer for all 1536 (6 x 16x16) Player-Particle voxels:
 * - 3rd Person: full 1536 directional-shaded & lightmapped 3D micro-cubes (Swarm / tumbling Cube / pixel-perfect 16x16 Disguise)
 * - 1st Person Swarm: real 3D world-space tumbling micro-cubes swarming around the camera
 * - 1st Person Cube / Disguised: ~220 large true-3D tumbling shaded cubes framing the viewport edges in camera space
 */
public final class VoxelSwarmWorldRenderer {
    private static final int VERTS_PER_CUBE = 24;
    private static final int VERTEX_SIZE = DefaultVertexFormat.ENTITY.getVertexSize();
    private static final int BUFFER_CAPACITY = ClientVoxelSwarmState.VOXEL_COUNT * VERTS_PER_CUBE * VERTEX_SIZE;

    private static final DualDepthPipeline VOXEL_SWARM_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/voxel_swarm"),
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

    private static final GfxBridge.GfxPipeline VOXEL_FRAME_PIPELINE = GfxBridge.pipeline(
                    Identifier.fromNamespaceAndPath("secretfire", "pipeline/voxel_swarm_frame"))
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
            .depth(GfxBridge.DepthOp.ALWAYS_PASS, false)
            .cull(true)
            .blend(GfxBridge.BlendMode.DEFAULT)
            .build();

    private static final Matrix4f SCRATCH_MV = new Matrix4f();
    private static final Matrix4f SCRATCH_IDENTITY = new Matrix4f();
    private static final Vector4f SCRATCH_COLOR = new Vector4f(1.0f, 1.0f, 1.0f, 1.0f);
    private static final Vector3f SCRATCH_ZERO = new Vector3f();
    private static final Quaternionf SCRATCH_ROT = new Quaternionf();
    private static final Vector3f SCRATCH_NORMAL = new Vector3f();
    private static final Vector3f[] CORNERS = new Vector3f[8];
    static {
        for (int i = 0; i < 8; i++) CORNERS[i] = new Vector3f();
    }

    private static GfxBridge.GfxSlice preparedWorldSlice;
    private static GfxBridge.GfxSlice preparedFrameSlice;
    private static boolean irisMapped = false;
    private static AbstractTexture preparedWhiteTex;
    private static int preparedFrameQuads = 0;
    private static int preparedWorldQuads = 0;
    private static final Matrix4f PREPARED_WORLD_MV = new Matrix4f();

    private VoxelSwarmWorldRenderer() {}

    public static void reset() {
        // Pooled GPU buffer stays valid for session reuse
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
                () -> "SecretFire Voxel Swarm 3D Cubes",
                mainTarget,
                true
        )) {
            if (pass != null) {
                drawEndMain(pass);
            }
        }
    }

    public static boolean prepareEndMain(RenderTarget mainTarget, Vec3 camPos, Matrix4f baseViewRot) {
        preparedFrameQuads = 0;
        preparedWorldQuads = 0;
        preparedFrameSlice = null;
        preparedWorldSlice = null;
        preparedWhiteTex = null;
        if (!ClientVoxelSwarmState.isActive()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return false;
        }
        if (!irisMapped) {
            VOXEL_SWARM_PIPELINE.forEach(IrisCompat::registerDebrisPipelineMapping);
            IrisCompat.registerDebrisPipelineMapping(VOXEL_FRAME_PIPELINE);
            irisMapped = true;
        }

        // Step every player's voxel swarm once per render frame
        ClientVoxelSwarmState.stepFrame(mc);

        int totalVoxels = 0;
        int steppedVoxels = 0;
        for (ClientVoxelSwarmState.Form form : ClientVoxelSwarmState.forms()) {
            totalVoxels += form.count();
            steppedVoxels += form.rawCount();
        }
        if (steppedVoxels <= 0) {
            return false;
        }
        if (!IrisCompat.isRenderTargetValid(mainTarget)) {
            return false;
        }
        AbstractTexture whiteTex = CosmicTextures.get(CosmicTextures.WHITE_PIXEL);
        if (whiteTex == null) {
            return false;
        }
        preparedWhiteTex = whiteTex;

        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        ClientVoxelSwarmState.Form localForm = ClientVoxelSwarmState.getLocalForm();
        int localMode = localForm != null ? localForm.renderMode() : ClientVoxelSwarmState.MODE_NORMAL;
        boolean localFramed = firstPerson && localForm != null && localForm.rawCount() > 0
                && (localMode == ClientVoxelSwarmState.MODE_CUBE || localMode == ClientVoxelSwarmState.MODE_DISGUISED);

        if (localFramed) {
            // 1st-person Cube / Disguised: frame the viewport with your own voxels in camera space
            prepareFirstPerson3DPerimeter(mc, localForm.packed(), ClientVoxelSwarmState.CUBE_SLOTS);
        }

        if (totalVoxels <= 0 || camPos == null || baseViewRot == null) {
            return preparedFrameQuads > 0 && preparedFrameSlice != null;
        }

        int emittedQuads = 0;
        ByteBufferBuilder byteBuf = GfxBridge.borrowScratchByteBuffer(
                Math.max(16384, (totalVoxels + 16) * VERTS_PER_CUBE * VERTEX_SIZE)
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(byteBuf, GfxBridge.Topology.QUADS, DefaultVertexFormat.ENTITY);

        for (ClientVoxelSwarmState.Form form : ClientVoxelSwarmState.forms()) {
            int count = form.count();
            if (count <= 0 || (form == localForm && localFramed)) {
                continue;
            }
            int mode = form.renderMode();
            float[] packed = form.packed();
            BlockPos lightPos = BlockPos.containing(form.lightX(), form.lightY(), form.lightZ());
            int packedLight = mc.level.isLoaded(lightPos)
                    ? GfxBridge.lightCoords(mc.level, lightPos)
                    : LightCoordsUtil.FULL_SKY;
            // In first person, keep your own voxels out of your eyes (wider cull for the body's head).
            float cull = (form == localForm && firstPerson)
                    ? (mode == ClientVoxelSwarmState.MODE_BODY ? 0.45f : 0.24f)
                    : 0.0f;
            float minCamDistSq = cull * cull;

            for (int i = 0; i < count; i++) {
                int base = i * ClientVoxelSwarmState.FLOATS_PER_VOXEL;
                if (packed[base + 9] <= 0.0f) {
                    continue; // hidden interior filler
                }
                float cx = packed[base] - (float) camPos.x;
                float cy = packed[base + 1] - (float) camPos.y;
                float cz = packed[base + 2] - (float) camPos.z;
                if (minCamDistSq > 0.0f && (cx * cx + cy * cy + cz * cz) < minCamDistSq) {
                    continue;
                }
                float half = packed[base + 3] * 0.5f;
                float rotY = packed[base + 4];
                float rotX = packed[base + 5];
                float r = packed[base + 6];
                float g = packed[base + 7];
                float b = packed[base + 8];
                int a = Mth.clamp(Math.round(packed[base + 9] * 255.0f), 0, 255);

                if (mode == ClientVoxelSwarmState.MODE_DISGUISED && i < ClientVoxelSwarmState.CUBE_SLOTS
                        && Math.abs(rotY) < 0.05f && Math.abs(rotX) < 0.05f) {
                    // Single outward face quad for a flush, zero-Z-fighting 16x16 block disguise
                    emitOutwardFaceQuad(builder, i / 256, cx, cy, cz, half, r, g, b, a, packedLight);
                    emittedQuads += 1;
                } else {
                    emitCube(builder, cx, cy, cz, half, rotY, rotX, 0.0f, r, g, b, a, packedLight);
                    emittedQuads += 6;
                }
            }
        }

        if (emittedQuads > 0) {
            GfxBridge.GfxSlice slice = uploadMeshQuads(builder, "SecretFire Voxel Swarm VB");
            if (slice != null) {
                preparedWorldQuads = emittedQuads;
                preparedWorldSlice = slice;
                PREPARED_WORLD_MV.set(baseViewRot);
            }
        } else {
            GfxBridge.discardScratchBuilder(builder);
        }
        return (preparedFrameQuads > 0 && preparedFrameSlice != null)
                || (preparedWorldQuads > 0 && preparedWorldSlice != null);
    }

    public static void drawEndMain(GfxBridge.GfxPass pass) {
        GfxBridge.GfxSlice frameSlice = preparedFrameSlice;
        GfxBridge.GfxSlice worldSlice = preparedWorldSlice;
        preparedFrameSlice = null;
        preparedWorldSlice = null;
        if (pass == null || preparedWhiteTex == null) {
            return;
        }
        if (preparedFrameQuads > 0 && frameSlice != null) {
            SCRATCH_MV.identity();
            drawIntoPass(pass, frameSlice, VOXEL_FRAME_PIPELINE, SCRATCH_MV,
                    preparedWhiteTex, preparedFrameQuads);
        }
        if (preparedWorldQuads > 0 && worldSlice != null) {
            drawIntoPass(pass, worldSlice, VOXEL_SWARM_PIPELINE.select(), PREPARED_WORLD_MV,
                    preparedWhiteTex, preparedWorldQuads);
        }
    }

    /**
     * Stages ~230 large, organically overlapped, 3D-rotated shaded micro-cubes around all 4 viewport edges
     * in camera view space into dedicated {@link #pooledFrameVertexBuffer}.
     */
    private static void prepareFirstPerson3DPerimeter(
            Minecraft mc,
            float[] packed,
            int count
    ) {
        ClientVoxelSwarmState.Form localForm = ClientVoxelSwarmState.getLocalForm();
        int packedLight = LightCoordsUtil.FULL_SKY;
        if (localForm != null && mc.level != null) {
            BlockPos localLight = BlockPos.containing(localForm.lightX(), localForm.lightY(), localForm.lightZ());
            if (mc.level.isLoaded(localLight)) {
                packedLight = GfxBridge.lightCoords(mc.level, localLight);
            }
        }
        float aspect = (float) mc.getWindow().getWidth() / Math.max(1.0f, mc.getWindow().getHeight());
        float fovRad = (float) Math.toRadians(Mth.clamp(mc.options.fov().get(), 30.0, 110.0));
        float depth = 0.85f;
        float halfH = (float) Math.tan(fovRad * 0.5f) * depth;
        float halfW = halfH * aspect;
        float t = ClientVoxelSwarmState.getElapsedSec();

        int maxFrameCubes = 280;
        int emittedCubes = 0;
        ByteBufferBuilder byteBuf = GfxBridge.borrowScratchByteBuffer(
                Math.max(16384, (maxFrameCubes + 16) * VERTS_PER_CUBE * VERTEX_SIZE)
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(byteBuf, GfxBridge.Topology.QUADS, DefaultVertexFormat.ENTITY);

        int cubeIdx = 0;
        // Top & Bottom thick 3-row organic clusters of large tumbling 3D cubes (back-to-front: row 2 -> 0)
        int cols = 19;
        for (int row = 2; row >= 0; row--) {
            float yFrac = 1.0f - row * 0.105f;
            for (int c = 0; c <= cols && emittedCubes < maxFrameCubes - 2; c++) {
                float u = -1.04f + (2.08f * c) / cols;
                for (int side = -1; side <= 1; side += 2) {
                    int vIdx = ((cubeIdx * 7) % count);
                    float h1 = hashF(cubeIdx * 13 + 3);
                    float h2 = hashF(cubeIdx * 17 + 7);
                    float h3 = hashF(cubeIdx * 23 + 11);
                    // Skip a few inner-row cubes randomly for organic jagged inner rim
                    if (row == 2 && h1 < 0.34f) {
                        cubeIdx++;
                        continue;
                    }
                    float vx = (u + (h1 - 0.5f) * 0.085f) * halfW;
                    float vy = side * (yFrac - (h2 * 0.06f)) * halfH;
                    float vz = -depth - row * 0.045f + (h3 - 0.5f) * 0.06f;
                    float halfSize = (0.048f + h1 * 0.022f) * (halfH / 0.58f);
                    float rotY = h1 * 6.283f + Mth.sin(t * 0.7f + cubeIdx) * 0.18f;
                    float rotX = h2 * 6.283f + Mth.cos(t * 0.6f + cubeIdx * 0.7f) * 0.16f;
                    float rotZ = h3 * 6.283f;

                    int base = vIdx * ClientVoxelSwarmState.FLOATS_PER_VOXEL;
                    emitCube(builder, vx, vy, vz, halfSize, rotY, rotX, rotZ,
                            packed[base + 6], packed[base + 7], packed[base + 8], 255, packedLight);
                    emittedCubes++;
                    cubeIdx++;
                }
            }
        }

        // Left & Right thick 3-column organic clusters (back-to-front: col 2 -> 0)
        int rows = 10;
        for (int col = 2; col >= 0; col--) {
            float xFrac = 1.0f - col * 0.072f;
            for (int r = 0; r <= rows && emittedCubes < maxFrameCubes - 2; r++) {
                float v = -0.74f + (1.48f * r) / rows;
                for (int side = -1; side <= 1; side += 2) {
                    int vIdx = ((cubeIdx * 11) % count);
                    float h1 = hashF(cubeIdx * 19 + 5);
                    float h2 = hashF(cubeIdx * 29 + 9);
                    float h3 = hashF(cubeIdx * 31 + 13);
                    if (col == 2 && h1 < 0.38f) {
                        cubeIdx++;
                        continue;
                    }
                    float vx = side * (xFrac - (h2 * 0.045f)) * halfW;
                    float vy = (v + (h1 - 0.5f) * 0.11f) * halfH;
                    float vz = -depth - col * 0.045f + (h3 - 0.5f) * 0.06f;
                    float halfSize = (0.050f + h1 * 0.022f) * (halfH / 0.58f);
                    float rotY = h1 * 6.283f + Mth.sin(t * 0.65f + cubeIdx) * 0.16f;
                    float rotX = h2 * 6.283f + Mth.cos(t * 0.55f + cubeIdx * 0.7f) * 0.16f;
                    float rotZ = h3 * 6.283f;

                    int base = vIdx * ClientVoxelSwarmState.FLOATS_PER_VOXEL;
                    emitCube(builder, vx, vy, vz, halfSize, rotY, rotX, rotZ,
                            packed[base + 6], packed[base + 7], packed[base + 8], 255, packedLight);
                    emittedCubes++;
                    cubeIdx++;
                }
            }
        }

        if (emittedCubes <= 0) {
            GfxBridge.discardScratchBuilder(builder);
            return;
        }
        GfxBridge.GfxSlice frameSlice = uploadMeshQuads(builder, "SecretFire Voxel Swarm 1P Frame VB");
        if (frameSlice != null) {
            preparedFrameQuads = emittedCubes * 6;
            preparedFrameSlice = frameSlice;
        }
    }

    private static GfxBridge.GfxSlice uploadMeshQuads(BufferBuilder builder, String debugName) {
        MeshData mesh = builder.build();
        if (mesh == null) {
            return null;
        }
        try (mesh) {
            java.nio.ByteBuffer vertexData = mesh.vertexBuffer();
            if (vertexData.remaining() <= 0) {
                return null;
            }
            return GfxBridge.uploadTransientVertexBuffer(debugName, vertexData, VERTEX_SIZE);
        }
    }

    private static void drawIntoPass(
            GfxBridge.GfxPass pass,
            GfxBridge.GfxSlice vertexSlice,
            GfxBridge.GfxPipeline pipeline,
            Matrix4f mv,
            AbstractTexture whiteTex,
            int emittedQuads
    ) {
        int indexCount = emittedQuads * 6;
        pass.bindDefaultUniforms();
        pass.setPipeline(pipeline);
        pass.setDynamicTransforms(mv, SCRATCH_COLOR, SCRATCH_ZERO, SCRATCH_IDENTITY);
        pass.bindTexture("Sampler0", whiteTex, false);
        pass.bindLightmap("Sampler2");
        pass.setVertexBuffer(0, vertexSlice);
        pass.setQuadIndexBuffer(indexCount);
        pass.drawIndexed(indexCount, 1, 0, 0, 0);
    }

    /**
     * Emits only the single outward-facing quad for an axis-aligned disguised block texel
     * (0=+Y, 1=-Y, 2=+Z, 3=-Z, 4=+X, 5=-X), completely eliminating edge/corner Z-fighting.
     */
    private static void emitOutwardFaceQuad(
            BufferBuilder builder,
            int face,
            float cx, float cy, float cz,
            float half,
            float r, float g, float b, int a, int packedLight
    ) {
        SCRATCH_ROT.identity();
        // Tiny in-plane overlap (0.0006 blocks) seals OpenGL sub-pixel hairline seams between adjacent 16x16 texel quads
        float pad = half + 0.0006f;
        switch (face) {
            case 0 -> { // +Y TOP
                CORNERS[0].set(cx - pad, cy + half, cz - pad);
                CORNERS[1].set(cx - pad, cy + half, cz + pad);
                CORNERS[2].set(cx + pad, cy + half, cz + pad);
                CORNERS[3].set(cx + pad, cy + half, cz - pad);
                emitQuad(builder, CORNERS[0], CORNERS[1], CORNERS[2], CORNERS[3], 0f, 1f, 0f, r, g, b, a, packedLight);
            }
            case 1 -> { // -Y BOTTOM
                CORNERS[0].set(cx - pad, cy - half, cz - pad);
                CORNERS[1].set(cx + pad, cy - half, cz - pad);
                CORNERS[2].set(cx + pad, cy - half, cz + pad);
                CORNERS[3].set(cx - pad, cy - half, cz + pad);
                emitQuad(builder, CORNERS[0], CORNERS[1], CORNERS[2], CORNERS[3], 0f, -1f, 0f, r * 0.50f, g * 0.50f, b * 0.50f, a, packedLight);
            }
            case 2 -> { // +Z SOUTH
                CORNERS[0].set(cx - pad, cy - pad, cz + half);
                CORNERS[1].set(cx + pad, cy - pad, cz + half);
                CORNERS[2].set(cx + pad, cy + pad, cz + half);
                CORNERS[3].set(cx - pad, cy + pad, cz + half);
                emitQuad(builder, CORNERS[0], CORNERS[1], CORNERS[2], CORNERS[3], 0f, 0f, 1f, r * 0.80f, g * 0.80f, b * 0.80f, a, packedLight);
            }
            case 3 -> { // -Z NORTH
                CORNERS[0].set(cx + pad, cy - pad, cz - half);
                CORNERS[1].set(cx - pad, cy - pad, cz - half);
                CORNERS[2].set(cx - pad, cy + pad, cz - half);
                CORNERS[3].set(cx + pad, cy + pad, cz - half);
                emitQuad(builder, CORNERS[0], CORNERS[1], CORNERS[2], CORNERS[3], 0f, 0f, -1f, r * 0.80f, g * 0.80f, b * 0.80f, a, packedLight);
            }
            case 4 -> { // +X EAST
                CORNERS[0].set(cx + half, cy - pad, cz + pad);
                CORNERS[1].set(cx + half, cy - pad, cz - pad);
                CORNERS[2].set(cx + half, cy + pad, cz - pad);
                CORNERS[3].set(cx + half, cy + pad, cz + pad);
                emitQuad(builder, CORNERS[0], CORNERS[1], CORNERS[2], CORNERS[3], 1f, 0f, 0f, r * 0.62f, g * 0.62f, b * 0.62f, a, packedLight);
            }
            default -> { // -X WEST
                CORNERS[0].set(cx - half, cy - pad, cz - pad);
                CORNERS[1].set(cx - half, cy - pad, cz + pad);
                CORNERS[2].set(cx - half, cy + pad, cz + pad);
                CORNERS[3].set(cx - half, cy + pad, cz - pad);
                emitQuad(builder, CORNERS[0], CORNERS[1], CORNERS[2], CORNERS[3], -1f, 0f, 0f, r * 0.62f, g * 0.62f, b * 0.62f, a, packedLight);
            }
        }
    }

    private static void emitCube(
            BufferBuilder builder,
            float cx, float cy, float cz,
            float half,
            float rotY, float rotX, float rotZ,
            float r, float g, float b, int a, int packedLight
    ) {
        SCRATCH_ROT.identity().rotateY(rotY).rotateX(rotX).rotateZ(rotZ);
        setCorner(0, -half, -half, -half, cx, cy, cz);
        setCorner(1,  half, -half, -half, cx, cy, cz);
        setCorner(2,  half,  half, -half, cx, cy, cz);
        setCorner(3, -half,  half, -half, cx, cy, cz);
        setCorner(4, -half, -half,  half, cx, cy, cz);
        setCorner(5,  half, -half,  half, cx, cy, cz);
        setCorner(6,  half,  half,  half, cx, cy, cz);
        setCorner(7, -half,  half,  half, cx, cy, cz);

        // Minecraft-accurate directional face shading (strict CCW outward winding):
        // Top 1.00, Bottom 0.50, N/S 0.80, E/W 0.62
        emitQuad(builder, CORNERS[3], CORNERS[7], CORNERS[6], CORNERS[2], 0f, 1f, 0f, r * 1.00f, g * 1.00f, b * 1.00f, a, packedLight);
        emitQuad(builder, CORNERS[0], CORNERS[1], CORNERS[5], CORNERS[4], 0f, -1f, 0f, r * 0.50f, g * 0.50f, b * 0.50f, a, packedLight);
        emitQuad(builder, CORNERS[1], CORNERS[0], CORNERS[3], CORNERS[2], 0f, 0f, -1f, r * 0.80f, g * 0.80f, b * 0.80f, a, packedLight);
        emitQuad(builder, CORNERS[4], CORNERS[5], CORNERS[6], CORNERS[7], 0f, 0f, 1f, r * 0.80f, g * 0.80f, b * 0.80f, a, packedLight);
        emitQuad(builder, CORNERS[0], CORNERS[4], CORNERS[7], CORNERS[3], -1f, 0f, 0f, r * 0.62f, g * 0.62f, b * 0.62f, a, packedLight);
        emitQuad(builder, CORNERS[5], CORNERS[1], CORNERS[2], CORNERS[6], 1f, 0f, 0f, r * 0.62f, g * 0.62f, b * 0.62f, a, packedLight);
    }

    private static float hashF(int seed) {
        int x = seed * 0x9E3779B9;
        x ^= (x >>> 16);
        x *= 0x85EBCA6B;
        x ^= (x >>> 13);
        return (x & 0xFFFF) / 65535.0f;
    }

    private static void setCorner(int idx, float lx, float ly, float lz, float cx, float cy, float cz) {
        Vector3f v = CORNERS[idx];
        v.set(lx, ly, lz);
        SCRATCH_ROT.transform(v);
        v.add(cx, cy, cz);
    }

    private static void emitQuad(BufferBuilder b, Vector3f p0, Vector3f p1, Vector3f p2, Vector3f p3,
                                 float nx, float ny, float nz,
                                 float r, float g, float bl, int a, int packedLight) {
        SCRATCH_NORMAL.set(nx, ny, nz);
        SCRATCH_ROT.transform(SCRATCH_NORMAL);
        int ir = Mth.clamp(Math.round(r * 255.0f), 0, 255);
        int ig = Mth.clamp(Math.round(g * 255.0f), 0, 255);
        int ib = Mth.clamp(Math.round(bl * 255.0f), 0, 255);
        b.addVertex(p0.x, p0.y, p0.z).setColor(ir, ig, ib, a).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(SCRATCH_NORMAL.x, SCRATCH_NORMAL.y, SCRATCH_NORMAL.z);
        b.addVertex(p1.x, p1.y, p1.z).setColor(ir, ig, ib, a).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(SCRATCH_NORMAL.x, SCRATCH_NORMAL.y, SCRATCH_NORMAL.z);
        b.addVertex(p2.x, p2.y, p2.z).setColor(ir, ig, ib, a).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(SCRATCH_NORMAL.x, SCRATCH_NORMAL.y, SCRATCH_NORMAL.z);
        b.addVertex(p3.x, p3.y, p3.z).setColor(ir, ig, ib, a).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(SCRATCH_NORMAL.x, SCRATCH_NORMAL.y, SCRATCH_NORMAL.z);
    }
}
