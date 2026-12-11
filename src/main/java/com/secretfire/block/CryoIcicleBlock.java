package com.secretfire.block;

import com.secretfire.entity.SeismicHunterEntity;
import com.secretfire.item.SecretFireItems;
import com.secretfire.sound.SecretFireSounds;
import com.secretfire.world.SeismicSpatialGridManager;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Buz Sarkıtı (secretfire:cryo_icicle):
 * Fragile ceiling stalactite found in Upper Permafrost & Ice Caves (Y: 65 - 120).
 * Sprinting or breaking blocks within 6 blocks vibrates the ceiling, causing the icicle
 * to crack and shed frost dust for 15-20 ticks before snapping, falling, dealing impact
 * damage below, and emitting a seismic vibration pulse to nearby Seismic Hunters.
 */
public class CryoIcicleBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(3.0, 1.0, 3.0, 13.0, 16.0, 13.0);
    public static final int VIBRATION_TRIGGER_RADIUS = 6;

    private static final Map<ServerLevel, Long2ObjectOpenHashMap<PendingCollapse>> PENDING_COLLAPSES = new WeakHashMap<>();

    private record PendingCollapse(BlockPos anchorPos, long startTick, long fallAtTick, UUID causeUuid) {
    }

    public static void clearAll() {
        synchronized (PENDING_COLLAPSES) {
            PENDING_COLLAPSES.clear();
        }
    }

    public CryoIcicleBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos above = pos.above();
        BlockState aboveState = level.getBlockState(above);
        return aboveState.isFaceSturdy(level, above, Direction.DOWN)
                || aboveState.is(this)
                || aboveState.is(Blocks.PACKED_ICE)
                || aboveState.is(Blocks.BLUE_ICE)
                || aboveState.is(SecretFireBlocks.COSMIC_ICE)
                || aboveState.is(SecretFireBlocks.FROZEN_METHANE);
    }

    @Override
    protected BlockState updateShape(
            BlockState state,
            LevelReader level,
            ScheduledTickAccess scheduledTickAccess,
            BlockPos pos,
            Direction direction,
            BlockPos neighborPos,
            BlockState neighborState,
            RandomSource random
    ) {
        if (direction == Direction.UP && !state.canSurvive(level, pos)) {
            scheduledTickAccess.scheduleTick(pos, this, 1);
        }
        return super.updateShape(state, level, scheduledTickAccess, pos, direction, neighborPos, neighborState, random);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.canSurvive(level, pos)) {
            collapseIcicle(level, pos, null);
        }
    }

    /**
     * Scans a 6-block radius around a sprinting player or broken block for hanging cryo_icicle blocks
     * and schedules a 15-20 tick pre-drop crackle & frost-dust telegraph before detachment.
     */
    public static void triggerNearbyIcicleCollapse(ServerLevel level, BlockPos sourcePos, LivingEntity cause) {
        if (level == null || sourcePos == null) {
            return;
        }
        int r = VIBRATION_TRIGGER_RADIUS;
        int rSq = r * r;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int horizSq = dx * dx + dz * dz;
                if (horizSq > rSq) {
                    continue;
                }
                int wx = sourcePos.getX() + dx;
                int wz = sourcePos.getZ() + dz;
                if (!level.hasChunk(wx >> 4, wz >> 4)) {
                    continue;
                }
                for (int dy = -2; dy <= r + 3; dy++) {
                    cursor.set(wx, sourcePos.getY() + dy, wz);
                    if (level.getBlockState(cursor).is(SecretFireBlocks.CRYO_ICICLE)) {
                        scheduleCollapseWithWarning(level, cursor.immutable(), cause);
                    }
                }
            }
        }
    }

    /**
     * Schedules an icicle detachment 15-20 ticks in the future while immediately playing an ice-crack
     * warning sound and dripping fine frost dust from the icicle tip.
     */
    public static void scheduleCollapseWithWarning(ServerLevel level, BlockPos iciclePos, LivingEntity cause) {
        if (level == null || iciclePos == null || !level.getBlockState(iciclePos).is(SecretFireBlocks.CRYO_ICICLE)) {
            return;
        }
        BlockPos anchor = iciclePos;
        int climb = 0;
        while (climb < 6 && level.getBlockState(anchor.above()).is(SecretFireBlocks.CRYO_ICICLE)) {
            anchor = anchor.above();
            climb++;
        }
        long packed = anchor.asLong();
        long now = level.getGameTime();
        int delay = 15 + level.getRandom().nextInt(6); // 15..20 ticks warning window

        synchronized (PENDING_COLLAPSES) {
            Long2ObjectOpenHashMap<PendingCollapse> map = PENDING_COLLAPSES.computeIfAbsent(level, k -> new Long2ObjectOpenHashMap<>());
            if (map.containsKey(packed)) {
                return;
            }
            map.put(packed, new PendingCollapse(anchor.immutable(), now, now + delay, cause != null ? cause.getUUID() : null));
        }

        BlockPos tip = findLowestIcicleTip(level, anchor);
        double tx = tip.getX() + 0.5;
        double ty = tip.getY() + 0.08;
        double tz = tip.getZ() + 0.5;
        level.playSound(
                null, tx, ty + 0.5, tz,
                SecretFireSounds.DEAD_EARTH_ICE_CRACK, SoundSource.BLOCKS,
                SecretFireSounds.varyVolume(level.getRandom(), 0.72f),
                SecretFireSounds.varyPitch(level.getRandom(), 1.34f)
        );
        level.playSound(
                null, tx, ty + 0.5, tz,
                SoundEvents.GLASS_HIT, SoundSource.BLOCKS,
                0.48f,
                1.52f
        );
        emitFrostDustParticles(level, tx, ty, tz);
    }

    public static void tickPendingCollapses(ServerLevel level) {
        if (level == null) {
            return;
        }
        Long2ObjectOpenHashMap<PendingCollapse> map;
        synchronized (PENDING_COLLAPSES) {
            map = PENDING_COLLAPSES.get(level);
            if (map == null || map.isEmpty()) {
                return;
            }
        }

        long now = level.getGameTime();
        java.util.ArrayList<PendingCollapse> readyToFall = null;
        synchronized (PENDING_COLLAPSES) {
            ObjectIterator<Long2ObjectMap.Entry<PendingCollapse>> it = map.long2ObjectEntrySet().fastIterator();
            while (it.hasNext()) {
                PendingCollapse entry = it.next().getValue();
                BlockPos pos = entry.anchorPos();
                if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                        || !level.getBlockState(pos).is(SecretFireBlocks.CRYO_ICICLE)) {
                    it.remove();
                    continue;
                }
                if (now >= entry.fallAtTick()) {
                    it.remove();
                    if (readyToFall == null) {
                        readyToFall = new java.util.ArrayList<>(4);
                    }
                    readyToFall.add(entry);
                    continue;
                }
                long elapsed = now - entry.startTick();
                if (elapsed % 3L == 0L) {
                    BlockPos tip = findLowestIcicleTip(level, pos);
                    emitFrostDustParticles(level, tip.getX() + 0.5, tip.getY() + 0.06, tip.getZ() + 0.5);
                }
                if (entry.fallAtTick() - now == 8L) {
                    level.playSound(
                            null, pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5,
                            SoundEvents.GLASS_STEP, SoundSource.BLOCKS,
                            0.42f, 1.48f
                    );
                }
            }
        }

        if (readyToFall != null) {
            for (int i = 0; i < readyToFall.size(); i++) {
                PendingCollapse c = readyToFall.get(i);
                LivingEntity cause = c.causeUuid() != null && level.getEntity(c.causeUuid()) instanceof LivingEntity liv
                        ? liv
                        : null;
                collapseIcicle(level, c.anchorPos(), cause);
            }
        }
    }

    private static BlockPos findLowestIcicleTip(ServerLevel level, BlockPos anchor) {
        BlockPos tip = anchor;
        for (int i = 0; i < 6; i++) {
            BlockPos below = tip.below();
            if (level.getBlockState(below).is(SecretFireBlocks.CRYO_ICICLE)) {
                tip = below;
            } else {
                break;
            }
        }
        return tip;
    }

    private static void emitFrostDustParticles(ServerLevel level, double x, double y, double z) {
        level.sendParticles(ParticleTypes.SNOWFLAKE, x, y, z, 4, 0.16, 0.08, 0.16, 0.015);
        level.sendParticles(ParticleTypes.WHITE_ASH, x, y - 0.15, z, 4, 0.14, 0.25, 0.14, 0.01);
    }

    public static void collapseIcicle(ServerLevel level, BlockPos iciclePos, LivingEntity cause) {
        if (level == null || iciclePos == null || !level.getBlockState(iciclePos).is(SecretFireBlocks.CRYO_ICICLE)) {
            return;
        }
        level.setBlock(iciclePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // Detach any lower segments hanging directly beneath this icicle
        for (int seg = 1; seg <= 6; seg++) {
            BlockPos belowSeg = iciclePos.below(seg);
            if (level.getBlockState(belowSeg).is(SecretFireBlocks.CRYO_ICICLE)) {
                level.setBlock(belowSeg, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            } else {
                break;
            }
        }

        int floorY = iciclePos.getY();
        BlockPos.MutableBlockPos dropCursor = new BlockPos.MutableBlockPos(iciclePos.getX(), iciclePos.getY() - 1, iciclePos.getZ());
        for (int step = 1; step <= 24; step++) {
            int checkY = iciclePos.getY() - step;
            if (checkY <= level.getMinY()) {
                break;
            }
            dropCursor.set(iciclePos.getX(), checkY, iciclePos.getZ());
            BlockState bs = level.getBlockState(dropCursor);
            if (!bs.isAir() && !bs.is(SecretFireBlocks.CRYO_ICICLE)) {
                floorY = checkY + 1;
                break;
            }
            floorY = checkY;
        }

        double cx = iciclePos.getX() + 0.5;
        double topY = iciclePos.getY() + 0.5;
        double impactY = floorY + 0.2;
        double cz = iciclePos.getZ() + 0.5;

        level.playSound(null, cx, topY, cz, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.90f, 0.72f);
        level.playSound(null, cx, impactY, cz, SoundEvents.BASALT_BREAK, SoundSource.BLOCKS, 0.95f, 0.58f);

        BlockParticleOption iceShardParticles = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.PACKED_ICE.defaultBlockState());
        for (double py = topY; py >= impactY; py -= 1.2) {
            level.sendParticles(iceShardParticles, cx, py, cz, 5, 0.16, 0.25, 0.16, 0.08);
            level.sendParticles(ParticleTypes.SNOWFLAKE, cx, py, cz, 3, 0.18, 0.20, 0.18, 0.03);
        }
        level.sendParticles(iceShardParticles, cx, impactY, cz, 18, 0.45, 0.25, 0.45, 0.14);

        // Deal falling icicle impact damage to entities in the drop column
        AABB fallColumn = new AABB(
                iciclePos.getX() - 0.65, floorY - 0.5, iciclePos.getZ() - 0.65,
                iciclePos.getX() + 1.65, iciclePos.getY() + 0.8, iciclePos.getZ() + 1.65
        );
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, fallColumn)) {
            if (!target.isAlive() || target instanceof SeismicHunterEntity) {
                continue;
            }
            target.hurtServer(level, level.damageSources().fallingStalactite(cause != null ? cause : target), 6.0f);
            target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 50, 0, true, false, true));
        }

        int shardCount = 1 + level.getRandom().nextInt(2);
        popResource(level, new BlockPos(iciclePos.getX(), floorY, iciclePos.getZ()),
                new ItemStack(SecretFireItems.COSMIC_ICE_SHARD, shardCount));

        // Broadcast seismic vibration through SeismicSpatialGridManager to alert nearby Seismic Hunters
        Player sourcePlayer = cause instanceof Player p ? p : null;
        SeismicSpatialGridManager.enqueueVibration(level, cx, impactY, cz, 22.0f, sourcePlayer);
    }
}
