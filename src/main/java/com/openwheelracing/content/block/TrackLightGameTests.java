package com.openwheelracing.content.block;

import com.mojang.authlib.GameProfile;
import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.track.TrackEditorMaterial;
import com.openwheelracing.content.track.TrackEditorMode;
import com.openwheelracing.content.track.TrackEditorOperation;
import com.openwheelracing.content.track.TrackEditorPlacementService;
import com.openwheelracing.content.track.TrackEditorPreset;
import com.openwheelracing.content.track.TrackEditorUndoStore;
import com.openwheelracing.registry.OWRBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public final class TrackLightGameTests {
    private static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
        DeferredRegister.create(Registries.TEST_FUNCTION, OpenwheelRacing.MODID);

    static {
        FUNCTIONS.register("track_light_projection", () -> TrackLightGameTests::projection);
    }

    private TrackLightGameTests() {
    }

    public static void register(IEventBus bus) {
        FUNCTIONS.register(bus);
    }

    private static void projection(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos target = helper.absolutePos(new BlockPos(16, 1, 16));
        BlockPos fixture = target.above(56);
        BlockPos secondFixture = target.east(8).above(50);
        BlockPos obstruction = target.east(4).above(25);
        BlockPos edge = target.east(14);
        BlockPos replacedEmitter = target.west(16);
        BlockState down = OWRBlocks.TRACK_LIGHT.get().defaultBlockState().setValue(TrackLightBlock.FACING, Direction.DOWN);
        for (int x = -16; x <= 16; x++) {
            level.setBlockAndUpdate(target.offset(x, -1, 0), OWRBlocks.ASPHALT_TRACK.get().defaultBlockState());
        }
        BlockPos oldEmitter = target.above(4);
        level.setBlock(oldEmitter, OWRBlocks.TRACK_LIGHT_EMITTER.get().defaultBlockState(),
            Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ON_PLACE);
        TrackLightSources.onChunkLoad(new ChunkEvent.Load(level.getChunkAt(oldEmitter), false));
        level.setBlockAndUpdate(fixture, down);
        helper.assertTrue(level.getBlockState(target).isAir(), "Placing a fixture must defer projection to a scheduled tick");

        // Allow an entire projection refresh and the asynchronous block-light update.
        helper.runAfterDelay(120, () -> {
            helper.assertTrue(level.getBlockState(oldEmitter).isAir(), "Legacy emitter blocks must be removed");
            helper.assertTrue(level.getBlockState(target).isAir(), "Projected light must leave the world block as air");
            helper.assertTrue(level.getBrightness(LightLayer.BLOCK, target) == 15,
                "The track 56 blocks below a fixture must receive full block light at the projected emitter");
            helper.assertTrue(level.getBrightness(LightLayer.BLOCK, edge) >= 13,
                "The projection must illuminate the track at level 13 or higher between emitters near the edge");
            helper.assertTrue(level.getBrightness(LightLayer.BLOCK, fixture.above(8)) < 7,
                "The beam must point downward");
            helper.assertTrue(level.getBlockState(replacedEmitter).isAir() && TrackLightSources.emits(level, replacedEmitter.asLong()), "Expected an emitter at the outer sample");
            level.setBlockAndUpdate(replacedEmitter, Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(secondFixture, down);
        });

        helper.runAfterDelay(180, () -> {
            level.removeBlock(fixture, false);
            helper.assertTrue(TrackLightSources.emits(level, target.asLong()),
                "An overlapping fixture must keep a shared emitter alive");
        });

        helper.runAfterDelay(290, () -> {
            helper.assertTrue(TrackLightSources.emits(level, target.asLong()), "Overlap must survive deferred validation");
            level.setBlockAndUpdate(obstruction, Blocks.STONE.defaultBlockState());
        });

        helper.runAfterDelay(410, () -> {
            helper.assertTrue(!TrackLightSources.emits(level, target.asLong()), "A wall must stop projected emitters behind it");
            helper.assertTrue(level.getBlockState(replacedEmitter).is(Blocks.STONE),
                "Projection refresh and cleanup must preserve player blocks");
            level.removeBlock(obstruction, false);
        });

        helper.runAfterDelay(560, () -> {
            helper.assertTrue(TrackLightSources.emits(level, target.asLong()), "Removing the wall must restore the beam");
            level.setBlockAndUpdate(secondFixture, down.setValue(TrackLightBlock.FACING, Direction.NORTH));
        });

        helper.runAfterDelay(700, () -> {
            BlockPos north = secondFixture.north(8);
            helper.assertTrue(level.getBlockState(north).isAir() && TrackLightSources.emits(level, north.asLong()), "A horizontal fixture must project along its facing");
            helper.assertTrue(!TrackLightSources.emits(level, target.asLong()), "Reorienting the fixture must clear the old beam");
            helper.assertTrue(level.getBlockState(north).getCollisionShape(level, north).isEmpty(),
                "A projected emitter must have no physical collision");
            level.removeBlock(secondFixture, false);
        });

        helper.runAfterDelay(830, () -> {
            helper.assertTrue(!TrackLightSources.emits(level, secondFixture.north(8).asLong()),
                "Removing the last fixture must remove its emitters");
            sparseFixtures(helper, new BlockPos(16, 1, 46), down);
        });
    }

    private static void sparseFixtures(GameTestHelper helper, BlockPos relativeRoadStart, BlockState down) {
        BlockPos roadStart = helper.absolutePos(relativeRoadStart);
        var level = helper.getLevel();
        BlockState asphalt = OWRBlocks.ASPHALT_TRACK.get().defaultBlockState();
        for (int along = 0; along <= 44; along++) {
            for (int across = -6; across <= 6; across++) {
                level.setBlockAndUpdate(roadStart.offset(along, -1, across), asphalt);
            }
        }
        BlockPos first = roadStart.above(32);
        BlockPos second = first.east(44);
        level.setBlockAndUpdate(first, down);
        level.setBlockAndUpdate(second, down);
        helper.runAfterDelay(260, () -> {
            for (int along = 0; along <= 44; along++) {
                for (int across = -6; across <= 6; across++) {
                    BlockPos sample = roadStart.offset(along, 0, across);
                    helper.assertTrue(level.getBrightness(LightLayer.BLOCK, sample) >= 13,
                        "Fixtures spaced 44 blocks apart must keep the full 13-block test surface brightly lit at "
                            + along + ", " + across);
                }
            }
            paveUnderFixture(helper, roadStart);
            level.removeBlock(second, false);
            BlockPos fixture = relativeRoadStart.above(32);
            for (int stage : new int[] {1, 2, 3, 4, 1}) {
                helper.useBlock(fixture);
                helper.assertTrue(level.getBlockState(first).getValue(TrackLightBlock.RANGE) == stage,
                    "Right-click must cycle the range to stage " + stage);
            }
            helper.runAfterDelay(150, () -> {
                helper.assertTrue(TrackLightSources.emits(level, first.below(20).asLong()),
                    "The shortest setting must still project to 20 blocks");
                helper.assertTrue(!TrackLightSources.emits(level, roadStart.asLong()),
                    "Shortening the range must retire emitters outside the new beam");
                level.removeBlock(first, false);
                helper.succeed();
            });
        });
    }
    private static void paveUnderFixture(GameTestHelper helper, BlockPos roadStart) {
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "PavingTest"),
            ClientInformation.createDefault());
        player.setPos(roadStart.getX() + 0.5, roadStart.getY(), roadStart.getZ() + 0.5);
        BlockPos road = roadStart.below();
        helper.assertTrue(level.getBlockState(roadStart).isAir() && TrackLightSources.emits(level, roadStart.asLong()), "Expected an emitter directly above the road");
        helper.assertTrue(TrackEditorPlacementService.surfaceY(level, road.getX(), road.getZ()) == road.getY(),
            "The editor must find the solid road beneath the emitter and fixture");

        TrackEditorOperation operation = new TrackEditorOperation(TrackEditorMode.STRAIGHT, TrackEditorMaterial.PIT_LANE,
            1, List.of(roadStart, roadStart.east(2)), Direction.EAST, TrackEditorPreset.BLANK,
            TrackEditorMaterial.GRAVEL, true, 2);
        helper.assertTrue(TrackEditorPlacementService.place(player, operation) == TrackEditorPlacementService.PlacementResult.PLACED,
            "Full-surface paving must succeed under a Track Light");
        helper.assertTrue(level.getBlockState(road).is(OWRBlocks.PIT_LANE.get()),
            "Paving must replace the road surface");
        helper.assertTrue(level.getBlockState(roadStart).isAir() && TrackLightSources.emits(level, roadStart.asLong()),
            "Paving clearance must leave the emitter in place");
        TrackEditorUndoStore.undo(player);
    }

}
