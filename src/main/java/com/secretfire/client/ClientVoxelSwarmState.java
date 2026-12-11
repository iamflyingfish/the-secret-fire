package com.secretfire.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.secretfire.nativebridge.SecretFireBridge;
import com.secretfire.network.VoxelFormRequestPayload;
import com.secretfire.world.VoxelForms;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.io.InputStream;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;

/**
 * Client side of the voxel forms. Keeps one voxel swarm per player in a voxel form (yours and
 * other players'), samples each player's real skin onto the skin-accurate voxel layout from the
 * Rust core, and steps every swarm once per render frame.
 *
 * Forms (see {@link VoxelForms}): BODY, SWARM, CUBE, DISGUISED. A BODY/SWARM/CUBE player riding a
 * boat is drawn as a voxel boat (render mode {@link #MODE_BOAT}) and the real boat is hidden.
 */
public final class ClientVoxelSwarmState {
    public static final int MODE_NORMAL = VoxelForms.MODE_NORMAL;
    public static final int MODE_BODY = VoxelForms.MODE_BODY;
    public static final int MODE_SWARM = VoxelForms.MODE_SWARM;
    public static final int MODE_CUBE = VoxelForms.MODE_CUBE;
    public static final int MODE_DISGUISED = VoxelForms.MODE_DISGUISED;
    /** Render-only mode: voxel hull on a hidden real boat. */
    public static final int MODE_BOAT = 5;

    public static final int VOXEL_COUNT = 1632;
    public static final int CUBE_SLOTS = 1536;
    public static final int FLOATS_PER_VOXEL = 10;
    private static final int STEP_INPUTS = 16;
    private static final int MISSING_FRAMES_BEFORE_DROP = 120;

    /** One player's voxel form on this client. */
    public static final class Form {
        final int entityId;
        int mode;
        BlockState disguise = Blocks.OAK_LOG.defaultBlockState();
        BlockPos snapPos = BlockPos.ZERO;
        boolean swarmReady;
        boolean paletteReady;
        int renderMode;
        int count;
        int missingFrames;
        /** Seconds spent in the current disguise, and since its real-block visual went live. */
        float disguiseTime;
        float visualTime;
        BlockPos visualPos;
        boolean hideVoxels;
        double lightX;
        double lightY;
        double lightZ;
        final float[] packed = new float[VOXEL_COUNT * FLOATS_PER_VOXEL];

        Form(int entityId) {
            this.entityId = entityId;
        }

        public int entityId() { return entityId; }
        public int renderMode() { return renderMode; }
        public int count() { return hideVoxels ? 0 : count; }
        /** Voxels stepped this frame, even when hidden behind a real-block disguise visual. */
        public int rawCount() { return count; }
        public float[] packed() { return packed; }
        public double lightX() { return lightX; }
        public double lightY() { return lightY; }
        public double lightZ() { return lightZ; }
    }

    private static final Map<Integer, Form> FORMS = new HashMap<>();
    private static final float[] INPUT = new float[STEP_INPUTS];
    private static final int[] BLOCK_PALETTE_SCRATCH = new int[CUBE_SLOTS];
    private static int[] layoutUvs;
    private static long lastStepNanos = 0L;
    private static float elapsedSec = 0.0f;

    private ClientVoxelSwarmState() {}

    public static boolean isActive() {
        return !FORMS.isEmpty();
    }

    public static Collection<Form> forms() {
        return FORMS.values();
    }

    public static float getElapsedSec() {
        return elapsedSec;
    }

    /** The local player's form (MODE_NORMAL when none). */
    public static int getLocalMode() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) {
            return MODE_NORMAL;
        }
        Form form = FORMS.get(mc.player.getId());
        return form != null ? form.mode : MODE_NORMAL;
    }

    public static Form getLocalForm() {
        Minecraft mc = Minecraft.getInstance();
        return (mc == null || mc.player == null) ? null : FORMS.get(mc.player.getId());
    }

    public static void reset() {
        for (Integer id : FORMS.keySet()) {
            SecretFireBridge.voxelSwarmRemove(id);
        }
        FORMS.clear();
        ClientDisguiseVisuals.clearAll();
        lastStepNanos = 0L;
        elapsedSec = 0.0f;
    }

    /** Hides the normal player model of anyone currently drawn as voxels. */
    public static boolean shouldHideLocalPlayerModel(HumanoidRenderState state) {
        if (state instanceof AvatarRenderState avatar) {
            Form form = FORMS.get(avatar.id);
            return form != null && form.mode != MODE_NORMAL;
        }
        return false;
    }

    /** True for a boat carrying a voxel-form player: the rider's voxels draw the hull instead. */
    public static boolean isHiddenVoxelBoat(Entity entity) {
        if (!(entity instanceof AbstractBoat) || FORMS.isEmpty()) {
            return false;
        }
        Entity rider = entity.getFirstPassenger();
        if (!(rider instanceof Player)) {
            return false;
        }
        Form form = FORMS.get(rider.getId());
        return form != null && VoxelForms.allowsBoat(form.mode);
    }

    public static void onMorphKeyPressed(Minecraft mc, boolean shiftHeld) {
        if (mc == null || mc.player == null || mc.level == null) return;
        LocalPlayer player = mc.player;
        if (!SecretFireBridge.isVoxelSwarmAvailable()) {
            return;
        }
        int current = getLocalMode();
        boolean allowed = player.isCreative() || com.secretfire.config.SecretFireConfig.get().enableSurvivalVoxelMorph;
        if (!allowed && current == MODE_NORMAL) {
            return;
        }
        int next = (!allowed || shiftHeld) ? MODE_NORMAL : VoxelForms.nextMode(current);
        if (next == current) {
            return;
        }
        BlockState disguise = next == MODE_DISGUISED ? resolveTargetBlockState(mc, player) : Blocks.AIR.defaultBlockState();
        int stateId = next == MODE_DISGUISED ? Block.getId(disguise) : 0;
        applyForm(mc, player.getId(), next, stateId);
        com.secretfire.client.ClientNet.send(new VoxelFormRequestPayload(next, stateId));

        var sound = switch (next) {
            case MODE_BODY -> SoundEvents.SAND_BREAK;
            case MODE_SWARM -> SoundEvents.AMETHYST_CLUSTER_BREAK;
            case MODE_CUBE -> SoundEvents.WOOD_PLACE;
            case MODE_DISGUISED -> SoundEvents.AMETHYST_CLUSTER_PLACE;
            default -> SoundEvents.AMETHYST_BLOCK_CHIME;
        };
        mc.getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.1f));
    }

    /** Server sync: a player's form changed (also echoes our own requests). */
    public static void applySync(Minecraft mc, int entityId, int mode, int blockStateId) {
        applyForm(mc, entityId, mode, blockStateId);
    }

    public static void onImpact(int entityId, float strength) {
        if (FORMS.containsKey(entityId)) {
            SecretFireBridge.voxelSwarmImpact(entityId, strength);
        }
    }

    private static void applyForm(Minecraft mc, int entityId, int mode, int blockStateId) {
        Entity entity = mc != null && mc.level != null ? mc.level.getEntity(entityId) : null;
        if (entity != null) {
            VoxelForms.set(entity.getUUID(), mode);
            entity.refreshDimensions();
        }
        if (mode <= MODE_NORMAL || mode >= VoxelForms.MODE_COUNT) {
            Form removed = FORMS.remove(entityId);
            if (removed != null) {
                clearDisguiseVisual(removed);
                SecretFireBridge.voxelSwarmRemove(entityId);
            }
            return;
        }
        Form form = FORMS.computeIfAbsent(entityId, Form::new);
        boolean disguiseChanged = mode == MODE_DISGUISED
                && (form.mode != MODE_DISGUISED || Block.getId(form.disguise) != blockStateId);
        if (mode != MODE_DISGUISED || disguiseChanged) {
            clearDisguiseVisual(form);
            form.disguiseTime = 0.0f;
        }
        form.mode = mode;
        if (mode == MODE_DISGUISED) {
            BlockState state = Block.stateById(blockStateId);
            form.disguise = (state == null || state.isAir()) ? Blocks.OAK_LOG.defaultBlockState() : state;
            if (disguiseChanged) {
                form.paletteReady = false;
            }
        }
    }

    /** Steps every swarm once per render frame. */
    public static void stepFrame(Minecraft mc) {
        if (FORMS.isEmpty() || mc == null || mc.level == null) {
            return;
        }
        long now = System.nanoTime();
        float dt = lastStepNanos == 0L ? 0.016f : Mth.clamp((now - lastStepNanos) / 1_000_000_000.0f, 0.001f, 0.05f);
        lastStepNanos = now;
        elapsedSec += dt;
        float pt = Mth.clamp(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false), 0.0f, 1.0f);

        Iterator<Form> it = FORMS.values().iterator();
        while (it.hasNext()) {
            Form form = it.next();
            Entity entity = mc.level.getEntity(form.entityId);
            if (!(entity instanceof AbstractClientPlayer player) || !player.isAlive()) {
                form.count = 0;
                if (++form.missingFrames > MISSING_FRAMES_BEFORE_DROP) {
                    clearDisguiseVisual(form);
                    SecretFireBridge.voxelSwarmRemove(form.entityId);
                    it.remove();
                }
                continue;
            }
            form.missingFrames = 0;
            Vec3 pos = player.getPosition(pt);
            if (!form.swarmReady) {
                SecretFireBridge.voxelSwarmInit(form.entityId, (float) pos.x, (float) pos.y, (float) pos.z,
                        buildSkinColors(mc, player));
                form.swarmReady = true;
            }
            if (form.mode == MODE_DISGUISED) {
                BlockPos cell = player.blockPosition();
                if (!cell.equals(form.snapPos)) {
                    // Moved to another cell: reassemble there before the real-block visual returns.
                    clearDisguiseVisual(form);
                    form.disguiseTime = 0.0f;
                }
                form.snapPos = cell;
                if (!form.paletteReady) {
                    buildBlockPalette(mc, form.disguise, form.snapPos, BLOCK_PALETTE_SCRATCH);
                    SecretFireBridge.voxelSwarmSetBlockPalette(form.entityId, BLOCK_PALETTE_SCRATCH);
                    form.paletteReady = true;
                }
                updateDisguiseVisual(form, dt);
            }

            Entity vehicle = player.getVehicle();
            int renderMode = form.mode;
            if (vehicle instanceof AbstractBoat && VoxelForms.allowsBoat(form.mode)) {
                renderMode = MODE_BOAT;
            }

            float bodyYaw = Mth.rotLerp(pt, player.yBodyRotO, player.yBodyRot);
            float headYaw = Mth.rotLerp(pt, player.yHeadRotO, player.yHeadRot);
            INPUT[0] = renderMode;
            INPUT[1] = dt;
            INPUT[2] = elapsedSec;
            INPUT[3] = (float) pos.x;
            INPUT[4] = (float) pos.y;
            INPUT[5] = (float) pos.z;
            INPUT[6] = (float) Math.toRadians(bodyYaw);
            INPUT[7] = (float) Math.toRadians(Mth.wrapDegrees(headYaw - bodyYaw));
            INPUT[8] = (float) Math.toRadians(player.getViewXRot(pt));
            INPUT[9] = player.walkAnimation.position(pt);
            INPUT[10] = player.walkAnimation.speed(pt);
            INPUT[11] = (player.getPose() == Pose.SWIMMING && !player.isInWater()) ? 1.0f : 0.0f;
            INPUT[12] = form.snapPos.getX() + 0.5f;
            INPUT[13] = form.snapPos.getY();
            INPUT[14] = form.snapPos.getZ() + 0.5f;
            INPUT[15] = (float) pos.y;
            if (renderMode == MODE_BOAT) {
                Vec3 boatPos = vehicle.getPosition(pt);
                INPUT[6] = (float) Math.toRadians(Mth.rotLerp(pt, vehicle.yRotO, vehicle.getYRot()));
                INPUT[12] = (float) boatPos.x;
                INPUT[13] = (float) boatPos.y;
                INPUT[14] = (float) boatPos.z;
                INPUT[15] = (float) boatPos.y;
            }
            form.renderMode = renderMode;
            form.lightX = pos.x;
            form.lightY = pos.y + 0.55;
            form.lightZ = pos.z;
            form.count = SecretFireBridge.voxelSwarmStep(form.entityId, INPUT, form.packed);
        }
    }

    /** Seconds the voxels need to settle onto the block before the real-block visual takes over. */
    private static final float DISGUISE_SETTLE_SEC = 0.7f;
    /** Voxels keep drawing briefly after the visual goes live so the chunk rebuild never shows a gap. */
    private static final float VISUAL_OVERLAP_SEC = 0.2f;

    private static void updateDisguiseVisual(Form form, float dt) {
        form.disguiseTime += dt;
        if (!ClientDisguiseVisuals.isSupported() || form.disguiseTime < DISGUISE_SETTLE_SEC) {
            form.hideVoxels = false;
            return;
        }
        if (form.visualPos == null) {
            form.visualPos = form.snapPos;
            form.visualTime = 0.0f;
            ClientDisguiseVisuals.put(form.visualPos, form.disguise);
        }
        form.visualTime += dt;
        form.hideVoxels = form.visualTime >= VISUAL_OVERLAP_SEC;
    }

    private static void clearDisguiseVisual(Form form) {
        if (form.visualPos != null) {
            ClientDisguiseVisuals.remove(form.visualPos);
            form.visualPos = null;
        }
        form.hideVoxels = false;
        form.visualTime = 0.0f;
    }

    public static Component getStatusLabel() {
        Form form = getLocalForm();
        if (form == null) {
            return Component.empty();
        }
        if (form.renderMode == MODE_BOAT) {
            return Component.translatable("hud.secretfire.voxel_swarm.boat");
        }
        return switch (form.mode) {
            case MODE_BODY -> Component.translatable("hud.secretfire.voxel_swarm.body");
            case MODE_SWARM -> Component.translatable("hud.secretfire.voxel_swarm.swarm");
            case MODE_CUBE -> Component.translatable("hud.secretfire.voxel_swarm.cube");
            case MODE_DISGUISED -> Component.translatable(
                    "hud.secretfire.voxel_swarm.disguised",
                    form.disguise.getBlock().getName()
            );
            default -> Component.empty();
        };
    }

    private static boolean isFullDisguiseBlock(Minecraft mc, BlockPos pos, BlockState state) {
        if (state == null || state.isAir() || mc.level == null) {
            return false;
        }
        return state.isCollisionShapeFullBlock(mc.level, pos) && state.isSolidRender();
    }

    private static BlockState resolveTargetBlockState(Minecraft mc, LocalPlayer player) {
        HitResult hit = mc.hitResult;
        if (hit instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK && mc.level != null) {
            BlockPos hitPos = bhr.getBlockPos();
            BlockState looked = mc.level.getBlockState(hitPos);
            if (isFullDisguiseBlock(mc, hitPos, looked)) {
                return looked;
            }
            // Looking at grass/flowers/snow on top of a solid block -> disguise as the solid block beneath it
            BlockPos underHit = hitPos.below();
            BlockState underLooked = mc.level.getBlockState(underHit);
            if (isFullDisguiseBlock(mc, underHit, underLooked)) {
                return underLooked;
            }
        }
        for (ItemStack held : new ItemStack[]{player.getMainHandItem(), player.getOffhandItem()}) {
            if (held.getItem() instanceof BlockItem bi) {
                BlockState s = bi.getBlock().defaultBlockState();
                if (isFullDisguiseBlock(mc, player.blockPosition(), s)) {
                    return s;
                }
            }
        }
        if (mc.level != null) {
            BlockPos feetBelow = player.blockPosition().below();
            BlockState below = mc.level.getBlockState(feetBelow);
            if (isFullDisguiseBlock(mc, feetBelow, below)) {
                return below;
            }
        }
        return Blocks.OAK_LOG.defaultBlockState();
    }

    /**
     * Samples the player's real skin onto every voxel using the Rust layout's skin UVs
     * (64x64 layout; legacy 64x32 skins reuse the right limbs for the left ones). Second-layer
     * pixels (hat, jacket, sleeves, trousers) win when opaque. Returns an empty array when the
     * skin is not available, so the core falls back to plain hair/shirt/trouser colours.
     */
    private static int[] buildSkinColors(Minecraft mc, AbstractClientPlayer player) {
        if (layoutUvs == null) {
            int[] uvs = new int[VOXEL_COUNT * 4];
            if (SecretFireBridge.voxelSwarmLayout(uvs) != VOXEL_COUNT) {
                return new int[0];
            }
            layoutUvs = uvs;
        }
        NativeImage img = null;
        boolean ownsImage = false;
        try {
            Identifier skinPath = player.getSkin().body().texturePath();
            AbstractTexture tex = mc.getTextureManager().getTexture(skinPath);
            if (tex instanceof DynamicTexture dt && dt.getPixels() != null) {
                img = dt.getPixels();
            } else {
                Optional<Resource> res = mc.getResourceManager().getResource(skinPath);
                if (res.isPresent()) {
                    try (InputStream is = res.get().open()) {
                        img = NativeImage.read(is);
                        ownsImage = true;
                    }
                }
            }
            if (img == null || img.getWidth() < 64 || img.getHeight() < 32) {
                return new int[0];
            }
            boolean modern = img.getHeight() >= 64;
            int[] out = new int[VOXEL_COUNT];
            for (int i = 0; i < VOXEL_COUNT; i++) {
                int u = layoutUvs[i * 4];
                int v = layoutUvs[i * 4 + 1];
                int ou = u + layoutUvs[i * 4 + 2];
                int ov = v + layoutUvs[i * 4 + 3];
                if (!modern && v >= 32) {
                    // Legacy skin: left arm/leg copy the right ones; only the hat layer exists.
                    u = u >= 32 ? u + 8 : u - 16;
                    v -= 32;
                }
                boolean overlay = modern || v < 16;
                if (!modern && v >= 16) {
                    overlay = false;
                }
                out[i] = sampleSkinTexel(img, u, v, ou, ov, overlay);
            }
            return out;
        } catch (Throwable ignored) {
            return new int[0];
        } finally {
            if (ownsImage && img != null) {
                img.close();
            }
        }
    }

    private static int sampleSkinTexel(NativeImage img, int u, int v, int ou, int ov, boolean useOverlay) {
        int w = img.getWidth();
        int h = img.getHeight();
        if (useOverlay && ou >= 0 && ou < w && ov >= 0 && ov < h) {
            int over = img.getPixel(ou, ov);
            if (((over >>> 24) & 0xFF) >= 128) {
                return over & 0xFFFFFF;
            }
        }
        int base = img.getPixel(Mth.clamp(u, 0, w - 1), Mth.clamp(v, 0, h - 1));
        if (((base >>> 24) & 0xFF) < 64) {
            // Slim (3 px) arms leave the 4th column transparent: borrow the neighbouring texel.
            base = img.getPixel(Mth.clamp(u - 1, 0, w - 1), Mth.clamp(v, 0, h - 1));
        }
        return base & 0xFFFFFF;
    }

    private static int mixHash(int x) {
        x ^= (x >>> 16);
        x *= 0x7FEB352D;
        x ^= (x >>> 15);
        x *= 0x846CA68B;
        x ^= (x >>> 16);
        return x & 0x7FFFFFFF;
    }

    /**
     * Samples the target block's ACTUAL 16x16 per-face PNG textures (top, bottom, N/S/E/W + biome tint)
     * directly onto the exact 6-face x 16x16 = 1536 voxel grid so Disguised mode is pixel-for-pixel
     * indistinguishable from real Minecraft & Planet 9 blocks.
     */
    private static void buildBlockPalette(Minecraft mc, BlockState state, BlockPos pos, int[] out) {
        int tintRgb = resolveBlockTintRgb(mc, state, pos);
        float tr = ((tintRgb >> 16) & 0xFF) / 255.0f;
        float tg = ((tintRgb >> 8) & 0xFF) / 255.0f;
        float tb = (tintRgb & 0xFF) / 255.0f;

        Identifier blockKey = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String ns = blockKey != null ? blockKey.getNamespace() : "minecraft";
        String path = blockKey != null ? blockKey.getPath() : "oak_log";
        boolean isGrass = state.is(Blocks.GRASS_BLOCK);
        boolean isDirtBottom = isGrass || state.is(Blocks.PODZOL) || state.is(Blocks.MYCELIUM);
        boolean isNetherrackBottom = state.is(Blocks.CRIMSON_NYLIUM) || state.is(Blocks.WARPED_NYLIUM);

        // Determine pillar axis if block has AXIS property (logs, deepslate, basalt, etc.)
        Direction.Axis axis = state.hasProperty(BlockStateProperties.AXIS)
                ? state.getValue(BlockStateProperties.AXIS)
                : Direction.Axis.Y;
        Direction facing = state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                ? state.getValue(BlockStateProperties.HORIZONTAL_FACING)
                : Direction.NORTH;

        NativeImage particleImg = loadParticleFallbackImage(mc, state);
        NativeImage topImg = loadFirstExistingTexture(mc, ns,
                path + "_top", path + "_end", path + "_up");
        NativeImage bottomImg = loadFirstExistingTexture(mc, ns,
                isDirtBottom ? "dirt" : (isNetherrackBottom ? "netherrack" : path + "_bottom"),
                path + "_end", path + "_top");
        NativeImage sideImg = loadFirstExistingTexture(mc, ns,
                path + "_side", path);
        NativeImage frontImg = loadFirstExistingTexture(mc, ns,
                path + "_front", path + "_front_on");
        NativeImage grassOverlay = isGrass ? loadFirstExistingTexture(mc, "minecraft", "grass_block_side_overlay") : null;

        int frontFace = switch (facing) {
            case SOUTH -> 2;
            case NORTH -> 3;
            case EAST -> 4;
            case WEST -> 5;
            default -> 3;
        };

        try {
            // Face order matches rust-core/src/voxel_swarm.rs:
            // 0=+Y(TOP), 1=-Y(BOTTOM), 2=+Z(SOUTH), 3=-Z(NORTH), 4=+X(EAST), 5=-X(WEST)
            for (int face = 0; face < 6; face++) {
                boolean isEndCap = (axis == Direction.Axis.Y && (face == 0 || face == 1))
                        || (axis == Direction.Axis.Z && (face == 2 || face == 3))
                        || (axis == Direction.Axis.X && (face == 4 || face == 5));
                boolean rotateSideUv = (axis == Direction.Axis.X && (face == 0 || face == 1 || face == 2 || face == 3))
                        || (axis == Direction.Axis.Z && (face == 4 || face == 5));
                NativeImage faceImg;
                if (face == frontFace && frontImg != null && !isEndCap) {
                    faceImg = frontImg;
                } else if (face == 0 && !isEndCap) {
                    faceImg = sideImg != null ? sideImg : particleImg;
                } else if (isEndCap) {
                    if (face == 1 && bottomImg != null) faceImg = bottomImg;
                    else if (topImg != null) faceImg = topImg;
                    else if (sideImg != null) faceImg = sideImg;
                    else faceImg = particleImg;
                } else {
                    faceImg = sideImg != null ? sideImg : (topImg != null ? topImg : particleImg);
                }

                boolean applyTint = isGrass ? (face == 0) : (tintRgb != 0xFFFFFF);
                boolean applyGrassOverlay = isGrass && face >= 2 && grassOverlay != null;

                if (faceImg != null) {
                    int w = Math.max(1, faceImg.getWidth());
                    int frameH = Math.min(w, Math.max(1, faceImg.getHeight()));
                    int ow = applyGrassOverlay ? Math.max(1, grassOverlay.getWidth()) : 1;
                    int oh = applyGrassOverlay ? Math.min(ow, Math.max(1, grassOverlay.getHeight())) : 1;

                    // Precompute darkened average of opaque pixels so translucent cutouts (leaves, etc.) never render pure black
                    long sumR = 0L, sumG = 0L, sumB = 0L, opaqueCount = 0L;
                    for (int py0 = 0; py0 < frameH; py0++) {
                        for (int px0 = 0; px0 < w; px0++) {
                            int p = faceImg.getPixel(px0, py0);
                            if (((p >>> 24) & 0xFF) >= 128) {
                                sumR += (p >> 16) & 0xFF;
                                sumG += (p >> 8) & 0xFF;
                                sumB += p & 0xFF;
                                opaqueCount++;
                            }
                        }
                    }
                    int fillR = opaqueCount > 0L ? (int) ((sumR / opaqueCount) * 55 / 100) : 48;
                    int fillG = opaqueCount > 0L ? (int) ((sumG / opaqueCount) * 55 / 100) : 52;
                    int fillB = opaqueCount > 0L ? (int) ((sumB / opaqueCount) * 55 / 100) : 48;

                    for (int local = 0; local < 256; local++) {
                        int tx = local % 16;
                        int ty = local / 16;
                        int stx = rotateSideUv ? ty : tx;
                        int sty = rotateSideUv ? tx : ty;
                        int px = Mth.clamp((stx * w) / 16, 0, w - 1);
                        int py = Mth.clamp((sty * frameH) / 16, 0, frameH - 1);
                        int argb = faceImg.getPixel(px, py);

                        int r, g, b;
                        if (((argb >>> 24) & 0xFF) < 128) {
                            r = fillR;
                            g = fillG;
                            b = fillB;
                        } else {
                            r = (argb >> 16) & 0xFF;
                            g = (argb >> 8) & 0xFF;
                            b = argb & 0xFF;
                        }

                        if (applyTint) {
                            r = Mth.clamp(Math.round(r * tr), 0, 255);
                            g = Mth.clamp(Math.round(g * tg), 0, 255);
                            b = Mth.clamp(Math.round(b * tb), 0, 255);
                        } else if (applyGrassOverlay) {
                            int ov = grassOverlay.getPixel(Mth.clamp((tx * ow) / 16, 0, ow - 1), Mth.clamp((ty * oh) / 16, 0, oh - 1));
                            if (((ov >>> 24) & 0xFF) >= 128) {
                                r = Mth.clamp(Math.round(((ov >> 16) & 0xFF) * tr), 0, 255);
                                g = Mth.clamp(Math.round(((ov >> 8) & 0xFF) * tg), 0, 255);
                                b = Mth.clamp(Math.round((ov & 0xFF) * tb), 0, 255);
                            }
                        }
                        out[face * 256 + local] = (r << 16) | (g << 8) | b;
                    }
                } else {
                    int baseCol = (mc.level != null ? state.getMapColor(mc.level, pos).col : state.getMapColor(null, BlockPos.ZERO).col);
                    if (baseCol == 0) baseCol = 0x4A4E5A;
                    for (int local = 0; local < 256; local++) {
                        out[face * 256 + local] = jitterRgb(baseCol, (face * 256 + local) * 43 + 13, 18);
                    }
                }
            }
        } finally {
            if (particleImg != null) particleImg.close();
            if (topImg != null) topImg.close();
            if (bottomImg != null) bottomImg.close();
            if (sideImg != null) sideImg.close();
            if (frontImg != null) frontImg.close();
            if (grassOverlay != null) grassOverlay.close();
        }
    }

    private static NativeImage loadFirstExistingTexture(Minecraft mc, String namespace, String... blockTextureNames) {
        for (String name : blockTextureNames) {
            if (name == null || name.isEmpty()) continue;
            Identifier pngId = Identifier.fromNamespaceAndPath(namespace, "textures/block/" + name + ".png");
            Optional<Resource> resOpt = mc.getResourceManager().getResource(pngId);
            if (resOpt.isPresent()) {
                try (InputStream is = resOpt.get().open()) {
                    return NativeImage.read(is);
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static NativeImage loadParticleFallbackImage(Minecraft mc, BlockState state) {
        try {
            TextureAtlasSprite sprite = resolveBlockSprite(mc, state);
            if (sprite != null && sprite.contents() != null) {
                Identifier spriteName = sprite.contents().name();
                Identifier pngId = Identifier.fromNamespaceAndPath(
                        spriteName.getNamespace(),
                        "textures/" + spriteName.getPath() + ".png"
                );
                Optional<Resource> resOpt = mc.getResourceManager().getResource(pngId);
                if (resOpt.isPresent()) {
                    try (InputStream is = resOpt.get().open()) {
                        return NativeImage.read(is);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static TextureAtlasSprite resolveBlockSprite(Minecraft mc, BlockState state) {
        var modelManager = mc.getModelManager();
        if (modelManager == null || modelManager.getBlockStateModelSet() == null) {
            return null;
        }
        var mat = modelManager.getBlockStateModelSet().getParticleMaterial(state);
        return mat != null ? mat.sprite() : null;
    }

    private static int resolveBlockTintRgb(Minecraft mc, BlockState state, BlockPos pos) {
        if (mc.level == null || mc.getBlockColors() == null || !mc.level.isLoaded(pos)) {
            return 0xFFFFFF;
        }
        BlockTintSource src = mc.getBlockColors().getTintSource(state, 0);
        if (src != null) {
            int col = src.colorInWorld(state, mc.level, pos) & 0xFFFFFF;
            if (col != 0xFFFFFF || !state.is(Blocks.GRASS_BLOCK)) {
                return col;
            }
        }
        if (state.is(Blocks.GRASS_BLOCK)) {
            return net.minecraft.client.renderer.BiomeColors.getAverageGrassColor(mc.level, pos) & 0xFFFFFF;
        }
        return 0xFFFFFF;
    }

    private static int jitterRgb(int rgb, int seed, int spread) {
        int h = seed * 0x45D9F3B;
        h ^= (h >>> 16);
        int delta = (h % (spread * 2 + 1)) - spread;
        int r = Mth.clamp(((rgb >> 16) & 0xFF) + delta, 8, 248);
        int g = Mth.clamp(((rgb >> 8) & 0xFF) + delta, 8, 248);
        int b = Mth.clamp((rgb & 0xFF) + delta, 8, 248);
        return (r << 16) | (g << 8) | b;
    }
}
