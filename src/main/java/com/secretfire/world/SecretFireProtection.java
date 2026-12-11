package com.secretfire.world;

import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.block.entity.AncientAltarBlockEntity;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Protects Gizli Ateş blocks from accidental punch extinguishing, explosion destruction
 * at craters and Planet 9 landing shelters, and automatically reignites extinguished fires after
 * 60 ticks (3 seconds).
 */
public final class SecretFireProtection {
    public static final long REIGNITE_DELAY_TICKS = 60L;
    private static final long PUNCH_FEEDBACK_COOLDOWN_TICKS = 8L;

    private enum ReigniteKind {
        CRATER_SOUL_FIRE,
        ALTAR_SOUL_FIRE
    }

    private record LocationKey(ResourceKey<Level> dimension, BlockPos pos) {
    }

    private record PendingReignite(long triggerTick, ReigniteKind kind) {
    }

    private static final Map<UUID, Long> LAST_PUNCH_FEEDBACK = new ConcurrentHashMap<>();
    private static final Map<LocationKey, PendingReignite> PENDING_REIGNITES = new ConcurrentHashMap<>();

    private SecretFireProtection() {
    }

    public static void clearAll() {
        LAST_PUNCH_FEEDBACK.clear();
        PENDING_REIGNITES.clear();
    }

    public static void clearPlayer(UUID playerUuid) {
        if (playerUuid != null) {
            LAST_PUNCH_FEEDBACK.remove(playerUuid);
        }
    }

    /**
     * Prevents vanilla-style left-click punching from extinguishing any Gizli Ateş (Soul Fire) block.
     * Plays spark particles and a crisp heat/magnetic resonance chime instead.
     */
    public static InteractionResult onAttackBlock(Player player, Level world, BlockPos pos) {
        if (world == null || pos == null || !world.getBlockState(pos).is(Blocks.SOUL_FIRE)) {
            return InteractionResult.PASS;
        }
        if (world instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
            long now = serverLevel.getGameTime();
            Long prev = LAST_PUNCH_FEEDBACK.get(sp.getUUID());
            if (prev == null || now - prev >= PUNCH_FEEDBACK_COOLDOWN_TICKS) {
                LAST_PUNCH_FEEDBACK.put(sp.getUUID(), now);
                double fx = pos.getX() + 0.5;
                double fy = pos.getY() + 0.38;
                double fz = pos.getZ() + 0.5;
                serverLevel.sendParticles(
                        ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFE082),
                        fx, fy, fz, 10, 0.22, 0.18, 0.22, 0.05
                );
                serverLevel.sendParticles(ParticleTypes.FLAME, fx, fy, fz, 5, 0.16, 0.14, 0.16, 0.03);
                serverLevel.playSound(
                        null, fx, fy, fz,
                        SecretFireSounds.SANCTUARY_PULSE,
                        SoundSource.BLOCKS, 0.42f, 1.24f
                );
                serverLevel.playSound(
                        null, fx, fy, fz,
                        SecretFireSounds.RIFT_PULSE,
                        SoundSource.BLOCKS, 0.34f, 1.32f
                );
            }
        }
        return InteractionResult.FAIL;
    }

    public static void cancelPendingReignite(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return;
        }
        PENDING_REIGNITES.remove(new LocationKey(level.dimension(), pos.immutable()));
    }

    /**
     * Schedules 60-tick reignition whenever a tracked Soul Fire on a crater pedestal or a
     * lit Ancient Altar disappears due to water, block updates, or explosions.
     */
    public static void onTrackedSoulFireVanished(ServerLevel level, BlockPos firePos) {
        if (level == null || firePos == null || !level.isLoaded(firePos)) {
            return;
        }
        if (level.getBlockState(firePos).is(Blocks.SOUL_FIRE)) {
            return;
        }
        if (isOverworldCraterFirePos(level, firePos)) {
            scheduleIfAbsent(level, firePos, ReigniteKind.CRATER_SOUL_FIRE);
            return;
        }
        BlockPos below = firePos.below();
        if (!level.isLoaded(below)) {
            return;
        }
        BlockState belowState = level.getBlockState(below);
        boolean validBase = (belowState.is(SecretFireBlocks.ANCIENT_ALTAR)
                && belowState.hasProperty(AncientAltarBlock.LIT)
                && belowState.getValue(AncientAltarBlock.LIT));
        if (validBase) {
            scheduleIfAbsent(level, firePos, ReigniteKind.ALTAR_SOUL_FIRE);
        }
    }

    public static void tickServer(ServerLevel level) {
        if (level == null) {
            return;
        }
        long now = level.getGameTime();
        ResourceKey<Level> dim = level.dimension();

        // Periodically verify crater fire integrity every 10 ticks
        if (now % 10L == 0L) {
            if (dim == Level.OVERWORLD) {
                BlockPos craterFire = resolveOverworldCraterFire(level);
                if (craterFire != null && level.isLoaded(craterFire)
                        && !level.getBlockState(craterFire).is(Blocks.SOUL_FIRE)) {
                    scheduleIfAbsent(level, craterFire, ReigniteKind.CRATER_SOUL_FIRE);
                }
            }
        }

        if (PENDING_REIGNITES.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<LocationKey, PendingReignite>> it = PENDING_REIGNITES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<LocationKey, PendingReignite> entry = it.next();
            LocationKey key = entry.getKey();
            if (!key.dimension().equals(dim)) {
                continue;
            }
            PendingReignite pending = entry.getValue();
            if (now < pending.triggerTick()) {
                continue;
            }
            if (!level.isLoaded(key.pos())) {
                continue;
            }
            it.remove();
            executeReignite(level, key.pos(), pending.kind());
        }
    }

    private static void scheduleIfAbsent(ServerLevel level, BlockPos pos, ReigniteKind kind) {
        LocationKey key = new LocationKey(level.dimension(), pos.immutable());
        PENDING_REIGNITES.computeIfAbsent(key,
                ignored -> new PendingReignite(level.getGameTime() + REIGNITE_DELAY_TICKS, kind));
    }

    private static void executeReignite(ServerLevel level, BlockPos pos, ReigniteKind kind) {
        BlockPos below = pos.below();
        if (!level.isLoaded(below)) {
            return;
        }
        if (kind == ReigniteKind.CRATER_SOUL_FIRE) {
            BlockState belowState = level.getBlockState(below);
            if (!belowState.is(Blocks.SOUL_SOIL) && !belowState.is(Blocks.SOUL_SAND)) {
                level.setBlockAndUpdate(below, Blocks.SOUL_SOIL.defaultBlockState());
            }
        } else {
            BlockState belowState = level.getBlockState(below);
            boolean validBase = (belowState.is(SecretFireBlocks.ANCIENT_ALTAR)
                    && belowState.hasProperty(AncientAltarBlock.LIT)
                    && belowState.getValue(AncientAltarBlock.LIT));
            if (!validBase) {
                return;
            }
        }

        BlockState current = level.getBlockState(pos);
        if (current.is(Blocks.SOUL_FIRE)) {
            return;
        }
        if (current.isAir() || !current.getFluidState().isEmpty() || current.canBeReplaced()) {
            level.setBlockAndUpdate(pos, Blocks.SOUL_FIRE.defaultBlockState());
            if (kind == ReigniteKind.CRATER_SOUL_FIRE) {
                FireObserver.registerCraterFire(level, pos);
                AscensionTransitionManager.registerCraterGateway(level, pos);
            }
            playReigniteBurst(level, pos);
        }
    }

    private static void playReigniteBurst(ServerLevel level, BlockPos pos) {
        double fx = pos.getX() + 0.5;
        double fy = pos.getY() + 0.55;
        double fz = pos.getZ() + 0.5;
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, fx, fy, fz, 12, 0.22, 0.22, 0.22, 0.03);
        level.sendParticles(
                ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFE082),
                fx, fy + 0.1, fz, 10, 0.24, 0.24, 0.24, 0.04
        );
        level.playSound(null, fx, fy, fz, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.72f, 1.05f);
        level.playSound(null, fx, fy, fz, SecretFireSounds.SANCTUARY_PULSE, SoundSource.BLOCKS, 0.52f, 1.08f);
    }

    /**
     * Protects Overworld crater fires and Planet 9 landing shelter ready hearths
     * against Creeper/TNT explosions.
     */
    public static boolean isExplosionProtected(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        if (level.dimension() == Level.OVERWORLD) {
            BlockPos craterFire = resolveOverworldCraterFire(level);
            if (craterFire != null && isCraterColumnBlock(pos, craterFire)) {
                return true;
            }
            return AscensionTransitionManager.isCraterGatewayFire(level, pos)
                    || AscensionTransitionManager.isCraterGatewayFire(level, pos.above())
                    || AscensionTransitionManager.isCraterGatewayFire(level, pos.above(2));
        }

        if (!DeadEarthEnvironmentManager.isDeadEarth(level) || !level.isLoaded(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (state.is(SecretFireBlocks.ANCIENT_ALTAR)) {
            return true;
        }
        if (level.isLoaded(pos.below()) && level.getBlockState(pos.below()).is(SecretFireBlocks.ANCIENT_ALTAR)) {
            return true;
        }
        if (state.is(Blocks.SOUL_CAMPFIRE)
                || state.is(SecretFireBlocks.FIELD_HEATER)) {
            return isNearPlanet9ShelterAltar(level, pos);
        }
        if (state.is(Blocks.SOUL_SOIL) && level.isLoaded(pos.above())
                && level.getBlockState(pos.above()).is(Blocks.SOUL_CAMPFIRE)) {
            return isNearPlanet9ShelterAltar(level, pos.above());
        }
        return false;
    }

    private static boolean isNearPlanet9ShelterAltar(ServerLevel deadEarth, BlockPos pos) {
        Optional<BlockPos> savedShelter = DeadEarthSavedData.get(deadEarth).getLastLaunchShelter();
        if (savedShelter.isPresent()) {
            BlockPos sh = savedShelter.get();
            if (Math.abs(pos.getX() - sh.getX()) <= 8
                    && Math.abs(pos.getY() - sh.getY()) <= 4
                    && Math.abs(pos.getZ() - sh.getZ()) <= 8) {
                return true;
            }
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -6; dx <= 6; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -6; dz <= 6; dz++) {
                    cursor.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                    if (!deadEarth.isLoaded(cursor)) {
                        continue;
                    }
                    if (deadEarth.getBlockState(cursor).is(SecretFireBlocks.ANCIENT_ALTAR)
                            && deadEarth.getBlockEntity(cursor) instanceof AncientAltarBlockEntity altarBe
                            && altarBe.isAscensionColumn()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isCraterColumnBlock(BlockPos candidate, BlockPos craterFire) {
        return candidate.getX() == craterFire.getX()
                && candidate.getZ() == craterFire.getZ()
                && candidate.getY() >= craterFire.getY() - 2
                && candidate.getY() <= craterFire.getY();
    }

    private static boolean isOverworldCraterFirePos(ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD) {
            return false;
        }
        BlockPos crater = resolveOverworldCraterFire(level);
        return (crater != null && crater.equals(pos))
                || AscensionTransitionManager.isCraterGatewayFire(level, pos);
    }

    public static BlockPos resolveOverworldCraterFire(ServerLevel level) {
        if (level == null || level.getServer() == null) {
            return null;
        }
        ServerLevel deadEarth = level.getServer().getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
        if (deadEarth == null) {
            return null;
        }
        return DeadEarthSavedData.get(deadEarth).getCraterFirePos().orElse(null);
    }
}
