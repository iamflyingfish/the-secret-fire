package com.secretfire.mixin;

import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Caches Planet 9's static skyDarken value after its initial vanilla lookup so fixed-time
 * ticks avoid repeated EnvironmentAttributeSystem queries every tick.
 */
@Mixin(Level.class)
public abstract class DeadEarthLevelSkyMixin {
    @Shadow
    private int skyDarken;

    @Unique
    private int secretfire$cachedDeadEarthSkyDarken = -1;

    @Inject(method = "updateSkyBrightness()V", at = @At("HEAD"), cancellable = true)
    private void secretfire$useCachedSkyDarkenInDeadEarth(CallbackInfo ci) {
        if (this.secretfire$cachedDeadEarthSkyDarken >= 0
                && DeadEarthEnvironmentManager.isDeadEarth((Level) (Object) this)) {
            this.skyDarken = this.secretfire$cachedDeadEarthSkyDarken;
            ci.cancel();
        }
    }

    @Inject(method = "updateSkyBrightness()V", at = @At("RETURN"))
    private void secretfire$cacheInitialDeadEarthSkyDarken(CallbackInfo ci) {
        if (this.secretfire$cachedDeadEarthSkyDarken < 0
                && DeadEarthEnvironmentManager.isDeadEarth((Level) (Object) this)) {
            this.secretfire$cachedDeadEarthSkyDarken = this.skyDarken;
        }
    }
}
