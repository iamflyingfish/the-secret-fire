package com.secretfire;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Verifies localization integrity across tr_tr.json, en_us.json, and data JSON files:
 * - UTF-8 without BOM, valid JSON, zero duplicate keys
 * - 100% key parity between tr_tr.json and en_us.json
 * - Format specifier (%s, %d, %1$s, %%) parity between languages
 * - Zero hardcoded "text" fields in advancement data JSONs
 */
public final class LocalizationIntegrityTest {

    private static final Path LANG_DIR = Path.of("src/main/resources/assets/secretfire/lang");
    private static final Path ADVANCEMENTS_DIR = Path.of("src/main/resources/data/secretfire/advancement");
    private static final Pattern FORMAT_SPECIFIER = Pattern.compile("%(?:\\d+\\$)?[s%]");
    private static final Pattern UNSUPPORTED_FORMAT_SPECIFIER = Pattern.compile("%(?:\\d+\\$)?[a-rt-zA-Z]");

    private LocalizationIntegrityTest() {
    }

    public static void main(String[] args) throws IOException {
        verifyAll();
        System.out.println("LocalizationIntegrityTest PASSED");
    }

    public static void verifyAll() throws IOException {
        verifyLangFiles();
        verifyAdvancements();
        verifyParameterizedResolution();
    }

    public static void verifyLangFiles() throws IOException {
        Path trPath = LANG_DIR.resolve("tr_tr.json");
        Path enPath = LANG_DIR.resolve("en_us.json");

        byte[] trBytes = Files.readAllBytes(trPath);
        byte[] enBytes = Files.readAllBytes(enPath);

        check(!hasUtf8Bom(trBytes), "tr_tr.json must not have a UTF-8 BOM");
        check(!hasUtf8Bom(enBytes), "en_us.json must not have a UTF-8 BOM");

        String trRaw = new String(trBytes, StandardCharsets.UTF_8);
        String enRaw = new String(enBytes, StandardCharsets.UTF_8);

        List<String> trDups = findDuplicateKeys(trRaw);
        List<String> enDups = findDuplicateKeys(enRaw);
        check(trDups.isEmpty(), "Duplicate keys in tr_tr.json: " + trDups);
        check(enDups.isEmpty(), "Duplicate keys in en_us.json: " + enDups);

        JsonObject trObj = JsonParser.parseString(trRaw).getAsJsonObject();
        JsonObject enObj = JsonParser.parseString(enRaw).getAsJsonObject();

        Set<String> onlyInTr = new HashSet<>(trObj.keySet());
        onlyInTr.removeAll(enObj.keySet());
        Set<String> onlyInEn = new HashSet<>(enObj.keySet());
        onlyInEn.removeAll(trObj.keySet());

        check(onlyInTr.isEmpty(), "Keys only in tr_tr.json: " + onlyInTr);
        check(onlyInEn.isEmpty(), "Keys only in en_us.json: " + onlyInEn);

        for (String key : trObj.keySet()) {
            String trVal = trObj.get(key).getAsString();
            String enVal = enObj.get(key).getAsString();
            check(!trVal.isEmpty() && !enVal.isEmpty(), "Empty translation value for key: " + key);
            check(!trVal.startsWith("SKETCH_") && !enVal.startsWith("SKETCH_"),
                    "Internal sketch constant leaked into lang file for key: " + key);
            check(!UNSUPPORTED_FORMAT_SPECIFIER.matcher(trVal).find(),
                    "Unsupported format specifier (Minecraft/Tx only supports %s, %1$s, %%) in tr_tr.json for key: " + key);
            check(!UNSUPPORTED_FORMAT_SPECIFIER.matcher(enVal).find(),
                    "Unsupported format specifier (Minecraft/Tx only supports %s, %1$s, %%) in en_us.json for key: " + key);
            List<String> trFmts = extractSpecifiers(trVal);
            List<String> enFmts = extractSpecifiers(enVal);
            check(trFmts.equals(enFmts), "Format specifier mismatch for key: " + key + " (" + trFmts + " vs " + enFmts + ")");
        }

        for (String requiredKey : List.of(
                "modmenu.nameTranslation.secretfire",
                "modmenu.descriptionTranslation.secretfire",
                "dimension.secretfire.dead_earth",
                "secretfire.compass.t042",
                "secretfire.journalui.sketch_portal_gate"
        )) {
            check(trObj.has(requiredKey) && enObj.has(requiredKey), "Missing required localization key: " + requiredKey);
        }
    }

    public static void verifyParameterizedResolution() {
        List<String> samples = List.of(
                com.secretfire.text.Tx.m("secretfire.compass.far_bearing", "⟦secretfire.compass.t019⟧", "⟦secretfire.compass.t042⟧", 120),
                com.secretfire.text.Tx.m("secretfire.compass.eclipse_bearing", "⟦secretfire.compass.t001⟧", "⟦secretfire.compass.t042⟧", 84),
                com.secretfire.text.Tx.m("secretfire.compass.horizon_bearing", "⟦secretfire.compass.t001⟧", "⟦secretfire.compass.t042⟧", 84),
                com.secretfire.text.Tx.m("secretfire.compass.t039", 18),
                com.secretfire.text.Tx.m("secretfire.compass.main_hearth_hint", "⟦secretfire.compass.t042⟧", 64),
                com.secretfire.text.Tx.m("secretfire.world.t003", 2),
                com.secretfire.text.Tx.m("secretfire.world.t010", 5, 1),
                com.secretfire.text.Tx.m("secretfire.world.t028", "Note", 10, -20),
                com.secretfire.text.Tx.m("secretfire.world.t035", 2, 3),
                com.secretfire.text.Tx.m("secretfire.world.t042", 85),
                com.secretfire.text.Tx.m("secretfire.journal.tablets_ready", 3),
                com.secretfire.text.Tx.m("secretfire.journal.tablets_need_more", 1),
                com.secretfire.text.Tx.m("secretfire.journal.t112", 1, 64, -5),
                com.secretfire.text.Tx.m("secretfire.journal.t115", 0, -40, 0),
                com.secretfire.text.Tx.m("secretfire.journal.t117", 25),
                com.secretfire.text.Tx.m("secretfire.journal.t119", 12, 70, 34),
                com.secretfire.text.Tx.m("secretfire.journal.t200", 4, 50, -9)
        );
        for (String marker : samples) {
            String resolved = com.secretfire.text.Tx.resolve(marker);
            check(!com.secretfire.text.Tx.hasMarkers(resolved), "Unresolved marker in: " + resolved);
            check(!resolved.contains("%s"), "Unexpanded %s placeholder in: " + resolved);
        }
        String tether = com.secretfire.text.Tx.resolve(com.secretfire.text.Tx.m("secretfire.world.t035", 2, 3));
        check("Energy tether severed (2/3)".equals(tether), "Unexpected tether format: " + tether);
        String lantern = com.secretfire.text.Tx.resolve(com.secretfire.text.Tx.m("secretfire.world.t042", 85));
        check("Heat Charge: 85% ".equals(lantern), "Unexpected lantern charge format: " + lantern);
    }

    public static void verifyAdvancements() throws IOException {
        if (!Files.isDirectory(ADVANCEMENTS_DIR)) {
            return;
        }
        try (Stream<Path> files = Files.walk(ADVANCEMENTS_DIR)) {
            List<Path> jsonFiles = files.filter(p -> p.toString().endsWith(".json")).toList();
            check(!jsonFiles.isEmpty(), "Expected advancement JSON files");
            for (Path file : jsonFiles) {
                JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
                assertNoHardcodedTextField(root, file.toString());
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static boolean hasUtf8Bom(byte[] bytes) {
        return bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF
                && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF;
    }

    private static List<String> findDuplicateKeys(String json) throws IOException {
        Set<String> seen = new HashSet<>();
        List<String> dups = new ArrayList<>();
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                if (!seen.add(name)) {
                    dups.add(name);
                }
                reader.skipValue();
            }
            reader.endObject();
        }
        return dups;
    }

    private static List<String> extractSpecifiers(String value) {
        List<String> out = new ArrayList<>();
        Matcher m = FORMAT_SPECIFIER.matcher(value);
        while (m.find()) {
            out.add(m.group());
        }
        Collections.sort(out);
        return out;
    }

    private static void assertNoHardcodedTextField(JsonElement element, String filePath) {
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            check(!obj.has("text"), "Hardcoded 'text' field found in " + filePath);
            for (String key : obj.keySet()) {
                assertNoHardcodedTextField(obj.get(key), filePath);
            }
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                assertNoHardcodedTextField(child, filePath);
            }
        }
    }
}
