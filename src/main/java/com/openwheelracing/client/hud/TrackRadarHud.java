package com.openwheelracing.client.hud;

import com.mojang.blaze3d.platform.NativeImage;
import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.client.input.WheelInputSettings;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.content.track.survey.TrackRadarSurvey;
import com.openwheelracing.network.TrackRadarNetwork;
import com.openwheelracing.network.TrackRadarNetwork.Frame;
import com.openwheelracing.network.TrackRadarNetwork.Position;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import java.util.Map;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

public final class TrackRadarHud {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, "dynamic/track_radar");
    private static final int TEXTURE_SIZE = 137;
    private static final int TEXTURE_RADIUS = TEXTURE_SIZE / 2;
    private static final long TICK_NANOS = 50_000_000L;
    private static final long STALE_NANOS = 1_000_000_000L;

    private static OpenwheelCarEntity viewedCar;
    private static int generation;
    private static long receivedAt;
    private static Map<Integer, Position> previousOpponents = Map.of();
    private static Map<Integer, Position> opponents = Map.of();
    private static Long2ObjectMap<byte[]> tiles = Long2ObjectMaps.emptyMap();
    private static DynamicTexture texture;
    private static Projection drawnProjection;
    private static Long2ObjectMap<byte[]> drawnTiles;

    private TrackRadarHud() {}

    public static boolean showsFor(Minecraft mc) {
        return mc.player != null && mc.player.getVehicle() instanceof OpenwheelCarEntity
            && WheelInputSettings.get().showDrivingHud && !mc.options.hideGui;
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        OpenwheelCarEntity car = mc.getConnection() != null && showsFor(mc)
            ? (OpenwheelCarEntity) mc.player.getVehicle() : null;
        if (car != viewedCar) {
            viewedCar = car;
            generation++;
            receivedAt = 0;
            previousOpponents = Map.of();
            opponents = Map.of();
            tiles = Long2ObjectMaps.emptyMap();
            drawnTiles = null;
            drawnProjection = null;
            if (car == null && texture != null) {
                mc.getTextureManager().release(TEXTURE);
                texture = null;
            }
        }
        if (car != null) ClientPacketDistributor.sendToServer(new TrackRadarNetwork.Request(generation, car.getId()));
    }

    public static void accept(Frame frame) {
        if (viewedCar == null || frame.generation() != generation || frame.carId() != viewedCar.getId()) return;
        if (frame.tiles() != null) tiles = frame.tiles();
        long now = System.nanoTime();
        previousOpponents = now - receivedAt <= STALE_NANOS ? opponents : Map.of();
        opponents = frame.opponents();
        receivedAt = now;
    }

    static void render(GuiGraphics graphics, DeltaTracker delta, OpenwheelCarEntity car, int x, int y, int size) {
        Minecraft mc = Minecraft.getInstance();
        float partialTick = delta.getGameTimeDeltaPartialTick(false);
        var correction = car.correctionRenderOffset();
        double carX = Mth.lerp(partialTick, car.xOld, car.getX()) + correction.x;
        double carZ = Mth.lerp(partialTick, car.zOld, car.getZ()) + correction.z;
        double yaw = Math.toRadians(car.getYRot(partialTick) + car.correctionRenderYaw());
        double range = TrackRadarNetwork.radius(car.getSpeedKmh());
        var projection = new Projection(carX, carZ, Math.sin(yaw), Math.cos(yaw), range);
        long age = System.nanoTime() - receivedAt;
        boolean live = car == viewedCar && receivedAt != 0 && age <= STALE_NANOS;
        updateTexture(mc, projection, live ? tiles : Long2ObjectMaps.emptyMap());
        graphics.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, x, y, 0, 0,
            size, size, TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE);

        int cx = x + size / 2;
        int cy = y + size / 2;
        if (live) {
            double fraction = Math.min(1.0, (double) age / TICK_NANOS);
            double scale = (double) size * TEXTURE_RADIUS / (TEXTURE_SIZE * range);
            for (var opponent : opponents.entrySet()) {
                Position current = opponent.getValue();
                Position previous = previousOpponents.getOrDefault(opponent.getKey(), current);
                double dx = Mth.lerp(fraction, previous.x(), current.x()) - carX;
                double dz = Mth.lerp(fraction, previous.z(), current.z()) - carZ;
                if (dx * dx + dz * dz > range * range) continue;
                int px = cx + (int) Math.round(projection.right(dx, dz) * scale);
                int py = cy + (int) Math.round(projection.back(dx, dz) * scale);
                int color = current.markerColor();
                int outline = ARGB.red(ARGB.greyscale(color)) < 105 ? 0xFFD7E5F4 : 0xFF101820;
                graphics.fill(px - 2, py - 2, px + 3, py + 3, outline);
                graphics.fill(px - 1, py - 1, px + 2, py + 2, color);
            }
        }
        for (int row = 0; row < 6; row++) {
            int halfWidth = row / 2;
            graphics.fill(cx - halfWidth - 1, cy + row - 4, cx + halfWidth + 2, cy + row - 3, 0xFF101820);
            graphics.fill(cx - halfWidth, cy + row - 4, cx + halfWidth + 1, cy + row - 3, 0xFFF4FAFF);
        }
        Component label = live ? Component.translatable("hud.openwheelracing.radar.range", Math.round(range))
            : Component.translatable("hud.openwheelracing.radar.waiting");
        graphics.drawCenteredString(mc.font, label, cx, y + size + 2, 0xFFD7E5F4);
    }

    private static void updateTexture(Minecraft mc, Projection projection, Long2ObjectMap<byte[]> region) {
        if (texture == null) {
            var image = new NativeImage(TEXTURE_SIZE, TEXTURE_SIZE, true);
            texture = new DynamicTexture(() -> "openwheelracing-track-radar", image);
            mc.getTextureManager().register(TEXTURE, texture);
        }
        if (region == drawnTiles && projection.equals(drawnProjection)) return;
        drawnProjection = projection;
        drawnTiles = region;
        NativeImage image = texture.getPixels();
        double metersPerPixel = projection.range() / TEXTURE_RADIUS;
        for (int y = 0; y < TEXTURE_SIZE; y++) {
            int py = y - TEXTURE_RADIUS;
            for (int x = 0; x < TEXTURE_SIZE; x++) {
                int px = x - TEXTURE_RADIUS;
                int distanceSquared = px * px + py * py;
                int color = 0;
                if (distanceSquared <= TEXTURE_RADIUS * TEXTURE_RADIUS) {
                    color = pixelColor(region, projection, metersPerPixel, px, py, distanceSquared);
                }
                image.setPixel(x, y, color);
            }
        }
        texture.upload();
    }

    private static int pixelColor(Long2ObjectMap<byte[]> region, Projection projection,
                                  double metersPerPixel, int px, int py, int distanceSquared) {
        if (distanceSquared >= (TEXTURE_RADIUS - 1) * (TEXTURE_RADIUS - 1)) return 0xFF59788F;
        if (!region.isEmpty()) {
            double right = px * metersPerPixel;
            double back = py * metersPerPixel;
            int x = Mth.floor(projection.worldX(right, back));
            int z = Mth.floor(projection.worldZ(right, back));
            byte[] tile = region.get(ChunkPos.asLong(x >> 4, z >> 4));
            if (tile != null && TrackRadarSurvey.contains(tile, x & 15, z & 15)) return 0xFFCBD5DE;
        }
        int mid = TEXTURE_RADIUS / 2;
        if (distanceSquared >= (mid - 1) * (mid - 1) && distanceSquared <= mid * mid) return 0xDA3F586C;
        return 0xDB101E2C;
    }

    // Minecraft yaw zero faces +Z. Screen Y increases toward the rear of the car.
    record Projection(double x, double z, double sin, double cos, double range) {
        double right(double dx, double dz) { return -dx * cos - dz * sin; }
        double back(double dx, double dz) { return dx * sin - dz * cos; }
        double worldX(double right, double back) { return x - right * cos + back * sin; }
        double worldZ(double right, double back) { return z - right * sin - back * cos; }
    }
}
