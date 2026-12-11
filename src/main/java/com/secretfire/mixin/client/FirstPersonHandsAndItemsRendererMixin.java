package com.secretfire.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.secretfire.client.ClientCosmicVisionState;
import com.secretfire.client.ClientOrbitalTransitState;
import com.secretfire.client.ClientScreenShake;
import com.secretfire.item.CinderGreatswordItem;
import com.secretfire.item.EmberCodexItem;
import com.secretfire.item.EmberLanternItem;
import com.secretfire.item.StarIronSwordItem;
import com.secretfire.item.TectonicMaulItem;
import com.secretfire.item.ThermicCutterItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
/*? if >= 26.3 {*/
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
/*?} else {*/
/*import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;*/
/*?}*/
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Stages first-person Secret Fire relics:
 * - Seyyar Fener: smoothly lifts toward center-right while channeling Ak Siper, with breath sway & parry recoil.
 * - Yıldız Demiri Kılıcı: subtle poised guard weight when idle.
 */
@Mixin(/*? if >= 26.3 {*/ FirstPersonHandsAndItemsRenderer.class /*?} else {*/ /*ItemInHandRenderer.class*/ /*?}*/)
public abstract class FirstPersonHandsAndItemsRendererMixin {
    @Unique
    private static final long SECRETFIRE_ITEM_START_NANOS = System.nanoTime();
    @Unique
    private static float secretfire$mainShieldBlend = 0.0f;
    @Unique
    private static float secretfire$offShieldBlend = 0.0f;
    @Unique
    // One timestamp per hand: with a lantern in both hands the shared one gave the second hand dt = 0,
    // so its shield blend never moved.
    private static long secretfire$lastMainLanternNanos = 0L;
    private static long secretfire$lastOffLanternNanos = 0L;

    /*? if >= 26.3 {*/
    @Inject(method = "submitHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideHandsDuringCosmicVision(
            float partialTicks,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            PlayerRenderState playerState,
            FirstPersonHandsAndItemsRenderState handsState,
            CallbackInfo ci
    ) {
    /*?} elif >= 26.2 {*/
    /*@Inject(method = "submitHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideHandsDuringCosmicVision(
            float partialTicks,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            LocalPlayer player,
            int light,
            CallbackInfo ci
    ) {*/
    /*?} else {*/
    /*@Inject(method = "renderHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void secretfire$hideHandsDuringCosmicVision(
            float partialTicks,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            LocalPlayer player,
            int light,
            CallbackInfo ci
    ) {*/
    /*?}*/
        if (ClientCosmicVisionState.isActive()
                || ClientOrbitalTransitState.isActive()
                || com.secretfire.client.ClientVoxelSwarmState.getLocalMode() != com.secretfire.client.ClientVoxelSwarmState.MODE_NORMAL) {
            ci.cancel();
        }
    }

    /*? if >= 26.3 {*/
    @Inject(
            method = "submitArmWithItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"
            )
    )
    private void secretfire$raiseFirstPersonLanternOnShield(
            PlayerRenderState playerState,
            FirstPersonHandsAndItemsRenderState handState,
            float partialTicks,
            float attackValue,
            InteractionHand hand,
            float swingProgress,
            ItemStack stack,
            float equippedProgress,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int light,
            CallbackInfo ci
    ) {
    /*?} elif >= 26.2 {*/
    /*@Inject(
            method = "submitArmWithItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V"
            )
    )
    private void secretfire$raiseFirstPersonLanternOnShield(
            AbstractClientPlayer player,
            float partialTicks,
            float pitch,
            InteractionHand hand,
            float swingProgress,
            ItemStack stack,
            float equippedProgress,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int light,
            CallbackInfo ci
    ) {*/
    /*?} else {*/
    /*@Inject(
            method = "renderArmWithItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V"
            )
    )
    private void secretfire$raiseFirstPersonLanternOnShield(
            AbstractClientPlayer player,
            float partialTicks,
            float pitch,
            InteractionHand hand,
            float swingProgress,
            ItemStack stack,
            float equippedProgress,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int light,
            CallbackInfo ci
    ) {*/
    /*?}*/
        if (stack.isEmpty()) {
            return;
        }
        LocalPlayer localPlayer = Minecraft.getInstance().player;
        if (localPlayer == null) {
            return;
        }
        HumanoidArm armSide = hand == InteractionHand.MAIN_HAND
                ? localPlayer.getMainArm()
                : localPlayer.getMainArm().getOpposite();
        float armSign = armSide == HumanoidArm.RIGHT ? 1.0f : -1.0f;
        long nowNanos = System.nanoTime();
        float tSec = (nowNanos - SECRETFIRE_ITEM_START_NANOS) / 1_000_000_000.0f;
        boolean mainHand = hand == InteractionHand.MAIN_HAND;
        long lastNanos = mainHand ? secretfire$lastMainLanternNanos : secretfire$lastOffLanternNanos;
        float dt = lastNanos == 0L
                ? 0.016f
                : Mth.clamp((nowNanos - lastNanos) / 1_000_000_000.0f, 0.0f, 0.05f);
        if (mainHand) {
            secretfire$lastMainLanternNanos = nowNanos;
        } else {
            secretfire$lastOffLanternNanos = nowNanos;
        }
        float equipWeight = Mth.clamp(equippedProgress, 0.0f, 1.0f);

        if (stack.getItem() instanceof EmberLanternItem) {
            boolean channeling = localPlayer.isUsingItem() && localPlayer.getUsedItemHand() == hand;
            float currentBlend = hand == InteractionHand.MAIN_HAND ? secretfire$mainShieldBlend : secretfire$offShieldBlend;
            if (equipWeight < 0.08f && !channeling) {
                currentBlend = 0.0f;
            } else {
                float rate = channeling ? 5.2f : 4.0f;
                currentBlend = Mth.clamp(currentBlend + (channeling ? dt * rate : -dt * rate), 0.0f, 1.0f);
            }
            if (hand == InteractionHand.MAIN_HAND) {
                secretfire$mainShieldBlend = currentBlend;
            } else {
                secretfire$offShieldBlend = currentBlend;
            }

            if (currentBlend > 0.002f) {
                // Smooth quintic-out shield raise/lower arc with curved wrist sweep + parry recoil kick
                float inv = 1.0f - currentBlend;
                float eased = 1.0f - (inv * inv * inv * inv);
                float wristArc = Mth.sin(currentBlend * Mth.PI);
                float breath = Mth.sin(tSec * 2.6f) * 0.0072f * eased;
                float recoil = ClientScreenShake.sampleShieldRecoil();
                float recoilCurve = recoil * recoil;

                poseStack.translate(
                        (-0.165f * eased - 0.022f * wristArc) * armSign + 0.025f * armSign * recoilCurve,
                        0.225f * eased + 0.018f * wristArc + breath + 0.035f * recoilCurve,
                        -0.065f * eased + 0.075f * recoilCurve
                );
                secretfire$rotate(poseStack, Axis.XP, -8.5f * eased - 3.2f * wristArc - 11.0f * recoilCurve);
                secretfire$rotate(poseStack, Axis.YP, 10.5f * armSign * eased);
                secretfire$rotate(poseStack, Axis.ZP, (-2.2f * eased - 4.5f * recoilCurve) * armSign);
            } else if (swingProgress <= 0.001f) {
                // Subtle warm hanging-lantern pendulum poise when carried at rest
                float bob = Mth.sin(tSec * 1.55f) * 0.0045f * equipWeight;
                float pendulumRoll = Mth.cos(tSec * 1.55f) * 1.15f * equipWeight;
                poseStack.translate(0.0f, bob, 0.0f);
                secretfire$rotate(poseStack, Axis.ZP, pendulumRoll * armSign);
            }
            return;
        }

        if ((stack.getItem() instanceof StarIronSwordItem
                || stack.getItem() instanceof CinderGreatswordItem
                || stack.getItem() instanceof TectonicMaulItem
                || stack.getItem() instanceof ThermicCutterItem) && swingProgress <= 0.001f) {
            boolean heavy = stack.getItem() instanceof CinderGreatswordItem || stack.getItem() instanceof TectonicMaulItem;
            float poiseBreath = Mth.sin(tSec * (heavy ? 1.35f : 1.65f)) * (heavy ? 0.0040f : 0.0055f) * equipWeight;
            float guardCant = Mth.cos(tSec * 0.95f) * 0.85f * equipWeight;
            poseStack.translate(0.0f, poiseBreath + (heavy ? -0.006f * equipWeight : 0.0f), -0.008f * equipWeight);
            secretfire$rotate(poseStack, Axis.XP, (heavy ? -2.2f : -1.4f) * equipWeight + guardCant * 0.4f);
            secretfire$rotate(poseStack, Axis.YP, (heavy ? 3.0f : 2.1f) * armSign * equipWeight);
            secretfire$rotate(poseStack, Axis.ZP, (heavy ? -1.4f : -0.9f) * armSign * equipWeight);
            return;
        }

        if (stack.getItem() instanceof EmberCodexItem && swingProgress <= 0.001f) {
            float breath = Mth.sin(tSec * 1.5f) * 0.0045f * equipWeight;
            poseStack.translate(-0.025f * armSign * equipWeight, 0.035f * equipWeight + breath, -0.03f * equipWeight);
            secretfire$rotate(poseStack, Axis.XP, -10.0f * equipWeight);
            secretfire$rotate(poseStack, Axis.YP, 16.0f * armSign * equipWeight);
            secretfire$rotate(poseStack, Axis.ZP, -6.0f * armSign * equipWeight);
        }
    }

    @Unique
    private static void secretfire$rotate(PoseStack poseStack, Axis axis, float degrees) {
        /*? if >= 26.3 {*/
        poseStack.rotateDegrees(axis, degrees);
        /*?} else {*/
        /*poseStack.mulPose(axis.rotationDegrees(degrees));*/
        /*?}*/
    }
}
