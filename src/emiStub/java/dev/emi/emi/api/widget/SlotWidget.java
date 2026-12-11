package dev.emi.emi.api.widget;

import dev.emi.emi.api.recipe.EmiRecipe;

public interface SlotWidget {
    SlotWidget recipeContext(EmiRecipe recipe);
}
