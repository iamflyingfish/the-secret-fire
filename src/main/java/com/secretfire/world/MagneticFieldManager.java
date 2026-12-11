package com.secretfire.world;

import com.secretfire.entity.FirstWatchmanEntity;
import com.secretfire.entity.PressureCrystalProjectile;
import com.secretfire.item.SecretFireItems;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.particle.SecretFireParticles;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Canlı Manyetosfer ve 3B Manyetik Fizik Yöneticisi (Planetary Magnetosphere & Ferric Physics):
 * Drives temporary Iron Sulfide Plate polarity coils (+1 ATTRACT / -1 REPEL), ferromagnetic armor
 * traversal, curving metal projectiles, First Watchman magnetic pinning, and Geomagnetic Aurora updrafts.
 */
public final class MagneticFieldManager {
    public static final int POLARITY_ATTRACT = 1;
    public static final int POLARITY_REPEL = -1;
    public static final int COIL_DURATION_TICKS = 300; // 15 seconds
    public static final float COIL_RADIUS = 11.0f;

    public static final TagKey<Item> FERROMAGNETIC_ARMOR_TAG = TagKey.create(
            Registries.ITEM,
            Identifier.fromNamespaceAndPath("secretfire", "ferromagnetic_armor")
    );

    private record ActiveCoil(double x, double y, double z, int polarity, long expiryTick) {}

    private static final List<ActiveCoil> ACTIVE_COILS = new CopyOnWriteArrayList<>();
    private static final Map<UUID, Long> WATCHMAN_PIN_COOLDOWN = new ConcurrentHashMap<>();

    private static final class QueryScratch {
        final double[] x = new double[1];
        final double[] y = new double[1];
        final double[] z = new double[1];
        final float[] m = new float[1];
        final float[] fx = new float[1];
        final float[] fy = new float[1];
        final float[] fz = new float[1];
        final float[] flux = new float[1];
        final int[] pol = new int[1];
    }

    private static final ThreadLocal<QueryScratch> TL_QUERY = ThreadLocal.withInitial(QueryScratch::new);

    private MagneticFieldManager() {}

    public static void clearAll() {
        ACTIVE_COILS.clear();
        WATCHMAN_PIN_COOLDOWN.clear();
        SecretFireBridge.magneticReset();
    }

    public static float computeFerromagneticFactor(LivingEntity entity) {
        if (entity == null) return 0.0f;
        float total = 0.0f;
        for (EquipmentSlot slot : new EquipmentSlot[]{
                EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
        }) {
            ItemStack st = entity.getItemBySlot(slot);
            if (st.isEmpty()) continue;
            if (isFerromagneticArmor(st)) {
                total += 0.25f;
            }
        }
        return Mth.clamp(total, 0.0f, 1.0f);
    }

    private static boolean isFerromagneticArmor(ItemStack st) {
        if (st.is(FERROMAGNETIC_ARMOR_TAG)) return true;
        return st.is(Items.IRON_HELMET) || st.is(Items.IRON_CHESTPLATE)
                || st.is(Items.IRON_LEGGINGS) || st.is(Items.IRON_BOOTS)
                || st.is(Items.CHAINMAIL_HELMET) || st.is(Items.CHAINMAIL_CHESTPLATE)
                || st.is(Items.CHAINMAIL_LEGGINGS) || st.is(Items.CHAINMAIL_BOOTS)
                || st.is(Items.NETHERITE_HELMET) || st.is(Items.NETHERITE_CHESTPLATE)
                || st.is(Items.NETHERITE_LEGGINGS) || st.is(Items.NETHERITE_BOOTS)
                || st.is(SecretFireItems.THERMAL_HELMET) || st.is(SecretFireItems.THERMAL_CHESTPLATE)
                || st.is(SecretFireItems.THERMAL_LEGGINGS) || st.is(SecretFireItems.THERMAL_BOOTS)
                || st.is(SecretFireItems.KINETIC_BOOTS) || st.is(SecretFireItems.SINGULARITY_AEGIS_CHESTPLATE);
    }

    public static void deployTemporaryCoil(ServerLevel level, BlockPos pos, int polarity, long now) {
        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 0.5;
        double cz = pos.getZ() + 0.5;
        long expiry = now + COIL_DURATION_TICKS;
        int pol = polarity < 0 ? POLARITY_REPEL : POLARITY_ATTRACT;
        SecretFireBridge.magneticUpsertNode(cx, cy, cz, 2.2f, pol, COIL_RADIUS, expiry);
        ACTIVE_COILS.removeIf(c -> (c.x - cx) * (c.x - cx) + (c.y - cy) * (c.y - cy) + (c.z - cz) * (c.z - cz) < 1.5);
        ACTIVE_COILS.add(new ActiveCoil(cx, cy, cz, pol, expiry));

        int rgb = pol > 0 ? 0xFFA73B : 0x4CE4FF;
        level.sendParticles(ColorParticleOption.create(SecretFireParticles.STAR_SPARK, rgb),
                cx, cy + 0.4, cz, 14, 0.35, 0.35, 0.35, 0.06);
        level.playSound(null, cx, cy, cz,
                SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.55f, pol > 0 ? 0.92f : 1.32f);
        com.secretfire.network.BossCombatFxPayload fx = new com.secretfire.network.BossCombatFxPayload(
                cx, cy, cz,
                com.secretfire.network.BossCombatFxPayload.EVENT_WHIP_CRACK,
                0.18f,
                0
        );
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(cx, cy, cz) <= 16.0 * 16.0) {
                net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(sp, fx);
            }
        }
    }

    public static float sampleMagneticFluxAt(double x, double y, double z) {
        QueryScratch q = TL_QUERY.get();
        q.x[0] = x; q.y[0] = y; q.z[0] = z; q.m[0] = 1.0f;
        SecretFireBridge.magneticQueryBatch(1, q.x, q.y, q.z, q.m, q.fx, q.fy, q.fz, q.flux, q.pol);
        return q.flux[0];
    }

    /**
     * One-shot underground natural magnetic ore density scan (zero per-tick cost) for Rift Scanner anomaly deflection.
     */
    public static float sampleNaturalOreFlux(ServerLevel level, BlockPos origin, int radius) {
        if (level == null || origin == null) return 0.0f;
        int r = Math.min(16, Math.max(4, radius));
        int found = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx += 2) {
            for (int dy = -r / 2; dy <= r / 2; dy += 2) {
                for (int dz = -r; dz <= r; dz += 2) {
                    cursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                    if (!level.isLoaded(cursor)) continue;
                    var bs = level.getBlockState(cursor);
                    if (bs.is(com.secretfire.block.SecretFireBlocks.HEAVY_CORE_ORE)
                            || bs.is(com.secretfire.block.SecretFireBlocks.EMBER_METEORITE)) {
                        found++;
                        if (found >= 8) return 1.0f;
                    }
                }
            }
        }
        return Mth.clamp(found / 8.0f, 0.0f, 1.0f);
    }

    public static void onLevelTick(ServerLevel level) {
        if (!DeadEarthEnvironmentManager.isDeadEarth(level)) {
            return;
        }
        long now = level.getGameTime();
        if ((now & 1L) != 0L) {
            return; // 10 Hz crisp physics cadence
        }

        ACTIVE_COILS.removeIf(c -> c.expiryTick <= now);
        SecretFireBridge.magneticTickPrune(now);
        if ((now & 127L) == 0L && !WATCHMAN_PIN_COOLDOWN.isEmpty()) {
            WATCHMAN_PIN_COOLDOWN.entrySet().removeIf(e -> e.getValue() <= now);
        }

        float auroraIntensity = DeadEarthNaturalPhenomenaManager.getCosmicAuroraIntensity(now);
        boolean auroraSurge = auroraIntensity > 0.25f;

        if (ACTIVE_COILS.isEmpty() && !auroraSurge) {
            return;
        }

        QueryScratch q = TL_QUERY.get();

        // 1. Visual flux rings & projectile curving + Watchman pinning around active coils
        for (ActiveCoil coil : ACTIVE_COILS) {
            if ((now % 6L) == 0L) {
                int rgb = coil.polarity > 0 ? 0xFFA73B : 0x4CE4FF;
                double ang = (now * 0.25) % (Math.PI * 2.0);
                double rx = coil.x + Math.cos(ang) * 0.75;
                double rz = coil.z + Math.sin(ang) * 0.75;
                level.sendParticles(ColorParticleOption.create(SecretFireParticles.GLOW_ORB, rgb),
                        rx, coil.y + 0.55, rz, 1, 0.02, 0.04, 0.02, 0.01);
            }

            AABB coilBox = new AABB(coil.x, coil.y, coil.z, coil.x, coil.y, coil.z).inflate(COIL_RADIUS);
            for (Projectile proj : level.getEntitiesOfClass(Projectile.class, coilBox)) {
                if (!(proj instanceof AbstractArrow) && !(proj instanceof PressureCrystalProjectile)) {
                    continue;
                }
                if (proj.onGround()) continue;
                q.x[0] = proj.getX(); q.y[0] = proj.getY(); q.z[0] = proj.getZ(); q.m[0] = 1.4f;
                if (SecretFireBridge.magneticQueryBatch(1, q.x, q.y, q.z, q.m, q.fx, q.fy, q.fz, q.flux, q.pol) > 0) {
                    Vec3 v = proj.getDeltaMovement();
                    proj.setDeltaMovement(v.x + q.fx[0] * 0.65, v.y + q.fy[0] * 0.65, v.z + q.fz[0] * 0.65);
                    proj.needsSync = true;
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                            proj.getX(), proj.getY(), proj.getZ(), 1, 0.04, 0.04, 0.04, 0.01);
                }
            }

            if (coil.polarity == POLARITY_REPEL) {
                AABB pinBox = new AABB(coil.x, coil.y, coil.z, coil.x, coil.y, coil.z).inflate(6.5);
                for (FirstWatchmanEntity watchman : level.getEntitiesOfClass(FirstWatchmanEntity.class, pinBox)) {
                    if (!watchman.isAlive() || watchman.isPetrifiedMonument() || watchman.isDormantVigil()) continue;
                    long cd = WATCHMAN_PIN_COOLDOWN.getOrDefault(watchman.getUUID(), 0L);
                    if (now >= cd) {
                        WATCHMAN_PIN_COOLDOWN.put(watchman.getUUID(), now + 160L);
                        watchman.applyMagneticPin(70);
                    }
                }
            }
        }

        // 2. Player ferromagnetic traversal + Geomagnetic Aurora magnetic updraft elevators
        for (ServerPlayer sp : level.players()) {
            if (sp.isSpectator() || sp.isCreative()) continue;
            float ferric = computeFerromagneticFactor(sp);
            if (ferric > 0.05f && !ACTIVE_COILS.isEmpty()) {
                q.x[0] = sp.getX(); q.y[0] = sp.getY() + 0.9; q.z[0] = sp.getZ(); q.m[0] = ferric;
                if (SecretFireBridge.magneticQueryBatch(1, q.x, q.y, q.z, q.m, q.fx, q.fy, q.fz, q.flux, q.pol) > 0
                        && q.flux[0] > 0.08f) {
                    Vec3 vel = sp.getDeltaMovement();
                    double ny = vel.y + q.fy[0];
                    // ATTRACT near wall gently arrests falling (wall-cling feel)
                    if (q.pol[0] == POLARITY_ATTRACT && vel.y < -0.08) {
                        ny = Math.max(vel.y * 0.55, -0.10);
                        sp.resetFallDistance();
                    } else if (q.pol[0] == POLARITY_REPEL) {
                        ny = Math.min(0.62, ny + 0.05 * ferric);
                        sp.resetFallDistance();
                    }
                    sp.setDeltaMovement(vel.x + q.fx[0], ny, vel.z + q.fz[0]);
                    sp.needsSync = true;
                    if ((now & 7L) == 0L) {
                        level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                                sp.getX(), sp.getY() + 0.9, sp.getZ(), 2, 0.35, 0.45, 0.35, 0.02);
                    }
                }
            }

            if (auroraSurge && ferric >= 0.25f) {
                boolean inMagneticCanyons = level.getBiome(sp.blockPosition())
                        .is(DeadEarthEnvironmentManager.MAGNETIC_CANYONS_BIOME_KEY);
                if (inMagneticCanyons && !sp.isShiftKeyDown() && sp.getDeltaMovement().y < 0.34) {
                    Vec3 vel = sp.getDeltaMovement();
                    double lift = 0.075 * ferric * auroraIntensity;
                    sp.setDeltaMovement(vel.x, Math.min(0.36, vel.y + lift), vel.z);
                    sp.resetFallDistance();
                    sp.needsSync = true;
                    if ((now % 6L) == 0L) {
                        level.sendParticles(ParticleTypes.END_ROD,
                                sp.getX(), sp.getY() + 0.1, sp.getZ(), 2, 0.35, 0.2, 0.35, 0.04);
                    }
                }
                if ((now % 4L) == 0L) {
                    AABB itemBox = sp.getBoundingBox().inflate(10.0);
                    for (ItemEntity ie : level.getEntitiesOfClass(ItemEntity.class, itemBox)) {
                        if (isFerromagneticArmor(ie.getItem())
                                || ie.getItem().is(SecretFireItems.IRON_SULFIDE_PLATE)
                                || ie.getItem().is(SecretFireItems.STAR_IRON_INGOT)
                                || ie.getItem().is(SecretFireItems.RAW_STAR_IRON)) {
                            Vec3 iv = ie.getDeltaMovement();
                            ie.setDeltaMovement(iv.x, Math.min(0.14, iv.y + 0.065), iv.z);
                            ie.needsSync = true;
                        }
                    }
                }
            }
        }
    }
}
