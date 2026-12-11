package com.secretfire.item;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

/**
 * Kinetik İtici Çizme (secretfire:kinetic_boots):
 * High-mass gravity stabilizer & airborne pulse thruster boots forged with iridium core fragments
 * and compressed cryo-methane propellants.
 */
public class KineticBootsItem extends Item {
    public KineticBootsItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.kinetic_boots.desc1"));
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.kinetic_boots.desc2"));
    }
}
