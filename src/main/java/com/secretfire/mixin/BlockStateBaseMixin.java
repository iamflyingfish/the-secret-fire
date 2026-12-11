package com.secretfire.mixin;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Elevates Soul Fire light emission to full level 15 and marks its block shape INVISIBLE
 * so Vanilla, Sodium, Nvidium, and Iris never bake blocky turquoise Soul Fire quads over
 * the 3D white-gold Secret Fire core.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateBaseMixin {

    @Inject(method = "getLightEmission", at = @At("HEAD"), cancellable = true)
    private void secretfire$boostSoulFireLight(CallbackInfoReturnable<Integer> cir) {
        if ((Object) this instanceof BlockState state && state.is(Blocks.SOUL_FIRE)) {
            cir.setReturnValue(15);
        }
    }

    @Inject(method = "getRenderShape", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideSoulFireBlockModelAcrossRenderers(CallbackInfoReturnable<RenderShape> cir) {
        if ((Object) this instanceof BlockState state && state.is(Blocks.SOUL_FIRE)) {
            cir.setReturnValue(RenderShape.INVISIBLE);
        }
    }
}
