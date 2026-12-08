package com.openwheelracing.content.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LongitudinalWheelDynamicsTest {
    @Test
    void freelyRollingWheelHasZeroSlip() {
        assertEquals(0.0, VehiclePhysics.kinematicLongitudinalSlip(30.0 / 0.33, 0.33, 30.0), 1.0E-12);
    }

    @Test
    void lockedWheelHasFullBrakingSlip() {
        assertEquals(-1.0, VehiclePhysics.kinematicLongitudinalSlip(0.0, 0.33, 30.0), 1.0E-12);
    }

    @Test
    void tractionControlStrengthBlendsOnlyPositiveDriveTorque() {
        assertEquals(10_000.0, VehiclePhysics.tractionControlledDriveRequest(10_000.0, 4_000.0, 0.0), 1.0E-12);
        assertEquals(7_000.0, VehiclePhysics.tractionControlledDriveRequest(10_000.0, 4_000.0, 0.5), 1.0E-12);
        assertEquals(4_000.0, VehiclePhysics.tractionControlledDriveRequest(10_000.0, 4_000.0, 1.0), 1.0E-12);
        assertEquals(-5_000.0, VehiclePhysics.tractionControlledDriveRequest(-5_000.0, 1_000.0, 1.0), 1.0E-12);
    }

    @Test
    void tractionControlRetainsDriveForWheelspinOnExtremelyLowGrip() {
        double minimumOutput = 10_000.0 * VehiclePhysics.MIN_TRACTION_CONTROL_OUTPUT_FRACTION;
        assertEquals(minimumOutput,
            VehiclePhysics.tractionControlledDriveRequest(10_000.0, 100.0, 1.0), 1.0E-12);
        assertEquals((10_000.0 + minimumOutput) * 0.5,
            VehiclePhysics.tractionControlledDriveRequest(10_000.0, 100.0, 0.5), 1.0E-12);
        assertEquals(minimumOutput,
            VehiclePhysics.tractionControlledDriveRequest(10_000.0, -1_000.0, 1.0), 1.0E-12);
    }

    @Test
    void classicTractionControlCanReduceDriveToTheGripLimit() {
        assertEquals(100.0,
            VehiclePhysics.tractionControlledDriveRequest(10_000.0, 100.0, 1.0, false), 1.0E-12);
        assertEquals(5_050.0,
            VehiclePhysics.tractionControlledDriveRequest(10_000.0, 100.0, 0.5, false), 1.0E-12);
    }

    @Test
    void selectableTcStrengthBlendsItsForceEnvelopeInsteadOfBecomingAbsolute() {
        assertEquals(1.06, VehiclePhysics.tractionControlForceEnvelope(false, 0.98, 1.0), 1.0E-12);
        assertEquals(1.02, VehiclePhysics.tractionControlForceEnvelope(true, 0.98, 0.5), 1.0E-12);
        assertEquals(0.98, VehiclePhysics.tractionControlForceEnvelope(true, 0.98, 1.0), 1.0E-12);
    }

    @Test
    void defaultTcStillLeavesMildRearSlipAuthority() {
        double envelope = VehiclePhysics.tractionControlForceEnvelope(true, 1.02, 0.35);

        assertTrue(envelope > 1.04);
        assertTrue(envelope < VehiclePhysics.BASE_GRIP_ENVELOPE);
    }

    @Test
    void sidewaysCarRetainsPartialThrottleAuthority() {
        assertEquals(1.0, VehiclePhysics.offAxisDriveAuthority(30.0, 30.0), 1.0E-12);
        double sidewaysAuthority = VehiclePhysics.offAxisDriveAuthority(0.0, 30.0);
        assertTrue(sidewaysAuthority >= 0.30 && sidewaysAuthority < 1.0);
    }

    @Test
    void reverseClutchTransmitsBrakeTorqueAboveTheReverseSpeedLimit() {
        double forwardSpeed = 30.0;
        double reverseSpeedLimit = 60.0 / 3.6;
        assertEquals(0.0, VehiclePhysics.reverseGearTravelSpeed(forwardSpeed), 1.0E-12);
        assertTrue(VehiclePhysics.reverseGearTravelSpeed(-forwardSpeed) > reverseSpeedLimit);
        double axleForce = -VehiclePhysics.slippingClutchDriveForce(95_000.0, 4_000.0, 13_000.0, reverseSpeedLimit, 5.0);
        assertTrue(axleForce < -15_000.0);
        double slip = VehiclePhysics.unassistedBrakingSlip(0.08, axleForce * 0.5, 0.0, 6_000.0, 6_000.0);
        double angularTarget = VehiclePhysics.brakingWheelAngularTarget(forwardSpeed, 0.33, forwardSpeed, slip);
        assertEquals(-1.0, VehiclePhysics.kinematicLongitudinalSlip(angularTarget, 0.33, forwardSpeed), 1.0E-12);
    }

    @Test
    void slippingClutchRpmMovesTowardTheLoadedTargetWithoutSurging() {
        assertEquals(1_075.0, VehiclePhysics.slippingClutchRpm(900.0, 4_000.0, 0.05), 1.0E-12);
        assertEquals(3_650.0, VehiclePhysics.slippingClutchRpm(4_000.0, 900.0, 0.05), 1.0E-12);
        assertEquals(4_000.0, VehiclePhysics.slippingClutchRpm(3_950.0, 4_000.0, 0.05), 1.0E-12);
    }

    @Test
    void brakingTargetReducesWheelSpeedInEitherRollingDirection() {
        double forward = VehiclePhysics.brakingWheelAngularTarget(30.0, 0.33, 30.0, 0.20);
        double reverse = VehiclePhysics.brakingWheelAngularTarget(-30.0, 0.33, 30.0, 0.20);

        assertEquals(24.0 / 0.33, forward, 1.0E-12);
        assertEquals(-24.0 / 0.33, reverse, 1.0E-12);
        assertTrue(Math.abs(forward) < 30.0 / 0.33);
        assertTrue(Math.abs(reverse) < 30.0 / 0.33);
    }

    @Test
    void brakingTargetCannotDriveWheelThroughZero() {
        assertEquals(0.0, VehiclePhysics.brakingWheelAngularTarget(3.0, 0.33, 30.0, 0.50), 1.0E-12);
        assertEquals(0.0, VehiclePhysics.brakingWheelAngularTarget(-3.0, 0.33, 30.0, 0.50), 1.0E-12);
    }

    @Test
    void excessDriveTorqueKeepsAcceleratingAFreeSpinningWheel() {
        double previousSpeed = 40.0;
        double nextSpeed = VehiclePhysics.drivenWheelAngularSpeed(
            previousSpeed, 2_000.0, 500.0, 0.0, 0.33, 1.20, 0.05);

        assertTrue(nextSpeed > previousSpeed);
        assertEquals(previousSpeed,
            VehiclePhysics.drivenWheelAngularSpeed(previousSpeed, 500.0, 500.0,
                previousSpeed * 0.33, 0.33, 1.20, 0.05), 1.0E-12);
    }

    @Test
    void frictionReactionCannotOvershootWheelAndGroundSynchronization() {
        double synchronizedSpeed = 30.0 / 0.33;
        assertEquals(synchronizedSpeed,
            VehiclePhysics.drivenWheelAngularSpeed(synchronizedSpeed + 2.0,
                0.0, 20_000.0, 30.0, 0.33, 1.20, 0.05), 1.0E-12);
    }

    @Test
    void tractionControlSoftensContinuouslyAtLowSpeed() {
        assertEquals(1.30, VehiclePhysics.lowSpeedTractionEnvelope(8.0, 1.02), 1.0E-12);
        assertEquals(1.16, VehiclePhysics.lowSpeedTractionEnvelope(16.5, 1.02), 1.0E-12);
        assertEquals(1.02, VehiclePhysics.lowSpeedTractionEnvelope(25.0, 1.02), 1.0E-12);

        assertEquals(0.14, VehiclePhysics.lowSpeedTractionControlStrength(8.0, 0.35), 1.0E-12);
        assertEquals(0.245, VehiclePhysics.lowSpeedTractionControlStrength(16.5, 0.35), 1.0E-12);
        assertEquals(0.35, VehiclePhysics.lowSpeedTractionControlStrength(25.0, 0.35), 1.0E-12);
    }

    @Test
    void nearStationarySettlingIsSmoothAndFadesWithSpeed() {
        double stoppedGain = VehiclePhysics.nearStationarySettlingGain(0.0, 0.0125);
        double creepingGain = VehiclePhysics.nearStationarySettlingGain(0.45, 0.0125);
        double rollingGain = VehiclePhysics.nearStationarySettlingGain(1.5, 0.0125);

        assertTrue(stoppedGain > creepingGain);
        assertTrue(creepingGain > rollingGain);
        assertTrue(stoppedGain < 1.0);
        assertEquals(0.0, VehiclePhysics.nearStationarySettlingGain(2.0, 0.0125), 1.0E-12);
    }

    @Test
    void blockedContactSettlingScalesWithBlockedMotion() {
        double partialContact = VehiclePhysics.blockedContactSettlingGain(0.45, 0.05);
        double fullContact = VehiclePhysics.blockedContactSettlingGain(1.0, 0.05);

        assertTrue(partialContact > 0.0);
        assertTrue(fullContact > partialContact);
        assertEquals(0.0, VehiclePhysics.blockedContactSettlingGain(0.0, 0.05), 1.0E-12);
    }
}
