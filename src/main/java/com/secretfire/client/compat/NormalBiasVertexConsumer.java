package com.secretfire.client.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.util.ARGB;
import org.joml.Matrix3x2fc;
import org.joml.Matrix4fc;
import org.joml.Vector3fc;

/**
 * Wraps a VertexConsumer to nudge submitted vertices slightly outward along their surface normal.
 * Eliminates shadow-map & gbuffer Z-fighting on overlay/emissive geometry without detaching bones.
 * Supports both single-call 11-arg addVertex(...) and chained addVertex(...).setNormal(...) callers.
 * Callers using chained vertex submission should invoke {@link #flush()} after model rendering ends.
 */
public final class NormalBiasVertexConsumer implements VertexConsumer {
    private VertexConsumer delegate;
    private float bias;

    private boolean hasPending;
    private float px;
    private float py;
    private float pz;

    private boolean hasColor;
    private int colorArgb = -1;

    private boolean hasUv;
    private float u;
    private float v;

    private boolean hasUv1;
    private int u1;
    private int v1;

    private boolean hasUv2;
    private int u2;
    private int v2;

    private boolean hasUv3;
    private float u3;
    private float v3;

    private boolean hasNormal;
    private float nx;
    private float ny;
    private float nz;

    private boolean hasLineWidth;
    private float lineWidth;

    public NormalBiasVertexConsumer() {
    }

    public NormalBiasVertexConsumer(VertexConsumer delegate, float bias) {
        this.delegate = delegate;
        this.bias = bias;
    }

    public NormalBiasVertexConsumer rebind(VertexConsumer delegate, float bias) {
        this.delegate = delegate;
        this.bias = bias;
        resetPending();
        return this;
    }

    public void flush() {
        if (!hasPending) {
            return;
        }
        float ox = px + (hasNormal ? nx * bias : 0.0f);
        float oy = py + (hasNormal ? ny * bias : 0.0f);
        float oz = pz + (hasNormal ? nz * bias : 0.0f);
        delegate.addVertex(ox, oy, oz);
        if (hasColor) {
            delegate.setColor(colorArgb);
        }
        if (hasUv) {
            delegate.setUv(u, v);
        }
        if (hasUv1) {
            delegate.setUv1(u1, v1);
        }
        if (hasUv2) {
            delegate.setUv2(u2, v2);
        }
        /*? if >= 26.3 {*/
        if (hasUv3) {
            delegate.setUv3(u3, v3);
        }
        /*?}*/
        if (hasNormal) {
            delegate.setNormal(nx, ny, nz);
        }
        if (hasLineWidth) {
            delegate.setLineWidth(lineWidth);
        }
        resetPending();
    }

    private void resetPending() {
        hasPending = false;
        hasColor = false;
        colorArgb = -1;
        hasUv = false;
        hasUv1 = false;
        hasUv2 = false;
        hasUv3 = false;
        hasNormal = false;
        hasLineWidth = false;
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        flush();
        hasPending = true;
        px = x;
        py = y;
        pz = z;
        return this;
    }

    @Override
    public void addVertex(
            float x,
            float y,
            float z,
            int color,
            float u,
            float v,
            int packedOverlay,
            int packedLight,
            float nx,
            float ny,
            float nz
    ) {
        flush();
        delegate.addVertex(
                x + nx * bias,
                y + ny * bias,
                z + nz * bias,
                color,
                u,
                v,
                packedOverlay,
                packedLight,
                nx,
                ny,
                nz
        );
    }

    @Override
    public VertexConsumer setColor(int r, int g, int b, int a) {
        int argb = ARGB.color(a, r, g, b);
        if (hasPending) {
            hasColor = true;
            colorArgb = argb;
        } else {
            delegate.setColor(r, g, b, a);
        }
        return this;
    }

    @Override
    public VertexConsumer setColor(int color) {
        if (hasPending) {
            hasColor = true;
            colorArgb = color;
        } else {
            delegate.setColor(color);
        }
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        if (hasPending) {
            hasUv = true;
            this.u = u;
            this.v = v;
        } else {
            delegate.setUv(u, v);
        }
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        if (hasPending) {
            hasUv1 = true;
            this.u1 = u;
            this.v1 = v;
        } else {
            delegate.setUv1(u, v);
        }
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        if (hasPending) {
            hasUv2 = true;
            this.u2 = u;
            this.v2 = v;
        } else {
            delegate.setUv2(u, v);
        }
        return this;
    }

    /*? if >= 26.3 {*/
    @Override
    public VertexConsumer setUv3(float u, float v) {
        if (hasPending) {
            hasUv3 = true;
            this.u3 = u;
            this.v3 = v;
        } else {
            delegate.setUv3(u, v);
        }
        return this;
    }
    /*?}*/

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        if (hasPending) {
            hasNormal = true;
            this.nx = x;
            this.ny = y;
            this.nz = z;
        } else {
            delegate.setNormal(x, y, z);
        }
        return this;
    }

    @Override
    public VertexConsumer setLineWidth(float width) {
        if (hasPending) {
            hasLineWidth = true;
            this.lineWidth = width;
        } else {
            delegate.setLineWidth(width);
        }
        return this;
    }

    @Override
    public void putBlockBakedQuad(float x, float y, float z, BakedQuad quad, QuadInstance instance) {
        flush();
        delegate.putBlockBakedQuad(x, y, z, quad, instance);
    }

    @Override
    public void putBakedQuad(PoseStack.Pose pose, BakedQuad quad, QuadInstance instance) {
        flush();
        delegate.putBakedQuad(pose, quad, instance);
    }

    /*? if >= 26.3 {*/
    @Override
    public void putBakedQuadWithGlint(PoseStack.Pose pose, BakedQuad quad, QuadInstance instance, PoseStack.Pose glintPose) {
        flush();
        delegate.putBakedQuadWithGlint(pose, quad, instance, glintPose);
    }
    /*?}*/

    @Override
    public VertexConsumer addVertex(Vector3fc pos) {
        return addVertex(pos.x(), pos.y(), pos.z());
    }

    @Override
    public VertexConsumer addVertex(PoseStack.Pose pose, Vector3fc pos) {
        return VertexConsumer.super.addVertex(pose, pos);
    }

    @Override
    public VertexConsumer addVertex(PoseStack.Pose pose, float x, float y, float z) {
        return VertexConsumer.super.addVertex(pose, x, y, z);
    }

    @Override
    public VertexConsumer addVertex(Matrix4fc pose, float x, float y, float z) {
        return VertexConsumer.super.addVertex(pose, x, y, z);
    }

    @Override
    public VertexConsumer addVertexWith2DPose(Matrix3x2fc pose, float x, float y) {
        return VertexConsumer.super.addVertexWith2DPose(pose, x, y);
    }
}
