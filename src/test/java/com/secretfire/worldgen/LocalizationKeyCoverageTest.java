package com.secretfire.worldgen;

import com.google.gson.Gson;
import com.secretfire.text.Tx;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Localization contract: every key the code or the Rust core mentions exists in both lang files,
 * the two files stay key-for-key equal, and markers resolve, including nested ones.
 */
public final class LocalizationKeyCoverageTest {
    private static final Pattern KEY = Pattern.compile("(?:⟦|Tx\\.s\\(\"|Tx\\.m\\(\")(secretfire\\.[a-z0-9_.]+)");

    private LocalizationKeyCoverageTest() {
    }

    public static void verify() {
        Map<String, Object> tr = lang("tr_tr");
        Map<String, Object> en = lang("en_us");
        assertTrue(tr.keySet().equals(en.keySet()), "tr_tr and en_us must hold the same keys");
        List<String> missing = new ArrayList<>();
        int referenced = 0;
        for (Path root : List.of(Path.of("src/main/java"), Path.of("rust-core/src"))) {
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".java") || p.toString().endsWith(".rs")).toList()) {
                    if (file.endsWith("Tx.java")) {
                        continue;
                    }
                    Matcher m = KEY.matcher(Files.readString(file, StandardCharsets.UTF_8));
                    while (m.find()) {
                        referenced++;
                        if (!tr.containsKey(m.group(1))) {
                            missing.add(file.getFileName() + ": " + m.group(1));
                        }
                    }
                }
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        }
        assertTrue(missing.isEmpty(), "Keys used in code but absent from the lang files: " + missing);
        assertTrue(referenced > 1000, "The code is expected to reference the moved text through keys");

        String plain = "no markers here";
        assertTrue(plain.equals(Tx.resolve(plain)), "Plain strings (and old saves) pass through unchanged");
        String inner = Tx.m("secretfire.compass.target_prefix");
        String nested = Tx.resolve(Tx.m("secretfire.altar.rekindled", inner, "x"));
        assertTrue(!Tx.hasMarkers(nested) && nested.contains("x"), "Nested markers must resolve: " + nested);
        assertTrue("a ⟦ b".equals(Tx.resolve("a ⟦ b")), "An unmatched bracket is kept as text");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> lang(String name) {
        try {
            return new Gson().fromJson(Files.readString(
                    Path.of("src/main/resources/assets/secretfire/lang/" + name + ".json"), StandardCharsets.UTF_8), Map.class);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
