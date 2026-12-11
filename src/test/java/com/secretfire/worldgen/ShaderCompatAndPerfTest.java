package com.secretfire.worldgen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Shaderpack compatibility and frame-time contract.
 *
 * Under a shaderpack the mod was paying for work nobody could see: additive particles were CPU-sorted
 * every frame, every draw asked Iris for its state through a reflective MethodHandle, the Dead Earth
 * sky dome rebuilt 900 sin/cos values and 700+ stars behind the player each frame, emissive entity
 * layers ran again inside the shadow pass, and eleven prewarmers were probed on every tick forever.
 * These assertions pin the fixes so a later refactor cannot quietly put the cost back.
 */
public final class ShaderCompatAndPerfTest {
    private static final Path IRIS = Path.of("src/main/java/com/secretfire/client/compat/IrisCompat.java");
    private static final Path DOME = Path.of("src/main/java/com/secretfire/client/SecretFireSpaceDomeRenderer.java");
    private static final Path CLIENT = Path.of("src/main/java/com/secretfire/client/SecretFireClient.java");
    private static final Path VOXEL = Path.of("src/main/java/com/secretfire/client/VoxelSwarmWorldRenderer.java");
    private static final Path KNIGHT = Path.of("src/main/java/com/secretfire/client/EmberKnightBossRenderer.java");
    private static final Path LANTERN_BE = Path.of("src/main/java/com/secretfire/client/EmberLanternBlockEntityRenderer.java");
    private static final Path HUNTER = Path.of("src/main/java/com/secretfire/client/SeismicHunterRenderer.java");
    private static final Path CRUSTACEAN = Path.of("src/main/java/com/secretfire/client/IronSulfideCrustaceanRenderer.java");
    private static final Path RESOURCES = Path.of("src/main/resources");

    private ShaderCompatAndPerfTest() {
    }

    public static void verify() {
        verifyAdditiveSortingRemoved();
        verifyShaderStateCache();
        verifyBatchResilience();
        verifySkyDomeFrameCost();
        verifyShadowPassGuards();
        verifyClientTickWork();
        verifyVoxelBufferGrowth();
        verifyResourceHygiene();
    }

    /**
     * Shift+V drew the swarm into a fixed-capacity ByteBufferBuilder sized by a voxel estimate, so one
     * extra voxel past the guess threw "Maximum capacity of ByteBufferBuilder exceeded" and killed the
     * frame. The builder must be able to grow.
     */
    private static void verifyVoxelBufferGrowth() {
        String voxel = read(VOXEL);
        assertTrue(!voxel.contains("ByteBufferBuilder.exactlySized("),
                "Voxel swarm buffers must grow, never be capped at an estimate");
        assertTrue(voxel.contains("new ByteBufferBuilder(") || voxel.contains("GfxBridge.borrowScratchByteBuffer("),
                "Voxel swarm must use a growable/pooled ByteBufferBuilder");
        assertTrue(voxel.contains("IrisCompat.isRenderTargetValid(mainTarget)"),
                "Voxel swarm must validate the render target before drawing");
    }

    private static void verifyAdditiveSortingRemoved() {
        String iris = read(IRIS);
        String additive = section(iris, "public static RenderType particleAdditive(", "public static RenderType particleXrayAdditive(");
        assertTrue(!hasCall(additive, ".sortOnUpload()"),
                "Additive particles are order independent; sorting them every frame is pure CPU loss");

        String translucent = section(iris, "public static RenderType particleTranslucent(", "public static RenderType particleAdditive(");
        assertTrue(hasCall(translucent, ".sortOnUpload()"),
                "Translucent particles still need depth sorting, so that flag must stay");
    }

    /** True when the builder call actually appears, ignoring comments that merely mention it. */
    private static boolean hasCall(String text, String call) {
        for (String rawLine : text.split("\n")) {
            String line = rawLine.trim();
            if (line.startsWith("//") || line.startsWith("*") || line.startsWith("/*")) {
                continue;
            }
            if (line.contains(call)) {
                return true;
            }
        }
        return false;
    }

    private static void verifyShaderStateCache() {
        String iris = read(IRIS);
        assertTrue(iris.contains("private static volatile boolean cachedShaderPackInUse"),
                "Shaderpack state must be cached, not re-queried per draw");
        assertTrue(iris.contains("public static void refreshShaderPackState()"),
                "A refresh entry point must exist for the per-frame and per-tick refreshes");
        assertTrue(iris.contains("SHADER_STATE_TTL_NANOS"),
                "The cache needs a time-to-live so a shaderpack toggle is still picked up");
        assertTrue(iris.contains("public static boolean isRenderTargetValid("),
                "Post-Iris passes need one shared render target validity check");
    }

    private static void verifyBatchResilience() {
        String iris = read(IRIS);
        assertTrue(iris.contains("preparedRenderTypes"),
                "RenderType.prepare() must be deduplicated per frame");
        assertTrue(iris.contains("loggedDrawGroupFailure"),
                "A rejected draw must be logged once, not thrown into the game loop");
        assertTrue(iris.contains("prepareStagedRenderTypes"),
                "Textures must still be prepared outside the render pass");
    }

    private static void verifySkyDomeFrameCost() {
        String dome = read(DOME);
        assertTrue(dome.contains("ensureIrisDomeGridCache()"),
                "Dome ring trigonometry must be precomputed once");
        assertTrue(dome.contains("irisDomeLonCos") && dome.contains("irisDomeLatY"),
                "The cached dome tables must actually be used by the emit loop");
        assertTrue(dome.contains("SCRATCH_CAM_FORWARD"),
                "Stars and dome quads behind the camera must be culled");
        assertTrue(dome.contains("IRIS_STAR_CULL_DOT") && dome.contains("IRIS_DOME_CULL_DOT"),
                "The cull thresholds must be explicit named constants");
        assertTrue(dome.contains("scaledIrisStarCount()") && dome.contains("scaledIrisDustCount()"),
                "Sky star and dust counts must follow the particle density setting");
        assertTrue(dome.contains("getParticleDensityMode()"),
                "The dome must read the user's particle density mode");

        int domeStart = dome.indexOf("private static void renderDeadEarthIrisLayers(");
        assertTrue(domeStart > 0, "Dead Earth sky layer renderer must exist");
        String renderer = section(dome, "private static void renderDeadEarthIrisLayers(", "private static void renderDeadEarthPlanetIris(");
        assertTrue(!renderer.contains("Mth.cos(p0)"),
                "Per-frame longitude cosines must come from the cache, not be recomputed");
    }

    private static void verifyShadowPassGuards() {
        String knight = read(KNIGHT);
        int shadowChecks = count(knight, "IrisCompat.isRenderingShadowPass()");
        assertTrue(shadowChecks >= 2,
                "Ember Knight emissive passes must be skipped inside the Iris shadow pass, found " + shadowChecks);

        assertTrue(read(LANTERN_BE).contains("!IrisCompat.isRenderingShadowPass()"),
                "The lantern block entity flame must not draw into the shadow map");
        assertTrue(read(HUNTER).contains("IrisCompat.isRenderingShadowPass()"),
                "Seismic Hunter debug overlays must skip the shadow pass");
        assertTrue(read(CRUSTACEAN).contains("IrisCompat.isRenderingShadowPass()"),
                "Crustacean debug overlays must skip the shadow pass");
    }

    private static void verifyClientTickWork() {
        String client = read(CLIENT);
        assertTrue(client.contains("private static boolean prewarmCompleted"),
                "Prewarm must be able to finish and stop costing a tick comparison chain");
        assertTrue(client.contains("!prewarmCompleted"),
                "The tick loop must short-circuit once every stage is warm");
        assertTrue(client.contains("IrisCompat.refreshShaderPackState()"),
                "The client tick must refresh the cached shader state");
        assertTrue(client.contains("IrisCompat.isRenderTargetValid(mainTarget)"),
                "Post-Iris rendering must validate the render target before opening a pass");
    }

    private static void verifyResourceHygiene() {
        try (Stream<Path> files = Files.walk(RESOURCES)) {
            long strays = files.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".bbmodel"))
                    .count();
            assertTrue(strays == 0, "Blockbench project files must not ship inside the mod jar");
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot scan " + RESOURCES + ": " + ex.getMessage(), ex);
        }
    }

    private static String section(String text, String startMarker, String endMarker) {
        int start = text.indexOf(startMarker);
        if (start < 0) {
            return "";
        }
        int end = text.indexOf(endMarker, start + startMarker.length());
        return end < 0 ? text.substring(start) : text.substring(start, end);
    }

    private static int count(String haystack, String needle) {
        int total = 0;
        int at = haystack.indexOf(needle);
        while (at >= 0) {
            total++;
            at = haystack.indexOf(needle, at + needle.length());
        }
        return total;
    }

    private static String read(Path path) {
        try {
            return com.secretfire.TestText.expand(Files.readString(path, StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot read " + path + ": " + ex.getMessage(), ex);
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
