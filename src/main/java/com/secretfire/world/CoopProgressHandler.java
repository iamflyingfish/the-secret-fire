package com.secretfire.world;

import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.particle.SecretFireParticles;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Coordinates Co-op / SMP multiplayer scaling, shared progression, fair individual boss loot,
 * and peaceful Watchman monument protection across all Secret Fire boss encounters.
 */
public final class CoopProgressHandler {
    public static final double BOSS_SCALE_RADIUS = 48.0;
    public static final double REWARD_SHARE_RADIUS = 64.0;
    public static final double PEACEFUL_GUARD_RADIUS = 28.0;
    public static final double HEALTH_BONUS_PER_EXTRA_PLAYER = 0.45;
    public static final long PEACEFUL_ACCIDENT_WINDOW_TICKS = 60L;

    private static final Identifier COOP_BOSS_HP_MODIFIER_ID =
            Identifier.fromNamespaceAndPath("secretfire", "coop_boss_health_scale");

    private CoopProgressHandler() {
    }

    /**
     * Counts alive non-spectator players within {@code radius} blocks (minimum 1).
     */
    public static int countNearbyFighters(ServerLevel level, Vec3 origin, double radius) {
        if (level == null || origin == null) {
            return 1;
        }
        double rSq = radius * radius;
        int count = 0;
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator()) {
                continue;
            }
            if (sp.position().distanceToSqr(origin) <= rSq) {
                count++;
            }
        }
        return Math.max(1, count);
    }

    /**
     * Dynamically scales a boss's max health by +45% per additional player within 48 blocks,
     * keeping remaining health proportional and avoiding duplicate attribute modifier stacking.
     */
    public static int applyDynamicBossScaling(LivingEntity boss, ServerLevel level, Vec3 origin) {
        if (boss == null || level == null) {
            return 1;
        }
        Vec3 center = origin != null ? origin : boss.position();
        int fighters = countNearbyFighters(level, center, BOSS_SCALE_RADIUS);
        int extra = Math.max(0, fighters - 1);

        AttributeInstance maxHpAttr = boss.getAttribute(Attributes.MAX_HEALTH);
        if (maxHpAttr == null) {
            return fighters;
        }

        float prevMax = Math.max(1.0f, boss.getMaxHealth());
        float hpRatio = Mth.clamp(boss.getHealth() / prevMax, 0.0f, 1.0f);

        maxHpAttr.removeModifier(COOP_BOSS_HP_MODIFIER_ID);
        if (extra > 0) {
            maxHpAttr.addPermanentModifier(new AttributeModifier(
                    COOP_BOSS_HP_MODIFIER_ID,
                    HEALTH_BONUS_PER_EXTRA_PLAYER * extra,
                    AttributeModifier.Operation.ADD_MULTIPLIED_BASE
            ));
        }

        float newMax = Math.max(1.0f, boss.getMaxHealth());
        if (hpRatio >= 0.99f) {
            boss.setHealth(newMax);
        } else {
            boss.setHealth(Mth.clamp(newMax * hpRatio, 1.0f, newMax));
        }
        return fighters;
    }

    /**
     * Returns armor plate threshold scaled by +45% per additional nearby player.
     */
    public static float getScaledArmorPlateThreshold(ServerLevel level, Vec3 origin) {
        int fighters = countNearbyFighters(level, origin, BOSS_SCALE_RADIUS);
        return 20.0f * (1.0f + (float) HEALTH_BONUS_PER_EXTRA_PLAYER * Math.max(0, fighters - 1));
    }

    /**
     * Records an attacking or shielding player into a boss encounter's participant set.
     */
    public static void recordParticipant(Set<UUID> participants, DamageSource source) {
        if (participants == null || source == null) {
            return;
        }
        if (source.getEntity() instanceof ServerPlayer sp && !sp.isSpectator()) {
            participants.add(sp.getUUID());
        }
    }

    public static void recordNearbyParticipants(Set<UUID> participants, ServerLevel level, Vec3 origin, double radius) {
        if (participants == null || level == null || origin == null) {
            return;
        }
        double rSq = radius * radius;
        for (ServerPlayer sp : level.players()) {
            if (sp.isAlive() && !sp.isSpectator() && sp.position().distanceToSqr(origin) <= rSq) {
                participants.add(sp.getUUID());
            }
        }
    }

    /**
     * Resolves all co-op recipients for milestones and personal drops (within 64 blocks or tracked participants).
     */
    public static List<ServerPlayer> collectCoopRecipients(
            ServerLevel level,
            Vec3 origin,
            Collection<UUID> participants,
            double radius
    ) {
        if (level == null || origin == null) {
            return List.of();
        }
        double rSq = radius * radius;
        double wideSq = (radius * 2.0) * (radius * 2.0);
        Set<UUID> chosen = new LinkedHashSet<>();
        List<ServerPlayer> list = new ArrayList<>();

        for (ServerPlayer sp : level.players()) {
            if (sp.isSpectator()) {
                continue;
            }
            double dSq = sp.position().distanceToSqr(origin);
            boolean isParticipant = participants != null && participants.contains(sp.getUUID());
            if (dSq <= rSq || (isParticipant && dSq <= wideSq)) {
                if (chosen.add(sp.getUUID())) {
                    list.add(sp);
                }
            }
        }
        return list;
    }

    /**
     * Unlocks a progression milestone, advancement, quest node, and Engineer's Field Journal note
     * simultaneously for every co-op player in range or who participated in the fight.
     */
    public static void unlockMilestoneForCoop(
            ServerLevel level,
            Vec3 origin,
            Collection<UUID> participants,
            String milestoneKey
    ) {
        if (level == null || milestoneKey == null || milestoneKey.isBlank()) {
            return;
        }
        List<ServerPlayer> recipients = collectCoopRecipients(level, origin, participants, REWARD_SHARE_RADIUS);
        for (ServerPlayer sp : recipients) {
            SecretFireProgressManager.unlock(sp, milestoneKey);
        }
    }

    /**
     * Grants a copy of a critical progression item (Seal Emblem, Geothermal Core, etc.) to every
     * participating player when in co-op, or spawns a single normal drop in solo play.
     */
    public static void distributeCriticalDrop(
            ServerLevel level,
            Vec3 origin,
            Collection<UUID> participants,
            ItemStack template
    ) {
        if (level == null || origin == null || template == null || template.isEmpty()) {
            return;
        }
        List<ServerPlayer> recipients = collectCoopRecipients(level, origin, participants, REWARD_SHARE_RADIUS);
        if (recipients.size() <= 1) {
            ItemEntity drop = new ItemEntity(level, origin.x, origin.y + 0.4, origin.z, template.copy());
            drop.setDefaultPickUpDelay();
            drop.setGlowingTag(true);
            level.addFreshEntity(drop);
            return;
        }

        for (ServerPlayer sp : recipients) {
            ItemStack share = template.copy();
            if (!sp.getInventory().add(share)) {
                ItemEntity personalDrop = new ItemEntity(level, sp.getX(), sp.getY() + 0.45, sp.getZ(), share);
                personalDrop.setPickUpDelay(0);
                personalDrop.setGlowingTag(true);
                personalDrop.setThrower(sp);
                level.addFreshEntity(personalDrop);
            } else {
                sp.getInventory().setChanged();
            }
            level.playSound(null, sp.getX(), sp.getY() + 0.8, sp.getZ(),
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.48f, 1.12f);
            level.sendParticles(
                    ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFD166),
                    sp.getX(), sp.getY() + 1.0, sp.getZ(), 8, 0.35, 0.35, 0.35, 0.03
            );
        }
    }

    /**
     * Checks whether at least one nearby non-spectator player has read 3+ Basalt Tablets
     * and is actively holding Ak Siper (White Ward) to preserve the peaceful Watchman monument path.
     */
    public static boolean hasNearbyTruthAndWhiteWard(ServerLevel level, Vec3 origin, double radius) {
        if (level == null || origin == null) {
            return false;
        }
        int tabletCount = 0;
        try {
            var ids = SecretFireBridge.getDiscoveredTabletIds();
            tabletCount = ids != null ? ids.size() : 0;
        } catch (UnsatisfiedLinkError ignored) {
        }
        if (tabletCount < 3) {
            return false;
        }
        double rSq = radius * radius;
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator()) {
                continue;
            }
            if (sp.position().distanceToSqr(origin) <= rSq && EmberShieldManager.isShieldActive(sp)) {
                return true;
            }
        }
        return false;
    }
}
