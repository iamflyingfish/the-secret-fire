package com.secretfire.entity;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.secretfire.SecretFireMod;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Data-driven JSON boss stats and conditional attack combo graph registry
 * loading {@code data/secretfire/bosses/*.json} with runtime hot-reload support.
 */
public final class BossCombatGraphRegistry {
    public record BossStats(
            double maxHealth,
            double moveSpeed,
            float turnRateDeg,
            float frontArmorReduction,
            float exposedWeakspotMultiplier,
            String footstepSound,
            int[] footstepFrames,
            float shockwaveRadius
    ) {
        public static final BossStats DEFAULT_ELDUR = new BossStats(
                350.0, 0.215, 5.5f, 0.75f, 2.0f,
                "secretfire:boss_step", new int[]{4, 16}, 4.5f
        );
    }

    public record AttackNode(
            String id,
            String animation,
            int durationTicks,
            int windupEnd,
            int strikeStart,
            int strikeEnd,
            double forwardImpulse,
            String hitboxBone,
            double hitboxRadius,
            float damageMultiplier,
            float cameraShake,
            int trailColor,
            String onHitNext,
            int onMissRecoveryTicks,
            String windupSound,
            String strikeSound,
            String weakspotHitSound,
            float shockwaveRadius
    ) {
        public int strikeSpan() {
            return Math.max(1, strikeEnd - windupEnd);
        }

        public int baseRecoveryTicks() {
            return Math.max(4, durationTicks - strikeEnd);
        }
    }

    public record BossDefinition(
            String id,
            BossStats stats,
            Map<String, AttackNode> attacks
    ) {
        public AttackNode getAttack(String attackId) {
            if (attackId == null || attackId.isEmpty()) {
                return null;
            }
            return attacks.get(attackId);
        }
    }

    private static final Map<String, BossDefinition> DEFINITIONS = new ConcurrentHashMap<>();
    private static volatile boolean initialized = false;

    private BossCombatGraphRegistry() {
    }

    public static void ensureLoaded() {
        if (!initialized) {
            synchronized (BossCombatGraphRegistry.class) {
                if (!initialized) {
                    loadFromClasspathFallback();
                    loadFromWorkspaceDiskIfPresent();
                    initialized = true;
                }
            }
        }
    }

    public static BossDefinition get(String bossId) {
        ensureLoaded();
        if (bossId == null || bossId.isEmpty()) {
            return null;
        }
        return DEFINITIONS.get(bossId);
    }

    public static BossDefinition getOrDefault(String bossId) {
        BossDefinition def = get(bossId);
        if (def != null) {
            return def;
        }
        return DEFINITIONS.getOrDefault("eldur", new BossDefinition("eldur", BossStats.DEFAULT_ELDUR, Collections.emptyMap()));
    }

    public static int reloadFromServer(MinecraftServer server) {
        Map<String, BossDefinition> loaded = new ConcurrentHashMap<>();
        loadIntoMapFromClasspath(loaded);
        if (server != null) {
            loadIntoMapFromResourceManager(server.getResourceManager(), loaded);
        }
        loadIntoMapFromWorkspaceDisk(loaded);
        if (!loaded.isEmpty()) {
            DEFINITIONS.clear();
            DEFINITIONS.putAll(loaded);
            initialized = true;
        }
        return DEFINITIONS.size();
    }

    private static void loadFromClasspathFallback() {
        Map<String, BossDefinition> loaded = new ConcurrentHashMap<>();
        loadIntoMapFromClasspath(loaded);
        DEFINITIONS.putAll(loaded);
    }

    private static void loadFromWorkspaceDiskIfPresent() {
        loadIntoMapFromWorkspaceDisk(DEFINITIONS);
    }

    private static void loadIntoMapFromClasspath(Map<String, BossDefinition> out) {
        String[] builtins = {
                "/data/secretfire/bosses/eldur.json",
                "/data/secretfire/bosses/first_watchman.json",
                "/data/secretfire/bosses/iron_sulfide_crustacean.json",
                "/data/secretfire/bosses/seismic_hunter.json",
                "/data/secretfire/bosses/basalt_back.json",
                "/data/secretfire/bosses/ember_tick.json"
        };
        for (String path : builtins) {
            try (InputStream is = BossCombatGraphRegistry.class.getResourceAsStream(path)) {
                if (is == null) {
                    continue;
                }
                try (Reader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                    BossDefinition def = parseJson(JsonParser.parseReader(reader).getAsJsonObject());
                    if (def != null) {
                        out.put(def.id(), def);
                    }
                }
            } catch (Exception e) {
                SecretFireMod.LOGGER.warn("Failed to read builtin boss combat graph {}: {}", path, e.getMessage());
            }
        }
    }

    private static void loadIntoMapFromResourceManager(ResourceManager manager, Map<String, BossDefinition> out) {
        if (manager == null) {
            return;
        }
        try {
            Map<Identifier, Resource> resources = manager.listResources(
                    "bosses",
                    id -> SecretFireMod.MOD_ID.equals(id.getNamespace()) && id.getPath().endsWith(".json")
            );
            for (Map.Entry<Identifier, Resource> entry : resources.entrySet()) {
                try (Reader reader = entry.getValue().openAsReader()) {
                    BossDefinition def = parseJson(JsonParser.parseReader(reader).getAsJsonObject());
                    if (def != null) {
                        out.put(def.id(), def);
                    }
                } catch (Exception e) {
                    SecretFireMod.LOGGER.warn("Failed to parse boss resource {}: {}", entry.getKey(), e.getMessage());
                }
            }
        } catch (Exception e) {
            SecretFireMod.LOGGER.warn("Failed to scan resource manager for boss definitions: {}", e.getMessage());
        }
    }

    private static void loadIntoMapFromWorkspaceDisk(Map<String, BossDefinition> out) {
        Path devBossDir = Paths.get("src", "main", "resources", "data", "secretfire", "bosses");
        if (!Files.isDirectory(devBossDir)) {
            return;
        }
        try (Stream<Path> files = Files.list(devBossDir)) {
            files.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json"))
                    .forEach(p -> {
                        try (Reader reader = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                            BossDefinition def = parseJson(JsonParser.parseReader(reader).getAsJsonObject());
                            if (def != null) {
                                out.put(def.id(), def);
                            }
                        } catch (Exception e) {
                            SecretFireMod.LOGGER.warn("Failed to parse disk boss file {}: {}", p, e.getMessage());
                        }
                    });
        } catch (Exception e) {
            SecretFireMod.LOGGER.warn("Failed to scan disk boss folder: {}", e.getMessage());
        }
    }

    private static BossDefinition parseJson(JsonObject root) {
        if (root == null || !root.has("id")) {
            return null;
        }
        String id = root.get("id").getAsString().trim();
        if (id.isEmpty()) {
            return null;
        }

        BossStats stats = BossStats.DEFAULT_ELDUR;
        if (root.has("stats") && root.get("stats").isJsonObject()) {
            JsonObject s = root.getAsJsonObject("stats");
            double maxHealth = getDouble(s, "max_health", BossStats.DEFAULT_ELDUR.maxHealth());
            double moveSpeed = getDouble(s, "move_speed", BossStats.DEFAULT_ELDUR.moveSpeed());
            float turnRate = Mth.clamp(getFloat(s, "turn_rate_deg", BossStats.DEFAULT_ELDUR.turnRateDeg()), 1.0f, 30.0f);
            float armorRed = Mth.clamp(getFloat(s, "front_armor_reduction", BossStats.DEFAULT_ELDUR.frontArmorReduction()), 0.0f, 0.95f);
            float weakMult = Mth.clamp(getFloat(s, "exposed_weakspot_multiplier", BossStats.DEFAULT_ELDUR.exposedWeakspotMultiplier()), 1.0f, 5.0f);
            String stepSound = getString(s, "footstep_sound", BossStats.DEFAULT_ELDUR.footstepSound());
            int[] stepFrames = parseIntArray(s, "footstep_frames", BossStats.DEFAULT_ELDUR.footstepFrames());
            float shockR = Mth.clamp(getFloat(s, "shockwave_radius", 4.5f), 2.0f, 6.0f);
            stats = new BossStats(maxHealth, moveSpeed, turnRate, armorRed, weakMult, stepSound, stepFrames, shockR);
        }

        Map<String, AttackNode> attacks = new LinkedHashMap<>();
        if (root.has("attacks") && root.get("attacks").isJsonArray()) {
            JsonArray arr = root.getAsJsonArray("attacks");
            for (JsonElement elem : arr) {
                if (!elem.isJsonObject()) {
                    continue;
                }
                JsonObject a = elem.getAsJsonObject();
                String attackId = getString(a, "id", "");
                if (attackId.isEmpty()) {
                    continue;
                }
                int windupEnd = Math.max(1, getInt(a, "windup_end", 14));
                int strikeStart = Math.max(windupEnd + 1, getInt(a, "strike_start", windupEnd + 1));
                int strikeEnd = Math.max(strikeStart, getInt(a, "strike_end", strikeStart + 3));
                int duration = Math.max(strikeEnd + 2, getInt(a, "duration_ticks", strikeEnd + 12));

                AttackNode node = new AttackNode(
                        attackId,
                        getString(a, "animation", attackId),
                        duration,
                        windupEnd,
                        strikeStart,
                        strikeEnd,
                        getDouble(a, "forward_impulse", 0.0),
                        getString(a, "hitbox_bone", "weapon_tip"),
                        Math.max(0.25, getDouble(a, "hitbox_radius", 1.15)),
                        Math.max(0.1f, getFloat(a, "damage_multiplier", 1.0f)),
                        Math.max(0.0f, getFloat(a, "camera_shake", 0.35f)),
                        parseTrailColor(a, "trail_color", 0xFFFF8C24),
                        getString(a, "on_hit_next", ""),
                        Math.max(0, getInt(a, "on_miss_recovery_ticks", Math.max(4, duration - strikeEnd))),
                        getString(a, "windup_sound", "secretfire:hatch_seal"),
                        getString(a, "strike_sound", "secretfire:boss_cleave"),
                        getString(a, "weakspot_hit_sound", "secretfire:cryo_crystal_chime"),
                        Math.max(0.0f, getFloat(a, "shockwave_radius", 0.0f))
                );
                attacks.put(attackId, node);
            }
        }

        return new BossDefinition(id, stats, Collections.unmodifiableMap(attacks));
    }

    private static int[] parseIntArray(JsonObject obj, String key, int[] fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonArray()) {
            return fallback;
        }
        JsonArray arr = obj.getAsJsonArray(key);
        int[] out = new int[arr.size()];
        for (int i = 0; i < arr.size(); i++) {
            out[i] = Math.max(0, arr.get(i).getAsInt());
        }
        return out.length > 0 ? out : fallback;
    }

    private static int parseTrailColor(JsonObject obj, String key, int defRgb) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return defRgb;
        }
        JsonElement el = obj.get(key);
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
            return el.getAsInt();
        }
        String raw = el.getAsString().trim();
        if (raw.isEmpty()) {
            return defRgb;
        }
        try {
            if (raw.startsWith("#")) {
                return (int) (0xFF000000L | Long.parseLong(raw.substring(1), 16));
            }
            if (raw.startsWith("0x") || raw.startsWith("0X")) {
                return (int) (0xFF000000L | Long.parseLong(raw.substring(2), 16));
            }
            return (int) (0xFF000000L | Long.parseLong(raw, 16));
        } catch (NumberFormatException ignored) {
            return defRgb;
        }
    }

    private static String getString(JsonObject obj, String key, String def) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : def;
    }

    private static int getInt(JsonObject obj, String key, int def) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsInt() : def;
    }

    private static float getFloat(JsonObject obj, String key, float def) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsFloat() : def;
    }

    private static double getDouble(JsonObject obj, String key, double def) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsDouble() : def;
    }
}
