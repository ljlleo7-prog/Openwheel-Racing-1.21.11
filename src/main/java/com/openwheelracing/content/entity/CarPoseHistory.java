package com.openwheelracing.content.entity;

import java.util.Optional;

/**
 * Bounded server-side pose ring buffer for time-aligned car contact and live timing.
 * Teleports clear prior history so interpolation never creates a ghost collider.
 */
public final class CarPoseHistory {
    public static final int CAPACITY = 16;
    public static final double MAX_EXTRAPOLATION_SECONDS = 0.04;
    public static final long MAX_ONE_WAY_LATENCY_NANOS = 125_000_000L;

    public record Sample(long timestampNanos, double x, double y, double z,
                         double vxPerTick, double vyPerTick, double vzPerTick,
                         float yawDeg, float yawRateRadPerSec) {
        public RemoteCarPose.Pose pose() {
            return new RemoteCarPose.Pose(x, y, z, yawDeg);
        }
    }

    private final Sample[] ring = new Sample[CAPACITY];
    private int head;
    private int count;

    public void record(long timestampNanos, double x, double y, double z,
                       double vxPerTick, double vyPerTick, double vzPerTick,
                       float yawDeg, float yawRateRadPerSec) {
        Sample incoming = new Sample(timestampNanos, x, y, z, vxPerTick, vyPerTick, vzPerTick,
            RemoteCarPose.wrapDegrees(yawDeg), yawRateRadPerSec);
        if (count > 0) {
            Sample latest = get(count - 1);
            double dx = x - latest.x, dy = y - latest.y, dz = z - latest.z;
            if (dx * dx + dy * dy + dz * dz > RemoteCarPose.MAX_OFFSET * RemoteCarPose.MAX_OFFSET) {
                clear();
            } else if (timestampNanos <= latest.timestampNanos) {
                ring[(head + count - 1) % CAPACITY] = incoming;
                return;
            }
        }
        if (count < CAPACITY) {
            ring[(head + count) % CAPACITY] = incoming;
            count++;
        } else {
            ring[head] = incoming;
            head = (head + 1) % CAPACITY;
        }
    }

    public Optional<Sample> latest() {
        return count == 0 ? Optional.empty() : Optional.of(get(count - 1));
    }

    public Optional<Sample> sampleAt(long targetTimestampNanos) {
        if (count == 0) {
            return Optional.empty();
        }
        Sample oldest = get(0);
        if (targetTimestampNanos <= oldest.timestampNanos) {
            return Optional.of(oldest);
        }
        Sample newest = get(count - 1);
        if (targetTimestampNanos >= newest.timestampNanos) {
            double dtSec = Math.min((targetTimestampNanos - newest.timestampNanos) / 1_000_000_000.0, MAX_EXTRAPOLATION_SECONDS);
            if (dtSec <= 1e-6) {
                return Optional.of(newest);
            }
            RemoteCarPose.Pose projected = RemoteCarPose.projectArc(
                newest.x, newest.y, newest.z,
                newest.vxPerTick, newest.vyPerTick, newest.vzPerTick,
                newest.yawDeg, newest.yawRateRadPerSec, dtSec, false);
            double theta = newest.yawRateRadPerSec * dtSec;
            double cos = Math.cos(theta), sin = Math.sin(theta);
            double vx = newest.vxPerTick * cos - newest.vzPerTick * sin;
            double vz = newest.vxPerTick * sin + newest.vzPerTick * cos;
            return Optional.of(new Sample(newest.timestampNanos + (long) (dtSec * 1_000_000_000.0),
                projected.x(), projected.y(), projected.z(), vx, newest.vyPerTick, vz,
                projected.yaw(), newest.yawRateRadPerSec));
        }
        for (int i = count - 2; i >= 0; i--) {
            Sample a = get(i);
            Sample b = get(i + 1);
            if (targetTimestampNanos >= a.timestampNanos && targetTimestampNanos <= b.timestampNanos) {
                long span = b.timestampNanos - a.timestampNanos;
                double t = span <= 0 ? 1.0 : Math.clamp((double) (targetTimestampNanos - a.timestampNanos) / span, 0.0, 1.0);
                float yawDelta = RemoteCarPose.wrapDegrees(b.yawDeg - a.yawDeg);
                return Optional.of(new Sample(
                    targetTimestampNanos,
                    a.x + (b.x - a.x) * t,
                    a.y + (b.y - a.y) * t,
                    a.z + (b.z - a.z) * t,
                    a.vxPerTick + (b.vxPerTick - a.vxPerTick) * t,
                    a.vyPerTick + (b.vyPerTick - a.vyPerTick) * t,
                    a.vzPerTick + (b.vzPerTick - a.vzPerTick) * t,
                    RemoteCarPose.wrapDegrees(a.yawDeg + yawDelta * (float) t),
                    a.yawRateRadPerSec + (b.yawRateRadPerSec - a.yawRateRadPerSec) * (float) t
                ));
            }
        }
        return Optional.of(newest);
    }

    public int size() {
        return count;
    }

    public void clear() {
        head = 0;
        count = 0;
    }

    private Sample get(int index) {
        return ring[(head + index) % CAPACITY];
    }
}
