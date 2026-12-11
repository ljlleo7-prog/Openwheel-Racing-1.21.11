package com.openwheelracing.content.entity;

import com.openwheelracing.content.car.PedalProfile.Reference;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AxleGripBalanceTest {
    @Test
    void trailBrakingPreservesSteeringDuringPartialBrakeAndKeepsHeavyBrakeStability() {
        assertEquals(0.0, VehiclePhysics.trailBrakeSteeringBlend(0.25, 0.0));
        assertEquals(0.95, VehiclePhysics.trailBrakeSteeringBlend(0.25, 1.0), 1e-9);
        assertEquals(0.475, VehiclePhysics.trailBrakeSteeringBlend(0.25, 0.5), 1e-9);
        assertEquals(0.20, VehiclePhysics.trailBrakeSteeringBlend(1.0, 1.0), 1e-9);
    }

    @Test
    void residualWheelspinTransfersTheSameForceToCarAndOpposingTorqueToWheel() {
        double reaction = VehiclePhysics.wheelspinReactionForce(4_000, 150, 0, 20, 0.33, 1.2, 0.01);
        double after = VehiclePhysics.drivenWheelAngularSpeed(150, 0, reaction, 20, 0.33, 1.2, 0.01);
        assertEquals(4_000, reaction);
        assertEquals(139, after, 1e-8);
        double nearGrip = VehiclePhysics.wheelspinReactionForce(4_000, 62, 0, 20, 0.33, 1.2, 0.01);
        assertTrue(nearGrip > 0.0 && nearGrip < reaction);
        assertEquals(20 / 0.33, VehiclePhysics.drivenWheelAngularSpeed(62, 0, nearGrip, 20, 0.33, 1.2, 0.01), 1e-8);
    }
    @Test
    void pedalReferenceRespondsToGripLossOnTheSelectedAxle() {
        double front = VehiclePhysics.longitudinalGripRemaining(8_000, 10_000, 6_000);
        double dryRear = VehiclePhysics.longitudinalGripRemaining(6_000, 6_000, 0);
        double wetRear = VehiclePhysics.longitudinalGripRemaining(3_000, 4_000, 0);
        assertEquals(6_400, front, 1e-8);
        assertEquals(12_400, VehiclePhysics.eraPedalReferenceGrip(Reference.ALL, front, dryRear, true, 0.6), 1e-8);
        assertEquals(9_400, VehiclePhysics.eraPedalReferenceGrip(Reference.ALL, front, wetRear, true, 0.6), 1e-8);
        assertEquals(6_000, VehiclePhysics.eraPedalReferenceGrip(Reference.REAR, front, dryRear, false, 0.46), 1e-8);
        assertEquals(3_000, VehiclePhysics.eraPedalReferenceGrip(Reference.REAR, front, wetRear, false, 0.46), 1e-8);
        assertEquals(9_600, VehiclePhysics.eraPedalReferenceGrip(Reference.FRONT, front, wetRear, false, 0.4), 1e-8);
        assertEquals(7_500, VehiclePhysics.eraPedalReferenceGrip(Reference.REAR, front, wetRear, true, 0.6), 1e-8);
    }
    @Test
    void powertrainBrakingIsIncludedWhenTargetingEffectiveFrontBias() {
        VehiclePhysics.BrakeAxleRequests requests = VehiclePhysics.balanceBrakeRequests(
            30_000.0, 6_000.0, 0.64);

        double total = requests.front() + requests.rear();
        assertEquals(30_000.0, total, 1.0E-9,
            "Powertrain braking must replace rear friction braking, not add to pedal demand");
        assertEquals(0.64, requests.front() / total, 1.0E-12);
        assertEquals(6_000.0, requests.rearPowertrain(), 1.0E-12);
    }

    @Test
    void excessiveRegenerationIsClippedToRequestedRearBrakeShare() {
        VehiclePhysics.BrakeAxleRequests requests = VehiclePhysics.balanceBrakeRequests(
            10_000.0, 8_000.0, 0.64);

        assertEquals(6_400.0, requests.front(), 1.0E-12);
        assertEquals(3_600.0, requests.rear(), 1.0E-12);
        assertEquals(3_600.0, requests.rearPowertrain(), 1.0E-12);
    }

    @Test
    void liftOffPowertrainBrakingRemainsAvailableWithoutPedalDemand() {
        VehiclePhysics.BrakeAxleRequests requests = VehiclePhysics.balanceBrakeRequests(
            0.0, 5_000.0, 0.64);

        assertEquals(0.0, requests.front(), 1.0E-12);
        assertEquals(5_000.0, requests.rear(), 1.0E-12);
    }

    @Test
    void steeringUnderBrakingMovesTargetForwardOfDynamicLoadShare() {
        assertEquals(0.64, VehiclePhysics.dynamicFrontBrakeShare(
            6_000.0, 4_000.0, 1.0, 0.58, 0.0), 1.0E-12);
        assertEquals(0.60, VehiclePhysics.dynamicFrontBrakeShare(
            6_000.0, 4_000.0, 0.0, 0.58, 0.0), 1.0E-12);
    }

    @Test
    void aeroLoadReducesForwardBrakeBiasDuringTurnIn() {
        double mechanical = VehiclePhysics.dynamicFrontBrakeShare(6_000.0, 4_000.0, 1.0, 0.58, 0.0);
        double aeroLoaded = VehiclePhysics.dynamicFrontBrakeShare(12_000.0, 8_000.0, 1.0, 0.58, 0.5);
        assertEquals(0.64, mechanical, 1.0E-12);
        assertEquals(0.62, aeroLoaded, 1.0E-12);
    }

    @Test
    void keyboardPedalRetainsRoomForLockAfterTheTyreGripPeak() {
        assertEquals(5_600.0, VehiclePhysics.unassistedKeyboardBrakeRequest(0.5, 40_000.0, 10_000.0), 1.0E-9);
        assertEquals(11_200.0, VehiclePhysics.unassistedKeyboardBrakeRequest(1.0, 40_000.0, 10_000.0), 1.0E-9);
        assertEquals(40_000.0, VehiclePhysics.unassistedKeyboardBrakeRequest(1.0, 40_000.0, 50_000.0), 1.0E-9);
    }

    @Test
    void lateralGripRetentionDropsOnlyBeyondPeakSlip() {
        assertEquals(1.0, VehiclePhysics.postPeakLateralGrip(Math.PI * 0.5), 1.0E-12);
        assertEquals(0.88, VehiclePhysics.postPeakLateralGrip(Math.toRadians(-110.0)), 1.0E-12);
    }

    @Test
    void softAssistEnvelopePermitsSmallCombinedSlip() {
        double limited = VehiclePhysics.softCombinedLongitudinalLimit(
            12_000.0, 6_000.0, 10_000.0, 10_000.0, 1.0, 1.06);

        assertTrue(limited > 8_000.0, "Assist should permit some slip beyond the unit friction circle");
        assertTrue(limited < 12_000.0, "Assist should still bound a grossly excessive request");
    }

    @Test
    void brakingPreservesTyreTurnInAndSpinRecoveryMomentBelowYawLimit() {
        double baseline = VehiclePhysics.balancedHandlingYawMoment(
            12_000.0, -8_000.0, Math.toRadians(6.0), 40.0, 0.4, 3.6, 0.0, 0.0, 1.0, 1.0, 1.0, true);
        double braking = VehiclePhysics.balancedHandlingYawMoment(
            12_000.0, -8_000.0, Math.toRadians(6.0), 40.0, 0.4, 3.6, 1.0, 0.0, 1.0, 1.0, 1.0, true);
        double recovering = VehiclePhysics.balancedHandlingYawMoment(
            -12_000.0, -8_000.0, Math.toRadians(6.0), 40.0, 0.4, 3.6, 1.0, 0.0, 1.0, 1.0, 1.0, true);

        double legacyBraking = VehiclePhysics.balancedHandlingYawMoment(
            12_000.0, -8_000.0, Math.toRadians(6.0), 40.0, 0.4, 3.6, 1.0, 0.0, 1.0, 1.0, 1.0, false);

        assertEquals(880.0, legacyBraking, 1.0E-9);
        assertTrue(baseline > 4_000.0);
        assertEquals(4_000.0, braking, 1.0E-9);
        assertEquals(-20_000.0, recovering, 1.0E-9);
    }

    @Test
    void throttleRelievesCounterYawOnlyBelowTargetYawRate() {
        double belowTarget = VehiclePhysics.balancedHandlingYawMoment(
            10_000.0, -8_000.0, Math.toRadians(6.0), 55.0, 0.0, 3.6, 0.0, 1.0, 1.0, 1.0, 1.0, true);
        double coasting = VehiclePhysics.balancedHandlingYawMoment(
            10_000.0, -8_000.0, Math.toRadians(6.0), 55.0, 0.0, 3.6, 0.0, 0.0, 1.0, 1.0, 1.0, true);
        double aboveTarget = VehiclePhysics.balancedHandlingYawMoment(
            10_000.0, -8_000.0, Math.toRadians(6.0), 55.0, 2.0, 3.6, 0.0, 1.0, 1.0, 1.0, 1.0, true);

        assertEquals(5_600.0, belowTarget, 1.0E-9);
        assertEquals(3_600.0, coasting, 1.0E-9);
        assertEquals(2_000.0, aboveTarget, 1.0E-9);
    }

    @Test
    void extraCornerRotationFadesOutBeforeFlatOutCornerSpeed() {
        assertEquals(1.0, VehiclePhysics.lowSpeedCornerRotationBlend(30.0), 1.0E-12);
        assertEquals(0.5, VehiclePhysics.lowSpeedCornerRotationBlend(42.5), 1.0E-12);
        assertEquals(0.0, VehiclePhysics.lowSpeedCornerRotationBlend(55.0), 1.0E-12);
        assertEquals(0.0, VehiclePhysics.lowSpeedCornerRotationBlend(70.0), 1.0E-12);
    }

    @Test
    void lowSpeedRearCorneringStiffnessRemovesNeutralUndersteerWithoutChangingHighSpeedBalance() {
        assertEquals(0.92, VehiclePhysics.lowSpeedRearCorneringStiffnessScale(30.0, 1.0), 1.0E-12);
        assertEquals(0.96, VehiclePhysics.lowSpeedRearCorneringStiffnessScale(42.5, 1.0), 1.0E-12);
        assertEquals(1.0, VehiclePhysics.lowSpeedRearCorneringStiffnessScale(55.0, 1.0), 1.0E-12);
    }

    @Test
    void brakingDisablesNeutralAndThrottleYawAuthority() {
        double neutralBraking = VehiclePhysics.balancedHandlingYawMoment(
            0.0, -10_000.0, Math.toRadians(8.0), 25.0, 0.0, 3.6, 0.05, 0.0, 1.0, 1.0, 1.0, true);
        double throttleAndBrake = VehiclePhysics.balancedHandlingYawMoment(
            0.0, -10_000.0, Math.toRadians(8.0), 25.0, 0.0, 3.6, 0.05, 1.0, 1.0, 1.0, 1.0, true);

        assertEquals(-10_000.0, neutralBraking, 1.0E-9);
        assertEquals(-10_000.0, throttleAndBrake, 1.0E-9);
    }

    @Test
    void fullBrakeRetainsTyreTurnInFromEitherAxleBelowYawLimit() {
        double rearTurnIn = VehiclePhysics.balancedHandlingYawMoment(
            0.0, 10_000.0, Math.toRadians(8.0), 35.0, 0.2, 3.6, 1.0, 0.0, 1.0, 1.0, 1.0, true);
        double bothAxlesTurnIn = VehiclePhysics.balancedHandlingYawMoment(
            10_000.0, 10_000.0, Math.toRadians(8.0), 35.0, 0.2, 3.6, 1.0, 0.0, 1.0, 1.0, 1.0, true);

        assertEquals(10_000.0, rearTurnIn, 1.0E-9);
        assertEquals(20_000.0, bothAxlesTurnIn, 1.0E-9);
    }

    @Test
    void brakingActivelyRecoversExcessYawEstablishedBeforePedalApplication() {
        double recovering = VehiclePhysics.balancedHandlingYawMoment(
            10_000.0, -10_000.0, Math.toRadians(8.0), 25.0, 2.0, 3.6, 1.0, 0.0, 1.0, 1.0, 1.0, true);

        assertTrue(recovering < -10_000.0);
    }

    @Test
    void brakingRecoveryOpposesWetStyleRotationAgainstSteeringDirection() {
        double recovering = VehiclePhysics.balancedHandlingYawMoment(
            10_000.0, -10_000.0, Math.toRadians(8.0), 25.0, -1.0, 3.6,
            1.0, 0.0, 1.0, 1.0, 1.0, true);

        assertTrue(recovering > 10_000.0);
    }

    @Test
    void brakingSlipFollowsCombinedUtilizationAndLoad() {
        assertEquals(0.12, VehiclePhysics.unassistedBrakingSlip(
            0.12, 4_000.0, 2_000.0, 7_000.0, 7_000.0), 1.0E-12);
        assertEquals(1.0, VehiclePhysics.unassistedBrakingSlip(
            0.12, 4_000.0, 2_000.0, 3_500.0, 3_500.0), 1.0E-12);
    }

    @Test
    void lowSpeedRearAbsKeepsAnOverloadedRearTyreBelowLock() {
        double brakeRequest = -1_300.0;
        double lateralForce = 600.0;
        double limit = 1_000.0;
        double rearRequest = VehiclePhysics.rearBrakeRequestWithLowSpeedAbs(
            brakeRequest, 0.0, lateralForce, limit, limit, VehiclePhysics.lowSpeedRearAbsStrength(8.0));

        double unassistedSlip = VehiclePhysics.unassistedBrakingSlip(0.05, brakeRequest, lateralForce, limit, limit);
        double rearSlip = VehiclePhysics.unassistedBrakingSlip(0.05, rearRequest, lateralForce, limit, limit);
        assertEquals(1.0, unassistedSlip, 1.0E-12);
        assertTrue(rearSlip < 0.25);
        assertEquals(-rearRequest, VehiclePhysics.rearBrakeRequestWithLowSpeedAbs(
            -brakeRequest, 0.0, lateralForce, limit, limit, VehiclePhysics.lowSpeedRearAbsStrength(8.0)), 1.0E-12);
        assertEquals(brakeRequest, VehiclePhysics.rearBrakeRequestWithLowSpeedAbs(
            brakeRequest, 0.0, lateralForce, limit, limit, VehiclePhysics.lowSpeedRearAbsStrength(20.0)), 1.0E-12);
    }

    @Test
    void lockedTyreForceOpposesPatchTravelWithReducedGrip() {
        VehiclePhysics.PlanarForce force = VehiclePhysics.slidingTyreForce(-4.0, 3.0, 1_000.0, 1_000.0);

        assertEquals(-704.0, force.longitudinal(), 1.0E-12);
        assertEquals(-528.0, force.lateral(), 1.0E-12);
        assertEquals(0.0, VehiclePhysics.longitudinalSlidingBlend(0.15), 1.0E-12);
        assertEquals(1.0, VehiclePhysics.longitudinalSlidingBlend(-1.0), 1.0E-12);
    }

    @Test
    void lowSpeedThrottleSlipBuildsNearCombinedGripAndFadesWithSpeed() {
        double allowance = VehiclePhysics.lowSpeedDriveSlipAllowance(6.0);
        double rollingSlip = 0.04;

        assertEquals(rollingSlip, VehiclePhysics.lowSpeedDrivenSlip(
            rollingSlip, 400.0, 0.0, 1_000.0, 1_000.0, allowance), 1.0E-12);
        double straight = VehiclePhysics.lowSpeedDrivenSlip(
            rollingSlip, 900.0, 0.0, 1_000.0, 1_000.0, allowance);
        double cornering = VehiclePhysics.lowSpeedDrivenSlip(
            rollingSlip, 900.0, 900.0, 1_000.0, 1_000.0, allowance);
        assertTrue(straight > rollingSlip);
        assertTrue(cornering > straight && cornering <= rollingSlip + allowance);
        assertEquals(0.0, VehiclePhysics.lowSpeedDriveSlipAllowance(20.0), 1.0E-12);
    }

    @Test
    void cornerExitAllowsBoundedExtraDriveOnlyWithSteeringAndLateralDemand() {
        double steering = Math.toRadians(6.0);
        double envelope = 1.06;
        double straight = VehiclePhysics.cornerExitTractionTarget(envelope, 0.0, 0.9);
        double corner = VehiclePhysics.cornerExitTractionTarget(envelope, steering, 0.9);

        assertEquals(envelope, VehiclePhysics.cornerExitTractionTarget(envelope, steering, 0.0), 1.0E-12);
        assertTrue(corner > straight);
        assertTrue(corner < envelope);
    }

    @Test
    void brakingRecoveryStillOpposesResidualYawAfterSteeringRelease() {
        double straightRecovery = VehiclePhysics.balancedHandlingYawMoment(
            -10_000.0, 6_000.0, 0.0, 45.0, -1.0, 3.6, 1.0, 0.0, 1.0, 1.0, 1.0, true);

        assertTrue(straightRecovery > 0.0,
            "Straightening the wheel while braking must still oppose residual spin yaw");
    }

    @Test
    void zeroYawAdjustmentsRestoreRawMomentAndRearStiffness() {
        double rawMoment = VehiclePhysics.balancedHandlingYawMoment(
            12_000.0, -8_000.0, Math.toRadians(6.0), 25.0, 0.4, 3.6,
            1.0, 1.0, 0.0, 0.0, 0.0, true);

        assertEquals(4_000.0, rawMoment, 1.0E-9);
        assertEquals(1.0,
            VehiclePhysics.lowSpeedRearCorneringStiffnessScale(25.0, 0.0), 1.0E-12);
        assertEquals(0.88,
            VehiclePhysics.lowSpeedRearCorneringStiffnessScale(25.0, 1.5), 1.0E-12);
    }
}
