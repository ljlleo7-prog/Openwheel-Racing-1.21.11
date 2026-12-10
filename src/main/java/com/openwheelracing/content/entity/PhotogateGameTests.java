package com.openwheelracing.content.entity;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.block.PhotogateBlock;
import com.openwheelracing.registry.OWRBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Consumer;

public final class PhotogateGameTests {
    private static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
        DeferredRegister.create(Registries.TEST_FUNCTION, OpenwheelRacing.MODID);

    static {
        FUNCTIONS.register("photogate_passage", () -> PhotogateGameTests::legacyBlock);
    }

    private PhotogateGameTests() {
    }

    public static void register(IEventBus bus) {
        FUNCTIONS.register(bus);
    }

    private static void legacyBlock(GameTestHelper helper) {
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
        level.setBlockAndUpdate(lamp, Blocks.REDSTONE_LAMP.defaultBlockState());
        level.setBlockAndUpdate(gate, photogate.defaultBlockState()
            .setValue(PhotogateBlock.FACING, Direction.EAST)
            .setValue(BlockStateProperties.POWER, 15));
        helper.assertTrue(level.getBestNeighborSignal(lamp) == 0,
            "A legacy photogate must be inert even if its saved state was powered");
        level.scheduleTick(gate, photogate, 1);
        level.setBlockAndUpdate(gate, asphalt.defaultBlockState());
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(level.getBlockState(gate).is(asphalt),
                "A saved photogate tick must preserve replacement asphalt");
            helper.succeed();
        });
    }
}
