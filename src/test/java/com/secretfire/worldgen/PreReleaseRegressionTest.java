package com.secretfire.worldgen;

import com.secretfire.config.SecretFireConfig;
import com.secretfire.entity.EmberKnightAiCore;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.world.DeadEarthEnvironmentManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Integration checks verifying Voxel Morph gating, Trial/Rematch rules,
 * 1.42x gravity / -28% mining constants, Watchman/Eldur drop separation,
 * Lockdown Protocol + client tether wiring, Cold Stealth, Crustacean ricochet,
 * co-op victory sync, and Trial chunk-unload safety.
 */
public final class PreReleaseRegressionTest {
    private static final Path SRC = Path.of("src/main/java/com/secretfire");

    private PreReleaseRegressionTest() {
    }

    public static void verify() {
        verifyVoxelMorphGating();
        verifyTrialAndRematch();
        verifyGravityAndColdMining();
        verifyWatchmanAndEldurCanon();
        verifyLockdownAndTetherWiring();
        verifyStealthAndCrustacean();
        verifyCoopAndChunkUnload();
        verifySetTyrantDefeatedBridge();
    }

    private static void verifyVoxelMorphGating() {
        SecretFireConfig defaults = new SecretFireConfig();
        assertTrue(!defaults.enableSurvivalVoxelMorph, "Survival Voxel Morph must default to false");

        String client = read("client/SecretFireClient.java");
        assertTrue(client.contains("key.secretfire.voxel_morph") && !client.contains("InputConstants.KEY_V"),
                "Voxel Morph must not bind KEY_V by default");

        String clientSwarm = read("client/ClientVoxelSwarmState.java");
        assertTrue(clientSwarm.contains("enableSurvivalVoxelMorph") && clientSwarm.contains("player.isCreative()"),
                "Client Voxel Morph keypress must be gated behind Creative or config");

        String serverSwarm = read("world/VoxelFormServer.java");
        assertTrue(serverSwarm.contains("canUseInSurvival") && serverSwarm.contains("setFormFromCommand"),
                "Server Voxel Morph must enforce survival gating and support admin command");
        assertTrue(read("SecretFireMod.java").contains("Commands.literal(\"voxel\")"),
                "/secretfire voxel command must be registered");
    }

    private static void verifyTrialAndRematch() {
        String altar = read("block/AncientAltarBlock.java");
        assertTrue(altar.contains("SecretFireBridge.isTyrantDefeated(player.getUUID().toString())"),
                "Eldur rematch must unlock only after winning the Trial (isTyrantDefeated)");
        assertTrue(!altar.contains("SecretFireBridge.isMainHearthRekindled() || SecretFireBridge.isWatchmanDefeated()"),
                "Sequence break rematch condition must be gone");
        assertTrue(altar.contains("findClearBossSpawn(") && altar.contains("enableOverchargedTier()")
                        && altar.contains("beginSummonIntro()") && altar.contains("hint.secretfire.eldur_no_space"),
                "Eldur rematch must check spawn clearance, show no-space hint, enable Overcharged tier, and play intro");
    }

    private static void verifyGravityAndColdMining() {
        assertTrue(Math.abs(DeadEarthEnvironmentManager.FROZEN_MINING_MULTIPLIER - 0.72f) < 1.0e-5f,
                "Cold mining penalty must be 0.72f (-28%)");
        String env = read("world/DeadEarthEnvironmentManager.java");
        assertTrue(env.contains("DEAD_EARTH_GRAVITY_ID,\n            0.42,") || env.contains("0.42,"),
                "Planet 9 gravity modifier must be +0.42 (1.42x)");
        assertTrue(!env.contains("-62%") && !env.contains("-80%"),
                "Stale mining penalty percentages (-62% / -80%) must be removed");
    }

    private static void verifyWatchmanAndEldurCanon() {
        String watchman = read("entity/FirstWatchmanEntity.java");
        int lootStart = watchman.indexOf("private void dropWatchmanLootCoop");
        int lootEnd = watchman.indexOf("private void enterPetrifiedMonument");
        assertTrue(lootStart > 0 && lootEnd > lootStart, "dropWatchmanLootCoop bounds must exist");
        String watchmanLoot = watchman.substring(lootStart, lootEnd);
        assertTrue(!watchmanLoot.contains("CINDER_GREATSWORD") && !watchmanLoot.contains("ABYSSAL_CORE"),
                "Old Watchman must not drop Eldur's greatsword or abyssal core");
        assertTrue(watchmanLoot.contains("SEAL_EMBLEM") && !watchmanLoot.contains("isWatchmanKilledBeforeTruth()"),
                "Old Watchman must reliably drop Watchman's Seal on both combat and tether routes");

        String eldur = read("entity/EmberKnightBossEntity.java");
        assertTrue(eldur.contains("CINDER_GREATSWORD") && eldur.contains("ABYSSAL_CORE"),
                "Eldur must retain canonical drops");
    }

    private static void verifyLockdownAndTetherWiring() {
        String boss = read("entity/EmberKnightBossEntity.java");
        assertTrue(boss.contains("return this instanceof FirstWatchmanEntity && entityData.get(DATA_LOCKDOWN_PROTOCOL);"),
                "EmberKnightBossEntity must preserve Lockdown Protocol state for Watchman");
        assertTrue(boss.contains("if (this instanceof FirstWatchmanEntity) {\n            tickLockdownProtocol(level);"),
                "Watchman must run tickLockdownProtocol instead of unconditionally resetting Lockdown Protocol");

        String geoModel = read("client/ObsidianColossusGeoModel.java");
        String bossRenderer = read("client/EmberKnightBossRenderer.java");
        assertTrue(geoModel.contains("LOCKDOWN_PROTOCOL") && geoModel.contains("TETHER_ANCHOR_POS"),
                "GeoModel must expose Lockdown Protocol and Tether Anchor tickets");
        assertTrue(bossRenderer.contains("BossHearthTetherRenderer.recordCoreTetherSample("),
                "BossRenderer must feed core_heart samples to BossHearthTetherRenderer");

        String watchman = read("entity/FirstWatchmanEntity.java");
        assertTrue(watchman.contains("isArenaMonolithBlock(") && watchman.contains("isOnArenaMonolithPillar(")
                        && watchman.contains("brokenPillarMask"),
                "Pillar tether breaking must filter to distinct arena monolith/pillar columns");
        assertTrue(!watchman.contains("float estimatedDamage = computeIncomingCombatDamage"),
                "Watchman petrification must evaluate after real invulnerability and mitigation");

        assertTrue(EmberKnightAiCore.isOnArenaMonolithPillar(0, 66, 0, 14, 67, 0),
                "Exact monolith pillar block above floor must be accepted");
        assertTrue(EmberKnightAiCore.isOnArenaMonolithPillar(0, 66, 0, -10, 69, 10),
                "Diagonal monolith pillar block above floor must be accepted");
        assertTrue(!EmberKnightAiCore.isOnArenaMonolithPillar(0, 66, 0, 14, 66, 0),
                "Flush arena floor block at anchor Y must be rejected");
        assertTrue(!EmberKnightAiCore.isOnArenaMonolithPillar(0, 66, 0, 13, 67, 0),
                "Adjacent non-pillar air/block beside pillar must be rejected");
        assertTrue(!EmberKnightAiCore.isOnArenaMonolithPillar(0, 66, 0, 5, 68, 5),
                "Random arena interior block must be rejected");
    }

    private static void verifyStealthAndCrustacean() {
        String thermal = read("world/ThermalFieldManager.java");
        assertTrue(thermal.contains("isColdStealthLanternShuttered("),
                "ThermalFieldManager must account for shuttered Portable Lantern stealth");
        String grid = read("world/SeismicSpatialGridManager.java");
        assertTrue(grid.contains("ThermalFieldManager.isHypothermicStealth(player)"),
                "SeismicSpatialGridManager must respect Cold Stealth");
        String hunter = read("entity/SeismicHunterEntity.java");
        assertTrue(hunter.contains("clearVibrationTarget()"),
                "SeismicHunterEntity must clear player vibration target when player enters Cold Stealth");
        String tick = read("entity/EmberTickEntity.java");
        assertTrue(tick.contains("findNearestThermallyDetectablePlayer("),
                "EmberTickEntity must respect thermal stealth when acquiring targets");

        String crustacean = read("entity/IronSulfideCrustaceanEntity.java");
        assertTrue(crustacean.contains("!isArmorPiercingHit(attacker, source)")
                        && crustacean.contains("computeIncomingFrontDot(source) >= 0.7071"),
                "Crustacean armor ricochet sparks must require frontal non-piercing hits that bounced off armor");
    }

    private static void verifyCoopAndChunkUnload() {
        String exec = read("world/CommandExecutor.java");
        assertTrue(exec.contains("collectCoopRecipients(") && exec.contains("setTyrantDefeated(")
                        && exec.contains("FinaleCreditsPayload"),
                "beginFinale must sync tyrant victory and credits across co-op participants");
        String observer = read("world/FireObserver.java");
        assertTrue(observer.contains("CommandExecutor.isOpenTrial(firePos)")
                        && observer.contains("forceCloseUnloadedTrial("),
                "FireObserver must cleanly close or resolve open trials when chunks unload");
    }

    private static void verifySetTyrantDefeatedBridge() {
        String uuid = "coop-test-player-uuid";
        SecretFireBridge.setTyrantDefeated(uuid, true);
        assertTrue(SecretFireBridge.isTyrantDefeated(uuid),
                "setTyrantDefeated(true) must persist in active core/fallback");
        SecretFireBridge.setTyrantDefeated(uuid, false);
        assertTrue(!SecretFireBridge.isTyrantDefeated(uuid),
                "setTyrantDefeated(false) must clear state cleanly");
    }

    private static String read(String relative) {
        try {
            return com.secretfire.TestText.expand(Files.readString(SRC.resolve(relative), StandardCharsets.UTF_8))
                    .replace("\r\n", "\n");
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read " + relative, ex);
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
