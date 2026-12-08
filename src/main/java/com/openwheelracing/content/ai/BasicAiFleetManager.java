package com.openwheelracing.content.ai;

import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.content.entity.VehiclePhysicsPreset;
import com.openwheelracing.content.entity.VehiclePhysicsPresetState;
import com.openwheelracing.content.car.CarComponentDamage;
import com.openwheelracing.content.car.PrototypeCarSetup;
import com.openwheelracing.content.race.OWRRaceControlState;
import com.openwheelracing.content.race.OWRLapProfiles;
import com.openwheelracing.content.race.OWRGrandPrixRegistry;
import com.openwheelracing.content.race.weekend.GrandPrixWeekend;
import com.openwheelracing.content.race.session.RaceSessionState;
import com.openwheelracing.content.track.TrackDefinition;
import com.openwheelracing.content.track.TrackDefinitionsData;
import com.openwheelracing.content.track.survey.SurveyRoute;
import com.openwheelracing.content.track.survey.SurveyRouteGeometry;
import com.openwheelracing.content.track.survey.SurveyRouteLocalizer;
import com.openwheelracing.content.track.survey.SurveyRouteModel;
import com.openwheelracing.content.track.survey.TrackSurveyData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class BasicAiFleetManager {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final Map<UUID, Long> LAST_DIAGNOSTIC_TICK = new HashMap<>();
    private static final Map<UUID, BasicAiCarController> CONTROLLERS = new HashMap<>();
    private static final Map<UUID, AiRaceProcedure> PROCEDURES = new HashMap<>();
    private static final Map<UUID, AiRaceProcedure.State> PROCEDURE_STATES = new HashMap<>();
    private static final Map<UUID, AiGridNavigator> GRID_NAVIGATORS = new HashMap<>();
    private static final Set<UUID> STOPPING = new HashSet<>();
    private static final Map<UUID, BasicAiDriveCommand> PREPARED_COMMANDS = new HashMap<>();
    private static final Map<UUID, GripCache> GRIP_CACHE = new HashMap<>();
    private static final Map<UUID, PlanCache> PLAN_CACHE = new HashMap<>();
    private static final Map<UUID, AiGripCalibration> CALIBRATIONS = new HashMap<>();
    private static final Map<UUID, LapTrialState> LAP_TRIALS = new HashMap<>();
    private static final Map<DriverRouteKey, LineCache> LINE_CACHE = new HashMap<>();
    private static final Map<UUID, Long> LOW_SPEED_SINCE = new HashMap<>();
    private static final Map<UUID, Long> LAST_RECORDED_LAP = new HashMap<>();
    private static final Map<UUID, com.openwheelracing.content.race.LapProfileCollector> AI_LAP_COLLECTORS = new HashMap<>();
    private static final Map<UUID, Long> AI_LAP_STARTED_AT = new HashMap<>();
    private static BasicAiTrafficMode modeOverride = BasicAiTrafficMode.AUTO;
    private static double calibrationStepPercent = 2.5;
    private static boolean calibrationRandomSteps;
    private static UUID cachedRouteId;
    private static int cachedSurveyRevision = Integer.MIN_VALUE;
    private static SurveyRouteModel cachedRouteModel;
    private static long preparedTick = Long.MIN_VALUE;
    private static String preparedDimension = "";

    private BasicAiFleetManager() {
    }

    public static void prepareCarTick(OpenwheelCarEntity car) {
        if (!(car.level() instanceof ServerLevel level) || !car.isBasicAiOwned()) {
            return;
        }
        prepareLevel(level);
        BasicAiDriveCommand prepared = PREPARED_COMMANDS.get(car.getUUID());
        if (prepared != null) {
            car.applyAutonomousDriveInput(prepared);
        } else if (car.isAutonomousControlEnabled()) {
            car.applyAutonomousDriveInput(new BasicAiDriveCommand(0.0f, 1.0f, 0.0f));
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!event.hasTime()) {
            return;
        }
        MinecraftServer server = event.getServer();
        for (ServerLevel level : server.getAllLevels()) {
            refreshTickets(level);
        }
    }

    private static void refreshTickets(ServerLevel level) {
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof OpenwheelCarEntity car)) {
                continue;
            }
            if (!car.isBasicAiOwned() || !car.isAutonomousControlEnabled()) {
                continue;
            }
            Optional<TrackDefinition> active = TrackDefinitionsData.get(level).activeTrack(level.dimension().identifier().toString());
            if (active.isEmpty()) {
                continue;
            }
            Optional<SurveyRoute> route = TrackSurveyData.get(level).get(active.get().trackId());
            if (route.isEmpty()) {
                continue;
            }
            BasicAiCarController controller = CONTROLLERS.get(car.getUUID());
            BasicAiStatus status = controller == null ? null : controller.status();
            if (status != null && status.running()) {
                BasicAiFleetChunkTickets.acquire(level, car, route.get().toModel(), status.routeDistance());
            } else {
                SurveyRouteModel model = route.get().toModel();
                SurveyRouteLocalizer.Result location = SurveyRouteLocalizer.locate(model, point(car), heading(car), new SurveyRouteLocalizer.State());
                double distance = location.best().map(SurveyRouteGeometry.Candidate::distanceAlongRoute).orElse(0.0);
                BasicAiFleetChunkTickets.acquire(level, car, model, distance);
            }
        }
    }
    public static void clearAll() {
        CONTROLLERS.clear();
        LAST_DIAGNOSTIC_TICK.clear();
        PROCEDURES.clear();
        PROCEDURE_STATES.clear();
        GRID_NAVIGATORS.clear();
        STOPPING.clear();
        PREPARED_COMMANDS.clear();
        LINE_CACHE.clear();
        GRIP_CACHE.clear();
        PLAN_CACHE.clear();
        CALIBRATIONS.clear();
        LAP_TRIALS.clear();
        LOW_SPEED_SINCE.clear();
        LAST_RECORDED_LAP.clear();
        AI_LAP_COLLECTORS.clear();
        AI_LAP_STARTED_AT.clear();
        modeOverride = BasicAiTrafficMode.AUTO;
        cachedRouteId = null;
        cachedRouteModel = null;
        BasicAiFleetChunkTickets.releaseAll();
        invalidatePreparedTick();
    }

    public static void clearTrainingRuntime() {
        LOW_SPEED_SINCE.clear();
        AI_LAP_COLLECTORS.clear();
        AI_LAP_STARTED_AT.clear();
    }

    public static BasicAiTrafficMode mode(ServerLevel level) {
        return BasicAiTrafficMode.resolve(modeOverride, OWRRaceControlState.get(level).getGlobalFlag());
    }

    public static void setModeOverride(BasicAiTrafficMode mode) {
        modeOverride = mode == null ? BasicAiTrafficMode.AUTO : mode;
        invalidatePreparedTick();
    }

    public static BasicAiTrafficMode modeOverride() {
        return modeOverride;
    }

    public static int start(ServerLevel level, UUID trackId) {
        Optional<SurveyRoute> storedRoute = TrackSurveyData.get(level).get(trackId);
        if (storedRoute.isEmpty()) {
            return 0;
        }
        SurveyRouteModel route = storedRoute.get().toModel();
        int started = 0;
        LOGGER.info("OWR AI controller=terrain-feedback-v2 arming track={}", trackId);
        for (OpenwheelCarEntity car : ownedCars(level, trackId)) {
            if (car.getControllingPassenger() != null) {
                continue;
            }
            SurveyRouteLocalizer.Result location = SurveyRouteLocalizer.locate(route, point(car), heading(car), new SurveyRouteLocalizer.State());
            double routeDistance = location.best().map(SurveyRouteGeometry.Candidate::distanceAlongRoute).orElse(0.0);
            if (!BasicAiFleetChunkTickets.acquire(level, car, route, routeDistance)) {
                continue;
            }
            STOPPING.remove(car.getUUID());
            PROCEDURES.put(car.getUUID(), new AiRaceProcedure());
            PROCEDURE_STATES.remove(car.getUUID());
            GRID_NAVIGATORS.remove(car.getUUID());
            car.resetSessionLapTiming();
            CONTROLLERS.computeIfAbsent(car.getUUID(), ignored -> new BasicAiCarController()).resetLocalization();
            prepareAiCarDefaults(car);
            car.resetAiDrivetrain();
            car.setAutonomousControlEnabled(true);
            started++;
        }
        invalidatePreparedTick();
        return started;
    }

    public static int stop(ServerLevel level, UUID trackId) {
        int stopped = 0;
        for (OpenwheelCarEntity car : ownedCars(level, trackId)) {
            if (car.isAutonomousControlEnabled()) {
                STOPPING.add(car.getUUID());
                BasicAiFleetChunkTickets.release(car);
                stopped++;
            }
        }
        invalidatePreparedTick();
        return stopped;
    }

    public static int despawn(ServerLevel level, UUID trackId) {
        List<OpenwheelCarEntity> cars = ownedCars(level, trackId);
        for (OpenwheelCarEntity car : cars) {
            CONTROLLERS.remove(car.getUUID());
            LAST_DIAGNOSTIC_TICK.remove(car.getUUID());
            PROCEDURES.remove(car.getUUID());
            PROCEDURE_STATES.remove(car.getUUID());
            GRID_NAVIGATORS.remove(car.getUUID());
            STOPPING.remove(car.getUUID());
            PREPARED_COMMANDS.remove(car.getUUID());
            BasicAiFleetChunkTickets.release(car);
            car.discard();
        }
        invalidatePreparedTick();
        return cars.size();
    }

    public static List<BasicAiStatus> statuses(ServerLevel level, UUID trackId) {
        prepareLevel(level);
        List<BasicAiStatus> statuses = new ArrayList<>();
        for (OpenwheelCarEntity car : ownedCars(level, trackId)) {
            BasicAiDriverIdentity identity = car.getBasicAiIdentity().orElseThrow();
            BasicAiCarController controller = CONTROLLERS.get(car.getUUID());
            BasicAiStatus status = controller == null ? null : controller.status();
            if (status == null || !car.isAutonomousControlEnabled()) {
                String reason = STOPPING.contains(car.getUUID()) ? "stopping" : "stopped";
                status = BasicAiStatus.stopped(identity, car.getId(), car.getSpeedKmh(), reason);
            }
            statuses.add(status);
        }
        return statuses;
    }

    public static List<RacingLineTrace> currentLineTraces(ServerLevel level, UUID trackId) {
        List<RacingLineTrace> traces = new ArrayList<>();
        for (OpenwheelCarEntity car : ownedCars(level, trackId)) {
            BasicAiDriverIdentity identity = car.getBasicAiIdentity().orElse(null);
            if (identity == null) continue;
            com.openwheelracing.content.race.LapProfileCollector collector = AI_LAP_COLLECTORS.get(identity.driverId());
            if (collector == null) continue;
            List<com.openwheelracing.content.race.LapProfileCollector.TracePoint> points = collector.tracePoints();
            if (points.size() >= 2) traces.add(new RacingLineTrace(identity.driverId(), identity.displayName(), false, points));
        }
        return List.copyOf(traces);
    }

    public static List<RacingLineTrace> plannedLineTraces(ServerLevel level, UUID trackId) {
        List<RacingLineTrace> traces = new ArrayList<>();
        for (OpenwheelCarEntity car : ownedCars(level, trackId)) {
            BasicAiDriverIdentity identity = car.getBasicAiIdentity().orElse(null);
            PlanCache cached = PLAN_CACHE.get(car.getUUID());
            if (identity == null || cached == null) continue;
            List<com.openwheelracing.content.race.LapProfileCollector.TracePoint> points = cached.plan().samples().stream()
                .map(sample -> new com.openwheelracing.content.race.LapProfileCollector.TracePoint(
                    sample.position().x(), sample.position().y(), sample.position().z())).toList();
            traces.add(new RacingLineTrace(identity.driverId(), identity.displayName(), true, points));
        }
        return List.copyOf(traces);
    }

    public static List<RacingLineTrace> playerBestLineTrace(ServerLevel level, UUID trackId, UUID playerId) {
        Optional<SurveyRoute> stored = TrackSurveyData.get(level).get(trackId);
        if (stored.isEmpty()) return List.of();
        SurveyRouteModel route = stored.get().toModel();
        OWRLapProfiles.BestLapProfile profile = OWRLapProfiles.get(level).recordedLine(trackId, route.routeId(), playerId).orElse(null);
        if (profile == null || profile.origin() != OWRLapProfiles.Origin.PLAYER || !profile.hasRecordedLine()) return List.of();
        int count = Math.max(3, (int) Math.ceil(route.length() / 2.0));
        List<com.openwheelracing.content.race.LapProfileCollector.TracePoint> points = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            double distance = index * route.length() / count;
            SurveyRouteSampler.Sample center = SurveyRouteSampler.sample(route, distance);
            double offset = profile.lateralOffsetMeters(distance);
            points.add(new com.openwheelracing.content.race.LapProfileCollector.TracePoint(
                center.position().x() - Math.sin(center.headingRadians()) * offset,
                center.position().y() + 0.08,
                center.position().z() + Math.cos(center.headingRadians()) * offset));
        }
        return List.of(new RacingLineTrace(playerId, profile.driverName() + " best " + profile.lapMillis() + "ms", true, points));
    }

    public static String calibrationStatus(ServerLevel level, UUID trackId) {
        Optional<SurveyRoute> route = TrackSurveyData.get(level).get(trackId);
        if (route.isEmpty()) return "unavailable (no survey)";
        boolean human = OWRLapProfiles.get(level).fastestValidPlayer(trackId, route.get().routeId(), route.get().length()).isPresent();
        String runtime = CALIBRATIONS.values().stream().findFirst().map(AiGripCalibration::status)
            .orElseGet(() -> String.format(java.util.Locale.ROOT, "not started step_max=%.3f%% mode=%s",
                calibrationStepPercent, calibrationRandomSteps ? "random" : "fixed"));
        return (human ? "player-reference " : "survey-only ") + runtime;
    }

    public static void resetCalibration(UUID trackId) {
        PLAN_CACHE.entrySet().removeIf(entry -> entry.getValue().plan().trackId().equals(trackId));
        CALIBRATIONS.clear();
        LAP_TRIALS.clear();
    }

    public static void setCalibrationStepPercent(double percent) {
        calibrationStepPercent = Math.max(0.0, Math.min(10.0, percent));
        CALIBRATIONS.clear();
        LAP_TRIALS.clear();
    }

    public static void setCalibrationRandomSteps(boolean enabled) {
        calibrationRandomSteps = enabled;
        CALIBRATIONS.clear();
        LAP_TRIALS.clear();
    }

    public static double calibrationStepPercent() { return calibrationStepPercent; }
    public static boolean calibrationRandomSteps() { return calibrationRandomSteps; }

    public static boolean requestPush(OpenwheelCarEntity car) {
        if (car == null || !car.isBasicAiOwned()) return false;
        BasicAiDriverIdentity identity = car.getBasicAiIdentity().orElse(null);
        if (identity == null) return false;
        AiGripCalibration calibration = CALIBRATIONS.computeIfAbsent(identity.driverId(), driverId ->
            new AiGripCalibration(calibrationStepPercent, calibrationRandomSteps,
                driverId.getMostSignificantBits() ^ driverId.getLeastSignificantBits()));
        LAP_TRIALS.remove(identity.driverId());
        return calibration.manualPush();
    }

    public static double calibrationPaceScale(OpenwheelCarEntity car) {
        if (car == null) return 1.0;
        BasicAiDriverIdentity identity = car.getBasicAiIdentity().orElse(null);
        AiGripCalibration calibration = identity == null ? null : CALIBRATIONS.get(identity.driverId());
        return calibration == null ? 1.0 : calibration.paceScale();
    }

    public static String calibrationStatus(OpenwheelCarEntity car) {
        if (car == null) return "unavailable";
        BasicAiDriverIdentity identity = car.getBasicAiIdentity().orElse(null);
        AiGripCalibration calibration = identity == null ? null : CALIBRATIONS.get(identity.driverId());
        return calibration == null ? "not started" : calibration.status();
    }

    public static double learnedLineDistance(ServerLevel level, UUID trackId) {
        Optional<SurveyRoute> route = TrackSurveyData.get(level).get(trackId);
        return route.map(value -> OWRAiTrainingData.get(level).matching(trackId, value.routeId()).stream()
            .mapToDouble(record -> record.prefix().distance()).max().orElse(0.0)).orElse(0.0);
    }

    public static List<RacingLineTrace> learnedLineTraces(ServerLevel level, UUID trackId) {
        Optional<SurveyRoute> stored = TrackSurveyData.get(level).get(trackId);
        if (stored.isEmpty()) return List.of();
        SurveyRoute route = stored.get();
        List<RacingLineTrace> traces = new ArrayList<>();
        for (OWRAiTrainingData.Record record : OWRAiTrainingData.get(level).matching(trackId, route.routeId())) {
            String archetype = record.archetype();
            if (!archetype.startsWith("prototype_default:")) continue;
            UUID driverId;
            try {
                driverId = UUID.fromString(archetype.substring("prototype_default:".length()));
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            BasicAiDriverIdentity identity = ownedCars(level, trackId).stream().map(OpenwheelCarEntity::getBasicAiIdentity)
                .flatMap(Optional::stream).filter(value -> value.driverId().equals(driverId)).findFirst().orElse(null);
            if (identity == null) continue;
            RacingLineTrace trace = prefixTrace(route, identity, record.prefix());
            if (trace != null) traces.add(trace);
        }
        return List.copyOf(traces);
    }

    private static RacingLineTrace prefixTrace(SurveyRoute route, BasicAiDriverIdentity identity, OWRAiTrainingData.Prefix prefix) {
        if (prefix.distance() < 12.0) return null;
        List<com.openwheelracing.content.race.LapProfileCollector.TracePoint> points = new ArrayList<>();
        int count = Math.max(2, (int) Math.ceil(prefix.distance() / Math.max(0.25, prefix.spacing())));
        for (int index = 0; index <= count; index++) {
            double distance = prefix.startDistance() + Math.min(prefix.distance(), index * prefix.spacing());
            SurveyRoute.Node node = route.nodes().get(Math.floorMod((int) Math.floor(distance / route.spacing()), route.nodes().size()));
            double relative = SurveyRouteSampler.forwardDelta(prefix.startDistance(), distance, route.length());
            int sample = Math.min(prefix.offsets().length - 1, Math.max(0, (int) Math.floor(relative / prefix.spacing())));
            if (prefix.observed().length != prefix.offsets().length || prefix.observed()[sample] <= 0) {
                if (points.size() >= 2) break;
                continue;
            }
            double offset = prefix.offsets()[sample] / 100.0;
            double sideX = -Math.sin(node.headingRadians());
            double sideZ = Math.cos(node.headingRadians());
            points.add(new com.openwheelracing.content.race.LapProfileCollector.TracePoint(node.position().x() + sideX * offset,
                node.position().y(), node.position().z() + sideZ * offset));
        }
        return new RacingLineTrace(identity.driverId(), identity.displayName(), false, points);
    }

    public static List<OpenwheelCarEntity> ownedCars(ServerLevel level, UUID trackId) {
        List<OpenwheelCarEntity> cars = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof OpenwheelCarEntity car)) {
                continue;
            }
            Optional<BasicAiDriverIdentity> identity = car.getBasicAiIdentity();
            if (identity.isPresent() && identity.get().trackId().equals(trackId)) {
                cars.add(car);
            }
        }
        cars.sort(carComparator());
        return cars;
    }

    public static Comparator<OpenwheelCarEntity> carComparator() {
        return Comparator
            .comparingInt((OpenwheelCarEntity car) -> car.getBasicAiIdentity().map(BasicAiDriverIdentity::gridIndex).orElse(Integer.MAX_VALUE))
            .thenComparing(OpenwheelCarEntity::getUUID);
    }

    private static void prepareLevel(ServerLevel level) {
        String dimensionId = level.dimension().identifier().toString();
        long tick = level.getGameTime();
        if (preparedTick == tick && preparedDimension.equals(dimensionId)) {
            return;
        }
        preparedTick = tick;
        preparedDimension = dimensionId;
        PREPARED_COMMANDS.clear();

        Optional<TrackDefinition> activeTrack = TrackDefinitionsData.get(level).activeTrack(dimensionId);
        if (activeTrack.isEmpty()) {
            prepareEmergencyStops(level, "NO_ROUTE: no active track");
            return;
        }
        TrackSurveyData surveyData = TrackSurveyData.get(level);
        Optional<SurveyRoute> storedRoute = surveyData.get(activeTrack.get().trackId());
        if (storedRoute.isEmpty()) {
            prepareEmergencyStops(level, "NO_ROUTE: no survey");
            return;
        }
        SurveyRouteModel route = routeModel(storedRoute.get(), surveyData.revision());
        if (route.nodes().size() < 2 || !(route.length() > 0.0)) {
            prepareEmergencyStops(level, "NO_ROUTE: invalid survey");
            return;
        }

        List<CarSnapshot> snapshots = new ArrayList<>();
        for (OpenwheelCarEntity car : ownedCars(level, activeTrack.get().trackId())) {
            BasicAiDriverIdentity identity = car.getBasicAiIdentity().orElseThrow();
            BasicAiCarController controller = CONTROLLERS.computeIfAbsent(car.getUUID(), ignored -> new BasicAiCarController());
            SurveyRouteLocalizer.Result localization = controller.localize(route, point(car), heading(car));
            snapshots.add(new CarSnapshot(car, identity, localization, controller));
        }

        List<BasicAiNearbyAvoidance.Car> traffic = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof OpenwheelCarEntity car && car.participatesInRaceTiming()) {
                traffic.add(new BasicAiNearbyAvoidance.Car(car.getId(), car.getX(), car.getZ(), heading(car), car.getDeltaMovement().x * 20.0, car.getDeltaMovement().z * 20.0));
            }
        }

        var control = OWRRaceControlState.get(level);
        List<GrandPrixWeekend> weekends = OWRGrandPrixRegistry.get(level.getServer()).weekends().stream()
            .filter(value -> value.trackId().equals(activeTrack.get().trackId()) && value.dimensionId().equals(dimensionId)
                && (value.state() == GrandPrixWeekend.EventState.OPEN || value.state() == GrandPrixWeekend.EventState.DRAFT))
            .sorted(Comparator.comparing(value -> value.state() != GrandPrixWeekend.EventState.OPEN)).toList();
        List<TrackDefinition.GridSlot> slots = activeTrack.get().gridSlots().stream()
            .sorted(Comparator.comparingInt(TrackDefinition.GridSlot::index)).toList();
        Map<UUID, Double> formationDistances = new HashMap<>();
        Map<UUID, Double> formationSpeeds = new HashMap<>();
        for (CarSnapshot value : snapshots) formationSpeeds.put(value.identity().driverId(), value.car().getSpeedKmh() / 3.6);
        for (CarSnapshot value : snapshots) value.localization().best()
            .filter(ignored -> value.localization().status() == SurveyRouteLocalizer.Status.TRACKED)
            .ifPresent(location -> formationDistances.put(value.identity().driverId(), location.distanceAlongRoute()));
        for (var player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level || !(player.getVehicle() instanceof OpenwheelCarEntity car)) continue;
            SurveyRouteLocalizer.Result location = SurveyRouteLocalizer.locate(route, point(car), heading(car), new SurveyRouteLocalizer.State());
            formationSpeeds.put(player.getUUID(), car.getSpeedKmh() / 3.6);
            if (location.status() == SurveyRouteLocalizer.Status.TRACKED) location.best()
                .ifPresent(value -> formationDistances.put(player.getUUID(), value.distanceAlongRoute()));
        }
        int gridSearchBudget = 384;
        for (CarSnapshot snapshot : snapshots) {
            OpenwheelCarEntity car = snapshot.car();
            if (STOPPING.contains(car.getUUID())) {
                prepareStop(car, snapshot.identity());
                continue;
            }
            if (!car.isAutonomousControlEnabled()) {
                continue;
            }
            GrandPrixWeekend weekend = weekends.stream().filter(value -> value.state() == GrandPrixWeekend.EventState.OPEN
                || value.entries().stream().anyMatch(entry -> entry.driverId().equals(snapshot.identity().driverId())))
                .findFirst().orElse(null);
            GrandPrixWeekend.SessionView session = weekend == null ? null : weekend.activeSession(tick).orElse(null);
            TrackDefinition.GridSlot slot = null;
            if (session != null) {
                int index = session.grid().indexOf(snapshot.identity().driverId());
                if (index >= 0 && index < slots.size()) slot = slots.get(index);
            } else if (weekend == null) {
                slot = slots.stream().filter(value -> value.index() == snapshot.identity().gridIndex()).findFirst().orElse(null);
            }
            AiGridApproach.Result approach = slot == null ? null : AiGridApproach.evaluate(
                new AiGridApproach.Target(slot.position().x(), slot.position().y(), slot.position().z(), slot.headingRadians()),
                car.getX(), car.getY(), car.getZ(), heading(car), car.getSpeedKmh() / 3.6);
            boolean admitted = weekend == null || weekend.entries().stream().anyMatch(entry ->
                entry.driverId().equals(snapshot.identity().driverId()) && entry.status() == GrandPrixWeekend.EntryStatus.ENTERED);
            if (session != null && session.state() == RaceSessionState.RUNNING
                && !com.openwheelracing.content.race.timing.LiveRaceTimingService.isParticipantCarEligible(
                    level, session.config().sessionId(), snapshot.identity().driverId(), car.getUUID())) admitted = false;
            AiRaceProcedure.Input procedureInput = new AiRaceProcedure.Input(session == null ? route.routeId().getMostSignificantBits() ^ route.routeId().getLeastSignificantBits() : session.config().sessionId(),
                weekend == null ? null : session == null ? RaceSessionState.CONFIGURED : session.state(), admitted,
                control.getStartPhase(), control.getGlobalFlag(), modeOverride,
                snapshot.localization().status() == SurveyRouteLocalizer.Status.TRACKED,
                slot != null, approach != null && approach.ready());
            AiRaceProcedure sporting = PROCEDURES.computeIfAbsent(car.getUUID(), ignored -> new AiRaceProcedure());
            AiRaceProcedure.Decision procedure = sporting.advance(procedureInput);
            AiRaceProcedure.State previousState = PROCEDURE_STATES.put(car.getUUID(), procedure.state());
            if (sporting.epochChanged() || procedure.state() != AiRaceProcedure.State.RETURNING_GRID) GRID_NAVIGATORS.remove(car.getUUID());
            BasicAiTrafficMode trafficMode = procedure.mode();
            if (!procedure.trains()) {
                LAP_TRIALS.remove(snapshot.identity().driverId());
                AI_LAP_COLLECTORS.remove(snapshot.identity().driverId());
                AI_LAP_STARTED_AT.remove(snapshot.identity().driverId());
            }
            if (procedure.holds()) {
                snapshot.controller().resetAccelerationGovernor();
                snapshot.controller().stop(snapshot.identity(), car.getId(), car.getSpeedKmh(), "waiting for director/lights");
                String detail = procedure.state() == AiRaceProcedure.State.FAULT
                    ? slot == null ? "grid assignment missing" : snapshot.localization().reason() : "";
                snapshot.controller().annotateProcedure(procedure.state(), detail);
                PREPARED_COMMANDS.put(car.getUUID(), BasicAiDriveCommand.stopped(0.0f));
                logMotion(car, procedure, BasicAiDriveCommand.stopped(0), 0, detail, tick);
                LOW_SPEED_SINCE.remove(car.getUUID());
                continue;
            }
            if ((procedure.state() == AiRaceProcedure.State.FORMATION || procedure.state() == AiRaceProcedure.State.RACING)
                && (sporting.epochChanged() || previousState != procedure.state() && previousState != AiRaceProcedure.State.CAUTION
                    && previousState != AiRaceProcedure.State.SUSPENDED && previousState != AiRaceProcedure.State.FAULT)) {
                snapshot.controller().beginProcedureLeg(route);
                LAP_TRIALS.remove(snapshot.identity().driverId());
                LOW_SPEED_SINCE.remove(car.getUUID());
            }
            BasicAiNearbyAvoidance.Car subject = new BasicAiNearbyAvoidance.Car(car.getId(), car.getX(), car.getZ(), heading(car),
                car.getDeltaMovement().x * 20.0, car.getDeltaMovement().z * 20.0);
            BasicAiNearbyAvoidance.Decision avoidance = BasicAiNearbyAvoidance.choose(subject, traffic);
            BasicAiGripModel.State grip = gripState(car, tick);
            if (procedure.state() == AiRaceProcedure.State.RETURNING_GRID && slot != null
                && (Math.hypot(slot.position().x() - car.getX(), slot.position().z() - car.getZ()) <= 180.0 || !procedureInput.localized())) {
                AiGridNavigator navigator = GRID_NAVIGATORS.computeIfAbsent(car.getUUID(), ignored -> new AiGridNavigator());
                var target = new AiGridApproach.Target(slot.position().x(), slot.position().y(), slot.position().z(), slot.headingRadians());
                var guidance = navigator.update(target, car.getX(), car.getY(), car.getZ(), heading(car), car.getSpeedKmh() / 3.6,
                    tick, Math.min(64, gridSearchBudget), (px, pz, ph) -> car.isAiPavedPose(px, pz, ph)
                        && BasicAiNearbyAvoidance.parkingPoseClear(new BasicAiNearbyAvoidance.Car(car.getId(), px, pz, ph, 0, 0), traffic));
                gridSearchBudget -= guidance.consumedBudget();
                avoidance = BasicAiNearbyAvoidance.chooseParking(subject, traffic);
                BasicAiDriveCommand parking = BasicAiCarController.speedCommand(car.getSpeedKmh() / 3.6, guidance.speed(), 0.0,
                    guidance.steering(), avoidance, grip);
                parking = snapshot.controller().governAcceleration(parking, car.getSpeedKmh() / 3.6, guidance.speed(), BasicAiTrafficMode.GRID_RETURN, tick);
                PREPARED_COMMANDS.put(car.getUUID(), parking);
                snapshot.controller().stop(snapshot.identity(), car.getId(), car.getSpeedKmh(), "grid navigation");
                snapshot.controller().annotateProcedure(procedure.state(), guidance.searching() ? "searching paved grid path"
                    : guidance.blocked() ? "path blocked; retrying" : "following grid path target=" + Math.round(guidance.speed() * 3.6) + "km/h");
                logMotion(car, procedure, parking, guidance.speed(), guidance.searching() ? "grid-search"
                    : guidance.blocked() ? "grid-blocked" : "grid-path", tick);
                LOW_SPEED_SINCE.remove(car.getUUID());
                continue;
            }
            BasicAiGripModel.State planningGrip = GRIP_CACHE.get(car.getUUID()).planningState();
            AiTrackPlan plan = trackPlan(level, route, car, planningGrip);
            if (procedure.trains()) captureActualPath(level, storedRoute.get(), car, tick);
            double predecessorSpeed = Double.NaN;
            double queueGap = trafficMode.queueing() ? nearestOrderedGap(snapshot, snapshots, route.length()) : Double.POSITIVE_INFINITY;
            if (procedure.state() == AiRaceProcedure.State.FORMATION || procedure.state() == AiRaceProcedure.State.RETURNING_GRID) {
                List<UUID> order = session != null && !session.grid().isEmpty() ? session.grid()
                    : snapshots.stream().filter(value -> value.identity().fleetId().equals(snapshot.identity().fleetId()))
                        .sorted(Comparator.comparingInt(value -> value.identity().gridIndex()))
                        .map(value -> value.identity().driverId()).toList();
                queueGap = AiFormationOrder.gap(snapshot.identity().driverId(), order, formationDistances, route.length());
                int orderIndex = order.indexOf(snapshot.identity().driverId());
                if (orderIndex > 0) predecessorSpeed = formationSpeeds.getOrDefault(order.get(orderIndex - 1), 0.0);
            }
            BasicAiCarController controller = snapshot.controller();
            AiGripCalibration calibration = CALIBRATIONS.computeIfAbsent(snapshot.identity().driverId(), driverId ->
                new AiGripCalibration(calibrationStepPercent, calibrationRandomSteps,
                    driverId.getMostSignificantBits() ^ driverId.getLeastSignificantBits()));
            boolean clearWeave = false;
            boolean clearLane = false;
            if (trafficMode == BasicAiTrafficMode.FORMATION_HEATING) {
                double h = heading(car);
                double c = Math.cos(h), n = Math.sin(h);
                clearLane = car.isAiPavedPose(car.getX(), car.getZ(), h)
                    && car.isAiPavedPose(car.getX() + c * 12.0, car.getZ() + n * 12.0, h);
                clearWeave = car.isAiPavedPose(car.getX() - n * 1.0, car.getZ() + c * 1.0, h)
                    && car.isAiPavedPose(car.getX() + n * 1.0, car.getZ() - c * 1.0, h)
                    && car.isAiPavedPose(car.getX() + c * 12.0 - n, car.getZ() + n * 12.0 + c, h)
                    && car.isAiPavedPose(car.getX() + c * 12.0 + n, car.getZ() + n * 12.0 - c, h);
            }
            controller.setFormationRoadClear(clearWeave);
            controller.setFormationRoadSafe(clearLane);
            BasicAiDriveCommand command = controller.tick(new BasicAiCarController.Input(snapshot.identity(), car.getId(), route, point(car), heading(car),
                car.getSpeedKmh() / 3.6, car.getSpeedKmh() / 3.6, car.getYawRateRadiansPerSecond(), snapshot.localization(),
                avoidance, trafficMode, grip, plan, queueGap, calibration.settings(), predecessorSpeed));
            command = controller.governAcceleration(command, car.getSpeedKmh() / 3.6, controller.lastTargetSpeed(), trafficMode, tick);
            controller.annotateProcedure(procedure.state(), "");
            PREPARED_COMMANDS.put(car.getUUID(), command);
            logMotion(car, procedure, command, controller.lastTargetSpeed(), "gap=" + queueGap + " avoidance=" + avoidance.threat(), tick);
            if (procedure.trains()) updateCalibrationTrial(car, snapshot.identity(), controller, calibration);
            if (!procedure.mayRecover() || queueGap < 8.0) {
                LOW_SPEED_SINCE.remove(car.getUUID());
            } else {
                updateLowSpeedTimer(car, tick);
            }
            if (procedure.mayRecover() && queueGap >= 8.0 && shouldRecover(car, tick)) {
                recover(level, car, activeTrack.get(), tick);
            }
        }
    }

    private static void logMotion(OpenwheelCarEntity car, AiRaceProcedure.Decision procedure, BasicAiDriveCommand command,
                                  double target, String detail, long tick) {
        long previous = LAST_DIAGNOSTIC_TICK.getOrDefault(car.getUUID(), Long.MIN_VALUE);
        if (previous != Long.MIN_VALUE && tick - previous < 100L) return;
        LAST_DIAGNOSTIC_TICK.put(car.getUUID(), tick);
        LOGGER.info("OWR AI motion driver={} state={} mode={} speedKmh={} targetKmh={} throttle={} brake={} gear={} rpm={} pos={},{},{} {}",
            car.getBasicAiIdentity().map(BasicAiDriverIdentity::displayName).orElse("unknown"), procedure.state(), procedure.mode(),
            car.getSpeedKmh(), target * 3.6, command.throttle(), command.brake(), car.getGear(), car.getRpm(),
            car.getX(), car.getY(), car.getZ(), detail);
    }

    private static void prepareStop(OpenwheelCarEntity car, BasicAiDriverIdentity identity) {
        if (car.getSpeedKmh() <= 2.0f) {
            car.clearAutonomousDriveInput();
            car.setAutonomousControlEnabled(false);
            STOPPING.remove(car.getUUID());
            BasicAiCarController controller = CONTROLLERS.get(car.getUUID());
            if (controller != null) {
                controller.stop(identity, car.getId(), car.getSpeedKmh(), "stopped");
            }
            return;
        }
        PREPARED_COMMANDS.put(car.getUUID(), BasicAiDriveCommand.stopped(0.0f));
    }

    private static double nearestOrderedGap(CarSnapshot subject, List<CarSnapshot> snapshots, double routeLength) {
        if (subject.localization().best().isEmpty()) {
            return Double.POSITIVE_INFINITY;
        }
        double from = subject.localization().best().orElseThrow().distanceAlongRoute();
        double nearest = Double.POSITIVE_INFINITY;
        for (CarSnapshot candidate : snapshots) {
            if (candidate == subject || !candidate.identity().fleetId().equals(subject.identity().fleetId()) || candidate.localization().best().isEmpty()) {
                continue;
            }
            double gap = SurveyRouteSampler.forwardDelta(from, candidate.localization().best().orElseThrow().distanceAlongRoute(), routeLength);
            if (gap > 0.1) {
                nearest = Math.min(nearest, gap);
            }
        }
        return nearest;
    }

    private static BasicAiRacingLineProfile racingLine(ServerLevel level, SurveyRouteModel route, BasicAiTrafficMode mode, UUID driverId) {
        if (mode != BasicAiTrafficMode.RACE) return BasicAiRacingLineProfile.empty(route.length(), 1000);
        OWRLapProfiles profiles = OWRLapProfiles.get(level);
        DriverRouteKey cacheKey = new DriverRouteKey(driverId, route.routeId());
        LineCache cached = LINE_CACHE.get(cacheKey);
        OWRAiTrainingData.Record training = trainingState(level, route, driverId);
        int revision = profiles.revision() ^ (int) training.lastUpdate();
        if (cached != null && cached.revision() == revision) return cached.profile();
        int pointCount = Math.min(2000, Math.max(1000, (int) Math.ceil(route.length() / 2.0)));
        BasicAiRacingLineProfile profile;
        OWRAiTrainingData.Prefix prefix = training.prefix();
        if (prefix.distance() > 0.0) {
            profile = BasicAiRacingLineProfile.fromPrefix(route.length(), pointCount, prefix);
        } else {
            profile = BasicAiRacingLineProfile.empty(route.length(), pointCount);
        }
        BasicAiRacingLineProfile explored = profile.withExploration(training.incidents(), route.length());
        LINE_CACHE.put(cacheKey, new LineCache(revision, explored));
        return explored;
    }

    private static AiTrackPlan trackPlan(ServerLevel level, SurveyRouteModel route, OpenwheelCarEntity car, BasicAiGripModel.State grip) {
        OWRLapProfiles profiles = OWRLapProfiles.get(level);
        VehiclePhysicsPreset preset = VehiclePhysicsPresetState.current(level);
        PlanCache cached = PLAN_CACHE.get(car.getUUID());
        if (cached != null && cached.preset() == preset && cached.routeId().equals(route.routeId()) && cached.profileRevision() == profiles.revision()
            && Math.abs(cached.capability().lateralAcceleration(40.0) - grip.lateralAcceleration(40.0)) <= grip.lateralAcceleration(40.0) * 0.08
            && Math.abs(cached.capability().brakeAcceleration(40.0) - grip.brakeAcceleration(40.0)) <= grip.brakeAcceleration(40.0) * 0.08) {
            return cached.plan();
        }
        AiTrackPlan plan = AiTrackPlanCompiler.compile(route, profiles.matching(route.trackId(), route.routeId()), grip);
        PLAN_CACHE.put(car.getUUID(), new PlanCache(route.routeId(), profiles.revision(), preset, grip, plan));
        return plan;
    }

    private static String driverArchetype(UUID driverId) {
        return "prototype_default:" + driverId;
    }

    private static OWRAiTrainingData.Record trainingState(ServerLevel level, SurveyRouteModel route, UUID driverId) {
        return OWRAiTrainingData.get(level).getOrCreate(route.trackId(), route.routeId(), driverArchetype(driverId));
    }

    private static BasicAiGripModel.State gripState(OpenwheelCarEntity car, long tick) {
        VehiclePhysicsPreset preset = VehiclePhysicsPresetState.current(car.level());
        GripCache cached = GRIP_CACHE.get(car.getUUID());
        if (cached != null && cached.preset() == preset && tick < cached.refreshAt()) {
            return cached.state();
        }
        PrototypeCarSetup setup = car.getSetup();
        double worstWheelDamage = Math.max(Math.max(car.getFrontLeftWheelDamagePercent(), car.getFrontRightWheelDamagePercent()),
            Math.max(car.getRearLeftWheelDamagePercent(), car.getRearRightWheelDamagePercent()));
        double frontAero = CarComponentDamage.frontWingAeroMultiplier(car.getFrontEndDamagePercent());
        double rearAero = CarComponentDamage.rearWingAeroMultiplier(car.getRearEndDamagePercent());
        double powerFactor = CarComponentDamage.chassisPowerMultiplier(car.getChassisDamagePercent())
            * CarComponentDamage.enginePowerMultiplier(car.getEngineDamagePercent());
        double dragFactor = CarComponentDamage.chassisDragMultiplier(car.getChassisDamagePercent());
        BasicAiGripModel.State state = buildGripState(car, preset, car.getTyreTemperatureCelsius(), setup, worstWheelDamage, frontAero, rearAero, powerFactor, dragFactor);
        double planningTemperature = (car.getTyreWorkingTemperatureMinCelsius() + car.getTyreWorkingTemperatureMaxCelsius()) * 0.5;
        BasicAiGripModel.State planningState = buildGripState(car, preset, planningTemperature, setup, worstWheelDamage, frontAero, rearAero, powerFactor, dragFactor);
        GRIP_CACHE.put(car.getUUID(), new GripCache(state, planningState, preset, tick + 10L + Math.floorMod(car.getId(), 10)));
        return state;
    }

    private static BasicAiGripModel.State buildGripState(OpenwheelCarEntity car, VehiclePhysicsPreset preset, double temperature, PrototypeCarSetup setup,
                                                         double worstWheelDamage, double frontAero, double rearAero,
                                                         double powerFactor, double dragFactor) {
        return BasicAiGripModel.build(new BasicAiGripModel.Input(
            temperature, car.getTyreWorkingTemperatureMinCelsius(), car.getTyreWorkingTemperatureMaxCelsius(),
            car.getTyreWearPercent(), worstWheelDamage, setup.tyreMuCoefficient(), car.getAiCurrentSurfaceGrip(),
            setup.clACoefficient(), frontAero, rearAero, setup.powerMultiplier(), powerFactor,
            setup.cdACoefficient(), dragFactor), preset);
    }

    private static void updateLowSpeedTimer(OpenwheelCarEntity car, long tick) {
        if (car.getSpeedKmh() < 3.6f) {
            LOW_SPEED_SINCE.putIfAbsent(car.getUUID(), tick);
        } else {
            LOW_SPEED_SINCE.remove(car.getUUID());
        }
    }

    private static void updateCalibrationTrial(OpenwheelCarEntity car, BasicAiDriverIdentity identity,
                                               BasicAiCarController controller, AiGripCalibration calibration) {
        LapTrialState state = LAP_TRIALS.computeIfAbsent(identity.driverId(), ignored ->
            new LapTrialState(controller.status() == null ? 0 : controller.status().routeLaps()));
        int laps = controller.status() == null ? state.laps() : controller.status().routeLaps();
        if (laps > state.laps()) {
            // Calibration cleanliness intentionally means only "completed without a recovery".
            // Recovery records the failed trial immediately and resets this lap state.
            calibration.recordLap(true);
            LAP_TRIALS.put(identity.driverId(), new LapTrialState(laps));
        }
    }

    private static boolean shouldRecover(OpenwheelCarEntity car, long tick) {
        long lowSince = LOW_SPEED_SINCE.getOrDefault(car.getUUID(), tick);
        return BasicAiTrainingMath.stalled(car.getSpeedKmh() / 3.6, tick - lowSince + 1L);
    }

    public static boolean regenerateDestroyedCar(ServerLevel level, OpenwheelCarEntity car) {
        BasicAiDriverIdentity identity = car.getBasicAiIdentity().orElse(null);
        if (identity == null) return false;
        TrackDefinition track = TrackDefinitionsData.get(level).get(identity.trackId()).orElse(null);
        if (track == null) return false;
        return recover(level, car, track, level.getGameTime());
    }

    private static boolean recover(ServerLevel level, OpenwheelCarEntity oldCar, TrackDefinition track, long tick) {
        BasicAiDriverIdentity identity = oldCar.getBasicAiIdentity().orElse(null);
        if (identity == null) return false;
        AiGripCalibration calibration = CALIBRATIONS.get(identity.driverId());
        if (calibration != null) calibration.recordLap(false);
        LAP_TRIALS.remove(identity.driverId());
        TrackDefinition.GridSlot slot = track.gridSlots().stream().filter(candidate -> candidate.index() == identity.gridIndex()).findFirst().orElse(null);
        if (slot == null) return false;
        Optional<SurveyRoute> storedRoute = TrackSurveyData.get(level).get(track.trackId());
        if (storedRoute.isEmpty()) return false;
        SurveyRouteModel routeModel = storedRoute.get().toModel();
        SurveyRouteLocalizer.Result spawnLocation = SurveyRouteLocalizer.locate(routeModel,
            new SurveyRouteModel.Point(slot.position().x(), slot.position().y(), slot.position().z()), slot.headingRadians(), new SurveyRouteLocalizer.State());
        double spawnDistance = spawnLocation.best().map(SurveyRouteGeometry.Candidate::distanceAlongRoute).orElse(0.0);
        boolean resume = oldCar.isAutonomousControlEnabled();
        OpenwheelCarEntity replacement = new OpenwheelCarEntity(com.openwheelracing.registry.OWREntities.PROTOTYPE_CAR.get(), level);
        replacement.setPos(slot.position().x(), slot.position().y() + 0.02, slot.position().z());
        replacement.setYRot((float) Math.toDegrees(slot.headingRadians()) - 90.0f);
        replacement.setBasicAiIdentity(identity);
        replacement.setSetup(oldCar.getSetup());
        replacement.setLivery(oldCar.getLivery());
        replacement.setLiveryColors(oldCar.getLiveryColors());
        prepareAiCarDefaults(replacement);
        if (!level.addFreshEntity(replacement)) {
            return false;
        }
        CONTROLLERS.remove(oldCar.getUUID());
        LAST_DIAGNOSTIC_TICK.remove(oldCar.getUUID());
        PROCEDURES.remove(oldCar.getUUID());
        PROCEDURE_STATES.remove(oldCar.getUUID());
        GRID_NAVIGATORS.remove(oldCar.getUUID());
        PREPARED_COMMANDS.remove(oldCar.getUUID());
        GRIP_CACHE.remove(oldCar.getUUID());
        PLAN_CACHE.remove(oldCar.getUUID());
        LOW_SPEED_SINCE.remove(oldCar.getUUID());
        LAST_RECORDED_LAP.remove(oldCar.getUUID());
        BasicAiFleetChunkTickets.replaceOwner(level, oldCar, replacement, routeModel, spawnDistance);
        oldCar.discard();
        if (resume) {
            replacement.resetAiDrivetrain();
            replacement.setAutonomousControlEnabled(true);
        }
        AI_LAP_COLLECTORS.remove(identity.driverId());
        AI_LAP_STARTED_AT.remove(identity.driverId());
        return true;
    }

    private static void recordIncident(ServerLevel level, UUID trackId, OpenwheelCarEntity car, BasicAiDriverIdentity identity, long tick) {
        Optional<SurveyRoute> stored = TrackSurveyData.get(level).get(trackId);
        if (stored.isEmpty()) return;
        SurveyRouteModel route = stored.get().toModel();
        BasicAiCarController controller = CONTROLLERS.get(car.getUUID());
        SurveyRouteLocalizer.Result localization = controller == null
            ? SurveyRouteLocalizer.locate(route, point(car), heading(car), new SurveyRouteLocalizer.State())
            : controller.localize(route, point(car), heading(car));
        double distance = localization.best().map(SurveyRouteGeometry.Candidate::distanceAlongRoute).orElse(0.0);
        com.openwheelracing.content.race.LapProfileCollector collector = AI_LAP_COLLECTORS.get(identity.driverId());
        OWRAiTrainingData data = OWRAiTrainingData.get(level);
        OWRAiTrainingData.Record record = data.getOrCreate(trackId, route.routeId(), driverArchetype(identity.driverId()));
        OWRAiTrainingData.Record updated = record.withRecovery(distance, route.length(), tick);
            if (collector != null) updated = updated.withPrefix(collector.safePrefix(), tick);
        data.save(updated);
        LINE_CACHE.remove(new DriverRouteKey(identity.driverId(), route.routeId()));
        AI_LAP_STARTED_AT.remove(identity.driverId());
    }

    private static void captureActualPath(ServerLevel level, SurveyRoute route, OpenwheelCarEntity car, long tick) {
        BasicAiDriverIdentity identity = car.getBasicAiIdentity().orElse(null);
        if (identity == null) return;
        com.openwheelracing.content.race.LapProfileCollector collector = AI_LAP_COLLECTORS.computeIfAbsent(identity.driverId(), ignored -> {
            com.openwheelracing.content.race.LapProfileCollector created = new com.openwheelracing.content.race.LapProfileCollector();
            created.start(route, identity.driverId(), tick);
            AI_LAP_STARTED_AT.put(identity.driverId(), tick);
            return created;
        });
        collector.sample(point(car), heading(car), tick, car.getSpeedKmh());
    }

    private static void recordTrainingLap(ServerLevel level, SurveyRouteModel route, OpenwheelCarEntity car, int laps,
                                          BasicAiTrafficMode mode, long tick) {
        UUID key = car.getUUID();
        Long last = LAST_RECORDED_LAP.put(key, (long) laps);
        if (last != null && last >= laps) return;
        BasicAiDriverIdentity identity = car.getBasicAiIdentity().orElse(null);
        com.openwheelracing.content.race.LapProfileCollector collector = identity == null ? null : AI_LAP_COLLECTORS.remove(identity.driverId());
        Long startedAt = identity == null ? null : AI_LAP_STARTED_AT.remove(identity.driverId());
        int lapMillis = startedAt == null ? 0 : (int) Math.min(Integer.MAX_VALUE, Math.max(1L, tick - startedAt) * 50L);
        if (collector != null && identity != null && lapMillis > 0) {
            OWRLapProfiles.BestLapProfile profile = collector.finish(level.dimension().identifier().toString(), route.trackId(), identity.displayName(),
                OWRLapProfiles.Origin.AI, -1L, lapMillis, tick);
            if (profile != null) OWRLapProfiles.get(level).putIfFaster(profile);
            Optional<SurveyRoute> stored = TrackSurveyData.get(level).get(route.trackId());
            stored.ifPresent(value -> {
                com.openwheelracing.content.race.LapProfileCollector next = new com.openwheelracing.content.race.LapProfileCollector();
                next.start(value, identity.driverId(), tick);
                AI_LAP_COLLECTORS.put(identity.driverId(), next);
                AI_LAP_STARTED_AT.put(identity.driverId(), tick);
            });
        }
        if (identity == null) return;
        OWRAiTrainingData data = OWRAiTrainingData.get(level);
        OWRAiTrainingData.Record record = data.getOrCreate(route.trackId(), route.routeId(), driverArchetype(identity.driverId()));
        if (!record.enabled()) return;
        BasicAiTrainingMath.Update update = BasicAiTrainingMath.update(record.targetScale(), record.brakingScale(), record.steeringScale(),
            record.validLaps(), record.rejectedLaps(), record.recoveries(), record.emaLapMillis() > 0.0 ? record.emaLapMillis() : 120_000.0,
            Math.max(1.0, car.getCurrentLapTicks() * 50.0), true, mode == BasicAiTrafficMode.RACE);
        if (update.accepted()) data.save(record.withLap((int) Math.min(Integer.MAX_VALUE, car.getCurrentLapTicks() * 50L), update, tick));
    }

    private static int playerPriorSampleCount(ServerLevel level, SurveyRouteModel route) {
        if (!BasicAiPlayerPrior.enabled()) return 0;
        return (int) OWRLapProfiles.get(level).matching(route.trackId(), route.routeId(), OWRLapProfiles.Origin.PLAYER).stream()
            .filter(OWRLapProfiles.BestLapProfile::hasRecordedLine).count();
    }

    private static double playerPriorSpeed(ServerLevel level, SurveyRouteModel route, double routeDistance, BasicAiTrafficMode mode) {
        if (!BasicAiPlayerPrior.enabled() || mode != BasicAiTrafficMode.RACE) return 0.0;
        List<OWRLapProfiles.BestLapProfile> profiles = OWRLapProfiles.get(level).matching(route.trackId(), route.routeId(), OWRLapProfiles.Origin.PLAYER).stream()
            .filter(OWRLapProfiles.BestLapProfile::hasRecordedLine).toList();
        if (profiles.isEmpty()) return 0.0;
        double total = 0.0;
        int count = 0;
        for (OWRLapProfiles.BestLapProfile profile : profiles) {
            double speed = profile.speedKmh(routeDistance) / 3.6;
            if (speed > 0.0 && Double.isFinite(speed)) {
                total += speed;
                count++;
            }
        }
        return count == 0 ? 0.0 : total / count;
    }

    private static SurveyRouteModel.Point point(OpenwheelCarEntity car) {
        return new SurveyRouteModel.Point(car.getX(), car.getY(), car.getZ());
    }

    private static double heading(OpenwheelCarEntity car) {
        return Math.toRadians(car.getYRot() + 90.0F);
    }

    private static void prepareEmergencyStops(ServerLevel level, String reason) {
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof OpenwheelCarEntity car) || !car.isBasicAiOwned() || !car.isAutonomousControlEnabled()) {
                continue;
            }
            BasicAiDriverIdentity identity = car.getBasicAiIdentity().orElseThrow();
            if (car.getSpeedKmh() <= 2.0f) {
                car.setAutonomousControlEnabled(false);
                STOPPING.remove(car.getUUID());
            } else {
                STOPPING.add(car.getUUID());
                PREPARED_COMMANDS.put(car.getUUID(), BasicAiDriveCommand.stopped(0.0f));
            }
            BasicAiCarController controller = CONTROLLERS.get(car.getUUID());
            if (controller != null) {
                controller.stop(identity, car.getId(), car.getSpeedKmh(), reason);
            }
        }
    }

    public static void prepareAiCarDefaults(OpenwheelCarEntity car) {
        net.minecraft.core.BlockPos surfacePos = net.minecraft.core.BlockPos.containing(car.getX(), car.getBoundingBox().minY - 0.05, car.getZ());
        com.openwheelracing.content.block.TrackMoisture moisture = com.openwheelracing.content.block.WettableTrack.moisture(car.level().getBlockState(surfacePos));
        com.openwheelracing.content.car.TyreType tyreType = switch (moisture) {
            case DRY -> com.openwheelracing.content.car.TyreType.SLICK;
            case DAMP -> com.openwheelracing.content.car.TyreType.INTERMEDIATE;
            case WET, SOAKING -> com.openwheelracing.content.car.TyreType.WET;
        };
        car.applyTyres(car.getTyreCompound(), tyreType);
        car.setAbsEnabled(true);
        car.setTractionControlEnabled(true);
        car.setDrsActive(false);
        car.setErsMode(OpenwheelCarEntity.ERS_MODE_HARVEST);
    }

    private static SurveyRouteModel routeModel(SurveyRoute route, int revision) {
        if (cachedRouteModel == null || cachedSurveyRevision != revision || !route.routeId().equals(cachedRouteId)) {
            cachedRouteId = route.routeId();
            cachedSurveyRevision = revision;
            cachedRouteModel = route.toModel();
        }
        return cachedRouteModel;
    }

    private static void invalidatePreparedTick() {
        preparedTick = Long.MIN_VALUE;
        PREPARED_COMMANDS.clear();
    }

    public record RacingLineTrace(UUID id, String label, boolean closed,
                                  List<com.openwheelracing.content.race.LapProfileCollector.TracePoint> points) {
        public RacingLineTrace {
            points = List.copyOf(points);
        }
    }

    private record DriverRouteKey(UUID driverId, UUID routeId) {
    }

    private record LineCache(int revision, BasicAiRacingLineProfile profile) {
    }

    private record GripCache(BasicAiGripModel.State state, BasicAiGripModel.State planningState, VehiclePhysicsPreset preset, long refreshAt) {
    }

    private record PlanCache(UUID routeId, int profileRevision, VehiclePhysicsPreset preset,
                             BasicAiGripModel.State capability, AiTrackPlan plan) {
    }

    private record LapTrialState(int laps) {
    }

    private record CarSnapshot(OpenwheelCarEntity car, BasicAiDriverIdentity identity, SurveyRouteLocalizer.Result localization,
                               BasicAiCarController controller) {
    }
}
