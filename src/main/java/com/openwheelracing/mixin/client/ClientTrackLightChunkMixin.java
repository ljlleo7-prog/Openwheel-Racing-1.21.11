package com.openwheelracing.mixin.client;

import com.openwheelracing.content.block.TrackLightEmitterBlock;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LevelChunk.class)
public abstract class ClientTrackLightChunkMixin {
    @Redirect(method = "replaceWithPacketData", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;read(Lnet/minecraft/network/FriendlyByteBuf;)V"))
    private void openwheelracing$readWithoutProjectedEmitters(LevelChunkSection section, FriendlyByteBuf buffer) {
        section.read(buffer);
        if (!section.maybeHas(state -> state.getBlock() instanceof TrackLightEmitterBlock)) {
            return;
        }

        // The packet carries light separately. Remove emitter blocks before chunk meshing can see them.
        for (int y = 0; y < SectionPos.SECTION_SIZE; y++) {
            for (int z = 0; z < SectionPos.SECTION_SIZE; z++) {
                for (int x = 0; x < SectionPos.SECTION_SIZE; x++) {
                    if (section.getBlockState(x, y, z).getBlock() instanceof TrackLightEmitterBlock) {
                        section.setBlockState(x, y, z, Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }
    }
}
