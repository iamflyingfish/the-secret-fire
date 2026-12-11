package com.secretfire.mixin;

import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class PlayerDestroySpeedMixin {

    @Inject(method = "getDestroySpeed", at = @At("RETURN"), cancellable = true)
    private void secretfire$applyDeadEarthFrozenMatterPenalty(
            BlockState state,
            CallbackInfoReturnable<Float> cir
    ) {
        float base = cir.getReturnValueF();
        if (base <= 0.0f) {
            return;
        }
        float mult = DeadEarthEnvironmentManager.getMiningSpeedMultiplier((Player) (Object) this);
        if (mult < 0.999f) {
            cir.setReturnValue(base * mult);
        }
    }
}
