package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload triggered by Ember Knight Boss shockwaves (intro, obsidian slam, phase shift, core nova)
 * to drive distance-attenuated client trauma shake, FOV impact punch, and shock particles.
 */
public record BossShockwavePayload(
        double x,
        double y,
        double z,
        float intensity,
        int kind
) implements CustomPacketPayload {
    public static final int KIND_INTRO = 0;
    public static final int KIND_SLAM = 1;
    public static final int KIND_PHASE_SHIFT = 2;
    public static final int KIND_CORE_NOVA = 3;
    public static final int KIND_WHIP = 4;

    public static final Type<BossShockwavePayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "boss_shockwave")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, BossShockwavePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeDouble(val.x());
                        buf.writeDouble(val.y());
                        buf.writeDouble(val.z());
                        buf.writeFloat(val.intensity());
                        buf.writeVarInt(val.kind());
                    },
                    buf -> new BossShockwavePayload(
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readFloat(),
                            buf.readVarInt()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
