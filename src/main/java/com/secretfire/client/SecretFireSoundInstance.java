package com.secretfire.client;

import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * Marker SoundInstance subclass for Secret Fire audio so SoundEngineMixin
 * lets it play clearly while muting all outside world sounds during the trance.
 */
public final class SecretFireSoundInstance extends SimpleSoundInstance implements SecretFireAudio {
    public SecretFireSoundInstance(
            SoundEvent sound,
            double x,
            double y,
            double z,
            float volume,
            float pitch
    ) {
        this(sound, x, y, z, volume, pitch, false);
    }

    public SecretFireSoundInstance(
            SoundEvent sound,
            double x,
            double y,
            double z,
            float volume,
            float pitch,
            boolean nonPositional
    ) {
        super(
                sound.location(),
                SoundSource.AMBIENT,
                Float.isFinite(volume) ? Mth.clamp(volume, 0.0f, 1.5f) : 0.0f,
                Float.isFinite(pitch) ? Mth.clamp(pitch, 0.4f, 1.5f) : 1.0f,
                RandomSource.create(),
                false,
                0,
                nonPositional ? SoundInstance.Attenuation.NONE : SoundInstance.Attenuation.LINEAR,
                nonPositional ? 0.0 : x,
                nonPositional ? 0.0 : y,
                nonPositional ? 0.0 : z,
                nonPositional
        );
    }

}
