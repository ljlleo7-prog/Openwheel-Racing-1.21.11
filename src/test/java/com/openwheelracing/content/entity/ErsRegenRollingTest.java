package com.openwheelracing.content.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ErsRegenRollingTest {
    @Test
    void rearWheelRotationLimitsRecoverablePower() {
        assertEquals(0.0, VehiclePhysics.regenerationRollingFraction(0, 60));
        assertEquals(0.25, VehiclePhysics.regenerationRollingFraction(15, 60));
        assertEquals(1.0, VehiclePhysics.regenerationRollingFraction(60, 60));
        assertEquals(1.0, VehiclePhysics.regenerationRollingFraction(150, 60));
        assertEquals(0.0, VehiclePhysics.regenerationRollingFraction(-10, 60));
        assertEquals(0.0, VehiclePhysics.regenerationRollingFraction(30, 0));
    }
}
