package com.secretfire.client;

import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;

/**
 * Client-side state tracker for Planet 9 (secretfire:dead_earth) sky/fog warmth,
 * Ascension #050507 transition veil, and Main Hearth permanent rekindling.
 */
public final class ClientDeadEarthState {
    private static final float SKY_SEAL_ECHO_DURATION_SEC = 9.0f;

    public static final int SUB_BIOME_UNKNOWN = -1;
    public static final int SUB_BIOME_BASALT = 0;
    public static final int SUB_BIOME_FROZEN_METHANE = 1;
    public static final int SUB_BIOME_MAGNETIC = 2;
    public static final int SUB_BIOME_SULFUR_ASH = 3;
    public static final int SUB_BIOME_THE_CALDERA = 4;

    private static final BlockPos.MutableBlockPos SCRATCH_POS = new BlockPos.MutableBlockPos();

    private static int cachedBiomeX = Integer.MIN_VALUE;
    private static int cachedBiomeY = Integer.MIN_VALUE;
    private static int cachedBiomeZ = Integer.MIN_VALUE;
    private static long cachedBiomeTick = Long.MIN_VALUE;
    private static int cachedSubBiome = SUB_BIOME_UNKNOWN;
    private static int lastAnnouncedSubBiome = SUB_BIOME_UNKNOWN;
    private static long lastBiomeAnnounceNanos = 0L;

    private static long cachedWarmthTick = Long.MIN_VALUE;
    private static boolean cachedPlayerWarm = true;

    private static int cachedSkyX = Integer.MIN_VALUE;
    private static int cachedSkyY = Integer.MIN_VALUE;
    private static int cachedSkyZ = Integer.MIN_VALUE;
    private static float cachedSkyLookX = 0.0f;
    private static float cachedSkyLookY = 0.0f;
    private static float cachedSkyLookZ = 0.0f;
    private static long lastSkyCheckTick = Long.MIN_VALUE;
    private static float targetSkyVisibility = 1.0f;
    private static float skyVisibilitySmoothed = 1.0f;
    private static long lastSkyVisNanos = 0L;

    private static volatile float targetVeilAlpha = 0.0f;
    private static float smoothedVeilAlpha = 0.0f;
    private static long lastNanos = 0L;
    private static volatile boolean mainHearthRekindled = false;
    private static boolean hasReceivedInitialSync = false;
    private static float skySealEchoRemainingSec = 0.0f;
    private static long lastEchoNanos = 0L;
    private static float geothermalWarmthSmooth = 0.0f;
    private static float auroraTargetIntensity = 0.0f;
    private static float auroraSmoothedIntensity = 0.0f;
    private static float auroraSpectralPhase = 0.0f;
    private static long lastAuroraNanos = 0L;
    private static boolean localStormActive = false;
    private static float localStormIntensity = 0.0f;
    private static String localStormZone = "";
    private static float horizonR = 0.050f;
    private static float horizonG = 0.062f;
    private static float horizonB = 0.098f;
    private static long lastHorizonNanos = 0L;
    public static final ResourceKey<Biome> MAGNETIC_CANYONS_KEY =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "magnetic_canyons"));
    public static final ResourceKey<Biome> FROZEN_METHANE_GLACIERS_KEY =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "frozen_methane_glaciers"));
    public static final ResourceKey<Biome> SULFUR_ASH_BASINS_KEY =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "sulfur_ash_basins"));
    public static final ResourceKey<Biome> THE_CALDERA_KEY =
            ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("secretfire", "the_caldera"));

    private ClientDeadEarthState() {
    }

    public static void updateFromServer(float veilAlpha, boolean rekindled) {
        boolean justRekindled = hasReceivedInitialSync && !mainHearthRekindled && rekindled;
        hasReceivedInitialSync = true;
        targetVeilAlpha = Mth.clamp(veilAlpha, 0.0f, 1.0f);
        mainHearthRekindled = rekindled;
        DeadEarthEnvironmentManager.setSyncedClientMainHearthLit(rekindled);
        if (justRekindled) {
            skySealEchoRemainingSec = SKY_SEAL_ECHO_DURATION_SEC;
            lastEchoNanos = System.nanoTime();
            ClientScreenShake.reset();
        } else if (rekindled && targetVeilAlpha > 0.002f) {
            ClientScreenShake.reset();
        }
    }

    public static void reset() {
        // The shared hearth flag survived a disconnect and lit the next world's hearth visuals.
        com.secretfire.world.DeadEarthEnvironmentManager.setSyncedClientMainHearthLit(false);
        targetVeilAlpha = 0.0f;
        smoothedVeilAlpha = 0.0f;
        lastNanos = 0L;
        mainHearthRekindled = false;
        hasReceivedInitialSync = false;
        skySealEchoRemainingSec = 0.0f;
        lastEchoNanos = 0L;
        geothermalWarmthSmooth = 0.0f;
        auroraTargetIntensity = 0.0f;
        auroraSmoothedIntensity = 0.0f;
        auroraSpectralPhase = 0.0f;
        lastAuroraNanos = 0L;
        localStormActive = false;
        localStormIntensity = 0.0f;
        localStormZone = "";
        horizonR = 0.050f;
        horizonG = 0.062f;
        horizonB = 0.098f;
        lastHorizonNanos = 0L;
        cachedBiomeX = Integer.MIN_VALUE;
        cachedBiomeY = Integer.MIN_VALUE;
        cachedBiomeZ = Integer.MIN_VALUE;
        cachedBiomeTick = Long.MIN_VALUE;
        cachedSubBiome = SUB_BIOME_UNKNOWN;
        lastAnnouncedSubBiome = SUB_BIOME_UNKNOWN;
        lastBiomeAnnounceNanos = 0L;
        cachedWarmthTick = Long.MIN_VALUE;
        cachedPlayerWarm = true;
        cachedSkyX = Integer.MIN_VALUE;
        cachedSkyY = Integer.MIN_VALUE;
        cachedSkyZ = Integer.MIN_VALUE;
        cachedSkyLookX = 0.0f;
        cachedSkyLookY = 0.0f;
        cachedSkyLookZ = 0.0f;
        lastSkyCheckTick = Long.MIN_VALUE;
        targetSkyVisibility = 1.0f;
        skyVisibilitySmoothed = 1.0f;
        lastSkyVisNanos = 0L;
    }

    public static void updateAuroraFromServer(boolean active, float intensity, float spectralPhase) {
        auroraTargetIntensity = active ? Mth.clamp(intensity, 0.0f, 1.0f) : 0.0f;
        auroraSpectralPhase = spectralPhase;
    }

    public static float sampleAuroraIntensity() {
        if (!isInDeadEarth()) {
            auroraSmoothedIntensity = 0.0f;
            return 0.0f;
        }
        long now = System.nanoTime();
        float dt = lastAuroraNanos == 0L ? 0.016f : Mth.clamp((now - lastAuroraNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastAuroraNanos = now;
        float rate = 1.0f - (float) Math.exp(-dt * (auroraTargetIntensity > auroraSmoothedIntensity ? 1.8f : 1.1f));
        auroraSmoothedIntensity = Mth.lerp(rate, auroraSmoothedIntensity, auroraTargetIntensity);
        if (auroraSmoothedIntensity < 0.002f && auroraTargetIntensity <= 0.0f) {
            auroraSmoothedIntensity = 0.0f;
        }
        return auroraSmoothedIntensity;
    }

    public static float getAuroraSpectralPhase() {
        return auroraSpectralPhase;
    }

    public static float getAuroraIntensity() {
        return isInDeadEarth() ? auroraSmoothedIntensity : 0.0f;
    }

    private static int refreshSubBiomeCache(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null || !DeadEarthEnvironmentManager.isDeadEarth(mc.level)) {
            cachedSubBiome = SUB_BIOME_UNKNOWN;
            cachedBiomeX = Integer.MIN_VALUE;
            return SUB_BIOME_BASALT;
        }
        int px = Mth.floor(mc.player.getX());
        int py = Mth.floor(mc.player.getY());
        int pz = Mth.floor(mc.player.getZ());
        long nowTick = mc.level.getGameTime();
        int delta = Math.abs(px - cachedBiomeX) + Math.abs(py - cachedBiomeY) + Math.abs(pz - cachedBiomeZ);
        if (cachedSubBiome == SUB_BIOME_UNKNOWN
                || cachedBiomeX == Integer.MIN_VALUE
                || delta >= 2
                || (nowTick - cachedBiomeTick) >= 10L) {
            cachedBiomeX = px;
            cachedBiomeY = py;
            cachedBiomeZ = pz;
            cachedBiomeTick = nowTick;
            SCRATCH_POS.set(px, py, pz);
            var biome = mc.level.getBiome(SCRATCH_POS);
            if (biome.is(FROZEN_METHANE_GLACIERS_KEY)) {
                cachedSubBiome = SUB_BIOME_FROZEN_METHANE;
            } else if (biome.is(MAGNETIC_CANYONS_KEY)) {
                cachedSubBiome = SUB_BIOME_MAGNETIC;
            } else if (biome.is(SULFUR_ASH_BASINS_KEY)) {
                cachedSubBiome = SUB_BIOME_SULFUR_ASH;
            } else if (biome.is(THE_CALDERA_KEY)) {
                cachedSubBiome = SUB_BIOME_THE_CALDERA;
            } else {
                cachedSubBiome = SUB_BIOME_BASALT;
            }
        }
        return cachedSubBiome;
    }

    public static int getCachedSubBiomeId() {
        return refreshSubBiomeCache(Minecraft.getInstance());
    }

    public static String pollEnteredBiomeKey(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null || !DeadEarthEnvironmentManager.isDeadEarth(mc.level)) {
            lastAnnouncedSubBiome = SUB_BIOME_UNKNOWN;
            return null;
        }
        int sub = refreshSubBiomeCache(mc);
        if (sub == SUB_BIOME_UNKNOWN) {
            return null;
        }
        if (lastAnnouncedSubBiome == SUB_BIOME_UNKNOWN) {
            if (mc.player.tickCount >= 40) {
                lastAnnouncedSubBiome = sub;
                lastBiomeAnnounceNanos = System.nanoTime();
                return biomeKeyForSubId(sub);
            }
            return null;
        }
        if (sub != lastAnnouncedSubBiome) {
            long now = System.nanoTime();
            if (now - lastBiomeAnnounceNanos >= 2_500_000_000L) {
                lastAnnouncedSubBiome = sub;
                lastBiomeAnnounceNanos = now;
                return biomeKeyForSubId(sub);
            }
        }
        return null;
    }

    private static String biomeKeyForSubId(int sub) {
        return switch (sub) {
            case SUB_BIOME_FROZEN_METHANE -> "methane";
            case SUB_BIOME_MAGNETIC -> "magnetic";
            case SUB_BIOME_SULFUR_ASH -> "sulfur";
            case SUB_BIOME_THE_CALDERA -> "caldera";
            default -> "wastes";
        };
    }

    /**
     * Evaluates whether open sky is reachable from the player's eye camera without leaking
     * through solid enclosure walls. Cached by eye block & view vector so enclosed shelters and
     * zero-sky caves skip heavy Planet 9 sky-dome shader passes cleanly.
     */
    public static float sampleSkyVisibility() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null || !DeadEarthEnvironmentManager.isDeadEarth(mc.level)) {
            targetSkyVisibility = 1.0f;
            skyVisibilitySmoothed = 1.0f;
            return 1.0f;
        }

        double eyeX = mc.player.getX();
        double eyeY = mc.player.getEyeY();
        double eyeZ = mc.player.getZ();
        int ex = Mth.floor(eyeX);
        int ey = Mth.clamp(Mth.floor(eyeY), mc.level.getMinY(), mc.level.getMaxY() - 1);
        int ez = Mth.floor(eyeZ);

        float pitchRad = mc.player.getXRot() * Mth.DEG_TO_RAD;
        float yawRad = -mc.player.getYRot() * Mth.DEG_TO_RAD;
        float cosPitch = Mth.cos(pitchRad);
        float lookX = Mth.sin(yawRad) * cosPitch;
        float lookY = -Mth.sin(pitchRad);
        float lookZ = Mth.cos(yawRad) * cosPitch;

        long nowTick = mc.level.getGameTime();
        float lookDot = lookX * cachedSkyLookX + lookY * cachedSkyLookY + lookZ * cachedSkyLookZ;
        if (cachedSkyX != ex
                || cachedSkyY != ey
                || cachedSkyZ != ez
                || lookDot < 0.96f
                || (nowTick - lastSkyCheckTick) >= 6L) {
            cachedSkyX = ex;
            cachedSkyY = ey;
            cachedSkyZ = ez;
            cachedSkyLookX = lookX;
            cachedSkyLookY = lookY;
            cachedSkyLookZ = lookZ;
            lastSkyCheckTick = nowTick;

            SCRATCH_POS.set(ex, ey, ez);
            if (!mc.level.getChunkSource().hasChunk(ex >> 4, ez >> 4)
                    || mc.level.getBrightness(LightLayer.SKY, SCRATCH_POS) > 0
                    || mc.level.canSeeSky(SCRATCH_POS)) {
                targetSkyVisibility = 1.0f;
            } else {
                // Zero sky light at camera: ray-march view & upper frustum against opaque solids
                // so windows/doorways preserve sky rendering while sealed bunkers/caves cull it.
                boolean seesOpening = raySeesSkyLight(mc.level, eyeX, eyeY, eyeZ, lookX, lookY, lookZ);
                if (!seesOpening) {
                    float upPitchRad = Math.max(-1.45f, pitchRad - 0.36f);
                    float upCosPitch = Mth.cos(upPitchRad);
                    float upX = Mth.sin(yawRad) * upCosPitch;
                    float upY = -Mth.sin(upPitchRad);
                    float upZ = Mth.cos(yawRad) * upCosPitch;
                    seesOpening = raySeesSkyLight(mc.level, eyeX, eyeY, eyeZ, upX, upY, upZ);
                }
                targetSkyVisibility = seesOpening ? 1.0f : 0.0f;
            }
        }

        long now = System.nanoTime();
        if (Math.abs(skyVisibilitySmoothed - targetSkyVisibility) <= 0.002f) {
            skyVisibilitySmoothed = targetSkyVisibility;
            lastSkyVisNanos = now;
        } else {
            float dt = lastSkyVisNanos == 0L ? 0.016f : Mth.clamp((now - lastSkyVisNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
            lastSkyVisNanos = now;
            float speed = targetSkyVisibility > skyVisibilitySmoothed ? 24.0f : 12.0f;
            float rate = 1.0f - (float) Math.exp(-dt * speed);
            skyVisibilitySmoothed = Mth.lerp(rate, skyVisibilitySmoothed, targetSkyVisibility);
            if (Math.abs(skyVisibilitySmoothed - targetSkyVisibility) <= 0.002f) {
                skyVisibilitySmoothed = targetSkyVisibility;
            }
        }
        return skyVisibilitySmoothed;
    }

    private static boolean raySeesSkyLight(
            net.minecraft.world.level.Level level,
            double ox,
            double oy,
            double oz,
            float dx,
            float dy,
            float dz
    ) {
        int minY = level.getMinY();
        int maxY = level.getMaxY() - 1;
        int prevBx = Integer.MIN_VALUE;
        int prevBy = Integer.MIN_VALUE;
        int prevBz = Integer.MIN_VALUE;
        for (int step = 2; step <= 48; step += (step < 16 ? 2 : 4)) {
            int bx = Mth.floor(ox + dx * step);
            int by = Mth.floor(oy + dy * step);
            int bz = Mth.floor(oz + dz * step);
            if (by > maxY) {
                return true;
            }
            if (by < minY) {
                return false;
            }
            if (bx == prevBx && by == prevBy && bz == prevBz) {
                continue;
            }
            prevBx = bx;
            prevBy = by;
            prevBz = bz;
            if (!level.getChunkSource().hasChunk(bx >> 4, bz >> 4)) {
                return true;
            }
            SCRATCH_POS.set(bx, by, bz);
            BlockState bs = level.getBlockState(SCRATCH_POS);
            if (bs.isSolidRender() && bs.canOcclude()) {
                return false;
            }
            if (level.getBrightness(LightLayer.SKY, SCRATCH_POS) > 0 || level.canSeeSky(SCRATCH_POS)) {
                return true;
            }
        }
        // Unobstructed 48-block air ray (e.g. uninitialized light engine on fresh world load).
        return dy >= -0.05f;
    }

    public static float getSkyVisibility() {
        return skyVisibilitySmoothed;
    }

    public static boolean isSkyCompletelyOccluded() {
        return isInDeadEarth() && skyVisibilitySmoothed <= 0.01f;
    }

    /**
     * Smoothly interpolated base H2-He atmospheric horizon color matching the player's current
     * Planet 9 sub-biome so terrain fog and lower sky dome haze lock together seamlessly.
     */
    public static void sampleSmoothedHorizonTint(Vector3f outRgb) {
        int subBiome = refreshSubBiomeCache(Minecraft.getInstance());
        // dead_earth_wastes: crisp cold starlight-slate
        float targetR = 0.115f;
        float targetG = 0.138f;
        float targetB = 0.175f;
        if (subBiome == SUB_BIOME_FROZEN_METHANE) {
            // frozen_methane_glaciers: vivid cryogenic cyan-ice
            targetR = 0.082f;
            targetG = 0.235f;
            targetB = 0.315f;
        } else if (subBiome == SUB_BIOME_MAGNETIC) {
            // magnetic_canyons: deep ionized violet-indigo
            targetR = 0.165f;
            targetG = 0.092f;
            targetB = 0.295f;
        } else if (subBiome == SUB_BIOME_SULFUR_ASH) {
            // sulfur_ash_basins: warm sulfuric amber-ochre
            targetR = 0.275f;
            targetG = 0.220f;
            targetB = 0.072f;
        } else if (subBiome == SUB_BIOME_THE_CALDERA) {
            // the_caldera: volcanic ember-crimson
            targetR = 0.265f;
            targetG = 0.082f;
            targetB = 0.068f;
        }
        long now = System.nanoTime();
        if (Math.abs(horizonR - targetR) < 1.0e-4f
                && Math.abs(horizonG - targetG) < 1.0e-4f
                && Math.abs(horizonB - targetB) < 1.0e-4f) {
            horizonR = targetR;
            horizonG = targetG;
            horizonB = targetB;
            lastHorizonNanos = now;
        } else {
            float dt = lastHorizonNanos == 0L ? 0.016f : Mth.clamp((now - lastHorizonNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
            lastHorizonNanos = now;
            float rate = 1.0f - (float) Math.exp(-dt * 2.2f);
            horizonR = Mth.lerp(rate, horizonR, targetR);
            horizonG = Mth.lerp(rate, horizonG, targetG);
            horizonB = Mth.lerp(rate, horizonB, targetB);
        }
        outRgb.set(horizonR, horizonG, horizonB);
    }

    public static void getHorizonTint(Vector3f outRgb) {
        outRgb.set(horizonR, horizonG, horizonB);
    }

    public static void updateLocalStorm(boolean active, float intensity, String stormZone) {
        localStormActive = active && intensity > 0.01f;
        localStormIntensity = localStormActive ? Mth.clamp(intensity, 0.0f, 1.0f) : 0.0f;
        localStormZone = stormZone != null ? stormZone : "";
    }

    public static float getMagneticInterference() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null || !isInDeadEarth()) {
            return 0.0f;
        }
        float mag = refreshSubBiomeCache(mc) == SUB_BIOME_MAGNETIC ? 0.88f : 0.22f;
        mag += auroraSmoothedIntensity * 0.72f + getFogWaveIntensity() * 0.42f;
        if (localStormActive) {
            mag += localStormIntensity * 0.78f;
        }
        return Mth.clamp(mag, 0.0f, 1.0f);
    }

    public static boolean isInSubBiome(ResourceKey<Biome> key) {
        int sub = refreshSubBiomeCache(Minecraft.getInstance());
        if (key == FROZEN_METHANE_GLACIERS_KEY) {
            return sub == SUB_BIOME_FROZEN_METHANE;
        }
        if (key == MAGNETIC_CANYONS_KEY) {
            return sub == SUB_BIOME_MAGNETIC;
        }
        if (key == SULFUR_ASH_BASINS_KEY) {
            return sub == SUB_BIOME_SULFUR_ASH;
        }
        if (key == THE_CALDERA_KEY) {
            return sub == SUB_BIOME_THE_CALDERA;
        }
        return false;
    }

    public static void updateGeothermalWarmth(float targetWarmth) {
        geothermalWarmthSmooth = Mth.lerp(0.14f, geothermalWarmthSmooth, Mth.clamp(targetWarmth, 0.0f, 1.0f));
    }

    public static float getGeothermalWarmth() {
        return geothermalWarmthSmooth;
    }

    /**
     * Periodic dense dark fog wave caused by subterranean gas & ash mixing with cold outer-planet air.
     * Every 4200..4800 ticks (3.5..4.0m), a 500-tick (25s) wave smoothly rolls in (0.0 -> 1.0 -> 0.0).
     */
    public static float getFogWaveIntensity() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || !isInDeadEarth()) {
            return 0.0f;
        }
        float stormBoost = localStormActive ? localStormIntensity : 0.0f;
        float t = com.secretfire.world.DeadEarthNaturalPhenomenaManager.getSulfurAshStormProgress(mc.level.getGameTime());
        if (t < 0.0f) {
            return stormBoost;
        }
        float s = Mth.sin(t * Mth.PI);
        return Mth.clamp(Math.max(s * s, stormBoost), 0.0f, 1.0f);
    }

    /**
     * Silent intra-cloud crimson-orange static lightning pulse inside rising ash & gas clouds.
     * Fires a sharp double-flicker (~0.45s) every ~280 ticks (14s), amplified during storm waves.
     */
    /**
     * Normalized distance [0.0 = close ~1s delay, 1.0 = far ~4s delay] for the current 280-tick lightning cycle.
     */
    public static float getVolcanicBoltDistanceNorm() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || !isInDeadEarth()) {
            return 0.5f;
        }
        return hashCycleUnit(mc.level.getGameTime() / 280L, 0xBF58476D1CE4E5B9L);
    }

    public static float getVolcanicBoltSeed() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || !isInDeadEarth()) {
            return 0.25f;
        }
        return hashCycleUnit(mc.level.getGameTime() / 280L, 0x94D049BB133111EBL);
    }

    /**
     * Unit sky direction toward the active storm-cloud discharge cell so lightning scatters light
     * across surrounding dark H2-He clouds instead of flashing uniformly everywhere.
     */
    public static void getVolcanicBoltSkyDir(Vector3f outDir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || !isInDeadEarth()) {
            outDir.set(0.68f, 0.18f, -0.71f).normalize();
            return;
        }
        long cycleIndex = mc.level.getGameTime() / 280L;
        float azimuth = hashCycleUnit(cycleIndex, 0x517CC1B727220A95L) * Mth.TWO_PI;
        float elevY = Mth.lerp(hashCycleUnit(cycleIndex, 0x9E3779B97F4A7C15L), 0.09f, 0.27f);
        float horiz = (float) Math.sqrt(Math.max(0.0f, 1.0f - elevY * elevY));
        outDir.set(horiz * Mth.cos(azimuth), elevY, horiz * Mth.sin(azimuth));
    }

    private static float hashCycleUnit(long cycleIndex, long salt) {
        long h = (cycleIndex * 0x9E3779B97F4A7C15L) ^ salt;
        h ^= (h >>> 30);
        h *= 0xBF58476D1CE4E5B9L;
        h ^= (h >>> 27);
        return ((h >>> 40) & 0xFFFFL) / 65535.0f;
    }

    /**
     * Physically consistent speed-of-sound delay in ticks (20..80 ticks = 1.0..4.0 seconds after flash).
     */
    public static int getVolcanicThunderDelayTicks() {
        return 20 + Math.round(getVolcanicBoltDistanceNorm() * 60.0f);
    }

    public static float getVolcanicLightningIntensity() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || !isInDeadEarth()) {
            return 0.0f;
        }
        long t = mc.level.getGameTime() % 280L;
        float pulse = 0.0f;
        if (t >= 20L && t <= 22L) {
            pulse = 0.82f;
        } else if (t >= 25L && t <= 28L) {
            pulse = 1.00f;
        } else if (t == 29L) {
            pulse = 0.35f;
        }
        if (pulse <= 0.0f) {
            return 0.0f;
        }
        float distAtten = 1.0f - 0.32f * getVolcanicBoltDistanceNorm();
        float stormBoost = 0.65f + 0.35f * getFogWaveIntensity();
        return Mth.clamp(pulse * distAtten * stormBoost, 0.0f, 1.0f);
    }

    public static float sampleSkySealEchoIntensity() {
        if (skySealEchoRemainingSec <= 0.0f) {
            return 0.0f;
        }
        long now = System.nanoTime();
        float dt = lastEchoNanos == 0L ? 0.016f : Mth.clamp((now - lastEchoNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastEchoNanos = now;
        skySealEchoRemainingSec = Math.max(0.0f, skySealEchoRemainingSec - dt);
        if (skySealEchoRemainingSec <= 0.001f) {
            skySealEchoRemainingSec = 0.0f;
            return 0.0f;
        }
        float p = 1.0f - Mth.clamp(skySealEchoRemainingSec / SKY_SEAL_ECHO_DURATION_SEC, 0.0f, 1.0f);
        return Mth.sin(p * Mth.PI) * (0.65f + 0.35f * (1.0f - p));
    }

    public static boolean isMainHearthRekindled() {
        return mainHearthRekindled;
    }

    public static boolean isInDeadEarth() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.level != null && DeadEarthEnvironmentManager.isDeadEarth(mc.level);
    }

    public static boolean isLocalPlayerWarm() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return true;
        }
        long nowTick = mc.level.getGameTime();
        if (nowTick != cachedWarmthTick) {
            cachedWarmthTick = nowTick;
            cachedPlayerWarm = DeadEarthEnvironmentManager.isPlayerWarm(mc.level, mc.player, mainHearthRekindled);
        }
        return cachedPlayerWarm;
    }

    public static float getSmoothedVeilAlpha() {
        long now = System.nanoTime();
        float dt = lastNanos == 0L ? 0.016f : Mth.clamp((now - lastNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastNanos = now;
        float rate = 1.0f - (float) Math.exp(-dt * (targetVeilAlpha > smoothedVeilAlpha ? 7.5f : 3.2f));
        smoothedVeilAlpha = Mth.lerp(rate, smoothedVeilAlpha, targetVeilAlpha);
        if (smoothedVeilAlpha < 0.002f && targetVeilAlpha <= 0.0f) {
            smoothedVeilAlpha = 0.0f;
        }
        return smoothedVeilAlpha;
    }
}
