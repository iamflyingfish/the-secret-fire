package com.secretfire.mixin;

import com.secretfire.world.VoxelFormServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The hidden boat under a swimming voxel form is not a real item: breaking it must not drop an oak boat. */
@Mixin(VehicleEntity.class)
public abstract class VoxelBoatNoDropMixin {
    @Inject(method = "destroy(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/Item;)V",
            at = @At("HEAD"), cancellable = true)
    private void secretfire$discardVoxelBoat(ServerLevel level, Item dropItem, CallbackInfo ci) {
        VehicleEntity self = (VehicleEntity) (Object) this;
        if (self.entityTags().contains(VoxelFormServer.BOAT_TAG)) {
            self.discard();
            ci.cancel();
        }
    }
}
