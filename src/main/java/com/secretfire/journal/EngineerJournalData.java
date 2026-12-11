package com.secretfire.journal;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Persistent item DataComponent backing secretfire:engineer_journal.
 * Stores cover seal stage, memory clarity (0..100), topic repetition counts,
 * once-only relic triggers, sketched coordinates, conversational memory (lastTopic/followUpCount),
 * and the chronological archive.
 */
public record EngineerJournalData(
        int visualStage,
        int memoryClarity,
        int totalConversations,
        List<ArchiveEntry> entries,
        Map<String, Integer> topicCounts,
        Set<String> triggeredRelics,
        Set<String> sketchedPoints,
        String lastTopic,
        int followUpCount
) {
    public static final int STAGE_DORMANT = 0;
    public static final int STAGE_AWAKENED = 1;
    public static final int STAGE_LIBERATED = 2;
    public static final int MAX_ARCHIVE_ENTRIES = 36;
    public static final int AWAKENED_ARCHIVE_TARGET = 10;

    public static final EngineerJournalData EMPTY = new EngineerJournalData(
            STAGE_DORMANT,
            0,
            0,
            List.of(),
            Map.of(),
            Set.of(),
            Set.of(),
            "",
            0
    );

    public EngineerJournalData(
            int visualStage,
            int memoryClarity,
            int totalConversations,
            List<ArchiveEntry> entries,
            Map<String, Integer> topicCounts
    ) {
        this(visualStage, memoryClarity, totalConversations, entries, topicCounts, Set.of(), Set.of(), "", 0);
    }

    public EngineerJournalData(
            int visualStage,
            int memoryClarity,
            int totalConversations,
            List<ArchiveEntry> entries,
            Map<String, Integer> topicCounts,
            Set<String> triggeredRelics
    ) {
        this(visualStage, memoryClarity, totalConversations, entries, topicCounts, triggeredRelics, Set.of(), "", 0);
    }

    public EngineerJournalData(
            int visualStage,
            int memoryClarity,
            int totalConversations,
            List<ArchiveEntry> entries,
            Map<String, Integer> topicCounts,
            Set<String> triggeredRelics,
            Set<String> sketchedPoints
    ) {
        this(visualStage, memoryClarity, totalConversations, entries, topicCounts, triggeredRelics, sketchedPoints, "", 0);
    }

    public record ArchiveEntry(
            String question,
            String reply,
            String sketchId,
            long worldTick,
            String relicQuote
    ) {
        public ArchiveEntry {
            question = question != null ? question : "";
            reply = reply != null ? reply : "";
            sketchId = normalizeLegacySketchId(sketchId);
            relicQuote = normalizeLegacyRelicQuote(relicQuote);
        }

        private static final String LEGACY_JOURNAL_MARKER_PREFIX = "\u27E6" + "secretfire.journal.";
        private static final String LEGACY_MARKER_SUFFIX = "\u27E7";

        public static String normalizeLegacySketchId(String raw) {
            if (raw == null || raw.isEmpty()) {
                return "";
            }
            if (raw.startsWith(LEGACY_JOURNAL_MARKER_PREFIX) && raw.endsWith(LEGACY_MARKER_SUFFIX)) {
                String token = raw.substring(LEGACY_JOURNAL_MARKER_PREFIX.length(), raw.length() - LEGACY_MARKER_SUFFIX.length());
                return switch (token) {
                    case "t004" -> "";
                    case "t008" -> "SKETCH_ELDUR_SEAL";
                    case "t015" -> "SKETCH_SMITH_VIGIL";
                    case "t019" -> "SKETCH_PORTAL_GATE";
                    case "t163" -> "SKETCH_THERMAL_SURVIVAL";
                    case "t170" -> "SKETCH_CALDERA_SHAFT";
                    default -> raw;
                };
            }
            return raw;
        }

        private static String normalizeLegacyRelicQuote(String raw) {
            if (raw == null || raw.isEmpty()) {
                return "";
            }
            if ((LEGACY_JOURNAL_MARKER_PREFIX + "t004" + LEGACY_MARKER_SUFFIX).equals(raw)) {
                return "";
            }
            return raw;
        }

        private static String clampUtf(String value, int maxLen) {
            if (value == null || value.isEmpty()) {
                return "";
            }
            return value.length() > maxLen ? value.substring(0, maxLen) : value;
        }

        public static final Codec<ArchiveEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("q").forGetter(ArchiveEntry::question),
                Codec.STRING.fieldOf("r").forGetter(ArchiveEntry::reply),
                Codec.STRING.optionalFieldOf("s", "").forGetter(ArchiveEntry::sketchId),
                Codec.LONG.optionalFieldOf("t", 0L).forGetter(ArchiveEntry::worldTick),
                Codec.STRING.optionalFieldOf("m", "").forGetter(ArchiveEntry::relicQuote)
        ).apply(instance, ArchiveEntry::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, ArchiveEntry> STREAM_CODEC =
                StreamCodec.of(
                        (buf, val) -> {
                            buf.writeUtf(clampUtf(val.question(), 512), 512);
                            buf.writeUtf(clampUtf(val.reply(), 2048), 2048);
                            buf.writeUtf(clampUtf(val.sketchId(), 64), 64);
                            buf.writeVarLong(val.worldTick());
                            buf.writeUtf(clampUtf(val.relicQuote(), 512), 512);
                        },
                        buf -> new ArchiveEntry(
                                buf.readUtf(512),
                                buf.readUtf(2048),
                                buf.readUtf(64),
                                buf.readVarLong(),
                                buf.readUtf(512)
                        )
                );
    }

    public static final Codec<EngineerJournalData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.optionalFieldOf("stage", STAGE_DORMANT).forGetter(EngineerJournalData::visualStage),
            Codec.INT.optionalFieldOf("clarity", 0).forGetter(EngineerJournalData::memoryClarity),
            Codec.INT.optionalFieldOf("conversations", 0).forGetter(EngineerJournalData::totalConversations),
            ArchiveEntry.CODEC.listOf().optionalFieldOf("entries", List.of()).forGetter(EngineerJournalData::entries),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("topics", Map.of()).forGetter(EngineerJournalData::topicCounts),
            Codec.STRING.listOf().optionalFieldOf("triggered_relics", List.of())
                    .xmap(Set::copyOf, List::copyOf).forGetter(EngineerJournalData::triggeredRelics),
            Codec.STRING.listOf().optionalFieldOf("sketched_points", List.of())
                    .xmap(Set::copyOf, List::copyOf).forGetter(EngineerJournalData::sketchedPoints),
            Codec.STRING.optionalFieldOf("last_topic", "").forGetter(EngineerJournalData::lastTopic),
            Codec.INT.optionalFieldOf("follow_up_count", 0).forGetter(EngineerJournalData::followUpCount)
    ).apply(instance, EngineerJournalData::new));

    public static final int WIRE_MAX_TOPICS = 64;
    public static final int WIRE_MAX_RELICS = 32;
    public static final int WIRE_MAX_SKETCHES = 256;

    private static List<String> wireStrings(Set<String> source, int maxCount, int maxLength) {
        List<String> out = new ArrayList<>(Math.min(maxCount, source.size()));
        for (String value : source) {
            if (out.size() >= maxCount) break;
            if (value != null && value.length() <= maxLength) out.add(value);
        }
        return out;
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, EngineerJournalData> STREAM_CODEC =
            StreamCodec.of(
                    (buf, val) -> {
                        buf.writeVarInt(val.visualStage());
                        buf.writeVarInt(val.memoryClarity());
                        buf.writeVarInt(val.totalConversations());
                        buf.writeVarInt(val.entries().size());
                        for (ArchiveEntry e : val.entries()) {
                            ArchiveEntry.STREAM_CODEC.encode(buf, e);
                        }
                        // Encoder applies the decoder's exact caps. Writing more entries than the decoder reads
                        // desynced the rest of the packet; an over-long key threw and dropped the connection.
                        List<Map.Entry<String, Integer>> topics = new ArrayList<>();
                        for (Map.Entry<String, Integer> kv : val.topicCounts().entrySet()) {
                            if (topics.size() >= WIRE_MAX_TOPICS) break;
                            if (kv.getKey() != null && kv.getKey().length() <= 64 && kv.getValue() != null) topics.add(kv);
                        }
                        buf.writeVarInt(topics.size());
                        for (Map.Entry<String, Integer> kv : topics) {
                            buf.writeUtf(kv.getKey(), 64);
                            buf.writeVarInt(kv.getValue());
                        }
                        List<String> relics = wireStrings(val.triggeredRelics(), WIRE_MAX_RELICS, 64);
                        buf.writeVarInt(relics.size());
                        for (String relic : relics) {
                            buf.writeUtf(relic, 64);
                        }
                        List<String> points = wireStrings(val.sketchedPoints(), WIRE_MAX_SKETCHES, 96);
                        buf.writeVarInt(points.size());
                        for (String point : points) {
                            buf.writeUtf(point, 96);
                        }
                        String lastTopic = val.lastTopic();
                        buf.writeUtf(lastTopic.length() > 64 ? lastTopic.substring(0, 64) : lastTopic, 64);
                        buf.writeVarInt(val.followUpCount());
                    },
                    buf -> {
                        int stage = Mth.clamp(buf.readVarInt(), STAGE_DORMANT, STAGE_LIBERATED);
                        int clarity = Mth.clamp(buf.readVarInt(), 0, 100);
                        int convs = Math.max(0, buf.readVarInt());
                        int eCount = Mth.clamp(buf.readVarInt(), 0, MAX_ARCHIVE_ENTRIES);
                        List<ArchiveEntry> list = new ArrayList<>(eCount);
                        for (int i = 0; i < eCount; i++) {
                            list.add(ArchiveEntry.STREAM_CODEC.decode(buf));
                        }
                        int tCount = Mth.clamp(buf.readVarInt(), 0, WIRE_MAX_TOPICS);
                        Map<String, Integer> topics = new HashMap<>(tCount);
                        for (int i = 0; i < tCount; i++) {
                            topics.put(buf.readUtf(64), buf.readVarInt());
                        }
                        int rCount = Mth.clamp(buf.readVarInt(), 0, WIRE_MAX_RELICS);
                        Set<String> relics = new HashSet<>(rCount);
                        for (int i = 0; i < rCount; i++) {
                            relics.add(buf.readUtf(64));
                        }
                        int sCount = Mth.clamp(buf.readVarInt(), 0, WIRE_MAX_SKETCHES);
                        Set<String> sketches = new HashSet<>(sCount);
                        for (int i = 0; i < sCount; i++) {
                            sketches.add(buf.readUtf(96));
                        }
                        String lastTopic = buf.readUtf(64);
                        int followUps = Math.max(0, buf.readVarInt());
                        return new EngineerJournalData(stage, clarity, convs, list, topics, relics, sketches, lastTopic, followUps);
                    }
            );

    public EngineerJournalData {
        visualStage = Mth.clamp(visualStage, STAGE_DORMANT, STAGE_LIBERATED);
        memoryClarity = Mth.clamp(memoryClarity, 0, 100);
        totalConversations = Math.max(0, totalConversations);
        if (entries == null || entries.isEmpty()) {
            entries = List.of();
        } else {
            int start = Math.max(0, entries.size() - MAX_ARCHIVE_ENTRIES);
            entries = Collections.unmodifiableList(new ArrayList<>(entries.subList(start, entries.size())));
        }
        topicCounts = (topicCounts == null || topicCounts.isEmpty())
                ? Map.of()
                : Collections.unmodifiableMap(new HashMap<>(topicCounts));
        triggeredRelics = (triggeredRelics == null || triggeredRelics.isEmpty())
                ? Set.of()
                : Collections.unmodifiableSet(new HashSet<>(triggeredRelics));
        sketchedPoints = (sketchedPoints == null || sketchedPoints.isEmpty())
                ? Set.of()
                : Collections.unmodifiableSet(new HashSet<>(sketchedPoints));
        lastTopic = lastTopic != null ? lastTopic : "";
        followUpCount = Math.max(0, followUpCount);
    }

    public int getTopicAskCount(String topicKey) {
        if (topicKey == null || topicKey.isEmpty()) {
            return 0;
        }
        return topicCounts.getOrDefault(topicKey, 0);
    }

    public boolean hasTriggeredRelic(String relicKey) {
        return relicKey != null && !relicKey.isEmpty() && triggeredRelics.contains(relicKey);
    }

    public boolean hasSketchedPoint(String pointKey) {
        return pointKey != null && !pointKey.isEmpty() && sketchedPoints.contains(pointKey);
    }

    public boolean isSealDormant() {
        return this.visualStage == STAGE_DORMANT;
    }

    /**
     * Sönük mührü uyandırarak arşivi 6 saha kaydına (toplam 9 sayfaya) tamamlar.
     * Zaten Uyanık veya Özgür durumdaysa mevcut içeriği sıfırlamadan aynen korur.
     */
    public EngineerJournalData withAwakenedSeal(
            List<ArchiveEntry> seedEntries,
            JournalTelemetry telemetry,
            String markTopicKey
    ) {
        if (!isSealDormant()) {
            return this;
        }
        List<ArchiveEntry> nextEntries = new ArrayList<>(Math.max(this.entries.size(), AWAKENED_ARCHIVE_TARGET));
        nextEntries.addAll(this.entries);
        if (seedEntries != null) {
            for (ArchiveEntry seed : seedEntries) {
                if (nextEntries.size() >= AWAKENED_ARCHIVE_TARGET) {
                    break;
                }
                boolean duplicate = false;
                for (ArchiveEntry existing : nextEntries) {
                    if (existing.question().equals(seed.question())) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    nextEntries.add(seed);
                }
            }
        }
        Map<String, Integer> nextTopics = new HashMap<>(this.topicCounts);
        if (markTopicKey != null && !markTopicKey.isBlank()) {
            nextTopics.putIfAbsent(markTopicKey, 1);
        }
        int nextStage = (telemetry != null && telemetry.mainHearthRekindled()) ? STAGE_LIBERATED : STAGE_AWAKENED;
        int nextClarity = Math.max(35, Math.max(this.memoryClarity, computeClarity(this.totalConversations, telemetry)));
        return new EngineerJournalData(
                nextStage,
                nextClarity,
                this.totalConversations,
                nextEntries,
                nextTopics,
                this.triggeredRelics,
                this.sketchedPoints,
                this.lastTopic,
                this.followUpCount
        );
    }

    public EngineerJournalData withTriggeredRelic(String relicKey) {
        if (relicKey == null || relicKey.isBlank() || triggeredRelics.contains(relicKey)) {
            return this;
        }
        Set<String> nextRelics = new HashSet<>(this.triggeredRelics);
        nextRelics.add(relicKey);
        int nextStage = Math.max(STAGE_AWAKENED, this.visualStage);
        return new EngineerJournalData(nextStage, this.memoryClarity, this.totalConversations,
                this.entries, this.topicCounts, nextRelics, this.sketchedPoints, this.lastTopic, this.followUpCount);
    }

    public EngineerJournalData withAddedSketch(String pointKey, ArchiveEntry entry, int clarityGain) {
        if (pointKey == null || pointKey.isBlank() || entry == null) {
            return this;
        }
        List<ArchiveEntry> nextEntries = new ArrayList<>(this.entries.size() + 1);
        nextEntries.addAll(this.entries);
        nextEntries.add(entry);
        if (nextEntries.size() > MAX_ARCHIVE_ENTRIES) {
            nextEntries = new ArrayList<>(nextEntries.subList(nextEntries.size() - MAX_ARCHIVE_ENTRIES, nextEntries.size()));
        }
        Set<String> nextSketches = new HashSet<>(this.sketchedPoints);
        nextSketches.add(pointKey);
        int nextClarity = Mth.clamp(this.memoryClarity + Math.max(0, clarityGain), 0, 100);
        int nextStage = Math.max(STAGE_AWAKENED, this.visualStage);
        return new EngineerJournalData(nextStage, nextClarity, this.totalConversations,
                nextEntries, this.topicCounts, this.triggeredRelics, nextSketches, this.lastTopic, this.followUpCount);
    }

    public EngineerJournalData withUpsertedLastFall(ArchiveEntry deathEntry) {
        if (deathEntry == null) {
            return this;
        }
        List<ArchiveEntry> nextEntries = new ArrayList<>(this.entries.size() + 1);
        for (ArchiveEntry e : this.entries) {
            if ("SKETCH_LAST_FALL".equals(e.sketchId())
                    // Plain wording written by saves older than the lang files; new pages are found by sketch id.
                    || "Son Düşüş İzi".equals(e.question())
                    || "Last Fall Mark".equals(e.question())) {
                continue;
            }
            nextEntries.add(e);
        }
        nextEntries.add(deathEntry);
        if (nextEntries.size() > MAX_ARCHIVE_ENTRIES) {
            nextEntries = new ArrayList<>(nextEntries.subList(nextEntries.size() - MAX_ARCHIVE_ENTRIES, nextEntries.size()));
        }
        int nextStage = Math.max(STAGE_AWAKENED, this.visualStage);
        return new EngineerJournalData(nextStage, this.memoryClarity, this.totalConversations,
                nextEntries, this.topicCounts, this.triggeredRelics, this.sketchedPoints, this.lastTopic, this.followUpCount);
    }

    public EngineerJournalData syncedWithTelemetry(JournalTelemetry telemetry) {
        int nextClarity = Math.max(this.memoryClarity, computeClarity(this.totalConversations, telemetry));
        int nextStage = (telemetry != null && telemetry.mainHearthRekindled())
                ? STAGE_LIBERATED
                : ((this.visualStage >= STAGE_AWAKENED || nextClarity > 0 || !this.entries.isEmpty())
                ? STAGE_AWAKENED
                : STAGE_DORMANT);
        if (nextStage == this.visualStage && nextClarity == this.memoryClarity) {
            return this;
        }
        return new EngineerJournalData(nextStage, nextClarity, this.totalConversations,
                this.entries, this.topicCounts, this.triggeredRelics, this.sketchedPoints, this.lastTopic, this.followUpCount);
    }

    public EngineerJournalData withAppendedConversation(
            String topicKey,
            ArchiveEntry entry,
            JournalTelemetry telemetry
    ) {
        return withAppendedConversation(topicKey, "", this.lastTopic, this.followUpCount, entry, telemetry);
    }

    public EngineerJournalData withAppendedConversation(
            String topicKey,
            String newlyTriggeredRelicKey,
            String nextLastTopic,
            int nextFollowUpCount,
            ArchiveEntry entry,
            JournalTelemetry telemetry
    ) {
        List<ArchiveEntry> nextEntries = new ArrayList<>(this.entries.size() + 1);
        nextEntries.addAll(this.entries);
        nextEntries.add(entry);
        if (nextEntries.size() > MAX_ARCHIVE_ENTRIES) {
            nextEntries = new ArrayList<>(nextEntries.subList(nextEntries.size() - MAX_ARCHIVE_ENTRIES, nextEntries.size()));
        }

        Map<String, Integer> nextTopics = new HashMap<>(this.topicCounts);
        if (topicKey != null && !topicKey.isEmpty()) {
            nextTopics.merge(topicKey, 1, Integer::sum);
        }

        Set<String> nextRelics = new HashSet<>(this.triggeredRelics);
        if (newlyTriggeredRelicKey != null && !newlyTriggeredRelicKey.isBlank()) {
            nextRelics.add(newlyTriggeredRelicKey);
        }

        int nextConvs = this.totalConversations + 1;
        int nextStage = (telemetry != null && telemetry.mainHearthRekindled()) ? STAGE_LIBERATED : Math.max(STAGE_AWAKENED, this.visualStage);
        int nextClarity = Math.max(this.memoryClarity, computeClarity(nextConvs, telemetry));
        String safeLastTopic = nextLastTopic != null ? nextLastTopic : "";
        int safeFollowUp = Math.max(0, nextFollowUpCount);
        return new EngineerJournalData(nextStage, nextClarity, nextConvs, nextEntries,
                nextTopics, nextRelics, this.sketchedPoints, safeLastTopic, safeFollowUp);
    }

    public static int computeClarity(int conversations, JournalTelemetry telemetry) {
        if (telemetry == null) {
            return Mth.clamp(conversations * 5, 0, 100);
        }
        int score = Math.min(35, conversations * 5);
        score += Math.min(42, telemetry.tabletsReadCount() * 7);
        if (telemetry.visitedDeadEarth()) {
            score += 14;
        }
        score += Math.min(12, telemetry.rekindledAltarsCount() * 4);
        if (telemetry.watchmanDefeated()) {
            score += 10;
        }
        if (telemetry.mainHearthRekindled()) {
            score += 24;
        }
        return Mth.clamp(score, 0, 100);
    }
}
