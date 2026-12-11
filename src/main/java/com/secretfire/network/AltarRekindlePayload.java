package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload triggered when an extinguished Ancient Altar is rekindled,
 * firing a crisp client ember pulse and keeper chronicle subtitle.
 */
public record AltarRekindlePayload(
        BlockPos pos,
        int recordId,
        String keeperTitle,
        String subtitle
) implements CustomPacketPayload {
    public static final Type<AltarRekindlePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "altar_rekindle")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, AltarRekindlePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeBlockPos(val.pos());
                        buf.writeVarInt(val.recordId());
                        buf.writeUtf(val.keeperTitle() != null ? val.keeperTitle() : "", 256);
                        buf.writeUtf(val.subtitle() != null ? val.subtitle() : "", 512);
                    },
                    buf -> new AltarRekindlePayload(
                            buf.readBlockPos(),
                            buf.readVarInt(),
                            buf.readUtf(256),
                            buf.readUtf(512)
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
