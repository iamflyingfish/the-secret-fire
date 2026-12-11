package com.secretfire.sound;

import com.secretfire.entity.BossCombatGraphRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Shared timeline-driven combat foley audio dispatcher for bosses and Planet 9 fauna.
 * <p>
 * Resolves JSON sound identifiers from {@link BossCombatGraphRegistry} ({@code footstep_sound},
 * {@code windup_sound}, {@code strike_sound}, {@code weakspot_hit_sound}) and applies
 * non-deterministic micro-pitch variation in the {@code [0.92f .. 1.08f]} range on every event
 * so repetitive footsteps, weapon swings, and critical chimes never sound synthetic.
 */
public final class CombatFoleyDispatcher {
    private static final float MIN_PITCH_VAR = 0.92f;
    private static final float MAX_PITCH_VAR = 1.08f;

    private static final Map<String, SoundEvent> SOUND_CACHE = new ConcurrentHashMap<>();

    private CombatFoleyDispatcher() {
    }

    public static float nextMicroPitch(float basePitch) {
        float jitter = MIN_PITCH_VAR + ThreadLocalRandom.current().nextFloat() * (MAX_PITCH_VAR - MIN_PITCH_VAR);
        return Math.max(0.50f, Math.min(1.85f, basePitch * jitter));
    }

    public static void playFootstep(
            ServerLevel level,
            LivingEntity entity,
            BossCombatGraphRegistry.BossStats stats,
            double soundYOffset
    ) {
        if (level == null || entity == null) {
            return;
        }
        if (entity instanceof com.secretfire.entity.EmberKnightBossEntity boss && boss.isEldurAudioProfile()) {
            boss.playEldurFootstep(1.0f);
            return;
        }
        String soundId = (stats != null && stats.footstepSound() != null && !stats.footstepSound().isEmpty())
                ? stats.footstepSound()
                : SecretFireSounds.BOSS_STEP_ID.toString();
        SoundEvent mainStep = resolveSound(soundId, SecretFireSounds.BOSS_STEP);
        SoundSource src = (entity instanceof Enemy) ? SoundSource.HOSTILE : SoundSource.NEUTRAL;
        float baseVol = entity.getBbWidth() < 1.0f ? 0.44f : 0.62f;
        float vol = SecretFireSounds.varyVolume(entity.getRandom(), baseVol);
        level.playSound(null, entity.getX(), entity.getY() + soundYOffset, entity.getZ(),
                mainStep, src, vol, nextMicroPitch(entity.getBbWidth() < 1.0f ? 1.00f : 0.92f));

        // Layered subtle carapace friction undertone strictly for iron-sulfide crustaceans
        if (soundId.contains("crustacean") && ThreadLocalRandom.current().nextInt(3) != 0) {
            SoundEvent friction = resolveSound(SecretFireSounds.CRUSTACEAN_CREAK_ID.toString(), SecretFireSounds.CRUSTACEAN_CREAK);
            level.playSound(null, entity.getX(), entity.getY() + soundYOffset + 0.25, entity.getZ(),
                    friction, src, vol * 0.24f, nextMicroPitch(0.86f));
        }
    }

    public static void playWindup(
            ServerLevel level,
            LivingEntity entity,
            BossCombatGraphRegistry.AttackNode node,
            float volume
    ) {
        if (level == null || entity == null) {
            return;
        }
        if (entity instanceof com.secretfire.entity.EmberKnightBossEntity boss && boss.isEldurAudioProfile()) {
            boss.playEldurEnergyDraw(volume);
            return;
        }
        String soundId = (node != null && node.windupSound() != null && !node.windupSound().isEmpty())
                ? node.windupSound()
                : SecretFireSounds.HATCH_SEAL_ID.toString();
        SoundEvent event = resolveSound(soundId, SecretFireSounds.HATCH_SEAL);
        SoundSource src = (entity instanceof Enemy) ? SoundSource.HOSTILE : SoundSource.NEUTRAL;
        float clamped = Math.min(0.90f, volume);
        level.playSound(null, entity.getX(), entity.getY() + Math.max(0.4, entity.getBbHeight() * 0.55), entity.getZ(),
                event, src, SecretFireSounds.varyVolume(entity.getRandom(), clamped), nextMicroPitch(0.95f));
    }

    public static void playStrike(
            ServerLevel level,
            LivingEntity entity,
            BossCombatGraphRegistry.AttackNode node,
            float volume
    ) {
        if (level == null || entity == null) {
            return;
        }
        if (entity instanceof com.secretfire.entity.EmberKnightBossEntity boss && boss.isEldurAudioProfile()) {
            String anim = node != null ? node.animation() : "";
            if ("overhead_slam".equals(anim) || "delayed_overhead_feint".equals(anim)) {
                boss.playEldurHeavySlam(volume);
            } else {
                boss.playEldurCleave(volume);
            }
            return;
        }
        String soundId = (node != null && node.strikeSound() != null && !node.strikeSound().isEmpty())
                ? node.strikeSound()
                : SecretFireSounds.BOSS_CLEAVE_ID.toString();
        SoundEvent event = resolveSound(soundId, SecretFireSounds.BOSS_CLEAVE);
        SoundSource src = (entity instanceof Enemy) ? SoundSource.HOSTILE : SoundSource.NEUTRAL;
        float clamped = Math.min(0.90f, volume);
        level.playSound(null, entity.getX(), entity.getY() + Math.max(0.4, entity.getBbHeight() * 0.55), entity.getZ(),
                event, src, SecretFireSounds.varyVolume(entity.getRandom(), clamped), nextMicroPitch(1.00f));
    }

    public static void playWeakspotHit(
            ServerLevel level,
            LivingEntity entity,
            BossCombatGraphRegistry.AttackNode node,
            double x,
            double y,
            double z
    ) {
        if (level == null || entity == null) {
            return;
        }
        String soundId = (node != null && node.weakspotHitSound() != null && !node.weakspotHitSound().isEmpty())
                ? node.weakspotHitSound()
                : SecretFireSounds.CRYO_CRYSTAL_SHIMMER_ID.toString();
        SoundEvent chime = resolveSound(soundId, SecretFireSounds.CRYO_CRYSTAL_SHIMMER);
        SoundSource src = (entity instanceof Enemy) ? SoundSource.HOSTILE : SoundSource.NEUTRAL;
        level.playSound(null, x, y, z, chime, src, 0.78f, nextMicroPitch(1.18f));
        level.playSound(null, x, y, z, SoundEvents.ANVIL_PLACE, src, 0.32f, nextMicroPitch(1.56f));
    }

    private static SoundEvent resolveSound(String rawId, SoundEvent fallback) {
        if (rawId == null || rawId.isEmpty()) {
            return fallback;
        }
        return SOUND_CACHE.computeIfAbsent(rawId, id -> {
            Identifier parsed = Identifier.tryParse(id);
            if (parsed == null) {
                return fallback;
            }
            return BuiltInRegistries.SOUND_EVENT.getOptional(parsed).orElse(fallback);
        });
    }
}
