package com.openwheelracing.content.race;

import java.util.Arrays;

/** Corner order is front left, front right, rear left, rear right. */
public record LapTyreSample(int[] treadC, int[] carcassC, int[] lateralSlipDeciDeg, boolean keyboard) {
    public static final String CSV_COLUMNS = "fl_tread_c,fr_tread_c,rl_tread_c,rr_tread_c,"
        + "fl_carcass_c,fr_carcass_c,rl_carcass_c,rr_carcass_c,"
        + "fl_lateral_slip_deci_deg,fr_lateral_slip_deci_deg,rl_lateral_slip_deci_deg,rr_lateral_slip_deci_deg,keyboard";

    public LapTyreSample {
        if (treadC.length != 4 || carcassC.length != 4 || lateralSlipDeciDeg.length != 4
            || Arrays.stream(treadC).anyMatch(value -> value < 0 || value > 200)
            || Arrays.stream(carcassC).anyMatch(value -> value < 0 || value > 200)
            || Arrays.stream(lateralSlipDeciDeg).anyMatch(value -> Math.abs((long) value) > 1800)) {
            throw new IllegalArgumentException("Invalid lap tyre sample");
        }
        treadC = treadC.clone();
        carcassC = carcassC.clone();
        lateralSlipDeciDeg = lateralSlipDeciDeg.clone();
    }

    public static LapTyreSample capture(double[] tread, double[] carcass, double[] slipRadians, boolean keyboard) {
        if (Arrays.stream(tread).anyMatch(value -> !Double.isFinite(value))
            || Arrays.stream(carcass).anyMatch(value -> !Double.isFinite(value))
            || Arrays.stream(slipRadians).anyMatch(value -> !Double.isFinite(value))) {
            return null;
        }
        return new LapTyreSample(quantize(tread, 0, 200, 1), quantize(carcass, 0, 200, 1),
            quantize(slipRadians, -1800, 1800, 1800 / Math.PI), keyboard);
    }

    private static int[] quantize(double[] values, int min, int max, double scale) {
        return Arrays.stream(values).mapToInt(value -> (int) Math.round(Math.clamp(value * scale, min, max))).toArray();
    }
}
