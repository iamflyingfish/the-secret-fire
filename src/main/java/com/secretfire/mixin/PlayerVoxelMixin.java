package com.secretfire.mixin;

import com.secretfire.world.VoxelFormServer;
import com.secretfire.world.VoxelForms;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Voxel form gameplay on the player (runs on both client and server so movement stays in sync):
 * - body/swarm forms squeeze into the crawl pose to pass under one-block gaps,
 * - every voxel form takes a quarter of the fall damage, and hard landings scatter the voxels.
 */
@Mixin(Player.class)
public abstract class PlayerVoxelMixin {
    @Shadow
    protected abstract boolean canPlayerFitWithinBlocksAndEntitiesWhen(Pose pose);

    @Inject(method = "updatePlayerPose", at = @At("HEAD"), cancellable = true)
    private void secretfire$voxelSquish(CallbackInfo ci) {
        Player self = (Player) (Object) this;
        if (!VoxelForms.allowsSquish(self)) {
            return;
        }
        boolean squeezed = self.getPose() == Pose.SWIMMING
                ? !canPlayerFitWithinBlocksAndEntitiesWhen(Pose.STANDING)
                : self.horizontalCollision && VoxelForms.gapAhead(self);
        if (squeezed) {
            self.setPose(Pose.SWIMMING);
            ci.cancel();
        }
    }

    @Inject(method = "causeFallDamage", at = @At("HEAD"))
    private void secretfire$voxelLanding(double fallDistance, float multiplier, DamageSource source,
                                         CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerPlayer serverPlayer && VoxelForms.isActive(serverPlayer)) {
            VoxelFormServer.onLanding(serverPlayer, fallDistance);
        }
    }

    @ModifyVariable(method = "causeFallDamage", at = @At("HEAD"), argsOnly = true)
    private float secretfire$voxelSoftLanding(float multiplier) {
        return VoxelForms.isActive((Player) (Object) this) ? multiplier * 0.25f : multiplier;
    }
}
