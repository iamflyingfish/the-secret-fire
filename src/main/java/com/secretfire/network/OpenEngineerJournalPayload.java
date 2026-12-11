package com.secretfire.network;

import com.secretfire.journal.EngineerJournalData;
import com.secretfire.journal.JournalTelemetry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;

/**
 * S2C payload opening EngineerJournalScreen with synced DataComponent pages and telemetry.
 */
public record OpenEngineerJournalPayload(
        InteractionHand hand,
        EngineerJournalData data,
        JournalTelemetry telemetry,
        String initialRelicQuote
) implements CustomPacketPayload {
    public static final Type<OpenEngineerJournalPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "open_engineer_journal")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenEngineerJournalPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeBoolean(val.hand() == InteractionHand.OFF_HAND);
                        EngineerJournalData.STREAM_CODEC.encode(buf, val.data());
                        JournalTelemetry.STREAM_CODEC.encode(buf, val.telemetry());
                        buf.writeUtf(val.initialRelicQuote() != null ? val.initialRelicQuote() : "", 512);
                    },
                    buf -> new OpenEngineerJournalPayload(
                            buf.readBoolean() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND,
                            EngineerJournalData.STREAM_CODEC.decode(buf),
                            JournalTelemetry.STREAM_CODEC.decode(buf),
                            buf.readUtf(512)
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
