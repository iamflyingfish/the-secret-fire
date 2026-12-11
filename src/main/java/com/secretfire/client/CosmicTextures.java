package com.secretfire.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** Registers the procedural textures used by the cosmic scene and lantern renderer. */
public final class CosmicTextures {
    public static final Identifier WHITE_PIXEL =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/white_pixel.png");
    public static final Identifier SOFT_GLOW =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/soft_glow.png");
    public static final Identifier NEBULA_BLUE_GOLD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/nebula_blue_gold.png");
    public static final Identifier NEBULA_TEAL_EMBER =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/nebula_teal_ember.png");
    public static final Identifier SPIRAL_MILKY_WAY =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/spiral_milky_way.png");
    public static final Identifier SUN_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/sun_hd.png");
    public static final Identifier VENUS_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/venus_hd.png");
    public static final Identifier MARS_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/mars_hd.png");
    public static final Identifier MOON_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/moon_hd.png");
    public static final Identifier EARTH_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/earth_hd.png");
    public static final Identifier EARTH_CLOUDS_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/earth_clouds_hd.png");
    public static final Identifier MERCURY_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/mercury_hd.png");
    public static final Identifier JUPITER_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/jupiter_hd.png");
    public static final Identifier SATURN_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/saturn_hd.png");
    public static final Identifier SATURN_RINGS_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/saturn_rings_hd.png");
    public static final Identifier URANUS_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/uranus_hd.png");
    public static final Identifier URANUS_RINGS_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/uranus_rings_hd.png");
    public static final Identifier NEPTUNE_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/neptune_hd.png");
    public static final Identifier NINTH_PLANET_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/ninth_planet_hd.png");
    public static final Identifier NINTH_PLANET_BELT_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/ninth_planet_belt_hd.png");
    public static final Identifier NINTH_PLANET_HAZE_HD =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/ninth_planet_haze_hd.png");
    public static final Identifier LANTERN_FLAME_CORE =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/lantern_flame_core.png");
    public static final Identifier LANTERN_FLAME_OUTER =
            Identifier.fromNamespaceAndPath("secretfire", "textures/cosmic/lantern_flame_outer.png");

    private record TextureSpec(Identifier id, String label, Supplier<NativeImage> generator) {
    }

    private record PendingTexture(Identifier id, String label, NativeImage image) {
    }

    private static final List<TextureSpec> TEXTURE_SPECS = List.of(
            new TextureSpec(WHITE_PIXEL, "cosmic_white_pixel", () -> generateWhitePixel(16, 16)),
            new TextureSpec(SOFT_GLOW, "cosmic_soft_glow", () -> generateSoftGlow(128)),
            new TextureSpec(NEBULA_BLUE_GOLD, "cosmic_nebula_blue_gold", () -> generateNebula(512, 31991L, true)),
            new TextureSpec(NEBULA_TEAL_EMBER, "cosmic_nebula_teal_ember", () -> generateNebula(512, 77341L, false)),
            new TextureSpec(SPIRAL_MILKY_WAY, "cosmic_spiral_milky_way", () -> generateSpiralMilkyWay(512)),
            new TextureSpec(SUN_HD, "cosmic_sun_hd", () -> generateSunHd(256, 128)),
            new TextureSpec(VENUS_HD, "cosmic_venus_hd", () -> generateVenusHd(512, 256)),
            new TextureSpec(MARS_HD, "cosmic_mars_hd", () -> generateMarsHd(1024, 512)),
            new TextureSpec(MOON_HD, "cosmic_moon_hd", () -> generateMoonHd(1024, 512)),
            new TextureSpec(EARTH_HD, "cosmic_earth_hd", () -> generateEarthHd(1024, 512)),
            new TextureSpec(EARTH_CLOUDS_HD, "cosmic_earth_clouds_hd", () -> generateEarthCloudsHd(1024, 512)),
            new TextureSpec(MERCURY_HD, "cosmic_mercury_hd", () -> generateMercuryHd(256, 128)),
            new TextureSpec(JUPITER_HD, "cosmic_jupiter_hd", () -> generateJupiterHd(1024, 512)),
            new TextureSpec(SATURN_HD, "cosmic_saturn_hd", () -> generateSaturnHd(1024, 512)),
            new TextureSpec(SATURN_RINGS_HD, "cosmic_saturn_rings_hd", () -> generateSaturnRingsHd(1024, 32)),
            new TextureSpec(URANUS_HD, "cosmic_uranus_hd", () -> generateUranusHd(256, 128)),
            new TextureSpec(URANUS_RINGS_HD, "cosmic_uranus_rings_hd", () -> generateUranusRingsHd(256, 16)),
            new TextureSpec(NEPTUNE_HD, "cosmic_neptune_hd", () -> generateNeptuneHd(512, 256)),
            new TextureSpec(NINTH_PLANET_HD, "cosmic_ninth_planet_hd", () -> generateNinthPlanetHd(1024, 512)),
            new TextureSpec(NINTH_PLANET_BELT_HD, "cosmic_ninth_planet_belt_hd", () -> generateNinthPlanetBeltHd(1024, 32)),
            new TextureSpec(NINTH_PLANET_HAZE_HD, "cosmic_ninth_planet_haze_hd", () -> generateNinthPlanetHazeHd(512, 256))
    );

    private static final int MAX_UPLOADS_PER_STEP = 2;
    private static final Object STATE_LOCK = new Object();
    private static final Map<Identifier, PendingTexture> READY_MAP = new HashMap<>();
    private static final Set<Identifier> UPLOADED = new HashSet<>();
    private static final AtomicBoolean PRELOAD_STARTED = new AtomicBoolean(false);

    private static volatile boolean registered = false;
    private static volatile boolean lanternFlamesRegistered = false;

    private CosmicTextures() {
    }

    /** Generates all heavy procedural cosmic NativeImages asynchronously off the render thread. */
    public static void preloadAsync() {
        if (registered || !PRELOAD_STARTED.compareAndSet(false, true)) {
            return;
        }
        CompletableFuture.runAsync(() -> {
            for (TextureSpec spec : TEXTURE_SPECS) {
                synchronized (STATE_LOCK) {
                    if (registered || UPLOADED.contains(spec.id()) || READY_MAP.containsKey(spec.id())) {
                        continue;
                    }
                }
                NativeImage img = spec.generator().get();
                synchronized (STATE_LOCK) {
                    if (registered || UPLOADED.contains(spec.id()) || READY_MAP.containsKey(spec.id())) {
                        img.close();
                    } else {
                        READY_MAP.put(spec.id(), new PendingTexture(spec.id(), spec.label(), img));
                    }
                }
            }
        }, runnable -> {
            Thread t = new Thread(runnable, "SecretFire-CosmicTexturePreloader");
            t.setDaemon(true);
            t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
            t.start();
        });
    }

    /**
     * Must run on the render thread: uploads up to 2 already-generated textures per call
     * so GPU upload spreads invisibly across idle client ticks. Returns true while more remain.
     */
    public static boolean pumpUploadStep() {
        if (registered) {
            return false;
        }
        preloadAsync();
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getTextureManager() == null) {
            return true;
        }
        TextureManager tm = mc.getTextureManager();
        if (!lanternFlamesRegistered) {
            ensureLanternFlameRegistered();
            return true;
        }

        int uploadedThisStep = 0;
        for (TextureSpec spec : TEXTURE_SPECS) {
            if (uploadedThisStep >= MAX_UPLOADS_PER_STEP) {
                break;
            }
            PendingTexture pending = null;
            synchronized (STATE_LOCK) {
                if (!UPLOADED.contains(spec.id())) {
                    pending = READY_MAP.remove(spec.id());
                    if (pending != null) {
                        UPLOADED.add(spec.id());
                    }
                }
            }
            if (pending != null) {
                register(tm, pending.id(), pending.label(), pending.image());
                uploadedThisStep++;
            }
        }

        synchronized (STATE_LOCK) {
            if (UPLOADED.size() >= TEXTURE_SPECS.size()) {
                registered = true;
                return false;
            }
        }
        return true;
    }

    public static synchronized void ensureSkyBaseRegistered() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getTextureManager() == null) {
            return;
        }
        TextureManager tm = mc.getTextureManager();
        for (int i = 0; i < 2; i++) {
            TextureSpec spec = TEXTURE_SPECS.get(i);
            PendingTexture pending;
            synchronized (STATE_LOCK) {
                if (UPLOADED.contains(spec.id())) {
                    continue;
                }
                pending = READY_MAP.remove(spec.id());
                UPLOADED.add(spec.id());
            }
            if (pending != null) {
                register(tm, pending.id(), pending.label(), pending.image());
            } else {
                register(tm, spec.id(), spec.label(), spec.generator().get());
            }
        }
    }

    public static synchronized void ensureLanternFlameRegistered() {
        if (lanternFlamesRegistered) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getTextureManager() == null) {
            return;
        }
        TextureManager tm = mc.getTextureManager();
        register(tm, LANTERN_FLAME_CORE, "lantern_flame_core", generateLanternFlame(64, 128, true));
        register(tm, LANTERN_FLAME_OUTER, "lantern_flame_outer", generateLanternFlame(64, 128, false));
        lanternFlamesRegistered = true;
    }

    public static void ensureRegistered() {
        ensureLanternFlameRegistered();
        if (registered) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getTextureManager() == null) {
            return;
        }
        TextureManager tm = mc.getTextureManager();
        for (TextureSpec spec : TEXTURE_SPECS) {
            PendingTexture pending;
            synchronized (STATE_LOCK) {
                if (UPLOADED.contains(spec.id())) {
                    continue;
                }
                pending = READY_MAP.remove(spec.id());
                if (pending != null) {
                    UPLOADED.add(spec.id());
                }
            }
            if (pending == null) {
                NativeImage img = spec.generator().get();
                synchronized (STATE_LOCK) {
                    if (UPLOADED.add(spec.id())) {
                        pending = new PendingTexture(spec.id(), spec.label(), img);
                    } else {
                        img.close();
                    }
                }
            }
            if (pending != null) {
                register(tm, pending.id(), pending.label(), pending.image());
            }
        }
        synchronized (STATE_LOCK) {
            registered = true;
            for (PendingTexture leftover : READY_MAP.values()) {
                leftover.image().close();
            }
            READY_MAP.clear();
        }
    }

    public static AbstractTexture get(Identifier id) {
        ensureRegistered();
        return Minecraft.getInstance().getTextureManager().getTexture(id);
    }

    private static void register(TextureManager tm, Identifier id, String label, NativeImage image) {
        DynamicTexture tex = new DynamicTexture(() -> label, image);
        tm.register(id, tex);
    }

    private static NativeImage generateWhitePixel(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.setPixel(x, y, 0xFFFFFFFF);
            }
        }
        return img;
    }

    /**
     * 64x128 procedural turbulent teardrop flame texture for Seyyar Fener:
     * - Rounded droplet base at bottom (v -> 1.0, hNorm -> 0.0)
     * - Slender flickering flame tongue at top (v -> 0.0, hNorm -> 1.0)
     * - Strict smoothstep falloff to alpha = 0 before all 4 quad edges so quad borders are never visible.
     */
    private static NativeImage generateLanternFlame(int w, int h, boolean isCore) {
        NativeImage img = new NativeImage(w, h, false);
        long seed = isCore ? 11479L : 22853L;

        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            float hNorm = 1.0f - v;

            float bottomFade = smoothstep(0.02f, 0.14f, hNorm);
            float topLimit = isCore ? 0.78f : 0.96f;
            float topFade = 1.0f - smoothstep(isCore ? 0.36f : 0.58f, topLimit, hNorm);
            float verticalMask = bottomFade * topFade;

            if (verticalMask <= 0.001f) {
                for (int x = 0; x < w; x++) {
                    img.setPixel(x, y, 0x00FFFFFF);
                }
                continue;
            }

            float bellyCurve;
            if (hNorm < 0.24f) {
                float b = Mth.clamp(hNorm / 0.24f, 0.0f, 1.0f);
                bellyCurve = Mth.sqrt(b) * (0.92f + 0.08f * b);
            } else {
                float t = Mth.clamp((hNorm - 0.24f) / (topLimit - 0.24f), 0.0f, 1.0f);
                bellyCurve = (float) Math.pow(1.0f - t, isCore ? 1.55 : 1.28);
            }
            float maxHalfWidth = (isCore ? 0.56f : 0.74f) * bellyCurve;

            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float dx = (u - 0.5f) * 2.0f;

                float turb = (fbm2D(u * 4.5f, hNorm * 7.5f, 3, seed) - 0.5f) * (isCore ? 0.14f : 0.28f) * hNorm;
                float edgeRipples = (fbm2D(u * 9.5f + 2.3f, hNorm * 13.0f, 2, seed + 71L) - 0.5f) * (isCore ? 0.08f : 0.17f);

                float localHalfW = Math.max(0.02f, maxHalfWidth + edgeRipples * bellyCurve);
                float dist = Math.abs(dx - turb) / localHalfW;

                if (dist >= 1.0f || Math.abs(dx) >= 0.94f) {
                    img.setPixel(x, y, 0x00FFFFFF);
                    continue;
                }

                float radial = 1.0f - smoothstep(0.0f, 1.0f, dist);
                float edgeGuard = 1.0f - smoothstep(0.78f, 0.94f, Math.abs(dx));
                float filament = 0.85f + 0.25f * fbm2D(u * 7.0f, hNorm * 10.5f, 2, seed + 193L);
                float coreSoftener = isCore
                        ? (0.62f + 0.38f * radial)
                        : (0.36f + 0.64f * (float) Math.pow(radial, 1.12));

                float alphaF = Mth.clamp(radial * coreSoftener * filament * verticalMask * edgeGuard, 0.0f, 1.0f);
                int alpha = Mth.clamp(Math.round(alphaF * 255.0f), 0, 255);
                img.setPixel(x, y, ARGB.color(alpha, 255, 255, 255));
            }
        }
        return img;
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = Mth.clamp((x - edge0) / Math.max(1.0e-5f, edge1 - edge0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static float fbm2D(float x, float y, int octaves, long seed) {
        float sum = 0.0f;
        float amp = 0.5f;
        float freq = 1.0f;
        float norm = 0.0f;
        for (int i = 0; i < octaves; i++) {
            sum += amp * valueNoise2D(x * freq, y * freq, seed + i * 131L);
            norm += amp;
            amp *= 0.5f;
            freq *= 2.02f;
        }
        return sum / Math.max(1.0e-5f, norm);
    }

    private static float valueNoise2D(float x, float y, long seed) {
        int x0 = Mth.floor(x);
        int y0 = Mth.floor(y);
        float fx = x - x0;
        float fy = y - y0;
        float ux = fx * fx * (3.0f - 2.0f * fx);
        float uy = fy * fy * (3.0f - 2.0f * fy);

        float n00 = hash2D(x0, y0, seed);
        float n10 = hash2D(x0 + 1, y0, seed);
        float n01 = hash2D(x0, y0 + 1, seed);
        float n11 = hash2D(x0 + 1, y0 + 1, seed);
        return Mth.lerp(uy, Mth.lerp(ux, n00, n10), Mth.lerp(ux, n01, n11));
    }

    private static float hash2D(int x, int y, long seed) {
        long h = seed;
        h ^= (long) x * 0x9E3779B97F4A7C15L;
        h ^= (long) y * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h ^= (h >>> 31);
        return ((h >>> 40) & 0xFFFFFFL) / (float) 0x1000000L;
    }

    private static NativeImage generateSoftGlow(int size) {
        NativeImage img = new NativeImage(size, size, false);
        for (int y = 0; y < size; y++) {
            float dy = ((y + 0.5f) / size - 0.5f) * 2.0f;
            for (int x = 0; x < size; x++) {
                float dx = ((x + 0.5f) / size - 0.5f) * 2.0f;
                float r2 = dx * dx + dy * dy;
                float edgeFade = 1.0f - smoothstep(0.68f, 1.0f, Mth.sqrt(r2));
                float g = (float) Math.exp(-r2 * 4.2f) * edgeFade;
                int a = Mth.clamp(Math.round(g * 255.0f), 0, 255);
                img.setPixel(x, y, ARGB.color(a, 255, 255, 255));
            }
        }
        return img;
    }

    private static NativeImage generateNebula(int size, long seed, boolean blueGold) {
        NativeImage img = new NativeImage(size, size, false);
        for (int y = 0; y < size; y++) {
            float dy = ((y + 0.5f) / size - 0.5f) * 2.0f;
            float v = (y + 0.5f) / size;
            for (int x = 0; x < size; x++) {
                float dx = ((x + 0.5f) / size - 0.5f) * 2.0f;
                float u = (x + 0.5f) / size;
                float r = Mth.sqrt(dx * dx + dy * dy);
                float radialMask = 1.0f - smoothstep(0.20f, 0.96f, r);
                if (radialMask <= 0.002f) {
                    img.setPixel(x, y, 0x00000000);
                    continue;
                }
                float warp = fbm2D(u * 3.8f + 1.2f, v * 3.8f + 2.7f, 4, seed);
                float cloud = fbm2D(u * 5.2f + warp * 1.4f, v * 5.2f - warp * 1.1f, 4, seed + 503L);
                float density = smoothstep(0.32f, 0.78f, cloud) * radialMask;
                int red = blueGold
                        ? Mth.lerpInt(warp, 38, 255)
                        : Mth.lerpInt(warp, 18, 255);
                int green = blueGold
                        ? Mth.lerpInt(warp, 128, 178)
                        : Mth.lerpInt(warp, 105, 130);
                int blue = blueGold
                        ? Mth.lerpInt(warp, 255, 76)
                        : Mth.lerpInt(warp, 185, 42);
                int alpha = Mth.clamp(Math.round(density * 210.0f), 0, 255);
                img.setPixel(x, y, ARGB.color(alpha, red, green, blue));
            }
        }
        return img;
    }

    private static NativeImage generateSpiralMilkyWay(int size) {
        NativeImage img = new NativeImage(size, size, false);
        for (int y = 0; y < size; y++) {
            float dy = ((y + 0.5f) / size - 0.5f) * 2.0f;
            for (int x = 0; x < size; x++) {
                float dx = ((x + 0.5f) / size - 0.5f) * 2.0f;
                float r = Mth.sqrt(dx * dx + dy * dy);
                if (r >= 0.98f) {
                    img.setPixel(x, y, 0x00000000);
                    continue;
                }
                float angle = (float) Math.atan2(dy, dx);
                float armPhase = angle * 2.0f - r * 7.2f;
                float arm = 0.5f + 0.5f * Mth.cos(armPhase);
                float armSharp = (float) Math.pow(arm, 2.2);
                float noise = fbm2D((dx + 1.0f) * 4.5f, (dy + 1.0f) * 4.5f, 3, 9127L);
                float coreGlow = (float) Math.exp(-r * r * 11.0f);
                float outerFade = 1.0f - smoothstep(0.45f, 0.98f, r);
                float intensity = Mth.clamp(coreGlow + armSharp * (0.45f + 0.55f * noise) * outerFade, 0.0f, 1.0f);

                int red = Mth.lerpInt(coreGlow, 155, 255);
                int green = Mth.lerpInt(coreGlow, 198, 240);
                int blue = Mth.lerpInt(coreGlow, 255, 195);
                int alpha = Mth.clamp(Math.round(intensity * 235.0f), 0, 255);
                img.setPixel(x, y, ARGB.color(alpha, red, green, blue));
            }
        }
        return img;
    }

    private static float sphereFbm(float u, float v, float scale, int octaves, long seed) {
        float lon = u * Mth.TWO_PI;
        float lat = (v - 0.5f) * Mth.PI;
        float cx = Mth.cos(lat) * Mth.cos(lon);
        float cy = Mth.sin(lat);
        float cz = Mth.cos(lat) * Mth.sin(lon);
        float a = fbm2D((cx + 2.0f) * scale, (cy + cz + 4.0f) * scale, octaves, seed);
        float b = fbm2D((cz + 2.0f) * scale, (cx - cy + 4.0f) * scale, octaves, seed + 317L);
        return (a + b) * 0.5f;
    }

    private static NativeImage generateSunHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float gran = sphereFbm(u, v, 4.2f, 4, 4401L);
                float flare = sphereFbm(u, v, 1.9f, 3, 8821L);
                float heat = Mth.clamp(gran * 0.65f + flare * 0.45f, 0.0f, 1.0f);
                int r = 255;
                int g = Mth.lerpInt(heat, 145, 252);
                int b = Mth.lerpInt(smoothstep(0.45f, 0.95f, heat), 22, 232);
                img.setPixel(x, y, ARGB.color(255, r, g, b));
            }
        }
        return img;
    }

    private static NativeImage generateVenusHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float warp = sphereFbm(u, v, 2.2f, 4, 1501L);
                float chevron = 0.5f + 0.5f * Mth.sin((v + (warp - 0.5f) * 0.24f) * Mth.PI * 10.0f);
                float veil = sphereFbm(u + warp * 0.12f, v, 4.4f, 4, 3109L);
                float mix = Mth.clamp(chevron * 0.34f + veil * 0.66f, 0.0f, 1.0f);
                int r = Mth.lerpInt(mix, 168, 250);
                int g = Mth.lerpInt(mix, 94, 212);
                int b = Mth.lerpInt(mix, 36, 140);
                img.setPixel(x, y, ARGB.color(255, r, g, b));
            }
        }
        return img;
    }

    private static NativeImage generateMarsHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float basalt = sphereFbm(u, v, 2.3f, 4, 2707L);
                float dust = sphereFbm(u, v, 5.8f, 4, 6113L);
                float canyon = Math.abs(sphereFbm(u, v, 3.6f, 3, 4817L) - 0.5f);
                float scar = 1.0f - smoothstep(0.01f, 0.09f, canyon);
                float polarEdge = Math.abs(v - 0.5f) + (dust - 0.5f) * 0.032f;
                float polar = smoothstep(0.415f, 0.468f, polarEdge);

                float ochreMix = Mth.clamp(basalt * 0.62f + dust * 0.38f, 0.0f, 1.0f);
                int r = Mth.lerpInt(ochreMix, 102, 224);
                int g = Mth.lerpInt(ochreMix, 38, 112);
                int b = Mth.lerpInt(ochreMix, 22, 66);
                if (scar > 0.02f) {
                    r = Mth.lerpInt(scar * 0.65f, r, 72);
                    g = Mth.lerpInt(scar * 0.65f, g, 24);
                    b = Mth.lerpInt(scar * 0.65f, b, 16);
                }

                // Dark basaltic plains (Syrtis Major / Acidalia): low albedo, low relief, reddish-black.
                float darkPlain = smoothstep(0.56f, 0.72f, sphereFbm(u, v, 1.9f, 3, 3329L)) * smoothstep(0.20f, 0.05f, Math.abs(v - 0.40f));
                r = Mth.lerpInt(darkPlain * 0.78f, r, 58);
                g = Mth.lerpInt(darkPlain * 0.78f, g, 30);
                b = Mth.lerpInt(darkPlain * 0.78f, b, 24);

                // Valles Marineris: a long equatorial rift, drawn as a great circle arc so it stays a canyon band.
                float lt = (v - 0.44f) / 0.085f;
                float riftLon = 0.55f + lt * 0.16f * Mth.cos(lt * 2.4f);
                float dLon = u - riftLon;
                if (dLon > 0.5f) dLon -= 1.0f;
                if (dLon < -0.5f) dLon += 1.0f;
                float rift = (1.0f - smoothstep(0.004f, 0.030f, Math.abs(dLon)))
                        * (1.0f - smoothstep(0.55f, 1.0f, Math.abs(lt)))
                        * (0.72f + 0.28f * dust);
                r = Mth.lerpInt(rift * 0.82f, r, 44);
                g = Mth.lerpInt(rift * 0.82f, g, 18);
                b = Mth.lerpInt(rift * 0.82f, b, 14);

                if (polar > 0.02f) {
                    r = Mth.lerpInt(polar, r, 242);
                    g = Mth.lerpInt(polar, g, 244);
                    b = Mth.lerpInt(polar, b, 250);
                }
                img.setPixel(x, y, ARGB.color(255, r, g, b));
            }
        }
        return img;
    }

    /** 18 anchored lunar impact basins: (lonDeg, latDeg, radiusRad, depth). Real maria sit on the near side. */
    private static final float[][] MOON_CRATERS = {
            {338f, 12f, 0.200f, 0.80f}, {312f, 28f, 0.210f, 0.86f}, {352f, 33f, 0.145f, 0.62f},
            {12f, 22f, 0.130f, 0.58f}, {30f, 8f, 0.150f, 0.70f}, {58f, -12f, 0.135f, 0.66f},
            {148f, 45f, 0.115f, 0.55f}, {206f, 36f, 0.105f, 0.52f}, {264f, -18f, 0.100f, 0.48f},
            {96f, -38f, 0.090f, 0.44f}, {176f, -24f, 0.086f, 0.42f}, {232f, 12f, 0.080f, 0.40f},
            {24f, 52f, 0.070f, 0.38f}, {128f, 8f, 0.066f, 0.36f}, {284f, 52f, 0.060f, 0.34f},
            {66f, -52f, 0.058f, 0.32f}, {196f, -52f, 0.054f, 0.30f}, {248f, -40f, 0.048f, 0.28f}
    };

    private static NativeImage generateMoonHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            float lat = (v - 0.5f) * Mth.PI;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float maria = sphereFbm(u, v, 2.0f, 4, 3917L);
                float highlands = sphereFbm(u, v, 6.8f, 4, 8111L);
                float rays = sphereFbm(u, v, 11.5f, 3, 1933L);
                float basin = smoothstep(0.32f, 0.68f, maria);
                float mix = Mth.clamp(basin * 0.66f + highlands * 0.24f + rays * 0.10f, 0.0f, 1.0f);
                float base = Mth.lerp(mix, 76, 208);

                // Walk the anchored craters in 3D so they keep a round footprint across the whole sphere.
                float lon = u * Mth.TWO_PI;
                float px = Mth.cos(lat) * Mth.cos(lon);
                float py = Mth.sin(lat);
                float pz = Mth.cos(lat) * Mth.sin(lon);
                float shade = 1.0f;
                for (float[] c : MOON_CRATERS) {
                    float cLon = (float) Math.toRadians(c[0]);
                    float cLat = (float) Math.toRadians(c[1]);
                    float cx = Mth.cos(cLat) * Mth.cos(cLon);
                    float cy = Mth.sin(cLat);
                    float cz = Mth.cos(cLat) * Mth.sin(cLon);
                    float dx = px - cx;
                    float dy = py - cy;
                    float dz = pz - cz;
                    float dist = Mth.sqrt(dx * dx + dy * dy + dz * dz);
                    float r = c[2];
                    if (dist < r * 1.22f) {
                        if (dist < r * 0.86f) {
                            // Flat dark floor (shield basin), slightly brighter toward the centre.
                            float floorM = smoothstep(r * 0.86f, r * 0.10f, dist);
                            shade *= Mth.lerp(0.80f, 1.0f, floorM);
                        } else if (dist < r) {
                            // Raised bright rim ring.
                            float rimM = 1.0f - Math.abs((dist - r * 0.93f) / (r * 0.07f));
                            shade *= 1.0f + Mth.clamp(rimM, 0.0f, 1.0f) * (0.30f + c[3] * 0.22f);
                        } else {
                            // Faint ejecta halo bleeding outward.
                            float halo = smoothstep(r * 1.22f, r, dist);
                            shade *= 1.0f + halo * 0.11f;
                        }
                    }
                }
                int r = Mth.clamp(Math.round(base * shade), 0, 255);
                int g = Mth.clamp(Math.round(base * shade * 1.012f), 0, 255);
                int b = Mth.clamp(Math.round(base * shade * 1.045f), 0, 255);
                img.setPixel(x, y, ARGB.color(255, r, g, b));
            }
        }
        return img;
    }

    private static NativeImage generateEarthHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            float equatorDist = Math.abs(v - 0.5f) * 2.0f;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float cont = sphereFbm(u, v, 2.15f, 4, 5231L);
                // Domain warp carves bays, peninsulas and archipelagos instead of blobby noise continents.
                float warpU = u + (sphereFbm(u, v, 1.35f, 3, 6119L) - 0.5f) * 0.075f;
                float warpV = v + (sphereFbm(u, v, 1.35f, 3, 2237L) - 0.5f) * 0.055f;
                float contW = sphereFbm(warpU, warpV, 2.15f, 4, 5231L);
                cont = contW * 0.70f + cont * 0.30f;
                float ridge = sphereFbm(u, v, 6.2f, 4, 9941L);
                float ridgeSharp = 1.0f - Math.abs(sphereFbm(u, v, 3.1f, 3, 7717L) * 2.0f - 1.0f);
                float aridity = sphereFbm(u, v, 3.4f, 3, 4493L);
                float polarEdge = Math.abs(v - 0.5f) + (ridge - 0.5f) * 0.042f;
                float polar = smoothstep(0.402f, 0.462f, polarEdge);

                int r, g, b;
                if (cont < 0.512f) {
                    float shelf = smoothstep(0.42f, 0.512f, cont);
                    float coral = smoothstep(0.485f, 0.512f, cont);
                    float abyss = smoothstep(0.22f, 0.42f, cont);
                    r = Mth.lerpInt(coral, Mth.lerpInt(shelf, Mth.lerpInt(abyss, 6, 13), 24), 48);
                    g = Mth.lerpInt(coral, Mth.lerpInt(shelf, Mth.lerpInt(abyss, 26, 64), 144), 186);
                    b = Mth.lerpInt(coral, Mth.lerpInt(shelf, Mth.lerpInt(abyss, 86, 150), 212), 226);
                } else {
                    float elev = smoothstep(0.512f, 0.78f, cont * 0.74f + ridgeSharp * 0.18f + ridge * 0.08f);
                    float desertMask = smoothstep(0.48f, 0.72f, aridity) * smoothstep(0.60f, 0.14f, Math.abs(equatorDist - 0.26f));
                    // Latitude climate bands: tropical greens at the equator, boreal taiga, then tundra.
                    float boreal = smoothstep(0.42f, 0.80f, equatorDist + (ridge - 0.5f) * 0.10f);
                    int landR = Mth.lerpInt(boreal, Mth.lerpInt(elev, 34, 96), 86);
                    int landG = Mth.lerpInt(boreal, Mth.lerpInt(elev, 122, 132), 106);
                    int landB = Mth.lerpInt(boreal, Mth.lerpInt(elev, 42, 64), 72);
                    landR = Mth.lerpInt(desertMask, landR, 192);
                    landG = Mth.lerpInt(desertMask, landG, 166);
                    landB = Mth.lerpInt(desertMask, landB, 102);

                    float snowPeak = smoothstep(0.66f, 0.86f, elev + (1.0f - Math.abs(equatorDist - 0.8f)) * 0.12f + boreal * 0.10f);
                    r = Mth.lerpInt(snowPeak, landR, 232);
                    g = Mth.lerpInt(snowPeak, landG, 240);
                    b = Mth.lerpInt(snowPeak, landB, 250);
                }
                if (polar > 0.02f) {
                    r = Mth.lerpInt(polar, r, 238);
                    g = Mth.lerpInt(polar, g, 247);
                    b = Mth.lerpInt(polar, b, 255);
                }
                img.setPixel(x, y, ARGB.color(255, r, g, b));
            }
        }
        return img;
    }

    /** Three anchored cyclones: (lonDeg, latDeg, radiusRad, spinDirection). Real storms spiral around a calm eye. */
    private static final float[][] EARTH_STORMS = {
            {292f, 26f, 0.115f, 1.0f},   // Pacific typhoon belt
            {318f, -18f, 0.115f, -1.0f}, // South Pacific cyclone
            {206f, 8f, 0.115f, 1.0f}     // Western Pacific / Asian monsoon swirl
    };

    private static NativeImage generateEarthCloudsHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            float lat = (v - 0.5f) * Mth.PI;
            float equatorDist = Math.abs(v - 0.5f) * 2.0f;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float swirl = sphereFbm(u, v, 2.6f, 4, 7001L);
                float wisp = sphereFbm(u + (swirl - 0.5f) * 0.08f, v, 5.4f, 4, 8329L);
                float base = smoothstep(0.47f, 0.76f, swirl * 0.58f + wisp * 0.42f);
                // Trade-wind convergence band: denser cloud streets either side of the equator.
                float itcz = smoothstep(0.30f, 0.03f, equatorDist) * 0.24f;
                base = Mth.clamp(base + itcz, 0.0f, 1.0f);

                float lon = u * Mth.TWO_PI;
                float px = Mth.cos(lat) * Mth.cos(lon);
                float py = Mth.sin(lat);
                float pz = Mth.cos(lat) * Mth.sin(lon);
                float spiralBoost = 0.0f;
                for (float[] s : EARTH_STORMS) {
                    float sLon = (float) Math.toRadians(s[0]);
                    float sLat = (float) Math.toRadians(s[1]);
                    float cx = Mth.cos(sLat) * Mth.cos(sLon);
                    float cy = Mth.sin(sLat);
                    float cz = Mth.cos(sLat) * Mth.sin(sLon);
                    float dx = px - cx;
                    float dy = py - cy;
                    float dz = pz - cz;
                    float dist = Mth.sqrt(dx * dx + dy * dy + dz * dz);
                    if (dist < s[2]) {
                        float q = dist / s[2];
                        float armAngle = (float) Math.atan2(dz, dx) * s[3] + q * 9.0f;
                        float arm = 0.5f + 0.5f * Mth.sin(armAngle);
                        float eye = smoothstep(0.10f, 0.26f, q);
                        float fade = 1.0f - smoothstep(0.62f, 1.0f, q);
                        spiralBoost += (0.34f + 0.50f * arm) * eye * fade;
                    }
                }
                float alphaF = Mth.clamp(base + spiralBoost, 0.0f, 1.0f) * 0.90f;
                int a = Mth.clamp(Math.round(alphaF * 255.0f), 0, 255);
                img.setPixel(x, y, ARGB.color(a, 246, 250, 255));
            }
        }
        return img;
    }

    private static NativeImage generateMercuryHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float crust = sphereFbm(u, v, 3.6f, 4, 1181L);
                float craters = sphereFbm(u, v, 9.2f, 3, 4099L);
                float mix = Mth.clamp(crust * 0.65f + craters * 0.35f, 0.0f, 1.0f);
                int r = Mth.lerpInt(mix, 88, 178);
                int g = Mth.lerpInt(mix, 82, 168);
                int b = Mth.lerpInt(mix, 76, 156);
                img.setPixel(x, y, ARGB.color(255, r, g, b));
            }
        }
        return img;
    }

    private static NativeImage generateJupiterHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float turb = sphereFbm(u, v, 3.2f, 4, 6521L);
                float bandV = v + (turb - 0.5f) * 0.055f;
                float belts = 0.5f + 0.5f * Mth.sin(bandV * Mth.PI * 16.0f);
                float fine = 0.5f + 0.5f * Mth.cos(bandV * Mth.PI * 34.0f + turb * 3.0f);
                float mix = Mth.clamp(belts * 0.68f + fine * 0.20f + turb * 0.12f, 0.0f, 1.0f);

                int r = Mth.lerpInt(mix, 168, 240);
                int g = Mth.lerpInt(mix, 102, 214);
                int b = Mth.lerpInt(mix, 64, 172);

                // Great Red Storm vortex in southern belt with spiral eyewall contrast
                float dx = u - 0.36f;
                if (dx > 0.5f) dx -= 1.0f;
                if (dx < -0.5f) dx += 1.0f;
                float dy = (v - 0.61f) * 2.1f;
                float stormR = Mth.sqrt(dx * dx + dy * dy);
                if (stormR < 0.082f) {
                    float stormAng = (float) Math.atan2(dy, dx);
                    float spiral = 0.5f + 0.5f * Mth.sin(stormAng * 2.0f - stormR * 68.0f);
                    float s = (1.0f - smoothstep(0.014f, 0.082f, stormR)) * (0.78f + 0.22f * spiral);
                    r = Mth.lerpInt(s, r, 218);
                    g = Mth.lerpInt(s, g, 78);
                    b = Mth.lerpInt(s, b, 46);
                }
                img.setPixel(x, y, ARGB.color(255, r, g, b));
            }
        }
        return img;
    }

    private static NativeImage generateSaturnHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float swirl = sphereFbm(u, v, 2.4f, 3, 7331L);
                float band = 0.5f + 0.5f * Mth.sin((v + (swirl - 0.5f) * 0.025f) * Mth.PI * 14.0f);
                float mix = Mth.clamp(band * 0.62f + swirl * 0.38f, 0.0f, 1.0f);
                int r = Mth.lerpInt(mix, 198, 244);
                int g = Mth.lerpInt(mix, 168, 224);
                int b = Mth.lerpInt(mix, 118, 172);

                // North-polar hexagon: a cool slate hood that holds even when the bands drift.
                float hexHood = smoothstep(0.088f, 0.155f, Math.abs(v - 0.5f) - 0.12f) * (1.0f - smoothstep(0.42f, 0.50f, Math.abs(v - 0.5f)));
                if (v < 0.5f && hexHood > 0.02f) {
                    float edge = 0.5f + 0.5f * Mth.cos(6.0f * (float) Math.atan2(
                            (v - 0.30f), (u - 0.5f) * 1.4f));
                    float hexMask = hexHood * (0.62f + 0.38f * edge);
                    r = Mth.lerpInt(hexMask * 0.42f, r, 148);
                    g = Mth.lerpInt(hexMask * 0.42f, g, 156);
                    b = Mth.lerpInt(hexMask * 0.42f, b, 168);
                }
                img.setPixel(x, y, ARGB.color(255, r, g, b));
            }
        }
        return img;
    }

    private static NativeImage generateSaturnRingsHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int x = 0; x < w; x++) {
            float t = (x + 0.5f) / w; // 0 = inner, 1 = outer
            float fineRings = 0.68f + 0.32f * Mth.sin(t * 105.0f) * Mth.cos(t * 41.0f);
            float cassiniMask = smoothstep(0.602f, 0.622f, t) * (1.0f - smoothstep(0.672f, 0.692f, t));
            float enckeMask = smoothstep(0.865f, 0.876f, t) * (1.0f - smoothstep(0.888f, 0.898f, t));
            float cassiniGap = 1.0f - 0.92f * cassiniMask;
            float enckeGap = 1.0f - 0.80f * enckeMask;
            float cRingTranslucency = Mth.lerp(smoothstep(0.14f, 0.28f, t), 0.42f, 1.0f);
            float innerFade = smoothstep(0.02f, 0.14f, t);
            float outerFade = 1.0f - smoothstep(0.86f, 0.99f, t);
            float density = innerFade * outerFade * cRingTranslucency * cassiniGap * enckeGap * (0.58f + 0.42f * fineRings);
            int r = Mth.lerpInt(t, 232, 206);
            int g = Mth.lerpInt(t, 214, 186);
            int b = Mth.lerpInt(t, 180, 156);
            int a = Mth.clamp(Math.round(density * 228.0f), 0, 255);
            int argb = ARGB.color(a, r, g, b);
            for (int y = 0; y < h; y++) {
                img.setPixel(x, y, argb);
            }
        }
        return img;
    }

    private static NativeImage generateUranusHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float haze = sphereFbm(u, v, 2.0f, 3, 8191L);
                float band = 0.5f + 0.5f * Mth.sin(v * Mth.PI * 8.0f);
                float mix = Mth.clamp(haze * 0.55f + band * 0.45f, 0.0f, 1.0f);
                int r = Mth.lerpInt(mix, 118, 174);
                int g = Mth.lerpInt(mix, 204, 238);
                int b = Mth.lerpInt(mix, 218, 246);
                img.setPixel(x, y, ARGB.color(255, r, g, b));
            }
        }
        return img;
    }

    private static NativeImage generateUranusRingsHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int x = 0; x < w; x++) {
            float t = (x + 0.5f) / w;
            float ringPeak = (t > 0.25f && t < 0.34f ? 0.45f : 0.0f)
                    + (t > 0.55f && t < 0.72f ? 0.65f : 0.0f);
            int a = Mth.clamp(Math.round(ringPeak * 120.0f), 0, 255);
            int argb = ARGB.color(a, 186, 228, 242);
            for (int y = 0; y < h; y++) {
                img.setPixel(x, y, argb);
            }
        }
        return img;
    }

    private static NativeImage generateNeptuneHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float storm = sphereFbm(u, v, 3.0f, 4, 9521L);
                float band = 0.5f + 0.5f * Mth.sin((v + (storm - 0.5f) * 0.04f) * Mth.PI * 10.0f);
                float mix = Mth.clamp(storm * 0.55f + band * 0.45f, 0.0f, 1.0f);
                int r = Mth.lerpInt(mix, 32, 86);
                int g = Mth.lerpInt(mix, 72, 146);
                int b = Mth.lerpInt(mix, 188, 248);
                img.setPixel(x, y, ARGB.color(255, r, g, b));
            }
        }
        return img;
    }

    /**
     * Scientific Planet Nine (super-Earth / sub-Neptune cryogenic methane-ice & zonal cloud bands)
     * fused with Secret Fire's frozen Ölü Toprak basalt rift plates and glowing caldera core scar.
     */
    private static NativeImage generateNinthPlanetHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            float lat = Math.abs(v - 0.5f) * 2.0f; // 0 = equator, 1 = polar ice cap
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float crust = sphereFbm(u, v, 3.4f, 4, 4127L);
                float plate = sphereFbm(u, v, 7.6f, 3, 9203L);
                float bands = 0.5f + 0.5f * Mth.sin((v * 14.0f + (crust - 0.5f) * 1.15f) * Mth.PI);
                float faultLine = Math.abs(sphereFbm(u, v, 4.6f, 4, 5581L) - 0.5f);

                // Localized ancient geothermal fracture caldera (Ana Ocak scar)
                float du = u - 0.56f;
                if (du > 0.5f) du -= 1.0f;
                if (du < -0.5f) du += 1.0f;
                float dv = (v - 0.48f) * 1.85f;
                float woundDist = Mth.sqrt(du * du + dv * dv);
                float woundMask = 1.0f - smoothstep(0.06f, 0.25f, woundDist);

                // Cold methane-indigo bands + glacial blue-cyan ice sheets + dark basalt plates
                float iceSheet = smoothstep(0.38f, 0.85f, crust * 0.55f + bands * 0.30f + lat * 0.38f);
                int r = Mth.lerpInt(iceSheet, 22, 74);
                int g = Mth.lerpInt(iceSheet, 34, 118);
                int b = Mth.lerpInt(iceSheet, 64, 178);

                // Fractured nitrogen-methane glacial plates: bright plate tops, dark hairline cracks between them.
                float plateSeam = Math.abs(sphereFbm(u, v, 9.4f, 3, 8819L) - 0.5f);
                float plateCrack = 1.0f - smoothstep(0.006f, 0.020f, plateSeam);
                float plateTop = smoothstep(0.46f, 0.72f, plate) * (1.0f - lat * 0.25f);
                r = Mth.lerpInt(plateTop * 0.34f, r, 126);
                g = Mth.lerpInt(plateTop * 0.34f, g, 178);
                b = Mth.lerpInt(plateTop * 0.34f, b, 226);
                r = Mth.lerpInt(plateCrack * 0.78f, r, 12);
                g = Mth.lerpInt(plateCrack * 0.78f, g, 18);
                b = Mth.lerpInt(plateCrack * 0.78f, b, 30);

                // Dark basaltic mountain & rift ridges cutting across the cryogenic crust
                float ridgeMask = smoothstep(0.56f, 0.88f, plate) * (1.0f - lat * 0.35f);
                r = Mth.lerpInt(ridgeMask * 0.65f, r, 16);
                g = Mth.lerpInt(ridgeMask * 0.65f, g, 20);
                b = Mth.lerpInt(ridgeMask * 0.65f, b, 34);

                // Polar cryogenic frost sheen
                float polar = smoothstep(0.68f, 0.96f, lat + (plate - 0.5f) * 0.18f);
                r = Mth.lerpInt(polar * 0.55f, r, 128);
                g = Mth.lerpInt(polar * 0.55f, g, 178);
                b = Mth.lerpInt(polar * 0.55f, b, 230);

                // Deep tectonic trench shadows
                float deepTrench = 1.0f - smoothstep(0.012f, 0.045f, faultLine);
                if (deepTrench > 0.05f) {
                    r = Mth.lerpInt(deepTrench * 0.70f, r, 10);
                    g = Mth.lerpInt(deepTrench * 0.70f, g, 14);
                    b = Mth.lerpInt(deepTrench * 0.70f, b, 24);
                }

                // Glowing geothermal fissures inside the caldera scar
                float crackGlow = (1.0f - smoothstep(0.004f, 0.022f, faultLine)) * woundMask * smoothstep(0.32f, 0.78f, plate);
                if (crackGlow > 0.03f) {
                    r = Mth.lerpInt(crackGlow, r, 232);
                    g = Mth.lerpInt(crackGlow, g, 116);
                    b = Mth.lerpInt(crackGlow, b, 32);
                }
                img.setPixel(x, y, ARGB.color(255, r, g, b));
            }
        }
        return img;
    }

    /**
     * Thin polar-swept cryogenic methane cirrus shell for Planet 9. Alpha-only coverage; the
     * cosmic_planet fragment shader supplies the cold indigo lighting, so the RGB stays neutral.
     */
    private static NativeImage generateNinthPlanetHazeHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            float lat = Math.abs(v - 0.5f) * 2.0f;
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float band = sphereFbm(u, v, 2.8f, 4, 6121L);
                float wisp = sphereFbm(u + (band - 0.5f) * 0.10f, v, 7.4f, 4, 5527L);
                // Haze pools at mid-to-high latitudes and thins out over the equatorial rift belt.
                float latitudeBias = smoothstep(0.10f, 0.62f, lat);
                float coverage = (band * 0.52f + wisp * 0.48f) * (0.42f + 0.58f * latitudeBias);
                float alphaF = smoothstep(0.50f, 0.74f, coverage) * 0.62f;
                int a = Mth.clamp(Math.round(alphaF * 255.0f), 0, 255);
                int tint = 176 + Math.round(band * 40.0f);
                img.setPixel(x, y, ARGB.color(a, tint, tint + 12, 255));
            }
        }
        return img;
    }

    /**
     * Delicate outer cryo-ice & dark silicate dust debris ring orbiting Planet 9.
     */
    private static NativeImage generateNinthPlanetBeltHd(int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        for (int x = 0; x < w; x++) {
            float t = (x + 0.5f) / w;
            float band = valueNoise2D(t * 28.0f, 3.7f, 6619L);
            float fine = valueNoise2D(t * 76.0f, 8.3f, 2909L);
            float envelope = smoothstep(0.06f, 0.20f, t) * (1.0f - smoothstep(0.84f, 0.98f, t));
            float density = Mth.clamp((band * 0.62f + fine * 0.38f - 0.36f) * 2.1f, 0.0f, 1.0f) * envelope;
            int a = Mth.clamp(Math.round(density * 145.0f), 0, 145);
            int r = Mth.lerpInt(fine, 56, 116);
            int g = Mth.lerpInt(fine, 78, 152);
            int b = Mth.lerpInt(fine, 118, 206);
            int argb = ARGB.color(a, r, g, b);
            for (int y = 0; y < h; y++) {
                img.setPixel(x, y, argb);
            }
        }
        return img;
    }
}
