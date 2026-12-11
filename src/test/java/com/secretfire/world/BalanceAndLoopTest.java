package com.secretfire.world;

import com.secretfire.config.SecretFireConfig;

import java.util.UUID;

/**
 * Balance and loop checks: the modpack knobs must stay inside their declared ranges no matter
 * what a hand-edited JSON file says, and the five-minute death-recovery grace must be grantable,
 * expirable and single-use.
 */
public final class BalanceAndLoopTest {
    private BalanceAndLoopTest() {
    }

    public static void verify() {
        verifyConfigClamping();
        verifyDeathRecoveryGraceLifecycle();
    }

    private static void verifyConfigClamping() {
        SecretFireConfig cfg = new SecretFireConfig();

        cfg.bossHealthPercent = -20;
        check(cfg.getBossHealthScale() == 0.50f, "Boss health clamps up to 50%");
        cfg.bossHealthPercent = 900;
        check(cfg.getBossHealthScale() == 3.00f, "Boss health clamps down to 300%");
        cfg.bossHealthPercent = 100;
        check(cfg.getBossHealthScale() == 1.00f, "Boss health default is untouched");

        cfg.bossDamagePercent = 0;
        check(cfg.getBossDamageScale() == 0.50f, "Boss damage clamps up to 50%");
        cfg.bossDamagePercent = 500;
        check(cfg.getBossDamageScale() == 2.00f, "Boss damage clamps down to 200%");

        cfg.planet9GravityPercent = -10;
        check(cfg.getPlanet9GravityScale() == 0.0f, "Gravity floor is vanilla-derived zero, never negative");
        cfg.planet9GravityPercent = 150;
        check(cfg.getPlanet9GravityScale() == 1.50f, "Gravity ceiling is 150%");
        cfg.planet9GravityPercent = 0;
        check(cfg.getPlanet9GravityScale() == 0.0f, "Gravity 0% disables the heavy pull");

        cfg.coldSeverityPercent = -5;
        check(cfg.getColdSeverityScale() == 0.0f, "Cold floor is zero");
        cfg.coldSeverityPercent = 999;
        check(cfg.getColdSeverityScale() == 2.00f, "Cold ceiling is 200%");
        cfg.coldSeverityPercent = 100;
        check(cfg.getColdSeverityScale() == 1.00f, "Cold default is untouched");

        check(cfg.enableOverworldForgeBoost, "Forge boost ships enabled for the living-hearth loop");
        check(cfg.enableDeathRecoveryGrace, "Death grace ships enabled for returning players");
        check(cfg.enableBossBlockGriefing, "Boss griefing ships enabled like vanilla mobs");
    }

    private static void verifyDeathRecoveryGraceLifecycle() {
        UUID player = UUID.nameUUIDFromBytes("grace-period-test".getBytes());
        long now = 1_000_000L;

        check(!AscensionTransitionManager.hasDeathRecoveryGrace(player, now), "No grace before dying");
        check(!AscensionTransitionManager.consumeDeathRecoveryGrace(player), "Nothing to consume before dying");

        AscensionTransitionManager.grantDeathRecoveryGrace(player, now);
        check(AscensionTransitionManager.hasDeathRecoveryGrace(player, now), "Grace is active immediately");
        check(AscensionTransitionManager.hasDeathRecoveryGrace(player, now + 5_999L), "Grace lasts the full five minutes");
        check(!AscensionTransitionManager.hasDeathRecoveryGrace(player, now + AscensionTransitionManager.DEATH_RECOVERY_GRACE_TICKS),
                "Grace expires exactly at its deadline");

        AscensionTransitionManager.grantDeathRecoveryGrace(player, now);
        check(AscensionTransitionManager.consumeDeathRecoveryGrace(player), "First return trip consumes the grace");
        check(!AscensionTransitionManager.consumeDeathRecoveryGrace(player), "Grace is single use");
        check(!AscensionTransitionManager.hasDeathRecoveryGrace(player, now), "Consumed grace no longer counts");

        AscensionTransitionManager.grantDeathRecoveryGrace(player, now);
        AscensionTransitionManager.clearDeathRecoveryGrace(player);
        check(!AscensionTransitionManager.hasDeathRecoveryGrace(player, now), "Explicit clear removes the grace");
        check(AscensionTransitionManager.DEATH_RECOVERY_GRACE_TICKS == 6000L, "Five real minutes at 20 TPS");

        check(!AscensionTransitionManager.hasDeathRecoveryGrace(null, now), "Null UUID is always safe");
        check(!AscensionTransitionManager.consumeDeathRecoveryGrace(null), "Null consume is always safe");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("BalanceAndLoopTest failed: " + message);
        }
    }
}
