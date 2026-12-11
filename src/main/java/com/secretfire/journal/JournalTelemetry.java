package com.secretfire.journal;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;

/**
 * Snapshot of live world, vitals, lantern fuel, surface night state, spatial coordinates,
 * origin direction, off-hand item, last death location, progression, and carried relic state.
 */
public record JournalTelemetry(
        float health,
        float maxHealth,
        boolean inDeadEarth,
        boolean isWarm,
        int chillExposure,
        int tabletsReadCount,
        int discoveredTabletsMask,
        int rekindledAltarsCount,
        boolean visitedDeadEarth,
        boolean orbitalGatewayUnlocked,
        boolean mainHearthBuilt,
        boolean watchmanDefeated,
        boolean watchmanKilledBeforeTruth,
        boolean calderaOpened,
        boolean mainHearthRekindled,
        int lanternCharge,
        boolean hasArcCutter,
        boolean hasPressureMaul,
        int carriedRelicsMask,
        String biomeId,
        int blockX,
        int blockY,
        int blockZ,
        String dimensionId,
        int distanceToOrigin,
        int originDirectionSector,
        String offhandItemId,
        boolean hasLastDeath,
        int lastDeathX,
        int lastDeathY,
        int lastDeathZ,
        int lanternFuelPercent,
        boolean isNightOnSurface
) {
    public static final int RELIC_COMMANDER_INSIGNIA = 1 << 0;
    public static final int RELIC_BASALT_TABLET = 1 << 1;
    public static final int RELIC_KOR_SEAL = 1 << 2;
    public static final int RELIC_SEAL_EMBLEM = 1 << 3;
    public static final int RELIC_ARC_CUTTER = 1 << 4;

    public static final StreamCodec<RegistryFriendlyByteBuf, JournalTelemetry> STREAM_CODEC =
            StreamCodec.of(
                    (buf, t) -> {
                        buf.writeFloat(t.health());
                        buf.writeFloat(t.maxHealth());
                        buf.writeBoolean(t.inDeadEarth());
                        buf.writeBoolean(t.isWarm());
                        buf.writeVarInt(t.chillExposure());
                        buf.writeVarInt(t.tabletsReadCount());
                        buf.writeVarInt(t.discoveredTabletsMask());
                        buf.writeVarInt(t.rekindledAltarsCount());
                        buf.writeBoolean(t.visitedDeadEarth());
                        buf.writeBoolean(t.orbitalGatewayUnlocked());
                        buf.writeBoolean(t.mainHearthBuilt());
                        buf.writeBoolean(t.watchmanDefeated());
                        buf.writeBoolean(t.watchmanKilledBeforeTruth());
                        buf.writeBoolean(t.calderaOpened());
                        buf.writeBoolean(t.mainHearthRekindled());
                        buf.writeVarInt(t.lanternCharge());
                        buf.writeBoolean(t.hasArcCutter());
                        buf.writeBoolean(t.hasPressureMaul());
                        buf.writeVarInt(t.carriedRelicsMask());
                        buf.writeUtf(t.biomeId(), 128);
                        buf.writeVarInt(t.blockX());
                        buf.writeVarInt(t.blockY());
                        buf.writeVarInt(t.blockZ());
                        buf.writeUtf(t.dimensionId(), 128);
                        buf.writeVarInt(t.distanceToOrigin());
                        buf.writeVarInt(t.originDirectionSector());
                        buf.writeUtf(t.offhandItemId(), 128);
                        buf.writeBoolean(t.hasLastDeath());
                        buf.writeVarInt(t.lastDeathX());
                        buf.writeVarInt(t.lastDeathY());
                        buf.writeVarInt(t.lastDeathZ());
                        buf.writeVarInt(t.lanternFuelPercent());
                        buf.writeBoolean(t.isNightOnSurface());
                    },
                    buf -> new JournalTelemetry(
                            buf.readFloat(),
                            buf.readFloat(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readVarInt(),
                            buf.readUtf(128),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readUtf(128),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readUtf(128),
                            buf.readBoolean(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readBoolean()
                    )
            );

    public JournalTelemetry {
        health = Math.max(0.0f, health);
        maxHealth = Math.max(1.0f, maxHealth);
        chillExposure = Mth.clamp(chillExposure, 0, 400);
        tabletsReadCount = Mth.clamp(tabletsReadCount, 0, 6);
        rekindledAltarsCount = Mth.clamp(rekindledAltarsCount, 0, 3);
        lanternCharge = Mth.clamp(lanternCharge, -1, 100);
        biomeId = biomeId != null ? biomeId : "";
        dimensionId = dimensionId != null ? dimensionId : "";
        distanceToOrigin = Math.max(0, distanceToOrigin);
        originDirectionSector = Math.floorMod(originDirectionSector, 8);
        offhandItemId = offhandItemId != null ? offhandItemId : "";
        lanternFuelPercent = Mth.clamp(lanternFuelPercent, -1, 100);
    }

    public boolean hasRelic(int relicBit) {
        return (carriedRelicsMask & relicBit) != 0;
    }

    public boolean hasAnyRelic() {
        return carriedRelicsMask != 0;
    }

    public static int computeDirectionSectorToOrigin(int blockX, int blockZ) {
        double dx = -blockX;
        double dz = -blockZ;
        if (dx == 0.0 && dz == 0.0) {
            return 0;
        }
        double deg = Math.toDegrees(Math.atan2(dx, -dz));
        if (deg < 0.0) {
            deg += 360.0;
        }
        return ((int) Math.floor((deg + 22.5) / 45.0)) & 7;
    }

    public static int computeDirectionSectorFromOrigin(int targetX, int targetZ) {
        if (targetX == 0 && targetZ == 0) {
            return 0;
        }
        double deg = Math.toDegrees(Math.atan2((double) targetX, (double) -targetZ));
        if (deg < 0.0) {
            deg += 360.0;
        }
        return ((int) Math.floor((deg + 22.5) / 45.0)) & 7;
    }
}
