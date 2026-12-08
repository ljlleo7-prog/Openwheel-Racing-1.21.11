package com.openwheelracing.client;

import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.network.CarKinematicsNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.Entity;

/**
 * Client-side receiver for 20 Hz remote car kinematic snapshots.
 * Ignores snapshots for the locally controlled car.
 */
public final class CarKinematicsClient {
    private CarKinematicsClient() {}

    public static void receive(CarKinematicsNetwork.Snapshot snapshot) {
        if (snapshot == null || !snapshot.finite()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Entity entity = mc.level.getEntity(snapshot.entityId());
        if (!(entity instanceof OpenwheelCarEntity car)) {
            return;
        }
        if (mc.player != null && mc.player.getVehicle() == car) {
            return;
        }
        int localHalfRttMs = estimateLocalHalfRttMs(mc);
        car.acceptRemoteKinematics(snapshot, localHalfRttMs);
    }

    private static int estimateLocalHalfRttMs(Minecraft mc) {
        if (mc.player == null || mc.getConnection() == null) {
            return 0;
        }
        PlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        if (info == null) {
            return 0;
        }
        int latencyMs = info.getLatency();
        return Math.clamp(latencyMs / 2, 0, 125);
    }
}
