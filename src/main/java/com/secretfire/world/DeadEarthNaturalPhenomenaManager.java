package com.secretfire.world;

import com.secretfire.block.SecretFireBlocks;
import com.secretfire.entity.EmberKnightBossEntity;
import com.secretfire.network.BossShockwavePayload;
import com.secretfire.network.CosmicAuroraPayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Physically consistent natural phenomena for Planet 9 (secretfire:dead_earth):
 * - Magnetosphere cosmic auroras and sulfur-ash storms.
 * - Pressurized volcanic gas geysers (fumaroles): continuous thin steam seepage followed by a
 *   deterministic pressure cycle (underground boiling/hissing buildup -> high-pressure gas/ash column ->
 *   close-range thermal blast wave vs distant tremor/wind + persistent soot/molten rock traces).
 */
public final class DeadEarthNaturalPhenomenaManager {

    private static final double HEARTH_SAFE_RADIUS = 30.0;
    public static final long STORM_CYCLE_MIN_TICKS = 4200L;
    public static final long STORM_CYCLE_MAX_TICKS = 4800L;
    public static final long STORM_EPOCH_TICKS = 4500L;
    public static final long STORM_DURATION_TICKS = 500L;
    private static final int MAX_CACHED_VENTS = 14;
    private static final int VENT_SCAN_INTERVAL = 45;

    private static long nextAuroraTick = -1L;
    private static long auroraStartTick = -1L;
    private static long auroraEndTick = -1L;
    private static float auroraSpectralPhase = 0.0f;
    private static boolean auroraWasActive = false;
    private static final List<FumaroleVent> CACHED_VENTS = new ArrayList<>();
    private static final ArrayList<ServerPlayer> PLAYER_SCRATCH = new ArrayList<>(16);
    private static final FastSplitMix64 TICK_RNG = new FastSplitMix64();
    private static final BlockPos.MutableBlockPos STORM_CURSOR = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos STORM_ABOVE_CURSOR = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos VENT_CURSOR = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos VENT_ABOVE_CURSOR = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos VENT_RIM_CURSOR = new BlockPos.MutableBlockPos();
    private static long lastVentScanTick = -100L;
    private static long lastSulfurFissureSoundTick = -200L;
    private static long lastCalderaRumbleTick = -200L;

    private static final class FastSplitMix64 {
        private long state;

        void seed(long seed) {
            this.state = seed == 0L ? 0x9E3779B97F4A7C15L : seed;
        }

        long nextLong() {
            long z = (state += 0x9E3779B97F4A7C15L);
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        int nextInt(int bound) {
            if (bound <= 1) {
                return 0;
            }
            return (int) (Math.floorMod(nextLong(), (long) bound));
        }

        boolean nextBoolean() {
            return (nextLong() & 1L) != 0L;
        }

        float nextFloat() {
            return ((nextLong() >>> 40) * 0x1.0p-24f);
        }

        double nextDouble() {
            return ((nextLong() >>> 11) * 0x1.0p-53);
        }
    }

    private static void snapshotPlayers(List<ServerPlayer> raw) {
        PLAYER_SCRATCH.clear();
        for (int i = 0; i < raw.size(); i++) {
            PLAYER_SCRATCH.add(raw.get(i));
        }
    }

    private static boolean isWithin24mViewingCone(double wx, double wy, double wz) {
        for (int i = 0; i < PLAYER_SCRATCH.size(); i++) {
            ServerPlayer sp = PLAYER_SCRATCH.get(i);
            if (!sp.isAlive() || sp.isSpectator()) {
                continue;
            }
            double dx = wx - sp.getX();
            double dy = wy - sp.getY();
            double dz = wz - sp.getZ();
            double dSq = dx * dx + dy * dy + dz * dz;
            if (dSq > 24.0 * 24.0) {
                continue;
            }
            if (dSq <= 16.0) {
                return true;
            }
            float yawRad = -sp.getYRot() * Mth.DEG_TO_RAD;
            double fwdX = Math.sin(yawRad);
            double fwdZ = Math.cos(yawRad);
            if (dx * fwdX + dz * fwdZ >= -1.0) {
                return true;
            }
        }
        return false;
    }

    private static final class FumaroleVent {
        final BlockPos pos;
        final int cycleLength;
        final int phaseOffset;
        boolean eruptionFiredThisCycle = false;

        FumaroleVent(BlockPos pos, long seed) {
            this.pos = pos.immutable();
            long s = seed ^ (pos.asLong() * 0x9E3779B97F4A7C15L);
            s = (s ^ (s >>> 30)) * 0xBF58476D1CE4E5B9L;
            s = (s ^ (s >>> 27)) * 0x94D049BB133111EBL;
            s ^= (s >>> 31);
            this.cycleLength = 340 + (int) Math.floorMod(s, 180L); // 17..26s physical pressure cycle
            s = (s + 0x9E3779B97F4A7C15L);
            s = (s ^ (s >>> 30)) * 0xBF58476D1CE4E5B9L;
            this.phaseOffset = (int) Math.floorMod(s ^ (s >>> 31), (long) this.cycleLength);
        }
    }

    private DeadEarthNaturalPhenomenaManager() {
    }

    public static void resetRuntimeState() {
        nextAuroraTick = -1L;
        auroraStartTick = -1L;
        auroraEndTick = -1L;
        auroraSpectralPhase = 0.0f;
        auroraWasActive = false;
        CACHED_VENTS.clear();
        lastVentScanTick = -100L;
    }

    public static void triggerAuroraNow(ServerLevel level) {
        if (level == null) {
            return;
        }
        long now = level.getGameTime();
        auroraStartTick = now;
        auroraEndTick = now + 1200L;
        nextAuroraTick = auroraEndTick + 5400L;
        auroraSpectralPhase = (now % 1000L) / 1000.0f;
        CosmicAuroraPayload payload = new CosmicAuroraPayload(true, 0.35f, auroraSpectralPhase);
        List<ServerPlayer> raw = level.players();
        for (int i = 0; i < raw.size(); i++) {
            ServerPlayNetworking.send(raw.get(i), payload);
        }
    }

    public static void tick(ServerLevel level) {
        if (level.players().isEmpty()) {
            return;
        }
        snapshotPlayers(level.players());
        long now = level.getGameTime();
        TICK_RNG.seed(level.getSeed() ^ (now * 0xBF58476D1CE4E5B9L));

        tickCosmicAurora(now, TICK_RNG);
        tickVolcanicFumaroles(level, now, TICK_RNG);
        tickSulfurAshStormAndGeysers(level, now, TICK_RNG);
    }

    private static void tickCosmicAurora(long now, FastSplitMix64 rng) {
        if (nextAuroraTick < 0L) {
            nextAuroraTick = now + 2200L + rng.nextInt(1200); // First magnetosphere aurora ~2..2.8m after arrival
        }
        boolean active = auroraStartTick >= 0L && now >= auroraStartTick && now < auroraEndTick;
        if (!active && now >= nextAuroraTick) {
            auroraStartTick = now;
            auroraEndTick = now + 1100L + rng.nextInt(400); // 55..75 seconds duration
            nextAuroraTick = auroraEndTick + 5400L + rng.nextInt(3000); // Rare 4.5..7 min cycles
            auroraSpectralPhase = rng.nextFloat();
            active = true;
        }
        if (now % 10L != 0L) {
            return;
        }
        float intensity = 0.0f;
        if (active) {
            float p = Mth.clamp((now - auroraStartTick) / (float) Math.max(1L, auroraEndTick - auroraStartTick), 0.0f, 1.0f);
            float bell = Mth.sin(p * Mth.PI);
            intensity = Mth.clamp((float) Math.pow(bell, 0.85) * 0.96f, 0.0f, 1.0f);
        } else if (auroraStartTick >= 0L && now >= auroraEndTick) {
            auroraStartTick = -1L;
            auroraEndTick = -1L;
        }
        if (!active && !auroraWasActive) {
            return;
        }
        auroraWasActive = active;
        CosmicAuroraPayload payload = new CosmicAuroraPayload(active, intensity, auroraSpectralPhase);
        for (int i = 0; i < PLAYER_SCRATCH.size(); i++) {
            ServerPlayNetworking.send(PLAYER_SCRATCH.get(i), payload);
        }
    }

    public static float getCosmicAuroraIntensity(long now) {
        if (auroraStartTick < 0L || now < auroraStartTick || now >= auroraEndTick) {
            return 0.0f;
        }
        float p = Mth.clamp((now - auroraStartTick) / (float) Math.max(1L, auroraEndTick - auroraStartTick), 0.0f, 1.0f);
        float bell = Mth.sin(p * Mth.PI);
        return Mth.clamp((float) Math.pow(bell, 0.85) * 0.96f, 0.0f, 1.0f);
    }

    /**
     * Deterministic sulfur-ash storm progress in [0.0, 1.0] during an active 500-tick (25s) storm window
     * recurring every 4200..4800 ticks (3.5..4.0 minutes), or -1.0f when the atmosphere is calm.
     */
    public static float getSulfurAshStormProgress(long now) {
        if (now < 0L) {
            return -1.0f;
        }
        long epoch = now / STORM_EPOCH_TICKS;
        long pos = now % STORM_EPOCH_TICKS;
        long z = (epoch ^ 0x53544F524D39L) + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        long jitterSpan = (STORM_CYCLE_MAX_TICKS - STORM_CYCLE_MIN_TICKS) / 2L + 1L; // 301 (0..300)
        long jitter = Math.floorMod(z ^ (z >>> 31), jitterSpan);
        long startOffset = (STORM_CYCLE_MIN_TICKS - STORM_DURATION_TICKS) + jitter; // 3700..4000
        if (pos < startOffset || pos >= startOffset + STORM_DURATION_TICKS) {
            return -1.0f;
        }
        return (pos - startOffset) / (float) STORM_DURATION_TICKS;
    }

    /**
     * Sulfur-ash storm wind gusts around sky-exposed players (<= 24m within viewing cone) and sudden
     * spontaneous ground gas geysers forcing players toward cover.
     */
    public static boolean isSulfurAshStormActive(ServerLevel level, long now) {
        return level != null && DeadEarthEnvironmentManager.isDeadEarth(level) && getSulfurAshStormProgress(now) >= 0.0f;
    }

    private static void tickSulfurAshStormAndGeysers(ServerLevel level, long now, FastSplitMix64 rng) {
        boolean stormActive = getSulfurAshStormProgress(now) >= 0.0f;

        for (int pi = 0; pi < PLAYER_SCRATCH.size(); pi++) {
            ServerPlayer sp = PLAYER_SCRATCH.get(pi);
            if (!sp.isAlive() || sp.isSpectator()) {
                continue;
            }
            tickBiomeSpecificAtmosphericPhenomena(level, sp, now, rng);
            if (stormActive && !sp.isCreative()) {
                STORM_ABOVE_CURSOR.set(Mth.floor(sp.getX()), Mth.floor(sp.getY()) + 1, Mth.floor(sp.getZ()));
                if ((now + sp.getId()) % 4L == 0L && level.canSeeSky(STORM_ABOVE_CURSOR)) {
                    float yawRad = -sp.getYRot() * Mth.DEG_TO_RAD;
                    double fwdYaw = Math.atan2(Math.cos(yawRad), Math.sin(yawRad));
                    double coneAng = fwdYaw + (rng.nextDouble() - 0.5) * 2.10;
                    double coneDist = 2.0 + rng.nextDouble() * 14.0;
                    double ox = sp.getX() + Math.cos(coneAng) * coneDist;
                    double oy = sp.getY() + 0.5 + rng.nextDouble() * 3.0;
                    double oz = sp.getZ() + Math.sin(coneAng) * coneDist;
                    level.sendParticles(ParticleTypes.ASH, ox, oy, oz, 3, 1.2, 0.4, 1.2, 0.08);
                    level.sendParticles(ParticleTypes.WHITE_ASH, ox, oy + 0.4, oz, 2, 1.0, 0.3, 1.0, 0.06);
                }
            }
            // Rare spontaneous ground fissure gas burst ahead of moving explorers (every ~28s check)
            if (now % 560L == 220L && Math.hypot(sp.getX(), sp.getZ()) >= HEARTH_SAFE_RADIUS && !sp.isCreative()) {
                double ang = rng.nextDouble() * Math.PI * 2.0;
                double dist = 5.0 + rng.nextDouble() * 7.0;
                int gx = Mth.floor(sp.getX() + Math.cos(ang) * dist);
                int gz = Mth.floor(sp.getZ() + Math.sin(ang) * dist);
                if (level.hasChunk(gx >> 4, gz >> 4)) {
                    int gy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, gx, gz);
                    STORM_CURSOR.set(gx, gy - 1, gz);
                    STORM_ABOVE_CURSOR.set(gx, gy, gz);
                    if (!level.getBlockState(STORM_CURSOR).isAir() && level.getBlockState(STORM_ABOVE_CURSOR).isAir()) {
                        level.sendParticles(ParticleTypes.CLOUD, gx + 0.5, gy + 0.4, gz + 0.5, 22, 0.35, 1.8, 0.35, 0.14);
                        onGeyserEruptionBurst(level, STORM_CURSOR.immutable(), gx + 0.5, gy + 0.2, gz + 0.5, rng);
                    }
                }
            }
        }
    }

    /**
     * Emits signature server-synced atmospheric phenomena per Planet 9 biome around explorers:
     * - frozen_methane_glaciers: low methane vapor + cryo sparkles
     * - magnetic_canyons: violet-blue static wall arc bursts + fine metallic dust
     * - sulfur_ash_basins: rising hot steam columns + bubbling yellow sulfur gas vents
     * - dead_earth_wastes: slate-gray suspended ash wisps
     */
    private static void tickBiomeSpecificAtmosphericPhenomena(
            ServerLevel level,
            ServerPlayer sp,
            long now,
            FastSplitMix64 rng
    ) {
        if ((now + sp.getId()) % 12L != 0L) {
            return;
        }
        STORM_CURSOR.set(Mth.floor(sp.getX()), Mth.floor(sp.getY()), Mth.floor(sp.getZ()));
        var biome = level.getBiome(STORM_CURSOR);
        double ang = rng.nextDouble() * Math.PI * 2.0;
        double dist = 4.0 + rng.nextDouble() * 11.0;
        int wx = Mth.floor(sp.getX() + Math.cos(ang) * dist);
        int wz = Mth.floor(sp.getZ() + Math.sin(ang) * dist);
        if (!level.hasChunk(wx >> 4, wz >> 4)) {
            return;
        }
        int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz);

        if (biome.is(DeadEarthEnvironmentManager.FROZEN_METHANE_GLACIERS_BIOME_KEY)) {
            level.sendParticles(
                    ParticleTypes.SNOWFLAKE,
                    wx + 0.5, surfY + 0.35, wz + 0.5,
                    3, 0.75, 0.25, 0.75, 0.015
            );
            level.sendParticles(
                    ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xA8F2FF),
                    wx + 0.5, surfY + 1.4 + rng.nextDouble() * 2.5, wz + 0.5,
                    2, 0.85, 0.65, 0.85, 0.01
            );
        } else if (biome.is(DeadEarthEnvironmentManager.MAGNETIC_CANYONS_BIOME_KEY)) {
            int wallY = Mth.floor(sp.getY() + 1.0 + rng.nextDouble() * 5.0);
            STORM_ABOVE_CURSOR.set(wx, wallY, wz);
            BlockState wallState = level.getBlockState(STORM_ABOVE_CURSOR);
            if (!wallState.isAir() && !wallState.liquid() && rng.nextInt(2) == 0) {
                level.sendParticles(
                        ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xA86BFF),
                        wx + 0.5, wallY + 0.5, wz + 0.5,
                        5, 0.45, 0.45, 0.45, 0.06
                );
                level.sendParticles(
                        ParticleTypes.ELECTRIC_SPARK,
                        wx + 0.5, wallY + 0.5, wz + 0.5,
                        4, 0.35, 0.35, 0.35, 0.08
                );
            }
        } else if (biome.is(DeadEarthEnvironmentManager.SULFUR_ASH_BASINS_BIOME_KEY)) {
            level.sendParticles(
                    ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    wx + 0.5, surfY + 0.25, wz + 0.5,
                    2, 0.28, 0.55, 0.28, 0.025
            );
            level.sendParticles(
                    ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xE2C244),
                    wx + 0.5, surfY + 0.20, wz + 0.5,
                    3, 0.35, 0.25, 0.35, 0.03
            );
            if (rng.nextInt(4) == 0 && (now < lastSulfurFissureSoundTick || now - lastSulfurFissureSoundTick >= 100L)) {
                lastSulfurFissureSoundTick = now;
                level.playSound(
                        null, wx + 0.5, surfY + 0.3, wz + 0.5,
                        SecretFireSounds.SULFUR_FISSURE, SoundSource.AMBIENT,
                        SecretFireSounds.varyVolume(0.30f), SecretFireSounds.varyPitch(0.96f)
                );
            }
        } else if (biome.is(DeadEarthEnvironmentManager.THE_CALDERA_BIOME_KEY)) {
            level.sendParticles(
                    ParticleTypes.ASH,
                    wx + 0.5, surfY + 1.0 + rng.nextDouble() * 2.5, wz + 0.5,
                    3, 1.0, 0.5, 1.0, 0.015
            );
            level.sendParticles(
                    ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xD85A2A),
                    wx + 0.5, surfY + 0.45 + rng.nextDouble() * 1.8, wz + 0.5,
                    2, 0.75, 0.45, 0.75, 0.02
            );
            if (rng.nextInt(5) == 0 && (now < lastCalderaRumbleTick || now - lastCalderaRumbleTick >= 120L)) {
                lastCalderaRumbleTick = now;
                level.playSound(
                        null, wx + 0.5, surfY + 0.5, wz + 0.5,
                        SecretFireSounds.DEAD_EARTH_SEISMIC, SoundSource.AMBIENT,
                        SecretFireSounds.varyVolume(0.28f), SecretFireSounds.varyPitch(0.82f)
                );
            }
        } else {
            level.sendParticles(
                    ColorParticleOption.create(SecretFireParticles.ASH_FLAKE, 0x8C929C),
                    wx + 0.5, surfY + 1.2 + rng.nextDouble() * 3.0, wz + 0.5,
                    3, 1.1, 0.5, 1.1, 0.012
            );
        }
    }

    // Pressurized volcanic gas geysers (fumaroles and cyclic eruptions)

    private static void tickVolcanicFumaroles(ServerLevel level, long now, FastSplitMix64 rng) {
        if (now - lastVentScanTick >= VENT_SCAN_INTERVAL) {
            lastVentScanTick = now;
            refreshCachedVents(level);
        }

        Iterator<FumaroleVent> it = CACHED_VENTS.iterator();
        while (it.hasNext()) {
            FumaroleVent vent = it.next();
            if (!level.hasChunk(vent.pos.getX() >> 4, vent.pos.getZ() >> 4)) {
                it.remove();
                continue;
            }
            BlockState state = level.getBlockState(vent.pos);
            if (!state.is(SecretFireBlocks.GEOTHERMAL_VEIN_STONE) && !state.is(Blocks.MAGMA_BLOCK)) {
                it.remove();
                continue;
            }
            VENT_ABOVE_CURSOR.set(vent.pos.getX(), vent.pos.getY() + 1, vent.pos.getZ());
            if (!level.getBlockState(VENT_ABOVE_CURSOR).isAir()) {
                continue;
            }

            long cyclePos = (now + vent.phaseOffset) % vent.cycleLength;
            int buildupStart = vent.cycleLength - 68; // 46 ticks buildup + 22 ticks eruption
            int eruptionStart = vent.cycleLength - 22;

            double vx = vent.pos.getX() + 0.5;
            double vy = vent.pos.getY() + 1.02;
            double vz = vent.pos.getZ() + 0.5;
            boolean emitVisuals = isWithin24mViewingCone(vx, vy, vz);

            if (cyclePos < buildupStart) {
                vent.eruptionFiredThisCycle = false;
                // Stage 1: Thin, sparse volcanic steam wisp (no thick clouds)
                if (emitVisuals && (now + vent.phaseOffset) % 10L == 0L) {
                    level.sendParticles(
                            ParticleTypes.SMOKE,
                            vx + (rng.nextDouble() - 0.5) * 0.20, vy, vz + (rng.nextDouble() - 0.5) * 0.20,
                            0, 0.002, 0.022, 0.002, 1.0
                    );
                }
            } else if (cyclePos < eruptionStart) {
                // Stage 2: Underground boiling/hissing pressure buildup + subtle vent glow
                if (emitVisuals && (now & 3L) == 0L) {
                    level.sendParticles(ParticleTypes.SMALL_FLAME, vx, vy, vz, 1, 0.12, 0.06, 0.12, 0.01);
                    level.sendParticles(ParticleTypes.ASH, vx, vy + 0.12, vz, 1, 0.16, 0.08, 0.16, 0.015);
                }
                if (cyclePos == buildupStart) {
                    level.playSound(
                            null, vx, vy, vz,
                            SecretFireSounds.CRUSTACEAN_STEAM, SoundSource.BLOCKS,
                            SecretFireSounds.varyVolume(level.getRandom(), 0.24f),
                            SecretFireSounds.varyPitch(level.getRandom(), 0.82f)
                    );
                }
            } else {
                // Stage 3: Thin, high-velocity pressurized gas & ash jet (natural, non-occluding)
                if (emitVisuals) {
                    double sy = 0.34 + rng.nextDouble() * 0.30;
                    level.sendParticles(
                            ParticleTypes.SMOKE,
                            vx + (rng.nextDouble() - 0.5) * 0.16, vy, vz + (rng.nextDouble() - 0.5) * 0.16,
                            0, (rng.nextDouble() - 0.5) * 0.025, sy, (rng.nextDouble() - 0.5) * 0.025, 1.0
                    );
                    level.sendParticles(
                            ParticleTypes.ASH,
                            vx + (rng.nextDouble() - 0.5) * 0.22, vy + 0.15, vz + (rng.nextDouble() - 0.5) * 0.22,
                            0, (rng.nextDouble() - 0.5) * 0.04, sy * 1.10, (rng.nextDouble() - 0.5) * 0.04, 1.0
                    );
                    if ((now & 1L) == 0L) {
                        level.sendParticles(ParticleTypes.SMALL_FLAME, vx, vy + 0.12, vz, 1, 0.12, 0.18, 0.12, 0.04);
                    }
                }

                if (!vent.eruptionFiredThisCycle) {
                    vent.eruptionFiredThisCycle = true;
                    onGeyserEruptionBurst(level, vent.pos, vx, vy, vz, rng);
                }
            }
        }
    }

    private static void onGeyserEruptionBurst(ServerLevel level, BlockPos pos, double vx, double vy, double vz, FastSplitMix64 rng) {
        level.playSound(
                null, vx, vy, vz,
                SecretFireSounds.CRUSTACEAN_STEAM, SoundSource.BLOCKS,
                SecretFireSounds.varyVolume(level.getRandom(), 0.46f),
                SecretFireSounds.varyPitch(level.getRandom(), 0.86f)
        );
        com.secretfire.world.SeismicSpatialGridManager.enqueueVibration(level, vx, vy, vz, 20.0f, null);

        // Close-range thermal blast wave vs distant wind/tremor
        AABB influenceBox = new AABB(vx - 18.0, vy - 4.0, vz - 18.0, vx + 18.0, vy + 10.0, vz + 18.0);
        for (LivingEntity living : level.getEntitiesOfClass(LivingEntity.class, influenceBox)) {
            if (!living.isAlive()
                    || living instanceof EmberKnightBossEntity
                    || living instanceof com.secretfire.entity.FirstWatchmanEntity
                    || living instanceof com.secretfire.entity.SecretFireCreatureBase) {
                continue;
            }
            double dx = living.getX() - vx;
            double dz = living.getZ() - vz;
            double horizDist = Math.hypot(dx, dz);
            double dy = living.getY() - vy;

            if (horizDist <= 3.2 && dy >= -1.5 && dy <= 5.5) {
                if (living instanceof net.minecraft.world.entity.player.Player p
                        && DeadEarthEnvironmentManager.hasSingularityAegis(p)) {
                    continue;
                }
                double h = Math.max(0.25, horizDist);
                living.hurtServer(level, level.damageSources().onFire(), 5.0f);
                living.igniteForSeconds(2.5f);
                living.push((dx / h) * 0.78, 0.52, (dz / h) * 0.78);
                living.needsSync = true;
            } else if (horizDist <= 16.0 && living instanceof ServerPlayer sp) {
                float shake = Mth.clamp(0.32f * (1.0f - (float) (horizDist / 16.0)), 0.06f, 0.32f);
                ServerPlayNetworking.send(sp, new BossShockwavePayload(
                        vx, vy, vz, shake, BossShockwavePayload.KIND_SLAM
                ));
            }
        }

        // Leave persistent soot/ash/molten rock traces around the vent rim
        int px = pos.getX();
        int py = pos.getY();
        int pz = pos.getZ();
        if (Math.hypot(px, pz) >= HEARTH_SAFE_RADIUS) {
            int traces = 1 + rng.nextInt(2);
            for (int t = 0; t < traces; t++) {
                int ox = rng.nextInt(5) - 2;
                int oz = rng.nextInt(5) - 2;
                if (ox == 0 && oz == 0) continue;
                VENT_RIM_CURSOR.set(px + ox, py, pz + oz);
                BlockState cur = level.getBlockState(VENT_RIM_CURSOR);
                VENT_ABOVE_CURSOR.set(px + ox, py + 1, pz + oz);
                if (!cur.isAir()
                        && level.getBlockState(VENT_ABOVE_CURSOR).isAir()
                        && !cur.is(SecretFireBlocks.ANCIENT_ALTAR)
                        && !cur.is(SecretFireBlocks.EMBER_METEORITE)
                        && !cur.is(Blocks.BEDROCK)) {
                    BlockState scorch = rng.nextBoolean()
                            ? Blocks.BLACKSTONE.defaultBlockState()
                            : Blocks.BASALT.defaultBlockState();
                    level.setBlock(VENT_RIM_CURSOR, scorch, 2);
                }
            }
        }
    }

    private static void refreshCachedVents(ServerLevel level) {
        CACHED_VENTS.clear();
        for (int pi = 0; pi < PLAYER_SCRATCH.size(); pi++) {
            ServerPlayer player = PLAYER_SCRATCH.get(pi);
            int cx = Mth.floor(player.getX());
            int cz = Mth.floor(player.getZ());
            for (int dx = -24; dx <= 24; dx += 4) {
                for (int dz = -24; dz <= 24; dz += 4) {
                    if (CACHED_VENTS.size() >= MAX_CACHED_VENTS) {
                        return;
                    }
                    int wx = cx + dx;
                    int wz = cz + dz;
                    if (!level.hasChunk(wx >> 4, wz >> 4)) {
                        continue;
                    }
                    int wy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz) - 1;
                    VENT_CURSOR.set(wx, wy, wz);
                    BlockState bs = level.getBlockState(VENT_CURSOR);
                    VENT_ABOVE_CURSOR.set(wx, wy + 1, wz);
                    if ((bs.is(SecretFireBlocks.GEOTHERMAL_VEIN_STONE) || bs.is(Blocks.MAGMA_BLOCK))
                            && level.getBlockState(VENT_ABOVE_CURSOR).isAir()) {
                        boolean tooClose = false;
                        for (int ei = 0; ei < CACHED_VENTS.size(); ei++) {
                            if (CACHED_VENTS.get(ei).pos.distSqr(VENT_CURSOR) < 25.0) {
                                tooClose = true;
                                break;
                            }
                        }
                        if (!tooClose) {
                            CACHED_VENTS.add(new FumaroleVent(VENT_CURSOR, level.getSeed()));
                        }
                    }
                }
            }
        }
    }
}
