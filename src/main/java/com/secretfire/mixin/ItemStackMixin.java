package com.secretfire.mixin;

import com.secretfire.item.SecretFireItems;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

/**
 * Ensures the Arc Cutter (secretfire:thermic_cutter) never drops below 1 remaining durability
 * or shatters completely, preventing soft-locks against armored targets in Planet 9.
 */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {

    @Inject(method = "applyDamage", at = @At("HEAD"), cancellable = true)
    private void secretfire$preventArcCutterBreak(
            int newDamage,
            ServerPlayer player,
            Consumer<ItemStack> onBreak,
            CallbackInfo ci
    ) {
        ItemStack self = (ItemStack) (Object) this;
        if (self.is(SecretFireItems.THERMIC_CUTTER) && self.isDamageableItem()) {
            int maxSafeDamage = Math.max(0, self.getMaxDamage() - 1);
            if (newDamage >= maxSafeDamage) {
                self.setDamageValue(maxSafeDamage);
                ci.cancel();
            }
        }
    }
}
