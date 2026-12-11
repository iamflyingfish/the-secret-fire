package com.secretfire.mixin;

import com.secretfire.world.SecretFireProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Prevents Creeper, TNT, and other ServerExplosions from destroying Overworld crater foci
 * or Planet 9 landing shelter focus blocks.
 */
@Mixin(ServerExplosion.class)
public abstract class ServerExplosionMixin {

    @Shadow
    @Final
    private ServerLevel level;

    @Inject(method = "calculateExplodedPositions", at = @At("RETURN"))
    private void secretfire$protectFocusAndCraterBlocks(CallbackInfoReturnable<List<BlockPos>> cir) {
        List<BlockPos> positions = cir.getReturnValue();
        if (positions != null && !positions.isEmpty()) {
            positions.removeIf(pos -> SecretFireProtection.isExplosionProtected(this.level, pos));
        }
    }
}
