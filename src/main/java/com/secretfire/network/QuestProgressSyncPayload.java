package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Lightweight S2C live progression snapshot for the top-left Quest Tracker HUD.
 */
public record QuestProgressSyncPayload(
        int progressMask,
        int discoveredTabletsCount,
        int surfaceHearthsCount,
        int rekindledCount,
        boolean tyrantDefeated,
        boolean hasGrace,
        boolean mainHearthRekindled,
        boolean unlockedRecordsAny,
        boolean chapterOneStarted
) implements CustomPacketPayload {
    public static final Type<QuestProgressSyncPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "quest_progress_sync")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, QuestProgressSyncPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeVarInt(val.progressMask());
                        buf.writeVarInt(val.discoveredTabletsCount());
                        buf.writeVarInt(val.surfaceHearthsCount());
                        buf.writeVarInt(val.rekindledCount());
                        buf.writeBoolean(val.tyrantDefeated());
                        buf.writeBoolean(val.hasGrace());
                        buf.writeBoolean(val.mainHearthRekindled());
                        buf.writeBoolean(val.unlockedRecordsAny());
                        buf.writeBoolean(val.chapterOneStarted());
                    },
                    buf -> new QuestProgressSyncPayload(
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
