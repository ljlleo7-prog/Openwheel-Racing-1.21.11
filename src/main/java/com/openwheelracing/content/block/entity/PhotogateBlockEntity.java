package com.openwheelracing.content.block.entity;

import com.openwheelracing.registry.OWRBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class PhotogateBlockEntity extends BlockEntity {
    private long pulseEndTick;

    public PhotogateBlockEntity(BlockPos pos, BlockState state) {
        super(OWRBlockEntities.PHOTOGATE.get(), pos, state);
    }

    public long getPulseEndTick() {
        return pulseEndTick;
    }

    public void setPulseEndTick(long pulseEndTick) {
        this.pulseEndTick = pulseEndTick;
    }
}
