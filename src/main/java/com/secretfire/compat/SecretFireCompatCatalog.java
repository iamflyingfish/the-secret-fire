package com.secretfire.compat;

import com.secretfire.SecretFireMod;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.item.SecretFireItems;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * Shared progression, Hearth forging, Lantern fueling, and Anteroom Anvil repair
 * catalog exposed to optional JEI and EMI recipe viewers.
 */
public final class SecretFireCompatCatalog {
    public static final Identifier HEARTH_FORGING_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "hearth_forging");
    public static final Identifier LANTERN_FUEL_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "lantern_fuel");
    public static final Identifier ANTEROOM_ANVIL_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "anteroom_anvil");
    public static final Identifier CREATURE_INTERACTION_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "creature_interaction");

    private SecretFireCompatCatalog() {
    }

    public record HearthForgeRecipe(
            Identifier id,
            ItemStack primaryInput,
            ItemStack secondaryInput,
            ItemStack output,
            Component condition
    ) {
    }

    public record LanternFuelRecipe(
            Identifier id,
            ItemStack fuel,
            ItemStack device,
            Component burnSummary
    ) {
    }

    public record AnteroomAnvilRecipe(
            Identifier id,
            ItemStack damagedTool,
            ItemStack material,
            ItemStack repairedTool,
            Component note
    ) {
    }

    public static List<HearthForgeRecipe> getHearthForgeRecipes() {
        return List.of(
                new HearthForgeRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/foundry_star_iron"),
                        new ItemStack(SecretFireItems.RAW_STAR_IRON),
                        new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM),
                        new ItemStack(SecretFireItems.STAR_IRON_INGOT, 2),
                        Component.translatable("compat.secretfire.recipe.foundry_star_iron")
                ),
                new HearthForgeRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/foundry_sword_temper"),
                        new ItemStack(SecretFireItems.STAR_IRON_SWORD),
                        new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM),
                        new ItemStack(SecretFireItems.STAR_IRON_SWORD),
                        Component.translatable("compat.secretfire.recipe.foundry_sword_temper")
                ),
                new HearthForgeRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/main_hearth_awaken"),
                        new ItemStack(SecretFireItems.THERMONITE_CRYSTAL),
                        new ItemStack(SecretFireItems.EMBER_LANTERN),
                        new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM),
                        Component.translatable("compat.secretfire.recipe.main_hearth_awaken")
                ),
                new HearthForgeRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/altar_rekindle"),
                        new ItemStack(SecretFireItems.STAR_IRON_INGOT),
                        new ItemStack(SecretFireItems.EMBER_LANTERN),
                        new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM),
                        Component.translatable("compat.secretfire.recipe.altar_rekindle")
                )
        );
    }

    public static List<LanternFuelRecipe> getLanternFuelRecipes() {
        return List.of(
                new LanternFuelRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/field_heater_methane"),
                        new ItemStack(SecretFireItems.METHANE_SHARD),
                        new ItemStack(SecretFireBlocks.FIELD_HEATER_ITEM),
                        Component.translatable("compat.secretfire.fuel.field_heater_methane")
                ),
                new LanternFuelRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/field_heater_carbon"),
                        new ItemStack(SecretFireItems.METEORIC_CARBON),
                        new ItemStack(SecretFireBlocks.FIELD_HEATER_ITEM),
                        Component.translatable("compat.secretfire.fuel.field_heater_carbon")
                ),
                new LanternFuelRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/field_heater_sulfur"),
                        new ItemStack(SecretFireItems.SULFUR_CHUNK),
                        new ItemStack(SecretFireBlocks.FIELD_HEATER_ITEM),
                        Component.translatable("compat.secretfire.fuel.field_heater_sulfur")
                ),
                new LanternFuelRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/field_heater_gland"),
                        new ItemStack(SecretFireItems.PYROCLASTIC_GLAND),
                        new ItemStack(SecretFireBlocks.FIELD_HEATER_ITEM),
                        Component.translatable("compat.secretfire.fuel.field_heater_gland")
                ),
                new LanternFuelRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/lantern_soul_fire"),
                        new ItemStack(Items.SOUL_TORCH),
                        new ItemStack(SecretFireItems.EMBER_LANTERN),
                        Component.translatable("compat.secretfire.fuel.lantern_soul_fire")
                ),
                new LanternFuelRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/lantern_field_gland"),
                        new ItemStack(SecretFireItems.PYROCLASTIC_GLAND),
                        new ItemStack(SecretFireItems.EMBER_LANTERN),
                        Component.translatable("compat.secretfire.fuel.lantern_field_gland")
                ),
                new LanternFuelRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/lantern_field_thermonite"),
                        new ItemStack(SecretFireItems.THERMONITE_CRYSTAL),
                        new ItemStack(SecretFireItems.EMBER_LANTERN),
                        Component.translatable("compat.secretfire.fuel.lantern_field_thermonite")
                ),
                new LanternFuelRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/lantern_field_carbon"),
                        new ItemStack(SecretFireItems.METEORIC_CARBON),
                        new ItemStack(SecretFireItems.EMBER_LANTERN),
                        Component.translatable("compat.secretfire.fuel.lantern_field_carbon")
                ),
                new LanternFuelRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/lantern_field_sulfur"),
                        new ItemStack(SecretFireItems.SULFUR_CHUNK),
                        new ItemStack(SecretFireItems.EMBER_LANTERN),
                        Component.translatable("compat.secretfire.fuel.lantern_field_sulfur")
                ),
                new LanternFuelRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/lantern_eternal_hearth"),
                        new ItemStack(SecretFireItems.THERMONITE_CRYSTAL),
                        new ItemStack(SecretFireItems.EMBER_LANTERN),
                        Component.translatable("compat.secretfire.fuel.lantern_eternal_hearth")
                )
        );
    }

    public static List<AnteroomAnvilRecipe> getAnteroomAnvilRecipes() {
        return List.of(
                new AnteroomAnvilRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/anvil_thermic_cutter"),
                        new ItemStack(SecretFireItems.THERMIC_CUTTER),
                        new ItemStack(SecretFireItems.THERMONITE_CRYSTAL),
                        new ItemStack(SecretFireItems.THERMIC_CUTTER),
                        Component.translatable("compat.secretfire.anvil.thermic_cutter")
                ),
                new AnteroomAnvilRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/anvil_star_iron_sword"),
                        new ItemStack(SecretFireItems.STAR_IRON_SWORD),
                        new ItemStack(SecretFireItems.STAR_IRON_INGOT),
                        new ItemStack(SecretFireItems.STAR_IRON_SWORD),
                        Component.translatable("compat.secretfire.anvil.star_iron_sword")
                ),
                new AnteroomAnvilRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/anvil_thermal_armor"),
                        new ItemStack(SecretFireItems.THERMAL_CHESTPLATE),
                        new ItemStack(SecretFireItems.PYRITE_INGOT),
                        new ItemStack(SecretFireItems.THERMAL_CHESTPLATE),
                        Component.translatable("compat.secretfire.anvil.thermal_armor")
                ),
                new AnteroomAnvilRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/anvil_thermal_chitin"),
                        new ItemStack(SecretFireItems.THERMAL_CHESTPLATE),
                        new ItemStack(SecretFireItems.ACOUSTIC_CHITIN),
                        new ItemStack(SecretFireItems.THERMAL_CHESTPLATE),
                        Component.translatable("compat.secretfire.anvil.thermal_armor")
                ),
                new AnteroomAnvilRecipe(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/anvil_thermal_stabilizer"),
                        new ItemStack(SecretFireItems.THERMAL_STABILIZER),
                        new ItemStack(SecretFireItems.METHANE_SHARD),
                        new ItemStack(SecretFireItems.THERMAL_STABILIZER),
                        Component.translatable("compat.secretfire.anvil.thermal_stabilizer")
                )
        );
    }

    /** A single "world interaction" shown in recipe viewers (feeding, rematch rituals). */
    public record CreatureInteraction(
            Identifier id,
            ItemStack trigger,
            ItemStack context,
            ItemStack result,
            Component note
    ) {
    }

    /** JEI info page entries: what an item is, how to get it, what it unlocks. */
    public record JeiInfoEntry(ItemStack stack, Component info) {
    }

    public static List<CreatureInteraction> getCreatureInteractions() {
        return List.of(
                new CreatureInteraction(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/crustacean_feed_sulfur"),
                        new ItemStack(SecretFireItems.SULFUR_CHUNK),
                        new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE),
                        new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE),
                        Component.translatable("compat.secretfire.interaction.crustacean_feed_sulfur")
                ),
                new CreatureInteraction(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/crustacean_feed_magma"),
                        new ItemStack(Items.MAGMA_CREAM),
                        new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE),
                        new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE),
                        Component.translatable("compat.secretfire.interaction.crustacean_feed_magma")
                ),
                new CreatureInteraction(
                        Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat/eldur_rematch"),
                        new ItemStack(SecretFireItems.THERMONITE_CRYSTAL),
                        new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM),
                        new ItemStack(SecretFireItems.CINDER_GREATSWORD),
                        Component.translatable("compat.secretfire.interaction.eldur_rematch")
                )
        );
    }

    public static List<JeiInfoEntry> getJeiInfoEntries() {
        return List.of(
                new JeiInfoEntry(new ItemStack(SecretFireItems.EMBER_CODEX),
                        Component.translatable("compat.secretfire.info.ember_codex")),
                new JeiInfoEntry(new ItemStack(SecretFireItems.EMBER_COMPASS),
                        Component.translatable("compat.secretfire.info.ember_compass")),
                new JeiInfoEntry(new ItemStack(SecretFireItems.EMBER_LANTERN),
                        Component.translatable("compat.secretfire.info.ember_lantern")),
                new JeiInfoEntry(new ItemStack(SecretFireItems.THERMONITE_CRYSTAL),
                        Component.translatable("compat.secretfire.info.thermonite_crystal")),
                new JeiInfoEntry(new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE),
                        Component.translatable("compat.secretfire.info.iron_sulfide_plate")),
                new JeiInfoEntry(new ItemStack(SecretFireItems.ACOUSTIC_CHITIN),
                        Component.translatable("compat.secretfire.info.acoustic_chitin")),
                new JeiInfoEntry(new ItemStack(SecretFireItems.PYROCLASTIC_GLAND),
                        Component.translatable("compat.secretfire.info.pyroclastic_gland")),
                new JeiInfoEntry(new ItemStack(SecretFireItems.RAW_STAR_IRON),
                        Component.translatable("compat.secretfire.info.raw_star_iron")),
                new JeiInfoEntry(new ItemStack(SecretFireItems.CINDER_GREATSWORD),
                        Component.translatable("compat.secretfire.info.cinder_greatsword"))
        );
    }
}
