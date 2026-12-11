package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C sync for localized surface dust & frost storms in Magnetic Canyons / Sulfur Ash Basins.
 */
public record LocalStormPayload(boolean active, float intensity, String stormZone) implements CustomPacketPayload {
    public static final Type<LocalStormPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("secretfire", "local_storm"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LocalStormPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public LocalStormPayload decode(RegistryFriendlyByteBuf buf) {
                    boolean active = buf.readBoolean();
                    float intensity = buf.readFloat();
                    String zone = buf.readUtf(64);
                    return new LocalStormPayload(active, intensity, zone);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, LocalStormPayload val) {
                    buf.writeBoolean(val.active());
                    buf.writeFloat(val.intensity());
                    buf.writeUtf(val.stormZone() != null ? val.stormZone() : "", 64);
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
