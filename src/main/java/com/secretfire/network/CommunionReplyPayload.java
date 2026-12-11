package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload delivering the Secret Fire's typewriter reply or closing the Communion screen.
 */
public record CommunionReplyPayload(String replyText, boolean closeScreen) implements CustomPacketPayload {
    public static final Type<CommunionReplyPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "communion_reply")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, CommunionReplyPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    CommunionReplyPayload::replyText,
                    ByteBufCodecs.BOOL,
                    CommunionReplyPayload::closeScreen,
                    CommunionReplyPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
