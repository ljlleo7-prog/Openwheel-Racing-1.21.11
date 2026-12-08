package com.openwheelracing.content.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TyreSmokeTest {
    @Test
    void eraSmokeRequiresFrictionWorkFromTheSlippingContact() {
        assertEquals(0, VehiclePhysics.eraTyreSmokeParticleCount(70, 13, 70, 95, 0, -500));
        assertEquals(0, VehiclePhysics.eraTyreSmokeParticleCount(70, 13, 70, 95, 0, 6_000));
        assertTrue(VehiclePhysics.eraTyreSmokeParticleCount(70, 13, 70, 95, 0, -6_000) > 0);
        assertTrue(VehiclePhysics.eraTyreSmokeParticleCount(50, 0, 0, 95, -3_000, 0) > 0);
        assertTrue(VehiclePhysics.eraTyreSmokeParticleCount(0, 0, 15, 95, 3_000, 0) > 0);
        assertEquals(1, VehiclePhysics.eraTyreSmokeParticleCount(0, 0, 0, 140, 0, 0));
    }
    @Test
    void smokeFollowsHeavyScrubAndIgnoresTypicalGripDriving() {
        assertEquals(0, VehiclePhysics.tyreSmokeParticleCount(40.0, 2.0, 38.0, 100.0));
        assertEquals(0, VehiclePhysics.tyreSmokeParticleCount(0.0, 0.0, 0.0, 100.0));
        assertTrue(VehiclePhysics.tyreSmokeParticleCount(0.0, 0.0, 8.0, 100.0) > 0);
        assertTrue(VehiclePhysics.tyreSmokeParticleCount(18.0, 0.0, 0.0, 100.0) > 0);
        assertTrue(VehiclePhysics.tyreSmokeParticleCount(6.0, 7.0, 6.0, 100.0) > 0);
    }

    @Test
    void overheatedTreadSmokesWithLessScrubAndLeavesResidualSmoke() {
        assertEquals(0, VehiclePhysics.tyreSmokeParticleCount(0.0, 0.0, 2.0, 100.0));
        assertTrue(VehiclePhysics.tyreSmokeParticleCount(0.0, 0.0, 2.0, 130.0) > 0);
        assertEquals(0, VehiclePhysics.tyreSmokeParticleCount(0.0, 0.0, 0.0, 130.0));
        assertEquals(1, VehiclePhysics.tyreSmokeParticleCount(0.0, 0.0, 0.0, 140.0));
        assertEquals(8, VehiclePhysics.tyreSmokeParticleCount(0.0, 0.0, 20.0, 140.0));
    }
}
