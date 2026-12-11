package com.secretfire.entity;

import com.secretfire.item.SecretFireItems;
import com.secretfire.network.BossShockwavePayload;
import com.secretfire.particle.SecretFireParticles;
import com.secretfire.sound.SecretFireSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Thrown pressurized projectile fired from PressureCrystalItem.
 * Streaks across terrain, damaging creatures and fracturing pressurized mineral pockets.
 */
public class PressureCrystalProjectile extends ThrowableItemProjectile {
    public PressureCrystalProjectile(EntityType<? extends PressureCrystalProjectile> type, Level level) {
        super(type, level);
    }

    public PressureCrystalProjectile(Level level, LivingEntity shooter, ItemStack stack) {
        super(SecretFireEntities.PRESSURE_CRYSTAL_PROJECTILE, shooter, level, stack);
    }

    @Override
    protected Item getDefaultItem() {
        return SecretFireItems.PRESSURE_CRYSTAL;
    }

    @Override
    protected double getDefaultGravity() {
        return 0.015;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide()) {
            this.level().addParticle(
                    ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0x8CE8FF),
                    this.getX(), this.getY(), this.getZ(),
                    0.0, 0.01, 0.0
            );
        } else if (this.tickCount > 70) {
            this.discard();
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        Entity hit = result.getEntity();
        LivingEntity owner = this.getOwner() instanceof LivingEntity liv ? liv : null;
        Vec3 pos = result.getLocation();

        if (hit instanceof LivingEntity living && living != owner) {
            living.hurtServer(level, level.damageSources().thrown(this, owner), living instanceof EmberTickEntity ? 12.0f : 7.0f);
        }
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!(this.level() instanceof ServerLevel level) || this.isRemoved()) {
            return;
        }
        Vec3 impact = result.getLocation();
        LivingEntity owner = this.getOwner() instanceof LivingEntity liv ? liv : null;

        level.playSound(null, impact.x, impact.y, impact.z,
                SecretFireSounds.TECTONIC_SLAM, SoundSource.PLAYERS, 0.92f, 1.18f);
        level.playSound(null, impact.x, impact.y, impact.z,
                SecretFireSounds.CRYO_CRYSTAL_SHIMMER, SoundSource.PLAYERS, 0.88f, SecretFireSounds.varyPitch(1.08f));
        level.sendParticles(
                ColorParticleOption.create(SecretFireParticles.STAR_SPARK, 0x8CE8FF),
                impact.x, impact.y + 0.2, impact.z, 22, 1.1, 0.6, 1.1, 0.14
        );
        level.sendParticles(ParticleTypes.CLOUD, impact.x, impact.y + 0.2, impact.z, 14, 0.9, 0.4, 0.9, 0.08);

        double blastRadius = 5.0;
        AABB scan = new AABB(impact.x - blastRadius, impact.y - blastRadius, impact.z - blastRadius,
                impact.x + blastRadius, impact.y + blastRadius, impact.z + blastRadius);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, scan)) {
            if (e == owner || !e.isAlive()) {
                continue;
            }
            if (e instanceof SecretFireCreatureBase || e instanceof Monster || e instanceof net.minecraft.world.entity.monster.Enemy) {
                double dx = e.getX() - impact.x;
                double dz = e.getZ() - impact.z;
                double dist = Math.max(0.2, Math.hypot(dx, dz));
                e.push((dx / dist) * 1.15, 0.42, (dz / dist) * 1.15);
                e.needsSync = true;
                if (e instanceof EmberTickEntity) {
                    e.hurtServer(level, level.damageSources().thrown(this, owner), 8.0f);
                }
            }
        }

        if (owner instanceof ServerPlayer sp) {
            ServerPlayNetworking.send(sp, new BossShockwavePayload(
                    impact.x, impact.y, impact.z, 0.42f, BossShockwavePayload.KIND_SLAM
            ));
            SeismicHunterEntity.alertVibration(level, this.blockPosition(), sp, 16.0);
        }
        this.discard();
    }
}
