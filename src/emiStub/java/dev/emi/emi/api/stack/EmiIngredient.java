package dev.emi.emi.api.stack;

import dev.emi.emi.api.render.EmiRenderable;
import java.util.List;

public interface EmiIngredient extends EmiRenderable {
    List<EmiStack> getEmiStacks();
    long getAmount();
    boolean isEmpty();
}
