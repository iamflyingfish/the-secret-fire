package com.secretfire.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * Shared voxel-faithful box geometry emitter for procedural entity renderers.
 */
final class VoxelBoxHelper {
    private VoxelBoxHelper() {
    }

    static void emitBox(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            int r, int g, int b,
            int light, int overlay
    ) {
        // North (-Z)
        quad(pose, vc, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0, 0, 0, -1, r, g, b, light, overlay);
        // South (+Z)
        quad(pose, vc, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1, 0, 0, 1, r, g, b, light, overlay);
        // East (+X)
        quad(pose, vc, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0, 1, 0, 0, r, g, b, light, overlay);
        // West (-X)
        quad(pose, vc, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1, -1, 0, 0, r, g, b, light, overlay);
        // Up (+Y)
        quad(pose, vc, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0, 1, 0, r, g, b, light, overlay);
        // Down (-Y)
        quad(pose, vc, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, 0, -1, 0, r, g, b, light, overlay);
    }

    private static void quad(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float nx, float ny, float nz,
            int r, int g, int b,
            int light, int overlay
    ) {
        vc.addVertex(pose, x0, y0, z0).setColor(r, g, b, 255).setUv(0.0f, 0.0f).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x1, y1, z1).setColor(r, g, b, 255).setUv(0.0f, 1.0f).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x2, y2, z2).setColor(r, g, b, 255).setUv(1.0f, 1.0f).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, x3, y3, z3).setColor(r, g, b, 255).setUv(1.0f, 0.0f).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
