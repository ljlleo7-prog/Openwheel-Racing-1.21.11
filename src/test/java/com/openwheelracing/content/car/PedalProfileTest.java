package com.openwheelracing.content.car;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PedalProfileTest {
    @Test
    void interpolatesAndClampsAtBothEnds() {
        var profile = PedalProfile.FACTORY.withPoint(0, 80).withPoint(1, 140);
        assertEquals(0.97, PedalProfile.FACTORY.fractionAt(100), 1.0E-12);
        assertEquals(0.80, profile.fractionAt(-10.0), 1.0E-12);
        assertEquals(1.10, profile.fractionAt(30.0), 1.0E-12);
        assertEquals(1.40, profile.fractionAt(60.0), 1.0E-12);
        assertEquals(0.97, profile.fractionAt(500.0), 1.0E-12);
    }

    @Test
    void axleSelectionPersistsIndependentlyOfLegacyKnots() {
        var legacy = PedalProfile.FACTORY.withPoint(2, 121);
        assertEquals(PedalProfile.Reference.ALL, legacy.reference(true));
        assertEquals(PedalProfile.Reference.REAR, legacy.reference(false));
        var selected = new PedalProfile(legacy.withReference(PedalProfile.Reference.FRONT).withPoint(3, 95).packed());
        assertEquals(PedalProfile.Reference.FRONT, selected.reference(true));
        assertEquals(PedalProfile.Reference.FRONT, selected.reference(false));
        assertEquals(121, selected.percentAt(2));
        assertEquals(95, selected.percentAt(3));
        assertEquals(97, PedalProfile.FACTORY.withReference(PedalProfile.Reference.REAR).percentAt(0));
    }

    @Test
    void clampsInvalidPackedValues() {
        var profile = new PedalProfile(-1L);
        assertEquals(150, profile.percentAt(0));
        assertEquals(150, profile.percentAt(6));
        assertEquals(1, PedalProfile.FACTORY.withPoint(0, -1).percentAt(0));
    }
}
