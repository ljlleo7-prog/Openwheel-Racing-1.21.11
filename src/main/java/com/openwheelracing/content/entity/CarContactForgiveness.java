package com.openwheelracing.content.entity;

/**
 * iRacing-style forgiving netcode contact policy for car-to-car interactions.
 * Absorbs tiny latency-induced grazes without phantom air-gap hits, sudden
 * tyre-grip resets, or undeserved wing/suspension damage, while preserving
 * full momentum transfer and damage on genuine impacts.
 */
public final class CarContactForgiveness {
    private static final double MAX_LATENCY_MS = 250.0;
    private static final double MIN_NETCODE_SKIN_INSET = 0.02;
    private static final double MAX_NETCODE_SKIN_INSET = 0.08;
    private static final double MIN_NETCODE_DEADBAND = 0.015; // ~1.1 km/h
    private static final double MAX_NETCODE_DEADBAND = 0.075; // ~5.4 km/h
    private static final double FIRM_CONTACT_CLOSING = 0.25;  // ~18 km/h
    private static final double GLANCING_IMPULSE_SCALE = 0.55;
    private static final double LOCAL_TYRE_RESET_DELTA_V = 0.07; // ~5 km/h
    private static final double NETCODE_TYRE_RESET_DELTA_V = 0.14; // ~10 km/h
    private static final double LOCAL_DAMAGE_DELTA_V = 0.04; // ~2.9 km/h
    private static final double NETCODE_DAMAGE_DELTA_V = 0.12; // ~8.6 km/h
    private static final double NETCODE_EPOCH_BOUNDARY_DELTA_V = 0.10; // ~7.2 km/h

    private CarContactForgiveness() {}

    /**
     * Slightly insets remote car hitboxes when network latency is present so
     * visual daylight between cars does not trigger phantom netcode hits.
     */
    public static double effectiveSkin(double baseSkin, int endToEndLatencyMs) {
        if (endToEndLatencyMs <= 0) {
            return baseSkin;
        }
        double fraction = Math.clamp(endToEndLatencyMs / MAX_LATENCY_MS, 0.0, 1.0);
        double inset = MIN_NETCODE_SKIN_INSET + (MAX_NETCODE_SKIN_INSET - MIN_NETCODE_SKIN_INSET) * fraction;
        return Math.min(baseSkin, -inset);
    }

    /**
     * Minimum closing speed (blocks/tick) required to register a car-to-car impact.
     * Local/AI contacts keep the strict 1e-6 threshold; networked contacts absorb
     * small latency-induced grazes.
     */
    public static double closingDeadband(int endToEndLatencyMs) {
        if (endToEndLatencyMs <= 0) {
            return 1e-6;
        }
        double fraction = Math.clamp(endToEndLatencyMs / MAX_LATENCY_MS, 0.0, 1.0);
        return MIN_NETCODE_DEADBAND + (MAX_NETCODE_DEADBAND - MIN_NETCODE_DEADBAND) * fraction;
    }

    /**
     * Softens light glancing rubs in multiplayer (0.55x -> 1.0x) while keeping
     * full 1.0x impulse on firm impacts (>= ~18 km/h closing) and all local contacts.
     */
    public static double impulseScale(double closingSpeed, int endToEndLatencyMs) {
        if (endToEndLatencyMs <= 0 || closingSpeed >= FIRM_CONTACT_CLOSING) {
            return 1.0;
        }
        double deadband = closingDeadband(endToEndLatencyMs);
        if (closingSpeed <= deadband) {
            return 0.0;
        }
        double t = Math.clamp((closingSpeed - deadband) / (FIRM_CONTACT_CLOSING - deadband), 0.0, 1.0);
        return GLANCING_IMPULSE_SCALE + (1.0 - GLANCING_IMPULSE_SCALE) * t;
    }

    /** Light wheel-to-wheel rubs should not wipe tyre slip memory mid-corner. */
    public static boolean shouldResetTyres(double deltaV, int endToEndLatencyMs) {
        return deltaV >= (endToEndLatencyMs > 0 ? NETCODE_TYRE_RESET_DELTA_V : LOCAL_TYRE_RESET_DELTA_V);
    }

    /** Harmless glancing netcode rubs should not break wings or mark a lap dirty. */
    public static boolean shouldApplyDamageAndIncident(double deltaV, int endToEndLatencyMs) {
        return deltaV >= (endToEndLatencyMs > 0 ? NETCODE_DAMAGE_DELTA_V : LOCAL_DAMAGE_DELTA_V);
    }

    /** Only meaningful momentum transfers should force a CAR_CONTACT epoch boundary. */
    public static boolean shouldForceEpochBoundary(double deltaV, int endToEndLatencyMs) {
        return endToEndLatencyMs <= 0 || deltaV >= NETCODE_EPOCH_BOUNDARY_DELTA_V;
    }
}
