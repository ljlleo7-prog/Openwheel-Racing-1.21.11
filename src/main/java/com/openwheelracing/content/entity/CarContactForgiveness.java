package com.openwheelracing.content.entity;

/**
 * iRacing-style forgiving netcode contact policy for car-to-car interactions.
 * Keeps cars 100% solid (no coast-through phasing and full normal separation)
 * while removing air-gap hitbox inflation and sparing light rubs from tyre-grip
 * resets, wing/suspension damage, lap invalidation, and forced epoch resets.
 */
public final class CarContactForgiveness {
    private static final double MAX_LATENCY_MS = 250.0;
    private static final double MIN_NETCODE_SKIN_INSET = 0.015;
    private static final double MAX_NETCODE_SKIN_INSET = 0.04;
    private static final double LOCAL_TYRE_RESET_DELTA_V = 0.07; // ~5 km/h
    private static final double NETCODE_TYRE_RESET_DELTA_V = 0.14; // ~10 km/h
    private static final double LOCAL_DAMAGE_DELTA_V = 0.04; // ~2.9 km/h
    private static final double NETCODE_DAMAGE_DELTA_V = 0.12; // ~8.6 km/h
    private static final double NETCODE_EPOCH_BOUNDARY_DELTA_V = 0.10; // ~7.2 km/h

    private CarContactForgiveness() {}

    /**
     * Slightly insets remote car hitboxes (1.5-4 cm) when network latency is present
     * so visual daylight between cars does not trigger phantom air-gap netcode hits,
     * while keeping the car body fully solid.
     */
    public static double effectiveSkin(double baseSkin, int endToEndLatencyMs) {
        if (endToEndLatencyMs <= 0) {
            return baseSkin;
        }
        double fraction = Math.clamp(endToEndLatencyMs / MAX_LATENCY_MS, 0.0, 1.0);
        double inset = MIN_NETCODE_SKIN_INSET + (MAX_NETCODE_SKIN_INSET - MIN_NETCODE_SKIN_INSET) * fraction;
        return Math.min(baseSkin, -inset);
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
