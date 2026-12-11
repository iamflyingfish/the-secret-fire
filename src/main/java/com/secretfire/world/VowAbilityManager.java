package com.secretfire.world;

import com.secretfire.item.StarIronSwordItem;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.SeekerPulsePayload;
import com.secretfire.network.WhisperSubtitlePayload;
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
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Executes vow-specific active & passive abilities:
 * - Koruyucu (protector): Passive Sanctuary ward around shielded/sword-bearing allies
 * - Arayici (seeker): Subterranean ore & hidden cache x-ray star pulse (20-block sphere)
 * - Gezgin (wanderer): Night/storm stride & automatic thermal updraft cushion on hard falls
 */
public final class VowAbilityManager {
    private static final long SEEKER_COOLDOWN_TICKS = 100L; // 5s
    private static final long WANDERER_UPDRAFT_COOLDOWN_TICKS = 160L; // 8s
    private static final int MAX_SEEKER_TARGETS = 6;

    private static final Map<UUID, Long> LAST_SEEKER_PULSE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_THERMAL_CUSHION = new ConcurrentHashMap<>();

    private VowAbilityManager() {
    }

    public static void clearAll() {
        LAST_SEEKER_PULSE.clear();
        LAST_THERMAL_CUSHION.clear();
    }

    public static void onPlayerDisconnect(UUID uuid) {
        if (uuid != null) {
            LAST_SEEKER_PULSE.remove(uuid);
            LAST_THERMAL_CUSHION.remove(uuid);
        }
    }

    public static void tick(ServerLevel level) {
        long worldTime = level.getGameTime();
        boolean darkOrStormy = level.isDarkOutside()
                || level.isRaining()
                || level.isThundering()
                || DeadEarthNaturalPhenomenaManager.isSulfurAshStormActive(level, worldTime);

        for (ServerPlayer player : java.util.List.copyOf(level.players())) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            String vow = SecretFireBridge.getCosmicVow(player.getUUID().toString());
            if (vow == null || vow.isEmpty()) {
                continue;
            }

            switch (vow) {
                case "protector" -> tickProtector(level, player, worldTime);
                case "wanderer" -> tickWanderer(level, player, worldTime, darkOrStormy);
                default -> {
                }
            }
        }
    }

    private static void tickProtector(ServerLevel level, ServerPlayer player, long worldTime) {
        if ((worldTime + player.getId()) % 40 != 0) {
            return;
        }
        boolean holdingWard = EmberShieldManager.isShieldActive(player)
                || (player.getMainHandItem().getItem() instanceof StarIronSwordItem && player.isShiftKeyDown());
        if (!holdingWard) {
            return;
        }
        ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFE082);
        ColorParticleOption ivorySpark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);

        // Ground-level Sanctuary ward ring silhouette around the Protector
        double px = player.getX();
        double py = player.getY() + 0.12;
        double pz = player.getZ();
        double phase = (worldTime * 0.06) % (Math.PI * 2.0);
        for (int i = 0; i < 16; i++) {
            double ang = phase + (i / 16.0) * Math.PI * 2.0;
            double rx = px + Math.cos(ang) * 2.35;
            double rz = pz + Math.sin(ang) * 2.35;
            level.sendParticles(gold, rx, py, rz, 0, -Math.sin(ang) * 0.02, 0.025, Math.cos(ang) * 0.02, 1.0);
            if ((i & 1) == 0) {
                level.sendParticles(ivorySpark, rx, py + 0.08, rz, 0, 0.0, 0.035, 0.0, 1.0);
            }
        }

        boolean healedOtherAlly = false;
        AABB box = player.getBoundingBox().inflate(4.5);
        for (LivingEntity nearby : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (!nearby.isAlive()) {
                continue;
            }
            boolean ally = nearby == player
                    || nearby instanceof Player
                    || nearby instanceof AbstractVillager
                    || (nearby instanceof TamableAnimal pet && pet.isTame());
            if (ally) {
                nearby.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 55, 0, true, false, false));
                if (nearby != player) {
                    healedOtherAlly = true;
                    double ay = nearby.getY() + nearby.getBbHeight() * 0.55;
                    for (int k = 0; k < 6; k++) {
                        double a = (k / 6.0) * Math.PI * 2.0 + phase;
                        level.sendParticles(gold, nearby.getX() + Math.cos(a) * 0.48, ay, nearby.getZ() + Math.sin(a) * 0.48,
                                0, 0.0, 0.04, 0.0, 1.0);
                    }
                }
            }
        }
        if (healedOtherAlly && ((worldTime + player.getId()) % 80 == 0)) {
            level.playSound(null, px, py + 0.8, pz, SecretFireSounds.SANCTUARY_PULSE, SoundSource.PLAYERS,
                    SecretFireSounds.varyVolume(level.getRandom(), 0.24f), SecretFireSounds.varyPitch(level.getRandom(), 1.04f));
        }
    }

    private static void tickWanderer(ServerLevel level, ServerPlayer player, long worldTime, boolean darkOrStormy) {
        if (darkOrStormy) {
            if ((worldTime + player.getId()) % 20 == 0) {
                player.addEffect(new MobEffectInstance(MobEffects.SPEED, 36, 0, true, false, false));
            }
            Vec3 vel = player.getDeltaMovement();
            double horizSq = vel.horizontalDistanceSqr();
            if ((worldTime + player.getId()) % 6 == 0 && player.onGround() && horizSq > 0.004) {
                double invLen = 1.0 / Math.sqrt(horizSq);
                double backX = -vel.x * invLen;
                double backZ = -vel.z * invLen;
                double sideSign = (((worldTime + player.getId()) / 6) & 1) == 0 ? -0.22 : 0.22;
                double sx = player.getX() + backX * 0.28 - backZ * sideSign;
                double sy = player.getY() + 0.08;
                double sz = player.getZ() + backZ * 0.28 + backX * sideSign;

                ColorParticleOption spark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFE082);
                ColorParticleOption ember = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
                level.sendParticles(spark, sx, sy + 0.04, sz, 0, backX * 0.04, 0.035, backZ * 0.04, 1.0);
                level.sendParticles(ember, sx, sy, sz, 1, 0.06, 0.02, 0.06, 0.008);
            }
        }

        // Thermal Updraft Cushion: catches steep drops smoothly with dual concentric ember rings
        double vy = player.getDeltaMovement().y;
        boolean triggerDrop = (player.isShiftKeyDown() && player.fallDistance >= 4.0f) || player.fallDistance >= 6.8f;
        if (!player.onGround() && !player.isInWater() && vy < -0.35 && triggerDrop) {
            UUID uuid = player.getUUID();
            Long prev = LAST_THERMAL_CUSHION.get(uuid);
            if (prev == null || worldTime - prev >= WANDERER_UPDRAFT_COOLDOWN_TICKS) {
                LAST_THERMAL_CUSHION.put(uuid, worldTime);
                player.fallDistance = player.fallDistance * 0.28f;
                player.push(0.0, 0.40, 0.0);
                player.needsSync = true;

                ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
                ColorParticleOption ivory = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
                double px = player.getX();
                double py = player.getY() + 0.15;
                double pz = player.getZ();
                for (int i = 0; i < 18; i++) {
                    double ang = (i / 18.0) * Math.PI * 2.0;
                    double vx = Math.cos(ang) * 0.18;
                    double vz = Math.sin(ang) * 0.18;
                    level.sendParticles(gold, px, py, pz, 0, vx, 0.09, vz, 1.0);
                    level.sendParticles(ivory, px + vx * 1.4, py + 0.06, pz + vz * 1.4, 0, -vz * 0.28, 0.14, vx * 0.28, 1.0);
                    level.sendParticles(ParticleTypes.FLAME, px + vx * 2.5, py, pz + vz * 2.5, 0, vx * 0.55, 0.06, vz * 0.55, 1.0);
                }
                level.playSound(null, px, py, pz, SecretFireSounds.SANCTUARY_PULSE, SoundSource.PLAYERS,
                        SecretFireSounds.varyVolume(level.getRandom(), 0.38f),
                        SecretFireSounds.varyPitch(level.getRandom(), 0.94f));
            }
        }
    }

    /**
     * Triggers Seeker's subterranean ore/cache pulse and sends highlighting beacons to the player.
     * Returns true if off cooldown and targets were found (or cooldown elapsed).
     */
    public static boolean triggerSeekerOrePulse(ServerLevel level, ServerPlayer player, int radius) {
        if (level == null || player == null) {
            return false;
        }
        long now = level.getGameTime();
        Long prev = LAST_SEEKER_PULSE.get(player.getUUID());
        if (prev != null && now - prev < SEEKER_COOLDOWN_TICKS) {
            return false;
        }
        LAST_SEEKER_PULSE.put(player.getUUID(), now);

        BlockPos center = player.blockPosition();
        List<FoundTarget> found = new ArrayList<>();
        int rSq = radius * radius;
        int minY = Math.max(level.getMinY(), center.getY() - radius);
        int maxY = Math.min(level.getMaxY() - 1, center.getY() + radius);
        int minChunkX = (center.getX() - radius) >> 4;
        int maxChunkX = (center.getX() + radius) >> 4;
        int minChunkZ = (center.getZ() - radius) >> 4;
        int maxChunkZ = (center.getZ() + radius) >> 4;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            int cxMin = Math.max(center.getX() - radius, cx << 4);
            int cxMax = Math.min(center.getX() + radius, (cx << 4) + 15);
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                int czMin = Math.max(center.getZ() - radius, cz << 4);
                int czMax = Math.min(center.getZ() + radius, (cz << 4) + 15);
                var chunk = level.getChunk(cx, cz);
                var sections = chunk.getSections();
                int minSec = Math.max(0, chunk.getSectionIndex(minY));
                int maxSec = Math.min(sections.length - 1, chunk.getSectionIndex(maxY));

                for (int secIdx = minSec; secIdx <= maxSec; secIdx++) {
                    var section = sections[secIdx];
                    if (section == null || section.hasOnlyAir() || !section.maybeHas(VowAbilityManager::isSeekerValuableBlock)) {
                        continue;
                    }
                    int secBaseY = chunk.getSectionYFromSectionIndex(secIdx) << 4;
                    int syMin = Math.max(minY, secBaseY);
                    int syMax = Math.min(maxY, secBaseY + 15);
                    for (int x = cxMin; x <= cxMax; x++) {
                        int dx = x - center.getX();
                        int dx2 = dx * dx;
                        if (dx2 > rSq) continue;
                        for (int z = czMin; z <= czMax; z++) {
                            int dz = z - center.getZ();
                            int xz2 = dx2 + dz * dz;
                            if (xz2 > rSq) continue;
                            for (int y = syMin; y <= syMax; y++) {
                                int dy = y - center.getY();
                                int d2 = xz2 + dy * dy;
                                if (d2 > rSq) continue;
                                BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
                                if (isSeekerValuableBlock(state)) {
                                    found.add(new FoundTarget(new BlockPos(x, y, z), d2));
                                }
                            }
                        }
                    }
                }
            }
        }

        found.sort(Comparator.comparingInt(a -> a.distSq));
        List<BlockPos> targets = new ArrayList<>(MAX_SEEKER_TARGETS);
        for (int i = 0; i < Math.min(MAX_SEEKER_TARGETS, found.size()); i++) {
            targets.add(found.get(i).pos);
        }

        if (targets.isEmpty()) {
            ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                    "⟦secretfire.world.t113⟧",
                    6, 32, 14, false
            ));
            return false;
        }

        ServerPlayNetworking.send(player, new SeekerPulsePayload(targets, 100));
        ColorParticleOption spark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption amberMote = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFE082);
        double ox = player.getX();
        double oy = player.getY() + 1.05;
        double oz = player.getZ();
        for (int i = 0; i < 14; i++) {
            double ang = (i / 14.0) * Math.PI * 2.0;
            level.sendParticles(spark, ox + Math.cos(ang) * 0.45, oy, oz + Math.sin(ang) * 0.45,
                    0, Math.cos(ang) * 0.16, 0.02, Math.sin(ang) * 0.16, 1.0);
        }
        // Directional starlight seeker mote threads pointing toward each discovered vein/cache
        for (BlockPos targetPos : targets) {
            double dx = (targetPos.getX() + 0.5) - ox;
            double dy = (targetPos.getY() + 0.5) - oy;
            double dz = (targetPos.getZ() + 0.5) - oz;
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist < 0.05) {
                continue;
            }
            double nx = dx / dist;
            double ny = dy / dist;
            double nz = dz / dist;
            double reach = Math.min(2.8, dist * 0.65);
            for (int step = 1; step <= 5; step++) {
                double d = (step / 5.0) * reach;
                ColorParticleOption opt = (step <= 2) ? spark : amberMote;
                level.sendParticles(opt, ox + nx * d, oy + ny * d, oz + nz * d,
                        0, nx * 0.14, ny * 0.14, nz * 0.14, 1.0);
            }
        }
        level.playSound(null, ox, oy, oz,
                SecretFireSounds.COMPASS_PULSE, SoundSource.PLAYERS, 0.54f, 0.96f);
        return true;
    }

    private static boolean isSeekerValuableBlock(BlockState state) {
        return state.is(Blocks.DIAMOND_ORE)
                || state.is(Blocks.DEEPSLATE_DIAMOND_ORE)
                || state.is(Blocks.ANCIENT_DEBRIS)
                || state.is(Blocks.EMERALD_ORE)
                || state.is(Blocks.DEEPSLATE_EMERALD_ORE)
                || state.is(Blocks.GOLD_ORE)
                || state.is(Blocks.DEEPSLATE_GOLD_ORE)
                || state.is(Blocks.SPAWNER)
                || state.is(Blocks.CHEST);
    }

    private record FoundTarget(BlockPos pos, int distSq) {
    }
}
