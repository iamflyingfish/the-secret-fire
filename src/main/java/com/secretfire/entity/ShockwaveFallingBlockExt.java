package com.secretfire.entity;

import net.minecraft.world.level.block.state.BlockState;

/**
 * Extension hook for cosmetic shockwave {@link net.minecraft.world.entity.item.FallingBlockEntity}
 * instances that erupt upward from boss ground impacts and shatter into particles without modifying blocks.
 */
public interface ShockwaveFallingBlockExt {
    void secretfire$initShockwaveVisual(BlockState state);

    boolean secretfire$isShockwaveVisual();
}
