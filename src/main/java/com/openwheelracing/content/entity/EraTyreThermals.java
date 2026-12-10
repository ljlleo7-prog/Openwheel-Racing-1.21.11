package com.openwheelracing.content.entity;

/** Two thermal masses and three independent tread-condition values per tyre. */
final class EraTyreThermals {
    private static final double MAX_BLISTER_GRIP_LOSS = 0.23;
    // The displayed tread includes the rubber beneath the flash-heated surface.
    private static final double TREAD_CAPACITY = 3_000.0;
    // Axle carcass thermal masses from West et al., Table A.4, in J/K.
    private static final double FRONT_CARCASS_CAPACITY = 15_200.0;
    private static final double REAR_CARCASS_CAPACITY = 18_400.0;
    private static final double TREAD_TO_CARCASS_WATTS_PER_DEGREE = 80.0;
    private static final double STILL_AIR_CONDUCTANCE = 4.0;
    private static final double TREAD_AIRFLOW_CONDUCTANCE = 0.55;
    private static final double CARCASS_AIRFLOW_CONDUCTANCE = 1.40;
    private static final double ROLLING_ROAD_CONDUCTANCE = 12.0;
    private static final double TYRE_FRICTION_HEAT_SHARE = 0.32;
    private static final double BULK_LATERAL_WORK_KNEE_WATTS = 24_000.0;
    private static final double BULK_LATERAL_WORK_HEADROOM_WATTS = 16_000.0;
    private static final double FRONT_STEERING_BASE_GAIN = 0.15;
    private static final double FRONT_STEERING_COLD_GAIN = 0.55;
    static final double GENERATION_MULTIPLIER = 1.35;
    static final double TREAD_SCRUB_MULTIPLIER = 1.20;
    static final double CORNERING_SLIP_MULTIPLIER = 1.30;
    static final double ROLLING_HEAT_TREAD_SHARE = 0.42;
    private static final double BRAKE_TO_CARCASS_HEAT_SHARE = 0.085;
    private static final double FLEX_LOSS_AT_SATURATION = 0.011;
    private static final double PICKUP_CLEARING_DISTANCE_METERS = 200.0;

    private EraTyreThermals() {}

    static VehiclePhysics.TyreThermalState step(double tread, double carcass, double exposure,
                                                double contactHeat, double internalHeat, double speed,
                                                double treadCooling, double carcassCooling, double ambient,
                                                double demand, double slipAngle, double dt, boolean grounded, boolean front) {
        return step(tread, carcass, exposure, contactHeat, internalHeat, speed, treadCooling, carcassCooling, ambient,
            demand, slipAngle, dt, grounded, front, roadLossWatts(tread, ambient, speed, grounded));
    }

    static VehiclePhysics.TyreThermalState step(double tread, double carcass, double exposure,
                                                double contactHeat, double internalHeat, double speed,
                                                double treadCooling, double carcassCooling, double ambient,
                                                double demand, double slipAngle, double dt, boolean grounded, boolean front,
                                                double roadHeatLoss) {
        double targetExposure = grounded ? Math.clamp(Math.max(0.0, demand - 0.82) * 3.0 + Math.abs(slipAngle) / 0.16, 0.0, 1.0) : 0.0;
        double exposureChange = Math.clamp(targetExposure - exposure, -2.8 * dt, 1.8 * dt);
        double conduction = treadToCarcassWatts(tread, carcass);
        double nextTread = tread + ((grounded ? contactHeat : 0.0) - conduction
            - treadAirLossWatts(tread, ambient, speed, treadCooling) - (grounded ? roadHeatLoss : 0.0))
            * dt / TREAD_CAPACITY;
        double nextCarcass = carcass + ((grounded ? internalHeat : 0.0) + conduction
            - carcassAirLossWatts(carcass, ambient, speed, carcassCooling))
            * dt / (front ? FRONT_CARCASS_CAPACITY : REAR_CARCASS_CAPACITY);
        return new VehiclePhysics.TyreThermalState(Math.clamp(nextTread, ambient, 145.0),
            Math.clamp(nextCarcass, ambient, 145.0), exposure + exposureChange);
    }

    static double treadToCarcassWatts(double tread, double carcass) {
        return (tread - carcass) * TREAD_TO_CARCASS_WATTS_PER_DEGREE;
    }

    static double treadAirLossWatts(double tread, double ambient, double speed, double cooling) {
        return (tread - ambient) * (STILL_AIR_CONDUCTANCE + TREAD_AIRFLOW_CONDUCTANCE * speed) * cooling;
    }

    static double roadLossWatts(double tread, double ambient, double speed, boolean grounded) {
        return grounded ? (tread - ambient) * ROLLING_ROAD_CONDUCTANCE * severity(speed, 6.0) : 0.0;
    }

    static double loadedRoadLossWatts(double tread, double roadTemperature, double rollingSpeed,
                                     double normalLoad, double pressurePsi) {
        // Normalize the footprint model to 12 W/K at 55 m/s, 4 kN and 23 psi.
        double footprintRatio = (Math.max(0.0, normalLoad) / 4_000.0) * (23.0 / pressurePsi);
        double conductance = ROLLING_ROAD_CONDUCTANCE * Math.sqrt(Math.max(0.0, rollingSpeed) / 55.0 * footprintRatio);
        return (tread - roadTemperature) * conductance;
    }

    static double carcassAirLossWatts(double carcass, double ambient, double speed, double cooling) {
        return (carcass - ambient) * (STILL_AIR_CONDUCTANCE + CARCASS_AIRFLOW_CONDUCTANCE * speed) * cooling;
    }

    static double lateralFrictionWork(double lateralForce, double lateralSlipSpeed, double demand, double chassisSlide) {
        // A loaded tyre can develop slip angle with much of the contact patch still adhering.
        double saturation = smoothSeverity(demand - 0.88, 0.27);
        double slidingFraction = 0.18 + 0.62 * Math.max(saturation, chassisSlide);
        return Math.max(0.0, -lateralForce * lateralSlipSpeed) * slidingFraction;
    }

    static double chassisSlideSeverity(double sideslip, double previousSideslip, double speed) {
        double developedSlide = smoothSeverity(sideslip - Math.toRadians(8.0), Math.toRadians(14.0));
        double growingSlide = smoothSeverity(sideslip - previousSideslip, Math.toRadians(2.0))
            * smoothSeverity(sideslip - Math.toRadians(8.0), Math.toRadians(8.0));
        return Math.max(developedSlide, growingSlide) * smoothSeverity(speed - 3.0, 5.0);
    }

    private static double smoothSeverity(double value, double span) {
        double fraction = severity(value, span);
        return fraction * fraction * (3.0 - 2.0 * fraction);
    }

    static double bulkLateralTreadWork(double lateralWork) {
        // A large lateral spike mostly heats a thin surface layer and the road.
        // The displayed tread state represents the bulk rubber used for thermal grip.
        if (lateralWork <= BULK_LATERAL_WORK_KNEE_WATTS) {
            return lateralWork;
        }
        double excess = lateralWork - BULK_LATERAL_WORK_KNEE_WATTS;
        return BULK_LATERAL_WORK_KNEE_WATTS + excess / (1.0 + excess / BULK_LATERAL_WORK_HEADROOM_WATTS);
    }

    static double treadScrubHeat(double frictionWork, double wheelSurfaceSpeed, double roadSpeed) {
        // Rotation renews the contact patch. Friction at a stationary patch is local
        // and is excluded from the circumference-average temperature.
        double rotation = Math.abs(wheelSurfaceSpeed);
        double renewal = rotation / Math.max(0.75, Math.max(rotation, roadSpeed));
        return TYRE_FRICTION_HEAT_SHARE * frictionWork * renewal;
    }

    static double frontSteeringHeatWork(double lateralWork, double slipAngle, double tread, double workingMin) {
        // Cold front rubber needs more scrub work to warm during a weave. Fade the
        // extra contribution as the tread reaches its working range or starts sliding hard.
        double coldBoost = FRONT_STEERING_COLD_GAIN * severity(workingMin - tread, 10.0);
        return (FRONT_STEERING_BASE_GAIN + coldBoost) * lateralWork * (1.0 - smoothSeverity(Math.abs(slipAngle) - Math.toRadians(8.0),
            Math.toRadians(10.0)));
    }

    static double steeringSweepHeatFraction(double steeringRate, double tread, double workingMin) {
        double sweep = smoothSeverity(Math.abs(steeringRate) - Math.toRadians(3.0), Math.toRadians(9.0));
        return 0.95 * sweep * smoothSeverity(workingMin - tread, 16.0);
    }

    static double steeringSweepWork(double lateralForce, double lateralSlipSpeed, double scrubWork, double slipAngle,
                                    double chassisSlide, double heatFraction) {
        double moderateSlip = 1.0 - smoothSeverity(Math.abs(slipAngle) - Math.toRadians(8.0), Math.toRadians(10.0));
        // Repeated steering bends the tread blocks. Use work left over after the regular scrub
        // and its existing cold-front allowance have been accounted for.
        double scrubWithMaxAllowance = scrubWork * (1.0 + FRONT_STEERING_BASE_GAIN + FRONT_STEERING_COLD_GAIN);
        double availableWork = Math.max(0.0, -lateralForce * lateralSlipSpeed - scrubWithMaxAllowance);
        return availableWork * heatFraction * moderateSlip * (1.0 - chassisSlide);
    }

    static double damagingScrub(double contactWork) {
        return severity(contactWork - 1_200.0, 53_800.0);
    }

    static double corneringScrubScale(double slipAngle) {
        return 0.35 + 0.65 * severity(Math.abs(slipAngle) - 0.045, 0.135);
    }

    static double deformationHeat(double longitudinalForce, double lateralForce, double load,
                                  double rollingSpeed, double slipAngle, double longitudinalScrubPower) {
        double normalizedLong = longitudinalForce / Math.max(1.0, load);
        double normalizedLat = lateralForce / Math.max(1.0, load);
        double strain = Math.min(5.0, 0.8 * normalizedLong * normalizedLong + normalizedLat * normalizedLat);
        double lateralSliding = severity(Math.abs(slipAngle) - 0.045, 0.215);
        double sliding = Math.max(lateralSliding * lateralSliding,
            longitudinalScrubPower / Math.max(1.0, load * rollingSpeed * 0.65));
        // Repeated loaded flex scales with rolling revolutions per second.
        double flexLoss = Math.min(0.016 * strain, FLEX_LOSS_AT_SATURATION);
        return flexLoss * load * rollingSpeed * (1.0 - Math.clamp(sliding, 0.0, 1.0));
    }

    static double brakeHeat(double frictionBrakeForce, double wheelSurfaceSpeed) {
        return BRAKE_TO_CARCASS_HEAT_SHARE * frictionBrakeForce * Math.abs(wheelSurfaceSpeed);
    }

    static double grip(double treadGrip, double carcassGrip, double grain, double blister, double contamination) {
        return (0.60 * Math.min(treadGrip, carcassGrip) + 0.20 * (treadGrip + carcassGrip))
            * (1.0 - 0.17 * grain - MAX_BLISTER_GRIP_LOSS * blister - 0.025 * contamination);
    }

    static double treadWearGripFactor(double wearPercent) {
        return 1.0 - Math.clamp(wearPercent, 0.0, 100.0) / 180.0;
    }

    static double permanentGripLoss(double wearPercent, double blister) {
        return 1.0 - treadWearGripFactor(wearPercent)
            * (1.0 - MAX_BLISTER_GRIP_LOSS * Math.clamp(blister, 0.0, 1.0));
    }

    static double displayedPermanentWear(double wearPercent, double blister) {
        double treadWear = Math.clamp(wearPercent, 0.0, 100.0);
        double severity = Math.clamp(blister, 0.0, 1.0);
        // Apply blister damage to the remaining life, with a gradual contribution at light severity.
        return treadWear + (100.0 - treadWear) * MAX_BLISTER_GRIP_LOSS * severity * severity;
    }

    static double grain(double current, double tread, double carcass, double workingMin, double scrub, double dt) {
        return grain(current, tread, carcass, workingMin, workingMin, scrub, dt);
    }

    static double grain(double current, double tread, double carcass, double treadMin, double carcassMin,
                        double scrub, double dt) {
        double cold = severity(Math.max(treadMin - tread, carcassMin - carcass), 30.0);
        double mismatch = severity(Math.abs(tread - carcass) - 10.0, 36.0);
        double recovery = (1.0 - cold) * (1.0 - mismatch) * 0.015;
        return Math.clamp(current + (0.09 * cold * scrub * (1.0 + mismatch) - recovery) * dt, 0.0, 1.0);
    }

    static double blister(double current, double tread, double carcass, double workingMax, double scrub, double dt) {
        return blisterAtThreshold(current, tread, carcass, workingMax + 3.0, scrub, dt);
    }

    static double blisterAtThreshold(double current, double tread, double carcass, double threshold, double scrub, double dt) {
        // Approximate the temperature below the tread surface with the two available thermal layers.
        // A brief surface spike over a cooler tyre contributes less to permanent blister damage.
        double subsurface = Math.min(tread, (tread + carcass) * 0.5);
        double hot = severity(subsurface - threshold, 24.0);
        return Math.clamp(current + 0.075 * hot * hot * scrub * dt, 0.0, 1.0);
    }

    static double contamination(double current, double speed, double rollingSpeed, boolean trackSurface,
                                double grain, double blister, double scrub, double burnoutScrub, double dt) {
        double pickup = severity(speed, 30.0) * (trackSurface ? 0.001 : 0.05) * (1.0 + grain + blister);
        double cleaning = trackSurface
            ? current * (rollingSpeed / PICKUP_CLEARING_DISTANCE_METERS + 0.14 * scrub) + 1.25 * burnoutScrub
            : 0.0;
        return Math.clamp(current + (pickup - cleaning) * dt, 0.0, 1.0);
    }

    static double wearMultiplier(double tread, double carcass, double grain, double blister) {
        return 1.0 + 0.75 * severity(Math.abs(tread - carcass) - 10.0, 40.0) + 0.85 * grain + 1.20 * blister;
    }

    static double severity(double value, double span) {
        return Math.clamp(value / span, 0.0, 1.0);
    }
}
