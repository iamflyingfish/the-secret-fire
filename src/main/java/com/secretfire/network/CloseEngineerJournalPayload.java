package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Bidirectional payload closing EngineerJournalScreen cleanly or interrupting it on damage.
 */
public record CloseEngineerJournalPayload(
        boolean interruptedByDamage
) implements CustomPacketPayload {
    public static final Type<CloseEngineerJournalPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "close_engineer_journal")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, CloseEngineerJournalPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> buf.writeBoolean(val.interruptedByDamage()),
                    buf -> new CloseEngineerJournalPayload(buf.readBoolean())
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
