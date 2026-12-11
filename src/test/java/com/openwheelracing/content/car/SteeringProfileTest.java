package com.openwheelracing.content.car;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SteeringProfileTest {
    @Test
    void factorySteeringTransitionsFromMoreLowSpeedLockToLessHighSpeedLock() {
        assertEquals(1.20, SteeringProfile.factoryAngleMultiplier(60), 1e-9);
        assertEquals(1.00, SteeringProfile.factoryAngleMultiplier(180), 1e-9);
        assertEquals(0.80, SteeringProfile.factoryAngleMultiplier(300), 1e-9);
        assertEquals(0.80, SteeringProfile.factoryAngleMultiplier(360), 1e-9);
        assertEquals(34.0, SteeringProfile.FACTORY.degreesAt(0), 1e-9);
    }

    @Test
    void interpolatesAbsoluteAngleAndClampsSpeedAtTheEndpoints() {
        var curve = SteeringProfile.FACTORY.withPoint(0, 80).withPoint(1, 40).withPoint(2, 25);
        assertEquals(20.0, curve.degreesAt(-10));
        assertEquals(15.0, curve.degreesAt(30));
        assertEquals(8.125, curve.degreesAt(90));
        assertEquals(2.0, curve.degreesAt(400));
        assertEquals(curve, new SteeringProfile(curve.packed()));
    }

    @Test
    void migratesPercentageCurvesAndKeepsTheLegacyNeutralProfileAdaptive() {
        assertTrue(new SteeringProfile(0x64646464646464L).isFactory());
        var migrated = new SteeringProfile(0x64646464646432L);
        assertEquals(17.0, migrated.degreesAt(0));
        assertEquals(17.0, migrated.degreesAt(60));
        assertEquals(migrated, new SteeringProfile(migrated.packed()));
    }
}
