package com.openwheelracing.content.entity;

public final class TyrePressure {
    private static final double FRONT_REFERENCE_PSI = 23.0;
    private static final double REAR_REFERENCE_PSI = 21.0;
    private static final int WHEEL_BITS = 14;
    private static final int GRIP_SHIFT = WHEEL_BITS * 4;
    private static final long WHEEL_MASK = (1L << WHEEL_BITS) - 1;
    public static final long DEFAULT = pack(
        24.0, 24.0, REAR_REFERENCE_PSI, REAR_REFERENCE_PSI);

    private TyrePressure() {}

    public static long pack(double fl, double fr, double rl, double rr) {
        return encode(fl) | (encode(fr) << WHEEL_BITS)
            | (encode(rl) << (2 * WHEEL_BITS)) | (encode(rr) << (3 * WHEEL_BITS));
    }

    public static long withLateralGrip(long pressure, int frontPercent, int rearPercent) {
        if (frontPercent < 97 || frontPercent > 103 || rearPercent < 97 || rearPercent > 103) {
            throw new IllegalArgumentException("Lateral grip outside 97–103%");
        }
        return (pressure & ((1L << GRIP_SHIFT) - 1))
            | (long) ((frontPercent - 100) & 7) << GRIP_SHIFT
            | (long) ((rearPercent - 100) & 7) << (GRIP_SHIFT + 3);
    }

    static double lateralGrip(long profile, boolean front) {
        int encoded = (int) (profile >>> (front ? GRIP_SHIFT : GRIP_SHIFT + 3)) & 7;
        return (100 + (encoded > 3 ? encoded - 8 : encoded)) / 100.0;
    }

    private static long encode(double psi) {
        if (!Double.isFinite(psi) || psi < 1.0 || psi > 100.0) {
            throw new IllegalArgumentException("Tyre pressure outside 1–100 psi");
        }
        return Math.round(psi * 100.0);
    }

    static double psi(long profile, int wheel) {
        return ((profile >>> (wheel * WHEEL_BITS)) & WHEEL_MASK) / 100.0;
    }

    private static double deviation(long profile, int wheel) {
        double referencePsi = wheel < 2 ? FRONT_REFERENCE_PSI : REAR_REFERENCE_PSI;
        return Math.clamp((psi(profile, wheel) - referencePsi) / 8.0, -1.0, 1.0);
    }

    static double grip(long profile, int wheel) {
        double deviation = deviation(profile, wheel);
        return 1.0 - 0.06 * deviation * deviation;
    }

    static double rollingResistance(long profile, int wheel) {
        return 1.0 - 0.18 * deviation(profile, wheel);
    }

    static double flexHeat(long profile, int wheel) {
        return 1.0 - 0.20 * deviation(profile, wheel);
    }
}
