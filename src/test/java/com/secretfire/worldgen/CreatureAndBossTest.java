package com.secretfire.worldgen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Creature behavior and boss combat contract verification.
 *
 * <p>The verification runner is a plain JVM process without Minecraft bootstrap, so entity classes
 * that touch {@code ParticleTypes}/{@code BuiltInRegistries} at class-init cannot be loaded here.
 * This suite therefore validates the creature and boss tuning <b>contracts</b> by reading the shipped source and
 * data files, keeping the checks deterministic and bootstrap-free:</p>
 * <ul>
 *   <li>Fire Tick anti-nuisance tuning: slow base speed, slow engorged flee, real shield stagger window.</li>
 *   <li>Fire Tick hitbox enlargement and slower/clearer leap telegraph timings in the data JSON.</li>
 *   <li>Armored fauna flank/back bypass constants and the half-posture crack cue.</li>
 *   <li>Seismic Hunter territory leash, decoy lure and read-tell particle cues.</li>
 *   <li>Crustacean pacifying feed loop with a 60s plate-shed cooldown.</li>
 *   <li>Eldur arena reset window, posture spark readability and the Ancient Altar rematch branch.</li>
 *   <li>Dual-language parity for every creature hint and boss subtitle key.</li>
 * </ul>
 */
public final class CreatureAndBossTest {
    private static final String[] HINT_KEYS = {
            "hint.secretfire.tick_shield_reject",
            "hint.secretfire.armored_creature_counterplay",
            "hint.secretfire.crustacean_pacified",
            "hint.secretfire.crustacean_already_fed",
            "hint.secretfire.eldur_already_active"
    };

    private static final String[] SUBTITLE_KEYS = {
            "subtitle.secretfire.boss.eldur_core_overheat",
            "subtitle.secretfire.boss.eldur_rematch",
            "subtitle.secretfire.boss.watchman_final",
            "subtitle.secretfire.boss.watchman_release",
            "subtitle.secretfire.boss.watchman_heat_of_blue_world",
            "subtitle.secretfire.boss.watchman_armor_wont_stop",
            "subtitle.secretfire.boss.watchman_warning_slam",
            "subtitle.secretfire.boss.watchman_armor_shed",
            "subtitle.secretfire.boss.watchman_peace_retreat"
    };

    private static final Path ENTITY_DIR = Path.of("src/main/java/com/secretfire/entity");
    private static final Path ALTAR = Path.of("src/main/java/com/secretfire/block/AncientAltarBlock.java");
    private static final Path ENTITY_REGISTRY = Path.of("src/main/java/com/secretfire/entity/SecretFireEntities.java");
    private static final Path TICK_JSON = Path.of("src/main/resources/data/secretfire/bosses/ember_tick.json");
    private static final Path EN_LANG = Path.of("src/main/resources/assets/secretfire/lang/en_us.json");
    private static final Path TR_LANG = Path.of("src/main/resources/assets/secretfire/lang/tr_tr.json");

    private CreatureAndBossTest() {
    }

    public static void verify() {
        verifyEmberTickFairness();
        verifyEmberTickHitboxAndTelegraph();
        verifyArmoredFeedbackContract();
        verifySeismicHunterEcology();
        verifyCrustaceanFeedLoop();
        verifyEldurArenaAndRematch();
        verifyLocalizationParity();
    }

    private static void verifyEmberTickFairness() {
        String baseSpeed = constValue(read(ENTITY_DIR.resolve("EmberTickEntity.java")), "BASE_MOVE_SPEED");
        assertTrue(baseSpeed != null && parseDouble(baseSpeed) <= 0.32,
                "Fire Tick base speed must be at most 0.32, found " + baseSpeed);

        String flee = constValue(read(ENTITY_DIR.resolve("EmberTickEntity.java")), "ENGORGED_FLEE_SPEED_MOD");
        assertTrue(flee != null && parseDouble(flee) < 1.0,
                "Engorged Fire Tick must flee slower than it attacks, found " + flee);

        String stagger = constValue(read(ENTITY_DIR.resolve("EmberTickEntity.java")), "SHIELD_BLOCK_STAGGER_TICKS");
        assertTrue(stagger != null && parseInt(stagger) >= 30,
                "Shield rejection must open a real stagger window, found " + stagger);

        String tickSrc = read(ENTITY_DIR.resolve("EmberTickEntity.java"));
        assertTrue(tickSrc.contains("doesShieldRejectLatch(boolean blocking, double facingHorizontalDot)"),
                "Shield rejection must stay a pure, testable rule");
        assertTrue(tickSrc.contains("isVictimShieldBlocking"),
                "Latch must check for a raised, facing shield");
        assertTrue(tickSrc.contains("rejectLatchOnShield"),
                "A rejected latch must knock the tick back and stagger it");
    }

    private static void verifyEmberTickHitboxAndTelegraph() {
        String registry = read(ENTITY_REGISTRY);
        assertTrue(registry.contains(".sized(0.82f, 0.52f)"),
                "Fire Tick hitbox must be widened to 0.82 x 0.52 for fair melee");

        String json = read(TICK_JSON);
        assertTrue(json.contains("\"move_speed\": 0.31"), "ember_tick.json must ship the 0.31 move speed");
        assertTrue(json.contains("\"windup_end\": 10"), "ember_tick.json must telegraph the leap for 10 ticks");
        assertTrue(json.contains("\"duration_ticks\": 21"), "ember_tick.json leap duration must be 21 ticks");
        assertTrue(json.contains("\"strike_end\": 17"), "ember_tick.json strike window must end at tick 17");
    }

    private static void verifyArmoredFeedbackContract() {
        String base = read(ENTITY_DIR.resolve("SecretFireCreatureBase.java"));
        assertTrue(base.contains("ARMOR_CRACK_THRESHOLD = 50.0f"),
                "Carapace must visibly crack at half posture");
        assertTrue(base.contains("ParticleTypes.LAVA"),
                "Half-posture crack must emit molten sparks");
        assertTrue(base.contains("hint.secretfire.armored_creature_counterplay"),
                "Frontal deflections must teach the flank/back counter-play");
        assertTrue(base.contains("computeFlankOrArmorMultiplier"),
                "Flank/back armor bypass helper must exist");

        String world = read(Path.of("src/main/java/com/secretfire/world/DeadEarthEnvironmentManager.java"));
        assertTrue(!world.contains("creature.setPersistenceRequired();"),
                "Vent BasaltBack spawns must not be persistent (TPS safety)");
    }

    private static void verifySeismicHunterEcology() {
        String src = read(ENTITY_DIR.resolve("SeismicHunterEntity.java"));
        assertTrue(src.contains("TERRITORY_LEASH_RADIUS = 34.0"),
                "Seismic Hunter must keep a 34-block territory leash");
        assertTrue(src.contains("TERRITORY_LEASH_TIMEOUT_TICKS = 240"),
                "Seismic Hunter must drop cold trails after 12 seconds");
        assertTrue(src.contains("DECOY_SCAN_RADIUS = 18.0"),
                "Seismic Hunter must hear nearby decoy projectiles");
        assertTrue(src.contains("getEntitiesOfClass(Projectile.class"),
                "Decoy lure must scan real projectiles");
        assertTrue(src.contains("ParticleTypes.END_ROD") && src.contains("ParticleTypes.FLAME"),
                "Suspicious vs locked states need distinct read-tells");
        assertTrue(src.contains("shouldReturnToTerritory"),
                "Territory leash rule must be queryable");
    }

    private static void verifyCrustaceanFeedLoop() {
        String src = read(ENTITY_DIR.resolve("IronSulfideCrustaceanEntity.java"));
        assertTrue(src.contains("FEED_SHED_COOLDOWN_TICKS = 1200L"),
                "Crustacean plate shed must have a 60s cooldown");
        assertTrue(src.contains("PACIFIED_TICKS = 1200"),
                "Fed crustacean must stay docile for 60s");
        assertTrue(src.contains("mobInteract"), "Crustacean must expose a right-click feeding interaction");
        assertTrue(src.contains("SecretFireItems.SULFUR_CHUNK") && src.contains("MAGMA_CREAM"),
                "Feeding must accept sulfur chunks and magma cream");
        assertTrue(src.contains("hint.secretfire.crustacean_pacified"),
                "Successful feeding must confirm the shed plate");
        assertTrue(src.contains("canShedPlateFromFeeding"),
                "Feeding cooldown rule must be queryable");
    }

    private static void verifyEldurArenaAndRematch() {
        String boss = read(ENTITY_DIR.resolve("EmberKnightBossEntity.java"));
        assertTrue(boss.contains("ARENA_RESET_IDLE_TICKS = 200"),
                "Abandoned Eldur arena must reset after 10 seconds");
        assertTrue(boss.contains("ARENA_RESET_PLAYER_RANGE = 48.0"),
                "Eldur arena reset must use a 48-block player range");
        assertTrue(boss.contains("shouldResetArena"), "Arena reset rule must be queryable");
        assertTrue(boss.contains("subtitle.secretfire.boss.eldur_core_overheat"),
                "Eldur whisper must be localized");

        String watchman = read(ENTITY_DIR.resolve("FirstWatchmanEntity.java"));
        assertTrue(!watchman.contains("\"Zırh durmuyor. Geri çekil.\""),
                "Watchman whispers must not ship raw Turkish literals");
        assertTrue(watchman.contains("subtitle.secretfire.boss.watchman_peace_retreat"),
                "Watchman peace-retreat cue must be localized");

        String altar = read(ALTAR);
        assertTrue(altar.contains("tryTriggerEldurRematch"), "Ancient Altar must offer an Eldur rematch");
        assertTrue(altar.contains("SecretFireItems.THERMONITE_CRYSTAL")
                        && altar.contains("sp.isShiftKeyDown()"),
                "Rematch must be a sneak-right-click Thermonite Crystal ritual");
        assertTrue(altar.contains("hint.secretfire.eldur_already_active"),
                "Rematch must refuse while Eldur is already fighting");
    }

    private static void verifyLocalizationParity() {
        List<String> enLines = readLines(EN_LANG);
        List<String> trLines = readLines(TR_LANG);
        for (String key : HINT_KEYS) {
            assertKeyPresent(enLines, key, "en_us");
            assertKeyPresent(trLines, key, "tr_tr");
        }
        for (String key : SUBTITLE_KEYS) {
            assertKeyPresent(enLines, key, "en_us");
            assertKeyPresent(trLines, key, "tr_tr");
        }
    }

    private static String constValue(String source, String name) {
        Matcher m = Pattern.compile("\\b" + Pattern.quote(name) + "\\s*=\\s*([0-9]+L?)").matcher(source);
        return m.find() ? m.group(1).replace("L", "") : null;
    }

    private static double parseDouble(String raw) {
        try {
            return Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static int parseInt(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static List<String> readLines(Path path) {
        try {
            assertTrue(Files.exists(path), "Missing file " + path);
            return Files.readAllLines(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError("Unable to read " + path + ": " + e.getMessage());
        }
    }

    private static String read(Path path) {
        try {
            assertTrue(Files.exists(path), "Missing source file " + path);
            return com.secretfire.TestText.expand(Files.readString(path, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new AssertionError("Unable to read " + path + ": " + e.getMessage());
        }
    }

    private static void assertKeyPresent(List<String> lines, String key, String lang) {
        String needle = "\"" + key + "\"";
        for (String line : lines) {
            if (line.contains(needle)) {
                return;
            }
        }
        throw new AssertionError("Verification failed: missing key " + key + " in " + lang);
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Verification failed: " + msg);
        }
    }
}
