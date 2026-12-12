package com.openwheelracing.content.car;

/** Pure setup-to-physics mappings, kept independent of Minecraft serialization for unit testing. */
public final class CarSetupPhysics {
    private CarSetupPhysics() { }

    public static double downforceCoefficient(int frontWing, int rearWing) {
        double front = normalizedFrontWing(frontWing);
        double rear = normalizedRearWing(rearWing);
        double load = front * 0.45 + rear * 0.55 - 0.5;
        // Diminishing returns at high wing angles; exact 1.00 at neutral (5° / 12°).
        double stallLoss = load > 0.0 ? load * load * 0.12 : 0.0;
        return 1.0 + load * 0.44 - stallLoss;
    }

    public static double dragCoefficient(int frontWing, int rearWing) {
        double front = normalizedFrontWing(frontWing);
        double rear = normalizedRearWing(rearWing);
        double drag = front * 0.30 + rear * 0.70 - 0.5;
        // Induced drag grows quadratically at high wing angles; exact 1.00 at neutral (5° / 12°).
        double inducedDrag = drag > 0.0 ? drag * drag * 0.28 : 0.0;
        return 1.0 + drag * 0.34 + inducedDrag;
    }

    public static double frontAeroBalanceAdjustment(int frontWing, int rearWing) {
        double front = normalizedFrontWing(frontWing) - 0.5;
        double rear = normalizedRearWing(rearWing) - 0.5;
        return (front * 0.70 - rear * 0.30) * 0.18;
    }

    public static double frontRollStiffnessShare(int antiRoll) {
        return 0.50 + (antiRoll - 5) * 0.025;
    }

    public static double brakeFrontBias(int brakeBiasPercent) {
        return brakeBiasPercent / 100.0;
    }

    public static double gearRatioCoefficient(int gearing) {
        int clamped = Math.max(0, Math.min(2, gearing));
        return 1.0 + (1 - clamped) * 0.045;
    }

    public static double topSpeedCoefficient(int gearing) {
        int clamped = Math.max(0, Math.min(2, gearing));
        return 1.0 + (clamped - 1) * 0.055;
    }

    public static double normalizedFrontWing(int angle) {
        return clamp01((angle - PrototypeCarSetup.FRONT_WING_MIN)
            / (double) (PrototypeCarSetup.FRONT_WING_MAX - PrototypeCarSetup.FRONT_WING_MIN));
    }

    public static double normalizedRearWing(int angle) {
        return clamp01((angle - PrototypeCarSetup.REAR_WING_MIN)
            / (double) (PrototypeCarSetup.REAR_WING_MAX - PrototypeCarSetup.REAR_WING_MIN));
    }

    private static double clamp01(double value) { return Math.max(0.0, Math.min(1.0, value)); }
}
