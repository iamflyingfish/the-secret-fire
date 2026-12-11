package com.secretfire.mixin.client;

import com.mojang.serialization.MapCodec;
import com.secretfire.client.EmberLanternSpecialRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.renderer.special.SpecialModelRenderers;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Registers the live 3D inner flame SpecialModelRenderer for Seyyar Fener items.
 */
@Mixin(SpecialModelRenderers.class)
public abstract class SpecialModelRenderersMixin {
    @Shadow
    @Final
    private static ExtraCodecs.LateBoundIdMapper<Identifier, MapCodec<? extends SpecialModelRenderer.Unbaked<?>>> ID_MAPPER;

    @Inject(method = "bootstrap", at = @At("TAIL"))
    private static void secretfire$registerEmberLanternFlame(CallbackInfo ci) {
        ID_MAPPER.put(
                Identifier.fromNamespaceAndPath("secretfire", "ember_lantern_flame"),
                EmberLanternSpecialRenderer.Unbaked.MAP_CODEC
        );
    }
}
