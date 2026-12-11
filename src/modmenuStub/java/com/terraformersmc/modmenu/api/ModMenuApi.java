package com.terraformersmc.modmenu.api;

import net.minecraft.client.gui.screens.Screen;

/**
 * Compile-time mirror of Mod Menu's entrypoint (no runtime dependency).
 */
public interface ModMenuApi {
    default ConfigScreenFactory<?> getModConfigScreenFactory() {
        return (Screen parent) -> null;
    }
}
