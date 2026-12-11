package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C: Ateşin İmtihanı was won and the story is complete. The client opens the closing credits
 * after {@code delayTicks}, so the victory whisper can play first.
 */
public record FinaleCreditsPayload(int delayTicks) implements CustomPacketPayload {
    public static final int DEFAULT_DELAY_TICKS = 120;

    public static final Type<FinaleCreditsPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "finale_credits")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, FinaleCreditsPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, FinaleCreditsPayload::delayTicks,
                    FinaleCreditsPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
