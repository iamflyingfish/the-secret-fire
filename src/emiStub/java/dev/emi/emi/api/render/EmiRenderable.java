package dev.emi.emi.api.render;

import net.minecraft.client.gui.GuiGraphicsExtractor;

public interface EmiRenderable {
    void render(GuiGraphicsExtractor draw, int x, int y, float delta);
}
