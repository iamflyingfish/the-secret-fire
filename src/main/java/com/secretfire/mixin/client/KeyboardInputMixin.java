package com.secretfire.mixin.client;

import com.secretfire.client.ClientOrbitalTransitState;
import com.secretfire.client.OpeningMeteorRenderer;
import com.secretfire.item.SecretFireItems;
import com.secretfire.network.KineticThrustPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Locks player locomotion during the opening meteor cinematic sequence and handles
 * mid-air Kinetic Thruster Boots pulse ignition on double-jump.
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends ClientInput {

    @Unique
    private boolean secretfire$prevJumpPressed = false;
    @Unique
    private boolean secretfire$canAirThrust = false;

    @Inject(method = "tick", at = @At("TAIL"))
    private void secretfire$lockPlayerMovementDuringMeteorCinematic(CallbackInfo ci) {
        if (OpeningMeteorRenderer.isCinematicCameraLocked() || ClientOrbitalTransitState.isActive()) {
            this.moveVector = Vec2.ZERO;
            this.keyPresses = Input.EMPTY;
            this.secretfire$prevJumpPressed = false;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }
        boolean jumpNow = this.keyPresses.jump();
        if (player.onGround()) {
            this.secretfire$canAirThrust = true;
        } else if (this.secretfire$canAirThrust
                && jumpNow
                && !this.secretfire$prevJumpPressed
                && !player.getAbilities().flying
                && !player.isInWater()) {
            ItemStack boots = player.getItemBySlot(EquipmentSlot.FEET);
            if (boots.is(SecretFireItems.KINETIC_BOOTS) && !player.getCooldowns().isOnCooldown(boots)) {
                this.secretfire$canAirThrust = false;
                Vec3 look = player.getLookAngle();
                double hLen = Math.max(0.01, Math.hypot(look.x, look.z));
                float dx = (float) (look.x / hLen);
                float dz = (float) (look.z / hLen);
                boolean fwd = this.keyPresses.forward() || this.keyPresses.sprint();
                float hBoost = fwd ? 0.56f : 0.24f;
                Vec3 cur = player.getDeltaMovement();
                player.setDeltaMovement(cur.x * 0.55 + dx * hBoost, Math.max(0.72, cur.y * 0.25 + 0.72), cur.z * 0.55 + dz * hBoost);
                com.secretfire.client.ClientNet.send(new KineticThrustPayload(dx, dz, fwd));
            }
        }
        this.secretfire$prevJumpPressed = jumpNow;
    }
}
