package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** S2C: a player's voxel form changed (sent to that player and everyone tracking them). */
public record VoxelFormSyncPayload(int entityId, int mode, int blockStateId) implements CustomPacketPayload {
    public static final Type<VoxelFormSyncPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "voxel_form_sync")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, VoxelFormSyncPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, VoxelFormSyncPayload::entityId,
                    ByteBufCodecs.VAR_INT, VoxelFormSyncPayload::mode,
                    ByteBufCodecs.VAR_INT, VoxelFormSyncPayload::blockStateId,
                    VoxelFormSyncPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
