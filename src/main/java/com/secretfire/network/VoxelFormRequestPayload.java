package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** C2S: the player pressed the voxel key and asks for a new form (block state id for the disguise). */
public record VoxelFormRequestPayload(int mode, int blockStateId) implements CustomPacketPayload {
    public static final Type<VoxelFormRequestPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "voxel_form_request")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, VoxelFormRequestPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, VoxelFormRequestPayload::mode,
                    ByteBufCodecs.VAR_INT, VoxelFormRequestPayload::blockStateId,
                    VoxelFormRequestPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
