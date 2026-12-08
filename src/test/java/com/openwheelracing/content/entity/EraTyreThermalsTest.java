package com.openwheelracing.content.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EraTyreThermalsTest {
    @Test
    void permanentGripLossCombinesTreadWearAndBlistering() {
        assertEquals(0.0, EraTyreThermals.permanentGripLoss(0.0, 0.0));
        assertEquals(0.5, EraTyreThermals.permanentGripLoss(90.0, 0.0));
        assertEquals(0.23, EraTyreThermals.permanentGripLoss(0.0, 1.0), 1e-9);
        assertEquals(0.615, EraTyreThermals.permanentGripLoss(90.0, 1.0), 1e-9);
    }

    @Test
    void displayedWearAddsPermanentBlisterDamageGradually() {
        assertEquals(0.0, EraTyreThermals.displayedPermanentWear(0.0, 0.0));
        assertEquals(30.0, EraTyreThermals.displayedPermanentWear(30.0, 0.0));
        assertEquals(30.161, EraTyreThermals.displayedPermanentWear(30.0, 0.1), 1e-6);
        assertEquals(34.025, EraTyreThermals.displayedPermanentWear(30.0, 0.5), 1e-6);
        assertEquals(46.1, EraTyreThermals.displayedPermanentWear(30.0, 1.0), 1e-6);
        assertEquals(100.0, EraTyreThermals.displayedPermanentWear(100.0, 1.0));
    }

    @Test
    void aSingleSevereScrubTickDoesNotCauseAFullPointOfDisplayedBlisterWear() {
        double previousBlister = 0.7;
        double blister = EraTyreThermals.blisterAtThreshold(previousBlister, 150, 110, 120, 1.0, 0.05);
        double wearBefore = EraTyreThermals.displayedPermanentWear(30.0, previousBlister);
        double wearAfter = EraTyreThermals.displayedPermanentWear(30.0, blister);
        assertTrue(wearAfter > wearBefore);
        assertTrue(wearAfter - wearBefore < 1.0);
    }

    @Test
    void softerSlickHasEarlierTreadGripAndLessHotHeadroom() {
        var c2 = EraSlickCompound.forIndex(1);
        var c4 = EraSlickCompound.forIndex(3);
        assertTrue(c4.treadGrip(90) > c2.treadGrip(90));
        assertEquals(1.0, c2.treadGrip(c2.peak()));
        assertEquals(1.0, c4.treadGrip(c4.peak()));
        assertTrue(c4.treadGrip(125) > 0.96);
        assertTrue(c2.treadGrip(140) > c4.treadGrip(140));
        assertEquals(1.0, EraSlickCompound.carcassGrip(100));
        assertEquals(1.0, EraSlickCompound.carcassGrip(115));
        assertTrue(EraSlickCompound.carcassGrip(135) < 1.0);
    }

    @Test
    void sustainedHotScrubBlistersSofterSlicksWithoutPenalizingABriefWarmPeak() {
        var c2 = EraSlickCompound.forIndex(1);
        var c4 = EraSlickCompound.forIndex(3);
        assertEquals(0.0, EraTyreThermals.blisterAtThreshold(0, 125, 110, c4.blisterOnset(), 0.8, 1));
        double brief = EraTyreThermals.blisterAtThreshold(0, 135, 110, c4.blisterOnset(), 0.8, 0.05);
        double sustained = EraTyreThermals.blisterAtThreshold(0, 135, 110, c4.blisterOnset(), 0.8, 10);
        assertTrue(brief < 0.005);
        assertTrue(sustained > 0.1);
        assertEquals(sustained, EraTyreThermals.blisterAtThreshold(sustained, 105, 110, c4.blisterOnset(), 0.0, 20));
        assertTrue(EraTyreThermals.blisterAtThreshold(0, 135, 110, c2.blisterOnset(), 0.8, 10) < sustained);
        assertTrue(c2.treadWearMultiplier(135) < c4.treadWearMultiplier(135));
    }

    @Test
    void slickRollingPartitionWarmsTheTreadWithoutCreatingExtraEnergy() {
        double rollingHeat = 5_000.0;
        var c2 = rollingOnlyStep(EraSlickCompound.forIndex(1), rollingHeat);
        var c4 = rollingOnlyStep(EraSlickCompound.forIndex(3), rollingHeat);
        assertTrue(c4.surfaceTemperatureC() > c2.surfaceTemperatureC());
        assertTrue(c4.carcassTemperatureC() < c2.carcassTemperatureC());
        for (var state : new VehiclePhysics.TyreThermalState[] {c2, c4}) {
            double energy = 3_000 * (state.surfaceTemperatureC() - 70) + 15_200 * (state.carcassTemperatureC() - 70);
            assertEquals(rollingHeat, energy, 1e-8);
        }
    }

    private static VehiclePhysics.TyreThermalState rollingOnlyStep(EraSlickCompound compound, double rollingHeat) {
        double treadHeat = rollingHeat * compound.rollingTreadShare();
        return EraTyreThermals.step(70, 70, 0, treadHeat, rollingHeat - treadHeat, 0, 0, 0, 30, 0, 0, 1, true, true);
    }

    @Test
    void frontSteeringHeatFadesOutInHeavyScrub() {
        assertEquals(1_500, EraTyreThermals.frontSteeringHeatWork(10_000, Math.toRadians(7), 105, 102.5), 1e-8);
        assertEquals(7_000, EraTyreThermals.frontSteeringHeatWork(10_000, Math.toRadians(7), 90, 102.5), 1e-8);
        assertEquals(750, EraTyreThermals.frontSteeringHeatWork(10_000, Math.toRadians(-13), 105, 102.5), 1e-8);
        assertEquals(0, EraTyreThermals.frontSteeringHeatWork(10_000, Math.toRadians(20), 90, 102.5));
    }

    @Test
    void coldSteeringSweepHeatsTreadFromModerateOpposingContactWork() {
        double workingMin = EraSlickCompound.forIndex(3).workingMin();
        double rate = Math.toRadians(20);
        double fraction = EraTyreThermals.steeringSweepHeatFraction(rate, 70, workingMin);
        assertTrue(fraction > 0.0);
        assertEquals(fraction, EraTyreThermals.steeringSweepHeatFraction(-rate, 70, workingMin));
        assertEquals(0.0, EraTyreThermals.steeringSweepHeatFraction(0, 70, workingMin));
        assertEquals(0.0, EraTyreThermals.steeringSweepHeatFraction(rate, workingMin, workingMin));
        double slip = Math.toRadians(5);
        double work = EraTyreThermals.steeringSweepWork(-4_000, 2, 2_000, slip, 0, fraction);
        assertTrue(work > 0 && work + 1.7 * 2_000 <= 8_000);
        assertEquals(0.0, EraTyreThermals.steeringSweepWork(-4_000, 2, 2_000, slip, 1, fraction));
        assertEquals(0.0, EraTyreThermals.steeringSweepWork(-4_000, 2, 2_000, Math.toRadians(18), 0, fraction));
        assertEquals(0.0, EraTyreThermals.steeringSweepWork(4_000, 2, 0, slip, 0, fraction));
        assertEquals(0.0, EraTyreThermals.treadScrubHeat(work, 0, 20));
    }

    @Test
    void conductionConservesEnergyAcrossBothThermalMasses() {
        var state = EraTyreThermals.step(105, 75, 0, 0, 0, 0, 0, 0, 30, 0, 0, 1, true, true);
        double lostTreadEnergy = (105 - state.surfaceTemperatureC()) * 3_000;
        double gainedCarcassEnergy = (state.carcassTemperatureC() - 75) * 15_200;
        assertEquals(lostTreadEnergy, gainedCarcassEnergy, 1e-8);
    }

    @Test
    void lockedPatchDoesNotHeatTheWholeTreadAndRotatingWheelStillCan() {
        assertEquals(0, EraTyreThermals.treadScrubHeat(150_000, 0, 50));
        assertEquals(4_800, EraTyreThermals.treadScrubHeat(150_000, 5, 50), 1e-8);
        assertEquals(9_600, EraTyreThermals.treadScrubHeat(30_000, 20, 0), 1e-8);
    }

    @Test
    void cyclicFlexHeatRequiresRotationAndIncreasesWithSpeedAndLoad() {
        double slow = EraTyreThermals.deformationHeat(1_000, 3_000, 3_000, 20, 0.04, 0);
        assertTrue(slow > 0.0);
        assertEquals(0, EraTyreThermals.deformationHeat(1_000, 3_000, 3_000, 0, 0.04, 0));
        assertEquals(4 * slow, EraTyreThermals.deformationHeat(1_000, 3_000, 3_000, 80, 0.04, 0), 1e-8);
        assertEquals(2 * slow, EraTyreThermals.deformationHeat(2_000, 6_000, 6_000, 20, 0.04, 0), 1e-8);
        assertEquals(660.0, EraTyreThermals.deformationHeat(0, 9_000, 3_000, 20, 0.04, 0), 1e-8);
    }

    @Test
    void carcassRecoversFromOverheatUnderTheSameLoadThatWarmsColdTyres() {
        var coolStart = runSteadyTyre(90);
        var hotStart = runSteadyTyre(135);
        assertTrue(coolStart.carcassTemperatureC() >= 100);
        assertTrue(hotStart.carcassTemperatureC() <= 113);
        assertTrue(hotStart.carcassTemperatureC() - coolStart.carcassTemperatureC() < 6);
    }

    private static VehiclePhysics.TyreThermalState runSteadyTyre(double temperature) {
        var state = new VehiclePhysics.TyreThermalState(temperature, temperature, 0);
        for (int tick = 0; tick < 20 * 450; tick++) {
            state = EraTyreThermals.step(state.surfaceTemperatureC(), state.carcassTemperatureC(),
                state.slipExposure(), 3_300, 5_850, 55, 1, 1, 33, 0, 0, 0.05, true, false);
        }
        return state;
    }

    @Test
    void frictionWorkUsesOpposingForceAndActualSlipSpeed() {
        assertEquals(0.0, EraTyreThermals.lateralFrictionWork(4_000, 2, 0.9, 0.0));
        assertEquals(12_800, EraTyreThermals.lateralFrictionWork(-4_000, 4, 1.15, 0.0), 1e-8);
        assertEquals(5_100, EraTyreThermals.brakeHeat(2_000, 30), 1e-8);
        assertEquals(0.0, EraTyreThermals.brakeHeat(2_000, 0));
    }

    @Test
    void loadedCorneringAndDevelopedSidewaysSlidingHaveDifferentHeatShares() {
        double controlled = EraTyreThermals.chassisSlideSeverity(Math.toRadians(7.4), Math.toRadians(7.2), 70);
        double sliding = EraTyreThermals.chassisSlideSeverity(Math.toRadians(30.5), Math.toRadians(30.5), 39);
        assertEquals(0.0, controlled);
        assertEquals(1.0, sliding);
        double corneringWork = EraTyreThermals.lateralFrictionWork(-6_000, 10, 0.93, controlled);
        assertTrue(corneringWork > 13_000 && corneringWork < 15_000);
        // Even on the far side of the grip peak, a fully sideways chassis still scrubs.
        assertEquals(48_000, EraTyreThermals.lateralFrictionWork(-6_000, 10, 0.8, sliding), 1e-8);
    }

    @Test
    void mixedTripsSeparateBrakeLoadFromSlidingHeat() {
        var smooth = runTrip(1_400, 3_800);
        var lateBraking = runTrip(1_400, 9_000);
        var sliding = runTrip(7_000, 1_800);
        var brakingAndSliding = runTrip(7_000, 9_000);
        assertTrue(lateBraking.state().carcassTemperatureC() > smooth.state().carcassTemperatureC() + 5.0);
        assertTrue(sliding.peakTread() > lateBraking.peakTread() + 6.0);
        assertTrue(sliding.state().carcassTemperatureC() < lateBraking.state().carcassTemperatureC());
        assertTrue(brakingAndSliding.peakTread() > sliding.peakTread());
        assertTrue(brakingAndSliding.state().carcassTemperatureC() > lateBraking.state().carcassTemperatureC());
    }

    private static TripResult runTrip(double loadedTreadWatts, double loadedCarcassWatts) {
        var phases = new TripPhase[] {
            new TripPhase(14, 48, 700, 1_900),    // Acceleration and loaded rolling
            new TripPhase(8, 65, 80, 650),       // Fast straight
            new TripPhase(8, 34, loadedTreadWatts, loadedCarcassWatts),
            new TripPhase(5, 48, 100, 450)       // Recovery after the corner
        };
        var state = new VehiclePhysics.TyreThermalState(75, 75, 0);
        double peakTread = state.surfaceTemperatureC();
        for (int lap = 0; lap < 3; lap++) {
            for (var phase : phases) {
                for (int tick = 0; tick < phase.seconds() * 20; tick++) {
                    state = EraTyreThermals.step(state.surfaceTemperatureC(), state.carcassTemperatureC(),
                        state.slipExposure(), phase.treadWatts(), phase.carcassWatts(), phase.speed(),
                        1.0, 1.0, 33, 0, 0, 0.05, true, true);
                    peakTread = Math.max(peakTread, state.surfaceTemperatureC());
                }
            }
        }
        return new TripResult(state, peakTread);
    }

    private record TripPhase(int seconds, double speed, double treadWatts, double carcassWatts) {}
    private record TripResult(VehiclePhysics.TyreThermalState state, double peakTread) {}

    @Test
    void coldScrubGrainsAndHotScrubBlisters() {
        double grain = EraTyreThermals.grain(0.1, 100, 55, 90, 0.8, 1.0);
        double blister = EraTyreThermals.blister(0.1, 130, 70, 110, 0.8, 1.0);
        assertTrue(grain > 0.2);
        assertTrue(blister > 0.1);
        assertEquals(blister, EraTyreThermals.blister(blister, 95, 95, 110, 0.0, 1.0));
        assertTrue(EraTyreThermals.wearMultiplier(130, 70, grain, blister) > 1.5);
    }

    @Test
    void pickupStaysSubtleDuringCleanStint() {
        double pickup = 0.0;
        for (int tick = 0; tick < 20 * 120; tick++) {
            pickup = EraTyreThermals.contamination(pickup, 60, 60, true, 0, 0, 0, 0, 0.05);
        }
        assertEquals(1.0 / 300.0, pickup, 0.00001);
        assertEquals(0.975, EraTyreThermals.grip(1, 1, 0, 0, 1), 1e-9);
    }

    @Test
    void aCleanStraightShedsMostPickupAtBothRoadAndRaceSpeed() {
        for (double speed : new double[] {20.0, 85.0}) {
            double pickup = 0.8;
            double distance = 0.0;
            while (distance < 500.0) {
                pickup = EraTyreThermals.contamination(pickup, speed, speed, true, 0, 0, 0, 0, 0.05);
                distance += speed * 0.05;
            }
            assertTrue(pickup > 0.05 && pickup < 0.08);
            while (distance < 1_000.0) {
                pickup = EraTyreThermals.contamination(pickup, speed, speed, true, 0, 0, 0, 0, 0.05);
                distance += speed * 0.05;
            }
            assertTrue(pickup < 0.015);
        }
    }

    @Test
    void rollingAndScrubShedPickupOnTrack() {
        double dirty = EraTyreThermals.contamination(0.4, 30, 30, false, 0, 0, 1, 0, 1);
        double slow = EraTyreThermals.contamination(dirty, 15, 15, true, 0, 0, 0, 0, 1);
        double fast = EraTyreThermals.contamination(dirty, 60, 60, true, 0, 0, 0, 0, 1);
        double sliding = EraTyreThermals.contamination(dirty, 60, 0, true, 0, 0, 0.8, 0, 1);
        double scrubWhileRolling = EraTyreThermals.contamination(dirty, 60, 60, true, 0, 0, 0.8, 0, 1);
        assertTrue(dirty > 0.4);
        assertTrue(slow < dirty);
        assertTrue(fast < slow);
        assertTrue(sliding < dirty);
        assertTrue(scrubWhileRolling < fast);
        assertEquals(dirty, EraTyreThermals.contamination(dirty, 0, 0, true, 0, 0, 0, 0, 1));
        assertEquals(0, EraTyreThermals.contamination(dirty, 0, 0, true, 0, 0, 0.8, 0.8, 0.5));
    }

}
