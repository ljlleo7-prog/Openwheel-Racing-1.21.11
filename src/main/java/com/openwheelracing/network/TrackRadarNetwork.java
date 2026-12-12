package com.openwheelracing.network;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.content.track.survey.TrackRadarSurvey;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class TrackRadarNetwork {
    private static final double RANGE_PADDING = 32.0;
    private static final Map<ServerPlayer, Scan> LAST_SCANS = new WeakHashMap<>();

    private TrackRadarNetwork() {}

    public static double radius(double speedKmh) {
        return Math.max(100.0, speedKmh / 3.6 * 2.0);
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, TrackRadarNetwork::request);
        registrar.playToClient(Frame.TYPE, Frame.CODEC, (frame, context) -> context.enqueueWork(() -> {
            try {
                Class.forName("com.openwheelracing.client.hud.TrackRadarHud")
                    .getMethod("accept", Frame.class).invoke(null, frame);
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Could not deliver track radar", exception);
            }
        }));
    }

    private static void request(Request request, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.getVehicle() instanceof OpenwheelCarEntity car)
                    || car.getId() != request.carId()) return;
            ServerLevel level = (ServerLevel) player.level();
            long tick = level.getGameTime();
            Scan previous = LAST_SCANS.get(player);
            boolean sameDimension = previous != null && previous.dimension().equals(level.dimension());
            boolean sameView = sameDimension && previous.carId() == car.getId()
                && previous.generation() == request.generation();
            if (sameDimension && previous.tick() == tick) return;

            // Allow for prediction and network delay. The HUD clips to the exact visible range.
            double range = radius(car.getSpeedKmh()) + RANGE_PADDING;
            var survey = TrackRadarSurvey.current(level);
            var region = new Region(
                Mth.floor(car.getX() - range) >> 4, Mth.floor(car.getZ() - range) >> 4,
                Mth.floor(car.getX() + range) >> 4, Mth.floor(car.getZ() + range) >> 4,
                survey.revision());
            Long2ObjectMap<byte[]> tiles = sameView && region.equals(previous.region())
                ? previous.tiles() : region.visibleTiles(survey.tiles());
            var opponents = new HashMap<Integer, Position>();
            // This queries the server's entity sections, independent of the client's tracking distance.
            var bounds = new AABB(car.getX() - range, -Level.MAX_LEVEL_SIZE, car.getZ() - range,
                car.getX() + range, Level.MAX_LEVEL_SIZE, car.getZ() + range);
            for (var opponent : level.getEntitiesOfClass(OpenwheelCarEntity.class, bounds, other -> other != car)) {
                double dx = opponent.getX() - car.getX();
                double dz = opponent.getZ() - car.getZ();
                if (dx * dx + dz * dz <= range * range) {
                    opponents.put(opponent.getId(), new Position(opponent.getX(), opponent.getZ(), markerColor(opponent)));
                }
            }
            boolean terrainChanged = !sameView || (tiles != previous.tiles() && !tiles.equals(previous.tiles()));
            LAST_SCANS.put(player, new Scan(level.dimension(), tick, car.getId(), request.generation(), region, tiles));
            PacketDistributor.sendToPlayer(player, new Frame(request.generation(), request.carId(),
                terrainChanged ? tiles : null, opponents));
        });
    }

    private static int markerColor(OpenwheelCarEntity car) {
        Integer color = teamColor(car.getControllingPassenger());
        if (color == null) color = teamColor(car);
        return color == null ? car.getLiveryColors().bodySide() : ARGB.opaque(color);
    }

    private static Integer teamColor(Entity member) {
        var team = member == null ? null : member.getTeam();
        return team == null ? null : team.getColor().getColor();
    }

    private record Region(int minX, int minZ, int maxX, int maxZ, int surveyRevision) {
        Long2ObjectMap<byte[]> visibleTiles(Long2ObjectMap<byte[]> survey) {
            var tiles = new Long2ObjectOpenHashMap<byte[]>();
            if (survey.isEmpty()) return tiles;
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    long key = ChunkPos.asLong(x, z);
                    byte[] cells = survey.get(key);
                    if (cells != null) tiles.put(key, cells);
                }
            }
            return tiles;
        }
    }

    public record Position(double x, double z, int markerColor) {}

    private record Scan(ResourceKey<Level> dimension, long tick, int carId, int generation, Region region, Long2ObjectMap<byte[]> tiles) {}

    public record Request(int generation, int carId) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, "track_radar_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
            (buffer, request) -> {
                buffer.writeInt(request.generation());
                buffer.writeVarInt(request.carId());
            },
            buffer -> new Request(buffer.readInt(), buffer.readVarInt()));

        @Override public Type<Request> type() { return TYPE; }
    }

    // Null terrain means the previous complete region is still current. An empty region clears it.
    public record Frame(int generation, int carId, Long2ObjectMap<byte[]> tiles,
                        Map<Integer, Position> opponents) implements CustomPacketPayload {
        public static final Type<Frame> TYPE = new Type<>(Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, "track_radar_frame"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Frame> CODEC = StreamCodec.of(Frame::encode, Frame::decode);

        @Override public Type<Frame> type() { return TYPE; }

        private static void encode(RegistryFriendlyByteBuf buffer, Frame frame) {
            buffer.writeInt(frame.generation());
            buffer.writeVarInt(frame.carId());
            buffer.writeBoolean(frame.tiles() != null);
            if (frame.tiles() != null) {
                buffer.writeVarInt(frame.tiles().size());
                for (var tile : frame.tiles().long2ObjectEntrySet()) {
                    buffer.writeLong(tile.getLongKey());
                    buffer.writeBytes(tile.getValue());
                }
            }
            buffer.writeVarInt(frame.opponents().size());
            for (var opponent : frame.opponents().entrySet()) {
                buffer.writeVarInt(opponent.getKey());
                buffer.writeDouble(opponent.getValue().x());
                buffer.writeDouble(opponent.getValue().z());
                buffer.writeMedium(opponent.getValue().markerColor());
            }
        }

        private static Frame decode(RegistryFriendlyByteBuf buffer) {
            int generation = buffer.readInt();
            int carId = buffer.readVarInt();
            Long2ObjectMap<byte[]> tiles = null;
            if (buffer.readBoolean()) {
                int count = readCount(buffer, Long.BYTES + TrackRadarSurvey.TILE_BYTES);
                tiles = new Long2ObjectOpenHashMap<>(count);
                for (int i = 0; i < count; i++) {
                    long key = buffer.readLong();
                    byte[] cells = new byte[TrackRadarSurvey.TILE_BYTES];
                    buffer.readBytes(cells);
                    tiles.put(key, cells);
                }
            }
            int count = readCount(buffer, 1 + 2 * Double.BYTES + 3);
            var opponents = new HashMap<Integer, Position>();
            for (int i = 0; i < count; i++) {
                opponents.put(buffer.readVarInt(), new Position(buffer.readDouble(), buffer.readDouble(),
                    ARGB.opaque(buffer.readUnsignedMedium())));
            }
            return new Frame(generation, carId, tiles, opponents);
        }

        private static int readCount(RegistryFriendlyByteBuf buffer, int minimumEntryBytes) {
            int count = buffer.readVarInt();
            if (count < 0 || count > buffer.readableBytes() / minimumEntryBytes) {
                throw new IllegalArgumentException("Invalid radar entry count: " + count);
            }
            return count;
        }
    }
}
