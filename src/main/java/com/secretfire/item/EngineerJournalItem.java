package com.secretfire.item;

import com.secretfire.journal.EngineerJournalData;
import com.secretfire.journal.EngineerJournalManager;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/**
 * Mühendisin Günlüğü (secretfire:engineer_journal):
 * Fire-resistant scorched basalt-leather field journal housing a local offline memory trace
 * of the Ninth Planet's Chief Engineer. Visual seal evolves across 3 stages:
 * 0 = dormant gray seal, 1 = awakened amber seal, 2 = liberated gold-orange seal.
 */
public class EngineerJournalItem extends Item {
    public EngineerJournalItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        Level level = context.getLevel();
        if (player == null || !player.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }
        if (!EngineerJournalManager.isSketchableStructureBlock(level.getBlockState(context.getClickedPos()))) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
            EngineerJournalManager.tryEtchStructureSketch(
                    serverLevel,
                    sp,
                    context.getItemInHand(),
                    context.getClickedPos(),
                    context.getClickLocation()
            );
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
            EngineerJournalManager.openJournal(sp, serverLevel, hand, stack);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity entity, EquipmentSlot slot) {
        super.inventoryTick(stack, level, entity, slot);
        if (entity instanceof ServerPlayer sp && (entity.tickCount % 30 == 0)) {
            EngineerJournalManager.syncJournalStackOnTick(stack, level, sp);
        }
    }

    @Override
    public Component getName(ItemStack stack) {
        EngineerJournalData data = EngineerJournalManager.getData(stack);
        int color = switch (data.visualStage()) {
            case EngineerJournalData.STAGE_LIBERATED -> 0xFFFFBA42;
            case EngineerJournalData.STAGE_AWAKENED -> 0xFFE8A448;
            default -> 0xFFCDB9A2;
        };
        return super.getName(stack).copy().withStyle(s -> s.withColor(color));
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        EngineerJournalData data = EngineerJournalManager.getData(stack);
        String stageKey = switch (data.visualStage()) {
            case EngineerJournalData.STAGE_LIBERATED -> "tooltip.secretfire.engineer_journal.stage_liberated";
            case EngineerJournalData.STAGE_AWAKENED -> "tooltip.secretfire.engineer_journal.stage_awakened";
            default -> "tooltip.secretfire.engineer_journal.stage_dormant";
        };
        int stageCol = switch (data.visualStage()) {
            case EngineerJournalData.STAGE_LIBERATED -> 0xFFFFBA42;
            case EngineerJournalData.STAGE_AWAKENED -> 0xFFE8A448;
            default -> 0xFF9C9288;
        };
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.engineer_journal.desc")
                .withStyle(s -> s.withColor(0xFFD8C8B0)));
        tooltipAdder.accept(Component.translatable(stageKey)
                .withStyle(s -> s.withColor(stageCol)));
        if (data.isSealDormant()) {
            tooltipAdder.accept(Component.translatable("tooltip.secretfire.engineer_journal.dormant_hint")
                    .withStyle(s -> s.withColor(0xFFD6A86E)));
        }
        if (!data.entries().isEmpty() || data.visualStage() > 0) {
            tooltipAdder.accept(Component.translatable("tooltip.secretfire.engineer_journal.pages",
                            com.secretfire.journal.EngineerJournalBrain.getPreRecordedPages().size() + data.entries().size())
                    .withStyle(s -> s.withColor(0xFF9CD4E8)));
        }
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.engineer_journal.use")
                .withStyle(s -> s.withColor(0xFF88D8EB)));
    }
}
