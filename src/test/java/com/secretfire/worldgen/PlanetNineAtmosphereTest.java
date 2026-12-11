package com.secretfire.worldgen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Planet Nine atmosphere and terrain contract. The ninth planet used to be one uniform basalt sheet behind a five block fog
 * wall whose sky veil swallowed every star. This suite keeps the biome-routed geology, the breathable
 * atmosphere, the readable zenith and the per-biome identity from silently regressing.
 */
public final class PlanetNineAtmosphereTest {
    private static final Path BIOMES = Path.of("src/main/resources/data/secretfire/worldgen/biome");
    private static final Path FEATURE =
            Path.of("src/main/java/com/secretfire/worldgen/DeadEarthSurfaceDetailsFeature.java");
    private static final Path FOG = Path.of("src/main/java/com/secretfire/mixin/client/FogRendererMixin.java");
    private static final Path DOME =
            Path.of("src/main/resources/assets/secretfire/shaders/core/space_dome.fsh");

    private static final Map<String, String> BIOME_FILES = new LinkedHashMap<>();

    static {
        BIOME_FILES.put("dead_earth_wastes", "dead_earth_wastes.json");
        BIOME_FILES.put("frozen_methane_glaciers", "frozen_methane_glaciers.json");
        BIOME_FILES.put("magnetic_canyons", "magnetic_canyons.json");
        BIOME_FILES.put("sulfur_ash_basins", "sulfur_ash_basins.json");
        BIOME_FILES.put("the_caldera", "the_caldera.json");
    }

    private PlanetNineAtmosphereTest() {
    }

    public static void verify() {
        verifyBiomeRoutedGeology();
        verifyBreathableFog();
        verifyReadableSky();
        verifyBiomeIdentity();
    }

    /** Every biome must place its own landmarks instead of leaving the sixteen sculptors unused. */
    private static void verifyBiomeRoutedGeology() {
        String feature = read(FEATURE);
        for (String biome : List.of("frozen_methane_glaciers", "magnetic_canyons", "sulfur_ash_basins", "the_caldera")) {
            assertTrue(feature.contains("\"" + biome + "\""), "Surface details must read the " + biome + " biome");
        }
        assertTrue(feature.contains("level.getBiome("), "Surface details must query the biome at the anchor");
        assertTrue(!feature.contains("x.nextInt(180)"), "The unused 180-wide roll must be replaced by the biome router");

        for (String landmark : List.of(
                "placeCryoGeyserSpire",
                "placeCryoIceVein",
                "placeJaggedObsidianOutcrop",
                "placeBasaltColumnCluster",
                "placeAncientConduitRemnant",
                "placeGeothermalFumarole",
                "placeScreeAndBoulderField",
                "placeShatteredMonolith",
                "placeWayfinderCairn",
                "placeBrokenCausewayArch",
                "placeBuriedFlagstoneRemnant",
                "placeMeteoriteDebrisField",
                "placeFrostCrustPatch")) {
            assertTrue(feature.contains("return " + landmark + "("),
                    landmark + " must be reachable from the biome router");
        }

        // Worldgen runs on the logical server: touching a client-only state class would crash dedicated servers.
        assertTrue(!feature.contains("com.secretfire.client"),
                "Surface details must never import a client class");
        assertTrue(feature.contains("ResourceKey<Biome>"),
                "Biome keys must be declared locally for the server-safe path");
    }

    /** Clear air must show the horizon; storms stay tense without a five block blindfold. */
    private static void verifyBreathableFog() {
        String fog = read(FOG);
        assertTrue(!fog.contains("42.0f, 76.0f"), "Clear-weather fog end must not stay clamped at 76 blocks");
        assertTrue(fog.contains("78.0f, 142.0f"), "Clear-weather fog must reach 78-142 blocks");
        assertTrue(fog.contains("96.0f, 168.0f"), "Sky fog must reach 96-168 blocks");
        assertTrue(!fog.contains("13.5f : 5.2f"), "Storm fog must no longer collapse to 5.2 blocks");
        assertTrue(fog.contains("32.0f : 16.0f"), "Storm fog must settle between 16 and 32 blocks");
    }

    /** The zenith has to open up so stars, the distant sun and the aurora belts read from the ground. */
    private static void verifyReadableSky() {
        String dome = read(DOME);
        assertTrue(dome.contains("zenithOpen"), "Atmospheric column must thin toward the zenith");
        assertTrue(dome.contains("starZenithOpen"), "Star layer must thin its overhead gas veil");
        assertTrue(dome.contains("distantSunDir"), "Sky must carry the distant 500 AU sun");
        assertTrue(dome.contains("sunAureole"), "Distant sun needs an ice-crystal aureole");
        assertTrue(dome.contains("lowRim"), "Aurora curtains need a bright horizon ionisation rim");
        assertTrue(dome.contains("0.08 + billowContrast * 0.44"),
                "Stratospheric deck must be translucent instead of swallowing the sky");
        assertTrue(!dome.contains("0.26 + 0.28 * smoothstep(0.10, 0.88, macroBand)"),
                "The old opaque cloud floor must be gone");

        int opens = count(dome, "{");
        int closes = count(dome, "}");
        if (opens != closes) {
            throw new AssertionError("Verification failed: space_dome.fsh braces are unbalanced ("
                    + opens + " open / " + closes + " close)");
        }
    }

    /** Five distinct atmospheres: unique water tint and unique fog tint per biome. */
    private static void verifyBiomeIdentity() {
        Map<String, String> waters = new LinkedHashMap<>();
        Map<String, String> fogs = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : BIOME_FILES.entrySet()) {
            Path path = BIOMES.resolve(entry.getValue());
            assertTrue(Files.exists(path), "Missing biome file " + entry.getValue());
            String json = read(path);
            String water = extract(json, "\"water_color\"");
            String fog = extract(json, "\"minecraft:visual/fog_color\"");
            assertTrue(water != null, entry.getValue() + " must declare a water color");
            assertTrue(fog != null, entry.getValue() + " must declare a fog color");
            waters.put(entry.getKey(), water);
            fogs.put(entry.getKey(), fog);
            assertTrue(json.contains("\"minecraft:visual/ambient_particles\""),
                    entry.getValue() + " must keep an ambient particle signature");
        }
        int distinctWaters = (int) waters.values().stream().distinct().count();
        int distinctFogs = (int) fogs.values().stream().distinct().count();
        assertEquals(BIOME_FILES.size(), distinctWaters, "Every Planet 9 biome needs its own water tint");
        assertEquals(BIOME_FILES.size(), distinctFogs, "Every Planet 9 biome needs its own fog tint");

        assertTrue(waters.get("frozen_methane_glaciers").equalsIgnoreCase("#1B3B4D"),
                "Frozen glaciers water must stay cryo cyan");
        assertTrue(waters.get("magnetic_canyons").equalsIgnoreCase("#24193D"),
                "Magnetic canyons water must stay ionized indigo");
        assertTrue(waters.get("sulfur_ash_basins").equalsIgnoreCase("#383216"),
                "Sulfur basins water must stay sulfuric ochre");
        assertTrue(waters.get("the_caldera").equalsIgnoreCase("#3A1510"),
                "Caldera water must stay volcanic crimson");
    }

    private static String extract(String json, String key) {
        int at = json.indexOf(key);
        if (at < 0) {
            return null;
        }
        int colon = json.indexOf(':', at + key.length());
        if (colon < 0) {
            return null;
        }
        int quoteStart = json.indexOf('"', colon);
        if (quoteStart < 0) {
            return null;
        }
        int quoteEnd = json.indexOf('"', quoteStart + 1);
        if (quoteEnd < 0) {
            return null;
        }
        return json.substring(quoteStart + 1, quoteEnd);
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

    private static String read(Path path) {
        try {
            return com.secretfire.TestText.expand(Files.readString(path, StandardCharsets.UTF_8));
        } catch (Exception e) {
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
