package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * C2S payload fired when a player wearing Kinetic Thruster Boots triggers a mid-air thruster impulse.
 */
public record KineticThrustPayload(
        float dirX,
        float dirZ,
        boolean forwardBoost
) implements CustomPacketPayload {
    public static final Type<KineticThrustPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "kinetic_thrust")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, KineticThrustPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeFloat(val.dirX());
                        buf.writeFloat(val.dirZ());
                        buf.writeBoolean(val.forwardBoost());
                    },
                    buf -> new KineticThrustPayload(
                            buf.readFloat(),
                            buf.readFloat(),
                            buf.readBoolean()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
