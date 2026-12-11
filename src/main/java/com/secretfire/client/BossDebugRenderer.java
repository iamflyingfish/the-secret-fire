package com.secretfire.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.secretfire.entity.BossCombatGraphRegistry;
import com.secretfire.entity.EmberKnightBossEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side 3D debug wireframe renderer toggled by {@code /secretfire bossdebug}.
 * <p>
 * Renders thin Iris/Vanilla-compatible {@link RenderTypes#lines()} overlays:
 * <ul>
 *   <li>Active {@code hitbox_bone} sphere colored Yellow (anticipation), Red (active strike),
 *       or Green (exposed recovery).</li>
 *   <li>Green weakpoint sphere around {@code core_heart} when weakpoint is exposed.</li>
 *   <li>Look-direction ray and 45-degree frontal armor deflection cone rays.</li>
 * </ul>
 */
public final class BossDebugRenderer {
    private static final int CIRCLE_SEGMENTS = 18;
    private static final float LINE_WIDTH = 2.0f;
    private static final long STALE_NANOS = 750_000_000L;

    private static volatile boolean enabled = false;
    private static final Map<Integer, DebugPose> POSES = new ConcurrentHashMap<>();

    private static final class DebugPose {
        Vec3 hitboxBoneWorld;
        Vec3 coreHeartWorld;
        long updatedNanos;
    }

    private BossDebugRenderer() {
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        if (!value) {
            POSES.clear();
        }
    }

    public static void reset() {
        enabled = false;
        POSES.clear();
    }

    public static void clearPoses() {
        POSES.clear();
    }

    public static void recordHitboxBone(int entityId, Vec3 worldPos) {
        if (!enabled || worldPos == null) {
            return;
        }
        DebugPose pose = getOrCreatePose(entityId);
        pose.hitboxBoneWorld = worldPos;
        pose.updatedNanos = System.nanoTime();
    }

    public static void recordCoreHeartBone(int entityId, Vec3 worldPos) {
        if (!enabled || worldPos == null) {
            return;
        }
        DebugPose pose = getOrCreatePose(entityId);
        pose.coreHeartWorld = worldPos;
        pose.updatedNanos = System.nanoTime();
    }

    private static DebugPose getOrCreatePose(int entityId) {
        DebugPose pose = POSES.computeIfAbsent(entityId, id -> new DebugPose());
        if (POSES.size() > 32) {
            POSES.clear();
            POSES.put(entityId, pose);
        }
        return pose;
    }

    public static void captureGeoCreatureBones(
            com.geckolib.renderer.base.RenderPassInfo<?> renderPassInfo,
            int entityId,
            String defId,
            String activeAttackId,
            String fallbackHitboxBone,
            String weakpointBone
    ) {
        if (!enabled || entityId < 0 || renderPassInfo == null || !renderPassInfo.willRender()) {
            return;
        }
        BossCombatGraphRegistry.BossDefinition def = BossCombatGraphRegistry.getOrDefault(defId);
        BossCombatGraphRegistry.AttackNode activeNode = (activeAttackId != null && !activeAttackId.isEmpty())
                ? def.getAttack(activeAttackId)
                : null;
        String hitboxBone = (activeNode != null && activeNode.hitboxBone() != null && !activeNode.hitboxBone().isEmpty())
                ? activeNode.hitboxBone()
                : fallbackHitboxBone;
        if (hitboxBone != null && !hitboxBone.isEmpty()) {
            renderPassInfo.addBonePositionListener(hitboxBone, (worldPos, modelPos, localPos) ->
                    recordHitboxBone(entityId, worldPos));
        }
        if (weakpointBone != null && !weakpointBone.isEmpty()) {
            renderPassInfo.addBonePositionListener(weakpointBone, (worldPos, modelPos, localPos) ->
                    recordCoreHeartBone(entityId, worldPos));
        }
    }

    public static void submitDebugOverlay(
            int entityId,
            Vec3 entityWorldPos,
            float bodyYawDeg,
            int attackPhase,
            int stateTick,
            boolean weakpointOpen,
            String activeAttackId,
            String bossDefId,
            PoseStack poseStack,
            SubmitNodeCollector collector
    ) {
        submitDebugOverlayScaled(
                entityId, entityWorldPos, bodyYawDeg, attackPhase, stateTick, weakpointOpen,
                activeAttackId, bossDefId, 1.45, 1.75, 1.45, 0.68,
                1.95f, 1.40f, 3.8f, 3.2f,
                poseStack, collector
        );
    }

    public static void submitCreatureDebugOverlay(
            int entityId,
            Vec3 entityWorldPos,
            float bodyYawDeg,
            int attackPhase,
            int stateTick,
            boolean weakpointOpen,
            String activeAttackId,
            String defId,
            float eyeHeight,
            float coneRadius,
            PoseStack poseStack,
            SubmitNodeCollector collector
    ) {
        submitDebugOverlayScaled(
                entityId, entityWorldPos, bodyYawDeg, attackPhase, stateTick, weakpointOpen,
                activeAttackId, defId, Math.max(0.45, coneRadius * 0.42), eyeHeight, Math.max(0.30, eyeHeight * 0.72),
                Math.max(0.38, coneRadius * 0.24), eyeHeight, Math.max(0.25f, eyeHeight * 0.68f),
                coneRadius + 0.55f, coneRadius,
                poseStack, collector
        );
    }

    private static void submitDebugOverlayScaled(
            int entityId,
            Vec3 entityWorldPos,
            float bodyYawDeg,
            int attackPhase,
            int stateTick,
            boolean weakpointOpen,
            String activeAttackId,
            String bossDefId,
            double fallbackForward,
            double fallbackUp,
            double fallbackWeakY,
            double weakRadius,
            float lookY,
            float coneY,
            float lookLen,
            float coneLen,
            PoseStack poseStack,
            SubmitNodeCollector collector
    ) {
        if (!enabled || entityWorldPos == null || poseStack == null || collector == null) {
            return;
        }
        DebugPose debugPose = POSES.get(entityId);
        long now = System.nanoTime();
        if (debugPose != null && now - debugPose.updatedNanos > STALE_NANOS) {
            POSES.remove(entityId);
            debugPose = null;
        }

        BossCombatGraphRegistry.BossDefinition def = BossCombatGraphRegistry.getOrDefault(bossDefId);
        BossCombatGraphRegistry.AttackNode node = (activeAttackId != null && !activeAttackId.isEmpty())
                ? def.getAttack(activeAttackId)
                : null;
        double hitboxRadius = (node != null && node.hitboxRadius() > 0.05) ? node.hitboxRadius() : 0.72;

        final int r;
        final int g;
        final int b;
        final int a;
        if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_ACTIVE) {
            r = 255; g = 48; b = 40; a = 245;
        } else if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_ANTICIPATION) {
            r = 255; g = 216; b = 45; a = 245;
        } else if (attackPhase == EmberKnightBossEntity.ATTACK_PHASE_RECOVERY || weakpointOpen) {
            r = 55; g = 255; b = 96; a = 245;
        } else {
            r = 150; g = 180; b = 215; a = 190;
        }

        Vec3 fallbackTip = computeForwardPoint(entityWorldPos, bodyYawDeg, fallbackForward, fallbackUp);
        Vec3 hitboxWorld = (debugPose != null && debugPose.hitboxBoneWorld != null)
                ? debugPose.hitboxBoneWorld
                : fallbackTip;
        Vec3 coreWorld = (debugPose != null && debugPose.coreHeartWorld != null)
                ? debugPose.coreHeartWorld
                : entityWorldPos.add(0.0, fallbackWeakY, 0.0);

        final double hx = hitboxWorld.x - entityWorldPos.x;
        final double hy = hitboxWorld.y - entityWorldPos.y;
        final double hz = hitboxWorld.z - entityWorldPos.z;
        final double cx = coreWorld.x - entityWorldPos.x;
        final double cy = coreWorld.y - entityWorldPos.y;
        final double cz = coreWorld.z - entityWorldPos.z;
        final double radius = hitboxRadius;
        final boolean showWeakpoint = weakpointOpen;
        final float yawDeg = bodyYawDeg;
        final BossTelegraphRenderer.TelegraphSpec telegraph = BossTelegraphRenderer.resolveSpec(
                bossDefId, activeAttackId, attackPhase, stateTick, bodyYawDeg
        );

        collector.order(3).submitCustomGeometry(poseStack, RenderTypes.lines(), (pose, vc) -> {
            drawWireSphere(pose, vc, hx, hy, hz, radius, r, g, b, a);
            if (showWeakpoint) {
                drawWireSphere(pose, vc, cx, cy, cz, weakRadius, 55, 255, 96, 245);
            }
            if (telegraph != null) {
                drawWireGroundCircle(
                        pose, vc,
                        (float) telegraph.centerOffsetX(),
                        0.06f,
                        (float) telegraph.centerOffsetZ(),
                        telegraph.maxRadius(),
                        255, 196, 64, 235
                );
            }
            drawLookAndFrontalCone(pose, vc, yawDeg, lookY, coneY, lookLen, coneLen);
        });
    }

    private static void drawWireGroundCircle(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float cx,
            float cy,
            float cz,
            float radius,
            int r,
            int g,
            int b,
            int a
    ) {
        int segs = 28;
        for (int i = 0; i < segs; i++) {
            double a0 = (i / (double) segs) * Math.PI * 2.0;
            double a1 = ((i + 1) / (double) segs) * Math.PI * 2.0;
            addSegment(
                    pose, vc,
                    cx + (float) (Math.cos(a0) * radius), cy, cz + (float) (Math.sin(a0) * radius),
                    cx + (float) (Math.cos(a1) * radius), cy, cz + (float) (Math.sin(a1) * radius),
                    r, g, b, a
            );
        }
    }

    private static Vec3 computeForwardPoint(Vec3 origin, float yawDeg, double forwardDist, double upDist) {
        double rad = Math.toRadians(yawDeg);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        return origin.add(fx * forwardDist, upDist, fz * forwardDist);
    }

    private static void drawLookAndFrontalCone(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float yawDeg,
            float lookY,
            float coneY,
            float lookLen,
            float coneLen
    ) {
        double rad = Math.toRadians(yawDeg);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        addSegment(pose, vc, 0.0f, lookY, 0.0f, (float) (fx * lookLen), lookY, (float) (fz * lookLen), 255, 255, 255, 235);

        double leftRad = Math.toRadians(yawDeg - 45.0f);
        double rightRad = Math.toRadians(yawDeg + 45.0f);
        float lx = (float) (-Math.sin(leftRad) * coneLen);
        float lz = (float) (Math.cos(leftRad) * coneLen);
        float rx = (float) (-Math.sin(rightRad) * coneLen);
        float rz = (float) (Math.cos(rightRad) * coneLen);
        addSegment(pose, vc, 0.0f, coneY, 0.0f, lx, coneY, lz, 90, 210, 255, 215);
        addSegment(pose, vc, 0.0f, coneY, 0.0f, rx, coneY, rz, 90, 210, 255, 215);

        int arcSteps = 8;
        float prevAx = lx;
        float prevAz = lz;
        for (int i = 1; i <= arcSteps; i++) {
            float deg = Mth.lerp(i / (float) arcSteps, yawDeg - 45.0f, yawDeg + 45.0f);
            double aRad = Math.toRadians(deg);
            float ax = (float) (-Math.sin(aRad) * coneLen);
            float az = (float) (Math.cos(aRad) * coneLen);
            addSegment(pose, vc, prevAx, coneY, prevAz, ax, coneY, az, 90, 210, 255, 195);
            prevAx = ax;
            prevAz = az;
        }
    }

    private static void drawWireSphere(
            PoseStack.Pose pose,
            VertexConsumer vc,
            double cx,
            double cy,
            double cz,
            double radius,
            int r,
            int g,
            int b,
            int a
    ) {
        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            double a0 = (i / (double) CIRCLE_SEGMENTS) * Math.PI * 2.0;
            double a1 = ((i + 1) / (double) CIRCLE_SEGMENTS) * Math.PI * 2.0;
            float c0 = (float) (Math.cos(a0) * radius);
            float s0 = (float) (Math.sin(a0) * radius);
            float c1 = (float) (Math.cos(a1) * radius);
            float s1 = (float) (Math.sin(a1) * radius);

            addSegment(pose, vc,
                    (float) cx + c0, (float) cy + s0, (float) cz,
                    (float) cx + c1, (float) cy + s1, (float) cz, r, g, b, a);
            addSegment(pose, vc,
                    (float) cx + c0, (float) cy, (float) cz + s0,
                    (float) cx + c1, (float) cy, (float) cz + s1, r, g, b, a);
            addSegment(pose, vc,
                    (float) cx, (float) cy + c0, (float) cz + s0,
                    (float) cx, (float) cy + c1, (float) cz + s1, r, g, b, a);
        }
    }

    private static void addSegment(
            PoseStack.Pose pose,
            VertexConsumer vc,
            float x0,
            float y0,
            float z0,
            float x1,
            float y1,
            float z1,
            int r,
            int g,
            int b,
            int a
    ) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float dz = z1 - z0;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float nx = len > 1.0e-5f ? dx / len : 0.0f;
        float ny = len > 1.0e-5f ? dy / len : 1.0f;
        float nz = len > 1.0e-5f ? dz / len : 0.0f;

        vc.addVertex(pose, x0, y0, z0).setColor(r, g, b, a).setNormal(pose, nx, ny, nz).setLineWidth(LINE_WIDTH);
        vc.addVertex(pose, x1, y1, z1).setColor(r, g, b, a).setNormal(pose, nx, ny, nz).setLineWidth(LINE_WIDTH);
    }
}
