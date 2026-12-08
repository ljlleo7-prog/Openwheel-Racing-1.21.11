package com.openwheelracing.content.entity;

/**
 * Shared remote presentation/contact pose.
 * Uses bounded circular-arc dead-reckoning with smooth error decay when 20 Hz
 * kinematic snapshots are active, and falls back to reactive blending otherwise.
 */
public final class RemoteCarPose {
    public static final double MAX_OFFSET = 16.0;
    public static final double MAX_LEAD_SECONDS = 0.05;
    public static final double MAX_ELAPSED_EXTRAPOLATION_SECONDS = 0.06;
    public static final double MAX_TOTAL_EXTRAPOLATION_SECONDS = 0.09;
    private static final double MAX_EXTRAPOLATION_DISTANCE = 8.0;
    private static final long BLEND_NANOS = 50_000_000L;
    private static final long CORRECTION_BLEND_NANOS = 75_000_000L;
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

    private Pose from, target;
    private long changedAt;

    private KinematicAnchor kinematic;
    private double errX, errY, errZ;
    private float errYaw;
    private long errStartNanos;

    /**
     * Ingests a 20 Hz server kinematic snapshot and retargets dead-reckoning
     * smoothly from the currently visible pose.
     */
    public void acceptKinematics(long now, int sequence, double x, double y, double z,
                                 double vxPerTick, double vyPerTick, double vzPerTick,
                                 float yawDeg, float yawRateRadPerSec,
                                 double leadSeconds, boolean grounded, boolean snap) {
        if (kinematic != null && !snap && !VehiclePhysics.isNewerSequence(sequence, kinematic.sequence)) {
            return;
        }
        Pose prevVisible = null;
        if (kinematic != null && now - kinematic.receivedAtNanos <= KINEMATIC_TIMEOUT_NANOS) {
            prevVisible = sampleKinematic(now);
        } else if (target != null) {
            prevVisible = interpolate(now);
        }

        double clampedLead = Math.clamp(leadSeconds, 0.0, MAX_LEAD_SECONDS);
        float wrappedYaw = wrapDegrees(yawDeg);
        KinematicAnchor next = new KinematicAnchor(sequence, now, x, y, z,
            vxPerTick, vyPerTick, vzPerTick, wrappedYaw, yawRateRadPerSec, clampedLead, grounded);
        Pose newProjected = projectAnchor(next, now);

        if (snap || prevVisible == null
                || prevVisible.distanceSquared(newProjected) > MAX_OFFSET * MAX_OFFSET) {
            errX = errY = errZ = 0.0;
            errYaw = 0.0f;
        } else {
            errX = prevVisible.x - newProjected.x;
            errY = prevVisible.y - newProjected.y;
            errZ = prevVisible.z - newProjected.z;
            errYaw = wrapDegrees(prevVisible.yaw - newProjected.yaw);
        }
        errStartNanos = now;
        kinematic = next;
        from = target = new Pose(x, y, z, wrappedYaw);
        changedAt = now;
    }

    /** Both rendering and collision call this with the same monotonic clock and logical pose. */
    public Pose sample(long now, double x, double y, double z, float yaw) {
        if (kinematic != null && now - kinematic.receivedAtNanos <= KINEMATIC_TIMEOUT_NANOS) {
            return sampleKinematic(now);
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
        errX = errY = errZ = 0.0;
        errYaw = 0.0f;
    }

    private Pose sampleKinematic(long now) {
        Pose projected = projectAnchor(kinematic, now);
        double decay = 1.0 - Math.clamp((double) (now - errStartNanos) / CORRECTION_BLEND_NANOS, 0.0, 1.0);
        return new Pose(
            projected.x + errX * decay,
            projected.y + errY * decay,
            projected.z + errZ * decay,
            wrapDegrees(projected.yaw + errYaw * (float) decay)
        );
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
        double vy = vyPerTick * 20.0;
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
