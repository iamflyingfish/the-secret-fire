package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload orchestrating the one-time world-opening doomsday meteor descent
 * and Secret Fire mid-air shrinking intervention.
 */
public record OpeningMeteorPayload(
        double startX,
        double startY,
        double startZ,
        double endX,
        double endY,
        double endZ,
        float initialRadius,
        float finalRadius,
        float durationSec
) implements CustomPacketPayload {
    public static final Type<OpeningMeteorPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "opening_meteor")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, OpeningMeteorPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeDouble(val.startX());
                        buf.writeDouble(val.startY());
                        buf.writeDouble(val.startZ());
                        buf.writeDouble(val.endX());
                        buf.writeDouble(val.endY());
                        buf.writeDouble(val.endZ());
                        buf.writeFloat(val.initialRadius());
                        buf.writeFloat(val.finalRadius());
                        buf.writeFloat(val.durationSec());
                    },
                    buf -> new OpeningMeteorPayload(
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readFloat(),
                            buf.readFloat(),
                            buf.readFloat()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
