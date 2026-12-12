package com.openwheelracing.network;

import com.openwheelracing.content.track.survey.TrackRadarSurvey;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Map;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrackRadarNetworkTest {
    @Test
    void rangeUsesTheLargerOfTheMinimumAndTwoSecondsOfTravel() {
        assertEquals(100.0, TrackRadarNetwork.radius(0));
        assertEquals(100.0, TrackRadarNetwork.radius(179));
        assertEquals(100.0, TrackRadarNetwork.radius(180));
        assertEquals(200.0, TrackRadarNetwork.radius(360));
    }

    @Test
    void frameKeepsNegativeChunksAndAllNearbyCarsWithTheirTeamColors() {
        long chunk = Integer.toUnsignedLong(-12) | ((long) -17 << 32);
        var tiles = new Long2ObjectOpenHashMap<byte[]>();
        byte[] cells = new byte[TrackRadarSurvey.TILE_BYTES];
        cells[31] = (byte) 0b1010_0000;
        tiles.put(chunk, cells);
        var opponents = Map.of(123, new TrackRadarNetwork.Position(-192.5, -258, 0xFF000000),
            400, new TrackRadarNetwork.Position(-107.5, -214.5, 0xFFFF7200));
        var decoded = roundTrip(new TrackRadarNetwork.Frame(42, 7, tiles, opponents));
        assertEquals(42, decoded.generation());
        assertEquals(7, decoded.carId());
        assertEquals(opponents, decoded.opponents());
        var tile = decoded.tiles().get(chunk);
        assertFalse(TrackRadarSurvey.contains(tile, 12, 15));
        assertTrue(TrackRadarSurvey.contains(tile, 13, 15));
        assertFalse(TrackRadarSurvey.contains(tile, 14, 15));
        assertTrue(TrackRadarSurvey.contains(tile, 15, 15));
    }

    @Test
    void missingTerrainKeepsTheCurrentRegionWhileEmptyTerrainClearsIt() {
        assertNull(roundTrip(new TrackRadarNetwork.Frame(1, 2, null, Map.of())).tiles());
        assertTrue(roundTrip(new TrackRadarNetwork.Frame(1, 2, new Long2ObjectOpenHashMap<>(), Map.of())).tiles().isEmpty());
    }

    private static TrackRadarNetwork.Frame roundTrip(TrackRadarNetwork.Frame frame) {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            TrackRadarNetwork.Frame.CODEC.encode(buffer, frame);
            var decoded = TrackRadarNetwork.Frame.CODEC.decode(buffer);
            assertEquals(0, buffer.readableBytes());
            return decoded;
        } finally {
            buffer.release();
        }
    }
}
