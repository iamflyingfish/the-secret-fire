package com.secretfire.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * S2C payload opening 9. Gezegen Rehber Kitabı (secretfire:ember_codex) with live progression state,
 * 4-chapter quest node mask, surface hearths, and discovered tablet chronicles.
 */
public record OpenCodexPayload(
        int bondScore,
        String cosmicVow,
        boolean tyrantDefeated,
        boolean hasGrace,
        int starIronForged,
        List<Integer> unlockedRecords,
        int rekindledCount,
        boolean eclipseCleared,
        List<Integer> discoveredTablets,
        boolean watchmanKilledBeforeTruth,
        boolean mainHearthRekindled,
        int progressMask,
        int surfaceHearthsCount
) implements CustomPacketPayload {
    public static final Type<OpenCodexPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("secretfire", "open_codex")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenCodexPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeVarInt(val.bondScore());
                        buf.writeUtf(val.cosmicVow() != null ? val.cosmicVow() : "", 32);
                        buf.writeBoolean(val.tyrantDefeated());
                        buf.writeBoolean(val.hasGrace());
                        buf.writeVarInt(val.starIronForged());
                        List<Integer> recs = val.unlockedRecords() != null ? val.unlockedRecords() : Collections.emptyList();
                        buf.writeVarInt(Math.min(32, recs.size()));
                        for (int i = 0; i < Math.min(32, recs.size()); i++) {
                            buf.writeVarInt(recs.get(i));
                        }
                        buf.writeVarInt(val.rekindledCount());
                        buf.writeBoolean(val.eclipseCleared());
                        List<Integer> tablets = val.discoveredTablets() != null ? val.discoveredTablets() : Collections.emptyList();
                        buf.writeVarInt(Math.min(16, tablets.size()));
                        for (int i = 0; i < Math.min(16, tablets.size()); i++) {
                            buf.writeVarInt(tablets.get(i));
                        }
                        buf.writeBoolean(val.watchmanKilledBeforeTruth());
                        buf.writeBoolean(val.mainHearthRekindled());
                        buf.writeVarInt(val.progressMask());
                        buf.writeVarInt(val.surfaceHearthsCount());
                    },
                    buf -> {
                        int bond = buf.readVarInt();
                        String vow = buf.readUtf(32);
                        boolean trialWon = buf.readBoolean();
                        boolean grace = buf.readBoolean();
                        int forged = buf.readVarInt();
                        int count = Math.max(0, Math.min(32, buf.readVarInt()));
                        List<Integer> recs = new ArrayList<>(count);
                        for (int i = 0; i < count; i++) {
                            recs.add(buf.readVarInt());
                        }
                        int rekindled = buf.readVarInt();
                        boolean cleared = buf.readBoolean();
                        int tabletCount = Math.max(0, Math.min(16, buf.readVarInt()));
                        List<Integer> tablets = new ArrayList<>(tabletCount);
                        for (int i = 0; i < tabletCount; i++) {
                            tablets.add(buf.readVarInt());
                        }
                        boolean killedBeforeTruth = buf.readBoolean();
                        boolean mainHearthRekindled = buf.readBoolean();
                        int progressMask = buf.readVarInt();
                        int surfaceHearthsCount = buf.readVarInt();
                        return new OpenCodexPayload(
                                bond, vow, trialWon, grace, forged, recs, rekindled,
                                cleared, tablets, killedBeforeTruth, mainHearthRekindled,
                                progressMask, surfaceHearthsCount
                        );
                    }
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
