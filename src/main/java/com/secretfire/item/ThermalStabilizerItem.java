package com.secretfire.item;

import com.secretfire.world.DeadEarthEnvironmentManager;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

import java.util.function.Consumer;

/**
 * Jeotermal Isı Kapsülü (secretfire:thermal_stabilizer):
 * Portable field heating unit crafted from volcanic pyrite, thermonite crystal, and pyroclastic glands.
 * Toggle ON/OFF with right-click to maintain body warmth across Planet 9's -225°C wastes.
 */
public class ThermalStabilizerItem extends Item {
    public ThermalStabilizerItem(Properties properties) {
        super(properties);
    }

    public static boolean isActive(ItemStack stack) {
        return !stack.isEmpty()
                && stack.getItem() instanceof ThermalStabilizerItem
                && Boolean.TRUE.equals(stack.get(SecretFireItems.THERMAL_ACTIVE))
                && stack.getDamageValue() < stack.getMaxDamage();
    }

    public static void setActive(ItemStack stack, boolean active) {
        if (!stack.isEmpty() && stack.getItem() instanceof ThermalStabilizerItem) {
            stack.set(SecretFireItems.THERMAL_ACTIVE, active);
        }
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) {
            return InteractionResult.FAIL;
        }
        ItemStack otherHand = player.getItemInHand(
                hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND
        );
        if (stack.getDamageValue() > 0 && otherHand.is(SecretFireItems.METHANE_SHARD)) {
            if (!level.isClientSide()) {
                if (!player.isCreative()) {
                    otherHand.shrink(1);
                }
                stack.setDamageValue(Math.max(0, stack.getDamageValue() - 16));
                level.playSound(null, player.getX(), player.getY() + 0.8, player.getZ(),
                        SoundEvents.FLINTANDSTEEL_USE, SoundSource.PLAYERS, 0.8f, 1.32f);
                if (level instanceof ServerLevel sl) {
                    sl.sendParticles(ParticleTypes.SNOWFLAKE,
                            player.getX(), player.getY() + 1.0, player.getZ(), 8, 0.25, 0.25, 0.25, 0.03);
                    sl.sendParticles(ParticleTypes.SMALL_FLAME,
                            player.getX(), player.getY() + 1.0, player.getZ(), 6, 0.2, 0.2, 0.2, 0.02);
                }
                player.getCooldowns().addCooldown(stack, 8);
            }
            return InteractionResult.SUCCESS;
        }
        if (stack.getDamageValue() >= stack.getMaxDamage()) {
            if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                sp.sendOverlayMessage(Component.translatable("item.secretfire.thermal_stabilizer.depleted"));
                level.playSound(null, sp.getX(), sp.getY() + 0.8, sp.getZ(),
                        SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.42f, 0.70f);
                if (level instanceof ServerLevel sl) {
                    sl.sendParticles(ParticleTypes.SMOKE, sp.getX(), sp.getY() + 1.0, sp.getZ(), 5, 0.2, 0.2, 0.2, 0.02);
                }
                sp.getCooldowns().addCooldown(stack, 10);
            }
            return InteractionResult.FAIL;
        }

        boolean next = !isActive(stack);
        if (!level.isClientSide()) {
            setActive(stack, next);
            level.playSound(null, player.getX(), player.getY() + 0.8, player.getZ(),
                    next ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.FIRE_EXTINGUISH,
                    SoundSource.PLAYERS, 0.75f, next ? 1.15f : 0.85f);
            if (level instanceof ServerLevel sl) {
                sl.sendParticles(next ? ParticleTypes.FLAME : ParticleTypes.SMOKE,
                        player.getX(), player.getY() + 1.0, player.getZ(), 10, 0.35, 0.35, 0.35, 0.03);
            }
            if (player instanceof ServerPlayer sp) {
                sp.sendOverlayMessage(Component.translatable(next
                        ? "item.secretfire.thermal_stabilizer.enabled"
                        : "item.secretfire.thermal_stabilizer.disabled"));
            }
            player.getCooldowns().addCooldown(stack, 8);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity entity, EquipmentSlot slot) {
        if (!(entity instanceof ServerPlayer player) || !player.isAlive() || player.isCreative() || player.isSpectator()) {
            return;
        }
        if (!isActive(stack)) {
            return;
        }
        if (DeadEarthEnvironmentManager.isDeadEarth(level) && level.getGameTime() % 100L == 0L) {
            int nextDmg = stack.getDamageValue() + 1;
            if (nextDmg >= stack.getMaxDamage()) {
                stack.setDamageValue(stack.getMaxDamage());
                setActive(stack, false);
                level.playSound(null, player.getX(), player.getY() + 0.8, player.getZ(),
                        SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.7f, 0.8f);
            } else {
                stack.setDamageValue(nextDmg);
            }
        }
        if (DeadEarthEnvironmentManager.isDeadEarth(level) && level.getGameTime() % 20L == 0L) {
            float ratio = 1.0f - (stack.getDamageValue() / (float) Math.max(1, stack.getMaxDamage()));
            if (ratio <= 0.25f) {
                level.sendParticles(ParticleTypes.SMOKE, player.getX(), player.getY() + 0.9, player.getZ(),
                        3, 0.25, 0.25, 0.25, 0.02);
                if (level.getGameTime() % 60L == 0L) {
                    level.playSound(null, player.getX(), player.getY() + 0.8, player.getZ(),
                            SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.35f, 0.62f + ratio * 0.8f);
                }
            } else {
                level.sendParticles(ParticleTypes.SMALL_FLAME, player.getX(), player.getY() + 0.9, player.getZ(),
                        2, 0.25, 0.25, 0.25, 0.01);
            }
        }
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return isActive(stack) || stack.getDamageValue() > 0;
    }

    @Override
    public int getBarColor(ItemStack stack) {
        float ratio = 1.0f - (stack.getDamageValue() / (float) Math.max(1, stack.getMaxDamage()));
        return ratio <= 0.25f ? 0xD9381E : 0xFF9E32;
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return isActive(stack) || super.isFoil(stack);
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        boolean on = isActive(stack);
        int remaining = Math.max(0, stack.getMaxDamage() - stack.getDamageValue());
        tooltipAdder.accept(Component.translatable(on
                ? "tooltip.secretfire.thermal_stabilizer.active"
                : "tooltip.secretfire.thermal_stabilizer.inactive"));
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.thermal_stabilizer.charge", remaining, stack.getMaxDamage()));
    }

    public int getLightEmission(Player player, ItemStack stack) {
        return isActive(stack) ? 8 : 2;
    }

    public Vector3f getLightColor(Player player, ItemStack stack) {
        return isActive(stack)
                ? new Vector3f(1.0f, 0.60f, 0.22f)
                : new Vector3f(0.65f, 0.42f, 0.25f);
    }
}
