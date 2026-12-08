package com.openwheelracing.content.race.timing;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveRaceClassificationEngineTest {
    private static final double ROUTE_LENGTH = 100.0;
    private static final RaceParticipantKey ALPHA = key("00000000-0000-0000-0000-000000000001", RaceParticipantKind.PLAYER);
    private static final RaceParticipantKey BRAVO = key("00000000-0000-0000-0000-000000000002", RaceParticipantKind.AI);

    @Test
    void restartAfterGridRelocationPreservesLapsAndAcceptsForwardProgress() {
        var engine = new LiveRaceClassificationEngine();
        engine.restore(ROUTE_LENGTH, List.of(
            new LiveRaceClassificationEngine.RestoredProgress(ALPHA, "Alpha", 3, 60, 1)));
        engine.resumeAt(List.of(observation(ALPHA, "Alpha", 95, 2000, 100000, RaceProgressConfidence.CONFIRMED)));
        var released = engine.advance(ROUTE_LENGTH, 2001, 100050, List.of(
            observation(ALPHA, "Alpha", 96, 2001, 100050, RaceProgressConfidence.CONFIRMED))).rows().getFirst();
        assertEquals(3, released.completedLaps());
        assertEquals(96, released.routeDistanceMeters());
        assertEquals(RaceProgressConfidence.CONFIRMED, released.confidence());
        var crossing = engine.advance(ROUTE_LENGTH, 2002, 100100, List.of(
            observation(ALPHA, "Alpha", 1, 2002, 100100, RaceProgressConfidence.CONFIRMED))).rows().getFirst();
        assertEquals(3, crossing.completedLaps());
        assertEquals(301, crossing.absoluteProgressMeters());
    }

    @Test
    void directorAwardImmediatelyChangesRankAndPreservesRoutePosition() {
        var engine = new LiveRaceClassificationEngine();
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(
            observation(ALPHA, "Alpha", 20, 1, 50, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 60, 1, 50, RaceProgressConfidence.CONFIRMED)));
        assertTrue(engine.adjustCompletedLaps(ALPHA, 1));
        var row = engine.currentSnapshot(1).rows().getFirst();
        assertEquals(ALPHA, row.participant());
        assertEquals(1, row.completedLaps());
        assertEquals(20, row.routeDistanceMeters());
        assertEquals(120, row.absoluteProgressMeters());
        assertEquals(1, engine.manualLapAdjustment(ALPHA));
    }

    @Test
    void directorDeductionSurvivesReconciliationAndNextNaturalLap() {
        var engine = new LiveRaceClassificationEngine();
        engine.restore(ROUTE_LENGTH, List.of(new LiveRaceClassificationEngine.RestoredProgress(ALPHA, "Alpha", 3, 90, 1)));
        assertTrue(engine.adjustCompletedLaps(ALPHA, -1));
        org.junit.jupiter.api.Assertions.assertFalse(engine.reconcileCompletedLaps(ALPHA, 3));
        assertEquals(2, engine.currentSnapshot(1).rows().getFirst().completedLaps());
        var next = engine.advance(ROUTE_LENGTH, 2, 100, List.of(observation(ALPHA, "Alpha", 3, 2, 100, RaceProgressConfidence.CONFIRMED)));
        assertEquals(3, next.rows().getFirst().completedLaps());
        org.junit.jupiter.api.Assertions.assertFalse(engine.reconcileCompletedLaps(ALPHA, 4));
        assertEquals(3, engine.currentSnapshot(2).rows().getFirst().completedLaps());
    }

    @Test
    void directorAwardSurvivesRestoreAndRecordReconciliation() {
        var engine = new LiveRaceClassificationEngine();
        engine.restore(ROUTE_LENGTH, List.of(new LiveRaceClassificationEngine.RestoredProgress(ALPHA, "Alpha", 4, 50, 1, false, 1)));
        org.junit.jupiter.api.Assertions.assertFalse(engine.reconcileCompletedLaps(ALPHA, 3));
        assertEquals(4, engine.currentSnapshot(1).rows().getFirst().completedLaps());
        assertTrue(engine.reconcileCompletedLaps(ALPHA, 4));
        assertEquals(5, engine.currentSnapshot(1).rows().getFirst().completedLaps());
    }

    @Test
    void directorCannotDeductBelowZeroOrApplyArbitraryDelta() {
        var engine = new LiveRaceClassificationEngine();
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(observation(ALPHA, "Alpha", 20, 1, 50, RaceProgressConfidence.CONFIRMED)));
        org.junit.jupiter.api.Assertions.assertFalse(engine.adjustCompletedLaps(ALPHA, -1));
        org.junit.jupiter.api.Assertions.assertFalse(engine.adjustCompletedLaps(ALPHA, 2));
        org.junit.jupiter.api.Assertions.assertFalse(engine.adjustCompletedLaps(BRAVO, 1));
        assertEquals(0, engine.currentSnapshot(1).rows().getFirst().completedLaps());
        assertEquals(0, engine.manualLapAdjustment(ALPHA));
    }

    @Test
    void ordersInitialParticipantsByRouteDistance() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();

        LiveRaceTimingSnapshot snapshot = engine.advance(ROUTE_LENGTH, 1, 50, List.of(
            observation(ALPHA, "Alpha", 20, 1, 50, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 60, 1, 50, RaceProgressConfidence.CONFIRMED)
        ));

        assertEquals(BRAVO, snapshot.rows().get(0).participant());
        assertEquals(ALPHA, snapshot.rows().get(1).participant());
        assertEquals(0, snapshot.rows().get(0).completedLaps());
    }

    @Test
    void forwardSeamCrossingIncrementsOneLap() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(observation(ALPHA, "Alpha", 90, 1, 50, RaceProgressConfidence.CONFIRMED)));

        LiveRaceTimingSnapshot snapshot = engine.advance(ROUTE_LENGTH, 2, 100, List.of(
            observation(ALPHA, "Alpha", 3, 2, 100, RaceProgressConfidence.CONFIRMED)
        ));

        assertEquals(1, snapshot.rows().getFirst().completedLaps());
        assertEquals(103.0, snapshot.rows().getFirst().absoluteProgressMeters(), 1.0E-6);
    }

    @Test
    void gridDepartureCrossingCompletesZeroLapsThenFullCircuitCompletesOne() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.setGridStart(true);
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(observation(ALPHA, "Alpha", 90, 1, 50, RaceProgressConfidence.CONFIRMED)));
        var departure = engine.advance(ROUTE_LENGTH, 2, 100, List.of(observation(ALPHA, "Alpha", 3, 2, 100, RaceProgressConfidence.CONFIRMED)));
        assertEquals(0, departure.rows().getFirst().completedLaps());
        assertEquals(3.0, departure.rows().getFirst().absoluteProgressMeters(), 1.0E-6);
        engine.advance(ROUTE_LENGTH, 3, 150, List.of(observation(ALPHA, "Alpha", 50, 3, 150, RaceProgressConfidence.CONFIRMED)));
        engine.advance(ROUTE_LENGTH, 4, 200, List.of(observation(ALPHA, "Alpha", 90, 4, 200, RaceProgressConfidence.CONFIRMED)));
        var lap = engine.advance(ROUTE_LENGTH, 5, 250, List.of(observation(ALPHA, "Alpha", 3, 5, 250, RaceProgressConfidence.CONFIRMED)));
        assertEquals(1, lap.rows().getFirst().completedLaps());
    }

    @Test
    void gridCarsOnOppositeSidesOfLineKeepCorrectOrder() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.setGridStart(true);
        var snapshot = engine.advance(ROUTE_LENGTH, 1, 50, List.of(
            observation(ALPHA, "Alpha", 2, 1, 50, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 98, 1, 50, RaceProgressConfidence.CONFIRMED)));
        assertEquals(ALPHA, snapshot.rows().getFirst().participant());
        assertEquals(-2.0, snapshot.rows().getLast().absoluteProgressMeters(), 1.0E-6);
    }

    @Test
    void recoveryBeforeFirstGridCrossingDoesNotAwardALap() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.setGridStart(true);
        engine.restore(ROUTE_LENGTH, List.of(new LiveRaceClassificationEngine.RestoredProgress(ALPHA, "Alpha", 0, 98, 1, true)));
        var snapshot = engine.advance(ROUTE_LENGTH, 20, 1_000, List.of(
            observation(ALPHA, "Alpha", 3, 20, 1_000, RaceProgressConfidence.CONFIRMED)));
        assertEquals(0, snapshot.rows().getFirst().completedLaps());
        assertEquals(3.0, snapshot.rows().getFirst().absoluteProgressMeters(), 1.0E-6);
    }

    @Test
    void recordedTelemetryLapsCanRecoverMissedLiveLapsButNeverLowerTheCounter() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(observation(ALPHA, "Alpha", 40, 1, 50, RaceProgressConfidence.CONFIRMED)));

        assertTrue(engine.reconcileCompletedLaps(ALPHA, 2));
        assertEquals(2, engine.currentSnapshot(2).rows().getFirst().completedLaps());
        assertEquals(200.0, engine.currentSnapshot(2).rows().getFirst().absoluteProgressMeters(), 1.0E-6);
        assertTrue(!engine.reconcileCompletedLaps(ALPHA, 1));
        assertEquals(2, engine.currentSnapshot(2).rows().getFirst().completedLaps());
    }

    @Test
    void ambiguousObservationHoldsConfirmedProgressAndOrder() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(
            observation(ALPHA, "Alpha", 60, 1, 50, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 55, 1, 50, RaceProgressConfidence.CONFIRMED)
        ));

        LiveRaceTimingSnapshot snapshot = engine.advance(ROUTE_LENGTH, 2, 100, List.of(
            observation(ALPHA, "Alpha", 60, 2, 100, RaceProgressConfidence.AMBIGUOUS),
            observation(BRAVO, "Bravo", 58, 2, 100, RaceProgressConfidence.CONFIRMED)
        ));

        assertEquals(ALPHA, snapshot.rows().get(0).participant());
        assertEquals(RaceProgressConfidence.AMBIGUOUS, snapshot.rows().get(0).confidence());
    }

    @Test
    void closeSwapRequiresFourConsistentTicks() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine(4.0, 1.5, 4);
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(
            observation(ALPHA, "Alpha", 50, 1, 50, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 49, 1, 50, RaceProgressConfidence.CONFIRMED)
        ));

        for (int tick = 2; tick <= 4; tick++) {
            LiveRaceTimingSnapshot snapshot = engine.advance(ROUTE_LENGTH, tick, tick * 50L, List.of(
                observation(ALPHA, "Alpha", 50 + tick, tick, tick * 50L, RaceProgressConfidence.CONFIRMED),
                observation(BRAVO, "Bravo", 50.5 + tick, tick, tick * 50L, RaceProgressConfidence.CONFIRMED)
            ));
            assertEquals(ALPHA, snapshot.rows().getFirst().participant());
        }

        LiveRaceTimingSnapshot confirmed = engine.advance(ROUTE_LENGTH, 5, 250, List.of(
            observation(ALPHA, "Alpha", 55, 5, 250, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 55.5, 5, 250, RaceProgressConfidence.CONFIRMED)
        ));
        assertEquals(BRAVO, confirmed.rows().getFirst().participant());
        assertEquals(2, confirmed.recentPositionChanges().size());
    }

    @Test
    void implausibleForwardJumpHoldsConfirmedProgress() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.advance(200.0, 1, 50, List.of(observation(ALPHA, "Alpha", 20, 1, 50, RaceProgressConfidence.CONFIRMED)));

        LiveRaceTimingSnapshot snapshot = engine.advance(200.0, 2, 100, List.of(
            observation(ALPHA, "Alpha", 150, 2, 100, RaceProgressConfidence.CONFIRMED)
        ));

        assertEquals(20.0, snapshot.rows().getFirst().routeDistanceMeters(), 1.0E-6);
        assertEquals(RaceProgressConfidence.DEGRADED, snapshot.rows().getFirst().confidence());
    }

    @Test
    void missingParticipantRebindsWithinGraceWindow() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(observation(ALPHA, "Alpha", 40, 1, 50, RaceProgressConfidence.CONFIRMED)));

        LiveRaceTimingSnapshot missing = engine.advance(ROUTE_LENGTH, 2, 100, List.of());
        assertEquals(1, missing.rows().size());
        assertEquals(RaceProgressConfidence.STALE, missing.rows().getFirst().confidence());

        LiveRaceTimingSnapshot rebound = engine.advance(ROUTE_LENGTH, 100, 5_000, List.of(
            observation(ALPHA, "Alpha", 45, 100, 5_000, RaceProgressConfidence.CONFIRMED)
        ));
        assertEquals(45.0, rebound.rows().getFirst().routeDistanceMeters(), 1.0E-6);
        assertEquals(0, rebound.rows().getFirst().completedLaps());
    }

    @Test
    void permanentlyMissingParticipantRetiresAfterFiveMinutes() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(
            observation(ALPHA, "Alpha", 60, 1, 50, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 40, 1, 50, RaceProgressConfidence.CONFIRMED)
        ));

        engine.advance(ROUTE_LENGTH, 2, 100, List.of(
            observation(ALPHA, "Alpha", 61, 2, 100, RaceProgressConfidence.CONFIRMED)
        ));
        LiveRaceTimingSnapshot beforeDeadline = engine.advance(ROUTE_LENGTH, 6_002, 300_100, List.of(
            observation(ALPHA, "Alpha", 65, 6_002, 300_100, RaceProgressConfidence.CONFIRMED)
        ));
        assertEquals(2, beforeDeadline.rows().size());

        LiveRaceTimingSnapshot retired = engine.advance(ROUTE_LENGTH, 6_003, 300_150, List.of(
            observation(ALPHA, "Alpha", 66, 6_003, 300_150, RaceProgressConfidence.CONFIRMED)
        ));
        assertEquals(List.of(ALPHA), retired.rows().stream().map(RaceTimingRow::participant).toList());
        assertTrue(retired.recentPositionChanges().isEmpty());
    }

    @Test
    void staleParticipantCanRecoverAcrossStartFinishSeam() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(observation(ALPHA, "Alpha", 98, 1, 50, RaceProgressConfidence.CONFIRMED)));
        engine.advance(ROUTE_LENGTH, 2, 100, List.of());

        LiveRaceTimingSnapshot rebound = engine.advance(ROUTE_LENGTH, 120, 6_000, List.of(
            observation(ALPHA, "Alpha", 2, 120, 6_000, RaceProgressConfidence.CONFIRMED)
        ));

        assertEquals(1, rebound.rows().getFirst().completedLaps());
        assertEquals(102.0, rebound.rows().getFirst().absoluteProgressMeters(), 1.0E-6);
    }

    @Test
    void trackedCarCanRecoverProgressAfterExtendedUntrackedInterval() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.advance(1_000.0, 1, 50, List.of(
            observation(ALPHA, "Alpha", 900, 1, 50, RaceProgressConfidence.CONFIRMED)));

        for (int tick = 2; tick < 50; tick++) {
            engine.advance(1_000.0, tick, tick * 50L, List.of(
                observation(ALPHA, "Alpha", 900, tick, tick * 50L, RaceProgressConfidence.UNTRACKED)));
        }

        LiveRaceTimingSnapshot recovered = engine.advance(1_000.0, 50, 2_500, List.of(
            observation(ALPHA, "Alpha", 120, 50, 2_500, RaceProgressConfidence.CONFIRMED)));

        assertEquals(1, recovered.rows().getFirst().completedLaps());
        assertEquals(1_120.0, recovered.rows().getFirst().absoluteProgressMeters(), 1.0E-6);
        assertEquals(RaceProgressConfidence.CONFIRMED, recovered.rows().getFirst().confidence());
    }

    @Test
    void lateJoinRebasesOrderWithoutPositionChangeEvents() {
        RaceParticipantKey charlie = key("00000000-0000-0000-0000-000000000003", RaceParticipantKind.AI);
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(
            observation(ALPHA, "Alpha", 60, 1, 50, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 40, 1, 50, RaceProgressConfidence.CONFIRMED)
        ));

        LiveRaceTimingSnapshot joined = engine.advance(ROUTE_LENGTH, 2, 100, List.of(
            observation(ALPHA, "Alpha", 62, 2, 100, RaceProgressConfidence.CONFIRMED),
            new RaceTimingObservation(charlie, "Charlie", 3, 50, 10, RaceProgressConfidence.CONFIRMED, 2, 100, 3),
            observation(BRAVO, "Bravo", 42, 2, 100, RaceProgressConfidence.CONFIRMED)
        ));

        assertEquals(List.of(ALPHA, charlie, BRAVO), joined.rows().stream().map(RaceTimingRow::participant).toList());
        assertTrue(joined.recentPositionChanges().isEmpty());
    }

    @Test
    void timeGapUsesSameRouteReference() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.advance(ROUTE_LENGTH, 1, 0, List.of(
            observation(ALPHA, "Alpha", 0, 1, 1, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 0, 1, 1, RaceProgressConfidence.CONFIRMED)
        ));
        engine.advance(ROUTE_LENGTH, 2, 1_000, List.of(
            observation(ALPHA, "Alpha", 20, 2, 1_000, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 12, 2, 1_000, RaceProgressConfidence.CONFIRMED)
        ));
        LiveRaceTimingSnapshot snapshot = engine.advance(ROUTE_LENGTH, 3, 2_000, List.of(
            observation(ALPHA, "Alpha", 40, 3, 2_000, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 20, 3, 2_000, RaceProgressConfidence.CONFIRMED)
        ));

        RaceTimingRow bravo = snapshot.rows().stream().filter(row -> row.participant().equals(BRAVO)).findFirst().orElseThrow();
        assertEquals(RaceGap.Type.TIME_MILLIS, bravo.gapToLeader().type());
        assertTrue(bravo.gapToLeader().millis() >= 900 && bravo.gapToLeader().millis() <= 1_100);
    }

    @Test
    void lappedParticipantReportsLapGap() {
        LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        engine.advance(ROUTE_LENGTH, 1, 50, List.of(
            observation(ALPHA, "Alpha", 90, 1, 50, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 5, 1, 50, RaceProgressConfidence.CONFIRMED)
        ));
        engine.advance(ROUTE_LENGTH, 2, 100, List.of(
            observation(ALPHA, "Alpha", 5, 2, 100, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 8, 2, 100, RaceProgressConfidence.CONFIRMED)
        ));

        RaceTimingRow bravo = engine.advance(ROUTE_LENGTH, 3, 150, List.of(
            observation(ALPHA, "Alpha", 10, 3, 150, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 9, 3, 150, RaceProgressConfidence.CONFIRMED)
        )).rows().stream().filter(row -> row.participant().equals(BRAVO)).findFirst().orElseThrow();

        assertEquals(RaceGap.Type.LAPS, bravo.gapToLeader().type());
        assertEquals(1, bravo.gapToLeader().laps());
    }

    @Test
    void intervalRemainsTimeAcrossFinishAndTemporaryTrackingLoss() {
        var engine = new LiveRaceClassificationEngine();
        engine.advance(100, 1, 1000, List.of(
            observation(ALPHA, "Alpha", 90, 1, 1000, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 70, 1, 1000, RaceProgressConfidence.CONFIRMED)));
        engine.advance(100, 2, 2000, List.of(
            observation(ALPHA, "Alpha", 5, 2, 2000, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 85, 2, 2000, RaceProgressConfidence.CONFIRMED)));
        var row = engine.advance(100, 3, 3000, List.of(
            observation(ALPHA, "Alpha", 20, 3, 3000, RaceProgressConfidence.DEGRADED),
            observation(BRAVO, "Bravo", 0, 3, 3000, RaceProgressConfidence.DEGRADED))).rows().get(1);
        assertEquals(RaceGap.time(1333), row.intervalAhead());
        assertEquals(row.intervalAhead(), row.gapToLeader());
        var lost = engine.advance(100, 4, 3050, List.of()).rows().get(1);
        assertEquals(row.intervalAhead(), lost.intervalAhead());
        assertEquals(row.gapToLeader(), lost.gapToLeader());
    }

    @Test
    void longCircuitRetainsReferencesForSubLapIntervalsBeyondEightKilometers() {
        var engine = new LiveRaceClassificationEngine();
        for (int tick = 0; tick <= 300; tick++) {
            var snapshot = engine.advance(20000, tick, 1 + tick * 50L, List.of(
                observation(ALPHA, "Alpha", (9000 + tick * 40) % 20000, tick, 1 + tick * 50L, RaceProgressConfidence.CONFIRMED),
                observation(BRAVO, "Bravo", tick * 40, tick, 1 + tick * 50L, RaceProgressConfidence.CONFIRMED)));
            if (tick >= 226) {
                var row = snapshot.rows().get(1);
                assertEquals(RaceGap.time(11250), row.intervalAhead(), "tick=" + tick);
                assertEquals(row.intervalAhead(), row.gapToLeader());
            }
            assertEquals(RaceGap.leader(), snapshot.rows().getFirst().gapToLeader());
        }
    }

    @Test
    void fullLapSeparationReportsLapsEvenWithSharedTimingHistory() {
        var engine = new LiveRaceClassificationEngine();
        engine.advance(100, 1, 50, List.of(
            observation(ALPHA, "Alpha", 0, 1, 50, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 0, 1, 50, RaceProgressConfidence.CONFIRMED)));
        engine.advance(100, 2, 100, List.of(
            observation(ALPHA, "Alpha", 20, 2, 100, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 10, 2, 100, RaceProgressConfidence.CONFIRMED)));
        engine.advance(100, 3, 150, List.of(
            observation(ALPHA, "Alpha", 40, 3, 150, RaceProgressConfidence.CONFIRMED),
            observation(BRAVO, "Bravo", 20, 3, 150, RaceProgressConfidence.CONFIRMED)));
        assertEquals(RaceGap.Type.TIME_MILLIS, engine.currentSnapshot(3).rows().get(1).intervalAhead().type());
        engine.adjustCompletedLaps(ALPHA, 1);
        assertEquals(RaceGap.laps(1), engine.currentSnapshot(3).rows().get(1).intervalAhead());
    }

    @Test
    void lappedDriverStillGetsTimeIntervalToPrecedingCarOnAnotherLapCounter() {
        var engine = new LiveRaceClassificationEngine();
        var charlie = key("00000000-0000-0000-0000-000000000003", RaceParticipantKind.AI);
        LiveRaceTimingSnapshot snapshot = null;
        for (int tick = 0; tick <= 20; tick++) {
            long millis = 1 + tick * 50L;
            snapshot = engine.advance(100, tick, millis, List.of(
                observation(ALPHA, "Alpha", tick * 20 % 100, tick, millis, RaceProgressConfidence.CONFIRMED),
                observation(BRAVO, "Bravo", tick * 10 % 100, tick, millis, RaceProgressConfidence.CONFIRMED),
                observation(charlie, "Charlie", tick * 9 % 100, tick, millis, RaceProgressConfidence.CONFIRMED)));
        }
        var row = snapshot.rows().get(2);
        assertEquals(charlie, row.participant());
        assertEquals(RaceGap.laps(2), row.gapToLeader());
        assertEquals(RaceGap.time(100), row.intervalAhead());
        assertEquals(1, row.completedLaps());
        assertEquals(2, snapshot.rows().get(1).completedLaps());
    }

    private static RaceTimingObservation observation(RaceParticipantKey key, String name, double routeDistance, long tick, long millis,
                                                     RaceProgressConfidence confidence) {
        return new RaceTimingObservation(key, name, key.equals(ALPHA) ? 1 : 2, routeDistance, 10.0, confidence, tick, millis,
            key.equals(ALPHA) ? 1 : 2);
    }

    private static RaceParticipantKey key(String id, RaceParticipantKind kind) {
        return new RaceParticipantKey(UUID.fromString(id), kind);
    }
}
