package com.secretfire.worldgen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Visual and shader contract: every shipped block/item texture is strictly binary-alpha pixel art,
 * the upgraded shaders are well formed, and no HUD text is fractionally downscaled.
 */
public final class VisualAndShaderTest {
    private static final Path TEXTURES = Path.of("src/main/resources/assets/secretfire/textures");
    private static final Path SHADERS = Path.of("src/main/resources/assets/secretfire/shaders/core");
    private static final String[] UPGRADED_SHADERS = {
            "secret_flame.fsh",
            "ember_shield.fsh",
            "boss_weapon_trail.fsh",
            "boss_hearth_tether.fsh",
            "boss_ash_dissolve.fsh"
    };

    private VisualAndShaderTest() {
    }

    public static void verify() {
        verifyBinaryAlphaTextures();
        verifyShaderFiles();
        verifyNoFractionalHudScaling();
    }

    private static void verifyBinaryAlphaTextures() {
        List<String> bad = new ArrayList<>();
        for (String folder : new String[]{"block", "item"}) {
            Path dir = TEXTURES.resolve(folder);
            if (!Files.isDirectory(dir)) {
                throw new AssertionError("Verification failed: missing texture folder " + dir);
            }
            try (Stream<Path> files = Files.list(dir)) {
                for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".png"))::iterator) {
                    BufferedImage image = ImageIO.read(file.toFile());
                    if (image == null) {
                        bad.add(file.getFileName() + " (unreadable)");
                        continue;
                    }
                    int semi = 0;
                    for (int y = 0; y < image.getHeight(); y++) {
                        for (int x = 0; x < image.getWidth(); x++) {
                            int alpha = (image.getRGB(x, y) >>> 24) & 0xFF;
                            if (alpha > 0 && alpha < 255) {
                                semi++;
                            }
                        }
                    }
                    if (semi > 0) {
                        bad.add(folder + "/" + file.getFileName() + " (" + semi + " semi pixels)");
                    }
                }
            } catch (IOException e) {
                throw new AssertionError("Verification failed reading textures: " + e.getMessage());
            }
        }
        if (!bad.isEmpty()) {
            throw new AssertionError("Verification failed: textures with semi-transparent pixels: " + bad);
        }
    }

    private static void verifyShaderFiles() {
        for (String name : UPGRADED_SHADERS) {
            Path file = SHADERS.resolve(name);
            assertTrue(Files.exists(file), "Missing upgraded shader " + name);
            String source = read(file);
            assertTrue(source.contains("#version 330"), name + " must declare #version 330");
            int open = 0;
            for (char c : source.toCharArray()) {
                if (c == '{') {
                    open++;
                } else if (c == '}') {
                    open--;
                    assertTrue(open >= 0, name + " has unbalanced braces");
                }
            }
            assertEquals(0, open, name + " brace balance");
            assertTrue(source.contains("void main()"), name + " must keep a main entry point");
        }

        assertTrue(read(SHADERS.resolve("secret_flame.fsh")).contains("emberMote"),
                "secret_flame.fsh must carry the rising ember motes upgrade");
        assertTrue(read(SHADERS.resolve("ember_shield.fsh")).contains("diamondRim"),
                "ember_shield.fsh must carry the diamond rim upgrade");
        assertTrue(read(SHADERS.resolve("boss_weapon_trail.fsh")).contains("leadingEdge"),
                "boss_weapon_trail.fsh must carry the leading edge upgrade");
        assertTrue(read(SHADERS.resolve("boss_hearth_tether.fsh")).contains("linkGlint"),
                "boss_hearth_tether.fsh must carry the link glint upgrade");
        String dissolve = read(SHADERS.resolve("boss_ash_dissolve.fsh"));
        assertTrue(dissolve.contains("cut = progress * (1.0 + edge) - edge"),
                "boss_ash_dissolve.fsh must use the edge-band dissolve threshold");
    }

    private static void verifyNoFractionalHudScaling() {
        String source = read(Path.of("src/main/java/com/secretfire/client/CosmicHudOverlay.java"));
        assertTrue(!source.contains("scale(0.68f"), "CosmicHudOverlay must not downscale text to 0.68x");
        assertTrue(!source.contains("scale(0.70f"), "CosmicHudOverlay must not downscale text to 0.70x");

        String deadEarth = read(Path.of("src/main/java/com/secretfire/client/DeadEarthHudOverlay.java"));
        assertTrue(deadEarth.contains("warmthReliefAlpha"), "DeadEarthHudOverlay must ship the warmth relief cue");
        assertTrue(deadEarth.contains("enableCinematicScreenFlashes"),
                "Warmth relief must respect the screen flash setting");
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
