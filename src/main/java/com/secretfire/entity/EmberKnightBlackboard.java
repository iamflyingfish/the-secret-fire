package com.secretfire.entity;

import com.secretfire.item.EmberLanternItem;
import com.secretfire.world.EmberShieldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Combat blackboard, posture state, 3-phase attack timeline, and reusable zero-allocation scratch buffers
 * for Eldur & Eski Nobetci.
 */
public final class EmberKnightBlackboard {

    public static final float MAX_POSTURE = 120.0f;
    public static final int MAX_POSTURE_SHARDS = 6;
    public static final int EMBER_TRACE_CELLS = 6;

    public static final class ThreatEntry {
        public float score;
        public long lastHitTick;

        public ThreatEntry(float score, long lastHitTick) {
            this.score = score;
            this.lastHitTick = lastHitTick;
        }
    }

    public UUID targetUuid;
    public double targetX;
    public double targetY;
    public double targetZ;
    public double prevTargetX;
    public double prevTargetY;
    public double prevTargetZ;
    public double velX;
    public double velY;
    public double velZ;
    public double targetSpeed;
    public double targetDeltaY;
    public float strafeVel;
    public float radialVel;

    public int shieldUpTicks = 0;
    public boolean isUsingItem = false;
    public boolean emberLanternActive = false;
    public boolean emberShieldActive = false;
    public boolean tunnelBlocked = false;

    public Vec3 lastKnownPos = Vec3.ZERO;
    public Vec3 heardThreatPos = null;
    public int heardThreatTicks = 0;
    public int timeSinceSeenTicks = 0;
    public int searchTicksRemaining = 0;
    public int searchSweepPhase = 0;

    public double distSq = Double.MAX_VALUE;
    public double dist = 999.0;
    public boolean canSeeTarget = false;
    public float healthRatio = 1.0f;
    public float rageRatio = 0.0f;
    public int rageTier = 0;

    // Posture & Exposed Core Stagger state
    public float posture = MAX_POSTURE;
    public int postureRegenDelayTicks = 0;
    public int staggerTicks = 0;

    // Weapon & tactic cooldowns
    public int phase = 1;
    public int cleaverCooldown = 12;
    public int shoveCooldown = 0;
    public int whipCooldown = 28;
    public int novaCooldown = 90;
    public int firestormCooldown = 120;
    public int leapCooldown = 24;
    public int sniffCooldown = 18;
    public int sniffRevealedTicks = 0;
    public int lockdownCooldownTicks = 0;
    public float lockdownIntegrity = 100.0f;
    public int postAttackPauseTicks = 0;
    public int tunnelRepositionTicks = 0;
    public double tunnelCoverGoalX;
    public double tunnelCoverGoalZ;

    // 3-phase Jump & Leap trajectory memory
    public double leapGoalX;
    public double leapGoalY;
    public double leapGoalZ;
    public double leapVx;
    public double leapVy;
    public double leapVz;
    public int leapPhaseTicks = 0;
    public int leapSubvariant = 0;
    public boolean leapImpactFired = false;

    // 3-phase attack timeline (Anticipation -> Active -> Follow-Through & Recovery)
    public int actionTicks = 0;
    public int anticipationTicks = 10;
    public int activeEndTick = 14;
    public int actionDuration = 26;
    public float lockedAttackYaw = 0.0f;
    public double lockedAimX;
    public double lockedAimY;
    public double lockedAimZ;
    public boolean actionImpactFired = false;
    public boolean swingHitLanded = false;
    public boolean swingOutcomeRecorded = false;
    public boolean playerStartedInThreatRange = false;

    // Tactical spacing, hysteresis, hit-confirm & habit memory
    public static final int HIT_OUTCOME_NONE = 0;
    public static final int HIT_OUTCOME_LANDED = 1;
    public static final int HIT_OUTCOME_BLOCKED = 2;
    public static final int HIT_OUTCOME_MISSED = 3;

    public int strafeSign = 1;
    public int strafeSwapTicks = 50;
    public int comboFollowupTicks = 0;
    public int lastHitOutcome = HIT_OUTCOME_NONE;
    public int comboChainCount = 0;
    public int evasiveStrafeTicks = 0;
    public int feintCooldownTicks = 0;
    public boolean feintUsedThisSwing = false;
    public boolean pendingWhipFollowupCleave = false;
    public int whipAntiAirSubvariant = 0;
    public int airborneTicksRolling = 0;
    public boolean targetAirborneNow = false;
    public boolean targetFlankingNow = false;
    public boolean hearthFlankedNow = false;
    public boolean pursuitRunActive = false;
    public boolean spacingModeActive = false;

    // Stuck & terrain awareness
    public Vec3 stuckSamplePos = Vec3.ZERO;
    public int stuckSampleTicks = 0;
    public int stuckEscalationLevel = 0;
    public int repathCooldown = 0;
    public Vec3 lastNavGoal = null;
    public int navStallTicks = 0;
    public int wallSlideSign = 1;

    // Short-lived 16x16 voxel floor ember trace (Low Arc Lash) & Phase 2 scorch zone
    public final double[] emberTraceX = new double[EMBER_TRACE_CELLS];
    public final double[] emberTraceY = new double[EMBER_TRACE_CELLS];
    public final double[] emberTraceZ = new double[EMBER_TRACE_CELLS];
    public int emberTraceTicks = 0;

    public Vec3 scorchZoneCenter = null;
    public int scorchZoneTicks = 0;

    // Dumbledore-inspired 8s Firestorm Vortex arena & 3 ground-tracking ember waves
    public Vec3 firestormCenter = null;
    public int firestormTicks = 0;
    public final double[] vortexWaveX = new double[3];
    public final double[] vortexWaveY = new double[3];
    public final double[] vortexWaveZ = new double[3];
    public final int[] vortexWaveTicks = new int[3];

    public void spawnVortexWave(double x, double y, double z, int durationTicks) {
        int slot = 0;
        int minRem = Integer.MAX_VALUE;
        for (int i = 0; i < vortexWaveTicks.length; i++) {
            if (vortexWaveTicks[i] <= 0) {
                slot = i;
                break;
            }
            if (vortexWaveTicks[i] < minRem) {
                minRem = vortexWaveTicks[i];
                slot = i;
            }
        }
        vortexWaveX[slot] = x;
        vortexWaveY[slot] = y;
        vortexWaveZ[slot] = z;
        vortexWaveTicks[slot] = durationTicks;
    }

    // Long-range ground-plunge Magma Shockwave projectile state (combo punish when target flees > 7 blocks)
    public double magmaWaveX;
    public double magmaWaveY;
    public double magmaWaveZ;
    public double magmaWaveDirX;
    public double magmaWaveDirZ;
    public int magmaWaveTicks = 0;
    public float magmaWaveDamage = 13.0f;
    public boolean magmaWaveHit = false;

    // Calm patrol state
    public BlockPos patrolCenter;
    public Vec3 wanderTarget;
    public int wanderMoveTicks = 0;
    public int wanderPauseTicks = 25;

    // Reusable zero-allocation geometry scratch arrays
    public final double[] scratchWhipPoints21 = new double[BossHitboxGeometry.WHIP_POINT_FLOATS];
    public final double[] scratchLeadPoint3 = new double[3];
    public final double[] scratchBasis6 = new double[6];

    public final Map<UUID, ThreatEntry> threatTable = new HashMap<>();
    private UUID velocityTrackedUuid = null;
    private long lastVelocitySampleTick = -1L;
    private float overloadCooldownAccum = 0.0f;
    private final EmberKnightAiCore.AiSnapshot reusableSnapshot = new EmberKnightAiCore.AiSnapshot();

    public void tickCooldowns(int activePhase, int activeRageTier, float speedMultiplier) {
        int extraBonus = 0;
        if (speedMultiplier > 1.001f) {
            overloadCooldownAccum += (speedMultiplier - 1.0f);
            if (overloadCooldownAccum >= 1.0f) {
                extraBonus = (int) overloadCooldownAccum;
                overloadCooldownAccum -= extraBonus;
            }
        } else {
            overloadCooldownAccum = 0.0f;
        }
        int step = ((activePhase >= 2 || activeRageTier >= 2) ? 2 : 1) + extraBonus;
        int meleeStep = (activeRageTier >= 3 ? 2 : 1) + extraBonus;
        int baseStep = 1 + extraBonus;
        if (cleaverCooldown > 0) cleaverCooldown = Math.max(0, cleaverCooldown - meleeStep);
        if (shoveCooldown > 0) shoveCooldown = Math.max(0, shoveCooldown - baseStep);
        if (whipCooldown > 0) whipCooldown = Math.max(0, whipCooldown - step);
        if (novaCooldown > 0 && activePhase >= 2) novaCooldown = Math.max(0, novaCooldown - ((activeRageTier >= 3 ? 2 : 1) + extraBonus));
        if (firestormCooldown > 0) firestormCooldown = Math.max(0, firestormCooldown - ((activePhase >= 2 ? 2 : 1) + extraBonus));
        if (leapCooldown > 0) leapCooldown = Math.max(0, leapCooldown - step);
        if (sniffCooldown > 0) sniffCooldown = Math.max(0, sniffCooldown - baseStep);
        if (sniffRevealedTicks > 0) sniffRevealedTicks--;
        if (lockdownCooldownTicks > 0) lockdownCooldownTicks--;
        if (repathCooldown > 0) repathCooldown--;
        if (postAttackPauseTicks > 0) postAttackPauseTicks--;
        if (tunnelRepositionTicks > 0) tunnelRepositionTicks--;
        if (strafeSwapTicks > 0) strafeSwapTicks--;
        if (comboFollowupTicks > 0) comboFollowupTicks--;
        if (evasiveStrafeTicks > 0) evasiveStrafeTicks--;
        if (feintCooldownTicks > 0) feintCooldownTicks--;

        if (heardThreatTicks > 0) {
            heardThreatTicks--;
            if (heardThreatTicks == 0) {
                heardThreatPos = null;
            }
        }

        // Slow composed posture recovery only after 7 seconds without posture damage while not staggered
        if (staggerTicks <= 0) {
            if (postureRegenDelayTicks > 0) {
                postureRegenDelayTicks--;
            } else if (posture < MAX_POSTURE) {
                posture = Math.min(MAX_POSTURE, posture + 0.18f);
            }
        }
    }

    public int computeShardCount() {
        if (staggerTicks > 0 || posture <= 0.01f) {
            return 0;
        }
        return Mth.clamp((int) Math.ceil((posture / MAX_POSTURE) * MAX_POSTURE_SHARDS), 1, MAX_POSTURE_SHARDS);
    }

    public void recordDamageTaken(LivingEntity attacker, float amount, long tickCount) {
        if (attacker == null || !attacker.isAlive()) {
            return;
        }
        heardThreatPos = attacker.position();
        heardThreatTicks = 100;
        UUID id = attacker.getUUID();
        float weight = amount * (attacker instanceof Player ? 1.6f : 1.0f) + 4.0f;
        ThreatEntry entry = threatTable.get(id);
        if (entry == null) {
            threatTable.put(id, new ThreatEntry(weight, tickCount));
        } else {
            entry.score = Math.min(250.0f, entry.score + weight);
            entry.lastHitTick = tickCount;
        }
    }

    public void decayThreats(long tickCount) {
        Iterator<Map.Entry<UUID, ThreatEntry>> it = threatTable.entrySet().iterator();
        while (it.hasNext()) {
            ThreatEntry entry = it.next().getValue();
            if (tickCount - entry.lastHitTick > 240) {
                entry.score *= 0.85f;
            } else {
                entry.score *= 0.985f;
            }
            if (entry.score < 0.5f) {
                it.remove();
            }
        }
    }

    public float getThreatScore(UUID uuid) {
        if (uuid == null) return 0.0f;
        ThreatEntry entry = threatTable.get(uuid);
        return entry != null ? entry.score : 0.0f;
    }

    public void resetPerception() {
        targetUuid = null;
        velocityTrackedUuid = null;
        lastVelocitySampleTick = -1L;
        canSeeTarget = false;
        distSq = Double.MAX_VALUE;
        dist = 999.0;
        targetSpeed = 0.0;
        velX = velY = velZ = 0.0;
        strafeVel = 0.0f;
        radialVel = 0.0f;
        shieldUpTicks = 0;
        isUsingItem = false;
        emberLanternActive = false;
        emberShieldActive = false;
        tunnelBlocked = false;
        comboFollowupTicks = 0;
        pursuitRunActive = false;
        spacingModeActive = false;
    }

    /**
     * Updates target kinematics & combat telemetry every server tick without heap allocations.
     */
    public void sampleTargetTelemetry(EmberKnightBossEntity boss, LivingEntity target, long worldTick) {
        if (target == null || !target.isAlive()) {
            resetPerception();
            return;
        }

        double nx = target.getX();
        double ny = target.getY();
        double nz = target.getZ();
        UUID tid = target.getUUID();

        if (!tid.equals(velocityTrackedUuid) || lastVelocitySampleTick < 0L) {
            velocityTrackedUuid = tid;
            prevTargetX = nx;
            prevTargetY = ny;
            prevTargetZ = nz;
            velX = velY = velZ = 0.0;
            targetSpeed = 0.0;
            lastVelocitySampleTick = worldTick;
        } else {
            long dt = Math.max(1L, worldTick - lastVelocitySampleTick);
            if (worldTick != lastVelocitySampleTick) {
                double invDt = 1.0 / dt;
                double ix = (nx - prevTargetX) * invDt;
                double iy = (ny - prevTargetY) * invDt;
                double iz = (nz - prevTargetZ) * invDt;
                if (ix * ix + iy * iy + iz * iz > 2.5) {
                    ix = iy = iz = 0.0;
                }
                velX = velX * 0.35 + ix * 0.65;
                velY = velY * 0.35 + iy * 0.65;
                velZ = velZ * 0.35 + iz * 0.65;
                targetSpeed = Math.hypot(velX, velZ);
                prevTargetX = nx;
                prevTargetY = ny;
                prevTargetZ = nz;
                lastVelocitySampleTick = worldTick;
            }
        }

        targetUuid = tid;
        targetX = nx;
        targetY = ny;
        targetZ = nz;
        targetDeltaY = ny - boss.getY();
        distSq = boss.distanceToSqr(target);
        dist = Math.sqrt(Math.max(0.0, distSq));

        double relX = nx - boss.getX();
        double relZ = nz - boss.getZ();
        double horiz = Math.hypot(relX, relZ);
        if (horiz > 0.05) {
            double rx = relX / horiz;
            double rz = relZ / horiz;
            radialVel = Mth.clamp((float) (velX * rx + velZ * rz), -1.2f, 1.2f);
            // Tangential left-orbit axis relative to boss facing target: (rz, -rx)
            strafeVel = Mth.clamp((float) (velX * rz - velZ * rx), -1.2f, 1.2f);
        } else {
            radialVel = 0.0f;
            strafeVel = 0.0f;
        }

        boolean blockingNow = target instanceof Player p && p.isBlocking();
        if (blockingNow) {
            shieldUpTicks = Math.min(200, shieldUpTicks + 1);
        } else {
            shieldUpTicks = 0;
        }

        isUsingItem = target.isUsingItem() && !blockingNow;
        if (target instanceof Player p) {
            emberLanternActive = hasActiveEmberLantern(p);
        } else {
            emberLanternActive = false;
        }
        emberShieldActive = target instanceof ServerPlayer sp && EmberShieldManager.isShieldActive(sp);
        healthRatio = boss.getMaxHealth() > 0.0f ? boss.getHealth() / boss.getMaxHealth() : 0.0f;

        targetAirborneNow = !target.onGround() && !target.isInWater();
        if (targetAirborneNow || targetDeltaY >= 0.9) {
            airborneTicksRolling = Math.min(40, airborneTicksRolling + 2);
        } else if (airborneTicksRolling > 0) {
            airborneTicksRolling = Math.max(0, airborneTicksRolling - 1);
        }

        double toTargetYawDeg = Math.toDegrees(Math.atan2(-relX, relZ));
        float angleFromFront = Math.abs(Mth.wrapDegrees((float) toTargetYawDeg - boss.getYRot()));
        targetFlankingNow = angleFromFront >= 58.0f || Math.abs(strafeVel) >= 0.16f;
    }

    private static boolean hasActiveEmberLantern(Player player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof EmberLanternItem && EmberLanternItem.getCharge(main) > 0) {
            return true;
        }
        ItemStack off = player.getOffhandItem();
        return off.getItem() instanceof EmberLanternItem && EmberLanternItem.getCharge(off) > 0;
    }

    public void updateLineOfSightAndMemory(EmberKnightBossEntity boss, LivingEntity target) {
        if (target == null || !target.isAlive()) {
            return;
        }
        boolean los = boss.getSensing().hasLineOfSight(target);
        canSeeTarget = los;
        if (los) {
            lastKnownPos = target.position();
            timeSinceSeenTicks = 0;
            searchTicksRemaining = 140;
        } else {
            timeSinceSeenTicks += 2;
        }
    }

    public void computeLeadPoint(double bossX, double bossZ, double leadTicks, double maxLeadDist, double maxAngleDeg) {
        BossHitboxGeometry.computeAngleClampedLeadPoint(
                bossX, bossZ,
                targetX, targetY, targetZ,
                velX, velY, velZ,
                leadTicks, maxLeadDist, maxAngleDeg,
                scratchLeadPoint3
        );
    }

    public EmberKnightAiCore.AiSnapshot toSnapshot(EmberKnightBossEntity boss, LivingEntity target, boolean phaseShiftNeeded) {
        reusableSnapshot.alive = boss.isAlive();
        reusableSnapshot.currentAnimState = boss.getAnimState();
        reusableSnapshot.staggered = staggerTicks > 0 || boss.getAnimState() == EmberKnightBossEntity.ANIM_STAGGER;
        reusableSnapshot.phaseShiftNeeded = phaseShiftNeeded;

        reusableSnapshot.hasTarget = target != null && target.isAlive();
        reusableSnapshot.canSeeTarget = canSeeTarget;
        reusableSnapshot.dist = dist;
        reusableSnapshot.timeSinceSeenTicks = timeSinceSeenTicks;
        reusableSnapshot.searchTicksRemaining = searchTicksRemaining;
        reusableSnapshot.hasSearchGoal = heardThreatPos != null || (lastKnownPos != null && lastKnownPos.lengthSqr() > 0.01);
        return reusableSnapshot;
    }
}
