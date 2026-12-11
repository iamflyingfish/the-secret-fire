package com.secretfire.item;

import com.secretfire.network.BossShockwavePayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/**
 * Mühür Amblemi (secretfire:seal_emblem):
 * v2.0 Aktif Boss Kalıntısı: Eski Nöbetçi'nin yörünge mührü. Sağ tıkla Nöbetçi Kalkanı açar,
 * taşıyıcıyı ve 8 blok içindeki tüm dost oyuncuları ısıtıp koruyucu emilim kalkanıyla sarar.
 */
public class SealEmblemItem extends Item {
    private static final int WARD_COOLDOWN_TICKS = 600; // 30s

    public SealEmblemItem(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }

    @Override
    public Component getName(ItemStack stack) {
        return super.getName(stack).copy().withStyle(s -> s.withColor(0xD8A24A));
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
        if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.PASS;
        }

        sp.getCooldowns().addCooldown(stack, WARD_COOLDOWN_TICKS);

        serverLevel.playSound(null, sp.getX(), sp.getY() + 1.0, sp.getZ(),
                SecretFireSounds.SANCTUARY_PULSE, SoundSource.PLAYERS,
                SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.72f),
                SecretFireSounds.varyPitch(serverLevel.getRandom(), 0.96f));
        serverLevel.playSound(null, sp.getX(), sp.getY() + 1.0, sp.getZ(),
                SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS,
                SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.42f),
                SecretFireSounds.varyPitch(serverLevel.getRandom(), 0.78f));

        ColorParticleOption ivory = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xF5B942);
        for (int i = 0; i < 24; i++) {
            double ang = (Math.PI * 2.0 * i) / 24.0;
            double rx = sp.getX() + Math.cos(ang) * 2.4;
            double rz = sp.getZ() + Math.sin(ang) * 2.4;
            serverLevel.sendParticles(ivory, rx, sp.getY() + 0.9, rz, 1, 0.08, 0.25, 0.08, 0.02);
            serverLevel.sendParticles(gold, rx, sp.getY() + 0.5, rz, 1, 0.10, 0.15, 0.10, 0.01);
        }

        for (ServerPlayer ally : serverLevel.players()) {
            if (ally.distanceToSqr(sp) <= 8.5 * 8.5) {
                ally.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 240, 1, false, true, true));
                ally.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 120, 0, false, true, true));
                ally.setTicksFrozen(0);
            }
        }

        ServerPlayNetworking.send(sp, new BossShockwavePayload(
                sp.getX(), sp.getY(), sp.getZ(), 0.26f, BossShockwavePayload.KIND_SLAM
        ));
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
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.seal_emblem.desc1")
                .withStyle(s -> s.withColor(0xD8CCB6)));
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.seal_emblem.desc2")
                .withStyle(ChatFormatting.ITALIC)
                .withStyle(s -> s.withColor(0xE8C170)));
    }
}
