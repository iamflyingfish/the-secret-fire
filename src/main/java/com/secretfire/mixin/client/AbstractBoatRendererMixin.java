package com.secretfire.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.secretfire.client.ClientVoxelSwarmState;
import com.secretfire.client.VoxelBoatRenderHidden;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.AbstractBoatRenderer;
import net.minecraft.client.renderer.entity.state.BoatRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Skips drawing the hidden real boat under a voxel-form rider (the voxels draw the hull). */
@Mixin(AbstractBoatRenderer.class)
public abstract class AbstractBoatRendererMixin {
    @Inject(
            method = "extractRenderState(Lnet/minecraft/world/entity/vehicle/boat/AbstractBoat;Lnet/minecraft/client/renderer/entity/state/BoatRenderState;F)V",
            at = @At("TAIL")
    )
    private void secretfire$markVoxelBoat(AbstractBoat boat, BoatRenderState state, float partialTick, CallbackInfo ci) {
        ((VoxelBoatRenderHidden) state).secretfire$setVoxelHidden(ClientVoxelSwarmState.isHiddenVoxelBoat(boat));
    }

    @Inject(
            method = "submit(Lnet/minecraft/client/renderer/entity/state/BoatRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipVoxelBoat(BoatRenderState state, PoseStack poseStack, SubmitNodeCollector collector,
                                          CameraRenderState camera, CallbackInfo ci) {
        if (((VoxelBoatRenderHidden) state).secretfire$isVoxelHidden()) {
            ci.cancel();
        }
    }
}
