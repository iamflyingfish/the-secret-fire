package com.secretfire.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;

/**
 * Shared real-displacement walk lock, 6-tick hurt flinch tracker, and Creative/Spectator
 * idle-wait reset helper used by all Planet 9 mobs and bosses.
 * <p>
 * Eliminates in-place foot skating by measuring actual horizontal displacement
 * {@code actualSpeed = Math.hypot(getX() - xo, getZ() - zo)} every tick and decaying the
 * walk weight smoothly to {@code 0.0f} within 4 ticks whenever {@code actualSpeed < 0.015}.
 */
public final class MobMotionState {
    public static final double WALK_THRESHOLD_BLOCKS_PER_TICK = 0.004;
    private static final float WALK_DECAY_PER_TICK = 0.25f; // 1.0 -> 0.0 in 4 real-stop ticks
    public static final int FLINCH_DURATION_TICKS = 6;

    private final double refMaxStepPerTick;
    private final int flinchDurationTicks;
    private float prevWalkWeight = 0.0f;
    private float walkWeight = 0.0f;
    private float prevWalkDist = 0.0f;
    private float walkDist = 0.0f;
    private int clientGapTicks = 0;
    private int lastHurtTime = 0;
    private int prevFlinchTicks = 0;
    private int flinchTicks = 0;
    private float animSpeedMult = 1.0f;

    public MobMotionState(double refMaxStepPerTick) {
        this(refMaxStepPerTick, FLINCH_DURATION_TICKS);
    }

    public MobMotionState(double refMaxStepPerTick, int flinchDurationTicks) {
        this.refMaxStepPerTick = Math.max(0.05, refMaxStepPerTick);
        this.flinchDurationTicks = Math.max(1, flinchDurationTicks);
    }

    /**
     * Call once per entity tick (both client and server) after {@code super.tick()} / {@code aiStep()}.
     * Bridges brief client-side interpolation gaps via {@code walkAnimation} without skating in place.
     */
    public void tick(LivingEntity entity) {
        this.prevWalkWeight = this.walkWeight;
        this.prevWalkDist = this.walkDist;
        this.prevFlinchTicks = this.flinchTicks;

        double actualSpeed = Math.hypot(entity.getX() - entity.xo, entity.getZ() - entity.zo);
        if (actualSpeed >= WALK_THRESHOLD_BLOCKS_PER_TICK) {
            this.clientGapTicks = 0;
            double clamped = Math.min(actualSpeed, this.refMaxStepPerTick * 2.0);
            float norm = Mth.clamp((float) ((clamped - WALK_THRESHOLD_BLOCKS_PER_TICK) / this.refMaxStepPerTick), 0.0f, 1.0f);
            float target = Mth.clamp(0.42f + 0.58f * Mth.sqrt(norm), 0.42f, 1.0f);
            this.walkWeight = Mth.lerp(0.62f, this.walkWeight, target);
            this.walkDist += (float) clamped;
        } else {
            float vanillaWalk = entity.level().isClientSide() ? entity.walkAnimation.speed() : 0.0f;
            if (entity.level().isClientSide() && vanillaWalk > 0.02f && this.clientGapTicks < 2) {
                this.clientGapTicks++;
                this.walkWeight = Math.max(0.0f, this.walkWeight - 0.06f);
                this.walkDist += (float) (this.refMaxStepPerTick * Math.min(1.0f, vanillaWalk) * 0.55f);
            } else {
                this.clientGapTicks = 2;
                this.walkWeight = Math.max(0.0f, this.walkWeight - WALK_DECAY_PER_TICK);
            }
        }

        int curHurt = entity.hurtTime;
        if (curHurt > 0 && curHurt > this.lastHurtTime) {
            this.flinchTicks = this.flinchDurationTicks;
        } else if (this.flinchTicks > 0) {
            this.flinchTicks--;
        }
        this.lastHurtTime = curHurt;
        this.animSpeedMult = computeAnimationSpeedMultiplier(actualSpeed, this.refMaxStepPerTick);
    }

    public int getFlinchDurationTicks() {
        return flinchDurationTicks;
    }

    /**
     * Velocity-synced gait: a creature moving at full pace plays its walk cycle slightly faster so feet
     * never skate, while crawls stay visibly slow. Pure and headless-testable.
     */
    public static float computeAnimationSpeedMultiplier(double actualSpeed, double refMaxStepPerTick) {
        if (refMaxStepPerTick <= 0.0 || actualSpeed < WALK_THRESHOLD_BLOCKS_PER_TICK) {
            return 1.0f;
        }
        return Mth.clamp((float) (actualSpeed / refMaxStepPerTick), 0.75f, 1.35f);
    }

    public float getAnimationSpeedMultiplier() {
        return animSpeedMult;
    }

    public float getWalkWeight() {
        return walkWeight;
    }

    public float getRenderWalkWeight(float partialTick) {
        return Mth.clamp(Mth.lerp(partialTick, prevWalkWeight, walkWeight), 0.0f, 1.0f);
    }

    public float getRenderWalkPos(float partialTick) {
        return Mth.lerp(partialTick, prevWalkDist, walkDist);
    }

    public boolean isFlinching() {
        return flinchTicks > 0 || prevFlinchTicks > 0;
    }

    /**
     * Returns elapsed flinch ticks in {@code [0..6]} for the 6-tick {@code hurt_flinch} spline,
     * or {@code -1.0f} when inactive.
     */
    public float getRenderFlinchElapsedTicks(float partialTick) {
        if (flinchTicks <= 0 && prevFlinchTicks <= 0) {
            return -1.0f;
        }
        float remaining = Math.max(0.0f, Mth.lerp(partialTick, prevFlinchTicks, flinchTicks));
        return Mth.clamp(this.flinchDurationTicks - remaining, 0.0f, (float) this.flinchDurationTicks);
    }

    /**
     * Enforces immediate target drop, navigation halt, and {@code MoveControl.Operation.WAIT}
     * whenever the target is Creative/Spectator, dead, or absent (when {@code stopIfNull} is true).
     *
     * @return true if the mob was forced into idle WAIT state.
     */
    public static boolean resetIfTargetInvalidOrNull(Mob mob, boolean stopIfNull) {
        if (mob == null) {
            return false;
        }
        LivingEntity target = mob.getTarget();
        boolean clearedInvalid = false;
        if (target != null) {
            boolean invalid = !target.isAlive()
                    || (target instanceof Player p && (p.isCreative() || p.isSpectator()));
            if (invalid) {
                mob.setTarget(null);
                target = null;
                clearedInvalid = true;
            }
        }
        if (target == null && stopIfNull) {
            mob.getNavigation().stop();
            mob.getMoveControl().setWait();
            mob.setZza(0.0f);
            mob.setXxa(0.0f);
            return true;
        }
        // Callers that pass stopIfNull=false still need to know a target was dropped, to reset their state.
        return clearedInvalid;
    }

    /** Returns true if {@code entity} is an alive, valid combat target (not Creative or Spectator). */
    public static boolean isValidTarget(LivingEntity entity) {
        if (entity == null || !entity.isAlive()) {
            return false;
        }
        return !(entity instanceof Player p && (p.isCreative() || p.isSpectator()));
    }
}
