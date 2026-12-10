package com.openwheelracing.content.entity;

import com.openwheelracing.content.car.TyreType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class TyreCompoundStintTest {
    private static final double DT = 0.05;
    private static final double AMBIENT = 33.0;
    private static final Phase[] FLOWING_SECTOR = {
        // Speed in m/s, mean longitudinal/lateral g, wheel-speed slip, and tyre slip angle.
        new Phase(6, 38, 70, 0.54, 0.0, 0.055, 0),
        new Phase(5, 70, 70, 0.0, 0.0, 0.008, 0),
        new Phase(2, 70, 52, -0.92, 0.0, -0.075, 0),
        new Phase(9, 52, 52, 0.0, 2.8, 0.008, 5.8),
        new Phase(1, 52, 38, -1.43, 0.0, -0.085, 0),
        new Phase(7, 38, 38, 0.0, 1.9, 0.008, 6.3)
    };

    private static final Phase[] HARD_BRAKING_SECTOR = {
        new Phase(5, 32, 77, 0.92, 0.0, 0.055, 0),
        new Phase(5, 77, 77, 0.0, 0.0, 0.008, 0),
        new Phase(1.25, 77, 35, -3.43, 0.0, -0.075, 0),
        new Phase(5, 35, 35, 0.0, 2.4, 0.008, 6.3),
        new Phase(3, 35, 61, 0.88, 0.0, 0.055, 0),
        new Phase(5, 61, 61, 0.0, 3.5, 0.008, 5.8),
        new Phase(1, 61, 32, -2.96, 0.0, -0.075, 0),
        new Phase(5, 32, 32, 0.0, 2.1, 0.008, 6.3)
    };

    @Test
    void allSlickCompoundsOnBothDryStintProfiles() {
        for (int index = 0; index < 5; index++) {
            var profile = new StintProfile(TyreType.SLICK, EraSlickCompound.forIndex(index), 0, 0, 1, AMBIENT, 75, 0.93 + (index - 3) * 0.18);
            runStint("C" + (index + 1) + " flowing", FLOWING_SECTOR, profile);
            runStint("C" + (index + 1) + " hard braking", HARD_BRAKING_SECTOR, profile);
        }
    }

    @Test
    void rainCompoundsOnBothStintProfiles() {
        var intermediate = new StintProfile(TyreType.INTERMEDIATE, null, 1, 0.15, 0.85, 23, 55, 0.93);
        var wet = new StintProfile(TyreType.WET, null, 3, 1.0, 0.75, 23, 30, 0.93);
        runStint("I damp flowing", FLOWING_SECTOR, intermediate);
        runStint("I damp hard braking", HARD_BRAKING_SECTOR, intermediate);
        runStint("W soaking flowing", FLOWING_SECTOR, wet);
        runStint("W soaking hard braking", HARD_BRAKING_SECTOR, wet);
    }

    private static void runStint(String name, Phase[] phases, StintProfile profile) {
        for (int wheel = 0; wheel < 4; wheel++) {
            var tyre = new Tyre(wheel, EraTyreThermals.TREAD_SCRUB_MULTIPLIER, profile);
            var baseline = new Tyre(wheel, 1.10, profile);
            double previousWear = 0.0;
            for (int lap = 1; lap <= 10; lap++) {
                var stats = new Lap();
                var baselineStats = new Lap();
                for (int sector = 0; sector < 3; sector++) {
                    for (var phase : phases) {
                        for (int tick = 0; tick < Math.round(phase.seconds / DT); tick++) {
                            int turn = (sector + (phase.lateralG > 2.5 ? 1 : 0)) % 2 == 0 ? 1 : -1;
                            tyre.step(phase, tick * DT, turn);
                            baseline.step(phase, tick * DT, turn);
                            stats.record(tyre);
                            baselineStats.record(baseline);
                        }
                    }
                }
                assertTrue(tyre.state.surfaceTemperatureC() >= baseline.state.surfaceTemperatureC(), name);
                assertTrue(tyre.state.carcassTemperatureC() >= baseline.state.carcassTemperatureC(), name);
                assertTrue(tyre.wear >= previousWear && tyre.wear > 0.0 && tyre.wear <= 100.0, name);
                assertTrue(stats.grip > 0 && stats.grip <= stats.ticks, name);
                previousWear = tyre.wear;
                System.out.printf("%s wheel %d lap %2d tread %.1f–%.1f carcass %.1f–%.1f paired window %.0f%% (previous %.0f%%) wear %.2f%% (%+.2f pp) wear-only grip loss %.1f%% grip %.3f (%+.3f) (lap-end change: tread %+.1f°C, carcass %+.1f°C)%n",
                    name, wheel, lap, stats.treadMin, stats.treadMax, stats.carcassMin, stats.carcassMax,
                    stats.windowTicks * 100.0 / stats.ticks, baselineStats.windowTicks * 100.0 / baselineStats.ticks,
                    tyre.wear, tyre.wear - baseline.wear, (1 - EraTyreThermals.treadWearGripFactor(tyre.wear)) * 100, stats.grip / stats.ticks,
                    stats.grip / stats.ticks - baselineStats.grip / baselineStats.ticks,
                    tyre.state.surfaceTemperatureC() - baseline.state.surfaceTemperatureC(),
                    tyre.state.carcassTemperatureC() - baseline.state.carcassTemperatureC());
            }
        }
    }

    private record Phase(double seconds, double initialSpeed, double endSpeed, double longitudinalG,
                         double lateralG, double slipRatio, double slipAngleDegrees) {}

    private record StintProfile(TyreType type, EraSlickCompound slick, int moisture, double depth,
                                double speedScale, double ambient, double startingTemperature, double setupWear) {}

    private static final class Tyre {
        final int wheel;
        final boolean front;
        final double scrubMultiplier;
        final StintProfile profile;
        final EraSlickCompound slick;
        final WetTyrePhysics.EraRainTyre rain;
        VehiclePhysics.TyreThermalState state;
        double grain, blister, contamination, wear, previousLong, previousLat;

        Tyre(int wheel, double scrubMultiplier, StintProfile profile) {
            this.wheel = wheel;
            this.scrubMultiplier = scrubMultiplier;
            this.front = wheel < 2;
            this.profile = profile;
            this.slick = profile.slick();
            this.rain = WetTyrePhysics.eraRainTyre(profile.type());
            this.state = new VehiclePhysics.TyreThermalState(profile.startingTemperature(), profile.startingTemperature(), 0);
        }

        void step(Phase phase, double time, int turn) {
            double speed = (phase.initialSpeed + (phase.endSpeed - phase.initialSpeed) * time / phase.seconds)
                * profile.speedScale();
            double longitudinalG = phase.longitudinalG * profile.speedScale();
            double lateralG = phase.lateralG * profile.speedScale() * profile.speedScale();
            double mass = 769;
            double downforce = 0.5 * 1.225 * 4.5 * speed * speed;
            double axleShare = front ? 0.46 : 0.54;
            double longitudinalTransfer = mass * 9.81 * longitudinalG * 0.27 / 3.6;
            double lateralTransfer = turn * mass * 9.81 * lateralG * 0.27 / 1.63;
            double load = (mass * 9.81 * axleShare + downforce * (front ? 0.45 : 0.55)
                + (front ? -longitudinalTransfer : longitudinalTransfer)) * 0.5
                + (wheel % 2 == 0 ? 1 : -1) * lateralTransfer * axleShare;
            double aeroDrag = 0.5 * 1.225 * 1.05 * speed * speed;
            double traction = mass * 9.81 * longitudinalG + aeroDrag + 0.012 * (mass * 9.81 + downforce);
            double longitudinalForce = traction * (traction > 0 ? (front ? 0 : 1) : (front ? 0.62 : 0.38)) * 0.5;
            double lateralForce = turn * mass * 9.81 * lateralG * load / (mass * 9.81 + downforce);
            double rawSlipAngle = Math.toRadians(phase.slipAngleDegrees);
            double slipAngle = rawSlipAngle * EraTyreThermals.CORNERING_SLIP_MULTIPLIER;
            double wheelSpeed = speed * (1.0 + (front && phase.slipRatio > 0 ? 0 : phase.slipRatio));
            double demand = Math.hypot(longitudinalForce, lateralForce) / (1.5 * load);
            double longitudinalScrub = VehiclePhysics.tyreLongitudinalScrubHeatPowerWatts(longitudinalForce, wheelSpeed - speed);
            double lateralWork = EraTyreThermals.lateralFrictionWork(lateralForce, -turn * speed * Math.tan(rawSlipAngle) * EraTyreThermals.CORNERING_SLIP_MULTIPLIER, demand, 0);
            double steeringWork = front && rain == null ? EraTyreThermals.frontSteeringHeatWork(lateralWork, slipAngle, state.surfaceTemperatureC(),
                EraSlickCompound.forIndex(2).workingMin()) : 0;
            long pressure = TyrePressure.DEFAULT;
            double rollingSpeed = Math.min(speed, wheelSpeed);
            double rolling = EraTyreThermals.GENERATION_MULTIPLIER * TyrePressure.rollingResistance(pressure, wheel)
                * VehiclePhysics.tyreRollingHeatPowerWatts(load, rollingSpeed, 0.012)
                * WetTyrePhysics.rollingHeatMultiplier(profile.type(), profile.moisture());
            double scrub = EraTyreThermals.GENERATION_MULTIPLIER * scrubMultiplier
                * EraTyreThermals.treadScrubHeat(longitudinalScrub + EraTyreThermals.bulkLateralTreadWork(lateralWork + steeringWork),
                    wheelSpeed, speed)
                * WetTyrePhysics.eraScrubHeatMultiplier(profile.moisture());
            double flex = EraTyreThermals.GENERATION_MULTIPLIER * TyrePressure.flexHeat(pressure, wheel)
                * EraTyreThermals.deformationHeat(longitudinalForce, lateralForce, load, rollingSpeed, slipAngle, longitudinalScrub);
            double brakes = EraTyreThermals.brakeHeat(Math.max(0, -longitudinalForce) * (front ? 1 : 0.75), wheelSpeed);
            double rollingTread = rolling * EraTyreThermals.ROLLING_HEAT_TREAD_SHARE;
            double waterLoss = rain == null ? 0.0 : rain.waterHeatLoss(profile.moisture(), profile.depth(),
                state.surfaceTemperatureC(), profile.ambient(), Math.max(speed, wheelSpeed));
            state = EraTyreThermals.step(state.surfaceTemperatureC(), state.carcassTemperatureC(), state.slipExposure(),
                rollingTread + scrub - waterLoss, rolling - rollingTread + flex * (rain == null ? 1 : rain.flexHeatShare()) + brakes,
                speed, 1, 1, profile.ambient(), demand, slipAngle, DT, true, front,
                EraTyreThermals.loadedRoadLossWatts(state.surfaceTemperatureC(), profile.ambient(), rollingSpeed,
                    load, TyrePressure.psi(pressure, wheel)));

            double abrasion = EraTyreThermals.damagingScrub(longitudinalScrub + lateralWork);
            double tread = state.surfaceTemperatureC();
            double carcass = state.carcassTemperatureC();
            grain = EraTyreThermals.grain(grain, tread, carcass, treadMin(), carcassMin(),
                abrasion * (rain == null ? 1 : rain.grainRate()), DT);
            blister = EraTyreThermals.blisterAtThreshold(blister, tread, carcass,
                rain == null ? slick.blisterOnset() : rain.blisterOnset(), abrasion * (rain == null ? 1 : rain.blisterRate()), DT);
            contamination = EraTyreThermals.contamination(contamination, speed, rollingSpeed, true, grain, blister, abrasion, 0, DT);

            // The prescribed trace is open loop. Use the same load-normalized wear formula
            // as the car, with fixed race-control wear and no extra steering-input wear.
            double longLoad = Math.clamp(longitudinalForce / (2.475 * load), -1, 1);
            double latLoad = Math.clamp(lateralForce / (2.475 * load), -1, 1);
            double direction = VehiclePhysics.tyreDirectionChangeSeverity(previousLong, previousLat, longLoad, latLoad) * 0.5;
            previousLong = longLoad;
            previousLat = latLoad;
            double wearLoad = slipAngle * (0.35 + Math.min(1.8, demand)) * EraTyreThermals.corneringScrubScale(slipAngle);
            double rollingWear = (0.000030 * (0.25 + demand) + 0.000185 * wearLoad
                + 0.000620 * Math.max(0, demand - 1.08) + 0.000300 * direction) * speed * profile.setupWear();
            wear = Math.min(100.0, wear + (rollingWear + longitudinalScrub * 0.0000005)
                * EraTyreThermals.wearMultiplier(tread, carcass, grain, blister)
                * (rain == null ? slick.treadWearMultiplier(tread) : rain.treadWearMultiplier(tread)));
        }

        double treadMin() {
            return rain == null ? slick.workingMin() : rain.treadMin();
        }

        double carcassMin() {
            return rain == null ? EraSlickCompound.CARCASS_WORKING_MIN : rain.carcassMin();
        }

        boolean inWindow(double tread, double carcass) {
            return tread >= treadMin() && tread <= (rain == null ? slick.workingMax() : rain.treadMax())
                && carcass >= carcassMin() && carcass <= (rain == null ? EraSlickCompound.CARCASS_WORKING_MAX : rain.carcassMax());
        }

        double grip(double tread, double carcass) {
            double treadGrip = rain == null ? slick.treadGrip(tread)
                : rain.dryGrip() * rain.temperatureGrip(tread, rain.treadMin(), rain.treadMax());
            double carcassGrip = rain == null ? EraSlickCompound.carcassGrip(carcass)
                : rain.dryGrip() * rain.temperatureGrip(carcass, rain.carcassMin(), rain.carcassMax());
            return EraTyreThermals.grip(treadGrip, carcassGrip, grain, blister, contamination)
                * EraTyreThermals.treadWearGripFactor(wear) * WetTyrePhysics.wetGrip(profile.type(), profile.moisture());
        }
    }

    private static final class Lap {
        double treadMin = Double.POSITIVE_INFINITY, treadMax, carcassMin = Double.POSITIVE_INFINITY, carcassMax, grip;
        int ticks, windowTicks;

        void record(Tyre tyre) {
            double tread = tyre.state.surfaceTemperatureC();
            double carcass = tyre.state.carcassTemperatureC();
            treadMin = Math.min(treadMin, tread);
            treadMax = Math.max(treadMax, tread);
            carcassMin = Math.min(carcassMin, carcass);
            carcassMax = Math.max(carcassMax, carcass);
            if (tyre.inWindow(tread, carcass)) {
                windowTicks++;
            }
            grip += tyre.grip(tread, carcass);
            ticks++;
        }
    }
}
