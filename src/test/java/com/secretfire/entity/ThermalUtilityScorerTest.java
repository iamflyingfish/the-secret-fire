package com.secretfire.entity;

/** Headless verification for ThermalUtilityScorer response curves, zero-veto compensation, and inertia hysteresis. */
public final class ThermalUtilityScorerTest {
    private ThermalUtilityScorerTest() {}

    public static void main(String[] args) {
        verify();
        System.out.println("ThermalUtilityScorerTest: ALL CHECKS PASSED");
    }

    public static void verify() {
        // 1. Zero-veto is never revived by inertia
        int chosen = ThermalUtilityScorer.selectIntent(
                ThermalUtilityScorer.INTENT_PURSUE_PLAYER,
                0.0f,
                0.72f,
                0.0f
        );
        check(chosen == ThermalUtilityScorer.INTENT_ATTACK_DECOY, "Vetoed player must yield to decoy");

        int none = ThermalUtilityScorer.selectIntent(
                ThermalUtilityScorer.INTENT_PURSUE_PLAYER,
                0.0f,
                0.0f,
                0.0f
        );
        check(none == ThermalUtilityScorer.INTENT_NONE, "All-zero scores must return INTENT_NONE");

        // 2. Inertia prevents flicker between near-equal options
        int kept = ThermalUtilityScorer.selectIntent(
                ThermalUtilityScorer.INTENT_PURSUE_PLAYER,
                0.60f,
                0.63f,
                0.0f
        );
        check(kept == ThermalUtilityScorer.INTENT_PURSUE_PLAYER, "Inertia band must keep active intent");

        int switched = ThermalUtilityScorer.selectIntent(
                ThermalUtilityScorer.INTENT_PURSUE_PLAYER,
                0.60f,
                0.75f,
                0.0f
        );
        check(switched == ThermalUtilityScorer.INTENT_ATTACK_DECOY, "Clearly superior decoy must preempt");

        // 3. Hot Field Heater decoy cleanly beats cold-stealth player
        float coldPlayerScore = ThermalUtilityScorer.scorePursuePlayer(8.0f, 24.0f, 0.12f);
        float hotDecoyScore = ThermalUtilityScorer.scoreAttackDecoy(10.0f, 24.0f, 2.0f);
        check(hotDecoyScore > coldPlayerScore + ThermalUtilityScorer.INERTIA_BONUS,
                "Hot Field Heater decoy must beat cold-stealth player");
        check(ThermalUtilityScorer.selectIntent(
                        ThermalUtilityScorer.INTENT_PURSUE_PLAYER, coldPlayerScore, hotDecoyScore, 0.0f)
                        == ThermalUtilityScorer.INTENT_ATTACK_DECOY,
                "Selector must divert to hot decoy");

        // 4. Compensation preserves exact 0 and lifts valid products
        check(ThermalUtilityScorer.compensate(0.0f, 3) == 0.0f, "Compensate(0) must stay 0");
        float raw = 0.8f * 0.8f;
        check(ThermalUtilityScorer.compensate(raw, 2) > raw, "Compensate must lift valid multi-factor product");
        check(ThermalUtilityScorer.compensate(1.0f, 3) <= 1.0f, "Compensate must remain clamped <= 1.0");
    }

    private static void check(boolean condition, String msg) {
        if (!condition) {
            throw new AssertionError(msg);
        }
    }
}
