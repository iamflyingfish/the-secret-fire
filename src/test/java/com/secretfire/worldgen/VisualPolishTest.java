package com.secretfire.worldgen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Visual polish contract: the worn armor finally reads as forged plate with a protruding helmet brow,
 * the field heater and the ancient altar are real 3D multi-element models with animated ember
 * textures, the ember compass is a complete 32 frame pocket instrument, and the creative tabs sit on
 * clean 9 slot rows.
 */
public final class VisualPolishTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/secretfire");
    private static final Path BLOCK_TEX = ASSETS.resolve("textures/block");
    private static final Path ITEM_TEX = ASSETS.resolve("textures/item");
    private static final Path EQUIPMENT = ASSETS.resolve("textures/entity/equipment");
    private static final Path BLOCK_MODELS = ASSETS.resolve("models/block");

    private static final List<String> HEATER_AND_ALTAR_MODELS = List.of(
            "field_heater.json",
            "field_heater_lit.json",
            "ancient_altar.json",
            "ancient_altar_lit.json"
    );

    private static final List<String> ANIMATED_STRIPS = List.of(
            "field_heater_core_lit.png",
            "ancient_altar_side_lit.png",
            "ancient_altar_top_lit.png"
    );

    private VisualPolishTest() {
    }

    public static void verify() {
        verifyForgedHelmet();
        verifyThreeDimensionalBlocks();
        verifyAnimatedEmbers();
        verifyCompassArray();
        verifyCreativeTabLayout();
    }

    private static void verifyForgedHelmet() {
        BufferedImage helmet = load(EQUIPMENT.resolve("humanoid/pyro_sulfide.png"));
        int brow = 0;
        for (int y = 8; y <= 9; y++) {
            for (int x = 40; x <= 47; x++) {
                if ((helmet.getRGB(x, y) >>> 24) == 255) {
                    brow++;
                }
            }
        }
        assertTrue(brow >= 12, "Thermal helmet needs a protruding 3D brow on the outer layer, found " + brow);

        for (int y = 10; y <= 15; y++) {
            for (int x = 41; x <= 46; x++) {
                assertEquals(0, helmet.getRGB(x, y) >>> 24,
                        "Outer helmet face window must stay clear at " + x + "," + y);
            }
        }
        for (int y = 11; y <= 13; y++) {
            for (int x = 9; x <= 14; x++) {
                assertEquals(0, helmet.getRGB(x, y) >>> 24,
                        "Inner helmet eye window must stay clear at " + x + "," + y);
            }
        }

        for (int y = 16; y <= 19; y++) {
            for (int x = 44; x <= 47; x++) {
                assertEquals(255, helmet.getRGB(x, y) >>> 24,
                        "Shoulder cap must stay armored at " + x + "," + y);
            }
            for (int x = 48; x <= 51; x++) {
                assertEquals(0, helmet.getRGB(x, y) >>> 24,
                        "Under-hand face must stay empty at " + x + "," + y);
            }
        }

        BufferedImage aegis = load(EQUIPMENT.resolve("humanoid/singularity_aegis.png"));
        for (int y = 16; y <= 19; y++) {
            for (int x = 48; x <= 51; x++) {
                assertEquals(0, aegis.getRGB(x, y) >>> 24,
                        "Aegis under-hand face must stay empty at " + x + "," + y);
            }
        }
    }

    private static void verifyThreeDimensionalBlocks() {
        for (String model : HEATER_AND_ALTAR_MODELS) {
            String json = read(BLOCK_MODELS.resolve(model));
            assertTrue(json.contains("\"elements\""), model + " must ship real 3D elements");
            assertTrue(json.contains("\"minecraft:block/block\""),
                    model + " must inherit the standard block display transforms");
            assertTrue(!json.contains("cube_bottom_top"), model + " must not fall back to a flat cube");
        }

        String heater = read(BLOCK_MODELS.resolve("field_heater_lit.json"));
        assertTrue(heater.contains("\"shade\": false"), "Lit firebox must render unshaded so the fire glows");
        assertTrue(heater.contains("field_heater_core_lit"), "Lit heater must use the animated core strip");
        assertTrue(heater.split("\"name\": \"grate_", -1).length - 1 >= 12,
                "Field heater needs 3D grate bars on all four faces");

        String altarLit = read(BLOCK_MODELS.resolve("ancient_altar_lit.json"));
        assertTrue(altarLit.contains("ancient_altar_side_lit") && altarLit.contains("ancient_altar_top_lit"),
                "Awakened altar must use its animated rune textures");
        assertTrue(altarLit.contains("\"basin_floor\""), "Altar must keep the recessed sacred basin");
    }

    private static void verifyAnimatedEmbers() {
        for (String strip : ANIMATED_STRIPS) {
            BufferedImage image = load(BLOCK_TEX.resolve(strip));
            assertEquals(16, image.getWidth(), strip + " width");
            assertEquals(64, image.getHeight(), strip + " height (4 animation frames)");
            assertBinaryAlpha(image, strip);
            assertTrue(Files.exists(BLOCK_TEX.resolve(strip + ".mcmeta")), "Missing animation metadata for " + strip);
            String meta = read(BLOCK_TEX.resolve(strip + ".mcmeta"));
            assertTrue(meta.contains("\"animation\""), strip + " metadata must declare an animation");
        }
    }

    private static void verifyCompassArray() {
        String base = read(ASSETS.resolve("models/item/ember_compass_base.json"));
        assertTrue(base.contains("firstperson_righthand"), "Compass base needs a first person display transform");
        assertTrue(base.contains("\"scale\""), "Compass base needs a handheld scale");

        for (String model : List.of("ember_compass.json", "ember_compass_00.json", "ember_compass_16.json",
                "ember_compass_31.json")) {
            String json = read(ASSETS.resolve("models/item/" + model));
            assertTrue(json.contains("secretfire:item/ember_compass_base"),
                    model + " must inherit the handheld compass base");
        }

        for (int i = 0; i < 32; i++) {
            String name = String.format("ember_compass_%02d.png", i);
            BufferedImage image = load(ITEM_TEX.resolve(name));
            assertEquals(16, image.getWidth(), name + " width");
            assertEquals(16, image.getHeight(), name + " height");
            assertBinaryAlpha(image, name);
            assertTrue(distinctColors(image) >= 6, name + " lost its brass housing palette");
        }
        assertBinaryAlpha(load(ITEM_TEX.resolve("ember_compass_base.png")), "ember_compass_base.png");
    }

    private static void verifyCreativeTabLayout() {
        String items = read(Path.of("src/main/java/com/secretfire/item/SecretFireItems.java"));
        int creativeStart = items.indexOf("SECRET_FIRE_EQUIPMENT_TAB");
        assertTrue(creativeStart > 0, "Equipment tab must exist");
        int creativeEnd = items.indexOf("private static final class DescribedItem");
        assertTrue(creativeEnd > creativeStart, "Creative tab block must be delimited");
        // only the two Secret Fire tabs count; the COMBAT tab injection is a separate, intended hook
        String tabs = items.substring(creativeStart, creativeEnd);

        int pressureCrystal = count(tabs, "output.accept(PRESSURE_CRYSTAL)");
        assertEquals(1, pressureCrystal, "Pressure crystal must appear exactly once inside our own tabs");

        List<String> armor = List.of("THERMAL_HELMET", "THERMAL_CHESTPLATE", "THERMAL_LEGGINGS",
                "THERMAL_BOOTS", "KINETIC_BOOTS", "SINGULARITY_AEGIS_CHESTPLATE");
        int cursor = -1;
        for (String piece : armor) {
            int at = tabs.indexOf("output.accept(" + piece + ")");
            assertTrue(at > cursor, "Armor set must stay contiguous, " + piece + " is out of order");
            cursor = at;
        }

        assertEquals(63, count(tabs, "output.accept("),
                "Secret Fire tabs must hold 63 items (18 equipment + 45 world, 2 and 5 full 9-slot rows)");
    }

    private static int count(String haystack, String needle) {
        int total = 0;
        int from = 0;
        while (true) {
            int at = haystack.indexOf(needle, from);
            if (at < 0) {
                return total;
            }
            total++;
            from = at + needle.length();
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
