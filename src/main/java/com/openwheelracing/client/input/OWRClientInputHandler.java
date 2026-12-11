package com.openwheelracing.client.input;

import com.mojang.blaze3d.platform.InputConstants;
import com.openwheelracing.client.debug.TechnicalClientState;
import com.openwheelracing.client.screen.TrackEditorScreen;
import com.openwheelracing.content.assist.AssistProgram;
import com.openwheelracing.content.assist.KeyboardController;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.network.OWRNetwork;
import com.openwheelracing.registry.OWRSoundEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.glfw.GLFW;

public final class OWRClientInputHandler {
    private static boolean shiftUpWasDown;
    private static boolean shiftDownWasDown;
    private static int autoShiftCooldownTicks;
    private static final boolean[] onboardNumberWasDown = new boolean[3];
    private static boolean sentIdleDriveInput;
    private static int driveInputSequence;
    private static boolean keyboardSteeringSource = true;
    private static OpenwheelCarEntity pedalProfileCar;
    private static OpenwheelCarEntity controllerCar;
    private static KeyboardController controllerProgram;
    private static KeyboardController.Runner controller;
    private static int controllerEpoch;
    private static boolean controllerFault;
    private static long sentBrakeProfile;
    private static long sentThrottleProfile;
    private static long sentSteeringProfile;
    private static int sentTrailBrakingPercent;
    private static int lastSyncedCarId = Integer.MIN_VALUE;
    private static int sentBalancedClipStart = Integer.MIN_VALUE;
    private static int sentBalancedClipEnd = Integer.MIN_VALUE;
    private static int sentHarvestNegativeStart = Integer.MIN_VALUE;
    private static int sentHarvestNegativeFull = Integer.MIN_VALUE;
    private static int sentBalancedStartPower = Integer.MIN_VALUE;
    private static int sentBalancedEndPower = Integer.MIN_VALUE;
    private static int sentHarvestStartPower = Integer.MIN_VALUE;
    private static int sentHarvestEndPower = Integer.MIN_VALUE;
    private static int sentLicoSpeedThreshold = Integer.MIN_VALUE;
    private static double sentLicoSteeringThreshold = Double.NaN;
    private static double sentLicoLateralGThreshold = Double.NaN;
    private static int sentLicoHarvestPower = Integer.MIN_VALUE;
    private static int sentLicoBalancedPower = Integer.MIN_VALUE;
    private static int sentLicoAttackPower = Integer.MIN_VALUE;
    private static double sentCapacityMj = Double.NaN;
    private static int sentTimingScope = Integer.MIN_VALUE;
    private static float mappedKeyboardThrottle;
    private static float mappedKeyboardBrake;

    private OWRClientInputHandler() {
    }

    public static void resetErsSync() {
        lastSyncedCarId = Integer.MIN_VALUE;
    }

    public static void resetTimingScopeSync() {
        sentTimingScope = Integer.MIN_VALUE;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        com.openwheelracing.client.debug.LocalVehicleNetworkTest.tick();
        OWRClientCommands.tickHandlingCapture();
        if (mc.player == null || mc.isPaused()
                || !TechnicalClientState.ready()) {
            controllerCar = null;
            return;
        }
        KeyboardController program = TechnicalClientState.customAssist();
        boolean custom = program != null;
        if (mc.screen != null) {
            controllerCar = null;
            // Keep the simulation-frame clock running while chat/inventory is open on an active server.
            if (mc.player.getVehicle() instanceof OpenwheelCarEntity car) {
                car.setLocalCustomKeyboardAssist(custom);
                car.tickLocalClientMovement(driveInputSequence + 1, 0, 0, 0, !custom && keyboardSteeringSource);
            }
            return;
        }

        int timingScope = Boolean.TRUE.equals(WheelInputSettings.get().allTimeLapTiming) ? 1 : 0;
        if (sentTimingScope != timingScope) {
            OWRNetwork.sendToServer(new OWRNetwork.SetLapTimingScopeMessage(timingScope));
            sentTimingScope = timingScope;
        }

        TrackEditorScreen.preloadAroundPlayer(mc);

        while (OWRKeyMappings.TRACK_EDITOR.consumeClick()) {
            mc.setScreen(new TrackEditorScreen());
            return;
        }

        WheelInputManager.Output wheel = WheelInputManager.poll(WheelInputSettings.get());
        while (!(mc.player.getVehicle() instanceof OpenwheelCarEntity) && OWRKeyMappings.MOUNT_CAR.consumeClick()) {
            OWRNetwork.sendToServer(new OWRNetwork.MountCarMessage());
        }
        if (!custom && !(mc.player.getVehicle() instanceof OpenwheelCarEntity) && wheel.pressed(WheelInputSettings.ButtonRole.MOUNT_CAR)) {
            OWRNetwork.sendToServer(new OWRNetwork.MountCarMessage());
        }

        if (!(mc.player.getVehicle() instanceof OpenwheelCarEntity)) {
            lastSyncedCarId = Integer.MIN_VALUE;
            pedalProfileCar = null;
            controllerCar = null;
            keyboardSteeringSource = true;
            mappedKeyboardThrottle = 0.0f;
            mappedKeyboardBrake = 0.0f;
            return;
        }

        OpenwheelCarEntity car = (OpenwheelCarEntity) mc.player.getVehicle();
        car.setLocalCustomKeyboardAssist(custom);
        WheelInputSettings settings = WheelInputSettings.get();
        syncErsThresholdsIfNeeded(settings, car);
        syncPedalProfiles(settings, car);
        KeyboardInputSettings keyboard = settings.keyboard.sanitized();
        car.setKeyboardSteeringTuning(keyboard.lowSpeedSteeringRate, keyboard.highSpeedSteeringRate, keyboard.lowSpeedCenteringRate, keyboard.highSpeedCenteringRate,
            keyboard.lowSpeedSteeringGain, keyboard.highSpeedSteeringGain, keyboard.speedResponseCurve);
        boolean keyboardThrottlePressed = isDown(OWRKeyMappings.THROTTLE);
        boolean keyboardBrakePressed = isDown(OWRKeyMappings.BRAKE);
        boolean assistedKeyboard = !custom && settings.drivingMode.usesKeyboardAssistance();
        if (assistedKeyboard) {
            mappedKeyboardThrottle = KeyboardPedalResponse.next(mappedKeyboardThrottle, keyboardThrottlePressed, 0.30f,
                keyboard.throttleRiseSeconds(), keyboard.throttleReleaseSeconds(), KeyboardPedalResponse.TICK_SECONDS);
            mappedKeyboardBrake = KeyboardPedalResponse.next(mappedKeyboardBrake, keyboardBrakePressed, 0.35f,
                keyboard.brakeRiseSeconds(), keyboard.brakeReleaseSeconds(), KeyboardPedalResponse.TICK_SECONDS);
        } else {
            mappedKeyboardThrottle = 0.0f;
            mappedKeyboardBrake = 0.0f;
        }
        float keyboardThrottle = assistedKeyboard ? mappedKeyboardThrottle : 0.0f;
        float keyboardBrake = assistedKeyboard ? mappedKeyboardBrake : 0.0f;
        float keyboardSteering = assistedKeyboard
            ? (isDown(OWRKeyMappings.STEER_RIGHT) ? 1.0f : 0.0f) - (isDown(OWRKeyMappings.STEER_LEFT) ? 1.0f : 0.0f)
            : 0.0f;
        float wheelThrottle = assistedKeyboard ? 0.0f : wheel.throttle();
        float wheelBrake = assistedKeyboard ? 0.0f : wheel.brake();
        float wheelSteering = assistedKeyboard ? 0.0f : wheel.steering();
        float throttle = assistedKeyboard ? keyboardThrottle : wheelThrottle;
        float brake = assistedKeyboard ? keyboardBrake : wheelBrake;
        float steering = assistedKeyboard ? keyboardSteering : wheelSteering;
        if (custom) {
            int keys = (keyboardThrottlePressed ? AssistProgram.THROTTLE : 0)
                | (keyboardBrakePressed ? AssistProgram.BRAKE : 0)
                | (isDown(OWRKeyMappings.STEER_LEFT) ? AssistProgram.LEFT : 0)
                | (isDown(OWRKeyMappings.STEER_RIGHT) ? AssistProgram.RIGHT : 0);
            int command = runController(mc, car, program, keys);
            throttle = keyboardThrottle = (command & AssistProgram.THROTTLE) != 0 ? 1 : 0;
            brake = keyboardBrake = (command & AssistProgram.BRAKE) != 0 ? 1 : 0;
            steering = (command & AssistProgram.RIGHT) != 0 ? 1 : (command & AssistProgram.LEFT) != 0 ? -1 : 0;
            wheelThrottle = wheelBrake = 0;
        }
        keyboardSteeringSource = assistedKeyboard;
        float stabilityAssistStrength = assistedKeyboard ? 1.0f : 0.0f;
        car.setTractionControlStrength(settings.tractionControlStrength);
        car.setAssistGripEnvelopes(settings.tractionControlEnvelope, settings.absEnvelope);
        car.setYawAdjustments(settings.brakingYawAdjustment, settings.neutralYawAdjustment, settings.throttleYawAdjustment);
        car.setKeyboardStabilityAssistStrength(stabilityAssistStrength);
        boolean throttleOverride = !custom && isDown(OWRKeyMappings.THROTTLE_OVERRIDE);
        car.tickLocalClientMovement(driveInputSequence + 1, throttle, brake, steering, keyboardSteeringSource, throttleOverride);
        sendDriveInputIfNeeded(keyboardThrottle, keyboardBrake, wheelThrottle, wheelBrake,
            custom ? steering : (float) car.getSteeringAngleRadians(), keyboard,
            settings.tractionControlStrength, settings.tractionControlEnvelope, settings.absEnvelope,
            settings.brakingYawAdjustment, settings.neutralYawAdjustment, settings.throttleYawAdjustment,
            stabilityAssistStrength, keyboardSteeringSource, throttleOverride);

        boolean shiftUpDown = isDown(OWRKeyMappings.SHIFT_UP) || (!custom && wheel.pressed(WheelInputSettings.ButtonRole.SHIFT_UP));
        boolean shiftDownDown = isDown(OWRKeyMappings.SHIFT_DOWN) || (!custom && wheel.pressed(WheelInputSettings.ButtonRole.SHIFT_DOWN));
        if (shiftUpDown && !shiftUpWasDown) {
            shiftUp();
        }
        if (shiftDownDown && !shiftDownWasDown) {
            shiftDown();
        }
        shiftUpWasDown = shiftUpDown;
        shiftDownWasDown = shiftDownDown;
        if (!shiftUpDown && !shiftDownDown) {
            if (!custom && car.hasActiveElectronics()) handleAutoShift(settings, car, throttle, brake);
        } else {
            autoShiftCooldownTicks = AutoShiftPolicy.COOLDOWN_TICKS;
        }
        handleOnboardNumberKeys();
        while (OWRKeyMappings.EXIT_CAR.consumeClick()) {
            OWRNetwork.sendToServer(new OWRNetwork.ExitCarMessage());
        }
        if (!custom && wheel.pressed(WheelInputSettings.ButtonRole.EXIT_CAR)) {
            OWRNetwork.sendToServer(new OWRNetwork.ExitCarMessage());
        }
        while (OWRKeyMappings.TOGGLE_ABS.consumeClick()) {
            if (!custom) {
                car.toggleAbs();
                OWRNetwork.sendToServer(new OWRNetwork.ToggleAbsMessage());
            }
        }
        if (!custom && wheel.pressed(WheelInputSettings.ButtonRole.TOGGLE_ABS)) {
            car.toggleAbs();
            OWRNetwork.sendToServer(new OWRNetwork.ToggleAbsMessage());
        }
        while (OWRKeyMappings.TOGGLE_TC.consumeClick()) {
            if (!custom) {
                car.toggleTractionControl();
                OWRNetwork.sendToServer(new OWRNetwork.ToggleTractionControlMessage());
            }
        }
        if (!custom && wheel.pressed(WheelInputSettings.ButtonRole.TOGGLE_TC)) {
            car.toggleTractionControl();
            OWRNetwork.sendToServer(new OWRNetwork.ToggleTractionControlMessage());
        }
        while (OWRKeyMappings.TOGGLE_DRS.consumeClick()) {
            toggleDrs();
        }
        if (!custom && wheel.pressed(WheelInputSettings.ButtonRole.TOGGLE_DRS)) {
            toggleDrs();
        }
        while (OWRKeyMappings.ERS_MODE_PREVIOUS.consumeClick()) {
            cycleErsMode(-1);
        }
        while (OWRKeyMappings.ERS_MODE_NEXT.consumeClick()) {
            cycleErsMode(1);
        }
    }

    public static boolean shiftUp() {
        OpenwheelCarEntity car = onboardCar();
        if (car == null) {
            return false;
        }
        car.shiftLocal(1);
        OWRNetwork.sendToServer(new OWRNetwork.ShiftMessage(1, false));
        return true;
    }

    public static boolean shiftDown() {
        OpenwheelCarEntity car = onboardCar();
        if (car == null) {
            return false;
        }
        car.shiftLocal(-1);
        OWRNetwork.sendToServer(new OWRNetwork.ShiftMessage(-1, false));
        return true;
    }

    private static void handleAutoShift(WheelInputSettings settings, OpenwheelCarEntity car, float throttle, float brake) {
        if (!settings.autoShiftEnabled || !car.isAutomaticShiftingAllowed() || car.isDrivingSuspended()) {
            autoShiftCooldownTicks = 0;
            return;
        }
        AutoShiftPolicy.Decision decision = AutoShiftPolicy.decide(car.getGear(), car.getMaxForwardGear(), car.getRpm(),
            car.getRedlineRpm(), car.getProjectedRpmForGear(car.getGear() - 1), throttle, brake, autoShiftCooldownTicks);
        autoShiftCooldownTicks = decision.cooldownTicks();
        if (decision.direction() != 0) {
            car.shiftLocal(decision.direction());
            OWRNetwork.sendToServer(new OWRNetwork.ShiftMessage(decision.direction(), true));
        }
    }

    public static boolean toggleDrs() {
        Minecraft mc = Minecraft.getInstance();
        OpenwheelCarEntity car = onboardCar();
        if (car == null || !car.hasActiveElectronics() || mc.player == null) {
            return false;
        }
        car.toggleDrs();
        OWRNetwork.sendToServer(new OWRNetwork.ToggleDrsMessage());
        mc.player.playSound(OWRSoundEvents.DRS_BEEP.get(), 1.0f, 1.0f);
        return true;
    }

    public static boolean cycleErsMode(int direction) {
        Minecraft mc = Minecraft.getInstance();
        OpenwheelCarEntity car = onboardCar();
        if (car == null || !car.hasActiveElectronics() || mc.player == null || direction == 0) {
            return false;
        }
        car.cycleErsModeLocal(direction);
        OWRNetwork.sendToServer(new OWRNetwork.CycleErsModeMessage(direction));
        mc.player.playSound(OWRSoundEvents.DRS_BEEP.get(), 0.75f, direction > 0 ? 1.15f : 0.85f);
        return true;
    }

    public static boolean setErsMode(int mode) {
        Minecraft mc = Minecraft.getInstance();
        OpenwheelCarEntity car = onboardCar();
        if (car == null || !car.hasActiveElectronics() || mc.player == null) {
            return false;
        }
        int clampedMode = Math.max(OpenwheelCarEntity.ERS_MODE_HARVEST, Math.min(OpenwheelCarEntity.ERS_MODE_ATTACK, mode));
        car.setErsMode(clampedMode);
        OWRNetwork.sendToServer(new OWRNetwork.SetErsModeMessage(clampedMode));
        mc.player.playSound(OWRSoundEvents.DRS_BEEP.get(), 0.75f, clampedMode == OpenwheelCarEntity.ERS_MODE_ATTACK ? 1.15f : clampedMode == OpenwheelCarEntity.ERS_MODE_HARVEST ? 0.85f : 1.0f);
        return true;
    }

    public static boolean handleOnboardNumberKey(int keyCode) {
        int slot = keyCode - GLFW.GLFW_KEY_1;
        OpenwheelCarEntity car = onboardCar();
        if (slot < 0 || slot >= 9 || car == null) {
            return false;
        }
        if (!car.hasActiveElectronics()) {
            Minecraft.getInstance().player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("message.openwheelracing.cockpit.electronics_inactive"), true);
            return true;
        }
        if (slot < 3) {
            setErsMode(slot);
        } else if (!car.isDrivingSuspended()) {
            int adjustment = slot - 3;
            OWRNetwork.sendToServer(new OWRNetwork.AdjustCockpitControlMessage(
                car.getId(), OpenwheelCarEntity.CockpitControl.values()[adjustment / 2], adjustment % 2 == 0 ? -1 : 1));
        }
        return true;
    }

    public static OpenwheelCarEntity onboardCar() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.screen == null && mc.player.getVehicle() instanceof OpenwheelCarEntity car) {
            return car;
        }
        return null;
    }

    private static void handleOnboardNumberKeys() {
        for (int i = 0; i < onboardNumberWasDown.length; i++) {
            boolean down = isRawKeyDown(GLFW.GLFW_KEY_1 + i);
            if (down && !onboardNumberWasDown[i]) {
                handleOnboardNumberKey(GLFW.GLFW_KEY_1 + i);
            }
            onboardNumberWasDown[i] = down;
        }
    }

    private static void syncPedalProfiles(WheelInputSettings settings, OpenwheelCarEntity car) {
        boolean changedCar = pedalProfileCar != car;
        if (changedCar || sentBrakeProfile != settings.localBrakeProfile || sentThrottleProfile != settings.localThrottleProfile) {
            sentBrakeProfile = settings.localBrakeProfile;
            sentThrottleProfile = settings.localThrottleProfile;
            car.setDriverPedalProfiles(sentBrakeProfile, sentThrottleProfile);
            OWRNetwork.sendToServer(new OWRNetwork.SetDriverPedalProfilesMessage(car.getId(), sentBrakeProfile, sentThrottleProfile));
        }
        if (changedCar || sentSteeringProfile != settings.localSteeringProfile
                || sentTrailBrakingPercent != settings.trailBrakingPercent) {
            sentSteeringProfile = settings.localSteeringProfile;
            sentTrailBrakingPercent = settings.trailBrakingPercent;
            car.setDriverSteeringProfile(sentSteeringProfile);
            car.setDriverTrailBraking(sentTrailBrakingPercent);
            OWRNetwork.sendToServer(new OWRNetwork.SetDriverSteeringProfileMessage(car.getId(),
                sentSteeringProfile, sentTrailBrakingPercent));
        }
        pedalProfileCar = car;
    }

    private static void syncErsThresholdsIfNeeded(WheelInputSettings settings, OpenwheelCarEntity car) {
        boolean sameCar = car.getId() == lastSyncedCarId;
        if (sameCar
                && settings.ersBalancedClipStartKmh == sentBalancedClipStart
                && settings.ersBalancedClipEndKmh == sentBalancedClipEnd
                && settings.ersHarvestNegativeStartKmh == sentHarvestNegativeStart
                && settings.ersHarvestNegativeFullKmh == sentHarvestNegativeFull
                && settings.ersBalancedStartPowerKw == sentBalancedStartPower
                && settings.ersBalancedEndPowerKw == sentBalancedEndPower
                && settings.ersHarvestStartPowerKw == sentHarvestStartPower
                && settings.ersHarvestEndPowerKw == sentHarvestEndPower
                && settings.ersLicoSpeedThresholdKmh == sentLicoSpeedThreshold
                && settings.ersLicoSteeringThresholdDegrees == sentLicoSteeringThreshold
                && settings.ersLicoLateralGThreshold == sentLicoLateralGThreshold
                && settings.ersLicoHarvestPowerKw == sentLicoHarvestPower
                && settings.ersLicoBalancedPowerKw == sentLicoBalancedPower
                && settings.ersLicoAttackPowerKw == sentLicoAttackPower
                && settings.ersCapacityMj == sentCapacityMj) {
            return;
        }
        lastSyncedCarId = car.getId();
        sentBalancedClipStart = settings.ersBalancedClipStartKmh;
        sentBalancedClipEnd = settings.ersBalancedClipEndKmh;
        sentHarvestNegativeStart = settings.ersHarvestNegativeStartKmh;
        sentHarvestNegativeFull = settings.ersHarvestNegativeFullKmh;
        sentBalancedStartPower = settings.ersBalancedStartPowerKw;
        sentBalancedEndPower = settings.ersBalancedEndPowerKw;
        sentHarvestStartPower = settings.ersHarvestStartPowerKw;
        sentHarvestEndPower = settings.ersHarvestEndPowerKw;
        sentLicoSpeedThreshold = settings.ersLicoSpeedThresholdKmh;
        sentLicoSteeringThreshold = settings.ersLicoSteeringThresholdDegrees;
        sentLicoLateralGThreshold = settings.ersLicoLateralGThreshold;
        sentLicoHarvestPower = settings.ersLicoHarvestPowerKw;
        sentLicoBalancedPower = settings.ersLicoBalancedPowerKw;
        sentLicoAttackPower = settings.ersLicoAttackPowerKw;
        sentCapacityMj = settings.ersCapacityMj;
        OWRNetwork.sendToServer(new OWRNetwork.SetErsThresholdsMessage(
            sentBalancedClipStart,
            sentBalancedClipEnd,
            sentHarvestNegativeStart,
            sentHarvestNegativeFull,
            sentBalancedStartPower,
            sentBalancedEndPower,
            sentHarvestStartPower,
            sentHarvestEndPower,
            sentCapacityMj,
            sentLicoSpeedThreshold,
            sentLicoSteeringThreshold,
            sentLicoLateralGThreshold,
            sentLicoHarvestPower,
            sentLicoBalancedPower,
            sentLicoAttackPower
        ));
    }

    private static int runController(Minecraft mc, OpenwheelCarEntity car, KeyboardController program, int keys) {
        int epoch = car.getRollbackEpoch();
        if (controllerCar != car || controllerProgram != program || controllerEpoch != epoch) {
            if (controllerProgram != program) controllerFault = false;
            controllerCar = car;
            controllerProgram = program;
            controllerEpoch = epoch;
            controller = program.newRunner();
        }
        if (controllerFault) return AssistProgram.constrain(keys, keys);
        int result = controller.step(car.getWheelAngularSpeedFl(), car.getWheelAngularSpeedFr(),
            car.getWheelAngularSpeedRl(), car.getWheelAngularSpeedRr(), car.getLocalChassisSlipAngle(), keys);
        if (result < 0) {
            controllerFault = true;
            mc.player.displayClientMessage(Component.translatable("assist.openwheelracing.fault"), false);
            result = keys;
        }
        return AssistProgram.constrain(result, keys);
    }

    private static void sendDriveInputIfNeeded(float keyboardThrottle, float keyboardBrake, float wheelThrottle, float wheelBrake,
            float steeringAngleRadians,
            KeyboardInputSettings keyboard, float tractionControlStrength, float tractionControlEnvelope,
            float absEnvelope, float brakingYawAdjustment, float neutralYawAdjustment,
            float throttleYawAdjustment, float stabilityAssistStrength, boolean keyboardSteeringSource, boolean throttleOverride) {
        boolean idle = keyboardThrottle == 0.0f && keyboardBrake == 0.0f
            && wheelThrottle == 0.0f && wheelBrake == 0.0f && Math.abs(steeringAngleRadians) < 1.0E-5f;
        if (idle && sentIdleDriveInput) {
            return;
        }
        sentIdleDriveInput = idle;
        OWRNetwork.sendToServer(new OWRNetwork.DriveInputMessage(++driveInputSequence,
            keyboardThrottle, keyboardBrake, wheelThrottle, wheelBrake, steeringAngleRadians,
            keyboard.lowSpeedSteeringRate, keyboard.highSpeedSteeringRate, keyboard.lowSpeedCenteringRate, keyboard.highSpeedCenteringRate,
            keyboard.lowSpeedSteeringGain, keyboard.highSpeedSteeringGain, keyboard.speedResponseCurve,
            tractionControlStrength, tractionControlEnvelope, absEnvelope,
            brakingYawAdjustment, neutralYawAdjustment, throttleYawAdjustment,
            stabilityAssistStrength, keyboardSteeringSource,
            Minecraft.getInstance().player.getVehicle() instanceof OpenwheelCarEntity car ? car.getRollbackEpoch() : 0, throttleOverride));
    }

    /** Poll the raw GLFW key state regardless of Minecraft conflict context. */
    private static boolean isDown(net.minecraft.client.KeyMapping mapping) {
        InputConstants.Key key = mapping.getKey();
        return isRawKeyDown(key.getValue());
    }

    private static boolean isRawKeyDown(int keyCode) {
        com.mojang.blaze3d.platform.Window win = Minecraft.getInstance().getWindow();
        return InputConstants.isKeyDown(win, keyCode);
    }
}
