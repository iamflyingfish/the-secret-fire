package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload instructing the client to play a Secret Fire sound instance
 * that bypasses world-mute isolation during the trance.
 */
public record TranceSoundPayload(
        String soundId,
        double x,
        double y,
        double z,
        float volume,
        float pitch
) implements CustomPacketPayload {
    public static final Type<TranceSoundPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "trance_sound")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, TranceSoundPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8, TranceSoundPayload::soundId,
                    ByteBufCodecs.DOUBLE, TranceSoundPayload::x,
                    ByteBufCodecs.DOUBLE, TranceSoundPayload::y,
                    ByteBufCodecs.DOUBLE, TranceSoundPayload::z,
                    ByteBufCodecs.FLOAT, TranceSoundPayload::volume,
                    ByteBufCodecs.FLOAT, TranceSoundPayload::pitch,
                    TranceSoundPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
