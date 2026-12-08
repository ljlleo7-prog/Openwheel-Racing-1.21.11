package com.openwheelracing.content.entity;

import java.util.Locale;

public enum VehiclePhysicsPreset {
    CLASSIC,
    DYNAMIC,
    ERA;

    public boolean isDynamic() {
        return this == DYNAMIC;
    }

    public double downforceMultiplier() {
        return this == ERA ? 0.95 : 1.0;
    }

    public double tyreGripMultiplier() {
        return this == ERA ? 0.95 : 1.0;
    }

    public static VehiclePhysicsPreset fromName(String name) {
        if (name == null) return DYNAMIC;
        try {
            return valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return DYNAMIC;
        }
    }
}
