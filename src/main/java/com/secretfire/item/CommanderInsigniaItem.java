package com.secretfire.item;

import com.secretfire.entity.SecretFireCreatureBase;
import com.secretfire.network.BossShockwavePayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.function.Consumer;

/**
 * Erimiş Komutan Nişanı (secretfire:commander_insignia):
 * v2.0 Aktif Boss Kalıntısı: Eldur'un erimiş rütbe parçası. Sağ tıkla Aşırı Isınma Dalgası
 * başlatır, taşıyıcıyı güçlendirir ve 6 blok çevredeki düşmanları ısı dalgasıyla geri savurur.
 */
public class CommanderInsigniaItem extends Item {
    private static final int SURGE_COOLDOWN_TICKS = 500; // 25s

    public CommanderInsigniaItem(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }

    @Override
    public Component getName(ItemStack stack) {
        return super.getName(stack).copy().withStyle(s -> s.withColor(0xE87A3C));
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

        sp.getCooldowns().addCooldown(stack, SURGE_COOLDOWN_TICKS);
        sp.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 200, 1, false, true, true));
        sp.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 200, 0, false, true, true));
        sp.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 240, 0, false, true, true));
        sp.setTicksFrozen(0);

        serverLevel.playSound(null, sp.getX(), sp.getY() + 0.9, sp.getZ(),
                SoundEvents.RAVAGER_ROAR, SoundSource.PLAYERS,
                SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.56f),
                SecretFireSounds.varyPitch(serverLevel.getRandom(), 0.62f));
        serverLevel.playSound(null, sp.getX(), sp.getY() + 0.9, sp.getZ(),
                SecretFireSounds.BOSS_SLAM, SoundSource.PLAYERS,
                SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.62f),
                SecretFireSounds.varyPitch(serverLevel.getRandom(), 0.88f));

        ColorParticleOption amber = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFF7B1C);
        ColorParticleOption spark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFF2CC);
        serverLevel.sendParticles(amber, sp.getX(), sp.getY() + 0.9, sp.getZ(), 28, 2.2, 0.5, 2.2, 0.06);
        serverLevel.sendParticles(spark, sp.getX(), sp.getY() + 1.0, sp.getZ(), 20, 1.8, 0.6, 1.8, 0.08);
        serverLevel.sendParticles(ParticleTypes.FLAME, sp.getX(), sp.getY() + 0.6, sp.getZ(), 18, 1.9, 0.3, 1.9, 0.05);

        int hits = 0;
        AABB box = sp.getBoundingBox().inflate(6.0, 3.0, 6.0);
        for (LivingEntity e : serverLevel.getEntitiesOfClass(LivingEntity.class, box)) {
            if (e == sp || !e.isAlive()) {
                continue;
            }
            if (e instanceof SecretFireCreatureBase || e instanceof Monster || e instanceof Enemy) {
                double dx = e.getX() - sp.getX();
                double dz = e.getZ() - sp.getZ();
                double d = Math.max(0.2, Math.hypot(dx, dz));
                if (d <= 6.2) {
                    if (e.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(sp), 6.0f)) {
                        hits++;
                    }
                    e.igniteForSeconds(5.0f);
                    e.push((dx / d) * 1.15, 0.36, (dz / d) * 1.15);
                    e.needsSync = true;
                }
            }
        }

        ServerPlayNetworking.send(sp, new BossShockwavePayload(
                sp.getX(), sp.getY(), sp.getZ(), hits > 0 ? 0.44f : 0.30f, BossShockwavePayload.KIND_SLAM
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
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.commander_insignia.desc1")
                .withStyle(s -> s.withColor(0xD8CCB6)));
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.commander_insignia.desc2")
                .withStyle(ChatFormatting.ITALIC)
                .withStyle(s -> s.withColor(0xFF9E40)));
    }
}
