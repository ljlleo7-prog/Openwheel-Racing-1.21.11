package com.openwheelracing.content.race.timing;

import com.openwheelracing.content.ai.BasicAiDriverIdentity;
import com.openwheelracing.content.entity.CarPoseHistory;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.content.race.OWRLapRecords;
import com.openwheelracing.content.race.weekend.GrandPrixWeekendService;
import com.openwheelracing.content.track.survey.SurveyRouteGeometry;
import com.openwheelracing.content.track.TrackDefinition;
import com.openwheelracing.content.track.TrackDefinitionsData;
import com.openwheelracing.content.track.survey.SurveyRoute;
import com.openwheelracing.content.track.survey.SurveyRouteLocalizer;
import com.openwheelracing.content.track.survey.SurveyRouteModel;
import com.openwheelracing.content.track.survey.TrackSurveyData;
import com.openwheelracing.network.OWRNetwork;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.Set;

public final class LiveRaceTimingService {
    private static final int BROADCAST_INTERVAL_TICKS = 4;
    private static final Map<ServerLevel, RuntimeState> RUNTIMES = new IdentityHashMap<>();
    private static final java.util.Set<ServerLevel> RECOVERY_CHECKED = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

    private LiveRaceTimingService() {
    }

    public static StartResult start(ServerLevel level, long sessionId, String sessionName) {
        return start(level, sessionId, sessionName, 0);
    }

    public static StartResult start(ServerLevel level, long sessionId, String sessionName, int lapLimit) {
        return start(level, sessionId, sessionName, lapLimit, Set.of(), -1L);
    }

    public static StartResult start(ServerLevel level, long sessionId, String sessionName, int lapLimit,
                                    Set<UUID> eligibleParticipants, long remainingRaceTicks) {
        Optional<TrackDefinition> activeTrack = TrackDefinitionsData.get(level).activeTrack(level.dimension().identifier().toString());
        if (activeTrack.isEmpty()) {
            return new StartResult(false, "No active track in this dimension");
        }
        TrackSurveyData surveys = TrackSurveyData.get(level);
        Optional<SurveyRoute> route = surveys.get(activeTrack.get().trackId());
        if (route.isEmpty() || route.get().nodes().size() < 2 || !(route.get().length() > 0.0)) {
            return new StartResult(false, "Active track has no valid survey route");
        }
        RuntimeState runtime = new RuntimeState(sessionId, sessionName, activeTrack.get().trackId(), route.get().routeId(),
            surveys.revision(), route.get().toModel(), lapLimit, eligibleParticipants, remainingRaceTicks);
        OWRLapRecords.get(level).getRaceSessionLaps(OWRLapRecords.get(level).getActiveSessionId())
            .forEach(lap -> runtime.recordedLapBaseline.merge(lap.driverId(), 1, Integer::sum));
        runtime.engine.setRaceContinuity(true);
        configureGridTiming(level, runtime);
        RuntimeState previous = RUNTIMES.get(level);
        if (previous != null) runtime.engine.ensureRevisionAfter(previous.engine.revision());
        RUNTIMES.put(level, runtime);
        RECOVERY_CHECKED.add(level);
        runtime.tick(level);
        runtime.forceBroadcast = true;
        return new StartResult(true, "Live timing started for " + activeTrack.get().name());
    }

    private static void configureGridTiming(ServerLevel level, RuntimeState runtime) {
        if (!GrandPrixWeekendService.isGridSession(level, runtime.sessionId)) return;
        runtime.engine.setGridStart(true);
        TrackDefinitionsData.get(level).get(runtime.trackId).flatMap(TrackDefinition::startFinish).ifPresent(line -> {
            SurveyRouteModel.Point midpoint = new SurveyRouteModel.Point(
                (line.left().x() + line.right().x()) * 0.5,
                (line.left().y() + line.right().y()) * 0.5,
                (line.left().z() + line.right().z()) * 0.5);
            SurveyRouteGeometry.candidates(runtime.route, midpoint, line.headingRadians(), -1, runtime.route.nodes().size())
                .stream().min(java.util.Comparator.comparingDouble(candidate -> candidate.horizontalDistance() * candidate.horizontalDistance()
                    + candidate.verticalDelta() * candidate.verticalDelta()))
                .ifPresent(candidate -> runtime.startFinishDistance = candidate.distanceAlongRoute());
        });
    }

    public static boolean stop(ServerLevel level, String reason) {
        RuntimeState runtime = RUNTIMES.get(level);
        if (runtime == null) {
            return false;
        }
        runtime.suspend(reason == null || reason.isBlank() ? "STOPPED" : reason);
        runtime.broadcast(level);
        return true;
    }

    public static boolean resume(ServerLevel level) {
        RuntimeState runtime = RUNTIMES.get(level);
        if (runtime == null || runtime.active) {
            return false;
        }
        runtime.localized.clear();
        runtime.engine.resumeAt(runtime.collectObservations(level));
        runtime.active = true;
        runtime.suspensionReason = "";
        runtime.forceBroadcast = true;
        return true;
    }

    public static Optional<LiveRaceTimingSnapshot> latestSnapshot(ServerLevel level) {
        RuntimeState runtime = RUNTIMES.get(level);
        return runtime == null ? Optional.empty() : Optional.of(runtime.decoratedSnapshot(level));
    }

    public static void updateWeekendContext(ServerLevel level, long sessionId, String weekendName, String sessionType,
                                            Set<UUID> eligibleParticipants, long remainingRaceTicks) {
        RuntimeState runtime = RUNTIMES.get(level);
        if (runtime == null || runtime.sessionId != sessionId) {
            return;
        }
        if (!runtime.weekendName.equals(weekendName == null ? "" : weekendName)
            || !runtime.sessionType.equals(sessionType == null ? "" : sessionType)) runtime.forceBroadcast = true;
        runtime.eligibleParticipants = Set.copyOf(eligibleParticipants);
        runtime.remainingRaceTicks = Math.max(-1L, remainingRaceTicks);
        runtime.weekendName = weekendName == null ? "" : weekendName;
        runtime.sessionType = sessionType == null ? "" : sessionType;
        runtime.engine.setRaceContinuity(!runtime.sessionType.equals("PRACTICE") && !runtime.sessionType.equals("QUALIFYING"));
    }

    /** Removes GP-only HUD decoration while retaining the finished timing snapshot for Race Director records. */
    public static void clearWeekendContext(ServerLevel level) {
        RuntimeState runtime = RUNTIMES.get(level);
        if (runtime == null || runtime.weekendName.isBlank()) {
            return;
        }
        runtime.weekendName = "";
        runtime.sessionType = "";
        runtime.eligibleParticipants = Set.of();
        runtime.remainingRaceTicks = -1L;
        runtime.forceBroadcast = true;
    }

    /** Captures the exact car assigned to each driver at lights-out. A later car swap retires that driver. */
    public static void lockParticipantCars(ServerLevel level, long sessionId) {
        RuntimeState runtime = RUNTIMES.get(level);
        if (runtime == null || runtime.sessionId != sessionId) {
            return;
        }
        runtime.lockParticipantCars(level);
    }

    public static boolean isParticipantCarEligible(ServerLevel level, long sessionId, UUID driverId, UUID carId) {
        RuntimeState runtime = RUNTIMES.get(level);
        return runtime != null && runtime.sessionId == sessionId && runtime.active
            && !runtime.retiredParticipants.contains(driverId)
            && (!runtime.participantCarsLocked || carId.equals(runtime.lockedParticipantCars.get(driverId)));
    }

    public static Set<UUID> retiredParticipants(ServerLevel level, long sessionId) {
        RuntimeState runtime = RUNTIMES.get(level);
        return runtime == null || runtime.sessionId != sessionId ? Set.of() : Set.copyOf(runtime.retiredParticipants);
    }

    public static void recordOvertakeCrossing(ServerLevel level, UUID driver, UUID car, String gate, double tick) {
        RuntimeState runtime = RUNTIMES.get(level);
        if (!isOvertakeRace(level, runtime) || !runtime.acceptsOvertakeParticipant(driver, car)) return;
        runtime.overtake.cross(driver, car, gate, tick);
    }

    public static int overtakePowerKw(ServerLevel level, UUID driver, UUID car) {
        RuntimeState runtime = RUNTIMES.get(level);
        if (!isOvertakeRace(level, runtime) || !runtime.acceptsOvertakeParticipant(driver, car)
                || !runtime.overtake.isActive(driver, car)) return 0;
        int limit = com.openwheelracing.content.race.OWRRaceControlState.get(level).getMaxAttackDeployKw();
        return limit > OpenwheelCarEntity.ERS_ATTACK_POWER_DEFAULT_KW ? limit : 0;
    }

    private static boolean isOvertakeRace(ServerLevel level, RuntimeState runtime) {
        return runtime != null && runtime.active && runtime.sessionType.equals("RACE")
            && GrandPrixWeekendService.isRunningRace(level, runtime.sessionId);
    }

    /** Reconciles the live counter against valid lap records in the active Race Director session. */
    public static void reconcileCompletedLaps(ServerLevel level, RaceParticipantKey participant, int recordedSessionLaps) {
        RuntimeState runtime = RUNTIMES.get(level);
        if (runtime == null || !runtime.active || participant == null) return;
        int baseline = runtime.recordedLapBaseline.getOrDefault(participant.id(), 0);
        int raceLaps = Math.max(0, recordedSessionLaps - baseline);
        if (runtime.engine.reconcileCompletedLaps(participant, raceLaps)) {
            runtime.engineSnapshot = runtime.engine.currentSnapshot(level.getGameTime());
            runtime.forceBroadcast = true;
        }
    }

    public static int adjustCompletedLaps(ServerLevel level, OpenwheelCarEntity car, int delta) {
        RuntimeState runtime = RUNTIMES.get(level);
        if (runtime == null || runtime.sessionId != OWRLapRecords.get(level).getActiveSessionId()
            || !car.participatesInRaceTiming() || (delta != -1 && delta != 1)) return -1;
        Entity passenger = car.getControllingPassenger();
        RaceParticipantKey participant = passenger instanceof ServerPlayer player
            ? new RaceParticipantKey(player.getUUID(), RaceParticipantKind.PLAYER)
            : car.getBasicAiIdentity().map(ai -> new RaceParticipantKey(ai.driverId(), RaceParticipantKind.AI)).orElse(null);
        if (participant == null || !runtime.eligibleParticipants.isEmpty() && !runtime.eligibleParticipants.contains(participant.id())) return -1;
        RaceTimingRow current = runtime.engine.currentSnapshot(level.getGameTime()).rows().stream()
            .filter(row -> row.participant().equals(participant) && row.entityId() == car.getId()).findFirst().orElse(null);
        if (current == null || !runtime.engine.adjustCompletedLaps(participant, delta)) return -1;
        runtime.engineSnapshot = runtime.engine.currentSnapshot(level.getGameTime());
        runtime.broadcast(level);
        return runtime.engineSnapshot.rows().stream().filter(row -> row.participant().equals(participant))
            .mapToInt(RaceTimingRow::completedLaps).findFirst().orElse(-1);
    }

    public static void sendCurrent(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        RuntimeState runtime = RUNTIMES.get(level);
        OWRNetwork.sendLiveRaceTiming(player, runtime == null
            ? LiveRaceTimingSnapshot.inactive(0L, level.getGameTime(), "INACTIVE")
            : runtime.decoratedSnapshot(level));
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!event.hasTime()) {
            return;
        }
        MinecraftServer server = event.getServer();
        for (ServerLevel level : server.getAllLevels()) {
            if (RECOVERY_CHECKED.add(level)) {
                restoreSuspended(level);
            }
            RuntimeState runtime = RUNTIMES.get(level);
            if (runtime == null) {
                continue;
            }
            if (playersIn(level) == 0 && runtime.active) {
                runtime.suspend("EMPTY_SERVER");
            }
            runtime.tick(level);
        }
    }

    public static void clearAll() {
        RUNTIMES.clear();
        RECOVERY_CHECKED.clear();
    }

    private static void restoreSuspended(ServerLevel level) {
        LiveRaceTimingData.Checkpoint checkpoint = LiveRaceTimingData.get(level).checkpoint();
        if (!checkpoint.configured()) {
            return;
        }
        TrackSurveyData surveys = TrackSurveyData.get(level);
        Optional<SurveyRoute> route = surveys.get(checkpoint.trackId());
        if (route.isEmpty() || !route.get().routeId().equals(checkpoint.routeId())) {
            return;
        }
        RuntimeState runtime = new RuntimeState(checkpoint.sessionId(), checkpoint.sessionName(), checkpoint.trackId(), checkpoint.routeId(),
            surveys.revision(), route.get().toModel(), checkpoint.lapLimit(), Set.copyOf(checkpoint.eligibleParticipants()), -1L);
        runtime.engine.setRaceContinuity(true);
        configureGridTiming(level, runtime);
        runtime.active = false;
        runtime.suspensionReason = "SERVER_RECOVERY";
        List<LiveRaceClassificationEngine.RestoredProgress> restored = checkpoint.participants().stream().map(saved ->
            new LiveRaceClassificationEngine.RestoredProgress(
                new RaceParticipantKey(saved.participantId(), enumKind(saved.participantKind())), saved.displayName(), saved.completedLaps(),
                saved.routeDistanceMeters(), saved.stablePosition(), saved.beforeRaceLine(), saved.manualLapAdjustment())).toList();
        runtime.engine.restore(route.get().length(), restored);
        Map<UUID, Integer> recordedSessionLaps = new HashMap<>();
        OWRLapRecords.get(level).getRaceSessionLaps(OWRLapRecords.get(level).getActiveSessionId())
            .forEach(lap -> recordedSessionLaps.merge(lap.driverId(), 1, Integer::sum));
        restored.forEach(progress -> runtime.recordedLapBaseline.put(progress.participant().id(),
            Math.max(0, recordedSessionLaps.getOrDefault(progress.participant().id(), 0) - (progress.completedLaps() - progress.manualLapAdjustment()))));
        runtime.engine.ensureRevisionAfter(checkpoint.snapshotRevision());
        runtime.engineSnapshot = runtime.engine.currentSnapshot(level.getGameTime());
        runtime.forceBroadcast = true;
        RUNTIMES.put(level, runtime);
    }

    private static RaceParticipantKind enumKind(int ordinal) {
        RaceParticipantKind[] values = RaceParticipantKind.values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : RaceParticipantKind.PLAYER;
    }

    private static int playersIn(ServerLevel level) {
        int count = 0;
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level().dimension().equals(level.dimension())) {
                count++;
            }
        }
        return count;
    }

    public record StartResult(boolean started, String message) {
    }

    private static final class RuntimeState {
        private final long sessionId;
        private final String sessionName;
        private final UUID trackId;
        private final UUID routeId;
        private final int surveyRevision;
        private final SurveyRouteModel route;
        private final int lapLimit;
        private final LiveRaceClassificationEngine engine = new LiveRaceClassificationEngine();
        private final RaceOvertakeTiming overtake = new RaceOvertakeTiming();

        private boolean acceptsOvertakeParticipant(UUID driver, UUID car) {
            return (eligibleParticipants.isEmpty() || eligibleParticipants.contains(driver))
                && !retiredParticipants.contains(driver)
                && (!participantCarsLocked || car.equals(lockedParticipantCars.get(driver)));
        }

        private final Map<RaceParticipantKey, Long> detectionGaps = new HashMap<>();
        private final Map<RaceParticipantKey, LocalizedParticipant> localized = new HashMap<>();
        private boolean active = true;
        private String suspensionReason = "";
        private LiveRaceTimingSnapshot engineSnapshot;
        private long lastBroadcastTick = Long.MIN_VALUE;
        private long lastBroadcastRevision = Long.MIN_VALUE;
        private boolean forceBroadcast;
        private Set<UUID> eligibleParticipants;
        private long remainingRaceTicks;
        private String weekendName = "";
        private String sessionType = "";
        private final Map<UUID, UUID> lockedParticipantCars = new HashMap<>();
        private final Set<UUID> retiredParticipants = new java.util.HashSet<>();
        private final Map<UUID, Integer> recordedLapBaseline = new HashMap<>();
        private boolean participantCarsLocked;
        private double startFinishDistance;

        private RuntimeState(long sessionId, String sessionName, UUID trackId, UUID routeId, int surveyRevision, SurveyRouteModel route) {
            this(sessionId, sessionName, trackId, routeId, surveyRevision, route, 0);
        }

        private RuntimeState(long sessionId, String sessionName, UUID trackId, UUID routeId, int surveyRevision, SurveyRouteModel route, int lapLimit) {
            this(sessionId, sessionName, trackId, routeId, surveyRevision, route, lapLimit, Set.of(), -1L);
        }

        private RuntimeState(long sessionId, String sessionName, UUID trackId, UUID routeId, int surveyRevision,
                             SurveyRouteModel route, int lapLimit, Set<UUID> eligibleParticipants, long remainingRaceTicks) {
            this.sessionId = sessionId;
            this.sessionName = sessionName == null ? "" : sessionName;
            this.trackId = trackId;
            this.routeId = routeId;
            this.surveyRevision = surveyRevision;
            this.route = route;
            this.lapLimit = Math.max(0, lapLimit);
            this.eligibleParticipants = Set.copyOf(eligibleParticipants);
            this.remainingRaceTicks = Math.max(-1L, remainingRaceTicks);
            engine.reset(route.length());
        }

        private void tick(ServerLevel level) {
            engine.setRaceContinuity(!sessionType.equals("PRACTICE") && !sessionType.equals("QUALIFYING"));
            if (!validateRoute(level)) {
                suspend("ROUTE_CHANGED");
            }
            if (active) {
                List<RaceTimingObservation> observations = collectObservations(level);
                long tick = level.getGameTime();
                engineSnapshot = engine.advance(route.length(), tick, tick * 50L, observations);
                for (RaceTimingRow row : engineSnapshot.rows()) {
                    if (row.confidence() != RaceProgressConfidence.CONFIRMED) {
                        if (detectionGaps.putIfAbsent(row.participant(), tick) == null) {
                            com.mojang.logging.LogUtils.getLogger().warn(
                                "Race timing provisional: session={} driver={} id={} tick={} laps={} confidence={}; automatic classification continues",
                                sessionId, row.displayName(), row.participant().id(), tick, row.completedLaps(), row.confidence());
                        }
                    } else {
                        Long start = detectionGaps.remove(row.participant());
                        if (start != null) com.mojang.logging.LogUtils.getLogger().info(
                            "Race timing detection recovered: session={} driver={} id={} gapTicks={}..{} laps={}; historical gap remains in this log",
                            sessionId, row.displayName(), row.participant().id(), start, tick, row.completedLaps());
                    }
                }
            }
            long tick = level.getGameTime();
            boolean materialChange = engineSnapshot != null && engineSnapshot.revision() != lastBroadcastRevision;
            if (forceBroadcast || materialChange && tick - lastBroadcastTick >= BROADCAST_INTERVAL_TICKS) {
                broadcast(level);
            }
        }

        private boolean validateRoute(ServerLevel level) {
            Optional<TrackDefinition> activeTrack = TrackDefinitionsData.get(level).activeTrack(level.dimension().identifier().toString());
            if (activeTrack.isEmpty() || !activeTrack.get().trackId().equals(trackId)) {
                return false;
            }
            TrackSurveyData surveys = TrackSurveyData.get(level);
            Optional<SurveyRoute> stored = surveys.get(trackId);
            return stored.isPresent() && stored.get().routeId().equals(routeId) && surveys.revision() == surveyRevision;
        }

        private List<RaceTimingObservation> collectObservations(ServerLevel level) {
            List<RaceTimingObservation> observations = new ArrayList<>();
            int maxHalfRttMs = 0;
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof OpenwheelCarEntity car && car.participatesInRaceTiming()) {
                    maxHalfRttMs = Math.max(maxHalfRttMs, car.driverHalfRttMs());
                }
            }
            long alignedNanos = System.nanoTime() - maxHalfRttMs * 1_000_000L;
            for (Entity entity : level.getAllEntities()) {
                if (!(entity instanceof OpenwheelCarEntity car) || !car.participatesInRaceTiming()) {
                    continue;
                }
                Participant participant = participant(car);
                if (participant == null) {
                    continue;
                }
                if (!eligibleParticipants.isEmpty() && !eligibleParticipants.contains(participant.key().id())) {
                    continue;
                }
                if (participantCarsLocked) {
                    UUID driverId = participant.key().id();
                    if (retiredParticipants.contains(driverId)) {
                        continue;
                    }
                    UUID lockedCarId = lockedParticipantCars.get(driverId);
                    if (lockedCarId == null) {
                        continue;
                    }
                    if (!lockedCarId.equals(car.getUUID())) {
                        if (retiredParticipants.add(driverId)) {
                            ServerPlayer driver = level.getServer().getPlayerList().getPlayer(driverId);
                            if (driver != null) {
                                driver.sendSystemMessage(Component.translatable("message.openwheelracing.gp.car_change_retired"));
                            }
                            forceBroadcast = true;
                        }
                        continue;
                    }
                }
                Optional<CarPoseHistory.Sample> alignedPose = maxHalfRttMs > 0 ? car.serverPoseAt(alignedNanos) : Optional.empty();
                double sampleX = alignedPose.map(CarPoseHistory.Sample::x).orElse(car.getX());
                double sampleY = alignedPose.map(CarPoseHistory.Sample::y).orElse(car.getY());
                double sampleZ = alignedPose.map(CarPoseHistory.Sample::z).orElse(car.getZ());
                float sampleYaw = alignedPose.map(CarPoseHistory.Sample::yawDeg).orElse(car.getYRot());
                LocalizedParticipant state = localized.computeIfAbsent(participant.key(), ignored -> new LocalizedParticipant());
                SurveyRouteLocalizer.Result result = SurveyRouteLocalizer.locate(route,
                    new SurveyRouteModel.Point(sampleX, sampleY, sampleZ), Math.toRadians(sampleYaw + 90.0F), state.localizer);
                double distance = result.best().map(candidate -> candidate.distanceAlongRoute()).orElse(state.lastRouteDistance);
                if (result.best().isPresent() && (result.status() == SurveyRouteLocalizer.Status.TRACKED || result.status() == SurveyRouteLocalizer.Status.LOW_CONFIDENCE)) {
                    state.lastRouteDistance = distance;
                }
                observations.add(new RaceTimingObservation(participant.key(), participant.name(), car.getId(), distance - startFinishDistance, car.getSpeedKmh() / 3.6,
                    confidence(result.status()), level.getGameTime(), level.getGameTime() * 50L, participant.initialOrderHint()));
            }
            return observations;
        }

        private void lockParticipantCars(ServerLevel level) {
            lockedParticipantCars.clear();
            retiredParticipants.clear();
            for (Entity entity : level.getAllEntities()) {
                if (!(entity instanceof OpenwheelCarEntity car) || !car.participatesInRaceTiming()) {
                    continue;
                }
                Participant participant = participant(car);
                if (participant == null || !eligibleParticipants.isEmpty() && !eligibleParticipants.contains(participant.key().id())) {
                    continue;
                }
                lockedParticipantCars.putIfAbsent(participant.key().id(), car.getUUID());
            }
            participantCarsLocked = true;
            forceBroadcast = true;
        }

        private Participant participant(OpenwheelCarEntity car) {
            if (car.getControllingPassenger() instanceof ServerPlayer player) {
                return new Participant(new RaceParticipantKey(player.getUUID(), RaceParticipantKind.PLAYER), player.getScoreboardName(), Integer.MAX_VALUE);
            }
            Optional<BasicAiDriverIdentity> identity = car.getBasicAiIdentity();
            if (identity.isPresent() && identity.get().trackId().equals(trackId)) {
                return new Participant(new RaceParticipantKey(identity.get().driverId(), RaceParticipantKind.AI), identity.get().displayName(), identity.get().gridIndex());
            }
            return null;
        }

        private void suspend(String reason) {
            active = false;
            suspensionReason = reason;
            forceBroadcast = true;
        }

        private void broadcast(ServerLevel level) {
            LiveRaceTimingSnapshot snapshot = decoratedSnapshot(level);
            OWRNetwork.broadcastLiveRaceTiming(level, snapshot);
            saveCheckpoint(level, snapshot);
            lastBroadcastTick = level.getGameTime();
            lastBroadcastRevision = snapshot.revision();
            forceBroadcast = false;
        }

        private void saveCheckpoint(ServerLevel level, LiveRaceTimingSnapshot snapshot) {
            List<LiveRaceTimingData.SavedParticipant> saved = snapshot.rows().stream().map(row ->
                new LiveRaceTimingData.SavedParticipant(row.participant().id(), row.participant().kind().ordinal(), row.displayName(),
                    row.completedLaps(), row.routeDistanceMeters(), row.position(), engine.beforeRaceLine(row.participant()), engine.manualLapAdjustment(row.participant()))).toList();
            LiveRaceTimingData.get(level).update(new LiveRaceTimingData.Checkpoint(true, snapshot.active(), snapshot.suspensionReason(),
                sessionId, sessionName, trackId, routeId, surveyRevision, lapLimit, List.copyOf(eligibleParticipants), snapshot.revision(), saved));
        }

        private LiveRaceTimingSnapshot decoratedSnapshot(ServerLevel level) {
            List<RaceTimingRow> rows = engineSnapshot == null ? List.of() : engineSnapshot.rows().stream()
                .map(row -> level.getEntity(row.entityId()) instanceof OpenwheelCarEntity car
                    ? row.withSectors(car.surveySectorPerformance(row.participant().id(), routeId, sessionId)) : row)
                .toList();
            List<RacePositionChange> changes = engineSnapshot == null ? List.of() : engineSnapshot.recentPositionChanges();
            long revision = engineSnapshot == null ? engine.revision() : engineSnapshot.revision();
            return new LiveRaceTimingSnapshot(active, suspensionReason, sessionId, sessionName, weekendName, sessionType,
                trackId, routeId, revision,
                level.getGameTime(), route.length(), rows, changes, lapLimit, remainingRaceTicks);
        }
    }

    private static RaceProgressConfidence confidence(SurveyRouteLocalizer.Status status) {
        return switch (status) {
            case TRACKED -> RaceProgressConfidence.CONFIRMED;
            case LOW_CONFIDENCE -> RaceProgressConfidence.DEGRADED;
            case AMBIGUOUS -> RaceProgressConfidence.AMBIGUOUS;
            case UNTRACKED -> RaceProgressConfidence.UNTRACKED;
        };
    }

    private record Participant(RaceParticipantKey key, String name, int initialOrderHint) {
    }

    private static final class LocalizedParticipant {
        private final SurveyRouteLocalizer.State localizer = new SurveyRouteLocalizer.State();
        private double lastRouteDistance;
    }
}
