package com.secretfire.mixin;

import com.secretfire.world.VoxelForms;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Cube and disguise voxel forms use a just-under-one-block hitbox. */
@Mixin(Avatar.class)
public abstract class AvatarVoxelDimensionsMixin {
    @Inject(method = "getDefaultDimensions", at = @At("HEAD"), cancellable = true)
    private void secretfire$voxelCompactDimensions(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        if ((Object) this instanceof Player player && VoxelForms.isCompact(player)) {
            cir.setReturnValue(VoxelForms.COMPACT);
        }
    }
}
