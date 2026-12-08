package com.openwheelracing.content.race.timing;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class RaceOvertakeTiming {
    private static final double WINDOW_TICKS = 20.0;
    private final Map<UUID, Crossing> crossings = new HashMap<>();

    void cross(UUID driver, UUID car, String gate, double tick) {
        Crossing last = crossings.get(driver);
        if (last != null && tick <= last.tick) return;
        Crossing crossing = new Crossing(car, gate, tick);
        for (var entry : crossings.entrySet()) {
            if (entry.getKey().equals(driver)) continue;
            Crossing other = entry.getValue();
            if (!gate.equals(other.gate)) continue;
            double gap = tick - other.tick;
            if (gap > 0.0 && gap <= WINDOW_TICKS) crossing.active = true;
            if (gap < 0.0 && gap >= -WINDOW_TICKS) other.active = true;
        }
        crossings.put(driver, crossing);
    }

    boolean isActive(UUID driver, UUID car) {
        Crossing crossing = crossings.get(driver);
        return crossing != null && crossing.active && crossing.car.equals(car);
    }

    private static final class Crossing {
        final UUID car;
        final String gate;
        final double tick;
        boolean active;

        Crossing(UUID car, String gate, double tick) {
            this.car = car;
            this.gate = gate;
            this.tick = tick;
        }
    }
}
