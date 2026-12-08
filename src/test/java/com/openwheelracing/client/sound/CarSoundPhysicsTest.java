package com.openwheelracing.client.sound;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CarSoundPhysicsTest {
    private static final float[] SAMPLE_RPMS = {5_250f, 7_425f, 9_970f, 11_360f};

    @Test
    void crossfadesAcrossTwoMissingMiddleSamples() {
        int availableSamples = 0b1001;
        float midpointRpm = (5_250f + 11_360f) / 2;

        assertEquals(0.5f, CarSoundPhysics.crossfadeGain(midpointRpm, 0, availableSamples, SAMPLE_RPMS));
        assertEquals(0.5f, CarSoundPhysics.crossfadeGain(midpointRpm, 3, availableSamples, SAMPLE_RPMS));
        assertEquals(0.0f, CarSoundPhysics.crossfadeGain(midpointRpm, 1, availableSamples, SAMPLE_RPMS));
    }

    @Test
    void survivingSampleCoversBothEndsOfTheRevRange() {
        int availableSamples = 0b0010;

        assertEquals(1.0f, CarSoundPhysics.crossfadeGain(900, 1, availableSamples, SAMPLE_RPMS));
        assertEquals(1.0f, CarSoundPhysics.crossfadeGain(13_000, 1, availableSamples, SAMPLE_RPMS));
    }

    @Test
    void completeSampleSetKeepsTheOriginalCrossfade() {
        float midpointRpm = (7_425f + 9_970f) / 2;

        assertEquals(0.5f, CarSoundPhysics.crossfadeGain(midpointRpm, 1, 0b1111, SAMPLE_RPMS));
        assertEquals(0.5f, CarSoundPhysics.crossfadeGain(midpointRpm, 2, 0b1111, SAMPLE_RPMS));
    }
}
