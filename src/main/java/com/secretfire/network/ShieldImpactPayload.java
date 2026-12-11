package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload notifying nearby clients of a projectile or monster impact on an active Ak Siper barrier.
 */
public record ShieldImpactPayload(
        double x,
        double y,
        double z,
        float nx,
        float ny,
        float nz,
        boolean parry
) implements CustomPacketPayload {
    public static final Type<ShieldImpactPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "shield_impact")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, ShieldImpactPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeDouble(val.x());
                        buf.writeDouble(val.y());
                        buf.writeDouble(val.z());
                        buf.writeFloat(val.nx());
                        buf.writeFloat(val.ny());
                        buf.writeFloat(val.nz());
                        buf.writeBoolean(val.parry());
                    },
                    buf -> new ShieldImpactPayload(
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readFloat(),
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
