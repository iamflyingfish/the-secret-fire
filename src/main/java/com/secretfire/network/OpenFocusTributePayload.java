package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload opening the single-slot Focus Tribute Window before orbital sky-cam transit.
 */
public record OpenFocusTributePayload(
        BlockPos gatewayPos,
        boolean toPlanet9,
        boolean canUseHealthFallback,
        String promptText
) implements CustomPacketPayload {
    public static final Type<OpenFocusTributePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "open_focus_tribute")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenFocusTributePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, OpenFocusTributePayload::gatewayPos,
                    ByteBufCodecs.BOOL, OpenFocusTributePayload::toPlanet9,
                    ByteBufCodecs.BOOL, OpenFocusTributePayload::canUseHealthFallback,
                    ByteBufCodecs.STRING_UTF8, OpenFocusTributePayload::promptText,
                    OpenFocusTributePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
