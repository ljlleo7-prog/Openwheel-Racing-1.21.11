package com.openwheelracing.content.vault;

import com.mojang.authlib.GameProfile;
import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.item.PrototypeCarItem;
import com.openwheelracing.content.vault.TeamVaultTransfers.Result;
import com.openwheelracing.registry.OWRDataComponents;
import com.openwheelracing.registry.OWRItems;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class TeamVaultGameTests {
    private static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
        DeferredRegister.create(Registries.TEST_FUNCTION, OpenwheelRacing.MODID);

    static {
        FUNCTIONS.register("team_vault_transfer", () -> TeamVaultGameTests::test);
    }

    private TeamVaultGameTests() {}

    public static void register(IEventBus bus) {
        FUNCTIONS.register(bus);
    }

    private static void test(GameTestHelper helper) {
        String fixturePlayer = System.getenv("OWR_VAULT_TEST_PLAYER");
        if (fixturePlayer == null) {
            helper.succeed();
            return;
        }

        var level = helper.getLevel();
        var server = level.getServer();
        var profile = new GameProfile(UUID.fromString(fixturePlayer), "VaultTester");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation()) {
            @Override
            public net.minecraft.world.level.GameType gameMode() {
                return net.minecraft.world.level.GameType.CREATIVE;
            }
        };
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setInvulnerable(true);

        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        var result = new AtomicReference<Result>();
        var inventory = player.getInventory();
        helper.startSequence()
            .thenExecute(() -> depositCar(player, first, 8, result))
            .thenWaitUntil(() -> expect(helper, result, Result.DEPOSITED))
            .thenExecute(() -> {
                helper.assertTrue(inventory.getSelectedItem().isEmpty(), "Deposit removed the original from inventory");
                depositCar(player, second, 23, result);
            })
            .thenWaitUntil(() -> expect(helper, result, Result.DEPOSITED))
            .thenExecute(() -> TeamVaultTransfers.checkout(player, "car", second, result::set))
            .thenWaitUntil(() -> expect(helper, result, Result.PENDING))
            .thenExecute(() -> {
                helper.assertTrue(TeamVaultTransfers.pending(player) && inventory.getItem(0).isEmpty(),
                    "A lost response leaves one recoverable checkout and no delivered item");
                TeamVaultTransfers.resume(player, result::set);
            })
            .thenWaitUntil(() -> expect(helper, result, Result.CHECKED_OUT))
            .thenExecute(() -> {
                assertCar(helper, inventory.getItem(0), second, 23);
                inventory.setSelectedSlot(0);
                TeamVaultTransfers.deposit(player, result::set);
            })
            .thenWaitUntil(() -> expect(helper, result, Result.DEPOSITED))
            .thenExecute(() -> TeamVaultTransfers.checkout(player, "car", first, result::set))
            .thenWaitUntil(() -> expect(helper, result, Result.CHECKED_OUT))
            .thenExecute(() -> {
                assertCar(helper, inventory.getItem(0), first, 8);
                inventory.setSelectedSlot(1);
                inventory.setSelectedItem(new ItemStack(OWRItems.ENGINE.get(), 2));
                TeamVaultTransfers.deposit(player, result::set);
            })
            .thenWaitUntil(() -> expect(helper, result, Result.DEPOSITED))
            .thenExecute(() -> {
                helper.assertTrue(inventory.getItem(1).getCount() == 1, "Deposit takes one part from a stack");
                TeamVaultTransfers.checkout(player, "engine", null, result::set);
            })
            .thenWaitUntil(() -> expect(helper, result, Result.CHECKED_OUT))
            .thenExecute(() -> {
                ItemStack part = inventory.getItem(2);
                helper.assertTrue(part.is(OWRItems.ENGINE.get()) && part.has(OWRDataComponents.PART_REGISTRY_ID.get())
                    && part.getMaxStackSize() == 1, "Checked-out engine retains its individual Part ID");
                helper.assertTrue(!TeamVaultTransfers.pending(player), "Completed transfers leave no pending operation");
                server.getPlayerList().remove(player);
            })
            .thenSucceed();
    }

    private static void depositCar(ServerPlayer player, UUID id, int wear, AtomicReference<Result> result) {
        ItemStack car = PrototypeCarItem.createWithDefaultSetup();
        PrototypeCarItem.assignRegistryId(car, id);
        car.set(OWRDataComponents.TYRE_WEAR.get(), wear);
        player.getInventory().setSelectedItem(car);
        TeamVaultTransfers.deposit(player, result::set);
    }

    private static void expect(GameTestHelper helper, AtomicReference<Result> result, Result expected) {
        helper.assertTrue(result.get() == expected, "Expected " + expected + ", got " + result.get());
        result.set(null);
    }

    private static void assertCar(GameTestHelper helper, ItemStack item, UUID id, int wear) {
        helper.assertTrue(id.equals(item.get(OWRDataComponents.CAR_REGISTRY_ID.get())), "Checkout returns the selected chassis");
        helper.assertTrue(PrototypeCarItem.getTyreWear(item) == wear, "Checkout preserves item components");
    }
}
