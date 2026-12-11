package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * C2S payload sending a preset or freeform player question to the awakened Secret Fire.
 */
public record AskFirePayload(BlockPos firePos, String question, boolean remote) implements CustomPacketPayload {
    public static final Type<AskFirePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "ask_fire")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, AskFirePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    AskFirePayload::firePos,
                    ByteBufCodecs.stringUtf8(C2SPacketGuard.MAX_C2S_QUERY_LENGTH),
                    AskFirePayload::question,
                    ByteBufCodecs.BOOL,
                    AskFirePayload::remote,
                    AskFirePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
