package com.secretfire.mixin.client;

import net.minecraft.client.gui.Font;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes Font.Provider so SecretFire's interactive EditBox can measure, wrap, and align
 * typed player text using native 16pt WHISPER_FONT metrics rather than 9px bitmap defaults.
 */
@Mixin(Font.class)
public interface FontAccessor {
    @Accessor("provider")
    Font.Provider secretfire$getProvider();
}
