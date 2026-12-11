package com.secretfire.mixin.client;

import com.secretfire.client.ClientFireTracker;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

/**
 * Prevents vanilla turquoise Soul Fire faces from being baked into chunk meshes
 * under both Vanilla and Fabric Indigo renderers whenever a fire is tracked as active,
 * and meshes settled voxel disguises as real blocks.
 */
@Mixin(SectionCompiler.class)
public abstract class SectionCompilerMixin {

    // WrapOperation instead of @Redirect so Sodium-style or other meshing mods can chain on the same call.
    @WrapOperation(
            method = "compile",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"
            )
    )
    private BlockState secretfire$hideActiveSoulFire(RenderSectionRegion region, BlockPos pos, Operation<BlockState> original) {
        // A settled voxel disguise is meshed as the real block (client-only, see ClientDisguiseVisuals).
        BlockState disguise = com.secretfire.client.ClientDisguiseVisuals.get(pos);
        if (disguise != null) {
            return disguise;
        }
        BlockState state = original.call(region, pos);
        if (ClientFireTracker.shouldHideVanillaSoulFire(region, pos, state)) {
            return Blocks.AIR.defaultBlockState();
        }
        return state;
    }
}
