package com.secretfire.nativebridge;

import net.minecraft.util.Mth;

/**
 * Pure-Java deterministic worldgen kernel for Planet 9 (secretfire:dead_earth).
 * Mirrors {@code rust-core/src/worldgen.rs} bit-for-bit so unsupported native platforms
 * automatically generate identical terrain and climate without crashing.
 */
public final class DeadEarthTerrainFallback {
    private DeadEarthTerrainFallback() {}

    public static int sampleClimateBatch(
            long seed,
            boolean humidityMode,
            int minX,
            int stepX,
            int sizeX,
            int minZ,
            int stepZ,
            int sizeZ,
            float[] outCols
    ) {
        int needed = sizeX * sizeZ;
        if (sizeX <= 0 || sizeZ <= 0 || outCols == null || outCols.length < needed) {
            return 0;
        }
        int idx = 0;
        for (int iz = 0; iz < sizeZ; iz++) {
            int z = minZ + iz * stepZ;
            for (int ix = 0; ix < sizeX; ix++) {
                int x = minX + ix * stepX;
                outCols[idx++] = humidityMode ? sampleHumidity(seed, x, z) : sampleTemperature(seed, x, z);
            }
        }
        return needed;
    }

    public static int sampleGeologyVolumeBatch(
            long seed,
            int minX,
            int stepX,
            int sizeX,
            int minY,
            int stepY,
            int sizeY,
            int minZ,
            int stepZ,
            int sizeZ,
            float[] outDensities
    ) {
        int needed = sizeX * sizeY * sizeZ;
        if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0 || outDensities == null || outDensities.length < needed) {
            return 0;
        }
        int idx = 0;
        for (int iz = 0; iz < sizeZ; iz++) {
            int z = minZ + iz * stepZ;
            for (int ix = 0; ix < sizeX; ix++) {
                int x = minX + ix * stepX;
                float temp = sampleTemperature(seed, x, z);
                float hum = sampleHumidity(seed, x, z);
                float colSurface = evaluateSurfaceHeight(seed, x, z, temp, hum);
                float cliffRoughness = evaluateCliffRoughness(seed, x, z);
                if (cliffRoughness <= 0.01f) {
                    for (int iy = 0; iy < sizeY; iy++) {
                        int y = minY + iy * stepY;
                        outDensities[idx++] = y <= 14 ? 1.6f : Mth.clamp((colSurface - y) / 9.0f, -2.0f, 2.0f);
                    }
                } else {
                    for (int iy = 0; iy < sizeY; iy++) {
                        int y = minY + iy * stepY;
                        outDensities[idx++] = evaluateDensity(seed, x, y, z, colSurface, cliffRoughness);
                    }
                }
            }
        }
        return needed;
    }

    public static int sampleChunkColumns(long seed, int baseX, int baseZ, float[] outPacked) {
        int needed = 256 * 4;
        if (outPacked == null || outPacked.length < needed) {
            return 0;
        }
        int off = 0;
        for (int lz = 0; lz < 16; lz++) {
            int z = baseZ + lz;
            for (int lx = 0; lx < 16; lx++) {
                int x = baseX + lx;
                float temp = sampleTemperature(seed, x, z);
                float hum = sampleHumidity(seed, x, z);
                float surf = evaluateSurfaceHeight(seed, x, z, temp, hum);
                float rough = evaluateCliffRoughness(seed, x, z);
                outPacked[off] = temp;
                outPacked[off + 1] = hum;
                outPacked[off + 2] = surf;
                outPacked[off + 3] = rough;
                off += 4;
            }
        }
        return needed;
    }

    public static float sampleTemperature(long seed, int x, int z) {
        double dist = Math.hypot(x, z);
        if (dist <= 64.0) {
            return 0.0f;
        }
        double warpX = simplexFbm(x * 0.0014 + 31.0, z * 0.0014 - 17.0, 2, 2.0, 0.5, seed ^ 0x33A1L) * 68.0;
        double warpZ = simplexFbm(x * 0.0014 - 49.0, z * 0.0014 + 23.0, 2, 2.0, 0.5, seed ^ 0x47B5L) * 68.0;
        double val = simplexFbm((x + warpX) * 0.0022, (z + warpZ) * 0.0022, 3, 2.0, 0.5, seed ^ 0x7109L);
        float ramp = smoothstep(64.0f, 128.0f, (float) dist);
        return Mth.clamp((float) (val * 1.65) * ramp, -1.0f, 1.0f);
    }

    public static float sampleHumidity(long seed, int x, int z) {
        double dist = Math.hypot(x, z);
        if (dist <= 64.0) {
            return 0.0f;
        }
        double warpX = simplexFbm(x * 0.0015 - 61.0, z * 0.0015 + 43.0, 2, 2.0, 0.5, seed ^ 0x82C7L) * 58.0;
        double warpZ = simplexFbm(x * 0.0015 + 19.0, z * 0.0015 - 37.0, 2, 2.0, 0.5, seed ^ 0x95D1L) * 58.0;
        double val = simplexFbm((x + warpX) * 0.0024 + 105.0, (z + warpZ) * 0.0024 - 88.0, 3, 2.0, 0.5, seed ^ 0x62E3L);
        float ramp = smoothstep(64.0f, 128.0f, (float) dist);
        return Mth.clamp((float) (val * 1.55) * ramp, -1.0f, 1.0f);
    }

    public static float evaluateSurfaceHeight(long seed, int x, int z, float temp, float hum) {
        double warpX = simplexFbm(x * 0.0020, z * 0.0020, 2, 2.0, 0.50, seed ^ 0x11A3L) * 42.0;
        double warpZ = simplexFbm(x * 0.0020 + 41.3, z * 0.0020 - 27.9, 2, 2.0, 0.50, seed ^ 0x29B7L) * 42.0;
        double wx = x + warpX;
        double wz = z + warpZ;

        double plainSwell = simplexFbm(wx * 0.0018, wz * 0.0018, 3, 2.02, 0.45, seed ^ 0x44C1L);
        float plainElevation = 64.5f + (float) plainSwell * 3.2f;
        float microUndulation = (float) simplexFbm(x * 0.011, z * 0.011, 2, 2.0, 0.45, seed ^ 0x771EL) * 0.75f;

        float glacierMask = smoothstep(-0.20f, -0.46f, temp);
        float warmMask = smoothstep(0.20f, 0.46f, temp);
        float magneticMask = warmMask * smoothstep(0.14f, -0.18f, hum);
        float sulfurBasinMask = warmMask * smoothstep(-0.14f, 0.18f, hum);

        double ridgeField = simplexRidged(wx * 0.0021, wz * 0.0021, 4, seed ^ 0x6B29L);
        float mountainMask = smoothstep(0.62f, 0.94f, (float) ridgeField);
        float mountainBoost = mountainMask > 0.0f ? (float) Math.pow(mountainMask, 1.35) * 40.0f : 0.0f;

        float glacierTerrace = 0.0f;
        if (glacierMask > 0.005f) {
            double shelfRaw = (simplexFbm(wx * 0.0036, wz * 0.0036, 2, 2.0, 0.45, seed ^ 0xB412L) * 0.5 + 0.5) * 3.2;
            float stepped = (float) (Math.floor(shelfRaw) + smoothstep(0.70f, 1.0f, (float) (shelfRaw - Math.floor(shelfRaw)))) * 4.2f;
            glacierTerrace = stepped * glacierMask;
        }

        float sulfurBowl = 0.0f;
        if (sulfurBasinMask > 0.005f) {
            double bowlNoise = simplexFbm(wx * 0.0042 - 19.0, wz * 0.0042 + 27.0, 2, 2.0, 0.45, seed ^ 0xC831L);
            float sink = -11.5f + (float) (bowlNoise * 3.8);
            sulfurBowl = sink * sulfurBasinMask;
        }

        double fWarpX = simplexFbm(x * 0.0034 + 19.7, z * 0.0034 - 11.4, 2, 2.02, 0.50, seed ^ 0x91D3L) * 48.0;
        double fWarpZ = simplexFbm(x * 0.0034 - 53.1, z * 0.0034 + 29.8, 2, 2.02, 0.50, seed ^ 0xA82FL) * 48.0;
        double fissureSignal = Math.abs(simplexFbm((x + fWarpX) * 0.0026, (z + fWarpZ) * 0.0026, 3, 2.02, 0.48, seed ^ 0x5E11L));
        double fissureWidth = Mth.lerp(magneticMask, 0.056, 0.125);
        float fissureCarve = 0.0f;
        if (fissureSignal < fissureWidth) {
            float u = (float) (1.0 - fissureSignal / fissureWidth);
            float gorgeWall = smoothstep(0.06f, 0.42f, u) * 0.45f + smoothstep(0.46f, 0.88f, u) * 0.55f;
            fissureCarve = -Mth.lerp(magneticMask, 26.0f, 32.0f) * gorgeWall;
        }
        float canyonRim = magneticMask * smoothstep(0.55f, 0.88f, (float) ridgeField) * 14.0f;

        float calderaMask =
                smoothstep(0.42f, 0.62f, temp) * (1.0f - smoothstep(0.28f, 0.52f, Math.abs(hum)));
        float rawHeight = plainElevation + microUndulation + mountainBoost + glacierTerrace + sulfurBowl + fissureCarve + canyonRim;
        if (calderaMask > 0.002f) {
            float flankT = smoothstep(0.06f, 0.72f, calderaMask);
            float summitT = smoothstep(0.68f, 0.94f, calderaMask);
            float rimRidge = (float) Math.sin((double) flankT * Math.PI * 3.0) * 0.75f * (1.0f - summitT);
            float flankLift = flankT * 26.0f + rimRidge;
            float summitBowl = 95.5f - summitT * 4.5f + microUndulation * 0.6f;
            float shaped = plainElevation + microUndulation
                    + (mountainBoost + canyonRim + fissureCarve) * (1.0f - summitT * 0.85f) + flankLift;
            rawHeight = Mth.lerp(summitT, shaped, summitBowl);
        }

        float distOrigin = (float) Math.hypot(x, z);
        if (distOrigin < 36.0f) {
            float anchorHeight = 68.5f + Math.max(0.0f, (distOrigin - 13.0f) * 0.16f);
            float blend = smoothstep(18.0f, 36.0f, distOrigin);
            rawHeight = Mth.lerp(blend, anchorHeight, rawHeight);
        }

        return Mth.clamp(rawHeight, 28.0f, 118.0f);
    }

    public static float evaluateCliffRoughness(long seed, int x, int z) {
        double ridgeVal = simplexRidged(x * 0.0021, z * 0.0021, 3, seed ^ 0x6B29L);
        return smoothstep(0.68f, 0.80f, (float) ridgeVal) * 0.55f;
    }

    public static float evaluateDensity(long seed, int x, int y, int z, float surfaceHeight, float roughness) {
        if (y <= 14) {
            return 1.6f;
        }
        float base = (surfaceHeight - y) / 9.0f;
        if (roughness <= 0.01f) {
            return Mth.clamp(base, -2.0f, 2.0f);
        }
        float rock3d = (float) valueNoise3(x * 0.075, y * 0.095, z * 0.075, seed ^ 0x3D99L);
        float nearSurface = 1.0f - Math.min(1.0f, Math.abs(surfaceHeight - y) / 14.0f);
        float detail = rock3d * 0.10f * roughness * (1.0f - nearSurface);
        return Mth.clamp(base + detail, -2.0f, 2.0f);
    }

    public static double simplexFbm(double x, double z, int octaves, double lacunarity, double gain, long salt) {
        double sum = 0.0;
        double amp = 1.0;
        double freq = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            double ox = i * 17.31;
            double oz = i * 29.73;
            sum += amp * simplex2(x * freq + ox, z * freq + oz, salt + i * 0x9E3779B97F4A7C15L);
            norm += amp;
            amp *= gain;
            freq *= lacunarity;
        }
        return norm > 0.0 ? sum / norm : 0.0;
    }

    public static float smoothstep(float e0, float e1, float x) {
        // Same as rust-core worldgen::smoothstep_f32: descending edges keep their direction.
        float diff = e1 - e0;
        if (Math.abs(diff) < 1.0e-5f) {
            return x >= e1 ? 1.0f : 0.0f;
        }
        float t = Mth.clamp((x - e0) / diff, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static double simplexRidged(double x, double z, int octaves, long salt) {
        double sum = 0.0;
        double amp = 0.55;
        double freq = 1.0;
        double norm = 0.0;
        double weight = 1.0;
        for (int i = 0; i < octaves; i++) {
            double n = 1.0 - Math.abs(simplex2(x * freq + i * 13.7, z * freq - i * 21.1, salt + i * 0xBF58476D1CE4E5B9L));
            n = n * n * weight;
            weight = clamp01(n * 1.85);
            sum += n * amp;
            norm += amp;
            amp *= 0.5;
            freq *= 2.08;
        }
        return norm > 0.0 ? sum / norm : 0.0;
    }

    private static double simplex2(double x, double z, long salt) {
        final double F2 = 0.5 * (Math.sqrt(3.0) - 1.0);
        final double G2 = (3.0 - Math.sqrt(3.0)) / 6.0;
        double s = (x + z) * F2;
        int i = (int) Math.floor(x + s);
        int j = (int) Math.floor(z + s);
        double t = (i + j) * G2;
        double x0 = x - (i - t);
        double z0 = z - (j - t);
        int i1 = x0 > z0 ? 1 : 0;
        int j1 = x0 > z0 ? 0 : 1;
        double x1 = x0 - i1 + G2;
        double z1 = z0 - j1 + G2;
        double x2 = x0 - 1.0 + 2.0 * G2;
        double z2 = z0 - 1.0 + 2.0 * G2;

        double n0 = gradCorner(i, j, x0, z0, salt);
        double n1 = gradCorner(i + i1, j + j1, x1, z1, salt);
        double n2 = gradCorner(i + 1, j + 1, x2, z2, salt);
        return 70.0 * (n0 + n1 + n2);
    }

    private static double gradCorner(int gi, int gj, double dx, double dz, long salt) {
        double t = 0.5 - dx * dx - dz * dz;
        if (t <= 0.0) {
            return 0.0;
        }
        t *= t;
        long h = mix64(salt ^ (gi * 0x9E3779B97F4A7C15L) ^ (gj * 0xBF58476D1CE4E5B9L));
        int dir = (int) (h & 7L);
        double gx;
        double gz;
        switch (dir) {
            case 0 -> { gx = 1.0; gz = 1.0; }
            case 1 -> { gx = -1.0; gz = 1.0; }
            case 2 -> { gx = 1.0; gz = -1.0; }
            case 3 -> { gx = -1.0; gz = -1.0; }
            case 4 -> { gx = 1.41421356; gz = 0.0; }
            case 5 -> { gx = -1.41421356; gz = 0.0; }
            case 6 -> { gx = 0.0; gz = 1.41421356; }
            default -> { gx = 0.0; gz = -1.41421356; }
        }
        return t * t * (gx * dx + gz * dz);
    }

    private static double valueNoise3(double x, double y, double z, long salt) {
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        int iz = (int) Math.floor(z);
        double fx = x - ix;
        double fy = y - iy;
        double fz = z - iz;
        double ux = fx * fx * (3.0 - 2.0 * fx);
        double uy = fy * fy * (3.0 - 2.0 * fy);
        double uz = fz * fz * (3.0 - 2.0 * fz);

        double c000 = hashSigned3(ix, iy, iz, salt);
        double c100 = hashSigned3(ix + 1, iy, iz, salt);
        double c010 = hashSigned3(ix, iy + 1, iz, salt);
        double c110 = hashSigned3(ix + 1, iy + 1, iz, salt);
        double c001 = hashSigned3(ix, iy, iz + 1, salt);
        double c101 = hashSigned3(ix + 1, iy, iz + 1, salt);
        double c011 = hashSigned3(ix, iy + 1, iz + 1, salt);
        double c111 = hashSigned3(ix + 1, iy + 1, iz + 1, salt);

        double x00 = Mth.lerp(ux, c000, c100);
        double x10 = Mth.lerp(ux, c010, c110);
        double x01 = Mth.lerp(ux, c001, c101);
        double x11 = Mth.lerp(ux, c011, c111);
        return Mth.lerp(uz, Mth.lerp(uy, x00, x10), Mth.lerp(uy, x01, x11));
    }

    private static double hashSigned3(int x, int y, int z, long salt) {
        long h = mix64(salt ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xD6E8FEB86659FD93L) ^ (z * 0xBF58476D1CE4E5B9L));
        return ((h >>> 11) * 0x1.0p-53) * 2.0 - 1.0;
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static double clamp01(double v) {
        return v < 0.0 ? 0.0 : (v > 1.0 ? 1.0 : v);
    }
}
