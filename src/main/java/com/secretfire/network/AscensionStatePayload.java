package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload synchronizing:
 * - {@code veilAlpha}: 0..1 smooth #050507 dark star-sky veil during the Ascension / Return reverse-gravity lift
 * - {@code mainHearthRekindled}: whether Ana Ocak in Ölü Toprak is permanently rekindled
 */
public record AscensionStatePayload(
        float veilAlpha,
        boolean mainHearthRekindled
) implements CustomPacketPayload {

    public static final Type<AscensionStatePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "ascension_state")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, AscensionStatePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeFloat(val.veilAlpha());
                        buf.writeBoolean(val.mainHearthRekindled());
                    },
                    buf -> new AscensionStatePayload(
                            buf.readFloat(),
                            buf.readBoolean()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
