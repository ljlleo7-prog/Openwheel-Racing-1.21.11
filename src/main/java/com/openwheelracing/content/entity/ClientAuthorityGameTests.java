package com.openwheelracing.content.entity;

import com.mojang.authlib.GameProfile;
import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.assist.KeyboardController;
import com.openwheelracing.content.race.LapTimingDriver;
import com.openwheelracing.content.race.OWRLapProfiles;
import com.openwheelracing.content.race.OWRLapRecords;
import com.openwheelracing.content.race.OWRRaceControlState;
import com.openwheelracing.content.track.TrackDefinition;
import com.openwheelracing.content.track.TrackDefinitionsData;
import com.openwheelracing.content.track.survey.SurveyRoute;
import com.openwheelracing.content.track.survey.TrackSurveyData;
import com.openwheelracing.network.TechnicalRulesNetwork;
import com.openwheelracing.network.VehicleRollbackNetwork;
import com.openwheelracing.registry.OWREntities;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Real login admission, accepted client segments and server lap recording, including finish bursts. */
public final class ClientAuthorityGameTests {
    private static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
        DeferredRegister.create(Registries.TEST_FUNCTION, OpenwheelRacing.MODID);
    static {
        FUNCTIONS.register("client_authority", () -> ClientAuthorityGameTests::test);
        FUNCTIONS.register("shared_car_authority", () -> ClientAuthorityGameTests::sharedCar);
        FUNCTIONS.register("car_contacts", () -> ClientAuthorityGameTests::carContacts);
        FUNCTIONS.register("barrier_scraping", () -> ClientAuthorityGameTests::barrierScraping);
        FUNCTIONS.register("safety_car_handling", () -> ClientAuthorityGameTests::safetyCarHandling);
        FUNCTIONS.register("safety_car_timing", () -> ClientAuthorityGameTests::safetyCarTiming);
    }
    private ClientAuthorityGameTests() {}
    public static void register(IEventBus bus) { FUNCTIONS.register(bus); }

    private static final class Driver {
        final ServerPlayer player;
        TechnicalRulesNetwork.Challenge challenge;
        boolean rejected;
        final List<VehicleRollbackNetwork.Update> corrections = new ArrayList<>();
        Driver(GameTestHelper helper, String name) {
            player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new GameProfile(UUID.randomUUID(), name), ClientInformation.createDefault());
            player.setInvulnerable(true);
            new ServerGamePacketListenerImpl(helper.getLevel().getServer(), new Connection(PacketFlow.SERVERBOUND),
                player, CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
                @Override public void send(Packet<?> packet) {
                    if (packet instanceof ClientboundCustomPayloadPacket payload
                            && payload.payload() instanceof TechnicalRulesNetwork.Challenge message) challenge = message;
                    if (packet instanceof ClientboundCustomPayloadPacket payload
                            && payload.payload() instanceof VehicleRollbackNetwork.Update update) corrections.add(update);
                }
                @Override public void disconnect(Component reason) { rejected = true; }
            };
            helper.getLevel().addNewPlayer(player);
        }
        void verify() {
            TechnicalRulesNetwork.answer(player, new TechnicalRulesNetwork.Answer(challenge.nonce(),
                PerformanceRules.fingerprint(), PerformanceRules.probe(challenge.preset())));
        }
        void close(GameTestHelper helper) {
            TechnicalRulesNetwork.clear(player.getUUID());
            player.stopRiding();
            helper.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }
    }

    private static void validateEraWheelCoupledRpm(GameTestHelper helper, Vec3 start) {
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), helper.getLevel());
        try {
            car.setPos(start);
            car.setOnGround(true);
            car.shiftLocal(1);
            var strongBrake = com.openwheelracing.content.car.PedalProfile.FACTORY.withPoint(0, 150).withPoint(1, 150);
            car.setSetup(car.getSetup().withPedalProfiles(strongBrake.packed(), 0L));
            car.setDeltaMovement(0.0, 0.0, 0.55);
            car.replayRollbackFrame(new VehicleRollbackNetwork.Frame(car.getId(), 0, 1, 1, car.position(),
                car.getYRot(), 0.0f, 1.0f, 0.0f, true, false, car.getGear(), true, 0,
                car.getUUID(), car.level().dimension().identifier().toString(), car.captureRollbackMotion()));
            double axleSpeedKmh = (car.getWheelAngularSpeedRl() + car.getWheelAngularSpeedRr()) * 0.5
                * VehiclePhysics.NOMINAL_WHEEL_RADIUS_METERS * 3.6;
            double coupledRpm = axleSpeedKmh * car.getRedlineRpm() / VehiclePhysics.gearTopSpeedKmh(1, car.getSetup());
            int expectedRpm = (int) Math.clamp(coupledRpm, car.getIdleRpm(), car.getRedlineRpm());
            helper.assertTrue(car.getRpm() == expectedRpm, "Era RPM must follow the final rear axle rotation");
            helper.assertTrue(Math.abs(car.getSpeedKmh() - axleSpeedKmh) > 0.1,
                "RPM fixture must differentiate rear wheel speed from road speed");
        } finally {
            car.discard();
        }
    }

    private static void validateForwardClutchRecovery(GameTestHelper helper, Vec3 start) {
        var level = helper.getLevel();
        var presets = VehiclePhysicsPresetState.get(level.getServer());
        var previousPreset = presets.preset();
        var asphalt = com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get();
        for (int z = -180; z <= 18; z++) {
            for (int x = -2; x <= 2; x++) {
                level.setBlock(BlockPos.containing(start.add(x, -1, z)), asphalt.defaultBlockState(), 3);
            }
        }
        try {
            for (var preset : VehiclePhysicsPreset.values()) {
                presets.setPreset(preset);
                runForwardClutchRecovery(helper, start, 120.0, false, preset);
            }
            presets.setPreset(VehiclePhysicsPreset.ERA);
            runForwardClutchRecovery(helper, start, 12.0, true, VehiclePhysicsPreset.ERA);
        } finally {
            presets.setPreset(previousPreset);
        }
    }

    private static void runForwardClutchRecovery(GameTestHelper helper, Vec3 start, double backwardSpeedKmh,
                                                  boolean tractionControl, VehiclePhysicsPreset preset) {
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), helper.getLevel());
        try {
            car.setPos(start);
            car.setOnGround(true);
            car.shiftLocal(1);
            car.setTractionControlEnabled(tractionControl);
            car.setErsMode(OpenwheelCarEntity.ERS_MODE_HARVEST);
            car.setDeltaMovement(0, 0, -backwardSpeedKmh / VehiclePhysics.KMH_PER_BLOCK_PER_TICK);
            int tick = 1;
            runEraThermalPhase(car, tick++, 1, 1.0f, 0.0f, 0.0f);
            double initialRearForce = car.getDebugRlLongForce() + car.getDebugRrLongForce();
            helper.assertTrue(initialRearForce > 500.0 && car.getDebugVelocityLong() < 0.0
                && car.getWheelAngularSpeedRl() < 0.0 && car.getWheelAngularSpeedRr() < 0.0,
                preset + " clutch must generate positive rear force while the wheels remain in reverse: " + initialRearForce);
            helper.assertTrue(car.getRpm() <= car.getIdleRpm() + 175,
                preset + " backward wheel speed must not drag the engine above its clutch ramp");
            while (car.getDebugVelocityLong() < 0.0 && tick <= 120) {
                int previousRpm = car.getRpm();
                runEraThermalPhase(car, tick++, 1, 1.0f, 0.0f, 0.0f);
                helper.assertTrue(car.getRpm() <= previousRpm + 175,
                    preset + " loaded clutch RPM must rise gradually until forward travel");
            }
            helper.assertTrue(car.getDebugVelocityLong() >= 0.0,
                preset + " throttle alone must stop the backward roll within six seconds");
            double stopTime = (tick - 1) / 20.0;
            runEraThermalPhase(car, tick, 5, 1.0f, 0.0f, 0.0f);
            helper.assertTrue(car.getDebugVelocityLong() > 1.0 && car.onGround(),
                preset + " throttle must pull the car forward after stopping the backward roll");
            com.mojang.logging.LogUtils.getLogger().info(
                "{} forward clutch: starting speed {} km/h backward, initial rear thrust {} N, stop time {} s, TC {}",
                preset, backwardSpeedKmh, Math.round(initialRearForce), stopTime, tractionControl);
        } finally {
            car.discard();
        }
    }

    private static void validateEraBurnout(GameTestHelper helper, Vec3 start) {
        var level = helper.getLevel();
        var presets = VehiclePhysicsPresetState.get(level.getServer());
        var previousPreset = presets.preset();
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        try {
            presets.setPreset(VehiclePhysicsPreset.ERA);
            long profile = com.openwheelracing.content.car.PedalProfile.FACTORY.withPoint(0, 122).packed();
            long frontReferenceProfile = new com.openwheelracing.content.car.PedalProfile(profile)
                .withReference(com.openwheelracing.content.car.PedalProfile.Reference.FRONT).packed();
            var setup = car.getSetup().withPedalProfiles(frontReferenceProfile, profile).withTyreCompound(2).withTuning(2, 13);
            var encoded = com.openwheelracing.content.car.PrototypeCarSetup.CODEC
                .encodeStart(com.mojang.serialization.JsonOps.INSTANCE, setup).getOrThrow();
            var restored = com.openwheelracing.content.car.PrototypeCarSetup.CODEC
                .parse(com.mojang.serialization.JsonOps.INSTANCE, encoded).getOrThrow();
            helper.assertTrue(restored.equals(setup) && restored.throttleProfile() == profile && restored.brakeProfile() == frontReferenceProfile,
                "Fitted pedal curves must survive setup serialization and service");
            for (int x = -4; x <= 4; x++) {
                for (int z = -4; z <= 5; z++) {
                    level.setBlock(BlockPos.containing(start.add(x, -1, z)),
                        com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState(), 3);
                }
            }
            validateEraWheelCoupledRpm(helper, start);
            long steering = com.openwheelracing.content.car.SteeringProfile.FACTORY.withPoint(0, 48).packed();
            double defaultLock = eraSteeringProfileAngle(level, start, 0L, 0);
            double reducedLock = eraSteeringProfileAngle(level, start, steering, 0);
            double trimmedLock = eraSteeringProfileAngle(level, start, steering, 1);
            helper.assertTrue(defaultLock > reducedLock
                    && Math.abs(Math.toDegrees(reducedLock) - 12.0) < 0.1
                    && Math.abs(Math.toDegrees(trimmedLock) - 12.0 / 1.02) < 0.1,
                "ERA must use the requested 12-degree angle and apply cockpit ratio trim to it");

            var low = com.openwheelracing.content.car.PedalProfile.FACTORY.withPoint(0, 10).withPoint(1, 10);
            var high = com.openwheelracing.content.car.PedalProfile.FACTORY.withPoint(0, 150).withPoint(1, 150);
            double lowThrottle = eraPedalTestSpeed(level, start, low.packed(), 0.0, 1.0f, 0.0f, 6);
            double highThrottle = eraPedalTestSpeed(level, start, high.packed(), 0.0, 1.0f, 0.0f, 6);
            helper.assertTrue(highThrottle > lowThrottle + 0.1,
                "The higher throttle profile must permit more acceleration");
            double lowBraking = eraPedalTestSpeed(level, start, low.packed(), 0.55, 0.0f, 1.0f, 4);
            double highBraking = eraPedalTestSpeed(level, start, high.packed(), 0.55, 0.0f, 1.0f, 4);
            helper.assertTrue(highBraking < lowBraking - 0.1,
                "The higher brake-pressure profile must permit more deceleration");

            car.setPos(start);
            car.setOnGround(true);
            car.shiftLocal(1);
            car.setErsMode(OpenwheelCarEntity.ERS_MODE_HARVEST);
            car.setSetup(car.getSetup().withPedalProfiles(0L, low.packed()));
            double peakWheelSpeed = 0.0;
            for (int tick = 1; tick <= 40; tick++) {
                car.replayRollbackFrame(new VehicleRollbackNetwork.Frame(car.getId(), 0, tick, tick, car.position(),
                    car.getYRot(), 1.0f, 1.0f, 0.0f, true, false, car.getGear(), true, 0,
                    car.getUUID(), level.dimension().identifier().toString(), car.captureRollbackMotion(), true));
                double wheelSpeed = Math.abs(car.getWheelAngularSpeedRl() * VehiclePhysics.NOMINAL_WHEEL_RADIUS_METERS);
                peakWheelSpeed = Math.max(peakWheelSpeed, wheelSpeed);
                helper.assertTrue(car.getRpm() <= car.getRedlineRpm(), "Burnout RPM must stay within redline");
            }
            helper.assertTrue(peakWheelSpeed > 4.0, "Rear wheels must spin during the burnout. Wheel speed " + peakWheelSpeed);
            helper.assertTrue(car.position().distanceTo(start) < 1.0,
                "Front brakes should hold the car near its start. Distance " + car.position().distanceTo(start));
            com.mojang.logging.LogUtils.getLogger().info("ERA burnout: rear tread {} C, carcass {} C, peak wheel speed {} m/s",
                car.getTyreTemperatureRlCelsius(), car.getTyreCarcassTemperatureRlCelsius(), peakWheelSpeed);
            helper.assertTrue(car.getTyreTemperatureRlCelsius() > car.getTyreCarcassTemperatureRlCelsius(),
                "A stationary burnout must heat the driven tread first");
            var release = car.captureRollbackMotion();
            helper.assertTrue(release.counters()[18] == 1, "Driven wheelspin must carry into the release frame");
            // Begin with enough residual rotation to observe more than one tick of the torque response.
            release.state()[23] = 70;
            release.state()[24] = 70;
            car.restoreRollbackMotion(release);
            car.setOnGround(true);
            double beforeRelease = car.getSpeedKmh();
            runEraThermalPhase(car, 41, 1, 0.0f, 0.0f, 0.0f);
            helper.assertTrue(car.getWheelAngularSpeedRl() < 70 && car.getTyreScrubSpeedRlMetersPerSecond() > 1.0,
                "The rear wheel must shed speed without instantly snapping to the road");
            helper.assertTrue(car.getSpeedKmh() > beforeRelease + 0.1,
                "Residual rear wheelspin must continue to propel the car after pedal release");
            validateEraWetContactDrying(helper, start);
            validateEraThermalDriving(helper, start);
            validateEraThermalCornering(helper, start.add(-24, 0, 22));
            validateEraTyreWeave(helper, start.add(55, 0, 0));
            // Extend the skidpad along the direction of the fast sideways entry.
            for (int x = -110; x < -54; x++) {
                for (int z = -40; z <= 60; z++) {
                    level.setBlock(BlockPos.containing(start.add(-24 + x, -1, 22 + z)),
                        com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState(), 3);
                }
            }
            validateEraHighSpeedTrailBraking(helper, start.add(-24, 0, -22));
            validateHeldSteeringSpinRecovery(helper, start.add(-24, 0, 22));
            for (int compound : new int[] {1, 3}) {
                car.applyTyres(compound, com.openwheelracing.content.car.TyreType.SLICK);
                var fitted = car.captureRollbackMotion().state();
                for (int layer = 25; layer <= 32; layer++) {
                    helper.assertTrue(fitted[layer] == 70.0,
                        "Fresh ERA C" + (compound + 1) + " slicks must start at blanket temperature");
                }
            }
            presets.setPreset(VehiclePhysicsPreset.CLASSIC);
            validateHeldSteeringSpinRecovery(helper, start.add(-24, 0, 22));
            validateClassicDonut(helper, start);

        } finally {
            car.discard();
            presets.setPreset(previousPreset);
        }
    }

    private static double eraSteeringProfileAngle(net.minecraft.server.level.ServerLevel level, Vec3 start,
                                                  long steering, int trimDirection) {
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        try {
            car.setPos(start);
            car.setOnGround(true);
            car.setDriverSteeringProfile(steering);
            if (trimDirection != 0) {
                car.adjustCockpitControl(OpenwheelCarEntity.CockpitControl.STEERING_RATIO, trimDirection);
            }
            runEraThermalPhase(car, 1, 20, 0.0f, 0.0f, 1.0f);
            return Math.abs(car.getSteeringAngleRadians());
        } finally {
            car.discard();
        }
    }

    private static void validateEraWetContactDrying(GameTestHelper helper, Vec3 start) {
        var level = helper.getLevel();
        var asphalt = com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState();
        var property = com.openwheelracing.content.block.WettableTrack.MOISTURE;
        var soaking = com.openwheelracing.content.block.TrackMoisture.SOAKING;
        for (int z = -4; z <= 42; z++) {
            for (int x = -3; x <= 3; x++) {
                level.setBlock(BlockPos.containing(start.add(x, -1, z)), asphalt.setValue(property, soaking), 3);
            }
        }
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        try {
            car.setPos(start);
            car.setOnGround(true);
            for (int gear = 0; gear < 3; gear++) car.shiftLocal(1);
            car.setAbsEnabled(false);
            long strongBrake = com.openwheelracing.content.car.PedalProfile.FACTORY
                .withPoint(0, 150).withPoint(1, 150).withPoint(2, 150).withPoint(3, 150).packed();
            car.setSetup(car.getSetup().withPedalProfiles(strongBrake, 0L));
            car.setDeltaMovement(0, 0, 1.65);
            runEraThermalPhase(car, 1, 20, 0.0f, 1.0f, 0.0f);
            int cleared = 0;
            for (int z = -2; z <= 35; z++) {
                for (int x = -2; x <= 1; x++) {
                    if (level.getBlockState(BlockPos.containing(start.add(x, -1, z))).getValue(property) != soaking) cleared++;
                }
                helper.assertTrue(level.getBlockState(BlockPos.containing(start.add(3, -1, z))).getValue(property) == soaking,
                    "Wet braking should only dry contacted patches");
            }
            helper.assertTrue(cleared >= 4, "Hard braking should leave a drier line. Cleared patches " + cleared);
        } finally {
            car.discard();
            for (int z = -4; z <= 42; z++) {
                for (int x = -3; x <= 3; x++) {
                    level.setBlock(BlockPos.containing(start.add(x, -1, z)), asphalt, 3);
                }
            }
        }
    }

    private static void validateEraThermalDriving(GameTestHelper helper, Vec3 start) {
        var level = helper.getLevel();
        var asphalt = com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState();
        for (int z = 0; z <= 3_700; z++) {
            for (int x = -2; x <= 2; x++) {
                level.setBlock(BlockPos.containing(start.add(x, -1, z)), asphalt, 3);
            }
        }
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        try {
            car.setPos(start);
            car.setOnGround(true);
            car.shiftLocal(1);
            car.setErsMode(OpenwheelCarEntity.ERS_MODE_HARVEST);
            for (int tick = 1; tick <= 150; tick++) {
                double gearLimit = VehiclePhysics.gearTopSpeedKmh(car.getGear(), car.getSetup());
                if (car.getSpeedKmh() >= gearLimit * 0.87) {
                    car.shiftLocal(1);
                }
                runEraThermalPhase(car, tick, 1, 1.0f, 0.0f, 0.0f);
            }
            double accelerationSpeed = car.getSpeedKmh();
            var hotTyres = car.captureRollbackMotion();
            // The checkpoint packs tread temperatures followed by carcass temperatures.
            java.util.Arrays.fill(hotTyres.state(), 25, 33, 105.0);
            car.restoreRollbackMotion(hotTyres);
            car.syncTyreTemperature();
            double rearAtSpeed = car.getTyreTemperatureRlCelsius();
            var recordedPhysics = car.startPhysicsTelemetry();
            runEraThermalPhase(car, 151, 95, 0.0f, 0.0f, 0.0f);
            double coastSpeed = car.getSpeedKmh();
            double rearAfterCoast = car.getTyreTemperatureRlCelsius();
            double frontBeforeBrake = car.getTyreCarcassTemperatureFlCelsius();
            runEraThermalPhase(car, 246, 35, 0.0f, 1.0f, 0.0f);
            car.stopPhysicsTelemetry();
            var rows = java.nio.file.Files.readAllLines(recordedPhysics);
            var columns = List.of(rows.getFirst().split(","));
            int brakeHeat = columns.indexOf("fl_brake_heat_w");
            int treadCooling = columns.indexOf("fl_tread_air_loss_w");
            helper.assertTrue(rows.size() == 131
                && Double.parseDouble(rows.get(1).split(",")[treadCooling]) > 0.0
                && rows.subList(96, rows.size()).stream()
                    .anyMatch(row -> Double.parseDouble(row.split(",")[brakeHeat]) > 0.0),
                "Physics recording must expose actual coast cooling and friction-brake heating");
            double frontAfterBrake = car.getTyreCarcassTemperatureFlCelsius();
            com.mojang.logging.LogUtils.getLogger().info(
                "ERA thermal drive: {}", String.format(java.util.Locale.ROOT,
                    "speed %.1f/%.1f/%.1f km/h, rear tread %.2f to %.2f C on coast, front carcass %.2f to %.2f C under braking",
                    accelerationSpeed, coastSpeed, car.getSpeedKmh(), rearAtSpeed, rearAfterCoast,
                    frontBeforeBrake, frontAfterBrake));
            helper.assertTrue(accelerationSpeed > 135.0 && coastSpeed > 120.0
                && car.getSpeedKmh() < coastSpeed - 30.0
                && level.getBlockState(BlockPos.containing(car.position().add(0, -0.25, 0))).is(asphalt.getBlock()),
                "Thermal drive must complete acceleration, coasting and braking on the asphalt");
            helper.assertTrue(rearAfterCoast < rearAtSpeed && rearAfterCoast > rearAtSpeed - 7.0,
                "The hot driven tread should cool gradually on the straight. Temperature " + rearAfterCoast);
            helper.assertTrue(frontAfterBrake > frontBeforeBrake, "Friction braking must warm the front carcass");
            car.restoreRollbackMotion(hotTyres);
            validateEraHighSpeedCruise(helper, car, asphalt.getBlock());
            validateEraRainTyreCooling(helper, start.add(0, 0, 25));
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Unable to verify the thermal physics recording", exception);
        } finally {
            car.discard();
        }
    }

    private static void validateEraRainTyreCooling(GameTestHelper helper, Vec3 start) {
        var level = helper.getLevel();
        var property = com.openwheelracing.content.block.WettableTrack.MOISTURE;
        var asphalt = com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState();
        var dry = com.openwheelracing.content.block.TrackMoisture.DRY;
        var soaking = com.openwheelracing.content.block.TrackMoisture.SOAKING;
        for (var type : List.of(com.openwheelracing.content.car.TyreType.INTERMEDIATE,
                com.openwheelracing.content.car.TyreType.WET)) {
            double dryTread = 0.0;
            for (var moisture : List.of(dry, soaking)) {
                for (int z = -4; z <= 500; z++) {
                    for (int x = -2; x <= 2; x++) {
                        level.setBlock(BlockPos.containing(start.add(x, -1, z)), asphalt.setValue(property, moisture), 3);
                    }
                }
                var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
                try {
                    car.setPos(start);
                    car.setOnGround(true);
                    car.applyTyres(3, type);
                    for (int gear = 0; gear < 4; gear++) car.shiftLocal(1);
                    car.setDeltaMovement(0, 0, 150.0 / 72.0);
                    var seed = car.captureRollbackMotion();
                    java.util.Arrays.fill(seed.state(), 25, 33, 80.0);
                    car.restoreRollbackMotion(seed);
                    runEraThermalPhase(car, 1, 100, 0.3f, 0.0f, 0.0f);
                    double tread = car.getTyreTemperatureFlCelsius();
                    com.mojang.logging.LogUtils.getLogger().info("ERA {} on {} after 5 s: tread {} C, carcass {} C",
                        type, moisture, tread, car.getTyreCarcassTemperatureFlCelsius());
                    helper.assertTrue(car.getZ() > start.z + 100 && car.getZ() < start.z + 500,
                        "Rain-tyre cooling fixture must roll along the test straight");
                    if (moisture == dry) {
                        dryTread = tread;
                    } else {
                        helper.assertTrue(tread < dryTread - 3.0,
                            type + " must shed more tread heat on soaking asphalt. Dry " + dryTread + " C, wet " + tread + " C");
                    }
                } finally {
                    car.discard();
                }
            }
        }
    }

    private static void validateEraHighSpeedCruise(GameTestHelper helper, OpenwheelCarEntity car,
                                                   net.minecraft.world.level.block.Block asphalt) {
        car.setSetup(car.getSetup().withTuning(1, 3).withTuning(2, 9));
        car.setErsMode(OpenwheelCarEntity.ERS_MODE_BALANCED);
        int tick = 281;
        while (car.getSpeedKmh() < 305.0 && tick < 600) {
            if (car.getSpeedKmh() >= 0.87 * VehiclePhysics.gearTopSpeedKmh(car.getGear(), car.getSetup())) {
                car.shiftLocal(1);
            }
            runEraThermalPhase(car, tick++, 1, 1.0f, 0.0f, 0.0f);
        }
        helper.assertTrue(car.getSpeedKmh() >= 305.0, "The cruise fixture must reach 305 km/h. Speed " + car.getSpeedKmh());
        var hotTyres = car.captureRollbackMotion();
        java.util.Arrays.fill(hotTyres.state(), 25, 33, 105.0);
        java.util.Arrays.fill(hotTyres.state(), 88, 92, 0.8);
        car.restoreRollbackMotion(hotTyres);
        double startZ = car.getZ();
        int startTick = tick;
        double minimumSpeed = car.getSpeedKmh();
        double maximumSpeed = minimumSpeed;
        boolean checkedPickup = false;
        while (car.getZ() - startZ < 2_200.0 && tick - startTick < 600) {
            float throttle = (float) Math.clamp(0.45 + (307.0 - car.getSpeedKmh()) * 0.13, 0.0, 1.0);
            runEraThermalPhase(car, tick++, 1, throttle, 0.0f, 0.0f);
            minimumSpeed = Math.min(minimumSpeed, car.getSpeedKmh());
            maximumSpeed = Math.max(maximumSpeed, car.getSpeedKmh());
            if (!checkedPickup && car.getZ() - startZ >= 500.0) {
                double[] condition = car.captureRollbackMotion().state();
                for (int wheel = 0; wheel < 4; wheel++) {
                    helper.assertTrue(condition[88 + wheel] < 0.08,
                        "Clean rolling should shed over 90% of pickup on wheel " + wheel + " in 500 m");
                }
                checkedPickup = true;
            }
        }
        double distance = car.getZ() - startZ;
        com.mojang.logging.LogUtils.getLogger().info("ERA 2.2 km cruise: {}",
            String.format(java.util.Locale.ROOT,
                "%.1f m in %.2f s at %.1f–%.1f km/h; front tread/carcass %.2f/%.2f C, rear %.2f/%.2f C (all started at 105 C)",
                distance, (tick - startTick) / 20.0, minimumSpeed, maximumSpeed,
                car.getTyreTemperatureFlCelsius(), car.getTyreCarcassTemperatureFlCelsius(),
                car.getTyreTemperatureRlCelsius(), car.getTyreCarcassTemperatureRlCelsius()));
        helper.assertTrue(distance >= 2_200.0 && minimumSpeed >= 300.0
            && helper.getLevel().getBlockState(BlockPos.containing(car.position().add(0, -0.25, 0))).is(asphalt),
            "The 2.2 km thermal cruise must stay above 300 km/h and finish on track");
        helper.assertTrue(car.getTyreCarcassTemperatureFlCelsius() - car.getTyreTemperatureFlCelsius() < 11.0
            && car.getTyreCarcassTemperatureRlCelsius() - car.getTyreTemperatureRlCelsius() < 11.0,
            "Rolling heat should limit the tread-to-carcass temperature gap on the high-speed straight");
    }

    private static void validateEraThermalCornering(GameTestHelper helper, Vec3 start) {
        var level = helper.getLevel();
        var asphalt = com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState();
        for (int x = -54; x <= 54; x++) {
            for (int z = -54; z <= 54; z++) {
                level.setBlock(BlockPos.containing(start.add(x, -1, z)), asphalt, 3);
            }
        }
        for (int compound : new int[] {1, 3}) {
            validateEraThermalCorneringCompound(helper, start, compound);
        }
    }

    private static void validateEraThermalCorneringCompound(GameTestHelper helper, Vec3 start, int compound) {
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), helper.getLevel());
        try {
            car.setPos(start);
            car.setOnGround(true);
            car.applyTyres(compound, com.openwheelracing.content.car.TyreType.SLICK);
            car.shiftLocal(1);
            car.setErsMode(OpenwheelCarEntity.ERS_MODE_HARVEST);
            runEraThermalPhase(car, 1, 25, 0.6f, 0.0f, 0.0f);
            double before = car.getTyreTemperatureCelsius();
            double yaw = 0.0;
            for (int tick = 26; tick <= 265; tick++) {
                float heading = car.getYRot();
                float throttle = car.getSpeedKmh() < 43.0 ? 0.45f : 0.0f;
                runEraThermalPhase(car, tick, 1, throttle, 0.0f, 1.0f);
                yaw += Math.abs(net.minecraft.util.Mth.wrapDegrees(car.getYRot() - heading));
                var offset = car.position().subtract(start);
                helper.assertTrue(Math.abs(offset.y) < 0.25 && Math.abs(offset.x) < 53.0 && Math.abs(offset.z) < 53.0,
                    "The keyboard cornering run must stay on the skidpad. Position offset " + offset);
            }
            com.mojang.logging.LogUtils.getLogger().info(
                "ERA C{} skidpad: yaw {} degrees, speed {} km/h, mean tread {} to {} C, front carcass {} / {} C",
                compound + 1, yaw, car.getSpeedKmh(), before, car.getTyreTemperatureCelsius(),
                car.getTyreCarcassTemperatureFlCelsius(), car.getTyreCarcassTemperatureFrCelsius());
            helper.assertTrue(yaw > 360.0 && car.getSpeedKmh() > 20.0,
                "The thermal skidpad must exercise sustained cornering under power");
        } finally {
            car.discard();
        }
    }

    private static void validateEraTyreWeave(GameTestHelper helper, Vec3 start) {
        var level = helper.getLevel();
        var asphalt = com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get();
        for (int x = -58; x <= 58; x++) {
            for (int z = -2; z <= 340; z++) {
                level.setBlock(BlockPos.containing(start.add(x, -1, z)), asphalt.defaultBlockState(), 3);
            }
        }
        double lowSpeedTread = runEraTyreWeave(helper, start, 72.0);
        double higherSpeedTread = runEraTyreWeave(helper, start, 115.0);
        helper.assertTrue(lowSpeedTread >= 70.6 && higherSpeedTread >= 70.6,
            "Ten seconds of weaving must warm fresh front tread at both speeds: " + lowSpeedTread + " / " + higherSpeedTread);
    }

    private static double runEraTyreWeave(GameTestHelper helper, Vec3 start, double targetSpeedKmh) {
        var level = helper.getLevel();
        var asphalt = com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get();
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        try {
            car.setPos(start);
            car.setOnGround(true);
            car.applyTyres(3, com.openwheelracing.content.car.TyreType.SLICK);
            car.shiftLocal(1);
            if (targetSpeedKmh > 90.0) car.shiftLocal(1);
            car.setErsMode(OpenwheelCarEntity.ERS_MODE_HARVEST);
            car.setDeltaMovement(0.0, 0.0, targetSpeedKmh / 72.0);
            for (int tick = 0; tick < 200; tick++) {
                float steering = (tick + 5) / 10 % 2 == 0 ? 1.0f : -1.0f;
                float throttle = (float) Math.clamp(0.18 + (targetSpeedKmh - car.getSpeedKmh()) * 0.12, 0.0, 1.0);
                runEraThermalPhase(car, tick + 1, 1, throttle, 0.0f, steering);
                helper.assertTrue(car.onGround() && level.getBlockState(BlockPos.containing(
                    car.position().add(0, -0.25, 0))).is(asphalt), "The tyre weave must stay on the asphalt: " + car.position().subtract(start));
            }
            double frontTread = (car.getTyreTemperatureFlCelsius() + car.getTyreTemperatureFrCelsius()) * 0.5;
            helper.assertTrue(Math.abs(car.getSpeedKmh() - targetSpeedKmh) < 5.0,
                "The tyre weave must maintain its target speed: " + car.getSpeedKmh());
            com.mojang.logging.LogUtils.getLogger().info("ERA C4 tyre weave: front tread {} C, carcass {}/{} C, rear tread {}/{} C, speed {} km/h, offset {}",
                frontTread, car.getTyreCarcassTemperatureFlCelsius(), car.getTyreCarcassTemperatureFrCelsius(),
                car.getTyreTemperatureRlCelsius(), car.getTyreTemperatureRrCelsius(), car.getSpeedKmh(), car.position().subtract(start));
            return frontTread;
        } finally {
            car.discard();
        }
    }

    private static void runEraThermalPhase(OpenwheelCarEntity car, int firstTick, int ticks, float throttle, float brake, float steering) {
        for (int tick = firstTick; tick < firstTick + ticks; tick++) {
            car.replayRollbackFrame(new VehicleRollbackNetwork.Frame(car.getId(), 0, tick, tick, car.position(),
                car.getYRot(), throttle, brake, steering, true, false, car.getGear(), true, 0,
                car.getUUID(), car.level().dimension().identifier().toString(), car.captureRollbackMotion()));
        }
    }

    private static void validateEraHighSpeedTrailBraking(GameTestHelper helper, Vec3 start) {
        var level = helper.getLevel();
        for (boolean abs : new boolean[] {false, true}) {
            var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
            try {
                car.setPos(start);
                car.setOnGround(true);
                for (int gear = 0; gear < 6; gear++) car.shiftLocal(1);
                car.setAbsEnabled(abs);
                car.setErsMode(OpenwheelCarEntity.ERS_MODE_BALANCED);
                car.setDeltaMovement(0, 0, 245.0 / 72.0);
                var warmTyres = car.captureRollbackMotion();
                java.util.Arrays.fill(warmTyres.state(), 25, 33, 105.0);
                car.restoreRollbackMotion(warmTyres);
                runEraThermalPhase(car, 1, 10, 0.6f, 0.0f, 1.0f);
                double entrySpeed = car.getSpeedKmh();
                double entryYaw = Math.abs(car.getDebugYawRate());
                var cornerEntry = car.captureRollbackMotion();
                double peakSideslip = 0.0;
                double peakYaw = entryYaw;
                for (int tick = 11; tick <= 28; tick++) {
                    runEraThermalPhase(car, tick, 1, 0.0f, 1.0f, 1.0f);
                    peakYaw = Math.max(peakYaw, Math.abs(car.getDebugYawRate()));
                    peakSideslip = Math.max(peakSideslip, Math.toDegrees(Math.atan2(
                        Math.abs(car.getDebugVelocityLat()), Math.abs(car.getDebugVelocityLong()))));
                }
                com.mojang.logging.LogUtils.getLogger().info(
                    "ERA trail braking: ABS {}, speed {} to {}, entry yaw {}, peak yaw {}, peak sideslip {}",
                    abs, entrySpeed, car.getSpeedKmh(), entryYaw, peakYaw, peakSideslip);
                helper.assertTrue(entrySpeed > 220 && entryYaw > 0.2 && car.getSpeedKmh() < entrySpeed - 45,
                    "Trail-braking fixture must enter a high-speed corner and decelerate under full braking");
                helper.assertTrue(peakSideslip < 15 && peakYaw < 1.3,
                    "Full keyboard braking in a fast corner should not develop into a spin. Sideslip " + peakSideslip
                        + ", yaw " + peakYaw + ", ABS " + abs);
                car.restoreRollbackMotion(cornerEntry);
                car.setDriverTrailBraking(0);
                runEraThermalPhase(car, 29, 8, 0.0f, 0.30f, 1.0f);
                double oldAngle = Math.abs(car.getSteeringAngleRadians());

                car.restoreRollbackMotion(cornerEntry);
                car.setDriverTrailBraking(100);
                runEraThermalPhase(car, 37, 8, 0.0f, 0.30f, 1.0f);
                double trailAngle = Math.abs(car.getSteeringAngleRadians());
                helper.assertTrue(trailAngle > oldAngle * 1.1 && car.getSpeedKmh() < entrySpeed,
                    "Trail-braking steering must preserve turn-in while the car decelerates. Old angle "
                        + Math.toDegrees(oldAngle) + ", trail angle " + Math.toDegrees(trailAngle));
            } finally {
                car.discard();
            }
        }
    }

    private static void validateHeldSteeringSpinRecovery(GameTestHelper helper, Vec3 start) {
        var level = helper.getLevel();
        for (double startingSpeed : new double[] {0.8, 33.0, 56.0}) {
            var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
            try {
                car.setPos(start);
                car.setOnGround(true);
                car.shiftLocal(1);
                car.setDeltaMovement(-startingSpeed * 0.8 / 20.0, 0.0, startingSpeed * 0.6 / 20.0);
                var spin = car.captureRollbackMotion();
                double initialYaw = startingSpeed < 1.0 ? 0.9 : 3.0;
                spin.state()[16] = initialYaw;
                car.restoreRollbackMotion(spin);
                double peakYaw = initialYaw;
                double lateYaw = 0.0;
                double turns = 0.0;
                for (int tick = 1; tick <= 140; tick++) {
                    float heading = car.getYRot();
                    runEraThermalPhase(car, tick, 1, 0.0f, 0.0f, 1.0f);
                    double yaw = Math.abs(car.getDebugYawRate());
                    peakYaw = Math.max(peakYaw, yaw);
                    turns += Math.abs(net.minecraft.util.Mth.wrapDegrees(car.getYRot() - heading)) / 360.0;
                    var velocity = car.getDeltaMovement();
                    var forward = Vec3.directionFromRotation(0.0f, car.getYRot());
                    double longitudinal = Math.abs(velocity.dot(forward)) * 20.0;
                    double lateral = Math.abs(velocity.x * forward.z - velocity.z * forward.x) * 20.0;
                    if (tick >= 130 && longitudinal <= Math.max(lateral, yaw * 1.95)) {
                        lateYaw = Math.max(lateYaw, yaw);
                    }
                }
                com.mojang.logging.LogUtils.getLogger().info("Held-steering spin: {} m/s, peak yaw {}, late spin yaw {}, turns {}, speed {}, offset {}, grounded {}",
                    startingSpeed, peakYaw, lateYaw, turns, car.getSpeedKmh(), car.position().subtract(start), car.onGround());
                helper.assertTrue(lateYaw < 0.12 && turns < 2.0 && peakYaw < initialYaw * 1.5,
                    "Held steering must let the spin settle. Initial speed " + startingSpeed + ", peak yaw " + peakYaw
                        + ", late yaw " + lateYaw + ", turns " + turns);
            } finally {
                car.discard();
            }
        }
    }

    private static void validateClassicDonut(GameTestHelper helper, Vec3 start) {
        var level = helper.getLevel();
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        try {
            for (int x = -12; x <= 12; x++) {
                for (int z = -12; z <= 12; z++) {
                    level.setBlock(BlockPos.containing(start.add(x, -1, z)),
                        com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState(), 3);
                }
            }
            car.setPos(start);
            car.setOnGround(true);
            car.shiftLocal(1);
            car.setErsMode(OpenwheelCarEntity.ERS_MODE_HARVEST);
            double yaw = 0.0;
            double peakScrub = 0.0;
            for (int tick = 1; tick <= 140; tick++) {
                boolean holding = tick <= 40;
                float yawBefore = car.getYRot();
                car.replayRollbackFrame(new VehicleRollbackNetwork.Frame(car.getId(), 0, tick, tick, car.position(),
                    yawBefore, 1.0f, holding ? 1.0f : 0.0f, holding ? 0.0f : 1.0f, true, false, car.getGear(), true, 0,
                    car.getUUID(), level.dimension().identifier().toString(), car.captureRollbackMotion(), true));
                helper.assertTrue(car.getRpm() <= car.getRedlineRpm(), "Classic override must keep the RPM cap");
                if (holding) {
                    peakScrub = Math.max(peakScrub, car.getTyreScrubSpeedRlMetersPerSecond());
                    helper.assertTrue(car.position().distanceTo(start) < 1.0, "Classic front brakes must hold a burnout");
                } else {
                    yaw += Math.IEEEremainder(car.getYRot() - yawBefore, 360.0);
                }
            }
            helper.assertTrue(peakScrub > 4.0, "Classic must generate rear scrub during the burnout. Scrub " + peakScrub);
            helper.assertTrue(Math.abs(yaw) >= 360.0, "Classic override must complete a full donut. Yaw " + yaw
                + ", distance " + car.position().distanceTo(start));
        } finally {
            car.discard();
        }
    }

    private static double eraPedalTestSpeed(ServerLevel level, Vec3 start, long profile, double initialSpeed,
                                             float throttle, float brake, int steps) {
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        try {
            car.setPos(start);
            car.setOnGround(true);
            car.setDeltaMovement(0.0, 0.0, initialSpeed);
            car.shiftLocal(1);
            car.setErsMode(OpenwheelCarEntity.ERS_MODE_HARVEST);
            car.setSetup(car.getSetup().withPedalProfiles(brake > 0.0f ? profile : 0L, throttle > 0.0f ? profile : 0L));
            for (int tick = 1; tick <= steps; tick++) {
                car.replayRollbackFrame(new VehicleRollbackNetwork.Frame(car.getId(), 0, tick, tick, car.position(),
                    car.getYRot(), throttle, brake, 0.0f, true, false, car.getGear(), true, 0,
                    car.getUUID(), level.dimension().identifier().toString(), car.captureRollbackMotion()));
            }
            return car.getSpeedKmh();
        } finally {
            car.discard();
        }
    }

    private static void validateCustomControllerAdmission(GameTestHelper helper, Vec3 start) {
        Driver driver = new Driver(helper, "custom-assist");
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), helper.getLevel());
        var directory = FMLPaths.CONFIGDIR.get().resolve("openwheelracing-assists");
        String basename = driver.player.getUUID().toString();
        var path = directory.resolve(basename + ".wasm");
        try {
            Files.createDirectories(directory);
            // A Wasm module that exports owr_step_v1 and returns its key mask argument.
            Files.write(path, HexFormat.of().parseHex(
                "0061736d01000000010b0160067c7c7c7c7c7f017f03020100070f010b6f77725f737465705f763100000a0601040020050b"));
            var controller = KeyboardController.load(directory, basename);
            TechnicalRulesNetwork.begin(driver.player);
            TechnicalRulesNetwork.answer(driver.player, new TechnicalRulesNetwork.Answer(driver.challenge.nonce(),
                PerformanceRules.fingerprint(), PerformanceRules.probe(driver.challenge.preset()),
                controller.digest(), "different"));
            helper.assertTrue(driver.rejected && !TechnicalRulesNetwork.customAssist(driver.player.getUUID()),
                "Mismatched controller probe must reject admission");

            driver.rejected = false;
            TechnicalRulesNetwork.begin(driver.player);
            TechnicalRulesNetwork.answer(driver.player, new TechnicalRulesNetwork.Answer(driver.challenge.nonce(),
                PerformanceRules.fingerprint(), PerformanceRules.probe(driver.challenge.preset()),
                controller.digest(), controller.probe(driver.challenge.nonce().getLeastSignificantBits())));
            helper.assertTrue(!driver.rejected && TechnicalRulesNetwork.customAssist(driver.player.getUUID()),
                "Approved custom controller must be admitted");

            car.setPos(start);
            car.setOnGround(true);
            helper.assertTrue(driver.player.startRiding(car, true, false), "Approved driver can mount the car");
            var ghost = car.replayVehicle(car.captureRollbackCheckpoint());
            try {
                for (var simulated : List.of(car, ghost)) {
                    simulated.replayRollbackFrame(new VehicleRollbackNetwork.Frame(simulated.getId(), 0, 1, 1,
                        simulated.position(), simulated.getYRot(), 0, 0, 1, false, false, simulated.getGear(), true, 0,
                        simulated.getUUID(), simulated.level().dimension().identifier().toString(), simulated.captureRollbackMotion()));
                    helper.assertTrue(simulated.getSteeringAngleRadians() > Math.toRadians(15),
                        "Custom digital steering must reach full lock without rack shaping during live or replay simulation");
                    simulated.replayRollbackFrame(physicsFrame(simulated, 2, 0, 0));
                    helper.assertTrue(simulated.getSteeringAngleRadians() == 0,
                        "Custom digital steering must immediately center on release");
                }
            } finally {
                ghost.discard();
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to prepare controller admission test", exception);
        } finally {
            driver.close(helper);
            car.discard();
            try {
                Files.deleteIfExists(path);
            } catch (IOException exception) {
                throw new IllegalStateException("Unable to remove controller admission fixture", exception);
            }
        }
    }

    private static void test(GameTestHelper helper) {
        var level = helper.getLevel();
        Vec3 origin = helper.absoluteVec(new Vec3(8, 3, 8));
        for (int cx = ((int) origin.x - 40) >> 4; cx <= ((int) origin.x + 40) >> 4; cx++)
            for (int cz = ((int) origin.z - 8) >> 4; cz <= ((int) origin.z + 50) >> 4; cz++)
                level.setChunkForced(cx, cz, true);
        for (int x = -36; x <= 36; x++) for (int z = -5; z <= 45; z++) {
            level.setBlock(BlockPos.containing(origin.add(x, -1, z)), Blocks.STONE.defaultBlockState(), 3);
            for (int y = 0; y < 4; y++) level.removeBlock(BlockPos.containing(origin.add(x, y, z)), false);
        }
        validateCustomControllerAdmission(helper, origin);
        validateDelayedDrivingEchoes(helper, origin);
        validateTerrainAndClientEnergy(helper, origin);
        validateForwardClutchRecovery(helper, origin.add(-20, 0, 14));
        validateEraBurnout(helper, origin.add(12, 0, 14));
        Driver mismatch = new Driver(helper, "technical-mismatch");
        TechnicalRulesNetwork.begin(mismatch.player);
        TechnicalRulesNetwork.answer(mismatch.player, new TechnicalRulesNetwork.Answer(mismatch.challenge.nonce(),
            "modified", PerformanceRules.probe(mismatch.challenge.preset())));
        helper.assertTrue(mismatch.rejected && !TechnicalRulesNetwork.verified(mismatch.player.getUUID()),
            "Modified performance definitions must be rejected");
        mismatch.close(helper);

        Driver driver = new Driver(helper, "accepted-motion");
        TechnicalRulesNetwork.begin(driver.player);
        UUID staleNonce = driver.challenge.nonce();
        TechnicalRulesNetwork.begin(driver.player);
        TechnicalRulesNetwork.answer(driver.player, new TechnicalRulesNetwork.Answer(staleNonce,
            PerformanceRules.fingerprint(), PerformanceRules.probe(driver.challenge.preset())));
        helper.assertTrue(!TechnicalRulesNetwork.verified(driver.player.getUUID()), "Old login proof must not authorize a new challenge");
        var admissionCar = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        helper.assertTrue(!driver.player.startRiding(admissionCar, false, false), "Pending technical check must block mounting");
        admissionCar.discard();
        driver.verify();
        helper.assertTrue(TechnicalRulesNetwork.verified(driver.player.getUUID()), "Matching performance must pass");

        AtomicLong nanos = new AtomicLong();
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level, nanos::get);
        var reporter = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        car.setPos(location(origin, 0)); car.setYRot(-90); car.setOnGround(true);
        driver.player.startRiding(car, true, false);
        var controls = OWRRaceControlState.get(level);
        controls.setMinimumValidLapTicks(1);
        if (controls.isOffTrackCheckEnabled()) controls.toggleOffTrackCheck();
        if (!controls.isCheckpointCheckEnabled()) controls.toggleCheckpointCheck();
        String dimension = level.dimension().identifier().toString();
        var track = TrackDefinition.empty(UUID.randomUUID(), "Client authority", dimension)
            .withStartFinish(new TrackDefinition.StartFinishLine(point(origin, 0, -5), point(origin, 0, 5), 0))
            .withStewardLines(List.of(
                new TrackDefinition.StewardLine(TrackDefinition.StewardLineType.CHECKPOINT, 1, "CP1", point(origin, 18, -5), point(origin, 18, 5), 0, 18),
                new TrackDefinition.StewardLine(TrackDefinition.StewardLineType.CHECKPOINT, 2, "CP2", point(origin, 19, -5), point(origin, 19, 5), 0, 19)));
        TrackDefinitionsData.get(level).upsert(track);
        TrackDefinitionsData.get(level).setActiveTrack(track.trackId(), dimension);
        List<VehicleRollbackNetwork.Frame> delayed = new ArrayList<>();
        final VehicleRollbackNetwork.Frame[] last = {null};
        helper.onEachTick(() -> {
            int step = (int) helper.getTick();
            if (step < 1 || step > 161) return;
            nanos.set(step * AcceptedMotionClock.STEP_NANOS);
            if (step <= 160) {
                Vec3 before = location(origin, step - 1), position = location(origin, step);
                Vec3 delta = position.subtract(before);
                reporter.setPos(position); reporter.setDeltaMovement(delta); reporter.setOnGround(true);
                reporter.setYRot((float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90));
                var reportedMotion = reporter.captureRollbackMotion();
                reportedMotion.state()[55] = step * 10.0;
                var frame = new VehicleRollbackNetwork.Frame(car.getId(), car.getRollbackEpoch(), step, step,
                    position, reporter.getYRot(), 0, 0, 0, false, false, 0, true, 0,
                    car.getUUID(), dimension, reportedMotion);
                delayed.add(frame); last[0] = frame;
                // Finish and both checkpoints arrive in one burst.
                boolean stall = step >= 4 && step <= 11 || step >= 44 && step <= 51;
                if (!stall) {
                    for (var queued : delayed) car.acceptClientMotionFrame(queued);
                    delayed.clear();
                }
                car.tick();
                if (!stall) {
                    helper.assertTrue(car.position().distanceToSqr(position) < 1e-8,
                        "Server must accept client pose without an extra physics step");
                    helper.assertTrue(Math.abs(car.getSpeedKmh() - delta.horizontalDistance() * 72) < .001,
                        "Accepted speed telemetry must track client velocity");
                    helper.assertTrue(car.getDebugFlLatForce() == step * 10.0,
                        "Force telemetry must come from the accepted frame");
                }
            } else {
                var rows = OWRLapRecords.get(level).getRecentLaps(0, Integer.MAX_VALUE).stream()
                    .filter(row -> row.driverId().equals(driver.player.getUUID()) && !row.invalidated()).toList();
                helper.assertTrue(rows.size() == 3, "Accepted client laps must record once, including burst crossings: " + rows.size());
                for (var row : rows) helper.assertTrue(row.lapMillis() == 2000,
                    "Arrival bursts must not shorten or lengthen a 40-frame lap: " + row.lapMillis());
                long count = OWRLapRecords.get(level).getLapCount();
                Vec3 pose = car.position();
                car.acceptClientMotionFrame(last[0]); car.tick();
                helper.assertTrue(car.position().equals(pose) && OWRLapRecords.get(level).getLapCount() == count,
                    "Duplicate motion must not advance car or duplicate timing");
                reporter.setPos(pose.add(100, 0, 0));
                var impossible = new VehicleRollbackNetwork.Frame(car.getId(), car.getRollbackEpoch(), 161, 161,
                    reporter.position(), reporter.getYRot(), 0, 0, 0, false, false, 0, true, 0,
                    car.getUUID(), dimension, reporter.captureRollbackMotion());
                nanos.addAndGet(AcceptedMotionClock.STEP_NANOS);
                car.acceptClientMotionFrame(impossible); car.tick();
                helper.assertTrue(car.position().equals(pose) && OWRLapRecords.get(level).getLapCount() == count,
                    "Rejected teleport must not move car or create a lap");
                helper.assertTrue(!driver.rejected, "Motion disagreement alone must not accuse technical cheating");
                helper.assertTrue(car.getDeltaMovement().equals(Vec3.ZERO),
                    "A rejection must not restore momentum into the same failed path");
                int corrections = driver.corrections.size();
                for (int i = 0; i < 100; i++) car.acceptClientMotionFrame(impossible);
                helper.assertTrue(driver.corrections.size() == corrections,
                    "Old-epoch traffic must not create a correction storm");
                car.acceptClientMotionFrame(new VehicleRollbackNetwork.Frame(car.getId(), car.getRollbackEpoch(), 161, 161,
                    impossible.position(), impossible.yaw(), 1, 0, 0, false, false, 0, true, 0,
                    car.getUUID(), dimension, impossible.motion()));
                car.tick();
                helper.assertTrue(driver.corrections.getLast().status() == VehicleRollbackNetwork.BLOCKED,
                    "Repeated rejection at the same spot must require a fresh pedal action");
                reporter.setPos(pose);
                var tampered = reporter.captureRollbackMotion();
                tampered.state()[8] = 2.0;
                car.acceptClientMotionFrame(new VehicleRollbackNetwork.Frame(car.getId(), car.getRollbackEpoch(), 161, 161,
                    pose, reporter.getYRot(), 0, 0, 0, false, false, 0, true, 0, car.getUUID(), dimension, tampered));
                helper.assertTrue(driver.rejected, "Modified grip envelope must be rejected as a technical violation");
                driver.close(helper); car.discard(); reporter.discard();
                TrackDefinitionsData.get(level).remove(track.trackId(), dimension);
                for (int cx = ((int) origin.x - 40) >> 4; cx <= ((int) origin.x + 40) >> 4; cx++)
                    for (int cz = ((int) origin.z - 8) >> 4; cz <= ((int) origin.z + 50) >> 4; cz++)
                        level.setChunkForced(cx, cz, false);
                helper.succeed();
            }
        });
    }

    private static void validateDelayedDrivingEchoes(GameTestHelper helper, Vec3 origin) {
        var seed = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), helper.getLevel());
        seed.setPos(origin.add(0, 0, 20)); seed.setYRot(-90); seed.setOnGround(true); seed.shiftLocal(1);
        var oracle = seed.replayVehicle(seed.captureRollbackCheckpoint());
        var local = seed.replayVehicle(seed.captureRollbackCheckpoint());
        var oldBehavior = seed.replayVehicle(seed.captureRollbackCheckpoint());
        var history = new ArrayList<OpenwheelCarEntity.RollbackCheckpoint>();
        history.add(oracle.captureRollbackCheckpoint());
        double oldVelocityError = 0;
        for (int tick = 1; tick <= 80; tick++) {
            for (var car : List.of(oracle, local, oldBehavior)) {
                car.setPos(origin.add(0, 0, 20)); car.setOnGround(true);
                if (tick == 30 || tick == 55) car.shiftLocal(1);
            }
            if (tick > 8) {
                var echo = history.get(tick - 9).data();
                local.applyLocalDrivingMetadata(echo);
                oldBehavior.getEntityData().assignValues(echo);
            }
            for (var car : List.of(oracle, local, oldBehavior)) {
                float steering = tick > 40 ? 0.2f : 0;
                boolean clear = car.replayRollbackFrame(new VehicleRollbackNetwork.Frame(car.getId(), 0, tick, tick,
                    car.position(), car.getYRot(), 1, 0, steering, true, false, car.getGear(), true, 0,
                    car.getUUID(), car.level().dimension().identifier().toString(), car.captureRollbackMotion()));
                helper.assertTrue(clear, "Echo fixture must remain clear of walls");
            }
            history.add(oracle.captureRollbackCheckpoint());
            helper.assertTrue(local.getDeltaMovement().distanceToSqr(oracle.getDeltaMovement()) < 1e-16
                    && Math.abs(local.getYRot() - oracle.getYRot()) < 1e-6
                    && local.getRpm() == oracle.getRpm() && local.getGear() == oracle.getGear(),
                "Delayed observer metadata must not change acceleration, steering, RPM or local shifts at frame " + tick);
            oldVelocityError = Math.max(oldVelocityError,
                oldBehavior.getDeltaMovement().distanceTo(oracle.getDeltaMovement()));
        }
        helper.assertTrue(oldVelocityError > 1e-4,
            "Control fixture must reproduce handling interference from unfiltered delayed metadata");
        oracle.setDamagePercent(20);
        local.applyLocalDrivingMetadata(oracle.captureRollbackCheckpoint().data());
        helper.assertTrue(local.getDamagePercent() == oracle.getDamagePercent(),
            "Protecting local driving state must still accept server damage");
        var blistered = local.captureRollbackMotion();
        blistered.state()[85] = 0.5; // Front right blistering in rollback wheel order.
        local.restoreRollbackMotion(blistered);
        local.applyLocalDrivingMetadata(oracle.captureRollbackCheckpoint().data());
        helper.assertTrue(local.getTyreBlistering(1) == 0.5f && local.getTyreBlistering(0) == 0.0f
                && local.getDisplayedTyreWearPercent(1) > local.getTyreWearFrPercent(),
            "The HUD must keep newer local blistering on the affected tyre despite a delayed echo");
        // An explicit service transition is permitted to replace local solver state.
        try {
            var field = OpenwheelCarEntity.class.getDeclaredField("PIT_STOP_TICKS");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            var serviceTicks = (net.minecraft.network.syncher.EntityDataAccessor<Integer>) field.get(null);
            var service = new ArrayList<net.minecraft.network.syncher.SynchedEntityData.DataValue<?>>(
                seed.captureRollbackCheckpoint().data());
            service.add(net.minecraft.network.syncher.SynchedEntityData.DataValue.create(serviceTicks, 3));
            local.applyLocalDrivingMetadata(service);
            helper.assertTrue(local.getPitStopTicks() == 3 && local.getGear() == seed.getGear()
                    && local.getRpm() == seed.getRpm(),
                "Explicit service updates must bypass observer-echo protection");
            helper.assertTrue(local.getTyreBlistering(1) == 0.0f && local.captureRollbackMotion().state()[85] == 0.0,
                "Tyre service must clear blistering in the HUD and the local solver");
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Missing service metadata", exception);
        }
        seed.discard(); oracle.discard(); local.discard(); oldBehavior.discard();
    }

    private static void barrierScraping(GameTestHelper helper) {
        var level = helper.getLevel();
        Vec3 origin = helper.absoluteVec(new Vec3(8.5, 3, 8.5));
        var chunks = new ArrayList<net.minecraft.world.level.ChunkPos>();
        for (int x = ((int) origin.x - 12) >> 4; x <= ((int) origin.x + 12) >> 4; x++)
            for (int z = ((int) origin.z - 75) >> 4; z <= ((int) origin.z + 75) >> 4; z++) {
                level.setChunkForced(x, z, true); chunks.add(new net.minecraft.world.level.ChunkPos(x, z));
            }
        for (int x = -9; x <= 9; x++) for (int z = -70; z <= 70; z++) {
            level.setBlock(BlockPos.containing(origin.add(x, -1, z)), Blocks.STONE.defaultBlockState(), 3);
            for (int y = 0; y < 4; y++) level.removeBlock(BlockPos.containing(origin.add(x, y, z)), false);
        }
        int wallX = BlockPos.containing(origin.add(3, 0, 0)).getX();
        for (int z = -68; z <= 68; z++) for (int y = 0; y < 3; y++)
            level.setBlock(new BlockPos(wallX, (int) origin.y + y, (int) origin.z + z),
                com.openwheelracing.registry.OWRBlocks.BARRIER.get().defaultBlockState(), 3);
        // Include kerbs beside both directions of the barrier, not just a perfectly flat scrape.
        for (int z : new int[] {-8, -7, -6, 5, 6, 7}) for (int x = -2; x <= 2; x++)
            level.setBlock(BlockPos.containing(origin.add(x, 0, z)), Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), 3);
        try {
            Driver embeddedDriver = new Driver(helper, "embedded-wall-retreat");
            TechnicalRulesNetwork.begin(embeddedDriver.player); embeddedDriver.verify();
            AtomicLong embeddedNanos = new AtomicLong();
            var embedded = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level, embeddedNanos::get);
            try {
                embedded.setPos(wallX + .1, origin.y, origin.z + 20);
                embeddedDriver.player.startRiding(embedded, true, false);
                int epoch = embedded.getRollbackEpoch();
                int corrections = embeddedDriver.corrections.size();
                // Include an idle embedded frame, then retreat without reporting contact.
                // Geometry disagreement must not require a collision flag to permit escape.
                for (int sequence = 1; sequence <= 20; sequence++) {
                    var previous = embedded.captureRollbackMotion();
                    Vec3 movement = new Vec3(sequence == 1 ? 0 : -.2, 0, 0);
                    embedded.setPos(previous.position().add(movement));
                    embedded.setDeltaMovement(movement);
                    var motion = embedded.captureRollbackMotion();
                    embedded.restoreRollbackMotion(previous);
                    embedded.acceptClientMotionFrame(new VehicleRollbackNetwork.Frame(embedded.getId(), epoch,
                        sequence, sequence, motion.position(), motion.yaw(), 0, 0, 0, true,
                        false, embedded.getGear(), true, 0, embedded.getUUID(),
                        level.dimension().identifier().toString(), motion));
                    embeddedNanos.addAndGet(AcceptedMotionClock.STEP_NANOS); embedded.tick();
                    helper.assertTrue(embedded.getRollbackEpoch() == epoch
                            && embedded.position().distanceToSqr(motion.position()) < 1e-8
                            && embeddedDriver.corrections.size() == corrections,
                        "Embedded idle/retreat must remain client-controlled without correction or pedal latch");
                }
                helper.assertTrue(embedded.getX() < wallX - 3, "Driver must retreat clear of the wall");
            } finally { embeddedDriver.close(helper); embedded.discard(); }
            int caseIndex = 0;
            for (double speed : new double[] {.1, 1, 5.5}) for (int direction : new int[] {-1, 1}) {
                Driver driver = new Driver(helper, "barrier-scrape-" + caseIndex++);
                TechnicalRulesNetwork.begin(driver.player); driver.verify();
                AtomicLong nanos = new AtomicLong();
                var server = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level, nanos::get);
                var client = new ClientPhysicsCar(level);
                float heading = direction == 1 ? 0 : 180;
                client.setYRot(heading); client.setPos(origin);
                double edge = OpenwheelCarEntity.componentBoundingBox(client).maxX - client.getX();
                Vec3 start = new Vec3(wallX - edge - .025, origin.y, origin.z);
                client.setPos(start); client.setOnGround(true); client.shiftLocal(1); client.shiftLocal(1); client.shiftLocal(1);
                server.setPos(start); server.setYRot(heading + 3); server.setOnGround(true);
                driver.player.startRiding(server, true, false);
                int epoch = server.getRollbackEpoch(), contacts = 0;
                java.lang.reflect.Field side = null;
                try {
                    side = net.minecraft.world.level.Level.class.getDeclaredField("isClientSide"); side.setAccessible(true);
                    int frames = speed > 5 ? 9 : 60;
                    for (int sequence = 1; sequence <= frames; sequence++) {
                        client.setYRot(heading); client.stopRejectedClientMotion();
                        client.setDeltaMovement(.12, 0, speed * direction);
                        side.setBoolean(level, true);
                        client.replayRollbackFrame(physicsFrame(client, sequence, 0, 0));
                        side.setBoolean(level, false);
                        var motion = client.captureRollbackMotion();
                        if (motion.counters()[17] == 1) contacts++;
                        server.acceptClientMotionFrame(new VehicleRollbackNetwork.Frame(server.getId(), server.getRollbackEpoch(),
                            sequence, sequence, motion.position(), motion.yaw(), 0, 0, 0, true,
                            client.horizontalCollision, server.getGear(), true, 0, server.getUUID(),
                            level.dimension().identifier().toString(), motion));
                        nanos.addAndGet(AcceptedMotionClock.STEP_NANOS); server.tick();
                        helper.assertTrue(client.getY() >= origin.y - .001, "Barrier scraping cannot sink through the road");
                        helper.assertTrue(server.getRollbackEpoch() == epoch && server.position().distanceToSqr(client.position()) < 1e-8,
                            "Legal barrier scrape must be accepted without resync/pedal latch: speed=" + speed
                                + ", direction=" + direction + ", frame=" + sequence + ", " + server.rollbackDiagnostics());
                        helper.assertTrue(Math.abs(server.getYawRateRadiansPerSecond() - client.getYawRateRadiansPerSecond()) < 1e-9,
                            "Server damage processing cannot apply the client's rebound torque twice");
                    }
                    double scrapeX = client.getX();
                    client.stopRejectedClientMotion();
                    int escapeFrames = speed > 5 ? 3 : 6;
                    for (int extra = 1; extra <= escapeFrames; extra++) {
                        int sequence = frames + extra;
                        client.setYRot(direction == 1 ? 30 : 150);
                        client.setDeltaMovement(-.4, 0, speed * direction);
                        side.setBoolean(level, true); client.replayRollbackFrame(physicsFrame(client, sequence, 0, 0));
                        side.setBoolean(level, false);
                        var motion = client.captureRollbackMotion();
                        server.acceptClientMotionFrame(new VehicleRollbackNetwork.Frame(server.getId(), server.getRollbackEpoch(),
                            sequence, sequence, motion.position(), motion.yaw(), 0, 0, 0, true,
                            client.horizontalCollision, server.getGear(), true, 0, server.getUUID(),
                            level.dimension().identifier().toString(), motion));
                        nanos.addAndGet(AcceptedMotionClock.STEP_NANOS); server.tick();
                        helper.assertTrue(server.getRollbackEpoch() == epoch && server.position().distanceToSqr(client.position()) < 1e-8,
                            "Steering away from a scrape must not repeat a movement resync");
                    }
                    helper.assertTrue(client.getX() < scrapeX - .3, "Driver must be able to escape the barrier: speed=" + speed + ", direction=" + direction
                            + ", beforeX=" + scrapeX + ", after=" + client.position());
                    helper.assertTrue(contacts > 0, "Scrape fixture must actually contact the barrier");
                    helper.assertTrue(Math.abs(client.getZ() - start.z) > speed * frames * .4,
                        "Scraping must retain useful tangential progress");
                    helper.assertTrue(server.getDamagePercent() < 5, "Gentle normal scrubbing must not damage a fast car severely");
                    helper.assertTrue(!driver.rejected, "A legal barrier scrape is not a technical violation");
                } catch (ReflectiveOperationException exception) { throw new IllegalStateException(exception); }
                finally {
                    if (side != null) try { side.setBoolean(level, false); }
                        catch (IllegalAccessException exception) { throw new IllegalStateException(exception); }
                    driver.close(helper); server.discard(); client.discard();
                }
            }
            // Hard head-on contact now produces its rebound locally, rather than awaiting server velocity.
            var client = new ClientPhysicsCar(level);
            client.setYRot(-90); client.setPos(origin);
            double edge = OpenwheelCarEntity.componentBoundingBox(client).maxX - client.getX();
            client.setPos(wallX - edge - .02, origin.y, origin.z); client.setOnGround(true);
            client.shiftLocal(1); client.shiftLocal(1); client.shiftLocal(1); client.setDeltaMovement(1.5, 0, 0);
            java.lang.reflect.Field side = null;
            try {
                side = net.minecraft.world.level.Level.class.getDeclaredField("isClientSide"); side.setAccessible(true);
                side.setBoolean(level, true); client.replayRollbackFrame(physicsFrame(client, 1, 0, 0));
                side.setBoolean(level, false);
                helper.assertTrue(client.captureRollbackMotion().counters()[17] == 1 && client.getDeltaMovement().x < -.11,
                    "Client head-on barrier rebound must exceed the previous .10 blocks/tick cap: " + client.getDeltaMovement());
                helper.assertTrue(client.getDeltaMovement().y <= 0, "Barrier rebound must not launch the car");
                var lever = OpenwheelCarEntity.class.getDeclaredField("preemptiveBarrierLever"); lever.setAccessible(true);
                lever.set(client, new Vec3(2, 0, 2));
                double yawBefore = client.getYawRateRadiansPerSecond();
                var bounce = OpenwheelCarEntity.class.getDeclaredMethod("bounceFromBarrier", Vec3.class, Vec3.class, double.class);
                bounce.setAccessible(true);
                Vec3 reflected = (Vec3) bounce.invoke(client, new Vec3(1.5, 0, 2), new Vec3(-1, 0, 0), 1.0);
                helper.assertTrue(client.getYawRateRadiansPerSecond() == yawBefore && reflected.x < 0 && reflected.z > 1.9,
                    "Offset barrier rebound must preserve steering yaw without impact torque");
                var validator = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
                validator.setPos(wallX - edge - .02, origin.y, origin.z); validator.setYRot(-90); validator.setOnGround(true);
                helper.assertTrue(!validator.clientMotionPathClear(validator.position(), new Vec3(6, 0, 0), -90,
                    client.captureRollbackMotion()), "A claimed scrape cannot authorize driving through the barrier");
                validator.discard();
            } catch (ReflectiveOperationException exception) { throw new IllegalStateException(exception); }
            finally {
                if (side != null) try { side.setBoolean(level, false); }
                    catch (IllegalAccessException exception) { throw new IllegalStateException(exception); }
                client.discard();
            }
            helper.succeed();
        } finally { for (var chunk : chunks) level.setChunkForced(chunk.x, chunk.z, false); }
    }

    private static void carContacts(GameTestHelper helper) {
        var level = helper.getLevel();
        Vec3 origin = helper.absoluteVec(new Vec3(8.5, 3, 8.5));
        var chunks = new ArrayList<net.minecraft.world.level.ChunkPos>();
        for (int x = ((int) origin.x - 15) >> 4; x <= ((int) origin.x + 25) >> 4; x++)
            for (int z = ((int) origin.z - 15) >> 4; z <= ((int) origin.z + 15) >> 4; z++) {
                level.setChunkForced(x, z, true); chunks.add(new net.minecraft.world.level.ChunkPos(x, z));
            }
        for (int x = -12; x <= 22; x++) for (int z = -12; z <= 12; z++) {
            level.setBlock(BlockPos.containing(origin.add(x, -1, z)), Blocks.STONE.defaultBlockState(), 3);
            for (int y = 0; y < 6; y++) level.removeBlock(BlockPos.containing(origin.add(x, y, z)), false);
        }
        validateRemoteContactPresentation(helper, origin);
        Driver a = new Driver(helper, "contact-driver-a"), b = new Driver(helper, "contact-driver-b");
        for (var driver : List.of(a, b)) { TechnicalRulesNetwork.begin(driver.player); driver.verify(); }
        AtomicLong nanos = new AtomicLong();
        var first = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level, nanos::get);
        var second = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level, nanos::get);
        level.addFreshEntity(first); level.addFreshEntity(second);
        try {
            // Skewed observations can report a crossing while both owners keep driving.
            first.setPos(origin); second.setPos(origin.add(3.5, 0, 0));
            first.setYRot(0); second.setYRot(0); first.setOnGround(true); second.setOnGround(true);
            a.player.startRiding(first, true, false); b.player.startRiding(second, true, false);
            int firstEpoch = first.getRollbackEpoch(), secondEpoch = second.getRollbackEpoch();
            int aUpdates = a.corrections.size(), bUpdates = b.corrections.size();
            second.acceptClientMotionFrame(contactFrame(second, 1, origin.add(1.5, 0, 0), new Vec3(-2, 0, 0)));
            first.acceptClientMotionFrame(contactFrame(first, 1, origin.add(6.2, 0, 0), new Vec3(6.2, 0, 0)));
            first.tick(); second.tick();
            first.acceptClientMotionFrame(contactFrame(first, 2, origin.add(12.4, 0, 0), new Vec3(6.2, 0, 0)));
            second.acceptClientMotionFrame(contactFrame(second, 2, origin.add(-.5, 0, 0), new Vec3(-2, 0, 0)));
            nanos.addAndGet(AcceptedMotionClock.STEP_NANOS); first.tick(); second.tick();
            helper.assertTrue(first.position().equals(origin.add(12.4, 0, 0))
                    && second.position().equals(origin.add(-.5, 0, 0))
                    && first.getDeltaMovement().x == 6.2 && second.getDeltaMovement().x == -2
                    && first.getRollbackEpoch() == firstEpoch && second.getRollbackEpoch() == secondEpoch
                    && a.corrections.size() == aUpdates && b.corrections.size() == bUpdates,
                "An uncertain crossing must preserve both queues and accept subsequent motion without a sync");

            // Same-speed convoy motion must not be treated as a crash into a stationary packet pose.
            first.setPos(origin); second.setPos(origin.add(7, 0, 0));
            first.setYRot(-90); second.setYRot(-90); first.stopRejectedClientMotion(); second.stopRejectedClientMotion();
            first.setDeltaMovement(4, 0, 0); second.setDeltaMovement(4, 0, 0);
            firstEpoch = first.getRollbackEpoch(); secondEpoch = second.getRollbackEpoch();
            int sequence = 3;
            first.acceptClientMotionFrame(contactFrame(first, sequence, origin.add(4, 0, 0), new Vec3(4, 0, 0)));
            int targetSequence = 3;
            second.acceptClientMotionFrame(contactFrame(second, targetSequence, origin.add(11, 0, 0), new Vec3(4, 0, 0)));
            nanos.addAndGet(AcceptedMotionClock.STEP_NANOS); first.tick(); second.tick();
            helper.assertTrue(first.getRollbackEpoch() == firstEpoch && second.getRollbackEpoch() == secondEpoch
                    && first.getDeltaMovement().x == 4 && second.getDeltaMovement().x == 4,
                "Matched-speed convoy must keep driving without phantom impulses");

            // Vertically separated cars (bridges) are not contacts.
            first.setPos(origin); second.setPos(origin.add(3.5, 3, 0));
            first.setYRot(0); second.setYRot(0); second.setDeltaMovement(Vec3.ZERO);
            firstEpoch = first.getRollbackEpoch(); sequence++;
            first.acceptClientMotionFrame(contactFrame(first, sequence, origin.add(6.2, 0, 0), new Vec3(6.2, 0, 0)));
            nanos.addAndGet(AcceptedMotionClock.STEP_NANOS); first.tick();
            helper.assertTrue(first.getRollbackEpoch() == firstEpoch && first.position().equals(origin.add(6.2, 0, 0)),
                "An overpass must not create an air-wall car contact");
            // Client prediction stops at contact and cannot directly push or steer the remote entity.
            first.setPos(origin); first.setYRot(0); first.stopRejectedClientMotion(); first.setDeltaMovement(6, 0, 0);
            second.setPos(origin.add(3.5, 0, 0)); second.setYRot(0); second.stopRejectedClientMotion();
            var local = new ClientPhysicsCar(level);
            local.setUUID(first.getUUID()); local.setPos(origin); local.setYRot(0); local.setOnGround(true);
            local.setDeltaMovement(6, 0, 0); local.shiftLocal(1); local.shiftLocal(1); local.shiftLocal(1);
            int oldOtherEpoch = second.getRollbackEpoch();
            java.lang.reflect.Field side = null;
            try {
                side = net.minecraft.world.level.Level.class.getDeclaredField("isClientSide");
                side.setAccessible(true); side.setBoolean(level, true);
                local.replayRollbackFrame(physicsFrame(local, 1, 0, 0));
                side.setBoolean(level, false);
                var predicted = local.captureRollbackMotion();
                helper.assertTrue(predicted.counters()[16] == 1
                        && OpenwheelCarEntity.componentBoundingBox(local).maxX <= OpenwheelCarEntity.componentBoundingBox(second).minX + .05,
                    "Client physics must clip the contact immediately without waiting for a response");
                helper.assertTrue(second.getDeltaMovement().equals(Vec3.ZERO) && second.getRollbackEpoch() == oldOtherEpoch,
                    "Local prediction must never mutate the remote car");
                first.acceptClientMotionFrame(new VehicleRollbackNetwork.Frame(first.getId(), first.getRollbackEpoch(),
                    ++sequence, sequence, predicted.position(), predicted.yaw(), 0, 0, 0, true, false,
                    first.getGear(), true, 0, first.getUUID(), level.dimension().identifier().toString(), predicted));
                nanos.addAndGet(AcceptedMotionClock.STEP_NANOS); first.tick();
                helper.assertTrue(second.getDeltaMovement().equals(Vec3.ZERO)
                        && second.getRollbackEpoch() == oldOtherEpoch && a.corrections.size() == aUpdates
                        && first.position().equals(predicted.position()),
                    "A predicted contact must retain the accepted client pose and avoid resetting either stream");
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Unable to exercise client car contacts", exception);
            } finally {
                if (side != null) try { side.setBoolean(level, false); }
                    catch (IllegalAccessException exception) { throw new IllegalStateException(exception); }
                local.discard();
            }

            // A tyreless/serviced target remains fixed and retains its server-owned hold.
            first.setPos(origin); first.setYRot(0); first.stopRejectedClientMotion();
            second.setPos(origin.add(3.5, 0, 0)); second.stopRejectedClientMotion(); second.setTyresFitted(false);
            first.acceptClientMotionFrame(contactFrame(first, ++sequence, origin.add(6.2, 0, 0), new Vec3(6.2, 0, 0)));
            nanos.addAndGet(AcceptedMotionClock.STEP_NANOS); first.tick();
            helper.assertTrue(second.position().equals(origin.add(3.5, 0, 0)) && second.getDeltaMovement().equals(Vec3.ZERO)
                    && b.corrections.getLast().status() == VehicleRollbackNetwork.SERVER_CONTROL,
                "Contact cannot move a suspended car or accidentally return its driver authority");
            helper.assertTrue(!a.rejected && !b.rejected, "Ordinary contacts are not technical-rule violations");
            helper.succeed();
        } finally {
            a.close(helper); b.close(helper); first.discard(); second.discard();
            for (var chunk : chunks) level.setChunkForced(chunk.x, chunk.z, false);
        }
    }

    private static void validateRemoteContactPresentation(GameTestHelper helper, Vec3 origin) {
        var level = helper.getLevel();
        AtomicLong now = new AtomicLong();
        var own = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level, now::get);
        var remote = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level, now::get);
        level.addFreshEntity(own); level.addFreshEntity(remote);
        java.lang.reflect.Field side = null;
        try {
            var query = OpenwheelCarEntity.class.getDeclaredMethod("firstCarContact",
                Vec3.class, Vec3.class, Vec3.class, double.class);
            query.setAccessible(true);
            side = net.minecraft.world.level.Level.class.getDeclaredField("isClientSide"); side.setAccessible(true);
            own.setPos(origin); own.setYRot(0);
            remote.setPos(origin.add(3.5, 0, 0)); remote.setYRot(0);
            var visible = remote.remoteContactPose();
            remote.setPos(origin.add(15, 0, 0)); remote.setYRot(90);
            helper.assertTrue(remote.remoteContactPose().equals(visible), "Packet must preserve visible pose at retarget");
            Vec3 crossing = new Vec3(6, 0, 0);
            side.setBoolean(level, true);
            helper.assertTrue(query.invoke(own, origin, crossing, crossing, .015) != null,
                "Client must collide with visible car even when logical car lies outside ordinary broad phase");
            helper.assertTrue(remote.position().equals(origin.add(15, 0, 0)) && remote.getYRot() == 90,
                "Presentation queries must not mutate remote logical position or yaw");
            side.setBoolean(level, false);
            helper.assertTrue(query.invoke(own, origin, crossing, crossing, .015) == null,
                "Server collision must retain accepted logical poses");
            side.setBoolean(level, true);
            now.set(50_000_000);
            helper.assertTrue(query.invoke(own, origin, crossing, crossing, .015) == null,
                "Old visual collider must disappear when presentation reaches target");

            remote.clearRemoteContactPose(); remote.setPos(origin.add(3.5, 3, 0)); remote.remoteContactPose();
            remote.setPos(origin.add(3.5, 0, 0)); remote.remoteContactPose();
            helper.assertTrue(query.invoke(own, origin, crossing, crossing, .015) == null,
                "Visible overpass car must not collide with its newly received ground-level pose");
            now.addAndGet(50_000_000);
            helper.assertTrue(query.invoke(own, origin, crossing, crossing, .015) != null,
                "Ground-level presentation must become collidable after height transition");

            remote.clearRemoteContactPose(); remote.setPos(origin.add(3.5, 0, 0)); remote.setYRot(0);
            remote.remoteContactPose(); remote.setYRot(90); remote.remoteContactPose();
            Vec3 beside = origin.add(0, 0, 4);
            own.setPos(beside);
            helper.assertTrue(query.invoke(own, beside, crossing, crossing, .015) != null,
                "Contact geometry must use visible heading during a sharp network turn");
            now.addAndGet(50_000_000);
            helper.assertTrue(query.invoke(own, beside, crossing, crossing, .015) == null,
                "Contact geometry must follow the completed visible turn");
            own.setPos(origin);

            // Early contact must not discard the rest of the tick's tangential travel.
            remote.clearRemoteContactPose(); remote.setPos(origin.add(2.05, 0, 0)); remote.setYRot(0);
            own.setPos(origin); own.setYRot(0);
            var move = OpenwheelCarEntity.class.getDeclaredMethod("moveWithPreemptiveClimb", Vec3.class);
            move.setAccessible(true);
            Vec3 slid = (Vec3) move.invoke(own, new Vec3(.4, 0, 1));
            helper.assertTrue(slid.z > .95 && slid.x < .3,
                "Early car contact must preserve full tangential tick travel without penetrating the target");

            Vec3 currentPosition = own.position();
            own.setDeltaMovement(1, -.1, 2);
            float currentYaw = own.getYRot();
            var snapshot = own.captureRollbackMotion();
            var confirmed = new OpenwheelCarEntity.RollbackMotion(origin.add(-4, 0, 0), new Vec3(.5, 0, 2),
                90, true, snapshot.tick(), snapshot.state(), snapshot.counters());
            int epoch = own.getRollbackEpoch() + 1;
            var update = new VehicleRollbackNetwork.Update(own.getId(), epoch, epoch, 0,
                VehicleRollbackNetwork.CAR_CONTACT, 0, confirmed, own.getUUID(), level.dimension().identifier().toString());
            helper.assertTrue(own.applyRollbackUpdate(update) && own.position().equals(currentPosition)
                    && own.getYRot() == currentYaw && own.getDeltaMovement().equals(new Vec3(1, -.1, 2))
                    && !own.isDrivingSuspended(),
                "Unmatched contact confirmation must preserve current momentum, pose and driver control");
            helper.assertTrue(!own.applyRollbackUpdate(update), "Duplicate contact must not apply its impulse twice");

            // A matching predicted frame already includes the local impulse. Only its discrepancy is applied.
            var history = OpenwheelCarEntity.class.getDeclaredField("rollbackClientFrames"); history.setAccessible(true);
            var frameType = Class.forName(OpenwheelCarEntity.class.getName() + "$ClientRollbackFrame");
            var constructor = frameType.getDeclaredConstructors()[0]; constructor.setAccessible(true);
            var input = contactFrame(own, 1, own.position(), new Vec3(.5, 0, 2));
            @SuppressWarnings("unchecked")
            var frames = (java.util.Map<Integer, Object>) history.get(own);
            frames.put(1, constructor.newInstance(input, input.motion()));
            own.setDeltaMovement(.7, -.1, 2.2); // Driving since the historical frame.
            epoch++;
            var delayed = new VehicleRollbackNetwork.Update(own.getId(), epoch, epoch, 1,
                VehicleRollbackNetwork.CAR_CONTACT, 0, confirmed, own.getUUID(), level.dimension().identifier().toString());
            helper.assertTrue(own.applyRollbackUpdate(delayed)
                    && own.getDeltaMovement().distanceToSqr(new Vec3(.7, -.1, 2.2)) < 1e-12
                    && own.position().equals(currentPosition),
                "Matching predicted impulse must retain subsequent acceleration without pose rewind");

            remote.setPos(origin.add(100, 0, 0)); remote.remoteContactPose();
            helper.assertTrue(query.invoke(own, origin, crossing, crossing, .015) == null,
                "Teleport must not retain a collider at the previous visible position");
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to exercise shared render/contact poses", exception);
        } finally {
            if (side != null) try { side.setBoolean(level, false); }
                catch (IllegalAccessException exception) { throw new IllegalStateException(exception); }
            own.discard(); remote.discard();
        }
    }

    private static VehicleRollbackNetwork.Frame contactFrame(OpenwheelCarEntity car, int sequence, Vec3 position, Vec3 velocity) {
        var snapshot = car.captureRollbackMotion();
        double[] state = snapshot.state().clone(); int[] counters = snapshot.counters().clone();
        state[71] = state[72] = state[73] = 0; counters[16] = 0;
        var motion = new OpenwheelCarEntity.RollbackMotion(position, velocity, car.getYRot(), true,
            snapshot.tick(), state, counters);
        return new VehicleRollbackNetwork.Frame(car.getId(), car.getRollbackEpoch(), sequence, sequence,
            position, car.getYRot(), 0, 0, 0, false, false, car.getGear(), true, 0,
            car.getUUID(), car.level().dimension().identifier().toString(), motion);
    }

    private static void validateCarpetedPitExit(GameTestHelper helper, Vec3 floor) {
        var level = helper.getLevel();
        var pitLane = com.openwheelracing.registry.OWRBlocks.PIT_LANE.get().defaultBlockState();
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 13; z++) {
                level.setBlock(BlockPos.containing(floor.add(x, -1, z)), pitLane, 3);
            }
        }
        // Just one rear tyre starts over carpet, and that side steps down first.
        var carpetPos = BlockPos.containing(floor.add(1, 0, -2));
        level.setBlock(carpetPos, Blocks.RED_CARPET.defaultBlockState(), 3);
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        try {
            car.setPos(floor.add(0, 1.0 / 16.0, 0));
            car.setOnGround(true);
            car.shiftLocal(1);
            runEraThermalPhase(car, 1, 1, 0.8f, 0.0f, 0.0f);
            helper.assertTrue(Math.abs(car.getDebugRlLongForce() - car.getDebugRrLongForce()) < 20,
                "Carpet over one tyre must not split rear traction on the same pit surface");
            runEraThermalPhase(car, 2, 17, 0.8f, 0.0f, 0.0f);
            helper.assertTrue(car.getZ() > floor.z + 1.0 && Math.abs(car.getYRot()) < 2.0 && car.onGround(),
                "The car must drive straight off a one-sided carpet step");
            helper.assertTrue(level.getBlockState(carpetPos).is(Blocks.RED_CARPET),
                "Driving out of the bay must preserve the carpet");
        } finally {
            car.discard();
            for (int x = -3; x <= 3; x++) {
                for (int z = -3; z <= 13; z++) {
                    level.setBlock(BlockPos.containing(floor.add(x, -1, z)), Blocks.STONE.defaultBlockState(), 3);
                }
            }
            level.removeBlock(carpetPos, false);
        }
    }

    private static void sharedCar(GameTestHelper helper) {
        var level = helper.getLevel();
        Vec3 floor = helper.absoluteVec(new Vec3(8.5, 3, 8.5));
        var chunks = new ArrayList<net.minecraft.world.level.ChunkPos>();
        for (int cx = ((int) floor.x - 12) >> 4; cx <= ((int) floor.x + 12) >> 4; cx++)
            for (int cz = ((int) floor.z - 12) >> 4; cz <= ((int) floor.z + 12) >> 4; cz++) {
                level.setChunkForced(cx, cz, true); chunks.add(new net.minecraft.world.level.ChunkPos(cx, cz));
            }
        for (int x = -10; x <= 10; x++) for (int z = -10; z <= 10; z++) {
            level.setBlock(BlockPos.containing(floor.add(x, -1, z)), Blocks.STONE.defaultBlockState(), 3);
            for (int y = 0; y < 8; y++) level.removeBlock(BlockPos.containing(floor.add(x, y, z)), false);
        }
        validateCarpetedPitExit(helper, floor.add(0, 0, -6));
        level.setBlock(BlockPos.containing(floor.add(0, -1, 0)),
            com.openwheelracing.registry.OWRBlocks.PIT_STOP_MARK.get().defaultBlockState(), 3);
        // An adjacent carpet raises the body even though its centre is over the bare mark.
        level.setBlock(BlockPos.containing(floor.add(1, 0, 0)), Blocks.RED_CARPET.defaultBlockState(), 3);
        Vec3 origin = floor.add(0, 1.0 / 16.0, 0);
        Driver driver = new Driver(helper, "shared-driver"), replacement = new Driver(helper, "replacement-driver");
        Driver crew = new Driver(helper, "pit-crew"), colleague = new Driver(helper, "second-technician");
        for (var actor : List.of(driver, replacement, crew, colleague)) {
            TechnicalRulesNetwork.begin(actor.player); actor.verify();
            actor.player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            actor.player.setPos(origin.add(4, 0, 0));
        }
        AtomicLong nanos = new AtomicLong();
        var car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level, nanos::get);
        car.setPos(origin); car.setOnGround(true); level.addFreshEntity(car);
        try {
            helper.assertTrue(driver.player.startRiding(car, false, false), "Driver must mount");
            helper.assertTrue(!replacement.player.startRiding(car, false, false), "Another driver cannot take an occupied seat");
            int initialEpoch = car.getRollbackEpoch();
            var queued = stationaryFrame(car, 1, origin.add(.2, 0, 0));
            car.acceptClientMotionFrame(queued);
            car.setTyreWearPercent(25);
            crew.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.item.ItemStack(com.openwheelracing.registry.OWRItems.JACK.get()));
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            helper.assertTrue(car.isJacked() && car.isDrivingSuspended() && car.getRollbackEpoch() != initialEpoch,
                "Jack operation must take motion authority and invalidate queued input");
            var initialHold = driver.corrections.getLast();
            int phase = car.getTyreServicePhase();
            colleague.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            car.interact(colleague.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            helper.assertTrue(car.getTyreServicePhase() == phase, "Competing technician cannot mutate an active action");
            car.beginRecovery(colleague.player);
            helper.assertTrue(!car.isRecoveryActive(), "Grabber cannot interrupt jack/service");
            while (car.getPitStopTicks() > 0) {
                nanos.addAndGet(AcceptedMotionClock.STEP_NANOS); car.acceptClientMotionFrame(queued); car.tick();
                helper.assertTrue(car.position().equals(origin), "Late driver frames cannot move a jacked car");
            }
            // Jack up/down without touching tyres must preserve the set and its wear.
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            finishAction(car, nanos);
            helper.assertTrue(!car.isJacked() && car.hasTyres() && car.getTyreWearPercent() == 25,
                "Lowering directly must not require or replace tyres");
            helper.assertTrue(driver.corrections.getLast().status() == VehicleRollbackNetwork.DRIVER_CONTROL,
                "Finished service must explicitly return authority to the driver");
            car.acceptClientMotionFrame(queued); car.tick();
            helper.assertTrue(car.position().equals(origin), "Pre-service frames cannot undo the service handoff");

            // Different technicians can carry out independent idle actions.
            crew.player.getCooldowns().removeCooldown(net.minecraft.resources.Identifier.fromNamespaceAndPath("openwheelracing", "jack"));
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND); finishAction(car, nanos);
            int oldItems = colleague.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.TIRES.get());
            car.interact(colleague.player, net.minecraft.world.InteractionHand.MAIN_HAND); finishAction(car, nanos);
            helper.assertTrue(!car.hasTyres()
                    && colleague.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.TIRES.get()) == oldItems + 1,
                "Removing fitted tyres must return one set to the actual technician: phase=" + car.getTyreServicePhase()
                    + ", fitted=" + car.hasTyres() + ", count=" + colleague.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.TIRES.get()));
            var returned = colleague.player.getInventory().getItem(0);
            helper.assertTrue(com.openwheelracing.content.item.TyreItem.getRemainingPercent(returned) == 75,
                "Returned set must preserve remaining life");
            colleague.player.getInventory().setItem(1, returned.copy());
            colleague.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            car.interact(colleague.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            helper.assertTrue(!car.hasTyres() && car.getPitStopTicks() == 0,
                "Repeated empty-hand removal cannot duplicate tyres");
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND); finishAction(car, nanos);
            helper.assertTrue(!car.isJacked() && !car.hasTyres() && car.isDrivingSuspended(),
                "Tyreless cars may be lowered but must not drive");
            helper.assertTrue(!car.createPickupItem().getOrDefault(
                com.openwheelracing.registry.OWRDataComponents.TYRES_FITTED.get(), true),
                "Packaging a tyreless car must not mint fitted tyres");
            var saved = net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess());
            car.addAdditionalSaveData(saved);
            var reloaded = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
            reloaded.readAdditionalSaveData(net.minecraft.world.level.storage.TagValueInput.create(
                net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), saved.buildResult()));
            helper.assertTrue(!reloaded.hasTyres() && reloaded.isDrivingSuspended(),
                "Tyreless state must survive save/reload without allowing driving");
            reloaded.discard();
            var legacyTag = saved.buildResult().copy();
            legacyTag.remove("TyresFitted");
            legacyTag.putInt("TyreServicePhase", OpenwheelCarEntity.TYRE_PHASE_READY_INSTALL);
            legacyTag.putInt("RemovedTyreCompound", 1);
            legacyTag.putInt("RemovedTyreType", 0);
            legacyTag.putInt("RemovedTyreRemaining", 61);
            legacyTag.putString("PitCrewPlayer", colleague.player.getUUID().toString());
            var legacy = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
            legacy.readAdditionalSaveData(net.minecraft.world.level.storage.TagValueInput.create(
                net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), legacyTag));
            legacy.setPos(origin.add(1, 0, 0));
            int beforeMigration = colleague.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.TIRES.get());
            legacy.tick(); legacy.tick();
            helper.assertTrue(!legacy.hasTyres()
                    && colleague.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.TIRES.get()) == beforeMigration + 1,
                "Legacy procedural saves return the withheld old set once, without fitting free tyres");
            legacy.discard();
            crew.player.getCooldowns().removeCooldown(net.minecraft.resources.Identifier.fromNamespaceAndPath("openwheelracing", "jack"));
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND); finishAction(car, nanos);
            var fresh = com.openwheelracing.content.item.TyreItem.create(3, 1, 92);
            crew.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, fresh);
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            helper.assertTrue(fresh.isEmpty(), "Installing reserves exactly one real set");
            finishAction(car, nanos);
            helper.assertTrue(car.hasTyres() && car.getTyreCompound() == 3 && Math.abs(car.getTyreWearPercent() - 8) < .01,
                "Installation must apply the supplied compound and remaining life");
            crew.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.item.ItemStack(com.openwheelracing.registry.OWRItems.JACK.get()));
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND); finishAction(car, nanos);
            var handoff = driver.corrections.getLast();
            helper.assertTrue(handoff.status() == VehicleRollbackNetwork.DRIVER_CONTROL
                    && handoff.motion().counters()[13] == 3 && handoff.motion().counters()[15] == 1
                    && Math.abs(handoff.motion().state()[66] - 8) < .01,
                "Driver handoff must carry fresh tyre configuration and wear atomically");
            validateClientHandoff(helper, initialHold, handoff);

            // Interrupting installation refunds one reservation; reversing the jack cannot refund twice.
            crew.player.getCooldowns().removeCooldown(net.minecraft.resources.Identifier.fromNamespaceAndPath("openwheelracing", "jack"));
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND); finishAction(car, nanos);
            colleague.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            car.interact(colleague.player, net.minecraft.world.InteractionHand.MAIN_HAND); finishAction(car, nanos);
            var reserved = com.openwheelracing.content.item.TyreItem.create(2, 1, 84);
            crew.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, reserved);
            int inventoryBefore = crew.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.TIRES.get());
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            crew.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.item.ItemStack(com.openwheelracing.registry.OWRItems.JACK.get()));
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            int refunded = crew.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.TIRES.get());
            helper.assertTrue(refunded == inventoryBefore && !car.hasTyres(),
                "Lowering during installation must refund exactly the reserved set without fitting it");
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND); finishAction(car, nanos);
            helper.assertTrue(car.isJacked() && !car.hasTyres()
                    && crew.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.TIRES.get()) == refunded,
                "Jack reversal changes height only and cannot repeat a tyre refund");
            crew.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                com.openwheelracing.content.item.TyreItem.create(3, 1, 92));
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND); finishAction(car, nanos);
            crew.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.item.ItemStack(com.openwheelracing.registry.OWRItems.JACK.get()));
            car.interact(crew.player, net.minecraft.world.InteractionHand.MAIN_HAND); finishAction(car, nanos);

            // Driver switch before the next tick cannot inherit queued old-driver movement.
            var staleDriver = stationaryFrame(car, 1, origin.add(.25, 0, 0)); car.acceptClientMotionFrame(staleDriver);
            driver.player.stopRiding();
            helper.assertTrue(replacement.player.startRiding(car, false, false), "Replacement driver can take the freed seat");
            car.acceptClientMotionFrame(staleDriver); car.tick();
            helper.assertTrue(car.position().equals(origin), "Driver switch must invalidate old motion synchronously");
            var freshDriver = stationaryFrame(car, 1, origin); car.acceptClientMotionFrame(freshDriver); car.tick();
            helper.assertTrue(!replacement.rejected, "Fresh driver must inherit serviced tyres without a false violation");

            // Occupied recovery is server-owned and releases at the final carried pose.
            driver.player.setPos(origin.add(20, 0, 0)); colleague.player.setPos(origin.add(20, 0, 4));
            crew.player.setPos(origin.add(4, 0, 0)); crew.player.setYRot(90); crew.player.setXRot(-90);
            crew.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.item.ItemStack(com.openwheelracing.registry.OWRItems.CAR_DRAGGER.get()));
            car.beginRecovery(crew.player);
            helper.assertTrue(car.isRecoveryActive() && car.isRecoveryOwner(crew.player), "Marshal must acquire occupied recovery");
            var beforeRecovery = freshDriver;
            car.beginRecovery(colleague.player);
            helper.assertTrue(car.isRecoveryOwner(crew.player), "Second marshal cannot steal recovery ownership");
            for (int i = 0; i < 5; i++) { car.acceptClientMotionFrame(beforeRecovery); car.tick(); }
            helper.assertTrue(car.getY() > origin.y, "Marshal must lift car despite delayed driver frames");
            var anotherCar = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
            anotherCar.setPos(origin.add(0, 0, 3));
            anotherCar.beginRecovery(crew.player);
            helper.assertTrue(!anotherCar.isRecoveryActive(), "One marshal cannot acquire a second car");
            anotherCar.discard();
            var carried = replacement.corrections.getLast();
            helper.assertTrue(carried.status() == VehicleRollbackNetwork.SERVER_CONTROL
                    && carried.motion().position().equals(car.position()), "Seated driver must receive current carried pose");
            car.controlRecovery(colleague.player);
            helper.assertTrue(car.isRecoveryOwner(crew.player), "Non-owner controls cannot release the carried car");
            car.controlRecovery(crew.player);
            for (int i = 0; i < 100 && car.isRecoveryActive(); i++) car.tick();
            helper.assertTrue(!car.isRecoveryActive() && car.getDeltaMovement().equals(Vec3.ZERO),
                "Recovery must land with no throwing impulse");
            var released = replacement.corrections.getLast();
            helper.assertTrue(released.status() == VehicleRollbackNetwork.DRIVER_CONTROL
                    && released.motion().position().equals(car.position()), "Release must send final pose in a fresh driver epoch");
            Vec3 landing = car.position(); car.acceptClientMotionFrame(beforeRecovery); car.tick();
            helper.assertTrue(car.position().equals(landing), "Pre-grab frames cannot pull the released car back");
            // General repairs also survive the driver's departure and exclude grabbing/boarding.
            car.setPos(origin); car.setDamagePercent(20); car.setTyreWearPercent(12);
            replacement.player.addItem(new net.minecraft.world.item.ItemStack(com.openwheelracing.registry.OWRItems.RUBBER.get(), 2));
            var preRepair = stationaryFrame(car, 2, origin.add(.2, 0, 0)); car.acceptClientMotionFrame(preRepair);
            helper.assertTrue(car.tryStartPitStop(replacement.player), "Seated driver must start general repairs");
            car.beginRecovery(crew.player);
            helper.assertTrue(!car.isRecoveryActive(), "General repair excludes grabbing");
            replacement.player.stopRiding();
            helper.assertTrue(!crew.player.startRiding(car, false, false), "Boarding while repairs own the car is rejected");
            finishAction(car, nanos);
            helper.assertTrue(car.getDamagePercent() == 0 && car.getTyreWearPercent() == 0,
                "Repairs complete without the original driver");
            helper.assertTrue(crew.player.startRiding(car, false, false), "A new driver can board after repairs");
            car.acceptClientMotionFrame(preRepair); car.tick();
            helper.assertTrue(car.position().equals(origin), "Departed driver's queued repair-era motion stays invalid");
            helper.assertTrue(crew.corrections.getLast().status() == VehicleRollbackNetwork.DRIVER_CONTROL,
                "Replacement driver receives a fresh post-repair handoff");
            var pickup = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
            UUID registryId = UUID.randomUUID();
            pickup.setCarRegistryId(registryId);
            pickup.setPos(origin.add(6, 0, 0)); level.addFreshEntity(pickup);
            int beforePickup = driver.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.PROTOTYPE_CAR_SPAWN.get())
                + colleague.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.PROTOTYPE_CAR_SPAWN.get());
            for (var actor : List.of(driver, colleague)) {
                actor.player.setPos(origin.add(7, 0, 0));
                actor.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                actor.player.setShiftKeyDown(true);
                pickup.interact(actor.player, net.minecraft.world.InteractionHand.MAIN_HAND);
            }
            helper.assertTrue(pickup.isRemoved()
                    && driver.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.PROTOTYPE_CAR_SPAWN.get())
                    + colleague.player.getInventory().countItem(com.openwheelracing.registry.OWRItems.PROTOTYPE_CAR_SPAWN.get()) == beforePickup + 1,
                "Competing pickup interactions must package an empty car only once");
            var inventory = driver.player.getInventory();
            boolean foundSerializedCar = false;
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                var stack = inventory.getItem(slot);
                if (registryId.equals(stack.get(com.openwheelracing.registry.OWRDataComponents.CAR_REGISTRY_ID.get()))) {
                    foundSerializedCar = stack.getCount() == 1 && stack.getMaxStackSize() == 1;
                    break;
                }
            }
            helper.assertTrue(foundSerializedCar, "Packing must preserve the registered Car ID on a non-stackable item");
            for (var actor : List.of(driver, replacement, crew, colleague))
                helper.assertTrue(!actor.rejected, "Cooperative operations must not falsely accuse technical violations");
            helper.succeed();
        } finally {
            for (var actor : List.of(driver, replacement, crew, colleague)) actor.close(helper);
            car.discard();
            for (var chunk : chunks) level.setChunkForced(chunk.x, chunk.z, false);
        }
    }

    private static void validateClientHandoff(GameTestHelper helper, VehicleRollbackNetwork.Update hold,
            VehicleRollbackNetwork.Update release) {
        var client = new ClientPhysicsCar(helper.getLevel());
        java.lang.reflect.Field side = null;
        try {
            side = net.minecraft.world.level.Level.class.getDeclaredField("isClientSide");
            side.setAccessible(true); side.setBoolean(helper.getLevel(), true);
            helper.assertTrue(client.applyRollbackUpdate(hold) && client.isDrivingSuspended(),
                "Client must yield to the server operation before simulating more driver frames");
            helper.assertTrue(client.applyRollbackUpdate(release) && !client.isDrivingSuspended()
                    && client.hasTyres() && client.getTyreCompound() == 3 && Math.abs(client.getTyreWearPercent() - 8) < .01,
                "Client must resume with the new tyre state, without waiting for unrelated metadata");
            helper.assertTrue(!client.applyRollbackUpdate(hold) && !client.isDrivingSuspended(),
                "A stale operation packet cannot re-suspend the released client");
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to exercise client handoff", exception);
        } finally {
            if (side != null) try { side.setBoolean(helper.getLevel(), false); }
                catch (IllegalAccessException exception) { throw new IllegalStateException(exception); }
            client.discard();
        }
    }

    private static void finishAction(OpenwheelCarEntity car, AtomicLong nanos) {
        for (int i = 0; i < 100 && car.getPitStopTicks() > 0; i++) {
            nanos.addAndGet(AcceptedMotionClock.STEP_NANOS); car.tick();
        }
    }

    private static VehicleRollbackNetwork.Frame stationaryFrame(OpenwheelCarEntity car, int sequence, Vec3 position) {
        var state = car.captureRollbackMotion();
        var motion = new OpenwheelCarEntity.RollbackMotion(position, Vec3.ZERO, state.yaw(), true,
            state.tick(), state.state(), state.counters());
        return new VehicleRollbackNetwork.Frame(car.getId(), car.getRollbackEpoch(), sequence, sequence,
            position, car.getYRot(), 0, 0, 0, false, false, car.getGear(), true, 0,
            car.getUUID(), car.level().dimension().identifier().toString(), motion);
    }

    private static final class ClientPhysicsCar extends OpenwheelCarEntity {
        ClientPhysicsCar(net.minecraft.server.level.ServerLevel level) {
            super(OWREntities.PROTOTYPE_CAR.get(), level);
        }
        @Override protected boolean isLocalClientAuthoritative() { return true; }
    }

    /** Exercise the client branch and normal Entity.move, rather than the read-only server replay path. */
    private static void validateTerrainAndClientEnergy(GameTestHelper helper, Vec3 origin) {
        var level = helper.getLevel();
        Vec3 lane = origin.add(0, 0, 30);
        for (int x = -20; x <= 20; x++) for (int z = -4; z <= 4; z++) {
            level.setBlock(BlockPos.containing(lane.add(x, -1, z)),
                com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState(), 3);
            if (x >= 0 && x < 8) level.setBlock(BlockPos.containing(lane.add(x, 0, z)),
                com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState(), 3);
        }
        var probe = new ClientPhysicsCar(level);
        var validator = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
        probe.setPos(lane.add(-7, 0, 0)); probe.setYRot(-90); probe.setOnGround(true);
        probe.shiftLocal(1); probe.shiftLocal(1); probe.shiftLocal(1);
        probe.setDeltaMovement(new Vec3(1, 0, 0));
        java.lang.reflect.Field side = null;
        try {
            side = net.minecraft.world.level.Level.class.getDeclaredField("isClientSide");
            side.setAccessible(true);
            for (int tick = 1; tick <= 24; tick++) {
                var before = probe.captureRollbackMotion();
                validator.restoreRollbackMotion(before);
                // Only this synchronous fixture call sees the client flag; always restore it before returning.
                side.setBoolean(level, true);
                helper.assertTrue(level.isClientSide(), "Client physics branch must actually be exercised");
                probe.replayRollbackFrame(physicsFrame(probe, tick, 0, 0));
                side.setBoolean(level, false);
                Vec3 movement = probe.position().subtract(before.position());
                helper.assertTrue(probe.getDeltaMovement().y <= 1e-6,
                    "An uphill step must not become upward launch velocity: " + probe.getDeltaMovement());
                helper.assertTrue(validator.clientMotionPathClear(before.position(), movement, probe.getYRot()),
                    "Legal client terrain movement must not trigger a resync: " + movement);
            }
            helper.assertTrue(probe.getX() > lane.x + 8 && Math.abs(probe.getY() - lane.y) < .1,
                "Car must climb and descend the raised road without hovering: " + probe.position());
            validator.setPos(lane.add(7, 1, 0)); validator.setYRot(-90); validator.setOnGround(true);
            Vec3 descent = new Vec3(4.5, -1, 0);
            helper.assertTrue(Entity.collideBoundingBox(validator, descent, validator.getBoundingBox(), level, List.of())
                    .distanceToSqr(descent) > .1,
                "Downhill regression must reproduce rejection by the old straight sweep");
            helper.assertTrue(validator.clientMotionPathClear(validator.position(), descent, -90),
                "Contour-following descent must pass even when the old straight sweep rejects it");
            for (int y = 0; y <= 3; y++) for (int z = -4; z <= 4; z++)
                level.setBlock(BlockPos.containing(lane.add(12, y, z)), Blocks.STONE.defaultBlockState(), 3);
            helper.assertTrue(!validator.clientMotionPathClear(validator.position(), descent, -90),
                "Terrain grace must not permit crossing a real wall");
            for (int y = 0; y <= 3; y++) for (int z = -4; z <= 4; z++)
                level.removeBlock(BlockPos.containing(lane.add(12, y, z)), false);
            probe.setPos(lane.add(-10, 0, 0)); probe.setOnGround(true);
            probe.setDeltaMovement(new Vec3(4.5, 0, 0));
            probe.setErsEnergyJoules(probe.getErsCapacityJoules() * .25);
            probe.setErsMode(OpenwheelCarEntity.ERS_MODE_HARVEST);
            double initial = probe.captureRollbackMotion().state()[54];
            side.setBoolean(level, true);
            probe.replayRollbackFrame(physicsFrame(probe, 25, 0, .7f));
            side.setBoolean(level, false);
            helper.assertTrue(probe.captureRollbackMotion().state()[54] > initial && probe.getErsPowerKw() < 0,
                "Client physics must harvest energy and show charging power");
            probe.setPos(lane.add(-10, 0, 0)); probe.setOnGround(true);
            probe.setDeltaMovement(new Vec3(2, 0, 0));
            probe.setErsMode(OpenwheelCarEntity.ERS_MODE_ATTACK);
            initial = probe.captureRollbackMotion().state()[54];
            side.setBoolean(level, true);
            probe.replayRollbackFrame(physicsFrame(probe, 26, 1, 0));
            side.setBoolean(level, false);
            helper.assertTrue(probe.captureRollbackMotion().state()[54] < initial && probe.getErsPowerKw() > 0,
                "Client physics must deploy stored energy and show deployment power");
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to exercise client physics", exception);
        } finally {
            if (side != null) try { side.setBoolean(level, false); }
                catch (IllegalAccessException exception) { throw new IllegalStateException(exception); }
            probe.discard(); validator.discard();
            for (int x = 0; x < 8; x++) for (int z = -4; z <= 4; z++)
                level.removeBlock(BlockPos.containing(lane.add(x, 0, z)), false);
        }
    }

    private static void safetyCarTiming(GameTestHelper helper) {
        var level = helper.getLevel();
        var records = OWRLapRecords.get(level);
        String dimension = level.dimension().identifier().toString();
        Vec3 origin = helper.absoluteVec(new Vec3(8, 3, 8));
        var track = TrackDefinition.empty(UUID.randomUUID(), "Safety Car timing", dimension)
            .withStartFinish(new TrackDefinition.StartFinishLine(point(origin, 0, -5), point(origin, 0, 5), 0));
        var tracks = TrackDefinitionsData.get(level);
        tracks.upsert(track);
        tracks.setActiveTrack(track.trackId(), dimension);
        var surveys = TrackSurveyData.get(level);
        var nodes = new ArrayList<SurveyRoute.Node>();
        for (int i = 0; i < 40; i++) {
            Vec3 position = location(origin, i + 6);
            Vec3 next = location(origin, i + 7);
            nodes.add(new SurveyRoute.Node(i,
                new SurveyRoute.Point(position.x, position.y, position.z),
                Math.atan2(next.z - position.z, next.x - position.x), i * 5));
        }
        var route = new SurveyRoute(UUID.randomUUID(), track.trackId(),
            List.of(), nodes, 200, 5, SurveyRoute.CURRENT_SCHEMA);
        surveys.put(route);
        var controls = OWRRaceControlState.get(level);
        controls.setMinimumValidLapTicks(1);
        if (controls.isCheckpointCheckEnabled()) controls.toggleCheckpointCheck();
        if (controls.isOffTrackCheckEnabled()) controls.toggleOffTrackCheck();

        var owner = LapTimingDriver.SAFETY_CAR_ID;
        var driver = new Driver(helper, "safety-timing");
        int personalBest = 3_000;
        records.recordLap(driver.player.getUUID(), driver.player.getScoreboardName(), personalBest, level.getGameTime(),
            dimension, 0L, 0, new OWRLapRecords.CarSnapshot(1, 3, 2, 1, 0, 0, true));
        var car = new SafetyCarEntity(OWREntities.SAFETY_CAR.get(), level);
        car.setPos(location(origin, 0));
        car.setYRot(-90);
        driver.player.startRiding(car, true, false);
        int[] count = {0};
        helper.onEachTick(() -> {
            int step = ++count[0];
            if (step > 47) return;
            Vec3 before = car.position();
            Vec3 after = location(origin, step);
            Vec3 delta = after.subtract(before);
            car.setPos(after);
            car.setYRot((float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90));
            car.setDeltaMovement(delta);
            car.onAcceptedVehiclePosition(before);
        });
        helper.runAtTickTime(49, () -> {
            helper.assertTrue(records.getBestLap(driver.player.getUUID()) == personalBest,
                "Safety-car lap must leave the driver’s personal best untouched");
            var safetyLap = records.allLaps().stream()
                .filter(lap -> lap.driverId().equals(owner) && !lap.invalidated()).findFirst().orElseThrow();
            helper.assertTrue(safetyLap.driverName().equals("Safety Car") && safetyLap.lapMillis() == 2000,
                "Safety-car lap must be filed under the shared entry");
            var reference = car.getCurrentBestLapProfile();
            helper.assertTrue(reference != null && reference.driverId().equals(owner) && reference.lapRecordId() == safetyLap.id()
                    && reference.origin() == OWRLapProfiles.Origin.SAFETY_CAR,
                "Safety-car delta must use the shared safety-car lap reference");
            car.syncPlayerBestLap(driver.player);
            helper.assertTrue(car.getBestLapTicks() == safetyLap.lapMillis(),
                "Safety-car HUD must show the safety-car best");
            helper.assertTrue(records.getRaceSessionLaps(records.getActiveSessionId()).stream()
                .noneMatch(lap -> lap.driverId().equals(owner)), "Safety-car laps must not count for race classification");
            driver.close(helper);
            var nextDriver = new Driver(helper, "next-safety-driver");
            car.syncPlayerBestLap(nextDriver.player);
            helper.assertTrue(car.getBestLapTicks() == safetyLap.lapMillis(),
                "Different drivers must see the same safety-car best");
            nextDriver.close(helper);
            car.discard();
            surveys.clear(track.trackId());
            tracks.remove(track.trackId(), dimension);
            helper.succeed();
        });
    }

    private static void safetyCarHandling(GameTestHelper helper) {
        var level = helper.getLevel();
        var presetState = VehiclePhysicsPresetState.get(level.getServer());
        var originalPreset = presetState.preset();
        Vec3 start = helper.absoluteVec(new Vec3(2.5, 3, 8.5));
        for (int x = -5; x <= 80; x++) {
            int halfWidth = x <= 32 ? 7 : 3;
            for (int z = -halfWidth; z <= halfWidth; z++) {
                level.setBlock(BlockPos.containing(start.add(x, -1, z)),
                    com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState(), 3);
                for (int y = 0; y < 3; y++) level.removeBlock(BlockPos.containing(start.add(x, y, z)), false);
            }
        }
        Vec3 skidpad = start.add(0, 0, 15);
        for (int x = -30; x <= 105; x++) {
            for (int z = -8; z <= 105; z++) {
                level.setBlock(BlockPos.containing(skidpad.add(x, -1, z)),
                    com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState(), 3);
            }
        }
        List<Double> referenceCornering = null;
        try {
            for (VehiclePhysicsPreset preset : VehiclePhysicsPreset.values()) {
                presetState.setPreset(preset);
                checkSafetyCarAcceleration(helper, start, preset);
                List<Double> cornering = checkSafetyCarCornering(helper, skidpad, preset);
                if (referenceCornering == null) {
                    referenceCornering = cornering;
                } else {
                    for (int input = 0; input < cornering.size(); input++) {
                        helper.assertTrue(Math.abs(cornering.get(input) - referenceCornering.get(input)) < 0.0001,
                            "Safety-car cornering must be independent of the race-car physics preset (" + preset + ")");
                    }
                }
                for (boolean keyboard : new boolean[] {true, false}) {
                    checkSafetyCarBraking(helper, start, preset, keyboard, 72.0, 15.0, 0.0);
                    double coldDistance = checkSafetyCarBraking(helper, start, preset, keyboard, 100.0, 29.0, 0.0);
                    double warmDistance = checkSafetyCarBraking(helper, start, preset, keyboard, 100.0, 29.0, 90.0);
                    helper.assertTrue(Math.abs(coldDistance - warmDistance) < 1.0e-6,
                        "Safety-car stopping distance must be independent of tyre temperature");
                }
                var car = new SafetyCarEntity(OWREntities.SAFETY_CAR.get(), level);
                try {
                    car.setPos(start);
                    car.setYRot(-90);
                    car.setOnGround(true);
                    car.shiftLocal(1);
                    car.setDeltaMovement(new Vec3(0.65, 0, 0));
                    for (int tick = 1; tick <= 8; tick++) stepSafetyCar(helper, car, tick, 0, 0, 0.6f, true);
                    helper.assertTrue(Math.abs(car.getYRot() + 90) > 8,
                        "Safety car must follow steering input at 47 km/h (" + preset + "): " + car.getYRot());
                    for (int tick = 9; tick <= 14; tick++) stepSafetyCar(helper, car, tick, 0, 0, 0, true);
                    double centeredHeading = car.getYRot();
                    for (int tick = 15; tick <= 20; tick++) stepSafetyCar(helper, car, tick, 0, 0, 0, true);
                    helper.assertTrue(Math.abs(car.getYRot() - centeredHeading) < 0.4,
                        "Safety car must hold its heading after centering (" + preset + "): "
                            + (car.getYRot() - centeredHeading) + " degrees of drift");
                    helper.assertTrue(car.getSteeringAngleRadians() == 0 && Math.abs(car.getDebugYawRate()) < 0.015,
                        "Steering and yaw must settle after release (" + preset + "): " + car.getSteeringAngleRadians()
                            + " rad, " + car.getDebugYawRate() + " rad/s");
                } finally {
                    car.discard();
                }
            }
            for (var moisture : List.of(com.openwheelracing.content.block.TrackMoisture.WET,
                    com.openwheelracing.content.block.TrackMoisture.SOAKING)) {
                var asphalt = com.openwheelracing.registry.OWRBlocks.ASPHALT_TRACK.get().defaultBlockState()
                    .setValue(com.openwheelracing.content.block.WettableTrack.MOISTURE, moisture);
                for (int x = -5; x <= 55; x++) {
                    for (int z = -4; z <= 4; z++) {
                        level.setBlock(BlockPos.containing(start.add(x, -1, z)), asphalt, 3);
                    }
                }
                double distance = checkSafetyCarBraking(helper, start, presetState.preset(), true, 72.0,
                    moisture == com.openwheelracing.content.block.TrackMoisture.WET ? 20.0 : 27.0, 0.0);
                helper.assertTrue(distance > 14.0, "Wet tyres must still respect reduced grip on " + moisture);
            }
        } finally {
            presetState.setPreset(originalPreset);
        }
        helper.succeed();
    }

    private static double checkSafetyCarBraking(GameTestHelper helper, Vec3 start, VehiclePhysicsPreset preset,
                                                boolean keyboard, double speedKmh, double maxDistance, double tyreTemperature) {
        var car = new SafetyCarEntity(OWREntities.SAFETY_CAR.get(), helper.getLevel());
        try {
            var tag = new net.minecraft.nbt.CompoundTag();
            tag.putDouble("TyreTemperature", tyreTemperature);
            car.readAdditionalSaveData(net.minecraft.world.level.storage.TagValueInput.create(
                net.minecraft.util.ProblemReporter.DISCARDING, helper.getLevel().registryAccess(), tag));
            helper.assertTrue(car.getTyreType() == com.openwheelracing.content.car.TyreType.WET,
                "Safety cars must use wet tyres even when the save predates the wet fitment");
            car.setAbsEnabled(true);
            car.setAssistGripEnvelopes(1.0, 0.90);
            car.setPos(start);
            car.setYRot(-90);
            car.setOnGround(true);
            car.shiftLocal(1);
            car.shiftLocal(1);
            car.setDeltaMovement(new Vec3(speedKmh / 72.0, 0, 0));
            stepSafetyCar(helper, car, 1, 0, 1, 0, keyboard);
            double leastUsedGrip = Math.min(Math.min(car.getDebugFlDemand(), car.getDebugFrDemand()),
                Math.min(car.getDebugRlDemand(), car.getDebugRrDemand()));
            helper.assertTrue(leastUsedGrip >= 0.999,
                "Full ABS braking must use each tyre’s available grip (" + preset + "): " + leastUsedGrip);
            for (int tick = 2; tick <= 60; tick++) {
                stepSafetyCar(helper, car, tick, 0, 1, 0, keyboard);
            }
            double distance = car.getX() - start.x;
            helper.assertTrue(car.getSpeedKmh() < 0.5f && distance > maxDistance * 0.6 && distance < maxDistance,
                "Safety car must stop from " + speedKmh + " km/h within " + maxDistance + " blocks (" + preset
                    + ", keyboard=" + keyboard + "): " + distance + " blocks, " + car.getSpeedKmh() + " km/h");
            helper.assertTrue(car.getRpm() == car.getIdleRpm(), "RPM must settle at idle after braking");
            return distance;
        } finally {
            car.discard();
        }
    }

    private static List<Double> checkSafetyCarCornering(GameTestHelper helper, Vec3 start, VehiclePhysicsPreset preset) {
        // Car and Driver recorded 1.07 g on the 300-foot skidpad with Mercedes-spec tyres.
        // MotorTrend recorded 1.12 g. Allow up to 1.14 g, the alternate Cup 2 result.
        double skidpadRadius = 45.72;
        List<Double> results = new ArrayList<>();
        for (boolean keyboard : new boolean[] {true, false}) {
            SkidpadSample inside = measureSafetyCarCornering(helper, start, keyboard, 21.0, skidpadRadius);
            SkidpadSample outside = measureSafetyCarCornering(helper, start, keyboard, 23.0, skidpadRadius);
            helper.assertTrue(inside.radius() < skidpadRadius && outside.radius() > skidpadRadius,
                "Safety-car skidpad runs must bracket the reference radius (" + preset + ", keyboard=" + keyboard
                    + "): " + inside.radius() + " m and " + outside.radius() + " m");
            double fraction = (skidpadRadius - inside.radius()) / (outside.radius() - inside.radius());
            double lateralG = inside.lateralG() + fraction * (outside.lateralG() - inside.lateralG());
            helper.assertTrue(lateralG >= 1.07 && lateralG <= 1.14,
                "Safety car must sustain 1.07–1.14 g at the reference radius (" + preset + ", keyboard=" + keyboard
                    + "): " + lateralG + " g");
            results.add(lateralG);
            System.out.printf(java.util.Locale.ROOT, "Safety car skidpad %s keyboard=%s: %.3f g%n", preset, keyboard, lateralG);
        }
        return results;
    }

    private static SkidpadSample measureSafetyCarCornering(GameTestHelper helper, Vec3 start,
                                                           boolean keyboard, double targetSpeed, double radius) {
        var car = new SafetyCarEntity(OWREntities.SAFETY_CAR.get(), helper.getLevel());
        try {
            car.setPos(start);
            car.setYRot(-90);
            car.setOnGround(true);
            car.shiftLocal(1);
            car.shiftLocal(1);
            car.setDeltaMovement(new Vec3(targetSpeed / 20.0, 0, 0));
            double steering = 0.75;
            double lateralG = 0;
            double turnRadians = 0;
            double arcLength = 0;
            int samples = 0;
            for (int tick = 1; tick <= 70; tick++) {
                Vec3 previousVelocity = car.getDeltaMovement();
                double speed = previousVelocity.horizontalDistance() * 20;
                float throttle = (float) Math.clamp(0.12 + (targetSpeed - speed) * 0.25, 0, 0.6);
                steering = Math.clamp(steering + (speed / radius - car.getDebugYawRate()) * 0.08, 0.05, 1.0);
                stepSafetyCar(helper, car, tick, throttle, 0, (float) steering, keyboard);
                if (tick > 40) {
                    Vec3 velocity = car.getDeltaMovement();
                    // Measure the change in travel direction so a sliding car's body yaw cannot count as grip.
                    double turned = Math.atan2(previousVelocity.x * velocity.z - previousVelocity.z * velocity.x,
                        previousVelocity.x * velocity.x + previousVelocity.z * velocity.z);
                    turnRadians += turned;
                    arcLength += velocity.horizontalDistance();
                    lateralG += speed * turned * 20 / 9.81;
                    samples++;
                }
            }
            return new SkidpadSample(arcLength / turnRadians, lateralG / samples);
        } finally {
            car.discard();
        }
    }

    private record SkidpadSample(double radius, double lateralG) {}

    private static void checkSafetyCarAcceleration(GameTestHelper helper, Vec3 start, VehiclePhysicsPreset preset) {
        var car = new SafetyCarEntity(OWREntities.SAFETY_CAR.get(), helper.getLevel());
        try {
            car.setPos(start);
            car.setYRot(-90);
            car.setOnGround(true);
            car.shiftLocal(1);
            int ticks = 0;
            while (ticks < 100 && car.getSpeedKmh() < 100) {
                if (car.getGear() == 1 && car.getRpm() >= 6900) car.shiftLocal(1);
                stepSafetyCar(helper, car, ++ticks, 1, 0, 0, true);
            }
            helper.assertTrue(car.getSpeedKmh() >= 100 && ticks >= 66,
                "Safety car must reach 100 km/h in 3.3–5.0 s (" + preset + "): "
                    + car.getSpeedKmh() + " km/h after " + ticks / 20.0 + " s");
        } finally {
            car.discard();
        }
    }

    private static void stepSafetyCar(GameTestHelper helper, SafetyCarEntity car, int tick,
                                      float throttle, float brake, float steering, boolean keyboard) {
        var frame = new VehicleRollbackNetwork.Frame(car.getId(), 0, tick, tick, car.position(), car.getYRot(),
            throttle, brake, steering, keyboard, false, car.getGear(), true, 0, car.getUUID(),
            car.level().dimension().identifier().toString(), car.captureRollbackMotion());
        helper.assertTrue(car.replayRollbackFrame(frame), "Safety car must clear the test course");
    }

    private static VehicleRollbackNetwork.Frame physicsFrame(OpenwheelCarEntity car, int tick, float throttle, float brake) {
        return new VehicleRollbackNetwork.Frame(car.getId(), 0, tick, tick, car.position(), car.getYRot(),
            throttle, brake, 0, true, false, car.getGear(), true, 0, car.getUUID(),
            car.level().dimension().identifier().toString(), car.captureRollbackMotion());
    }

    private static Vec3 location(Vec3 origin, int step) {
        double distance = (step * 5.0 + .37) % 200;
        if (distance < 60) return origin.add(-30 + distance, 0, 0);
        if (distance < 100) return origin.add(30, 0, distance - 60);
        if (distance < 160) return origin.add(130 - distance, 0, 40);
        return origin.add(-30, 0, 200 - distance);
    }
    private static TrackDefinition.Point3 point(Vec3 origin, double x, double z) {
        return new TrackDefinition.Point3(origin.x + x, origin.y - 1, origin.z + z);
    }
}
