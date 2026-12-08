package com.openwheelracing.content.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DrivenAxleSpeedTest {
    @Test
    void launchWheelspinRaisesDrivelineSpeedAboveChassisSpeed() {
        assertEquals(39.6, VehiclePhysics.drivenAxleSpeedMetersPerSecond(
            120.0, 120.0, 0.33, 10.0, true), 1.0E-12);
    }

    @Test
    void differentialCarrierUsesAverageSignedWheelRotation() {
        assertEquals(0.0, VehiclePhysics.drivenAxleSpeedMetersPerSecond(
            100.0, -100.0, 0.33, 20.0, true), 1.0E-12);
    }

    @Test
    void chassisSpeedIsUsedOnlyBeforeWheelStateInitialization() {
        assertEquals(18.0, VehiclePhysics.drivenAxleSpeedMetersPerSecond(
            0.0, 0.0, 0.33, 18.0, false), 1.0E-12);
        assertEquals(0.0, VehiclePhysics.drivenAxleSpeedMetersPerSecond(
            0.0, 0.0, 0.33, 18.0, true), 1.0E-12);
    }
    @Test
    void poweredWheelsCanSlipWithoutDrivingTheDifferentialBeyondTheLimiter() {
        double radius = 0.33;
        double inertia = 1.20;
        double dt = 0.0125;
        double axleLimit = 27.78;
        double roadSpeed = 10.0;
        double wheel = roadSpeed / radius;
        for (int step = 0; step < 160; step++) {
            double axleSpeed = wheel * radius;
            double driveForce = VehiclePhysics.governedDriveForce(40_000.0, axleSpeed, axleLimit, radius, inertia, dt);
            wheel = VehiclePhysics.drivenWheelAngularSpeed(wheel, driveForce * 0.5, 0.0, roadSpeed, radius, inertia, dt);
            assertTrue(wheel * radius <= axleLimit + 1.0E-9);
        }
        assertTrue(wheel * radius - roadSpeed > 10.0);
        assertEquals(0.0, VehiclePhysics.governedDriveForce(40_000.0, axleLimit, axleLimit, radius, inertia, dt));
    }

    @Test
    void wheelspinAndClutchSlipCannotTriggerMechanicalOverrev() {
        assertEquals(7_000.0, VehiclePhysics.dynamicBackdrivenRpm(18_000.0, 7_000.0, false));
        assertEquals(0.0, VehiclePhysics.dynamicBackdrivenRpm(18_000.0, 16_000.0, true));
        assertEquals(16_000.0, VehiclePhysics.dynamicBackdrivenRpm(18_000.0, 16_000.0, false));
        assertEquals(-33.0, VehiclePhysics.signedDrivenAxleSpeedMetersPerSecond(
            -100.0, -100.0, 0.33, 20.0, true), 1.0E-12);
    }
}
