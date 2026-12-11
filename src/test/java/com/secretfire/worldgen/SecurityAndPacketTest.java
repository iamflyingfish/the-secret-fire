package com.secretfire.worldgen;

import com.secretfire.network.C2SPacketGuard;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Security contract: client packets are validated before they reach gameplay logic.
 */
public final class SecurityAndPacketTest {
    private SecurityAndPacketTest() {
    }

    public static void verify() {
        verifyVectorSanitising();
        verifySlotBounds();
        verifyRateLimit();
        verifyDisconnectCleanup();
        verifyQueryTruncation();
        verifyWiring();
    }

    private static void verifyVectorSanitising() {
        assertTrue(C2SPacketGuard.isFiniteVector(0.5f, -0.25f), "Normal thrust vector must pass");
        assertTrue(!C2SPacketGuard.isFiniteVector(Float.NaN, 0.0f), "NaN thrust must be rejected");
        assertTrue(!C2SPacketGuard.isFiniteVector(0.0f, Float.NaN), "NaN thrust must be rejected on Z");
        assertTrue(!C2SPacketGuard.isFiniteVector(Float.POSITIVE_INFINITY, 0.0f), "Infinite thrust must be rejected");
        assertTrue(!C2SPacketGuard.isFiniteVector(0.0f, Float.NEGATIVE_INFINITY), "Infinite thrust must be rejected");
    }

    private static void verifySlotBounds() {
        assertTrue(C2SPacketGuard.isValidSlotIndex(0), "Hotbar slot 0 is valid");
        assertTrue(C2SPacketGuard.isValidSlotIndex(35), "Last bag slot is valid");
        assertTrue(!C2SPacketGuard.isValidSlotIndex(-1), "Negative slots are rejected");
        assertTrue(!C2SPacketGuard.isValidSlotIndex(36), "Armor/offhand slots are rejected");
        assertTrue(!C2SPacketGuard.isValidSlotIndex(999), "Out of range slots are rejected");
    }

    private static void verifyRateLimit() {
        C2SPacketGuard.clearAll();
        UUID player = UUID.randomUUID();
        // The guard records every attempt, so each drop moves the baseline forward.
        assertTrue(C2SPacketGuard.allowAction(player, "test_channel", 100L, 8L), "First action must pass");
        assertTrue(!C2SPacketGuard.allowAction(player, "test_channel", 104L, 8L), "Spam inside the window is dropped");
        assertTrue(!C2SPacketGuard.allowAction(player, "test_channel", 107L, 8L), "Still inside the window");
        assertTrue(C2SPacketGuard.allowAction(player, "test_channel", 116L, 8L), "Action after the window passes");
        assertTrue(C2SPacketGuard.allowAction(player, "other_channel", 116L, 8L), "Channels are independent");
        assertTrue(C2SPacketGuard.allowAction(player, "test_channel", 3L, 8L), "Clock reset must not lock the player out");
        assertTrue(!C2SPacketGuard.allowAction(null, "test_channel", 5L, 1L), "Null player is rejected");
    }

    private static void verifyDisconnectCleanup() {
        C2SPacketGuard.clearAll();
        UUID player = UUID.randomUUID();
        C2SPacketGuard.allowAction(player, "a", 10L, 1L);
        C2SPacketGuard.allowAction(player, "b", 10L, 1L);
        assertTrue(C2SPacketGuard.trackedEntryCount() >= 2, "Both channels must be tracked");
        C2SPacketGuard.clearPlayer(player);
        assertTrue(C2SPacketGuard.trackedEntryCount() == 0, "Disconnect must drop every entry for the player");
        C2SPacketGuard.clearAll();
    }

    private static void verifyQueryTruncation() {
        String askFire = read(Path.of("src/main/java/com/secretfire/network/AskFirePayload.java"));
        assertTrue(askFire.contains("stringUtf8(C2SPacketGuard.MAX_C2S_QUERY_LENGTH)"),
                "AskFirePayload must cap the question length");

        String journal = read(Path.of("src/main/java/com/secretfire/network/AskEngineerJournalPayload.java"));
        assertTrue(journal.contains("C2SPacketGuard.MAX_C2S_QUERY_LENGTH"),
                "AskEngineerJournalPayload must cap the question length");
        assertTrue(!journal.contains("writeUtf(val.question() != null ? val.question() : \"\", 320)"),
                "Journal payload must not keep the old uncapped constant");
    }

    private static void verifyWiring() {
        String mod = read(Path.of("src/main/java/com/secretfire/SecretFireMod.java"));
        for (String channel : new String[]{
                "\"kinetic_thrust\"", "\"ask_fire\"", "\"focus_tribute\"", "\"ask_journal\"", "\"voxel_form\""
        }) {
            assertTrue(mod.contains(channel), "SecretFireMod must rate limit " + channel);
        }
        assertTrue(mod.contains("isFiniteVector"), "Kinetic thrust must reject non-finite vectors");
        assertTrue(mod.contains("isPosLoadedAndInRange"), "Block targets must be range checked");
        assertTrue(mod.contains("ServerPlayConnectionEvents.DISCONNECT"), "Disconnects must clean guard state");
        assertTrue(mod.contains("SERVER_STOPPING"), "Server shutdown must clear guard state");

        String creatureBase = read(Path.of("src/main/java/com/secretfire/entity/SecretFireCreatureBase.java"));
        assertTrue(creatureBase.contains("clearPlayerSession"),
                "Creature hint maps must expose per-player cleanup");

        String rustCore = read(Path.of("rust-core/src/lib.rs"));
        int productionUnwrap = 0;
        boolean inTests = false;
        for (String line : rustCore.split("\n")) {
            if (line.contains("#[cfg(test)]")) {
                inTests = true;
            }
            if (inTests) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.startsWith("//")) {
                continue;
            }
            if (trimmed.startsWith(".unwrap()")) {
                productionUnwrap++;
            }
        }
        assertTrue(productionUnwrap == 0, "Production Rust JNI code must not call unwrap on Results");
        assertTrue(rustCore.contains("catch_unwind"), "JNI exports must stay panic guarded");
    }

    private static String read(Path path) {
        try {
            return com.secretfire.TestText.expand(Files.readString(path, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new AssertionError("Verification failed reading " + path + ": " + e.getMessage());
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Verification failed: " + msg);
        }
    }
}
