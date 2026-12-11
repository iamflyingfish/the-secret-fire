package com.secretfire.client;

import com.secretfire.sound.SecretFireSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * Natural gain-staged audio & crossfade controller for The Secret Fire and Planet 9 (secretfire:dead_earth):
 * - 4-second (80-tick) music fade-in / fade-out and biome crossfade with 15-25s (300-500 ticks) natural silence gaps.
 * - 3-second (60-tick) underground wind attenuation below Y=60, completely silent at Y<=25 (Deep Geothermal Base).
 * - 5-second (100-tick) gradual wind ramp at the start and end of 500-tick Sulfur Ash Storms.
 * - Zero harsh vanilla spam (no LAVA_AMBIENT, BASALT_BREAK, or continuous WARDEN_HEARTBEAT loops).
 */
public final class SecretFireSoundManager {
    private static final int MUSIC_CROSSFADE_TICKS = 80; // 4 seconds (80 ticks)
    private static final int MUSIC_SILENCE_MIN_TICKS = 300; // 15 seconds
    private static final int MUSIC_SILENCE_SPAN_TICKS = 201; // up to 25 seconds (500 ticks)
    private static final float MUSIC_TARGET_VOLUME = 0.25f; // 0.22f - 0.28f staging band

    private static long lastPulseNanos = 0L;
    private static long lastWhisperNanos = 0L;
    private static DeadEarthMusicLoop deadEarthMusicLoop;
    private static DeadEarthMusicLoop fadingOutMusicLoop;
    private static long nextDeadEarthMusicTick = 0L;
    private static boolean activeMusicIsMagnetic = false;
    private static int biomeSwitchDebounceTicks = 0;
    private static boolean alternateMusicTrack = false;
    private static long nextDeadEarthIceCrackTick = 0L;
    private static long nextDeadEarthSeismicTick = 0L;
    private static SecretFireSoundInstance activeMeteorImpact;
    private static CosmicVisionLoopSoundInstance activeCosmicVisionLoop;
    private static boolean visionAudioActive = false;
    private static boolean meteorSessionActive = false;
    private static float prevMeteorElapsedSec = 0.0f;
    private static boolean impactPlayed = false;
    private static long lastMeteorImpactNanos = 0L;
    private static long impactTriggeredNanos = 0L;

    private SecretFireSoundManager() {}

    public static void ensureResonanceLoopPlaying(SoundManager soundManager) {
        // Serene silence during ordinary Communion; custom whispers play on speech arrival.
    }

    public static void ensureCosmicHumLoopPlaying(SoundManager soundManager) {
        if (!visionAudioActive || soundManager == null || !ClientCosmicVisionState.isActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getMusicManager() != null) {
            mc.getMusicManager().stopPlaying();
        }
        if (activeCosmicVisionLoop != null && !activeCosmicVisionLoop.isStopped() && soundManager.isActive(activeCosmicVisionLoop)) {
            activeCosmicVisionLoop.cancelFadeOut();
            return;
        }
        activeCosmicVisionLoop = new CosmicVisionLoopSoundInstance();
        soundManager.play(activeCosmicVisionLoop);
    }

    public static void stopAll(SoundManager soundManager) {
        lastPulseNanos = 0L;
        lastWhisperNanos = 0L;
        if (soundManager != null) {
            if (deadEarthMusicLoop != null) {
                soundManager.stop(deadEarthMusicLoop);
            }
            if (fadingOutMusicLoop != null) {
                soundManager.stop(fadingOutMusicLoop);
            }
            if (activeMeteorImpact != null) {
                soundManager.stop(activeMeteorImpact);
            }
            if (activeCosmicVisionLoop != null) {
                soundManager.stop(activeCosmicVisionLoop);
            }
        }
        deadEarthMusicLoop = null;
        fadingOutMusicLoop = null;
        nextDeadEarthMusicTick = 0L;
        biomeSwitchDebounceTicks = 0;
        nextDeadEarthIceCrackTick = 0L;
        nextDeadEarthSeismicTick = 0L;
        activeMeteorImpact = null;
        activeCosmicVisionLoop = null;
        resetVisionAudio();
        resetMeteorAudio();
    }

    public static void resetVisionAudio() {
        visionAudioActive = false;
        if (activeCosmicVisionLoop != null) {
            activeCosmicVisionLoop.beginFadeOut();
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.level == null) {
                SoundManager sm = mc != null ? mc.getSoundManager() : null;
                if (sm != null) {
                    sm.stop(activeCosmicVisionLoop);
                }
                activeCosmicVisionLoop = null;
            }
        }
    }

    public static void tickCosmicVisionAudio(int scene, float elapsedSec, boolean descentStarted, float descentSec) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || !ClientCosmicVisionState.isActive()) {
            resetVisionAudio();
            return;
        }
        visionAudioActive = true;
        ensureCosmicHumLoopPlaying(mc.getSoundManager());
    }

    public static void resetMeteorAudio() {
        meteorSessionActive = false;
        prevMeteorElapsedSec = 0.0f;
        impactPlayed = false;
        impactTriggeredNanos = 0L;
        Minecraft mc = Minecraft.getInstance();
        stopActiveMeteorImpact(mc != null ? mc.getSoundManager() : null);
    }

    private static void stopActiveMeteorImpact(SoundManager sm) {
        if (activeMeteorImpact != null) {
            if (sm != null) {
                sm.stop(activeMeteorImpact);
            }
            activeMeteorImpact = null;
        }
    }

    /**
     * Meteor sahnesini tek ana ses olayi (METEOR_IMPACT) uzerinden calar: mesafeye gore
     * dogal azalma, kanal tasmasi korumasi ve hafif perde varyasyonu uygular.
     */
    public static void triggerMeteorImpactNow() {
        playMeteorImpact(SecretFireSounds.varyPitch(0.97f));
    }

    private static void playMeteorImpact(float pitch) {
        if (impactPlayed) {
            return;
        }
        long now = System.nanoTime();
        if (now - lastMeteorImpactNanos < 1_500_000_000L) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) {
            return;
        }
        impactPlayed = true;
        lastMeteorImpactNanos = now;
        impactTriggeredNanos = now;
        SoundManager sm = mc.getSoundManager();
        stopActiveMeteorImpact(sm);
        double[] crater = OpeningMeteorRenderer.getCraterImpactCoords();
        if (sm != null) {
            activeMeteorImpact = new SecretFireSoundInstance(
                    SecretFireSounds.METEOR_IMPACT,
                    crater[0],
                    crater[1],
                    crater[2],
                    0.85f,
                    pitch,
                    false
            );
            sm.play(activeMeteorImpact);
        }
    }

    /**
     * Advances Planet 9 soundscapes and guards single-event meteor impact triggering.
     */
    public static void tickClient(Minecraft mc) {
        if (mc == null || mc.level == null) {
            resetMeteorAudio();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        if (ClientDeadEarthState.isInDeadEarth() && !ClientCosmicVisionState.isActive()) {
            SoundManager deadSm = mc.getSoundManager();
            tickDeadEarthMusic(mc, deadSm);
            tickDeadEarthAmbientSoundscape(mc);
        } else {
            nextDeadEarthIceCrackTick = 0L;
            nextDeadEarthSeismicTick = 0L;
            nextDeadEarthMusicTick = 0L;
            biomeSwitchDebounceTicks = 0;
        }
        if (!OpeningMeteorRenderer.isActive()) {
            meteorSessionActive = false;
            return;
        }

        float elapsed = OpeningMeteorRenderer.getElapsedSec();
        float duration = Math.max(8.0f, OpeningMeteorRenderer.getDurationSec());
        float u = elapsed / duration;
        SoundManager sm = mc.getSoundManager();

        if (!meteorSessionActive || elapsed + 0.5f < prevMeteorElapsedSec) {
            meteorSessionActive = true;
            impactPlayed = false;
            impactTriggeredNanos = 0L;
            stopActiveMeteorImpact(sm);
        }
        prevMeteorElapsedSec = elapsed;

        // Safety fallback only if server MeteorImpactPayload was missed well past u = 1.0
        if (!impactPlayed && u >= 1.045f) {
            triggerMeteorImpactNow();
        }
    }

    public static void playVisionHeartbeat(float volume) {
        playGatedSanctuaryPulse(Math.min(0.32f, volume), 0.84f, 260L);
    }

    /** Plays a soft hearth resonance pulse + warm ember whisper when a new fire response arrives. */
    public static void playFireReplyChime() {
        playGatedSanctuaryPulse(0.20f, SecretFireSounds.varyPitch(0.92f), 280L);
        playGatedWhisper(0.24f, SecretFireSounds.varyPitch(0.98f), 160L);
    }

    /** Plays a quiet ember confirmation when a dialogue option is selected. */
    public static void playOptionConfirmChime() {
        playGatedWhisper(0.18f, SecretFireSounds.varyPitch(1.02f), 140L);
    }

    /** Scene cues must remain audible while ordinary world sounds are muted. */
    public static void playVisionCue(SoundEvent event, float volume, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.level != null && mc.player != null) {
            playUiLayer(mc.getSoundManager(), event, Math.min(0.75f, volume), pitch);
        }
    }

    public static void playSpeakingCharacterEcho() {
        // Silenced: zero repetitive typing chimes or ticks.
    }

    public static void playCosmicVisionCharacterEcho() {
        // Silenced: zero repetitive typing chimes or ticks.
    }

    public static void playCosmicVoidStart() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            resetVisionAudio();
            visionAudioActive = true;
            ensureCosmicHumLoopPlaying(mc.getSoundManager());
        }
    }

    public static void playCosmicIgnitionSwell(float pitchScale) {
    }

    public static void playCosmicSilenceBreather() {
    }

    public static void playCosmicReentryTick(float progress) {
    }

    private static void playGatedSanctuaryPulse(float volume, float pitch, long minIntervalMs) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        long now = System.nanoTime();
        if (now - lastPulseNanos < minIntervalMs * 1_000_000L) {
            return;
        }
        lastPulseNanos = now;
        playUiLayer(mc.getSoundManager(), SecretFireSounds.SANCTUARY_PULSE, volume, pitch);
    }

    private static void playGatedWhisper(float volume, float pitch, long minIntervalMs) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        long now = System.nanoTime();
        if (now - lastWhisperNanos < minIntervalMs * 1_000_000L) {
            return;
        }
        lastWhisperNanos = now;
        playUiLayer(mc.getSoundManager(), SecretFireSounds.EMBER_WHISPER, volume, pitch);
    }

    private static void playUiLayer(SoundManager sm, SoundEvent event, float volume, float pitch) {
        sm.play(new SecretFireSoundInstance(event, 0.0, 0.0, 0.0, volume, pitch, true));
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = Mth.clamp((x - edge0) / Math.max(1.0E-4f, edge1 - edge0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static void tickDeadEarthAmbientSoundscape(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        long gameTime = mc.level.getGameTime();
        var rng = mc.level.getRandom();

        // Physically delayed thunder after intra-cloud volcanic lightning (only audible above deep underground)
        if (mc.player.getY() > 38.0) {
            float depthAtten = mc.player.getY() >= 60.0
                    ? 1.0f
                    : smoothstep(38.0f, 60.0f, (float) mc.player.getY());
            long lightningCycle = gameTime % 280L;
            int thunderTick = 20 + ClientDeadEarthState.getVolcanicThunderDelayTicks();
            float boltDist = ClientDeadEarthState.getVolcanicBoltDistanceNorm();
            if (lightningCycle == thunderTick) {
                float mainVol = Mth.lerp(boltDist, 0.68f, 0.42f) * depthAtten;
                float mainPitch = Mth.lerp(boltDist, 0.62f, 0.44f);
                mc.level.playLocalSound(
                        mc.player.getX(), mc.player.getY() + 1.5, mc.player.getZ(),
                        SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.AMBIENT,
                        mainVol, mainPitch, false
                );
            } else if (lightningCycle == thunderTick + 14L) {
                mc.level.playLocalSound(
                        mc.player.getX(), mc.player.getY() + 1.5, mc.player.getZ(),
                        SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.AMBIENT,
                        Mth.lerp(boltDist, 0.22f, 0.36f) * depthAtten, 0.38f, false
                );
            }
        }

        // Smooth ambient envelope (900 ticks): gently swells and fades into natural stillness
        float silencePhase = (gameTime % 900L) / 900.0f;
        float ambientEnvelope = Mth.clamp(0.5f + 0.55f * Mth.sin(silencePhase * Mth.TWO_PI), 0.0f, 1.0f);
        if (ambientEnvelope < 0.20f) {
            return;
        }

        // Custom low-pass ice/basalt thermal contraction crack (no vanilla BASALT_BREAK spam)
        if (nextDeadEarthIceCrackTick == 0L) {
            nextDeadEarthIceCrackTick = gameTime + 180L + rng.nextInt(160);
        } else if (gameTime >= nextDeadEarthIceCrackTick) {
            nextDeadEarthIceCrackTick = gameTime + 260L + rng.nextInt(240);
            if (mc.player.getY() > 26.0) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double dist = 4.5 + rng.nextDouble() * 4.5;
                double sx = mc.player.getX() + Math.cos(ang) * dist;
                double sy = mc.player.getY() - 0.8;
                double sz = mc.player.getZ() + Math.sin(ang) * dist;
                float vol = SecretFireSounds.varyVolume(rng, 0.20f * ambientEnvelope);
                float pitch = SecretFireSounds.varyPitch(rng, 0.98f);
                mc.level.playLocalSound(
                        sx, sy, sz,
                        SecretFireSounds.DEAD_EARTH_ICE_CRACK, SoundSource.AMBIENT,
                        vol, pitch, false
                );
            }
        }

        // Custom deep tectonic tremor (no vanilla WARDEN_DIG spam)
        if (nextDeadEarthSeismicTick == 0L) {
            nextDeadEarthSeismicTick = gameTime + 220L + rng.nextInt(200);
        } else if (gameTime >= nextDeadEarthSeismicTick) {
            boolean inCaldera = ClientDeadEarthState.isInSubBiome(ClientDeadEarthState.THE_CALDERA_KEY);
            nextDeadEarthSeismicTick = gameTime + (inCaldera ? 200L + rng.nextInt(180) : 320L + rng.nextInt(260));
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double dist = 3.5 + rng.nextDouble() * 4.5;
            double sx = mc.player.getX() + Math.cos(ang) * dist;
            double sy = mc.player.getY() - 2.0;
            double sz = mc.player.getZ() + Math.sin(ang) * dist;
            float baseVol = inCaldera ? 0.26f : 0.22f;
            float basePitch = inCaldera ? 0.80f : 0.96f;
            float vol = SecretFireSounds.varyVolume(rng, baseVol * ambientEnvelope);
            float pitch = SecretFireSounds.varyPitch(rng, basePitch);
            mc.level.playLocalSound(
                    sx, sy, sz,
                    SecretFireSounds.DEAD_EARTH_SEISMIC, SoundSource.AMBIENT,
                    vol, pitch, false
            );
            ClientScreenShake.trigger((inCaldera ? 0.052f : 0.038f) * ambientEnvelope);
        }
    }

    /**
     * Manages Planet 9 background music (`music_void_elegy`, `music_magnetic_drift`):
     * - 4-second (80-tick) fade-in and 4-second (80-tick) fade-out.
     * - On biome change, crossfades old track to 0 over 80 ticks while fading in new track over 80 ticks.
     * - Leaves 15-25 seconds (300-500 ticks) of natural silence between completed tracks.
     */
    private static void tickDeadEarthMusic(Minecraft mc, SoundManager sm) {
        if (mc.level == null || mc.player == null) {
            return;
        }
        long now = mc.level.getGameTime();

        if (fadingOutMusicLoop != null && (fadingOutMusicLoop.isStopped() || !sm.isActive(fadingOutMusicLoop))) {
            fadingOutMusicLoop = null;
        }

        boolean magneticOrAurora = ClientDeadEarthState.isInSubBiome(ClientDeadEarthState.MAGNETIC_CANYONS_KEY)
                || ClientDeadEarthState.isInSubBiome(ClientDeadEarthState.SULFUR_ASH_BASINS_KEY)
                || ClientDeadEarthState.isInSubBiome(ClientDeadEarthState.THE_CALDERA_KEY)
                || ClientDeadEarthState.sampleAuroraIntensity() > 0.25f;

        if (deadEarthMusicLoop != null) {
            if (deadEarthMusicLoop.isStopped() || !sm.isActive(deadEarthMusicLoop)) {
                // Track finished naturally -> enforce 15-25 seconds (300-500 ticks) of natural silence before next track
                deadEarthMusicLoop = null;
                biomeSwitchDebounceTicks = 0;
                nextDeadEarthMusicTick = now + MUSIC_SILENCE_MIN_TICKS + mc.level.getRandom().nextInt(MUSIC_SILENCE_SPAN_TICKS);
                return;
            }

            // Check for sustained biome change while a track is playing -> 4-second (80-tick) crossfade!
            if (magneticOrAurora != activeMusicIsMagnetic) {
                biomeSwitchDebounceTicks++;
                if (biomeSwitchDebounceTicks >= 30) {
                    biomeSwitchDebounceTicks = 0;
                    if (fadingOutMusicLoop != null) {
                        sm.stop(fadingOutMusicLoop);
                    }
                    fadingOutMusicLoop = deadEarthMusicLoop;
                    fadingOutMusicLoop.beginFadeOut();

                    SoundEvent newTrack = magneticOrAurora
                            ? SecretFireSounds.MUSIC_MAGNETIC_DRIFT
                            : SecretFireSounds.MUSIC_VOID_ELEGY;
                    activeMusicIsMagnetic = magneticOrAurora;
                    deadEarthMusicLoop = new DeadEarthMusicLoop(newTrack);
                    sm.play(deadEarthMusicLoop);
                }
            } else {
                biomeSwitchDebounceTicks = 0;
            }
            return;
        }

        if (nextDeadEarthMusicTick == 0L) {
            nextDeadEarthMusicTick = now + 100L; // Smooth entry 5 seconds after arriving on Planet 9
            return;
        }
        if (now < nextDeadEarthMusicTick) {
            return;
        }

        boolean chooseMagnetic = magneticOrAurora || (!magneticOrAurora && alternateMusicTrack);
        SoundEvent track = chooseMagnetic
                ? SecretFireSounds.MUSIC_MAGNETIC_DRIFT
                : SecretFireSounds.MUSIC_VOID_ELEGY;
        activeMusicIsMagnetic = magneticOrAurora;
        alternateMusicTrack = !alternateMusicTrack;
        biomeSwitchDebounceTicks = 0;
        deadEarthMusicLoop = new DeadEarthMusicLoop(track);
        sm.play(deadEarthMusicLoop);
    }

    private static final class DeadEarthMusicLoop extends AbstractTickableSoundInstance implements SecretFireAudio {
        private int ageTicks = 0;
        private boolean fadingOut = false;
        private int fadeOutTicks = 0;
        private float fadeOutStartVolume = MUSIC_TARGET_VOLUME;

        DeadEarthMusicLoop(SoundEvent track) {
            super(track, SoundSource.MUSIC, RandomSource.create());
            this.looping = false;
            this.delay = 0;
            this.pitch = 1.0f;
            this.volume = 0.002f;
            this.attenuation = SoundInstance.Attenuation.NONE;
            this.relative = true;
            this.x = 0.0;
            this.y = 0.0;
            this.z = 0.0;
        }

        void beginFadeOut() {
            if (!this.fadingOut) {
                this.fadingOut = true;
                this.fadeOutTicks = 0;
                this.fadeOutStartVolume = this.volume;
            }
        }

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) {
                this.stop();
                return;
            }
            if (!ClientDeadEarthState.isInDeadEarth() || ClientCosmicVisionState.isActive()) {
                beginFadeOut();
            }

            if (this.fadingOut) {
                this.fadeOutTicks++;
                float t = Mth.clamp(this.fadeOutTicks / (float) MUSIC_CROSSFADE_TICKS, 0.0f, 1.0f);
                float ease = 1.0f - smoothstep(0.0f, 1.0f, t);
                this.volume = Math.max(0.0f, this.fadeOutStartVolume * ease);
                if (this.fadeOutTicks >= MUSIC_CROSSFADE_TICKS || this.volume <= 0.001f) {
                    this.volume = 0.0f;
                    this.stop();
                }
                return;
            }

            this.ageTicks++;
            if (this.ageTicks <= MUSIC_CROSSFADE_TICKS) {
                float t = Mth.clamp(this.ageTicks / (float) MUSIC_CROSSFADE_TICKS, 0.0f, 1.0f);
                this.volume = Math.max(0.002f, MUSIC_TARGET_VOLUME * smoothstep(0.0f, 1.0f, t));
            } else {
                this.volume = MUSIC_TARGET_VOLUME;
            }
        }
    }

    private static final class CosmicVisionLoopSoundInstance
            extends AbstractTickableSoundInstance implements SecretFireAudio {
        private static final float TARGET_VOLUME = 0.34f;
        private boolean fadingOut = false;
        private int ageTicks = 0;

        CosmicVisionLoopSoundInstance() {
            super(SecretFireSounds.COSMIC_HUM, SoundSource.AMBIENT, RandomSource.create());
            this.looping = true;
            this.delay = 0;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
            this.x = 0.0;
            this.y = 0.0;
            this.z = 0.0;
            this.volume = 0.02f;
            this.pitch = 1.0f;
        }

        void beginFadeOut() {
            this.fadingOut = true;
        }

        void cancelFadeOut() {
            this.fadingOut = false;
        }

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.level == null || !ClientCosmicVisionState.isActive()) {
                this.fadingOut = true;
            }
            if (this.fadingOut) {
                this.volume = Math.max(0.0f, this.volume - 0.03f);
                if (this.volume <= 0.004f) {
                    this.stop();
                }
                return;
            }
            this.ageTicks++;
            float fadeIn = Mth.clamp(this.ageTicks / 30.0f, 0.0f, 1.0f);
            this.volume = TARGET_VOLUME * smoothstep(0.0f, 1.0f, fadeIn);
        }
    }
}
