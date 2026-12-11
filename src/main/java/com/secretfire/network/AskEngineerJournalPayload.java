package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;

/**
 * C2S payload sending the player's written prompt in EngineerJournalScreen to the local server brain.
 */
public record AskEngineerJournalPayload(
        InteractionHand hand,
        String question,
        boolean turkishLocale
) implements CustomPacketPayload {
    public static final Type<AskEngineerJournalPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "ask_engineer_journal")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, AskEngineerJournalPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeBoolean(val.hand() == InteractionHand.OFF_HAND);
                        buf.writeUtf(val.question() != null ? val.question() : "",
                                C2SPacketGuard.MAX_C2S_QUERY_LENGTH);
                        buf.writeBoolean(val.turkishLocale());
                    },
                    buf -> new AskEngineerJournalPayload(
                            buf.readBoolean() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND,
                            buf.readUtf(C2SPacketGuard.MAX_C2S_QUERY_LENGTH),
                            buf.readBoolean()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
