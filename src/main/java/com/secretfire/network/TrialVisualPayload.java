package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload synchronizing active Wrath Trial visual state (ash twilight & ember rings)
 * and active White Flame Grace aura.
 */
public record TrialVisualPayload(
        boolean trialActive,
        boolean hasGrace,
        BlockPos altarPos
) implements CustomPacketPayload {
    public static final Type<TrialVisualPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "trial_visual")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, TrialVisualPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeBoolean(val.trialActive());
                        buf.writeBoolean(val.hasGrace());
                        buf.writeBlockPos(val.altarPos() != null ? val.altarPos() : BlockPos.ZERO);
                    },
                    buf -> new TrialVisualPayload(
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBlockPos()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
