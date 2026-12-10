package com.openwheelracing.content.block;

import com.mojang.serialization.MapCodec;
import com.openwheelracing.content.block.entity.PhotogateBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jspecify.annotations.Nullable;

/** Inert compatibility block for worlds saved while Photogates were available. */
public final class PhotogateBlock extends HorizontalDirectionalBlock implements EntityBlock {
    private static final MapCodec<PhotogateBlock> CODEC = simpleCodec(PhotogateBlock::new);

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
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        return null;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, BlockStateProperties.POWER, BlockStateProperties.ENABLED);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PhotogateBlockEntity(pos, state);
    }
}
