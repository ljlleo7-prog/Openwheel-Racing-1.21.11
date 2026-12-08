package com.openwheelracing.content.entity;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.block.PhotogateBlock;
import com.openwheelracing.registry.OWRBlocks;
import com.openwheelracing.registry.OWREntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Consumer;

public final class PhotogateGameTests {
    private static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
        DeferredRegister.create(Registries.TEST_FUNCTION, OpenwheelRacing.MODID);

    static {
        FUNCTIONS.register("photogate_passage", () -> PhotogateGameTests::passage);
    }

    private PhotogateGameTests() {
    }

    public static void register(IEventBus bus) {
        FUNCTIONS.register(bus);
    }

    private static void passage(GameTestHelper helper) {
        var level = helper.getLevel();
        Block photogate = OWRBlocks.PHOTOGATE.get();
        Block asphalt = OWRBlocks.ASPHALT_TRACK.get();
        helper.assertTrue(BuiltInRegistries.BLOCK.getKey(photogate).toString().equals("openwheelracing:photogate")
            && BuiltInRegistries.BLOCK.getKey(asphalt).toString().equals("openwheelracing:asphalt_track"),
            "Photogates and asphalt must use their own registry keys");
        for (Block block : new Block[] {photogate, asphalt}) {
            for (var state : block.getStateDefinition().getPossibleStates()) {
                helper.assertTrue(Block.stateById(Block.getId(state)) == state,
                    "Block update state IDs must round-trip for " + state);
            }
        }
        BlockPos gate = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos lamp = gate.west();
        level.setBlockAndUpdate(gate, OWRBlocks.PHOTOGATE.get().defaultBlockState()
            .setValue(PhotogateBlock.FACING, Direction.EAST));
        level.setBlockAndUpdate(lamp, Blocks.REDSTONE_LAMP.defaultBlockState());

        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        Vec3 beamEnd = Vec3.atCenterOf(gate).add(32.5, -0.5, 0.0);
        move(car, beamEnd.add(3.0, 0.0, -3.5), new Vec3(0.0, 0.0, 4.0));
        helper.assertTrue(level.getBestNeighborSignal(lamp) == 0, "A path beyond the 32-block beam must miss");
        move(car, beamEnd.add(-0.1, 2.0, -3.5), new Vec3(0.0, 0.0, 4.0));
        helper.assertTrue(level.getBestNeighborSignal(lamp) == 0, "A car above the beam must miss");

        move(car, beamEnd.add(-0.1, 0.0, -3.5), new Vec3(0.0, 0.0, 4.0));
        helper.assertTrue(level.getBestNeighborSignal(lamp) == 14, "288 km/h must produce signal strength 14");
        helper.assertTrue(level.getBlockState(lamp).getValue(BlockStateProperties.LIT), "The rear output must light a lamp");
        helper.assertTrue(level.getSignal(gate, Direction.WEST) == 0, "The beam face must not output redstone");

        helper.runAfterDelay(5, () -> {
            helper.assertTrue(level.getBestNeighborSignal(lamp) == 0, "The output must reset after a short pulse");

            move(car, beamEnd.add(-0.1, 0.0, 4.0), new Vec3(0.0, 0.0, -8.0));
            helper.assertTrue(level.getBestNeighborSignal(lamp) == 15,
                "A reverse crossing between ticks must trigger and saturate at strength 15");
            String toggle = "owr photogate toggle " + gate.getX() + " " + gate.getY() + " " + gate.getZ();
            var server = level.getServer();
            var source = server.createCommandSourceStack().withLevel(level).withSuppressedOutput();
            server.getCommands().performPrefixedCommand(source, toggle);
            helper.assertTrue(!level.getBlockState(gate).getValue(BlockStateProperties.ENABLED)
                && level.getBestNeighborSignal(lamp) == 0, "Disabling a photogate must immediately clear its output");
            move(car, beamEnd.add(-0.1, 0.0, -3.5), new Vec3(0.0, 0.0, 4.0));
            helper.assertTrue(level.getBestNeighborSignal(lamp) == 0, "A disabled photogate must ignore cars");

            helper.runAfterDelay(2, () -> {
                server.getCommands().performPrefixedCommand(source, toggle);
                move(car, beamEnd.add(-0.1, 0.0, -3.5), new Vec3(0.0, 0.0, 4.0));
                helper.assertTrue(level.getBestNeighborSignal(lamp) == 14, "Re-enabling must restore detection");
                helper.runAfterDelay(3, () -> helper.assertTrue(level.getBestNeighborSignal(lamp) == 14,
                    "A reset from before the toggle must not shorten the new pulse"));
                helper.runAfterDelay(5, () -> {
                    helper.assertTrue(level.getBestNeighborSignal(lamp) == 0, "The new pulse must reset");
                    String toggleAll = "owr photogate toggle all";
                    move(car, beamEnd.add(-0.1, 0.0, -3.5), new Vec3(0.0, 0.0, 4.0));
                    server.getCommands().performPrefixedCommand(source, toggleAll);
                    helper.assertTrue(level.getBlockState(gate).getValue(BlockStateProperties.POWER) == 0,
                        "The global toggle must clear an active pulse");
                    move(car, beamEnd.add(-0.1, 0.0, -3.5), new Vec3(0.0, 0.0, 4.0));
                    helper.assertTrue(level.getBestNeighborSignal(lamp) == 0, "Global disable must suppress detection");

                    server.getCommands().performPrefixedCommand(source, toggle);
                    server.getCommands().performPrefixedCommand(source, toggleAll);
                    move(car, beamEnd.add(-0.1, 0.0, -3.5), new Vec3(0.0, 0.0, 4.0));
                    helper.assertTrue(level.getBestNeighborSignal(lamp) == 0,
                        "Global enable must preserve the individual disabled setting");
                    server.getCommands().performPrefixedCommand(source, toggle);
                    move(car, beamEnd.add(-0.1, 0.0, -3.5), new Vec3(0.0, 0.0, 4.0));
                    helper.assertTrue(level.getBestNeighborSignal(lamp) == 14, "Global enable must restore detection");
                    level.setBlockAndUpdate(gate, asphalt.defaultBlockState());
                    helper.runAfterDelay(5, () -> {
                        helper.assertTrue(level.getBlockState(gate).is(asphalt),
                            "A queued photogate pulse reset must preserve replacement asphalt");
                        helper.succeed();
                    });
                });
            });
        });
    }

    private static void move(OpenwheelCarEntity car, Vec3 before, Vec3 movement) {
        car.setPos(before.add(movement));
        car.processRaceTimingMovement(before, movement);
    }
}
