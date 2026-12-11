package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import com.secretfire.nativebridge.DeadEarthTerrainFallback;
import com.secretfire.nativebridge.SecretFireBridge;
import net.minecraft.resources.Identifier;
/*? if >= 26.3 {*/
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
/*?} else {*/
/*import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
*//*?}*/

/**
 * Procedural exoplanet geology density function for 9th Planet (secretfire:dead_earth):
 * Combines:
 * 1. Broad horizon-spanning impact crater basins & secondary overlapping craters with raised ejecta rims
 * 2. Deep domain-warped tectonic rift canyons cutting down into geothermal & obsidian strata
 * 3. Stepped columnar basalt plateaus with crisp flat shelves and terraced escarpments
 * 4. A gently contoured volcanic bowl around (0, 0) for Ana Ocak (MainHearthFeature)
 *
 * Volume & chunk column evaluations execute in batches inside Rust core with automatic pure-Java fallback.
 */
public final class DeadEarthGeologyDensityFunction implements DensityFunction {
    public static final MapCodec<DeadEarthGeologyDensityFunction> CODEC =
            MapCodec.unit(DeadEarthGeologyDensityFunction::new);

    private static final Identifier SEED_SALT = DeadEarthSeedContext.SEED_SALT;

    private final long seed;

    public DeadEarthGeologyDensityFunction() {
        this(DeadEarthSeedContext.DEFAULT_SEED);
    }

    private DeadEarthGeologyDensityFunction(long seed) {
        this.seed = seed;
    }

    /*? if >= 26.3 {*/
    private static final Interval DENSITY_RANGE = Interval.of(-2.0f, 2.0f);

    @Override
    public DensitySampler compileSampler(CompileContext ctx) {
        long seed = ctx.createRandom(SEED_SALT).nextLong();
        return new GeologySampler(seed);
    }

    @Override
    public DensityFunction rewriteChildren(DfRewriteRule rule) {
        return this;
    }

    @Override
    public Interval range() {
        return DENSITY_RANGE;
    }

    @Override
    public int domainAxes() {
        return ALL_AXES;
    }

    @Override
    public MapCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
    /*?} else {*/
    /*private static final KeyDispatchDataCodec<DeadEarthGeologyDensityFunction> KEY_DISPATCH_CODEC =
            KeyDispatchDataCodec.of(CODEC);

    @Override
    public double compute(FunctionContext ctx) {
        return DeadEarthTerrainColumnCache.sampleDensityPoint(
                this.seed, ctx.blockX(), ctx.blockY(), ctx.blockZ()
        );
    }

    @Override
    public void fillArray(double[] array, ContextProvider ctx) {
        int n = array.length;
        if (n == 0) {
            return;
        }
        if (n == 1) {
            FunctionContext fc = ctx.forIndex(0);
            array[0] = DeadEarthTerrainColumnCache.sampleDensityPoint(
                    this.seed, fc.blockX(), fc.blockY(), fc.blockZ()
            );
            return;
        }
        FunctionContext f0 = ctx.forIndex(0);
        int x0 = f0.blockX();
        int y0 = f0.blockY();
        int z0 = f0.blockZ();
        FunctionContext f1 = ctx.forIndex(1);
        int x1 = f1.blockX();
        int y1 = f1.blockY();
        int z1 = f1.blockZ();
        if (x1 == x0 && z1 == z0 && !(ctx instanceof net.minecraft.world.level.levelgen.NoiseChunk)) {
            FunctionContext fLast = ctx.forIndex(n - 1);
            int stepY = y1 - y0;
            if (fLast.blockX() == x0 && fLast.blockZ() == z0
                    && stepY != 0 && fLast.blockY() == y0 + stepY * (n - 1)) {
                DeadEarthTerrainColumnCache.fillGeologyColumn(this.seed, x0, y0, stepY, z0, n, array);
                return;
            }
        }
        for (int i = 0; i < n; i++) {
            FunctionContext fc = ctx.forIndex(i);
            array[i] = DeadEarthTerrainColumnCache.sampleDensityPoint(
                    this.seed, fc.blockX(), fc.blockY(), fc.blockZ()
            );
        }
    }

    @Override
    public double minValue() {
        return -2.0;
    }

    @Override
    public double maxValue() {
        return 2.0;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return KEY_DISPATCH_CODEC;
    }
    *//*?}*/

    /*? if 26.2 {*/
    /*@Override
    public DensityFunction mapChildren(Visitor visitor) {
        long activeSeed = DeadEarthSeedContext.hasSeed() ? DeadEarthSeedContext.currentSeed() : this.seed;
        return activeSeed == this.seed
                ? this
                : new DeadEarthGeologyDensityFunction(activeSeed);
    }
    *//*?} elif < 26.2 {*/
    /*@Override
    public DensityFunction mapAll(Visitor visitor) {
        long activeSeed = DeadEarthSeedContext.hasSeed() ? DeadEarthSeedContext.currentSeed() : this.seed;
        DeadEarthGeologyDensityFunction resolved = activeSeed == this.seed
                ? this
                : new DeadEarthGeologyDensityFunction(activeSeed);
        return visitor.apply(resolved);
    }
    *//*?}*/

    static double simplexFbm(double x, double z, int octaves, double lacunarity, double gain, long salt) {
        return DeadEarthTerrainFallback.simplexFbm(x, z, octaves, lacunarity, gain, salt);
    }

    static float smoothstep(float e0, float e1, float x) {
        return DeadEarthTerrainFallback.smoothstep(e0, e1, x);
    }

    /*? if >= 26.3 {*/
    private static final class GeologySampler implements DensitySampler {
        private final long seed;

        GeologySampler(long seed) {
            this.seed = seed;
        }

        @Override
        public void sampleVolume(SamplerContext ctx, DensityBuffer buf, DensityVolume vol) {
            int sizeZ = vol.sizeZ();
            int sizeX = vol.sizeX();
            int sizeY = vol.sizeY();
            int total = sizeZ * sizeX * sizeY;
            float[] out = DeadEarthTerrainColumnCache.borrowBatchBuffer(total);
            SecretFireBridge.sampleDeadEarthGeologyVolumeBatch(
                    seed,
                    vol.minBlockX(),
                    vol.stepBlockX(),
                    sizeX,
                    vol.minBlockY(),
                    vol.stepBlockY(),
                    sizeY,
                    vol.minBlockZ(),
                    vol.stepBlockZ(),
                    sizeZ,
                    out
            );
            for (int i = 0; i < total; i++) {
                buf.set(i, out[i]);
            }
        }

        @Override
        public float sampleValue(SamplerContext ctx, int x, int y, int z) {
            return DeadEarthTerrainColumnCache.sampleDensityPoint(seed, x, y, z);
        }
    }
    /*?}*/
}
