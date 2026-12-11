package com.secretfire.compat.emi;

import com.secretfire.block.SecretFireBlocks;
import com.secretfire.compat.SecretFireCompatCatalog;
import com.secretfire.compat.SecretFireCompatCatalog.AnteroomAnvilRecipe;
import com.secretfire.compat.SecretFireCompatCatalog.HearthForgeRecipe;
import com.secretfire.compat.SecretFireCompatCatalog.LanternFuelRecipe;
import com.secretfire.item.SecretFireItems;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.WidgetHolder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/**
 * Optional EMI integration plugin (loaded only when EMI is present).
 */
public final class SecretFireEmiPlugin implements EmiPlugin {
    public static final EmiRecipeCategory HEARTH_FORGE_CAT = new EmiRecipeCategory(
            SecretFireCompatCatalog.HEARTH_FORGING_ID,
            EmiStack.of(new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM))
    );
    public static final EmiRecipeCategory LANTERN_FUEL_CAT = new EmiRecipeCategory(
            SecretFireCompatCatalog.LANTERN_FUEL_ID,
            EmiStack.of(new ItemStack(SecretFireItems.EMBER_LANTERN))
    );
    public static final EmiRecipeCategory ANVIL_REPAIR_CAT = new EmiRecipeCategory(
            SecretFireCompatCatalog.ANTEROOM_ANVIL_ID,
            EmiStack.of(new ItemStack(Blocks.ANVIL))
    );
    public static final EmiRecipeCategory CREATURE_INTERACTION_CAT = new EmiRecipeCategory(
            SecretFireCompatCatalog.CREATURE_INTERACTION_ID,
            EmiStack.of(new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE))
    );

    @Override
    public void register(EmiRegistry registry) {
        registry.addCategory(HEARTH_FORGE_CAT);
        registry.addCategory(LANTERN_FUEL_CAT);
        registry.addCategory(ANVIL_REPAIR_CAT);
        registry.addCategory(CREATURE_INTERACTION_CAT);

        registry.addWorkstation(HEARTH_FORGE_CAT, EmiStack.of(new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM)));
        registry.addWorkstation(LANTERN_FUEL_CAT, EmiStack.of(new ItemStack(SecretFireItems.EMBER_LANTERN)));
        registry.addWorkstation(LANTERN_FUEL_CAT, EmiStack.of(new ItemStack(SecretFireBlocks.FIELD_HEATER_ITEM)));
        registry.addWorkstation(ANVIL_REPAIR_CAT, EmiStack.of(new ItemStack(Blocks.ANVIL)));
        registry.addWorkstation(CREATURE_INTERACTION_CAT, EmiStack.of(new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE)));
        registry.addWorkstation(CREATURE_INTERACTION_CAT, EmiStack.of(new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM)));

        for (HearthForgeRecipe r : SecretFireCompatCatalog.getHearthForgeRecipes()) {
            registry.addRecipe(new SimpleTwoInputEmiRecipe(
                    HEARTH_FORGE_CAT, r.id(), r.primaryInput(), r.secondaryInput(), r.output(), r.condition()
            ));
        }
        for (LanternFuelRecipe r : SecretFireCompatCatalog.getLanternFuelRecipes()) {
            registry.addRecipe(new SimpleTwoInputEmiRecipe(
                    LANTERN_FUEL_CAT, r.id(), r.fuel(), r.device(), r.device(), r.burnSummary()
            ));
        }
        for (AnteroomAnvilRecipe r : SecretFireCompatCatalog.getAnteroomAnvilRecipes()) {
            registry.addRecipe(new SimpleTwoInputEmiRecipe(
                    ANVIL_REPAIR_CAT, r.id(), r.damagedTool(), r.material(), r.repairedTool(), r.note()
            ));
        }
        for (SecretFireCompatCatalog.CreatureInteraction r : SecretFireCompatCatalog.getCreatureInteractions()) {
            registry.addRecipe(new SimpleTwoInputEmiRecipe(
                    CREATURE_INTERACTION_CAT, r.id(), r.trigger(), r.context(), r.result(), r.note()
            ));
        }
    }

    private static final class SimpleTwoInputEmiRecipe implements EmiRecipe {
        private final EmiRecipeCategory category;
        private final Identifier id;
        private final List<EmiIngredient> inputs;
        private final List<EmiStack> outputs;
        private final Component label;

        SimpleTwoInputEmiRecipe(
                EmiRecipeCategory category,
                Identifier id,
                ItemStack in1,
                ItemStack in2,
                ItemStack out,
                Component label
        ) {
            this.category = category;
            this.id = id;
            this.inputs = in2.isEmpty()
                    ? List.of(EmiStack.of(in1))
                    : List.of(EmiStack.of(in1), EmiStack.of(in2));
            this.outputs = List.of(EmiStack.of(out));
            this.label = label;
        }

        @Override
        public EmiRecipeCategory getCategory() {
            return category;
        }

        @Override
        public Identifier getId() {
            return id;
        }

        @Override
        public List<EmiIngredient> getInputs() {
            return inputs;
        }

        @Override
        public List<EmiStack> getOutputs() {
            return outputs;
        }

        @Override
        public int getDisplayWidth() {
            return 154;
        }

        /** Label wrapped to the 154 px box (minus margins), at most two lines; long labels used to overflow. */
        private List<Component> wrappedLabel() {
            List<Component> lines = new java.util.ArrayList<>(2);
            for (net.minecraft.network.chat.FormattedText part : net.minecraft.client.Minecraft.getInstance().font
                    .getSplitter().splitLines(label, 154 - 12, net.minecraft.network.chat.Style.EMPTY)) {
                if (lines.size() >= 2) {
                    break;
                }
                lines.add(Component.literal(part.getString()));
            }
            return lines;
        }

        @Override
        public int getDisplayHeight() {
            return wrappedLabel().size() > 1 ? 52 : 42;
        }

        @Override
        public void addWidgets(WidgetHolder widgets) {
            widgets.addSlot(inputs.get(0), 6, 6);
            if (inputs.size() > 1) {
                widgets.addSlot(inputs.get(1), 28, 6);
            }
            widgets.addSlot(outputs.get(0), 126, 6).recipeContext(this);
            List<Component> lines = wrappedLabel();
            for (int i = 0; i < lines.size(); i++) {
                widgets.addText(lines.get(i), 6, 28 + i * 10, 0xE09F3E, true);
            }
        }
    }
}
