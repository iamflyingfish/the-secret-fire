package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload dispatching a long-arc shooting comet meteoroid streak during Spark Shower nights.
 */
public record MeteorStrikePayload(
        double startX,
        double startY,
        double startZ,
        double endX,
        double endY,
        double endZ,
        int durationTicks
) implements CustomPacketPayload {
    public static final Type<MeteorStrikePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "meteor_strike")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, MeteorStrikePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeDouble(val.startX());
                        buf.writeDouble(val.startY());
                        buf.writeDouble(val.startZ());
                        buf.writeDouble(val.endX());
                        buf.writeDouble(val.endY());
                        buf.writeDouble(val.endZ());
                        buf.writeVarInt(val.durationTicks());
                    },
                    buf -> new MeteorStrikePayload(
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readVarInt()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
