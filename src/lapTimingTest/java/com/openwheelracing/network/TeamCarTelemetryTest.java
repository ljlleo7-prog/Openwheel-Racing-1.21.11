package com.openwheelracing.network;

import com.openwheelracing.content.car.CarComponentDamage;
import com.openwheelracing.content.race.TeamCarRow;
import com.openwheelracing.content.race.timing.RaceGap;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TeamCarTelemetryTest {
    @Test
    void timingAndPostAssistTelemetrySurviveTheTerminalPacket() {
        var row = new TeamCarRow(27, new UUID(1, 2), "Team", "Driver", 0xFF99DDFF,
            172, 4, 9700, 72, 40, 83, 92, 0, CarComponentDamage.NONE,
            false, 78100, 77900, 1, 10, 20, 90, true, false, 5,
            RaceGap.laps(1), RaceGap.time(435), .35f, .6f, "C3", false);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TeamCarRow.encode(row, buffer);
            assertEquals(row, TeamCarRow.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }
}
