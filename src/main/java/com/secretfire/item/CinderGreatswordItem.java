package com.secretfire.item;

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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import org.joml.Vector3f;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

/**
 * Erimiş Çekirdek Kılıcı (secretfire:cinder_greatsword):
 * Eldur'un özel ganimeti. Vuruşlarda hedefi tutuşturur, sağ tıkla ön hatta ısı dalgası savurur.
 */
public class CinderGreatswordItem extends Item {
    private static final int WAVE_COOLDOWN_TICKS = 160; // 8 seconds

    public CinderGreatswordItem(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        return super.getName(stack).copy().withStyle(s -> s.withColor(0xFFB300));
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.world.t038⟧")
                .withStyle(s -> s.withColor(0xFF9E40)));
        tooltipAdder.accept(com.secretfire.text.Tx.c("⟦secretfire.world.t039⟧")
                .withStyle(ChatFormatting.GRAY));
    }

    @Override
    public void hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        super.hurtEnemy(stack, target, attacker);
        if (!(attacker.level() instanceof ServerLevel level) || target == null) {
            return;
        }
        target.igniteForSeconds(4.0f);
        double ty = target.getY() + target.getBbHeight() * 0.55;
        level.sendParticles(
                ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFF8F00),
                target.getX(), ty, target.getZ(),
                8, 0.25, 0.25, 0.25, 0.05
        );
        level.sendParticles(
                ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5),
                target.getX(), ty, target.getZ(),
                6, 0.20, 0.20, 0.20, 0.08
        );
        level.sendParticles(ParticleTypes.FLAME, target.getX(), ty, target.getZ(), 5, 0.18, 0.18, 0.18, 0.04);
        level.playSound(null, target.getX(), ty, target.getZ(),
                SecretFireSounds.THERMIC_SLICE, SoundSource.PLAYERS,
                SecretFireSounds.varyVolume(level.getRandom(), 0.56f),
                SecretFireSounds.varyPitch(level.getRandom(), 0.92f));
        if (attacker instanceof ServerPlayer sp) {
            ServerPlayNetworking.send(sp, new BossShockwavePayload(
                    target.getX(), ty, target.getZ(), 0.18f, BossShockwavePayload.KIND_WHIP
            ));
        }
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) {
            return InteractionResult.PASS;
        }

        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }

        player.getCooldowns().addCooldown(stack, WAVE_COOLDOWN_TICKS);

        Vec3 look = player.getLookAngle().multiply(1.0, 0.0, 1.0);
        if (look.lengthSqr() < 1e-4) {
            look = Vec3.directionFromRotation(0.0f, player.getYRot());
        } else {
            look = look.normalize();
        }
        Vec3 origin = player.position().add(0.0, 1.15, 0.0);

        for (int step = 1; step <= 7; step++) {
            double dist = step * 1.1;
            Vec3 p = origin.add(look.scale(dist));
            serverLevel.sendParticles(
                    ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFF8F00),
                    p.x, p.y, p.z, 3, 0.28, 0.22, 0.28, 0.03
            );
            serverLevel.sendParticles(ParticleTypes.FLAME, p.x, p.y, p.z, 2, 0.22, 0.18, 0.22, 0.04);
        }

        int hitCount = 0;
        AABB sweepBox = player.getBoundingBox().expandTowards(look.scale(7.5)).inflate(1.8, 1.2, 1.8);
        for (LivingEntity victim : serverLevel.getEntitiesOfClass(LivingEntity.class, sweepBox)) {
            if (victim == player || !victim.isAlive()) continue;
            Vec3 toVictim = victim.position().subtract(player.position());
            double distSq = toVictim.horizontalDistanceSqr();
            if (distSq > 8.0 * 8.0) continue;
            Vec3 dir = distSq > 1e-4 ? new Vec3(toVictim.x, 0.0, toVictim.z).normalize() : look;
            if (dir.dot(look) >= 0.45 || distSq < 4.0) {
                if (victim.hurtServer(serverLevel, serverLevel.damageSources().playerAttack(player), 9.0f)) {
                    hitCount++;
                    serverLevel.sendParticles(
                            ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5),
                            victim.getX(), victim.getY() + victim.getBbHeight() * 0.55, victim.getZ(),
                            10, 0.26, 0.24, 0.26, 0.09
                    );
                }
                victim.igniteForSeconds(4.0f);
                if (!(victim instanceof com.secretfire.entity.EmberKnightBossEntity)) {
                    victim.push(look.x * 0.65, 0.24, look.z * 0.65);
                    victim.needsSync = true;
                }
            }
        }

        serverLevel.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                SecretFireSounds.BOSS_CLEAVE, SoundSource.PLAYERS,
                SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.72f),
                SecretFireSounds.varyPitch(serverLevel.getRandom(), 0.92f));
        serverLevel.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                SecretFireSounds.THERMIC_SLICE, SoundSource.PLAYERS,
                SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.60f),
                SecretFireSounds.varyPitch(serverLevel.getRandom(), hitCount > 0 ? 0.86f : 0.98f));
        if (hitCount > 0) {
            serverLevel.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                    SoundEvents.ANVIL_PLACE, SoundSource.PLAYERS,
                    SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.28f),
                    SecretFireSounds.varyPitch(serverLevel.getRandom(), 1.32f));
        }
        if (player instanceof ServerPlayer sp) {
            Vec3 shockPos = origin.add(look.scale(2.4));
            ServerPlayNetworking.send(sp, new BossShockwavePayload(
                    shockPos.x, shockPos.y, shockPos.z,
                    hitCount > 0 ? 0.34f : 0.18f,
                    BossShockwavePayload.KIND_WHIP
            ));
        }

        return InteractionResult.SUCCESS;
    }

    public int getLightEmission(Player player, ItemStack stack) {
        return 10;
    }

    public Vector3f getLightColor(Player player, ItemStack stack) {
        return new Vector3f(1.0f, 0.45f, 0.12f);
    }
}
