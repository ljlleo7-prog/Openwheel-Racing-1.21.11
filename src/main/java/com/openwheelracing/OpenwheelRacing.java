package com.openwheelracing;

import com.mojang.logging.LogUtils;
import com.openwheelracing.content.ai.BasicAiFleetChunkTickets;
import com.openwheelracing.content.ai.BasicAiFleetManager;
import com.openwheelracing.content.block.TrackLightSources;
import com.openwheelracing.content.block.TrackWeatherChunkProgression;
import com.openwheelracing.content.block.TrackMoistureTelemetryService;
import com.openwheelracing.content.command.OWRCommands;
import com.openwheelracing.content.race.OWRLegacyDimensionDataImporter;
import com.openwheelracing.content.race.RaceAutoFlagService;
import com.openwheelracing.content.race.timing.LiveRaceTimingService;
import com.openwheelracing.content.race.weekend.GrandPrixWeekendService;
import com.openwheelracing.content.track.TrackMapAutoDetector;
import com.openwheelracing.content.track.survey.SurveyRouteRuntime;
import com.openwheelracing.network.OWRNetwork;
import com.openwheelracing.registry.OWRBlockEntities;
import com.openwheelracing.registry.OWRBlocks;
import com.openwheelracing.registry.OWRCreativeTabs;
import com.openwheelracing.registry.OWRDataComponents;
import com.openwheelracing.registry.OWREntities;
import com.openwheelracing.registry.OWRFluids;
import com.openwheelracing.registry.OWRFuelHandler;
import com.openwheelracing.registry.OWRItems;
import com.openwheelracing.registry.OWRMenus;
import com.openwheelracing.registry.OWRRecipes;
import com.openwheelracing.registry.OWRSoundEvents;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.furnace.FurnaceFuelBurnTimeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

@Mod(OpenwheelRacing.MODID)
public final class OpenwheelRacing {
    public static final String MODID = "openwheelracing";

    private static final Logger LOGGER = LogUtils.getLogger();

    public OpenwheelRacing(IEventBus modBus) {
        modBus.addListener(BasicAiFleetChunkTickets::register);
        com.openwheelracing.content.block.TrackWeatherGameTests.register(modBus);
        com.openwheelracing.content.block.TrackLightGameTests.register(modBus);
        com.openwheelracing.content.track.TrackRadarGameTests.register(modBus);
        com.openwheelracing.content.recovery.CarRecoveryGameTests.register(modBus);
        com.openwheelracing.content.entity.LapCaptureGameTests.register(modBus);
        com.openwheelracing.content.entity.PhotogateGameTests.register(modBus);
        com.openwheelracing.content.entity.LapNetworkGameTests.register(modBus);
        com.openwheelracing.content.entity.BlockRollbackGameTests.register(modBus);
        com.openwheelracing.content.entity.ClientAuthorityGameTests.register(modBus);
        com.openwheelracing.content.vault.TeamVaultGameTests.register(modBus);
        com.openwheelracing.content.entity.SurveyCompensationGameTests.register(modBus);
        modBus.addListener(this::commonSetup);
        modBus.addListener(OWRNetwork::register);
        modBus.addListener(com.openwheelracing.network.RegionalWeatherPayload::register);
        OWRDataComponents.register(modBus);
        OWREntities.register(modBus);
        OWRFluids.register(modBus);
        OWRItems.register(modBus);
        OWRBlocks.register(modBus);
        OWRBlockEntities.register(modBus);
        OWRMenus.register(modBus);
        OWRRecipes.register(modBus);
        OWRSoundEvents.register(modBus);
        OWRCreativeTabs.register(modBus);
        NeoForge.EVENT_BUS.addListener(OWRFuelHandler::onFuelBurnTime);
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> OWRCommands.register(event));
        NeoForge.EVENT_BUS.addListener(this::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(this::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(this::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(this::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(this::onServerAboutToStart);
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onServerStopped);
        NeoForge.EVENT_BUS.addListener(TrackMapAutoDetector::onServerTick);
        NeoForge.EVENT_BUS.addListener(TrackLightSources::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(TrackLightSources::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TrackLightSources::onServerTick);
        NeoForge.EVENT_BUS.addListener(TrackWeatherChunkProgression::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(TrackWeatherChunkProgression::onChunkUnload);
        NeoForge.EVENT_BUS.addListener(TrackWeatherChunkProgression::onServerTick);
        NeoForge.EVENT_BUS.addListener(BasicAiFleetManager::onServerTick);
        NeoForge.EVENT_BUS.addListener(LiveRaceTimingService::onServerTick);
        NeoForge.EVENT_BUS.addListener(GrandPrixWeekendService::onServerTick);
        NeoForge.EVENT_BUS.addListener(RaceAutoFlagService::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.openwheelracing.network.TechnicalRulesNetwork::tick);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        LOGGER.info("Openwheel Racing initialized");
    }

    private void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        syncPlayerCircuit(event);
    }

    private void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        SurveyRouteRuntime.clearPlayer(event.getEntity().getUUID());
        com.openwheelracing.network.TechnicalRulesNetwork.clear(event.getEntity().getUUID());
    }

    private void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        SurveyRouteRuntime.clearPlayer(event.getEntity().getUUID());
        syncPlayerCircuit(event);
    }

    private void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        SurveyRouteRuntime.clearPlayer(event.getEntity().getUUID());
        syncPlayerCircuit(event);
    }

    private void onServerAboutToStart(ServerAboutToStartEvent event) {
        // Reset before chunk-load events register the initial weather sweeps.
        TrackWeatherChunkProgression.clearAll();
    }

    private void onServerStarted(ServerStartedEvent event) {
        TrackMapAutoDetector.clearJobs();
        TrackMoistureTelemetryService.clearAll();
        OWRLegacyDimensionDataImporter.importOnServerStarted(event.getServer());
    }

    private void onServerStopped(ServerStoppedEvent event) {
        TrackWeatherChunkProgression.clearAll();
        BasicAiFleetManager.clearAll();
        LiveRaceTimingService.clearAll();
        RaceAutoFlagService.clearAll();
        BasicAiFleetChunkTickets.releaseAll();
        TrackMapAutoDetector.clearJobs();
        SurveyRouteRuntime.clearAll();
        com.openwheelracing.network.TechnicalRulesNetwork.clearAll();
    }

    private void syncPlayerCircuit(PlayerEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer serverPlayer) || !(serverPlayer.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        com.openwheelracing.network.RegionalWeatherPayload.send(serverPlayer);
        OWRNetwork.sendRankingBoard(serverPlayer, level);
        OWRNetwork.sendRaceFlag(serverPlayer, level, false);
        OWRNetwork.sendVehiclePhysicsPreset(serverPlayer);
        com.openwheelracing.network.TechnicalRulesNetwork.begin(serverPlayer);
        LiveRaceTimingService.sendCurrent(serverPlayer);
        OWRNetwork.sendSurveyRouteOverlay(serverPlayer, false, "", new java.util.UUID(0L, 0L), "", false, null);
        OWRNetwork.syncVisibleLiveries(serverPlayer);
    }
}
