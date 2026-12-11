package com.secretfire.mixin;

import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips vanilla precipitation random-tick heightmap/biome allocations and Overworld rain/thunder
 * weather cycling on Planet 9 (secretfire:dead_earth). Priority 950 runs cleanly ahead of Lithium's
 * precipitation optimization without conflicting with its chunk-ticking hooks.
 */
@Mixin(value = ServerLevel.class, priority = 950)
public abstract class DeadEarthServerLevelMixin {

    @Inject(
            method = "tickPrecipitation(Lnet/minecraft/core/BlockPos;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipPrecipitationInDeadEarth(BlockPos pos, CallbackInfo ci) {
        if (DeadEarthEnvironmentManager.isDeadEarth((ServerLevel) (Object) this)) {
            ci.cancel();
        }
    }

    @Inject(method = "advanceWeatherCycle()V", at = @At("HEAD"), cancellable = true)
    private void secretfire$skipWeatherCycleInDeadEarth(CallbackInfo ci) {
        if (DeadEarthEnvironmentManager.isDeadEarth((ServerLevel) (Object) this)) {
            ci.cancel();
        }
    }
}
