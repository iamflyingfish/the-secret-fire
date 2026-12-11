package com.secretfire.nativebridge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Extracts and loads the platform-matched secret_fire_core native library from JAR resources.
 * Never crashes the JVM on unsupported platforms: exposes {@link #isLoaded()} so callers drop
 * transparently to pure-Java fallback paths.
 */
public final class NativeLoader {
    private static final Logger LOGGER = LoggerFactory.getLogger("SecretFire/NativeLoader");
    private static volatile boolean attempted = false;
    private static volatile boolean loaded = false;

    private NativeLoader() {}

    public static synchronized boolean load() {
        if (attempted) {
            return loaded;
        }
        attempted = true;

        String osArchDir = detectOsArchDir();
        String libFileName = detectLibFileName();
        String resourcePath = "/natives/" + osArchDir + "/" + libFileName;

        try (InputStream in = NativeLoader.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                LOGGER.warn("Native library {} not bundled for this platform; enabling pure-Java fallback mode.", resourcePath);
                loaded = false;
                return false;
            }

            Path extracted = extractToStableLocation(in.readAllBytes(), libFileName);
            System.load(extracted.toAbsolutePath().toString());
            loaded = true;
            LOGGER.info("Loaded Secret Fire native core from {}", resourcePath);
            return true;
        } catch (Throwable t) {
            loaded = false;
            LOGGER.warn("Unable to initialize native library {} ({}); falling back to pure-Java execution.",
                    resourcePath, t.toString());
            return false;
        }
    }

    /**
     * Extracts into {@code <tmp>/secret_fire_natives/<sha256>/<lib>}. A loaded DLL cannot be deleted on
     * Windows, so the old random temp directory leaked one copy per launch. A content-hash path is reused
     * across launches and never overwrites a library another running instance has loaded.
     */
    private static Path extractToStableLocation(byte[] bytes, String libFileName) throws Exception {
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        Path dir = Path.of(System.getProperty("java.io.tmpdir"), "secret_fire_natives", hash);
        Path target = dir.resolve(libFileName);
        if (Files.isRegularFile(target) && Files.size(target) == bytes.length) {
            return target;
        }
        Files.createDirectories(dir);
        Path partial = Files.createTempFile(dir, libFileName, ".part");
        try {
            Files.write(partial, bytes);
            try {
                Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicFailed) {
                if (!(Files.isRegularFile(target) && Files.size(target) == bytes.length)) {
                    Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } finally {
            Files.deleteIfExists(partial);
        }
        return target;
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static void markUnavailable(Throwable cause) {
        if (loaded) {
            loaded = false;
            LOGGER.warn("Disabling native bridge after linkage error ({}); continuing in pure-Java fallback mode.",
                    cause != null ? cause.toString() : "unknown");
        }
    }

    private static String detectOsArchDir() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);

        String osPart = os.contains("win") ? "windows" : (os.contains("mac") ? "macos" : "linux");
        String archPart = (arch.equals("aarch64") || arch.equals("arm64")) ? "aarch64" : "x86_64";
        return osPart + "-" + archPart;
    }

    private static String detectLibFileName() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return "secret_fire_core.dll";
        }
        if (os.contains("mac")) {
            return "libsecret_fire_core.dylib";
        }
        return "libsecret_fire_core.so";
    }
}
