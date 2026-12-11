package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload starting the full-screen Cosmic Vision creation & vow sequence.
 */
public record StartCosmicVisionPayload(
        BlockPos firePos,
        String existingVow,
        int bondScore,
        boolean openCommunionAfter,
        boolean remote
) implements CustomPacketPayload {
    public static final Type<StartCosmicVisionPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "start_cosmic_vision")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, StartCosmicVisionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    StartCosmicVisionPayload::firePos,
                    ByteBufCodecs.STRING_UTF8,
                    StartCosmicVisionPayload::existingVow,
                    ByteBufCodecs.VAR_INT,
                    StartCosmicVisionPayload::bondScore,
                    ByteBufCodecs.BOOL,
                    StartCosmicVisionPayload::openCommunionAfter,
                    ByteBufCodecs.BOOL,
                    StartCosmicVisionPayload::remote,
                    StartCosmicVisionPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
