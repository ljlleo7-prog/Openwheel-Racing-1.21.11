package com.openwheelracing.content.race;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.openwheelracing.content.race.timing.LiveRaceTimingSnapshot;
import com.openwheelracing.content.race.timing.RaceGap;
import com.openwheelracing.content.race.timing.RaceParticipantKey;
import com.openwheelracing.content.race.timing.RaceParticipantKind;
import com.openwheelracing.content.race.timing.RaceProgressConfidence;
import com.openwheelracing.content.race.timing.RaceTimingRow;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FinalLapTimingTest {
    @Test
    void signalsWhenConfirmedLeaderStartsFinalLap() {
        assertFalse(snapshot("RACE", 4, 2, 990, RaceProgressConfidence.CONFIRMED).leaderOnFinalLap());
        assertTrue(snapshot("RACE", 4, 3, 1500, RaceProgressConfidence.CONFIRMED).leaderOnFinalLap());
    }

    @Test
    void oneLapRaceWaitsUntilTheLeaderCrossesTheStartLine() {
        assertFalse(snapshot("RACE", 1, 0, -1, RaceProgressConfidence.CONFIRMED).leaderOnFinalLap());
        assertTrue(snapshot("RACE", 1, 0, 0, RaceProgressConfidence.CONFIRMED).leaderOnFinalLap());
    }

    @Test
    void skipsQualifyingUntimedLapCountsAndStaleLeaders() {
        assertFalse(snapshot("QUALIFYING", 4, 3, 1500, RaceProgressConfidence.CONFIRMED).leaderOnFinalLap());
        assertFalse(snapshot("RACE", 0, 3, 1500, RaceProgressConfidence.CONFIRMED).leaderOnFinalLap());
        assertFalse(snapshot("RACE", 4, 3, 1500, RaceProgressConfidence.STALE).leaderOnFinalLap());
    }

    private static LiveRaceTimingSnapshot snapshot(String sessionType, int lapLimit, int completedLaps,
                                                    double progress, RaceProgressConfidence confidence) {
        var driver = new RaceParticipantKey(new UUID(0L, 1L), RaceParticipantKind.PLAYER);
        var leader = new RaceTimingRow(1, driver, "Leader", 1, completedLaps, 0, progress,
            confidence, RaceGap.leader(), RaceGap.unavailable(), 0);
        return new LiveRaceTimingSnapshot(true, "", 1, "", "", sessionType, null, null,
            1, 1, 500, List.of(leader), List.of(), lapLimit, -1);
    }
}
