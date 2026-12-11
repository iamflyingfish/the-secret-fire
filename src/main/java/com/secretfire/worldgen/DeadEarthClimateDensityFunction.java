package com.secretfire.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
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
 * Deterministic regional macro-climate density function for Planet 9 (secretfire:dead_earth),
 * dividing the world outside Main Hearth into:
 * - dead_earth_wastes (central volcanic plains)
 * - frozen_methane_glaciers (temperature < -0.28)
 * - magnetic_canyons (temperature > 0.28, humidity < 0.0)
 * - sulfur_ash_basins (temperature > 0.28, humidity >= 0.0)
 *
 * Volume & chunk column evaluations run in batches inside Rust core with automatic pure-Java fallback.
 */
public final class DeadEarthClimateDensityFunction implements DensityFunction {
    public static final MapCodec<DeadEarthClimateDensityFunction> CODEC =
            RecordCodecBuilder.mapCodec(inst -> inst.group(
                    Codec.STRING.fieldOf("channel").forGetter(fn -> fn.channel)
            ).apply(inst, DeadEarthClimateDensityFunction::new));

    private static final Identifier SEED_SALT = DeadEarthSeedContext.SEED_SALT;

    private final String channel;
    private final long seed;

    public DeadEarthClimateDensityFunction(String channel) {
        this(channel, DeadEarthSeedContext.DEFAULT_SEED);
    }

    private DeadEarthClimateDensityFunction(String channel, long seed) {
        this.channel = channel;
        this.seed = seed;
    }

    /*? if >= 26.3 {*/
    private static final Interval CLIMATE_RANGE = Interval.of(-1.0f, 1.0f);

    @Override
    public DensitySampler compileSampler(CompileContext ctx) {
        long seed = ctx.createRandom(SEED_SALT).nextLong();
        boolean humidityMode = "humidity".equals(channel);
        int fieldOffset = humidityMode
                ? DeadEarthTerrainColumnCache.FIELD_HUMIDITY
                : DeadEarthTerrainColumnCache.FIELD_TEMP;

        return new DensitySampler() {
            @Override
            public void sampleVolume(SamplerContext sCtx, DensityBuffer buf, DensityVolume vol) {
                int sizeZ = vol.sizeZ();
                int sizeX = vol.sizeX();
                int sizeY = vol.sizeY();
                int colCount = sizeZ * sizeX;
                float[] cols = DeadEarthTerrainColumnCache.borrowBatchBuffer(colCount);
                SecretFireBridge.sampleDeadEarthClimateBatch(
                        seed,
                        humidityMode,
                        vol.minBlockX(),
                        vol.stepBlockX(),
                        sizeX,
                        vol.minBlockZ(),
                        vol.stepBlockZ(),
                        sizeZ,
                        cols
                );
                int idx = 0;
                for (int c = 0; c < colCount; c++) {
                    float v = cols[c];
                    for (int iy = 0; iy < sizeY; iy++) {
                        buf.set(idx++, v);
                    }
                }
            }

            @Override
            public float sampleValue(SamplerContext sCtx, int x, int y, int z) {
                return DeadEarthTerrainColumnCache.sampleColumnField(seed, x, z, fieldOffset);
            }
        };
    }

    @Override
    public DensityFunction rewriteChildren(DfRewriteRule rule) {
        return this;
    }

    @Override
    public Interval range() {
        return CLIMATE_RANGE;
    }

    @Override
    public int domainAxes() {
        return AXIS_X | AXIS_Z;
    }

    @Override
    public MapCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
    /*?} else {*/
    /*private static final KeyDispatchDataCodec<DeadEarthClimateDensityFunction> KEY_DISPATCH_CODEC =
            KeyDispatchDataCodec.of(CODEC);

    @Override
    public double compute(FunctionContext ctx) {
        int fieldOffset = "humidity".equals(channel)
                ? DeadEarthTerrainColumnCache.FIELD_HUMIDITY
                : DeadEarthTerrainColumnCache.FIELD_TEMP;
        return DeadEarthTerrainColumnCache.sampleColumnField(this.seed, ctx.blockX(), ctx.blockZ(), fieldOffset);
    }

    @Override
    public void fillArray(double[] array, ContextProvider ctx) {
        int n = array.length;
        if (n == 0) {
            return;
        }
        int fieldOffset = "humidity".equals(channel)
                ? DeadEarthTerrainColumnCache.FIELD_HUMIDITY
                : DeadEarthTerrainColumnCache.FIELD_TEMP;
        if (n == 1) {
            FunctionContext fc = ctx.forIndex(0);
            array[0] = DeadEarthTerrainColumnCache.sampleColumnField(this.seed, fc.blockX(), fc.blockZ(), fieldOffset);
            return;
        }
        FunctionContext f0 = ctx.forIndex(0);
        int x0 = f0.blockX();
        int z0 = f0.blockZ();
        FunctionContext f1 = ctx.forIndex(1);
        if (f1.blockX() == x0 && f1.blockZ() == z0 && !(ctx instanceof net.minecraft.world.level.levelgen.NoiseChunk)) {
            FunctionContext fLast = ctx.forIndex(n - 1);
            if (fLast.blockX() == x0 && fLast.blockZ() == z0) {
                double val = DeadEarthTerrainColumnCache.sampleColumnField(this.seed, x0, z0, fieldOffset);
                java.util.Arrays.fill(array, val);
                return;
            }
        }
        for (int i = 0; i < n; i++) {
            FunctionContext fc = ctx.forIndex(i);
            array[i] = DeadEarthTerrainColumnCache.sampleColumnField(
                    this.seed, fc.blockX(), fc.blockZ(), fieldOffset
            );
        }
    }

    @Override
    public double minValue() {
        return -1.0;
    }

    @Override
    public double maxValue() {
        return 1.0;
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
                : new DeadEarthClimateDensityFunction(this.channel, activeSeed);
    }
    *//*?} elif < 26.2 {*/
    /*@Override
    public DensityFunction mapAll(Visitor visitor) {
        long activeSeed = DeadEarthSeedContext.hasSeed() ? DeadEarthSeedContext.currentSeed() : this.seed;
        DeadEarthClimateDensityFunction resolved = activeSeed == this.seed
                ? this
                : new DeadEarthClimateDensityFunction(this.channel, activeSeed);
        return visitor.apply(resolved);
    }
    *//*?}*/

    public static float sampleTemperature(long seed, int x, int z) {
        return DeadEarthTerrainFallback.sampleTemperature(seed, x, z);
    }

    public static float sampleHumidity(long seed, int x, int z) {
        return DeadEarthTerrainFallback.sampleHumidity(seed, x, z);
    }
}
