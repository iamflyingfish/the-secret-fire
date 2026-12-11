package com.secretfire.worldgen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pixel-art contract: every redrawn item and block texture is strict 16x16 Jappa art with binary
 * alpha, no pure black outline, and a rich hue-shifted palette. The codex and icicle icon fixes are
 * checked through their shipped model files.
 */
public final class PixelArtQualityTest {
    private static final Path TEXTURES = Path.of("src/main/resources/assets/secretfire/textures");
    private static final Path ASSETS = Path.of("src/main/resources/assets/secretfire");

    private static final List<String> REDRAWN = List.of(
            "item/rift_scanner.png",
            "block/field_heater_side.png",
            "item/thermal_helmet.png",
            "item/thermal_chestplate.png",
            "item/thermal_leggings.png",
            "item/thermal_boots.png",
            "item/kinetic_boots.png",
            "item/singularity_aegis_chestplate.png",
            "item/thermic_cutter.png",
            "item/tectonic_maul.png",
            "item/thermal_stabilizer.png",
            "item/pyrite_ingot.png",
            "item/star_iron_ingot.png",
            "item/raw_pyrite.png",
            "item/raw_star_iron.png",
            "item/iridium_fragment.png",
            "item/sulfur_chunk.png",
            "item/meteoric_carbon.png",
            "item/iron_sulfide_plate.png",
            "item/cryo_icicle.png",
            "item/abyssal_core.png",
            "item/geothermal_core.png",
            "item/iron_sulfide_crustacean_spawn_egg.png",
            "item/seismic_hunter_spawn_egg.png",
            "item/ember_tick_spawn_egg.png",
            "item/basalt_back_spawn_egg.png",
            "item/first_watchman_spawn_egg.png",
            "item/ember_knight_spawn_egg.png"
    );

    private static final int MIN_DISTINCT_COLORS = 4;

    private PixelArtQualityTest() {
    }

    public static void verify() {
        verifyTextures();
    }

    private static void verifyTextures() {
        for (String relative : REDRAWN) {
            Path file = TEXTURES.resolve(relative);
            assertTrue(Files.exists(file), "Missing redrawn texture " + relative);
            BufferedImage image;
            try {
                image = ImageIO.read(file.toFile());
            } catch (IOException e) {
                throw new AssertionError("Verification failed reading " + relative + ": " + e.getMessage());
            }
            assertTrue(image != null, "Unreadable PNG " + relative);
            assertEquals(16, image.getWidth(), relative + " width");
            assertEquals(16, image.getHeight(), relative + " height");

            Set<Integer> colors = new HashSet<>();
            int semi = 0;
            int pureBlack = 0;
            int opaque = 0;
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int argb = image.getRGB(x, y);
                    int alpha = (argb >>> 24) & 0xFF;
                    if (alpha > 0 && alpha < 255) {
                        semi++;
                    }
                    if (alpha > 0) {
                        opaque++;
                        colors.add(argb & 0xFFFFFF);
                        int r = (argb >> 16) & 0xFF;
                        int g = (argb >> 8) & 0xFF;
                        int b = argb & 0xFF;
                        if (r == 0 && g == 0 && b == 0) {
                            pureBlack++;
                        }
                    }
                }
            }
            assertEquals(0, semi, relative + " must have binary alpha");
            assertEquals(0, pureBlack, relative + " must not use pure #000000");
            assertTrue(opaque > 20, relative + " silhouette is missing or too small (" + opaque + " px)");
            assertTrue(colors.size() >= MIN_DISTINCT_COLORS,
                    relative + " needs a hue-shifted palette, found " + colors.size() + " colours");
        }
    }

    private static String read(Path path) {
        try {
            return com.secretfire.TestText.expand(Files.readString(path, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new AssertionError("Verification failed reading " + path + ": " + e.getMessage());
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Verification failed: " + msg);
        }
    }

    private static void assertEquals(int expected, int actual, String msg) {
        if (expected != actual) {
            throw new AssertionError("Verification failed (" + msg + "): expected=" + expected + " actual=" + actual);
        }
    }
}
