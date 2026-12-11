package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * C2S payload sent when the player confirms a Focus Tribute item sacrifice or Planet 9 health cost.
 */
public record SubmitFocusTributePayload(
        BlockPos gatewayPos,
        int mode,
        int inventorySlot,
        Identifier expectedItemId
) implements CustomPacketPayload {
    public static final int MODE_ITEM_SACRIFICE = 0;
    public static final int MODE_HEALTH_SACRIFICE = 1;

    public static final Type<SubmitFocusTributePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "submit_focus_tribute")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, SubmitFocusTributePayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, SubmitFocusTributePayload::gatewayPos,
                    ByteBufCodecs.VAR_INT, SubmitFocusTributePayload::mode,
                    ByteBufCodecs.VAR_INT, SubmitFocusTributePayload::inventorySlot,
                    Identifier.STREAM_CODEC, SubmitFocusTributePayload::expectedItemId,
                    SubmitFocusTributePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
