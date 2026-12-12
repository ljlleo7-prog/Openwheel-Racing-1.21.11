package com.openwheelracing.client.screen;

import com.openwheelracing.client.input.WheelInputSettings;
import com.openwheelracing.content.car.PedalProfile;
import com.openwheelracing.content.car.PrototypeCarSetup;
import com.openwheelracing.content.car.SteeringProfile;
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
    private final boolean persistOnSave;
    private PrototypeCarSetup draft;
    private enum ProfileTab { BRAKE, THROTTLE, STEERING }

    private ProfileTab tab = ProfileTab.BRAKE;
    private SteeringProfile steeringProfile;
    private int selectedPoint;
    private int x;
    private int y;
    private int panelWidth;
    private int graphHeight;

    PedalProfileScreen(Screen parent, WheelInputSettings settings) {
        this(parent, settings, null, false);
    }

    PedalProfileScreen(Screen parent, WheelInputSettings settings, PrototypeCarSetup previewSetup, boolean persistOnSave) {
        super(text("title"));
        this.parent = parent;
        this.settings = settings;
        this.persistOnSave = persistOnSave;
        PrototypeCarSetup preview = previewSetup;
        if (preview == null) {
            var player = net.minecraft.client.Minecraft.getInstance().player;
            preview = player != null
                && player.getVehicle() instanceof com.openwheelracing.content.entity.OpenwheelCarEntity car
                ? car.getSetup() : PrototypeCarSetup.DEFAULT;
        }
        draft = preview.withPedalProfiles(settings.localBrakeProfile, settings.localThrottleProfile);
        steeringProfile = new SteeringProfile(settings.localSteeringProfile);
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
                        setPedalProfile(pedalProfile().withReference(reference));
                        rebuildWidgets();
                    }).bounds(x + 12 + reference.ordinal() * referenceWidth, referenceY, referenceWidth - 2, 18).build());
                button.active = pedalProfile().reference(tab == ProfileTab.BRAKE) != reference;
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
        addRenderableWidget(Button.builder(text("factory"), ignored -> { if (tab == ProfileTab.STEERING) {
                steeringProfile = SteeringProfile.FACTORY;
            } else {
                setPedalProfile(PedalProfile.FACTORY);
            }
            rebuildWidgets(); })
            .bounds(x + 12, controls + 46, 72, 18).build());
        addRenderableWidget(Button.builder(text("done"), ignored -> saveAndReturn())
            .bounds(x + panelWidth - 84, controls + 46, 72, 18).build());
    }

    private void selectProfile(ProfileTab option) {
        tab = option;
        rebuildWidgets();
    }

    private PedalProfile pedalProfile() {
        return new PedalProfile(tab == ProfileTab.BRAKE ? draft.brakeProfile() : draft.throttleProfile());
    }

    private void setPedalProfile(PedalProfile profile) {
        draft = tab == ProfileTab.BRAKE ? draft.withPedalProfiles(profile.packed(), draft.throttleProfile())
            : draft.withPedalProfiles(draft.brakeProfile(), profile.packed());
    }

    private void saveAndReturn() {
        settings.localBrakeProfile = draft.brakeProfile();
        settings.localThrottleProfile = draft.throttleProfile();
        settings.localSteeringProfile = steeringProfile.packed();
        if (persistOnSave) {
            WheelInputSettings.set(settings);
            WheelInputSettings.save(net.minecraft.client.Minecraft.getInstance());
        }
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
        Component legend = text("grip");
        Component limitLegend = text(tab == ProfileTab.STEERING
            ? (steeringProfile.isFactory() ? "steering_factory" : "steering_target") : "target");
        boolean steering = tab == ProfileTab.STEERING;
        int legendY = steering ? y + 59 + graphHeight : y + 10;
        if (steering) {
            graphics.drawString(font, text("steering_reference"), x + 12, legendY, MUTED, false);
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
        boolean steering = tab == ProfileTab.STEERING;
        PedalProfile profile = steering ? null : pedalProfile();
        boolean braking = tab == ProfileTab.BRAKE;
        double max = steering ? SteeringProfile.MAX_QUARTER_DEGREES / 4.0
            : VehiclePhysics.predictedEraPedalGrip(draft, 360, braking) * 1.5;
        int previousGrip = bottom;
        int previousDemand = bottom;
        for (int px = 0; px <= graphWidth; px++) {
            double speed = 360.0 * px / graphWidth;
            double grip = steering ? 0.0 : VehiclePhysics.predictedEraPedalGrip(draft, speed, braking);
            int gripY = bottom - (int) Math.round(height * grip / max);
            double demand = steering ? steeringProfile.degreesAt(speed) : grip * profile.fractionAt(speed);
            int demandY = bottom - (int) Math.round(height * demand / max);
            if (px > 0) {
                if (!steering) graphics.vLine(left + px, Math.min(previousGrip, gripY), Math.max(previousGrip, gripY), MUTED);
                graphics.vLine(left + px, Math.min(previousDemand, demandY), Math.max(previousDemand, demandY), CURVE);
            }
            previousGrip = gripY;
            previousDemand = demandY;
        }
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("gui.openwheelracing.pedal." + key, args);
    }

    private double pointSliderValue() {
        return tab == ProfileTab.STEERING
            ? steeringProfile.quarterDegreesAt(selectedPoint) / (double) SteeringProfile.MAX_QUARTER_DEGREES
            : (pedalProfile().percentAt(selectedPoint) - 1.0) / (PedalProfile.MAX_PERCENT - 1);
    }

    private final class PointSlider extends AbstractSliderButton {
        PointSlider(int x, int y, int width) {
            super(x, y, width, 18, Component.empty(), pointSliderValue());
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            int speed = selectedPoint * PedalProfile.STEP_KMH;
            if (tab == ProfileTab.STEERING) {
                String degrees = String.format(java.util.Locale.ROOT, "%.2f", quarterDegrees() / 4.0);
                setMessage(text("steering_point", speed, degrees));
            } else {
                setMessage(text("point", speed, percent()));
            }
        }

        @Override
        protected void applyValue() {
            if (tab == ProfileTab.STEERING) {
                steeringProfile = steeringProfile.withPoint(selectedPoint, quarterDegrees());
            } else {
                setPedalProfile(pedalProfile().withPoint(selectedPoint, percent()));
            }
        }

        private int quarterDegrees() {
            return (int) Math.round(value * SteeringProfile.MAX_QUARTER_DEGREES);
        }

        private int percent() {
            return 1 + (int) Math.round(value * (PedalProfile.MAX_PERCENT - 1));
        }
    }
}
