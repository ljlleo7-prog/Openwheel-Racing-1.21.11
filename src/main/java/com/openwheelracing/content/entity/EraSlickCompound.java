package com.openwheelracing.content.entity;

public record EraSlickCompound(double workingMin, double peak, double workingMax, double hotFalloff,
                               double blisterOnset, double rollingTreadShare) {
    public static final float CARCASS_WORKING_MIN = 95.0f;
    public static final float CARCASS_WORKING_MAX = 118.0f;

    // Effective game calibrations for C1–C5. The rolling share partitions the same loss budget.
    private static final EraSlickCompound[] COMPOUNDS = {
        new EraSlickCompound(109.0, 115.0, 130.0, 35.0, 134.0, 0.36),
        new EraSlickCompound(105.0, 112.0, 128.0, 32.0, 132.0, 0.38),
        new EraSlickCompound(102.0, 109.0, 126.0, 29.0, 129.0, 0.40),
        new EraSlickCompound(99.0, 106.0, 124.0, 24.0, 126.0, 0.42),
        new EraSlickCompound(96.0, 103.0, 120.0, 21.0, 122.0, 0.44)
    };

    public static EraSlickCompound forIndex(int compound) {
        return COMPOUNDS[Math.clamp(compound, 0, COMPOUNDS.length - 1)];
    }

    public double treadGrip(double temperature) {
        if (temperature < workingMin) {
            double cold = EraTyreThermals.severity(workingMin - temperature, 58.0);
            return 0.98 - 0.43 * cold * cold;
        }
        if (temperature <= peak) {
            return 1.0 - 0.02 * squaredFraction(peak - temperature, peak - workingMin);
        }
        if (temperature <= workingMax) {
            return 1.0 - 0.03 * squaredFraction(temperature - peak, workingMax - peak);
        }
        return 0.97 - 0.36 * squaredFraction(temperature - workingMax, hotFalloff);
    }

    public static double carcassGrip(double temperature) {
        double cold = squaredFraction(CARCASS_WORKING_MIN - temperature, 56.0);
        double hot = squaredFraction(temperature - CARCASS_WORKING_MAX, 31.0);
        return 1.0 - 0.30 * cold - 0.23 * hot;
    }

    public double treadWearMultiplier(double temperature) {
        return 1.0 + 1.15 * squaredFraction(temperature - blisterOnset, 24.0);
    }

    private static double squaredFraction(double value, double span) {
        double fraction = EraTyreThermals.severity(value, span);
        return fraction * fraction;
    }
}
