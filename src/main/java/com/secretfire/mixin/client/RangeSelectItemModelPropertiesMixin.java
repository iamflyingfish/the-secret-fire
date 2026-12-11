package com.secretfire.mixin.client;

import com.mojang.serialization.MapCodec;
import com.secretfire.client.EmberCompassAngleProperty;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperties;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperty;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Registers secretfire:ember_compass_angle into Minecraft 26.3's numeric item model properties.
 */
@Mixin(RangeSelectItemModelProperties.class)
public abstract class RangeSelectItemModelPropertiesMixin {
    @Shadow
    @Final
    private static ExtraCodecs.LateBoundIdMapper<Identifier, MapCodec<? extends RangeSelectItemModelProperty>> ID_MAPPER;

    @Inject(method = "bootstrap", at = @At("TAIL"))
    private static void secretfire$registerCustomNumericProperties(CallbackInfo ci) {
        ID_MAPPER.put(
                Identifier.fromNamespaceAndPath("secretfire", "ember_compass_angle"),
                EmberCompassAngleProperty.MAP_CODEC
        );
    }
}
