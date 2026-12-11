package com.secretfire.mixin.client;

import com.secretfire.item.EmberLanternItem;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Smoothly raises the third-person arm forward and upward when holding/channeling Seyyar Fener's Ak Siper shield,
 * and cleanly hides/restores the full local player model hierarchy during Voxel Swarm / Cube / Disguise modes.
 */
@Mixin(HumanoidModel.class)
public abstract class HumanoidModelMixin<T extends HumanoidRenderState> {
    @Shadow
    public abstract ModelPart getArm(HumanoidArm arm);

    @Unique
    private boolean secretfire$wasHiddenForSwarm = false;

    @Inject(
            method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",
            at = @At("TAIL")
    )
    private void secretfire$raiseLanternShieldArm(T state, CallbackInfo ci) {
        boolean hideForSwarm = com.secretfire.client.ClientVoxelSwarmState.shouldHideLocalPlayerModel(state);
        ModelPart rootPart = ((Model<?>) (Object) this).root();
        if (hideForSwarm) {
            rootPart.visible = false;
            this.secretfire$wasHiddenForSwarm = true;
            return;
        }
        if (this.secretfire$wasHiddenForSwarm) {
            rootPart.visible = true;
            this.secretfire$wasHiddenForSwarm = false;
        }
        if (!state.isUsingItem) {
            return;
        }
        HumanoidArm armSide = state.useItemHand == InteractionHand.MAIN_HAND
                ? state.mainArm
                : state.mainArm.getOpposite();
        ItemStack activeStack = state.getUseItemStackForArm(armSide);
        if (activeStack == null || !(activeStack.getItem() instanceof EmberLanternItem)) {
            return;
        }
        ModelPart arm = this.getArm(armSide);
        float sign = armSide == HumanoidArm.RIGHT ? 1.0f : -1.0f;
        float useTicks = Math.max(0.0f, state.ticksUsingItem(armSide));
        float raw = Mth.clamp(useTicks / 4.5f, 0.0f, 1.0f);
        float inv = 1.0f - raw;
        float eased = 1.0f - (inv * inv * inv);
        float tremor = Mth.sin(useTicks * 0.22f) * 0.018f * eased;

        arm.xRot = Mth.lerp(eased, arm.xRot, -1.15f + tremor);
        arm.yRot = Mth.lerp(eased, arm.yRot, -0.26f * sign);
        arm.zRot = Mth.lerp(eased, arm.zRot, 0.08f * sign);
    }
}
