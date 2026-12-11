package com.secretfire.worldgen;

import com.secretfire.nativebridge.DeadEarthTerrainFallback;
import com.secretfire.nativebridge.SecretFireBridge;
import net.minecraft.util.Mth;

/**
 * Thread-local 4-slot 16x16 chunk column cache and reusable primitive scratch buffers
 * for zero-allocation batch worldgen across C2ME/vanilla background chunk workers.
 */
final class DeadEarthTerrainColumnCache {
    static final int FIELD_TEMP = 0;
    static final int FIELD_HUMIDITY = 1;
    static final int FIELD_SURFACE_HEIGHT = 2;
    static final int FIELD_CLIFF_ROUGHNESS = 3;

    private static final int CHUNK_SLOTS = 8;

    private static final class ChunkSlot {
        boolean valid = false;
        long seed;
        int chunkX;
        int chunkZ;
        int stamp;
        final float[] packed = new float[256 * 4];
    }

    private static final class WorkerState {
        final ChunkSlot[] slots = new ChunkSlot[CHUNK_SLOTS];
        int nextStamp = 1;
        float[] batchBuffer = new float[16384];

        WorkerState() {
            for (int i = 0; i < CHUNK_SLOTS; i++) {
                slots[i] = new ChunkSlot();
            }
        }

        float[] borrowBatchBuffer(int needed) {
            if (batchBuffer.length < needed) {
                batchBuffer = new float[Math.max(needed, batchBuffer.length * 2)];
            }
            return batchBuffer;
        }

        ChunkSlot acquireChunk(long seed, int x, int z) {
            int cx = x >> 4;
            int cz = z >> 4;
            ChunkSlot oldest = slots[0];
            for (int i = 0; i < CHUNK_SLOTS; i++) {
                ChunkSlot slot = slots[i];
                if (slot.valid && slot.chunkX == cx && slot.chunkZ == cz && slot.seed == seed) {
                    slot.stamp = nextStamp++;
                    return slot;
                }
                if (!slot.valid || slot.stamp < oldest.stamp) {
                    oldest = slot;
                }
            }
            oldest.seed = seed;
            oldest.chunkX = cx;
            oldest.chunkZ = cz;
            oldest.stamp = nextStamp++;
            oldest.valid = true;
            SecretFireBridge.sampleDeadEarthChunkColumns(seed, cx << 4, cz << 4, oldest.packed);
            return oldest;
        }
    }

    private static final ThreadLocal<WorkerState> WORKER_STATE = ThreadLocal.withInitial(WorkerState::new);

    private DeadEarthTerrainColumnCache() {}

    static float[] borrowBatchBuffer(int needed) {
        return WORKER_STATE.get().borrowBatchBuffer(needed);
    }

    static float sampleColumnField(long seed, int x, int z, int fieldOffset) {
        ChunkSlot slot = WORKER_STATE.get().acquireChunk(seed, x, z);
        int lx = x & 15;
        int lz = z & 15;
        return slot.packed[((lz << 4) | lx) * 4 + fieldOffset];
    }

    static float sampleDensityPoint(long seed, int x, int y, int z) {
        ChunkSlot slot = WORKER_STATE.get().acquireChunk(seed, x, z);
        int idx = (((z & 15) << 4) | (x & 15)) * 4;
        float surfaceHeight = slot.packed[idx + FIELD_SURFACE_HEIGHT];
        float cliffRoughness = slot.packed[idx + FIELD_CLIFF_ROUGHNESS];
        return DeadEarthTerrainFallback.evaluateDensity(seed, x, y, z, surfaceHeight, cliffRoughness);
    }

    static void fillGeologyColumn(long seed, int x, int y0, int stepY, int z, int count, double[] outArray) {
        WorkerState state = WORKER_STATE.get();
        ChunkSlot slot = state.acquireChunk(seed, x, z);
        int idx = (((z & 15) << 4) | (x & 15)) * 4;
        float surfaceHeight = slot.packed[idx + FIELD_SURFACE_HEIGHT];
        float cliffRoughness = slot.packed[idx + FIELD_CLIFF_ROUGHNESS];
        if (cliffRoughness <= 0.01f) {
            for (int i = 0; i < count; i++) {
                int y = y0 + i * stepY;
                outArray[i] = y <= 14 ? 1.6f : Mth.clamp((surfaceHeight - y) / 9.0f, -2.0f, 2.0f);
            }
            return;
        }
        if (count <= 64) {
            for (int i = 0; i < count; i++) {
                int y = y0 + i * stepY;
                outArray[i] = DeadEarthTerrainFallback.evaluateDensity(seed, x, y, z, surfaceHeight, cliffRoughness);
            }
            return;
        }
        float[] out = state.borrowBatchBuffer(count);
        int written = SecretFireBridge.sampleDeadEarthGeologyVolumeBatch(
                seed, x, 1, 1, y0, stepY, count, z, 1, 1, out
        );
        if (written >= count) {
            for (int i = 0; i < count; i++) {
                outArray[i] = out[i];
            }
        } else {
            for (int i = 0; i < count; i++) {
                int y = y0 + i * stepY;
                outArray[i] = DeadEarthTerrainFallback.evaluateDensity(seed, x, y, z, surfaceHeight, cliffRoughness);
            }
        }
    }
}
