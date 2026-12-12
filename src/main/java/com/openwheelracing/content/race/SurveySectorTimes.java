package com.openwheelracing.content.race;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.openwheelracing.content.track.TrackDefinition;

import java.util.List;
import java.util.UUID;

public record SurveySectorTimes(UUID layoutId, List<Integer> millis) {
    public static final Codec<SurveySectorTimes> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        TrackDefinition.UUID_CODEC.fieldOf("layout").forGetter(SurveySectorTimes::layoutId),
        Codec.INT.listOf(3, 3).fieldOf("millis").forGetter(SurveySectorTimes::millis)
    ).apply(instance, SurveySectorTimes::new));

    public SurveySectorTimes {
        millis = List.copyOf(millis);
        if (millis.size() != 3 || millis.stream().anyMatch(time -> time <= 0)) {
            throw new IllegalArgumentException("Three positive sector times are required");
        }
    }
}
