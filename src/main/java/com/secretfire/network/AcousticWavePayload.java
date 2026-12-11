package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload visualizing translucent acoustic vibration rings traveling from a sound emitter
 * directly toward a Seismic Hunter's head so players intuitively read noise vs stealth.
 */
public record AcousticWavePayload(
        double sx,
        double sy,
        double sz,
        double tx,
        double ty,
        double tz,
        int hunterEntityId
) implements CustomPacketPayload {
    public static final Type<AcousticWavePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "acoustic_wave")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, AcousticWavePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeDouble(val.sx());
                        buf.writeDouble(val.sy());
                        buf.writeDouble(val.sz());
                        buf.writeDouble(val.tx());
                        buf.writeDouble(val.ty());
                        buf.writeDouble(val.tz());
                        buf.writeVarInt(val.hunterEntityId());
                    },
                    buf -> new AcousticWavePayload(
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
