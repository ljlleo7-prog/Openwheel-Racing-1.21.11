package com.openwheelracing.content.vault;

import com.openwheelracing.content.entity.TyrePressure;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;

/** Shares one asynchronous profile refresh among all cars in a dimension. */
public final class TrackTyrePressure {
    private static final Map<ServerLevel, TrackTyrePressure> LEVELS = new WeakHashMap<>();
    private static final long REFRESH_TICKS = 200;
    private static final long EXPIRY_TICKS = 1200;

    private long pressure = TyrePressure.DEFAULT;
    private long refreshAt;
    private long expiresAt;
    private CompletableFuture<Long> pending;

    private TrackTyrePressure() {}

    public static long get(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, ignored -> new TrackTyrePressure()).refresh(level);
    }

    private long refresh(ServerLevel level) {
        long now = level.getGameTime();
        if (pending != null && pending.isDone()) {
            Long result = pending.getNow(null);
            pending = null;
            if (result != null) {
                pressure = result;
                expiresAt = now + EXPIRY_TICKS;
            }
        }
        if (pending == null && now >= refreshAt) {
            refreshAt = now + REFRESH_TICKS;
            pending = TeamVaultClient.fetchTyrePressure(level.dimension().identifier().toString());
        }
        return now < expiresAt ? pressure : TyrePressure.DEFAULT;
    }
}
