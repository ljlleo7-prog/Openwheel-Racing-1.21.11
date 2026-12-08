package com.openwheelracing.content.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.openwheelracing.content.entity.OpenwheelCarEntity.CockpitControl;
import org.junit.jupiter.api.Test;

class CockpitControlTest {
    @Test
    void eachControlMovesByTwoPercentagePointsPerPress() {
        assertEquals(98, CockpitControl.BRAKE_PRESSURE.adjustedValue(100, -1));
        assertEquals(102, CockpitControl.BRAKE_PRESSURE.adjustedValue(100, 1));
        assertEquals(56, CockpitControl.BRAKE_BIAS.adjustedValue(58, -1));
        assertEquals(60, CockpitControl.BRAKE_BIAS.adjustedValue(58, 1));
        assertEquals(98, CockpitControl.STEERING_RATIO.adjustedValue(100, -1));
        assertEquals(102, CockpitControl.STEERING_RATIO.adjustedValue(100, 1));
    }

    @Test
    void controlsStayInsideTheirAdjustmentRanges() {
        assertEquals(60, CockpitControl.BRAKE_PRESSURE.adjustedValue(60, -1));
        assertEquals(120, CockpitControl.BRAKE_PRESSURE.adjustedValue(120, 1));
        assertEquals(50, CockpitControl.BRAKE_BIAS.adjustedValue(50, -1));
        assertEquals(65, CockpitControl.BRAKE_BIAS.adjustedValue(64, 1));
        assertEquals(80, CockpitControl.STEERING_RATIO.adjustedValue(80, -1));
        assertEquals(140, CockpitControl.STEERING_RATIO.adjustedValue(140, 1));
    }
}
