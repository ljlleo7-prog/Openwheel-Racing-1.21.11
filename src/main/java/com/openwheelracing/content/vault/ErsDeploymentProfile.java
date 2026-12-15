package com.openwheelracing.content.vault;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import java.util.Arrays;

/**
 * Per-driver, per-track ERS deployment profile and team R&D physics/capability modifiers
 * fetched from the Race Monitor bridge (/api/game/ers-profile).
 */
public final class ErsDeploymentProfile {
    public static final int MAX_ZONES = 16;
    public static final double MIN_SEPARATION_METERS = 25.0;
    public static final double NORMAL_MAX_DEPLOY_WATTS = 300_000.0;
    public static final double OVERTAKE_MAX_DEPLOY_WATTS = 350_000.0;
    public static final double MAX_HARVEST_WATTS = 350_000.0;

    /**
     * Enforces final regulation output/harvest caps:
     * [-350 kW, +300 kW] in normal running, expanding to [-350 kW, +350 kW] in Overtake Mode.
     */
    public static double clampFinalOutputWatts(double rawWatts, boolean overtakeActive) {
        double maxDeploy = overtakeActive ? OVERTAKE_MAX_DEPLOY_WATTS : NORMAL_MAX_DEPLOY_WATTS;
        return Math.clamp(rawWatts, -MAX_HARVEST_WATTS, maxDeploy);
    }

    public static final ErsDeploymentProfile NONE = new ErsDeploymentProfile(
        false, 0.0, new double[0], new ZoneStrategy[0],
        false, false, false, 1.0, 1.0,
        RdPhysicsModifiers.NEUTRAL,
        RdReliability.NEUTRAL
    );

    public record ModeCurve(double maxKw, double rampStartKmh, double rampEndKmh, double rampEndKw,
                            double timeRampSec, double timeRampEndKw) {
        public ModeCurve(double maxKw, double rampStartKmh, double rampEndKmh, double rampEndKw) {
            this(maxKw, rampStartKmh, rampEndKmh, rampEndKw, 0.0, maxKw);
        }

        /**
         * Evaluates the speed-linear curve ramp at the given speed (km/h).
         * Baseline/initial ERS already includes default speed ramp settings.
         */
        public double powerWattsAtSpeed(double speedKmh, boolean applySpeedRamp) {
            if (!applySpeedRamp || rampEndKmh <= rampStartKmh) {
                return maxKw * 1000.0;
            }
            if (speedKmh <= rampStartKmh) return maxKw * 1000.0;
            if (speedKmh >= rampEndKmh) return rampEndKw * 1000.0;
            double t = (speedKmh - rampStartKmh) / (rampEndKmh - rampStartKmh);
            return (maxKw + (rampEndKw - maxKw) * t) * 1000.0;
        }

        /**
         * Evaluates combined speed-linear ramp and (if unlocked via R&D) time-linear ramp.
         */
        public double powerWattsAtSpeedAndTime(double speedKmh, double elapsedDeploySec, boolean timeRampUnlocked) {
            double speedWatts = powerWattsAtSpeed(speedKmh, true);
            if (!timeRampUnlocked || timeRampSec <= 0.01) {
                return speedWatts;
            }
            double t = Math.clamp(elapsedDeploySec / timeRampSec, 0.0, 1.0);
            double timeWatts = (maxKw + (timeRampEndKw - maxKw) * t) * 1000.0;
            return maxKw >= 0.0 ? Math.min(speedWatts, timeWatts) : Math.max(speedWatts, timeWatts);
        }
    }

    public record ZoneStrategy(ModeCurve harvest, ModeCurve balanced, ModeCurve attack) {
        public ModeCurve forMode(int ersMode) {
            return switch (ersMode) {
                case OpenwheelCarEntity.ERS_MODE_HARVEST -> harvest;
                case OpenwheelCarEntity.ERS_MODE_ATTACK -> attack;
                default -> balanced;
            };
        }
    }

    public record RdPhysicsModifiers(
        boolean hasRdSpec,
        double downforceMult,
        double dragMult,
        double brakeForceMult,
        double tyreWearMult,
        double massDeltaKg,
        double yawInertiaMult,
        double aeroBalanceShift,
        double floorInstabilityFraction,
        double steeringScrubHeatMult,
        double countersteerCenteringMult
    ) {
        public RdPhysicsModifiers(
            double downforceMult, double dragMult, double brakeForceMult, double tyreWearMult,
            double massDeltaKg, double yawInertiaMult, double aeroBalanceShift,
            double floorInstabilityFraction, double steeringScrubHeatMult, double countersteerCenteringMult
        ) {
            this(true, downforceMult, dragMult, brakeForceMult, tyreWearMult,
                massDeltaKg, yawInertiaMult, aeroBalanceShift, floorInstabilityFraction,
                steeringScrubHeatMult, countersteerCenteringMult);
        }

        public static final RdPhysicsModifiers NEUTRAL = new RdPhysicsModifiers(false, 1.0, 1.0, 1.0, 1.0, 0.0, 1.0, 0.0, 0.0, 1.0, 1.0);

        /**
         * Unbalanced front-wing outwash vs underfloor wake tolerance causes aerodynamic suction loss
         * during high-speed cornering (>180 km/h, >1.2G lateral load).
         */
        public double highSpeedCornerDownforceScale(double speedKmh, double lateralG) {
            if (floorInstabilityFraction <= 1e-6) return 1.0;
            double speedBlend = Math.clamp((speedKmh - 180.0) / 120.0, 0.0, 1.0);
            double latBlend = Math.clamp((Math.abs(lateralG) - 1.2) / 2.0, 0.0, 1.0);
            return 1.0 - floorInstabilityFraction * speedBlend * latBlend;
        }
    }

    public record RdReliability(
        double overallPct,
        double chassisPct,
        double puPct,
        double electronicsPct,
        double crashDamageMult,
        double wearRateMult
    ) {
        public static final RdReliability NEUTRAL = new RdReliability(100.0, 100.0, 100.0, 100.0, 1.0, 1.0);

        public double ersElectronicsFactor(double engineDamagePercent) {
            if (electronicsPct >= 80.0 || engineDamagePercent <= 40.0) return 1.0;
            double severity = Math.clamp((80.0 - electronicsPct) / 20.0, 0.0, 1.0)
                * Math.clamp((engineDamagePercent - 40.0) / 60.0, 0.0, 1.0);
            return 1.0 - 0.12 * severity;
        }

        /**
         * Gradual mechanical/thermal PU wear per physics tick (20 Hz) under sustained redline/Attack load
         * when PU reliability drops below 95%. Returns 0.0 for stock/reliable PUs (>= 95%).
         */
        public double engineThermalWearPerTick(double throttle, double rpmFraction, int ersMode) {
            if (puPct >= 95.0 || throttle <= 0.85 || rpmFraction <= 0.88) return 0.0;
            double deficit = (95.0 - puPct) / 35.0; // 0..1 across 95%..60%
            double modeFactor = ersMode == OpenwheelCarEntity.ERS_MODE_ATTACK ? 1.45 : 1.0;
            double loadFactor = Math.clamp((rpmFraction - 0.88) / 0.12, 0.15, 1.0);
            return 0.00075 * deficit * wearRateMult * modeFactor * loadFactor;
        }
    }

    private final boolean hasProfile;
    private final double surveyDistanceM;
    private final double[] splitters;
    private final ZoneStrategy[] zones;
    private final boolean speedRampUnlocked;
    private final boolean perModeUnlocked;
    private final boolean timeRampUnlocked;
    private final double deployEfficiencyMult;
    private final double harvestEfficiencyMult;
    private final RdPhysicsModifiers rdPhysics;
    private final RdReliability rdReliability;
    private final String syncJson;

    public ErsDeploymentProfile(
        boolean hasProfile,
        double surveyDistanceM,
        double[] splitters,
        ZoneStrategy[] zones,
        boolean speedRampUnlocked,
        boolean perModeUnlocked,
        boolean timeRampUnlocked,
        double deployEfficiencyMult,
        double harvestEfficiencyMult,
        RdPhysicsModifiers rdPhysics,
        RdReliability rdReliability
    ) {
        this(hasProfile, surveyDistanceM, splitters, zones, speedRampUnlocked, perModeUnlocked, timeRampUnlocked,
            deployEfficiencyMult, harvestEfficiencyMult, rdPhysics, rdReliability, "");
    }

    private ErsDeploymentProfile(
        boolean hasProfile,
        double surveyDistanceM,
        double[] splitters,
        ZoneStrategy[] zones,
        boolean speedRampUnlocked,
        boolean perModeUnlocked,
        boolean timeRampUnlocked,
        double deployEfficiencyMult,
        double harvestEfficiencyMult,
        RdPhysicsModifiers rdPhysics,
        RdReliability rdReliability,
        String syncJson
    ) {
        this.hasProfile = hasProfile;
        this.surveyDistanceM = surveyDistanceM;
        this.splitters = splitters == null ? new double[0] : Arrays.copyOf(splitters, splitters.length);
        this.zones = zones == null ? new ZoneStrategy[0] : Arrays.copyOf(zones, zones.length);
        this.speedRampUnlocked = speedRampUnlocked;
        this.perModeUnlocked = perModeUnlocked;
        this.timeRampUnlocked = timeRampUnlocked;
        this.deployEfficiencyMult = Math.clamp(deployEfficiencyMult, 0.85, 1.25);
        this.harvestEfficiencyMult = Math.clamp(harvestEfficiencyMult, 0.85, 1.25);
        this.rdPhysics = rdPhysics == null ? RdPhysicsModifiers.NEUTRAL : rdPhysics;
        this.rdReliability = rdReliability == null ? RdReliability.NEUTRAL : rdReliability;
        this.syncJson = syncJson == null ? "" : syncJson;
    }

    /** Compact JSON payload synced from server to client via EntityData for client-authoritative physics parity. */
    public String toSyncJson() { return syncJson; }

    public static ErsDeploymentProfile fromSyncJson(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > 32_768) return NONE;
        try {
            return fromJson(com.google.gson.JsonParser.parseString(raw).getAsJsonObject());
        } catch (RuntimeException ex) {
            return NONE;
        }
    }

    public boolean hasProfile() { return hasProfile && zones.length > 0; }
    public double surveyDistanceM() { return surveyDistanceM; }
    public int zoneCount() { return zones.length; }
    public boolean speedRampUnlocked() { return speedRampUnlocked; }
    public boolean perModeUnlocked() { return perModeUnlocked; }
    public boolean timeRampUnlocked() { return timeRampUnlocked; }
    public double deployEfficiencyMult() { return deployEfficiencyMult; }
    public double harvestEfficiencyMult() { return harvestEfficiencyMult; }
    public RdPhysicsModifiers rdPhysics() { return rdPhysics; }
    public RdReliability rdReliability() { return rdReliability; }

    /**
     * Resolves the 0-based zone index for a given distance along the surveyed track route.
     */
    public int zoneIndexAtDistance(double distanceMeters) {
        if (zones.length <= 1) return 0;
        double d = distanceMeters;
        if (surveyDistanceM > 0.0) {
            d = ((d % surveyDistanceM) + surveyDistanceM) % surveyDistanceM;
        }
        for (int i = 0; i < splitters.length; i++) {
            if (d < splitters[i]) return i;
        }
        return zones.length - 1;
    }

    /**
     * Evaluates the target ERS power in Watts for the given track distance, ERS mode, and vehicle speed.
     * Enforces perModeUnlocked (if false, Harvest and Attack use Zone 0's strategy).
     */
    public double evaluatePowerWatts(double distanceMeters, int ersMode, double speedKmh) {
        return evaluatePowerWatts(distanceMeters, ersMode, speedKmh, 0.0);
    }

    public double evaluatePowerWatts(double distanceMeters, int ersMode, double speedKmh, double elapsedDeploySec) {
        if (!hasProfile()) return 0.0;
        int idx = zoneIndexAtDistance(distanceMeters);
        if (!perModeUnlocked && ersMode != OpenwheelCarEntity.ERS_MODE_BALANCED) {
            idx = 0;
        }
        ZoneStrategy zone = zones[Math.clamp(idx, 0, zones.length - 1)];
        return zone.forMode(ersMode).powerWattsAtSpeedAndTime(speedKmh, elapsedDeploySec, timeRampUnlocked);
    }

    public static ErsDeploymentProfile fromJson(JsonObject json) {
        if (json == null) return NONE;
        boolean hasProfile = json.has("hasProfile") && json.get("hasProfile").getAsBoolean();

        boolean speedRamp = false;
        boolean perMode = false;
        boolean timeRamp = false;
        double deployEff = 1.0;
        double harvestEff = 1.0;
        int maxAllowedZones = 1;
        if (json.has("ersControl") && json.get("ersControl").isJsonObject()) {
            JsonObject ec = json.getAsJsonObject("ersControl");
            speedRamp = !ec.has("speedRampUnlocked") || ec.get("speedRampUnlocked").getAsBoolean();
            perMode = ec.has("perModeUnlocked") && ec.get("perModeUnlocked").getAsBoolean();
            timeRamp = ec.has("timeRampUnlocked") && ec.get("timeRampUnlocked").getAsBoolean();
            if (ec.has("maxZones")) maxAllowedZones = Math.clamp(ec.get("maxZones").getAsInt(), 1, MAX_ZONES);
            if (ec.has("deployEfficiencyPct")) deployEff = 1.0 + Math.clamp(ec.get("deployEfficiencyPct").getAsDouble(), -15.0, 25.0) / 100.0;
            if (ec.has("harvestEfficiencyPct")) harvestEff = 1.0 + Math.clamp(ec.get("harvestEfficiencyPct").getAsDouble(), -15.0, 25.0) / 100.0;
        }

        RdPhysicsModifiers rdPhys = RdPhysicsModifiers.NEUTRAL;
        if (json.has("rdPhysics") && json.get("rdPhysics").isJsonObject()) {
            JsonObject phys = json.getAsJsonObject("rdPhysics");
            double clPct = phys.has("totalClPct") ? Math.clamp(phys.get("totalClPct").getAsDouble(), -20.0, 25.0) : 0.0;
            double cdPct = phys.has("totalCdPct") ? Math.clamp(phys.get("totalCdPct").getAsDouble(), -20.0, 25.0) : 0.0;
            double brkPct = phys.has("brakeForcePct") ? Math.clamp(phys.get("brakeForcePct").getAsDouble(), -10.0, 15.0) : 0.0;
            double wearPct = phys.has("tyreWearPct") ? Math.clamp(phys.get("tyreWearPct").getAsDouble(), -15.0, 15.0) : 0.0;
            double massKg = phys.has("massKg") ? Math.clamp(phys.get("massKg").getAsDouble(), -25.0, 10.0) : 0.0;
            double yawPct = phys.has("yawInertiaPct") ? Math.clamp(phys.get("yawInertiaPct").getAsDouble(), -10.0, 10.0) : 0.0;
            double balShift = phys.has("aeroBalanceShiftPct") ? Math.clamp(phys.get("aeroBalanceShiftPct").getAsDouble(), -6.0, 6.0) / 100.0 : 0.0;
            double floorInstab = phys.has("floorInstabilityPct") ? Math.clamp(phys.get("floorInstabilityPct").getAsDouble(), 0.0, 18.0) / 100.0 : 0.0;
            double steerPrecPct = phys.has("steerRespPct") ? Math.clamp(phys.get("steerRespPct").getAsDouble(), -6.0, 10.0) : 0.0;
            double scrubHeatMult = Math.clamp(1.0 - steerPrecPct * 0.015, 0.80, 1.12);
            double centeringMult = Math.clamp(1.0 + steerPrecPct * 0.012, 0.90, 1.15);
            boolean hasRdSpec = phys.has("hasRdSpec")
                ? phys.get("hasRdSpec").getAsBoolean()
                : (Math.abs(clPct) > 1e-6 || Math.abs(cdPct) > 1e-6 || Math.abs(brkPct) > 1e-6
                    || Math.abs(wearPct) > 1e-6 || Math.abs(massKg) > 1e-6 || Math.abs(yawPct) > 1e-6
                    || Math.abs(balShift) > 1e-6 || floorInstab > 1e-6 || Math.abs(steerPrecPct) > 1e-6);
            rdPhys = new RdPhysicsModifiers(
                hasRdSpec,
                1.0 + clPct / 100.0, 1.0 + cdPct / 100.0, 1.0 + brkPct / 100.0, 1.0 + wearPct / 100.0,
                massKg, 1.0 + yawPct / 100.0, balShift, floorInstab, scrubHeatMult, centeringMult
            );
        }

        RdReliability rdRel = RdReliability.NEUTRAL;
        if (json.has("rdReliability") && json.get("rdReliability").isJsonObject()) {
            JsonObject rel = json.getAsJsonObject("rdReliability");
            double ov = rel.has("overallPct") ? Math.clamp(rel.get("overallPct").getAsDouble(), 60.0, 115.0) : 100.0;
            double ch = rel.has("chassisPct") ? Math.clamp(rel.get("chassisPct").getAsDouble(), 60.0, 115.0) : 100.0;
            double pu = rel.has("puPct") ? Math.clamp(rel.get("puPct").getAsDouble(), 60.0, 115.0) : 100.0;
            double ec = rel.has("electronicsPct") ? Math.clamp(rel.get("electronicsPct").getAsDouble(), 60.0, 115.0) : 100.0;
            double dmg = rel.has("crashDamageMult") ? Math.clamp(rel.get("crashDamageMult").getAsDouble(), 0.80, 1.35) : 1.0;
            double wear = rel.has("wearRateMult") ? Math.clamp(rel.get("wearRateMult").getAsDouble(), 0.70, 1.65) : 1.0;
            rdRel = new RdReliability(ov, ch, pu, ec, dmg, wear);
        }

        String rawSync = json.toString();
        if (rawSync.length() > 32_768) rawSync = "";

        if (!hasProfile) {
            return new ErsDeploymentProfile(false, 0.0, new double[0], new ZoneStrategy[0],
                speedRamp, perMode, timeRamp, deployEff, harvestEff, rdPhys, rdRel, rawSync);
        }

        double surveyDist = json.has("surveyDistanceM") ? Math.clamp(json.get("surveyDistanceM").getAsDouble(), 100.0, 50000.0) : 4000.0;
        JsonArray rawSplitters = json.has("splitters") && json.get("splitters").isJsonArray() ? json.getAsJsonArray("splitters") : new JsonArray();
        JsonArray rawZones = json.has("zones") && json.get("zones").isJsonArray() ? json.getAsJsonArray("zones") : new JsonArray();

        int maxSplitters = Math.min(MAX_ZONES - 1, Math.max(0, maxAllowedZones - 1));
        int splitterCount = Math.min(rawSplitters.size(), maxSplitters);
        double[] validSplitters = new double[splitterCount];
        int validCount = 0;
        double prev = 0.0;
        for (int i = 0; i < splitterCount; i++) {
            double s = rawSplitters.get(i).getAsDouble();
            if (s - prev >= MIN_SEPARATION_METERS - 1e-6 && surveyDist - s >= MIN_SEPARATION_METERS - 1e-6) {
                validSplitters[validCount++] = s;
                prev = s;
            }
        }
        double[] splitters = Arrays.copyOf(validSplitters, validCount);
        int zoneCount = splitters.length + 1;
        ZoneStrategy[] zones = new ZoneStrategy[zoneCount];
        for (int i = 0; i < zoneCount; i++) {
            JsonObject z = i < rawZones.size() && rawZones.get(i).isJsonObject() ? rawZones.get(i).getAsJsonObject() : new JsonObject();
            zones[i] = new ZoneStrategy(
                parseCurve(z, "harvest", -100, 270, 330, -250, -500, 500),
                parseCurve(z, "balanced", 220, 270, 325, 0, -500, 500),
                parseCurve(z, "attack", 350, 310, 355, 260, -500, 500)
            );
        }
        return new ErsDeploymentProfile(true, surveyDist, splitters, zones, speedRamp, perMode, timeRamp, deployEff, harvestEff, rdPhys, rdRel, rawSync);
    }

    private static ModeCurve parseCurve(JsonObject zone, String key, double defMax, double defStart, double defEnd, double defEndKw, double minKw, double maxKw) {
        if (!zone.has(key) || !zone.get(key).isJsonObject()) {
            return new ModeCurve(defMax, defStart, defEnd, defEndKw, 0.0, defMax);
        }
        JsonObject c = zone.getAsJsonObject(key);
        double mk = c.has("maxKw") ? Math.clamp(c.get("maxKw").getAsDouble(), minKw, maxKw) : defMax;
        double sk = c.has("rampStartKmh") ? Math.clamp(c.get("rampStartKmh").getAsDouble(), 100.0, 380.0) : defStart;
        double ek = c.has("rampEndKmh") ? Math.clamp(c.get("rampEndKmh").getAsDouble(), sk + 10.0, 400.0) : Math.max(sk + 10.0, defEnd);
        double ekw = c.has("rampEndKw") ? Math.clamp(c.get("rampEndKw").getAsDouble(), minKw, maxKw) : defEndKw;
        double trSec = c.has("timeRampSec") ? Math.clamp(c.get("timeRampSec").getAsDouble(), 0.0, 15.0) : 0.0;
        double trEnd = c.has("timeRampEndKw") ? Math.clamp(c.get("timeRampEndKw").getAsDouble(), minKw, maxKw) : mk;
        return new ModeCurve(mk, sk, ek, ekw, trSec, trEnd);
    }
}
