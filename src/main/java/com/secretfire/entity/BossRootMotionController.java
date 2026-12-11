package com.secretfire.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Root-motion and bipedal gait controller for EmberKnightBossEntity & FirstWatchmanEntity.
 * Eliminates constant-velocity ice-skating by coupling horizontal displacement to gait phase
 * (heavy foot-plant settle vs stride push surge), emitting synced heel-strike callbacks at 0 & PI,
 * driving attack lunges strictly along attack-locked yaw, and pinning horizontal velocity to zero
 * during ground-embedded follow-through/recovery and immobilized posture/monument states.
 */
public final class BossRootMotionController {
    public static final float HEAVY_WALK_STRIDE_BLOCKS_PER_SEC = 1.32f;
    public static final float HEAVY_RUN_STRIDE_BLOCKS_PER_SEC = 2.38f;
    public static final float STRAFE_GUARD_STRIDE_BLOCKS_PER_SEC = 1.08f;
    public static final float CROUCH_WALK_STRIDE_BLOCKS_PER_SEC = 0.96f;
    public static final float TURN_IN_PLACE_DEG_PER_SEC = 110.0f;

    public static final class GaitState {
        public double phaseRad = 0.0;
        public double turnPhaseRad = 0.0;
        public boolean gaitActive = false;
        public double activeGaitMultiplier = 1.0;
        public float smoothedBlocksPerSec = 0.0f;
        public double prevX = Double.NaN;
        public double prevZ = Double.NaN;
        public float prevYaw = Float.NaN;
        public int lastHeelStrikeTick = -100;
    }

    private BossRootMotionController() {
    }

    /**
     * Pins horizontal velocity strictly to (0, cur.y, 0) and clears vanilla navigation/move steering.
     */
    public static void pinHorizontalMotion(EmberKnightBossEntity boss) {
        boss.getNavigation().stop();
        boss.clearPendingMoveControl();
        boss.setZza(0.0f);
        boss.setXxa(0.0f);
        boss.rootMotionState.gaitActive = false;
        boss.rootMotionState.activeGaitMultiplier = 1.0;
        boss.rootMotionState.smoothedBlocksPerSec = 0.0f;
        boss.updateServerLocomotionState(EmberKnightBossEntity.LOCO_IDLE, true);
        boss.setMoveSpeedScale(1.0f);
        Vec3 cur = boss.getDeltaMovement();
        if (cur.x != 0.0 || cur.z != 0.0) {
            boss.setDeltaMovement(0.0, cur.y, 0.0);
            boss.needsSync = true;
        }
    }

    /**
     * Drives locomotion speed from gait phase and triggers synced heel-strike events when phase
     * crosses 0 or PI, while calibrating client animation speed to actual horizontal ground progress.
     */
    public static void applyLocomotionGait(
            EmberKnightBossEntity boss,
            ServerLevel level,
            GaitState state,
            double desiredVx,
            double desiredVz,
            boolean hasMoveIntent,
            boolean strafe,
            boolean navigationDriven,
            double speedScale
    ) {
        double actualStep = Double.isNaN(state.prevX)
                ? 0.0
                : Math.hypot(boss.getX() - state.prevX, boss.getZ() - state.prevZ);
        state.prevX = boss.getX();
        state.prevZ = boss.getZ();
        if (actualStep > 0.45) {
            actualStep = 0.45;
        }

        if (!hasMoveIntent || boss.isRootMotionPinned()) {
            boss.setStrafeGuarding(false);
            state.gaitActive = false;
            state.activeGaitMultiplier = 1.0;
            state.smoothedBlocksPerSec *= 0.65f;
            if (state.smoothedBlocksPerSec < 0.05f) {
                state.phaseRad = Mth.lerp(0.35, state.phaseRad, 0.0);
            }
            if (boss.isRootMotionPinned()) {
                pinHorizontalMotion(boss);
                return;
            }
            // Smooth mass-damped deceleration curve instead of abrupt 1-tick velocity zeroing
            boss.getNavigation().stop();
            boss.clearPendingMoveControl();
            boss.setZza(0.0f);
            boss.setXxa(0.0f);
            Vec3 cur = boss.getDeltaMovement();
            double horiz = Math.hypot(cur.x, cur.z);
            if (horiz > 0.008) {
                boss.setDeltaMovement(cur.x * 0.56, cur.y, cur.z * 0.56);
            } else if (cur.x != 0.0 || cur.z != 0.0) {
                boss.setDeltaMovement(0.0, cur.y, 0.0);
            }
            return;
        }

        boss.setStrafeGuarding(strafe);
        state.gaitActive = true;
        int loco = boss.getLocomotionState();
        boolean running = false;
        boolean crouchWalking = !strafe && loco == EmberKnightBossEntity.LOCO_CROUCH_WALK;

        double effectiveStepPerTick;
        if (navigationDriven) {
            double est = (running ? 0.148 : (crouchWalking ? 0.095 : 0.132)) * Math.max(0.45, speedScale);
            effectiveStepPerTick = actualStep > 0.01 ? (0.65 * actualStep + 0.35 * est) : est;
        } else {
            effectiveStepPerTick = Math.hypot(desiredVx, desiredVz);
        }

        float blocksPerSec = (float) (effectiveStepPerTick * 20.0);
        state.smoothedBlocksPerSec = state.smoothedBlocksPerSec < 0.02f
                ? blocksPerSec
                : Mth.lerp(0.34f, state.smoothedBlocksPerSec, blocksPerSec);

        double stepBlocks = strafe
                ? (0.5 * STRAFE_GUARD_STRIDE_BLOCKS_PER_SEC * 1.35)
                : (running
                        ? (0.5 * HEAVY_RUN_STRIDE_BLOCKS_PER_SEC * 0.84)
                        : (crouchWalking
                                ? (0.5 * CROUCH_WALK_STRIDE_BLOCKS_PER_SEC * 1.16)
                                : (0.5 * HEAVY_WALK_STRIDE_BLOCKS_PER_SEC * 1.48)));
        double maxPhaseStep = running ? 0.50 : 0.42;
        double phaseAdvance = Mth.clamp((Math.max(effectiveStepPerTick, 0.042) / stepBlocks) * Math.PI, 0.14, maxPhaseStep);

        // Keyframe heel-impact drop sits at t=0.08s and t=0.82s of the 1.48s heavy_walk cycle (~0.34 rad post cycle half)
        final double heelImpactOffset = 0.34;
        double prevPhase = state.phaseRad;
        double nextPhase = prevPhase + phaseAdvance;
        boolean crossedLeftImpact = prevPhase < heelImpactOffset && nextPhase >= heelImpactOffset;
        boolean crossedRightImpact = prevPhase < (Math.PI + heelImpactOffset) && nextPhase >= (Math.PI + heelImpactOffset);
        state.phaseRad = nextPhase % (Math.PI * 2.0);

        if ((crossedLeftImpact || crossedRightImpact)
                && boss.onGround()
                && actualStep > 0.014
                && (boss.tickCount - state.lastHeelStrikeTick) >= 9) {
            state.lastHeelStrikeTick = boss.tickCount;
            boss.onGaitHeelStrike(level);
        }

        // Pronounced foot-plant settle & push surge cadence (0.78..1.14) for heavy basalt mass feel
        double pushWave = Math.sin(state.phaseRad);
        pushWave = pushWave * pushWave;
        double gaitFactor = strafe
                ? (0.84 + 0.24 * pushWave)
                : (running
                        ? (0.88 + 0.24 * pushWave)
                        : (crouchWalking ? (0.82 + 0.22 * pushWave) : (0.80 + 0.30 * pushWave)));
        state.activeGaitMultiplier = gaitFactor;

        if (navigationDriven) {
            boss.getNavigation().setSpeedModifier(speedScale);
        } else {
            double targetVx = desiredVx * gaitFactor;
            double targetVz = desiredVz * gaitFactor;
            Vec3 cur = boss.getDeltaMovement();
            boss.clearPendingMoveControl();
            boss.setZza(0.0f);
            boss.setXxa(0.0f);
            boss.setDeltaMovement(
                    Mth.lerp(0.38, cur.x, targetVx),
                    cur.y,
                    Mth.lerp(0.38, cur.z, targetVz)
            );
            boss.needsSync = true;
        }

        float refBps = strafe
                ? STRAFE_GUARD_STRIDE_BLOCKS_PER_SEC
                : (running
                        ? HEAVY_RUN_STRIDE_BLOCKS_PER_SEC
                        : (crouchWalking ? CROUCH_WALK_STRIDE_BLOCKS_PER_SEC : HEAVY_WALK_STRIDE_BLOCKS_PER_SEC));
        float cmdBps = Math.max(state.smoothedBlocksPerSec, (float) (effectiveStepPerTick * 20.0 * 0.88));
        float moveScale = Mth.clamp(cmdBps / refBps, 0.72f, 1.55f);
        boss.setMoveSpeedScale(moveScale);
    }

    /**
     * Animation-driven Root Motion for boss attacks:
     * - Windup (anticipation): horizontal velocity strictly zeroed (anchored charge).
     * - Strike (active): accelerating forward impulse strictly along lockedAttackYaw based on strike tick progress.
     * - Recovery / Stagger / Kneel / Awaken / Monument / Death: smooth friction braking back to zero.
     */
    public static void applyAttackRootMotion(
            EmberKnightBossEntity boss,
            EmberKnightBlackboard bb,
            double distToTarget
    ) {
        boss.setStrafeGuarding(false);
        boss.getNavigation().stop();
        boss.clearPendingMoveControl();
        boss.setZza(0.0f);
        boss.setXxa(0.0f);

        int state = boss.getAnimState();
        int variant = boss.getTacticVariant();
        Vec3 cur = boss.getDeltaMovement();

        if (state == EmberKnightBossEntity.ANIM_STAGGER
                || state == EmberKnightBossEntity.ANIM_DORMANT_KNEEL
                || state == EmberKnightBossEntity.ANIM_AWAKEN_RISE
                || state == EmberKnightBossEntity.ANIM_PETRIFIED_MONUMENT
                || state == EmberKnightBossEntity.ANIM_DEATH
                || state == EmberKnightBossEntity.ANIM_INTRO
                || state == EmberKnightBossEntity.ANIM_PHASE_SHIFT
                || state == EmberKnightBossEntity.ANIM_CORE_NOVA
                || state == EmberKnightBossEntity.ANIM_FIRESTORM_VORTEX
                || state == EmberKnightBossEntity.ANIM_PARRY_STAGGER
                || state == EmberKnightBossEntity.ANIM_SNIFF) {
            if (cur.x != 0.0 || cur.z != 0.0) {
                boss.setDeltaMovement(0.0, cur.y, 0.0);
                boss.needsSync = true;
            }
            return;
        }

        // Phase 1: Windup -> strictly zero horizontal movement
        if (bb.actionTicks <= bb.anticipationTicks) {
            if (cur.x != 0.0 || cur.z != 0.0) {
                boss.setDeltaMovement(0.0, cur.y, 0.0);
                boss.needsSync = true;
            }
            return;
        }

        // Phase 3: Recovery -> smooth heavy-armor friction deceleration to rest
        if (bb.actionTicks > bb.activeEndTick) {
            double horizSq = cur.x * cur.x + cur.z * cur.z;
            if (horizSq > 0.000064) {
                boss.setDeltaMovement(cur.x * 0.56, cur.y, cur.z * 0.56);
                boss.needsSync = true;
            } else if (cur.x != 0.0 || cur.z != 0.0) {
                boss.setDeltaMovement(0.0, cur.y, 0.0);
                boss.needsSync = true;
            }
            return;
        }

        // Phase 2: Strike -> animation-tick-driven forward lunge impulse along lockedAttackYaw (JSON forward_impulse)
        double strikeSpan = Math.max(1.0, bb.activeEndTick - bb.anticipationTicks);
        double u = Mth.clamp((bb.actionTicks - bb.anticipationTicks) / strikeSpan, 0.0, 1.0);
        double impulse = 0.0;
        BossCombatGraphRegistry.AttackNode node = boss.getActiveAttackNode();
        double jsonImpulse = node != null ? node.forwardImpulse() : -1.0;

        if (!boss.isExhaustedVigil() && !(boss.isAnchorLeashed() && boss.isAtAnchorEdge())) {
            if (state == EmberKnightBossEntity.ANIM_SWORD_CLEAVE) {
                if (variant == EmberKnightBossEntity.CLEAVE_VARIANT_SPIN_360) {
                    if (distToTarget > 1.55) {
                        double peak = jsonImpulse >= 0.0 ? jsonImpulse : 0.24;
                        impulse = peak * (1.0 - u * 0.65);
                    }
                } else if (distToTarget > 1.55) {
                    double peak = jsonImpulse >= 0.0 ? jsonImpulse : 0.62;
                    impulse = peak * Math.pow(1.0 - u, 0.65) + 0.08;
                }
            } else if (state == EmberKnightBossEntity.ANIM_OBSIDIAN_SLAM && !bb.actionImpactFired) {
                if (variant == EmberKnightBossEntity.SLAM_VARIANT_STAGE3_LUNGE_SLAM && distToTarget > 1.85) {
                    double peak = jsonImpulse >= 0.0 ? jsonImpulse : 0.52;
                    impulse = peak * (1.0 - u * 0.45);
                } else if ((variant == EmberKnightBossEntity.SLAM_VARIANT_OVERHEAD
                        || variant == EmberKnightBossEntity.SLAM_VARIANT_FEINT_OVERHEAD) && distToTarget > 1.95) {
                    double peak = jsonImpulse >= 0.0 ? jsonImpulse : 0.26;
                    impulse = peak * (1.0 - u * 0.55);
                }
            } else if (state == EmberKnightBossEntity.ANIM_POMMEL_SHOVE && distToTarget > 1.20) {
                double peak = jsonImpulse >= 0.0 ? jsonImpulse : 0.34;
                impulse = peak * (1.0 - u * 0.60);
            }
        }

        if (impulse > 0.001) {
            double yawRad = Math.toRadians(bb.lockedAttackYaw);
            double fx = -Math.sin(yawRad);
            double fz = Math.cos(yawRad);
            boss.setDeltaMovement(fx * impulse, cur.y, fz * impulse);
            boss.needsSync = true;
        } else if (cur.x != 0.0 || cur.z != 0.0) {
            boss.setDeltaMovement(cur.x * 0.56, cur.y, cur.z * 0.56);
            boss.needsSync = true;
        }
    }

    /**
     * Advances turn-in-place stepping cadence and emits heel-strike footsteps when pivoting stationary.
     */
    public static void applyTurnInPlaceCadence(
            EmberKnightBossEntity boss,
            ServerLevel level,
            GaitState state,
            float angularDegPerTick
    ) {
        float degPerSec = Math.abs(angularDegPerTick) * 20.0f;
        float speedScale = Mth.clamp(degPerSec / TURN_IN_PLACE_DEG_PER_SEC, 0.72f, 1.45f);
        boss.setMoveSpeedScale(speedScale);

        double phaseStep = (Math.PI * 2.0 / 19.2) * speedScale;
        double prev = state.turnPhaseRad;
        double next = prev + phaseStep;
        boolean crossedHalf = prev < Math.PI && next >= Math.PI;
        boolean crossedFull = next >= Math.PI * 2.0;
        state.turnPhaseRad = next % (Math.PI * 2.0);

        if ((crossedHalf || crossedFull)
                && boss.onGround()
                && Math.abs(angularDegPerTick) >= 0.8f
                && (boss.tickCount - state.lastHeelStrikeTick) >= 12) {
            state.lastHeelStrikeTick = boss.tickCount;
            boss.onGaitHeelStrike(level);
        }
    }
}
