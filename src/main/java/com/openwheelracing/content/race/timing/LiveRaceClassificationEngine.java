package com.openwheelracing.content.race.timing;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class LiveRaceClassificationEngine {
    public static final double DEFAULT_REFERENCE_SPACING_METERS = 4.0;
    public static final double DEFAULT_SWAP_MARGIN_METERS = 1.5;
    public static final int DEFAULT_SWAP_CONFIRMATION_TICKS = 4;
    public static final int MAX_REFERENCE_HISTORY = 2048;
    public static final int MAX_POSITION_CHANGES = 32;
    private static final double MAX_ACCEPTED_FORWARD_METERS = 80.0;
    private static final double MAX_RECOVERY_SPEED_METERS_PER_SECOND = 130.0;
    private static final double RECOVERY_DISTANCE_ALLOWANCE_METERS = 8.0;
    private static final double SEAM_ZONE = 0.25;
    private static final long STALE_AFTER_MILLIS = 5_000L;
    private static final long MISSING_RETIREMENT_TICKS = 6_000L;

    private final double referenceSpacingMeters;
    private final double swapMarginMeters;
    private final int swapConfirmationTicks;
    private final Map<RaceParticipantKey, ParticipantState> participants = new HashMap<>();
    private record GapPair(RaceParticipantKey ahead, RaceParticipantKey behind) { }
    private final Map<GapPair, RaceGap> measuredGaps = new HashMap<>();
    private final Deque<RacePositionChange> positionChanges = new ArrayDeque<>();
    private List<RaceParticipantKey> stableOrder = List.of();
    private List<RaceParticipantKey> pendingOrder = List.of();
    private int pendingOrderTicks;
    private long revision;
    private boolean gridStart;
    private boolean raceContinuity;
    private long lastServerTick;
    private double routeLengthMeters;
    private java.util.UUID trackId = new java.util.UUID(0L, 0L);
    private java.util.UUID routeId = new java.util.UUID(0L, 0L);

    public LiveRaceClassificationEngine() {
        this(DEFAULT_REFERENCE_SPACING_METERS, DEFAULT_SWAP_MARGIN_METERS, DEFAULT_SWAP_CONFIRMATION_TICKS);
    }

    public LiveRaceClassificationEngine(double referenceSpacingMeters, double swapMarginMeters, int swapConfirmationTicks) {
        if (!(referenceSpacingMeters > 0.0) || !(swapMarginMeters >= 0.0) || swapConfirmationTicks < 1) {
            throw new IllegalArgumentException("Invalid race timing parameters");
        }
        this.referenceSpacingMeters = referenceSpacingMeters;
        this.swapMarginMeters = swapMarginMeters;
        this.swapConfirmationTicks = swapConfirmationTicks;
    }

    /** Re-anchor cars moved during a stoppage without awarding laps or interpolating stopped time. */
    public void resumeAt(List<RaceTimingObservation> observations) {
        measuredGaps.clear();
        pendingOrder = List.of();
        pendingOrderTicks = 0;
        for (RaceTimingObservation observation : observations) {
            ParticipantState state = participants.get(observation.participant());
            if (state == null || !observation.confidence().canInitiatePositionChange()) continue;
            double distance = ParticipantState.wrap(observation.routeDistanceMeters(), routeLengthMeters);
            boolean relocated = Math.abs(distance - state.routeDistanceMeters) > 1.0;
            state.routeDistanceMeters = distance;
            if (relocated) state.beforeRaceLine = distance > routeLengthMeters * 0.5;
            state.absoluteProgressMeters = (state.completedLaps - (state.beforeRaceLine ? 1 : 0)) * routeLengthMeters + distance;
            state.previousAbsoluteProgressMeters = state.absoluteProgressMeters;
            state.previousMillis = observation.preciseMillis();
            state.lastAcceptedMillis = observation.preciseMillis();
            state.missingSinceTick = -1L;
            state.referenceTimes.clear();
        }
    }

    public LiveRaceTimingSnapshot advance(double routeLengthMeters, long serverTick, long preciseMillis, List<RaceTimingObservation> observations) {
        if (!(routeLengthMeters > 0.0) || !Double.isFinite(routeLengthMeters)) {
            throw new IllegalArgumentException("Route length must be positive and finite");
        }
        if (this.routeLengthMeters != routeLengthMeters) {
            reset(routeLengthMeters);
        }
        lastServerTick = serverTick;
        Map<RaceParticipantKey, RaceTimingObservation> current = new HashMap<>();
        for (RaceTimingObservation observation : observations) {
            if (observation.participant() == null) {
                continue;
            }
            current.put(observation.participant(), observation);
        }
        for (ParticipantState state : participants.values()) {
            if (!current.containsKey(state.key)) {
                state.markMissing(serverTick);
            }
        }
        participants.entrySet().removeIf(entry -> !raceContinuity && entry.getValue().missingSinceTick >= 0L
            && serverTick - entry.getValue().missingSinceTick > MISSING_RETIREMENT_TICKS);
        for (RaceTimingObservation observation : current.values()) {
            ParticipantState state = participants.computeIfAbsent(observation.participant(), key -> new ParticipantState(key));
            state.observe(observation, routeLengthMeters, preciseMillis, referenceSpacingMeters, gridStart);
        }

        List<RaceParticipantKey> rawOrder = participants.values().stream()
            .sorted(rawComparator())
            .map(state -> state.key)
            .toList();
        if (raceContinuity) rawOrder = retainUncertainOrder(rawOrder);
        if (!new HashSet<>(stableOrder).equals(new HashSet<>(rawOrder))) {
            stableOrder = rawOrder;
            pendingOrder = List.of();
            pendingOrderTicks = 0;
            for (int index = 0; index < stableOrder.size(); index++) {
                ParticipantState state = participants.get(stableOrder.get(index));
                if (state != null) {
                    state.lastPosition = index + 1;
                    state.lastPositionChange = 0;
                }
            }
        } else {
            updateStableOrder(rawOrder, current, serverTick);
        }
        revision++;
        return snapshot(serverTick, current);
    }

    /** Grid cars behind the line begin at negative progress; their first crossing completes zero laps. */
    public void setGridStart(boolean gridStart) {
        this.gridStart = gridStart;
    }

    /** Race sensor loss is provisional, never an implicit retirement or overtake. */
    public void setRaceContinuity(boolean enabled) {
        raceContinuity = enabled;
    }

    private List<RaceParticipantKey> retainUncertainOrder(List<RaceParticipantKey> rawOrder) {
        if (!new HashSet<>(stableOrder).equals(new HashSet<>(rawOrder))) return rawOrder;
        List<RaceParticipantKey> result = new ArrayList<>(rawOrder);
        // Pin uncertain rows only within equal-lap groups. Never hide proven lap credit.
        Set<Integer> lapGroups = new HashSet<>();
        for (RaceParticipantKey key : rawOrder) lapGroups.add(participants.get(key).completedLaps);
        for (int laps : lapGroups) {
            List<Integer> slots = new ArrayList<>();
            List<RaceParticipantKey> previous = new ArrayList<>();
            for (int i = 0; i < rawOrder.size(); i++) {
                if (participants.get(rawOrder.get(i)).completedLaps == laps) slots.add(i);
            }
            for (RaceParticipantKey key : stableOrder) {
                if (participants.get(key).completedLaps == laps) previous.add(key);
            }
            Set<RaceParticipantKey> pinned = new HashSet<>();
            for (int i = 0; i < previous.size(); i++) {
                RaceParticipantKey key = previous.get(i);
                if (participants.get(key).confidence != RaceProgressConfidence.CONFIRMED) {
                    result.set(slots.get(i), key);
                    pinned.add(key);
                }
            }
            var reliable = rawOrder.stream().filter(key -> participants.get(key).completedLaps == laps && !pinned.contains(key)).iterator();
            for (int i = 0; i < slots.size(); i++) {
                if (!pinned.contains(previous.get(i))) result.set(slots.get(i), reliable.next());
            }
        }
        return List.copyOf(result);
    }

    public void reset(double routeLengthMeters) {
        this.routeLengthMeters = routeLengthMeters;
        participants.clear();
        measuredGaps.clear();
        stableOrder = List.of();
        pendingOrder = List.of();
        pendingOrderTicks = 0;
        positionChanges.clear();
        revision++;
    }

    public LiveRaceTimingSnapshot currentSnapshot(long serverTick) {
        return snapshot(serverTick, Map.of());
    }

    /** Raises the recorded lap floor and anchors the tracker at that known finish passage. */
    public boolean reconcileCompletedLaps(RaceParticipantKey participant, int completedLaps) {
        ParticipantState state = participants.get(participant);
        if (state == null) return false;
        completedLaps = (int) Math.clamp((long) completedLaps + state.manualLapAdjustment, 0, Integer.MAX_VALUE);
        if (completedLaps <= state.completedLaps) {
            return false;
        }
        state.completedLaps = completedLaps;
        state.initialized = true;
        state.beforeRaceLine = false;
        // The new record proves a finish, not another lap at the last localized position.
        // Retaining a pre-line position here lets the next observation count it again.
        state.routeDistanceMeters = 0;
        state.absoluteProgressMeters = completedLaps * routeLengthMeters + state.routeDistanceMeters;
        state.previousAbsoluteProgressMeters = state.absoluteProgressMeters;
        state.latestReferenceIndex = (long) Math.floor(state.absoluteProgressMeters / referenceSpacingMeters);
        state.referenceTimes.clear();
        measuredGaps.keySet().removeIf(pair -> pair.ahead().equals(participant) || pair.behind().equals(participant));
        state.previousMillis = Long.MIN_VALUE;
        if (raceContinuity) {
            List<RaceParticipantKey> order = participants.values().stream().sorted(rawComparator()).map(value -> value.key).toList();
            order = retainUncertainOrder(order);
            if (!stableOrder.equals(order)) applyOrder(order, lastServerTick);
        }
        revision++;
        return true;
    }

    /** Applies an explicit director correction immediately, retaining it during record reconciliation. */
    public boolean adjustCompletedLaps(RaceParticipantKey participant, int delta) {
        ParticipantState state = participants.get(participant);
        if (state == null || !state.initialized || (delta != -1 && delta != 1)) return false;
        long target = (long) state.completedLaps + delta;
        if (target < 0 || target > Integer.MAX_VALUE) return false;
        state.completedLaps = (int) target;
        state.manualLapAdjustment += delta;
        state.absoluteProgressMeters = (state.completedLaps - (state.beforeRaceLine ? 1 : 0)) * routeLengthMeters + state.routeDistanceMeters;
        state.previousAbsoluteProgressMeters = state.absoluteProgressMeters;
        state.latestReferenceIndex = (long) Math.floor(state.absoluteProgressMeters / referenceSpacingMeters);
        state.referenceTimes.clear();
        measuredGaps.keySet().removeIf(pair -> pair.ahead().equals(participant) || pair.behind().equals(participant));
        state.previousMillis = Long.MIN_VALUE;
        stableOrder = participants.values().stream().sorted(rawComparator()).map(value -> value.key).toList();
        pendingOrder = List.of();
        pendingOrderTicks = 0;
        revision++;
        return true;
    }

    public boolean beforeRaceLine(RaceParticipantKey participant) {
        ParticipantState state = participants.get(participant);
        return state != null && state.beforeRaceLine;
    }

    public int manualLapAdjustment(RaceParticipantKey participant) {
        ParticipantState state = participants.get(participant);
        return state == null ? 0 : state.manualLapAdjustment;
    }

    public void restore(double routeLengthMeters, List<RestoredProgress> restored) {
        reset(routeLengthMeters);
        List<RestoredProgress> ordered = restored.stream()
            .sorted(Comparator.comparingInt(RestoredProgress::stablePosition).thenComparing(progress -> progress.participant().id()))
            .toList();
        List<RaceParticipantKey> order = new ArrayList<>();
        for (RestoredProgress progress : ordered) {
            ParticipantState state = new ParticipantState(progress.participant());
            state.displayName = progress.displayName();
            state.completedLaps = Math.max(0, progress.completedLaps());
            state.manualLapAdjustment = progress.manualLapAdjustment();
            state.routeDistanceMeters = ParticipantState.wrap(progress.routeDistanceMeters(), routeLengthMeters);
            state.beforeRaceLine = progress.beforeRaceLine();
            state.absoluteProgressMeters = (state.completedLaps - (state.beforeRaceLine ? 1 : 0)) * routeLengthMeters + state.routeDistanceMeters;
            state.previousAbsoluteProgressMeters = state.absoluteProgressMeters;
            state.latestReferenceIndex = (long) Math.floor(state.absoluteProgressMeters / referenceSpacingMeters);
            state.confidence = RaceProgressConfidence.STALE;
            state.initialized = true;
            state.lastPosition = Math.max(1, progress.stablePosition());
            participants.put(progress.participant(), state);
            order.add(progress.participant());
        }
        stableOrder = List.copyOf(order);
    }

    public record RestoredProgress(RaceParticipantKey participant, String displayName, int completedLaps,
                                   double routeDistanceMeters, int stablePosition, boolean beforeRaceLine, int manualLapAdjustment) {
        public RestoredProgress(RaceParticipantKey participant, String displayName, int completedLaps,
                                double routeDistanceMeters, int stablePosition, boolean beforeRaceLine) {
            this(participant, displayName, completedLaps, routeDistanceMeters, stablePosition, beforeRaceLine, 0);
        }
        public RestoredProgress(RaceParticipantKey participant, String displayName, int completedLaps,
                                double routeDistanceMeters, int stablePosition) {
            this(participant, displayName, completedLaps, routeDistanceMeters, stablePosition, false);
        }
    }

    public void ensureRevisionAfter(long previousRevision) {
        revision = Math.max(revision, previousRevision + 1L);
    }

    public long revision() {
        return revision;
    }

    private void updateStableOrder(List<RaceParticipantKey> rawOrder, Map<RaceParticipantKey, RaceTimingObservation> observations, long serverTick) {
        if (stableOrder.isEmpty()) {
            stableOrder = rawOrder;
            pendingOrder = List.of();
            pendingOrderTicks = 0;
            return;
        }
        if (stableOrder.equals(rawOrder)) {
            pendingOrder = List.of();
            pendingOrderTicks = 0;
            return;
        }
        if (hasClearConfirmedChange(rawOrder, observations)) {
            applyOrder(rawOrder, serverTick);
            return;
        }
        if (!pendingOrder.equals(rawOrder)) {
            pendingOrder = List.copyOf(rawOrder);
            pendingOrderTicks = 1;
        } else {
            pendingOrderTicks++;
        }
        if (pendingOrderTicks >= swapConfirmationTicks) {
            applyOrder(rawOrder, serverTick);
        }
    }

    private boolean hasClearConfirmedChange(List<RaceParticipantKey> rawOrder, Map<RaceParticipantKey, RaceTimingObservation> observations) {
        for (int index = 0; index < rawOrder.size(); index++) {
            RaceParticipantKey key = rawOrder.get(index);
            int previousIndex = stableOrder.indexOf(key);
            if (previousIndex < 0 || previousIndex == index) {
                continue;
            }
            ParticipantState state = participants.get(key);
            RaceTimingObservation observation = observations.get(key);
            if (state != null && observation != null && observation.confidence().canInitiatePositionChange()) {
                RaceParticipantKey displaced = index < stableOrder.size() ? stableOrder.get(index) : null;
                ParticipantState other = displaced == null ? null : participants.get(displaced);
                if (other == null || state.absoluteProgressMeters - other.absoluteProgressMeters > swapMarginMeters) {
                    return true;
                }
            }
        }
        return false;
    }

    private void applyOrder(List<RaceParticipantKey> nextOrder, long serverTick) {
        Map<RaceParticipantKey, Integer> oldPositions = positions(stableOrder);
        stableOrder = List.copyOf(nextOrder);
        pendingOrder = List.of();
        pendingOrderTicks = 0;
        for (int index = 0; index < stableOrder.size(); index++) {
            RaceParticipantKey key = stableOrder.get(index);
            int oldPosition = oldPositions.getOrDefault(key, index + 1);
            int newPosition = index + 1;
            if (oldPosition != newPosition) {
                ParticipantState state = participants.get(key);
                if (state != null) {
                    state.lastPositionChange = oldPosition - newPosition;
                    state.lastPosition = newPosition;
                    positionChanges.addLast(new RacePositionChange(key, state.displayName, oldPosition, newPosition,
                        state.completedLaps, state.routeDistanceMeters, serverTick));
                }
            }
        }
        while (positionChanges.size() > MAX_POSITION_CHANGES) {
            positionChanges.removeFirst();
        }
    }

    private LiveRaceTimingSnapshot snapshot(long serverTick, Map<RaceParticipantKey, RaceTimingObservation> observations) {
        List<RaceTimingRow> rows = new ArrayList<>();
        Map<RaceParticipantKey, Integer> positions = positions(stableOrder);
        RaceParticipantKey leader = stableOrder.isEmpty() ? null : stableOrder.getFirst();
        ParticipantState leaderState = leader == null ? null : participants.get(leader);
        for (int index = 0; index < stableOrder.size(); index++) {
            RaceParticipantKey key = stableOrder.get(index);
            ParticipantState state = participants.get(key);
            if (state == null) {
                continue;
            }
            RaceParticipantKey ahead = index == 0 ? null : stableOrder.get(index - 1);
            ParticipantState aheadState = ahead == null ? null : participants.get(ahead);
            RaceGap gap = gapBetween(leaderState, state);
            RaceGap interval = gapBetween(aheadState, state);
            int change = state.lastPositionChange;
            rows.add(new RaceTimingRow(index + 1, key, state.displayName, state.entityId, state.completedLaps, state.routeDistanceMeters,
                state.absoluteProgressMeters, state.confidence, gap, interval, change));
            state.lastPosition = positions.getOrDefault(key, index + 1);
        }
        return new LiveRaceTimingSnapshot(true, "", 0L, "", stateTrackId(), stateRouteId(), revision, serverTick, routeLengthMeters,
            rows, List.copyOf(positionChanges));
    }

    private RaceGap gapBetween(ParticipantState ahead, ParticipantState behind) {
        if (ahead == null || ahead == behind) return RaceGap.leader();
        GapPair pair = new GapPair(ahead.key, behind.key);
        RaceGap previous = measuredGaps.getOrDefault(pair, RaceGap.unavailable());
        // Uncertain observations must not erase a measured interval or invent a lap deficit.
        if (!ahead.confidence.canInitiatePositionChange() || !behind.confidence.canInitiatePositionChange()
            || ahead.absoluteProgressMeters < behind.absoluteProgressMeters) return previous;
        double distance = ahead.absoluteProgressMeters - behind.absoluteProgressMeters;
        int wholeLaps = (int) Math.floor(distance / routeLengthMeters);
        if (wholeLaps > 0) {
            RaceGap gap = RaceGap.laps(wholeLaps);
            measuredGaps.put(pair, gap);
            return gap;
        }
        // A completed-lap counter difference at the finish is not a full lap of separation.
        // Search absolute (unwrapped) references so the time interval continues across that seam.
        for (var reference : behind.referenceTimes.descendingMap().entrySet()) {
            Long aheadMillis = ahead.referenceTimes.get(reference.getKey());
            if (aheadMillis != null && reference.getValue() >= aheadMillis) {
                RaceGap gap = RaceGap.time(reference.getValue() - aheadMillis);
                measuredGaps.put(pair, gap);
                return gap;
            }
        }
        // Keep only a compatible time measurement after a car unlaps itself.
        return previous.type() == RaceGap.Type.TIME_MILLIS ? previous : RaceGap.unavailable();
    }

    private UUID stateTrackId() {
        return participants.values().stream().findFirst().map(state -> state.trackId).orElse(new UUID(0L, 0L));
    }

    private UUID stateRouteId() {
        return participants.values().stream().findFirst().map(state -> state.routeId).orElse(new UUID(0L, 0L));
    }

    private Comparator<ParticipantState> rawComparator() {
        return Comparator.comparingDouble((ParticipantState state) -> state.absoluteProgressMeters).reversed()
            .thenComparingInt(state -> confidenceRank(state.confidence))
            .thenComparingInt(state -> state.initialOrderHint)
            .thenComparing(state -> state.key.id());
    }

    private static int confidenceRank(RaceProgressConfidence confidence) {
        return switch (confidence) {
            case CONFIRMED -> 0;
            case DEGRADED -> 1;
            case AMBIGUOUS -> 2;
            case UNTRACKED -> 3;
            case STALE -> 4;
        };
    }

    private static Map<RaceParticipantKey, Integer> positions(List<RaceParticipantKey> order) {
        Map<RaceParticipantKey, Integer> positions = new HashMap<>();
        for (int index = 0; index < order.size(); index++) {
            positions.put(order.get(index), index + 1);
        }
        return positions;
    }

    private static final class ParticipantState {
        private final RaceParticipantKey key;
        private final java.util.NavigableMap<Long, Long> referenceTimes = new java.util.TreeMap<>();
        private String displayName = "";
        private int entityId;
        private int initialOrderHint = Integer.MAX_VALUE;
        private int completedLaps;
        private int manualLapAdjustment;
        private boolean beforeRaceLine;
        private double routeDistanceMeters;
        private double absoluteProgressMeters;
        private double previousAbsoluteProgressMeters;
        private long previousMillis = Long.MIN_VALUE;
        private long lastAcceptedMillis;
        private long latestReferenceIndex = -1L;
        private RaceProgressConfidence confidence = RaceProgressConfidence.STALE;
        private int lastPosition;
        private int lastPositionChange;
        private boolean initialized;
        private long missingSinceTick = -1L;
        private UUID trackId = new UUID(0L, 0L);
        private UUID routeId = new UUID(0L, 0L);

        private ParticipantState(RaceParticipantKey key) {
            this.key = key;
        }

        private void observe(RaceTimingObservation observation, double routeLength, long fallbackMillis, double referenceSpacing, boolean gridStart) {
            missingSinceTick = -1L;
            displayName = observation.displayName();
            entityId = observation.entityId();
            initialOrderHint = observation.initialOrderHint();
            RaceProgressConfidence nextConfidence = observation.confidence();
            long now = observation.preciseMillis() == 0L ? fallbackMillis : observation.preciseMillis();
            double distance = wrap(observation.routeDistanceMeters(), routeLength);
            boolean plausible = true;
            if (initialized && nextConfidence.canInitiatePositionChange()) {
                double candidateAbsolute = (completedLaps - (beforeRaceLine ? 1 : 0)) * routeLength + distance;
                double forward = candidateAbsolute - absoluteProgressMeters;
                if (forward < -routeLength * 0.5) {
                    candidateAbsolute += routeLength;
                    forward = candidateAbsolute - absoluteProgressMeters;
                }
                double maxAcceptedForward = MAX_ACCEPTED_FORWARD_METERS;
                if (lastAcceptedMillis > 0L && now > lastAcceptedMillis + 50L) {
                    double elapsedSeconds = (now - lastAcceptedMillis) / 1000.0;
                    double recoveryBound = elapsedSeconds * MAX_RECOVERY_SPEED_METERS_PER_SECOND
                        + RECOVERY_DISTANCE_ALLOWANCE_METERS;
                    maxAcceptedForward = Math.max(maxAcceptedForward,
                        Math.min(routeLength * 0.5, recoveryBound));
                }
                if (forward < -1.0 || forward > maxAcceptedForward) {
                    plausible = false;
                    nextConfidence = RaceProgressConfidence.DEGRADED;
                } else if (candidateAbsolute >= absoluteProgressMeters && routeDistanceMeters > routeLength * (1.0 - SEAM_ZONE)
                    && distance <= routeLength * SEAM_ZONE && forward > 0.0) {
                    if (beforeRaceLine) {
                        beforeRaceLine = false;
                    } else {
                        completedLaps++;
                    }
                }
            }
            if (nextConfidence.canInitiatePositionChange() && plausible) {
                if (!initialized) {
                    initialized = true;
                    routeDistanceMeters = distance;
                    beforeRaceLine = gridStart && distance > routeLength * 0.5;
                    absoluteProgressMeters = distance - (beforeRaceLine ? routeLength : 0.0);
                    previousAbsoluteProgressMeters = absoluteProgressMeters;
                    previousMillis = now;
                    lastAcceptedMillis = now;
                    latestReferenceIndex = (long) Math.floor(absoluteProgressMeters / referenceSpacing);
                } else {
                    double candidateAbsolute = (completedLaps - (beforeRaceLine ? 1 : 0)) * routeLength + distance;
                    if (candidateAbsolute >= absoluteProgressMeters) {
                        previousAbsoluteProgressMeters = absoluteProgressMeters;
                        absoluteProgressMeters = candidateAbsolute;
                        routeDistanceMeters = distance;
                        latestReferenceIndex = (long) Math.floor(absoluteProgressMeters / referenceSpacing);
                        addReferenceCrossings(previousAbsoluteProgressMeters, absoluteProgressMeters, previousMillis, now, referenceSpacing, routeLength);
                        previousMillis = now;
                        lastAcceptedMillis = now;
                    }
                }
            }
            confidence = nextConfidence == RaceProgressConfidence.AMBIGUOUS || nextConfidence == RaceProgressConfidence.UNTRACKED
                ? nextConfidence : (nextConfidence == RaceProgressConfidence.DEGRADED ? RaceProgressConfidence.DEGRADED : RaceProgressConfidence.CONFIRMED);
            if (lastAcceptedMillis > 0L && now - lastAcceptedMillis > STALE_AFTER_MILLIS) {
                confidence = RaceProgressConfidence.STALE;
            }
        }

        private void markMissing(long serverTick) {
            if (missingSinceTick < 0L) {
                missingSinceTick = serverTick;
            }
            confidence = RaceProgressConfidence.STALE;
        }

        private void addReferenceCrossings(double previous, double current, long previousMillis, long currentMillis, double spacing, double routeLength) {
            if (previousMillis == Long.MIN_VALUE || current <= previous || current - previous > MAX_ACCEPTED_FORWARD_METERS) {
                return;
            }
            long first = (long) Math.floor(previous / spacing) + 1L;
            long last = (long) Math.floor(current / spacing);
            for (long reference = first; reference <= last; reference++) {
                double fraction = (reference * spacing - previous) / (current - previous);
                long millis = previousMillis + Math.round((currentMillis - previousMillis) * fraction);
                referenceTimes.put(reference, millis);
            }
            long history = Math.max(MAX_REFERENCE_HISTORY, (long) Math.ceil(2.0 * routeLength / spacing));
            long minimum = last - history;
            referenceTimes.headMap(minimum, false).clear();
        }

        private static double wrap(double distance, double length) {
            double wrapped = distance % length;
            return wrapped < 0.0 ? wrapped + length : wrapped;
        }
    }
}
