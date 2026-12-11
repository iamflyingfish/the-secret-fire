package com.secretfire.block;

import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Sülfür Tortusu Cevheri (secretfire:sulfur_deposit):
 * Deep volcanic sulfur ore formed in Y: 0 - 45 layers of Planet 9.
 * Pressurized pockets periodically emit thin hissing gas seepage particles.
 */
public class SulfurDepositBlock extends Block {
    public SulfurDepositBlock(Properties properties) {
        super(properties);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!DeadEarthEnvironmentManager.isPressurizedPocketBlock(level, pos, state)) {
            return;
        }
        double x = pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.7;
        double y = pos.getY() + 0.85;
        double z = pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.7;
        level.addParticle(ParticleTypes.SMOKE, x, y, z, 0.0, 0.035, 0.0);
        level.addParticle(ParticleTypes.WHITE_ASH, x, y, z, 0.0, 0.025, 0.0);
        if (random.nextInt(5) == 0) {
            level.playLocalSound(
                    x, y, z,
                    SoundEvents.CANDLE_EXTINGUISH, SoundSource.BLOCKS,
                    0.18f, 1.50f + random.nextFloat() * 0.25f, false
            );
        }
    }
}
