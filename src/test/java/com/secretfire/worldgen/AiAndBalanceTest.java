package com.secretfire.worldgen;

import com.secretfire.entity.EmberKnightAiCore;
import com.secretfire.entity.MobMotionState;
import com.secretfire.entity.ThermalUtilityScorer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Entity AI and balance contract: creature and boss AI, animation blending and power balance.
 * All tested helpers are pure Java, so this runs without a Minecraft bootstrap.
 */
public final class AiAndBalanceTest {
    private static final float EPS = 1.0e-4f;

    private static final Path BOSSES = Path.of("src/main/resources/data/secretfire/bosses");
    private static final Path ENTITIES = Path.of("src/main/java/com/secretfire/entity");

    private AiAndBalanceTest() {
    }

    public static void verify() {
        verifyBossDamageCap();
        verifyComboAndCoopScaling();
        verifyUtilityRetreat();
        verifyAnimationBlending();
        verifyTacticalAlgorithms();
        verifyJsonBalance();
    }

    private static void verifyBossDamageCap() {
        float capped = EmberKnightAiCore.applyBossDamageCap(500.0f, 350.0f, false);
        assertClose(350.0f * EmberKnightAiCore.MAX_SINGLE_HIT_FRACTION, capped, "Normal hit cap");

        float weakpoint = EmberKnightAiCore.applyBossDamageCap(500.0f, 350.0f, true);
        assertClose(350.0f * EmberKnightAiCore.MAX_WEAKPOINT_HIT_FRACTION, weakpoint, "Weakpoint hit cap");
        assertTrue(weakpoint > capped, "Weakpoint hits must stay more rewarding than body hits");

        assertClose(12.0f, EmberKnightAiCore.applyBossDamageCap(12.0f, 350.0f, false),
                "Ordinary hits must pass through untouched");
        assertClose(0.0f, EmberKnightAiCore.applyBossDamageCap(-5.0f, 350.0f, false),
                "Negative damage must clamp to zero");
        // With no valid max health the cap is skipped entirely so modded damage still lands unchanged.
        assertClose(9.0f, EmberKnightAiCore.applyBossDamageCap(9.0f, 0.0f, false),
                "Zero max health must pass damage through, never produce NaN");
        assertTrue(EmberKnightAiCore.MAX_SINGLE_HIT_FRACTION < EmberKnightAiCore.MAX_WEAKPOINT_HIT_FRACTION,
                "Weakpoint ceiling must be higher than the body ceiling");
    }

    private static void verifyComboAndCoopScaling() {
        assertClose(1.0f, EmberKnightAiCore.computeComboStalenessMultiplier(0), "First attack keeps full value");
        assertClose(0.72f, EmberKnightAiCore.computeComboStalenessMultiplier(1), "Second repeat penalty");
        assertClose(0.45f, EmberKnightAiCore.computeComboStalenessMultiplier(2), "Third repeat penalty");
        assertClose(0.25f, EmberKnightAiCore.computeComboStalenessMultiplier(5), "Repeat spam floor");
        float previous = 2.0f;
        for (int repeats = 0; repeats <= 4; repeats++) {
            float current = EmberKnightAiCore.computeComboStalenessMultiplier(repeats);
            assertTrue(current <= previous + EPS, "Repeat penalty must never increase");
            previous = current;
        }

        assertClose(1.0f, EmberKnightAiCore.computeCoopHealthMultiplier(1), "Solo health multiplier");
        assertClose(1.35f, EmberKnightAiCore.computeCoopHealthMultiplier(2), "Duo health multiplier");
        assertClose(EmberKnightAiCore.COOP_HEALTH_MAX_MULT, EmberKnightAiCore.computeCoopHealthMultiplier(10),
                "Co-op health must clamp at the ceiling");
    }

    private static void verifyUtilityRetreat() {
        assertClose(0.09f, ThermalUtilityScorer.INERTIA_BONUS, "Inertia must be raised to stop flip-flop");

        assertClose(0.0f, ThermalUtilityScorer.scoreTacticalRetreat(0.6f, 4.0f, 20.0f),
                "Healthy creatures never retreat");
        assertClose(0.0f, ThermalUtilityScorer.scoreTacticalRetreat(0.0f, 4.0f, 20.0f),
                "Dead creatures never retreat");
        assertClose(0.0f, ThermalUtilityScorer.scoreTacticalRetreat(0.1f, 40.0f, 20.0f),
                "Out-of-sense targets never trigger retreat");

        float hurt = ThermalUtilityScorer.scoreTacticalRetreat(0.12f, 3.0f, 20.0f);
        assertTrue(hurt > 0.0f, "A badly wounded, pressured creature must want to retreat");
        assertTrue(hurt <= 1.0f, "Retreat score must stay normalized");

        int intent = ThermalUtilityScorer.selectIntentWithRetreat(0, 0.2f, 0.0f, 0.0f, hurt);
        assertEquals(ThermalUtilityScorer.INTENT_TACTICAL_RETREAT, intent, "Retreat must win when strongest");

        int calm = ThermalUtilityScorer.selectIntentWithRetreat(0, 0.9f, 0.0f, 0.0f, 0.0f);
        assertEquals(ThermalUtilityScorer.INTENT_PURSUE_PLAYER, calm, "Vetoed retreat must never activate");

        int legacy = ThermalUtilityScorer.selectIntent(0, 0.8f, 0.0f, 0.0f);
        assertEquals(ThermalUtilityScorer.INTENT_PURSUE_PLAYER, legacy, "Legacy selector must keep working");
    }

    private static void verifyAnimationBlending() {
        assertClose(1.0f, MobMotionState.computeAnimationSpeedMultiplier(0.0, 0.24), "Standing plays at 1.0x");
        assertClose(1.0f, MobMotionState.computeAnimationSpeedMultiplier(0.12, 0.0), "Bad reference clamps to 1.0x");
        assertClose(1.0f, MobMotionState.computeAnimationSpeedMultiplier(0.24, 0.24), "Full pace is exactly 1.0x");

        float sprint = MobMotionState.computeAnimationSpeedMultiplier(0.48, 0.24);
        assertClose(1.35f, sprint, "Overspeed clamps to the 1.35x ceiling");
        float crawl = MobMotionState.computeAnimationSpeedMultiplier(0.05, 0.24);
        assertTrue(crawl >= 0.75f - EPS && crawl <= 1.0f, "Slow gaits never drop below 0.75x, got " + crawl);

        String base = read(ENTITIES.resolve("SecretFireCreatureBase.java"));
        assertTrue(base.contains("getMovementTransitionTicks()") && base.contains("getCombatTransitionTicks()"),
                "Creature base must expose animation transition hooks");
        assertTrue(base.contains("getMovementTransitionTicks(), this::handleCreatureMovementAnimation"),
                "Movement controller must use the per-species hook");
        assertTrue(base.contains("getCombatTransitionTicks(), this::handleCreatureCombatAnimation"),
                "Combat controller must use the per-species hook");

        assertSpeciesTuning("EmberTickEntity.java", "return 3;", "return 2;");
        assertSpeciesTuning("SeismicHunterEntity.java", "return 4;", "return 2;");
        assertSpeciesTuning("BasaltBackEntity.java", "return 8;", "return 5;");
    }

    private static void verifyTacticalAlgorithms() {
        String basalt = read(ENTITIES.resolve("BasaltBackEntity.java"));
        assertTrue(basalt.contains("WALL_CRASH_STAGGER_TICKS = 44"),
                "Wall crash must open a real 44 tick stagger window");
        assertTrue(basalt.contains("MIN_CHARGE_TICKS_FOR_CRASH"), "Crash requires real charge momentum");
        assertTrue(basalt.contains("crashIntoWall(level)"), "Charge collision must route into the crash reaction");
        // Entity classes touch BuiltInRegistries at class-init, so the pure rules are checked as source
        // contracts here (this verification JVM has no Minecraft bootstrap).
        assertTrue(basalt.contains("collided && !alreadyHitPlayer && chargeTicks >= MIN_CHARGE_TICKS_FOR_CRASH"),
                "Crash rule must require collision, a miss, and real charge momentum");
        assertTrue(basalt.contains("stateTicks >= MIN_CHARGE_TICKS_FOR_CRASH && !ramHitDealt"),
                "Charge loop must gate the crash on momentum and a clean miss");

        String hunter = read(ENTITIES.resolve("SeismicHunterEntity.java"));
        assertTrue(hunter.contains("public static double[] computeLeadDirection"),
                "Predictive aim must be a pure, testable helper");
        assertTrue(hunter.contains("POUNCE_MAX_LEAD_BLOCKS"), "Lead must be clamped to a sane offset");
        assertTrue(hunter.contains("isFiniteValue"), "Lead maths must guard non-finite input");
        assertTrue(hunter.contains("computeLeadDirection("), "Pounce must actually use the lead helper");
        assertTrue(hunter.contains("POUNCE_LEAD_TICKS"), "Lead window must be an explicit tuning constant");
        assertTrue(hunter.contains("if (!isFiniteValue(selfX)"), "NaN self position must fall back safely");
    }

    private static void verifyJsonBalance() {
        String basalt = read(BOSSES.resolve("basalt_back.json"));
        assertTrue(basalt.contains("\"front_armor_reduction\": 0.58"),
                "Basalt Back frontal plating must be softened to 0.58");

        String watchman = read(BOSSES.resolve("first_watchman.json"));
        assertTrue(watchman.contains("\"max_health\": 360.0"),
                "First Watchman health must be rebalanced to 360");
        assertTrue(watchman.contains("\"turn_rate_deg\": 5.2"),
                "First Watchman must turn faster so flanking stays earned");

        String eldur = read(BOSSES.resolve("eldur.json"));
        assertTrue(eldur.contains("\"exposed_weakspot_multiplier\": 2.25"),
                "Eldur weakpoint reward must rise to 2.25");
    }

    private static void assertSpeciesTuning(String file, String movement, String combat) {
        String source = read(ENTITIES.resolve(file));
        assertTrue(source.contains("getMovementTransitionTicks()"), file + " must tune movement blending");
        assertTrue(source.contains("getCombatTransitionTicks()"), file + " must tune combat blending");
        assertTrue(source.contains(movement), file + " movement blend value " + movement);
        assertTrue(source.contains(combat), file + " combat blend value " + combat);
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

    private static void assertClose(float expected, float actual, String msg) {
        if (Math.abs(expected - actual) > EPS) {
            throw new AssertionError("Verification failed (" + msg + "): expected=" + expected + " actual=" + actual);
        }
    }
}
