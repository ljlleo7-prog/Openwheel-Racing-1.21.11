package com.openwheelracing.content.block;

import com.mojang.serialization.MapCodec;
import com.openwheelracing.registry.OWRBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.TickPriority;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

public final class TrackLightBlock extends DirectionalBlock {
    public static final MapCodec<TrackLightBlock> CODEC = simpleCodec(TrackLightBlock::new);
    public static final IntegerProperty RANGE = IntegerProperty.create("range", 1, 4);
    static final int REFRESH_INTERVAL = 80;
    private static final int BEAM_RANGE = 56;
    private static final int MAX_BEAM_RADIUS = 16;
    private static final int MAX_SURFACE_RADIUS = 32;
    private static final int SURFACE_LIGHT_HEIGHT = 5;
    private static final int LATERAL_SPACING = 4;
    private static final int EMITTERS_PER_BATCH = 24;
    private static final Map<ServerLevel, TickBudget> BUDGETS = new WeakHashMap<>();
    private static final Map<Direction, List<BlockPos>> PROJECTION_OFFSETS = new EnumMap<>(Direction.class);

    private static final List<BlockPos> SURFACE_OFFSETS = new ArrayList<>();

    static {
        for (Direction facing : Direction.values()) {
            Direction across = facing.getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
            Direction vertical = facing.getAxis().isVertical() ? Direction.SOUTH : Direction.UP;
            List<BlockPos> offsets = new ArrayList<>();
            // Keep the emitters close enough for their vanilla light to overlap at high brightness.
            for (int depth = 2; depth <= BEAM_RANGE; depth += 6) {
                int radius = Math.min(depth / 2, MAX_BEAM_RADIUS);
                int extent = radius / LATERAL_SPACING * LATERAL_SPACING;
                for (int u = -extent; u <= extent; u += LATERAL_SPACING) {
                    for (int v = -extent; v <= extent; v += LATERAL_SPACING) {
                        if (u * u + v * v <= radius * radius) {
                            offsets.add(BlockPos.ZERO.relative(facing, depth).relative(across, u).relative(vertical, v));
                        }
                    }
                }
            }
            PROJECTION_OFFSETS.put(facing, List.copyOf(offsets));
        }
        // Fill the gaps in the downward grid and extend it near the ground, where racers need the light.
        for (int depth = 2; depth <= BEAM_RANGE; depth += 6) {
            int coreRadius = Math.min(depth / 2, MAX_BEAM_RADIUS);
            int radius = Math.min(depth * 3 / 4, MAX_SURFACE_RADIUS);
            int extent = radius / 2 * 2;
            for (int x = -extent; x <= extent; x += 2) {
                for (int z = -extent; z <= extent; z += 2) {
                    boolean coreGrid = x % LATERAL_SPACING == 0 && z % LATERAL_SPACING == 0;
                    int distanceSquared = x * x + z * z;
                    if ((coreGrid || (x % LATERAL_SPACING != 0 && z % LATERAL_SPACING != 0))
                        && distanceSquared <= radius * radius && (!coreGrid || distanceSquared > coreRadius * coreRadius)) {
                        SURFACE_OFFSETS.add(new BlockPos(x, -depth, z));
                    }
                }
            }
        }
    }

    public TrackLightBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(RANGE, 4));
    }

    @Override
    protected MapCodec<TrackLightBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getClickedFace());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, RANGE);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.mayBuild() || !player.getMainHandItem().isEmpty()) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide()) {
            BlockState next = state.cycle(RANGE);
            if (level.setBlockAndUpdate(pos, next)) {
                player.displayClientMessage(Component.translatable(
                    "message.openwheelracing.track_light.range", next.getValue(RANGE), range(next)), true);
            }
        }
        return InteractionResult.SUCCESS.withoutItem();
    }

    private static int range(BlockState state) {
        return 8 + 12 * state.getValue(RANGE);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState previousState, boolean movedByPiston) {
        if (level instanceof ServerLevel server && state != previousState) {
            server.scheduleTick(pos, this, 1, TickPriority.EXTREMELY_LOW);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        TickBudget budget = budget(level);
        boolean finished = false;
        if (!budget.projected) {
            budget.projected = true;
            finished = project(level, pos, state);
        }
        int delay = finished ? REFRESH_INTERVAL + random.nextInt(20) : 1 + random.nextInt(3);
        level.scheduleTick(pos, this, delay, TickPriority.EXTREMELY_LOW);
    }

    private static boolean project(ServerLevel level, BlockPos pos, BlockState state) {
        Direction facing = state.getValue(FACING);
        int range = range(state);
        int remaining = EMITTERS_PER_BATCH;
        if (facing == Direction.DOWN) {
            remaining = projectOffsets(level, new Projection(pos, state, true), SURFACE_OFFSETS, remaining, facing, range);
        }
        return remaining > 0 && projectOffsets(level, new Projection(pos, state, false),
            PROJECTION_OFFSETS.get(facing), remaining, facing, range) > 0;
    }

    private static int projectOffsets(ServerLevel level, Projection beam, List<BlockPos> offsets, int remaining,
                                      Direction facing, int range) {
        TrackLightSources sources = TrackLightSources.get(level);
        for (BlockPos offset : offsets) {
            if (depth(facing, offset) > range) {
                break;
            }
            BlockPos target = beam.fixture().offset(offset);
            if (isLoaded(level, target) && level.getBlockState(target).isAir()
                && !TrackLightSources.emits(level, target.asLong()) && beam.reaches(level, target)
                && sources.activate(level, target, beam) && --remaining == 0) {
                break;
            }
        }
        return remaining;
    }

    private static TickBudget budget(ServerLevel level) {
        // Accessed only by the server thread. Do not retain unloaded dimensions.
        TickBudget budget = BUDGETS.computeIfAbsent(level, ignored -> new TickBudget());
        if (budget.tick != level.getGameTime()) {
            budget.tick = level.getGameTime();
            budget.projected = false;
        }
        return budget;
    }

    private static final class TickBudget {
        private long tick = Long.MIN_VALUE;
        private boolean projected;
    }

    record Projection(BlockPos fixture, BlockState state, boolean nearSurface) {
        boolean isCurrent(ServerLevel level, BlockPos target) {
            return isLoaded(level, fixture) && level.getBlockState(fixture) == state && reaches(level, target);
        }

        boolean reaches(ServerLevel level, BlockPos target) {
            return (!nearSurface || TrackLightBlock.nearSurface(level, target)) && beamReaches(level, fixture, target);
        }
    }

    static @Nullable Projection findProjection(ServerLevel level, BlockPos target) {
        // Reconstruct ownership after loading saved light or losing the previous fixture.
        for (Direction facing : Direction.values()) {
            Projection projection = findSource(level, target, facing, PROJECTION_OFFSETS.get(facing), false);
            if (projection != null) {
                return projection;
            }
        }
        return nearSurface(level, target) ? findSource(level, target, Direction.DOWN, SURFACE_OFFSETS, true) : null;
    }

    private static @Nullable Projection findSource(ServerLevel level, BlockPos target, Direction facing,
                                                   List<BlockPos> offsets, boolean nearSurface) {
        for (BlockPos offset : offsets) {
            BlockPos source = target.subtract(offset);
            if (isLoaded(level, source)) {
                BlockState state = level.getBlockState(source);
                if (state.is(OWRBlocks.TRACK_LIGHT.get()) && state.getValue(FACING) == facing
                    && depth(facing, offset) <= range(state) && beamReaches(level, source, target)) {
                    return new Projection(source, state, nearSurface);
                }
            }
        }
        return null;
    }

    private static int depth(Direction facing, BlockPos offset) {
        return Math.abs(facing.getAxis().choose(offset.getX(), offset.getY(), offset.getZ()));
    }

    private static boolean nearSurface(ServerLevel level, BlockPos pos) {
        for (int depth = 1; depth <= SURFACE_LIGHT_HEIGHT + 1; depth++) {
            BlockPos ground = pos.below(depth);
            BlockState state = level.getBlockState(ground);
            if (state.blocksMotion() && !state.getCollisionShape(level, ground).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static boolean beamReaches(ServerLevel level, BlockPos source, BlockPos target) {
        Vec3 start = Vec3.atCenterOf(source);
        Vec3 end = Vec3.atCenterOf(target);
        return BlockGetter.traverseBlocks(start, end, level, (world, pos) -> {
            if (pos.equals(source)) {
                return null;
            }
            if (!isLoaded(world, pos)) {
                return false;
            }
            BlockState state = world.getBlockState(pos);
            if ((state.getLightBlock() > 0 || state.useShapeForLightOcclusion())
                && state.getCollisionShape(world, pos).clip(start, end, pos) != null) {
                return false;
            }
            return null;
        }, world -> true);
    }

    private static boolean isLoaded(ServerLevel level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }
}
