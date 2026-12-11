package com.secretfire.client;

import com.secretfire.client.gfx.GfxBridge;

import com.secretfire.network.CosmicVisionActionPayload;
import com.secretfire.network.StartCosmicVisionPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Client-side controller for the 5-scene cinematic Cosmic Vision journey:
 * 1 (0-5s): Absolute Void & First Spark
 * 2 (5-12s): Cosmic Birth & Rushing Layered Nebulae
 * 3 (12-18s): Milky Way Spiral Dive & Colossal Sun (with FOV warp)
 * 4 (18-28s): Planetary Pass Spline (Venus, Mars, Moon, Earth with atmosphere halos) & Vow Choice
 * 5 (28-32s): Atmospheric Entry Dive, Friction Particle Storm (masking chunk load), & Altar Landing
 */
public final class ClientCosmicVisionState {
    public static final double COSMIC_BASE_CHAR_MS = 40.0;
    public static final double COSMIC_KEYWORD_CHAR_MS = 54.0;
    public static final double COSMIC_PAUSE_COMMA_DASH_MS = 240.0;
    public static final double COSMIC_PAUSE_SENTENCE_MS = 520.0;
    public static final double COSMIC_PAUSE_ELLIPSIS_MS = 780.0;

    public static final float SCENE_1_END_SEC = 8.5f;
    public static final float SCENE_2_END_SEC = 21.0f;
    public static final float SCENE_3_END_SEC = 33.0f;
    public static final float SCENE_4_END_SEC = 45.0f;
    public static final float SCENE_5_DURATION_SEC = 6.0f;

    public static final float POST_REPLY_HOLD_SEC = 2.0f;
    public static final float STAGE_4_DURATION_SEC = SCENE_5_DURATION_SEC;
    public static final float ENTRY_FADE_DURATION_SEC = 1.15f;
    public static final float MAX_PARALLAX_DEG = 12.0f;

    private static final FontDescription WHISPER_FONT =
            new FontDescription.Resource(Identifier.fromNamespaceAndPath("secretfire", "whisper"));
    private static final Style WHISPER_STYLE = Style.EMPTY.withFont(WHISPER_FONT);

    /** Words glowing gold in the vision; one '|' separated list per language. */
    private static String[] cosmicKeywords() {
        return com.secretfire.text.Tx.s("secretfire.vision.highlight_terms").split("\\|");
    }

    public static final String LINE_1_TEXT =
            "⟦secretfire.vision.t007⟧";
    public static final String LINE_2_TEXT =
            "⟦secretfire.vision.t008⟧";
    public static final String LINE_3_TEXT =
            "⟦secretfire.vision.t009⟧";
    public static final String LINE_4_TEXT =
            "⟦secretfire.vision.t010⟧";
    public static final String LINE_5_TEXT =
            "⟦secretfire.vision.t011⟧";

    public static final List<String> VOW_OPTIONS = List.of(
            "⟦secretfire.vision.t012⟧",
            "⟦secretfire.vision.t013⟧",
            "⟦secretfire.vision.t014⟧"
    );

    private static final String REPLY_PROTECTOR =
            "⟦secretfire.vision.t015⟧";
    private static final String REPLY_SEEKER =
            "⟦secretfire.vision.t016⟧";
    private static final String REPLY_WANDERER =
            "⟦secretfire.vision.t017⟧";

    private static boolean active = false;
    private static BlockPos firePos = BlockPos.ZERO;
    private static String existingVow = "";
    private static int bondScore = 0;
    private static boolean openCommunionAfter = true;
    private static boolean remote = false;

    private static int currentStage = 1; // 1..5 scenes
    private static float elapsedSec = 0.0f;
    private static float stageElapsedSec = 0.0f;
    private static float cameraStagePos = 0.0f;
    private static float fovWarpDelta = 0.0f;
    private static boolean silenceCuePlayedForScene = false;
    private static int lastDescentAudioStep = 0;
    private static int lastSpokenCharBucket = 0;

    private static float targetParallaxYawDeg = 0.0f;
    private static float targetParallaxPitchDeg = 0.0f;
    private static float parallaxYawDeg = 0.0f;
    private static float parallaxPitchDeg = 0.0f;

    private static float vowResonanceStrength = 0.0f;
    private static float vowResonanceR = 1.00f;
    private static float vowResonanceG = 0.84f;
    private static float vowResonanceB = 0.52f;

    private static boolean lineCompleted = false;
    private static String cachedScheduleText = "";
    private static boolean[] cachedKeywordMask = new boolean[0];
    private static double[] cachedRevealScheduleMs = new double[0];

    private static int chosenChoice = 0;
    private static boolean descentStarted = false;
    private static float postChoiceElapsedSec = 0.0f;
    private static String activeReplyText = "";
    private static float postExitFadeSec = 0.0f;
    private static float choiceRevealProgress = 0.0f;

    private static boolean cursorUnlocked = false;
    private static int hoveredOption = -1;
    private static final int[][] OPTION_BOUNDS = new int[3][4];
    private static long lastFrameNanos = 0L;

    private ClientCosmicVisionState() {
    }

    public static void start(StartCosmicVisionPayload payload) {
        if (ClientCommunionState.isActive()) {
            ClientCommunionState.reset();
        }
        active = true;
        firePos = payload.firePos();
        existingVow = payload.existingVow() != null ? payload.existingVow() : "";
        bondScore = payload.bondScore();
        openCommunionAfter = payload.openCommunionAfter();
        remote = payload.remote();

        currentStage = 1;
        elapsedSec = 0.0f;
        stageElapsedSec = 0.0f;
        cameraStagePos = 0.0f;
        fovWarpDelta = 0.0f;
        silenceCuePlayedForScene = false;
        lastDescentAudioStep = 0;
        lastSpokenCharBucket = 0;

        targetParallaxYawDeg = 0.0f;
        targetParallaxPitchDeg = 0.0f;
        parallaxYawDeg = 0.0f;
        parallaxPitchDeg = 0.0f;
        vowResonanceStrength = 0.0f;
        vowResonanceR = 1.00f;
        vowResonanceG = 0.84f;
        vowResonanceB = 0.52f;

        lineCompleted = false;
        cachedScheduleText = "";
        cachedKeywordMask = new boolean[0];
        cachedRevealScheduleMs = new double[0];

        chosenChoice = 0;
        descentStarted = false;
        postChoiceElapsedSec = 0.0f;
        activeReplyText = "";
        postExitFadeSec = 0.0f;
        choiceRevealProgress = 0.0f;
        cursorUnlocked = false;
        hoveredOption = -1;
        lastFrameNanos = System.nanoTime();
        clearOptionBounds();

        SecretFireSoundManager.playCosmicVoidStart();
    }

    public static void onMouseDelta(double dx, double dy) {
        if (!active || cursorUnlocked) {
            return;
        }
        targetParallaxYawDeg = Mth.clamp(targetParallaxYawDeg + (float) (dx * 0.055), -MAX_PARALLAX_DEG, MAX_PARALLAX_DEG);
        targetParallaxPitchDeg = Mth.clamp(targetParallaxPitchDeg + (float) (dy * 0.055), -MAX_PARALLAX_DEG, MAX_PARALLAX_DEG);
    }

    public static void advanceFrame() {
        long now = System.nanoTime();
        if (lastFrameNanos == 0L) {
            lastFrameNanos = now;
        }
        float dt = (now - lastFrameNanos) / 1_000_000_000.0f;
        lastFrameNanos = now;
        dt = Mth.clamp(dt, 0.0f, 0.05f);

        if (!active) {
            if (postExitFadeSec > 0.0f) {
                postExitFadeSec = Math.max(0.0f, postExitFadeSec - dt);
            }
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            reset();
            return;
        }

        elapsedSec += dt;
        stageElapsedSec += dt;

        // Automatic 5-scene progression (0-8.5s -> 8.5-21s -> 21-33s -> 33-45s) synced 1:1 with LINE_1..4_TEXT
        if (chosenChoice == 0 && !descentStarted) {
            int nextScene = currentStage;
            if (currentStage == 1 && elapsedSec >= SCENE_1_END_SEC) {
                nextScene = 2;
            } else if (currentStage == 2 && elapsedSec >= SCENE_2_END_SEC) {
                nextScene = 3;
            } else if (currentStage == 3 && elapsedSec >= SCENE_3_END_SEC) {
                nextScene = 4;
            }
            if (nextScene != currentStage) {
                enterScene(nextScene);
            }
        }

        // Smooth ±12 degree mouse parallax (relaxed during fast dives)
        if (cursorUnlocked && mc.getWindow() != null && mc.mouseHandler != null) {
            int sw = Math.max(1, mc.getWindow().getScreenWidth());
            int sh = Math.max(1, mc.getWindow().getScreenHeight());
            float nx = (float) ((mc.mouseHandler.xpos() / sw) * 2.0 - 1.0);
            float ny = (float) ((mc.mouseHandler.ypos() / sh) * 2.0 - 1.0);
            targetParallaxYawDeg = Mth.clamp(nx * MAX_PARALLAX_DEG, -MAX_PARALLAX_DEG, MAX_PARALLAX_DEG);
            targetParallaxPitchDeg = Mth.clamp(ny * MAX_PARALLAX_DEG, -MAX_PARALLAX_DEG, MAX_PARALLAX_DEG);
        }

        float parallaxDamp = descentStarted ? 0.30f : 1.0f;
        float lerpAlpha = 1.0f - (float) Math.exp(-dt * 8.2f);
        parallaxYawDeg = Mth.lerp(lerpAlpha, parallaxYawDeg, targetParallaxYawDeg * parallaxDamp);
        parallaxPitchDeg = Mth.lerp(lerpAlpha, parallaxPitchDeg, targetParallaxPitchDeg * parallaxDamp);

        // Smooth continuous FOV curve across 45s timeline (anticipation dip -> Sun burst -> Earth glide -> atmospheric dive)
        float targetFovDelta;
        if (descentStarted) {
            float d = Mth.clamp(postChoiceElapsedSec / SCENE_5_DURATION_SEC, 0.0f, 1.0f);
            float entryBell = Mth.sin(Mth.clamp((d - 0.12f) / 0.55f, 0.0f, 1.0f) * Mth.PI);
            float buffet = Mth.sin(postChoiceElapsedSec * 18.5f) * 0.28f * entryBell;
            targetFovDelta = -15.5f * (float) Math.sin(d * Math.PI * 0.65f) + buffet;
        } else {
            double anticDiff = (elapsedSec - 7.7) / 1.35;
            double burstDiff = (elapsedSec - 10.6) / 2.8;
            double diveDiff = (elapsedSec - 21.8) / 3.0;
            float sparkAnticipation = -2.4f * (float) Math.exp(-anticDiff * anticDiff);
            float nebulaPulse = 8.5f * (float) Math.exp(-burstDiff * burstDiff);
            float earthGlide = -10.5f * (float) Math.exp(-diveDiff * diveDiff);
            targetFovDelta = sparkAnticipation + nebulaPulse + earthGlide;
        }
        fovWarpDelta = Mth.lerp(1.0f - (float) Math.exp(-dt * 5.2f), fovWarpDelta, targetFovDelta);
        cameraStagePos = currentStage - 1;

        // Smooth Scene 4 Vow-selection horizon light resonance (hearth-gold -> hovered/chosen vow hue)
        int activeVowOpt = chosenChoice != 0 ? chosenChoice : (isChoicesVisible() ? hoveredOption : -1);
        float targetResStrength;
        if (descentStarted) {
            targetResStrength = 1.0f - Mth.clamp(postChoiceElapsedSec / 2.6f, 0.0f, 1.0f);
        } else if (activeVowOpt >= 1 && activeVowOpt <= 3) {
            targetResStrength = 1.0f;
        } else if (currentStage >= 4) {
            targetResStrength = 0.38f * Mth.clamp((elapsedSec - SCENE_3_END_SEC) / 4.0f, 0.0f, 1.0f);
        } else {
            targetResStrength = 0.0f;
        }
        float targetResR = switch (activeVowOpt) {
            case 1 -> 1.00f; // Koruyucu: warm sunlit amber-gold
            case 2 -> 0.52f; // Arayici: starlight sapphire-cyan
            case 3 -> 0.96f; // Gezgin: warm copper-horizon ember
            default -> 1.00f;
        };
        float targetResG = switch (activeVowOpt) {
            case 1 -> 0.78f;
            case 2 -> 0.86f;
            case 3 -> 0.64f;
            default -> 0.84f;
        };
        float targetResB = switch (activeVowOpt) {
            case 1 -> 0.36f;
            case 2 -> 1.00f;
            case 3 -> 0.42f;
            default -> 0.52f;
        };
        float resLerp = 1.0f - (float) Math.exp(-dt * 6.5f);
        vowResonanceStrength = Mth.lerp(resLerp, vowResonanceStrength, targetResStrength);
        vowResonanceR = Mth.lerp(resLerp, vowResonanceR, targetResR);
        vowResonanceG = Mth.lerp(resLerp, vowResonanceG, targetResG);
        vowResonanceB = Mth.lerp(resLerp, vowResonanceB, targetResB);

        String stageText = getStageTargetText();
        ensureStageSchedule(stageText);
        int revealed = computeStageVisibleChars();
        if (!lineCompleted && revealed >= stageText.length()) {
            lineCompleted = true;
            if (!silenceCuePlayedForScene && !descentStarted) {
                silenceCuePlayedForScene = true;
                SecretFireSoundManager.playCosmicSilenceBreather();
            }
        }

        if (chosenChoice == 0) {
            if (isChoicesVisible()) {
                choiceRevealProgress = Math.min(1.0f, choiceRevealProgress + dt * 2.1f);
                if (!cursorUnlocked && GfxBridge.currentScreen(mc) == null) {
                    setCursorUnlocked(true);
                }
            } else {
                choiceRevealProgress = Math.max(0.0f, choiceRevealProgress - dt * 3.0f);
            }
            SecretFireSoundManager.tickCosmicVisionAudio(currentStage, elapsedSec, false, 0.0f);
        } else {
            if (!descentStarted) {
                startReturnToEarthDescent();
                SecretFireSoundManager.tickCosmicVisionAudio(currentStage, elapsedSec, true, postChoiceElapsedSec);
            } else {
                postChoiceElapsedSec += dt;
                tickAtmosphericEntrySounds(postChoiceElapsedSec);
                SecretFireSoundManager.tickCosmicVisionAudio(currentStage, elapsedSec, true, postChoiceElapsedSec);
                if (postChoiceElapsedSec >= SCENE_5_DURATION_SEC) {
                    finishVisionAfterChoice();
                }
            }
        }
    }

    private static void enterScene(int nextScene) {
        currentStage = nextScene;
        stageElapsedSec = 0.0f;
        lineCompleted = false;
        silenceCuePlayedForScene = false;
        lastSpokenCharBucket = 0;
        if (nextScene == 2) {
            SecretFireSoundManager.playCosmicIgnitionSwell(1.0f);
        } else if (nextScene == 3) {
            SecretFireSoundManager.playCosmicIgnitionSwell(1.18f);
        } else if (nextScene == 4) {
            SecretFireSoundManager.playCosmicSilenceBreather();
        } else if (nextScene == 5) {
            SecretFireSoundManager.playCosmicReentryTick(0.1f);
        }
    }

    private static void tickAtmosphericEntrySounds(float descentSec) {
        int step = (int) (descentSec / 0.55f) + 1;
        if (step > lastDescentAudioStep && step <= 6) {
            lastDescentAudioStep = step;
            float progress = Mth.clamp(descentSec / SCENE_5_DURATION_SEC, 0.0f, 1.0f);
            SecretFireSoundManager.playCosmicReentryTick(progress);
        }
    }

    /**
     * Triggered by SPACE or left-click:
     * - If the current line is still typing, completes it immediately.
     * - In Stage 1 or Stage 2, once the line is complete, advances to the next stage.
     * - In Stage 4 (after vow selection), pressing SPACE starts the Return-to-Earth atmospheric entry descent.
     */
    public static void fastCompleteCurrentLine() {
        if (!active) {
            return;
        }
        if (chosenChoice != 0 || descentStarted) {
            if (!lineCompleted) {
                lineCompleted = true;
                lastSpokenCharBucket = getStageTargetText().length() / 4;
            }
            return;
        }
        if (currentStage == 4) {
            if (!lineCompleted) {
                lineCompleted = true;
                lastSpokenCharBucket = getStageTargetText().length() / 4;
                return;
            }
            if (!isChoicesVisible()) {
                elapsedSec = Math.max(elapsedSec, 41.0f);
                stageElapsedSec = Math.max(stageElapsedSec, 8.0f);
                lineCompleted = true;
            }
            return;
        }
        if (!lineCompleted) {
            lineCompleted = true;
            lastSpokenCharBucket = getStageTargetText().length() / 4;
            return;
        }
        int next = currentStage + 1;
        elapsedSec = switch (next) {
            case 2 -> SCENE_1_END_SEC;
            case 3 -> SCENE_2_END_SEC;
            default -> SCENE_3_END_SEC;
        };
        enterScene(next);
    }

    private static void startReturnToEarthDescent() {
        if (descentStarted) {
            return;
        }
        descentStarted = true;
        currentStage = 5;
        stageElapsedSec = 0.0f;
        postChoiceElapsedSec = 0.0f;
        lastDescentAudioStep = 0;
        activeReplyText = LINE_5_TEXT;
        lineCompleted = false;
        lastSpokenCharBucket = 0;
        SecretFireSoundManager.playCosmicReentryTick(0.15f);
    }

    public static void chooseVow(int choice) {
        if (!active || chosenChoice != 0 || !isChoicesVisible()) {
            return;
        }
        if (choice < 1 || choice > 3) {
            return;
        }
        chosenChoice = choice;
        setCursorUnlocked(false);
        startReturnToEarthDescent();
        com.secretfire.client.ClientNet.send(new CosmicVisionActionPayload("choose_vow", choice, firePos, remote));
    }

    public static void cancelByEsc() {
        if (!active) {
            return;
        }
        BlockPos pos = firePos;
        boolean rem = remote;
        reset();
        com.secretfire.client.ClientNet.send(new CosmicVisionActionPayload("skip", 0, pos, rem));
    }

    private static void finishVisionAfterChoice() {
        BlockPos pos = firePos;
        int choice = chosenChoice;
        boolean rem = remote;
        active = false;
        setCursorUnlocked(false);
        postExitFadeSec = 0.0f;
        SecretFireSoundManager.resetVisionAudio();
        com.secretfire.client.ClientNet.send(new CosmicVisionActionPayload("complete", choice, pos, rem));
    }

    public static void reset() {
        active = false;
        SecretFireSoundManager.resetVisionAudio();
        currentStage = 1;
        elapsedSec = 0.0f;
        stageElapsedSec = 0.0f;
        cameraStagePos = 0.0f;
        fovWarpDelta = 0.0f;
        silenceCuePlayedForScene = false;
        lastDescentAudioStep = 0;
        lastSpokenCharBucket = 0;
        targetParallaxYawDeg = 0.0f;
        targetParallaxPitchDeg = 0.0f;
        parallaxYawDeg = 0.0f;
        parallaxPitchDeg = 0.0f;
        vowResonanceStrength = 0.0f;
        vowResonanceR = 1.00f;
        vowResonanceG = 0.84f;
        vowResonanceB = 0.52f;
        lineCompleted = false;
        cachedScheduleText = "";
        cachedKeywordMask = new boolean[0];
        cachedRevealScheduleMs = new double[0];
        chosenChoice = 0;
        descentStarted = false;
        postChoiceElapsedSec = 0.0f;
        activeReplyText = "";
        hoveredOption = -1;
        postExitFadeSec = 0.0f;
        choiceRevealProgress = 0.0f;
        setCursorUnlocked(false);
        clearOptionBounds();
    }

    public static void toggleCursor() {
        if (!active || chosenChoice != 0) {
            return;
        }
        setCursorUnlocked(!cursorUnlocked);
    }

    public static void setCursorUnlocked(boolean unlocked) {
        Minecraft mc = Minecraft.getInstance();
        if (!active || mc.level == null || GfxBridge.currentScreen(mc) != null) {
            unlocked = false;
        }
        if (unlocked == cursorUnlocked) {
            return;
        }
        cursorUnlocked = unlocked;
        if (mc.mouseHandler == null) {
            return;
        }
        if (unlocked) {
            mc.mouseHandler.releaseMouse();
        } else if (mc.level != null && GfxBridge.currentScreen(mc) == null) {
            mc.mouseHandler.grabMouse();
        }
    }

    public static boolean isActive() {
        return active;
    }

    public static boolean isCursorUnlocked() {
        return active && cursorUnlocked;
    }

    public static int getCurrentStage() {
        return currentStage;
    }

    public static float getCameraStagePos() {
        return cameraStagePos;
    }

    public static float getFovWarpDelta() {
        return fovWarpDelta;
    }

    public static float getParallaxYawRad() {
        return parallaxYawDeg * Mth.DEG_TO_RAD;
    }

    public static float getParallaxPitchRad() {
        return parallaxPitchDeg * Mth.DEG_TO_RAD;
    }

    public static float getParallaxYawNorm() {
        return Mth.clamp(parallaxYawDeg / MAX_PARALLAX_DEG, -1.0f, 1.0f);
    }

    public static float getParallaxPitchNorm() {
        return Mth.clamp(parallaxPitchDeg / MAX_PARALLAX_DEG, -1.0f, 1.0f);
    }

    public static float getVowResonanceStrength() {
        return vowResonanceStrength;
    }

    public static float getVowResonanceR() {
        return vowResonanceR;
    }

    public static float getVowResonanceG() {
        return vowResonanceG;
    }

    public static float getVowResonanceB() {
        return vowResonanceB;
    }

    public static float getElapsedSec() {
        return elapsedSec;
    }

    public static float getStageElapsedSec() {
        return stageElapsedSec;
    }

    public static boolean isLineCompleted() {
        return lineCompleted;
    }

    public static int getChosenChoice() {
        return chosenChoice;
    }

    public static boolean isDescentStarted() {
        return descentStarted;
    }

    public static float getPostChoiceElapsedSec() {
        return postChoiceElapsedSec;
    }

    public static String getActiveReplyText() {
        return activeReplyText;
    }

    public static String getExistingVow() {
        return existingVow;
    }

    public static int getBondScore() {
        return bondScore;
    }

    public static boolean shouldHideWorld() {
        return active && (!descentStarted || postChoiceElapsedSec < 2.85f);
    }

    /**
     * Smooth luminous white-gold atmospheric veil: peaks across the Overworld render wakeup (~2.85s)
     * and gracefully parts like mist over 3.15s - 6.0s revealing the Secret Fire altar.
     */
    public static float getWhiteGoldExitFadeAlpha() {
        if (active && chosenChoice != 0 && descentStarted) {
            float p = postChoiceElapsedSec;
            if (p <= 2.05f) {
                return 0.0f;
            }
            if (p < 2.80f) {
                float u = Mth.clamp((p - 2.05f) / 0.75f, 0.0f, 1.0f);
                return u * u * (3.0f - 2.0f * u);
            }
            if (p <= 3.15f) {
                return 1.0f;
            }
            float u = Mth.clamp((p - 3.15f) / (SCENE_5_DURATION_SEC - 3.15f), 0.0f, 1.0f);
            return 1.0f - (u * u * (3.0f - 2.0f * u));
        }
        if (!active && postExitFadeSec > 0.0f) {
            float t = Mth.clamp(postExitFadeSec / 0.65f, 0.0f, 1.0f);
            return t * t;
        }
        return 0.0f;
    }

    public static float getReentryEdgeGlowAlpha() {
        if (!active || chosenChoice == 0 || !descentStarted) {
            return 0.0f;
        }
        float p = postChoiceElapsedSec;
        if (p <= 0.15f || p >= 3.25f) {
            return 0.0f;
        }
        float ramp = Mth.clamp((p - 0.15f) / 0.85f, 0.0f, 1.0f);
        float fade = 1.0f - Mth.clamp((p - 2.35f) / 0.90f, 0.0f, 1.0f);
        return Mth.clamp(ramp * fade, 0.0f, 1.0f);
    }

    private static String getStageTargetText() {
        if (chosenChoice != 0 || currentStage == 5) {
            return com.secretfire.text.Tx.resolve(activeReplyText.isEmpty() ? LINE_5_TEXT : activeReplyText);
        }
        return switch (currentStage) {
            case 1 -> com.secretfire.text.Tx.resolve(LINE_1_TEXT);
            case 2 -> com.secretfire.text.Tx.resolve(LINE_2_TEXT);
            case 3 -> com.secretfire.text.Tx.resolve(LINE_3_TEXT);
            default -> com.secretfire.text.Tx.resolve(LINE_4_TEXT);
        };
    }

    public static String getStageFullText() {
        return getStageTargetText();
    }

    private static void ensureStageSchedule(String full) {
        if (!full.equals(cachedScheduleText)) {
            cachedScheduleText = full;
            cachedKeywordMask = computeCosmicKeywordMask(full);
            cachedRevealScheduleMs = computeCosmicRevealScheduleMs(full, cachedKeywordMask);
        }
    }

    public static boolean[] computeCosmicKeywordMask(String text) {
        int n = text != null ? text.length() : 0;
        boolean[] mask = new boolean[n];
        if (n == 0) {
            return mask;
        }
        String lower = normalizeTurkishLower(text);
        if (lower.length() != n) {
            lower = text.toLowerCase(Locale.ROOT);
        }

        for (String kw : cosmicKeywords()) {
            int from = 0;
            while (from < lower.length()) {
                int idx = lower.indexOf(kw, from);
                if (idx < 0) {
                    break;
                }
                boolean validStart = (idx == 0) || !Character.isLetterOrDigit(text.charAt(idx - 1));
                if (validStart) {
                    int end = idx + kw.length();
                    while (end < n && (Character.isLetter(text.charAt(end)) || text.charAt(end) == '\'' || text.charAt(end) == '’')) {
                        end++;
                    }
                    for (int k = idx; k < end && k < n; k++) {
                        mask[k] = true;
                    }
                    from = end;
                } else {
                    from = idx + 1;
                }
            }
        }
        return mask;
    }

    private static String normalizeTurkishLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == 'İ') {
                sb.append('i');
            } else if (ch == 'I') {
                sb.append('ı');
            } else {
                sb.append(Character.toLowerCase(ch));
            }
        }
        return sb.toString();
    }

    public static double[] computeCosmicRevealScheduleMs(String text, boolean[] keywordMask) {
        int n = text != null ? text.length() : 0;
        double[] schedule = new double[n];
        double accMs = 0.0;
        for (int i = 0; i < n; i++) {
            boolean isKw = keywordMask != null && i < keywordMask.length && keywordMask[i];
            accMs += isKw ? COSMIC_KEYWORD_CHAR_MS : COSMIC_BASE_CHAR_MS;
            schedule[i] = accMs;

            char ch = text.charAt(i);
            if (ch == ',' || ch == '—' || ch == ';') {
                accMs += COSMIC_PAUSE_COMMA_DASH_MS;
            } else if (ch == '.') {
                boolean nextIsDot = (i + 1 < n) && text.charAt(i + 1) == '.';
                if (!nextIsDot) {
                    boolean isEllipsis = (i >= 2 && text.charAt(i - 1) == '.' && text.charAt(i - 2) == '.');
                    accMs += isEllipsis ? COSMIC_PAUSE_ELLIPSIS_MS : COSMIC_PAUSE_SENTENCE_MS;
                }
            } else if (ch == '?' || ch == '!') {
                accMs += COSMIC_PAUSE_SENTENCE_MS;
            }
        }
        return schedule;
    }

    public static Component buildCosmicHighlightedComponent(String text, int baseRgb, int highlightRgb) {
        if (text == null || text.isEmpty()) {
            return Component.empty();
        }
        boolean[] mask = (text.equals(cachedScheduleText) && cachedKeywordMask.length == text.length())
                ? cachedKeywordMask
                : computeCosmicKeywordMask(text);

        Style baseStyle = WHISPER_STYLE.withColor(baseRgb & 0xFFFFFF);
        Style goldStyle = WHISPER_STYLE.withColor(highlightRgb & 0xFFFFFF);

        MutableComponent root = Component.empty();
        int n = text.length();
        int i = 0;
        while (i < n) {
            boolean isGold = mask[i];
            int j = i + 1;
            while (j < n && mask[j] == isGold) {
                j++;
            }
            root.append(Component.literal(text.substring(i, j)).withStyle(isGold ? goldStyle : baseStyle));
            i = j;
        }
        return root;
    }

    public static List<FormattedCharSequence> buildCosmicStreamingWrappedLines(
            Font font,
            String fullText,
            int visibleCharCount,
            int maxWidth,
            int baseRgb,
            int highlightRgb
    ) {
        if (fullText == null || fullText.isEmpty() || visibleCharCount <= 0) {
            return List.of();
        }
        Component fullComp = buildCosmicHighlightedComponent(fullText, baseRgb, highlightRgb);
        List<FormattedCharSequence> fullLines = font.split(fullComp, maxWidth);
        if (visibleCharCount >= fullText.length()) {
            return fullLines;
        }
        int targetCodePoints = fullText.codePointCount(0, Mth.clamp(visibleCharCount, 0, fullText.length()));
        List<FormattedCharSequence> result = new ArrayList<>(fullLines.size());
        int[] remaining = new int[]{targetCodePoints};

        for (FormattedCharSequence line : fullLines) {
            if (remaining[0] <= 0) {
                break;
            }
            int lineCap = remaining[0];
            int[] lineCount = new int[]{0};
            line.accept((idx, style, cp) -> {
                lineCount[0]++;
                return true;
            });
            if (lineCap >= lineCount[0]) {
                result.add(line);
                remaining[0] -= lineCount[0];
            } else {
                final int limit = lineCap;
                result.add(sink -> {
                    int[] seen = new int[]{0};
                    return line.accept((idx, style, cp) -> {
                        if (seen[0] >= limit) {
                            return false;
                        }
                        seen[0]++;
                        return sink.accept(idx, style, cp);
                    });
                });
                remaining[0] = 0;
                break;
            }
        }
        return result;
    }

    public static int computeStageVisibleChars() {
        if (!active) {
            return 0;
        }
        String full = getStageTargetText();
        if (full.isEmpty()) {
            return 0;
        }
        ensureStageSchedule(full);
        if (lineCompleted) {
            return full.length();
        }
        double elapsedMs = stageElapsedSec * 1000.0;
        int len = ClientCommunionState.countRevealedChars(cachedRevealScheduleMs, elapsedMs);
        int bucket = len / 4;
        if (bucket > lastSpokenCharBucket) {
            lastSpokenCharBucket = bucket;
            SecretFireSoundManager.playCosmicVisionCharacterEcho();
        }
        return Mth.clamp(len, 0, full.length());
    }

    public static String getVisibleMonologueText() {
        if (!active) {
            return "";
        }
        String full = getStageTargetText();
        if (full.isEmpty()) {
            return "";
        }
        int len = computeStageVisibleChars();
        return full.substring(0, len);
    }

    public static boolean isChoicesVisible() {
        return active && chosenChoice == 0 && currentStage == 4 && lineCompleted && elapsedSec >= 41.0f;
    }

    public static float getChoiceRevealAlpha() {
        float t = Mth.clamp(choiceRevealProgress, 0.0f, 1.0f);
        return 1.0f - (float) Math.pow(1.0f - t, 3.0);
    }

    public static float getStageTextAlpha() {
        float fadeIn = Mth.clamp(stageElapsedSec / 0.42f, 0.0f, 1.0f);
        return fadeIn * fadeIn * (3.0f - 2.0f * fadeIn);
    }

    public static void clearOptionBounds() {
        for (int i = 0; i < OPTION_BOUNDS.length; i++) {
            OPTION_BOUNDS[i][0] = -1;
            OPTION_BOUNDS[i][1] = -1;
            OPTION_BOUNDS[i][2] = -1;
            OPTION_BOUNDS[i][3] = -1;
        }
    }

    public static void setOptionBounds(int index, int x1, int y1, int x2, int y2) {
        if (index < 0 || index >= OPTION_BOUNDS.length) {
            return;
        }
        OPTION_BOUNDS[index][0] = x1;
        OPTION_BOUNDS[index][1] = y1;
        OPTION_BOUNDS[index][2] = x2;
        OPTION_BOUNDS[index][3] = y2;
    }

    public static int hitTestOption(double mouseX, double mouseY) {
        if (!isChoicesVisible()) {
            hoveredOption = -1;
            return -1;
        }
        for (int i = 0; i < OPTION_BOUNDS.length; i++) {
            int x1 = OPTION_BOUNDS[i][0];
            int y1 = OPTION_BOUNDS[i][1];
            int x2 = OPTION_BOUNDS[i][2];
            int y2 = OPTION_BOUNDS[i][3];
            if (x2 > x1 && y2 > y1 && mouseX >= x1 && mouseX <= x2 && mouseY >= y1 && mouseY <= y2) {
                hoveredOption = i + 1;
                return hoveredOption;
            }
        }
        hoveredOption = -1;
        return -1;
    }

    public static int getHoveredOption() {
        return hoveredOption;
    }
}
