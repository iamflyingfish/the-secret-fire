package com.secretfire.worldgen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Regression checks for per-world story state, trial restart recovery, gravity scaling,
 * monster spawn rules, and thermal heater decoy checks.
 */
public final class PlayerTrustRegressionTest {
    private static final Path SRC = Path.of("src/main/java/com/secretfire");

    private PlayerTrustRegressionTest() {
    }

    public static void verify() {
        verifyMemoryIsPerWorld();
        verifyTrialSurvivesRestart();
        verifyGravityScaleIsReal();
        verifySpawnRuleRespected();
        verifyHeaterDecoyCell();
    }

    private static void verifyMemoryIsPerWorld() {
        String mod = read(SRC.resolve("SecretFireMod.java"));
        assertTrue(mod.contains("server.getWorldPath(net.minecraft.world.level.storage.LevelResource.DATA)"),
                "Story memory must be stored inside the world folder");
        assertTrue(!mod.contains("saveMemorySync(memoryPath"),
                "Saves must use the per-world path chosen at server start");
        assertTrue(mod.contains("LEGACY_IMPORT_MIN_WORLD_TICKS"),
                "Only already-played worlds may import the old global memory file");
    }

    private static void verifyTrialSurvivesRestart() {
        String exec = read(SRC.resolve("world/CommandExecutor.java"));
        assertTrue(exec.contains("LIVE_TRIAL_ELDURS") && exec.contains("public static void onEntityLoad("),
                "Orphaned trial Eldurs must be detected on load");
        assertTrue(exec.contains("SEAL_PAID_TAG_PREFIX") && exec.contains("refundSealIfPaid("),
                "Only a really paid Yarik Muhru may be refunded, to its payer");
        assertTrue(read(SRC.resolve("SecretFireMod.java")).contains("CommandExecutor.onEntityLoad(entity, world)"),
                "Entity load hook must be registered");
        String rust = read(Path.of("rust-core/src/commands.rs"));
        String spawn = section(rust, "SpawnTrialEnemies {", "},");
        assertTrue(spawn.contains("player_uuid: String"), "Trial spawn command must name the paying player");
    }

    private static void verifyGravityScaleIsReal() {
        String env = read(SRC.resolve("world/DeadEarthEnvironmentManager.java"));
        assertTrue(env.contains("syncScaledModifier(player, Attributes.GRAVITY"),
                "Planet 9 gravity must follow the configured percentage, not just on/off");
    }

    private static void verifySpawnRuleRespected() {
        String env = read(SRC.resolve("world/DeadEarthEnvironmentManager.java"));
        assertTrue(section(env, "private static void trySpawnDeepGeothermalFauna(", "AABB nearBox")
                        .contains("GameRules.SPAWN_MONSTERS"),
                "Mod fauna must respect the spawnMonsters game rule");
    }

    private static void verifyHeaterDecoyCell() {
        String base = read(SRC.resolve("entity/SecretFireCreatureBase.java"));
        assertTrue(base.contains("findLitHeaterInThermalCell("),
                "Decoy strikes must search the whole 2x2x2 thermal cell for the heater");
    }

    private static String section(String text, String startMarker, String endMarker) {
        int start = text.indexOf(startMarker);
        if (start < 0) {
            return "";
        }
        int end = text.indexOf(endMarker, start + startMarker.length());
        return end < 0 ? text.substring(start) : text.substring(start, end);
    }

    private static String read(Path path) {
        try {
            return com.secretfire.TestText.expand(Files.readString(path, StandardCharsets.UTF_8)).replace("\r\n", "\n");
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot read " + path + ": " + ex.getMessage(), ex);
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
