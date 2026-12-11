package com.secretfire.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Guarded client-to-server send. ClientPlayNetworking.send throws when there is no play connection
 * (screens closing during disconnect, title screen, a server without this mod), which crashed the client.
 */
public final class ClientNet {
    private ClientNet() {
    }

    /** Sends only while connected to a server that accepts this channel. Returns whether it was sent. */
    public static boolean send(CustomPacketPayload payload) {
        if (payload == null) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getConnection() == null || !ClientPlayNetworking.canSend(payload.type())) {
            return false;
        }
        ClientPlayNetworking.send(payload);
        return true;
    }
}
