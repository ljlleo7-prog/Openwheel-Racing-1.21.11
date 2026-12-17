package com.openwheelracing.client.screen;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.car.CarComponentDamage;
import com.openwheelracing.content.car.CarHardware;
import com.openwheelracing.content.menu.CarPartsReplacementMenu;
import com.openwheelracing.content.item.PrototypeCarItem;
import com.openwheelracing.content.block.entity.CarPartsReplacementWorkstationBlockEntity;
import com.openwheelracing.network.OWRNetwork;
import com.openwheelracing.registry.OWRDataComponents;
import com.openwheelracing.registry.OWRItems;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public class CarPartsReplacementScreen extends AbstractContainerScreen<CarPartsReplacementMenu> {
    private static final Identifier SCHEMATIC_TEXTURE =
        Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, "textures/gui/vault_car_schematic.png");
    private Button startButton;
    private Button cycleSlotButton;
    private Button uninstallButton;
    private int selectedUninstallIndex;

    public CarPartsReplacementScreen(CarPartsReplacementMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 340;
        imageHeight = 242;
        inventoryLabelY = 148;
    }

    @Override
    protected void init() {
        super.init();
        startButton = addRenderableWidget(Button.builder(
            Component.translatable("screen.openwheelracing.car_parts_replacement.start"),
            button -> OWRNetwork.sendToServer(new OWRNetwork.StartPartReplacementMessage()))
            .bounds(leftPos + 124, topPos + 86, 92, 16)
            .build());
        cycleSlotButton = addRenderableWidget(Button.builder(
            selectedSlotLabel(),
            button -> {
                selectedUninstallIndex = (selectedUninstallIndex + 1) % CarPartsReplacementMenu.UNINSTALLABLE_SLOTS.length;
                button.setMessage(selectedSlotLabel());
            })
            .bounds(leftPos + 124, topPos + 106, 92, 15)
            .build());
        uninstallButton = addRenderableWidget(Button.builder(
            Component.translatable("screen.openwheelracing.car_parts_replacement.uninstall"),
            button -> {
                if (minecraft != null && minecraft.gameMode != null) {
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                        CarPartsReplacementMenu.UNINSTALL_BUTTON_BASE + selectedUninstallIndex);
                }
            })
            .bounds(leftPos + 124, topPos + 124, 92, 15)
            .build());
        updateStartButton();
    }

    private Component selectedSlotLabel() {
        CarHardware.Slot slot = CarPartsReplacementMenu.UNINSTALLABLE_SLOTS[selectedUninstallIndex];
        return Component.translatable("screen.openwheelracing.car_parts_replacement.slot." + slot.getSerializedName());
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateStartButton();
    }

    private void updateStartButton() {
        startButton.active = menu.canStartReplacement() && !menu.isReplacing();
        if (uninstallButton != null) uninstallButton.active = menu.canUninstall();
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;

        // Unified dark-deepslate Minecraft motorsport chrome (coherent with TeamVaultScreen)
        drawBevelPanel(graphics, x, y, imageWidth, imageHeight, 0xFF2B303A, 0xFF4A5263, 0xFF11141A);
        graphics.fill(x + 2, y + 2, x + imageWidth - 2, y + 5, 0xFF5BBCE8);
        graphics.fill(x + 2, y + 5, x + imageWidth - 2, y + 20, 0xFF232730);
        graphics.fill(x + 2, y + 20, x + imageWidth - 2, y + 21, 0xFF12151B);

        graphics.drawString(font, title, x + 8, y + 8, 0xFFF3F8FC, true);
        Component badge = Component.translatable("screen.openwheelracing.car_parts_replacement.service");
        graphics.drawString(font, badge, x + imageWidth - font.width(badge) - 8, y + 8, 0xFF55FFFF, true);

        // Left top-down car schematic bay + Center service bay + Right diagnostics bay + Bottom inventory dock
        drawInsetBox(graphics, x + 6, y + 23, 104, 130);
        drawInsetBox(graphics, x + 114, y + 23, 114, 130);
        drawInsetBox(graphics, x + 232, y + 23, 102, 130);
        drawBevelPanel(graphics, x + 6, y + 156, 328, 82, 0xFF232730, 0xFF3C4352, 0xFF14171D);

        int sx = x + 10, sy = y + 24, sw = 96, sh = 128;
        graphics.blit(RenderPipelines.GUI_TEXTURED, SCHEMATIC_TEXTURE, sx, sy, 0.0f, 0.0f, sw, sh, 192, 256, 192, 256);

        drawSlot(graphics, x + 126, y + 48);
        drawSlot(graphics, x + 162, y + 48);
        drawSlot(graphics, x + 198, y + 48);
        graphics.fill(x + 126, y + 74, x + 214, y + 80, 0xFF090B0F);
        graphics.fill(x + 127, y + 75, x + 213, y + 79, 0xFF171B22);
        int progress = menu.getScaledProgress();
        if (progress > 0) graphics.fill(x + 127, y + 75, x + 127 + Math.min(86, progress * 86 / 32), y + 79, 0xFF55FFFF);

        for (int row = 0; row < 3; row++) for (int column = 0; column < 9; column++)
            drawSlot(graphics, x + 88 + column * 18, y + 160 + row * 18);
        for (int column = 0; column < 9; column++) drawSlot(graphics, x + 88 + column * 18, y + 218);

        graphics.drawString(font, Component.translatable("screen.openwheelracing.car_parts_replacement.car"), x + 124, y + 34, 0xFF8CCBE4, false);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.car_parts_replacement.new_part"), x + 158, y + 34, 0xFF8CCBE4, false);
        graphics.drawString(font, Component.translatable("screen.openwheelracing.car_parts_replacement.removed_part"), x + 194, y + 34, 0xFF8CCBE4, false);
        graphics.drawString(font, playerInventoryTitle, x + 12, y + 162, 0xFFCBD9E2, false);

        ItemStack car = menu.getContainer().getItem(CarPartsReplacementWorkstationBlockEntity.SLOT_CAR);
        ItemStack newPart = menu.getContainer().getItem(CarPartsReplacementWorkstationBlockEntity.SLOT_NEW_PART);

        // Highlight the exact car part being replaced on the top-down schematic
        renderTargetPartOverlay(graphics, sx, sy, sw, sh, newPart, x + 120, y + 120);

        if (!car.isEmpty()) {
            CarComponentDamage damage = PrototypeCarItem.getComponentDamage(car);
            renderDamageDotsOnSchematic(graphics, sx, sy, sw, sh, damage);
            ComponentDamageDisplay.draw(graphics, font, damage, x + 238, y + 29);
            CarHardware hw = car.get(OWRDataComponents.CAR_HARDWARE.get());
            int count = hw == null ? 0 : hw.parts().size();
            graphics.drawString(font, count > 0 ? Component.translatable("screen.openwheelracing.car_parts_replacement.registered", count) : Component.translatable("screen.openwheelracing.car_parts_replacement.stock_legacy"),
                x + 238, y + 138, count > 0 ? 0xFF55FFFF : 0xFF8B949E, false);
        } else {
            graphics.drawString(font, Component.translatable("screen.openwheelracing.car_parts_replacement.insert_car"), x + 238, y + 32, 0xFF8B949E, false);
            graphics.drawString(font, Component.translatable("screen.openwheelracing.car_parts_replacement.to_inspect"), x + 238, y + 44, 0xFF8B949E, false);
        }
    }

    private void renderTargetPartOverlay(GuiGraphics g, int sx, int sy, int sw, int sh, ItemStack part, int labelX, int labelY) {
        if (part.isEmpty()) {
            g.drawString(font, "Place part to", labelX, labelY, 0xFF8B949E, false);
            g.drawString(font, "highlight zone", labelX, labelY + 11, 0xFF8B949E, false);
            return;
        }
        float[] zone = null;
        if (part.is(OWRItems.FRONT_WING.get())) zone = new float[]{0.23f, 0.05f, 0.54f, 0.14f};
        else if (part.is(OWRItems.REAR_WING.get())) zone = new float[]{0.34f, 0.86f, 0.32f, 0.10f};
        else if (part.is(OWRItems.CHASSIS.get())) zone = new float[]{0.29f, 0.43f, 0.42f, 0.31f};
        else if (part.is(OWRItems.ENGINE.get())) zone = new float[]{0.43f, 0.61f, 0.14f, 0.15f};
        else if (part.is(OWRItems.GEARBOX.get())) zone = new float[]{0.41f, 0.76f, 0.18f, 0.09f};
        else if (part.is(OWRItems.STEERING_CONTROLS.get())) zone = new float[]{0.41f, 0.39f, 0.18f, 0.14f};
        else if (part.is(OWRItems.RACING_ELECTRONICS.get())) zone = new float[]{0.44f, 0.53f, 0.12f, 0.08f};
        else if (part.is(OWRItems.TIRES.get())) zone = new float[]{0.22f, 0.20f, 0.56f, 0.14f};
        if (zone != null) {
            int zx = sx + Math.round(zone[0] * sw);
            int zy = sy + Math.round(zone[1] * sh);
            int zw = Math.round(zone[2] * sw);
            int zh = Math.round(zone[3] * sh);
            g.fill(zx, zy, zx + zw, zy + zh, 0x4855FFFF);
            drawOutline(g, zx, zy, zw, zh, 0xFF55FFFF);
        }
        g.drawString(font, font.plainSubstrByWidth(part.getHoverName().getString(), 102), labelX, labelY + 6, 0xFF55FFFF, true);
    }

    private static void renderDamageDotsOnSchematic(GuiGraphics g, int sx, int sy, int sw, int sh, CarComponentDamage d) {
        drawStatusDot(g, sx + Math.round(0.50f * sw), sy + Math.round(0.12f * sh), d.frontEnd());
        drawStatusDot(g, sx + Math.round(0.50f * sw), sy + Math.round(0.91f * sh), d.rearEnd());
        drawStatusDot(g, sx + Math.round(0.35f * sw), sy + Math.round(0.58f * sh), d.chassis());
        drawStatusDot(g, sx + Math.round(0.50f * sw), sy + Math.round(0.68f * sh), d.engine());
    }

    private static void drawStatusDot(GuiGraphics g, int x, int y, float damage) {
        int color = damage < 0.20f ? 0xFF55FF55 : damage < 0.55f ? 0xFFFFAA00 : 0xFFFF5555;
        g.fill(x - 2, y - 2, x + 3, y + 3, 0xFF090B0F);
        g.fill(x - 1, y - 1, x + 2, y + 2, color);
    }

    private static void drawOutline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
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
        renderTooltip(graphics, mouseX, mouseY);
    }

    private void drawSlot(GuiGraphics graphics, int x, int y) {
        drawInsetBox(graphics, x - 1, y - 1, 18, 18);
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
}
