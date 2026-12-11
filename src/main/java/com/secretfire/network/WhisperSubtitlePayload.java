package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload delivering Secret Fire whispers and prophecies for crisp HUD subtitle rendering.
 */
public record WhisperSubtitlePayload(
        String text,
        int fadeInTicks,
        int stayTicks,
        int fadeOutTicks,
        boolean clear
) implements CustomPacketPayload {
    public static final Type<WhisperSubtitlePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "whisper_subtitle")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, WhisperSubtitlePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    WhisperSubtitlePayload::text,
                    ByteBufCodecs.VAR_INT,
                    WhisperSubtitlePayload::fadeInTicks,
                    ByteBufCodecs.VAR_INT,
                    WhisperSubtitlePayload::stayTicks,
                    ByteBufCodecs.VAR_INT,
                    WhisperSubtitlePayload::fadeOutTicks,
                    ByteBufCodecs.BOOL,
                    WhisperSubtitlePayload::clear,
                    WhisperSubtitlePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
