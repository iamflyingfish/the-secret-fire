package com.secretfire.sound;

import com.secretfire.SecretFireMod;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Custom Ogg Vorbis sound events and natural pitch/volume variation helpers for The Secret Fire.
 */
public final class SecretFireSounds {
    private static final int VARIATION_BUCKETS = 7;
    private static final AtomicInteger LAST_PITCH_BUCKET = new AtomicInteger(-1);
    private static final AtomicInteger LAST_VOLUME_BUCKET = new AtomicInteger(-1);

    public static final Identifier COSMIC_HUM_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "cosmic_hum");
    public static final Identifier COSMIC_SWELL_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "cosmic_swell");
    public static final Identifier EMBER_WHISPER_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "ember_whisper");
    public static final Identifier METEOR_IMPACT_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "meteor_impact");
    public static final Identifier SANCTUARY_PULSE_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "sanctuary_pulse");
    public static final Identifier BOSS_STEP_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "boss_step");
    public static final Identifier BOSS_CLEAVE_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "boss_cleave");
    public static final Identifier BOSS_SHIELD_BREAK_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "boss_shield_break");
    public static final Identifier BOSS_WHIP_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "boss_whip");
    public static final Identifier BOSS_SLAM_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "boss_slam");
    public static final Identifier BOSS_HURT_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "boss_hurt");
    public static final Identifier BOSS_DEATH_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "boss_death");
    public static final Identifier FIRESTORM_VORTEX_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "firestorm_vortex");
    public static final Identifier DEAD_EARTH_WIND_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "dead_earth_wind");
    public static final Identifier DEAD_EARTH_ICE_CRACK_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "dead_earth_ice_crack");
    public static final Identifier DEAD_EARTH_SEISMIC_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "dead_earth_seismic");

    public static final Identifier CRUSTACEAN_STEP_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "crustacean_step");
    public static final Identifier CRUSTACEAN_CREAK_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "crustacean_creak");
    public static final Identifier CRUSTACEAN_STEAM_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "crustacean_steam");
    public static final Identifier CRUSTACEAN_WARN_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "crustacean_warn");
    public static final Identifier STALKER_CLICK_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "stalker_click");
    public static final Identifier STALKER_GROWL_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "stalker_growl");
    public static final Identifier STALKER_POUNCE_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "stalker_pounce");
    public static final Identifier STALKER_STEP_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "stalker_step");
    public static final Identifier TICK_CHITTER_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "tick_chitter");
    public static final Identifier TICK_WAKE_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "tick_wake");
    public static final Identifier TICK_LATCH_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "tick_latch");
    public static final Identifier FROST_BREATH_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "frost_breath");
    public static final Identifier THERMIC_SLICE_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "thermic_slice");
    public static final Identifier TECTONIC_SLAM_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "tectonic_slam");
    public static final Identifier RIFT_PULSE_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "rift_pulse");
    public static final Identifier KINETIC_THRUST_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "kinetic_thrust");
    public static final Identifier INDUCTION_HUM_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "induction_hum");
    public static final Identifier HATCH_SEAL_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "hatch_seal");
    public static final Identifier MUSIC_VOID_ELEGY_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "music_void_elegy");
    public static final Identifier MUSIC_MAGNETIC_DRIFT_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "music_magnetic_drift");
    public static final Identifier MENU_AMBIENT_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "menu_ambient");
    public static final Identifier LANTERN_CRACKLE_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "lantern_crackle");
    public static final Identifier HEAVY_BOOT_IMPACT_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "heavy_boot_impact");
    public static final Identifier SEISMIC_HUNTER_CLICK_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "seismic_hunter_click");
    public static final Identifier CRUSTACEAN_HISS_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "crustacean_hiss");
    public static final Identifier COMPASS_PULSE_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compass_pulse");
    public static final Identifier SULFUR_FISSURE_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "sulfur_fissure");
    public static final Identifier CRYO_CRYSTAL_SHIMMER_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "cryo_crystal_chime");
    public static final Identifier BASALT_BACK_STEP_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "basalt_back_step");
    public static final Identifier BASALT_BACK_CRUNCH_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "basalt_back_crunch");

    public static final SoundEvent COSMIC_HUM = SoundEvent.createVariableRangeEvent(COSMIC_HUM_ID);
    public static final SoundEvent COSMIC_SWELL = SoundEvent.createVariableRangeEvent(COSMIC_SWELL_ID);
    public static final SoundEvent EMBER_WHISPER = SoundEvent.createVariableRangeEvent(EMBER_WHISPER_ID);
    public static final SoundEvent METEOR_IMPACT = SoundEvent.createVariableRangeEvent(METEOR_IMPACT_ID);
    public static final SoundEvent SANCTUARY_PULSE = SoundEvent.createVariableRangeEvent(SANCTUARY_PULSE_ID);
    public static final SoundEvent BOSS_STEP = SoundEvent.createVariableRangeEvent(BOSS_STEP_ID);
    public static final SoundEvent BOSS_CLEAVE = SoundEvent.createVariableRangeEvent(BOSS_CLEAVE_ID);
    public static final SoundEvent BOSS_SHIELD_BREAK = SoundEvent.createVariableRangeEvent(BOSS_SHIELD_BREAK_ID);
    public static final SoundEvent BOSS_WHIP = SoundEvent.createVariableRangeEvent(BOSS_WHIP_ID);
    public static final SoundEvent BOSS_SLAM = SoundEvent.createVariableRangeEvent(BOSS_SLAM_ID);
    public static final SoundEvent BOSS_HURT = SoundEvent.createVariableRangeEvent(BOSS_HURT_ID);
    public static final SoundEvent BOSS_DEATH = SoundEvent.createVariableRangeEvent(BOSS_DEATH_ID);
    public static final SoundEvent FIRESTORM_VORTEX = SoundEvent.createVariableRangeEvent(FIRESTORM_VORTEX_ID);
    public static final SoundEvent DEAD_EARTH_WIND = SoundEvent.createVariableRangeEvent(DEAD_EARTH_WIND_ID);
    public static final SoundEvent DEAD_EARTH_ICE_CRACK = SoundEvent.createVariableRangeEvent(DEAD_EARTH_ICE_CRACK_ID);
    public static final SoundEvent DEAD_EARTH_SEISMIC = SoundEvent.createVariableRangeEvent(DEAD_EARTH_SEISMIC_ID);
    public static final SoundEvent CRUSTACEAN_STEP = SoundEvent.createVariableRangeEvent(CRUSTACEAN_STEP_ID);
    public static final SoundEvent CRUSTACEAN_CREAK = SoundEvent.createVariableRangeEvent(CRUSTACEAN_CREAK_ID);
    public static final SoundEvent CRUSTACEAN_STEAM = SoundEvent.createVariableRangeEvent(CRUSTACEAN_STEAM_ID);
    public static final SoundEvent CRUSTACEAN_WARN = SoundEvent.createVariableRangeEvent(CRUSTACEAN_WARN_ID);
    public static final SoundEvent STALKER_CLICK = SoundEvent.createVariableRangeEvent(STALKER_CLICK_ID);
    public static final SoundEvent STALKER_GROWL = SoundEvent.createVariableRangeEvent(STALKER_GROWL_ID);
    public static final SoundEvent STALKER_POUNCE = SoundEvent.createVariableRangeEvent(STALKER_POUNCE_ID);
    public static final SoundEvent STALKER_STEP = SoundEvent.createVariableRangeEvent(STALKER_STEP_ID);
    public static final SoundEvent TICK_CHITTER = SoundEvent.createVariableRangeEvent(TICK_CHITTER_ID);
    public static final SoundEvent TICK_WAKE = SoundEvent.createVariableRangeEvent(TICK_WAKE_ID);
    public static final SoundEvent TICK_LATCH = SoundEvent.createVariableRangeEvent(TICK_LATCH_ID);
    public static final SoundEvent FROST_BREATH = SoundEvent.createVariableRangeEvent(FROST_BREATH_ID);
    public static final SoundEvent THERMIC_SLICE = SoundEvent.createVariableRangeEvent(THERMIC_SLICE_ID);
    public static final SoundEvent TECTONIC_SLAM = SoundEvent.createVariableRangeEvent(TECTONIC_SLAM_ID);
    public static final SoundEvent RIFT_PULSE = SoundEvent.createVariableRangeEvent(RIFT_PULSE_ID);
    public static final SoundEvent KINETIC_THRUST = SoundEvent.createVariableRangeEvent(KINETIC_THRUST_ID);
    public static final SoundEvent INDUCTION_HUM = SoundEvent.createVariableRangeEvent(INDUCTION_HUM_ID);
    public static final SoundEvent HATCH_SEAL = SoundEvent.createVariableRangeEvent(HATCH_SEAL_ID);
    public static final SoundEvent MUSIC_VOID_ELEGY = SoundEvent.createVariableRangeEvent(MUSIC_VOID_ELEGY_ID);
    public static final SoundEvent MUSIC_MAGNETIC_DRIFT = SoundEvent.createVariableRangeEvent(MUSIC_MAGNETIC_DRIFT_ID);
    public static final SoundEvent MENU_AMBIENT = SoundEvent.createVariableRangeEvent(MENU_AMBIENT_ID);
    public static final SoundEvent LANTERN_CRACKLE = SoundEvent.createVariableRangeEvent(LANTERN_CRACKLE_ID);
    public static final SoundEvent HEAVY_BOOT_IMPACT = SoundEvent.createVariableRangeEvent(HEAVY_BOOT_IMPACT_ID);
    public static final SoundEvent SEISMIC_HUNTER_CLICK = SoundEvent.createVariableRangeEvent(SEISMIC_HUNTER_CLICK_ID);
    public static final SoundEvent CRUSTACEAN_HISS = SoundEvent.createVariableRangeEvent(CRUSTACEAN_HISS_ID);
    public static final SoundEvent COMPASS_PULSE = SoundEvent.createVariableRangeEvent(COMPASS_PULSE_ID);
    public static final SoundEvent SULFUR_FISSURE = SoundEvent.createVariableRangeEvent(SULFUR_FISSURE_ID);
    public static final SoundEvent CRYO_CRYSTAL_SHIMMER = SoundEvent.createVariableRangeEvent(CRYO_CRYSTAL_SHIMMER_ID);
    public static final SoundEvent BASALT_BACK_STEP = SoundEvent.createVariableRangeEvent(BASALT_BACK_STEP_ID);
    public static final SoundEvent BASALT_BACK_CRUNCH = SoundEvent.createVariableRangeEvent(BASALT_BACK_CRUNCH_ID);

    private SecretFireSounds() {
    }

    /**
     * Applies natural pitch randomization in the {@code 0.90f .. 1.08f} band relative to {@code basePitch},
     * using non-repeating bucket selection so consecutive plays never produce identical tones.
     */
    public static float varyPitch(RandomSource rng, float basePitch) {
        int prev = LAST_PITCH_BUCKET.get();
        int bucket = rng != null ? rng.nextInt(VARIATION_BUCKETS - 1) : ThreadLocalRandom.current().nextInt(VARIATION_BUCKETS - 1);
        if (prev >= 0 && bucket >= prev) {
            bucket++;
        }
        LAST_PITCH_BUCKET.set(bucket);
        float jitter = rng != null ? rng.nextFloat() : ThreadLocalRandom.current().nextFloat();
        float frac = (bucket + jitter) / (float) VARIATION_BUCKETS;
        float mult = Mth.lerp(frac, 0.90f, 1.08f);
        return Mth.clamp(basePitch * mult, 0.50f, 1.85f);
    }

    public static float varyPitch(float basePitch) {
        return varyPitch(null, basePitch);
    }

    /**
     * Applies natural volume randomization of {@code ±12%} ({@code 0.88f .. 1.12f}) relative to {@code baseVolume},
     * using non-repeating bucket selection to avoid robotic repetition.
     */
    public static float varyVolume(RandomSource rng, float baseVolume) {
        int prev = LAST_VOLUME_BUCKET.get();
        int bucket = rng != null ? rng.nextInt(VARIATION_BUCKETS - 1) : ThreadLocalRandom.current().nextInt(VARIATION_BUCKETS - 1);
        if (prev >= 0 && bucket >= prev) {
            bucket++;
        }
        LAST_VOLUME_BUCKET.set(bucket);
        float jitter = rng != null ? rng.nextFloat() : ThreadLocalRandom.current().nextFloat();
        float frac = (bucket + jitter) / (float) VARIATION_BUCKETS;
        float mult = Mth.lerp(frac, 0.88f, 1.12f);
        return Math.max(0.01f, baseVolume * mult);
    }

    public static float varyVolume(float baseVolume) {
        return varyVolume(null, baseVolume);
    }

    public static void register() {
        Registry.register(BuiltInRegistries.SOUND_EVENT, COSMIC_HUM_ID, COSMIC_HUM);
        Registry.register(BuiltInRegistries.SOUND_EVENT, COSMIC_SWELL_ID, COSMIC_SWELL);
        Registry.register(BuiltInRegistries.SOUND_EVENT, EMBER_WHISPER_ID, EMBER_WHISPER);
        Registry.register(BuiltInRegistries.SOUND_EVENT, METEOR_IMPACT_ID, METEOR_IMPACT);
        Registry.register(BuiltInRegistries.SOUND_EVENT, SANCTUARY_PULSE_ID, SANCTUARY_PULSE);
        Registry.register(BuiltInRegistries.SOUND_EVENT, BOSS_STEP_ID, BOSS_STEP);
        Registry.register(BuiltInRegistries.SOUND_EVENT, BOSS_CLEAVE_ID, BOSS_CLEAVE);
        Registry.register(BuiltInRegistries.SOUND_EVENT, BOSS_SHIELD_BREAK_ID, BOSS_SHIELD_BREAK);
        Registry.register(BuiltInRegistries.SOUND_EVENT, BOSS_WHIP_ID, BOSS_WHIP);
        Registry.register(BuiltInRegistries.SOUND_EVENT, BOSS_SLAM_ID, BOSS_SLAM);
        Registry.register(BuiltInRegistries.SOUND_EVENT, BOSS_HURT_ID, BOSS_HURT);
        Registry.register(BuiltInRegistries.SOUND_EVENT, BOSS_DEATH_ID, BOSS_DEATH);
        Registry.register(BuiltInRegistries.SOUND_EVENT, FIRESTORM_VORTEX_ID, FIRESTORM_VORTEX);
        Registry.register(BuiltInRegistries.SOUND_EVENT, DEAD_EARTH_WIND_ID, DEAD_EARTH_WIND);
        Registry.register(BuiltInRegistries.SOUND_EVENT, DEAD_EARTH_ICE_CRACK_ID, DEAD_EARTH_ICE_CRACK);
        Registry.register(BuiltInRegistries.SOUND_EVENT, DEAD_EARTH_SEISMIC_ID, DEAD_EARTH_SEISMIC);
        Registry.register(BuiltInRegistries.SOUND_EVENT, CRUSTACEAN_STEP_ID, CRUSTACEAN_STEP);
        Registry.register(BuiltInRegistries.SOUND_EVENT, CRUSTACEAN_CREAK_ID, CRUSTACEAN_CREAK);
        Registry.register(BuiltInRegistries.SOUND_EVENT, CRUSTACEAN_STEAM_ID, CRUSTACEAN_STEAM);
        Registry.register(BuiltInRegistries.SOUND_EVENT, CRUSTACEAN_WARN_ID, CRUSTACEAN_WARN);
        Registry.register(BuiltInRegistries.SOUND_EVENT, STALKER_CLICK_ID, STALKER_CLICK);
        Registry.register(BuiltInRegistries.SOUND_EVENT, STALKER_GROWL_ID, STALKER_GROWL);
        Registry.register(BuiltInRegistries.SOUND_EVENT, STALKER_POUNCE_ID, STALKER_POUNCE);
        Registry.register(BuiltInRegistries.SOUND_EVENT, STALKER_STEP_ID, STALKER_STEP);
        Registry.register(BuiltInRegistries.SOUND_EVENT, TICK_CHITTER_ID, TICK_CHITTER);
        Registry.register(BuiltInRegistries.SOUND_EVENT, TICK_WAKE_ID, TICK_WAKE);
        Registry.register(BuiltInRegistries.SOUND_EVENT, TICK_LATCH_ID, TICK_LATCH);
        Registry.register(BuiltInRegistries.SOUND_EVENT, FROST_BREATH_ID, FROST_BREATH);
        Registry.register(BuiltInRegistries.SOUND_EVENT, THERMIC_SLICE_ID, THERMIC_SLICE);
        Registry.register(BuiltInRegistries.SOUND_EVENT, TECTONIC_SLAM_ID, TECTONIC_SLAM);
        Registry.register(BuiltInRegistries.SOUND_EVENT, RIFT_PULSE_ID, RIFT_PULSE);
        Registry.register(BuiltInRegistries.SOUND_EVENT, KINETIC_THRUST_ID, KINETIC_THRUST);
        Registry.register(BuiltInRegistries.SOUND_EVENT, INDUCTION_HUM_ID, INDUCTION_HUM);
        Registry.register(BuiltInRegistries.SOUND_EVENT, HATCH_SEAL_ID, HATCH_SEAL);
        Registry.register(BuiltInRegistries.SOUND_EVENT, MUSIC_VOID_ELEGY_ID, MUSIC_VOID_ELEGY);
        Registry.register(BuiltInRegistries.SOUND_EVENT, MUSIC_MAGNETIC_DRIFT_ID, MUSIC_MAGNETIC_DRIFT);
        Registry.register(BuiltInRegistries.SOUND_EVENT, MENU_AMBIENT_ID, MENU_AMBIENT);
        Registry.register(BuiltInRegistries.SOUND_EVENT, LANTERN_CRACKLE_ID, LANTERN_CRACKLE);
        Registry.register(BuiltInRegistries.SOUND_EVENT, HEAVY_BOOT_IMPACT_ID, HEAVY_BOOT_IMPACT);
        Registry.register(BuiltInRegistries.SOUND_EVENT, SEISMIC_HUNTER_CLICK_ID, SEISMIC_HUNTER_CLICK);
        Registry.register(BuiltInRegistries.SOUND_EVENT, CRUSTACEAN_HISS_ID, CRUSTACEAN_HISS);
        Registry.register(BuiltInRegistries.SOUND_EVENT, COMPASS_PULSE_ID, COMPASS_PULSE);
        Registry.register(BuiltInRegistries.SOUND_EVENT, SULFUR_FISSURE_ID, SULFUR_FISSURE);
        Registry.register(BuiltInRegistries.SOUND_EVENT, CRYO_CRYSTAL_SHIMMER_ID, CRYO_CRYSTAL_SHIMMER);
        Registry.register(BuiltInRegistries.SOUND_EVENT, BASALT_BACK_STEP_ID, BASALT_BACK_STEP);
        Registry.register(BuiltInRegistries.SOUND_EVENT, BASALT_BACK_CRUNCH_ID, BASALT_BACK_CRUNCH);
    }
}
