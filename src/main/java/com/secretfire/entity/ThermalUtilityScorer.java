package com.secretfire.entity;

/**
 * Zero-allocation Utility AI scorer for Planet 9 Thermotropic AI.
 * Follows normalized [0..1] response curves, Dave Mark compensation (preserving exact 0 veto),
 * and inertia hysteresis (+0.06 only on positive raw scores) to prevent target flicker.
 */
public final class ThermalUtilityScorer {
    public static final int INTENT_NONE = 0;
    public static final int INTENT_PURSUE_PLAYER = 1;
    public static final int INTENT_ATTACK_DECOY = 2;
    public static final int INTENT_WARM_AT_HEATER = 3;
    public static final int INTENT_TACTICAL_RETREAT = 4;

    /** Slightly wider inertia so intents do not flip-flop on a single frame of noise. */
    public static final float INERTIA_BONUS = 0.09f;

    /** Below this health share a pressured creature considers backing off to recover. */
    public static final float RETREAT_HEALTH_THRESHOLD = 0.28f;
    public static final float RETREAT_FLOOR_HEALTH = 0.05f;

    private ThermalUtilityScorer() {}

    public static float clamp01(float v) {
        return v <= 0.0f ? 0.0f : (Math.min(v, 1.0f));
    }

    public static float inverseLerp01(float value, float min, float max) {
        if (Math.abs(max - min) < 1.0e-5f) return 0.0f;
        return clamp01((value - min) / (max - min));
    }

    /**
     * Multi-consideration compensation: preserves exact 0 veto while preventing
     * multiple high considerations from collapsing toward 0.
     */
    public static float compensate(float rawProduct, int count) {
        if (rawProduct <= 0.0f || count <= 0) return 0.0f;
        if (count == 1) return clamp01(rawProduct);
        float modFactor = 1.0f - (1.0f / count);
        float makeUp = (1.0f - rawProduct) * modFactor;
        return clamp01(rawProduct + (makeUp * rawProduct));
    }

    public static float scorePursuePlayer(float playerDist, float senseRange, float playerThermalSig) {
        if (playerThermalSig <= 0.0f || senseRange <= 0.0f || playerDist > senseRange) return 0.0f;
        float distScore = inverseLerp01(playerDist, senseRange, 2.0f);
        float heatScore = clamp01(playerThermalSig);
        return compensate(distScore * heatScore, 2);
    }

    public static float scoreAttackDecoy(float decoyDist, float senseRange, float decoyHeat) {
        if (decoyHeat <= 0.25f || senseRange <= 0.0f || decoyDist > senseRange) return 0.0f;
        float distScore = inverseLerp01(decoyDist, senseRange, 2.0f);
        float heatScore = clamp01(decoyHeat / 2.2f);
        return compensate(distScore * heatScore, 2);
    }

    public static float scoreWarmAtHeater(float decoyDist, float senseRange, float decoyHeat, boolean hasCombatTarget) {
        if (hasCombatTarget || decoyHeat <= 0.25f || senseRange <= 0.0f || decoyDist > senseRange) return 0.0f;
        // Prefer warming when outside immediate 3.5m comfort ring
        if (decoyDist <= 3.5f) return 0.0f;
        float distScore = inverseLerp01(decoyDist, senseRange, 3.5f);
        float heatScore = clamp01(decoyHeat / 2.2f);
        return compensate(distScore * heatScore, 2);
    }

    /**
     * A wounded creature under pressure prefers to break away and recover instead of trading blows.
     * Exact 0 while healthy, so the veto can never be revived by the inertia bonus.
     */
    public static float scoreTacticalRetreat(float hpRatio, float playerDist, float senseRange) {
        if (hpRatio <= 0.0f || hpRatio >= RETREAT_HEALTH_THRESHOLD || senseRange <= 0.0f || playerDist > senseRange) {
            return 0.0f;
        }
        float lowHp = inverseLerp01(hpRatio, RETREAT_HEALTH_THRESHOLD, RETREAT_FLOOR_HEALTH);
        float threatProx = inverseLerp01(playerDist, senseRange, 2.5f);
        return compensate(lowHp * threatProx, 2);
    }

    /** Retreat-aware argmax that keeps the original four-way selector's semantics intact. */
    public static int selectIntentWithRetreat(
            int currentIntent,
            float pursueScore,
            float attackDecoyScore,
            float warmScore,
            float retreatScore
    ) {
        float sPursue = pursueScore > 0.0f ? pursueScore + (currentIntent == INTENT_PURSUE_PLAYER ? INERTIA_BONUS : 0.0f) : 0.0f;
        float sDecoy = attackDecoyScore > 0.0f ? attackDecoyScore + (currentIntent == INTENT_ATTACK_DECOY ? INERTIA_BONUS : 0.0f) : 0.0f;
        float sWarm = warmScore > 0.0f ? warmScore + (currentIntent == INTENT_WARM_AT_HEATER ? INERTIA_BONUS : 0.0f) : 0.0f;
        float sRetreat = retreatScore > 0.0f ? retreatScore + (currentIntent == INTENT_TACTICAL_RETREAT ? INERTIA_BONUS : 0.0f) : 0.0f;

        int best = INTENT_NONE;
        float bestVal = 0.05f;
        if (sPursue > bestVal) {
            bestVal = sPursue;
            best = INTENT_PURSUE_PLAYER;
        }
        if (sDecoy > bestVal) {
            bestVal = sDecoy;
            best = INTENT_ATTACK_DECOY;
        }
        if (sWarm > bestVal) {
            bestVal = sWarm;
            best = INTENT_WARM_AT_HEATER;
        }
        if (sRetreat > bestVal) {
            best = INTENT_TACTICAL_RETREAT;
        }
        return best;
    }

    /**
     * Argmax selection with inertia bonus applied strictly to positive raw scores
     * so inertia can never revive a vetoed (0.0) intent.
     */
    public static int selectIntent(int currentIntent, float pursueScore, float attackDecoyScore, float warmScore) {
        float sPursue = pursueScore > 0.0f ? pursueScore + (currentIntent == INTENT_PURSUE_PLAYER ? INERTIA_BONUS : 0.0f) : 0.0f;
        float sDecoy = attackDecoyScore > 0.0f ? attackDecoyScore + (currentIntent == INTENT_ATTACK_DECOY ? INERTIA_BONUS : 0.0f) : 0.0f;
        float sWarm = warmScore > 0.0f ? warmScore + (currentIntent == INTENT_WARM_AT_HEATER ? INERTIA_BONUS : 0.0f) : 0.0f;

        int best = INTENT_NONE;
        float bestVal = 0.05f;
        if (sPursue > bestVal) {
            bestVal = sPursue;
            best = INTENT_PURSUE_PLAYER;
        }
        if (sDecoy > bestVal) {
            bestVal = sDecoy;
            best = INTENT_ATTACK_DECOY;
        }
        if (sWarm > bestVal) {
            best = INTENT_WARM_AT_HEATER;
        }
        return best;
    }
}
