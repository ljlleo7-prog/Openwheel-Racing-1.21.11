package com.openwheelracing.content.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.openwheelracing.content.ai.BasicAiDriverIdentity;
import com.openwheelracing.content.ai.BasicAiFleetChunkTickets;
import com.openwheelracing.content.ai.BasicAiFleetManager;
import com.openwheelracing.content.ai.BasicAiStatus;
import com.openwheelracing.content.ai.BasicAiTrafficMode;
import com.openwheelracing.content.ai.OWRAiTrainingData;
import com.openwheelracing.content.car.CarLivery;
import com.openwheelracing.content.car.CarLiveryColors;
import com.openwheelracing.content.race.OWRRaceControlState;
import com.openwheelracing.content.race.RaceFlagMode;
import com.openwheelracing.content.race.RaceSignal;
import com.openwheelracing.content.race.OWRGrandPrixRegistry;
import com.openwheelracing.content.race.OWRLapRecords;
import com.openwheelracing.content.race.BoPProfileState;
import com.openwheelracing.content.race.session.RaceSessionState;
import com.openwheelracing.content.race.session.RaceSessionSuspensionReason;
import com.openwheelracing.content.race.timing.LiveRaceTimingService;
import com.openwheelracing.content.race.weekend.GrandPrixWeekend;
import com.openwheelracing.content.race.weekend.GrandPrixWeekendService;
import com.openwheelracing.network.OWRNetwork;
import com.openwheelracing.content.track.TrackDefinition;
import com.openwheelracing.content.track.TrackDefinitionsData;
import com.openwheelracing.content.track.TrackGeometry;
import com.openwheelracing.content.track.TrackStewardingGeometryBuilder;
import com.openwheelracing.content.track.survey.SurveyRoute;
import com.openwheelracing.content.track.survey.SurveyRouteRuntime;
import com.openwheelracing.content.track.survey.TrackSurveyData;
import com.openwheelracing.content.track.survey.SurveySectorLayout;
import com.openwheelracing.content.track.survey.PitLaneSurveyData;
import com.openwheelracing.content.track.survey.PitLaneSurveyRuntime;
import com.openwheelracing.content.entity.OpenwheelCarEntity;
import com.openwheelracing.content.entity.VehiclePhysicsPreset;
import com.openwheelracing.content.entity.VehiclePhysicsPresetState;
import com.openwheelracing.registry.OWREntities;
import net.minecraft.world.entity.Entity;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;

public final class OWRCommands {
    private OWRCommands() {
    }

    public static void register(RegisterCommandsEvent event) {
        register(event.getDispatcher());
        com.openwheelracing.content.weather.WeatherCommands.register(event.getDispatcher());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("owrnetstatus").executes(context -> {
            var player = context.getSource().getPlayerOrException();
            if (!(player.getVehicle() instanceof OpenwheelCarEntity car)) {
                context.getSource().sendFailure(Component.translatable("command.openwheelracing.car_required"));
                return 0;
            }
            context.getSource().sendSuccess(() -> Component.translatable("command.openwheelracing.net_diagnostics", car.rollbackDiagnostics()), false);
            return 1;
        }));
        dispatcher.register(physicsPresetCommand("owrphysics")
            .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_MODERATOR)));
        dispatcher.register(Commands.literal("owr")
            .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_MODERATOR))
            .then(Commands.literal("regulation")
                .then(Commands.literal("wheel")
                    .then(Commands.literal("allow")
                        .executes(context -> setWheelInputAllowed(context, true)))
                    .then(Commands.literal("forbid")
                        .executes(context -> setWheelInputAllowed(context, false)))
                    .then(Commands.literal("status")
                        .executes(OWRCommands::showWheelInputStatus))))
            .then(physicsPresetCommand("physics"))
            .then(Commands.literal("bop")
                .then(Commands.literal("set")
                    .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("weight", IntegerArgumentType.integer(BoPProfileState.MIN_WEIGHT_PERCENT, BoPProfileState.MAX_WEIGHT_PERCENT))
                            .then(Commands.argument("power", IntegerArgumentType.integer(BoPProfileState.MIN_POWER_PERCENT, BoPProfileState.MAX_POWER_PERCENT))
                                .executes(OWRCommands::setBoP)))))
                .then(Commands.literal("status")
                    .then(Commands.argument("player", EntityArgument.player()).executes(OWRCommands::showBoP))))
            .then(Commands.literal("race")
                .then(Commands.literal("timing")
                    .then(Commands.literal("resume").executes(OWRCommands::resumeRaceTiming))
                    .then(Commands.literal("stop").executes(OWRCommands::stopRaceTiming))
                    .then(Commands.literal("status").executes(OWRCommands::showRaceTimingStatus))))
            .then(Commands.literal("physicslog")
                .then(Commands.literal("start").executes(OWRCommands::startPhysicsLog))
                .then(Commands.literal("export").executes(OWRCommands::exportPhysicsLog))
                .then(Commands.literal("stop").executes(OWRCommands::stopPhysicsLog))
                .then(Commands.literal("status").executes(OWRCommands::showPhysicsLogStatus)))
            .then(Commands.literal("gp")
                .then(Commands.literal("create")
                    .then(Commands.argument("gp", StringArgumentType.string()).executes(OWRCommands::createGrandPrixWeekend)))
                .then(Commands.literal("delete")
                    .then(Commands.argument("gp", StringArgumentType.string()).executes(OWRCommands::deleteGrandPrixWeekend)))
                .then(Commands.literal("add")
                    .then(Commands.argument("gp", StringArgumentType.string())
                        .then(Commands.argument("type", StringArgumentType.word())
                            .then(Commands.argument("format", StringArgumentType.word())
                                .then(Commands.argument("name", StringArgumentType.string())
                                    .then(Commands.argument("durationSeconds", IntegerArgumentType.integer(0, 86_400))
                                        .then(Commands.argument("lapLimit", IntegerArgumentType.integer(0, 10_000))
                                            .then(Commands.argument("countdownSeconds", IntegerArgumentType.integer(0, 600))
                                                .then(Commands.argument("graceSeconds", IntegerArgumentType.integer(0, 3600))
                                                    .then(Commands.argument("worldTime", IntegerArgumentType.integer(0, 23_999))
                                                        .then(Commands.argument("gridSource", StringArgumentType.word())
                                                            .executes(OWRCommands::addGrandPrixSession))))))))))))
                .then(Commands.literal("remove")
                    .then(Commands.argument("gp", StringArgumentType.string())
                        .then(Commands.argument("index", IntegerArgumentType.integer(1)).executes(OWRCommands::removeGrandPrixSession))))
                .then(Commands.literal("move")
                    .then(Commands.argument("gp", StringArgumentType.string())
                        .then(Commands.argument("from", IntegerArgumentType.integer(1))
                            .then(Commands.argument("to", IntegerArgumentType.integer(1)).executes(OWRCommands::moveGrandPrixSession)))))
                .then(Commands.literal("open")
                    .then(Commands.argument("gp", StringArgumentType.string()).executes(OWRCommands::openGrandPrixWeekend)))
                .then(Commands.literal("grid")
                    .then(Commands.argument("gp", StringArgumentType.string())
                        .then(Commands.argument("codes", StringArgumentType.greedyString()).executes(OWRCommands::setGrandPrixGrid))))
                .then(Commands.literal("control")
                    .then(Commands.argument("gp", StringArgumentType.string())
                        .then(Commands.argument("action", StringArgumentType.word()).executes(OWRCommands::controlGrandPrixWeekend)
                            .then(Commands.argument("restartGraceSeconds", IntegerArgumentType.integer(0, 3600))
                                .executes(OWRCommands::controlGrandPrixWeekend)))))
                .then(Commands.literal("status")
                    .then(Commands.argument("gp", StringArgumentType.string()).executes(OWRCommands::showGrandPrixStatus)))
                .then(Commands.literal("register")
                    .then(Commands.argument("gp", StringArgumentType.string())
                        .then(Commands.argument("player", EntityArgument.player())
                            .then(Commands.argument("code", StringArgumentType.word())
                                .executes(OWRCommands::registerGrandPrixEntry)))))
                .then(Commands.literal("register_saved")
                    .then(Commands.argument("gp", StringArgumentType.string())
                        .then(Commands.argument("driver", StringArgumentType.string())
                            .then(Commands.argument("code", StringArgumentType.string())
                                .executes(OWRCommands::registerSavedGrandPrixEntry)))))
                .then(Commands.literal("register_ai")
                    .then(Commands.argument("gp", StringArgumentType.string())
                        .then(Commands.argument("driver", StringArgumentType.string())
                            .then(Commands.argument("code", StringArgumentType.word())
                                .executes(OWRCommands::registerGrandPrixAiEntry)))))
                .then(Commands.literal("unregister_ai")
                    .then(Commands.argument("gp", StringArgumentType.string())
                        .then(Commands.argument("driver", StringArgumentType.string())
                            .executes(OWRCommands::unregisterGrandPrixAiEntry))))
                .then(Commands.literal("unregister")
                    .then(Commands.argument("gp", StringArgumentType.string())
                        .then(Commands.argument("player", EntityArgument.player())
                            .executes(OWRCommands::unregisterGrandPrixEntry))))
                .then(Commands.literal("list")
                    .executes(OWRCommands::listGrandPrixWeekends)
                    .then(Commands.argument("gp", StringArgumentType.string())
                        .executes(OWRCommands::listGrandPrixEntries))))
            .then(Commands.literal("ai")
                .then(Commands.literal("fleet")
                    .then(Commands.literal("spawn")
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 24))
                            .executes(OWRCommands::spawnAiFleet)))
                    .then(Commands.literal("start").executes(OWRCommands::startAiFleet))
                    .then(Commands.literal("stop").executes(OWRCommands::stopAiFleet))
                    .then(Commands.literal("despawn").executes(OWRCommands::despawnAiFleet))
                    .then(Commands.literal("mode")
                        .then(Commands.argument("mode", StringArgumentType.word()).executes(OWRCommands::setAiFleetMode)))
                    .then(Commands.literal("calibration")
                        .then(Commands.literal("status").executes(OWRCommands::showAiCalibrationStatus))
                        .then(Commands.literal("step")
                            .then(Commands.argument("percent", DoubleArgumentType.doubleArg(0.0, 10.0))
                                .executes(OWRCommands::setAiCalibrationStep)))
                        .then(Commands.literal("random")
                            .then(Commands.literal("on").executes(context -> setAiCalibrationRandom(context, true)))
                            .then(Commands.literal("off").executes(context -> setAiCalibrationRandom(context, false))))
                        .then(Commands.literal("reset").executes(OWRCommands::resetAiCalibration)))
                    .then(Commands.literal("line")
                        .then(Commands.literal("planned").executes(context -> showAiLine(context, "planned")))
                        .then(Commands.literal("current").executes(context -> showAiLine(context, "current")))
                        .then(Commands.literal("player").executes(context -> showAiLine(context, "player")))
                        .then(Commands.literal("hide").executes(OWRCommands::hideAiLine)))
                    .then(Commands.literal("status").executes(OWRCommands::showAiFleetStatus))))
            .then(Commands.literal("steward")
                .then(stewardFlags())
                .then(surveyBreakCommands("sector", true))
                .then(surveyBreakCommands("minisector", false))
                .then(Commands.literal("list")
                    .executes(OWRCommands::listTracks))
                .then(Commands.literal("active")
                    .executes(OWRCommands::showActiveTrack))
                .then(Commands.literal("create")
                    .then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(OWRCommands::createTrack)))
                .then(Commands.literal("select")
                    .then(Commands.argument("trackId", StringArgumentType.word())
                        .executes(OWRCommands::selectTrack)))
                .then(Commands.literal("remove")
                    .then(Commands.argument("trackId", StringArgumentType.word())
                        .executes(OWRCommands::removeTrack)))
                .then(Commands.literal("survey")
                    .then(Commands.literal("start").executes(OWRCommands::startSurvey))
                    .then(Commands.literal("finish").executes(OWRCommands::finishSurvey))
                    .then(Commands.literal("cancel").executes(OWRCommands::cancelSurvey))
                    .then(Commands.literal("status").executes(OWRCommands::showSurveyStatus))
                    .then(Commands.literal("clear").executes(OWRCommands::clearSurvey))
                    .then(Commands.literal("show").executes(OWRCommands::showSurvey))
                    .then(Commands.literal("hide").executes(OWRCommands::hideSurvey)))
                .then(Commands.literal("pit-lane")
                    .then(Commands.literal("entry-here")
                        .executes(context -> setPitLimitHere(context, TrackDefinition.StewardLineType.PIT_LIMIT_START, 8))
                        .then(Commands.argument("width", IntegerArgumentType.integer(1, 64))
                            .executes(context -> setPitLimitHere(context, TrackDefinition.StewardLineType.PIT_LIMIT_START, IntegerArgumentType.getInteger(context, "width")))))
                    .then(Commands.literal("exit-here")
                        .executes(context -> setPitLimitHere(context, TrackDefinition.StewardLineType.PIT_LIMIT_END, 8))
                        .then(Commands.argument("width", IntegerArgumentType.integer(1, 64))
                            .executes(context -> setPitLimitHere(context, TrackDefinition.StewardLineType.PIT_LIMIT_END, IntegerArgumentType.getInteger(context, "width")))))
                    .then(Commands.literal("survey")
                        .then(Commands.literal("start").executes(OWRCommands::startPitLaneSurvey))
                        .then(Commands.literal("finish").executes(OWRCommands::finishPitLaneSurvey))
                        .then(Commands.literal("cancel").executes(OWRCommands::cancelPitLaneSurvey))
                        .then(Commands.literal("status").executes(OWRCommands::showPitLaneSurveyStatus))
                        .then(Commands.literal("clear").executes(OWRCommands::clearPitLaneSurvey))))
                .then(Commands.literal("centerline")
                    .then(Commands.literal("add-here")
                        .executes(context -> addCenterlinePoint(context, 8))
                        .then(Commands.argument("width", IntegerArgumentType.integer(1, 64))
                            .executes(context -> addCenterlinePoint(context, IntegerArgumentType.getInteger(context, "width")))))
                    .then(Commands.literal("clear")
                        .executes(OWRCommands::clearCenterline))
                    .then(Commands.literal("finish")
                        .executes(OWRCommands::finishCenterline)))
                .then(Commands.literal("start-finish")
                    .then(Commands.literal("set-here")
                        .executes(context -> setStartFinishHere(context, 8))
                        .then(Commands.argument("width", IntegerArgumentType.integer(1, 64))
                            .executes(context -> setStartFinishHere(context, IntegerArgumentType.getInteger(context, "width"))))))
                .then(Commands.literal("checkpoint")
                    .then(Commands.literal("add-here")
                        .executes(context -> addCheckpointHere(context, 8))
                        .then(Commands.argument("width", IntegerArgumentType.integer(1, 64))
                            .executes(context -> addCheckpointHere(context, IntegerArgumentType.getInteger(context, "width")))))
                    .then(Commands.literal("clear")
                        .executes(OWRCommands::clearCheckpoints)))
                .then(Commands.literal("grid")
                    .then(Commands.literal("add-here")
                        .executes(OWRCommands::addGridSlotHere)
                        .then(Commands.argument("index", IntegerArgumentType.integer(1, 64))
                            .executes(context -> addGridSlotHere(context, IntegerArgumentType.getInteger(context, "index")))))
                    .then(Commands.literal("clear")
                        .executes(OWRCommands::clearGridSlots)))
                .then(Commands.literal("boundary")
                    .then(Commands.literal("left-here")
                        .executes(context -> addBoundaryHere(context, TrackDefinition.BoundarySide.LEFT)))
                    .then(Commands.literal("right-here")
                        .executes(context -> addBoundaryHere(context, TrackDefinition.BoundarySide.RIGHT)))
                    .then(Commands.literal("clear")
                        .executes(OWRCommands::clearBoundaries)))
                .then(Commands.literal("line")
                    .then(Commands.literal("set")
                        .then(Commands.argument("x1", DoubleArgumentType.doubleArg())
                            .then(Commands.argument("y1", DoubleArgumentType.doubleArg())
                                .then(Commands.argument("z1", DoubleArgumentType.doubleArg())
                                    .then(Commands.argument("x2", DoubleArgumentType.doubleArg())
                                        .then(Commands.argument("y2", DoubleArgumentType.doubleArg())
                                            .then(Commands.argument("z2", DoubleArgumentType.doubleArg())
                                                .then(Commands.argument("type", StringArgumentType.word())
                                                    .then(Commands.argument("index", IntegerArgumentType.integer(1))
                                                        .executes(OWRCommands::setStewardLine))))))))))
                    .then(Commands.literal("add-here")
                        .then(Commands.argument("type", StringArgumentType.word())
                            .then(Commands.argument("index", IntegerArgumentType.integer(1))
                                .executes(context -> addStewardLineHere(context, 8))
                                .then(Commands.argument("width", IntegerArgumentType.integer(1, 64))
                                    .executes(context -> addStewardLineHere(context, IntegerArgumentType.getInteger(context, "width")))))))
                    .then(Commands.literal("list")
                        .executes(OWRCommands::listStewardLines))
                    .then(Commands.literal("remove")
                        .then(Commands.argument("type", StringArgumentType.word())
                            .then(Commands.argument("index", IntegerArgumentType.integer(1))
                                .executes(OWRCommands::removeStewardLine))))
                    .then(Commands.literal("clear")
                        .executes(OWRCommands::clearStewardLines))
                    .then(Commands.literal("show")
                        .executes(context -> setStewardLineVisibility(context, true)))
                    .then(Commands.literal("hide")
                        .executes(context -> setStewardLineVisibility(context, false))))
                .then(Commands.literal("ai")
                    .then(Commands.literal("generate")
                        .executes(OWRCommands::generateAiLine)))));
    }

    private static int setBoP(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(context, "player");
        int weight = IntegerArgumentType.getInteger(context, "weight");
        int power = IntegerArgumentType.getInteger(context, "power");
        BoPProfileState.get((ServerLevel) target.level()).set(target.getUUID(), weight, power);
        if (target.getVehicle() instanceof OpenwheelCarEntity car) car.applyBoP(weight, power);
        send(context, Component.translatable("command.openwheelracing.bop.adjusted", target.getScoreboardName(), signed(weight), signed(power)));
        return 1;
    }

    private static int showBoP(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(context, "player");
        BoPProfileState.ProfileValues profile = BoPProfileState.get((ServerLevel) target.level()).get(target.getUUID());
        send(context, Component.translatable("command.openwheelracing.bop.status", target.getScoreboardName(), signed(profile.weightPercent()), signed(profile.powerPercent())));
        return 1;
    }

    private static String signed(int value) { return value >= 0 ? "+" + value : Integer.toString(value); }

    private static LiteralArgumentBuilder<CommandSourceStack> surveyBreakCommands(String name, boolean sector) {
        int max = sector ? 3 : SurveySectorLayout.MAX_MINISECTORS;
        return Commands.literal(name)
            .then(Commands.literal("get")
                .executes(context -> surveyBreak(context, sector, 0, null))
                .then(Commands.argument("index", IntegerArgumentType.integer(1, max))
                    .executes(context -> surveyBreak(context, sector, IntegerArgumentType.getInteger(context, "index"), null))))
            .then(Commands.literal("set")
                .then(Commands.argument("index", IntegerArgumentType.integer(1, max))
                    .then(Commands.argument("distance", DoubleArgumentType.doubleArg(0))
                        .executes(context -> surveyBreak(context, sector, IntegerArgumentType.getInteger(context, "index"),
                            DoubleArgumentType.getDouble(context, "distance"))))));
    }

    private static int surveyBreak(CommandContext<CommandSourceStack> context, boolean sector, int index, Double distance) {
        ServerLevel level = context.getSource().getLevel();
        TrackDefinition track = trackData(context).activeTrack(dimensionId(context)).orElse(null);
        if (track == null) {
            send(context, Component.translatable("command.openwheelracing.steward.select_track_first"));
            return 0;
        }
        TrackSurveyData surveys = TrackSurveyData.get(level);
        SurveySectorLayout layout = surveys.timingLayout(level, track).orElse(null);
        if (layout == null) {
            send(context, Component.translatable("command.openwheelracing.steward.sector_layout_pending"));
            return 0;
        }
        int count = sector ? 3 : layout.minisectorCount();
        if (index > count) {
            send(context, Component.translatable("command.openwheelracing.steward.end_boundary_range", count));
            return 0;
        }
        if (distance != null) {
            try {
                layout = sector ? layout.withSectorEnd(index, distance) : layout.withMinisectorEnd(index, distance);
                surveys.setTimingLayout(track.trackId(), layout);
            } catch (IllegalArgumentException exception) {
                send(context, Component.translatable("command.openwheelracing.steward.invalid_boundary"));
                return 0;
            }
        }
        if (index == 0 && !sector) {
            send(context, Component.translatable("command.openwheelracing.steward.minisector_summary", count,
                String.format(java.util.Locale.ROOT, "%.3f", layout.length())));
            return count;
        }
        int first = index == 0 ? 1 : index;
        int last = index == 0 ? count : index;
        for (int current = first; current <= last; current++) {
            int end = sector ? layout.sectorEnd(current) : current;
            double endDistance = layout.minisectorEnd(end);
            send(context, Component.translatable("command.openwheelracing.steward.boundary_summary",
                Component.translatable(sector ? "command.openwheelracing.steward.sector" : "command.openwheelracing.steward.minisector"),
                current, String.format(java.util.Locale.ROOT, "%.3f", endDistance), end,
                end == layout.minisectorCount() ? Component.translatable("command.openwheelracing.steward.finish_marker") : Component.empty()));
        }
        return last - first + 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> stewardFlags() {
        var flag = Commands.literal("flag");
        for (RaceFlagMode mode : RaceFlagMode.values()) {
            flag.then(Commands.literal(mode.key()).executes(context -> setStewardFlag(context, mode)));
        }
        flag.then(Commands.literal("sc").executes(context -> setStewardFlag(context, RaceFlagMode.SAFETY_CAR)));
        flag.then(Commands.literal("vsc").executes(context -> setStewardFlag(context, RaceFlagMode.VIRTUAL_SAFETY_CAR)));
        flag.then(Commands.literal("chequered").executes(context -> setStewardFlag(context, RaceFlagMode.CHECKERED)));
        flag.then(Commands.literal("auto_checkered")
            .executes(context -> {
                send(context, Component.translatable("command.openwheelracing.auto_checkered", Component.translatable(OWRRaceControlState.get(context.getSource().getLevel()).isAutoCheckered() ? "options.on" : "options.off")));
                return 1;
            })
            .then(Commands.literal("on").executes(context -> setAutoCheckered(context, true)))
            .then(Commands.literal("off").executes(context -> setAutoCheckered(context, false))));
        for (RaceSignal signal : List.of(RaceSignal.BLUE, RaceSignal.WARNING, RaceSignal.OFF)) {
            String name = signal == RaceSignal.OFF ? "clear" : signal.key();
            flag.then(Commands.literal(name).then(Commands.argument("player", EntityArgument.player())
                .executes(context -> {
                    ServerPlayer target = EntityArgument.getPlayer(context, "player");
                    OWRRaceControlState.get(target.level()).setDriverSignal(target.getUUID(), signal);
                    OWRNetwork.sendRaceFlag(target, target.level(), false);
            send(context, Component.translatable("command.openwheelracing.driver_flag", name, target.getScoreboardName()));
                    return 1;
                })));
        }
        return flag;
    }

    private static int setAutoCheckered(CommandContext<CommandSourceStack> context, boolean enabled) {
        ServerLevel level = context.getSource().getLevel();
        OWRRaceControlState.get(level).setAutoCheckered(enabled);
        com.openwheelracing.content.race.RaceAutoFlagService.updateCheckered(level);
        send(context, Component.translatable("command.openwheelracing.auto_checkered", Component.translatable(enabled ? "options.on" : "options.off")));
        return 1;
    }

    private static int setStewardFlag(CommandContext<CommandSourceStack> context, RaceFlagMode mode) {
        ServerLevel level = context.getSource().getLevel();
        OWRRaceControlState state = OWRRaceControlState.get(level);
        state.clearSectorSignals();
        state.setGlobalFlag(mode);
        OWRNetwork.broadcastRaceFlag(level, state.getGlobalFlag(), true);
        send(context, Component.translatable("command.openwheelracing.circuit_flag", Component.translatable(mode.key())));
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> physicsPresetCommand(String name) {
        return Commands.literal(name)
            .executes(OWRCommands::showVehiclePhysicsPreset)
            .then(Commands.literal("preset")
                .then(Commands.literal("classic")
                    .executes(context -> setVehiclePhysicsPreset(context, VehiclePhysicsPreset.CLASSIC)))
                .then(Commands.literal("dynamic")
                    .executes(context -> setVehiclePhysicsPreset(context, VehiclePhysicsPreset.DYNAMIC)))
                .then(Commands.literal("era")
                    .executes(context -> setVehiclePhysicsPreset(context, VehiclePhysicsPreset.ERA)))
                .then(Commands.literal("status")
                    .executes(OWRCommands::showVehiclePhysicsPreset)));
    }

    private static int setVehiclePhysicsPreset(CommandContext<CommandSourceStack> context,
                                               VehiclePhysicsPreset preset) {
        VehiclePhysicsPresetState state = VehiclePhysicsPresetState.get(context.getSource().getServer());
        boolean changed = state.setPreset(preset);
        OWRNetwork.broadcastVehiclePhysicsPreset(context.getSource().getServer());
        context.getSource().sendSuccess(() -> Component.translatable(
            changed ? "command.openwheelracing.physics_preset.applied" : "command.openwheelracing.physics_preset.already_active",
            Component.translatable("command.openwheelracing.physics_preset." + preset.name().toLowerCase(java.util.Locale.ROOT))), true);
        return 1;
    }

    private static int showVehiclePhysicsPreset(CommandContext<CommandSourceStack> context) {
        VehiclePhysicsPreset preset = VehiclePhysicsPresetState.get(context.getSource().getServer()).preset();
        send(context, Component.translatable("command.openwheelracing.physics_preset.current",
            Component.translatable("command.openwheelracing.physics_preset." + preset.name().toLowerCase(java.util.Locale.ROOT))));
        return 1;
    }

    private static int startPhysicsLog(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        OpenwheelCarEntity car = drivenCar(context);
        try {
            Path path = car.startPhysicsTelemetry();
            send(context, Component.translatable("command.openwheelracing.physics.started", path.toAbsolutePath()));
            return 1;
        } catch (IOException exception) {
            send(context, Component.translatable("command.openwheelracing.physics.failed"));
            return 0;
        }
    }

    private static int exportPhysicsLog(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        OpenwheelCarEntity car = drivenCar(context);
        try {
            Path path = car.flushPhysicsTelemetry();
            send(context, Component.translatable("command.openwheelracing.physics.exported", car.getPhysicsTelemetrySampleCount(), path.toAbsolutePath()));
            return 1;
        } catch (IOException exception) {
            send(context, Component.translatable("command.openwheelracing.physics.export_failed"));
            return 0;
        }
    }

    private static int stopPhysicsLog(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        OpenwheelCarEntity car = drivenCar(context);
        long samples = car.getPhysicsTelemetrySampleCount();
        try {
            Path path = car.stopPhysicsTelemetry();
            if (path == null) {
            send(context, Component.translatable("command.openwheelracing.physics.not_active_for_car"));
                return 0;
            }
            send(context, Component.translatable("command.openwheelracing.physics.stopped", samples, path.toAbsolutePath()));
            return 1;
        } catch (IOException exception) {
            send(context, Component.translatable("command.openwheelracing.physics.stop_failed"));
            return 0;
        }
    }

    private static int showPhysicsLogStatus(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        OpenwheelCarEntity car = drivenCar(context);
        send(context, Component.translatable(car.isPhysicsTelemetryActive()
            ? "command.openwheelracing.physics.active" : "command.openwheelracing.physics.not_active_for_car",
            car.getPhysicsTelemetrySampleCount()));
        return car.isPhysicsTelemetryActive() ? 1 : 0;
    }

    private static OpenwheelCarEntity drivenCar(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (player.getVehicle() instanceof OpenwheelCarEntity car) {
            return car;
        }
        throw EntityArgument.NO_ENTITIES_FOUND.create();
    }

    private static int createGrandPrixWeekend(CommandContext<CommandSourceStack> context) {
        try {
            String gpName = StringArgumentType.getString(context, "gp");
            TrackDefinition track = activeOrDefaultTrack(context);
            OWRGrandPrixRegistry registry = OWRGrandPrixRegistry.get(context.getSource().getServer());
            GrandPrixWeekend weekend = registry.createWeekend(gpName, track.trackId(), dimensionId(context),
                context.getSource().getLevel().getGameTime(), actorId(context), actorName(context));
            send(context, Component.translatable("command.openwheelracing.gp.created_draft", weekend.name(), track.name()));
            return 1;
        } catch (IllegalArgumentException | IllegalStateException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.create_refused"));
            return 0;
        }
    }

    private static int deleteGrandPrixWeekend(CommandContext<CommandSourceStack> context) {
        try {
            String gpName = StringArgumentType.getString(context, "gp");
            boolean deleted = OWRGrandPrixRegistry.get(context.getSource().getServer()).deleteWeekend(gpName);
            send(context, Component.translatable(deleted ? "command.openwheelracing.gp.deleted" : "command.openwheelracing.gp.unknown", gpName));
            return deleted ? 1 : 0;
        } catch (IllegalArgumentException | IllegalStateException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.delete_refused"));
            return 0;
        }
    }

    private static int addGrandPrixSession(CommandContext<CommandSourceStack> context) {
        OWRGrandPrixRegistry registry = OWRGrandPrixRegistry.get(context.getSource().getServer());
        try {
            String gpName = StringArgumentType.getString(context, "gp");
            GrandPrixWeekend.SessionType type = parseEnum(GrandPrixWeekend.SessionType.class,
                StringArgumentType.getString(context, "type"), "session type");
            GrandPrixWeekend.SessionFormat format = parseSessionFormat(type,
                StringArgumentType.getString(context, "format"));
            GrandPrixWeekend.GridSource gridSource = parseGridSource(StringArgumentType.getString(context, "gridSource"));
            GrandPrixWeekend.SessionConfig config = new GrandPrixWeekend.SessionConfig(
                registry.allocateSessionId(), StringArgumentType.getString(context, "name"), type, format,
                secondsToTicks(IntegerArgumentType.getInteger(context, "durationSeconds")),
                IntegerArgumentType.getInteger(context, "lapLimit"),
                secondsToTicks(IntegerArgumentType.getInteger(context, "countdownSeconds")),
                secondsToTicks(IntegerArgumentType.getInteger(context, "graceSeconds")),
                IntegerArgumentType.getInteger(context, "worldTime"), gridSource);
            registry.updateWeekend(gpName, weekend -> weekend.addSession(config, context.getSource().getLevel().getGameTime(),
                actorId(context), actorName(context)));
            send(context, Component.translatable("command.openwheelracing.gp.session_added", config.name(),
                Component.translatable("command.openwheelracing.gp.type." + type.name().toLowerCase(java.util.Locale.ROOT)),
                Component.translatable("command.openwheelracing.gp.format." + format.name().toLowerCase(java.util.Locale.ROOT)), gpName));
            return 1;
        } catch (IllegalArgumentException | IllegalStateException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.session_add_refused"));
            return 0;
        }
    }

    private static int removeGrandPrixSession(CommandContext<CommandSourceStack> context) {
        try {
            String gpName = StringArgumentType.getString(context, "gp");
            int index = IntegerArgumentType.getInteger(context, "index") - 1;
            OWRGrandPrixRegistry.get(context.getSource().getServer()).updateWeekend(gpName,
                weekend -> weekend.removeSession(index, context.getSource().getLevel().getGameTime(), actorId(context), actorName(context)));
            send(context, Component.translatable("command.openwheelracing.gp.session_removed", index + 1, gpName));
            return 1;
        } catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.session_remove_refused"));
            return 0;
        }
    }

    private static int moveGrandPrixSession(CommandContext<CommandSourceStack> context) {
        try {
            String gpName = StringArgumentType.getString(context, "gp");
            int from = IntegerArgumentType.getInteger(context, "from") - 1;
            int to = IntegerArgumentType.getInteger(context, "to") - 1;
            OWRGrandPrixRegistry.get(context.getSource().getServer()).updateWeekend(gpName,
                weekend -> weekend.moveSession(from, to, context.getSource().getLevel().getGameTime(), actorId(context), actorName(context)));
            send(context, Component.translatable("command.openwheelracing.gp.session_moved", from + 1, to + 1, gpName));
            return 1;
        } catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.session_move_refused"));
            return 0;
        }
    }

    private static int openGrandPrixWeekend(CommandContext<CommandSourceStack> context) {
        try {
            String gpName = StringArgumentType.getString(context, "gp");
            OWRGrandPrixRegistry registry = OWRGrandPrixRegistry.get(context.getSource().getServer());
            GrandPrixWeekend weekend = registry.weekend(gpName)
                .orElseThrow(() -> new IllegalArgumentException("Unknown GP weekend"));
            requireWeekendDimension(context, weekend);
            boolean anotherOpen = registry.weekends().stream().anyMatch(other -> other != weekend
                && other.state() == GrandPrixWeekend.EventState.OPEN
                && other.dimensionId().equals(weekend.dimensionId()));
            if (anotherOpen) {
                throw new IllegalStateException("Another GP weekend is already open in this dimension");
            }
            validateWeekendTrack(context, weekend, weekend.sessions(context.getSource().getLevel().getGameTime()).stream()
                .anyMatch(session -> session.config().type().usesGrid()));
            registry.updateWeekend(gpName,
                value -> value.open(context.getSource().getLevel().getGameTime(), actorId(context), actorName(context)));
            send(context, Component.translatable("command.openwheelracing.gp.opened", gpName));
            return 1;
        } catch (IllegalArgumentException | IllegalStateException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.open_refused"));
            return 0;
        }
    }

    private static int controlGrandPrixWeekend(CommandContext<CommandSourceStack> context) {
        String gpName = StringArgumentType.getString(context, "gp");
        String action = StringArgumentType.getString(context, "action").toLowerCase(java.util.Locale.ROOT);
        OWRGrandPrixRegistry registry = OWRGrandPrixRegistry.get(context.getSource().getServer());
        GrandPrixWeekend weekend;
        try {
            weekend = registry.weekend(gpName).orElseThrow(() -> new IllegalArgumentException("Unknown GP weekend"));
            requireWeekendDimension(context, weekend);
            long tick = context.getSource().getLevel().getGameTime();
            UUID actor = actorId(context);
            String actorName = actorName(context);
            switch (action) {
                case "advance" -> {
                    registry.updateWeekend(gpName, value -> value.advance(tick, actor, actorName));
                    LiveRaceTimingService.clearWeekendContext(context.getSource().getLevel());
                }
                case "stage" -> {
                    validateWeekendTrack(context, weekend, true);
                    GrandPrixWeekend.SessionView session = weekend.activeSession(tick)
                        .orElseThrow(() -> new IllegalStateException("The weekend has no active session"));
                    if (session.grid().isEmpty()) {
                        List<UUID> order = weekend.suggestedGridOrder();
                        if (order.isEmpty()) {
                            throw new IllegalStateException("Set the manual grid with /owr gp grid first");
                        }
                        registry.updateWeekend(gpName, value -> value.materializeGrid(order, tick, actor, actorName));
                    }
                    registry.updateWeekend(gpName, value -> value.stage(tick, actor, actorName));
                    GrandPrixWeekendService.stageGridCars(context.getSource().getLevel(), weekend);
                    GrandPrixWeekendService.resetCarTiming(context.getSource().getLevel());
                    LiveRaceTimingService.stop(context.getSource().getLevel(), "STAGING");
                    OWRRaceControlState.get(context.getSource().getLevel()).setStartPhase(0);
                }
                case "countdown" -> {
                    GrandPrixWeekend.SessionView session = weekend.activeSession(tick).orElseThrow();
                    if (session.state() == RaceSessionState.STAGING) {
                        validateWeekendTrack(context, weekend, true);
                        LiveRaceTimingService.StartResult timing = GrandPrixWeekendService.startTiming(
                            context.getSource().getLevel(), weekend, session, true);
                        if (!timing.started()) throw new IllegalStateException(timing.message());
                    }
                    registry.updateWeekend(gpName, value -> value.countdown(tick, actor, actorName));
                    OWRRaceControlState.get(context.getSource().getLevel()).setStartPhase(
                        session.state() == RaceSessionState.STAGING
                            ? com.openwheelracing.content.race.weekend.FormationLapProcedure.redLightCount(session.config().countdownTicks()) : 1);
                }
                case "start" -> startGrandPrixSession(context, registry, weekend, gpName, tick, actor, actorName);
                case "suspend" -> {
                    registry.updateWeekend(gpName, value -> value.suspend(RaceSessionSuspensionReason.DIRECTOR, tick, actor, actorName));
                    LiveRaceTimingService.stop(context.getSource().getLevel(), "DIRECTOR");
                    GrandPrixWeekendService.resetCarTiming(context.getSource().getLevel());
                }
                case "restart" -> {
                    if (OWRRaceControlState.get(context.getSource().getLevel()).getGlobalFlag() == RaceFlagMode.RED) {
                        throw new IllegalStateException("Clear the red flag before preparing the restart");
                    }
                    int grace = 60;
                    try { grace = IntegerArgumentType.getInteger(context, "restartGraceSeconds"); }
                    catch (IllegalArgumentException ignored) { }
                    long graceTicks = secondsToTicks(grace);
                    registry.updateWeekend(gpName, value -> value.prepareRestart(graceTicks, tick, actor, actorName));
                }
                case "resume" -> {
                    if (OWRRaceControlState.get(context.getSource().getLevel()).getGlobalFlag() == RaceFlagMode.RED) {
                        throw new IllegalStateException("Clear the red flag before resuming the session");
                    }
                    registry.updateWeekend(gpName, value -> value.resume(tick, actor, actorName));
                    LiveRaceTimingService.resume(context.getSource().getLevel());
                    GrandPrixWeekendService.resetCarTiming(context.getSource().getLevel());
                }
                case "finish" -> {
                    registry.updateWeekend(gpName, value -> value.finish(tick, actor, actorName));
                    LiveRaceTimingService.stop(context.getSource().getLevel(), "FINISHING");
                }
                case "provisional" -> {
                    List<GrandPrixWeekend.ResultRow> rows = buildGrandPrixResult(context, weekend, tick);
                    registry.updateWeekend(gpName, value -> value.publishProvisional(rows, tick, actor, actorName));
                }
                case "official" -> registry.updateWeekend(gpName, value -> value.officialize(tick, actor, actorName));
                case "complete" -> registry.updateWeekend(gpName, value -> value.complete(tick, actor, actorName));
                case "abandon" -> registry.updateWeekend(gpName, value -> value.abandon(tick, actor, actorName));
                default -> throw new IllegalArgumentException("Unknown action; use advance, stage, countdown, start, suspend, resume, finish, provisional, official, complete, or abandon");
            }
            send(context, Component.translatable("command.openwheelracing.gp.control_completed", gpName, action));
            return 1;
        } catch (IllegalArgumentException | IllegalStateException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.control_refused"));
            return 0;
        }
    }

    private static void startGrandPrixSession(CommandContext<CommandSourceStack> context, OWRGrandPrixRegistry registry,
                                               GrandPrixWeekend weekend, String gpName, long tick, UUID actor,
                                               String actorName) {
        GrandPrixWeekend.SessionView session = weekend.activeSession(tick)
            .orElseThrow(() -> new IllegalStateException("The weekend has no active session"));
        RaceSessionState required = session.config().type().usesGrid() ? RaceSessionState.COUNTDOWN : RaceSessionState.OPEN;
        if (session.state() != required) {
            throw new IllegalStateException("The session must be " + required.name().toLowerCase(java.util.Locale.ROOT) + " before start");
        }
        validateWeekendTrack(context, weekend, session.config().type().usesGrid());
        Set<UUID> eligible = weekend.entries().stream()
            .filter(entry -> entry.status() == GrandPrixWeekend.EntryStatus.ENTERED)
            .map(GrandPrixWeekend.Entry::driverId).collect(java.util.stream.Collectors.toUnmodifiableSet());
        LiveRaceTimingService.StartResult timing = GrandPrixWeekendService.startTiming(
            context.getSource().getLevel(), weekend, session, false);
        if (!timing.started()) throw new IllegalStateException(timing.message());
        registry.updateWeekend(gpName, value -> value.startImmediately(tick, actor, actorName));
        LiveRaceTimingService.updateWeekendContext(context.getSource().getLevel(), session.config().sessionId(), weekend.name(),
            session.config().type().name(), eligible, session.config().durationTicks() > 0L ? session.config().durationTicks() : -1L);
        OWRNetwork.broadcastRankingBoard(context.getSource().getServer(), context.getSource().getLevel());
        OWRRaceControlState.get(context.getSource().getLevel()).setStartPhase(6);
    }

    private static List<GrandPrixWeekend.ResultRow> buildGrandPrixResult(CommandContext<CommandSourceStack> context,
                                                                         GrandPrixWeekend weekend, long tick) {
        GrandPrixWeekend.SessionView session = weekend.activeSession(tick)
            .orElseThrow(() -> new IllegalStateException("The weekend has no active session"));
        if (session.config().type() == GrandPrixWeekend.SessionType.PRACTICE
            || session.config().type() == GrandPrixWeekend.SessionType.QUALIFYING) {
            return buildBestLapResult(context.getSource().getLevel(), weekend, session.config());
        }
        Map<UUID, com.openwheelracing.content.race.timing.RaceTimingRow> timingRows = new HashMap<>();
        LiveRaceTimingService.latestSnapshot(context.getSource().getLevel()).ifPresent(snapshot -> snapshot.rows().forEach(
            row -> timingRows.put(row.participant().id(), row)));
        Set<UUID> retired = LiveRaceTimingService.retiredParticipants(context.getSource().getLevel(), session.config().sessionId());
        List<GrandPrixWeekend.ResultRow> result = new ArrayList<>();
        int position = 1;
        for (var row : timingRows.values().stream().sorted(Comparator
            .comparingInt((com.openwheelracing.content.race.timing.RaceTimingRow row) -> retired.contains(row.participant().id()) ? 1 : 0)
            .thenComparingInt(com.openwheelracing.content.race.timing.RaceTimingRow::position)).toList()) {
            if (weekend.entries().stream().noneMatch(entry -> entry.driverId().equals(row.participant().id()))) {
                continue;
            }
            result.add(new GrandPrixWeekend.ResultRow(position++, row.participant().id(), row.displayName(),
                retired.contains(row.participant().id()) ? GrandPrixWeekend.ResultStatus.DNF : GrandPrixWeekend.ResultStatus.FINISHED,
                row.completedLaps(), 0, tick, 0));
        }
        for (GrandPrixWeekend.Entry entry : weekend.entries()) {
            if (!timingRows.containsKey(entry.driverId())) {
                result.add(new GrandPrixWeekend.ResultRow(position++, entry.driverId(), entry.driverName(),
                    retired.contains(entry.driverId()) ? GrandPrixWeekend.ResultStatus.DNF : GrandPrixWeekend.ResultStatus.DNS,
                    0, 0, tick, 0));
            }
        }
        return result;
    }

    private static List<GrandPrixWeekend.ResultRow> buildBestLapResult(ServerLevel level, GrandPrixWeekend weekend,
                                                                       GrandPrixWeekend.SessionConfig config) {
        Map<UUID, List<OWRLapRecords.LapRecord>> laps = OWRLapRecords.get(level).getValidSessionLaps(config.sessionId()).stream()
            .filter(lap -> weekend.entries().stream().anyMatch(entry -> entry.driverId().equals(lap.driverId())))
            .collect(java.util.stream.Collectors.groupingBy(OWRLapRecords.LapRecord::driverId));
        int allowance = config.qualifyingAllowance();
        if (allowance > 0) {
            laps.replaceAll((driver, records) -> records.stream().limit(allowance).toList());
        }
        Comparator<GrandPrixWeekend.Entry> comparator = (left, right) -> compareQualifyingLaps(laps.get(left.driverId()), laps.get(right.driverId()));
        List<GrandPrixWeekend.Entry> ordered = weekend.entries().stream().sorted(comparator).toList();
        List<GrandPrixWeekend.ResultRow> rows = new ArrayList<>();
        for (int index = 0; index < ordered.size(); index++) {
            GrandPrixWeekend.Entry entry = ordered.get(index);
            List<OWRLapRecords.LapRecord> driverLaps = laps.getOrDefault(entry.driverId(), List.of());
            int best = driverLaps.stream().mapToInt(OWRLapRecords.LapRecord::lapMillis).min().orElse(0);
            long completion = driverLaps.stream().filter(lap -> lap.lapMillis() == best)
                .mapToLong(OWRLapRecords.LapRecord::completedGameTime).min().orElse(0L);
            rows.add(new GrandPrixWeekend.ResultRow(index + 1, entry.driverId(), entry.driverName(),
                best > 0 ? GrandPrixWeekend.ResultStatus.FINISHED : GrandPrixWeekend.ResultStatus.NOT_CLASSIFIED,
                driverLaps.size(), best, completion, 0));
        }
        return rows;
    }

    private static int compareQualifyingLaps(List<OWRLapRecords.LapRecord> left, List<OWRLapRecords.LapRecord> right) {
        List<OWRLapRecords.LapRecord> a = left == null ? List.of() : left.stream()
            .sorted(Comparator.comparingInt(OWRLapRecords.LapRecord::lapMillis).thenComparingLong(OWRLapRecords.LapRecord::completedGameTime)).toList();
        List<OWRLapRecords.LapRecord> b = right == null ? List.of() : right.stream()
            .sorted(Comparator.comparingInt(OWRLapRecords.LapRecord::lapMillis).thenComparingLong(OWRLapRecords.LapRecord::completedGameTime)).toList();
        if (a.isEmpty() != b.isEmpty()) return a.isEmpty() ? 1 : -1;
        for (int index = 0; index < Math.min(a.size(), b.size()); index++) {
            int byLap = Integer.compare(a.get(index).lapMillis(), b.get(index).lapMillis());
            if (byLap != 0) return byLap;
            int byCompletion = Long.compare(a.get(index).completedGameTime(), b.get(index).completedGameTime());
            if (byCompletion != 0) return byCompletion;
        }
        return Integer.compare(b.size(), a.size());
    }

    private static int showGrandPrixStatus(CommandContext<CommandSourceStack> context) {
        try {
            String gpName = StringArgumentType.getString(context, "gp");
            GrandPrixWeekend weekend = OWRGrandPrixRegistry.get(context.getSource().getServer()).weekend(gpName)
                .orElseThrow(() -> new IllegalArgumentException("Unknown GP weekend"));
            long tick = context.getSource().getLevel().getGameTime();
            send(context, Component.translatable("command.openwheelracing.gp.status_header", weekend.name(),
                Component.translatable("command.openwheelracing.gp.event_state." + weekend.state().name().toLowerCase(java.util.Locale.ROOT)),
                weekend.entries().size(), weekend.trackId(), weekend.dimensionId()));
            send(context, Component.translatable("command.openwheelracing.gp.weekend_uuid", weekend.eventId().toString()));
            List<GrandPrixWeekend.SessionView> sessions = weekend.sessions(tick);
            for (int index = 0; index < sessions.size(); index++) {
                GrandPrixWeekend.SessionView session = sessions.get(index);
                Component active = index == weekend.activeSessionIndex() ? Component.translatable("command.openwheelracing.gp.active_marker") : Component.empty();
                send(context, Component.translatable("command.openwheelracing.gp.session_status", index + 1, session.config().name(),
                    Component.translatable("command.openwheelracing.gp.type." + session.config().type().name().toLowerCase(java.util.Locale.ROOT)),
                    Component.translatable("command.openwheelracing.gp.format." + session.config().format().name().toLowerCase(java.util.Locale.ROOT)),
                    Component.translatable("command.openwheelracing.gp.session_state." + session.state().name().toLowerCase(java.util.Locale.ROOT)), active,
                    session.elapsedTicks() / 20, session.remainingTicks() / 20,
                    (session.state() == RaceSessionState.COUNTDOWN || session.state() == RaceSessionState.FORMATION_COUNTDOWN
                        || session.state() == RaceSessionState.SUSPENDED && (session.suspendedFrom() == RaceSessionState.COUNTDOWN
                            || session.suspendedFrom() == RaceSessionState.FORMATION_COUNTDOWN))
                        ? Component.translatable("command.openwheelracing.gp.countdown_seconds", String.format(java.util.Locale.ROOT, "%.1f", session.countdownRemainingTicks() / 20.0)) : Component.empty(),
                    session.result() == null ? Component.empty() : Component.translatable("command.openwheelracing.gp.result_revision",
                        Component.translatable(session.result().official() ? "command.openwheelracing.gp.official" : "command.openwheelracing.gp.provisional"), session.result().revision()),
                    session.grid().isEmpty() ? Component.empty() : Component.translatable("command.openwheelracing.gp.grid_count", session.grid().size())));
            }
            if (sessions.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.gp.schedule_empty"));
            }
            return sessions.size();
        } catch (IllegalArgumentException | IllegalStateException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.status_refused"));
            return 0;
        }
    }

    private static int setGrandPrixGrid(CommandContext<CommandSourceStack> context) {
        try {
            String gpName = StringArgumentType.getString(context, "gp");
            OWRGrandPrixRegistry registry = OWRGrandPrixRegistry.get(context.getSource().getServer());
            GrandPrixWeekend weekend = registry.weekend(gpName)
                .orElseThrow(() -> new IllegalArgumentException("Unknown GP weekend"));
            requireWeekendDimension(context, weekend);
            Map<String, UUID> byCode = weekend.entries().stream().collect(java.util.stream.Collectors.toMap(
                entry -> entry.displayCode().toLowerCase(java.util.Locale.ROOT), GrandPrixWeekend.Entry::driverId));
            String[] codes = StringArgumentType.getString(context, "codes").trim().split("[\\s,]+");
            List<UUID> order = new ArrayList<>();
            for (String code : codes) {
                UUID driver = byCode.get(code.toLowerCase(java.util.Locale.ROOT));
                if (driver == null) {
                    throw new IllegalArgumentException("Unknown entry code " + code);
                }
                order.add(driver);
            }
            long tick = context.getSource().getLevel().getGameTime();
            registry.updateWeekend(gpName, value -> value.materializeGrid(order, tick, actorId(context), actorName(context)));
            send(context, Component.translatable("command.openwheelracing.gp.manual_grid", gpName, String.join(", ", codes)));
            return order.size();
        } catch (IllegalArgumentException | IllegalStateException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.grid_refused"));
            return 0;
        }
    }

    private static void requireWeekendDimension(CommandContext<CommandSourceStack> context, GrandPrixWeekend weekend) {
        if (!dimensionId(context).equals(weekend.dimensionId())) {
            throw new IllegalStateException("Run this control from the weekend dimension " + weekend.dimensionId());
        }
    }

    private static void validateWeekendTrack(CommandContext<CommandSourceStack> context, GrandPrixWeekend weekend,
                                             boolean requireGrid) {
        TrackDefinition track = TrackDefinitionsData.get(context.getSource().getLevel()).get(weekend.trackId())
            .orElseThrow(() -> new IllegalStateException("The configured track no longer exists"));
        Optional<TrackDefinition> active = TrackDefinitionsData.get(context.getSource().getLevel()).activeTrack(dimensionId(context));
        if (active.isEmpty() || !active.get().trackId().equals(track.trackId())) {
            throw new IllegalStateException("Select the configured track before opening or starting this weekend");
        }
        Optional<SurveyRoute> route = TrackSurveyData.get(context.getSource().getLevel()).get(track.trackId());
        if (route.isEmpty() || route.get().nodes().size() < 2 || route.get().length() <= 0.0) {
            throw new IllegalStateException("The configured track has no valid survey route");
        }
        if (!requireGrid) {
            return;
        }
        Set<Integer> indices = new HashSet<>();
        for (TrackDefinition.GridSlot slot : track.gridSlots()) {
            if (!indices.add(slot.index())) {
                throw new IllegalStateException("The configured track has duplicate grid slot " + slot.index());
            }
        }
        if (track.gridSlots().size() < weekend.entries().size()) {
            throw new IllegalStateException("The configured track has " + track.gridSlots().size() + " grid slots for "
                + weekend.entries().size() + " entries");
        }
    }

    private static GrandPrixWeekend.SessionFormat parseSessionFormat(GrandPrixWeekend.SessionType type, String value) {
        String clean = value.toLowerCase(java.util.Locale.ROOT).replace('-', '_');
        if (clean.equals("timed")) {
            return switch (type) {
                case PRACTICE -> GrandPrixWeekend.SessionFormat.TIMED_PRACTICE;
                case QUALIFYING -> GrandPrixWeekend.SessionFormat.TIMED_QUALIFYING;
                case SPRINT, RACE -> GrandPrixWeekend.SessionFormat.TIMED_RACE;
            };
        }
        if (clean.equals("laps") || clean.equals("lap_count")) return GrandPrixWeekend.SessionFormat.LAP_COUNT_RACE;
        if (clean.equals("one_shot")) return GrandPrixWeekend.SessionFormat.ONE_SHOT_QUALIFYING;
        if (clean.equals("two_shot")) return GrandPrixWeekend.SessionFormat.TWO_SHOT_QUALIFYING;
        return parseEnum(GrandPrixWeekend.SessionFormat.class, clean, "session format");
    }

    private static GrandPrixWeekend.GridSource parseGridSource(String value) {
        return switch (value.toLowerCase(java.util.Locale.ROOT).replace('-', '_')) {
            case "entry", "entries", "configured" -> GrandPrixWeekend.GridSource.CONFIGURED_ENTRY_ORDER;
            case "previous", "previous_official" -> GrandPrixWeekend.GridSource.PREVIOUS_OFFICIAL;
            case "manual" -> GrandPrixWeekend.GridSource.MANUAL;
            default -> throw new IllegalArgumentException("Unknown grid source; use entry, previous, or manual");
        };
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String label) {
        try {
            return Enum.valueOf(type, value.toUpperCase(java.util.Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unknown " + label + ": " + value);
        }
    }

    private static long secondsToTicks(int seconds) {
        return Math.multiplyExact((long) seconds, 20L);
    }

    private static UUID actorId(CommandContext<CommandSourceStack> context) {
        return context.getSource().getEntity() == null ? null : context.getSource().getEntity().getUUID();
    }

    private static String actorName(CommandContext<CommandSourceStack> context) {
        return context.getSource().getTextName();
    }

    private static int resumeRaceTiming(CommandContext<CommandSourceStack> context) {
        boolean resumed = LiveRaceTimingService.resume(context.getSource().getLevel());
        send(context, Component.translatable(resumed ? "command.openwheelracing.timing.resumed" : "command.openwheelracing.timing.nothing_to_resume"));
        return resumed ? 1 : 0;
    }

    private static int registerGrandPrixEntry(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String gpName = StringArgumentType.getString(context, "gp");
        ServerPlayer player = EntityArgument.getPlayer(context, "player");
        String code = StringArgumentType.getString(context, "code");
        try {
            OWRGrandPrixRegistry.RegistrationResult result = OWRGrandPrixRegistry.get(context.getSource().getServer()).register(
                gpName, player.getUUID(), player.getScoreboardName(), code, context.getSource().getLevel().getGameTime());
            if (!result.registered()) {
                OWRGrandPrixRegistry.Entry collision = result.entry();
                send(context, Component.translatable("command.openwheelracing.gp.code_in_use", OWRGrandPrixRegistry.sanitizeDisplayCode(code), collision.playerName(), collision.gpName()));
                return 0;
            }
            OWRGrandPrixRegistry.Entry entry = result.entry();
            send(context, Component.translatable(result.updated() ? "command.openwheelracing.gp.entry_updated" : "command.openwheelracing.gp.entry_registered",
                entry.playerName(), entry.displayCode(), entry.gpName()));
            return 1;
        } catch (IllegalArgumentException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.registration_refused"));
            return 0;
        }
    }

    private static int registerSavedGrandPrixEntry(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        var level = source.getLevel();
        var registry = OWRGrandPrixRegistry.get(source.getServer());
        String gpName = StringArgumentType.getString(context, "gp");
        String name = StringArgumentType.getString(context, "driver").trim();
        try {
            var weekend = registry.weekend(gpName).orElseThrow(() -> new IllegalArgumentException("Create the GP weekend first"));
            requireWeekendDimension(context, weekend);
            var online = source.getServer().getPlayerList().getPlayerByName(name);
            var candidates = new java.util.LinkedHashMap<UUID, String>();
            if (online != null) candidates.put(online.getUUID(), online.getScoreboardName());
            var definitions = TrackDefinitionsData.get(level);
            var track = definitions.get(weekend.trackId()).orElseThrow(() -> new IllegalArgumentException("The GP track is unavailable"));
            var records = OWRLapRecords.getIfPresent(level);
            boolean singleCircuit = definitions.tracksInDimension(weekend.dimensionId()).size() == 1;
            if (records != null) for (var lap : records.allLaps()) {
                if (lap.driverName().equalsIgnoreCase(name) && lap.dimensionId().equals(weekend.dimensionId())
                    && (singleCircuit || track.startFinish().map(line -> nearFinish(BlockPos.of(lap.startFinishPos()), line)).orElse(false))) {
                    candidates.putIfAbsent(lap.driverId(), lap.driverName());
                }
            }
            if (candidates.isEmpty()) return registerGrandPrixAiEntry(context);
            if (candidates.size() != 1) throw new IllegalArgumentException("Multiple eligible driver IDs match " + name);
            var driver = candidates.entrySet().iterator().next();
            var result = registry.register(gpName, driver.getKey(), driver.getValue(),
                StringArgumentType.getString(context, "code"), level.getGameTime());
            send(context, Component.translatable(result.registered() ? "command.openwheelracing.gp.saved_entry_registered" : "command.openwheelracing.gp.code_in_use_generic",
                driver.getValue(), gpName));
            return result.registered() ? 1 : 0;
        } catch (IllegalArgumentException | IllegalStateException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.registration_refused"));
            return 0;
        }
    }

    private static boolean nearFinish(BlockPos position, TrackDefinition.StartFinishLine line) {
        var left = line.left();
        var right = line.right();
        double dx = right.x() - left.x(), dy = right.y() - left.y(), dz = right.z() - left.z();
        double x = position.getX() + 0.5 - left.x(), y = position.getY() + 0.5 - left.y(), z = position.getZ() + 0.5 - left.z();
        double lengthSquared = dx * dx + dy * dy + dz * dz;
        double fraction = lengthSquared > 0 ? Math.clamp((x * dx + y * dy + z * dz) / lengthSquared, 0.0, 1.0) : 0.0;
        x -= dx * fraction;
        y -= dy * fraction;
        z -= dz * fraction;
        return x * x + y * y + z * z <= 4.0;
    }

    private static int registerGrandPrixAiEntry(CommandContext<CommandSourceStack> context) {
        String gpName = StringArgumentType.getString(context, "gp");
        String driverName = StringArgumentType.getString(context, "driver");
        try {
            var registry = OWRGrandPrixRegistry.get(context.getSource().getServer());
            var weekend = registry.weekend(gpName).orElseThrow(() -> new IllegalArgumentException("Create the GP weekend first"));
            requireWeekendDimension(context, weekend);
            List<com.openwheelracing.content.ai.BasicAiDriverIdentity> matches = new ArrayList<>();
            for (var entity : context.getSource().getLevel().getAllEntities()) {
                if (entity instanceof OpenwheelCarEntity car) car.getBasicAiIdentity()
                    .filter(ai -> ai.trackId().equals(weekend.trackId()) && ai.displayName().equalsIgnoreCase(driverName))
                    .ifPresent(matches::add);
            }
            if (matches.size() != 1) throw new IllegalArgumentException("Expected one AI car named " + driverName + " on the GP track");
            var ai = matches.getFirst();
            var result = registry.register(gpName, ai.driverId(), ai.displayName(),
                StringArgumentType.getString(context, "code"), context.getSource().getLevel().getGameTime());
            send(context, Component.translatable(result.registered() ? "command.openwheelracing.gp.ai_entry_registered" : "command.openwheelracing.gp.code_in_use_generic",
                ai.displayName(), gpName));
            return result.registered() ? 1 : 0;
        } catch (IllegalArgumentException | IllegalStateException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.ai_registration_refused"));
            return 0;
        }
    }

    private static int unregisterGrandPrixAiEntry(CommandContext<CommandSourceStack> context) {
        String gpName = StringArgumentType.getString(context, "gp");
        String driverName = StringArgumentType.getString(context, "driver");
        try {
            var registry = OWRGrandPrixRegistry.get(context.getSource().getServer());
            var entries = registry.entries(gpName).stream().filter(entry -> entry.playerName().equalsIgnoreCase(driverName)).toList();
            if (entries.size() != 1) throw new IllegalArgumentException("Expected one registered driver named " + driverName);
            boolean removed = registry.unregister(gpName, entries.getFirst().playerId());
            send(context, Component.translatable(removed ? "command.openwheelracing.gp.ai_entry_unregistered" : "command.openwheelracing.gp.driver_not_registered", driverName, gpName));
            return removed ? 1 : 0;
        } catch (IllegalArgumentException | IllegalStateException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.ai_unregister_refused"));
            return 0;
        }
    }

    private static int unregisterGrandPrixEntry(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String gpName = StringArgumentType.getString(context, "gp");
        ServerPlayer player = EntityArgument.getPlayer(context, "player");
        try {
            boolean removed = OWRGrandPrixRegistry.get(context.getSource().getServer()).unregister(gpName, player.getUUID());
            send(context, Component.translatable(removed ? "command.openwheelracing.gp.entry_unregistered" : "command.openwheelracing.gp.entry_not_registered",
                player.getScoreboardName(), OWRGrandPrixRegistry.sanitizeGpName(gpName)));
            return removed ? 1 : 0;
        } catch (IllegalArgumentException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.unregister_refused"));
            return 0;
        }
    }

    private static int listGrandPrixWeekends(CommandContext<CommandSourceStack> context) {
        List<String> names = OWRGrandPrixRegistry.get(context.getSource().getServer()).grandPrixNames();
        if (names.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.gp.no_weekends_with_entries"));
            return 0;
        }
        send(context, Component.translatable("command.openwheelracing.gp.weekend_list", String.join(", ", names)));
        return names.size();
    }

    private static int listGrandPrixEntries(CommandContext<CommandSourceStack> context) {
        String gpName = StringArgumentType.getString(context, "gp");
        try {
            List<OWRGrandPrixRegistry.Entry> entries = OWRGrandPrixRegistry.get(context.getSource().getServer()).entries(gpName);
            if (entries.isEmpty()) {
                send(context, Component.translatable("command.openwheelracing.gp.no_entries", OWRGrandPrixRegistry.sanitizeGpName(gpName)));
                return 0;
            }
            send(context, Component.translatable("command.openwheelracing.gp.entry_list", entries.getFirst().gpName(), entries.stream()
                .map(entry -> entry.displayCode() + " " + entry.playerName()).collect(java.util.stream.Collectors.joining(", "))));
            return entries.size();
        } catch (IllegalArgumentException exception) {
            send(context, Component.translatable("command.openwheelracing.gp.list_refused"));
            return 0;
        }
    }

    private static int stopRaceTiming(CommandContext<CommandSourceStack> context) {
        boolean stopped = LiveRaceTimingService.stop(context.getSource().getLevel(), "DIRECTOR");
        send(context, Component.translatable(stopped ? "command.openwheelracing.timing.suspended_now" : "command.openwheelracing.timing.not_configured"));
        return stopped ? 1 : 0;
    }

    private static int showRaceTimingStatus(CommandContext<CommandSourceStack> context) {
        var snapshot = LiveRaceTimingService.latestSnapshot(context.getSource().getLevel());
        if (snapshot.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.timing.not_configured"));
            return 0;
        }
        var timing = snapshot.get();
        send(context, Component.translatable("command.openwheelracing.timing.status", Component.translatable(timing.active()
            ? "command.openwheelracing.timing.active" : "command.openwheelracing.timing.suspended", timing.suspensionReason()),
            timing.sessionName(), timing.rows().size(), timing.revision()));
        return timing.rows().size();
    }

    private static int spawnAiFleet(CommandContext<CommandSourceStack> context) {
        ServerLevel level = context.getSource().getLevel();
        Optional<TrackDefinition> activeTrack = activeTrack(context);
        if (activeTrack.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.no_active_track"));
            return 0;
        }
        TrackDefinition track = activeTrack.get();
        Optional<SurveyRoute> survey = TrackSurveyData.get(level).get(track.trackId());
        if (survey.isEmpty() || survey.get().nodes().size() < 2 || !(survey.get().length() > 0.0)) {
            send(context, Component.translatable("command.openwheelracing.ai.no_usable_survey", track.name()));
            return 0;
        }
        int count = IntegerArgumentType.getInteger(context, "count");
        if (!BasicAiFleetManager.ownedCars(level, track.trackId()).isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.existing_fleet", track.name()));
            return 0;
        }
        List<TrackDefinition.GridSlot> slots = track.gridSlots().stream().sorted(Comparator.comparingInt(TrackDefinition.GridSlot::index)).toList();
        HashSet<Integer> indices = new HashSet<>();
        for (TrackDefinition.GridSlot slot : slots) {
            if (!indices.add(slot.index())) {
                send(context, Component.translatable("command.openwheelracing.ai.duplicate_grid_index", slot.index()));
                return 0;
            }
        }
        if (slots.size() < count) {
            send(context, Component.translatable("command.openwheelracing.ai.not_enough_grid_slots", count, slots.size()));
            return 0;
        }

        UUID fleetId = UUID.randomUUID();
        List<OpenwheelCarEntity> spawned = new ArrayList<>();
        for (int ordinal = 0; ordinal < count; ordinal++) {
            TrackDefinition.GridSlot slot = slots.get(ordinal);
            OpenwheelCarEntity car = new OpenwheelCarEntity(OWREntities.PROTOTYPE_CAR.get(), level);
            TrackDefinition.Point3 position = slot.position();
            car.setPos(position.x(), position.y() + 0.02, position.z());
            car.setYRot((float) Math.toDegrees(slot.headingRadians()) - 90.0f);
            car.setDeltaMovement(Vec3.ZERO);
            car.setBasicAiIdentity(BasicAiDriverIdentity.create(fleetId, track.trackId(), slot.index(), ordinal + 1));
            int liveryIndex = Math.floorMod(fleetId.hashCode() * 31 + slot.index(), CarLivery.count());
            CarLivery livery = CarLivery.fromIndex(liveryIndex);
            car.setLivery(liveryIndex);
            car.setLiveryColors(CarLiveryColors.fromPreset(livery));
            BasicAiFleetManager.prepareAiCarDefaults(car);
            if (!level.addFreshEntity(car)) {
                spawned.forEach(OpenwheelCarEntity::discard);
                send(context, Component.translatable("command.openwheelracing.ai.spawn_rolled_back", slot.index(), spawned.size()));
                return 0;
            }
            spawned.add(car);
        }
        send(context, Component.translatable("command.openwheelracing.ai.spawned", fleetId, spawned.size(), track.name()));
        return spawned.size();
    }

    private static int startAiFleet(CommandContext<CommandSourceStack> context) {
        Optional<TrackDefinition> track = activeTrack(context);
        if (track.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.start_no_track"));
            return 0;
        }
        int count = BasicAiFleetManager.start(context.getSource().getLevel(), track.get().trackId());
        send(context, Component.translatable(count == 0 ? "command.openwheelracing.ai.start_none" : "command.openwheelracing.ai.armed", count, track.get().name()));
        return count;
    }

    private static int stopAiFleet(CommandContext<CommandSourceStack> context) {
        Optional<TrackDefinition> track = activeTrack(context);
        if (track.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.stop_no_track"));
            return 0;
        }
        int count = BasicAiFleetManager.stop(context.getSource().getLevel(), track.get().trackId());
        send(context, Component.translatable(count == 0 ? "command.openwheelracing.ai.stop_none" : "command.openwheelracing.ai.stopping", count, track.get().name()));
        return count;
    }

    private static int despawnAiFleet(CommandContext<CommandSourceStack> context) {
        Optional<TrackDefinition> track = activeTrack(context);
        if (track.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.despawn_no_track"));
            return 0;
        }
        int count = BasicAiFleetManager.despawn(context.getSource().getLevel(), track.get().trackId());
        send(context, Component.translatable(count == 0 ? "command.openwheelracing.ai.despawn_none" : "command.openwheelracing.ai.despawned", count, track.get().name()));
        return count;
    }

    private static int setAiFleetMode(CommandContext<CommandSourceStack> context) {
        String value = StringArgumentType.getString(context, "mode");
        Optional<BasicAiTrafficMode> mode = BasicAiTrafficMode.parse(value);
        if (mode.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.unknown_mode", value));
            return 0;
        }
        BasicAiFleetManager.setModeOverride(mode.get());
        send(context, Component.translatable("command.openwheelracing.ai.mode_set", Component.translatable("command.openwheelracing.ai.mode." + mode.get().name().toLowerCase(java.util.Locale.ROOT))));
        return 1;
    }

    private static int showAiTrainingStatus(CommandContext<CommandSourceStack> context) {
        Optional<TrackDefinition> track = activeTrack(context);
        if (track.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.training_no_track"));
            return 0;
        }
        ServerLevel level = context.getSource().getLevel();
        Optional<SurveyRoute> survey = TrackSurveyData.get(level).get(track.get().trackId());
        if (survey.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.training_no_survey"));
            return 0;
        }
        OWRAiTrainingData.Record record = OWRAiTrainingData.get(level).getOrCreate(track.get().trackId(), survey.get().routeId(), "prototype_default");
        send(context, Component.translatable("command.openwheelracing.ai.training_status", track.get().name(), record.enabled(), record.validLaps(),
            record.rejectedLaps(), record.recoveries(), record.bestLapMillis(), String.format(java.util.Locale.ROOT, "%.3f", record.targetScale()),
            String.format(java.util.Locale.ROOT, "%.3f", record.brakingScale())));
        return 1;
    }

    private static int showAiCalibrationStatus(CommandContext<CommandSourceStack> context) {
        Optional<TrackDefinition> track = activeTrack(context);
        if (track.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.calibration_no_track"));
            return 0;
        }
        String status = BasicAiFleetManager.calibrationStatus(context.getSource().getLevel(), track.get().trackId());
        send(context, Component.translatable("command.openwheelracing.ai.calibration_status", status));
        return 1;
    }

    private static int resetAiCalibration(CommandContext<CommandSourceStack> context) {
        Optional<TrackDefinition> track = activeTrack(context);
        if (track.isEmpty()) return 0;
        BasicAiFleetManager.resetCalibration(track.get().trackId());
        send(context, Component.translatable("command.openwheelracing.ai.calibration_reset", track.get().name()));
        return 1;
    }

    private static int setAiCalibrationStep(CommandContext<CommandSourceStack> context) {
        double percent = DoubleArgumentType.getDouble(context, "percent");
        BasicAiFleetManager.setCalibrationStepPercent(percent);
        send(context, Component.translatable("command.openwheelracing.ai.calibration_step", String.format(java.util.Locale.ROOT, "%.3f", percent)));
        return 1;
    }

    private static int setAiCalibrationRandom(CommandContext<CommandSourceStack> context, boolean enabled) {
        BasicAiFleetManager.setCalibrationRandomSteps(enabled);
        send(context, Component.translatable("command.openwheelracing.ai.calibration_random", Component.translatable(enabled ? "options.on" : "options.off")));
        return 1;
    }

    private static int showAiTrainingTime(CommandContext<CommandSourceStack> context) {
        return showAiTrainingStatus(context);
    }

    private static int clearAiTraining(CommandContext<CommandSourceStack> context) {
        Optional<TrackDefinition> track = activeTrack(context);
        if (track.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.clear_training_no_track"));
            return 0;
        }
        ServerLevel level = context.getSource().getLevel();
        Optional<SurveyRoute> survey = TrackSurveyData.get(level).get(track.get().trackId());
        int removed = survey.map(route -> OWRAiTrainingData.get(level).clear(track.get().trackId(), route.routeId())).orElse(0);
        BasicAiFleetManager.clearTrainingRuntime();
        send(context, Component.translatable("command.openwheelracing.ai.training_cleared", removed));
        return 1;
    }

    private static int setAiTraining(CommandContext<CommandSourceStack> context, boolean enabled) {
        Optional<TrackDefinition> track = activeTrack(context);
        if (track.isEmpty()) return 0;
        ServerLevel level = context.getSource().getLevel();
        Optional<SurveyRoute> survey = TrackSurveyData.get(level).get(track.get().trackId());
        if (survey.isEmpty()) return 0;
        OWRAiTrainingData data = OWRAiTrainingData.get(level);
        OWRAiTrainingData.Record record = data.getOrCreate(track.get().trackId(), survey.get().routeId(), "prototype_default").withEnabled(enabled);
        data.save(record);
        send(context, Component.translatable("command.openwheelracing.ai.training_enabled", Component.translatable(enabled ? "options.on" : "options.off")));
        return 1;
    }

    private static int hideAiLine(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) return 0;
        OWRNetwork.sendAiRacingLineOverlay(player, false, "", new UUID(0, 0), "planned", List.of());
        return 1;
    }

    private static int showAiLine(CommandContext<CommandSourceStack> context, String source) {
        ServerPlayer player = context.getSource().getPlayer();
        Optional<TrackDefinition> track = activeTrack(context);
        if (player == null || track.isEmpty()) return 0;
        ServerLevel level = context.getSource().getLevel();
        List<com.openwheelracing.content.ai.BasicAiFleetManager.RacingLineTrace> traces = switch (source) {
            case "current" -> BasicAiFleetManager.currentLineTraces(level, track.get().trackId());
            case "player" -> BasicAiFleetManager.playerBestLineTrace(level, track.get().trackId(), player.getUUID());
            default -> BasicAiFleetManager.plannedLineTraces(level, track.get().trackId());
        };
        List<OWRNetwork.AiRacingLineStrip> strips = new java.util.ArrayList<>();
        for (int traceIndex = 0; traceIndex < traces.size(); traceIndex++) {
            com.openwheelracing.content.ai.BasicAiFleetManager.RacingLineTrace trace = traces.get(traceIndex);
            double[] x = trace.points().stream().mapToDouble(com.openwheelracing.content.race.LapProfileCollector.TracePoint::x).toArray();
            double[] y = trace.points().stream().mapToDouble(com.openwheelracing.content.race.LapProfileCollector.TracePoint::y).toArray();
            double[] z = trace.points().stream().mapToDouble(com.openwheelracing.content.race.LapProfileCollector.TracePoint::z).toArray();
            int color = source.equals("current") ? currentLineColor(traceIndex) : 0xFFFF8A3D;
            strips.add(new OWRNetwork.AiRacingLineStrip(trace.id(), trace.label(), trace.closed(), color, x, y, z));
        }
        OWRNetwork.sendAiRacingLineOverlay(player, true, level.dimension().identifier().toString(), track.get().trackId(), source, strips);
        if (source.equals("player") && strips.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.no_player_line"));
            return 0;
        }
        send(context, Component.translatable("command.openwheelracing.ai.line_shown", strips.size(),
            Component.translatable("command.openwheelracing.ai.line_source." + source)));
        return strips.size();
    }

    private static int currentLineColor(int index) {
        int[] colors = {0xFF42D4F4, 0xFFF032E6, 0xFFBFEF45, 0xFF4363D8, 0xFFF58231, 0xFF911EB4};
        return colors[Math.floorMod(index, colors.length)];
    }

    private static int showAiFleetStatus(CommandContext<CommandSourceStack> context) {
        Optional<TrackDefinition> track = activeTrack(context);
        if (track.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.status_no_track"));
            return 0;
        }
        List<BasicAiStatus> statuses = BasicAiFleetManager.statuses(context.getSource().getLevel(), track.get().trackId());
        if (statuses.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.ai.no_owned_cars", track.get().name()));
            return 0;
        }
        UUID fleetId = statuses.getFirst().fleetId();
        send(context, Component.translatable("command.openwheelracing.ai.fleet_status", fleetId, statuses.size(), track.get().name(),
            Component.translatable("command.openwheelracing.ai.mode." + BasicAiFleetManager.mode(context.getSource().getLevel()).name().toLowerCase(java.util.Locale.ROOT)),
            Component.translatable("command.openwheelracing.ai.mode." + BasicAiFleetManager.modeOverride().name().toLowerCase(java.util.Locale.ROOT)),
            BasicAiFleetChunkTickets.totalTicketCount(), BasicAiFleetChunkTickets.MAX_TOTAL_CHUNKS, BasicAiFleetChunkTickets.deniedAcquisitions()));
        for (BasicAiStatus status : statuses) {
            String gap = Double.isFinite(status.nearestAheadGap()) ? String.format(java.util.Locale.ROOT, "%.1fm", status.nearestAheadGap()) : "none";
            send(context, Component.translatable("command.openwheelracing.ai.car_status", status.displayName(), status.entityId(), status.gridIndex(),
                Component.translatable(status.running() ? "command.openwheelracing.ai.running" : "command.openwheelracing.ai.stopped"),
                Component.translatable("hud.openwheelracing.survey.status." + status.localizationStatus().name().toLowerCase(java.util.Locale.ROOT)),
                String.format(java.util.Locale.ROOT, "%.2f", status.confidence()), String.format(java.util.Locale.ROOT, "%.1f", status.routeDistance()),
                status.routeLaps(), String.format(java.util.Locale.ROOT, "%.1f", status.speedKmh()), gap));
        }
        return statuses.size();
    }

    private static Optional<TrackDefinition> activeTrack(CommandContext<CommandSourceStack> context) {
        return trackData(context).activeTrack(dimensionId(context));
    }

    private static int startSurvey(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        TrackDefinition track = activeOrDefaultTrack(context);
        if (!(player.getVehicle() instanceof OpenwheelCarEntity car) || car.getControllingPassenger() != player) {
            send(context, Component.translatable("command.openwheelracing.survey.car_required"));
            return 0;
        }
        if (!SurveyRouteRuntime.start(player, car, track)) {
            send(context, Component.translatable("command.openwheelracing.survey.already_active"));
            return 0;
        }
        send(context, Component.translatable("command.openwheelracing.survey.armed", track.name()));
        return 1;
    }

    private static int finishSurvey(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        SurveyRouteRuntime.FinishResult result = SurveyRouteRuntime.finish(player);
        if (result instanceof SurveyRouteRuntime.FinishFailure failure) {
            send(context, Component.translatable("command.openwheelracing.survey.not_saved"));
            return 0;
        }
        SurveyRoute route = ((SurveyRouteRuntime.FinishSuccess) result).route();
        send(context, Component.translatable("command.openwheelracing.survey.saved", route.rawSamples().size(), route.nodes().size(), Math.round(route.length())));
        return route.nodes().size();
    }

    private static int cancelSurvey(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        boolean cancelled = SurveyRouteRuntime.cancel(player);
        send(context, Component.translatable(cancelled ? "command.openwheelracing.survey.cancelled" : "command.openwheelracing.survey.no_active_recording"));
        return cancelled ? 1 : 0;
    }

    private static int showSurveyStatus(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        Optional<SurveyRouteRuntime.Status> recording = SurveyRouteRuntime.status(player);
        if (recording.isPresent()) {
            SurveyRouteRuntime.Status status = recording.get();
            if (!status.recording()) {
                send(context, Component.translatable("command.openwheelracing.survey.armed_status", status.trackName()));
                return 1;
            }
            send(context, Component.translatable("command.openwheelracing.survey.recording_status", status.trackName(), status.samples(), Math.round(status.distance()), Math.round(status.closureGap())));
            return status.samples();
        }
        TrackDefinition track = activeOrDefaultTrack(context);
        Optional<SurveyRoute> route = TrackSurveyData.get(context.getSource().getLevel()).get(track.trackId());
        if (route.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.survey.no_saved_route", track.name()));
            return 0;
        }
        send(context, Component.translatable("command.openwheelracing.survey.route_status", track.name(), route.get().rawSamples().size(), route.get().nodes().size(), Math.round(route.get().length())));
        return route.get().nodes().size();
    }

    private static int clearSurvey(CommandContext<CommandSourceStack> context) {
        TrackDefinition track = activeOrDefaultTrack(context);
        boolean cleared = TrackSurveyData.get(context.getSource().getLevel()).clear(track.trackId());
        if (context.getSource().getEntity() instanceof ServerPlayer player) {
            OWRNetwork.sendSurveyRouteOverlay(player, false, "", new UUID(0L, 0L), "", false, null);
        }
        send(context, Component.translatable(cleared ? "command.openwheelracing.survey.cleared" : "command.openwheelracing.survey.no_saved_route", track.name()));
        return cleared ? 1 : 0;
    }

    private static int showSurvey(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        Optional<SurveyRouteRuntime.RecorderView> recording = SurveyRouteRuntime.recorder(player);
        if (recording.isPresent()) {
            SurveyRouteRuntime.RecorderView view = recording.get();
            SurveyRoute live = SurveyRoute.fromModel(new com.openwheelracing.content.track.survey.SurveyRouteModel(UUID.randomUUID(), view.trackId(), view.samples(), List.of(), view.distance(), 2.0));
            OWRNetwork.sendSurveyRouteOverlay(player, true, view.dimensionId(), view.trackId(), view.trackName(), view.recording(), live);
            send(context, Component.translatable("command.openwheelracing.survey.showing_recording"));
            return view.samples().size();
        }
        TrackDefinition track = activeOrDefaultTrack(context);
        Optional<SurveyRoute> route = TrackSurveyData.get(context.getSource().getLevel()).get(track.trackId());
        if (route.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.survey.no_saved_route", track.name()));
            return 0;
        }
        OWRNetwork.sendSurveyRouteOverlay(player, true, dimensionId(context), track.trackId(), track.name(), false, route.get());
        send(context, Component.translatable("command.openwheelracing.survey.route_shown", track.name()));
        return route.get().nodes().size();
    }

    private static int hideSurvey(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        OWRNetwork.sendSurveyRouteOverlay(context.getSource().getPlayerOrException(), false, "", new UUID(0, 0), "", false, null);
            send(context, Component.translatable("command.openwheelracing.survey.overlay_hidden"));
        return 1;
    }

    private static int setPitLimitHere(CommandContext<CommandSourceStack> context, TrackDefinition.StewardLineType type, int width) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        TrackDefinition.StartFinishLine line = lineAtPlayer(player, width);
        TrackDefinition.Point3 left = raiseStewardLinePoint(line.left());
        TrackDefinition.Point3 right = raiseStewardLinePoint(line.right());
        TrackDefinition track = activeOrDefaultTrack(context);
        Vec3 center = new Vec3((left.x() + right.x()) * 0.5, (left.y() + right.y()) * 0.5, (left.z() + right.z()) * 0.5);
        double distance = TrackGeometry.sample(track, center).map(TrackGeometry.ProgressSample::distanceAlongTrack).orElse(0.0);
        return upsertStewardLine(context, new TrackDefinition.StewardLine(type, 1, type.displayName() + " 1",
            left, right, line.headingRadians(), distance));
    }

    private static int startPitLaneSurvey(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (!(player.getVehicle() instanceof OpenwheelCarEntity car) || car.getControllingPassenger() != player) {
            send(context, Component.translatable("command.openwheelracing.pit_survey.car_required"));
            return 0;
        }
        TrackDefinition track = activeOrDefaultTrack(context);
        if (!PitLaneSurveyRuntime.start(player, car, track)) {
            send(context, Component.translatable("command.openwheelracing.pit_survey.already_active"));
            return 0;
        }
            send(context, Component.translatable("command.openwheelracing.pit_survey.armed"));
        return 1;
    }

    private static int finishPitLaneSurvey(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        PitLaneSurveyRuntime.Finish finish = PitLaneSurveyRuntime.finish(context.getSource().getPlayerOrException());
        send(context, Component.translatable(finish.success() ? "command.openwheelracing.pit_survey.saved" : "command.openwheelracing.pit_survey.failed", finish.samples()));
        return finish.success() ? finish.samples() : 0;
    }

    private static int cancelPitLaneSurvey(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        boolean cancelled = PitLaneSurveyRuntime.cancel(context.getSource().getPlayerOrException());
        send(context, Component.translatable(cancelled ? "command.openwheelracing.pit_survey.cancelled" : "command.openwheelracing.pit_survey.no_active"));
        return cancelled ? 1 : 0;
    }

    private static int showPitLaneSurveyStatus(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Optional<PitLaneSurveyRuntime.Status> recording = PitLaneSurveyRuntime.status(context.getSource().getPlayerOrException());
        if (recording.isPresent()) {
        send(context, Component.translatable(recording.get().recording() ? "command.openwheelracing.pit_survey.recording_status" : "command.openwheelracing.pit_survey.armed_status", recording.get().trackName(), recording.get().samples()));
            return recording.get().samples();
        }
        TrackDefinition track = activeOrDefaultTrack(context);
        Optional<PitLaneSurveyData.Route> route = PitLaneSurveyData.get(context.getSource().getLevel()).get(track.trackId());
        send(context, route.map(value -> Component.translatable("command.openwheelracing.pit_survey.saved_status", value.points().size()))
            .orElse(Component.translatable("command.openwheelracing.pit_survey.no_saved")));
        return route.map(value -> value.points().size()).orElse(0);
    }

    private static int clearPitLaneSurvey(CommandContext<CommandSourceStack> context) {
        TrackDefinition track = activeOrDefaultTrack(context);
        boolean cleared = PitLaneSurveyData.get(context.getSource().getLevel()).clear(track.trackId());
        send(context, Component.translatable(cleared ? "command.openwheelracing.pit_survey.cleared" : "command.openwheelracing.pit_survey.no_saved"));
        return cleared ? 1 : 0;
    }

    private static int setWheelInputAllowed(CommandContext<CommandSourceStack> context, boolean allowed) {
        OWRRaceControlState state = raceControl(context);
        state.setWheelInputAllowed(allowed);
        send(context, Component.translatable("command.openwheelracing.input_allowed_changed", Component.translatable(allowed ? "options.on" : "options.off")));
        return allowed ? 1 : 0;
    }

    private static int showWheelInputStatus(CommandContext<CommandSourceStack> context) {
        boolean allowed = raceControl(context).isWheelInputAllowed();
        send(context, Component.translatable("command.openwheelracing.input_allowed_status", Component.translatable(allowed ? "options.on" : "options.off")));
        return allowed ? 1 : 0;
    }

    private static int listTracks(CommandContext<CommandSourceStack> context) {
        TrackDefinitionsData data = trackData(context);
        List<TrackDefinition> tracks = data.tracksInDimension(dimensionId(context));
        if (tracks.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_tracks"));
            return 0;
        }
        send(context, Component.translatable("command.openwheelracing.steward.tracks_header"));
        for (TrackDefinition track : tracks) {
            String active = data.activeTrack(dimensionId(context)).filter(track::equals).isPresent() ? " *" : "";
            Optional<SurveyRoute> survey = TrackSurveyData.get(context.getSource().getLevel()).get(track.trackId());
            Component surveyStatus = survey.map(route -> Component.translatable("command.openwheelracing.steward.survey_summary", Math.round(route.length()), route.nodes().size()))
                .orElse(Component.translatable("command.openwheelracing.steward.no_survey"));
            send(context, Component.translatable("command.openwheelracing.steward.track_row", track.name(), track.trackId(), active,
                Math.round(track.length()), track.centerline().size(), surveyStatus));
        }
        return tracks.size();
    }

    private static int showActiveTrack(CommandContext<CommandSourceStack> context) {
        Optional<TrackDefinition> selected = trackData(context).activeTrack(dimensionId(context));
        if (selected.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_active_track_in_dimension"));
            return 0;
        }
        TrackDefinition track = selected.get();
        Optional<SurveyRoute> survey = TrackSurveyData.get(context.getSource().getLevel()).get(track.trackId());
        Component surveyStatus = survey.map(route -> Component.translatable("command.openwheelracing.steward.survey_summary", Math.round(route.length()), route.nodes().size()))
            .orElse(Component.translatable("command.openwheelracing.steward.no_survey"));
        send(context, Component.translatable("command.openwheelracing.steward.active_track", track.name(), track.trackId(),
            Math.round(track.length()), track.centerline().size(), surveyStatus));
        track.startFinish().ifPresentOrElse(line -> send(context, Component.translatable("command.openwheelracing.steward.finish_summary",
            formatPoint(line.left()), formatPoint(line.right()), String.format(java.util.Locale.ROOT, "%.1f", Math.toDegrees(line.headingRadians())))),
            () -> send(context, Component.translatable("command.openwheelracing.steward.finish_missing")));
        return 1;
    }

    private static int createTrack(CommandContext<CommandSourceStack> context) {
        String name = StringArgumentType.getString(context, "name").trim();
        if (name.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.blank_track_name"));
            return 0;
        }
        ServerLevel level = context.getSource().getLevel();
        TrackDefinition track = trackData(context).createEmpty(name, level.dimension().identifier().toString());
        send(context, Component.translatable("command.openwheelracing.steward.track_created", track.name(), track.trackId()));
        return 1;
    }

    private static int selectTrack(CommandContext<CommandSourceStack> context) {
        UUID trackId = parseTrackId(context, "trackId");
        if (trackId == null) {
            return 0;
        }
        if (!trackData(context).setActiveTrack(trackId, dimensionId(context))) {
            send(context, Component.translatable("command.openwheelracing.steward.unknown_track", trackId));
            return 0;
        }
        send(context, Component.translatable("command.openwheelracing.steward.track_selected", trackId));
        return 1;
    }

    private static int removeTrack(CommandContext<CommandSourceStack> context) {
        UUID trackId = parseTrackId(context, "trackId");
        if (trackId == null) {
            return 0;
        }
        if (!trackData(context).remove(trackId, dimensionId(context))) {
            send(context, Component.translatable("command.openwheelracing.steward.unknown_track", trackId));
            return 0;
        }
        send(context, Component.translatable("command.openwheelracing.steward.track_removed", trackId));
        return 1;
    }

    private static int addCenterlinePoint(CommandContext<CommandSourceStack> context, int width) throws CommandSyntaxException {
        TrackDefinitionsData data = trackData(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId(context));
        if (active.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.create_first"));
            return 0;
        }
        ServerPlayer player = context.getSource().getPlayerOrException();
        BlockPos pos = BlockPos.containing(player.position());
        TrackDefinition track = active.get();
        List<BlockPos> points = centerlineAsBlockPoints(track);
        points.add(pos);
        TrackDefinition updated = track.withCenterline(TrackStewardingGeometryBuilder.centerlineFromPath(points, width));
        if (updated.centerline().size() >= 2) {
            updated = updated.withStartFinish(TrackStewardingGeometryBuilder.startFinishFromFirstSegment(updated.centerline()));
        }
        data.upsert(updated.withAiLine(TrackStewardingGeometryBuilder.aiLineFromCenterline(updated.centerline())));
        send(context, Component.translatable("command.openwheelracing.steward.centerline_point_added", pos.toShortString(), updated.name(), updated.centerline().size()));
        return updated.centerline().size();
    }

    private static int clearCenterline(CommandContext<CommandSourceStack> context) {
        TrackDefinitionsData data = trackData(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId(context));
        if (active.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_active_track"));
            return 0;
        }
        TrackDefinition track = active.get();
        data.upsert(track.withCenterline(List.of()).withAiLine(List.of()));
        send(context, Component.translatable("command.openwheelracing.steward.centerline_cleared", track.name()));
        return 1;
    }

    private static int finishCenterline(CommandContext<CommandSourceStack> context) {
        TrackDefinitionsData data = trackData(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId(context));
        if (active.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_active_track"));
            return 0;
        }
        TrackDefinition track = active.get();
        if (track.centerline().size() < 2) {
            send(context, Component.translatable("command.openwheelracing.steward.centerline_needs_two_points"));
            return 0;
        }
        TrackDefinition updated = track.withStartFinish(TrackStewardingGeometryBuilder.startFinishFromFirstSegment(track.centerline()))
            .withAiLine(TrackStewardingGeometryBuilder.aiLineFromCenterline(track.centerline()));
        data.upsert(updated);
        send(context, Component.translatable("command.openwheelracing.steward.centerline_finished", updated.name(), Math.round(updated.length()), updated.centerline().size()));
        return updated.centerline().size();
    }

    private static int setStartFinishHere(CommandContext<CommandSourceStack> context, int width) throws CommandSyntaxException {
        TrackDefinitionsData data = trackData(context);
        TrackDefinition track = activeOrDefaultTrack(context);
        ServerPlayer player = context.getSource().getPlayerOrException();
        TrackDefinition updated = track.withStartFinish(lineAtPlayer(player, width));
        data.upsert(updated);
        send(context, Component.translatable("command.openwheelracing.steward.finish_set", updated.name(), BlockPos.containing(player.position()).toShortString()));
        return 1;
    }

    private static int addCheckpointHere(CommandContext<CommandSourceStack> context, int width) throws CommandSyntaxException {
        TrackDefinitionsData data = trackData(context);
        TrackDefinition track = activeOrDefaultTrack(context);
        ServerPlayer player = context.getSource().getPlayerOrException();
        int index = track.checkpoints().stream().mapToInt(TrackDefinition.Checkpoint::index).max().orElse(0) + 1;
        TrackDefinition.StartFinishLine line = lineAtPlayer(player, width);
        List<TrackDefinition.Checkpoint> checkpoints = new ArrayList<>(track.checkpoints());
        checkpoints.add(new TrackDefinition.Checkpoint(index, "CP " + index, line.left(), line.right(), true));
        TrackDefinition updated = track.withCheckpoints(checkpoints);
        data.upsert(updated);
        send(context, Component.translatable("command.openwheelracing.steward.checkpoint_added", index, updated.name(), BlockPos.containing(player.position()).toShortString()));
        return index;
    }

    private static int clearCheckpoints(CommandContext<CommandSourceStack> context) {
        TrackDefinitionsData data = trackData(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId(context));
        if (active.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_active_track"));
            return 0;
        }
        TrackDefinition track = active.get();
        data.upsert(track.withCheckpoints(List.of()));
        send(context, Component.translatable("command.openwheelracing.steward.checkpoints_cleared", track.name()));
        return 1;
    }

    private static int addGridSlotHere(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Optional<TrackDefinition> active = trackData(context).activeTrack(dimensionId(context));
        int index = active.map(track -> track.gridSlots().stream().mapToInt(TrackDefinition.GridSlot::index).max().orElse(0) + 1).orElse(1);
        return addGridSlotHere(context, index);
    }

    private static int addGridSlotHere(CommandContext<CommandSourceStack> context, int index) throws CommandSyntaxException {
        TrackDefinitionsData data = trackData(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId(context));
        if (active.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_active_track"));
            return 0;
        }
        ServerPlayer player = context.getSource().getPlayerOrException();
        TrackDefinition track = active.get();
        List<TrackDefinition.GridSlot> gridSlots = new ArrayList<>(track.gridSlots().stream().filter(slot -> slot.index() != index).toList());
        gridSlots.add(new TrackDefinition.GridSlot(index, pointAtPlayer(player), headingFromPlayer(player)));
        gridSlots.sort(java.util.Comparator.comparingInt(TrackDefinition.GridSlot::index));
        TrackDefinition updated = track.withGridSlots(gridSlots);
        data.upsert(updated);
        send(context, Component.translatable("command.openwheelracing.steward.grid_slot_set", index, updated.name(), BlockPos.containing(player.position()).toShortString()));
        return index;
    }

    private static int clearGridSlots(CommandContext<CommandSourceStack> context) {
        TrackDefinitionsData data = trackData(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId(context));
        if (active.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_active_track"));
            return 0;
        }
        TrackDefinition track = active.get();
        data.upsert(track.withGridSlots(List.of()));
        send(context, Component.translatable("command.openwheelracing.steward.grid_slots_cleared", track.name()));
        return 1;
    }

    private static int addBoundaryHere(CommandContext<CommandSourceStack> context, TrackDefinition.BoundarySide side) throws CommandSyntaxException {
        TrackDefinitionsData data = trackData(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId(context));
        if (active.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_active_track"));
            return 0;
        }
        ServerPlayer player = context.getSource().getPlayerOrException();
        TrackDefinition track = active.get();
        double distance = TrackGeometry.sample(track, player.position()).map(TrackGeometry.ProgressSample::distanceAlongTrack).orElse(0.0);
        List<TrackDefinition.BoundarySample> boundaries = new ArrayList<>(track.boundaries());
        boundaries.add(new TrackDefinition.BoundarySample(side, pointAtPlayer(player), distance));
        TrackDefinition updated = track.withBoundaries(boundaries);
        data.upsert(updated);
        send(context, Component.translatable("command.openwheelracing.steward.boundary_added",
            Component.translatable("command.openwheelracing.steward.side." + side.name().toLowerCase(java.util.Locale.ROOT)), updated.name(),
            BlockPos.containing(player.position()).toShortString()));
        return boundaries.size();
    }

    private static int clearBoundaries(CommandContext<CommandSourceStack> context) {
        TrackDefinitionsData data = trackData(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId(context));
        if (active.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_active_track"));
            return 0;
        }
        TrackDefinition track = active.get();
        data.upsert(track.withBoundaries(List.of()));
        send(context, Component.translatable("command.openwheelracing.steward.boundaries_cleared", track.name()));
        return 1;
    }

    private static int setStewardLine(CommandContext<CommandSourceStack> context) {
        TrackDefinition.Point3 left = new TrackDefinition.Point3(
            DoubleArgumentType.getDouble(context, "x1"),
            DoubleArgumentType.getDouble(context, "y1"),
            DoubleArgumentType.getDouble(context, "z1")
        );
        TrackDefinition.Point3 right = new TrackDefinition.Point3(
            DoubleArgumentType.getDouble(context, "x2"),
            DoubleArgumentType.getDouble(context, "y2"),
            DoubleArgumentType.getDouble(context, "z2")
        );
        TrackDefinition.StewardLineType type = parseStewardLineType(context);
        if (type == null) {
            return 0;
        }
        return upsertStewardLine(context, createStewardLine(context, type, IntegerArgumentType.getInteger(context, "index"), left, right));
    }

    private static int addStewardLineHere(CommandContext<CommandSourceStack> context, int width) throws CommandSyntaxException {
        TrackDefinition.StewardLineType type = parseStewardLineType(context);
        if (type == null) {
            return 0;
        }
        ServerPlayer player = context.getSource().getPlayerOrException();
        TrackDefinition.StartFinishLine line = lineAtPlayer(player, width);
        return upsertStewardLine(context, createStewardLine(context, type, IntegerArgumentType.getInteger(context, "index"), line.left(), line.right()));
    }

    private static TrackDefinition.StewardLine createStewardLine(CommandContext<CommandSourceStack> context, TrackDefinition.StewardLineType type, int index, TrackDefinition.Point3 left, TrackDefinition.Point3 right) {
        TrackDefinition.Point3 raisedLeft = raiseStewardLinePoint(left);
        TrackDefinition.Point3 raisedRight = raiseStewardLinePoint(right);
        double centerX = (raisedLeft.x() + raisedRight.x()) * 0.5;
        double centerY = (raisedLeft.y() + raisedRight.y()) * 0.5;
        double centerZ = (raisedLeft.z() + raisedRight.z()) * 0.5;
        Vec3 center = new Vec3(centerX, centerY, centerZ);
        TrackDefinition track = activeOrDefaultTrack(context);
        double distance = track == null ? 0.0 : TrackGeometry.sample(track, center).map(TrackGeometry.ProgressSample::distanceAlongTrack).orElse(0.0);
        double lineAngle = Math.atan2(raisedRight.z() - raisedLeft.z(), raisedRight.x() - raisedLeft.x());
        double heading = lineAngle - Math.PI * 0.5;
        return new TrackDefinition.StewardLine(type, index, type.displayName() + " " + index, raisedLeft, raisedRight, heading, distance);
    }

    private static TrackDefinition.Point3 raiseStewardLinePoint(TrackDefinition.Point3 point) {
        return new TrackDefinition.Point3(point.x(), point.y() + 0.5, point.z());
    }

    private static int upsertStewardLine(CommandContext<CommandSourceStack> context, TrackDefinition.StewardLine line) {
        TrackDefinitionsData data = trackData(context);
        TrackDefinition track = activeOrDefaultTrack(context);
        List<TrackDefinition.StewardLine> lines = new ArrayList<>(track.stewardLines().stream()
            .filter(existing -> existing.type() != line.type() || existing.index() != line.index())
            .toList());
        lines.add(line);
        lines.sort(java.util.Comparator.comparing(TrackDefinition.StewardLine::type).thenComparingInt(TrackDefinition.StewardLine::index));
        data.upsert(track.withStewardLines(lines));
        send(context, Component.translatable("command.openwheelracing.steward.line_set",
            Component.translatable("command.openwheelracing.steward.line_type." + line.type().serializedName()), line.index(), track.name()));
        return line.index();
    }

    private static int listStewardLines(CommandContext<CommandSourceStack> context) {
        TrackDefinition track = activeOrDefaultTrack(context);
        List<TrackDefinition.StewardLine> lines = track.stewardLines();
        if (lines.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_lines", track.name()));
            return 0;
        }
        send(context, Component.translatable("command.openwheelracing.steward.lines_header", track.name()));
        for (TrackDefinition.StewardLine line : lines) {
            send(context, Component.translatable("command.openwheelracing.steward.line_row",
                Component.translatable("command.openwheelracing.steward.line_type." + line.type().serializedName()), line.index(),
                formatPoint(line.left()), formatPoint(line.right())));
        }
        return lines.size();
    }

    private static int removeStewardLine(CommandContext<CommandSourceStack> context) {
        TrackDefinition.StewardLineType type = parseStewardLineType(context);
        if (type == null) {
            return 0;
        }
        TrackDefinitionsData data = trackData(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId(context));
        if (active.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_active_track"));
            return 0;
        }
        int index = IntegerArgumentType.getInteger(context, "index");
        TrackDefinition track = active.get();
        List<TrackDefinition.StewardLine> lines = track.stewardLines().stream()
            .filter(line -> line.type() != type || line.index() != index)
            .toList();
        if (lines.size() == track.stewardLines().size()) {
            send(context, Component.translatable("command.openwheelracing.steward.line_missing",
                Component.translatable("command.openwheelracing.steward.line_type." + type.serializedName()), index));
            return 0;
        }
        data.upsert(track.withStewardLines(lines));
        send(context, Component.translatable("command.openwheelracing.steward.line_removed",
            Component.translatable("command.openwheelracing.steward.line_type." + type.serializedName()), index));
        return 1;
    }

    private static int clearStewardLines(CommandContext<CommandSourceStack> context) {
        TrackDefinitionsData data = trackData(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId(context));
        if (active.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_active_track"));
            return 0;
        }
        data.upsert(active.get().withStewardLines(List.of()));
        send(context, Component.translatable("command.openwheelracing.steward.lines_cleared", active.get().name()));
        return 1;
    }

    private static int setStewardLineVisibility(CommandContext<CommandSourceStack> context, boolean visible) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (!visible) {
            OWRNetwork.sendStewardLineOverlay(player, false, null, 0);
            send(context, Component.translatable("command.openwheelracing.steward.lines_hidden"));
            return 1;
        }
        TrackDefinitionsData data = trackData(context);
        TrackDefinition track = activeOrDefaultTrack(context);
        OWRNetwork.sendStewardLineOverlay(player, true, track, data.getRevision());
        send(context, Component.translatable("command.openwheelracing.steward.lines_shown", track.stewardLines().size()));
        return track.stewardLines().size();
    }

    private static TrackDefinition.StewardLineType parseStewardLineType(CommandContext<CommandSourceStack> context) {
        String value = StringArgumentType.getString(context, "type");
        try {
            return TrackDefinition.StewardLineType.fromSerializedName(value);
        } catch (IllegalArgumentException ignored) {
            send(context, Component.translatable("command.openwheelracing.steward.unknown_line_type", value));
            return null;
        }
    }

    private static String formatPoint(TrackDefinition.Point3 point) {
        return String.format(java.util.Locale.ROOT, "%.1f %.1f %.1f", point.x(), point.y(), point.z());
    }

    private static int generateAiLine(CommandContext<CommandSourceStack> context) {
        TrackDefinitionsData data = trackData(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId(context));
        if (active.isEmpty()) {
            send(context, Component.translatable("command.openwheelracing.steward.no_active_track"));
            return 0;
        }
        TrackDefinition track = active.get();
        if (track.centerline().size() < 2) {
            send(context, Component.translatable("command.openwheelracing.steward.centerline_required_for_ai"));
            return 0;
        }
        TrackDefinition updated = track.withAiLine(TrackStewardingGeometryBuilder.aiLineFromCenterline(track.centerline()));
        data.upsert(updated);
        send(context, Component.translatable("command.openwheelracing.steward.ai_waypoints_generated", updated.aiLine().size(), updated.name()));
        return updated.aiLine().size();
    }

    private static TrackDefinition.StartFinishLine lineAtPlayer(ServerPlayer player, int width) {
        TrackDefinition.Point3 center = pointAtPlayer(player);
        double heading = headingFromPlayer(player);
        double halfWidth = Math.max(1.0, width * 0.5);
        TrackDefinition.Point3 left = new TrackDefinition.Point3(center.x() - Math.sin(heading) * halfWidth, center.y(), center.z() + Math.cos(heading) * halfWidth);
        TrackDefinition.Point3 right = new TrackDefinition.Point3(center.x() + Math.sin(heading) * halfWidth, center.y(), center.z() - Math.cos(heading) * halfWidth);
        return new TrackDefinition.StartFinishLine(left, right, heading);
    }

    private static TrackDefinition.Point3 pointAtPlayer(ServerPlayer player) {
        Vec3 position = player.position();
        return new TrackDefinition.Point3(position.x, position.y, position.z);
    }

    private static double headingFromPlayer(ServerPlayer player) {
        return Math.toRadians(player.getYRot() + 90.0F);
    }

    private static List<BlockPos> centerlineAsBlockPoints(TrackDefinition track) {
        List<BlockPos> points = new ArrayList<>();
        for (TrackDefinition.CenterlineNode node : track.centerline()) {
            Vec3 pos = node.position().asVec3();
            points.add(BlockPos.containing(pos));
        }
        return points;
    }

    private static UUID parseTrackId(CommandContext<CommandSourceStack> context, String argument) {
        String value = StringArgumentType.getString(context, argument);
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            send(context, Component.translatable("command.openwheelracing.steward.invalid_track_id", value));
            return null;
        }
    }

    private static TrackDefinition activeOrDefaultTrack(CommandContext<CommandSourceStack> context) {
        TrackDefinitionsData data = trackData(context);
        String dimensionId = dimensionId(context);
        Optional<TrackDefinition> active = data.activeTrack(dimensionId);
        if (active.isPresent()) {
            return active.get();
        }
        List<TrackDefinition> tracks = data.tracksInDimension(dimensionId);
        if (!tracks.isEmpty()) {
            TrackDefinition selected = tracks.getFirst();
            data.setActiveTrack(selected.trackId(), dimensionId);
            send(context, Component.translatable("command.openwheelracing.steward.track_selected_named", selected.name(), selected.trackId()));
            return selected;
        }
        TrackDefinition created = data.createEmpty("Default Track", dimensionId);
        send(context, Component.translatable("command.openwheelracing.steward.track_created_named", created.name(), created.trackId()));
        return created;
    }

    private static TrackDefinitionsData trackData(CommandContext<CommandSourceStack> context) {
        return TrackDefinitionsData.get(context.getSource().getLevel());
    }

    private static OWRRaceControlState raceControl(CommandContext<CommandSourceStack> context) {
        return OWRRaceControlState.get(context.getSource().getLevel());
    }

    private static String dimensionId(CommandContext<CommandSourceStack> context) {
        return context.getSource().getLevel().dimension().identifier().toString();
    }

    private static void send(CommandContext<CommandSourceStack> context, Component message) {
        context.getSource().sendSuccess(() -> message, false);
    }
}
