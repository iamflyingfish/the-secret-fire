package com.secretfire.item;

import com.secretfire.block.SecretFireBlocks;
import com.secretfire.world.DeadEarthEnvironmentManager;
import com.secretfire.world.MagneticFieldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/**
 * Demir Sülfür Plakası (secretfire:iron_sulfide_plate):
 * Crafting/insulation material + Right-Click on solid blocks on Planet 9 deploys a 15s Polarity Coil
 * (Normal = ATTRACT for wall-cling/pull, Sneak = REPEL for chasm boost & Watchman pinning).
 */
public class IronSulfidePlateItem extends Item {
    public IronSulfidePlateItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        // Preserve Field Heater insulation interaction
        if (level.getBlockState(pos).is(SecretFireBlocks.FIELD_HEATER)) {
            return InteractionResult.PASS;
        }
        Player player = context.getPlayer();
        if (player == null || !DeadEarthEnvironmentManager.isDeadEarth(level)) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
            int polarity = sp.isShiftKeyDown() ? MagneticFieldManager.POLARITY_REPEL : MagneticFieldManager.POLARITY_ATTRACT;
            MagneticFieldManager.deployTemporaryCoil(serverLevel, pos.relative(context.getClickedFace()), polarity, serverLevel.getGameTime());
            if (!sp.isCreative()) {
                context.getItemInHand().shrink(1);
            }
            sp.sendOverlayMessage(Component.translatable(
                    polarity > 0 ? "item.secretfire.iron_sulfide_plate.coil_attract"
                            : "item.secretfire.iron_sulfide_plate.coil_repel"
            ).withStyle(s -> s.withColor(polarity > 0 ? 0xFFA73B : 0x4CE4FF)));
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
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.iron_sulfide_plate.coil")
                .withStyle(s -> s.withColor(0x9EE6FF)));
    }
}
