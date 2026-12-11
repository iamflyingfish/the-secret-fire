package com.secretfire.mixin.client;

/*? if >= 26.2 {*/
import com.secretfire.world.DeadEarthEnvironmentManager;
/*?}*/
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
/*? if >= 26.2 {*/
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/*?}*/

/**
 * Skips vanilla client rain particle/sound ticks in Planet 9 (secretfire:dead_earth).
 * On 26.1 (< 26.2), rain particle/sound ticking lives in WeatherEffectRenderer.tickRainParticles.
 */
@Mixin(ClientLevel.class)
public abstract class DeadEarthClientLevelMixin {

    /*? if >= 26.2 {*/
    @Inject(method = "tickWeatherEffects()V", at = @At("HEAD"), cancellable = true)
    private void secretfire$skipWeatherEffectsInDeadEarth(CallbackInfo ci) {
        if (DeadEarthEnvironmentManager.isDeadEarth((ClientLevel) (Object) this)) {
            ci.cancel();
        }
    }
    /*?}*/
}
