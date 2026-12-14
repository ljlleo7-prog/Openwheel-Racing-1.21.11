package com.openwheelracing.client.screen;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.client.input.WheelInputSettings;
import com.openwheelracing.content.car.CarHardware;
import com.openwheelracing.content.car.CarLivery;
import com.openwheelracing.content.car.CarLiveryColors;
import com.openwheelracing.content.car.PedalProfile;
import com.openwheelracing.content.car.PrototypeCarSetup;
import com.openwheelracing.content.car.CarSetupPrediction;
import com.openwheelracing.content.car.SteeringProfile;
import com.openwheelracing.content.item.PrototypeCarItem;
import com.openwheelracing.content.menu.CarAssemblyMenu;
import com.openwheelracing.content.block.entity.CarWorkstationType;
import com.openwheelracing.network.OWRNetwork;
import com.openwheelracing.registry.OWRDataComponents;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;

public class CarAssemblyScreen extends AbstractContainerScreen<CarAssemblyMenu> {
    private static final Identifier SCHEMATIC_TEXTURE =
        Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, "textures/gui/vault_car_schematic.png");
    private static final int[] WORKSTATION_SLOT_X = {34, 58, 28, 82, 58, 58, 136, 58, 58};
    private static final int[] WORKSTATION_SLOT_Y = {86, 96, 48, 86, 116, 66, 76, 28, 136};
    private int colorPickerChannel = -1;
    private CarWorkstationType visibleWorkstationType;
    private int pickerRed;
    private int pickerGreen;
    private int pickerBlue;
    private PrototypeCarSetup displayedSetup;
    private PrototypeCarSetup draftSetup;
    private final SetupSlider[] setupSliders = new SetupSlider[6];

    public CarAssemblyScreen(CarAssemblyMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        imageHeight = 242;
        imageWidth = 256;
        inventoryLabelY = 148;
    }

    @Override
    protected void init() {
        imageWidth = menu.getWorkstationType() == CarWorkstationType.SETUP ? 548 : 256;
        super.init();
        visibleWorkstationType = menu.getWorkstationType();
        displayedSetup = currentSetup();
        draftSetup = displayedSetup;
        if (colorPickerChannel >= 0) {
            addColorPickerWidgets();
            return;
        }
        if (visibleWorkstationType == CarWorkstationType.SETUP) {
            addSetupSliders();
            addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.car_assembly.era_curves"), button -> openPedalCurves())
                .bounds(leftPos + 12, topPos + 130, 74, 16)
                .build());
            addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.car_assembly.controls"), button -> openDriverControls())
                .bounds(leftPos + 89, topPos + 130, 74, 16)
                .build());
            addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.car_assembly.reset"), button -> resetDraftSetup())
                .bounds(leftPos + 398, topPos + 166, 42, 16)
                .build());
            addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.car_assembly.apply"), button -> applyDraftSetup())
                .bounds(leftPos + 443, topPos + 166, 48, 16)
                .build());
            addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.car_assembly.repair"), button -> OWRNetwork.sendToServer(new OWRNetwork.RepairCarMessage()))
                .bounds(leftPos + 494, topPos + 166, 46, 16)
                .build());
        } else if (menu.allowsSetup()) {
            addTuneButtons(0, 28);
            addTuneButtons(3, 43);
            addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.car_assembly.repair"), button -> OWRNetwork.sendToServer(new OWRNetwork.RepairCarMessage()))
                .bounds(leftPos + 190, topPos + 98, 52, 14)
                .build());
        }
        if (menu.allowsLivery()) {
            addLiveryButtons(88);
            addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.car_assembly.edit_livery"), button -> openLiveryEditor())
                .bounds(leftPos + 184, topPos + 112, 62, 14)
                .build());
            addLiveryColorButtons(132);
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (visibleWorkstationType == CarWorkstationType.SETUP && !currentSetup().equals(displayedSetup)) {
            rebuildWidgets();
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        if (visibleWorkstationType != menu.getWorkstationType()) {
            rebuildWidgets();
        }
        int x = leftPos;
        int y = topPos;

        graphics.fill(x, y, x + imageWidth, y + imageHeight, 0xFF090B0F);
        if (visibleWorkstationType == CarWorkstationType.SETUP) {
            renderDedicatedSetup(graphics, x, y);
            return;
        }

        // Unified dark-deepslate Minecraft motorsport chrome (coherent with TeamVaultScreen)
        drawBevelPanel(graphics, x, y, imageWidth, imageHeight, 0xFF2B303A, 0xFF4A5263, 0xFF11141A);
        graphics.fill(x + 2, y + 2, x + imageWidth - 2, y + 5, 0xFF5BBCE8);
        graphics.fill(x + 2, y + 5, x + imageWidth - 2, y + 22, 0xFF232730);
        graphics.fill(x + 2, y + 22, x + imageWidth - 2, y + 23, 0xFF12151B);

        graphics.drawString(font, title, x + 8, y + 9, 0xFFF3F8FC, true);
        Component modeBadge = Component.translatable(switch (visibleWorkstationType) {
            case CONSTRUCTION -> "screen.openwheelracing.car_assembly.mode.build";
            case LIVERY -> "screen.openwheelracing.car_assembly.mode.livery";
            default -> "screen.openwheelracing.car_assembly.mode.legacy";
        });
        graphics.drawString(font, modeBadge, x + imageWidth - font.width(modeBadge) - 8, y + 9, 0xFF55FFFF, true);

        // Left workstation bay (top-down F1 car schematic + output bay) + Right control/status bay
        drawInsetBox(graphics, x + 6, y + 23, 164, 132);
        drawInsetBox(graphics, x + 174, y + 23, 76, 132);
        // Bottom player inventory dock
        drawBevelPanel(graphics, x + 6, y + 156, 244, 82, 0xFF232730, 0xFF3C4352, 0xFF14171D);

        if (menu.allowsConstruction()) {
            graphics.blit(RenderPipelines.GUI_TEXTURED, SCHEMATIC_TEXTURE, x + 18, y + 24, 0.0f, 0.0f, 96, 128, 192, 256, 192, 256);
        } else {
            graphics.drawString(font, Component.translatable("screen.openwheelracing.car_assembly.insert_car"), x + 36, y + 80, 0xFFADB7C2, false);
        }

        String[] slotTags = {"CH", "PU", "TY", "EL", "GB", "ST", "CAR", "FW", "RW"};
        int filledParts = 0;
        for (int slot = 0; slot < WORKSTATION_SLOT_X.length; slot++) {
            if (slot == 6 || menu.allowsConstruction()) {
                int sx = x + WORKSTATION_SLOT_X[slot];
                int sy = y + WORKSTATION_SLOT_Y[slot];
                drawSlot(graphics, sx, sy);
                boolean hasItem = !menu.getContainer().getItem(slot).isEmpty();
                if (slot != 6 && hasItem) {
                    filledParts++;
                    drawOutline(graphics, sx - 1, sy - 1, 18, 18, 0xFF55FFFF);
                }
                if (slot == 6) {
                    graphics.drawString(font, slotTags[slot], sx, sy - 9, 0xFF55FFFF, true);
                } else if (!hasItem) {
                    graphics.drawString(font, slotTags[slot], sx + 2, sy + 4, 0xCC8CCBE4, false);
                }
            }
        }
        if (menu.allowsConstruction()) {
            graphics.fill(x + 116, y + 83, x + 132, y + 85, 0xFF5BBCE8);
            graphics.fill(x + 118, y + 98, x + 162, y + 104, 0xFF090B0F);
            graphics.fill(x + 119, y + 99, x + 161, y + 103, 0xFF171B22);
            int progress = menu.getScaledProgress();
            if (progress > 0) {
                int fillW = Math.min(42, progress * 42 / 24);
                graphics.fill(x + 119, y + 99, x + 119 + fillW, y + 103, 0xFF55FFFF);
            }
            if (!menu.allowsSetup() && !menu.allowsLivery()) {
                graphics.drawString(font, Component.translatable("screen.openwheelracing.car_assembly.parts"), x + 180, y + 32, 0xFF8CCBE4, false);
                graphics.drawString(font, filledParts + " / 8", x + 180, y + 44, filledParts == 8 ? 0xFF55FF55 : 0xFFF3F8FC, true);
                graphics.drawString(font, progress > 0 ? Component.translatable("screen.openwheelracing.car_assembly.building") : (filledParts == 8 ? Component.translatable("screen.openwheelracing.car_assembly.ready") : Component.translatable("screen.openwheelracing.car_assembly.add_parts")),
                    x + 180, y + 60, progress > 0 ? 0xFFFFC779 : 0xFFADB7C2, false);
            }
        }

        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                drawSlot(graphics, x + 46 + column * 18, y + 160 + row * 18);
            }
        }
        for (int column = 0; column < 9; column++) {
            drawSlot(graphics, x + 46 + column * 18, y + 218);
        }

        if (menu.allowsSetup()) {
            graphics.drawString(font, Component.translatable("screen.openwheelracing.car_assembly.setup"), x + 180, y + 28, 0xFF8CCBE4, false);
            graphics.drawString(font, "P", x + 190, y + 30, 0xFFF3F8FC, false);
            graphics.drawString(font, "T", x + 190, y + 45, 0xFFF3F8FC, false);
            graphics.drawString(font, "A", x + 190, y + 60, 0xFFF3F8FC, false);
            graphics.drawString(font, "G", x + 190, y + 75, 0xFFF3F8FC, false);
        }
        if (menu.allowsLivery()) {
            graphics.drawString(font, Component.translatable("screen.openwheelracing.car_assembly.livery"), x + 180, y + 76, 0xFF8CCBE4, false);
        }
        graphics.drawString(font, playerInventoryTitle, x + 12, y + 125, 0xFFCBD9E2, false);
        if (!menu.getOutputStack().isEmpty() && menu.allowsSetup()) {
            ComponentDamageDisplay.drawCompact(graphics, font, PrototypeCarItem.getComponentDamage(menu.getOutputStack()), x + 178, y + 86, 0xFFCBD9E2);
        }
        if (!menu.getOutputStack().isEmpty() && menu.allowsLivery()) {
            String name = CarLivery.fromIndex(PrototypeCarItem.getLivery(menu.getOutputStack())).displayName();
            graphics.drawString(font, font.plainSubstrByWidth(name, 66), x + 180, y + 100, 0xFFF3F8FC, false);
            CarLiveryColors colors = PrototypeCarItem.getLiveryColors(menu.getOutputStack());
            graphics.fill(x + 178, y + 144, x + 185, y + 151, 0xFF000000 | colors.body());
            graphics.fill(x + 178, y + 155, x + 185, y + 162, 0xFF000000 | colors.accent1());
            graphics.fill(x + 178, y + 166, x + 185, y + 173, 0xFF000000 | colors.accent2());
            graphics.drawString(font, "B " + CarLiveryColors.colorName(colors.body()), x + 188, y + 144, 0xFFCBD9E2, false);
            graphics.drawString(font, "A1 " + CarLiveryColors.colorName(colors.accent1()), x + 188, y + 155, 0xFFCBD9E2, false);
            graphics.drawString(font, "A2 " + CarLiveryColors.colorName(colors.accent2()), x + 188, y + 166, 0xFFCBD9E2, false);
        }
        if (colorPickerChannel >= 0) {
            renderColorPicker(graphics);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Avoid Minecraft's blur pass while still running AbstractContainerScreen's renderBg pass.
        graphics.fill(0, 0, width, height, 0xA010151D);
        renderBg(graphics, partialTick, mouseX, mouseY);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (visibleWorkstationType == CarWorkstationType.SETUP) renderCurrentSetupMarkers(graphics);
        renderTooltip(graphics, mouseX, mouseY);
    }

    private void drawSlot(GuiGraphics graphics, int x, int y) {
        drawInsetBox(graphics, x - 1, y - 1, 18, 18);
    }

    private void addTuneButtons(int setupSlot, int yOffset) {
        addRenderableWidget(Button.builder(Component.literal("-"), button -> sendRelativeTune(setupSlot, -1))
            .bounds(leftPos + 214, topPos + yOffset, 12, 11)
            .build());
        addRenderableWidget(Button.builder(Component.literal("+"), button -> sendRelativeTune(setupSlot, 1))
            .bounds(leftPos + 232, topPos + yOffset, 12, 11)
            .build());
    }

    private void addSetupSliders() {
        PrototypeCarSetup setup = draftSetup;
        int sliderX = leftPos + 174;
        int sliderWidth = 210;
        setupSliders[0] = null;
        setupSliders[1] = addRenderableWidget(new SetupSlider(sliderX, topPos + 32, sliderWidth, 18, 1, 3, 7, setup.frontWing(), "screen.openwheelracing.car_assembly.slider.front_wing", "°"));
        setupSliders[2] = addRenderableWidget(new SetupSlider(sliderX, topPos + 52, sliderWidth, 18, 2, 9, 15, setup.rearWing(), "screen.openwheelracing.car_assembly.slider.rear_wing", "°"));
        setupSliders[4] = addRenderableWidget(new SetupSlider(sliderX, topPos + 72, sliderWidth, 18, 4, 0, 10, setup.antiRoll(), "screen.openwheelracing.car_assembly.slider.anti_roll", ""));
        setupSliders[3] = addRenderableWidget(new SetupSlider(sliderX, topPos + 92, sliderWidth, 18, 3, 0, 2, setup.gearing(), "screen.openwheelracing.car_assembly.slider.final_drive", ""));
        setupSliders[5] = addRenderableWidget(new SetupSlider(sliderX, topPos + 112, sliderWidth, 18, 5, 50, 65, setup.brakeBias(), "screen.openwheelracing.car_assembly.slider.brake_bias", "% F"));
    }

    private void renderDedicatedSetup(GuiGraphics graphics, int x, int y) {
        // Minecraft dark-deepslate beveled workstation chrome (matching renewed TeamVaultScreen)
        drawBevelPanel(graphics, x, y, imageWidth, imageHeight, 0xFF2B303A, 0xFF4A5263, 0xFF11141A);
        graphics.fill(x + 2, y + 2, x + imageWidth - 2, y + 5, 0xFF5BBCE8);
        drawInsetBox(graphics, x + 8, y + 8, 158, 144);
        drawInsetBox(graphics, x + 170, y + 8, 220, 144);
        drawInsetBox(graphics, x + 394, y + 8, imageWidth - 402, 152);
        drawBevelPanel(graphics, x + 8, y + 156, 382, 82, 0xFF232730, 0xFF3C4352, 0xFF14171D);

        graphics.drawString(font, title, x + 14, y + 13, 0xFFF3F8FC, true);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.car_assembly.power_mode_locked"), x + 176, y + 15, 0xFF8CCBE4, false);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.car_assembly.car_slot"), x + 14, y + 80, 0xFFADB7C2, false);
        drawSlot(graphics, x + WORKSTATION_SLOT_X[6], y + WORKSTATION_SLOT_Y[6]);

        // Fitted Hardware summary (works seamlessly both before and after parts development / quota)
        CarHardware hw = currentHardware();
        boolean hasDev = !hw.parts().isEmpty();
        graphics.drawString(font, Component.translatable(hasDev ? "screen.openwheelracing.car_assembly.hardware_registered" : "screen.openwheelracing.car_assembly.hardware_stock"),
            x + 14, y + 32, hasDev ? 0xFF55FFFF : 0xFF8B949E, false);
        Component hwLine1 = hasDev ? Component.literal(compactHardwareLine(hw, CarHardware.Slot.FRONT_WING, CarHardware.Slot.REAR_WING)) : Component.translatable("screen.openwheelracing.car_assembly.baseline_specs");
        Component hwLine2 = hasDev ? Component.literal(compactHardwareLine(hw, CarHardware.Slot.CHASSIS, CarHardware.Slot.ENGINE)) : Component.translatable("screen.openwheelracing.car_assembly.setup_pre_post_research");
        graphics.drawString(font, font.plainSubstrByWidth(hwLine1.getString(), 146), x + 14, y + 44, 0xFFCBD9E2, false);
        graphics.drawString(font, font.plainSubstrByWidth(hwLine2.getString(), 146), x + 14, y + 56, 0xFFCBD9E2, false);

        drawCombinedPrediction(graphics, x + 400, y + 14, hw);
        for (int row = 0; row < 3; row++) for (int column = 0; column < 9; column++)
            drawSlot(graphics, x + 46 + column * 18, y + 160 + row * 18);
        for (int column = 0; column < 9; column++) drawSlot(graphics, x + 46 + column * 18, y + 218);
        graphics.drawString(font, playerInventoryTitle, x + 12, y + 160, 0xFFCBD9E2, false);
        int progress = menu.getScaledProgress();
        if (progress > 0) graphics.fill(x + 174, y + 144, x + 174 + progress * 8, y + 147, 0xFF55AAFF);
    }

    private void drawCombinedPrediction(GuiGraphics graphics, int x, int y, CarHardware hw) {
        int bits = (hw == null ? CarHardware.LEGACY : hw).physicsBits();
        CarSetupPrediction.Summary summary = CarSetupPrediction.combinedWithHardwareFactors(
            draftSetup.power() / 3.0, draftSetup.gearing() / 2.0,
            (draftSetup.frontWing() - 3) / 4.0, (draftSetup.rearWing() - 9) / 6.0,
            draftSetup.antiRoll() / 10.0, (draftSetup.brakeBias() - 50) / 15.0,
            CarHardware.physicsFactor(bits, CarHardware.Slot.ENGINE),
            CarHardware.physicsFactor(bits, CarHardware.Slot.GEARBOX),
            CarHardware.physicsFactor(bits, CarHardware.Slot.CHASSIS));
        graphics.drawString(font, Component.translatable("screen.openwheelracing.car_assembly.combined_draft"), x, y, 0xFFF3F8FC, true);
        drawMeterLine(graphics, x, y + 12, "screen.openwheelracing.car_assembly.meter.accel", summary.acceleration(), false);
        drawMeterLine(graphics, x, y + 26, "screen.openwheelracing.car_assembly.meter.vmax", summary.topSpeed(), false);
        drawMeterLine(graphics, x, y + 40, "screen.openwheelracing.car_assembly.meter.grip", summary.grip(), false);
        drawMeterLine(graphics, x, y + 54, "screen.openwheelracing.car_assembly.meter.drag", summary.drag(), false);
        drawMeterLine(graphics, x, y + 68, "screen.openwheelracing.car_assembly.meter.balance", summary.balance(), true);

        double ld = draftSetup.clACoefficient() / Math.max(0.01, draftSetup.cdACoefficient());
        graphics.drawString(font, Component.translatable("screen.openwheelracing.car_assembly.aero_ld", String.format(Locale.ROOT, "%.2f", ld)), x, y + 86, 0xFF8CCBE4, false);

        // Coherent link to latest ERA curve & hotkey/assist state
        WheelInputSettings ws = WheelInputSettings.copyOfCurrent();
        boolean customCurve = ws.localBrakeProfile != PedalProfile.FACTORY.packed()
            || ws.localThrottleProfile != PedalProfile.FACTORY.packed()
            || ws.localSteeringProfile != SteeringProfile.FACTORY.packed();
        graphics.drawString(font, Component.translatable(customCurve ? "screen.openwheelracing.car_assembly.era_custom" : "screen.openwheelracing.car_assembly.era_factory"), x, y + 99,
            customCurve ? 0xFF55FFFF : 0xFFADB7C2, false);
        Component assistLine = ws.customKeyboardAssist
            ? Component.translatable("screen.openwheelracing.car_assembly.assist_custom_wasm")
            : Component.translatable("screen.openwheelracing.car_assembly.trail_brake", ws.trailBrakingPercent);
        graphics.drawString(font, assistLine, x, y + 111, 0xFFCBD9E2, false);
    }

    private void drawMeterLine(GuiGraphics graphics, int x, int y, String name, double position, boolean balance) {
        int color = CarSetupPrediction.color(position);
        String valueKey = balance
            ? (position < 0.40 ? "screen.openwheelracing.car_assembly.meter.oversteer" : position > 0.60 ? "screen.openwheelracing.car_assembly.meter.understeer" : "screen.openwheelracing.car_assembly.meter.neutral")
            : (position < 0.34 ? "screen.openwheelracing.car_assembly.meter.low" : position > 0.66 ? "screen.openwheelracing.car_assembly.meter.high" : "screen.openwheelracing.car_assembly.meter.medium");
        Component label = Component.translatable(valueKey);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.car_assembly.meter_line", Component.translatable(name), label), x, y, color, false);
        int barX = x, barY = y + 9, barW = 136;
        graphics.fill(barX, barY, barX + barW, barY + 3, 0xFF10141A);
        if (balance) {
            int center = barX + barW / 2;
            int pos = barX + (int) Math.round(position * (barW - 2));
            graphics.fill(center, barY - 1, center + 1, barY + 4, 0xFF6B7785);
            graphics.fill(Math.min(center, pos), barY, Math.max(center, pos) + 2, barY + 3, color);
        } else {
            int fillW = (int) Math.round(position * barW);
            graphics.fill(barX, barY, barX + fillW, barY + 3, color);
        }
    }

    private static String compactHardwareLine(CarHardware hw, CarHardware.Slot a, CarHardware.Slot b) {
        CarHardware.Part pa = hw.parts().get(a);
        CarHardware.Part pb = hw.parts().get(b);
        String sa = a.name().substring(0, Math.min(2, a.name().length())) + ":" + (pa == null ? "stk" : pa.model());
        String sb = b.name().substring(0, Math.min(2, b.name().length())) + ":" + (pb == null ? "stk" : pb.model());
        return sa + " " + sb;
    }

    private CarHardware currentHardware() {
        if (menu.getOutputStack().isEmpty()) return CarHardware.LEGACY;
        CarHardware hw = menu.getOutputStack().get(OWRDataComponents.CAR_HARDWARE.get());
        return hw == null ? CarHardware.LEGACY : hw;
    }

    private void openPedalCurves() {
        Minecraft.getInstance().setScreen(new PedalProfileScreen(this, WheelInputSettings.copyOfCurrent(), draftSetup, true));
    }

    private void openDriverControls() {
        Minecraft.getInstance().setScreen(new OpenwheelSetupScreen(this));
    }

    private void resetDraftSetup() {
        draftSetup = PrototypeCarSetup.DEFAULT.withTyreCompound(displayedSetup.grip())
            .withPedalProfiles(displayedSetup.brakeProfile(), displayedSetup.throttleProfile());
        rebuildWidgets();
    }

    private static void drawBevelPanel(GuiGraphics g, int x, int y, int w, int h, int bg, int hi, int lo) {
        g.fill(x, y, x + w, y + h, 0xFF090B0F);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
        g.fill(x + 1, y + 1, x + w - 1, y + 2, hi);
        g.fill(x + 1, y + 1, x + 2, y + h - 1, hi);
        g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, lo);
        g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, lo);
    }

    private static void drawInsetBox(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF171B22);
        g.fill(x, y, x + w, y + 1, 0xFF0A0C10);
        g.fill(x, y, x + 1, y + h, 0xFF0A0C10);
        g.fill(x, y + h - 1, x + w, y + h, 0xFF475061);
        g.fill(x + w - 1, y, x + w, y + h, 0xFF475061);
    }

    private static void drawOutline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    private void renderCurrentSetupMarkers(GuiGraphics graphics) {
        for (SetupSlider slider : setupSliders) {
            if (slider == null) continue;
            int markerX = slider.getX() + 4 + (int) Math.round(slider.currentPosition() * (slider.getWidth() - 8));
            int top = slider.getY() - 2;
            graphics.fill(markerX - 2, top, markerX + 3, top + 2, 0xFFFFFFFF);
            graphics.fill(markerX, top + 2, markerX + 1, slider.getY() + slider.getHeight() + 1, 0xFFFFFFFF);
        }
        graphics.drawString(font, Component.translatable("screen.openwheelracing.car_assembly.current_marker"), leftPos + 396, topPos + 134, 0xFFADB7C2, false);
    }

    private void applyDraftSetup() {
        if (menu.getOutputStack().isEmpty() || draftSetup.equals(displayedSetup)) return;
        OWRNetwork.sendToServer(new OWRNetwork.ApplyCarSetupMessage(draftSetup.power(), draftSetup.gearing(),
            draftSetup.frontWing(), draftSetup.rearWing(), draftSetup.antiRoll(), draftSetup.brakeBias()));
    }

    private PrototypeCarSetup currentSetup() {
        return menu.getOutputStack().isEmpty() ? PrototypeCarSetup.DEFAULT : PrototypeCarItem.getSetup(menu.getOutputStack());
    }

    private void sendRelativeTune(int slot, int delta) {
        PrototypeCarSetup setup = currentSetup();
        int current = slot == 0 ? setup.power() : setup.gearing();
        OWRNetwork.sendToServer(new OWRNetwork.TuneCarMessage(slot, current + delta));
    }

    private class SetupSlider extends AbstractSliderButton {
        private final int slot;
        private final int min;
        private final int max;
        private final String label;
        private final String suffix;

        SetupSlider(int x, int y, int width, int height, int slot, int min, int max, int initial, String label, String suffix) {
            super(x, y, width, height, Component.empty(), (initial - min) / (double) (max - min));
            this.slot = slot; this.min = min; this.max = max; this.label = label; this.suffix = suffix;
            updateMessage();
        }

        private int selectedValue() { return min + (int) Math.round(value * (max - min)); }
        @Override protected void updateMessage() { setMessage(Component.translatable(label, selectedValue(), suffix)); }
        @Override protected void applyValue() { draftSetup = draftSetup.withTuning(slot, selectedValue()); }
        private double normalizedValue() { return (selectedValue() - min) / (double) (max - min); }
        private double currentPosition() {
            int current = switch (slot) {
                case 0 -> displayedSetup.power(); case 1 -> displayedSetup.frontWing(); case 2 -> displayedSetup.rearWing();
                case 3 -> displayedSetup.gearing(); case 4 -> displayedSetup.antiRoll(); case 5 -> displayedSetup.brakeBias(); default -> min;
            };
            return (current - min) / (double) (max - min);
        }
    }

    private void addLiveryButtons(int yOffset) {
        addRenderableWidget(Button.builder(Component.literal("-"), button -> OWRNetwork.sendToServer(new OWRNetwork.CycleLiveryMessage(-1)))
            .bounds(leftPos + 214, topPos + yOffset, 12, 11)
            .build());
        addRenderableWidget(Button.builder(Component.literal("+"), button -> OWRNetwork.sendToServer(new OWRNetwork.CycleLiveryMessage(1)))
            .bounds(leftPos + 232, topPos + yOffset, 12, 11)
            .build());
    }

    private void addLiveryColorButtons(int yOffset) {
        addRenderableWidget(Button.builder(Component.literal("B"), button -> openColorPicker(0))
            .bounds(leftPos + 190, topPos + yOffset, 12, 11)
            .build());
        addRenderableWidget(Button.builder(Component.literal("A1"), button -> openColorPicker(1))
            .bounds(leftPos + 207, topPos + yOffset, 14, 11)
            .build());
        addRenderableWidget(Button.builder(Component.literal("A2"), button -> openColorPicker(2))
            .bounds(leftPos + 232, topPos + yOffset, 14, 11)
            .build());
    }

    private void openLiveryEditor() {
        if (!menu.getOutputStack().isEmpty()) {
            Minecraft.getInstance().setScreen(new LiveryEditorScreen(this, menu.getOutputStack()));
        }
    }

    private void openColorPicker(int channel) {
        if (menu.getOutputStack().isEmpty()) {
            return;
        }
        colorPickerChannel = channel;
        int color = PrototypeCarItem.getLiveryColors(menu.getOutputStack()).channel(channel);
        pickerRed = CarLiveryColors.red(color);
        pickerGreen = CarLiveryColors.green(color);
        pickerBlue = CarLiveryColors.blue(color);
        rebuildWidgets();
    }

    private void closeColorPicker() {
        colorPickerChannel = -1;
        rebuildWidgets();
    }

    private void applyColorPicker() {
        if (colorPickerChannel >= 0) {
            int color = CarLiveryColors.rgb(pickerRed, pickerGreen, pickerBlue);
            OWRNetwork.sendToServer(new OWRNetwork.SetLiveryColorMessage(colorPickerChannel, color));
        }
        closeColorPicker();
    }

    private void addColorPickerWidgets() {
        int x = leftPos + 60;
        int y = topPos + 64;
        addRenderableWidget(new RgbSlider(x, y, 112, 18, 0));
        addRenderableWidget(new RgbSlider(x, y + 24, 112, 18, 1));
        addRenderableWidget(new RgbSlider(x, y + 48, 112, 18, 2));
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.car_assembly.apply"), button -> applyColorPicker())
            .bounds(leftPos + 70, topPos + 128, 52, 18)
            .build());
        addRenderableWidget(Button.builder(Component.translatable("screen.openwheelracing.car_assembly.cancel"), button -> closeColorPicker())
            .bounds(leftPos + 134, topPos + 128, 52, 18)
            .build());
    }

    private void renderColorPicker(GuiGraphics graphics) {
        int x = leftPos + 34;
        int y = topPos + 34;
        int color = CarLiveryColors.rgb(pickerRed, pickerGreen, pickerBlue);
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0x99090B0F);
        drawBevelPanel(graphics, x, y, 188, 118, 0xFF2B303A, 0xFF4A5263, 0xFF11141A);
        graphics.fill(x + 2, y + 2, x + 186, y + 5, 0xFF5BBCE8);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.car_assembly.rgb_channel", Component.translatable(channelLabel(colorPickerChannel))), x + 10, y + 10, 0xFFF3F8FC, true);
        drawInsetBox(graphics, x + 131, y + 13, 42, 42);
        graphics.fill(x + 132, y + 14, x + 172, y + 54, color);
        graphics.drawString(font, CarLiveryColors.colorName(color), x + 126, y + 60, 0xFFCBD9E2, false);
        graphics.drawString(font, "R", x + 12, y + 34, 0xFFFF6B6B, true);
        graphics.drawString(font, "G", x + 12, y + 58, 0xFF55FF88, true);
        graphics.drawString(font, "B", x + 12, y + 82, 0xFF5BBCE8, true);
    }

    private static String channelLabel(int channel) {
        return switch (channel) {
            case 0 -> "screen.openwheelracing.car_assembly.color.body";
            case 1 -> "screen.openwheelracing.car_assembly.color.accent_1";
            case 2 -> "screen.openwheelracing.car_assembly.color.accent_2";
            default -> "screen.openwheelracing.car_assembly.color.generic";
        };
    }

    private class RgbSlider extends AbstractSliderButton {
        private final int channel;

        private RgbSlider(int x, int y, int width, int height, int channel) {
            super(x, y, width, height, Component.empty(), 0.0);
            this.channel = channel;
            value = valueForChannel(channel) / 255.0;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal(Integer.toString(valueForChannel(channel))));
        }

        @Override
        protected void applyValue() {
            int valueInt = (int) Math.round(value * 255.0);
            switch (channel) {
                case 0 -> pickerRed = valueInt;
                case 1 -> pickerGreen = valueInt;
                case 2 -> pickerBlue = valueInt;
                default -> {
                }
            }
        }

        private int valueForChannel(int channel) {
            return switch (channel) {
                case 0 -> pickerRed;
                case 1 -> pickerGreen;
                case 2 -> pickerBlue;
                default -> 0;
            };
        }
    }
}
