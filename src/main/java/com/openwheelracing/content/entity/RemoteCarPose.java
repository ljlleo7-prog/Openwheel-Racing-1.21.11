package com.openwheelracing.content.entity;

/**
 * Shared remote presentation/contact pose enforcing C0 position continuity.
 * When 20 Hz kinematic snapshots are active, the displayed pose always advances
 * continuously toward the lightly-projected kinematic target so corrections
 * manifest purely as C1 velocity adjustments rather than visible position pops.
 * Only explicit teleports or jumps beyond {@link #TELEPORT_SNAP_DISTANCE} snap.
 */
public final class RemoteCarPose {
    public static final double MAX_OFFSET = 16.0;
    public static final double TELEPORT_SNAP_DISTANCE = 48.0;
    public static final double MAX_LEAD_SECONDS = 0.04;
    public static final double MAX_ELAPSED_EXTRAPOLATION_SECONDS = 0.05;
    public static final double MAX_TOTAL_EXTRAPOLATION_SECONDS = 0.075;
    private static final double MAX_EXTRAPOLATION_DISTANCE = 8.0;
    private static final double CHASE_TIME_CONSTANT_SECONDS = 0.045;
    private static final double FAST_CHASE_TIME_CONSTANT_SECONDS = 0.02;
    private static final long BLEND_NANOS = 50_000_000L;
    private static final long KINEMATIC_TIMEOUT_NANOS = 2_000_000_000L;

    public record Pose(double x, double y, double z, float yaw) {
        double distanceSquared(Pose other) {
            double dx = x - other.x, dy = y - other.y, dz = z - other.z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    private record KinematicAnchor(int sequence, long receivedAtNanos,
                                   double x, double y, double z,
                                   double vxPerTick, double vyPerTick, double vzPerTick,
                                   float yawDeg, float yawRateRadPerSec,
                                   double leadSeconds, boolean grounded) {}

    // Legacy reactive fallback state (used only before any kinematic snapshot arrives).
    private Pose from, target;
    private long changedAt;

    // C0-continuous kinematic chase state.
    private KinematicAnchor kinematic;
    private Pose displayed;
    private long displayedAtNanos;

    /**
     * Ingests a 20 Hz server kinematic snapshot. Advances the displayed pose up to {@code now}
     * and redirects its chase target without introducing a position discontinuity (except on
     * explicit teleports or jumps exceeding {@link #TELEPORT_SNAP_DISTANCE}).
     */
    public void acceptKinematics(long now, int sequence, double x, double y, double z,
                                 double vxPerTick, double vyPerTick, double vzPerTick,
                                 float yawDeg, float yawRateRadPerSec,
                                 double leadSeconds, boolean grounded, boolean snap) {
        if (kinematic != null && !snap && !VehiclePhysics.isNewerSequence(sequence, kinematic.sequence)) {
            return;
        }
        if (displayed != null) {
            advanceDisplayedToward(currentKinematicTarget(now), now);
        } else if (target != null) {
            displayed = interpolate(now);
            displayedAtNanos = now;
        }

        double clampedLead = Math.clamp(leadSeconds, 0.0, MAX_LEAD_SECONDS);
        float wrappedYaw = wrapDegrees(yawDeg);
        KinematicAnchor next = new KinematicAnchor(sequence, now, x, y, z,
            vxPerTick, vyPerTick, vzPerTick, wrappedYaw, yawRateRadPerSec, clampedLead, grounded);
        Pose newTarget = projectAnchor(next, now);

        if (snap || displayed == null
                || displayed.distanceSquared(newTarget) > TELEPORT_SNAP_DISTANCE * TELEPORT_SNAP_DISTANCE) {
            displayed = newTarget;
        }
        displayedAtNanos = now;
        kinematic = next;
        from = target = new Pose(x, y, z, wrappedYaw);
        changedAt = now;
    }

    /** Both rendering and collision call this with the same monotonic clock and logical pose. */
    public Pose sample(long now, double x, double y, double z, float yaw) {
        if (kinematic != null && displayed != null) {
            Pose chaseTarget = now - kinematic.receivedAtNanos <= KINEMATIC_TIMEOUT_NANOS
                ? projectAnchor(kinematic, now)
                : new Pose(x, y, z, wrapDegrees(yaw));
            advanceDisplayedToward(chaseTarget, now);
            return displayed;
        }
        Pose incoming = new Pose(x, y, z, yaw);
        if (target == null) {
            from = target = incoming;
            changedAt = now;
        } else if (!target.equals(incoming)) {
            Pose visible = interpolate(now);
            // A teleport must not leave a ghost collider along the old-to-new path.
            boolean snap = target.distanceSquared(incoming) > MAX_OFFSET * MAX_OFFSET
                || visible.distanceSquared(incoming) > MAX_OFFSET * MAX_OFFSET;
            from = snap ? incoming : visible;
            target = incoming;
            changedAt = now;
        }
        return interpolate(now);
    }

    public boolean hasActiveKinematics(long now) {
        return kinematic != null && now - kinematic.receivedAtNanos <= KINEMATIC_TIMEOUT_NANOS;
    }

    public void clear() {
        from = target = null;
        kinematic = null;
        displayed = null;
        displayedAtNanos = 0L;
    }

    private Pose currentKinematicTarget(long now) {
        return kinematic != null ? projectAnchor(kinematic, now) : displayed;
    }

    private void advanceDisplayedToward(Pose chaseTarget, long now) {
        if (displayed == null || chaseTarget == null) {
            displayed = chaseTarget;
            displayedAtNanos = now;
            return;
        }
        long dtNanos = now - displayedAtNanos;
        if (dtNanos <= 0L) {
            return;
        }
        double distSq = displayed.distanceSquared(chaseTarget);
        if (distSq > TELEPORT_SNAP_DISTANCE * TELEPORT_SNAP_DISTANCE) {
            displayed = chaseTarget;
            displayedAtNanos = now;
            return;
        }
        double dtSec = dtNanos / 1_000_000_000.0;
        double tau = distSq > MAX_OFFSET * MAX_OFFSET
            ? FAST_CHASE_TIME_CONSTANT_SECONDS
            : CHASE_TIME_CONSTANT_SECONDS;
        double alpha = 1.0 - Math.exp(-dtSec / tau);
        double nx = displayed.x + (chaseTarget.x - displayed.x) * alpha;
        double ny = displayed.y + (chaseTarget.y - displayed.y) * alpha;
        double nz = displayed.z + (chaseTarget.z - displayed.z) * alpha;
        float yawDelta = wrapDegrees(chaseTarget.yaw - displayed.yaw);
        float nyaw = wrapDegrees(displayed.yaw + yawDelta * (float) alpha);
        displayed = new Pose(nx, ny, nz, nyaw);
        displayedAtNanos = now;
    }

    private static Pose projectAnchor(KinematicAnchor anchor, long now) {
        double elapsedSec = Math.clamp((now - anchor.receivedAtNanos) / 1_000_000_000.0,
            0.0, MAX_ELAPSED_EXTRAPOLATION_SECONDS);
        double dtSec = Math.min(elapsedSec + anchor.leadSeconds, MAX_TOTAL_EXTRAPOLATION_SECONDS);
        return projectArc(anchor.x, anchor.y, anchor.z,
            anchor.vxPerTick, anchor.vyPerTick, anchor.vzPerTick,
            anchor.yawDeg, anchor.yawRateRadPerSec, dtSec, anchor.grounded);
    }

    /**
     * Exact circular-arc integration in Minecraft's XZ plane (+yaw rotates clockwise from +Z toward -X).
     */
    static Pose projectArc(double x, double y, double z,
                           double vxPerTick, double vyPerTick, double vzPerTick,
                           float yawDeg, float yawRateRadPerSec, double dtSec, boolean grounded) {
        if (dtSec <= 0.0) {
            return new Pose(x, y, z, wrapDegrees(yawDeg));
        }
        double vx = vxPerTick * 20.0;
        double vz = vzPerTick * 20.0;
        double dx;
        double dz;
        double speedSq = vx * vx + vz * vz;
        if (Math.abs(yawRateRadPerSec) > 1e-4 && speedSq > 0.01) {
            double theta = yawRateRadPerSec * dtSec;
            double sinT = Math.sin(theta);
            double cosT = Math.cos(theta);
            dx = (vx * sinT - vz * (1.0 - cosT)) / yawRateRadPerSec;
            dz = (vx * (1.0 - cosT) + vz * sinT) / yawRateRadPerSec;
        } else {
            dx = vx * dtSec;
            dz = vz * dtSec;
        }
        // Never extrapolate Y vertically: discrete Minecraft gravity steps in vyPerTick
        // would project grounded/kerb cars underground under laggy internet.
        double dy = 0.0;
        double distSq = dx * dx + dz * dz;
        if (distSq > MAX_EXTRAPOLATION_DISTANCE * MAX_EXTRAPOLATION_DISTANCE) {
            double scale = MAX_EXTRAPOLATION_DISTANCE / Math.sqrt(distSq);
            dx *= scale;
            dz *= scale;
        }
        float projectedYaw = wrapDegrees(yawDeg + (float) Math.toDegrees(yawRateRadPerSec * dtSec));
        return new Pose(x + dx, y + dy, z + dz, projectedYaw);
    }

    private Pose interpolate(long now) {
        double t = Math.clamp((double) (now - changedAt) / BLEND_NANOS, 0.0, 1.0);
        float yawDelta = wrapDegrees(target.yaw - from.yaw);
        return new Pose(from.x + (target.x - from.x) * t,
            from.y + (target.y - from.y) * t, from.z + (target.z - from.z) * t,
            from.yaw + yawDelta * (float) t);
    }

    static float wrapDegrees(float angle) {
        float wrapped = angle % 360.0f;
        if (wrapped >= 180) wrapped -= 360;
        if (wrapped < -180) wrapped += 360;
        return wrapped;
    }
}
