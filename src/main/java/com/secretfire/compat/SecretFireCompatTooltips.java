package com.secretfire.compat;

import com.secretfire.SecretFireMod;
import com.secretfire.block.AncientAltarBlock;
import com.secretfire.block.FieldHeaterBlock;
import com.secretfire.block.InscribedTabletBlock;
import com.secretfire.block.entity.AncientAltarBlockEntity;
import com.secretfire.entity.IronSulfideCrustaceanEntity;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.function.Consumer;

/**
 * Shared server-data writers and client tooltip formatters for optional Jade and WTHIT overlays.
 */
public final class SecretFireCompatTooltips {
    public static final Identifier HUD_ENTITY_DATA_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat_entity_info");
    public static final Identifier HUD_ALTAR_DATA_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat_altar_info");
    public static final Identifier HUD_HEATER_DATA_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat_heater_info");
    public static final Identifier HUD_TABLET_DATA_ID =
            Identifier.fromNamespaceAndPath(SecretFireMod.MOD_ID, "compat_tablet_info");

    private static final String KEY_ARMOR_PCT = "SfArmorPct";
    private static final String KEY_VULNERABLE = "SfVuln";
    private static final String KEY_ALTAR_RADIUS = "SfWarmRadius";
    private static final String KEY_ALTAR_LIT = "SfAltarLit";
    private static final String KEY_TABLET_READ = "SfTabletRead";
    private static final String KEY_CREATURE_STATE = "SfCreatureState";

    private SecretFireCompatTooltips() {
    }

    public static void writeEntityData(CompoundTag tag, Entity entity) {
        if (entity instanceof IronSulfideCrustaceanEntity crustacean) {
            tag.putInt(KEY_ARMOR_PCT, crustacean.getArmorPlateIntegrityPct());
            tag.putBoolean(KEY_VULNERABLE, crustacean.isVulnerableState());
            return;
        }
        String state = resolveCreatureState(entity);
        if (state != null) {
            tag.putString(KEY_CREATURE_STATE, state);
        }
    }

    /**
     * Lightweight state key for each Planet 9 creature so the overlay reads in a single glance.
     * Uses only synced getters, so it is safe to call from the server data provider.
     */
    private static String resolveCreatureState(Entity entity) {
        if (entity instanceof com.secretfire.entity.EmberTickEntity tick) {
            return tick.isEngorged()
                    ? "compat.secretfire.hud.tick_engorged"
                    : (tick.isAwake() ? "compat.secretfire.hud.tick_awake" : "compat.secretfire.hud.tick_dormant");
        }
        if (entity instanceof com.secretfire.entity.BasaltBackEntity basalt) {
            return basalt.isBackCracked()
                    ? "compat.secretfire.hud.basalt_cracked"
                    : "compat.secretfire.hud.basalt_intact";
        }
        if (entity instanceof com.secretfire.entity.SeismicHunterEntity hunter) {
            return switch (hunter.getBehaviorState()) {
                case com.secretfire.entity.SeismicHunterEntity.STATE_LISTEN -> "compat.secretfire.hud.hunter_listening";
                case com.secretfire.entity.SeismicHunterEntity.STATE_STALK,
                     com.secretfire.entity.SeismicHunterEntity.STATE_POUNCE_WINDUP,
                     com.secretfire.entity.SeismicHunterEntity.STATE_POUNCE_STRIKE -> "compat.secretfire.hud.hunter_locked";
                default -> "compat.secretfire.hud.hunter_prowling";
            };
        }
        if (entity instanceof com.secretfire.entity.EmberKnightBossEntity boss
                && !(entity instanceof com.secretfire.entity.FirstWatchmanEntity)) {
            return boss.getPostureShards() <= 2
                    ? "compat.secretfire.hud.boss_posture_breaking"
                    : "compat.secretfire.hud.boss_posture_steady";
        }
        return null;
    }

    public static void appendEntityTooltip(
            Entity entity,
            CompoundTag serverData,
            Consumer<Component> addLine
    ) {
        if (entity instanceof IronSulfideCrustaceanEntity crustacean) {
            int armorPct = serverData != null && serverData.contains(KEY_ARMOR_PCT)
                    ? serverData.getIntOr(KEY_ARMOR_PCT, crustacean.getArmorPlateIntegrityPct())
                    : crustacean.getArmorPlateIntegrityPct();
            boolean vuln = serverData != null && serverData.contains(KEY_VULNERABLE)
                    ? serverData.getBooleanOr(KEY_VULNERABLE, crustacean.isVulnerableState())
                    : crustacean.isVulnerableState();
            addLine.accept(Component.translatable("compat.secretfire.hud.armor_plates", armorPct)
                    .withStyle(armorPct > 0 ? ChatFormatting.AQUA : ChatFormatting.GOLD));
            addLine.accept(Component.translatable(
                    vuln ? "compat.secretfire.hud.vulnerable" : "compat.secretfire.hud.shell_locked"
            ).withStyle(vuln ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
            return;
        }
        String state = serverData != null && serverData.contains(KEY_CREATURE_STATE)
                ? serverData.getStringOr(KEY_CREATURE_STATE, "")
                : resolveCreatureState(entity);
        if (state != null && !state.isEmpty()) {
            addLine.accept(Component.translatable(state).withStyle(ChatFormatting.AQUA));
        }
    }

    public static void writeAltarData(CompoundTag tag, BlockEntity be) {
        if (!(be instanceof AncientAltarBlockEntity altar)) {
            return;
        }
        BlockState state = altar.getBlockState();
        boolean lit = state.hasProperty(AncientAltarBlock.LIT) && state.getValue(AncientAltarBlock.LIT);
        tag.putBoolean(KEY_ALTAR_LIT, lit);
        tag.putInt(KEY_ALTAR_RADIUS, resolveAltarRadius(altar));
    }

    public static void appendAltarTooltip(
            BlockState state,
            BlockEntity be,
            CompoundTag serverData,
            Consumer<Component> addLine
    ) {
        boolean lit = serverData != null && serverData.contains(KEY_ALTAR_LIT)
                ? serverData.getBooleanOr(KEY_ALTAR_LIT, false)
                : (state.hasProperty(AncientAltarBlock.LIT) && state.getValue(AncientAltarBlock.LIT));
        if (!lit) {
            addLine.accept(Component.translatable("compat.secretfire.hud.altar_extinguished")
                    .withStyle(ChatFormatting.GRAY));
            return;
        }
        int radius = serverData != null && serverData.contains(KEY_ALTAR_RADIUS)
                ? serverData.getIntOr(KEY_ALTAR_RADIUS, DeadEarthEnvironmentManager.OUTPOST_HEARTH_WARM_RADIUS)
                : (be instanceof AncientAltarBlockEntity altar ? resolveAltarRadius(altar) : DeadEarthEnvironmentManager.OUTPOST_HEARTH_WARM_RADIUS);
        addLine.accept(Component.translatable("compat.secretfire.hud.warmth_permanent", radius)
                .withStyle(ChatFormatting.GOLD));
    }

    public static void appendFieldHeaterTooltip(
            BlockState state,
            Consumer<Component> addLine
    ) {
        boolean lit = state.hasProperty(FieldHeaterBlock.LIT) && state.getValue(FieldHeaterBlock.LIT);
        boolean insulated = state.hasProperty(FieldHeaterBlock.INSULATED) && state.getValue(FieldHeaterBlock.INSULATED);
        int fuel = state.hasProperty(FieldHeaterBlock.FUEL) ? state.getValue(FieldHeaterBlock.FUEL) : 0;
        if (lit && fuel > 0) {
            int totalSeconds = fuel * (FieldHeaterBlock.getBurnTicks(state) / 20);
            int mins = totalSeconds / 60;
            int secs = totalSeconds % 60;
            // Translated units: the hard-coded Turkish "dk/sn" also showed in English clients.
            Component durationStr = mins > 0
                    ? Component.translatable("compat.secretfire.hud.duration_min_sec", mins, String.format("%02d", secs))
                    : Component.translatable("compat.secretfire.hud.duration_sec", secs);
            int radius = insulated ? FieldHeaterBlock.INSULATED_WARM_RADIUS : FieldHeaterBlock.WARM_RADIUS;
            addLine.accept(Component.translatable("compat.secretfire.hud.warmth_radius", radius)
                    .withStyle(ChatFormatting.GOLD));
            addLine.accept(Component.translatable("compat.secretfire.hud.remaining_fuel", durationStr, fuel, 4)
                    .withStyle(ChatFormatting.AQUA));
        } else {
            addLine.accept(Component.translatable("compat.secretfire.hud.heater_empty")
                    .withStyle(ChatFormatting.GRAY));
        }
        if (insulated) {
            addLine.accept(Component.translatable("compat.secretfire.hud.heater_insulated")
                    .withStyle(ChatFormatting.GREEN));
        }
    }

    public static void writeTabletData(CompoundTag tag, BlockState state) {        int tabletId = state.hasProperty(InscribedTabletBlock.TABLET_ID)
                ? state.getValue(InscribedTabletBlock.TABLET_ID)
                : 1;
        tag.putBoolean(KEY_TABLET_READ, isTabletDiscoveredSafe(tabletId));
    }

    public static void appendTabletTooltip(
            BlockState state,
            CompoundTag serverData,
            Consumer<Component> addLine
    ) {
        int tabletId = state.hasProperty(InscribedTabletBlock.TABLET_ID)
                ? state.getValue(InscribedTabletBlock.TABLET_ID)
                : 1;
        boolean read = serverData != null && serverData.contains(KEY_TABLET_READ)
                ? serverData.getBooleanOr(KEY_TABLET_READ, false)
                : isTabletDiscoveredSafe(tabletId);
        addLine.accept(Component.translatable(
                read ? "compat.secretfire.hud.tablet_read" : "compat.secretfire.hud.tablet_unread",
                tabletId
        ).withStyle(read ? ChatFormatting.GREEN : ChatFormatting.GOLD));
    }

    private static int resolveAltarRadius(AncientAltarBlockEntity altar) {
        if (altar.isMainHearth()) {
            return (int) DeadEarthEnvironmentManager.MAIN_HEARTH_SAFE_RADIUS;
        }
        if (altar.isFoundryHearth()) {
            return DeadEarthEnvironmentManager.FOUNDRY_WARM_RADIUS;
        }
        Level level = altar.getLevel();
        if (level != null && DeadEarthEnvironmentManager.isDeadEarth(level)) {
            return DeadEarthEnvironmentManager.OUTPOST_HEARTH_WARM_RADIUS;
        }
        return DeadEarthEnvironmentManager.PORTABLE_HEARTH_RADIUS;
    }

    private static boolean isTabletDiscoveredSafe(int tabletId) {
        try {
            if (tabletId == 0) {
                return SecretFireBridge.isRelayTabletDiscovered();
            }
            List<Integer> discovered = SecretFireBridge.getDiscoveredTabletIds();
            return discovered != null && discovered.contains(tabletId);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
