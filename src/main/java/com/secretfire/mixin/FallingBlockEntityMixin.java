package com.secretfire.mixin;

import com.secretfire.entity.ShockwaveFallingBlockExt;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents cosmetic boss-shockwave {@link FallingBlockEntity} shards from griefing terrain,
 * converting them into block break particles upon landing.
 */
@Mixin(FallingBlockEntity.class)
public abstract class FallingBlockEntityMixin extends Entity implements ShockwaveFallingBlockExt {
    @Shadow
    private BlockState blockState;
    @Shadow
    public int time;
    @Shadow
    public boolean dropItem;
    @Shadow
    private boolean cancelDrop;

    @Unique
    private boolean secretfire$shockwaveVisual = false;

    protected FallingBlockEntityMixin(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Override
    public void secretfire$initShockwaveVisual(BlockState state) {
        this.blockState = state;
        this.dropItem = false;
        this.cancelDrop = true;
        this.secretfire$shockwaveVisual = true;
    }

    @Override
    public boolean secretfire$isShockwaveVisual() {
        return this.secretfire$shockwaveVisual;
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void secretfire$tickShockwaveVisual(CallbackInfo ci) {
        if (!this.secretfire$shockwaveVisual || this.level().isClientSide()) {
            return;
        }
        ci.cancel();

        if (this.blockState == null || this.blockState.isAir()) {
            this.discard();
            return;
        }

        this.time++;
        this.applyGravity();
        this.move(MoverType.SELF, this.getDeltaMovement());
        this.setDeltaMovement(this.getDeltaMovement().scale(0.98));

        if ((this.time >= 4 && (this.onGround() || this.verticalCollision || this.horizontalCollision)) || this.time >= 40) {
            if (this.level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(
                        new BlockParticleOption(ParticleTypes.BLOCK, this.blockState),
                        this.getX(),
                        this.getY() + 0.15,
                        this.getZ(),
                        8,
                        0.18,
                        0.12,
                        0.18,
                        0.06
                );
            }
            this.discard();
        }
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void secretfire$saveShockwaveFlag(ValueOutput output, CallbackInfo ci) {
        if (this.secretfire$shockwaveVisual) {
            output.putBoolean("SecretFireShockwave", true);
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void secretfire$loadShockwaveFlag(ValueInput input, CallbackInfo ci) {
        if (input.getBooleanOr("SecretFireShockwave", false)) {
            this.secretfire$shockwaveVisual = true;
            this.dropItem = false;
            this.cancelDrop = true;
        }
    }
}
