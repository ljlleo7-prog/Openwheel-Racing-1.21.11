package com.openwheelracing.content.race;

import com.openwheelracing.content.track.survey.SurveyRouteLocalizer;
import com.openwheelracing.content.track.survey.SurveySectorLayout;

import java.util.ArrayList;
import java.util.List;

/** Interpolates ordered crossings on the same surveyed progress used by live lap delta. */
public final class SurveySplitTiming {
    private final SurveySectorLayout layout;
    private final long sessionId;
    private final int[] crossings;
    private int reached;
    private double previousDistance = Double.NaN;
    private int previousMillis;
    private double progress = Double.NaN;
    private boolean missedBreak;

    public SurveySplitTiming(SurveySectorLayout layout, long sessionId) {
        this.layout = layout;
        this.sessionId = sessionId;
        crossings = new int[layout.minisectorCount() + 1];
    }

    public SurveySectorLayout layout() { return layout; }
    public long sessionId() { return sessionId; }

    public List<Integer> sample(LapProfileCollector.Latest sample, double movedMeters) {
        if (missedBreak || !sample.active() || reached >= layout.minisectorCount() - 1) return List.of();
        if (sample.status() != SurveyRouteLocalizer.Status.TRACKED
            && sample.status() != SurveyRouteLocalizer.Status.LOW_CONFIDENCE) {
            previousDistance = Double.NaN;
            return List.of();
        }

        double length = layout.length();
        double distance = layout.distanceFromFinish(sample.routeDistance());
        int millis = sample.elapsedMillis();
        if (!Double.isFinite(previousDistance)) {
            double anchor = Double.isFinite(progress) ? progress : 0;
            progress = distance + Math.round((anchor - distance) / length) * length;
            if (progress >= layout.minisectorEnd(reached + 1)) missedBreak = true;
            previousDistance = distance;
            previousMillis = millis;
            return List.of();
        }
        if (millis < previousMillis) return List.of();
        double delta = distance - previousDistance;
        delta -= Math.round(delta / length) * length;
        double start = progress;
        progress += delta;
        int startMillis = previousMillis;
        previousDistance = distance;
        previousMillis = millis;

        // Reacquisition can jump between nearby branches of the route.
        if (delta <= 0 || delta > Math.min(80, 2 * movedMeters + 3)) {
            if (progress >= layout.minisectorEnd(reached + 1)) missedBreak = true;
            return List.of();
        }
        List<Integer> splits = new ArrayList<>();
        while (reached < layout.minisectorCount() - 1 && layout.minisectorEnd(reached + 1) <= progress) {
            double fraction = (layout.minisectorEnd(reached + 1) - start) / delta;
            int crossing = (int) Math.round(startMillis + fraction * (millis - startMillis));
            if (fraction < 0 || crossing <= crossings[reached]) {
                missedBreak = true;
                break;
            }
            crossings[++reached] = crossing;
            splits.add(reached);
        }
        return splits;
    }

    public SurveySectorTimes finish(int lapMillis) {
        if (missedBreak || reached != layout.minisectorCount() - 1 || lapMillis <= crossings[reached]) return null;
        crossings[++reached] = lapMillis;
        int first = crossings[layout.sectorEnd(1)];
        int second = crossings[layout.sectorEnd(2)];
        return new SurveySectorTimes(layout.id(), List.of(first, second - first, lapMillis - second));
    }

    public int cumulativeMillis(int minisector) { return crossings[minisector]; }
    public int minisectorMillis(int minisector) { return crossings[minisector] - crossings[minisector - 1]; }
    public int sectorMillis(int sector) {
        int start = sector == 1 ? 0 : layout.sectorEnd(sector - 1);
        return crossings[layout.sectorEnd(sector)] - crossings[start];
    }

    public String minisectorKey(int minisector) { return layout.id() + ":mini:" + minisector; }
}
