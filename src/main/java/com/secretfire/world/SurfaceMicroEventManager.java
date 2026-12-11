package com.secretfire.world;

import com.secretfire.block.BrittleMethaneIceBlock;
import com.secretfire.block.FieldHeaterBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.network.LocalStormPayload;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Surface exploration micro-events on Planet 9 (secretfire:dead_earth):
 * 1. Sparse frozen supply sleds and abandoned drill rigs containing partial lantern fuel,
 *    chemical heat packs, scrap metal, and short expedition field logs.
 * 2. Narrow fissure cracks spanned by secretfire:brittle_methane_ice bridges.
 * 3. Local 25-40s static dust and frost storms in Magnetic Canyons / Sulfur Ash Basins
 *    that narrow visibility, kick up frost/ash/static gusts, and scramble Kutup İbresi.
 */
public final class SurfaceMicroEventManager {
    private static final double MIN_ORIGIN_DISTANCE_SQ = 165.0 * 165.0;
    private static final int SURFACE_MIN_Y = 58;
    private static final int SECTOR_SCAN_INTERVAL = 120;
    private static final int STORM_MIN_COOLDOWN_TICKS = 3200;
    private static final int STORM_MAX_COOLDOWN_TICKS = 4400;
    private static final int STORM_MIN_DURATION_TICKS = 500; // 25s
    private static final int STORM_MAX_DURATION_TICKS = 800; // 40s

    private static final Set<Long> EVALUATED_SECTORS = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> PLAYERS_IN_ACTIVE_STORM = ConcurrentHashMap.newKeySet();

    private static long nextStormTick = -1L;
    private static boolean stormActive = false;
    private static long stormStartTick = 0L;
    private static long stormEndTick = 0L;
    private static String activeStormZone = "";

    private static final int GEYSER_MIN_COOLDOWN_TICKS = 3600; // 3m
    private static final int GEYSER_MAX_COOLDOWN_TICKS = 6000; // 5m
    private static final int GEYSER_DURATION_TICKS = 260; // 13s
    private static long nextGeyserTick = -1L;
    private static BlockPos activeGeyserPos = null;
    private static long geyserEndTick = 0L;

    private static final int AURORA_MIN_COOLDOWN_TICKS = 4800; // 4m
    private static final int AURORA_MAX_COOLDOWN_TICKS = 7600; // ~6.3m
    private static final int AURORA_DURATION_TICKS = 360; // 18s
    private static long nextAuroraTick = -1L;
    private static long auroraEndTick = 0L;

    private SurfaceMicroEventManager() {
    }

    public static void clearAll() {
        EVALUATED_SECTORS.clear();
        PLAYERS_IN_ACTIVE_STORM.clear();
        nextStormTick = -1L;
        stormActive = false;
        stormStartTick = 0L;
        stormEndTick = 0L;
        activeStormZone = "";
        nextGeyserTick = -1L;
        activeGeyserPos = null;
        geyserEndTick = 0L;
        nextAuroraTick = -1L;
        auroraEndTick = 0L;
        BrittleMethaneIceBlock.clearAll();
    }

    public static void tick(ServerLevel level) {
        if (level == null || !DeadEarthEnvironmentManager.isDeadEarth(level)) {
            return;
        }
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) {
            return;
        }
        long now = level.getGameTime();

        if (now % SECTOR_SCAN_INTERVAL == 0L) {
            for (ServerPlayer player : players) {
                if (player.isSpectator() || player.getY() < SURFACE_MIN_Y) {
                    continue;
                }
                tryPopulateSectorNearPlayer(level, player);
            }
        }

        tickLocalStorms(level, players, now);
        tickGeothermalGeyser(level, players, now);
        tickMagneticAuroraSurge(level, players, now);
    }

    public static BlockPos getActiveGeyserPos() {
        return activeGeyserPos;
    }

    public static boolean isNearActiveGeyser(ServerPlayer player) {
        if (activeGeyserPos == null || player == null) {
            return false;
        }
        return player.distanceToSqr(activeGeyserPos.getX() + 0.5, activeGeyserPos.getY() + 0.5, activeGeyserPos.getZ() + 0.5) <= 8.5 * 8.5;
    }

    public static void calmStormNear(ServerLevel level, ServerPlayer player) {
        if (!stormActive || level == null || player == null) {
            return;
        }
        if (isPlayerInStormZone(level, player, activeStormZone)) {
            stormEndTick = Math.min(stormEndTick, level.getGameTime() + 1L);
        }
    }

    public static boolean isCompassDisrupted(ServerLevel level, ServerPlayer player) {
        if (!stormActive || level == null || player == null || player.getY() < SURFACE_MIN_Y) {
            return false;
        }
        return isPlayerInStormZone(level, player, activeStormZone);
    }

    private static void tryPopulateSectorNearPlayer(ServerLevel level, ServerPlayer player) {
        int sectorX = Mth.floor(player.getX()) >> 7; // 8x8 chunk grid (128x128 blocks)
        int sectorZ = Mth.floor(player.getZ()) >> 7;
        long sectorKey = ((long) sectorX << 32) ^ (sectorZ & 0xFFFFFFFFL);
        if (!EVALUATED_SECTORS.add(sectorKey)) {
            return;
        }
        // Persisted too: after a reload the same seeded anchor could otherwise land on a player build.
        if (!DeadEarthSavedData.get(level).tryMarkSectorEvaluated(sectorKey)) {
            return;
        }

        long seed = level.getSeed() ^ (sectorX * 341873128712L) ^ (sectorZ * 132897987541L) ^ 0x53464D45L;
        Random rng = new Random(seed);

        int candidateX = (sectorX << 7) + 28 + rng.nextInt(72);
        int candidateZ = (sectorZ << 7) + 28 + rng.nextInt(72);
        double distSq = (double) candidateX * candidateX + (double) candidateZ * candidateZ;
        if (distSq < MIN_ORIGIN_DISTANCE_SQ || !level.hasChunk(candidateX >> 4, candidateZ >> 4)) {
            return;
        }

        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, candidateX, candidateZ);
        if (surfaceY < SURFACE_MIN_Y || surfaceY > 180) {
            return;
        }
        BlockPos anchor = new BlockPos(candidateX, surfaceY, candidateZ);
        Holder<Biome> biome = level.getBiome(anchor);

        double roll = rng.nextDouble();
        if (roll < 0.24) {
            boolean preferDrill = biome.is(DeadEarthEnvironmentManager.MAGNETIC_CANYONS_BIOME_KEY)
                    || biome.is(DeadEarthEnvironmentManager.SULFUR_ASH_BASINS_BIOME_KEY);
            if (isAreaClearForMicroStructure(level, anchor, 22)) {
                if (preferDrill && rng.nextFloat() < 0.72f) {
                    buildAbandonedDrillRig(level, anchor, rng);
                } else if (!preferDrill && rng.nextFloat() < 0.70f) {
                    buildFrozenSupplySled(level, anchor, rng);
                } else {
                    buildAbandonedDrillRig(level, anchor, rng);
                }
            }
        } else if (roll < 0.52) {
            boolean icyBiome = biome.is(DeadEarthEnvironmentManager.FROZEN_METHANE_GLACIERS_BIOME_KEY)
                    || biome.is(DeadEarthEnvironmentManager.DEAD_EARTH_WASTES_BIOME_KEY);
            if (icyBiome && isAreaClearForMicroStructure(level, anchor, 16)) {
                buildBrittleFissureBridge(level, anchor, rng);
            }
        }
    }

    private static boolean isAreaClearForMicroStructure(ServerLevel level, BlockPos center, int radius) {
        if (!level.getBlockState(center.below()).isSolidRender()) {
            return false;
        }
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                int topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.getX() + dx, center.getZ() + dz);
                if (Math.abs(topY - center.getY()) > 2) {
                    return false;
                }
            }
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx += 4) {
            for (int dz = -radius; dz <= radius; dz += 4) {
                for (int dy = -6; dy <= 6; dy += 2) {
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (!level.isLoaded(cursor)) {
                        continue;
                    }
                    BlockState state = level.getBlockState(cursor);
                    if (state.is(SecretFireBlocks.ANCIENT_ALTAR)
                            || state.is(SecretFireBlocks.INSCRIBED_TABLET)
                            || state.is(Blocks.CHEST)
                            || state.is(SecretFireBlocks.BRITTLE_METHANE_ICE)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static void buildFrozenSupplySled(ServerLevel level, BlockPos base, Random rng) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos ground = base.offset(dx, -1, dz);
                if (level.getBlockState(ground).isAir()) {
                    level.setBlock(ground, SecretFireBlocks.FROZEN_BASALT_REGOLITH.defaultBlockState(), 3);
                }
                clearAboveIfSoft(level, base.offset(dx, 0, dz), 3);
            }
        }
        BlockState runner = Blocks.POLISHED_BLACKSTONE_SLAB.defaultBlockState();
        BlockState deck = Blocks.SPRUCE_PLANKS.defaultBlockState();
        level.setBlock(base.offset(-1, 0, -1), runner, 3);
        level.setBlock(base.offset(-1, 0, 0), runner, 3);
        level.setBlock(base.offset(-1, 0, 1), runner, 3);
        level.setBlock(base.offset(1, 0, -1), runner, 3);
        level.setBlock(base.offset(1, 0, 0), runner, 3);
        level.setBlock(base.offset(1, 0, 1), runner, 3);
        level.setBlock(base.offset(0, 0, -1), deck, 3);
        level.setBlock(base.offset(0, 0, 0), deck, 3);
        level.setBlock(base.offset(0, 0, 1), Blocks.SNOW_BLOCK.defaultBlockState(), 3);

        BlockPos chestPos = base.above();
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH), 3);
        level.setBlock(base.offset(0, 1, -1), Blocks.COBBLESTONE_WALL.defaultBlockState(), 3);
        level.setBlock(base.offset(-1, 1, 0), Blocks.SOUL_LANTERN.defaultBlockState(), 3);

        if (level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
            fillSupplySledChest(chest, rng);
        }
    }

    private static void buildAbandonedDrillRig(ServerLevel level, BlockPos base, Random rng) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos ground = base.offset(dx, -1, dz);
                if (level.getBlockState(ground).isAir()) {
                    level.setBlock(ground, Blocks.COBBLED_DEEPSLATE.defaultBlockState(), 3);
                }
                clearAboveIfSoft(level, base.offset(dx, 0, dz), 4);
            }
        }
        level.setBlock(base, Blocks.HOPPER.defaultBlockState(), 3);
        level.setBlock(base.above(1), Blocks.IRON_BARS.defaultBlockState(), 3);
        level.setBlock(base.above(2), Blocks.IRON_BARS.defaultBlockState(), 3);
        level.setBlock(base.above(3), Blocks.DEEPSLATE_TILE_SLAB.defaultBlockState(), 3);
        level.setBlock(base.offset(1, 0, 0), Blocks.COBBLED_DEEPSLATE_WALL.defaultBlockState(), 3);
        level.setBlock(base.offset(1, 1, 0), Blocks.COBBLED_DEEPSLATE_SLAB.defaultBlockState(), 3);
        level.setBlock(base.offset(-1, 0, 1),
                SecretFireBlocks.FIELD_HEATER.defaultBlockState()
                        .setValue(FieldHeaterBlock.LIT, false)
                        .setValue(FieldHeaterBlock.FUEL, 0),
                3);

        BlockPos chestPos = base.offset(-1, 0, 0);
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST), 3);
        if (level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
            fillDrillRigChest(chest, rng);
        }
    }

    private static void buildBrittleFissureBridge(ServerLevel level, BlockPos center, Random rng) {
        boolean eastWest = rng.nextBoolean();
        int halfLen = 2;
        for (int along = -halfLen; along <= halfLen; along++) {
            for (int across = 0; across <= 1; across++) {
                int dx = eastWest ? along : across;
                int dz = eastWest ? across : along;
                BlockPos top = center.offset(dx, -1, dz);
                for (int d = 1; d <= 4; d++) {
                    level.setBlock(top.below(d), Blocks.AIR.defaultBlockState(), 3);
                }
                level.setBlock(top.below(5), SecretFireBlocks.FROZEN_METHANE.defaultBlockState(), 3);
                if (Math.abs(along) <= 1) {
                    level.setBlock(top, SecretFireBlocks.BRITTLE_METHANE_ICE.defaultBlockState(), 3);
                } else {
                    level.setBlock(top, Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        // Ice rims around both edges so the bridge stands out naturally
        for (int along = -halfLen - 1; along <= halfLen + 1; along++) {
            int dxA = eastWest ? along : -1;
            int dzA = eastWest ? -1 : along;
            int dxB = eastWest ? along : 2;
            int dzB = eastWest ? 2 : along;
            level.setBlock(center.offset(dxA, -1, dzA), Blocks.PACKED_ICE.defaultBlockState(), 3);
            level.setBlock(center.offset(dxB, -1, dzB), Blocks.PACKED_ICE.defaultBlockState(), 3);
        }
    }

    private static void clearAboveIfSoft(ServerLevel level, BlockPos pos, int height) {
        for (int dy = 0; dy < height; dy++) {
            BlockPos target = pos.above(dy);
            if (!level.getBlockState(target).isAir()) {
                level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    private static void fillSupplySledChest(ChestBlockEntity chest, Random rng) {
        ItemStack lantern = new ItemStack(SecretFireItems.EMBER_LANTERN);
        EmberLanternItem.setCharge(lantern, 16 + rng.nextInt(26));
        chest.setItem(10, lantern);
        chest.setItem(12, new ItemStack(SecretFireItems.CHEMICAL_HEAT_PACK, 1 + rng.nextInt(2)));
        chest.setItem(14, new ItemStack(SecretFireItems.METHANE_SHARD, 2 + rng.nextInt(3)));
        chest.setItem(16, new ItemStack(Items.IRON_INGOT, 2 + rng.nextInt(3)));
        if (rng.nextFloat() < 0.65f) {
            chest.setItem(4, new ItemStack(SecretFireItems.PYRITE_INGOT, 1 + rng.nextInt(2)));
        }
        chest.setItem(22, createFieldNote(
                "⟦secretfire.world.t103⟧",
                List.of(
                        com.secretfire.text.Tx.c("⟦secretfire.world.t104⟧").withStyle(ChatFormatting.GRAY),
                        com.secretfire.text.Tx.c("⟦secretfire.world.t105⟧").withStyle(ChatFormatting.AQUA)
                )
        ));
    }

    private static void fillDrillRigChest(ChestBlockEntity chest, Random rng) {
        chest.setItem(10, new ItemStack(SecretFireItems.METHANE_SHARD, 3 + rng.nextInt(4)));
        chest.setItem(12, new ItemStack(SecretFireItems.RAW_PYRITE, 2 + rng.nextInt(3)));
        chest.setItem(14, new ItemStack(Items.IRON_INGOT, 2 + rng.nextInt(4)));
        chest.setItem(16, new ItemStack(SecretFireItems.CHEMICAL_HEAT_PACK, 1));
        ItemStack wornPick = new ItemStack(Items.IRON_PICKAXE);
        wornPick.setDamageValue(wornPick.getMaxDamage() / 2);
        chest.setItem(4, wornPick);
        chest.setItem(22, createFieldNote(
                "⟦secretfire.world.t106⟧",
                List.of(
                        com.secretfire.text.Tx.c("⟦secretfire.world.t107⟧").withStyle(ChatFormatting.GRAY),
                        com.secretfire.text.Tx.c("⟦secretfire.world.t108⟧").withStyle(ChatFormatting.AQUA)
                )
        ));
    }

    private static ItemStack createFieldNote(String title, List<Component> loreLines) {
        ItemStack note = new ItemStack(Items.PAPER);
        note.set(DataComponents.CUSTOM_NAME, com.secretfire.text.Tx.c(title).withStyle(ChatFormatting.GOLD));
        note.set(DataComponents.LORE, new ItemLore(loreLines));
        return note;
    }

    private static void tickLocalStorms(ServerLevel level, List<ServerPlayer> players, long now) {
        if (nextStormTick < 0L) {
            nextStormTick = now + STORM_MIN_COOLDOWN_TICKS
                    + level.getRandom().nextInt(STORM_MAX_COOLDOWN_TICKS - STORM_MIN_COOLDOWN_TICKS);
            return;
        }

        if (!stormActive && now >= nextStormTick) {
            String candidateZone = findCandidateStormZone(level, players);
            if (!candidateZone.isEmpty()) {
                stormActive = true;
                stormStartTick = now;
                stormEndTick = now + STORM_MIN_DURATION_TICKS
                        + level.getRandom().nextInt(STORM_MAX_DURATION_TICKS - STORM_MIN_DURATION_TICKS + 1);
                activeStormZone = candidateZone;
            } else {
                nextStormTick = now + 400L;
            }
        }

        if (!stormActive) {
            return;
        }

        if (now >= stormEndTick) {
            for (UUID id : new HashSet<>(PLAYERS_IN_ACTIVE_STORM)) {
                ServerPlayer sp = level.getServer().getPlayerList().getPlayer(id);
                if (sp != null) {
                    ServerPlayNetworking.send(sp, new LocalStormPayload(false, 0.0f, ""));
                    ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(
                            "⟦secretfire.world.t109⟧", 6, 48, 16, false));
                }
            }
            PLAYERS_IN_ACTIVE_STORM.clear();
            stormActive = false;
            activeStormZone = "";
            nextStormTick = now + STORM_MIN_COOLDOWN_TICKS
                    + level.getRandom().nextInt(STORM_MAX_COOLDOWN_TICKS - STORM_MIN_COOLDOWN_TICKS);
            return;
        }

        float totalDuration = Math.max(1.0f, (float) (stormEndTick - stormStartTick));
        float progress = Mth.clamp((now - stormStartTick) / totalDuration, 0.0f, 1.0f);
        float intensity = Mth.sin(progress * Mth.PI);
        intensity = Mth.clamp(intensity * 1.15f, 0.15f, 1.0f);

        boolean syncNow = (now % 5L == 0L);
        for (ServerPlayer player : players) {
            boolean inStorm = isPlayerInStormZone(level, player, activeStormZone);
            if (inStorm) {
                if (PLAYERS_IN_ACTIVE_STORM.add(player.getUUID())) {
                    ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                            "⟦secretfire.world.t110⟧",
                            8, 68, 20, false));
                }
                if (syncNow) {
                    ServerPlayNetworking.send(player, new LocalStormPayload(true, intensity, activeStormZone));
                }
                spawnStormParticlesAndSound(level, player, intensity, now);
            } else if (PLAYERS_IN_ACTIVE_STORM.remove(player.getUUID())) {
                ServerPlayNetworking.send(player, new LocalStormPayload(false, 0.0f, ""));
            }
        }
        // Players who left the dimension mid-storm are not in this level list: stop their storm too.
        if (!PLAYERS_IN_ACTIVE_STORM.isEmpty()) {
            for (UUID id : new HashSet<>(PLAYERS_IN_ACTIVE_STORM)) {
                ServerPlayer sp = level.getServer().getPlayerList().getPlayer(id);
                if (sp == null || sp.level() != level) {
                    PLAYERS_IN_ACTIVE_STORM.remove(id);
                    if (sp != null) {
                        ServerPlayNetworking.send(sp, new LocalStormPayload(false, 0.0f, ""));
                    }
                }
            }
        }
    }

    public static void clearPlayer(UUID playerUuid) {
        if (playerUuid != null) {
            PLAYERS_IN_ACTIVE_STORM.remove(playerUuid);
        }
    }

    private static String findCandidateStormZone(ServerLevel level, List<ServerPlayer> players) {
        for (ServerPlayer player : players) {
            if (player.isSpectator() || player.getY() < SURFACE_MIN_Y) {
                continue;
            }
            if (player.blockPosition().distToCenterSqr(0.5, player.getY(), 0.5) < 140.0 * 140.0) {
                continue;
            }
            Holder<Biome> biome = level.getBiome(player.blockPosition());
            if (biome.is(DeadEarthEnvironmentManager.MAGNETIC_CANYONS_BIOME_KEY)) {
                return "magnetic_canyons";
            }
            if (biome.is(DeadEarthEnvironmentManager.SULFUR_ASH_BASINS_BIOME_KEY)) {
                return "sulfur_ash_basins";
            }
        }
        return "";
    }

    private static boolean isPlayerInStormZone(ServerLevel level, ServerPlayer player, String zone) {
        if (zone == null || zone.isEmpty() || player.getY() < SURFACE_MIN_Y) {
            return false;
        }
        if (player.blockPosition().distToCenterSqr(0.5, player.getY(), 0.5) < 128.0 * 128.0) {
            return false;
        }
        Holder<Biome> biome = level.getBiome(player.blockPosition());
        if ("magnetic_canyons".equals(zone)) {
            return biome.is(DeadEarthEnvironmentManager.MAGNETIC_CANYONS_BIOME_KEY);
        }
        if ("sulfur_ash_basins".equals(zone)) {
            return biome.is(DeadEarthEnvironmentManager.SULFUR_ASH_BASINS_BIOME_KEY);
        }
        return false;
    }

    private static void spawnStormParticlesAndSound(
            ServerLevel level,
            ServerPlayer player,
            float intensity,
            long now
    ) {
        var rng = level.getRandom();
        boolean sulfur = "sulfur_ash_basins".equals(activeStormZone);
        int count = Math.max(4, Math.round(10 * intensity));
        for (int i = 0; i < count; i++) {
            double px = player.getX() + (rng.nextDouble() - 0.5) * 18.0;
            double py = player.getY() + 0.4 + rng.nextDouble() * 4.5;
            double pz = player.getZ() + (rng.nextDouble() - 0.5) * 18.0;
            level.sendParticles(
                    sulfur ? ParticleTypes.ASH : ParticleTypes.SNOWFLAKE,
                    px, py, pz,
                    1, 0.35, 0.08, 0.35, 0.05
            );
            if ((i & 3) == 0) {
                level.sendParticles(
                        ParticleTypes.WHITE_ASH,
                        px, py + 0.5, pz,
                        1, 0.45, 0.06, 0.45, 0.04
                );
            }
        }
        if (now % 14L == 0L && rng.nextFloat() < 0.65f * intensity) {
            double sx = player.getX() + (rng.nextDouble() - 0.5) * 12.0;
            double sy = player.getY() + 1.0 + rng.nextDouble() * 3.0;
            double sz = player.getZ() + (rng.nextDouble() - 0.5) * 12.0;
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, sx, sy, sz, 3, 0.25, 0.25, 0.25, 0.02);
        }
        if (now % 55L == 0L) {
            level.playSound(
                    null, player.getX(), player.getY() + 1.2, player.getZ(),
                    SecretFireSounds.CRYO_CRYSTAL_SHIMMER, SoundSource.AMBIENT,
                    0.20f * intensity, SecretFireSounds.varyPitch(0.92f)
            );
        }
    }

    private static void tickGeothermalGeyser(ServerLevel level, List<ServerPlayer> players, long now) {
        if (nextGeyserTick < 0L) {
            nextGeyserTick = now + 1800L + level.getRandom().nextInt(1800);
            return;
        }
        if (activeGeyserPos == null && now >= nextGeyserTick) {
            for (ServerPlayer player : players) {
                if (player.isSpectator() || player.getY() < SURFACE_MIN_Y) {
                    continue;
                }
                var rng = level.getRandom();
                double angle = rng.nextDouble() * Math.PI * 2.0;
                double dist = 16.0 + rng.nextDouble() * 12.0;
                int gx = Mth.floor(player.getX() + Math.cos(angle) * dist);
                int gz = Mth.floor(player.getZ() + Math.sin(angle) * dist);
                if (!level.hasChunk(gx >> 4, gz >> 4)) {
                    continue;
                }
                int gy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, gx, gz);
                if (gy < SURFACE_MIN_Y || gy > 180) {
                    continue;
                }
                activeGeyserPos = new BlockPos(gx, gy, gz);
                geyserEndTick = now + GEYSER_DURATION_TICKS;
                level.playSound(null, gx + 0.5, gy + 0.5, gz + 0.5,
                        SecretFireSounds.SULFUR_FISSURE, SoundSource.AMBIENT, 0.72f, 0.78f);
                ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                        "⟦secretfire.world.t111⟧",
                        8, 64, 18, false));
                break;
            }
            if (activeGeyserPos == null) {
                nextGeyserTick = now + 400L;
            }
            return;
        }
        if (activeGeyserPos == null) {
            return;
        }
        double cx = activeGeyserPos.getX() + 0.5;
        double cy = activeGeyserPos.getY() + 0.2;
        double cz = activeGeyserPos.getZ() + 0.5;
        if (now % 2L == 0L) {
            var amber = net.minecraft.core.particles.ColorParticleOption.create(
                    com.secretfire.particle.SecretFireParticles.GLOW_ORB, 0xFF9124);
            var spark = net.minecraft.core.particles.ColorParticleOption.create(
                    com.secretfire.particle.SecretFireParticles.STAR_SPARK, 0xFFF5D6);
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, cx, cy + 0.4, cz, 3, 0.35, 1.4, 0.35, 0.04);
            level.sendParticles(amber, cx, cy + 0.8, cz, 4, 0.30, 1.6, 0.30, 0.05);
            level.sendParticles(spark, cx, cy + 1.2, cz, 2, 0.25, 1.2, 0.25, 0.07);
        }
        if (now % 30L == 0L) {
            level.playSound(null, cx, cy + 0.8, cz,
                    net.minecraft.sounds.SoundEvents.LAVA_AMBIENT, SoundSource.AMBIENT, 0.45f, 0.68f);
        }
        if (now >= geyserEndTick) {
            var rng = level.getRandom();
            int dropCount = 1 + rng.nextInt(2);
            var rewardItem = rng.nextFloat() < 0.42f
                    ? SecretFireItems.THERMONITE_CRYSTAL
                    : SecretFireItems.SULFUR_CHUNK;
            var stack = new net.minecraft.world.item.ItemStack(rewardItem, dropCount);
            var entity = new net.minecraft.world.entity.item.ItemEntity(level, cx, cy + 0.8, cz, stack);
            entity.setDeltaMovement((rng.nextDouble() - 0.5) * 0.16, 0.34, (rng.nextDouble() - 0.5) * 0.16);
            level.addFreshEntity(entity);
            level.playSound(null, cx, cy + 0.6, cz,
                    net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH, SoundSource.AMBIENT, 0.50f, 0.72f);
            activeGeyserPos = null;
            nextGeyserTick = now + GEYSER_MIN_COOLDOWN_TICKS
                    + rng.nextInt(GEYSER_MAX_COOLDOWN_TICKS - GEYSER_MIN_COOLDOWN_TICKS);
        }
    }

    private static void tickMagneticAuroraSurge(ServerLevel level, List<ServerPlayer> players, long now) {
        if (nextAuroraTick < 0L) {
            nextAuroraTick = now + 2600L + level.getRandom().nextInt(2400);
            return;
        }
        if (auroraEndTick == 0L && now >= nextAuroraTick) {
            boolean anySurface = false;
            for (ServerPlayer player : players) {
                if (!player.isSpectator() && player.getY() >= SURFACE_MIN_Y && level.canSeeSky(player.blockPosition().above())) {
                    anySurface = true;
                    break;
                }
            }
            if (!anySurface) {
                nextAuroraTick = now + 400L;
                return;
            }
            auroraEndTick = now + AURORA_DURATION_TICKS;
            for (ServerPlayer player : players) {
                if (player.isSpectator() || player.getY() < SURFACE_MIN_Y) {
                    continue;
                }
                ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                        "⟦secretfire.world.t112⟧",
                        8, 72, 20, false));
                level.playSound(null, player.getX(), player.getY() + 3.0, player.getZ(),
                        SecretFireSounds.CRYO_CRYSTAL_SHIMMER, SoundSource.AMBIENT, 0.56f, 1.18f);
                var lantern = com.secretfire.item.EmberLanternItem.findHeldOrCarriedLantern(player, false);
                if (!lantern.isEmpty()) {
                    int cur = com.secretfire.item.EmberLanternItem.getCharge(lantern);
                    com.secretfire.item.EmberLanternItem.setCharge(lantern,
                            Math.min(com.secretfire.item.EmberLanternItem.MAX_CHARGE, cur + 15));
                }
            }
            return;
        }
        if (auroraEndTick == 0L) {
            return;
        }
        if (now >= auroraEndTick) {
            auroraEndTick = 0L;
            nextAuroraTick = now + AURORA_MIN_COOLDOWN_TICKS
                    + level.getRandom().nextInt(AURORA_MAX_COOLDOWN_TICKS - AURORA_MIN_COOLDOWN_TICKS);
            return;
        }
        var rng = level.getRandom();
        var cyan = net.minecraft.core.particles.ColorParticleOption.create(
                com.secretfire.particle.SecretFireParticles.STAR_SPARK, 0x42F5E6);
        for (ServerPlayer player : players) {
            if (player.isSpectator() || player.getY() < SURFACE_MIN_Y) {
                continue;
            }
            if (now % 4L == 0L) {
                for (int i = 0; i < 4; i++) {
                    double px = player.getX() + (rng.nextDouble() - 0.5) * 16.0;
                    double py = player.getY() + 3.5 + rng.nextDouble() * 5.0;
                    double pz = player.getZ() + (rng.nextDouble() - 0.5) * 16.0;
                    level.sendParticles(cyan, px, py, pz, 1, 0.25, 0.15, 0.25, 0.02);
                }
            }
            if (now % 40L == 0L) {
                player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.SPEED, 65, 1, true, false, true));
                player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.JUMP_BOOST, 65, 0, true, false, true));
                player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.NIGHT_VISION, 260, 0, true, false, true));
            }
        }
    }
}
