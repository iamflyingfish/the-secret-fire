package com.secretfire.mixin;

import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.Mixin;
/*? if < 26.3 {*/
/*import com.secretfire.worldgen.DeadEarthSeedContext;
import net.minecraft.core.HolderGetter;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*//*?}*/

/**
 * Captures the world-derived geology/climate seed during RandomState.<init> NoiseRouter wiring
 * on MC < 26.3 so Planet 9 terrain and climate match MC 26.3 per world seed.
 */
@Mixin(RandomState.class)
public abstract class RandomStateMixin {
    /*? if < 26.3 {*/
    /*@Shadow
    @Final
    private PositionalRandomFactory random;

    @Inject(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;mapAll(Lnet/minecraft/world/level/levelgen/DensityFunction$Visitor;)Lnet/minecraft/world/level/levelgen/NoiseRouter;"
            )
    )
    private void secretfire$pushDeadEarthSeed(
            NoiseGeneratorSettings settings,
            HolderGetter<?> noises,
            long levelSeed,
            CallbackInfo ci
    ) {
        DeadEarthSeedContext.push(this.random.fromHashOf(DeadEarthSeedContext.SEED_SALT).nextLong());
    }

    @Inject(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;mapAll(Lnet/minecraft/world/level/levelgen/DensityFunction$Visitor;)Lnet/minecraft/world/level/levelgen/NoiseRouter;",
                    shift = At.Shift.AFTER
            )
    )
    private void secretfire$popDeadEarthSeed(
            NoiseGeneratorSettings settings,
            HolderGetter<?> noises,
            long levelSeed,
            CallbackInfo ci
    ) {
        DeadEarthSeedContext.pop();
    }
    *//*?}*/
}
