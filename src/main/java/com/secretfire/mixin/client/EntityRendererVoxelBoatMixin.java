package com.secretfire.mixin.client;

import com.secretfire.client.ClientVoxelSwarmState;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hides the real boat under a voxel-form rider; the rider's voxels draw the hull instead. */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererVoxelBoatMixin {
    /*? if >= 26.3 {*/
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideVoxelBoat(Entity entity, Frustum frustum, double camX, double camY, double camZ,
                                          float partialTick, CallbackInfoReturnable<Boolean> cir) {
        if (ClientVoxelSwarmState.isHiddenVoxelBoat(entity)) {
            cir.setReturnValue(false);
        }
    }
    /*?} else {*/
    /*@Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideVoxelBoat(Entity entity, Frustum frustum, double camX, double camY, double camZ,
                                          CallbackInfoReturnable<Boolean> cir) {
        if (ClientVoxelSwarmState.isHiddenVoxelBoat(entity)) {
            cir.setReturnValue(false);
        }
    }*/
    /*?}*/
}
