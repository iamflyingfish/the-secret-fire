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
import com.secretfire.item.SecretFireItems;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Renders 16x16 pixel-snapped keeper ember & ash residue traces ("İz") on the stone tiles
 * around extinguished Ancient Altars when the player holds a charged Ember Lantern within 12 blocks.
 */
public final class AltarTraceRenderer {
    private static final double MAX_REVEAL_DIST = 12.0;
    private static final double MAX_REVEAL_DIST_SQ = MAX_REVEAL_DIST * MAX_REVEAL_DIST;

    private static final int[][] TRACE_OFFSETS = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {1, 1}, {-1, 1}, {1, -1}, {-1, -1},
            {2, 0}, {-2, 0}, {0, 2}, {0, -2}
    };

    private static final DualDepthPipeline TRACE_PIPELINE = new DualDepthPipeline(
            Identifier.fromNamespaceAndPath("secretfire", "pipeline/altar_trace"),
            (loc, depthOp) -> GfxBridge.pipeline(loc)
                    .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/altar_trace"))
                    .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/altar_trace"))
                    .globals()
                    .projection()
                    .dynamicTransforms()
                    .sampler0()
                    .vertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR)
                    .topology(GfxBridge.Topology.QUADS)
                    .depth(depthOp, false)
                    .cull(false)
                    .blend(GfxBridge.BlendMode.TRANSLUCENT)
                    .build()
    );

    private static GfxBridge.GfxBuffer tileQuadBuffer;
    private static boolean bufferBuilt = false;
    private static int prewarmStage = 0;
    private static final Matrix4f SCRATCH_MV = new Matrix4f();
    private static final Matrix4f SCRATCH_PARAMS = new Matrix4f();
    private static final Vector4f SCRATCH_COL0 = new Vector4f();
    private static final Vector4f SCRATCH_COLOR = new Vector4f(1.0f, 1.0f, 1.0f, 1.0f);
    private static final Vector3f SCRATCH_ZERO = new Vector3f();
    private static final BlockPos.MutableBlockPos SCRATCH_FLOOR_POS = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos SCRATCH_ABOVE_POS = new BlockPos.MutableBlockPos();

    private AltarTraceRenderer() {
    }

    public static void prewarmStep() {
        if (prewarmStage >= 2 || !RenderSystem.isOnRenderThread()) {
            return;
        }
        switch (prewarmStage) {
            case 0 -> ensureGeometryBuilt();
            case 1 -> {
                if (!IrisCompat.isShaderPackInUse()) {
                    GfxBridge.prewarmPipeline(TRACE_PIPELINE.vanilla());
                }
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.getTextureManager() != null) {
                    CosmicTextures.ensureSkyBaseRegistered();
                    mc.getTextureManager().getTexture(CosmicTextures.WHITE_PIXEL);
                }
            }
            default -> {
            }
        }
        prewarmStage++;
    }

    public static void onEndMain(LevelRenderContext context) {
        if (IrisCompat.isShaderPackInUse()) {
            return;
        }
        renderInternal(
                GfxBridge.mainRenderTarget(context),
                context.levelState().cameraRenderState.pos,
                context.levelState().cameraRenderState.viewRotationMatrix
        );
    }

    public static void renderPostIris(RenderTarget mainTarget, Vec3 camPos, Matrix4f baseViewRot) {
        renderInternal(mainTarget, camPos, baseViewRot);
    }

    private static final java.util.List<AltarDrawCandidate> PREPARED_ALTARS = new java.util.ArrayList<>(4);
    private static final Matrix4f PREPARED_BASE_VIEW_ROT = new Matrix4f();
    private static Vec3 preparedCamPos;
    private static ClientLevel preparedLevel;
    private static AbstractTexture preparedWhiteTex;
    private static float preparedTimeSec;

    private record AltarDrawCandidate(BlockPos pos, float proximity) {
    }

    private static void renderInternal(RenderTarget mainTarget, Vec3 camPos, Matrix4f baseViewRot) {
        if (!prepareEndMain(mainTarget, camPos, baseViewRot)) {
            return;
        }
        try (GfxBridge.GfxPass pass = GfxBridge.openRenderPass(() -> "SecretFire Altar Trace Marks", mainTarget, true)) {
            if (pass != null) {
                drawEndMain(pass);
            }
        }
    }

    public static boolean prepareEndMain(RenderTarget mainTarget, Vec3 camPos, Matrix4f baseViewRot) {
        PREPARED_ALTARS.clear();
        preparedWhiteTex = null;
        preparedLevel = null;
        if (ClientAltarTracker.getLoadedAltars().isEmpty()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        Player player = mc.player;
        if (level == null || player == null || !IrisCompat.isRenderTargetValid(mainTarget)) {
            return false;
        }
        if (!hasChargedHeldLantern(player)) {
            return false;
        }
        if (camPos == null || baseViewRot == null) {
            return false;
        }

        for (BlockPos altarPos : ClientAltarTracker.getLoadedAltars()) {
            if (!ClientAltarTracker.isUnlitAltar(level, altarPos)) {
                continue;
            }
            double dx = (altarPos.getX() + 0.5) - player.getX();
            double dy = (altarPos.getY() + 0.5) - player.getY();
            double dz = (altarPos.getZ() + 0.5) - player.getZ();
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > MAX_REVEAL_DIST_SQ) {
                continue;
            }
            float dist = (float) Math.sqrt(distSq);
            float proximity = Mth.clamp(1.0f - Math.max(0.0f, dist - 7.5f) / 4.5f, 0.0f, 1.0f);
            if (proximity > 0.02f) {
                PREPARED_ALTARS.add(new AltarDrawCandidate(altarPos, proximity));
            }
        }
        if (PREPARED_ALTARS.isEmpty()) {
            return false;
        }

        ensureGeometryBuilt();
        if (tileQuadBuffer == null) {
            PREPARED_ALTARS.clear();
            return false;
        }
        // WHITE_PIXEL is generated at runtime; fetching it before registration bound a missing texture.
        CosmicTextures.ensureSkyBaseRegistered();
        preparedWhiteTex = mc.getTextureManager().getTexture(CosmicTextures.WHITE_PIXEL);
        if (preparedWhiteTex == null) {
            PREPARED_ALTARS.clear();
            return false;
        }
        preparedTimeSec = (System.nanoTime() % 1_000_000_000_000L) / 1_000_000_000.0f;
        PREPARED_BASE_VIEW_ROT.set(baseViewRot);
        preparedCamPos = camPos;
        preparedLevel = level;
        return true;
    }

    public static void drawEndMain(GfxBridge.GfxPass pass) {
        if (pass == null || PREPARED_ALTARS.isEmpty() || preparedWhiteTex == null
                || tileQuadBuffer == null || preparedLevel == null || preparedCamPos == null) {
            return;
        }
        pass.setPipeline(TRACE_PIPELINE.select());
        pass.bindDefaultUniforms();
        pass.bindTexture("Sampler0", preparedWhiteTex, false);
        pass.setVertexBuffer(0, tileQuadBuffer);
        pass.setQuadIndexBuffer(6);

        for (int a = 0; a < PREPARED_ALTARS.size(); a++) {
            AltarDrawCandidate cand = PREPARED_ALTARS.get(a);
            BlockPos altarPos = cand.pos();
            float proximity = cand.proximity();

            for (int i = 0; i < TRACE_OFFSETS.length; i++) {
                int[] off = TRACE_OFFSETS[i];
                int fx = altarPos.getX() + off[0];
                int fy = altarPos.getY() - 1;
                int fz = altarPos.getZ() + off[1];
                SCRATCH_FLOOR_POS.set(fx, fy, fz);
                if (!preparedLevel.isLoaded(SCRATCH_FLOOR_POS)
                        || !preparedLevel.getBlockState(SCRATCH_FLOOR_POS).isSolidRender()) {
                    continue;
                }
                SCRATCH_ABOVE_POS.set(fx, fy + 1, fz);
                if (!preparedLevel.getBlockState(SCRATCH_ABOVE_POS).isAir()) {
                    continue;
                }
                float ringFade = i < 4 ? 1.0f : (i < 8 ? 0.72f : 0.45f);
                float tilePulse = proximity * ringFade;
                float seed = ((altarPos.getX() * 31 + altarPos.getZ() * 17 + i * 13) & 255) * 0.07f;

                float wx = (float) ((fx + 0.5) - preparedCamPos.x);
                float wy = (float) ((fy + 1.014) - preparedCamPos.y);
                float wz = (float) ((fz + 0.5) - preparedCamPos.z);

                Matrix4f mv = SCRATCH_MV.set(PREPARED_BASE_VIEW_ROT).translate(wx, wy, wz);
                Matrix4f params = SCRATCH_PARAMS.identity().setColumn(0, SCRATCH_COL0.set(preparedTimeSec, tilePulse, seed, 0.0f));
                pass.setDynamicTransforms(mv, SCRATCH_COLOR, SCRATCH_ZERO, params);
                pass.drawIndexed(6, 1, 0, 0, 0);
            }
        }
        PREPARED_ALTARS.clear();
    }

    private static boolean hasChargedHeldLantern(Player player) {
        ItemStack main = player.getMainHandItem();
        if (main.is(SecretFireItems.EMBER_LANTERN) && EmberLanternItem.getCharge(main) > 0) {
            return true;
        }
        ItemStack off = player.getOffhandItem();
        return off.is(SecretFireItems.EMBER_LANTERN) && EmberLanternItem.getCharge(off) > 0;
    }

    private static void ensureGeometryBuilt() {
        if (bufferBuilt) {
            return;
        }
        bufferBuilt = true;
        ByteBufferBuilder byteBuilder = GfxBridge.borrowScratchByteBuffer(
                4 * DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize()
        );
        BufferBuilder builder = GfxBridge.newBufferBuilder(
                byteBuilder,
                GfxBridge.Topology.QUADS,
                DefaultVertexFormat.POSITION_TEX_COLOR
        );
        builder.addVertex(-0.5f, 0.0f, -0.5f).setUv(0.0f, 0.0f).setColor(255, 255, 255, 255);
        builder.addVertex(-0.5f, 0.0f, 0.5f).setUv(0.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex(0.5f, 0.0f, 0.5f).setUv(1.0f, 1.0f).setColor(255, 255, 255, 255);
        builder.addVertex(0.5f, 0.0f, -0.5f).setUv(1.0f, 0.0f).setColor(255, 255, 255, 255);
        try (MeshData mesh = builder.buildOrThrow()) {
            tileQuadBuffer = GfxBridge.createStaticVertexBuffer(
                    "SecretFire Altar Trace Quad",
                    mesh.vertexBuffer()
            );
        }
    }
}
