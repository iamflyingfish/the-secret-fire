package com.secretfire.network;

import com.secretfire.journal.EngineerJournalData;
import com.secretfire.journal.JournalTelemetry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload delivering the Engineer's offline reply, updated clarity/archive state, and sketch ID.
 */
public record EngineerJournalReplyPayload(
        EngineerJournalData.ArchiveEntry entry,
        EngineerJournalData updatedData,
        JournalTelemetry telemetry
) implements CustomPacketPayload {
    public static final Type<EngineerJournalReplyPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "engineer_journal_reply")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, EngineerJournalReplyPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        EngineerJournalData.ArchiveEntry.STREAM_CODEC.encode(buf, val.entry());
                        EngineerJournalData.STREAM_CODEC.encode(buf, val.updatedData());
                        JournalTelemetry.STREAM_CODEC.encode(buf, val.telemetry());
                    },
                    buf -> new EngineerJournalReplyPayload(
                            EngineerJournalData.ArchiveEntry.STREAM_CODEC.decode(buf),
                            EngineerJournalData.STREAM_CODEC.decode(buf),
                            JournalTelemetry.STREAM_CODEC.decode(buf)
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
