package com.openwheelracing.content.menu;

import com.openwheelracing.content.vault.TeamVaultClient;
import com.openwheelracing.content.vault.TeamVaultClient.CarChoice;
import com.openwheelracing.content.vault.TeamVaultClient.State;
import com.openwheelracing.content.vault.TeamVaultTransfers;
import com.openwheelracing.content.vault.TeamVaultTransfers.Result;
import com.openwheelracing.network.OWRNetwork;
import com.openwheelracing.registry.OWRBlocks;
import com.openwheelracing.registry.OWRMenus;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;

public final class TeamVaultMenu extends AbstractContainerMenu {
    public static final int REFRESH = 0;
    public static final int DEPOSIT = 1;
    public static final int CHECKOUT_BASE = 2;
    public static final int DEPOSIT_SLOT_BASE = 32;
    private final ContainerLevelAccess access;
    private final DataSlot status = DataSlot.standalone();
    private final DataSlot feedback = DataSlot.standalone();
    private final DataSlot recovery = DataSlot.standalone();
    private List<CarChoice> cars = List.of();
    private long nextRefreshNanos;
    private final int[] counts = new int[TeamVaultClient.COMPONENTS.size() * 2];

    public TeamVaultMenu(int id, ContainerLevelAccess access) {
        super(OWRMenus.TEAM_VAULT.get(), id);
        this.access = access;
        addDataSlot(status);
        addDataSlot(feedback);
        addDataSlot(recovery);
        for (int index = 0; index < counts.length; index++) {
            addDataSlot(DataSlot.shared(counts, index));
        }
    }

    public State status() {
        return State.values()[status.get()];
    }

    public Result feedback() {
        return Result.values()[feedback.get()];
    }

    public boolean recoveryPending() {
        return recovery.get() != 0;
    }

    public List<CarChoice> cars() {
        return cars;
    }

    public void setCars(List<CarChoice> cars) {
        this.cars = List.copyOf(cars);
    }

    public void checkoutCar(ServerPlayer player, UUID id) {
        if (!stillValid(player)) return;
        if (recoveryPending()) {
            feedback.set(Result.PENDING.ordinal());
            broadcastChanges();
            return;
        }
        CarChoice match = cars.stream().filter(car -> car.id().equals(id)).findFirst().orElse(null);
        if (status() != State.CONNECTED || match == null || !match.allowed()) {
            feedback.set(Result.REJECTED.ordinal());
            broadcastChanges();
            return;
        }
        if (player.getInventory().getFreeSlot() < 0) {
            feedback.set(Result.INVENTORY_FULL.ordinal());
            broadcastChanges();
            return;
        }
        status.set(State.LOADING.ordinal());
        broadcastChanges();
        TeamVaultTransfers.checkout(player, "car", id, result -> finishOperation(player, result));
    }

    public int available(int index) {
        return counts[2 * index];
    }

    public int held(int index) {
        return counts[2 * index + 1];
    }

    public void refresh(ServerPlayer player) {
        long now = System.nanoTime();
        if (status() == State.LOADING || nextRefreshNanos != 0 && now - nextRefreshNanos < 0) return;
        nextRefreshNanos = now + 1_000_000_000L;

        status.set(State.LOADING.ordinal());
        TeamVaultTransfers.resume(player, result -> finishOperation(player, result));
    }

    private void finishOperation(ServerPlayer player, Result result) {
        if (player.containerMenu != this || !stillValid(player)) return;
        feedback.set(result.ordinal());
        recovery.set(TeamVaultTransfers.pending(player) ? 1 : 0);
        var server = player.level().getServer();
        TeamVaultClient.fetch(player.getUUID()).thenAccept(snapshot -> server.execute(() -> {
            if (player.containerMenu != this || !stillValid(player)) return;
            System.arraycopy(snapshot.counts(), 0, counts, 0, counts.length);
            setCars(snapshot.cars());
            PacketDistributor.sendToPlayer(player, new OWRNetwork.TeamVaultCarsMessage(containerId, cars));
            status.set(snapshot.state().ordinal());
            broadcastChanges();
        }));
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!(player instanceof ServerPlayer serverPlayer) || !stillValid(player)) return false;
        if (id == REFRESH) {
            refresh(serverPlayer);
            return true;
        }
        if (status() != State.CONNECTED || recoveryPending()) return false;
        int component = id - CHECKOUT_BASE;
        boolean checkout = component > 0 && component < TeamVaultClient.COMPONENTS.size() - 1
            && available(component) > 0;
        int depositSlot = id - DEPOSIT_SLOT_BASE;
        boolean depositBySlot = depositSlot >= 0 && depositSlot < 9;
        if (id != DEPOSIT && !depositBySlot && !checkout) return false;
        status.set(State.LOADING.ordinal());
        broadcastChanges();
        if (id == DEPOSIT) {
            TeamVaultTransfers.deposit(serverPlayer, result -> finishOperation(serverPlayer, result));
        } else if (depositBySlot) {
            TeamVaultTransfers.deposit(serverPlayer, depositSlot, result -> finishOperation(serverPlayer, result));
        } else {
            TeamVaultTransfers.checkout(serverPlayer, TeamVaultClient.COMPONENTS.get(component), null,
                result -> finishOperation(serverPlayer, result));
        }
        return true;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, OWRBlocks.TEAM_VAULT.get());
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }
}
