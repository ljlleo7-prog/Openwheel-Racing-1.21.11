package com.openwheelracing.content.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.ticks.TickPriority;

public final class TrackLightEmitterBlock extends Block {
    private static final MapCodec<TrackLightEmitterBlock> CODEC = simpleCodec(TrackLightEmitterBlock::new);

    public TrackLightEmitterBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<TrackLightEmitterBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState previousState, boolean movedByPiston) {
        if (level instanceof ServerLevel server) {
            scheduleRefresh(server, pos, server.getRandom());
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!TrackLightBlock.takeValidationSlot(level)) {
            level.scheduleTick(pos, this, 1 + random.nextInt(5), TickPriority.EXTREMELY_LOW);
        } else if (TrackLightBlock.refreshEmitter(level, pos)) {
            scheduleRefresh(level, pos, random);
        }
    }

    private void scheduleRefresh(ServerLevel level, BlockPos pos, RandomSource random) {
        level.scheduleTick(pos, this, TrackLightBlock.REFRESH_INTERVAL + random.nextInt(20), TickPriority.EXTREMELY_LOW);
    }
}
