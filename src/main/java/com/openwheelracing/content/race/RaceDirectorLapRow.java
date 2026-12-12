package com.openwheelracing.content.race;

import net.minecraft.network.FriendlyByteBuf;

import java.util.List;

public record RaceDirectorLapRow(long id, String driverName, int lapMillis, long completedWorldTime, int checkpointCount, boolean invalidated, String invalidationReason, long startFinishPos, int power, int grip, int aero, int gearing, int damagePercent, int tyreWearPercent, boolean absEnabled, long sessionId, String sessionName, String driverId, String tyre, int bopWeightPercent, int bopPowerPercent, double traveledMeters, boolean recoveredTiming, boolean estimatedTiming, List<SectorPerformance> sectors) {
    public RaceDirectorLapRow(long id, String driverName, int lapMillis, long completedWorldTime, int checkpointCount,
                              boolean invalidated, String invalidationReason, long startFinishPos, int power, int grip,
                              int aero, int gearing, int damagePercent, int tyreWearPercent, boolean absEnabled,
                              long sessionId, String sessionName, String driverId, String tyre, int bopWeightPercent,
                              int bopPowerPercent, double traveledMeters) {
        this(id, driverName, lapMillis, completedWorldTime, checkpointCount, invalidated, invalidationReason,
            startFinishPos, power, grip, aero, gearing, damagePercent, tyreWearPercent, absEnabled, sessionId,
            sessionName, driverId, tyre, bopWeightPercent, bopPowerPercent, traveledMeters, false, false, List.of());
    }

    public static RaceDirectorLapRow fromRecord(OWRLapRecords.LapRecord record) {
        return fromRecord(record, List.of());
    }

    public static RaceDirectorLapRow fromRecord(OWRLapRecords.LapRecord record, List<SectorPerformance> sectors) {
        OWRLapRecords.CarSnapshot car = record.car();
        return new RaceDirectorLapRow(record.id(), record.driverName(), record.lapMillis(), record.completedWorldTime(), record.checkpointCount(), record.invalidated(), record.invalidationReason(), record.startFinishPos(), car.power(), car.grip(), car.aero(), car.gearing(), car.damagePercent(), car.tyreWearPercent(), car.absEnabled(), record.sessionId(), record.sessionName(), record.driverId().toString(), car.tyre(), car.bopWeightPercent(), car.bopPowerPercent(), car.traveledMeters(), car.recoveredTiming(), car.estimatedTiming(), sectors);
    }

    public static void encode(RaceDirectorLapRow row, FriendlyByteBuf buffer) {
        buffer.writeLong(row.id);
        buffer.writeUtf(row.driverName);
        buffer.writeInt(row.lapMillis);
        buffer.writeLong(row.completedWorldTime);
        buffer.writeInt(row.checkpointCount);
        buffer.writeBoolean(row.invalidated);
        buffer.writeUtf(row.invalidationReason);
        buffer.writeLong(row.startFinishPos);
        buffer.writeInt(row.power);
        buffer.writeInt(row.grip);
        buffer.writeInt(row.aero);
        buffer.writeInt(row.gearing);
        buffer.writeInt(row.damagePercent);
        buffer.writeInt(row.tyreWearPercent);
        buffer.writeBoolean(row.absEnabled);
        buffer.writeLong(row.sessionId);
        buffer.writeUtf(row.sessionName);
        buffer.writeUtf(row.driverId);
        buffer.writeUtf(row.tyre);
        buffer.writeInt(row.bopWeightPercent);
        buffer.writeInt(row.bopPowerPercent);
        buffer.writeDouble(row.traveledMeters);
        buffer.writeBoolean(row.recoveredTiming);
        buffer.writeBoolean(row.estimatedTiming);
        SectorPerformance.encode(row.sectors, buffer);
    }

    public static RaceDirectorLapRow decode(FriendlyByteBuf buffer) {
        return new RaceDirectorLapRow(buffer.readLong(), buffer.readUtf(), buffer.readInt(), buffer.readLong(), buffer.readInt(), buffer.readBoolean(), buffer.readUtf(), buffer.readLong(), buffer.readInt(), buffer.readInt(), buffer.readInt(), buffer.readInt(), buffer.readInt(), buffer.readInt(), buffer.readBoolean(), buffer.readLong(), buffer.readUtf(), buffer.readUtf(), buffer.readUtf(), buffer.readInt(), buffer.readInt(), buffer.readDouble(), buffer.readBoolean(), buffer.readBoolean(), SectorPerformance.decode(buffer));
    }
}
