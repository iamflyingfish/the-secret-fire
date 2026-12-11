package com.secretfire.world;

import com.secretfire.SecretFireMod;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.nativebridge.SecretFireBridge.ModCommand;
import com.secretfire.network.MeteorStrikePayload;
import com.secretfire.network.SparkShowerStatePayload;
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
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Coordinates Overworld "Kıvılcım Yağmuru" (Spark Shower) nights, client synchronization,
 * falling golden meteors onto open natural terrain, and 2-minute sky smoke plumes.
 */
public final class SparkShowerManager {
    private static final int PLUME_DURATION_TICKS = 2400; // 2 minutes
    private static final int DESCENT_DURATION_TICKS = 56; // 2.8 seconds visible sky comet streak
    private static final int METEOR_MIN_DIST = 32;
    private static final int METEOR_MAX_DIST = 96;

    private static volatile boolean overworldActive = false;
    private static final List<DescendingMeteor> DESCENDING_METEORS = new ArrayList<>();
    private static final List<MeteorPlume> ACTIVE_PLUMES = new ArrayList<>();
    private static int distantPulseCountdown = -1;

    private SparkShowerManager() {
    }

    public static void clearAll() {
        overworldActive = false;
        DESCENDING_METEORS.clear();
        ACTIVE_PLUMES.clear();
        distantPulseCountdown = -1;
    }

    public static boolean isSparkShowerActive(ServerLevel level) {
        return level != null && level.dimension() == Level.OVERWORLD && overworldActive;
    }

    public static void onPlayerJoin(ServerPlayer player) {
        if (player.level() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD && overworldActive) {
            ServerPlayNetworking.send(player, new SparkShowerStatePayload(true, false));
        }
    }

    public static void onWorldTick(ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD) {
            return;
        }

        long dimHash = level.dimension().identifier().toString().hashCode();
        long worldTime = level.getGameTime();
        long timeOfDay = level.getOverworldClockTime() % 24000L;
        boolean clearWeather = !level.isRaining() && !level.isThundering();

        List<ServerPlayer> players = List.copyOf(level.players());
        int maxBond = 0;
        if (!overworldActive && !players.isEmpty() && timeOfDay >= 13000L && timeOfDay <= 13020L) {
            for (ServerPlayer player : players) {
                maxBond = Math.max(maxBond, SecretFireBridge.getBondScore(player.getStringUUID()));
            }
        }

        String json = SecretFireBridge.onWorldNightTick(
                dimHash,
                worldTime,
                timeOfDay,
                clearWeather,
                maxBond,
                !players.isEmpty()
        );
        List<ModCommand> cmds = SecretFireBridge.parseCommands(json);
        if (!cmds.isEmpty()) {
            CommandExecutor.executeAll(level, cmds);
        }

        tickDescendingMeteors(level);
        tickPlumes(level, worldTime);
        tickDistantPulseMilestone(level, players);
    }

    private static void tickDistantPulseMilestone(ServerLevel level, List<ServerPlayer> players) {
        if (distantPulseCountdown >= 0) {
            if (distantPulseCountdown == 26) {
                for (ServerPlayer sp : players) {
                    level.playSound(
                            null, sp.getX(), sp.getY() + 12.0, sp.getZ(),
                            SecretFireSounds.SANCTUARY_PULSE, SoundSource.AMBIENT,
                            0.64f, 0.72f
                    );
                }
            } else if (distantPulseCountdown == 0) {
                WhisperSubtitlePayload reply = new WhisperSubtitlePayload(
                        "⟦secretfire.world.t101⟧",
                        14, 96, 26, false
                );
                for (ServerPlayer sp : players) {
                    level.playSound(
                            null, sp.getX(), sp.getY() + 14.0, sp.getZ(),
                            SecretFireSounds.COSMIC_SWELL, SoundSource.AMBIENT,
                            0.52f, 0.68f
                    );
                    ServerPlayNetworking.send(sp, reply);
                }
            }
            distantPulseCountdown--;
            return;
        }

        if (!overworldActive || players.isEmpty() || level.getGameTime() % 20L != 0L) {
            return;
        }

        boolean alreadyHeard;
        try {
            alreadyHeard = SecretFireBridge.hasHeardDistantPulse();
        } catch (UnsatisfiedLinkError ignored) {
            return;
        }
        if (alreadyHeard) {
            return;
        }

        ServerPlayer eligible = null;
        for (ServerPlayer sp : players) {
            if (sp.isAlive() && !sp.isSpectator() && SecretFireBridge.getBondScore(sp.getStringUUID()) >= 55) {
                eligible = sp;
                break;
            }
        }
        if (eligible == null || !SecretFireBridge.tryClaimDistantPulse()) {
            return;
        }
        SecretFireMod.saveMemoryNow();

        BlockPos origin = FireObserver.findNearestActiveFire(level, eligible.blockPosition());
        if (origin == null) {
            origin = eligible.blockPosition().above();
        }
        double ox = origin.getX() + 0.5;
        double oy = origin.getY() + 1.2;
        double oz = origin.getZ() + 0.5;

        MeteorStrikePayload upwardSignal = new MeteorStrikePayload(
                ox, oy, oz,
                ox + 22.0, oy + 138.0, oz - 28.0,
                44
        );
        WhisperSubtitlePayload sendNotice = new WhisperSubtitlePayload(
                "⟦secretfire.world.t102⟧",
                10, 52, 16, false
        );
        level.playSound(null, ox, oy, oz, SecretFireSounds.COSMIC_SWELL, SoundSource.AMBIENT, 0.82f, 0.90f);
        level.playSound(null, ox, oy, oz, SecretFireSounds.EMBER_WHISPER, SoundSource.AMBIENT, 0.72f, 0.86f);
        for (ServerPlayer sp : players) {
            if (sp.distanceToSqr(ox, oy, oz) <= 192.0 * 192.0) {
                ServerPlayNetworking.send(sp, upwardSignal);
            }
            ServerPlayNetworking.send(sp, sendNotice);
        }
        distantPulseCountdown = 78;
    }

    public static void forceStart(ServerLevel level) {
        if (level == null || level.dimension() != Level.OVERWORLD) {
            return;
        }
        long dimHash = level.dimension().identifier().toString().hashCode();
        String json = SecretFireBridge.onForceSparkShower(dimHash, level.getGameTime());
        List<ModCommand> cmds = SecretFireBridge.parseCommands(json);
        if (!cmds.isEmpty()) {
            CommandExecutor.executeAll(level, cmds);
        }
    }

    public static void onRustStateChanged(ServerLevel level, boolean active) {
        if (level.dimension() != Level.OVERWORLD) {
            return;
        }
        boolean announce = active && !overworldActive;
        overworldActive = active;
        SparkShowerStatePayload payload = new SparkShowerStatePayload(active, announce);
        for (ServerPlayer player : List.copyOf(level.players())) {
            ServerPlayNetworking.send(player, payload);
        }
    }

    public static void spawnMeteoriteNearOnlinePlayer(ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD) {
            return;
        }
        List<ServerPlayer> players = List.copyOf(level.players());
        if (players.isEmpty()) {
            return;
        }
        RandomSource rand = level.getRandom();
        ServerPlayer target = players.get(rand.nextInt(players.size()));

        BlockPos impactPos = findOpenNaturalLandingSpot(level, target.blockPosition(), rand);
        if (impactPos == null) {
            return;
        }

        double offsetX = (rand.nextDouble() - 0.5) * 44.0;
        double offsetZ = (rand.nextDouble() - 0.5) * 44.0;
        double startX = impactPos.getX() + 0.5 + offsetX;
        double startY = impactPos.getY() + 92.0;
        double startZ = impactPos.getZ() + 0.5 + offsetZ;
        double endX = impactPos.getX() + 0.5;
        double endY = impactPos.getY() + 0.5;
        double endZ = impactPos.getZ() + 0.5;

        DESCENDING_METEORS.add(new DescendingMeteor(
                impactPos,
                startX,
                startY,
                startZ,
                0
        ));

        MeteorStrikePayload streakPayload = new MeteorStrikePayload(
                startX, startY, startZ, endX, endY, endZ, DESCENT_DURATION_TICKS
        );
        for (ServerPlayer viewer : players) {
            if (viewer.distanceToSqr(endX, endY, endZ) <= 192.0 * 192.0) {
                ServerPlayNetworking.send(viewer, streakPayload);
            }
        }
    }

    private static void tickDescendingMeteors(ServerLevel level) {
        if (DESCENDING_METEORS.isEmpty()) {
            return;
        }
        ColorParticleOption spark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);

        Iterator<DescendingMeteor> it = DESCENDING_METEORS.iterator();
        while (it.hasNext()) {
            DescendingMeteor meteor = it.next();
            meteor.elapsedTicks++;

            double t0 = Math.max(0.0, (meteor.elapsedTicks - 1) / (double) DESCENT_DURATION_TICKS);
            double t1 = Math.min(1.0, meteor.elapsedTicks / (double) DESCENT_DURATION_TICKS);
            double tx = meteor.impactPos.getX() + 0.5;
            double ty = meteor.impactPos.getY() + 0.5;
            double tz = meteor.impactPos.getZ() + 0.5;

            double vx = (tx - meteor.startX) / DESCENT_DURATION_TICKS;
            double vy = (ty - meteor.startY) / DESCENT_DURATION_TICKS;
            double vz = (tz - meteor.startZ) / DESCENT_DURATION_TICKS;
            for (int step = 0; step < 3; step++) {
                double frac = t0 + (t1 - t0) * (step / 3.0);
                double px = meteor.startX + (tx - meteor.startX) * frac;
                double py = meteor.startY + (ty - meteor.startY) * frac;
                double pz = meteor.startZ + (tz - meteor.startZ) * frac;
                double helix = frac * Math.PI * 10.0;
                level.sendParticles(spark, px + Math.cos(helix) * 0.18, py, pz + Math.sin(helix) * 0.18, 2, 0.10, 0.10, 0.10, 0.02);
                level.sendParticles(gold, px, py, pz, 2, 0.18, 0.18, 0.18, 0.03);
                level.sendParticles(ParticleTypes.FLAME, px - vx * 0.4, py - vy * 0.4, pz - vz * 0.4, 0, -vx * 0.05, 0.02, -vz * 0.05, 1.0);
            }

            if (meteor.elapsedTicks >= DESCENT_DURATION_TICKS) {
                completeMeteorImpact(level, meteor.impactPos);
                it.remove();
            }
        }
    }

    private static void completeMeteorImpact(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return;
        }
        BlockState existing = level.getBlockState(pos);
        if (!existing.isAir() && !existing.is(Blocks.SNOW) && !existing.canBeReplaced()) {
            return;
        }

        // Preserve terrain and structures: only place the glowing meteorite block on top of open natural ground
        level.setBlockAndUpdate(pos, SecretFireBlocks.EMBER_METEORITE.defaultBlockState());

        double x = pos.getX() + 0.5;
        double y = pos.getY() + 0.5;
        double z = pos.getZ() + 0.5;

        level.playSound(null, x, y, z, SecretFireSounds.COSMIC_SWELL, SoundSource.AMBIENT,
                SecretFireSounds.varyVolume(level.getRandom(), 0.24f),
                SecretFireSounds.varyPitch(level.getRandom(), 0.92f));
        level.playSound(null, x, y, z, SecretFireSounds.EMBER_WHISPER, SoundSource.AMBIENT,
                SecretFireSounds.varyVolume(level.getRandom(), 0.36f),
                SecretFireSounds.varyPitch(level.getRandom(), 0.94f));

        ColorParticleOption ivorySpark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption goldOrb = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
        level.sendParticles(ivorySpark, x, y + 0.4, z, 28, 0.9, 0.7, 0.9, 0.12);
        level.sendParticles(goldOrb, x, y + 0.4, z, 20, 0.8, 0.6, 0.8, 0.08);
        for (int i = 0; i < 12; i++) {
            double ang = (i / 12.0) * Math.PI * 2.0;
            level.sendParticles(ivorySpark, x + Math.cos(ang) * 0.45, y + 0.35, z + Math.sin(ang) * 0.45,
                    0, Math.cos(ang) * 0.22, 0.05, Math.sin(ang) * 0.22, 1.0);
        }

        ACTIVE_PLUMES.add(new MeteorPlume(pos, PLUME_DURATION_TICKS));
    }

    private static void tickPlumes(ServerLevel level, long worldTime) {
        if (ACTIVE_PLUMES.isEmpty()) {
            return;
        }
        ColorParticleOption goldGlow = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
        ColorParticleOption starSpark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFE082);

        Iterator<MeteorPlume> it = ACTIVE_PLUMES.iterator();
        while (it.hasNext()) {
            MeteorPlume plume = it.next();
            plume.remainingTicks--;
            if (plume.remainingTicks <= 0) {
                it.remove();
                continue;
            }
            if (!level.isLoaded(plume.pos)) {
                continue;
            }
            if (!level.getBlockState(plume.pos).is(SecretFireBlocks.EMBER_METEORITE)) {
                it.remove();
                continue;
            }
            if (worldTime % 4 == 0) {
                double px = plume.pos.getX() + 0.5;
                double py = plume.pos.getY() + 1.05;
                double pz = plume.pos.getZ() + 0.5;
                double spiral = worldTime * 0.18;
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, px, py, pz, 0, 0.0, 0.14, 0.0, 1.0);
                level.sendParticles(goldGlow, px + Math.cos(spiral) * 0.28, py + 0.35, pz + Math.sin(spiral) * 0.28, 0, 0.0, 0.06, 0.0, 1.0);
                if (worldTime % 8 == 0) {
                    level.sendParticles(starSpark, px - Math.cos(spiral) * 0.22, py + 0.9, pz - Math.sin(spiral) * 0.22, 1, 0.08, 0.40, 0.08, 0.06);
                }
            }
        }
    }

    private static BlockPos findOpenNaturalLandingSpot(ServerLevel level, BlockPos center, RandomSource rand) {
        for (int attempt = 0; attempt < 18; attempt++) {
            double angle = rand.nextDouble() * Math.PI * 2.0;
            double dist = METEOR_MIN_DIST + rand.nextDouble() * (METEOR_MAX_DIST - METEOR_MIN_DIST);
            int mx = center.getX() + (int) Math.round(Math.cos(angle) * dist);
            int mz = center.getZ() + (int) Math.round(Math.sin(angle) * dist);
            if (!level.hasChunk(mx >> 4, mz >> 4)) {
                continue;
            }

            int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, mx, mz);
            if (surfaceY <= level.getMinY() + 1 || surfaceY >= level.getMaxY() - 2) {
                continue;
            }

            BlockPos groundPos = new BlockPos(mx, surfaceY - 1, mz);
            BlockPos impactPos = new BlockPos(mx, surfaceY, mz);
            BlockState ground = level.getBlockState(groundPos);
            BlockState current = level.getBlockState(impactPos);

            if (!isNaturalSurfaceGround(ground)) {
                continue;
            }
            if (!current.isAir() && !current.is(Blocks.SNOW)) {
                continue;
            }
            if (!level.canSeeSky(impactPos)) {
                continue;
            }
            if (hasNearbyStructureBlocks(level, impactPos)) {
                continue;
            }
            return impactPos;
        }
        return null;
    }

    private static boolean isNaturalSurfaceGround(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.GRASS_BLOCK
                || block == Blocks.DIRT
                || block == Blocks.COARSE_DIRT
                || block == Blocks.PODZOL
                || block == Blocks.MYCELIUM
                || block == Blocks.SAND
                || block == Blocks.RED_SAND
                || block == Blocks.STONE
                || block == Blocks.DEEPSLATE
                || block == Blocks.SNOW_BLOCK
                || block == Blocks.GRAVEL
                || block == Blocks.TERRACOTTA
                || block == Blocks.RED_SANDSTONE
                || block == Blocks.SANDSTONE
                || block == Blocks.MOSS_BLOCK;
    }

    private static boolean hasNearbyStructureBlocks(ServerLevel level, BlockPos pos) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    cursor.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                    BlockState st = level.getBlockState(cursor);
                    if (st.isAir() || st.is(Blocks.SNOW) || st.is(Blocks.SHORT_GRASS) || st.is(Blocks.TALL_GRASS)) {
                        continue;
                    }
                    if (!isNaturalSurfaceGround(st) && !st.is(Blocks.TUFF) && !st.is(Blocks.ANDESITE)
                            && !st.is(Blocks.DIORITE) && !st.is(Blocks.GRANITE) && !st.is(Blocks.SANDSTONE)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static final class DescendingMeteor {
        final BlockPos impactPos;
        final double startX;
        final double startY;
        final double startZ;
        int elapsedTicks;

        DescendingMeteor(BlockPos impactPos, double startX, double startY, double startZ, int elapsedTicks) {
            this.impactPos = impactPos;
            this.startX = startX;
            this.startY = startY;
            this.startZ = startZ;
            this.elapsedTicks = elapsedTicks;
        }
    }

    private static final class MeteorPlume {
        final BlockPos pos;
        int remainingTicks;

        MeteorPlume(BlockPos pos, int remainingTicks) {
            this.pos = pos;
            this.remainingTicks = remainingTicks;
        }
    }
}
