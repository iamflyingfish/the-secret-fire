package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload synchronizing Spark Shower night event state and optional start announcement.
 */
public record SparkShowerStatePayload(boolean active, boolean announce) implements CustomPacketPayload {
    public static final Type<SparkShowerStatePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "spark_shower_state")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, SparkShowerStatePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL,
                    SparkShowerStatePayload::active,
                    ByteBufCodecs.BOOL,
                    SparkShowerStatePayload::announce,
                    SparkShowerStatePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
