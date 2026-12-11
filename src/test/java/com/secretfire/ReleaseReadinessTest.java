package com.secretfire;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Release-readiness verification suite:
 * - Zero UTF-8 BOMs and valid JSON syntax across all src/main/resources/**\/*.json files
 * - Required metadata fields in fabric.mod.json
 * - Zero client-only imports in server/common Java packages (dedicated server safety)
 */
public final class ReleaseReadinessTest {

    private static final Path RESOURCES_DIR = Path.of("src/main/resources");
    private static final Path JAVA_ROOT = Path.of("src/main/java/com/secretfire");
    private static final Path RUST_SRC_ROOT = Path.of("rust-core/src");
    private static final Path NATIVES_DIR = Path.of("src/main/resources/natives");
    private static final List<String> COMMON_PACKAGES = List.of(
            "block", "entity", "item", "world", "worldgen", "journal", "network", "config", "nativebridge", "text", "sound", "particle"
    );
    private static final List<String> FORBIDDEN_LOCAL_PATH_PREFIXES = List.of(
            "c:\\users\\", "c:/users/", "/users/"
    );

    private ReleaseReadinessTest() {
    }

    public static void main(String[] args) throws IOException {
        verifyAll();
        System.out.println("ReleaseReadinessTest PASSED");
    }

    public static void verifyAll() throws IOException {
        verifyAllResourceJsonFiles();
        verifyFabricModJson();
        verifyNoClientImportsInCommonPackages();
        verifyNoLocalPathsInDistributedSources();
        verifyNoLocalPathsInNativeBinaries();
    }

    public static void verifyAllResourceJsonFiles() throws IOException {
        try (Stream<Path> files = Files.walk(RESOURCES_DIR)) {
            List<Path> jsonFiles = files.filter(p -> p.toString().endsWith(".json")).toList();
            check(!jsonFiles.isEmpty(), "Expected resource JSON files");
            for (Path file : jsonFiles) {
                byte[] bytes = Files.readAllBytes(file);
                check(!hasUtf8Bom(bytes), "UTF-8 BOM found in resource JSON: " + file);
                String content = new String(bytes, StandardCharsets.UTF_8);
                JsonParser.parseString(content);
            }
        }
    }

    public static void verifyFabricModJson() throws IOException {
        Path modJson = RESOURCES_DIR.resolve("fabric.mod.json");
        check(Files.isRegularFile(modJson), "fabric.mod.json must exist");
        JsonObject root = JsonParser.parseString(Files.readString(modJson, StandardCharsets.UTF_8)).getAsJsonObject();
        check(root.has("schemaVersion"), "fabric.mod.json missing schemaVersion");
        check(root.has("id") && "secretfire".equals(root.get("id").getAsString()), "fabric.mod.json invalid id");
        check(root.has("version"), "fabric.mod.json missing version");
        check(root.has("depends") && root.get("depends").isJsonObject(), "fabric.mod.json missing depends");
        check(root.has("mixins") && root.get("mixins").isJsonArray(), "fabric.mod.json missing mixins");
    }

    public static void verifyNoClientImportsInCommonPackages() throws IOException {
        for (String pkg : COMMON_PACKAGES) {
            Path dir = JAVA_ROOT.resolve(pkg);
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(dir)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    String src = Files.readString(file, StandardCharsets.UTF_8);
                    check(!src.contains("import net.minecraft.client."),
                            "Client-only Minecraft import in common package: " + file);
                    check(!src.contains("import com.secretfire.client."),
                            "Client-only mod import in common package: " + file);
                }
            }
        }
    }

    public static void verifyNoLocalPathsInDistributedSources() throws IOException {
        List<Path> roots = List.of(Path.of("src/main"), RUST_SRC_ROOT, Path.of("rust-core/Cargo.toml"));
        for (Path root : roots) {
            if (!Files.exists(root)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String name = file.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
                    if (!(name.endsWith(".java") || name.endsWith(".rs") || name.endsWith(".json")
                            || name.endsWith(".toml") || name.endsWith(".fsh") || name.endsWith(".vsh")
                            || name.endsWith(".mcmeta"))) {
                        continue;
                    }
                    String lower = Files.readString(file, StandardCharsets.UTF_8).toLowerCase(java.util.Locale.ROOT);
                    for (String prefix : FORBIDDEN_LOCAL_PATH_PREFIXES) {
                        check(!lower.contains(prefix), "Local machine path '" + prefix + "' found in " + file);
                    }
                }
            }
        }
    }

    public static void verifyNoLocalPathsInNativeBinaries() throws IOException {
        if (!Files.isDirectory(NATIVES_DIR)) {
            return;
        }
        try (Stream<Path> files = Files.walk(NATIVES_DIR)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                String name = file.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
                if (!(name.endsWith(".dll") || name.endsWith(".so") || name.endsWith(".dylib"))) {
                    continue;
                }
                String ascii = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1)
                        .toLowerCase(java.util.Locale.ROOT);
                for (String prefix : FORBIDDEN_LOCAL_PATH_PREFIXES) {
                    check(!ascii.contains(prefix), "Local machine path '" + prefix + "' leaked into native binary " + file);
                }
            }
        }
    }

    private static boolean hasUtf8Bom(byte[] bytes) {
        return bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF
                && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
