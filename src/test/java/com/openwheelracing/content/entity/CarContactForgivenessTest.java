package com.openwheelracing.content.entity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CarContactForgivenessTest {
    @Test
    void localContactsPreserveStrictSkinAndEpochBoundary() {
        assertEquals(0.015, CarContactForgiveness.effectiveSkin(0.015, 0), 1e-9);
        assertTrue(CarContactForgiveness.shouldForceEpochBoundary(0.02, 0));
    }

    @Test
    void networkedContactsInsetSkinSlightlyWithoutBreakingSolidity() {
        double skin50 = CarContactForgiveness.effectiveSkin(0.015, 50);
        double skin250 = CarContactForgiveness.effectiveSkin(0.015, 250);
        assertTrue(skin50 < 0.0, "Networked skin should inset to avoid air-gap hits");
        assertTrue(skin250 < skin50, "Higher latency should grant a slightly wider forgiveness inset");
        assertEquals(-0.04, skin250, 1e-9);
    }

    @Test
    void lightNetworkedRubsAvoidTyreResetDamageAndForcedEpochReset() {
        assertFalse(CarContactForgiveness.shouldResetTyres(0.08, 100));
        assertFalse(CarContactForgiveness.shouldApplyDamageAndIncident(0.08, 100));
        assertFalse(CarContactForgiveness.shouldForceEpochBoundary(0.08, 100));
    }

    @Test
    void firmImpactsReceiveDamageTyreResetAndEpochBoundary() {
        assertTrue(CarContactForgiveness.shouldResetTyres(0.20, 150));
        assertTrue(CarContactForgiveness.shouldApplyDamageAndIncident(0.20, 150));
        assertTrue(CarContactForgiveness.shouldForceEpochBoundary(0.20, 150));
    }
}
