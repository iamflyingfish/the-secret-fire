package com.secretfire.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-world persistent singleton lock for Ölü Toprak (secretfire:dead_earth):
 * Guarantees strictly 1 Ana Ocak at (0, 0) and 1 Eski Nöbetçi (FirstWatchmanEntity) per world,
 * and tracks known Magnetic Launch Shelter coordinates for emergency return guidance.
 */
public final class DeadEarthSavedData extends SavedData {
    private static final Identifier STORAGE_ID =
            Identifier.fromNamespaceAndPath("secretfire", "dead_earth_state");

    public static final Codec<DeadEarthSavedData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("main_hearth_built", false).forGetter(DeadEarthSavedData::isMainHearthBuilt),
            BlockPos.CODEC.optionalFieldOf("main_hearth_pos", new BlockPos(0, 68, 0)).forGetter(DeadEarthSavedData::getMainHearthPos),
            Codec.BOOL.optionalFieldOf("watchman_spawned", false).forGetter(DeadEarthSavedData::isWatchmanSpawned),
            UUIDUtil.STRING_CODEC.optionalFieldOf("watchman_uuid").forGetter(DeadEarthSavedData::getWatchmanUuid),
            BlockPos.CODEC.optionalFieldOf("last_overworld_altar").forGetter(DeadEarthSavedData::getLastOverworldAltar),
            BlockPos.CODEC.optionalFieldOf("last_launch_shaft").forGetter(DeadEarthSavedData::getLastLaunchShaft),
            BlockPos.CODEC.optionalFieldOf("last_launch_shelter").forGetter(DeadEarthSavedData::getLastLaunchShelter),
            Codec.BOOL.optionalFieldOf("caldera_opened", false).forGetter(DeadEarthSavedData::isCalderaOpened),
            BlockPos.CODEC.optionalFieldOf("crater_fire_pos").forGetter(DeadEarthSavedData::getCraterFirePos),
            Codec.INT.optionalFieldOf("progress_mask", 0).forGetter(DeadEarthSavedData::getProgressMask),
            Codec.INT.optionalFieldOf("surface_hearths_count", 0).forGetter(DeadEarthSavedData::getSurfaceHearthsCount),
            Codec.unboundedMap(Codec.STRING, BlockPos.CODEC).optionalFieldOf("tablet_positions", Map.of()).forGetter(DeadEarthSavedData::getSerializedTabletPositions),
            Codec.unboundedMap(Codec.STRING, BlockPos.CODEC).optionalFieldOf("last_player_deaths", Map.of()).forGetter(DeadEarthSavedData::getSerializedPlayerDeaths),
            Codec.unboundedMap(Codec.STRING, BlockPos.CODEC).optionalFieldOf("player_respawn_anchors", Map.of()).forGetter(DeadEarthSavedData::getSerializedRespawnAnchors),
            Codec.BOOL.optionalFieldOf("chapter_one_started", false).forGetter(DeadEarthSavedData::isChapterOneStarted),
            Exploration.CODEC.optionalFieldOf("exploration", Exploration.EMPTY).forGetter(DeadEarthSavedData::getExploration)
    ).apply(instance, DeadEarthSavedData::new));

    public static final SavedDataType<DeadEarthSavedData> TYPE = new SavedDataType<>(
            STORAGE_ID,
            DeadEarthSavedData::new,
            CODEC,
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE
    );

    private boolean mainHearthBuilt;
    private BlockPos mainHearthPos;
    private boolean watchmanSpawned;
    private UUID watchmanUuid;
    private BlockPos lastOverworldAltar;
    private BlockPos lastLaunchShaft;
    private BlockPos lastLaunchShelter;
    private boolean calderaOpened;
    private BlockPos craterFirePos;
    private int progressMask;
    private int surfaceHearthsCount;
    private boolean chapterOneStarted;
    private final Map<String, BlockPos> tabletPositions = new ConcurrentHashMap<>();
    private final Map<String, BlockPos> lastPlayerDeaths = new ConcurrentHashMap<>();
    private final Map<String, BlockPos> playerRespawnAnchors = new ConcurrentHashMap<>();
    private final Set<BlockPos> discoveredShelters = ConcurrentHashMap.newKeySet();
    private final Set<Long> evaluatedSectors = ConcurrentHashMap.newKeySet();

    /**
     * Grouped in one sub-record because RecordCodecBuilder takes at most 16 fields. Both sets used to live
     * only in memory: shelters were forgotten on reload and surface sectors were re-populated.
     */
    private record Exploration(java.util.List<BlockPos> shelters, java.util.List<Long> sectors) {
        static final Exploration EMPTY = new Exploration(java.util.List.of(), java.util.List.of());
        static final Codec<Exploration> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                BlockPos.CODEC.listOf().optionalFieldOf("discovered_shelters", java.util.List.of()).forGetter(Exploration::shelters),
                Codec.LONG.listOf().optionalFieldOf("evaluated_sectors", java.util.List.of()).forGetter(Exploration::sectors)
        ).apply(instance, Exploration::new));
    }

    private DeadEarthSavedData() {
        this(false, new BlockPos(0, 68, 0), false, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                false, Optional.empty(), 0, 0, Map.of(), Map.of(), Map.of(), false, Exploration.EMPTY);
    }

    private DeadEarthSavedData(
            boolean mainHearthBuilt,
            BlockPos mainHearthPos,
            boolean watchmanSpawned,
            Optional<UUID> watchmanUuid,
            Optional<BlockPos> lastOverworldAltar,
            Optional<BlockPos> lastLaunchShaft,
            Optional<BlockPos> lastLaunchShelter,
            boolean calderaOpened,
            Optional<BlockPos> craterFirePos,
            int progressMask,
            int surfaceHearthsCount,
            Map<String, BlockPos> tabletPositions,
            Map<String, BlockPos> lastPlayerDeaths,
            Map<String, BlockPos> playerRespawnAnchors,
            boolean chapterOneStarted,
            Exploration exploration
    ) {
        this.mainHearthBuilt = mainHearthBuilt;
        this.mainHearthPos = mainHearthPos != null ? mainHearthPos.immutable() : new BlockPos(0, 68, 0);
        this.watchmanSpawned = watchmanSpawned;
        this.watchmanUuid = watchmanUuid.orElse(null);
        this.lastOverworldAltar = lastOverworldAltar.map(BlockPos::immutable).orElse(null);
        this.lastLaunchShaft = lastLaunchShaft.map(BlockPos::immutable).orElse(null);
        this.lastLaunchShelter = lastLaunchShelter.map(BlockPos::immutable).orElse(null);
        this.calderaOpened = calderaOpened;
        this.craterFirePos = craterFirePos.map(BlockPos::immutable).orElse(null);
        this.progressMask = progressMask;
        this.surfaceHearthsCount = Math.max(0, surfaceHearthsCount);
        this.chapterOneStarted = chapterOneStarted || progressMask != 0;
        if (tabletPositions != null) {
            tabletPositions.forEach((k, v) -> {
                if (k != null && v != null) {
                    this.tabletPositions.put(k, v.immutable());
                }
            });
        }
        if (lastPlayerDeaths != null) {
            lastPlayerDeaths.forEach((k, v) -> {
                if (k != null && v != null) {
                    this.lastPlayerDeaths.put(k, v.immutable());
                }
            });
        }
        if (playerRespawnAnchors != null) {
            playerRespawnAnchors.forEach((k, v) -> {
                if (k != null && v != null) {
                    this.playerRespawnAnchors.put(k, v.immutable());
                }
            });
        }
        if (this.lastLaunchShelter != null) {
            this.discoveredShelters.add(this.lastLaunchShelter);
        }
        if (exploration != null) {
            exploration.shelters().forEach(p -> {
                if (p != null) {
                    this.discoveredShelters.add(p.immutable());
                }
            });
            exploration.sectors().forEach(k -> {
                if (k != null) {
                    this.evaluatedSectors.add(k);
                }
            });
        }
    }

    private Exploration getExploration() {
        return new Exploration(java.util.List.copyOf(discoveredShelters), java.util.List.copyOf(evaluatedSectors));
    }

    /** Marks a surface sector as populated. Returns false when it was already evaluated in this world. */
    public boolean tryMarkSectorEvaluated(long sectorKey) {
        if (!evaluatedSectors.add(sectorKey)) {
            return false;
        }
        setDirty();
        return true;
    }

    public static DeadEarthSavedData get(ServerLevel deadEarth) {
        return deadEarth.getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean isMainHearthBuilt() {
        return mainHearthBuilt;
    }

    public BlockPos getMainHearthPos() {
        return mainHearthPos;
    }

    public boolean isWatchmanSpawned() {
        return watchmanSpawned;
    }

    public Optional<UUID> getWatchmanUuid() {
        return Optional.ofNullable(watchmanUuid);
    }

    public Optional<BlockPos> getLastOverworldAltar() {
        return Optional.ofNullable(lastOverworldAltar);
    }

    public void setLastOverworldAltar(BlockPos pos) {
        this.lastOverworldAltar = pos != null ? pos.immutable() : null;
        setDirty();
    }

    public Optional<BlockPos> getCraterFirePos() {
        return Optional.ofNullable(craterFirePos);
    }

    public void setCraterFirePos(BlockPos pos) {
        this.craterFirePos = pos != null ? pos.immutable() : null;
        setDirty();
    }

    public Optional<BlockPos> getLastLaunchShaft() {
        return Optional.ofNullable(lastLaunchShaft);
    }

    public void setLastLaunchShaft(BlockPos pos) {
        this.lastLaunchShaft = pos != null ? pos.immutable() : null;
        setDirty();
    }

    public Optional<BlockPos> getLastLaunchShelter() {
        return Optional.ofNullable(lastLaunchShelter);
    }

    public void setLastLaunchShelter(BlockPos pos) {
        if (pos != null) {
            BlockPos imm = pos.immutable();
            this.lastLaunchShelter = imm;
            this.discoveredShelters.add(imm);
        } else {
            this.lastLaunchShelter = null;
        }
        setDirty();
    }

    public void registerLaunchShelter(BlockPos pos) {
        if (pos == null) {
            return;
        }
        BlockPos imm = pos.immutable();
        if (this.discoveredShelters.add(imm)) {
            setDirty();
        }
        if (this.lastLaunchShelter == null) {
            this.lastLaunchShelter = imm;
            setDirty();
        }
    }

    public BlockPos findNearestKnownShelter(BlockPos origin, double maxHorizontalDist) {
        if (origin == null) {
            return null;
        }
        if (lastLaunchShelter != null) {
            discoveredShelters.add(lastLaunchShelter);
        }
        double bestDistSq = maxHorizontalDist * maxHorizontalDist;
        BlockPos best = null;
        for (BlockPos candidate : discoveredShelters) {
            double dx = candidate.getX() - origin.getX();
            double dz = candidate.getZ() - origin.getZ();
            double dSq = dx * dx + dz * dz;
            if (dSq <= bestDistSq) {
                bestDistSq = dSq;
                best = candidate;
            }
        }
        return best;
    }

    public void markMainHearthBuilt(BlockPos pos) {
        this.mainHearthBuilt = true;
        this.mainHearthPos = pos.immutable();
        setDirty();
    }

    public void markWatchmanSpawned(UUID uuid) {
        this.watchmanSpawned = true;
        this.watchmanUuid = uuid;
        setDirty();
    }

    public boolean isCalderaOpened() {
        return calderaOpened;
    }

    public void markCalderaOpened() {
        this.calderaOpened = true;
        setDirty();
    }

    public int getProgressMask() {
        return progressMask;
    }

    public boolean isChapterOneStarted() {
        return chapterOneStarted || progressMask != 0;
    }

    public void markChapterOneStarted() {
        if (!this.chapterOneStarted) {
            this.chapterOneStarted = true;
            setDirty();
        }
    }

    public void markProgressBit(int bit) {
        if (bit < 0 || bit >= 30) {
            return;
        }
        int next = this.progressMask | (1 << bit);
        if (next != this.progressMask || !this.chapterOneStarted) {
            this.progressMask = next;
            this.chapterOneStarted = true;
            setDirty();
        }
    }

    public int getSurfaceHearthsCount() {
        return surfaceHearthsCount;
    }

    public void incrementSurfaceHearthsCount() {
        this.surfaceHearthsCount = Math.min(32, this.surfaceHearthsCount + 1);
        setDirty();
    }

    public Map<String, BlockPos> getSerializedTabletPositions() {
        return new HashMap<>(this.tabletPositions);
    }

    public Map<String, BlockPos> getSerializedPlayerDeaths() {
        return new HashMap<>(this.lastPlayerDeaths);
    }

    public void setPlayerLastDeath(UUID uuid, BlockPos pos) {
        if (uuid == null || pos == null) {
            return;
        }
        this.lastPlayerDeaths.put(uuid.toString(), pos.immutable());
        setDirty();
    }

    public Optional<BlockPos> getPlayerLastDeath(UUID uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(this.lastPlayerDeaths.get(uuid.toString()));
    }

    public Map<String, BlockPos> getSerializedRespawnAnchors() {
        return new HashMap<>(this.playerRespawnAnchors);
    }

    /** Player's bound sanctuary hearth in Planet 9, if any. */
    public Optional<BlockPos> getPlayerRespawnAnchor(UUID uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(this.playerRespawnAnchors.get(uuid.toString()));
    }

    public void setPlayerRespawnAnchor(UUID uuid, BlockPos pos) {
        if (uuid == null || pos == null) {
            return;
        }
        this.playerRespawnAnchors.put(uuid.toString(), pos.immutable());
        setDirty();
    }

    public void clearPlayerRespawnAnchor(UUID uuid) {
        if (uuid == null) {
            return;
        }
        if (this.playerRespawnAnchors.remove(uuid.toString()) != null) {
            setDirty();
        }
    }

    public void registerTabletPosition(int tabletId, BlockPos pos) {
        if (pos == null || tabletId < 1 || tabletId > 6) {
            return;
        }
        String key = tabletId + "@" + pos.getX() + "," + pos.getZ();
        BlockPos imm = pos.immutable();
        BlockPos prev = this.tabletPositions.put(key, imm);
        if (!imm.equals(prev)) {
            setDirty();
        }
    }

    public BlockPos findNearestUnreadTablet(BlockPos origin, Set<Integer> readIds) {
        if (origin == null || this.tabletPositions.isEmpty()) {
            return null;
        }
        double bestSq = Double.MAX_VALUE;
        BlockPos best = null;
        for (Map.Entry<String, BlockPos> e : this.tabletPositions.entrySet()) {
            String key = e.getKey();
            int atIdx = key.indexOf('@');
            int id = 1;
            if (atIdx > 0) {
                try {
                    id = Integer.parseInt(key.substring(0, atIdx));
                } catch (NumberFormatException ignored) {
                }
            }
            if (readIds != null && readIds.contains(id)) {
                continue;
            }
            BlockPos candidate = e.getValue();
            double dx = candidate.getX() - origin.getX();
            double dz = candidate.getZ() - origin.getZ();
            double dSq = dx * dx + dz * dz;
            if (dSq < bestSq) {
                bestSq = dSq;
                best = candidate;
            }
        }
        return best;
    }
}
