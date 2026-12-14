package com.openwheelracing.content.vault;

import com.google.gson.JsonParser;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ErsDeploymentProfileTest {
    @Test
    void evaluatesZonedSpeedLinearCurveRampWhenUnlocked() {
        String json = """
            {
              "hasProfile": true,
              "surveyDistanceM": 4000,
              "splitters": [1200, 2600],
              "zones": [
                {
                  "harvest":  {"maxKw": -100, "rampStartKmh": 250, "rampEndKmh": 310, "rampEndKw": -220},
                  "balanced": {"maxKw": 240,  "rampStartKmh": 260, "rampEndKmh": 320, "rampEndKw": 60},
                  "attack":   {"maxKw": 350,  "rampStartKmh": 300, "rampEndKmh": 360, "rampEndKw": 230, "timeRampSec": 4.0, "timeRampEndKw": 150}
                },
                {
                  "harvest":  {"maxKw": -80,  "rampStartKmh": 250, "rampEndKmh": 310, "rampEndKw": -180},
                  "balanced": {"maxKw": 180,  "rampStartKmh": 240, "rampEndKmh": 300, "rampEndKw": 0},
                  "attack":   {"maxKw": 320,  "rampStartKmh": 300, "rampEndKmh": 350, "rampEndKw": 220}
                },
                {
                  "harvest":  {"maxKw": -150, "rampStartKmh": 260, "rampEndKmh": 320, "rampEndKw": -250},
                  "balanced": {"maxKw": 300,  "rampStartKmh": 280, "rampEndKmh": 340, "rampEndKw": 120},
                  "attack":   {"maxKw": 350,  "rampStartKmh": 320, "rampEndKmh": 360, "rampEndKw": 350}
                }
              ],
              "ersControl": {
                "maxZones": 8,
                "speedRampUnlocked": true,
                "perModeUnlocked": true,
                "timeRampUnlocked": true,
                "deployEfficiencyPct": 6.0,
                "harvestEfficiencyPct": 8.0
              },
              "rdPhysics": {
                "totalClPct": 5.0,
                "totalCdPct": -2.0,
                "brakeForcePct": 3.0,
                "tyreWearPct": -4.0,
                "massKg": -12.0,
                "yawInertiaPct": -3.0,
                "aeroBalanceShiftPct": 2.0,
                "floorInstabilityPct": 10.0,
                "steerRespPct": 6.0
              },
              "rdReliability": {
                "overallPct": 82.0,
                "chassisPct": 85.0,
                "puPct": 78.0,
                "electronicsPct": 74.0,
                "crashDamageMult": 1.12,
                "wearRateMult": 1.33
              }
            }
            """;

        ErsDeploymentProfile profile = ErsDeploymentProfile.fromJson(JsonParser.parseString(json).getAsJsonObject());
        assertTrue(profile.hasProfile());
        assertEquals(3, profile.zoneCount());
        assertEquals(0, profile.zoneIndexAtDistance(500.0));
        assertEquals(1, profile.zoneIndexAtDistance(1500.0));
        assertEquals(2, profile.zoneIndexAtDistance(3100.0));
        assertEquals(0, profile.zoneIndexAtDistance(4500.0)); // wraps modulo 4000m

        // Zone 0 Balanced: 240 kW at <=260 km/h, 150 kW at 290 km/h (midpoint), 60 kW at >=320 km/h
        assertEquals(240_000.0, profile.evaluatePowerWatts(500.0, OpenwheelCarEntity.ERS_MODE_BALANCED, 220.0), 1e-3);
        assertEquals(150_000.0, profile.evaluatePowerWatts(500.0, OpenwheelCarEntity.ERS_MODE_BALANCED, 290.0), 1e-3);
        assertEquals(60_000.0, profile.evaluatePowerWatts(500.0, OpenwheelCarEntity.ERS_MODE_BALANCED, 340.0), 1e-3);

        // Zone 1 Attack: 320 kW -> 220 kW from 300 to 350 km/h -> 270 kW at 325 km/h
        assertEquals(270_000.0, profile.evaluatePowerWatts(1800.0, OpenwheelCarEntity.ERS_MODE_ATTACK, 325.0), 1e-3);
        // Zone 0 Attack Time Ramp: 350 kW -> 150 kW over 4.0s -> 250 kW at 2.0s (below speed ramp start)
        assertEquals(250_000.0, profile.evaluatePowerWatts(500.0, OpenwheelCarEntity.ERS_MODE_ATTACK, 240.0, 2.0), 1e-3);

        // Efficiency & R&D physics multipliers
        assertEquals(1.06, profile.deployEfficiencyMult(), 1e-6);
        assertEquals(1.08, profile.harvestEfficiencyMult(), 1e-6);
        assertEquals(1.05, profile.rdPhysics().downforceMult(), 1e-6);
        assertEquals(0.98, profile.rdPhysics().dragMult(), 1e-6);
        assertEquals(1.03, profile.rdPhysics().brakeForceMult(), 1e-6);
        assertEquals(0.96, profile.rdPhysics().tyreWearMult(), 1e-6);
        assertEquals(-12.0, profile.rdPhysics().massDeltaKg(), 1e-6);
        assertEquals(0.97, profile.rdPhysics().yawInertiaMult(), 1e-6);
        assertEquals(0.02, profile.rdPhysics().aeroBalanceShift(), 1e-6);
        assertEquals(0.10, profile.rdPhysics().floorInstabilityFraction(), 1e-6);
        assertEquals(0.91, profile.rdPhysics().steeringScrubHeatMult(), 1e-6);
        assertEquals(1.072, profile.rdPhysics().countersteerCenteringMult(), 1e-6);

        // Floor instability drops downforce only in high-speed corners (>180 km/h & >1.2G)
        assertEquals(1.0, profile.rdPhysics().highSpeedCornerDownforceScale(150.0, 2.5), 1e-6);
        assertEquals(1.0, profile.rdPhysics().highSpeedCornerDownforceScale(300.0, 0.5), 1e-6);
        assertEquals(0.90, profile.rdPhysics().highSpeedCornerDownforceScale(320.0, 3.5), 1e-6);

        // Reliability modifiers
        assertEquals(1.12, profile.rdReliability().crashDamageMult(), 1e-6);
        assertEquals(1.33, profile.rdReliability().wearRateMult(), 1e-6);
        assertTrue(profile.rdReliability().engineThermalWearPerTick(1.0, 0.96, OpenwheelCarEntity.ERS_MODE_ATTACK) > 0.0);
        assertEquals(0.0, ErsDeploymentProfile.RdReliability.NEUTRAL.engineThermalWearPerTick(1.0, 0.98, OpenwheelCarEntity.ERS_MODE_ATTACK), 1e-9);
        assertTrue(profile.rdReliability().ersElectronicsFactor(70.0) < 1.0);
        assertEquals(1.0, profile.rdReliability().ersElectronicsFactor(20.0), 1e-6);
    }

    @Test
    void enforcesRdLocksAndMinimumSeparation() {
        String json = """
            {
              "hasProfile": true,
              "surveyDistanceM": 2000,
              "splitters": [1000, 1010],
              "zones": [
                {
                  "harvest":  {"maxKw": -100, "rampStartKmh": 250, "rampEndKmh": 310, "rampEndKw": -250},
                  "balanced": {"maxKw": 200,  "rampStartKmh": 260, "rampEndKmh": 320, "rampEndKw": 0},
                  "attack":   {"maxKw": 350,  "rampStartKmh": 300, "rampEndKmh": 360, "rampEndKw": 200}
                },
                {
                  "harvest":  {"maxKw": -40,  "rampStartKmh": 250, "rampEndKmh": 310, "rampEndKw": -40},
                  "balanced": {"maxKw": 140,  "rampStartKmh": 260, "rampEndKmh": 320, "rampEndKw": 0},
                  "attack":   {"maxKw": 280,  "rampStartKmh": 300, "rampEndKmh": 360, "rampEndKw": 200}
                }
              ],
              "ersControl": {
                "maxZones": 4,
                "speedRampUnlocked": false,
                "perModeUnlocked": false
              }
            }
            """;
        ErsDeploymentProfile profile = ErsDeploymentProfile.fromJson(JsonParser.parseString(json).getAsJsonObject());
        // 1010 is only 10m after 1000 (< 25m separation) so it is dropped -> 2 zones
        assertEquals(2, profile.zoneCount());
        // Default speed ramp applies even at baseline (140 kW -> 0 kW across 260..320 km/h -> 0 kW at 350 km/h)
        assertEquals(0.0, profile.evaluatePowerWatts(1500.0, OpenwheelCarEntity.ERS_MODE_BALANCED, 350.0), 1e-3);
        // Per-mode locked -> Attack in Zone 1 falls back to Zone 0's Attack (350->200 across 300..360 -> 225 kW at 350 km/h)
        assertEquals(225_000.0, profile.evaluatePowerWatts(1500.0, OpenwheelCarEntity.ERS_MODE_ATTACK, 350.0), 1e-3);

        // Final output caps: [-350 kW, +300 kW] normal, [-350 kW, +350 kW] in Overtake Mode
        assertEquals(300_000.0, ErsDeploymentProfile.clampFinalOutputWatts(420_000.0, false), 1e-3);
        assertEquals(350_000.0, ErsDeploymentProfile.clampFinalOutputWatts(420_000.0, true), 1e-3);
        assertEquals(-350_000.0, ErsDeploymentProfile.clampFinalOutputWatts(-480_000.0, false), 1e-3);
        assertEquals(-350_000.0, ErsDeploymentProfile.clampFinalOutputWatts(-480_000.0, true), 1e-3);
    }
}
