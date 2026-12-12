package com.openwheelracing.client.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TrackRadarProjectionTest {
    @Test
    void southboundDriverSeesEastOnTheLeftAndSouthAhead() {
        var radar = new TrackRadarHud.Projection(0.0, 0.0, 0.0, 1.0, 100.0);
        assertEquals(-20.0, radar.right(20.0, 0.0));
        assertEquals(-40.0, radar.back(0.0, 40.0));
    }

    @Test
    void westboundDriverSeesNorthOnTheRightAndWestAhead() {
        var radar = new TrackRadarHud.Projection(-500.0, -32.0, 1.0, 0.0, 100.0);
        assertEquals(20.0, radar.right(0.0, -20.0));
        assertEquals(-40.0, radar.back(-40.0, 0.0));
        assertEquals(-540.0, radar.worldX(20.0, -40.0));
        assertEquals(-52.0, radar.worldZ(20.0, -40.0));
    }
}
