package com.openwheelracing.content.track.survey;

import com.openwheelracing.content.track.TrackDefinitionsData;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;

public final class TrackRadarSurvey {
    public static final int TILE_BYTES = 32;
    private static final Map<ServerLevel, SurveySample> SURVEYS = new WeakHashMap<>();

    private TrackRadarSurvey() {}

    public static boolean contains(byte[] cells, int x, int z) {
        return (cells[z * 2 + (x >> 3)] & (1 << (x & 7))) != 0;
    }

    public static Snapshot current(ServerLevel level) {
        String dimension = level.dimension().identifier().toString();
        var track = TrackDefinitionsData.get(level).activeTrack(dimension).orElse(null);
        SurveyRoute route = track == null ? null : TrackSurveyData.get(level).get(track.trackId()).orElse(null);
        SurveySample previous = SURVEYS.get(level);
        if (previous != null && previous.route() == route) return previous.snapshot();
        var tiles = new Long2ObjectOpenHashMap<byte[]>();
        if (route != null) {
            var nodes = route.nodes();
            for (int i = 0; i < nodes.size(); i++) {
                var start = nodes.get(i).position();
                var end = nodes.get((i + 1) % nodes.size()).position();
                int steps = Math.max(1, Mth.ceil(2.0 * Math.hypot(end.x() - start.x(), end.z() - start.z())));
                for (int step = 0; step <= steps; step++) {
                    double fraction = (double) step / steps;
                    int x = Mth.floor(Mth.lerp(fraction, start.x(), end.x()));
                    int z = Mth.floor(Mth.lerp(fraction, start.z(), end.z()));
                    // The survey records a centerline. Give it enough weight to read at radar scale.
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int blockX = x + dx;
                            int blockZ = z + dz;
                            long chunk = ChunkPos.asLong(blockX >> 4, blockZ >> 4);
                            byte[] cells = tiles.computeIfAbsent(chunk, key -> new byte[TILE_BYTES]);
                            cells[(blockZ & 15) * 2 + ((blockX & 15) >> 3)] |= (byte) (1 << (blockX & 7));
                        }
                    }
                }
            }
        }
        int revision = previous == null ? 1 : previous.snapshot().revision() + 1;
        var snapshot = new Snapshot(revision, tiles);
        SURVEYS.put(level, new SurveySample(route, snapshot));
        return snapshot;
    }

    public record Snapshot(int revision, Long2ObjectMap<byte[]> tiles) {}

    private record SurveySample(SurveyRoute route, Snapshot snapshot) {}
}
