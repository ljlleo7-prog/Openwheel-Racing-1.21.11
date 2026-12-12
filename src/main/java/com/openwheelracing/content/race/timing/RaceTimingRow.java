package com.openwheelracing.content.race.timing;

import com.openwheelracing.content.race.SectorPerformance;

import java.util.List;

public record RaceTimingRow(
    int position,
    RaceParticipantKey participant,
    String displayName,
    int entityId,
    int completedLaps,
    double routeDistanceMeters,
    double absoluteProgressMeters,
    RaceProgressConfidence confidence,
    RaceGap gapToLeader,
    RaceGap intervalAhead,
    int positionChange,
    List<SectorPerformance> sectors
) {
    public RaceTimingRow(int position, RaceParticipantKey participant, String displayName, int entityId,
                         int completedLaps, double routeDistanceMeters, double absoluteProgressMeters,
                         RaceProgressConfidence confidence, RaceGap gapToLeader, RaceGap intervalAhead, int positionChange) {
        this(position, participant, displayName, entityId, completedLaps, routeDistanceMeters, absoluteProgressMeters,
            confidence, gapToLeader, intervalAhead, positionChange, List.of());
    }

    public RaceTimingRow {
        sectors = List.copyOf(sectors);
        if (participant == null || confidence == null || gapToLeader == null || intervalAhead == null) {
            throw new IllegalArgumentException("Complete timing row data is required");
        }
        displayName = displayName == null ? "" : displayName;
        position = Math.max(1, position);
        completedLaps = Math.max(0, completedLaps);
    }
    public RaceTimingRow withSectors(List<SectorPerformance> sectors) {
        return sectors.isEmpty() ? this : new RaceTimingRow(position, participant, displayName, entityId, completedLaps,
            routeDistanceMeters, absoluteProgressMeters, confidence, gapToLeader, intervalAhead, positionChange, sectors);
    }
}
