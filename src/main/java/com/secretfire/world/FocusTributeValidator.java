package com.secretfire.world;

import com.secretfire.item.SecretFireItems;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Set;

/**
 * Validates valuable tribute items accepted by Gizli Ateş to bend an orbital rift.
 * Checks only main inventory and hotbar slots (0..35) so worn armor is never touched.
 */
public final class FocusTributeValidator {
    public static final int MAIN_INVENTORY_SLOTS = Inventory.INVENTORY_SIZE; // 36 slots (hotbar + main bag)

    private static final Set<Item> ACCEPTED_ITEMS = Set.of(
            SecretFireItems.THERMONITE_CRYSTAL,
            SecretFireItems.STAR_IRON_INGOT,
            SecretFireItems.IRIDIUM_FRAGMENT,
            SecretFireItems.GEOTHERMAL_CORE,
            Items.DIAMOND,
            Items.EMERALD,
            Items.NETHERITE_INGOT,
            SecretFireItems.COMMANDER_INSIGNIA,
            SecretFireItems.SEAL_EMBLEM
    );

    private FocusTributeValidator() {
    }

    public static boolean isAcceptedTribute(ItemStack stack) {
        return stack != null && !stack.isEmpty() && ACCEPTED_ITEMS.contains(stack.getItem());
    }

    public static boolean hasAnyAcceptedTribute(Player player) {
        if (player == null) {
            return false;
        }
        Inventory inv = player.getInventory();
        int limit = Math.min(MAIN_INVENTORY_SLOTS, inv.getContainerSize());
        for (int slot = 0; slot < limit; slot++) {
            if (isAcceptedTribute(inv.getItem(slot))) {
                return true;
            }
        }
        return false;
    }
}
