package com.openwheelracing.content.entity;

/** ERA wake envelope; distances are blocks and speeds are metres/second. */
final class SlipstreamPhysics {
    static final double RANGE = 40;

    private SlipstreamPhysics() {}

    static double strength(double behind, double lateral, double height, double alignment,
                           double followerSpeed, double leaderSpeed) {
        if (behind <= 0 || behind >= RANGE || Math.abs(height) >= 1.5 || alignment <= .8) return 0;
        double distanceFraction = Math.clamp((behind - 8.0) / (RANGE - 8.0), 0.0, 1.0);
        // Retain most of the close wake around 20 m, then fade to clean air.
        double distance = 1.0 - distanceFraction * distanceFraction * (0.4 + 0.6 * distanceFraction);
        double width = 1.5 + behind * .05;
        double sideways = Math.clamp(1 - Math.abs(lateral) / width, 0, 1);
        double vertical = 1 - Math.abs(height) / 1.5;
        double speed = Math.clamp((Math.min(followerSpeed, leaderSpeed) - 10) / 20, 0, 1);
        return distance * sideways * vertical * speed * Math.clamp((alignment - .8) / .2, 0, 1);
    }

    static double dragMultiplier(double strength) { return 1 - .20 * Math.clamp(strength, 0, 1); }
    static double downforceMultiplier(double strength) { return 1 - .10 * Math.clamp(strength, 0, 1); }
    static double coolingMultiplier(double strength) { return 1 - .10 * Math.clamp(strength, 0, 1); }
}
