package com.secretfire.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload synchronizing active Secret Fire core locations and orbital elapsed ticks
 * so the client can render the nested energy core and smooth frame-rate orb interpolation.
 */
public record FireSyncPayload(BlockPos pos, boolean active, long elapsedTicks) implements CustomPacketPayload {
    public static final Type<FireSyncPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "fire_sync")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, FireSyncPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC,
                    FireSyncPayload::pos,
                    ByteBufCodecs.BOOL,
                    FireSyncPayload::active,
                    ByteBufCodecs.VAR_LONG,
                    FireSyncPayload::elapsedTicks,
                    FireSyncPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
