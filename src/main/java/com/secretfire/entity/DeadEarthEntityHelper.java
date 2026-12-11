package com.secretfire.entity;

import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zero-allocation entity spatial query helpers and diegetic armor ricochet feedback for Planet 9.
 */
public final class DeadEarthEntityHelper {
    public static final double FULL_AI_RADIUS_SQ = 24.0 * 24.0;
    private static final long ARMOR_RICOCHET_HINT_COOLDOWN_TICKS = 60L;
    private static final Map<UUID, Long> LAST_ARMOR_HINT_TICK = new ConcurrentHashMap<>();

    private DeadEarthEntityHelper() {}

    public static void clearHints() {
        LAST_ARMOR_HINT_TICK.clear();
    }

    public static void clearPlayer(UUID uuid) {
        if (uuid != null) LAST_ARMOR_HINT_TICK.remove(uuid);
    }

    /**
     * Emits bright blue-white metallic ricochet sparks, a sharp resonant metal clang,
     * and a cooldown-gated action-bar hint when striking unbroken armor without Ark Kesici.
     */
    public static void emitArmorRicochet(ServerLevel level, Vec3 hitPos, LivingEntity attacker) {
        if (level == null || hitPos == null) {
            return;
        }
        var rng = level.getRandom();
        level.sendParticles(
                ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xD8F2FF),
                hitPos.x, hitPos.y, hitPos.z,
                12, 0.22, 0.22, 0.22, 0.11
        );
        level.sendParticles(
                ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0x9BE2FF),
                hitPos.x, hitPos.y, hitPos.z,
                6, 0.16, 0.16, 0.16, 0.06
        );
        level.sendParticles(
                ParticleTypes.ELECTRIC_SPARK,
                hitPos.x, hitPos.y, hitPos.z,
                10, 0.24, 0.24, 0.24, 0.14
        );

        level.playSound(
                null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.SHIELD_BLOCK.value(), SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(rng, 0.78f),
                SecretFireSounds.varyPitch(rng, 1.38f)
        );
        level.playSound(
                null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.ANVIL_PLACE, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(rng, 0.48f),
                SecretFireSounds.varyPitch(rng, 1.56f)
        );

        if (attacker instanceof ServerPlayer sp) {
            long now = level.getGameTime();
            long last = LAST_ARMOR_HINT_TICK.getOrDefault(sp.getUUID(), -1000L);
            if (now - last >= ARMOR_RICOCHET_HINT_COOLDOWN_TICKS) {
                LAST_ARMOR_HINT_TICK.put(sp.getUUID(), now);
                sp.sendOverlayMessage(
                        com.secretfire.text.Tx.c("⟦secretfire.world.t031⟧")
                                .withStyle(s -> s.withColor(0x9BE2FF))
                );
            }
        }
    }

    /**
     * Returns the nearest alive, non-creative/non-spectator player within {@code maxDist},
     * or {@code null} if none is within range. Allocates zero iterators, lambdas, or AABBs.
     */
    public static Player findNearestActivePlayer(ServerLevel level, Entity self, double maxDist) {
        if (level == null || self == null) {
            return null;
        }
        List<ServerPlayer> players = level.players();
        int n = players.size();
        if (n == 0) {
            return null;
        }
        double sx = self.getX();
        double sy = self.getY();
        double sz = self.getZ();
        double bestDistSq = maxDist * maxDist;
        Player best = null;
        for (int i = 0; i < n; i++) {
            ServerPlayer p = players.get(i);
            if (!p.isAlive() || p.isCreative() || p.isSpectator()) {
                continue;
            }
            double dx = p.getX() - sx;
            double dy = p.getY() - sy;
            double dz = p.getZ() - sz;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 <= bestDistSq) {
                bestDistSq = d2;
                best = p;
            }
        }
        return best;
    }

    /**
     * Checks whether any alive non-creative/non-spectator player is within 24 blocks of {@code self}.
     */
    public static boolean isPlayerWithinFullAiRange(ServerLevel level, Entity self) {
        return findNearestActivePlayer(level, self, 24.0) != null;
    }
}
