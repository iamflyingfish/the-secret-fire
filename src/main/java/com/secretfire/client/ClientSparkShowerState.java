package com.secretfire.client;

import com.secretfire.network.SparkShowerStatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * Client-side state for the "Kıvılcım Yağmuru" night event.
 */
public final class ClientSparkShowerState {
    private static final String START_MESSAGE =
            "⟦secretfire.ui.t001⟧";

    private static boolean active = false;

    private ClientSparkShowerState() {
    }

    public static void handleSync(SparkShowerStatePayload payload) {
        boolean wasActive = active;
        active = payload.active();
        if (active && payload.announce() && !wasActive) {
            ClientWhisperSubtitle.show(START_MESSAGE, 25, 90, 35);
            ClientScreenShake.trigger(0.24f);
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.level != null) {
                mc.level.playLocalSound(
                        mc.player.getX(),
                        mc.player.getY() + 6.0,
                        mc.player.getZ(),
                        SoundEvents.LIGHTNING_BOLT_THUNDER,
                        SoundSource.AMBIENT,
                        0.16f,
                        0.42f,
                        false
                );
                mc.level.playLocalSound(
                        mc.player.getX(),
                        mc.player.getY() + 2.0,
                        mc.player.getZ(),
                        com.secretfire.sound.SecretFireSounds.SANCTUARY_PULSE,
                        SoundSource.AMBIENT,
                        0.32f,
                        0.88f,
                        false
                );
            }
        }
        if (!active) {
            SparkShowerRenderer.reset();
        }
    }

    public static boolean isActive() {
        return active;
    }

    public static void reset() {
        active = false;
        SparkShowerRenderer.reset();
    }
}
