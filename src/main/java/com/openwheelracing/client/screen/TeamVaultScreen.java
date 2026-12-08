package com.openwheelracing.client.screen;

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
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public final class TeamVaultScreen extends AbstractContainerScreen<TeamVaultMenu> {
    private record StockRow(ItemStack icon, int available, int held) {}

    private final List<StockRow> demoStock = List.of(
        new StockRow(new ItemStack(OWRItems.PROTOTYPE_CAR_SPAWN.get()), 2, 0),
        new StockRow(new ItemStack(OWRItems.ENGINE.get()), 2, 1),
        new StockRow(new ItemStack(OWRItems.FRONT_WING.get()), 4, 1),
        new StockRow(new ItemStack(OWRItems.REAR_WING.get()), 1, 1),
        new StockRow(new ItemStack(OWRItems.TIRES.get()), 5, 0)
    );
    private static final int ROWS_PER_PAGE = 5;
    private final List<ItemStack> componentIcons = List.of(
        new ItemStack(OWRItems.PROTOTYPE_CAR_SPAWN.get()), new ItemStack(OWRItems.CHASSIS.get()),
        new ItemStack(OWRItems.ENGINE.get()), new ItemStack(OWRItems.GEARBOX.get()),
        new ItemStack(OWRItems.FRONT_WING.get()), new ItemStack(OWRItems.REAR_WING.get()),
        new ItemStack(OWRItems.AERO_KIT.get()), new ItemStack(OWRItems.TIRES.get()),
        new ItemStack(OWRItems.RACING_ELECTRONICS.get()), new ItemStack(OWRItems.STEERING_CONTROLS.get()),
        ItemStack.EMPTY
    );
    private boolean demoVisible;
    private boolean choosingCar;
    private int page;
    private Button demoButton;
    private Button refreshButton;
    private Button previousButton;
    private Button nextButton;
    private Button depositButton;
    private Button backButton;
    private final Button[] checkoutButtons = new Button[ROWS_PER_PAGE];

    public TeamVaultScreen(TeamVaultMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageHeight = 204;
    }

    @Override
    protected void init() {
        imageWidth = Math.min(304, width - 12);
        super.init();
        int footer = topPos + imageHeight - 28;
        demoButton = addRenderableWidget(Button.builder(demoButtonText(), button -> {
            demoVisible = !demoVisible;
            button.setMessage(demoButtonText());
        }).bounds(leftPos + 12, footer, 104, 20).build());
        refreshButton = addRenderableWidget(Button.builder(text("refresh"), button -> {
            sendButton(TeamVaultMenu.REFRESH);
        }).bounds(leftPos + 122, footer, 64, 20).build());
        previousButton = addRenderableWidget(Button.builder(Component.literal("<"), button -> page--)
            .bounds(leftPos + imageWidth - 56, footer, 20, 20).build());
        nextButton = addRenderableWidget(Button.builder(Component.literal(">"), button -> page++)
            .bounds(leftPos + imageWidth - 32, footer, 20, 20).build());
        depositButton = addRenderableWidget(Button.builder(text("deposit"), button -> sendButton(TeamVaultMenu.DEPOSIT))
            .bounds(leftPos + 12, footer, 104, 20).build());
        backButton = addRenderableWidget(Button.builder(text("back_to_stock"), button -> {
            choosingCar = false;
            page = 0;
            updateButtons();
        }).bounds(leftPos + 12, footer, 104, 20).build());
        for (int i = 0; i < checkoutButtons.length; i++) {
            final int row = i;
            checkoutButtons[i] = addRenderableWidget(Button.builder(text("checkout"),
                button -> activateRow(page * ROWS_PER_PAGE + row))
                .bounds(leftPos + imageWidth - 73, topPos + 47 + i * 19, 63, 18).build());
        }
        updateButtons();
    }

    private void activateRow(int index) {
        if (choosingCar) {
            if (index < menu.cars().size()) {
                OWRNetwork.sendToServer(new OWRNetwork.TeamVaultCheckoutCarMessage(menu.containerId, menu.cars().get(index).id()));
            }
        } else if (index == 0) {
            choosingCar = true;
            page = 0;
            updateButtons();
        } else {
            sendButton(TeamVaultMenu.CHECKOUT_BASE + index);
        }
    }

    private void sendButton(int id) {
        if (minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateButtons();
    }

    private void updateButtons() {
        boolean connected = menu.status() == State.CONNECTED;
        if (connected) demoVisible = false;
        demoButton.visible = !connected && menu.status() != State.LOADING;
        refreshButton.active = menu.status() != State.LOADING;
        previousButton.visible = connected;
        nextButton.visible = connected;
        previousButton.active = page > 0;
        int entries = choosingCar ? menu.cars().size() : componentIcons.size();
        page = Math.min(page, Math.max(0, (entries - 1) / ROWS_PER_PAGE));
        nextButton.active = (page + 1) * ROWS_PER_PAGE < entries;
        depositButton.visible = connected && !choosingCar;
        depositButton.active = depositButton.visible && !menu.recoveryPending() && minecraft.player != null
            && TeamVaultTransfers.supported(minecraft.player.getMainHandItem());
        backButton.visible = connected && choosingCar;
        for (int row = 0; row < checkoutButtons.length; row++) {
            int index = page * ROWS_PER_PAGE + row;
            Button button = checkoutButtons[row];
            button.setMessage(text(!choosingCar && index == 0 ? "choose_car" : "checkout"));
            button.visible = connected && index < entries && (choosingCar || index < entries - 1);
            button.active = button.visible && !menu.recoveryPending() && (choosingCar ||
                (index == 0 ? !menu.cars().isEmpty() : menu.available(index) > 0));
        }
    }

    private Component demoButtonText() {
        return text(demoVisible ? "close_demo" : "open_demo");
    }

    private static Component text(String key) {
        return Component.translatable("screen.openwheelracing.team_vault." + key);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // The vault paints its backdrop without a blur pass.
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xA010151D);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = leftPos;
        int top = topPos;
        int right = left + imageWidth;
        graphics.fill(left, top, right, top + imageHeight, 0xFF101820);
        graphics.fill(left, top, right, top + 2, 0xFF5BBCE8);
        graphics.drawString(font, title, left + 12, top + 9, 0xFFF3F8FC, false);
        State state = menu.status();
        boolean connected = state == State.CONNECTED;
        String status = switch (state) {
            case LOADING -> "loading";
            case CONNECTED -> "connected";
            case NO_ACCESS -> "no_access";
            case UNAVAILABLE -> "unavailable";
            case DISCONNECTED -> "disconnected";
        };
        graphics.drawString(font, text(demoVisible ? "demo_stock" : status),
            left + 12, top + 23, 0xFF8CCBE4, false);
        if (menu.feedback() != Result.NONE) {
            String key = "transfer_" + menu.feedback().name().toLowerCase(Locale.ROOT);
            graphics.drawWordWrap(font, text(key), left + 12, top + 148, imageWidth - 24, 0xFFCBD9E2);
        } else if (connected) {
            graphics.drawWordWrap(font, text("transfer_hint"), left + 12, top + 148, imageWidth - 24, 0xFFCBD9E2);
        }
        if (!demoVisible && !connected) {
            graphics.drawWordWrap(font, text(status + "_detail"), left + 12, top + 48, imageWidth - 24, 0xFFCBD9E2);
            return;
        }

        if (connected && choosingCar) {
            graphics.drawString(font, text("choose_car"), left + 12, top + 36, 0xFFCBD9E2, false);
            if (menu.cars().isEmpty()) {
                graphics.drawString(font, text("no_cars"), left + 12, top + 56, 0xFFCBD9E2, false);
            }
            int start = page * ROWS_PER_PAGE;
            for (int index = start; index < Math.min(start + ROWS_PER_PAGE, menu.cars().size()); index++) {
                int y = top + 47 + (index - start) * 19;
                graphics.fill(left + 10, y, right - 10, y + 18, 0xFF1D2A35);
                graphics.renderFakeItem(componentIcons.getFirst(), left + 14, y + 1);
                graphics.drawString(font, font.plainSubstrByWidth(menu.cars().get(index).code(), imageWidth - 116),
                    left + 35, y + 5, 0xFFF3F8FC, false);
            }
            return;
        }
        int availableColumn = right - 139;
        int heldColumn = right - 94;
        graphics.drawCenteredString(font, text("available"), availableColumn, top + 36, 0xFFCBD9E2);
        graphics.drawCenteredString(font, text("held"), heldColumn, top + 36, 0xFFCBD9E2);
        int start = connected ? page * ROWS_PER_PAGE : 0;
        int end = connected ? Math.min(start + ROWS_PER_PAGE, componentIcons.size()) : demoStock.size();
        for (int index = start; index < end; index++) {
            StockRow row = connected
                ? new StockRow(componentIcons.get(index), menu.available(index), menu.held(index))
                : demoStock.get(index);
            int y = top + 47 + (index - start) * 19;
            graphics.fill(left + 10, y, right - 10, y + 18, index % 2 == 0 ? 0xFF1D2A35 : 0xFF17232D);
            if (!row.icon().isEmpty()) graphics.renderFakeItem(row.icon(), left + 14, y + 1);
            String name = row.icon().isEmpty() ? text("unclassified").getString() : row.icon().getHoverName().getString();
            graphics.drawString(font, font.plainSubstrByWidth(name,
                Math.max(12, availableColumn - left - 60)), left + 35, y + 5, 0xFFF3F8FC, false);
            graphics.drawCenteredString(font, Integer.toString(row.available()), availableColumn, y + 5, 0xFFB9E8FF);
            graphics.drawCenteredString(font, Integer.toString(row.held()), heldColumn, y + 5,
                row.held() == 0 ? 0xFFCBD9E2 : 0xFFFFC779);
        }
    }
}
