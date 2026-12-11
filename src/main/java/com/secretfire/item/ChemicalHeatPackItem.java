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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/**
 * Kimyasal Isı Paketi (secretfire:chemical_heat_pack):
 * Single-use exothermic field pouch crafted from Sulfur Chunks, Frozen Methane Shards, and Pyrite.
 * Right-clicking triggers an instant exothermic reaction that clears hypothermia and warms the player.
 */
public class ChemicalHeatPackItem extends Item {
    public ChemicalHeatPackItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) {
            return InteractionResult.FAIL;
        }
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
            DeadEarthEnvironmentManager.activateChemicalHeatPack(sp, serverLevel.getGameTime());
            com.secretfire.world.ThermalFieldManager.triggerThermalFlash(serverLevel, sp.position().add(0.0, 1.0, 0.0), 14.0f);
            var rng = serverLevel.getRandom();
            serverLevel.playSound(
                    null, sp.getX(), sp.getY() + 1.0, sp.getZ(),
                    SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS,
                    com.secretfire.sound.SecretFireSounds.varyVolume(rng, 0.70f),
                    com.secretfire.sound.SecretFireSounds.varyPitch(rng, 1.24f)
            );
            serverLevel.playSound(
                    null, sp.getX(), sp.getY() + 1.0, sp.getZ(),
                    SoundEvents.CANDLE_EXTINGUISH, SoundSource.PLAYERS,
                    com.secretfire.sound.SecretFireSounds.varyVolume(rng, 0.62f),
                    com.secretfire.sound.SecretFireSounds.varyPitch(rng, 0.90f)
            );
            serverLevel.sendParticles(
                    ParticleTypes.FLAME,
                    sp.getX(), sp.getY() + 1.0, sp.getZ(),
                    14, 0.35, 0.45, 0.35, 0.03
            );
            serverLevel.sendParticles(
                    ParticleTypes.SMOKE,
                    sp.getX(), sp.getY() + 1.1, sp.getZ(),
                    10, 0.30, 0.40, 0.30, 0.02
            );
            sp.sendOverlayMessage(Component.translatable("item.secretfire.chemical_heat_pack.used"));
            // Cooldown first: after shrinking the last pack the stack is empty and the cooldown hit air.
            sp.getCooldowns().addCooldown(stack, 25);
            if (!sp.isCreative()) {
                stack.shrink(1);
            }
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.chemical_heat_pack.desc"));
    }
}
