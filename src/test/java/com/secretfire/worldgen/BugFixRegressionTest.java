package com.secretfire.worldgen;

import com.secretfire.nativebridge.SpatialVibrationGridFallback;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Regression checks for security, packet bounds, landing claims, per-dimension state,
 * worldgen queue isolation, and mixin redirect safety. Rust-side checks live in cargo tests.
 */
public final class BugFixRegressionTest {
    private static final Path SRC = Path.of("src/main/java/com/secretfire");
    private static final Path LANG = Path.of("src/main/resources/assets/secretfire/lang");

    private BugFixRegressionTest() {
    }

    public static void verify() {
        verifySpatialGridSurvivesInfiniteRadius();
        verifyCosmicVisionNeedsServerSession();
        verifyPacketCapsMatch();
        verifyClaimsHappenOnLanding();
        verifyPerDimensionState();
        verifyWorldgenQueue();
        verifyNoHardRedirects();
        verifyBridgeHardening();
        verifyItemAndBlockFixes();
        verifyClientLifecycle();
        verifyLangFiles();
    }

    /** An infinite radius overflowed the int cell loop in the Java fallback and never returned. */
    private static void verifySpatialGridSurvivesInfiniteRadius() {
        int[] out = new int[2];
        long start = System.nanoTime();
        int matched = SpatialVibrationGridFallback.matchHunters(
                2,
                new double[] {0.0, Double.NaN},
                new double[] {64.0, 64.0},
                new double[] {0.0, 0.0},
                new float[] {Float.POSITIVE_INFINITY, 16.0f},
                1,
                new double[] {4.0},
                new double[] {64.0},
                new double[] {0.0},
                new float[] {12.0f},
                out
        );
        // An infinite emitter radius is ignored (as in spatial_grid.rs) and must also return at once.
        int[] outInf = new int[1];
        SpatialVibrationGridFallback.matchHunters(1, new double[] {0.0}, new double[] {64.0}, new double[] {0.0},
                new float[] {Float.POSITIVE_INFINITY}, 1, new double[] {4.0}, new double[] {64.0}, new double[] {0.0},
                new float[] {Float.POSITIVE_INFINITY}, outInf);
        long ms = (System.nanoTime() - start) / 1_000_000L;
        assertTrue(ms < 2_000L, "Spatial grid fallback must cap an infinite probe radius (took " + ms + " ms)");
        assertTrue(matched == 1 && out[0] == 0, "Finite hunter must still match the nearby emitter");
        assertTrue(out[1] == -1, "A NaN hunter must report no match");
        // Short arrays must never index out of bounds.
        int none = SpatialVibrationGridFallback.matchHunters(5, new double[1], new double[1], new double[1], new float[1],
                3, new double[1], new double[1], new double[1], new float[1], new int[1]);
        assertTrue(none >= 0, "Short arrays must be clamped, not overrun");
    }

    private static void verifyCosmicVisionNeedsServerSession() {
        String manager = read(SRC.resolve("world/CosmicVisionManager.java"));
        String handle = section(manager, "public static void handleAction(", "private static ServerPlayer findPlayer(");
        assertTrue(!handle.contains("ACTIVE_SESSIONS.put("),
                "handleAction must never create a session from a client packet (30 s invulnerability per packet)");
        assertTrue(handle.contains("session == null") && handle.contains("vowChosen"),
                "Vision actions need a live server session and allow one vow per vision");
        assertTrue(handle.contains("choice < 1 || choice > 3"), "Vow choice must be bounds-checked");
        assertTrue(read(SRC.resolve("network/CosmicVisionActionPayload.java")).contains("ByteBufCodecs.stringUtf8(32)"),
                "Vision action string must be length-capped on the wire");
        String mod = read(SRC.resolve("SecretFireMod.java"));
        assertTrue(mod.contains("\"cosmic_vision\"") && mod.contains("\"close_communion\""),
                "Vision and communion-close packets must be rate limited");
        assertTrue(mod.contains("payload.remote() && !FireObserver.isRemoteCommunionActive("),
                "A remote close is only valid while a remote communion is open");
    }

    private static void verifyPacketCapsMatch() {
        String journal = read(SRC.resolve("journal/EngineerJournalData.java"));
        String encoder = section(journal, "public static final StreamCodec<RegistryFriendlyByteBuf, EngineerJournalData> STREAM_CODEC",
                "buf -> {");
        assertTrue(encoder.contains("WIRE_MAX_TOPICS") && encoder.contains("WIRE_MAX_RELICS") && encoder.contains("WIRE_MAX_SKETCHES"),
                "Journal encoder must apply the decoder's caps");
        String seeker = read(SRC.resolve("network/SeekerPulsePayload.java"));
        String seekerEncoder = section(seeker, "(buf, val) -> {", "buf -> {");
        assertTrue(seekerEncoder.contains("Math.min(MAX_TARGETS"), "Seeker pulse encoder must cap targets like the decoder");
    }

    private static void verifyClaimsHappenOnLanding() {
        String relay = read(SRC.resolve("world/SignalRelayManager.java"));
        assertTrue(section(relay, "private static void completeRelayTouchdown(", "private static void buildCarvedSignalRelayPod(")
                        .contains("tryClaimRelayPodDrop()"),
                "The relay may only be claimed once it has landed");
        assertTrue(!section(relay, "public static void onWorldTick(", "private static void tickActiveDescent(")
                        .contains("tryClaimRelayPodDrop()"),
                "Claiming at launch lost Tablet #0 forever when the chunk unloaded mid-descent");
        String meteor = read(SRC.resolve("world/OpeningMeteorManager.java"));
        assertTrue(section(meteor, "private static void completeCraterImpact(", "private static void placeCraterRelicChest(")
                        .contains("tryClaimOpeningMeteor()"),
                "The opening meteor may only be claimed on impact");
    }

    private static void verifyPerDimensionState() {
        String thermal = read(SRC.resolve("world/ThermalFieldManager.java"));
        assertTrue(thermal.contains("ResourceKey<net.minecraft.world.level.Level>, Set<BlockPos>> LIT_HEATERS"),
                "Lit heaters must be tracked per dimension");
        String ice = read(SRC.resolve("block/BrittleMethaneIceBlock.java"));
        assertTrue(ice.contains("ResourceKey<Level>, Map<Long, CrackProgress>> ACTIVE_CRACKS")
                        && ice.contains("affectNeighborsAfterRemoval"),
                "Ice crack timers must be per dimension and dropped when the block is removed");
        String grid = read(SRC.resolve("world/SeismicSpatialGridManager.java"));
        assertTrue(section(grid, "void ensureHunterCap(", "void ensureEmitterCap(").contains("Arrays.copyOf(hunterX"),
                "Growing the hunter arrays mid-fill must keep the coordinates already written");
        assertTrue(read(SRC.resolve("mixin/SpawnPlacementsMixin.java")).contains("36L * 36L"),
                "Sanctuary spawn radius must use long math (int overflow far from origin)");
    }

    private static void verifyWorldgenQueue() {
        String safety = read(SRC.resolve("worldgen/WorldGenSafety.java"));
        String place = section(safety, "public static void placeTabletStele(", "public static void placeMineralSupplyChest(");
        assertTrue(!place.contains("DeadEarthSavedData.get("), "Worldgen workers must not touch saved data directly");
        assertTrue(safety.contains("drainPendingRegistrations"), "Queued worldgen registrations must drain on the server thread");
        String piece = read(SRC.resolve("worldgen/AncientFireAltarPiece.java"));
        assertTrue(piece.contains("int surfaceY = boundingBox.minY();"),
                "Altar piece must use its fixed box height, not re-read the heightmap per chunk");
        String saved = read(SRC.resolve("world/DeadEarthSavedData.java"));
        assertTrue(saved.contains("\"discovered_shelters\"") && saved.contains("\"evaluated_sectors\""),
                "Shelters and evaluated sectors must be saved");
    }

    private static void verifyNoHardRedirects() {
        try (Stream<Path> files = Files.walk(SRC.resolve("mixin"))) {
            files.filter(p -> p.toString().endsWith(".java")).forEach(p -> {
                for (String line : read(p).split("\n")) {
                    String t = line.trim();
                    if (t.startsWith("@Redirect")) {
                        throw new AssertionError("Hard @Redirect left in " + p + "; use MixinExtras wrappers");
                    }
                }
            });
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
        String compiler = read(SRC.resolve("mixin/client/SectionCompilerMixin.java"));
        assertTrue(compiler.contains("ClientDisguiseVisuals.get(pos)"),
                "SectionCompiler wrapper must keep the voxel disguise meshing");
    }

    private static void verifyBridgeHardening() {
        String bridge = read(SRC.resolve("nativebridge/SecretFireBridge.java"));
        assertTrue(section(bridge, "public static List<ModCommand> parseCommands(", "public static final class AltarRekindleOutcome")
                        .contains("catch (RuntimeException"),
                "Malformed native JSON must not crash the server tick");
        assertTrue(bridge.contains("ThermalFieldFallback.reset();") && bridge.contains("MagneticFieldFallback.reset();"),
                "Runtime reset must also clear the Java fallback fields");
        assertTrue(bridge.contains("bond >= 70 ? 2.10 : bond >= 30 ? 1.85 : 1.65"),
                "Fallback Ak Siper radius must follow lantern.rs bond tiers");
        String loader = read(SRC.resolve("nativebridge/NativeLoader.java"));
        assertTrue(!loader.contains("createTempDirectory"), "Native library must extract to a stable hash path");
    }

    private static void verifyItemAndBlockFixes() {
        assertTrue(read(SRC.resolve("item/StarIronSwordItem.java")).contains("setInvulnerableTime(0)"),
                "Star Iron bonus hit must clear the i-frame window");
        assertTrue(read(SRC.resolve("item/ThermicCutterItem.java")).contains("setInvulnerableTime(0)"),
                "Thermic Cutter bonus hit must clear the i-frame window");
        String lantern = read(SRC.resolve("block/EmberLanternBlockEntity.java"));
        assertTrue(lantern.contains("\"last_ember\"") && lantern.contains("\"eternal_ember\"") && lantern.contains("\"shuttered\""),
                "Placed lantern must keep its item components");
        assertTrue(read(SRC.resolve("block/EmberLanternBlock.java")).contains("getDrops("),
                "Explosions and pistons must drop the lantern");
        String pack = read(SRC.resolve("item/ChemicalHeatPackItem.java"));
        assertTrue(pack.indexOf("addCooldown(stack") < pack.indexOf("stack.shrink(1)"),
                "Cooldown must be applied before the last pack is consumed");
        assertTrue(read(SRC.resolve("entity/IronSulfideCrustaceanEntity.java")).contains("\"LastFedTick\""),
                "Crustacean feed cooldown must survive a reload");
        assertTrue(read(SRC.resolve("entity/BasaltBackEntity.java")).contains("setBehaviorState(STATE_ALERT_STALK);\n    }"),
                "Wall crash must leave the ram charge");
        String boss = read(SRC.resolve("entity/SecretFireBossBase.java"));
        assertTrue(section(boss, "public void applyBossStatsFromRegistry(", "public String getActiveAttackId(").contains("getBossHealthScale()"),
                "Registry boss health must keep the configured scale");
    }

    private static void verifyClientLifecycle() {
        try (Stream<Path> files = Files.walk(SRC.resolve("client"))) {
            files.filter(p -> p.toString().endsWith(".java") && !p.endsWith("ClientNet.java")).forEach(p ->
                    assertTrue(!read(p).contains("ClientPlayNetworking.send("),
                            "Client sends must go through ClientNet (no connection = crash): " + p));
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
        String client = read(SRC.resolve("client/SecretFireClient.java"));
        assertTrue(client.contains("sessionResetDone") && client.contains("OrbitalTransitRenderer.renderPostIris(mainTarget)"),
                "Session reset must run once and orbital transit must render under Iris");
        assertTrue(read(SRC.resolve("client/EngineerJournalScreen.java")).contains("SILENCE_TIMEOUT_MS"),
                "Journal must recover when no reply arrives");
    }

    private static void verifyLangFiles() {
        byte[] en = readBytes(LANG.resolve("en_us.json"));
        byte[] tr = readBytes(LANG.resolve("tr_tr.json"));
        assertTrue(!hasBom(en) && !hasBom(tr), "Lang files must be plain UTF-8 without BOM");
        String enText = new String(en, StandardCharsets.UTF_8);
        String trText = new String(tr, StandardCharsets.UTF_8);
        for (String key : new String[] {
                "compat.secretfire.hud.duration_min_sec", "compat.secretfire.hud.duration_sec",
                "codex.secretfire.station.crafting_table", "codex.secretfire.station.furnace"}) {
            assertTrue(enText.contains("\"" + key + "\"") && trText.contains("\"" + key + "\""),
                    "Missing translation key in en_us or tr_tr: " + key);
        }
    }

    private static boolean hasBom(byte[] b) {
        return b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF;
    }

    private static String section(String text, String startMarker, String endMarker) {
        int start = text.indexOf(startMarker);
        if (start < 0) {
            return "";
        }
        int end = text.indexOf(endMarker, start + startMarker.length());
        return end < 0 ? text.substring(start) : text.substring(start, end);
    }

    private static String read(Path path) {
        return new String(readBytes(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static byte[] readBytes(Path path) {
        try {
            return Files.readAllBytes(path);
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
