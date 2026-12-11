package com.secretfire.mixin.client;

import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.AshParticle;
import net.minecraft.client.particle.BaseAshSmokeParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.WhiteAshParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Slows down falling volcanic ash and white ash particles in Ölü Toprak (secretfire:dead_earth)
 * to reflect the reduced ~-18% outer-planet gravity.
 */
@Mixin(BaseAshSmokeParticle.class)
public abstract class BaseAshSmokeParticleMixin extends Particle {
    protected BaseAshSmokeParticleMixin(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    @Inject(
            method = "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;DDDFFFDDDFLnet/minecraft/client/particle/SpriteSet;FIFZ)V",
            at = @At("RETURN")
    )
    private void secretfire$slowAshFallInDeadEarth(
            ClientLevel level,
            double x,
            double y,
            double z,
            float xSeedMultiplier,
            float ySeedMultiplier,
            float zSeedMultiplier,
            double xd,
            double yd,
            double zd,
            float scale,
            SpriteSet sprites,
            float colorMultiplier,
            int baseLifetime,
            float gravity,
            boolean hasPhysics,
            CallbackInfo ci
    ) {
        Object self = this;
        if ((self instanceof AshParticle || self instanceof WhiteAshParticle)
                && DeadEarthEnvironmentManager.isDeadEarth(this.level)) {
            this.gravity *= 0.36f;
            this.yd *= 0.48;
            this.lifetime = Math.min(220, Math.round(this.lifetime * 1.35f));
        }
    }
}
