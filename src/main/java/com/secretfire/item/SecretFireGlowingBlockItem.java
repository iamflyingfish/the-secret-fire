package com.secretfire.item;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.joml.Vector3f;

/**
 * BlockItem variant exposing dynamic colored handheld light for Iris shader packs
 * without introducing any hard dependency on Iris APIs.
 */
public class SecretFireGlowingBlockItem extends BlockItem {
    private final int lightEmissionOverride;
    private final float red;
    private final float green;
    private final float blue;

    public SecretFireGlowingBlockItem(
            Block block,
            Item.Properties properties,
            int lightEmissionOverride,
            float red,
            float green,
            float blue
    ) {
        super(block, properties);
        this.lightEmissionOverride = lightEmissionOverride;
        this.red = red;
        this.green = green;
        this.blue = blue;
    }

    public int getLightEmission(Player player, ItemStack stack) {
        if (lightEmissionOverride >= 0) {
            return lightEmissionOverride;
        }
        return getBlock().defaultBlockState().getLightEmission();
    }

    public Vector3f getLightColor(Player player, ItemStack stack) {
        return new Vector3f(red, green, blue);
    }
}
