package com.openwheelracing.network;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import java.lang.reflect.Method;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * High-rate (20 Hz) server-to-client kinematic snapshots for remote observers.
 * Never sent to a car's own controlling driver so local/single-player driving
 * incurs zero extra network traffic or state interference.
 */
public final class CarKinematicsNetwork {
    private static final double BROADCAST_RANGE_SQR = 160.0 * 160.0;
    private static volatile Method clientReceiveMethod;

    private CarKinematicsNetwork() {}

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(Snapshot.TYPE, Snapshot.STREAM_CODEC, (snapshot, context) -> context.enqueueWork(() -> {
            try {
                Method method = clientReceiveMethod;
                if (method == null) {
                    method = Class.forName("com.openwheelracing.client.CarKinematicsClient")
                        .getMethod("receive", Snapshot.class);
                    clientReceiveMethod = method;
                }
                method.invoke(null, snapshot);
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Unable to apply car kinematics snapshot", exception);
            }
        }));
    }

    public static void broadcast(OpenwheelCarEntity car, int sequence, int sourceHalfRttMs,
                                 float yawRateRadPerSec, boolean teleport) {
        if (!(car.level() instanceof ServerLevel serverLevel) || car.isRemoved()) {
            return;
        }
        Entity driver = car.getControllingPassenger();
        Snapshot snapshot = null;
        for (ServerPlayer observer : serverLevel.players()) {
            if (observer == driver) {
                continue;
            }
            if (observer.distanceToSqr(car) > BROADCAST_RANGE_SQR) {
                continue;
            }
            if (snapshot == null) {
                Vec3 pos = car.position();
                Vec3 vel = car.getDeltaMovement();
                snapshot = new Snapshot(
                    car.getId(),
                    sequence,
                    Math.clamp(sourceHalfRttMs, 0, 125),
                    pos.x, pos.y, pos.z,
                    (float) vel.x, (float) vel.y, (float) vel.z,
                    car.getYRot(),
                    yawRateRadPerSec,
                    car.onGround(),
                    teleport
                );
            }
            PacketDistributor.sendToPlayer(observer, snapshot);
        }
    }

    public record Snapshot(int entityId, int sequence, int sourceHalfRttMs,
                           double x, double y, double z,
                           float vxPerTick, float vyPerTick, float vzPerTick,
                           float yawDeg, float yawRateRadPerSec,
                           boolean grounded, boolean teleport) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, "car_kinematics"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> STREAM_CODEC =
            StreamCodec.of(Snapshot::write, Snapshot::read);

        @Override
        public Type<Snapshot> type() {
            return TYPE;
        }

        private static void write(RegistryFriendlyByteBuf b, Snapshot s) {
            b.writeVarInt(s.entityId);
            b.writeInt(s.sequence);
            b.writeVarInt(s.sourceHalfRttMs);
            b.writeDouble(s.x);
            b.writeDouble(s.y);
            b.writeDouble(s.z);
            b.writeFloat(s.vxPerTick);
            b.writeFloat(s.vyPerTick);
            b.writeFloat(s.vzPerTick);
            b.writeFloat(s.yawDeg);
            b.writeFloat(s.yawRateRadPerSec);
            b.writeBoolean(s.grounded);
            b.writeBoolean(s.teleport);
        }

        private static Snapshot read(RegistryFriendlyByteBuf b) {
            return new Snapshot(
                b.readVarInt(),
                b.readInt(),
                b.readVarInt(),
                b.readDouble(),
                b.readDouble(),
                b.readDouble(),
                b.readFloat(),
                b.readFloat(),
                b.readFloat(),
                b.readFloat(),
                b.readFloat(),
                b.readBoolean(),
                b.readBoolean()
            );
        }

        public boolean finite() {
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Float.isFinite(vxPerTick) && Float.isFinite(vyPerTick) && Float.isFinite(vzPerTick)
                && Float.isFinite(yawDeg) && Float.isFinite(yawRateRadPerSec);
        }
    }
}
