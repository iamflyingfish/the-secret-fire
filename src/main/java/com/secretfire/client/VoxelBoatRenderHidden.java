package com.secretfire.client;

/**
 * Duck interface on BoatRenderState: set during render-state extraction when the boat carries a
 * voxel-form rider, so the boat renderer can skip drawing it. Vanilla always draws the vehicle the
 * local player sits in (it bypasses the culling check), so hiding has to happen in the renderer.
 */
public interface VoxelBoatRenderHidden {
    boolean secretfire$isVoxelHidden();

    void secretfire$setVoxelHidden(boolean hidden);
}
