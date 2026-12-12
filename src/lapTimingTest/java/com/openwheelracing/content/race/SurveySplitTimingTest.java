package com.openwheelracing.content.race;

import com.openwheelracing.content.track.TrackDefinition.Point3;
import com.openwheelracing.content.track.TrackDefinition.StartFinishLine;
import com.openwheelracing.content.track.survey.SurveyRouteLocalizer.Status;
import com.openwheelracing.content.track.survey.SurveySectorLayout;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SurveySplitTimingTest {
    private final SurveySectorLayout layout = new SurveySectorLayout(UUID.randomUUID(), UUID.randomUUID(),
        new StartFinishLine(new Point3(0, 0, 0), new Point3(0, 0, 2), 0),
        270, 300, List.of(50.0, 120.0, 200.0), 2, 3);

    @Test
    void interpolatesSeamSafeCrossingsAndUsesFinishClockForLastSector() {
        SurveySplitTiming timing = new SurveySplitTiming(layout, 1);
        assertEquals(List.of(), sample(timing, 272, 20, 2));
        assertEquals(List.of(), sample(timing, 14, 440, 42));
        assertEquals(List.of(1), sample(timing, 26, 560, 12));
        assertEquals(500, timing.cumulativeMillis(1));
        assertEquals(List.of(), sample(timing, 24, 580, 2));
        assertEquals(List.of(), sample(timing, 70, 1000, 46));
        assertEquals(List.of(2), sample(timing, 100, 1300, 30));
        assertEquals(List.of(3), sample(timing, 174, 2040, 74));
        assertEquals(List.of(1200, 800, 1110), timing.finish(3110).millis());
        assertEquals(1110, timing.minisectorMillis(4));
    }

    @Test
    void doesNotBridgeAnUntrackedBreakOrCountAnOutOfOrderCrossing() {
        SurveySplitTiming timing = new SurveySplitTiming(layout, 1);
        sample(timing, 272, 20, 2);
        sample(timing, 14, 440, 42);
        timing.sample(new LapProfileCollector.Latest(true, Status.AMBIGUOUS, 480, 14), 4);
        assertTrue(sample(timing, 25, 550, 7).isEmpty());
        assertTrue(sample(timing, 100, 1300, 75).isEmpty());
        assertNull(timing.finish(3110));
    }

    private static List<Integer> sample(SurveySplitTiming timing, double distance, int millis, double moved) {
        return timing.sample(new LapProfileCollector.Latest(true, Status.TRACKED, millis, distance), moved);
    }
}
