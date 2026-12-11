package com.secretfire.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.secretfire.client.ClientDeadEarthState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Overlays transient magnetic static scanlines on vanilla map textures in Planet 9 Magnetic Canyons
 * and Storms, restoring the untouched Overworld map cleanly upon exiting interference.
 */
@Mixin(targets = "net.minecraft.client.resources.MapTextureManager$MapInstance")
public abstract class MapTextureManagerMixin {

    @Shadow
    @Final
    private DynamicTexture texture;

    @Shadow
    private boolean requiresUpload;

    @Unique
    private boolean secretfire$wasGlitched = false;

    @Unique
    private long secretfire$lastNoiseTick = -1L;

    /** True only for a call in which vanilla really rewrites the pixels from map data. */
    @Unique
    private boolean secretfire$glitchThisCall = false;

    @Inject(method = "updateTextureIfNeeded", at = @At("HEAD"))
    private void secretfire$forceRefreshDuringMagneticInterference(CallbackInfo ci) {
        float mag = ClientDeadEarthState.getMagneticInterference();
        if (mag > 0.30f) {
            Minecraft mc = Minecraft.getInstance();
            long tick = mc.level != null ? mc.level.getGameTime() : 0L;
            if (tick != this.secretfire$lastNoiseTick) {
                this.secretfire$lastNoiseTick = tick;
                this.requiresUpload = true;
            }
        } else if (this.secretfire$wasGlitched) {
            this.secretfire$wasGlitched = false;
            this.requiresUpload = true;
        }
        // Static is drawn only over freshly rebuilt pixels. Drawing it every frame stacked the row shifts
        // on already-glitched pixels and uploaded the texture to the GPU every frame.
        this.secretfire$glitchThisCall = this.requiresUpload;
    }

    @Inject(method = "updateTextureIfNeeded", at = @At("TAIL"))
    private void secretfire$applyMagneticStaticPixels(CallbackInfo ci) {
        boolean fresh = this.secretfire$glitchThisCall;
        this.secretfire$glitchThisCall = false;
        float mag = ClientDeadEarthState.getMagneticInterference();
        if (!fresh || mag <= 0.30f || this.texture == null) {
            return;
        }
        NativeImage pixels = this.texture.getPixels();
        if (pixels == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long tick = mc.level != null ? mc.level.getGameTime() : 0L;
        int severity = mag >= 0.65f ? 3 : 7;

        for (int y = 0; y < 128; y++) {
            long bandSeed = ((y / 2L) * 0x9E3779B97F4A7C15L) ^ (tick * 0xBF58476D1CE4E5B9L);
            bandSeed ^= (bandSeed >>> 27);
            boolean corruptedRow = (bandSeed % severity) == 0;
            if (!corruptedRow) {
                continue;
            }
            int shift = (int) (((bandSeed >> 8) & 15) - 7);
            for (int x = 0; x < 128; x++) {
                long ph = bandSeed ^ (x * 0x94D049BB133111EBL);
                ph ^= (ph >>> 31);
                if ((ph & 3L) == 0L) {
                    int grey = 18 + (int) ((ph >> 4) & 31);
                    int abgr = (0xFF << 24) | ((grey + 16) << 16) | (grey << 8) | (grey + 8);
                    pixels.setPixel(x, y, abgr);
                } else {
                    int sx = (x + shift) & 127;
                    pixels.setPixel(x, y, pixels.getPixel(sx, y));
                }
            }
        }
        this.texture.upload();
        this.secretfire$wasGlitched = true;
    }
}
