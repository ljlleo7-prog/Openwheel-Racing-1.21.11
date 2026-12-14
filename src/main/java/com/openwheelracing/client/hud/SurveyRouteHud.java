package com.openwheelracing.client.hud;

import com.openwheelracing.client.render.SurveyRouteOverlay;
import com.openwheelracing.content.track.survey.SurveyRouteLocalizer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.DeltaTracker;
import net.minecraft.network.chat.Component;

import java.util.Locale;

public final class SurveyRouteHud {
    private SurveyRouteHud() {}

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (!SurveyRouteOverlay.visible() || mc.options.hideGui || mc.player == null) return;
        int y = 8;
        if (SurveyRouteOverlay.recording() && (mc.level.getGameTime() / 8L & 1L) == 0L) {
            Component warning = Component.translatable("hud.openwheelracing.survey.recording");
            int warningX = (graphics.guiWidth() - mc.font.width(warning)) / 2;
            graphics.drawString(mc.font, warning, warningX, 28, 0xFFFF3030, true);
        }
        boolean pitSurvey = SurveyRouteOverlay.trackName().startsWith("PIT ");
        String titleKey = SurveyRouteOverlay.recording() ? (pitSurvey ? "hud.openwheelracing.survey.pit_recording" : "hud.openwheelracing.survey.recording_title")
            : pitSurvey && SurveyRouteOverlay.rawCount() > 0 ? "hud.openwheelracing.survey.pit_saved"
            : SurveyRouteOverlay.nodeCount() == 0 ? "hud.openwheelracing.survey.armed" : "hud.openwheelracing.survey.title";
        graphics.drawString(mc.font, Component.translatable(titleKey, SurveyRouteOverlay.trackName()), 8, y, 0xFFFFFFFF, true);
        y += 11;
        graphics.drawString(mc.font, Component.translatable("hud.openwheelracing.survey.stats", SurveyRouteOverlay.rawCount(), SurveyRouteOverlay.nodeCount(), Math.round(SurveyRouteOverlay.length())), 8, y, 0xFFB8C2CC, true);
        SurveyRouteLocalizer.Result result = SurveyRouteOverlay.localization();
        if (result == null) return;
        y += 11;
        int color = switch (result.status()) {
            case TRACKED -> 0xFF34D058;
            case LOW_CONFIDENCE -> 0xFFFFD044;
            case AMBIGUOUS -> 0xFFD65CFF;
            case UNTRACKED -> 0xFFDA1A20;
        };
        String statusKey = "hud.openwheelracing.survey.status." + result.status().name().toLowerCase(Locale.ROOT);
        Component detail = result.best().map(candidate -> Component.translatable("hud.openwheelracing.survey.detail",
            Component.translatable(statusKey),
            String.format(Locale.ROOT, "%.1f", candidate.distanceAlongRoute()),
            String.format(Locale.ROOT, "%+.1f", candidate.signedLateralDistance()),
            String.format(Locale.ROOT, "%.1f", Math.abs(candidate.verticalDelta())),
            String.format(Locale.ROOT, "%.0f", result.confidence() * 100.0))).orElse(Component.translatable(statusKey));
        graphics.drawString(mc.font, detail, 8, y, color, true);
        if (result.second().isPresent()) {
            var candidate = result.second().get();
            graphics.drawString(mc.font, Component.translatable("hud.openwheelracing.survey.candidate",
                String.format(Locale.ROOT, "%.1f", candidate.distanceAlongRoute()), candidate.segmentIndex()), 8, y + 11, 0xFFB67CFF, true);
        }
    }
}
