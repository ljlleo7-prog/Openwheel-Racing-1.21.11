package com.openwheelracing.content.entity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SlipstreamPhysicsTest {
    @Test
    void alignedCloseFollowingReachesCapsWithoutStacking() {
        double strength = SlipstreamPhysics.strength(6, 0, 0, 1, 60, 60);
        assertEquals(1, strength, 1e-12);
        assertEquals(.8, SlipstreamPhysics.dragMultiplier(strength), 1e-12);
        assertEquals(.9, SlipstreamPhysics.downforceMultiplier(strength), 1e-12);
        assertEquals(.9, SlipstreamPhysics.coolingMultiplier(strength), 1e-12);
        assertEquals(.8, SlipstreamPhysics.dragMultiplier(5), 1e-12);
    }

    @Test
    void alignedFollowerAtTwentyMetersRetainsAboutNinetyPercentDownforce() {
        double strength = SlipstreamPhysics.strength(20, 0, 0, 1, 60, 60);
        assertEquals(.90, SlipstreamPhysics.downforceMultiplier(strength), .01);
        double farther = SlipstreamPhysics.strength(32, 0, 0, 1, 60, 60);
        assertTrue(farther < strength);
        assertTrue(farther > 0);
    }

    @Test
    void carsAheadBesideAboveStoppedOrOpposingDoNotDraft() {
        assertEquals(0, SlipstreamPhysics.strength(-6, 0, 0, 1, 60, 60));
        assertEquals(0, SlipstreamPhysics.strength(6, 4, 0, 1, 60, 60));
        assertEquals(0, SlipstreamPhysics.strength(6, 0, 3, 1, 60, 60));
        assertEquals(0, SlipstreamPhysics.strength(6, 0, 0, 1, 60, 0));
        assertEquals(0, SlipstreamPhysics.strength(6, 0, 0, -1, 60, 60));
        assertEquals(0, SlipstreamPhysics.strength(40, 0, 0, 1, 60, 60));
    }

    @Test
    void distanceOffsetAndSpeedFadeContinuously() {
        assertEquals(.825, SlipstreamPhysics.strength(24, 0, 0, 1, 60, 60), 1e-12);
        assertEquals(.5, SlipstreamPhysics.strength(6, .9, 0, 1, 60, 60), 1e-12);
        assertEquals(.5, SlipstreamPhysics.strength(6, 0, 0, 1, 20, 60), 1e-12);
        assertEquals(1, SlipstreamPhysics.coolingMultiplier(0));
    }
}
