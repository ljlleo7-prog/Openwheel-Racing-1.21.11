package com.openwheelracing.content.block;

import com.openwheelracing.content.car.TyreType;

public final class TrackVehicleDryingModel {
    private static final double[] MOISTURE_BASE_CHANCE = {0.0, 0.140, 0.090, 0.055};
    private static final double[] TYRE_TYPE_MULTIPLIER = {0.85, 1.10, 1.25};

    private TrackVehicleDryingModel() {
    }

    public static double dryingChance(int moistureLevel, TyreType tyreType,
                                      double tyreTemperatureC, double speedKmh, double slip) {
        int moisture = Math.max(0, Math.min(3, moistureLevel));
        double temperature = clamp01((tyreTemperatureC - 20.0) / 100.0);
        double speed = clamp01(speedKmh / 280.0);
        double scrub = clamp01(slip);
        double temperatureMultiplier = 0.75 + 1.10 * temperature;
        double speedMultiplier = 0.70 + 1.10 * Math.sqrt(speed);
        double scrubMultiplier = 1.0 + 1.25 * scrub;
        double contactChance = MOISTURE_BASE_CHANCE[moisture]
            * TYRE_TYPE_MULTIPLIER[tyreType.id()]
            * temperatureMultiplier
            * speedMultiplier
            * scrubMultiplier;
        double boiling = smoothstep(clamp01((tyreTemperatureC - 90.0) / 15.0));
        double chance = contactChance + (0.95 - contactChance) * boiling;
        return Math.min(0.95, Math.max(0.0, chance));
    }

    public static double dynamicDryingChance(int moistureLevel, TyreType tyreType,
                                             double tyreTemperatureC,
                                             double contactSpeedMetersPerSecond,
                                             double scrubSpeedMetersPerSecond) {
        int moisture = Math.max(0, Math.min(3, moistureLevel));
        double temperature = clamp01((tyreTemperatureC - 20.0) / 100.0);
        double contactSpeed = Math.max(0.0, contactSpeedMetersPerSecond);
        double scrubSpeed = Math.max(0.0, scrubSpeedMetersPerSecond);
        double distanceFactor = clamp01(contactSpeed / 70.0);
        if (distanceFactor <= 0.0) return 0.0;

        double temperatureMultiplier = 0.75 + 1.10 * temperature;
        double scrubMultiplier = 1.0 + 2.50 * clamp01(scrubSpeed / 25.0);
        double contactChance = MOISTURE_BASE_CHANCE[moisture]
            * TYRE_TYPE_MULTIPLIER[tyreType.id()]
            * temperatureMultiplier
            * distanceFactor
            * scrubMultiplier;
        double boiling = smoothstep(clamp01((tyreTemperatureC - 90.0) / 15.0));
        double boilingChance = 0.95 * distanceFactor;
        double chance = contactChance + (boilingChance - contactChance) * boiling;
        return Math.min(0.95, Math.max(0.0, chance));
    }

    public static double lockupDryingChance(int moistureLevel, double patchSpeed, double wheelSurfaceSpeed) {
        if (moistureLevel <= 0 || Math.abs(patchSpeed) < 1.0) {
            return 0.0;
        }
        double rollingFraction = Math.abs(wheelSurfaceSpeed / patchSpeed);
        double lockup = smoothstep(clamp01((0.45 - rollingFraction) / 0.35));
        // A sliding tread pushes water away even before the tyre gets hot.
        double slidingSpeed = Math.abs(patchSpeed - wheelSurfaceSpeed);
        double displacement = clamp01(slidingSpeed / 8.0);
        double saturationChance = moistureLevel >= 3 ? 0.80 : 0.95;
        return saturationChance * lockup * displacement;
    }

    public static double eraDryingChance(int moistureLevel, TyreType type, double treadTemperature,
                                         double patchSpeed, double lateralSpeed, double wheelSurfaceSpeed,
                                         double scrubPowerWatts) {
        int moisture = Math.max(0, Math.min(3, moistureLevel));
        if (moisture == 0) return 0.0;
        double contactSpeed = Math.max(Math.hypot(patchSpeed, lateralSpeed), Math.abs(wheelSurfaceSpeed));
        double contact = clamp01(contactSpeed / 60.0);
        double hotTread = smoothstep(clamp01((treadTemperature - 85.0) / 35.0));
        double rolling = contact * (MOISTURE_BASE_CHANCE[moisture] * TYRE_TYPE_MULTIPLIER[type.id()]
            + 0.32 * hotTread / moisture);
        // Dissipation at the contact patch can displace or heat water even on a cold or locked tyre.
        double scrub = smoothstep(clamp01((scrubPowerWatts - 5_000.0) / 40_000.0));
        double scrubbing = (moisture == 3 ? 0.88 : 0.97) * scrub;
        double lockup = lockupDryingChance(moisture, patchSpeed, wheelSurfaceSpeed);
        return Math.min(0.98, 1.0 - (1.0 - rolling) * (1.0 - scrubbing) * (1.0 - lockup));
    }

    private static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static double smoothstep(double value) {
        return value * value * (3.0 - 2.0 * value);
    }
}
