package com.secretfire.item;

import com.secretfire.network.BossShockwavePayload;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import org.joml.Vector3f;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.function.Consumer;

/**
 * Hiper-Termal Dengeleyici (secretfire:singularity_catalyst):
 * Endgame fuel-free core relic forged from Eldur's Abyssal Singularity Core.
 * Passively keeps the bearer warm across Planet 9 without draining durability and unleashes
 * a Hyper-Thermal Nova blast on right-click.
 */
public class SingularityCatalystItem extends Item {
    public SingularityCatalystItem(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) {
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel && player instanceof ServerPlayer sp) {
            level.playSound(null, sp.getX(), sp.getY() + 0.8, sp.getZ(),
                    SecretFireSounds.FIRESTORM_VORTEX, SoundSource.PLAYERS,
                    SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.74f),
                    SecretFireSounds.varyPitch(serverLevel.getRandom(), 0.96f));
            level.playSound(null, sp.getX(), sp.getY() + 0.8, sp.getZ(),
                    SecretFireSounds.INDUCTION_HUM, SoundSource.PLAYERS,
                    SecretFireSounds.varyVolume(serverLevel.getRandom(), 0.58f),
                    SecretFireSounds.varyPitch(serverLevel.getRandom(), 0.86f));
            serverLevel.sendParticles(ParticleTypes.FLAME, sp.getX(), sp.getY() + 1.0, sp.getZ(), 42, 3.2, 0.8, 3.2, 0.08);
            serverLevel.sendParticles(ParticleTypes.END_ROD, sp.getX(), sp.getY() + 1.1, sp.getZ(), 24, 2.5, 0.6, 2.5, 0.06);

            int hitCount = 0;
            AABB box = sp.getBoundingBox().inflate(10.0, 4.0, 10.0);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box)) {
                if (e != sp && e.isAlive()
                        && (e instanceof com.secretfire.entity.SecretFireCreatureBase
                        || e instanceof Monster
                        || e instanceof net.minecraft.world.entity.monster.Enemy)) {
                    double dx = e.getX() - sp.getX();
                    double dz = e.getZ() - sp.getZ();
                    double d = Math.max(0.2, Math.hypot(dx, dz));
                    if (d <= 10.0) {
                        if (e.hurtServer(serverLevel, serverLevel.damageSources().onFire(), 9.0f)) {
                            hitCount++;
                            serverLevel.sendParticles(ParticleTypes.CRIT, e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(),
                                    6, 0.24, 0.24, 0.24, 0.08);
                        }
                        e.igniteForSeconds(4.0f);
                        e.push((dx / d) * 1.45, 0.45, (dz / d) * 1.45);
                        e.needsSync = true;
                    }
                }
            }
            com.secretfire.world.SurfaceMicroEventManager.calmStormNear(serverLevel, sp);
            ServerPlayNetworking.send(sp, new BossShockwavePayload(
                    sp.getX(), sp.getY(), sp.getZ(), hitCount > 0 ? 0.54f : 0.42f, BossShockwavePayload.KIND_SLAM
            ));
            sp.getCooldowns().addCooldown(stack, 110);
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
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.singularity_catalyst.desc1"));
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.singularity_catalyst.desc2"));
    }

    public int getLightEmission(Player player, ItemStack stack) {
        return 11;
    }

    public Vector3f getLightColor(Player player, ItemStack stack) {
        return new Vector3f(1.0f, 0.88f, 0.58f);
    }
}
