package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Triggers the seamless GTA-style orbital sky-zoom camera transition between Overworld and Planet 9.
 */
public record OrbitalTransitPayload(
        boolean toPlanet9,
        double originX,
        double originY,
        double originZ,
        float startYaw
) implements CustomPacketPayload {
    public static final Type<OrbitalTransitPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "orbital_transit")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, OrbitalTransitPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL, OrbitalTransitPayload::toPlanet9,
                    ByteBufCodecs.DOUBLE, OrbitalTransitPayload::originX,
                    ByteBufCodecs.DOUBLE, OrbitalTransitPayload::originY,
                    ByteBufCodecs.DOUBLE, OrbitalTransitPayload::originZ,
                    ByteBufCodecs.FLOAT, OrbitalTransitPayload::startYaw,
                    OrbitalTransitPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
