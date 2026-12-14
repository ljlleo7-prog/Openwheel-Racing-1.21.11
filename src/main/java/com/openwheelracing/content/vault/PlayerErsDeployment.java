package com.openwheelracing.content.vault;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;

/** Shares asynchronous per-driver ERS deployment & R&D profile refreshes across ticks. */
public final class PlayerErsDeployment {
    private static final Map<ServerLevel, Map<UUID, Entry>> LEVELS = new WeakHashMap<>();
    private static final long REFRESH_TICKS = 200;
    private static final long EXPIRY_TICKS = 1200;

    private static final class Entry {
        private ErsDeploymentProfile profile = ErsDeploymentProfile.NONE;
        private long refreshAt;
        private long expiresAt;
        private CompletableFuture<ErsDeploymentProfile> pending;

        private ErsDeploymentProfile refresh(ServerLevel level, UUID playerId) {
            long now = level.getGameTime();
            if (pending != null && pending.isDone()) {
                ErsDeploymentProfile result = pending.getNow(null);
                pending = null;
                if (result != null) {
                    profile = result;
                    expiresAt = now + EXPIRY_TICKS;
                }
            }
            if (pending == null && now >= refreshAt) {
                refreshAt = now + REFRESH_TICKS;
                pending = TeamVaultClient.fetchErsProfile(level.dimension().identifier().toString(), playerId);
            }
            return now < expiresAt ? profile : ErsDeploymentProfile.NONE;
        }
    }

    private PlayerErsDeployment() {}

    public static ErsDeploymentProfile get(ServerLevel level, UUID playerId) {
        if (level == null || playerId == null) return ErsDeploymentProfile.NONE;
        Map<UUID, Entry> byPlayer = LEVELS.computeIfAbsent(level, ignored -> new HashMap<>());
        return byPlayer.computeIfAbsent(playerId, ignored -> new Entry()).refresh(level, playerId);
    }
}
