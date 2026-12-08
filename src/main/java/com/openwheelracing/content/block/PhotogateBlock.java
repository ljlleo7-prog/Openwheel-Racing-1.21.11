package com.openwheelracing.content.block;

import com.mojang.serialization.MapCodec;
import com.openwheelracing.content.block.entity.PhotogateBlockEntity;
import com.openwheelracing.registry.OWRBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.redstone.ExperimentalRedstoneUtils;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public final class PhotogateBlock extends HorizontalDirectionalBlock implements EntityBlock {
    private static final MapCodec<PhotogateBlock> CODEC = simpleCodec(PhotogateBlock::new);
    private static final int BEAM_LENGTH = 32;
    private static final int PULSE_TICKS = 4;
    private static final DustParticleOptions BEAM_PARTICLE = new DustParticleOptions(0xff3636, 0.8f);

    public PhotogateBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)
            .setValue(BlockStateProperties.POWER, 0).setValue(BlockStateProperties.ENABLED, true));
    }

    @Override
    protected MapCodec<PhotogateBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction clickedFace = context.getClickedFace();
        return defaultBlockState().setValue(FACING, clickedFace.getAxis().isHorizontal()
            ? clickedFace : context.getHorizontalDirection());
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, BlockStateProperties.POWER, BlockStateProperties.ENABLED);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PhotogateBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(
        Level level, BlockState state, BlockEntityType<T> type
    ) {
        return level.isClientSide() && type == OWRBlockEntities.PHOTOGATE.get()
            ? (world, pos, currentState, entity) -> showPoweredBeam(world, pos, currentState)
            : null;
    }

    private static void showPoweredBeam(Level level, BlockPos pos, BlockState state) {
        if (!PhotogateSettings.clientEnabled() || !state.getValue(BlockStateProperties.ENABLED)
            || Math.floorMod(level.getGameTime(), 4) != 0) {
            return;
        }
        Direction facing = state.getValue(FACING);
        for (Direction side : Direction.values()) {
            if (side != facing.getOpposite() && level.hasSignal(pos.relative(side), side)) {
                Vec3 start = beamStart(pos, facing);
                Vec3 step = Vec3.atLowerCornerOf(facing.getUnitVec3i()).scale(0.5);
                for (int i = 1; i <= BEAM_LENGTH * 2; i++) {
                    Vec3 point = start.add(step.scale(i));
                    level.addParticle(BEAM_PARTICLE, point.x, point.y, point.z, 0.0, 0.0, 0.0);
                }
                return;
            }
        }
    }

    public static void detectPassage(ServerLevel level, AABB startBox, Vec3 movement, double speedKmh) {
        int signal = signalForSpeed(speedKmh);
        if (signal == 0 || !PhotogateSettings.get(level.getServer()).enabled()) {
            return;
        }
        AABB candidates = startBox.expandTowards(movement).inflate(BEAM_LENGTH + 0.5, 0.0, BEAM_LENGTH + 0.5);
        List<BlockPos> crossed = new ArrayList<>();
        for (int x = Mth.floor(candidates.minX) >> 4; x <= Mth.floor(candidates.maxX) >> 4; x++) {
            for (int z = Mth.floor(candidates.minZ) >> 4; z <= Mth.floor(candidates.maxZ) >> 4; z++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) {
                    continue;
                }
                // Only inspect loaded photogates. A passing car never loads chunks to find sensors.
                for (BlockEntity entity : chunk.getBlockEntities().values()) {
                    if (entity instanceof PhotogateBlockEntity && !entity.isRemoved()) {
                        BlockPos pos = entity.getBlockPos();
                        BlockState state = entity.getBlockState();
                        if (state.getValue(BlockStateProperties.ENABLED)
                            && interceptsBeam(startBox, movement, pos, state.getValue(FACING))) {
                            crossed.add(pos);
                        }
                    }
                }
            }
        }
        for (BlockPos pos : crossed) {
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof PhotogateBlock gate && state.getValue(BlockStateProperties.ENABLED)) {
                gate.pulse(level, pos, state, signal);
            }
        }
    }

    static int signalForSpeed(double speedKmh) {
        return Mth.clamp((int) (speedKmh / 20.0), 0, 15);
    }

    private static Vec3 beamStart(BlockPos pos, Direction facing) {
        return Vec3.atCenterOf(pos).relative(facing, 0.5);
    }

    static boolean interceptsBeam(AABB startBox, Vec3 movement, BlockPos pos, Direction facing) {
        Vec3 start = beamStart(pos, facing);
        Vec3 end = start.relative(facing, BEAM_LENGTH);
        Vec3 center = startBox.getCenter();

        // Expand the beam by the car's half extents, then test its center's actual movement segment.
        AABB intercept = new AABB(start, end).inflate(startBox.getXsize() * 0.5,
            startBox.getYsize() * 0.5, startBox.getZsize() * 0.5);
        return !intercept.contains(center) && (intercept.contains(center.add(movement))
            || intercept.clip(center, center.add(movement)).isPresent());
    }

    static void clearPulses(ServerLevel level) {
        List<BlockPos> active = new ArrayList<>();
        level.getChunkSource().chunkMap.forEachReadyToSendChunk(chunk -> {
            for (BlockEntity entity : chunk.getBlockEntities().values()) {
                if (entity instanceof PhotogateBlockEntity && !entity.isRemoved()
                    && entity.getBlockState().getValue(BlockStateProperties.POWER) != 0) {
                    active.add(entity.getBlockPos());
                }
            }
        });
        for (BlockPos pos : active) {
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof PhotogateBlock gate && state.getValue(BlockStateProperties.POWER) != 0) {
                gate.setOutput(level, pos, state, 0);
            }
        }
    }

    public boolean toggle(ServerLevel level, BlockPos pos, BlockState state) {
        boolean enabled = !state.getValue(BlockStateProperties.ENABLED);
        level.setBlock(pos, state.setValue(BlockStateProperties.ENABLED, enabled)
            .setValue(BlockStateProperties.POWER, 0), UPDATE_CLIENTS);
        if (state.getValue(BlockStateProperties.POWER) != 0) {
            updateOutputNeighbors(level, pos, state.getValue(FACING));
        }
        return enabled;
    }

    private void pulse(ServerLevel level, BlockPos pos, BlockState state, int signal) {
        int current = state.getValue(BlockStateProperties.POWER);
        if (current == 0) {
            if (level.getBlockEntity(pos) instanceof PhotogateBlockEntity gate) {
                gate.setPulseEndTick(level.getGameTime() + PULSE_TICKS);
            }
            level.scheduleTick(pos, this, PULSE_TICKS);
        }
        if (signal > current) {
            setOutput(level, pos, state, signal);
        }
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState previous, boolean movedByPiston) {
        if (!level.isClientSide() && !previous.is(this) && state.getValue(BlockStateProperties.POWER) != 0) {
            level.scheduleTick(pos, this, PULSE_TICKS);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(BlockStateProperties.POWER) == 0) {
            return;
        }
        // A reset scheduled before a toggle may arrive during a new pulse.
        if (level.getBlockEntity(pos) instanceof PhotogateBlockEntity gate) {
            long remaining = gate.getPulseEndTick() - level.getGameTime();
            if (remaining > 0) {
                level.scheduleTick(pos, this, (int) remaining);
                return;
            }
        }
        setOutput(level, pos, state, 0);
    }

    private void setOutput(ServerLevel level, BlockPos pos, BlockState state, int signal) {
        level.setBlock(pos, state.setValue(BlockStateProperties.POWER, signal), UPDATE_CLIENTS);
        updateOutputNeighbors(level, pos, state.getValue(FACING));
    }

    private void updateOutputNeighbors(ServerLevel level, BlockPos pos, Direction facing) {
        Direction output = facing.getOpposite();
        BlockPos receiver = pos.relative(output);
        var orientation = ExperimentalRedstoneUtils.initialOrientation(level, output, null);
        level.neighborChanged(receiver, this, orientation);
        level.updateNeighborsAtExceptFromFacing(receiver, this, facing, orientation);
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        if (state.getValue(BlockStateProperties.POWER) != 0) {
            updateOutputNeighbors(level, pos, state.getValue(FACING));
        }
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        int signal = state.getValue(BlockStateProperties.POWER);
        if (signal == 0 || direction != state.getValue(FACING)) {
            return 0;
        }
        return level instanceof ServerLevel server && !PhotogateSettings.get(server.getServer()).enabled() ? 0 : signal;
    }

    @Override
    protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return getSignal(state, level, pos, direction);
    }
}
