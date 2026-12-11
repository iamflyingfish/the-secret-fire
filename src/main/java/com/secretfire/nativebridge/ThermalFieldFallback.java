package com.secretfire.nativebridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java fallback mirror of rust-core/src/thermal_field.rs for platforms
 * without the native secret_fire_core library. Kept behaviour-identical to the Rust core:
 * NaN/Infinity input is ignored, a full field evicts its coldest quarter, and every entry point
 * is synchronized so compound updates never race.
 */
final class ThermalFieldFallback {
    private static final int CELL_SHIFT = 1;
    private static final int MAX_CELLS = 4096;
    private static final float PRUNE_THRESHOLD = 0.03f;
    private static final int SOURCE_HEATER_DECOY = 2;

    private static final class Cell {
        final int cx, cy, cz;
        float heat;
        int kind;
        long lastTick;

        Cell(int cx, int cy, int cz, float heat, int kind, long lastTick) {
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.heat = heat;
            this.kind = kind;
            this.lastTick = lastTick;
        }
    }

    private static final Map<Long, Cell> CELLS = new HashMap<>();

    private ThermalFieldFallback() {}

    private static long packKey(int cx, int cy, int cz) {
        long ux = cx & 0x3FFFFFL;
        long uy = cy & 0xFFFFFL;
        long uz = cz & 0x3FFFFFL;
        return (ux << 42) | (uy << 22) | uz;
    }

    private static int len(double[] a) { return a == null ? 0 : a.length; }
    private static int len(float[] a) { return a == null ? 0 : a.length; }
    private static int len(int[] a) { return a == null ? 0 : a.length; }

    static synchronized void reset() {
        CELLS.clear();
    }

    static synchronized int depositBatch(
            int count,
            double[] xs,
            double[] ys,
            double[] zs,
            float[] heats,
            int[] kinds,
            long worldTick
    ) {
        int n = Math.min(count, Math.min(len(xs), Math.min(len(ys), Math.min(len(zs), Math.min(len(heats), len(kinds))))));
        for (int i = 0; i < n; i++) {
            if (!Double.isFinite(xs[i]) || !Double.isFinite(ys[i]) || !Double.isFinite(zs[i]) || !Float.isFinite(heats[i])) {
                continue;
            }
            float h = Math.max(0.0f, Math.min(3.0f, heats[i]));
            if (h < PRUNE_THRESHOLD) continue;
            int cx = ((int) Math.floor(xs[i])) >> CELL_SHIFT;
            int cy = ((int) Math.floor(ys[i])) >> CELL_SHIFT;
            int cz = ((int) Math.floor(zs[i])) >> CELL_SHIFT;
            int kind = Math.max(0, Math.min(3, kinds[i]));
            long key = packKey(cx, cy, cz);
            Cell c = CELLS.get(key);
            if (c != null) {
                if (h >= c.heat || kind >= c.kind) {
                    c.heat = Math.max(h, Math.min(3.0f, c.heat * 0.35f + h));
                    if (kind >= c.kind || h > c.heat * 0.9f) c.kind = kind;
                }
                c.lastTick = worldTick;
            } else {
                if (CELLS.size() >= MAX_CELLS) {
                    pruneColdestQuarter();
                }
                CELLS.put(key, new Cell(cx, cy, cz, h, kind, worldTick));
            }
        }
        return CELLS.size();
    }

    /** Evicts exactly the coldest quarter (at least one), ordered by (heat, key), like the Rust core. */
    private static void pruneColdestQuarter() {
        if (CELLS.isEmpty()) {
            return;
        }
        List<Map.Entry<Long, Cell>> order = new ArrayList<>(CELLS.entrySet());
        order.sort((a, b) -> {
            int byHeat = Float.compare(a.getValue().heat, b.getValue().heat);
            return byHeat != 0 ? byHeat : Long.compare(a.getKey(), b.getKey());
        });
        int evict = Math.max(1, order.size() / 4);
        List<Long> keys = new ArrayList<>(evict);
        for (int i = 0; i < evict; i++) {
            keys.add(order.get(i).getKey());
        }
        for (Long key : keys) {
            CELLS.remove(key);
        }
    }

    static synchronized int decayAndPrune(long worldTick, float decayFactor) {
        if (!Float.isFinite(decayFactor)) {
            return CELLS.size(); // a NaN factor would wipe or poison the whole field
        }
        float f = Math.max(0.50f, Math.min(0.999f, decayFactor));
        Iterator<Map.Entry<Long, Cell>> it = CELLS.entrySet().iterator();
        while (it.hasNext()) {
            Cell c = it.next().getValue();
            if (worldTick > c.lastTick) {
                c.heat *= f;
            }
            if (!(c.heat >= PRUNE_THRESHOLD)) { // also drops NaN
                it.remove();
            }
        }
        return CELLS.size();
    }

    static synchronized int queryBatch(
            int agentCount,
            double[] ax,
            double[] ay,
            double[] az,
            float[] aranges,
            double[] outTx,
            double[] outTy,
            double[] outTz,
            float[] outHeat,
            int[] outKind
    ) {
        int n = Math.min(agentCount, Math.min(len(ax), Math.min(len(ay), Math.min(len(az), len(aranges)))));
        n = Math.min(n, Math.min(len(outTx), Math.min(len(outTy), Math.min(len(outTz), Math.min(len(outHeat), len(outKind))))));
        if (n <= 0) {
            return 0;
        }
        if (CELLS.isEmpty()) {
            for (int i = 0; i < n; i++) {
                outHeat[i] = 0.0f;
                outKind[i] = -1;
            }
            return 0;
        }
        int hits = 0;
        for (int i = 0; i < n; i++) {
            double px = ax[i], py = ay[i], pz = az[i];
            if (!Double.isFinite(px) || !Double.isFinite(py) || !Double.isFinite(pz)) {
                outHeat[i] = 0.0f;
                outKind[i] = -1;
                continue;
            }
            double range = Float.isFinite(aranges[i]) ? Math.max(1.0, aranges[i]) : 1.0;
            double rangeSq = range * range;
            float bestScore = 0.0f, bestHeat = 0.0f;
            int bestKind = -1;
            double bx = px, by = py, bz = pz;
            for (Cell c : CELLS.values()) {
                double cx = (c.cx << CELL_SHIFT) + 1.0;
                double cy = (c.cy << CELL_SHIFT) + 1.0;
                double cz = (c.cz << CELL_SHIFT) + 1.0;
                double dx = cx - px, dy = cy - py, dz = cz - pz;
                double distSq = dx * dx + dy * dy + dz * dz;
                if (distSq > rangeSq) continue;
                float dist = (float) Math.sqrt(distSq);
                float bonus = c.kind == SOURCE_HEATER_DECOY ? 1.18f : 1.0f;
                float score = (c.heat * bonus) / (1.0f + dist * 0.09f);
                if (score > bestScore) {
                    bestScore = score;
                    bestHeat = c.heat;
                    bestKind = c.kind;
                    bx = cx;
                    by = cy;
                    bz = cz;
                }
            }
            outTx[i] = bx;
            outTy[i] = by;
            outTz[i] = bz;
            outHeat[i] = bestHeat;
            outKind[i] = bestKind;
            if (bestKind >= 0) hits++;
        }
        return hits;
    }
}
