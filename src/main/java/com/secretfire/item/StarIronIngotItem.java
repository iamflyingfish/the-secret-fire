package com.secretfire.item;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Yıldız Demiri Külçesi (secretfire:star_iron_ingot):
 * Pure star-forged metal refined from Raw Star Iron via smelting or Secret Fire tempering.
 */
public class StarIronIngotItem extends Item {
    public StarIronIngotItem(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        return super.getName(stack).copy().withStyle(s -> s.withColor(0xF2D48E));
    }
}
