package com.openwheelracing.client.screen;

import com.openwheelracing.content.race.LapTelemetryData;
import com.openwheelracing.client.map.ClientTrackMapCache;
import com.openwheelracing.content.track.TrackMapSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

public final class LapTelemetryScreen extends Screen {
    private final RaceDirectorScreen parent;
    private final LapTelemetryData data;
    private int selectedSample;

    public LapTelemetryScreen(RaceDirectorScreen parent, LapTelemetryData data) {
        super(Component.translatable("screen.openwheelracing.lap_telemetry.title"));
        this.parent = parent;
        this.data = data;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Paint an opaque background below so opening from the Race Director does not blur twice.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xFF101820);
        graphics.drawCenteredString(font, Component.translatable("screen.openwheelracing.lap_telemetry.heading", data.driverName()), width / 2, 16, 0xFFE8EDF2);
        graphics.drawCenteredString(font, Component.translatable("screen.openwheelracing.lap_telemetry.lap_route", formatTime(data.lapMillis()), Math.round(data.routeLength())), width / 2, 32, 0xFFC9D1D9);

        int margin = Math.max(24, width / 18);
        int gap = 22;
        int panelWidth = (width - margin * 2 - gap) / 2;
        int panelTop = 62;
        int panelBottom = height - 78;
        int mapLeft = margin;
        int graphLeft = margin + panelWidth + gap;
        graphics.fill(mapLeft - 6, panelTop - 16, mapLeft + panelWidth + 6, panelBottom + 8, 0xFF182630);
        graphics.fill(graphLeft - 6, panelTop - 16, graphLeft + panelWidth + 6, panelBottom + 8, 0xFF182630);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.lap_telemetry.actual_route"), mapLeft, panelTop - 13, 0xFF7EE787, false);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.lap_telemetry.speed_distance"), graphLeft, panelTop - 13, 0xFF7EE787, false);
        drawRoute(graphics, mapLeft, panelTop, panelWidth, panelBottom - panelTop);
        drawSpeed(graphics, graphLeft, panelTop, panelWidth, panelBottom - panelTop);
        drawReadout(graphics, panelBottom);
        graphics.drawCenteredString(font, Component.translatable("screen.openwheelracing.lap_telemetry.scrub_hint"), width / 2, height - 20, 0xFF9AA7B2);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void drawRoute(GuiGraphics graphics, int left, int top, int plotWidth, int plotHeight) {
        int count = data.worldXCm().length;
        if (count < 2) return;
        TrackMapSnapshot trackMap = ClientTrackMapCache.current();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 0; i < count; i++) {
            minX = Math.min(minX, data.worldXCm()[i]);
            maxX = Math.max(maxX, data.worldXCm()[i]);
            minZ = Math.min(minZ, data.worldZCm()[i]);
            maxZ = Math.max(maxZ, data.worldZCm()[i]);
        }
        if (trackMap.present()) {
            minX = Math.min(minX, trackMap.minX() * 100);
            maxX = Math.max(maxX, (trackMap.maxX() + 1) * 100);
            minZ = Math.min(minZ, trackMap.minZ() * 100);
            maxZ = Math.max(maxZ, (trackMap.maxZ() + 1) * 100);
        }
        double spanX = Math.max(100.0, maxX - minX);
        double spanZ = Math.max(100.0, maxZ - minZ);
        double scale = Math.min((plotWidth - 20.0) / spanX, (plotHeight - 20.0) / spanZ);
        int usedWidth = (int) Math.round(spanX * scale);
        int usedHeight = (int) Math.round(spanZ * scale);
        int offsetX = left + (plotWidth - usedWidth) / 2;
        int offsetY = top + (plotHeight - usedHeight) / 2;
        if (trackMap.present()) {
            drawTrackSurface(graphics, trackMap.asphaltRuns(), maxX, minZ, scale, offsetX, offsetY, usedHeight, 0xFF52636A);
            drawTrackSurface(graphics, trackMap.pitRuns(), maxX, minZ, scale, offsetX, offsetY, usedHeight, 0xFF39464D);
        }
        for (int i = 1; i < count; i++) {
            int x1 = offsetX + (int) Math.round((maxX - data.worldXCm()[i - 1]) * scale);
            int y1 = offsetY + usedHeight - (int) Math.round((data.worldZCm()[i - 1] - minZ) * scale);
            int x2 = offsetX + (int) Math.round((maxX - data.worldXCm()[i]) * scale);
            int y2 = offsetY + usedHeight - (int) Math.round((data.worldZCm()[i] - minZ) * scale);
            drawLine(graphics, x1, y1, x2, y2, 0xFF7EE787);
        }
        int selected = Math.max(0, Math.min(count - 1, selectedSample));
        int sx = offsetX + (int) Math.round((maxX - data.worldXCm()[selected]) * scale);
        int sy = offsetY + usedHeight - (int) Math.round((data.worldZCm()[selected] - minZ) * scale);
        graphics.fill(sx - 3, sy - 3, sx + 4, sy + 4, 0xFFFFFFFF);
    }

    private static void drawTrackSurface(GuiGraphics graphics, java.util.List<TrackMapSnapshot.CellRun> runs,
                                         int maxX, int minZ, double scale, int offsetX, int offsetY,
                                         int usedHeight, int color) {
        for (TrackMapSnapshot.CellRun run : runs) {
            int x1 = offsetX + (int) Math.round((maxX - (long) run.startX() * 100L) * scale);
            int x2 = offsetX + (int) Math.round((maxX - ((long) run.endX() + 1) * 100L) * scale);
            int y1 = offsetY + usedHeight - (int) Math.round(((long) run.z() * 100L - minZ) * scale);
            int y2 = offsetY + usedHeight - (int) Math.round((((long) run.z() + 1) * 100L - minZ) * scale);
            int left = Math.min(x1, x2);
            int right = Math.max(x1, x2);
            int top = Math.min(y1, y2);
            int bottom = Math.max(y1, y2);
            if (right > left && bottom > top) graphics.fill(left, top, right, bottom, color);
        }
    }

    private void drawSpeed(GuiGraphics graphics, int left, int top, int plotWidth, int plotHeight) {
        int count = data.speedCmps().length;
        if (count < 2) return;
        int bottom = top + plotHeight;
        graphics.fill(left, top, left + plotWidth, bottom, 0xFF111A20);
        for (int step = 1; step < 4; step++) {
            int y = top + plotHeight * step / 4;
            graphics.fill(left, y, left + plotWidth, y + 1, 0xFF33434F);
        }
        int maxSpeed = 1;
        int maxDistance = 1;
        for (int value : data.speedCmps()) maxSpeed = Math.max(maxSpeed, value);
        for (int value : data.coveredDistanceCm()) maxDistance = Math.max(maxDistance, value);
        for (int i = 1; i < count; i++) {
            int x1 = left + (int) Math.round((plotWidth - 1.0) * data.coveredDistanceCm()[i - 1] / maxDistance);
            int y1 = bottom - 1 - (int) Math.round((plotHeight - 2.0) * data.speedCmps()[i - 1] / maxSpeed);
            int x2 = left + (int) Math.round((plotWidth - 1.0) * data.coveredDistanceCm()[i] / maxDistance);
            int y2 = bottom - 1 - (int) Math.round((plotHeight - 2.0) * data.speedCmps()[i] / maxSpeed);
            drawLine(graphics, x1, y1, x2, y2, statusColor(data.trackingStatus()[i]));
        }
        int selected = Math.max(0, Math.min(count - 1, selectedSample));
        int cursorX = left + (int) Math.round((plotWidth - 1.0) * data.coveredDistanceCm()[selected] / maxDistance);
        graphics.fill(cursorX, top, cursorX + 1, bottom, 0xAAFFFFFF);
    }

    private void drawReadout(GuiGraphics graphics, int y) {
        int selected = Math.max(0, Math.min(data.elapsedMillis().length - 1, selectedSample));
        Component readout = Component.translatable("screen.openwheelracing.lap_telemetry.readout", formatTime(data.elapsedMillis()[selected]),
            String.format(java.util.Locale.ROOT, "%.1f", data.coveredDistanceCm()[selected] / 100.0),
            String.format(java.util.Locale.ROOT, "%.1f", data.routeDistanceCm()[selected] / 100.0),
            String.format(java.util.Locale.ROOT, "%.2f", data.worldYCm()[selected] / 100.0),
            String.format(java.util.Locale.ROOT, "%.1f", data.speedCmps()[selected] * 0.036));
        graphics.drawCenteredString(font, readout, width / 2, y + 14, 0xFFE8EDF2);
        graphics.drawCenteredString(font, Component.translatable("screen.openwheelracing.lap_telemetry.samples", data.elapsedMillis().length), width / 2, y + 26, 0xFFC9D1D9);
    }

    private static int statusColor(byte status) {
        return switch (status) {
            case 0 -> 0xFF7EE787;
            case 1 -> 0xFFFFD166;
            case 2 -> 0xFFFFB454;
            default -> 0xFFFF6B6B;
        };
    }

    private static void drawLine(GuiGraphics graphics, int x0, int y0, int x1, int y1, int color) {
        int dx = Math.abs(x1 - x0), sx = x0 < x1 ? 1 : -1;
        int dy = -Math.abs(y1 - y0), sy = y0 < y1 ? 1 : -1;
        int error = dx + dy;
        while (true) {
            graphics.fill(x0, y0, x0 + 2, y0 + 2, color);
            if (x0 == x1 && y0 == y1) break;
            int twice = 2 * error;
            if (twice >= dy) { error += dy; x0 += sx; }
            if (twice <= dx) { error += dx; y0 += sy; }
        }
    }

    private static String formatTime(int millis) {
        return String.format(java.util.Locale.ROOT, "%d:%02d.%03d", millis / 60_000,
            millis / 1_000 % 60, millis % 1_000);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0 && data.elapsedMillis().length > 0
            && event.x() >= width / 2 && event.y() >= 50 && event.y() <= height - 35) {
            double fraction = Math.max(0.0, Math.min(1.0, (event.x() - width / 2.0) / Math.max(1.0, width / 2.0)));
            selectedSample = (int) Math.round((data.elapsedMillis().length - 1) * fraction);
            return true;
        }
        if (event.button() == 0 && event.x() < width / 2 && event.y() >= 50 && event.y() <= height - 35) {
            double fraction = Math.max(0.0, Math.min(1.0, (event.y() - 50.0) / Math.max(1.0, height - 85.0)));
            selectedSample = (int) Math.round((data.elapsedMillis().length - 1) * fraction);
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }
}
