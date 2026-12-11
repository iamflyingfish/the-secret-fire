package com.secretfire.worldgen;

import com.secretfire.client.SecretFireConfigScreen;
import com.secretfire.config.SecretFireConfig;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Menu layout contract: responsive layout maths, a persistent panorama choice, and the in-game
 * pause menu shortcut are all reachable without a Minecraft bootstrap.
 */
public final class MenuLayoutTest {
    private MenuLayoutTest() {
    }

    public static void verify() {
        verifyResponsiveMath();
        verifyPersistentPanorama();
        verifyPauseShortcutAndFocusKeys();
    }

    private static void verifyResponsiveMath() {
        // Narrow windows and Large GUI scale fall back to a single readable column.
        assertEquals(1, SecretFireConfigScreen.computeColumnCount(320), "320px is one column");
        assertEquals(1, SecretFireConfigScreen.computeColumnCount(427), "427px (Large GUI) is one column");
        assertEquals(1, SecretFireConfigScreen.computeColumnCount(439), "439px is still one column");
        assertEquals(2, SecretFireConfigScreen.computeColumnCount(440), "440px switches to two columns");
        assertEquals(2, SecretFireConfigScreen.computeColumnCount(960), "960px keeps two columns");

        assertEquals(0, SecretFireConfigScreen.computeMaxScroll(200, 240), "Fitting content never scrolls");
        assertEquals(0, SecretFireConfigScreen.computeMaxScroll(240, 240), "Exact fit never scrolls");
        assertEquals(60, SecretFireConfigScreen.computeMaxScroll(300, 240), "Overflow becomes scroll distance");
        // The viewport is clamped to at least 1px so a degenerate layout can never divide by zero.
        assertEquals(299, SecretFireConfigScreen.computeMaxScroll(300, 0), "Zero viewport scrolls almost fully");
    }

    private static void verifyPersistentPanorama() {
        SecretFireConfig config = SecretFireConfig.get();
        boolean original = config.enablePlanet9Panorama;
        try {
            config.enablePlanet9Panorama = true;
            assertTrue(config.enablePlanet9Panorama, "Panorama preference must be readable from config");
        } finally {
            config.enablePlanet9Panorama = original;
        }

        String panorama = read(Path.of("src/main/java/com/secretfire/client/SecretFirePanorama.java"));
        assertTrue(panorama.contains("enablePlanet9Panorama"),
                "SecretFirePanorama must read the persisted preference");
        assertTrue(panorama.contains("SecretFireConfig.save()"),
                "Toggling the panorama must persist immediately");

        String configScreen = read(Path.of("src/main/java/com/secretfire/client/SecretFireConfigScreen.java"));
        assertTrue(configScreen.contains("\"screen.secretfire.config.panorama\""),
                "Config screen must expose the panorama toggle");
        assertTrue(configScreen.contains("computeColumnCount") && configScreen.contains("computeMaxScroll"),
                "Config screen must use the responsive helpers");
        assertTrue(configScreen.contains("mouseScrolled"), "Config screen must support wheel scrolling");
    }

    private static void verifyPauseShortcutAndFocusKeys() {
        String mixins = read(Path.of("src/main/resources/secretfire.mixins.json"));
        assertTrue(mixins.contains("client.PauseScreenMixin"),
                "PauseScreenMixin must be registered in the client mixin list");
        assertTrue(Files.exists(Path.of("src/main/java/com/secretfire/mixin/client/PauseScreenMixin.java")),
                "PauseScreenMixin source must exist");

        String title = read(Path.of("src/main/java/com/secretfire/mixin/client/TitleScreenMixin.java"));
        assertTrue(title.contains("menu.secretfire.panorama.tooltip"),
                "Title corner buttons need tooltips");
        assertTrue(title.contains("this.width < 400"),
                "Title corner bar must compact on narrow windows");

        String focus = read(Path.of("src/main/java/com/secretfire/client/FocusTributeScreen.java"));
        assertTrue(!focus.contains("Yörünge yarığını açmak"),
                "Focus tribute prompts must not ship hardcoded Turkish");
        assertTrue(focus.contains("resolvePromptComponent"),
                "Focus tribute prompts must resolve translation keys");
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
