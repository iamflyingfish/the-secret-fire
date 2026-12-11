package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload notifying the client to enter the focused Secret Fire trance
 * (FOV zoom + outer-world fog darkening) for durationTicks.
 */
public record TranceStatePayload(int durationTicks) implements CustomPacketPayload {
    public static final Type<TranceStatePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "trance_state")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, TranceStatePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT,
                    TranceStatePayload::durationTicks,
                    TranceStatePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
