package com.secretfire.block;

import com.secretfire.SecretFireMod;
import com.secretfire.block.entity.AncientAltarBlockEntity;
import com.secretfire.entity.BossHitboxGeometry;
import com.secretfire.item.EmberCompassItem;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.item.StarIronSwordItem;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.nativebridge.SecretFireBridge.AltarRekindleOutcome;
import com.secretfire.network.AltarRekindlePayload;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import com.secretfire.world.AncientAltarTracker;
import com.secretfire.world.AscensionTransitionManager;
import com.secretfire.world.CommandExecutor;
import com.secretfire.world.DeadEarthEnvironmentManager;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Ancient Altar (Sönmüş Ocak) pedestal block.
 * Generates extinguished (LIT = false) and rekindles permanently when touched with a charged
 * Seyyar Fener (>= 40 charge) or a Yıldız Demiri Külçesi.
 */
public class AncientAltarBlock extends Block implements EntityBlock {
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    private static final int REKINDLE_LANTERN_COST = 40;

    public AncientAltarBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AncientAltarBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level,
            BlockState state,
            BlockEntityType<T> blockEntityType
    ) {
        if (blockEntityType != SecretFireBlocks.ANCIENT_ALTAR_BLOCK_ENTITY) {
            return null;
        }
        if (level.isClientSide()) {
            return (BlockEntityTicker<T>) (BlockEntityTicker<AncientAltarBlockEntity>) AncientAltarBlockEntity::clientTick;
        }
        return (BlockEntityTicker<T>) (BlockEntityTicker<AncientAltarBlockEntity>) AncientAltarBlockEntity::serverTick;
    }

    @Override
    protected InteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hitResult
    ) {
        if (state.getValue(LIT)) {
            if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
                handleLitAltarInteraction(serverLevel, pos, sp, stack);
            }
            return InteractionResult.SUCCESS;
        }
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.SUCCESS;
        }
        if (tryRekindleFromPlayer(serverLevel, pos, state, sp, stack)) {
            return InteractionResult.SUCCESS;
        }
        if (stack.is(Items.COAL) || stack.is(Items.CHARCOAL) || stack.is(Items.FLINT_AND_STEEL)) {
            return InteractionResult.PASS;
        }
        sendMissingFuelHint(serverLevel, pos, sp);
        return InteractionResult.SUCCESS;
    }

    private static void handleLitAltarInteraction(
            ServerLevel serverLevel,
            BlockPos pos,
            ServerPlayer sp,
            ItemStack heldStack
    ) {
        AncientAltarBlockEntity altarBe = serverLevel.getBlockEntity(pos) instanceof AncientAltarBlockEntity be ? be : null;
        boolean isFoundry = altarBe != null && altarBe.isFoundryHearth();
        boolean isMain = altarBe != null && altarBe.isMainHearth();
        // Sneak-right-click on a lit Planet 9 hearth binds your sanctuary respawn anchor.
        if (heldStack.isEmpty()
                && sp.isShiftKeyDown()
                && DeadEarthEnvironmentManager.isDeadEarth(serverLevel)
                && !isMain
                && tryBindRespawnAnchor(serverLevel, pos, sp)) {
            return;
        }
        if (heldStack.is(SecretFireItems.ENGINEER_JOURNAL)
                && com.secretfire.journal.EngineerJournalManager.tryAwakenAtFocus(serverLevel, pos, sp, heldStack)) {
            return;
        }
        // Sneak-right-click with a Thermonite Crystal re-summons Eldur for a repeatable trial.
        if (heldStack.is(SecretFireItems.THERMONITE_CRYSTAL)
                && sp.isShiftKeyDown()
                && com.secretfire.world.DeadEarthEnvironmentManager.isDeadEarth(serverLevel)
                && !isFoundry
                && tryTriggerEldurRematch(serverLevel, pos, sp, heldStack)) {
            return;
        }
        if (isFoundry && !heldStack.isEmpty() && tryFoundryForgeAction(serverLevel, pos, sp, heldStack)) {
            return;
        }
        if (isMain && com.secretfire.journal.EngineerJournalManager.tryRecoverAtMainHearth(serverLevel, pos, sp)) {
            return;
        }
        if (isFoundry && !heldStack.isEmpty()) {
            return;
        }
        BlockPos firePos = serverLevel.getBlockState(pos.above()).is(Blocks.SOUL_FIRE) ? pos.above() : pos;
        com.secretfire.world.FireObserver.handleRightClickSecretFire(serverLevel, sp, firePos);
    }

    /**
     * Rematch loop: after the trial has been cleared once, a Thermonite Crystal dropped on a lit
     * Planet 9 hearth re-summons Commander Eldur so the fight stays replayable for modpacks and servers.
     * Returns {@code false} only when the trial is not yet unlocked (the crystal is then left untouched).
     */
    private static boolean tryTriggerEldurRematch(
            ServerLevel level,
            BlockPos pos,
            ServerPlayer player,
            ItemStack crystalStack
    ) {
        if (!SecretFireBridge.isTyrantDefeated(player.getUUID().toString())) {
            return false;
        }
        var box = new net.minecraft.world.phys.AABB(pos).inflate(64.0);
        for (var boss : level.getEntitiesOfClass(com.secretfire.entity.EmberKnightBossEntity.class, box)) {
            if (boss.isAlive() && !(boss instanceof com.secretfire.entity.FirstWatchmanEntity)) {
                player.sendOverlayMessage(Component.translatable("hint.secretfire.eldur_already_active"));
                return true;
            }
        }
        BlockPos spawnBase = CommandExecutor.findClearBossSpawn(level, pos, player, false);
        if (spawnBase == null) {
            player.sendOverlayMessage(Component.translatable("hint.secretfire.eldur_no_space"));
            return true;
        }
        if (!player.isCreative()) {
            crystalStack.shrink(1);
        }
        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 1.0;
        double cz = pos.getZ() + 0.5;
        double sx = spawnBase.getX() + 0.5;
        double sy = spawnBase.getY();
        double sz = spawnBase.getZ() + 0.5;
        var summoned = com.secretfire.entity.SecretFireEntities.EMBER_KNIGHT_BOSS.create(
                level, net.minecraft.world.entity.EntitySpawnReason.EVENT);
        if (summoned == null) {
            if (!player.isCreative()) {
                crystalStack.grow(1);
            }
            return true;
        }
        float yaw = (float) (Math.atan2(player.getZ() - sz, player.getX() - sx) * (180.0 / Math.PI)) - 90.0f;
        summoned.setPos(sx, sy, sz);
        summoned.setYRot(yaw);
        summoned.setYHeadRot(yaw);
        summoned.yBodyRot = yaw;
        summoned.setPersistenceRequired();
        summoned.enableOverchargedTier();
        summoned.beginSummonIntro();
        if (!player.isCreative()) {
            summoned.setTarget(player);
        }
        level.addFreshEntity(summoned);
        level.playSound(null, cx, cy, cz, SecretFireSounds.SANCTUARY_PULSE, SoundSource.BLOCKS, 0.86f, 0.78f);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME, sx, sy + 1.0, sz, 56, 2.4, 1.6, 2.4, 0.09);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.LAVA, sx, sy + 0.8, sz, 18, 1.8, 1.0, 1.8, 0.04);
        ServerPlayNetworking.send(player, new com.secretfire.network.BossShockwavePayload(
                sx, sy + 0.4, sz, 0.85f, com.secretfire.network.BossShockwavePayload.KIND_SLAM));
        var whisper = new com.secretfire.network.WhisperSubtitlePayload(
                com.secretfire.text.Tx.m("subtitle.secretfire.boss.eldur_rematch"), 10, 80, 24, false);
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(cx, cy, cz) <= 48.0 * 48.0) {
                ServerPlayNetworking.send(sp, whisper);
            }
        }
        return true;
    }

    /** Binds this lit hearth as the player's sole Planet 9 respawn point (survives closing the game). */    public static boolean tryBindRespawnAnchor(ServerLevel level, BlockPos pos, ServerPlayer player) {
        if (level == null || pos == null || player == null) {
            return false;
        }
        BlockPos imm = pos.immutable();
        com.secretfire.world.DeadEarthSavedData data = com.secretfire.world.DeadEarthSavedData.get(level);
        if (imm.equals(data.getPlayerRespawnAnchor(player.getUUID()).orElse(null))) {
            // Second sneak-click releases the anchor so players can move it.
            data.clearPlayerRespawnAnchor(player.getUUID());
            player.sendOverlayMessage(Component.translatable("block.secretfire.ancient_altar.anchor_cleared"));
            level.playSound(null, imm.getX() + 0.5, imm.getY() + 0.8, imm.getZ() + 0.5,
                    SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.5f, 0.9f);
            return true;
        }
        data.setPlayerRespawnAnchor(player.getUUID(), imm);
        double fx = imm.getX() + 0.5;
        double fy = imm.getY() + 1.05;
        double fz = imm.getZ() + 0.5;
        level.sendParticles(ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFC46A),
                fx, fy, fz, 14, 0.34, 0.22, 0.34, 0.02);
        level.playSound(null, fx, fy, fz, SecretFireSounds.SANCTUARY_PULSE, SoundSource.BLOCKS, 0.62f, 1.08f);
        level.playSound(null, fx, fy, fz, SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, SoundSource.BLOCKS, 0.55f, 1.12f);
        player.sendOverlayMessage(Component.translatable("block.secretfire.ancient_altar.anchor_bound"));
        return true;
    }

    private static boolean tryFoundryForgeAction(
            ServerLevel level,
            BlockPos pos,
            ServerPlayer player,
            ItemStack stack
    ) {
        double fx = pos.getX() + 0.5;
        double fy = pos.getY() + 1.05;
        double fz = pos.getZ() + 0.5;

        if (stack.is(SecretFireItems.RAW_STAR_IRON)) {
            if (!player.isCreative()) {
                stack.shrink(1);
            }
            ItemStack forged = new ItemStack(SecretFireItems.STAR_IRON_INGOT, 2);
            if (!player.getInventory().add(forged)) {
                popResource(level, pos.above(), forged);
            }
            player.getInventory().setChanged();

            var rng = level.getRandom();
            level.playSound(null, fx, fy, fz, SecretFireSounds.THERMIC_SLICE, SoundSource.BLOCKS,
                    SecretFireSounds.varyVolume(rng, 0.56f), SecretFireSounds.varyPitch(rng, 0.92f));
            level.playSound(null, fx, fy, fz, SecretFireSounds.INDUCTION_HUM, SoundSource.BLOCKS,
                    SecretFireSounds.varyVolume(rng, 0.44f), SecretFireSounds.varyPitch(rng, 0.88f));
            for (int i = 0; i < 8; i++) {
                level.sendParticles(
                        ColorParticleOption.create(
                                (i & 1) == 0 ? SecretFireParticles.STAR_SPARK : SecretFireParticles.GLOW_ORB,
                                (i & 1) == 0 ? 0xFFFDF5 : 0xFFB300
                        ),
                        BossHitboxGeometry.snapVoxel16(fx + (rng.nextDouble() - 0.5) * 0.45),
                        BossHitboxGeometry.snapVoxel16(fy + rng.nextDouble() * 0.35),
                        BossHitboxGeometry.snapVoxel16(fz + (rng.nextDouble() - 0.5) * 0.45),
                        1, 0.03, 0.06, 0.03, 0.03
                );
            }
            player.sendSystemMessage(
                    com.secretfire.text.Tx.c("⟦secretfire.world.t015⟧"),
                    true
            );
            return true;
        }

        if (stack.getItem() instanceof StarIronSwordItem && !StarIronSwordItem.hasFoundryTemper(stack)) {
            StarIronSwordItem.setFoundryTemper(stack, true);
            if (stack.isDamageableItem() && stack.getDamageValue() > 0) {
                int repair = Math.max(1, stack.getMaxDamage() / 4);
                stack.setDamageValue(Math.max(0, stack.getDamageValue() - repair));
            }
            var rng = level.getRandom();
            level.playSound(null, fx, fy, fz, SecretFireSounds.COSMIC_SWELL, SoundSource.BLOCKS,
                    SecretFireSounds.varyVolume(rng, 0.58f), SecretFireSounds.varyPitch(rng, 0.94f));
            level.playSound(null, fx, fy, fz, SecretFireSounds.THERMIC_SLICE, SoundSource.BLOCKS,
                    SecretFireSounds.varyVolume(rng, 0.62f), SecretFireSounds.varyPitch(rng, 0.86f));
            for (int i = 0; i < 12; i++) {
                level.sendParticles(
                        ColorParticleOption.create(SecretFireParticles.STAR_SPARK, (i % 3 == 0) ? 0xFFFDF5 : 0xFFB300),
                        BossHitboxGeometry.snapVoxel16(fx + (rng.nextDouble() - 0.5) * 0.55),
                        BossHitboxGeometry.snapVoxel16(fy + 0.1 + rng.nextDouble() * 0.5),
                        BossHitboxGeometry.snapVoxel16(fz + (rng.nextDouble() - 0.5) * 0.55),
                        1, 0.04, 0.08, 0.04, 0.04
                );
            }
            ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                    "⟦secretfire.world.t016⟧",
                    10, 74, 22, false
            ));
            return true;
        }
        return false;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hitResult
    ) {
        if (state.getValue(LIT)) {
            if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
                handleLitAltarInteraction(serverLevel, pos, sp, ItemStack.EMPTY);
            }
            return InteractionResult.SUCCESS;
        }
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
            if (level.getBlockEntity(pos) instanceof AncientAltarBlockEntity mainBe && mainBe.isMainHearth()) {
                if (com.secretfire.journal.EngineerJournalManager.tryRecoverAtMainHearth(serverLevel, pos, sp)) {
                    return InteractionResult.SUCCESS;
                }
                tryRekindleMainHearth(serverLevel, pos, state, mainBe, sp, sp.getOffhandItem());
                return InteractionResult.SUCCESS;
            }
            sendMissingFuelHint(serverLevel, pos, sp);
        }
        return InteractionResult.SUCCESS;
    }

    public static boolean tryRekindleFromPlayer(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            ServerPlayer player,
            ItemStack stack
    ) {
        if (level == null || pos == null || state == null || !state.hasProperty(LIT) || state.getValue(LIT)) {
            return false;
        }
        if (level.getBlockEntity(pos) instanceof AncientAltarBlockEntity checkMain && checkMain.isMainHearth()) {
            if (stack.is(SecretFireItems.THERMONITE_CRYSTAL)) {
                return tryTriggerEldurThermoniteAwakening(level, pos, player, stack);
            }
            return tryRekindleMainHearth(level, pos, state, checkMain, player, stack);
        }

        boolean usedLantern = stack.getItem() instanceof EmberLanternItem
                && EmberLanternItem.getCharge(stack) >= REKINDLE_LANTERN_COST;
        boolean usedIngot = stack.is(SecretFireItems.STAR_IRON_INGOT);
        if (!usedLantern && !usedIngot) {
            return false;
        }

        if (!player.isCreative()) {
            if (usedLantern) {
                EmberLanternItem.setCharge(stack, EmberLanternItem.getCharge(stack) - REKINDLE_LANTERN_COST);
            } else {
                stack.shrink(1);
            }
        }

        String dimKey = level.dimension().identifier().toString();
        if (level.getBlockEntity(pos) instanceof AncientAltarBlockEntity deadBe
                && (deadBe.isObservatoryBeacon() || deadBe.isFoundryHearth() || DeadEarthEnvironmentManager.isDeadEarth(level))) {
            boolean isFoundry = deadBe.isFoundryHearth();
            boolean isUndergroundOutpost = !isFoundry && !deadBe.isObservatoryBeacon() && pos.getY() < 64;
            if (!deadBe.isObservatoryBeacon() && !isFoundry && !isUndergroundOutpost) {
                deadBe.setObservatoryBeacon(true);
            }
            level.setBlockAndUpdate(pos, state.setValue(LIT, true));
            if ((isFoundry || isUndergroundOutpost) && level.getBlockState(pos.above()).isAir()) {
                level.setBlockAndUpdate(pos.above(), Blocks.SOUL_FIRE.defaultBlockState());
            }
            deadBe.markRekindled(0);
            if (DeadEarthEnvironmentManager.isDeadEarth(level)) {
                com.secretfire.world.DeadEarthSavedData.get(level).incrementSurfaceHearthsCount();
                com.secretfire.world.SecretFireProgressManager.unlock(player, "surface_hearths");
            }
            try {
                SecretFireBridge.onStructureHearthLit(
                        isFoundry ? "foundry" : "observatory",
                        dimKey, pos.getX(), pos.getY(), pos.getZ(), player.getUUID().toString()
                );
            } catch (UnsatisfiedLinkError ignored) {
            }
            double fx = pos.getX() + 0.5;
            double fy = pos.getY() + 0.9;
            double fz = pos.getZ() + 0.5;
            level.playSound(null, fx, fy, fz, SecretFireSounds.SANCTUARY_PULSE, SoundSource.BLOCKS, 0.64f, 0.92f);
            level.playSound(null, fx, fy, fz, SecretFireSounds.COSMIC_SWELL, SoundSource.BLOCKS, 0.56f, 0.90f);
            String msg = isFoundry
                    ? "⟦secretfire.world.t017⟧"
                    : (isUndergroundOutpost
                            ? "⟦secretfire.world.t018⟧"
                            : "⟦secretfire.world.t019⟧");
            ServerPlayNetworking.send(player, new WhisperSubtitlePayload(msg, 10, 72, 20, false));

            String centerHint = EmberCompassItem.formatMainHearthHint(fx, fz);
            player.sendSystemMessage(
                    com.secretfire.text.Tx.c(centerHint)
                            .withStyle(s -> s.withColor(0xFFE082)),
                    false
            );

            double hLen = Math.hypot(0.5 - fx, 0.5 - fz);
            if (hLen > 8.0) {
                double dirX = (0.5 - fx) / hLen;
                double dirZ = (0.5 - fz) / hLen;
                ColorParticleOption guideOrb = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
                for (int step = 1; step <= 6; step++) {
                    double d = step * 0.48;
                    level.sendParticles(
                            player, guideOrb, true, false,
                            fx + dirX * d, fy + 0.55 + step * 0.08, fz + dirZ * d,
                            1, 0.02, 0.02, 0.02, 0.005
                    );
                }
            }
            SecretFireMod.saveMemoryNow();
            return true;
        }

        AltarRekindleOutcome outcome = SecretFireBridge.parseAltarRekindle(
                SecretFireBridge.onAltarRekindled(
                        dimKey, pos.getX(), pos.getY(), pos.getZ(), player.getUUID().toString(), level.getGameTime()
                )
        );

        level.setBlockAndUpdate(pos, state.setValue(LIT, true));
        AncientAltarTracker.registerAltar(level.dimension(), pos, true);
        if (level.getBlockEntity(pos) instanceof AncientAltarBlockEntity altarBe) {
            altarBe.markRekindled(outcome != null ? outcome.record_id : 0);
            if (!DeadEarthEnvironmentManager.isDeadEarth(level)) {
                altarBe.setAscensionColumn(true);
            }
        }

        if (outcome != null && outcome.commands != null && !outcome.commands.isEmpty()) {
            CommandExecutor.executeAll(level, outcome.commands);
        } else {
            level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5,
                    SecretFireSounds.SANCTUARY_PULSE, SoundSource.BLOCKS, 0.62f, 0.92f);
            level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5,
                    SecretFireSounds.EMBER_WHISPER, SoundSource.BLOCKS, 0.58f, 0.94f);
        }

        if (outcome != null && outcome.newly_rekindled) {
            AltarRekindlePayload payload = new AltarRekindlePayload(
                    pos,
                    outcome.record_id,
                    outcome.keeper_title != null ? outcome.keeper_title : "",
                    outcome.subtitle != null ? outcome.subtitle : ""
            );
            for (ServerPlayer viewer : level.players()) {
                if (viewer.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0 * 64.0) {
                    ServerPlayNetworking.send(viewer, payload);
                }
            }
            SecretFireMod.saveMemoryNow();
        }
        return true;
    }

    private static boolean hasLastEmberInStack(ItemStack stack, boolean watchmanDefeated) {
        if (stack.isEmpty()) {
            return false;
        }
        return EmberLanternItem.hasLastEmber(stack)
                || (watchmanDefeated
                && stack.getItem() instanceof EmberLanternItem
                && EmberLanternItem.getCharge(stack) > 0);
    }

    private static boolean carriesLastEmber(ServerPlayer player, ItemStack primaryStack) {
        boolean watchmanDefeated = SecretFireBridge.isWatchmanDefeated();
        if (hasLastEmberInStack(primaryStack, watchmanDefeated)
                || hasLastEmberInStack(player.getMainHandItem(), watchmanDefeated)
                || hasLastEmberInStack(player.getOffhandItem(), watchmanDefeated)) {
            return true;
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (hasLastEmberInStack(inv.getItem(i), watchmanDefeated)) {
                return true;
            }
        }
        return false;
    }

    private static boolean tryTriggerEldurThermoniteAwakening(
            ServerLevel level,
            BlockPos altarPos,
            ServerPlayer player,
            ItemStack crystalStack
    ) {
        var box = new net.minecraft.world.phys.AABB(altarPos).inflate(48.0);
        var existingWatchmen = level.getEntitiesOfClass(com.secretfire.entity.FirstWatchmanEntity.class, box);
        com.secretfire.entity.FirstWatchmanEntity targetWatchman = null;
        for (var w : existingWatchmen) {
            if (w.isAlive() && !w.isPetrifiedMonument()) {
                targetWatchman = w;
                break;
            }
        }
        if (targetWatchman == null) {
            var spawned = com.secretfire.entity.SecretFireEntities.FIRST_WATCHMAN.create(
                    level, net.minecraft.world.entity.EntitySpawnReason.EVENT);
            if (spawned != null) {
                spawned.setPos(altarPos.getX() + 0.5, altarPos.getY() + 0.5, altarPos.getZ() - 4.0);
                level.addFreshEntity(spawned);
                targetWatchman = spawned;
            }
        }
        if (targetWatchman == null) {
            return false;
        }
        if (!player.isCreative()) {
            crystalStack.shrink(1);
        }
        double cx = altarPos.getX() + 0.5;
        double cy = altarPos.getY() + 1.2;
        double cz = altarPos.getZ() + 0.5;
        level.playSound(null, cx, cy, cz, SecretFireSounds.SANCTUARY_PULSE, SoundSource.BLOCKS, 0.78f, 0.84f);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME, cx, cy, cz, 48, 2.2, 1.5, 2.2, 0.08);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, cx, cy + 1.0, cz, 28, 1.8, 2.0, 1.8, 0.05);
        ServerPlayNetworking.send(player, new com.secretfire.network.BossShockwavePayload(
                cx, cy, cz, 0.75f, com.secretfire.network.BossShockwavePayload.KIND_SLAM));
        if (targetWatchman.isDormantVigil()) {
            targetWatchman.beginWatchmanAwakening(level, player, true);
        }
        return true;
    }

    private static boolean tryRekindleMainHearth(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            AncientAltarBlockEntity mainHearthBe,
            ServerPlayer player,
            ItemStack stack
    ) {
        if (!carriesLastEmber(player, stack)) {
            level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5,
                    SecretFireSounds.COSMIC_SWELL, SoundSource.BLOCKS, 0.42f, 0.72f);
            ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                    "⟦secretfire.world.t020⟧",
                    10, 62, 20, false
            ));
            return true;
        }

        com.secretfire.world.DeadEarthSavedData deadEarthSaved = com.secretfire.world.DeadEarthSavedData.get(level);
        if (!deadEarthSaved.isCalderaOpened()) {
            double hx = pos.getX() + 0.5;
            double hy = pos.getY() + 0.9;
            double hz = pos.getZ() + 0.5;
            com.secretfire.worldgen.DeepCoreCalderaBuilder.openCalderaAndShaft(level, pos);
            level.playSound(null, hx, hy, hz, SecretFireSounds.DEAD_EARTH_SEISMIC, SoundSource.BLOCKS, 0.88f, 0.82f);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME, hx, hy + 0.2, hz, 16, 0.6, 0.3, 0.6, 0.04);
            for (ServerPlayer viewer : level.players()) {
                if (viewer.distanceToSqr(hx, hy, hz) <= 64.0 * 64.0) {
                    ServerPlayNetworking.send(viewer, new com.secretfire.network.BossShockwavePayload(
                            hx, hy, hz, 0.72f, com.secretfire.network.BossShockwavePayload.KIND_PHASE_SHIFT
                    ));
                    ServerPlayNetworking.send(viewer, new WhisperSubtitlePayload(
                            "⟦secretfire.world.t021⟧",
                            10, 96, 24, false
                    ));
                }
            }
        }
        completeMainHearthVictoryAwakening(level, pos, state, mainHearthBe, player);
        return true;
    }

    public static void completeMainHearthVictoryAwakening(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            AncientAltarBlockEntity mainHearthBe,
            ServerPlayer initiator
    ) {
        if (level == null || pos == null) {
            return;
        }
        BlockState resolvedState = state != null ? state : level.getBlockState(pos);
        if (!resolvedState.is(SecretFireBlocks.ANCIENT_ALTAR)) {
            resolvedState = SecretFireBlocks.ANCIENT_ALTAR.defaultBlockState();
        }
        level.setBlockAndUpdate(pos, resolvedState.setValue(LIT, true));
        if (level.getBlockState(pos.above()).isAir()) {
            level.setBlockAndUpdate(pos.above(), Blocks.SOUL_FIRE.defaultBlockState());
        }
        if (mainHearthBe != null) {
            mainHearthBe.setMainHearth(true, true);
        } else if (level.getBlockEntity(pos) instanceof AncientAltarBlockEntity be) {
            be.setMainHearth(true, true);
        }

        SecretFireBridge.setMainHearthRekindled(true);
        SecretFireMod.saveMemoryNow();
        AscensionTransitionManager.broadcastMainHearthRekindled(level.getServer());

        // Permanently upgrade nearby players' Seyyar Fener & Yıldız Demiri Kılıcı
        if (initiator != null) {
            upgradePlayerEquipmentToEternalEmber(initiator);
        }
        for (ServerPlayer nearby : level.players()) {
            if (nearby != initiator && nearby.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 128.0 * 128.0) {
                upgradePlayerEquipmentToEternalEmber(nearby);
            }
        }

        // Skyward voxel-snapped flare pillar burst
        ColorParticleOption ivory = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption amber = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
        for (int h = 1; h <= 20; h++) {
            double sy = BossHitboxGeometry.snapVoxel16(pos.getY() + 0.8 + h * 0.9);
            level.sendParticles(ivory, pos.getX() + 0.5, sy, pos.getZ() + 0.5, 4, 0.25, 0.25, 0.25, 0.04);
            level.sendParticles(amber, pos.getX() + 0.5, sy, pos.getZ() + 0.5, 3, 0.30, 0.25, 0.30, 0.02);
        }

        level.playSound(null, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5,
                SecretFireSounds.COSMIC_SWELL, SoundSource.BLOCKS, 0.72f, 0.92f);
        level.playSound(null, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
                SecretFireSounds.SANCTUARY_PULSE, SoundSource.BLOCKS, 0.78f, 0.88f);

        for (ServerPlayer viewer : level.players()) {
            if (viewer.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 140.0 * 140.0) {
                boolean delayedHonor = SecretFireBridge.isWatchmanKilledBeforeTruth()
                        && !SecretFireBridge.isWatchmanUnlockedViaTethers();
                String endingSubtitle = delayedHonor
                        ? "⟦secretfire.world.t022⟧"
                        : "⟦secretfire.world.t023⟧";
                ServerPlayNetworking.send(viewer, new com.secretfire.network.ChapterBannerPayload(4));
                ServerPlayNetworking.send(viewer, new WhisperSubtitlePayload(
                        endingSubtitle,
                        12, 110, 28, false
                ));
            }
        }
    }

    private static void upgradePlayerEquipmentToEternalEmber(ServerPlayer player) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.getItem() instanceof EmberLanternItem) {
                EmberLanternItem.setLastEmber(st, false);
                EmberLanternItem.setEternalEmber(st, true);
            } else if (st.getItem() instanceof StarIronSwordItem) {
                StarIronSwordItem.setEternalEmber(st, true);
            } else if (st.is(SecretFireItems.ENGINEER_JOURNAL)) {
                var jd = com.secretfire.journal.EngineerJournalManager.getData(st);
                com.secretfire.journal.EngineerJournalManager.setData(st, new com.secretfire.journal.EngineerJournalData(
                        com.secretfire.journal.EngineerJournalData.STAGE_LIBERATED,
                        Math.max(jd.memoryClarity(), 80),
                        jd.totalConversations(),
                        jd.entries(),
                        jd.topicCounts(),
                        jd.triggeredRelics(),
                        jd.sketchedPoints(),
                        jd.lastTopic(),
                        jd.followUpCount()
                ));
            }
        }
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof EmberLanternItem) {
            EmberLanternItem.setLastEmber(off, false);
            EmberLanternItem.setEternalEmber(off, true);
        } else if (off.getItem() instanceof StarIronSwordItem) {
            StarIronSwordItem.setEternalEmber(off, true);
        } else if (off.is(SecretFireItems.ENGINEER_JOURNAL)) {
            var jd = com.secretfire.journal.EngineerJournalManager.getData(off);
            com.secretfire.journal.EngineerJournalManager.setData(off, new com.secretfire.journal.EngineerJournalData(
                    com.secretfire.journal.EngineerJournalData.STAGE_LIBERATED,
                    Math.max(jd.memoryClarity(), 80),
                    jd.totalConversations(),
                    jd.entries(),
                    jd.topicCounts(),
                    jd.triggeredRelics(),
                    jd.sketchedPoints(),
                    jd.lastTopic(),
                    jd.followUpCount()
            ));
        }
        inv.setChanged();
    }

    private static void sendMissingFuelHint(ServerLevel level, BlockPos pos, ServerPlayer player) {
        if (level.getBlockEntity(pos) instanceof AncientAltarBlockEntity altarBe && altarBe.isMainHearth()) {
            level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5,
                    SecretFireSounds.COSMIC_SWELL, SoundSource.BLOCKS, 0.36f, 0.72f);
            ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                    "⟦secretfire.world.t020⟧",
                    10, 62, 20, false
            ));
            return;
        }
        level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5,
                SecretFireSounds.EMBER_WHISPER, SoundSource.BLOCKS, 0.32f, 0.84f);
        ServerPlayNetworking.send(player, new WhisperSubtitlePayload(
                "⟦secretfire.world.t024⟧",
                10, 62, 20, false
        ));
    }
}
