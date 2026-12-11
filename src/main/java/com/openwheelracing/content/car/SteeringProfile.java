package com.openwheelracing.content.car;

/** Absolute road-wheel lock at the same speed points as the pedal curves. */
public record SteeringProfile(long packed) {
    public static final int MAX_QUARTER_DEGREES = 136;
    private static final long ANGLE_FORMAT = 1L << (PedalProfile.POINTS * Byte.SIZE);
    private static final int[] STARTING_ANGLES = {136, 68, 26, 17, 13, 11, 10};
    private static final long LEGACY_NEUTRAL = 0x64646464646464L;
    public static final SteeringProfile FACTORY = new SteeringProfile(0L);

    public SteeringProfile {
        if (packed == LEGACY_NEUTRAL) packed = 0L;
        if (packed != 0L) {
            boolean legacy = (packed >>> (PedalProfile.POINTS * Byte.SIZE)) == 0L;
            long normalized = ANGLE_FORMAT;
            for (int index = 0; index < PedalProfile.POINTS; index++) {
                int shift = index * Byte.SIZE;
                int value = (int) (packed >>> shift) & 255;
                if (legacy) {
                    value = (int) Math.round(STARTING_ANGLES[index] * Math.clamp(value, 1, PedalProfile.MAX_PERCENT) / 100.0);
                }
                normalized |= (long) Math.clamp(value, 0, MAX_QUARTER_DEGREES) << shift;
            }
            packed = normalized;
        }
    }

    public boolean isFactory() {
        return packed == 0L;
    }

    public static double factoryAngleMultiplier(double speedKmh) {
        double blend = Math.clamp((speedKmh - 60.0) / 240.0, 0.0, 1.0);
        return 1.20 - 0.40 * blend * blend * (3.0 - 2.0 * blend);
    }

    public int quarterDegreesAt(int index) {
        if (!isFactory()) return (int) (packed >>> (index * Byte.SIZE)) & 255;
        double angle = STARTING_ANGLES[index] * factoryAngleMultiplier(index * PedalProfile.STEP_KMH);
        return Math.min(MAX_QUARTER_DEGREES, (int) Math.round(angle));
    }

    public SteeringProfile withPoint(int selected, int quarterDegrees) {
        long points = ANGLE_FORMAT;
        for (int index = 0; index < PedalProfile.POINTS; index++) {
            int value = index == selected ? Math.clamp(quarterDegrees, 0, MAX_QUARTER_DEGREES) : quarterDegreesAt(index);
            points |= (long) value << (index * Byte.SIZE);
        }
        return new SteeringProfile(points);
    }

    public double degreesAt(double speedKmh) {
        double position = Math.clamp(speedKmh / PedalProfile.STEP_KMH, 0.0, PedalProfile.POINTS - 1.0);
        int lower = (int) position;
        int upper = Math.min(lower + 1, PedalProfile.POINTS - 1);
        int start = quarterDegreesAt(lower);
        return (start + (quarterDegreesAt(upper) - start) * (position - lower)) / 4.0;
    }
}
