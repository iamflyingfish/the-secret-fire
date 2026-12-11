package com.secretfire.world;

import com.secretfire.entity.SeismicHunterEntity;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.journal.EngineerJournalManager;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.QuestProgressSyncPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Unified 4-Chapter Story Progression coordinator connecting:
 * - Minecraft Advancements (data/secretfire/advancement/*.json)
 * - Persistent DeadEarthSavedData progression bitmask (synced to EmberCodexScreen)
 * - Automatic concise field notes + clarity growth in EngineerJournal
 * - Polar Needle (EmberCompassItem) active-step guidance
 */
public final class SecretFireProgressManager {
    // Main Chapters & Side Branch Node Indices (Bits 0..15)
    public static final int BIT_METEOR_CRATER = 0;
    public static final int BIT_ENGINEER_JOURNAL = 1;
    public static final int BIT_INDUCTION_SHAFT = 2;
    public static final int BIT_UNQUENCHED_LIGHT = 3;
    public static final int BIT_HEAVY_GRAVITY = 4;
    public static final int BIT_DEEP_GEOTHERMAL = 5;
    public static final int BIT_SILENT_STEP = 6;
    public static final int BIT_BASALT_TABLETS = 7;
    public static final int BIT_SURFACE_HEARTHS = 8;
    public static final int BIT_FIRST_WATCHMAN = 9;
    public static final int BIT_WATCHMAN_MONUMENT = 10;
    public static final int BIT_ELDUR_AWAKENED = 11;
    public static final int BIT_CORE_BREAKERS = 12;
    public static final int BIT_DEEP_CALDERA = 13;
    public static final int BIT_JOURNAL_AWAKENED = 14;
    public static final int BIT_AWAKENED_HEARTH = 15;

    private static final Map<UUID, Integer> STEALTH_TICKS = new ConcurrentHashMap<>();
    private static final Map<UUID, QuestProgressSyncPayload> LAST_SYNCED = new ConcurrentHashMap<>();

    private SecretFireProgressManager() {
    }

    public static void clearAll() {
        STEALTH_TICKS.clear();
        LAST_SYNCED.clear();
    }

    public static void clearPlayer(UUID uuid) {
        if (uuid != null) {
            STEALTH_TICKS.remove(uuid);
            LAST_SYNCED.remove(uuid);
        }
    }

    public static void unlock(ServerPlayer player, String nodeId) {
        if (player == null || nodeId == null || nodeId.isBlank()) {
            return;
        }
        ServerLevel level = player.level() instanceof ServerLevel sl ? sl : null;
        if (level == null || level.getServer() == null) {
            return;
        }

        // 1. Award root + node advancement cleanly in Minecraft advancement tree (L key)
        if ("deep_caldera".equals(nodeId) || "awakened_hearth".equals(nodeId)) {
            awardAdvancement(level.getServer(), player, "core_breakers");
        }
        if ("journal_awakened".equals(nodeId)) {
            awardAdvancement(level.getServer(), player, "engineer_journal");
        }
        if (!"meteor_crater".equals(nodeId)) {
            awardAdvancement(level.getServer(), player, "root");
        }
        awardAdvancement(level.getServer(), player, nodeId);

        // 2. Persist bit inside DeadEarthSavedData
        DeadEarthSavedData saved = getDeadEarthSaved(level.getServer());
        int bit = bitForNode(nodeId);
        if (saved != null && bit >= 0) {
            saved.markProgressBit(bit);
        }

        // 3. Log automatic milestone entry into carried Engineer's Field Journal + boost clarity
        MilestoneLog log = logForNode(nodeId);
        if (log != null) {
            EngineerJournalManager.appendStoryMilestoneNote(
                    level,
                    player,
                    nodeId,
                    log.heading(),
                    log.note(),
                    log.clarityGain(),
                    "deep_caldera".equals(nodeId) || "awakened_hearth".equals(nodeId)
            );
        }

        // 4. Push live HUD progression snapshot to client
        syncIfChanged(player);
    }

    /**
     * Triggered strictly after the player interacts with crater fire and exits Cosmic Vision.
     * Unlocks Chapter I banner and live HUD tracking only at the narrative spark moment.
     */
    public static void onCosmicVisionFinished(ServerPlayer player) {
        if (player == null || !(player.level() instanceof ServerLevel sl) || sl.getServer() == null) {
            return;
        }
        DeadEarthSavedData saved = getDeadEarthSaved(sl.getServer());
        if (saved != null) {
            saved.markChapterOneStarted();
        }
        // The core already grants "root" while the fire awakens, which silently swallowed the Chapter I banner.
        boolean firstSpark = !hasAdvancement(sl.getServer(), player, "meteor_crater");
        boolean rootAlreadyGranted = hasAdvancement(sl.getServer(), player, "root");
        awardAdvancement(sl.getServer(), player, "root");
        unlock(player, "meteor_crater");
        if (firstSpark && rootAlreadyGranted) {
            ServerPlayNetworking.send(player, new com.secretfire.network.ChapterBannerPayload(1));
        }
        syncIfChanged(player);
    }

    public static void tickPlayerSecond(ServerLevel level, ServerPlayer player) {
        if (level == null || player == null || player.isSpectator()) {
            return;
        }
        DeadEarthSavedData saved = getDeadEarthSaved(level.getServer());
        boolean inDeadEarth = DeadEarthEnvironmentManager.isDeadEarth(level);
        boolean chapterOneReady = (saved != null && saved.isChapterOneStarted()) || isRootDone(level.getServer(), player);

        // Chapter I checks only advance once the crater fire -> Cosmic Vision spark has triggered
        if (!inDeadEarth && chapterOneReady) {
            var craterFire = saved != null ? saved.getCraterFirePos().orElse(null) : null;
            if (craterFire != null && player.blockPosition().distSqr(craterFire) <= 14.0 * 14.0) {
                unlock(player, "meteor_crater");
            }
        }
        if (hasItem(player, SecretFireItems.ENGINEER_JOURNAL)) {
            if (saved != null) {
                saved.markChapterOneStarted();
            }
            awardAdvancement(level.getServer(), player, "root");
            unlock(player, "meteor_crater");
            unlock(player, "engineer_journal");
            if (hasAwakenedJournalInInventory(player)) {
                unlock(player, "journal_awakened");
            }
        }

        // Chapter II checks (Planet 9 surface & deep thermal layer)
        if (inDeadEarth) {
            unlock(player, "induction_shaft");
            if (EmberLanternItem.resolveLanternState(player) > 0
                    || DeadEarthEnvironmentManager.isPlayerWarm(level, player, false)) {
                unlock(player, "unquenched_light");
            }
            if (player.getItemBySlot(EquipmentSlot.FEET).is(SecretFireItems.KINETIC_BOOTS)
                    || hasItem(player, SecretFireItems.KINETIC_BOOTS)) {
                unlock(player, "heavy_gravity");
            }
            if (player.getBlockY() <= 25 && hasItem(player, SecretFireItems.THERMONITE_CRYSTAL)) {
                unlock(player, "deep_geothermal");
            }

            // Side branch: crouch past Seismic Hunter unseen within 16 blocks for 2 checks (~2s)
            if (player.isShiftKeyDown()) {
                AABB scan = player.getBoundingBox().inflate(16.0, 8.0, 16.0);
                var hunters = level.getEntitiesOfClass(SeismicHunterEntity.class, scan);
                boolean nearUnspotted = false;
                for (SeismicHunterEntity h : hunters) {
                    if (h.isAlive() && h.getTarget() != player && h.distanceToSqr(player) <= 16.0 * 16.0) {
                        nearUnspotted = true;
                        break;
                    }
                }
                if (nearUnspotted) {
                    int streak = STEALTH_TICKS.merge(player.getUUID(), 1, Integer::sum);
                    if (streak >= 2) {
                        unlock(player, "silent_step");
                    }
                } else {
                    STEALTH_TICKS.remove(player.getUUID());
                }
            } else {
                STEALTH_TICKS.remove(player.getUUID());
            }

            // Chapter IV checks (only auto-unlock after Chapter III Watchman milestone)
            boolean watchmanDone = (saved != null && ((saved.getProgressMask() & ((1 << BIT_FIRST_WATCHMAN) | (1 << BIT_WATCHMAN_MONUMENT))) != 0))
                    || SecretFireBridge.isWatchmanDefeated();
            if (watchmanDone && saved != null && saved.isCalderaOpened()
                    && player.getBlockY() <= 24
                    && (player.getX() * player.getX() + player.getZ() * player.getZ()) <= 56.0 * 56.0) {
                unlock(player, "deep_caldera");
            }
        }

        // Cross-dimension inventory & state checks (Chapter IV progression requires Watchman completion)
        if (SecretFireBridge.getDiscoveredTabletIds().size() >= 3) {
            unlock(player, "basalt_tablets");
        }
        boolean watchmanCleared = (saved != null && ((saved.getProgressMask() & ((1 << BIT_FIRST_WATCHMAN) | (1 << BIT_WATCHMAN_MONUMENT))) != 0))
                || SecretFireBridge.isWatchmanDefeated();
        if (watchmanCleared && hasItem(player, SecretFireItems.THERMIC_CUTTER)
                && (hasItem(player, SecretFireItems.TECTONIC_MAUL) || hasItem(player, SecretFireItems.PRESSURE_CRYSTAL))) {
            unlock(player, "core_breakers");
        }
        if (SecretFireBridge.isWatchmanDefeated()) {
            unlock(player, "first_watchman");
        }
        if (SecretFireBridge.isTyrantDefeated(player.getUUID().toString())) {
            unlock(player, "eldur_awakened");
        }
        syncIfChanged(player);
    }

    public static void syncToPlayer(ServerPlayer player) {
        if (player == null || !(player.level() instanceof ServerLevel sl) || sl.getServer() == null) {
            return;
        }
        QuestProgressSyncPayload snapshot = buildSyncPayload(player, sl);
        LAST_SYNCED.put(player.getUUID(), snapshot);
        ServerPlayNetworking.send(player, snapshot);
    }

    public static void syncIfChanged(ServerPlayer player) {
        if (player == null || !(player.level() instanceof ServerLevel sl) || sl.getServer() == null) {
            return;
        }
        QuestProgressSyncPayload snapshot = buildSyncPayload(player, sl);
        QuestProgressSyncPayload previous = LAST_SYNCED.get(player.getUUID());
        if (!snapshot.equals(previous)) {
            LAST_SYNCED.put(player.getUUID(), snapshot);
            ServerPlayNetworking.send(player, snapshot);
        }
    }

    private static QuestProgressSyncPayload buildSyncPayload(ServerPlayer player, ServerLevel sl) {
        DeadEarthSavedData saved = getDeadEarthSaved(sl.getServer());
        String uuid = player.getUUID().toString();
        int mask = computeSyncedProgressMask(player);
        int tablets = SecretFireBridge.getDiscoveredTabletIds().size();
        int hearths = saved != null ? saved.getSurfaceHearthsCount() : 0;
        int rekindled = SecretFireBridge.getRekindledAltarCount();
        boolean tyrant = SecretFireBridge.isTyrantDefeated(uuid);
        boolean grace = SecretFireBridge.hasWhiteFlameGrace(uuid, sl.getGameTime());
        boolean mainHearthRekindled = (saved != null && saved.isCalderaOpened()) || SecretFireBridge.isMainHearthRekindled();
        boolean anyRecords = !SecretFireBridge.getUnlockedRecordIds().isEmpty();
        boolean chapterOneStarted = (saved != null && saved.isChapterOneStarted())
                || isRootDone(sl.getServer(), player)
                || mask != 0
                || tablets > 0
                || tyrant
                || grace
                || mainHearthRekindled
                || anyRecords;
        return new QuestProgressSyncPayload(mask, tablets, hearths, rekindled, tyrant, grace, mainHearthRekindled, anyRecords, chapterOneStarted);
    }

    private static boolean isRootDone(MinecraftServer server, ServerPlayer player) {
        if (server == null || player == null) {
            return false;
        }
        AdvancementHolder holder = server.getAdvancements().get(Identifier.fromNamespaceAndPath("secretfire", "root"));
        return holder != null && player.getAdvancements().getOrStartProgress(holder).isDone();
    }

    public static int computeSyncedProgressMask(ServerPlayer player) {
        if (player == null || !(player.level() instanceof ServerLevel sl) || sl.getServer() == null) {
            return 0;
        }
        DeadEarthSavedData saved = getDeadEarthSaved(sl.getServer());
        int mask = saved != null ? saved.getProgressMask() : 0;

        // Also mirror Minecraft advancement completion per-player accurately
        var advData = player.getAdvancements();
        var serverAdv = sl.getServer().getAdvancements();
        for (int b = 0; b <= 15; b++) {
            String id = nodeForBit(b);
            if (id != null) {
                AdvancementHolder holder = serverAdv.get(Identifier.fromNamespaceAndPath("secretfire", id));
                if (holder != null && advData.getOrStartProgress(holder).isDone()) {
                    mask |= (1 << b);
                }
            }
        }
        return mask;
    }

    public static int getSurfaceHearthsCount(MinecraftServer server) {
        DeadEarthSavedData saved = getDeadEarthSaved(server);
        return saved != null ? saved.getSurfaceHearthsCount() : 0;
    }

    private static DeadEarthSavedData getDeadEarthSaved(MinecraftServer server) {
        if (server == null) {
            return null;
        }
        ServerLevel deadEarth = server.getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
        return deadEarth != null ? DeadEarthSavedData.get(deadEarth) : null;
    }

    private static boolean hasAdvancement(MinecraftServer server, ServerPlayer player, String path) {
        AdvancementHolder holder = server.getAdvancements().get(Identifier.fromNamespaceAndPath("secretfire", path));
        return holder != null && player.getAdvancements().getOrStartProgress(holder).isDone();
    }

    private static void awardAdvancement(MinecraftServer server, ServerPlayer player, String path) {
        AdvancementHolder holder = server.getAdvancements().get(Identifier.fromNamespaceAndPath("secretfire", path));
        if (holder != null) {
            var progress = player.getAdvancements().getOrStartProgress(holder);
            if (!progress.isDone()) {
                player.getAdvancements().award(holder, "unlocked");
                int bannerChapter = switch (path) {
                    case "root" -> 1;
                    case "journal_awakened" -> 2;
                    case "induction_shaft" -> 3;
                    case "core_breakers" -> 4;
                    default -> 0;
                };
                if (bannerChapter > 0) {
                    ServerPlayNetworking.send(player, new com.secretfire.network.ChapterBannerPayload(bannerChapter));
                }
            }
        }
    }

    private static boolean hasAwakenedJournalInInventory(ServerPlayer player) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(SecretFireItems.ENGINEER_JOURNAL) && !EngineerJournalManager.getData(st).isSealDormant()) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasItem(ServerPlayer player, net.minecraft.world.item.Item item) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(item)) {
                return true;
            }
        }
        return false;
    }

    public static int bitForNode(String id) {
        return switch (id) {
            case "meteor_crater" -> BIT_METEOR_CRATER;
            case "engineer_journal" -> BIT_ENGINEER_JOURNAL;
            case "induction_shaft" -> BIT_INDUCTION_SHAFT;
            case "unquenched_light" -> BIT_UNQUENCHED_LIGHT;
            case "heavy_gravity" -> BIT_HEAVY_GRAVITY;
            case "deep_geothermal" -> BIT_DEEP_GEOTHERMAL;
            case "silent_step" -> BIT_SILENT_STEP;
            case "basalt_tablets" -> BIT_BASALT_TABLETS;
            case "surface_hearths" -> BIT_SURFACE_HEARTHS;
            case "first_watchman" -> BIT_FIRST_WATCHMAN;
            case "watchman_monument" -> BIT_WATCHMAN_MONUMENT;
            case "eldur_awakened" -> BIT_ELDUR_AWAKENED;
            case "core_breakers" -> BIT_CORE_BREAKERS;
            case "deep_caldera" -> BIT_DEEP_CALDERA;
            case "journal_awakened" -> BIT_JOURNAL_AWAKENED;
            case "awakened_hearth" -> BIT_AWAKENED_HEARTH;
            default -> -1;
        };
    }

    public static String nodeForBit(int bit) {
        return switch (bit) {
            case BIT_METEOR_CRATER -> "meteor_crater";
            case BIT_ENGINEER_JOURNAL -> "engineer_journal";
            case BIT_INDUCTION_SHAFT -> "induction_shaft";
            case BIT_UNQUENCHED_LIGHT -> "unquenched_light";
            case BIT_HEAVY_GRAVITY -> "heavy_gravity";
            case BIT_DEEP_GEOTHERMAL -> "deep_geothermal";
            case BIT_SILENT_STEP -> "silent_step";
            case BIT_BASALT_TABLETS -> "basalt_tablets";
            case BIT_SURFACE_HEARTHS -> "surface_hearths";
            case BIT_FIRST_WATCHMAN -> "first_watchman";
            case BIT_WATCHMAN_MONUMENT -> "watchman_monument";
            case BIT_ELDUR_AWAKENED -> "eldur_awakened";
            case BIT_CORE_BREAKERS -> "core_breakers";
            case BIT_DEEP_CALDERA -> "deep_caldera";
            case BIT_JOURNAL_AWAKENED -> "journal_awakened";
            case BIT_AWAKENED_HEARTH -> "awakened_hearth";
            default -> null;
        };
    }

    private record MilestoneLog(String heading, String note, int clarityGain) {}

    private static MilestoneLog logForNode(String nodeId) {
        return switch (nodeId) {
            case "meteor_crater" -> new MilestoneLog("⟦secretfire.world.t070⟧", "⟦secretfire.world.t071⟧", 5);
            case "engineer_journal" -> new MilestoneLog("⟦secretfire.world.t072⟧", "⟦secretfire.world.t073⟧", 8);
            case "induction_shaft" -> new MilestoneLog("⟦secretfire.world.t074⟧", "⟦secretfire.world.t075⟧", 8);
            case "unquenched_light" -> new MilestoneLog("⟦secretfire.world.t076⟧", "⟦secretfire.world.t077⟧", 6);
            case "heavy_gravity" -> new MilestoneLog("⟦secretfire.world.t078⟧", "⟦secretfire.world.t079⟧", 6);
            case "deep_geothermal" -> new MilestoneLog("⟦secretfire.world.t080⟧", "⟦secretfire.world.t081⟧", 6);
            case "silent_step" -> new MilestoneLog("⟦secretfire.world.t082⟧", "⟦secretfire.world.t083⟧", 5);
            case "basalt_tablets" -> new MilestoneLog("⟦secretfire.world.t084⟧", "⟦secretfire.world.t085⟧", 10);
            case "surface_hearths" -> new MilestoneLog("⟦secretfire.world.t086⟧", "⟦secretfire.world.t087⟧", 8);
            case "first_watchman" -> new MilestoneLog("⟦secretfire.world.t088⟧", "⟦secretfire.world.t089⟧", 10);
            case "watchman_monument" -> new MilestoneLog("⟦secretfire.world.t090⟧", "⟦secretfire.world.t091⟧", 10);
            case "eldur_awakened" -> new MilestoneLog("⟦secretfire.world.t092⟧", "⟦secretfire.world.t093⟧", 10);
            case "core_breakers" -> new MilestoneLog("⟦secretfire.world.t094⟧", "⟦secretfire.world.t095⟧", 8);
            case "deep_caldera" -> new MilestoneLog("⟦secretfire.world.t096⟧", "⟦secretfire.world.t097⟧", 18);
            case "awakened_hearth" -> new MilestoneLog("⟦secretfire.world.t098⟧", "⟦secretfire.world.t099⟧", 12);
            default -> null;
        };
    }
}
