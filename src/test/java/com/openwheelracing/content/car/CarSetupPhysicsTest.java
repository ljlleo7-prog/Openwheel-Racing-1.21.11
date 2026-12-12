package com.openwheelracing.content.car;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CarSetupPhysicsTest {
    @Test
    void moreWingAddsDownforceAndDrag() {
        assertTrue(CarSetupPhysics.downforceCoefficient(7, 15) > CarSetupPhysics.downforceCoefficient(3, 9));
        assertTrue(CarSetupPhysics.dragCoefficient(7, 15) > CarSetupPhysics.dragCoefficient(3, 9));
    }

    @Test
    void frontWingHasMoreBalanceAuthorityAndRearWingHasMoreDragAuthority() {
        double neutralBalance = CarSetupPhysics.frontAeroBalanceAdjustment(5, 12);
        double frontBalanceChange = Math.abs(CarSetupPhysics.frontAeroBalanceAdjustment(7, 12) - neutralBalance);
        double rearBalanceChange = Math.abs(CarSetupPhysics.frontAeroBalanceAdjustment(5, 15) - neutralBalance);
        double neutralDrag = CarSetupPhysics.dragCoefficient(5, 12);
        double frontDragChange = CarSetupPhysics.dragCoefficient(7, 12) - neutralDrag;
        double rearDragChange = CarSetupPhysics.dragCoefficient(5, 15) - neutralDrag;

        assertTrue(frontBalanceChange > rearBalanceChange);
        assertTrue(rearDragChange > frontDragChange);
    }

    @Test
    void antiRollAndBrakeBiasMapToPhysicalShares() {
        assertTrue(CarSetupPhysics.frontRollStiffnessShare(9) > CarSetupPhysics.frontRollStiffnessShare(1));
        assertEquals(0.52, CarSetupPhysics.brakeFrontBias(52), 1.0e-9);
        assertEquals(0.63, CarSetupPhysics.brakeFrontBias(63), 1.0e-9);
    }

    @Test
    void neutralWingsPreserveBaselineParityAndHighWingPaysInducedDrag() {
        assertEquals(1.0, CarSetupPhysics.downforceCoefficient(5, 12), 1.0e-9);
        assertEquals(1.0, CarSetupPhysics.dragCoefficient(5, 12), 1.0e-9);
        double lowToMidDrag = CarSetupPhysics.dragCoefficient(5, 12) - CarSetupPhysics.dragCoefficient(3, 9);
        double midToHighDrag = CarSetupPhysics.dragCoefficient(7, 15) - CarSetupPhysics.dragCoefficient(5, 12);
        assertTrue(midToHighDrag > lowToMidDrag, "Induced drag must steepen at high wing angles");
    }

    @Test
    void noSingleSetupCombinationDominatesAllCircuitTypes() {
        record Candidate(int gearing, int fw, int rw) {}
        Candidate bestMonza = null, bestMonaco = null, bestSilverstone = null;
        double bestMonzaScore = -1e9, bestMonacoScore = -1e9, bestSilverstoneScore = -1e9;

        for (int g = 0; g <= 2; g++) {
            for (int fw = 3; fw <= 7; fw++) {
                for (int rw = 9; rw <= 15; rw++) {
                    double cl = CarSetupPhysics.downforceCoefficient(fw, rw);
                    double cd = CarSetupPhysics.dragCoefficient(fw, rw);
                    double vmax = CarSetupPhysics.topSpeedCoefficient(g);
                    double accel = CarSetupPhysics.gearRatioCoefficient(g);
                    double balPenalty = Math.abs(CarSetupPhysics.frontAeroBalanceAdjustment(fw, rw)) * 2.5;

                    double monza = 2.2 * vmax - 1.8 * cd + 0.5 * cl + 0.4 * accel - balPenalty;
                    double monaco = 1.9 * cl + 1.8 * accel - 0.35 * cd + 0.2 * vmax - balPenalty;
                    double silverstone = 1.3 * cl - 1.15 * cd + 0.9 * vmax + 0.9 * accel - balPenalty * 1.4;

                    Candidate c = new Candidate(g, fw, rw);
                    if (monza > bestMonzaScore) { bestMonzaScore = monza; bestMonza = c; }
                    if (monaco > bestMonacoScore) { bestMonacoScore = monaco; bestMonaco = c; }
                    if (silverstone > bestSilverstoneScore) { bestSilverstoneScore = silverstone; bestSilverstone = c; }
                }
            }
        }

        assertTrue(bestMonza.gearing() > bestMonaco.gearing(), "High-speed track must favor longer gearing than tight track");
        assertTrue(bestMonaco.rw() > bestMonza.rw(), "Tight track must favor more wing than high-speed track");
        assertTrue(!bestMonza.equals(bestMonaco) && !bestMonza.equals(bestSilverstone),
            "No single setup combination may dominate all circuit types");
    }
}
