package com.secretfire.mixin.client;

import com.secretfire.client.ClientCosmicVisionState;
import com.secretfire.client.ClientDeadEarthState;
import com.secretfire.client.ClientOrbitalTransitState;
import com.secretfire.client.ClientTranceState;
import com.secretfire.client.OpeningMeteorRenderer;
import com.secretfire.client.SecretFireAudio;
import com.secretfire.client.SecretFirePanorama;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.Set;

/**
 * Enforces total world sound isolation during the Secret Fire trance:
 * mutes all animals, mobs, weather, ambient, and footsteps (volume = 0)
 * while allowing SecretFireSoundInstance and roaring fire sounds to play clearly.
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {

    @Unique
    private static final Set<Identifier> SECRETFIRE_WHITELIST_SOUNDS = Set.of(
            Identifier.withDefaultNamespace("item.firecharge.use")
    );

    @Shadow
    @Final
    private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;

    @Shadow
    public abstract void refreshCategoryVolume(SoundSource category);

    @Shadow
    private float calculateVolume(SoundInstance sound) {
        throw new AssertionError();
    }

    @Unique
    private boolean secretfire$wasMuted = false;

    @Unique
    private static boolean secretfire$isWhitelistedSound(SoundInstance sound) {
        if (sound == null) {
            return false;
        }
        if (sound instanceof SecretFireAudio) {
            return true;
        }
        Identifier id = sound.getIdentifier();
        return id != null && SECRETFIRE_WHITELIST_SOUNDS.contains(id);
    }

    @Inject(method = "play", at = @At("HEAD"), cancellable = true)
    private void secretfire$blockOutsideSoundsOnPlay(
            SoundInstance sound,
            CallbackInfoReturnable<SoundEngine.PlayResult> cir
    ) {
        if (sound != null && sound.getIdentifier() != null) {
            if ((ClientDeadEarthState.isInDeadEarth()
                    || OpeningMeteorRenderer.isActive()
                    || ClientCosmicVisionState.isActive()
                    || SecretFirePanorama.isMenuAudioActive(Minecraft.getInstance()))
                    && sound.getSource() == SoundSource.MUSIC
                    && !(sound instanceof SecretFireAudio)) {
                cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
                return;
            }
            String path = sound.getIdentifier().getPath();
            if (ClientDeadEarthState.isInDeadEarth()
                    && (path.contains("flap") || path.contains("phantom") || path.contains("elytra"))) {
                cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
                return;
            }
        }
        if (ClientTranceState.isMutedWorld() && !secretfire$isWhitelistedSound(sound)) {
            cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
        }
    }

    @Unique
    private static boolean secretfire$isOrbitalClearSound(SoundInstance sound) {
        if (sound == null || sound.getIdentifier() == null) {
            return false;
        }
        Identifier id = sound.getIdentifier();
        if ("minecraft".equals(id.getNamespace())) {
            return "entity.warden.heartbeat".equals(id.getPath());
        }
        if (!"secretfire".equals(id.getNamespace())) {
            return false;
        }
        String p = id.getPath();
        return p.equals("sanctuary_pulse") || p.equals("cosmic_swell") || p.equals("cosmic_hum");
    }

    @Inject(
            method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F",
            at = @At("HEAD"),
            cancellable = true
    )
    private void secretfire$zeroOutsideVolume(
            SoundInstance sound,
            CallbackInfoReturnable<Float> cir
    ) {
        if (ClientTranceState.isMutedWorld() && !secretfire$isWhitelistedSound(sound)) {
            cir.setReturnValue(0.0f);
        }
    }

    @Inject(
            method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F",
            at = @At("RETURN"),
            cancellable = true
    )
    private void secretfire$muffleOutsideVolumeDuringTransit(
            SoundInstance sound,
            CallbackInfoReturnable<Float> cir
    ) {
        if (ClientOrbitalTransitState.isActive()
                && !secretfire$isOrbitalClearSound(sound)
                && !(sound instanceof SecretFireAudio)) {
            cir.setReturnValue(cir.getReturnValue() * 0.16f);
        }
    }

    @Inject(method = "tickInGameSound", at = @At("HEAD"))
    private void secretfire$muteActiveChannelsDuringTrance(CallbackInfo ci) {
        boolean muted = ClientTranceState.isMutedWorld();
        boolean muffled = !muted && ClientOrbitalTransitState.isActive();
        if (muted) {
            for (Map.Entry<SoundInstance, ChannelAccess.ChannelHandle> entry : instanceToChannel.entrySet()) {
                if (!secretfire$isWhitelistedSound(entry.getKey())) {
                    entry.getValue().execute(channel -> channel.setVolume(0.0f));
                }
            }
            secretfire$wasMuted = true;
        } else if (muffled) {
            for (Map.Entry<SoundInstance, ChannelAccess.ChannelHandle> entry : instanceToChannel.entrySet()) {
                SoundInstance si = entry.getKey();
                if (!secretfire$isOrbitalClearSound(si) && !(si instanceof SecretFireAudio)) {
                    // calculateVolume applies the player category sliders (and the 0.16 transit muffle);
                    // the raw instance volume made muted categories audible again during transit.
                    float muffleVol = Math.max(0.0f, calculateVolume(si));
                    entry.getValue().execute(channel -> channel.setVolume(muffleVol));
                }
            }
            secretfire$wasMuted = true;
        } else if (secretfire$wasMuted) {
            secretfire$wasMuted = false;
            for (SoundSource source : SoundSource.values()) {
                refreshCategoryVolume(source);
            }
        }
    }
}
