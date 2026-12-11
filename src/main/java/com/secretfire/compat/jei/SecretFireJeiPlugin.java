package com.secretfire.compat.jei;

import com.secretfire.SecretFireMod;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.compat.SecretFireCompatCatalog;
import com.secretfire.compat.SecretFireCompatCatalog.AnteroomAnvilRecipe;
import com.secretfire.compat.SecretFireCompatCatalog.HearthForgeRecipe;
import com.secretfire.compat.SecretFireCompatCatalog.LanternFuelRecipe;
import com.secretfire.item.SecretFireItems;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeType;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.util.function.Function;

/**
 * Optional JEI integration plugin (loaded only when JEI is present).
 */
@JeiPlugin
public final class SecretFireJeiPlugin implements IModPlugin {
    public static final Identifier PLUGIN_UID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "jei_plugin");

    public static final IRecipeType<HearthForgeRecipe> HEARTH_FORGING_TYPE =
            IRecipeType.create(SecretFireCompatCatalog.HEARTH_FORGING_ID, HearthForgeRecipe.class);
    public static final IRecipeType<LanternFuelRecipe> LANTERN_FUEL_TYPE =
            IRecipeType.create(SecretFireCompatCatalog.LANTERN_FUEL_ID, LanternFuelRecipe.class);
    public static final IRecipeType<AnteroomAnvilRecipe> ANTEROOM_ANVIL_TYPE =
            IRecipeType.create(SecretFireCompatCatalog.ANTEROOM_ANVIL_ID, AnteroomAnvilRecipe.class);
    public static final IRecipeType<SecretFireCompatCatalog.CreatureInteraction> CREATURE_INTERACTION_TYPE =
            IRecipeType.create(SecretFireCompatCatalog.CREATURE_INTERACTION_ID,
                    SecretFireCompatCatalog.CreatureInteraction.class);

    @Override
    public Identifier getPluginUid() {
        return PLUGIN_UID;
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        IGuiHelper gui = registration.getJeiHelpers().getGuiHelper();
        registration.addRecipeCategories(
                new SecretFireCategory<>(
                        HEARTH_FORGING_TYPE,
                        Component.translatable("compat.secretfire.category.hearth_forging"),
                        gui.createDrawableItemStack(new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM)),
                        HearthForgeRecipe::primaryInput,
                        HearthForgeRecipe::secondaryInput,
                        HearthForgeRecipe::output,
                        HearthForgeRecipe::condition
                ),
                new SecretFireCategory<>(
                        LANTERN_FUEL_TYPE,
                        Component.translatable("compat.secretfire.category.lantern_fuel"),
                        gui.createDrawableItemStack(new ItemStack(SecretFireItems.EMBER_LANTERN)),
                        LanternFuelRecipe::fuel,
                        r -> ItemStack.EMPTY,
                        LanternFuelRecipe::device,
                        LanternFuelRecipe::burnSummary
                ),
                new SecretFireCategory<>(
                        ANTEROOM_ANVIL_TYPE,
                        Component.translatable("compat.secretfire.category.anteroom_anvil"),
                        gui.createDrawableItemStack(new ItemStack(Blocks.ANVIL)),
                        AnteroomAnvilRecipe::damagedTool,
                        AnteroomAnvilRecipe::material,
                        AnteroomAnvilRecipe::repairedTool,
                        AnteroomAnvilRecipe::note
                ),
                new SecretFireCategory<>(
                        CREATURE_INTERACTION_TYPE,
                        Component.translatable("compat.secretfire.category.creature_interaction"),
                        gui.createDrawableItemStack(new ItemStack(SecretFireItems.IRON_SULFIDE_PLATE)),
                        SecretFireCompatCatalog.CreatureInteraction::trigger,
                        SecretFireCompatCatalog.CreatureInteraction::context,
                        SecretFireCompatCatalog.CreatureInteraction::result,
                        SecretFireCompatCatalog.CreatureInteraction::note
                )
        );
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        registration.addRecipes(HEARTH_FORGING_TYPE, SecretFireCompatCatalog.getHearthForgeRecipes());
        registration.addRecipes(LANTERN_FUEL_TYPE, SecretFireCompatCatalog.getLanternFuelRecipes());
        registration.addRecipes(ANTEROOM_ANVIL_TYPE, SecretFireCompatCatalog.getAnteroomAnvilRecipes());
        registration.addRecipes(CREATURE_INTERACTION_TYPE, SecretFireCompatCatalog.getCreatureInteractions());
        for (SecretFireCompatCatalog.JeiInfoEntry entry : SecretFireCompatCatalog.getJeiInfoEntries()) {
            registration.addItemStackInfo(entry.stack(), entry.info());
        }
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addCraftingStation(HEARTH_FORGING_TYPE, SecretFireBlocks.ANCIENT_ALTAR_ITEM);
        registration.addCraftingStation(LANTERN_FUEL_TYPE, SecretFireItems.EMBER_LANTERN, SecretFireBlocks.FIELD_HEATER_ITEM);
        registration.addCraftingStation(ANTEROOM_ANVIL_TYPE, Blocks.ANVIL);
        registration.addCraftingStation(CREATURE_INTERACTION_TYPE,
                SecretFireItems.IRON_SULFIDE_PLATE, SecretFireBlocks.ANCIENT_ALTAR_ITEM);
    }

    private static final class SecretFireCategory<T> implements IRecipeCategory<T> {
        private static final int W = 176;
        private static final int H = 52;

        private final IRecipeType<T> recipeType;
        private final Component title;
        private final IDrawable icon;
        private final Function<T, ItemStack> input1Fn;
        private final Function<T, ItemStack> input2Fn;
        private final Function<T, ItemStack> outputFn;
        private final Function<T, Component> labelFn;

        SecretFireCategory(
                IRecipeType<T> recipeType,
                Component title,
                IDrawable icon,
                Function<T, ItemStack> input1Fn,
                Function<T, ItemStack> input2Fn,
                Function<T, ItemStack> outputFn,
                Function<T, Component> labelFn
        ) {
            this.recipeType = recipeType;
            this.title = title;
            this.icon = icon;
            this.input1Fn = input1Fn;
            this.input2Fn = input2Fn;
            this.outputFn = outputFn;
            this.labelFn = labelFn;
        }

        @Override
        public IRecipeType<T> getRecipeType() {
            return recipeType;
        }

        @Override
        public Component getTitle() {
            return title;
        }

        @Override
        public int getWidth() {
            return W;
        }

        @Override
        public int getHeight() {
            return H;
        }

        @Override
        public IDrawable getIcon() {
            return icon;
        }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, T recipe, IFocusGroup focuses) {
            ItemStack in1 = input1Fn.apply(recipe);
            ItemStack in2 = input2Fn.apply(recipe);
            ItemStack out = outputFn.apply(recipe);
            builder.addInputSlot(6, 5).add(in1);
            if (!in2.isEmpty()) {
                builder.addInputSlot(28, 5).add(in2);
            }
            builder.addOutputSlot(134, 5).add(out);
        }

        @Override
        public void draw(T recipe, IRecipeSlotsView slotsView, GuiGraphicsExtractor gui, double mouseX, double mouseY) {
            gui.fill(2, 2, W - 2, H - 2, 0x66141110);
            gui.fill(2, 2, 4, H - 2, 0xFFE09F3E);
            gui.fill(2, 2, W - 2, 3, 0xFF3A2A18);
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.font != null) {
                // Crisp pixel arrow between inputs and the output slot
                int arrowX = 56;
                for (int i = 0; i < 10; i++) {
                    gui.fill(arrowX + i, 11, arrowX + i + 1, 12, 0xFFE09F3E);
                }
                for (int i = 0; i < 4; i++) {
                    gui.fill(arrowX + 6 + i, 12 - i, arrowX + 7 + i, 13 - i, 0xFFE09F3E);
                    gui.fill(arrowX + 6 + i, 11 + i, arrowX + 7 + i, 12 + i, 0xFFE09F3E);
                }
                // Text is split across up to two lines so neither Turkish nor English ever overflows.
                java.util.List<net.minecraft.util.FormattedCharSequence> lines =
                        mc.font.split(labelFn.apply(recipe), W - 16);
                int drawn = 0;
                for (int i = 0; i < lines.size() && drawn < 2; i++, drawn++) {
                    gui.text(mc.font, lines.get(i), 8, 30 + drawn * 10, 0xFFD9C5A5, false);
                }
            }
        }
    }
}
