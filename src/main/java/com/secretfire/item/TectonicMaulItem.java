package com.secretfire.item;

import com.secretfire.entity.EmberTickEntity;
import com.secretfire.entity.SeismicHunterEntity;
import com.secretfire.network.BossShockwavePayload;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.BlockParticleOption;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

/**
 * Tektonik Balya (secretfire:tectonic_maul):
 * Heavy seismic hammer whose ground slams unleash an 8-block shockwave ring that launches and
 * scatters Fire Tick swarms across basalt plains.
 */
public class TectonicMaulItem extends Item {
    public TectonicMaulItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) {
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            unleashShockwave(serverLevel, player, player.position(), 8.0, 5.5f, true);
            player.getCooldowns().addCooldown(stack, 50);
            if (!player.isCreative()) {
                stack.hurtAndBreak(2, player, hand);
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        super.hurtEnemy(stack, target, attacker);
        if (attacker.level() instanceof ServerLevel level && target != null) {
            unleashShockwave(level, attacker, target.position(), 4.8, 3.0f, false);
        }
    }

    private static void unleashShockwave(
            ServerLevel level,
            LivingEntity attacker,
            Vec3 center,
            double radius,
            float tickDamage,
            boolean heavySlam
    ) {
        level.playSound(null, center.x, center.y + 0.3, center.z,
                SecretFireSounds.TECTONIC_SLAM, SoundSource.PLAYERS,
                SecretFireSounds.varyVolume(level.getRandom(), heavySlam ? 0.88f : 0.72f),
                SecretFireSounds.varyPitch(level.getRandom(), heavySlam ? 0.88f : 1.08f));
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                center.x, center.y + 0.25, center.z,
                heavySlam ? 40 : 18, radius * 0.35, 0.35, radius * 0.35, 0.14
        );

        int struckCount = 0;
        AABB box = new AABB(center.x - radius, center.y - 2.0, center.z - radius,
                center.x + radius, center.y + 3.0, center.z + radius);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (e == attacker || !e.isAlive()) {
                continue;
            }
            if (e instanceof com.secretfire.entity.SecretFireCreatureBase
                    || e instanceof Monster
                    || e instanceof net.minecraft.world.entity.monster.Enemy) {
                double dx = e.getX() - center.x;
                double dz = e.getZ() - center.z;
                double dist = Math.max(0.2, Math.hypot(dx, dz));
                if (dist > radius) {
                    continue;
                }
                struckCount++;
                boolean isTick = e instanceof EmberTickEntity;
                double knock = isTick ? 1.75 : 0.95;
                double lift = isTick ? 0.65 : 0.34;
                e.push((dx / dist) * knock, lift, (dz / dist) * knock);
                e.needsSync = true;
                if (isTick) {
                    e.hurtServer(level, level.damageSources().mobAttack(attacker), tickDamage);
                } else if (heavySlam && e instanceof com.secretfire.entity.SecretFireCreatureBase creature) {
                    creature.triggerCreatureStagger(level, 26);
                }
                level.sendParticles(ParticleTypes.CRIT, e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(),
                        6, 0.22, 0.18, 0.22, 0.08);
            }
        }

        if (attacker instanceof ServerPlayer sp) {
            float shake = heavySlam ? (struckCount > 0 ? 0.58f : 0.36f) : (struckCount > 0 ? 0.28f : 0.16f);
            ServerPlayNetworking.send(sp, new BossShockwavePayload(
                    center.x, center.y, center.z, shake, BossShockwavePayload.KIND_SLAM
            ));
            SeismicHunterEntity.alertVibration(level, attacker.blockPosition(), sp, heavySlam ? 20.0 : 12.0);
        }

        // Safely shatter up to 3 nearby pressurized gas/crystal pockets without gas explosion damage
        if (heavySlam && com.secretfire.world.DeadEarthEnvironmentManager.isDeadEarth(level)) {
            net.minecraft.core.BlockPos origin = net.minecraft.core.BlockPos.containing(center);
            net.minecraft.core.BlockPos.MutableBlockPos cursor = new net.minecraft.core.BlockPos.MutableBlockPos();
            int harvested = 0;
            outerPocketScan:
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    for (int dy = -2; dy <= 2; dy++) {
                        cursor.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
                        var st = level.getBlockState(cursor);
                        if (com.secretfire.world.DeadEarthEnvironmentManager.isPressurizedPocketBlock(level, cursor, st)) {
                            net.minecraft.core.BlockPos pocketPos = cursor.immutable();
                            level.destroyBlock(pocketPos, true, attacker);
                            com.secretfire.world.DeadEarthEnvironmentManager.harvestOrRupturePressurizedPocket(
                                    level, pocketPos, st, attacker, true
                            );
                            if (++harvested >= 3) {
                                break outerPocketScan;
                            }
                        }
                    }
                }
            }
        }
    }

    @Override
    public void appendHoverText(
            ItemStack stack,
            TooltipContext context,
            TooltipDisplay tooltipDisplay,
            Consumer<Component> tooltipAdder,
            TooltipFlag flag
    ) {
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.tectonic_maul.desc"));
    }
}
