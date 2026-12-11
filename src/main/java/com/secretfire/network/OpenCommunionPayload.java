package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload instructing the client to open the transparent Secret Fire Communion HUD.
 */
public record OpenCommunionPayload(BlockPos firePos, String initialText, int bondScore, boolean remote)
        implements CustomPacketPayload {
    public static final Type<OpenCommunionPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "open_communion")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenCommunionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    OpenCommunionPayload::firePos,
                    ByteBufCodecs.STRING_UTF8,
                    OpenCommunionPayload::initialText,
                    ByteBufCodecs.VAR_INT,
                    OpenCommunionPayload::bondScore,
                    ByteBufCodecs.BOOL,
                    OpenCommunionPayload::remote,
                    OpenCommunionPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
