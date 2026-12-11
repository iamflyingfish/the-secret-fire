package com.secretfire.item;

import com.secretfire.entity.PressureCrystalProjectile;
import com.secretfire.sound.SecretFireSounds;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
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
 * Acil Basınç Kristali (secretfire:pressure_crystal):
 * Collected from pressurized caldera chambers beneath Ana Ocak.
 * Right-click throws a high-velocity pressure bolt that shatters crystal pockets and repels hostile creatures.
 */
public class PressureCrystalItem extends Item {
    public PressureCrystalItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) {
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            serverLevel.playSound(
                    null,
                    player.getX(), player.getY() + 1.0, player.getZ(),
                    SecretFireSounds.CRYO_CRYSTAL_SHIMMER,
                    SoundSource.PLAYERS,
                    SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.78f),
                    SecretFireSounds.varyPitch(serverLevel.getRandom(), 1.06f)
            );
            PressureCrystalProjectile bolt = new PressureCrystalProjectile(serverLevel, player, stack);
            bolt.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0f, 2.25f, 0.7f);
            serverLevel.addFreshEntity(bolt);

            player.getCooldowns().addCooldown(stack, 14);
            if (!player.isCreative()) {
                stack.shrink(1);
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.pressure_crystal.desc")
                .withStyle(s -> s.withColor(0xFF9BE2FF)));
    }
}
