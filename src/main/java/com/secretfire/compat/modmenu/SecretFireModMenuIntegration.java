package com.secretfire.compat.modmenu;

import com.secretfire.client.SecretFireConfigScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Exposes the Secret Fire settings screen in Mod Menu's mod list, so the Config button works out of the box.
 */
public final class SecretFireModMenuIntegration implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return SecretFireConfigScreen::new;
    }
}
