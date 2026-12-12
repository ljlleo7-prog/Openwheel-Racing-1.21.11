package com.openwheelracing.client.hud;

import com.openwheelracing.content.race.SectorPerformance;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;
import java.util.Locale;

public final class SectorTimingDisplay {
    static final int BAR_HEIGHT = 12;

    private SectorTimingDisplay() {}

    static void drawBar(GuiGraphics graphics, Font font, List<SectorPerformance> sectors,
                        int lapElapsedMillis, int x, int y, int width) {
        for (int index = 0; index < 3; index++) {
            SectorPerformance sector = sectors.isEmpty() ? SectorPerformance.PENDING : sectors.get(index);
            int left = x + width * index / 3 + (index == 0 ? 0 : 1);
            int right = x + width * (index + 1) / 3 - (index == 2 ? 0 : 1);
            int status = switch (sector.status()) {
                case UNRANKED -> LapDeltaClient.STATUS_UNREACHED;
                case SLOWER -> LapDeltaClient.STATUS_SLOWER;
                case PERSONAL_BEST -> LapDeltaClient.STATUS_PERSONAL_BEST;
                case OVERALL_BEST -> LapDeltaClient.STATUS_SESSION_BEST;
            };
            graphics.fill(left, y, right, y + BAR_HEIGHT, splitStatusColor(status));
            int millis = displayedMillis(sectors, index, lapElapsedMillis);
            String text = String.format(Locale.ROOT, "S%d %06.3f", index + 1, millis / 1000.0);
            drawBarText(graphics, font, text, left, right, y);
        }
    }

    static int splitStatusColor(int status) {
        return switch (status) {
            case LapDeltaClient.STATUS_SESSION_BEST -> 0xFFD65CFF;
            case LapDeltaClient.STATUS_PERSONAL_BEST -> 0xFF34D058;
            case LapDeltaClient.STATUS_SLOWER -> 0xFFFFD044;
            default -> 0xFF333333;
        };
    }

    static int displayedMillis(List<SectorPerformance> sectors, int index, int lapElapsedMillis) {
        if (sectors.isEmpty()) return 0;
        int recordedMillis = sectors.get(index).millis();
        if (recordedMillis > 0) return recordedMillis;

        for (int previous = 0; previous < index; previous++) {
            int splitMillis = sectors.get(previous).millis();
            if (splitMillis == 0) return 0;
            lapElapsedMillis -= splitMillis;
        }
        return Math.max(0, lapElapsedMillis);
    }

    private static void drawBarText(GuiGraphics graphics, Font font, String text, int left, int right, int y) {
        int textWidth = font.width(text);
        float scale = Math.min(1.0f, (right - left - 4) / (float) textWidth);
        graphics.pose().pushMatrix();
        graphics.pose().translate((left + right) / 2, y + BAR_HEIGHT / 2);
        graphics.pose().scale(scale, scale);
        int x = -textWidth / 2;
        int top = -font.lineHeight / 2;
        graphics.drawString(font, text, x, top, 0xFFFFFFFF, false);
        graphics.pose().popMatrix();
    }

    public static void drawTimes(GuiGraphics graphics, Font font, List<SectorPerformance> sectors, int x, int y, int width) {
        for (int index = 0; index < sectors.size(); index++) {
            SectorPerformance sector = sectors.get(index);
            String label = "S" + (index + 1);
            String time = sector.millis() == 0 ? "--" : String.format(Locale.ROOT, "%.3f", sector.millis() / 1000.0);
            String text = label + " " + time;
            int cellWidth = width * (index + 1) / 3 - width * index / 3;
            if (font.width(text) > cellWidth - 2) text = time;
            text = font.plainSubstrByWidth(text, Math.max(0, cellWidth - 2));
            graphics.drawString(font, text, x + width * index / 3 + (cellWidth - font.width(text)) / 2, y, color(sector), false);
        }
    }

    public static void drawMarkers(GuiGraphics graphics, List<SectorPerformance> sectors, int x, int y) {
        for (int index = 0; index < sectors.size(); index++) {
            graphics.fill(x + 6 * index, y, x + 6 * index + 4, y + 5, color(sectors.get(index)));
        }
    }

    private static int color(SectorPerformance sector) {
        return switch (sector.status()) {
            case OVERALL_BEST -> 0xFFDE86FF;
            case PERSONAL_BEST -> 0xFF74E48F;
            case SLOWER -> 0xFFFFD044;
            case UNRANKED -> sector.millis() > 0 ? 0xFFC9D1D9 : 0xFF93A4B4;
        };
    }
}
