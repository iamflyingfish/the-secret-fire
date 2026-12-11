package com.secretfire.item;

import com.secretfire.nativebridge.SecretFireBridge;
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
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.phys.AABB;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Yıldız Demiri Kılıcı (secretfire:star_iron_sword):
 * Yıldız ateşinde dövülmüş kılıç. Gölge ve ölümsüz düşmanları yakar, Koruyucu yeminiyle
 * vuruşlarda yakındaki dostlara kısa süreli siper ışığı verir.
 */
public class StarIronSwordItem extends Item {
    private static final float UNDEAD_BONUS_DAMAGE = 3.5f;
    private static final long PROTECTOR_WARD_COOLDOWN_TICKS = 100L;
    private static final Map<UUID, Long> LAST_WARD_PULSE = new ConcurrentHashMap<>();

    public static void clearPlayer(UUID uuid) {
        if (uuid != null) LAST_WARD_PULSE.remove(uuid);
    }

    public static void clearAll() {
        LAST_WARD_PULSE.clear();
    }

    public StarIronSwordItem(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        return super.getName(stack).copy().withStyle(s -> s.withColor(0xFFE082));
    }

    public static boolean hasEternalEmber(ItemStack stack) {
        return !stack.isEmpty() && Boolean.TRUE.equals(stack.get(SecretFireItems.ETERNAL_EMBER));
    }

    public static void setEternalEmber(ItemStack stack, boolean active) {
        if (!stack.isEmpty() && stack.getItem() instanceof StarIronSwordItem) {
            stack.set(SecretFireItems.ETERNAL_EMBER, active);
        }
    }

    public static boolean hasFoundryTemper(ItemStack stack) {
        return !stack.isEmpty() && Boolean.TRUE.equals(stack.get(SecretFireItems.FOUNDRY_TEMPERED));
    }

    public static void setFoundryTemper(ItemStack stack, boolean tempered) {
        if (!stack.isEmpty() && stack.getItem() instanceof StarIronSwordItem) {
            stack.set(SecretFireItems.FOUNDRY_TEMPERED, tempered);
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
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.star_iron_sword.desc1")
                .withStyle(s -> s.withColor(0xD8CCB6)));
        if (hasEternalEmber(stack)) {
            tooltipAdder.accept(Component.translatable("tooltip.secretfire.star_iron_sword.eternal")
                    .withStyle(s -> s.withColor(0xFFE082)));
        }
        if (hasFoundryTemper(stack)) {
            tooltipAdder.accept(Component.translatable("tooltip.secretfire.star_iron_sword.foundry")
                    .withStyle(s -> s.withColor(0xFFB300)));
        }
        tooltipAdder.accept(Component.translatable("tooltip.secretfire.star_iron_sword.desc2")
                .withStyle(ChatFormatting.ITALIC)
                .withStyle(s -> s.withColor(0xCBB690)));
    }

    /**
     * hurtEnemy runs right after the main hit, while the target is still in its i-frames, so a smaller bonus
     * hit was silently ignored. Clears the window for the bonus only, then restores it. Guarded against re-entry.
     */
    private static final ThreadLocal<Boolean> IN_BONUS_HIT = ThreadLocal.withInitial(() -> false);

    private static void bonusHit(ServerLevel level, LivingEntity target, net.minecraft.world.damagesource.DamageSource source, float amount) {
        if (IN_BONUS_HIT.get()) {
            return;
        }
        IN_BONUS_HIT.set(true);
        /*? if >= 26.3 {*/
        int previous = target.getInvulnerableTime();
        try {
            target.setInvulnerableTime(0);
            target.hurtServer(level, source, amount);
        } finally {
            target.setInvulnerableTime(Math.max(target.getInvulnerableTime(), previous));
            IN_BONUS_HIT.set(false);
        }
        /*?} else {*/
        /*int previous = target.invulnerableTime;
        try {
            target.invulnerableTime = 0;
            target.hurtServer(level, source, amount);
        } finally {
            target.invulnerableTime = Math.max(target.invulnerableTime, previous);
            IN_BONUS_HIT.set(false);
        }*/
        /*?}*/
    }

    @Override
    public void hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        super.hurtEnemy(stack, target, attacker);
        if (!(attacker.level() instanceof ServerLevel level) || target == null) {
            return;
        }

        if (!hasEternalEmber(stack) && SecretFireBridge.isMainHearthRekindled()) {
            setEternalEmber(stack, true);
        }
        boolean eternal = hasEternalEmber(stack);

        ColorParticleOption spark = ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0xFFFDF5);
        ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFB300);
        double ty = target.getY() + target.getBbHeight() * 0.55;
        level.sendParticles(spark, target.getX(), ty, target.getZ(), eternal ? 11 : 7, 0.25, 0.25, 0.25, 0.08);
        level.sendParticles(gold, target.getX(), ty, target.getZ(), eternal ? 6 : 4, 0.20, 0.20, 0.20, 0.04);
        level.playSound(null, target.getX(), ty, target.getZ(),
                SecretFireSounds.THERMIC_SLICE, SoundSource.PLAYERS,
                SecretFireSounds.varyVolume(level.getRandom(), 0.42f),
                SecretFireSounds.varyPitch(level.getRandom(), 1.00f));

        if (eternal || target.isInvertedHealAndHarm()) {
            target.igniteForSeconds(eternal ? 4.5f : 3.0f);
            float bonus = eternal ? (target.isInvertedHealAndHarm() ? 5.0f : 3.0f) : UNDEAD_BONUS_DAMAGE;
            if (attacker instanceof Player player) {
                bonusHit(level, target, level.damageSources().playerAttack(player), bonus);
            } else {
                bonusHit(level, target, level.damageSources().onFire(), bonus);
            }
            level.playSound(null, target.getX(), ty, target.getZ(),
                    SecretFireSounds.EMBER_WHISPER, SoundSource.PLAYERS,
                    SecretFireSounds.varyVolume(level.getRandom(), 0.36f),
                    SecretFireSounds.varyPitch(level.getRandom(), 0.94f));
            if (attacker instanceof ServerPlayer sp) {
                ServerPlayNetworking.send(sp, new BossShockwavePayload(
                        target.getX(), ty, target.getZ(), 0.16f, BossShockwavePayload.KIND_WHIP
                ));
                if (com.secretfire.config.SecretFireConfig.get().enableCombatCritFeedback) {
                    ServerPlayNetworking.send(sp, new com.secretfire.network.BossCombatFxPayload(
                            target.getX(), ty, target.getZ(),
                            com.secretfire.network.BossCombatFxPayload.EVENT_WHIP_CRACK,
                            0.58f, 0
                    ));
                }
            }
        }

        if (attacker instanceof ServerPlayer sp) {
            String vow = SecretFireBridge.getCosmicVow(sp.getUUID().toString());
            if ("protector".equals(vow)) {
                long now = level.getGameTime();
                Long prev = LAST_WARD_PULSE.get(sp.getUUID());
                if (prev == null || now - prev >= PROTECTOR_WARD_COOLDOWN_TICKS) {
                    LAST_WARD_PULSE.put(sp.getUUID(), now);
                    pulseProtectorWard(level, sp);
                }
            }
        }
    }

    private static void pulseProtectorWard(ServerLevel level, ServerPlayer carrier) {
        AABB box = carrier.getBoundingBox().inflate(5.0);
        boolean shieldedAny = false;
        for (LivingEntity nearby : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (!nearby.isAlive()) {
                continue;
            }
            boolean isAlly = nearby == carrier
                    || nearby instanceof Player
                    || nearby instanceof AbstractVillager
                    || (nearby instanceof TamableAnimal pet && pet.isTame());
            if (!isAlly) {
                continue;
            }
            nearby.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 0, true, false, false));
            nearby.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 80, 0, true, false, false));
            shieldedAny = true;
        }
        if (shieldedAny) {
            ColorParticleOption gold = ColorParticleOption.create(SecretFireParticles.GLOW_ORB, 0xFFE082);
            for (int i = 0; i < 10; i++) {
                double ang = (i / 10.0) * Math.PI * 2.0;
                level.sendParticles(
                        gold,
                        carrier.getX() + Math.cos(ang) * 1.45,
                        carrier.getY() + 0.9,
                        carrier.getZ() + Math.sin(ang) * 1.45,
                        1, 0.04, 0.08, 0.04, 0.02
                );
            }
        }
    }

    public int getLightEmission(Player player, ItemStack stack) {
        return 6;
    }

    public Vector3f getLightColor(Player player, ItemStack stack) {
        return new Vector3f(1.0f, 0.76f, 0.34f);
    }
}
