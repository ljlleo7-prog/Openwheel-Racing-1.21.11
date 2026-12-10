package com.openwheelracing.content.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TyrePressureTest {
    @Test
    void trackGripTrimPreservesPressureAndDefaultsToNeutral() {
        long packed = TyrePressure.withLateralGrip(TyrePressure.DEFAULT, 97, 103);
        assertEquals(0.97, TyrePressure.lateralGrip(packed, true));
        assertEquals(1.03, TyrePressure.lateralGrip(packed, false));
        assertEquals(1.0, TyrePressure.lateralGrip(TyrePressure.DEFAULT, false));
        assertEquals(TyrePressure.psi(TyrePressure.DEFAULT, 0), TyrePressure.psi(packed, 0));
        assertThrows(IllegalArgumentException.class, () -> TyrePressure.withLateralGrip(packed, 100, 104));
    }

    @Test
    void roundTripsEachCornerAtDashboardPrecision() {
        long profile = TyrePressure.pack(19.25, 22.05, 23.35, 24.95);
        assertEquals(19.25, TyrePressure.psi(profile, 0));
        assertEquals(22.05, TyrePressure.psi(profile, 1));
        assertEquals(23.35, TyrePressure.psi(profile, 2));
        assertEquals(24.95, TyrePressure.psi(profile, 3));
        assertThrows(IllegalArgumentException.class, () -> TyrePressure.pack(Double.NaN, 22, 22, 22));
    }

    @Test
    void frontDefaultsToTwentyFourPsiWhileRearStaysAtItsReference() {
        for (int wheel = 0; wheel < 4; wheel++) {
            boolean front = wheel < 2;
            assertEquals(front ? 24.0 : 21.0, TyrePressure.psi(TyrePressure.DEFAULT, wheel));
            assertEquals(front ? 0.9775 : 1.0, TyrePressure.rollingResistance(TyrePressure.DEFAULT, wheel), 1e-9);
            assertEquals(front ? 0.975 : 1.0, TyrePressure.flexHeat(TyrePressure.DEFAULT, wheel), 1e-9);
            assertEquals(front ? 0.9990625 : 1.0, TyrePressure.grip(TyrePressure.DEFAULT, wheel), 1e-9);
        }
    }

    @Test
    void samePressureBelowFrontReferenceAndAboveRearReferenceChangesHeatAndDragInOppositeDirections() {
        long profile = TyrePressure.pack(22, 23, 22, 21);
        assertTrue(TyrePressure.rollingResistance(profile, 0) > 1.0);
        assertTrue(TyrePressure.rollingResistance(profile, 2) < 1.0);
        assertTrue(TyrePressure.flexHeat(profile, 0) > 1.0);
        assertTrue(TyrePressure.flexHeat(profile, 2) < 1.0);
        assertTrue(TyrePressure.grip(profile, 0) < TyrePressure.grip(profile, 1));
        assertTrue(TyrePressure.grip(profile, 2) < TyrePressure.grip(profile, 3));
        assertEquals(TyrePressure.grip(profile, 0), TyrePressure.grip(profile, 2));
        long highPressure = TyrePressure.pack(31, 100, 29, 100);
        assertEquals(TyrePressure.grip(highPressure, 0), TyrePressure.grip(highPressure, 1));
        assertEquals(TyrePressure.grip(highPressure, 2), TyrePressure.grip(highPressure, 3));
    }
}
