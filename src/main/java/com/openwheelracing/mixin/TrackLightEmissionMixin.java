package com.openwheelracing.mixin;

import com.openwheelracing.content.block.TrackLightSources;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.BlockLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(BlockLightEngine.class)
public abstract class TrackLightEmissionMixin {
    @Redirect(method = "getEmission", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/state/BlockState;getLightEmission(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)I"))
    private int openwheelracing$virtualEmission(BlockState state, BlockGetter level, BlockPos pos) {
        if (state.isAir() && level instanceof ServerLevel server && TrackLightSources.emits(server, pos.asLong())) {
            return 15;
        }
        return state.getLightEmission(level, pos);
    }
}
