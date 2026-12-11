package com.secretfire.client;

import com.secretfire.client.gfx.GfxBridge;

import com.secretfire.item.EmberLanternItem;
import com.secretfire.sound.SecretFireSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * First-person sensory HUD & equipment feedback layer for Planet 9 (secretfire:dead_earth):
 * - Smoothly creeps translucent dendritic ice crystals inward from all 4 screen corners + cool cyan-blue vignette
 *   as chillLevel climbs, melting cleanly when approaching any heat source (Field Heater, Portable Lantern, Ana Ocak).
 * - Emits delicate rising breath vapor plumes below the player's eye line in sub-zero unheated air.
 * - Tracks carried/held Seyyar Fener fuel < 25% for irregular flicker sound cues and < 5% momentary blackouts.
 */
public final class DeadEarthHudOverlay {
    private static final Identifier VIGNETTE_TEXTURE =
            Identifier.fromNamespaceAndPath("secretfire", "textures/misc/cosmic_vignette.png");
    private static final Identifier FROST_CORNERS_TEXTURE =
            Identifier.fromNamespaceAndPath("secretfire", "textures/misc/frost_crystals_corner.png");
    private static final Identifier BREATH_VAPOR_TEXTURE =
            Identifier.fromNamespaceAndPath("secretfire", "textures/misc/breath_vapor.png");

    private static final int MAX_VAPOR_PUFFS = 18;
    private static final List<VaporPuff> VAPOR_PUFFS = new ArrayList<>(MAX_VAPOR_PUFFS);

    private static float smoothedChillLevel = 0.0f;
    private static float breathCycleSec = 0.0f;
    private static boolean exhaledThisCycle = false;
    private static int tickCounter = 0;
    private static long lastCrackleMillis = 0L;
    private static boolean wasBlackout = false;
    /** 1.8s easing relief when the player finally steps out of the cold into warmth. */
    private static final float WARMTH_RELIEF_SECONDS = 1.8f;
    private static final float WARMTH_RELIEF_MAX_ALPHA = 0.18f;
    private static float warmthReliefAlpha = 0.0f;
    private static boolean wasWarmLastTick = false;

    private DeadEarthHudOverlay() {
    }

    public static void reset() {
        VAPOR_PUFFS.clear();
        smoothedChillLevel = 0.0f;
        breathCycleSec = 0.0f;
        exhaledThisCycle = false;
        tickCounter = 0;
        lastCrackleMillis = 0L;
        wasBlackout = false;
        warmthReliefAlpha = 0.0f;
        wasWarmLastTick = false;
    }

    public static void tickClient(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null || mc.isPaused()) {
            return;
        }
        tickCounter++;
        LocalPlayer player = mc.player;

        // 1. Seyyar Fener low-fuel (<25% / <5%) audible wick crackle & flicker state tracking
        tickLanternLowFuelFeedback(mc, player);

        // 2. Breath vapor generation in Planet 9's sub-zero outside atmosphere
        if (!ClientDeadEarthState.isInDeadEarth() || player.isSpectator() || player.isUnderWater() || ClientCosmicVisionState.isActive()) {
            VAPOR_PUFFS.clear();
            breathCycleSec = 0.0f;
            return;
        }

        boolean warm = ClientDeadEarthState.isLocalPlayerWarm();
        float chill = Math.max(smoothedChillLevel, Mth.clamp(player.getPercentFrozen(), 0.0f, 1.0f));
        if (!warm) {
            breathCycleSec += 0.05f;
            float period = chill > 0.45f ? 2.25f : 2.95f;
            if (breathCycleSec >= period) {
                breathCycleSec -= period;
                exhaledThisCycle = false;
            }
            if (!exhaledThisCycle && breathCycleSec >= 0.25f) {
                exhaledThisCycle = true;
                spawnExhaleBreath(mc, player, chill);
            }
        } else {
            breathCycleSec = 0.0f;
            exhaledThisCycle = false;
        }

        // Advance floating HUD vapor plumes
        Iterator<VaporPuff> it = VAPOR_PUFFS.iterator();
        while (it.hasNext()) {
            VaporPuff puff = it.next();
            puff.ageSec += 0.05f;
            if (puff.ageSec >= puff.lifeSec) {
                it.remove();
            }
        }
    }

    private static void tickLanternLowFuelFeedback(Minecraft mc, LocalPlayer player) {
        ItemStack lantern = EmberLanternItem.findHeldOrCarriedLantern(player, false);
        if (lantern.isEmpty()) {
            wasBlackout = false;
            return;
        }
        int charge = EmberLanternItem.getCharge(lantern);
        if (charge <= 0 || charge >= 25) {
            wasBlackout = false;
            return;
        }
        long nowMs = System.currentTimeMillis();
        float flicker = EmberLanternItem.computeLowFuelFlicker(charge, nowMs);
        boolean inBlackout = charge < 5 && flicker < 0.04f;
        long minCooldownMs = charge < 5 ? 950L : 2100L;

        if ((inBlackout && !wasBlackout) || (flicker < 0.36f && (nowMs - lastCrackleMillis) >= minCooldownMs)) {
            if ((nowMs - lastCrackleMillis) >= 650L && mc.getSoundManager() != null) {
                lastCrackleMillis = nowMs;
                float vol = charge < 5 ? 0.24f : 0.14f;
                float pitch = SecretFireSounds.varyPitch(charge < 5 ? 1.08f : 0.96f);
                mc.getSoundManager().play(new SecretFireSoundInstance(
                        SecretFireSounds.LANTERN_CRACKLE,
                        0.0, 0.0, 0.0,
                        vol,
                        pitch,
                        true
                ));
            }
        }
        wasBlackout = inBlackout;
    }

    private static void spawnExhaleBreath(Minecraft mc, LocalPlayer player, float chill) {
        RandomSource rng = player.getRandom();
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        if (firstPerson) {
            int count = chill > 0.45f ? 4 : 3;
            for (int i = 0; i < count && VAPOR_PUFFS.size() < MAX_VAPOR_PUFFS; i++) {
                float u = (rng.nextFloat() - 0.5f) * 0.09f;
                VAPOR_PUFFS.add(new VaporPuff(
                        0.50f + u,
                        0.79f + rng.nextFloat() * 0.06f,
                        (rng.nextFloat() - 0.5f) * 0.035f + (u * 0.25f),
                        -(0.085f + rng.nextFloat() * 0.045f),
                        0.95f + rng.nextFloat() * 0.55f,
                        24.0f + rng.nextFloat() * 18.0f,
                        0.15f + chill * 0.11f
                ));
            }
        } else {
            // Subtle world-space exhale mist when viewing character from 3rd person
            var look = player.getLookAngle();
            var eye = player.getEyePosition();
            for (int i = 0; i < 2; i++) {
                mc.level.addParticle(
                        ParticleTypes.CLOUD,
                        eye.x + look.x * 0.36 + (rng.nextDouble() - 0.5) * 0.08,
                        eye.y - 0.16,
                        eye.z + look.z * 0.36 + (rng.nextDouble() - 0.5) * 0.08,
                        look.x * 0.025 + (rng.nextDouble() - 0.5) * 0.012,
                        0.022 + rng.nextDouble() * 0.015,
                        look.z * 0.025 + (rng.nextDouble() - 0.5) * 0.012
                );
            }
        }
        if (chill > 0.38f && rng.nextInt(3) == 0 && mc.getSoundManager() != null) {
            mc.getSoundManager().play(new SecretFireSoundInstance(
                    SecretFireSounds.FROST_BREATH,
                    0.0, 0.0, 0.0,
                    0.11f + chill * 0.09f,
                    SecretFireSounds.varyPitch(0.96f),
                    true
            ));
        }
    }

    public static void render(
            GuiGraphicsExtractor guiGraphics,
            Minecraft mc,
            int screenWidth,
            int screenHeight,
            float dt,
            float tranceIntensity
    ) {
        if (mc == null || mc.player == null || mc.level == null || !ClientDeadEarthState.isInDeadEarth()) {
            smoothedChillLevel = 0.0f;
            return;
        }
        if (tranceIntensity > 0.25f || ClientCosmicVisionState.isActive()) {
            return;
        }

        boolean warm = ClientDeadEarthState.isLocalPlayerWarm();
        float serverFreeze = Mth.clamp(mc.player.getPercentFrozen(), 0.0f, 1.0f);
        float targetChill = warm ? 0.0f : serverFreeze;
        float blendRate = warm ? (0.68f * dt) : (1.15f * dt);
        if (smoothedChillLevel < targetChill) {
            smoothedChillLevel = Math.min(targetChill, smoothedChillLevel + Math.max(0.01f, blendRate));
        } else {
            smoothedChillLevel = Math.max(targetChill, smoothedChillLevel - Math.max(0.01f, blendRate));
        }

        // Sanctuary warmth relief: one soft amber breath at the screen's lower rim the moment cold breaks.
        if (warm && !wasWarmLastTick && smoothedChillLevel > 0.15f) {
            warmthReliefAlpha = WARMTH_RELIEF_MAX_ALPHA;
        }
        if (warmthReliefAlpha > 0.001f) {
            boolean flashesAllowed = com.secretfire.config.SecretFireConfig.get().enableCinematicScreenFlashes;
            float alphaScale = flashesAllowed ? 1.0f : 0.5f;
            float fadeCurve = warmthReliefAlpha / WARMTH_RELIEF_MAX_ALPHA;
            int bottomAlpha = (int) (warmthReliefAlpha * 255.0f * alphaScale * fadeCurve);
            int clearAlpha = 0;
            int bandTop = screenHeight - Math.max(24, screenHeight / 6);
            guiGraphics.fillGradient(0, bandTop, screenWidth, screenHeight,
                    ARGB.color(clearAlpha, 0, 0, 0), ARGB.color(bottomAlpha, 232, 150, 62));
            warmthReliefAlpha = Math.max(0.0f, warmthReliefAlpha - dt / WARMTH_RELIEF_SECONDS * WARMTH_RELIEF_MAX_ALPHA);
        }
        wasWarmLastTick = warm;

        float chill = Mth.clamp(smoothedChillLevel, 0.0f, 1.0f);

        // 1. Peripheral cyan-blue atmospheric vignette + creeping 4-corner ice crystals
        if (chill > 0.015f) {
            float eased = chill * (0.65f + 0.35f * chill);
            int vigColor = ARGB.colorFromFloat(
                    Mth.clamp(eased * 0.62f, 0.0f, 0.68f),
                    0.44f,
                    0.82f,
                    0.98f
            );
            guiGraphics.blit(
                    RenderPipelines.GUI_TEXTURED,
                    VIGNETTE_TEXTURE,
                    0, 0,
                    0.0f, 0.0f,
                    screenWidth, screenHeight,
                    screenWidth, screenHeight,
                    vigColor
            );

            // Creeping inward corner frost crystals (256x256 per quadrant in 512x512 atlas)
            float shortSide = Math.min(screenWidth, screenHeight);
            int cornerSize = Math.round(shortSide * Mth.lerp(eased, 0.22f, 0.56f));
            int crystalColor = ARGB.colorFromFloat(
                    Mth.clamp(0.18f + eased * 0.72f, 0.0f, 0.90f),
                    0.88f,
                    0.96f,
                    1.00f
            );

            // Top-Left
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, FROST_CORNERS_TEXTURE,
                    0, 0, 0.0f, 0.0f, cornerSize, cornerSize, 256, 256, 512, 512, crystalColor);
            // Top-Right
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, FROST_CORNERS_TEXTURE,
                    screenWidth - cornerSize, 0, 256.0f, 0.0f, cornerSize, cornerSize, 256, 256, 512, 512, crystalColor);
            // Bottom-Left
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, FROST_CORNERS_TEXTURE,
                    0, screenHeight - cornerSize, 0.0f, 256.0f, cornerSize, cornerSize, 256, 256, 512, 512, crystalColor);
            // Bottom-Right
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, FROST_CORNERS_TEXTURE,
                    screenWidth - cornerSize, screenHeight - cornerSize, 256.0f, 256.0f, cornerSize, cornerSize, 256, 256, 512, 512, crystalColor);
        }

        // 2. Rising translucent breath vapor puffs from below sightline in cold helmet view
        if (!VAPOR_PUFFS.isEmpty() && mc.options.getCameraType().isFirstPerson() && GfxBridge.currentScreen(mc) == null) {
            for (int i = 0; i < VAPOR_PUFFS.size(); i++) {
                VaporPuff p = VAPOR_PUFFS.get(i);
                float u = Mth.clamp(p.ageSec / p.lifeSec, 0.0f, 1.0f);
                float env = smoothstep(0.0f, 0.22f, u) * (1.0f - smoothstep(0.35f, 1.0f, u));
                float curl = Mth.sin(u * 4.5f + p.seed) * 0.014f;
                float nx = p.startX + p.vx * p.ageSec + curl;
                float ny = p.startY + p.vy * p.ageSec;
                int size = Math.max(8, Math.round(p.baseSize * (0.85f + u * 1.45f)));
                int px = Math.round(nx * screenWidth) - size / 2;
                int py = Math.round(ny * screenHeight) - size / 2;
                int color = ARGB.colorFromFloat(Mth.clamp(env * p.alpha, 0.0f, 0.34f), 0.90f, 0.97f, 1.00f);
                guiGraphics.blit(
                        RenderPipelines.GUI_TEXTURED,
                        BREATH_VAPOR_TEXTURE,
                        px, py,
                        0.0f, 0.0f,
                        size, size,
                        64, 64,
                        64, 64,
                        color
                );
            }
        }

        // 3. Subtle Hypothermic Stealth indicator when player chills with shuttered/no lantern
        if (GfxBridge.currentScreen(mc) == null && mc.player != null
                && com.secretfire.world.ThermalFieldManager.isClientHypothermicStealth(mc.player, chill)) {
            net.minecraft.network.chat.Component label =
                    net.minecraft.network.chat.Component.translatable("hud.secretfire.cold_stealth");
            int textW = mc.font.width(label);
            int bx = (screenWidth - textW) / 2;
            int by = screenHeight - 54;
            guiGraphics.fill(bx - 6, by - 2, bx + textW + 6, by + 10, 0x88101824);
            guiGraphics.text(mc.font, label, bx, by, 0xFF9EE6FF, false);
        }
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / Math.max(1.0E-4f, e1 - e0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static final class VaporPuff {
        final float startX;
        final float startY;
        final float vx;
        final float vy;
        final float lifeSec;
        final float baseSize;
        final float alpha;
        final float seed;
        float ageSec;

        VaporPuff(float startX, float startY, float vx, float vy, float lifeSec, float baseSize, float alpha) {
            this.startX = startX;
            this.startY = startY;
            this.vx = vx;
            this.vy = vy;
            this.lifeSec = lifeSec;
            this.baseSize = baseSize;
            this.alpha = alpha;
            this.seed = (startX * 19.3f + startY * 7.1f);
        }
    }
}
