package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.CreateTrainControl;

import java.util.List;
import java.util.UUID;

import com.google.gson.JsonParser;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.track.TrackMaterial;
import de.mrjulsen.crn.api.core.ref.LineRef;
import de.mrjulsen.crn.api.core.ref.StationRef;
import de.mrjulsen.crn.api.core.ref.TrainCategoryRef;
import de.mrjulsen.crn.api.core.snapshot.BoardEntry;
import de.mrjulsen.crn.core.timing.StopTimes;
import de.mrjulsen.crn.core.TrainManager;
import de.mrjulsen.crn.core.train.ServiceState;
import de.mrjulsen.crn.data.settings.StationTag;
import net.createfrontier.CreateFrontier;
import net.createtraincontrol.lcd.compat.RailwaysNavigator;
import net.createtraincontrol.lcd.train.StationBoards;
import net.createtraincontrol.lcd.train.StationNames;
import net.createtraincontrol.lcd.train.StationTarget;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DispatchAuditGameTests {
    @GameTest(template = "test_empty")
    public static void unassignedNavigatorTrainRemainsOnTheLcdAndDepartureBoard(GameTestHelper helper) {
        var level = helper.getLevel();
        var data = RailServiceData.get(level.getServer());
        String previous = data.configuration;
        try (var track = new SingleTrackDispatchGameTests.Railway(helper)) {
            var train = track.train(track.a);
            var managed = track.train(track.a);
            schedule(train, null, track.a, track.b);
            schedule(managed, "all", track.a, track.b, track.c);
            train.runtime.currentEntry = 1;
            managed.runtime.currentEntry = 2;
            syncNavigator(level, train, managed);
            try {
                data.configuration = track.input;
                RailServices.update(level.getServer(), level.getGameTime());
                RailServices.observe(managed, level.getGameTime());
                RailServices.update(level.getServer(), level.getGameTime());
                var lcd = RailwaysNavigator.train(train.id);
                helper.assertTrue(lcd.get("line").isJsonNull() && lcd.get("service").isJsonNull() && lcd.get("destination").isJsonObject(),
                    "The unassigned train retains its native LCD destination without becoming an invented service: " + lcd);
                var station = new StationRef(track.a.name, track.a.name, track.a.id, new StationTag.StationInfo("1"));
                var entry = new BoardEntry(train.id, UUID.randomUUID(), "Train", 2, LineRef.NONE, TrainCategoryRef.NONE, LineRef.NONE,
                    TrainCategoryRef.NONE, station, station, StationRef.NONE, "Native destination", StationRef.NONE,
                    new StopTimes(0, 6000, 6000), new StopTimes(0, 6000, 6000), ServiceState.IN_SERVICE,
                    de.mrjulsen.crn.api.core.StopVisitState.UPCOMING, 0, 0, false, false, false, List.of(), List.of());
                var json = StationBoards.snapshot(new StationTarget("name", track.a.name, "1"), track.a.name, 0, "ok", List.of(entry), new StationNames());
                helper.assertTrue(json.getAsJsonArray("entries").size() == 1 && json.get("status").getAsString().equals("ok"),
                    "An unassigned departure does not invalidate the whole board");
                helper.assertTrue(RailServices.managed(managed.id) && RailServices.sign(managed.id) != null,
                    "An explicitly assigned train can have no Navigator line or CFS service");
            } finally {
                resetNavigator(train, managed);
                data.configuration = previous;
                RailServices.update(level.getServer(), level.getGameTime());
            }
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void sectionCadenceUsesApprovedDeparturesAndValidatesPassengerSlotCoverage(GameTestHelper helper) {
        try (var track = new SingleTrackDispatchGameTests.Railway(helper)) {
            var config = JsonParser.parseString(track.input).getAsJsonObject();
            var section = config.getAsJsonObject("sections").getAsJsonObject("ab");
            section.addProperty("period", 40);
            section.addProperty("departures", 4);
            section.add("order", JsonParser.parseString("[\"all\",\"direct\",\"all\",\"direct\"]"));
            var valid = RailServiceConfig.read(config.toString());
            valid.validateDepartureOrders();
            var window = valid.sections().get("ab");
            var first = track.train(track.a);
            var second = track.train(track.a);
            var third = track.train(track.a);
            var fourth = track.train(track.a);
            helper.assertTrue(RailServices.departureGate(window, first, "all", 0, 0, () -> true),
                "An occupied single track does not consume the departure slot");
            helper.assertFalse(RailServices.departureGate(window, first, "all", 0, 0, () -> false), "The first departure is admitted");
            helper.assertTrue(RailServices.departureGate(window, second, "direct", 0, 199, () -> false), "The next turn is respected");
            helper.assertFalse(RailServices.departureGate(window, first, "all", 0, 199, () -> false), "A retry of the same departure keeps its original approval");
            helper.assertFalse(RailServices.departureGate(window, second, "direct", 0, 200, () -> false), "The next slot opens as scheduled even without an entry report");
            helper.assertFalse(RailServices.departureGate(window, third, "all", 0, 400, () -> false), "Third departure fits the same frame");
            helper.assertFalse(RailServices.departureGate(window, fourth, "direct", 0, 600, () -> false), "Fourth departure fits the same frame");
            section.add("order", JsonParser.parseString("[\"all\",\"all\",\"all\",\"all\"]"));
            var legacy = RailServiceConfig.read(config.toString());
            try {
                legacy.validateDepartureOrders();
                helper.fail("Missing passenger pattern was accepted");
            } catch (IllegalArgumentException expected) {
                helper.assertTrue(expected.getMessage().contains("direct"), "The validator identifies the omitted pattern");
            }
            helper.assertTrue(RailServices.inDepartureSlot(legacy.sections().get("ab"), "direct", 0),
                "An already saved incomplete timetable retains spacing instead of waiting forever");
        } finally {
            RailServices.clear();
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void installedScheduleOverridesStaleAssignmentAndLateSamples(GameTestHelper helper) {
        var level = helper.getLevel();
        var saved = RailServiceData.get(level.getServer());
        String previous = saved.configuration;
        UUID missing = UUID.randomUUID();
        try (var track = new SingleTrackDispatchGameTests.Railway(helper)) {
            var train = track.train(track.c);
            schedule(train, "all", track.a, track.b, track.c);
            train.runtime.currentEntry = 3;
            train.runtime.state = ScheduleRuntime.State.POST_TRANSIT;
            syncNavigator(level, train);
            try {
                saved.configuration = track.input;
                saved.assignments.put(train.id, "all");
                saved.assignments.put(missing, "direct");
                saved.requests.put(missing, new RailServiceData.Request("direct", track.a.id, UUID.randomUUID(), true));
                RailServices.update(level.getServer(), 0);
                RailServices.observe(train, 0);
                var route = track.config.routes().get("line").id();
                helper.assertTrue(RailServices.members(route).getFirst().current() != null, "The old sample describes the third call");
                schedule(train, "direct", track.a, track.c);
                RailServices.update(level.getServer(), 5);
                var member = RailServices.members(route).getFirst();
                helper.assertTrue(member.pattern().equals("direct") && member.calls().size() == 2 && member.current() == null,
                    "The new two-stop assignment is selected and the stale third-stop sample is ignored");
                helper.assertFalse(saved.assignments.containsKey(train.id) || saved.assignments.containsKey(missing) || saved.requests.containsKey(missing),
                    "Incompatible and deleted train assignments do not accumulate");
            } finally {
                resetNavigator(train);
                saved.configuration = previous;
                RailServices.update(level.getServer(), level.getGameTime());
            }
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void switchingAtAPlatformHonorsDwellAndNewSingleTrackGate(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        long tick = level.getGameTime();
        var saved = RailServiceData.get(server);
        var dispatch = DispatchData.get(server);
        String previous = saved.configuration;
        try (var track = new SingleTrackDispatchGameTests.Railway(helper)) {
            var train = track.train(track.a);
            var car = new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, new CompoundTag()), null, 0);
            var moving = new Train(UUID.randomUUID(), train.owner, track.graph, List.of(car), List.of(), true, 0);
            for (var point : List.of(car.getLeadingPoint(), car.getTrailingPoint())) {
                point.node1 = track.edge.node1;
                point.node2 = track.edge.node2;
                point.edge = track.edge;
                point.position = 5;
            }
            car.presentConductors = Couple.create(true, true);
            car.getDimensional(level).positionAnchor = track.edge.getPosition(track.graph, .05);
            moving.currentStation = track.a.id;
            track.trains.add(moving);
            Create.RAILWAYS.trains.put(moving.id, moving);
            for (var signal : List.of(track.enterWest, track.exitWest, track.enterEast, track.exitEast)) {
                signal.blockEntities.getFirst().put(BlockPos.ZERO, false);
                signal.blockEntities.getSecond().put(BlockPos.ZERO, false);
            }
            schedule(moving, "all", track.a, track.b, track.c);
            schedule(train, "direct", track.a, track.c);
            moving.runtime.currentEntry = 1;
            moving.runtime.state = ScheduleRuntime.State.POST_TRANSIT;
            syncNavigator(level, moving, train);
            var input = JsonParser.parseString(track.input).getAsJsonObject();
            input.getAsJsonObject("routes").add("extension", new com.google.gson.JsonObject());
            var patterns = input.getAsJsonObject("patterns");
            var direct = patterns.getAsJsonObject("direct");
            direct.getAsJsonArray("calls").get(0).getAsJsonObject().addProperty("route", "extension");
            var config = RailServiceConfig.read(input.toString());
            var line = new DispatchData.Line(UUID.randomUUID(), moving.owner, level.dimension().location().toString(), BlockPos.ZERO);
            line.route = track.config.routes().get("line").id();
            line.enabled = true;
            line.powered = true;
            var extension = new DispatchData.Line(UUID.randomUUID(), moving.owner, line.dimension, BlockPos.ZERO);
            extension.route = config.routes().get("extension").id();
            extension.enabled = true;
            extension.powered = true;
            extension.defaultDwell = 20;
            dispatch.lines.put(line.computer, line);
            dispatch.lines.put(extension.computer, extension);
            try {
                saved.configuration = input.toString();
                RailServices.update(server, tick);
                RailServices.observe(moving, tick);
                RailServices.update(server, tick);
                LineDispatch.readNavigator(dispatch, 0);
                LineDispatch.observe(moving, level);
                helper.assertTrue(RailServices.capture(server, "direct", train.id), "The replacement uses the actual timetable serializer");
                // The template source is a timetable-only fixture, so exclude it from Create's path search.
                Create.RAILWAYS.trains.remove(train.id);
                helper.assertTrue(RailServices.queue(server, moving.id, "direct", moving.owner, false), "The valid candidate may be queued");
                RailServices.update(server, tick);
                var prior = moving.runtime.schedule;
                moving.runtime.currentEntry = 2;
                moving.runtime.state = ScheduleRuntime.State.PRE_TRANSIT;
                helper.assertTrue(RailServices.mayControl(moving.id, line.route), "The approaching timetable is assigned to the first controller");
                var member = LineDispatch.views.get(line.route).trains().stream().filter(m -> m.train().trainId().equals(moving.id)).findFirst().orElseThrow();
                helper.assertTrue(LineDispatch.belongs(line, member.train()), "Navigator reports the assembly within the controller dimension: " + member.train().position());
                helper.assertTrue(moving.navigation.findPathTo(track.c, Double.MAX_VALUE) != null, "Create can route the assembly to the replacement destination");
                moving.runtime.tick(level);
                helper.assertTrue(moving.runtime.schedule != prior && moving.navigation.destination == null,
                    "The real Create hook replaces the timetable before booking a route");
                moving.runtime.tick(level);
                helper.assertTrue(moving.navigation.destination == null && RailServices.awaitingSchedulePublication(moving),
                    "An extra train tick while the server still has the old snapshot cannot depart");
                RailServices.update(server, tick + 5);
                RailServices.observe(moving, tick);
                RailServices.update(server, tick + 5);
                LineDispatch.readNavigator(dispatch, tick + 5);
                RailServices.publishScheduleSwitches();
                helper.assertTrue(RailServices.mayControl(moving.id, extension.route), "The second computer takes authority while the train is still at the platform");
                helper.assertTrue(LineDispatch.hold(moving, level), "Publication cannot let the train depart before its next observation");
                LineDispatch.observe(moving, level);
                helper.assertFalse(RailServices.awaitingSchedulePublication(moving), "The new assignment has been published");
                helper.assertTrue(LineDispatch.hold(moving, level), "The current platform's dwell still applies after the replacement");
                extension.defaultDwell = 0;
                track.westSpan.trains.add(train);
                RailServices.update(server, tick + 5);
                LineDispatch.readNavigator(dispatch, tick + 5);
                helper.assertTrue(LineDispatch.hold(moving, level), "The replacement leg still waits for the occupied single line");
                track.westSpan.trains.clear();
                RailServices.update(server, tick + 5);
                LineDispatch.readNavigator(dispatch, tick + 5);
                helper.assertFalse(LineDispatch.hold(moving, level), "An open block releases the new departure");
            } finally {
                dispatch.lines.remove(line.computer);
                dispatch.lines.remove(extension.computer);
                saved.templates.remove("direct");
                saved.assignments.remove(moving.id);
                saved.requests.remove(moving.id);
                resetNavigator(moving, train);
                saved.configuration = previous;
                RailServices.update(server, tick);
                LineDispatch.readNavigator(dispatch, tick);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void largeDeadEndIsNotAnAlternativeRoute(GameTestHelper helper) {
        var graph = new TrackGraph();
        var level = helper.getLevel();
        var root = Vec3.atBottomCenterOf(helper.absolutePos(BlockPos.ZERO));
        var a = node(graph, level, root);
        var b = node(graph, level, root.add(8, 0, 0));
        var c = node(graph, level, root.add(24000, 0, 0));
        var d = node(graph, level, root.add(24008, 0, 0));
        graph.connectNodes(level, a, b, null);
        graph.connectNodes(level, b, c, null);
        graph.connectNodes(level, c, d, null);
        var tail = b;
        for (int i = 0; i < 4100; i++) {
            var next = node(graph, level, root.add(12 + i * 4, 0, 2));
            graph.connectNodes(level, tail, next, null);
            tail = next;
        }
        var first = graph.getConnectionsFrom(graph.locateNode(a)).get(graph.locateNode(b));
        var last = graph.getConnectionsFrom(graph.locateNode(c)).get(graph.locateNode(d));
        var from = new RailSectionGraph.Point(first, 1);
        var to = new RailSectionGraph.Point(last, 2);
        helper.assertTrue(RailSectionGraph.unique(graph, from, to).size() == 3,
            "A disjoint branch over 4,096 edges is neither an alternative nor a reason to reject the route");
        graph.connectNodes(level, tail, c, null);
        helper.assertTrue(RailSectionGraph.unique(graph, from, to).isEmpty(), "A real detour rejoining after the fork remains ambiguous");
        helper.succeed();
    }

    private static TrackNodeLocation.DiscoveredLocation node(TrackGraph graph, ServerLevel level, Vec3 pos) {
        var node = new TrackNodeLocation.DiscoveredLocation(level, pos).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(node);
        return node;
    }

    private static void schedule(Train train, String pattern, GlobalStation... stations) {
        var schedule = new Schedule();
        schedule.cyclic = false;
        if (pattern != null) {
            var instruction = new RailServiceInstruction();
            instruction.getData().putString("Text", pattern);
            schedule.entries.add(new ScheduleEntry(instruction, List.of()));
        }
        for (var station : stations) {
            var destination = new DestinationInstruction();
            destination.getData().putString("Text", station.name);
            schedule.entries.add(new ScheduleEntry(destination, List.of()));
        }
        train.runtime.setSchedule(schedule, false);
    }

    private static void syncNavigator(ServerLevel level, Train... trains) {
        var manager = TrainManager.getInstance();
        manager.synchronizeWithWorld();
        for (var train : trains) {
            manager.getTrain(train.id).orElseThrow().prepareFullUpdate(level.getGameTime());
        }
    }

    private static void resetNavigator(Train... trains) {
        for (var train : trains) {
            Create.RAILWAYS.trains.remove(train.id);
            TrainManager.getInstance().hardReset(train.id);
        }
    }
}
