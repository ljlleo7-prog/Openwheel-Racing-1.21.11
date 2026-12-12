package com.openwheelracing.content.race;

import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.openwheelracing.content.race.SectorPerformance.Status.*;
import static org.junit.jupiter.api.Assertions.*;

class SurveySectorRecordsTest {
    private final UUID driver = UUID.randomUUID();
    private final UUID rival = UUID.randomUUID();
    private final UUID layout = UUID.randomUUID();
    private final OWRLapRecords records = new OWRLapRecords();

    @Test
    void sectorColorsFollowSessionBestsAndStewardInvalidation() {
        record(driver, layout, 4500, 3100, 4000);
        var lap = record(driver, layout, 4000, 3200, 4200);
        var leader = record(rival, layout, 4200, 3000, 3900);
        record(rival, UUID.randomUUID(), 3900, 2900, 3800);
        assertEquals(List.of(OVERALL_BEST, SLOWER, SLOWER), statuses(lap));
        assertEquals(PERSONAL_BEST, records.compareSector(LapTimingScope.SESSION, layout, driver, 2, 3050).status());

        records.invalidateLap(leader.id(), driver, "track limits");
        assertEquals(List.of(UNRANKED, UNRANKED, UNRANKED), statuses(records.getLap(leader.id()).orElseThrow()));
        assertEquals(OVERALL_BEST, records.compareSector(LapTimingScope.SESSION, layout, driver, 2, 3050).status());

        records.startNewSession("Race");
        assertEquals(OVERALL_BEST, records.compareSector(LapTimingScope.SESSION, layout, driver, 2, 3101).status());
        assertEquals(SLOWER, records.compareSector(LapTimingScope.ALL_TIME, layout, driver, 2, 3101).status());
    }

    @Test
    void sectorTimesRoundTripInSavedLapsAndNetworkRows() {
        var lap = record(driver, layout, 4500, 3100, 4000);
        var json = OWRLapRecords.LapRecord.CODEC.encodeStart(JsonOps.INSTANCE, lap).getOrThrow();
        assertEquals(lap, OWRLapRecords.LapRecord.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());

        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var row = records.directorRows(List.of(lap)).getFirst();
            RaceDirectorLapRow.encode(row, buffer);
            assertEquals(row, RaceDirectorLapRow.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    private List<SectorPerformance.Status> statuses(OWRLapRecords.LapRecord lap) {
        return records.sectorPerformance(lap).stream().map(SectorPerformance::status).toList();
    }

    private OWRLapRecords.LapRecord record(UUID driver, UUID layout, int first, int second, int third) {
        return records.recordLap(driver, "Driver", first + second + third, 1200, 0, "test", 0, 0,
            new OWRLapRecords.CarSnapshot(1, 2, 3, 4, 0, 0, true),
            new SurveySectorTimes(layout, List.of(first, second, third)));
    }
}
