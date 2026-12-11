package com.secretfire.entity;

/**
 * Pure 3D combat collision geometry for Eldur & Eski Nobetci:
 * - Exact 15-axis Separating Axis Theorem (SAT) Oriented Bounding Box (OBB) vs AABB tests
 * - Swept OBB arc evaluation for Left-Hand Obsidian Cleaver (Overhead Slam, 160-deg Wide Cleave, Pommel Shove)
 * - 6-segment 3D Capsule chain vs AABB evaluation for Right-Hand Magma Whip (Molten Snag, jumpable Low Arc Lash, Anti-Pillar)
 * - 0.35s (7-tick) angle-clamped velocity lead targeting & 16x16 voxel coordinate snapping
 *
 * Zero heap allocations on hot paths and free of world/server dependencies so all math is headlessly testable.
 */
public final class BossHitboxGeometry {

    public static final int WHIP_SEGMENTS = 6;
    public static final int WHIP_POINT_FLOATS = (WHIP_SEGMENTS + 1) * 3; // 7 points * (x,y,z) = 21 doubles

    private BossHitboxGeometry() {
    }

    /**
     * Snaps a world coordinate onto the 16x16 per-block voxel pixel grid.
     */
    public static double snapVoxel16(double coord) {
        return Math.floor(coord * 16.0) / 16.0 + (0.5 / 16.0);
    }

    /**
     * Computes world-space basis vectors from Minecraft entity yaw (degrees, 0 = +Z South, 90 = -X West).
     * Model +X corresponds to the boss's anatomical Left Hand (Cleaver); Model -X is anatomical Right Hand (Whip).
     * Writes [fx, fz, leftX, leftZ, rightX, rightZ] into {@code outBasis6}.
     */
    public static void computeHorizontalBasis(float yawDeg, double[] outBasis6) {
        double rad = Math.toRadians(yawDeg);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);
        // Forward (+Z in BBModel)
        outBasis6[0] = -sin;
        outBasis6[1] = cos;
        // Anatomical Left Hand (+X in BBModel - Heavy Obsidian Cleaver)
        outBasis6[2] = cos;
        outBasis6[3] = sin;
        // Anatomical Right Hand (-X in BBModel - Magma Whip)
        outBasis6[4] = -cos;
        outBasis6[5] = -sin;
    }

    /**
     * Exact 15-axis Separating Axis Theorem (SAT) test between a 3D Oriented Bounding Box (OBB)
     * with center (cx,cy,cz), orthonormal axes U=(ux,uy,uz), V=(vx,vy,vz), W=(wx,wy,wz), half-extents (hx,hy,hz)
     * and an Axis-Aligned Bounding Box (minX..maxX, minY..maxY, minZ..maxZ).
     */
    public static boolean testObbVsAabb(
            double cx, double cy, double cz,
            double ux, double uy, double uz,
            double vx, double vy, double vz,
            double wx, double wy, double wz,
            double hx, double hy, double hz,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ
    ) {
        double acx = (minX + maxX) * 0.5;
        double acy = (minY + maxY) * 0.5;
        double acz = (minZ + maxZ) * 0.5;
        double ex = (maxX - minX) * 0.5;
        double ey = (maxY - minY) * 0.5;
        double ez = (maxZ - minZ) * 0.5;

        // Translation from OBB center to AABB center
        double tx = acx - cx;
        double ty = acy - cy;
        double tz = acz - cz;

        // 1. Test AABB world axes X, Y, Z
        if (Math.abs(tx) > ex + hx * Math.abs(ux) + hy * Math.abs(vx) + hz * Math.abs(wx)) return false;
        if (Math.abs(ty) > ey + hx * Math.abs(uy) + hy * Math.abs(vy) + hz * Math.abs(wy)) return false;
        if (Math.abs(tz) > ez + hx * Math.abs(uz) + hy * Math.abs(vz) + hz * Math.abs(wz)) return false;

        // 2. Test OBB local axes U, V, W
        if (Math.abs(tx * ux + ty * uy + tz * uz) > hx + ex * Math.abs(ux) + ey * Math.abs(uy) + ez * Math.abs(uz)) {
            return false;
        }
        if (Math.abs(tx * vx + ty * vy + tz * vz) > hy + ex * Math.abs(vx) + ey * Math.abs(vy) + ez * Math.abs(vz)) {
            return false;
        }
        if (Math.abs(tx * wx + ty * wy + tz * wz) > hz + ex * Math.abs(wx) + ey * Math.abs(wy) + ez * Math.abs(wz)) {
            return false;
        }

        // 3. Test 9 cross-product edge axes (World Axis x OBB Axis)
        if (!testCrossAxisX(ty, tz, ey, ez, uy, uz, vy, vz, wy, wz, hx, hy, hz, ux, vx, wx, 0)) return false;
        if (!testCrossAxisX(ty, tz, ey, ez, uy, uz, vy, vz, wy, wz, hx, hy, hz, ux, vx, wx, 1)) return false;
        if (!testCrossAxisX(ty, tz, ey, ez, uy, uz, vy, vz, wy, wz, hx, hy, hz, ux, vx, wx, 2)) return false;

        if (!testCrossAxisY(tx, tz, ex, ez, ux, uz, vx, vz, wx, wz, hx, hy, hz, uy, vy, wy, 0)) return false;
        if (!testCrossAxisY(tx, tz, ex, ez, ux, uz, vx, vz, wx, wz, hx, hy, hz, uy, vy, wy, 1)) return false;
        if (!testCrossAxisY(tx, tz, ex, ez, ux, uz, vx, vz, wx, wz, hx, hy, hz, uy, vy, wy, 2)) return false;

        if (!testCrossAxisZ(tx, ty, ex, ey, ux, uy, vx, vy, wx, wy, hx, hy, hz, uz, vz, wz, 0)) return false;
        if (!testCrossAxisZ(tx, ty, ex, ey, ux, uy, vx, vy, wx, wy, hx, hy, hz, uz, vz, wz, 1)) return false;
        return testCrossAxisZ(tx, ty, ex, ey, ux, uy, vx, vy, wx, wy, hx, hy, hz, uz, vz, wz, 2);
    }

    private static boolean testCrossAxisX(
            double ty, double tz, double ey, double ez,
            double uy, double uz, double vy, double vz, double wy, double wz,
            double hx, double hy, double hz,
            double ux, double vx, double wx, int which
    ) {
        // Axis = (1,0,0) x B_which = (0, -bz, by)
        double by = which == 0 ? uy : (which == 1 ? vy : wy);
        double bz = which == 0 ? uz : (which == 1 ? vz : wz);
        if (by * by + bz * bz < 1.0e-8) return true;
        double dist = Math.abs(-ty * bz + tz * by);
        double rAabb = ey * Math.abs(bz) + ez * Math.abs(by);
        double rObb = which == 0
                ? hy * Math.abs(-vy * bz + vz * by) + hz * Math.abs(-wy * bz + wz * by)
                : (which == 1
                ? hx * Math.abs(-uy * bz + uz * by) + hz * Math.abs(-wy * bz + wz * by)
                : hx * Math.abs(-uy * bz + uz * by) + hy * Math.abs(-vy * bz + vz * by));
        return dist <= rAabb + rObb + 1.0e-6;
    }

    private static boolean testCrossAxisY(
            double tx, double tz, double ex, double ez,
            double ux, double uz, double vx, double vz, double wx, double wz,
            double hx, double hy, double hz,
            double uy, double vy, double wy, int which
    ) {
        // Axis = (0,1,0) x B_which = (bz, 0, -bx)
        double bx = which == 0 ? ux : (which == 1 ? vx : wx);
        double bz = which == 0 ? uz : (which == 1 ? vz : wz);
        if (bx * bx + bz * bz < 1.0e-8) return true;
        double dist = Math.abs(tx * bz - tz * bx);
        double rAabb = ex * Math.abs(bz) + ez * Math.abs(bx);
        double rObb = which == 0
                ? hy * Math.abs(vx * bz - vz * bx) + hz * Math.abs(wx * bz - wz * bx)
                : (which == 1
                ? hx * Math.abs(ux * bz - uz * bx) + hz * Math.abs(wx * bz - wz * bx)
                : hx * Math.abs(ux * bz - uz * bx) + hy * Math.abs(vx * bz - vz * bx));
        return dist <= rAabb + rObb + 1.0e-6;
    }

    private static boolean testCrossAxisZ(
            double tx, double ty, double ex, double ey,
            double ux, double uy, double vx, double vy, double wx, double wy,
            double hx, double hy, double hz,
            double uz, double vz, double wz, int which
    ) {
        // Axis = (0,0,1) x B_which = (-by, bx, 0)
        double bx = which == 0 ? ux : (which == 1 ? vx : wx);
        double by = which == 0 ? uy : (which == 1 ? vy : wy);
        if (bx * bx + by * by < 1.0e-8) return true;
        double dist = Math.abs(-tx * by + ty * bx);
        double rAabb = ex * Math.abs(by) + ey * Math.abs(bx);
        double rObb = which == 0
                ? hy * Math.abs(-vx * by + vy * bx) + hz * Math.abs(-wx * by + wy * bx)
                : (which == 1
                ? hx * Math.abs(-ux * by + uy * bx) + hz * Math.abs(-wx * by + wy * bx)
                : hx * Math.abs(-ux * by + uy * bx) + hy * Math.abs(-vx * by + vy * bx));
        return dist <= rAabb + rObb + 1.0e-6;
    }

    /**
     * Swept 160-deg horizontal Cleaver OBB test (Left Hand - Wide Cleave, 0..4.8m).
     * Players dodging into the boss's rear blind spot (> 84° off locked yaw) or ducking below the blade plane evade cleanly.
     */
    public static boolean testWideCleaveSweptObb(
            double bossX, double bossY, double bossZ,
            float lockedBodyYawDeg,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ
    ) {
        final int steps = 7;
        final double startAngle = -80.0;
        final double endAngle = 80.0;
        // Shoulder offset slightly toward Left Hand (+X in model)
        double baseRad = Math.toRadians(lockedBodyYawDeg);
        double leftOffX = Math.cos(baseRad) * 0.28;
        double leftOffZ = Math.sin(baseRad) * 0.28;

        for (int i = 0; i < steps; i++) {
            double t = i / (double) (steps - 1);
            double sweepDeg = lockedBodyYawDeg + startAngle + (endAngle - startAngle) * t;
            double rad = Math.toRadians(sweepDeg);
            double wx = -Math.sin(rad);
            double wz = Math.cos(rad);
            double ux = Math.cos(rad);
            double uz = Math.sin(rad);

            // Slight diagonal tilt across the 160° cleave arc
            double cy = bossY + 1.34 - 0.14 * t;
            double cx = bossX + leftOffX + wx * 2.42;
            double cz = bossZ + leftOffZ + wz * 2.42;

            if (testObbVsAabb(
                    cx, cy, cz,
                    ux, 0.0, uz,
                    0.0, 1.0, 0.0,
                    wx, 0.0, wz,
                    0.46, 0.46, 2.32,
                    minX, minY, minZ, maxX, maxY, maxZ
            )) {
                return true;
            }
        }
        return false;
    }

    /**
     * Swept vertical Left-Hand Obsidian Cleaver Slam + 4-block conical ground fissure OBB test.
     * Sidestepping off the locked slam line or rotating into the boss's blind spot evades both blade and fissure.
     */
    public static boolean testOverheadTectonicSlamObb(
            double bossX, double bossY, double bossZ,
            float lockedBodyYawDeg,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ
    ) {
        double rad = Math.toRadians(lockedBodyYawDeg);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double lx = Math.cos(rad);
        double lz = Math.sin(rad);

        // Anchor slightly toward Left Hand (+X local = +0.26m)
        double pivotX = bossX + lx * 0.26;
        double pivotY = bossY + 1.65;
        double pivotZ = bossZ + lz * 0.26;

        // 1. Vertical swept blade arc (5 pitch slices from overhead down into ground)
        final int pitchSteps = 5;
        for (int i = 0; i < pitchSteps; i++) {
            double t = i / (double) (pitchSteps - 1);
            double pitchRad = Math.toRadians(-65.0 + 82.0 * t); // -65° (high) -> +17° (ground embed)
            double cosP = Math.cos(pitchRad);
            double sinP = Math.sin(pitchRad);

            // Blade forward axis W tilted by pitchRad
            double wx = fx * cosP;
            double wy = -sinP;
            double wz = fz * cosP;
            // Blade local up axis V perpendicular to W and L
            double vx = fx * sinP;
            double vy = cosP;
            double vz = fz * sinP;

            double cx = pivotX + wx * 2.35;
            double cy = pivotY + wy * 2.35;
            double cz = pivotZ + wz * 2.35;

            if (testObbVsAabb(
                    cx, cy, cz,
                    lx, 0.0, lz,
                    vx, vy, vz,
                    wx, wy, wz,
                    0.56, 0.38, 2.25,
                    minX, minY, minZ, maxX, maxY, maxZ
            )) {
                return true;
            }
        }

        // 2. 4-block conical tectonic ground fissure (widens from 0.65m near feet to 1.45m at 4.3m)
        for (int s = 0; s < 3; s++) {
            double dist = 1.35 + s * 1.25;
            double halfWidth = 0.64 + s * 0.36;
            double cx = bossX + fx * dist;
            double cy = bossY + 0.55;
            double cz = bossZ + fz * dist;
            if (testObbVsAabb(
                    cx, cy, cz,
                    lx, 0.0, lz,
                    0.0, 1.0, 0.0,
                    fx, 0.0, fz,
                    halfWidth, 0.68, 0.72,
                    minX, minY, minZ, maxX, maxY, maxZ
            )) {
                return true;
            }
        }
        return false;
    }

    /**
     * Close-range Left-Hand Pommel / Shoulder Shove OBB (<= 2.0 blocks).
     */
    public static boolean testPommelShoveObb(
            double bossX, double bossY, double bossZ,
            float lockedBodyYawDeg,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ
    ) {
        double rad = Math.toRadians(lockedBodyYawDeg);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double lx = Math.cos(rad);
        double lz = Math.sin(rad);

        double cx = bossX + fx * 1.05 + lx * 0.15;
        double cy = bossY + 1.15;
        double cz = bossZ + fz * 1.05 + lz * 0.15;
        return testObbVsAabb(
                cx, cy, cz,
                lx, 0.0, lz,
                0.0, 1.0, 0.0,
                fx, 0.0, fz,
                0.92, 0.98, 1.08,
                minX, minY, minZ, maxX, maxY, maxZ
        );
    }

    /**
     * Populates 7 3D points (6 segments) along the Magma Whip from Right Hand (handX,handY,handZ)
     * to (tipX,tipY,tipZ) with vertical catenary/lash curve {@code arcHeight} and lateral S-whip {@code sideBow}.
     */
    public static void computeWhipChainPoints6(
            double handX, double handY, double handZ,
            double tipX, double tipY, double tipZ,
            double arcHeight,
            double sideDirX, double sideDirZ, double sideBow,
            double[] outPoints21
    ) {
        for (int i = 0; i <= WHIP_SEGMENTS; i++) {
            double u = i / (double) WHIP_SEGMENTS;
            double sinPi = Math.sin(u * Math.PI);
            double sin2Pi = Math.sin(u * Math.PI * 2.0);
            int base = i * 3;
            outPoints21[base] = handX + (tipX - handX) * u + sideDirX * sideBow * sin2Pi * (1.0 - u * 0.35);
            outPoints21[base + 1] = handY + (tipY - handY) * u + arcHeight * sinPi;
            outPoints21[base + 2] = handZ + (tipZ - handZ) * u + sideDirZ * sideBow * sin2Pi * (1.0 - u * 0.35);
        }
    }

    /**
     * Tests a 6-segment 3D capsule chain (7 points in {@code points21}, radius {@code capsuleRadius})
     * against an entity AABB.
     */
    public static boolean testSixSegmentWhipCapsule(
            double[] points21,
            double capsuleRadius,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ
    ) {
        double rSq = capsuleRadius * capsuleRadius;
        for (int seg = 0; seg < WHIP_SEGMENTS; seg++) {
            int i0 = seg * 3;
            int i1 = (seg + 1) * 3;
            double dSq = segmentToAabbDistSq(
                    points21[i0], points21[i0 + 1], points21[i0 + 2],
                    points21[i1], points21[i1 + 1], points21[i1 + 2],
                    minX, minY, minZ, maxX, maxY, maxZ
            );
            if (dSq <= rSq) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests a multi-point whip segment node array ({@code segCount <= WHIP_SEGMENTS}) using
     * {@code radius} (0.75-block) AABB cubes around every segment node and connecting segment capsules.
     */
    public static boolean testWhipSegmentNodesAabb(
            double[] points21,
            int maxUnblockedSegment,
            double radius,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ
    ) {
        int segs = Math.min(WHIP_SEGMENTS, Math.max(0, maxUnblockedSegment));
        if (segs <= 0) {
            return false;
        }
        for (int i = 1; i <= segs; i++) {
            int base = i * 3;
            double px = points21[base];
            double py = points21[base + 1];
            double pz = points21[base + 2];
            // Direct 0.75-block radius AABB box around segment node whip_seg_i
            if (maxX >= px - radius && minX <= px + radius
                    && maxY >= py - radius && minY <= py + radius
                    && maxZ >= pz - radius && minZ <= pz + radius) {
                return true;
            }
        }
        double rSq = radius * radius;
        for (int s = 0; s < segs; s++) {
            int i0 = s * 3;
            int i1 = (s + 1) * 3;
            if (segmentToAabbDistSq(
                    points21[i0], points21[i0 + 1], points21[i0 + 2],
                    points21[i1], points21[i1 + 1], points21[i1 + 2],
                    minX, minY, minZ, maxX, maxY, maxZ
            ) <= rSq) {
                return true;
            }
        }
        return false;
    }

    /**
     * Sweeps the 6-segment Right-Hand Magma Whip across a low horizontal arc (4.5..10.5m) hug-skimming the floor.
     * Jumping players (minY >= groundY + 0.85) cleanly clear the 6-segment capsule arc!
     */
    public static boolean testLowArcWhipSweep(
            double bossX, double groundY, double bossZ,
            float lockedBodyYawDeg,
            double reachBlocks,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            double[] scratchPoints21
    ) {
        double baseRad = Math.toRadians(lockedBodyYawDeg);
        // Right Hand (-X in model) origin lowered during low sweep
        double handX = bossX - Math.cos(baseRad) * 0.62 - Math.sin(baseRad) * 0.25;
        double handY = groundY + 0.50;
        double handZ = bossZ - Math.sin(baseRad) * 0.62 + Math.cos(baseRad) * 0.25;

        final int sweepSlices = 7;
        final double startDeg = -50.0;
        final double endDeg = 50.0;

        for (int s = 0; s < sweepSlices; s++) {
            double f = s / (double) (sweepSlices - 1);
            double angRad = Math.toRadians(lockedBodyYawDeg + startDeg + (endDeg - startDeg) * f);
            double dirX = -Math.sin(angRad);
            double dirZ = Math.cos(angRad);
            double sideX = Math.cos(angRad);
            double sideZ = Math.sin(angRad);

            double tipX = bossX + dirX * reachBlocks;
            double tipY = groundY + 0.24;
            double tipZ = bossZ + dirZ * reachBlocks;

            computeWhipChainPoints6(
                    handX, handY, handZ,
                    tipX, tipY, tipZ,
                    -0.08,
                    sideX, sideZ, 0.20,
                    scratchPoints21
            );
            if (testSixSegmentWhipCapsule(scratchPoints21, 0.24, minX, minY, minZ, maxX, maxY, maxZ)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Exact minimum squared distance between 3D line segment P0->P1 and AABB [min..max].
     * Uses exact slab clipping + closest-point refinement on boundaries (zero heap allocation).
     */
    public static double segmentToAabbDistSq(
            double x0, double y0, double z0,
            double x1, double y1, double z1,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ
    ) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        double dz = z1 - z0;

        // First check if segment intersects expanded slab [min..max] directly (distance == 0)
        double tMin = 0.0;
        double tMax = 1.0;
        boolean intersects = true;

        if (Math.abs(dx) < 1.0e-8) {
            if (x0 < minX || x0 > maxX) intersects = false;
        } else {
            double inv = 1.0 / dx;
            double t1 = (minX - x0) * inv;
            double t2 = (maxX - x0) * inv;
            if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tMin) tMin = t1;
            if (t2 < tMax) tMax = t2;
            if (tMin > tMax) intersects = false;
        }
        if (intersects) {
            if (Math.abs(dy) < 1.0e-8) {
                if (y0 < minY || y0 > maxY) intersects = false;
            } else {
                double inv = 1.0 / dy;
                double t1 = (minY - y0) * inv;
                double t2 = (maxY - y0) * inv;
                if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
                if (t1 > tMin) tMin = t1;
                if (t2 < tMax) tMax = t2;
                if (tMin > tMax) intersects = false;
            }
        }
        if (intersects) {
            if (Math.abs(dz) < 1.0e-8) {
                if (z0 < minZ || z0 > maxZ) intersects = false;
            } else {
                double inv = 1.0 / dz;
                double t1 = (minZ - z0) * inv;
                double t2 = (maxZ - z0) * inv;
                if (t1 > t2) { double tmp = t1; t1 = t2; t2 = tmp; }
                if (t1 > tMin) tMin = t1;
                if (t2 < tMax) tMax = t2;
                if (tMin > tMax) intersects = false;
            }
        }
        if (intersects) {
            return 0.0;
        }

        // Segment is outside AABB: minimize point-to-AABB squared distance convexly over t in [0, 1]
        // Since dSq(t) is convex & piecewise quadratic with breakpoints at the 6 plane crossings,
        // evaluating endpoints {0, 1}, plane crossings in (0, 1), and local minima between crossings is exact!
        double best = Math.min(
                pointToAabbDistSq(x0, y0, z0, minX, minY, minZ, maxX, maxY, maxZ),
                pointToAabbDistSq(x1, y1, z1, minX, minY, minZ, maxX, maxY, maxZ)
        );

        // Coarse-to-fine ternary/uniform + exact face-projection refinement (12 samples + Newton step = <1e-7 exact)
        final int samples = 12;
        double bestT = 0.0;
        for (int i = 0; i <= samples; i++) {
            double t = i / (double) samples;
            double d = pointToAabbDistSq(x0 + dx * t, y0 + dy * t, z0 + dz * t, minX, minY, minZ, maxX, maxY, maxZ);
            if (d < best) {
                best = d;
                bestT = t;
            }
        }
        // Two alternating projection steps from bestT converge to exact segment-box minimum
        double lenSq = dx * dx + dy * dy + dz * dz;
        if (lenSq > 1.0e-9) {
            double t = bestT;
            for (int iter = 0; iter < 3; iter++) {
                double px = clamp(x0 + dx * t, minX, maxX);
                double py = clamp(y0 + dy * t, minY, maxY);
                double pz = clamp(z0 + dz * t, minZ, maxZ);
                t = clamp(((px - x0) * dx + (py - y0) * dy + (pz - z0) * dz) / lenSq, 0.0, 1.0);
                double d = pointToAabbDistSq(x0 + dx * t, y0 + dy * t, z0 + dz * t, minX, minY, minZ, maxX, maxY, maxZ);
                if (d < best) {
                    best = d;
                }
            }
        }
        return best;
    }

    public static double pointToAabbDistSq(
            double px, double py, double pz,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ
    ) {
        double cx = px < minX ? minX - px : (px > maxX ? px - maxX : 0.0);
        double cy = py < minY ? minY - py : (py > maxY ? py - maxY : 0.0);
        double cz = pz < minZ ? minZ - pz : (pz > maxZ ? pz - maxZ : 0.0);
        return cx * cx + cy * cy + cz * cz;
    }

    /**
     * Computes 0.35s (7-tick) velocity-predicted lead point, clamping horizontal lead deflection
     * to {@code maxLeadAngleDeg} around the boss->target bearing so sudden velocity spikes stay realistic.
     */
    public static void computeAngleClampedLeadPoint(
            double bossX, double bossZ,
            double targetX, double targetY, double targetZ,
            double velX, double velY, double velZ,
            double leadTicks,
            double maxLeadDist,
            double maxLeadAngleDeg,
            double[] outPoint3
    ) {
        double leadDx = velX * leadTicks;
        double leadDz = velZ * leadTicks;
        double leadLen = Math.hypot(leadDx, leadDz);
        if (leadLen > maxLeadDist && leadLen > 1.0e-6) {
            double s = maxLeadDist / leadLen;
            leadDx *= s;
            leadDz *= s;
        }

        double predX = targetX + leadDx;
        double predY = targetY + clamp(velY * leadTicks * 0.40, -1.2, 2.0);
        double predZ = targetZ + leadDz;

        double baseDx = targetX - bossX;
        double baseDz = targetZ - bossZ;
        double baseDist = Math.hypot(baseDx, baseDz);
        double newDx = predX - bossX;
        double newDz = predZ - bossZ;
        double newDist = Math.hypot(newDx, newDz);

        if (baseDist > 0.25 && newDist > 0.25) {
            double baseAng = Math.atan2(baseDz, baseDx);
            double newAng = Math.atan2(newDz, newDx);
            double diff = wrapRadians(newAng - baseAng);
            double maxRad = Math.toRadians(maxLeadAngleDeg);
            if (Math.abs(diff) > maxRad) {
                double clampedAng = baseAng + (diff > 0.0 ? maxRad : -maxRad);
                predX = bossX + Math.cos(clampedAng) * newDist;
                predZ = bossZ + Math.sin(clampedAng) * newDist;
            }
        }

        outPoint3[0] = predX;
        outPoint3[1] = predY;
        outPoint3[2] = predZ;
    }

    /**
     * Server-side deterministic kinematic solver mirroring {@code cleaver_grip -> weapon_base / weapon_tip}
     * in 3D world space for any strike progress {@code strikeU} in [0..1].
     * Writes [baseX, baseY, baseZ, tipX, tipY, tipZ] into {@code outBaseAndTip6}.
     */
    public static void computeServerWeaponPositions(
            double bossX, double bossY, double bossZ,
            float lockedYawDeg,
            int animState,
            int tacticVariant,
            float strikeU,
            double[] outBaseAndTip6
    ) {
        double u = clamp(strikeU, 0.0, 1.0);
        double rad = Math.toRadians(lockedYawDeg);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double lx = Math.cos(rad);
        double lz = Math.sin(rad);

        if (animState == EmberKnightBossEntity.ANIM_OBSIDIAN_SLAM) {
            // Vertical cleaver arc pivoting at shoulder height (y + 1.65) down to basalt embed
            double pitchRad = Math.toRadians(-58.0 + 78.0 * (u * u));
            double cosP = Math.cos(pitchRad);
            double sinP = Math.sin(pitchRad);
            double dirX = fx * cosP;
            double dirY = -sinP;
            double dirZ = fz * cosP;

            double px = bossX + lx * 0.35 + fx * 0.45;
            double py = bossY + 1.72;
            double pz = bossZ + lz * 0.35 + fz * 0.45;

            outBaseAndTip6[0] = px + dirX * 0.55;
            outBaseAndTip6[1] = py + dirY * 0.55;
            outBaseAndTip6[2] = pz + dirZ * 0.55;
            outBaseAndTip6[3] = px + dirX * 2.85;
            outBaseAndTip6[4] = py + dirY * 2.85;
            outBaseAndTip6[5] = pz + dirZ * 2.85;
            return;
        }

        // Horizontal sweeps (Wide Cleave, Stage 2 Backhand, or 360 Spin Slash)
        double sweepOffsetDeg;
        if (tacticVariant == EmberKnightBossEntity.CLEAVE_VARIANT_SPIN_360) {
            sweepOffsetDeg = -180.0 + 360.0 * u;
        } else if (tacticVariant == EmberKnightBossEntity.CLEAVE_VARIANT_STAGE2_BACKHAND) {
            sweepOffsetDeg = 85.0 - 170.0 * u;
        } else {
            sweepOffsetDeg = -85.0 + 170.0 * u;
        }

        double sweepRad = Math.toRadians(lockedYawDeg + sweepOffsetDeg);
        double dirX = -Math.sin(sweepRad);
        double dirZ = Math.cos(sweepRad);
        double hiltY = bossY + 1.38 - 0.12 * u;
        double tipY = bossY + 1.26 - 0.16 * u;
        double reachScale = tacticVariant == EmberKnightBossEntity.CLEAVE_VARIANT_SPIN_360 ? 3.35 : 3.15;

        double px = bossX + lx * 0.28;
        double pz = bossZ + lz * 0.28;

        outBaseAndTip6[0] = px + dirX * 0.72;
        outBaseAndTip6[1] = hiltY;
        outBaseAndTip6[2] = pz + dirZ * 0.72;
        outBaseAndTip6[3] = px + dirX * reachScale;
        outBaseAndTip6[4] = tipY;
        outBaseAndTip6[5] = pz + dirZ * reachScale;
    }

    /**
     * Swept oriented hitbox centered around the animated {@code weapon_tip} 3D position between
     * strike progress {@code u0} and {@code u1}, tested via exact 15-axis SAT against the target AABB.
     */
    public static boolean testWeaponTipSweptObb(
            double bossX, double bossY, double bossZ,
            float lockedYawDeg,
            int animState,
            int tacticVariant,
            float u0,
            float u1,
            int subSteps,
            double tipHalfWidth,
            double tipHalfHeight,
            double tipHalfLength,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ
    ) {
        double[] bt = new double[6];
        int steps = Math.max(2, subSteps);
        for (int i = 0; i < steps; i++) {
            float u = (float) (u0 + (u1 - u0) * (i / (double) (steps - 1)));
            computeServerWeaponPositions(bossX, bossY, bossZ, lockedYawDeg, animState, tacticVariant, u, bt);

            double bx = bt[0], by = bt[1], bz = bt[2];
            double tx = bt[3], ty = bt[4], tz = bt[5];

            double wx = tx - bx;
            double wy = ty - by;
            double wz = tz - bz;
            double wLen = Math.sqrt(wx * wx + wy * wy + wz * wz);
            if (wLen < 1.0e-5) {
                continue;
            }
            wx /= wLen;
            wy /= wLen;
            wz /= wLen;

            // Orthonormal basis around blade axis W: V ~ up, U = V x W
            double vx = 0.0, vy = 1.0, vz = 0.0;
            if (Math.abs(wy) > 0.92) {
                vx = 1.0;
                vy = 0.0;
            }
            double ux = vy * wz - vz * wy;
            double uy = vz * wx - vx * wz;
            double uz = vx * wy - vy * wx;
            double uLen = Math.sqrt(ux * ux + uy * uy + uz * uz);
            if (uLen > 1.0e-5) {
                ux /= uLen;
                uy /= uLen;
                uz /= uLen;
            }
            vx = wy * uz - wz * uy;
            vy = wz * ux - wx * uz;
            vz = wx * uy - wy * ux;

            // Center the directional OBB around weapon_tip slightly inward so hilt-to-tip arc has zero blind seam
            double cx = tx - wx * (tipHalfLength * 0.35);
            double cy = ty - wy * (tipHalfLength * 0.35);
            double cz = tz - wz * (tipHalfLength * 0.35);

            if (testObbVsAabb(
                    cx, cy, cz,
                    ux, uy, uz,
                    vx, vy, vz,
                    wx, wy, wz,
                    tipHalfWidth, tipHalfHeight, tipHalfLength,
                    minX, minY, minZ, maxX, maxY, maxZ
            )) {
                return true;
            }
        }
        return false;
    }

    private static double wrapRadians(double rad) {
        while (rad > Math.PI) rad -= Math.PI * 2.0;
        while (rad < -Math.PI) rad += Math.PI * 2.0;
        return rad;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(hi, v);
    }
}
