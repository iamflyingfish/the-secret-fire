package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * S2C payload highlighting nearby concealed rare ores and chests for Arayici (Seeker) players.
 */
public record SeekerPulsePayload(List<BlockPos> targets, int durationTicks) implements CustomPacketPayload {
    public static final Type<SeekerPulsePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "seeker_pulse")
    );

    public static final int MAX_TARGETS = 32;

    public static final StreamCodec<RegistryFriendlyByteBuf, SeekerPulsePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        // Same cap as the decoder: writing more left unread positions in the buffer and the
                        // decoder then read durationTicks from the wrong bytes.
                        List<BlockPos> list = val.targets() != null ? val.targets() : List.of();
                        int count = Math.min(MAX_TARGETS, list.size());
                        buf.writeVarInt(count);
                        for (int i = 0; i < count; i++) {
                            buf.writeBlockPos(list.get(i));
                        }
                        buf.writeVarInt(val.durationTicks());
                    },
                    buf -> {
                        int count = Math.min(MAX_TARGETS, Math.max(0, buf.readVarInt()));
                        List<BlockPos> list = new ArrayList<>(count);
                        for (int i = 0; i < count; i++) {
                            list.add(buf.readBlockPos());
                        }
                        int duration = buf.readVarInt();
                        return new SeekerPulsePayload(list, duration);
                    }
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
