package com.secretfire.mixin.client;

import com.secretfire.client.ClientDeadEarthState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.CompassAngleState;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Disrupts classic vanilla compass needles on Planet 9, especially inside Magnetic Canyons
 * and during Geomagnetic Aurora / Sulfur Storms.
 */
@Mixin(CompassAngleState.class)
public abstract class CompassAngleStateMixin {

    @Inject(method = "calculate", at = @At("RETURN"), cancellable = true)
    private void secretfire$distortMagneticCompass(
            ItemStack stack,
            ClientLevel level,
            int seed,
            ItemOwner owner,
            CallbackInfoReturnable<Float> cir
    ) {
        if (level == null || !ClientDeadEarthState.isInDeadEarth()) {
            return;
        }
        float mag = ClientDeadEarthState.getMagneticInterference();
        if (mag <= 0.12f) {
            return;
        }
        long t = level.getGameTime();
        float spin = (float) (((t * (0.045 + 0.19 * mag) + Math.sin(t * 0.27 + seed) * 0.35 + Math.cos(t * 0.61) * 0.22)) % 1.0);
        if (spin < 0.0f) {
            spin += 1.0f;
        }
        if (mag >= 0.45f) {
            cir.setReturnValue(spin);
        } else {
            float base = cir.getReturnValueF();
            float tremor = (float) (Math.sin(t * 0.38 + seed) * 0.14 * mag);
            float mixed = base + tremor;
            mixed = mixed - (float) Math.floor(mixed);
            cir.setReturnValue(mixed);
        }
    }
}
