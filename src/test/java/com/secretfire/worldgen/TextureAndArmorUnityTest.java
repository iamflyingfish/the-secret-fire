package com.secretfire.worldgen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Asset contract: item and armor sprites follow the hand-painted set,
 * the Ember Codex is a real 3D model again, and the worn humanoid armor textures finally agree with
 * their inventory icons: an open visor so the player's eyes stay visible, clean cuffed boots with no
 * checkerboard, and one shared palette per armor set.
 */
public final class TextureAndArmorUnityTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/secretfire");
    private static final Path TEXTURES = ASSETS.resolve("textures");
    private static final Path EQUIPMENT = TEXTURES.resolve("entity/equipment");

    private static final List<String> SPAWN_EGGS = List.of(
            "iron_sulfide_crustacean_spawn_egg",
            "seismic_hunter_spawn_egg",
            "ember_tick_spawn_egg",
            "basalt_back_spawn_egg",
            "first_watchman_spawn_egg",
            "ember_knight_spawn_egg"
    );

    private static final List<String> WORN_SHEETS = List.of(
            "humanoid/pyro_sulfide.png",
            "humanoid_leggings/pyro_sulfide.png",
            "humanoid/kinetic_thruster.png",
            "humanoid/singularity_aegis.png"
    );

    private static final List<String> ITEM_ICONS = List.of(
            "thermal_helmet", "thermal_chestplate", "thermal_leggings", "thermal_boots",
            "kinetic_boots", "singularity_aegis_chestplate"
    );

    private TextureAndArmorUnityTest() {
    }

    public static void verify() {
        verifyCodexRestored();
        verifySpawnEggs();
        verifyWornSheets();
        verifyOpenVisor();
        verifyArmorSlotLayout();
        verifyHearthFocusRemoved();
    }

    /**
     * Design simplification: the Odak Çanağı / Hearth Focus block is gone for good. Orbital travel now runs
     * through the Crater Fire, Ancient Altar and Planet 9 shelter hearths, so any leftover reference is a bug.
     */
    private static void verifyHearthFocusRemoved() {
        Path project = Path.of("src/main");
        assertTrue(!Files.exists(project.resolve("java/com/secretfire/block/HearthFocusBlock.java")),
                "HearthFocusBlock must stay deleted");
        assertTrue(!Files.exists(project.resolve("resources/data/secretfire/recipe/hearth_focus.json")),
                "hearth_focus recipe must stay deleted");
        assertTrue(!Files.exists(project.resolve("resources/assets/secretfire/items/hearth_focus.json")),
                "hearth_focus item definition must stay deleted");
        assertTrue(!Files.exists(project.resolve("resources/assets/secretfire/blockstates/hearth_focus.json")),
                "hearth_focus blockstate must stay deleted");

        for (String lang : List.of("en_us", "tr_tr")) {
            String json = read(ASSETS.resolve("lang/" + lang + ".json"));
            assertTrue(!json.contains("hearth_focus"), lang + " must not describe the removed hearth focus");
            assertTrue(!json.contains("Odak Çanağı") && !json.contains("Hearth Focus"),
                    lang + " must not mention the removed hearth focus in prose");
        }

        String blocks = read(project.resolve("java/com/secretfire/block/SecretFireBlocks.java"));
        assertTrue(!blocks.contains("HEARTH_FOCUS"), "SecretFireBlocks must not register the removed block");
    }

    private static void verifyCodexRestored() {
        Path item = ASSETS.resolve("items/ember_codex.json");
        assertTrue(Files.exists(item), "Missing ember_codex item definition");
        String json = read(item);
        assertTrue(json.contains("secretfire:item/ember_codex"),
                "Codex must render through its 3D model again (flat sprite is not allowed)");
        assertTrue(!json.contains("ember_codex_gui"),
                "Codex must no longer reference the removed flat GUI sprite");
        assertTrue(!Files.exists(TEXTURES.resolve("item/ember_codex_gui.png")),
                "Obsolete ember_codex_gui sprite must be deleted");
        assertTrue(!Files.exists(ASSETS.resolve("models/item/ember_codex_gui.json")),
                "Obsolete ember_codex_gui model must be deleted");

        String model = read(ASSETS.resolve("models/item/ember_codex.json"));
        assertTrue(model.contains("elements"), "Codex model must keep real 3D elements");
    }

    private static void verifySpawnEggs() {
        for (String egg : SPAWN_EGGS) {
            BufferedImage image = load(TEXTURES.resolve("item/" + egg + ".png"));
            assertEquals(16, image.getWidth(), egg + " width");
            assertEquals(16, image.getHeight(), egg + " height");
            assertBinaryAlpha(image, egg);
            assertTrue(opaquePixels(image) > 40, egg + " silhouette is too small for a mob-head egg");
            assertTrue(distinctColors(image) >= 6, egg + " lost its hand-painted mob-head palette");
        }
    }

    private static void verifyWornSheets() {
        for (String sheet : WORN_SHEETS) {
            BufferedImage image = load(EQUIPMENT.resolve(sheet));
            assertEquals(64, image.getWidth(), sheet + " width");
            assertEquals(32, image.getHeight(), sheet + " height");
            assertBinaryAlpha(image, sheet);
            assertTrue(image.getRGB(0, 0) == 0x00000000 || (image.getRGB(0, 0) >>> 24) == 0,
                    sheet + " must keep an empty corner instead of a filled background");
        }
    }

    private static void verifyOpenVisor() {
        BufferedImage helmet = load(EQUIPMENT.resolve("humanoid/pyro_sulfide.png"));
        for (int y = 11; y <= 13; y++) {
            for (int x = 9; x <= 14; x++) {
                assertEquals(0, helmet.getRGB(x, y) >>> 24,
                        "Thermal helmet eye window must stay open at " + x + "," + y);
            }
        }
        // Keep the outer-layer helmet face window clear around the sculpted brow and crest,
        // face window itself has to stay clear
        for (int y = 10; y <= 15; y++) {
            for (int x = 41; x <= 46; x++) {
                assertEquals(0, helmet.getRGB(x, y) >>> 24,
                        "Outer helmet face window must stay clear at " + x + "," + y);
            }
        }
        // brow guard and cheek rims must survive, otherwise the helmet stops reading as a helmet
        assertTrue((helmet.getRGB(8, 9) >>> 24) == 255 && (helmet.getRGB(15, 9) >>> 24) == 255,
                "Thermal helmet must keep opaque brow corners");
        assertTrue((helmet.getRGB(8, 12) >>> 24) == 255 && (helmet.getRGB(15, 12) >>> 24) == 255,
                "Thermal helmet must keep opaque cheek guards");
    }

    private static void verifyArmorSlotLayout() {
        for (String sheet : List.of("humanoid/pyro_sulfide.png", "humanoid/kinetic_thruster.png")) {
            BufferedImage image = load(EQUIPMENT.resolve(sheet));
            for (int y = 20; y <= 24; y++) {
                for (int x = 0; x <= 15; x++) {
                    assertEquals(0, image.getRGB(x, y) >>> 24,
                            sheet + " boot slot must not paint the bare leg at " + x + "," + y);
                }
            }
            int boots = 0;
            for (int y = 26; y <= 31; y++) {
                for (int x = 0; x <= 15; x++) {
                    if ((image.getRGB(x, y) >>> 24) == 255) {
                        boots++;
                    }
                }
            }
            assertTrue(boots >= 60, sheet + " boots silhouette is too thin (" + boots + " px)");
        }

        // helmet crown must be solid across the whole top face
        BufferedImage thermal = load(EQUIPMENT.resolve("humanoid/pyro_sulfide.png"));
        for (int y = 0; y <= 7; y++) {
            for (int x = 8; x <= 15; x++) {
                assertEquals(255, thermal.getRGB(x, y) >>> 24,
                        "Thermal helmet crown hole at " + x + "," + y);
            }
        }

        // every face of the arm wrap is textured, so no arm renders hollow from the inner or back side
        for (String sheet : List.of("humanoid/pyro_sulfide.png", "humanoid/singularity_aegis.png")) {
            BufferedImage image = load(EQUIPMENT.resolve(sheet));
            for (int y = 20; y <= 23; y++) {
                for (int x = 40; x <= 55; x++) {
                    assertEquals(255, image.getRGB(x, y) >>> 24,
                            sheet + " arm pauldron gap at " + x + "," + y);
                }
            }
        }

        // the hand-layer underside (x=48..51, y=16..19) must stay empty: painting it shows a
        // floating plate under the player's hands in third person
        for (String sheet : List.of("humanoid/pyro_sulfide.png", "humanoid/singularity_aegis.png")) {
            BufferedImage image = load(EQUIPMENT.resolve(sheet));
            for (int y = 16; y <= 19; y++) {
                for (int x = 48; x <= 51; x++) {
                    assertEquals(0, image.getRGB(x, y) >>> 24,
                            sheet + " must leave the under-hand face empty at " + x + "," + y);
                }
            }
        }

        BufferedImage leggings = load(EQUIPMENT.resolve("humanoid_leggings/pyro_sulfide.png"));
        for (int y = 0; y <= 15; y++) {
            for (int x = 0; x <= 63; x++) {
                assertEquals(0, leggings.getRGB(x, y) >>> 24,
                        "Leggings sheet must leave the helmet region empty at " + x + "," + y);
            }
        }
        for (int y = 0; y <= 15; y++) {
            for (int x = 0; x <= 63; x++) {
                assertEquals(0, leggings.getRGB(x, y) >>> 24,
                        "Leggings sheet must not paint shoulders at " + x + "," + y);
            }
        }
    }

    private static void assertBinaryAlpha(BufferedImage image, String label) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int argb = image.getRGB(x, y);
                int alpha = argb >>> 24;
                if (alpha != 0 && alpha != 255) {
                    throw new AssertionError("Verification failed: " + label + " has semi-transparent pixel at "
                            + x + "," + y);
                }
                if (alpha == 255 && (argb & 0xFFFFFF) == 0) {
                    throw new AssertionError("Verification failed: " + label + " uses pure black at " + x + "," + y);
                }
            }
        }
    }

    private static int opaquePixels(BufferedImage image) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) >>> 24) == 255) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int distinctColors(BufferedImage image) {
        java.util.Set<Integer> colors = new java.util.HashSet<>();
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int argb = image.getRGB(x, y);
                if ((argb >>> 24) == 255) {
                    colors.add(argb & 0xFFFFFF);
                }
            }
        }
        return colors.size();
    }

    private static BufferedImage load(Path path) {
        assertTrue(Files.exists(path), "Missing texture " + path);
        try {
            BufferedImage image = ImageIO.read(path.toFile());
            assertTrue(image != null, "Unreadable PNG " + path);
            return image;
        } catch (IOException e) {
            throw new AssertionError("Verification failed reading " + path + ": " + e.getMessage());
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
