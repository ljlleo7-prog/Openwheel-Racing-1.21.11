package com.openwheelracing.content.track.survey;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.race.OWRLapProfiles;
import com.openwheelracing.content.race.OWRLapRecords;
import com.openwheelracing.content.track.TrackDefinition;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class TrackSurveyData extends SavedData {
    private static final Codec<TrackSurveyData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.unboundedMap(Codec.STRING, SurveyRoute.CODEC).optionalFieldOf("routes", Map.of()).forGetter(TrackSurveyData::packedRoutes),
        Codec.unboundedMap(Codec.STRING, SurveySectorLayout.CODEC).optionalFieldOf("sector_layouts", Map.of())
            .forGetter(data -> data.sectorLayouts)
    ).apply(instance, TrackSurveyData::new));
    private static final SavedDataType<TrackSurveyData> TYPE = new SavedDataType<>(
        OpenwheelRacing.MODID + "_track_surveys",
        TrackSurveyData::new,
        CODEC,
        null
    );

    private final Map<UUID, SurveyRoute> routes = new HashMap<>();
    private final Map<String, SurveySectorLayout> sectorLayouts = new HashMap<>();
    private int revision;

    public TrackSurveyData() {
    }

    private TrackSurveyData(Map<String, SurveyRoute> routes, Map<String, SurveySectorLayout> layouts) {
        routes.values().forEach(route -> this.routes.put(route.trackId(), route));
        sectorLayouts.putAll(layouts);
    }

    public static TrackSurveyData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    public Optional<SurveyRoute> get(UUID trackId) {
        return Optional.ofNullable(routes.get(trackId));
    }

    public Optional<SurveySectorLayout> timingLayout(ServerLevel level, TrackDefinition track) {
        SurveyRoute route = routes.get(track.trackId());
        if (route == null || track.startFinish().isEmpty()) return Optional.empty();
        SurveySectorLayout existing = sectorLayouts.get(track.trackId().toString());
        if (existing != null && existing.routeId().equals(route.routeId()) && existing.finish().equals(track.startFinish().get())) {
            return Optional.of(existing);
        }
        OWRLapRecords records = OWRLapRecords.get(level);
        OWRLapProfiles.BestLapProfile reference = OWRLapProfiles.get(level).matching(track.trackId(), route.routeId()).stream()
            .filter(profile -> profile.origin() != OWRLapProfiles.Origin.SAFETY_CAR && profile.lapMillis() > 0)
            .filter(profile -> Math.abs(profile.routeLength() - route.length()) < 0.01)
            .sorted(Comparator.comparingInt(OWRLapProfiles.BestLapProfile::lapMillis))
            .filter(profile -> records.getLap(profile.lapRecordId()).filter(lap -> !lap.invalidated()).isPresent())
            .findFirst().orElse(null);
        Optional<SurveySectorLayout> layout = SurveySectorLayout.initialize(track, route, reference);
        layout.ifPresent(value -> setTimingLayout(track.trackId(), value));
        return layout;
    }

    public void setTimingLayout(UUID trackId, SurveySectorLayout layout) {
        sectorLayouts.put(trackId.toString(), layout);
        setDirty();
    }

    public int revision() {
        return revision;
    }

    public void put(SurveyRoute route) {
        routes.put(route.trackId(), route);
        revision++;
        setDirty();
    }

    public boolean clear(UUID trackId) {
        sectorLayouts.remove(trackId.toString());
        if (routes.remove(trackId) == null) {
            return false;
        }
        revision++;
        setDirty();
        return true;
    }

    private Map<String, SurveyRoute> packedRoutes() {
        Map<String, SurveyRoute> packed = new HashMap<>();
        routes.forEach((trackId, route) -> packed.put(trackId.toString(), route));
        return packed;
    }
}
