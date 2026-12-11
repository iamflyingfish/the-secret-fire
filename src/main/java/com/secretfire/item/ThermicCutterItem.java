package com.secretfire.item;

import com.secretfire.block.SecretFireBlocks;
import com.secretfire.entity.IronSulfideCrustaceanEntity;
import com.secretfire.network.BossShockwavePayload;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Termik Plazma Kesici (secretfire:thermic_cutter):
 * Superheated edge engineered to cleave mineral armor and shatter the Iron-Sulfide Crustacean's
 * locked defensive shell. Never breaks below 1 durability, but loses armor-shattering edge
 * until repaired at an Anvil (such as in the Caldera prep anteroom).
 */
public class ThermicCutterItem extends Item {
    private static final Map<UUID, Long> LAST_DEPLETED_WARN_TICK = new ConcurrentHashMap<>();

    public static void clearPlayer(UUID uuid) {
        if (uuid != null) LAST_DEPLETED_WARN_TICK.remove(uuid);
    }

    public static void clearAll() {
        LAST_DEPLETED_WARN_TICK.clear();
    }

    public ThermicCutterItem(Properties properties) {
        super(properties);
    }

    public static boolean isEdgeDepleted(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.isDamageableItem()
                && stack.getDamageValue() >= Math.max(0, stack.getMaxDamage() - 1);
    }

    public static void warnEdgeDepleted(LivingEntity user) {
        if (!(user instanceof ServerPlayer sp)) {
            return;
        }
        long now = sp.level().getGameTime();
        Long prev = LAST_DEPLETED_WARN_TICK.get(sp.getUUID());
        if (prev != null && now - prev < 50L) {
            return;
        }
        LAST_DEPLETED_WARN_TICK.put(sp.getUUID(), now);
        sp.sendOverlayMessage(com.secretfire.text.Tx.c(
                "⟦secretfire.world.t049⟧")
                .withStyle(s -> s.withColor(0xFFFFAE42)));
    }

    @Override
    public float getDestroySpeed(ItemStack stack, BlockState state) {
        if (state.is(SecretFireBlocks.FROZEN_METHANE)
                || state.is(SecretFireBlocks.SULFUR_DEPOSIT)
                || state.is(SecretFireBlocks.COSMIC_ICE)
                || state.is(SecretFireBlocks.THERMONITE_ORE)
                || state.is(SecretFireBlocks.HEAVY_CORE_ORE)
                || state.is(SecretFireBlocks.FROZEN_BASALT_REGOLITH)
                || state.is(SecretFireBlocks.FROST_CRUST)
                || state.is(SecretFireBlocks.PYRITE_ORE)) {
            return 12.0f;
        }
        return super.getDestroySpeed(stack, state);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) {
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            boolean depleted = isEdgeDepleted(stack);
            Vec3 eye = player.getEyePosition();
            Vec3 look = player.getLookAngle();
            Vec3 center = eye.add(look.scale(3.0));
            for (int k = 0; k < (depleted ? 4 : 10); k++) {
                double t = k / (depleted ? 3.0 : 9.0);
                double arcX = eye.x + look.x * (1.2 + t * 4.2) + (serverLevel.getRandom().nextDouble() - 0.5) * 1.4;
                double arcY = eye.y + look.y * (1.2 + t * 4.2) + (t - 0.5) * 0.8;
                double arcZ = eye.z + look.z * (1.2 + t * 4.2) + (serverLevel.getRandom().nextDouble() - 0.5) * 1.4;
                serverLevel.sendParticles(depleted ? ParticleTypes.SMOKE : ParticleTypes.FLAME, arcX, arcY, arcZ, 2, 0.08, 0.08, 0.08, 0.03);
            }

            AABB cleaveBox = new AABB(center.x - 3.8, center.y - 3.8, center.z - 3.8,
                    center.x + 3.8, center.y + 4.4, center.z + 3.8);
            Entity bestPart = null;
            for (Entity e : serverLevel.getEntities(player, cleaveBox)) {
                if (!e.isAlive() || e == player) {
                    continue;
                }
                if (e instanceof IronSulfideCrustaceanEntity) {
                    bestPart = e;
                    break;
                }
            }
            if (bestPart != null) {
                serverLevel.playSound(null, bestPart.getX(), bestPart.getY() + 0.6, bestPart.getZ(),
                        depleted ? SoundEvents.GRINDSTONE_USE : SecretFireSounds.THERMIC_SLICE, SoundSource.PLAYERS,
                        SecretFireSounds.varyVolume(serverLevel.getRandom(), depleted ? 0.62f : 0.82f),
                        SecretFireSounds.varyPitch(serverLevel.getRandom(), depleted ? 0.78f : 0.92f));
                if (!depleted) {
                    serverLevel.playSound(null, bestPart.getX(), bestPart.getY() + 0.6, bestPart.getZ(),
                            SoundEvents.ANVIL_PLACE, SoundSource.PLAYERS,
                            SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.26f),
                            SecretFireSounds.varyPitch(serverLevel.getRandom(), 1.42f));
                    serverLevel.sendParticles(ParticleTypes.CRIT, bestPart.getX(), bestPart.getY() + 0.6, bestPart.getZ(),
                            10, 0.24, 0.24, 0.24, 0.08);
                    if (player instanceof ServerPlayer sp) {
                        ServerPlayNetworking.send(sp, new BossShockwavePayload(
                                bestPart.getX(), bestPart.getY() + 0.6, bestPart.getZ(), 0.22f, BossShockwavePayload.KIND_WHIP
                        ));
                    }
                }
            } else {
                serverLevel.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                        depleted ? SoundEvents.GRINDSTONE_USE : SecretFireSounds.THERMIC_SLICE, SoundSource.PLAYERS,
                        SecretFireSounds.varyVolume(serverLevel.getRandom(), depleted ? 0.52f : 0.58f),
                        SecretFireSounds.varyPitch(serverLevel.getRandom(), depleted ? 0.74f : 1.12f));
            }
            if (bestPart instanceof IronSulfideCrustaceanEntity crustacean) {
                if (!depleted) {
                    crustacean.shatterDefenseLock(serverLevel);
                }
                crustacean.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), depleted ? 3.5f : 10.0f);
            }

            if (depleted) {
                warnEdgeDepleted(player);
            }

            player.getCooldowns().addCooldown(stack, 14);
            if (!player.isCreative() && stack.isDamageableItem()) {
                int maxSafeDamage = Math.max(0, stack.getMaxDamage() - 1);
                if (stack.getDamageValue() < maxSafeDamage) {
                    stack.setDamageValue(Math.min(maxSafeDamage, stack.getDamageValue() + 1));
                }
            }
        }
        return InteractionResult.SUCCESS;
    }

    /**
     * hurtEnemy runs right after the main hit, while the target is still in its i-frames, so a smaller bonus
     * hit was silently ignored. Clears the window for the bonus only, then restores it. Guarded against re-entry.
     */
    private static final ThreadLocal<Boolean> IN_BONUS_HIT = ThreadLocal.withInitial(() -> false);

    private static void bonusHit(ServerLevel level, LivingEntity target, net.minecraft.world.damagesource.DamageSource source, float amount) {
        if (IN_BONUS_HIT.get()) {
            return;
        }
        IN_BONUS_HIT.set(true);
        /*? if >= 26.3 {*/
        int previous = target.getInvulnerableTime();
        try {
            target.setInvulnerableTime(0);
            target.hurtServer(level, source, amount);
        } finally {
            target.setInvulnerableTime(Math.max(target.getInvulnerableTime(), previous));
            IN_BONUS_HIT.set(false);
        }
        /*?} else {*/
        /*int previous = target.invulnerableTime;
        try {
            target.invulnerableTime = 0;
            target.hurtServer(level, source, amount);
        } finally {
            target.invulnerableTime = Math.max(target.invulnerableTime, previous);
            IN_BONUS_HIT.set(false);
        }*/
        /*?}*/
    }

    @Override
    public void hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        super.hurtEnemy(stack, target, attacker);
        if (!(attacker.level() instanceof ServerLevel level) || target == null) {
            return;
        }
        if (isEdgeDepleted(stack)) {
            warnEdgeDepleted(attacker);
            level.playSound(null, target.getX(), target.getY() + 0.6, target.getZ(),
                    SoundEvents.GRINDSTONE_USE, SoundSource.PLAYERS, 0.55f, 0.78f);
            return;
        }
        level.playSound(null, target.getX(), target.getY() + 0.6, target.getZ(),
                SecretFireSounds.THERMIC_SLICE, SoundSource.PLAYERS,
                SecretFireSounds.varyVolume(level.getRandom(), 0.68f),
                SecretFireSounds.varyPitch(level.getRandom(), 1.00f));
        level.sendParticles(ParticleTypes.FLAME, target.getX(), target.getY() + 0.7, target.getZ(), 10, 0.3, 0.3, 0.3, 0.04);

        if (target instanceof IronSulfideCrustaceanEntity crustacean) {
            crustacean.shatterDefenseLock(level);
            bonusHit(level, crustacean, level.damageSources().magic(), 7.0f);
            level.sendParticles(ParticleTypes.LAVA, target.getX(), target.getY() + 0.6, target.getZ(), 8, 0.28, 0.25, 0.28, 0.05);
        } else if (target.getArmorValue() >= 8) {
            bonusHit(level, target, level.damageSources().magic(), 4.0f);
        }
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.thermic_cutter.desc"));
    }

    public int getLightEmission(Player player, ItemStack stack) {
        return 9;
    }

    public Vector3f getLightColor(Player player, ItemStack stack) {
        return new Vector3f(1.0f, 0.52f, 0.16f);
    }
}
