package com.secretfire.item;

import com.secretfire.sound.SecretFireSounds;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

import java.util.function.Consumer;

/**
 * Yarık Mührü (secretfire:cinder_crest): the key to Ateşin İmtihanı, the finale.
 * It does nothing on its own. Once Main Hearth burns again, the player brings it to the Secret
 * Fire and starts the trial there; the fire breaks the seal and Commander Eldur rises
 * (see CommandExecutor#spawnTrialEnemies). The seal is refunded if the trial is abandoned.
 */
public class CinderCrestItem extends Item {
    public CinderCrestItem(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        return super.getName(stack).copy().withStyle(s -> s.withColor(0xFF9E40));
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.cinder_crest.desc1")
                .withStyle(s -> s.withColor(0xD8CCB6)));
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.cinder_crest.desc2")
                .withStyle(ChatFormatting.ITALIC)
                .withStyle(s -> s.withColor(0xCBB690)));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel) || player == null) {
            return InteractionResult.PASS;
        }
        serverLevel.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                SecretFireSounds.HATCH_SEAL, SoundSource.PLAYERS, 0.36f, 0.62f);
        player.sendOverlayMessage(Component.translatable("item.secretfire.cinder_crest.use_hint"));
        return InteractionResult.FAIL;
    }

    public int getLightEmission(Player player, ItemStack stack) {
        return 9;
    }

    public Vector3f getLightColor(Player player, ItemStack stack) {
        return new Vector3f(1.0f, 0.42f, 0.14f);
    }
}
