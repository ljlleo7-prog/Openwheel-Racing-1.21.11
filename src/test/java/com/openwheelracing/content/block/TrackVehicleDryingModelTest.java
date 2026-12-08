package com.openwheelracing.content.block;

import com.openwheelracing.content.car.TyreType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrackVehicleDryingModelTest {
    @Test
    void eraScrubDriesFarMoreAggressivelyThanRollingEvenOnColdTyres() {
        double rolling = TrackVehicleDryingModel.eraDryingChance(2, TyreType.SLICK, 70, 50, 0, 50, 0);
        double hotRolling = TrackVehicleDryingModel.eraDryingChance(2, TyreType.SLICK, 115, 50, 0, 50, 0);
        double sideslip = TrackVehicleDryingModel.eraDryingChance(2, TyreType.SLICK, 70, 50, 20, 50, 60_000);
        double wetBurnout = TrackVehicleDryingModel.eraDryingChance(3, TyreType.SLICK, 70, 0, 0, 20, 50_000);
        double lockup = TrackVehicleDryingModel.eraDryingChance(2, TyreType.SLICK, 70, 50, 0, 0, 50_000);
        assertTrue(hotRolling > rolling);
        assertTrue(sideslip > 0.9 && sideslip > rolling * 5);
        assertTrue(wetBurnout > 0.85);
        assertTrue(lockup > 0.95);
        assertEquals(0.0, TrackVehicleDryingModel.eraDryingChance(2, TyreType.SLICK, 120, 0, 0, 0, 0));
        assertEquals(0.0, TrackVehicleDryingModel.eraDryingChance(0, TyreType.SLICK, 120, 50, 20, 0, 60_000));
    }
    @Test
    void coldTyresStillHaveAVisibleDryingChance() {
        double chance = TrackVehicleDryingModel.dryingChance(1, TyreType.SLICK, 25.0, 80.0, 0.0);
        assertTrue(chance >= 0.10, "cold passing chance=" + chance);
    }

    @Test
    void heatSpeedAndScrubIncreaseDryingContinuously() {
        double coldSlow = TrackVehicleDryingModel.dryingChance(2, TyreType.INTERMEDIATE, 30.0, 40.0, 0.0);
        double hotFast = TrackVehicleDryingModel.dryingChance(2, TyreType.INTERMEDIATE, 100.0, 250.0, 0.0);
        double hotFastScrubbing = TrackVehicleDryingModel.dryingChance(2, TyreType.INTERMEDIATE, 100.0, 250.0, 0.7);
        assertTrue(hotFast > coldSlow);
        assertTrue(hotFastScrubbing > hotFast);
    }

    @Test
    void deeperWaterIsHarderToRemoveOneStage() {
        double damp = TrackVehicleDryingModel.dryingChance(1, TyreType.WET, 70.0, 150.0, 0.2);
        double soaking = TrackVehicleDryingModel.dryingChance(3, TyreType.WET, 70.0, 150.0, 0.2);
        assertTrue(damp > soaking);
    }

    @Test
    void chanceRemainsBoundedUnderExtremeInputs() {
        double chance = TrackVehicleDryingModel.dryingChance(1, TyreType.WET, 200.0, 500.0, 5.0);
        assertTrue(chance <= 0.95);
    }

    @Test
    void tyresAtBoilingTemperatureAreNearlyCertainToDryContact() {
        double chance = TrackVehicleDryingModel.dryingChance(2, TyreType.SLICK, 105.0, 120.0, 0.0);
        assertTrue(chance >= 0.94, "hot contact chance=" + chance);
    }

    @Test
    void dynamicStationaryTyreCannotDryTrackFromTemperatureAlone() {
        double chance = TrackVehicleDryingModel.dynamicDryingChance(
            1, TyreType.SLICK, 200.0, 0.0, 0.0);

        assertTrue(chance == 0.0, "stationary chance=" + chance);
    }

    @Test
    void dynamicDryingScalesWithDistanceAndWheelspin() {
        double slowRolling = TrackVehicleDryingModel.dynamicDryingChance(
            2, TyreType.INTERMEDIATE, 80.0, 10.0, 0.0);
        double fastRolling = TrackVehicleDryingModel.dynamicDryingChance(
            2, TyreType.INTERMEDIATE, 80.0, 40.0, 0.0);
        double fastSpinning = TrackVehicleDryingModel.dynamicDryingChance(
            2, TyreType.INTERMEDIATE, 80.0, 40.0, 25.0);

        assertTrue(fastRolling > slowRolling * 3.5);
        assertTrue(fastSpinning > fastRolling * 3.0);
    }
    @Test
    void movingLockedTyreDisplacesWaterEvenWithoutHeat() {
        double fullLock = TrackVehicleDryingModel.lockupDryingChance(2, 8.0, 0.0);
        double partialLock = TrackVehicleDryingModel.lockupDryingChance(2, 8.0, 2.0);
        assertTrue(fullLock >= 0.90);
        assertTrue(partialLock > 0.0 && partialLock < fullLock);
        assertEquals(fullLock, TrackVehicleDryingModel.lockupDryingChance(2, -8.0, 0.0), 1.0E-12);
        assertTrue(TrackVehicleDryingModel.lockupDryingChance(3, 8.0, 0.0) < fullLock);
    }

    @Test
    void dryPatchesAndTyresThatAreStationaryRollingOrSpinningGetNoLockupBonus() {
        assertEquals(0.0, TrackVehicleDryingModel.lockupDryingChance(0, 8.0, 0.0));
        assertEquals(0.0, TrackVehicleDryingModel.lockupDryingChance(2, 0.0, 0.0));
        assertEquals(0.0, TrackVehicleDryingModel.lockupDryingChance(2, 8.0, 8.0));
        assertEquals(0.0, TrackVehicleDryingModel.lockupDryingChance(2, 8.0, 16.0));
    }
}
