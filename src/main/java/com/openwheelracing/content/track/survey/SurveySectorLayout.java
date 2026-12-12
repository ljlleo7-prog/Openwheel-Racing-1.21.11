package com.openwheelracing.content.track.survey;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.openwheelracing.content.race.OWRLapProfiles.BestLapProfile;
import com.openwheelracing.content.track.TrackDefinition;
import com.openwheelracing.content.track.TrackDefinition.StartFinishLine;
import com.openwheelracing.content.track.TrackDefinition.StewardLineType;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

/** Break distances are measured forward from the configured finish. */
public record SurveySectorLayout(UUID id, UUID routeId, StartFinishLine finish, double origin, double length,
                                 List<Double> breaks, int sectorOneEnd, int sectorTwoEnd) {
    public static final double MIN_BREAK_GAP = 0.01;
    public static final int MAX_MINISECTORS = 8192;
    private static final double MIN_DEFAULT_LENGTH = 150;
    private static final double MAX_DEFAULT_LENGTH = 300;
    private static final int TARGET_MILLIS = 4000;

    public static final Codec<SurveySectorLayout> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        TrackDefinition.UUID_CODEC.fieldOf("id").forGetter(SurveySectorLayout::id),
        TrackDefinition.UUID_CODEC.fieldOf("route_id").forGetter(SurveySectorLayout::routeId),
        StartFinishLine.CODEC.fieldOf("finish").forGetter(SurveySectorLayout::finish),
        Codec.DOUBLE.fieldOf("origin").forGetter(SurveySectorLayout::origin),
        Codec.DOUBLE.fieldOf("length").forGetter(SurveySectorLayout::length),
        Codec.DOUBLE.listOf(2, MAX_MINISECTORS - 1).fieldOf("breaks").forGetter(SurveySectorLayout::breaks),
        Codec.INT.fieldOf("sector_one_end").forGetter(SurveySectorLayout::sectorOneEnd),
        Codec.INT.fieldOf("sector_two_end").forGetter(SurveySectorLayout::sectorTwoEnd)
    ).apply(instance, SurveySectorLayout::new));

    public SurveySectorLayout {
        breaks = List.copyOf(breaks);
        if (!(origin >= 0 && origin < length) || !Double.isFinite(length)
            || breaks.size() >= MAX_MINISECTORS || sectorOneEnd < 1 || sectorTwoEnd <= sectorOneEnd
            || sectorTwoEnd > breaks.size()) throw new IllegalArgumentException("Invalid survey sector layout");
        double previous = 0;
        for (double distance : breaks) {
            if (!(distance >= previous + MIN_BREAK_GAP && distance <= length - MIN_BREAK_GAP)) {
                throw new IllegalArgumentException("Minisector breaks must be ordered and inside the surveyed lap");
            }
            previous = distance;
        }
    }

    public static Optional<SurveySectorLayout> initialize(TrackDefinition track, SurveyRoute route, BestLapProfile reference) {
        if (track.startFinish().isEmpty() || route.nodes().size() < 2 || !Double.isFinite(route.length())
            || route.length() < 3 * MIN_BREAK_GAP) return Optional.empty();
        boolean legacyCheckpoints = track.schemaVersion() < TrackDefinition.SURVEY_TIMING_SCHEMA;
        var legacyLines = track.stewardLines().stream()
            .filter(line -> line.type() == StewardLineType.SECTOR_SPLIT || legacyCheckpoints && line.type() == StewardLineType.CHECKPOINT)
            .toList();
        if (legacyLines.isEmpty() && reference == null) return Optional.empty();
        StartFinishLine finish = track.startFinish().orElseThrow();
        SurveyRouteModel model = route.toModel();
        double origin = nearest(model, finish.left(), finish.right(), finish.headingRadians());
        TreeSet<Double> projected = new TreeSet<>();
        for (var line : legacyLines) {
            double distance = wrap(nearest(model, line.left(), line.right(), line.headingRadians()) - origin, route.length());
            if (distance >= MIN_BREAK_GAP && distance <= route.length() - MIN_BREAK_GAP
                && projected.size() < MAX_MINISECTORS - 1) projected.add(distance);
        }
        List<Double> breaks = new ArrayList<>();
        for (double distance : projected) {
            if (breaks.isEmpty() || distance >= breaks.getLast() + MIN_BREAK_GAP) breaks.add(distance);
        }
        if (breaks.isEmpty() && reference != null) breaks = defaultBreaks(route.length(), origin, reference);
        if (breaks.isEmpty()) return Optional.empty();

        // Preserve legacy breaks. Add only the breaks needed to make three nonempty sectors.
        while (breaks.size() < 2) {
            int longest = 0;
            double longestLength = 0;
            for (int index = 0; index <= breaks.size(); index++) {
                double start = index == 0 ? 0 : breaks.get(index - 1);
                double end = index == breaks.size() ? route.length() : breaks.get(index);
                if (end - start > longestLength) {
                    longest = index;
                    longestLength = end - start;
                }
            }
            double start = longest == 0 ? 0 : breaks.get(longest - 1);
            breaks.add(longest, start + longestLength / 2);
        }

        int[] ends = bestSectorEnds(breaks, route.length());
        return Optional.of(new SurveySectorLayout(UUID.randomUUID(), route.routeId(), finish, origin, route.length(), breaks, ends[0], ends[1]));
    }

    private static List<Double> defaultBreaks(double length, double origin, BestLapProfile reference) {
        int lowerCount = Math.clamp((int) Math.ceil(length / MAX_DEFAULT_LENGTH), 3, MAX_MINISECTORS);
        int upperCount = Math.clamp((int) Math.floor(length / MIN_DEFAULT_LENGTH), lowerCount, MAX_MINISECTORS);
        int count = Math.clamp((int) Math.round(reference.lapMillis() / (double) TARGET_MILLIS), lowerCount, upperCount);
        double minimum = Math.min(MIN_DEFAULT_LENGTH, length / count);
        double maximum = Math.max(MAX_DEFAULT_LENGTH, length / count);
        List<Double> breaks = new ArrayList<>(count - 1);
        double previous = 0;
        int originMillis = reference.referenceMillis(origin);
        for (int index = 1; index < count; index++) {
            int remaining = count - index;
            double low = Math.max(previous + minimum, length - remaining * maximum);
            double high = Math.max(low, Math.min(previous + maximum, length - remaining * minimum));
            double target = index * (reference.lapMillis() / (double) count);
            for (int iteration = 0; iteration < 24 && high - low > 0.001; iteration++) {
                double midpoint = (low + high) / 2;
                int elapsed = Math.floorMod(reference.referenceMillis(origin + midpoint) - originMillis, reference.lapMillis());
                if (elapsed < target) low = midpoint;
                else high = midpoint;
            }
            previous = (low + high) / 2;
            breaks.add(previous);
        }
        return breaks;
    }

    /** Minimize the sum of squared deviations from one third of the surveyed distance. */
    static int[] bestSectorEnds(List<Double> breaks, double length) {
        int first = 0;
        int second = 1;
        int candidate = 1;
        double best = Double.POSITIVE_INFINITY;
        for (int index = 0; index < breaks.size() - 1; index++) {
            double a = breaks.get(index);
            double idealSecond = (length + a) / 2;
            candidate = Math.max(candidate, index + 1);
            while (candidate + 1 < breaks.size()
                && Math.abs(breaks.get(candidate + 1) - idealSecond) < Math.abs(breaks.get(candidate) - idealSecond)) candidate++;
            double b = breaks.get(candidate);
            double third = length / 3;
            double error = square(a - third) + square(b - a - third) + square(length - b - third);
            if (error < best) {
                first = index;
                second = candidate;
                best = error;
            }
        }
        return new int[]{first + 1, second + 1};
    }

    private static double square(double value) { return value * value; }

    private static double nearest(SurveyRouteModel route, TrackDefinition.Point3 left, TrackDefinition.Point3 right, double heading) {
        SurveyRouteModel.Point midpoint = new SurveyRouteModel.Point(
            (left.x() + right.x()) / 2, (left.y() + right.y()) / 2, (left.z() + right.z()) / 2);
        SurveyRouteGeometry.Candidate nearest = null;
        double error = Double.POSITIVE_INFINITY;
        for (int index = 0; index < route.nodes().size(); index++) {
            var candidate = SurveyRouteGeometry.project(route, midpoint, heading, index);
            double distance = square(candidate.horizontalDistance()) + square(candidate.verticalDelta());
            if (distance < error || distance == error && nearest != null && candidate.score() < nearest.score()) {
                nearest = candidate;
                error = distance;
            }
        }
        return nearest == null ? 0 : nearest.distanceAlongRoute();
    }

    public double distanceFromFinish(double routeDistance) { return wrap(routeDistance - origin, length); }

    private static double wrap(double distance, double length) {
        double wrapped = distance % length;
        return wrapped < 0 ? wrapped + length : wrapped;
    }

    public int minisectorCount() { return breaks.size() + 1; }

    public double minisectorEnd(int minisector) {
        return minisector == minisectorCount() ? length : breaks.get(minisector - 1);
    }

    public int sectorEnd(int sector) {
        return switch (sector) {
            case 1 -> sectorOneEnd;
            case 2 -> sectorTwoEnd;
            case 3 -> minisectorCount();
            default -> throw new IllegalArgumentException("Sector must be 1–3");
        };
    }

    public SurveySectorLayout withMinisectorEnd(int minisector, double distance) {
        if (minisector < 1 || minisector >= minisectorCount()) throw new IllegalArgumentException("The finish boundary is fixed");
        if (Math.abs(distance - breaks.get(minisector - 1)) <= 0.0005) return this;
        List<Double> updated = new ArrayList<>(breaks);
        updated.set(minisector - 1, distance);
        return new SurveySectorLayout(UUID.randomUUID(), routeId, finish, origin, length, updated, sectorOneEnd, sectorTwoEnd);
    }

    public SurveySectorLayout withSectorEnd(int sector, double distance) {
        if (sector < 1 || sector > 2) throw new IllegalArgumentException("Sector 3 ends at the finish");
        int end = sectorEnd(sector);
        for (int index = 0; index < breaks.size(); index++) {
            if (Math.abs(distance - breaks.get(index)) <= 0.0005) {
                int boundary = index + 1;
                if (boundary == end) return this;
                return new SurveySectorLayout(UUID.randomUUID(), routeId, finish, origin, length, breaks,
                    sector == 1 ? boundary : sectorOneEnd, sector == 2 ? boundary : sectorTwoEnd);
            }
        }
        return withMinisectorEnd(end, distance);
    }
}
