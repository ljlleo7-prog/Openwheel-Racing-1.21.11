package com.openwheelracing.client.hud;

import com.openwheelracing.content.race.SectorPerformance;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.openwheelracing.content.race.SectorPerformance.PENDING;
import static com.openwheelracing.content.race.SectorPerformance.Status.PERSONAL_BEST;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SectorTimingDisplayTest {
    @Test
    void onlyTheCurrentSectorRunsAndCompletedSectorsKeepTheirMeasuredTimes() {
        var pending = List.of(PENDING, PENDING, PENDING);
        assertEquals(1400, SectorTimingDisplay.displayedMillis(pending, 0, 1400));
        assertEquals(0, SectorTimingDisplay.displayedMillis(pending, 1, 1400));
        assertEquals(0, SectorTimingDisplay.displayedMillis(pending, 2, 1400));

        var first = new SectorPerformance(2197, PERSONAL_BEST);
        var second = new SectorPerformance(3103, PERSONAL_BEST);
        var onceAcross = List.of(first, PENDING, PENDING);
        assertEquals(2197, SectorTimingDisplay.displayedMillis(onceAcross, 0, 3101));
        assertEquals(0, SectorTimingDisplay.displayedMillis(onceAcross, 1, 2197));
        assertEquals(904, SectorTimingDisplay.displayedMillis(onceAcross, 1, 3101));
        assertEquals(0, SectorTimingDisplay.displayedMillis(onceAcross, 2, 3101));
        assertEquals(700, SectorTimingDisplay.displayedMillis(List.of(first, second, PENDING), 2, 6000));
    }

    @Test
    void missingSurveySectorsStayAtZeroAndTheLapHoldUsesRecordedTimes() {
        assertEquals(0, SectorTimingDisplay.displayedMillis(List.of(), 0, 3000));
        var frozen = List.of(new SectorPerformance(2300, PERSONAL_BEST),
            new SectorPerformance(3100, PERSONAL_BEST), new SectorPerformance(2100, PERSONAL_BEST));
        assertEquals(2300, SectorTimingDisplay.displayedMillis(frozen, 0, 100));
        assertEquals(3100, SectorTimingDisplay.displayedMillis(frozen, 1, 100));
        assertEquals(2100, SectorTimingDisplay.displayedMillis(frozen, 2, 100));
    }
}
