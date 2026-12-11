package com.secretfire.mixin.client;

import com.secretfire.client.ClientDeadEarthState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MapRenderer;
import net.minecraft.client.renderer.state.MapRenderState;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Scrambles classic vanilla map orientation markers & decoration coordinates visually
 * during Planet 9 Magnetic Canyons & Geomagnetic Storms without altering saved map data.
 */
@Mixin(MapRenderer.class)
public abstract class MapRendererMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void secretfire$distortMapMarkers(
            MapId id,
            MapItemSavedData savedData,
            MapRenderState renderState,
            CallbackInfo ci
    ) {
        if (renderState == null || renderState.decorations.isEmpty()) {
            return;
        }
        float mag = ClientDeadEarthState.getMagneticInterference();
        if (mag <= 0.28f) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long t = mc.level != null ? mc.level.getGameTime() : 0L;
        int idx = 0;
        for (MapRenderState.MapDecorationRenderState dec : renderState.decorations) {
            idx++;
            long h = (t * 0x9E3779B97F4A7C15L) ^ (idx * 0xBF58476D1CE4E5B9L);
            h ^= (h >>> 29);
            int jitterAmp = mag >= 0.65f ? 32 : 12;
            // floorMod: a negative hash gave a negative remainder and pushed every marker up-left.
            int dx = (int) (Math.floorMod(h, (long) (jitterAmp * 2 + 1)) - jitterAmp);
            int dy = (int) (Math.floorMod(h >> 12, (long) (jitterAmp * 2 + 1)) - jitterAmp);
            dec.x = (byte) Math.max(-124, Math.min(124, dec.x + dx));
            dec.y = (byte) Math.max(-124, Math.min(124, dec.y + dy));
            dec.rot = (byte) (((t / 2L) + idx * 5 + ((h >> 20) & 15)) & 15);
        }
    }
}
