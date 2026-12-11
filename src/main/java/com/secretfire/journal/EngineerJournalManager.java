package com.secretfire.journal;

import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.SecretFireBlocks;
import com.secretfire.block.entity.AncientAltarBlockEntity;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.CloseEngineerJournalPayload;
import com.secretfire.network.EngineerJournalReplyPayload;
import com.secretfire.network.OpenEngineerJournalPayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import com.secretfire.world.AscensionTransitionManager;
import com.secretfire.world.DeadEarthEnvironmentManager;
import com.secretfire.world.DeadEarthSavedData;
import com.secretfire.world.SecretFireProgressManager;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side coordinator for Mühendisin Günlüğü (secretfire:engineer_journal):
 * tracks open GUI sessions, snapshots live telemetry without network calls,
 * updates ItemStack DataComponents + CustomModelData, interrupts cleanly on damage,
 * and handles Main Hearth (0, 0) copy recovery if the player loses their journal.
 */
public final class EngineerJournalManager {
    private static final Set<UUID> OPEN_SESSIONS = ConcurrentHashMap.newKeySet();

    private EngineerJournalManager() {
    }

    public static void clearAll() {
        OPEN_SESSIONS.clear();
    }

    public static void clearPlayer(UUID uuid) {
        if (uuid != null) {
            OPEN_SESSIONS.remove(uuid);
        }
    }

    public static boolean isOpenFor(ServerPlayer player) {
        return player != null && OPEN_SESSIONS.contains(player.getUUID());
    }

    public static void closeFromClient(ServerPlayer player) {
        if (player != null) {
            OPEN_SESSIONS.remove(player.getUUID());
        }
    }

    public static void onPlayerDamaged(ServerPlayer player, DamageSource source, float damageTaken) {
        if (player == null || source == null || damageTaken <= 0.0f || !OPEN_SESSIONS.contains(player.getUUID())) {
            return;
        }
        if (source.is(DamageTypeTags.IS_FREEZING) || source.is(DamageTypes.FREEZE)) {
            return;
        }
        boolean combatOrImpact = source.getEntity() != null
                || source.getDirectEntity() != null
                || source.is(DamageTypeTags.IS_EXPLOSION)
                || source.is(DamageTypeTags.IS_FALL);
        if (!combatOrImpact) {
            return;
        }
        OPEN_SESSIONS.remove(player.getUUID());
        ServerPlayNetworking.send(player, new CloseEngineerJournalPayload(true));
        player.sendOverlayMessage(com.secretfire.text.Tx.c("⟦secretfire.journal.t157⟧")
                .withStyle(s -> s.withColor(0xFFFF7A5A)));
    }

    public static void openJournal(ServerPlayer player, ServerLevel level, InteractionHand hand, ItemStack stack) {
        if (player == null || level == null || stack.isEmpty()) {
            return;
        }
        JournalTelemetry telemetry = buildTelemetry(level, player);
        EngineerJournalData synced = getData(stack).syncedWithTelemetry(telemetry);
        setData(stack, synced);

        String initialRelicKey = EngineerJournalBrain.pickFirstUntriggeredRelicKey(telemetry, synced);
        if (!initialRelicKey.isEmpty()) {
            synced = synced.withTriggeredRelic(initialRelicKey);
        }
        setData(stack, synced);

        OPEN_SESSIONS.add(player.getUUID());
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.34f, 0.78f);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.58f, 0.92f);

        String initialRelicQuote = initialRelicKey.isEmpty() ? "" : ("__relic__:" + initialRelicKey);
        ServerPlayNetworking.send(player, new OpenEngineerJournalPayload(hand, synced, telemetry, initialRelicQuote));
    }

    public static void handleQuestion(
            ServerPlayer player,
            ServerLevel level,
            InteractionHand hand,
            String question,
            boolean turkishLocale
    ) {
        if (player == null || level == null || question == null || question.isBlank()) {
            return;
        }
        ItemStack stack = resolveJournalStack(player, hand);
        if (stack.isEmpty()) {
            return;
        }
        JournalTelemetry telemetry = buildTelemetry(level, player);
        EngineerJournalData current = getData(stack).syncedWithTelemetry(telemetry);
        String asked = JournalChips.sanitize(question.trim());
        if (asked.isBlank()) {
            return;
        }
        EngineerJournalBrain.ReplyOutcome outcome =
                EngineerJournalBrain.generateReply(JournalChips.canonical(asked), current, telemetry, turkishLocale);

        EngineerJournalData.ArchiveEntry entry = new EngineerJournalData.ArchiveEntry(
                asked,
                outcome.replyText(),
                outcome.sketchId(),
                level.getGameTime(),
                outcome.relicQuote()
        );
        String topicForRepeat = outcome.incrementRepetition() ? outcome.topicKey() : "";
        EngineerJournalData updated = current.withAppendedConversation(
                topicForRepeat,
                outcome.relicKey(),
                outcome.nextLastTopic(),
                outcome.nextFollowUpCount(),
                entry,
                telemetry
        );
        setData(stack, updated);
        player.getInventory().setChanged();

        com.secretfire.world.SecretFireProgressManager.unlock(player, "engineer_journal");
        // Refresh updated journal data after any first-time story milestone note
        EngineerJournalData finalData = getData(stack);
        ServerPlayNetworking.send(player, new EngineerJournalReplyPayload(entry, finalData, telemetry));
    }

    public static boolean tryRecoverAtMainHearth(ServerLevel level, BlockPos hearthPos, ServerPlayer player) {
        return tryGrantRecoveryCopy(
                level,
                hearthPos,
                player,
                true,
                "⟦secretfire.journal.t158⟧"
        );
    }

    public static boolean tryGrantOverworldRecoveryCopy(ServerLevel level, BlockPos originPos, ServerPlayer player) {
        return tryGrantRecoveryCopy(
                level,
                originPos,
                player,
                false,
                "⟦secretfire.journal.t159⟧"
        );
    }

    private static boolean tryGrantRecoveryCopy(
            ServerLevel level,
            BlockPos originPos,
            ServerPlayer player,
            boolean awakenAtLeastStage1,
            String overlayMsg
    ) {
        if (level == null || player == null || hasJournalInInventory(player)) {
            return false;
        }
        ItemStack recovered = new ItemStack(SecretFireItems.ENGINEER_JOURNAL);
        JournalTelemetry telemetry = buildTelemetry(level, player);
        EngineerJournalData initial = EngineerJournalData.EMPTY.syncedWithTelemetry(telemetry);
        int stage = telemetry.mainHearthRekindled()
                ? EngineerJournalData.STAGE_LIBERATED
                : (awakenAtLeastStage1 || initial.memoryClarity() > 0
                ? Math.max(EngineerJournalData.STAGE_AWAKENED, initial.visualStage())
                : initial.visualStage());
        int clarity = awakenAtLeastStage1 ? Math.max(20, initial.memoryClarity()) : initial.memoryClarity();
        EngineerJournalData recoveredData = new EngineerJournalData(
                stage,
                clarity,
                initial.totalConversations(),
                initial.entries(),
                initial.topicCounts(),
                initial.triggeredRelics(),
                initial.sketchedPoints()
        );
        if (telemetry.hasLastDeath()) {
            recoveredData = recoveredData.withUpsertedLastFall(buildLastFallEntry(
                    new BlockPos(telemetry.lastDeathX(), telemetry.lastDeathY(), telemetry.lastDeathZ()),
                    level.getGameTime()
            ));
        }
        setData(recovered, recoveredData);

        if (!player.getInventory().add(recovered)) {
            net.minecraft.world.level.block.Block.popResource(level, originPos.above(), recovered);
        }
        player.getInventory().setChanged();

        level.playSound(null, originPos.getX() + 0.5, originPos.getY() + 1.0, originPos.getZ() + 0.5,
                SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 0.72f, 0.94f);
        level.playSound(null, originPos.getX() + 0.5, originPos.getY() + 1.0, originPos.getZ() + 0.5,
                SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.BLOCKS, 0.50f, 0.85f);
        player.sendOverlayMessage(com.secretfire.text.Tx.c(overlayMsg)
                .withStyle(s -> s.withColor(0xFFF3C66E)));
        return true;
    }

    /**
     * Sönük haldeki Mühendisin Günlüğü'nü Krater Ateşi, antik sunak veya ısı ünitesi
     * üzerinde sağ tıkla uyandırıp 9 sayfalık dolu duruma çevirir. Zaten uyanıksa hiçbir şeyi
     * sıfırlamaz ve yeniden uyanış efekti oynatmaz.
     */
    public static boolean tryAwakenAtFocus(
            ServerLevel level,
            BlockPos focusPos,
            ServerPlayer player,
            ItemStack stack
    ) {
        if (level == null || focusPos == null || player == null || stack == null || stack.isEmpty()) {
            return false;
        }
        if (!stack.is(SecretFireItems.ENGINEER_JOURNAL)) {
            return false;
        }
        EngineerJournalData cur = getData(stack);
        if (!cur.isSealDormant()) {
            return false;
        }
        JournalTelemetry telemetry = buildTelemetry(level, player);
        EngineerJournalData awakened = cur.withAwakenedSeal(
                buildAwakenedSealEntries(level.getGameTime()),
                telemetry,
                "story_engineer_journal"
        );
        setData(stack, awakened);
        player.getInventory().setChanged();
        SecretFireProgressManager.unlock(player, "engineer_journal");
        SecretFireProgressManager.unlock(player, "journal_awakened");

        double fx = focusPos.getX() + 0.5;
        double fy = focusPos.getY() + 0.95;
        double fz = focusPos.getZ() + 0.5;
        var rng = level.getRandom();
        level.playSound(null, fx, fy, fz, SecretFireSounds.SANCTUARY_PULSE, SoundSource.BLOCKS,
                SecretFireSounds.varyVolume(rng, 0.58f), SecretFireSounds.varyPitch(rng, 0.92f));
        level.playSound(null, fx, fy, fz, SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS,
                0.76f, SecretFireSounds.varyPitch(rng, 0.88f));

        // Iris uyumlu ve sınırlı partikül patlaması (toplam 12 adet)
        level.sendParticles(ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFE082),
                fx, fy + 0.12, fz, 6, 0.24, 0.18, 0.24, 0.04);
        level.sendParticles(ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFAA33),
                fx, fy + 0.10, fz, 4, 0.22, 0.16, 0.22, 0.03);
        level.sendParticles(ParticleTypes.SMOKE,
                fx, fy + 0.14, fz, 2, 0.16, 0.12, 0.16, 0.015);

        player.sendOverlayMessage(com.secretfire.text.Tx.c(( "⟦secretfire.journal.t160⟧"
                ))
                .withStyle(s -> s.withColor(0xFFF3C66E)));
        return true;
    }

    private static List<EngineerJournalData.ArchiveEntry> buildAwakenedSealEntries(long tick) {
        return List.of(
                new EngineerJournalData.ArchiveEntry(
                        "⟦secretfire.journal.t161⟧",
                        "⟦secretfire.journal.t162⟧",
                        "SKETCH_THERMAL_SURVIVAL",
                        tick,
                        ""
                ),
                new EngineerJournalData.ArchiveEntry(
                        "⟦secretfire.journal.t164⟧",
                        "⟦secretfire.journal.t165⟧",
                        "",
                        tick,
                        ""
                ),
                new EngineerJournalData.ArchiveEntry(
                        "⟦secretfire.journal.t166⟧",
                        "⟦secretfire.journal.t167⟧",
                        "SKETCH_SMITH_VIGIL",
                        tick,
                        ""
                ),
                new EngineerJournalData.ArchiveEntry(
                        "⟦secretfire.journal.t168⟧",
                        "⟦secretfire.journal.t169⟧",
                        "SKETCH_CALDERA_SHAFT",
                        tick,
                        ""
                ),
                new EngineerJournalData.ArchiveEntry(
                        "⟦secretfire.journal.t171⟧",
                        "⟦secretfire.journal.t172⟧",
                        "SKETCH_ELDUR_SEAL",
                        tick,
                        ""
                )
        );
    }

    public static void syncJournalStackOnTick(ItemStack stack, ServerLevel level, ServerPlayer player) {
        if (stack == null || stack.isEmpty() || level == null || player == null) {
            return;
        }
        EngineerJournalData cur = getData(stack);
        boolean hearthDone = SecretFireBridge.isMainHearthRekindled();
        if (!hearthDone) {
            ServerLevel deadEarth = DeadEarthEnvironmentManager.isDeadEarth(level)
                    ? level
                    : level.getServer().getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);
            if (deadEarth != null && DeadEarthSavedData.get(deadEarth).isCalderaOpened()) {
                hearthDone = true;
            }
        }
        int targetStage = hearthDone
                ? EngineerJournalData.STAGE_LIBERATED
                : ((cur.visualStage() >= EngineerJournalData.STAGE_AWAKENED || cur.memoryClarity() > 0 || !cur.entries().isEmpty())
                ? EngineerJournalData.STAGE_AWAKENED
                : EngineerJournalData.STAGE_DORMANT);
        CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
        float currentCmd = (cmd != null && !cmd.floats().isEmpty()) ? cmd.floats().get(0) : -1.0f;
        if (targetStage != cur.visualStage() || Math.abs(currentCmd - targetStage) > 0.05f) {
            setData(stack, new EngineerJournalData(
                    targetStage,
                    cur.memoryClarity(),
                    cur.totalConversations(),
                    cur.entries(),
                    cur.topicCounts(),
                    cur.triggeredRelics(),
                    cur.sketchedPoints(),
                    cur.lastTopic(),
                    cur.followUpCount()
            ));
        }
    }

    public static boolean isSketchableStructureBlock(BlockState state) {
        if (state == null) {
            return false;
        }
        return state.is(SecretFireBlocks.INSCRIBED_TABLET)
                || state.is(SecretFireBlocks.ANCIENT_ALTAR)
                || state.is(SecretFireBlocks.PLATED_IRIDIUM_PANEL)
                || state.is(SecretFireBlocks.CRYO_CRYSTAL_LAMP)
                || state.is(SecretFireBlocks.THERMONITE_BEACON_LAMP)
                || state.is(SecretFireBlocks.CHISELED_CRYO_MONOLITH)
                || state.is(SecretFireBlocks.GEOTHERMAL_VEIN_STONE)
                || state.is(SecretFireBlocks.EMBER_METEORITE)
                || state.is(SecretFireBlocks.FIELD_HEATER);
    }

    public static void tryEtchStructureSketch(
            ServerLevel level,
            ServerPlayer player,
            ItemStack stack,
            BlockPos pos,
            Vec3 clickLoc
    ) {
        if (level == null || player == null || stack == null || stack.isEmpty() || pos == null) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (!isSketchableStructureBlock(state)) {
            return;
        }
        String pointKey = level.dimension().identifier() + "@" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
        EngineerJournalData cur = getData(stack);

        if (cur.hasSketchedPoint(pointKey)) {
            level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.35f, 0.78f);
            player.sendOverlayMessage(com.secretfire.text.Tx.c(( "⟦secretfire.journal.t173⟧"
                    ))
                    .withStyle(s -> s.withColor(0xFFD6B47C)));
            return;
        }

        StructureSketchInfo info = describeStructureForSketch(level, pos, state);
        String header = info.title() + " (" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")";
        EngineerJournalData.ArchiveEntry entry = new EngineerJournalData.ArchiveEntry(
                header,
                info.note(),
                info.sketchId(),
                level.getGameTime(),
                ""
        );
        EngineerJournalData next = cur.withAddedSketch(pointKey, entry, 4);
        setData(stack, next);
        player.getInventory().setChanged();

        double px = clickLoc != null ? clickLoc.x : (pos.getX() + 0.5);
        double py = clickLoc != null ? clickLoc.y + 0.08 : (pos.getY() + 0.9);
        double pz = clickLoc != null ? clickLoc.z : (pos.getZ() + 0.5);
        level.playSound(null, px, py, pz,
                SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, SoundSource.PLAYERS, 0.62f, 0.84f);
        level.playSound(null, px, py, pz,
                SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.42f, 0.76f);
        level.sendParticles(ParticleTypes.ASH, px, py, pz, 8, 0.16, 0.12, 0.16, 0.01);
        level.sendParticles(ParticleTypes.SMOKE, px, py, pz, 4, 0.10, 0.08, 0.10, 0.008);

        player.sendOverlayMessage(com.secretfire.text.Tx.c(( "⟦secretfire.journal.t174⟧"
                ))
                .withStyle(s -> s.withColor(0xFFE8B45A)));
    }

    private record StructureSketchInfo(String title, String note, String sketchId) {}

    private static StructureSketchInfo describeStructureForSketch(
            ServerLevel level,
            BlockPos pos,
            BlockState state
    ) {
        if (state.is(SecretFireBlocks.INSCRIBED_TABLET)) {
            return new StructureSketchInfo(
                    ( "⟦secretfire.journal.t175⟧" ),
                    ( "⟦secretfire.journal.t176⟧"
                            ),
                    "SKETCH_SMITH_VIGIL"
            );
        }
        if (state.is(SecretFireBlocks.ANCIENT_ALTAR)) {
            if (level.getBlockEntity(pos) instanceof AncientAltarBlockEntity be) {
                if (be.isMainHearth()) {
                    boolean vic = SecretFireBridge.isMainHearthRekindled();
                    return new StructureSketchInfo(
                            ( "⟦secretfire.journal.t177⟧" ),
                            ( (vic ? "⟦secretfire.journal.t178⟧" : "⟦secretfire.journal.t179⟧")
                                    ),
                            vic ? "SKETCH_RETURN_HEARTH" : "SKETCH_CALDERA_SHAFT"
                    );
                }
                if (be.isAscensionColumn()) {
                    return new StructureSketchInfo(
                            ( "⟦secretfire.journal.t180⟧" ),
                            ( "⟦secretfire.journal.t181⟧"
                                    ),
                            "SKETCH_RETURN_HEARTH"
                    );
                }
                if (be.isFoundryHearth()) {
                    return new StructureSketchInfo(
                            ( "⟦secretfire.journal.t182⟧" ),
                            ( "⟦secretfire.journal.t183⟧"
                                    ),
                            "SKETCH_THERMAL_SURVIVAL"
                    );
                }
                if (be.isObservatoryBeacon()) {
                    return new StructureSketchInfo(
                            ( "⟦secretfire.journal.t184⟧" ),
                            ( "⟦secretfire.journal.t185⟧"
                                    ),
                            "SKETCH_PORTAL_GATE"
                    );
                }
            }
            boolean lit = state.hasProperty(AncientAltarBlock.LIT) && state.getValue(AncientAltarBlock.LIT);
            return new StructureSketchInfo(
                    ( (lit ? "⟦secretfire.journal.t186⟧" : "⟦secretfire.journal.t187⟧") ),
                    ( "⟦secretfire.journal.t188⟧"
                            ),
                    "SKETCH_PORTAL_GATE"
            );
        }
        if (state.is(SecretFireBlocks.PLATED_IRIDIUM_PANEL)
                || state.is(SecretFireBlocks.CRYO_CRYSTAL_LAMP)
                || state.is(SecretFireBlocks.THERMONITE_BEACON_LAMP)) {
            return new StructureSketchInfo(
                    ( "⟦secretfire.journal.t189⟧" ),
                    ( "⟦secretfire.journal.t190⟧"
                            ),
                    "SKETCH_PORTAL_GATE"
            );
        }
        if (state.is(SecretFireBlocks.CHISELED_CRYO_MONOLITH)) {
            return new StructureSketchInfo(
                    ( "⟦secretfire.journal.t191⟧" ),
                    ( "⟦secretfire.journal.t192⟧"
                            ),
                    "SKETCH_SMITH_VIGIL"
            );
        }
        if (state.is(SecretFireBlocks.GEOTHERMAL_VEIN_STONE)) {
            return new StructureSketchInfo(
                    ( "⟦secretfire.journal.t193⟧" ),
                    ( "⟦secretfire.journal.t194⟧"
                            ),
                    "SKETCH_CALDERA_SHAFT"
            );
        }
        if (state.is(SecretFireBlocks.EMBER_METEORITE)) {
            return new StructureSketchInfo(
                    ( "⟦secretfire.journal.t195⟧" ),
                    ( "⟦secretfire.journal.t196⟧"
                            ),
                    "SKETCH_PORTAL_GATE"
            );
        }
        return new StructureSketchInfo(
                ( "⟦secretfire.journal.t197⟧" ),
                ( "⟦secretfire.journal.t198⟧"
                        ),
                "SKETCH_THERMAL_SURVIVAL"
        );
    }

    public static void recordDeadEarthDeath(ServerLevel level, ServerPlayer player) {
        if (level == null || player == null || !DeadEarthEnvironmentManager.isDeadEarth(level)) {
            return;
        }
        BlockPos deathPos = player.blockPosition().immutable();
        DeadEarthSavedData.get(level).setPlayerLastDeath(player.getUUID(), deathPos);
        EngineerJournalData.ArchiveEntry entry = buildLastFallEntry(deathPos, level.getGameTime());

        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.is(SecretFireItems.ENGINEER_JOURNAL)) {
                continue;
            }
            EngineerJournalData updated = getData(st).withUpsertedLastFall(entry);
            setData(st, updated);
        }
        inv.setChanged();
    }

    private static EngineerJournalData.ArchiveEntry buildLastFallEntry(BlockPos deathPos, long gameTime) {
        String title = "⟦secretfire.journal.t199⟧";
        String body = com.secretfire.text.Tx.m("secretfire.journal.t200", deathPos.getX(), deathPos.getY(), deathPos.getZ());
        return new EngineerJournalData.ArchiveEntry(title, body, "SKETCH_LAST_FALL", gameTime, "");
    }

    public static boolean hasJournalInInventory(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(SecretFireItems.ENGINEER_JOURNAL)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Automatically logs a concise 1-2 sentence field milestone into the player's carried journal
     * and boosts memoryClarity without duplicating entries for the same story node.
     */
    public static void appendStoryMilestoneNote(
            ServerLevel level,
            ServerPlayer player,
            String nodeId,
            String heading,
            String note,
            int clarityGain,
            boolean forceLiberated
    ) {
        appendStoryMilestoneNote(level, player, nodeId, heading, note, clarityGain, forceLiberated, false);
    }

    public static void appendStoryMilestoneNote(
            ServerLevel level,
            ServerPlayer player,
            String nodeId,
            String heading,
            String note,
            int clarityGain,
            boolean forceLiberated,
            boolean preserveDormant
    ) {
        if (level == null || player == null || nodeId == null || note == null || note.isBlank()) {
            return;
        }
        String topicKey = "story_" + nodeId;
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.is(SecretFireItems.ENGINEER_JOURNAL)) {
                continue;
            }
            EngineerJournalData cur = getData(st);
            if (cur.getTopicAskCount(topicKey) > 0) {
                return;
            }
            JournalTelemetry telemetry = buildTelemetry(level, player);
            EngineerJournalData.ArchiveEntry entry = new EngineerJournalData.ArchiveEntry(
                    heading,
                    note,
                    nodeId.startsWith("tablet_") ? ("tablet_0".equals(nodeId) ? "SKETCH_PORTAL_GATE" : "SKETCH_SMITH_VIGIL") : "",
                    level.getGameTime(),
                    ""
            );
            EngineerJournalData next = cur.withAppendedConversation(topicKey, entry, telemetry);
            int boostedClarity = Math.min(100, Math.max(next.memoryClarity(), cur.memoryClarity() + clarityGain));
            int nextStage;
            if (forceLiberated || telemetry.mainHearthRekindled()) {
                nextStage = EngineerJournalData.STAGE_LIBERATED;
            } else if (preserveDormant && cur.isSealDormant()) {
                nextStage = EngineerJournalData.STAGE_DORMANT;
            } else {
                nextStage = Math.max(EngineerJournalData.STAGE_AWAKENED, next.visualStage());
            }
            setData(st, new EngineerJournalData(
                    nextStage,
                    boostedClarity,
                    next.totalConversations(),
                    next.entries(),
                    next.topicCounts(),
                    next.triggeredRelics(),
                    next.sketchedPoints(),
                    next.lastTopic(),
                    next.followUpCount()
            ));
            player.getInventory().setChanged();
            return;
        }
    }

    public static EngineerJournalData getData(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return EngineerJournalData.EMPTY;
        }
        EngineerJournalData data = stack.get(SecretFireItems.ENGINEER_JOURNAL_DATA);
        return data != null ? data : EngineerJournalData.EMPTY;
    }

    public static void setData(ItemStack stack, EngineerJournalData data) {
        if (stack == null || stack.isEmpty() || data == null) {
            return;
        }
        stack.set(SecretFireItems.ENGINEER_JOURNAL_DATA, data);
        stack.set(DataComponents.CUSTOM_MODEL_DATA,
                new CustomModelData(List.of((float) data.visualStage()), List.of(), List.of(), List.of()));
    }

    private static ItemStack resolveJournalStack(ServerPlayer player, InteractionHand preferredHand) {
        ItemStack inHand = player.getItemInHand(preferredHand);
        if (inHand.is(SecretFireItems.ENGINEER_JOURNAL)) {
            return inHand;
        }
        InteractionHand other = preferredHand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack inOther = player.getItemInHand(other);
        if (inOther.is(SecretFireItems.ENGINEER_JOURNAL)) {
            return inOther;
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack candidate = inv.getItem(i);
            if (candidate.is(SecretFireItems.ENGINEER_JOURNAL)) {
                return candidate;
            }
        }
        return ItemStack.EMPTY;
    }

    public static JournalTelemetry buildTelemetry(ServerLevel level, ServerPlayer player) {
        boolean inDeadEarth = DeadEarthEnvironmentManager.isDeadEarth(level);
        ServerLevel deadEarth = inDeadEarth
                ? level
                : level.getServer().getLevel(DeadEarthEnvironmentManager.DEAD_EARTH_LEVEL_KEY);

        DeadEarthSavedData saved = deadEarth != null ? DeadEarthSavedData.get(deadEarth) : null;
        boolean mainHearthBuilt = saved != null && saved.isMainHearthBuilt();
        boolean watchmanDefeated = SecretFireBridge.isWatchmanDefeated();
        boolean watchmanKilledBeforeTruth = SecretFireBridge.isWatchmanKilledBeforeTruth();
        boolean calderaOpened = saved != null && saved.isCalderaOpened();
        boolean mainHearthRekindled = calderaOpened || SecretFireBridge.isMainHearthRekindled();
        boolean visitedDeadEarth = inDeadEarth || SecretFireBridge.hasVisitedDeadEarth();
        boolean orbitalUnlocked = SecretFireBridge.isAscensionUnlocked() || visitedDeadEarth;

        List<Integer> tabletIds = SecretFireBridge.getDiscoveredTabletIds();
        int tabletsMask = 0;
        int tabletsCount = 0;
        if (tabletIds != null) {
            for (int id : tabletIds) {
                if (id >= 1 && id <= 6 && (tabletsMask & (1 << id)) == 0) {
                    tabletsMask |= (1 << id);
                    tabletsCount++;
                }
            }
        }

        int lanternCharge = EmberLanternItem.resolveLanternState(player);
        int lanternFuelPercent = -1;
        if (player.getMainHandItem().getItem() instanceof EmberLanternItem) {
            lanternFuelPercent = Math.max(lanternFuelPercent, EmberLanternItem.getCharge(player.getMainHandItem()));
        }
        if (player.getOffhandItem().getItem() instanceof EmberLanternItem) {
            lanternFuelPercent = Math.max(lanternFuelPercent, EmberLanternItem.getCharge(player.getOffhandItem()));
        }
        boolean hasArcCutter = false;
        boolean hasPressureMaul = false;
        int relicsMask = 0;
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) {
                continue;
            }
            if (s.getItem() instanceof EmberLanternItem) {
                lanternFuelPercent = Math.max(lanternFuelPercent, EmberLanternItem.getCharge(s));
            }
            if (s.is(SecretFireItems.COMMANDER_INSIGNIA)) {
                relicsMask |= JournalTelemetry.RELIC_COMMANDER_INSIGNIA;
            } else if (s.is(SecretFireBlocks.INSCRIBED_TABLET_ITEM)) {
                relicsMask |= JournalTelemetry.RELIC_BASALT_TABLET;
            } else if (s.is(SecretFireItems.CINDER_CREST)) {
                relicsMask |= JournalTelemetry.RELIC_KOR_SEAL;
            } else if (s.is(SecretFireItems.SEAL_EMBLEM)) {
                relicsMask |= JournalTelemetry.RELIC_SEAL_EMBLEM;
            } else if (s.is(SecretFireItems.THERMIC_CUTTER)) {
                relicsMask |= JournalTelemetry.RELIC_ARC_CUTTER;
                hasArcCutter = true;
            } else if (s.is(SecretFireItems.TECTONIC_MAUL)) {
                hasPressureMaul = true;
            }
        }

        boolean isWarm = !inDeadEarth || DeadEarthEnvironmentManager.isPlayerWarm(level, player, mainHearthRekindled);
        int chillExposure = inDeadEarth ? DeadEarthEnvironmentManager.getChillExposure(player) : 0;
        BlockPos pos = player.blockPosition();
        String biomeId = level.getBiome(pos).unwrapKey()
                .map(k -> k.identifier().toString())
                .orElse("");
        String dimensionId = level.dimension().identifier().toString();
        int bx = pos.getX();
        int by = pos.getY();
        int bz = pos.getZ();
        int distanceToOrigin = Math.round((float) Math.hypot(-bx, -bz));
        int originDirectionSector = JournalTelemetry.computeDirectionSectorToOrigin(bx, bz);

        ItemStack offhand = player.getOffhandItem();
        String offhandItemId = offhand.isEmpty()
                ? ""
                : BuiltInRegistries.ITEM.getKey(offhand.getItem()).toString();
        BlockPos lastDeath = deadEarth != null
                ? DeadEarthSavedData.get(deadEarth).getPlayerLastDeath(player.getUUID()).orElse(null)
                : null;
        boolean hasLastDeath = lastDeath != null;
        int lastDeathX = hasLastDeath ? lastDeath.getX() : 0;
        int lastDeathY = hasLastDeath ? lastDeath.getY() : 0;
        int lastDeathZ = hasLastDeath ? lastDeath.getZ() : 0;
        long dayTick = Math.floorMod(level.getOverworldClockTime(), 24000L);
        boolean isNightOnSurface = inDeadEarth && by > 40 && (dayTick >= 12542L && dayTick <= 23459L);

        return new JournalTelemetry(
                player.getHealth(),
                player.getMaxHealth(),
                inDeadEarth,
                isWarm,
                chillExposure,
                tabletsCount,
                tabletsMask,
                SecretFireBridge.getRekindledAltarCount(),
                visitedDeadEarth,
                orbitalUnlocked,
                mainHearthBuilt,
                watchmanDefeated,
                watchmanKilledBeforeTruth,
                calderaOpened,
                mainHearthRekindled,
                lanternCharge,
                hasArcCutter,
                hasPressureMaul,
                relicsMask,
                biomeId,
                bx,
                by,
                bz,
                dimensionId,
                distanceToOrigin,
                originDirectionSector,
                offhandItemId,
                hasLastDeath,
                lastDeathX,
                lastDeathY,
                lastDeathZ,
                lanternFuelPercent,
                isNightOnSurface
        );
    }
}
