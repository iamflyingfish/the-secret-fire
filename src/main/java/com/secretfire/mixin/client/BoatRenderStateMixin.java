package com.secretfire.mixin.client;

import com.secretfire.client.VoxelBoatRenderHidden;
import net.minecraft.client.renderer.entity.state.BoatRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BoatRenderState.class)
public abstract class BoatRenderStateMixin implements VoxelBoatRenderHidden {
    @Unique
    private boolean secretfire$voxelHidden;

    @Override
    public boolean secretfire$isVoxelHidden() {
        return secretfire$voxelHidden;
    }

    @Override
    public void secretfire$setVoxelHidden(boolean hidden) {
        secretfire$voxelHidden = hidden;
    }
}
