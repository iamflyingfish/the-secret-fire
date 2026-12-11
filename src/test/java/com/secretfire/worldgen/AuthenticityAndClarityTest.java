package com.secretfire.worldgen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Localization style and clarity contract: no em dashes, no marketing buzzwords, and short functional copy.
 */
public final class AuthenticityAndClarityTest {
    private static final Path EN_US = Path.of("src/main/resources/assets/secretfire/lang/en_us.json");
    private static final Path TR_TR = Path.of("src/main/resources/assets/secretfire/lang/tr_tr.json");
    private static final Path FABRIC_MOD = Path.of("src/main/resources/fabric.mod.json");

    private static final String[] BANNED_WORDS = {
            "spectacular", "delve", "tapestry", "testament", "unleash",
            "seamless", "elevate", "GTA", "player-friendly"
    };

    private static final Pattern KV = Pattern.compile("^\\s*\"([^\"]+)\"\\s*:\\s*\"(.*)\"\\s*,?\\s*$");
    private static final int MAX_HINT_LENGTH = 75;
    private static final int MAX_CONFIG_DESC_LENGTH = 68;

    private AuthenticityAndClarityTest() {
    }

    public static void verify() {
        verifyNoEmDashes();
        verifyNoBuzzwords();
        verifyCopyLength();
        verifyLangParity();
    }

    private static void verifyNoEmDashes() {
        for (Path file : new Path[]{EN_US, TR_TR, FABRIC_MOD}) {
            String content = read(file);
            assertTrue(!content.contains("\u2014"), "Em dash found in " + file.getFileName());
            assertTrue(!content.contains(" -- "), "Double hyphen as a dash found in " + file.getFileName());
        }
    }

    private static void verifyNoBuzzwords() {
        String mod = read(FABRIC_MOD).toLowerCase(java.util.Locale.ROOT);
        for (String word : BANNED_WORDS) {
            assertTrue(!mod.contains(word.toLowerCase(java.util.Locale.ROOT)),
                    "Buzzword '" + word + "' found in fabric.mod.json");
        }
    }

    private static void verifyCopyLength() {
        for (Path file : new Path[]{EN_US, TR_TR}) {
            for (String[] pair : entries(file)) {
                String key = pair[0];
                int length = pair[1].length();
                if (key.startsWith("hint.secretfire.")) {
                    assertTrue(length <= MAX_HINT_LENGTH,
                            "Hint too long (" + length + "): " + key + " in " + file.getFileName());
                }
                if (key.startsWith("screen.secretfire.config.") && key.endsWith(".desc")) {
                    assertTrue(length <= MAX_CONFIG_DESC_LENGTH,
                            "Config description too long (" + length + "): " + key + " in " + file.getFileName());
                }
            }
        }
    }

    private static void verifyLangParity() {
        Set<String> en = keys(EN_US);
        Set<String> tr = keys(TR_TR);
        List<String> missingInTr = new ArrayList<>();
        List<String> missingInEn = new ArrayList<>();
        for (String key : en) {
            if (!tr.contains(key)) {
                missingInTr.add(key);
            }
        }
        for (String key : tr) {
            if (!en.contains(key)) {
                missingInEn.add(key);
            }
        }
        assertTrue(missingInTr.isEmpty(), "Missing in tr_tr.json: " + missingInTr);
        assertTrue(missingInEn.isEmpty(), "Missing in en_us.json: " + missingInEn);
    }

    private static List<String[]> entries(Path file) {
        List<String[]> out = new ArrayList<>();
        for (String line : lines(file)) {
            Matcher m = KV.matcher(line);
            if (m.matches()) {
                out.add(new String[]{m.group(1), m.group(2)});
            }
        }
        return out;
    }

    private static Set<String> keys(Path file) {
        Set<String> set = new LinkedHashSet<>();
        for (String[] pair : entries(file)) {
            set.add(pair[0]);
        }
        return set;
    }

    private static List<String> lines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError("Verification failed reading " + file + ": " + e.getMessage());
        }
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
