package com.openwheelracing.client.screen;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.menu.TeamVaultMenu;
import com.openwheelracing.content.vault.TeamVaultClient.State;
import com.openwheelracing.content.vault.TeamVaultTransfers;
import com.openwheelracing.content.vault.TeamVaultTransfers.Result;
import com.openwheelracing.network.OWRNetwork;
import com.openwheelracing.registry.OWRItems;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public final class TeamVaultScreen extends AbstractContainerScreen<TeamVaultMenu> {
    private static final Identifier SCHEMATIC_TEXTURE =
        Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, "textures/gui/vault_car_schematic.png");

    /** Maps each of the 9 visual rack tiles to its TeamVaultClient.COMPONENTS index and schematic zone. */
    private record RackTile(
        int componentIndex,
        ItemStack icon,
        int demoAvailable,
        int demoHeld,
        float zoneX, float zoneY, float zoneW, float zoneH,
        float dotX, float dotY
    ) {}

    private static final int CARS_PER_PAGE = 6;

    // TeamVaultClient.COMPONENTS order:
    // 0=car, 1=chassis, 2=engine, 3=gearbox, 4=front_wing, 5=rear_wing, 6=aero_kit, 7=tires, 8=racing_electronics, 9=steering_controls
    private final List<RackTile> rackTiles = List.of(
        new RackTile(4, new ItemStack(OWRItems.FRONT_WING.get()), 4, 1, 0.23f, 0.05f, 0.54f, 0.14f, 0.50f, 0.12f),
        new RackTile(5, new ItemStack(OWRItems.REAR_WING.get()), 2, 1, 0.34f, 0.86f, 0.32f, 0.10f, 0.50f, 0.91f),
        new RackTile(1, new ItemStack(OWRItems.CHASSIS.get()), 2, 0, 0.29f, 0.43f, 0.42f, 0.31f, 0.35f, 0.58f),
        new RackTile(2, new ItemStack(OWRItems.ENGINE.get()), 2, 1, 0.43f, 0.61f, 0.14f, 0.15f, 0.50f, 0.68f),
        new RackTile(3, new ItemStack(OWRItems.GEARBOX.get()), 3, 0, 0.41f, 0.76f, 0.18f, 0.09f, 0.50f, 0.80f),
        new RackTile(7, new ItemStack(OWRItems.TIRES.get()), 5, 0, 0.22f, 0.20f, 0.15f, 0.14f, 0.29f, 0.27f),
        new RackTile(9, new ItemStack(OWRItems.STEERING_CONTROLS.get()), 0, 1, 0.41f, 0.39f, 0.18f, 0.14f, 0.50f, 0.46f),
        new RackTile(8, new ItemStack(OWRItems.RACING_ELECTRONICS.get()), 2, 0, 0.44f, 0.53f, 0.12f, 0.08f, 0.50f, 0.57f),
        new RackTile(6, new ItemStack(OWRItems.AERO_KIT.get()), 1, 0, -1f, -1f, 0f, 0f, -1f, -1f)
    );
    private final ItemStack carIcon = new ItemStack(OWRItems.PROTOTYPE_CAR_SPAWN.get());

    private boolean demoVisible = true;
    private boolean choosingCar;
    private int carPage;
    private int selectedHotbarSlot = -1;
    private int hoveredComponentIndex = -1;
    private Component localHint;

    private Button partsTabButton;
    private Button carsTabButton;
    private Button demoButton;
    private Button refreshButton;
    private Button depositButton;
    private Button prevCarButton;
    private Button nextCarButton;

    public TeamVaultScreen(TeamVaultMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 396;
        imageHeight = 242;
    }

    @Override
    protected void init() {
        imageWidth = Math.min(396, width - 12);
        imageHeight = Math.min(242, height - 12);
        super.init();

        if (minecraft != null && minecraft.player != null) {
            int mainSlot = minecraft.player.getInventory().getSelectedSlot();
            if (TeamVaultTransfers.supported(minecraft.player.getInventory().getItem(mainSlot))) {
                selectedHotbarSlot = mainSlot;
            } else {
                selectedHotbarSlot = findFirstDepositableHotbarSlot();
            }
        }

        int topBarY = topPos + 7;
        partsTabButton = addRenderableWidget(Button.builder(text("parts_rack"), button -> {
            choosingCar = false;
            updateButtons();
        }).bounds(leftPos + 114, topBarY, 68, 16).build());

        carsTabButton = addRenderableWidget(Button.builder(carsTabLabel(), button -> {
            choosingCar = true;
            carPage = 0;
            updateButtons();
        }).bounds(leftPos + 185, topBarY, 68, 16).build());

        int dockY = topPos + imageHeight - 28;
        depositButton = addRenderableWidget(Button.builder(text("deposit_selected"), button -> {
            if (selectedHotbarSlot >= 0 && selectedHotbarSlot < 9) {
                sendButton(TeamVaultMenu.DEPOSIT_SLOT_BASE + selectedHotbarSlot);
            }
        }).bounds(leftPos + 206, dockY, 108, 18).build());

        demoButton = addRenderableWidget(Button.builder(demoButtonText(), button -> {
            demoVisible = !demoVisible;
            button.setMessage(demoButtonText());
            updateButtons();
        }).bounds(leftPos + 206, dockY, 108, 18).build());

        refreshButton = addRenderableWidget(Button.builder(text("refresh"), button -> sendButton(TeamVaultMenu.REFRESH))
            .bounds(leftPos + imageWidth - 74, dockY, 64, 18).build());

        prevCarButton = addRenderableWidget(Button.builder(Component.literal("<"), button -> {
            carPage = Math.max(0, carPage - 1);
            updateButtons();
        }).bounds(leftPos + imageWidth - 52, topPos + 162, 18, 16).build());

        nextCarButton = addRenderableWidget(Button.builder(Component.literal(">"), button -> {
            carPage++;
            updateButtons();
        }).bounds(leftPos + imageWidth - 30, topPos + 162, 18, 16).build());

        updateButtons();
    }

    private int findFirstDepositableHotbarSlot() {
        if (minecraft == null || minecraft.player == null) return -1;
        var inv = minecraft.player.getInventory();
        for (int i = 0; i < 9; i++) {
            if (TeamVaultTransfers.supported(inv.getItem(i))) return i;
        }
        return -1;
    }

    private Component carsTabLabel() {
        int count = menu.status() == State.CONNECTED ? menu.cars().size() : 2;
        return Component.translatable("screen.openwheelracing.team_vault.cars_tab", count);
    }

    private void sendButton(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (minecraft != null && minecraft.player != null) {
            if (selectedHotbarSlot < 0 || selectedHotbarSlot >= 9
                || !TeamVaultTransfers.supported(minecraft.player.getInventory().getItem(selectedHotbarSlot))) {
                selectedHotbarSlot = findFirstDepositableHotbarSlot();
            }
        }
        updateButtons();
    }

    private void updateButtons() {
        boolean connected = menu.status() == State.CONNECTED;
        if (connected) demoVisible = false;
        boolean showGarage = connected || (demoVisible && menu.status() == State.DISCONNECTED);

        partsTabButton.visible = showGarage;
        carsTabButton.visible = showGarage;
        partsTabButton.active = choosingCar;
        carsTabButton.active = !choosingCar;
        carsTabButton.setMessage(carsTabLabel());

        demoButton.visible = menu.status() == State.DISCONNECTED;
        demoButton.setMessage(demoButtonText());
        refreshButton.active = menu.status() != State.LOADING;

        depositButton.visible = connected;
        depositButton.active = connected && !menu.recoveryPending()
            && selectedHotbarSlot >= 0 && selectedHotbarSlot < 9
            && minecraft != null && minecraft.player != null
            && TeamVaultTransfers.supported(minecraft.player.getInventory().getItem(selectedHotbarSlot));

        int totalCars = connected ? menu.cars().size() : 2;
        int maxPage = Math.max(0, (totalCars - 1) / CARS_PER_PAGE);
        carPage = Math.min(carPage, maxPage);
        boolean showCarPaging = showGarage && choosingCar && totalCars > CARS_PER_PAGE;
        prevCarButton.visible = showCarPaging;
        nextCarButton.visible = showCarPaging;
        prevCarButton.active = carPage > 0;
        nextCarButton.active = carPage < maxPage;
    }

    private Component demoButtonText() {
        return text(demoVisible ? "close_demo" : "open_demo");
    }

    private static Component text(String key) {
        return Component.translatable("screen.openwheelracing.team_vault." + key);
    }

    private int schematicX() { return leftPos + 14; }
    private int schematicY() { return topPos + 42; }
    private int schematicW() { return 96; }
    private int schematicH() { return 128; }

    private int rackLeft() { return leftPos + 122; }
    private int rackTop() { return topPos + 34; }
    private int tileW() { return Math.max(70, (imageWidth - 134 - 10) / 3); }
    private int tileH() { return 46; }

    private int hotbarLeft() { return leftPos + 12; }
    private int hotbarTop() { return topPos + imageHeight - 30; }

    private int availableFor(RackTile tile) {
        return menu.status() == State.CONNECTED ? menu.available(tile.componentIndex()) : tile.demoAvailable();
    }

    private int heldFor(RackTile tile) {
        return menu.status() == State.CONNECTED ? menu.held(tile.componentIndex()) : tile.demoHeld();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        // Dispatch to standard widgets (tabs, Deposit, Refresh, paging) first.
        // Do NOT call AbstractContainerScreen.super.mouseClicked() before custom hit-testing,
        // because AbstractContainerScreen.mouseClicked() unconditionally returns true!
        for (var child : children()) {
            if (child.mouseClicked(event, doubleClick)) {
                setFocused(child);
                if (event.button() == 0) setDragging(true);
                localHint = null;
                return true;
            }
        }
        if (event.button() != 0) return super.mouseClicked(event, doubleClick);
        double mx = event.x();
        double my = event.y();

        // 1. Hotbar slot selection (0..8)
        int hbX = hotbarLeft();
        int hbY = hotbarTop();
        if (minecraft != null && minecraft.player != null) {
            for (int slot = 0; slot < 9; slot++) {
                int sx = hbX + slot * 21;
                if (inRect(mx, my, sx, hbY, 20, 20)) {
                    if (TeamVaultTransfers.supported(minecraft.player.getInventory().getItem(slot))) {
                        selectedHotbarSlot = slot;
                        localHint = null;
                        updateButtons();
                        return true;
                    }
                    localHint = text("transfer_unsupported");
                    return true;
                }
            }
        }

        boolean connected = menu.status() == State.CONNECTED;
        if (!connected) {
            localHint = text(menu.status() == State.DISCONNECTED ? "disconnected_detail" : "unavailable_detail");
            return true;
        }
        if (menu.recoveryPending()) {
            localHint = text("transfer_pending");
            return true;
        }

        // 2. Click on Car Schematic zone -> checkout that component if available
        if (!choosingCar) {
            int sx = schematicX(), sy = schematicY(), sw = schematicW(), sh = schematicH();
            for (RackTile tile : rackTiles) {
                if (tile.zoneW() <= 0) continue;
                int zx = sx + Math.round(tile.zoneX() * sw);
                int zy = sy + Math.round(tile.zoneY() * sh);
                int zw = Math.round(tile.zoneW() * sw);
                int zh = Math.round(tile.zoneH() * sh);
                if (inRect(mx, my, zx, zy, zw, zh) && availableFor(tile) > 0) {
                    localHint = null;
                    sendButton(TeamVaultMenu.CHECKOUT_BASE + tile.componentIndex());
                    return true;
                }
            }
        }

        // 3. Click on 3x3 Parts Rack card -> checkout
        if (!choosingCar) {
            int rl = rackLeft(), rt = rackTop(), tw = tileW(), th = tileH();
            for (int i = 0; i < rackTiles.size(); i++) {
                int col = i % 3;
                int row = i / 3;
                int tx = rl + col * (tw + 5);
                int ty = rt + row * (th + 4);
                RackTile tile = rackTiles.get(i);
                if (inRect(mx, my, tx, ty, tw, th) && availableFor(tile) > 0) {
                    localHint = null;
                    sendButton(TeamVaultMenu.CHECKOUT_BASE + tile.componentIndex());
                    return true;
                }
            }
        } else {
            // 4. Click on Complete Car card -> checkout specific car UUID
            int rl = rackLeft(), rt = rackTop();
            int cw = (imageWidth - 134 - 6) / 2;
            int ch = 40;
            int start = carPage * CARS_PER_PAGE;
            int end = Math.min(start + CARS_PER_PAGE, menu.cars().size());
            for (int i = start; i < end; i++) {
                int rel = i - start;
                int cx = rl + (rel % 2) * (cw + 6);
                int cy = rt + (rel / 2) * (ch + 5);
                if (inRect(mx, my, cx, cy, cw, ch)) {
                    var car = menu.cars().get(i);
                    if (car.allowed()) {
                        localHint = null;
                        OWRNetwork.sendToServer(new OWRNetwork.TeamVaultCheckoutCarMessage(menu.containerId, car.id()));
                    } else if (car.driver() == null || car.driver().isBlank()) {
                        localHint = text("car_unassigned");
                    } else {
                        localHint = Component.translatable("screen.openwheelracing.team_vault.car_assigned_other", car.driver());
                    }
                    return true;
                }
            }
        }

        return super.mouseClicked(event, doubleClick);
    }

    private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Paint manual dim backdrop without a blur pass, then invoke renderBg().
        graphics.fill(0, 0, width, height, 0xA40D121A);
        renderBg(graphics, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderHoveredTooltips(graphics, mouseX, mouseY);
    }

    private void renderHoveredTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (minecraft == null || minecraft.player == null) return;
        int hbX = hotbarLeft(), hbY = hotbarTop();
        for (int slot = 0; slot < 9; slot++) {
            int sx = hbX + slot * 21;
            if (inRect(mouseX, mouseY, sx, hbY, 20, 20)) {
                ItemStack stack = minecraft.player.getInventory().getItem(slot);
                if (!stack.isEmpty()) {
                    graphics.setTooltipForNextFrame(font, stack, mouseX, mouseY);
                }
                return;
            }
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = leftPos, top = topPos, right = left + imageWidth, bottom = top + imageHeight;

        // Outer Minecraft dark deepslate beveled frame
        drawBevelPanel(graphics, left, top, imageWidth, imageHeight, 0xFF2B303A, 0xFF4A5263, 0xFF11141A);
        // Top cyan motorsport accent strip
        graphics.fill(left + 2, top + 2, right - 2, top + 5, 0xFF5BBCE8);
        // Header bar background
        graphics.fill(left + 2, top + 5, right - 2, top + 27, 0xFF232730);
        graphics.fill(left + 2, top + 27, right - 2, top + 28, 0xFF12151B);

        graphics.drawString(font, title, left + 10, top + 11, 0xFFF3F8FC, true);

        State state = menu.status();
        boolean connected = state == State.CONNECTED;
        boolean showDemo = demoVisible && state == State.DISCONNECTED;
        String statusKey = switch (state) {
            case LOADING -> "loading";
            case CONNECTED -> "connected";
            case NO_ACCESS -> "no_access";
            case UNAVAILABLE -> "unavailable";
            case DISCONNECTED -> "disconnected";
        };
        int statusColor = connected ? 0xFF55FF55 : state == State.LOADING ? 0xFFFFC779 : 0xFF8CCBE4;
        Component statusText = text(showDemo ? "demo_stock" : statusKey);
        int statusW = font.width(statusText);
        graphics.drawString(font, statusText, right - statusW - 10, top + 11, statusColor, true);

        // Footer dock panel (Hotbar Deposit Bay + Refresh)
        int dockTop = bottom - 50;
        graphics.fill(left + 2, dockTop, right - 2, dockTop + 1, 0xFF12151B);
        graphics.fill(left + 2, dockTop + 1, right - 2, bottom - 2, 0xFF20242C);

        // Transfer feedback / hint line above hotbar
        Component hintText;
        if (localHint != null) {
            hintText = localHint;
        } else if (menu.feedback() != Result.NONE) {
            hintText = text("transfer_" + menu.feedback().name().toLowerCase(Locale.ROOT));
        } else if (connected) {
            hintText = text(choosingCar ? (menu.cars().isEmpty() ? "cars_empty_hint" : "cars_checkout_hint") : "hotbar_hint");
        } else {
            hintText = text(statusKey + "_detail");
        }
        graphics.drawString(font, font.plainSubstrByWidth(hintText.getString(), imageWidth - 20),
            left + 10, dockTop + 5, 0xFF8CCBE4, false);

        renderHotbarDepositBay(graphics, mouseX, mouseY);

        if (!showDemo && !connected) {
            drawInsetBox(graphics, left + 12, top + 36, imageWidth - 24, dockTop - top - 44);
            graphics.drawWordWrap(font, text(statusKey + "_detail"), left + 22, top + 50, imageWidth - 44, 0xFFCBD9E2);
            return;
        }

        updateHoverState(mouseX, mouseY);
        renderSchematicPanel(graphics);
        if (choosingCar) {
            renderCarsBay(graphics, mouseX, mouseY, connected);
        } else {
            renderPartsRack(graphics, mouseX, mouseY, connected);
        }
    }

    private void updateHoverState(int mouseX, int mouseY) {
        hoveredComponentIndex = -1;
        if (choosingCar) return;
        int sx = schematicX(), sy = schematicY(), sw = schematicW(), sh = schematicH();
        for (RackTile tile : rackTiles) {
            if (tile.zoneW() <= 0) continue;
            int zx = sx + Math.round(tile.zoneX() * sw);
            int zy = sy + Math.round(tile.zoneY() * sh);
            int zw = Math.round(tile.zoneW() * sw);
            int zh = Math.round(tile.zoneH() * sh);
            if (inRect(mouseX, mouseY, zx, zy, zw, zh)) {
                hoveredComponentIndex = tile.componentIndex();
                return;
            }
        }
        int rl = rackLeft(), rt = rackTop(), tw = tileW(), th = tileH();
        for (int i = 0; i < rackTiles.size(); i++) {
            int tx = rl + (i % 3) * (tw + 5);
            int ty = rt + (i / 3) * (th + 4);
            if (inRect(mouseX, mouseY, tx, ty, tw, th)) {
                hoveredComponentIndex = rackTiles.get(i).componentIndex();
                return;
            }
        }
    }

    private void renderSchematicPanel(GuiGraphics graphics) {
        int px = leftPos + 10, py = topPos + 34, pw = 104, ph = 148;
        drawInsetBox(graphics, px, py, pw, ph);
        int sx = schematicX(), sy = schematicY(), sw = schematicW(), sh = schematicH();
        graphics.blit(RenderPipelines.GUI_TEXTURED, SCHEMATIC_TEXTURE, sx, sy, 0.0f, 0.0f, sw, sh, 192, 256, 192, 256);

        // Draw highlighted zone + live availability status dots
        for (RackTile tile : rackTiles) {
            if (tile.zoneW() > 0 && tile.componentIndex() == hoveredComponentIndex) {
                int zx = sx + Math.round(tile.zoneX() * sw);
                int zy = sy + Math.round(tile.zoneY() * sh);
                int zw = Math.round(tile.zoneW() * sw);
                int zh = Math.round(tile.zoneH() * sh);
                graphics.fill(zx, zy, zx + zw, zy + zh, 0x3A5BBCE8);
                drawOutline(graphics, zx, zy, zw, zh, 0xFF5BBCE8);
            }
            if (tile.dotX() >= 0) {
                int dx = sx + Math.round(tile.dotX() * sw);
                int dy = sy + Math.round(tile.dotY() * sh);
                int avail = availableFor(tile);
                int held = heldFor(tile);
                int dotColor = avail > 0 ? 0xFF55FFFF : held > 0 ? 0xFFFFAA00 : 0xFFFF5555;
                graphics.fill(dx - 2, dy - 2, dx + 3, dy + 3, 0xFF090B0F);
                graphics.fill(dx - 1, dy - 1, dx + 2, dy + 2, dotColor);
            }
        }
    }

    private void renderPartsRack(GuiGraphics graphics, int mouseX, int mouseY, boolean connected) {
        int rl = rackLeft(), rt = rackTop(), tw = tileW(), th = tileH();
        for (int i = 0; i < rackTiles.size(); i++) {
            RackTile tile = rackTiles.get(i);
            int tx = rl + (i % 3) * (tw + 5);
            int ty = rt + (i / 3) * (th + 4);
            int avail = availableFor(tile);
            int held = heldFor(tile);
            boolean hovered = tile.componentIndex() == hoveredComponentIndex;

            int bg = hovered ? 0xFF283444 : 0xFF232832;
            int hi = hovered ? 0xFF5BBCE8 : 0xFF3C4352;
            int lo = hovered ? 0xFF15212D : 0xFF15181F;
            drawBevelPanel(graphics, tx, ty, tw, th, bg, hi, lo);

            // Recessed 20x20 item slot
            drawInsetBox(graphics, tx + 4, ty + 4, 20, 20);
            graphics.renderFakeItem(tile.icon(), tx + 6, ty + 6);

            // Available & Held counters
            String availText = avail + " " + text("ready_short").getString();
            int availColor = avail > 0 ? 0xFF55FFFF : 0xFFFF5555;
            graphics.drawString(font, availText, tx + tw - font.width(availText) - 5, ty + 5, availColor, true);
            if (held > 0) {
                String heldText = "H:" + held;
                graphics.drawString(font, heldText, tx + tw - font.width(heldText) - 5, ty + 15, 0xFFFFC779, false);
            }

            // Component name
            String name = tile.icon().getHoverName().getString();
            graphics.drawString(font, font.plainSubstrByWidth(name, tw - 10), tx + 5, ty + 26, 0xFFF3F8FC, false);

            // 6-pip pixel stock bar
            int pipBarX = tx + 5, pipBarY = ty + 37, pipW = Math.max(4, (tw - 10 - 10) / 6);
            graphics.fill(pipBarX - 1, pipBarY - 1, pipBarX + 6 * (pipW + 2) - 1, pipBarY + 5, 0xFF090B0F);
            int readyPips = Math.min(6, avail);
            int heldPips = Math.min(6 - readyPips, held);
            for (int p = 0; p < 6; p++) {
                int px = pipBarX + p * (pipW + 2);
                int color = p < readyPips ? 0xFF55FFFF : p < readyPips + heldPips ? 0xFFFFAA00 : 0xFF262C36;
                graphics.fill(px, pipBarY, px + pipW, pipBarY + 4, color);
            }

            // Subtle click-to-checkout cue on hover when connected & available
            if (hovered && connected && avail > 0 && inRect(mouseX, mouseY, tx, ty, tw, th)) {
                drawOutline(graphics, tx, ty, tw, th, 0xFFFFFFA0);
            }
        }
    }

    private void renderCarsBay(GuiGraphics graphics, int mouseX, int mouseY, boolean connected) {
        int rl = rackLeft(), rt = rackTop();
        int cw = (imageWidth - 134 - 6) / 2;
        int ch = 40;
        if (connected && menu.cars().isEmpty()) {
            drawInsetBox(graphics, rl, rt, imageWidth - 134, 72);
            graphics.drawCenteredString(font, text("no_cars"), rl + (imageWidth - 134) / 2, rt + 18, 0xFFF3F8FC);
            graphics.drawCenteredString(font, font.plainSubstrByWidth(text("cars_empty_hint").getString(), imageWidth - 146),
                rl + (imageWidth - 134) / 2, rt + 38, 0xFF8CCBE4);
            return;
        }
        int total = connected ? menu.cars().size() : 2;
        int start = carPage * CARS_PER_PAGE;
        int end = Math.min(start + CARS_PER_PAGE, total);
        for (int i = start; i < end; i++) {
            int rel = i - start;
            int cx = rl + (rel % 2) * (cw + 6);
            int cy = rt + (rel / 2) * (ch + 5);
            boolean hovered = inRect(mouseX, mouseY, cx, cy, cw, ch);
            var car = connected ? menu.cars().get(i) : null;
            boolean canCheckout = connected && car != null && car.allowed();
            drawBevelPanel(graphics, cx, cy, cw, ch, hovered && canCheckout ? 0xFF283444 : 0xFF232832,
                hovered && canCheckout ? 0xFF5BBCE8 : 0xFF3C4352, 0xFF15181F);
            drawInsetBox(graphics, cx + 5, cy + 10, 20, 20);
            graphics.renderFakeItem(carIcon, cx + 7, cy + 12);
            String code = connected ? car.code() : ("T01-CH-V00-00" + (i + 1));
            String driverLabel = !connected ? text("demo_readonly").getString()
                : (car.driver() == null || car.driver().isBlank()) ? text("car_unassigned").getString()
                : car.allowed() ? (car.driver() + " · " + text("checkout").getString())
                : Component.translatable("screen.openwheelracing.team_vault.car_assigned_other", car.driver()).getString();
            int labelColor = !connected ? 0xFFFFAA00 : canCheckout ? 0xFF55FFFF : 0xFFFFAA00;
            graphics.drawString(font, font.plainSubstrByWidth(code, cw - 34), cx + 30, cy + 8, canCheckout || !connected ? 0xFFF3F8FC : 0xFF94A3B8, true);
            graphics.drawString(font, font.plainSubstrByWidth(driverLabel, cw - 34), cx + 30, cy + 22, labelColor, false);
            if (hovered && canCheckout) {
                drawOutline(graphics, cx, cy, cw, ch, 0xFFFFFFA0);
            }
        }
    }

    private void renderHotbarDepositBay(GuiGraphics graphics, int mouseX, int mouseY) {
        int hbX = hotbarLeft(), hbY = hotbarTop();
        var inv = minecraft != null && minecraft.player != null ? minecraft.player.getInventory() : null;
        for (int slot = 0; slot < 9; slot++) {
            int sx = hbX + slot * 21;
            ItemStack stack = inv != null ? inv.getItem(slot) : ItemStack.EMPTY;
            boolean eligible = !stack.isEmpty() && TeamVaultTransfers.supported(stack);
            boolean selected = slot == selectedHotbarSlot && eligible;
            drawInsetBox(graphics, sx, hbY, 20, 20);
            if (!stack.isEmpty()) {
                graphics.renderFakeItem(stack, sx + 2, hbY + 2);
                graphics.renderItemDecorations(font, stack, sx + 2, hbY + 2);
                if (!eligible) {
                    graphics.fill(sx + 1, hbY + 1, sx + 19, hbY + 19, 0x8810141A);
                } else {
                    // Cyan depositable corner pip
                    graphics.fill(sx + 15, hbY + 15, sx + 18, hbY + 18, 0xFF55FFFF);
                }
            }
            if (selected) {
                drawOutline(graphics, sx, hbY, 20, 20, 0xFFFFFFA0);
            } else if (eligible && inRect(mouseX, mouseY, sx, hbY, 20, 20)) {
                drawOutline(graphics, sx, hbY, 20, 20, 0xFF5BBCE8);
            }
        }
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
}
