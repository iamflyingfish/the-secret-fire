package com.secretfire.item;

import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.sound.SecretFireSounds;
import com.secretfire.world.AncientAltarTracker;
import com.secretfire.world.DeadEarthEnvironmentManager;
import com.secretfire.world.FireObserver;
import com.secretfire.world.SignalRelayManager;
import com.secretfire.network.EmberCompassTargetPayload;
import com.secretfire.network.WhisperSubtitlePayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.world.VowAbilityManager;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Kutup İbresi (secretfire:ember_compass):
 * Bağ puanı >= 15 (veya yemin seçili) oyuncular için 3B yüzen kıvılcım oku ile
 * Antik Kent veya Hisar yönünü gösterir. Eğilip sağ tıkla hedef türünü değiştirir.
 */
public class EmberCompassItem extends Item {
    private static final int USE_COOLDOWN_TICKS = 45;
    private static final int MIN_BOND_REQUIRED = 15;
    private static final Map<UUID, CompassTarget> PLAYER_MODES = new ConcurrentHashMap<>();

    private enum CompassTarget {
        HEARTHS("⟦secretfire.compass.t001⟧"),
        ANCIENT_CITY("⟦secretfire.compass.t002⟧"),
        STRONGHOLD("⟦secretfire.compass.t003⟧");

        final String label;

        CompassTarget(String label) {
            this.label = label;
        }

        CompassTarget next() {
            return switch (this) {
                case HEARTHS -> ANCIENT_CITY;
                case ANCIENT_CITY -> STRONGHOLD;
                case STRONGHOLD -> HEARTHS;
            };
        }
    }

    private record CachedTarget(
            String dimKey,
            CompassTarget mode,
            boolean hasTarget,
            double x,
            double z,
            String label,
            int anchorX,
            int anchorZ,
            long nextRefreshTick
    ) {}

    private record ResolvedCompassTarget(
            BlockPos pos,
            String label,
            String closeMsg,
            String farPrefix,
            boolean eclipseRedirect,
            boolean disrupted
    ) {}

    private static final Map<UUID, CachedTarget> PLAYER_TARGET_CACHE = new ConcurrentHashMap<>();

    public static void clearAll() {
        PLAYER_MODES.clear();
        PLAYER_TARGET_CACHE.clear();
    }

    public static void clearPlayer(UUID uuid) {
        if (uuid != null) {
            PLAYER_MODES.remove(uuid);
            PLAYER_TARGET_CACHE.remove(uuid);
        }
    }

    public EmberCompassItem(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        return super.getName(stack).copy().withStyle(s -> s.withColor(0xE8C87A));
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.compass.t004⟧")
                .withStyle(s -> s.withColor(0xD8CCB6)));
        tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.compass.t005⟧")
                .withStyle(s -> s.withColor(0xFFE082)));
        tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.compass.t006⟧")
                .withStyle(ChatFormatting.ITALIC)
                .withStyle(s -> s.withColor(0xCBB690)));
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.SUCCESS;
        }
        ItemStack stack = player.getItemInHand(hand);

        if (player.isShiftKeyDown()) {
            CompassTarget current = PLAYER_MODES.getOrDefault(sp.getUUID(), CompassTarget.HEARTHS);
            CompassTarget next = current.next();
            PLAYER_MODES.put(sp.getUUID(), next);
            syncCompassTargetImmediate(serverLevel, sp);
            ServerPlayNetworking.send(sp, new WhisperSubtitlePayload("⟦secretfire.compass.target_prefix⟧" + next.label, 6, 34, 16, false));
            serverLevel.playSound(null, sp.getX(), sp.getY() + 1.0, sp.getZ(),
                    SecretFireSounds.COMPASS_PULSE, SoundSource.PLAYERS, 0.42f,
                    switch (next) {
                        case HEARTHS -> 0.90f;
                        case ANCIENT_CITY -> 0.98f;
                        case STRONGHOLD -> 1.06f;
                    });
            sp.getCooldowns().addCooldown(stack, 10);
            return InteractionResult.SUCCESS;
        }

        if (sp.getCooldowns().isOnCooldown(stack)) {
            return InteractionResult.FAIL;
        }

        CompassTarget mode = PLAYER_MODES.getOrDefault(sp.getUUID(), CompassTarget.HEARTHS);
        String uuid = sp.getUUID().toString();
        int bondScore = SecretFireBridge.getBondScore(uuid);
        String vow = SecretFireBridge.getCosmicVow(uuid);

        if (mode != CompassTarget.HEARTHS && bondScore < MIN_BOND_REQUIRED && (vow == null || vow.isEmpty())) {
            syncCompassTargetImmediate(serverLevel, sp);
            ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(
                    "⟦secretfire.compass.t007⟧",
                    8, 42, 18, false
            ));
            serverLevel.playSound(null, sp.getX(), sp.getY() + 1.0, sp.getZ(),
                    SecretFireSounds.COMPASS_PULSE, SoundSource.PLAYERS, 0.30f, 0.78f);
            sp.getCooldowns().addCooldown(stack, 25);
            return InteractionResult.SUCCESS;
        }

        sp.getCooldowns().addCooldown(stack, USE_COOLDOWN_TICKS);

        // In Planet 9, Polar Needle tracks the active progression objective:
        // Unread tablet ruins (<3 read) -> (0, 0) Ana Ocak -> Deep Core Caldera -> Awakened Main Hearth
        if (DeadEarthEnvironmentManager.isDeadEarth(serverLevel)) {
            ResolvedCompassTarget resolved = resolveDeadEarthTarget(serverLevel, sp, true);
            syncResolvedTarget(serverLevel, sp, mode, resolved);
            if (resolved.disrupted()) {
                serverLevel.playSound(null, sp.getX(), sp.getY() + 1.2, sp.getZ(),
                        SecretFireSounds.CRYO_CRYSTAL_SHIMMER, SoundSource.PLAYERS, 0.48f, 0.86f);
                ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(
                        "⟦secretfire.compass.t008⟧",
                        6, 54, 18, false
                ));
                return InteractionResult.SUCCESS;
            }
            BlockPos navTarget = resolved.pos();
            double dx = (navTarget.getX() + 0.5) - sp.getX();
            double dz = (navTarget.getZ() + 0.5) - sp.getZ();
            long steps = Math.round(Math.hypot(dx, dz));
            Vec3 dir = new Vec3(dx, 0.0, dz);
            dir = dir.lengthSqr() > 1.0E-4 ? dir.normalize() : new Vec3(0.0, 0.0, 1.0);
            spawnFloatingArrow(serverLevel, sp, dir);
            serverLevel.playSound(null, sp.getX(), sp.getY() + 1.2, sp.getZ(),
                    SecretFireSounds.COMPASS_PULSE, SoundSource.PLAYERS, 0.56f, SecretFireSounds.varyPitch(0.96f));
            String dirWord = compassWordTurkish(dx, dz);
            String msg = steps <= 12
                    ? resolved.closeMsg()
                    : com.secretfire.text.Tx.m("secretfire.compass.far_bearing", resolved.farPrefix(), dirWord, steps);
            ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(msg, 8, 56, 20, false));
            return InteractionResult.SUCCESS;
        }

        ResolvedCompassTarget overworldResolved = resolveOverworldTarget(serverLevel, sp, mode);
        syncResolvedTarget(serverLevel, sp, mode, overworldResolved);
        BlockPos target = overworldResolved.pos();
        String structName = overworldResolved.label();
        boolean eclipseCraterRedirect = overworldResolved.eclipseRedirect();

        if (target == null) {
            String missingMsg = switch (mode) {
                case HEARTHS -> "⟦secretfire.compass.t011⟧";
                case STRONGHOLD -> "⟦secretfire.compass.t012⟧";
                case ANCIENT_CITY -> "⟦secretfire.compass.t013⟧";
            };
            serverLevel.playSound(null, sp.getX(), sp.getY() + 1.2, sp.getZ(),
                    SecretFireSounds.COMPASS_PULSE, SoundSource.PLAYERS, 0.30f, 0.72f);
            ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(missingMsg, 8, 42, 18, false));
            return InteractionResult.SUCCESS;
        }

        double dx = (target.getX() + 0.5) - sp.getX();
        double dz = (target.getZ() + 0.5) - sp.getZ();
        long steps = Math.round(Math.hypot(dx, dz));
        Vec3 dir = new Vec3(dx, 0.0, dz);
        if (dir.lengthSqr() > 1.0E-4) {
            dir = dir.normalize();
        } else {
            dir = new Vec3(0.0, 0.0, 1.0);
        }

        spawnFloatingArrow(serverLevel, sp, dir);
        serverLevel.playSound(null, sp.getX(), sp.getY() + 1.2, sp.getZ(),
                SecretFireSounds.COMPASS_PULSE, SoundSource.PLAYERS, 0.54f, eclipseCraterRedirect ? 0.88f : 0.98f);

        // Arayici synergy: triggering Ember Compass below surface also pulses nearby ore sense
        if ("seeker".equals(vow)) {
            VowAbilityManager.triggerSeekerOrePulse(serverLevel, sp, 18);
        }

        String dirWord = compassWordTurkish(dx, dz);
        String msg = eclipseCraterRedirect
                ? com.secretfire.text.Tx.m("secretfire.compass.eclipse_bearing", structName, dirWord, steps)
                : com.secretfire.text.Tx.m("secretfire.compass.horizon_bearing", structName, dirWord, steps);
        ServerPlayNetworking.send(sp, new WhisperSubtitlePayload(msg, 8, 52, 20, false));
        return InteractionResult.SUCCESS;
    }

    private static void spawnFloatingArrow(ServerLevel level, ServerPlayer player, Vec3 dir) {
        Vec3 right = new Vec3(-dir.z, 0.0, dir.x).normalize();
        Vec3 origin = player.getEyePosition().add(dir.scale(1.6)).add(0.0, -0.25, 0.0);
        ColorParticleOption ivory = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);

        // Luminous floating shaft (14 nodes over 4.8 blocks)
        for (int i = 0; i < 14; i++) {
            double dist = i * 0.34;
            double lift = Math.sin((i / 13.0) * Math.PI) * 0.25;
            Vec3 p = origin.add(dir.scale(dist)).add(0.0, lift, 0.0);
            level.sendParticles(player, i % 3 == 0 ? ivory : gold, true, false, p.x, p.y, p.z, 1, 0.01, 0.01, 0.01, 0.0);
        }

        // Sharp arrow tip chevron at head
        Vec3 tip = origin.add(dir.scale(4.55));
        for (int w = 1; w <= 4; w++) {
            double stepBack = w * 0.24;
            double wingOut = w * 0.18;
            Vec3 leftWing = tip.subtract(dir.scale(stepBack)).subtract(right.scale(wingOut));
            Vec3 rightWing = tip.subtract(dir.scale(stepBack)).add(right.scale(wingOut));
            level.sendParticles(player, ivory, true, false, leftWing.x, leftWing.y, leftWing.z, 1, 0.0, 0.0, 0.0, 0.0);
            level.sendParticles(player, ivory, true, false, rightWing.x, rightWing.y, rightWing.z, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    /**
     * Emits a brief outer-orbit signal pulse on EmberCompassItem when inspecting the carved Signal Relay (Tablet 0).
     */
    public static void triggerRelaySignalPulse(ServerLevel level, BlockPos relayPos, ServerPlayer player) {
        if (level == null || relayPos == null || player == null) {
            return;
        }
        ItemStack compassStack = findCarriedCompass(player);
        if (!compassStack.isEmpty()) {
            player.getCooldowns().addCooldown(compassStack, 24);
        }
        double cx = relayPos.getX() + 0.5;
        double cy = relayPos.getY() + 0.95;
        double cz = relayPos.getZ() + 0.5;
        level.playSound(null, cx, cy, cz, SecretFireSounds.COSMIC_SWELL, SoundSource.PLAYERS, 0.66f, 0.94f);
        level.playSound(null, cx, cy, cz, SecretFireSounds.COMPASS_PULSE, SoundSource.PLAYERS, 0.54f, 0.96f);

        Vec3 outerOrbitDir = new Vec3(0.45, 0.62, -0.64).normalize();
        ColorParticleOption ivory = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
        for (int i = 1; i <= 14; i++) {
            double dist = i * 0.42;
            Vec3 p = new Vec3(cx, cy, cz).add(outerOrbitDir.scale(dist));
            level.sendParticles(player, i % 3 == 0 ? ivory : gold, true, false, p.x, p.y, p.z, 1, 0.02, 0.02, 0.02, 0.01);
        }
    }

    public static void syncCompassTargetIfCarried(ServerLevel serverLevel, ServerPlayer sp) {
        if (serverLevel == null || sp == null) {
            return;
        }
        if (findCarriedCompass(sp).isEmpty()) {
            PLAYER_TARGET_CACHE.remove(sp.getUUID());
            return;
        }

        CompassTarget mode = PLAYER_MODES.getOrDefault(sp.getUUID(), CompassTarget.HEARTHS);
        String dimKey = serverLevel.dimension().identifier().toString();
        long tick = serverLevel.getServer().getTickCount();
        CachedTarget cached = PLAYER_TARGET_CACHE.get(sp.getUUID());
        int moveThreshold = (!DeadEarthEnvironmentManager.isDeadEarth(serverLevel) && mode != CompassTarget.HEARTHS)
                ? 96
                : 48;

        if (cached != null
                && Objects.equals(cached.dimKey(), dimKey)
                && cached.mode() == mode
                && tick < cached.nextRefreshTick()
                && Math.abs(sp.getBlockX() - cached.anchorX()) <= moveThreshold
                && Math.abs(sp.getBlockZ() - cached.anchorZ()) <= moveThreshold) {
            return;
        }

        syncCompassTargetImmediate(serverLevel, sp);
    }

    private static void syncCompassTargetImmediate(ServerLevel serverLevel, ServerPlayer sp) {
        if (serverLevel == null || sp == null || findCarriedCompass(sp).isEmpty()) {
            return;
        }
        CompassTarget mode = PLAYER_MODES.getOrDefault(sp.getUUID(), CompassTarget.HEARTHS);
        if (DeadEarthEnvironmentManager.isDeadEarth(serverLevel)) {
            ResolvedCompassTarget resolved = resolveDeadEarthTarget(serverLevel, sp, false);
            syncResolvedTarget(serverLevel, sp, mode, resolved);
            return;
        }

        String uuid = sp.getUUID().toString();
        int bondScore = SecretFireBridge.getBondScore(uuid);
        String vow = SecretFireBridge.getCosmicVow(uuid);
        if (mode != CompassTarget.HEARTHS && bondScore < MIN_BOND_REQUIRED && (vow == null || vow.isEmpty())) {
            syncResolvedTarget(serverLevel, sp, mode,
                    new ResolvedCompassTarget(null, mode.label, "", "", false, false));
            return;
        }
        ResolvedCompassTarget resolved = resolveOverworldTarget(serverLevel, sp, mode);
        syncResolvedTarget(serverLevel, sp, mode, resolved);
    }

    private static void syncResolvedTarget(
            ServerLevel serverLevel,
            ServerPlayer sp,
            CompassTarget mode,
            ResolvedCompassTarget resolved
    ) {
        String dimKey = serverLevel.dimension().identifier().toString();
        long tick = serverLevel.getServer().getTickCount();
        long interval = (DeadEarthEnvironmentManager.isDeadEarth(serverLevel) || mode == CompassTarget.HEARTHS)
                ? 40L
                : 200L;
        boolean hasTarget = resolved.pos() != null;
        double tx = hasTarget ? resolved.pos().getX() + 0.5 : 0.0;
        double tz = hasTarget ? resolved.pos().getZ() + 0.5 : 0.0;
        String label = resolved.label() != null ? resolved.label() : "";

        CachedTarget prev = PLAYER_TARGET_CACHE.get(sp.getUUID());
        CachedTarget next = new CachedTarget(
                dimKey,
                mode,
                hasTarget,
                tx,
                tz,
                label,
                sp.getBlockX(),
                sp.getBlockZ(),
                tick + interval
        );
        PLAYER_TARGET_CACHE.put(sp.getUUID(), next);

        boolean changed = prev == null
                || !Objects.equals(prev.dimKey(), dimKey)
                || prev.hasTarget() != hasTarget
                || Math.abs(prev.x() - tx) > 0.1
                || Math.abs(prev.z() - tz) > 0.1
                || !Objects.equals(prev.label(), label);
        if (changed) {
            ServerPlayNetworking.send(sp, new EmberCompassTargetPayload(hasTarget, tx, tz, label));
        }
    }

    private static ResolvedCompassTarget resolveDeadEarthTarget(
            ServerLevel serverLevel,
            ServerPlayer sp,
            boolean checkStormDisruption
    ) {
        boolean disrupted = checkStormDisruption
                && com.secretfire.world.SurfaceMicroEventManager.isCompassDisrupted(serverLevel, sp);
        com.secretfire.world.DeadEarthSavedData saved = com.secretfire.world.DeadEarthSavedData.get(serverLevel);
        BlockPos mainHearthPos = DeadEarthEnvironmentManager.ensureMainHearthReady(serverLevel);

        java.util.List<Integer> discList = SecretFireBridge.getDiscoveredTabletIds();
        java.util.Set<Integer> discSet = discList != null ? new java.util.HashSet<>(discList) : java.util.Set.of();
        boolean watchmanDone = SecretFireBridge.isWatchmanDefeated();
        boolean calderaOpen = saved.isCalderaOpened();
        boolean mainHearthRekindled = calderaOpen || SecretFireBridge.isMainHearthRekindled();

        BlockPos navTarget = mainHearthPos;
        String label = "⟦secretfire.compass.t017⟧";
        String closeMsg = "⟦secretfire.compass.t018⟧";
        String farPrefix = "⟦secretfire.compass.t019⟧";

        if (!mainHearthRekindled && discSet.size() < 3) {
            BlockPos tabletPos = saved.findNearestUnreadTablet(sp.blockPosition(), discSet);
            if (tabletPos != null) {
                navTarget = tabletPos;
                label = "⟦secretfire.compass.t020⟧";
                closeMsg = "⟦secretfire.compass.t021⟧";
                farPrefix = "⟦secretfire.compass.t022⟧";
            } else {
                closeMsg = "⟦secretfire.compass.t023⟧";
                farPrefix = "⟦secretfire.compass.t024⟧";
            }
        } else if (!mainHearthRekindled && watchmanDone) {
            label = "⟦secretfire.compass.t017⟧";
            closeMsg = "⟦secretfire.compass.t025⟧";
            farPrefix = "⟦secretfire.compass.t026⟧";
        } else if (mainHearthRekindled) {
            label = "⟦secretfire.compass.t027⟧";
            closeMsg = "⟦secretfire.compass.t028⟧";
            farPrefix = "⟦secretfire.compass.t029⟧";
        }

        return new ResolvedCompassTarget(navTarget, label, closeMsg, farPrefix, false, disrupted);
    }

    private static ResolvedCompassTarget resolveOverworldTarget(
            ServerLevel serverLevel,
            ServerPlayer sp,
            CompassTarget mode
    ) {
        BlockPos target;
        String structName = mode.label;
        boolean eclipseCraterRedirect = false;
        if (mode == CompassTarget.HEARTHS) {
            BlockPos relayPos = SignalRelayManager.getUninspectedRelayPos();
            boolean relayUnread = false;
            if (relayPos != null) {
                try {
                    relayUnread = !SecretFireBridge.isRelayTabletDiscovered();
                } catch (UnsatisfiedLinkError ignored) {
                }
            }
            if (relayPos != null && relayUnread) {
                target = relayPos;
                structName = "⟦secretfire.compass.t030⟧";
            } else {
                SecretFireBridge.EclipseStateSnapshot eclipse =
                        SecretFireBridge.parseEclipseState(SecretFireBridge.getSilenceEclipseState());
                if (eclipse != null && eclipse.active) {
                    target = FireObserver.findNearestActiveFire(serverLevel, sp.blockPosition());
                    if (target == null) {
                        target = serverLevel.getRespawnData().pos();
                    }
                    structName = "⟦secretfire.compass.t031⟧";
                    eclipseCraterRedirect = true;
                } else {
                    target = AncientAltarTracker.findNearestUnlitHearth(serverLevel, sp.blockPosition(), sp.getUUID());
                }
            }
        } else {
            target = mode == CompassTarget.STRONGHOLD
                    ? serverLevel.findNearestMapStructure(StructureTags.EYE_OF_ENDER_LOCATED, sp.blockPosition(), 120, false)
                    : com.secretfire.world.FireObserver.findNearestAncientCity(serverLevel, sp.blockPosition(), 120);
        }
        return new ResolvedCompassTarget(target, structName, "", "", eclipseCraterRedirect, false);
    }

    private static ItemStack findCarriedCompass(ServerPlayer player) {
        if (player.getMainHandItem().is(SecretFireItems.EMBER_COMPASS)) {
            return player.getMainHandItem();
        }
        if (player.getOffhandItem().is(SecretFireItems.EMBER_COMPASS)) {
            return player.getOffhandItem();
        }
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(SecretFireItems.EMBER_COMPASS)) {
                return st;
            }
        }
        return ItemStack.EMPTY;
    }

    public static String compassWordTurkish(double dx, double dz) {
        double deg = Math.toDegrees(Math.atan2(-dx, dz));
        if (deg < 0.0) deg += 360.0;
        int idx = (int) Math.round(deg / 45.0) % 8;
        return switch (idx) {
            case 0 -> "⟦secretfire.compass.t032⟧";
            case 1 -> "⟦secretfire.compass.t033⟧";
            case 2 -> "⟦secretfire.compass.t034⟧";
            case 3 -> "⟦secretfire.compass.t035⟧";
            case 4 -> "⟦secretfire.compass.t042⟧";
            case 5 -> "⟦secretfire.compass.t036⟧";
            case 6 -> "⟦secretfire.compass.t037⟧";
            default -> "⟦secretfire.compass.t038⟧";
        };
    }

    /**
     * Formats a concise Turkish bearing + distance cue toward the (0, 0) Ana Ocak crater arena.
     */
    public static String formatMainHearthHint(double fromX, double fromZ) {
        double dx = 0.5 - fromX;
        double dz = 0.5 - fromZ;
        long dist = Math.round(Math.hypot(dx, dz));
        if (dist <= 28L) {
            return com.secretfire.text.Tx.m("secretfire.compass.t039", dist);
        }
        return com.secretfire.text.Tx.m("secretfire.compass.main_hearth_hint", compassWordTurkish(dx, dz), dist);
    }
}
