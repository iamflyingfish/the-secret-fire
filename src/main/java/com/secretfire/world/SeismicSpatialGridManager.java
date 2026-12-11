package com.secretfire.world;

import com.secretfire.entity.SeismicHunterEntity;
import com.secretfire.item.SecretFireItems;
import com.secretfire.nativebridge.SecretFireBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Spatial hash-grid coordinator matching all sound/vibration emitters (audible moving players,
 * mining tremors, tectonic impacts, volcanic geysers) against active Seismic Hunters in a single
 * batched Rust JNI pass (with zero-allocation Java fallback).
 */
public final class SeismicSpatialGridManager {
    private static final double AI_FULL_RATE_RADIUS_SQ = 24.0 * 24.0;
    private static final float HUNTER_HEARING_RANGE = 24.0f;

    private static final class LevelGridState {
        final List<SeismicHunterEntity> hunters = new ArrayList<>(32);
        final List<SeismicHunterEntity> queryHunters = new ArrayList<>(32);

        double[] queuedX = new double[64];
        double[] queuedY = new double[64];
        double[] queuedZ = new double[64];
        float[] queuedRadius = new float[64];
        boolean[] queuedFromPlayer = new boolean[64];
        int queuedCount = 0;

        double[] hunterX = new double[64];
        double[] hunterY = new double[64];
        double[] hunterZ = new double[64];
        float[] hunterRange = new float[64];
        int[] matchedIdx = new int[64];

        double[] emitterX = new double[96];
        double[] emitterY = new double[96];
        double[] emitterZ = new double[96];
        float[] emitterRadius = new float[96];
        boolean[] emitterFromPlayer = new boolean[96];
        int emitterCount = 0;

        void ensureQueuedCap(int needed) {
            if (queuedX.length < needed) {
                int cap = Math.max(needed, queuedX.length * 2);
                queuedX = java.util.Arrays.copyOf(queuedX, cap);
                queuedY = java.util.Arrays.copyOf(queuedY, cap);
                queuedZ = java.util.Arrays.copyOf(queuedZ, cap);
                queuedRadius = java.util.Arrays.copyOf(queuedRadius, cap);
                queuedFromPlayer = java.util.Arrays.copyOf(queuedFromPlayer, cap);
            }
        }

        void ensureHunterCap(int needed) {
            if (hunterX.length < needed) {
                int cap = Math.max(needed, hunterX.length * 2);
                // Grows while hunters are being filled in: copy, or the first entries reset to (0, 0, 0).
                hunterX = java.util.Arrays.copyOf(hunterX, cap);
                hunterY = java.util.Arrays.copyOf(hunterY, cap);
                hunterZ = java.util.Arrays.copyOf(hunterZ, cap);
                hunterRange = java.util.Arrays.copyOf(hunterRange, cap);
                matchedIdx = java.util.Arrays.copyOf(matchedIdx, cap);
            }
        }

        void ensureEmitterCap(int needed) {
            if (emitterX.length < needed) {
                int cap = Math.max(needed, emitterX.length * 2);
                emitterX = java.util.Arrays.copyOf(emitterX, cap);
                emitterY = java.util.Arrays.copyOf(emitterY, cap);
                emitterZ = java.util.Arrays.copyOf(emitterZ, cap);
                emitterRadius = java.util.Arrays.copyOf(emitterRadius, cap);
                emitterFromPlayer = java.util.Arrays.copyOf(emitterFromPlayer, cap);
            }
        }

        void pushEmitter(double x, double y, double z, float radius, boolean fromPlayer) {
            int idx = emitterCount++;
            ensureEmitterCap(emitterCount);
            emitterX[idx] = x;
            emitterY[idx] = y;
            emitterZ[idx] = z;
            emitterRadius[idx] = radius;
            emitterFromPlayer[idx] = fromPlayer;
        }
    }

    private static final WeakHashMap<ServerLevel, LevelGridState> LEVEL_STATES = new WeakHashMap<>();

    private SeismicSpatialGridManager() {}

    public static void onLevelUnload(net.minecraft.server.MinecraftServer server, ServerLevel level) {
        LEVEL_STATES.remove(level);
    }

    public static void clearAll() {
        LEVEL_STATES.clear();
    }

    public static void trackHunter(ServerLevel level, SeismicHunterEntity hunter) {
        if (level == null || hunter == null) {
            return;
        }
        LevelGridState state = LEVEL_STATES.computeIfAbsent(level, k -> new LevelGridState());
        if (!state.hunters.contains(hunter)) {
            state.hunters.add(hunter);
        }
    }

    public static void enqueueVibration(ServerLevel level, double x, double y, double z, float radius, Player source) {
        if (level == null || radius <= 0.0f || SeismicHunterEntity.isThunderMasking(level)) {
            return;
        }
        if (source != null && (source.isCreative() || source.isSpectator())) {
            return;
        }
        LevelGridState state = LEVEL_STATES.computeIfAbsent(level, k -> new LevelGridState());
        int idx = state.queuedCount++;
        state.ensureQueuedCap(state.queuedCount);
        state.queuedX[idx] = x;
        state.queuedY[idx] = y;
        state.queuedZ[idx] = z;
        state.queuedRadius[idx] = radius;
        state.queuedFromPlayer[idx] = source != null;
    }

    public static void onLevelTick(ServerLevel level) {
        if (level == null) {
            return;
        }
        LevelGridState state = LEVEL_STATES.get(level);
        if (state == null) {
            return;
        }

        List<SeismicHunterEntity> tracked = state.hunters;
        if (tracked.isEmpty()) {
            state.queuedCount = 0;
            return;
        }

        long now = level.getGameTime();
        List<ServerPlayer> players = level.players();
        boolean thunderMasked = SeismicHunterEntity.isThunderMasking(level);

        // 1. Copy queued discrete vibrations into emitter array (zero-alloc)
        state.emitterCount = 0;
        if (!thunderMasked && state.queuedCount > 0) {
            for (int i = 0; i < state.queuedCount; i++) {
                state.pushEmitter(state.queuedX[i], state.queuedY[i], state.queuedZ[i], state.queuedRadius[i], state.queuedFromPlayer[i]);
            }
        }
        int discreteEmitterCount = state.emitterCount;
        state.queuedCount = 0;

        // 2. Evaluate player vibration emitters ONCE per player instead of O(hunters * players)
        if (!thunderMasked && !players.isEmpty()) {
            for (int i = 0; i < players.size(); i++) {
                ServerPlayer player = players.get(i);
                if (!player.isAlive() || player.isCreative() || player.isSpectator()) {
                    continue;
                }
                if (player.isCrouching() || player.isShiftKeyDown() || ThermalFieldManager.isHypothermicStealth(player)) {
                    continue;
                }
                Vec3 vel = player.getDeltaMovement();
                double horizSpeed = Math.hypot(vel.x, vel.z);
                int dampPieces = 0;
                if (player.getItemBySlot(EquipmentSlot.LEGS).is(SecretFireItems.THERMAL_LEGGINGS)) {
                    dampPieces++;
                }
                if (player.getItemBySlot(EquipmentSlot.FEET).is(SecretFireItems.THERMAL_BOOTS)) {
                    dampPieces++;
                }
                double walkThreshold = dampPieces > 0 ? 0.145 + dampPieces * 0.015 : 0.115;
                boolean loudAction = player.isSprinting() || !player.onGround() || horizSpeed > walkThreshold;
                if (!loudAction) {
                    continue;
                }
                float maxAudibleRange = (float) ((player.isSprinting() ? 18.0 : 13.5) - (dampPieces * 3.5));
                if (maxAudibleRange > 0.0f) {
                    state.pushEmitter(player.getX(), player.getY(), player.getZ(), maxAudibleRange, true);
                }
            }
        }

        // 3. Prune dead/removed hunters & batch active query slots (with >= 24m staggered AI sampling)
        state.queryHunters.clear();
        for (int i = tracked.size() - 1; i >= 0; i--) {
            SeismicHunterEntity hunter = tracked.get(i);
            if (!hunter.isAlive() || hunter.isRemoved() || hunter.level() != level) {
                int last = tracked.size() - 1;
                if (i != last) {
                    tracked.set(i, tracked.get(last));
                }
                tracked.remove(last);
                continue;
            }

            double minDistSq = Double.MAX_VALUE;
            double hx = hunter.getX();
            double hy = hunter.getY();
            double hz = hunter.getZ();
            for (int p = 0; p < players.size(); p++) {
                ServerPlayer sp = players.get(p);
                if (!sp.isAlive() || sp.isCreative() || sp.isSpectator()) {
                    continue;
                }
                double dx = sp.getX() - hx;
                double dy = sp.getY() - hy;
                double dz = sp.getZ() - hz;
                double d2 = dx * dx + dy * dy + dz * dz;
                if (d2 < minDistSq) {
                    minDistSq = d2;
                }
            }
            hunter.setCachedNearestPlayerDistSq(minDistSq);

            if (state.emitterCount <= 0) {
                hunter.clearAudibleDetectionThisTick();
                continue;
            }

            // Smart AI sampling: calm hunters beyond 24m check every 4 ticks unless a discrete impulse hit
            if (minDistSq > AI_FULL_RATE_RADIUS_SQ
                    && hunter.getBehaviorState() == SeismicHunterEntity.STATE_PROWL
                    && discreteEmitterCount == 0
                    && ((now + hunter.getId()) & 3L) != 0L) {
                continue;
            }

            int qi = state.queryHunters.size();
            state.queryHunters.add(hunter);
            state.ensureHunterCap(qi + 1);
            state.hunterX[qi] = hx;
            state.hunterY[qi] = hy;
            state.hunterZ[qi] = hz;
            state.hunterRange[qi] = HUNTER_HEARING_RANGE;
        }

        int qCount = state.queryHunters.size();
        if (qCount == 0 || state.emitterCount == 0) {
            return;
        }

        // 4. Single batched spatial hash-grid query in Rust core (or pure-Java fallback)
        SecretFireBridge.matchSeismicSpatialGrid(
                qCount,
                state.hunterX,
                state.hunterY,
                state.hunterZ,
                state.hunterRange,
                state.emitterCount,
                state.emitterX,
                state.emitterY,
                state.emitterZ,
                state.emitterRadius,
                state.matchedIdx
        );

        for (int i = 0; i < qCount; i++) {
            SeismicHunterEntity hunter = state.queryHunters.get(i);
            int match = state.matchedIdx[i];
            if (match >= 0 && match < state.emitterCount) {
                hunter.onSpatialVibrationMatched(
                        level,
                        state.emitterX[match],
                        state.emitterY[match],
                        state.emitterZ[match],
                        state.emitterFromPlayer[match]
                );
            } else {
                hunter.clearAudibleDetectionThisTick();
            }
        }
    }
}
