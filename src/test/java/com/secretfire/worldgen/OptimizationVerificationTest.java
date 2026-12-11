package com.secretfire.worldgen;

import com.secretfire.nativebridge.DeadEarthTerrainFallback;
import com.secretfire.nativebridge.NativeLoader;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.nativebridge.SpatialVibrationGridFallback;

/**
 * Self-contained Java verification suite validating:
 * 1. Automatic pure-Java fallback behavior when native libraries are not loaded.
 * 2. Bit-accurate / float-accurate parity between live Rust JNI batch kernels and Java fallbacks.
 * 3. Spatial hash grid nearest-emitter matching across cell boundaries and zero-emitter cases.
 * 4. Thread-local 16x16 chunk column cache hit/eviction consistency and density equivalence.
 */
public final class OptimizationVerificationTest {
    private static final float FLOAT_EPS = 1.0e-5f;

    public static void main(String[] args) {
        verifyPreLoadPureJavaFallbacks();
        verifyNativeRustParityAndCache();
        com.secretfire.nativebridge.VoxelSwarmTest.verify();
        verifyForcedFallbackRecovery();
        com.secretfire.journal.EngineerJournalDataTest.verify();
        com.secretfire.client.EmberCodexLogicTest.verify();
        com.secretfire.world.BalanceAndLoopTest.verify();
        CreatureAndBossTest.verify();
        VisualAndShaderTest.verify();
        MenuLayoutTest.verify();
        ModCompatTest.verify();
        AuthenticityAndClarityTest.verify();
        SecurityAndPacketTest.verify();
        PixelArtQualityTest.verify();
        AiAndBalanceTest.verify();
        TextureAndArmorUnityTest.verify();
        VisualPolishTest.verify();
        PlanetNineAtmosphereTest.verify();
        RealismAndBalanceTest.verify();
        CosmicAndCodexTest.verify();
        ShaderCompatAndPerfTest.verify();
        BugFixRegressionTest.verify();
        PlayerTrustRegressionTest.verify();
        LocalizationKeyCoverageTest.verify();
        StabilityTest.verify();
        PreReleaseRegressionTest.verify();
        try {
            com.secretfire.LocalizationIntegrityTest.verifyAll();
            com.secretfire.ReleaseReadinessTest.verifyAll();
        } catch (java.io.IOException ex) {
            throw new RuntimeException(ex);
        }
        System.out.println("ALL_PLANET9_OPTIMIZATION_CHECKS_PASSED");
    }

    private static void verifyPreLoadPureJavaFallbacks() {
        assertTrue(!NativeLoader.isLoaded(), "NativeLoader must start unloaded before explicit load()");

        // Fire / tactic / memory fallbacks must operate cleanly without crashing
        SecretFireBridge.onResetRuntimeState();
        long bossPacked = SecretFireBridge.evaluateBossTactic(
                1, 100L, 4.5f, 0.5f, 0.1f, -0.1f, 0,
                false, false, false, 0.9f, 0.8f, false, 0
        );
        assertTrue(bossPacked >= 0L, "Boss tactic fallback returned non-negative packed command");

        // Worldgen batch fallbacks must match direct Java kernel
        float[] viaBridge = new float[16 * 16 * 4];
        float[] viaFallback = new float[16 * 16 * 4];
        int written = SecretFireBridge.sampleDeadEarthChunkColumns(0x91A2B3C4D5E6F708L, -32, 16, viaBridge);
        DeadEarthTerrainFallback.sampleChunkColumns(0x91A2B3C4D5E6F708L, -32, 16, viaFallback);
        assertEquals(16 * 16 * 4, written, "Pre-load chunk column batch count");
        assertArrayClose(viaBridge, viaFallback, FLOAT_EPS, "Pre-load chunk columns match fallback");

        // Spatial grid fallback
        verifySpatialGridDataset(false);
    }

    private static void verifyNativeRustParityAndCache() {
        boolean loaded = NativeLoader.load();
        assertTrue(loaded && NativeLoader.isLoaded(), "NativeLoader.load() must succeed on Windows x86_64");

        long seed = 0x123456789ABCDEF0L;

        // 1. 16x16 chunk columns parity (positive, origin, and negative chunks)
        int[][] chunkOrigins = {{0, 0}, {-32, -48}, {128, -96}};
        float[] rustCols = new float[256 * 4];
        float[] javaCols = new float[256 * 4];
        for (int[] origin : chunkOrigins) {
            int rw = SecretFireBridge.sampleDeadEarthChunkColumns(seed, origin[0], origin[1], rustCols);
            int jw = DeadEarthTerrainFallback.sampleChunkColumns(seed, origin[0], origin[1], javaCols);
            assertEquals(1024, rw, "Rust chunk column float count");
            assertEquals(rw, jw, "Chunk column count parity");
            assertArrayClose(rustCols, javaCols, FLOAT_EPS,
                    "Rust vs Java chunk columns parity at (" + origin[0] + "," + origin[1] + ")");
        }

        // 2. Climate batch parity (temperature + humidity, coarse cell stepping)
        float[] rustTemp = new float[64];
        float[] javaTemp = new float[64];
        int tr = SecretFireBridge.sampleDeadEarthClimateBatch(seed, false, -64, 4, 8, -32, 4, 8, rustTemp);
        int tj = DeadEarthTerrainFallback.sampleClimateBatch(seed, false, -64, 4, 8, -32, 4, 8, javaTemp);
        assertEquals(64, tr, "Rust temp batch count");
        assertEquals(tr, tj, "Temp batch count parity");
        assertArrayClose(rustTemp, javaTemp, FLOAT_EPS, "Rust vs Java temperature batch parity");

        float[] rustHum = new float[64];
        float[] javaHum = new float[64];
        int hr = SecretFireBridge.sampleDeadEarthClimateBatch(seed, true, -64, 4, 8, -32, 4, 8, rustHum);
        int hj = DeadEarthTerrainFallback.sampleClimateBatch(seed, true, -64, 4, 8, -32, 4, 8, javaHum);
        assertEquals(64, hr, "Rust humidity batch count");
        assertEquals(hr, hj, "Humidity batch count parity");
        assertArrayClose(rustHum, javaHum, FLOAT_EPS, "Rust vs Java humidity batch parity");

        // 3. 3D geology volume batch parity
        int sx = 6, sy = 10, sz = 6;
        float[] rustVol = new float[sx * sy * sz];
        float[] javaVol = new float[sx * sy * sz];
        int vr = SecretFireBridge.sampleDeadEarthGeologyVolumeBatch(
                seed, -16, 4, sx, 24, 8, sy, 48, 4, sz, rustVol
        );
        int vj = DeadEarthTerrainFallback.sampleGeologyVolumeBatch(
                seed, -16, 4, sx, 24, 8, sy, 48, 4, sz, javaVol
        );
        assertEquals(sx * sy * sz, vr, "Rust geology volume count");
        assertEquals(vr, vj, "Geology volume count parity");
        assertArrayClose(rustVol, javaVol, FLOAT_EPS, "Rust vs Java 3D geology volume parity");

        // 4. Thread-local 4-slot 16x16 chunk cache parity & LRU eviction (> 4 chunks)
        int volIdx = 0;
        for (int iz = 0; iz < sz; iz++) {
            int z = 48 + iz * 4;
            for (int ix = 0; ix < sx; ix++) {
                int x = -16 + ix * 4;
                for (int iy = 0; iy < sy; iy++) {
                    int y = 24 + iy * 8;
                    float cachedDensity = DeadEarthTerrainColumnCache.sampleDensityPoint(seed, x, y, z);
                    assertClose(rustVol[volIdx], cachedDensity, FLOAT_EPS,
                            "Volume batch vs cached point density at (" + x + "," + y + "," + z + ")");
                    volIdx++;
                }
            }
        }
        // Evict across 6 distinct chunks and confirm deterministic re-sampling
        float expectedNeg = DeadEarthTerrainColumnCache.sampleColumnField(seed, -13, -7, DeadEarthTerrainColumnCache.FIELD_SURFACE_HEIGHT);
        for (int c = 1; c <= 6; c++) {
            DeadEarthTerrainColumnCache.sampleColumnField(seed, c * 32, c * 16, DeadEarthTerrainColumnCache.FIELD_TEMP);
        }
        float reloadedNeg = DeadEarthTerrainColumnCache.sampleColumnField(seed, -13, -7, DeadEarthTerrainColumnCache.FIELD_SURFACE_HEIGHT);
        assertClose(expectedNeg, reloadedNeg, FLOAT_EPS, "LRU chunk cache reload determinism");

        // 5. Spatial vibration hash-grid live Rust JNI parity
        verifySpatialGridDataset(true);

        // 6. DeadEarthSeedContext & fillGeologyColumn parity across plains + rough mountains + y <= 14
        verifySeedContextAndGeologyColumn(seed);
    }

    private static void verifySeedContextAndGeologyColumn(long seed) {
        assertTrue(!DeadEarthSeedContext.hasSeed(), "SeedContext starts empty");
        assertTrue(DeadEarthSeedContext.currentSeed() == DeadEarthSeedContext.DEFAULT_SEED, "Default seed when empty");
        DeadEarthSeedContext.push(seed);
        try {
            assertTrue(DeadEarthSeedContext.hasSeed(), "SeedContext active after push");
            assertTrue(DeadEarthSeedContext.currentSeed() == seed, "SeedContext returns pushed seed");
            DeadEarthSeedContext.push(seed ^ 0x55AA55AA55AA55AAL);
            assertTrue(DeadEarthSeedContext.currentSeed() == (seed ^ 0x55AA55AA55AA55AAL), "Nested SeedContext");
            DeadEarthSeedContext.pop();
            assertTrue(DeadEarthSeedContext.currentSeed() == seed, "Outer SeedContext restored");
        } finally {
            DeadEarthSeedContext.pop();
        }
        assertTrue(!DeadEarthSeedContext.hasSeed(), "SeedContext empty after pop");

        // Find at least one plain column (roughness <= 0.01) and one rough mountain column (roughness > 0.01)
        int plainX = 0, plainZ = 0, roughX = Integer.MIN_VALUE, roughZ = Integer.MIN_VALUE;
        for (int gx = -2048; gx <= 2048 && roughX == Integer.MIN_VALUE; gx += 64) {
            for (int gz = -2048; gz <= 2048; gz += 64) {
                float r = DeadEarthTerrainColumnCache.sampleColumnField(seed, gx, gz, DeadEarthTerrainColumnCache.FIELD_CLIFF_ROUGHNESS);
                if (r > 0.01f) {
                    roughX = gx;
                    roughZ = gz;
                    break;
                }
            }
        }
        assertTrue(roughX != Integer.MIN_VALUE, "Found rough mountain column for fillGeologyColumn test");

        int[][] testCols = {{plainX, plainZ}, {roughX, roughZ}};
        for (int[] col : testCols) {
            int y0 = -16, stepY = 8, count = 24;
            double[] filled = new double[count];
            DeadEarthTerrainColumnCache.fillGeologyColumn(seed, col[0], y0, stepY, col[1], count, filled);
            for (int i = 0; i < count; i++) {
                int y = y0 + i * stepY;
                double expected = DeadEarthTerrainColumnCache.sampleDensityPoint(seed, col[0], y, col[1]);
                assertClose((float) expected, (float) filled[i], FLOAT_EPS,
                        "fillGeologyColumn parity at (" + col[0] + "," + y + "," + col[1] + ")");
            }
        }
    }

    private static void verifyForcedFallbackRecovery() {
        // Simulate a platform runtime link error after load; bridge must switch smoothly to Java fallback
        NativeLoader.markUnavailable(new UnsatisfiedLinkError("Simulated unsupported OS ABI"));
        assertTrue(!NativeLoader.isLoaded(), "NativeLoader.markUnavailable clears loaded flag");

        float[] fallbackCols = new float[256 * 4];
        float[] directCols = new float[256 * 4];
        int n = SecretFireBridge.sampleDeadEarthChunkColumns(0x55AA55AA55AA55AAL, 16, -16, fallbackCols);
        DeadEarthTerrainFallback.sampleChunkColumns(0x55AA55AA55AA55AAL, 16, -16, directCols);
        assertEquals(1024, n, "Post-failure fallback chunk column count");
        assertArrayClose(fallbackCols, directCols, FLOAT_EPS, "Post-failure bridge matches Java kernel");

        verifySpatialGridDataset(false);
    }

    private static void verifySpatialGridDataset(boolean viaRustActive) {
        double[] hx = {15.9, 100.0, 20.0, -32.2};
        double[] hy = {64.0, 64.0, 64.0, 40.0};
        double[] hz = {16.1, 100.0, 20.0, -16.4};
        float[] hRange = {24.0f, 24.0f, 24.0f, 24.0f};

        double[] ex = {16.2, 22.0, -35.0, 500.0};
        double[] ey = {64.0, 64.0, 40.0, 64.0};
        double[] ez = {15.8, 22.0, -17.0, 500.0};
        float[] eRad = {12.0f, 18.0f, 10.0f, 16.0f};

        int[] actual = new int[4];
        int[] expected = new int[4];
        int bridgeMatches = SecretFireBridge.matchSeismicSpatialGrid(4, hx, hy, hz, hRange, 4, ex, ey, ez, eRad, actual);
        int javaMatches = SpatialVibrationGridFallback.matchHunters(4, hx, hy, hz, hRange, 4, ex, ey, ez, eRad, expected);

        assertEquals(3, javaMatches, "Expected 3 matched hunters out of 4");
        assertEquals(javaMatches, bridgeMatches, (viaRustActive ? "Rust" : "Java") + " spatial grid match count");
        assertEquals(0, actual[0], "Hunter 0 crosses 16m cell boundary to match emitter 0");
        assertEquals(-1, actual[1], "Hunter 1 out of range returns -1");
        assertEquals(1, actual[2], "Hunter 2 matches nearest emitter 1 over emitter 0");
        assertEquals(2, actual[3], "Hunter 3 in negative coords matches emitter 2");
        for (int i = 0; i < 4; i++) {
            assertEquals(expected[i], actual[i], "Spatial grid match slot " + i);
        }

        // Zero emitters clears all outputs to -1 cleanly
        int zeroMatches = SecretFireBridge.matchSeismicSpatialGrid(4, hx, hy, hz, hRange, 0, ex, ey, ez, eRad, actual);
        assertEquals(0, zeroMatches, "Zero emitters produce 0 matches");
        for (int i = 0; i < 4; i++) {
            assertEquals(-1, actual[i], "Zero emitters clear slot " + i + " to -1");
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Verification failed: " + msg);
        }
    }

    private static void assertEquals(int expected, int actual, String msg) {
        if (expected != actual) {
            throw new AssertionError("Verification failed (" + msg + "): expected=" + expected + " actual=" + actual);
        }
    }

    private static void assertClose(float expected, float actual, float eps, String msg) {
        if (Float.isNaN(actual) || Math.abs(expected - actual) > eps) {
            throw new AssertionError("Verification failed (" + msg + "): expected=" + expected + " actual=" + actual);
        }
    }

    private static void assertArrayClose(float[] actual, float[] expected, float eps, String msg) {
        if (actual.length != expected.length) {
            throw new AssertionError("Length mismatch (" + msg + ")");
        }
        for (int i = 0; i < actual.length; i++) {
            if (Float.isNaN(actual[i]) || Math.abs(actual[i] - expected[i]) > eps) {
                throw new AssertionError(
                        "Mismatch at index " + i + " (" + msg + "): expected=" + expected[i] + " actual=" + actual[i]
                );
            }
        }
    }
}
