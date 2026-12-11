package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * C2S payload reporting Cosmic Vision vow selection, completion, or early ESC skip.
 */
public record CosmicVisionActionPayload(
        String action,
        int choice,
        BlockPos firePos,
        boolean remote
) implements CustomPacketPayload {
    public static final Type<CosmicVisionActionPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "cosmic_vision_action")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, CosmicVisionActionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.stringUtf8(32),
                    CosmicVisionActionPayload::action,
                    ByteBufCodecs.VAR_INT,
                    CosmicVisionActionPayload::choice,
                    BlockPos.STREAM_CODEC,
                    CosmicVisionActionPayload::firePos,
                    ByteBufCodecs.BOOL,
                    CosmicVisionActionPayload::remote,
                    CosmicVisionActionPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
