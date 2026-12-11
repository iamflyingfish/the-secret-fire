package com.secretfire.worldgen;

import com.secretfire.journal.JournalChips;
import com.secretfire.text.Tx;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Regression checks for subtitle localization, journal tokens, story backup recovery,
 * and trial item/victory safety.
 */
public final class StabilityTest {
    private static final Path SRC = Path.of("src/main/java/com/secretfire");

    private StabilityTest() {
    }

    public static void verify() {
        verifyNoRawSubtitleKeys();
        verifyJournalChips();
        verifyTrial();
        verifyItemSafety();
        verifyStoryFileSafety();
        verifyProgressionRewards();
    }

    private static void verifyNoRawSubtitleKeys() {
        Pattern literal = Pattern.compile("\"(?:subtitle|event|hint)\\.secretfire\\.[a-z0-9_.]+\"");
        List<String> raw = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SRC)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                String source = rawRead(file);
                Matcher m = literal.matcher(source);
                while (m.find()) {
                    String before = source.substring(Math.max(0, m.start() - 60), m.start()).stripTrailing();
                    if (source.substring(Math.max(0, m.start() - 120), m.start()).contains("WhisperSubtitlePayload(")
                            && !before.endsWith("Tx.m(")) {
                        raw.add(file.getFileName() + " " + m.group());
                    }
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        assertTrue(raw.isEmpty(), "Subtitle payloads carry plain text; wrap lang keys in Tx.m: " + raw);
    }

    private static void verifyJournalChips() {
        String chip = JournalChips.marker(1);
        assertTrue(Tx.hasMarkers(chip), "A chip must travel as a language-independent marker");
        assertTrue("Demirci".equals(JournalChips.canonical(chip)), "A chip must classify with its canonical wording");
        assertTrue(chip.equals(JournalChips.sanitize(chip)), "Chip markers survive sanitizing");
        assertTrue("abc".equals(JournalChips.sanitize("⟦a¦bc⟧")), "Typed brackets are stripped");
    }

    private static void verifyTrial() {
        String lib = rawRead(Path.of("rust-core/src/lib.rs"));
        assertTrue(lib.contains("ModCommand::WithdrawTrial {"), "An abandoned trial withdraws Eldur");
        String exec = read("world/CommandExecutor.java");
        assertTrue(!exec.contains("level.explode(null, pos.getX() + 0.5"),
                "Abandoning the penalty-free trial must not explode or remove the Secret Fire");
        assertTrue(exec.contains("public static int trialEnemiesAlive(") && exec.contains("ORPHANS.add(eldur)"),
                "Victory needs a confirmed kill and orphan cleanup must be queued");
        assertTrue(read("world/FireObserver.java").contains("CommandExecutor.trialEnemiesAlive(firePos"),
                "The fire tick must report the confirmed enemy count");
    }

    private static void verifyItemSafety() {
        String ascension = read("world/AscensionTransitionManager.java");
        assertTrue(ascension.contains("refundPendingTribute(") && ascension.contains("giveBack(player, pt.tribute())"),
                "A tribute must come back when the transit never happens");
        String mod = read("SecretFireMod.java");
        assertTrue(mod.contains("refundPendingTribute(handler.player)") && mod.contains("refundAllPendingTributes(server)"),
                "Disconnect and server stop must refund pending tributes");
        assertTrue(rawRead(Path.of("src/main/resources/secretfire.mixins.json")).contains("VoxelBoatNoDropMixin"),
                "The hidden voxel boat must never drop a real boat");
        assertTrue(read("world/VoxelFormServer.java").contains("tickOrphanBoats("), "Orphaned voxel boats must be removed");
        String lantern = read("block/EmberLanternBlock.java");
        assertTrue(!lantern.contains("popResource(level, pos, lanternStackFor("),
                "The lantern has exactly one drop path (getDrops)");
    }

    private static void verifyStoryFileSafety() {
        String mod = read("SecretFireMod.java");
        assertTrue(mod.contains("activeMemoryPath = loadStoryMemory(memoryPath);") && mod.contains(".corrupt-"),
                "A damaged story file must be preserved before anything saves over it");
        assertTrue(read("config/SecretFireConfig.java").contains("secretfire.json.broken"),
                "A broken config file must be kept for the player");
        assertTrue(mod.contains("message.secretfire.native_missing"), "Unsupported systems must be told");
    }

    private static void verifyProgressionRewards() {
        assertTrue(Files.exists(Path.of("src/main/resources/data/secretfire/advancement/ember_bearer.json")),
                "The core grants ember_bearer, so the advancement must exist");
        Pattern grant = Pattern.compile("advancement: \"([a-z0-9_]+)\"\\.to_string\\(\\)");
        Matcher m = grant.matcher(rawRead(Path.of("rust-core/src/lib.rs")));
        while (m.find()) {
            assertTrue(Files.exists(Path.of("src/main/resources/data/secretfire/advancement/" + m.group(1) + ".json")),
                    "Core grants a missing advancement: " + m.group(1));
        }
        assertTrue(read("world/SecretFireProgressManager.java").contains("rootAlreadyGranted"),
                "Chapter I banner must show even though the core granted root first");
    }

    private static String read(String relative) {
        return com.secretfire.TestText.expand(rawRead(SRC.resolve(relative)));
    }

    private static String rawRead(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read " + path, ex);
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
