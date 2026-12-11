package com.secretfire.nativebridge;

/**
 * Headless check of the voxel form JNI bridge. The physics itself is covered by the Rust tests in
 * rust-core/src/voxel_swarm.rs; this only verifies the Java <-> native contract. Voxel forms need
 * the native core, so the check is skipped when it is not loaded.
 */
public final class VoxelSwarmTest {
    private static final int VOXEL_COUNT = 1632;
    private static final int FLOATS_PER_VOXEL = 10;
    private static final int STEP_INPUTS = 16;

    private VoxelSwarmTest() {}

    public static void main(String[] args) {
        NativeLoader.load();
        verify();
        System.out.println("VoxelSwarmTest: ALL CHECKS PASSED");
    }

    public static void verify() {
        if (!SecretFireBridge.isVoxelSwarmAvailable()) {
            System.out.println("VoxelSwarmTest: native core unavailable, voxel bridge check skipped");
            return;
        }
        int[] uvs = new int[VOXEL_COUNT * 4];
        check(SecretFireBridge.voxelSwarmLayout(uvs) == VOXEL_COUNT, "layout must cover 1632 voxels");

        int id = 777;
        SecretFireBridge.voxelSwarmInit(id, 0.0f, 64.0f, 0.0f, new int[0]);
        float[] in = new float[STEP_INPUTS];
        in[0] = 1.0f;      // BODY
        in[1] = 0.016f;    // dt
        in[4] = 64.0f;     // player y
        in[15] = 64.0f;    // ground y
        float[] out = new float[VOXEL_COUNT * FLOATS_PER_VOXEL];
        int n = 0;
        for (int f = 0; f < 120; f++) {
            in[2] = f * 0.016f;
            n = SecretFireBridge.voxelSwarmStep(id, in, out);
        }
        check(n == VOXEL_COUNT, "step must return 1632, got " + n);
        in[1] = Float.NaN;
        check(SecretFireBridge.voxelSwarmStep(id, in, out) == 0, "NaN input must return 0");
        SecretFireBridge.voxelSwarmRemove(id);
        in[1] = 0.016f;
        check(SecretFireBridge.voxelSwarmStep(id, in, out) == 0, "removed swarm must return 0");
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError("VoxelSwarmTest failed: " + message);
        }
    }
}
