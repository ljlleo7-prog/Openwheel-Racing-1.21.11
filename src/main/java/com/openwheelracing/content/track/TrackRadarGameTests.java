package com.openwheelracing.content.track;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.track.survey.SurveyRoute;
import com.openwheelracing.content.track.survey.TrackRadarSurvey;
import com.openwheelracing.content.track.survey.TrackSurveyData;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class TrackRadarGameTests {
    private static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
        DeferredRegister.create(Registries.TEST_FUNCTION, OpenwheelRacing.MODID);

    static {
        FUNCTIONS.register("track_radar_survey", () -> TrackRadarGameTests::survey);
    }

    private TrackRadarGameTests() {}

    public static void register(IEventBus bus) {
        FUNCTIONS.register(bus);
    }

    private static void survey(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        String dimension = level.dimension().identifier().toString();
        var definitions = TrackDefinitionsData.get(level);
        var oldTrack = definitions.activeTrack().map(TrackDefinition::trackId);
        var track = definitions.createEmpty("Radar survey test", dimension);
        var surveys = TrackSurveyData.get(level);
        try {
            surveys.put(route(track.trackId(), pos));
            definitions.setActiveTrack(track.trackId(), dimension);
            var initial = TrackRadarSurvey.current(level);
            helper.assertTrue(hasRouteAt(initial, pos), "The radar must draw the active survey");
            helper.assertTrue(TrackRadarSurvey.current(level) == initial, "An unchanged survey must reuse its raster");

            BlockPos shifted = pos.offset(32, 0, 0);
            surveys.put(route(track.trackId(), shifted));
            var replacement = TrackRadarSurvey.current(level);
            helper.assertTrue(hasRouteAt(replacement, shifted) && !hasRouteAt(replacement, pos),
                "Updating the active survey must replace its old geometry");
            var other = definitions.createEmpty("Unsurveyed track", dimension);
            try {
                definitions.setActiveTrack(other.trackId(), dimension);
                helper.assertTrue(TrackRadarSurvey.current(level).tiles().isEmpty(),
                    "Switching tracks must clear the previous survey");
            } finally {
                definitions.remove(other.trackId(), dimension);
            }
            definitions.setActiveTrack(track.trackId(), dimension);
            surveys.clear(track.trackId());
            helper.assertTrue(TrackRadarSurvey.current(level).tiles().isEmpty(),
                "Deleting the active survey must immediately discard its geometry");
        } finally {
            surveys.clear(track.trackId());
            definitions.remove(track.trackId(), dimension);
            oldTrack.ifPresent(id -> definitions.setActiveTrack(id, dimension));
        }
        helper.succeed();
    }

    private static SurveyRoute route(UUID trackId, BlockPos pos) {
        var first = new SurveyRoute.Node(0, new SurveyRoute.Point(pos.getX(), pos.getY(), pos.getZ()), 0, 0);
        var last = new SurveyRoute.Node(1, new SurveyRoute.Point(pos.getX() + 4, pos.getY(), pos.getZ()), 0, 4);
        return new SurveyRoute(UUID.randomUUID(), trackId, List.of(), List.of(first, last), 4, 4, SurveyRoute.CURRENT_SCHEMA);
    }

    private static boolean hasRouteAt(TrackRadarSurvey.Snapshot survey, BlockPos pos) {
        byte[] tile = survey.tiles().get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        return tile != null && TrackRadarSurvey.contains(tile, pos.getX() & 15, pos.getZ() & 15);
    }
}
