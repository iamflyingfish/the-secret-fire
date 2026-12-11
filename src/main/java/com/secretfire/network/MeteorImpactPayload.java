package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload sent at the exact server tick when the Opening Meteor impacts and carves its crater.
 */
public record MeteorImpactPayload(
        double x,
        double y,
        double z
) implements CustomPacketPayload {
    public static final Type<MeteorImpactPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "meteor_impact")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, MeteorImpactPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeDouble(val.x());
                        buf.writeDouble(val.y());
                        buf.writeDouble(val.z());
                    },
                    buf -> new MeteorImpactPayload(
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
