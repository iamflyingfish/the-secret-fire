package com.secretfire.mixin.client;

import com.secretfire.client.ClientCosmicVisionState;
import com.secretfire.client.ClientDeadEarthState;
import com.secretfire.client.ClientOrbitalTransitState;
import com.secretfire.client.CosmicHudOverlay;
import com.secretfire.client.OpeningMeteorRenderer;
import com.secretfire.client.compat.IrisCompat;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
/*? if >= 26.2 {*/
import net.minecraft.client.gui.Hud;
/*?} else {*/
/*import net.minecraft.client.gui.Gui;
*//*?}*/
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Suppresses vanilla crosshair, hotbar, effects, and overlays while Cosmic Vision or the opening meteor
 * cinematic is active, draws the Cosmic Vision monologue/vow HUD, and frames subtle widescreen letterbox bars.
 */
/*? if >= 26.2 {*/
@Mixin(Hud.class)
/*?} else {*/
/*@Mixin(Gui.class)
*//*?}*/
public abstract class HudMixin {

    @Inject(method = "extractCameraOverlays", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideCameraOverlaysDuringVision(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (ClientCosmicVisionState.isActive() || ClientOrbitalTransitState.isActive()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideCrosshairDuringVision(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (ClientCosmicVisionState.isActive() || OpeningMeteorRenderer.isCinematicCameraLocked() || ClientOrbitalTransitState.isActive()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractHotbarAndDecorations", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideHotbarDuringVision(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (ClientCosmicVisionState.isActive() || OpeningMeteorRenderer.isCinematicCameraLocked() || ClientOrbitalTransitState.isActive()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractEffects", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideEffectsDuringVision(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (ClientCosmicVisionState.isActive() || OpeningMeteorRenderer.isCinematicCameraLocked() || ClientOrbitalTransitState.isActive()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractBossOverlay", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideBossOverlayDuringVision(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (ClientCosmicVisionState.isActive() || OpeningMeteorRenderer.isCinematicCameraLocked() || ClientOrbitalTransitState.isActive()) {
            ci.cancel();
        }
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void secretfire$renderCosmicVisionOverlay(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (ClientCosmicVisionState.isActive()) {
            float reentryEdge = ClientCosmicVisionState.getReentryEdgeGlowAlpha();
            if (reentryEdge > 0.005f) {
                int w = graphics.guiWidth();
                int h = graphics.guiHeight();
                int edgeH = Math.max(24, Math.round(h * 0.24f));
                int edgeTop = ARGB.color(Mth.clamp(Math.round(reentryEdge * 125.0f), 0, 140), 255, 165, 64);
                int edgeZero = ARGB.color(0, 255, 120, 32);
                graphics.nextStratum();
                graphics.fillGradient(0, 0, w, edgeH, edgeTop, edgeZero);
                graphics.fillGradient(0, h - edgeH, w, h, edgeZero, edgeTop);
            }
            graphics.nextStratum();
            CosmicHudOverlay.renderCosmicVisionHud(graphics);
        } else {
            int w = graphics.guiWidth();
            int h = graphics.guiHeight();
            float flashAlpha = OpeningMeteorRenderer.getScreenFlashAlpha();
            if (flashAlpha > 0.004f) {
                int rgb = OpeningMeteorRenderer.getScreenFlashRgb();
                int a = Mth.clamp(Math.round(flashAlpha * 255.0f), 0, 225);
                graphics.nextStratum();
                graphics.fill(0, 0, w, h, ARGB.color(a, (rgb >>> 16) & 0xFF, (rgb >>> 8) & 0xFF, rgb & 0xFF));
            }
            float letterboxAlpha = OpeningMeteorRenderer.getCinematicLetterboxAlpha();
            if (letterboxAlpha > 0.004f) {
                int barH = Math.max(8, Math.round(h * 0.072f * Mth.clamp(letterboxAlpha, 0.0f, 1.0f)));
                int alpha = Mth.clamp(Math.round(letterboxAlpha * 238.0f), 0, 238);
                int barColor = ARGB.color(alpha, 5, 5, 7);
                graphics.nextStratum();
                graphics.fill(0, 0, w, barH, barColor);
                graphics.fill(0, h - barH, w, h, barColor);
                if (OpeningMeteorRenderer.isImpactTriggered()) {
                    int trimAlpha = Mth.clamp(Math.round(letterboxAlpha * 160.0f), 0, 180);
                    int trimCol = ARGB.color(trimAlpha, 255, 185, 88);
                    graphics.fill(0, barH, w, barH + 1, trimCol);
                    graphics.fill(0, h - barH - 1, w, h - barH, trimCol);
                }
                if (OpeningMeteorRenderer.canUnlockCameraByPlayer()) {
                    var mc = net.minecraft.client.Minecraft.getInstance();
                    if (mc != null && mc.font != null) {
                        var hint = net.minecraft.network.chat.Component.translatable("hud.secretfire.meteor.unlock_hint");
                        int hx = w - mc.font.width(hint) - 10;
                        int hy = h - barH - 12;
                        graphics.text(mc.font, hint, hx, hy, ARGB.color(Mth.clamp(Math.round(letterboxAlpha * 210.0f), 0, 210), 232, 214, 178), true);
                    }
                }
            }
            if (ClientCosmicVisionState.getWhiteGoldExitFadeAlpha() > 0.004f) {
                graphics.nextStratum();
                CosmicHudOverlay.renderCosmicVisionExitFade(graphics);
            }
            float ascensionVeil = ClientDeadEarthState.getSmoothedVeilAlpha();
            if (ascensionVeil > 0.004f) {
                int alpha = Mth.clamp(Math.round(ascensionVeil * 255.0f), 0, 255);
                graphics.nextStratum();
                graphics.fill(0, 0, w, h, ARGB.color(alpha, 5, 5, 7));
            }
            if (ClientOrbitalTransitState.isActive()) {
                float orbReentry = ClientOrbitalTransitState.getReentryEdgeAlpha();
                if (orbReentry > 0.005f) {
                    int edgeH = Math.max(20, Math.round(h * 0.20f));
                    int hot = ARGB.color(Mth.clamp(Math.round(orbReentry * 115.0f), 0, 130), 255, 148, 56);
                    int zero = ARGB.color(0, 255, 92, 24);
                    graphics.nextStratum();
                    graphics.fillGradient(0, 0, w, edgeH, hot, zero);
                    graphics.fillGradient(0, h - edgeH, w, h, zero, hot);
                }
                var mc = net.minecraft.client.Minecraft.getInstance();
                if (mc != null && mc.font != null) {
                    float progress = Mth.clamp(ClientOrbitalTransitState.getElapsedSec() / ClientOrbitalTransitState.TOTAL_DURATION_SEC, 0.0f, 1.0f);
                    float vis = Mth.clamp(progress < 0.08f ? progress / 0.08f : (progress > 0.90f ? (1.0f - progress) / 0.10f : 1.0f), 0.0f, 1.0f);
                    if (vis > 0.02f) {
                        int altKm = ClientOrbitalTransitState.getSimulatedAltitudeKm();
                        var dest = net.minecraft.network.chat.Component.translatable(
                                ClientOrbitalTransitState.isToPlanet9() ? "hud.secretfire.transit.dest_p9" : "hud.secretfire.transit.dest_overworld"
                        );
                        var line = net.minecraft.network.chat.Component.translatable("hud.secretfire.transit.telemetry", dest, altKm);
                        int barW = 148;
                        int bx = (w - barW) / 2;
                        int by = h - 22;
                        int textA = Mth.clamp(Math.round(vis * 230.0f), 0, 235);
                        graphics.nextStratum();
                        graphics.text(mc.font, line, (w - mc.font.width(line)) / 2, by - 12, ARGB.color(textA, 242, 224, 186), true);
                        graphics.fill(bx, by, bx + barW, by + 2, ARGB.color(Mth.clamp(Math.round(vis * 120.0f), 0, 140), 18, 22, 32));
                        graphics.fill(bx, by, bx + Math.max(2, Math.round(barW * progress)), by + 2, ARGB.color(textA, 244, 186, 72));
                        if (ClientOrbitalTransitState.canFastLand()) {
                            var skipHint = net.minecraft.network.chat.Component.translatable("hud.secretfire.transit.fast_land");
                            graphics.text(mc.font, skipHint, (w - mc.font.width(skipHint)) / 2, by + 6, ARGB.color(textA, 178, 214, 248), true);
                        }
                    }
                }
            }
        }
    }
}
