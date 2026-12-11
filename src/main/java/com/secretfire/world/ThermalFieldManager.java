package com.secretfire.world;

import com.secretfire.block.FieldHeaterBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.entity.EmberKnightBossEntity;
import com.secretfire.entity.FirstWatchmanEntity;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.nativebridge.SecretFireBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Iterator;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Canlı 3B Termal Alan Yöneticisi (Thermotropic AI):
 * Feeds decaying 2x2x2 voxel heat trails, lit Field Heater decoys, and thermal flashes
 * into rust-core/src/thermal_field.rs at 5 Hz (every 4 ticks) with zero-allocation scratch buffers.
 */
public final class ThermalFieldManager {
    public static final int SOURCE_TRAIL = 0;
    public static final int SOURCE_PLAYER_HOT = 1;
    public static final int SOURCE_HEATER_DECOY = 2;
    public static final int SOURCE_THERMAL_FLASH = 3;

    public static final float STEALTH_SIGNATURE_THRESHOLD = 0.22f;
    private static final float DECAY_FACTOR_4T = 0.968f; // ~25s half/fade window at 4-tick cadence
    private static final int MAX_BATCH = 256;

    /** Per dimension: one shared set let a Dead Earth tick drop Overworld heaters at the same coordinates. */
    private static final java.util.Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, Set<BlockPos>> LIT_HEATERS =
            new ConcurrentHashMap<>();
    private static final ThreadLocal<BlockPos.MutableBlockPos> TL_FORGE_CURSOR =
            ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);
    private static final double[] DEP_X = new double[MAX_BATCH];
    private static final double[] DEP_Y = new double[MAX_BATCH];
    private static final double[] DEP_Z = new double[MAX_BATCH];
    private static final float[] DEP_HEAT = new float[MAX_BATCH];
    private static final int[] DEP_KIND = new int[MAX_BATCH];

    private static final class QueryScratch {
        final double[] ax = new double[1];
        final double[] ay = new double[1];
        final double[] az = new double[1];
        final float[] ar = new float[1];
        final double[] tx = new double[1];
        final double[] ty = new double[1];
        final double[] tz = new double[1];
        final float[] heat = new float[1];
        final int[] kind = new int[1];
    }

    private static final ThreadLocal<QueryScratch> TL_QUERY = ThreadLocal.withInitial(QueryScratch::new);

    public static final class ThermalReading {
        public double x, y, z;
        public float heat;
        public int kind = -1;

        public boolean found() {
            return kind >= 0 && heat > 0.04f;
        }
    }

    private ThermalFieldManager() {}

    public static void clearAll() {
        LIT_HEATERS.clear();
        SecretFireBridge.thermalReset();
    }

    private static Set<BlockPos> heatersIn(net.minecraft.world.level.Level level) {
        return LIT_HEATERS.computeIfAbsent(level.dimension(), key -> ConcurrentHashMap.newKeySet());
    }

    public static void registerLitHeater(net.minecraft.world.level.Level level, BlockPos pos) {
        if (level != null && pos != null && !level.isClientSide()) {
            heatersIn(level).add(pos.immutable());
        }
    }

    public static void unregisterHeater(net.minecraft.world.level.Level level, BlockPos pos) {
        if (level != null && pos != null) {
            Set<BlockPos> set = LIT_HEATERS.get(level.dimension());
            if (set != null) {
                set.remove(pos);
            }
        }
    }

    /**
     * Computes player's live thermal signature in [0.05 .. 1.0].
     * Shuttering Ember Lantern + crouching while chill rises drops signature below 0.22 (Hypothermic Stealth).
     */
    public static float computePlayerThermalSignature(Player player) {
        if (player == null) return 0.5f;
        float sig = 0.36f;

        boolean hasOpenLantern = hasOpenChargedLantern(player);
        if (hasOpenLantern) sig += 0.44f;
        if (DeadEarthEnvironmentManager.hasActiveChemicalHeatPack(player.level(), player)) sig += 0.38f;
        if (DeadEarthEnvironmentManager.hasActiveThermalStabilizer(player)) sig += 0.18f;
        if (DeadEarthEnvironmentManager.hasSingularityWarmth(player)) sig += 0.24f;

        ItemStack main = player.getMainHandItem();
        if (main.is(SecretFireItems.THERMIC_CUTTER) || main.is(SecretFireItems.CINDER_GREATSWORD)) {
            sig += 0.28f;
        }
        if (isColdStealthLanternShuttered(player)) {
            sig -= 0.16f;
        }
        if (player.isSprinting()) {
            sig += 0.28f;
        } else if (player.isCrouching()) {
            sig -= 0.20f;
        }

        int chill = DeadEarthEnvironmentManager.getChillExposure(player);
        if (!hasOpenLantern && chill > 0) {
            sig -= Math.min(0.45f, (chill / 320.0f) * 0.45f);
        }
        return Mth.clamp(sig, 0.05f, 1.0f);
    }

    public static boolean isColdStealthLanternShuttered(Player player) {
        if (player == null || hasOpenChargedLantern(player)) {
            return false;
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.getItem() instanceof EmberLanternItem && EmberLanternItem.isShuttered(st)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isHypothermicStealth(Player player) {
        return computePlayerThermalSignature(player) <= STEALTH_SIGNATURE_THRESHOLD;
    }

    /**
     * Client-safe hypothermic stealth check using synced client chill level [0..1],
     * avoiding server-only CHILL_EXPOSURE map reads on dedicated multiplayer servers.
     */
    public static boolean isClientHypothermicStealth(Player player, float smoothedChill01) {
        if (player == null) return false;
        float sig = 0.36f;
        boolean hasOpenLantern = hasOpenChargedLantern(player);
        if (hasOpenLantern) sig += 0.44f;
        if (DeadEarthEnvironmentManager.hasActiveThermalStabilizer(player)) sig += 0.18f;
        if (DeadEarthEnvironmentManager.hasSingularityWarmth(player)) sig += 0.24f;
        ItemStack main = player.getMainHandItem();
        if (main.is(SecretFireItems.THERMIC_CUTTER) || main.is(SecretFireItems.CINDER_GREATSWORD)) {
            sig += 0.28f;
        }
        if (isColdStealthLanternShuttered(player)) {
            sig -= 0.16f;
        }
        if (player.isSprinting()) {
            sig += 0.28f;
        } else if (player.isCrouching()) {
            sig -= 0.20f;
        }
        if (!hasOpenLantern && smoothedChill01 > 0.0f) {
            sig -= Math.min(0.45f, Mth.clamp(smoothedChill01, 0.0f, 1.0f) * 0.45f);
        }
        return Mth.clamp(sig, 0.05f, 1.0f) <= STEALTH_SIGNATURE_THRESHOLD;
    }

    private static boolean hasOpenChargedLantern(Player player) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.getItem() instanceof EmberLanternItem
                    && EmberLanternItem.getCharge(st) > 0
                    && !EmberLanternItem.isShuttered(st)) {
                return true;
            }
        }
        return false;
    }

    public static void onLevelTick(ServerLevel level) {
        if (!DeadEarthEnvironmentManager.isDeadEarth(level)) {
            // Lit heaters also feed Overworld forges and sanctuary warmth.
            onForgeBoostTick(level);
            return;
        }
        onForgeBoostTick(level);
        long tick = level.getGameTime();
        if ((tick & 3L) != 0L) {
            return;
        }

        int count = 0;
        for (ServerPlayer sp : level.players()) {
            if (sp.isSpectator() || count >= MAX_BATCH) continue;
            float sig = computePlayerThermalSignature(sp);
            if (sig > 0.14f) {
                DEP_X[count] = sp.getX();
                DEP_Y[count] = sp.getY() + 0.9;
                DEP_Z[count] = sp.getZ();
                DEP_HEAT[count] = sig * (sp.isSprinting() ? 1.25f : 1.0f);
                DEP_KIND[count] = sig >= 0.60f ? SOURCE_PLAYER_HOT : SOURCE_TRAIL;
                count++;

                // Subtle frost-melt steam wisp on hot trails so players visually read their own heat footprint
                if (sig >= 0.58f && (tick % 12L == 0L)) {
                    level.sendParticles(
                            ParticleTypes.WHITE_ASH,
                            sp.getX(), sp.getY() + 0.35, sp.getZ(),
                            2, 0.18, 0.12, 0.18, 0.01
                    );
                }
            }
        }

        Iterator<BlockPos> it = heatersIn(level).iterator();
        while (it.hasNext() && count < MAX_BATCH) {
            BlockPos pos = it.next();
            if (!level.isLoaded(pos)) continue;
            BlockState bs = level.getBlockState(pos);
            if (!bs.is(SecretFireBlocks.FIELD_HEATER) || !bs.getValue(FieldHeaterBlock.LIT)) {
                it.remove();
                continue;
            }
            boolean insulated = bs.hasProperty(FieldHeaterBlock.INSULATED) && bs.getValue(FieldHeaterBlock.INSULATED);
            DEP_X[count] = pos.getX() + 0.5;
            DEP_Y[count] = pos.getY() + 0.6;
            DEP_Z[count] = pos.getZ() + 0.5;
            DEP_HEAT[count] = insulated ? 2.20f : 1.85f;
            DEP_KIND[count] = SOURCE_HEATER_DECOY;
            count++;
        }

        if (count > 0) {
            SecretFireBridge.thermalDepositBatch(count, DEP_X, DEP_Y, DEP_Z, DEP_HEAT, DEP_KIND, tick);
        }
        SecretFireBridge.thermalTickDecay(tick, DECAY_FACTOR_4T);
    }

    /**
     * Living Hearth: a lit + insulated Field Heater superheats the 3x3x3 furnaces around it.
     * One extra furnace tick every other game tick = a smooth, exact +50% smelt speed, no bursts.
     */
    private static void onForgeBoostTick(ServerLevel level) {
        if (!com.secretfire.config.SecretFireConfig.get().enableOverworldForgeBoost) {
            return;
        }
        Set<BlockPos> heaters = LIT_HEATERS.get(level.dimension());
        if (heaters == null || heaters.isEmpty()) {
            return;
        }
        long tick = level.getGameTime();
        // Skip odd ticks: each lit furnace is then served twice per two ticks (an exact +50% smelt rate).
        if ((tick & 1L) != 0L) {
            return;
        }
        boolean extraServe = true;
        for (BlockPos heaterPos : heaters) {
            if (!level.isLoaded(heaterPos)) {
                continue;
            }
            BlockState heaterState = level.getBlockState(heaterPos);
            if (!heaterState.is(SecretFireBlocks.FIELD_HEATER) || !heaterState.getValue(FieldHeaterBlock.LIT)) {
                continue;
            }
            if (!heaterState.getValue(FieldHeaterBlock.INSULATED)) {
                continue;
            }
            int boosted = boostNearbyFurnaces(level, heaterPos, extraServe);
            if (boosted > 0 && (tick % 20L) == 0L) {
                level.sendParticles(ParticleTypes.SMALL_FLAME,
                        heaterPos.getX() + 0.5, heaterPos.getY() + 0.95, heaterPos.getZ() + 0.5,
                        2, 0.22, 0.10, 0.22, 0.01);
            }
        }
    }

    private static int boostNearbyFurnaces(ServerLevel level, BlockPos heaterPos, boolean extraServe) {
        int boosted = 0;
        BlockPos.MutableBlockPos cursor = TL_FORGE_CURSOR.get();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    cursor.set(heaterPos.getX() + dx, heaterPos.getY() + dy, heaterPos.getZ() + dz);
                    if (!level.isLoaded(cursor)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(cursor);
                    if (!state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT)
                            || !state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT)) {
                        continue;
                    }
                    var be = level.getBlockEntity(cursor);
                    if (!(be instanceof net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity furnace)) {
                        continue;
                    }
                    if (extraServe) {
                        // Server-game-tick driven; guarded internally by AbstractFurnaceBlockEntity.
                        net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity.serverTick(
                                level, cursor.immutable(), state, furnace);
                    }
                    fumeUp(level, cursor);
                    boosted++;
                }
            }
        }
        return boosted;
    }

    private static void fumeUp(ServerLevel level, BlockPos.MutableBlockPos furnacePos) {
        if ((level.getGameTime() % 20L) != 0L) {
            return;
        }
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                furnacePos.getX() + 0.5, furnacePos.getY() + 1.05, furnacePos.getZ() + 0.5,
                1, 0.12, 0.02, 0.12, 0.004);
    }

    public static boolean queryBestHeatFor(Entity entity, float range, ThermalReading out) {        if (entity == null || out == null) return false;
        QueryScratch q = TL_QUERY.get();
        q.ax[0] = entity.getX();
        q.ay[0] = entity.getY() + entity.getBbHeight() * 0.5;
        q.az[0] = entity.getZ();
        q.ar[0] = range;
        int hits = SecretFireBridge.thermalQueryBatch(1, q.ax, q.ay, q.az, q.ar, q.tx, q.ty, q.tz, q.heat, q.kind);
        out.x = q.tx[0];
        out.y = q.ty[0];
        out.z = q.tz[0];
        out.heat = q.heat[0];
        out.kind = hits > 0 ? q.kind[0] : -1;
        return out.found();
    }

    /**
     * Exothermic thermal flash (Chemical Heat Pack / Shield discharge):
     * Deposits a blinding 2.8 heat spike and thermally blinds nearby bosses for 60 ticks.
     */
    public static void triggerThermalFlash(ServerLevel level, Vec3 origin, float radius) {
        if (level == null || origin == null) return;
        DEP_X[0] = origin.x;
        DEP_Y[0] = origin.y;
        DEP_Z[0] = origin.z;
        DEP_HEAT[0] = 2.8f;
        DEP_KIND[0] = SOURCE_THERMAL_FLASH;
        SecretFireBridge.thermalDepositBatch(1, DEP_X, DEP_Y, DEP_Z, DEP_HEAT, DEP_KIND, level.getGameTime());

        AABB box = new AABB(origin, origin).inflate(radius);
        for (LivingEntity ent : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (ent instanceof EmberKnightBossEntity boss) {
                boss.applyThermalBlind(60, origin);
            } else if (ent instanceof FirstWatchmanEntity watchman) {
                watchman.applyThermalBlind(65, origin);
            }
        }
        level.playSound(null, origin.x, origin.y, origin.z,
                SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.55f, 1.35f);
        for (int i = 0; i < 12; i++) {
            double ang = (i / 12.0) * Math.PI * 2.0;
            level.sendParticles(ParticleTypes.FLAME,
                    origin.x + Math.cos(ang) * 0.6, origin.y, origin.z + Math.sin(ang) * 0.6,
                    0, Math.cos(ang) * 0.28, 0.04, Math.sin(ang) * 0.28, 1.0);
        }
        com.secretfire.network.BossCombatFxPayload fx = new com.secretfire.network.BossCombatFxPayload(
                origin.x, origin.y, origin.z,
                com.secretfire.network.BossCombatFxPayload.EVENT_WIDE_CLEAVE,
                0.42f,
                0
        );
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(origin) <= 24.0 * 24.0) {
                net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(sp, fx);
            }
        }
    }
}
