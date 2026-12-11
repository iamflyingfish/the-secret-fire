package com.secretfire.world;

import com.secretfire.entity.EmberKnightBossEntity;
import com.secretfire.entity.SecretFireEntities;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.SecretFireItems;
import com.secretfire.nativebridge.SecretFireBridge.ModCommand;
import com.secretfire.network.ChapterBannerPayload;
import com.secretfire.network.CommunionReplyPayload;
import com.secretfire.network.FinaleCreditsPayload;
import com.secretfire.network.OpenCommunionPayload;
import com.secretfire.network.TranceSoundPayload;
import com.secretfire.network.TranceStatePayload;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
/*? if >= 26.2 {*/
import net.minecraft.world.entity.EntityTypes;
/*?}*/
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Dumb executor that translates Rust ModCommands into Minecraft world actions.
 */
public final class CommandExecutor {
    public static final String TRIAL_ENEMY_TAG = "secretfire_trial";
    /** Tag prefix naming the player whose Yarik Muhru was consumed for this Eldur. */
    private static final String SEAL_PAID_TAG_PREFIX = "secretfire_seal_paid:";
    /**
     * Trial Eldurs spawned in this server session, by entity UUID. The trial state lives only in memory
     * (Rust), but Eldur is a persistent entity: after a restart, or when his chunk was unloaded while the
     * trial was abandoned, he came back as an orphan with no timer, no victory and a lost seal.
     */
    private static final java.util.Map<UUID, BlockPos> LIVE_TRIAL_ELDURS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Fires with a running trial, and those whose Eldur was confirmed dead. */
    private static final java.util.Set<BlockPos> OPEN_TRIALS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.Set<BlockPos> DEFEATED_TRIALS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.Queue<EmberKnightBossEntity> ORPHANS = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.Set<UUID> LAST_TRIAL_PARTICIPANTS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static volatile net.minecraft.world.phys.Vec3 lastTrialOrigin = null;

    public static void clearTrialSession() {
        LIVE_TRIAL_ELDURS.clear();
        OPEN_TRIALS.clear();
        DEFEATED_TRIALS.clear();
        ORPHANS.clear();
        LAST_TRIAL_PARTICIPANTS.clear();
        lastTrialOrigin = null;
    }

    public static boolean isOpenTrial(BlockPos firePos) {
        return firePos != null && OPEN_TRIALS.contains(firePos);
    }

    public static void forceCloseUnloadedTrial(ServerLevel level, BlockPos firePos) {
        if (firePos == null) {
            return;
        }
        if (level != null) {
            AABB arena = new AABB(firePos).inflate(64.0);
            for (Mob mob : level.getEntitiesOfClass(Mob.class, arena)) {
                if (mob.entityTags().contains(TRIAL_ENEMY_TAG)) {
                    if (mob instanceof EmberKnightBossEntity) {
                        refundSealIfPaid(level, mob, firePos);
                    }
                    LIVE_TRIAL_ELDURS.remove(mob.getUUID());
                    mob.discard();
                }
            }
        }
        LIVE_TRIAL_ELDURS.values().removeIf(c -> c.distSqr(firePos) <= 64.0 * 64.0);
        OPEN_TRIALS.remove(firePos);
        DEFEATED_TRIALS.remove(firePos);
    }

    public static void recordTrialCoopParticipants(java.util.Collection<UUID> participants, net.minecraft.world.phys.Vec3 origin) {
        if (participants != null) {
            LAST_TRIAL_PARTICIPANTS.addAll(participants);
        }
        if (origin != null) {
            lastTrialOrigin = origin;
        }
    }

    /** AFTER_DEATH hook. */
    public static void onEntityDeath(net.minecraft.world.entity.Entity entity) {
        BlockPos fire = LIVE_TRIAL_ELDURS.get(entity.getUUID());
        if (fire != null) {
            DEFEATED_TRIALS.add(fire);
        }
    }

    /**
     * The core wins the trial when it hears "0 enemies". A trial Eldur that merely vanished (an entity
     * cleaner, another mod, a not yet loaded entity section) must not count as a victory.
     */
    public static int trialEnemiesAlive(BlockPos fire, int loadedAlive) {
        if (loadedAlive > 0 || !OPEN_TRIALS.contains(fire) || DEFEATED_TRIALS.contains(fire)) {
            return loadedAlive;
        }
        return 1;
    }

    /** END_SERVER_TICK: removes orphaned trial Eldurs outside the entity load callback. */
    public static void tickOrphans(net.minecraft.server.MinecraftServer server) {
        EmberKnightBossEntity eldur;
        while ((eldur = ORPHANS.poll()) != null) {
            if (!eldur.isRemoved() && eldur.level() instanceof ServerLevel level
                    && !LIVE_TRIAL_ELDURS.containsKey(eldur.getUUID())) {
                refundSealIfPaid(level, eldur, eldur.blockPosition());
                eldur.discard();
            }
        }
    }

    /** ENTITY_LOAD hook: an orphaned trial Eldur is withdrawn and its seal refunded. */
    public static void onEntityLoad(net.minecraft.world.entity.Entity entity, ServerLevel level) {
        if (!(entity instanceof EmberKnightBossEntity eldur)
                || !eldur.entityTags().contains(TRIAL_ENEMY_TAG)
                || LIVE_TRIAL_ELDURS.containsKey(eldur.getUUID())) {
            return;
        }
        ORPHANS.add(eldur);
    }

    private static void refundSealIfPaid(ServerLevel level, net.minecraft.world.entity.Entity eldur, BlockPos at) {
        String payer = null;
        for (String tag : eldur.entityTags()) {
            if (tag.startsWith(SEAL_PAID_TAG_PREFIX)) {
                payer = tag.substring(SEAL_PAID_TAG_PREFIX.length());
                break;
            }
        }
        if (payer == null) {
            return; // no seal was consumed (creative), so nothing to give back
        }
        ItemStack seal = new ItemStack(SecretFireItems.CINDER_CREST);
        ServerPlayer owner = findPlayer(level, payer);
        if (owner == null || !owner.getInventory().add(seal)) {
            ItemEntity drop = new ItemEntity(level, at.getX() + 0.5, at.getY() + 1.2, at.getZ() + 0.5, seal);
            drop.setDefaultPickUpDelay();
            drop.setUnlimitedLifetime();
            level.addFreshEntity(drop);
        }
    }

    private static final double SOUND_RANGE_SQ = 24.0 * 24.0;

    private CommandExecutor() {}

    public static void executeAll(ServerLevel level, List<ModCommand> commands) {
        Set<String> visionStartedPlayers = new HashSet<>();
        for (ModCommand cmd : commands) {
            if (cmd != null && "StartCosmicVision".equals(cmd.type) && cmd.player_uuid != null) {
                visionStartedPlayers.add(cmd.player_uuid);
            }
        }
        for (ModCommand cmd : commands) {
            if (cmd == null || cmd.type == null) {
                continue;
            }
            switch (cmd.type) {
                case "SpawnDustTransition" -> spawnDustTransition(level, cmd);
                case "SpawnParticle" -> spawnParticle(level, cmd);
                case "FireBurst" -> fireBurst(level, cmd);
                case "PlaySound" -> playSound(level, cmd);
                case "CinematicWhisper" -> sendWhisperSubtitle(level, cmd);
                case "BeginTrance" -> beginTrance(level, cmd);
                case "OpenCommunion" -> {
                    if (!visionStartedPlayers.contains(cmd.player_uuid)) {
                        openCommunion(level, cmd);
                    }
                }
                case "CommunionReply" -> {
                    if (!visionStartedPlayers.contains(cmd.player_uuid)) {
                        sendCommunionReply(level, cmd);
                    }
                }
                case "OpenFocusTribute" -> {
                    if (!visionStartedPlayers.contains(cmd.player_uuid)) {
                        openFocusTribute(level, cmd);
                    }
                }
                case "ConsumeItem" -> consumeItem(level, cmd.entity_id);
                case "EjectItem" -> ejectItem(level, cmd);
                case "KnockbackPlayer" -> knockbackPlayer(level, cmd);
                case "SpawnTrialEnemies" -> spawnTrialEnemies(level, cmd);
                case "WithdrawTrial" -> withdrawTrial(level, cmd);
                case "BeginFinale" -> beginFinale(level, cmd);
                case "GrantGrace" -> grantGrace(level, cmd);
                case "RepelHostilesAura" -> repelHostilesAura(level, cmd);
                case "BlessItem" -> blessItem(level, cmd);
                case "CosmicGravityField" -> CosmicEffectsManager.setGravityField(level, BlockPos.containing(cmd.x, cmd.y, cmd.z), cmd.active);
                case "ClearCosmicEffects" -> CosmicEffectsManager.clearCosmicEffects(level, BlockPos.containing(cmd.x, cmd.y, cmd.z));
                case "FillLantern" -> fillLantern(level, cmd);
                case "AdjustLanternCharge" -> adjustLanternCharge(level, cmd);
                case "TruthAuraPulse" -> truthAuraPulse(level, cmd);
                case "ApplySanctuaryGrace" -> applySanctuaryGrace(level, cmd);
                case "GrantWhiteFlameGrace" -> grantWhiteFlameGrace(level, cmd);
                case "GiveCodex" -> giveCodex(level, cmd);
                case "GrantAdvancement" -> grantAdvancement(level, cmd);
                case "StartCosmicVision" -> CosmicVisionManager.startFromCommand(level, cmd);
                case "SparkShowerState" -> SparkShowerManager.onRustStateChanged(level, cmd.active);
                case "SpawnMeteorite" -> SparkShowerManager.spawnMeteoriteNearOnlinePlayer(level);
                case "SpawnItemDrop" -> spawnItemDrop(level, cmd);
                default -> {
                }
            }
        }
    }

    public static void discardWhispersAt(ServerLevel level, BlockPos firePos) {
        double cx = firePos.getX() + 0.5;
        double cz = firePos.getZ() + 0.5;

        // Sweep any legacy world TextDisplays that may still exist nearby from previous versions
        AABB box = new AABB(firePos).inflate(12.0);
        for (Display.TextDisplay td : level.getEntitiesOfClass(Display.TextDisplay.class, box)) {
            if (CosmicEffectsManager.isLegacyDisplay(td)) {
                td.remove(Entity.RemovalReason.DISCARDED);
            }
        }

        WhisperSubtitlePayload clearSub = new WhisperSubtitlePayload("", 0, 0, 0, true);
        TranceStatePayload clearTrance = new TranceStatePayload(0);
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(cx, firePos.getY() + 0.5, cz) <= SOUND_RANGE_SQ) {
                ServerPlayNetworking.send(player, clearSub);
                ServerPlayNetworking.send(player, clearTrance);
            }
        }
    }

    private static void spawnDustTransition(ServerLevel level, ModCommand cmd) {
        int baseColor = cmd.from_rgb != 0 ? cmd.from_rgb : (cmd.to_rgb != 0 ? cmd.to_rgb : 0xFFF4D8);
        // Wrath embers (#8B0000/#FF4500), golden cosmic dust (#D4AF37/#8D5524/#3E2723), and beam markers use soft custom textures only
        ColorParticleOption options = switch (baseColor) {
            case 0x8B0000, 0xD4AF37, 0x8D5524, 0xFFE082, 0xFFD54F, 0xFFB300, 0xFF8F00 ->
                    ColorParticleOption.create(SecretFireParticles.GLOW_ORB, baseColor);
            case 0xFF4500, 0xFFFDF5, 0xFFF4D8, 0xFFFFFF ->
                    ColorParticleOption.create(SecretFireParticles.STAR_SPARK, baseColor);
            default -> null;
        };
        if (options != null) {
            level.sendParticles(options, cmd.x, cmd.y, cmd.z, 0, cmd.vx, cmd.vy, cmd.vz, 1.0);
        }
    }

    private static void spawnParticle(ServerLevel level, ModCommand cmd) {
        if ("secretfire:glow_orb".equals(cmd.particle)) {
            int repeats = Math.max(1, cmd.count);
            int color = cmd.from_rgb != 0 ? cmd.from_rgb : 0xFFE082;
            ColorParticleOption orb = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, color);
            for (int i = 0; i < repeats; i++) {
                level.sendParticles(orb, cmd.x, cmd.y, cmd.z, 0, cmd.vx, cmd.vy, cmd.vz, 1.0);
            }
            return;
        }
        if ("minecraft:end_rod".equals(cmd.particle)) {
            int repeats = Math.max(1, cmd.count);
            for (int i = 0; i < repeats; i++) {
                level.sendParticles(ParticleTypes.END_ROD, cmd.x, cmd.y, cmd.z, 0, cmd.vx, cmd.vy, cmd.vz, 1.0);
            }
        }
    }

    private static void fireBurst(ServerLevel level, ModCommand cmd) {
        // Confetti bursts intentionally omitted; the 3D translucent flame core carries the visual surge cleanly
    }

    private static void playSound(ServerLevel level, ModCommand cmd) {
        if (cmd.sound == null || cmd.sound.isEmpty()) {
            return;
        }
        TranceSoundPayload payload = new TranceSoundPayload(
                cmd.sound,
                cmd.x,
                cmd.y,
                cmd.z,
                cmd.volume,
                cmd.pitch
        );
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(cmd.x, cmd.y, cmd.z) <= SOUND_RANGE_SQ) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    private static void sendWhisperSubtitle(ServerLevel level, ModCommand cmd) {
        if (cmd.display_text == null || cmd.display_text.isBlank()) {
            return;
        }
        WhisperSubtitlePayload payload = new WhisperSubtitlePayload(
                cmd.display_text.trim(),
                Math.max(1, cmd.fade_in),
                Math.max(1, cmd.stay),
                Math.max(1, cmd.fade_out),
                false
        );

        ServerPlayer target = findPlayer(level, cmd.player_uuid);
        if (target != null) {
            ServerPlayNetworking.send(target, payload);
            return;
        }

        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(cmd.x, cmd.y, cmd.z) <= SOUND_RANGE_SQ) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    private static void beginTrance(ServerLevel level, ModCommand cmd) {
        TranceStatePayload payload = new TranceStatePayload(cmd.duration_ticks);
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player != null) {
            ServerPlayNetworking.send(player, payload);
            return;
        }
        if (cmd.duration_ticks == 0) {
            for (ServerPlayer sp : level.players()) {
                ServerPlayNetworking.send(sp, payload);
            }
        }
    }

    private static void openCommunion(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null) {
            return;
        }
        FireObserver.setRemoteCommunionActive(player.getUUID(), cmd.remote);
        BlockPos pos = new BlockPos((int) Math.round(cmd.x), (int) Math.round(cmd.y), (int) Math.round(cmd.z));
        String initialText = cmd.display_text != null ? cmd.display_text.trim() : "";
        ServerPlayNetworking.send(player, new OpenCommunionPayload(pos, initialText, cmd.bond_score, cmd.remote));
    }

    private static void sendCommunionReply(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null) {
            return;
        }
        if (cmd.close_screen) {
            FireObserver.setRemoteCommunionActive(player.getUUID(), false);
        }
        String text = cmd.display_text != null ? cmd.display_text.trim() : "";
        ServerPlayNetworking.send(player, new CommunionReplyPayload(text, cmd.close_screen));
    }

    private static void openFocusTribute(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null) {
            return;
        }
        BlockPos pos = new BlockPos((int) Math.round(cmd.x), (int) Math.round(cmd.y), (int) Math.round(cmd.z));
        String promptText = cmd.display_text != null ? cmd.display_text.trim() : "";
        AscensionTransitionManager.openFocusTributePrompt(level, player, pos, promptText);
    }

    private static void knockbackPlayer(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null) {
            return;
        }
        player.push(cmd.vx, cmd.vy, cmd.vz);
        player.needsSync = true;
    }

    /**
     * Ateşin İmtihanı (the finale): Commander Eldur rises from the Secret Fire. The Rust core only
     * starts the trial once Main Hearth burns again and the player carries a Yarık Mührü; that seal is
     * consumed here and refunded if the trial is abandoned (see {@link #extinguishFireExplode}).
     */
    private static void spawnTrialEnemies(ServerLevel level, ModCommand cmd) {
        BlockPos center = new BlockPos((int) cmd.x, (int) cmd.y, (int) cmd.z);
        for (EmberKnightBossEntity existing : level.getEntitiesOfClass(EmberKnightBossEntity.class, new AABB(center).inflate(64.0))) {
            if (existing.entityTags().contains(TRIAL_ENEMY_TAG)) {
                return;
            }
        }
        ServerPlayer target = level.getNearestPlayer(cmd.x + 0.5, cmd.y + 0.5, cmd.z + 0.5, 24.0, false) instanceof ServerPlayer sp ? sp : null;
        // The seal is taken from the player who asked, not whoever happens to stand nearest.
        ServerPlayer payer = findPlayer(level, cmd.player_uuid);
        if (payer == null) {
            payer = target;
        }

        EmberKnightBossEntity eldur = SecretFireEntities.EMBER_KNIGHT_BOSS.create(level, EntitySpawnReason.EVENT);
        if (eldur == null) {
            return;
        }
        BlockPos spawnBase = findClearBossSpawn(level, center, target, true);
        double sx = spawnBase.getX() + 0.5;
        double sy = spawnBase.getY();
        double sz = spawnBase.getZ() + 0.5;
        float yaw = target != null
                ? (float) (Math.atan2(target.getZ() - sz, target.getX() - sx) * (180.0 / Math.PI)) - 90.0f
                : 0.0f;
        eldur.setPos(sx, sy, sz);
        eldur.setYRot(yaw);
        eldur.setYHeadRot(yaw);
        eldur.yBodyRot = yaw;
        eldur.addTag(TRIAL_ENEMY_TAG);
        eldur.setPersistenceRequired();
        eldur.beginSummonIntro();
        if (target != null && !target.isCreative()) {
            eldur.setTarget(target);
        }
        if (payer != null && !payer.isCreative() && consumeOneRiftSeal(payer)) {
            eldur.addTag(SEAL_PAID_TAG_PREFIX + payer.getStringUUID());
        }
        LIVE_TRIAL_ELDURS.put(eldur.getUUID(), center.immutable());
        OPEN_TRIALS.add(center.immutable());
        DEFEATED_TRIALS.remove(center);
        LAST_TRIAL_PARTICIPANTS.clear();
        lastTrialOrigin = new net.minecraft.world.phys.Vec3(sx, sy, sz);
        if (payer != null) {
            LAST_TRIAL_PARTICIPANTS.add(payer.getUUID());
        }
        level.addFreshEntity(eldur);

        level.sendParticles(ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFF8F00), sx, sy + 1.8, sz, 34, 0.85, 1.7, 0.85, 0.10);
        level.sendParticles(ParticleTypes.FLAME, sx, sy + 0.8, sz, 24, 1.0, 0.7, 1.0, 0.09);
        level.playSound(null, sx, sy + 1.0, sz, SecretFireSounds.HATCH_SEAL, SoundSource.HOSTILE, 0.82f, 0.84f);
        level.playSound(null, sx, sy + 1.0, sz, SecretFireSounds.CRUSTACEAN_STEAM, SoundSource.HOSTILE, 0.78f, 0.88f);
        level.playSound(null, cmd.x + 0.5, cmd.y + 0.5, cmd.z + 0.5,
                SecretFireSounds.DEAD_EARTH_SEISMIC, SoundSource.HOSTILE,
                SecretFireSounds.varyVolume(level.getRandom(), 0.72f),
                SecretFireSounds.varyPitch(level.getRandom(), 0.96f));

        ChapterBannerPayload finaleBanner = new ChapterBannerPayload(ChapterBannerPayload.FINALE_CHAPTER);
        for (ServerPlayer viewer : level.players()) {
            if (viewer.distanceToSqr(sx, sy, sz) <= 64.0 * 64.0) {
                ServerPlayNetworking.send(viewer, finaleBanner);
            }
        }
    }

    /** A clear 3x4x3 spot about five blocks from the hearth; optionally falls back above the fire. */
    public static BlockPos findClearBossSpawn(
            ServerLevel level,
            BlockPos center,
            ServerPlayer target,
            boolean fallbackAboveFire
    ) {
        double dirX = 1.0;
        double dirZ = 0.0;
        if (target != null) {
            double dx = target.getX() - (center.getX() + 0.5);
            double dz = target.getZ() - (center.getZ() + 0.5);
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len > 0.01) {
                dirX = dx / len;
                dirZ = dz / len;
            }
        }
        for (int dist = 5; dist >= 2; dist--) {
            int sx = center.getX() + (int) Math.round(dirX * dist);
            int sz = center.getZ() + (int) Math.round(dirZ * dist);
            int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sx, sz);
            if (Math.abs(surfaceY - center.getY()) <= 6) {
                BlockPos base = new BlockPos(sx, surfaceY, sz);
                if (hasBossClearance(level, base)) {
                    return base;
                }
            }
        }
        double[][] dirs = {
                {1, 0}, {-1, 0}, {0, 1}, {0, -1},
                {0.707, 0.707}, {-0.707, 0.707}, {0.707, -0.707}, {-0.707, -0.707}
        };
        for (int dist = 5; dist >= 2; dist--) {
            for (double[] d : dirs) {
                int sx = center.getX() + (int) Math.round(d[0] * dist);
                int sz = center.getZ() + (int) Math.round(d[1] * dist);
                int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sx, sz);
                if (Math.abs(surfaceY - center.getY()) <= 6) {
                    BlockPos base = new BlockPos(sx, surfaceY, sz);
                    if (hasBossClearance(level, base)) {
                        return base;
                    }
                }
            }
        }
        if (hasBossClearance(level, center.above())) {
            return center.above();
        }
        return fallbackAboveFire ? center.above() : null;
    }

    private static boolean hasBossClearance(ServerLevel level, BlockPos base) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 0; dy <= 3; dy++) {
                    BlockPos check = base.offset(dx, dy, dz);
                    if (!level.getBlockState(check).getCollisionShape(level, check).isEmpty()) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean consumeOneRiftSeal(ServerPlayer player) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.is(SecretFireItems.CINDER_CREST)) {
                stack.shrink(1);
                inv.setChanged();
                return true;
            }
        }
        return false;
    }

    /** The trial ended without a victory: Eldur leaves and the paid seal goes back. The fire is untouched. */
    private static void withdrawTrial(ServerLevel level, ModCommand cmd) {
        BlockPos pos = new BlockPos((int) cmd.x, (int) cmd.y, (int) cmd.z);
        AABB arena = new AABB(pos).inflate(64.0);
        for (Mob mob : level.getEntitiesOfClass(Mob.class, arena)) {
            if (mob.entityTags().contains(TRIAL_ENEMY_TAG)) {
                if (mob instanceof EmberKnightBossEntity) {
                    // Refund only a seal that was really paid, to its payer (creative used to gain one).
                    refundSealIfPaid(level, mob, pos);
                    level.sendParticles(ParticleTypes.CLOUD, mob.getX(), mob.getY() + 1.4, mob.getZ(), 30, 0.6, 1.1, 0.6, 0.04);
                }
                LIVE_TRIAL_ELDURS.remove(mob.getUUID());
                mob.discard();
            }
        }
        // An Eldur in an unloaded chunk was not found above; he becomes an orphan and is refunded on load.
        LIVE_TRIAL_ELDURS.values().removeIf(c -> c.distSqr(pos) <= 64.0 * 64.0);
        OPEN_TRIALS.remove(pos);
        DEFEATED_TRIALS.remove(pos);
        level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.8f, 0.7f);
    }

    /** Ateşin İmtihanı won: sync tyrant victory and roll closing credits for all co-op participants. */
    private static void beginFinale(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        net.minecraft.world.phys.Vec3 origin = player != null
                ? player.position()
                : (lastTrialOrigin != null ? lastTrialOrigin : new net.minecraft.world.phys.Vec3(cmd.x, cmd.y, cmd.z));
        java.util.LinkedHashSet<ServerPlayer> recipients = new java.util.LinkedHashSet<>(
                CoopProgressHandler.collectCoopRecipients(
                        level, origin, LAST_TRIAL_PARTICIPANTS, CoopProgressHandler.REWARD_SHARE_RADIUS));
        if (player != null) {
            recipients.add(player);
        }
        for (ServerPlayer recipient : recipients) {
            com.secretfire.nativebridge.SecretFireBridge.setTyrantDefeated(recipient.getUUID().toString(), true);
            SecretFireProgressManager.unlock(recipient, "eldur_awakened");
            ServerPlayNetworking.send(recipient, new FinaleCreditsPayload(FinaleCreditsPayload.DEFAULT_DELAY_TICKS));
        }
        LAST_TRIAL_PARTICIPANTS.clear();
        lastTrialOrigin = null;
    }

    private static void grantGrace(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null || cmd.duration_ticks <= 0) {
            return;
        }
        player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, cmd.duration_ticks, 0, false, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, cmd.duration_ticks, 0, false, false, false));
    }

    private static void grantWhiteFlameGrace(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null || cmd.duration_ticks <= 0) {
            return;
        }
        player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, cmd.duration_ticks, 0, false, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, cmd.duration_ticks, 1, false, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, cmd.duration_ticks, 1, false, false, true));
        level.sendParticles(
                ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFE082),
                player.getX(),
                player.getY() + 1.0,
                player.getZ(),
                18,
                0.45,
                0.55,
                0.45,
                0.03
        );
    }

    private static void repelHostilesAura(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null || !player.isAlive()) {
            return;
        }
        double radius = Math.max(1.0, cmd.radius);
        AABB box = player.getBoundingBox().inflate(radius);
        List<LivingEntity> nearby = level.getEntitiesOfClass(LivingEntity.class, box);
        for (LivingEntity entity : nearby) {
            if (entity == player || !entity.isAlive() || !(entity instanceof Enemy)) {
                continue;
            }
            if (entity.distanceToSqr(player) <= radius * radius) {
                double dx = entity.getX() - player.getX();
                double dz = entity.getZ() - player.getZ();
                double d = Math.sqrt(dx * dx + dz * dz);
                double nx = d > 0.001 ? dx / d : 1.0;
                double nz = d > 0.001 ? dz / d : 0.0;

                entity.igniteForSeconds(4.0f);
                entity.push(nx * 0.75, 0.35, nz * 0.75);
                entity.needsSync = true;
            }
        }
    }

    private static void consumeItem(ServerLevel level, int entityId) {
        Entity entity = level.getEntity(entityId);
        if (entity instanceof ItemEntity itemEntity) {
            ItemStack stack = itemEntity.getItem();
            if (stack.getCount() > 1) {
                stack.shrink(1);
                itemEntity.setItem(stack);
            } else {
                itemEntity.discard();
            }
        }
    }

    private static void ejectItem(ServerLevel level, ModCommand cmd) {
        Entity entity = level.getEntity(cmd.entity_id);
        if (entity instanceof ItemEntity itemEntity) {
            itemEntity.setDeltaMovement(cmd.vx, cmd.vy, cmd.vz);
            itemEntity.needsSync = true;
        }
    }

    private static void spawnItemDrop(ServerLevel level, ModCommand cmd) {
        if (cmd.item_id == null || cmd.item_id.isBlank()) {
            return;
        }
        int count = Math.max(1, cmd.count);
        ItemStack stack;
        if ("secretfire:star_iron_ingot".equals(cmd.item_id)) {
            stack = new ItemStack(SecretFireItems.STAR_IRON_INGOT, count);
        } else if ("secretfire:raw_star_iron".equals(cmd.item_id)) {
            stack = new ItemStack(SecretFireItems.RAW_STAR_IRON, count);
        } else {
            return;
        }
        ItemEntity drop = new ItemEntity(level, cmd.x, cmd.y, cmd.z, stack);
        drop.setDeltaMovement(cmd.vx, cmd.vy, cmd.vz);
        drop.setDefaultPickUpDelay();
        level.addFreshEntity(drop);
    }

    private static void blessItem(ServerLevel level, ModCommand cmd) {
        // Reserved for future item blessing behavior.
    }

    private static void fillLantern(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null) {
            return;
        }
        ItemStack target = EmberLanternItem.findHeldOrCarriedLantern(player, true);
        if (target.isEmpty()) {
            target = EmberLanternItem.findHeldOrCarriedLantern(player, false);
        }
        if (!target.isEmpty()) {
            EmberLanternItem.setCharge(target, cmd.charge > 0 ? cmd.charge : EmberLanternItem.MAX_CHARGE);
            player.getInventory().setChanged();
        }
    }

    private static void adjustLanternCharge(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null || cmd.delta == 0) {
            return;
        }
        ItemStack target = findAdjustableLantern(player, cmd.delta);
        if (!target.isEmpty()) {
            int next = EmberLanternItem.getCharge(target) + cmd.delta;
            EmberLanternItem.setCharge(target, next);
            player.getInventory().setChanged();
        }
    }

    private static ItemStack findAdjustableLantern(ServerPlayer player, int delta) {
        ItemStack main = player.getMainHandItem();
        if (isMatchingLantern(main, delta)) {
            return main;
        }
        ItemStack off = player.getOffhandItem();
        if (isMatchingLantern(off, delta)) {
            return off;
        }
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack candidate = inv.getItem(i);
            if (isMatchingLantern(candidate, delta)) {
                return candidate;
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean isMatchingLantern(ItemStack stack, int delta) {
        if (stack.isEmpty() || !(stack.getItem() instanceof EmberLanternItem)) {
            return false;
        }
        int charge = EmberLanternItem.getCharge(stack);
        return delta < 0 ? charge > 0 : charge < EmberLanternItem.MAX_CHARGE;
    }

    private static void truthAuraPulse(ServerLevel level, ModCommand cmd) {
        double glowRadius = Math.max(1.0, cmd.glow_radius);
        double glowRadiusSq = glowRadius * glowRadius;
        double pushRadius = Math.max(0.5, cmd.push_radius);
        double pushRadiusSq = pushRadius * pushRadius;

        AABB box = new AABB(
                cmd.x - glowRadius, cmd.y - glowRadius, cmd.z - glowRadius,
                cmd.x + glowRadius, cmd.y + glowRadius, cmd.z + glowRadius
        );
        List<LivingEntity> entities = level.getEntitiesOfClass(LivingEntity.class, box);
        for (LivingEntity entity : entities) {
            if (!entity.isAlive() || !(entity instanceof Enemy)) {
                continue;
            }
            double dSq = entity.distanceToSqr(cmd.x, cmd.y, cmd.z);
            if (dSq > glowRadiusSq) {
                continue;
            }

            entity.addEffect(new MobEffectInstance(MobEffects.GLOWING, 65, 0, false, false, true));
            entity.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 65, 0, false, false, true));
            level.sendParticles(
                    ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFE082),
                    entity.getX(),
                    entity.getY() + entity.getBbHeight() * 0.55,
                    entity.getZ(),
                    4,
                    0.22,
                    0.25,
                    0.22,
                    0.02
            );

            if (dSq <= pushRadiusSq && (entity.getMaxHealth() <= 24.0f || entity.isInvisible())) {
                double dx = entity.getX() - cmd.x;
                double dz = entity.getZ() - cmd.z;
                double dist = Math.sqrt(dx * dx + dz * dz);
                double nx = dist > 0.001 ? dx / dist : 1.0;
                double nz = dist > 0.001 ? dz / dist : 0.0;
                entity.push(nx * 0.42, 0.14, nz * 0.42);
                entity.needsSync = true;
            }
        }
    }

    private static void applySanctuaryGrace(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null || !player.isAlive() || cmd.duration_ticks <= 0) {
            return;
        }
        player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, cmd.duration_ticks, 0, false, false, true));
    }

    private static void giveCodex(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null) {
            return;
        }
        ItemStack codex = new ItemStack(SecretFireItems.EMBER_CODEX);
        if (!player.getInventory().add(codex)) {
            ItemEntity drop = new ItemEntity(level, player.getX(), player.getY() + 0.5, player.getZ(), codex);
            drop.setNoPickUpDelay();
            level.addFreshEntity(drop);
        }
        player.getInventory().setChanged();
    }

    private static void grantAdvancement(ServerLevel level, ModCommand cmd) {
        ServerPlayer player = findPlayer(level, cmd.player_uuid);
        if (player == null || cmd.advancement == null || cmd.advancement.isBlank()) {
            return;
        }
        AdvancementHolder holder = level.getServer()
                .getAdvancements()
                .get(Identifier.fromNamespaceAndPath("secretfire", cmd.advancement));
        if (holder != null) {
            player.getAdvancements().award(holder, "unlocked");
        }
    }

    private static ServerPlayer findPlayer(ServerLevel level, String playerUuid) {
        if (playerUuid == null || playerUuid.isEmpty()) {
            return null;
        }
        try {
            UUID uuid = UUID.fromString(playerUuid);
            return level.getServer().getPlayerList().getPlayer(uuid);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
