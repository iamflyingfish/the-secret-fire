package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C payload triggered by boss heavy footsteps, weapon snaps, overhead slam impacts,
 * posture stagger breaks, and Ak Siper shield clashes to drive client trauma shake, hitstop,
 * and voxel tectonic debris.
 */
public record BossCombatFxPayload(
        double x,
        double y,
        double z,
        int eventKind,
        float intensity,
        int blockStateId
) implements CustomPacketPayload {
    public static final int EVENT_HEAVY_STEP = 0;      // 0.08f
    public static final int EVENT_WHIP_CRACK = 1;      // 0.18f
    public static final int EVENT_WIDE_CLEAVE = 2;     // 0.30f
    public static final int EVENT_OVERHEAD_SLAM = 3;   // 0.65f + Block.getId(groundState)
    public static final int EVENT_STAGGER_BREAK = 4;   // 0.55f + 3-frame hitstop
    public static final int EVENT_SHIELD_CLASH = 5;    // 0.42f + 3-frame hitstop

    public static final Type<BossCombatFxPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("secretfire", "boss_combat_fx"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BossCombatFxPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeDouble(val.x());
                        buf.writeDouble(val.y());
                        buf.writeDouble(val.z());
                        buf.writeVarInt(val.eventKind());
                        buf.writeFloat(val.intensity());
                        buf.writeVarInt(val.blockStateId());
                    },
                    buf -> new BossCombatFxPayload(
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readVarInt(),
                            buf.readFloat(),
                            buf.readVarInt()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
