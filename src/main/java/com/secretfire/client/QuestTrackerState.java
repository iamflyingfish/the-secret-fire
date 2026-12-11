package com.secretfire.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.secretfire.network.QuestProgressSyncPayload;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Mth;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Client-side live tracker state shared between EmberCodexScreen (pinning),
 * QuestProgressSyncPayload (live S2C updates), and ActiveQuestHudOverlay (animations/fades).
 * Persists HUD visibility preference and optional pinned node in config/secretfire_quest_hud.json.
 */
public final class QuestTrackerState {
    private static final float COMPLETION_FLASH_DURATION_SEC = 3.0f;
    private static final float COMPLETION_FADE_OUT_WINDOW_SEC = 0.36f;
    private static final float TEXT_FADE_IN_DURATION_SEC = 0.28f;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance()
            .getConfigDir()
            .resolve("secretfire_quest_hud.json");

    private static boolean configLoaded = false;
    private static boolean hudEnabled = true;
    private static String pinnedNodeId = null;

    private static boolean hasInitialSync = false;
    private static QuestTreeCatalog.ProgressSnapshot snapshot = QuestTreeCatalog.ProgressSnapshot.EMPTY;
    private static String displayedNodeId = null;
    private static String completingNodeId = null;
    private static float completionElapsedSec = 0.0f;
    private static float swapFadeAlpha = 1.0f;
    private static boolean fadingInNewTarget = false;
    private static float fadeInElapsedSec = 0.0f;

    private static float masterAlpha = 0.0f;

    private static final class PersistedConfig {
        boolean hudEnabled = true;
        String pinnedNodeId = null;
    }

    private QuestTrackerState() {
    }

    public static void ensureConfigLoaded() {
        if (configLoaded) {
            return;
        }
        configLoaded = true;
        if (!Files.exists(CONFIG_PATH)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(CONFIG_PATH, StandardCharsets.UTF_8)) {
            PersistedConfig loaded = GSON.fromJson(reader, PersistedConfig.class);
            if (loaded != null) {
                hudEnabled = loaded.hudEnabled;
                if (loaded.pinnedNodeId != null && !loaded.pinnedNodeId.isBlank()
                        && QuestTreeCatalog.findById(loaded.pinnedNodeId) != null) {
                    pinnedNodeId = loaded.pinnedNodeId;
                } else {
                    pinnedNodeId = null;
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void saveConfig() {
        ensureConfigLoaded();
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            PersistedConfig cfg = new PersistedConfig();
            cfg.hudEnabled = hudEnabled;
            cfg.pinnedNodeId = pinnedNodeId;
            try (Writer writer = Files.newBufferedWriter(CONFIG_PATH, StandardCharsets.UTF_8)) {
                GSON.toJson(cfg, writer);
            }
        } catch (Exception ignored) {
        }
    }

    public static void resetSession() {
        CosmicHudOverlay.resetChapterBanner();
        hasInitialSync = false;
        snapshot = QuestTreeCatalog.ProgressSnapshot.EMPTY;
        displayedNodeId = null;
        completingNodeId = null;
        completionElapsedSec = 0.0f;
        swapFadeAlpha = 1.0f;
        fadingInNewTarget = false;
        fadeInElapsedSec = 0.0f;
        masterAlpha = 0.0f;
    }

    public static boolean isHudEnabled() {
        ensureConfigLoaded();
        return hudEnabled;
    }

    public static boolean toggleHudEnabled() {
        ensureConfigLoaded();
        hudEnabled = !hudEnabled;
        saveConfig();
        return hudEnabled;
    }

    public static String getPinnedNodeId() {
        ensureConfigLoaded();
        return pinnedNodeId;
    }

    public static boolean isNodePinned(String nodeId) {
        ensureConfigLoaded();
        return nodeId != null && nodeId.equals(pinnedNodeId);
    }

    public static boolean togglePinNode(String nodeId) {
        ensureConfigLoaded();
        if (nodeId == null || QuestTreeCatalog.findById(nodeId) == null) {
            return false;
        }
        if (nodeId.equals(pinnedNodeId)) {
            pinnedNodeId = null;
            saveConfig();
            if (completingNodeId == null) {
                displayedNodeId = resolveDesiredTargetId();
                triggerFadeIn();
            }
            return false;
        }
        pinnedNodeId = nodeId;
        if (!hudEnabled) {
            hudEnabled = true;
        }
        saveConfig();
        completingNodeId = null;
        completionElapsedSec = 0.0f;
        displayedNodeId = pinnedNodeId;
        triggerFadeIn();
        return true;
    }

    public static void unpinIfMatching(String nodeId) {
        ensureConfigLoaded();
        if (nodeId != null && nodeId.equals(pinnedNodeId)) {
            pinnedNodeId = null;
            saveConfig();
        }
    }

    public static QuestTreeCatalog.ProgressSnapshot getSnapshot() {
        return snapshot;
    }

    public static void syncFromServer(QuestProgressSyncPayload payload) {
        if (payload == null) {
            return;
        }
        applySnapshot(new QuestTreeCatalog.ProgressSnapshot(
                payload.progressMask(),
                payload.discoveredTabletsCount(),
                payload.surfaceHearthsCount(),
                payload.rekindledCount(),
                payload.tyrantDefeated(),
                payload.hasGrace(),
                payload.mainHearthRekindled(),
                payload.unlockedRecordsAny(),
                payload.chapterOneStarted()
        ));
    }

    public static void syncFromCodex(
            int progressMask,
            int discoveredTabletsCount,
            int surfaceHearthsCount,
            int rekindledCount,
            boolean tyrantDefeated,
            boolean hasGrace,
            boolean mainHearthRekindled,
            boolean unlockedRecordsAny,
            boolean chapterOneStarted
    ) {
        applySnapshot(new QuestTreeCatalog.ProgressSnapshot(
                progressMask,
                discoveredTabletsCount,
                surfaceHearthsCount,
                rekindledCount,
                tyrantDefeated,
                hasGrace,
                mainHearthRekindled,
                unlockedRecordsAny,
                chapterOneStarted
        ));
    }

    private static void applySnapshot(QuestTreeCatalog.ProgressSnapshot nextSnapshot) {
        ensureConfigLoaded();
        QuestTreeCatalog.ProgressSnapshot prev = snapshot;
        snapshot = nextSnapshot;

        // First server sync after join/reconnect snaps cleanly without fake celebration
        if (!hasInitialSync) {
            hasInitialSync = true;
            if (pinnedNodeId != null) {
                QuestTreeCatalog.QuestNode pinned = QuestTreeCatalog.findById(pinnedNodeId);
                if (pinned == null || QuestTreeCatalog.isNodeDone(pinned, snapshot)) {
                    pinnedNodeId = null;
                    saveConfig();
                }
            }
            displayedNodeId = resolveDesiredTargetId();
            completingNodeId = null;
            completionElapsedSec = 0.0f;
            swapFadeAlpha = 1.0f;
            return;
        }

        // Release stale pin if completed, triggering 3-second completion flash if it was displayed
        String activeId = completingNodeId != null ? completingNodeId : displayedNodeId;
        if (activeId != null && completingNodeId == null) {
            QuestTreeCatalog.QuestNode activeNode = QuestTreeCatalog.findById(activeId);
            boolean wasDone = QuestTreeCatalog.isNodeDone(activeNode, prev);
            boolean nowDone = QuestTreeCatalog.isNodeDone(activeNode, snapshot);
            if (!wasDone && nowDone) {
                completingNodeId = activeId;
                completionElapsedSec = 0.0f;
                swapFadeAlpha = 1.0f;
                fadingInNewTarget = false;
                if (activeId.equals(pinnedNodeId)) {
                    pinnedNodeId = null;
                    saveConfig();
                }
                return;
            }
        }

        // If pinned quest completed outside direct view, release pin
        if (pinnedNodeId != null) {
            QuestTreeCatalog.QuestNode pinned = QuestTreeCatalog.findById(pinnedNodeId);
            if (pinned == null || QuestTreeCatalog.isNodeDone(pinned, snapshot)) {
                pinnedNodeId = null;
                saveConfig();
            }
        }

        if (completingNodeId == null) {
            String desired = resolveDesiredTargetId();
            if ((desired == null && displayedNodeId != null)
                    || (desired != null && !desired.equals(displayedNodeId))) {
                displayedNodeId = desired;
                if (desired != null) {
                    triggerFadeIn();
                }
            }
        }
    }

    private static void triggerFadeIn() {
        fadingInNewTarget = true;
        fadeInElapsedSec = 0.0f;
        swapFadeAlpha = 0.0f;
    }

    private static String resolveDesiredTargetId() {
        if (!snapshot.chapterOneStarted()) {
            return null;
        }
        if (pinnedNodeId != null) {
            QuestTreeCatalog.QuestNode pinned = QuestTreeCatalog.findById(pinnedNodeId);
            if (pinned != null && !QuestTreeCatalog.isNodeDone(pinned, snapshot)) {
                return pinned.id();
            }
        }
        int nextIdx = QuestTreeCatalog.computeNextAutoMainIndex(snapshot);
        if (nextIdx >= 0) {
            return QuestTreeCatalog.getNodes().get(nextIdx).id();
        }
        return null;
    }

    public static void updateAnimations(float dt, boolean allowVisible) {
        ensureConfigLoaded();

        // Advance 3-second gold completion state even if temporarily hidden by screen/boss
        if (completingNodeId != null) {
            completionElapsedSec += dt;
            float fadeOutStart = COMPLETION_FLASH_DURATION_SEC - COMPLETION_FADE_OUT_WINDOW_SEC;
            if (completionElapsedSec >= COMPLETION_FLASH_DURATION_SEC) {
                completingNodeId = null;
                completionElapsedSec = 0.0f;
                displayedNodeId = resolveDesiredTargetId();
                if (displayedNodeId != null) {
                    triggerFadeIn();
                } else {
                    swapFadeAlpha = 0.0f;
                }
            } else if (completionElapsedSec > fadeOutStart) {
                float p = (completionElapsedSec - fadeOutStart) / COMPLETION_FADE_OUT_WINDOW_SEC;
                swapFadeAlpha = Mth.clamp(1.0f - smoothStep(p), 0.0f, 1.0f);
            } else {
                swapFadeAlpha = 1.0f;
            }
        } else if (fadingInNewTarget) {
            fadeInElapsedSec += dt;
            float p = Mth.clamp(fadeInElapsedSec / TEXT_FADE_IN_DURATION_SEC, 0.0f, 1.0f);
            swapFadeAlpha = easeOutCubic(p);
            if (p >= 1.0f) {
                fadingInNewTarget = false;
                swapFadeAlpha = 1.0f;
            }
        } else {
            swapFadeAlpha = 1.0f;
        }

        boolean hasActiveContent = hasInitialSync && (completingNodeId != null || displayedNodeId != null);
        float targetAlpha = (allowVisible && hudEnabled && hasActiveContent) ? 1.0f : 0.0f;
        float rate = targetAlpha > masterAlpha ? 7.5f : 5.5f;
        float step = Mth.clamp(dt * rate, 0.0f, 1.0f);
        masterAlpha = Mth.lerp(step, masterAlpha, targetAlpha);
        if (Math.abs(masterAlpha - targetAlpha) < 0.005f) {
            masterAlpha = targetAlpha;
        }
    }

    public static float getMasterAlpha() {
        return masterAlpha;
    }

    public static float getSwapFadeAlpha() {
        return swapFadeAlpha;
    }

    public static boolean isShowingCompletionFlash() {
        return completingNodeId != null;
    }

    public static float getCompletionProgress() {
        if (completingNodeId == null) {
            return 0.0f;
        }
        return Mth.clamp(completionElapsedSec / COMPLETION_FLASH_DURATION_SEC, 0.0f, 1.0f);
    }

    public static QuestTreeCatalog.QuestNode getCurrentRenderNode() {
        String id = completingNodeId != null ? completingNodeId : displayedNodeId;
        return QuestTreeCatalog.findById(id);
    }

    private static float easeOutCubic(float t) {
        float u = 1.0f - Mth.clamp(t, 0.0f, 1.0f);
        return 1.0f - (u * u * u);
    }

    private static float smoothStep(float t) {
        float x = Mth.clamp(t, 0.0f, 1.0f);
        return x * x * (3.0f - 2.0f * x);
    }
}
