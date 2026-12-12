package com.openwheelracing.content.race;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

public record SectorPerformance(int millis, Status status) {
    public static final SectorPerformance PENDING = new SectorPerformance(0, Status.UNRANKED);

    public enum Status {
        UNRANKED, SLOWER, PERSONAL_BEST, OVERALL_BEST
    }

    public static SectorPerformance compare(int millis, int personal, int overall) {
        Status status = millis <= overall ? Status.OVERALL_BEST
            : millis <= personal ? Status.PERSONAL_BEST : Status.SLOWER;
        return new SectorPerformance(millis, status);
    }

    public static void encode(List<SectorPerformance> sectors, FriendlyByteBuf buffer) {
        buffer.writeBoolean(!sectors.isEmpty());
        if (sectors.isEmpty()) return;
        for (SectorPerformance sector : sectors) {
            buffer.writeVarInt(sector.millis);
            buffer.writeEnum(sector.status);
        }
    }

    public static List<SectorPerformance> decode(FriendlyByteBuf buffer) {
        if (!buffer.readBoolean()) return List.of();
        List<SectorPerformance> sectors = new ArrayList<>(3);
        for (int index = 0; index < 3; index++) {
            sectors.add(new SectorPerformance(buffer.readVarInt(), buffer.readEnum(Status.class)));
        }
        return List.copyOf(sectors);
    }
}
