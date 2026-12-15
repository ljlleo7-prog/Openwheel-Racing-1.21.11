package com.openwheelracing.network;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.openwheelracing.content.assist.AssistProgram;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.content.entity.VehiclePhysics;
import com.openwheelracing.content.entity.VehiclePhysicsPreset;
import com.openwheelracing.content.entity.VehiclePhysicsPresetState;
import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.menu.TeamVaultMenu;
import com.openwheelracing.content.vault.TeamVaultClient.CarChoice;
import com.openwheelracing.content.car.CarLiveryTexture;
import com.openwheelracing.content.car.PrototypeCarSetup;
import com.openwheelracing.content.car.ServerLiveryTextures;
import com.openwheelracing.content.menu.CarAssemblyMenu;
import com.openwheelracing.content.item.PrototypeCarItem;
import com.openwheelracing.content.menu.CarPartsReplacementMenu;
import com.openwheelracing.content.menu.RaceDirectorMenu;
import com.openwheelracing.content.race.LapProfileCollector;
import com.openwheelracing.content.race.LapTelemetryData;
import com.openwheelracing.content.race.LapTelemetryStore;
import com.openwheelracing.content.race.LapTimingPreferences;
import com.openwheelracing.content.race.LapTimingScope;
import com.openwheelracing.content.race.OWRLapProfiles;
import com.openwheelracing.content.race.OWRLapRecords;
import com.openwheelracing.content.race.SectorPerformance;
import com.openwheelracing.content.track.survey.SurveySectorLayout;
import com.openwheelracing.content.race.OWRRaceControlState;
import com.openwheelracing.content.race.RaceDirectorLapRow;
import com.openwheelracing.content.race.RaceDirectorSnapshot;
import com.openwheelracing.content.race.BoPDriverRow;
import com.openwheelracing.content.race.BoPProfileState;
import com.openwheelracing.content.race.RaceFlagMode;
import com.openwheelracing.content.race.TeamCarRow;
import com.openwheelracing.content.race.timing.LiveRaceTimingService;
import com.openwheelracing.content.race.timing.LiveRaceTimingSnapshot;
import com.openwheelracing.content.race.timing.RaceGap;
import com.openwheelracing.content.race.timing.RaceParticipantKey;
import com.openwheelracing.content.race.timing.RaceParticipantKind;
import com.openwheelracing.content.race.timing.RacePositionChange;
import com.openwheelracing.content.race.timing.RaceProgressConfidence;
import com.openwheelracing.content.race.timing.RaceTimingRow;
import com.openwheelracing.content.track.TrackEditorMaterial;
import com.openwheelracing.content.track.TrackEditorMode;
import com.openwheelracing.content.track.TrackEditorOperation;
import com.openwheelracing.content.track.TrackEditorPlacementService;
import com.openwheelracing.content.track.TrackEditorPreset;
import com.openwheelracing.content.track.TrackEditorUndoStore;
import com.openwheelracing.content.track.TrackMapSnapshot;
import com.openwheelracing.content.track.TrackMapAutoDetector;
import com.openwheelracing.content.track.TrackDefinition;
import com.openwheelracing.content.track.survey.SurveyRoute;
import com.openwheelracing.registry.OWRItems;
import com.openwheelracing.registry.OWRSoundEvents;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class OWRNetwork {
    private static final String PROTOCOL = "51";

    public static final int TIMING_STATUS_UNREACHED = 0;
    public static final int TIMING_STATUS_SLOWER = 1;
    public static final int TIMING_STATUS_PERSONAL_BEST = 2;
    public static final int TIMING_STATUS_SESSION_BEST = 3;

    private OWRNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL);
        LiveMapNetwork.register(registrar);
        TrackRadarNetwork.register(registrar);
        VehicleRollbackNetwork.register(registrar);
        CarKinematicsNetwork.register(registrar);
        TechnicalRulesNetwork.register(registrar);
        registrar.playToServer(TuneCarMessage.TYPE, codec(TuneCarMessage::encode, TuneCarMessage::decode), TuneCarMessage::handle);
        registrar.playToServer(ApplyCarSetupMessage.TYPE, ApplyCarSetupMessage.STREAM_CODEC, ApplyCarSetupMessage::handle);
        registrar.playToServer(RepairCarMessage.TYPE, codec(RepairCarMessage::encode, RepairCarMessage::decode), RepairCarMessage::handle);
        registrar.playToServer(StartPartReplacementMessage.TYPE, codec(StartPartReplacementMessage::encode, StartPartReplacementMessage::decode), StartPartReplacementMessage::handle);
        registrar.playToServer(CycleLiveryMessage.TYPE, codec(CycleLiveryMessage::encode, CycleLiveryMessage::decode), CycleLiveryMessage::handle);
        registrar.playToServer(SetLiveryColorMessage.TYPE, codec(SetLiveryColorMessage::encode, SetLiveryColorMessage::decode), SetLiveryColorMessage::handle);
        registrar.playToServer(UploadLiveryTextureMessage.TYPE, codec(UploadLiveryTextureMessage::encode, UploadLiveryTextureMessage::decode), UploadLiveryTextureMessage::handle);
        LiveryTransferPayloads.register(registrar);
        registrar.playToClient(TeamVaultCarsMessage.TYPE, codec(TeamVaultCarsMessage::encode, TeamVaultCarsMessage::decode), TeamVaultCarsMessage::handle);
        registrar.playToServer(TeamVaultCheckoutCarMessage.TYPE, codec(TeamVaultCheckoutCarMessage::encode, TeamVaultCheckoutCarMessage::decode), TeamVaultCheckoutCarMessage::handle);
        registrar.playToServer(SetLiveryTextureMessage.TYPE, codec(SetLiveryTextureMessage::encode, SetLiveryTextureMessage::decode), SetLiveryTextureMessage::handle);
        registrar.playToServer(ShiftMessage.TYPE, codec(ShiftMessage::encode, ShiftMessage::decode), ShiftMessage::handle);
        registrar.playToServer(ExitCarMessage.TYPE, codec(ExitCarMessage::encode, ExitCarMessage::decode), ExitCarMessage::handle);
        registrar.playToServer(DriveInputMessage.TYPE, codec(DriveInputMessage::encode, DriveInputMessage::decode), DriveInputMessage::handle);
        registrar.playToServer(ToggleAbsMessage.TYPE, codec(ToggleAbsMessage::encode, ToggleAbsMessage::decode), ToggleAbsMessage::handle);
        registrar.playToServer(ToggleTractionControlMessage.TYPE, codec(ToggleTractionControlMessage::encode, ToggleTractionControlMessage::decode), ToggleTractionControlMessage::handle);
        registrar.playToServer(ToggleDrsMessage.TYPE, codec(ToggleDrsMessage::encode, ToggleDrsMessage::decode), ToggleDrsMessage::handle);
        registrar.playToServer(CycleErsModeMessage.TYPE, codec(CycleErsModeMessage::encode, CycleErsModeMessage::decode), CycleErsModeMessage::handle);
        registrar.playToServer(SetErsModeMessage.TYPE, codec(SetErsModeMessage::encode, SetErsModeMessage::decode), SetErsModeMessage::handle);
        registrar.playToServer(AdjustCockpitControlMessage.TYPE,
            codec(AdjustCockpitControlMessage::encode, AdjustCockpitControlMessage::decode), AdjustCockpitControlMessage::handle);
        registrar.playToServer(SetDriverPedalProfilesMessage.TYPE, SetDriverPedalProfilesMessage.STREAM_CODEC,
            SetDriverPedalProfilesMessage::handle);
        registrar.playToServer(SetDriverSteeringProfileMessage.TYPE, SetDriverSteeringProfileMessage.STREAM_CODEC,
            SetDriverSteeringProfileMessage::handle);
        registrar.playToServer(SetErsThresholdsMessage.TYPE, codec(SetErsThresholdsMessage::encode, SetErsThresholdsMessage::decode), SetErsThresholdsMessage::handle);
        registrar.playToServer(MountCarMessage.TYPE, codec(MountCarMessage::encode, MountCarMessage::decode), MountCarMessage::handle);
        registrar.playToServer(TrackEditorPlaceMessage.TYPE, codec(TrackEditorPlaceMessage::encode, TrackEditorPlaceMessage::decode), TrackEditorPlaceMessage::handle);
        registrar.playToServer(TrackEditorUndoMessage.TYPE, codec(TrackEditorUndoMessage::encode, TrackEditorUndoMessage::decode), TrackEditorUndoMessage::handle);
        registrar.playToServer(RaceDirectorToggleRuleMessage.TYPE, codec(RaceDirectorToggleRuleMessage::encode, RaceDirectorToggleRuleMessage::decode), RaceDirectorToggleRuleMessage::handle);
        registrar.playToServer(RaceDirectorSetMinLapTicksMessage.TYPE, codec(RaceDirectorSetMinLapTicksMessage::encode, RaceDirectorSetMinLapTicksMessage::decode), RaceDirectorSetMinLapTicksMessage::handle);
        registrar.playToServer(RaceDirectorSetRaceLapLimitMessage.TYPE, codec(RaceDirectorSetRaceLapLimitMessage::encode, RaceDirectorSetRaceLapLimitMessage::decode), RaceDirectorSetRaceLapLimitMessage::handle);
        registrar.playToServer(SetLapTimingScopeMessage.TYPE, codec(SetLapTimingScopeMessage::encode, SetLapTimingScopeMessage::decode), SetLapTimingScopeMessage::handle);
        registrar.playToServer(RaceDirectorSetErsLimitMessage.TYPE, codec(RaceDirectorSetErsLimitMessage::encode, RaceDirectorSetErsLimitMessage::decode), RaceDirectorSetErsLimitMessage::handle);
        registrar.playToServer(RaceDirectorSetGlobalFlagMessage.TYPE, codec(RaceDirectorSetGlobalFlagMessage::encode, RaceDirectorSetGlobalFlagMessage::decode), RaceDirectorSetGlobalFlagMessage::handle);
        registrar.playToServer(RaceDirectorSignalControlMessage.TYPE, codec(RaceDirectorSignalControlMessage::encode, RaceDirectorSignalControlMessage::decode), RaceDirectorSignalControlMessage::handle);
        registrar.playToServer(RaceDirectorCycleConditionModifierMessage.TYPE, codec(RaceDirectorCycleConditionModifierMessage::encode, RaceDirectorCycleConditionModifierMessage::decode), RaceDirectorCycleConditionModifierMessage::handle);
        registrar.playToServer(RaceDirectorStartSessionMessage.TYPE, codec(RaceDirectorStartSessionMessage::encode, RaceDirectorStartSessionMessage::decode), RaceDirectorStartSessionMessage::handle);
        registrar.playToServer(RaceDirectorRefreshSessionMessage.TYPE, codec(RaceDirectorRefreshSessionMessage::encode, RaceDirectorRefreshSessionMessage::decode), RaceDirectorRefreshSessionMessage::handle);
        registrar.playToServer(RaceDirectorGrandPrixControlMessage.TYPE, codec(RaceDirectorGrandPrixControlMessage::encode, RaceDirectorGrandPrixControlMessage::decode), RaceDirectorGrandPrixControlMessage::handle);
        registrar.playToServer(RaceDirectorGrandPrixSetupMessage.TYPE, codec(RaceDirectorGrandPrixSetupMessage::encode, RaceDirectorGrandPrixSetupMessage::decode), RaceDirectorGrandPrixSetupMessage::handle);
        registrar.playToServer(RaceDirectorSetArchiveModeMessage.TYPE, codec(RaceDirectorSetArchiveModeMessage::encode, RaceDirectorSetArchiveModeMessage::decode), RaceDirectorSetArchiveModeMessage::handle);
        registrar.playToServer(RaceDirectorSetPageMessage.TYPE, codec(RaceDirectorSetPageMessage::encode, RaceDirectorSetPageMessage::decode), RaceDirectorSetPageMessage::handle);
        registrar.playToServer(RequestLapTelemetryMessage.TYPE, codec(RequestLapTelemetryMessage::encode, RequestLapTelemetryMessage::decode), RequestLapTelemetryMessage::handle);
        registrar.playToServer(TeamTerminalSenseCarsMessage.TYPE, codec(TeamTerminalSenseCarsMessage::encode, TeamTerminalSenseCarsMessage::decode), TeamTerminalSenseCarsMessage::handle);
        registrar.playToServer(TeamTerminalBindCarMessage.TYPE, codec(TeamTerminalBindCarMessage::encode, TeamTerminalBindCarMessage::decode), TeamTerminalBindCarMessage::handle);
        registrar.playToServer(TeamTerminalAiPushMessage.TYPE, codec(TeamTerminalAiPushMessage::encode, TeamTerminalAiPushMessage::decode), TeamTerminalAiPushMessage::handle);
        registrar.playToServer(MonitorTelemetrySubscribeMessage.TYPE, codec(MonitorTelemetrySubscribeMessage::encode, MonitorTelemetrySubscribeMessage::decode), MonitorTelemetrySubscribeMessage::handle);
        registrar.playToServer(RaceMonitorAutoDetectMapMessage.TYPE, codec(RaceMonitorAutoDetectMapMessage::encode, RaceMonitorAutoDetectMapMessage::decode), RaceMonitorAutoDetectMapMessage::handle);
        registrar.playToServer(LapRecordsRequest.TYPE, codec(LapRecordsRequest::encode, LapRecordsRequest::decode), LapRecordsRequest::handle);
        registrar.playToClient(LapRecordsResponse.TYPE, codec(LapRecordsResponse::encode, LapRecordsResponse::decode), LapRecordsResponse::handle);
        registrar.playToServer(RaceDirectorAdjustLapMessage.TYPE, codec(RaceDirectorAdjustLapMessage::encode, RaceDirectorAdjustLapMessage::decode), RaceDirectorAdjustLapMessage::handle);
        registrar.playToServer(RaceDirectorInvalidateLapMessage.TYPE, codec(RaceDirectorInvalidateLapMessage::encode, RaceDirectorInvalidateLapMessage::decode), RaceDirectorInvalidateLapMessage::handle);
        registrar.playToServer(RaceDirectorSetBoPMessage.TYPE, codec(RaceDirectorSetBoPMessage::encode, RaceDirectorSetBoPMessage::decode), RaceDirectorSetBoPMessage::handle);
        registrar.playToServer(RaceDirectorSetBoPLapsMessage.TYPE, codec(RaceDirectorSetBoPLapsMessage::encode, RaceDirectorSetBoPLapsMessage::decode), RaceDirectorSetBoPLapsMessage::handle);
        registrar.playToClient(RaceDirectorSnapshotMessage.TYPE, codec(RaceDirectorSnapshotMessage::encode, RaceDirectorSnapshotMessage::decode), RaceDirectorSnapshotMessage::handle);
        registrar.playToClient(LapTelemetryResponseMessage.TYPE, codec(LapTelemetryResponseMessage::encode, LapTelemetryResponseMessage::decode), LapTelemetryResponseMessage::handle);
        registrar.playToClient(TrackMoistureSnapshotMessage.TYPE, codec(TrackMoistureSnapshotMessage::encode, TrackMoistureSnapshotMessage::decode), TrackMoistureSnapshotMessage::handle);
        registrar.playToClient(LiveryTextureCacheMessage.TYPE, codec(LiveryTextureCacheMessage::encode, LiveryTextureCacheMessage::decode), LiveryTextureCacheMessage::handle);
        registrar.playToClient(RaceFlagUpdateMessage.TYPE, codec(RaceFlagUpdateMessage::encode, RaceFlagUpdateMessage::decode), RaceFlagUpdateMessage::handle);
        registrar.playToClient(DriveInputAckMessage.TYPE, codec(DriveInputAckMessage::encode, DriveInputAckMessage::decode), DriveInputAckMessage::handle);
        registrar.playToClient(RankingBoardMessage.TYPE, codec(RankingBoardMessage::encode, RankingBoardMessage::decode), RankingBoardMessage::handle);
        registrar.playToClient(CommandFeedbackMessage.TYPE, codec(CommandFeedbackMessage::encode, CommandFeedbackMessage::decode), CommandFeedbackMessage::handle);
        registrar.playToClient(StewardLineOverlayMessage.TYPE, codec(StewardLineOverlayMessage::encode, StewardLineOverlayMessage::decode), StewardLineOverlayMessage::handle);
        registrar.playToClient(SurveyRouteOverlayMessage.TYPE, codec(SurveyRouteOverlayMessage::encode, SurveyRouteOverlayMessage::decode), SurveyRouteOverlayMessage::handle);
        registrar.playToClient(AiRacingLineOverlayMessage.TYPE, codec(AiRacingLineOverlayMessage::encode, AiRacingLineOverlayMessage::decode), AiRacingLineOverlayMessage::handle);
        registrar.playToClient(TimingDeltaHudMessage.TYPE, codec(TimingDeltaHudMessage::encode, TimingDeltaHudMessage::decode), TimingDeltaHudMessage::handle);
        registrar.playToClient(LiveLapDeltaHudMessage.TYPE, codec(LiveLapDeltaHudMessage::encode, LiveLapDeltaHudMessage::decode), LiveLapDeltaHudMessage::handle);
        registrar.playToClient(MonitorTelemetryMessage.TYPE, codec(MonitorTelemetryMessage::encode, MonitorTelemetryMessage::decode), MonitorTelemetryMessage::handle);
        registrar.playToClient(LiveRaceTimingSnapshotMessage.TYPE, codec(LiveRaceTimingSnapshotMessage::encode, LiveRaceTimingSnapshotMessage::decode), LiveRaceTimingSnapshotMessage::handle);
        registrar.playToClient(VehiclePhysicsPresetMessage.TYPE, codec(VehiclePhysicsPresetMessage::encode, VehiclePhysicsPresetMessage::decode), VehiclePhysicsPresetMessage::handle);
    }

    public static void sendDriveInputAck(ServerPlayer player, OpenwheelCarEntity car) {
        PacketDistributor.sendToPlayer(player, new DriveInputAckMessage(
            car.getId(),
            car.getLastAcceptedInputSequence(),
            car.getX(),
            car.getY(),
            car.getZ(),
            car.getDeltaMovement().x,
            car.getDeltaMovement().y,
            car.getDeltaMovement().z,
            car.getYRot(),
            car.getYawRateRadiansPerSecond(),
            car.getSteeringAngleRadians(),
            car.getRelaxedFlLateralForce(),
            car.getRelaxedFrLateralForce(),
            car.getRelaxedRlLateralForce(),
            car.getRelaxedRrLateralForce(),
            car.getWheelAngularSpeedFl(),
            car.getWheelAngularSpeedFr(),
            car.getWheelAngularSpeedRl(),
            car.getWheelAngularSpeedRr(),
            car.getRollbackEpoch()
        ));
    }

    public static void sendLiveryTexture(ServerPlayer player, String textureId, byte[] pngBytes) {
        for (CustomPacketPayload payload : liveryPayloads(textureId, pngBytes)) PacketDistributor.sendToPlayer(player, payload);
    }

    private static List<? extends CustomPacketPayload> liveryPayloads(String id, byte[] bytes) {
        if (bytes.length <= LiveryTransfer.CHUNK_BYTES) return List.of(new LiveryTextureCacheMessage(id, bytes));
        return LiveryTransfer.split(id, bytes).stream().map(LiveryTransferPayloads.Download::new).toList();
    }

    public static void syncVisibleLiveries(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof OpenwheelCarEntity car) {
                ServerLiveryTextures.syncToPlayer(car, player);
            }
        }
    }

    private static void syncLiveryToTrackingCars(ServerLevel level, String textureId, byte[] pngBytes) {
        String safe = CarLiveryTexture.sanitize(textureId);
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof OpenwheelCarEntity car && car.getLiveryTexture().id().equals(safe)) {
                for (CustomPacketPayload payload : liveryPayloads(safe, pngBytes)) PacketDistributor.sendToPlayersTrackingEntity(car, payload);
            }
        }
    }

    public static void sendToServer(CustomPacketPayload payload) {
        if (payload instanceof UploadLiveryTextureMessage upload && upload.pngBytes.length > LiveryTransfer.CHUNK_BYTES) {
            for (LiveryTransfer.Chunk chunk : LiveryTransfer.split(upload.textureId, upload.pngBytes)) sendToServer(new LiveryTransferPayloads.Upload(chunk));
            return;
        }
        try {
            Class<?> distributor = Class.forName("net.neoforged.neoforge.client.network.ClientPacketDistributor");
            Method method = distributor.getMethod("sendToServer", CustomPacketPayload.class, CustomPacketPayload[].class);
            method.invoke(null, payload, new CustomPacketPayload[0]);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static <T extends CustomPacketPayload> StreamCodec<RegistryFriendlyByteBuf, T> codec(Encoder<T> encoder, Decoder<T> decoder) {
        return StreamCodec.of((buffer, message) -> encoder.encode(message, buffer), decoder::decode);
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> payloadType(String path) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(OpenwheelRacing.MODID, path));
    }

    @FunctionalInterface
    private interface Encoder<T> {
        void encode(T message, FriendlyByteBuf buffer);
    }

    @FunctionalInterface
    private interface Decoder<T> {
        T decode(FriendlyByteBuf buffer);
    }

    private static float sanitizePedal(float value) {
        if (!Float.isFinite(value)) {
            return 0.0f;
        }
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    private static float sanitizeSteering(float value) {
        if (!Float.isFinite(value)) {
            return 0.0f;
        }
        return Math.max(-1.0f, Math.min(1.0f, value));
    }

    private static float sanitizeSteeringAngle(float value) {
        if (!Float.isFinite(value)) {
            return 0.0f;
        }
        float mechanicalLock = (float) Math.toRadians(VehiclePhysics.PROTOTYPE_MECHANICAL_STEERING_LOCK_DEGREES);
        return Math.max(-mechanicalLock, Math.min(mechanicalLock, value));
    }

    public record TeamVaultCarsMessage(int menuId, List<CarChoice> cars) implements CustomPacketPayload {
        private static final Type<TeamVaultCarsMessage> TYPE = payloadType("team_vault_cars");

        private static void encode(TeamVaultCarsMessage message, FriendlyByteBuf buffer) {
            buffer.writeVarInt(message.menuId);
            buffer.writeVarInt(message.cars.size());
            for (CarChoice row : message.cars) {
                buffer.writeUUID(row.id());
                buffer.writeUtf(row.code(), 36);
                buffer.writeUtf(row.driver() == null ? "" : row.driver(), 64);
                buffer.writeBoolean(row.allowed());
            }
        }

        private static TeamVaultCarsMessage decode(FriendlyByteBuf buffer) {
            int menuId = buffer.readVarInt();
            int count = buffer.readVarInt();
            if (count < 0 || count > 1000) throw new IllegalArgumentException("Invalid vault car count");
            List<CarChoice> cars = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                cars.add(new CarChoice(buffer.readUUID(), buffer.readUtf(36), buffer.readUtf(64), buffer.readBoolean()));
            }
            return new TeamVaultCarsMessage(menuId, cars);
        }

        private static void handle(TeamVaultCarsMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player().containerMenu instanceof TeamVaultMenu menu && menu.containerId == message.menuId)
                    menu.setCars(message.cars);
            });
        }

        @Override
        public Type<TeamVaultCarsMessage> type() {
            return TYPE;
        }
    }

    public record TeamVaultCheckoutCarMessage(int menuId, UUID carId) implements CustomPacketPayload {
        private static final Type<TeamVaultCheckoutCarMessage> TYPE = payloadType("team_vault_checkout_car");

        private static void encode(TeamVaultCheckoutCarMessage message, FriendlyByteBuf buffer) {
            buffer.writeVarInt(message.menuId);
            buffer.writeUUID(message.carId);
        }

        private static TeamVaultCheckoutCarMessage decode(FriendlyByteBuf buffer) {
            return new TeamVaultCheckoutCarMessage(buffer.readVarInt(), buffer.readUUID());
        }

        private static void handle(TeamVaultCheckoutCarMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof TeamVaultMenu menu
                    && menu.containerId == message.menuId) menu.checkoutCar(player, message.carId);
            });
        }

        @Override
        public Type<TeamVaultCheckoutCarMessage> type() {
            return TYPE;
        }
    }

    public record TuneCarMessage(int slot, int delta) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<TuneCarMessage> TYPE = payloadType("tune_car_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(TuneCarMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.slot);
            buffer.writeInt(message.delta);
        }

        private static TuneCarMessage decode(FriendlyByteBuf buffer) {
            return new TuneCarMessage(buffer.readInt(), buffer.readInt());
        }

        private static void handle(TuneCarMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof CarAssemblyMenu menu) || !menu.allowsSetup()) {
                    return;
                }
                if (menu.queueSetupTune(message.slot, message.delta)) {
                    menu.slotsChanged(menu.getContainer());
                }
            });
        }
    }

    public record ApplyCarSetupMessage(int power, int gearing, int frontWing, int rearWing, int antiRoll, int brakeBias) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ApplyCarSetupMessage> TYPE = payloadType("apply_car_setup_message");

        static final StreamCodec<RegistryFriendlyByteBuf, ApplyCarSetupMessage> STREAM_CODEC =
            codec(ApplyCarSetupMessage::encode, ApplyCarSetupMessage::decode);

        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }

        private static void encode(ApplyCarSetupMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.power); buffer.writeInt(message.gearing);
            buffer.writeInt(message.frontWing); buffer.writeInt(message.rearWing);
            buffer.writeInt(message.antiRoll); buffer.writeInt(message.brakeBias);
        }

        private static ApplyCarSetupMessage decode(FriendlyByteBuf buffer) {
            return new ApplyCarSetupMessage(buffer.readInt(), buffer.readInt(), buffer.readInt(),
                buffer.readInt(), buffer.readInt(), buffer.readInt());
        }

        private static void handle(ApplyCarSetupMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof CarAssemblyMenu menu) || !menu.allowsSetup()) return;
                PrototypeCarSetup current = PrototypeCarItem.getSetup(menu.getOutputStack());
                PrototypeCarSetup requested = new PrototypeCarSetup(1, current.grip(), current.aero(), message.gearing,
                    message.frontWing, message.rearWing, message.antiRoll, message.brakeBias, current.brakeProfile(), current.throttleProfile());
                if (menu.queueSetup(requested)) menu.slotsChanged(menu.getContainer());
            });
        }
    }

    public record RepairCarMessage() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RepairCarMessage> TYPE = payloadType("repair_car_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RepairCarMessage message, FriendlyByteBuf buffer) {
        }

        private static RepairCarMessage decode(FriendlyByteBuf buffer) {
            return new RepairCarMessage();
        }

        private static void handle(RepairCarMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof CarAssemblyMenu menu) || !menu.allowsSetup()) {
                    return;
                }
                if (!player.getInventory().contains(new ItemStack(OWRItems.RUBBER.get()))) {
                    return;
                }
                if (menu.queueRepair()) {
                    player.getInventory().clearOrCountMatchingItems(item -> item.is(OWRItems.RUBBER.get()), 1, player.inventoryMenu.getCraftSlots());
                    menu.slotsChanged(menu.getContainer());
                }
            });
        }
    }

    public record StartPartReplacementMessage() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<StartPartReplacementMessage> TYPE = payloadType("start_part_replacement_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(StartPartReplacementMessage message, FriendlyByteBuf buffer) {
        }

        private static StartPartReplacementMessage decode(FriendlyByteBuf buffer) {
            return new StartPartReplacementMessage();
        }

        private static void handle(StartPartReplacementMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof CarPartsReplacementMenu menu)) {
                    return;
                }
                if (menu.queueReplacement()) {
                    menu.slotsChanged(menu.getContainer());
                }
            });
        }
    }

    public record CycleLiveryMessage(int delta) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<CycleLiveryMessage> TYPE = payloadType("cycle_livery_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(CycleLiveryMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.delta);
        }

        private static CycleLiveryMessage decode(FriendlyByteBuf buffer) {
            return new CycleLiveryMessage(buffer.readInt());
        }

        private static void handle(CycleLiveryMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof CarAssemblyMenu menu) || !menu.allowsLivery()) {
                    return;
                }
                if (menu.queueLiveryPreset(message.delta)) {
                    menu.slotsChanged(menu.getContainer());
                }
            });
        }
    }

    public record SetLiveryColorMessage(int channel, int color) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SetLiveryColorMessage> TYPE = payloadType("set_livery_color_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(SetLiveryColorMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.channel);
            buffer.writeInt(message.color);
        }

        private static SetLiveryColorMessage decode(FriendlyByteBuf buffer) {
            return new SetLiveryColorMessage(buffer.readInt(), buffer.readInt());
        }

        private static void handle(SetLiveryColorMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof CarAssemblyMenu menu) || !menu.allowsLivery()) {
                    return;
                }
                if (menu.queueLiveryColor(message.channel, message.color)) {
                    menu.slotsChanged(menu.getContainer());
                }
            });
        }
    }

    public record UploadLiveryTextureMessage(String textureId, byte[] pngBytes) implements CustomPacketPayload {
        private static final int MAX_BYTES = 8_388_608;
        public static final CustomPacketPayload.Type<UploadLiveryTextureMessage> TYPE = payloadType("upload_livery_texture_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(UploadLiveryTextureMessage message, FriendlyByteBuf buffer) {
            buffer.writeUtf(CarLiveryTexture.sanitize(message.textureId));
            buffer.writeByteArray(message.pngBytes);
        }

        private static UploadLiveryTextureMessage decode(FriendlyByteBuf buffer) {
            return new UploadLiveryTextureMessage(buffer.readUtf(80), buffer.readByteArray(MAX_BYTES));
        }

        private static void handle(UploadLiveryTextureMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof CarAssemblyMenu menu) || !menu.allowsLivery()) {
                    return;
                }
                try {
                    ServerLiveryTextures.save(player.level().getServer(), message.textureId, message.pngBytes);
                } catch (java.io.IOException ignored) {
                }
            });
        }
    }

    public record SetLiveryTextureMessage(String textureId) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SetLiveryTextureMessage> TYPE = payloadType("set_livery_texture_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(SetLiveryTextureMessage message, FriendlyByteBuf buffer) {
            buffer.writeUtf(CarLiveryTexture.sanitize(message.textureId));
        }

        private static SetLiveryTextureMessage decode(FriendlyByteBuf buffer) {
            return new SetLiveryTextureMessage(buffer.readUtf(80));
        }

        private static void handle(SetLiveryTextureMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof CarAssemblyMenu menu) || !menu.allowsLivery()) {
                    return;
                }
                if (menu.queueLiveryTexture(message.textureId)) {
                    if (player.level() instanceof ServerLevel serverLevel) {
                        byte[] pngBytes = ServerLiveryTextures.read(serverLevel.getServer(), message.textureId);
                        if (pngBytes.length > 0) {
                            syncLiveryToTrackingCars(serverLevel, message.textureId, pngBytes);
                        }
                    }
                    menu.slotsChanged(menu.getContainer());
                }
            });
        }
    }

    public record ShiftMessage(int direction, boolean automatic) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ShiftMessage> TYPE = payloadType("shift_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(ShiftMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.direction);
            buffer.writeBoolean(message.automatic);
        }

        private static ShiftMessage decode(FriendlyByteBuf buffer) {
            return new ShiftMessage(buffer.readInt(), buffer.readBoolean());
        }

        private static void handle(ShiftMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.getVehicle() instanceof OpenwheelCarEntity car)) {
                    return;
                }
                if (message.automatic && (TechnicalRulesNetwork.customAssist(player.getUUID())
                        || !OWRRaceControlState.get(player.level()).isAutoShiftingAllowed())) {
                    return;
                }
                if (message.direction > 0) {
                    car.shiftUp();
                } else {
                    car.shiftDown();
                }
            });
        }
    }

    public record ExitCarMessage() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ExitCarMessage> TYPE = payloadType("exit_car_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(ExitCarMessage message, FriendlyByteBuf buffer) {
        }

        private static ExitCarMessage decode(FriendlyByteBuf buffer) {
            return new ExitCarMessage();
        }

        private static void handle(ExitCarMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player != null) {
                    player.stopRiding();
                }
            });
        }
    }

    public record DriveInputMessage(int sequence, float keyboardThrottle, float keyboardBrake, float wheelThrottle, float wheelBrake, float steeringAngleRadians,
            float lowSpeedSteeringRate, float highSpeedSteeringRate, float lowSpeedCenteringRate, float highSpeedCenteringRate,
            float lowSpeedSteeringGain, float highSpeedSteeringGain, float speedResponseCurve,
            float tractionControlStrength, float tractionControlEnvelope, float absEnvelope,
            float brakingYawAdjustment, float neutralYawAdjustment, float throttleYawAdjustment,
            float stabilityAssistStrength, boolean keyboardSteeringSource, int motionEpoch, boolean throttleOverride) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<DriveInputMessage> TYPE = payloadType("drive_input_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(DriveInputMessage message, FriendlyByteBuf buffer) {
            buffer.writeVarInt(message.sequence);
            buffer.writeFloat(message.keyboardThrottle);
            buffer.writeFloat(message.keyboardBrake);
            buffer.writeFloat(message.wheelThrottle);
            buffer.writeFloat(message.wheelBrake);
            buffer.writeFloat(message.steeringAngleRadians);
            buffer.writeFloat(message.lowSpeedSteeringRate);
            buffer.writeFloat(message.highSpeedSteeringRate);
            buffer.writeFloat(message.lowSpeedCenteringRate);
            buffer.writeFloat(message.highSpeedCenteringRate);
            buffer.writeFloat(message.lowSpeedSteeringGain);
            buffer.writeFloat(message.highSpeedSteeringGain);
            buffer.writeFloat(message.speedResponseCurve);
            buffer.writeFloat(message.tractionControlStrength);
            buffer.writeFloat(message.tractionControlEnvelope);
            buffer.writeFloat(message.absEnvelope);
            buffer.writeFloat(message.brakingYawAdjustment);
            buffer.writeFloat(message.neutralYawAdjustment);
            buffer.writeFloat(message.throttleYawAdjustment);
            buffer.writeFloat(message.stabilityAssistStrength);
            buffer.writeBoolean(message.keyboardSteeringSource);
            buffer.writeInt(message.motionEpoch);
            buffer.writeBoolean(message.throttleOverride);
        }

        private static DriveInputMessage decode(FriendlyByteBuf buffer) {
            return new DriveInputMessage(
                buffer.readVarInt(),
                buffer.readFloat(), buffer.readFloat(),
                buffer.readFloat(), buffer.readFloat(),
                buffer.readFloat(),
                buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                buffer.readBoolean(), buffer.readInt(), buffer.readBoolean());
        }

        private static void handle(DriveInputMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.getVehicle() instanceof OpenwheelCarEntity car)) {
                    return;
                }
                if (!car.acceptsRollbackEpoch(message.motionEpoch)) return;
                if (TechnicalRulesNetwork.customAssist(player.getUUID())) {
                    if (car.getControllingPassenger() == player
                            && AssistProgram.isDigitalCommand(message.keyboardThrottle, message.keyboardBrake,
                                message.steeringAngleRadians, message.keyboardSteeringSource, message.throttleOverride)
                            && message.wheelThrottle == 0 && message.wheelBrake == 0) {
                        car.applyDriveInput(message.sequence, message.keyboardThrottle, message.keyboardBrake,
                            message.steeringAngleRadians, false, false);
                    }
                    return;
                }
                float keyboardThrottle = sanitizePedal(message.keyboardThrottle);
                float keyboardBrake = sanitizePedal(message.keyboardBrake);
                float throttle = keyboardThrottle;
                float brake = keyboardBrake;
                boolean wheelAllowed = OWRRaceControlState.get(player.level()).isWheelInputAllowed();
                if (wheelAllowed) {
                    float wheelThrottle = sanitizePedal(message.wheelThrottle);
                    float wheelBrake = sanitizePedal(message.wheelBrake);
                    throttle = Math.max(keyboardThrottle, wheelThrottle);
                    brake = Math.max(keyboardBrake, wheelBrake);
                }
                boolean keyboardSource = wheelAllowed ? message.keyboardSteeringSource : true;
                float steeringAngle = !wheelAllowed && !message.keyboardSteeringSource
                    ? 0.0f
                    : sanitizeSteeringAngle(message.steeringAngleRadians);
                car.applyDriveInput(message.sequence, throttle, brake, steeringAngle, keyboardSource, message.throttleOverride);
                car.setKeyboardSteeringTuning(message.lowSpeedSteeringRate, message.highSpeedSteeringRate, message.lowSpeedCenteringRate, message.highSpeedCenteringRate,
                    message.lowSpeedSteeringGain, message.highSpeedSteeringGain, message.speedResponseCurve);
                car.setTractionControlStrength(message.tractionControlStrength);
                car.setAssistGripEnvelopes(message.tractionControlEnvelope, message.absEnvelope);
                car.setYawAdjustments(message.brakingYawAdjustment, message.neutralYawAdjustment, message.throttleYawAdjustment);
                car.setKeyboardStabilityAssistStrength(message.stabilityAssistStrength);
            });
        }
    }

    public record ToggleAbsMessage() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ToggleAbsMessage> TYPE = payloadType("toggle_abs_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(ToggleAbsMessage message, FriendlyByteBuf buffer) {
        }

        private static ToggleAbsMessage decode(FriendlyByteBuf buffer) {
            return new ToggleAbsMessage();
        }

        private static void handle(ToggleAbsMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.getVehicle() instanceof OpenwheelCarEntity car)) {
                    return;
                }
                if (!TechnicalRulesNetwork.customAssist(player.getUUID())) car.toggleAbs();
            });
        }
    }

    public record ToggleTractionControlMessage() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ToggleTractionControlMessage> TYPE = payloadType("toggle_traction_control_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(ToggleTractionControlMessage message, FriendlyByteBuf buffer) {
        }

        private static ToggleTractionControlMessage decode(FriendlyByteBuf buffer) {
            return new ToggleTractionControlMessage();
        }

        private static void handle(ToggleTractionControlMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.getVehicle() instanceof OpenwheelCarEntity car)) {
                    return;
                }
                if (!TechnicalRulesNetwork.customAssist(player.getUUID())) car.toggleTractionControl();
            });
        }
    }

    public record ToggleDrsMessage() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ToggleDrsMessage> TYPE = payloadType("toggle_drs_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(ToggleDrsMessage message, FriendlyByteBuf buffer) {
        }

        private static ToggleDrsMessage decode(FriendlyByteBuf buffer) {
            return new ToggleDrsMessage();
        }

        private static void handle(ToggleDrsMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.getVehicle() instanceof OpenwheelCarEntity car)) {
                    return;
                }
                car.toggleDrs();
            });
        }
    }

    public record CycleErsModeMessage(int direction) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<CycleErsModeMessage> TYPE = payloadType("cycle_ers_mode_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(CycleErsModeMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.direction);
        }

        private static CycleErsModeMessage decode(FriendlyByteBuf buffer) {
            return new CycleErsModeMessage(buffer.readInt());
        }

        private static void handle(CycleErsModeMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.getVehicle() instanceof OpenwheelCarEntity car)) {
                    return;
                }
                car.cycleErsMode(message.direction);
            });
        }
    }

    public record SetErsModeMessage(int mode) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SetErsModeMessage> TYPE = payloadType("set_ers_mode_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(SetErsModeMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.mode);
        }

        private static SetErsModeMessage decode(FriendlyByteBuf buffer) {
            return new SetErsModeMessage(buffer.readInt());
        }

        private static void handle(SetErsModeMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.getVehicle() instanceof OpenwheelCarEntity car)) {
                    return;
                }
                if (message.mode < OpenwheelCarEntity.ERS_MODE_HARVEST || message.mode > OpenwheelCarEntity.ERS_MODE_ATTACK) {
                    return;
                }
                car.setErsMode(message.mode);
            });
        }
    }

    public record AdjustCockpitControlMessage(int carId, OpenwheelCarEntity.CockpitControl control, int direction)
            implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<AdjustCockpitControlMessage> TYPE = payloadType("adjust_cockpit_control");

        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }

        private static void encode(AdjustCockpitControlMessage message, FriendlyByteBuf buffer) {
            buffer.writeVarInt(message.carId);
            buffer.writeEnum(message.control);
            buffer.writeByte(message.direction);
        }

        private static AdjustCockpitControlMessage decode(FriendlyByteBuf buffer) {
            return new AdjustCockpitControlMessage(buffer.readVarInt(),
                buffer.readEnum(OpenwheelCarEntity.CockpitControl.class), buffer.readByte());
        }

        private static void handle(AdjustCockpitControlMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)
                        || !(player.getVehicle() instanceof OpenwheelCarEntity car)
                        || car.getId() != message.carId || car.getControllingPassenger() != player
                        || car.isDrivingSuspended() || !car.hasActiveElectronics() || Math.abs(message.direction) != 1) {
                    return;
                }
                int before = car.cockpitControlValue(message.control);
                int applied = car.adjustCockpitControl(message.control, message.direction);
                boolean atLimit = before == applied;
                String indicator = atLimit ? "■" : applied > before ? "▲" : "▼";
                ChatFormatting color = switch (message.control) {
                    case BRAKE_PRESSURE -> ChatFormatting.GOLD;
                    case BRAKE_BIAS -> ChatFormatting.AQUA;
                    case STEERING_RATIO -> ChatFormatting.LIGHT_PURPLE;
                };
                String label = "message.openwheelracing.cockpit."
                    + message.control.name().toLowerCase(java.util.Locale.ROOT);
                player.displayClientMessage(Component.translatable(label, indicator, applied).withStyle(color), true);
                float basePitch = switch (message.control) {
                    case BRAKE_PRESSURE -> 0.72f;
                    case BRAKE_BIAS -> 1.08f;
                    case STEERING_RATIO -> 1.55f;
                };
                float pitch = atLimit ? basePitch : basePitch * (applied > before ? 1.10f : 0.90f);
                player.connection.send(new ClientboundSoundPacket(OWRSoundEvents.DRS_BEEP, SoundSource.PLAYERS,
                    player.getX(), player.getY(), player.getZ(), atLimit ? 0.4f : 0.85f, pitch, player.getRandom().nextLong()));
            });
        }
    }

    public record SetDriverSteeringProfileMessage(int carId, long steering, int trailBrakingPercent) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SetDriverSteeringProfileMessage> TYPE = payloadType("driver_steering_profile");
        static final StreamCodec<RegistryFriendlyByteBuf, SetDriverSteeringProfileMessage> STREAM_CODEC = codec(
            (message, buffer) -> {
                buffer.writeVarInt(message.carId);
                buffer.writeLong(message.steering);
                buffer.writeVarInt(message.trailBrakingPercent);
            }, buffer -> new SetDriverSteeringProfileMessage(buffer.readVarInt(), buffer.readLong(), buffer.readVarInt()));

        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }

        private static void handle(SetDriverSteeringProfileMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player && player.getVehicle() instanceof OpenwheelCarEntity car
                        && car.getId() == message.carId && car.getControllingPassenger() == player) {
                    car.setDriverSteeringProfile(message.steering);
                    car.setDriverTrailBraking(message.trailBrakingPercent);
                }
            });
        }
    }

    public record SetDriverPedalProfilesMessage(int carId, long brake, long throttle) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SetDriverPedalProfilesMessage> TYPE = payloadType("driver_pedal_profiles");
        static final StreamCodec<RegistryFriendlyByteBuf, SetDriverPedalProfilesMessage> STREAM_CODEC = codec(
            (message, buffer) -> {
                buffer.writeVarInt(message.carId);
                buffer.writeLong(message.brake);
                buffer.writeLong(message.throttle);
            }, buffer -> new SetDriverPedalProfilesMessage(buffer.readVarInt(), buffer.readLong(), buffer.readLong()));

        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }

        private static void handle(SetDriverPedalProfilesMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player && player.getVehicle() instanceof OpenwheelCarEntity car
                        && car.getId() == message.carId && car.getControllingPassenger() == player) {
                    car.setDriverPedalProfiles(message.brake, message.throttle);
                }
            });
        }
    }

    public record SetErsThresholdsMessage(int balancedClipStartKmh, int balancedClipEndKmh, int harvestNegativeStartKmh, int harvestNegativeFullKmh,
            int balancedStartPowerKw, int balancedEndPowerKw, int harvestStartPowerKw, int harvestEndPowerKw, double capacityMj,
            int licoSpeedThresholdKmh, double licoSteeringThresholdDegrees, double licoLateralGThreshold, int licoHarvestPowerKw, int licoBalancedPowerKw, int licoAttackPowerKw) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SetErsThresholdsMessage> TYPE = payloadType("set_ers_thresholds_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(SetErsThresholdsMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.balancedClipStartKmh);
            buffer.writeInt(message.balancedClipEndKmh);
            buffer.writeInt(message.harvestNegativeStartKmh);
            buffer.writeInt(message.harvestNegativeFullKmh);
            buffer.writeInt(message.balancedStartPowerKw);
            buffer.writeInt(message.balancedEndPowerKw);
            buffer.writeInt(message.harvestStartPowerKw);
            buffer.writeInt(message.harvestEndPowerKw);
            buffer.writeDouble(message.capacityMj);
            buffer.writeInt(message.licoSpeedThresholdKmh);
            buffer.writeDouble(message.licoSteeringThresholdDegrees);
            buffer.writeDouble(message.licoLateralGThreshold);
            buffer.writeInt(message.licoHarvestPowerKw);
            buffer.writeInt(message.licoBalancedPowerKw);
            buffer.writeInt(message.licoAttackPowerKw);
        }

        private static SetErsThresholdsMessage decode(FriendlyByteBuf buffer) {
            return new SetErsThresholdsMessage(
                buffer.readInt(),
                buffer.readInt(),
                buffer.readInt(),
                buffer.readInt(),
                buffer.readInt(),
                buffer.readInt(),
                buffer.readInt(),
                buffer.readInt(),
                buffer.readDouble(),
                buffer.readInt(),
                buffer.readDouble(),
                buffer.readDouble(),
                buffer.readInt(),
                buffer.readInt(),
                buffer.readInt()
            );
        }

        private static void handle(SetErsThresholdsMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.getVehicle() instanceof OpenwheelCarEntity car) || !car.hasActiveElectronics()) {
                    return;
                }
                OWRRaceControlState raceControl = OWRRaceControlState.get(player.level());
                car.setErsTuning(
                    message.balancedClipStartKmh,
                    message.balancedClipEndKmh,
                    message.harvestNegativeStartKmh,
                    message.harvestNegativeFullKmh,
                    Math.min(message.balancedStartPowerKw, raceControl.getMaxBalancedDeployKw()),
                    Math.min(message.balancedEndPowerKw, raceControl.getMaxBalancedDeployKw()),
                    -Math.min(Math.abs(message.harvestStartPowerKw), raceControl.getMaxHarvestNegativeKw()),
                    -Math.min(Math.abs(message.harvestEndPowerKw), raceControl.getMaxHarvestNegativeKw()),
                    Math.min(message.capacityMj, raceControl.getMaxErsCapacityMj()) * 1_000_000.0,
                    raceControl.getMaxAttackDeployKw(),
                    message.licoSpeedThresholdKmh,
                    message.licoSteeringThresholdDegrees,
                    message.licoLateralGThreshold,
                    -Math.min(Math.abs(message.licoHarvestPowerKw), raceControl.getMaxHarvestNegativeKw()),
                    -Math.min(Math.abs(message.licoBalancedPowerKw), raceControl.getMaxHarvestNegativeKw()),
                    -Math.min(Math.abs(message.licoAttackPowerKw), raceControl.getMaxHarvestNegativeKw())
                );
            });
        }
    }

    public record MountCarMessage() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<MountCarMessage> TYPE = payloadType("mount_car_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(MountCarMessage message, FriendlyByteBuf buffer) {
        }

        private static MountCarMessage decode(FriendlyByteBuf buffer) {
            return new MountCarMessage();
        }

        private static void handle(MountCarMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || player.getVehicle() != null) {
                    return;
                }

                Vec3 eye = player.getEyePosition();
                Vec3 look = player.getLookAngle();
                Vec3 reach = eye.add(look.scale(5.0));
                AABB search = player.getBoundingBox().inflate(5.0);

                OpenwheelCarEntity best = null;
                double bestDistance = Double.MAX_VALUE;
                for (Entity entity : player.level().getEntities(player, search, e -> e instanceof OpenwheelCarEntity && e.getPassengers().isEmpty())) {
                    AABB box = entity.getBoundingBox().inflate(0.35);
                    if (box.clip(eye, reach).isPresent()) {
                        double distance = entity.distanceToSqr(player);
                        if (distance < bestDistance) {
                            bestDistance = distance;
                            best = (OpenwheelCarEntity) entity;
                        }
                    }
                }

                if (best != null && player.startRiding(best)) {
                    best.prepareForDriver(player);
                }
            });
        }
    }

    public record TrackEditorPlaceMessage(TrackEditorOperation operation) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<TrackEditorPlaceMessage> TYPE = payloadType("track_editor_place_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(TrackEditorPlaceMessage message, FriendlyByteBuf buffer) {
            buffer.writeEnum(message.operation.mode());
            buffer.writeEnum(message.operation.material());
            buffer.writeVarInt(message.operation.width());
            buffer.writeEnum(message.operation.facing());
            buffer.writeEnum(message.operation.preset());
            buffer.writeEnum(message.operation.runoffMaterial());
            buffer.writeBoolean(message.operation.fullSurface());
            buffer.writeVarInt(message.operation.clearHeight());
            buffer.writeVarInt(message.operation.points().size());
            for (BlockPos point : message.operation.points()) {
                buffer.writeBlockPos(point);
            }
        }

        private static TrackEditorPlaceMessage decode(FriendlyByteBuf buffer) {
            TrackEditorMode mode = buffer.readEnum(TrackEditorMode.class);
            TrackEditorMaterial material = buffer.readEnum(TrackEditorMaterial.class);
            int width = buffer.readVarInt();
            Direction facing = buffer.readEnum(Direction.class);
            TrackEditorPreset preset = buffer.readEnum(TrackEditorPreset.class);
            TrackEditorMaterial runoffMaterial = buffer.readEnum(TrackEditorMaterial.class);
            boolean fullSurface = buffer.readBoolean();
            int clearHeight = buffer.readVarInt();
            int declaredSize = buffer.readVarInt();
            int size = Math.min(declaredSize, TrackEditorOperation.MAX_POINTS);
            java.util.List<BlockPos> points = new java.util.ArrayList<>(size);
            for (int i = 0; i < declaredSize; i++) {
                BlockPos point = buffer.readBlockPos();
                if (i < size) {
                    points.add(point);
                }
            }
            return new TrackEditorPlaceMessage(new TrackEditorOperation(mode, material, width, points, facing, preset, runoffMaterial, fullSurface, clearHeight));
        }

        private static void handle(TrackEditorPlaceMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player != null) {
                    TrackEditorPlacementService.PlacementResult result = TrackEditorPlacementService.place(player, message.operation());
                    if (result != TrackEditorPlacementService.PlacementResult.PLACED) {
                        player.displayClientMessage(Component.translatable("message.openwheelracing.track_editor.place_failed." + result.name().toLowerCase(java.util.Locale.ROOT)), true);
                    }
                }
            });
        }
    }

    public record TrackEditorUndoMessage() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<TrackEditorUndoMessage> TYPE = payloadType("track_editor_undo_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(TrackEditorUndoMessage message, FriendlyByteBuf buffer) {
        }

        private static TrackEditorUndoMessage decode(FriendlyByteBuf buffer) {
            return new TrackEditorUndoMessage();
        }

        private static void handle(TrackEditorUndoMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player != null) {
                    TrackEditorUndoStore.undo(player);
                }
            });
        }
    }

    public static void sendLiveRaceTiming(ServerPlayer player, LiveRaceTimingSnapshot snapshot) {
        PacketDistributor.sendToPlayer(player, new LiveRaceTimingSnapshotMessage(snapshot));
    }

    public static void broadcastLiveRaceTiming(ServerLevel level, LiveRaceTimingSnapshot snapshot) {
        LiveRaceTimingSnapshotMessage message = new LiveRaceTimingSnapshotMessage(snapshot);
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level().dimension().equals(level.dimension())) {
                PacketDistributor.sendToPlayer(player, message);
            }
        }
    }

    public static void sendRaceDirectorSnapshot(ServerPlayer player, RaceDirectorSnapshot snapshot) {
        PacketDistributor.sendToPlayer(player, new RaceDirectorSnapshotMessage(snapshot));
    }

    public static void sendTrackMoistureSnapshot(ServerPlayer player, com.openwheelracing.content.race.TrackMoistureSnapshot snapshot) {
        PacketDistributor.sendToPlayer(player, new TrackMoistureSnapshotMessage(snapshot));
    }

    public static void sendCommandFeedback(ServerPlayer player, String message) {
        PacketDistributor.sendToPlayer(player, new CommandFeedbackMessage(message));
    }

    public static void sendVehiclePhysicsPreset(ServerPlayer player) {
        VehiclePhysicsPreset preset = VehiclePhysicsPresetState.get(
            ((ServerLevel) player.level()).getServer()).preset();
        PacketDistributor.sendToPlayer(player, new VehiclePhysicsPresetMessage(preset.ordinal()));
    }

    public static void broadcastVehiclePhysicsPreset(net.minecraft.server.MinecraftServer server) {
        VehiclePhysicsPresetMessage message = new VehiclePhysicsPresetMessage(
            VehiclePhysicsPresetState.get(server).preset().ordinal());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(player, message);
            TechnicalRulesNetwork.begin(player);
        }
    }

    public static void sendStewardLineOverlay(ServerPlayer player, boolean visible, TrackDefinition track, int revision) {
        UUID trackId = track == null ? new UUID(0L, 0L) : track.trackId();
        String trackName = track == null ? "" : track.name();
        List<TrackDefinition.StewardLine> lines = track == null ? List.of() : track.stewardLines();
        TrackDefinition.StartFinishLine startFinish = track == null ? null : track.startFinish().orElse(null);
        PacketDistributor.sendToPlayer(player, new StewardLineOverlayMessage(visible, trackId, trackName, revision, lines, startFinish));
    }

    public static void sendAiRacingLineOverlay(ServerPlayer player, boolean visible, String dimensionId, UUID trackId, String source,
                                                List<AiRacingLineStrip> strips) {
        PacketDistributor.sendToPlayer(player, new AiRacingLineOverlayMessage(visible, dimensionId, trackId, source, strips));
    }

    public static void sendSurveyRouteOverlay(ServerPlayer player, boolean visible, String dimensionId, UUID trackId, String trackName, boolean recording, SurveyRoute route) {
        PacketDistributor.sendToPlayer(player, new SurveyRouteOverlayMessage(visible, dimensionId, trackId, trackName, recording,
            route == null ? List.of() : route.rawSamples(), route == null ? List.of() : route.nodes(), route == null ? 0.0 : route.length(), route == null ? 2.0 : route.spacing()));
    }

    public static void sendMonitorTelemetry(ServerPlayer viewer, int carEntityId, UUID driverId, LapProfileCollector.Latest latest, float carSpeedKmh, double routeLength, boolean profileUpdate, OWRLapProfiles.BestLapProfile best) {
        int[] bestSpeeds = best == null ? new int[0] : best.speedCmps();
        PacketDistributor.sendToPlayer(viewer, new MonitorTelemetryMessage(carEntityId, driverId, latest.active(), latest.status().ordinal(), latest.elapsedMillis(),
            (float) latest.routeDistance(), carSpeedKmh, (float) routeLength, best == null ? 0.0f : (float) best.spacing(), profileUpdate, bestSpeeds));
    }

    public static void sendLiveLapDelta(ServerPlayer player, int carEntityId, LapProfileCollector.Latest latest, OWRLapProfiles.BestLapProfile best,
            int referenceMillis, int deltaMillis, long serverGameTime, List<SectorPerformance> sectors) {
        PacketDistributor.sendToPlayer(player, new LiveLapDeltaHudMessage(carEntityId, latest.active(), best != null, latest.status().ordinal(), latest.elapsedMillis(),
            (float) latest.routeDistance(), best == null ? 0 : best.lapMillis(), referenceMillis, deltaMillis, serverGameTime, sectors));
    }

    public static void sendTimingDeltaReset(ServerPlayer player, int segmentCount) {
        PacketDistributor.sendToPlayer(player, new TimingDeltaHudMessage(true, segmentCount, List.of(), "", -1, 0, 0));
    }

    public static void sendTimingDeltaUpdate(ServerPlayer player, int segmentCount, List<Integer> statuses, String label, int segmentIndex, int cumulativeDeltaMillis, int miniDeltaMillis) {
        PacketDistributor.sendToPlayer(player, new TimingDeltaHudMessage(false, segmentCount, statuses, label, segmentIndex, cumulativeDeltaMillis, miniDeltaMillis));
    }

    public static void sendRaceFlag(ServerPlayer player, ServerLevel level, boolean announce) {
        PacketDistributor.sendToPlayer(player, new RaceFlagUpdateMessage(OWRRaceControlState.get(level).getGlobalFlag().ordinal(), announce,
            OWRRaceControlState.get(level).getDriverSignal(player.getUUID()).ordinal()));
    }

    public static void broadcastRaceFlag(ServerLevel level, RaceFlagMode flag, boolean announce) {
        OWRRaceControlState state = OWRRaceControlState.get(level);
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level().dimension().equals(level.dimension())) {
                PacketDistributor.sendToPlayer(player, new RaceFlagUpdateMessage(flag.ordinal(), announce, state.getDriverSignal(player.getUUID()).ordinal()));
            }
        }
    }

    public static void sendRankingBoard(ServerPlayer player, ServerLevel level) {
        OWRLapRecords records = OWRLapRecords.get(level);
        LapTimingScope scope = LapTimingPreferences.get(player.getUUID());
        PacketDistributor.sendToPlayer(player, rankingBoard(records, scope, usesGpLapTimeLeaderboard(level)));
    }

    public static void broadcastRankingBoard(net.minecraft.server.MinecraftServer server, net.minecraft.server.level.ServerLevel level) {
        OWRLapRecords records = OWRLapRecords.get(level);
        for (net.minecraft.server.level.ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.level().dimension().equals(level.dimension())) {
                PacketDistributor.sendToPlayer(p, rankingBoard(records, LapTimingPreferences.get(p.getUUID()), usesGpLapTimeLeaderboard(level)));
            }
        }
    }

    private static RankingBoardMessage rankingBoard(OWRLapRecords records, LapTimingScope scope, boolean forceSession) {
        return !forceSession && scope == LapTimingScope.ALL_TIME
            ? new RankingBoardMessage("ALL TIME", records.getPlayerBestLapsSorted())
            : new RankingBoardMessage("(" + records.getActiveSessionId() + ")", records.getActiveSessionBestLapsSorted());
    }

    private static boolean usesGpLapTimeLeaderboard(ServerLevel level) {
        return LiveRaceTimingService.latestSnapshot(level)
            .filter(snapshot -> !snapshot.weekendName().isBlank())
            .map(snapshot -> snapshot.sessionType().equals("PRACTICE") || snapshot.sessionType().equals("QUALIFYING"))
            .orElse(false);
    }

    public record LiveRaceTimingSnapshotMessage(LiveRaceTimingSnapshot snapshot) implements CustomPacketPayload {
        private static final int MAX_ROWS = 32;
        private static final int MAX_CHANGES = 32;
        public static final CustomPacketPayload.Type<LiveRaceTimingSnapshotMessage> TYPE = payloadType("live_race_timing_snapshot_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(LiveRaceTimingSnapshotMessage message, FriendlyByteBuf buffer) {
            LiveRaceTimingSnapshot snapshot = message.snapshot();
            buffer.writeBoolean(snapshot.active());
            buffer.writeUtf(snapshot.suspensionReason(), 80);
            buffer.writeLong(snapshot.sessionId());
            buffer.writeUtf(snapshot.sessionName(), 80);
            buffer.writeUtf(snapshot.weekendName(), 80);
            buffer.writeUtf(snapshot.sessionType(), 24);
            buffer.writeUUID(snapshot.trackId());
            buffer.writeUUID(snapshot.routeId());
            buffer.writeLong(snapshot.revision());
            buffer.writeLong(snapshot.serverTick());
            buffer.writeDouble(snapshot.routeLengthMeters());
            buffer.writeVarInt(snapshot.lapLimit());
            buffer.writeLong(snapshot.remainingRaceTicks());
            List<RaceTimingRow> rows = snapshot.rows().stream().limit(MAX_ROWS).toList();
            buffer.writeVarInt(rows.size());
            for (RaceTimingRow row : rows) {
                encodeTimingRow(buffer, row);
            }
            List<RacePositionChange> changes = snapshot.recentPositionChanges().stream().skip(Math.max(0, snapshot.recentPositionChanges().size() - MAX_CHANGES)).toList();
            buffer.writeVarInt(changes.size());
            for (RacePositionChange change : changes) {
                encodePositionChange(buffer, change);
            }
        }

        private static LiveRaceTimingSnapshotMessage decode(FriendlyByteBuf buffer) {
            boolean active = buffer.readBoolean();
            String reason = buffer.readUtf(80);
            long sessionId = buffer.readLong();
            String sessionName = buffer.readUtf(80);
            String weekendName = buffer.readUtf(80);
            String sessionType = buffer.readUtf(24);
            UUID trackId = buffer.readUUID();
            UUID routeId = buffer.readUUID();
            long revision = buffer.readLong();
            long serverTick = buffer.readLong();
            double routeLength = buffer.readDouble();
            int lapLimit = buffer.readVarInt();
            long remainingRaceTicks = buffer.readLong();
            int rowCount = boundedCount(buffer.readVarInt(), MAX_ROWS, "live timing rows");
            List<RaceTimingRow> rows = new java.util.ArrayList<>(rowCount);
            for (int index = 0; index < rowCount; index++) {
                rows.add(decodeTimingRow(buffer));
            }
            int changeCount = boundedCount(buffer.readVarInt(), MAX_CHANGES, "live timing position changes");
            List<RacePositionChange> changes = new java.util.ArrayList<>(changeCount);
            for (int index = 0; index < changeCount; index++) {
                changes.add(decodePositionChange(buffer));
            }
            return new LiveRaceTimingSnapshotMessage(new LiveRaceTimingSnapshot(active, reason, sessionId, sessionName,
                weekendName, sessionType, trackId, routeId,
                revision, serverTick, routeLength, rows, changes, lapLimit, remainingRaceTicks));
        }

        private static void handle(LiveRaceTimingSnapshotMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyLiveRaceTimingSnapshot(message.snapshot()));
        }
    }

    private static int boundedCount(int count, int maximum, String label) {
        if (count < 0 || count > maximum) {
            throw new IllegalArgumentException(label + " count " + count + " exceeds " + maximum);
        }
        return count;
    }

    private static void encodeTimingRow(FriendlyByteBuf buffer, RaceTimingRow row) {
        buffer.writeVarInt(row.position());
        encodeParticipantKey(buffer, row.participant());
        buffer.writeUtf(row.displayName(), 40);
        buffer.writeVarInt(row.entityId());
        buffer.writeVarInt(row.completedLaps());
        buffer.writeDouble(row.routeDistanceMeters());
        buffer.writeDouble(row.absoluteProgressMeters());
        buffer.writeByte(row.confidence().ordinal());
        encodeGap(buffer, row.gapToLeader());
        encodeGap(buffer, row.intervalAhead());
        buffer.writeInt(row.positionChange());
        SectorPerformance.encode(row.sectors(), buffer);
    }

    private static RaceTimingRow decodeTimingRow(FriendlyByteBuf buffer) {
        int position = buffer.readVarInt();
        RaceParticipantKey participant = decodeParticipantKey(buffer);
        String name = buffer.readUtf(40);
        int entityId = buffer.readVarInt();
        int laps = buffer.readVarInt();
        double routeDistance = buffer.readDouble();
        double absoluteProgress = buffer.readDouble();
        RaceProgressConfidence confidence = enumValue(RaceProgressConfidence.values(), buffer.readUnsignedByte(), RaceProgressConfidence.STALE);
        RaceGap gap = decodeGap(buffer);
        RaceGap interval = decodeGap(buffer);
        return new RaceTimingRow(position, participant, name, entityId, laps, routeDistance, absoluteProgress, confidence, gap, interval, buffer.readInt(), SectorPerformance.decode(buffer));
    }

    private static void encodePositionChange(FriendlyByteBuf buffer, RacePositionChange change) {
        encodeParticipantKey(buffer, change.participant());
        buffer.writeUtf(change.displayName(), 40);
        buffer.writeVarInt(change.oldPosition());
        buffer.writeVarInt(change.newPosition());
        buffer.writeVarInt(change.completedLaps());
        buffer.writeDouble(change.routeDistanceMeters());
        buffer.writeLong(change.serverTick());
    }

    private static RacePositionChange decodePositionChange(FriendlyByteBuf buffer) {
        return new RacePositionChange(decodeParticipantKey(buffer), buffer.readUtf(40), buffer.readVarInt(), buffer.readVarInt(),
            buffer.readVarInt(), buffer.readDouble(), buffer.readLong());
    }

    private static void encodeParticipantKey(FriendlyByteBuf buffer, RaceParticipantKey key) {
        buffer.writeUUID(key.id());
        buffer.writeByte(key.kind().ordinal());
    }

    private static RaceParticipantKey decodeParticipantKey(FriendlyByteBuf buffer) {
        UUID id = buffer.readUUID();
        RaceParticipantKind kind = enumValue(RaceParticipantKind.values(), buffer.readUnsignedByte(), RaceParticipantKind.PLAYER);
        return new RaceParticipantKey(id, kind);
    }

    public static void encodeGap(FriendlyByteBuf buffer, RaceGap gap) {
        buffer.writeByte(gap.type().ordinal());
        buffer.writeLong(gap.millis());
        buffer.writeVarInt(gap.laps());
    }

    public static RaceGap decodeGap(FriendlyByteBuf buffer) {
        RaceGap.Type type = enumValue(RaceGap.Type.values(), buffer.readUnsignedByte(), RaceGap.Type.UNAVAILABLE);
        return new RaceGap(type, buffer.readLong(), buffer.readVarInt());
    }

    private static <T> T enumValue(T[] values, int ordinal, T fallback) {
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : fallback;
    }

    public record RaceDirectorSnapshotMessage(RaceDirectorSnapshot snapshot) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorSnapshotMessage> TYPE = payloadType("race_director_snapshot_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceDirectorSnapshotMessage message, FriendlyByteBuf buffer) {
            RaceDirectorSnapshot snapshot = message.snapshot;
            buffer.writeBoolean(snapshot.checkpointCheckEnabled());
            buffer.writeBoolean(snapshot.offTrackCheckEnabled());
            buffer.writeBoolean(snapshot.autoShiftingAllowed());
            buffer.writeInt(snapshot.minimumValidLapTicks());
            buffer.writeVarInt(snapshot.raceLapLimit());
            buffer.writeInt(snapshot.page());
            buffer.writeInt(snapshot.maxPage());
            buffer.writeInt(snapshot.raceControlRevision());
            buffer.writeInt(snapshot.lapRecordsRevision());
            buffer.writeInt(snapshot.maxErsCapacityMj());
            buffer.writeInt(snapshot.maxBalancedDeployKw());
            buffer.writeInt(snapshot.maxAttackDeployKw());
            buffer.writeInt(snapshot.maxHarvestNegativeKw());
            buffer.writeInt(snapshot.globalFlag().ordinal());
            buffer.writeDouble(snapshot.carDamageModifier());
            buffer.writeDouble(snapshot.tyreWearModifier());
            buffer.writeLong(snapshot.activeSessionId());
            buffer.writeUtf(snapshot.activeSessionName());
            buffer.writeBoolean(snapshot.archiveMode());
            buffer.writeInt(snapshot.leftTeamCarId());
            buffer.writeInt(snapshot.rightTeamCarId());
            TrackMapSnapshot.encode(snapshot.trackMap(), buffer);
            buffer.writeBoolean(snapshot.trackMapScanRunning());
            buffer.writeVarInt(snapshot.trackMapScanScannedChunks());
            buffer.writeVarInt(snapshot.trackMapScanTotalChunks());
            buffer.writeVarInt(snapshot.trackMapScanDetectedCells());
            com.openwheelracing.content.race.TrackMoistureSnapshot.encode(snapshot.trackMoisture(), buffer);
            buffer.writeVarInt(snapshot.laps().size());
            for (RaceDirectorLapRow row : snapshot.laps()) {
                RaceDirectorLapRow.encode(row, buffer);
            }
            buffer.writeVarInt(snapshot.teamCars().size());
            for (TeamCarRow row : snapshot.teamCars()) {
                TeamCarRow.encode(row, buffer);
            }
            buffer.writeVarInt(snapshot.pendingPitPenalties().size());
            for (com.openwheelracing.content.race.PitLanePenaltyRow row : snapshot.pendingPitPenalties()) {
                com.openwheelracing.content.race.PitLanePenaltyRow.encode(row, buffer);
            }
            snapshot.grandPrixWeekend().encode(buffer);
            buffer.writeVarInt(snapshot.bopSelectedLaps());
            buffer.writeVarInt(snapshot.bopDrivers().size());
            for (BoPDriverRow row : snapshot.bopDrivers()) {
                buffer.writeUUID(row.driverId());
                buffer.writeUtf(row.driverName(), 40);
                buffer.writeInt(row.averageLapMillis());
                buffer.writeVarInt(row.sampleLaps());
                buffer.writeInt(row.bestLapMillis());
                buffer.writeUtf(row.bestLapSessionName(), 40);
                buffer.writeByte(row.weightPercent());
                buffer.writeByte(row.powerPercent());
                buffer.writeInt(row.estimatedLapMillis());
            }
        }

        private static RaceDirectorSnapshotMessage decode(FriendlyByteBuf buffer) {
            boolean checkpointCheckEnabled = buffer.readBoolean();
            boolean offTrackCheckEnabled = buffer.readBoolean();
            boolean autoShiftingAllowed = buffer.readBoolean();
            int minimumValidLapTicks = buffer.readInt();
            int raceLapLimit = buffer.readVarInt();
            int page = buffer.readInt();
            int maxPage = buffer.readInt();
            int raceControlRevision = buffer.readInt();
            int lapRecordsRevision = buffer.readInt();
            int maxErsCapacityMj = buffer.readInt();
            int maxBalancedDeployKw = buffer.readInt();
            int maxAttackDeployKw = buffer.readInt();
            int maxHarvestNegativeKw = buffer.readInt();
            RaceFlagMode globalFlag = RaceFlagMode.fromOrdinal(buffer.readInt());
            double carDamageModifier = buffer.readDouble();
            double tyreWearModifier = buffer.readDouble();
            long activeSessionId = buffer.readLong();
            String activeSessionName = buffer.readUtf();
            boolean archiveMode = buffer.readBoolean();
            int leftTeamCarId = buffer.readInt();
            int rightTeamCarId = buffer.readInt();
            TrackMapSnapshot trackMap = TrackMapSnapshot.decode(buffer);
            boolean trackMapScanRunning = buffer.readBoolean();
            int trackMapScanScannedChunks = buffer.readVarInt();
            int trackMapScanTotalChunks = buffer.readVarInt();
            int trackMapScanDetectedCells = buffer.readVarInt();
            com.openwheelracing.content.race.TrackMoistureSnapshot trackMoisture = com.openwheelracing.content.race.TrackMoistureSnapshot.decode(buffer);
            int lapCount = buffer.readVarInt();
            java.util.ArrayList<RaceDirectorLapRow> laps = new java.util.ArrayList<>(lapCount);
            for (int index = 0; index < lapCount; index++) {
                laps.add(RaceDirectorLapRow.decode(buffer));
            }
            int carCount = buffer.readVarInt();
            java.util.ArrayList<TeamCarRow> teamCars = new java.util.ArrayList<>(carCount);
            for (int index = 0; index < carCount; index++) {
                teamCars.add(TeamCarRow.decode(buffer));
            }
            int penaltyCount = buffer.readVarInt();
            java.util.ArrayList<com.openwheelracing.content.race.PitLanePenaltyRow> penalties = new java.util.ArrayList<>(penaltyCount);
            for (int index = 0; index < penaltyCount; index++) {
                penalties.add(com.openwheelracing.content.race.PitLanePenaltyRow.decode(buffer));
            }
            com.openwheelracing.content.race.weekend.GrandPrixWeekendInfo grandPrixWeekend =
                com.openwheelracing.content.race.weekend.GrandPrixWeekendInfo.decode(buffer);
            int bopSelectedLaps = buffer.readVarInt();
            int bopCount = buffer.readVarInt();
            java.util.ArrayList<BoPDriverRow> bopDrivers = new java.util.ArrayList<>(bopCount);
            for (int index = 0; index < bopCount; index++) {
                bopDrivers.add(new BoPDriverRow(buffer.readUUID(), buffer.readUtf(40), buffer.readInt(), buffer.readVarInt(),
                    buffer.readInt(), buffer.readUtf(40), buffer.readByte(), buffer.readByte(), buffer.readInt()));
            }
            return new RaceDirectorSnapshotMessage(new RaceDirectorSnapshot(checkpointCheckEnabled, offTrackCheckEnabled, autoShiftingAllowed,
                minimumValidLapTicks, raceLapLimit, page, maxPage, raceControlRevision, lapRecordsRevision, maxErsCapacityMj,
                maxBalancedDeployKw, maxAttackDeployKw, maxHarvestNegativeKw, globalFlag, carDamageModifier, tyreWearModifier,
                activeSessionId, activeSessionName, archiveMode, leftTeamCarId, rightTeamCarId, trackMap, trackMapScanRunning,
                trackMapScanScannedChunks, trackMapScanTotalChunks, trackMapScanDetectedCells, trackMoisture, laps, teamCars,
                penalties, grandPrixWeekend, bopSelectedLaps, bopDrivers));
        }

        private static void handle(RaceDirectorSnapshotMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyRaceDirectorSnapshot(message.snapshot));
        }
    }

    public record TrackMoistureSnapshotMessage(com.openwheelracing.content.race.TrackMoistureSnapshot snapshot) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<TrackMoistureSnapshotMessage> TYPE = payloadType("track_moisture_snapshot_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(TrackMoistureSnapshotMessage message, FriendlyByteBuf buffer) {
            com.openwheelracing.content.race.TrackMoistureSnapshot.encode(message.snapshot, buffer);
        }

        private static TrackMoistureSnapshotMessage decode(FriendlyByteBuf buffer) {
            return new TrackMoistureSnapshotMessage(com.openwheelracing.content.race.TrackMoistureSnapshot.decode(buffer));
        }

        private static void handle(TrackMoistureSnapshotMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyTrackMoistureSnapshot(message.snapshot));
        }
    }

    public record LiveryTextureCacheMessage(String textureId, byte[] pngBytes) implements CustomPacketPayload {
        private static final int MAX_BYTES = 8_388_608;
        public static final CustomPacketPayload.Type<LiveryTextureCacheMessage> TYPE = payloadType("livery_texture_cache_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(LiveryTextureCacheMessage message, FriendlyByteBuf buffer) {
            buffer.writeUtf(CarLiveryTexture.sanitize(message.textureId));
            buffer.writeByteArray(message.pngBytes);
        }

        private static LiveryTextureCacheMessage decode(FriendlyByteBuf buffer) {
            return new LiveryTextureCacheMessage(buffer.readUtf(80), buffer.readByteArray(MAX_BYTES));
        }

        private static void handle(LiveryTextureCacheMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyLiveryTextureCache(message));
        }
    }

    public record RaceFlagUpdateMessage(int flag, boolean announce, int driverSignal) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceFlagUpdateMessage> TYPE = payloadType("race_flag_update_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceFlagUpdateMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.flag);
            buffer.writeBoolean(message.announce);
            buffer.writeVarInt(message.driverSignal);
        }

        private static RaceFlagUpdateMessage decode(FriendlyByteBuf buffer) {
            return new RaceFlagUpdateMessage(buffer.readInt(), buffer.readBoolean(), buffer.readVarInt());
        }

        private static void handle(RaceFlagUpdateMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyRaceFlagUpdate(message));
        }
    }

    public record DriveInputAckMessage(int entityId, int ackedInputSequence, double x, double y, double z,
            double deltaX, double deltaY, double deltaZ, float yaw, double yawRate, double steeringAngle,
            double relaxedFlLatForce, double relaxedFrLatForce, double relaxedRlLatForce, double relaxedRrLatForce,
            double wheelAngularSpeedFl, double wheelAngularSpeedFr, double wheelAngularSpeedRl, double wheelAngularSpeedRr,
            int motionEpoch) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<DriveInputAckMessage> TYPE = payloadType("drive_input_ack_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(DriveInputAckMessage message, FriendlyByteBuf buffer) {
            buffer.writeVarInt(message.entityId);
            buffer.writeVarInt(message.ackedInputSequence);
            buffer.writeDouble(message.x);
            buffer.writeDouble(message.y);
            buffer.writeDouble(message.z);
            buffer.writeDouble(message.deltaX);
            buffer.writeDouble(message.deltaY);
            buffer.writeDouble(message.deltaZ);
            buffer.writeFloat(message.yaw);
            buffer.writeDouble(message.yawRate);
            buffer.writeDouble(message.steeringAngle);
            buffer.writeDouble(message.relaxedFlLatForce);
            buffer.writeDouble(message.relaxedFrLatForce);
            buffer.writeDouble(message.relaxedRlLatForce);
            buffer.writeDouble(message.relaxedRrLatForce);
            buffer.writeDouble(message.wheelAngularSpeedFl);
            buffer.writeDouble(message.wheelAngularSpeedFr);
            buffer.writeDouble(message.wheelAngularSpeedRl);
            buffer.writeDouble(message.wheelAngularSpeedRr);
            buffer.writeInt(message.motionEpoch);
        }

        private static DriveInputAckMessage decode(FriendlyByteBuf buffer) {
            return new DriveInputAckMessage(buffer.readVarInt(), buffer.readVarInt(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readFloat(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(), buffer.readInt());
        }

        private static void handle(DriveInputAckMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyDriveInputAck(message));
        }
    }

    public record RaceDirectorToggleRuleMessage(int rule) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorToggleRuleMessage> TYPE = payloadType("race_director_toggle_rule_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static final int CHECKPOINTS = 0;
        public static final int OFF_TRACK = 1;
        public static final int AUTO_SHIFTING = 2;

        private static void encode(RaceDirectorToggleRuleMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.rule);
        }

        private static RaceDirectorToggleRuleMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorToggleRuleMessage(buffer.readInt());
        }

        private static void handle(RaceDirectorToggleRuleMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                OWRRaceControlState state = OWRRaceControlState.get(player.level());
                if (message.rule == CHECKPOINTS) {
                    state.toggleCheckpointCheck();
                } else if (message.rule == OFF_TRACK) {
                    state.toggleOffTrackCheck();
                } else if (message.rule == AUTO_SHIFTING) {
                    state.toggleAutoShiftingAllowed();
                }
            });
        }
    }

    public record RaceDirectorSetMinLapTicksMessage(int ticks) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorSetMinLapTicksMessage> TYPE = payloadType("race_director_set_min_lap_ticks_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceDirectorSetMinLapTicksMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.ticks);
        }

        private static RaceDirectorSetMinLapTicksMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorSetMinLapTicksMessage(buffer.readInt());
        }

        private static void handle(RaceDirectorSetMinLapTicksMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                OWRRaceControlState.get(player.level()).setMinimumValidLapTicks(message.ticks);
            });
        }
    }

    public record SetLapTimingScopeMessage(int scope) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SetLapTimingScopeMessage> TYPE = payloadType("set_lap_timing_scope_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(SetLapTimingScopeMessage message, FriendlyByteBuf buffer) {
            buffer.writeByte(message.scope);
        }

        private static SetLapTimingScopeMessage decode(FriendlyByteBuf buffer) {
            return new SetLapTimingScopeMessage(buffer.readUnsignedByte());
        }

        private static void handle(SetLapTimingScopeMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) {
                    return;
                }
                LapTimingPreferences.set(player.getUUID(), LapTimingScope.fromOrdinal(message.scope));
                sendRankingBoard(player, level);
                if (player.getVehicle() instanceof OpenwheelCarEntity car) {
                    car.syncPlayerBestLap(player);
                }
            });
        }
    }

    public record RaceDirectorSetRaceLapLimitMessage(int laps) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorSetRaceLapLimitMessage> TYPE = payloadType("race_director_set_race_lap_limit_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceDirectorSetRaceLapLimitMessage message, FriendlyByteBuf buffer) {
            buffer.writeVarInt(message.laps);
        }

        private static RaceDirectorSetRaceLapLimitMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorSetRaceLapLimitMessage(buffer.readVarInt());
        }

        private static void handle(RaceDirectorSetRaceLapLimitMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                OWRRaceControlState.get(player.level()).setRaceLapLimit(message.laps);
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    public record RaceDirectorSetErsLimitMessage(int limit, int delta) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorSetErsLimitMessage> TYPE = payloadType("race_director_set_ers_limit_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static final int CAPACITY = 0;
        public static final int BALANCED_DEPLOY = 1;
        public static final int ATTACK_DEPLOY = 2;
        public static final int HARVEST_NEGATIVE = 3;

        private static void encode(RaceDirectorSetErsLimitMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.limit);
            buffer.writeInt(message.delta);
        }

        private static RaceDirectorSetErsLimitMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorSetErsLimitMessage(buffer.readInt(), buffer.readInt());
        }

        private static void handle(RaceDirectorSetErsLimitMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                OWRRaceControlState state = OWRRaceControlState.get(player.level());
                switch (message.limit) {
                    case CAPACITY -> state.setMaxErsCapacityMj(state.getMaxErsCapacityMj() + message.delta);
                    case BALANCED_DEPLOY -> state.setMaxBalancedDeployKw(state.getMaxBalancedDeployKw() + message.delta);
                    case ATTACK_DEPLOY -> state.setMaxAttackDeployKw(state.getMaxAttackDeployKw() + message.delta);
                    case HARVEST_NEGATIVE -> state.setMaxHarvestNegativeKw(state.getMaxHarvestNegativeKw() + message.delta);
                    default -> {
                    }
                }
                if (player.getVehicle() instanceof OpenwheelCarEntity car) {
                    car.applyErsLimits(state.getMaxErsCapacityMj(), state.getMaxBalancedDeployKw(), state.getMaxAttackDeployKw(), state.getMaxHarvestNegativeKw());
                }
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    public record RaceDirectorSetGlobalFlagMessage(int flag) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorSetGlobalFlagMessage> TYPE = payloadType("race_director_set_global_flag_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceDirectorSetGlobalFlagMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.flag);
        }

        private static RaceDirectorSetGlobalFlagMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorSetGlobalFlagMessage(buffer.readInt());
        }

        private static void handle(RaceDirectorSetGlobalFlagMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                OWRRaceControlState state = OWRRaceControlState.get(player.level());
                RaceFlagMode requested = RaceFlagMode.fromOrdinal(message.flag);
                RaceFlagMode next = state.getManualGlobalFlag() == requested ? RaceFlagMode.GREEN : requested;
                state.clearSectorSignals();
                state.setGlobalFlag(next);
                if (player.level() instanceof ServerLevel serverLevel) {
                    broadcastRaceFlag(serverLevel, state.getGlobalFlag(), true);
                }
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    public record RaceDirectorSignalControlMessage(int action, int first, int second) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorSignalControlMessage> TYPE = payloadType("race_director_signal_control_message");
        public static final int START_PHASE = 0, AUTO_FLAGGING = 1, SECTOR_FLAG = 2, PIT_SIGNAL = 3, DRIVER_FLAG = 4;
        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
        private static void encode(RaceDirectorSignalControlMessage message, FriendlyByteBuf buffer) { buffer.writeVarInt(message.action); buffer.writeVarInt(message.first); buffer.writeVarInt(message.second); }
        private static RaceDirectorSignalControlMessage decode(FriendlyByteBuf buffer) { return new RaceDirectorSignalControlMessage(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt()); }
        private static void handle(RaceDirectorSignalControlMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) return;
                OWRRaceControlState state = OWRRaceControlState.get(player.level());
                switch (message.action) {
                    case START_PHASE -> {
                        if (player.level() instanceof ServerLevel gpLevel) {
                            var gp = com.openwheelracing.content.race.weekend.GrandPrixWeekendService.gridWeekend(gpLevel);
                            if (gp.isPresent()) {
                                String action = message.first == 1 ? "countdown" : message.first == 6 ? "start" : "";
                                if (!action.isEmpty()) {
                                    gpLevel.getServer().getCommands().performPrefixedCommand(
                                        player.createCommandSourceStack().withPermission(LevelBasedPermissionSet.MODERATOR),
                                        "owr gp control " + StringArgumentType.escapeIfRequired(gp.get().name()) + " " + action);
                                }
                                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
                                return;
                            }
                        }
                        state.setStartPhase(message.first);
                        if (message.first == 1 && player.level() instanceof ServerLevel level) {
                            com.openwheelracing.content.race.RaceAutoFlagService.requestStart(level);
                        }
                    }
                    case AUTO_FLAGGING -> state.setAutoFlagging(message.first < 0 ? !state.isAutoFlagging() : message.first != 0);
                    case SECTOR_FLAG -> state.setSectorSignal(message.first, -1, com.openwheelracing.content.race.RaceSignal.fromOrdinal(message.second));
                    case PIT_SIGNAL -> state.setPitSignal(com.openwheelracing.content.race.PitLightMode.fromOrdinal(message.first), com.openwheelracing.content.race.RaceSignal.fromOrdinal(message.second));
                    case DRIVER_FLAG -> {
                        net.minecraft.world.entity.Entity entity = player.level().getEntity(message.first);
                        if (entity instanceof OpenwheelCarEntity car) {
                            java.util.UUID driver = car.getBasicAiIdentity().map(com.openwheelracing.content.ai.BasicAiDriverIdentity::driverId)
                                .orElseGet(() -> car.getFirstPassenger() == null ? null : car.getFirstPassenger().getUUID());
                            state.setDriverSignal(driver, com.openwheelracing.content.race.RaceSignal.fromOrdinal(message.second));
                            if (car.getControllingPassenger() instanceof ServerPlayer target) sendRaceFlag(target, target.level(), false);
                        }
                    }
                    default -> { return; }
                }
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    public record RaceDirectorCycleConditionModifierMessage(int modifier, int delta) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorCycleConditionModifierMessage> TYPE = payloadType("race_director_cycle_condition_modifier_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static final int CAR_DAMAGE = 0;
        public static final int TYRE_WEAR = 1;

        private static void encode(RaceDirectorCycleConditionModifierMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.modifier);
            buffer.writeInt(message.delta);
        }

        private static RaceDirectorCycleConditionModifierMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorCycleConditionModifierMessage(buffer.readInt(), buffer.readInt());
        }

        private static void handle(RaceDirectorCycleConditionModifierMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                OWRRaceControlState state = OWRRaceControlState.get(player.level());
                if (message.modifier == CAR_DAMAGE) {
                    state.cycleCarDamageModifier(message.delta);
                } else if (message.modifier == TYRE_WEAR) {
                    state.cycleTyreWearModifier(message.delta);
                }
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    public record RaceDirectorStartSessionMessage(String sessionName, int lapLimit) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorStartSessionMessage> TYPE = payloadType("race_director_start_session_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceDirectorStartSessionMessage message, FriendlyByteBuf buffer) {
            buffer.writeUtf(message.sessionName, 80);
            buffer.writeVarInt(message.lapLimit);
        }

        private static RaceDirectorStartSessionMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorStartSessionMessage(buffer.readUtf(80), buffer.readVarInt());
        }

        private static void handle(RaceDirectorStartSessionMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                menu.setArchiveMode(false);
                menu.setPage(0);
                OWRLapRecords records = OWRLapRecords.get(player.level());
                records.startNewSession(message.sessionName);
                if (player.level() instanceof ServerLevel serverLevel) {
                    com.openwheelracing.content.race.weekend.GrandPrixWeekendService.resetCarTiming(serverLevel);
                    int lapLimit = Math.clamp(message.lapLimit, 0, OWRRaceControlState.MAX_RACE_LAP_LIMIT);
                    OWRRaceControlState.get(serverLevel).setRaceLapLimit(lapLimit);
                    LiveRaceTimingService.start(serverLevel, records.getActiveSessionId(), records.getActiveSessionName(), lapLimit);
                }
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
                if (player.level() instanceof ServerLevel serverLevel) {
                    broadcastRankingBoard(serverLevel.getServer(), serverLevel);
                }
            });
        }
    }

    public record RaceDirectorGrandPrixControlMessage(String eventName, String action, int restartGraceSeconds) implements CustomPacketPayload {
        public RaceDirectorGrandPrixControlMessage(String eventName, String action) {
            this(eventName, action, 60);
        }
        public static final CustomPacketPayload.Type<RaceDirectorGrandPrixControlMessage> TYPE = payloadType("race_director_grand_prix_control_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceDirectorGrandPrixControlMessage message, FriendlyByteBuf buffer) {
            buffer.writeUtf(message.eventName, 80);
            buffer.writeUtf(message.action, 24);
            buffer.writeVarInt(message.restartGraceSeconds);
        }

        private static RaceDirectorGrandPrixControlMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorGrandPrixControlMessage(buffer.readUtf(80), buffer.readUtf(24), buffer.readVarInt());
        }

        private static void handle(RaceDirectorGrandPrixControlMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                String action = message.action.toLowerCase(java.util.Locale.ROOT);
                if (!java.util.Set.of("advance", "stage", "countdown", "start", "suspend", "resume", "restart", "finish",
                    "provisional", "official", "complete").contains(action)) {
                    return;
                }
                if (action.equals("restart") && (message.restartGraceSeconds < 0 || message.restartGraceSeconds > 3600)) return;
                String command = "owr gp control " + StringArgumentType.escapeIfRequired(message.eventName) + " " + action
                    + (action.equals("restart") ? " " + message.restartGraceSeconds : "");
                player.level().getServer().getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(LevelBasedPermissionSet.MODERATOR), command);
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    /** Bounded setup request; the existing Brigadier commands remain the single validation and persistence path. */
    public record RaceDirectorGrandPrixSetupMessage(String operation, List<String> arguments) implements CustomPacketPayload {
        private static final int MAX_ARGUMENTS = 10;
        public static final CustomPacketPayload.Type<RaceDirectorGrandPrixSetupMessage> TYPE = payloadType("race_director_grand_prix_setup_message");

        public RaceDirectorGrandPrixSetupMessage {
            operation = operation == null ? "" : operation;
            arguments = List.copyOf(arguments == null ? List.of() : arguments);
        }

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceDirectorGrandPrixSetupMessage message, FriendlyByteBuf buffer) {
            buffer.writeUtf(message.operation, 24);
            buffer.writeVarInt(Math.min(message.arguments.size(), MAX_ARGUMENTS));
            message.arguments.stream().limit(MAX_ARGUMENTS).forEach(argument -> buffer.writeUtf(argument, 80));
        }

        private static RaceDirectorGrandPrixSetupMessage decode(FriendlyByteBuf buffer) {
            String operation = buffer.readUtf(24);
            int count = buffer.readVarInt();
            if (count < 0 || count > MAX_ARGUMENTS) {
                throw new IllegalArgumentException("GP setup argument count exceeds " + MAX_ARGUMENTS);
            }
            java.util.ArrayList<String> arguments = new java.util.ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                arguments.add(buffer.readUtf(80));
            }
            return new RaceDirectorGrandPrixSetupMessage(operation, arguments);
        }

        private static void handle(RaceDirectorGrandPrixSetupMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                String operation = message.operation.toLowerCase(java.util.Locale.ROOT);
                if (operation.equals("register")) operation = "register_saved";
                if (operation.equals("unregister")) operation = "unregister_ai";
                String command = setupCommand(operation, message.arguments);
                if (command == null) {
                    return;
                }
                player.level().getServer().getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(LevelBasedPermissionSet.MODERATOR), command);
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }

        private static String setupCommand(String operation, List<String> args) {
            try {
                int expectedArguments = switch (operation) {
                    case "create", "delete", "open" -> 1;
                    case "remove", "unregister", "unregister_ai" -> 2;
                    case "move", "register_saved", "register_ai" -> 3;
                    case "add" -> 10;
                    default -> -1;
                };
                if (args.size() != expectedArguments) return null;
                return switch (operation) {
                    case "create" -> "owr gp create " + quote(args.get(0));
                    case "delete" -> "owr gp delete " + quote(args.get(0));
                    case "open" -> "owr gp open " + quote(args.get(0));
                    case "remove" -> "owr gp remove " + quote(args.get(0)) + " " + integer(args.get(1));
                    case "move" -> "owr gp move " + quote(args.get(0)) + " "
                        + integer(args.get(1)) + " " + integer(args.get(2));
                    case "register_saved", "register_ai" -> "owr gp " + operation + " " + quote(args.get(0)) + " "
                        + quote(args.get(1)) + " " + quote(args.get(2));
                    case "unregister", "unregister_ai" -> "owr gp " + operation + " " + quote(args.get(0)) + " " + quote(args.get(1));
                    case "add" -> "owr gp add " + quote(args.get(0)) + " " + word(args.get(1))
                        + " " + word(args.get(2)) + " " + quote(args.get(3)) + " " + integer(args.get(4))
                        + " " + integer(args.get(5)) + " " + integer(args.get(6)) + " " + integer(args.get(7))
                        + " " + integer(args.get(8)) + " " + word(args.get(9));
                    default -> null;
                };
            } catch (IllegalArgumentException exception) {
                return null;
            }
        }

        private static String quote(String value) {
            return StringArgumentType.escapeIfRequired(value);
        }

        private static String integer(String value) {
            return Integer.toString(Integer.parseInt(value));
        }

        private static String word(String value) {
            if (!value.matches("[a-zA-Z_]+")) throw new IllegalArgumentException("Not a command word");
            return value;
        }
    }

    public record RaceDirectorRefreshSessionMessage() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorRefreshSessionMessage> TYPE = payloadType("race_director_refresh_session_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceDirectorRefreshSessionMessage message, FriendlyByteBuf buffer) {
        }

        private static RaceDirectorRefreshSessionMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorRefreshSessionMessage();
        }

        private static void handle(RaceDirectorRefreshSessionMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    public record RaceDirectorSetArchiveModeMessage(boolean archiveMode) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorSetArchiveModeMessage> TYPE = payloadType("race_director_set_archive_mode_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceDirectorSetArchiveModeMessage message, FriendlyByteBuf buffer) {
            buffer.writeBoolean(message.archiveMode);
        }

        private static RaceDirectorSetArchiveModeMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorSetArchiveModeMessage(buffer.readBoolean());
        }

        private static void handle(RaceDirectorSetArchiveModeMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                menu.setArchiveMode(message.archiveMode);
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    public record RaceDirectorSetPageMessage(int page) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorSetPageMessage> TYPE = payloadType("race_director_set_page_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceDirectorSetPageMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.page);
        }

        private static RaceDirectorSetPageMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorSetPageMessage(buffer.readInt());
        }

        private static void handle(RaceDirectorSetPageMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                menu.setPage(message.page);
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    public record RequestLapTelemetryMessage(long lapId) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RequestLapTelemetryMessage> TYPE = payloadType("request_lap_telemetry_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RequestLapTelemetryMessage message, FriendlyByteBuf buffer) {
            buffer.writeLong(message.lapId());
        }

        private static RequestLapTelemetryMessage decode(FriendlyByteBuf buffer) {
            return new RequestLapTelemetryMessage(buffer.readLong());
        }

        private static void handle(RequestLapTelemetryMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                // Telemetry is read-only Race Director data; viewing it must not require
                // the separate permission to change race controls.
                if (!(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.showsBoard()
                    || message.lapId() <= 0L) {
                    PacketDistributor.sendToPlayer(player, new LapTelemetryResponseMessage(null, "message.openwheelracing.lap_telemetry.open_race_director"));
                    return;
                }
                if (!menu.allowLapTelemetryRequest(player.level().getGameTime())) {
                    PacketDistributor.sendToPlayer(player, new LapTelemetryResponseMessage(null, "message.openwheelracing.lap_telemetry.wait_before_retry"));
                    return;
                }
                OWRLapRecords records = OWRLapRecords.get((ServerLevel) player.level());
                records.getLap(message.lapId()).ifPresentOrElse(lap ->
                    LapTelemetryStore.load(((ServerLevel) player.level()).getServer(), lap, result ->
                        PacketDistributor.sendToPlayer(player, new LapTelemetryResponseMessage(result.orElse(null),
                            result.isPresent() ? "" : "message.openwheelracing.lap_telemetry.file_unreadable"))),
                    () -> PacketDistributor.sendToPlayer(player, new LapTelemetryResponseMessage(null,
                        "message.openwheelracing.lap_telemetry.record_missing")));
            });
        }
    }

    public record LapTelemetryResponseMessage(LapTelemetryData data, String status) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<LapTelemetryResponseMessage> TYPE = payloadType("lap_telemetry_response_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(LapTelemetryResponseMessage message, FriendlyByteBuf buffer) {
            buffer.writeBoolean(message.data() != null);
            if (message.data() != null) LapTelemetryData.encode(message.data(), buffer);
            buffer.writeUtf(message.status() == null ? "" : message.status(), 256);
        }

        private static LapTelemetryResponseMessage decode(FriendlyByteBuf buffer) {
            LapTelemetryData data = buffer.readBoolean() ? LapTelemetryData.decode(buffer) : null;
            return new LapTelemetryResponseMessage(data, buffer.readUtf(256));
        }

        private static void handle(LapTelemetryResponseMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyLapTelemetry(message.data(), message.status()));
        }
    }

    public record TeamTerminalSenseCarsMessage() implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<TeamTerminalSenseCarsMessage> TYPE = payloadType("team_terminal_sense_cars_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(TeamTerminalSenseCarsMessage message, FriendlyByteBuf buffer) {
        }

        private static TeamTerminalSenseCarsMessage decode(FriendlyByteBuf buffer) {
            return new TeamTerminalSenseCarsMessage();
        }

        private static void handle(TeamTerminalSenseCarsMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.showsTeamTerminal()) {
                    return;
                }
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    public record TeamTerminalBindCarMessage(int side, int entityId) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<TeamTerminalBindCarMessage> TYPE = payloadType("team_terminal_bind_car_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(TeamTerminalBindCarMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.side);
            buffer.writeInt(message.entityId);
        }

        private static TeamTerminalBindCarMessage decode(FriendlyByteBuf buffer) {
            return new TeamTerminalBindCarMessage(buffer.readInt(), buffer.readInt());
        }

        private static void handle(TeamTerminalBindCarMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.showsTeamTerminal()) {
                    return;
                }
                menu.bindTeamCar(message.side, message.entityId);
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    public record TeamTerminalAiPushMessage(int entityId) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<TeamTerminalAiPushMessage> TYPE = payloadType("team_terminal_ai_push_message");
        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
        private static void encode(TeamTerminalAiPushMessage message, FriendlyByteBuf buffer) { buffer.writeInt(message.entityId); }
        private static TeamTerminalAiPushMessage decode(FriendlyByteBuf buffer) { return new TeamTerminalAiPushMessage(buffer.readInt()); }
        private static void handle(TeamTerminalAiPushMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.showsTeamTerminal()) return;
                if (player.level().getEntity(message.entityId) instanceof OpenwheelCarEntity car && car.isBasicAiOwned()) {
                    boolean changed = com.openwheelracing.content.ai.BasicAiFleetManager.requestPush(car);
                    sendCommandFeedback(player, changed
                        ? "command.openwheelracing.ai.push_accepted"
                        : "command.openwheelracing.ai.push_at_limit");
                    sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
                }
            });
        }
    }

    public record MonitorTelemetrySubscribeMessage(int containerId, int carEntityId) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<MonitorTelemetrySubscribeMessage> TYPE = payloadType("monitor_telemetry_subscribe_message");
        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
        private static void encode(MonitorTelemetrySubscribeMessage message, FriendlyByteBuf buffer) { buffer.writeVarInt(message.containerId); buffer.writeInt(message.carEntityId); }
        private static MonitorTelemetrySubscribeMessage decode(FriendlyByteBuf buffer) { return new MonitorTelemetrySubscribeMessage(buffer.readVarInt(), buffer.readInt()); }
        private static void handle(MonitorTelemetrySubscribeMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof RaceDirectorMenu menu && menu.containerId == message.containerId
                        && menu.getMonitorType() != com.openwheelracing.content.block.entity.RaceMonitorType.BOARD) {
                    menu.setTelemetryCarId(message.carEntityId);
                }
            });
        }
    }

    public record RaceMonitorAutoDetectMapMessage(int radiusBlocks) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceMonitorAutoDetectMapMessage> TYPE = payloadType("race_monitor_auto_detect_map_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RaceMonitorAutoDetectMapMessage message, FriendlyByteBuf buffer) {
            buffer.writeVarInt(message.radiusBlocks);
        }

        private static RaceMonitorAutoDetectMapMessage decode(FriendlyByteBuf buffer) {
            return new RaceMonitorAutoDetectMapMessage(buffer.readVarInt());
        }

        private static void handle(RaceMonitorAutoDetectMapMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || (!menu.showsTeamTerminal() && !menu.showsBoard())) {
                    return;
                }
                int radius = Math.max(TrackMapAutoDetector.MIN_RADIUS_BLOCKS, Math.min(TrackMapAutoDetector.MAX_RADIUS_BLOCKS, message.radiusBlocks));
                menu.autoDetectTrackMap(player.level(), radius);
                sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
            });
        }
    }

    public record LapRecordsRequest(int requestId, String player, String session, String min, String max,
                                    String after, String before, int sort, boolean descending, int page, int pageSize,
                                    long actionLapId, int action) implements CustomPacketPayload {
        public static final Type<LapRecordsRequest> TYPE = payloadType("lap_records_request");
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        private static void encode(LapRecordsRequest m, FriendlyByteBuf b) {
            b.writeInt(m.requestId); b.writeUtf(m.player, 128); b.writeUtf(m.session, 32);
            b.writeUtf(m.min, 32); b.writeUtf(m.max, 32); b.writeUtf(m.after, 64); b.writeUtf(m.before, 64);
            b.writeInt(m.sort); b.writeBoolean(m.descending); b.writeInt(m.page); b.writeInt(m.pageSize);
            b.writeLong(m.actionLapId); b.writeInt(m.action);
        }
        private static LapRecordsRequest decode(FriendlyByteBuf b) {
            return new LapRecordsRequest(b.readInt(), b.readUtf(128), b.readUtf(32), b.readUtf(32), b.readUtf(32),
                b.readUtf(64), b.readUtf(64), b.readInt(), b.readBoolean(), b.readInt(), b.readInt(), b.readLong(), b.readInt());
        }
        private static void handle(LapRecordsRequest m, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.containerMenu instanceof RaceDirectorMenu menu)) return;
                OWRLapRecords records = OWRLapRecords.get(player.level());
                try {
                    var query = new com.openwheelracing.content.race.LapRecordQuery(m.player, m.session, m.min, m.max,
                        m.after, m.before, m.sort, m.descending, m.page, m.pageSize);
                    query.apply(records.allLaps().stream().map(RaceDirectorLapRow::fromRecord).toList()); // Validate filters before applying a row action.
                    if (m.action != 0 && menu.allowsRaceControl() && player.level() instanceof ServerLevel level) {
                        boolean changed = switch (m.action) {
                            case 1 -> records.invalidateLap(m.actionLapId, player.getUUID(), "race director");
                            case 2 -> records.revalidateLap(m.actionLapId);
                            case 3 -> records.discardLap(m.actionLapId);
                            default -> false;
                        };
                        if (changed) {
                            OWRLapProfiles.get(level).removeByLapRecord(m.actionLapId);
                            broadcastRankingBoard(level.getServer(), level);
                            sendRaceDirectorSnapshot(player, menu.createSnapshot(level));
                        }
                    }
                    var result = query.apply(records.directorRows(records.allLaps()));
                    PacketDistributor.sendToPlayer(player, new LapRecordsResponse(m.requestId, result.rows(), result.total(), result.page(), "", menu.allowsRaceControl()));
                } catch (IllegalArgumentException | java.time.DateTimeException error) {
                    PacketDistributor.sendToPlayer(player, new LapRecordsResponse(m.requestId, List.of(), 0, 0,
                        "Check filters: seconds, numeric session ID, UTC date YYYY-MM-DD or ISO timestamp", menu.allowsRaceControl()));
                }
            });
        }
    }

    public record LapRecordsResponse(int requestId, List<RaceDirectorLapRow> rows, int total, int page, String error,
                                     boolean canManage) implements CustomPacketPayload {
        public static final Type<LapRecordsResponse> TYPE = payloadType("lap_records_response");
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        private static void encode(LapRecordsResponse m, FriendlyByteBuf b) {
            b.writeInt(m.requestId); b.writeInt(m.rows.size());
            for (var row : m.rows) RaceDirectorLapRow.encode(row, b);
            b.writeInt(m.total); b.writeInt(m.page); b.writeUtf(m.error); b.writeBoolean(m.canManage);
        }
        private static LapRecordsResponse decode(FriendlyByteBuf b) {
            int request = b.readInt();
            int size = b.readInt();
            if (size < 0 || size > 24) throw new IllegalArgumentException("Invalid lap page size");
            List<RaceDirectorLapRow> rows = new java.util.ArrayList<>();
            for (int i = 0; i < size; i++) rows.add(RaceDirectorLapRow.decode(b));
            return new LapRecordsResponse(request, rows, b.readInt(), b.readInt(), b.readUtf(), b.readBoolean());
        }
        private static void handle(LapRecordsResponse m, IPayloadContext context) {
            context.enqueueWork(() -> com.openwheelracing.client.screen.LapRecordsScreen.receive(m));
        }
    }

    public record RaceDirectorAdjustLapMessage(int entityId, long sessionId, int delta) implements CustomPacketPayload {
        public static final Type<RaceDirectorAdjustLapMessage> TYPE = payloadType("race_director_adjust_lap");
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        private static void encode(RaceDirectorAdjustLapMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.entityId); buffer.writeLong(message.sessionId); buffer.writeInt(message.delta);
        }
        private static RaceDirectorAdjustLapMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorAdjustLapMessage(buffer.readInt(), buffer.readLong(), buffer.readInt());
        }
        private static void handle(RaceDirectorAdjustLapMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)
                    || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()
                    || (message.delta != -1 && message.delta != 1)) return;
                int laps = -1;
                String name = "";
                if (message.sessionId == OWRLapRecords.get(level).getActiveSessionId()
                    && level.getEntity(message.entityId) instanceof OpenwheelCarEntity car) {
                    laps = com.openwheelracing.content.race.timing.LiveRaceTimingService.adjustCompletedLaps(level, car, message.delta);
                    name = TeamCarRow.fromCar(car).riderName();
                }
                player.sendSystemMessage(laps < 0
                    ? Component.translatable("message.openwheelracing.race_director.lap_adjust_failed")
                    : Component.translatable("message.openwheelracing.race_director.lap_adjusted", name, message.delta > 0 ? "+1" : "-1", laps));
                if (laps >= 0) com.mojang.logging.LogUtils.getLogger().info("Race Director {} adjusted session {} car {} by {} lap; total {}",
                    player.getUUID(), message.sessionId, message.entityId, message.delta, laps);
                sendRaceDirectorSnapshot(player, menu.createSnapshot(level));
            });
        }
    }

    public record RaceDirectorInvalidateLapMessage(long lapId, boolean discard) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorInvalidateLapMessage> TYPE = payloadType("race_director_invalidate_lap_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public RaceDirectorInvalidateLapMessage(long lapId) { this(lapId, false); }

        private static void encode(RaceDirectorInvalidateLapMessage message, FriendlyByteBuf buffer) {
            buffer.writeLong(message.lapId);
            buffer.writeBoolean(message.discard);
        }

        private static RaceDirectorInvalidateLapMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorInvalidateLapMessage(buffer.readLong(), buffer.readBoolean());
        }

        private static void handle(RaceDirectorInvalidateLapMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                ServerPlayer player = context.player() instanceof ServerPlayer serverPlayer ? serverPlayer : null;
                if (player == null || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) {
                    return;
                }
                OWRLapRecords records = OWRLapRecords.get(player.level());
                records.getLap(message.lapId).ifPresent(record -> {
                    if (message.discard ? records.discardLap(message.lapId) : records.invalidateLap(message.lapId, player.getUUID(), "race director")) {
                        Component announcement = Component.translatable("message.openwheelracing.race_director.lap_invalidated", record.driverName(), formatLapTime(record.lapMillis()), player.getGameProfile().name());
                        if (player.level() instanceof ServerLevel serverLevel) {
                            for (ServerPlayer recipient : serverLevel.getServer().getPlayerList().getPlayers()) {
                                if (recipient.level().dimension().equals(serverLevel.dimension())) {
                                    if (!message.discard) recipient.sendSystemMessage(announcement);
                                }
                            }
                            OWRLapProfiles.get(serverLevel).removeByLapRecord(message.lapId);
                            broadcastRankingBoard(serverLevel.getServer(), serverLevel);
                        }
                        sendRaceDirectorSnapshot(player, menu.createSnapshot(player.level()));
                    }
                });
            });
        }
    }

    public record RaceDirectorSetBoPMessage(UUID driverId, int weightPercent, int powerPercent) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorSetBoPMessage> TYPE = payloadType("race_director_set_bop_message");
        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
        private static void encode(RaceDirectorSetBoPMessage message, FriendlyByteBuf buffer) {
            buffer.writeUUID(message.driverId()); buffer.writeByte(message.weightPercent()); buffer.writeByte(message.powerPercent());
        }
        private static RaceDirectorSetBoPMessage decode(FriendlyByteBuf buffer) {
            return new RaceDirectorSetBoPMessage(buffer.readUUID(), buffer.readByte(), buffer.readByte());
        }
        private static void handle(RaceDirectorSetBoPMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) return;
                int weight = Math.max(BoPProfileState.MIN_WEIGHT_PERCENT, Math.min(BoPProfileState.MAX_WEIGHT_PERCENT, message.weightPercent()));
                int power = Math.max(BoPProfileState.MIN_POWER_PERCENT, Math.min(BoPProfileState.MAX_POWER_PERCENT, message.powerPercent()));
                ServerLevel level = (ServerLevel) player.level();
                BoPProfileState.get(level).set(message.driverId(), weight, power);
                level.getEntitiesOfClass(OpenwheelCarEntity.class, player.getBoundingBox().inflate(128.0))
                    .stream().filter(car -> car.getControllingPassenger() instanceof ServerPlayer driver && driver.getUUID().equals(message.driverId()))
                    .forEach(car -> car.applyBoP(weight, power));
                sendRaceDirectorSnapshot(player, menu.createSnapshot(level));
            });
        }
    }

    public record RaceDirectorSetBoPLapsMessage(int laps) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RaceDirectorSetBoPLapsMessage> TYPE = payloadType("race_director_set_bop_laps_message");
        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
        private static void encode(RaceDirectorSetBoPLapsMessage message, FriendlyByteBuf buffer) { buffer.writeVarInt(message.laps()); }
        private static RaceDirectorSetBoPLapsMessage decode(FriendlyByteBuf buffer) { return new RaceDirectorSetBoPLapsMessage(buffer.readVarInt()); }
        private static void handle(RaceDirectorSetBoPLapsMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.containerMenu instanceof RaceDirectorMenu menu) || !menu.allowsRaceControl()) return;
                menu.setBoPSelectedLaps(message.laps());
                sendRaceDirectorSnapshot(player, menu.createSnapshot((ServerLevel) player.level()));
            });
        }
    }

    public record RankingBoardMessage(String sessionName, List<OWRLapRecords.DriverBest> entries) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<RankingBoardMessage> TYPE = payloadType("ranking_board_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(RankingBoardMessage message, FriendlyByteBuf buffer) {
            buffer.writeUtf(message.sessionName);
            buffer.writeVarInt(message.entries.size());
            for (OWRLapRecords.DriverBest entry : message.entries) {
                buffer.writeUtf(entry.name());
                buffer.writeInt(entry.millis());
            }
        }

        private static RankingBoardMessage decode(FriendlyByteBuf buffer) {
            String sessionName = buffer.readUtf();
            int size = buffer.readVarInt();
            java.util.ArrayList<OWRLapRecords.DriverBest> entries = new java.util.ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                entries.add(new OWRLapRecords.DriverBest(buffer.readUtf(), buffer.readInt()));
            }
            return new RankingBoardMessage(sessionName, entries);
        }

        private static void handle(RankingBoardMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyRankingBoard(message));
        }
    }

    public record TimingDeltaHudMessage(boolean reset, int segmentCount, List<Integer> statuses, String label, int segmentIndex, int cumulativeDeltaMillis, int miniDeltaMillis) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<TimingDeltaHudMessage> TYPE = payloadType("timing_delta_hud_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(TimingDeltaHudMessage message, FriendlyByteBuf buffer) {
            buffer.writeBoolean(message.reset);
            buffer.writeVarInt(message.segmentCount);
            buffer.writeVarInt(message.statuses.size());
            for (int status : message.statuses) {
                buffer.writeVarInt(status);
            }
            buffer.writeUtf(message.label);
            buffer.writeVarInt(message.segmentIndex);
            buffer.writeInt(message.cumulativeDeltaMillis);
            buffer.writeInt(message.miniDeltaMillis);
        }

        private static TimingDeltaHudMessage decode(FriendlyByteBuf buffer) {
            boolean reset = buffer.readBoolean();
            int segmentCount = boundedCount(buffer.readVarInt(), SurveySectorLayout.MAX_MINISECTORS, "timing splits");
            int statusCount = boundedCount(buffer.readVarInt(), SurveySectorLayout.MAX_MINISECTORS, "timing split statuses");
            java.util.ArrayList<Integer> statuses = new java.util.ArrayList<>(statusCount);
            for (int index = 0; index < statusCount; index++) {
                statuses.add(buffer.readVarInt());
            }
            return new TimingDeltaHudMessage(reset, segmentCount, statuses, buffer.readUtf(), buffer.readVarInt(), buffer.readInt(), buffer.readInt());
        }

        private static void handle(TimingDeltaHudMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyTimingDeltaHud(message));
        }
    }

    public record LiveLapDeltaHudMessage(int carEntityId, boolean lapActive, boolean hasReference, int localizationStatus, int elapsedMillis,
            float routeDistance, int bestLapMillis, int referenceMillis, int deltaMillis, long serverGameTime, List<SectorPerformance> sectors) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<LiveLapDeltaHudMessage> TYPE = payloadType("live_lap_delta_hud_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }

        private static void encode(LiveLapDeltaHudMessage message, FriendlyByteBuf buffer) {
            buffer.writeVarInt(message.carEntityId);
            buffer.writeBoolean(message.lapActive);
            buffer.writeBoolean(message.hasReference);
            buffer.writeByte(message.localizationStatus);
            buffer.writeVarInt(message.elapsedMillis);
            buffer.writeFloat(message.routeDistance);
            buffer.writeVarInt(message.bestLapMillis);
            buffer.writeVarInt(message.referenceMillis);
            buffer.writeInt(message.deltaMillis);
            buffer.writeLong(message.serverGameTime);
            SectorPerformance.encode(message.sectors, buffer);
        }

        private static LiveLapDeltaHudMessage decode(FriendlyByteBuf buffer) {
            return new LiveLapDeltaHudMessage(buffer.readVarInt(), buffer.readBoolean(), buffer.readBoolean(), buffer.readUnsignedByte(), buffer.readVarInt(),
                buffer.readFloat(), buffer.readVarInt(), buffer.readVarInt(), buffer.readInt(), buffer.readLong(), SectorPerformance.decode(buffer));
        }

        private static void handle(LiveLapDeltaHudMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyLiveLapDeltaHud(message));
        }
    }

    public record MonitorTelemetryMessage(int carEntityId, UUID driverId, boolean lapActive, int localizationStatus, int elapsedMillis,
            float routeDistance, float speedKmh, float routeLength, float profileSpacing, boolean profileUpdate, int[] bestSpeedCmps) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<MonitorTelemetryMessage> TYPE = payloadType("monitor_telemetry_message");
        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
        private static void encode(MonitorTelemetryMessage message, FriendlyByteBuf buffer) {
            buffer.writeInt(message.carEntityId); buffer.writeUUID(message.driverId); buffer.writeBoolean(message.lapActive); buffer.writeByte(message.localizationStatus);
            buffer.writeVarInt(message.elapsedMillis); buffer.writeFloat(message.routeDistance); buffer.writeFloat(message.speedKmh); buffer.writeFloat(message.routeLength); buffer.writeFloat(message.profileSpacing); buffer.writeBoolean(message.profileUpdate);
            buffer.writeVarInt(message.bestSpeedCmps.length); for (int speed : message.bestSpeedCmps) buffer.writeVarInt(speed);
        }
        private static MonitorTelemetryMessage decode(FriendlyByteBuf buffer) {
            int carId = buffer.readInt(); UUID driver = buffer.readUUID(); boolean active = buffer.readBoolean(); int status = buffer.readUnsignedByte(); int elapsed = buffer.readVarInt();
            float distance = buffer.readFloat(); float speed = buffer.readFloat(); float length = buffer.readFloat(); float spacing = buffer.readFloat(); boolean profileUpdate = buffer.readBoolean(); int count = buffer.readVarInt();
            if (count < 0 || count > OWRLapProfiles.MAX_PROFILE_SAMPLES) throw new IllegalArgumentException("monitor profile too large");
            int[] speeds = new int[count]; for (int i = 0; i < count; i++) speeds[i] = buffer.readVarInt();
            return new MonitorTelemetryMessage(carId, driver, active, status, elapsed, distance, speed, length, spacing, profileUpdate, speeds);
        }
        private static void handle(MonitorTelemetryMessage message, IPayloadContext context) { context.enqueueWork(() -> applyMonitorTelemetry(message)); }
    }

    public record CommandFeedbackMessage(String message) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<CommandFeedbackMessage> TYPE = payloadType("command_feedback_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(CommandFeedbackMessage message, FriendlyByteBuf buffer) {
            buffer.writeUtf(message.message, 256);
        }

        private static CommandFeedbackMessage decode(FriendlyByteBuf buffer) {
            return new CommandFeedbackMessage(buffer.readUtf(256));
        }

        private static void handle(CommandFeedbackMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyCommandFeedback(message));
        }
    }

    public record VehiclePhysicsPresetMessage(int preset) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<VehiclePhysicsPresetMessage> TYPE = payloadType("vehicle_physics_preset_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(VehiclePhysicsPresetMessage message, FriendlyByteBuf buffer) {
            buffer.writeVarInt(message.preset);
        }

        private static VehiclePhysicsPresetMessage decode(FriendlyByteBuf buffer) {
            return new VehiclePhysicsPresetMessage(buffer.readVarInt());
        }

        private static void handle(VehiclePhysicsPresetMessage message, IPayloadContext context) {
            context.enqueueWork(() -> {
                VehiclePhysicsPreset[] values = VehiclePhysicsPreset.values();
                VehiclePhysicsPreset preset = message.preset >= 0 && message.preset < values.length
                    ? values[message.preset]
                    : VehiclePhysicsPreset.DYNAMIC;
                VehiclePhysicsPresetState.setClientPreset(preset);
            });
        }
    }

    public record StewardLineOverlayMessage(boolean visible, UUID trackId, String trackName, int revision,
                                            List<TrackDefinition.StewardLine> lines,
                                            TrackDefinition.StartFinishLine startFinish) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<StewardLineOverlayMessage> TYPE = payloadType("steward_line_overlay_message");

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        private static void encode(StewardLineOverlayMessage message, FriendlyByteBuf buffer) {
            buffer.writeBoolean(message.visible);
            buffer.writeUUID(message.trackId);
            buffer.writeUtf(message.trackName);
            buffer.writeVarInt(message.revision);
            buffer.writeVarInt(message.lines.size());
            for (TrackDefinition.StewardLine line : message.lines) {
                buffer.writeUtf(line.type().serializedName());
                buffer.writeVarInt(line.index());
                buffer.writeUtf(line.name());
                writePoint(buffer, line.left());
                writePoint(buffer, line.right());
                buffer.writeDouble(line.headingRadians());
                buffer.writeDouble(line.distanceAlongTrack());
            }
            buffer.writeBoolean(message.startFinish != null);
            if (message.startFinish != null) {
                writePoint(buffer, message.startFinish.left());
                writePoint(buffer, message.startFinish.right());
                buffer.writeDouble(message.startFinish.headingRadians());
            }
        }

        private static StewardLineOverlayMessage decode(FriendlyByteBuf buffer) {
            boolean visible = buffer.readBoolean();
            UUID trackId = buffer.readUUID();
            String trackName = buffer.readUtf();
            int revision = buffer.readVarInt();
            int count = buffer.readVarInt();
            java.util.ArrayList<TrackDefinition.StewardLine> lines = new java.util.ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                TrackDefinition.StewardLineType type = TrackDefinition.StewardLineType.fromSerializedName(buffer.readUtf());
                int lineIndex = buffer.readVarInt();
                String name = buffer.readUtf();
                TrackDefinition.Point3 left = readPoint(buffer);
                TrackDefinition.Point3 right = readPoint(buffer);
                double heading = buffer.readDouble();
                double distance = buffer.readDouble();
                lines.add(new TrackDefinition.StewardLine(type, lineIndex, name, left, right, heading, distance));
            }
            TrackDefinition.StartFinishLine startFinish = buffer.readBoolean()
                ? new TrackDefinition.StartFinishLine(readPoint(buffer), readPoint(buffer), buffer.readDouble())
                : null;
            return new StewardLineOverlayMessage(visible, trackId, trackName, revision, lines, startFinish);
        }

        private static void handle(StewardLineOverlayMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applyStewardLineOverlay(message));
        }
    }

    public record AiRacingLineStrip(UUID id, String label, boolean closed, int color, double[] x, double[] y, double[] z) {
        public AiRacingLineStrip {
            label = label == null ? "" : label;
            x = x == null ? new double[0] : x.clone();
            y = y == null ? new double[0] : y.clone();
            z = z == null ? new double[0] : z.clone();
            if (x.length != y.length || x.length != z.length || x.length > 4096) throw new IllegalArgumentException("invalid AI line strip");
        }
    }

    public record AiRacingLineOverlayMessage(boolean visible, String dimensionId, UUID trackId, String source,
                                              List<AiRacingLineStrip> strips) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<AiRacingLineOverlayMessage> TYPE = payloadType("ai_racing_line_overlay_message");
        public AiRacingLineOverlayMessage {
            strips = strips == null ? List.of() : List.copyOf(strips);
            if (strips.size() > 24) throw new IllegalArgumentException("too many AI line strips");
        }
        @Override public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
        private static void encode(AiRacingLineOverlayMessage message, FriendlyByteBuf buffer) {
            buffer.writeBoolean(message.visible); buffer.writeUtf(message.dimensionId, 128); buffer.writeUUID(message.trackId); buffer.writeUtf(message.source, 32);
            buffer.writeVarInt(message.strips.size());
            for (AiRacingLineStrip strip : message.strips) {
                buffer.writeUUID(strip.id()); buffer.writeUtf(strip.label(), 64); buffer.writeBoolean(strip.closed()); buffer.writeInt(strip.color());
                buffer.writeVarInt(strip.x().length);
                for (int i = 0; i < strip.x().length; i++) { buffer.writeDouble(strip.x()[i]); buffer.writeDouble(strip.y()[i]); buffer.writeDouble(strip.z()[i]); }
            }
        }
        private static AiRacingLineOverlayMessage decode(FriendlyByteBuf buffer) {
            boolean visible = buffer.readBoolean(); String dimension = buffer.readUtf(128); UUID track = buffer.readUUID(); String source = buffer.readUtf(32);
            int stripCount = Math.min(buffer.readVarInt(), 24); List<AiRacingLineStrip> strips = new java.util.ArrayList<>(stripCount);
            for (int stripIndex = 0; stripIndex < stripCount; stripIndex++) {
                UUID id = buffer.readUUID(); String label = buffer.readUtf(64); boolean closed = buffer.readBoolean(); int color = buffer.readInt();
                int count = Math.min(buffer.readVarInt(), 4096); double[] x = new double[count], y = new double[count], z = new double[count];
                for (int i = 0; i < count; i++) { x[i] = buffer.readDouble(); y[i] = buffer.readDouble(); z[i] = buffer.readDouble(); }
                strips.add(new AiRacingLineStrip(id, label, closed, color, x, y, z));
            }
            return new AiRacingLineOverlayMessage(visible, dimension, track, source, strips);
        }
        private static void handle(AiRacingLineOverlayMessage message, IPayloadContext context) {
            context.enqueueWork(() -> com.openwheelracing.client.render.AiRacingLineOverlay.apply(message));
        }
    }

    public record SurveyRouteOverlayMessage(boolean visible, String dimensionId, UUID trackId, String trackName, boolean recording,
            List<SurveyRoute.Sample> rawSamples, List<SurveyRoute.Node> nodes, double length, double spacing) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<SurveyRouteOverlayMessage> TYPE = payloadType("survey_route_overlay_message");
        private static final int MAX_POINTS = SurveyRoute.MAX_POINTS;

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }

        private static void encode(SurveyRouteOverlayMessage message, FriendlyByteBuf buffer) {
            buffer.writeBoolean(message.visible);
            buffer.writeUtf(message.dimensionId, 128);
            buffer.writeUUID(message.trackId);
            buffer.writeUtf(message.trackName, 128);
            buffer.writeBoolean(message.recording);
            buffer.writeVarInt(message.rawSamples.size());
            for (SurveyRoute.Sample sample : message.rawSamples) {
                writeSurveyPoint(buffer, sample.position());
                buffer.writeDouble(sample.headingRadians());
            }
            buffer.writeVarInt(message.nodes.size());
            for (SurveyRoute.Node node : message.nodes) {
                buffer.writeVarInt(node.index());
                writeSurveyPoint(buffer, node.position());
                buffer.writeDouble(node.headingRadians());
                buffer.writeDouble(node.distanceAlongRoute());
            }
            buffer.writeDouble(message.length);
            buffer.writeDouble(message.spacing);
        }

        private static SurveyRouteOverlayMessage decode(FriendlyByteBuf buffer) {
            boolean visible = buffer.readBoolean();
            String dimensionId = buffer.readUtf(128);
            UUID trackId = buffer.readUUID();
            String trackName = buffer.readUtf(128);
            boolean recording = buffer.readBoolean();
            int rawCount = Math.min(buffer.readVarInt(), MAX_POINTS);
            java.util.ArrayList<SurveyRoute.Sample> raw = new java.util.ArrayList<>(rawCount);
            for (int i = 0; i < rawCount; i++) raw.add(new SurveyRoute.Sample(readSurveyPoint(buffer), buffer.readDouble()));
            int nodeCount = Math.min(buffer.readVarInt(), MAX_POINTS);
            java.util.ArrayList<SurveyRoute.Node> nodes = new java.util.ArrayList<>(nodeCount);
            for (int i = 0; i < nodeCount; i++) nodes.add(new SurveyRoute.Node(buffer.readVarInt(), readSurveyPoint(buffer), buffer.readDouble(), buffer.readDouble()));
            return new SurveyRouteOverlayMessage(visible, dimensionId, trackId, trackName, recording, raw, nodes, buffer.readDouble(), buffer.readDouble());
        }

        private static void handle(SurveyRouteOverlayMessage message, IPayloadContext context) {
            context.enqueueWork(() -> applySurveyRouteOverlay(message));
        }
    }

    private static void writeSurveyPoint(FriendlyByteBuf buffer, SurveyRoute.Point point) {
        buffer.writeDouble(point.x());
        buffer.writeDouble(point.y());
        buffer.writeDouble(point.z());
    }

    private static SurveyRoute.Point readSurveyPoint(FriendlyByteBuf buffer) {
        return new SurveyRoute.Point(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }

    private static void writePoint(FriendlyByteBuf buffer, TrackDefinition.Point3 point) {
        buffer.writeDouble(point.x());
        buffer.writeDouble(point.y());
        buffer.writeDouble(point.z());
    }

    private static TrackDefinition.Point3 readPoint(FriendlyByteBuf buffer) {
        return new TrackDefinition.Point3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }

    static void applyLiveryTextureCache(LiveryTextureCacheMessage message) {
        try {
            Class<?> minecraftClass = Class.forName("net.minecraft.client.Minecraft");
            Object minecraft = minecraftClass.getMethod("getInstance").invoke(null);
            Class<?> textures = Class.forName("com.openwheelracing.client.livery.ClientLiveryTextures");
            Method save = textures.getMethod("receiveSynced", minecraftClass, String.class, byte[].class);
            save.invoke(null, minecraft, message.textureId, message.pngBytes);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyRaceFlagUpdate(RaceFlagUpdateMessage message) {
        try {
            Class<?> client = Class.forName("com.openwheelracing.client.hud.RaceFlagClient");
            Method method = client.getMethod("setGlobalFlag", RaceFlagMode.class, boolean.class);
            method.invoke(null, RaceFlagMode.fromOrdinal(message.flag), message.announce);
            client.getMethod("setDriverSignal", com.openwheelracing.content.race.RaceSignal.class)
                .invoke(null, com.openwheelracing.content.race.RaceSignal.fromOrdinal(message.driverSignal));
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyDriveInputAck(DriveInputAckMessage message) {
        try {
            Class<?> minecraftClass = Class.forName("net.minecraft.client.Minecraft");
            Object minecraft = minecraftClass.getMethod("getInstance").invoke(null);
            Object level = minecraftClass.getField("level").get(minecraft);
            if (level == null) {
                return;
            }
            Object player = minecraftClass.getField("player").get(minecraft);
            Entity entity = (Entity) level.getClass().getMethod("getEntity", int.class).invoke(level, message.entityId);
            if (entity instanceof OpenwheelCarEntity car && player instanceof Entity playerEntity && playerEntity.getVehicle() == car) {
                if (!car.acceptsRollbackEpoch(message.motionEpoch)) return;
                car.applyClientAuthoritativeSnapshot(
                    message.ackedInputSequence,
                    new Vec3(message.x, message.y, message.z),
                    new Vec3(message.deltaX, message.deltaY, message.deltaZ),
                    message.yaw,
                    message.yawRate,
                    message.steeringAngle,
                    message.relaxedFlLatForce,
                    message.relaxedFrLatForce,
                    message.relaxedRlLatForce,
                    message.relaxedRrLatForce,
                    message.wheelAngularSpeedFl,
                    message.wheelAngularSpeedFr,
                    message.wheelAngularSpeedRl,
                    message.wheelAngularSpeedRr
                );
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyLiveRaceTimingSnapshot(LiveRaceTimingSnapshot snapshot) {
        try {
            Class<?> client = Class.forName("com.openwheelracing.client.hud.LiveRaceTimingClient");
            Method method = client.getMethod("apply", LiveRaceTimingSnapshot.class);
            method.invoke(null, snapshot);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyRankingBoard(RankingBoardMessage message) {
        try {
            Class<?> client = Class.forName("com.openwheelracing.client.hud.LapRankingClient");
            Method method = client.getMethod("setRanking", String.class, List.class);
            method.invoke(null, message.sessionName, message.entries);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyMonitorTelemetry(MonitorTelemetryMessage message) {
        try {
            Class<?> cache = Class.forName("com.openwheelracing.client.telemetry.MonitorTelemetryClient");
            Method method = cache.getMethod("apply", MonitorTelemetryMessage.class);
            method.invoke(null, message);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyLiveLapDeltaHud(LiveLapDeltaHudMessage message) {
        try {
            Class<?> client = Class.forName("com.openwheelracing.client.hud.LiveLapDeltaClient");
            Method method = client.getMethod("apply", LiveLapDeltaHudMessage.class);
            method.invoke(null, message);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyTimingDeltaHud(TimingDeltaHudMessage message) {
        try {
            Class<?> client = Class.forName("com.openwheelracing.client.hud.LapDeltaClient");
            if (message.reset) {
                Method reset = client.getMethod("reset", int.class);
                reset.invoke(null, message.segmentCount);
            } else {
                Method update = client.getMethod("update", int.class, List.class, String.class, int.class, int.class, int.class);
                update.invoke(null, message.segmentCount, message.statuses, message.label, message.segmentIndex, message.cumulativeDeltaMillis, message.miniDeltaMillis);
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyRaceDirectorSnapshot(RaceDirectorSnapshot snapshot) {
        try {
            Class<?> cache = Class.forName("com.openwheelracing.client.map.ClientTrackMapCache");
            Method set = cache.getMethod("set", TrackMapSnapshot.class);
            set.invoke(null, snapshot.trackMap());
            Class<?> receiver = Class.forName("com.openwheelracing.client.screen.RaceDirectorScreen");
            Method method = receiver.getMethod("applySnapshot", RaceDirectorSnapshot.class);
            method.invoke(null, snapshot);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyLapTelemetry(LapTelemetryData data, String status) {
        try {
            Class<?> receiver = Class.forName("com.openwheelracing.client.screen.RaceDirectorScreen");
            Method method = receiver.getMethod("applyLapTelemetry", LapTelemetryData.class, String.class);
            method.invoke(null, data, status);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyTrackMoistureSnapshot(com.openwheelracing.content.race.TrackMoistureSnapshot snapshot) {
        try {
            Class<?> receiver = Class.forName("com.openwheelracing.client.screen.RaceDirectorScreen");
            Method method = receiver.getMethod("applyMoistureSnapshot", com.openwheelracing.content.race.TrackMoistureSnapshot.class);
            method.invoke(null, snapshot);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyCommandFeedback(CommandFeedbackMessage message) {
        try {
            Class<?> minecraftClass = Class.forName("net.minecraft.client.Minecraft");
            Object minecraft = minecraftClass.getMethod("getInstance").invoke(null);
            Object gui = minecraftClass.getField("gui").get(minecraft);
            Object chat = gui.getClass().getMethod("getChat").invoke(gui);
            Method addMessage = chat.getClass().getMethod("addMessage", Component.class);
            Component feedback = message.message.startsWith("command.openwheelracing.")
                ? Component.translatable(message.message)
                : Component.literal(message.message);
            addMessage.invoke(chat, Component.literal("[OWR] ").append(feedback));
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applySurveyRouteOverlay(SurveyRouteOverlayMessage message) {
        try {
            Class<?> overlay = Class.forName("com.openwheelracing.client.render.SurveyRouteOverlay");
            Method method = overlay.getMethod("apply", SurveyRouteOverlayMessage.class);
            method.invoke(null, message);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyStewardLineOverlay(StewardLineOverlayMessage message) {
        try {
            Class<?> overlay = Class.forName("com.openwheelracing.client.render.StewardLineOverlay");
            Method method = overlay.getMethod("apply", StewardLineOverlayMessage.class);
            method.invoke(null, message);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static String formatLapTime(int millis) {
        int minutes = millis / 60000;
        int seconds = millis / 1000 % 60;
        int milliseconds = millis % 1000;
        return String.format("%d:%02d.%03d", minutes, seconds, milliseconds);
    }
}
