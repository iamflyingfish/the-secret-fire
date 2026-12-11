package com.secretfire.item;

import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.OpenCodexPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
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
import org.joml.Vector3f;

import java.util.function.Consumer;

/**
 * 9. Gezegen Rehber Kitabı (secretfire:ember_codex):
 * An original 3D cosmic-obsidian field atlas revealing Planet 9 biomes, gravity hazards,
 * creatures, survival equipment, and live progression records.
 */
public class EmberCodexItem extends Item {
    public EmberCodexItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide() && level instanceof net.minecraft.server.level.ServerLevel serverLevel
                && player instanceof ServerPlayer serverPlayer) {
            // Sneak + Right-Click opens carried Engineer's Journal directly without needing a hotbar slot
            if (player.isShiftKeyDown()) {
                for (int i = 0; i < serverPlayer.getInventory().getContainerSize(); i++) {
                    ItemStack invStack = serverPlayer.getInventory().getItem(i);
                    if (invStack.is(SecretFireItems.ENGINEER_JOURNAL)) {
                        com.secretfire.journal.EngineerJournalManager.openJournal(serverPlayer, serverLevel, hand, invStack);
                        return InteractionResult.SUCCESS;
                    }
                }
            }
            String uuid = serverPlayer.getUUID().toString();
            int bondScore = SecretFireBridge.getBondScore(uuid);
            String vow = SecretFireBridge.getCosmicVow(uuid);
            boolean tyrantDefeated = SecretFireBridge.isTyrantDefeated(uuid);
            boolean hasGrace = SecretFireBridge.hasWhiteFlameGrace(uuid, level.getGameTime());
            int starIronForged = SecretFireBridge.getStarIronForged(uuid);
            int progressMask = com.secretfire.world.SecretFireProgressManager.computeSyncedProgressMask(serverPlayer);
            int surfaceHearths = (level instanceof net.minecraft.server.level.ServerLevel sl && sl.getServer() != null)
                    ? com.secretfire.world.SecretFireProgressManager.getSurfaceHearthsCount(sl.getServer())
                    : 0;
            ServerPlayNetworking.send(serverPlayer, new OpenCodexPayload(
                    bondScore,
                    vow != null ? vow : "",
                    tyrantDefeated,
                    hasGrace,
                    starIronForged,
                    SecretFireBridge.getUnlockedRecordIds(),
                    SecretFireBridge.getRekindledAltarCount(),
                    SecretFireBridge.isSilenceEclipseCleared(),
                    SecretFireBridge.getDiscoveredTabletIds(),
                    SecretFireBridge.isWatchmanKilledBeforeTruth(),
                    SecretFireBridge.isMainHearthRekindled(),
                    progressMask,
                    surfaceHearths
            ));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public Component getName(ItemStack stack) {
        return super.getName(stack).copy().withStyle(s -> s.withColor(0xF0C975));
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.world.t040⟧")
                .withStyle(s -> s.withColor(0xDDD4C2)));
        tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.world.t041⟧")
                .withStyle(s -> s.withColor(0x88D8EB)));
    }

    public int getLightEmission(Player player, ItemStack stack) {
        return 4;
    }

    public Vector3f getLightColor(Player player, ItemStack stack) {
        return new Vector3f(0.45f, 0.78f, 1.0f);
    }
}
