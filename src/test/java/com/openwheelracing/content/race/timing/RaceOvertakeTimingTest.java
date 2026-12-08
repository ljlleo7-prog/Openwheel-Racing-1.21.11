package com.openwheelracing.content.race.timing;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RaceOvertakeTimingTest {
    @Test
    void qualifiesAtOneSecondAndExpiresAtTheNextCrossing() {
        var timing = new RaceOvertakeTiming();
        UUID ahead = UUID.randomUUID(), follower = UUID.randomUUID(), car = UUID.randomUUID();
        timing.cross(ahead, UUID.randomUUID(), "finish", 100);
        timing.cross(follower, car, "finish", 120);
        assertTrue(timing.isActive(follower, car));
        assertFalse(timing.isActive(follower, UUID.randomUUID()));
        timing.cross(ahead, UUID.randomUUID(), "finish", 1800);
        timing.cross(follower, car, "finish", 1820.01);
        assertFalse(timing.isActive(follower, car));
    }

    @Test
    void usesPreciseCrossingTimeEvenWhenTheFollowerReportArrivesFirst() {
        var timing = new RaceOvertakeTiming();
        UUID driver = UUID.randomUUID(), car = UUID.randomUUID();
        timing.cross(driver, car, "finish", 102);
        timing.cross(UUID.randomUUID(), UUID.randomUUID(), "other", 101);
        assertFalse(timing.isActive(driver, car));
        timing.cross(UUID.randomUUID(), UUID.randomUUID(), "finish", 100);
        assertTrue(timing.isActive(driver, car));
    }
}
