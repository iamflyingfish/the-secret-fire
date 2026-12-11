package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload syncing Planet 9 cosmic magnetosphere aurora intensity & solar geomagnetic storm strength.
 */
public record CosmicAuroraPayload(
        boolean active,
        float intensity,
        float spectralPhase
) implements CustomPacketPayload {
    public static final Type<CosmicAuroraPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "cosmic_aurora")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, CosmicAuroraPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeBoolean(val.active());
                        buf.writeFloat(val.intensity());
                        buf.writeFloat(val.spectralPhase());
                    },
                    buf -> new CosmicAuroraPayload(
                            buf.readBoolean(),
                            buf.readFloat(),
                            buf.readFloat()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
