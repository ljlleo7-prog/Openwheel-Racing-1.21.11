package com.openwheelracing.content.track.survey;

import com.mojang.serialization.JsonOps;
import com.openwheelracing.content.race.OWRLapProfiles.BestLapProfile;
import com.openwheelracing.content.track.TrackDefinition;
import com.openwheelracing.content.track.TrackDefinition.Point3;
import com.openwheelracing.content.track.TrackDefinition.StartFinishLine;
import com.openwheelracing.content.track.TrackDefinition.StewardLine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.openwheelracing.content.track.TrackDefinition.StewardLineType.CHECKPOINT;
import static com.openwheelracing.content.track.TrackDefinition.StewardLineType.SECTOR_SPLIT;
import static org.junit.jupiter.api.Assertions.*;

class SurveySectorLayoutTest {
    private final UUID trackId = UUID.randomUUID();
    private final SurveyRoute route = new SurveyRoute(UUID.randomUUID(), trackId, List.of(), List.of(
        node(0, 0, 0, 0), node(1, 280, 0, 280), node(2, 280, 100, 380), node(3, 0, 100, 660)),
        760, 4, 1);
    private final TrackDefinition track = TrackDefinition.empty(trackId, "Circuit", "minecraft:overworld")
        .withStartFinish(new StartFinishLine(new Point3(80, 0, -6), new Point3(80, 0, 6), 0));

    @Test
    void migratesExistingBreaksInSurveyOrderFromAuthoredFinish() {
        TrackDefinition legacy = track.withStewardLines(List.of(
            new StewardLine(SECTOR_SPLIT, 3, "", new Point3(35, 0, -4), new Point3(45, 0, 4), 0, 8),
            new StewardLine(CHECKPOINT, 2, "", new Point3(274, 0, 50), new Point3(286, 0, 50), Math.PI / 2, 4),
            new StewardLine(SECTOR_SPLIT, 1, "", new Point3(220, 0, -5), new Point3(220, 0, 7), 0, 40)));
        var saved = TrackDefinition.CODEC.encodeStart(JsonOps.INSTANCE, legacy).getOrThrow().getAsJsonObject();
        saved.remove("schema");
        legacy = TrackDefinition.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        SurveySectorLayout layout = SurveySectorLayout.initialize(legacy, route, null).orElseThrow();
        assertEquals(80, layout.origin(), 0.001);
        assertEquals(List.of(140.0, 250.0, 720.0), layout.breaks());
        assertEquals(2, layout.sectorEnd(1));
        assertEquals(3, layout.sectorEnd(2));
        assertEquals(4, layout.sectorEnd(3));
        assertEquals(layout, SurveySectorLayout.CODEC.parse(JsonOps.INSTANCE,
            SurveySectorLayout.CODEC.encodeStart(JsonOps.INSTANCE, layout).getOrThrow()).getOrThrow());
    }

    @Test
    void defaultsUseLapTimeAndConstrainAllMinisectors() {
        assertTrue(SurveySectorLayout.initialize(track, route, null).isEmpty());
        int[] elapsed = new int[190];
        for (int index = 0; index < elapsed.length; index++) {
            int fromFinish = Math.floorMod(index * 4 - 80, 760);
            elapsed[index] = fromFinish <= 160 ? fromFinish * 25 : 4000 + (fromFinish - 160) * 20;
        }
        BestLapProfile profile = new BestLapProfile(track.dimensionId(), trackId, route.routeId(),
            UUID.randomUUID(), "Driver", 1L, 16000, 760, 4, elapsed, new int[190], 0L);
        TrackDefinition newTrack = track.withStewardLines(List.of(
            new StewardLine(CHECKPOINT, 1, "", new Point3(220, 0, -5), new Point3(220, 0, 7), 0, 40)));
        SurveySectorLayout layout = SurveySectorLayout.initialize(newTrack, route, profile).orElseThrow();
        assertEquals(4, layout.minisectorCount());
        assertEquals(160, layout.minisectorEnd(1), 0.1);
        double previous = 0;
        for (int sector = 1; sector <= 4; sector++) {
            double end = layout.minisectorEnd(sector);
            assertTrue(end - previous >= 150 - 0.001 && end - previous <= 300 + 0.001);
            previous = end;
        }
    }

    @Test
    void adjustmentsKeepBoundariesOrderedAndSectorsWhole() {
        SurveySectorLayout original = new SurveySectorLayout(UUID.randomUUID(), route.routeId(),
            track.startFinish().orElseThrow(), 80, 760, List.of(160.0, 350.0, 540.0), 1, 3);
        SurveySectorLayout moved = original.withMinisectorEnd(1, 200);
        assertNotEquals(original.id(), moved.id());
        assertEquals(200, moved.minisectorEnd(moved.sectorEnd(1)));
        assertEquals(2, moved.withSectorEnd(1, 350).sectorEnd(1));
        assertThrows(IllegalArgumentException.class, () -> moved.withSectorEnd(1, 540));
        assertThrows(IllegalArgumentException.class, () -> moved.withMinisectorEnd(2, 199));
        assertThrows(IllegalArgumentException.class, () -> moved.withMinisectorEnd(4, 751));
    }

    private static SurveyRoute.Node node(int index, double x, double z, double distance) {
        return new SurveyRoute.Node(index, new SurveyRoute.Point(x, 0, z), 0, distance);
    }
}
