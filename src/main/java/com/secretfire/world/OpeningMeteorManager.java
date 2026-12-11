package com.secretfire.world;

import com.secretfire.SecretFireMod;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.MeteorImpactPayload;
import com.secretfire.network.OpeningMeteorPayload;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.WeatherData;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates the one-time world-opening apocalyptic meteor strike:
 * - Waits ~3.0s after first player join so terrain and sky finish loading
 * - Launches a proportionate 7.0-block-radius (~14 blocks across) meteoroid from deep outer space (~420 blocks) over 44.0s
 * - Triggers the upper-atmosphere critical airburst detonation at ~21.5s while stripping off the rock crust into a 2.25-block core
 * - Carves a scarred crater bowl + staggered zero-lag r=16 blast devastation at t=44.0s with Gizli Ates burning on a
 *   central pedestal, organic scorched footprints, and automatic awakening upon player arrival
 */
public final class OpeningMeteorManager {
    private static final int JOIN_DELAY_TICKS = 90;
    private static final long FRESH_WORLD_MAX_TICKS = 6000L; // first 5 minutes of a new world
    private static final int TOTAL_DESCENT_TICKS = 880; // 44.0 seconds deep-space emergence, atmospheric airburst & supersonic core plunge
    private static final float INITIAL_RADIUS = 7.0f;
    private static final float FINAL_RADIUS = 2.25f;
    private static final int PLUME_DURATION_TICKS = 1800; // 90 seconds post-awakening plume fadeout
    private static final int MAX_AWAITING_PLUME_TICKS = 18000; // Keep unawakened crater trail & auto-awaken active up to 15 min
    private static final int LINGERING_AFTERMATH_TICKS = 260; // 13 seconds lingering thin ash & spark cooling trace
    private static final int TRAIL_INTERVAL_TICKS = 2;
    private static final double AUTO_AWAKEN_RADIUS_SQ = 5.8 * 5.8;
    private static final double TRAIL_MIN_DIST_SQ = 4.2 * 4.2;
    private static final double TRAIL_MAX_DIST_SQ = 160.0 * 160.0;
    private static final double TRAIL_MAX_REACH = 48.0;
    private static final double BEACON_MAX_HEIGHT = 32.0;
    private static final double IMPACT_SYNC_RANGE_SQ = 450.0 * 450.0;
    private static final float[] BLAST_RING_RADII = {8.5f, 11.5f, 14.5f, 17.5f, 20.5f, 23.5f, 26.0f};

    private static final Map<UUID, Integer> PENDING_TRIGGERS = new ConcurrentHashMap<>();
    private static final Set<UUID> FIRST_SPAWN_ALIGNED = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Long> CINEMATIC_PROTECTED = new ConcurrentHashMap<>();
    private static final List<ActiveStrike> ACTIVE_STRIKES = new ArrayList<>();
    private static final List<OuterBlastWave> OUTER_BLAST_WAVES = new ArrayList<>();
    private static final List<CraterPlume> CRATER_PLUMES = new ArrayList<>();
    private static final Set<BlockPos> AWAITING_CRATER_FIRES = ConcurrentHashMap.newKeySet();

    private OpeningMeteorManager() {
    }

    public static void clearAll() {
        PENDING_TRIGGERS.clear();
        FIRST_SPAWN_ALIGNED.clear();
        CINEMATIC_PROTECTED.clear();
        ACTIVE_STRIKES.clear();
        OUTER_BLAST_WAVES.clear();
        CRATER_PLUMES.clear();
        AWAITING_CRATER_FIRES.clear();
    }

    /** FIRST_SPAWN_ALIGNED stays: removing it would relocate a player again when they rejoin a fresh world. */
    public static void clearPlayer(UUID playerUuid) {
        if (playerUuid != null) {
            PENDING_TRIGGERS.remove(playerUuid);
            CINEMATIC_PROTECTED.remove(playerUuid);
        }
    }

    public static boolean isInvulnerable(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || CINEMATIC_PROTECTED.isEmpty()) {
            return false;
        }
        Long untilTick = CINEMATIC_PROTECTED.get(player.getUUID());
        if (untilTick == null) {
            return false;
        }
        if (player.level().getGameTime() > untilTick || !player.isAlive()) {
            CINEMATIC_PROTECTED.remove(player.getUUID());
            return false;
        }
        return true;
    }

    public static void onPlayerJoin(ServerPlayer player) {
        if (player == null || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        if (level.dimension() != Level.OVERWORLD) {
            return;
        }
        if (!SecretFireBridge.hasSeenOpeningMeteor() && ACTIVE_STRIKES.isEmpty()) {
            // Only stage the opening (clear sky, open-meadow spawn) in a brand-new world.
            // In a world that was already played before the mod was added, never move the
            // player, the world spawn or the weather: the meteor simply falls near them.
            if (level.getGameTime() < FRESH_WORLD_MAX_TICKS) {
                ensureClearOpeningWeather(level);
                if (FIRST_SPAWN_ALIGNED.add(player.getUUID())) {
                    relocateFirstJoinToOpenMeadow(level, player);
                }
            }
            PENDING_TRIGGERS.putIfAbsent(player.getUUID(), JOIN_DELAY_TICKS);
        }
    }

    public static boolean consumeAwaitingCraterFire(BlockPos firePos) {
        return firePos != null && AWAITING_CRATER_FIRES.remove(firePos);
    }

    public static void onWorldTick(ServerLevel level) {
        if (level == null || level.dimension() != Level.OVERWORLD) {
            return;
        }

        if (!PENDING_TRIGGERS.isEmpty()) {
            Iterator<Map.Entry<UUID, Integer>> it = PENDING_TRIGGERS.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, Integer> entry = it.next();
                ServerPlayer player = level.getServer().getPlayerList().getPlayer(entry.getKey());
                if (player == null || !player.isAlive() || player.level() != level) {
                    it.remove();
                    continue;
                }
                int rem = entry.getValue() - 1;
                if (rem <= 0) {
                    it.remove();
                    // ACTIVE_STRIKES is the in-flight lock; the persistent claim is made on impact, so a
                    // server stop or unloaded crater chunk mid-descent no longer skips the opening for good.
                    if (ACTIVE_STRIKES.isEmpty() && !SecretFireBridge.hasSeenOpeningMeteor()) {
                        forceTrigger(level, player);
                    }
                    PENDING_TRIGGERS.clear();
                    break;
                } else {
                    entry.setValue(rem);
                }
            }
        }

        tickActiveStrikes(level);
        tickOuterBlastWaves(level);
        tickCraterPlumes(level);
    }

    public static boolean forceTrigger(ServerLevel level, ServerPlayer focusPlayer) {
        if (level == null || focusPlayer == null) {
            return false;
        }
        ensureClearOpeningWeather(level);

        Vec3 look = focusPlayer.getLookAngle();
        Vec3 flatFwd = new Vec3(look.x, 0.0, look.z);
        if (flatFwd.lengthSqr() < 1.0E-4) {
            flatFwd = new Vec3(0.0, 0.0, 1.0);
        } else {
            flatFwd = flatFwd.normalize();
        }

        BlockPos impactPos = findForwardCraterSpot(level, focusPlayer, flatFwd);
        if (impactPos == null) {
            int fx = focusPlayer.getBlockX() + (int) Math.round(flatFwd.x * 96.0);
            int fz = focusPlayer.getBlockZ() + (int) Math.round(flatFwd.z * 96.0);
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, fx, fz);
            impactPos = new BlockPos(fx, Math.max(level.getMinY() + 2, sy), fz);
        }

        double endX = impactPos.getX() + 0.5;
        double endY = impactPos.getY() + 0.5;
        double endZ = impactPos.getZ() + 0.5;

        // Align entry trajectory to actual player -> crater direction so the meteor descends squarely into view
        Vec3 impactDir = new Vec3(endX - focusPlayer.getX(), 0.0, endZ - focusPlayer.getZ());
        Vec3 trajectoryFwd = impactDir.lengthSqr() > 1.0E-4 ? impactDir.normalize() : flatFwd;
        Vec3 side = new Vec3(-trajectoryFwd.z, 0.0, trajectoryFwd.x);

        // Start deep in outer space (~420 blocks away, ~42 deg elevation) so the star glint emerges naturally
        double startX = endX + trajectoryFwd.x * 295.0 + side.x * 95.0;
        double startY = endY + 285.0;
        double startZ = endZ + trajectoryFwd.z * 295.0 + side.z * 95.0;

        OpeningMeteorPayload payload = new OpeningMeteorPayload(
                startX, startY, startZ,
                endX, endY, endZ,
                INITIAL_RADIUS, FINAL_RADIUS,
                TOTAL_DESCENT_TICKS / 20.0f
        );

        long protectUntil = level.getGameTime() + TOTAL_DESCENT_TICKS + 220L;
        int viewerCount = 0;
        for (ServerPlayer viewer : List.copyOf(level.players())) {
            if (viewer.distanceToSqr(endX, endY, endZ) <= IMPACT_SYNC_RANGE_SQ) {
                ServerPlayNetworking.send(viewer, payload);
                viewerCount++;
                if (viewer.getUUID().equals(focusPlayer.getUUID()) || viewer.distanceToSqr(focusPlayer) <= 48.0 * 48.0) {
                    CINEMATIC_PROTECTED.put(viewer.getUUID(), protectUntil);
                    viewer.clearFire();
                }
            }
        }
        SecretFireMod.LOGGER.info("Opening meteor triggered toward ({}, {}, {}) for {} viewer(s).",
                impactPos.getX(), impactPos.getY(), impactPos.getZ(), viewerCount);

        ACTIVE_STRIKES.add(new ActiveStrike(
                impactPos.immutable(),
                focusPlayer.getUUID(),
                focusPlayer.position(),
                startX, startY, startZ, 0
        ));
        return true;
    }

    private static void tickActiveStrikes(ServerLevel level) {
        if (ACTIVE_STRIKES.isEmpty()) {
            return;
        }
        Iterator<ActiveStrike> it = ACTIVE_STRIKES.iterator();
        while (it.hasNext()) {
            ActiveStrike strike = it.next();
            strike.elapsedTicks++;
            if (strike.elapsedTicks % 20 == 0 && (level.isRaining() || level.isThundering())) {
                ensureClearOpeningWeather(level);
            }
            tickPreImpactProximity(level, strike);
            if (strike.elapsedTicks >= TOTAL_DESCENT_TICKS) {
                completeCraterImpact(level, strike.impactPos, strike.focusPlayerUuid, strike.focusStartPos);
                it.remove();
            }
        }
    }

    /**
     * Darbeden 3.0 sn once (rem = 60 tick) menzildeki oyunculara tek ses kuralini bozmadan kisa bir
     * action bar sinyali gonderir ve son 0.55 sn icinde yakin temas basinci etkisini uygular.
     */
    private static void tickPreImpactProximity(ServerLevel level, ActiveStrike strike) {
        int rem = TOTAL_DESCENT_TICKS - strike.elapsedTicks;
        if (rem <= 0 || rem > 65 || !level.isLoaded(strike.impactPos)) {
            return;
        }
        BlockPos center = strike.impactPos;
        double cx = center.getX() + 0.5;
        double cy = center.getY() + 0.5;
        double cz = center.getZ() + 0.5;

        if (rem == 60) {
            Component cue = com.secretfire.text.Tx.c("⟦secretfire.world.t068⟧");
            for (ServerPlayer viewer : List.copyOf(level.players())) {
                if (viewer.distanceToSqr(cx, cy, cz) <= IMPACT_SYNC_RANGE_SQ) {
                    viewer.sendOverlayMessage(cue);
                }
            }
        }
        if (rem > 11) {
            return;
        }

        if (rem == 10) {
            stripPreImpactBand(level, center, 0.0f, 7.5f, false, false);
        } else if (rem == 5) {
            stripPreImpactBand(level, center, 0.0f, 12.0f, true, false);
        } else if (rem == 2) {
            stripPreImpactBand(level, center, 0.0f, 4.0f, true, true);
        }

        if (rem % 3 == 0) {
            float prox = 1.0f - (rem / 11.0f);
            double sprayRad = 2.0 + prox * 5.0;
            int puffCount = 3 + Math.round(prox * 4.0f);
            var rand = level.getRandom();
            for (ServerPlayer viewer : List.copyOf(level.players())) {
                if (viewer.distanceToSqr(cx, cy, cz) > IMPACT_SYNC_RANGE_SQ) {
                    continue;
                }
                for (int i = 0; i < puffCount; i++) {
                    double ang = rand.nextDouble() * Math.PI * 2.0;
                    double rad = rand.nextDouble() * sprayRad;
                    double px = cx + Math.cos(ang) * rad;
                    double pz = cz + Math.sin(ang) * rad;
                    level.sendParticles(viewer, ParticleTypes.LARGE_SMOKE, true, true,
                            px, cy + 0.3 + rand.nextDouble() * 0.5, pz,
                            1, Math.cos(ang) * 0.10, 0.07 + prox * 0.08, Math.sin(ang) * 0.10, 0.03);
                }
            }

            if (rem == 5) {
                net.minecraft.world.phys.AABB windBox = new net.minecraft.world.phys.AABB(center).inflate(18.0, 8.0, 18.0);
                for (LivingEntity living : level.getEntitiesOfClass(LivingEntity.class, windBox)) {
                    if (!living.isAlive() || isInvulnerable(living)) {
                        continue;
                    }
                    double kdx = living.getX() - cx;
                    double kdz = living.getZ() - cz;
                    double kd = Math.hypot(kdx, kdz);
                    if (kd > 0.25 && kd <= 18.0) {
                        double falloff = 1.0 - (kd / 18.0);
                        living.push((kdx / kd) * 0.65 * falloff, 0.16 * falloff, (kdz / kd) * 0.65 * falloff);
                    }
                }
            }
        }
    }

    private static void stripPreImpactBand(
            ServerLevel level,
            BlockPos center,
            float minR,
            float maxR,
            boolean scorchSurface,
            boolean preCompressCore
    ) {
        int bound = (int) Math.ceil(maxR) + 1;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -bound; dx <= bound; dx++) {
            for (int dz = -bound; dz <= bound; dz++) {
                double dist = Math.hypot(dx, dz);
                if (dist < minR || dist > maxR) {
                    continue;
                }
                int wx = center.getX() + dx;
                int wz = center.getZ() + dz;
                if (!level.hasChunk(wx >> 4, wz >> 4)) {
                    continue;
                }
                int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz);
                if (Math.abs(surfY - center.getY()) > 8) {
                    continue;
                }
                int hash = Math.floorMod(wx * 73856093 ^ wz * 19349663, 100);
                int maxScanY = Math.min(level.getMaxY() - 2, surfY + 12);
                for (int y = surfY; y <= maxScanY; y++) {
                    cursor.set(wx, y, wz);
                    BlockState st = level.getBlockState(cursor);
                    if (st.isAir()) {
                        continue;
                    }
                    if (st.is(BlockTags.LEAVES) || st.is(BlockTags.FLOWERS) || st.is(Blocks.SNOW)
                            || st.is(Blocks.SHORT_GRASS) || st.is(Blocks.TALL_GRASS) || st.is(Blocks.FERN)
                            || st.is(Blocks.LARGE_FERN) || (st.canBeReplaced() && !st.liquid())) {
                        level.setBlock(cursor, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    } else if (scorchSurface && st.is(BlockTags.LOGS) && y > surfY + 2) {
                        level.setBlock(cursor, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
                if (scorchSurface) {
                    BlockPos groundPos = new BlockPos(wx, surfY - 1, wz);
                    BlockState ground = level.getBlockState(groundPos);
                    if (!ground.isAir() && !ground.liquid() && !isProtectedFromCrater(level, groundPos, ground)) {
                        if (preCompressCore && dist <= 3.2) {
                            level.setBlock(groundPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                            BlockPos subPos = groundPos.below();
                            BlockState subState = level.getBlockState(subPos);
                            if (!subState.isAir() && !isProtectedFromCrater(level, subPos, subState)) {
                                level.setBlock(subPos, Blocks.BASALT.defaultBlockState(), Block.UPDATE_CLIENTS);
                            }
                        } else if (hash < 62) {
                            Block rep = (hash < 18 && dist <= 4.2) ? Blocks.BASALT : Blocks.COARSE_DIRT;
                            level.setBlock(groundPos, rep.defaultBlockState(), Block.UPDATE_CLIENTS);
                        }
                    }
                }
            }
        }
    }

    /** Sandiklari, ozel mod bloklarini ve oyuncu yapilarini krater tahribatindan korur. */
    private static boolean isProtectedFromCrater(ServerLevel level, BlockPos pos, BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        if (state.getDestroySpeed(level, pos) < 0.0f || level.getBlockEntity(pos) != null) {
            return true;
        }
        String ns = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace();
        if (SecretFireMod.MOD_ID.equals(ns)) {
            return true;
        }
        return state.is(BlockTags.PLANKS)
                || state.is(BlockTags.STAIRS)
                || state.is(BlockTags.SLABS)
                || state.is(BlockTags.DOORS)
                || state.is(BlockTags.TRAPDOORS)
                || state.is(BlockTags.FENCES)
                || state.is(BlockTags.WALLS)
                || state.is(BlockTags.WOOL)
                || state.is(BlockTags.BEDS)
                || state.is(BlockTags.SHULKER_BOXES)
                || state.is(BlockTags.STONE_BRICKS)
                || state.is(Blocks.CHEST)
                || state.is(Blocks.TRAPPED_CHEST)
                || state.is(Blocks.BARREL)
                || state.is(Blocks.FURNACE)
                || state.is(Blocks.BLAST_FURNACE)
                || state.is(Blocks.SMOKER)
                || state.is(Blocks.CRAFTING_TABLE)
                || state.is(Blocks.ANVIL)
                || state.is(Blocks.GLASS);
    }

    private static void completeCraterImpact(ServerLevel level, BlockPos center, UUID focusPlayerUuid, Vec3 focusStartPos) {
        // Load the crater footprint instead of silently skipping it: the crater holds the Secret Fire
        // that starts Chapter I, and the meteor is claimed as seen right here.
        for (int cx = (center.getX() - 11) >> 4; cx <= (center.getX() + 11) >> 4; cx++) {
            for (int cz = (center.getZ() - 11) >> 4; cz <= (center.getZ() + 11) >> 4; cz++) {
                level.getChunk(cx, cz);
            }
        }
        if (SecretFireBridge.tryClaimOpeningMeteor()) {
            SecretFireMod.saveMemoryNow();
        }

        // Carve an organic noise-perturbed scarred crater bowl (~17 blocks wide) with raised scorched rim, melted snow, and boulders
        // Uses Block.UPDATE_CLIENTS (2) and skips air blocks to avoid neighbor-update stutter on impact tick.
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -11; dx <= 11; dx++) {
            for (int dz = -11; dz <= 11; dz++) {
                int r2 = dx * dx + dz * dz;
                if (r2 > 125) {
                    continue;
                }
                int wx = center.getX() + dx;
                int wz = center.getZ() + dz;
                if (!level.hasChunk(wx >> 4, wz >> 4)) {
                    continue;
                }
                int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz);
                if (Math.abs(surfY - center.getY()) > 8) {
                    continue;
                }

                int hash = Math.floorMod(wx * 73856093 ^ wz * 19349663, 100);
                double angle = Math.atan2(dz, dx);
                double warp = 1.0 + 0.14 * Math.sin(angle * 3.0 + 0.7) + 0.09 * Math.cos(angle * 5.0 - 1.1)
                        + ((hash - 50) / 500.0);
                double effR = Math.sqrt(r2) / warp;

                if (effR > 8.5) {
                    continue;
                }

                int baseY = Math.min(center.getY(), surfY);
                boolean isRim = effR >= 6.0;
                int bowlDrop = effR <= 2.4 ? 2 : (effR <= 4.6 ? 1 : 0);
                int floorY = isRim ? (surfY + ((hash % 3 == 0 && r2 >= 36) ? 1 : 0)) : (baseY - 1 - bowlDrop);
                int clearTop = Math.max(center.getY(), surfY) + 12;
                for (int clearY = floorY + 1; clearY <= clearTop; clearY++) {
                    cursor.set(wx, clearY, wz);
                    BlockState st = level.getBlockState(cursor);
                    if (!st.isAir() && !isProtectedFromCrater(level, cursor, st)) {
                        level.setBlock(cursor, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }

                cursor.set(wx, floorY, wz);
                BlockState floor = level.getBlockState(cursor);
                if (isProtectedFromCrater(level, cursor, floor)) {
                    continue;
                }
                if (floor.isAir() && isRim) {
                    BlockPos belowRim = cursor.below();
                    BlockState belowState = level.getBlockState(belowRim);
                    if (!belowState.isAir() && !isProtectedFromCrater(level, belowRim, belowState)) {
                        level.setBlock(belowRim, Blocks.BASALT.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                } else if (floor.isAir()) {
                    continue;
                }

                if (dx == 0 && dz == 0) {
                    level.setBlock(cursor, Blocks.BASALT.defaultBlockState(), Block.UPDATE_CLIENTS);
                } else if (isRim && isRimMeteoriteSpot(dx, dz, hash)) {
                    level.setBlock(cursor, Blocks.BASALT.defaultBlockState(), Block.UPDATE_CLIENTS);
                    BlockPos rimPos = cursor.above();
                    if (level.getBlockState(rimPos).isAir()) {
                        level.setBlock(rimPos, SecretFireBlocks.EMBER_METEORITE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                } else if (effR <= 5.8 && isMagmaFractureStreak(dx, dz, r2)) {
                    level.setBlock(cursor, Blocks.MAGMA_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                } else if (isRim) {
                    Block rimBlock = switch (hash % 4) {
                        case 0 -> Blocks.BASALT;
                        case 1 -> Blocks.BLACKSTONE;
                        case 2 -> Blocks.COBBLED_DEEPSLATE;
                        default -> Blocks.TUFF;
                    };
                    level.setBlock(cursor, rimBlock.defaultBlockState(), Block.UPDATE_CLIENTS);
                } else {
                    Block innerBlock = hash < 45 ? Blocks.BLACKSTONE : (hash < 85 ? Blocks.BASALT : Blocks.COBBLED_DEEPSLATE);
                    level.setBlock(cursor, innerBlock.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }

        // Queue staggered outer shockwave devastation (r = 8.5 .. 26.0 across 6 ticks -> zero PC lag)
        OUTER_BLAST_WAVES.add(new OuterBlastWave(center.immutable(), focusPlayerUuid));

        // Shockwave wind push on nearby unprotected living entities within 32 blocks
        net.minecraft.world.phys.AABB blastBox = new net.minecraft.world.phys.AABB(center).inflate(32.0, 14.0, 32.0);
        for (LivingEntity living : level.getEntitiesOfClass(LivingEntity.class, blastBox)) {
            if (!living.isAlive() || isInvulnerable(living)) {
                continue;
            }
            double kdx = living.getX() - (center.getX() + 0.5);
            double kdz = living.getZ() - (center.getZ() + 0.5);
            double kd = Math.hypot(kdx, kdz);
            if (kd > 0.25 && kd <= 32.0) {
                double falloff = 1.0 - (kd / 32.0);
                living.push((kdx / kd) * 1.65 * falloff, 0.42 * falloff, (kdz / kd) * 1.65 * falloff);
            }
        }

        // Plant burning Gizli Ates on a grounded central pedestal inside the crater heart
        BlockPos pedestalBase = new BlockPos(center.getX(), Math.max(level.getMinY() + 2, center.getY() - 2), center.getZ());
        if (level.getBlockState(pedestalBase).getDestroySpeed(level, pedestalBase) >= 0.0f) {
            level.setBlock(pedestalBase, Blocks.BASALT.defaultBlockState(), 3);
        }
        BlockPos soulSoilPos = pedestalBase.above();
        if (level.getBlockState(soulSoilPos).getDestroySpeed(level, soulSoilPos) < 0.0f) {
            soulSoilPos = center.below();
        }
        level.setBlock(soulSoilPos, Blocks.SOUL_SOIL.defaultBlockState(), 3);
        BlockPos firePos = soulSoilPos.above().immutable();
        level.setBlock(firePos, Blocks.SOUL_FIRE.defaultBlockState(), 3);
        placeCraterRelicChest(level, pedestalBase);
        FireObserver.registerCraterFire(level, firePos);
        AscensionTransitionManager.registerCraterGateway(level, firePos);
        AWAITING_CRATER_FIRES.add(firePos);
        if (level.getServer() != null) {
            ServerLevel deadEarth = level.getServer().getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
            if (deadEarth != null) {
                DeadEarthSavedData.get(deadEarth).setCraterFirePos(firePos);
            }
        }

        Vec3 seekerOrigin = resolveSeekerOrigin(level, firePos, focusPlayerUuid, focusStartPos);
        List<BlockPos> trailWaypoints = buildPhysicalSteppingPath(level, seekerOrigin, firePos);
        CRATER_PLUMES.add(new CraterPlume(firePos, focusPlayerUuid, trailWaypoints, PLUME_DURATION_TICKS));

        double cx = firePos.getX() + 0.5;
        double cy = firePos.getY() + 0.5;
        double cz = firePos.getZ() + 0.5;

        MeteorImpactPayload impactPayload = new MeteorImpactPayload(cx, cy, cz);
        ColorParticleOption ivory = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
        WhisperSubtitlePayload msg = new WhisperSubtitlePayload(
                "⟦secretfire.world.t069⟧",
                14, 96, 28, false
        );
        for (ServerPlayer viewer : List.copyOf(level.players())) {
            if (viewer.distanceToSqr(cx, cy, cz) <= IMPACT_SYNC_RANGE_SQ) {
                ServerPlayNetworking.send(viewer, impactPayload);
                level.sendParticles(viewer, ivory, true, true, cx, cy + 0.8, cz, 28, 2.2, 1.6, 2.2, 0.20);
                level.sendParticles(viewer, gold, true, true, cx, cy + 0.7, cz, 22, 2.0, 1.4, 2.0, 0.14);
                level.sendParticles(viewer, ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, cx, cy + 1.0, cz, 8, 1.6, 0.9, 1.6, 0.05);
                level.sendParticles(viewer, ParticleTypes.LARGE_SMOKE, true, true, cx, cy + 0.6, cz, 10, 2.4, 0.7, 2.4, 0.06);
                level.sendParticles(viewer, ParticleTypes.LAVA, true, true, cx, cy + 0.4, cz, 8, 1.8, 0.6, 1.8, 0.10);
                ServerPlayNetworking.send(viewer, msg);
            }
        }
    }

    private static void placeCraterRelicChest(ServerLevel level, BlockPos pedestalBase) {
        BlockPos chestBase = pedestalBase.offset(2, 0, 1);
        int groundY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, chestBase.getX(), chestBase.getZ()) - 1;
        BlockPos support = new BlockPos(chestBase.getX(), Math.max(level.getMinY() + 2, groundY), chestBase.getZ());
        if (!level.isLoaded(support)) {
            return;
        }
        if (level.getBlockState(support).isAir() || level.getBlockState(support).liquid()) {
            level.setBlock(support, Blocks.BASALT.defaultBlockState(), 3);
        }
        BlockPos chestPos = support.above();
        level.setBlock(chestPos.above(), Blocks.AIR.defaultBlockState(), 3);
        BlockState chestState = Blocks.CHEST.defaultBlockState()
                .setValue(net.minecraft.world.level.block.ChestBlock.FACING, net.minecraft.core.Direction.WEST);
        if (level.setBlock(chestPos, chestState, 3)
                && level.getBlockEntity(chestPos) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest) {
            chest.setItem(13, new net.minecraft.world.item.ItemStack(com.secretfire.item.SecretFireItems.ENGINEER_JOURNAL));
            chest.setItem(11, new net.minecraft.world.item.ItemStack(com.secretfire.item.SecretFireItems.METEORIC_CARBON, 2));
            chest.setItem(15, new net.minecraft.world.item.ItemStack(com.secretfire.item.SecretFireItems.RAW_STAR_IRON, 2));
            chest.setChanged();
        }
    }

    private static void tickOuterBlastWaves(ServerLevel level) {
        if (OUTER_BLAST_WAVES.isEmpty()) {
            return;
        }
        Iterator<OuterBlastWave> it = OUTER_BLAST_WAVES.iterator();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        while (it.hasNext()) {
            OuterBlastWave wave = it.next();
            int ringIdx = wave.ringIndex++;
            if (ringIdx >= BLAST_RING_RADII.length - 1) {
                it.remove();
                continue;
            }
            float minR = BLAST_RING_RADII[ringIdx];
            float maxR = BLAST_RING_RADII[ringIdx + 1];
            int bound = (int) Math.ceil(maxR) + 1;
            BlockPos center = wave.center;

            for (int dx = -bound; dx <= bound; dx++) {
                for (int dz = -bound; dz <= bound; dz++) {
                    double dist = Math.hypot(dx, dz);
                    if (dist < minR - 0.6 || dist > maxR + 0.6) {
                        continue;
                    }
                    int wx = center.getX() + dx;
                    int wz = center.getZ() + dz;
                    if (!level.hasChunk(wx >> 4, wz >> 4)) {
                        continue;
                    }
                    int hash = Math.floorMod(wx * 73856093 ^ wz * 19349663, 100);
                    double ang = Math.atan2(dz, dx);
                    double lobe = 1.0 + 0.14 * Math.sin(ang * 4.0 + 0.5) + 0.08 * Math.cos(ang * 7.0 - 0.9);
                    double effR = dist / lobe;
                    if (effR < minR || effR >= maxR) {
                        continue;
                    }

                    int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz);
                    if (Math.abs(surfY - center.getY()) > 9) {
                        continue;
                    }

                    // Strip foliage/leaves/snow cleanly and char/snap exposed trees up to r <= 18.5
                    int maxScanY = Math.min(level.getMaxY() - 2, surfY + (effR <= 18.5 ? 15 : 10));
                    for (int y = surfY; y <= maxScanY; y++) {
                        cursor.set(wx, y, wz);
                        BlockState st = level.getBlockState(cursor);
                        if (st.isAir()) {
                            continue;
                        }
                        if (st.is(BlockTags.LEAVES) || st.is(BlockTags.FLOWERS) || st.is(Blocks.SNOW)
                                || st.is(Blocks.SHORT_GRASS) || st.is(Blocks.TALL_GRASS) || st.is(Blocks.FERN)
                                || st.is(Blocks.LARGE_FERN) || (st.canBeReplaced() && !st.liquid())) {
                            level.setBlock(cursor, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                        } else if (effR <= 18.5 && st.is(BlockTags.LOGS)) {
                            int trunkLimit = surfY + 1 + (hash % 3);
                            if (y > trunkLimit) {
                                level.setBlock(cursor, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                            } else if (y == trunkLimit) {
                                Block cap = hash < 55 ? Blocks.COAL_BLOCK : Blocks.BASALT;
                                level.setBlock(cursor, cap.defaultBlockState(), Block.UPDATE_CLIENTS);
                            }
                        }
                    }

                    // Surface ground scorching & radial impact scars (dense near rim, tapering streaks outward)
                    int groundChance = effR <= 13.0 ? 82 : (effR <= 19.5 ? 58 : 34);
                    applyOuterScorchedSplash(level, wx, surfY, wz, hash, effR, groundChance);
                }
            }

            // Outward traveling blast smoke puffs synchronized randomly with physical shockwave ring (zero geometric dotted hoops)
            double ringR = (minR + maxR) * 0.5;
            double cx = center.getX() + 0.5;
            double cy = center.getY() + 0.6;
            double cz = center.getZ() + 0.5;
            var rand = level.getRandom();
            for (ServerPlayer viewer : List.copyOf(level.players())) {
                if (viewer.distanceToSqr(cx, cy, cz) > IMPACT_SYNC_RANGE_SQ) {
                    continue;
                }
                for (int s = 0; s < 3; s++) {
                    double a = rand.nextDouble() * Math.PI * 2.0;
                    double rJitter = ringR + (rand.nextDouble() - 0.5) * 2.5;
                    level.sendParticles(viewer, ParticleTypes.SMOKE, true, true,
                            cx + Math.cos(a) * rJitter, cy + 0.35 + rand.nextDouble() * 0.5, cz + Math.sin(a) * rJitter,
                            1, 0.45, 0.25, 0.45, 0.02);
                }
            }

            if (wave.ringIndex >= BLAST_RING_RADII.length - 1) {
                it.remove();
            }
        }
    }

    private static void applyOuterScorchedSplash(
            ServerLevel level, int wx, int surfY, int wz, int hash, double effR, int groundChance
    ) {
        BlockPos groundPos = new BlockPos(wx, surfY - 1, wz);
        BlockState ground = level.getBlockState(groundPos);
        if (ground.is(Blocks.SNOW_BLOCK) || ground.is(Blocks.ICE)) {
            level.setBlock(groundPos, Blocks.COARSE_DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            return;
        }
        if (hash >= groundChance) {
            return;
        }
        if (ground.isAir() || ground.liquid() || isProtectedFromCrater(level, groundPos, ground)) {
            return;
        }
        BlockPos surfaceAir = new BlockPos(wx, surfY, wz);
        if (!level.canSeeSky(surfaceAir)) {
            return;
        }
        // Zero Blocks.FIRE and zero outer light-emitting blocks: prevents wildfires, LightEngine churn, and repeated chunk remeshing!
        Block splashBlock = hash < 20 ? Blocks.BLACKSTONE : (hash < 42 ? Blocks.BASALT : (hash < 58 ? Blocks.TUFF : Blocks.COARSE_DIRT));
        level.setBlock(groundPos, splashBlock.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static boolean isRimMeteoriteSpot(int dx, int dz, int hash) {
        return (dx == 4 && dz == 3)
                || (dx == -5 && dz == 1)
                || (dx == 1 && dz == -5)
                || (dx == -4 && dz == -4)
                || (dx == 5 && dz == -2)
                || (dx == -2 && dz == 5)
                || (hash % 29 == 0);
    }

    private static boolean isMagmaFractureStreak(int dx, int dz, int r2) {
        if (r2 <= 2) {
            return ((dx + dz) & 1) == 0;
        }
        // 3 radial fracture lines radiating across the inner bowl
        boolean armEast = dx > 0 && Math.abs(dz) <= 0;
        boolean armNorthWest = dx < 0 && dz < 0 && Math.abs(dx - dz) <= 1;
        boolean armSouthWest = dx <= 0 && dz > 0 && Math.abs(dx + dz / 2) <= 0;
        return armEast || armNorthWest || armSouthWest;
    }

    private static Vec3 resolveSeekerOrigin(ServerLevel level, BlockPos firePos, UUID focusPlayerUuid, Vec3 fallbackPos) {
        double fx = firePos.getX() + 0.5;
        double fy = firePos.getY() + 0.5;
        double fz = firePos.getZ() + 0.5;
        if (focusPlayerUuid != null) {
            ServerPlayer focus = level.getServer().getPlayerList().getPlayer(focusPlayerUuid);
            if (isEligibleCraterSeeker(focus, level) && focus.distanceToSqr(fx, fy, fz) <= 200.0 * 200.0) {
                return focus.position();
            }
        }
        if (fallbackPos != null) {
            return fallbackPos;
        }
        ServerPlayer nearest = null;
        double bestSq = TRAIL_MAX_DIST_SQ;
        for (ServerPlayer player : List.copyOf(level.players())) {
            if (!isEligibleCraterSeeker(player, level)) {
                continue;
            }
            double dSq = player.distanceToSqr(fx, fy, fz);
            if (dSq <= bestSq) {
                bestSq = dSq;
                nearest = player;
            }
        }
        return nearest != null ? nearest.position() : null;
    }

    private static List<BlockPos> buildPhysicalSteppingPath(ServerLevel level, Vec3 seekerOrigin, BlockPos firePos) {
        List<BlockPos> waypoints = new ArrayList<>();
        if (seekerOrigin == null) {
            return waypoints;
        }
        double fx = firePos.getX() + 0.5;
        double fz = firePos.getZ() + 0.5;
        double dx = fx - seekerOrigin.x;
        double dz = fz - seekerOrigin.z;
        double horizDist = Math.hypot(dx, dz);
        if (horizDist <= 12.0) {
            return waypoints;
        }

        double dirX = dx / horizDist;
        double dirZ = dz / horizDist;
        double perpX = -dirZ;
        double perpZ = dirX;

        double startDist = 5.5;
        double endDist = Math.max(startDist + 4.0, horizDist - 6.2);
        double distCursor = startDist;
        int stepIndex = 0;

        while (distCursor <= endDist && waypoints.size() < 28) {
            int hash = Math.floorMod((stepIndex * 73856093) ^ firePos.getX() * 19349663 ^ firePos.getZ() * 83492791, 100);
            double footSide = (stepIndex % 2 == 0) ? -1.0 : 1.0;
            double meander = Math.sin(stepIndex * 0.72) * 1.15;
            double lateralOffset = meander + footSide * (0.85 + (hash % 5) * 0.08);
            double px = seekerOrigin.x + dirX * distCursor + perpX * lateralOffset;
            double pz = seekerOrigin.z + dirZ * distCursor + perpZ * lateralOffset;

            int wx = (int) Math.floor(px);
            int wz = (int) Math.floor(pz);
            if (level.hasChunk(wx >> 4, wz >> 4)) {
                int wy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz);
                if (wy > level.getMinY() + 2 && wy < level.getMaxY() - 2) {
                    BlockPos airAbove = new BlockPos(wx, wy, wz);
                    BlockPos groundPos = airAbove.below();
                    BlockState groundState = level.getBlockState(groundPos);
                    if (!groundState.isAir() && !groundState.liquid() && !groundState.canBeReplaced()
                            && groundState.getDestroySpeed(level, groundPos) >= 0.0f) {
                        Block primaryPrint = (hash % 6 == 0)
                                ? Blocks.GILDED_BLACKSTONE
                                : switch (hash % 3) {
                                    case 0 -> Blocks.BLACKSTONE;
                                    case 1 -> Blocks.BASALT;
                                    default -> Blocks.POLISHED_BASALT;
                                };
                        level.setBlock(groundPos, primaryPrint.defaultBlockState(), Block.UPDATE_CLIENTS);
                        meltSnowAndClearAroundPrint(level, airAbove);

                        // Optional 1-block forward/side scuff for organic footprint cluster (never a 3-block bar)
                        if (hash < 72) {
                            int tx = (int) Math.floor(px + dirX * 0.95 + perpX * (footSide * 0.2));
                            int tz = (int) Math.floor(pz + dirZ * 0.95 + perpZ * (footSide * 0.2));
                            if ((tx != wx || tz != wz) && level.hasChunk(tx >> 4, tz >> 4)) {
                                int ty = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, tx, tz);
                                if (Math.abs(ty - wy) <= 1) {
                                    BlockPos toeAir = new BlockPos(tx, ty, tz);
                                    BlockPos toeGround = toeAir.below();
                                    BlockState toeState = level.getBlockState(toeGround);
                                    if (!toeState.isAir() && !toeState.liquid() && !toeState.canBeReplaced()
                                            && toeState.getDestroySpeed(level, toeGround) >= 0.0f) {
                                        Block scuff = (hash % 2 == 0) ? Blocks.BLACKSTONE : Blocks.BASALT;
                                        level.setBlock(toeGround, scuff.defaultBlockState(), Block.UPDATE_CLIENTS);
                                        meltSnowAndClearAroundPrint(level, toeAir);
                                    }
                                }
                            }
                        }

                        waypoints.add(airAbove.immutable());
                    }
                }
            }

            double stride = 1.85 + ((hash % 6) / 10.0); // 1.85..2.35 block tighter stepping stride
            distCursor += stride;
            stepIndex++;
        }
        return waypoints;
    }

    private static void meltSnowAndClearAroundPrint(ServerLevel level, BlockPos centerAir) {
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                BlockPos p = centerAir.offset(ox, 0, oz);
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos check = p.above(dy);
                    BlockState st = level.getBlockState(check);
                    if (st.is(Blocks.SNOW) || (!st.isAir() && st.canBeReplaced() && !st.liquid())) {
                        level.setBlock(check, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }

    private static void tickCraterPlumes(ServerLevel level) {
        if (CRATER_PLUMES.isEmpty()) {
            return;
        }
        ColorParticleOption goldGlow = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
        ColorParticleOption starSpark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        Iterator<CraterPlume> it = CRATER_PLUMES.iterator();
        while (it.hasNext()) {
            CraterPlume plume = it.next();
            boolean awaitingBefore = AWAITING_CRATER_FIRES.contains(plume.firePos);
            if (!awaitingBefore || plume.elapsedTicks >= MAX_AWAITING_PLUME_TICKS) {
                plume.remainingTicks--;
            }
            if (plume.remainingTicks <= 0) {
                AWAITING_CRATER_FIRES.remove(plume.firePos);
                it.remove();
                continue;
            }
            if (!level.isLoaded(plume.firePos)) {
                continue;
            }
            if (!level.getBlockState(plume.firePos).is(Blocks.SOUL_FIRE)) {
                AWAITING_CRATER_FIRES.remove(plume.firePos);
                it.remove();
                continue;
            }

            if (AWAITING_CRATER_FIRES.contains(plume.firePos)) {
                tryAutoAwakenCraterFire(level, plume);
            }
            boolean awaiting = AWAITING_CRATER_FIRES.contains(plume.firePos);

            if (plume.elapsedTicks % TRAIL_INTERVAL_TICKS == 0) {
                emitCraterSmokeAndBeacon(level, plume, awaiting, goldGlow, starSpark);
                if (awaiting) {
                    emitTrailWaypointsAndRunnerPulses(level, plume, goldGlow, starSpark);
                    emitPlayerGuidingTrails(level, plume.firePos, plume.elapsedTicks, goldGlow, starSpark);
                }
            }
            plume.elapsedTicks++;
        }
    }

    private static void tryAutoAwakenCraterFire(ServerLevel level, CraterPlume plume) {
        if (plume.elapsedTicks < 16) {
            return;
        }
        double fx = plume.firePos.getX() + 0.5;
        double fy = plume.firePos.getY() + 0.5;
        double fz = plume.firePos.getZ() + 0.5;

        ServerPlayer triggerPlayer = null;
        if (plume.focusPlayerUuid != null) {
            ServerPlayer focus = level.getServer().getPlayerList().getPlayer(plume.focusPlayerUuid);
            if (isEligibleCraterSeeker(focus, level) && isWithinCraterAwakenRange(focus, fx, fy, fz)) {
                triggerPlayer = focus;
            }
        }
        if (triggerPlayer == null) {
            for (ServerPlayer player : List.copyOf(level.players())) {
                if (isEligibleCraterSeeker(player, level) && isWithinCraterAwakenRange(player, fx, fy, fz)) {
                    triggerPlayer = player;
                    break;
                }
            }
        }
        if (triggerPlayer != null && consumeAwaitingCraterFire(plume.firePos)) {
            level.playSound(null, fx, fy, fz, SecretFireSounds.SANCTUARY_PULSE, SoundSource.AMBIENT, 0.72f, 0.96f);
            level.playSound(null, fx, fy, fz, SecretFireSounds.COSMIC_SWELL, SoundSource.AMBIENT, 0.48f, 0.94f);
            FireObserver.igniteAltar(level, triggerPlayer, plume.firePos, true);
        }
    }

    private static boolean isWithinCraterAwakenRange(ServerPlayer player, double fx, double fy, double fz) {
        if (player.isSpectator()) {
            return false;
        }
        if (player.distanceToSqr(fx, fy, fz) <= AUTO_AWAKEN_RADIUS_SQ) {
            return true;
        }
        double dx = player.getX() - fx;
        double dz = player.getZ() - fz;
        double dy = Math.abs(player.getY() - fy);
        return (dx * dx + dz * dz) <= AUTO_AWAKEN_RADIUS_SQ && dy <= 4.0;
    }

    private static boolean isEligibleCraterSeeker(ServerPlayer player, ServerLevel level) {
        return player != null
                && player.level() == level
                && player.isAlive()
                && !player.isDeadOrDying()
                && !player.isSpectator();
    }

    private static void emitCraterSmokeAndBeacon(
            ServerLevel level,
            CraterPlume plume,
            boolean awaiting,
            ColorParticleOption goldGlow,
            ColorParticleOption starSpark
    ) {
        double px = plume.firePos.getX() + 0.5;
        double py = plume.firePos.getY() + 0.9;
        double pz = plume.firePos.getZ() + 0.5;
        double beaconPhase = (plume.elapsedTicks % 48) / 48.0;
        boolean lingeringAftermath = plume.elapsedTicks <= LINGERING_AFTERMATH_TICKS;

        for (ServerPlayer viewer : List.copyOf(level.players())) {
            if (!isEligibleCraterSeeker(viewer, level) || viewer.distanceToSqr(px, py, pz) > TRAIL_MAX_DIST_SQ) {
                continue;
            }
            if (plume.elapsedTicks % 12 == 0) {
                level.sendParticles(viewer, ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, px, py + 0.6, pz, 0, 0.0, 0.14, 0.0, 1.0);
                level.sendParticles(viewer, starSpark, true, true, px, py + 2.0, pz, 1, 0.25, 1.0, 0.25, 0.09);
            }
            level.sendParticles(viewer, goldGlow, true, true, px, py + 0.3, pz, 1, 0.20, 0.55, 0.20, 0.05);

            if (lingeringAftermath && plume.elapsedTicks % 16 == 0) {
                level.sendParticles(viewer, ParticleTypes.SMOKE, true, true, px, py + 0.4, pz, 2, 1.8, 0.35, 1.8, 0.03);
            }
            if (awaiting) {
                emitVerticalCallingBeacon(level, viewer, px, plume.firePos.getY() + 0.5, pz, plume.elapsedTicks, beaconPhase, goldGlow, starSpark);
            }
        }
    }

    private static void emitVerticalCallingBeacon(
            ServerLevel level,
            ServerPlayer viewer,
            double fx,
            double fy,
            double fz,
            int elapsedTicks,
            double phase,
            ColorParticleOption goldGlow,
            ColorParticleOption starSpark
    ) {
        int nodeCount = 10;
        for (int h = 0; h < nodeCount; h++) {
            double frac = (h / (double) nodeCount + phase) % 1.0;
            double by = fy + 1.2 + frac * (BEACON_MAX_HEIGHT - 1.2);
            double angle = frac * Math.PI * 3.0 + elapsedTicks * 0.08;
            double radius = 0.30 + (1.0 - frac) * 0.48;
            double bx = fx + Math.cos(angle) * radius;
            double bz = fz + Math.sin(angle) * radius;
            level.sendParticles(viewer, goldGlow, true, true, bx, by, bz, 2, 0.12, 0.16, 0.12, 0.02);
            level.sendParticles(viewer, starSpark, true, true, bx, by + 0.18, bz, 1, 0.10, 0.16, 0.10, 0.025);
            if (h % 3 == 0) {
                level.sendParticles(viewer, ParticleTypes.END_ROD, true, true, bx, by + 0.1, bz, 0, 0.0, 0.04, 0.0, 1.0);
            }
        }
        level.sendParticles(viewer, goldGlow, true, true, fx, fy + 1.4, fz, 0, 0.0, 0.24, 0.0, 1.0);
        if (elapsedTicks % 10 == 0) {
            level.sendParticles(viewer, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, true, true, fx, fy + 2.2, fz, 0, 0.0, 0.18, 0.0, 1.0);
        }
    }

    private static void emitTrailWaypointsAndRunnerPulses(
            ServerLevel level,
            CraterPlume plume,
            ColorParticleOption goldGlow,
            ColorParticleOption starSpark
    ) {
        List<BlockPos> waypoints = plume.trailWaypoints;
        if (waypoints.isEmpty()) {
            return;
        }

        double fx = plume.firePos.getX() + 0.5;
        double fy = plume.firePos.getY() + 0.5;
        double fz = plume.firePos.getZ() + 0.5;
        int count = waypoints.size();
        int stepCycle = plume.elapsedTicks / TRAIL_INTERVAL_TICKS;
        int waveStride = Math.max(1, count / 4);
        int runnerA = stepCycle % count;
        int runnerB = (runnerA + waveStride) % count;
        int runnerC = (runnerA + waveStride * 2) % count;
        int runnerD = (runnerA + waveStride * 3) % count;

        for (ServerPlayer viewer : List.copyOf(level.players())) {
            if (!isEligibleCraterSeeker(viewer, level) || viewer.distanceToSqr(fx, fy, fz) > TRAIL_MAX_DIST_SQ) {
                continue;
            }
            for (int i = 0; i < count; i++) {
                BlockPos wp = waypoints.get(i);
                double wx = wp.getX() + 0.5;
                double wy = wp.getY() + 0.22;
                double wz = wp.getZ() + 0.5;

                double nx = fx;
                double ny = fy;
                double nz = fz;
                if (i + 1 < count) {
                    BlockPos next = waypoints.get(i + 1);
                    nx = next.getX() + 0.5;
                    ny = next.getY() + 0.26;
                    nz = next.getZ() + 0.5;
                }
                double dx = nx - wx;
                double dy = ny - wy;
                double dz = nz - wz;
                double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                double dirX = len > 1.0e-3 ? dx / len : 0.0;
                double dirY = len > 1.0e-3 ? dy / len : 0.0;
                double dirZ = len > 1.0e-3 ? dz / len : 0.0;
                double horizLen = Math.hypot(dx, dz);
                double flatX = horizLen > 1.0e-3 ? dx / horizLen : dirX;
                double flatZ = horizLen > 1.0e-3 ? dz / horizLen : dirZ;
                double perpX = -flatZ;
                double perpZ = flatX;
                double sideOffset = (i % 2 == 0) ? -0.30 : 0.30;
                double stepX = wx + perpX * sideOffset;
                double stepZ = wz + perpZ * sideOffset;

                // Continuous bright golden-amber & starlight sparkles hovering visibly above every footprint
                level.sendParticles(viewer, goldGlow, true, true, stepX - flatX * 0.14, wy + 0.04, stepZ - flatZ * 0.14, 3, 0.11, 0.08, 0.11, 0.010);
                level.sendParticles(viewer, starSpark, true, true, stepX + flatX * 0.16, wy + 0.14, stepZ + flatZ * 0.16, 2, 0.09, 0.12, 0.09, 0.012);
                if ((stepCycle + i) % 3 == 0) {
                    level.sendParticles(viewer, ParticleTypes.FLAME, true, true, stepX, wy + 0.08, stepZ, 0, 0.0, 0.032, 0.0, 1.0);
                }

                // 4 staggered luminous forward-moving runner streaks surging brightly along the path toward firePos
                if (i == runnerA || i == runnerB || i == runnerC || i == runnerD) {
                    double velX = dirX * 0.22;
                    double velY = Math.max(0.03, dirY * 0.22 + 0.035);
                    double velZ = dirZ * 0.22;
                    for (int s = 0; s < 3; s++) {
                        double lead = s * 0.36;
                        level.sendParticles(viewer, starSpark, true, true, stepX + dirX * lead, wy + 0.34 + dirY * lead, stepZ + dirZ * lead, 0, velX, velY, velZ, 1.0);
                        level.sendParticles(viewer, goldGlow, true, true, stepX + dirX * lead, wy + 0.24 + dirY * lead, stepZ + dirZ * lead, 0, velX * 0.85, velY + 0.015, velZ * 0.85, 1.0);
                    }
                    level.sendParticles(viewer, ParticleTypes.END_ROD, true, true, stepX, wy + 0.30, stepZ, 0, dirX * 0.09, 0.055, dirZ * 0.09, 1.0);
                }
            }
        }
    }

    private static void emitPlayerGuidingTrails(
            ServerLevel level,
            BlockPos firePos,
            int elapsedTicks,
            ColorParticleOption goldGlow,
            ColorParticleOption starSpark
    ) {
        double fx = firePos.getX() + 0.5;
        double fy = firePos.getY() + 0.5;
        double fz = firePos.getZ() + 0.5;

        for (ServerPlayer player : List.copyOf(level.players())) {
            if (!isEligibleCraterSeeker(player, level)) {
                continue;
            }
            double distSq = player.distanceToSqr(fx, fy, fz);
            if (distSq < TRAIL_MIN_DIST_SQ || distSq > TRAIL_MAX_DIST_SQ) {
                continue;
            }
            double dx = fx - player.getX();
            double dz = fz - player.getZ();
            double horizDist = Math.hypot(dx, dz);
            if (horizDist < 1.0e-3) {
                continue;
            }
            double dirX = dx / horizDist;
            double dirZ = dz / horizDist;
            double perpX = -dirZ;
            double perpZ = dirX;

            double maxReach = Math.min(TRAIL_MAX_REACH, Math.max(4.0, horizDist - 2.0));
            double startDist = Math.min(2.2, maxReach * 0.16);
            int nodeCount = (int) Math.round(Math.max(12.0, Math.min(20.0, maxReach / 2.0)));
            int cycle = elapsedTicks / TRAIL_INTERVAL_TICKS;
            int pulseA = cycle % nodeCount;
            int pulseB = (pulseA + Math.max(1, nodeCount / 3)) % nodeCount;
            int pulseC = (pulseA + Math.max(2, (nodeCount * 2) / 3)) % nodeCount;

            for (int i = 0; i < nodeCount; i++) {
                double frac = nodeCount > 1 ? i / (double) (nodeCount - 1) : 1.0;
                double stepDist = startDist + (maxReach - startDist) * frac;
                double stepSide = (i % 2 == 0 ? 0.34 : -0.34) * (1.0 - 0.30 * frac);
                double wx = player.getX() + dirX * stepDist + perpX * stepSide;
                double wz = player.getZ() + dirZ * stepDist + perpZ * stepSide;
                int bx = (int) Math.floor(wx);
                int bz = (int) Math.floor(wz);
                if (!level.hasChunk(bx >> 4, bz >> 4)) {
                    continue;
                }
                int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                if (surfY <= level.getMinY() + 1) {
                    continue;
                }
                double wy = surfY + 0.24;
                boolean isPulse = (i == pulseA || i == (pulseA + 1) % nodeCount || i == pulseB || i == pulseC);
                // Distinct bright footprint sparkle cluster hovering clear of grass blades
                level.sendParticles(player, goldGlow, true, true, wx - dirX * 0.14, wy, wz - dirZ * 0.14, isPulse ? 5 : 3, 0.11, 0.08, 0.11, 0.010);
                level.sendParticles(player, starSpark, true, true, wx + dirX * 0.16, wy + 0.12, wz + dirZ * 0.16, isPulse ? 4 : 2, 0.09, 0.12, 0.09, 0.014);
                if (isPulse) {
                    level.sendParticles(player, ParticleTypes.END_ROD, true, true, wx, wy + 0.20, wz, 0, dirX * 0.09, 0.045, dirZ * 0.09, 1.0);
                    level.sendParticles(player, starSpark, true, true, wx, wy + 0.28, wz, 0, dirX * 0.20, 0.045, dirZ * 0.20, 1.0);
                }
            }
        }
    }

    /**
     * Keeps Overworld weather crisp and rain-free during the opening meteor arrival.
     */
    private static void ensureClearOpeningWeather(ServerLevel level) {
        if (level == null || level.dimension() != Level.OVERWORLD) {
            return;
        }
        WeatherData weather = level.getWeatherData();
        if (weather.isRaining() || weather.isThundering() || weather.getClearWeatherTime() < 6000) {
            weather.setRaining(false);
            weather.setThundering(false);
            weather.setRainTime(0);
            weather.setThunderTime(0);
            weather.setClearWeatherTime(12000);
        }
    }

    /**
     * Ensures first-time players start on a flat, sky-visible, grassy meadow looking toward an open horizon.
     */
    private static void relocateFirstJoinToOpenMeadow(ServerLevel level, ServerPlayer player) {
        if (level == null || player == null || !player.isAlive() || player.isSpectator()) {
            return;
        }
        BlockPos origin = player.blockPosition();
        BlockPos chosenSpawn = isSuitableOpenMeadowBase(level, origin) ? origin : findOpenMeadowSpawnSpot(level, origin);
        if (chosenSpawn == null) {
            return;
        }
        float lookYaw = selectBestOpenYaw(level, chosenSpawn);
        boolean moved = chosenSpawn.distSqr(origin) > 16.0;
        if (moved) {
            level.setRespawnData(LevelData.RespawnData.of(Level.OVERWORLD, chosenSpawn, lookYaw, 0.0f));
        }
        player.fallDistance = 0.0f;
        player.teleportTo(
                level,
                chosenSpawn.getX() + 0.5,
                chosenSpawn.getY(),
                chosenSpawn.getZ() + 0.5,
                Set.of(),
                lookYaw,
                -6.0f,
                false
        );
    }

    private static boolean isSuitableOpenMeadowBase(ServerLevel level, BlockPos pos) {
        if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4) || !level.canSeeSky(pos)) {
            return false;
        }
        var biome = level.getBiome(pos);
        boolean meadowBiome = biome.is(Biomes.PLAINS)
                || biome.is(Biomes.SUNFLOWER_PLAINS)
                || biome.is(Biomes.MEADOW)
                || biome.is(Biomes.SAVANNA);
        if (!meadowBiome) {
            return false;
        }
        return scoreOpenMeadowSpot(level, pos) >= 42.0;
    }

    private static BlockPos findOpenMeadowSpawnSpot(ServerLevel level, BlockPos anchor) {
        var primary = level.findClosestBiome3d(
                holder -> holder.is(Biomes.PLAINS) || holder.is(Biomes.SUNFLOWER_PLAINS) || holder.is(Biomes.MEADOW),
                anchor,
                1600,
                32,
                32
        );
        BlockPos center = primary != null ? primary.getFirst() : null;
        if (center == null) {
            var fallback = level.findClosestBiome3d(
                    holder -> holder.is(Biomes.SAVANNA),
                    anchor,
                    1600,
                    32,
                    32
            );
            center = fallback != null ? fallback.getFirst() : anchor;
        }

        BlockPos bestPos = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int dx = -24; dx <= 24; dx += 8) {
            for (int dz = -24; dz <= 24; dz += 8) {
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                level.getChunk(x >> 4, z >> 4);
                int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                if (sy <= level.getMinY() + 2 || sy >= level.getMaxY() - 6) {
                    continue;
                }
                BlockPos cand = new BlockPos(x, sy, z);
                double score = scoreOpenMeadowSpot(level, cand);
                if (score > bestScore) {
                    bestScore = score;
                    bestPos = cand;
                }
            }
        }
        return bestScore > -20.0 ? bestPos : null;
    }

    private static double scoreOpenMeadowSpot(ServerLevel level, BlockPos pos) {
        BlockState ground = level.getBlockState(pos.below());
        BlockState surface = level.getBlockState(pos);
        if (ground.liquid() || surface.liquid() || surface.canOcclude() || !level.canSeeSky(pos)) {
            return -200.0;
        }
        double score = ground.is(Blocks.GRASS_BLOCK) ? 34.0 : 4.0;
        int minH = pos.getY();
        int maxH = pos.getY();
        int treeHits = 0;

        for (int ox = -12; ox <= 12; ox += 4) {
            for (int oz = -12; oz <= 12; oz += 4) {
                int sx = pos.getX() + ox;
                int sz = pos.getZ() + oz;
                if (!level.hasChunk(sx >> 4, sz >> 4)) {
                    continue;
                }
                int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sx, sz);
                minH = Math.min(minH, h);
                maxH = Math.max(maxH, h);
                BlockPos pSurf = new BlockPos(sx, h, sz);
                if (level.getBlockState(pSurf.below()).liquid()) {
                    score -= 18.0;
                } else if (level.getBlockState(pSurf.below()).is(Blocks.GRASS_BLOCK)) {
                    score += 1.2;
                }
                if (!level.canSeeSky(pSurf)) {
                    treeHits++;
                }
            }
        }
        int spread = maxH - minH;
        score += Math.max(-40.0, 22.0 - spread * 5.0);
        score -= treeHits * 8.0;
        return score;
    }

    private static float selectBestOpenYaw(ServerLevel level, BlockPos origin) {
        double bestYawRad = 0.0;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int step = 0; step < 12; step++) {
            double ang = (step / 12.0) * Math.PI * 2.0;
            double cos = Math.cos(ang);
            double sin = Math.sin(ang);
            int tx = origin.getX() + (int) Math.round(cos * 42.0);
            int tz = origin.getZ() + (int) Math.round(sin * 42.0);
            level.getChunk(tx >> 4, tz >> 4);
            int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, tx, tz);
            if (sy <= level.getMinY() + 2 || sy >= level.getMaxY() - 6) {
                continue;
            }
            BlockPos target = new BlockPos(tx, sy, tz);
            BlockState ground = level.getBlockState(target.below());
            if (ground.liquid() || level.getBlockState(target).liquid() || !level.canSeeSky(target)) {
                continue;
            }
            double score = ground.is(Blocks.GRASS_BLOCK) ? 30.0 : 0.0;
            score += scoreSightlineAndCanopy(level, origin.getX() + 0.5, origin.getY() + 1.5, origin.getZ() + 0.5, target, 1.0);
            if (score > bestScore) {
                bestScore = score;
                bestYawRad = ang;
            }
        }
        return (float) (Math.toDegrees(Math.atan2(Math.sin(bestYawRad), Math.cos(bestYawRad))) - 90.0);
    }

    /** Chests, furnaces, beds, signs: signs of a build that a crater must not land on. */
    private static boolean hasBlockEntityNear(ServerLevel level, int x, int z, int radius) {
        for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++) {
            for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                for (BlockPos pos : level.getChunk(cx, cz).getBlockEntitiesPos()) {
                    if (Math.abs(pos.getX() - x) <= radius && Math.abs(pos.getZ() - z) <= radius) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static BlockPos findForwardCraterSpot(ServerLevel level, ServerPlayer player, Vec3 flatFwd) {
        double baseYaw = Math.atan2(flatFwd.z, flatFwd.x);
        double[] angleOffsetsDeg = {0.0, 14.0, -14.0, 28.0, -28.0, 45.0, -45.0, 68.0, -68.0, 95.0, -95.0, 130.0, -130.0, 180.0};
        double[] distances = {42.0, 36.0, 50.0, 66.0, 84.0};

        BlockPos bestSpot = null;
        double bestScore = Double.NEGATIVE_INFINITY;

        for (double dist : distances) {
            for (double deg : angleOffsetsDeg) {
                double ang = baseYaw + Math.toRadians(deg);
                int cx = player.getBlockX() + (int) Math.round(Math.cos(ang) * dist);
                int cz = player.getBlockZ() + (int) Math.round(Math.sin(ang) * dist);
                if (!level.hasChunk(cx >> 4, cz >> 4) || hasBlockEntityNear(level, cx, cz, 16)) {
                    continue;
                }
                int sy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz);
                if (sy <= level.getMinY() + 2 || sy >= level.getMaxY() - 6) {
                    continue;
                }
                BlockPos groundPos = new BlockPos(cx, sy - 1, cz);
                BlockPos surfacePos = new BlockPos(cx, sy, cz);
                BlockState ground = level.getBlockState(groundPos);
                Block gBlock = ground.getBlock();
                boolean liquid = ground.liquid() || level.getBlockState(surfacePos).liquid();
                if (liquid || level.getBlockState(surfacePos).canOcclude() || !level.canSeeSky(surfacePos)) {
                    continue;
                }
                if (!(gBlock == Blocks.GRASS_BLOCK || gBlock == Blocks.DIRT || gBlock == Blocks.COARSE_DIRT
                        || gBlock == Blocks.SAND || gBlock == Blocks.RED_SAND || gBlock == Blocks.STONE
                        || gBlock == Blocks.PODZOL || gBlock == Blocks.SNOW_BLOCK || gBlock == Blocks.GRAVEL
                        || gBlock == Blocks.DEEPSLATE || gBlock == Blocks.MOSS_BLOCK || gBlock == Blocks.MYCELIUM
                        || gBlock == Blocks.TERRACOTTA || gBlock == Blocks.MUD)) {
                    continue;
                }
                double surfaceBonus = gBlock == Blocks.GRASS_BLOCK
                        ? 32.0
                        : (gBlock == Blocks.DIRT || gBlock == Blocks.COARSE_DIRT || gBlock == Blocks.PODZOL || gBlock == Blocks.MOSS_BLOCK ? 12.0 : -12.0);
                double score = surfaceBonus + scoreSightlineAndCanopy(
                        level,
                        player.getX(),
                        player.getY() + player.getEyeHeight(),
                        player.getZ(),
                        surfacePos,
                        Math.cos(Math.toRadians(deg))
                );
                if (score > bestScore) {
                    bestScore = score;
                    bestSpot = surfacePos;
                }
            }
        }
        return bestSpot;
    }

    private static double scoreSightlineAndCanopy(
            ServerLevel level,
            double px,
            double py,
            double pz,
            BlockPos target,
            double forwardAlignmentCos
    ) {
        double score = forwardAlignmentCos * 32.0;
        int minH = target.getY();
        int maxH = target.getY();
        int[][] offsets = {{6, 0}, {-6, 0}, {0, 6}, {0, -6}};
        for (int[] off : offsets) {
            int nx = target.getX() + off[0];
            int nz = target.getZ() + off[1];
            if (!level.hasChunk(nx >> 4, nz >> 4)) {
                continue;
            }
            int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx, nz);
            minH = Math.min(minH, h);
            maxH = Math.max(maxH, h);
            BlockPos rim = new BlockPos(nx, h, nz);
            if (!level.canSeeSky(rim)) {
                score -= 14.0;
            }
            if (level.getBlockState(rim.below()).liquid()) {
                score -= 16.0;
            }
        }
        score += 28.0 - (maxH - minH) * 6.5;

        double dyFromPlayer = Math.abs(target.getY() - (py - 1.5));
        score += dyFromPlayer <= 4.0 ? 18.0 : Math.max(-36.0, -4.0 * (dyFromPlayer - 4.0));

        // Check mid-corridor hills and tree canopies between viewer and landing site
        double[] fracs = {0.35, 0.70};
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (double frac : fracs) {
            int mx = (int) Math.round(px + (target.getX() + 0.5 - px) * frac);
            int mz = (int) Math.round(pz + (target.getZ() + 0.5 - pz) * frac);
            if (!level.hasChunk(mx >> 4, mz >> 4)) {
                continue;
            }
            int surfY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, mx, mz);
            double lineY = py + (target.getY() + 1.0 - py) * frac;
            if (surfY > lineY + 2.5) {
                score -= 45.0;
            }
            for (int yOff = 1; yOff <= 8; yOff++) {
                cursor.set(mx, surfY + yOff, mz);
                BlockState st = level.getBlockState(cursor);
                if (st.is(BlockTags.LEAVES) || st.is(BlockTags.LOGS)) {
                    score -= 14.0;
                }
            }
        }
        return score;
    }

    private static final class ActiveStrike {
        final BlockPos impactPos;
        final UUID focusPlayerUuid;
        final Vec3 focusStartPos;
        final double startX;
        final double startY;
        final double startZ;
        int elapsedTicks;

        ActiveStrike(
                BlockPos impactPos,
                UUID focusPlayerUuid,
                Vec3 focusStartPos,
                double startX,
                double startY,
                double startZ,
                int elapsedTicks
        ) {
            this.impactPos = impactPos;
            this.focusPlayerUuid = focusPlayerUuid;
            this.focusStartPos = focusStartPos;
            this.startX = startX;
            this.startY = startY;
            this.startZ = startZ;
            this.elapsedTicks = elapsedTicks;
        }
    }

    private static final class OuterBlastWave {
        final BlockPos center;
        final UUID focusPlayerUuid;
        int ringIndex = 0;

        OuterBlastWave(BlockPos center, UUID focusPlayerUuid) {
            this.center = center;
            this.focusPlayerUuid = focusPlayerUuid;
        }
    }

    private static final class CraterPlume {
        final BlockPos firePos;
        final UUID focusPlayerUuid;
        final List<BlockPos> trailWaypoints;
        int remainingTicks;
        int elapsedTicks;

        CraterPlume(BlockPos firePos, UUID focusPlayerUuid, List<BlockPos> trailWaypoints, int remainingTicks) {
            this.firePos = firePos;
            this.focusPlayerUuid = focusPlayerUuid;
            this.trailWaypoints = trailWaypoints;
            this.remainingTicks = remainingTicks;
            this.elapsedTicks = 0;
        }
    }
}
