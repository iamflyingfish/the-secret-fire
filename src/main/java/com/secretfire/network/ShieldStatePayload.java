package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload notifying nearby clients when a player's Seyyar Fener "Ak Siper" shield activates or fades out.
 */
public record ShieldStatePayload(int entityId, boolean active, float radius) implements CustomPacketPayload {
    public static final Type<ShieldStatePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "shield_state")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, ShieldStatePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT,
                    ShieldStatePayload::entityId,
                    ByteBufCodecs.BOOL,
                    ShieldStatePayload::active,
                    ByteBufCodecs.FLOAT,
                    ShieldStatePayload::radius,
                    ShieldStatePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
