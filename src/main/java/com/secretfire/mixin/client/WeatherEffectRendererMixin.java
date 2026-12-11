package com.secretfire.mixin.client;

/*? if >= 26.3 {*/
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.oit.OitStage;
/*?}*/
import com.secretfire.client.ClientDeadEarthState;
/*? if >= 26.2 {*/
import net.minecraft.client.multiplayer.ClientLevel;
/*?} else {*/
/*import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.level.Level;
*//*?}*/
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips vanilla rain/snow precipitation extraction and rendering while in Planet 9
 * (secretfire:dead_earth), which drives its own spatialized ash storms and gas geysers.
 */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {

    /*? if >= 26.2 {*/
    @Inject(
            method = "extractRenderState(Lnet/minecraft/client/multiplayer/ClientLevel;FLnet/minecraft/world/phys/Vec3;Lnet/minecraft/client/renderer/state/level/WeatherRenderState;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipWeatherExtract(
            ClientLevel level,
            float partialTick,
            Vec3 cameraPos,
            WeatherRenderState state,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth()) {
            ci.cancel();
        }
    }
    /*?} else {*/
    /*@Inject(
            method = "extractRenderState(Lnet/minecraft/world/level/Level;IFLnet/minecraft/world/phys/Vec3;Lnet/minecraft/client/renderer/state/level/WeatherRenderState;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipWeatherExtract(
            Level level,
            int ticks,
            float partialTick,
            Vec3 cameraPos,
            WeatherRenderState state,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth()) {
            ci.cancel();
        }
    }
    *//*?}*/

    /*? if >= 26.3 {*/
    @Inject(
            method = "prepare(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/client/renderer/state/level/WeatherRenderState;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipWeatherPrepare(
            Vec3 cameraPos,
            WeatherRenderState state,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth()) {
            ci.cancel();
        }
    }

    @Inject(
            method = "render(Lnet/minecraft/client/renderer/state/level/WeatherRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipWeatherRender(
            WeatherRenderState state,
            RenderPass pass,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth()) {
            ci.cancel();
        }
    }

    @Inject(
            method = "renderOit(Lnet/minecraft/client/renderer/oit/OitStage;Lnet/minecraft/client/renderer/state/level/WeatherRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipWeatherOit(
            OitStage stage,
            WeatherRenderState state,
            RenderPass pass,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth()) {
            ci.cancel();
        }
    }
    /*?} else {*/
    /*@Inject(
            method = "render(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/client/renderer/state/level/WeatherRenderState;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipWeatherRender(
            Vec3 cameraPos,
            WeatherRenderState state,
            CallbackInfo ci
    ) {
        if (ClientDeadEarthState.isInDeadEarth()) {
            ci.cancel();
        }
    }
    *//*?}*/

    /*? if < 26.2 {*/
    /*@Inject(
            method = "tickRainParticles(Lnet/minecraft/client/multiplayer/ClientLevel;Lnet/minecraft/client/Camera;ILnet/minecraft/server/level/ParticleStatus;I)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$skipRainParticlesInDeadEarth(
            ClientLevel level,
            Camera camera,
            int ticks,
            ParticleStatus particleStatus,
            int rainRadius,
            CallbackInfo ci
    ) {
        if (DeadEarthEnvironmentManager.isDeadEarth(level)) {
            ci.cancel();
        }
    }
    *//*?}*/
}
