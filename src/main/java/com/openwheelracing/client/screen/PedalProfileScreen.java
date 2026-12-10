package com.openwheelracing.client.screen;

import com.openwheelracing.client.input.WheelInputSettings;
import com.openwheelracing.content.car.PedalProfile;
import com.openwheelracing.content.car.PrototypeCarSetup;
import com.openwheelracing.content.entity.VehiclePhysics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class PedalProfileScreen extends Screen {
    private static final int MUTED = 0xFFABB9C9;
    private static final int TEXT = 0xFFE8EDF2;
    private static final int CURVE = 0xFF62D7FE;
    private final Screen parent;
    private final WheelInputSettings settings;
    private PrototypeCarSetup draft;
    private enum ProfileTab { BRAKE, THROTTLE, STEERING }

    private ProfileTab tab = ProfileTab.BRAKE;
    private PedalProfile steeringProfile;
    private int selectedPoint;
    private int x;
    private int y;
    private int panelWidth;
    private int graphHeight;

    PedalProfileScreen(Screen parent, WheelInputSettings settings) {
        super(text("title"));
        this.parent = parent;
        this.settings = settings;
        var player = net.minecraft.client.Minecraft.getInstance().player;
        PrototypeCarSetup preview = player != null
            && player.getVehicle() instanceof com.openwheelracing.content.entity.OpenwheelCarEntity car
            ? car.getSetup() : PrototypeCarSetup.DEFAULT;
        draft = preview.withPedalProfiles(settings.localBrakeProfile, settings.localThrottleProfile);
        steeringProfile = PedalProfile.steering(settings.localSteeringProfile);
    }

    @Override
    protected void init() {
        panelWidth = Math.min(440, width - 16);
        graphHeight = Math.max(24, Math.min(110, height - 152));
        int panelHeight = graphHeight + 144;
        x = (width - panelWidth) / 2;
        y = Math.max(0, (height - panelHeight) / 2);
        int referenceY = y + graphHeight + 50;
        int controls = referenceY + 22;

        int tabWidth = (panelWidth - 24) / ProfileTab.values().length;
        for (ProfileTab option : ProfileTab.values()) {
            Button button = addRenderableWidget(Button.builder(
                text(option.name().toLowerCase(java.util.Locale.ROOT)), ignored -> selectProfile(option))
                .bounds(x + 12 + option.ordinal() * tabWidth, y + 25, tabWidth - 2, 18).build());
            button.active = option != tab;
        }

        if (tab != ProfileTab.STEERING) {
            int referenceWidth = (panelWidth - 24) / 3;
            for (PedalProfile.Reference reference : PedalProfile.Reference.values()) {
                Button button = addRenderableWidget(Button.builder(
                    text("reference." + reference.name().toLowerCase(java.util.Locale.ROOT)), ignored -> {
                        setProfile(profile().withReference(reference));
                        rebuildWidgets();
                    }).bounds(x + 12 + reference.ordinal() * referenceWidth, referenceY, referenceWidth - 2, 18).build());
                button.active = profile().reference(tab == ProfileTab.BRAKE) != reference;
            }
        }

        int pointWidth = (panelWidth - 24) / PedalProfile.POINTS;
        for (int index = 0; index < PedalProfile.POINTS; index++) {
            int point = index;
            Button button = addRenderableWidget(Button.builder(Component.literal(Integer.toString(point * PedalProfile.STEP_KMH)),
                ignored -> {
                    selectedPoint = point;
                    rebuildWidgets();
                }).bounds(x + 12 + index * pointWidth, controls, pointWidth - 2, 17).build());
            button.active = point != selectedPoint;
        }
        addRenderableWidget(new PointSlider(x + 12, controls + 22, panelWidth - 24));
        addRenderableWidget(Button.builder(text("factory"), ignored -> { setProfile(tab == ProfileTab.STEERING ? PedalProfile.STEERING_FACTORY : PedalProfile.FACTORY); rebuildWidgets(); })
            .bounds(x + 12, controls + 46, 72, 18).build());
        addRenderableWidget(Button.builder(text("done"), ignored -> saveAndReturn())
            .bounds(x + panelWidth - 84, controls + 46, 72, 18).build());
    }

    private void selectProfile(ProfileTab option) {
        tab = option;
        rebuildWidgets();
    }

    private PedalProfile profile() {
        return switch (tab) {
            case BRAKE -> new PedalProfile(draft.brakeProfile());
            case THROTTLE -> new PedalProfile(draft.throttleProfile());
            case STEERING -> steeringProfile;
        };
    }

    private void setProfile(PedalProfile profile) {
        switch (tab) {
            case BRAKE -> draft = draft.withPedalProfiles(profile.packed(), draft.throttleProfile());
            case THROTTLE -> draft = draft.withPedalProfiles(draft.brakeProfile(), profile.packed());
            case STEERING -> steeringProfile = profile;
        }
    }

    private void saveAndReturn() {
        settings.localBrakeProfile = draft.brakeProfile();
        settings.localThrottleProfile = draft.throttleProfile();
        settings.localSteeringProfile = steeringProfile.packed();
        onClose();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // The parent may already have drawn the frame's blur.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xFF171D25);
        graphics.fill(x, y, x + panelWidth, y + graphHeight + 144, 0xFF252E39);
        graphics.drawString(font, title, x + 12, y + 10, TEXT, false);
        int right = x + panelWidth - 12;
        Component legend = text(tab == ProfileTab.STEERING ? "steering_reference" : "grip");
        Component limitLegend = text(tab == ProfileTab.STEERING ? "steering_target" : "target");
        boolean steering = tab == ProfileTab.STEERING;
        int legendY = steering ? y + 59 + graphHeight : y + 10;
        if (steering) {
            graphics.drawString(font, legend, x + 12, legendY, MUTED, false);
        } else {
            int legendX = right - font.width(limitLegend) - font.width(legend) - 8;
            if (legendX >= x + 20 + font.width(title)) {
                graphics.drawString(font, legend, legendX, legendY, MUTED, false);
            }
        }
        graphics.drawString(font, limitLegend, right - font.width(limitLegend), legendY, CURVE, false);
        drawGraph(graphics, x + 14, y + 46, panelWidth - 28, graphHeight - 2);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void drawGraph(GuiGraphics graphics, int left, int top, int graphWidth, int height) {
        int bottom = top + height;
        graphics.fill(left, top, left + graphWidth + 1, bottom + 1, 0xFF151E28);
        PedalProfile profile = profile();
        boolean steering = tab == ProfileTab.STEERING;
        boolean braking = tab == ProfileTab.BRAKE;
        double max = (steering ? 1.0 : VehiclePhysics.predictedEraPedalGrip(draft, 360, braking)) * 1.5;
        int previousGrip = bottom;
        int previousDemand = bottom;
        for (int px = 0; px <= graphWidth; px++) {
            double speed = 360.0 * px / graphWidth;
            double grip = steering ? 1.0 : VehiclePhysics.predictedEraPedalGrip(draft, speed, braking);
            int gripY = bottom - (int) Math.round(height * grip / max);
            int demandY = bottom - (int) Math.round(height * grip * profile.fractionAt(speed) / max);
            if (px > 0) {
                graphics.vLine(left + px, Math.min(previousGrip, gripY), Math.max(previousGrip, gripY), MUTED);
                graphics.vLine(left + px, Math.min(previousDemand, demandY), Math.max(previousDemand, demandY), CURVE);
            }
            previousGrip = gripY;
            previousDemand = demandY;
        }
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("gui.openwheelracing.pedal." + key, args);
    }

    private final class PointSlider extends AbstractSliderButton {
        PointSlider(int x, int y, int width) {
            super(x, y, width, 18, Component.empty(), (profile().percentAt(selectedPoint) - 1.0) / (PedalProfile.MAX_PERCENT - 1));
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(text(tab == ProfileTab.STEERING ? "steering_point" : "point", selectedPoint * PedalProfile.STEP_KMH, percent()));
        }

        @Override
        protected void applyValue() {
            setProfile(profile().withPoint(selectedPoint, percent()));
        }

        private int percent() {
            return 1 + (int) Math.round(value * (PedalProfile.MAX_PERCENT - 1));
        }
    }
}
