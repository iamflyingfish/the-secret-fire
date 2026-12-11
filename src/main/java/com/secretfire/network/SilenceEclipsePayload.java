package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload synchronizing the Great Eclipse (Büyük Tutulma) phase & sky darkening factor.
 */
public record SilenceEclipsePayload(
        String phase,
        float silenceIntensity,
        int remainingTicks,
        boolean cleared
) implements CustomPacketPayload {
    public static final Type<SilenceEclipsePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "silence_eclipse")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, SilenceEclipsePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeUtf(val.phase() != null ? val.phase() : "Dormant", 32);
                        buf.writeFloat(val.silenceIntensity());
                        buf.writeVarInt(val.remainingTicks());
                        buf.writeBoolean(val.cleared());
                    },
                    buf -> new SilenceEclipsePayload(
                            buf.readUtf(32),
                            buf.readFloat(),
                            buf.readVarInt(),
                            buf.readBoolean()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
