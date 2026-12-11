package com.secretfire.nativebridge;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.secretfire.SecretFireMod;

import java.lang.reflect.Type;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fault-tolerant JNI facade to secret_fire_core.
 * Automatically delegates batch terrain generation, spatial vibration grid matching, Boss Utility AI,
 * and state queries to compiled Rust natives when available, and drops seamlessly into pure-Java
 * fallback paths if native extraction/loading is unavailable on an unsupported OS/arch.
 */
public final class SecretFireBridge {
    private static final Gson GSON = new Gson();
    private static final Type CMD_LIST_TYPE = new TypeToken<List<ModCommand>>() {}.getType();

    // Pure-Java in-memory fallback state if native shared library could not be loaded
    private static final AtomicBoolean FB_ASCENSION_UNLOCKED = new AtomicBoolean(false);
    private static final AtomicBoolean FB_VISITED_DEAD_EARTH = new AtomicBoolean(false);
    private static final AtomicBoolean FB_WATCHMAN_DEFEATED = new AtomicBoolean(false);
    private static final AtomicBoolean FB_MAIN_HEARTH_REKINDLED = new AtomicBoolean(false);
    private static final AtomicBoolean FB_RELAY_POD_DROPPED = new AtomicBoolean(false);
    private static final AtomicBoolean FB_HEARD_DISTANT_PULSE = new AtomicBoolean(false);
    private static final AtomicBoolean FB_WATCHMAN_HESITATION = new AtomicBoolean(false);
    private static final AtomicBoolean FB_WATCHMAN_UNLOCKED_VIA_TETHERS = new AtomicBoolean(false);
    private static final AtomicBoolean FB_OPENING_METEOR_SEEN = new AtomicBoolean(false);
    private static final ConcurrentHashMap<String, Integer> FB_BONDS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, String> FB_VOWS = new ConcurrentHashMap<>();
    private static final java.util.Set<String> FB_TYRANT_DEFEATED = ConcurrentHashMap.newKeySet();

    private SecretFireBridge() {}

    public static void onResetRuntimeState() {
        FB_ASCENSION_UNLOCKED.set(false);
        FB_VISITED_DEAD_EARTH.set(false);
        FB_WATCHMAN_DEFEATED.set(false);
        FB_MAIN_HEARTH_REKINDLED.set(false);
        FB_RELAY_POD_DROPPED.set(false);
        FB_HEARD_DISTANT_PULSE.set(false);
        FB_WATCHMAN_HESITATION.set(false);
        FB_WATCHMAN_UNLOCKED_VIA_TETHERS.set(false);
        FB_OPENING_METEOR_SEEN.set(false);
        FB_BONDS.clear();
        FB_VOWS.clear();
        FB_TYRANT_DEFEATED.clear();
        // Fallback fields outlive a world otherwise: heat trails and magnet nodes leaked into the next save.
        ThermalFieldFallback.reset();
        MagneticFieldFallback.reset();
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.onResetRuntimeState();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    // Zero-allocation primitive JNI bridge for Boss Utility AI & 60-tick Player Telemetry
    public static final int BOSS_ACTION_HOLD_GUARD = 0;
    public static final int BOSS_ACTION_STRAFE_PRESSURE = 1;
    public static final int BOSS_ACTION_PURSUE = 3;
    public static final int BOSS_ACTION_OVERHEAD_SLAM = 4;
    public static final int BOSS_ACTION_WIDE_CLEAVE = 5;
    public static final int BOSS_ACTION_POMMEL_SHOVE = 6;
    public static final int BOSS_ACTION_MOLTEN_SNAG = 7;
    public static final int BOSS_ACTION_LOW_ARC_LASH = 8;
    public static final int BOSS_ACTION_ANTI_PILLAR = 9;
    public static final int BOSS_ACTION_TUNNEL_RESPONSE = 10;
    public static final int BOSS_ACTION_CORE_NOVA = 11;
    public static final int BOSS_ACTION_SNIFF_TRACK = 13;
    public static final int BOSS_ACTION_FIRESTORM_VORTEX = 14;
    public static final int BOSS_ACTION_SECRET_FIRE_AWAKENING = 15;

    public static final int BOSS_CD_READY_CLEAVER = 1 << 0;
    public static final int BOSS_CD_READY_SHOVE = 1 << 1;
    public static final int BOSS_CD_READY_WHIP = 1 << 2;
    public static final int BOSS_CD_READY_NOVA = 1 << 3;
    public static final int BOSS_CD_FLAG_POST_PAUSE = 1 << 4;
    public static final int BOSS_CD_FLAG_CAN_SEE = 1 << 5;
    public static final int BOSS_CD_FLAG_ANCHOR_EDGE = 1 << 6;
    public static final int BOSS_CD_FLAG_EXHAUSTED = 1 << 7;
    public static final int BOSS_CD_READY_SNIFF = 1 << 9;
    public static final int BOSS_CD_FLAG_LOCKDOWN_TETHER = 1 << 10;
    public static final int BOSS_CD_FLAG_SNIFF_REVEALED = 1 << 11;
    public static final int BOSS_CD_FLAG_PLAYER_AIRBORNE = 1 << 12;
    public static final int BOSS_CD_FLAG_HABITUAL_JUMPER = 1 << 13;
    public static final int BOSS_CD_FLAG_PLAYER_FLANKING = 1 << 14;
    public static final int BOSS_CD_FLAG_LAST_BLOCKED = 1 << 15;
    public static final int BOSS_CD_FLAG_LAST_MISSED = 1 << 16;
    public static final int BOSS_CD_FLAG_HEARTH_FLANKED = 1 << 17;
    public static final int BOSS_CD_FLAG_WHIP_SWEEP_CLEAR = 1 << 18;
    public static final int BOSS_CD_READY_FIRESTORM = 1 << 19;
    public static final int BOSS_CD_FLAG_PHASE2_LOCKED = 1 << 20;
    public static final int BOSS_CD_FLAG_AWAKENING_READY = 1 << 21;

    // Zero-allocation batch terrain & spatial grid bridge
    public static int sampleDeadEarthClimateBatch(
            long seed,
            boolean humidityMode,
            int minX,
            int stepX,
            int sizeX,
            int minZ,
            int stepZ,
            int sizeZ,
            float[] outCols
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                int written = SecretFireJni.sampleDeadEarthClimateBatch(
                        seed, humidityMode, minX, stepX, sizeX, minZ, stepZ, sizeZ, outCols
                );
                if (written > 0) {
                    return written;
                }
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return DeadEarthTerrainFallback.sampleClimateBatch(
                seed, humidityMode, minX, stepX, sizeX, minZ, stepZ, sizeZ, outCols
        );
    }

    public static int sampleDeadEarthGeologyVolumeBatch(
            long seed,
            int minX,
            int stepX,
            int sizeX,
            int minY,
            int stepY,
            int sizeY,
            int minZ,
            int stepZ,
            int sizeZ,
            float[] outDensities
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                int written = SecretFireJni.sampleDeadEarthGeologyVolumeBatch(
                        seed, minX, stepX, sizeX, minY, stepY, sizeY, minZ, stepZ, sizeZ, outDensities
                );
                if (written > 0) {
                    return written;
                }
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return DeadEarthTerrainFallback.sampleGeologyVolumeBatch(
                seed, minX, stepX, sizeX, minY, stepY, sizeY, minZ, stepZ, sizeZ, outDensities
        );
    }

    public static int sampleDeadEarthChunkColumns(
            long seed,
            int baseX,
            int baseZ,
            float[] outPacked
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                int written = SecretFireJni.sampleDeadEarthChunkColumns(seed, baseX, baseZ, outPacked);
                if (written > 0) {
                    return written;
                }
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return DeadEarthTerrainFallback.sampleChunkColumns(seed, baseX, baseZ, outPacked);
    }

    public static int matchSeismicSpatialGrid(
            int hunterCount,
            double[] hunterX,
            double[] hunterY,
            double[] hunterZ,
            float[] hunterRange,
            int emitterCount,
            double[] emitterX,
            double[] emitterY,
            double[] emitterZ,
            float[] emitterRadius,
            int[] outMatchedIdx
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.matchSeismicSpatialGrid(
                        hunterCount, hunterX, hunterY, hunterZ, hunterRange,
                        emitterCount, emitterX, emitterY, emitterZ, emitterRadius, outMatchedIdx
                );
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return SpatialVibrationGridFallback.matchHunters(
                hunterCount, hunterX, hunterY, hunterZ, hunterRange,
                emitterCount, emitterX, emitterY, emitterZ, emitterRadius, outMatchedIdx
        );
    }

    public static long evaluateBossTactic(
            int bossId,
            long worldTick,
            float dist,
            float dy,
            float strafeVel,
            float radialVel,
            int shieldUpTicks,
            boolean isUsingItem,
            boolean emberLanternActive,
            boolean emberShieldActive,
            float bossHpRatio,
            float postureRatio,
            boolean tunnelBlocked,
            int cooldownMask
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.evaluateBossTactic(
                        bossId, worldTick, dist, dy, strafeVel, radialVel, shieldUpTicks,
                        isUsingItem, emberLanternActive, emberShieldActive, bossHpRatio, postureRatio,
                        tunnelBlocked, cooldownMask
                );
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return evaluateBossTacticFallback(dist, dy, shieldUpTicks, bossHpRatio, tunnelBlocked, cooldownMask);
    }

    private static long evaluateBossTacticFallback(
            float dist,
            float dy,
            int shieldUpTicks,
            float bossHpRatio,
            boolean tunnelBlocked,
            int cooldownMask
    ) {
        boolean phase2 = (cooldownMask & BOSS_CD_FLAG_PHASE2_LOCKED) != 0 || bossHpRatio <= 0.50f;
        int action = BOSS_ACTION_PURSUE;
        if ((cooldownMask & BOSS_CD_FLAG_AWAKENING_READY) != 0) {
            action = BOSS_ACTION_SECRET_FIRE_AWAKENING;
        } else if ((cooldownMask & BOSS_CD_FLAG_ANCHOR_EDGE) != 0) {
            action = BOSS_ACTION_HOLD_GUARD;
        } else if (dy >= 2.8f && (cooldownMask & BOSS_CD_READY_WHIP) != 0) {
            action = BOSS_ACTION_ANTI_PILLAR;
        } else if (tunnelBlocked && (cooldownMask & BOSS_CD_READY_WHIP) != 0) {
            action = BOSS_ACTION_TUNNEL_RESPONSE;
        } else if (dist <= 4.5f) {
            if (phase2 && (cooldownMask & BOSS_CD_READY_NOVA) != 0 && (cooldownMask & BOSS_CD_FLAG_EXHAUSTED) == 0) {
                action = BOSS_ACTION_CORE_NOVA;
            } else if (shieldUpTicks >= 10 && (cooldownMask & BOSS_CD_READY_SHOVE) != 0) {
                action = BOSS_ACTION_POMMEL_SHOVE;
            } else if ((cooldownMask & BOSS_CD_READY_CLEAVER) != 0) {
                action = dist <= 3.2f ? BOSS_ACTION_OVERHEAD_SLAM : BOSS_ACTION_WIDE_CLEAVE;
            } else {
                action = BOSS_ACTION_STRAFE_PRESSURE;
            }
        } else if (dist <= 11.5f && (cooldownMask & BOSS_CD_READY_WHIP) != 0) {
            action = (cooldownMask & BOSS_CD_FLAG_WHIP_SWEEP_CLEAR) != 0 && dist <= 6.5f
                    ? BOSS_ACTION_LOW_ARC_LASH
                    : BOSS_ACTION_MOLTEN_SNAG;
        } else if ((cooldownMask & BOSS_CD_FLAG_CAN_SEE) == 0 && (cooldownMask & BOSS_CD_READY_SNIFF) != 0) {
            action = BOSS_ACTION_SNIFF_TRACK;
        }
        long packed = (action & 0xFFL) | (100L << 8) | (1L << 16);
        if (phase2) {
            packed |= (1L << 48);
        }
        return packed;
    }

    public static void recordBossSwingOutcome(
            int bossId,
            long worldTick,
            boolean hitLanded,
            boolean playerDodged
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.recordBossSwingOutcome(bossId, worldTick, hitLanded, playerDodged);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    public static void removeBossAiState(int bossId) {
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.removeBossAiState(bossId);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    public static boolean isAscensionUnlocked() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.isAscensionUnlocked();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_ASCENSION_UNLOCKED.get();
    }

    public static void setAscensionUnlocked(boolean unlocked) {
        FB_ASCENSION_UNLOCKED.set(unlocked);
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.setAscensionUnlocked(unlocked);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    public static boolean hasVisitedDeadEarth() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.hasVisitedDeadEarth();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_VISITED_DEAD_EARTH.get();
    }

    public static void setVisitedDeadEarth(boolean visited) {
        FB_VISITED_DEAD_EARTH.set(visited);
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.setVisitedDeadEarth(visited);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    public static boolean isWatchmanDefeated() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.isWatchmanDefeated();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_WATCHMAN_DEFEATED.get();
    }

    public static void setWatchmanDefeated(boolean defeated) {
        FB_WATCHMAN_DEFEATED.set(defeated);
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.setWatchmanDefeated(defeated);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    public static boolean isMainHearthRekindled() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.isMainHearthRekindled();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_MAIN_HEARTH_REKINDLED.get();
    }

    public static void setMainHearthRekindled(boolean rekindled) {
        FB_MAIN_HEARTH_REKINDLED.set(rekindled);
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.setMainHearthRekindled(rekindled);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    public static boolean isRelayPodDropped() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.isRelayPodDropped();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_RELAY_POD_DROPPED.get();
    }

    public static boolean tryClaimRelayPodDrop() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.tryClaimRelayPodDrop();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_RELAY_POD_DROPPED.compareAndSet(false, true);
    }

    public static boolean isRelayTabletDiscovered() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.isRelayTabletDiscovered();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return false;
    }

    public static boolean hasHeardDistantPulse() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.hasHeardDistantPulse();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_HEARD_DISTANT_PULSE.get();
    }

    public static boolean tryClaimDistantPulse() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.tryClaimDistantPulse();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_HEARD_DISTANT_PULSE.compareAndSet(false, true);
    }

    public static boolean hasWitnessedWatchmanHesitation() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.hasWitnessedWatchmanHesitation();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_WATCHMAN_HESITATION.get();
    }

    public static void setWitnessedWatchmanHesitation(boolean witnessed) {
        FB_WATCHMAN_HESITATION.set(witnessed);
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.setWitnessedWatchmanHesitation(witnessed);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    public static int unpackBossAction(long packed) {
        return (int) (packed & 0xFFL);
    }

    public static int unpackBossAnticipationPct(long packed) {
        int pct = (int) ((packed >>> 8) & 0xFFL);
        return pct <= 0 ? 100 : pct;
    }

    public static int unpackBossStrafeDir(long packed) {
        int enc = (int) ((packed >>> 16) & 0xFFL);
        return enc == 0 ? -1 : (enc == 2 ? 1 : 0);
    }

    public static int unpackBossSubvariant(long packed) {
        return (int) ((packed >>> 24) & 0xFFL);
    }

    public static boolean unpackBossIsPhase2(long packed) {
        return ((packed >>> 48) & 1L) != 0L;
    }

    public static String onItemThrownInFire(
            long dimHash,
            int x,
            int y,
            int z,
            int entityId,
            String itemId,
            String playerUuid,
            String playerName,
            long worldTime,
            boolean isStormy,
            boolean redstoneNoise,
            int nearbyMobs,
            boolean hasTarget,
            double targetDx,
            double targetDy,
            double targetDz,
            double playerX,
            double playerZ
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onItemThrownInFire(
                        dimHash, x, y, z, entityId, itemId, playerUuid, playerName, worldTime,
                        isStormy, redstoneNoise, nearbyMobs, hasTarget, targetDx, targetDy, targetDz, playerX, playerZ
                );
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onFireTick(
            long dimHash,
            int x,
            int y,
            int z,
            long worldTime,
            boolean isStormy,
            boolean redstoneNoise,
            int nearbyMobs,
            boolean playerNearby,
            String nearestPlayerUuid,
            String nearestPlayerName,
            double playerX,
            double playerY,
            double playerZ,
            int trialEnemiesAlive,
            double trialPlayerDist
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onFireTick(
                        dimHash, x, y, z, worldTime, isStormy, redstoneNoise, nearbyMobs,
                        playerNearby, nearestPlayerUuid, nearestPlayerName, playerX, playerY, playerZ,
                        trialEnemiesAlive, trialPlayerDist
                );
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onPlayerGraceTick(
            String playerUuid,
            long worldTime,
            double playerX,
            double playerY,
            double playerZ
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onPlayerGraceTick(playerUuid, worldTime, playerX, playerY, playerZ);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onRightClickFire(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            String playerName,
            long worldTime,
            float healthRatio,
            int lanternCharge,
            boolean isNight,
            boolean isRaining,
            boolean tyrantDefeated
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onRightClickFire(
                        dimHash, x, y, z, playerUuid, playerName, worldTime,
                        healthRatio, lanternCharge, isNight, isRaining, tyrantDefeated
                );
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onCommunionQuery(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            String playerName,
            float playerHealth,
            float playerMaxHealth,
            float healthRatio,
            boolean isRaining,
            boolean isNight,
            int lanternState,
            boolean isRemote,
            int bondScore,
            long worldTime,
            String question,
            boolean hasAncientCity,
            double cityDx,
            double cityDy,
            double cityDz,
            boolean hasStronghold,
            double strongholdDx,
            double strongholdDy,
            double strongholdDz,
            boolean hasOre,
            double oreDx,
            double oreDy,
            double oreDz,
            double playerX,
            double playerZ
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onCommunionQuery(
                        dimHash, x, y, z, playerUuid, playerName, playerHealth, playerMaxHealth, healthRatio,
                        isRaining, isNight, lanternState, isRemote, bondScore, worldTime, question,
                        hasAncientCity, cityDx, cityDy, cityDz,
                        hasStronghold, strongholdDx, strongholdDy, strongholdDz,
                        hasOre, oreDx, oreDy, oreDz, playerX, playerZ
                );
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static int getBondScore(String playerUuid) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.getBondScore(playerUuid);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return playerUuid != null ? FB_BONDS.getOrDefault(playerUuid, 0) : 0;
    }

    public static String onCommunionClose(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            boolean isRemote
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onCommunionClose(dimHash, x, y, z, playerUuid, isRemote);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onLanternFillAtFire(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            String playerName,
            double playerX,
            double playerY,
            double playerZ,
            long worldTime
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onLanternFillAtFire(dimHash, x, y, z, playerUuid, playerName, playerX, playerY, playerZ, worldTime);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onLanternHeldTick(
            String playerUuid,
            int charge,
            double px,
            double py,
            double pz,
            long worldTime,
            boolean heldInHand,
            boolean consumeChargeNow,
            boolean hasOreVein,
            double oreX,
            double oreY,
            double oreZ
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onLanternHeldTick(
                        playerUuid, charge, px, py, pz, worldTime,
                        heldInHand, consumeChargeNow, hasOreVein, oreX, oreY, oreZ
                );
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onLanternKill(
            String playerUuid,
            int currentCharge,
            double px,
            double py,
            double pz
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onLanternKill(playerUuid, currentCharge, px, py, pz);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onLanternRemoteCommunion(
            long dimHash,
            String playerUuid,
            String playerName,
            int charge,
            double px,
            double py,
            double pz,
            long worldTime
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onLanternRemoteCommunion(dimHash, playerUuid, playerName, charge, px, py, pz, worldTime);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onLanternSanctuaryTick(
            String playerUuid,
            double lx,
            double ly,
            double lz,
            long worldTime
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onLanternSanctuaryTick(playerUuid, lx, ly, lz, worldTime);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onLanternShieldActivate(
            String playerUuid,
            int currentCharge,
            double px,
            double py,
            double pz
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onLanternShieldActivate(playerUuid, currentCharge, px, py, pz);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onLanternShieldTick(
            double px,
            double py,
            double pz,
            long worldTime,
            int currentCharge,
            double domeRadius
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onLanternShieldTick(px, py, pz, worldTime, currentCharge, domeRadius);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onLanternShieldParry(
            double ix,
            double iy,
            double iz,
            double px,
            double py,
            double pz
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onLanternShieldParry(ix, iy, iz, px, py, pz);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onLanternShieldDischarge(
            double px,
            double py,
            double pz
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onLanternShieldDischarge(px, py, pz);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static double getShieldRadius(String playerUuid) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.getShieldRadius(playerUuid);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return fallbackShieldRadius(fallbackBond(playerUuid));
    }

    public static int getShieldHoldCostPerSec(String playerUuid) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.getShieldHoldCostPerSec(playerUuid);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return fallbackShieldHoldCost(fallbackBond(playerUuid));
    }

    public static boolean canShieldReflect(String playerUuid) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.canShieldReflect(playerUuid);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return fallbackBond(playerUuid) >= 30;
    }

    public static boolean hasShieldRegenAura(String playerUuid) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.hasShieldRegenAura(playerUuid);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return fallbackBond(playerUuid) >= 70;
    }

    // Mirrors lantern.rs shield_tier_for_bond so a missing native library keeps the same Ak Siper.
    private static int fallbackBond(String playerUuid) {
        return playerUuid != null ? FB_BONDS.getOrDefault(playerUuid, 0) : 0;
    }

    static double fallbackShieldRadius(int bond) {
        return bond >= 70 ? 2.10 : bond >= 30 ? 1.85 : 1.65;
    }

    static int fallbackShieldHoldCost(int bond) {
        return bond >= 30 ? 2 : 3;
    }

    public static String onLanternShieldDeflect(
            double ix,
            double iy,
            double iz,
            double nx,
            double ny,
            double nz
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onLanternShieldDeflect(ix, iy, iz, nx, ny, nz);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onAltarIgnited(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            String playerName,
            boolean usedCoal,
            long worldTime
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onAltarIgnited(dimHash, x, y, z, playerUuid, playerName, usedCoal, worldTime);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static boolean onLoadMemory(String path) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onLoadMemory(path);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return true;
    }

    public static boolean onSaveMemory(String path) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onSaveMemory(path);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return true;
    }

    public static String onCosmicVisionChoice(
            long dimHash,
            int x,
            int y,
            int z,
            String playerUuid,
            int choice,
            long worldTime,
            boolean remote
    ) {
        if (playerUuid != null) {
            String vow = switch (choice) {
                case 1 -> "protector";
                case 2 -> "seeker";
                case 3 -> "wanderer";
                default -> "";
            };
            if (!vow.isEmpty()) {
                FB_VOWS.put(playerUuid, vow);
            }
        }
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onCosmicVisionChoice(dimHash, x, y, z, playerUuid, choice, worldTime, remote);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onWorldNightTick(
            long dimHash,
            long worldTime,
            long timeOfDay,
            boolean isClearWeather,
            int maxBondOnline,
            boolean hasPlayers
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onWorldNightTick(dimHash, worldTime, timeOfDay, isClearWeather, maxBondOnline, hasPlayers);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String onForceSparkShower(long dimHash, long worldTime) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onForceSparkShower(dimHash, worldTime);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static boolean isSparkShowerActive(long dimHash) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.isSparkShowerActive(dimHash);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return false;
    }

    public static void thermalReset() {
        ThermalFieldFallback.reset();
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.thermalReset();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    public static int thermalTickDecay(long worldTick, float decayFactor) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.thermalTickDecay(worldTick, decayFactor);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return ThermalFieldFallback.decayAndPrune(worldTick, decayFactor);
    }

    public static int thermalDepositBatch(
            int count,
            double[] xs,
            double[] ys,
            double[] zs,
            float[] heats,
            int[] kinds,
            long worldTick
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.thermalDepositBatch(count, xs, ys, zs, heats, kinds, worldTick);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return ThermalFieldFallback.depositBatch(count, xs, ys, zs, heats, kinds, worldTick);
    }

    public static int thermalQueryBatch(
            int agentCount,
            double[] ax,
            double[] ay,
            double[] az,
            float[] aranges,
            double[] outTx,
            double[] outTy,
            double[] outTz,
            float[] outHeat,
            int[] outKind
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.thermalQueryBatch(agentCount, ax, ay, az, aranges, outTx, outTy, outTz, outHeat, outKind);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return ThermalFieldFallback.queryBatch(agentCount, ax, ay, az, aranges, outTx, outTy, outTz, outHeat, outKind);
    }

    public static void magneticReset() {
        MagneticFieldFallback.reset();
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.magneticReset();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    public static int magneticUpsertNode(
            double x,
            double y,
            double z,
            float strength,
            int polarity,
            float radius,
            long expiryTick
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.magneticUpsertNode(x, y, z, strength, polarity, radius, expiryTick);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return MagneticFieldFallback.upsertNode(x, y, z, strength, polarity, radius, expiryTick);
    }

    public static int magneticTickPrune(long worldTick) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.magneticTickPrune(worldTick);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return MagneticFieldFallback.pruneExpired(worldTick);
    }

    public static int magneticQueryBatch(
            int count,
            double[] ex,
            double[] ey,
            double[] ez,
            float[] ferricMass,
            float[] outFx,
            float[] outFy,
            float[] outFz,
            float[] outFlux,
            int[] outPolarity
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.magneticQueryBatch(count, ex, ey, ez, ferricMass, outFx, outFy, outFz, outFlux, outPolarity);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return MagneticFieldFallback.queryBatch(count, ex, ey, ez, ferricMass, outFx, outFy, outFz, outFlux, outPolarity);
    }

    // Voxel forms need the native core (there is no pure-Java fallback). A link error here only
    // disables the voxel forms, never the rest of the native bridge.
    private static volatile boolean voxelNativeBroken = false;

    public static boolean isVoxelSwarmAvailable() {
        return NativeLoader.isLoaded() && !voxelNativeBroken;
    }

    /** Skin UV layout (u, v, overlay du, overlay dv per voxel); returns voxel count or 0. */
    public static int voxelSwarmLayout(int[] outUvs) {
        if (!isVoxelSwarmAvailable() || outUvs == null) {
            return 0;
        }
        try {
            return SecretFireJni.voxelSwarmLayout(outUvs);
        } catch (UnsatisfiedLinkError e) {
            voxelNativeBroken = true;
            return 0;
        }
    }

    public static void voxelSwarmInit(int entityId, float playerX, float playerY, float playerZ, int[] skinRgb) {
        if (!isVoxelSwarmAvailable()) {
            return;
        }
        try {
            SecretFireJni.voxelSwarmInit(entityId, playerX, playerY, playerZ, skinRgb != null ? skinRgb : new int[0]);
        } catch (UnsatisfiedLinkError e) {
            voxelNativeBroken = true;
        }
    }

    public static void voxelSwarmSetBlockPalette(int entityId, int[] blockRgb) {
        if (!isVoxelSwarmAvailable()) {
            return;
        }
        try {
            SecretFireJni.voxelSwarmSetBlockPalette(entityId, blockRgb != null ? blockRgb : new int[0]);
        } catch (UnsatisfiedLinkError e) {
            voxelNativeBroken = true;
        }
    }

    public static int voxelSwarmStep(int entityId, float[] input, float[] outPacked) {
        if (!isVoxelSwarmAvailable() || input == null || outPacked == null) {
            return 0;
        }
        try {
            return SecretFireJni.voxelSwarmStep(entityId, input, outPacked);
        } catch (UnsatisfiedLinkError e) {
            voxelNativeBroken = true;
            return 0;
        }
    }

    public static void voxelSwarmImpact(int entityId, float strength) {
        if (!isVoxelSwarmAvailable()) {
            return;
        }
        try {
            SecretFireJni.voxelSwarmImpact(entityId, strength);
        } catch (UnsatisfiedLinkError e) {
            voxelNativeBroken = true;
        }
    }

    public static void voxelSwarmRemove(int entityId) {
        if (!isVoxelSwarmAvailable()) {
            return;
        }
        try {
            SecretFireJni.voxelSwarmRemove(entityId);
        } catch (UnsatisfiedLinkError e) {
            voxelNativeBroken = true;
        }
    }

    public static String getCosmicVow(String playerUuid) {
        if (NativeLoader.isLoaded()) {
            try {
                String vow = SecretFireJni.getCosmicVow(playerUuid);
                return vow != null ? vow : ""; // native returns null after a guarded panic
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return playerUuid != null ? FB_VOWS.getOrDefault(playerUuid, "") : "";
    }

    public static boolean isTyrantDefeated(String playerUuid) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.isTyrantDefeated(playerUuid);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return playerUuid != null && FB_TYRANT_DEFEATED.contains(playerUuid);
    }

    public static void setTyrantDefeated(String playerUuid, boolean defeated) {
        if (playerUuid == null || playerUuid.isBlank()) {
            return;
        }
        if (defeated) {
            FB_TYRANT_DEFEATED.add(playerUuid);
        } else {
            FB_TYRANT_DEFEATED.remove(playerUuid);
        }
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.setTyrantDefeated(playerUuid, defeated);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    public static boolean hasWhiteFlameGrace(String playerUuid, long worldTime) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.hasWhiteFlameGrace(playerUuid, worldTime);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return false;
    }

    public static int getStarIronForged(String playerUuid) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.getStarIronForged(playerUuid);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return 0;
    }

    public static boolean tryClaimOpeningMeteor() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.tryClaimOpeningMeteor();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_OPENING_METEOR_SEEN.compareAndSet(false, true);
    }

    public static boolean hasSeenOpeningMeteor() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.hasSeenOpeningMeteor();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_OPENING_METEOR_SEEN.get();
    }

    public static String onAltarRekindled(
            String dimension,
            int x,
            int y,
            int z,
            String playerUuid,
            long worldTime
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onAltarRekindled(dimension, x, y, z, playerUuid, worldTime);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "{}";
    }

    public static String getUnlockedRecordsJson() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.getUnlockedRecordsJson();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String pollEnvironmentalWhisper(
            String playerUuid,
            int lanternCharge,
            boolean isNight,
            boolean isStormy,
            long worldTime,
            boolean playerDiedCold,
            double px,
            double py,
            double pz
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.pollEnvironmentalWhisper(
                        playerUuid, lanternCharge, isNight, isStormy, worldTime, playerDiedCold, px, py, pz
                );
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static String tickSilenceEclipse(
            long worldTime,
            String playerUuid,
            int maxBondOnline,
            double px,
            double py,
            double pz
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.tickSilenceEclipse(worldTime, playerUuid, maxBondOnline, px, py, pz);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "{}";
    }

    public static String getSilenceEclipseState() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.getSilenceEclipseState();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "{}";
    }

    public static int getRekindledAltarCount() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.getRekindledAltarCount();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return 0;
    }

    public static boolean isSilenceEclipseCleared() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.isSilenceEclipseCleared();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return false;
    }

    public static String onTabletRead(int tabletId, String playerUuid) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onTabletRead(tabletId, playerUuid);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "{}";
    }

    public static String getDiscoveredTabletsJson() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.getDiscoveredTabletsJson();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "[]";
    }

    public static int getDiscoveredTabletCount() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.getDiscoveredTabletCount();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return 0;
    }

    public static boolean isWatchmanKilledBeforeTruth() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.isWatchmanKilledBeforeTruth();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return false;
    }

    public static boolean isWatchmanUnlockedViaTethers() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.isWatchmanUnlockedViaTethers();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return FB_WATCHMAN_UNLOCKED_VIA_TETHERS.get();
    }

    public static void setWatchmanUnlockedViaTethers(boolean unlocked) {
        FB_WATCHMAN_UNLOCKED_VIA_TETHERS.set(unlocked);
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.setWatchmanUnlockedViaTethers(unlocked);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    /**
     * Tells the Rust core whether this player carries a Yarık Mührü, the key that starts the
     * Ateşin İmtihanı finale. Called right before every Communion query.
     */
    public static void setPlayerHoldsRiftSeal(String playerUuid, boolean held) {
        if (NativeLoader.isLoaded()) {
            try {
                SecretFireJni.setPlayerHoldsRiftSeal(playerUuid, held);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
    }

    public static String getWatchmanFinalWhisper() {
        if (NativeLoader.isLoaded()) {
            try {
                String whisper = SecretFireJni.getWatchmanFinalWhisper();
                if (whisper != null && !whisper.isBlank()) {
                    return whisper;
                }
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return "⟦secretfire.tablet.t035⟧";
    }

    public static String getTabletSeekerNote(int tabletId) {
        if (NativeLoader.isLoaded()) {
            try {
                String note = SecretFireJni.getTabletSeekerNote(tabletId);
                if (note != null && !note.isBlank()) {
                    return note;
                }
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return switch (tabletId) {
            case 0 -> "⟦secretfire.tablet.t020⟧";
            case 1 -> "⟦secretfire.tablet.t021⟧";
            case 2 -> "⟦secretfire.tablet.t022⟧";
            case 3 -> "⟦secretfire.tablet.t023⟧";
            case 4 -> "⟦secretfire.tablet.t024⟧";
            case 5 -> "⟦secretfire.tablet.t025⟧";
            case 6 -> "⟦secretfire.tablet.t026⟧";
            default -> "";
        };
    }

    public static int onStructureHearthLit(
            String kind,
            String dimension,
            int x,
            int y,
            int z,
            String playerUuid
    ) {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.onStructureHearthLit(kind, dimension, x, y, z, playerUuid);
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return 0;
    }

    public static int getLitObservatoriesCount() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.getLitObservatoriesCount();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return 0;
    }

    public static int getLitFoundriesCount() {
        if (NativeLoader.isLoaded()) {
            try {
                return SecretFireJni.getLitFoundriesCount();
            } catch (UnsatisfiedLinkError e) {
                NativeLoader.markUnavailable(e);
            }
        }
        return 0;
    }

    public static TabletReadOutcome parseTabletRead(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return GSON.fromJson(json, TabletReadOutcome.class);
        } catch (Exception e) {
            return null;
        }
    }

    public static List<TabletEntry> parseTablets(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<TabletEntry> parsed = GSON.fromJson(json, new TypeToken<List<TabletEntry>>() {}.getType());
            return parsed != null ? parsed : List.of();
        } catch (Exception e) {
            return List.of();
        }
    }

    public static List<Integer> getDiscoveredTabletIds() {
        List<TabletEntry> entries = parseTablets(getDiscoveredTabletsJson());
        java.util.ArrayList<Integer> ids = new java.util.ArrayList<>(entries.size());
        for (TabletEntry entry : entries) {
            if (entry != null && entry.discovered) {
                ids.add(entry.id);
            }
        }
        return ids;
    }

    public static AltarRekindleOutcome parseAltarRekindle(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return GSON.fromJson(json, AltarRekindleOutcome.class);
        } catch (Exception e) {
            return null;
        }
    }

    public static List<RecordEntry> parseRecords(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<RecordEntry> parsed = GSON.fromJson(json, new TypeToken<List<RecordEntry>>() {}.getType());
            return parsed != null ? parsed : List.of();
        } catch (Exception e) {
            return List.of();
        }
    }

    public static List<Integer> getUnlockedRecordIds() {
        List<RecordEntry> records = parseRecords(getUnlockedRecordsJson());
        java.util.ArrayList<Integer> ids = new java.util.ArrayList<>(records.size());
        for (RecordEntry entry : records) {
            if (entry != null && entry.unlocked) {
                ids.add(entry.id);
            }
        }
        return ids;
    }

    public static EclipseTickOutcome parseEclipseTick(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return GSON.fromJson(json, EclipseTickOutcome.class);
        } catch (Exception e) {
            return null;
        }
    }

    public static EclipseStateSnapshot parseEclipseState(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return GSON.fromJson(json, EclipseStateSnapshot.class);
        } catch (Exception e) {
            return null;
        }
    }

    public static List<ModCommand> parseCommands(String json) {
        if (json == null || json.length() <= 2 || "[]".equals(json) || json.isBlank()) {
            return Collections.emptyList();
        }
        try {
            List<ModCommand> parsed = GSON.fromJson(json, CMD_LIST_TYPE);
            return parsed != null ? parsed : Collections.emptyList();
        } catch (RuntimeException e) {
            // Malformed native output must not crash the server tick that asked for it.
            SecretFireMod.LOGGER.warn("[SecretFire] Ignoring malformed native command list: {}", e.toString());
            return Collections.emptyList();
        }
    }

    public static final class AltarRekindleOutcome {
        public boolean newly_rekindled;
        public int record_id;
        public String keeper_title;
        public String subtitle;
        public int total_rekindled;
        public int bond_score;
        public List<ModCommand> commands;
    }

    public static final class RecordEntry {
        public int id;
        public String keeper_title;
        public String body;
        public boolean unlocked;
    }

    public static final class TabletReadOutcome {
        public boolean valid;
        public boolean newly_discovered;
        public int tablet_id;
        public int discovered_count;
        public boolean truth_awakened;
        public boolean remorse_triggered;
        public String title;
        public String location_label;
        public String body;
        public String seeker_note;
        public String subtitle;
        public int bond_score;
    }

    public static final class TabletEntry {
        public int id;
        public String title;
        public String location_label;
        public String body;
        public String seeker_note;
        public boolean discovered;
    }

    public static final class EclipseStateSnapshot {
        public String phase;
        public float silence_intensity;
        public boolean active;
        public boolean cleared;
        public int awakened_altars;
        public int required_altars;
        public int phase_ticks;
    }

    public static final class EclipseTickOutcome {
        public EclipseStateSnapshot state;
        public List<ModCommand> commands;
    }

    public static final class ModCommand {
        public String type;
        public String particle;
        public String sound;
        public String player_uuid;
        public String title;
        public String subtitle;
        public String display_text;
        public String ancient_name;
        public String sensory_tag;
        public String advancement;
        public String existing_vow;
        public String item_id;
        public int from_rgb;
        public int to_rgb;
        public float scale;
        public double x;
        public double y;
        public double z;
        public double vx;
        public double vy;
        public double vz;
        public double radius;
        public double knockback;
        public int fire_seconds;
        public float damage;
        public float intensity;
        public float volume;
        public float pitch;
        public int count;
        public int entity_id;
        public int fade_in;
        public int stay;
        public int fade_out;
        public int duration_ticks;
        public int bond_score;
        public int charge;
        public int delta;
        public double glow_radius;
        public double push_radius;
        public boolean active;
        public boolean close_screen;
        public boolean remote;
        public boolean open_communion_after;
    }
}
