package com.openwheelracing.content.entity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BarrierScrapePhysicsTest {
    @Test
    void gentleNormalContactDoesNotPenalizeHighTangentialSpeed() {
        assertEquals(0, VehiclePhysics.collisionDamageSeverity(.12, .28, 8));
        assertEquals(0, VehiclePhysics.collisionDamageSeverity(.28, .28, 8));
        assertTrue(VehiclePhysics.blockSlideRetention(Math.hypot(5.5, .01), 5.5) > .999);
    }

    @Test
    void barrierDamageIsReducedButHeadOnCrashesStillHurt() {
        double normal = 1.5;
        double current = VehiclePhysics.collisionDamageSeverity(normal, .28, 8);
        assertTrue(current > 0);
        assertEquals(.2 * VehiclePhysics.collisionDamageSeverity(normal, .28, 40), current, 1e-9);
        assertEquals(2 * current, VehiclePhysics.collisionDamageSeverity(.28 + 2 * (normal - .28), .28, 8), 1e-9);
    }
}
