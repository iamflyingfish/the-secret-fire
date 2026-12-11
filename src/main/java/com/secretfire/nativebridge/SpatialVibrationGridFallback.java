package com.secretfire.nativebridge;

import java.util.Arrays;

/**
 * Pure-Java zero-allocation spatial hash grid fallback mirroring {@code rust-core/src/spatial_grid.rs}.
 */
public final class SpatialVibrationGridFallback {
    private static final double GRID_CELL_SIZE = 16.0;
    private static final double INV_CELL_SIZE = 1.0 / GRID_CELL_SIZE;
    private static final int BUCKET_COUNT = 1024;
    private static final int BUCKET_MASK = BUCKET_COUNT - 1;
    /** Same cap as rust-core/src/spatial_grid.rs MAX_PROBE_RADIUS. */
    private static final double MAX_PROBE_RADIUS = 256.0;

    private static int len(double[] a) {
        return a == null ? 0 : a.length;
    }

    private static int len(float[] a) {
        return a == null ? 0 : a.length;
    }

    private static int len(int[] a) {
        return a == null ? 0 : a.length;
    }

    private static final class Scratch {
        final int[] heads = new int[BUCKET_COUNT];
        int[] next = new int[256];
        int[] cellX = new int[256];
        int[] cellZ = new int[256];

        void ensureEmitterCapacity(int n) {
            if (next.length < n) {
                int cap = Math.max(n, next.length * 2);
                next = new int[cap];
                cellX = new int[cap];
                cellZ = new int[cap];
            }
        }
    }

    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private SpatialVibrationGridFallback() {}

    private static int hashCell(int cx, int cz) {
        int h = (cx * 0x9E3779B1) ^ (cz * 0x85EBCA6B);
        return (h ^ (h >>> 16)) & BUCKET_MASK;
    }

    public static int matchHunters(
            int hunterCount,
            double[] hunterX,
            double[] hunterY,
            double[] hunterZ,
            float[] hunterRange,
            int emitterCount,
            double[] emitterX,
            double[] emitterY,
            double[] emitterZ,
            float[] emitterRadius,
            int[] outMatchedIdx
    ) {
        // Never index past any array (mirrors the Rust core's min-length clamp).
        int hLen = Math.min(hunterCount, len(outMatchedIdx));
        hLen = Math.min(hLen, Math.min(len(hunterX), Math.min(len(hunterY), Math.min(len(hunterZ), len(hunterRange)))));
        if (hLen <= 0) {
            return 0;
        }
        int eLen = Math.max(0, emitterCount);
        eLen = Math.min(eLen, Math.min(len(emitterX), Math.min(len(emitterY), Math.min(len(emitterZ), len(emitterRadius)))));
        if (eLen == 0) {
            for (int hi = 0; hi < hLen; hi++) {
                outMatchedIdx[hi] = -1;
            }
            return 0;
        }

        Scratch grid = SCRATCH.get();
        Arrays.fill(grid.heads, -1);
        grid.ensureEmitterCapacity(eLen);

        double maxEmitterR = 0.0;
        for (int ei = 0; ei < eLen; ei++) {
            double er = emitterRadius[ei];
            if (Double.isFinite(er) && er > maxEmitterR) {
                maxEmitterR = er;
            }
            int cx = (int) Math.floor(emitterX[ei] * INV_CELL_SIZE);
            int cz = (int) Math.floor(emitterZ[ei] * INV_CELL_SIZE);
            grid.cellX[ei] = cx;
            grid.cellZ[ei] = cz;
            int bucket = hashCell(cx, cz);
            grid.next[ei] = grid.heads[bucket];
            grid.heads[bucket] = ei;
        }

        int matched = 0;
        for (int hi = 0; hi < hLen; hi++) {
            double hx = hunterX[hi];
            double hy = hunterY[hi];
            double hz = hunterZ[hi];
            double hr = hunterRange[hi];
            if (!Double.isFinite(hx) || !Double.isFinite(hy) || !Double.isFinite(hz)) {
                outMatchedIdx[hi] = -1;
                continue;
            }
            // Capped radius: an infinite one would overflow the int cell loop and never end.
            double probeR = Math.min(MAX_PROBE_RADIUS,
                    (Double.isFinite(hr) && hr > 0.0) ? Math.min(maxEmitterR, hr) : maxEmitterR);
            if (probeR <= 0.0) {
                outMatchedIdx[hi] = -1;
                continue;
            }

            int minCx = (int) Math.floor((hx - probeR) * INV_CELL_SIZE);
            int maxCx = (int) Math.floor((hx + probeR) * INV_CELL_SIZE);
            int minCz = (int) Math.floor((hz - probeR) * INV_CELL_SIZE);
            int maxCz = (int) Math.floor((hz + probeR) * INV_CELL_SIZE);

            int bestIdx = -1;
            double bestDistSq = Double.POSITIVE_INFINITY;

            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    int ei = grid.heads[hashCell(cx, cz)];
                    while (ei >= 0) {
                        if (grid.cellX[ei] == cx && grid.cellZ[ei] == cz) {
                            double er = emitterRadius[ei];
                            double limit = Math.min(MAX_PROBE_RADIUS,
                                    (Double.isFinite(hr) && hr > 0.0) ? Math.min(er, hr) : er);
                            if (limit > 0.0) {
                                double dx = emitterX[ei] - hx;
                                double dy = emitterY[ei] - hy;
                                double dz = emitterZ[ei] - hz;
                                double distSq = dx * dx + dy * dy + dz * dz;
                                if (distSq <= limit * limit && distSq < bestDistSq) {
                                    bestDistSq = distSq;
                                    bestIdx = ei;
                                }
                            }
                        }
                        ei = grid.next[ei];
                    }
                }
            }

            outMatchedIdx[hi] = bestIdx;
            if (bestIdx >= 0) {
                matched++;
            }
        }
        return matched;
    }
}
