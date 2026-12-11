package com.secretfire.worldgen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Modpack compatibility contract: JEI/EMI/Jade/Mod Menu entrypoints, the new recipes and info
 * pages, full Jade coverage and the standard {@code c:} common tags.
 */
public final class ModCompatTest {
    private static final Path FABRIC_MOD = Path.of("src/main/resources/fabric.mod.json");
    private static final Path TAGS_ITEM = Path.of("src/main/resources/data/c/tags/item");
    private static final Path TAGS_BLOCK = Path.of("src/main/resources/data/c/tags/block");

    private static final String[] REQUIRED_ITEM_TAGS = {
            "plates.json",
            "sulfur.json",
            "dusts/sulfur.json",
            "ingots/star_iron.json",
            "ingots/pyrite.json",
            "raw_materials/star_iron.json",
            "tools/melee_weapon.json"
    };

    private ModCompatTest() {
    }

    public static void verify() {
        verifyEntrypoints();
        verifyCompatCatalogContent();
        verifyJadeCoverage();
        verifyCommonTags();
    }

    private static void verifyEntrypoints() {
        String mod = read(FABRIC_MOD);
        for (String key : new String[]{"\"jei_mod_plugin\"", "\"emi\"", "\"jade\"", "\"modmenu\""}) {
            assertTrue(mod.contains(key), "fabric.mod.json must declare the " + key + " entrypoint");
        }
        assertTrue(mod.contains("SecretFireModMenuIntegration"),
                "Mod Menu entrypoint must point at the Secret Fire integration");
        assertTrue(Files.exists(Path.of("src/modmenuStub/java/com/terraformersmc/modmenu/api/ModMenuApi.java")),
                "Mod Menu compile-time stub must exist");
        String gradle = read(Path.of("build.gradle"));
        assertTrue(gradle.contains("modmenuStub"), "build.gradle must wire the modmenuStub source set");
    }

    private static void verifyCompatCatalogContent() {
        // The catalog touches ItemStack/registry state, so it is checked as a source contract instead of
        // instantiating it (this verification JVM runs without a Minecraft bootstrap).
        String catalog = read(Path.of("src/main/java/com/secretfire/compat/SecretFireCompatCatalog.java"));
        assertTrue(catalog.contains("record CreatureInteraction"),
                "Catalog must expose the creature interaction record");
        assertTrue(catalog.contains("crustacean_feed_sulfur")
                        && catalog.contains("crustacean_feed_magma")
                        && catalog.contains("eldur_rematch"),
                "Catalog must ship the feeding and rematch interactions");
        assertTrue(catalog.contains("record JeiInfoEntry"), "Catalog must expose JEI info entries");
        int infoCount = catalog.split("new JeiInfoEntry\\(", -1).length - 1;
        assertTrue(infoCount >= 9, "Catalog must ship at least 9 JEI info pages, found " + infoCount);
        String jei = read(Path.of("src/main/java/com/secretfire/compat/jei/SecretFireJeiPlugin.java"));
        assertTrue(jei.contains("addItemStackInfo"), "JEI plugin must register item info pages");
        assertTrue(jei.contains("CREATURE_INTERACTION_TYPE"), "JEI plugin must register creature interactions");
        assertTrue(jei.contains("private static final int W = 176"),
                "JEI card must be widened so long text fits");
        assertTrue(jei.contains("mc.font.split"), "JEI card text must wrap instead of overflowing");

        String emi = read(Path.of("src/main/java/com/secretfire/compat/emi/SecretFireEmiPlugin.java"));
        assertTrue(emi.contains("CREATURE_INTERACTION_CAT"), "EMI must mirror the creature interactions");
        assertTrue(emi.contains("getCreatureInteractions()"), "EMI must register the shared recipe list");
    }

    private static void verifyJadeCoverage() {
        String jade = read(Path.of("src/main/java/com/secretfire/compat/jade/SecretFireJadePlugin.java"));
        for (String type : new String[]{
                "IronSulfideCrustaceanEntity",
                "EmberTickEntity",
                "BasaltBackEntity",
                "SeismicHunterEntity",
                "EmberKnightBossEntity",
                "AncientAltarBlock"
        }) {
            assertTrue(jade.contains(type), "Jade must expose tooltips for " + type);
        }
        String tooltips = read(Path.of("src/main/java/com/secretfire/compat/SecretFireCompatTooltips.java"));
        assertTrue(tooltips.contains("resolveCreatureState"), "Creature state resolution must be shared");
        assertTrue(tooltips.contains("appendAltarTooltip"), "Altar tooltip must exist");
    }

    private static void verifyCommonTags() {
        for (String relative : REQUIRED_ITEM_TAGS) {
            Path file = TAGS_ITEM.resolve(relative);
            assertTrue(Files.exists(file), "Missing common item tag " + relative);
            assertTrue(read(file).contains("secretfire:"), "Tag " + relative + " must reference mod entries");
        }
        assertTrue(Files.exists(TAGS_BLOCK.resolve("ores/star_iron.json")),
                "Missing common block tag ores/star_iron.json");

        String heatSources = read(Path.of("src/main/resources/data/secretfire/tags/block/heat_sources.json"));
        assertTrue(heatSources.contains("minecraft:campfire") && heatSources.contains("minecraft:fire"),
                "Heat source tag must accept campfires and fire");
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
