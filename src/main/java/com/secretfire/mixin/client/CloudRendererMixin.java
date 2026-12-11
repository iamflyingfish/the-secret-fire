package com.secretfire.mixin.client;

/*? if >= 26.3 {*/
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.oit.OitRenderPassProvider;
import net.minecraft.client.renderer.oit.OitStage;
/*?}*/
import com.secretfire.client.ClientDeadEarthState;
import com.secretfire.client.OpeningMeteorRenderer;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Smoothly fades and suppresses vanilla clouds while the Opening Meteor and Sky-Tear sequence
 * is active, and skips Overworld cloud mesh/render passes entirely in Planet 9 (dead_earth).
 */
@Mixin(CloudRenderer.class)
public abstract class CloudRendererMixin {

    /*? if >= 26.3 {*/
    @Inject(
            method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipCloudPrepareInDeadEarth(
            int ticks,
            CloudStatus status,
            float partialTicks,
            int cloudColor,
            Vec3 cameraPos,
            long seed,
            float cloudHeight,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth()) {
            ci.cancel();
        }
    }

    @ModifyVariable(
            method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private int secretfire$fadeCloudsDuringMeteor(int cloudColor) {
        float suppression = OpeningMeteorRenderer.getCloudSuppressionAlpha();
        if (suppression <= 0.001f) {
            return cloudColor;
        }
        int alpha = (cloudColor >>> 24) & 0xFF;
        int scaledAlpha = Math.round(alpha * Math.max(0.0f, 1.0f - suppression));
        return (cloudColor & 0x00FFFFFF) | (scaledAlpha << 24);
    }

    @Inject(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V", at = @At("HEAD"), cancellable = true)
    private void secretfire$skipCloudsWhenSuppressed(
            CloudStatus status,
            RenderPass pass,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth() || OpeningMeteorRenderer.getCloudSuppressionAlpha() >= 0.85f) {
            ci.cancel();
        }
    }

    @Inject(method = "renderOit(Lnet/minecraft/client/CloudStatus;Lnet/minecraft/client/renderer/oit/OitStage;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lnet/minecraft/client/renderer/oit/OitRenderPassProvider$Parameters;)V", at = @At("HEAD"), cancellable = true)
    private void secretfire$skipOitCloudsWhenSuppressed(
            CloudStatus status,
            OitStage stage,
            GpuTextureView depthView,
            OitRenderPassProvider.Parameters params,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth() || OpeningMeteorRenderer.getCloudSuppressionAlpha() >= 0.85f) {
            ci.cancel();
        }
    }
    /*?} else {*/
    /*@Inject(
            method = "render(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipCloudRenderInDeadEarth(
            int ticks,
            CloudStatus status,
            float partialTicks,
            int cloudColor,
            Vec3 cameraPos,
            long seed,
            float cloudHeight,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth() || OpeningMeteorRenderer.getCloudSuppressionAlpha() >= 0.85f) {
            ci.cancel();
        }
    }

    @ModifyVariable(
            method = "render(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private int secretfire$fadeCloudsDuringMeteor(int cloudColor) {
        float suppression = OpeningMeteorRenderer.getCloudSuppressionAlpha();
        if (suppression <= 0.001f) {
            return cloudColor;
        }
        int alpha = (cloudColor >>> 24) & 0xFF;
        int scaledAlpha = Math.round(alpha * Math.max(0.0f, 1.0f - suppression));
        return (cloudColor & 0x00FFFFFF) | (scaledAlpha << 24);
    }
    *//*?}*/
}
