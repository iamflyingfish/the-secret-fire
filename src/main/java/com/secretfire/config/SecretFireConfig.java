package com.secretfire.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.secretfire.SecretFireMod;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Lightweight user & modpack configuration saved to config/secretfire.json.
 */
public final class SecretFireConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile SecretFireConfig instance = new SecretFireConfig();

    public boolean enableColdMiningPenalty = true;
    public boolean enableOpeningMeteorCameraLock = true;
    public boolean enableCinematicScreenFlashes = true;
    public boolean enableSurfaceAmbientEvents = true;
    public boolean enableBiomeArrivalBanners = true;
    public boolean enableCombatCritFeedback = true;
    /** Title screen backdrop choice; persists across restarts so the menu toggle is never forgotten. */
    public boolean enablePlanet9Panorama = true;
    public int cameraShakePercent = 100;
    public int particleDensityMode = 2; // 2 = High, 1 = Balanced, 0 = Low

    // Balance and modpack settings (missing fields in older JSON files fall back to these defaults)
    public int bossHealthPercent = 100;
    public int bossDamagePercent = 100;
    public boolean enableBossBlockGriefing = true;
    public int planet9GravityPercent = 100; // 0 = plain vanilla gravity
    public int coldSeverityPercent = 100;   // 0 = chill disabled entirely
    public boolean enableOverworldForgeBoost = true;
    public boolean enableDeathRecoveryGrace = true;

    /**
     * Allows Survival players to use the Voxel Morph keybind without Creative mode or an admin command.
     * Off by default so the hidden mechanic never bypasses Planet 9's heavy gravity or conflicts with modpacks.
     */
    public boolean enableSurvivalVoxelMorph = false;

    /**
     * Guide book spoiler policy. Off (default): every recipe, ore, mob and boss is readable from the first page,
     * while the Basalt Tablets and the chapter-by-chapter story unlock as the player finds them. On: all lore is
     * readable immediately, for players replaying the story or reading in a second language.
     */
    public boolean codexUnlockAllLore = false;

    public float getCameraShakeScale() {
        return Math.max(0.0f, Math.min(1.0f, cameraShakePercent / 100.0f));
    }

    public int getParticleDensityMode() {
        return Math.max(0, Math.min(2, particleDensityMode));
    }

    public float getBossHealthScale() {
        return Math.max(50, Math.min(300, bossHealthPercent)) / 100.0f;
    }

    public float getBossDamageScale() {
        return Math.max(50, Math.min(200, bossDamagePercent)) / 100.0f;
    }

    public float getPlanet9GravityScale() {
        return Math.max(0, Math.min(150, planet9GravityPercent)) / 100.0f;
    }

    public float getColdSeverityScale() {
        return Math.max(0, Math.min(200, coldSeverityPercent)) / 100.0f;
    }

    public void sanitize() {
        cameraShakePercent = Math.max(0, Math.min(100, cameraShakePercent));
        particleDensityMode = Math.max(0, Math.min(2, particleDensityMode));
        bossHealthPercent = Math.max(50, Math.min(300, bossHealthPercent));
        bossDamagePercent = Math.max(50, Math.min(200, bossDamagePercent));
        planet9GravityPercent = Math.max(0, Math.min(150, planet9GravityPercent));
        coldSeverityPercent = Math.max(0, Math.min(200, coldSeverityPercent));
    }

    public static SecretFireConfig get() {
        return instance;
    }

    public static void load() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve("secretfire.json");
        try {
            if (Files.exists(configPath)) {
                String json = Files.readString(configPath, StandardCharsets.UTF_8);
                SecretFireConfig loaded = GSON.fromJson(json, SecretFireConfig.class);
                if (loaded != null) {
                    loaded.sanitize();
                    instance = loaded;
                }
            } else {
                save();
            }
        } catch (Exception ex) {
            SecretFireMod.LOGGER.warn("Could not read/write config/secretfire.json, using defaults: {}", ex.getMessage());
            try {
                if (Files.exists(configPath)) {
                    // Keep the player's file: the next save from the config screen would overwrite it.
                    Files.copy(configPath, configPath.resolveSibling("secretfire.json.broken"),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (java.io.IOException ignored) {
                // Nothing more to do; the warning above already names the file.
            }
        }
    }

    public static void save() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve("secretfire.json");
        try {
            instance.sanitize();
            Files.createDirectories(configPath.getParent());
            Files.writeString(configPath, GSON.toJson(instance), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            SecretFireMod.LOGGER.warn("Could not save config/secretfire.json: {}", ex.getMessage());
        }
    }
}
