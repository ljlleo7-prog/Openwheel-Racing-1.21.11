package com.openwheelracing.content.entity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CarPoseHistoryTest {
    @Test
    void interpolatesPositionVelocityAndShortestArcYawBetweenSamples() {
        var history = new CarPoseHistory();
        history.record(100_000_000L, 0.0, 64.0, 0.0, 2.0, 0.0, 0.0, 178.0f, 0.0f);
        history.record(150_000_000L, 2.0, 64.0, 4.0, 4.0, 0.0, 2.0, -178.0f, 0.4f);

        var mid = history.sampleAt(125_000_000L).orElseThrow();
        assertEquals(1.0, mid.x(), 1e-6);
        assertEquals(64.0, mid.y(), 1e-6);
        assertEquals(2.0, mid.z(), 1e-6);
        assertEquals(3.0, mid.vxPerTick(), 1e-6);
        assertEquals(1.0, mid.vzPerTick(), 1e-6);
        assertEquals(-180.0f, mid.yawDeg(), 1e-4f);
        assertEquals(0.2f, mid.yawRateRadPerSec(), 1e-5f);
    }

    @Test
    void extrapolatesForwardWithinBoundAndClampsStaleQueries() {
        var history = new CarPoseHistory();
        history.record(1_000_000_000L, 0.0, 64.0, 0.0, 0.0, -0.4, 2.0, 0.0f, 0.0f);

        // 25ms forward at 2 blocks/tick (40 blocks/s) = +1.0 block along +Z, y stays at 64.0.
        var near = history.sampleAt(1_025_000_000L).orElseThrow();
        assertEquals(1.0, near.z(), 1e-6);
        assertEquals(64.0, near.y(), 1e-6);

        // 10 seconds forward must clamp to MAX_EXTRAPOLATION_SECONDS (0.04s -> 1.6 blocks).
        var far = history.sampleAt(11_000_000_000L).orElseThrow();
        assertEquals(40.0 * CarPoseHistory.MAX_EXTRAPOLATION_SECONDS, far.z(), 1e-6);
        assertEquals(64.0, far.y(), 1e-6);
    }

    @Test
    void teleportClearsPriorHistorySoInterpolationCannotGhost() {
        var history = new CarPoseHistory();
        history.record(100_000_000L, 0.0, 64.0, 0.0, 0.0, 0.0, 0.0, 0.0f, 0.0f);
        history.record(150_000_000L, 100.0, 64.0, -50.0, 0.0, 0.0, 0.0, 90.0f, 0.0f);

        assertEquals(1, history.size());
        var sample = history.sampleAt(125_000_000L).orElseThrow();
        assertEquals(100.0, sample.x(), 1e-6);
        assertEquals(-50.0, sample.z(), 1e-6);
    }

    @Test
    void ringBufferWrapsPastCapacityKeepingMostRecentSamples() {
        var history = new CarPoseHistory();
        for (int i = 0; i < CarPoseHistory.CAPACITY + 5; i++) {
            history.record(i * 50_000_000L, i, 64.0, 0.0, 1.0, 0.0, 0.0, 0.0f, 0.0f);
        }
        assertEquals(CarPoseHistory.CAPACITY, history.size());
        // Oldest retained sample should be index 5.
        assertEquals(5.0, history.sampleAt(0L).orElseThrow().x(), 1e-6);
        assertEquals(CarPoseHistory.CAPACITY + 4, history.latest().orElseThrow().x(), 1e-6);
    }
}
