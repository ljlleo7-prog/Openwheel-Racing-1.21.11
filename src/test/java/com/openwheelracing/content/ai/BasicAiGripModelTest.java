package com.openwheelracing.content.ai;

import com.openwheelracing.content.entity.VehiclePhysicsPreset;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BasicAiGripModelTest {
    @Test
    void aeroRaisesHighSpeedLateralCapacity() {
        BasicAiGripModel.State state = state(95.0, 0.0, 0.0, 1.0, 1.0);
        assertTrue(state.lateralAcceleration(70.0) > state.lateralAcceleration(10.0));
    }

    @Test
    void coldWornDamagedTyresReduceCapacity() {
        BasicAiGripModel.State healthy = state(95.0, 0.0, 0.0, 1.0, 1.0);
        BasicAiGripModel.State weak = state(35.0, 70.0, 60.0, 0.8, 0.9);
        assertTrue(healthy.lateralAcceleration(30.0) > weak.lateralAcceleration(30.0));
        assertTrue(healthy.brakeAcceleration(30.0) > weak.brakeAcceleration(30.0));
    }

    @Test
    void eraReducesMechanicalGripAndHighSpeedAeroGrip() {
        var input = new BasicAiGripModel.Input(95, 88, 104, 0, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1);
        var classic = BasicAiGripModel.build(input, VehiclePhysicsPreset.CLASSIC);
        var dynamic = BasicAiGripModel.build(input, VehiclePhysicsPreset.DYNAMIC);
        var era = BasicAiGripModel.build(input, VehiclePhysicsPreset.ERA);

        assertEquals(classic.lateralAcceleration(0.0) * 0.95, era.lateralAcceleration(0.0), 1.0E-9);
        assertEquals(classic.brakeAcceleration(0.0) * 0.95, era.brakeAcceleration(0.0), 1.0E-9);
        assertTrue(era.lateralAcceleration(70.0) < classic.lateralAcceleration(70.0) * 0.95);
        assertEquals(classic.lateralAcceleration(70.0), dynamic.lateralAcceleration(70.0), 1.0E-9);
    }

    private static BasicAiGripModel.State state(double temperature, double wear, double damage, double surface, double aero) {
        return BasicAiGripModel.build(new BasicAiGripModel.Input(temperature, 88.0, 104.0, wear, damage, 1.0,
            surface, aero, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0));
    }
}
