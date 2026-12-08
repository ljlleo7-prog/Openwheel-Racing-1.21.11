package com.openwheelracing.content.vault;

import com.mojang.authlib.GameProfile;
import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.block.entity.CarAssemblyWorkstationBlockEntity;
import com.openwheelracing.content.block.entity.CarPartsReplacementWorkstationBlockEntity;
import com.openwheelracing.content.car.CarHardware;
import com.openwheelracing.content.car.CarHardware.Slot;
import com.openwheelracing.content.item.PrototypeCarItem;
import com.openwheelracing.registry.OWRBlocks;
import com.openwheelracing.content.vault.TeamVaultTransfers.Result;
import com.openwheelracing.registry.OWRDataComponents;
import com.openwheelracing.registry.OWRItems;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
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
        testAssemblyIdentity(helper);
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
                ItemStack engines = new ItemStack(OWRItems.ENGINE.get(), 2);
                engines.set(OWRDataComponents.PART_MODEL.get(), "Engine R12");
                inventory.setSelectedItem(engines);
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
                    && part.getMaxStackSize() == 1 && "Engine R12".equals(part.get(OWRDataComponents.PART_MODEL.get())),
                    "Checked-out engine retains its individual Part ID and model");
                helper.assertTrue(!TeamVaultTransfers.pending(player), "Completed transfers leave no pending operation");
                server.getPlayerList().remove(player);
            })
            .thenSucceed();
    }

    private static void testAssemblyIdentity(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos assemblyPos = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos replacementPos = helper.absolutePos(new BlockPos(2, 1, 1));
        level.setBlockAndUpdate(assemblyPos, OWRBlocks.CAR_CONSTRUCTION_STATION.get().defaultBlockState());
        level.setBlockAndUpdate(replacementPos, OWRBlocks.CAR_PARTS_REPLACEMENT_STATION.get().defaultBlockState());

        var assembly = (CarAssemblyWorkstationBlockEntity) level.getBlockEntity(assemblyPos);
        var replacement = (CarPartsReplacementWorkstationBlockEntity) level.getBlockEntity(replacementPos);
        ItemStack chassis = new ItemStack(OWRItems.CHASSIS.get());
        UUID chassisId = UUID.randomUUID();
        PrototypeCarItem.assignRegistryId(chassis, chassisId);
        ItemStack electronics = new ItemStack(OWRItems.RACING_ELECTRONICS.get());
        electronics.set(OWRDataComponents.PART_RATING.get(), 0);
        ItemStack engine = new ItemStack(OWRItems.ENGINE.get());
        engine.set(OWRDataComponents.PART_RATING.get(), 124);
        engine.set(OWRDataComponents.PART_MODEL.get(), "Engine R12");
        ItemStack gearbox = new ItemStack(OWRItems.GEARBOX.get());
        gearbox.set(OWRDataComponents.PART_RATING.get(), 93);
        ItemStack steering = new ItemStack(OWRItems.STEERING_CONTROLS.get());
        steering.set(OWRDataComponents.PART_RATING.get(), 80);
        chassis.set(OWRDataComponents.PART_RATING.get(), 112);
        assembly.setItem(CarAssemblyWorkstationBlockEntity.SLOT_CHASSIS, chassis);
        assembly.setItem(CarAssemblyWorkstationBlockEntity.SLOT_ENGINE, engine);
        assembly.setItem(CarAssemblyWorkstationBlockEntity.SLOT_TIRES, new ItemStack(OWRItems.TIRES.get()));
        assembly.setItem(CarAssemblyWorkstationBlockEntity.SLOT_ELECTRONICS, electronics);
        assembly.setItem(CarAssemblyWorkstationBlockEntity.SLOT_GEARBOX, gearbox);
        assembly.setItem(CarAssemblyWorkstationBlockEntity.SLOT_STEERING_CONTROLS, steering);
        assembly.setItem(CarAssemblyWorkstationBlockEntity.SLOT_FRONT_WING, new ItemStack(OWRItems.FRONT_WING.get()));
        assembly.setItem(CarAssemblyWorkstationBlockEntity.SLOT_REAR_WING, new ItemStack(OWRItems.REAR_WING.get()));
        for (int tick = 0; tick < 160; tick++) {
            CarAssemblyWorkstationBlockEntity.serverTick(level, assemblyPos, level.getBlockState(assemblyPos), assembly);
        }

        ItemStack car = assembly.removeItem(CarAssemblyWorkstationBlockEntity.SLOT_OUTPUT, 1);
        helper.assertTrue(car.is(OWRItems.PROTOTYPE_CAR_SPAWN.get()) && chassisId.equals(CarHardware.chassisId(car)),
            "Assembly carries the physical chassis ID forward");
        CarHardware hardware = car.get(OWRDataComponents.CAR_HARDWARE.get());
        helper.assertTrue(hardware != null && hardware.parts().size() == 7 && "Engine R12".equals(hardware.parts().get(Slot.ENGINE).model())
            && !CarHardware.electronicsActive(hardware.physicsBits()),
            "Assembly records separate hardware and inactive electronics");
        var encoded = CarHardware.CODEC.encodeStart(NbtOps.INSTANCE, hardware).getOrThrow();
        helper.assertTrue(hardware.equals(CarHardware.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow()),
            "Fitted identities and ratings survive NBT persistence");
        int bits = hardware.physicsBits();
        helper.assertTrue(CarHardware.physicsFactor(bits, Slot.ENGINE) == 1.24
            && CarHardware.physicsFactor(bits, Slot.GEARBOX) == 0.93
            && CarHardware.physicsFactor(bits, Slot.STEERING) == 0.80
            && CarHardware.physicsFactor(bits, Slot.CHASSIS) == 1.12,
            "Different ratings remain independent in the synchronized physics inputs");
        var entity = com.openwheelracing.registry.OWREntities.PROTOTYPE_CAR.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        entity.setHardware(hardware);
        int before = entity.cockpitControlValue(com.openwheelracing.content.entity.OpenwheelCarEntity.CockpitControl.BRAKE_PRESSURE);
        entity.setAbsEnabled(true);
        entity.setDrsActive(true);
        helper.assertTrue(!entity.isAbsEnabled() && !entity.isDrsActive()
            && entity.adjustCockpitControl(com.openwheelracing.content.entity.OpenwheelCarEntity.CockpitControl.BRAKE_PRESSURE, -1) == before,
            "Inactive electronics disable assists and cockpit mode changes");

        ItemStack newChassis = new ItemStack(OWRItems.CHASSIS.get());
        UUID newId = UUID.randomUUID();
        PrototypeCarItem.assignRegistryId(newChassis, newId);
        replacement.setItem(CarPartsReplacementWorkstationBlockEntity.SLOT_CAR, car);
        replacement.setItem(CarPartsReplacementWorkstationBlockEntity.SLOT_NEW_PART, newChassis);
        helper.assertTrue(replacement.queueReplacement(), "Replacement station accepts the second chassis");
        for (int tick = 0; tick < 100; tick++) {
            CarPartsReplacementWorkstationBlockEntity.serverTick(level, replacementPos, level.getBlockState(replacementPos), replacement);
        }
        helper.assertTrue(newId.equals(CarHardware.chassisId(replacement.getItem(CarPartsReplacementWorkstationBlockEntity.SLOT_CAR))),
            "The assembly now represents the installed chassis");
        helper.assertTrue(chassisId.equals(CarHardware.chassisId(replacement.getItem(CarPartsReplacementWorkstationBlockEntity.SLOT_REMOVED_PART))),
            "The removed chassis keeps its old identity");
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
