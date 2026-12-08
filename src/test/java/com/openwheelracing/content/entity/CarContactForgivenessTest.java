package com.openwheelracing.content.entity;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CarContactForgivenessTest {
    @Test
    void localContactsPreserveStrictSkinDeadbandAndFullImpulse() {
        assertEquals(0.015, CarContactForgiveness.effectiveSkin(0.015, 0), 1e-9);
        assertEquals(1e-6, CarContactForgiveness.closingDeadband(0), 1e-12);
        assertEquals(1.0, CarContactForgiveness.impulseScale(0.02, 0), 1e-9);
        assertTrue(CarContactForgiveness.shouldForceEpochBoundary(0.02, 0));
    }

    @Test
    void networkedContactsInsetSkinAndAbsorbTinyNetcodeGrazes() {
        double skin50 = CarContactForgiveness.effectiveSkin(0.015, 50);
        double skin250 = CarContactForgiveness.effectiveSkin(0.015, 250);
        assertTrue(skin50 < 0.0, "Networked skin should inset to avoid air-gap hits");
        assertTrue(skin250 < skin50, "Higher latency should grant a slightly wider forgiveness inset");
        assertEquals(-0.08, skin250, 1e-9);

        double deadband100 = CarContactForgiveness.closingDeadband(100);
        assertEquals(0.0, CarContactForgiveness.impulseScale(deadband100 * 0.5, 100), 1e-9);
    }

    @Test
    void lightNetworkedRubsSoftenImpulseAndAvoidTyreResetOrDamage() {
        double scale = CarContactForgiveness.impulseScale(0.10, 100);
        assertTrue(scale > 0.55 && scale < 1.0, "Glancing rub should soften impulse: " + scale);
        assertFalse(CarContactForgiveness.shouldResetTyres(0.08, 100));
        assertFalse(CarContactForgiveness.shouldApplyDamageAndIncident(0.08, 100));
        assertFalse(CarContactForgiveness.shouldForceEpochBoundary(0.08, 100));
    }

    @Test
    void firmImpactsReceiveFullImpulseDamageTyreResetAndEpochBoundary() {
        assertEquals(1.0, CarContactForgiveness.impulseScale(0.30, 150), 1e-9);
        assertTrue(CarContactForgiveness.shouldResetTyres(0.20, 150));
        assertTrue(CarContactForgiveness.shouldApplyDamageAndIncident(0.20, 150));
        assertTrue(CarContactForgiveness.shouldForceEpochBoundary(0.20, 150));
    }
}
