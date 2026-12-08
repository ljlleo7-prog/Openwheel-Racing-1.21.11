package com.openwheelracing.mixin.client;

import com.openwheelracing.content.block.TrackLightEmitterBlock;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ClientLevel.class)
public abstract class ClientTrackLightUpdateMixin {
    @ModifyVariable(method = "setServerVerifiedBlockState", at = @At("HEAD"), argsOnly = true)
    private BlockState openwheelracing$hideProjectedEmitter(BlockState state) {
        return state.getBlock() instanceof TrackLightEmitterBlock ? Blocks.AIR.defaultBlockState() : state;
    }
}
