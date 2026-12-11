package dev.emi.emi.api.recipe;

import dev.emi.emi.api.render.EmiRenderable;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public class EmiRecipeCategory {
    public EmiRecipeCategory(Identifier id, EmiRenderable icon) {
    }

    public Component getName() {
        return Component.empty();
    }
}
