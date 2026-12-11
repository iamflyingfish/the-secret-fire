package com.secretfire;

import com.google.gson.Gson;
import com.secretfire.text.Tx;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Source-contract tests read the Java sources. Since the wording moved into the lang files, this puts the
 * Turkish text back where a key or marker stands, so those tests keep asserting what the player reads.
 */
public final class TestText {
    private static final Pattern CALL = Pattern.compile("com\\.secretfire\\.text\\.Tx\\.s\\(\"([a-z0-9_.]+)\"\\)");
    private static final Pattern SIMPLE_MARKER = Pattern.compile("⟦([a-z0-9_.]+)⟧");
    private static final Map<String, String> TR_TABLE = loadTurkishTable();

    private TestText() {
    }

    public static String expand(String source) {
        String normalized = source == null ? "" : source.replace("\r\n", "\n").replace('\r', '\n');
        Matcher call = CALL.matcher(normalized);
        StringBuilder out = new StringBuilder();
        while (call.find()) {
            call.appendReplacement(out, Matcher.quoteReplacement("\"" + escape(tr(call.group(1))) + "\""));
        }
        call.appendTail(out);
        String expanded = out.toString().replace("com.secretfire.text.Tx.c(", "Component.literal(");
        return expandMarkers(expanded);
    }

    private static String expandMarkers(String text) {
        if (!Tx.hasMarkers(text)) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        for (String line : text.split("\n", -1)) {
            out.append(Tx.hasMarkers(line) ? escape(resolveTurkishMarkers(line)).replace("\\\"", "\"") : line).append('\n');
        }
        out.setLength(out.length() - 1);
        return out.toString();
    }

    private static String resolveTurkishMarkers(String line) {
        Matcher m = SIMPLE_MARKER.matcher(line);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(tr(m.group(1))));
        }
        m.appendTail(out);
        String partial = out.toString();
        return Tx.hasMarkers(partial) ? Tx.resolve(partial) : partial;
    }

    private static String tr(String key) {
        return TR_TABLE.getOrDefault(key, Tx.s(key));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> loadTurkishTable() {
        try (InputStream in = TestText.class.getResourceAsStream("/assets/secretfire/lang/tr_tr.json")) {
            if (in != null) {
                try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                    Map<String, String> table = new Gson().fromJson(reader, Map.class);
                    if (table != null) {
                        return table;
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall back to Tx.s(key) if tr_tr.json is unavailable.
        }
        return Map.of();
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }
}
