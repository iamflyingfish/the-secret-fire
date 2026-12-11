package com.secretfire.client;

import com.geckolib.renderer.base.BoneSnapshots;
import com.geckolib.renderer.base.GeoRenderState;
import com.geckolib.renderer.base.RenderPassInfo;
import com.secretfire.client.EntityKeyframeAnimator.BoneHierarchy;
import com.secretfire.client.EntityKeyframeAnimator.PoseMap;
import com.secretfire.entity.EmberKnightBossEntity;
import com.secretfire.entity.FirstWatchmanEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dedicated GeckoLib 5.5.7 renderer for Eski Nobetci ({@link FirstWatchmanEntity}) with
 * {@link EntityKeyframeAnimator} additive hierarchy layering:
 * <ul>
 *   <li>Uses {@link FirstWatchmanModel} ({@code secretfire:first_watchman}) with the cold rusted iron,
 *       oxidized metal, and hoarfrost texture ({@code first_watchman.png}), switching to the carved
 *       basalt and frozen iron monument texture ({@code first_watchman_petrified.png}) when petrified.</li>
 *   <li>Renders the inner furnace heart behind the vertical iron chest grate and the 3 dorsal
 *       iridium energy sockets via {@code first_watchman_emissive.png} with a slow, heavy heartbeat pulse
 *       (extinguishing completely when petrified into a stone monument).</li>
 *   <li>Applies Eski Nobetci's permanent hunched blacksmith-guardian silhouette, exhausted cleaver-drag sag,
 *       and asymmetric shoulder-arm follow-through via {@link EntityKeyframeAnimator}.</li>
 * </ul>
 */
public final class FirstWatchmanRenderer extends EmberKnightBossRenderer<FirstWatchmanEntity> {
    private static final Identifier WATCHMAN_EMISSIVE_TEX =
            Identifier.fromNamespaceAndPath("secretfire", "textures/entity/first_watchman_emissive.png");

    private static final List<String> WATCHMAN_CLEAVER_CHAIN =
            List.of("waist", "chest", "arm_right", "forearm_right", "cleaver_grip");
    private static final List<String> WATCHMAN_DORSAL_CHAIN =
            List.of("pelvis", "waist", "chest", "arm_left");
    private static final Map<Integer, WatchmanRigMemory> PREV_ADDITIVE_POSES = new ConcurrentHashMap<>();
    private static final PoseMap SCRATCH_ADDITIVE = new PoseMap();

    private static final class WatchmanRigMemory {
        final PoseMap prevPose = new PoseMap();
        float laggedTurnInertiaRad = 0.0f;
        float smoothHunchWeight = -1.0f;
        float smoothExhaustedWeight = -1.0f;
        float lastAgeSec = -1.0f;
    }

    public FirstWatchmanRenderer(EntityRendererProvider.Context context) {
        super(context, new FirstWatchmanModel());
    }

    @Override
    protected Identifier getEmissiveTexture(GeoRenderState renderState) {
        return WATCHMAN_EMISSIVE_TEX;
    }

    @Override
    public int getRenderColor(FirstWatchmanEntity animatable, Void relatedObject, float partialTick) {
        if (animatable.isPetrifiedMonument()
                || animatable.getAnimState() == EmberKnightBossEntity.ANIM_PETRIFIED_MONUMENT) {
            return ARGB.color(255, 255, 255, 255);
        }
        return super.getRenderColor(animatable, relatedObject, partialTick);
    }

    @Override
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
        if (petrified || animState == EmberKnightBossEntity.ANIM_PETRIFIED_MONUMENT) {
            return 0;
        }

        // Slow, heavy blacksmith furnace heartbeat rhythm (~3.2s cycle with primary systole + secondary diastole thump)
        float cycle = (ageSec * 0.3125f) % 1.0f;
        float systole = (float) Math.exp(-Math.pow((cycle - 0.18f) / 0.075f, 2.0));
        float diastole = 0.62f * (float) Math.exp(-Math.pow((cycle - 0.36f) / 0.095f, 2.0));
        float slowHeartbeat = Mth.clamp(systole + diastole, 0.0f, 1.0f);

        if (recognitionWarm) {
            float alpha = Mth.clamp(0.46f + 0.32f * slowHeartbeat, 0.25f, 0.85f);
            return ARGB.colorFromFloat(alpha, 1.0f, 0.74f, 0.32f);
        }
        if (recognitionLocked) {
            float lockPulse = 0.72f + 0.24f * slowHeartbeat;
            return ARGB.colorFromFloat(lockPulse, 1.0f, 0.86f, 0.56f);
        }
        if (exhausted) {
            float alpha = Mth.clamp(0.16f + 0.30f * slowHeartbeat, 0.12f, 0.48f);
            return ARGB.colorFromFloat(alpha, 0.94f, 0.52f, 0.22f);
        }

        float baseAlpha = 0.34f + coreCharge * 0.18f + slowHeartbeat * 0.34f;
        if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_ANTICIPATION) {
            baseAlpha += 0.10f;
        } else if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_ACTIVE) {
            baseAlpha += 0.16f;
        } else if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_RECOVERY) {
            baseAlpha += 0.24f;
        }
        boolean overheated = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.OVERHEATED, false);
        if (overheated) {
            float overloadPulse = 0.5f + 0.5f * Mth.sin(ageSec * 11.5f);
            float alpha = Mth.clamp(Math.max(baseAlpha + 0.22f, 0.74f + 0.22f * overloadPulse), 0.30f, 1.0f);
            return ARGB.colorFromFloat(alpha, 1.0f, 0.84f, 0.46f);
        }
        float alpha = Mth.clamp(baseAlpha, 0.22f, 0.92f);
        return ARGB.colorFromFloat(alpha, 1.0f, 0.66f, 0.26f);
    }

    @Override
    public void adjustModelBonesForRender(
            RenderPassInfo<LivingEntityRenderState> renderPassInfo,
            BoneSnapshots snapshots
    ) {
        super.adjustModelBonesForRender(renderPassInfo, snapshots);

        GeoRenderState state = renderPassInfo.renderState();
        int entityId = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.ENTITY_ID, 0);
        boolean petrified = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.PETRIFIED, false);
        boolean exhausted = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.EXHAUSTED, false);
        boolean dormantVigil = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.DORMANT_VIGIL, false);
        boolean weaponStuck = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.WEAPON_STUCK_RECOVERY, false);
        int brokenTethers = state.getOrDefaultGeckolibData(FirstWatchmanModel.BROKEN_TETHERS, 0);
        float ageSec = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.AGE_SEC, 0.0f);

        // 1. Asymmetric Blacksmith-Guardian Silhouette & smoothly interpolated exhausted cleaver sag
        PoseMap additive = SCRATCH_ADDITIVE;
        additive.resetAll();

        EntityKeyframeAnimator.pruneMap(PREV_ADDITIVE_POSES, 32, entityId);
        WatchmanRigMemory mem = PREV_ADDITIVE_POSES.computeIfAbsent(entityId, id -> new WatchmanRigMemory());
        float dtSec = (mem.lastAgeSec >= 0.0f && Math.abs(ageSec - mem.lastAgeSec) > 1.0e-5f)
                ? Mth.clamp(ageSec - mem.lastAgeSec, 0.001f, 0.05f)
                : (1.0f / 60.0f);

        float targetHunch = exhausted ? 1.35f : (dormantVigil ? 0.70f : 1.0f);
        float targetExhausted = exhausted ? 1.0f : 0.0f;
        if (mem.smoothHunchWeight < 0.0f) {
            mem.smoothHunchWeight = targetHunch;
            mem.smoothExhaustedWeight = targetExhausted;
        } else if (!petrified && Math.abs(ageSec - mem.lastAgeSec) > 1.0e-5f) {
            mem.smoothHunchWeight = EntityKeyframeAnimator.damp(mem.smoothHunchWeight, targetHunch, 5.5f, dtSec);
            mem.smoothExhaustedWeight = EntityKeyframeAnimator.damp(mem.smoothExhaustedWeight, targetExhausted, 4.5f, dtSec);
        }

        float hunchWeight = mem.smoothHunchWeight;
        float exhaustedWeight = mem.smoothExhaustedWeight;
        float breathCycle = EntityKeyframeAnimator.easeInOutSine(0.5f - 0.5f * Mth.cos(ageSec * 1.4f));
        additive.getOrCreate("waist").setRot(-0.07f * hunchWeight, 0.0f, -0.035f * hunchWeight);
        additive.getOrCreate("chest").setRot(-0.12f * hunchWeight - breathCycle * 0.025f, 0.0f, -0.055f * hunchWeight);
        additive.getOrCreate("head").setRot(-0.06f * hunchWeight + breathCycle * 0.015f, 0.0f, 0.0f);
        additive.getOrCreate("arm_right").setPos(0.0f, -0.75f * hunchWeight, 0.0f);
        if (exhaustedWeight > 0.01f) {
            // Smoothly blend dragging cleaver arm and limp wrist follow-through below 22% HP
            additive.getOrCreate("arm_right").addRot(0.14f * exhaustedWeight, 0.0f, 0.08f * exhaustedWeight);
            additive.getOrCreate("forearm_right").setRot(0.18f * exhaustedWeight, 0.0f, 0.0f);
            additive.getOrCreate("cleaver_grip").setRot(0.20f * exhaustedWeight, 0.0f, 0.0f);
        }

        float bodyYawVel = state.getOrDefaultGeckolibData(ObsidianColossusGeoModel.BODY_YAW_VEL, 0.0f);
        if (!petrified && !dormantVigil && mem.lastAgeSec >= 0.0f && Math.abs(ageSec - mem.lastAgeSec) > 1.0e-5f) {
            mem.laggedTurnInertiaRad = EntityKeyframeAnimator.dampAngleRad(
                    mem.laggedTurnInertiaRad, Mth.clamp(bodyYawVel * 1.35f, -0.34f, 0.34f), 8.5f, dtSec
            );
        }
        additive.getOrCreate("chest").addRot(0.0f, mem.laggedTurnInertiaRad * 0.22f, -mem.laggedTurnInertiaRad * 0.14f);
        additive.getOrCreate("arm_right").addRot(0.0f, mem.laggedTurnInertiaRad * 0.42f, -mem.laggedTurnInertiaRad * 0.18f);
        additive.getOrCreate("cleaver_grip").addRot(0.0f, mem.laggedTurnInertiaRad * 0.30f, 0.0f);
        BoneHierarchy.propagateChainFollowThrough(additive, mem.prevPose, WATCHMAN_CLEAVER_CHAIN, 0.24f, 0.60f);
        BoneHierarchy.propagateChainFollowThrough(additive, mem.prevPose, WATCHMAN_DORSAL_CHAIN, 0.20f, 0.56f);
        if (Math.abs(ageSec - mem.lastAgeSec) > 1.0e-5f) {
            mem.prevPose.copyFrom(additive);
            mem.lastAgeSec = ageSec;
        }

        // 2. Slow heartbeat expansion on the inner furnace heart behind the vertical chest grate
        if (petrified) {
            snapshots.ifPresent("core_heart", heart -> heart.skipRender(true));
        } else {
            float cycle = (ageSec * 0.3125f) % 1.0f;
            float systole = (float) Math.exp(-Math.pow((cycle - 0.18f) / 0.075f, 2.0));
            float diastole = 0.62f * (float) Math.exp(-Math.pow((cycle - 0.36f) / 0.095f, 2.0));
            float pulse = EntityKeyframeAnimator.easeOutCubic(Mth.clamp(systole + diastole, 0.0f, 1.0f));
            float scale = weaponStuck ? (1.30f + 0.10f * Mth.sin(ageSec * 14.0f)) : (0.94f + pulse * 0.12f);
            snapshots.ifPresent("core_heart", heart -> heart.skipRender(false));
            additive.getOrCreate("core_heart").setScale(scale, scale, scale);
        }

        EntityKeyframeAnimator.applyToBoneSnapshots(snapshots, additive, true);

        // 3. Dorsal Iridium Energy Tether Sockets (extinguish one by one as the 3 arena monolith tethers snap)
        boolean hideSocket1 = petrified || brokenTethers >= 1;
        boolean hideSocket2 = petrified || brokenTethers >= 2;
        boolean hideSocket3 = petrified || brokenTethers >= 3;
        snapshots.ifPresent("socket_glow_1", b -> b.skipRender(hideSocket1));
        snapshots.ifPresent("socket_glow_2", b -> b.skipRender(hideSocket2));
        snapshots.ifPresent("socket_glow_3", b -> b.skipRender(hideSocket3));

        // 4. Dorsal Ice & Basalt Crust Slabs (shatter and fall off when HP drops below 22% in Exhaustion Phase)
        snapshots.ifPresent("back_frost_crust", b -> b.skipRender(exhausted));
    }

    /** Entity ids restart in every world; clears per-entity rig memory so a new mob never inherits an old pose. */
    public static void resetClientState() {
        PREV_ADDITIVE_POSES.clear();
    }
}
