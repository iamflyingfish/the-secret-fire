package com.secretfire.mixin.client;

import com.secretfire.client.ClientDeadEarthState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SpellParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Suppresses large vanilla ENTITY_EFFECT spiral particles (e.g. from buffs, apples, or mob effects)
 * inside Planet 9 (secretfire:dead_earth) so the outer-space atmosphere stays completely clean.
 */
@Mixin(SpellParticle.class)
public abstract class SpellParticleMixin extends Particle {
    protected SpellParticleMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideSpiralParticlesInDeadEarth(CallbackInfo ci) {
        if (ClientDeadEarthState.isInDeadEarth()) {
            this.remove();
            ci.cancel();
        }
    }
}
