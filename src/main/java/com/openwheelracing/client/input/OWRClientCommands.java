package com.openwheelracing.client.input;

import com.mojang.brigadier.CommandDispatcher;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

public final class OWRClientCommands {
    private static com.openwheelracing.content.entity.OpenwheelCarEntity handlingCaptureCar;
    private static OpenwheelCarEntity physicsCaptureCar;
    private OWRClientCommands() {
    }

    public static void register(RegisterClientCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("owrphysicslog")
            .then(Commands.literal("start").executes(context -> startPhysicsCapture(context.getSource())))
            .then(Commands.literal("stop").executes(context -> stopPhysicsCapture(context.getSource()))));
        dispatcher.register(Commands.literal("owrhandling")
            .then(Commands.literal("start").executes(context -> handlingCapture(context.getSource(), "start")))
            .then(Commands.literal("mark").executes(context -> handlingCapture(context.getSource(), "mark")))
            .then(Commands.literal("stop").executes(context -> handlingCapture(context.getSource(), "stop"))));
        dispatcher.register(Commands.literal("owrnet")
            .executes(context -> networkTest(context.getSource(), "status", 0))
            .then(Commands.literal("lag")
                .executes(context -> networkTest(context.getSource(), "lag", 6))
                .then(Commands.literal("off").executes(context -> networkTest(context.getSource(), "lag", 0)))
                .then(Commands.argument("ticks", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 40))
                    .executes(context -> networkTest(context.getSource(), "lag",
                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "ticks")))))
            .then(Commands.literal("auto-rewind")
                .then(Commands.literal("on").executes(context -> networkTest(context.getSource(), "auto", 1)))
                .then(Commands.literal("off").executes(context -> networkTest(context.getSource(), "auto", 0))))
            .then(Commands.literal("rewind-preview")
                .executes(context -> networkTest(context.getSource(), "preview", 0))));
        dispatcher.register(Commands.literal("owrgap")
            .executes(context -> setRaceGap(context.getSource(), !WheelInputSettings.get().raceGapToLeader))
            .then(Commands.literal("interval").executes(context -> setRaceGap(context.getSource(), false)))
            .then(Commands.literal("leader").executes(context -> setRaceGap(context.getSource(), true))));
        dispatcher.register(Commands.literal("owrmap")
            .executes(context -> setMap(context.getSource(), !com.openwheelracing.client.map.LiveMapClient.enabled()))
            .then(Commands.literal("on").executes(context -> setMap(context.getSource(), true)))
            .then(Commands.literal("off").executes(context -> setMap(context.getSource(), false)))
            .then(Commands.literal("screen").executes(context -> {
                setMap(context.getSource(), true);
                com.openwheelracing.client.map.LiveMapClient.requestScreen();
                return 1;
            })));
        dispatcher.register(Commands.literal("owrinput")
            .executes(context -> setMode(context.getSource(), WheelInputSettings.get().drivingMode.toggled()))
            .then(Commands.literal("toggle")
                .executes(context -> setMode(context.getSource(), WheelInputSettings.get().drivingMode.toggled())))
            .then(Commands.literal("assisted")
                .executes(context -> setMode(context.getSource(), KeyboardDrivingMode.ASSISTED_KEYBOARD)))
            .then(Commands.literal("direct")
                .executes(context -> setMode(context.getSource(), KeyboardDrivingMode.DIRECT_JOYSTICK)))
            .then(Commands.literal("custom")
                .then(Commands.literal("on").executes(context -> setCustomAssist(context.getSource(), true)))
                .then(Commands.literal("off").executes(context -> setCustomAssist(context.getSource(), false))))
            .then(Commands.literal("status")
                .executes(context -> showMode(context.getSource()))));
    }

    public static void tickHandlingCapture() {
        var mc = Minecraft.getInstance();
        if (physicsCaptureCar != null && (physicsCaptureCar.level() != mc.level || physicsCaptureCar.isRemoved())) {
            try {
                physicsCaptureCar.stopPhysicsTelemetry();
            } catch (java.io.IOException exception) {
                com.mojang.logging.LogUtils.getLogger().error("Unable to close local physics capture", exception);
            } finally {
                physicsCaptureCar = null;
            }
        }
        if (handlingCaptureCar != null && (handlingCaptureCar.level() != mc.level || handlingCaptureCar.isRemoved())) {
            try {
                var path = handlingCaptureCar.saveHandlingTrace(
                    mc.gameDirectory.toPath().resolve("logs").resolve("openwheelracing-handling"));
                if (mc.player != null) mc.player.displayClientMessage(
                    Component.translatable("command.openwheelracing.handling.saved", path.toString()), false);
            } catch (java.io.IOException | IllegalStateException exception) {
                com.mojang.logging.LogUtils.getLogger().error("Unable to save handling capture on vehicle/world removal", exception);
            } finally { handlingCaptureCar = null; }
        }
    }

    private static int startPhysicsCapture(CommandSourceStack source) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.getVehicle() instanceof OpenwheelCarEntity car)) {
            source.sendFailure(Component.translatable("command.openwheelracing.net.car_required"));
            return 0;
        }
        if (physicsCaptureCar != null && physicsCaptureCar.isPhysicsTelemetryActive()) {
            source.sendFailure(Component.translatable("command.openwheelracing.physics.already_active"));
            return 0;
        }
        try {
            var path = car.startClientPhysicsTelemetry(mc.gameDirectory.toPath().resolve("logs").resolve("openwheelracing-physics"));
            physicsCaptureCar = car;
            source.sendSuccess(() -> Component.translatable("command.openwheelracing.physics.started", path.toAbsolutePath()), false);
            return 1;
        } catch (java.io.IOException exception) {
            source.sendFailure(Component.translatable("command.openwheelracing.physics.failed", exception.getMessage()));
            return 0;
        }
    }

    private static int stopPhysicsCapture(CommandSourceStack source) {
        if (physicsCaptureCar == null || !physicsCaptureCar.isPhysicsTelemetryActive()) {
            source.sendFailure(Component.translatable("command.openwheelracing.physics.not_active"));
            return 0;
        }
        long samples = physicsCaptureCar.getPhysicsTelemetrySampleCount();
        try {
            var path = physicsCaptureCar.stopPhysicsTelemetry();
            source.sendSuccess(() -> Component.translatable("command.openwheelracing.physics.saved", samples, path.toAbsolutePath()), false);
            return 1;
        } catch (java.io.IOException exception) {
            source.sendFailure(Component.translatable("command.openwheelracing.physics.failed", exception.getMessage()));
            return 0;
        } finally {
            physicsCaptureCar = null;
        }
    }

    private static int handlingCapture(CommandSourceStack source, String action) {
        var mc = Minecraft.getInstance();
        try {
            if (action.equals("start")) {
                if (handlingCaptureCar != null) throw new IllegalStateException("A capture is already active");
                if (mc.player == null || !(mc.player.getVehicle() instanceof com.openwheelracing.content.entity.OpenwheelCarEntity car)) {
                    source.sendFailure(Component.translatable("command.openwheelracing.net.car_required"));
                    return 0;
                }
                car.startHandlingTrace();
                handlingCaptureCar = car;
                source.sendSuccess(() -> Component.translatable("command.openwheelracing.handling.started"), false);
            } else {
                if (handlingCaptureCar == null) throw new IllegalStateException("No handling capture is active");
                if (action.equals("mark")) {
                    handlingCaptureCar.markHandlingTrace();
                    source.sendSuccess(() -> Component.translatable("command.openwheelracing.handling.marked"), false);
                } else {
                    var path = handlingCaptureCar.saveHandlingTrace(
                        mc.gameDirectory.toPath().resolve("logs").resolve("openwheelracing-handling"));
                    handlingCaptureCar = null;
                    source.sendSuccess(() -> Component.translatable("command.openwheelracing.handling.saved", path.toString()), false);
                }
            }
            return 1;
        } catch (java.io.IOException | IllegalStateException exception) {
            source.sendFailure(Component.translatable("command.openwheelracing.handling.failed", exception.getMessage()));
            return 0;
        }
    }

    private static int networkTest(CommandSourceStack source, String action, int value) {
        var mc = Minecraft.getInstance();
        if (action.equals("lag") && !com.openwheelracing.client.debug.LocalVehicleNetworkTest.localSession()) {
            source.sendFailure(Component.translatable("command.openwheelracing.net.local_only"));
            return 0;
        }
        if (action.equals("lag")) com.openwheelracing.client.debug.LocalVehicleNetworkTest.setDelay(value);
        if (action.equals("auto")) com.openwheelracing.client.debug.LocalVehicleNetworkTest.setAutoRewind(value != 0);
        if (action.equals("preview")) {
            if (!(mc.player.getVehicle() instanceof com.openwheelracing.content.entity.OpenwheelCarEntity)) {
                source.sendFailure(Component.translatable("command.openwheelracing.net.car_required"));
                return 0;
            }
            com.openwheelracing.client.hud.RewindNotification.show(0.15, true);
        }
        source.sendSuccess(() -> Component.translatable("command.openwheelracing.net.status",
            com.openwheelracing.client.debug.LocalVehicleNetworkTest.delayTicks(),
            com.openwheelracing.client.debug.LocalVehicleNetworkTest.autoRewind()), false);
        return 1;
    }

    private static int setRaceGap(CommandSourceStack source, boolean leader) {
        WheelInputSettings.get().raceGapToLeader = leader;
        WheelInputSettings.save(Minecraft.getInstance());
        source.sendSuccess(() -> Component.translatable(leader ? "hud.openwheelracing.race.gap_leader" : "hud.openwheelracing.race.gap_interval"), false);
        return 1;
    }

    private static int setMap(CommandSourceStack source, boolean enabled) {
        com.openwheelracing.client.map.LiveMapClient.setEnabled(enabled);
        source.sendSuccess(() -> Component.translatable(enabled ? "map.openwheelracing.enabled" : "map.openwheelracing.disabled"), false);
        return 1;
    }

    private static int setMode(CommandSourceStack source, KeyboardDrivingMode mode) {
        WheelInputSettings settings = WheelInputSettings.get();
        settings.drivingMode = mode;
        WheelInputSettings.save(Minecraft.getInstance());
        return showMode(source);
    }

    private static int setCustomAssist(CommandSourceStack source, boolean enabled) {
        WheelInputSettings.get().customKeyboardAssist = enabled;
        WheelInputSettings.save(Minecraft.getInstance());
        source.sendSuccess(() -> Component.translatable(enabled
            ? "assist.openwheelracing.enable_next_login" : "assist.openwheelracing.disable_next_login"), false);
        return 1;
    }

    private static int showMode(CommandSourceStack source) {
        if (com.openwheelracing.client.debug.TechnicalClientState.customAssist() != null) {
            source.sendSuccess(() -> Component.translatable("assist.openwheelracing.active"), false);
            return 1;
        }
        KeyboardDrivingMode mode = WheelInputSettings.get().drivingMode;
        Component description = Component.translatable(mode == KeyboardDrivingMode.ASSISTED_KEYBOARD
            ? "command.openwheelracing.input_mode.assisted" : "command.openwheelracing.input_mode.direct");
        source.sendSuccess(() -> Component.translatable("command.openwheelracing.input_mode", description), false);
        return 1;
    }
}
