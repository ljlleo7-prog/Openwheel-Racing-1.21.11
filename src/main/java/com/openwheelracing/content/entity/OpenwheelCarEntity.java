package com.openwheelracing.content.entity;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import com.mojang.logging.LogUtils;
import com.openwheelracing.content.ai.BasicAiDriveCommand;
import com.openwheelracing.content.ai.BasicAiDriverIdentity;
import com.openwheelracing.content.ai.AiGearboxPolicy;
import com.openwheelracing.content.ai.BasicAiFleetManager;
import com.openwheelracing.content.car.CarHardware;
import com.openwheelracing.content.car.CarHardware.Slot;
import com.openwheelracing.content.car.CarComponentDamage;
import com.openwheelracing.content.car.CarLivery;
import com.openwheelracing.content.car.CarLiveryColors;
import com.openwheelracing.content.car.CarLiveryTexture;
import com.openwheelracing.content.car.PrototypeCarSetup;
import com.openwheelracing.content.car.PedalProfile;
import com.openwheelracing.content.car.SteeringProfile;
import com.openwheelracing.content.car.ServerLiveryTextures;
import com.openwheelracing.content.item.PrototypeCarItem;
import com.openwheelracing.content.item.CarDraggerItem;
import com.openwheelracing.content.recovery.CarRecoveryMotion;
import com.openwheelracing.content.recovery.CarRecoveryCollision;
import com.openwheelracing.content.item.TyreItem;
import com.openwheelracing.content.race.LapProfileCollector;
import com.openwheelracing.content.race.LapTelemetryRecorder;
import com.openwheelracing.content.race.LapTyreSample;
import com.openwheelracing.content.race.LapTelemetryLapSplitter;
import com.openwheelracing.content.race.LapTelemetryStore;
import com.openwheelracing.content.race.LapTimingPreferences;
import com.openwheelracing.content.race.LapTimingScope;
import com.openwheelracing.content.race.SectorPerformance;
import com.openwheelracing.content.race.SurveySectorTimes;
import com.openwheelracing.content.race.SurveySplitTiming;
import com.openwheelracing.content.race.OWRLapProfiles;
import com.openwheelracing.content.race.OWRLapRecords;
import com.openwheelracing.content.race.LapTimingDriver;
import com.openwheelracing.content.race.LapAttemptRules;
import com.openwheelracing.content.race.LapTimingClock;
import com.openwheelracing.content.race.timing.LiveRaceTimingService;
import com.openwheelracing.content.race.timing.RaceParticipantKey;
import com.openwheelracing.content.race.timing.RaceParticipantKind;
import com.openwheelracing.content.race.BoPProfileState;
import com.openwheelracing.content.race.OWRRaceControlState;
import com.openwheelracing.content.race.PitLanePenaltyData;
import com.openwheelracing.content.race.PitLaneSpeedMath;
import com.openwheelracing.content.track.TrackDefinition;
import com.openwheelracing.content.track.TrackDefinitionsData;
import com.openwheelracing.content.track.survey.SurveyRouteRuntime;
import com.openwheelracing.content.track.survey.SurveyRouteGeometry;
import com.openwheelracing.content.track.survey.SurveyRouteLocalizer;
import com.openwheelracing.network.CarKinematicsNetwork;
import com.openwheelracing.content.track.survey.SurveyRouteModel;
import com.openwheelracing.content.vault.ErsDeploymentProfile;
import com.openwheelracing.content.vault.PlayerErsDeployment;
import com.openwheelracing.content.track.survey.TrackSurveyData;
import com.openwheelracing.content.track.survey.PitLaneSurveyData;
import com.openwheelracing.content.track.survey.PitLaneSurveyRuntime;
import com.openwheelracing.content.track.TrackGeometry;
import com.openwheelracing.content.track.PlacedMarkerGateGeometry;
import com.openwheelracing.network.OWRNetwork;
import com.openwheelracing.network.VehicleRollbackNetwork;
import com.openwheelracing.registry.OWRBlocks;
import com.openwheelracing.registry.OWRItems;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public class OpenwheelCarEntity extends Entity {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final EntityDataAccessor<Integer> GEAR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> RPM = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> SPEED = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DAMAGE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DAMAGE_FRONT_END = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DAMAGE_REAR_END = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DAMAGE_CHASSIS = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DAMAGE_ENGINE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DAMAGE_WHEEL_FL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DAMAGE_WHEEL_FR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DAMAGE_WHEEL_RL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DAMAGE_WHEEL_RR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_WEAR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_WEAR_FL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_WEAR_FR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_WEAR_RL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_WEAR_RR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_SLIP = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_SCRUB_SPEED_FL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_SCRUB_SPEED_FR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_SCRUB_SPEED_RL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_SCRUB_SPEED_RR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_TEMPERATURE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_TEMPERATURE_FL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_TEMPERATURE_FR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_TEMPERATURE_RL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_TEMPERATURE_RR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_CARCASS_TEMPERATURE_FL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_CARCASS_TEMPERATURE_FR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_CARCASS_TEMPERATURE_RL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_CARCASS_TEMPERATURE_RR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> CURRENT_LAP_TICKS = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> BEST_LAP_TICKS = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COMPLETED_LAP_TICKS = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COMPLETED_LAP_LINGER_TICKS = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COMPLETED_LAP_RESULT = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> CHECKPOINT_ARMED = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> PIT_STOP_TICKS = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PIT_SERVICE_KIND = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> PIT_LANE_ACTIVE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> PIT_LANE_HUD_VISIBLE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> PIT_LANE_AVERAGE_SPEED = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PIT_LANE_PROJECTED_SPEED = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> TYRE_SERVICE_PHASE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> TYRE_SERVICE_DURATION = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> HARDWARE_TUNING =
        SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> WING_HARDWARE_TUNING =
        SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> SYNCED_RD_PROFILE =
        SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> ABS_ENABLED = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> TRACTION_CONTROL_ENABLED = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> LIVERY = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LIVERY_BODY = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LIVERY_ACCENT_1 = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LIVERY_ACCENT_2 = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> LIVERY_TEXTURE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> TYRE_COMPOUND = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> TYRE_TYPE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DRS_ACTIVE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> ERS_MODE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> ERS_ENERGY = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> ERS_ACTIVITY = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> ERS_POWER_KW = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> ERS_BALANCED_CLIP_START = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ERS_BALANCED_CLIP_END = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ERS_HARVEST_NEGATIVE_START = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ERS_HARVEST_NEGATIVE_FULL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ERS_BALANCED_START_POWER = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ERS_BALANCED_END_POWER = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ERS_HARVEST_START_POWER = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ERS_HARVEST_END_POWER = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> ERS_CAPACITY = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> ERS_ATTACK_POWER = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ERS_LICO_SPEED_THRESHOLD = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> ERS_LICO_STEERING_THRESHOLD = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> ERS_LICO_LATERAL_G_THRESHOLD = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> ERS_LICO_HARVEST_POWER = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ERS_LICO_BALANCED_POWER = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ERS_LICO_ATTACK_POWER = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> BOP_WEIGHT_MULTIPLIER = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> BOP_POWER_MULTIPLIER = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);

    public static final int PIT_STOP_DURATION = 60; // 3 seconds
    public static final int TYRE_PHASE_NONE = 0;
    public static final int TYRE_PHASE_JACKING_UP = 1;
    public static final int TYRE_PHASE_READY_REMOVE = 2;
    public static final int TYRE_PHASE_REMOVING = 3;
    public static final int TYRE_PHASE_READY_INSTALL = 4;
    public static final int TYRE_PHASE_INSTALLING = 5;
    public static final int TYRE_PHASE_READY_LOWER = 6;
    public static final int TYRE_PHASE_LOWERING = 7;
    private static final int TYRE_ACTION_NONE = 0;
    private static final int TYRE_ACTION_REMOVE = 1;
    private static final int TYRE_ACTION_INSTALL = 2;
    private static final int TYRE_ACTION_LOWER = 3;
    private static final int PIT_RUBBER_COST = 2;    // rubber items consumed per stop
    private static final int PIT_SERVICE_GENERAL = 0;
    private static final int PIT_SERVICE_TYRES = 1;
    private int pendingTyreCompound;
    private int pendingTyreType;
    private int pendingTyreRemaining;
    private boolean newTyresReserved;
    private int removedTyreCompound;
    private int removedTyreType;
    private int removedTyreRemaining;
    private UUID pitCrewPlayerId;
    private static final int COMPLETED_LAP_LINGER_DURATION = 100;
    public static final int LAP_RESULT_NONE = 0;
    public static final int LAP_RESULT_SLOWER = 1;
    public static final int LAP_RESULT_PERSONAL_BEST = 2;
    public static final int LAP_RESULT_OVERALL_BEST = 3;

    public static final int ERS_MODE_HARVEST = 0;
    public static final int ERS_MODE_BALANCED = 1;
    public static final int ERS_MODE_ATTACK = 2;
    public static final int ERS_ACTIVITY_NEUTRAL = 0;
    public static final int ERS_ACTIVITY_HARVESTING = 1;
    public static final int ERS_ACTIVITY_DEPLOYING = 2;
    public static final int ERS_ACTIVITY_NEGATIVE = 3;
    public static final int ERS_BALANCED_CLIP_START_DEFAULT_KMH = 260;
    public static final int ERS_BALANCED_CLIP_END_DEFAULT_KMH = 315;
    public static final int ERS_HARVEST_NEGATIVE_START_DEFAULT_KMH = 260;
    public static final int ERS_HARVEST_NEGATIVE_FULL_DEFAULT_KMH = 320;
    public static final int ERS_BALANCED_START_POWER_DEFAULT_KW = 200;
    public static final int ERS_BALANCED_END_POWER_DEFAULT_KW = 0;
    public static final int ERS_HARVEST_START_POWER_DEFAULT_KW = 0;
    public static final int ERS_HARVEST_END_POWER_DEFAULT_KW = -110;
    public static final int ERS_ATTACK_POWER_DEFAULT_KW = 300;
    public static final int ERS_LICO_SPEED_THRESHOLD_DEFAULT_KMH = 260;
    public static final double ERS_LICO_STEERING_THRESHOLD_DEFAULT_DEGREES = 1.8;
    public static final double ERS_LICO_LATERAL_G_THRESHOLD_DEFAULT = 0.28;
    public static final int ERS_LICO_HARVEST_POWER_DEFAULT_KW = -350;
    public static final int ERS_LICO_BALANCED_POWER_DEFAULT_KW = -180;
    public static final int ERS_LICO_ATTACK_POWER_DEFAULT_KW = 0;
    public static final double ERS_LICO_POWER_RAMP_KW_PER_SECOND = 400.0;
    public static final int ERS_LICO_LIFT_CONFIRM_TICKS = 4;
    public static final double ERS_LICO_THROTTLE_DEADZONE = 0.03;
    public static final double ERS_LICO_BRAKE_DEADZONE = 0.02;
    public static final double ERS_CAPACITY_DEFAULT_J = 4_000_000.0;

    // Seat offset: eye height = car Y + (-0.62) + player eye height (1.62) ≈ 1.0 above ground
    private static final Vec3 SEAT_OFFSET = new Vec3(0.0, -0.76, 0.05);
    private static final Vec3[] DISMOUNT_OFFSETS = {
        new Vec3(1.1, 0.0, 0.15),
        new Vec3(-1.1, 0.0, 0.15),
        new Vec3(0.0, 0.0, 1.25),
        new Vec3(0.0, 0.0, -1.65)
    };

    private static final int REVERSE_GEAR = -1;
    private static final int NEUTRAL_GEAR = 0;
    private static final int MAX_GEAR = 8;
    private static final double SPEED_TO_BLOCKS_PER_TICK = VehiclePhysics.SPEED_TO_BLOCKS_PER_TICK;
    private static final double MAX_REASONABLE_SPEED_BLOCKS_PER_TICK = 420.0 * SPEED_TO_BLOCKS_PER_TICK;
    private static final double MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK = MAX_REASONABLE_SPEED_BLOCKS_PER_TICK + 0.35;
    private static final int CLIENT_PREDICTION_HISTORY_SIZE = 32;
    private static final int CLIENT_MAX_REPLAY_TICKS = 8;
    private static final int DRIVE_INPUT_RECONCILE_SEQUENCE_GAP = 2;
    private static final int DRIVE_INPUT_ACK_MIN_GAP_TICKS = 2;
    private static final double CLIENT_RECONCILE_POSITION_EPSILON_SQR = 1.25 * 1.25;
    private static final double CLIENT_RECONCILE_DELTA_EPSILON_SQR = 0.35 * 0.35;
    private static final float CLIENT_RECONCILE_YAW_EPSILON_DEGREES = 12.0f;
    private static final double CLIENT_RECONCILE_YAW_RATE_EPSILON = 0.50;
    private static final double PASSIVE_GROUND_DRAG = 0.92;
    private static final double PASSIVE_AIR_DRAG = 0.985;
    private static final double PASSIVE_YAW_DAMPING = 0.70;
    private static final double SAFETY_CAR_CENTERED_YAW_DAMPING_PER_SECOND = 16.0;
    private static final double SAFETY_CAR_CENTERED_YAW_DEADBAND = 0.015;
    private static final double TERRAIN_CLIMB_CLEARANCE = 0.08;
    private static final double CAR_MASS_KG = 769.0;
    private static final double GRAVITY = 9.81;
    private static final double PHYSICS_DT = 1.0 / 20.0;
    private static final int PHYSICS_SUBSTEPS = 4;
    private static final double WHEELBASE = 3.60;
    private static final double TRACK_WIDTH = 1.63;
    private static final double HALF_TRACK_WIDTH = TRACK_WIDTH * 0.5;
    private static final double FRONT_AXLE_DISTANCE = WHEELBASE * (1.0 - 0.46);
    private static final double REAR_AXLE_DISTANCE = WHEELBASE * 0.46;
    private static final VehicleProfile PROTOTYPE_PROFILE = new VehicleProfile(
        CAR_MASS_KG, WHEELBASE, TRACK_WIDTH, 0.46, 1100.0, 1.05, 4.5, 0.45, 780_000.0, 350_000.0,
        40_000.0, 0.58, 2.365, 2.475, 210_000.0, 270_000.0, 245_000.0, 315_000.0,
        Math.toRadians(34.0), Math.toRadians(2.45), 1.0, 1.0, 900.0, 4000.0, 13000.0, 15000.0,
        260.0, new double[] {900.0, 2500.0, 4000.0, 4700.0, 6500.0, 8200.0, 10500.0, 11800.0, 12600.0, 13000.0},
        new double[] {0.03, 0.10, 0.22, 0.34, 0.56, 0.75, 0.95, 1.00, 0.78, 0.42},
        60.0, new double[] {0.0, 100.0, 135.0, 170.0, 205.0, 245.0, 280.0, 320.0, 360.0},
        1.0, OWRItems.PROTOTYPE_CAR_SPAWN
    );

    private static final double YAW_INERTIA = 1100.0;
    private static final double FRONT_STATIC_WEIGHT = 0.46;
    private static final double CG_HEIGHT = 0.27;
    private static final double AIR_DENSITY = 1.225;
    private static final double DRAG_AREA = 1.05;
    private static final double DOWNFORCE_AREA = 4.5;
    private static final double FRONT_AERO_BALANCE = 0.45;
    private static final double ROLLING_RESISTANCE = 0.012;
    private static final double ASPHALT_MU_LATERAL = 2.365;
    private static final double ASPHALT_MU_LONGITUDINAL = 2.475;
    private static final double LOAD_SENSITIVITY = 0.035;
    private static final double MIN_SURFACE_MU = 0.02;
    private static final double FRONT_CORNERING_STIFFNESS = 210_000.0;
    private static final double REAR_CORNERING_STIFFNESS = 270_000.0;
    private static final double FRONT_LONGITUDINAL_STIFFNESS = 245_000.0;
    private static final double REAR_LONGITUDINAL_STIFFNESS = 315_000.0;
    private static final double PACEJKA_LONGITUDINAL_SHAPE = 1.65;
    private static final double PACEJKA_LONGITUDINAL_CURVATURE = 0.97;
    private static final double PACEJKA_LATERAL_SHAPE = 1.30;
    private static final double PACEJKA_LATERAL_CURVATURE = 0.92;
    private static final double FRONT_ROLL_STIFFNESS_SHARE = 0.53;
    private static final double REAR_ROLL_STIFFNESS_SHARE = 0.47;
    private static final double FRONT_TOE_OUT = Math.toRadians(0.12);
    private static final double REAR_TOE_IN = Math.toRadians(0.08);
    private static final double MAX_BRAKE_FORCE = 40_000.0;
    private static final double BRAKE_FRONT_BIAS = 0.58;
    private static final double MIN_POWER_SPEED = 5.0;
    private static final double PEAK_POWER_WATTS = 780_000.0;
    private static final double ERS_POWER_SHARE_WATTS = 350_000.0;
    private static final double ERS_MAX_HARVEST_PER_TICK_J = 30_000.0;
    // Setup power is the battery-side ERS power shown to the driver. Mechanical losses are
    // intentionally outside this gameplay-facing budget, otherwise a 350 kW setting stores
    // only 140 kW while still applying the full generator load at the wheels.
    private static final double ERS_RECOVERY_EFFICIENCY = 1.0;
    private static final double SURFACE_REFERENCE_MAX_GAP = 1.0;
    private static final double PIT_MARK_MAX_GAP = 1.0 / 16.0;
    private static final double SURFACE_REFERENCE_TOLERANCE = 0.08;
    private static final double IDLE_RPM = 900.0;
    private static final double LAUNCH_CLUTCH_SPEED = 0.42;
    private static final double REDLINE_RPM = 13000.0;
    private static final int CLUTCH_RELEASE_TICKS = 12;
    private static final double NEUTRAL_RPM_RISE_PER_SECOND = 18_000.0;
    private static final double NEUTRAL_RPM_DECAY_PER_SECOND = 3_800.0;
    private static final double CLUTCH_RPM_DROP_PER_SECOND = 12_000.0;
    private static final double ENGINE_BRAKE_RPM_DROP_PER_SECOND = 7_000.0;
    private static final double ENGINE_BRAKE_TORQUE_NM = 260.0;
    private static final double ENGINE_BRAKE_FULL_OVERSPEED_RATIO = 0.06;
    private static final double ENGINE_HARD_LIMIT_RPM = 15_000.0;
    private static final double ENGINE_HARD_LIMIT_FULL_OVERSPEED_RATIO = 0.10;
    private static final double ENGINE_HARD_LIMIT_GRIP_FORCE_MULTIPLIER = 1.05;
    private static final double ENGINE_HARD_LIMIT_EXTRA_GRIP_FORCE_MULTIPLIER = 0.75;
    private static final float ENGINE_OVERLOAD_DAMAGE_PER_TICK = 1.0f;
    private static final double PIT_SPEED_GOVERNOR_FULL_OVERSPEED_RATIO = 0.03;
    private static final double PIT_SPEED_GOVERNOR_MAX_POWER_WATTS = 180_000.0;
    private static final double CLUTCH_RELEASE_TRACTION_LIMIT = 0.95;
    private static final double STEERING_DEADZONE = 0.08;
    private static final double[] ENGINE_RPM_POINTS = {900.0, 2500.0, 4000.0, 4700.0, 6500.0, 8200.0, 10500.0, 11800.0, 12600.0, 13000.0};
    private static final double[] ENGINE_POWER_POINTS = {0.03, 0.10, 0.22, 0.34, 0.56, 0.75, 0.95, 1.00, 0.78, 0.42};
    private static final double LOW_SPEED_STEER_ANGLE = Math.toRadians(34.0);
    private static final double HIGH_SPEED_STEER_ANGLE = Math.toRadians(2.45);
    private static final double STEERING_HIGH_SPEED_CURVE_POWER = 0.72;
    private static final double STEERING_TRAIL_BRAKE_RELEASE = 0.35;
    private static final double TRAIL_BRAKE_REAR_PRESSURE_RELIEF = 0.42;
    private static final double TRAIL_BRAKE_REAR_RELIEF_MAX_STEER = Math.toRadians(6.0);
    private static final double FRONT_UNDERSTEER_WARNING_THRESHOLD = 0.94;
    private static final double FRONT_UNDERSTEER_WARNING_RECOVERY = 0.84;
    private static final long FRONT_UNDERSTEER_WARNING_COOLDOWN = 20L;
    private static final double ENTITY_IMPACT_MIN_SPEED = 0.16;
    private static final double ENTITY_IMPACT_SOFT_SPEED = 0.30;
    private static final double ENTITY_IMPACT_CAR_DAMAGE = 5.5;
    private static final double ENTITY_IMPACT_LIVING_DAMAGE = 40.0;
    private static final double ENTITY_IMPACT_OTHER_CAR_DAMAGE = 3.5;
    private static final long ENTITY_IMPACT_COOLDOWN_TICKS = 8L;
    private static final double COMPONENT_FRONT_THRESHOLD = 0.88;
    private static final double COMPONENT_REAR_THRESHOLD = -0.88;
    private static final double COMPONENT_SIDE_WHEEL_THRESHOLD = 0.58;
    private static final double FRONT_DAMAGE_GRIP_LOSS = 0.36;
    private static final double REAR_DAMAGE_GRIP_LOSS = 0.30;
    private static final double WHEEL_DAMAGE_GRIP_LOSS = 0.42;
    private static final double WHEEL_DAMAGE_BRAKE_LOSS = 0.55;
    private static final double WHEEL_DAMAGE_DRAG_PER_PERCENT = 0.0012;
    private static final double COMPONENT_DAMAGE_STRUCTURAL_SHARE = 0.20;
    private static final double FRONT_END_ENDURANCE_POINTS = 72.0;
    private static final double REAR_END_ENDURANCE_POINTS = 82.0;
    private static final double CHASSIS_ENDURANCE_POINTS = 165.0;
    private static final double ENGINE_ENDURANCE_POINTS = 42.0;
    private static final double SUSPENSION_ENDURANCE_POINTS = 58.0;
    private static final double DRS_DRAG_FACTOR = 0.78;
    private static final double DRS_DOWNFORCE_FACTOR = 0.72;
    private static final double STEERING_OFF_GRIP_LOCK_BONUS = 0.45;
    private static final double STEERING_OFF_GRIP_RATE_BONUS = 1.35;
    private static final double LOW_SPEED_STEERING_RACK_RATE = Math.toRadians(120.0);
    private static final double HIGH_SPEED_STEERING_RACK_RATE = Math.toRadians(4.0);
    private static final double LOW_SPEED_STEERING_CENTERING_RATE = Math.toRadians(90.0);
    private static final double HIGH_SPEED_STEERING_CENTERING_RATE = Math.toRadians(180.0);
    private static final double COUNTER_STEER_RECOVERY_LOCK = Math.toRadians(14.0);
    private static final double COUNTER_STEER_RECOVERY_RATE = Math.toRadians(180.0);
    private static final double STEERING_SPEED_SCALE = 20.0;
    private static final double SLIP_ANGLE_DEADBAND = Math.toRadians(0.15);
    private static final double FRONT_TYRE_RELAXATION_LENGTH = 0.42;
    private static final double REAR_TYRE_RELAXATION_LENGTH = 0.40;
    private static final double WHEEL_RADIUS_METERS = VehiclePhysics.NOMINAL_WHEEL_RADIUS_METERS;
    private static final double WHEEL_ROTATIONAL_INERTIA = 1.20;
    private static final double STATIC_TYRE_SPEED_THRESHOLD = 1.5;
    private static final double TYRE_INITIAL_TEMPERATURE_C = 75.0;
    private static final double ERA_SLICK_BLANKET_TEMPERATURE_C = 70.0;
    private static final double TYRE_AMBIENT_TEMPERATURE_C = VehiclePhysics.TYRE_AMBIENT_TEMPERATURE_C;
    private static final double REAR_TYRE_WEAR_RATE_MULTIPLIER = 0.75;
    private static final double TYRE_WEAR_BASE_RATE = 0.000030;
    private static final double TYRE_WEAR_SLIP_RATE = 0.000185;
    private static final double TYRE_WEAR_EXCESS_RATE = 0.000620;
    private static final double TYRE_WEAR_DIRECTION_CHANGE_RATE = 0.000300;
    private static final double TYRE_GRAIN_BUILD_RATE = 0.0048;
    private static final double TYRE_GRAIN_CLEAN_RATE = 0.0014;
    private static final double TYRE_PATCH_BUILD_RATE = 0.0065;
    private static final double TYRE_PATCH_CLEAN_RATE = 0.0020;
    private static final double TYRE_BRAKE_HEAT_POWER_PER_INPUT = 7_000.0;
    private static final double FRONT_TYRE_STATIONARY_COOLING_MULTIPLIER = 0.92;
    private static final double FRONT_TYRE_WIND_COOLING_MULTIPLIER = 1.06;
    private static final double REAR_TYRE_STATIONARY_COOLING_MULTIPLIER = 1.12;
    private static final double REAR_TYRE_WIND_COOLING_MULTIPLIER = 1.16;
    private static final double TYRE_SYNC_EPSILON_C = 0.10;
    private static final double[] TRACK_WHEEL_SIDE_OFFSETS = {-1.34, 1.34};
    private static final double[] TRACK_WHEEL_LENGTH_OFFSETS = {-2.95, 1.55};
    private static final double[] TRACK_PATCH_SIDE_OFFSETS = {-0.18, 0.0, 0.18};
    private static final double[] TRACK_PATCH_LENGTH_OFFSETS = {-0.32, 0.0, 0.32};
    private enum CarDamageComponent {
        FRONT_END,
        REAR_END,
        CHASSIS,
        ENGINE,
        FRONT_LEFT_WHEEL,
        FRONT_RIGHT_WHEEL,
        REAR_LEFT_WHEEL,
        REAR_RIGHT_WHEEL
    }

    private static final double COMPONENT_BODY_HALF_WIDTH = 0.95;
    private static final double COMPONENT_BODY_HALF_LENGTH = 2.80;
    private static final double BARRIER_COMPONENT_INSET = 0.02;
    private static final double BARRIER_ESCAPE_SEPARATION = 0.01;
    private static final double MAX_BARRIER_DEPENETRATION = 0.45;
    private static final double MARKER_GATE_TOLERANCE = 0.12;
    private static final double MARKER_GATE_REARM_DISTANCE = 0.25;
    private static final double COMPONENT_BOX_HALF_HEIGHT = 0.36;
    private static final double COMPONENT_BOX_CENTER_Y = 0.38;

    private static final CarComponentDefinition ENGINE_COMPONENT_DEFINITION =
        new CarComponentDefinition(CarDamageComponent.ENGINE, 0.0, 0.02, 0.28, 0.34);

    private static final CarComponentDefinition[] COMPONENT_DEFINITIONS = {
        new CarComponentDefinition(CarDamageComponent.FRONT_END, 0.0, 2.52, 0.78, 0.24),
        new CarComponentDefinition(CarDamageComponent.FRONT_LEFT_WHEEL, -0.73, 1.52, 0.22, 0.48),
        new CarComponentDefinition(CarDamageComponent.FRONT_RIGHT_WHEEL, 0.73, 1.52, 0.22, 0.48),
        new CarComponentDefinition(CarDamageComponent.CHASSIS, 0.0, -0.12, 0.58, 1.55),
        new CarComponentDefinition(CarDamageComponent.REAR_LEFT_WHEEL, -0.73, -1.52, 0.22, 0.48),
        new CarComponentDefinition(CarDamageComponent.REAR_RIGHT_WHEEL, 0.73, -1.52, 0.22, 0.48),
        new CarComponentDefinition(CarDamageComponent.REAR_END, 0.0, -2.54, 0.68, 0.22)
    };

    private static final CarComponentDefinition[] COMPONENT_DEFINITIONS_WITH_ENGINE = {
        COMPONENT_DEFINITIONS[0],
        COMPONENT_DEFINITIONS[1],
        COMPONENT_DEFINITIONS[2],
        ENGINE_COMPONENT_DEFINITION,
        COMPONENT_DEFINITIONS[3],
        COMPONENT_DEFINITIONS[4],
        COMPONENT_DEFINITIONS[5],
        COMPONENT_DEFINITIONS[6]
    };

    private static final CarComponentDefinition[] CAR_CONTACT_DEFINITIONS = {
        COMPONENT_DEFINITIONS[0],
        COMPONENT_DEFINITIONS[1],
        COMPONENT_DEFINITIONS[2],
        COMPONENT_DEFINITIONS[3],
        COMPONENT_DEFINITIONS[4],
        COMPONENT_DEFINITIONS[5],
        COMPONENT_DEFINITIONS[6],
        // Continuous centerline hull closes wing-to-chassis gaps during car-to-car sweeps.
        new CarComponentDefinition(CarDamageComponent.CHASSIS, 0.0, 0.0, 0.52, 2.55)
    };

    private PrototypeCarSetup setup = PrototypeCarSetup.DEFAULT;
    private double previousHorizontalSpeed;
    private double lastClimbDelta;
    private double lastGroundSnapDelta;
    private double lastTerrainPositionCorrectionY;
    private Vec3 preemptiveBarrierNormal = Vec3.ZERO;
    private Vec3 preemptiveBarrierVelocity = Vec3.ZERO;
    private Vec3 preemptiveBarrierLever = Vec3.ZERO;
    private double lapStartedAt = -1.0;
    private double lapMovementMeters;
    private boolean lapStartEligible;
    private boolean lapTimerArmed;
    private UUID lapDriverId;
    private com.openwheelracing.content.race.SurveyLapCompensator surveyCompensator;
    private com.openwheelracing.content.track.survey.SurveyRoute compensationRoute;
    private TrackDefinition.StartFinishLine compensationLine;
    private UUID compensationDriver;
    private long compensationSession;
    private boolean estimatedLapStart;
    private long finishCrossingSerial;
    private boolean configuredFinishLocked;
    private boolean acceptedPositionMovement;
    private boolean surveyRecoveryBoundary;
    private com.openwheelracing.content.race.ContinuousLapCoverage.Crossing pendingSurveyCrossing;
    private long pendingSurveyCrossingAt;
    private Vec3 lastRaceTimingPosition;
    private SurveySplitTiming surveySplits;
    private final List<Integer> surveyMiniStatuses = new ArrayList<>();
    private final List<SectorPerformance> liveSectors = new ArrayList<>();
    private List<SectorPerformance> completedSectors = List.of();
    private UUID completedSectorLayoutId;
    private long completedSectorsUntil;
    private final LapProfileCollector lapProfileCollector = new LapProfileCollector();
    private final com.openwheelracing.content.race.DrivingTelemetryRecorder drivingTelemetryRecorder = new com.openwheelracing.content.race.DrivingTelemetryRecorder();
    private final LapTelemetryRecorder lapTelemetryRecorder = new LapTelemetryRecorder(this::sampleLapTyres);
    private long lastStartFinishMarker;
    private long lastStartFinishTriggerAt = -20L;
    private String lockedStartFinishGate = "";
    private double lockedStartFinishPlane = Double.NaN;
    private boolean lockedStartFinishAxisX;
    private boolean pitLaneTimingActive;
    private boolean pitLaneSpeedReported;
    private double pitLaneTimingTicks;
    private double pitLaneProjectedDistance;
    private int pitLaneHudLingerTicks;
    private long lastLowTyreWarningAt = -200L;
    private long lastDamageWarningAt = -200L;
    private long lastFrontUndersteerWarningAt = -200L;
    private boolean frontUndersteerWarningActive;
    private long lastOffTrackCheckAt = -4L;
    // Client-side: yaw the car was at when passenger was last synced; used to detect
    // server-authoritative yaw corrections and keep the driver view aligned.
    private float clientLastSyncedCarYaw = Float.NaN;
    private int clientCurrentInputSequence;
    private final ClientPredictionFrame[] clientPredictionHistory = new ClientPredictionFrame[CLIENT_PREDICTION_HISTORY_SIZE];
    private int clientPredictionHistoryCount;
    // Checkpoint positions (packed BlockPos longs) visited in the current lap, in order
    private final java.util.LinkedList<Long> visitedCheckpoints = new java.util.LinkedList<>();
    private final java.util.HashSet<Long> visitedCheckpointSet = new java.util.HashSet<>();
    private final java.util.HashSet<String> visitedTimingSegments = new java.util.HashSet<>();
    private final java.util.HashMap<String, Integer> currentLapCumulativeBySegment = new java.util.HashMap<>();
    private final java.util.HashMap<String, Integer> currentLapMiniBySegment = new java.util.HashMap<>();
    private final java.util.HashMap<String, Integer> currentLapStatusBySegment = new java.util.HashMap<>();
    private String lastCrossedTimingSegment = "";
    private int lastTimingSegmentElapsedMillis;
    private int visitedStewardCheckpoints;
    // Last driver input received from client; cleared each tick after use
    private float inputThrottle;
    private boolean inputThrottleOverride;
    private boolean localCustomKeyboardAssist;
    private float inputBrake;
    private final EffectiveControlTelemetry effectiveControlTelemetry = new EffectiveControlTelemetry();
    private double effectiveThrottle;
    private double effectiveBrake;
    private float inputSteering;
    private boolean inputUsesKeyboardSteeringTuning;
    private boolean inputProvidesSteeringAngle;
    private BasicAiDriverIdentity basicAiIdentity;
    private boolean autonomousControlEnabled;
    private float autonomousThrottle;
    private float autonomousBrake;
    private float autonomousSteering;
    private int aiLaunchTicks;
    private int aiShiftCooldownTicks;
    private final AiGearboxPolicy aiGearboxPolicy = new AiGearboxPolicy();
    private double keyboardLowSpeedSteeringRate = 1.0;
    private double keyboardHighSpeedSteeringRate = 1.0;
    private double keyboardLowSpeedCenteringRate = 1.0;
    private double keyboardHighSpeedCenteringRate = 1.0;
    private double keyboardLowSpeedSteeringGain = 1.0;
    private double keyboardHighSpeedSteeringGain = 1.0;
    private double keyboardSpeedResponseCurve = 1.0;
    private double tractionControlStrength = 0.35;
    private double tractionControlEnvelope = 1.02;
    private double absEnvelope = 0.98;
    private double keyboardStabilityAssistStrength = 0.65;
    private double brakingYawAdjustment = 1.0;
    private double neutralYawAdjustment = 1.0;
    private double throttleYawAdjustment = 1.0;
    private int lastAcceptedInputSequence;
    private int lastAckedInputSequence;
    private long lastDriveInputAckAt = -DRIVE_INPUT_ACK_MIN_GAP_TICKS;
    private boolean driveInputAckRequested;
    private boolean hasAcceptedInputSequence;
    private long lastMovementWarningAt = -200L;
    private final java.util.HashMap<Integer, Long> lastEntityImpactById = new java.util.HashMap<>();
    private CarContact pendingCarContact;
    private Vec3 blockImpactIncoming = Vec3.ZERO;
    private Vec3 carContactIncoming = Vec3.ZERO;
    private double slipstreamCoolingMultiplier = 1.0;
    private double carContactYawRate;
    private Vec3 barrierRequestedMovement = Vec3.ZERO;
    private float barrierMovementHeading;
    private boolean reportedBarrierContact;

    private boolean reportedCarContact;

    private boolean wasRiddenLastTick;
    private boolean destructionTriggered;
    private double steeringAngle;
    private double frontSteeringOffGripRelief;
    private static final EntityDataAccessor<Boolean> RECOVERING = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> AUTO_SHIFT_ALLOWED = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> TYRES_FITTED = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> ENGINE_SOUND_POWER = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> COCKPIT_BRAKE_PRESSURE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COCKPIT_BRAKE_BIAS_TRIM = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COCKPIT_STEERING_RATIO = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> TREAD_WHEEL_SPEEDS = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> TREAD_CONTAMINATION = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> ERA_BRAKE_PROFILE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> TRACK_TYRE_PRESSURE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> ERA_THROTTLE_PROFILE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Float> TYRE_BLISTER_FL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_BLISTER_FR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_BLISTER_RL = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TYRE_BLISTER_RR = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> OVERTAKE_POWER_KW = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> ERA_STEERING_PROFILE = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> ERA_TRAIL_BRAKING = SynchedEntityData.defineId(OpenwheelCarEntity.class, EntityDataSerializers.INT);
    private static final java.util.List<EntityDataAccessor<Float>> TYRE_BLISTER_DATA =
        java.util.List.of(TYRE_BLISTER_FL, TYRE_BLISTER_FR, TYRE_BLISTER_RL, TYRE_BLISTER_RR);
    private boolean legacyRemovedTyreReturnPending;
    private UUID recoveryOwner;
    private boolean recoveryLowering;
    private float recoveryYaw;

    private double yawRate;
    private float terrainBumpPitch;
    private float previousTerrainBumpPitch;

    public float getTerrainBumpPitch(float partialTick) {
        return previousTerrainBumpPitch + (terrainBumpPitch - previousTerrainBumpPitch) * partialTick;
    }

    private int clutchReleaseTicks;
    private int clutchReleaseRpm;
    private double relaxedFlLatForce;
    private double relaxedFrLatForce;
    private double relaxedRlLatForce;
    private double relaxedRrLatForce;
    private double wheelAngularSpeedFl;
    private double wheelAngularSpeedFr;
    private double wheelAngularSpeedRl;
    private double wheelAngularSpeedRr;
    private boolean wheelAngularSpeedsInitialized;
    private boolean recoveringDrivenWheelspin;
    private double tyreTemperatureFlC = TYRE_INITIAL_TEMPERATURE_C;
    private double tyreTemperatureFrC = TYRE_INITIAL_TEMPERATURE_C;
    private double tyreTemperatureRlC = TYRE_INITIAL_TEMPERATURE_C;
    private double tyreTemperatureRrC = TYRE_INITIAL_TEMPERATURE_C;
    private double tyreCarcassTemperatureFlC = TYRE_INITIAL_TEMPERATURE_C;
    private double tyreCarcassTemperatureFrC = TYRE_INITIAL_TEMPERATURE_C;
    private double tyreCarcassTemperatureRlC = TYRE_INITIAL_TEMPERATURE_C;
    private double tyreCarcassTemperatureRrC = TYRE_INITIAL_TEMPERATURE_C;
    private double tyreSlipExposureFl;
    private double tyreSlipExposureFr;
    private double tyreSlipExposureRl;
    private double tyreSlipExposureRr;
    private float previousTyreForceLongFl;
    private float previousTyreForceLatFl;
    private float previousTyreForceLongFr;
    private float previousTyreForceLatFr;
    private float previousTyreForceLongRl;
    private float previousTyreForceLatRl;
    private float previousTyreForceLongRr;
    private float previousTyreForceLatRr;
    private boolean previousTyreForcesInitialized;
    private float lastSyncedTyreTemperatureFlC = (float) TYRE_INITIAL_TEMPERATURE_C;
    private float lastSyncedTyreTemperatureFrC = (float) TYRE_INITIAL_TEMPERATURE_C;
    private float lastSyncedTyreTemperatureRlC = (float) TYRE_INITIAL_TEMPERATURE_C;
    private float lastSyncedTyreTemperatureRrC = (float) TYRE_INITIAL_TEMPERATURE_C;
    private double tyreGraining;
    private double tyrePatching;
    private final double[] eraTyreGrain = new double[4];
    private final double[] eraTyreBlister = new double[4];
    private final double[] eraTyreContamination = new double[4];
    private double debugVelocityLong;
    private double debugVelocityLat;
    private double debugDriveForce;
    private double debugDragForce;
    private double debugFlLatForce;
    private double debugFrLatForce;
    private double debugRlLatForce;
    private double debugRrLatForce;
    private double debugFlLongForce;
    private double debugFrLongForce;
    private double debugRlLongForce;
    private double debugRrLongForce;
    private double debugFlLoad;
    private double debugFrLoad;
    private double debugRlLoad;
    private double debugRrLoad;
    private double debugFlDemand;
    private double debugFrDemand;
    private double debugRlDemand;
    private double debugRrDemand;
    private double debugFlSlipAngle;
    private double debugFrSlipAngle;
    private double debugRlSlipAngle;
    private double debugRrSlipAngle;
    private long lastTyreSmokeTick = Long.MIN_VALUE;
    private double debugFlPatchLongitudinalSpeed;
    private double debugFrPatchLongitudinalSpeed;
    private double debugRlPatchLongitudinalSpeed;
    private double debugRrPatchLongitudinalSpeed;
    private double debugDownforce;
    private double ersLiftAndCoastPowerWatts;
    private int ersLiftConfirmTicks;
    private boolean ersLiftAndCoastArmed;
    private PhysicsTelemetryLogger physicsTelemetryLogger;
    private PhysicsTelemetryLogger.ThermalSample[] thermalTelemetrySamples;
    private boolean clientPhysicsTelemetryTick;
    private HandlingTrace handlingTrace;

    public void startHandlingTrace() {
        if (!level().isClientSide()) throw new IllegalStateException("Handling capture is client-only");
        if (handlingTrace != null) throw new IllegalStateException("A handling capture is already active");
        handlingTrace = new HandlingTrace();
        captureHandlingEvent("start");
    }

    public Path saveHandlingTrace(Path directory) throws IOException {
        if (handlingTrace == null) throw new IllegalStateException("No handling capture is active");
        captureHandlingEvent("stop");
        Path path = directory.resolve("handling-" + java.util.UUID.randomUUID() + ".csv");
        handlingTrace.save(path);
        handlingTrace = null;
        return path;
    }

    public void markHandlingTrace() {
        if (handlingTrace == null) throw new IllegalStateException("No handling capture is active");
        captureHandlingEvent("driver_mark");
    }

    private void captureHandlingEvent(String event) {
        if (handlingTrace == null) return;
        Vec3 v = getDeltaMovement();
        if (event.equals("start") || event.equals("stop")) {
            handlingTrace.add("# data_ids: surface_avg=" + TYRE_TEMPERATURE.id()
                + ";surface_fl=" + TYRE_TEMPERATURE_FL.id() + ";surface_fr=" + TYRE_TEMPERATURE_FR.id()
                + ";surface_rl=" + TYRE_TEMPERATURE_RL.id() + ";surface_rr=" + TYRE_TEMPERATURE_RR.id()
                + ";carcass_fl=" + TYRE_CARCASS_TEMPERATURE_FL.id() + ";carcass_fr=" + TYRE_CARCASS_TEMPERATURE_FR.id()
                + ";carcass_rl=" + TYRE_CARCASS_TEMPERATURE_RL.id() + ";carcass_rr=" + TYRE_CARCASS_TEMPERATURE_RR.id()
                + ";damage=" + DAMAGE.id() + ";bop_weight=" + BOP_WEIGHT_MULTIPLIER.id()
                + ";bop_power=" + BOP_POWER_MULTIPLIER.id());
        }
        handlingTrace.add(event + "," + tickCount + "," + rollbackClientEpoch + "," + rollbackClientFrame + ","
            + rollbackClientCorrection + "," + getX() + "," + getY() + "," + getZ() + ","
            + v.x + "," + v.y + "," + v.z + "," + getYRot() + "," + yawRate + "," + steeringAngle + ","
            + ((tyreTemperatureFlC + tyreTemperatureFrC) * 0.5) + ","
            + ((tyreTemperatureRlC + tyreTemperatureRrC) * 0.5) + ","
            + ((tyreCarcassTemperatureFlC + tyreCarcassTemperatureFrC) * 0.5) + ","
            + ((tyreCarcassTemperatureRlC + tyreCarcassTemperatureRrC) * 0.5) + ","
            + getDamagePercent() + ","
            + ((entityData.get(TYRE_CARCASS_TEMPERATURE_FL) + entityData.get(TYRE_CARCASS_TEMPERATURE_FR)) * 0.5) + ","
            + ((entityData.get(TYRE_CARCASS_TEMPERATURE_RL) + entityData.get(TYRE_CARCASS_TEMPERATURE_RR)) * 0.5) + ","
            + tyreGraining + "," + tyrePatching + "," + debugFlLatForce + "," + debugFrLatForce + ","
            + debugRlLatForce + "," + debugRrLatForce);
    }

    public Path startPhysicsTelemetry() throws IOException {
        stopPhysicsTelemetry();
        if (level().getServer() == null) {
            throw new IOException("No authoritative server is available");
        }
        physicsTelemetryLogger = PhysicsTelemetryLogger.start(level().getServer(), getUUID());
        thermalTelemetrySamples = new PhysicsTelemetryLogger.ThermalSample[4];
        return physicsTelemetryLogger.path();
    }

    public Path startClientPhysicsTelemetry(Path directory) throws IOException {
        if (!level().isClientSide()) throw new IOException("Client physics recording requires the local car");
        stopPhysicsTelemetry();
        physicsTelemetryLogger = PhysicsTelemetryLogger.start(directory, getUUID());
        thermalTelemetrySamples = new PhysicsTelemetryLogger.ThermalSample[4];
        return physicsTelemetryLogger.path();
    }

    public Path flushPhysicsTelemetry() throws IOException {
        if (physicsTelemetryLogger == null) {
            throw new IOException("Physics telemetry is not active");
        }
        physicsTelemetryLogger.flush();
        return physicsTelemetryLogger.path();
    }

    public Path stopPhysicsTelemetry() throws IOException {
        if (physicsTelemetryLogger == null) {
            return null;
        }
        PhysicsTelemetryLogger logger = physicsTelemetryLogger;
        physicsTelemetryLogger = null;
        thermalTelemetrySamples = null;
        logger.close();
        return logger.path();
    }

    public boolean isPhysicsTelemetryActive() {
        return physicsTelemetryLogger != null;
    }

    public long getPhysicsTelemetrySampleCount() {
        return physicsTelemetryLogger == null ? 0L : physicsTelemetryLogger.samples();
    }


    private static final java.util.List<EntityDataAccessor<?>> ROLLBACK_PHYSICS_DATA = java.util.List.of(
        GEAR, RPM, SPEED, DAMAGE, DAMAGE_FRONT_END,
        DAMAGE_REAR_END, DAMAGE_CHASSIS, DAMAGE_ENGINE, DAMAGE_WHEEL_FL, DAMAGE_WHEEL_FR,
        DAMAGE_WHEEL_RL, DAMAGE_WHEEL_RR, TYRE_WEAR, TYRE_WEAR_FL, TYRE_WEAR_FR,
        TYRE_WEAR_RL, TYRE_WEAR_RR, TYRE_SLIP, TYRE_SCRUB_SPEED_FL, TYRE_SCRUB_SPEED_FR,
        TYRE_SCRUB_SPEED_RL, TYRE_SCRUB_SPEED_RR, TYRE_TEMPERATURE, TYRE_TEMPERATURE_FL, TYRE_TEMPERATURE_FR,
        TYRE_TEMPERATURE_RL, TYRE_TEMPERATURE_RR, TYRE_CARCASS_TEMPERATURE_FL, TYRE_CARCASS_TEMPERATURE_FR, TYRE_CARCASS_TEMPERATURE_RL,
        TYRE_CARCASS_TEMPERATURE_RR, ABS_ENABLED, TRACTION_CONTROL_ENABLED, TYRE_COMPOUND, TYRE_TYPE,
        DRS_ACTIVE, ERS_MODE, ERS_ENERGY, ERS_ACTIVITY, ERS_POWER_KW,
        ERS_BALANCED_CLIP_START, ERS_BALANCED_CLIP_END, ERS_HARVEST_NEGATIVE_START, ERS_HARVEST_NEGATIVE_FULL, ERS_BALANCED_START_POWER,
        ERS_BALANCED_END_POWER, ERS_HARVEST_START_POWER, ERS_HARVEST_END_POWER, ERS_CAPACITY, ERS_ATTACK_POWER,
        ERS_LICO_SPEED_THRESHOLD, ERS_LICO_STEERING_THRESHOLD, ERS_LICO_LATERAL_G_THRESHOLD, ERS_LICO_HARVEST_POWER, ERS_LICO_BALANCED_POWER,
        ERS_LICO_ATTACK_POWER, BOP_WEIGHT_MULTIPLIER, BOP_POWER_MULTIPLIER,
        COCKPIT_BRAKE_PRESSURE, COCKPIT_BRAKE_BIAS_TRIM, COCKPIT_STEERING_RATIO, ERA_BRAKE_PROFILE, ERA_THROTTLE_PROFILE, ERA_STEERING_PROFILE, ERA_TRAIL_BRAKING,
        TYRE_BLISTER_FL, TYRE_BLISTER_FR, TYRE_BLISTER_RL, TYRE_BLISTER_RR, OVERTAKE_POWER_KW);

    private <T> SynchedEntityData.DataValue<T> rollbackDataValue(EntityDataAccessor<T> accessor) {
        return SynchedEntityData.DataValue.create(accessor, entityData.get(accessor));
    }

    private final VehicleBlockRollback blockRollback = new VehicleBlockRollback(this);
    private final AcceptedClientMotion acceptedClientMotion;
    private double acceptedMotionStart = Double.NaN;
    private double acceptedMotionEnd = Double.NaN;
    private boolean rollbackReplay;
    private int rollbackClientEpoch;
    private boolean rollbackClientBridge;
    private boolean rollbackServerControlled;
    private final ClientMotionResumeGate clientMotionResumeGate = new ClientMotionResumeGate();
    private int rollbackClientFrame;
    private int rollbackClientCorrection;
    private long rollbackClientIncident = -1;
    private boolean rollbackClientChecking;
    private final MotionCorrectionBlend correctionBlend = new MotionCorrectionBlend();

    public Vec3 correctionRenderOffset() {
        if (!level().isClientSide()) return Vec3.ZERO;
        long now = System.nanoTime();
        return new Vec3(correctionBlend.sample(now, 0), correctionBlend.sample(now, 1), correctionBlend.sample(now, 2));
    }

    public float correctionRenderYaw() {
        return level().isClientSide() ? (float) correctionBlend.sample(System.nanoTime(), 3) : 0;
    }

    public void clearCorrectionRenderOffset() { correctionBlend.clear(); }

    private int rollbackLastReconciledFrame;
    private VehicleRollbackNetwork.Update rollbackQueuedReconcile;
    private final java.util.LinkedHashMap<Integer, ClientRollbackFrame> rollbackClientFrames = new java.util.LinkedHashMap<>();
    private record ClientRollbackFrame(VehicleRollbackNetwork.Frame input, RollbackMotion motion) {}

    public int getRollbackFrameSequence() { return rollbackClientFrame; }
    public int getRollbackEpoch() { return level().isClientSide() ? rollbackClientEpoch
        : acceptedClientMotion.engaged() ? acceptedClientMotion.epoch() : blockRollback.epoch(); }
    public boolean acceptsRollbackEpoch(int epoch) { return epoch == getRollbackEpoch(); }
    public boolean isRecoveryActive() { return entityData.get(RECOVERING); }
    public boolean usesFramedVehicleMovement() { return level().isClientSide() ? rollbackClientBridge
        : acceptedClientMotion.engaged() || blockRollback.active()
            || getControllingPassenger() instanceof ServerPlayer player
                && com.openwheelracing.network.TechnicalRulesNetwork.hasSession(player.getUUID()); }
    public void acceptRollbackFrame(VehicleRollbackNetwork.Frame frame) {
        blockRollback.accept(frame);
    }

    public record RollbackMotion(Vec3 position, Vec3 velocity, float yaw, boolean grounded, int tick,
                                 double[] state, int[] counters) {}
    public static int rollbackStateSize() { return VehicleRollbackNetwork.MOTION_STATE_SIZE; }
    public static int rollbackCounterSize() { return VehicleRollbackNetwork.MOTION_COUNTER_SIZE; }

    RollbackMotion captureRollbackMotion() {
        return new RollbackMotion(position(), getDeltaMovement(), getYRot(), onGround(), tickCount,
            new double[] {
                keyboardLowSpeedSteeringRate, keyboardHighSpeedSteeringRate, keyboardLowSpeedCenteringRate, keyboardHighSpeedCenteringRate,
                keyboardLowSpeedSteeringGain, keyboardHighSpeedSteeringGain, keyboardSpeedResponseCurve, tractionControlStrength,
                tractionControlEnvelope, absEnvelope, keyboardStabilityAssistStrength, brakingYawAdjustment,
                neutralYawAdjustment, throttleYawAdjustment, steeringAngle, frontSteeringOffGripRelief,
                yawRate, relaxedFlLatForce, relaxedFrLatForce, relaxedRlLatForce,
                relaxedRrLatForce, wheelAngularSpeedFl, wheelAngularSpeedFr, wheelAngularSpeedRl,
                wheelAngularSpeedRr, tyreTemperatureFlC, tyreTemperatureFrC, tyreTemperatureRlC,
                tyreTemperatureRrC, tyreCarcassTemperatureFlC, tyreCarcassTemperatureFrC, tyreCarcassTemperatureRlC,
                tyreCarcassTemperatureRrC, tyreSlipExposureFl, tyreSlipExposureFr, tyreSlipExposureRl,
                tyreSlipExposureRr, tyreGraining, tyrePatching, debugVelocityLong,
                debugVelocityLat, debugFlSlipAngle, debugFrSlipAngle, debugRlSlipAngle,
                debugRrSlipAngle, ersLiftAndCoastPowerWatts, previousTyreForceLongFl, previousTyreForceLatFl,
                previousTyreForceLongFr, previousTyreForceLatFr, previousTyreForceLongRl, previousTyreForceLatRl,
                previousTyreForceLongRr, previousTyreForceLatRr, entityData.get(ERS_ENERGY),
                debugFlLatForce, debugFrLatForce, debugRlLatForce, debugRrLatForce,
                debugFlLongForce, debugFrLongForce, debugRlLongForce, debugRrLongForce,
                debugDownforce, debugDriveForce, debugDragForce,
                getTyreWearFlPercent(), getTyreWearFrPercent(), getTyreWearRlPercent(), getTyreWearRrPercent(), entityData.get(ERS_POWER_KW), carContactIncoming.x, carContactIncoming.z, carContactYawRate,
                barrierRequestedMovement.x, barrierRequestedMovement.y, barrierRequestedMovement.z, barrierMovementHeading,
                effectiveThrottle, effectiveBrake,
                eraTyreGrain[0], eraTyreGrain[1], eraTyreGrain[2], eraTyreGrain[3],
                eraTyreBlister[0], eraTyreBlister[1], eraTyreBlister[2], eraTyreBlister[3],
                eraTyreContamination[0], eraTyreContamination[1], eraTyreContamination[2], eraTyreContamination[3]},
            new int[] {clutchReleaseTicks, clutchReleaseRpm, ersLiftConfirmTicks, (wheelAngularSpeedsInitialized ? 1 : 0), (previousTyreForcesInitialized ? 1 : 0), (ersLiftAndCoastArmed ? 1 : 0), getGear(), getRpm(), isAbsEnabled() ? 1 : 0, isTractionControlEnabled() ? 1 : 0,
                isDrsActive() ? 1 : 0, getErsMode(), entityData.get(ERS_ACTIVITY), getTyreCompound(), getTyreType().id(), hasTyres() ? 1 : 0, reportedCarContact ? 1 : 0, reportedBarrierContact ? 1 : 0, recoveringDrivenWheelspin ? 1 : 0});
    }

    void restoreRollbackMotion(RollbackMotion m) {
        setPos(m.position());
        setDeltaMovement(m.velocity());
        entityData.set(SPEED, (float) (m.velocity().horizontalDistance() * VehiclePhysics.KMH_PER_BLOCK_PER_TICK));
        setYRot(m.yaw());
        setOnGround(m.grounded());
        keyboardLowSpeedSteeringRate = m.state()[0];
        keyboardHighSpeedSteeringRate = m.state()[1];
        keyboardLowSpeedCenteringRate = m.state()[2];
        keyboardHighSpeedCenteringRate = m.state()[3];
        keyboardLowSpeedSteeringGain = m.state()[4];
        keyboardHighSpeedSteeringGain = m.state()[5];
        keyboardSpeedResponseCurve = m.state()[6];
        tractionControlStrength = m.state()[7];
        tractionControlEnvelope = m.state()[8];
        absEnvelope = m.state()[9];
        keyboardStabilityAssistStrength = m.state()[10];
        brakingYawAdjustment = m.state()[11];
        neutralYawAdjustment = m.state()[12];
        throttleYawAdjustment = m.state()[13];
        steeringAngle = m.state()[14];
        frontSteeringOffGripRelief = m.state()[15];
        yawRate = m.state()[16];
        relaxedFlLatForce = m.state()[17];
        relaxedFrLatForce = m.state()[18];
        relaxedRlLatForce = m.state()[19];
        relaxedRrLatForce = m.state()[20];
        wheelAngularSpeedFl = m.state()[21];
        wheelAngularSpeedFr = m.state()[22];
        wheelAngularSpeedRl = m.state()[23];
        wheelAngularSpeedRr = m.state()[24];
        tyreTemperatureFlC = m.state()[25];
        tyreTemperatureFrC = m.state()[26];
        tyreTemperatureRlC = m.state()[27];
        tyreTemperatureRrC = m.state()[28];
        tyreCarcassTemperatureFlC = m.state()[29];
        tyreCarcassTemperatureFrC = m.state()[30];
        tyreCarcassTemperatureRlC = m.state()[31];
        tyreCarcassTemperatureRrC = m.state()[32];
        tyreSlipExposureFl = m.state()[33];
        tyreSlipExposureFr = m.state()[34];
        tyreSlipExposureRl = m.state()[35];
        tyreSlipExposureRr = m.state()[36];
        tyreGraining = m.state()[37];
        tyrePatching = m.state()[38];
        debugVelocityLong = m.state()[39];
        debugVelocityLat = m.state()[40];
        debugFlSlipAngle = m.state()[41];
        debugFrSlipAngle = m.state()[42];
        debugRlSlipAngle = m.state()[43];
        debugRrSlipAngle = m.state()[44];
        ersLiftAndCoastPowerWatts = m.state()[45];
        previousTyreForceLongFl = (float) m.state()[46];
        previousTyreForceLatFl = (float) m.state()[47];
        previousTyreForceLongFr = (float) m.state()[48];
        previousTyreForceLatFr = (float) m.state()[49];
        previousTyreForceLongRl = (float) m.state()[50];
        previousTyreForceLatRl = (float) m.state()[51];
        previousTyreForceLongRr = (float) m.state()[52];
        previousTyreForceLatRr = (float) m.state()[53];
        setErsEnergyJoules(Math.min(entityData.get(ERS_ENERGY), m.state()[54]));
        debugFlLatForce = m.state()[55]; debugFrLatForce = m.state()[56];
        debugRlLatForce = m.state()[57]; debugRrLatForce = m.state()[58];
        debugFlLongForce = m.state()[59]; debugFrLongForce = m.state()[60];
        debugRlLongForce = m.state()[61]; debugRrLongForce = m.state()[62];
        debugDownforce = m.state()[63]; debugDriveForce = m.state()[64]; debugDragForce = m.state()[65];
        setTyreWearPercents((float) m.state()[66], (float) m.state()[67], (float) m.state()[68], (float) m.state()[69]);
        clutchReleaseTicks = m.counters()[0];
        clutchReleaseRpm = m.counters()[1];
        ersLiftConfirmTicks = m.counters()[2];
        wheelAngularSpeedsInitialized = m.counters()[3] != 0;
        previousTyreForcesInitialized = m.counters()[4] != 0;
        ersLiftAndCoastArmed = m.counters()[5] != 0;
        entityData.set(GEAR, m.counters()[6]);
        entityData.set(RPM, m.counters()[7]);
        entityData.set(ABS_ENABLED, m.counters()[8] != 0);
        entityData.set(TRACTION_CONTROL_ENABLED, m.counters()[9] != 0);
        entityData.set(DRS_ACTIVE, m.counters()[10] != 0);
        entityData.set(ERS_MODE, m.counters()[11]);
        entityData.set(ERS_ACTIVITY, m.counters()[12]);
        entityData.set(TYRE_COMPOUND, m.counters()[13]);
        entityData.set(TYRE_TYPE, normalizeTyreType(com.openwheelracing.content.car.TyreType.fromId(m.counters()[14])).id());
        entityData.set(TYRES_FITTED, m.counters()[15] != 0);
        entityData.set(ERS_POWER_KW, (float) m.state()[70]);
        carContactIncoming = new Vec3(m.state()[71], 0, m.state()[72]);
        reportedCarContact = m.counters()[16] != 0;
        carContactYawRate = m.state()[73];
        barrierRequestedMovement = new Vec3(m.state()[74], m.state()[75], m.state()[76]);
        barrierMovementHeading = (float) m.state()[77];
        effectiveThrottle = m.state()[78];
        effectiveBrake = m.state()[79];
        System.arraycopy(m.state(), 80, eraTyreGrain, 0, 4);
        System.arraycopy(m.state(), 84, eraTyreBlister, 0, 4);
        syncTyreBlistering();
        System.arraycopy(m.state(), 88, eraTyreContamination, 0, 4);
        reportedBarrierContact = m.counters()[17] != 0;
        recoveringDrivenWheelspin = m.counters()[18] != 0;
        horizontalCollision = false;
        verticalCollision = false;
        clearPreemptiveBarrierImpact();
        entityData.set(SPEED, (float) (m.velocity().horizontalDistance() * 72.0));
        for (Entity rider : getPassengers()) positionRider(rider);
    }

    record RollbackCheckpoint(RollbackMotion motion,
            java.util.List<SynchedEntityData.DataValue<?>> data, PrototypeCarSetup setup,
            long finishSerial, int checkpoints, int physicalCheckpoints, int timingSegments,
            double lapStart, double lapDistance, boolean clean, boolean customAssist) {}

    RollbackCheckpoint captureRollbackCheckpoint() {
        java.util.List<SynchedEntityData.DataValue<?>> values = new java.util.ArrayList<>(ROLLBACK_PHYSICS_DATA.size());
        for (var accessor : ROLLBACK_PHYSICS_DATA) values.add(rollbackDataValue(accessor));
        return new RollbackCheckpoint(captureRollbackMotion(), java.util.List.copyOf(values), setup,
            finishCrossingSerial, visitedStewardCheckpoints, visitedCheckpoints.size(), visitedTimingSegments.size(),
            lapStartedAt, lapMovementMeters, !horizontalCollision && onGround(), usesCustomKeyboardAssist());
    }

    OpenwheelCarEntity replayVehicle(RollbackCheckpoint checkpoint) {
        Entity created = getType().create(level(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (!(created instanceof OpenwheelCarEntity ghost)) throw new IllegalStateException("Missing replay vehicle factory");
        ghost.rollbackReplay = true;
        ghost.localCustomKeyboardAssist = checkpoint.customAssist();
        ghost.setUUID(getUUID()); // Keep seeded loose-surface pulses identical.
        ghost.entityData.assignValues(checkpoint.data());
        ghost.setup = checkpoint.setup();
        ghost.restoreRollbackMotion(checkpoint.motion());
        ghost.tickCount = checkpoint.motion().tick();
        return ghost;
    }

    boolean validRollbackGear(VehicleRollbackNetwork.Frame frame) {
        return clampGear(frame.gear()) == frame.gear() && Math.abs(frame.gear() - getGear()) <= 1;
    }

    boolean replayRollbackFrame(VehicleRollbackNetwork.Frame frame) {
        tickCount++;
        int gear = clampGear(frame.gear());
        if (!validRollbackGear(frame)) return false;
        setGear(gear);
        tickMovement(frame.throttle(), frame.brake(), frame.steering(), frame.keyboard(), false, false, frame.throttleOverride());
        return !horizontalCollision && !isRemoved();
    }

    boolean rollbackTimingCompatible(RollbackCheckpoint checkpoint) {
        return finishCrossingSerial == checkpoint.finishSerial()
            && visitedStewardCheckpoints == checkpoint.checkpoints()
            && visitedCheckpoints.size() == checkpoint.physicalCheckpoints()
            && visitedTimingSegments.size() == checkpoint.timingSegments()
            && lapStartedAt == checkpoint.lapStart() && !pitLaneTimingActive
            && !entityData.get(RECOVERING);
    }

    public String rollbackDiagnostics() {
        return acceptedClientMotion.engaged() ? acceptedClientMotion.diagnostics() : blockRollback.diagnostics();
    }

    public boolean isDrivingSuspended() {
        return isRecoveryActive() || isInPitStop() || !hasTyres() || level().isClientSide() && rollbackServerControlled;
    }

    private boolean usesAcceptedClientMotion() {
        return acceptedClientMotion.engaged() || getControllingPassenger() instanceof ServerPlayer player
            && com.openwheelracing.network.TechnicalRulesNetwork.hasSession(player.getUUID());
    }

    private void syncServerOperation(boolean release) {
        if (!level().isClientSide() && usesAcceptedClientMotion()) acceptedClientMotion.serverOperation(release && !isInPitStop() && !isRecoveryActive() && hasTyres());
    }

    public void acceptClientMotionFrame(VehicleRollbackNetwork.Frame frame) {
        acceptedClientMotion.offer(frame);
    }

    boolean clientMotionPathClear(Vec3 before, Vec3 delta, float heading) {
        return clientMotionPathClear(before, delta, heading, null);
    }

    // Solid contact belongs to the driving client, including escape from an embedded pose.
    // Replaying collision geometry here can repeatedly stop and pin that client inside a wall.
    boolean clientMotionAreaLoaded(Vec3 delta) {
        AABB sweep = componentBoundingBox(this).expandTowards(delta).inflate(0.05);
        return level().hasChunksAt(BlockPos.containing(sweep.minX, sweep.minY, sweep.minZ),
                BlockPos.containing(sweep.maxX, sweep.maxY, sweep.maxZ))
            && level().getWorldBorder().isWithinBounds(getBoundingBox().move(delta));
    }

    boolean clientMotionPathClear(Vec3 before, Vec3 delta, float heading, @Nullable RollbackMotion report) {
        if (!clientMotionAreaLoaded(delta)) return false;
        if (report != null && report.counters()[17] != 0 && acceptsBarrierSlide(before, delta, report)) return true;
        var barrier = firstBarrierContact(before, delta, heading);
        if (barrier != null && barrier.time() < 1.0 - 1.0E-4) return false;
        Vec3 allowed = Entity.collideBoundingBox(this, delta, getBoundingBox(), level(), java.util.List.of());
        if (allowed.distanceToSqr(delta) < 1.0E-6) return true;
        // The driving solver follows the floor contour, rather than cutting diagonally through a step.
        Vec3 followed = terrainFollowingMovement(before, new Vec3(delta.x, 0, delta.z), heading, false);
        return followed != null && followed.distanceToSqr(delta) < 1.0E-6
            && !emptyShapeBlockIntersectsMovement(before, followed);
    }

    private boolean acceptsBarrierSlide(Vec3 before, Vec3 actual, RollbackMotion report) {
        Vec3 requested = new Vec3(report.state()[74], report.state()[75], report.state()[76]);
        if (requested.horizontalDistance() > MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK + 1e-6 || Math.abs(requested.y) > 8) return false;
        var contact = firstBarrierContact(before, requested, (float) report.state()[77]);
        if (contact == null) return false;
        double travel = Math.max(0, contact.time() - 1e-4);
        Vec3 toContact = barrierToContact(before, requested.scale(travel));
        Vec3 slide = barrierSlideWithSeparation(requested.scale(1 - travel), contact.normal(), contact.time(), contact.penetration());
        AABB atContact = getBoundingBox().move(before.subtract(position())).move(toContact);
        Vec3 allowed = readOnlyStepMovement(slide, atContact);
        Vec3 expected = toContact.add(allowed);
        // The driving solver may snap down from a kerb after sliding; include that same bounded floor check.
        if (requested.y < -.02 && Math.abs(allowed.y - slide.y) < 1e-9 && expected.y >= -maxUpStep()) {
            double distance = maxUpStep() + .05;
            double snap = Entity.collideBoundingBox(this, new Vec3(0, -distance, 0),
                getBoundingBox().move(before.subtract(position())).move(expected), level(), java.util.List.of()).y;
            if (snap < -.02 && snap > -distance + 1e-9) expected = expected.add(0, snap, 0);
        }
        // Match the actual clip-then-slide path, not a chord through the barrier or the previous heading.
        return expected.distanceToSqr(actual) <= 1e-6;
    }

    /** Read-only counterpart of vanilla step selection, used only for a reported barrier contact. */
    private Vec3 readOnlyStepMovement(Vec3 requested, AABB start) {
        Vec3 clipped = Entity.collideBoundingBox(this, requested, start, level(), java.util.List.of());
        boolean floor = requested.y < 0 && requested.y != clipped.y;
        if (!(floor || onGround()) || requested.x == clipped.x && requested.z == clipped.z) return clipped;
        AABB base = floor ? start.move(0, clipped.y, 0) : start;
        AABB sweep = base.expandTowards(requested.x, maxUpStep(), requested.z);
        if (!floor) sweep = sweep.expandTowards(0, -1e-5, 0);
        var heights = new java.util.TreeSet<Float>();
        for (var shape : level().getBlockCollisions(this, sweep)) {
            for (double y : shape.getCoords(Direction.Axis.Y)) {
                float height = (float) (y - base.minY);
                if (height >= 0 && height <= maxUpStep() && height != (float) clipped.y) heights.add(height);
            }
        }
        for (float height : heights) {
            Vec3 stepped = Entity.collideBoundingBox(this, new Vec3(requested.x, height, requested.z),
                base, level(), java.util.List.of());
            if (stepped.horizontalDistanceSqr() > clipped.horizontalDistanceSqr())
                return stepped.subtract(0, start.minY - base.minY, 0);
        }
        return clipped;
    }

    private Vec3 barrierToContact(Vec3 before, Vec3 requested) {
        if (requested.y == 0) return requested;
        AABB start = getBoundingBox().move(before.subtract(position()));
        double vertical = Entity.collideBoundingBox(this, new Vec3(0, requested.y, 0), start, level(),
            java.util.List.of()).y;
        return new Vec3(requested.x, vertical, requested.z);
    }

    private static Vec3 barrierSlide(Vec3 remaining, Vec3 normal) {
        Vec3 tangent = remaining.subtract(normal.scale(remaining.dot(normal)));
        double retention = VehiclePhysics.blockSlideRetention(remaining.horizontalDistance(), tangent.horizontalDistance());
        return new Vec3(tangent.x * retention, tangent.y, tangent.z * retention);
    }

    private static Vec3 barrierSlideWithSeparation(Vec3 remaining, Vec3 normal, double contactTime, double penetration) {
        Vec3 slide = barrierSlide(remaining, normal);
        if (penetration > 1.0E-6) {
            return slide.add(normal.scale(Math.min(penetration + BARRIER_ESCAPE_SEPARATION, MAX_BARRIER_DEPENETRATION)));
        }
        return contactTime <= 1.0E-4 ? slide.add(normal.scale(BARRIER_ESCAPE_SEPARATION)) : slide;
    }

    void stopRejectedClientMotion() {
        effectiveThrottle = effectiveBrake = 0.0;
        setDeltaMovement(Vec3.ZERO);
        yawRate = 0;
        resetTyreRelaxation();
        wheelAngularSpeedsInitialized = false;
        entityData.set(SPEED, 0.0f);
    }

    boolean applyAcceptedClientMotion(VehicleRollbackNetwork.Frame frame, double start, double end) {
        Vec3 before = position();
        blockImpactIncoming = getDeltaMovement();
        double incomingSpeed = blockImpactIncoming.horizontalDistance();
        int authorizedGear = getGear();
        double oldEnergy = entityData.get(ERS_ENERGY);
        float oldFl = getTyreWearFlPercent(), oldFr = getTyreWearFrPercent();
        float oldRl = getTyreWearRlPercent(), oldRr = getTyreWearRrPercent();
        restoreRollbackMotion(frame.motion());
        // Only server tyre service may reduce wear; stale pre-service reports cannot heal tyres.
        setTyreWearPercents(Math.max(oldFl, getTyreWearFlPercent()), Math.max(oldFr, getTyreWearFrPercent()),
            Math.max(oldRl, getTyreWearRlPercent()), Math.max(oldRr, getTyreWearRrPercent()));
        entityData.set(GEAR, authorizedGear);
        // Power-limited ICE recovery can charge even with throttle applied; braking has its own allowance.
        double harvestAllowance = OWRRaceControlState.get((ServerLevel) level()).getMaxHarvestNegativeKw() * 50.0;
        if (frame.brake() > 0) {
            double speed = getSpeedKmh() / 3.6;
            harvestAllowance = (harvestAllowance + ERS_MAX_HARVEST_PER_TICK_J)
                * rearRegenerationFraction(speed, speed);
        }
        setErsEnergyJoules(Math.min(frame.motion().state()[54], oldEnergy + harvestAllowance));
        inputThrottle = frame.throttle(); inputBrake = frame.brake(); inputSteering = frame.steering();
        inputUsesKeyboardSteeringTuning = frame.keyboard();
        inputThrottleOverride = frame.throttleOverride();
        horizontalCollision = frame.collision();
        previousHorizontalSpeed = incomingSpeed;
        Vec3 incoming = reportedCarContact ? carContactIncoming : getDeltaMovement();
        Vec3 proposed = position().subtract(before);
        int sourceHalfRttMs = driverHalfRttMs();
        long eventNanos = System.nanoTime() - sourceHalfRttMs * 1_000_000L;
        CarContact vehicleContact = firstCarContact(before, reportedCarContact ? incoming : proposed,
            incoming, reportedCarContact ? .03 : .015, sourceHalfRttMs > 0 ? eventNanos : Long.MIN_VALUE);
        boolean independentDriving = vehicleContact != null && vehicleContact.other().usesAcceptedClientMotion()
            && vehicleContact.other().getControllingPassenger() instanceof ServerPlayer otherDriver
            && com.openwheelracing.network.TechnicalRulesNetwork.verified(otherDriver.getUUID())
            && !vehicleContact.other().isDrivingSuspended();
        boolean forceContactBoundary = false;
        if (independentDriving) {
            resolveCarContact(vehicleContact, incoming, true, false);
        } else if (vehicleContact != null) {
            double travel = Math.max(0, vehicleContact.time() - 1.0E-4);
            Vec3 approach = reportedCarContact ? incoming : proposed;
            setPos(before.add(approach.scale(travel)));
            forceContactBoundary = resolveCarContact(vehicleContact, incoming, true);
            Vec3 otherVel = vehicleContact.other().isDrivingSuspended() ? Vec3.ZERO : vehicleContact.other().getDeltaMovement();
            continueCarContactMovement(getDeltaMovement(), otherVel, vehicleContact.other(), vehicleContact.normal(), 1.0 - travel);
        }
        acceptedMotionStart = start; acceptedMotionEnd = end;
        try {
            processRaceTimingMovement(before, position().subtract(before));
            tickDrivingTelemetry();
        } finally { acceptedMotionStart = acceptedMotionEnd = Double.NaN; }
        if (frame.collision()) {
            preemptiveBarrierNormal = Vec3.ZERO;
            if (reportedBarrierContact) {
                var barrier = firstBarrierContact(before, barrierRequestedMovement, barrierMovementHeading);
                if (barrier != null) {
                    preemptiveBarrierNormal = barrier.normal(); preemptiveBarrierLever = barrier.lever();
                    preemptiveBarrierVelocity = barrierRequestedMovement;
                    previousHorizontalSpeed = barrierRequestedMovement.horizontalDistance();
                }
            }
            applyBlockImpactNow(false); // Accepted client motion already includes its rebound.
        }
        if (frame.brake() > 0.0 && onGround() && wheelAngularSpeedsInitialized
                && (isSafetyCar() || VehiclePhysicsPresetState.current(level()) != VehiclePhysicsPreset.ERA)) {
            evaporateAcceptedLockupWater((ServerLevel) level());
        }
        updateTyreContactEffects();
        updateEngineSoundPower();
        syncTyreTemperature();
        recordServerPoseAndBroadcast(eventNanos, sourceHalfRttMs, false);
        return forceContactBoundary;
    }

    RollbackCheckpoint replayedCheckpoint(OpenwheelCarEntity replay, RollbackCheckpoint base, double distance) {
        var physics = replay.captureRollbackCheckpoint();
        return new RollbackCheckpoint(physics.motion(), physics.data(), physics.setup(), base.finishSerial(),
            base.checkpoints(), base.physicalCheckpoints(), base.timingSegments(), base.lapStart(), distance, physics.clean(), physics.customAssist());
    }

    void restoreLateInputMotion(RollbackCheckpoint checkpoint) {
        // A delayed frame must never undo a newer, accepted shift command.
        int gear = getGear(), clutchTicks = clutchReleaseTicks, clutchRpm = clutchReleaseRpm;
        restoreRollbackCheckpoint(checkpoint);
        entityData.set(GEAR, gear);
        clutchReleaseTicks = clutchTicks;
        clutchReleaseRpm = clutchRpm;
        syncTyreTemperature();
    }

    boolean safeLateInputSegment(Vec3 before, Vec3 after) {
        if (!(level() instanceof ServerLevel server)) return false;
        var track = TrackDefinitionsData.get(server).activeTrack(server.dimension().identifier().toString());
        if (track.isPresent()) {
            if (track.get().startFinish().isPresent()) {
                var line = track.get().startFinish().get();
                if (nearLateInputTimingLine(before, after, line.left(), line.right())) return false;
            }
            for (var line : track.get().stewardLines()) {
                if (nearLateInputTimingLine(before, after, line.left(), line.right())) return false;
            }
        }
        AABB area = getBoundingBox().move(before.subtract(position()))
            .minmax(getBoundingBox().move(after.subtract(position()))).inflate(1.0);
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(area.minX, area.minY, area.minZ),
                BlockPos.containing(area.maxX, area.maxY, area.maxZ))) {
            var state = level().getBlockState(pos);
            if (state.is(OWRBlocks.START_FINISH.get()) || state.is(OWRBlocks.CHECKPOINT.get())) return false;
        }
        return true;
    }

    private static boolean nearLateInputTimingLine(Vec3 before, Vec3 after,
            TrackDefinition.Point3 left, TrackDefinition.Point3 right) {
        // Include the same body/wing endpoint support used by finish detection.
        double margin = COMPONENT_BODY_HALF_LENGTH + COMPONENT_BODY_HALF_WIDTH;
        return Math.max(before.x, after.x) >= Math.min(left.x(), right.x()) - margin
            && Math.min(before.x, after.x) <= Math.max(left.x(), right.x()) + margin
            && Math.max(before.z, after.z) >= Math.min(left.z(), right.z()) - margin
            && Math.min(before.z, after.z) <= Math.max(left.z(), right.z()) + margin;
    }

    void restoreRollbackCheckpoint(RollbackCheckpoint checkpoint) {
        restoreRollbackMotion(checkpoint.motion());
        lapMovementMeters = checkpoint.lapDistance();
        lastRaceTimingPosition = position();
        pendingSurveyCrossing = null;
        if (surveyCompensator != null) surveyCompensator.reset();
        lapProfileCollector.reset();
        surveySplits = null;
        sendTimingDeltaReset();
    }

    public boolean applyRollbackUpdate(VehicleRollbackNetwork.Update update) {
        if (!level().isClientSide() || !RollbackUpdateOrder.accepts(rollbackClientEpoch,
                rollbackClientIncident, update.epoch(), update.incidentId(), update.status())) return false;
        if (update.status() == VehicleRollbackNetwork.CHECKING) {
            rollbackClientIncident = update.incidentId();
            rollbackClientChecking = true;
            return true;
        }
        if (update.motion() == null) return false;
        boolean carContact = update.status() == VehicleRollbackNetwork.CAR_CONTACT;
        Vec3 contactVelocity = update.motion().velocity();
        if (carContact) {
            ClientRollbackFrame predicted = rollbackClientFrames.get(update.frame());
            int age = rollbackClientFrame - update.frame();
            // Arrival order is not collision order. A missing/old frame or a contact
            // already left behind cannot justify changing today's momentum.
            contactVelocity = getDeltaMovement();
            if (predicted != null && age >= 0 && age <= 1
                    && firstCarContact(position(), getDeltaMovement(), getDeltaMovement(), .03) != null) {
                contactVelocity = contactVelocity.add(update.motion().velocity().subtract(predicted.motion().velocity()));
            }
        }
        Vec3 previousPosition = position();
        float previousYaw = getYRot();
        rollbackClientChecking = false;
        boolean blendSync = update.status() == VehicleRollbackNetwork.SYNC;
        if (!carContact && !blendSync) correctionBlend.clear(); // Contact/SYNC must not snap an existing visual blend.
        rollbackQueuedReconcile = null;
        rollbackClientFrames.clear();
        rollbackLastReconciledFrame = update.frame();
        rollbackClientEpoch = update.epoch();
        rollbackClientFrame = update.frame();
        rollbackClientIncident = update.incidentId();
        if (carContact) {
            // Contact confirms momentum, not an old pose. Do not rewind position, steering or tyres.
            setDeltaMovement(clampHorizontalMovement(new Vec3(contactVelocity.x, getDeltaMovement().y, contactVelocity.z),
                MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK));
            entityData.set(SPEED, (float) (getDeltaMovement().horizontalDistance() * VehiclePhysics.KMH_PER_BLOCK_PER_TICK));
        } else {
            restoreRollbackMotion(update.motion());
        }
        if (update.status() == VehicleRollbackNetwork.BLOCKED) clientMotionResumeGate.block();
        if (update.status() == VehicleRollbackNetwork.SERVER_CONTROL) rollbackServerControlled = true;
        if (update.status() == VehicleRollbackNetwork.DRIVER_CONTROL
                || update.status() == VehicleRollbackNetwork.CAR_CONTACT) {
            rollbackServerControlled = false;
            clientMotionResumeGate.reset();
        }
        alignRollbackRider(previousYaw);
        if (blendSync) {
            Vec3 correction = position().subtract(previousPosition);
            float yawCorrection = Mth.wrapDegrees(getYRot() - previousYaw);
            Vec3 visualResidual = correctionRenderOffset().subtract(correction);
            if (correction.lengthSqr() <= RemoteCarPose.MAX_OFFSET * RemoteCarPose.MAX_OFFSET
                    && Math.abs(yawCorrection) <= 30.0f && correctionVisualPathClear(visualResidual)) {
                xOld += correction.x; yOld += correction.y; zOld += correction.z;
                xo += correction.x; yo += correction.y; zo += correction.z;
                yRotO += yawCorrection;
                Entity rider = getControllingPassenger();
                if (rider != null) {
                    rider.xOld += correction.x; rider.yOld += correction.y; rider.zOld += correction.z;
                    rider.xo += correction.x; rider.yo += correction.y; rider.zo += correction.z;
                    rider.yRotO += yawCorrection;
                }
                correctionBlend.add(System.nanoTime(), -correction.x, -correction.y, -correction.z, -yawCorrection);
            } else {
                correctionBlend.clear();
            }
        }
        java.util.Arrays.fill(clientPredictionHistory, null);
        clientPredictionHistoryCount = 0;
        rollbackClientCorrection++;
        clientLastSyncedCarYaw = getYRot();
        return true;
    }

    public void applyRollbackReconciliation(VehicleRollbackNetwork.Update update) {
        if (!level().isClientSide() || rollbackClientChecking || update.epoch() != rollbackClientEpoch
                || update.motion() == null || !VehiclePhysics.isNewerSequence(update.frame(), rollbackLastReconciledFrame)) return;
        ClientRollbackFrame matched = rollbackClientFrames.get(update.frame());
        if (matched == null) {
            int ahead = update.frame() - rollbackClientFrame;
            if (ahead > 0 && ahead <= 4 && (rollbackQueuedReconcile == null
                    || VehiclePhysics.isNewerSequence(update.frame(), rollbackQueuedReconcile.frame()))) {
                rollbackQueuedReconcile = update;
            }
            return;
        }
        rollbackLastReconciledFrame = update.frame();
        RollbackMotion server = update.motion();
        // Routine snapshots must not inject a lateral/yaw impulse into otherwise aligned driving.
        if (matched.motion().position().distanceToSqr(server.position())
                <= ConservativeMotionSync.POSITION_ERROR_SQUARED) return;
        int replayCount = rollbackClientFrame - update.frame();
        if (replayCount < 0 || replayCount > 32) return;
        for (int i = 1; i <= replayCount; i++) {
            if (!rollbackClientFrames.containsKey(update.frame() + i)) return;
        }
        captureHandlingEvent("reconcile_before");
        Vec3 previousPosition = position();
        float previousYaw = getYRot();
        int currentTick = tickCount;
        restoreRollbackMotion(server);
        captureHandlingEvent("reconcile_restored_frame_" + update.frame());
        tickCount = server.tick();
        try {
            for (int i = 1; i <= replayCount; i++) {
                int sequence = update.frame() + i;
                var input = rollbackClientFrames.get(sequence).input();
                tickCount++;
                tickMovement(input.throttle(), input.brake(), input.steering(), input.keyboard(), false, false, input.throttleOverride());
                recordClientPredictionFrame(input.inputSequence(), input.throttle(), input.brake(), input.steering(), input.keyboard(), input.throttleOverride());
                rollbackClientFrames.put(sequence, new ClientRollbackFrame(input, captureRollbackMotion()));
            }
        } finally { tickCount = currentTick; }
        rollbackClientCorrection++;
        clientLastSyncedCarYaw = getYRot();
        alignRollbackRider(previousYaw);
        Vec3 correction = position().subtract(previousPosition);
        float yawCorrection = Mth.wrapDegrees(getYRot() - previousYaw);
        // Translate interpolation endpoints as well, then cancel the visible jump with a fading residual.
        xOld += correction.x; yOld += correction.y; zOld += correction.z;
        xo += correction.x; yo += correction.y; zo += correction.z;
        yRotO += yawCorrection;
        Entity rider = getControllingPassenger();
        if (rider != null) {
            rider.xOld += correction.x; rider.yOld += correction.y; rider.zOld += correction.z;
            rider.xo += correction.x; rider.yo += correction.y; rider.zo += correction.z;
            rider.yRotO += yawCorrection;
        }
        Vec3 visualResidual = correctionRenderOffset().subtract(correction);
        if (!horizontalCollision && Math.abs(yawCorrection) <= 30.0f && correctionVisualPathClear(visualResidual)) {
            correctionBlend.add(System.nanoTime(), -correction.x, -correction.y, -correction.z, -yawCorrection);
        } else {
            correctionBlend.clear();
        }
        captureHandlingEvent("reconcile_after");
        try {
            Class.forName("com.openwheelracing.client.debug.VehicleRollbackClient")
                .getMethod("notifyOrdinaryCorrection").invoke(null);
        } catch (ReflectiveOperationException exception) {
            LOGGER.debug("Unable to display ordinary motion correction", exception);
        }
    }

    boolean correctionVisualPathClear(Vec3 offset) {
        AABB body = componentBoundingBox(this);
        // Exclude road contact itself, but conservatively cover body/wing sweep.
        body = new AABB(body.minX, Math.max(body.minY, getY() + 1.0E-4), body.minZ,
            body.maxX, body.maxY, body.maxZ).inflate(0.25, 0.0, 0.25);
        AABB swept = body.expandTowards(offset);
        if (!level().hasChunksAt(BlockPos.containing(swept.minX, swept.minY, swept.minZ),
                BlockPos.containing(swept.maxX, swept.maxY, swept.maxZ))) return false;
        for (var shape : level().getBlockCollisions(this, swept)) {
            if (!shape.isEmpty()) return false;
        }
        return !emptyShapeBlockIntersects(swept);
    }

    private void alignRollbackRider(float previousYaw) {
        Entity passenger = getControllingPassenger();
        if (passenger == null) return;
        float change = Mth.wrapDegrees(getYRot() - previousYaw);
        positionRider(passenger);
        passenger.setYRot(passenger.getYRot() + change);
        passenger.setYHeadRot(passenger.getYRot());
        passenger.setYBodyRot(passenger.getYRot());
    }

    @Override
    public void move(MoverType type, Vec3 movement) {
        if (!rollbackReplay) {
            super.move(type, movement);
            return;
        }
        // Read-only block movement: no fall effects, sounds, entity pushes or world callbacks.
        Vec3 actual = Entity.collideBoundingBox(this, movement, getBoundingBox(), level(), java.util.List.of());
        setPos(position().add(actual));
        horizontalCollision = Math.abs(actual.x - movement.x) > 1.0E-7
            || Math.abs(actual.z - movement.z) > 1.0E-7;
        verticalCollision = Math.abs(actual.y - movement.y) > 1.0E-7;
        if (movement.y < 0.0) setOnGround(verticalCollision);
    }

    public boolean applyDriveInput(int sequence, float throttle, float brake, float steeringAngleRadians, boolean keyboardSteering) {
        return applyDriveInput(sequence, throttle, brake, steeringAngleRadians, keyboardSteering, false);
    }

    public boolean applyDriveInput(int sequence, float throttle, float brake, float steeringAngleRadians, boolean keyboardSteering,
                                   boolean throttleOverride) {
        if (hasAcceptedInputSequence) {
            if (!VehiclePhysics.isNewerSequence(sequence, lastAcceptedInputSequence)) {
                return false;
            }
            if (VehiclePhysics.exceedsSequenceGap(sequence, lastAcceptedInputSequence, DRIVE_INPUT_RECONCILE_SEQUENCE_GAP)) {
                driveInputAckRequested = true;
            }
        }
        lastAcceptedInputSequence = sequence;
        hasAcceptedInputSequence = true;
        this.inputThrottle = throttle;
        this.inputThrottleOverride = throttleOverride;
        this.inputBrake = brake;
        this.inputSteering = steeringAngleRadians;
        this.inputUsesKeyboardSteeringTuning = keyboardSteering;
        this.inputProvidesSteeringAngle = true;
        return true;
    }

    public int getLastAcceptedInputSequence() {
        var simulated = blockRollback.inputForStep();
        return simulated == null ? lastAcceptedInputSequence : simulated.inputSequence();
    }

    public float getEngineSoundPowerFraction() {
        return isDrivingSuspended() ? 0.0f : entityData.get(ENGINE_SOUND_POWER);
    }

    private void updateEngineSoundPower() {
        if (getGear() == NEUTRAL_GEAR || effectiveThrottle <= 0.0) {
            entityData.set(ENGINE_SOUND_POWER, 0.0f);
            return;
        }
        VehicleProfile profile = vehicleProfile();
        double combustionPeak = Math.max(1.0, profile.peakPowerWatts() - profile.ersPowerShareWatts());
        double speedMetersPerSecond = getSpeedKmh() / 3.6;
        double launchPowerFraction = clamp(speedMetersPerSecond / MIN_POWER_SPEED, 0.0, 1.0);
        // Effective throttle already accounts for stability and traction control.
        double deliveredPower = combustionPowerWatts(getRpm()) * effectiveThrottle * launchPowerFraction
            * profile.powerMultiplier() * setup.powerMultiplier() * setup.accelerationMultiplier()
            * CarComponentDamage.chassisPowerMultiplier(getChassisDamagePercent())
            * CarComponentDamage.enginePowerMultiplier(getEngineDamagePercent()) * entityData.get(BOP_POWER_MULTIPLIER);
        entityData.set(ENGINE_SOUND_POWER, (float) clamp(deliveredPower / combustionPeak, 0.0, 1.0));
    }

    /** Tick-averaged drive authority remaining after stability/traction limiting. */
    public float getTelemetryThrottleInput() {
        if (isDrivingSuspended()) return 0.0f;
        if (getControllingPassenger() == null && !autonomousControlEnabled) return 0.0f;
        return (float) effectiveThrottle;
    }

    /** Tick-averaged equivalent brake input after ABS; not hydraulic pressure in bar. */
    public float getTelemetryBrakeInput() {
        if (isDrivingSuspended()) return 0.0f;
        if (getControllingPassenger() == null && !autonomousControlEnabled) return 0.0f;
        return (float) effectiveBrake;
    }

    public void setBasicAiIdentity(BasicAiDriverIdentity identity) {
        basicAiIdentity = identity;
        if (identity == null) {
            setAutonomousControlEnabled(false);
        }
    }

    public Optional<BasicAiDriverIdentity> getBasicAiIdentity() {
        return Optional.ofNullable(basicAiIdentity);
    }

    public boolean isBasicAiOwned() {
        return basicAiIdentity != null;
    }

    public boolean isAutonomousControlEnabled() {
        return autonomousControlEnabled;
    }

    public void resetAiDrivetrain() {
        aiLaunchTicks = AiGearboxPolicy.PRE_REV_TICKS;
        aiShiftCooldownTicks = 0;
    }

    public void tickAiDrivetrain() {
        if (!isBasicAiOwned() || !autonomousControlEnabled || getControllingPassenger() != null) {
            return;
        }
        if (aiLaunchTicks > 0) {
            if (getGear() != NEUTRAL_GEAR) {
                setGear(NEUTRAL_GEAR);
            }
            autonomousThrottle = 0.0f;
            autonomousBrake = 1.0f;
            entityData.set(RPM, Math.max(getRpm(), (int) Math.round(vehicleProfile().launchRpm() + 500.0)));
            aiLaunchTicks--;
            return;
        }
        if (getGear() == NEUTRAL_GEAR) {
            entityData.set(RPM, Math.max(getRpm(), (int) Math.round(vehicleProfile().launchRpm() + 500.0)));
            shiftLocal(1);
            return;
        }
        int maxGear = vehicleProfile().maxForwardGear();
        int gear = Math.max(1, getGear());
        int projectedLowerRpm = gear <= 1 ? getRpm() : (int) Math.round(getSpeedKmh() / Math.max(1.0, vehicleProfile().gearTopSpeedKmh(gear - 1) * setup.topSpeedCoefficient() * hardwareFactor(Slot.GEARBOX)) * vehicleProfile().redlineRpm());
        AiGearboxPolicy.Decision decision = aiGearboxPolicy.decide(new AiGearboxPolicy.State(gear, maxGear, getRpm(), (int) Math.round(vehicleProfile().redlineRpm()), autonomousThrottle, autonomousBrake,
            0, aiShiftCooldownTicks, projectedLowerRpm));
        aiShiftCooldownTicks = decision.cooldownTicks();
        if (decision.action() == AiGearboxPolicy.Action.SHIFT_UP) {
            shiftLocal(1);
        } else if (decision.action() == AiGearboxPolicy.Action.SHIFT_DOWN) {
            shiftLocal(-1);
        }
    }

    public int getAiMaxForwardGear() {
        return vehicleProfile().maxForwardGear();
    }

    public void setAutonomousControlEnabled(boolean enabled) {
        autonomousControlEnabled = enabled && basicAiIdentity != null && getControllingPassenger() == null;
        if (!autonomousControlEnabled) {
            clearAutonomousDriveInput();
        }
    }

    public void applyAutonomousDriveInput(BasicAiDriveCommand command) {
        if (!autonomousControlEnabled || !isBasicAiOwned()) {
            clearAutonomousDriveInput();
            return;
        }
        autonomousThrottle = command.throttle();
        autonomousBrake = command.brake();
        autonomousSteering = command.steering();
    }

    public void clearAutonomousDriveInput() {
        autonomousThrottle = 0.0f;
        autonomousBrake = 0.0f;
        autonomousSteering = 0.0f;
    }

    public void setKeyboardSteeringTuning(double lowSpeedSteeringRate, double highSpeedSteeringRate, double lowSpeedCenteringRate, double highSpeedCenteringRate,
            double lowSpeedSteeringGain, double highSpeedSteeringGain, double speedResponseCurve) {
        keyboardLowSpeedSteeringRate = clamp(lowSpeedSteeringRate, 0.5, 2.0);
        keyboardHighSpeedSteeringRate = clamp(highSpeedSteeringRate, 0.5, 2.0);
        keyboardLowSpeedCenteringRate = clamp(lowSpeedCenteringRate, 0.5, 2.0);
        keyboardHighSpeedCenteringRate = clamp(highSpeedCenteringRate, 0.5, 2.0);
        keyboardLowSpeedSteeringGain = clamp(lowSpeedSteeringGain, 0.7, 1.3);
        keyboardHighSpeedSteeringGain = clamp(highSpeedSteeringGain, 0.5, 1.3);
        keyboardSpeedResponseCurve = clamp(speedResponseCurve, 0.6, 1.4);
    }

    public double getYawRateRadiansPerSecond() {
        return yawRate;
    }

    public double getSteeringAngleRadians() {
        return steeringAngle;
    }

    public double getRelaxedFlLateralForce() {
        return relaxedFlLatForce;
    }

    public double getRelaxedFrLateralForce() {
        return relaxedFrLatForce;
    }

    public double getRelaxedRlLateralForce() {
        return relaxedRlLatForce;
    }

    public double getRelaxedRrLateralForce() {
        return relaxedRrLatForce;
    }

    /** Signed wheel speeds in radians per second, ordered FL, FR, RL, RR. */
    public double getTreadWheelSpeed(int wheel, boolean predicted) {
        if (entityData.get(RECOVERING) || isInPitStop() || !hasTyres()) return 0;
        if (predicted) return simulatedTreadWheelSpeed(wheel);
        return (short) (entityData.get(TREAD_WHEEL_SPEEDS) >>> (wheel * 16)) / 32.0;
    }

    private double simulatedTreadWheelSpeed(int wheel) {
        if (!wheelAngularSpeedsInitialized || getControllingPassenger() == null && !autonomousControlEnabled) {
            return getDeltaMovement().dot(Vec3.directionFromRotation(0, getYRot())) * 20 / WHEEL_RADIUS_METERS;
        }
        return switch (wheel) {
            case 0 -> wheelAngularSpeedFl;
            case 1 -> wheelAngularSpeedFr;
            case 2 -> wheelAngularSpeedRl;
            case 3 -> wheelAngularSpeedRr;
            default -> throw new IllegalArgumentException("Invalid wheel " + wheel);
        };
    }

    public float getTreadContamination(int wheel, boolean predicted) {
        return predicted ? (float) simulatedTreadContamination(wheel)
            : (entityData.get(TREAD_CONTAMINATION) >>> (wheel * 8) & 255) / 255.0f;
    }

    private double simulatedTreadContamination(int wheel) {
        return VehiclePhysicsPresetState.current(level()) == VehiclePhysicsPreset.ERA
            ? eraTyreContamination[wheel] : tyrePatching;
    }

    private void syncTreadVisuals() {
        long packed = 0;
        int contamination = 0;
        for (int wheel = 0; wheel < 4; wheel++) {
            long speed = Math.clamp(Math.round(simulatedTreadWheelSpeed(wheel) * 32), Short.MIN_VALUE, Short.MAX_VALUE);
            packed |= (speed & 0xFFFFL) << (wheel * 16);
            contamination |= (int) Math.round(255 * Math.clamp(simulatedTreadContamination(wheel), 0, 1)) << (wheel * 8);
        }
        entityData.set(TREAD_WHEEL_SPEEDS, packed);
        entityData.set(TREAD_CONTAMINATION, contamination);
    }

    public double getWheelAngularSpeedFl() { return wheelAngularSpeedFl; }
    public double getWheelAngularSpeedFr() { return wheelAngularSpeedFr; }
    public double getWheelAngularSpeedRl() { return wheelAngularSpeedRl; }
    public double getWheelAngularSpeedRr() { return wheelAngularSpeedRr; }

    public OpenwheelCarEntity(EntityType<? extends OpenwheelCarEntity> entityType, Level level) {
        this(entityType, level, System::nanoTime);
    }

    OpenwheelCarEntity(EntityType<? extends OpenwheelCarEntity> entityType, Level level, java.util.function.LongSupplier clock) {
        super(entityType, level);
        remotePoseClock = clock;
        acceptedClientMotion = new AcceptedClientMotion(this, clock);
        blocksBuilding = false;
    }


    protected VehicleProfile vehicleProfile() {
        return PROTOTYPE_PROFILE;
    }

    public boolean supportsLapTiming() {
        return participatesInRaceTiming() || isSafetyCar();
    }

    public boolean participatesInRaceTiming() {
        return true;
    }

    public boolean isSafetyCar() {
        return false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(RECOVERING, false);
        builder.define(GEAR, NEUTRAL_GEAR);
        builder.define(RPM, 900);
        builder.define(TREAD_WHEEL_SPEEDS, 0L);
        builder.define(TREAD_CONTAMINATION, 0);
        builder.define(SPEED, 0.0f);
        builder.define(DAMAGE, 0.0f);
        builder.define(DAMAGE_FRONT_END, 0.0f);
        builder.define(DAMAGE_REAR_END, 0.0f);
        builder.define(DAMAGE_CHASSIS, 0.0f);
        builder.define(DAMAGE_ENGINE, 0.0f);
        builder.define(DAMAGE_WHEEL_FL, 0.0f);
        builder.define(DAMAGE_WHEEL_FR, 0.0f);
        builder.define(DAMAGE_WHEEL_RL, 0.0f);
        builder.define(DAMAGE_WHEEL_RR, 0.0f);
        builder.define(TYRE_WEAR, 0.0f);
        builder.define(TYRE_WEAR_FL, 0.0f);
        builder.define(TYRE_WEAR_FR, 0.0f);
        builder.define(TYRE_WEAR_RL, 0.0f);
        builder.define(TYRE_WEAR_RR, 0.0f);
        builder.define(TYRE_SLIP, 0.0f);
        builder.define(ENGINE_SOUND_POWER, 0.0f);
        builder.define(COCKPIT_BRAKE_PRESSURE, 100);
        builder.define(COCKPIT_BRAKE_BIAS_TRIM, 0);
        builder.define(COCKPIT_STEERING_RATIO, 100);
        builder.define(ERA_BRAKE_PROFILE, 0L);
        builder.define(ERA_THROTTLE_PROFILE, 0L);
        builder.define(ERA_STEERING_PROFILE, 0L);
        builder.define(ERA_TRAIL_BRAKING, 100);
        builder.define(TRACK_TYRE_PRESSURE, TyrePressure.DEFAULT);
        for (var blister : TYRE_BLISTER_DATA) {
            builder.define(blister, 0.0f);
        }
        builder.define(TYRE_SCRUB_SPEED_FL, 0.0f);
        builder.define(TYRE_SCRUB_SPEED_FR, 0.0f);
        builder.define(TYRE_SCRUB_SPEED_RL, 0.0f);
        builder.define(TYRE_SCRUB_SPEED_RR, 0.0f);
        builder.define(TYRE_TEMPERATURE, (float) TYRE_INITIAL_TEMPERATURE_C);
        builder.define(TYRE_TEMPERATURE_FL, (float) TYRE_INITIAL_TEMPERATURE_C);
        builder.define(TYRE_TEMPERATURE_FR, (float) TYRE_INITIAL_TEMPERATURE_C);
        builder.define(TYRE_TEMPERATURE_RL, (float) TYRE_INITIAL_TEMPERATURE_C);
        builder.define(TYRE_TEMPERATURE_RR, (float) TYRE_INITIAL_TEMPERATURE_C);
        builder.define(TYRE_CARCASS_TEMPERATURE_FL, (float) TYRE_INITIAL_TEMPERATURE_C);
        builder.define(TYRE_CARCASS_TEMPERATURE_FR, (float) TYRE_INITIAL_TEMPERATURE_C);
        builder.define(TYRE_CARCASS_TEMPERATURE_RL, (float) TYRE_INITIAL_TEMPERATURE_C);
        builder.define(TYRE_CARCASS_TEMPERATURE_RR, (float) TYRE_INITIAL_TEMPERATURE_C);
        builder.define(CURRENT_LAP_TICKS, 0);
        builder.define(BEST_LAP_TICKS, 0);
        builder.define(COMPLETED_LAP_TICKS, 0);
        builder.define(COMPLETED_LAP_LINGER_TICKS, 0);
        builder.define(COMPLETED_LAP_RESULT, LAP_RESULT_NONE);
        builder.define(CHECKPOINT_ARMED, false);
        builder.define(PIT_STOP_TICKS, 0);
        builder.define(PIT_SERVICE_KIND, PIT_SERVICE_GENERAL);
        builder.define(PIT_LANE_ACTIVE, false);
        builder.define(PIT_LANE_HUD_VISIBLE, false);
        builder.define(PIT_LANE_AVERAGE_SPEED, 0.0f);
        builder.define(PIT_LANE_PROJECTED_SPEED, 0.0f);
        builder.define(TYRE_SERVICE_PHASE, TYRE_PHASE_NONE);
        builder.define(TYRE_SERVICE_DURATION, 0);
        builder.define(HARDWARE_TUNING, CarHardware.LEGACY.physicsBits());
        builder.define(WING_HARDWARE_TUNING, CarHardware.LEGACY.wingPhysicsBits());
        builder.define(SYNCED_RD_PROFILE, "");
        builder.define(ABS_ENABLED, false);
        builder.define(TRACTION_CONTROL_ENABLED, false);
        builder.define(LIVERY, 0);
        builder.define(LIVERY_BODY, CarLiveryColors.DEFAULT.body());
        builder.define(LIVERY_ACCENT_1, CarLiveryColors.DEFAULT.accent1());
        builder.define(LIVERY_ACCENT_2, CarLiveryColors.DEFAULT.accent2());
        builder.define(LIVERY_TEXTURE, "");
        builder.define(TYRE_COMPOUND, PrototypeCarSetup.DEFAULT.grip());
        builder.define(TYRE_TYPE, normalizeTyreType(com.openwheelracing.content.car.TyreType.SLICK).id());
        builder.define(DRS_ACTIVE, false);
        builder.define(ERS_MODE, ERS_MODE_BALANCED);
        builder.define(ERS_ENERGY, (float) ERS_CAPACITY_DEFAULT_J);
        builder.define(ERS_ACTIVITY, ERS_ACTIVITY_NEUTRAL);
        builder.define(ERS_POWER_KW, 0.0f);
        builder.define(ERS_BALANCED_CLIP_START, ERS_BALANCED_CLIP_START_DEFAULT_KMH);
        builder.define(ERS_BALANCED_CLIP_END, ERS_BALANCED_CLIP_END_DEFAULT_KMH);
        builder.define(ERS_HARVEST_NEGATIVE_START, ERS_HARVEST_NEGATIVE_START_DEFAULT_KMH);
        builder.define(ERS_HARVEST_NEGATIVE_FULL, ERS_HARVEST_NEGATIVE_FULL_DEFAULT_KMH);
        builder.define(ERS_BALANCED_START_POWER, ERS_BALANCED_START_POWER_DEFAULT_KW);
        builder.define(ERS_BALANCED_END_POWER, ERS_BALANCED_END_POWER_DEFAULT_KW);
        builder.define(ERS_HARVEST_START_POWER, ERS_HARVEST_START_POWER_DEFAULT_KW);
        builder.define(ERS_HARVEST_END_POWER, ERS_HARVEST_END_POWER_DEFAULT_KW);
        builder.define(ERS_CAPACITY, (float) ERS_CAPACITY_DEFAULT_J);
        builder.define(ERS_ATTACK_POWER, ERS_ATTACK_POWER_DEFAULT_KW);
        builder.define(OVERTAKE_POWER_KW, 0);
        builder.define(ERS_LICO_SPEED_THRESHOLD, ERS_LICO_SPEED_THRESHOLD_DEFAULT_KMH);
        builder.define(ERS_LICO_STEERING_THRESHOLD, (float) ERS_LICO_STEERING_THRESHOLD_DEFAULT_DEGREES);
        builder.define(ERS_LICO_LATERAL_G_THRESHOLD, (float) ERS_LICO_LATERAL_G_THRESHOLD_DEFAULT);
        builder.define(ERS_LICO_HARVEST_POWER, ERS_LICO_HARVEST_POWER_DEFAULT_KW);
        builder.define(ERS_LICO_BALANCED_POWER, ERS_LICO_BALANCED_POWER_DEFAULT_KW);
        builder.define(ERS_LICO_ATTACK_POWER, ERS_LICO_ATTACK_POWER_DEFAULT_KW);
        builder.define(BOP_WEIGHT_MULTIPLIER, 1.0f);
        builder.define(BOP_POWER_MULTIPLIER, 1.0f);
        builder.define(AUTO_SHIFT_ALLOWED, false);
        builder.define(TYRES_FITTED, true);
    }

    @Override
    public float maxUpStep() {
        return 1.1f;
    }

    public void setSetup(PrototypeCarSetup setup) {
        this.setup = setup;
        if (getControllingPassenger() == null) {
            setDriverPedalProfiles(setup.brakeProfile(), setup.throttleProfile());
        }
        entityData.set(TYRE_COMPOUND, setup.grip());
    }

    public void setDriverSteeringProfile(long steering) {
        entityData.set(ERA_STEERING_PROFILE, new SteeringProfile(hasActiveElectronics() ? steering : 0L).packed());
    }

    public void setDriverTrailBraking(int percent) {
        entityData.set(ERA_TRAIL_BRAKING, clampInt(percent, 0, 100));
    }

    public void setDriverPedalProfiles(long brake, long throttle) {
        entityData.set(ERA_BRAKE_PROFILE, new PedalProfile(hasActiveElectronics() ? brake : 0L).packed());
        entityData.set(ERA_THROTTLE_PROFILE, new PedalProfile(hasActiveElectronics() ? throttle : 0L).packed());
    }

    public void applyTyreCompound(int compound) {
        setSetup(setup.withTyreCompound(compound));
        resetTyreThermalState();
    }

    public void applyTyres(int compound, com.openwheelracing.content.car.TyreType type) {
        com.openwheelracing.content.car.TyreType normalized = normalizeTyreType(type);
        applyTyreCompound(normalized == com.openwheelracing.content.car.TyreType.SLICK ? compound : PrototypeCarSetup.DEFAULT.grip());
        entityData.set(TYRE_TYPE, normalized.id());
        resetTyreThermalState();
    }

    protected com.openwheelracing.content.car.TyreType normalizeTyreType(com.openwheelracing.content.car.TyreType type) {
        return type == null ? com.openwheelracing.content.car.TyreType.SLICK : type;
    }

    public com.openwheelracing.content.car.TyreType getTyreType() {
        return com.openwheelracing.content.car.TyreType.fromId(entityData.get(TYRE_TYPE));
    }

    public int getTyreCompound() {
        return entityData.get(TYRE_COMPOUND);
    }

    public PrototypeCarSetup getSetup() {
        return setup;
    }

    public void setDamagePercent(float damage) {
        float normalized = normalizeDamagePercent(damage);
        setComponentDamage(CarComponentDamage.fromLegacyDamage(Math.round(normalized)));
    }

    public void setComponentDamage(CarComponentDamage damage) {
        CarComponentDamage normalized = damage == null ? CarComponentDamage.NONE : damage;
        float previousChassisDamage = getChassisDamagePercent();
        entityData.set(DAMAGE_FRONT_END, normalizeDamagePercent(normalized.frontEnd()));
        entityData.set(DAMAGE_REAR_END, normalizeDamagePercent(normalized.rearEnd()));
        entityData.set(DAMAGE_CHASSIS, normalizeDamagePercent(normalized.chassis()));
        entityData.set(DAMAGE_ENGINE, normalizeDamagePercent(normalized.engine()));
        entityData.set(DAMAGE_WHEEL_FL, normalizeDamagePercent(normalized.frontLeftWheel()));
        entityData.set(DAMAGE_WHEEL_FR, normalizeDamagePercent(normalized.frontRightWheel()));
        entityData.set(DAMAGE_WHEEL_RL, normalizeDamagePercent(normalized.rearLeftWheel()));
        entityData.set(DAMAGE_WHEEL_RR, normalizeDamagePercent(normalized.rearRightWheel()));
        syncAggregateDamage();
        syncDriverHealthWithChassis(previousChassisDamage, getChassisDamagePercent());
    }

    public CarComponentDamage getComponentDamage() {
        return new CarComponentDamage(
            Math.round(getFrontEndDamagePercent()),
            Math.round(getRearEndDamagePercent()),
            Math.round(getChassisDamagePercent()),
            Math.round(getEngineDamagePercent()),
            Math.round(getFrontLeftWheelDamagePercent()),
            Math.round(getFrontRightWheelDamagePercent()),
            Math.round(getRearLeftWheelDamagePercent()),
            Math.round(getRearRightWheelDamagePercent())
        );
    }

    private void syncAggregateDamage() {
        entityData.set(DAMAGE, normalizeDamagePercent(getComponentDamage().aggregate()));
    }

    protected float normalizeDamagePercent(float damage) {
        return Math.max(0.0f, Math.min(100.0f, damage));
    }

    public void setTyreWearPercent(float tyreWear) {
        float normalized = normalizeTyreWearPercent(tyreWear);
        entityData.set(TYRE_WEAR, normalized);
        entityData.set(TYRE_WEAR_FL, normalized);
        entityData.set(TYRE_WEAR_FR, normalized);
        entityData.set(TYRE_WEAR_RL, normalized);
        entityData.set(TYRE_WEAR_RR, normalized);
    }

    protected float normalizeTyreWearPercent(float tyreWear) {
        return Math.max(0.0f, Math.min(100.0f, tyreWear));
    }

    private void setTyreWearPercents(float flWear, float frWear, float rlWear, float rrWear) {
        float fl = normalizeTyreWearPercent(flWear);
        float fr = normalizeTyreWearPercent(frWear);
        float rl = normalizeTyreWearPercent(rlWear);
        float rr = normalizeTyreWearPercent(rrWear);
        entityData.set(TYRE_WEAR_FL, fl);
        entityData.set(TYRE_WEAR_FR, fr);
        entityData.set(TYRE_WEAR_RL, rl);
        entityData.set(TYRE_WEAR_RR, rr);
        entityData.set(TYRE_WEAR, (fl + fr + rl + rr) * 0.25f);
    }

    public void setTyreWearPercentAndSync(float tyreWear) {
        setTyreWearPercent(tyreWear);
        resetSyncedTyreTemperatureCache();
        syncTyreTemperature();
    }

    public void setLivery(int livery) {
        int clamped = Math.max(0, Math.min(CarLivery.count() - 1, livery));
        entityData.set(LIVERY, clamped);
        setLiveryColors(CarLiveryColors.fromPreset(CarLivery.fromIndex(clamped)));
    }

    public int getLivery() {
        return entityData.get(LIVERY);
    }

    public void setLiveryColors(CarLiveryColors colors) {
        entityData.set(LIVERY_BODY, colors.body());
        entityData.set(LIVERY_ACCENT_1, colors.accent1());
        entityData.set(LIVERY_ACCENT_2, colors.accent2());
    }

    public CarLiveryColors getLiveryColors() {
        return new CarLiveryColors(entityData.get(LIVERY_BODY), entityData.get(LIVERY_ACCENT_1), entityData.get(LIVERY_ACCENT_2));
    }

    public void setLiveryTexture(CarLiveryTexture texture) {
        entityData.set(LIVERY_TEXTURE, texture == null ? "" : texture.id());
    }

    public CarLiveryTexture getLiveryTexture() {
        return new CarLiveryTexture(entityData.get(LIVERY_TEXTURE));
    }

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        ServerLiveryTextures.syncToPlayer(this, player);
    }

    public enum CockpitControl {
        BRAKE_PRESSURE,
        BRAKE_BIAS,
        STEERING_RATIO;

        int adjustedValue(int current, int direction) {
            int requested = current + 2 * Integer.signum(direction);
            return switch (this) {
                case BRAKE_PRESSURE -> Math.clamp(requested, 60, 120);
                case BRAKE_BIAS -> Math.clamp(requested, PrototypeCarSetup.BRAKE_BIAS_MIN, PrototypeCarSetup.BRAKE_BIAS_MAX);
                case STEERING_RATIO -> Math.clamp(requested, 80, 140);
            };
        }
    }

    private int baseBrakeBiasPercent() {
        return isSafetyCar() ? (int) Math.round(vehicleProfile().brakeFrontBias() * 100.0) : setup.brakeBias();
    }

    public int cockpitControlValue(CockpitControl control) {
        return switch (control) {
            case BRAKE_PRESSURE -> entityData.get(COCKPIT_BRAKE_PRESSURE);
            case BRAKE_BIAS -> baseBrakeBiasPercent() + entityData.get(COCKPIT_BRAKE_BIAS_TRIM);
            case STEERING_RATIO -> entityData.get(COCKPIT_STEERING_RATIO);
        };
    }

    public int adjustCockpitControl(CockpitControl control, int direction) {
        if (!hasActiveElectronics()) return cockpitControlValue(control);
        int value = control.adjustedValue(cockpitControlValue(control), direction);
        switch (control) {
            case BRAKE_PRESSURE -> entityData.set(COCKPIT_BRAKE_PRESSURE, value);
            case BRAKE_BIAS -> entityData.set(COCKPIT_BRAKE_BIAS_TRIM, value - baseBrakeBiasPercent());
            case STEERING_RATIO -> entityData.set(COCKPIT_STEERING_RATIO, value);
        }
        return value;
    }

    public int getGear() {
        return entityData.get(GEAR);
    }

    public String getGearLabel() {
        return gearLabel(getGear());
    }

    private int clampGear(int gear) {
        return Math.max(REVERSE_GEAR, Math.min(vehicleProfile().maxForwardGear(), gear));
    }

    private static String gearLabel(int gear) {
        if (gear == REVERSE_GEAR) {
            return "R";
        }
        if (gear == NEUTRAL_GEAR) {
            return "N";
        }
        return Integer.toString(gear);
    }

    private double gearTopSpeed(int gear, PrototypeCarSetup setup) {
        if (gear == NEUTRAL_GEAR) {
            return 0.0;
        }
        VehicleProfile profile = vehicleProfile();
        double speedKmh = gear < 0 ? profile.reverseTopSpeedKmh() : profile.gearTopSpeedKmh(gear);
        return VehiclePhysics.speedKmhToBlocksPerTick(speedKmh * setup.topSpeedCoefficient() * hardwareFactor(Slot.GEARBOX));
    }

    public int getRpm() {
        return entityData.get(RPM);
    }

    public int getMaxForwardGear() {
        return vehicleProfile().maxForwardGear();
    }

    public int getIdleRpm() {
        return (int) Math.round(vehicleProfile().idleRpm());
    }

    public int getRedlineRpm() {
        return (int) Math.round(vehicleProfile().redlineRpm());
    }

    public int getProjectedRpmForGear(int gear) {
        if (gear < 1) {
            return getRpm();
        }
        return (int) Math.round(getSpeedKmh() / Math.max(1.0,
            vehicleProfile().gearTopSpeedKmh(gear) * setup.topSpeedCoefficient() * hardwareFactor(Slot.GEARBOX)) * vehicleProfile().redlineRpm());
    }

    public float getSpeedKmh() {
        return entityData.get(SPEED);
    }

    public boolean isPitLaneTimingActive() { return entityData.get(PIT_LANE_ACTIVE); }
    public boolean isPitLaneHudVisible() { return entityData.get(PIT_LANE_HUD_VISIBLE); }
    public float getPitLaneAverageSpeedKmh() { return entityData.get(PIT_LANE_AVERAGE_SPEED); }
    public float getPitLaneProjectedSpeedKmh() { return entityData.get(PIT_LANE_PROJECTED_SPEED); }

    public float getDamagePercent() {
        return entityData.get(DAMAGE);
    }

    public float getFrontEndDamagePercent() {
        return entityData.get(DAMAGE_FRONT_END);
    }

    public float getRearEndDamagePercent() {
        return entityData.get(DAMAGE_REAR_END);
    }

    public float getChassisDamagePercent() {
        return entityData.get(DAMAGE_CHASSIS);
    }

    public float getEngineDamagePercent() {
        return entityData.get(DAMAGE_ENGINE);
    }

    public float getFrontLeftWheelDamagePercent() {
        return entityData.get(DAMAGE_WHEEL_FL);
    }

    public float getFrontRightWheelDamagePercent() {
        return entityData.get(DAMAGE_WHEEL_FR);
    }

    public float getRearLeftWheelDamagePercent() {
        return entityData.get(DAMAGE_WHEEL_RL);
    }

    public float getRearRightWheelDamagePercent() {
        return entityData.get(DAMAGE_WHEEL_RR);
    }

    public float getFrontLeftSuspensionDamagePercent() {
        return getFrontLeftWheelDamagePercent();
    }

    public float getFrontRightSuspensionDamagePercent() {
        return getFrontRightWheelDamagePercent();
    }

    public float getRearLeftSuspensionDamagePercent() {
        return getRearLeftWheelDamagePercent();
    }

    public float getRearRightSuspensionDamagePercent() {
        return getRearRightWheelDamagePercent();
    }

    public float getFrontLeftSuspensionIntegrityPercent() {
        return 100.0f - getFrontLeftSuspensionDamagePercent();
    }

    public float getFrontRightSuspensionIntegrityPercent() {
        return 100.0f - getFrontRightSuspensionDamagePercent();
    }

    public float getRearLeftSuspensionIntegrityPercent() {
        return 100.0f - getRearLeftSuspensionDamagePercent();
    }

    public float getRearRightSuspensionIntegrityPercent() {
        return 100.0f - getRearRightSuspensionDamagePercent();
    }

    public double getAiCurrentSurfaceGrip() {
        return getSurfaceAt(position()).grip;
    }

    public float getTyreWearPercent() {
        return entityData.get(TYRE_WEAR);
    }

    public float getTyreWearFlPercent() {
        return entityData.get(TYRE_WEAR_FL);
    }

    public float getTyreWearFrPercent() {
        return entityData.get(TYRE_WEAR_FR);
    }

    public float getTyreWearRlPercent() {
        return entityData.get(TYRE_WEAR_RL);
    }

    public float getTyreWearRrPercent() {
        return entityData.get(TYRE_WEAR_RR);
    }

    /** Wheel order is front left, front right, rear left, rear right. */
    public float getTyreBlistering(int wheel) {
        return entityData.get(TYRE_BLISTER_DATA.get(wheel));
    }

    public float getDisplayedTyreWearPercent(int wheel) {
        return (float) EraTyreThermals.displayedPermanentWear(tyreWearPercent(wheel), getTyreBlistering(wheel));
    }

    public float getTyrePermanentGripLoss(int wheel) {
        double blistering = VehiclePhysicsPresetState.current(level()) == VehiclePhysicsPreset.ERA
            ? getTyreBlistering(wheel) : 0.0;
        return (float) EraTyreThermals.permanentGripLoss(tyreWearPercent(wheel), blistering);
    }

    private float tyreWearPercent(int wheel) {
        return switch (wheel) {
            case 0 -> getTyreWearFlPercent();
            case 1 -> getTyreWearFrPercent();
            case 2 -> getTyreWearRlPercent();
            default -> getTyreWearRrPercent();
        };
    }

    public float getTyreSlipIntensity() {
        return entityData.get(TYRE_SLIP);
    }

    public float getTyreScrubSpeedFlMetersPerSecond() { return entityData.get(TYRE_SCRUB_SPEED_FL); }
    public float getTyreScrubSpeedFrMetersPerSecond() { return entityData.get(TYRE_SCRUB_SPEED_FR); }
    public float getTyreScrubSpeedRlMetersPerSecond() { return entityData.get(TYRE_SCRUB_SPEED_RL); }
    public float getTyreScrubSpeedRrMetersPerSecond() { return entityData.get(TYRE_SCRUB_SPEED_RR); }

    public float getTyreTemperatureCelsius() {
        return (getTyreTemperatureFlCelsius() + getTyreTemperatureFrCelsius() + getTyreTemperatureRlCelsius() + getTyreTemperatureRrCelsius()) * 0.25f;
    }

    public float getTyreTemperatureFlCelsius() {
        return entityData.get(TYRE_TEMPERATURE_FL);
    }

    public float getTyreTemperatureFrCelsius() {
        return entityData.get(TYRE_TEMPERATURE_FR);
    }

    public float getTyreTemperatureRlCelsius() {
        return entityData.get(TYRE_TEMPERATURE_RL);
    }

    public float getTyreTemperatureRrCelsius() {
        return entityData.get(TYRE_TEMPERATURE_RR);
    }

    public float getTyreCarcassTemperatureFlCelsius() {
        return entityData.get(TYRE_CARCASS_TEMPERATURE_FL);
    }

    public float getTyreCarcassTemperatureFrCelsius() {
        return entityData.get(TYRE_CARCASS_TEMPERATURE_FR);
    }

    public float getTyreCarcassTemperatureRlCelsius() {
        return entityData.get(TYRE_CARCASS_TEMPERATURE_RL);
    }

    public float getTyreCarcassTemperatureRrCelsius() {
        return entityData.get(TYRE_CARCASS_TEMPERATURE_RR);
    }

    public boolean usesEraTyreCondition() {
        return !isSafetyCar() && VehiclePhysicsPresetState.current(level()) == VehiclePhysicsPreset.ERA;
    }

    public boolean usesEraSlickTemperatures() {
        return usesEraTyreCondition() && getTyreType() == com.openwheelracing.content.car.TyreType.SLICK;
    }

    public float getTyreCarcassWorkingMinCelsius() {
        if (usesEraSlickTemperatures()) return EraSlickCompound.CARCASS_WORKING_MIN;
        var rain = WetTyrePhysics.eraRainTyre(getTyreType());
        return usesEraTyreCondition() && rain != null ? (float) rain.carcassMin() : getTyreWorkingTemperatureMinCelsius();
    }

    public float getTyreCarcassWorkingMaxCelsius() {
        if (usesEraSlickTemperatures()) return EraSlickCompound.CARCASS_WORKING_MAX;
        var rain = WetTyrePhysics.eraRainTyre(getTyreType());
        return usesEraTyreCondition() && rain != null ? (float) rain.carcassMax() : getTyreWorkingTemperatureMaxCelsius();
    }

    public float getTyreWorkingTemperatureMinCelsius() {
        if (usesEraSlickTemperatures()) return (float) EraSlickCompound.forIndex(getTyreCompound()).workingMin();
        var rain = WetTyrePhysics.eraRainTyre(getTyreType());
        if (usesEraTyreCondition() && rain != null) return (float) rain.treadMin();
        return getTyreType() == com.openwheelracing.content.car.TyreType.SLICK ? (float) tyreWorkingTemperatureMin(getTyreCompound())
            : getTyreType() == com.openwheelracing.content.car.TyreType.INTERMEDIATE ? 70.0f : 40.0f;
    }

    public float getTyreWorkingTemperatureMaxCelsius() {
        if (usesEraSlickTemperatures()) return (float) EraSlickCompound.forIndex(getTyreCompound()).workingMax();
        var rain = WetTyrePhysics.eraRainTyre(getTyreType());
        if (usesEraTyreCondition() && rain != null) return (float) rain.treadMax();
        return getTyreType() == com.openwheelracing.content.car.TyreType.SLICK ? (float) tyreWorkingTemperatureMax(getTyreCompound())
            : getTyreType() == com.openwheelracing.content.car.TyreType.INTERMEDIATE ? 80.0f : 50.0f;
    }

    private static final java.util.Set<Integer> LOCAL_DRIVING_DATA_IDS = java.util.stream.Stream.of(
        GEAR, RPM, SPEED, ABS_ENABLED, TRACTION_CONTROL_ENABLED, DRS_ACTIVE, ERS_MODE, TYRE_WEAR, TYRE_WEAR_FL, TYRE_WEAR_FR, TYRE_WEAR_RL, TYRE_WEAR_RR,
        TYRE_SLIP, TYRE_SCRUB_SPEED_FL, TYRE_SCRUB_SPEED_FR, TYRE_SCRUB_SPEED_RL, TYRE_SCRUB_SPEED_RR,
        TYRE_TEMPERATURE, TYRE_TEMPERATURE_FL, TYRE_TEMPERATURE_FR, TYRE_TEMPERATURE_RL, TYRE_TEMPERATURE_RR,
        TYRE_CARCASS_TEMPERATURE_FL, TYRE_CARCASS_TEMPERATURE_FR, TYRE_CARCASS_TEMPERATURE_RL,
        TYRE_CARCASS_TEMPERATURE_RR, ERS_ENERGY, ERS_ACTIVITY, ERS_POWER_KW, ENGINE_SOUND_POWER, ERA_BRAKE_PROFILE, ERA_THROTTLE_PROFILE, ERA_STEERING_PROFILE, ERA_TRAIL_BRAKING,
        TYRE_BLISTER_FL, TYRE_BLISTER_FR, TYRE_BLISTER_RL, TYRE_BLISTER_RR
    ).map(EntityDataAccessor::id).collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** Observer echoes cannot replace newer local solver state. Rules, damage and race data still apply. */
    public java.util.List<SynchedEntityData.DataValue<?>> filterLocalDrivingMetadata(
            java.util.List<SynchedEntityData.DataValue<?>> values) {
        boolean serviceOrRecovery = isRecoveryActive() || isTyreChangeInProgress() || getPitStopTicks() > 0;
        for (var value : values) {
            if (value.id() == RECOVERING.id() && Boolean.TRUE.equals(value.value())
                    || value.id() == PIT_STOP_TICKS.id() && value.value() instanceof Integer ticks && ticks > 0
                    || value.id() == TYRE_SERVICE_PHASE.id() && value.value() instanceof Integer phase && phase != TYRE_PHASE_NONE) {
                serviceOrRecovery = true;
            }
        }
        if (serviceOrRecovery) return values;
        return values.stream().filter(value -> !LOCAL_DRIVING_DATA_IDS.contains(value.id())).toList();
    }

    public void applyLocalDrivingMetadata(java.util.List<SynchedEntityData.DataValue<?>> values) {
        var accepted = filterLocalDrivingMetadata(values);
        entityData.assignValues(accepted);
        // Data callbacks run per field; apply service temperatures after the entire packet's flags arrive.
        if (accepted == values) {
            applySyncedTyreThermalState(true);
            for (int wheel = 0; wheel < eraTyreBlister.length; wheel++) {
                eraTyreBlister[wheel] = getTyreBlistering(wheel);
            }
        }
    }

    public boolean isAutomaticShiftingAllowed() { return entityData.get(AUTO_SHIFT_ALLOWED); }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (level().isClientSide()) {
            int blisterWheel = TYRE_BLISTER_DATA.indexOf(key);
            if (blisterWheel >= 0 && (!rollbackClientBridge || getControllingPassenger() == null || isDrivingSuspended())) {
                float blister = getTyreBlistering(blisterWheel);
                if (blister != (float) eraTyreBlister[blisterWheel]) {
                    eraTyreBlister[blisterWheel] = blister;
                }
            }
            if (key == TYRE_TEMPERATURE || key == TYRE_TEMPERATURE_FL || key == TYRE_TEMPERATURE_FR
                    || key == TYRE_TEMPERATURE_RL || key == TYRE_TEMPERATURE_RR
                    || key == TYRE_CARCASS_TEMPERATURE_FL || key == TYRE_CARCASS_TEMPERATURE_FR
                    || key == TYRE_CARCASS_TEMPERATURE_RL || key == TYRE_CARCASS_TEMPERATURE_RR) {
                applySyncedTyreThermalState();
            }
            if (key == SYNCED_RD_PROFILE) {
                activeErsProfile = ErsDeploymentProfile.fromSyncJson(entityData.get(SYNCED_RD_PROFILE));
            }
            captureHandlingEvent("synced_data_" + key.id());
        }
    }

    void applySyncedTyreThermalState() { applySyncedTyreThermalState(false); }

    private void applySyncedTyreThermalState(boolean explicitReset) {
        // Accepted server echoes are older than the local driving state. Service/recovery may reset it.
        if (!explicitReset && rollbackClientBridge && getControllingPassenger() != null
                && !isTyreChangeInProgress() && !isRecoveryActive()) return;
        // The aggregate is a HUD value, not a replacement for the four contact temperatures.
        tyreTemperatureFlC = lastSyncedTyreTemperatureFlC = entityData.get(TYRE_TEMPERATURE_FL);
        tyreTemperatureFrC = lastSyncedTyreTemperatureFrC = entityData.get(TYRE_TEMPERATURE_FR);
        tyreTemperatureRlC = lastSyncedTyreTemperatureRlC = entityData.get(TYRE_TEMPERATURE_RL);
        tyreTemperatureRrC = lastSyncedTyreTemperatureRrC = entityData.get(TYRE_TEMPERATURE_RR);
        tyreCarcassTemperatureFlC = entityData.get(TYRE_CARCASS_TEMPERATURE_FL);
        tyreCarcassTemperatureFrC = entityData.get(TYRE_CARCASS_TEMPERATURE_FR);
        tyreCarcassTemperatureRlC = entityData.get(TYRE_CARCASS_TEMPERATURE_RL);
        tyreCarcassTemperatureRrC = entityData.get(TYRE_CARCASS_TEMPERATURE_RR);
    }

    public boolean isAbsEnabled() {
        return hasActiveElectronics() && entityData.get(ABS_ENABLED);
    }

    public void setAbsEnabled(boolean enabled) {
        entityData.set(ABS_ENABLED, hasActiveElectronics() && enabled);
    }

    public void toggleAbs() {
        setAbsEnabled(!isAbsEnabled());
    }

    public boolean isTractionControlEnabled() {
        return hasActiveElectronics() && entityData.get(TRACTION_CONTROL_ENABLED);
    }

    public void setTractionControlStrength(double strength) {
        tractionControlStrength = clamp(Double.isFinite(strength) ? strength : 0.35, 0.0, 1.0);
    }

    public double getTractionControlStrength() {
        return tractionControlStrength;
    }

    public void setAssistGripEnvelopes(double tractionControlEnvelope, double absEnvelope) {
        this.tractionControlEnvelope = clamp(Double.isFinite(tractionControlEnvelope) ? tractionControlEnvelope : 1.02, 0.90, 1.10);
        this.absEnvelope = clamp(Double.isFinite(absEnvelope) ? absEnvelope : 0.98, 0.90, 1.10);
    }

    public void setKeyboardStabilityAssistStrength(double strength) {
        keyboardStabilityAssistStrength = clamp(Double.isFinite(strength) ? strength : 0.65, 0.0, 1.0);
    }

    public void setYawAdjustments(double braking, double neutral, double throttle) {
        brakingYawAdjustment = clamp(Double.isFinite(braking) ? braking : 1.0, 0.0, 1.5);
        neutralYawAdjustment = clamp(Double.isFinite(neutral) ? neutral : 1.0, 0.0, 1.5);
        throttleYawAdjustment = clamp(Double.isFinite(throttle) ? throttle : 1.0, 0.0, 1.5);
    }

    public void setTractionControlEnabled(boolean enabled) {
        entityData.set(TRACTION_CONTROL_ENABLED, hasActiveElectronics() && enabled);
    }

    public void toggleTractionControl() {
        setTractionControlEnabled(!isTractionControlEnabled());
    }

    public boolean isDrsActive() {
        return hasActiveElectronics() && entityData.get(DRS_ACTIVE);
    }

    public void setDrsActive(boolean active) {
        entityData.set(DRS_ACTIVE, hasActiveElectronics() && active);
    }

    public void toggleDrs() {
        setDrsActive(!isDrsActive());
    }

    public int getErsMode() {
        return entityData.get(ERS_MODE);
    }

    public String getErsModeLabel() {
        return switch (getErsMode()) {
            case ERS_MODE_HARVEST -> "HARVEST";
            case ERS_MODE_ATTACK -> "ATTACK";
            default -> "BALANCED";
        };
    }

    public float getErsEnergyPercent() {
        return (float) (entityData.get(ERS_ENERGY) / getErsCapacityJoules() * 100.0);
    }

    public int getErsActivity() {
        return entityData.get(ERS_ACTIVITY);
    }

    public float getErsPowerKw() {
        return entityData.get(ERS_POWER_KW);
    }

    public double getErsCapacityJoules() {
        return entityData.get(ERS_CAPACITY);
    }

    public static double ersCapacityJoules() {
        return ERS_CAPACITY_DEFAULT_J;
    }

    public void setErsEnergyJoules(double energyJoules) {
        entityData.set(ERS_ENERGY, (float) clamp(energyJoules, 0.0, getErsCapacityJoules()));
    }

    public void setErsMode(int mode) {
        if (hasActiveElectronics()) entityData.set(ERS_MODE, clampErsMode(mode));
    }

    public int getErsBalancedClipStartKmh() {
        return entityData.get(ERS_BALANCED_CLIP_START);
    }

    public int getErsBalancedClipEndKmh() {
        return entityData.get(ERS_BALANCED_CLIP_END);
    }

    public int getErsHarvestNegativeStartKmh() {
        return entityData.get(ERS_HARVEST_NEGATIVE_START);
    }

    public int getErsHarvestNegativeFullKmh() {
        return entityData.get(ERS_HARVEST_NEGATIVE_FULL);
    }

    public int getErsBalancedStartPowerKw() {
        return entityData.get(ERS_BALANCED_START_POWER);
    }

    public int getErsBalancedEndPowerKw() {
        return entityData.get(ERS_BALANCED_END_POWER);
    }

    public int getErsHarvestStartPowerKw() {
        return entityData.get(ERS_HARVEST_START_POWER);
    }

    public int getErsHarvestEndPowerKw() {
        return entityData.get(ERS_HARVEST_END_POWER);
    }

    public boolean isOvertakeActive() {
        return effectiveAttackPowerKw() > ERS_ATTACK_POWER_DEFAULT_KW;
    }

    private int effectiveAttackPowerKw() {
        int configured = getErsAttackPowerKw();
        if (configured < ERS_ATTACK_POWER_DEFAULT_KW) return configured;
        return Math.max(ERS_ATTACK_POWER_DEFAULT_KW, entityData.get(OVERTAKE_POWER_KW));
    }

    private void updateOvertakePower(ServerLevel level) {
        int power = getControllingPassenger() instanceof ServerPlayer driver
            ? LiveRaceTimingService.overtakePowerKw(level, driver.getUUID(), getUUID()) : 0;
        entityData.set(OVERTAKE_POWER_KW, power);
    }

    private void recordOvertakeCrossing(String gate, double tick) {
        if (rollbackReplay || !(level() instanceof ServerLevel level)) return;
        var driver = lapTimingDriver();
        if (driver == null) return;
        LiveRaceTimingService.recordOvertakeCrossing(level, driver.id(), getUUID(), gate, tick);
        updateOvertakePower(level);
    }

    public int getErsAttackPowerKw() {
        return entityData.get(ERS_ATTACK_POWER);
    }

    public int getErsLicoSpeedThresholdKmh() {
        return entityData.get(ERS_LICO_SPEED_THRESHOLD);
    }

    public double getErsLicoSteeringThresholdDegrees() {
        return entityData.get(ERS_LICO_STEERING_THRESHOLD);
    }

    public double getErsLicoLateralGThreshold() {
        return entityData.get(ERS_LICO_LATERAL_G_THRESHOLD);
    }

    public int getErsLicoHarvestPowerKw() {
        return entityData.get(ERS_LICO_HARVEST_POWER);
    }

    public int getErsLicoBalancedPowerKw() {
        return entityData.get(ERS_LICO_BALANCED_POWER);
    }

    public int getErsLicoAttackPowerKw() {
        return entityData.get(ERS_LICO_ATTACK_POWER);
    }

    public void setErsTuning(int balancedClipStartKmh, int balancedClipEndKmh, int harvestNegativeStartKmh, int harvestNegativeFullKmh,
            int balancedStartPowerKw, int balancedEndPowerKw, int harvestStartPowerKw, int harvestEndPowerKw, double capacityJoules) {
        setErsTuning(balancedClipStartKmh, balancedClipEndKmh, harvestNegativeStartKmh, harvestNegativeFullKmh, balancedStartPowerKw, balancedEndPowerKw, harvestStartPowerKw, harvestEndPowerKw, capacityJoules, getErsAttackPowerKw(),
            getErsLicoSpeedThresholdKmh(), getErsLicoSteeringThresholdDegrees(), getErsLicoLateralGThreshold(), getErsLicoHarvestPowerKw(), getErsLicoBalancedPowerKw(), getErsLicoAttackPowerKw());
    }

    public void setErsTuning(int balancedClipStartKmh, int balancedClipEndKmh, int harvestNegativeStartKmh, int harvestNegativeFullKmh,
            int balancedStartPowerKw, int balancedEndPowerKw, int harvestStartPowerKw, int harvestEndPowerKw, double capacityJoules, int attackPowerKw) {
        setErsTuning(balancedClipStartKmh, balancedClipEndKmh, harvestNegativeStartKmh, harvestNegativeFullKmh, balancedStartPowerKw, balancedEndPowerKw, harvestStartPowerKw, harvestEndPowerKw, capacityJoules, attackPowerKw,
            getErsLicoSpeedThresholdKmh(), getErsLicoSteeringThresholdDegrees(), getErsLicoLateralGThreshold(), getErsLicoHarvestPowerKw(), getErsLicoBalancedPowerKw(), getErsLicoAttackPowerKw());
    }

    public void setErsTuning(int balancedClipStartKmh, int balancedClipEndKmh, int harvestNegativeStartKmh, int harvestNegativeFullKmh,
            int balancedStartPowerKw, int balancedEndPowerKw, int harvestStartPowerKw, int harvestEndPowerKw, double capacityJoules, int attackPowerKw,
            int licoSpeedThresholdKmh, double licoSteeringThresholdDegrees, double licoLateralGThreshold, int licoHarvestPowerKw, int licoBalancedPowerKw, int licoAttackPowerKw) {
        int balancedStart = clampInt(balancedClipStartKmh, 220, 350);
        int balancedEnd = Math.max(balancedStart + 10, clampInt(balancedClipEndKmh, 230, 360));
        int harvestStart = clampInt(harvestNegativeStartKmh, 220, 360);
        int harvestFull = Math.max(harvestStart + 10, clampInt(harvestNegativeFullKmh, 230, 370));
        double currentCapacity = getErsCapacityJoules();
        double newCapacity = clamp(capacityJoules, 2_000_000.0, 12_000_000.0);
        entityData.set(ERS_BALANCED_CLIP_START, balancedStart);
        entityData.set(ERS_BALANCED_CLIP_END, balancedEnd);
        entityData.set(ERS_HARVEST_NEGATIVE_START, harvestStart);
        entityData.set(ERS_HARVEST_NEGATIVE_FULL, harvestFull);
        entityData.set(ERS_BALANCED_START_POWER, clampInt(balancedStartPowerKw, 0, 350));
        entityData.set(ERS_BALANCED_END_POWER, clampInt(balancedEndPowerKw, 0, 350));
        entityData.set(ERS_HARVEST_START_POWER, clampInt(harvestStartPowerKw, -350, 0));
        entityData.set(ERS_HARVEST_END_POWER, clampInt(harvestEndPowerKw, -350, 0));
        entityData.set(ERS_ATTACK_POWER, clampInt(attackPowerKw, 0, 350));
        entityData.set(ERS_LICO_SPEED_THRESHOLD, clampInt(licoSpeedThresholdKmh, 180, 360));
        entityData.set(ERS_LICO_STEERING_THRESHOLD, (float) clamp(licoSteeringThresholdDegrees, 0.2, 8.0));
        entityData.set(ERS_LICO_LATERAL_G_THRESHOLD, (float) clamp(licoLateralGThreshold, 0.05, 1.0));
        entityData.set(ERS_LICO_HARVEST_POWER, clampInt(licoHarvestPowerKw, -350, 0));
        entityData.set(ERS_LICO_BALANCED_POWER, clampInt(licoBalancedPowerKw, -350, 0));
        entityData.set(ERS_LICO_ATTACK_POWER, clampInt(licoAttackPowerKw, -350, 0));
        entityData.set(ERS_CAPACITY, (float) newCapacity);
        if (currentCapacity > 0.0 && newCapacity != currentCapacity) {
            setErsEnergyJoules(entityData.get(ERS_ENERGY) * newCapacity / currentCapacity);
        } else {
            setErsEnergyJoules(entityData.get(ERS_ENERGY));
        }
    }

    public void setErsThresholds(int balancedClipStartKmh, int balancedClipEndKmh, int harvestNegativeStartKmh, int harvestNegativeFullKmh) {
        setErsTuning(
            balancedClipStartKmh,
            balancedClipEndKmh,
            harvestNegativeStartKmh,
            harvestNegativeFullKmh,
            getErsBalancedStartPowerKw(),
            getErsBalancedEndPowerKw(),
            getErsHarvestStartPowerKw(),
            getErsHarvestEndPowerKw(),
            getErsCapacityJoules(),
            getErsAttackPowerKw(),
            getErsLicoSpeedThresholdKmh(),
            getErsLicoSteeringThresholdDegrees(),
            getErsLicoLateralGThreshold(),
            getErsLicoHarvestPowerKw(),
            getErsLicoBalancedPowerKw(),
            getErsLicoAttackPowerKw()
        );
    }

    public void applyErsLimits(int maxCapacityMj, int maxBalancedDeployKw, int maxAttackDeployKw, int maxHarvestNegativeKw) {
        setErsTuning(
            getErsBalancedClipStartKmh(),
            getErsBalancedClipEndKmh(),
            getErsHarvestNegativeStartKmh(),
            getErsHarvestNegativeFullKmh(),
            Math.min(getErsBalancedStartPowerKw(), maxBalancedDeployKw),
            Math.min(getErsBalancedEndPowerKw(), maxBalancedDeployKw),
            -Math.min(Math.abs(getErsHarvestStartPowerKw()), maxHarvestNegativeKw),
            -Math.min(Math.abs(getErsHarvestEndPowerKw()), maxHarvestNegativeKw),
            Math.min(getErsCapacityJoules(), maxCapacityMj * 1_000_000.0),
            Math.min(getErsAttackPowerKw(), maxAttackDeployKw),
            getErsLicoSpeedThresholdKmh(),
            getErsLicoSteeringThresholdDegrees(),
            getErsLicoLateralGThreshold(),
            -Math.min(Math.abs(getErsLicoHarvestPowerKw()), maxHarvestNegativeKw),
            -Math.min(Math.abs(getErsLicoBalancedPowerKw()), maxHarvestNegativeKw),
            -Math.min(Math.abs(getErsLicoAttackPowerKw()), maxHarvestNegativeKw)
        );
    }

    public void cycleErsMode(int direction) {
        if (direction == 0) {
            return;
        }
        int mode = Math.floorMod(getErsMode() + (direction > 0 ? 1 : -1), 3);
        setErsMode(mode);
        playShiftFeedback(mode == ERS_MODE_ATTACK ? 1.25f : mode == ERS_MODE_HARVEST ? 0.75f : 1.0f);
        messageDriver(Component.translatable("message.openwheelracing.ers_mode", Component.translatable("screen.openwheelracing.setup.ers." + getErsModeLabel().toLowerCase(java.util.Locale.ROOT))));
    }

    public void cycleErsModeLocal(int direction) {
        if (direction != 0) {
            setErsMode(Math.floorMod(getErsMode() + (direction > 0 ? 1 : -1), 3));
        }
    }

    private static int clampErsMode(int mode) {
        return Math.max(ERS_MODE_HARVEST, Math.min(ERS_MODE_ATTACK, mode));
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public float getFrontWheelSteerDegrees() {
        return (float) Math.toDegrees(steeringAngle);
    }

    public double getDebugVelocityLong() { return debugVelocityLong; }
    public double getDebugVelocityLat() { return debugVelocityLat; }
    public double getDebugYawRate() { return yawRate; }
    public double getDebugDriveForce() { return debugDriveForce; }
    public double getDebugDragForce() { return debugDragForce; }
    public double getDebugFlLatForce() { return debugFlLatForce; }
    public double getDebugFrLatForce() { return debugFrLatForce; }
    public double getDebugRlLatForce() { return debugRlLatForce; }
    public double getDebugRrLatForce() { return debugRrLatForce; }
    public double getDebugFlLongForce() { return debugFlLongForce; }
    public double getDebugFrLongForce() { return debugFrLongForce; }
    public double getDebugRlLongForce() { return debugRlLongForce; }
    public double getDebugRrLongForce() { return debugRrLongForce; }
    public double getDebugFlLoad() { return debugFlLoad; }
    public double getDebugFrLoad() { return debugFrLoad; }
    public double getDebugRlLoad() { return debugRlLoad; }
    public double getDebugRrLoad() { return debugRrLoad; }
    public double getDebugFlDemand() { return debugFlDemand; }
    public double getDebugFrDemand() { return debugFrDemand; }
    public double getDebugRlDemand() { return debugRlDemand; }
    public double getDebugRrDemand() { return debugRrDemand; }
    public double getDebugFlSlipAngleDegrees() { return Math.toDegrees(debugFlSlipAngle); }
    public double getDebugFrSlipAngleDegrees() { return Math.toDegrees(debugFrSlipAngle); }
    public double getDebugRlSlipAngleDegrees() { return Math.toDegrees(debugRlSlipAngle); }
    public double getDebugRrSlipAngleDegrees() { return Math.toDegrees(debugRrSlipAngle); }
    public double getDebugFlPatchLongitudinalSpeed() { return debugFlPatchLongitudinalSpeed; }
    public double getDebugFrPatchLongitudinalSpeed() { return debugFrPatchLongitudinalSpeed; }
    public double getDebugRlPatchLongitudinalSpeed() { return debugRlPatchLongitudinalSpeed; }
    public double getDebugRrPatchLongitudinalSpeed() { return debugRrPatchLongitudinalSpeed; }
    public double getDebugDownforce() { return debugDownforce; }

    public Vec3 getWheelSoundPosition(double sideOffset, double lengthOffset) {
        double yaw = Math.toRadians(getYRot());
        Vec3 forward = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
        Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
        return position().add(right.scale(sideOffset)).add(forward.scale(lengthOffset)).add(0.0, 0.25, 0.0);
    }

    public int getCurrentLapTicks() {
        return entityData.get(CURRENT_LAP_TICKS);
    }

    public int getBestLapTicks() {
        return entityData.get(BEST_LAP_TICKS);
    }

    public int getCompletedLapTicks() {
        return entityData.get(COMPLETED_LAP_TICKS);
    }

    public int getCompletedLapLingerTicks() {
        return entityData.get(COMPLETED_LAP_LINGER_TICKS);
    }

    public int getCompletedLapResult() {
        return entityData.get(COMPLETED_LAP_RESULT);
    }

    public boolean hasCheckpoint() {
        return entityData.get(CHECKPOINT_ARMED);
    }

    public boolean hasTyres() { return entityData.get(TYRES_FITTED); }
    public void setTyresFitted(boolean fitted) { entityData.set(TYRES_FITTED, fitted); }

    public boolean isInPitStop() {
        return entityData.get(PIT_STOP_TICKS) > 0 || getTyreServicePhase() != TYRE_PHASE_NONE;
    }

    public int getPitStopTicks() {
        return entityData.get(PIT_STOP_TICKS);
    }

    public int getPitServiceDuration() { return entityData.get(TYRE_SERVICE_DURATION); }
    public int getTyreServicePhase() { return entityData.get(TYRE_SERVICE_PHASE); }
    public boolean isTyreChangeInProgress() { return getTyreServicePhase() != TYRE_PHASE_NONE; }
    public boolean isJacked() { return getTyreServicePhase() >= TYRE_PHASE_JACKING_UP; }

    public float getJackLift(float partialTick) {
        int phase = getTyreServicePhase();
        int duration = Math.max(1, getPitServiceDuration());
        float remaining = Math.max(0.0f, getPitStopTicks() - partialTick);
        if (phase == TYRE_PHASE_JACKING_UP) return 0.16f * (1.0f - remaining / duration);
        if (phase == TYRE_PHASE_LOWERING) return 0.16f * remaining / duration;
        return phase == TYRE_PHASE_NONE ? 0.0f : 0.16f;
    }

    public Component getPitServiceStage() {
        String state = switch (getTyreServicePhase()) {
            case TYRE_PHASE_JACKING_UP -> "raising";
            case TYRE_PHASE_READY_REMOVE, TYRE_PHASE_READY_LOWER -> "raised_fitted";
            case TYRE_PHASE_REMOVING -> "removing";
            case TYRE_PHASE_READY_INSTALL -> "raised_tyreless";
            case TYRE_PHASE_INSTALLING -> "installing";
            case TYRE_PHASE_LOWERING -> "lowering";
            default -> "servicing";
        };
        return Component.translatable("message.openwheelracing.pit." + state);
    }

    public boolean tryStartPitStop(Player player) {
        if (getControllingPassenger() != player || isRecoveryActive() || !hasTyres()) return false;
        if (!isOnPitStopMark()) {
            messageDriver(Component.translatable("message.openwheelracing.pit.stop_mark_only"));
            return false;
        }
        double speed = Math.sqrt(getDeltaMovement().x * getDeltaMovement().x + getDeltaMovement().z * getDeltaMovement().z);
        if (speed > 0.05) {
            messageDriver(Component.translatable("message.openwheelracing.pit.stop_before_service"));
            return false;
        }
        if (isInPitStop()) {
            return false;
        }
        int rubberAvailable = player.getInventory().countItem(OWRItems.RUBBER.get());
        if (rubberAvailable < PIT_RUBBER_COST) {
            messageDriver(Component.translatable("message.openwheelracing.pit.rubber_required", PIT_RUBBER_COST));
            return false;
        }
        player.getInventory().clearOrCountMatchingItems(item -> item.is(OWRItems.RUBBER.get()), PIT_RUBBER_COST, player.inventoryMenu.getCraftSlots());
        entityData.set(PIT_STOP_TICKS, PIT_STOP_DURATION);
        entityData.set(PIT_SERVICE_KIND, PIT_SERVICE_GENERAL);
        syncServerOperation(false);
        messageDriver(Component.translatable("message.openwheelracing.pit.servicing"));
        return true;
    }

    private boolean tryStartTyreService(Player player, ItemStack jackStack) {
        if (!isOnPitStopMark()) {
            messagePitCrew(player, Component.translatable("message.openwheelracing.pit.jack_mark_only"));
            return false;
        }
        double speed = Math.sqrt(getDeltaMovement().x * getDeltaMovement().x + getDeltaMovement().z * getDeltaMovement().z);
        if (speed > 0.05) {
            messagePitCrew(player, Component.translatable("message.openwheelracing.pit.stop_before_jacking"));
            return false;
        }
        if (isInPitStop() || player.getCooldowns().isOnCooldown(jackStack)) {
            return false;
        }
        pitCrewPlayerId = player.getUUID();
        entityData.set(PIT_SERVICE_KIND, PIT_SERVICE_TYRES);
        startTyrePhase(player, TYRE_PHASE_JACKING_UP, jackStack);
        messageDriver(Component.translatable("message.openwheelracing.pit.jacking"));
        return true;
    }

    private boolean handleTyreServiceInteraction(Player player, ItemStack heldStack) {
        // Only an in-flight action owns the technician lease; idle raised cars may be shared by a crew.
        if (getPitStopTicks() == 0) pitCrewPlayerId = player.getUUID();
        if (!player.getUUID().equals(pitCrewPlayerId)) {
            messagePitCrew(player, Component.translatable("message.openwheelracing.pit.technician_busy"));
            return true;
        }
        int phase = getTyreServicePhase();
        boolean jack = heldStack.is(OWRItems.JACK.get());
        if (getPitStopTicks() > 0) {
            if (jack) {
                if (phase == TYRE_PHASE_JACKING_UP || phase == TYRE_PHASE_LOWERING) {
                    int duration = Math.max(1, getPitServiceDuration());
                    int reverseTicks = Math.max(0, duration - getPitStopTicks());
                    entityData.set(TYRE_SERVICE_PHASE,
                        phase == TYRE_PHASE_JACKING_UP ? TYRE_PHASE_LOWERING : TYRE_PHASE_JACKING_UP);
                    entityData.set(PIT_STOP_TICKS, reverseTicks);
                    if (reverseTicks == 0) completeTyrePhase();
                    else syncServerOperation(false);
                } else {
                    refundReservedTyres(player);
                    startTyrePhase(player, TYRE_PHASE_LOWERING, heldStack);
                }
            } else messagePitCrew(player, getPitServiceStage());
            return true;
        }
        if (jack) startRequestedTyreAction(player, TYRE_ACTION_LOWER, heldStack);
        else if (heldStack.isEmpty() && hasTyres()) startRequestedTyreAction(player, TYRE_ACTION_REMOVE, heldStack);
        else if (heldStack.is(OWRItems.TIRES.get()) && !hasTyres()) startRequestedTyreAction(player, TYRE_ACTION_INSTALL, heldStack);
        else messagePitCrew(player, Component.translatable(hasTyres()
            ? "message.openwheelracing.pit.remove_first" : "message.openwheelracing.pit.fit_tyres"));
        return true;
    }

    private void refundReservedTyres(Player player) {
        if (!newTyresReserved) return;
        giveOrDropTyres(player, TyreItem.create(pendingTyreCompound,
            com.openwheelracing.content.car.TyreType.fromId(pendingTyreType), 1, pendingTyreRemaining));
        newTyresReserved = false;
    }

    private void startRequestedTyreAction(Player player, int action, ItemStack heldStack) {
        switch (action) {
            case TYRE_ACTION_REMOVE -> {
                removedTyreCompound = getTyreCompound();
                removedTyreType = getTyreType().id();
                removedTyreRemaining = TyreItem.normalizeRemainingPercent(100.0 - getTyreWearPercent());
                startTyrePhase(player, TYRE_PHASE_REMOVING, ItemStack.EMPTY);
            }
            case TYRE_ACTION_INSTALL -> {
                if (!newTyresReserved && !reserveNewTyres(player, heldStack)) return;
                startTyrePhase(player, TYRE_PHASE_INSTALLING, new ItemStack(OWRItems.TIRES.get()));
            }
            case TYRE_ACTION_LOWER -> startTyrePhase(player, TYRE_PHASE_LOWERING, heldStack);
            default -> { }
        }
    }

    private boolean reserveNewTyres(Player player, ItemStack heldStack) {
        if (!heldStack.is(OWRItems.TIRES.get())) return false;
        var tyreType = TyreItem.getType(heldStack);
        if (tyreType != normalizeTyreType(tyreType)) {
            messagePitCrew(player, Component.translatable("message.openwheelracing.pit.safety_car_wets"));
            return false;
        }
        pendingTyreCompound = TyreItem.getCompound(heldStack);
        pendingTyreType = tyreType.id();
        pendingTyreRemaining = TyreItem.getRemainingPercent(heldStack);
        newTyresReserved = true;
        if (!player.getAbilities().instabuild || CarHardware.isRegistered(heldStack)) heldStack.shrink(1);
        return true;
    }

    private void startTyrePhase(Player player, int phase, ItemStack cooldownStack) {
        int duration = PitTyreServiceTiming.durationFromRoll(random.nextInt(5));
        entityData.set(TYRE_SERVICE_PHASE, phase);
        entityData.set(TYRE_SERVICE_DURATION, duration);
        entityData.set(PIT_STOP_TICKS, duration);
        if (!cooldownStack.isEmpty()) player.getCooldowns().addCooldown(cooldownStack, duration);
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.METAL_PRESSURE_PLATE_CLICK_ON, SoundSource.PLAYERS, 0.55f, 0.9f + random.nextFloat() * 0.2f);
        messagePitCrew(player, getPitServiceStage());
        syncServerOperation(false);
    }

    public void crossStartFinishLine(BlockPos pos, Direction markerFacing) {
        crossStartFinishLine(pos, markerFacing, 1.0, "block:" + pos.asLong());
    }

    private void crossStartFinishLine(BlockPos pos, Direction markerFacing, double movementT) {
        crossStartFinishLine(pos, markerFacing, movementT, "block:" + pos.asLong());
    }

    private void crossStartFinishLine(BlockPos pos, Direction markerFacing, double movementT, String gateKey) {
        boolean forwardPass = isForwardPass(markerFacing);
        double plane = markerFacing.getAxis() == Direction.Axis.X ? pos.getX() + 0.5 : pos.getZ() + 0.5;
        handleStartFinishCrossing(pos, movementT, gateKey, forwardPass, true,
            markerFacing.getAxis() == Direction.Axis.X, plane);
    }

    private void handleStartFinishCrossing(BlockPos pos, double movementT, String gateKey, boolean forwardPass,
                                           boolean blockGate, boolean axisX, double plane) {
        if (!supportsLapTiming()) {
            return;
        }
        long packed = pos.asLong();
        if (gateKey.equals(lockedStartFinishGate)) {
            return;
        }
        if (packed == lastStartFinishMarker && level().getGameTime() == lastStartFinishTriggerAt) {
            return;
        }
        lastStartFinishMarker = packed;
        lastStartFinishTriggerAt = level().getGameTime();
        if (blockGate) {
            lockedStartFinishGate = gateKey;
            lockedStartFinishPlane = plane;
            lockedStartFinishAxisX = axisX;
        }
        if (!forwardPass) {
            invalidateLap("reverse pass");
            return;
        }

        // Survey completion belongs to the configured detection-line crossing, not to
        // whether race lap timing currently has a valid start timestamp.
        if (getControllingPassenger() instanceof ServerPlayer surveyDriver) {
            SurveyRouteRuntime.onLapFinish(this, surveyDriver).ifPresent(result -> {
                if (result instanceof SurveyRouteRuntime.FinishSuccess success) {
                    messageDriver(Component.translatable("message.openwheelracing.survey.saved", Math.round(success.route().length()), success.route().nodes().size()));
                } else if (result instanceof SurveyRouteRuntime.FinishFailure failure) {
                    messageDriver(Component.translatable("message.openwheelracing.survey.failed"));
                }
            });
        }

        if (level() instanceof ServerLevel serverLevel
            && !com.openwheelracing.content.race.weekend.GrandPrixWeekendService.allowsLapRecording(serverLevel)) {
            return;
        }
        finishCrossingSerial++;
        double crossingTime = preciseGameTime(movementT);
        recordOvertakeCrossing(gateKey, crossingTime);
        long gameTime = level().getGameTime();
        if (lapStartedAt >= 0.0) {
            if (LapAttemptRules.validStart(lapTimerArmed, lapStartEligible) && isCheckpointCheckEnabled() && visitedCheckpoints.isEmpty() && visitedStewardCheckpoints == 0) {
                invalidateLap("no checkpoints crossed");
                startLap(crossingTime, Component.translatable("message.openwheelracing.lap.started_cross_checkpoints"));
                return;
            }
            if (completeLap(pos, gameTime, crossingTime)) {
                startLap(crossingTime, null);
            } else {
                startLap(crossingTime, Component.translatable("message.openwheelracing.lap.started_cross_checkpoints"));
            }
            return;
        } else {
            messageDriver(Component.translatable("message.openwheelracing.lap.started"));
        }

        startLap(crossingTime, null);
    }

    public void crossCheckpoint(BlockPos pos, Direction markerFacing) {
        if (!supportsLapTiming()) {
            return;
        }
        if (!isCheckpointCheckEnabled()) {
            return;
        }
        if (!isForwardPass(markerFacing)) {
            invalidateLap("reverse checkpoint pass");
            return;
        }
        if (lapStartedAt < 0.0) {
            return;
        }
        long packed = pos.asLong();
        if (!visitedCheckpointSet.add(packed)) {
            return;
        }
        visitedCheckpoints.add(packed);
        entityData.set(CHECKPOINT_ARMED, true);
        messageDriver(Component.translatable("message.openwheelracing.checkpoint_count", visitedCheckpoints.size()));
    }

    /** Clears preparation/formation intervals without creating an invalid lap record. */
    public void resetSessionLapTiming() {
        completedSectors = List.of();
        completedSectorLayoutId = null;
        configuredFinishLocked = false;
        lapStartedAt = -1.0;
        lapStartEligible = false;
        lapTimerArmed = false;
        lapDriverId = null;
        lapProfileCollector.reset();
        lapTelemetryRecorder.reset();
        resetLapProgress();
        lastStartFinishMarker = Long.MIN_VALUE;
        lastStartFinishTriggerAt = -1L;
        entityData.set(CURRENT_LAP_TICKS, 0);
        entityData.set(COMPLETED_LAP_TICKS, 0);
        entityData.set(COMPLETED_LAP_LINGER_TICKS, 0);
        entityData.set(CHECKPOINT_ARMED, false);
        sendTimingDeltaReset();
    }

    @Nullable
    private LapTimingDriver lapTimingDriver() {
        Entity passenger = getControllingPassenger();
        if (passenger != null && !(passenger instanceof Player)) return null;
        Player player = passenger instanceof Player value ? value : null;
        if (isSafetyCar()) return player != null && player.isAlive() ? LapTimingDriver.SAFETY_CAR : null;
        return LapTimingDriver.resolve(
            player == null ? null : player.getUUID(), player == null ? "" : player.getScoreboardName(),
            player != null && player.isAlive(), getBasicAiIdentity().orElse(null), isAutonomousControlEnabled());
    }

    private LapTimingScope timingScope() {
        if (getControllingPassenger() instanceof Player player) {
            return LapTimingPreferences.get(player.getUUID());
        }
        return LapTimingScope.SESSION;
    }

    private void startLap(double gameTime, @Nullable Component message) {
        beginLapAttempt(gameTime, message, true);
    }

    private void beginLapAttempt(double gameTime, @Nullable Component message, boolean fromStartLine) {
        var driver = lapTimingDriver();
        if (driver == null) return;
        lapStartedAt = gameTime;
        estimatedLapStart = false;
        lapStartEligible = fromStartLine;
        lapTimerArmed = fromStartLine;
        lapMovementMeters = 0.0;
        if (!driver.id().equals(lapDriverId)) {
            completedSectors = List.of();
            completedSectorLayoutId = null;
        }
        lapDriverId = driver.id();
        resetLapProgress();
        if (fromStartLine && surveyCompensator != null) surveyCompensator.restartAtFinish(position(), gameTime, Math.toRadians(getYRot() + 90.0F));
        if (fromStartLine && getControllingPassenger() instanceof ServerPlayer player) SurveyRouteRuntime.onLapStart(this, player);
        if (level() instanceof ServerLevel serverLevel) {
            TrackSurveyData surveys = TrackSurveyData.get(serverLevel);
            TrackDefinitionsData.get(serverLevel).activeTrack(serverLevel.dimension().identifier().toString())
                .flatMap(track -> {
                    if (fromStartLine && !isSafetyCar()) surveys.timingLayout(serverLevel, track).ifPresent(layout -> {
                        surveySplits = new SurveySplitTiming(layout, OWRLapRecords.get(serverLevel).getActiveSessionId());
                        surveyMiniStatuses.addAll(java.util.Collections.nCopies(layout.minisectorCount(), OWRNetwork.TIMING_STATUS_UNREACHED));
                        liveSectors.addAll(java.util.Collections.nCopies(3, SectorPerformance.PENDING));
                    });
                    return surveys.get(track.trackId());
                })
                .ifPresentOrElse(route -> {
                    lapProfileCollector.start(route, driver.id(), gameTime);
                    lapTelemetryRecorder.start(route, driver.id(), driver.name(),
                        serverLevel.dimension().identifier().toString(), gameTime);
                }, () -> {
                    lapProfileCollector.reset();
                    lapTelemetryRecorder.startUntracked(driver.id(), driver.name(), serverLevel.dimension().identifier().toString(), gameTime);
                });
        }
        if (message != null) messageDriver(message);
        sendTimingDeltaReset();
    }

    private void sendTimingDeltaReset() {
        if (!(level() instanceof ServerLevel serverLevel) || !(getControllingPassenger() instanceof ServerPlayer player)) {
            return;
        }
        int segmentCount = surveySplits != null ? surveySplits.layout().minisectorCount()
            : TrackDefinitionsData.get(serverLevel).activeTrack(serverLevel.dimension().identifier().toString())
                .filter(track -> TrackSurveyData.get(serverLevel).get(track.trackId()).isEmpty())
                .map(track -> timingSegments(track).size()).orElse(0);
        OWRNetwork.sendTimingDeltaReset(player, segmentCount);
    }

    private boolean completeLap(BlockPos startFinishPos, long gameTime, double crossingTime) {
        int lapMillis = Math.max(1, elapsedMillisAt(crossingTime));
        var driver = lapTimingDriver();
        if (!(level() instanceof ServerLevel serverLevel) || driver == null
            || lapDriverId != null && !lapDriverId.equals(driver.id())) {
            return false;
        }
        if (LapAttemptRules.shouldDiscard(lapMillis, lapMovementMeters)) return false;
        // The actual start-line trigger wins even if telemetry begins outside the grace zone.
        if (!LapAttemptRules.validStart(lapTimerArmed, lapStartEligible)) {
            recordInvalidTelemetry(serverLevel, driver.id(), driver.name(), startFinishPos, lapMillis,
                "did not start at start line", crossingTime);
            return false;
        }
        int minimumLapMillis = OWRRaceControlState.get(serverLevel).getMinimumValidLapTicks() * 50;
        if (lapMillis <= minimumLapMillis) {
            recordInvalidTelemetry(serverLevel, lapTelemetryRecorder.driverId(), lapTelemetryRecorder.driverName(),
                startFinishPos, lapMillis, "below minimum lap time");
            messageDriver(Component.translatable("message.openwheelracing.race_director.lap_ignored", String.format("%.1f", minimumLapMillis / 1000.0f)));
            return false;
        }
        Optional<TrackDefinition> activeTrack = TrackDefinitionsData.get(serverLevel).activeTrack(serverLevel.dimension().identifier().toString());
        List<TrackDefinition.StewardLine> timingSegments = activeTrack.map(track -> timingSegments(serverLevel, track)).orElse(List.of());
        if (isCheckpointCheckEnabled() && !allTimingSegmentsHit(timingSegments)) {
            invalidateLap("missed checkpoints");
            return false;
        }
        if (estimatedLapStart) {
            recordSurveyCompensatedLap(serverLevel, driver, startFinishPos, crossingTime);
            return true;
        }
        OWRLapRecords records = OWRLapRecords.get(serverLevel);
        LapTimingScope timingScope = timingScope();
        int previousBest = records.getBestLap(driver.id(), timingScope);
        int previousOverallBest = records.getOverallBestLapMillis(timingScope);
        lapTelemetryRecorder.sampleFinish(crossingTime, lapProfileCollector.latest(), position(), getSpeedKmh());
        Optional<LapTelemetryRecorder.Snapshot> capturedTelemetry = lapTelemetryRecorder.finish(0L, lapMillis);
        List<LapTelemetryLapSplitter.Split> reconstructedSplits = capturedTelemetry
            .map(snapshot -> LapTelemetryLapSplitter.split(snapshot, startFinishRouteDistance(serverLevel, activeTrack), minimumLapMillis))
            .orElse(List.of());
        // The accumulated checkpoint set cannot prove that every inferred lap passed every
        // required checkpoint, so never turn one validated interval into multiple valid laps.
        if (isCheckpointCheckEnabled() || surveyCompensator != null) reconstructedSplits = List.of();
        boolean reconstructed = reconstructedSplits.size() > 1;
        int checkpointCount = visitedCheckpoints.size() + visitedStewardCheckpoints;
        OWRLapRecords.CarSnapshot carSnapshot = new OWRLapRecords.CarSnapshot(
            setup.power(), setup.grip(), setup.aero(), setup.gearing(), Math.round(getDamagePercent()),
            Math.round(getTyreWearPercent()), isAbsEnabled(), (getTyreType() == com.openwheelracing.content.car.TyreType.SLICK ? "SLICK / C" + (getTyreCompound() + 1) : getTyreType().name()),
            Math.round(entityData.get(BOP_WEIGHT_MULTIPLIER) * 100), Math.round(entityData.get(BOP_POWER_MULTIPLIER) * 100), lapMovementMeters);
        if (surveyRecoveryBoundary) carSnapshot = carSnapshot.withRecoveredTiming();
        long completedAtMillis = System.currentTimeMillis();
        List<OWRLapRecords.LapRecord> completedRecords = new ArrayList<>();
        completedSectors = List.of();
        completedSectorLayoutId = null;
        if (reconstructed) {
            LapTelemetryRecorder.Snapshot telemetry = capturedTelemetry.orElseThrow();
            for (int index = 0; index < reconstructedSplits.size(); index++) {
                LapTelemetryLapSplitter.Split split = reconstructedSplits.get(index);
                long splitGameTime = gameTime - Math.max(0L,
                    (long) Math.ceil((lapMillis - split.endElapsedMillis()) / 50.0));
                long splitWorldTime = completedAtMillis - Math.max(0L, (long) (lapMillis - split.endElapsedMillis()));
                OWRLapRecords.LapRecord reconstructedRecord = records.recordLap(driver.id(),
                    driver.name(), split.lapMillis(), splitGameTime, splitWorldTime,
                    serverLevel.dimension().identifier().toString(), startFinishPos.asLong(), checkpointCount,
                    new OWRLapRecords.CarSnapshot(carSnapshot.power(), carSnapshot.grip(), carSnapshot.aero(), carSnapshot.gearing(),
                        carSnapshot.damagePercent(), carSnapshot.tyreWearPercent(), carSnapshot.absEnabled(), carSnapshot.tyre(),
                        carSnapshot.bopWeightPercent(), carSnapshot.bopPowerPercent(),
                        (telemetry.coveredDistanceCm()[split.endSample()] - telemetry.coveredDistanceCm()[split.startSample()]) / 100.0));
                completedRecords.add(reconstructedRecord);
                LapTelemetryStore.save(serverLevel.getServer(), telemetry.slice(reconstructedRecord.id(), split));
            }
            messageDriver(Component.translatable("message.openwheelracing.telemetry.recovered", reconstructedSplits.size(),
                LapTelemetryLapSplitter.SAMPLE_INTERVAL_PENALTY_MILLIS));
        } else {
            SurveySectorTimes sectors = activeTrack.map(track -> finishSurveySplits(serverLevel, records, track, driver.id(), lapMillis)).orElse(null);
            OWRLapRecords.LapRecord lapRecord = records.recordLap(driver.id(), driver.name(), lapMillis,
                gameTime, completedAtMillis, serverLevel.dimension().identifier().toString(), startFinishPos.asLong(), checkpointCount, carSnapshot, sectors);
            completedRecords.add(lapRecord);
            capturedTelemetry.ifPresent(snapshot -> LapTelemetryStore.save(serverLevel.getServer(), snapshot.withLapId(lapRecord.id(), lapMillis)));
            activeTrack.ifPresent(track -> commitValidTimingSegments(records, driver.id(),
                serverLevel.dimension().identifier().toString(), track, timingSegments));
        }
        int completedLapMillis = completedRecords.getLast().lapMillis();
        entityData.set(CURRENT_LAP_TICKS, completedLapMillis);
        reconcileLiveRaceLapCount(serverLevel, records, driver.id(), driver.kind());
        if (!reconstructed && activeTrack.isPresent()) {
            OWRLapRecords.LapRecord lapRecord = completedRecords.getFirst();
            OWRLapProfiles.BestLapProfile profile = lapProfileCollector.finishTiming(serverLevel.dimension().identifier().toString(),
                activeTrack.get().trackId(), driver.name(), isSafetyCar() ? OWRLapProfiles.Origin.SAFETY_CAR
                    : driver.kind() == RaceParticipantKind.AI ? OWRLapProfiles.Origin.AI : OWRLapProfiles.Origin.PLAYER, lapRecord.id(),
                records.getActiveSessionId(), completedLapMillis, gameTime);
            if (profile != null && lapProfileCollector.route() != null
                && profile.trackId().equals(lapProfileCollector.route().trackId())) {
                if (OWRLapProfiles.get(serverLevel).putIfFaster(profile)) messageDriver(Component.translatable(
                    profile.hasRecordedLine() ? "message.openwheelracing.lap.profile_saved_with_line" : "message.openwheelracing.lap.profile_saved_no_line"));
            } else {
                messageDriver(Component.translatable("message.openwheelracing.lap.reference_unavailable", Math.round(lapProfileCollector.coverage() * 100.0)));
            }
        }
        int bestLap = records.getBestLap(driver.id(), timingScope);
        boolean personalBest = bestLap != 0 && bestLap != previousBest && bestLap == completedLapMillis;
        int lapResult = previousOverallBest == 0 || completedLapMillis < previousOverallBest
            ? LAP_RESULT_OVERALL_BEST
            : personalBest ? LAP_RESULT_PERSONAL_BEST : LAP_RESULT_SLOWER;
        entityData.set(BEST_LAP_TICKS, bestLap);
        entityData.set(COMPLETED_LAP_TICKS, completedLapMillis);
        entityData.set(COMPLETED_LAP_LINGER_TICKS, COMPLETED_LAP_LINGER_DURATION);
        entityData.set(COMPLETED_LAP_RESULT, lapResult);
        OWRNetwork.broadcastRankingBoard(serverLevel.getServer(), serverLevel);
        if (participatesInRaceTiming() && getControllingPassenger() instanceof Player player) awardCompleteLapAdvancement(serverLevel, player);
        messageDriver(Component.translatable(personalBest ? "message.openwheelracing.lap.complete_personal_best" : "message.openwheelracing.lap.complete",
            formatLapTime(completedLapMillis), visitedCheckpoints.size() + visitedStewardCheckpoints));
        return true;
    }

    private double startFinishRouteDistance(ServerLevel level, Optional<TrackDefinition> activeTrack) {
        return activeTrack.flatMap(track -> track.startFinish().flatMap(line -> TrackSurveyData.get(level)
            .get(track.trackId()).flatMap(route -> {
                SurveyRouteModel model = route.toModel();
                SurveyRouteModel.Point midpoint = new SurveyRouteModel.Point(
                    (line.left().x() + line.right().x()) * 0.5,
                    (line.left().y() + line.right().y()) * 0.5,
                    (line.left().z() + line.right().z()) * 0.5);
                return SurveyRouteGeometry.candidates(model, midpoint, line.headingRadians(), -1, model.nodes().size())
                    .stream()
                    .min(java.util.Comparator.comparingDouble(candidate -> candidate.horizontalDistance() * candidate.horizontalDistance()
                        + candidate.verticalDelta() * candidate.verticalDelta()))
                    .map(SurveyRouteGeometry.Candidate::distanceAlongRoute);
            }))).orElse(Double.NaN);
    }

    private void reconcileLiveRaceLapCount(ServerLevel level, OWRLapRecords records, UUID driverId, RaceParticipantKind kind) {
        if (!participatesInRaceTiming()) return;
        long validLaps = records.getRaceSessionLaps(records.getActiveSessionId()).stream()
            .filter(lap -> lap.driverId().equals(driverId)).count();
        LiveRaceTimingService.reconcileCompletedLaps(level,
            new RaceParticipantKey(driverId, kind), (int) Math.min(Integer.MAX_VALUE, validLaps));
    }

    private void awardCompleteLapAdvancement(ServerLevel serverLevel, Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        serverPlayer.getAdvancements().award(serverLevel.getServer().getAdvancements().get(Identifier.fromNamespaceAndPath("openwheelracing", "progression/complete_lap")), "complete_lap");
    }

    private void resetLapProgress() {
        surveySplits = null;
        surveyMiniStatuses.clear();
        liveSectors.clear();
        pendingSurveyCrossing = null;
        if (surveyCompensator != null) surveyCompensator.reset();
        visitedCheckpoints.clear();
        visitedCheckpointSet.clear();
        lockedStartFinishGate = "";
        lockedStartFinishPlane = Double.NaN;
        visitedTimingSegments.clear();
        currentLapCumulativeBySegment.clear();
        currentLapMiniBySegment.clear();
        currentLapStatusBySegment.clear();
        lastCrossedTimingSegment = "";
        lastTimingSegmentElapsedMillis = 0;
        visitedStewardCheckpoints = 0;
        entityData.set(CHECKPOINT_ARMED, false);
        entityData.set(CURRENT_LAP_TICKS, 0);
    }

    public void shiftUp() {
        if (getGear() < vehicleProfile().maxForwardGear()) {
            setGear(clampGear(getGear() + 1));
            playShiftFeedback(1.1f);
            messageDriver(Component.translatable("message.openwheelracing.gear", getGearLabel()));
            logShift("up");
        }
    }

    public void shiftDown() {
        if (getGear() > REVERSE_GEAR) {
            setGear(clampGear(getGear() - 1));
            playShiftFeedback(0.8f);
            messageDriver(Component.translatable("message.openwheelracing.gear", getGearLabel()));
            logShift("down");
        }
    }

    public void shiftLocal(int direction) {
        if (direction > 0 && getGear() < vehicleProfile().maxForwardGear()) {
            setGear(clampGear(getGear() + 1));
        } else if (direction < 0 && getGear() > REVERSE_GEAR) {
            setGear(clampGear(getGear() - 1));
        }
    }

    private void setGear(int gear) {
        int previousGear = getGear();
        entityData.set(GEAR, gear);
        if (previousGear == NEUTRAL_GEAR && gear != NEUTRAL_GEAR && getRpm() > vehicleProfile().launchRpm()) {
            clutchReleaseTicks = CLUTCH_RELEASE_TICKS;
            clutchReleaseRpm = getRpm();
        }
        if (gear == NEUTRAL_GEAR) {
            clutchReleaseTicks = 0;
            clutchReleaseRpm = 0;
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level() instanceof ServerLevel server && !rollbackReplay) {
            updateOvertakePower(server);
            updateErsDeploymentContext(server);
            if (usesTyreCondition()) {
                entityData.set(TRACK_TYRE_PRESSURE,
                    com.openwheelracing.content.vault.TrackTyrePressure.get(server));
            }
        }
        previousTerrainBumpPitch = terrainBumpPitch;
        SurfaceProfile bumpSurface = getCurrentSurface();
        float targetBumpPitch = LooseSurfacePhysics.bumpPitchDegrees(
            !entityData.get(RECOVERING) && onGround()
                && (bumpSurface == SurfaceProfile.SAND || bumpSurface == SurfaceProfile.GRAVEL),
            getSpeedKmh() / 3.6, tickCount, getUUID().hashCode());
        terrainBumpPitch += (targetBumpPitch - terrainBumpPitch) * 0.65f;

        if (entityData.get(RECOVERING)) {
            if (!level().isClientSide()) tickRecovery();
            return;
        }

        if (!level().isClientSide() && newTyresReserved && getTyreServicePhase() != TYRE_PHASE_INSTALLING) {
            ServerPlayer crew = pitCrewPlayer();
            if (crew != null) refundReservedTyres(crew);
            else if (level() instanceof ServerLevel server) {
                spawnAtLocation(server, TyreItem.create(pendingTyreCompound,
                    com.openwheelracing.content.car.TyreType.fromId(pendingTyreType), 1, pendingTyreRemaining));
                newTyresReserved = false;
            }
        }
        if (!level().isClientSide() && legacyRemovedTyreReturnPending) {
            legacyRemovedTyreReturnPending = false;
            ItemStack oldTyres = TyreItem.create(removedTyreCompound,
                com.openwheelracing.content.car.TyreType.fromId(removedTyreType), 1, removedTyreRemaining);
            ServerPlayer crew = pitCrewPlayer();
            if (crew != null) giveOrDropTyres(crew, oldTyres);
            else if (level() instanceof ServerLevel server) spawnAtLocation(server, oldTyres);
        }
        if (!level().isClientSide() && (isInPitStop() || !hasTyres())) {
            stopRejectedClientMotion();
            tickPitStop(); tickLapTimer(); tickLiveLapDelta(); tickCompletedLapLinger();
            tickDrivingTelemetry(); tickEngineDamageEffects(); tickWarnings();
            return;
        }

        if (!level().isClientSide()) {
            tickTerrainSounds();
            syncBoPFromBoundDriver();
            entityData.set(AUTO_SHIFT_ALLOWED, OWRRaceControlState.get((ServerLevel) level()).isAutoShiftingAllowed());
            if (getControllingPassenger() instanceof ServerPlayer technicalDriver
                    && com.openwheelracing.network.TechnicalRulesNetwork.hasSession(technicalDriver.getUUID())
                    || acceptedClientMotion.active()) {
                acceptedClientMotion.drain();
                syncTreadVisuals();
                tickLapTimer(); tickLiveLapDelta(); tickCompletedLapLinger(); tickPitStop();
                tickEngineDamageEffects(); tickWarnings();
                return;
            }
            boolean ridden = getControllingPassenger() != null;
            if (wasRiddenLastTick && !ridden && getDeltaMovement().horizontalDistance() > MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK) {
                logMovementWarning("dismount with excessive velocity", position(), getDeltaMovement(), getDeltaMovement(), 0.0, 0.0, 0.0, getCurrentSurface());
            }
            wasRiddenLastTick = ridden;
            if (!blockRollback.pending()) {
                tickLapTimer();
                tickLiveLapDelta();
                tickCompletedLapLinger();
                tickPitStop();
            }
            BasicAiFleetManager.prepareCarTick(this);
            if (isBasicAiOwned() && autonomousControlEnabled) {
                tickAiDrivetrain();
            }
            Vec3 preDelta = getDeltaMovement();
            boolean simulate = blockRollback.beforeMovement();
            if (simulate && preDelta.horizontalDistanceSqr() > 1.0E-4) {
                clearHollowCollisionBlocks(false);
            }
            if (simulate) tickMovement(true);
            blockRollback.afterMovement(simulate);
            tickDrivingTelemetry();
            sendPendingDriveInputAck();
            if (simulate) clearHollowCollisionBlocks(true);
            if (simulate) tickImpactDamage();
            blockRollback.afterImpact();
            syncTreadVisuals();
            tickEngineDamageEffects();
            tickWarnings();
            recordServerPoseAndBroadcast(System.nanoTime(), driverHalfRttMs(), false);
        }
    }

    public boolean isRecoveryOwner(Player player) {
        return entityData.get(RECOVERING) && player.getUUID().equals(recoveryOwner);
    }

    public void beginRecovery(Player player) {
        if (isRemoved() || entityData.get(RECOVERING) || autonomousControlEnabled || isInPitStop()
            || CarDraggerItem.heldCar(player) != null || player.level() != level() || isPassenger() || player.isPassenger() || player.isSpectator()
            || distanceToSqr(player) > 36.0 || !player.hasLineOfSight(this)
            || getDeltaMovement().length() > 0.15) {
            player.displayClientMessage(Component.translatable("message.openwheelracing.car_dragger.unavailable"), true);
            return;
        }
        if (!usesAcceptedClientMotion()) blockRollback.cancelForRecovery();
        if (isRemoved()) return;
        recoveryOwner = player.getUUID();
        recoveryLowering = false;
        recoveryYaw = getYRot();
        entityData.set(RECOVERING, true);
        invalidateLap("marshal recovery");
        resetRecoveryMotion();
        syncServerOperation(false);
        player.displayClientMessage(Component.translatable("message.openwheelracing.car_dragger.attached"), true);
    }

    public void controlRecovery(Player player) {
        if (!isRecoveryOwner(player) || recoveryLowering) return;
        if (player.isShiftKeyDown()) {
            recoveryYaw += 45.0f;
        } else {
            recoveryLowering = true;
            player.displayClientMessage(Component.translatable("message.openwheelracing.car_dragger.lowering"), true);
        }
    }

    private void resetRecoveryMotion() {
        setDeltaMovement(Vec3.ZERO);
        fallDistance = 0;
        yawRate = 0;
        previousHorizontalSpeed = 0;
        inputThrottle = 0;
        inputBrake = 0;
        inputSteering = 0;
        wheelAngularSpeedFl = wheelAngularSpeedFr = wheelAngularSpeedRl = wheelAngularSpeedRr = 0;
        wheelAngularSpeedsInitialized = false;
        entityData.set(SPEED, 0.0f);
        resetTyreRelaxation();
    }

    private AABB recoveryEnvelope(Vec3 location) {
        AABB body = terrainDetectionFootprint(location);
        for (Entity rider : getPassengers()) {
            Vec3 seat = location.add(seatOffset().yRot((float) -Math.toRadians(getYRot())));
            AABB riderBounds = rider.getBoundingBox().move(seat.subtract(rider.position()));
            // The seated pose puts the driver's feet below the chassis origin. These feet
            // must not turn the road beneath the car into an existing collision to escape.
            if (riderBounds.maxY > body.minY) {
                body = body.minmax(new AABB(riderBounds.minX, Math.max(body.minY, riderBounds.minY), riderBounds.minZ,
                    riderBounds.maxX, riderBounds.maxY, riderBounds.maxZ));
            }
        }
        return body;
    }

    private boolean canMoveRecoveryEnvelope(AABB before, AABB after) {
        return canMoveRecoveryEnvelope(before, after, false);
    }

    private boolean canMoveRecoveryEnvelope(AABB before, AABB after, boolean upwardExtraction) {
        AABB swept = before.minmax(after);
        if (!level().hasChunksAt(BlockPos.containing(swept.minX, swept.minY, swept.minZ),
                BlockPos.containing(swept.maxX, swept.maxY, swept.maxZ))
            || !level().getWorldBorder().isWithinBounds(after) || after.minY < level().getMinY()) return false;
        CarRecoveryCollision.Bounds previousBounds = recoveryCollisionBounds(before);
        CarRecoveryCollision.Bounds nextBounds = recoveryCollisionBounds(after);
        Iterable<VoxelShape> collisions = upwardExtraction
            ? level().getEntityCollisions(this, swept) : level().getCollisions(this, swept);
        for (VoxelShape shape : collisions) {
            for (AABB obstacle : shape.toAabbs()) {
                if (!CarRecoveryCollision.allows(previousBounds, nextBounds, recoveryCollisionBounds(obstacle))) return false;
            }
        }
        return true;
    }

    private static CarRecoveryCollision.Bounds recoveryCollisionBounds(AABB box) {
        return new CarRecoveryCollision.Bounds(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
    }

    private boolean tryRecoveryStep(Vec3 step) {
        // Pure upward extraction deliberately ignores blocks, including ceilings. Horizontal
        // movement and automatic lowering retain normal collision checks.
        boolean upwardExtraction = !recoveryLowering && step.y > 0 && step.horizontalDistanceSqr() < 1.0E-16;
        if (!canMoveRecoveryEnvelope(recoveryEnvelope(position()), recoveryEnvelope(position().add(step)), upwardExtraction)) return false;
        setPos(getX() + step.x, getY() + step.y, getZ() + step.z);
        return true;
    }

    private void tickRecovery() {
        Player marshal = recoveryOwner == null ? null : level().getPlayerByUUID(recoveryOwner);
        if (marshal == null || !marshal.isAlive() || marshal.isSpectator() || marshal.isPassenger()
            || position().subtract(marshal.position()).horizontalDistanceSqr() > 144.0
            || !(marshal.getMainHandItem().is(OWRItems.CAR_DRAGGER.get())
                || marshal.getOffhandItem().is(OWRItems.CAR_DRAGGER.get()))) {
            recoveryLowering = true;
        }
        resetRecoveryMotion();
        Vec3 movement;
        if (recoveryLowering) {
            movement = new Vec3(0, -CarRecoveryMotion.LOWER_STEP, 0);
        } else {
            Vec3 look = marshal.getLookAngle();
            Vec3 target = marshal.getEyePosition().add(look.scale(4.5));
            // Looking upward continuously raises the car; looking level holds its height.
            // Height is not limited by the aim distance or by the marshal's elevation.
            double targetY = Math.max(getY(), target.y);
            if (look.y > 0.25) targetY = Math.max(getY(), marshal.getEyeY()) + look.y;
            target = look.y > 0.95 ? new Vec3(getX(), targetY, getZ()) : new Vec3(target.x, targetY, target.z);
            Vec3 error = target.subtract(position());
            movement = error.scale(CarRecoveryMotion.stepScale(error.length()));
            // Rotation is gradual; the collision envelope includes the seated driver's headroom.
            float oldYaw = getYRot();
            AABB beforeRotation = recoveryEnvelope(position());
            setYRot(oldYaw + (float) clamp(net.minecraft.util.Mth.wrapDegrees(recoveryYaw - oldYaw), -5, 5));
            if (!canMoveRecoveryEnvelope(beforeRotation, recoveryEnvelope(position()))) setYRot(oldYaw);
        }
        boolean blocked = false;
        Vec3 step = movement.scale(0.25);
        for (int i = 0; i < 4; i++) {
            if (tryRecoveryStep(step)) continue;
            // Resolve horizontal escape before lifting: a combined diagonal step can otherwise
            // hit the next wall block above while the body is still partially embedded.
            boolean moved = false;
            if (Math.abs(step.x) > 1.0E-10) moved |= tryRecoveryStep(new Vec3(step.x, 0, 0));
            if (Math.abs(step.z) > 1.0E-10) moved |= tryRecoveryStep(new Vec3(0, 0, step.z));
            if (Math.abs(step.y) > 1.0E-10) moved |= tryRecoveryStep(new Vec3(0, step.y, 0));
            if (!moved) {
                blocked = true;
                break;
            }
        }
        if (recoveryLowering && blocked) {
            recoveryOwner = null;
            recoveryLowering = false;
            entityData.set(RECOVERING, false);
            setOnGround(true);
        }
        // Framed owners receive a fresh epoch with each carried pose, including the final grounded pose.
        if (usesAcceptedClientMotion()) syncServerOperation(!isRecoveryActive());
        else if (getControllingPassenger() instanceof ServerPlayer driver) OWRNetwork.sendDriveInputAck(driver, this);
        if (!recoveryLowering && marshal != null && level() instanceof ServerLevel server && tickCount % 4 == 0) {
            Vec3 start = marshal.getEyePosition();
            Vec3 end = position().add(0, 0.8, 0);
            for (int i = 1; i <= 8; i++) {
                Vec3 point = start.lerp(end, i / 8.0);
                server.sendParticles(ParticleTypes.END_ROD,
                    point.x, point.y, point.z, 1, 0, 0, 0, 0);
            }
        }
    }

    private void syncBoPFromBoundDriver() {
        if (!(level() instanceof ServerLevel serverLevel)) return;
        UUID driverId = getControllingPassenger() != null ? getControllingPassenger().getUUID()
            : getBasicAiIdentity().map(BasicAiDriverIdentity::driverId).orElse(null);
        if (driverId == null) return;
        BoPProfileState.ProfileValues profile = BoPProfileState.get(serverLevel).get(driverId);
        entityData.set(BOP_WEIGHT_MULTIPLIER, (float) profile.weightMultiplier());
        entityData.set(BOP_POWER_MULTIPLIER, (float) profile.powerMultiplier());
    }

    public void applyBoP(int weightPercent, int powerPercent) {
        BoPProfileState.ProfileValues profile = new BoPProfileState.ProfileValues(weightPercent, powerPercent);
        entityData.set(BOP_WEIGHT_MULTIPLIER, (float) profile.weightMultiplier());
        entityData.set(BOP_POWER_MULTIPLIER, (float) profile.powerMultiplier());
    }

    private void sendPendingDriveInputAck() {
        int ackSequence = getLastAcceptedInputSequence();
        if (blockRollback.active() || blockRollback.pending() || !driveInputAckRequested || !hasAcceptedInputSequence || ackSequence == lastAckedInputSequence || level().getGameTime() - lastDriveInputAckAt < DRIVE_INPUT_ACK_MIN_GAP_TICKS) {
            return;
        }
        if (getControllingPassenger() instanceof ServerPlayer player) {
            OWRNetwork.sendDriveInputAck(player, this);
            lastAckedInputSequence = ackSequence;
            lastDriveInputAckAt = level().getGameTime();
            driveInputAckRequested = false;
        }
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public boolean isAttackable() {
        return true;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (isRemoved()) return InteractionResult.PASS;
        ItemStack heldStack = player.getItemInHand(hand);
        if (heldStack.is(OWRItems.CAR_DRAGGER.get())) {
            if (!level().isClientSide()) CarDraggerItem.control(player, this);
            return InteractionResult.SUCCESS;
        }
        if (entityData.get(RECOVERING)) return InteractionResult.CONSUME;
        if (isTyreChangeInProgress()) {
            if (!level().isClientSide()) handleTyreServiceInteraction(player, heldStack);
            return InteractionResult.SUCCESS;
        }
        if (isInPitStop()) return InteractionResult.CONSUME;
        if (heldStack.is(OWRItems.JACK.get())) {
            if (!level().isClientSide()) tryStartTyreService(player, heldStack);
            return InteractionResult.CONSUME;
        }
        if (heldStack.is(OWRItems.TIRES.get())) {
            if (!level().isClientSide()) messagePitCrew(player, Component.translatable("message.openwheelracing.pit.jack_before_tyres"));
            return InteractionResult.CONSUME;
        }

        if (level().isClientSide()) {
            return InteractionResult.PASS;
        }

        if (autonomousControlEnabled) {
            player.displayClientMessage(Component.translatable("message.openwheelracing.ai.stop_fleet_before_car_interaction"), true);
            return InteractionResult.CONSUME;
        }

        // Sneak + empty hand on empty car → pick up as item
        if (getPassengers().isEmpty() && player.isShiftKeyDown() && heldStack.isEmpty()) {
            ItemStack item = createPickupItem();
            if (!player.addItem(item)) {
                player.drop(item, false);
            }
            discard();
            return InteractionResult.CONSUME;
        }

        // Seated driver sneak-right-clicks to request pit stop
        if (hasPassenger(player) && player.isShiftKeyDown()) {
            tryStartPitStop(player);
            return InteractionResult.CONSUME;
        }

        if (getPassengers().isEmpty() && player.startRiding(this)) {
            prepareForDriver(player);
            return InteractionResult.CONSUME;
        }

        return InteractionResult.PASS;
    }

    private UUID carRegistryId;
    private CarHardware hardware = CarHardware.LEGACY;
    private final SurveyRouteLocalizer.State ersLocalizerState = new SurveyRouteLocalizer.State();
    private double currentErsSurveyDistanceM = Double.NaN;
    private ErsDeploymentProfile activeErsProfile = ErsDeploymentProfile.NONE;
    private int lastErsZoneIdx = -1;
    private double ersDeployElapsedSec = 0.0;

    public void setHardware(CarHardware hardware) {
        this.hardware = hardware;
        entityData.set(HARDWARE_TUNING, hardware.physicsBits());
        entityData.set(WING_HARDWARE_TUNING, hardware.wingPhysicsBits());
    }

    public boolean hasActiveElectronics() {
        return CarHardware.electronicsActive(entityData.get(HARDWARE_TUNING));
    }

    private double hardwareFactor(Slot slot) {
        return CarHardware.physicsFactor(entityData.get(HARDWARE_TUNING), slot);
    }

    public void setCarRegistryId(UUID registryId) {
        CarHardware.Part chassis = hardware.parts().get(Slot.CHASSIS);
        carRegistryId = chassis == null ? registryId : chassis.id();
    }

    public @Nullable UUID getCarRegistryId() {
        return carRegistryId;
    }

    protected ItemStack createPickupItem() {
        ItemStack item = PrototypeCarItem.create(setup, getComponentDamage(), getTyreWearPercent(), getLivery(), getErsMode(), Math.round(getErsEnergyPercent()));
        item.set(com.openwheelracing.registry.OWRDataComponents.TYRE_TYPE.get(), getTyreType().id());
        item.set(com.openwheelracing.registry.OWRDataComponents.TYRES_FITTED.get(), hasTyres());
        if (carRegistryId != null) {
            PrototypeCarItem.assignRegistryId(item, carRegistryId);
        }
        if (!hardware.parts().isEmpty()) {
            CarHardware.applyChassis(item, hardware);
        }
        PrototypeCarItem.setLiveryColors(item, getLiveryColors());
        PrototypeCarItem.setLiveryTexture(item, getLiveryTexture());
        return item;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        if (passenger instanceof ServerPlayer player
                && com.openwheelracing.network.TechnicalRulesNetwork.hasSession(player.getUUID())
                && !com.openwheelracing.network.TechnicalRulesNetwork.verified(player.getUUID())) return false;
        return !isDrivingSuspended() && !autonomousControlEnabled && getPassengers().isEmpty() && passenger instanceof Player;
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if (!level().isClientSide() && passenger instanceof ServerPlayer player) {
            if (level() instanceof ServerLevel server) {
                PlayerErsDeployment.invalidate(server, carRegistryId != null ? carRegistryId : player.getUUID());
                updateErsDeploymentContext(server);
            }
            if (com.openwheelracing.network.TechnicalRulesNetwork.hasSession(player.getUUID())) {
                // Establish the seat on the owning client before its initial epoch/configuration snapshot.
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetPassengersPacket(this));
                acceptedClientMotion.driverChanged();
            }
        }
    }

    @Override
    protected void removePassenger(Entity passenger) {
        if (!level().isClientSide() && passenger == getControllingPassenger()) {
            invalidateLap("driver left car");
            flushDrivingTelemetry();
            setDriverPedalProfiles(setup.brakeProfile(), setup.throttleProfile());
        }
        super.removePassenger(passenger);
        if (!level().isClientSide() && acceptedClientMotion.engaged()) acceptedClientMotion.reset();
    }

    @Override
    @Nullable
    public LivingEntity getControllingPassenger() {
        Entity passenger = getFirstPassenger();
        return passenger instanceof LivingEntity livingEntity ? livingEntity : null;
    }

    protected Vec3 seatOffset() {
        return SEAT_OFFSET;
    }

    @Override
    public void positionRider(Entity passenger, MoveFunction callback) {
        if (hasPassenger(passenger)) {
            Vec3 seat = seatOffset().yRot((float) -Math.toRadians(getYRot()));
            double riderX = getX() + seat.x;
            double riderY = getY() + seat.y + getJackLift(0.0f);
            double riderZ = getZ() + seat.z;
            callback.accept(passenger, riderX, riderY, riderZ);
        }
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        for (Vec3 offset : DISMOUNT_OFFSETS) {
            Vec3 location = position().add(offset.yRot((float) -Math.toRadians(getYRot())));
            if (level().noCollision(passenger, passenger.getBoundingBox().move(location.subtract(passenger.position())))) {
                return location;
            }
        }
        return super.getDismountLocationForPassenger(passenger);
    }

    @Override
    public boolean hurtServer(ServerLevel level, net.minecraft.world.damagesource.DamageSource damageSource, float amount) {
        if (isRemoved()) return false;
        addDamage(amount * 4.0f);
        destroyIfChassisFailed();
        return true;
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        setHardware(input.read("CarHardware", CarHardware.CODEC).orElse(CarHardware.LEGACY));
        setCarRegistryId(input.read("CarRegistryId", net.minecraft.core.UUIDUtil.CODEC).orElse(null));
        // Ownership is deliberately transient. A reloaded suspended car safely lowers itself.
        recoveryLowering = input.getBooleanOr("MarshalRecovery", false);
        entityData.set(RECOVERING, recoveryLowering);
        recoveryOwner = null;
        setSetup(new PrototypeCarSetup(
            input.getIntOr("Power", PrototypeCarSetup.DEFAULT.power()),
            input.getIntOr("Grip", PrototypeCarSetup.DEFAULT.grip()),
            input.getIntOr("Aero", PrototypeCarSetup.DEFAULT.aero()),
            input.getIntOr("Gearing", PrototypeCarSetup.DEFAULT.gearing()),
            input.getIntOr("FrontWing", PrototypeCarSetup.DEFAULT.frontWing()),
            input.getIntOr("RearWing", PrototypeCarSetup.DEFAULT.rearWing()),
            input.getIntOr("AntiRoll", PrototypeCarSetup.DEFAULT.antiRoll()),
            input.getIntOr("BrakeBias", PrototypeCarSetup.DEFAULT.brakeBias()),
            input.getLongOr("EraBrakeProfile", 0L), input.getLongOr("EraThrottleProfile", 0L)
        ));
        entityData.set(TYRE_TYPE, normalizeTyreType(com.openwheelracing.content.car.TyreType.fromId(input.getIntOr("TyreType", 0))).id());
        entityData.set(GEAR, clampGear(input.getIntOr("Gear", NEUTRAL_GEAR)));
        entityData.set(RPM, input.getIntOr("Rpm", 900));
        clutchReleaseTicks = input.getIntOr("ClutchReleaseTicks", 0);
        clutchReleaseRpm = input.getIntOr("ClutchReleaseRpm", 0);
        float savedDamage = (float) input.getDoubleOr("Damage", 0.0);
        boolean hasComponentDamage = input.read("DamageFrontEnd", com.mojang.serialization.Codec.DOUBLE).isPresent()
            || input.read("DamageRearEnd", com.mojang.serialization.Codec.DOUBLE).isPresent()
            || input.read("DamageChassis", com.mojang.serialization.Codec.DOUBLE).isPresent()
            || input.read("DamageEngine", com.mojang.serialization.Codec.DOUBLE).isPresent()
            || input.read("DamageWheelFl", com.mojang.serialization.Codec.DOUBLE).isPresent()
            || input.read("DamageWheelFr", com.mojang.serialization.Codec.DOUBLE).isPresent()
            || input.read("DamageWheelRl", com.mojang.serialization.Codec.DOUBLE).isPresent()
            || input.read("DamageWheelRr", com.mojang.serialization.Codec.DOUBLE).isPresent();
        setComponentDamage(hasComponentDamage ? new CarComponentDamage(
            Math.round((float) input.getDoubleOr("DamageFrontEnd", 0.0)),
            Math.round((float) input.getDoubleOr("DamageRearEnd", 0.0)),
            Math.round((float) input.getDoubleOr("DamageChassis", 0.0)),
            Math.round((float) input.getDoubleOr("DamageEngine", 0.0)),
            Math.round((float) input.getDoubleOr("DamageWheelFl", 0.0)),
            Math.round((float) input.getDoubleOr("DamageWheelFr", 0.0)),
            Math.round((float) input.getDoubleOr("DamageWheelRl", 0.0)),
            Math.round((float) input.getDoubleOr("DamageWheelRr", 0.0))
        ) : CarComponentDamage.fromLegacyDamage(Math.round(savedDamage)));
        float savedTyreWear = (float) input.getDoubleOr("TyreWear", 0.0);
        setTyreWearPercents(
            (float) input.getDoubleOr("TyreWearFl", savedTyreWear),
            (float) input.getDoubleOr("TyreWearFr", savedTyreWear),
            (float) input.getDoubleOr("TyreWearRl", savedTyreWear),
            (float) input.getDoubleOr("TyreWearRr", savedTyreWear)
        );
        double savedTyreTemperature = input.getDoubleOr("TyreTemperature", TYRE_INITIAL_TEMPERATURE_C);
        tyreTemperatureFlC = input.getDoubleOr("TyreTemperatureFl", savedTyreTemperature);
        tyreTemperatureFrC = input.getDoubleOr("TyreTemperatureFr", savedTyreTemperature);
        tyreTemperatureRlC = input.getDoubleOr("TyreTemperatureRl", savedTyreTemperature);
        tyreTemperatureRrC = input.getDoubleOr("TyreTemperatureRr", savedTyreTemperature);
        tyreCarcassTemperatureFlC = input.getDoubleOr("TyreCarcassTemperatureFl", tyreTemperatureFlC);
        tyreCarcassTemperatureFrC = input.getDoubleOr("TyreCarcassTemperatureFr", tyreTemperatureFrC);
        tyreCarcassTemperatureRlC = input.getDoubleOr("TyreCarcassTemperatureRl", tyreTemperatureRlC);
        tyreCarcassTemperatureRrC = input.getDoubleOr("TyreCarcassTemperatureRr", tyreTemperatureRrC);
        tyreSlipExposureFl = input.getDoubleOr("TyreSlipExposureFl", 0.0);
        tyreSlipExposureFr = input.getDoubleOr("TyreSlipExposureFr", 0.0);
        tyreSlipExposureRl = input.getDoubleOr("TyreSlipExposureRl", 0.0);
        tyreSlipExposureRr = input.getDoubleOr("TyreSlipExposureRr", 0.0);
        resetSyncedTyreTemperatureCache();
        tyreGraining = input.getDoubleOr("TyreGraining", 0.0);
        tyrePatching = input.getDoubleOr("TyrePatching", 0.0);
        for (int wheel = 0; wheel < 4; wheel++) {
            eraTyreGrain[wheel] = clamp(input.getDoubleOr("EraTyreGrain" + wheel, 0.0), 0.0, 1.0);
            eraTyreBlister[wheel] = clamp(input.getDoubleOr("EraTyreBlister" + wheel, 0.0), 0.0, 1.0);
            eraTyreContamination[wheel] = clamp(input.getDoubleOr("EraTyreContamination" + wheel, 0.0), 0.0, 1.0);
        }
        int savedServicePhase = Math.max(TYRE_PHASE_NONE, Math.min(TYRE_PHASE_LOWERING, input.getIntOr("TyreServicePhase", TYRE_PHASE_NONE)));
        entityData.set(TYRE_SERVICE_PHASE, savedServicePhase);
        boolean oldFormat = input.read("TyresFitted", com.mojang.serialization.Codec.BOOL).isEmpty();
        setTyresFitted(input.getBooleanOr("TyresFitted", savedServicePhase != TYRE_PHASE_READY_INSTALL
            && savedServicePhase != TYRE_PHASE_INSTALLING));
        legacyRemovedTyreReturnPending = input.getBooleanOr("LegacyRemovedTyreReturnPending", false)
            || oldFormat && savedServicePhase >= TYRE_PHASE_READY_INSTALL;
        entityData.set(PIT_SERVICE_KIND, savedServicePhase == TYRE_PHASE_NONE ? PIT_SERVICE_GENERAL : PIT_SERVICE_TYRES);
        entityData.set(TYRE_SERVICE_DURATION, input.getIntOr("TyreServiceDuration", 0));
        entityData.set(PIT_STOP_TICKS, input.getIntOr("TyreServiceTicks", 0));
        pendingTyreCompound = input.getIntOr("PendingTyreCompound", 0);
        pendingTyreType = input.getIntOr("PendingTyreType", 0);
        pendingTyreRemaining = input.getIntOr("PendingTyreRemaining", 0);
        newTyresReserved = input.getBooleanOr("NewTyresReserved", false);
        removedTyreCompound = input.getIntOr("RemovedTyreCompound", 0);
        removedTyreType = input.getIntOr("RemovedTyreType", 0);
        removedTyreRemaining = input.getIntOr("RemovedTyreRemaining", 0);
        String savedCrew = input.getStringOr("PitCrewPlayer", "");
        try { pitCrewPlayerId = savedCrew.isEmpty() ? null : UUID.fromString(savedCrew); } catch (IllegalArgumentException ignored) { pitCrewPlayerId = null; }
        syncTyreTemperature();
        setLivery(input.getIntOr("Livery", 0));
        setLiveryColors(new CarLiveryColors(
            input.getIntOr("LiveryBody", getLiveryColors().body()),
            input.getIntOr("LiveryAccent1", getLiveryColors().accent1()),
            input.getIntOr("LiveryAccent2", getLiveryColors().accent2())
        ));
        setLiveryTexture(new CarLiveryTexture(input.getStringOr("LiveryTexture", "")));
        entityData.set(CURRENT_LAP_TICKS, input.getIntOr("CurrentLapMillis", input.getIntOr("CurrentLapTicks", 0) * 50));
        entityData.set(BEST_LAP_TICKS, input.getIntOr("BestLapMillis", input.getIntOr("BestLapTicks", 0) * 50));
        entityData.set(CHECKPOINT_ARMED, input.getBooleanOr("CheckpointArmed", false));
        setAbsEnabled(input.getBooleanOr("AbsEnabled", false));
        setTractionControlEnabled(input.getBooleanOr("TractionControlEnabled", false));
        setErsMode(input.getIntOr("ErsMode", ERS_MODE_BALANCED));
        setErsTuning(
            input.getIntOr("ErsBalancedClipStart", ERS_BALANCED_CLIP_START_DEFAULT_KMH),
            input.getIntOr("ErsBalancedClipEnd", ERS_BALANCED_CLIP_END_DEFAULT_KMH),
            input.getIntOr("ErsHarvestNegativeStart", ERS_HARVEST_NEGATIVE_START_DEFAULT_KMH),
            input.getIntOr("ErsHarvestNegativeFull", ERS_HARVEST_NEGATIVE_FULL_DEFAULT_KMH),
            input.getIntOr("ErsBalancedStartPower", ERS_BALANCED_START_POWER_DEFAULT_KW),
            input.getIntOr("ErsBalancedEndPower", ERS_BALANCED_END_POWER_DEFAULT_KW),
            input.getIntOr("ErsHarvestStartPower", ERS_HARVEST_START_POWER_DEFAULT_KW),
            input.getIntOr("ErsHarvestEndPower", ERS_HARVEST_END_POWER_DEFAULT_KW),
            input.getDoubleOr("ErsCapacity", ERS_CAPACITY_DEFAULT_J),
            input.getIntOr("ErsAttackPower", ERS_ATTACK_POWER_DEFAULT_KW),
            input.getIntOr("ErsLicoSpeedThreshold", ERS_LICO_SPEED_THRESHOLD_DEFAULT_KMH),
            input.getDoubleOr("ErsLicoSteeringThreshold", ERS_LICO_STEERING_THRESHOLD_DEFAULT_DEGREES),
            input.getDoubleOr("ErsLicoLateralGThreshold", ERS_LICO_LATERAL_G_THRESHOLD_DEFAULT),
            input.getIntOr("ErsLicoHarvestPower", ERS_LICO_HARVEST_POWER_DEFAULT_KW),
            input.getIntOr("ErsLicoBalancedPower", ERS_LICO_BALANCED_POWER_DEFAULT_KW),
            input.getIntOr("ErsLicoAttackPower", ERS_LICO_ATTACK_POWER_DEFAULT_KW)
        );
        setErsEnergyJoules(input.getDoubleOr("ErsEnergy", getErsCapacityJoules()));
        steeringAngle = input.getDoubleOr("SteeringAngle", 0.0);
        yawRate = input.getDoubleOr("YawRate", 0.0);
        wheelAngularSpeedFl = input.getDoubleOr("WheelAngularSpeedFl", 0.0);
        wheelAngularSpeedFr = input.getDoubleOr("WheelAngularSpeedFr", 0.0);
        wheelAngularSpeedRl = input.getDoubleOr("WheelAngularSpeedRl", 0.0);
        wheelAngularSpeedRr = input.getDoubleOr("WheelAngularSpeedRr", 0.0);
        wheelAngularSpeedsInitialized = input.getBooleanOr("WheelAngularSpeedsInitialized", false);
        lapMovementMeters = input.getDoubleOr("LapMovementMeters", 0.0);
        lapStartedAt = input.getDoubleOr("LapStartedAtPrecise", input.getLongOr("LapStartedAt", -1L));
        estimatedLapStart = input.getBooleanOr("EstimatedLapStart", false);
        lapStartEligible = input.getBooleanOr("LapStartEligible", false);
        lapTimerArmed = input.getBooleanOr("LapTimerArmed", false);
        if (!lapTimerArmed) entityData.set(CURRENT_LAP_TICKS, 0);
        basicAiIdentity = readBasicAiIdentity(input);
        autonomousControlEnabled = false;
        clearAutonomousDriveInput();
    }

    private BasicAiDriverIdentity readBasicAiIdentity(ValueInput input) {
        if (!input.getBooleanOr("BasicAiOwned", false)) {
            return null;
        }
        try {
            return new BasicAiDriverIdentity(
                UUID.fromString(input.getStringOr("BasicAiDriverId", "")),
                UUID.fromString(input.getStringOr("BasicAiFleetId", "")),
                UUID.fromString(input.getStringOr("BasicAiTrackId", "")),
                input.getIntOr("BasicAiGridIndex", 1),
                input.getStringOr("BasicAiDisplayName", "AI-01"),
                input.getLongOr("BasicAiSeed", 0L)
            );
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        if (!hardware.parts().isEmpty()) output.store("CarHardware", CarHardware.CODEC, hardware);
        if (carRegistryId != null) {
            output.store("CarRegistryId", net.minecraft.core.UUIDUtil.CODEC, carRegistryId);
        }
        flushDrivingTelemetry();
        output.putBoolean("MarshalRecovery", entityData.get(RECOVERING));
        output.putInt("Power", setup.power());
        output.putInt("Grip", setup.grip());
        output.putInt("Aero", setup.aero());
        output.putInt("Gearing", setup.gearing());
        output.putInt("FrontWing", setup.frontWing());
        output.putInt("RearWing", setup.rearWing());
        output.putInt("AntiRoll", setup.antiRoll());
        output.putInt("BrakeBias", setup.brakeBias());
        output.putLong("EraBrakeProfile", setup.brakeProfile());
        output.putLong("EraThrottleProfile", setup.throttleProfile());
        output.putInt("TyreType", getTyreType().id());
        output.putInt("Gear", getGear());
        output.putInt("Rpm", getRpm());
        output.putInt("ClutchReleaseTicks", clutchReleaseTicks);
        output.putInt("ClutchReleaseRpm", clutchReleaseRpm);
        output.putDouble("Damage", getDamagePercent());
        output.putDouble("DamageFrontEnd", getFrontEndDamagePercent());
        output.putDouble("DamageRearEnd", getRearEndDamagePercent());
        output.putDouble("DamageChassis", getChassisDamagePercent());
        output.putDouble("DamageEngine", getEngineDamagePercent());
        output.putDouble("DamageWheelFl", getFrontLeftWheelDamagePercent());
        output.putDouble("DamageWheelFr", getFrontRightWheelDamagePercent());
        output.putDouble("DamageWheelRl", getRearLeftWheelDamagePercent());
        output.putDouble("DamageWheelRr", getRearRightWheelDamagePercent());
        output.putDouble("TyreWear", getTyreWearPercent());
        output.putDouble("TyreWearFl", getTyreWearFlPercent());
        output.putDouble("TyreWearFr", getTyreWearFrPercent());
        output.putDouble("TyreWearRl", getTyreWearRlPercent());
        output.putDouble("TyreWearRr", getTyreWearRrPercent());
        output.putDouble("TyreTemperature", averageTyreTemperatureC());
        output.putDouble("TyreTemperatureFl", tyreTemperatureFlC);
        output.putDouble("TyreTemperatureFr", tyreTemperatureFrC);
        output.putDouble("TyreTemperatureRl", tyreTemperatureRlC);
        output.putDouble("TyreTemperatureRr", tyreTemperatureRrC);
        output.putDouble("TyreCarcassTemperatureFl", tyreCarcassTemperatureFlC);
        output.putDouble("TyreCarcassTemperatureFr", tyreCarcassTemperatureFrC);
        output.putDouble("TyreCarcassTemperatureRl", tyreCarcassTemperatureRlC);
        output.putDouble("TyreCarcassTemperatureRr", tyreCarcassTemperatureRrC);
        output.putDouble("TyreSlipExposureFl", tyreSlipExposureFl);
        output.putDouble("TyreSlipExposureFr", tyreSlipExposureFr);
        output.putDouble("TyreSlipExposureRl", tyreSlipExposureRl);
        output.putDouble("TyreSlipExposureRr", tyreSlipExposureRr);
        output.putDouble("TyreGraining", tyreGraining);
        output.putDouble("TyrePatching", tyrePatching);
        for (int wheel = 0; wheel < 4; wheel++) {
            output.putDouble("EraTyreGrain" + wheel, eraTyreGrain[wheel]);
            output.putDouble("EraTyreBlister" + wheel, eraTyreBlister[wheel]);
            output.putDouble("EraTyreContamination" + wheel, eraTyreContamination[wheel]);
        }
        output.putInt("TyreServicePhase", getTyreServicePhase());
        output.putBoolean("TyresFitted", hasTyres());
        output.putBoolean("LegacyRemovedTyreReturnPending", legacyRemovedTyreReturnPending);
        output.putInt("TyreServiceDuration", getPitServiceDuration());
        output.putInt("TyreServiceTicks", getPitStopTicks());
        output.putInt("PendingTyreCompound", pendingTyreCompound);
        output.putInt("PendingTyreType", pendingTyreType);
        output.putInt("PendingTyreRemaining", pendingTyreRemaining);
        output.putBoolean("NewTyresReserved", newTyresReserved);
        output.putInt("RemovedTyreCompound", removedTyreCompound);
        output.putInt("RemovedTyreType", removedTyreType);
        output.putInt("RemovedTyreRemaining", removedTyreRemaining);
        if (pitCrewPlayerId != null) output.putString("PitCrewPlayer", pitCrewPlayerId.toString());
        output.putInt("Livery", getLivery());
        CarLiveryColors liveryColors = getLiveryColors();
        output.putInt("LiveryBody", liveryColors.body());
        output.putInt("LiveryAccent1", liveryColors.accent1());
        output.putInt("LiveryAccent2", liveryColors.accent2());
        output.putString("LiveryTexture", getLiveryTexture().id());
        output.putInt("CurrentLapMillis", getCurrentLapTicks());
        output.putInt("BestLapMillis", getBestLapTicks());
        output.putBoolean("CheckpointArmed", hasCheckpoint());
        output.putBoolean("AbsEnabled", isAbsEnabled());
        output.putBoolean("TractionControlEnabled", isTractionControlEnabled());
        output.putInt("ErsMode", getErsMode());
        output.putDouble("ErsEnergy", entityData.get(ERS_ENERGY));
        output.putInt("ErsBalancedClipStart", getErsBalancedClipStartKmh());
        output.putInt("ErsBalancedClipEnd", getErsBalancedClipEndKmh());
        output.putInt("ErsHarvestNegativeStart", getErsHarvestNegativeStartKmh());
        output.putInt("ErsHarvestNegativeFull", getErsHarvestNegativeFullKmh());
        output.putInt("ErsBalancedStartPower", getErsBalancedStartPowerKw());
        output.putInt("ErsBalancedEndPower", getErsBalancedEndPowerKw());
        output.putInt("ErsHarvestStartPower", getErsHarvestStartPowerKw());
        output.putInt("ErsHarvestEndPower", getErsHarvestEndPowerKw());
        output.putInt("ErsAttackPower", getErsAttackPowerKw());
        output.putInt("ErsLicoSpeedThreshold", getErsLicoSpeedThresholdKmh());
        output.putDouble("ErsLicoSteeringThreshold", getErsLicoSteeringThresholdDegrees());
        output.putDouble("ErsLicoLateralGThreshold", getErsLicoLateralGThreshold());
        output.putInt("ErsLicoHarvestPower", getErsLicoHarvestPowerKw());
        output.putInt("ErsLicoBalancedPower", getErsLicoBalancedPowerKw());
        output.putInt("ErsLicoAttackPower", getErsLicoAttackPowerKw());
        output.putDouble("ErsCapacity", getErsCapacityJoules());
        output.putDouble("SteeringAngle", steeringAngle);
        output.putDouble("YawRate", yawRate);
        output.putDouble("WheelAngularSpeedFl", wheelAngularSpeedFl);
        output.putDouble("WheelAngularSpeedFr", wheelAngularSpeedFr);
        output.putDouble("WheelAngularSpeedRl", wheelAngularSpeedRl);
        output.putDouble("WheelAngularSpeedRr", wheelAngularSpeedRr);
        output.putBoolean("WheelAngularSpeedsInitialized", wheelAngularSpeedsInitialized);
        output.putDouble("LapMovementMeters", lapMovementMeters);
        output.putBoolean("LapStartEligible", lapStartEligible);
        output.putBoolean("LapTimerArmed", lapTimerArmed);
        output.putDouble("LapStartedAtPrecise", lapStartedAt);
        output.putBoolean("EstimatedLapStart", estimatedLapStart);
        output.putLong("LapStartedAt", lapStartedAt < 0.0 ? -1L : (long) Math.floor(lapStartedAt));
        if (basicAiIdentity != null) {
            output.putBoolean("BasicAiOwned", true);
            output.putString("BasicAiDriverId", basicAiIdentity.driverId().toString());
            output.putString("BasicAiFleetId", basicAiIdentity.fleetId().toString());
            output.putString("BasicAiTrackId", basicAiIdentity.trackId().toString());
            output.putInt("BasicAiGridIndex", basicAiIdentity.gridIndex());
            output.putString("BasicAiDisplayName", basicAiIdentity.displayName());
            output.putLong("BasicAiSeed", basicAiIdentity.seed());
        }
    }

    private boolean isOnPitStopMark() {
        BlockPos basePos = findReferenceSurface(position(), PIT_MARK_MAX_GAP, 1.0E-4);
        return basePos != null && level().getBlockState(basePos).is(OWRBlocks.PIT_STOP_MARK.get());
    }

    private void tickLiveLapDelta() {
        if (!(getControllingPassenger() instanceof ServerPlayer player) || level().getGameTime() % 2L != 0L) return;
        LapProfileCollector.Latest latest = lapProfileCollector.latest();
        if (surveySplits != null) {
            // The sector clock keeps running while the car is stationary between position samples.
            latest = new LapProfileCollector.Latest(latest.active(), latest.status(), elapsedMillisNow(), latest.routeDistance());
        }
        OWRLapProfiles.BestLapProfile best = getCurrentBestLapProfile();
        int referenceMillis = best == null || !latest.active() ? 0 : best.referenceMillis(latest.routeDistance());
        int deltaMillis = best == null || !latest.active() ? 0 : latest.elapsedMillis() - referenceMillis;
        OWRNetwork.sendLiveLapDelta(player, getId(), latest, best, referenceMillis, deltaMillis, level().getGameTime(), surveySectorPerformance());
    }

    private void tickCompletedLapLinger() {
        int ticks = entityData.get(COMPLETED_LAP_LINGER_TICKS);
        if (ticks <= 0) {
            if (entityData.get(COMPLETED_LAP_RESULT) != LAP_RESULT_NONE) {
                entityData.set(COMPLETED_LAP_RESULT, LAP_RESULT_NONE);
            }
            return;
        }
        entityData.set(COMPLETED_LAP_LINGER_TICKS, ticks - 1);
    }

    private void tickPitStop() {
        int ticks = entityData.get(PIT_STOP_TICKS);
        if (isTyreChangeInProgress()) {
            inputThrottle = 0;
            inputBrake = 0;
            setDeltaMovement(0.0, getDeltaMovement().y, 0.0);
            if (ticks > 0) {
                ticks--;
                entityData.set(PIT_STOP_TICKS, ticks);
                if (tickCount % 2 == 0) {
                    ServerPlayer crew = pitCrewPlayer();
                    int duration = Math.max(1, getPitServiceDuration());
                    int percent = 100 - ticks * 100 / duration;
                    if (crew != null) messagePitCrew(crew, Component.translatable("message.openwheelracing.pit.service_progress", getPitServiceStage(), percent));
                }
                if (ticks == 0) completeTyrePhase();
            }
            return;
        }
        if (ticks <= 0) return;
        inputThrottle = 0;
        inputBrake = 0;
        inputSteering = 0;
        ticks--;
        entityData.set(PIT_STOP_TICKS, ticks);
        if (ticks == 0) {
            setComponentDamage(CarComponentDamage.NONE);
            setTyreWearPercent(0.0f);
            resetTyreThermalState();
            syncServerOperation(true);
            messageDriver(Component.translatable("message.openwheelracing.pit.service_complete"));
        }
    }

    private void completeTyrePhase() {
        int completed = getTyreServicePhase();
        if (completed == TYRE_PHASE_REMOVING && hasTyres()) {
            setTyresFitted(false);
            ItemStack removed = TyreItem.create(removedTyreCompound,
                com.openwheelracing.content.car.TyreType.fromId(removedTyreType), 1, removedTyreRemaining);
            ServerPlayer crew = pitCrewPlayer();
            if (crew != null) giveOrDropTyres(crew, removed);
            else if (level() instanceof ServerLevel server) spawnAtLocation(server, removed);
        }
        if (completed == TYRE_PHASE_INSTALLING && newTyresReserved) {
            applyTyres(pendingTyreCompound, com.openwheelracing.content.car.TyreType.fromId(pendingTyreType));
            setTyreWearPercentAndSync(100.0f - pendingTyreRemaining);
            setTyresFitted(true);
            newTyresReserved = false;
        }
        int readyPhase = completed == TYRE_PHASE_LOWERING ? TYRE_PHASE_NONE
            : hasTyres() ? TYRE_PHASE_READY_REMOVE : TYRE_PHASE_READY_INSTALL;
        entityData.set(TYRE_SERVICE_PHASE, readyPhase);
        entityData.set(TYRE_SERVICE_DURATION, 0);
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.METAL_PRESSURE_PLATE_CLICK_OFF, SoundSource.PLAYERS, 0.55f, 1.2f);
        if (completed == TYRE_PHASE_LOWERING) {
            finishTyreService();
            return;
        }
        ServerPlayer crew = pitCrewPlayer();
        if (crew != null) {
            messagePitCrew(crew, getPitServiceStage());
        }
        messageDriver(getPitServiceStage());
        syncServerOperation(false);
    }

    private void finishTyreService() {
        Component complete = Component.translatable(hasTyres()
            ? "message.openwheelracing.pit.lowered" : "message.openwheelracing.pit.lowered_tyreless");
        messageDriver(complete);
        ServerPlayer crew = pitCrewPlayer();
        if (crew != null) messagePitCrew(crew, complete);
        entityData.set(PIT_SERVICE_KIND, PIT_SERVICE_GENERAL);
        entityData.set(TYRE_SERVICE_PHASE, TYRE_PHASE_NONE);
        entityData.set(PIT_STOP_TICKS, 0);
        pitCrewPlayerId = null;
        newTyresReserved = false;
        syncServerOperation(true);
    }

    private void giveOrDropTyres(Player player, ItemStack tyres) {
        if (!player.addItem(tyres) && level() instanceof ServerLevel serverLevel) spawnAtLocation(serverLevel, tyres);
    }

    private ServerPlayer pitCrewPlayer() {
        if (pitCrewPlayerId == null || level().getServer() == null) return null;
        ServerPlayer crew = level().getPlayerByUUID(pitCrewPlayerId) instanceof ServerPlayer player ? player : null;
        return crew != null && crew.isAlive() && !crew.isSpectator() && crew.level() == level()
            && crew.distanceToSqr(this) <= 36 ? crew : null;
    }

    private void startDrivingLapAttempt(Vec3 beforeMove, Vec3 movement) {
        if (lapStartedAt >= 0.0 || movement.horizontalDistanceSqr() <= 1.0E-8 || lapTimingDriver() == null
            || !supportsLapTiming() || !(level() instanceof ServerLevel serverLevel)
            || !com.openwheelracing.content.race.weekend.GrandPrixWeekendService.allowsLapRecording(serverLevel)) return;
        beginLapAttempt(preciseGameTime(0.0), null, false);
        TrackDefinitionsData.get(serverLevel).activeTrack(serverLevel.dimension().identifier().toString())
            .flatMap(TrackDefinition::startFinish).ifPresent(line -> {
                double dx = line.right().x() - line.left().x();
                double dz = line.right().z() - line.left().z();
                double lengthSquared = dx * dx + dz * dz;
                if (lengthSquared <= 1.0E-8) return;
                double t = clamp(((beforeMove.x - line.left().x()) * dx + (beforeMove.z - line.left().z()) * dz) / lengthSquared, 0, 1);
                double x = line.left().x() + t * dx;
                double z = line.left().z() + t * dz;
                double y = line.left().y() + t * (line.right().y() - line.left().y());
                Vec3 forward = Vec3.directionFromRotation(0, getYRot());
                boolean forwardPass = movement.x * Math.cos(line.headingRadians()) + movement.z * Math.sin(line.headingRadians()) > 0
                    && forward.x * Math.cos(line.headingRadians()) + forward.z * Math.sin(line.headingRadians()) > 0.35;
                lapStartEligible = LapAttemptRules.validStart(lapTimerArmed, Math.hypot(beforeMove.x - x, beforeMove.z - z), beforeMove.y - y, forwardPass);
            });
    }

    private void tickDrivingTelemetry() {
        if (!(level() instanceof ServerLevel serverLevel)) return;
        var driver = lapTimingDriver();
        drivingTelemetryRecorder.tick(driver == null ? null : driver.id(), driver == null ? "" : driver.name(),
            serverLevel.dimension().identifier().toString(),
            Double.isFinite(acceptedMotionEnd) ? (long) Math.floor(acceptedMotionEnd) : level().getGameTime(),
            System.currentTimeMillis(),
            getX(), getY(), getZ(), getSpeedKmh(),
            segment -> LapTelemetryStore.saveDriving(serverLevel.getServer(), getUUID(), segment));
    }

    private void flushDrivingTelemetry() {
        if (level() instanceof ServerLevel serverLevel) {
            drivingTelemetryRecorder.flush(acceptedClientMotion.active()
                    ? (long) Math.floor(acceptedClientMotion.time()) : level().getGameTime(),
                segment -> LapTelemetryStore.saveDriving(serverLevel.getServer(), getUUID(), segment));
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        flushDrivingTelemetry();
        try {
            stopPhysicsTelemetry();
        } catch (IOException exception) {
            LOGGER.error("Unable to close physics telemetry on car removal", exception);
        }
        super.remove(reason);
    }

    private void tickLapTimer() {
        if (lapStartedAt >= 0.0) {
            var driver = lapTimingDriver();
            if (driver == null || lapDriverId != null && !lapDriverId.equals(driver.id())) {
                invalidateLap("driver left car");
                return;
            }
            if (isOffTrackCheckEnabled()) {
                long time = level().getGameTime();
                if (time - lastOffTrackCheckAt >= 4L) {
                    lastOffTrackCheckAt = time;
                    if (!isOnTrackSurface()) {
                        invalidateLap("four wheels off track");
                        return;
                    }
                }
            }
            entityData.set(CURRENT_LAP_TICKS, lapTimerArmed ? elapsedMillisNow() : 0);
        }
    }

    // ── Surface profiles ──────────────────────────────────────────────────────
    private enum SurfaceProfile {
        //                          grip   drag   sinkDrag  wearMult  coolMult lapValid
        ASPHALT(                    VehiclePhysics.ASPHALT_GRIP,    VehiclePhysics.ASPHALT_DRAG,    0.00,     1.0,     1.00,     true),
        CONCRETE(                   0.93,                          0.990,                          0.00,     1.1,     1.05,     true),
        KERB(                       0.78,                          0.991,                          0.01,     1.8,     1.10,     true),
        PIT_LANE(                   VehiclePhysics.PIT_LANE_GRIP,   VehiclePhysics.PIT_LANE_DRAG,   0.00,     0.6,     0.95,     true),
        DIRT(                       0.58,  0.925,  0.10,     1.4,     1.10,     false),
        GRASS(                      0.42,  0.960,  0.02,     1.6,     1.15,     false),
        GRAVEL(                     0.45,  0.955,  0.025,     2.0,     1.15,     false),
        SAND(                       0.28,  0.950,  0.035,     2.4,     0.90,     false),
        WATER(                      0.02,  0.720,  0.35,     0.2,     4.00,     false);

        final double grip;
        final double drag;
        final double sinkDrag;
        final double wearMult;
        final double coolingMult;
        final boolean countsAsTrack;

        SurfaceProfile(double grip, double drag, double sinkDrag, double wearMult, double coolingMult, boolean countsAsTrack) {
            this.grip           = grip;
            this.drag           = drag;
            this.sinkDrag       = sinkDrag;
            this.wearMult       = wearMult;
            this.coolingMult    = coolingMult;
            this.countsAsTrack  = countsAsTrack;
        }
    }

    private void tickTerrainSounds() {
        double speed = getDeltaMovement().horizontalDistance() * 20.0;
        if (!onGround() || speed < 0.8 || tickCount % (speed > 12.0 ? 3 : 5) != 0) return;
        // One contact per side keeps mixed track/runoff audible without four overlapping samples.
        for (double side : new double[] {-0.75, 0.75}) {
            Vec3 contact = getWheelSoundPosition(side, 0.0);
            SurfaceProfile surface = getSurfaceAt(contact);
            var sound = switch (surface) {
                case SAND -> SoundEvents.SAND_STEP;
                case GRASS -> SoundEvents.GRASS_STEP;
                case GRAVEL -> SoundEvents.GRAVEL_STEP;
                default -> null;
            };
            if (sound != null) {
                level().playSound(null, contact.x, contact.y, contact.z, sound, SoundSource.PLAYERS,
                    (float) (0.12 + 0.23 * Math.min(1.0, speed / 20.0)),
                    0.85f + random.nextFloat() * 0.3f);
            }
        }
    }

    private SurfaceProfile getSurfaceAt(Vec3 pos) {
        if (isWaterAt(pos)) {
            return SurfaceProfile.WATER;
        }
        BlockPos basePos = referenceSurfacePos(pos);
        Block block = level().getBlockState(basePos).getBlock();
        if (block == OWRBlocks.ASPHALT_TRACK.get()
                || block == OWRBlocks.ASPHALT_TRACK_SLAB.get()
                || block == OWRBlocks.PHOTOGATE.get()
                || block == OWRBlocks.START_FINISH.get()
                || block == OWRBlocks.CHECKPOINT.get()) return SurfaceProfile.ASPHALT;
        if (block == OWRBlocks.PIT_LANE.get()
                || block == OWRBlocks.PIT_LANE_SLAB.get()
                || block == OWRBlocks.PIT_STOP_MARK.get()) return SurfaceProfile.PIT_LANE;
        if (block == OWRBlocks.KERB.get()) return SurfaceProfile.KERB;
        if (isPavedBlock(block)) return SurfaceProfile.CONCRETE;
        if (block == Blocks.GRASS_BLOCK
                || block == Blocks.DIRT_PATH
                || block == Blocks.PODZOL
                || block == Blocks.MYCELIUM
                || block == Blocks.MOSS_BLOCK) return SurfaceProfile.GRASS;
        if (block == Blocks.GRAVEL) return SurfaceProfile.GRAVEL;
        if (block == Blocks.SAND
                || block == Blocks.RED_SAND
                || block == Blocks.SUSPICIOUS_SAND) return SurfaceProfile.SAND;
        return SurfaceProfile.DIRT;
    }

    private com.openwheelracing.content.block.TrackMoisture getMoistureAt(Vec3 pos) {
        BlockPos basePos = referenceSurfacePos(pos);
        BlockState state = level().getBlockState(basePos);
        com.openwheelracing.content.block.TrackMoisture moisture = com.openwheelracing.content.block.WettableTrack.moisture(state);
        if (state.hasProperty(com.openwheelracing.content.block.WettableTrack.MOISTURE) && level() instanceof ServerLevel serverLevel) {
            com.openwheelracing.content.block.TrackMoistureTelemetryService.observe(serverLevel, basePos, moisture);
        }
        return moisture;
    }

    private BlockPos referenceSurfacePos(Vec3 pos) {
        BlockPos support = findReferenceSurface(pos, SURFACE_REFERENCE_MAX_GAP, SURFACE_REFERENCE_TOLERANCE);
        return support != null ? support : BlockPos.containing(pos.x, getBoundingBox().minY - 0.05, pos.z);
    }

    private @Nullable BlockPos findReferenceSurface(Vec3 pos, double maximumGap, double tolerance) {
        double tyreBottomY = getBoundingBox().minY;
        int highestCandidateY = (int) Math.floor(tyreBottomY + tolerance);
        int scanDepth = (int) Math.ceil(maximumGap + tolerance) + 1;
        for (int offset = 0; offset <= scanDepth; offset++) {
            BlockPos candidate = BlockPos.containing(pos.x, highestCandidateY - offset, pos.z);
            BlockState state = level().getBlockState(candidate);
            // Carpet can lift the collision box while the tyre still bears on the track below.
            if (state.is(BlockTags.WOOL_CARPETS)) continue;
            VoxelShape shape = state.getCollisionShape(level(), candidate, CollisionContext.of(this));
            if (shape.isEmpty()) {
                continue;
            }
            double surfaceTopY = candidate.getY() + shape.max(Direction.Axis.Y);
            if (VehiclePhysics.isSurfaceWithinReferenceDistance(
                    tyreBottomY, surfaceTopY, maximumGap, tolerance)) {
                return candidate;
            }
        }
        return null;
    }

    private boolean isWaterAt(Vec3 pos) {
        BlockPos waterPos = BlockPos.containing(pos.x, getBoundingBox().minY + 0.15, pos.z);
        return level().getFluidState(waterPos).is(FluidTags.WATER)
            || level().getFluidState(waterPos.above()).is(FluidTags.WATER);
    }

    private static boolean isPavedBlock(Block block) {
        return block == Blocks.WHITE_CONCRETE
                || block == Blocks.ORANGE_CONCRETE
                || block == Blocks.MAGENTA_CONCRETE
                || block == Blocks.LIGHT_BLUE_CONCRETE
                || block == Blocks.YELLOW_CONCRETE
                || block == Blocks.LIME_CONCRETE
                || block == Blocks.PINK_CONCRETE
                || block == Blocks.GRAY_CONCRETE
                || block == Blocks.LIGHT_GRAY_CONCRETE
                || block == Blocks.CYAN_CONCRETE
                || block == Blocks.PURPLE_CONCRETE
                || block == Blocks.BLUE_CONCRETE
                || block == Blocks.BROWN_CONCRETE
                || block == Blocks.GREEN_CONCRETE
                || block == Blocks.RED_CONCRETE
                || block == Blocks.BLACK_CONCRETE
                || block == Blocks.STONE
                || block == Blocks.STONE_SLAB
                || block == Blocks.SMOOTH_STONE
                || block == Blocks.SMOOTH_STONE_SLAB
                || block == Blocks.STONE_BRICKS
                || block == Blocks.STONE_BRICK_SLAB
                || block == Blocks.CRACKED_STONE_BRICKS
                || block == Blocks.MOSSY_STONE_BRICKS
                || block == Blocks.MOSSY_STONE_BRICK_SLAB
                || block == Blocks.ANDESITE
                || block == Blocks.ANDESITE_SLAB
                || block == Blocks.POLISHED_ANDESITE
                || block == Blocks.POLISHED_ANDESITE_SLAB
                || block == Blocks.DIORITE
                || block == Blocks.DIORITE_SLAB
                || block == Blocks.POLISHED_DIORITE
                || block == Blocks.POLISHED_DIORITE_SLAB
                || block == Blocks.GRANITE
                || block == Blocks.GRANITE_SLAB
                || block == Blocks.POLISHED_GRANITE
                || block == Blocks.POLISHED_GRANITE_SLAB
                || block == Blocks.DEEPSLATE
                || block == Blocks.COBBLED_DEEPSLATE
                || block == Blocks.COBBLED_DEEPSLATE_SLAB
                || block == Blocks.POLISHED_DEEPSLATE
                || block == Blocks.POLISHED_DEEPSLATE_SLAB
                || block == Blocks.DEEPSLATE_BRICKS
                || block == Blocks.DEEPSLATE_BRICK_SLAB
                || block == Blocks.DEEPSLATE_TILES
                || block == Blocks.DEEPSLATE_TILE_SLAB
                || block == Blocks.SANDSTONE
                || block == Blocks.SANDSTONE_SLAB
                || block == Blocks.SMOOTH_SANDSTONE
                || block == Blocks.SMOOTH_SANDSTONE_SLAB
                || block == Blocks.CUT_SANDSTONE
                || block == Blocks.CUT_SANDSTONE_SLAB
                || block == Blocks.CHISELED_SANDSTONE;
    }

    private SurfaceProfile getCurrentSurface() {
        return getSurfaceAt(position());
    }

    public boolean isFootprintOnTrackSurface() {
        double yaw = Math.toRadians(getYRot());
        Vec3 forward = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
        Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
        double minSide = TRACK_WHEEL_SIDE_OFFSETS[0] + TRACK_PATCH_SIDE_OFFSETS[0];
        double maxSide = TRACK_WHEEL_SIDE_OFFSETS[TRACK_WHEEL_SIDE_OFFSETS.length - 1] + TRACK_PATCH_SIDE_OFFSETS[TRACK_PATCH_SIDE_OFFSETS.length - 1];
        double minLength = TRACK_WHEEL_LENGTH_OFFSETS[0] + TRACK_PATCH_LENGTH_OFFSETS[0];
        double maxLength = TRACK_WHEEL_LENGTH_OFFSETS[TRACK_WHEEL_LENGTH_OFFSETS.length - 1] + TRACK_PATCH_LENGTH_OFFSETS[TRACK_PATCH_LENGTH_OFFSETS.length - 1];
        for (double side = minSide; side <= maxSide + 1.0E-6; side += 0.45) {
            for (double length = minLength; length <= maxLength + 1.0E-6; length += 0.45) {
                Vec3 samplePos = position()
                    .add(right.scale(side))
                    .add(forward.scale(length));
                if (getSurfaceAt(samplePos).countsAsTrack) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Static paved corridor for AI weaving/path search; parked cars are handled by live avoidance. */
    public boolean isAiPavedPose(double x, double z, double heading) {
        double c = Math.cos(heading);
        double n = Math.sin(heading);
        double[] heights = new double[9];
        int index = 0;
        for (double along : new double[] {-2.6, 0.0, 2.6}) {
            for (double side : new double[] {-0.95, 0.0, 0.95}) {
                heights[index++] = aiPavedSurfaceHeight(x + c * along - n * side, z + n * along + c * side);
            }
        }
        double floor = com.openwheelracing.content.ai.AiPavedFootprint.clearanceFloor(heights);
        if (!Double.isFinite(floor)) return false;
        double halfX = Math.abs(c) * 2.8 + Math.abs(n) * 0.95;
        double halfZ = Math.abs(n) * 2.8 + Math.abs(c) * 0.95;
        AABB clearance = new AABB(x - halfX, floor + 0.20, z - halfZ, x + halfX, floor + 1.0, z + halfZ);
        return !level().getBlockCollisions(this, clearance).iterator().hasNext();
    }

    private double aiPavedSurfaceHeight(double x, double z) {
        if (!level().hasChunkAt(BlockPos.containing(x, getY(), z))) return Double.NaN;
        double best = Double.NaN, nearest = Double.POSITIVE_INFINITY;
        int reference = (int) Math.floor(getBoundingBox().minY);
        for (int y = reference + 2; y >= reference - 3; y--) {
            BlockPos pos = BlockPos.containing(x, y, z);
            BlockState state = level().getBlockState(pos);
            Block block = state.getBlock();
            boolean paved = block == OWRBlocks.ASPHALT_TRACK.get() || block == OWRBlocks.ASPHALT_TRACK_SLAB.get()
                || block == OWRBlocks.START_FINISH.get() || block == OWRBlocks.CHECKPOINT.get()
                || block == OWRBlocks.PIT_LANE.get() || block == OWRBlocks.PIT_LANE_SLAB.get()
                || block == OWRBlocks.PIT_STOP_MARK.get() || block == OWRBlocks.KERB.get() || isPavedBlock(block);
            if (!paved) continue;
            VoxelShape shape = state.getCollisionShape(level(), pos, CollisionContext.of(this));
            if (shape.isEmpty()) continue;
            double top = pos.getY() + shape.max(Direction.Axis.Y);
            double difference = Math.abs(top - getBoundingBox().minY);
            if (difference < nearest) { nearest = difference; best = top; }
        }
        return best;
    }

    private boolean isOnTrackSurface() {
        return isFootprintOnTrackSurface();
    }

    private boolean isCheckpointCheckEnabled() {
        return level() instanceof ServerLevel serverLevel && OWRRaceControlState.get(serverLevel).isCheckpointCheckEnabled();
    }

    private boolean isOffTrackCheckEnabled() {
        return !(level() instanceof ServerLevel serverLevel) || OWRRaceControlState.get(serverLevel).isOffTrackCheckEnabled();
    }

    private void scanVirtualMarkerLines(Vec3 beforeMove, Vec3 actualMovement) {
        if (actualMovement.horizontalDistanceSqr() <= 1.0E-8) {
            return;
        }
        Vec3 current = position();
        releaseStartFinishGateIfClear(current);
        boolean hasDetectionLine = level() instanceof ServerLevel serverLevel
            && TrackDefinitionsData.get(serverLevel).activeTrack(serverLevel.dimension().identifier().toString())
                .flatMap(TrackDefinition::startFinish).isPresent();
        if (hasDetectionLine && !isCheckpointCheckEnabled()) return;
        // Discovery must cover the same vertical support accepted by crossing geometry.
        double markerVerticalSupport = Math.max(0.2, getBoundingBox().getYsize() * 0.5 + 1.0E-6);
        AABB swept = sweptBoundingBox(beforeMove).inflate(1.5, markerVerticalSupport, 1.5);
        int minX = (int) Math.floor(swept.minX);
        int maxX = (int) Math.floor(swept.maxX);
        int minY = (int) Math.floor(swept.minY);
        int maxY = (int) Math.floor(swept.maxY);
        int minZ = (int) Math.floor(swept.minZ);
        int maxZ = (int) Math.floor(swept.maxZ);
        List<PlacedMarkerGateGeometry.Marker> markers = new java.util.ArrayList<>();

        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = level().getBlockState(pos);
                    Block block = state.getBlock();
                    PlacedMarkerGateGeometry.MarkerType type;
                    if (block == OWRBlocks.START_FINISH.get()) {
                        if (hasDetectionLine) continue;
                        type = PlacedMarkerGateGeometry.MarkerType.START_FINISH;
                    } else if (block == OWRBlocks.CHECKPOINT.get()) {
                        type = PlacedMarkerGateGeometry.MarkerType.CHECKPOINT;
                    } else {
                        continue;
                    }
                    Direction facing = state.getValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING);
                    markers.add(PlacedMarkerGateGeometry.Marker.from(type, facing, x, y, z));
                }
            }
        }
        if (markers.isEmpty()) {
            return;
        }
        AABB currentBox = getBoundingBox();
        Vec3 offset = beforeMove.subtract(current);
        AABB previousBox = new AABB(
            currentBox.minX + offset.x,
            currentBox.minY + offset.y,
            currentBox.minZ + offset.z,
            currentBox.maxX + offset.x,
            currentBox.maxY + offset.y,
            currentBox.maxZ + offset.z
        );
        List<PlacedMarkerGateGeometry.Crossing> crossings = new java.util.ArrayList<>();
        for (PlacedMarkerGateGeometry.Gate gate : PlacedMarkerGateGeometry.merge(markers)) {
            double expansion = gate.type() == PlacedMarkerGateGeometry.MarkerType.START_FINISH
                ? markerLateralSupport(gate.axis()) + MARKER_GATE_TOLERANCE
                : 0.0;
            crossings.addAll(PlacedMarkerGateGeometry.crossings(
                beforeMove,
                current,
                beforeMove.y,
                current.y,
                (previousBox.maxY - previousBox.minY) * 0.5,
                (currentBox.maxY - currentBox.minY) * 0.5,
                List.of(gate),
                expansion
            ));
        }
        crossings.sort(java.util.Comparator.comparingDouble(value -> value.crossing().movementT()));
        for (PlacedMarkerGateGeometry.Crossing crossing : crossings) {
            Direction facing = gateFacing(crossing.gate());
            BlockPos markerPosition = gateMarkerPosition(crossing.gate());
            if (crossing.gate().type() == PlacedMarkerGateGeometry.MarkerType.START_FINISH) {
                crossStartFinishLine(markerPosition, facing, crossing.crossing().movementT(), crossing.gate().key());
            } else {
                crossCheckpoint(markerPosition, facing);
            }
        }
    }

    private void scanTrackStartFinishLine(Vec3 beforeMove, Vec3 actualMovement) {
        if (!supportsLapTiming() || actualMovement.horizontalDistanceSqr() <= 1.0E-8
            || !(level() instanceof ServerLevel serverLevel)) {
            return;
        }
        Optional<TrackDefinition.StartFinishLine> configuredLine = TrackDefinitionsData.get(serverLevel)
            .activeTrack(serverLevel.dimension().identifier().toString())
            .flatMap(TrackDefinition::startFinish);
        if (configuredLine.isEmpty()) {
            return;
        }
        TrackDefinition.StartFinishLine line = configuredLine.orElseThrow();
        double centerX = (line.left().x() + line.right().x()) * 0.5;
        double centerZ = (line.left().z() + line.right().z()) * 0.5;
        double normalX = Math.cos(line.headingRadians()), normalZ = Math.sin(line.headingRadians());
        double departure = (beforeMove.x - centerX) * normalX + (beforeMove.z - centerZ) * normalZ;
        if (configuredFinishLocked && (Math.abs(departure) >= 20
            || beforeMove.x < Math.min(line.left().x(), line.right().x()) - 20
            || beforeMove.x > Math.max(line.left().x(), line.right().x()) + 20
            || beforeMove.z < Math.min(line.left().z(), line.right().z()) - 20
            || beforeMove.z > Math.max(line.left().z(), line.right().z()) + 20)) configuredFinishLocked = false;
        // Swept bounds, not just the current position: fast movement across the entire
        // finish region still reaches the exact intersection test. No chunk lookups here.
        double padding = COMPONENT_BODY_HALF_LENGTH + COMPONENT_BODY_HALF_WIDTH;
        if (Math.max(beforeMove.x, getX()) < Math.min(line.left().x(), line.right().x()) - padding
            || Math.min(beforeMove.x, getX()) > Math.max(line.left().x(), line.right().x()) + padding
            || Math.max(beforeMove.z, getZ()) < Math.min(line.left().z(), line.right().z()) - padding
            || Math.min(beforeMove.z, getZ()) > Math.max(line.left().z(), line.right().z()) + padding) return;
        double lineDx = line.right().x() - line.left().x();
        double lineDz = line.right().z() - line.left().z();
        double lineLength = Math.sqrt(lineDx * lineDx + lineDz * lineDz);
        if (lineLength <= 1.0E-4) {
            return;
        }
        Vec3 carForwardForSupport = Vec3.directionFromRotation(0.0f, getYRot());
        Vec3 carRightForSupport = new Vec3(carForwardForSupport.z, 0.0, -carForwardForSupport.x);
        double lineUnitX = lineDx / lineLength;
        double lineUnitZ = lineDz / lineLength;
        double extension = Math.abs(carForwardForSupport.x * lineUnitX + carForwardForSupport.z * lineUnitZ)
            * COMPONENT_BODY_HALF_LENGTH
            + Math.abs(carRightForSupport.x * lineUnitX + carRightForSupport.z * lineUnitZ)
            * COMPONENT_BODY_HALF_WIDTH;
        double extendX = lineDx / lineLength * extension;
        double extendZ = lineDz / lineLength * extension;
        TrackDefinition.Point3 left = new TrackDefinition.Point3(line.left().x() - extendX, line.left().y(), line.left().z() - extendZ);
        TrackDefinition.Point3 right = new TrackDefinition.Point3(line.right().x() + extendX, line.right().y(), line.right().z() + extendZ);
        Vec3 current = position();
        Optional<TrackGeometry.LineCrossing> crossing = TrackGeometry.crossing(beforeMove, current, left, right);
        if (crossing.isEmpty()) {
            return;
        }
        double movementT = crossing.orElseThrow().movementT();
        double crossingY = beforeMove.y + (current.y - beforeMove.y) * movementT;
        double crossingX = beforeMove.x + (current.x - beforeMove.x) * movementT;
        double crossingZ = beforeMove.z + (current.z - beforeMove.z) * movementT;
        double originalLineT = ((crossingX - line.left().x()) * lineDx + (crossingZ - line.left().z()) * lineDz)
            / (lineDx * lineDx + lineDz * lineDz);
        originalLineT = clamp(originalLineT, 0.0, 1.0);
        double lineY = line.left().y() + (line.right().y() - line.left().y()) * originalLineT;
        if (Math.abs(crossingY - lineY) > 2.5) {
            return;
        }
        double headingX = Math.cos(line.headingRadians());
        double headingZ = Math.sin(line.headingRadians());
        boolean forwardPass = actualMovement.x * headingX + actualMovement.z * headingZ > 0.0
            && carForwardForSupport.x * headingX + carForwardForSupport.z * headingZ > 0.35;
        // Keep continuous race evidence through spins/reversals. This attempted lap's
        // time is no longer eligible for a qualifying best if it reversed over the line.
        if (!forwardPass && surveyCompensator != null && !isCheckpointCheckEnabled()) {
            if (!acceptedPositionMovement && actualMovement.x * headingX + actualMovement.z * headingZ <= 0) estimatedLapStart = true;
            return;
        }
        // A backwards network correction is not evidence that the driver reversed a lap.
        if (acceptedPositionMovement && !forwardPass) return;
        if (forwardPass && configuredFinishLocked) return;
        if (forwardPass) configuredFinishLocked = true;
        BlockPos linePosition = BlockPos.containing((line.left().x() + line.right().x()) * 0.5,
            (line.left().y() + line.right().y()) * 0.5, (line.left().z() + line.right().z()) * 0.5);
        handleStartFinishCrossing(linePosition, movementT, "track:start_finish", forwardPass, false, false, Double.NaN);
    }

    private double markerLateralSupport(PlacedMarkerGateGeometry.Axis axis) {
        Vec3 forward = Vec3.directionFromRotation(0.0f, getYRot());
        Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
        return axis == PlacedMarkerGateGeometry.Axis.X
            ? Math.abs(right.z) * COMPONENT_BODY_HALF_WIDTH + Math.abs(forward.z) * COMPONENT_BODY_HALF_LENGTH
            : Math.abs(right.x) * COMPONENT_BODY_HALF_WIDTH + Math.abs(forward.x) * COMPONENT_BODY_HALF_LENGTH;
    }

    private void releaseStartFinishGateIfClear(Vec3 current) {
        if (lockedStartFinishGate.isBlank() || Double.isNaN(lockedStartFinishPlane)) {
            return;
        }
        double distance = lockedStartFinishAxisX
            ? Math.abs(current.x - lockedStartFinishPlane)
            : Math.abs(current.z - lockedStartFinishPlane);
        if (distance > COMPONENT_BODY_HALF_LENGTH + MARKER_GATE_REARM_DISTANCE) {
            lockedStartFinishGate = "";
            lockedStartFinishPlane = Double.NaN;
        }
    }

    private Direction gateFacing(PlacedMarkerGateGeometry.Gate gate) {
        if (gate.axis() == PlacedMarkerGateGeometry.Axis.X) {
            return gate.facingSign() < 0 ? Direction.WEST : Direction.EAST;
        }
        return gate.facingSign() < 0 ? Direction.NORTH : Direction.SOUTH;
    }

    private BlockPos gateMarkerPosition(PlacedMarkerGateGeometry.Gate gate) {
        int x = gate.axis() == PlacedMarkerGateGeometry.Axis.X ? gate.planeCoordinate() : gate.lateralStart();
        int z = gate.axis() == PlacedMarkerGateGeometry.Axis.X ? gate.lateralStart() : gate.planeCoordinate();
        return new BlockPos(x, gate.y(), z);
    }


    private void scanStewardTimingLines(Vec3 beforeMove, Vec3 actualMovement) {
        if (!supportsLapTiming() || !(level() instanceof ServerLevel serverLevel) || lapStartedAt < 0.0 || actualMovement.horizontalDistanceSqr() <= 1.0E-8) {
            return;
        }
        var driver = lapTimingDriver();
        if (driver == null) return;
        Optional<TrackDefinition> active = TrackDefinitionsData.get(serverLevel).activeTrack(serverLevel.dimension().identifier().toString());
        if (active.isEmpty()) {
            return;
        }
        TrackDefinition track = active.get();
        List<TrackDefinition.StewardLine> segments = timingSegments(serverLevel, track);
        if (segments.isEmpty()) {
            return;
        }
        Vec3 current = position();
        record TimingCrossing(TrackDefinition.StewardLine line, int index, double movementT) {}
        List<TimingCrossing> crossings = new java.util.ArrayList<>();
        for (int index = 0; index < segments.size(); index++) {
            TrackDefinition.StewardLine line = segments.get(index);
            String key = timingSegmentKey(line);
            if (key.equals(lastCrossedTimingSegment)) continue;
            Optional<TrackGeometry.LineCrossing> crossing = TrackGeometry.crossing(beforeMove, current, line);
            if (crossing.isPresent()) {
                crossings.add(new TimingCrossing(line, index, crossing.get().movementT()));
            }
        }
        crossings.sort(java.util.Comparator.comparingDouble(TimingCrossing::movementT)
            .thenComparingInt(TimingCrossing::index));
        for (TimingCrossing crossing : crossings) {
            recordStewardTimingSegment(serverLevel, driver, track, segments, crossing.line(),
                crossing.index(), crossing.movementT());
        }
    }

    private void tickPitLaneTiming(Vec3 beforeMove) {
        if (!(level() instanceof ServerLevel serverLevel)) return;
        Optional<TrackDefinition> activeTrack = TrackDefinitionsData.get(serverLevel)
            .activeTrack(serverLevel.dimension().identifier().toString());
        if (activeTrack.isEmpty()) {
            pitLaneTimingActive = false;
            pitLaneTimingTicks = 0;
            pitLaneProjectedDistance = 0.0;
            entityData.set(PIT_LANE_ACTIVE, false);
            entityData.set(PIT_LANE_HUD_VISIBLE, false);
            return;
        }
        TrackDefinition track = activeTrack.get();
        Vec3 current = position();
        Optional<TrackGeometry.LineCrossing> entryCrossing = pitLineCrossing(track, TrackDefinition.StewardLineType.PIT_LIMIT_START, beforeMove, current);
        Optional<TrackGeometry.LineCrossing> exitCrossing = pitLineCrossing(track, TrackDefinition.StewardLineType.PIT_LIMIT_END, beforeMove, current);
        if (entryCrossing.isPresent()) PitLaneSurveyRuntime.onEntry(this);
        if (exitCrossing.isPresent()) PitLaneSurveyRuntime.onExit(this);
        Optional<PitLaneSurveyData.Route> route = PitLaneSurveyData.get(serverLevel).get(track.trackId());
        if (route.isEmpty() || route.get().points().size() < 2) {
            pitLaneTimingActive = false;
            pitLaneTimingTicks = 0;
            pitLaneProjectedDistance = 0.0;
            entityData.set(PIT_LANE_ACTIVE, false);
            entityData.set(PIT_LANE_HUD_VISIBLE, false);
            entityData.set(PIT_LANE_AVERAGE_SPEED, 0.0f);
            entityData.set(PIT_LANE_PROJECTED_SPEED, 0.0f);
            return;
        }
        boolean crossedEntry = entryCrossing.isPresent();
        boolean crossedExit = exitCrossing.isPresent();
        Optional<PitLaneSpeedMath.Projection> projection = PitLaneSpeedMath.project(route.get().points(),
            new PitLaneSpeedMath.Point(current.x, current.y, current.z));
        Vec3 movement = current.subtract(beforeMove);

        double surveyDistance = projection.map(value -> Math.hypot(value.horizontalDistance(), value.verticalDelta()))
            .orElse(Double.POSITIVE_INFINITY);
        boolean withinPitSurvey = surveyDistance <= 2.0;
        boolean beyondPitSurvey = surveyDistance >= 20.0;
        boolean beyondPitSurveyEnd = PitLaneSpeedMath.beyondRouteEnd(route.get().points(),
            new PitLaneSpeedMath.Point(current.x, current.y, current.z), PitLaneSpeedMath.ROUTE_END_EXIT_MARGIN_METERS);
        // The entry/exit detection lines remain the normal authority. The survey
        // corridor repairs missed transitions near the route and catches departures.
        if (!pitLaneTimingActive && !crossedExit && !beyondPitSurveyEnd
                && (withinPitSurvey || (crossedEntry && !beyondPitSurvey))) {
            pitLaneTimingActive = true;
            pitLaneSpeedReported = false;
            pitLaneTimingTicks = 0;
            pitLaneProjectedDistance = 0.0;
            entityData.set(PIT_LANE_ACTIVE, true);
            entityData.set(PIT_LANE_HUD_VISIBLE, true);
            pitLaneHudLingerTicks = 0;
        }
        if (!pitLaneTimingActive) {
            Optional<PitLaneSpeedMath.Approach> approach = PitLaneSpeedMath.entryApproach(route.get().points(),
                new PitLaneSpeedMath.Point(current.x, current.y, current.z), movement.x, movement.z)
                .filter(value -> value.secondsToEntry() <= 3.0);
            if (approach.isPresent()) {
                entityData.set(PIT_LANE_HUD_VISIBLE, true);
                entityData.set(PIT_LANE_ACTIVE, false);
                entityData.set(PIT_LANE_AVERAGE_SPEED, 0.0f);
                entityData.set(PIT_LANE_PROJECTED_SPEED, (float) approach.get().projectedSpeedKmh());
            } else if (pitLaneHudLingerTicks > 0) {
                pitLaneHudLingerTicks--;
                entityData.set(PIT_LANE_HUD_VISIBLE, true);
                entityData.set(PIT_LANE_ACTIVE, false);
            } else {
                entityData.set(PIT_LANE_HUD_VISIBLE, false);
                entityData.set(PIT_LANE_AVERAGE_SPEED, 0.0f);
                entityData.set(PIT_LANE_PROJECTED_SPEED, 0.0f);
            }
            return;
        }

        // Exclude movement after a survey boundary exit from pit-speed timing.
        boolean surveyBoundaryExit = !crossedExit && (beyondPitSurvey || beyondPitSurveyEnd);
        if (projection.isPresent() && !surveyBoundaryExit) {
            double instantKmh = PitLaneSpeedMath.projectedSpeedKmh(projection.get(), movement.x, movement.z);
            double timingStart = entryCrossing.map(TrackGeometry.LineCrossing::movementT).orElse(0.0);
            double timingEnd = exitCrossing.map(TrackGeometry.LineCrossing::movementT).orElse(1.0);
            double timedFraction = Math.max(0.0, timingEnd - timingStart);
            pitLaneTimingTicks += timedFraction;
            pitLaneProjectedDistance += instantKmh / 72.0 * timedFraction;
            double averageKmh = pitLaneTimingTicks <= 0 ? 0.0 : pitLaneProjectedDistance / pitLaneTimingTicks * 72.0;
            entityData.set(PIT_LANE_PROJECTED_SPEED, (float) instantKmh);
            entityData.set(PIT_LANE_AVERAGE_SPEED, (float) averageKmh);
            if (!pitLaneSpeedReported && instantKmh > PitLaneSpeedMath.INSTANT_LIMIT_KMH) {
                reportPitLaneSpeeding(serverLevel, instantKmh, averageKmh, "instant speed above 85 km/h");
            }
            if (crossedExit && !pitLaneSpeedReported && averageKmh > PitLaneSpeedMath.AVERAGE_LIMIT_KMH) {
                reportPitLaneSpeeding(serverLevel, instantKmh, averageKmh, "average speed above 80 km/h");
            }
        }
        if (crossedExit || surveyBoundaryExit) {
            if (!crossedExit && pitLaneTimingTicks > 0 && !pitLaneSpeedReported) {
                double averageKmh = pitLaneProjectedDistance / pitLaneTimingTicks * 72.0;
                if (averageKmh > PitLaneSpeedMath.AVERAGE_LIMIT_KMH) {
                    double instantKmh = entityData.get(PIT_LANE_PROJECTED_SPEED);
                    reportPitLaneSpeeding(serverLevel, instantKmh, averageKmh, "average speed above 80 km/h (survey boundary)");
                }
            }
            pitLaneTimingActive = false;
            pitLaneTimingTicks = 0;
            pitLaneProjectedDistance = 0.0;
            entityData.set(PIT_LANE_ACTIVE, false);
            entityData.set(PIT_LANE_HUD_VISIBLE, crossedExit);
            pitLaneHudLingerTicks = crossedExit ? 60 : 0;
            if (!crossedExit) {
                entityData.set(PIT_LANE_AVERAGE_SPEED, 0.0f);
                entityData.set(PIT_LANE_PROJECTED_SPEED, 0.0f);
            }
        }
    }

    private Optional<TrackGeometry.LineCrossing> pitLineCrossing(TrackDefinition track, TrackDefinition.StewardLineType type, Vec3 previous, Vec3 current) {
        for (TrackDefinition.StewardLine line : track.stewardLines()) {
            if (line.type() != type) continue;
            Optional<TrackGeometry.LineCrossing> crossing = TrackGeometry.crossing(previous, current, line);
            // PIT_LIMIT_START and PIT_LIMIT_END already encode the transition meaning.
            // Do not reject legacy lines whose add-here heading was stored 180 degrees reversed.
            if (crossing.isPresent()) return crossing;
        }
        return Optional.empty();
    }

    private void reportPitLaneSpeeding(ServerLevel level, double instantKmh, double averageKmh, String reason) {
        if (!(getControllingPassenger() instanceof ServerPlayer driver)) return;
        pitLaneSpeedReported = true;
        PitLanePenaltyData.get(level).report(driver.getUUID(), driver.getScoreboardName(), instantKmh, averageKmh,
            level.getGameTime(), reason);
        driver.connection.send(new ClientboundSetTitlesAnimationPacket(5, 45, 10));
        driver.connection.send(new ClientboundSetTitleTextPacket(Component.translatable("message.openwheelracing.pit.speeding_title")));
        driver.connection.send(new ClientboundSetSubtitleTextPacket(Component.translatable("message.openwheelracing.pit.speeding_subtitle")));
    }

    private List<TrackDefinition.StewardLine> timingSegments(TrackDefinition track) {
        return track.stewardLines().stream()
            .filter(line -> line.type() == TrackDefinition.StewardLineType.CHECKPOINT || line.type() == TrackDefinition.StewardLineType.SECTOR_SPLIT)
            .sorted(java.util.Comparator.comparingDouble(TrackDefinition.StewardLine::distanceAlongTrack)
                .thenComparing(TrackDefinition.StewardLine::type)
                .thenComparingInt(TrackDefinition.StewardLine::index))
            .toList();
    }

    private List<TrackDefinition.StewardLine> timingSegments(ServerLevel level, TrackDefinition track) {
        List<TrackDefinition.StewardLine> segments = timingSegments(track);
        if (TrackSurveyData.get(level).get(track.trackId()).isEmpty()) return segments;
        return segments.stream().filter(line -> line.type() == TrackDefinition.StewardLineType.CHECKPOINT).toList();
    }

    private boolean allTimingSegmentsHit(List<TrackDefinition.StewardLine> segments) {
        if (segments.isEmpty()) {
            return !visitedCheckpoints.isEmpty();
        }
        for (TrackDefinition.StewardLine segment : segments) {
            if (!visitedTimingSegments.contains(timingSegmentKey(segment))) {
                return false;
            }
        }
        return true;
    }

    private void commitValidTimingSegments(OWRLapRecords records, UUID driverId, String dimensionId, TrackDefinition track, List<TrackDefinition.StewardLine> segments) {
        for (int index = 0; index < segments.size(); index++) {
            TrackDefinition.StewardLine segment = segments.get(index);
            String key = timingSegmentKey(segment);
            Integer cumulativeTicks = currentLapCumulativeBySegment.get(key);
            Integer miniTicks = currentLapMiniBySegment.get(key);
            if (cumulativeTicks != null && miniTicks != null) {
                records.commitValidSplit(driverId, dimensionId, track.trackId(), key, index, cumulativeTicks, miniTicks);
            }
        }
    }

    private void recordStewardTimingSegment(ServerLevel serverLevel, LapTimingDriver driver, TrackDefinition track, List<TrackDefinition.StewardLine> segments, TrackDefinition.StewardLine line, int segmentIndex, double movementT) {
        String key = timingSegmentKey(line);
        lastCrossedTimingSegment = key;
        if (!visitedTimingSegments.add(key)) {
            return;
        }
        if (line.type() == TrackDefinition.StewardLineType.CHECKPOINT) {
            visitedStewardCheckpoints++;
            entityData.set(CHECKPOINT_ARMED, true);
        }
        if (TrackSurveyData.get(serverLevel).get(track.trackId()).isPresent()) return;
        int elapsedMillis = elapsedMillisAt(preciseGameTime(movementT));
        int miniMillis = Math.max(1, elapsedMillis - lastTimingSegmentElapsedMillis);
        lastTimingSegmentElapsedMillis = elapsedMillis;
        currentLapCumulativeBySegment.put(key, elapsedMillis);
        currentLapMiniBySegment.put(key, miniMillis);
        OWRLapRecords records = OWRLapRecords.get(serverLevel);
        LapTimingScope timingScope = timingScope();
        OWRLapRecords.SplitComparison comparison = records.compareSplit(timingScope, driver.id(), track.trackId(), key,
            elapsedMillis, miniMillis);
        int status = splitStatus(comparison);
        currentLapStatusBySegment.put(key, status);
        List<Integer> statuses = segmentStatuses(segments, key, status);
        String label = line.type() == TrackDefinition.StewardLineType.SECTOR_SPLIT ? "S " + line.index() : "CP " + line.index();
        if (getControllingPassenger() instanceof ServerPlayer player) OWRNetwork.sendTimingDeltaUpdate(player, segments.size(), statuses, label, segmentIndex, comparison.cumulativeDeltaMillis(), comparison.miniDeltaMillis());
    }

    private void sampleSurveySplits(ServerLevel level, double movedMeters) {
        if (surveySplits == null || !lapTimerArmed || estimatedLapStart) return;
        List<Integer> crossed = surveySplits.sample(lapProfileCollector.latest(), movedMeters);
        if (crossed.isEmpty()) return;
        LapTimingDriver driver = lapTimingDriver();
        if (driver == null || !driver.id().equals(lapDriverId)) return;
        OWRLapRecords records = OWRLapRecords.get(level);
        if (surveySplits.sessionId() != records.getActiveSessionId()) return;
        UUID trackId = lapProfileCollector.route().trackId();
        OWRLapRecords.SplitComparison comparison = null;
        for (int minisector : crossed) {
            comparison = records.compareSplit(timingScope(), driver.id(), trackId, surveySplits.minisectorKey(minisector),
                surveySplits.cumulativeMillis(minisector), surveySplits.minisectorMillis(minisector));
            surveyMiniStatuses.set(minisector - 1, splitStatus(comparison));
            recordLiveSector(records, driver.id(), minisector);
        }
        if (getControllingPassenger() instanceof ServerPlayer player && comparison != null) {
            int minisector = crossed.getLast();
            OWRNetwork.sendTimingDeltaUpdate(player, surveyMiniStatuses.size(), surveyMiniStatuses, "M " + minisector, minisector - 1,
                comparison.cumulativeDeltaMillis(), comparison.miniDeltaMillis());
        }
    }

    private void recordLiveSector(OWRLapRecords records, UUID driverId, int minisector) {
        for (int sector = 1; sector <= 3; sector++) {
            if (surveySplits.layout().sectorEnd(sector) != minisector) continue;
            liveSectors.set(sector - 1, records.compareSector(timingScope(), surveySplits.layout().id(), driverId,
                sector, surveySplits.sectorMillis(sector)));
            break;
        }
    }

    private SurveySectorTimes finishSurveySplits(ServerLevel level, OWRLapRecords records, TrackDefinition track, UUID driver, int lapMillis) {
        if (surveySplits == null || surveySplits.sessionId() != records.getActiveSessionId()
            || !track.startFinish().filter(surveySplits.layout().finish()::equals).isPresent()
            || TrackSurveyData.get(level).get(track.trackId())
                .filter(route -> route.routeId().equals(surveySplits.layout().routeId())).isEmpty()) return null;
        SurveySectorTimes sectors = surveySplits.finish(lapMillis);
        if (sectors == null) return null;
        recordLiveSector(records, driver, surveySplits.layout().minisectorCount());
        completedSectors = List.copyOf(liveSectors);
        completedSectorLayoutId = sectors.layoutId();
        completedSectorsUntil = level.getGameTime() + COMPLETED_LAP_LINGER_DURATION;
        for (int minisector = 1; minisector <= surveySplits.layout().minisectorCount(); minisector++) {
            records.commitValidSplit(driver, track.dimensionId(), track.trackId(), surveySplits.minisectorKey(minisector),
                minisector - 1, surveySplits.cumulativeMillis(minisector), surveySplits.minisectorMillis(minisector));
        }
        return sectors;
    }

    public List<SectorPerformance> surveySectorPerformance(UUID driverId, UUID routeId, long sessionId) {
        if (surveySplits == null || surveySplits.sessionId() != sessionId
            || !surveySplits.layout().routeId().equals(routeId) || !driverId.equals(lapDriverId)) return List.of();
        return surveySectorPerformance();
    }

    private List<SectorPerformance> surveySectorPerformance() {
        if (surveySplits == null) return List.of();
        if (level().getGameTime() < completedSectorsUntil
            && surveySplits.layout().id().equals(completedSectorLayoutId)) return completedSectors;
        return List.copyOf(liveSectors);
    }

    private List<Integer> segmentStatuses(List<TrackDefinition.StewardLine> segments, String reachedKey, int reachedStatus) {
        java.util.ArrayList<Integer> statuses = new java.util.ArrayList<>(segments.size());
        for (TrackDefinition.StewardLine segment : segments) {
            String key = timingSegmentKey(segment);
            if (key.equals(reachedKey)) {
                statuses.add(reachedStatus);
            } else if (visitedTimingSegments.contains(key)) {
                statuses.add(currentLapStatusBySegment.getOrDefault(key, OWRNetwork.TIMING_STATUS_SLOWER));
            } else {
                statuses.add(OWRNetwork.TIMING_STATUS_UNREACHED);
            }
        }
        return statuses;
    }

    private int splitStatus(OWRLapRecords.SplitComparison comparison) {
        if (comparison.sessionBestMini()) {
            return OWRNetwork.TIMING_STATUS_SESSION_BEST;
        }
        if (comparison.personalBestMini()) {
            return OWRNetwork.TIMING_STATUS_PERSONAL_BEST;
        }
        return OWRNetwork.TIMING_STATUS_SLOWER;
    }

    private String timingSegmentKey(TrackDefinition.StewardLine line) {
        return line.type().serializedName() + ":" + line.index();
    }
    private int elapsedMillisNow() {
        return lapStartedAt < 0.0 ? 0 : elapsedMillisAt(acceptedClientMotion.active()
            ? acceptedClientMotion.time() : level().getGameTime());
    }

    private int elapsedMillisAt(double gameTime) {
        return LapTimingClock.elapsedMillis(lapStartedAt, gameTime);
    }

    private double preciseGameTime(double movementT) {
        if (Double.isFinite(acceptedMotionEnd)) {
            return acceptedMotionStart + Math.clamp(movementT, 0.0, 1.0) * (acceptedMotionEnd - acceptedMotionStart);
        }
        return LapTimingClock.crossingTime(level().getGameTime(), movementT);
    }

    public void tickLocalClientMovement(int sequence, float throttle, float brake, float steering, boolean keyboardSteering) {
        tickLocalClientMovement(sequence, throttle, brake, steering, keyboardSteering, false);
    }

    public void tickLocalClientMovement(int sequence, float throttle, float brake, float steering, boolean keyboardSteering,
                                        boolean throttleOverride) {
        Entity passenger = getControllingPassenger();
        if (isDrivingSuspended()) {
            java.util.Arrays.fill(clientPredictionHistory, null);
            clientPredictionHistoryCount = 0;
            return;
        }
        if (level().isClientSide() && passenger != null) {
            if (clientMotionResumeGate.hold(throttle, brake)) { throttle = 0; brake = 1; }
            clientCurrentInputSequence = sequence;
            float currentCarYaw = getYRot();

            // If the server corrected the car's yaw since last tick, apply the same delta
            // to the passenger immediately so the view stays aligned with the car's nose.
            if (!Float.isNaN(clientLastSyncedCarYaw)) {
                float serverCorrection = currentCarYaw - clientLastSyncedCarYaw;
                if (serverCorrection != 0.0f) {
                    passenger.setYRot(passenger.getYRot() + serverCorrection);
                    passenger.setYHeadRot(passenger.getYRot());
                    passenger.setYBodyRot(passenger.getYRot());
                }
            }

            captureHandlingEvent("physics_before");
            float previousYaw = getYRot();
            rollbackClientBridge = true;
            clientPhysicsTelemetryTick = true;
            try {
                tickMovement(throttle, brake, steering, keyboardSteering, false, false, throttleOverride);
            } finally {
                clientPhysicsTelemetryTick = false;
            }
            captureHandlingEvent("physics_after");
            float yawDelta = getYRot() - previousYaw;
            positionRider(passenger);
            passenger.setYRot(passenger.getYRot() + yawDelta);
            passenger.setYHeadRot(passenger.getYRot());
            passenger.setYBodyRot(passenger.getYRot());

            recordClientPredictionFrame(sequence, throttle, brake, steering, keyboardSteering, throttleOverride);
            clientLastSyncedCarYaw = getYRot();
            rollbackClientBridge = true;
            var frame = new VehicleRollbackNetwork.Frame(getId(), rollbackClientEpoch,
                ++rollbackClientFrame, sequence, position(), getYRot(), throttle, brake, steering,
                keyboardSteering, horizontalCollision, getGear(), rollbackAutoRewindEnabled(), rollbackClientCorrection,
                getUUID(), level().dimension().identifier().toString(), captureRollbackMotion(), throttleOverride);
            rollbackClientFrames.put(rollbackClientFrame, new ClientRollbackFrame(frame, captureRollbackMotion()));
            while (rollbackClientFrames.size() > 64) {
                rollbackClientFrames.remove(rollbackClientFrames.keySet().iterator().next());
            }
            if (rollbackQueuedReconcile != null
                    && rollbackClientFrame - rollbackQueuedReconcile.frame() >= 0) {
                var queued = rollbackQueuedReconcile;
                rollbackQueuedReconcile = null;
                applyRollbackReconciliation(queued);
            }
            com.openwheelracing.network.OWRNetwork.sendToServer(frame);
        }
    }

    private boolean rollbackAutoRewindEnabled() {
        try {
            return (boolean) Class.forName("com.openwheelracing.client.debug.VehicleRollbackClient")
                .getMethod("autoRewindEnabled").invoke(null);
        } catch (ReflectiveOperationException exception) {
            return false;
        }
    }

    public void tickLocalClientMovement(float throttle, float brake, float steering) {
        tickLocalClientMovement(clientCurrentInputSequence + 1, throttle, brake, steering, true);
    }

    private void recordClientPredictionFrame(int sequence, float throttle, float brake, float steering, boolean keyboardSteering, boolean throttleOverride) {
        int index = Math.floorMod(sequence, CLIENT_PREDICTION_HISTORY_SIZE);
        clientPredictionHistory[index] = new ClientPredictionFrame(sequence, throttle, brake, steering, keyboardSteering, throttleOverride, position(), getDeltaMovement(), getYRot(), yawRate, steeringAngle);
        clientPredictionHistoryCount = Math.min(CLIENT_PREDICTION_HISTORY_SIZE, clientPredictionHistoryCount + 1);
    }

    public void applyClientAuthoritativeSnapshot(int ackedInputSequence, Vec3 position, Vec3 deltaMovement, float yaw, double yawRate, double steeringAngle,
            double relaxedFlLatForce, double relaxedFrLatForce, double relaxedRlLatForce, double relaxedRrLatForce,
            double wheelAngularSpeedFl, double wheelAngularSpeedFr, double wheelAngularSpeedRl, double wheelAngularSpeedRr) {
        if (!level().isClientSide()) return;
        if (rollbackClientBridge && !entityData.get(RECOVERING)) return;
        if (entityData.get(RECOVERING)) {
            java.util.Arrays.fill(clientPredictionHistory, null);
            clientPredictionHistoryCount = 0;
            setPos(position.x, position.y, position.z);
            setYRot(yaw);
            setDeltaMovement(Vec3.ZERO);
            for (Entity rider : getPassengers()) positionRider(rider);
            return;
        }
        ClientPredictionFrame matchedFrame = getClientPredictionFrame(ackedInputSequence);
        if (matchedFrame == null) {
            return;
        }
        this.wheelAngularSpeedFl = wheelAngularSpeedFl;
        this.wheelAngularSpeedFr = wheelAngularSpeedFr;
        this.wheelAngularSpeedRl = wheelAngularSpeedRl;
        this.wheelAngularSpeedRr = wheelAngularSpeedRr;
        this.wheelAngularSpeedsInitialized = true;
        if (!clientPredictionDiverged(matchedFrame, position, deltaMovement, yaw, yawRate)) {
            discardClientPredictionThrough(ackedInputSequence);
            return;
        }
        rollbackClientCorrection++;
        ClientPredictionFrame[] replayFrames = clientReplayFramesAfter(ackedInputSequence);
        if (replayFrames.length > CLIENT_MAX_REPLAY_TICKS) {
            discardClientPredictionThrough(ackedInputSequence);
            return;
        }
        Entity passenger = getControllingPassenger();
        float previousYaw = getYRot();
        setPos(position.x, position.y, position.z);
        setDeltaMovement(deltaMovement);
        setYRot(yaw);
        this.yawRate = yawRate;
        this.steeringAngle = steeringAngle;
        this.relaxedFlLatForce = relaxedFlLatForce;
        this.relaxedFrLatForce = relaxedFrLatForce;
        this.relaxedRlLatForce = relaxedRlLatForce;
        this.relaxedRrLatForce = relaxedRrLatForce;
        for (ClientPredictionFrame frame : replayFrames) {
            tickMovement(frame.throttle(), frame.brake(), frame.steering(), frame.keyboardSteering(), false, false, frame.throttleOverride());
            recordClientPredictionFrame(frame.sequence(), frame.throttle(), frame.brake(), frame.steering(), frame.keyboardSteering(), frame.throttleOverride());
        }
        if (passenger != null) {
            positionRider(passenger);
            float yawDelta = getYRot() - previousYaw;
            passenger.setYRot(passenger.getYRot() + yawDelta);
            passenger.setYHeadRot(passenger.getYRot());
            passenger.setYBodyRot(passenger.getYRot());
        }
        clientLastSyncedCarYaw = getYRot();
        discardClientPredictionThrough(ackedInputSequence);
    }

    private ClientPredictionFrame getClientPredictionFrame(int sequence) {
        ClientPredictionFrame frame = clientPredictionHistory[Math.floorMod(sequence, CLIENT_PREDICTION_HISTORY_SIZE)];
        return frame != null && frame.sequence() == sequence ? frame : null;
    }

    private boolean clientPredictionDiverged(ClientPredictionFrame frame, Vec3 authoritativePosition, Vec3 authoritativeDelta, float authoritativeYaw, double authoritativeYawRate) {
        return frame.position().distanceToSqr(authoritativePosition) > CLIENT_RECONCILE_POSITION_EPSILON_SQR
            || frame.deltaMovement().distanceToSqr(authoritativeDelta) > CLIENT_RECONCILE_DELTA_EPSILON_SQR
            || Math.abs(wrapDegrees(frame.yaw() - authoritativeYaw)) > CLIENT_RECONCILE_YAW_EPSILON_DEGREES
            || Math.abs(frame.yawRate() - authoritativeYawRate) > CLIENT_RECONCILE_YAW_RATE_EPSILON;
    }

    private ClientPredictionFrame[] clientReplayFramesAfter(int ackedInputSequence) {
        java.util.ArrayList<ClientPredictionFrame> frames = new java.util.ArrayList<>(Math.min(clientPredictionHistoryCount, CLIENT_MAX_REPLAY_TICKS));
        for (ClientPredictionFrame frame : clientPredictionHistory) {
            if (frame != null && VehiclePhysics.isNewerSequence(frame.sequence(), ackedInputSequence)) {
                frames.add(frame);
            }
        }
        frames.sort(java.util.Comparator.comparingInt(ClientPredictionFrame::sequence));
        return frames.toArray(ClientPredictionFrame[]::new);
    }

    private void discardClientPredictionThrough(int ackedInputSequence) {
        for (int i = 0; i < clientPredictionHistory.length; i++) {
            ClientPredictionFrame frame = clientPredictionHistory[i];
            if (frame != null && !VehiclePhysics.isNewerSequence(frame.sequence(), ackedInputSequence)) {
                clientPredictionHistory[i] = null;
            }
        }
    }

    private static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360.0f;
        if (wrapped >= 180.0f) {
            wrapped -= 360.0f;
        }
        if (wrapped < -180.0f) {
            wrapped += 360.0f;
        }
        return wrapped;
    }

    private record ClientPredictionFrame(int sequence, float throttle, float brake, float steering, boolean keyboardSteering, boolean throttleOverride, Vec3 position, Vec3 deltaMovement, float yaw, double yawRate, double steeringAngle) {
    }

    private void tickMovement(boolean debugMovement) {
        var framedInput = blockRollback.inputForStep();
        if (framedInput != null && getControllingPassenger() instanceof ServerPlayer) {
            // Shift commands own the live gearbox. A delayed frame may describe an older gear.
            tickMovement(framedInput.throttle(), framedInput.brake(), framedInput.steering(),
                framedInput.keyboard(), false, debugMovement, framedInput.throttleOverride());
            return;
        }
        double throttle = inputThrottle;
        double steering = inputSteering;
        double brake = inputBrake;
        if (getControllingPassenger() == null) {
            if (autonomousControlEnabled && basicAiIdentity != null) {
                tickMovement(autonomousThrottle, autonomousBrake, autonomousSteering, false, false, debugMovement, false);
                return;
            }
            ersLiftConfirmTicks = 0;
            ersLiftAndCoastPowerWatts = 0.0;
            ersLiftAndCoastArmed = false;
            tickPassiveMovement(debugMovement);
            return;
        }
        if (autonomousControlEnabled) {
            setAutonomousControlEnabled(false);
        }
        tickMovement(throttle, brake, steering, inputUsesKeyboardSteeringTuning, inputProvidesSteeringAngle, debugMovement, inputThrottleOverride);
    }

    private void tickPassiveMovement(boolean debugMovement) {
        entityData.set(ENGINE_SOUND_POWER, 0.0f);
        effectiveThrottle = effectiveBrake = 0.0;
        Vec3 requestedMovement = getDeltaMovement();
        SurfaceProfile surface = getCurrentSurface();
        double drag = onGround() ? Math.min(PASSIVE_GROUND_DRAG, surface.drag) : PASSIVE_AIR_DRAG;
        Vec3 delta = new Vec3(requestedMovement.x * drag, onGround() ? 0.0 : requestedMovement.y - 0.04, requestedMovement.z * drag);
        if (delta.horizontalDistanceSqr() < 1.0E-5) {
            delta = new Vec3(0.0, delta.y, 0.0);
            resetTyreRelaxation();
        }
        yawRate *= PASSIVE_YAW_DAMPING;
        steeringAngle *= 0.65;
        if (Math.abs(yawRate) < 0.01) {
            yawRate = 0.0;
        }
        setYRot(getYRot() + (float) Math.toDegrees(yawRate * PHYSICS_DT));
        delta = clampHorizontalMovement(delta, MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK);

        setDeltaMovement(delta);
        blockImpactIncoming = delta;
        Vec3 beforeMove = position();
        lastTerrainPositionCorrectionY = 0.0;
        Vec3 actualMovement = moveWithPreemptiveClimb(delta);
        double groundSnapDelta = snapToNearbyGround(delta, actualMovement);
        if (groundSnapDelta < 0.0) {
            actualMovement = actualMovement.add(0.0, groundSnapDelta, 0.0);
        }
        lastClimbDelta = actualMovement.y;
        lastGroundSnapDelta = groundSnapDelta;
        double carriedVerticalMovement = VehiclePhysics.carriedVerticalMovement(
            delta.y, actualMovement.y, onGround(), maxUpStep());
        actualMovement = clampHorizontalMovement(actualMovement, MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK);
        setDeltaMovement(new Vec3(actualMovement.x, carriedVerticalMovement, actualMovement.z));
        handleEntityImpacts(beforeMove, actualMovement);

        entityData.set(SPEED, (float)(actualMovement.horizontalDistance() * 72.0));
        int gear = getGear();
        boolean dynamicDrive = !isSafetyCar() && VehiclePhysicsPresetState.current(level()).isDynamic() && gear > NEUTRAL_GEAR;
        double roadSpeed = actualMovement.dot(Vec3.directionFromRotation(0.0f, getYRot()));
        // Passive movement does not integrate wheel rotation. Follow the road rather than stale wheelspin.
        double coastDrivelineSpeed = dynamicDrive ? Math.max(0.0, roadSpeed)
            : isSafetyCar() ? drivelineSpeedBlocksPerTick(roadSpeed * 20.0, actualMovement.horizontalDistance(), gear == REVERSE_GEAR)
            : rearDrivelineSpeedBlocksPerTick(actualMovement.horizontalDistance());
        entityData.set(RPM, updateEngineRpm(
            coastDrivelineSpeed, gear, gearTopSpeed(gear, setup), 0.0, false, false, false, dynamicDrive));
        entityData.set(TYRE_SLIP, 0.0f);
        entityData.set(TYRE_SCRUB_SPEED_FL, 0.0f);
        entityData.set(TYRE_SCRUB_SPEED_FR, 0.0f);
        entityData.set(TYRE_SCRUB_SPEED_RL, 0.0f);
        entityData.set(TYRE_SCRUB_SPEED_RR, 0.0f);
        if ((tickCount + getId()) % 20 == 0 && usesTyreCondition() && hasTyres()
                && VehiclePhysicsPresetState.current(level()) == VehiclePhysicsPreset.ERA) {
            coolPassiveEraTyres(actualMovement.horizontalDistance() * 20.0, surface.coolingMult);
        }
        previousHorizontalSpeed = requestedMovement.horizontalDistance();
    }

    private void coolPassiveEraTyres(double speed, double surfaceCooling) {
        double ambient = clamp(currentTrackAmbientTemperatureC(), 0.0, 60.0);
        var fl = EraTyreThermals.step(tyreTemperatureFlC, tyreCarcassTemperatureFlC, tyreSlipExposureFl,
            0.0, 0.0, speed, surfaceCooling, 1.0, ambient, 0.0, 0.0, 1.0, false, true);
        var fr = EraTyreThermals.step(tyreTemperatureFrC, tyreCarcassTemperatureFrC, tyreSlipExposureFr,
            0.0, 0.0, speed, surfaceCooling, 1.0, ambient, 0.0, 0.0, 1.0, false, true);
        var rl = EraTyreThermals.step(tyreTemperatureRlC, tyreCarcassTemperatureRlC, tyreSlipExposureRl,
            0.0, 0.0, speed, surfaceCooling, 1.0, ambient, 0.0, 0.0, 1.0, false, false);
        var rr = EraTyreThermals.step(tyreTemperatureRrC, tyreCarcassTemperatureRrC, tyreSlipExposureRr,
            0.0, 0.0, speed, surfaceCooling, 1.0, ambient, 0.0, 0.0, 1.0, false, false);
        tyreTemperatureFlC = fl.surfaceTemperatureC();
        tyreTemperatureFrC = fr.surfaceTemperatureC();
        tyreTemperatureRlC = rl.surfaceTemperatureC();
        tyreTemperatureRrC = rr.surfaceTemperatureC();
        tyreCarcassTemperatureFlC = fl.carcassTemperatureC();
        tyreCarcassTemperatureFrC = fr.carcassTemperatureC();
        tyreCarcassTemperatureRlC = rl.carcassTemperatureC();
        tyreCarcassTemperatureRrC = rr.carcassTemperatureC();
        tyreSlipExposureFl = fl.slipExposure();
        tyreSlipExposureFr = fr.slipExposure();
        tyreSlipExposureRl = rl.slipExposure();
        tyreSlipExposureRr = rr.slipExposure();
        syncTyreTemperature();
    }

    private boolean usesCustomKeyboardAssist() {
        if (level().isClientSide() || rollbackReplay) return localCustomKeyboardAssist;
        return getControllingPassenger() instanceof ServerPlayer player
            && com.openwheelracing.network.TechnicalRulesNetwork.customAssist(player.getUUID());
    }

    public void setLocalCustomKeyboardAssist(boolean enabled) {
        localCustomKeyboardAssist = enabled;
    }

    public double getLocalChassisSlipAngle() {
        Vec3 velocity = getDeltaMovement();
        if (velocity.horizontalDistanceSqr() < 0.05 * 0.05) return 0.0;
        Vec3 forward = Vec3.directionFromRotation(0.0f, getYRot());
        Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
        return Math.atan2(velocity.dot(right), velocity.dot(forward));
    }

    private void tickMovement(double throttle, double brake, double steering, boolean keyboardSteering,
                              boolean steeringAngleProvided, boolean debugMovement, boolean throttleOverride) {
        effectiveControlTelemetry.reset();
        effectiveThrottle = effectiveBrake = 0.0;
        double pedalThrottle = throttle;
        double pedalBrake = brake;
        boolean recordPhysics = isPhysicsTelemetryActive() && !rollbackReplay
            && (!level().isClientSide() || clientPhysicsTelemetryTick);
        if (recordPhysics) java.util.Arrays.fill(thermalTelemetrySamples, null);

        pendingCarContact = null;
        reportedCarContact = false;
        carContactIncoming = Vec3.ZERO;
        carContactYawRate = 0;
        VehicleProfile profile = vehicleProfile();
        boolean safetyCar = isSafetyCar();
        boolean custom = usesCustomKeyboardAssist();
        keyboardSteering &= !custom;
        throttleOverride &= !custom;
        boolean tractionControl = !custom && isTractionControlEnabled();
        // The safety car uses its own tune on the bounded solver in every race-car preset.
        VehiclePhysicsPreset physicsPreset = safetyCar ? VehiclePhysicsPreset.CLASSIC : VehiclePhysicsPresetState.current(level());
        boolean dynamicPhysics = physicsPreset.isDynamic();
        boolean eraBalance = physicsPreset == VehiclePhysicsPreset.ERA;
        ErsDeploymentProfile.RdPhysicsModifiers rdPhys = activeErsProfile != null ? activeErsProfile.rdPhysics() : ErsDeploymentProfile.RdPhysicsModifiers.NEUTRAL;
        double carMassKg = Math.max(450.0, (profile.massKg() + rdPhys.massDeltaKg()) * entityData.get(BOP_WEIGHT_MULTIPLIER));
        double wheelbase = profile.wheelbase();
        double trackWidth = profile.trackWidth();
        double halfTrackWidth = trackWidth * 0.5;
        double frontStaticWeight = profile.frontStaticWeight();
        double rearStaticWeight = 1.0 - frontStaticWeight;
        double frontAxleDistance = wheelbase * rearStaticWeight;
        double rearAxleDistance = wheelbase * frontStaticWeight;
        boolean useRdSpec = rdPhys.hasRdSpec();
        double chassisScalar = useRdSpec ? 1.0 : hardwareFactor(Slot.CHASSIS);
        double yawInertia = profile.yawInertia() * entityData.get(BOP_WEIGHT_MULTIPLIER) * chassisScalar * rdPhys.yawInertiaMult();
        double wake = eraBalance ? slipstreamStrength() : 0.0;
        slipstreamCoolingMultiplier = SlipstreamPhysics.coolingMultiplier(wake);
        int wingBits = entityData.get(WING_HARDWARE_TUNING);
        double fwFactor = useRdSpec ? 1.0 : CarHardware.wingFactor(wingBits, Slot.FRONT_WING);
        double rwFactor = useRdSpec ? 1.0 : CarHardware.wingFactor(wingBits, Slot.REAR_WING);
        double hwAeroDownforce = 1.0 + (fwFactor - 1.0) * 0.45 + (rwFactor - 1.0) * 0.55;
        double hwAeroDrag = 1.0 - (fwFactor - 1.0) * 0.15 - (rwFactor - 1.0) * 0.25;
        double dragArea = profile.dragArea() * SlipstreamPhysics.dragMultiplier(wake) * hwAeroDrag * rdPhys.dragMult();
        double downforceArea = profile.downforceArea() * physicsPreset.downforceMultiplier()
            * SlipstreamPhysics.downforceMultiplier(wake) * hwAeroDownforce * rdPhys.downforceMult();
        double maxBrakeForce = profile.maxBrakeForce() * rdPhys.brakeForceMult();
        double tyreGripMultiplier = physicsPreset.tyreGripMultiplier();
        double asphaltMuLateral = profile.asphaltMuLateral() * tyreGripMultiplier;
        double asphaltMuLongitudinal = profile.asphaltMuLongitudinal() * tyreGripMultiplier;
        double lowSpeedSteerAngle = profile.lowSpeedSteerAngle();
        double highSpeedSteerAngle = profile.highSpeedSteerAngle();
        double frontAeroBalance = clamp(profile.frontAeroBalance() + rdPhys.aeroBalanceShift(), 0.25, 0.75);
        boolean activeAbs = !custom && (keyboardSteering || safetyCar || eraBalance) && isAbsEnabled();
        boolean safetyCarServiceAbs = safetyCar && activeAbs && brake > 0.0;
        double brakeFrontBias = safetyCar ? profile.brakeFrontBias() : setup.brakeFrontBias();
        double brakeBiasTrim = hasActiveElectronics() ? entityData.get(COCKPIT_BRAKE_BIAS_TRIM) / 100.0 : 0.0;
        double brakePressure = hasActiveElectronics() ? entityData.get(COCKPIT_BRAKE_PRESSURE) / 100.0 : 1.0;
        double steeringRatio = hasActiveElectronics() ? entityData.get(COCKPIT_STEERING_RATIO) / 100.0 : 1.0;
        double tyreRelaxationScale = safetyCar ? 0.5 : 1.0;

        Vec3 delta = getDeltaMovement();
        double horizontalSpeed = Math.sqrt(delta.x * delta.x + delta.z * delta.z);

        if (brake > 0.0 && isDrsActive()) {
            setDrsActive(false);
        }

        double frontDamage = getFrontEndDamagePercent();
        double rearDamage = getRearEndDamagePercent();
        double chassisDamage = getChassisDamagePercent();
        double engineDamage = getEngineDamagePercent();
        double flWheelDamage = getFrontLeftWheelDamagePercent();
        double frWheelDamage = getFrontRightWheelDamagePercent();
        double rlWheelDamage = getRearLeftWheelDamagePercent();
        double rrWheelDamage = getRearRightWheelDamagePercent();
        double damageFactor = CarComponentDamage.chassisPowerMultiplier(chassisDamage)
            * CarComponentDamage.enginePowerMultiplier(engineDamage);
        double flTyreWearFactor = EraTyreThermals.treadWearGripFactor(getTyreWearFlPercent());
        double frTyreWearFactor = EraTyreThermals.treadWearGripFactor(getTyreWearFrPercent());
        double rlTyreWearFactor = EraTyreThermals.treadWearGripFactor(getTyreWearRlPercent());
        double rrTyreWearFactor = EraTyreThermals.treadWearGripFactor(getTyreWearRrPercent());
        double averageTyreWear = (getTyreWearFlPercent() + getTyreWearFrPercent() + getTyreWearRlPercent() + getTyreWearRrPercent()) * 0.25;
        double frontGripDamageFactor = Math.max(0.55, 1.0 - (frontDamage / 100.0) * FRONT_DAMAGE_GRIP_LOSS);
        double rearGripDamageFactor = Math.max(0.58, 1.0 - (rearDamage / 100.0) * REAR_DAMAGE_GRIP_LOSS);
        double flGripDamageFactor = Math.max(0.48, frontGripDamageFactor * CarComponentDamage.wheelGripMultiplier(flWheelDamage));
        double frGripDamageFactor = Math.max(0.48, frontGripDamageFactor * CarComponentDamage.wheelGripMultiplier(frWheelDamage));
        double rlGripDamageFactor = Math.max(0.50, rearGripDamageFactor * CarComponentDamage.wheelGripMultiplier(rlWheelDamage));
        double rrGripDamageFactor = Math.max(0.50, rearGripDamageFactor * CarComponentDamage.wheelGripMultiplier(rrWheelDamage));
        double flBrakeDamageFactor = Math.max(0.40, CarComponentDamage.wheelGripMultiplier(flWheelDamage));
        double frBrakeDamageFactor = Math.max(0.40, CarComponentDamage.wheelGripMultiplier(frWheelDamage));
        double rlBrakeDamageFactor = Math.max(0.40, CarComponentDamage.wheelGripMultiplier(rlWheelDamage));
        double rrBrakeDamageFactor = Math.max(0.40, CarComponentDamage.wheelGripMultiplier(rrWheelDamage));
        double frontAeroDamageFactor = Math.max(0.45, CarComponentDamage.frontWingAeroMultiplier(frontDamage));
        double rearAeroDamageFactor = Math.max(0.48, CarComponentDamage.rearWingAeroMultiplier(rearDamage));
        double componentDragFactor = CarComponentDamage.chassisDragMultiplier(chassisDamage)
            + CarComponentDamage.wheelDragPenalty(flWheelDamage)
            + CarComponentDamage.wheelDragPenalty(frWheelDamage)
            + CarComponentDamage.wheelDragPenalty(rlWheelDamage)
            + CarComponentDamage.wheelDragPenalty(rrWheelDamage);
        int gear = clampGear(getGear());
        if (gear != getGear()) {
            entityData.set(GEAR, gear);
        }
        double gearTopSpeed = gearTopSpeed(gear, setup);
        SurfaceProfile surface = getCurrentSurface();
        PhysicsTelemetryLogger.SurfaceSample surfaceSample = null;
        if (recordPhysics) {
            BlockPos surfacePos = referenceSurfacePos(position());
            BlockState surfaceState = level().getBlockState(surfacePos);
            surfaceSample = new PhysicsTelemetryLogger.SurfaceSample(surface.name(),
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(surfaceState.getBlock()).toString(),
                Block.getId(surfaceState), surfacePos.getX(), surfacePos.getY(), surfacePos.getZ(),
                level().hasChunkAt(surfacePos));
        }
        double pitSpeedLimit = surface == SurfaceProfile.PIT_LANE ? VehiclePhysics.PIT_SPEED_LIMIT_BLOCKS_PER_TICK : Double.MAX_VALUE;

        Vec3 forward = Vec3.directionFromRotation(0.0f, getYRot());
        Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
        double velocityLong = (delta.x * forward.x + delta.z * forward.z) * 20.0;
        double velocityLat = (delta.x * right.x + delta.z * right.z) * 20.0;
        double speedMetersPerSecond = Math.sqrt(velocityLong * velocityLong + velocityLat * velocityLat);
        boolean overrideActive = !safetyCar && !dynamicPhysics && throttleOverride
            && throttle > 0.0 && gear > NEUTRAL_GEAR && onGround();
        double steeringDemand = custom ? Math.signum(steering) : steeringAngleProvided
            ? steering / Math.max(Math.toRadians(0.25), lowSpeedSteerAngle)
            : steering;
        if (keyboardSteering && hasActiveElectronics()) {
            double frontSlip = Math.abs(debugFlSlipAngle) >= Math.abs(debugFrSlipAngle) ? debugFlSlipAngle : debugFrSlipAngle;
            double rearSlip = Math.abs(debugRlSlipAngle) >= Math.abs(debugRrSlipAngle) ? debugRlSlipAngle : debugRrSlipAngle;
            VehiclePhysics.KeyboardStabilityInputs stabilityInputs = VehiclePhysics.keyboardStabilityInputs(
                throttle, brake, steeringDemand, speedMetersPerSecond,
                frontSlip / tyreGripMultiplier, rearSlip / tyreGripMultiplier,
                brakeFrontBias, keyboardStabilityAssistStrength);
            if (!overrideActive) {
                throttle = stabilityInputs.throttle();
            }
            brake = stabilityInputs.brake();
            brakeFrontBias = stabilityInputs.frontBrakeBias();
        }
        double brakePressureInput = brake * brakePressure;
        boolean canApplyDrive = gear != NEUTRAL_GEAR && throttle > 0.0;
        boolean launchClutch = throttle > 0.0 && (gear == 1 || gear == REVERSE_GEAR) && horizontalSpeed < LAUNCH_CLUTCH_SPEED;
        boolean clutchReleasing = clutchReleaseTicks > 0 && gear > NEUTRAL_GEAR;
        boolean reverseGear = gear == REVERSE_GEAR;
        double driveDirection = Integer.signum(gear);
        boolean clutchOpposesTravel = velocityLong * driveDirection < 0.0;
        PedalProfile brakeProfile = eraBalance ? new PedalProfile(entityData.get(ERA_BRAKE_PROFILE)) : PedalProfile.FACTORY;
        PedalProfile throttleProfile = eraBalance ? new PedalProfile(entityData.get(ERA_THROTTLE_PROFILE)) : PedalProfile.FACTORY;
        boolean burnout = overrideActive && gear == 1 && brake >= 0.35 && speedMetersPerSecond < 1.5;
        boolean drivenSlipMode = overrideActive || (!custom && eraBalance && gear > NEUTRAL_GEAR && onGround()
            && !tractionControl
            && throttleProfile.fractionAt(speedMetersPerSecond * 3.6) > 1.0);
        boolean recoverWheelspin = recoveringDrivenWheelspin && wheelAngularSpeedsInitialized
            && !drivenSlipMode && !dynamicPhysics && !reverseGear && !clutchOpposesTravel;
        double rearSpinEnergyBefore = recoverWheelspin ? rearWheelRotationalEnergy() : 0.0;
        boolean dynamicDrive = (dynamicPhysics || drivenSlipMode || recoverWheelspin) && gear > NEUTRAL_GEAR;
        boolean forwardClutchSlipping = launchClutch || clutchReleasing;
        boolean useDrivenAxleSpeed = eraBalance || dynamicDrive;
        double drivelineSpeed = useDrivenAxleSpeed
            ? drivenAxleSpeedInGear(velocityLong, reverseGear) / 20.0
            : drivelineSpeedBlocksPerTick(velocityLong, horizontalSpeed, reverseGear);
        double estimatedRpm = wheelRpm(drivelineSpeed, gearTopSpeed, profile);
        double backdrivenRpm = dynamicDrive
            ? VehiclePhysics.dynamicBackdrivenRpm(estimatedRpm,
                wheelRpm(Math.max(0.0, velocityLong) / 20.0, gearTopSpeed, profile), forwardClutchSlipping)
            : estimatedRpm;
        if (!rollbackReplay && !level().isClientSide() && backdrivenRpm > profile.hardLimitRpm()) {
            addComponentDamage(CarDamageComponent.ENGINE, ENGINE_OVERLOAD_DAMAGE_PER_TICK * 5.0f);
        }
        int engineRpm = updateEngineRpm(
            drivelineSpeed, gear, gearTopSpeed, throttle, launchClutch, clutchReleasing, clutchOpposesTravel, dynamicDrive);
        // BoP power is an ICE restriction/boost only. ERS is calculated independently below
        // so its deployment and harvest remain at the normal race-control limits.
        double icePowerWatts = combustionPowerWatts(engineRpm) * profile.powerMultiplier() * setup.powerMultiplier() * setup.accelerationMultiplier() * damageFactor * entityData.get(BOP_POWER_MULTIPLIER);
        double requestedIcePowerWatts = throttle > 0.0 && gear > NEUTRAL_GEAR ? icePowerWatts * throttle : 0.0;
        double tyreSlip = 0.0;

        // Wheel surface grip is position/heading-dependent only — identical every substep.
        // Query once here rather than 4x inside the loop.
        Vec3 flContact = position().add(right.scale(-halfTrackWidth)).add(forward.scale(frontAxleDistance));
        Vec3 frContact = position().add(right.scale(halfTrackWidth)).add(forward.scale(frontAxleDistance));
        Vec3 rlContact = position().add(right.scale(-halfTrackWidth)).add(forward.scale(-rearAxleDistance));
        Vec3 rrContact = position().add(right.scale(halfTrackWidth)).add(forward.scale(-rearAxleDistance));
        com.openwheelracing.content.block.TrackMoisture flMoisture = getMoistureAt(flContact);
        com.openwheelracing.content.block.TrackMoisture frMoisture = getMoistureAt(frContact);
        com.openwheelracing.content.block.TrackMoisture rlMoisture = getMoistureAt(rlContact);
        com.openwheelracing.content.block.TrackMoisture rrMoisture = getMoistureAt(rrContact);
        double wetSpeedKmh = speedMetersPerSecond * 3.6;
        double hydroLockup = brake * (activeAbs ? 0.25 : 1.0);
        double flHydro = WetTyrePhysics.hydroplaningSeverity(getTyreType(), flMoisture, wetSpeedKmh, hydroLockup);
        double frHydro = WetTyrePhysics.hydroplaningSeverity(getTyreType(), frMoisture, wetSpeedKmh, hydroLockup);
        double rlHydro = WetTyrePhysics.hydroplaningSeverity(getTyreType(), rlMoisture, wetSpeedKmh, hydroLockup);
        double rrHydro = WetTyrePhysics.hydroplaningSeverity(getTyreType(), rrMoisture, wetSpeedKmh, hydroLockup);
        double flSurfaceGrip = getSurfaceAt(flContact).grip * WetTyrePhysics.wetGrip(getTyreType(), flMoisture);
        double frSurfaceGrip = getSurfaceAt(frContact).grip * WetTyrePhysics.wetGrip(getTyreType(), frMoisture);
        double rlSurfaceGrip = getSurfaceAt(rlContact).grip * WetTyrePhysics.wetGrip(getTyreType(), rlMoisture);
        double rrSurfaceGrip = getSurfaceAt(rrContact).grip * WetTyrePhysics.wetGrip(getTyreType(), rrMoisture);

        long pressure = entityData.get(TRACK_TYRE_PRESSURE);
        double trackFrontLateralGrip = TyrePressure.lateralGrip(pressure, true);
        double trackRearLateralGrip = TyrePressure.lateralGrip(pressure, false);
        double frontPressureResistance = (TyrePressure.rollingResistance(pressure, 0)
            + TyrePressure.rollingResistance(pressure, 1)) * 0.5;
        double rearPressureResistance = (TyrePressure.rollingResistance(pressure, 2)
            + TyrePressure.rollingResistance(pressure, 3)) * 0.5;
        double flTyreMuCoefficient = tyreMuAt(tyreTemperatureFlC, tyreCarcassTemperatureFlC, eraBalance, 0)
            * TyrePressure.grip(pressure, 0);
        double frTyreMuCoefficient = tyreMuAt(tyreTemperatureFrC, tyreCarcassTemperatureFrC, eraBalance, 1)
            * TyrePressure.grip(pressure, 1);
        double rlTyreMuCoefficient = tyreMuAt(tyreTemperatureRlC, tyreCarcassTemperatureRlC, eraBalance, 2)
            * TyrePressure.grip(pressure, 2);
        double rrTyreMuCoefficient = tyreMuAt(tyreTemperatureRrC, tyreCarcassTemperatureRrC, eraBalance, 3)
            * TyrePressure.grip(pressure, 3);
        double steerInput = Math.abs(steeringDemand) > STEERING_DEADZONE ? steeringDemand : 0.0;
        double speedRatio = speedMetersPerSecond / STEERING_SPEED_SCALE;
        double speedSteerT = square(speedRatio) / (1.0 + square(speedRatio));
        double offGripRelief = frontSteeringOffGripRelief;
        double speedCurveMultiplier = keyboardSteering ? keyboardSpeedResponseCurve : 1.0;
        double lowLockGain = keyboardSteering ? keyboardLowSpeedSteeringGain : 1.0;
        double highLockGain = keyboardSteering ? keyboardHighSpeedSteeringGain : 1.0;
        long steeringProfile = !custom && eraBalance && hasActiveElectronics() && !steeringAngleProvided
            ? entityData.get(ERA_STEERING_PROFILE) : 0L;
        double steeringLock;
        if (steeringProfile != 0L) {
            steeringLock = Math.toRadians(new SteeringProfile(steeringProfile).degreesAt(speedMetersPerSecond * 3.6));
        } else {
            double keyboardSpeedSteeringLock = VehiclePhysics.keyboardSpeedSteeringLock(
                speedMetersPerSecond, lowSpeedSteerAngle, highSpeedSteerAngle,
                lowLockGain, highLockGain, speedCurveMultiplier,
                STEERING_SPEED_SCALE, STEERING_HIGH_SPEED_CURVE_POWER)
                * (1.0 + offGripRelief * STEERING_OFF_GRIP_LOCK_BONUS);
            steeringLock = VehiclePhysics.steeringLockForInputSource(
                keyboardSteering || safetyCar, lowSpeedSteerAngle, keyboardSpeedSteeringLock);
            if (keyboardSteering || safetyCar) {
                double estimatedDownforce = 0.5 * AIR_DENSITY * downforceArea * setup.clACoefficient()
                    * speedMetersPerSecond * speedMetersPerSecond * (isDrsActive() ? DRS_DOWNFORCE_FACTOR : 1.0);
                double damagedDownforce = estimatedDownforce
                    * (frontAeroBalance * frontAeroDamageFactor + (1.0 - frontAeroBalance) * rearAeroDamageFactor);
                double temperatureGrip = (flTyreMuCoefficient + frTyreMuCoefficient
                    + rlTyreMuCoefficient + rrTyreMuCoefficient) * 0.25;
                double steeringSurfaceGrip = (flSurfaceGrip + frSurfaceGrip) * 0.5;
                double gripSteeringLimit = VehiclePhysics.keyboardGripSteeringLimit(
                    speedMetersPerSecond, wheelbase, carMassKg, GRAVITY, damagedDownforce,
                    asphaltMuLateral, steeringSurfaceGrip * temperatureGrip);
                steeringLock = Math.min(steeringLock, gripSteeringLimit);
            }
        }
        if (eraBalance && !custom && !safetyCar && steeringProfile == 0L && !steeringAngleProvided) {
            steeringLock = Math.min(lowSpeedSteerAngle,
                steeringLock * SteeringProfile.factoryAngleMultiplier(speedMetersPerSecond * 3.6));
        }
        steeringLock /= steeringRatio;
        double counterSteerRecovery = keyboardSteering || safetyCar
            ? VehiclePhysics.counterSteerRecoveryBlend(steerInput, yawRate)
            : 0.0;
        double recoveryLock = Math.min(lowSpeedSteerAngle, COUNTER_STEER_RECOVERY_LOCK);
        steeringLock += (Math.max(steeringLock, recoveryLock) - steeringLock) * counterSteerRecovery;
        double lowRackRate = LOW_SPEED_STEERING_RACK_RATE * (keyboardSteering ? keyboardLowSpeedSteeringRate : 1.0);
        double highRackRate = HIGH_SPEED_STEERING_RACK_RATE * (keyboardSteering ? keyboardHighSpeedSteeringRate : 1.0);
        double rackRate = (lowRackRate + (highRackRate - lowRackRate) * speedSteerT)
            * (1.0 + offGripRelief * STEERING_OFF_GRIP_RATE_BONUS);
        rackRate += (Math.max(rackRate, COUNTER_STEER_RECOVERY_RATE) - rackRate) * counterSteerRecovery;
        double lowCenteringRate = LOW_SPEED_STEERING_CENTERING_RATE * (keyboardSteering ? keyboardLowSpeedCenteringRate : 1.0);
        double highCenteringRate = HIGH_SPEED_STEERING_CENTERING_RATE * (keyboardSteering ? keyboardHighSpeedCenteringRate : 1.0);
        double centeringRate = lowCenteringRate + (highCenteringRate - lowCenteringRate) * speedSteerT;
        double previousSteeringAngle = steeringAngle;
        if (custom) {
            steeringAngle = steerInput * lowSpeedSteerAngle;
        } else if (steeringAngleProvided) {
            steeringAngle = VehiclePhysics.clampSteeringAngleCommand(steering, lowSpeedSteerAngle);
        } else {
            double targetSteeringAngle = steerInput * steeringLock;
            if (steeringRatio != 1.0 || steeringProfile != 0L) {
                targetSteeringAngle = VehiclePhysics.clampSteeringAngleCommand(targetSteeringAngle, lowSpeedSteerAngle);
            }
            boolean brakingSteering = !safetyCar && brake > 0.0 && speedMetersPerSecond > 8.0;
            double release = brakingSteering
                ? Math.min(0.18, brake * STEERING_TRAIL_BRAKE_RELEASE * Math.min(1.0, speedMetersPerSecond / 35.0))
                : 0.0;
            double trailBlend = eraBalance && brakingSteering
                ? VehiclePhysics.trailBrakeSteeringBlend(brake, entityData.get(ERA_TRAIL_BRAKING) / 100.0) : 0.0;
            if (Math.abs(targetSteeringAngle) > SLIP_ANGLE_DEADBAND && targetSteeringAngle * yawRate >= 0.0) {
                targetSteeringAngle *= 1.0 - release * trailBlend;
            }
            double steeringError = targetSteeringAngle - steeringAngle;
            boolean centering = Math.abs(targetSteeringAngle) < Math.abs(steeringAngle) && Math.signum(targetSteeringAngle) != Math.signum(steeringError);
            // Steering hardware & R&D precision sharpen countersteer/centering recovery without making high-speed turn-in twitchy.
            double steeringScalar = useRdSpec ? 1.0 : hardwareFactor(Slot.STEERING);
            double steeringPrecisionFactor = steeringScalar * rdPhys.countersteerCenteringMult();
            double steeringRate = centering ? centeringRate * steeringPrecisionFactor : rackRate;
            steeringAngle = VehiclePhysics.advanceSteeringAngle(steeringAngle, targetSteeringAngle,
                steeringRate * profile.steeringResponseMultiplier(), steeringLock, PHYSICS_DT);
            if (safetyCar && steerInput == 0.0 && Math.abs(steeringAngle) < SLIP_ANGLE_DEADBAND) {
                steeringAngle = 0.0;
            }
            if (brakingSteering && Math.abs(steeringAngle) > SLIP_ANGLE_DEADBAND && steeringAngle * yawRate >= 0.0) {
                steeringAngle *= 1.0 - release * (1.0 - trailBlend);
            }
        }
        boolean steeringReleased = steerInput == 0.0 && Math.abs(steeringAngle) < SLIP_ANGLE_DEADBAND;
        double flSweepHeatFraction = 0.0;
        double frSweepHeatFraction = 0.0;
        if (eraBalance && onGround() && getTyreType() == com.openwheelracing.content.car.TyreType.SLICK) {
            double steeringRate = (steeringAngle - previousSteeringAngle) / PHYSICS_DT;
            double workingMin = EraSlickCompound.forIndex(getTyreCompound()).workingMin();
            double steeringScalar = useRdSpec ? 1.0 : hardwareFactor(Slot.STEERING);
            double scrubScale = Math.clamp((1.0 - (steeringScalar - 1.0) * 0.6) * rdPhys.steeringScrubHeatMult(), 0.72, 1.20);
            flSweepHeatFraction = EraTyreThermals.steeringSweepHeatFraction(steeringRate, tyreTemperatureFlC, workingMin) * scrubScale;
            frSweepHeatFraction = EraTyreThermals.steeringSweepHeatFraction(steeringRate, tyreTemperatureFrC, workingMin) * scrubScale;
        }

        if (custom) {
            ersLiftConfirmTicks = 0;
            ersLiftAndCoastPowerWatts = 0.0;
            ersLiftAndCoastArmed = false;
        }
        boolean liftInputConfirmedThisTick = !custom && updateLiftAndCoastConfirmation(throttle, brake);
        double previousBodySideslip = eraBalance
            ? Math.atan2(Math.abs(debugVelocityLat), Math.abs(debugVelocityLong)) : 0.0;
        double previousKineticEnergy = 0.5 * carMassKg * (velocityLong * velocityLong + velocityLat * velocityLat) + 0.5 * yawInertia * yawRate * yawRate;
        double yawDelta = 0.0;
        double driveWorkJoules = 0.0;
        double requestedIceDriveEnergyJoules = 0.0;
        double actualPositiveDriveEnergyJoules = 0.0;
        double requestedPositiveErsEnergyJoules = 0.0;
        double requestedNegativeErsEnergyJoules = 0.0;
        double subDt = PHYSICS_DT / PHYSICS_SUBSTEPS;
        boolean settleSafetyCarYaw = safetyCar && steeringReleased;
        double safetyCarYawRetention = Math.exp(-SAFETY_CAR_CENTERED_YAW_DAMPING_PER_SECOND * subDt);
        double substepLateralAccelerationEstimate = 0.0;
        double finalFlLatForce = 0.0;
        double finalFrLatForce = 0.0;
        double finalRlLatForce = 0.0;
        double finalRrLatForce = 0.0;
        double finalFlLongForce = 0.0;
        double finalFrLongForce = 0.0;
        double finalRlLongForce = 0.0;
        double finalRrLongForce = 0.0;
        double finalFlLoad = 0.0;
        double finalFrLoad = 0.0;
        double finalRlLoad = 0.0;
        double finalRrLoad = 0.0;
        double finalFlDemand = 0.0;
        double finalFrDemand = 0.0;
        double finalRlDemand = 0.0;
        double finalRrDemand = 0.0;
        double finalFlSlipAngle = 0.0;
        double finalFrSlipAngle = 0.0;
        double finalRlSlipAngle = 0.0;
        double finalRrSlipAngle = 0.0;
        double finalFlMuLong = 0.0;
        double finalFrMuLong = 0.0;
        double finalRlMuLong = 0.0;
        double finalRrMuLong = 0.0;
        double finalFlMuLat = 0.0;
        double finalFrMuLat = 0.0;
        double finalRlMuLat = 0.0;
        double finalRrMuLat = 0.0;
        double finalFlLongLimit = 0.0;
        double finalFrLongLimit = 0.0;
        double finalRlLongLimit = 0.0;
        double finalRrLongLimit = 0.0;
        double finalFlLatLimit = 0.0;
        double finalFrLatLimit = 0.0;
        double finalRlLatLimit = 0.0;
        double finalRrLatLimit = 0.0;
        double finalRawFlLongRequest = 0.0;
        double finalRawFrLongRequest = 0.0;
        double finalRawRlLongRequest = 0.0;
        double finalRawRrLongRequest = 0.0;
        double finalFlLongRequest = 0.0;
        double finalFrLongRequest = 0.0;
        double finalRlLongRequest = 0.0;
        double finalRrLongRequest = 0.0;
        double finalBrakeDirection = 0.0;
        double finalLongitudinalLoadTransfer = 0.0;
        double finalFrontYawMoment = 0.0;
        double finalRearYawMoment = 0.0;
        double finalDownforce = 0.0;
        double finalDragForce = 0.0;
        double finalFrontSaturation = 0.0;
        double finalRearSaturation = 0.0;
        double finalFlScrubSpeed = 0.0;
        double totalFlScrubPower = 0.0;
        double totalFlSweepWork = 0.0;
        double totalFrSweepWork = 0.0;
        double totalFlLateralWork = 0.0;
        double totalFlBrakeHeat = 0.0;
        double finalFrScrubSpeed = 0.0;
        double totalFrScrubPower = 0.0;
        double totalFrLateralWork = 0.0;
        double totalFrBrakeHeat = 0.0;
        double finalRlScrubSpeed = 0.0;
        double totalRlScrubPower = 0.0;
        double totalRlLateralWork = 0.0;
        double totalRlBrakeHeat = 0.0;
        double finalRrScrubSpeed = 0.0;
        double totalRrScrubPower = 0.0;
        double totalRrLateralWork = 0.0;
        double totalRrBrakeHeat = 0.0;
        double cdACoefficient = setup.cdACoefficient();
        double clACoefficient = setup.clACoefficient();
        double tyreMuCoefficient = setup.tyreMuCoefficient();

        double wetResistance = (WetTyrePhysics.waterResistance(getTyreType(), flMoisture)
            + WetTyrePhysics.waterResistance(getTyreType(), frMoisture)
            + WetTyrePhysics.waterResistance(getTyreType(), rlMoisture)
            + WetTyrePhysics.waterResistance(getTyreType(), rrMoisture)) * 0.25;

        for (int substep = 0; substep < PHYSICS_SUBSTEPS; substep++) {
            double subSpeedSquared = velocityLong * velocityLong + velocityLat * velocityLat;
            double subSpeed = Math.sqrt(subSpeedSquared);
            double subFloorStabilityScale = rdPhys.highSpeedCornerDownforceScale(subSpeed * 3.6, Math.abs(yawRate * velocityLong) / GRAVITY);
            double subDownforce = 0.5 * AIR_DENSITY * downforceArea * clACoefficient * subSpeedSquared * (isDrsActive() ? DRS_DOWNFORCE_FACTOR : 1.0) * subFloorStabilityScale;
            double subAeroDrag = 0.5 * AIR_DENSITY * dragArea * cdACoefficient * subSpeedSquared * (isDrsActive() ? DRS_DRAG_FACTOR : 1.0);
            double subStaticFrontLoad = carMassKg * GRAVITY * frontStaticWeight;
            double subStaticRearLoad = carMassKg * GRAVITY * (1.0 - frontStaticWeight);
            double setupFrontAeroBalance = clamp(frontAeroBalance + setup.frontAeroBalanceAdjustment(), 0.35, 0.65);
            double subAeroFrontLoad = subDownforce * setupFrontAeroBalance * frontAeroDamageFactor;
            double subAeroRearLoad = subDownforce * (1.0 - setupFrontAeroBalance) * rearAeroDamageFactor;

            double subSpeedBlocksPerTick = subSpeed / 20.0;
            double gearTravelSpeed = Math.max(0.0, velocityLong * driveDirection);
            boolean subClutchOpposesTravel = velocityLong * driveDirection < 0.0;
            // Speed limits govern travel in gear. Opposing torque slows the car toward that range.
            boolean withinDriveSpeed = gearTravelSpeed / 20.0 < gearTopSpeed
                && (subClutchOpposesTravel || subSpeedBlocksPerTick < pitSpeedLimit);
            double axleSpeed = useDrivenAxleSpeed ? drivenAxleSpeedInGear(velocityLong, reverseGear) : 0.0;
            double propulsionPowerSpeed = Math.max(MIN_POWER_SPEED, Math.max(gearTravelSpeed, dynamicDrive ? axleSpeed : 0.0));
            double subDriveForceRequest = 0.0;
            if (driveDirection != 0.0 && throttle > 0.0 && withinDriveSpeed) {
                double driveForce = subClutchOpposesTravel
                    ? VehiclePhysics.slippingClutchDriveForce(icePowerWatts * throttle, engineRpm,
                        profile.redlineRpm(), gearTopSpeed * 20.0, MIN_POWER_SPEED)
                    : icePowerWatts * throttle / propulsionPowerSpeed;
                subDriveForceRequest = driveDirection * driveForce;
            }
            if (clutchReleasing && withinDriveSpeed && !subClutchOpposesTravel) {
                double releaseT = clutchReleaseTicks / (double) CLUTCH_RELEASE_TICKS;
                double storedPower = combustionPowerWatts(Math.max(engineRpm, clutchReleaseRpm)) * profile.powerMultiplier() * setup.powerMultiplier() * setup.accelerationMultiplier() * damageFactor * entityData.get(BOP_POWER_MULTIPLIER);
                double clutchForce = driveDirection * storedPower * releaseT / MIN_POWER_SPEED;
                subDriveForceRequest = driveDirection > 0.0
                    ? Math.max(subDriveForceRequest, clutchForce)
                    : Math.min(subDriveForceRequest, clutchForce);
            }
            ErsPowerResult ersPower = calculateErsPower(throttle, brake, liftInputConfirmedThisTick, gear, subSpeedBlocksPerTick, velocityLong, substepLateralAccelerationEstimate / GRAVITY, subDt, surface);
            double subRequestedPositiveErsPower = Math.max(0.0, ersPower.powerWatts());
            requestedPositiveErsEnergyJoules += subRequestedPositiveErsPower * subDt;
            double pendingErsDriveForce = 0.0;
            double subForwardRollingFraction = Math.abs(velocityLong) / Math.max(1.0, subSpeed);
            if (subSpeed > 3.0 && subForwardRollingFraction < 0.45 && !clutchReleasing && !overrideActive) {
                subDriveForceRequest *= VehiclePhysics.offAxisDriveAuthority(velocityLong, subSpeed);
            }
            double driveBeforeLaunchLimit = Math.abs(subDriveForceRequest);
            if (keyboardSteering && !overrideActive && (launchClutch || clutchReleasing) && tractionControl) {
                double subStaticRearTraction = asphaltMuLongitudinal * surface.grip * subStaticRearLoad;
                double tractionLimit = subStaticRearTraction * (clutchReleasing ? CLUTCH_RELEASE_TRACTION_LIMIT : 1.05);
                double limitedLaunchForce = driveDirection >= 0.0
                    ? Math.min(subDriveForceRequest, tractionLimit)
                    : Math.max(subDriveForceRequest, -tractionLimit);
                subDriveForceRequest += (limitedLaunchForce - subDriveForceRequest) * tractionControlStrength;
            }
            if (driveDirection > 0.0 && ersPower.powerWatts() != 0.0
                    && (ersPower.powerWatts() < 0.0 || gearTravelSpeed / 20.0 < gearTopSpeed)
                    && subSpeedBlocksPerTick < pitSpeedLimit) {
                double ersPowerSpeed = ersPower.powerWatts() > 0.0
                    ? propulsionPowerSpeed : Math.max(MIN_POWER_SPEED, Math.abs(velocityLong));
                pendingErsDriveForce = ersPower.powerWatts() / ersPowerSpeed;
            }

            double subBrakeForceRequest = brakePressureInput * maxBrakeForce;
            double subDrivelineSpeed = useDrivenAxleSpeed ? axleSpeed / 20.0
                : drivelineSpeedBlocksPerTick(velocityLong, subSpeedBlocksPerTick, reverseGear);
            double estimatedSubRpm = wheelRpm(subDrivelineSpeed, gearTopSpeed, profile);
            double subBackdrivenRpm = dynamicDrive
                ? VehiclePhysics.dynamicBackdrivenRpm(estimatedSubRpm,
                    wheelRpm(Math.max(0.0, velocityLong) / 20.0, gearTopSpeed, profile), forwardClutchSlipping)
                : estimatedSubRpm;
            double engineBrakeForce = engineBrakeForce(profile, gear, subBackdrivenRpm, subSpeedBlocksPerTick, Math.abs(velocityLong), pitSpeedLimit, surface);
            if (!subClutchOpposesTravel && surface == SurfaceProfile.PIT_LANE && subSpeedBlocksPerTick >= pitSpeedLimit) {
                subDriveForceRequest = 0.0;
                pendingErsDriveForce = Math.min(0.0, pendingErsDriveForce);
            }
            double forcePowerSpeed = Math.max(MIN_POWER_SPEED, Math.abs(velocityLong));
            double requestedPropulsionForTelemetry = driveBeforeLaunchLimit + Math.max(0.0, pendingErsDriveForce);
            double governorScale = 1.0;
            if (dynamicDrive && !subClutchOpposesTravel) {
                double totalPositiveForce = subDriveForceRequest + Math.max(0.0, pendingErsDriveForce);
                if (totalPositiveForce > 0.0) {
                    double rpmLimit = forwardClutchSlipping ? engineRpm : profile.redlineRpm();
                    double axleSpeedLimit = gearTopSpeed * 20.0 * rpmLimit / profile.redlineRpm();
                    governorScale = VehiclePhysics.governedDriveForce(totalPositiveForce, axleSpeed,
                        axleSpeedLimit, WHEEL_RADIUS_METERS, WHEEL_ROTATIONAL_INERTIA, subDt) / totalPositiveForce;
                    subDriveForceRequest *= governorScale;
                    if (pendingErsDriveForce > 0.0) {
                        pendingErsDriveForce *= governorScale;
                    }
                }
            }
            if (!subClutchOpposesTravel) {
                requestedIceDriveEnergyJoules += requestedIcePowerWatts * governorScale * subDt;
            }
            VehiclePhysics.ErsWheelPower wheelPower = VehiclePhysics.ersWheelPower(
                Math.max(0.0, subDriveForceRequest * driveDirection * forcePowerSpeed),
                pendingErsDriveForce * forcePowerSpeed);
            double subPropulsionDriveForce = driveDirection * wheelPower.propulsionWatts() / forcePowerSpeed;
            double rearPowertrainBrakeForce = engineBrakeForce
                + wheelPower.regenerativeBrakingWatts() / forcePowerSpeed;
            subDriveForceRequest = subPropulsionDriveForce
                - driveDirection * wheelPower.regenerativeBrakingWatts() / forcePowerSpeed;
            double estimatedBrakeGrip = asphaltMuLongitudinal * surface.grip * (carMassKg * GRAVITY + subDownforce);
            double subBrakeForceEstimate = custom ? subBrakeForceRequest : brakePressureInput * Math.min(maxBrakeForce,
                estimatedBrakeGrip * (eraBalance ? brakeProfile.fractionAt(subSpeed * 3.6) : 1.0));
            boolean brakeAgainstTravel = subClutchOpposesTravel && (reverseGear || throttle > 0.0);
            double subBrakeDirection = safetyCarServiceAbs ? Math.signum(velocityLong)
                : VehiclePhysics.brakeTravelDirection(velocityLong, brakeAgainstTravel ? 0.0 : driveDirection);
            double tyreWearDragFactor = 1.0 + averageTyreWear * 0.0022;
            double frontRollingLoad = subStaticFrontLoad + subDownforce * setupFrontAeroBalance;
            double rearRollingLoad = carMassKg * GRAVITY + subDownforce - frontRollingLoad;
            double subRollingForce = ROLLING_RESISTANCE
                * WetTyrePhysics.rollingResistanceForceMultiplier(getTyreType())
                * tyreWearDragFactor * componentDragFactor
                * (frontRollingLoad * frontPressureResistance + rearRollingLoad * rearPressureResistance);
            // Grain impacts grow with speed; low-speed rolling resistance still permits recovery.
            double terrainResistance = LooseSurfacePhysics.resistanceCoefficient(
                surface == SurfaceProfile.SAND, surface == SurfaceProfile.GRAVEL,
                surface == SurfaceProfile.GRASS, subSpeed);
            double subSinkDragForce = (surface.sinkDrag + terrainResistance + wetResistance)
                * (carMassKg * GRAVITY + subDownforce);
            double unloadedRearDriveForce = asphaltMuLongitudinal * surface.grip
                * Math.max(300.0, subStaticRearLoad + subAeroRearLoad);
            double subAvailableRearDriveForce = VehiclePhysics.drivenAxleForceWithLongitudinalLoadTransfer(
                unloadedRearDriveForce, asphaltMuLongitudinal * surface.grip, CG_HEIGHT, wheelbase);
            double subLoadTransferDriveForce = VehiclePhysics.tractionLimitedDriveForceForLoadTransfer(
                subDriveForceRequest, subAvailableRearDriveForce);
            double subPreliminaryAx = (subLoadTransferDriveForce - subBrakeDirection * subBrakeForceEstimate
                - Math.signum(velocityLong) * (subAeroDrag + subRollingForce + subSinkDragForce)) / carMassKg;
            double subLateralAccelerationEstimate = substepLateralAccelerationEstimate;
            double subLongitudinalLoadTransfer = carMassKg * subPreliminaryAx * CG_HEIGHT / wheelbase;
            double subLateralLoadTransfer = carMassKg * subLateralAccelerationEstimate * CG_HEIGHT / trackWidth;
            double subNormalFront = Math.max(300.0, subStaticFrontLoad + subAeroFrontLoad - subLongitudinalLoadTransfer);
            double subNormalRear = Math.max(300.0, subStaticRearLoad + subAeroRearLoad + subLongitudinalLoadTransfer);
            double frontRollShare = setup.frontRollStiffnessShare();
            double frontLateralTransfer = subLateralLoadTransfer * frontRollShare;
            double rearLateralTransfer = subLateralLoadTransfer * (1.0 - frontRollShare);
            VehiclePhysics.AxleWheelLoads frontWheelLoads = VehiclePhysics.lateralAxleLoads(
                subNormalFront, frontLateralTransfer);
            VehiclePhysics.AxleWheelLoads rearWheelLoads = VehiclePhysics.lateralAxleLoads(
                subNormalRear, rearLateralTransfer);
            double flNormal = frontWheelLoads.negativeLocalX();
            double frNormal = frontWheelLoads.positiveLocalX();
            double rlNormal = rearWheelLoads.negativeLocalX();
            double rrNormal = rearWheelLoads.positiveLocalX();
            double subReferenceFrontWheelLoad = carMassKg * GRAVITY * frontStaticWeight * 0.5;
            double subReferenceRearWheelLoad = carMassKg * GRAVITY * (1.0 - frontStaticWeight) * 0.5;
            double flTyreWearGrip = Math.max(0.45, flTyreWearFactor);
            double frTyreWearGrip = Math.max(0.45, frTyreWearFactor);
            double rlTyreWearGrip = Math.max(0.45, rlTyreWearFactor);
            double rrTyreWearGrip = Math.max(0.45, rrTyreWearFactor);
            double flSurfaceMuLat = asphaltMuLateral * flSurfaceGrip * flTyreMuCoefficient
                * trackFrontLateralGrip * WetTyrePhysics.lateralHydroGrip(flHydro);
            double frSurfaceMuLat = asphaltMuLateral * frSurfaceGrip * frTyreMuCoefficient
                * trackFrontLateralGrip * WetTyrePhysics.lateralHydroGrip(frHydro);
            double rlSurfaceMuLat = asphaltMuLateral * rlSurfaceGrip * rlTyreMuCoefficient
                * trackRearLateralGrip * WetTyrePhysics.lateralHydroGrip(rlHydro);
            double rrSurfaceMuLat = asphaltMuLateral * rrSurfaceGrip * rrTyreMuCoefficient
                * trackRearLateralGrip * WetTyrePhysics.lateralHydroGrip(rrHydro);
            double flSurfaceMuLong = asphaltMuLongitudinal * flSurfaceGrip * flTyreMuCoefficient * WetTyrePhysics.longitudinalHydroGrip(flHydro);
            double frSurfaceMuLong = asphaltMuLongitudinal * frSurfaceGrip * frTyreMuCoefficient * WetTyrePhysics.longitudinalHydroGrip(frHydro);
            double rlSurfaceMuLong = asphaltMuLongitudinal * rlSurfaceGrip * rlTyreMuCoefficient * WetTyrePhysics.longitudinalHydroGrip(rlHydro);
            double rrSurfaceMuLong = asphaltMuLongitudinal * rrSurfaceGrip * rrTyreMuCoefficient * WetTyrePhysics.longitudinalHydroGrip(rrHydro);
            double flMuLat = loadSensitiveMu(flSurfaceMuLat * flTyreWearGrip * flGripDamageFactor, flNormal, subReferenceFrontWheelLoad);
            double frMuLat = loadSensitiveMu(frSurfaceMuLat * frTyreWearGrip * frGripDamageFactor, frNormal, subReferenceFrontWheelLoad);
            double rlMuLat = loadSensitiveMu(rlSurfaceMuLat * rlTyreWearGrip * rlGripDamageFactor, rlNormal, subReferenceRearWheelLoad);
            double rrMuLat = loadSensitiveMu(rrSurfaceMuLat * rrTyreWearGrip * rrGripDamageFactor, rrNormal, subReferenceRearWheelLoad);
            double flMuLong = loadSensitiveMu(flSurfaceMuLong * flTyreWearGrip * flGripDamageFactor, flNormal, subReferenceFrontWheelLoad);
            double frMuLong = loadSensitiveMu(frSurfaceMuLong * frTyreWearGrip * frGripDamageFactor, frNormal, subReferenceFrontWheelLoad);
            double rlMuLong = loadSensitiveMu(rlSurfaceMuLong * rlTyreWearGrip * rlGripDamageFactor, rlNormal, subReferenceRearWheelLoad);
            double rrMuLong = loadSensitiveMu(rrSurfaceMuLong * rrTyreWearGrip * rrGripDamageFactor, rrNormal, subReferenceRearWheelLoad);

            double rollingForceRamp = Math.max(0.0, Math.min(1.0, (subSpeed - 1.5) / 8.5));
            double rollingForceScale = rollingForceRamp * rollingForceRamp * (3.0 - 2.0 * rollingForceRamp);
            double compoundStiffness = 0.90 + (tyreMuCoefficient - 0.86) * 0.55;
            double flLongLimit = flMuLong * flNormal;
            double frLongLimit = frMuLong * frNormal;
            double rlLongLimit = rlMuLong * rlNormal;
            double rrLongLimit = rrMuLong * rrNormal;
            double flLatLimit = flMuLat * flNormal;
            double frLatLimit = frMuLat * frNormal;
            double rlLatLimit = rlMuLat * rlNormal;
            double rrLatLimit = rrMuLat * rrNormal;
            if (eraBalance && keyboardSteering && !activeAbs) {
                subBrakeForceRequest = VehiclePhysics.unassistedKeyboardBrakeRequest(
                    brakePressureInput, maxBrakeForce, flLongLimit + frLongLimit + rlLongLimit + rrLongLimit);
            }
            double trailBrakeSteerUse = Math.min(1.0, Math.abs(steeringAngle) / TRAIL_BRAKE_REAR_RELIEF_MAX_STEER);
            double effectiveFrontBrakeShare = custom ? brakeFrontBias : VehiclePhysics.dynamicFrontBrakeShare(
                subNormalFront, subNormalRear, trailBrakeSteerUse, brakeFrontBias,
                eraBalance ? subDownforce / (carMassKg * GRAVITY + subDownforce) : 0.0);
            if (brakeBiasTrim != 0.0) {
                effectiveFrontBrakeShare = clamp(effectiveFrontBrakeShare + brakeBiasTrim, 0.40, 0.80);
            }
            if (burnout) {
                effectiveFrontBrakeShare = 1.0;
                rearPowertrainBrakeForce = 0.0;
            }
            double rlAvailable = 0.0;
            double rrAvailable = 0.0;
            if (eraBalance) {
                rlAvailable = VehiclePhysics.longitudinalGripRemaining(rlLongLimit, rlLatLimit, relaxedRlLatForce);
                rrAvailable = VehiclePhysics.longitudinalGripRemaining(rrLongLimit, rrLatLimit, relaxedRrLatForce);
                if (!custom) {
                    double frontGrip = VehiclePhysics.longitudinalGripRemaining(flLongLimit, flLatLimit, relaxedFlLatForce)
                        + VehiclePhysics.longitudinalGripRemaining(frLongLimit, frLatLimit, relaxedFrLatForce);
                    double rearGrip = rlAvailable + rrAvailable;
                    double speedKmh = subSpeed * 3.6;
                    double brakeGrip = VehiclePhysics.eraPedalReferenceGrip(brakeProfile.reference(true),
                        frontGrip, rearGrip, true, Math.min(0.99, effectiveFrontBrakeShare));
                    subBrakeForceRequest = brakePressureInput * Math.min(maxBrakeForce, brakeGrip * brakeProfile.fractionAt(speedKmh));
                    if (!overrideActive && subPropulsionDriveForce > 0.0) {
                        double throttleGrip = VehiclePhysics.eraPedalReferenceGrip(throttleProfile.reference(false),
                            frontGrip, rearGrip, false, frontStaticWeight);
                        double profileLimit = throttleGrip * throttleProfile.fractionAt(speedKmh) * throttle;
                        subPropulsionDriveForce = Math.min(subPropulsionDriveForce, profileLimit);
                    }
                }
            }
            VehiclePhysics.BrakeAxleRequests axleBrakes = VehiclePhysics.balanceBrakeRequests(
                subBrakeForceRequest, rearPowertrainBrakeForce, effectiveFrontBrakeShare);
            double brakeFront = axleBrakes.front() * 0.5;
            double brakeRear = axleBrakes.rear() * 0.5;
            double driveRear = subPropulsionDriveForce * 0.5;
            double brakeSign = subBrakeDirection;
            double flLongRequest = -brakeSign * brakeFront * flBrakeDamageFactor;
            double frLongRequest = -brakeSign * brakeFront * frBrakeDamageFactor;
            double rlLongRequest = driveRear - brakeSign * brakeRear * rlBrakeDamageFactor;
            double rrLongRequest = driveRear - brakeSign * brakeRear * rrBrakeDamageFactor;
            if (subBackdrivenRpm > profile.hardLimitRpm()) {
                double hardLimitT = smoothstep((subBackdrivenRpm / profile.hardLimitRpm() - 1.0) / ENGINE_HARD_LIMIT_FULL_OVERSPEED_RATIO);
                double hardLimitGripForce = (rlLongLimit + rrLongLimit) * (ENGINE_HARD_LIMIT_GRIP_FORCE_MULTIPLIER + ENGINE_HARD_LIMIT_EXTRA_GRIP_FORCE_MULTIPLIER * hardLimitT);
                engineBrakeForce = Math.max(engineBrakeForce, hardLimitGripForce);
                rearPowertrainBrakeForce = engineBrakeForce + Math.max(0.0, -pendingErsDriveForce);
                axleBrakes = VehiclePhysics.balanceBrakeRequests(
                    subBrakeForceRequest, rearPowertrainBrakeForce, effectiveFrontBrakeShare);
                brakeFront = axleBrakes.front() * 0.5;
                brakeRear = axleBrakes.rear() * 0.5;
                flLongRequest = -brakeSign * brakeFront * flBrakeDamageFactor;
                frLongRequest = -brakeSign * brakeFront * frBrakeDamageFactor;
                rlLongRequest = driveRear - brakeSign * brakeRear * rlBrakeDamageFactor;
                rrLongRequest = driveRear - brakeSign * brakeRear * rrBrakeDamageFactor;
            }
            double totalBrakeGrip = flLongLimit + frLongLimit + rlLongLimit + rrLongLimit;
            boolean fullGripBraking = safetyCarServiceAbs
                && subBrakeForceRequest >= totalBrakeGrip + Math.abs(subPropulsionDriveForce);
            if (fullGripBraking) {
                flLongRequest = -brakeSign * flLongLimit;
                frLongRequest = -brakeSign * frLongLimit;
                rlLongRequest = -brakeSign * rlLongLimit;
                rrLongRequest = -brakeSign * rrLongLimit;
            }
            double rawFlLongRequest = flLongRequest;
            double rawFrLongRequest = frLongRequest;
            double rawRlLongRequest = rlLongRequest;
            double rawRrLongRequest = rrLongRequest;
            double activeAbsEnvelope = safetyCarServiceAbs ? 1.0
                : VehiclePhysics.gripEnvelopeForInputSource(eraBalance ? activeAbs : keyboardSteering || activeAbs,
                VehiclePhysics.activeGripEnvelope(isAbsEnabled(), eraBalance && activeAbs ? Math.min(1.0, absEnvelope) : absEnvelope));
            if (!custom && brake > 0.0 && (!eraBalance || activeAbs)) {
                flLongRequest = VehiclePhysics.absLimitedBrakeForce(
                    flLongRequest, relaxedFlLatForce, flLongLimit, flLatLimit, activeAbsEnvelope);
                frLongRequest = VehiclePhysics.absLimitedBrakeForce(
                    frLongRequest, relaxedFrLatForce, frLongLimit, frLatLimit, activeAbsEnvelope);
                rlLongRequest = VehiclePhysics.absLimitedRearRequest(
                    rlLongRequest, driveRear, relaxedRlLatForce, rlLongLimit, rlLatLimit, activeAbsEnvelope, reverseGear);
                rrLongRequest = VehiclePhysics.absLimitedRearRequest(
                    rrLongRequest, driveRear, relaxedRrLatForce, rrLongLimit, rrLatLimit, activeAbsEnvelope, reverseGear);
            } else if (!custom && eraBalance && brake > 0.0) {
                double rearAbsStrength = VehiclePhysics.lowSpeedRearAbsStrength(subSpeed);
                rlLongRequest = VehiclePhysics.rearBrakeRequestWithLowSpeedAbs(
                    rlLongRequest, driveRear, relaxedRlLatForce, rlLongLimit, rlLatLimit, rearAbsStrength);
                rrLongRequest = VehiclePhysics.rearBrakeRequestWithLowSpeedAbs(
                    rrLongRequest, driveRear, relaxedRrLatForce, rrLongLimit, rrLatLimit, rearAbsStrength);
            }
            if (eraBalance && keyboardSteering && brake > 0.0 && velocityLong > 0.0 && !reverseGear && subSpeed > 25.0) {
                double leftBrake = Math.max(0.0, driveRear - rlLongRequest);
                double rightBrake = Math.max(0.0, driveRear - rrLongRequest);
                double rearBrakeScale = VehiclePhysics.highSpeedRearBrakeScale(subSpeed, leftBrake, rightBrake,
                    rlLongLimit, rrLongLimit, Math.abs(relaxedRlLatForce) / Math.max(1.0, rlLatLimit),
                    Math.abs(relaxedRrLatForce) / Math.max(1.0, rrLatLimit));
                rlLongRequest += leftBrake * (1.0 - rearBrakeScale);
                rrLongRequest += rightBrake * (1.0 - rearBrakeScale);
            }
            if (brake > 0.0 && Math.abs(steeringAngle) > SLIP_ANGLE_DEADBAND && velocityLong > 0.0) {
                double brakingRequest = Math.max(0.0, -(flLongRequest + frLongRequest + rlLongRequest + rrLongRequest));
                double maxBrakeImpulseForce = carMassKg * velocityLong / subDt;
                if (brakingRequest > maxBrakeImpulseForce) {
                    double brakeScale = maxBrakeImpulseForce / brakingRequest;
                    flLongRequest *= flLongRequest < 0.0 ? brakeScale : 1.0;
                    frLongRequest *= frLongRequest < 0.0 ? brakeScale : 1.0;
                    rlLongRequest = driveRear + (rlLongRequest - driveRear) * brakeScale;
                    rrLongRequest = driveRear + (rrLongRequest - driveRear) * brakeScale;
                }
            }
            // Compare the same blended brake component before/after ABS, but scale
            // only the pedal input so engine braking and regeneration alone read zero.
            double requestedBrakingForTelemetry = Math.abs(rawFlLongRequest) + Math.abs(rawFrLongRequest)
                + Math.abs(rawRlLongRequest - driveRear) + Math.abs(rawRrLongRequest - driveRear);
            double deliveredBrakingForTelemetry = Math.abs(flLongRequest) + Math.abs(frLongRequest)
                + Math.abs(rlLongRequest - driveRear) + Math.abs(rrLongRequest - driveRear);
            double rlBeforeTractionLimit = rlLongRequest;
            double rrBeforeTractionLimit = rrLongRequest;
            double rearLatUse = Math.max(Math.abs(relaxedRlLatForce) / Math.max(1.0, rlLatLimit), Math.abs(relaxedRrLatForce) / Math.max(1.0, rrLatLimit));
            double speedAdjustedTractionEnvelope = VehiclePhysics.lowSpeedTractionEnvelope(
                subSpeed, tractionControlEnvelope);
            double speedAdjustedTractionStrength = VehiclePhysics.lowSpeedTractionControlStrength(
                subSpeed, tractionControlStrength);
            double rearCorneringStiffnessScale = custom ? 1.0 : VehiclePhysics.lowSpeedRearCorneringStiffnessScale(
                subSpeed, neutralYawAdjustment);
            double rearForceEnvelope = Math.max(speedAdjustedTractionEnvelope,
                VehiclePhysics.tractionControlForceEnvelope(
                    tractionControl, tractionControlEnvelope, tractionControlStrength));
            if (eraBalance && keyboardSteering && brake == 0.0 && driveRear > 0.0) {
                rearForceEnvelope += 0.12 * smoothstep(Math.abs(steeringAngle) / Math.toRadians(6.0))
                    * smoothstep(rearLatUse) * (tractionControl ? 1.0 - speedAdjustedTractionStrength : 1.0);
            }
            if (keyboardSteering && !overrideActive && !eraBalance) {
                double baseTractionEnvelope = Math.max(VehiclePhysics.BASE_GRIP_ENVELOPE, speedAdjustedTractionEnvelope);
                double baseTractionTarget = VehiclePhysics.cornerExitTractionTarget(
                    baseTractionEnvelope, 0.0, rearLatUse);
                rlLongRequest = VehiclePhysics.tractionControlledDriveRequest(
                    rlLongRequest, rlLongLimit * baseTractionTarget, 1.0, dynamicPhysics);
                rrLongRequest = VehiclePhysics.tractionControlledDriveRequest(
                    rrLongRequest, rrLongLimit * baseTractionTarget, 1.0, dynamicPhysics);
            }
            if (keyboardSteering && !overrideActive && tractionControl) {
                double configuredTractionTarget = Math.sqrt(Math.max(0.0,
                    square(speedAdjustedTractionEnvelope) - square(rearLatUse)));
                rlLongRequest = VehiclePhysics.tractionControlledDriveRequest(
                    rlLongRequest, rlLongLimit * configuredTractionTarget, speedAdjustedTractionStrength, dynamicPhysics);
                rrLongRequest = VehiclePhysics.tractionControlledDriveRequest(
                    rrLongRequest, rrLongLimit * configuredTractionTarget, speedAdjustedTractionStrength, dynamicPhysics);
            }
            if (eraBalance && !overrideActive && tractionControl) {
                rlLongRequest = Math.min(rlLongRequest, rlAvailable);
                rrLongRequest = Math.min(rrLongRequest, rrAvailable);
                rearForceEnvelope = Math.min(1.0, rearForceEnvelope);
            }
            double tractionReduction = Math.max(0.0, rlBeforeTractionLimit - rlLongRequest)
                + Math.max(0.0, rrBeforeTractionLimit - rrLongRequest);
            effectiveControlTelemetry.sample(throttle, brake, requestedPropulsionForTelemetry,
                Math.max(0.0, Math.abs(subPropulsionDriveForce) - tractionReduction),
                requestedBrakingForTelemetry, deliveredBrakingForTelemetry);
            double rearDriveSlipAllowance = eraBalance && !subClutchOpposesTravel && onGround() && brake == 0.0 && throttle > 0.0 && driveRear > 0.0
                ? VehiclePhysics.lowSpeedDriveSlipAllowance(subSpeed)
                : 0.0;
            if (eraBalance && tractionControl) {
                rearDriveSlipAllowance = 0.0;
            }
            double chassisSlide = eraBalance ? EraTyreThermals.chassisSlideSeverity(
                Math.atan2(Math.abs(velocityLat), Math.abs(velocityLong)), previousBodySideslip, subSpeed) : 0.0;
            boolean limitBrakeGrip = eraBalance && activeAbs && brake > 0.0;
            boolean limitDrivenGrip = eraBalance && !overrideActive && tractionControl && brake == 0.0;
            WheelForces flForces = calculateWheelForces(
                -halfTrackWidth, frontAxleDistance, steeringAngle - FRONT_TOE_OUT,
                velocityLong, velocityLat, yawRate,
                fullGripBraking ? rawFlLongRequest : flLongRequest, flMuLong, flMuLat, flNormal,
                profile.frontLongitudinalStiffness() * 0.5 * compoundStiffness * flTyreWearGrip * flGripDamageFactor * Math.sqrt(flSurfaceGrip),
                profile.frontCorneringStiffness() * 0.5 * rollingForceScale * compoundStiffness * flTyreWearGrip * flGripDamageFactor * Math.sqrt(flSurfaceGrip),
                flLongLimit, flLatLimit, FRONT_TYRE_RELAXATION_LENGTH * tyreRelaxationScale, subDt, subSpeed,
                VehiclePhysics.gripEnvelopeForInputSource(keyboardSteering || (activeAbs && brake > 0.0),
                    brakeFront > 0.0 ? activeAbsEnvelope : VehiclePhysics.BASE_GRIP_ENVELOPE),
                brakeFront > 0.0, safetyCarServiceAbs, steeringReleased,
                relaxedFlLatForce, wheelAngularSpeedFl, wheelAngularSpeedsInitialized, dynamicPhysics, eraBalance, 0.0, chassisSlide, limitBrakeGrip, false, onGround(), flSweepHeatFraction);
            WheelForces frForces = calculateWheelForces(
                halfTrackWidth, frontAxleDistance, steeringAngle + FRONT_TOE_OUT,
                velocityLong, velocityLat, yawRate,
                fullGripBraking ? rawFrLongRequest : frLongRequest, frMuLong, frMuLat, frNormal,
                profile.frontLongitudinalStiffness() * 0.5 * compoundStiffness * frTyreWearGrip * frGripDamageFactor * Math.sqrt(frSurfaceGrip),
                profile.frontCorneringStiffness() * 0.5 * rollingForceScale * compoundStiffness * frTyreWearGrip * frGripDamageFactor * Math.sqrt(frSurfaceGrip),
                frLongLimit, frLatLimit, FRONT_TYRE_RELAXATION_LENGTH * tyreRelaxationScale, subDt, subSpeed,
                VehiclePhysics.gripEnvelopeForInputSource(keyboardSteering || (activeAbs && brake > 0.0),
                    brakeFront > 0.0 ? activeAbsEnvelope : VehiclePhysics.BASE_GRIP_ENVELOPE),
                brakeFront > 0.0, safetyCarServiceAbs, steeringReleased,
                relaxedFrLatForce, wheelAngularSpeedFr, wheelAngularSpeedsInitialized, dynamicPhysics, eraBalance, 0.0, chassisSlide, limitBrakeGrip, false, onGround(), frSweepHeatFraction);
            boolean integrateDrivenWheelspin = (dynamicPhysics || drivenSlipMode) && !reverseGear && !subClutchOpposesTravel;
            WheelForces rlForces = calculateWheelForces(
                -halfTrackWidth, -rearAxleDistance, REAR_TOE_IN,
                velocityLong, velocityLat, yawRate,
                fullGripBraking ? rawRlLongRequest : rlLongRequest, rlMuLong, rlMuLat, rlNormal,
                profile.rearLongitudinalStiffness() * 0.5 * compoundStiffness * rlTyreWearGrip * rlGripDamageFactor * Math.sqrt(rlSurfaceGrip),
                profile.rearCorneringStiffness() * 0.5 * rollingForceScale * compoundStiffness * rlTyreWearGrip * rlGripDamageFactor * Math.sqrt(rlSurfaceGrip)
                    * rearCorneringStiffnessScale,
                rlLongLimit, rlLatLimit, REAR_TYRE_RELAXATION_LENGTH * tyreRelaxationScale, subDt, subSpeed,
                VehiclePhysics.gripEnvelopeForInputSource(keyboardSteering || (activeAbs && brake > 0.0),
                    brake > 0.0 ? activeAbsEnvelope
                        : rearForceEnvelope),
                brakeRear > 0.0, safetyCarServiceAbs, steeringReleased,
                relaxedRlLatForce, wheelAngularSpeedRl, wheelAngularSpeedsInitialized, integrateDrivenWheelspin, eraBalance || overrideActive, rearDriveSlipAllowance, chassisSlide, limitBrakeGrip || limitDrivenGrip, recoverWheelspin, onGround(), 0.0);
            WheelForces rrForces = calculateWheelForces(
                halfTrackWidth, -rearAxleDistance, -REAR_TOE_IN,
                velocityLong, velocityLat, yawRate,
                fullGripBraking ? rawRrLongRequest : rrLongRequest, rrMuLong, rrMuLat, rrNormal,
                profile.rearLongitudinalStiffness() * 0.5 * compoundStiffness * rrTyreWearGrip * rrGripDamageFactor * Math.sqrt(rrSurfaceGrip),
                profile.rearCorneringStiffness() * 0.5 * rollingForceScale * compoundStiffness * rrTyreWearGrip * rrGripDamageFactor * Math.sqrt(rrSurfaceGrip)
                    * rearCorneringStiffnessScale,
                rrLongLimit, rrLatLimit, REAR_TYRE_RELAXATION_LENGTH * tyreRelaxationScale, subDt, subSpeed,
                VehiclePhysics.gripEnvelopeForInputSource(keyboardSteering || (activeAbs && brake > 0.0),
                    brake > 0.0 ? activeAbsEnvelope
                        : rearForceEnvelope),
                brakeRear > 0.0, safetyCarServiceAbs, steeringReleased,
                relaxedRrLatForce, wheelAngularSpeedRr, wheelAngularSpeedsInitialized, integrateDrivenWheelspin, eraBalance || overrideActive, rearDriveSlipAllowance, chassisSlide, limitBrakeGrip || limitDrivenGrip, recoverWheelspin, onGround(), 0.0);
            relaxedFlLatForce = flForces.relaxedLateralForce();
            relaxedFrLatForce = frForces.relaxedLateralForce();
            relaxedRlLatForce = rlForces.relaxedLateralForce();
            relaxedRrLatForce = rrForces.relaxedLateralForce();
            wheelAngularSpeedFl = flForces.wheelAngularSpeed();
            wheelAngularSpeedFr = frForces.wheelAngularSpeed();
            wheelAngularSpeedRl = rlForces.wheelAngularSpeed();
            wheelAngularSpeedRr = rrForces.wheelAngularSpeed();
            wheelAngularSpeedsInitialized = true;
            double rollingFraction = rearRegenerationFraction(rlForces.patchLongitudinalSpeed(), rrForces.patchLongitudinalSpeed());
            double requestedHarvestWatts = onGround() ? Math.max(0.0, -pendingErsDriveForce * forcePowerSpeed) : 0.0;
            double harvestedWatts = requestedHarvestWatts * rollingFraction;
            if (ersPower.powerWatts() < 0.0) {
                requestedNegativeErsEnergyJoules += harvestedWatts * subDt;
                setErsEnergyJoules(applyErsPowerToEnergy(entityData.get(ERS_ENERGY), getErsCapacityJoules(), -harvestedWatts, subDt));
                entityData.set(ERS_POWER_KW, (float) (-harvestedWatts / 1000.0));
                entityData.set(ERS_ACTIVITY, ersActivityForPower(-harvestedWatts));
            }
            double flLongForce = flForces.bodyLongitudinalForce();
            double frLongForce = frForces.bodyLongitudinalForce();
            double rlLongForce = rlForces.bodyLongitudinalForce();
            double rrLongForce = rrForces.bodyLongitudinalForce();
            double flLatForce = flForces.bodyLateralForce();
            double frLatForce = frForces.bodyLateralForce();
            double rlLatForce = rlForces.bodyLateralForce();
            double rrLatForce = rrForces.bodyLateralForce();
            double flDemand = flForces.demand();
            double frDemand = frForces.demand();
            double rlDemand = rlForces.demand();
            double rrDemand = rrForces.demand();

            double frontLongForce = flLongForce + frLongForce;
            double rearLongForce = rlLongForce + rrLongForce;
            if (burnout) {
                // At near-zero rolling speed the front brakes can hold a static contact
                // against rear thrust, up to the requested brake force and front grip.
                double holdLimit = Math.min(brakeFront * 2.0, flLongLimit + frLongLimit);
                frontLongForce = Math.min(frontLongForce, -Math.min(holdLimit, Math.max(0.0, rearLongForce)));
            }
            double frontLatForce = flLatForce + frLatForce;
            double rearLatForce = rlLatForce + rrLatForce;
            VehiclePhysics.PlanarForce resistanceForce = VehiclePhysics.opposingPlanarForce(
                velocityLong, velocityLat, subAeroDrag + subRollingForce + subSinkDragForce);
            double dragForce = resistanceForce.longitudinal();
            double longitudinalForce = rearLongForce + frontLongForce + resistanceForce.longitudinal();
            double lateralForce = frontLatForce + rearLatForce + resistanceForce.lateral();
            double frontYawMoment = flForces.yawMoment() + frForces.yawMoment();
            double rearYawMoment = rlForces.yawMoment() + rrForces.yawMoment();
            double spinPatchSpeed = Math.abs(yawRate) * Math.max(frontAxleDistance, rearAxleDistance);
            boolean followingRollingDirection = Math.abs(velocityLong) > Math.max(Math.abs(velocityLat), spinPatchSpeed);
            boolean deliberateDonut = overrideActive && subSpeed < 12.0;
            double yawMoment = custom || safetyCar || (!followingRollingDirection && !deliberateDonut) ? frontYawMoment + rearYawMoment
                : VehiclePhysics.balancedHandlingYawMoment(
                    frontYawMoment, rearYawMoment, steeringAngle, velocityLong, yawRate, wheelbase, brake, throttle,
                    brakingYawAdjustment, neutralYawAdjustment, throttleYawAdjustment, eraBalance);
            double yawAcceleration = yawMoment / yawInertia;
            double subVelocityLongBefore = velocityLong;
            substepLateralAccelerationEstimate = lateralForce / carMassKg;

            velocityLong += longitudinalForce / carMassKg * subDt;
            if (followingRollingDirection && subVelocityLongBefore >= 0.0 && velocityLong < 0.0
                    && driveDirection >= 0.0 && subDriveForceRequest <= subBrakeForceRequest) {
                velocityLong = 0.0;
            }
            velocityLat += substepLateralAccelerationEstimate * subDt;
            yawRate += yawAcceleration * subDt;
            if (settleSafetyCarYaw) {
                yawRate *= safetyCarYawRetention;
                if (Math.abs(yawRate) < SAFETY_CAR_CENTERED_YAW_DEADBAND) {
                    yawRate = 0.0;
                }
            }
            double headingChange = yawRate * subDt;
            yawDelta += headingChange;
            // Passive tyre forces cannot credit the chassis with extra energy. During the
            // low-speed override, engine power can reach the contact patches via wheelspin
            // even when forward chassis speed is near zero.
            double rearPropulsion = Math.copySign(Math.min(Math.abs(subPropulsionDriveForce),
                Math.max(0.0, rearLongForce * driveDirection)), driveDirection);
            double positiveDriveWorkJoules = (deliberateDonut ? wheelPower.propulsionWatts()
                : Math.max(0.0, rearPropulsion * velocityLong)) * subDt;
            driveWorkJoules += positiveDriveWorkJoules;
            actualPositiveDriveEnergyJoules += Math.max(0.0, (rearLongForce + frontLongForce) * velocityLong) * subDt;
            // A change of basis preserves world momentum, including when the body faces backward.
            var rotatedVelocity = VehiclePhysics.rotateVelocityIntoNewHeading(velocityLong, velocityLat, headingChange);
            velocityLong = rotatedVelocity.longitudinal();
            velocityLat = rotatedVelocity.lateral();

            finalFlLatForce = flLatForce;
            finalFrLatForce = frLatForce;
            finalRlLatForce = rlLatForce;
            finalRrLatForce = rrLatForce;
            finalFlLongForce = flLongForce;
            finalFrLongForce = frLongForce;
            finalRlLongForce = rlLongForce;
            finalRrLongForce = rrLongForce;
            finalFlLoad = flNormal;
            finalFrLoad = frNormal;
            finalRlLoad = rlNormal;
            finalRrLoad = rrNormal;
            finalFlDemand = flDemand;
            finalFrDemand = frDemand;
            finalRlDemand = rlDemand;
            finalRrDemand = rrDemand;
            finalFlSlipAngle = flForces.slipAngle();
            finalFrSlipAngle = frForces.slipAngle();
            finalRlSlipAngle = rlForces.slipAngle();
            finalRrSlipAngle = rrForces.slipAngle();
            finalFlScrubSpeed = Math.abs(wheelAngularSpeedFl * WHEEL_RADIUS_METERS - flForces.patchLongitudinalSpeed());
            finalFrScrubSpeed = Math.abs(wheelAngularSpeedFr * WHEEL_RADIUS_METERS - frForces.patchLongitudinalSpeed());
            finalRlScrubSpeed = Math.abs(wheelAngularSpeedRl * WHEEL_RADIUS_METERS - rlForces.patchLongitudinalSpeed());
            finalRrScrubSpeed = Math.abs(wheelAngularSpeedRr * WHEEL_RADIUS_METERS - rrForces.patchLongitudinalSpeed());
            totalFlScrubPower += flForces.scrubHeatPower();
            debugFlPatchLongitudinalSpeed = flForces.patchLongitudinalSpeed();
            totalFrScrubPower += frForces.scrubHeatPower();
            debugFrPatchLongitudinalSpeed = frForces.patchLongitudinalSpeed();
            totalRlScrubPower += rlForces.scrubHeatPower();
            debugRlPatchLongitudinalSpeed = rlForces.patchLongitudinalSpeed();
            totalRrScrubPower += rrForces.scrubHeatPower();
            debugRrPatchLongitudinalSpeed = rrForces.patchLongitudinalSpeed();
            if (eraBalance) {
                totalFlLateralWork += flForces.lateralScrubWork();
                totalFlSweepWork += flForces.steeringSweepWork();
                totalFrLateralWork += frForces.lateralScrubWork();
                totalFrSweepWork += frForces.steeringSweepWork();
                totalRlLateralWork += rlForces.lateralScrubWork();
                totalRrLateralWork += rrForces.lateralScrubWork();
                if (brake > 0.0) {
                    double rearPowertrainPerWheel = axleBrakes.rearPowertrain() * 0.5;
                    double rearFrictionLimit = Math.max(0.0, brakeRear - rearPowertrainPerWheel);
                    totalFlBrakeHeat += EraTyreThermals.brakeHeat(Math.max(0.0, -brakeSign * flLongRequest),
                        wheelAngularSpeedFl * WHEEL_RADIUS_METERS);
                    totalFrBrakeHeat += EraTyreThermals.brakeHeat(Math.max(0.0, -brakeSign * frLongRequest),
                        wheelAngularSpeedFr * WHEEL_RADIUS_METERS);
                    totalRlBrakeHeat += EraTyreThermals.brakeHeat(
                        clamp(brakeSign * (driveRear - rlLongRequest) - rearPowertrainPerWheel, 0.0, rearFrictionLimit),
                        wheelAngularSpeedRl * WHEEL_RADIUS_METERS);
                    totalRrBrakeHeat += EraTyreThermals.brakeHeat(
                        clamp(brakeSign * (driveRear - rrLongRequest) - rearPowertrainPerWheel, 0.0, rearFrictionLimit),
                        wheelAngularSpeedRr * WHEEL_RADIUS_METERS);
                }
            }
            finalFlMuLong = flMuLong;
            finalFrMuLong = frMuLong;
            finalRlMuLong = rlMuLong;
            finalRrMuLong = rrMuLong;
            finalFlMuLat = flMuLat;
            finalFrMuLat = frMuLat;
            finalRlMuLat = rlMuLat;
            finalRrMuLat = rrMuLat;
            finalFlLongLimit = flLongLimit;
            finalFrLongLimit = frLongLimit;
            finalRlLongLimit = rlLongLimit;
            finalRrLongLimit = rrLongLimit;
            finalFlLatLimit = flLatLimit;
            finalFrLatLimit = frLatLimit;
            finalRlLatLimit = rlLatLimit;
            finalRrLatLimit = rrLatLimit;
            finalRawFlLongRequest = rawFlLongRequest;
            finalRawFrLongRequest = rawFrLongRequest;
            finalRawRlLongRequest = rawRlLongRequest;
            finalRawRrLongRequest = rawRrLongRequest;
            finalFlLongRequest = flLongRequest;
            finalFrLongRequest = frLongRequest;
            finalRlLongRequest = rlLongRequest;
            finalRrLongRequest = rrLongRequest;
            finalBrakeDirection = subBrakeDirection;
            finalLongitudinalLoadTransfer = subLongitudinalLoadTransfer;
            finalFrontYawMoment = frontYawMoment;
            finalRearYawMoment = rearYawMoment;
            finalDownforce = subDownforce;
            finalDragForce = dragForce;
            finalFrontSaturation = Math.max(flDemand, frDemand);
            finalRearSaturation = Math.max(rlDemand, rrDemand);
        }

        effectiveThrottle = effectiveControlTelemetry.throttle();
        effectiveBrake = effectiveControlTelemetry.brake();
        reconcilePowerLimitedErsEnergy(requestedIceDriveEnergyJoules, requestedPositiveErsEnergyJoules, requestedNegativeErsEnergyJoules, actualPositiveDriveEnergyJoules, PHYSICS_DT);

        double newKineticEnergy = 0.5 * carMassKg * (velocityLong * velocityLong + velocityLat * velocityLat) + 0.5 * yawInertia * yawRate * yawRate;
        double recoveredWheelEnergy = recoverWheelspin ? Math.max(0.0, rearSpinEnergyBefore - rearWheelRotationalEnergy()) : 0.0;
        double allowedEnergy = previousKineticEnergy + driveWorkJoules + recoveredWheelEnergy;
        if (newKineticEnergy > allowedEnergy && newKineticEnergy > 0.0) {
            double energyScale = Math.sqrt(allowedEnergy / newKineticEnergy);
            velocityLong *= energyScale;
            velocityLat *= energyScale;
            yawRate *= energyScale;
            yawDelta *= energyScale;
        }
        if (!canApplyDrive && brake == 0.0 && !recoverWheelspin) {
            double settlingGain = VehiclePhysics.nearStationarySettlingGain(
                Math.hypot(velocityLong, velocityLat), PHYSICS_DT);
            velocityLong *= 1.0 - settlingGain * 0.35;
            velocityLat *= 1.0 - settlingGain * 0.70;
            yawRate *= 1.0 - settlingGain * 0.85;
        }
        debugVelocityLong = velocityLong;
        debugVelocityLat = velocityLat;
        debugDriveForce = driveWorkJoules > 0.0 ? driveWorkJoules / PHYSICS_DT : 0.0;
        debugDragForce = finalDragForce;
        debugFlLatForce = finalFlLatForce;
        debugFrLatForce = finalFrLatForce;
        debugRlLatForce = finalRlLatForce;
        debugRrLatForce = finalRrLatForce;
        debugFlLongForce = finalFlLongForce;
        debugFrLongForce = finalFrLongForce;
        debugRlLongForce = finalRlLongForce;
        debugRrLongForce = finalRrLongForce;
        debugFlLoad = finalFlLoad;
        debugFrLoad = finalFrLoad;
        debugRlLoad = finalRlLoad;
        debugRrLoad = finalRrLoad;
        debugFlDemand = finalFlDemand;
        debugFrDemand = finalFrDemand;
        debugRlDemand = finalRlDemand;
        debugRrDemand = finalRrDemand;
        debugFlSlipAngle = finalFlSlipAngle;
        debugFrSlipAngle = finalFrSlipAngle;
        debugRlSlipAngle = finalRlSlipAngle;
        debugRrSlipAngle = finalRrSlipAngle;
        debugDownforce = finalDownforce;
        setYRot(getYRot() + (float) Math.toDegrees(yawDelta));
        updateFrontSteeringOffGripRelief(finalFrontSaturation, finalRearSaturation,
            finalFlSlipAngle, finalFrSlipAngle, finalRlSlipAngle, finalRrSlipAngle,
            velocityLong, yawRate, wheelbase);
        if (!rollbackReplay) tickFrontUndersteerWarning(finalFrontSaturation, finalRearSaturation, speedMetersPerSecond);

        double frontSlipAngle = Math.abs(finalFlSlipAngle) >= Math.abs(finalFrSlipAngle) ? finalFlSlipAngle : finalFrSlipAngle;
        double rearSlipAngle = Math.abs(finalRlSlipAngle) >= Math.abs(finalRrSlipAngle) ? finalRlSlipAngle : finalRrSlipAngle;
        double frontExcess = Math.max(0.0, finalFrontSaturation - 1.0);
        double rearExcess = Math.max(0.0, finalRearSaturation - 1.0);
        double slipMetric = Math.abs(frontSlipAngle) * 0.7 + Math.abs(rearSlipAngle) * 0.9 + frontExcess + rearExcess;
        double steeringWear = Math.abs(steeringAngle) / Math.max(Math.toRadians(1.0), lowSpeedSteerAngle);
        tyreSlip = Math.max(tyreSlip, Math.min(1.0, slipMetric * Math.min(1.0, speedMetersPerSecond / 18.0)));
        if (recoverWheelspin || ((clutchOpposesTravel || drivenSlipMode) && throttle > 0.0)) {
            double rearLongitudinalSlip = Math.max(finalRlScrubSpeed, finalRrScrubSpeed)
                / Math.max(3.0, speedMetersPerSecond);
            tyreSlip = Math.max(tyreSlip, Math.min(1.0, rearLongitudinalSlip));
        }
        {
            // The local solver owns tyre evolution along with the rest of driving physics.
            tickTyreCondition(
                speedMetersPerSecond,
                surface,
                flMoisture, frMoisture, rlMoisture, rrMoisture,
                steeringWear,
                brakePressureInput,
                clamp(brakeFrontBias + brakeBiasTrim, 0.0, 1.0),
                maxBrakeForce,
                requestedNegativeErsEnergyJoules / PHYSICS_DT,
                eraBalance, overrideActive && speedMetersPerSecond < 8.0,
                new WheelWearSample(finalFlDemand, finalFlSlipAngle, finalFlLongForce, finalFlLatForce, finalFlLoad, totalFlScrubPower / PHYSICS_SUBSTEPS, wheelAngularSpeedFl * WHEEL_RADIUS_METERS,
                    totalFlLateralWork / PHYSICS_SUBSTEPS, totalFlSweepWork / PHYSICS_SUBSTEPS, totalFlBrakeHeat / PHYSICS_SUBSTEPS),
                new WheelWearSample(finalFrDemand, finalFrSlipAngle, finalFrLongForce, finalFrLatForce, finalFrLoad, totalFrScrubPower / PHYSICS_SUBSTEPS, wheelAngularSpeedFr * WHEEL_RADIUS_METERS,
                    totalFrLateralWork / PHYSICS_SUBSTEPS, totalFrSweepWork / PHYSICS_SUBSTEPS, totalFrBrakeHeat / PHYSICS_SUBSTEPS),
                new WheelWearSample(finalRlDemand, finalRlSlipAngle, finalRlLongForce, finalRlLatForce, finalRlLoad, totalRlScrubPower / PHYSICS_SUBSTEPS, wheelAngularSpeedRl * WHEEL_RADIUS_METERS,
                    totalRlLateralWork / PHYSICS_SUBSTEPS, 0.0, totalRlBrakeHeat / PHYSICS_SUBSTEPS),
                new WheelWearSample(finalRrDemand, finalRrSlipAngle, finalRrLongForce, finalRrLatForce, finalRrLoad, totalRrScrubPower / PHYSICS_SUBSTEPS, wheelAngularSpeedRr * WHEEL_RADIUS_METERS,
                    totalRrLateralWork / PHYSICS_SUBSTEPS, 0.0, totalRrBrakeHeat / PHYSICS_SUBSTEPS)
            );
            if (!eraBalance && !level().isClientSide() && !rollbackReplay) evaporateWheelContactWater(flContact, frContact, rlContact, rrContact,
                speedMetersPerSecond, tyreSlip, dynamicPhysics, brake > 0.0,
                finalFlScrubSpeed, finalFrScrubSpeed, finalRlScrubSpeed, finalRrScrubSpeed);
        }

        if (recordPhysics) {
            try {
                physicsTelemetryLogger.append(
                    new PhysicsTelemetryLogger.CarSample(level().getGameTime(), Math.hypot(velocityLong, velocityLat) * 3.6,
                        velocityLong, velocityLat, yawRate, steeringDemand, Math.toDegrees(steeringAngle), throttle, brake,
                        finalBrakeDirection, finalLongitudinalLoadTransfer, finalFrontYawMoment, finalRearYawMoment,
                        finalDownforce, !custom && isAbsEnabled(), tractionControl, absEnvelope, tractionControlEnvelope,
                        physicsPreset, keyboardSteering, onGround(), pedalThrottle, pedalBrake, surfaceSample),
                    new PhysicsTelemetryLogger.WheelSample(finalFlLoad, finalFlMuLong, finalFlMuLat, finalFlLongLimit, finalFlLatLimit,
                        finalRawFlLongRequest, finalFlLongRequest, relaxedFlLatForce, finalFlLongForce, finalFlLatForce, finalFlDemand,
                        Math.toDegrees(finalFlSlipAngle), wheelAngularSpeedFl, tyreTemperatureFlC, tyreCarcassTemperatureFlC, thermalTelemetrySamples[0]),
                    new PhysicsTelemetryLogger.WheelSample(finalFrLoad, finalFrMuLong, finalFrMuLat, finalFrLongLimit, finalFrLatLimit,
                        finalRawFrLongRequest, finalFrLongRequest, relaxedFrLatForce, finalFrLongForce, finalFrLatForce, finalFrDemand,
                        Math.toDegrees(finalFrSlipAngle), wheelAngularSpeedFr, tyreTemperatureFrC, tyreCarcassTemperatureFrC, thermalTelemetrySamples[1]),
                    new PhysicsTelemetryLogger.WheelSample(finalRlLoad, finalRlMuLong, finalRlMuLat, finalRlLongLimit, finalRlLatLimit,
                        finalRawRlLongRequest, finalRlLongRequest, relaxedRlLatForce, finalRlLongForce, finalRlLatForce, finalRlDemand,
                        Math.toDegrees(finalRlSlipAngle), wheelAngularSpeedRl, tyreTemperatureRlC, tyreCarcassTemperatureRlC, thermalTelemetrySamples[2]),
                    new PhysicsTelemetryLogger.WheelSample(finalRrLoad, finalRrMuLong, finalRrMuLat, finalRrLongLimit, finalRrLatLimit,
                        finalRawRrLongRequest, finalRrLongRequest, relaxedRrLatForce, finalRrLongForce, finalRrLatForce, finalRrDemand,
                        Math.toDegrees(finalRrSlipAngle), wheelAngularSpeedRr, tyreTemperatureRrC, tyreCarcassTemperatureRrC, thermalTelemetrySamples[3])
                );
            } catch (IOException exception) {
                LOGGER.error("Stopping physics telemetry after write failure for car {}", getUUID(), exception);
                try {
                    stopPhysicsTelemetry();
                } catch (IOException closeException) {
                    LOGGER.error("Failed to close physics telemetry for car {}", getUUID(), closeException);
                }
            }
        }

        forward = Vec3.directionFromRotation(0.0f, getYRot());
        right = new Vec3(forward.z, 0.0, -forward.x);
        double newY = onGround() ? LooseSurfacePhysics.bumpVelocity(
            surface == SurfaceProfile.SAND || surface == SurfaceProfile.GRAVEL,
            Math.hypot(velocityLong, velocityLat), tickCount, getUUID().hashCode()) : delta.y - 0.04;
        delta = new Vec3(
            (forward.x * velocityLong + right.x * velocityLat) / 20.0,
            newY,
            (forward.z * velocityLong + right.z * velocityLat) / 20.0
        );
        Vec3 unclampedDelta = delta;
        delta = clampHorizontalMovement(delta, MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK);
        if (!rollbackReplay && delta != unclampedDelta) {
            logMovementWarning("physics output clamped", position(), unclampedDelta, delta, throttle, brake, steering, surface);
        }

        setDeltaMovement(delta);
        blockImpactIncoming = delta;
        Vec3 beforeMove = position();
        lastTerrainPositionCorrectionY = 0.0;
        Vec3 actualMovement = moveWithPreemptiveClimb(delta);
        double groundSnapDelta = snapToNearbyGround(delta, actualMovement);
        if (groundSnapDelta < 0.0) {
            actualMovement = actualMovement.add(0.0, groundSnapDelta, 0.0);
        }
        double elevationDelta = actualMovement.y - delta.y - lastTerrainPositionCorrectionY;
        lastClimbDelta = actualMovement.y;
        lastGroundSnapDelta = groundSnapDelta;
        double actualHorizontalSpeed = actualMovement.horizontalDistance() * 20.0;
        if (Math.abs(elevationDelta) > 1.0E-4 && actualHorizontalSpeed > 1.0E-4) {
            double horizontalKineticEnergy = 0.5 * carMassKg * actualHorizontalSpeed * actualHorizontalSpeed;
            double adjustedHorizontalKineticEnergy = Math.max(0.0, horizontalKineticEnergy - carMassKg * GRAVITY * elevationDelta);
            double adjustedHorizontalSpeed = Math.sqrt(2.0 * adjustedHorizontalKineticEnergy / carMassKg);
            double speedScale = adjustedHorizontalSpeed / actualHorizontalSpeed;
            actualMovement = new Vec3(actualMovement.x * speedScale, actualMovement.y, actualMovement.z * speedScale);
        }
        double carriedVerticalMovement = VehiclePhysics.carriedVerticalMovement(
            delta.y, actualMovement.y, onGround(), maxUpStep());
        Vec3 unclampedActualMovement = actualMovement;
        actualMovement = clampHorizontalMovement(actualMovement, MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK);
        if (!rollbackReplay && actualMovement != unclampedActualMovement) {
            logMovementWarning("actual movement clamped", beforeMove, unclampedActualMovement, actualMovement, throttle, brake, steering, surface);
        }
        reconcileBlockedContactRotation(delta, actualMovement, yawDelta);
        double requestedActualDelta = Math.abs(unclampedActualMovement.horizontalDistance() - delta.horizontalDistance());
        if (!rollbackReplay && requestedActualDelta > 1.0 && unclampedActualMovement.horizontalDistance() > MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK) {
            logMovementWarning("movement/collision discrepancy", beforeMove, delta, unclampedActualMovement, throttle, brake, steering, surface);
        }
        setDeltaMovement(new Vec3(actualMovement.x, carriedVerticalMovement, actualMovement.z));
        if (level().isClientSide() && preemptiveBarrierNormal.lengthSqr() > 0) {
            setDeltaMovement(bounceFromBarrier(preemptiveBarrierVelocity, preemptiveBarrierNormal,
                barrierApproachFactor(preemptiveBarrierNormal, preemptiveBarrierVelocity)));
        }
        if (pendingCarContact != null) {
            resolveCarContact(pendingCarContact, carContactIncoming, !level().isClientSide() && !rollbackReplay);
        }
        if (!rollbackReplay) {
            handleEntityImpacts(beforeMove, actualMovement);
            processRaceTimingMovement(beforeMove, actualMovement);
        }


        double newSpeed = Math.sqrt(actualMovement.x * actualMovement.x + actualMovement.z * actualMovement.z);
        int rpm = engineRpm;
        if (eraBalance && gear != NEUTRAL_GEAR && !forwardClutchSlipping && !clutchOpposesTravel) {
            double wheelSpeed = drivenAxleSpeedInGear(velocityLong, reverseGear) / 20.0;
            double coupledRpm = Math.max(profile.idleRpm(), wheelRpm(wheelSpeed, gearTopSpeed, profile));
            if (reverseGear) {
                coupledRpm = VehiclePhysics.slippingClutchRpm(getRpm(), coupledRpm, PHYSICS_DT);
            } else if (dynamicDrive) {
                coupledRpm = limitCoupledRpmChange(getRpm(), coupledRpm);
            }
            rpm = clampRpm(coupledRpm, profile);
        }
        if (clutchReleaseTicks > 0) {
            clutchReleaseTicks--;
            if (clutchReleaseTicks == 0) {
                clutchReleaseRpm = 0;
            }
        }
        entityData.set(SPEED, (float)(newSpeed * 72.0));
        entityData.set(RPM, rpm);
        harvestErsFromBraking(horizontalSpeed, newSpeed, brake, surface);
        entityData.set(TYRE_SLIP, (float) Math.max(0.0, Math.min(1.0, tyreSlip)));
        entityData.set(TYRE_SCRUB_SPEED_FL, (dynamicPhysics || eraBalance || drivenSlipMode) ? (float) finalFlScrubSpeed : 0.0f);
        entityData.set(TYRE_SCRUB_SPEED_FR, (dynamicPhysics || eraBalance || drivenSlipMode) ? (float) finalFrScrubSpeed : 0.0f);
        recoveringDrivenWheelspin = !reverseGear && (drivenSlipMode || recoverWheelspin)
            && (wheelAngularSpeedRl * WHEEL_RADIUS_METERS - debugRlPatchLongitudinalSpeed > 0.05
                || wheelAngularSpeedRr * WHEEL_RADIUS_METERS - debugRrPatchLongitudinalSpeed > 0.05);
        entityData.set(TYRE_SCRUB_SPEED_RL, (dynamicPhysics || eraBalance || drivenSlipMode || recoverWheelspin) ? (float) finalRlScrubSpeed : 0.0f);
        entityData.set(TYRE_SCRUB_SPEED_RR, (dynamicPhysics || eraBalance || drivenSlipMode || recoverWheelspin) ? (float) finalRrScrubSpeed : 0.0f);
        if (pendingCarContact != null || level().isClientSide() && reportedBarrierContact) entityData.set(SPEED,
            (float) (getDeltaMovement().horizontalDistance() * VehiclePhysics.KMH_PER_BLOCK_PER_TICK));
        updateTyreContactEffects();
        updateEngineSoundPower();
        previousHorizontalSpeed = horizontalSpeed;
    }

    /** The server movement-to-record pipeline, shared with deterministic in-world capture tests. */
    private LapTyreSample sampleLapTyres() {
        if (!usesTyreCondition() || !hasTyres()) return null;
        return LapTyreSample.capture(
            new double[] {tyreTemperatureFlC, tyreTemperatureFrC, tyreTemperatureRlC, tyreTemperatureRrC},
            new double[] {tyreCarcassTemperatureFlC, tyreCarcassTemperatureFrC, tyreCarcassTemperatureRlC, tyreCarcassTemperatureRrC},
            new double[] {debugFlSlipAngle, debugFrSlipAngle, debugRlSlipAngle, debugRrSlipAngle},
            inputUsesKeyboardSteeringTuning);
    }

    void processRaceTimingMovement(Vec3 beforeMove, Vec3 actualMovement) {
        if (!level().isClientSide()) {
            Vec3 observedMovement = position().subtract(beforeMove);
            if (lastRaceTimingPosition != null && lastRaceTimingPosition.distanceToSqr(beforeMove) > 1e-8) {
                invalidateLap("unobserved position change");
                pendingSurveyCrossing = null;
                if (surveyCompensator != null) surveyCompensator.reset();
            }
            lastRaceTimingPosition = position();
            if (actualMovement.lengthSqr() > 80 * 80 || observedMovement.lengthSqr() > 80 * 80) {
                invalidateLap("position discontinuity");
                if (surveyCompensator != null) surveyCompensator.reset();
                return;
            }
            SurveyRouteRuntime.recordMovement(this);
            startDrivingLapAttempt(beforeMove, actualMovement);
            if (lapStartedAt >= 0.0) lapMovementMeters += actualMovement.horizontalDistance();
            lapProfileCollector.sample(new com.openwheelracing.content.track.survey.SurveyRouteModel.Point(getX(), getY(), getZ()), Math.toRadians(getYRot() + 90.0F), preciseGameTime(1.0), actualMovement.horizontalDistance() * 72.0);
            if (surveySplits != null && level() instanceof ServerLevel serverLevel) {
                sampleSurveySplits(serverLevel, actualMovement.horizontalDistance());
            }
            if (lapTelemetryRecorder.active()) {
                if (lapProfileCollector.latest().active()) {
                    lapTelemetryRecorder.sample(acceptedClientMotion.active() ? (long) Math.floor(preciseGameTime(1.0)) : level().getGameTime(),
                        preciseGameTime(1.0), lapProfileCollector.latest(), position(), actualMovement.horizontalDistance() * 72.0);
                } else {
                    lapTelemetryRecorder.sampleUntracked(acceptedClientMotion.active() ? (long) Math.floor(preciseGameTime(1.0))
                        : level().getGameTime(), getX(), getY(), getZ(), actualMovement.horizontalDistance() * 72.0);
                }
            }
            if (horizontalCollision && lapStartedAt >= 0.0) lapProfileCollector.recordImpact();
            prepareSurveyCompensation();
            double heading = observedMovement.horizontalDistanceSqr() > 1e-8
                ? Math.atan2(observedMovement.z, observedMovement.x) : Math.toRadians(getYRot() + 90.0F);
            java.util.Optional<com.openwheelracing.content.race.ContinuousLapCoverage.Crossing> recovery = java.util.Optional.empty();
            if (surveyCompensator != null) {
                recovery = surveyCompensator.observeMovement(beforeMove, position(), preciseGameTime(1), heading);
            }
            if (recovery.isPresent()) {
                pendingSurveyCrossing = recovery.get();
                pendingSurveyCrossingAt = level().getGameTime();
            }
            long serial = finishCrossingSerial;
            scanTrackStartFinishLine(beforeMove, observedMovement);
            if (!acceptedPositionMovement) {
                scanVirtualMarkerLines(beforeMove, observedMovement);
                scanStewardTimingLines(beforeMove, observedMovement);
                tickPitLaneTiming(beforeMove);
            }
            if (finishCrossingSerial != serial) pendingSurveyCrossing = null;
            else if (pendingSurveyCrossing != null) recoverSurveyLap(pendingSurveyCrossing, beforeMove);
        }
    }

    /** Called only after vanilla has finalized an accepted vehicle position packet. */
    public void onAcceptedVehiclePosition(Vec3 before) {
        if (level().isClientSide() || !supportsLapTiming() || entityData.get(RECOVERING)) return;
        Vec3 movement = position().subtract(before);
        if (movement.lengthSqr() <= 1e-12) return;
        acceptedPositionMovement = true;
        try { processRaceTimingMovement(before, movement); }
        finally { acceptedPositionMovement = false; }
    }

    private void prepareSurveyCompensation() {
        if (!(level() instanceof ServerLevel level)) return;
        var driver = lapTimingDriver();
        var track = TrackDefinitionsData.get(level).activeTrack(level.dimension().identifier().toString()).orElse(null);
        var route = track == null ? null : TrackSurveyData.get(level).get(track.trackId()).orElse(null);
        var line = track == null ? null : track.startFinish().orElse(null);
        long session = OWRLapRecords.get(level).getActiveSessionId();
        UUID owner = driver == null ? null : driver.id();
        if (route != compensationRoute || line != compensationLine || !java.util.Objects.equals(owner, compensationDriver) || session != compensationSession) {
            pendingSurveyCrossing = null;
            compensationRoute = route; compensationLine = line; compensationDriver = owner; compensationSession = session;
            surveyCompensator = route != null && Double.isFinite(route.length()) && route.length() > 0 && route.nodes().size() >= 2 && line != null && owner != null
                ? new com.openwheelracing.content.race.SurveyLapCompensator(route, line) : null;
        }
    }

    private void recoverSurveyLap(com.openwheelracing.content.race.ContinuousLapCoverage.Crossing crossing, Vec3 beforeMove) {
        if (!(level() instanceof ServerLevel level) || isCheckpointCheckEnabled() || configuredFinishLocked
            || !com.openwheelracing.content.race.weekend.GrandPrixWeekendService.allowsLapRecording(level)) return;
        var driver = lapTimingDriver();
        if (driver == null || lapDriverId == null || !lapDriverId.equals(driver.id()) || lapStartedAt < 0
            || !LapAttemptRules.validStart(lapTimerArmed, lapStartEligible)) return;
        var line = compensationLine;
        Vec3 movement = position().subtract(beforeMove);
        double nx = Math.cos(line.headingRadians()), nz = Math.sin(line.headingRadians());
        var intersection = TrackGeometry.crossing(beforeMove, position(), line.left(), line.right());
        boolean preciseBoundary = intersection.isPresent() && movement.x * nx + movement.z * nz > 0;
        double time = preciseBoundary ? preciseGameTime(intersection.orElseThrow().movementT()) : crossing.tick();
        if (!preciseBoundary) {
            // Let a nearby geometric finish win before committing a route-only estimate.
            // Never credit a route projection that is still on the approach side of the line.
            double cx = (line.left().x() + line.right().x()) / 2, cz = (line.left().z() + line.right().z()) / 2;
            if (level.getGameTime() - pendingSurveyCrossingAt < 4 || (getX() - cx) * nx + (getZ() - cz) * nz < 0) return;
        }
        int elapsed = elapsedMillisAt(time);
        if (LapAttemptRules.shouldDiscard(elapsed, lapMovementMeters) || elapsed <= OWRRaceControlState.get(level).getMinimumValidLapTicks() * 50) return;
        BlockPos pos = BlockPos.containing((line.left().x() + line.right().x()) / 2,
            (line.left().y() + line.right().y()) / 2, (line.left().z() + line.right().z()) / 2);
        boolean preciseInterval = preciseBoundary && lapTimerArmed && !estimatedLapStart;
        if (preciseBoundary) {
            if (!lapTimerArmed) estimatedLapStart = true;
            surveyRecoveryBoundary = true;
            try { if (!completeLap(pos, level.getGameTime(), time)) return; }
            finally { surveyRecoveryBoundary = false; }
            recordOvertakeCrossing("track:start_finish", time);
        } else recordSurveyCompensatedLap(level, driver, pos, time);
        finishCrossingSerial++;
        configuredFinishLocked = true;
        startLap(time, null);
        estimatedLapStart = !preciseBoundary;
        if (preciseInterval) messageDriver(Component.translatable("message.openwheelracing.lap_recovered_precise"));
    }

    private void recordSurveyCompensatedLap(ServerLevel level, LapTimingDriver driver, BlockPos pos, double crossingTime) {
        int millis = Math.max(1, elapsedMillisAt(crossingTime));
        var car = new OWRLapRecords.CarSnapshot(setup.power(), setup.grip(), setup.aero(), setup.gearing(),
            Math.round(getDamagePercent()), Math.round(getTyreWearPercent()), isAbsEnabled(),
            getTyreType().name(), Math.round(entityData.get(BOP_WEIGHT_MULTIPLIER) * 100),
            Math.round(entityData.get(BOP_POWER_MULTIPLIER) * 100), lapMovementMeters);
        OWRLapRecords records = OWRLapRecords.get(level);
        var record = records.recordCompensatedLap(driver.id(), driver.name(), millis, level.getGameTime(),
            level.dimension().identifier().toString(), pos.asLong(), car);
        lapTelemetryRecorder.sampleFinish(crossingTime, lapProfileCollector.latest(), position(), getSpeedKmh());
        lapTelemetryRecorder.finish(record.id(), millis).ifPresent(snapshot -> LapTelemetryStore.save(level.getServer(), snapshot));
        reconcileLiveRaceLapCount(level, records, driver.id(), driver.kind());
        entityData.set(COMPLETED_LAP_TICKS, millis);
        entityData.set(COMPLETED_LAP_LINGER_TICKS, COMPLETED_LAP_LINGER_DURATION);
        messageDriver(Component.translatable("message.openwheelracing.lap_compensated"));
    }

    private void reconcileBlockedContactRotation(Vec3 requestedMovement, Vec3 actualMovement, double appliedYawDelta) {
        // When steering away from any wall (track barrier OR vanilla solid wall/pillar),
        // preserve the driver's escape rotation so the car does not stay stuck to the wall.
        if (horizontalCollision && Math.abs(appliedYawDelta) > 1.0E-7) {
            double normalX = preemptiveBarrierNormal.x;
            double normalZ = preemptiveBarrierNormal.z;
            if (normalX * normalX + normalZ * normalZ <= 1.0E-6) {
                normalX = actualMovement.x - requestedMovement.x;
                normalZ = actualMovement.z - requestedMovement.z;
            }
            double normalLen = Math.hypot(normalX, normalZ);
            if (normalLen > 1.0E-6) {
                normalX /= normalLen;
                normalZ /= normalLen;
                double curRad = Math.toRadians(getYRot());
                double prevRad = curRad - appliedYawDelta;
                double curDot = -Math.sin(curRad) * normalX + Math.cos(curRad) * normalZ;
                double prevDot = -Math.sin(prevRad) * normalX + Math.cos(prevRad) * normalZ;
                if (curDot > prevDot + 1.0E-6) {
                    yawRate *= 0.5;
                    return;
                }
            }
        }
        double retainedYawDelta = VehiclePhysics.contactYawDelta(appliedYawDelta,
            requestedMovement.horizontalDistance(), actualMovement.horizontalDistance(),
            horizontalCollision, actualMovement.horizontalDistance() * 20.0);
        setYRot(getYRot() + (float) Math.toDegrees(retainedYawDelta - appliedYawDelta));
        if (!horizontalCollision) {
            return;
        }
        double requestedDistance = requestedMovement.horizontalDistance();
        if (requestedDistance < 1.0E-5) {
            return;
        }
        double actualDistance = actualMovement.horizontalDistance();
        double blockedFraction = 1.0 - actualDistance / requestedDistance;
        if (blockedFraction <= 1.0E-4) {
            return;
        }
        double settlingGain = VehiclePhysics.blockedContactSettlingGain(blockedFraction, PHYSICS_DT);
        yawRate *= 1.0 - settlingGain;
    }

    private void evaporateWheelContactWater(Vec3 fl, Vec3 fr, Vec3 rl, Vec3 rr,
                                            double speedMetersPerSecond, double slip,
                                            boolean dynamicPhysics, boolean braking,
                                            double flScrubSpeed, double frScrubSpeed,
                                            double rlScrubSpeed, double rrScrubSpeed) {
        if (!(level() instanceof ServerLevel serverLevel)) return;
        java.util.Set<Long> driedByLockup = braking && onGround()
            ? evaporateLockedWheelContactWater(serverLevel, new Vec3[] {fl, fr, rl, rr},
                new double[] {debugFlPatchLongitudinalSpeed, debugFrPatchLongitudinalSpeed,
                    debugRlPatchLongitudinalSpeed, debugRrPatchLongitudinalSpeed})
            : java.util.Set.of();
        if (dynamicPhysics) {
            evaporateDynamicWheelContactWater(serverLevel,
                new Vec3[] {rl, rr, fl, fr},
                new double[] {tyreTemperatureRlC, tyreTemperatureRrC, tyreTemperatureFlC, tyreTemperatureFrC},
                new double[] {rlScrubSpeed, rrScrubSpeed, flScrubSpeed, frScrubSpeed},
                new double[] {wheelAngularSpeedRl, wheelAngularSpeedRr, wheelAngularSpeedFl, wheelAngularSpeedFr},
                new double[] {debugRlPatchLongitudinalSpeed, debugRrPatchLongitudinalSpeed,
                    debugFlPatchLongitudinalSpeed, debugFrPatchLongitudinalSpeed}, driedByLockup);
            return;
        }
        Vec3[] contacts = {fl, fr, rl, rr};
        double[] temperatures = {tyreTemperatureFlC, tyreTemperatureFrC, tyreTemperatureRlC, tyreTemperatureRrC};
        long first = Long.MIN_VALUE;
        long second = Long.MIN_VALUE;
        int accepted = 0;
        for (int i = 0; i < contacts.length && accepted < 2; i++) {
            BlockPos pos = BlockPos.containing(contacts[i].x, getBoundingBox().minY - 0.05, contacts[i].z);
            long packed = pos.asLong();
            if (packed == first || packed == second || driedByLockup.contains(packed)) continue;
            if (first == Long.MIN_VALUE) first = packed; else second = packed;
            com.openwheelracing.content.block.TrackMoisture moisture = com.openwheelracing.content.block.WettableTrack.moisture(serverLevel.getBlockState(pos));
            if (moisture == com.openwheelracing.content.block.TrackMoisture.DRY) continue;
            double dryingChance = com.openwheelracing.content.block.TrackVehicleDryingModel.dryingChance(
                moisture.level(), getTyreType(), temperatures[i], speedMetersPerSecond * 3.6, slip);
            if (serverLevel.random.nextDouble() < dryingChance
                    && com.openwheelracing.content.block.TrackDryingBudget.dryOneStage(serverLevel, pos)) accepted++;
        }
    }

    private void evaporateDynamicWheelContactWater(ServerLevel serverLevel, Vec3[] contacts,
                                                    double[] temperatures, double[] scrubSpeeds,
                                                    double[] angularSpeeds, double[] patchSpeeds,
                                                    java.util.Set<Long> driedByLockup) {
        java.util.Set<Long> visited = new java.util.HashSet<>();
        for (int i = 0; i < contacts.length; i++) {
            BlockPos pos = BlockPos.containing(
                contacts[i].x, getBoundingBox().minY - 0.05, contacts[i].z);
            if (driedByLockup.contains(pos.asLong()) || !visited.add(pos.asLong())) continue;
            com.openwheelracing.content.block.TrackMoisture moisture =
                com.openwheelracing.content.block.WettableTrack.moisture(serverLevel.getBlockState(pos));
            if (moisture == com.openwheelracing.content.block.TrackMoisture.DRY) continue;
            double wheelSurfaceSpeed = Math.abs(angularSpeeds[i] * WHEEL_RADIUS_METERS);
            double effectiveContactSpeed = Math.max(wheelSurfaceSpeed, Math.abs(patchSpeeds[i]));
            double dryingChance = com.openwheelracing.content.block.TrackVehicleDryingModel.dynamicDryingChance(
                moisture.level(), getTyreType(), temperatures[i], effectiveContactSpeed, scrubSpeeds[i]);
            if (serverLevel.random.nextDouble() < dryingChance) {
                com.openwheelracing.content.block.TrackDryingBudget.dryOneStage(serverLevel, pos);
            }
        }
    }

    private void evaporateAcceptedLockupWater(ServerLevel serverLevel) {
        VehicleProfile profile = vehicleProfile();
        double halfTrackWidth = profile.trackWidth() * 0.5;
        double rearAxle = -profile.wheelbase() * profile.frontStaticWeight();
        double frontAxle = profile.wheelbase() + rearAxle;
        evaporateLockedWheelContactWater(serverLevel, new Vec3[] {
            getWheelSoundPosition(-halfTrackWidth, frontAxle), getWheelSoundPosition(halfTrackWidth, frontAxle),
            getWheelSoundPosition(-halfTrackWidth, rearAxle), getWheelSoundPosition(halfTrackWidth, rearAxle)
        }, new double[] {
            acceptedPatchLongitudinalSpeed(-halfTrackWidth, frontAxle, steeringAngle - FRONT_TOE_OUT),
            acceptedPatchLongitudinalSpeed(halfTrackWidth, frontAxle, steeringAngle + FRONT_TOE_OUT),
            acceptedPatchLongitudinalSpeed(-halfTrackWidth, rearAxle, REAR_TOE_IN),
            acceptedPatchLongitudinalSpeed(halfTrackWidth, rearAxle, -REAR_TOE_IN)
        });
    }

    private double acceptedPatchLongitudinalSpeed(double localX, double localZ, double wheelSteering) {
        return VehiclePhysics.wheelPatchVelocity(
            debugVelocityLong, debugVelocityLat, yawRate, localX, localZ, wheelSteering).longitudinal();
    }

    private java.util.Set<Long> evaporateLockedWheelContactWater(ServerLevel serverLevel, Vec3[] contacts, double[] patchSpeeds) {
        double[] angularSpeeds = {wheelAngularSpeedFl, wheelAngularSpeedFr, wheelAngularSpeedRl, wheelAngularSpeedRr};
        java.util.Map<BlockPos, Double> chances = new java.util.HashMap<>();
        for (int i = 0; i < contacts.length; i++) {
            double surfaceSpeed = angularSpeeds[i] * WHEEL_RADIUS_METERS;
            double chance = com.openwheelracing.content.block.TrackVehicleDryingModel.lockupDryingChance(
                1, patchSpeeds[i], surfaceSpeed);
            if (chance <= 0.0) continue;
            BlockPos pos = BlockPos.containing(contacts[i].x, getBoundingBox().minY - 0.05, contacts[i].z);
            int moisture = com.openwheelracing.content.block.WettableTrack.moisture(serverLevel.getBlockState(pos)).level();
            if (moisture == 0) continue;
            chance = com.openwheelracing.content.block.TrackVehicleDryingModel.lockupDryingChance(
                moisture, patchSpeeds[i], surfaceSpeed);
            chances.merge(pos, chance, Math::max);
        }
        java.util.Set<Long> dried = new java.util.HashSet<>();
        for (var entry : chances.entrySet()) {
            if (serverLevel.random.nextDouble() < entry.getValue()
                    && com.openwheelracing.content.block.TrackDryingBudget.dryOneStage(serverLevel, entry.getKey())) {
                dried.add(entry.getKey().asLong());
            }
        }
        return dried;
    }

    private void logMovementWarning(String reason, Vec3 before, Vec3 requested, Vec3 actual, double throttle, double brake, double steering, SurfaceProfile surface) {
        if (level().isClientSide()) {
            return;
        }
        long time = level().getGameTime();
        if (time - lastMovementWarningAt < 20L) {
            return;
        }
        lastMovementWarningAt = time;
        LOGGER.warn("OWR car movement warning reason={} id={} passenger={} pos={} before={} requested={} actual={} input=({}, {}, {}) gear={} surface={} collision=({}, {}) onGround={} speedKmh={} delta={}",
            reason,
            getId(),
            getControllingPassenger() == null ? "none" : getControllingPassenger().getScoreboardName(),
            blockPosition(),
            before,
            requested,
            actual,
            throttle,
            brake,
            steering,
            getGear(),
            surface,
            horizontalCollision,
            verticalCollision,
            onGround(),
            getSpeedKmh(),
            getDeltaMovement());
    }

    private Vec3 clampHorizontalMovement(Vec3 movement, double maxHorizontalDistance) {
        double horizontalDistance = movement.horizontalDistance();
        if (Double.isFinite(horizontalDistance) && horizontalDistance <= maxHorizontalDistance) {
            return movement;
        }
        if (!Double.isFinite(horizontalDistance) || horizontalDistance <= 1.0E-6) {
            return new Vec3(0.0, movement.y, 0.0);
        }
        double scale = maxHorizontalDistance / horizontalDistance;
        return new Vec3(movement.x * scale, movement.y, movement.z * scale);
    }

    private double slipstreamStrength() {
        Vec3 ownVelocity = getDeltaMovement();
        double ownSpeed = ownVelocity.horizontalDistance() * 20;
        if (ownSpeed <= 10) return 0;
        Vec3 ownDirection = new Vec3(ownVelocity.x, 0, ownVelocity.z).normalize();
        double strongest = 0;
        for (Entity entity : level().getEntities(this, getBoundingBox().inflate(SlipstreamPhysics.RANGE),
                e -> e instanceof OpenwheelCarEntity && e.isAlive() && !e.isRemoved())) {
            var leader = (OpenwheelCarEntity) entity;
            if (leader.isRecoveryActive() || leader.isDrivingSuspended()) continue;
            Vec3 velocity = leader.getDeltaMovement();
            double speed = velocity.horizontalDistance() * 20;
            if (speed <= 10) continue;
            Vec3 direction = new Vec3(velocity.x, 0, velocity.z).normalize();
            var pose = level().isClientSide() ? leader.remoteContactPose()
                : new RemoteCarPose.Pose(leader.getX(), leader.getY(), leader.getZ(), leader.getYRot());
            Vec3 offset = new Vec3(pose.x() - getX(), pose.y() - getY(), pose.z() - getZ());
            double behind = offset.dot(direction);
            double lateral = offset.x * direction.z - offset.z * direction.x;
            double strength = SlipstreamPhysics.strength(behind, lateral, offset.y,
                ownDirection.dot(direction), ownSpeed, speed);
            if (strength <= strongest) continue;
            var obstruction = level().clip(new net.minecraft.world.level.ClipContext(
                position().add(0, .7, 0), new Vec3(pose.x(), pose.y() + .7, pose.z()),
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, this));
            if (obstruction.getType() == net.minecraft.world.phys.HitResult.Type.MISS) strongest = strength;
        }
        return strongest;
    }

    private Vec3 moveWithPreemptiveClimb(Vec3 requestedMovement) {
        Vec3 beforeMove = position();
        preemptiveBarrierNormal = Vec3.ZERO;
        preemptiveBarrierVelocity = Vec3.ZERO;
        reportedBarrierContact = false; barrierRequestedMovement = Vec3.ZERO;
        BarrierContact barrierContact = firstBarrierContact(beforeMove, requestedMovement);
        CarContact vehicleContact = firstCarContact(beforeMove, requestedMovement, requestedMovement, .015);
        if (vehicleContact != null && (barrierContact == null || vehicleContact.time() < barrierContact.time())) {
            pendingCarContact = vehicleContact;
            carContactIncoming = requestedMovement;
            carContactYawRate = yawRate;
            reportedCarContact = true;
            double travel = Math.max(0, vehicleContact.time() - 1.0E-4);
            move(MoverType.SELF, requestedMovement.scale(travel));
            Vec3 resolved = carContactResponse(vehicleContact, requestedMovement);
            Vec3 otherVel = vehicleContact.other().isDrivingSuspended() ? Vec3.ZERO : vehicleContact.other().getDeltaMovement();
            continueCarContactMovement(resolved, otherVel, vehicleContact.other(), vehicleContact.normal(), 1.0 - travel);
            return position().subtract(beforeMove);
        }
        if (barrierContact != null) {
            reportedBarrierContact = true;
            barrierRequestedMovement = requestedMovement;
            barrierMovementHeading = getYRot();
            preemptiveBarrierNormal = barrierContact.normal();
            preemptiveBarrierLever = barrierContact.lever();
            preemptiveBarrierVelocity = new Vec3(requestedMovement.x, 0.0, requestedMovement.z);
            horizontalCollision = true;
            double travel = Math.max(0.0, barrierContact.time() - 1.0E-4);
            Vec3 movementToContact = barrierToContact(beforeMove, requestedMovement.scale(travel));
            setPos(beforeMove.x + movementToContact.x, beforeMove.y + movementToContact.y, beforeMove.z + movementToContact.z);
            // Resolve the remaining tick along the wall instead of visibly stopping at contact.
            Vec3 remaining = requestedMovement.scale(1.0 - travel);
            Vec3 slide = barrierSlideWithSeparation(remaining, barrierContact.normal(), barrierContact.time(), barrierContact.penetration());
            move(MoverType.SELF, slide);
            horizontalCollision = true;
            return position().subtract(beforeMove);
        }
        Vec3 terrainMovement = terrainFollowingMovement(beforeMove, requestedMovement);
        if (terrainMovement != null) {
            if (emptyShapeBlockIntersectsMovement(beforeMove, terrainMovement)) {
                return stopHorizontalAtEmptyShapeBlock(beforeMove, requestedMovement);
            }
            setPos(beforeMove.x + terrainMovement.x, beforeMove.y + terrainMovement.y, beforeMove.z + terrainMovement.z);
            horizontalCollision = false;
            verticalCollision = false;
            setOnGround(true);
            return terrainMovement;
        }
        if (emptyShapeBlockIntersectsMovement(beforeMove, requestedMovement)) {
            return stopHorizontalAtEmptyShapeBlock(beforeMove, requestedMovement);
        }
        move(MoverType.SELF, requestedMovement);
        return position().subtract(beforeMove);
    }

    private BarrierContact firstBarrierContact(Vec3 beforeMove, Vec3 movement) {
        return firstBarrierContact(beforeMove, movement, getYRot());
    }

    private BarrierContact firstBarrierContact(Vec3 beforeMove, Vec3 movement, float heading) {
        if (movement.horizontalDistanceSqr() < 1.0E-12) {
            return null;
        }
        AABB currentBounds = componentBoundingBox(this, heading).move(beforeMove.subtract(position()));
        AABB sweptBounds = currentBounds.minmax(currentBounds.move(movement));
        int x0 = (int) Math.floor(sweptBounds.minX);
        int x1 = (int) Math.floor(sweptBounds.maxX - 1.0E-6);
        int z0 = (int) Math.floor(sweptBounds.minZ);
        int z1 = (int) Math.floor(sweptBounds.maxZ - 1.0E-6);
        int y0 = (int) Math.floor(sweptBounds.minY);
        int y1 = (int) Math.floor(sweptBounds.maxY - 1.0E-6);
        BarrierContact best = null;
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = level().getBlockState(pos);
                    if (!state.is(OWRBlocks.BARRIER.get())) {
                        continue;
                    }
                    VoxelShape shape = state.getCollisionShape(level(), pos, CollisionContext.of(this));
                    if (shape.isEmpty()) {
                        continue;
                    }
                    AABB barrierBox = shape.bounds().move(pos);
                    ModularCollisionGeometry.Rectangle barrierRectangle = new ModularCollisionGeometry.Rectangle(
                        (barrierBox.minX + barrierBox.maxX) * 0.5,
                        (barrierBox.minZ + barrierBox.maxZ) * 0.5,
                        1.0, 0.0, 0.0, 1.0,
                        barrierBox.getXsize() * 0.5, barrierBox.getZsize() * 0.5);
                    for (CarComponentDefinition definition : COMPONENT_DEFINITIONS) {
                        AABB componentBox = definition.worldBox(this, heading).move(beforeMove.subtract(position()));
                        AABB sweptComponentBox = componentBox.minmax(componentBox.move(movement));
                        if (sweptComponentBox.maxY <= barrierBox.minY || sweptComponentBox.minY >= barrierBox.maxY) {
                            continue;
                        }
                        ModularCollisionGeometry.Rectangle component = definition.worldRectangle(this, heading);
                        component = new ModularCollisionGeometry.Rectangle(
                            component.centerX() + beforeMove.x - getX(), component.centerZ() + beforeMove.z - getZ(),
                            component.rightX(), component.rightZ(), component.forwardX(), component.forwardZ(),
                            Math.max(0.05, component.halfWidth() - BARRIER_COMPONENT_INSET),
                            Math.max(0.05, component.halfLength() - BARRIER_COMPONENT_INSET));
                        ModularCollisionGeometry.Contact contact = ModularCollisionGeometry.firstContact(
                            component, movement.x, movement.z, barrierRectangle);
                        if (contact == null || best != null && contact.time() >= best.time() - 1.0E-7) {
                            continue;
                        }
                        Vec3 normal = exposedBarrierNormal(pos, barrierBox, component, movement,
                            new Vec3(contact.normalX(), 0, contact.normalZ()));
                        if (normal != null) {
                            // Midpoint of the contacting support face, expressed relative to the car.
                            double rightDot = component.rightX() * normal.x + component.rightZ() * normal.z;
                            double forwardDot = component.forwardX() * normal.x + component.forwardZ() * normal.z;
                            double rx = Math.abs(rightDot) < 0.05 ? 0.0 : -Math.signum(rightDot) * component.halfWidth();
                            double rz = Math.abs(forwardDot) < 0.05 ? 0.0 : -Math.signum(forwardDot) * component.halfLength();
                            Vec3 lever = new Vec3(
                                component.centerX() - beforeMove.x + rx * component.rightX() + rz * component.forwardX(),
                                0.0,
                                component.centerZ() - beforeMove.z + rx * component.rightZ() + rz * component.forwardZ());
                            best = new BarrierContact(normal, contact.time(), lever, contact.penetration());
                        }
                    }
                }
            }
        }
        return best;
    }

    private Vec3 exposedBarrierNormal(BlockPos pos, AABB box, ModularCollisionGeometry.Rectangle component,
            Vec3 movement, Vec3 hint) {
        Vec3 best = null;
        double bestScore = -Double.MAX_VALUE;
        for (Direction face : Direction.Plane.HORIZONTAL) {
            // Adjacent barrier blocks are one wall: their shared faces cannot stop tangential scraping.
            if (level().getBlockState(pos.relative(face)).is(OWRBlocks.BARRIER.get())) continue;
            Vec3 normal = new Vec3(face.getStepX(), 0, face.getStepZ());
            double side = (component.centerX() - (box.minX + box.maxX) * .5) * normal.x
                + (component.centerZ() - (box.minZ + box.maxZ) * .5) * normal.z;
            if (side < -1e-8 || movement.dot(normal) >= -1e-8) continue;
            double score = normal.dot(hint);
            if (score > bestScore) { best = normal; bestScore = score; }
        }
        return best;
    }

    private record BarrierContact(Vec3 normal, double time, Vec3 lever, double penetration) {
    }

    private Vec3 stopHorizontalAtEmptyShapeBlock(Vec3 beforeMove, Vec3 requestedMovement) {
        horizontalCollision = true;
        if (Math.abs(requestedMovement.y) <= 1.0E-6) {
            return Vec3.ZERO;
        }
        move(MoverType.SELF, new Vec3(0.0, requestedMovement.y, 0.0));
        return position().subtract(beforeMove);
    }

    private boolean emptyShapeBlockIntersectsMovement(Vec3 beforeMove, Vec3 movement) {
        double horizontalDistance = movement.horizontalDistance();
        if (horizontalDistance < 1.0E-6) {
            return false;
        }
        int samples = Math.max(1, (int) Math.ceil(horizontalDistance / 0.20));
        for (int sample = 1; sample <= samples; sample++) {
            double t = sample / (double) samples;
            AABB footprint = getBoundingBox()
                .move(beforeMove.subtract(position()))
                .move(movement.x * t, 0.0, movement.z * t)
                .inflate(0.02, 0.0, 0.02);
            if (emptyShapeBlockIntersects(footprint)) {
                return true;
            }
        }
        return false;
    }

    private boolean emptyShapeBlockIntersects(AABB box) {
        int x0 = (int) Math.floor(box.minX);
        int x1 = (int) Math.floor(box.maxX - 1.0E-6);
        int z0 = (int) Math.floor(box.minZ);
        int z1 = (int) Math.floor(box.maxZ - 1.0E-6);
        int y0 = (int) Math.floor(box.minY);
        int y1 = (int) Math.floor(box.maxY - 1.0E-6);
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = level().getBlockState(pos);
                    if (state.is(OWRBlocks.TRACK_LIGHT_EMITTER.get())) {
                        continue;
                    }
                    VoxelShape shape = state.getCollisionShape(level(), pos, CollisionContext.of(this));
                    if (shape.isEmpty() && !state.isAir() && !state.canBeReplaced() && !isSoftCollisionBlock(state)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private Vec3 terrainFollowingMovement(Vec3 beforeMove, Vec3 requestedMovement) {
        return terrainFollowingMovement(beforeMove, requestedMovement, getYRot(), true);
    }

    private Vec3 terrainFollowingMovement(Vec3 beforeMove, Vec3 requestedMovement, float heading, boolean recordCorrection) {
        if (!onGround() || requestedMovement.horizontalDistanceSqr() < 1.0E-6) {
            return null;
        }
        double step = maxUpStep();
        AABB currentFootprint = terrainDetectionFootprint(beforeMove, heading);
        double currentFloor = footprintFloorHeight(currentFootprint, currentFootprint.minY - step - 0.15, currentFootprint.minY + 0.15);
        if (Double.isNaN(currentFloor)) {
            return null;
        }
        double snapCorrection = currentFootprint.minY - currentFloor;
        if (snapCorrection < 0.0 || snapCorrection > step + 0.15) {
            return null;
        }
        AABB targetFootprint = currentFootprint.move(requestedMovement.x, 0.0, requestedMovement.z);
        double targetFloor = footprintFloorHeight(targetFootprint, currentFloor - step - 0.15, currentFloor + step + 0.15);
        if (Double.isNaN(targetFloor)) {
            return null;
        }
        double floorDelta = targetFloor - currentFloor;
        if (floorDelta > step + 1.0E-4 || floorDelta < -step - 0.15) {
            return null;
        }
        if (floorDelta > TERRAIN_CLIMB_CLEARANCE && hasBlockingShapeAbove(currentFootprint, requestedMovement, targetFloor)) {
            return null;
        }
        double dyTotal = -snapCorrection + floorDelta;
        AABB targetBox = currentFootprint.move(requestedMovement.x, requestedMovement.y + dyTotal, requestedMovement.z);
        if (!level().noCollision(this, targetBox)) {
            for (VoxelShape shape : level().getBlockCollisions(this, targetBox)) {
                if (shape.max(Direction.Axis.Y) > targetFloor + step + 0.01) {
                    return null;
                }
            }
        }
        if (recordCorrection) lastTerrainPositionCorrectionY = -snapCorrection;
        return new Vec3(requestedMovement.x, requestedMovement.y + dyTotal, requestedMovement.z);
    }

    private AABB terrainDetectionFootprint(Vec3 worldPosition) {
        return terrainDetectionFootprint(worldPosition, getYRot());
    }

    private AABB terrainDetectionFootprint(Vec3 worldPosition, float heading) {
        Vec3 forward = Vec3.directionFromRotation(0.0f, heading);
        Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
        double halfX = Math.abs(right.x) * COMPONENT_BODY_HALF_WIDTH + Math.abs(forward.x) * COMPONENT_BODY_HALF_LENGTH;
        double halfZ = Math.abs(right.z) * COMPONENT_BODY_HALF_WIDTH + Math.abs(forward.z) * COMPONENT_BODY_HALF_LENGTH;
        AABB base = getBoundingBox().move(worldPosition.subtract(position()));
        double centerY = (base.minY + base.maxY) * 0.5;
        return new AABB(worldPosition.x - halfX, centerY - base.getYsize() * 0.5, worldPosition.z - halfZ,
            worldPosition.x + halfX, centerY + base.getYsize() * 0.5, worldPosition.z + halfZ);
    }

    private boolean hasBlockingShapeAbove(AABB currentFootprint, Vec3 requestedMovement, double targetFloor) {
        AABB sweptFootprint = new AABB(
            Math.min(currentFootprint.minX, currentFootprint.minX + requestedMovement.x),
            targetFloor + TERRAIN_CLIMB_CLEARANCE,
            Math.min(currentFootprint.minZ, currentFootprint.minZ + requestedMovement.z),
            Math.max(currentFootprint.maxX, currentFootprint.maxX + requestedMovement.x),
            targetFloor + maxUpStep() + TERRAIN_CLIMB_CLEARANCE,
            Math.max(currentFootprint.maxZ, currentFootprint.maxZ + requestedMovement.z)
        ).inflate(0.02, 0.0, 0.02);

        int x0 = (int) Math.floor(sweptFootprint.minX);
        int x1 = (int) Math.floor(sweptFootprint.maxX - 1.0E-6);
        int z0 = (int) Math.floor(sweptFootprint.minZ);
        int z1 = (int) Math.floor(sweptFootprint.maxZ - 1.0E-6);
        int y0 = (int) Math.floor(sweptFootprint.minY);
        int y1 = (int) Math.floor(sweptFootprint.maxY);
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    VoxelShape shape = level().getBlockState(pos).getCollisionShape(level(), pos, CollisionContext.of(this));
                    if (!shape.isEmpty() && shape.bounds().move(pos).intersects(sweptFootprint)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private double footprintFloorHeight(AABB box, double minY, double maxY) {
        double highest = Double.NaN;
        int x0 = (int) Math.floor(box.minX);
        int x1 = (int) Math.floor(box.maxX - 1.0E-6);
        int z0 = (int) Math.floor(box.minZ);
        int z1 = (int) Math.floor(box.maxZ - 1.0E-6);
        int y0 = (int) Math.floor(minY);
        int y1 = (int) Math.floor(maxY);
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    VoxelShape shape = level().getBlockState(pos).getCollisionShape(level(), pos, CollisionContext.of(this));
                    if (shape.isEmpty()) continue;
                    double h = pos.getY() + shape.max(Direction.Axis.Y);
                    if (h >= minY - 1.0E-4 && h <= maxY + 1.0E-4) {
                        highest = Double.isNaN(highest) ? h : Math.max(highest, h);
                    }
                }
            }
        }
        return highest;
    }

    private void clearHollowCollisionBlocks(boolean onlyAfterCollision) {
        if (!(level() instanceof ServerLevel serverLevel) || (onlyAfterCollision && !horizontalCollision && !verticalCollision)) {
            return;
        }
        for (BlockPos pos : BlockPos.betweenClosed(
            (int) Math.floor(getBoundingBox().minX) - 1,
            (int) Math.floor(getBoundingBox().minY),
            (int) Math.floor(getBoundingBox().minZ) - 1,
            (int) Math.floor(getBoundingBox().maxX) + 1,
            (int) Math.floor(getBoundingBox().maxY) + 1,
            (int) Math.floor(getBoundingBox().maxZ) + 1
        )) {
            if (isSoftCollisionBlock(serverLevel.getBlockState(pos))) {
                serverLevel.destroyBlock(pos, false, this);
            }
        }
    }

    private boolean isSoftCollisionBlock(BlockState state) {
        Block block = state.getBlock();
        return state.canBeReplaced()
            || state.is(BlockTags.FLOWERS)
            || state.is(BlockTags.ALL_SIGNS)
            || block instanceof LeavesBlock
            || block == Blocks.VINE
            || block == Blocks.SNOW;
    }

    private double snapToNearbyGround(Vec3 requestedMovement, Vec3 actualMovement) {
        if (onGround() || verticalCollision || requestedMovement.y >= -0.02 || actualMovement.y < -maxUpStep()) {
            return 0.0;
        }
        double snapDistance = maxUpStep() + 0.05;
        Vec3 beforeSnap = position();
        move(MoverType.SELF, new Vec3(0.0, -snapDistance, 0.0));
        double snappedDelta = getY() - beforeSnap.y;
        if (onGround() && snappedDelta < -0.02 && snappedDelta >= -snapDistance) {
            return snappedDelta;
        }
        setPos(beforeSnap.x, beforeSnap.y, beforeSnap.z);
        return 0.0;
    }

    private boolean isClimbLikeCollision() {
        return lastClimbDelta > 0.05 && lastClimbDelta <= maxUpStep() + 0.05;
    }

    private void tickImpactDamage() {
        if (horizontalCollision && previousHorizontalSpeed > 0.28 && !isClimbLikeCollision()
                && blockRollback.tryBeginImpact()) return;
        applyBlockImpactNow();
    }

    void applyBlockImpactNow() { applyBlockImpactNow(true); }

    private void applyBlockImpactNow(boolean respond) {
        if (horizontalCollision && previousHorizontalSpeed > 0.08) {
            boolean preemptiveBarrierImpact = preemptiveBarrierNormal.lengthSqr() > 0.0;
            Vec3 barrierNormal = preemptiveBarrierImpact ? preemptiveBarrierNormal : nearbyBarrierNormal();
            boolean barrierImpact = barrierNormal.lengthSqr() > 0.0;
            if (!barrierImpact && isClimbLikeCollision()) {
                return;
            }
            Vec3 impactVelocity = preemptiveBarrierImpact ? preemptiveBarrierVelocity : blockImpactIncoming;
            double approachFactor = barrierImpact ? barrierApproachFactor(barrierNormal, impactVelocity) : 1.0;
            float soundSeverity = (float) Math.max(0.6, previousHorizontalSpeed * (barrierImpact ? 9.0 * approachFactor : 14.0));
            Vec3 slide = getDeltaMovement();
            Vec3 resolved = barrierImpact ? bounceFromBarrier(impactVelocity, barrierNormal, approachFactor) : slide;
            if (respond && !barrierImpact) {
                double retention = VehiclePhysics.blockSlideRetention(impactVelocity.horizontalDistance(), slide.horizontalDistance());
                resolved = new Vec3(slide.x * retention, slide.y, slide.z * retention);
            }
            double momentumChange = Math.hypot(resolved.x - impactVelocity.x, resolved.z - impactVelocity.z)
                * vehicleProfile().massKg() * entityData.get(BOP_WEIGHT_MULTIPLIER) / PROTOTYPE_PROFILE.massKg();
            float severity = (float) VehiclePhysics.collisionDamageSeverity(momentumChange, .28, barrierImpact ? 8 : 40);
            if (respond && previousHorizontalSpeed > .28) setDeltaMovement(resolved);
            if (severity <= 0) {
                playCollisionSound(soundSeverity, true);
                clearPreemptiveBarrierImpact();
                return;
            }
            Vec3 impactDirection = barrierImpact ? barrierNormal.scale(-1.0) : impactVelocity;
            CarDamageComponent component = classifyBlockImpactComponent(impactDirection, impactVelocity);
            addComponentDamage(component, severity);
            playImpactFeedback(Math.max(severity, soundSeverity));

            destroyIfChassisFailed();
        }
        clearPreemptiveBarrierImpact();
    }

    private void clearPreemptiveBarrierImpact() {
        preemptiveBarrierNormal = Vec3.ZERO;
        preemptiveBarrierVelocity = Vec3.ZERO;
    }

    private record CarContact(OpenwheelCarEntity other, double time, double closingSpeed, Vec3 normal,
            Vec3 lever, CarDamageComponent ownComponent, CarDamageComponent otherComponent, int endToEndLatencyMs) {}

    /** Broad-phase entity query followed by swept oriented component rectangles; no world mutation. */
    private final RemoteCarPose remoteContactPose = new RemoteCarPose();
    private final java.util.function.LongSupplier remotePoseClock;
    private final CarPoseHistory serverPoseHistory = new CarPoseHistory();
    private int kinematicBroadcastSequence;
    private int lastRemoteEndToEndLatencyMs;
    private Vec3 lastBroadcastPos;
    private float lastBroadcastYaw;
    private long lastBroadcastTick = Long.MIN_VALUE;

    public RemoteCarPose.Pose remoteContactPose() {
        return remoteContactPose.sample(remotePoseClock.getAsLong(), getX(), getY(), getZ(), getYRot());
    }

    public Vec3 remoteRiderRenderPosition(float partialTick) {
        RemoteCarPose.Pose pose = remoteContactPose();
        Vec3 seat = seatOffset().yRot((float) -Math.toRadians(pose.yaw()));
        return new Vec3(pose.x() + seat.x, pose.y() + seat.y + getJackLift(partialTick), pose.z() + seat.z);
    }

    public void clearRemoteContactPose() {
        remoteContactPose.clear();
        lastRemoteEndToEndLatencyMs = 0;
    }

    public int driverHalfRttMs() {
        if (getControllingPassenger() instanceof ServerPlayer player && player.connection != null) {
            return Math.clamp(player.connection.latency() / 2, 0, 125);
        }
        return 0;
    }

    public Optional<CarPoseHistory.Sample> serverPoseAt(long timestampNanos) {
        return serverPoseHistory.sampleAt(timestampNanos);
    }

    public void acceptRemoteKinematics(CarKinematicsNetwork.Snapshot snapshot, int localHalfRttMs) {
        if (!level().isClientSide()) return;
        int endToEndMs = snapshot.sourceHalfRttMs() + Math.clamp(localHalfRttMs, 0, 125);
        lastRemoteEndToEndLatencyMs = endToEndMs;
        double leadSeconds = endToEndMs / 1000.0;
        remoteContactPose.acceptKinematics(
            remotePoseClock.getAsLong(),
            snapshot.sequence(),
            snapshot.x(), snapshot.y(), snapshot.z(),
            snapshot.vxPerTick(), snapshot.vyPerTick(), snapshot.vzPerTick(),
            snapshot.yawDeg(), snapshot.yawRateRadPerSec(),
            leadSeconds, snapshot.grounded(), snapshot.teleport()
        );
        // Keep horizontal velocity fresh for slipstream & contact closing-speed calculations;
        // never inject vertical gravity velocity into a remote entity on the client.
        setDeltaMovement(snapshot.vxPerTick(), 0.0, snapshot.vzPerTick());
    }

    private void recordServerPoseAndBroadcast(long eventNanos, int sourceHalfRttMs, boolean teleport) {
        if (level().isClientSide() || rollbackReplay || isRemoved()) return;
        Vec3 pos = position();
        Vec3 vel = getDeltaMovement();
        float yaw = getYRot();
        serverPoseHistory.record(eventNanos, pos.x, pos.y, pos.z, vel.x, vel.y, vel.z, yaw, (float) yawRate);
        boolean moved = lastBroadcastPos == null
            || pos.distanceToSqr(lastBroadcastPos) > 1e-6
            || Math.abs(Mth.wrapDegrees(yaw - lastBroadcastYaw)) > 0.05f
            || vel.lengthSqr() > 1e-6;
        long tick = level().getGameTime();
        if (teleport || moved || tick - lastBroadcastTick >= 8) {
            boolean snap = teleport || lastBroadcastPos != null
                && pos.distanceToSqr(lastBroadcastPos) > RemoteCarPose.TELEPORT_SNAP_DISTANCE * RemoteCarPose.TELEPORT_SNAP_DISTANCE;
            kinematicBroadcastSequence++;
            CarKinematicsNetwork.broadcast(this, kinematicBroadcastSequence, sourceHalfRttMs, (float) yawRate, snap);
            lastBroadcastPos = pos;
            lastBroadcastYaw = yaw;
            lastBroadcastTick = tick;
        }
    }

    private CarContact firstCarContact(Vec3 before, Vec3 movement, Vec3 incoming, double skin) {
        return firstCarContact(before, movement, incoming, skin, Long.MIN_VALUE, null);
    }

    private CarContact firstCarContact(Vec3 before, Vec3 movement, Vec3 incoming, double skin, long serverQueryNanos) {
        return firstCarContact(before, movement, incoming, skin, serverQueryNanos, null);
    }

    private CarContact firstCarContact(Vec3 before, Vec3 movement, Vec3 incoming, double skin, long serverQueryNanos,
                                       @Nullable OpenwheelCarEntity excludedCar) {
        AABB start = componentBoundingBox(this).move(before.subtract(position()));
        double broadMargin = Math.max(COMPONENT_BODY_HALF_LENGTH + .05, MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK);
        AABB search = start.minmax(start.move(movement)).inflate(broadMargin, .05, broadMargin);
        // A visible remote component or time-aligned server pose can differ from its logical entity by up to MAX_OFFSET.
        // Include that displacement in broad phase, including overpass/height transitions.
        boolean presented = level().isClientSide();
        boolean serverTimeAligned = !presented && serverQueryNanos != Long.MIN_VALUE;
        if (presented || serverTimeAligned) search = search.inflate(RemoteCarPose.MAX_OFFSET);
        CarContact best = null;
        for (Entity entity : level().getEntities(this, search, e -> e instanceof OpenwheelCarEntity
                && e.isAlive() && !e.isRemoved() && !e.getUUID().equals(getUUID()) && e != excludedCar)) {
            OpenwheelCarEntity other = (OpenwheelCarEntity) entity;
            if (other.isRecoveryActive()) continue;
            RemoteCarPose.Pose pose;
            Vec3 otherVelocity;
            if (presented) {
                pose = other.remoteContactPose();
                otherVelocity = other.isDrivingSuspended() ? Vec3.ZERO : other.getDeltaMovement();
            } else if (serverTimeAligned && other.driverHalfRttMs() > 0) {
                var aligned = other.serverPoseAt(serverQueryNanos);
                if (aligned.isPresent()) {
                    var sample = aligned.get();
                    pose = sample.pose();
                    otherVelocity = other.isDrivingSuspended() ? Vec3.ZERO
                        : new Vec3(sample.vxPerTick(), sample.vyPerTick(), sample.vzPerTick());
                } else {
                    pose = new RemoteCarPose.Pose(other.getX(), other.getY(), other.getZ(), other.getYRot());
                    otherVelocity = other.isDrivingSuspended() ? Vec3.ZERO : other.getDeltaMovement();
                }
            } else {
                pose = new RemoteCarPose.Pose(other.getX(), other.getY(), other.getZ(), other.getYRot());
                otherVelocity = other.isDrivingSuspended() ? Vec3.ZERO : other.getDeltaMovement();
            }
            Vec3 poseOffset = new Vec3(pose.x() - other.getX(), pose.y() - other.getY(), pose.z() - other.getZ());
            Vec3 relative = incoming.subtract(otherVelocity);
            Vec3 relativeMovement = movement.subtract(otherVelocity);
            int endToEndLatencyMs = presented
                ? (other.remoteContactPose.hasActiveKinematics(remotePoseClock.getAsLong()) ? other.lastRemoteEndToEndLatencyMs : 0)
                : driverHalfRttMs() + other.driverHalfRttMs();
            double effectiveSkin = CarContactForgiveness.effectiveSkin(skin, endToEndLatencyMs);
            for (CarComponentDefinition own : CAR_CONTACT_DEFINITIONS) {
                double boxSkin = Math.max(0.0, effectiveSkin);
                AABB ownBox = own.worldBox(this).move(before.subtract(position()))
                    .expandTowards(movement).expandTowards(relativeMovement).inflate(boxSkin, 0, boxSkin);
                var current = own.worldRectangle(this);
                var moving = new ModularCollisionGeometry.Rectangle(current.centerX() + before.x - getX(),
                    current.centerZ() + before.z - getZ(), current.rightX(), current.rightZ(),
                    current.forwardX(), current.forwardZ(),
                    Math.max(0.05, current.halfWidth() + effectiveSkin),
                    Math.max(0.05, current.halfLength() + effectiveSkin));
                for (CarComponentDefinition part : CAR_CONTACT_DEFINITIONS) {
                    AABB otherBox = part.worldBox(other, pose.yaw()).move(poseOffset);
                    if (!ownBox.intersects(otherBox)) continue;
                    var rectangle = part.worldRectangle(other, pose.yaw());
                    var stationary = new ModularCollisionGeometry.Rectangle(
                        rectangle.centerX() + poseOffset.x, rectangle.centerZ() + poseOffset.z,
                        rectangle.rightX(), rectangle.rightZ(), rectangle.forwardX(), rectangle.forwardZ(),
                        rectangle.halfWidth(), rectangle.halfLength());
                    var contact = ModularCollisionGeometry.firstContact(moving, relativeMovement.x, relativeMovement.z, stationary);
                    if (contact == null || best != null && contact.time() >= best.time() - 1e-7) continue;
                    Vec3 normal = new Vec3(-contact.normalX(), 0, -contact.normalZ());
                    double dx = stationary.centerX() - moving.centerX(), dz = stationary.centerZ() - moving.centerZ();
                    double rx = Math.clamp(dx * moving.rightX() + dz * moving.rightZ(), -moving.halfWidth(), moving.halfWidth());
                    double fz = Math.clamp(dx * moving.forwardX() + dz * moving.forwardZ(), -moving.halfLength(), moving.halfLength());
                    Vec3 lever = new Vec3(moving.centerX() + rx * moving.rightX() + fz * moving.forwardX() - before.x,
                        0, moving.centerZ() + rx * moving.rightZ() + fz * moving.forwardZ() - before.z);
                    double closing = relative.dot(normal);
                    if (closing <= 1e-6 && contact.time() <= 1e-7) {
                        // Already overlapping: if still approaching the opponent's center, do not let
                        // a flipped shortest-exit normal allow passthrough.
                        double toOtherX = pose.x() - before.x, toOtherZ = pose.z() - before.z;
                        double toOtherLen = Math.hypot(toOtherX, toOtherZ);
                        if (toOtherLen > 1e-6) {
                            Vec3 centerNormal = new Vec3(toOtherX / toOtherLen, 0.0, toOtherZ / toOtherLen);
                            double centerClosing = relative.dot(centerNormal);
                            if (centerClosing > 1e-6) {
                                normal = centerNormal;
                                closing = centerClosing;
                            }
                        }
                    }
                    if (closing <= 1e-6) continue; // Rolling together or separating is not an impact.
                    best = new CarContact(other, contact.time(), closing, normal, lever, own.component, part.component, endToEndLatencyMs);
                }
            }
        }
        return best;
    }

    private void continueCarContactMovement(Vec3 resolved, Vec3 otherVelocity, OpenwheelCarEntity contactedCar,
                                            Vec3 normal, double remaining) {
        // Strip only the *relative* closing velocity into the contacted car so contact
        // with a moving opponent glides forward at the opponent's speed instead of
        // freezing to 0 and causing a pause/go stutter cycle. Stationary targets still
        // clip 100% of normal approach velocity.
        double relativeIntoTarget = Math.max(0, resolved.subtract(otherVelocity).dot(normal));
        Vec3 continuation = resolved.subtract(normal.scale(relativeIntoTarget)).scale(remaining);
        var wall = firstBarrierContact(position(), continuation);
        if (wall != null) continuation = continuation.scale(Math.max(0, wall.time() - 1e-4));
        boolean movingTarget = otherVelocity.horizontalDistanceSqr() > 1e-4;
        var next = firstCarContact(position(), continuation, continuation, .015, Long.MIN_VALUE,
            movingTarget ? contactedCar : null);
        if (next != null) continuation = continuation.scale(Math.max(0, next.time() - 1e-4));
        move(MoverType.SELF, continuation);
    }

    private Vec3 carContactResponse(CarContact contact, Vec3 incoming) {
        OpenwheelCarEntity other = contact.other();
        boolean fixed = other.isDrivingSuspended();
        Vec3 otherVelocity = fixed ? Vec3.ZERO : other.getDeltaMovement();
        var response = VehiclePhysics.resolvePlanarCollision(incoming.x, incoming.z,
            vehicleProfile().massKg() * entityData.get(BOP_WEIGHT_MULTIPLIER),
            otherVelocity.x, otherVelocity.z,
            fixed ? 1e12 : other.vehicleProfile().massKg() * other.entityData.get(BOP_WEIGHT_MULTIPLIER),
            contact.normal().x, contact.normal().z, VehiclePhysics.CAR_CONTACT_RESTITUTION);
        return new Vec3(response.firstVelocityX(), incoming.y, response.firstVelocityZ());
    }

    private boolean resolveCarContact(CarContact contact, Vec3 incoming, boolean authoritative) {
        return resolveCarContact(contact, incoming, authoritative, true);
    }

    private boolean resolveCarContact(CarContact contact, Vec3 incoming, boolean authoritative, boolean applyMotion) {
        OpenwheelCarEntity other = contact.other();
        boolean fixed = other.isDrivingSuspended();
        Vec3 otherVelocity = fixed ? Vec3.ZERO : other.getDeltaMovement();
        double ownMass = vehicleProfile().massKg() * entityData.get(BOP_WEIGHT_MULTIPLIER);
        double otherMass = fixed ? 1e12 : other.vehicleProfile().massKg() * other.entityData.get(BOP_WEIGHT_MULTIPLIER);
        var response = VehiclePhysics.resolvePlanarCollision(incoming.x, incoming.z, ownMass,
            otherVelocity.x, otherVelocity.z, otherMass, contact.normal().x, contact.normal().z, VehiclePhysics.CAR_CONTACT_RESTITUTION);
        double ownDeltaX = response.firstVelocityX() - incoming.x;
        double ownDeltaZ = response.firstVelocityZ() - incoming.z;
        double otherDeltaX = response.secondVelocityX() - otherVelocity.x;
        double otherDeltaZ = response.secondVelocityZ() - otherVelocity.z;
        double ownDeltaV = Math.hypot(ownDeltaX, ownDeltaZ);
        double otherDeltaV = Math.hypot(otherDeltaX, otherDeltaZ);
        int latencyMs = contact.endToEndLatencyMs();
        if (applyMotion) {
            Vec3 resolved = clampHorizontalMovement(
                new Vec3(incoming.x + ownDeltaX, getDeltaMovement().y, incoming.z + ownDeltaZ),
                MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK);
            setDeltaMovement(resolved);
            entityData.set(SPEED, (float) (resolved.horizontalDistance() * VehiclePhysics.KMH_PER_BLOCK_PER_TICK));
            if (CarContactForgiveness.shouldResetTyres(ownDeltaV, latencyMs)) {
                resetTyreRelaxation(); wheelAngularSpeedsInitialized = false;
            }
        }
        captureHandlingEvent(authoritative ? "car_contact_confirmed" : "car_contact_predicted");
        if (!authoritative) return false; // Local prediction never mutates a remote car.
        if (applyMotion && !fixed) {
            other.setDeltaMovement(other.clampHorizontalMovement(
                new Vec3(otherVelocity.x + otherDeltaX, otherVelocity.y, otherVelocity.z + otherDeltaZ),
                MAX_REASONABLE_MOVEMENT_BLOCKS_PER_TICK));
            other.entityData.set(SPEED, (float) (other.getDeltaMovement().horizontalDistance() * VehiclePhysics.KMH_PER_BLOCK_PER_TICK));
            if (CarContactForgiveness.shouldResetTyres(otherDeltaV, latencyMs)) {
                other.resetTyreRelaxation(); other.wheelAngularSpeedsInitialized = false;
            }
        }
        boolean significantImpact = CarContactForgiveness.shouldApplyDamageAndIncident(ownDeltaV, latencyMs);
        if (significantImpact) {
            lapProfileCollector.recordImpact(); other.lapProfileCollector.recordImpact();
        }
        long now = level().getGameTime();
        Long previous = lastEntityImpactById.get(other.getId());
        if (previous == null || now - previous >= ENTITY_IMPACT_COOLDOWN_TICKS) {
            lastEntityImpactById.put(other.getId(), now); other.lastEntityImpactById.put(getId(), now);
            double closing = contact.closingSpeed();
            if (significantImpact) {
                double transferredMomentum = ownMass * ownDeltaV;
                float severity = (float) VehiclePhysics.collisionDamageSeverity(
                    transferredMomentum / PROTOTYPE_PROFILE.massKg(), ENTITY_IMPACT_SOFT_SPEED * .5,
                    ENTITY_IMPACT_OTHER_CAR_DAMAGE * 2);
                addComponentDamage(contact.ownComponent(), severity); other.addComponentDamage(contact.otherComponent(), severity);
            }
            playCollisionSound((float) Math.max(.6, closing * 18), true);
        }
        boolean forceOtherBoundary = applyMotion && other.usesAcceptedClientMotion()
            && CarContactForgiveness.shouldForceEpochBoundary(otherDeltaV, latencyMs);
        if (forceOtherBoundary) other.acceptedClientMotion.carContactBoundary();
        destroyIfChassisFailed(); other.destroyIfChassisFailed();
        return applyMotion && CarContactForgiveness.shouldForceEpochBoundary(ownDeltaV, latencyMs);
    }

    private void handleEntityImpacts(Vec3 beforeMove, Vec3 actualMovement) {
        if (!(level() instanceof ServerLevel serverLevel)) {
            return;
        }
        double impactSpeed = actualMovement.horizontalDistance();
        if (impactSpeed < ENTITY_IMPACT_MIN_SPEED) {
            return;
        }

        AABB sweptBox = sweptComponentBoundingBox(actualMovement).inflate(0.18, 0.08, 0.18);
        AABB entitySearchBox = sweptBox.inflate(COMPONENT_BODY_HALF_LENGTH, 0.0, COMPONENT_BODY_HALF_LENGTH);
        Vec3 horizontalMovement = new Vec3(actualMovement.x, 0.0, actualMovement.z);
        long time = level().getGameTime();
        if (lastEntityImpactById.size() > 48) {
            lastEntityImpactById.entrySet().removeIf(entry -> time - entry.getValue() > 200L);
        }

        for (Entity target : level().getEntities(this, entitySearchBox, this::canImpactEntity)) {
            if (target instanceof OpenwheelCarEntity) continue; // Swept car contacts have their own shared response.
            Long lastImpactAt = lastEntityImpactById.get(target.getId());
            if (lastImpactAt != null && time - lastImpactAt < ENTITY_IMPACT_COOLDOWN_TICKS) {
                continue;
            }
            ComponentContact componentContact = null;
            if (target instanceof OpenwheelCarEntity otherCar) {
                if (!componentBoundingBox(otherCar).intersects(sweptBox)) {
                    continue;
                }
                componentContact = firstComponentContact(otherCar, actualMovement);
                if (componentContact == null) {
                    continue;
                }
            } else if (!target.getBoundingBox().inflate(0.08).intersects(sweptBox)) {
                continue;
            }

            Vec3 normal = entityImpactNormal(target, horizontalMovement);
            double approachSpeed = horizontalMovement.dot(normal);
            double resolvedSpeed = Math.max(impactSpeed * 0.45, approachSpeed);
            if (resolvedSpeed < ENTITY_IMPACT_MIN_SPEED) {
                continue;
            }

            lastEntityImpactById.put(target.getId(), time);
            boolean carTarget = target instanceof OpenwheelCarEntity;
            playCollisionSound((float) Math.max(0.6, resolvedSpeed * (carTarget ? 18.0 : 12.0)), carTarget);
            float carSeverity = (float) Math.max(0.0, (resolvedSpeed - ENTITY_IMPACT_SOFT_SPEED) * (carTarget ? ENTITY_IMPACT_OTHER_CAR_DAMAGE : ENTITY_IMPACT_CAR_DAMAGE));
            if (carSeverity > 0.0f) {
                addComponentDamage(componentContact == null
                    ? classifyEntityImpactComponent(target, horizontalMovement)
                    : componentContact.ownComponent(), carSeverity);
                playImpactFeedback(carSeverity);
            }

            if (target instanceof OpenwheelCarEntity otherCar) {
                float otherSeverity = (float) Math.max(0.0, (resolvedSpeed - ENTITY_IMPACT_SOFT_SPEED) * ENTITY_IMPACT_OTHER_CAR_DAMAGE);
                if (otherSeverity > 0.0f) {
                    otherCar.addComponentDamage(componentContact.otherComponent(), otherSeverity);
                    otherCar.playImpactFeedback(otherSeverity);
                }
                otherCar.lastEntityImpactById.put(getId(), time);
            } else if (target instanceof LivingEntity livingEntity) {
                float targetDamage = (float) Math.max(1.0, (resolvedSpeed - ENTITY_IMPACT_MIN_SPEED) * ENTITY_IMPACT_LIVING_DAMAGE);
                livingEntity.hurtServer(serverLevel, damageSources().flyIntoWall(), targetDamage);
            }

            applyEntityImpactResponse(target, normal, resolvedSpeed, carTarget);
            destroyIfChassisFailed();
            if (isRemoved()) {
                return;
            }
        }
    }

    private ComponentContact firstComponentContact(OpenwheelCarEntity otherCar, Vec3 actualMovement) {
        ComponentContact best = null;
        for (CarComponentDefinition own : damageableComponentDefinitions()) {
            ModularCollisionGeometry.Rectangle ownCurrent = own.worldRectangle(this);
            ModularCollisionGeometry.Rectangle ownStart = new ModularCollisionGeometry.Rectangle(
                ownCurrent.centerX() - actualMovement.x, ownCurrent.centerZ() - actualMovement.z,
                ownCurrent.rightX(), ownCurrent.rightZ(), ownCurrent.forwardX(), ownCurrent.forwardZ(),
                ownCurrent.halfWidth(), ownCurrent.halfLength());
            for (CarComponentDefinition other : otherCar.damageableComponentDefinitions()) {
                double time = ModularCollisionGeometry.firstContactTime(
                    ownStart, actualMovement.x, actualMovement.z, other.worldRectangle(otherCar));
                if (!Double.isFinite(time)) {
                    continue;
                }
                double priority = componentPriority(own.component) + componentPriority(other.component);
                if (best == null || time < best.time() - 1.0E-7
                        || Math.abs(time - best.time()) <= 1.0E-7 && priority < best.priority()) {
                    best = new ComponentContact(own.component, other.component, time, priority);
                }
            }
        }
        return best;
    }

    private AABB sweptComponentBoundingBox(Vec3 movement) {
        AABB current = componentBoundingBox(this);
        return current.minmax(current.move(-movement.x, -movement.y, -movement.z));
    }

    static AABB componentBoundingBox(OpenwheelCarEntity car) {
        return componentBoundingBox(car, car.getYRot());
    }

    private static AABB componentBoundingBox(OpenwheelCarEntity car, float heading) {
        AABB result = COMPONENT_DEFINITIONS_WITH_ENGINE[0].worldBox(car, heading);
        for (int i = 1; i < COMPONENT_DEFINITIONS_WITH_ENGINE.length; i++) {
            result = result.minmax(COMPONENT_DEFINITIONS_WITH_ENGINE[i].worldBox(car, heading));
        }
        return result;
    }

    private record ComponentContact(CarDamageComponent ownComponent, CarDamageComponent otherComponent,
                                    double time, double priority) {
    }

    private boolean canImpactEntity(Entity entity) {
        return entity != this
            && entity.isAlive()
            && !hasPassenger(entity)
            && !(entity.getVehicle() instanceof OpenwheelCarEntity)
            && !(entity instanceof HangingEntity)
            && (entity instanceof LivingEntity || entity instanceof OpenwheelCarEntity);
    }

    private AABB sweptBoundingBox(Vec3 beforeMove) {
        AABB currentBox = getBoundingBox();
        Vec3 offset = beforeMove.subtract(position());
        AABB previousBox = new AABB(
            currentBox.minX + offset.x,
            currentBox.minY + offset.y,
            currentBox.minZ + offset.z,
            currentBox.maxX + offset.x,
            currentBox.maxY + offset.y,
            currentBox.maxZ + offset.z
        );
        return new AABB(
            Math.min(previousBox.minX, currentBox.minX),
            Math.min(previousBox.minY, currentBox.minY),
            Math.min(previousBox.minZ, currentBox.minZ),
            Math.max(previousBox.maxX, currentBox.maxX),
            Math.max(previousBox.maxY, currentBox.maxY),
            Math.max(previousBox.maxZ, currentBox.maxZ)
        );
    }

    private Vec3 entityImpactNormal(Entity target, Vec3 horizontalMovement) {
        Vec3 normal = target.position().subtract(position());
        normal = new Vec3(normal.x, 0.0, normal.z);
        if (normal.lengthSqr() < 1.0E-4) {
            normal = horizontalMovement.lengthSqr() > 1.0E-4
                ? horizontalMovement
                : Vec3.directionFromRotation(0.0f, getYRot());
        }
        return normal.normalize();
    }

    private void applyEntityImpactResponse(Entity target, Vec3 normal, double impactSpeed, boolean carTarget) {
        Vec3 carVelocity = getDeltaMovement();
        if (target instanceof OpenwheelCarEntity otherCar) {
            Vec3 otherVelocity = otherCar.getDeltaMovement();
            VehiclePhysics.CollisionResponse response = VehiclePhysics.resolvePlanarCollision(
                carVelocity.x, carVelocity.z, vehicleProfile().massKg() * entityData.get(BOP_WEIGHT_MULTIPLIER),
                otherVelocity.x, otherVelocity.z,
                otherCar.vehicleProfile().massKg() * otherCar.entityData.get(BOP_WEIGHT_MULTIPLIER),
                normal.x, normal.z, VehiclePhysics.CAR_CONTACT_RESTITUTION);
            setDeltaMovement(response.firstVelocityX(), carVelocity.y, response.firstVelocityZ());
            otherCar.setDeltaMovement(response.secondVelocityX(), otherVelocity.y, response.secondVelocityZ());
            return;
        }
        Vec3 carHorizontalVelocity = new Vec3(carVelocity.x, 0.0, carVelocity.z);
        double intoTarget = Math.max(0.0, carHorizontalVelocity.dot(normal));
        Vec3 redirectedCarVelocity = carHorizontalVelocity
            .subtract(normal.scale(intoTarget * (carTarget ? 1.35 : 0.85)))
            .scale(carTarget ? 0.70 : 0.82);
        setDeltaMovement(new Vec3(redirectedCarVelocity.x, carVelocity.y, redirectedCarVelocity.z));

        double targetPush = Math.min(0.80, impactSpeed * 1.15);
        Vec3 targetVelocity = target.getDeltaMovement();
        target.setDeltaMovement(targetVelocity.add(normal.x * targetPush, carTarget ? 0.0 : 0.08, normal.z * targetPush));
    }

    private void updateTyreContactEffects() {
        if (rollbackReplay || !onGround() || isInWater() || !hasTyres() || !wheelAngularSpeedsInitialized
                || !(level() instanceof ServerLevel server)) {
            return;
        }
        long tick = server.getGameTime();
        boolean emitSmoke = lastTyreSmokeTick == Long.MIN_VALUE || tick - lastTyreSmokeTick >= 2L;
        boolean era = !isSafetyCar() && VehiclePhysicsPresetState.current(level()) == VehiclePhysicsPreset.ERA;
        if (!era && !emitSmoke) return;
        if (emitSmoke) lastTyreSmokeTick = tick;
        VehicleProfile profile = vehicleProfile();
        double halfTrack = profile.trackWidth() * 0.5;
        double rearAxle = -profile.wheelbase() * profile.frontStaticWeight();
        double frontAxle = profile.wheelbase() + rearAxle;
        java.util.Map<BlockPos, Double> drying = era ? new java.util.HashMap<>() : null;
        applyWheelContactEffects(server, -halfTrack, frontAxle, steeringAngle - FRONT_TOE_OUT, wheelAngularSpeedFl, tyreTemperatureFlC,
            debugFlLongForce, debugFlLatForce, drying, emitSmoke);
        applyWheelContactEffects(server, halfTrack, frontAxle, steeringAngle + FRONT_TOE_OUT, wheelAngularSpeedFr, tyreTemperatureFrC,
            debugFrLongForce, debugFrLatForce, drying, emitSmoke);
        applyWheelContactEffects(server, -halfTrack, rearAxle, REAR_TOE_IN, wheelAngularSpeedRl, tyreTemperatureRlC,
            debugRlLongForce, debugRlLatForce, drying, emitSmoke);
        applyWheelContactEffects(server, halfTrack, rearAxle, -REAR_TOE_IN, wheelAngularSpeedRr, tyreTemperatureRrC,
            debugRrLongForce, debugRrLatForce, drying, emitSmoke);
        if (drying != null) {
            for (var entry : drying.entrySet()) {
                if (server.random.nextDouble() < entry.getValue()) {
                    com.openwheelracing.content.block.TrackDryingBudget.dryOneStage(server, entry.getKey());
                }
            }
        }
    }

    private void applyWheelContactEffects(ServerLevel server, double localX, double localZ, double wheelSteering,
            double angularSpeed, double treadTemperatureC, double bodyLongForce, double bodyLatForce,
            java.util.Map<BlockPos, Double> drying, boolean emitSmoke) {
        var patch = VehiclePhysics.wheelPatchVelocity(debugVelocityLong, debugVelocityLat, yawRate, localX, localZ, wheelSteering);
        double surfaceSpeed = angularSpeed * WHEEL_RADIUS_METERS;
        Vec3 contact = getWheelSoundPosition(localX, localZ);
        int count = 0;
        if (drying != null) {
            double cos = Math.cos(wheelSteering);
            double sin = Math.sin(wheelSteering);
            double longForce = bodyLongForce * cos - bodyLatForce * sin;
            double latForce = bodyLongForce * sin + bodyLatForce * cos;
            BlockPos pos = BlockPos.containing(contact.x, getBoundingBox().minY - 0.05, contact.z);
            int moisture = com.openwheelracing.content.block.WettableTrack.moisture(server.getBlockState(pos)).level();
            if (moisture > 0) {
                double scrubPower = Math.max(0.0, longForce * (surfaceSpeed - patch.longitudinal()))
                    + Math.max(0.0, -latForce * patch.lateral());
                double chance = com.openwheelracing.content.block.TrackVehicleDryingModel.eraDryingChance(
                    moisture, getTyreType(), treadTemperatureC, patch.longitudinal(), patch.lateral(), surfaceSpeed, scrubPower);
                if (chance > 0.0) drying.merge(pos, chance, Math::max);
            }
            if (emitSmoke) count = VehiclePhysics.eraTyreSmokeParticleCount(patch.longitudinal(), patch.lateral(),
                surfaceSpeed, treadTemperatureC, longForce, latForce);
        } else {
            count = VehiclePhysics.tyreSmokeParticleCount(patch.longitudinal(), patch.lateral(), surfaceSpeed, treadTemperatureC);
        }
        if (count > 0) {
            server.sendParticles(ParticleTypes.CLOUD, contact.x, getBoundingBox().minY + 0.12, contact.z,
                count, 0.16, 0.08, 0.16, 0.035);
        }
    }

    private void tickEngineDamageEffects() {
        float damage = getEngineDamagePercent();
        if (damage < 55.0f || !(level() instanceof ServerLevel serverLevel)) {
            return;
        }
        Vec3 forward = Vec3.directionFromRotation(0.0f, getYRot());
        double x = getX() - forward.x * 1.05;
        double z = getZ() - forward.z * 1.05;
        if (tickCount % (damage >= 95.0f ? 3 : damage >= 70.0f ? 6 : 10) == 0) {
            int count = damage >= 70.0f ? 6 : 3;
            serverLevel.sendParticles(ParticleTypes.SMOKE, x, getY() + 0.45, z, count, 0.22, 0.18, 0.22, 0.025);
        }
        if (damage >= 85.0f && tickCount % (damage >= 95.0f ? 6 : 12) == 0) {
            serverLevel.sendParticles(ParticleTypes.FLAME, x, getY() + 0.35, z, damage >= 95.0f ? 3 : 1, 0.16, 0.12, 0.16, 0.01);
        }
    }

    private void tickWarnings() {
        long time = level().getGameTime();
        if (getTyreWearPercent() >= 70.0f && time - lastLowTyreWarningAt > 100L) {
            lastLowTyreWarningAt = time;
            messageDriver(Component.translatable("message.openwheelracing.warning.tyre_condition_low"));
        }
        if (getDamagePercent() >= 70.0f && time - lastDamageWarningAt > 100L) {
            lastDamageWarningAt = time;
            messageDriver(Component.translatable("message.openwheelracing.warning.car_damage_critical"));
        }
    }

    private void invalidateLap(String reason) {
        if (lapStartedAt >= 0.0) {
            if (level() instanceof ServerLevel serverLevel && lapTelemetryRecorder.active()) {
                TrackDefinition.StartFinishLine line = TrackDefinitionsData.get(serverLevel)
                    .activeTrack(serverLevel.dimension().identifier().toString())
                    .flatMap(TrackDefinition::startFinish).orElse(null);
                BlockPos linePosition = line == null ? blockPosition() : BlockPos.containing(
                    (line.left().x() + line.right().x()) * 0.5, (line.left().y() + line.right().y()) * 0.5,
                    (line.left().z() + line.right().z()) * 0.5);
                int elapsed = Math.max(1, elapsedMillisNow());
                recordInvalidTelemetry(serverLevel, lapTelemetryRecorder.driverId(), lapTelemetryRecorder.driverName(), linePosition, elapsed, reason);
            }
            lapStartedAt = -1.0;
            lapStartEligible = false;
            lapTimerArmed = false;
            entityData.set(CURRENT_LAP_TICKS, 0);
            lapProfileCollector.reset();
            lapTelemetryRecorder.reset();
            resetLapProgress();
            entityData.set(CHECKPOINT_ARMED, false);
            showInvalidLap(reason);
        }
    }

    private void recordInvalidTelemetry(ServerLevel serverLevel, java.util.UUID driverId, String driverName,
                                        BlockPos startFinishPos, int lapMillis, String reason) {
        recordInvalidTelemetry(serverLevel, driverId, driverName, startFinishPos, lapMillis, reason,
            acceptedClientMotion.active() ? acceptedClientMotion.time() : serverLevel.getGameTime());
    }

    private void recordInvalidTelemetry(ServerLevel serverLevel, java.util.UUID driverId, String driverName,
                                        BlockPos startFinishPos, int lapMillis, String reason, double finishTime) {
        if (LapAttemptRules.shouldDiscard(lapMillis, lapMovementMeters)) return;
        if (driverId == null
            || !com.openwheelracing.content.race.weekend.GrandPrixWeekendService.allowsLapRecording(serverLevel)) return;
        lapTelemetryRecorder.sampleFinish(finishTime, lapProfileCollector.latest(), position(), getSpeedKmh());
        OWRLapRecords records = OWRLapRecords.get(serverLevel);
        OWRLapRecords.LapRecord record = records.recordLap(driverId, driverName, Math.max(1, lapMillis),
            serverLevel.getGameTime(), System.currentTimeMillis(), serverLevel.dimension().identifier().toString(), startFinishPos.asLong(),
            visitedCheckpoints.size() + visitedStewardCheckpoints,
            new OWRLapRecords.CarSnapshot(setup.power(), setup.grip(), setup.aero(), setup.gearing(),
                Math.round(getDamagePercent()), Math.round(getTyreWearPercent()), isAbsEnabled(), (getTyreType() == com.openwheelracing.content.car.TyreType.SLICK ? "SLICK / C" + (getTyreCompound() + 1) : getTyreType().name()),
                Math.round(entityData.get(BOP_WEIGHT_MULTIPLIER) * 100), Math.round(entityData.get(BOP_POWER_MULTIPLIER) * 100), lapMovementMeters));
        records.invalidateLap(record.id(), driverId, reason);
        lapTelemetryRecorder.finish(record.id(), lapMillis)
            .ifPresent(snapshot -> LapTelemetryStore.save(serverLevel.getServer(), snapshot));
    }

    public double getCurrentLapProfileRouteLength() {
        return lapProfileCollector.route() == null ? 0.0 : lapProfileCollector.route().length();
    }

    public LapProfileCollector.Latest getLatestLapProfileTelemetry() {
        return lapProfileCollector.latest();
    }

    public OWRLapProfiles.BestLapProfile getCurrentBestLapProfile() {
        if (!(level() instanceof ServerLevel serverLevel) || !(getControllingPassenger() instanceof ServerPlayer player) || lapProfileCollector.route() == null) return null;
        OWRLapRecords records = OWRLapRecords.get(serverLevel);
        return OWRLapProfiles.get(serverLevel).get(lapProfileCollector.route().trackId(), lapProfileCollector.route().routeId(),
            lapRecordOwner(player), LapTimingPreferences.get(player.getUUID()), records.getActiveSessionId()).orElse(null);
    }

    private UUID lapRecordOwner(Player player) {
        return isSafetyCar() ? LapTimingDriver.SAFETY_CAR_ID : player.getUUID();
    }

    public void syncPlayerBestLap(Player player) {
        if (level() instanceof ServerLevel serverLevel) {
            entityData.set(BEST_LAP_TICKS, OWRLapRecords.get(serverLevel).getBestLap(lapRecordOwner(player),
                LapTimingPreferences.get(player.getUUID())));
        }
    }

    public void prepareForDriver(Player player) {
        syncPlayerBestLap(player);
        double speed = Math.sqrt(getDeltaMovement().x * getDeltaMovement().x + getDeltaMovement().z * getDeltaMovement().z);
        if (!level().isClientSide()) {
            LOGGER.info("OWR car mounted id={} player={} pos={} delta={} gear={} speed={} bbox={}",
                getId(),
                player.getScoreboardName(),
                blockPosition(),
                getDeltaMovement(),
                getGear(),
                speed,
                getBoundingBox());
        }
    }

    private void logShift(String direction) {
        if (!level().isClientSide()) {
            LOGGER.info("OWR car shift id={} direction={} gear={} speedKmh={} rpm={} passenger={}",
                getId(),
                direction,
                getGear(),
                getSpeedKmh(),
                getRpm(),
                getControllingPassenger() == null ? "none" : getControllingPassenger().getScoreboardName());
        }
    }

    private boolean isForwardPass(Direction markerFacing) {
        Vec3 carForward = Vec3.directionFromRotation(0.0f, getYRot());
        Vec3 markerForward = new Vec3(markerFacing.getStepX(), 0.0, markerFacing.getStepZ());
        return carForward.dot(markerForward) > 0.35;
    }

    private Vec3 nearbyBarrierNormal() {
        Vec3 normal = Vec3.ZERO;
        Vec3 carCenter = position();
        AABB searchBox = componentBoundingBox(this).inflate(0.35, 0.25, 0.35);
        BlockPos min = BlockPos.containing(searchBox.minX, searchBox.minY, searchBox.minZ);
        BlockPos max = BlockPos.containing(searchBox.maxX, searchBox.maxY, searchBox.maxZ);
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            if (level().getBlockState(pos).is(OWRBlocks.BARRIER.get())) {
                Vec3 away = carCenter.subtract(Vec3.atCenterOf(pos));
                away = new Vec3(away.x, 0.0, away.z);
                if (away.lengthSqr() > 1.0E-4) {
                    normal = normal.add(away.normalize());
                }
            }
        }
        return normal.lengthSqr() > 1.0E-4 ? normal.normalize() : Vec3.ZERO;
    }

    private double barrierApproachFactor(Vec3 barrierNormal, Vec3 velocity) {
        Vec3 horizontalVelocity = new Vec3(velocity.x, 0.0, velocity.z);
        if (horizontalVelocity.lengthSqr() < 1.0E-6) {
            return 0.25;
        }
        double headOn = Math.max(0.0, -horizontalVelocity.normalize().dot(barrierNormal));
        return 0.18 + headOn * headOn * 0.82;
    }

    private Vec3 bounceFromBarrier(Vec3 velocity, Vec3 barrierNormal, double approachFactor) {
        Vec3 horizontalVelocity = new Vec3(velocity.x, 0.0, velocity.z);
        double intoBarrier = horizontalVelocity.dot(barrierNormal);
        if (intoBarrier >= 0.0) {
            return velocity;
        }
        // Collision impulses are translational only; keep rebound gentle so wall scrapes
        // do not induce a sudden lateral slip angle and destabilizing tyre yaw torque.
        double contactSpeed = intoBarrier * 20.0;
        double deltaNormal = -(contactSpeed - Math.min(1.2, -contactSpeed * .08)) / 20.0;
        Vec3 tangentDirection = new Vec3(-barrierNormal.z, 0, barrierNormal.x);
        double tangentSpeed = horizontalVelocity.dot(tangentDirection);
        double deltaTangent = Math.clamp(-tangentSpeed, -.02 * deltaNormal, .02 * deltaNormal);
        Vec3 delta = barrierNormal.scale(deltaNormal).add(tangentDirection.scale(deltaTangent));
        Vec3 resolved = horizontalVelocity.add(delta);
        return new Vec3(resolved.x, Math.min(0.0, velocity.y), resolved.z);
    }

    private void destroyIntoMaterials(ServerLevel serverLevel) {
        invalidateLap("car destroyed");
        spawnAtLocation(serverLevel, new ItemStack(vehicleProfile().pickupItem().get()));
        spawnAtLocation(serverLevel, new ItemStack(OWRItems.RUBBER.get(), Math.max(1, 4 - Math.round(getTyreWearPercent() / 25.0f))));
        discard();
        serverLevel.explode(null, getX(), getY(), getZ(), 1.8f, Level.ExplosionInteraction.NONE);
    }

    private void updateFrontSteeringOffGripRelief(double frontSaturation, double rearSaturation,
                                                  double flSlipAngle, double frSlipAngle,
                                                  double rlSlipAngle, double rrSlipAngle,
                                                  double longitudinalSpeed, double currentYawRate,
                                                  double wheelbase) {
        double frontSlipAngle = Math.abs(flSlipAngle) >= Math.abs(frSlipAngle) ? flSlipAngle : frSlipAngle;
        double rearSlipAngle = Math.abs(rlSlipAngle) >= Math.abs(rrSlipAngle) ? rlSlipAngle : rrSlipAngle;
        frontSteeringOffGripRelief = VehiclePhysics.understeerFeedbackRelief(
            frontSaturation, rearSaturation, frontSlipAngle, rearSlipAngle,
            steeringAngle, longitudinalSpeed, currentYawRate, wheelbase);
    }

    private void tickFrontUndersteerWarning(double frontSaturation, double rearSaturation, double speedMetersPerSecond) {
        boolean frontLimited = frontSteeringOffGripRelief > 0.05
            && frontSaturation >= FRONT_UNDERSTEER_WARNING_THRESHOLD
            && frontSaturation > rearSaturation + 0.08
            && Math.abs(steeringAngle) > Math.toRadians(0.8)
            && speedMetersPerSecond > 10.0;
        if (!frontLimited) {
            if (frontSaturation < FRONT_UNDERSTEER_WARNING_RECOVERY) {
                frontUndersteerWarningActive = false;
            }
            return;
        }

        long time = level().getGameTime();
        if (!frontUndersteerWarningActive || time - lastFrontUndersteerWarningAt >= FRONT_UNDERSTEER_WARNING_COOLDOWN) {
            frontUndersteerWarningActive = true;
            lastFrontUndersteerWarningAt = time;
            level().playSound(null, getX(), getY(), getZ(), SoundEvents.ARMADILLO_SCUTE_DROP, SoundSource.PLAYERS, 0.45f, 1.65f);
            messageDriver(Component.translatable("message.openwheelracing.warning.front_understeer"));
        }
    }

    private void playShiftFeedback(float pitch) {
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.METAL_PRESSURE_PLATE_CLICK_ON, SoundSource.PLAYERS, 0.35f, pitch);
    }

    private void messagePitCrew(Player pitCrew, Component message) {
        pitCrew.displayClientMessage(message, true);
        if (!hasPassenger(pitCrew)) {
            messageDriver(message);
        }
    }

    private void messageDriver(Component message) {
        Entity passenger = getControllingPassenger();
        if (passenger instanceof Player player) {
            player.displayClientMessage(message, true);
        }
    }

    private void showInvalidLap(String reason) {
        Component reasonMessage = invalidLapReason(reason);
        Entity passenger = getControllingPassenger();
        if (passenger instanceof ServerPlayer serverPlayer) {
            serverPlayer.connection.send(new ClientboundSetTitlesAnimationPacket(5, 35, 10));
            serverPlayer.connection.send(new ClientboundSetTitleTextPacket(Component.translatable("message.openwheelracing.lap.invalid_title")));
            serverPlayer.connection.send(new ClientboundSetSubtitleTextPacket(reasonMessage));
        }
        messageDriver(Component.translatable("message.openwheelracing.lap.invalid", reasonMessage));
    }

    private static Component invalidLapReason(String reason) {
        String key = switch (reason) {
            case "car destroyed" -> "car_destroyed";
            case "driver left car" -> "driver_left_car";
            case "four wheels off track" -> "four_wheels_off_track";
            case "marshal recovery" -> "marshal_recovery";
            case "missed checkpoints" -> "missed_checkpoints";
            case "no checkpoints crossed" -> "no_checkpoints_crossed";
            case "position discontinuity" -> "position_discontinuity";
            case "reverse checkpoint pass" -> "reverse_checkpoint_pass";
            case "reverse pass" -> "reverse_pass";
            case "unobserved position change" -> "unobserved_position_change";
            default -> null;
        };
        return key == null ? Component.translatable("message.openwheelracing.lap.invalid_reason", reason)
            : Component.translatable("message.openwheelracing.lap.invalid_reason." + key);
    }

    private int updateEngineRpm(double speed, int gear, double gearTopSpeed, double throttle, boolean launchClutch, boolean clutchReleasing, boolean clutchOpposesTravel, boolean dynamicDrive) {
        VehicleProfile profile = vehicleProfile();
        int currentRpm = getRpm();
        if (gear == NEUTRAL_GEAR) {
            double rpm = currentRpm;
            if (throttle > 0.0) {
                rpm += NEUTRAL_RPM_RISE_PER_SECOND * throttle * PHYSICS_DT;
            } else {
                rpm -= NEUTRAL_RPM_DECAY_PER_SECOND * PHYSICS_DT;
            }
            return clampRpm(rpm, profile);
        }

        double wheelRpm = wheelRpm(speed, gearTopSpeed, profile);
        double rpm = Math.max(profile.idleRpm(), wheelRpm);
        if (gear == REVERSE_GEAR || clutchOpposesTravel) {
            // Wheels rolling against the selected gear cannot backdrive the engine.
            if (clutchOpposesTravel || launchClutch) {
                double launchTarget = profile.idleRpm() + (profile.launchRpm() - profile.idleRpm()) * throttle;
                rpm = Math.max(rpm, launchTarget);
            }
            return clampRpm(VehiclePhysics.slippingClutchRpm(currentRpm, rpm, PHYSICS_DT), profile);
        }

        if (launchClutch || clutchReleasing) {
            if (dynamicDrive) {
                rpm = profile.idleRpm();
            }
            int storedRpm = Math.max(currentRpm, clutchReleaseRpm);
            double releasedRpm = storedRpm - CLUTCH_RPM_DROP_PER_SECOND * PHYSICS_DT;
            clutchReleaseRpm = clampRpm(releasedRpm, profile);
            rpm = Math.max(rpm, releasedRpm);
            if (launchClutch) {
                rpm = Math.max(rpm, profile.launchRpm());
            }
        } else if (throttle == 0.0 && currentRpm > rpm) {
            rpm = Math.max(rpm, currentRpm - ENGINE_BRAKE_RPM_DROP_PER_SECOND * PHYSICS_DT);
        }
        if (dynamicDrive) {
            rpm = limitCoupledRpmChange(currentRpm, rpm);
        }
        return clampRpm(rpm, profile);
    }

    private static double limitCoupledRpmChange(double currentRpm, double targetRpm) {
        double maximumChange = CLUTCH_RPM_DROP_PER_SECOND * PHYSICS_DT;
        return currentRpm + clamp(targetRpm - currentRpm, -maximumChange, maximumChange);
    }

    private double drivenAxleSpeedInGear(double chassisLongitudinalSpeed, boolean reverseGear) {
        if (reverseGear ? chassisLongitudinalSpeed > 0.0 : chassisLongitudinalSpeed < 0.0) {
            return 0.0;
        }
        double signedSpeed = VehiclePhysics.signedDrivenAxleSpeedMetersPerSecond(
            wheelAngularSpeedRl, wheelAngularSpeedRr, WHEEL_RADIUS_METERS,
            chassisLongitudinalSpeed, wheelAngularSpeedsInitialized);
        return Math.max(0.0, reverseGear ? -signedSpeed : signedSpeed);
    }

    private static double wheelRpm(double speed, double gearTopSpeed, VehicleProfile profile) {
        return gearTopSpeed <= 0.0 ? profile.idleRpm() : speed / gearTopSpeed * profile.redlineRpm();
    }

    private double drivelineSpeedBlocksPerTick(double longitudinalSpeed, double horizontalSpeed, boolean reverseGear) {
        if (reverseGear) {
            return VehiclePhysics.reverseGearTravelSpeed(longitudinalSpeed) / 20.0;
        }
        if (longitudinalSpeed < 0.0 || isSafetyCar()) {
            return Math.max(0.0, longitudinalSpeed) / 20.0;
        }
        return rearDrivelineSpeedBlocksPerTick(horizontalSpeed);
    }

    private double rearDrivelineSpeedBlocksPerTick(double fallbackChassisSpeedBlocksPerTick) {
        return VehiclePhysics.drivenAxleSpeedMetersPerSecond(
            wheelAngularSpeedRl, wheelAngularSpeedRr, WHEEL_RADIUS_METERS,
            fallbackChassisSpeedBlocksPerTick * 20.0, wheelAngularSpeedsInitialized) / 20.0;
    }

    private static int clampRpm(double rpm, VehicleProfile profile) {
        return (int) Math.max(profile.idleRpm(), Math.min(profile.redlineRpm(), rpm));
    }

    private double enginePowerWatts(int rpm) {
        VehicleProfile profile = vehicleProfile();
        double[] rpmPoints = profile.engineRpmPoints();
        double[] powerPoints = profile.enginePowerPoints();
        if (rpm <= rpmPoints[0]) {
            return profile.peakPowerWatts() * powerPoints[0];
        }
        for (int i = 1; i < rpmPoints.length; i++) {
            if (rpm <= rpmPoints[i]) {
                double t = (rpm - rpmPoints[i - 1]) / (rpmPoints[i] - rpmPoints[i - 1]);
                double power = powerPoints[i - 1] + (powerPoints[i] - powerPoints[i - 1]) * t;
                return profile.peakPowerWatts() * power;
            }
        }
        return profile.peakPowerWatts() * powerPoints[powerPoints.length - 1];
    }

    private double combustionPowerWatts(int rpm) {
        VehicleProfile profile = vehicleProfile();
        return enginePowerWatts(rpm) * hardwareFactor(Slot.ENGINE) * Math.max(0.0, profile.peakPowerWatts() - profile.ersPowerShareWatts()) / profile.peakPowerWatts();
    }

    private static double engineBrakeForce(VehicleProfile profile, int gear, double estimatedRpm, double speedBlocksPerTick, double speedMetersPerSecond, double pitSpeedLimit, SurfaceProfile surface) {
        if (gear <= NEUTRAL_GEAR || speedMetersPerSecond <= 0.1) {
            return 0.0;
        }
        double engineBrakePower = profile.engineBrakeTorqueNm() * estimatedRpm * Math.PI / 30.0;
        double redlinePower = engineBrakePower * smoothstep((estimatedRpm / profile.redlineRpm() - 1.0) / ENGINE_BRAKE_FULL_OVERSPEED_RATIO);
        double pitGovernorPower = 0.0;
        if (surface == SurfaceProfile.PIT_LANE && speedBlocksPerTick > pitSpeedLimit) {
            double pitOverspeedRatio = speedBlocksPerTick / pitSpeedLimit - 1.0;
            pitGovernorPower = PIT_SPEED_GOVERNOR_MAX_POWER_WATTS * smoothstep(pitOverspeedRatio / PIT_SPEED_GOVERNOR_FULL_OVERSPEED_RATIO);
        }
        return (redlinePower + pitGovernorPower) / Math.max(MIN_POWER_SPEED, speedMetersPerSecond);
    }

    public void updateErsDeploymentContext(ServerLevel server) {
        UUID driverId = getControllingPassenger() instanceof Player driver ? driver.getUUID() : null;
        if (carRegistryId != null || driverId != null) {
            activeErsProfile = PlayerErsDeployment.get(server, carRegistryId, driverId, hardware.installedPartIdsCsv());
            if (activeErsProfile.hasProfile()) {
                var track = TrackDefinitionsData.get(server).activeTrack(server.dimension().identifier().toString()).orElse(null);
                var route = track == null ? null : TrackSurveyData.get(server).get(track.trackId()).orElse(null);
                if (route != null && !route.nodes().isEmpty()) {
                    SurveyRouteLocalizer.Result loc = SurveyRouteLocalizer.locate(
                        route.toModel(),
                        new SurveyRouteModel.Point(getX(), getY(), getZ()),
                        Math.toRadians(getYRot() + 90.0F),
                        ersLocalizerState
                    );
                    currentErsSurveyDistanceM = loc.best().map(SurveyRouteGeometry.Candidate::distanceAlongRoute).orElse(Double.NaN);
                } else {
                    currentErsSurveyDistanceM = Double.NaN;
                }
            } else {
                currentErsSurveyDistanceM = Double.NaN;
            }
        } else {
            activeErsProfile = ErsDeploymentProfile.NONE;
            currentErsSurveyDistanceM = Double.NaN;
        }
        String syncJson = activeErsProfile != null ? activeErsProfile.toSyncJson() : "";
        if (!syncJson.equals(entityData.get(SYNCED_RD_PROFILE))) {
            entityData.set(SYNCED_RD_PROFILE, syncJson);
        }
    }

    private ErsPowerResult calculateErsPower(double throttle, double brake, boolean liftInputConfirmed, int gear, double speedBlocksPerTick, double velocityLong, double lateralAccelerationG, double dt, SurfaceProfile surface) {
        if (!hasActiveElectronics()) {
            entityData.set(ERS_ACTIVITY, ERS_ACTIVITY_NEUTRAL);
            entityData.set(ERS_POWER_KW, 0.0f);
            return new ErsPowerResult(0.0);
        }
        int mode = getErsMode();
        double speedKmh = speedBlocksPerTick * VehiclePhysics.KMH_PER_BLOCK_PER_TICK;
        double capacityJoules = getErsCapacityJoules();
        double storedEnergy = entityData.get(ERS_ENERGY);
        double powerWatts = 0.0;
        int activity = ERS_ACTIVITY_NEUTRAL;

        int harvestNegativeStartKmh = getErsHarvestNegativeStartKmh();
        int harvestNegativeFullKmh = getErsHarvestNegativeFullKmh();
        int balancedClipStartKmh = getErsBalancedClipStartKmh();
        int balancedClipEndKmh = getErsBalancedClipEndKmh();
        boolean useZonedProfile = activeErsProfile != null && activeErsProfile.hasProfile();
        double effectiveErsDistM = Double.isFinite(currentErsSurveyDistanceM) ? currentErsSurveyDistanceM : 0.0;
        if (useZonedProfile) {
            int curZone = activeErsProfile.zoneIndexAtDistance(effectiveErsDistM);
            if (curZone != lastErsZoneIdx || throttle <= 0.1 || gear <= NEUTRAL_GEAR) {
                lastErsZoneIdx = curZone;
                ersDeployElapsedSec = 0.0;
            } else {
                ersDeployElapsedSec += dt;
            }
        } else {
            lastErsZoneIdx = -1;
            ersDeployElapsedSec = 0.0;
        }
        ErsDeploymentProfile.RdReliability rdRel = activeErsProfile != null ? activeErsProfile.rdReliability() : ErsDeploymentProfile.RdReliability.NEUTRAL;
        double rdDeployEff = (activeErsProfile != null ? activeErsProfile.deployEfficiencyMult() : 1.0)
            * rdRel.ersElectronicsFactor(getEngineDamagePercent());

        if (!level().isClientSide() && !rollbackReplay && takesDamage() && surface.countsAsTrack && gear > NEUTRAL_GEAR) {
            double rpmFrac = getRpm() / Math.max(1.0, (double) vehicleProfile().redlineRpm());
            double thermalWear = rdRel.engineThermalWearPerTick(throttle, rpmFrac, mode);
            if (thermalWear > 0.0) {
                float curEng = componentDamage(CarDamageComponent.ENGINE);
                if (curEng < 95.0f) {
                    setComponentDamage(CarDamageComponent.ENGINE, Math.min(95.0f, curEng + (float) thermalWear));
                }
            }
        }

        boolean overtakeActive = isOvertakeActive();
        double hardDeployCapWatts = overtakeActive
            ? ErsDeploymentProfile.OVERTAKE_MAX_DEPLOY_WATTS
            : ErsDeploymentProfile.NORMAL_MAX_DEPLOY_WATTS;

        if (canLiftAndCoastHarvest(mode, throttle, brake, liftInputConfirmed, gear, speedKmh, velocityLong, lateralAccelerationG, surface)) {
            double targetPowerWatts = Math.max(-ErsDeploymentProfile.MAX_HARVEST_WATTS, licoTargetPowerWatts(mode));
            double rampWatts = ERS_LICO_POWER_RAMP_KW_PER_SECOND * 1000.0 * dt;
            double currentNegativePowerWatts = Math.min(0.0, entityData.get(ERS_POWER_KW) * 1000.0);
            ersLiftAndCoastPowerWatts = Math.min(ersLiftAndCoastPowerWatts, currentNegativePowerWatts);
            ersLiftAndCoastPowerWatts = Math.max(targetPowerWatts, ersLiftAndCoastPowerWatts - rampWatts);
            powerWatts = ErsDeploymentProfile.clampFinalOutputWatts(ersLiftAndCoastPowerWatts, overtakeActive);
            activity = ersActivityForPower(powerWatts);
        } else if (useZonedProfile && gear > NEUTRAL_GEAR && velocityLong >= 0.0 && surface.countsAsTrack) {
            double zonedWatts = activeErsProfile.evaluatePowerWatts(effectiveErsDistM, mode, speedKmh, ersDeployElapsedSec);
            if (zonedWatts < 0.0 && velocityLong > 0.0) {
                double maxNegWatts = Math.min(ErsDeploymentProfile.MAX_HARVEST_WATTS, Math.max(250_000.0, maxCurrentErsNegativePowerWatts()));
                powerWatts = Math.max(-maxNegWatts, zonedWatts);
                ersLiftAndCoastPowerWatts = Math.min(0.0, powerWatts);
                activity = ersActivityForPower(powerWatts);
            } else if (zonedWatts > 0.0 && throttle > 0.0 && storedEnergy > 1.0) {
                double requestedPower = zonedWatts * throttle
                    * CarComponentDamage.engineErsEfficiencyMultiplier(getEngineDamagePercent()) * rdDeployEff;
                requestedPower = Math.min(requestedPower, hardDeployCapWatts);
                powerWatts = Math.min(requestedPower, storedEnergy / Math.max(1.0E-6, dt));
                if (powerWatts > 0.0) {
                    storedEnergy -= powerWatts * dt;
                    activity = ERS_ACTIVITY_DEPLOYING;
                }
            } else {
                ersLiftAndCoastPowerWatts = 0.0;
            }
        } else if (mode == ERS_MODE_HARVEST && gear > NEUTRAL_GEAR && velocityLong > 0.0 && speedKmh > harvestNegativeStartKmh && surface.countsAsTrack) {
            powerWatts = ErsDeploymentProfile.clampFinalOutputWatts(
                interpolatePowerWatts(speedKmh, harvestNegativeStartKmh, harvestNegativeFullKmh, getErsHarvestStartPowerKw(), getErsHarvestEndPowerKw()),
                overtakeActive);
            ersLiftAndCoastPowerWatts = Math.min(0.0, powerWatts);
            activity = ersActivityForPower(powerWatts);
        } else if (throttle > 0.0 && gear > NEUTRAL_GEAR && velocityLong >= 0.0 && storedEnergy > 1.0 && surface.countsAsTrack) {
            double requestedPower = switch (mode) {
                case ERS_MODE_ATTACK -> effectiveAttackPowerKw() * 1000.0;
                case ERS_MODE_BALANCED -> interpolatePowerWatts(speedKmh, balancedClipStartKmh, balancedClipEndKmh, getErsBalancedStartPowerKw(), getErsBalancedEndPowerKw());
                default -> 0.0;
            };
            requestedPower *= throttle * CarComponentDamage.engineErsEfficiencyMultiplier(getEngineDamagePercent()) * rdDeployEff;
            requestedPower = Math.min(requestedPower, hardDeployCapWatts);
            powerWatts = Math.min(requestedPower, storedEnergy / Math.max(1.0E-6, dt));
            if (powerWatts > 0.0) {
                storedEnergy -= powerWatts * dt;
                activity = ERS_ACTIVITY_DEPLOYING;
            }
        } else {
            ersLiftAndCoastPowerWatts = 0.0;
        }
        powerWatts = ErsDeploymentProfile.clampFinalOutputWatts(powerWatts, overtakeActive);

        entityData.set(ERS_ENERGY, (float) clamp(storedEnergy, 0.0, capacityJoules));
        entityData.set(ERS_ACTIVITY, activity);
        entityData.set(ERS_POWER_KW, (float) (powerWatts / 1000.0));
        return new ErsPowerResult(powerWatts);
    }

    private static double interpolatePowerWatts(double speedKmh, int startKmh, int endKmh, int startPowerKw, int endPowerKw) {
        double t = smoothstep((speedKmh - startKmh) / Math.max(1.0, endKmh - startKmh));
        return (startPowerKw + (endPowerKw - startPowerKw) * t) * 1000.0;
    }

    private static int ersActivityForPower(double powerWatts) {
        return powerWatts < 0.0 ? ERS_ACTIVITY_NEGATIVE : ERS_ACTIVITY_NEUTRAL;
    }

    private double applyErsPowerToEnergy(double storedEnergy, double capacityJoules, double powerWatts, double dt) {
        double efficiency = CarComponentDamage.engineErsEfficiencyMultiplier(getEngineDamagePercent())
            * (activeErsProfile != null ? activeErsProfile.harvestEfficiencyMult() : 1.0);
        return Math.min(capacityJoules, storedEnergy + Math.max(0.0, -powerWatts) * dt * ERS_RECOVERY_EFFICIENCY * efficiency);
    }

    private void reconcilePowerLimitedErsEnergy(double requestedIceEnergyJoules, double requestedPositiveErsEnergyJoules, double requestedNegativeErsEnergyJoules, double actualPositiveDriveEnergyJoules, double dt) {
        double additionalHarvestLimit = Math.max(0.0,
            maxCurrentErsNegativePowerWatts() * dt - requestedNegativeErsEnergyJoules);
        VehiclePhysics.ErsEnergyFlow flow = VehiclePhysics.reconcileErsEnergy(
            requestedIceEnergyJoules, requestedPositiveErsEnergyJoules,
            requestedNegativeErsEnergyJoules, actualPositiveDriveEnergyJoules,
            additionalHarvestLimit);
        double usefulPositiveErsEnergy = flow.positiveErsUsedJoules();
        double recoveryEnergy = flow.additionalIceHarvestJoules()
            * ERS_RECOVERY_EFFICIENCY
            * CarComponentDamage.engineErsEfficiencyMultiplier(getEngineDamagePercent());
        double storedEnergy = entityData.get(ERS_ENERGY);
        double capacityJoules = getErsCapacityJoules();
        storedEnergy = clamp(storedEnergy + flow.positiveErsRefundJoules() + recoveryEnergy, 0.0, capacityJoules);
        entityData.set(ERS_ENERGY, (float) storedEnergy);
        if (recoveryEnergy > 1.0 && usefulPositiveErsEnergy <= 1.0) {
            entityData.set(ERS_ACTIVITY, ERS_ACTIVITY_NEGATIVE);
            double totalHarvestEnergy = requestedNegativeErsEnergyJoules + flow.additionalIceHarvestJoules();
            entityData.set(ERS_POWER_KW, (float) (-totalHarvestEnergy / Math.max(1.0E-6, dt) / 1000.0));
        } else if (usefulPositiveErsEnergy > 1.0) {
            entityData.set(ERS_ACTIVITY, ERS_ACTIVITY_DEPLOYING);
            entityData.set(ERS_POWER_KW, (float) (usefulPositiveErsEnergy / Math.max(1.0E-6, dt) / 1000.0));
        }
    }

    private double maxCurrentErsNegativePowerWatts() {
        return Math.max(0.0, Math.max(Math.max(Math.abs(getErsHarvestStartPowerKw()), Math.abs(getErsHarvestEndPowerKw())), Math.max(Math.abs(getErsLicoHarvestPowerKw()), Math.max(Math.abs(getErsLicoBalancedPowerKw()), Math.abs(getErsLicoAttackPowerKw()))))) * 1000.0;
    }

    private boolean updateLiftAndCoastConfirmation(double throttle, double brake) {
        if (throttle <= ERS_LICO_THROTTLE_DEADZONE && brake <= ERS_LICO_BRAKE_DEADZONE) {
            ersLiftConfirmTicks = Math.min(ERS_LICO_LIFT_CONFIRM_TICKS, ersLiftConfirmTicks + 1);
        } else {
            ersLiftConfirmTicks = 0;
            ersLiftAndCoastPowerWatts = 0.0;
            ersLiftAndCoastArmed = false;
        }
        return ersLiftConfirmTicks >= ERS_LICO_LIFT_CONFIRM_TICKS;
    }

    private boolean canLiftAndCoastHarvest(int mode, double throttle, double brake, boolean liftInputConfirmed, int gear, double speedKmh, double velocityLong, double lateralAccelerationG, SurfaceProfile surface) {
        if (!liftInputConfirmed
                || licoTargetPowerWatts(mode) >= 0.0
                || throttle > ERS_LICO_THROTTLE_DEADZONE
                || brake > ERS_LICO_BRAKE_DEADZONE
                || gear <= NEUTRAL_GEAR
                || velocityLong <= 0.0
                || Math.abs(steeringAngle) > Math.toRadians(getErsLicoSteeringThresholdDegrees())
                || Math.abs(lateralAccelerationG) > getErsLicoLateralGThreshold()
                || !surface.countsAsTrack) {
            ersLiftAndCoastArmed = false;
            return false;
        }
        if (!ersLiftAndCoastArmed && speedKmh < getErsLicoSpeedThresholdKmh()) {
            return false;
        }
        ersLiftAndCoastArmed = true;
        return true;
    }

    private double licoTargetPowerWatts(int mode) {
        int powerKw = switch (mode) {
            case ERS_MODE_HARVEST -> getErsLicoHarvestPowerKw();
            case ERS_MODE_BALANCED -> getErsLicoBalancedPowerKw();
            case ERS_MODE_ATTACK -> getErsLicoAttackPowerKw();
            default -> 0;
        };
        return powerKw * 1000.0;
    }

    private double rearRegenerationFraction(double leftPatchSpeed, double rightPatchSpeed) {
        return (VehiclePhysics.regenerationRollingFraction(wheelAngularSpeedRl * WHEEL_RADIUS_METERS, leftPatchSpeed)
            + VehiclePhysics.regenerationRollingFraction(wheelAngularSpeedRr * WHEEL_RADIUS_METERS, rightPatchSpeed)) * 0.5;
    }

    private void harvestErsFromBraking(double previousSpeedBlocksPerTick, double currentSpeedBlocksPerTick, double brake, SurfaceProfile surface) {
        if (brake <= 0.0 || !onGround() || !surface.countsAsTrack || horizontalCollision || pendingCarContact != null) {
            return;
        }
        if (getGear() <= NEUTRAL_GEAR || previousSpeedBlocksPerTick <= currentSpeedBlocksPerTick || previousSpeedBlocksPerTick < 0.04) {
            return;
        }
        double beforeMps = previousSpeedBlocksPerTick * 20.0;
        double afterMps = currentSpeedBlocksPerTick * 20.0;
        double kineticDeltaJ = 0.5 * CAR_MASS_KG * Math.max(0.0, beforeMps * beforeMps - afterMps * afterMps);
        double modeFactor = switch (getErsMode()) {
            case ERS_MODE_HARVEST -> 1.35;
            case ERS_MODE_ATTACK -> 0.65;
            default -> 1.0;
        };
        double rollingFraction = rearRegenerationFraction(debugRlPatchLongitudinalSpeed, debugRrPatchLongitudinalSpeed);
        double rdHarvestEff = activeErsProfile != null ? activeErsProfile.harvestEfficiencyMult() : 1.0;
        double harvested = Math.min(ERS_MAX_HARVEST_PER_TICK_J,
            kineticDeltaJ * clamp(brake, 0.0, 1.0) * modeFactor * ERS_RECOVERY_EFFICIENCY * rdHarvestEff) * rollingFraction;
        if (harvested <= 1.0) {
            return;
        }
        setErsEnergyJoules(entityData.get(ERS_ENERGY) + harvested);
        if (entityData.get(ERS_ACTIVITY) == ERS_ACTIVITY_NEUTRAL) {
            entityData.set(ERS_ACTIVITY, ERS_ACTIVITY_HARVESTING);
            entityData.set(ERS_POWER_KW, (float) (-harvested / PHYSICS_DT / 1000.0));
        }
    }

    private record ErsPowerResult(double powerWatts) {}

    protected record VehicleProfile(
        double massKg,
        double wheelbase,
        double trackWidth,
        double frontStaticWeight,
        double yawInertia,
        double dragArea,
        double downforceArea,
        double frontAeroBalance,
        double peakPowerWatts,
        double ersPowerShareWatts,
        double maxBrakeForce,
        double brakeFrontBias,
        double asphaltMuLateral,
        double asphaltMuLongitudinal,
        double frontCorneringStiffness,
        double rearCorneringStiffness,
        double frontLongitudinalStiffness,
        double rearLongitudinalStiffness,
        double lowSpeedSteerAngle,
        double highSpeedSteerAngle,
        double powerMultiplier,
        double tyreWearMultiplier,
        double idleRpm,
        double launchRpm,
        double redlineRpm,
        double hardLimitRpm,
        double engineBrakeTorqueNm,
        double[] engineRpmPoints,
        double[] enginePowerPoints,
        double reverseTopSpeedKmh,
        double[] gearTopSpeedsKmh,
        double steeringResponseMultiplier,
        net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.world.item.Item, net.minecraft.world.item.Item> pickupItem
    ) {
        protected VehicleProfile {
            if (engineRpmPoints.length != enginePowerPoints.length || engineRpmPoints.length < 2) {
                throw new IllegalArgumentException("Engine curve requires matching RPM/power points");
            }
            if (gearTopSpeedsKmh.length < 2) {
                throw new IllegalArgumentException("Vehicle profile requires neutral plus at least one forward gear");
            }
            engineRpmPoints = engineRpmPoints.clone();
            enginePowerPoints = enginePowerPoints.clone();
            gearTopSpeedsKmh = gearTopSpeedsKmh.clone();
        }

        int maxForwardGear() {
            return gearTopSpeedsKmh.length - 1;
        }

        double gearTopSpeedKmh(int gear) {
            return gearTopSpeedsKmh[Math.max(0, Math.min(maxForwardGear(), gear))];
        }
    }

    private void resetTyreRelaxation() {
        relaxedFlLatForce = 0.0;
        relaxedFrLatForce = 0.0;
        relaxedRlLatForce = 0.0;
        relaxedRrLatForce = 0.0;
    }

    private static double loadSensitiveMu(double baseMu, double normalLoad, double referenceLoad) {
        return Math.max(MIN_SURFACE_MU, baseMu * (1.0 - LOAD_SENSITIVITY * (normalLoad / referenceLoad - 1.0)));
    }

    private static double pacejkaLongitudinalForce(double slipRatio, double stiffness, double peakForce) {
        return pacejkaForce(slipRatio, stiffness, peakForce, PACEJKA_LONGITUDINAL_SHAPE, PACEJKA_LONGITUDINAL_CURVATURE, false);
    }

    private static double pacejkaLateralForce(double slipAngle, double stiffness, double peakForce, boolean eraBalance) {
        if (Math.abs(slipAngle) < SLIP_ANGLE_DEADBAND) {
            return 0.0;
        }
        return -pacejkaForce(slipAngle, stiffness, peakForce, PACEJKA_LATERAL_SHAPE, PACEJKA_LATERAL_CURVATURE, eraBalance);
    }

    private static double pacejkaForce(double slip, double stiffness, double peakForce, double shape, double curvature, boolean postPeakGripLoss) {
        if (peakForce <= 1.0 || stiffness <= 1.0) {
            return 0.0;
        }
        double stiffnessFactor = stiffness / Math.max(1.0, shape * peakForce);
        double term = stiffnessFactor * slip;
        double phase = shape * Math.atan(term - curvature * (term - Math.atan(term)));
        return peakForce * Math.sin(phase) * (postPeakGripLoss ? VehiclePhysics.postPeakLateralGrip(phase) : 1.0);
    }

    private static double longitudinalSlipRatio(double requestedForce, double stiffness, double peakForce) {
        if (peakForce <= 1.0 || stiffness <= 1.0) {
            return 0.0;
        }
        return clamp(requestedForce / stiffness, -1.8, 1.8);
    }

    private double rearWheelRotationalEnergy() {
        return 0.5 * WHEEL_ROTATIONAL_INERTIA * (square(wheelAngularSpeedRl) + square(wheelAngularSpeedRr));
    }

    private static WheelForces calculateWheelForces(
            double localX, double localZ, double steerAngle,
            double velocityLong, double velocityLat, double yawRate,
            double longitudinalRequest, double muLong, double muLat, double normalLoad,
            double longitudinalStiffness, double lateralStiffness,
            double longitudinalLimit, double lateralLimit,
            double relaxationLength, double dt, double carSpeed,
            double forceEnvelope, boolean braking, boolean serviceAbs, boolean steeringReleased, double previousRelaxedLateralForce,
            double previousWheelAngularSpeed, boolean wheelAngularSpeedInitialized, boolean dynamicPhysics,
            boolean eraBalance, double driveSlipAllowance, double chassisSlide, boolean limitGrip,
            boolean recoveringSpin, boolean grounded, double steeringSweepHeatFraction) {
        VehiclePhysics.WheelPatchVelocity patchVelocity = VehiclePhysics.wheelPatchVelocity(
            velocityLong, velocityLat, yawRate, localX, localZ, steerAngle);
        double wheelLongVelocity = patchVelocity.longitudinal();
        double wheelLatVelocity = patchVelocity.lateral();
        double slipAngle = Math.abs(wheelLatVelocity) < 0.04 && Math.abs(yawRate) < 0.01 && Math.abs(steerAngle) < SLIP_ANGLE_DEADBAND
            ? 0.0
            : Math.atan2(wheelLatVelocity, Math.max(6.0, Math.abs(wheelLongVelocity)));
        double lateralTarget = lateralTyreForceTarget(slipAngle, wheelLatVelocity, lateralStiffness, lateralLimit, muLat * normalLoad, carSpeed, normalLoad, dt, eraBalance);
        double relaxationGain = carSpeed < STATIC_TYRE_SPEED_THRESHOLD
            ? 1.0
            : VehiclePhysics.tyreRelaxationGainForPatch(wheelLongVelocity, wheelLatVelocity, relaxationLength, dt);
        double relaxedLateralForce = previousRelaxedLateralForce + (lateralTarget - previousRelaxedLateralForce) * relaxationGain;
        if (steeringReleased && carSpeed >= STATIC_TYRE_SPEED_THRESHOLD) {
            relaxedLateralForce += (lateralTarget - relaxedLateralForce) * relaxationGain;
        }
        boolean yawDominatesContact = Math.abs(yawRate * localZ) > carSpeed;
        if (yawDominatesContact && relaxedLateralForce * wheelLatVelocity > 0.0) {
            relaxedLateralForce = lateralTarget;
        }
        if (Math.abs(lateralTarget) < 1.0) {
            relaxedLateralForce = 0.0;
        }
        if (limitGrip && (braking || longitudinalRequest > 0.0)) {
            forceEnvelope = Math.min(1.0, forceEnvelope);
            longitudinalRequest = VehiclePhysics.absLimitedBrakeForce(
                longitudinalRequest, relaxedLateralForce, longitudinalLimit, lateralLimit, forceEnvelope);
        }
        double wheelAngularSpeed = wheelAngularSpeedInitialized
            ? previousWheelAngularSpeed
            : wheelLongVelocity / WHEEL_RADIUS_METERS;
        double slipReferenceSpeed = Math.max(3.0, Math.abs(wheelLongVelocity));
        boolean spinDown = recoveringSpin && wheelAngularSpeed * WHEEL_RADIUS_METERS - wheelLongVelocity > 0.05;
        if ((!dynamicPhysics || braking) && !spinDown) {
            double targetLongitudinalSlip = longitudinalSlipRatio(
                longitudinalRequest, longitudinalStiffness, longitudinalLimit);
            boolean torqueOpposesWheel = longitudinalRequest * wheelLongVelocity < 0.0;
            if (!braking && torqueOpposesWheel) {
                // Opposing clutch torque can slow the wheel to lock while the car is still rolling.
                targetLongitudinalSlip = VehiclePhysics.unassistedBrakingSlip(targetLongitudinalSlip,
                    longitudinalRequest, previousRelaxedLateralForce, longitudinalLimit, lateralLimit);
            }
            if (driveSlipAllowance > 0.0 && !braking) {
                targetLongitudinalSlip = VehiclePhysics.lowSpeedDrivenSlip(targetLongitudinalSlip,
                    longitudinalRequest, previousRelaxedLateralForce, longitudinalLimit, lateralLimit, driveSlipAllowance);
            }
            double targetWheelAngularSpeed = (wheelLongVelocity + targetLongitudinalSlip * slipReferenceSpeed)
                / WHEEL_RADIUS_METERS;
            if (braking || torqueOpposesWheel) {
                if (braking && eraBalance && !Double.isFinite(forceEnvelope)) {
                    targetLongitudinalSlip = VehiclePhysics.unassistedBrakingSlip(targetLongitudinalSlip,
                        longitudinalRequest, previousRelaxedLateralForce, longitudinalLimit, lateralLimit);
                }
                targetWheelAngularSpeed = VehiclePhysics.brakingWheelAngularTarget(
                    wheelLongVelocity, WHEEL_RADIUS_METERS, slipReferenceSpeed, Math.abs(targetLongitudinalSlip));
            }
            double wheelResponseTime = WHEEL_ROTATIONAL_INERTIA * slipReferenceSpeed
                / Math.max(1.0, longitudinalStiffness * WHEEL_RADIUS_METERS * WHEEL_RADIUS_METERS);
            double wheelResponseGain = 1.0 - Math.exp(-dt / Math.max(0.005, wheelResponseTime));
            wheelAngularSpeed += (targetWheelAngularSpeed - wheelAngularSpeed) * wheelResponseGain;
        }
        double longitudinalSlip = VehiclePhysics.kinematicLongitudinalSlip(
            wheelAngularSpeed, WHEEL_RADIUS_METERS, wheelLongVelocity);
        // The service ABS request already targets force. Passing it through the linearized
        // slip target and then through Pacejka again undershoots that request near peak grip.
        boolean applyServiceBrakeForce = serviceAbs && braking;
        double longitudinalForce;
        if (applyServiceBrakeForce) {
            double stopForce = normalLoad / GRAVITY * Math.abs(wheelLongVelocity) / dt;
            longitudinalForce = longitudinalRequest * wheelLongVelocity < 0.0
                ? clamp(longitudinalRequest, -stopForce, stopForce) : 0.0;
        } else {
            longitudinalForce = pacejkaLongitudinalForce(longitudinalSlip, longitudinalStiffness, longitudinalLimit);
        }
        longitudinalForce = VehiclePhysics.softCombinedLongitudinalLimit(
            longitudinalForce, relaxedLateralForce, longitudinalLimit, lateralLimit, 1.0, forceEnvelope);
        TyreForces combined = applyCombinedSlip(longitudinalForce, relaxedLateralForce, longitudinalLimit, lateralLimit);
        if (eraBalance && !applyServiceBrakeForce) {
            double longitudinalScrub = wheelAngularSpeed * WHEEL_RADIUS_METERS - wheelLongVelocity;
            double slidingSpeed = dynamicPhysics ? Math.max(carSpeed, Math.abs(longitudinalScrub)) : carSpeed;
            double slidingBlend = VehiclePhysics.longitudinalSlidingBlend(longitudinalSlip)
                * smoothstep((slidingSpeed - STATIC_TYRE_SPEED_THRESHOLD) / STATIC_TYRE_SPEED_THRESHOLD);
            if (slidingBlend > 0.0) {
                VehiclePhysics.PlanarForce sliding = VehiclePhysics.slidingTyreForce(
                    longitudinalScrub, wheelLatVelocity, longitudinalLimit, lateralLimit);
                combined = new TyreForces(
                    combined.longitudinal() + (sliding.longitudinal() - combined.longitudinal()) * slidingBlend,
                    combined.lateral() + (sliding.lateral() - combined.lateral()) * slidingBlend,
                    combined.demand());
            }
        }
        if (spinDown) {
            double scrub = wheelAngularSpeed * WHEEL_RADIUS_METERS - wheelLongVelocity;
            var kinetic = VehiclePhysics.slidingTyreForce(scrub, wheelLatVelocity,
                grounded ? longitudinalLimit : 0.0, grounded ? lateralLimit : 0.0);
            double reaction = VehiclePhysics.wheelspinReactionForce(kinetic.longitudinal(), wheelAngularSpeed,
                longitudinalRequest, wheelLongVelocity, WHEEL_RADIUS_METERS, WHEEL_ROTATIONAL_INERTIA, dt);
            combined = new TyreForces(reaction, kinetic.lateral(), combined.demand());
            wheelAngularSpeed = VehiclePhysics.drivenWheelAngularSpeed(wheelAngularSpeed, longitudinalRequest,
                reaction, wheelLongVelocity, WHEEL_RADIUS_METERS, WHEEL_ROTATIONAL_INERTIA, dt);
        }
        if (dynamicPhysics && !braking) {
            wheelAngularSpeed = VehiclePhysics.drivenWheelAngularSpeed(
                wheelAngularSpeed, longitudinalRequest, combined.longitudinal(),
                wheelLongVelocity, WHEEL_RADIUS_METERS, WHEEL_ROTATIONAL_INERTIA, dt);
            if (Math.abs(longitudinalRequest) < 1.0 && carSpeed < STATIC_TYRE_SPEED_THRESHOLD) {
                double settlingGain = VehiclePhysics.nearStationarySettlingGain(carSpeed, dt);
                double rollingWheelSpeed = wheelLongVelocity / WHEEL_RADIUS_METERS;
                wheelAngularSpeed += (rollingWheelSpeed - wheelAngularSpeed) * settlingGain;
            }
        }
        VehiclePhysics.PlanarForce bodyForce = VehiclePhysics.wheelForceToBody(
            combined.longitudinal(), combined.lateral(), steerAngle);
        double bodyLongitudinalForce = bodyForce.longitudinal();
        double bodyLateralForce = bodyForce.lateral();
        double yawMoment = VehiclePhysics.minecraftYawMoment(
            localX, localZ, bodyLongitudinalForce, bodyLateralForce);
        double wheelSurfaceSpeed = wheelAngularSpeed * WHEEL_RADIUS_METERS;
        double scrubHeatPower = dynamicPhysics || eraBalance || spinDown
            ? VehiclePhysics.tyreLongitudinalScrubHeatPowerWatts(combined.longitudinal(), wheelSurfaceSpeed - wheelLongVelocity)
            : braking ? VehiclePhysics.tyreBrakeScrubHeatPowerWatts(combined.longitudinal(), wheelLongVelocity, wheelSurfaceSpeed)
            : 0.0;
        double thermalLateralSlip = wheelLatVelocity * EraTyreThermals.CORNERING_SLIP_MULTIPLIER;
        double lateralScrubWork = eraBalance
            ? EraTyreThermals.lateralFrictionWork(combined.lateral(), thermalLateralSlip, combined.demand(), chassisSlide) : 0.0;
        double steeringSweepWork = steeringSweepHeatFraction > 0.0
            ? EraTyreThermals.steeringSweepWork(combined.lateral(), thermalLateralSlip, lateralScrubWork,
                slipAngle * EraTyreThermals.CORNERING_SLIP_MULTIPLIER,
                chassisSlide, steeringSweepHeatFraction)
            : 0.0;
        return new WheelForces(bodyLongitudinalForce, bodyLateralForce, combined.demand(), slipAngle,
            relaxedLateralForce, yawMoment, wheelAngularSpeed, wheelLongVelocity, scrubHeatPower, lateralScrubWork, steeringSweepWork);
    }

    private static double lateralTyreForceTarget(double slipAngle, double wheelLatVelocity, double stiffness, double lateralLimit, double staticLimit, double carSpeed, double normalLoad, double dt, boolean eraBalance) {
        double dynamicForce = pacejkaLateralForce(slipAngle, stiffness, lateralLimit, eraBalance);
        if (carSpeed >= STATIC_TYRE_SPEED_THRESHOLD) {
            return dynamicForce;
        }
        double staticForce = VehiclePhysics.staticContactLateralForce(
            wheelLatVelocity, stiffness, staticLimit, normalLoad, dt);
        double blend = smoothstep(carSpeed / STATIC_TYRE_SPEED_THRESHOLD);
        return staticForce + (dynamicForce - staticForce) * blend;
    }

    private static TyreForces applyCombinedSlip(double longitudinalForce, double lateralForce, double longitudinalLimit, double lateralLimit) {
        double demand = combinedSlipDemand(longitudinalForce, lateralForce, longitudinalLimit, lateralLimit);
        if (demand <= 1.0) {
            return new TyreForces(longitudinalForce, lateralForce, demand);
        }
        double scale = VehiclePhysics.combinedSlipScale(demand);
        return new TyreForces(longitudinalForce * scale, lateralForce * scale, demand);
    }

    private record TyreForces(double longitudinal, double lateral, double demand) {}
    private record WheelForces(double bodyLongitudinalForce, double bodyLateralForce, double demand, double slipAngle,
                               double relaxedLateralForce, double yawMoment, double wheelAngularSpeed,
                               double patchLongitudinalSpeed, double scrubHeatPower, double lateralScrubWork, double steeringSweepWork) {}
    private record WheelWearSample(double demand, double slipAngle, double longitudinalForce, double lateralForce,
                                   double normalLoad, double longitudinalScrubHeatPower, double wheelSurfaceSpeed,
                                   double lateralScrubWork, double steeringSweepWork, double brakeHeat) {}
    private record WheelThermalUpdate(double surfaceTemperatureC, double carcassTemperatureC, double slipExposure) {}

    private static double combinedSlipDemand(double longitudinalForce, double lateralForce, double longitudinalLimit, double lateralLimit) {
        double x = longitudinalForce / Math.max(1.0, longitudinalLimit);
        double y = lateralForce / Math.max(1.0, lateralLimit);
        return Math.sqrt(x * x + y * y);
    }

    private static double square(double value) {
        return value * value;
    }

    private static double smoothstep(double value) {
        double t = clamp(value, 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String formatLapTime(int millis) {
        int minutes = millis / 60000;
        int seconds = millis / 1000 % 60;
        int milliseconds = millis % 1000;
        return String.format("%d:%02d.%03d", minutes, seconds, milliseconds);
    }

    private static String formatVec(Vec3 vec) {
        return String.format("(%.4f, %.4f, %.4f)", vec.x, vec.y, vec.z);
    }

    private void playImpactFeedback(float severity) {
        if (lapStartedAt >= 0.0) lapProfileCollector.recordImpact();
        if (level() instanceof ServerLevel serverLevel) {
            playCollisionSound(serverLevel, severity, true);
            serverLevel.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.35, getZ(), Math.min(18, 4 + (int) severity), 0.35, 0.18, 0.35, 0.03);
            serverLevel.sendParticles(ParticleTypes.CRIT, getX(), getY() + 0.35, getZ(), Math.min(12, 2 + (int) (severity * 0.5f)), 0.25, 0.12, 0.25, 0.15);
        }
    }

    private void playCollisionSound(float severity, boolean metallic) {
        if (level() instanceof ServerLevel serverLevel) {
            playCollisionSound(serverLevel, severity, metallic);
        }
    }

    private void playCollisionSound(ServerLevel serverLevel, float severity, boolean metallic) {
        float volume = Math.min(2.0f, 0.35f + severity * 0.09f);
        float pitchBase = metallic ? 1.05f : 1.35f;
        float pitch = Math.max(0.55f, pitchBase - severity * 0.035f);
        serverLevel.playSound(null, getX(), getY(), getZ(), SoundEvents.METAL_HIT, SoundSource.BLOCKS, volume, pitch);
    }

    private void addDamage(float amount) {
        addComponentDamage(CarDamageComponent.CHASSIS, amount);
    }

    private void addComponentDamage(CarDamageComponent component, float amount) {
        if (rollbackReplay || !takesDamage() || level().isClientSide()) {
            return;
        }
        double crashRelMult = activeErsProfile != null ? activeErsProfile.rdReliability().crashDamageMult() : 1.0;
        float remainingImpact = amount * raceControlDamageModifier() * (float) crashRelMult;
        if (remainingImpact <= 0.0f) {
            return;
        }
        CarDamageComponent current = component;
        while (current != null && remainingImpact > 0.0f) {
            if (!componentCanAbsorbDamage(current)) {
                current = fallbackDamageComponent(current);
                continue;
            }

            float scale = componentDamageScale(current);
            float before = componentDamage(current);
            float applied = Math.min(remainingImpact * scale, 100.0f - before);
            if (applied <= 0.0f) {
                break;
            }
            setComponentDamage(current, before + applied);
            remainingImpact -= applied / scale;

            if (current == CarDamageComponent.CHASSIS) {
                if (!isComponentDestroyed(CarDamageComponent.ENGINE)) {
                    float transfer = applied * (float) CarComponentDamage.chassisToEngineTransferFraction(before);
                    setComponentDamage(CarDamageComponent.ENGINE, componentDamage(CarDamageComponent.ENGINE) + transfer);
                }
                if (componentDamage(CarDamageComponent.CHASSIS) >= 100.0f) {
                    destroyIfChassisFailed();
                }
            } else {
                addStructuralDamage(applied);
            }

            current = remainingImpact > 1.0E-4f ? fallbackDamageComponent(current) : null;
        }
    }

    private void addStructuralDamage(float applied) {
        if (!componentCanAbsorbDamage(CarDamageComponent.CHASSIS)) {
            return;
        }
        setComponentDamage(CarDamageComponent.CHASSIS, componentDamage(CarDamageComponent.CHASSIS) + applied * (float) COMPONENT_DAMAGE_STRUCTURAL_SHARE);
        if (componentDamage(CarDamageComponent.CHASSIS) >= 100.0f) {
            destroyIfChassisFailed();
        }
    }

    private boolean componentCanAbsorbDamage(CarDamageComponent component) {
        return componentDamage(component) < 100.0f;
    }

    private boolean isComponentDestroyed(CarDamageComponent component) {
        return componentDamage(component) >= 100.0f;
    }

    private CarDamageComponent fallbackDamageComponent(CarDamageComponent requested) {
        if (requested != CarDamageComponent.CHASSIS && componentCanAbsorbDamage(CarDamageComponent.CHASSIS)) {
            return CarDamageComponent.CHASSIS;
        }
        if (requested != CarDamageComponent.ENGINE && componentCanAbsorbDamage(CarDamageComponent.ENGINE)) {
            return CarDamageComponent.ENGINE;
        }
        return null;
    }

    private void destroyIfChassisFailed() {
        if (destructionTriggered || componentDamage(CarDamageComponent.CHASSIS) < 100.0f || !(level() instanceof ServerLevel serverLevel)) {
            return;
        }
        destructionTriggered = true;
        killSurvivalDriver(serverLevel);
        if (isBasicAiOwned() && com.openwheelracing.content.ai.BasicAiFleetManager.regenerateDestroyedCar(serverLevel, this)) {
            return;
        }
        destroyIntoMaterials(serverLevel);
    }

    private static float componentDamageScale(CarDamageComponent component) {
        return (float) (100.0 / componentEndurancePoints(component));
    }

    private static double componentEndurancePoints(CarDamageComponent component) {
        return switch (component) {
            case FRONT_END -> FRONT_END_ENDURANCE_POINTS;
            case REAR_END -> REAR_END_ENDURANCE_POINTS;
            case CHASSIS -> CHASSIS_ENDURANCE_POINTS;
            case ENGINE -> ENGINE_ENDURANCE_POINTS;
            case FRONT_LEFT_WHEEL, FRONT_RIGHT_WHEEL, REAR_LEFT_WHEEL, REAR_RIGHT_WHEEL -> SUSPENSION_ENDURANCE_POINTS;
        };
    }

    public static double frontEndEndurancePoints() {
        return FRONT_END_ENDURANCE_POINTS;
    }

    public static double rearEndEndurancePoints() {
        return REAR_END_ENDURANCE_POINTS;
    }

    public static double chassisEndurancePoints() {
        return CHASSIS_ENDURANCE_POINTS;
    }

    public static double suspensionCornerEndurancePoints() {
        return SUSPENSION_ENDURANCE_POINTS;
    }

    private void setComponentDamage(CarDamageComponent component, float damage) {
        float previousChassisDamage = componentDamage(CarDamageComponent.CHASSIS);
        switch (component) {
            case FRONT_END -> entityData.set(DAMAGE_FRONT_END, normalizeDamagePercent(damage));
            case REAR_END -> entityData.set(DAMAGE_REAR_END, normalizeDamagePercent(damage));
            case CHASSIS -> entityData.set(DAMAGE_CHASSIS, normalizeDamagePercent(damage));
            case ENGINE -> entityData.set(DAMAGE_ENGINE, normalizeDamagePercent(damage));
            case FRONT_LEFT_WHEEL -> entityData.set(DAMAGE_WHEEL_FL, normalizeDamagePercent(damage));
            case FRONT_RIGHT_WHEEL -> entityData.set(DAMAGE_WHEEL_FR, normalizeDamagePercent(damage));
            case REAR_LEFT_WHEEL -> entityData.set(DAMAGE_WHEEL_RL, normalizeDamagePercent(damage));
            case REAR_RIGHT_WHEEL -> entityData.set(DAMAGE_WHEEL_RR, normalizeDamagePercent(damage));
        }
        syncAggregateDamage();
        if (component == CarDamageComponent.CHASSIS) {
            syncDriverHealthWithChassis(previousChassisDamage, componentDamage(CarDamageComponent.CHASSIS));
        }
    }

    private void syncDriverHealthWithChassis(float previousDamage, float currentDamage) {
        if (currentDamage <= previousDamage || !(getControllingPassenger() instanceof ServerPlayer driver)
                || driver.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
            return;
        }
        if (currentDamage >= 100.0f) {
            return;
        }
        float chassisHealth = driver.getMaxHealth() * (1.0f - currentDamage / 100.0f);
        driver.setHealth(Math.min(driver.getHealth(), Math.max(0.0f, chassisHealth)));
    }

    private void killSurvivalDriver(ServerLevel serverLevel) {
        if (getControllingPassenger() instanceof ServerPlayer driver
                && driver.gameMode.getGameModeForPlayer() == GameType.SURVIVAL) {
            driver.hurtServer(serverLevel, damageSources().flyIntoWall(), Float.MAX_VALUE);
        }
    }

    private float componentDamage(CarDamageComponent component) {
        return switch (component) {
            case FRONT_END -> getFrontEndDamagePercent();
            case REAR_END -> getRearEndDamagePercent();
            case CHASSIS -> getChassisDamagePercent();
            case ENGINE -> getEngineDamagePercent();
            case FRONT_LEFT_WHEEL -> getFrontLeftWheelDamagePercent();
            case FRONT_RIGHT_WHEEL -> getFrontRightWheelDamagePercent();
            case REAR_LEFT_WHEEL -> getRearLeftWheelDamagePercent();
            case REAR_RIGHT_WHEEL -> getRearRightWheelDamagePercent();
        };
    }

    private CarDamageComponent classifyImpactComponent(Vec3 impactNormal, Vec3 movement) {
        Vec3 source = impactNormal.lengthSqr() > 1.0E-6 ? impactNormal : movement;
        if (source.lengthSqr() <= 1.0E-6) {
            return CarDamageComponent.CHASSIS;
        }
        Vec3 forward = Vec3.directionFromRotation(0.0f, getYRot());
        Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
        Vec3 direction = new Vec3(source.x, 0.0, source.z).normalize();
        double localForward = direction.dot(forward);
        double localRight = direction.dot(right);
        if (localForward >= COMPONENT_FRONT_THRESHOLD) {
            if (Math.abs(localRight) > COMPONENT_SIDE_WHEEL_THRESHOLD) {
                return localRight < 0.0 ? CarDamageComponent.FRONT_LEFT_WHEEL : CarDamageComponent.FRONT_RIGHT_WHEEL;
            }
            return CarDamageComponent.FRONT_END;
        }
        if (localForward <= COMPONENT_REAR_THRESHOLD) {
            if (Math.abs(localRight) > COMPONENT_SIDE_WHEEL_THRESHOLD) {
                return localRight < 0.0 ? CarDamageComponent.REAR_LEFT_WHEEL : CarDamageComponent.REAR_RIGHT_WHEEL;
            }
            return CarDamageComponent.REAR_END;
        }
        if (Math.abs(localRight) > COMPONENT_SIDE_WHEEL_THRESHOLD) {
            return localForward >= 0.0
                ? (localRight < 0.0 ? CarDamageComponent.FRONT_LEFT_WHEEL : CarDamageComponent.FRONT_RIGHT_WHEEL)
                : (localRight < 0.0 ? CarDamageComponent.REAR_LEFT_WHEEL : CarDamageComponent.REAR_RIGHT_WHEEL);
        }
        return CarDamageComponent.CHASSIS;
    }

    private CarDamageComponent classifyEntityImpactComponent(Entity target, Vec3 horizontalMovement) {
        CarDamageComponent component = componentHitByBox(target.getBoundingBox().inflate(0.08));
        return component == null ? classifyImpactComponent(entityImpactNormal(target, horizontalMovement), horizontalMovement) : component;
    }

    private CarDamageComponent classifyBlockImpactComponent(Vec3 impactDirection, Vec3 movement) {
        CarDamageComponent component = componentHitByBlockingShape(impactDirection);
        if (component != null) {
            return component;
        }
        return classifyImpactComponent(impactDirection, movement);
    }

    private CarDamageComponent componentHitByBlockingShape(Vec3 impactDirection) {
        CarDamageComponent best = null;
        double bestScore = Double.MAX_VALUE;
        Vec3 horizontalDirection = new Vec3(impactDirection.x, 0.0, impactDirection.z);
        if (horizontalDirection.lengthSqr() > 1.0E-6) {
            horizontalDirection = horizontalDirection.normalize();
        }
        for (CarComponentDefinition definition : damageableComponentDefinitions()) {
            if (!componentBoxIntersectsBlockingShape(definition.worldBox(this).inflate(0.04, 0.02, 0.04))) {
                continue;
            }
            Vec3 offset = definition.worldCenter(this).subtract(position());
            double score = -offset.dot(horizontalDirection) + componentPriority(definition.component) * 1.0E-3;
            if (score < bestScore) {
                bestScore = score;
                best = definition.component;
            }
        }
        return best;
    }

    private boolean componentBoxIntersectsBlockingShape(AABB box) {
        int x0 = (int) Math.floor(box.minX);
        int x1 = (int) Math.floor(box.maxX - 1.0E-6);
        int z0 = (int) Math.floor(box.minZ);
        int z1 = (int) Math.floor(box.maxZ - 1.0E-6);
        int y0 = (int) Math.floor(box.minY);
        int y1 = (int) Math.floor(box.maxY - 1.0E-6);
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = level().getBlockState(pos);
                    if (state.is(OWRBlocks.TRACK_LIGHT_EMITTER.get())) {
                        continue;
                    }
                    VoxelShape shape = state.getCollisionShape(level(), pos, CollisionContext.of(this));
                    if (!shape.isEmpty()) {
                        if (shape.bounds().move(pos).intersects(box)) {
                            return true;
                        }
                    } else if (!state.isAir() && !state.canBeReplaced() && !isSoftCollisionBlock(state)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private CarComponentDefinition[] damageableComponentDefinitions() {
        java.util.ArrayList<CarComponentDefinition> definitions = new java.util.ArrayList<>();
        for (CarComponentDefinition definition : COMPONENT_DEFINITIONS_WITH_ENGINE) {
            if (componentCanAbsorbDamage(definition.component)) {
                definitions.add(definition);
            }
        }
        return definitions.toArray(CarComponentDefinition[]::new);
    }

    private CarDamageComponent componentHitByBox(AABB worldBox) {
        CarDamageComponent best = null;
        double bestScore = Double.MAX_VALUE;
        for (CarComponentDefinition definition : damageableComponentDefinitions()) {
            if (!componentCanAbsorbDamage(definition.component) || !definition.worldBox(this).intersects(worldBox)) {
                continue;
            }
            Vec3 center = definition.worldCenter(this);
            double dx = center.x - (worldBox.minX + worldBox.maxX) * 0.5;
            double dz = center.z - (worldBox.minZ + worldBox.maxZ) * 0.5;
            double score = dx * dx + dz * dz + componentPriority(definition.component) * 1.0E-3;
            if (score < bestScore) {
                bestScore = score;
                best = definition.component;
            }
        }
        return best;
    }

    private static double componentPriority(CarDamageComponent component) {
        return switch (component) {
            case FRONT_END, REAR_END -> 0.0;
            case FRONT_LEFT_WHEEL, FRONT_RIGHT_WHEEL, REAR_LEFT_WHEEL, REAR_RIGHT_WHEEL -> 0.25;
            case CHASSIS -> 1.0;
            case ENGINE -> 2.0;
        };
    }

    private static final class CarComponentDefinition {
        private final CarDamageComponent component;
        private final double localX;
        private final double localZ;
        private final double halfWidth;
        private final double halfLength;

        private CarComponentDefinition(CarDamageComponent component, double localX, double localZ, double halfWidth, double halfLength) {
            if (halfWidth <= 0.0 || halfLength <= 0.0
                    || Math.abs(localX) + halfWidth > COMPONENT_BODY_HALF_WIDTH
                    || Math.abs(localZ) + halfLength > COMPONENT_BODY_HALF_LENGTH) {
                throw new IllegalArgumentException("Car component box exceeds rendered body bounds: " + component);
            }
            this.component = component;
            this.localX = localX;
            this.localZ = localZ;
            this.halfWidth = halfWidth;
            this.halfLength = halfLength;
        }

        private AABB worldBox(OpenwheelCarEntity car) { return worldBox(car, car.getYRot()); }

        private AABB worldBox(OpenwheelCarEntity car, float heading) {
            Vec3 center = worldCenter(car, heading);
            Vec3 forward = Vec3.directionFromRotation(0.0f, heading);
            Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
            double worldHalfX = Math.abs(right.x) * halfWidth + Math.abs(forward.x) * halfLength;
            double worldHalfZ = Math.abs(right.z) * halfWidth + Math.abs(forward.z) * halfLength;
            return new AABB(center.x - worldHalfX, center.y - COMPONENT_BOX_HALF_HEIGHT, center.z - worldHalfZ,
                center.x + worldHalfX, center.y + COMPONENT_BOX_HALF_HEIGHT, center.z + worldHalfZ);
        }

        private Vec3 worldCenter(OpenwheelCarEntity car) { return worldCenter(car, car.getYRot()); }

        private Vec3 worldCenter(OpenwheelCarEntity car, float heading) {
            Vec3 forward = Vec3.directionFromRotation(0.0f, heading);
            Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
            return car.position().add(right.scale(localX)).add(forward.scale(localZ)).add(0.0, COMPONENT_BOX_CENTER_Y, 0.0);
        }

        private ModularCollisionGeometry.Rectangle worldRectangle(OpenwheelCarEntity car) { return worldRectangle(car, car.getYRot()); }

        private ModularCollisionGeometry.Rectangle worldRectangle(OpenwheelCarEntity car, float heading) {
            Vec3 center = worldCenter(car, heading);
            Vec3 forward = Vec3.directionFromRotation(0.0f, heading);
            Vec3 right = new Vec3(forward.z, 0.0, -forward.x);
            return new ModularCollisionGeometry.Rectangle(center.x, center.z,
                right.x, right.z, forward.x, forward.z, halfWidth, halfLength);
        }
    }

    private void tickTyreCondition(double speedMetersPerSecond, SurfaceProfile surface,
            com.openwheelracing.content.block.TrackMoisture flMoisture, com.openwheelracing.content.block.TrackMoisture frMoisture,
            com.openwheelracing.content.block.TrackMoisture rlMoisture, com.openwheelracing.content.block.TrackMoisture rrMoisture,
            double steeringWear, double brakeInput, double brakeFrontBias,
            double maxBrakeForce,
            double mguKRegenPowerWatts, boolean eraBalance, boolean cleaningRun,
            WheelWearSample fl, WheelWearSample fr, WheelWearSample rl, WheelWearSample rr) {
        if (!usesTyreCondition()) {
            resetTyreThermalState();
            setTyreWearPercent(0.0f);
            return;
        }
        double compoundRollingHeatGain = tyreRollingHeatGainMultiplier(getTyreCompound());
        double compoundNearSaturationHeatGain = tyreNearSaturationHeatGainMultiplier(getTyreCompound()) * getTyreType().deformationHeatMultiplier();
        var tyreType = getTyreType();
        boolean eraSlick = eraBalance && tyreType == com.openwheelracing.content.car.TyreType.SLICK;
        double compoundCoolingGain = eraBalance ? 1.0 : tyreCoolingMultiplier(getTyreCompound());
        double frontBrakeHeatPowerPerTyre = VehiclePhysics.tyreBrakeHeatPowerPerTyre(brakeInput, TYRE_BRAKE_HEAT_POWER_PER_INPUT, brakeFrontBias);
        double rearFrictionBrakeFraction = VehiclePhysics.rearFrictionBrakeFraction(brakeInput, maxBrakeForce,
            speedMetersPerSecond, brakeFrontBias, mguKRegenPowerWatts);
        double rearBrakeHeatPowerPerTyre = VehiclePhysics.tyreBrakeHeatPowerPerTyre(brakeInput,
            TYRE_BRAKE_HEAT_POWER_PER_INPUT, 1.0 - brakeFrontBias) * rearFrictionBrakeFraction;
        double workingMin = getTyreType() == com.openwheelracing.content.car.TyreType.SLICK ? tyreWorkingTemperatureMin(getTyreCompound()) : getTyreType() == com.openwheelracing.content.car.TyreType.INTERMEDIATE ? 70.0 : 40.0;
        if (eraSlick) {
            var compound = EraSlickCompound.forIndex(getTyreCompound());
            workingMin = compound.workingMin();
        } else if (eraBalance) {
            var rain = WetTyrePhysics.eraRainTyre(tyreType);
            workingMin = rain.treadMin();
        }
        double ambientTemperatureC = currentTrackAmbientTemperatureC();
        WheelThermalUpdate flThermal = nextWheelTyreThermalState(tyreTemperatureFlC, tyreCarcassTemperatureFlC, tyreSlipExposureFl, speedMetersPerSecond, compoundRollingHeatGain, compoundNearSaturationHeatGain, frontBrakeHeatPowerPerTyre, surface.coolingMult * compoundCoolingGain * (eraBalance ? 1.0 : WetTyrePhysics.coolingMultiplier(tyreType, flMoisture, tyreTemperatureFlC)), eraBalance ? 1.0 : WetTyrePhysics.carcassCoolingMultiplier(tyreType, flMoisture, tyreCarcassTemperatureFlC), FRONT_TYRE_STATIONARY_COOLING_MULTIPLIER, FRONT_TYRE_WIND_COOLING_MULTIPLIER, ambientTemperatureC, flMoisture, fl, eraBalance, 0,
            workingMin, false, surface.countsAsTrack);
        WheelThermalUpdate frThermal = nextWheelTyreThermalState(tyreTemperatureFrC, tyreCarcassTemperatureFrC, tyreSlipExposureFr, speedMetersPerSecond, compoundRollingHeatGain, compoundNearSaturationHeatGain, frontBrakeHeatPowerPerTyre, surface.coolingMult * compoundCoolingGain * (eraBalance ? 1.0 : WetTyrePhysics.coolingMultiplier(tyreType, frMoisture, tyreTemperatureFrC)), eraBalance ? 1.0 : WetTyrePhysics.carcassCoolingMultiplier(tyreType, frMoisture, tyreCarcassTemperatureFrC), FRONT_TYRE_STATIONARY_COOLING_MULTIPLIER, FRONT_TYRE_WIND_COOLING_MULTIPLIER, ambientTemperatureC, frMoisture, fr, eraBalance, 1,
            workingMin, false, surface.countsAsTrack);
        WheelThermalUpdate rlThermal = nextWheelTyreThermalState(tyreTemperatureRlC, tyreCarcassTemperatureRlC, tyreSlipExposureRl, speedMetersPerSecond, compoundRollingHeatGain, compoundNearSaturationHeatGain, rearBrakeHeatPowerPerTyre, surface.coolingMult * compoundCoolingGain * (eraBalance ? 1.0 : WetTyrePhysics.coolingMultiplier(tyreType, rlMoisture, tyreTemperatureRlC)), eraBalance ? 1.0 : WetTyrePhysics.carcassCoolingMultiplier(tyreType, rlMoisture, tyreCarcassTemperatureRlC), REAR_TYRE_STATIONARY_COOLING_MULTIPLIER, REAR_TYRE_WIND_COOLING_MULTIPLIER, ambientTemperatureC, rlMoisture, rl, eraBalance, 2,
            workingMin, cleaningRun, surface.countsAsTrack);
        WheelThermalUpdate rrThermal = nextWheelTyreThermalState(tyreTemperatureRrC, tyreCarcassTemperatureRrC, tyreSlipExposureRr, speedMetersPerSecond, compoundRollingHeatGain, compoundNearSaturationHeatGain, rearBrakeHeatPowerPerTyre, surface.coolingMult * compoundCoolingGain * (eraBalance ? 1.0 : WetTyrePhysics.coolingMultiplier(tyreType, rrMoisture, tyreTemperatureRrC)), eraBalance ? 1.0 : WetTyrePhysics.carcassCoolingMultiplier(tyreType, rrMoisture, tyreCarcassTemperatureRrC), REAR_TYRE_STATIONARY_COOLING_MULTIPLIER, REAR_TYRE_WIND_COOLING_MULTIPLIER, ambientTemperatureC, rrMoisture, rr, eraBalance, 3,
            workingMin, cleaningRun, surface.countsAsTrack);
        tyreTemperatureFlC = flThermal.surfaceTemperatureC();
        tyreTemperatureFrC = frThermal.surfaceTemperatureC();
        tyreTemperatureRlC = rlThermal.surfaceTemperatureC();
        tyreTemperatureRrC = rrThermal.surfaceTemperatureC();
        tyreCarcassTemperatureFlC = flThermal.carcassTemperatureC();
        tyreCarcassTemperatureFrC = frThermal.carcassTemperatureC();
        tyreCarcassTemperatureRlC = rlThermal.carcassTemperatureC();
        tyreCarcassTemperatureRrC = rrThermal.carcassTemperatureC();
        tyreSlipExposureFl = flThermal.slipExposure();
        tyreSlipExposureFr = frThermal.slipExposure();
        tyreSlipExposureRl = rlThermal.slipExposure();
        tyreSlipExposureRr = rrThermal.slipExposure();
        if (!eraBalance) {
            updateLegacyTyreCondition(speedMetersPerSecond, surface, workingMin, fl, fr, rl, rr);
        }

        double wearModifier = raceControlTyreWearModifier();
        double flWear = eraBalance && onGround() ? eraTyreWear(fl, 0, tyreTemperatureFlC, tyreCarcassTemperatureFlC) * wearModifier : 0.0;
        double frWear = eraBalance && onGround() ? eraTyreWear(fr, 1, tyreTemperatureFrC, tyreCarcassTemperatureFrC) * wearModifier : 0.0;
        double rlWear = eraBalance && onGround() ? eraTyreWear(rl, 2, tyreTemperatureRlC, tyreCarcassTemperatureRlC) * wearModifier : 0.0;
        double rrWear = eraBalance && onGround() ? eraTyreWear(rr, 3, tyreTemperatureRrC, tyreCarcassTemperatureRrC) * wearModifier : 0.0;
        if (speedMetersPerSecond > 1.0) {
            double flLong = normalizedTyreForce(fl.longitudinalForce, fl.normalLoad);
            double flLat = normalizedTyreForce(fl.lateralForce, fl.normalLoad);
            double frLong = normalizedTyreForce(fr.longitudinalForce, fr.normalLoad);
            double frLat = normalizedTyreForce(fr.lateralForce, fr.normalLoad);
            double rlLong = normalizedTyreForce(rl.longitudinalForce, rl.normalLoad);
            double rlLat = normalizedTyreForce(rl.lateralForce, rl.normalLoad);
            double rrLong = normalizedTyreForce(rr.longitudinalForce, rr.normalLoad);
            double rrLat = normalizedTyreForce(rr.lateralForce, rr.normalLoad);
            double flDirectionChange = previousTyreForcesInitialized ? VehiclePhysics.tyreDirectionChangeSeverity(previousTyreForceLongFl, previousTyreForceLatFl, flLong, flLat) : 0.0;
            double frDirectionChange = previousTyreForcesInitialized ? VehiclePhysics.tyreDirectionChangeSeverity(previousTyreForceLongFr, previousTyreForceLatFr, frLong, frLat) : 0.0;
            double rlDirectionChange = previousTyreForcesInitialized ? VehiclePhysics.tyreDirectionChangeSeverity(previousTyreForceLongRl, previousTyreForceLatRl, rlLong, rlLat) : 0.0;
            double rrDirectionChange = previousTyreForcesInitialized ? VehiclePhysics.tyreDirectionChangeSeverity(previousTyreForceLongRr, previousTyreForceLatRr, rrLong, rrLat) : 0.0;
            double rdTyreWearMult = activeErsProfile != null ? activeErsProfile.rdPhysics().tyreWearMult() : 1.0;
            double wearScale = speedMetersPerSecond
                * setup.tyreWearMultiplier()
                * vehicleProfile().tyreWearMultiplier()
                * rdTyreWearMult
                * surface.wearMult
                * (eraBalance ? 1.0 : 1.0 + tyreGraining * 0.95 + tyrePatching * 0.45)
                * wearModifier;
            flWear += wheelTyreWear(fl, steeringWear * 0.10, flDirectionChange, tyreCarcassTemperatureFlC, getTyreCompound(), flMoisture, eraBalance) * wearScale * (eraBalance ? eraWearMultiplier(0, tyreTemperatureFlC, tyreCarcassTemperatureFlC) : 1.0);
            frWear += wheelTyreWear(fr, steeringWear * 0.10, frDirectionChange, tyreCarcassTemperatureFrC, getTyreCompound(), frMoisture, eraBalance) * wearScale * (eraBalance ? eraWearMultiplier(1, tyreTemperatureFrC, tyreCarcassTemperatureFrC) : 1.0);
            rlWear += wheelTyreWear(rl, 0.0, rlDirectionChange, tyreCarcassTemperatureRlC, getTyreCompound(), rlMoisture, eraBalance) * wearScale * (eraBalance ? eraWearMultiplier(2, tyreTemperatureRlC, tyreCarcassTemperatureRlC) : 1.0);
            rrWear += wheelTyreWear(rr, 0.0, rrDirectionChange, tyreCarcassTemperatureRrC, getTyreCompound(), rrMoisture, eraBalance) * wearScale * (eraBalance ? eraWearMultiplier(3, tyreTemperatureRrC, tyreCarcassTemperatureRrC) : 1.0);
            previousTyreForceLongFl = (float) flLong;
            previousTyreForceLatFl = (float) flLat;
            previousTyreForceLongFr = (float) frLong;
            previousTyreForceLatFr = (float) frLat;
            previousTyreForceLongRl = (float) rlLong;
            previousTyreForceLatRl = (float) rlLat;
            previousTyreForceLongRr = (float) rrLong;
            previousTyreForceLatRr = (float) rrLat;
            previousTyreForcesInitialized = true;
        } else {
            previousTyreForcesInitialized = false;
        }
        if (eraBalance || speedMetersPerSecond > 1.0) {
            addWheelTyreWear(flWear, frWear, rlWear, rrWear);
        }
        syncTyreTemperature();
    }

    private void updateLegacyTyreCondition(double speedMetersPerSecond, SurfaceProfile surface, double workingMin,
                                           WheelWearSample fl, WheelWearSample fr, WheelWearSample rl, WheelWearSample rr) {
        double speedFactor = clamp(speedMetersPerSecond / 52.0, 0.0, 1.35);
        double demand = (fl.demand + fr.demand + rl.demand + rr.demand) * 0.25;
        double excess = (Math.max(0.0, fl.demand - 1.0) + Math.max(0.0, fr.demand - 1.0) + Math.max(0.0, rl.demand - 1.0) + Math.max(0.0, rr.demand - 1.0)) * 0.25;
        double slipAngleLoad = (wheelSlipAngleLoad(fl) + wheelSlipAngleLoad(fr) + wheelSlipAngleLoad(rl) + wheelSlipAngleLoad(rr)) * 0.25;
        double workLoad = (wheelWorkLoad(fl, speedMetersPerSecond) + wheelWorkLoad(fr, speedMetersPerSecond) + wheelWorkLoad(rl, speedMetersPerSecond) + wheelWorkLoad(rr, speedMetersPerSecond)) * 0.25;
        double abuse = demand * 0.30 + excess * 1.70 + slipAngleLoad * 0.85 + workLoad * 0.20;
        double coldSeverity = clamp((workingMin - Math.min(frontTyreTemperatureC(), rearTyreTemperatureC())) / 18.0, 0.0, 1.0);
        double cleanRunning = surface.countsAsTrack && speedMetersPerSecond > 16.0 && demand < 0.82 && excess < 0.04 ? 1.0 : 0.0;
        tyreGraining = clamp(tyreGraining + coldSeverity * Math.max(0.0, abuse - 0.35) * TYRE_GRAIN_BUILD_RATE
            - cleanRunning * TYRE_GRAIN_CLEAN_RATE, 0.0, 1.0);
        double dirtySurface = surface.countsAsTrack ? 0.0 : surface == SurfaceProfile.WATER ? 0.0 : surface.wearMult;
        tyrePatching = clamp(tyrePatching + (dirtySurface * (0.25 + speedFactor) + excess * 0.30) * TYRE_PATCH_BUILD_RATE
            - cleanRunning * TYRE_PATCH_CLEAN_RATE, 0.0, 1.0);
    }

    private static double wheelSlipAngleLoad(WheelWearSample sample) {
        return Math.abs(sample.slipAngle) * (0.35 + Math.min(1.8, sample.demand));
    }

    private static double wheelWorkLoad(WheelWearSample sample, double speedMetersPerSecond) {
        double force = Math.sqrt(sample.longitudinalForce * sample.longitudinalForce + sample.lateralForce * sample.lateralForce);
        double load = force / Math.max(1.0, sample.normalLoad * ASPHALT_MU_LONGITUDINAL);
        return load * clamp(speedMetersPerSecond / 45.0, 0.0, 1.25);
    }

    private WheelThermalUpdate nextWheelTyreThermalState(double surfaceTemperatureC, double carcassTemperatureC, double slipExposure, double speedMetersPerSecond, double compoundRollingHeatGain, double compoundNearSaturationHeatGain, double brakeHeatPower, double surfaceCoolingMultiplier, double carcassCoolingMultiplier, double stationaryCoolingMultiplier, double windCoolingMultiplier, double ambientTemperatureC, com.openwheelracing.content.block.TrackMoisture moisture, WheelWearSample sample, boolean eraBalance, int wheel,
            double workingMin, boolean cleaningRun, boolean trackSurface) {
        if (eraBalance) {
            return nextEraWheelThermalState(surfaceTemperatureC, carcassTemperatureC, slipExposure,
                speedMetersPerSecond, surfaceCoolingMultiplier, carcassCoolingMultiplier, ambientTemperatureC,
                moisture, sample, wheel, workingMin, cleaningRun, trackSurface);
        }
        double frictionHeatPower = wheelFrictionHeatPower(sample, speedMetersPerSecond,
            compoundRollingHeatGain * TyrePressure.rollingResistance(entityData.get(TRACK_TYRE_PRESSURE), wheel),
            compoundNearSaturationHeatGain, getTyreType(), moisture);
        VehiclePhysics.TyreThermalState state = VehiclePhysics.nextTyreThermalState(
            surfaceTemperatureC,
            carcassTemperatureC,
            slipExposure,
            frictionHeatPower,
            brakeHeatPower,
            1.0,
            speedMetersPerSecond,
            surfaceCoolingMultiplier * slipstreamCoolingMultiplier,
            carcassCoolingMultiplier * slipstreamCoolingMultiplier,
            stationaryCoolingMultiplier,
            windCoolingMultiplier,
            sample.demand,
            sample.slipAngle,
            PHYSICS_DT,
            onGround(),
            ambientTemperatureC
        );
        return new WheelThermalUpdate(state.surfaceTemperatureC(), state.carcassTemperatureC(), state.slipExposure());
    }

    private WheelThermalUpdate nextEraWheelThermalState(double tread, double carcass, double exposure,
            double speed, double treadCooling, double carcassCooling,
            double ambient, com.openwheelracing.content.block.TrackMoisture moisture, WheelWearSample sample, int wheel,
            double workingMin, boolean cleaningRun, boolean trackSurface) {
        double longitudinalScrub = sample.longitudinalScrubHeatPower;
        double thermalSlipAngle = sample.slipAngle * EraTyreThermals.CORNERING_SLIP_MULTIPLIER;
        long pressure = entityData.get(TRACK_TYRE_PRESSURE);
        double surfaceWork = longitudinalScrub + sample.lateralScrubWork;
        var slick = getTyreType() == com.openwheelracing.content.car.TyreType.SLICK
            ? EraSlickCompound.forIndex(getTyreCompound()) : null;
        var rain = WetTyrePhysics.eraRainTyre(getTyreType());
        double steeringHeatFadeTemperature = tyreWorkingTemperatureMin(2);
        double lateralTreadWork = sample.lateralScrubWork + sample.steeringSweepWork + (wheel < 2 && slick != null
            ? EraTyreThermals.frontSteeringHeatWork(sample.lateralScrubWork, thermalSlipAngle, tread, steeringHeatFadeTemperature) : 0.0);
        double bulkTreadWork = longitudinalScrub + EraTyreThermals.bulkLateralTreadWork(lateralTreadWork);
        double treadHeat = EraTyreThermals.treadScrubHeat(bulkTreadWork, sample.wheelSurfaceSpeed, speed)
            * WetTyrePhysics.eraScrubHeatMultiplier(moisture.level())
            * EraTyreThermals.GENERATION_MULTIPLIER * EraTyreThermals.TREAD_SCRUB_MULTIPLIER;
        double rollingSpeed = Math.min(speed, Math.abs(sample.wheelSurfaceSpeed));
        double rollingHeat = VehiclePhysics.tyreRollingHeatPowerWatts(sample.normalLoad, rollingSpeed, ROLLING_RESISTANCE)
            * WetTyrePhysics.rollingHeatMultiplier(getTyreType(), moisture) * EraTyreThermals.GENERATION_MULTIPLIER
            * TyrePressure.rollingResistance(pressure, wheel);
        double treadRollingHeat = rollingHeat * EraTyreThermals.ROLLING_HEAT_TREAD_SHARE;
        double flexHeat = EraTyreThermals.deformationHeat(sample.longitudinalForce, sample.lateralForce, sample.normalLoad,
            rollingSpeed, thermalSlipAngle, longitudinalScrub);
        flexHeat *= EraTyreThermals.GENERATION_MULTIPLIER * TyrePressure.flexHeat(pressure, wheel);
        if (rain != null) flexHeat *= rain.flexHeatShare();
        double internalHeat = rollingHeat - treadRollingHeat + sample.brakeHeat + flexHeat;
        boolean grounded = onGround();
        double airTemperature = clamp(ambient, 0.0, 60.0);
        double treadAirCooling = treadCooling * slipstreamCoolingMultiplier;
        double carcassAirCooling = carcassCooling * slipstreamCoolingMultiplier;
        double waterContactSpeed = Math.max(speed, Math.abs(sample.wheelSurfaceSpeed));
        double waterHeatLoss = !grounded ? 0.0 : rain == null
            ? WetTyrePhysics.eraWaterHeatLoss(moisture.level(), tread, airTemperature, waterContactSpeed)
            : rain.waterHeatLoss(moisture.level(), moisture.depth(), tread, airTemperature, waterContactSpeed);
        double roadHeatLoss = grounded ? EraTyreThermals.loadedRoadLossWatts(tread, airTemperature, rollingSpeed,
            sample.normalLoad, TyrePressure.psi(pressure, wheel)) : 0.0;
        var state = EraTyreThermals.step(tread, carcass, exposure, treadHeat + treadRollingHeat - waterHeatLoss, internalHeat, speed,
            treadAirCooling, carcassAirCooling, airTemperature, sample.demand, thermalSlipAngle, PHYSICS_DT, grounded, wheel < 2,
            roadHeatLoss);
        if (thermalTelemetrySamples != null && !rollbackReplay && (!level().isClientSide() || clientPhysicsTelemetryTick)) {
            thermalTelemetrySamples[wheel] = new PhysicsTelemetryLogger.ThermalSample(airTemperature,
                longitudinalScrub, sample.lateralScrubWork, grounded ? treadHeat : 0.0,
                grounded ? rollingHeat : 0.0, grounded ? flexHeat : 0.0, grounded ? sample.brakeHeat : 0.0,
                EraTyreThermals.treadToCarcassWatts(tread, carcass),
                EraTyreThermals.treadAirLossWatts(tread, airTemperature, speed, treadAirCooling),
                roadHeatLoss + waterHeatLoss,
                EraTyreThermals.carcassAirLossWatts(carcass, airTemperature, speed, carcassAirCooling),
                eraTyreGrain[wheel], eraTyreBlister[wheel], eraTyreContamination[wheel]);
        }
        if (grounded && (speed > 0.5 || surfaceWork > 0.0)) {
            double scrub = EraTyreThermals.damagingScrub(surfaceWork);
            double burnoutScrub = cleaningRun && trackSurface && moisture.level() == 0
                ? EraTyreThermals.severity(longitudinalScrub - 8_000.0, 24_000.0) : 0.0;
            updateEraTreadCondition(wheel, state.surfaceTemperatureC(), state.carcassTemperatureC(),
                workingMin, slick == null ? rain.carcassMin() : EraSlickCompound.CARCASS_WORKING_MIN,
                slick == null ? rain.blisterOnset() : slick.blisterOnset(), scrub, speed, rollingSpeed, trackSurface, burnoutScrub, rain);
        }
        return new WheelThermalUpdate(state.surfaceTemperatureC(), state.carcassTemperatureC(), state.slipExposure());
    }

    private void updateEraTreadCondition(int wheel, double tread, double carcass, double treadMin, double carcassMin, double blisterOnset,
                                        double scrub, double speed, double rollingSpeed, boolean trackSurface,
                                        double burnoutScrub, WetTyrePhysics.EraRainTyre rain) {
        double wearScrub = wheel >= 2 ? scrub * REAR_TYRE_WEAR_RATE_MULTIPLIER : scrub;
        double grainScrub = rain == null ? wearScrub : wearScrub * rain.grainRate();
        double blisterScrub = rain == null ? wearScrub : wearScrub * rain.blisterRate();
        double grain = EraTyreThermals.grain(eraTyreGrain[wheel], tread, carcass, treadMin, carcassMin, grainScrub, PHYSICS_DT);
        double blister = EraTyreThermals.blisterAtThreshold(eraTyreBlister[wheel], tread, carcass, blisterOnset, blisterScrub, PHYSICS_DT);
        eraTyreGrain[wheel] = grain;
        eraTyreBlister[wheel] = blister;
        eraTyreContamination[wheel] = EraTyreThermals.contamination(eraTyreContamination[wheel],
            speed, rollingSpeed, trackSurface, grain, blister, scrub, burnoutScrub, PHYSICS_DT);
    }

    private double eraTyreWear(WheelWearSample sample, int wheel, double tread, double carcass) {
        // Contact scrub also abrades the tread during stationary wheelspin.
        double extraScrubWear = sample.longitudinalScrubHeatPower * 0.0000005;
        return extraScrubWear * eraWearMultiplier(wheel, tread, carcass);
    }

    private double eraWearMultiplier(int wheel, double tread, double carcass) {
        double condition = EraTyreThermals.wearMultiplier(tread, carcass, eraTyreGrain[wheel], eraTyreBlister[wheel]);
        var rain = WetTyrePhysics.eraRainTyre(getTyreType());
        return condition * (rain == null ? EraSlickCompound.forIndex(getTyreCompound()).treadWearMultiplier(tread)
            : rain.treadWearMultiplier(tread));
    }

    private static double wheelHeatDelta(WheelWearSample sample, double speedMetersPerSecond, double compoundRollingHeatGain, double compoundNearSaturationHeatGain, double brakeHeatPower) {
        double rollingHeat = VehiclePhysics.tyreRollingHeatPowerWatts(sample.normalLoad, speedMetersPerSecond, ROLLING_RESISTANCE) * compoundRollingHeatGain;
        double lateralNearSaturation = wheelLateralNearSaturation(sample);
        double nearSaturationHeat = Math.abs(sample.lateralForce) * lateralNearSaturation * lateralNearSaturation * speedMetersPerSecond * 0.55 * compoundNearSaturationHeatGain * VehiclePhysics.TYRE_SLIP_HEAT_FRACTION;
        double slipHeat = VehiclePhysics.tyreSlipHeatPowerWatts(sample.longitudinalForce, sample.lateralForce, sample.normalLoad, speedMetersPerSecond, sample.demand, sample.slipAngle);
        double heatPower = rollingHeat + nearSaturationHeat + slipHeat + brakeHeatPower;
        return VehiclePhysics.tyreHeatDeltaC(heatPower, 1.0, sample.longitudinalForce, sample.lateralForce, sample.normalLoad, PHYSICS_DT);
    }

    private static double wheelLateralNearSaturation(WheelWearSample sample) {
        return VehiclePhysics.tyreLateralNearSaturation(sample.lateralForce, sample.normalLoad);
    }

    private static double wheelFrictionHeatPower(WheelWearSample sample, double speedMetersPerSecond, double compoundRollingHeatGain, double compoundNearSaturationHeatGain, com.openwheelracing.content.car.TyreType tyreType, com.openwheelracing.content.block.TrackMoisture moisture) {
        double rollingHeat = VehiclePhysics.tyreRollingHeatPowerWatts(sample.normalLoad, speedMetersPerSecond, ROLLING_RESISTANCE) * compoundRollingHeatGain * WetTyrePhysics.rollingHeatMultiplier(tyreType, moisture);
        double lateralNearSaturation = wheelLateralNearSaturation(sample);
        double nearSaturationHeat = Math.abs(sample.lateralForce) * lateralNearSaturation * lateralNearSaturation * speedMetersPerSecond * 0.55 * compoundNearSaturationHeatGain * VehiclePhysics.TYRE_SLIP_HEAT_FRACTION * WetTyrePhysics.loadHeatMultiplier(moisture);
        double slipHeat = VehiclePhysics.tyreSlipHeatPowerWatts(sample.longitudinalForce, sample.lateralForce, sample.normalLoad, speedMetersPerSecond, sample.demand, sample.slipAngle) * WetTyrePhysics.scrubHeatMultiplier(moisture);
        double longitudinalScrubHeat = sample.longitudinalScrubHeatPower * WetTyrePhysics.scrubHeatMultiplier(moisture);
        return rollingHeat + nearSaturationHeat + slipHeat + longitudinalScrubHeat;
    }

    private static double wheelCoolingDelta(double temperatureC, double speedMetersPerSecond, double surfaceCoolingMultiplier, double stationaryCoolingMultiplier, double windCoolingMultiplier) {
        if (temperatureC <= TYRE_AMBIENT_TEMPERATURE_C) {
            return 0.0;
        }
        double stationaryRate = VehiclePhysics.TYRE_STATIONARY_COOLING_PER_SECOND * stationaryCoolingMultiplier;
        double windRate = VehiclePhysics.TYRE_WIND_COOLING_PER_MPS_SECOND * Math.max(0.0, speedMetersPerSecond) * windCoolingMultiplier;
        double coolingRate = (stationaryRate + windRate + VehiclePhysics.tyreHotCoolingRate(temperatureC)) * surfaceCoolingMultiplier;
        return (temperatureC - TYRE_AMBIENT_TEMPERATURE_C) * (1.0 - Math.exp(-coolingRate * PHYSICS_DT));
    }

    protected boolean takesDamage() {
        return true;
    }

    protected boolean usesTyreCondition() {
        return true;
    }

    private static double initialTyreTemperatureC(com.openwheelracing.content.car.TyreType type) {
        return switch (type) {
            case SLICK -> TYRE_INITIAL_TEMPERATURE_C;
            case INTERMEDIATE -> 65.0;
            case WET -> 40.0;
        };
    }

    private double currentTrackAmbientTemperatureC() {
        return level() instanceof ServerLevel serverLevel
            ? com.openwheelracing.content.block.TrackAmbientTemperature.get(serverLevel, blockPosition())
            : TYRE_AMBIENT_TEMPERATURE_C;
    }

    protected void resetTyreThermalState() {
        double initialTemperatureC = initialTyreTemperatureC(getTyreType());
        if (getTyreType() == com.openwheelracing.content.car.TyreType.SLICK
                && VehiclePhysicsPresetState.current(level()) == VehiclePhysicsPreset.ERA) {
            initialTemperatureC = ERA_SLICK_BLANKET_TEMPERATURE_C;
        }
        if (usesEraTyreCondition() && WetTyrePhysics.eraRainTyre(getTyreType()) != null) {
            initialTemperatureC = getTyreType() == com.openwheelracing.content.car.TyreType.WET
                ? currentTrackAmbientTemperatureC() : 60.0;
        }
        tyreTemperatureFlC = initialTemperatureC;
        tyreTemperatureFrC = initialTemperatureC;
        tyreTemperatureRlC = initialTemperatureC;
        tyreTemperatureRrC = initialTemperatureC;
        tyreCarcassTemperatureFlC = initialTemperatureC;
        tyreCarcassTemperatureFrC = initialTemperatureC;
        tyreCarcassTemperatureRlC = initialTemperatureC;
        tyreCarcassTemperatureRrC = initialTemperatureC;
        tyreSlipExposureFl = 0.0;
        tyreSlipExposureFr = 0.0;
        tyreSlipExposureRl = 0.0;
        tyreSlipExposureRr = 0.0;
        previousTyreForcesInitialized = false;
        resetSyncedTyreTemperatureCache();
        tyreGraining = 0.0;
        tyrePatching = 0.0;
        java.util.Arrays.fill(eraTyreGrain, 0.0);
        java.util.Arrays.fill(eraTyreBlister, 0.0);
        java.util.Arrays.fill(eraTyreContamination, 0.0);
        if (!level().isClientSide()) entityData.set(TREAD_CONTAMINATION, 0);
        syncTyreTemperature();
    }

    private double frontTyreTemperatureC() {
        return (tyreTemperatureFlC + tyreTemperatureFrC) * 0.5;
    }

    private double rearTyreTemperatureC() {
        return (tyreTemperatureRlC + tyreTemperatureRrC) * 0.5;
    }

    private double averageTyreTemperatureC() {
        return (frontTyreTemperatureC() + rearTyreTemperatureC()) * 0.5;
    }

    private void resetSyncedTyreTemperatureCache() {
        lastSyncedTyreTemperatureFlC = Float.NaN;
        lastSyncedTyreTemperatureFrC = Float.NaN;
        lastSyncedTyreTemperatureRlC = Float.NaN;
        lastSyncedTyreTemperatureRrC = Float.NaN;
    }

    protected void syncTyreTemperature() {
        syncTyreBlistering();
        double ambientTemperatureC = currentTrackAmbientTemperatureC();
        float fl = (float) clamp(tyreTemperatureFlC, ambientTemperatureC, 145.0);
        float fr = (float) clamp(tyreTemperatureFrC, ambientTemperatureC, 145.0);
        float rl = (float) clamp(tyreTemperatureRlC, ambientTemperatureC, 145.0);
        float rr = (float) clamp(tyreTemperatureRrC, ambientTemperatureC, 145.0);
        float carcassFl = (float) clamp(tyreCarcassTemperatureFlC, ambientTemperatureC, 145.0);
        float carcassFr = (float) clamp(tyreCarcassTemperatureFrC, ambientTemperatureC, 145.0);
        float carcassRl = (float) clamp(tyreCarcassTemperatureRlC, ambientTemperatureC, 145.0);
        float carcassRr = (float) clamp(tyreCarcassTemperatureRrC, ambientTemperatureC, 145.0);
        entityData.set(TYRE_CARCASS_TEMPERATURE_FL, carcassFl);
        entityData.set(TYRE_CARCASS_TEMPERATURE_FR, carcassFr);
        entityData.set(TYRE_CARCASS_TEMPERATURE_RL, carcassRl);
        entityData.set(TYRE_CARCASS_TEMPERATURE_RR, carcassRr);
        boolean changed = false;
        if (Float.isNaN(lastSyncedTyreTemperatureFlC)
                || Math.abs(fl - lastSyncedTyreTemperatureFlC) >= TYRE_SYNC_EPSILON_C) {
            lastSyncedTyreTemperatureFlC = fl;
            entityData.set(TYRE_TEMPERATURE_FL, fl);
            changed = true;
        }
        if (Float.isNaN(lastSyncedTyreTemperatureFrC)
                || Math.abs(fr - lastSyncedTyreTemperatureFrC) >= TYRE_SYNC_EPSILON_C) {
            lastSyncedTyreTemperatureFrC = fr;
            entityData.set(TYRE_TEMPERATURE_FR, fr);
            changed = true;
        }
        if (Float.isNaN(lastSyncedTyreTemperatureRlC)
                || Math.abs(rl - lastSyncedTyreTemperatureRlC) >= TYRE_SYNC_EPSILON_C) {
            lastSyncedTyreTemperatureRlC = rl;
            entityData.set(TYRE_TEMPERATURE_RL, rl);
            changed = true;
        }
        if (Float.isNaN(lastSyncedTyreTemperatureRrC)
                || Math.abs(rr - lastSyncedTyreTemperatureRrC) >= TYRE_SYNC_EPSILON_C) {
            lastSyncedTyreTemperatureRrC = rr;
            entityData.set(TYRE_TEMPERATURE_RR, rr);
            changed = true;
        }
        if (changed) {
            entityData.set(TYRE_TEMPERATURE, (fl + fr + rl + rr) * 0.25f);
        }
    }

    private void syncTyreBlistering() {
        for (int wheel = 0; wheel < eraTyreBlister.length; wheel++) {
            entityData.set(TYRE_BLISTER_DATA.get(wheel), (float) eraTyreBlister[wheel]);
        }
    }

    public static double tyreWorkingTemperatureMin(int compound) {
        return VehiclePhysics.tyreOptimalTemperatureC(compound) - 5.0;
    }

    public static double tyreWorkingTemperatureMax(int compound) {
        return VehiclePhysics.tyreOptimalTemperatureC(compound) + 5.0;
    }

    public static double tyreTemperatureMuMultiplier(int compound, double temperatureC) {
        return VehiclePhysics.tyreTemperatureGripMultiplier(compound, temperatureC);
    }

    private static double blendedTyreMuCoefficient(int compound, double surfaceTemperatureC, double carcassTemperatureC) {
        return 0.25 * tyreTemperatureMuMultiplier(compound, surfaceTemperatureC)
            + 0.75 * tyreTemperatureMuMultiplier(compound, carcassTemperatureC);
    }

    private double tyreMuAt(double surfaceTemperatureC, double carcassTemperatureC, boolean eraBalance, int wheel) {
        if (!usesTyreCondition()) {
            // These tyres use the vehicle profile's grip at any temperature.
            return 1.0;
        }
        if (eraBalance) {
            var type = getTyreType();
            int compound = getTyreCompound();
            var rain = WetTyrePhysics.eraRainTyre(type);
            double treadGrip = rain == null ? EraSlickCompound.forIndex(compound).treadGrip(surfaceTemperatureC)
                : rain.dryGrip() * rain.temperatureGrip(surfaceTemperatureC, rain.treadMin(), rain.treadMax());
            double carcassGrip = rain == null ? EraSlickCompound.carcassGrip(carcassTemperatureC)
                : rain.dryGrip() * rain.temperatureGrip(carcassTemperatureC, rain.carcassMin(), rain.carcassMax());
            return EraTyreThermals.grip(treadGrip, carcassGrip, eraTyreGrain[wheel], eraTyreBlister[wheel], eraTyreContamination[wheel]);
        }
        if (getTyreType() == com.openwheelracing.content.car.TyreType.SLICK) {
            return blendedTyreMuCoefficient(getTyreCompound(), surfaceTemperatureC, carcassTemperatureC);
        }
        return setup.tyreMuCoefficient() * (0.25 * WetTyrePhysics.temperatureGrip(getTyreType(), surfaceTemperatureC)
            + 0.75 * WetTyrePhysics.temperatureGrip(getTyreType(), carcassTemperatureC));
    }

    public static double tyreTemperatureWearMultiplier(int compound, double temperatureC) {
        double hotSeverity = clamp((temperatureC - 125.0) / 20.0, 0.0, 1.0);
        return 1.0 + hotSeverity * 1.15;
    }

    private static double tyreRollingHeatGainMultiplier(int compound) {
        return switch (compound) {
            case 0 -> 0.78;
            case 1 -> 0.90;
            case 2 -> 1.00;
            case 3 -> 1.18;
            default -> 1.36;
        };
    }

    private static double tyreNearSaturationHeatGainMultiplier(int compound) {
        return switch (compound) {
            case 0 -> 0.82;
            case 1 -> 0.92;
            case 2 -> 1.00;
            case 3 -> 1.20;
            default -> 1.42;
        };
    }

    private static double tyreCoolingMultiplier(int compound) {
        return switch (compound) {
            case 0 -> 0.87;
            case 1 -> 0.94;
            case 2 -> 1.00;
            case 3 -> 1.08;
            default -> 1.18;
        };
    }

    private static double normalizedTyreForce(double force, double normalLoad) {
        return clamp(force / Math.max(1.0, normalLoad * ASPHALT_MU_LONGITUDINAL), -1.0, 1.0);
    }

    private double wheelTyreWear(WheelWearSample sample, double steeringWear, double directionChange, double tyreTemperatureC, int compound, com.openwheelracing.content.block.TrackMoisture moisture, boolean eraBalance) {
        double slipScale = eraBalance ? EraTyreThermals.CORNERING_SLIP_MULTIPLIER : 1.0;
        double wearLoad = wheelSlipAngleLoad(sample) * slipScale + steeringWear;
        if (eraBalance) {
            wearLoad *= EraTyreThermals.corneringScrubScale(sample.slipAngle * slipScale);
            directionChange *= 0.5;
        }
        double excess = Math.max(0.0, sample.demand - (eraBalance ? 1.08 : 1.0));
        return (TYRE_WEAR_BASE_RATE * (0.25 + sample.demand)
            + TYRE_WEAR_SLIP_RATE * wearLoad * WetTyrePhysics.scrubWearMultiplier(getTyreType(), moisture)
            + TYRE_WEAR_EXCESS_RATE * excess
            + TYRE_WEAR_DIRECTION_CHANGE_RATE * directionChange)
            * (eraBalance ? 1.0 : tyreTemperatureWearMultiplier(compound, tyreTemperatureC)
                * WetTyrePhysics.temperatureWear(getTyreType(), tyreTemperatureC));
    }

    private void addWheelTyreWear(double flWear, double frWear, double rlWear, double rrWear) {
        setTyreWearPercents(
            getTyreWearFlPercent() + (float) flWear,
            getTyreWearFrPercent() + (float) frWear,
            getTyreWearRlPercent() + (float) (rlWear * REAR_TYRE_WEAR_RATE_MULTIPLIER),
            getTyreWearRrPercent() + (float) (rrWear * REAR_TYRE_WEAR_RATE_MULTIPLIER)
        );
    }

    private float raceControlDamageModifier() {
        return level() instanceof ServerLevel serverLevel ? (float) OWRRaceControlState.get(serverLevel).getCarDamageModifier() : 1.0f;
    }

    private float raceControlTyreWearModifier() {
        return level() instanceof ServerLevel serverLevel ? (float) OWRRaceControlState.get(serverLevel).getTyreWearModifier() : 1.0f;
    }
}
