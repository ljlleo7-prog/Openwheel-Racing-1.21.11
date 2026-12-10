package com.openwheelracing.content.car;

/** Seven percentage knots and an optional grip reference in the highest byte. */
public record PedalProfile(long packed) {
    public static final int STEP_KMH = 60;
    public static final int POINTS = 7;
    public static final int MAX_PERCENT = 150;
    public static final int DEFAULT_PERCENT = 97;
    private static final int REFERENCE_SHIFT = POINTS * Byte.SIZE;
    private static final long POINT_MASK = (1L << REFERENCE_SHIFT) - 1;
    public static final PedalProfile FACTORY = new PedalProfile(0L);
    public static final PedalProfile STEERING_FACTORY = new PedalProfile(0x64646464646464L);

    public static PedalProfile steering(long packed) {
        long points = packed & POINT_MASK;
        return points == 0L ? STEERING_FACTORY : new PedalProfile(points);
    }

    public PedalProfile {
        long points = packed & POINT_MASK;
        if (points != 0L) {
            long normalized = 0L;
            for (int i = 0; i < POINTS; i++) {
                int point = (int) (packed >>> (i * 8)) & 255;
                normalized |= (long) Math.clamp(point, 1, MAX_PERCENT) << (i * 8);
            }
            points = normalized;
        }
        int reference = (int) (packed >>> REFERENCE_SHIFT);
        packed = points | (reference >= 1 && reference <= 3 ? (long) reference << REFERENCE_SHIFT : 0L);
    }

    public enum Reference {
        ALL, FRONT, REAR
    }

    public Reference reference(boolean braking) {
        return switch ((int) (packed >>> REFERENCE_SHIFT)) {
            case 1 -> Reference.ALL;
            case 2 -> Reference.FRONT;
            case 3 -> Reference.REAR;
            default -> braking ? Reference.ALL : Reference.REAR;
        };
    }

    public PedalProfile withReference(Reference reference) {
        return new PedalProfile((packed & POINT_MASK) | (long) (reference.ordinal() + 1) << REFERENCE_SHIFT);
    }

    public int percentAt(int index) {
        return (packed & POINT_MASK) == 0L ? DEFAULT_PERCENT : (int) (packed >>> (index * 8)) & 255;
    }

    public PedalProfile withPoint(int index, int percent) {
        long result = packed & ~POINT_MASK;
        for (int i = 0; i < POINTS; i++) {
            result |= (long) (i == index ? Math.clamp(percent, 1, MAX_PERCENT) : percentAt(i)) << (i * 8);
        }
        return new PedalProfile(result);
    }

    public double fractionAt(double speedKmh) {
        double position = Math.clamp(speedKmh / STEP_KMH, 0.0, POINTS - 1.0);
        int lower = (int) position;
        int upper = Math.min(lower + 1, POINTS - 1);
        return (percentAt(lower) + (percentAt(upper) - percentAt(lower)) * (position - lower)) / 100.0;
    }
}
