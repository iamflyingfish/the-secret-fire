package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Lightweight S2C visual shockwave packet emitted on slam {@code strike_start} frames
 * ({@code overhead_slam}, {@code heavy_slam}, {@code gravity_slam}, {@code tremor_slam}).
 * Drives non-destructive client-only ground surface block ripples in expanding rings.
 */
public record GroundShockwavePayload(
        double x,
        double y,
        double z,
        float minRadius,
        float maxRadius,
        float intensity
) implements CustomPacketPayload {

    public static final Type<GroundShockwavePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "ground_shockwave")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, GroundShockwavePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeDouble(val.x());
                        buf.writeDouble(val.y());
                        buf.writeDouble(val.z());
                        buf.writeFloat(val.minRadius());
                        buf.writeFloat(val.maxRadius());
                        buf.writeFloat(val.intensity());
                    },
                    buf -> new GroundShockwavePayload(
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
