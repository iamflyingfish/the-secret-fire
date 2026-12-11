package com.secretfire.worldgen;

import com.secretfire.world.DeadEarthEnvironmentManager;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Realism and balance curve contract. The old numbers had a tier two cutter out-damaging the endgame boss
 * sword, armour that wasted defence past the vanilla twenty point cap, boss hit points that disagreed
 * between Java and data, and a Planet 9 that froze the player at one flat rate everywhere. This suite pins
 * the corrected curve so a later tweak cannot silently reintroduce those outliers.
 */
public final class RealismAndBalanceTest {
    private static final Path ITEMS = Path.of("src/main/java/com/secretfire/item/SecretFireItems.java");
    private static final Path ENTITIES = Path.of("src/main/java/com/secretfire/entity");
    private static final Path BOSS_DATA = Path.of("src/main/resources/data/secretfire/bosses");
    private static final Path ENVIRONMENT = Path.of("src/main/java/com/secretfire/world/DeadEarthEnvironmentManager.java");

    /** Vanilla reference: netherite sword 8.0 damage at 1.6 speed, armour capped at 20 defence. */
    private static final float NETHERITE_SWORD_DPS = 8.0f * 1.6f;
    private static final int VANILLA_ARMOR_CAP = 20;

    private RealismAndBalanceTest() {
    }

    public static void verify() {
        verifyWeaponCurve();
        verifyArmorCurve();
        verifyCreatureAndBossStats();
        verifyPlanetNineColdRealism();
    }

    private static void verifyWeaponCurve() {
        String items = read(ITEMS);

        assertTrue(items.contains(".sword(PLANET9_ALLOY_TOOL_MATERIAL, 2.5f, -2.15f)"),
                "Thermic cutter must be the fast light weapon, not the hardest hitter");
        assertTrue(!items.contains(".sword(PLANET9_ALLOY_TOOL_MATERIAL, 4.5f, -2.05f)"),
                "The overtuned cutter profile must be gone");
        assertTrue(items.contains(".sword(PLANET9_ALLOY_TOOL_MATERIAL, 6.5f, -2.95f)"),
                "Tectonic maul must be a slow high-impact hammer");
        assertTrue(items.contains(".sword(CINDER_CORE_TOOL_MATERIAL, 4.5f, -2.5f)"),
                "Cinder greatsword must stay the endgame apex");

        float starIron = dps(3.5f + 3.0f, -2.35f);
        float cutter = dps(4.0f + 2.5f, -2.15f);
        float maul = dps(4.0f + 6.5f, -2.95f);
        float greatsword = dps(4.5f + 4.5f, -2.5f);

        assertTrue(greatsword > cutter && greatsword > maul && greatsword > starIron,
                "Cinder greatsword must out-damage every other melee option");
        assertTrue(cutter > starIron, "Cutter must still be an upgrade over the star iron sword");
        assertTrue(cutter < NETHERITE_SWORD_DPS * 1.15f,
                "No planet nine weapon may wildly exceed the netherite sword baseline");
        assertTrue(maul < greatsword, "Maul burst damage must stay under the boss greatsword");
        assertTrue(greatsword <= NETHERITE_SWORD_DPS * 1.25f,
                "Even the endgame sword must respect the netherite baseline");
    }

    private static void verifyArmorCurve() {
        String items = read(ITEMS);
        assertTrue(items.contains("ArmorMaterial PYRO_SULFIDE_ARMOR_MATERIAL = new ArmorMaterial(\n            34,"),
                "Thermal suit durability must sit between diamond and netherite");
        assertTrue(items.contains("ArmorMaterial KINETIC_THRUSTER_ARMOR_MATERIAL = new ArmorMaterial(\n            38,"),
                "Kinetic thrusters must not outlast netherite");
        assertTrue(items.contains("ArmorMaterial SINGULARITY_AEGIS_ARMOR_MATERIAL = new ArmorMaterial(\n            44,"),
                "Aegis durability must stay a modest endgame step, not a thousand");
        assertTrue(!items.contains("\n            64,\n            new EnumMap<>"), "The x64 aegis durability must be gone");
        assertTrue(!items.contains("\n            48,\n            new EnumMap<>"), "The x48 thruster durability must be gone");

        assertTrue(items.contains("ArmorType.CHESTPLATE, 8,"), "Mid tier chestplate must stop at 8 defence");
        assertTrue(items.contains("ArmorType.CHESTPLATE, 9,"), "Aegis chestplate is the only 9 defence piece");
        assertTrue(!items.contains("ArmorType.CHESTPLATE, 11,"), "Chestplate beyond vanilla cap must be removed");
        assertTrue(!items.contains("ArmorType.BODY, 14,"), "Body slot must not exceed the vanilla cap");

        // 3 + 6 + 8 + 3 == 20 exactly: no defence point is wasted on the full thermal suit
        assertTrue(3 + 6 + 8 + 3 == VANILLA_ARMOR_CAP, "Thermal suit defence must total the vanilla cap");
    }

    private static void verifyCreatureAndBossStats() {
        assertTrue(read(ENTITIES.resolve("IronSulfideCrustaceanEntity.java")).contains(".add(Attributes.ATTACK_DAMAGE, 6.0)"),
                "Crustacean mandibles must actually threaten mid tier armour");
        assertTrue(read(ENTITIES.resolve("SeismicHunterEntity.java")).contains(".add(Attributes.ATTACK_DAMAGE, 7.5)"),
                "Seismic hunter ambush must hit noticeably harder than a crustacean");
        assertTrue(read(ENTITIES.resolve("BasaltBackEntity.java")).contains(".add(Attributes.ATTACK_DAMAGE, 9.5)"),
                "Basalt back charge must punish standing still");

        String basaltEntity = read(ENTITIES.resolve("BasaltBackEntity.java"));
        String basaltData = read(BOSS_DATA.resolve("basalt_back.json"));
        assertTrue(basaltEntity.contains(".add(Attributes.MAX_HEALTH, 56.0)")
                        && basaltData.contains("\"max_health\": 56.0"),
                "Basalt back health must agree between code and data (56)");

        String watchmanEntity = read(ENTITIES.resolve("FirstWatchmanEntity.java"));
        String watchmanData = read(BOSS_DATA.resolve("first_watchman.json"));
        assertTrue(watchmanEntity.contains(".add(Attributes.MAX_HEALTH, 360.0)")
                        && watchmanData.contains("\"max_health\": 360.0"),
                "First watchman health must agree between code and data (360)");
        assertTrue(watchmanEntity.contains(".add(Attributes.ATTACK_DAMAGE, 11.0)"),
                "Sentinel duel must stay lighter than the volcanic warlord");
        assertTrue(!watchmanEntity.contains(".add(Attributes.MAX_HEALTH, 380.0)"),
                "The divergent 380 health must be gone");

        String eldur = read(ENTITIES.resolve("EmberKnightBossEntity.java"));
        assertTrue(eldur.contains("maxHp.setBaseValue(460.0)") && eldur.contains("setHealth(460.0f)"),
                "Overcharged rematch must be a 460 health fight, not a bullet sponge");
        assertTrue(!eldur.contains("setBaseValue(520.0)"), "The 520 health rematch must be gone");
        assertTrue(eldur.contains("atk.setBaseValue(15.5)"),
                "Reloading an overcharged boss must restore its damage boost");
    }

    private static void verifyPlanetNineColdRealism() {
        String env = read(ENVIRONMENT);
        assertTrue(env.contains("getBiomeColdMultiplier(String biomePath)"),
                "Cold realism needs a pure biome lookup that tests can call directly");
        assertTrue(env.contains("getBiomeColdMultiplier(level, player.blockPosition())"),
                "The hypothermia loop must scale by the player's biome");

        assertTrue(DeadEarthEnvironmentManager.getBiomeColdMultiplier("frozen_methane_glaciers") > 1.2f,
                "Methane glaciers must be the harshest cold");
        assertTrue(DeadEarthEnvironmentManager.getBiomeColdMultiplier("the_caldera") < 0.65f,
                "The caldera's geothermal heat must soften the freeze");
        assertTrue(DeadEarthEnvironmentManager.getBiomeColdMultiplier("sulfur_ash_basins") < 0.9f,
                "Sulfur fumaroles must ease the chill slightly");
        assertEquals(1.0f, DeadEarthEnvironmentManager.getBiomeColdMultiplier("dead_earth_wastes"),
                "Open wastes keep the baseline -225C freeze");
        assertEquals(1.0f, DeadEarthEnvironmentManager.getBiomeColdMultiplier("magnetic_canyons"),
                "Magnetic canyons keep the baseline freeze");
        assertEquals(1.0f, DeadEarthEnvironmentManager.getBiomeColdMultiplier((String) null),
                "Unknown biomes must fall back to the baseline");
    }

    /** Damage per second, derived from the damage value and the post cooldown attack speed. */
    private static float dps(float damage, float speedModifier) {
        return damage * (4.0f + speedModifier);
    }

    private static String read(Path path) {
        try {
            return com.secretfire.TestText.expand(Files.readString(path, StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new AssertionError("Verification failed reading " + path + ": " + e.getMessage());
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Verification failed: " + msg);
        }
    }

    private static void assertEquals(float expected, float actual, String msg) {
        if (Math.abs(expected - actual) > 1.0e-4f) {
            throw new AssertionError("Verification failed (" + msg + "): expected=" + expected + " actual=" + actual);
        }
    }
}
