package com.secretfire.client;

import com.secretfire.block.SecretFireBlocks;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Shared 4-chapter quest node catalog used by both EmberCodexScreen (interactive node map)
 * and ActiveQuestHudOverlay (top-left compact live tracker).
 */
public final class QuestTreeCatalog {
    public record QuestNode(
            String id,
            int bitIndex,
            String chapterTitle,
            String title,
            String defaultHudObjective,
            boolean sideBranch,
            int x,
            int y,
            int parentIndex,
            ItemStack icon,
            String engineerNote,
            String concreteStep,
            List<ItemStack> requiredGear
    ) {
    }

    public record ProgressSnapshot(
            int progressMask,
            int discoveredTabletsCount,
            int surfaceHearthsCount,
            int rekindledCount,
            boolean tyrantDefeated,
            boolean hasGrace,
            boolean mainHearthRekindled,
            boolean unlockedRecordsAny,
            boolean chapterOneStarted
    ) {
        public static final ProgressSnapshot EMPTY = new ProgressSnapshot(
                0, 0, 0, 0, false, false, false, false, false
        );
    }

    private static List<QuestNode> cachedNodes;
    private static Object cachedLanguage;

    private QuestTreeCatalog() {
    }

    public static List<QuestNode> getNodes() {
        Object language = net.minecraft.locale.Language.getInstance();
        if (cachedNodes == null || cachedLanguage != language) {
            cachedLanguage = language;
            cachedNodes = Collections.unmodifiableList(buildNodes());
        }
        return cachedNodes;
    }

    public static int indexOfId(String id) {
        if (id == null || id.isBlank()) {
            return -1;
        }
        List<QuestNode> nodes = getNodes();
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    public static QuestNode findById(String id) {
        int idx = indexOfId(id);
        return idx >= 0 ? getNodes().get(idx) : null;
    }

    public static boolean isNodeDone(QuestNode node, ProgressSnapshot s) {
        if (node == null || s == null) {
            return false;
        }
        if (!isNodeRawDone(node, s)) {
            return false;
        }
        if (node.parentIndex() >= 0) {
            List<QuestNode> nodes = getNodes();
            if (node.parentIndex() < nodes.size() && !isNodeDone(nodes.get(node.parentIndex()), s)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNodeRawDone(QuestNode node, ProgressSnapshot s) {
        return switch (node.id()) {
            case "meteor_crater" -> (s.progressMask() & 1) != 0 || s.hasGrace() || s.unlockedRecordsAny()
                    || s.discoveredTabletsCount() > 0 || s.surfaceHearthsCount() > 0;
            case "journal_awakened" -> (s.progressMask() & (1 << 14)) != 0 || s.mainHearthRekindled()
                    || s.discoveredTabletsCount() > 0;
            case "induction_shaft" -> (s.progressMask() & (1 << 2)) != 0 || s.mainHearthRekindled()
                    || s.discoveredTabletsCount() > 0 || s.surfaceHearthsCount() > 0;
            case "basalt_tablets" -> s.discoveredTabletsCount() >= 3;
            case "surface_hearths" -> s.surfaceHearthsCount() > 0 || s.mainHearthRekindled();
            case "first_watchman" -> (s.progressMask() & (1 << 9)) != 0 || s.mainHearthRekindled();
            case "eldur_awakened" -> s.tyrantDefeated();
            case "deep_caldera" -> (s.progressMask() & (1 << 13)) != 0;
            case "awakened_hearth" -> ((s.progressMask() & (1 << 15)) != 0) && s.mainHearthRekindled();
            default -> (s.progressMask() & (1 << node.bitIndex())) != 0;
        };
    }

    /**
     * Returns index of the next sequential main quest node (plus the endgame awakened_hearth and finale trial),
     * or -1 if the entire main quest line + endgame node are complete.
     */
    public static int computeNextAutoMainIndex(ProgressSnapshot s) {
        List<QuestNode> nodes = getNodes();
        for (int i = 0; i < nodes.size(); i++) {
            QuestNode n = nodes.get(i);
            if (!n.sideBranch() && !isNodeDone(n, s)) {
                return i;
            }
        }
        // Endgame in order: return home (awakened_hearth), then the finale trial (eldur_awakened).
        for (String endgameId : new String[]{"awakened_hearth", "eldur_awakened"}) {
            int endgameIdx = indexOfId(endgameId);
            if (endgameIdx >= 0 && !isNodeDone(nodes.get(endgameIdx), s)) {
                return endgameIdx;
            }
        }
        return -1;
    }

    /**
     * Codex fallback: picks next main quest node, then any open side branch, or last node if all complete.
     */
    public static int computeCodexHighlightIndex(ProgressSnapshot s) {
        int mainIdx = computeNextAutoMainIndex(s);
        if (mainIdx >= 0) {
            return mainIdx;
        }
        List<QuestNode> nodes = getNodes();
        for (int i = 0; i < nodes.size(); i++) {
            if (!isNodeDone(nodes.get(i), s)) {
                return i;
            }
        }
        return Math.max(0, nodes.size() - 1);
    }

    /**
     * Builds concise single-line live HUD objective text with real counters where applicable.
     */
    public static String formatHudObjective(QuestNode node, ProgressSnapshot s, LocalPlayer player) {
        if (node == null) {
            return "";
        }
        return switch (node.id()) {
            case "basalt_tablets" -> com.secretfire.text.Tx.s("secretfire.quest.t001") + Math.min(3, Math.max(0, s.discoveredTabletsCount())) + "/3";
            case "surface_hearths" -> com.secretfire.text.Tx.s("secretfire.quest.t002") + Math.min(1, Math.max(0, s.surfaceHearthsCount())) + "/1";
            case "core_breakers" -> {
                int count = countCoreBreakerGear(player);
                yield com.secretfire.text.Tx.s("secretfire.quest.t003") + count + "/2";
            }
            default -> node.defaultHudObjective();
        };
    }

    private static int countCoreBreakerGear(LocalPlayer player) {
        if (player == null) {
            return 0;
        }
        Inventory inv = player.getInventory();
        boolean hasCutter = false;
        boolean hasPressure = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) {
                continue;
            }
            if (st.is(SecretFireItems.THERMIC_CUTTER)) {
                hasCutter = true;
            }
            if (st.is(SecretFireItems.TECTONIC_MAUL) || st.is(SecretFireItems.PRESSURE_CRYSTAL)) {
                hasPressure = true;
            }
        }
        return (hasCutter ? 1 : 0) + (hasPressure ? 1 : 0);
    }

    private static List<QuestNode> buildNodes() {
        ItemStack chargedLantern = new ItemStack(SecretFireItems.EMBER_LANTERN);
        EmberLanternItem.setCharge(chargedLantern, EmberLanternItem.MAX_CHARGE);

        List<QuestNode> nodes = new ArrayList<>(16);

        // Bölüm I (y = 58)
        nodes.add(new QuestNode(
                "meteor_crater", 0, com.secretfire.text.Tx.s("secretfire.quest.t004"), com.secretfire.text.Tx.s("secretfire.quest.t005"),
                com.secretfire.text.Tx.s("secretfire.quest.t006"), false,
                32, 58, -1, new ItemStack(SecretFireBlocks.EMBER_METEORITE_ITEM),
                com.secretfire.text.Tx.s("secretfire.quest.t007"),
                com.secretfire.text.Tx.s("secretfire.quest.t008"),
                List.of(new ItemStack(SecretFireBlocks.EMBER_METEORITE_ITEM), new ItemStack(SecretFireItems.ENGINEER_JOURNAL))
        ));
        nodes.add(new QuestNode(
                "engineer_journal", 1, com.secretfire.text.Tx.s("secretfire.quest.t004"), com.secretfire.text.Tx.s("secretfire.quest.t009"),
                com.secretfire.text.Tx.s("secretfire.quest.t010"), false,
                74, 58, 0, new ItemStack(SecretFireItems.ENGINEER_JOURNAL),
                com.secretfire.text.Tx.s("secretfire.quest.t011"),
                com.secretfire.text.Tx.s("secretfire.quest.t012"),
                List.of(new ItemStack(SecretFireItems.ENGINEER_JOURNAL))
        ));
        // Bölüm II (y = 58)
        nodes.add(new QuestNode(
                "journal_awakened", 14, com.secretfire.text.Tx.s("secretfire.quest.t013"), com.secretfire.text.Tx.s("secretfire.quest.t014"),
                com.secretfire.text.Tx.s("secretfire.quest.t015"), false,
                118, 58, 1, new ItemStack(SecretFireItems.ENGINEER_JOURNAL),
                com.secretfire.text.Tx.s("secretfire.quest.t016"),
                com.secretfire.text.Tx.s("secretfire.quest.t017"),
                List.of(new ItemStack(SecretFireItems.ENGINEER_JOURNAL), new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM))
        ));
        nodes.add(new QuestNode(
                "induction_shaft", 2, com.secretfire.text.Tx.s("secretfire.quest.t013"), com.secretfire.text.Tx.s("secretfire.quest.t018"),
                com.secretfire.text.Tx.s("secretfire.quest.t019"), false,
                164, 58, 2, new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM),
                com.secretfire.text.Tx.s("secretfire.quest.t020"),
                com.secretfire.text.Tx.s("secretfire.quest.t021"),
                List.of(new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM), new ItemStack(SecretFireItems.STAR_IRON_INGOT), new ItemStack(Items.DIAMOND))
        ));

        // Bölüm III (y = 102 .. 152)
        nodes.add(new QuestNode(
                "unquenched_light", 3, com.secretfire.text.Tx.s("secretfire.quest.t022"), com.secretfire.text.Tx.s("secretfire.quest.t023"),
                com.secretfire.text.Tx.s("secretfire.quest.t024"), false,
                40, 102, 3, chargedLantern,
                com.secretfire.text.Tx.s("secretfire.quest.t025"),
                com.secretfire.text.Tx.s("secretfire.quest.t026"),
                List.of(chargedLantern, new ItemStack(Items.SOUL_TORCH), new ItemStack(SecretFireBlocks.FIELD_HEATER_ITEM))
        ));
        nodes.add(new QuestNode(
                "heavy_gravity", 4, com.secretfire.text.Tx.s("secretfire.quest.t022"), com.secretfire.text.Tx.s("secretfire.quest.t027"),
                com.secretfire.text.Tx.s("secretfire.quest.t028"), true,
                84, 102, 4, new ItemStack(SecretFireItems.KINETIC_BOOTS),
                com.secretfire.text.Tx.s("secretfire.quest.t029"),
                com.secretfire.text.Tx.s("secretfire.quest.t030"),
                List.of(new ItemStack(SecretFireItems.KINETIC_BOOTS), new ItemStack(SecretFireItems.PYRITE_INGOT))
        ));
        nodes.add(new QuestNode(
                "deep_geothermal", 5, com.secretfire.text.Tx.s("secretfire.quest.t022"), com.secretfire.text.Tx.s("secretfire.quest.t031"),
                com.secretfire.text.Tx.s("secretfire.quest.t032"), false,
                128, 102, 4, new ItemStack(SecretFireItems.THERMONITE_CRYSTAL),
                com.secretfire.text.Tx.s("secretfire.quest.t033"),
                com.secretfire.text.Tx.s("secretfire.quest.t034"),
                List.of(new ItemStack(SecretFireItems.THERMONITE_CRYSTAL), new ItemStack(SecretFireBlocks.THERMONITE_ORE_ITEM))
        ));
        nodes.add(new QuestNode(
                "silent_step", 6, com.secretfire.text.Tx.s("secretfire.quest.t035"), com.secretfire.text.Tx.s("secretfire.quest.t036"),
                com.secretfire.text.Tx.s("secretfire.quest.t037"), true,
                174, 102, 6, new ItemStack(SecretFireItems.ACOUSTIC_CHITIN),
                com.secretfire.text.Tx.s("secretfire.quest.t038"),
                com.secretfire.text.Tx.s("secretfire.quest.t039"),
                List.of(new ItemStack(SecretFireItems.ACOUSTIC_CHITIN), new ItemStack(SecretFireItems.RIFT_SCANNER))
        ));

        nodes.add(new QuestNode(
                "basalt_tablets", 7, com.secretfire.text.Tx.s("secretfire.quest.t022"), com.secretfire.text.Tx.s("secretfire.quest.t040"),
                com.secretfire.text.Tx.s("secretfire.quest.t041"), false,
                40, 152, 6, new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM),
                com.secretfire.text.Tx.s("secretfire.quest.t042"),
                com.secretfire.text.Tx.s("secretfire.quest.t043"),
                List.of(new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM), new ItemStack(SecretFireItems.EMBER_COMPASS))
        ));
        nodes.add(new QuestNode(
                "surface_hearths", 8, com.secretfire.text.Tx.s("secretfire.quest.t022"), com.secretfire.text.Tx.s("secretfire.quest.t044"),
                com.secretfire.text.Tx.s("secretfire.quest.t045"), false,
                84, 152, 8, new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM),
                com.secretfire.text.Tx.s("secretfire.quest.t046"),
                com.secretfire.text.Tx.s("secretfire.quest.t047"),
                List.of(new ItemStack(SecretFireBlocks.ANCIENT_ALTAR_ITEM), chargedLantern)
        ));
        nodes.add(new QuestNode(
                "first_watchman", 9, com.secretfire.text.Tx.s("secretfire.quest.t022"), com.secretfire.text.Tx.s("secretfire.quest.t048"),
                com.secretfire.text.Tx.s("secretfire.quest.t049"), false,
                128, 152, 9, new ItemStack(SecretFireItems.SEAL_EMBLEM),
                com.secretfire.text.Tx.s("secretfire.quest.t050"),
                com.secretfire.text.Tx.s("secretfire.quest.t051"),
                List.of(new ItemStack(SecretFireItems.SEAL_EMBLEM), chargedLantern)
        ));
        nodes.add(new QuestNode(
                "watchman_monument", 10, com.secretfire.text.Tx.s("secretfire.quest.t052"), com.secretfire.text.Tx.s("secretfire.quest.t053"),
                com.secretfire.text.Tx.s("secretfire.quest.t054"), true,
                174, 166, 10, chargedLantern,
                com.secretfire.text.Tx.s("secretfire.quest.t055"),
                com.secretfire.text.Tx.s("secretfire.quest.t056"),
                List.of(new ItemStack(SecretFireBlocks.INSCRIBED_TABLET_ITEM), chargedLantern)
        ));
        nodes.add(new QuestNode(
                // Finale: listed here to keep every node's list index stable, drawn last in the Bölüm IV row.
                "eldur_awakened", 11, com.secretfire.text.Tx.s("secretfire.quest.t057"), com.secretfire.text.Tx.s("secretfire.quest.t058"),
                com.secretfire.text.Tx.s("secretfire.quest.t059"), true,
                164, 208, 15, new ItemStack(SecretFireItems.COMMANDER_INSIGNIA),
                com.secretfire.text.Tx.s("secretfire.quest.t060"),
                com.secretfire.text.Tx.s("secretfire.quest.t061"),
                List.of(new ItemStack(SecretFireItems.CINDER_CREST), new ItemStack(SecretFireItems.COMMANDER_INSIGNIA))
        ));

        // Bölüm IV (y = 208)
        nodes.add(new QuestNode(
                "core_breakers", 12, com.secretfire.text.Tx.s("secretfire.quest.t062"), com.secretfire.text.Tx.s("secretfire.quest.t063"),
                com.secretfire.text.Tx.s("secretfire.quest.t064"), false,
                32, 208, 10, new ItemStack(SecretFireItems.THERMIC_CUTTER),
                com.secretfire.text.Tx.s("secretfire.quest.t065"),
                com.secretfire.text.Tx.s("secretfire.quest.t066"),
                List.of(new ItemStack(SecretFireItems.THERMIC_CUTTER), new ItemStack(SecretFireItems.TECTONIC_MAUL), new ItemStack(SecretFireItems.PRESSURE_CRYSTAL))
        ));
        nodes.add(new QuestNode(
                "deep_caldera", 13, com.secretfire.text.Tx.s("secretfire.quest.t062"), com.secretfire.text.Tx.s("secretfire.quest.t067"),
                com.secretfire.text.Tx.s("secretfire.quest.t068"), false,
                76, 208, 13, new ItemStack(SecretFireBlocks.GEOTHERMAL_VEIN_STONE_ITEM),
                com.secretfire.text.Tx.s("secretfire.quest.t069"),
                com.secretfire.text.Tx.s("secretfire.quest.t070"),
                List.of(new ItemStack(SecretFireItems.GEOTHERMAL_CORE), new ItemStack(SecretFireItems.THERMIC_CUTTER), new ItemStack(SecretFireItems.EMBER_LANTERN))
        ));
        nodes.add(new QuestNode(
                "awakened_hearth", 15, com.secretfire.text.Tx.s("secretfire.quest.t062"), com.secretfire.text.Tx.s("secretfire.quest.t071"),
                com.secretfire.text.Tx.s("secretfire.quest.t072"), true,
                120, 208, 14, new ItemStack(SecretFireItems.SINGULARITY_CATALYST),
                com.secretfire.text.Tx.s("secretfire.quest.t073"),
                com.secretfire.text.Tx.s("secretfire.quest.t074"),
                List.of(new ItemStack(SecretFireItems.GEOTHERMAL_CORE), new ItemStack(SecretFireItems.SINGULARITY_CATALYST), new ItemStack(SecretFireItems.SINGULARITY_AEGIS_CHESTPLATE))
        ));

        return nodes;
    }
}
