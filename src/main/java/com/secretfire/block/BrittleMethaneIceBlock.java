package com.secretfire.block;

import com.secretfire.item.SecretFireItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Kırılgan Metan Buzu (secretfire:brittle_methane_ice):
 * Thin crystallized methane crust spanning surface fissures on Planet 9.
 * Stepping onto it without sneaking cracks and shatters it after 1.2s (24 ticks),
 * doubled to 2.4s (48 ticks) when wearing Kinetik Tabanlı Çizmeler.
 */
public class BrittleMethaneIceBlock extends Block {
    private static final int NORMAL_CRACK_TICKS = 24;
    private static final int KINETIC_BOOTS_CRACK_TICKS = 48;
    private static final int CHAIN_SHATTER_DELAY_TICKS = 6;

    private static final class CrackProgress {
        long lastStepTick;
        int ticksStood;
        boolean halfWarned;
    }

    /** Keyed by dimension too: the same coordinates in two dimensions shared one crack timer. */
    private static final Map<net.minecraft.resources.ResourceKey<Level>, Map<Long, CrackProgress>> ACTIVE_CRACKS =
            new ConcurrentHashMap<>();

    private static Map<Long, CrackProgress> cracksIn(Level level) {
        return ACTIVE_CRACKS.computeIfAbsent(level.dimension(), k -> new ConcurrentHashMap<>());
    }

    public BrittleMethaneIceBlock(Properties properties) {
        super(properties);
    }

    public static void clearAll() {
        ACTIVE_CRACKS.clear();
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        super.stepOn(level, pos, state, entity);
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!(entity instanceof LivingEntity living)) {
            return;
        }
        if (entity instanceof Player player && (player.isCreative() || player.isSpectator() || player.isShiftKeyDown())) {
            return;
        }
        if (entity.isShiftKeyDown()) {
            return;
        }

        long key = pos.asLong();
        long now = serverLevel.getGameTime();
        CrackProgress progress = cracksIn(serverLevel).computeIfAbsent(key, k -> {
            CrackProgress cp = new CrackProgress();
            cp.lastStepTick = now - 1L;
            return cp;
        });
        if (progress.lastStepTick == now) {
            return;
        }
        if (now - progress.lastStepTick > 30L) {
            progress.ticksStood = 0;
            progress.halfWarned = false;
        }
        progress.lastStepTick = now;
        progress.ticksStood++;

        boolean hasKineticBoots = living.getItemBySlot(EquipmentSlot.FEET).is(SecretFireItems.KINETIC_BOOTS);
        int threshold = hasKineticBoots ? KINETIC_BOOTS_CRACK_TICKS : NORMAL_CRACK_TICKS;

        if (progress.ticksStood == 1) {
            serverLevel.playSound(
                    null, pos.getX() + 0.5, pos.getY() + 0.85, pos.getZ() + 0.5,
                    SoundEvents.GLASS_HIT, SoundSource.BLOCKS, 0.55f, 1.38f
            );
            serverLevel.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, state),
                    pos.getX() + 0.5, pos.getY() + 1.02, pos.getZ() + 0.5,
                    4, 0.25, 0.04, 0.25, 0.02
            );
            serverLevel.scheduleTick(pos, this, 45);
        } else if (!progress.halfWarned && progress.ticksStood >= threshold / 2) {
            progress.halfWarned = true;
            serverLevel.playSound(
                    null, pos.getX() + 0.5, pos.getY() + 0.85, pos.getZ() + 0.5,
                    SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.42f, 1.52f
            );
            serverLevel.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, state),
                    pos.getX() + 0.5, pos.getY() + 0.98, pos.getZ() + 0.5,
                    8, 0.28, 0.08, 0.28, 0.04
            );
        }

        if (progress.ticksStood >= threshold) {
            cracksIn(serverLevel).remove(key);
            shatterIce(serverLevel, pos, state, true);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        long key = pos.asLong();
        CrackProgress progress = cracksIn(level).get(key);
        if (progress == null) {
            shatterIce(level, pos, state, false);
            return;
        }
        if (level.getGameTime() - progress.lastStepTick >= 40L) {
            cracksIn(level).remove(key);
        } else {
            level.scheduleTick(pos, this, 25);
        }
    }

    /** A block broken mid-crack (pickaxe, explosion) left its timer in the map until server stop. */
    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
        Map<Long, CrackProgress> cracks = ACTIVE_CRACKS.get(level.dimension());
        if (cracks != null) {
            cracks.remove(pos.asLong());
        }
    }

    private void shatterIce(ServerLevel level, BlockPos pos, BlockState state, boolean triggerChain) {
        if (!level.getBlockState(pos).is(this)) {
            return;
        }
        level.playSound(
                null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.88f, 0.78f
        );
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, state),
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                16, 0.32, 0.22, 0.32, 0.08
        );
        level.destroyBlock(pos, false);

        if (triggerChain) {
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos neighbor = pos.relative(dir);
                if (level.isLoaded(neighbor) && level.getBlockState(neighbor).is(this)) {
                    cracksIn(level).remove(neighbor.asLong());
                    level.scheduleTick(neighbor, this, CHAIN_SHATTER_DELAY_TICKS);
                }
            }
        }
    }
}
