package com.secretfire.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
/*? if < 26.3 {*/
/*import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
*//*?}*/

/**
 * Shared feature base bridging Minecraft 26.3 (interface Feature) and 26.1/26.2 (class Feature&lt;FC&gt;).
 */
/*? if >= 26.3 {*/
public abstract class SecretFireFeatureBase implements Feature {
    @Override
    public abstract MapCodec<? extends Feature> codec();

    @Override
    public abstract boolean place(
            WorldGenLevel level,
            ChunkGenerator chunkGenerator,
            RandomSource random,
            BlockPos origin
    );
}
/*?} else {*/
/*public abstract class SecretFireFeatureBase extends Feature<NoneFeatureConfiguration> {
    protected SecretFireFeatureBase() {
        super(NoneFeatureConfiguration.CODEC);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        return place(context.level(), context.chunkGenerator(), context.random(), context.origin());
    }

    public abstract boolean place(
            WorldGenLevel level,
            ChunkGenerator chunkGenerator,
            RandomSource random,
            BlockPos origin
    );
}
*//*?}*/
