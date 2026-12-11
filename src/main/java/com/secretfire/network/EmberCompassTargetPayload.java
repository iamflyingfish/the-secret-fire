package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C sync for Polar Needle active target coordinates while carried by the player.
 */
public record EmberCompassTargetPayload(
        boolean hasTarget,
        double targetX,
        double targetZ,
        String targetLabel
) implements CustomPacketPayload {
    public static final Type<EmberCompassTargetPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("secretfire", "ember_compass_target"));

    public static final StreamCodec<RegistryFriendlyByteBuf, EmberCompassTargetPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public EmberCompassTargetPayload decode(RegistryFriendlyByteBuf buf) {
                    boolean hasTarget = buf.readBoolean();
                    double targetX = buf.readDouble();
                    double targetZ = buf.readDouble();
                    String targetLabel = buf.readUtf(256);
                    return new EmberCompassTargetPayload(hasTarget, targetX, targetZ, targetLabel);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, EmberCompassTargetPayload val) {
                    buf.writeBoolean(val.hasTarget());
                    buf.writeDouble(val.targetX());
                    buf.writeDouble(val.targetZ());
                    buf.writeUtf(val.targetLabel() != null ? val.targetLabel() : "", 256);
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
