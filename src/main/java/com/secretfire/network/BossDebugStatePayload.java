package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C toggle payload for {@code /secretfire bossdebug} live 3D hitbox, phase color, and look-ray overlay.
 */
public record BossDebugStatePayload(boolean enabled) implements CustomPacketPayload {
    public static final Type<BossDebugStatePayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("secretfire", "boss_debug_state"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BossDebugStatePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> buf.writeBoolean(val.enabled()),
                    buf -> new BossDebugStatePayload(buf.readBoolean())
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
