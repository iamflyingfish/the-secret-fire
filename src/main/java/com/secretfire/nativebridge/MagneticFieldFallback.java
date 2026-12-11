package com.secretfire.nativebridge;

import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Pure-Java fallback mirror of rust-core/src/magnetic_field.rs.
 */
final class MagneticFieldFallback {
    private static final int MAX_NODES = 256;
    private static final float MAX_ACCEL = 0.18f;

    private static final class Node {
        final double x, y, z;
        float strength;
        int polarity;
        float radius;
        long expiryTick;

        Node(double x, double y, double z, float strength, int polarity, float radius, long expiryTick) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.strength = strength;
            this.polarity = polarity;
            this.radius = radius;
            this.expiryTick = expiryTick;
        }
    }

    private static final List<Node> NODES = new CopyOnWriteArrayList<>();

    private MagneticFieldFallback() {}

    private static int len(double[] a) { return a == null ? 0 : a.length; }
    private static int len(float[] a) { return a == null ? 0 : a.length; }
    private static int len(int[] a) { return a == null ? 0 : a.length; }

    static synchronized void reset() {
        NODES.clear();
    }

    static synchronized int upsertNode(double x, double y, double z, float strength, int polarity, float radius, long expiryTick) {
        // NaN/Infinity here would turn every pushed player's velocity into NaN.
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Float.isFinite(strength) || !Float.isFinite(radius)) {
            return NODES.size();
        }
        int pol = polarity < 0 ? -1 : 1;
        float str = Math.max(0.05f, Math.min(4.0f, strength));
        float rad = Math.max(2.0f, Math.min(28.0f, radius));
        for (Node n : NODES) {
            double dx = n.x - x, dy = n.y - y, dz = n.z - z;
            if (dx * dx + dy * dy + dz * dz < 1.5) {
                n.strength = str;
                n.polarity = pol;
                n.radius = rad;
                n.expiryTick = expiryTick;
                return NODES.size();
            }
        }
        if (NODES.size() >= MAX_NODES) {
            NODES.remove(0);
        }
        NODES.add(new Node(x, y, z, str, pol, rad, expiryTick));
        return NODES.size();
    }

    static synchronized int pruneExpired(long worldTick) {
        NODES.removeIf(n -> n.expiryTick <= worldTick);
        return NODES.size();
    }

    static synchronized int queryBatch(
            int count,
            double[] ex,
            double[] ey,
            double[] ez,
            float[] ferricMass,
            float[] outFx,
            float[] outFy,
            float[] outFz,
            float[] outFlux,
            int[] outPol
    ) {
        int len = Math.min(count, Math.min(len(ex), Math.min(len(ey), Math.min(len(ez), len(ferricMass)))));
        len = Math.min(len, Math.min(len(outFx), Math.min(len(outFy), Math.min(len(outFz), Math.min(len(outFlux), len(outPol))))));
        if (len <= 0) {
            return 0;
        }
        if (NODES.isEmpty()) {
            for (int i = 0; i < len; i++) {
                outFx[i] = outFy[i] = outFz[i] = outFlux[i] = 0.0f;
                outPol[i] = 0;
            }
            return 0;
        }
        int affected = 0;
        for (int i = 0; i < len; i++) {
            float mass = Float.isFinite(ferricMass[i]) ? Math.max(0.0f, Math.min(2.0f, ferricMass[i])) : 0.0f;
            if (mass <= 0.01f || !Double.isFinite(ex[i]) || !Double.isFinite(ey[i]) || !Double.isFinite(ez[i])) {
                outFx[i] = outFy[i] = outFz[i] = outFlux[i] = 0.0f;
                outPol[i] = 0;
                continue;
            }
            float fx = 0, fy = 0, fz = 0, peakFlux = 0;
            int domPol = 0;
            for (Node n : NODES) {
                float dx = (float) (n.x - ex[i]);
                float dy = (float) (n.y - ey[i]);
                float dz = (float) (n.z - ez[i]);
                float distSq = dx * dx + dy * dy + dz * dz;
                if (distSq > n.radius * n.radius || distSq < 0.04f) continue;
                float dist = (float) Math.sqrt(distSq);
                float falloff = Math.max(0.0f, Math.min(1.0f, 1.0f - dist / n.radius));
                float flux = n.strength * falloff * falloff;
                if (flux > peakFlux) {
                    peakFlux = flux;
                    domPol = n.polarity;
                }
                float mag = Math.min(MAX_ACCEL, flux * 0.14f * mass);
                float invD = 1.0f / dist;
                fx += dx * invD * n.polarity * mag;
                fy += dy * invD * n.polarity * mag;
                fz += dz * invD * n.polarity * mag;
            }
            float total = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
            if (total > MAX_ACCEL) {
                float s = MAX_ACCEL / total;
                fx *= s;
                fy *= s;
                fz *= s;
            }
            outFx[i] = fx;
            outFy[i] = fy;
            outFz[i] = fz;
            outFlux[i] = peakFlux;
            outPol[i] = domPol;
            if (peakFlux > 0.02f) affected++;
        }
        return affected;
    }
}
