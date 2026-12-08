package com.openwheelracing.client;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.client.input.WheelInputSettings;
import com.openwheelracing.client.input.OWRClientCommands;
import com.openwheelracing.client.render.OpenwheelCarRenderer;
import com.openwheelracing.client.render.SafetyCarRenderer;
import com.openwheelracing.client.screen.CarAssemblyScreen;
import com.openwheelracing.client.screen.CarPartsReplacementScreen;
import com.openwheelracing.client.screen.RaceDirectorScreen;
import com.openwheelracing.client.screen.RefineryScreen;
import com.openwheelracing.client.screen.RaceLightScreen;
import com.openwheelracing.client.screen.TeamVaultScreen;
import com.openwheelracing.registry.OWRBlocks;
import com.openwheelracing.registry.OWREntities;
import com.openwheelracing.registry.OWRMenus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.List;

@Mod(value = OpenwheelRacing.MODID, dist = net.neoforged.api.distmarker.Dist.CLIENT)
public final class OpenwheelRacingClient {
    public OpenwheelRacingClient(IEventBus modBus) {
        modBus.addListener(this::onClientSetup);
        modBus.addListener(this::onRegisterMenuScreens);
        modBus.addListener(this::onModifyBakingResult);
        modBus.addListener(OpenwheelRacingClientEvents::onRegisterKeyMappings);
        modBus.addListener(OpenwheelRacingClientEvents::onRegisterGuiLayers);
        NeoForge.EVENT_BUS.addListener(OpenwheelRacingClientEvents::onScreenInit);
        NeoForge.EVENT_BUS.addListener(OpenwheelRacingClientEvents::onClientTick);
        NeoForge.EVENT_BUS.addListener(OpenwheelRacingClientEvents::onMouseButton);
        NeoForge.EVENT_BUS.addListener(OpenwheelRacingClientEvents::onRenderPlayer);
        NeoForge.EVENT_BUS.addListener(OpenwheelRacingClientEvents::onRenderLevelAfterEntities);
        NeoForge.EVENT_BUS.addListener(OWRClientCommands::register);
    }

    private void onModifyBakingResult(ModelEvent.ModifyBakingResult event) {
        // Alternate chunk renderers may look up the model even for an invisible block.
        // Keep the emitter geometry empty even if resource loading supplied a fallback model.
        TextureAtlasSprite transparent = event.getTextureGetter().apply(
            Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, "block/track_light_emitter"));
        event.getBakingResult().blockStateModels().put(OWRBlocks.TRACK_LIGHT_EMITTER.get().defaultBlockState(),
            new InvisibleEmitterModel(transparent));
    }

    private record InvisibleEmitterModel(TextureAtlasSprite particleIcon) implements BlockStateModel {
        @Override
        public void collectParts(RandomSource random, List<BlockModelPart> parts) {
        }
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            WheelInputSettings.load(Minecraft.getInstance());
            EntityRenderers.register(OWREntities.PROTOTYPE_CAR.get(), OpenwheelCarRenderer::new);
            EntityRenderers.register(OWREntities.SAFETY_CAR.get(), SafetyCarRenderer::new);
        });
    }

    private void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(OWRMenus.CAR_ASSEMBLY.get(), CarAssemblyScreen::new);
        event.register(OWRMenus.CAR_PARTS_REPLACEMENT.get(), CarPartsReplacementScreen::new);
        event.register(OWRMenus.REFINERY.get(), RefineryScreen::new);
        event.register(OWRMenus.RACE_DIRECTOR.get(), RaceDirectorScreen::new);
        event.register(OWRMenus.RACE_BOARD_TERMINAL.get(), RaceDirectorScreen::new);
        event.register(OWRMenus.TEAM_TERMINAL.get(), RaceDirectorScreen::new);
        event.register(OWRMenus.TEAM_VAULT.get(), TeamVaultScreen::new);
        event.register(OWRMenus.RACE_LIGHT.get(), RaceLightScreen::new);
    }
}
