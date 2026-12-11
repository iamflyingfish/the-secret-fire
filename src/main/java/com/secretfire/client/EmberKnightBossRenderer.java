package com.secretfire.client;

import com.geckolib.renderer.GeoEntityRenderer;
import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.GeoRenderer;
import com.geckolib.renderer.base.RenderPassInfo;
import com.geckolib.renderer.layer.GeoRenderLayer;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.secretfire.client.compat.IrisCompat;
import com.secretfire.client.compat.NormalBiasVertexConsumer;
import com.secretfire.client.gfx.GfxBridge;
import com.secretfire.entity.EmberKnightBossEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * GeckoLib 5.5.7 renderer for Eldur and Eski Nobetci ("obsidian_colossus"), driven by {@link EntityKeyframeAnimator}:
 * - Hierarchical bone tree ({@code root -> pelvis -> waist -> chest -> arm_right -> forearm_right -> cleaver_grip},
 *   {@code arm_left -> forearm_left -> whip_handle}) with {@link EntityKeyframeAnimator.KeyframeClip} evaluation,
 *   directional easing ({@code EASE_OUT_BACK}, {@code EASE_IN_EXPO}, {@code EASE_IN_CUBIC}, {@code EASE_IN_OUT}),
 *   chain follow-through lag during walking, and smooth {@code rotLerp} body-follows-head turn lag.
 * - 3-phase attack choreography (Telegraph -> Strike -> Recovery) for Heavy Ground Slam (16t -> 4t -> 12t),
 *   Horizontal Cleave & Lunge, and Meltdown / Rage Burst, plus 3-tick Hit-Stop pose freeze.
 */
public class EmberKnightBossRenderer<T extends EmberKnightBossEntity>
        extends GeoEntityRenderer<T, LivingEntityRenderState> {

    private static final Identifier GLOWMASK_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/entity/kor_zirhi_glowmask.png");

    private static final GfxBridge.GfxPipeline BOSS_ASH_DISSOLVE_PIPELINE = GfxBridge.pipeline(
                    Identifier.fromNamespaceAndPath("secretfire", "pipeline/boss_ash_dissolve"))
            .vertexShader(Identifier.fromNamespaceAndPath("secretfire", "core/boss_ash_dissolve"))
            .fragmentShader(Identifier.fromNamespaceAndPath("secretfire", "core/boss_ash_dissolve"))
            .projection()
            .dynamicTransforms()
            .fog()
            .lighting()
            .sampler0()
            .sampler1()
            .sampler2()
            .vertexFormat(DefaultVertexFormat.ENTITY)
            .topology(GfxBridge.Topology.QUADS)
            .depthDefault()
            .blend(GfxBridge.BlendMode.DEFAULT)
            .cull(false)
            .build();

    private static final Map<Identifier, RenderType> DISSOLVE_RENDER_TYPES = new ConcurrentHashMap<>();
    private static final Map<Integer, ColossusRigState> RIG_STATES = new ConcurrentHashMap<>();
    private static final Map<Integer, Long> LAST_BLADE_SPARK_TICK = new ConcurrentHashMap<>();

    private static final List<String> CLEAVER_ARM_CHAIN = List.of(
            "pelvis", "waist", "chest", "arm_right", "forearm_right", "cleaver_grip"
    );
    private static final List<String> WHIP_ARM_CHAIN = List.of(
            "pelvis", "waist", "chest", "arm_left", "forearm_left", "whip_handle"
    );

    private static final EntityKeyframeAnimator.BoneHierarchy ELDUR_HIERARCHY =
            EntityKeyframeAnimator.BoneHierarchy.builder()
                    .addRoot("root", 0.0f, 0.0f, 0.0f)
                    .addBone("pelvis", "root", 0.0f, 16.0f, 0.0f)
                    .addBone("waist", "pelvis", 0.0f, 5.0f, 0.0f)
                    .addBone("chest", "waist", 0.0f, 6.0f, 0.0f)
                    .addBone("head", "chest", 0.0f, 9.0f, 0.0f)
                    .addBone("core_heart", "chest", 0.0f, 4.0f, 0.0f)
                    .addBone("rib_left", "chest", 4.0f, 4.0f, 0.0f)
                    .addBone("rib_right", "chest", -4.0f, 4.0f, 0.0f)
                    .addBone("arm_right", "chest", -8.0f, 7.0f, 0.0f)
                    .addBone("forearm_right", "arm_right", 0.0f, -8.0f, 0.0f)
                    .addBone("cleaver_grip", "forearm_right", 0.0f, -7.0f, 0.0f)
                    .addBone("arm_left", "chest", 8.0f, 7.0f, 0.0f)
                    .addBone("forearm_left", "arm_left", 0.0f, -8.0f, 0.0f)
                    .addBone("whip_handle", "forearm_left", 0.0f, -7.0f, 0.0f)
                    .build();

    /** Ambient heavy armor breathing sway (2.8s seamless Catmull-Rom cycle). */
    private static final EntityKeyframeAnimator.KeyframeClip CLIP_HEAVY_BREATHING =
            EntityKeyframeAnimator.KeyframeClip.builder(2.8f)
                    .loop(true)
                    .catmullRom()
                    .posCatmull("pelvis", 0.0f, 0.0f, 0.0f, 0.0f)
                    .posCatmull("pelvis", 1.4f, 0.0f, -0.22f, 0.0f)
                    .posCatmull("pelvis", 2.8f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 0.0f, 0.86f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 1.4f, -1.43f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 2.8f, 0.86f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.0f, 1.83f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 1.4f, -2.58f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 2.8f, 1.83f, 0.0f, 0.0f)
                    .rotCatmullDeg("head", 0.0f, -1.15f, 0.0f, 0.0f)
                    .rotCatmullDeg("head", 1.4f, 1.38f, 0.0f, 0.0f)
                    .rotCatmullDeg("head", 2.8f, -1.15f, 0.0f, 0.0f)
                    .posCatmull("rib_left", 0.0f, 0.0f, 0.0f, 0.0f)
                    .posCatmull("rib_left", 1.4f, 0.14f, 0.0f, -0.04f)
                    .posCatmull("rib_left", 2.8f, 0.0f, 0.0f, 0.0f)
                    .posCatmull("rib_right", 0.0f, 0.0f, 0.0f, 0.0f)
                    .posCatmull("rib_right", 1.4f, -0.14f, 0.0f, -0.04f)
                    .posCatmull("rib_right", 2.8f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.0f, 0.86f, 0.0f, 0.69f)
                    .rotCatmullDeg("arm_right", 1.45f, -1.60f, 0.0f, -1.60f)
                    .rotCatmullDeg("arm_right", 2.8f, 0.86f, 0.0f, 0.69f)
                    .rotCatmullDeg("forearm_right", 0.0f, 0.69f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 1.65f, -1.38f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 2.8f, 0.69f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.0f, 0.57f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 1.85f, -1.26f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 2.8f, 0.57f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_left", 0.0f, 0.86f, 0.0f, -0.69f)
                    .rotCatmullDeg("arm_left", 1.45f, -1.38f, 0.0f, 1.38f)
                    .rotCatmullDeg("arm_left", 2.8f, 0.86f, 0.0f, -0.69f)
                    .build();

    /** Heavy armored stride weight-shift, sagittal leg-knee-boot flex & shoulder-weapon lag (normalized 0..1). */
    private static final EntityKeyframeAnimator.KeyframeClip CLIP_HEAVY_WALK_SWAY =
            EntityKeyframeAnimator.KeyframeClip.builder(1.0f)
                    .loop(true)
                    .catmullRom()
                    .posCatmull("pelvis", 0.00f, 0.0f, 0.15f, 0.0f)
                    .posCatmull("pelvis", 0.25f, 0.0f, -0.55f, 0.0f)
                    .posCatmull("pelvis", 0.50f, 0.0f, 0.15f, 0.0f)
                    .posCatmull("pelvis", 0.75f, 0.0f, -0.55f, 0.0f)
                    .posCatmull("pelvis", 1.00f, 0.0f, 0.15f, 0.0f)
                    .rotCatmullDeg("pelvis", 0.00f, 0.0f, 1.7f, 2.6f)
                    .rotCatmullDeg("pelvis", 0.50f, 0.0f, -1.7f, -2.6f)
                    .rotCatmullDeg("pelvis", 1.00f, 0.0f, 1.7f, 2.6f)
                    .rotCatmullDeg("leg_left", 0.00f, 11.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("leg_left", 0.25f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("leg_left", 0.50f, -10.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("leg_left", 0.75f, 4.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("leg_left", 1.00f, 11.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("knee_left", 0.00f, -6.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("knee_left", 0.25f, -3.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("knee_left", 0.50f, -9.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("knee_left", 0.75f, -16.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("knee_left", 1.00f, -6.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("boot_left", 0.00f, -4.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("boot_left", 0.25f, 3.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("boot_left", 0.50f, 6.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("boot_left", 0.75f, 4.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("boot_left", 1.00f, -4.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("leg_right", 0.00f, -10.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("leg_right", 0.25f, 4.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("leg_right", 0.50f, 11.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("leg_right", 0.75f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("leg_right", 1.00f, -10.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("knee_right", 0.00f, -9.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("knee_right", 0.25f, -16.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("knee_right", 0.50f, -6.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("knee_right", 0.75f, -3.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("knee_right", 1.00f, -9.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("boot_right", 0.00f, 6.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("boot_right", 0.25f, 4.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("boot_right", 0.50f, -4.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("boot_right", 0.75f, 3.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("boot_right", 1.00f, 6.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 0.00f, -2.3f, -3.4f, -1.7f)
                    .rotCatmullDeg("waist", 0.50f, -2.3f, 3.4f, 1.7f)
                    .rotCatmullDeg("waist", 1.00f, -2.3f, -3.4f, -1.7f)
                    .rotCatmullDeg("chest", 0.00f, -3.4f, -5.7f, -2.3f)
                    .rotCatmullDeg("chest", 0.50f, -3.4f, 5.7f, 2.3f)
                    .rotCatmullDeg("chest", 1.00f, -3.4f, -5.7f, -2.3f)
                    .rotCatmullDeg("arm_right", 0.00f, 6.9f, 0.0f, -2.3f)
                    .rotCatmullDeg("arm_right", 0.50f, -5.7f, 0.0f, -3.4f)
                    .rotCatmullDeg("arm_right", 1.00f, 6.9f, 0.0f, -2.3f)
                    .rotCatmullDeg("forearm_right", 0.00f, 4.6f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 0.62f, -4.6f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 1.00f, 4.6f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.00f, 3.4f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.68f, -4.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 1.00f, 3.4f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_left", 0.00f, -6.3f, 0.0f, 2.3f)
                    .rotCatmullDeg("arm_left", 0.50f, 6.3f, 0.0f, 3.4f)
                    .rotCatmullDeg("arm_left", 1.00f, -6.3f, 0.0f, 2.3f)
                    .build();

    /** Heavy Ground Slam Phase 1 (Telegraph, 16 ticks): Catmull-Rom raise + apex tension hold. */
    private static final EntityKeyframeAnimator.KeyframeClip CLIP_SLAM_TELEGRAPH =
            EntityKeyframeAnimator.KeyframeClip.builder(1.0f)
                    .catmullRom()
                    .posCatmull("pelvis", 0.00f, 0.0f, 0.0f, 0.0f)
                    .posCatmull("pelvis", 0.62f, 0.0f, -0.65f, 0.0f)
                    .posCatmull("pelvis", 1.00f, 0.0f, -0.72f, 0.0f)
                    .rotCatmullDeg("waist", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 0.62f, 11.5f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 1.00f, 12.6f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.62f, 18.3f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 1.00f, 20.1f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.62f, 33.2f, 0.0f, -8.6f)
                    .rotCatmullDeg("arm_right", 1.00f, 35.5f, 0.0f, -9.2f)
                    .rotCatmullDeg("forearm_right", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 0.62f, 20.1f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 1.00f, 21.8f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.62f, 15.5f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 1.00f, 17.2f, 0.0f, 0.0f)
                    .build();

    /** Heavy Ground Slam Phase 2 (Strike, 4 ticks): Catmull-Rom accelerating downward slam. */
    private static final EntityKeyframeAnimator.KeyframeClip CLIP_SLAM_STRIKE =
            EntityKeyframeAnimator.KeyframeClip.builder(1.0f)
                    .catmullRom()
                    .posCatmull("pelvis", 0.00f, 0.0f, -0.72f, 0.0f)
                    .posCatmull("pelvis", 0.45f, 0.0f, -0.82f, 0.0f)
                    .posCatmull("pelvis", 1.00f, 0.0f, -1.25f, 0.0f)
                    .rotCatmullDeg("waist", 0.00f, 12.6f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 0.45f, 4.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 1.00f, -13.8f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.00f, 20.1f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.45f, 6.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 1.00f, -21.8f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.00f, 35.5f, 0.0f, -9.2f)
                    .rotCatmullDeg("arm_right", 0.45f, 12.0f, 0.0f, -4.0f)
                    .rotCatmullDeg("arm_right", 1.00f, -44.7f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 0.00f, 21.8f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 1.00f, -22.9f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.00f, 17.2f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 1.00f, -26.4f, 0.0f, 0.0f)
                    .build();

    /** Heavy Ground Slam Phase 3 (Recovery, 12 ticks): embedded strain -> wrench pullout -> guard settle. */
    private static final EntityKeyframeAnimator.KeyframeClip CLIP_SLAM_RECOVERY =
            EntityKeyframeAnimator.KeyframeClip.builder(1.0f)
                    .catmullRom()
                    .posCatmull("pelvis", 0.00f, 0.0f, -1.25f, 0.0f)
                    .posCatmull("pelvis", 0.56f, 0.0f, -1.18f, 0.0f)
                    .posCatmull("pelvis", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 0.00f, -13.8f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 0.56f, -10.3f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 0.84f, 5.2f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.00f, -21.8f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.56f, -17.2f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.84f, 9.2f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.00f, -44.7f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.56f, -39.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.84f, 13.8f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 0.00f, -22.9f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 0.56f, -19.5f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.00f, -26.4f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.56f, -22.9f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 1.00f, 0.0f, 0.0f, 0.0f)
                    .build();

    /** Horizontal Cleave & Lunge Phase 1 (Telegraph): side windup coil. */
    private static final EntityKeyframeAnimator.KeyframeClip CLIP_CLEAVE_TELEGRAPH =
            EntityKeyframeAnimator.KeyframeClip.builder(1.0f)
                    .catmullRom()
                    .rotCatmullDeg("waist", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 0.65f, 0.0f, -17.2f, 0.0f)
                    .rotCatmullDeg("waist", 1.00f, 0.0f, -18.3f, 0.0f)
                    .rotCatmullDeg("chest", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.65f, 0.0f, -30.9f, 5.2f)
                    .rotCatmullDeg("chest", 1.00f, 0.0f, -33.2f, 5.7f)
                    .rotCatmullDeg("arm_right", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.65f, 12.6f, -27.5f, 0.0f)
                    .rotCatmullDeg("arm_right", 1.00f, 13.8f, -29.8f, 0.0f)
                    .rotCatmullDeg("forearm_right", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 0.65f, 0.0f, -17.2f, 0.0f)
                    .rotCatmullDeg("forearm_right", 1.00f, 0.0f, -18.3f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.65f, 0.0f, -14.3f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 1.00f, 0.0f, -16.0f, 0.0f)
                    .build();

    /** Horizontal Cleave & Lunge Phase 2 (Strike): forward lunge lean + 180-degree wide sweep. */
    private static final EntityKeyframeAnimator.KeyframeClip CLIP_CLEAVE_STRIKE =
            EntityKeyframeAnimator.KeyframeClip.builder(1.0f)
                    .catmullRom()
                    .posCatmull("pelvis", 0.00f, 0.0f, 0.0f, 0.0f)
                    .posCatmull("pelvis", 0.45f, 0.0f, -0.25f, 0.20f)
                    .posCatmull("pelvis", 1.00f, 0.0f, -0.60f, 0.45f)
                    .rotCatmullDeg("waist", 0.00f, 0.0f, -18.3f, 0.0f)
                    .rotCatmullDeg("waist", 0.45f, -2.0f, 4.0f, 0.0f)
                    .rotCatmullDeg("waist", 1.00f, -3.4f, 20.6f, 0.0f)
                    .rotCatmullDeg("chest", 0.00f, 0.0f, -33.2f, 5.7f)
                    .rotCatmullDeg("chest", 0.45f, -5.0f, 8.0f, 0.0f)
                    .rotCatmullDeg("chest", 1.00f, -10.3f, 37.8f, -4.6f)
                    .rotCatmullDeg("arm_right", 0.00f, 13.8f, -29.8f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.45f, 4.0f, 12.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 1.00f, -6.9f, 41.3f, 0.0f)
                    .rotCatmullDeg("forearm_right", 0.00f, 0.0f, -18.3f, 0.0f)
                    .rotCatmullDeg("forearm_right", 1.00f, 0.0f, 24.1f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.00f, 0.0f, -16.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 1.00f, 0.0f, 25.2f, 0.0f)
                    .build();

    /** Horizontal Cleave & Lunge Phase 3 (Recovery): follow-through deceleration back to guard. */
    private static final EntityKeyframeAnimator.KeyframeClip CLIP_CLEAVE_RECOVERY =
            EntityKeyframeAnimator.KeyframeClip.builder(1.0f)
                    .catmullRom()
                    .posCatmull("pelvis", 0.00f, 0.0f, -0.60f, 0.45f)
                    .posCatmull("pelvis", 0.55f, 0.0f, -0.22f, 0.14f)
                    .posCatmull("pelvis", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 0.00f, -3.4f, 20.6f, 0.0f)
                    .rotCatmullDeg("waist", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.00f, -10.3f, 37.8f, -4.6f)
                    .rotCatmullDeg("chest", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.00f, -6.9f, 41.3f, 0.0f)
                    .rotCatmullDeg("arm_right", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("forearm_right", 0.00f, 0.0f, 24.1f, 0.0f)
                    .rotCatmullDeg("forearm_right", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 0.00f, 0.0f, 25.2f, 0.0f)
                    .rotCatmullDeg("cleaver_grip", 1.00f, 0.0f, 0.0f, 0.0f)
                    .build();

    /** Meltdown / Rage Burst Phase 1 (Telegraph): short core charge hunch + flaring chest ribs. */
    private static final EntityKeyframeAnimator.KeyframeClip CLIP_MELTDOWN_CHARGE =
            EntityKeyframeAnimator.KeyframeClip.builder(1.0f)
                    .catmullRom()
                    .posCatmull("pelvis", 0.00f, 0.0f, 0.0f, 0.0f)
                    .posCatmull("pelvis", 0.65f, 0.0f, -1.10f, 0.0f)
                    .posCatmull("pelvis", 1.00f, 0.0f, -1.65f, 0.0f)
                    .rotCatmullDeg("waist", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 1.00f, -9.2f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 1.00f, -12.6f, 0.0f, 0.0f)
                    .rotCatmullDeg("head", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("head", 1.00f, -10.3f, 0.0f, 0.0f)
                    .posCatmull("rib_left", 0.00f, 0.0f, 0.0f, 0.0f)
                    .posCatmull("rib_left", 1.00f, 0.92f, 0.0f, -0.22f)
                    .posCatmull("rib_right", 0.00f, 0.0f, 0.0f, 0.0f)
                    .posCatmull("rib_right", 1.00f, -0.92f, 0.0f, -0.22f)
                    .rotCatmullDeg("rib_left", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("rib_left", 1.00f, 0.0f, 12.6f, 0.0f)
                    .rotCatmullDeg("rib_right", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("rib_right", 1.00f, 0.0f, -12.6f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 1.00f, 9.2f, 0.0f, -12.6f)
                    .rotCatmullDeg("arm_left", 0.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_left", 1.00f, 9.2f, 0.0f, 12.6f)
                    .scaleCatmull("core_heart", 0.00f, 1.0f, 1.0f, 1.0f)
                    .scaleCatmull("core_heart", 1.00f, 1.32f, 1.32f, 1.32f)
                    .build();

    /** Meltdown / Rage Burst Phase 2-3 (Strike -> Recovery): radial heat wave blast + armor re-seal. */
    private static final EntityKeyframeAnimator.KeyframeClip CLIP_MELTDOWN_BURST =
            EntityKeyframeAnimator.KeyframeClip.builder(1.0f)
                    .catmullRom()
                    .posCatmull("pelvis", 0.00f, 0.0f, -1.65f, 0.0f)
                    .posCatmull("pelvis", 0.28f, 0.0f, 0.25f, 0.0f)
                    .posCatmull("pelvis", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 0.00f, -9.2f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 0.28f, 10.3f, 0.0f, 0.0f)
                    .rotCatmullDeg("waist", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.00f, -12.6f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 0.28f, 17.2f, 0.0f, 0.0f)
                    .rotCatmullDeg("chest", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("head", 0.00f, -10.3f, 0.0f, 0.0f)
                    .rotCatmullDeg("head", 0.28f, 13.8f, 0.0f, 0.0f)
                    .rotCatmullDeg("head", 1.00f, 0.0f, 0.0f, 0.0f)
                    .posCatmull("rib_left", 0.00f, 0.92f, 0.0f, -0.22f)
                    .posCatmull("rib_left", 0.28f, 1.72f, 0.0f, -0.44f)
                    .posCatmull("rib_left", 1.00f, 0.0f, 0.0f, 0.0f)
                    .posCatmull("rib_right", 0.00f, -0.92f, 0.0f, -0.22f)
                    .posCatmull("rib_right", 0.28f, -1.72f, 0.0f, -0.44f)
                    .posCatmull("rib_right", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("rib_left", 0.00f, 0.0f, 12.6f, 0.0f)
                    .rotCatmullDeg("rib_left", 0.28f, 0.0f, 20.6f, 0.0f)
                    .rotCatmullDeg("rib_left", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("rib_right", 0.00f, 0.0f, -12.6f, 0.0f)
                    .rotCatmullDeg("rib_right", 0.28f, 0.0f, -20.6f, 0.0f)
                    .rotCatmullDeg("rib_right", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_right", 0.00f, 9.2f, 0.0f, -12.6f)
                    .rotCatmullDeg("arm_right", 0.28f, 13.8f, 0.0f, -26.4f)
                    .rotCatmullDeg("arm_right", 1.00f, 0.0f, 0.0f, 0.0f)
                    .rotCatmullDeg("arm_left", 0.00f, 9.2f, 0.0f, 12.6f)
                    .rotCatmullDeg("arm_left", 0.28f, 13.8f, 0.0f, 26.4f)
                    .rotCatmullDeg("arm_left", 1.00f, 0.0f, 0.0f, 0.0f)
                    .scaleCatmull("core_heart", 0.00f, 1.32f, 1.32f, 1.32f)
                    .scaleCatmull("core_heart", 0.28f, 1.46f, 1.46f, 1.46f)
                    .scaleCatmull("core_heart", 1.00f, 1.0f, 1.0f, 1.0f)
                    .build();

    /** Additive 6-tick upper-body & head hurt flinch without breaking stride or combat rhythm. */
    private static final EntityKeyframeAnimator.KeyframeClip CLIP_HURT_FLINCH =
            EntityKeyframeAnimator.buildHurtFlinchClip("chest", "head", -10.0f, -16.0f, 10.0f);

    private static final class ColossusRigState {
        final EntityKeyframeAnimator.ThreeLayerBlender blender = new EntityKeyframeAnimator.ThreeLayerBlender();
        final EntityKeyframeAnimator.PoseMap smoothedPose = new EntityKeyframeAnimator.PoseMap();
        final EntityKeyframeAnimator.PoseMap targetPose = new EntityKeyframeAnimator.PoseMap();
        final EntityKeyframeAnimator.PoseMap prevTargetPose = new EntityKeyframeAnimator.PoseMap();
        final EntityKeyframeAnimator.PoseMap clipScratch = new EntityKeyframeAnimator.PoseMap();
        float laggedHeadYawRad = 0.0f;
        float laggedBodyYawFollowRad = 0.0f;
        float laggedHeadPitchRad = 0.0f;
        float laggedBodyYawVel = 0.0f;
        long lastFrameNanos = 0L;
    }

    private static RenderType getBossAshDissolveRenderType(Identifier texture) {
        return DISSOLVE_RENDER_TYPES.computeIfAbsent(texture, tex ->
                GfxBridge.createSimpleRenderType("secretfire_boss_ash_dissolve", BOSS_ASH_DISSOLVE_PIPELINE, tex, true, true, true, false)
        );
    }

    private static final String[] SHARD_BONES = {
            "shard_1", "shard_2", "shard_3", "shard_4", "shard_5", "shard_6"
    };
    private static final String[] WHIP_SEG_BONES = {
            "whip_seg_1", "whip_seg_2", "whip_seg_3", "whip_seg_4", "whip_seg_5", "whip_seg_6"
    };

    public EmberKnightBossRenderer(EntityRendererProvider.Context context) {
        this(context, new ObsidianColossusGeoModel<>());
    }

    protected EmberKnightBossRenderer(
            EntityRendererProvider.Context context,
            ObsidianColossusGeoModel<T> model
    ) {
        super(context, model);
        this.shadowRadius = 1.15f;
        this.shadowStrength = 0.85f;
        withRenderLayer(new EmissiveColossusGeoLayer<>(this));
    }

    protected Identifier getEmissiveTexture(GeoRenderState renderState) {
        return GLOWMASK_TEX;
    }

    protected int computeEmissiveColor(
            GeoRenderState state,
            int animState,
            int attackPhase,
            int phase,
            float animElapsedSec,
            float coreCharge,
            float rageRatio,
            float ageSec,
            float dissolveProgress,
            boolean petrified,
            boolean exhausted,
            boolean recognitionWarm,
            boolean recognitionLocked
    ) {
        boolean overheated = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.OVERHEATED, false);
        boolean overcharged = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.OVERCHARGED_TIER, false);
        int argb = EmissiveColossusGeoLayer.computeEmissiveArgb(
                animState, attackPhase, phase, animElapsedSec, coreCharge, rageRatio, ageSec, dissolveProgress,
                petrified, exhausted, recognitionWarm, recognitionLocked, overheated || overcharged
        );
        if (overcharged && !petrified && !exhausted && dissolveProgress <= 0.001f) {
            float surge = 0.5f + 0.5f * Mth.sin(ageSec * 10.5f);
            int a = Math.max(ARGB.alpha(argb), Math.round(215 + 40 * surge));
            int r = 255;
            int g = Math.min(220, Math.round(96 + 74 * surge));
            int b = Math.round(38 + 44 * surge);
            return ARGB.color(a, r, g, b);
        }
        return argb;
    }

    @Override
    protected float getDeathMaxRotation(GeoRenderState renderState) {
        return 0.0f;
    }

    @Override
    protected boolean affectedByCulling(T animatable) {
        return false;
    }

    /*? if >= 26.3 {*/
    @Override
    protected AABB getBoundingBoxForCulling(T animatable, float partialTick) {
        return super.getBoundingBoxForCulling(animatable, partialTick).inflate(3.0, 2.0, 3.0);
    }
    /*?} else {*/
    /*@Override
    protected AABB getBoundingBoxForCulling(T animatable) {
        return super.getBoundingBoxForCulling(animatable).inflate(3.0, 2.0, 3.0);
    }*/
    /*?}*/

    @Override
    public RenderType getRenderType(LivingEntityRenderState renderState, Identifier texture) {
        float dissolveProgress = renderState.getOrDefaultGeckolibData(ObsidianColossusGeoModel.DISSOLVE_PROGRESS, 0.0f);
        if (dissolveProgress > 0.001f) {
            if (IrisCompat.isShaderPackInUse()) {
                return RenderTypes.entityTranslucent(texture, false);
            }
            return getBossAshDissolveRenderType(texture);
        }
        return RenderTypes.entityCutout(texture);
    }

    @Override
    public void extractRenderState(T entity, LivingEntityRenderState renderState, float partialTick) {
        super.extractRenderState(entity, renderState, partialTick);
        if (entity.getAnimState() == EmberKnightBossEntity.ANIM_DEATH || entity.getDissolveTicks() > 0) {
            float p = Mth.clamp(
                    (entity.getDissolveTicks() + partialTick) / (float) EmberKnightBossEntity.DISSOLVE_DURATION_TICKS,
                    0.0f,
                    1.0f
            );
            renderState.shadowRadius = Mth.lerp(p, entity.isOverchargedTier() ? 1.25f : 1.05f, 0.0f);
        } else {
            renderState.shadowRadius = entity.isOverchargedTier() ? 1.28f : 1.15f;
        }
    }

    @Override
    public void submit(
            LivingEntityRenderState renderState,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            net.minecraft.client.renderer.state.level.CameraRenderState cameraRenderState
    ) {
        super.submit(renderState, poseStack, collector, cameraRenderState);
        if (renderState instanceof GeoRenderState geoState) {
            int entityId = geoState.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ENTITY_ID, -1);
            Vec3 entityWorldPos = geoState.getOrDefaultGeckolibData(ObsidianColossusGeoModel.WORLD_ORIGIN, (Vec3) null);
            if (entityId >= 0 && entityWorldPos != null) {
                float bodyYawDeg = geoState.getOrDefaultGeckolibData(ObsidianColossusGeoModel.BODY_YAW_DEG, 0.0f);
                int attackPhase = geoState.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ATTACK_PHASE, EmberKnightBossEntity.ATTACK_PHASE_NONE);
                int stateTick = geoState.getOrDefaultGeckolibData(ObsidianColossusGeoModel.STATE_TICK, 0);
                String activeAttackId = geoState.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ACTIVE_ATTACK_ID, "");
                String bossDefId = geoState.getOrDefaultGeckolibData(ObsidianColossusGeoModel.BOSS_DEF_ID, "eldur");
                WeaponSlashTrailRenderer.submitSwordTrail(entityId, entityWorldPos, poseStack, collector);
                BossTelegraphRenderer.submitGroundTelegraph(
                        entityWorldPos, bodyYawDeg, attackPhase, stateTick, activeAttackId, bossDefId, poseStack, collector
                );
                if (BossDebugRenderer.isEnabled()) {
                    boolean weakpointOpen = geoState.getOrDefaultGeckolibData(ObsidianColossusGeoModel.EXPOSED_WEAKPOINT, false);
                    BossDebugRenderer.submitDebugOverlay(
                            entityId, entityWorldPos, bodyYawDeg, attackPhase, stateTick, weakpointOpen,
                            activeAttackId, bossDefId, poseStack, collector
                    );
                }
            }
        }
    }

    @Override
    public int getPackedOverlay(T animatable, Void relatedObject, float u, float partialTick) {
        boolean hurtFlash = animatable.hurtTime > 0
                && animatable.getAnimState() != EmberKnightBossEntity.ANIM_DEATH
                && animatable.getDissolveTicks() == 0;
        return OverlayTexture.pack(OverlayTexture.u(u), OverlayTexture.v(hurtFlash));
    }

    @Override
    public int getRenderColor(T animatable, Void relatedObject, float partialTick) {
        int animState = animatable.getAnimState();
        int dissolveTicks = animatable.getDissolveTicks();
        if (!(animatable instanceof com.secretfire.entity.FirstWatchmanEntity)
                && (animState == EmberKnightBossEntity.ANIM_DEATH || dissolveTicks > 0)) {
            float p = Mth.clamp(
                    (dissolveTicks + partialTick) / (float) EmberKnightBossEntity.DISSOLVE_DURATION_TICKS,
                    0.004f,
                    0.996f
            );
            int encodedAlpha = Mth.clamp(Math.round((1.0f - p) * 255.0f), 1, 254);
            return ARGB.color(encodedAlpha, 255, 255, 255);
        }
        float elapsedSec = Math.max(0.0f, (animatable.tickCount - animatable.getAnimStartTick()) + partialTick) / 20.0f;
        if (animState == EmberKnightBossEntity.ANIM_DORMANT_KNEEL) {
            return ARGB.color(255, 138, 138, 142);
        }
        if (animState == EmberKnightBossEntity.ANIM_AWAKEN_RISE
                || animState == EmberKnightBossEntity.ANIM_HESITATE_RECOGNITION) {
            float dur = animState == EmberKnightBossEntity.ANIM_HESITATE_RECOGNITION
                    ? 1.4f
                    : Math.max(0.8f, animatable.getActionDurationTicks() / 20.0f);
            float p = Mth.clamp(elapsedSec / dur, 0.0f, 1.0f);
            float s = p * p * (3.0f - 2.0f * p);
            int c = Math.round(Mth.lerp(s, 138.0f, 255.0f));
            return ARGB.color(255, c, c, c);
        }
        if (animState == EmberKnightBossEntity.ANIM_PETRIFIED_MONUMENT) {
            // 2.5-second (50-tick) smooth petrification transition into weathered stone monument
            float cool = EntityKeyframeAnimator.smoothstep(0.0f, 2.5f, elapsedSec);
            int rg = Math.round(Mth.lerp(cool, 255.0f, 118.0f));
            int b = Math.round(Mth.lerp(cool, 255.0f, 124.0f));
            return ARGB.color(255, rg, rg, b);
        }
        return super.getRenderColor(animatable, relatedObject, partialTick);
    }

    private static void mirrorHorizontalSweepPose(EntityKeyframeAnimator.PoseMap poseMap) {
        for (String bone : new String[]{"waist", "chest", "arm_right", "forearm_right", "cleaver_grip"}) {
            EntityKeyframeAnimator.BonePose bp = poseMap.get(bone);
            if (bp != null) {
                bp.ry = -bp.ry;
                bp.rz = -bp.rz;
            }
        }
        EntityKeyframeAnimator.BonePose armR = poseMap.get("arm_right");
        if (armR != null && armR.rx > 0.0f) {
            armR.rx = -armR.rx * 0.78f;
        }
    }

    @Override
    public void adjustModelBonesForRender(
            RenderPassInfo<LivingEntityRenderState> renderPassInfo,
            BoneSnapshots snapshots
    ) {
        super.adjustModelBonesForRender(renderPassInfo, snapshots);

        GeoRenderState state = renderPassInfo.renderState();
        int entityId = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ENTITY_ID, 0);
        int animState = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ANIM_STATE, EmberKnightBossEntity.ANIM_IDLE);
        int attackPhase = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ATTACK_PHASE, EmberKnightBossEntity.ATTACK_PHASE_NONE);
        float headYaw = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.HEAD_YAW, 0.0f);
        float headPitch = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.HEAD_PITCH, 0.0f);
        boolean dormantVigil = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.DORMANT_VIGIL, false);
        boolean petrified = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.PETRIFIED, false);
        boolean exhausted = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.EXHAUSTED, false);
        boolean recognitionWarm = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.RECOGNITION_WARM, false);
        boolean recognitionLocked = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.RECOGNITION_LOCKED, false);
        boolean isWatchman = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.IS_WATCHMAN, false);
        int variant = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.TACTIC_VARIANT, 0);
        int antTicks = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ANTICIPATION_TICKS, 16);
        int durTicks = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ACTION_DURATION_TICKS, 32);
        float actionTicksF = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ACTION_TICKS_F, 0.0f);
        float ageSec = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.AGE_SEC, 0.0f);
        float animElapsedSec = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ANIM_ELAPSED_SEC, 0.0f);
        boolean hitstopActive = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.HITSTOP_ACTIVE, false);
        int locoState = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.LOCOMOTION_STATE, EmberKnightBossEntity.LOCO_IDLE);
        float walkPos = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.WALK_POS, 0.0f);
        float walkSpeed = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.WALK_SPEED, 0.0f);
        float flinchElapsed = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.FLINCH_ELAPSED_TICKS, -1.0f);
        float bodyYawVel = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.BODY_YAW_VEL, 0.0f);

        // Lock leg Y/Z rotations and horizontal translations first so lower-body walk cycle stays strictly sagittal
        for (String legBone : new String[]{"leg_left", "leg_right", "knee_left", "knee_right", "boot_left", "boot_right"}) {
            snapshots.ifPresent(legBone, leg -> {
                leg.setRotY(0.0f);
                leg.setRotZ(0.0f);
                leg.setTranslateX(0.0f);
                leg.setTranslateZ(0.0f);
            });
        }

        ColossusRigState rig = RIG_STATES.computeIfAbsent(entityId, id -> new ColossusRigState());
        EntityKeyframeAnimator.pruneMap(RIG_STATES, 32, entityId);

        long nowNanos = System.nanoTime();
        float dtSec = rig.lastFrameNanos == 0L
                ? (1.0f / 60.0f)
                : Mth.clamp((nowNanos - rig.lastFrameNanos) / 1_000_000_000.0f, 0.001f, 0.05f);
        rig.lastFrameNanos = nowNanos;

        if (!hitstopActive) {
            EntityKeyframeAnimator.ThreeLayerBlender blender = rig.blender;
            blender.movementPose.resetAll();
            blender.combatPose.resetAll();
            blender.flinchPose.resetAll();

            // Layer 1 (movement, 8t): Breathing, Dormant/Petrified stance, and Real-Displacement Walk Gait
            if (dormantVigil) {
                float deepBreath = Mth.sin(ageSec * 1.35f);
                blender.movementPose.getOrCreate("chest").addRot(-0.14f + deepBreath * 0.035f, 0.0f, 0.0f);
                blender.movementPose.getOrCreate("arm_right").addRot(-0.22f + deepBreath * 0.025f, 0.0f, 0.0f);
                blender.movementPose.getOrCreate("arm_left").addRot(-0.18f + deepBreath * 0.025f, 0.0f, 0.0f);
                blender.movementPose.getOrCreate("head").addRot(-0.18f, 0.0f, 0.0f);
            } else if (petrified) {
                float petrifyEase = EntityKeyframeAnimator.smoothstep(0.0f, 2.5f, animElapsedSec);
                blender.movementPose.getOrCreate("pelvis").addPos(0.0f, -4.2f * petrifyEase, 0.0f);
                blender.movementPose.getOrCreate("waist").addRot(-0.14f * petrifyEase, 0.0f, 0.0f);
                blender.movementPose.getOrCreate("chest").addRot(-0.24f * petrifyEase, 0.0f, 0.0f);
                blender.movementPose.getOrCreate("head").addRot(-0.26f * petrifyEase, 0.0f, 0.0f);
                blender.movementPose.getOrCreate("arm_right").addRot(-0.52f * petrifyEase, -0.22f * petrifyEase, 0.0f);
                blender.movementPose.getOrCreate("forearm_right").addRot(-0.28f * petrifyEase, 0.0f, 0.0f);
                blender.movementPose.getOrCreate("arm_left").addRot(-0.48f * petrifyEase, 0.24f * petrifyEase, 0.0f);
                blender.movementPose.getOrCreate("forearm_left").addRot(-0.26f * petrifyEase, 0.0f, 0.0f);
                blender.movementPose.getOrCreate("leg_right").addRot(0.58f * petrifyEase, 0.0f, 0.0f);
                blender.movementPose.getOrCreate("knee_right").addRot(-0.82f * petrifyEase, 0.0f, 0.0f);
            } else if (animState != EmberKnightBossEntity.ANIM_DEATH) {
                CLIP_HEAVY_BREATHING.evaluateAtTime(ageSec, rig.clipScratch);
                blender.movementPose.addFrom(rig.clipScratch, 1.0f);

                float walkWeight = attackPhase == EmberKnightBossEntity.ATTACK_PHASE_NONE
                        ? Mth.clamp(walkSpeed, 0.0f, 1.0f)
                        : 0.0f;
                if (walkWeight > 0.01f) {
                    float walkProgress = (walkPos * 0.48f) % 1.0f;
                    CLIP_HEAVY_WALK_SWAY.evaluateAtProgress(walkProgress, rig.clipScratch);
                    blender.movementPose.addFrom(rig.clipScratch, walkWeight);

                    EntityKeyframeAnimator.BoneHierarchy.propagateChainFollowThrough(
                            blender.movementPose, rig.prevTargetPose, CLEAVER_ARM_CHAIN, 0.38f, 0.72f
                    );
                    EntityKeyframeAnimator.BoneHierarchy.propagateChainFollowThrough(
                            blender.movementPose, rig.prevTargetPose, WHIP_ARM_CHAIN, 0.34f, 0.70f
                    );
                }

                if (exhausted && walkWeight > 0.01f) {
                    float limpWave = Math.max(0.0f, Mth.sin(ageSec * 4.2f));
                    float limpDip = limpWave * limpWave * walkWeight;
                    blender.movementPose.getOrCreate("pelvis").addPos(0.0f, -1.05f * limpDip, 0.0f);
                    blender.movementPose.getOrCreate("chest").addRot(0.0f, 0.0f, -0.11f * limpDip);
                    blender.movementPose.getOrCreate("waist").addRot(0.0f, 0.0f, -0.06f * limpDip);
                }
            }

            // Layer 2 (combat, 4t): Slam, Cleave, Core Nova, Phase Shift, Vortex, Stagger & Parry Stagger
            boolean combatActive = animState == EmberKnightBossEntity.ANIM_OBSIDIAN_SLAM
                    || animState == EmberKnightBossEntity.ANIM_SWORD_CLEAVE
                    || animState == EmberKnightBossEntity.ANIM_CORE_NOVA
                    || animState == EmberKnightBossEntity.ANIM_PHASE_SHIFT
                    || animState == EmberKnightBossEntity.ANIM_FIRESTORM_VORTEX
                    || animState == EmberKnightBossEntity.ANIM_STAGGER
                    || animState == EmberKnightBossEntity.ANIM_PARRY_STAGGER;
            if (combatActive) {
                CLIP_HEAVY_BREATHING.evaluateAtTime(ageSec, rig.clipScratch);
                blender.combatPose.addFrom(rig.clipScratch, 0.30f);

                // Attack (a) Heavy Ground Slam: 16t Telegraph -> 4t Strike -> 12t Recovery
                if (animState == EmberKnightBossEntity.ANIM_OBSIDIAN_SLAM) {
                    int slamActiveEnd = antTicks + 4;
                    if (actionTicksF <= antTicks) {
                        float teleU = Mth.clamp(actionTicksF / (float) Math.max(1, antTicks), 0.0f, 1.0f);
                        CLIP_SLAM_TELEGRAPH.evaluateAtProgress(teleU, rig.clipScratch);
                        blender.combatPose.addFrom(rig.clipScratch, 1.0f);
                        if (teleU > 0.62f) {
                            float holdTremor = Mth.sin(ageSec * 44.0f) * (0.025f + 0.035f * ((teleU - 0.62f) / 0.38f));
                            blender.combatPose.getOrCreate("chest").addRot(holdTremor, 0.0f, 0.0f);
                            blender.combatPose.getOrCreate("arm_right").addRot(holdTremor * 1.5f, 0.0f, 0.0f);
                        }
                        if (isWatchman || variant == EmberKnightBossEntity.SLAM_VARIANT_STAGE3_LUNGE_SLAM) {
                            float brace = EntityKeyframeAnimator.EASE_OUT_BACK.apply(Mth.clamp(teleU / 0.65f, 0.0f, 1.0f));
                            blender.combatPose.getOrCreate("arm_left").addRot(0.52f * brace, 0.36f * brace, 0.0f);
                            blender.combatPose.getOrCreate("forearm_left").addRot(0.38f * brace, 0.0f, 0.0f);
                        }
                    } else if (actionTicksF <= slamActiveEnd) {
                        float strikeU = Mth.clamp((actionTicksF - antTicks) / 4.0f, 0.0f, 1.0f);
                        CLIP_SLAM_STRIKE.evaluateAtProgress(strikeU, rig.clipScratch);
                        blender.combatPose.addFrom(rig.clipScratch, 1.0f);
                        if (isWatchman || variant == EmberKnightBossEntity.SLAM_VARIANT_STAGE3_LUNGE_SLAM) {
                            float snap = EntityKeyframeAnimator.EASE_IN_EXPO.apply(strikeU);
                            blender.combatPose.getOrCreate("arm_left").addRot(Mth.lerp(snap, 0.52f, -0.58f), Mth.lerp(snap, 0.36f, 0.28f), 0.0f);
                            blender.combatPose.getOrCreate("forearm_left").addRot(Mth.lerp(snap, 0.38f, -0.32f), 0.0f, 0.0f);
                        }
                    } else {
                        float recSpan = Math.max(8.0f, durTicks - slamActiveEnd);
                        float recU = Mth.clamp((actionTicksF - slamActiveEnd) / recSpan, 0.0f, 1.0f);
                        CLIP_SLAM_RECOVERY.evaluateAtProgress(recU, rig.clipScratch);
                        blender.combatPose.addFrom(rig.clipScratch, 1.0f);
                        if (recU <= 0.62f) {
                            float strain = Mth.sin((recU / 0.62f) * Mth.PI * 3.0f);
                            float tremble = Mth.sin(ageSec * 46.0f) * 0.028f;
                            blender.combatPose.getOrCreate("chest").addRot(strain * 0.08f + tremble, 0.0f, 0.0f);
                            blender.combatPose.getOrCreate("arm_right").addRot(strain * 0.10f + tremble, 0.0f, 0.0f);
                        }
                        if (isWatchman || variant == EmberKnightBossEntity.SLAM_VARIANT_STAGE3_LUNGE_SLAM) {
                            float embedFactor = 1.0f - EntityKeyframeAnimator.EASE_IN_OUT.apply(Mth.clamp((recU - 0.55f) / 0.45f, 0.0f, 1.0f));
                            blender.combatPose.getOrCreate("arm_left").addRot(-0.56f * embedFactor, 0.26f * embedFactor, 0.0f);
                            blender.combatPose.getOrCreate("forearm_left").addRot(-0.30f * embedFactor, 0.0f, 0.0f);
                        }
                    }
                }

                // Attack (b) Horizontal Cleave, Stage 2 Backhand & 360-Degree Spin Slash
                if (animState == EmberKnightBossEntity.ANIM_SWORD_CLEAVE) {
                    if (variant == EmberKnightBossEntity.CLEAVE_VARIANT_SPIN_360) {
                        int spinActiveEnd = antTicks + 10;
                        if (actionTicksF <= antTicks) {
                            float teleU = Mth.clamp(actionTicksF / (float) Math.max(1, antTicks), 0.0f, 1.0f);
                            float coil = EntityKeyframeAnimator.EASE_OUT_BACK.apply(teleU);
                            blender.combatPose.getOrCreate("pelvis").addPos(0.0f, -0.55f * coil, 0.0f).addRot(0.0f, -0.68f * coil, 0.0f);
                            blender.combatPose.getOrCreate("waist").addRot(-0.08f * coil, -0.34f * coil, 0.0f);
                            blender.combatPose.getOrCreate("chest").addRot(-0.12f * coil, -0.48f * coil, 0.0f);
                            blender.combatPose.getOrCreate("arm_right").addRot(0.22f * coil, -0.45f * coil, -0.52f * coil);
                            blender.combatPose.getOrCreate("forearm_right").addRot(0.0f, -0.25f * coil, 0.0f);
                            blender.combatPose.getOrCreate("cleaver_grip").addRot(0.0f, -0.22f * coil, -0.65f * coil);
                        } else if (actionTicksF <= spinActiveEnd) {
                            float spinU = Mth.clamp((actionTicksF - antTicks) / 10.0f, 0.0f, 1.0f);
                            float sweep = EntityKeyframeAnimator.EASE_IN_OUT.apply(spinU);
                            float spinYawRad = -0.68f + Mth.TWO_PI * sweep;
                            blender.combatPose.getOrCreate("pelvis").addPos(0.0f, -0.42f, 0.0f).addRot(0.0f, spinYawRad, 0.0f);
                            blender.combatPose.getOrCreate("waist").addRot(-0.10f, 0.32f, 0.0f);
                            blender.combatPose.getOrCreate("chest").addRot(-0.14f, 0.44f, 0.0f);
                            blender.combatPose.getOrCreate("arm_right").addRot(0.18f, 0.52f, -0.78f);
                            blender.combatPose.getOrCreate("forearm_right").addRot(0.0f, 0.30f, 0.0f);
                            blender.combatPose.getOrCreate("cleaver_grip").addRot(0.0f, 0.34f, -0.82f);
                        } else {
                            float recSpan = Math.max(8.0f, durTicks - spinActiveEnd);
                            float recU = Mth.clamp((actionTicksF - spinActiveEnd) / recSpan, 0.0f, 1.0f);
                            float settle = 1.0f - EntityKeyframeAnimator.EASE_OUT_CUBIC.apply(recU);
                            blender.combatPose.getOrCreate("pelvis").addPos(0.0f, -0.42f * settle, 0.0f).addRot(0.0f, -0.68f * settle, 0.0f);
                            blender.combatPose.getOrCreate("waist").addRot(-0.10f * settle, 0.32f * settle, 0.0f);
                            blender.combatPose.getOrCreate("chest").addRot(-0.14f * settle, 0.44f * settle, 0.0f);
                            blender.combatPose.getOrCreate("arm_right").addRot(0.18f * settle, 0.52f * settle, -0.78f * settle);
                            blender.combatPose.getOrCreate("forearm_right").addRot(0.0f, 0.30f * settle, 0.0f);
                            blender.combatPose.getOrCreate("cleaver_grip").addRot(0.0f, 0.34f * settle, -0.82f * settle);
                        }
                    } else {
                        boolean isBackhand = variant == EmberKnightBossEntity.CLEAVE_VARIANT_STAGE2_BACKHAND;
                        int cleaveActiveEnd = antTicks + 5;
                        if (actionTicksF <= antTicks) {
                            float teleU = Mth.clamp(actionTicksF / (float) Math.max(1, antTicks), 0.0f, 1.0f);
                            CLIP_CLEAVE_TELEGRAPH.evaluateAtProgress(teleU, rig.clipScratch);
                            if (isBackhand) {
                                mirrorHorizontalSweepPose(rig.clipScratch);
                            }
                            blender.combatPose.addFrom(rig.clipScratch, 1.0f);
                            if (teleU > 0.65f) {
                                float dirSign = isBackhand ? -1.0f : 1.0f;
                                float holdTremor = Mth.sin(ageSec * 42.0f) * 0.03f * dirSign;
                                blender.combatPose.getOrCreate("chest").addRot(0.0f, holdTremor, 0.0f);
                                blender.combatPose.getOrCreate("arm_right").addRot(0.0f, holdTremor, 0.0f);
                            }
                        } else if (actionTicksF <= cleaveActiveEnd) {
                            float strikeU = Mth.clamp((actionTicksF - antTicks) / 5.0f, 0.0f, 1.0f);
                            CLIP_CLEAVE_STRIKE.evaluateAtProgress(strikeU, rig.clipScratch);
                            if (isBackhand) {
                                mirrorHorizontalSweepPose(rig.clipScratch);
                            }
                            blender.combatPose.addFrom(rig.clipScratch, 1.0f);
                        } else {
                            float recSpan = Math.max(6.0f, durTicks - cleaveActiveEnd);
                            float recU = Mth.clamp((actionTicksF - cleaveActiveEnd) / recSpan, 0.0f, 1.0f);
                            CLIP_CLEAVE_RECOVERY.evaluateAtProgress(recU, rig.clipScratch);
                            if (isBackhand) {
                                mirrorHorizontalSweepPose(rig.clipScratch);
                            }
                            blender.combatPose.addFrom(rig.clipScratch, 1.0f);
                        }
                    }
                }

                // Exposed Back Thermal Core during heavy attack recovery weakpoint window
                boolean weaponStuck = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.WEAPON_STUCK_RECOVERY, false);
                if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_RECOVERY
                        && animState != EmberKnightBossEntity.ANIM_STAGGER
                        && animState != EmberKnightBossEntity.ANIM_PARRY_STAGGER) {
                    float flare = weaponStuck ? 1.15f : 0.55f;
                    float rotFlare = weaponStuck ? 0.24f : 0.16f;
                    float coreScale = weaponStuck ? 1.38f : 1.22f;
                    blender.combatPose.getOrCreate("rib_left").addPos(flare, 0.0f, -0.22f).addRot(0.0f, rotFlare, 0.0f);
                    blender.combatPose.getOrCreate("rib_right").addPos(-flare, 0.0f, -0.22f).addRot(0.0f, -rotFlare, 0.0f);
                    EntityKeyframeAnimator.BonePose ch = blender.combatPose.getOrCreate("core_heart");
                    ch.setScale(Math.max(ch.sx, coreScale), Math.max(ch.sy, coreScale), Math.max(ch.sz, coreScale));
                }

                // Attack (c) Meltdown / Rage Burst
                if (animState == EmberKnightBossEntity.ANIM_CORE_NOVA) {
                    if (actionTicksF <= antTicks) {
                        float chargeU = Mth.clamp(actionTicksF / (float) Math.max(1, antTicks), 0.0f, 1.0f);
                        CLIP_MELTDOWN_CHARGE.evaluateAtProgress(chargeU, rig.clipScratch);
                        blender.combatPose.addFrom(rig.clipScratch, 1.0f);
                        float shudder = Mth.sin(ageSec * 52.0f) * 0.025f * chargeU;
                        blender.combatPose.getOrCreate("chest").addRot(shudder, 0.0f, 0.0f);
                    } else {
                        float burstSpan = Math.max(8.0f, durTicks - antTicks);
                        float burstU = Mth.clamp((actionTicksF - antTicks) / burstSpan, 0.0f, 1.0f);
                        CLIP_MELTDOWN_BURST.evaluateAtProgress(burstU, rig.clipScratch);
                        blender.combatPose.addFrom(rig.clipScratch, 1.0f);
                    }
                }

                // Eldur Phase 2 Kneeling Armor Venting (<= 50% HP)
                if (animState == EmberKnightBossEntity.ANIM_PHASE_SHIFT) {
                    float kneelEnv = EntityKeyframeAnimator.smoothstep(0.0f, 0.38f, animElapsedSec)
                            * (1.0f - EntityKeyframeAnimator.smoothstep(1.95f, 2.70f, animElapsedSec));
                    float ventOpen = EntityKeyframeAnimator.smoothstep(0.20f, 0.65f, animElapsedSec)
                            * (1.0f - EntityKeyframeAnimator.smoothstep(2.05f, 2.55f, animElapsedSec));
                    float steamShudder = ventOpen * Mth.sin(ageSec * 48.0f) * 0.035f;

                    blender.combatPose.getOrCreate("pelvis").addPos(0.0f, -4.4f * kneelEnv, 0.0f);
                    blender.combatPose.getOrCreate("leg_right").addRot(0.62f * kneelEnv, 0.0f, 0.0f);
                    blender.combatPose.getOrCreate("knee_right").addRot(-0.88f * kneelEnv, 0.0f, 0.0f);
                    blender.combatPose.getOrCreate("waist").addRot(-0.14f * kneelEnv, 0.0f, 0.0f);
                    blender.combatPose.getOrCreate("chest").addRot((0.22f * ventOpen - 0.18f * kneelEnv) + steamShudder, 0.0f, 0.0f);
                    blender.combatPose.getOrCreate("head").addRot(0.24f * ventOpen, 0.0f, 0.0f);

                    blender.combatPose.getOrCreate("rib_left").addPos(1.68f * ventOpen, 0.0f, -0.42f * ventOpen).addRot(0.0f, 0.34f * ventOpen, 0.0f);
                    blender.combatPose.getOrCreate("rib_right").addPos(-1.68f * ventOpen, 0.0f, -0.42f * ventOpen).addRot(0.0f, -0.34f * ventOpen, 0.0f);
                    blender.combatPose.getOrCreate("arm_right").addRot(0.24f * ventOpen, 0.0f, -0.42f * ventOpen - steamShudder);
                    blender.combatPose.getOrCreate("arm_left").addRot(0.24f * ventOpen, 0.0f, 0.42f * ventOpen - steamShudder);
                }

                // Eldur Firestorm Vortex: Torso Banking & Rotational Inertia
                if (animState == EmberKnightBossEntity.ANIM_FIRESTORM_VORTEX) {
                    float vortexBank = EntityKeyframeAnimator.smoothstep(0.35f, 0.75f, animElapsedSec)
                            * (1.0f - EntityKeyframeAnimator.smoothstep(1.85f, 2.45f, animElapsedSec));
                    blender.combatPose.getOrCreate("waist").addRot(-0.10f * vortexBank, 0.0f, 0.14f * vortexBank);
                    blender.combatPose.getOrCreate("chest").addRot(-0.18f * vortexBank, 0.0f, 0.26f * vortexBank);
                    blender.combatPose.getOrCreate("arm_right").addRot(0.0f, 0.0f, -0.28f * vortexBank);
                    blender.combatPose.getOrCreate("arm_left").addRot(0.0f, 0.0f, 0.32f * vortexBank);
                }

                // Posture-Break Stagger & Ak Siper Parry Stagger
                if (animState == EmberKnightBossEntity.ANIM_STAGGER) {
                    blender.combatPose.getOrCreate("rib_left").addPos(1.35f, 0.0f, -0.35f).addRot(0.0f, 0.24f, 0.0f);
                    blender.combatPose.getOrCreate("rib_right").addPos(-1.35f, 0.0f, -0.35f).addRot(0.0f, -0.24f, 0.0f);
                } else if (animState == EmberKnightBossEntity.ANIM_PARRY_STAGGER) {
                    float parryU = Mth.clamp(actionTicksF / (float) EmberKnightBossEntity.PARRY_STAGGER_DURATION_TICKS, 0.0f, 1.0f);
                    float recoilEnv = parryU < 0.22f
                            ? EntityKeyframeAnimator.EASE_OUT_BACK.apply(parryU / 0.22f)
                            : (1.0f - EntityKeyframeAnimator.EASE_IN_OUT.apply((parryU - 0.22f) / 0.78f));
                    float wobble = Mth.sin(parryU * Mth.PI * 3.0f) * (1.0f - parryU) * 0.16f;

                    blender.combatPose.getOrCreate("rib_left").addPos(1.28f * recoilEnv, 0.0f, -0.32f * recoilEnv).addRot(0.0f, 0.28f * recoilEnv, 0.0f);
                    blender.combatPose.getOrCreate("rib_right").addPos(-1.28f * recoilEnv, 0.0f, -0.32f * recoilEnv).addRot(0.0f, -0.28f * recoilEnv, 0.0f);
                    blender.combatPose.getOrCreate("waist").addRot(0.22f * recoilEnv, -0.20f * recoilEnv, 0.12f * recoilEnv + wobble);
                    blender.combatPose.getOrCreate("chest").addRot(0.38f * recoilEnv, -0.32f * recoilEnv, 0.18f * recoilEnv + wobble);
                    blender.combatPose.getOrCreate("head").addRot(0.28f * recoilEnv, 0.22f * recoilEnv, 0.0f);
                    blender.combatPose.getOrCreate("arm_right").addRot(0.72f * recoilEnv, -0.38f * recoilEnv, -0.46f * recoilEnv);
                    blender.combatPose.getOrCreate("forearm_right").addRot(0.42f * recoilEnv, 0.0f, 0.0f);
                    blender.combatPose.getOrCreate("arm_left").addRot(0.0f, 0.0f, 0.34f * recoilEnv);
                }
            }

            // Layer 3 (flinch, 2t additive): upper-body & head recoil on hit without interrupting walk/combat
            boolean flinchActive = !dormantVigil
                    && !petrified
                    && animState != EmberKnightBossEntity.ANIM_DEATH
                    && flinchElapsed >= 0.0f
                    && flinchElapsed <= 6.5f;
            if (flinchActive) {
                CLIP_HURT_FLINCH.evaluateAtTime(flinchElapsed, blender.flinchPose);
            }

            float dtTicks = Mth.clamp(dtSec * 20.0f, 0.01f, 2.5f);
            EntityKeyframeAnimator.PoseMap target = rig.targetPose;
            target.copyFrom(blender.composite(dtTicks, combatActive, flinchActive));

            // Layered Upper-Body Tracking (locked to 0.0 during ATTACK_PHASE_ACTIVE) & Turn Inertia
            if (!dormantVigil && !petrified && animState != EmberKnightBossEntity.ANIM_DEATH) {
                boolean turningInPlace = locoState == EmberKnightBossEntity.LOCO_TURN_LEFT
                        || locoState == EmberKnightBossEntity.LOCO_TURN_RIGHT;
                float trackWeight;
                if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_NONE) {
                    trackWeight = 1.0f;
                } else if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_ANTICIPATION) {
                    trackWeight = 0.45f;
                } else if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_ACTIVE) {
                    trackWeight = 0.0f;
                } else {
                    trackWeight = 0.20f;
                }
                float rawHeadYawRad = Mth.clamp(headYaw, -52.0f, 52.0f) * Mth.DEG_TO_RAD * trackWeight;
                float rawHeadPitchRad = Mth.clamp(headPitch, -20.0f, 18.0f) * Mth.DEG_TO_RAD * trackWeight;

                rig.laggedHeadYawRad = EntityKeyframeAnimator.dampAngleRad(rig.laggedHeadYawRad, rawHeadYawRad, 16.0f, dtSec);
                rig.laggedBodyYawFollowRad = EntityKeyframeAnimator.dampAngleRad(rig.laggedBodyYawFollowRad, rig.laggedHeadYawRad, 5.8f, dtSec);
                rig.laggedHeadPitchRad = EntityKeyframeAnimator.damp(rig.laggedHeadPitchRad, rawHeadPitchRad, 14.0f, dtSec);
                rig.laggedBodyYawVel = EntityKeyframeAnimator.damp(rig.laggedBodyYawVel, bodyYawVel, 10.0f, dtSec);

                target.getOrCreate("waist").addRot(0.0f, -rig.laggedBodyYawFollowRad * (turningInPlace ? 0.18f : 0.12f), 0.0f);
                target.getOrCreate("chest").addRot(-rig.laggedHeadPitchRad * 0.16f, -rig.laggedBodyYawFollowRad * (turningInPlace ? 0.34f : 0.26f), 0.0f);
                target.getOrCreate("head").addRot(-rig.laggedHeadPitchRad * 0.52f, -rig.laggedHeadYawRad * 0.62f, 0.0f);

                if (attackPhase != EmberKnightBossEntity.ATTACK_PHASE_ACTIVE && Math.abs(rig.laggedBodyYawVel) > 0.002f) {
                    target.getOrCreate("arm_right").addRot(0.0f, rig.laggedBodyYawVel * 0.48f, -rig.laggedBodyYawVel * 0.22f);
                    target.getOrCreate("forearm_right").addRot(0.0f, rig.laggedBodyYawVel * 0.34f, 0.0f);
                    target.getOrCreate("cleaver_grip").addRot(0.0f, rig.laggedBodyYawVel * 0.28f, 0.0f);
                    target.getOrCreate("arm_left").addRot(0.0f, rig.laggedBodyYawVel * 0.42f, -rig.laggedBodyYawVel * 0.18f);
                }
            }

            // Full shoulder-weapon chain follow-through across stops, turns, and post-swing settling
            if (!dormantVigil && !petrified && animState != EmberKnightBossEntity.ANIM_DEATH) {
                EntityKeyframeAnimator.BoneHierarchy.propagateChainFollowThrough(
                        target, rig.prevTargetPose, CLEAVER_ARM_CHAIN, 0.24f, 0.62f
                );
                EntityKeyframeAnimator.BoneHierarchy.propagateChainFollowThrough(
                        target, rig.prevTargetPose, WHIP_ARM_CHAIN, 0.22f, 0.60f
                );
            }

            // Eski Nobetci: Unarmed Hesitation & Autonomous Right-Arm Lock Tremor
            if (recognitionWarm) {
                float lowerEase = EntityKeyframeAnimator.smoothstep(0.0f, 0.9f, animElapsedSec);
                target.getOrCreate("chest").addRot(-0.08f * lowerEase, 0.0f, 0.0f);
                target.getOrCreate("head").addRot(-0.14f * lowerEase, 0.0f, 0.0f);
                target.getOrCreate("arm_right").addRot(0.48f * lowerEase, 0.0f, 0.16f * lowerEase);
                target.getOrCreate("forearm_right").addRot(0.34f * lowerEase, 0.0f, 0.0f);
                target.getOrCreate("cleaver_grip").addRot(0.30f * lowerEase, 0.0f, 0.0f);
            } else if (recognitionLocked) {
                float tremorA = Mth.sin(ageSec * 52.0f);
                float tremorB = Mth.cos(ageSec * 68.0f);
                target.getOrCreate("chest").addRot(0.06f + tremorA * 0.025f, 0.0f, 0.0f);
                target.getOrCreate("arm_right").addRot(-0.44f + tremorA * 0.14f, -0.18f + tremorB * 0.09f, -0.22f + tremorA * 0.11f);
                target.getOrCreate("forearm_right").addRot(-0.32f + tremorB * 0.12f, 0.0f, 0.0f);
                target.getOrCreate("cleaver_grip").addRot(-0.24f + tremorA * 0.10f, 0.0f, 0.0f);
            }

            // Eski Nobetci: Exhaustion Posture (< 22% HP)
            if (exhausted && !dormantVigil && !petrified && animState != EmberKnightBossEntity.ANIM_DEATH) {
                target.getOrCreate("waist").addRot(-0.12f, 0.0f, 0.0f);
                target.getOrCreate("chest").addRot(-0.24f, 0.0f, -0.09f);
                target.getOrCreate("head").addRot(-0.12f, 0.0f, 0.0f);
                if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_NONE) {
                    float dragJitter = walkSpeed > 0.01f ? (Mth.sin(ageSec * 28.0f) * 0.035f) : 0.0f;
                    target.getOrCreate("arm_right").addRot(0.54f + dragJitter, 0.14f, 0.18f);
                    target.getOrCreate("forearm_right").addRot(0.40f + dragJitter, 0.0f, 0.0f);
                    target.getOrCreate("cleaver_grip").addRot(0.46f, 0.0f, 0.0f);
                }
            }

            rig.prevTargetPose.copyFrom(target);
        }

        // Smoothly damp and apply onto GeckoLib BoneSnapshots (freezes automatically when hitstopActive == true)
        float dampRate = (animState == EmberKnightBossEntity.ANIM_OBSIDIAN_SLAM
                || animState == EmberKnightBossEntity.ANIM_SWORD_CLEAVE
                || animState == EmberKnightBossEntity.ANIM_CORE_NOVA
                || animState == EmberKnightBossEntity.ANIM_PARRY_STAGGER) ? 28.0f : 14.0f;
        float smoothAlpha = EntityKeyframeAnimator.dampAlpha(dampRate, dtSec);
        EntityKeyframeAnimator.stepAndApplyToBoneSnapshots(
                snapshots, rig.targetPose, rig.smoothedPose, smoothAlpha, smoothAlpha, hitstopActive, true
        );

        // Keep detached floating dorsal shard bones permanently hidden
        for (String shardBone : SHARD_BONES) {
            snapshots.ifPresent(shardBone, shard -> shard.skipRender(true));
        }

        // Live spring-damper whip sway, ground/wall sensing, and 0.85m self-collision capsule
        float[] whipOffsets = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.WHIP_SEG_OFFSETS, (float[]) null);
        if (whipOffsets != null && whipOffsets.length == 18) {
            for (int i = 0; i < WHIP_SEG_BONES.length; i++) {
                final float rx = whipOffsets[i];
                final float ry = whipOffsets[6 + i];
                final float rz = whipOffsets[12 + i];
                snapshots.ifPresent(WHIP_SEG_BONES[i], seg -> {
                    seg.setRotX(seg.getRotX() + rx);
                    seg.setRotY(seg.getRotY() + ry);
                    seg.setRotZ(seg.getRotZ() + rz);
                });
            }
        }

        // Voldemort Ash-Flake Disintegration (Eldur only)
        float dissolveProgress = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.DISSOLVE_PROGRESS, 0.0f);
        if (dissolveProgress > 0.001f) {
            if (dissolveProgress > 0.34f) snapshots.ifPresent("whip_seg_6", b -> b.skipRender(true));
            if (dissolveProgress > 0.40f) snapshots.ifPresent("whip_seg_5", b -> b.skipRender(true));
            if (dissolveProgress > 0.46f) snapshots.ifPresent("whip_seg_4", b -> b.skipRender(true));
            if (dissolveProgress > 0.48f) snapshots.ifPresent("blade_tip", b -> b.skipRender(true));
            if (dissolveProgress > 0.52f) snapshots.ifPresent("whip_seg_3", b -> b.skipRender(true));
            if (dissolveProgress > 0.55f) {
                snapshots.ifPresent("boot_left", b -> b.skipRender(true));
                snapshots.ifPresent("boot_right", b -> b.skipRender(true));
            }
            if (dissolveProgress > 0.58f) {
                snapshots.ifPresent("whip_seg_2", b -> b.skipRender(true));
                snapshots.ifPresent("blade_base", b -> b.skipRender(true));
            }
            if (dissolveProgress > 0.64f) {
                snapshots.ifPresent("whip_seg_1", b -> b.skipRender(true));
                snapshots.ifPresent("whip_handle", b -> b.skipRender(true));
                snapshots.ifPresent("cleaver_grip", b -> b.skipRender(true));
            }
            if (dissolveProgress > 0.72f) {
                snapshots.ifPresent("knee_left", b -> b.skipRender(true));
                snapshots.ifPresent("knee_right", b -> b.skipRender(true));
                snapshots.ifPresent("forearm_left", b -> b.skipRender(true));
                snapshots.ifPresent("forearm_right", b -> b.skipRender(true));
            }
            if (dissolveProgress > 0.83f) {
                snapshots.ifPresent("leg_left", b -> b.skipRender(true));
                snapshots.ifPresent("leg_right", b -> b.skipRender(true));
                snapshots.ifPresent("arm_left", b -> b.skipRender(true));
                snapshots.ifPresent("arm_right", b -> b.skipRender(true));
            }
            if (dissolveProgress > 0.90f) {
                snapshots.ifPresent("head", b -> b.skipRender(true));
            }
            if (dissolveProgress > 0.94f) {
                snapshots.ifPresent("waist", b -> b.skipRender(true));
                snapshots.ifPresent("pelvis", b -> b.skipRender(true));
            }
            if (dissolveProgress > 0.96f) {
                snapshots.ifPresent("rib_left", b -> b.skipRender(true));
                snapshots.ifPresent("rib_right", b -> b.skipRender(true));
            }
            if (dissolveProgress > 0.99f) {
                snapshots.ifPresent("chest", b -> b.skipRender(true));
                snapshots.ifPresent("core_heart", b -> b.skipRender(true));
            }
        }
    }

    @Override
    public void preRenderPass(RenderPassInfo<LivingEntityRenderState> renderPassInfo, SubmitNodeCollector collector) {
        super.preRenderPass(renderPassInfo, collector);
        if (!renderPassInfo.willRender() || IrisCompat.isRenderingShadowPass()) {
            return;
        }

        GeoRenderState state = renderPassInfo.renderState();
        int entityId = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ENTITY_ID, -1);
        if (entityId < 0) {
            return;
        }

        boolean hitstopActive = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.HITSTOP_ACTIVE, false);

        float dissolveProgress = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.DISSOLVE_PROGRESS, 0.0f);
        if (dissolveProgress > 0.001f) {
            if (!hitstopActive) {
                attachDissolveBoneParticleEmitters(renderPassInfo, entityId, dissolveProgress);
            }
            return;
        }

        int animState = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ANIM_STATE, EmberKnightBossEntity.ANIM_IDLE);
        int attackPhase = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ATTACK_PHASE, EmberKnightBossEntity.ATTACK_PHASE_NONE);
        float rageRatio = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.RAGE_RATIO, 0.0f);
        float animElapsedSec = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ANIM_ELAPSED_SEC, 0.0f);
        boolean dormantVigil = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.DORMANT_VIGIL, false);
        boolean petrified = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.PETRIFIED, false);
        boolean exhausted = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.EXHAUSTED, false);

        String activeAttackId = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ACTIVE_ATTACK_ID, "");
        String bossDefId = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.BOSS_DEF_ID, "eldur");
        int stateTick = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.STATE_TICK, 0);
        var def = com.secretfire.entity.BossCombatGraphRegistry.getOrDefault(bossDefId);
        var activeNode = (activeAttackId != null && !activeAttackId.isEmpty()) ? def.getAttack(activeAttackId) : null;

        boolean inStrikeWindow = activeNode != null
                ? (stateTick >= activeNode.strikeStart() && stateTick <= activeNode.strikeEnd())
                : (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_ACTIVE);
        boolean activeStrike = !dormantVigil && !petrified && attackPhase == EmberKnightBossEntity.ATTACK_PHASE_ACTIVE;
        boolean swordActive = !dormantVigil && !petrified && inStrikeWindow
                && (animState == EmberKnightBossEntity.ANIM_SWORD_CLEAVE
                        || animState == EmberKnightBossEntity.ANIM_OBSIDIAN_SLAM
                        || animState == EmberKnightBossEntity.ANIM_POMMEL_SHOVE);
        boolean overcharged = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.OVERCHARGED_TIER, false);
        int trailColor = overcharged ? 0xFFFF381E : (activeNode != null ? activeNode.trailColor() : 0xFFFF8C24);
        boolean whipActive = (activeStrike && animState == EmberKnightBossEntity.ANIM_WHIP_LASH)
                || (!dormantVigil && !petrified && animState == EmberKnightBossEntity.ANIM_FIRESTORM_VORTEX
                        && animElapsedSec >= 0.42f && animElapsedSec <= 2.08f);

        float swordIntensity = swordActive ? Mth.clamp((overcharged ? 1.12f : 0.92f) + rageRatio * 0.30f, 0.0f, 1.38f) : 0.0f;
        float whipIntensity = whipActive ? Mth.clamp((overcharged ? 1.04f : 0.88f) + rageRatio * 0.28f, 0.0f, 1.28f) : 0.0f;

        boolean emitEmbeddedOrDraggedBladeSparks = !hitstopActive && !dormantVigil && !petrified
                && ((animState == EmberKnightBossEntity.ANIM_OBSIDIAN_SLAM && attackPhase == EmberKnightBossEntity.ATTACK_PHASE_RECOVERY)
                        || (exhausted && animState == EmberKnightBossEntity.ANIM_WALK));

        TrailSampleCapture capture = new TrailSampleCapture(
                entityId, swordActive, swordIntensity, hitstopActive, trailColor, !hitstopActive && whipActive, whipIntensity
        );
        final boolean lockdownActive = !dormantVigil && !petrified
                && state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.LOCKDOWN_PROTOCOL, false);
        final net.minecraft.core.BlockPos tetherAnchor =
                state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.TETHER_ANCHOR_POS, net.minecraft.core.BlockPos.ZERO);
        final boolean hasTetherAnchor = tetherAnchor != null && !net.minecraft.core.BlockPos.ZERO.equals(tetherAnchor);
        final boolean debugEnabled = BossDebugRenderer.isEnabled();
        String debugHitboxBone = "weapon_tip";
        if (debugEnabled || (lockdownActive && hasTetherAnchor)) {
            if (debugEnabled && activeNode != null && activeNode.hitboxBone() != null && !activeNode.hitboxBone().isEmpty()) {
                debugHitboxBone = activeNode.hitboxBone();
            }
            renderPassInfo.addBonePositionListener("core_heart", (worldPos, modelPos, localPos) -> {
                if (debugEnabled) {
                    BossDebugRenderer.recordCoreHeartBone(entityId, worldPos);
                }
                if (lockdownActive && hasTetherAnchor) {
                    BossHearthTetherRenderer.recordCoreTetherSample(entityId, worldPos, tetherAnchor, true);
                }
            });
            if (debugEnabled && !"weapon_base".equals(debugHitboxBone) && !"weapon_tip".equals(debugHitboxBone)) {
                renderPassInfo.addBonePositionListener(debugHitboxBone, (worldPos, modelPos, localPos) ->
                        BossDebugRenderer.recordHitboxBone(entityId, worldPos));
            }
        }
        if ((!lockdownActive || !hasTetherAnchor) && hasTetherAnchor) {
            Vec3 fallbackCore = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.WORLD_ORIGIN, (Vec3) null);
            if (fallbackCore != null) {
                BossHearthTetherRenderer.recordCoreTetherSample(entityId, fallbackCore.add(0.0, 1.45, 0.0), tetherAnchor, false);
            }
        }
        final boolean recordBaseAsHitbox = debugEnabled && "weapon_base".equals(debugHitboxBone);
        final boolean recordTipAsHitbox = debugEnabled && "weapon_tip".equals(debugHitboxBone);
        renderPassInfo.addBonePositionListener("weapon_base", (worldPos, modelPos, localPos) -> {
            capture.onSwordBase(worldPos);
            if (recordBaseAsHitbox) {
                BossDebugRenderer.recordHitboxBone(entityId, worldPos);
            }
        });
        renderPassInfo.addBonePositionListener("weapon_tip", (worldPos, modelPos, localPos) -> {
            capture.onSwordTip(worldPos);
            if (recordTipAsHitbox) {
                BossDebugRenderer.recordHitboxBone(entityId, worldPos);
            }
            if (emitEmbeddedOrDraggedBladeSparks) {
                emitClientBladeContactSparks(entityId, worldPos);
            }
        });
        renderPassInfo.addBonePositionListener("blade_base", (worldPos, modelPos, localPos) -> capture.onFallbackBase(worldPos));
        renderPassInfo.addBonePositionListener("blade_tip", (worldPos, modelPos, localPos) -> capture.onFallbackTip(worldPos));
        renderPassInfo.addBonePositionListener("whip_seg_5", (worldPos, modelPos, localPos) -> capture.onWhipMid(worldPos));
        renderPassInfo.addBonePositionListener("whip_seg_6", (worldPos, modelPos, localPos) -> capture.onWhipTip(worldPos));
    }

    private static void emitClientBladeContactSparks(int entityId, Vec3 bladeTipWorldPos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.level == null || bladeTipWorldPos == null) {
            return;
        }
        ClientLevel level = mc.level;
        long gameTick = level.getGameTime();
        Long prev = LAST_BLADE_SPARK_TICK.get(entityId);
        if (prev != null && prev == gameTick) {
            return;
        }
        LAST_BLADE_SPARK_TICK.put(entityId, gameTick);
        RandomSource rng = level.getRandom();
        for (int i = 0; i < 2; i++) {
            level.addParticle(
                    ParticleTypes.ELECTRIC_SPARK,
                    bladeTipWorldPos.x + (rng.nextDouble() - 0.5) * 0.18,
                    bladeTipWorldPos.y + 0.05 + rng.nextDouble() * 0.12,
                    bladeTipWorldPos.z + (rng.nextDouble() - 0.5) * 0.18,
                    (rng.nextDouble() - 0.5) * 0.10,
                    0.06 + rng.nextDouble() * 0.08,
                    (rng.nextDouble() - 0.5) * 0.10
            );
        }
    }

    private static final Map<Integer, Long> LAST_DISSOLVE_EMIT_TICK = new ConcurrentHashMap<>();

    private void attachDissolveBoneParticleEmitters(
            RenderPassInfo<LivingEntityRenderState> renderPassInfo,
            int entityId,
            float dissolveProgress
    ) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.level == null) {
            return;
        }
        ClientLevel level = mc.level;
        long gameTick = level.getGameTime();
        Long prevTick = LAST_DISSOLVE_EMIT_TICK.get(entityId);
        if (prevTick != null && prevTick == gameTick) {
            return;
        }
        LAST_DISSOLVE_EMIT_TICK.put(entityId, gameTick);
        if (dissolveProgress >= 0.99f) {
            LAST_DISSOLVE_EMIT_TICK.remove(entityId);
        }

        RandomSource rng = level.getRandom();

        if (dissolveProgress < 0.58f) {
            addBoneAshListener(renderPassInfo, level, rng, "blade_tip", 0.24f, 0.22f);
            addBoneAshListener(renderPassInfo, level, rng, "whip_seg_4", 0.22f, 0.18f);
            addBoneAshListener(renderPassInfo, level, rng, "boot_left", 0.22f, 0.20f);
            addBoneAshListener(renderPassInfo, level, rng, "boot_right", 0.22f, 0.20f);
        }
        if (dissolveProgress >= 0.18f && dissolveProgress < 0.82f) {
            addBoneAshListener(renderPassInfo, level, rng, "forearm_left", 0.24f, 0.22f);
            addBoneAshListener(renderPassInfo, level, rng, "forearm_right", 0.24f, 0.22f);
            addBoneAshListener(renderPassInfo, level, rng, "knee_left", 0.22f, 0.20f);
            addBoneAshListener(renderPassInfo, level, rng, "knee_right", 0.22f, 0.20f);
            addBoneAshListener(renderPassInfo, level, rng, "arm_left", 0.24f, 0.24f);
            addBoneAshListener(renderPassInfo, level, rng, "arm_right", 0.24f, 0.24f);
        }
        if (dissolveProgress >= 0.38f) {
            addBoneAshListener(renderPassInfo, level, rng, "head", 0.28f, 0.24f);
            addBoneAshListener(renderPassInfo, level, rng, "chest", 0.32f, 0.30f);
            addBoneAshListener(renderPassInfo, level, rng, "core_heart", 0.28f, 0.22f);
        }
    }

    private static void addBoneAshListener(
            RenderPassInfo<LivingEntityRenderState> renderPassInfo,
            ClientLevel level,
            RandomSource rng,
            String boneName,
            float spawnChance,
            float spread
    ) {
        renderPassInfo.addBonePositionListener(boneName, (worldPos, modelPos, localPos) -> {
            if (rng.nextFloat() > spawnChance) {
                return;
            }
            double px = worldPos.x + (rng.nextDouble() - 0.5) * spread;
            double py = worldPos.y + (rng.nextDouble() - 0.4) * spread;
            double pz = worldPos.z + (rng.nextDouble() - 0.5) * spread;

            double vx = (rng.nextDouble() - 0.5) * 0.018;
            double vy = 0.020 + rng.nextDouble() * 0.010;
            double vz = (rng.nextDouble() - 0.5) * 0.018;

            level.addParticle(
                    rng.nextFloat() < 0.22f ? ParticleTypes.WHITE_ASH : ParticleTypes.ASH,
                    px, py, pz,
                    vx, vy, vz
            );
        });
    }

    private static final class TrailSampleCapture {
        private final int entityId;
        private final boolean swordActive;
        private final float swordIntensity;
        private final boolean hitstopActive;
        private final int trailColorRgb;
        private final boolean whipActive;
        private final float whipIntensity;

        private Vec3 swordBase;
        private Vec3 swordTip;
        private Vec3 whipMid;
        private Vec3 whipTip;
        private boolean swordFlushed = false;
        private boolean whipFlushed = false;

        private TrailSampleCapture(
                int entityId,
                boolean swordActive,
                float swordIntensity,
                boolean hitstopActive,
                int trailColorRgb,
                boolean whipActive,
                float whipIntensity
        ) {
            this.entityId = entityId;
            this.swordActive = swordActive;
            this.swordIntensity = swordIntensity;
            this.hitstopActive = hitstopActive;
            this.trailColorRgb = trailColorRgb;
            this.whipActive = whipActive;
            this.whipIntensity = whipIntensity;
        }

        void onSwordBase(Vec3 worldPos) {
            this.swordBase = worldPos;
            tryFlushSword();
        }

        void onSwordTip(Vec3 worldPos) {
            this.swordTip = worldPos;
            tryFlushSword();
        }

        void onFallbackBase(Vec3 worldPos) {
            if (this.swordBase == null) {
                onSwordBase(worldPos);
            }
        }

        void onFallbackTip(Vec3 worldPos) {
            if (this.swordTip == null) {
                onSwordTip(worldPos);
            }
        }

        void onWhipMid(Vec3 worldPos) {
            this.whipMid = worldPos;
            tryFlushWhip();
        }

        void onWhipTip(Vec3 worldPos) {
            this.whipTip = worldPos;
            tryFlushWhip();
        }

        private void tryFlushSword() {
            if (!this.swordFlushed && this.swordBase != null && this.swordTip != null) {
                this.swordFlushed = true;
                WeaponSlashTrailRenderer.recordSample(
                        this.entityId,
                        this.swordBase,
                        this.swordTip,
                        this.swordActive,
                        this.hitstopActive,
                        this.swordIntensity,
                        this.trailColorRgb
                );
            }
        }

        private void tryFlushWhip() {
            if (!this.whipFlushed && this.whipMid != null && this.whipTip != null) {
                this.whipFlushed = true;
                BossWeaponTrailRenderer.recordWhipSample(
                        this.entityId,
                        this.whipMid,
                        this.whipTip,
                        this.whipActive,
                        this.whipIntensity
                );
            }
        }
    }

    private static final class EmissiveColossusGeoLayer<E extends EmberKnightBossEntity>
            extends GeoRenderLayer<E, Void, LivingEntityRenderState> {

        private final EmberKnightBossRenderer<E> parentRenderer;

        private EmissiveColossusGeoLayer(EmberKnightBossRenderer<E> renderer) {
            super(renderer);
            this.parentRenderer = renderer;
        }

        @Override
        public void submitRenderTask(
                RenderPassInfo<LivingEntityRenderState> renderPassInfo,
                SubmitNodeCollector collector
        ) {
            if (!renderPassInfo.willRender() || IrisCompat.isRenderingShadowPass()) {
                return;
            }
            GeoRenderState state = renderPassInfo.renderState();
            boolean dormantVigil = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.DORMANT_VIGIL, false);
            boolean petrified = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.PETRIFIED, false);
            boolean emberClaimed = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.EMBER_CLAIMED, false);
            if (dormantVigil || (petrified && emberClaimed)) {
                return;
            }

            int animState = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ANIM_STATE, EmberKnightBossEntity.ANIM_IDLE);
            int attackPhase = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ATTACK_PHASE, EmberKnightBossEntity.ATTACK_PHASE_NONE);
            float coreCharge = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.CORE_CHARGE, 0.4f);
            float rageRatio = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.RAGE_RATIO, 0.0f);
            float ageSec = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.AGE_SEC, 0.0f);
            float animElapsedSec = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ANIM_ELAPSED_SEC, 0.0f);
            int phase = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.PHASE, 1);
            float dissolveProgress = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.DISSOLVE_PROGRESS, 0.0f);
            boolean exhausted = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.EXHAUSTED, false);
            boolean recognitionWarm = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.RECOGNITION_WARM, false);
            boolean recognitionLocked = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.RECOGNITION_LOCKED, false);

            int emissiveArgb = this.parentRenderer.computeEmissiveColor(
                    state, animState, attackPhase, phase, animElapsedSec, coreCharge, rageRatio, ageSec, dissolveProgress,
                    petrified, exhausted, recognitionWarm, recognitionLocked
            );
            if (ARGB.alpha(emissiveArgb) <= 2) {
                return;
            }

            Identifier emissiveTex = this.parentRenderer.getEmissiveTexture(state);
            EmissiveGlowLayer.submitEmissiveModelPass(
                    renderPassInfo, collector, emissiveTex, emissiveArgb, 0.002f
            );
        }

        private static int computeEmissiveArgb(
                int animState,
                int attackPhase,
                int phase,
                float animElapsedSec,
                float coreCharge,
                float rageRatio,
                float ageSec,
                float dissolveProgress,
                boolean petrified,
                boolean exhausted,
                boolean recognitionWarm,
                boolean recognitionLocked,
                boolean overheated
        ) {
            if (dissolveProgress > 0.001f) {
                float fade = Mth.clamp(1.0f - (dissolveProgress / 0.72f), 0.0f, 1.0f);
                fade = fade * fade;
                float pulse = 0.65f + 0.35f * (0.5f + 0.5f * Mth.sin(ageSec * 3.0f));
                return phase >= 2
                        ? ARGB.colorFromFloat(fade * pulse * 0.72f, 0.85f, 0.78f, 0.54f)
                        : ARGB.colorFromFloat(fade * pulse * 0.68f, 0.72f, 0.29f, 0.08f);
            }
            if (petrified) {
                float emberPulse = 0.56f + 0.30f * (0.5f + 0.5f * Mth.sin(ageSec * 2.4f));
                return ARGB.colorFromFloat(emberPulse, 1.0f, 0.72f, 0.24f);
            }
            if (recognitionWarm) {
                float calmBreath = 0.62f + 0.22f * (0.5f + 0.5f * Mth.sin(ageSec * 1.6f));
                return ARGB.colorFromFloat(calmBreath, 1.0f, 0.78f, 0.34f);
            }
            if (recognitionLocked) {
                float lockSurge = 0.86f + 0.14f * (0.5f + 0.5f * Mth.sin(ageSec * 11.5f));
                return ARGB.colorFromFloat(lockSurge, 1.0f, 0.94f, 0.82f);
            }
            if (exhausted) {
                float uneven = 0.5f + 0.34f * Mth.sin(ageSec * 1.9f) + 0.16f * Mth.sin(ageSec * 7.3f);
                float alpha = Mth.clamp(0.14f + uneven * 0.28f, 0.10f, 0.44f);
                return phase >= 2
                        ? ARGB.colorFromFloat(alpha, 1.0f, 0.92f, 0.68f)
                        : ARGB.colorFromFloat(alpha, 0.92f, 0.54f, 0.26f);
            }

            float hbFreq = 2.6f + rageRatio * 4.2f
                    + ((animState == EmberKnightBossEntity.ANIM_STAGGER || animState == EmberKnightBossEntity.ANIM_PARRY_STAGGER) ? 5.2f : 0.0f);
            float heartbeat = 0.5f + 0.5f * Mth.sin(ageSec * hbFreq);

            float intensity = 0.22f
                    + Math.max(coreCharge, rageRatio) * 0.20f
                    + heartbeat * (0.09f + rageRatio * 0.13f);

            boolean phase2Gold = phase >= 2 || animState == EmberKnightBossEntity.ANIM_PHASE_SHIFT;
            float r = 1.0f;
            float g = phase2Gold ? 0.94f : 0.68f;
            float b = phase2Gold ? 0.72f : 0.30f;

            if (animState == EmberKnightBossEntity.ANIM_PHASE_SHIFT) {
                float ramp = Mth.clamp(animElapsedSec / 1.55f, 0.0f, 1.0f);
                g = Mth.lerp(ramp, 0.74f, 0.94f);
                b = Mth.lerp(ramp, 0.36f, 0.72f);
                intensity = animElapsedSec >= 1.40f ? 1.0f : Mth.lerp(ramp, 0.48f, 0.96f);
            } else {
                if (phase >= 2) {
                    intensity = Math.max(intensity, 0.68f + 0.16f * heartbeat);
                }
                if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_ANTICIPATION) {
                    boolean slamTelegraph = animState == EmberKnightBossEntity.ANIM_OBSIDIAN_SLAM;
                    boolean coreChargeTelegraph = animState == EmberKnightBossEntity.ANIM_CORE_NOVA;
                    intensity += (slamTelegraph || coreChargeTelegraph) ? (0.22f + coreCharge * 0.24f) : 0.16f;
                    if (!phase2Gold) {
                        g = (slamTelegraph || coreChargeTelegraph) ? 0.86f : 0.80f;
                        b = (slamTelegraph || coreChargeTelegraph) ? 0.56f : 0.48f;
                    }
                } else if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_ACTIVE) {
                    intensity += 0.28f;
                    if (!phase2Gold) {
                        g = 0.88f;
                        b = 0.62f;
                    }
                } else if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_RECOVERY) {
                    // Dorsal thermal core weakpoint exposed glow during recovery window
                    intensity += 0.24f + 0.14f * heartbeat;
                    g = phase2Gold ? 0.96f : 0.84f;
                    b = phase2Gold ? 0.78f : 0.44f;
                }

                if (animState == EmberKnightBossEntity.ANIM_STAGGER
                        || animState == EmberKnightBossEntity.ANIM_PARRY_STAGGER
                        || animState == EmberKnightBossEntity.ANIM_CORE_NOVA
                        || animState == EmberKnightBossEntity.ANIM_FIRESTORM_VORTEX) {
                    intensity += 0.24f + 0.12f * heartbeat;
                    if (!phase2Gold) {
                        g = 0.86f;
                        b = 0.56f;
                    }
                } else if (animState == EmberKnightBossEntity.ANIM_DEATH) {
                    intensity *= 0.68f + 0.32f * heartbeat;
                }
                if (overheated) {
                    float overloadSurge = 0.5f + 0.5f * Mth.sin(ageSec * 12.0f);
                    intensity = Math.max(intensity + 0.20f, 0.72f + 0.22f * overloadSurge);
                    g = Math.max(g, 0.90f);
                    b = Math.max(b, 0.66f);
                }
            }

            float alpha = Mth.clamp(intensity, 0.0f, 1.0f);
            return ARGB.colorFromFloat(alpha, r, g, b);
        }
    }

    /** Entity ids restart in every world; clears per-entity rig memory so a new mob never inherits an old pose. */
    public static void resetClientState() {
        RIG_STATES.clear();
        LAST_BLADE_SPARK_TICK.clear();
        LAST_DISSOLVE_EMIT_TICK.clear();
    }
}
