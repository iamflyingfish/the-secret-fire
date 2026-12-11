package com.secretfire.client;

import com.secretfire.client.gfx.GfxBridge;
import com.secretfire.sound.SecretFireSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.List;

/**
 * Coordinates the custom Planet 9 (secretfire:dead_earth) main menu panorama experience:
 * - Toggleable between Planet 9 cubemap and Vanilla panorama via TitleScreen's corner button
 * - Fine drifting frost, basalt ash, and faint distant ember motes over the backdrop
 * - Quiet deep-space cryogenic wind ambient bed while viewing the Planet 9 menu scene
 */
public final class SecretFirePanorama {
    private static final int SPECK_COUNT = 38;
    private static final List<MenuSpeck> SPECKS = new ArrayList<>(SPECK_COUNT);

    private static boolean enabled = true;
    private static boolean enabledInitialized = false;
    private static boolean specksInitialized = false;
    private static long lastFrameNanos = 0L;
    private static MenuAmbientSoundInstance activeAmbientSound = null;

    private SecretFirePanorama() {
    }

    public static boolean isEnabled() {
        if (!enabledInitialized) {
            enabled = com.secretfire.config.SecretFireConfig.get().enablePlanet9Panorama;
            enabledInitialized = true;
        }
        return enabled;
    }

    public static boolean isMenuAudioActive(Minecraft mc) {
        return isEnabled() && mc != null && mc.level == null && GfxBridge.currentScreen(mc) instanceof TitleScreen;
    }

    public static void toggle(Minecraft mc) {
        setEnabled(!isEnabled(), mc);
    }

    public static void setEnabled(boolean value, Minecraft mc) {
        enabled = value;
        enabledInitialized = true;
        com.secretfire.config.SecretFireConfig cfg = com.secretfire.config.SecretFireConfig.get();
        if (cfg.enablePlanet9Panorama != value) {
            cfg.enablePlanet9Panorama = value;
            com.secretfire.config.SecretFireConfig.save();
        }
        if (!enabled) {
            stopMenuAmbient(mc);
        } else {
            ensureMenuAmbientPlaying(mc);
        }
    }

    public static void tickClient(Minecraft mc) {
        if (mc == null || mc.level != null || !(GfxBridge.currentScreen(mc) instanceof TitleScreen) || !isEnabled()) {
            stopMenuAmbient(mc);
            return;
        }
        ensureMenuAmbientPlaying(mc);
    }

    private static void ensureMenuAmbientPlaying(Minecraft mc) {
        if (mc == null || !isEnabled() || mc.level != null || !(GfxBridge.currentScreen(mc) instanceof TitleScreen)) {
            return;
        }
        SoundManager sm = mc.getSoundManager();
        if (sm == null) {
            return;
        }
        mc.getMusicManager().stopPlaying();
        if (activeAmbientSound != null && !activeAmbientSound.isStopped() && sm.isActive(activeAmbientSound)) {
            activeAmbientSound.cancelFadeOut();
            return;
        }
        activeAmbientSound = new MenuAmbientSoundInstance();
        sm.play(activeAmbientSound);
    }

    public static void stopMenuAmbient(Minecraft mc) {
        if (activeAmbientSound != null) {
            activeAmbientSound.beginFadeOut();
            if (mc == null || mc.level != null) {
                SoundManager sm = mc != null ? mc.getSoundManager() : null;
                if (sm != null) {
                    sm.stop(activeAmbientSound);
                }
                activeAmbientSound = null;
            }
        }
    }

    public static void renderForegroundSpecks(GuiGraphicsExtractor guiGraphics, int width, int height) {
        if (!isEnabled()) {
            return;
        }
        long now = System.nanoTime();
        if (lastFrameNanos == 0L) {
            lastFrameNanos = now;
        }
        float dt = Mth.clamp((now - lastFrameNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastFrameNanos = now;

        if (!specksInitialized) {
            initSpecks();
        }

        for (int i = 0; i < SPECKS.size(); i++) {
            MenuSpeck s = SPECKS.get(i);
            s.x += s.vx * dt;
            s.y += s.vy * dt;
            s.phase += dt * s.twinkleSpeed;

            if (s.x < -0.02f) s.x += 1.04f;
            if (s.x > 1.02f) s.x -= 1.04f;
            if (s.y < -0.02f) s.y += 1.04f;
            if (s.y > 1.02f) s.y -= 1.04f;

            float pulse = 0.62f + 0.38f * Mth.sin(s.phase);
            float alpha = s.baseAlpha * pulse;
            int color = ARGB.colorFromFloat(alpha, s.r, s.g, s.b);
            int px = Math.round(s.x * width);
            int py = Math.round(s.y * height);
            guiGraphics.fill(px, py, px + s.size, py + s.size, color);
        }
    }

    private static void initSpecks() {
        specksInitialized = true;
        SPECKS.clear();
        RandomSource rng = RandomSource.create(260909L);
        for (int i = 0; i < SPECK_COUNT; i++) {
            int kind = i % 9;
            float r, g, b, alpha, vy, vx;
            int size;
            if (kind == 0) {
                // Rare distant hearth ember mote drifting slowly upward near horizon belt
                r = 0.94f;
                g = 0.56f;
                b = 0.22f;
                alpha = 0.22f + rng.nextFloat() * 0.14f;
                vx = 0.004f + (rng.nextFloat() - 0.5f) * 0.008f;
                vy = -(0.008f + rng.nextFloat() * 0.010f);
                size = 1;
            } else if (kind <= 4) {
                // Fine pale ice frost dust drifting gently diagonally in cold wind
                r = 0.72f;
                g = 0.91f;
                b = 1.00f;
                alpha = 0.16f + rng.nextFloat() * 0.18f;
                vx = -(0.012f + rng.nextFloat() * 0.016f);
                vy = 0.004f + rng.nextFloat() * 0.008f;
                size = rng.nextFloat() < 0.25f ? 2 : 1;
            } else {
                // Dark pale-slate volcanic ash speck
                r = 0.52f;
                g = 0.58f;
                b = 0.66f;
                alpha = 0.12f + rng.nextFloat() * 0.14f;
                vx = -(0.008f + rng.nextFloat() * 0.012f);
                vy = 0.003f + rng.nextFloat() * 0.007f;
                size = 1;
            }
            SPECKS.add(new MenuSpeck(
                    rng.nextFloat(),
                    rng.nextFloat(),
                    vx,
                    vy,
                    size,
                    alpha,
                    r, g, b,
                    rng.nextFloat() * Mth.TWO_PI,
                    1.2f + rng.nextFloat() * 2.1f
            ));
        }
    }

    private static final class MenuSpeck {
        float x;
        float y;
        final float vx;
        final float vy;
        final int size;
        final float baseAlpha;
        final float r;
        final float g;
        final float b;
        float phase;
        final float twinkleSpeed;

        MenuSpeck(
                float x, float y, float vx, float vy, int size, float baseAlpha,
                float r, float g, float b, float phase, float twinkleSpeed
        ) {
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.size = size;
            this.baseAlpha = baseAlpha;
            this.r = r;
            this.g = g;
            this.b = b;
            this.phase = phase;
            this.twinkleSpeed = twinkleSpeed;
        }
    }

    private static final class MenuAmbientSoundInstance extends AbstractTickableSoundInstance implements SecretFireAudio {
        private boolean fadingOut = false;
        private int ageTicks = 0;

        MenuAmbientSoundInstance() {
            super(SecretFireSounds.MENU_AMBIENT, SoundSource.AMBIENT, RandomSource.create());
            this.looping = true;
            this.delay = 0;
            this.relative = true;
            this.attenuation = SoundInstance.Attenuation.NONE;
            this.x = 0.0;
            this.y = 0.0;
            this.z = 0.0;
            this.volume = 0.02f;
            this.pitch = 1.0f;
        }

        void beginFadeOut() {
            this.fadingOut = true;
        }

        void cancelFadeOut() {
            this.fadingOut = false;
        }

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.level != null || !(GfxBridge.currentScreen(mc) instanceof TitleScreen) || !SecretFirePanorama.isEnabled()) {
                this.fadingOut = true;
            }
            if (this.fadingOut) {
                this.volume = Math.max(0.0f, this.volume - 0.035f);
                if (this.volume <= 0.005f) {
                    this.stop();
                }
                return;
            }
            this.ageTicks++;
            float fadeIn = Mth.clamp(this.ageTicks / 30.0f, 0.0f, 1.0f);
            this.volume = 0.30f * fadeIn;
        }
    }
}
