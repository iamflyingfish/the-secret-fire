package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * C2S payload notifying the server that the player ended the Secret Fire Communion session.
 */
public record CloseCommunionPayload(BlockPos firePos, boolean remote) implements CustomPacketPayload {
    public static final Type<CloseCommunionPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "close_communion")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, CloseCommunionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    CloseCommunionPayload::firePos,
                    ByteBufCodecs.BOOL,
                    CloseCommunionPayload::remote,
                    CloseCommunionPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
