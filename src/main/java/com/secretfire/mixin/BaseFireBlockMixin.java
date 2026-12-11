package com.secretfire.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.WrapWithCondition;

/**
 * Suppresses vanilla thick black LARGE_SMOKE particles on Soul Fire blocks
 * so the Secret Fire's golden/amber DustColorTransition flames stay clean.
 */
@Mixin(BaseFireBlock.class)
public abstract class BaseFireBlockMixin {

    // WrapWithCondition instead of @Redirect: other mods can wrap the same call without a hard conflict.
    @WrapWithCondition(
            method = "animateTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"
            )
    )
    private boolean secretfire$suppressSoulFireSmoke(
            Level level,
            ParticleOptions particle,
            double x,
            double y,
            double z,
            double vx,
            double vy,
            double vz,
            BlockState state,
            Level argLevel,
            BlockPos pos,
            RandomSource random
    ) {
        return !state.is(Blocks.SOUL_FIRE);
    }
}
