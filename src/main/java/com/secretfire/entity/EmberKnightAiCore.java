package com.secretfire.entity;

/**
 * Outer reactive Behavior Tree mode resolver, threat-switching hysteresis,
 * and kinematic helpers for Kor Zırhlı Savaşçı.
 * Heavy Utility AI scoring and 60-tick player behavior profiling execute on the zero-allocation Rust hot path
 * ({@code rust-core/src/boss_ai.rs} via {@link com.secretfire.nativebridge.SecretFireBridge}).
 */
public final class EmberKnightAiCore {

    public enum TopMode {
        DEAD,
        INTRO,
        STAGGERED,
        PHASE_SHIFT,
        COMMITTED_ATTACK,
        COMBAT,
        SEARCH,
        PATROL
    }

    /**
     * Reusable zero-allocation input snapshot populated from {@link EmberKnightBlackboard}.
     */
    public static final class AiSnapshot {
        public boolean alive = true;
        public int currentAnimState = 0;
        public boolean staggered = false;
        public boolean phaseShiftNeeded = false;

        public boolean hasTarget = false;
        public boolean canSeeTarget = false;
        public double dist = 999.0;
        public int timeSinceSeenTicks = 0;
        public int searchTicksRemaining = 0;
        public boolean hasSearchGoal = false;

        public boolean inAttackState() {
            return currentAnimState == EmberKnightBossEntity.ANIM_SWORD_CLEAVE
                    || currentAnimState == EmberKnightBossEntity.ANIM_WHIP_LASH
                    || currentAnimState == EmberKnightBossEntity.ANIM_OBSIDIAN_SLAM
                    || currentAnimState == EmberKnightBossEntity.ANIM_CORE_NOVA
                    || currentAnimState == EmberKnightBossEntity.ANIM_POMMEL_SHOVE
                    || currentAnimState == EmberKnightBossEntity.ANIM_SNIFF
                    || currentAnimState == EmberKnightBossEntity.ANIM_FIRESTORM_VORTEX
                    || currentAnimState == EmberKnightBossEntity.ANIM_PARRY_STAGGER;
        }
    }

    public static final float THREAT_SWITCH_HYSTERESIS = 1.30f;

    /** Anti-one-shot ceiling: a single normal blow may never remove more than 14% of boss health. */
    public static final float MAX_SINGLE_HIT_FRACTION = 0.14f;
    /** Staggered or back-weakpoint hits stay rewarding but still cannot delete a phase in one swing. */
    public static final float MAX_WEAKPOINT_HIT_FRACTION = 0.20f;
    public static final float COOP_HEALTH_PER_EXTRA_PLAYER = 0.35f;
    public static final float COOP_HEALTH_MAX_MULT = 2.75f;

    private EmberKnightAiCore() {
    }

    /**
     * Late-game modded weapons can output absurd numbers; a hard per-hit ceiling keeps the fight's
     * telegraph -> punish -> posture loop intact without making the boss feel invulnerable.
     */
    public static float applyBossDamageCap(float incomingDamage, float maxHealth, boolean weakpointOrStaggered) {
        if (incomingDamage <= 0.0f || maxHealth <= 0.0f) {
            return Math.max(0.0f, incomingDamage);
        }
        float fraction = weakpointOrStaggered ? MAX_WEAKPOINT_HIT_FRACTION : MAX_SINGLE_HIT_FRACTION;
        return Math.min(incomingDamage, maxHealth * fraction);
    }

    /** Repeatedly spamming the same attack is punished so fights never become one-move loops. */
    public static float computeComboStalenessMultiplier(int consecutiveRepeats) {
        if (consecutiveRepeats <= 0) {
            return 1.0f;
        }
        return switch (consecutiveRepeats) {
            case 1 -> 0.72f;
            case 2 -> 0.45f;
            default -> 0.25f;
        };
    }

    /** Extra players raise boss health, capped so four-player groups are challenging rather than spongy. */
    public static float computeCoopHealthMultiplier(int activePlayers) {
        if (activePlayers <= 1) {
            return 1.0f;
        }
        return Math.min(COOP_HEALTH_MAX_MULT, 1.0f + COOP_HEALTH_PER_EXTRA_PLAYER * (activePlayers - 1));
    }

    public static float clamp01(float v) {
        return v < 0.0f ? 0.0f : Math.min(1.0f, v);
    }

    public static TopMode decideTopMode(AiSnapshot s) {
        if (!s.alive || s.currentAnimState == EmberKnightBossEntity.ANIM_DEATH) {
            return TopMode.DEAD;
        }
        if (s.currentAnimState == EmberKnightBossEntity.ANIM_INTRO) {
            return TopMode.INTRO;
        }
        if (s.staggered || s.currentAnimState == EmberKnightBossEntity.ANIM_STAGGER) {
            return TopMode.STAGGERED;
        }
        if (s.phaseShiftNeeded || s.currentAnimState == EmberKnightBossEntity.ANIM_PHASE_SHIFT) {
            return TopMode.PHASE_SHIFT;
        }
        if (s.inAttackState()) {
            return TopMode.COMMITTED_ATTACK;
        }
        if (s.hasTarget && (s.canSeeTarget || s.timeSinceSeenTicks < 60 || s.dist <= 8.5)) {
            return TopMode.COMBAT;
        }
        if (s.hasSearchGoal && s.searchTicksRemaining > 0) {
            return TopMode.SEARCH;
        }
        return TopMode.PATROL;
    }

    public static int rageTier(float rageRatio) {
        if (rageRatio >= 0.75f) return 3;
        if (rageRatio >= 0.50f) return 2;
        if (rageRatio >= 0.25f) return 1;
        return 0;
    }

    public static boolean shouldSwitchThreatTarget(float currentThreat, float candidateThreat) {
        if (candidateThreat <= 0.0f) {
            return false;
        }
        if (currentThreat <= 0.01f) {
            return true;
        }
        return candidateThreat >= currentThreat * THREAT_SWITCH_HYSTERESIS;
    }

    private static final int[][] ARENA_MONOLITH_OFFSETS = {
            {14, 0}, {-14, 0}, {0, 14}, {0, -14},
            {10, 10}, {-10, 10}, {10, -10}, {-10, -10}
    };

    public static int findArenaMonolithPillarIndex(
            int anchorX, int anchorY, int anchorZ,
            int brokenX, int brokenY, int brokenZ
    ) {
        if (brokenY < anchorY + 1 || brokenY > anchorY + 6) {
            return -1;
        }
        int relX = brokenX - anchorX;
        int relZ = brokenZ - anchorZ;
        for (int i = 0; i < ARENA_MONOLITH_OFFSETS.length; i++) {
            if (relX == ARENA_MONOLITH_OFFSETS[i][0] && relZ == ARENA_MONOLITH_OFFSETS[i][1]) {
                return i;
            }
        }
        return -1;
    }

    public static boolean isOnArenaMonolithPillar(
            int anchorX, int anchorY, int anchorZ,
            int brokenX, int brokenY, int brokenZ
    ) {
        return findArenaMonolithPillarIndex(anchorX, anchorY, anchorZ, brokenX, brokenY, brokenZ) >= 0;
    }
}
