package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** S2C: a voxel-form player landed hard; strength 0..1 grows with fall height. */
public record VoxelImpactPayload(int entityId, float strength) implements CustomPacketPayload {
    public static final Type<VoxelImpactPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "voxel_impact")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, VoxelImpactPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, VoxelImpactPayload::entityId,
                    ByteBufCodecs.FLOAT, VoxelImpactPayload::strength,
                    VoxelImpactPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
