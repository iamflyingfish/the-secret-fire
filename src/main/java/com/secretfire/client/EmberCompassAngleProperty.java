package com.secretfire.client;

import com.mojang.serialization.MapCodec;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperty;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemStack;

/**
 * Custom item model numeric property ("secretfire:ember_compass_angle")
 * returning [0.0, 1.0) clockwise needle angle relative to the holder's heading.
 */
public final class EmberCompassAngleProperty implements RangeSelectItemModelProperty {
    public static final MapCodec<EmberCompassAngleProperty> MAP_CODEC =
            MapCodec.unit(EmberCompassAngleProperty::new);

    @Override
    public float get(ItemStack stack, ClientLevel level, ItemOwner owner, int seed) {
        return EmberCompassClientState.getNormalizedAngle(stack, level, owner, seed);
    }

    @Override
    public MapCodec<? extends RangeSelectItemModelProperty> type() {
        return MAP_CODEC;
    }
}
