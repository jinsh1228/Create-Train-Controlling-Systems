package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.CreateTrainControl;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.decoration.slidingDoor.DoorControl;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.track.TrackMaterial;
import de.mrjulsen.crn.data.settings.GlobalSettings;
import de.mrjulsen.crn.data.settings.StationTag;
import de.mrjulsen.crn.data.settings.TagName;
import net.createmod.catnip.data.Couple;
import net.createfrontier.CreateFrontier;
import net.createtraincontrol.train.dispatch.DispatchPlanPayload.Status;
import net.createtraincontrol.lcd.train.StationBoards;
import net.createtraincontrol.lcd.train.StationDoors;
import net.createtraincontrol.lcd.train.StationNames;
import net.createtraincontrol.lcd.train.StationTarget;
import net.createtraincontrol.lcd.train.TrainJourney;
import net.createtraincontrol.lcd.train.TrainSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DispatchPlanGameTests {
    @GameTest(template = "test_empty")
    public static void throughServiceTransfersControlAtJunction(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "ThroughOwner"));
        var lines = new DispatchData();
        String dimension = level.dimension().location().toString();
        var branch = new DispatchData.Line(UUID.randomUUID(), owner, dimension, BlockPos.ZERO);
        var main = new DispatchData.Line(UUID.randomUUID(), owner, dimension, BlockPos.ZERO);
        for (var line : List.of(branch, main)) {
            line.route = UUID.randomUUID();
            line.powered = line.enabled = true;
            lines.lines.put(line.computer, line);
        }
        var unrelated = new DispatchData.Line(UUID.randomUUID(), UUID.randomUUID(), dimension, BlockPos.ZERO);
        unrelated.route = UUID.randomUUID();
        lines.lines.put(unrelated.computer, unrelated);
        var saved = new DispatchPlans();
        try (var track = new SingleTrackDispatchGameTests.Railway(helper)) {
            var input = new JsonObject();
            input.addProperty("service", "Through local");
            input.addProperty("color", "44aa99");
            var stops = new JsonArray();
            List.of(track.a.id, track.b.id, track.c.id, track.b.id).forEach(id -> stops.add(id.toString()));
            input.add("stops", stops);
            var turnbacks = new JsonArray();
            turnbacks.add(0);
            turnbacks.add(2);
            input.add("turnbacks", turnbacks);
            var outgoing = new JsonObject();
            var link = new JsonObject();
            link.addProperty("id", unrelated.computer.toString());
            link.addProperty("route", unrelated.route.toString());
            outgoing.add("1", link);
            outgoing.add("2", link);
            input.add("outgoing", outgoing);
            helper.assertTrue(saved.edit(lines, branch, player, 0, "save", input) == Status.THROUGH_ROUTE,
                "A service cannot hand off trains to a controller owned by another player");
            link.addProperty("id", main.computer.toString());
            link.addProperty("route", main.route.toString());
            helper.assertTrue(saved.edit(lines, branch, player, 0, "save", input) == Status.SAVED,
                "A branch service can use the main line in both directions");
            var mainSection = new DispatchTracks.Section(UUID.randomUUID(), track.b.id, track.c.id, DispatchTracks.Mode.SINGLE, null);
            var edit = new JsonObject();
            edit.add("track", mainSection.json());
            helper.assertTrue(saved.edit(lines, main, player, 0, "track_save", edit) == Status.SAVED, "The main line has its own governed track");
            var plan = saved.definitions(branch).getFirst();
            var train = new Train(UUID.randomUUID(), owner, track.graph, List.of(), List.of(), true, 0);
            train.currentStation = track.a.id;
            track.trains.add(train);
            Create.RAILWAYS.trains.put(train.id, train);
            var assignment = new JsonObject();
            assignment.addProperty("id", plan.id().toString());
            assignment.addProperty("train", train.id.toString());
            helper.assertTrue(saved.edit(lines, branch, player, saved.revision(branch), "assign", assignment) == Status.SAVED,
                "The train is only assigned on its home service");
            var restored = DispatchPlans.load(saved.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            plan = restored.definitions(branch).getFirst();
            helper.assertTrue(plan.controller(1).equals(DispatchTracks.Key.of(main)) && plan.controller(3).equals(DispatchTracks.Key.of(branch)),
                "The main line assignment and the return to the branch survive reload");
            DispatchTracks.refresh(lines, restored, 0);
            helper.assertTrue(DispatchTracks.diagram(branch, List.of()).stations().equals(List.of(track.a.name, track.b.name))
                    && DispatchTracks.diagram(main, List.of()).stations().containsAll(List.of(track.b.name, track.c.name))
                    && !DispatchTracks.diagram(main, List.of()).stations().contains(track.a.name),
                "Both monitors keep the junction without borrowing the stations beyond the other line");
            var priorRoutes = LineDispatch.routes;
            try {
                LineDispatch.routes = List.of(new LineDispatch.Route(main.route, "Main line", 0x305080),
                    new LineDispatch.Route(branch.route, "Branch line", 0x408060), new LineDispatch.Route(unrelated.route, "Other", 0xa06040));
                var branchMap = DispatchTracks.diagram(branch, List.of());
                var mainMap = DispatchTracks.diagram(main, List.of());
                helper.assertTrue(branchMap.continuations().equals(List.of(new DispatchDiagram.Continuation(1, DispatchDiagram.SINGLE, true, "Main line", 0x305080)))
                        && !mainMap.continuations().isEmpty() && mainMap.continuations().stream().allMatch(exit -> exit.line().equals("Branch line") && !exit.right()),
                    "A physical join labels the approach of each line. Got " + branchMap.continuations() + " and " + mainMap.continuations());
                helper.assertTrue(DispatchDiagram.load(branchMap.save()).equals(branchMap), "The junction label survives the board packet");
            } finally {
                LineDispatch.routes = priorRoutes;
            }
            helper.assertTrue(!DispatchTracks.singleSections(plan.controller(1), track.b.id, track.c.id).isEmpty(),
                "The shared leg uses the main line's own single-track rules");
            var schedule = DispatchPlans.compile(plan, train, dimension);
            train.runtime.setSchedule(schedule, false);
            train.runtime.currentEntry = 2;
            train.runtime.state = ScheduleRuntime.State.IN_TRANSIT;
            restored.publish(lines);
            helper.assertTrue(DispatchPlans.belongs(train.id, branch) && !DispatchPlans.belongs(train.id, main), "The approach belongs to the branch");
            try {
                LineDispatch.routes = List.of(new LineDispatch.Route(main.route, "Main line", 0x305080),
                    new LineDispatch.Route(branch.route, "Branch line", 0x408060));
                var snapshot = TrainSnapshot.create(train, new TrainJourney(), 0, new StationDoors(), new StationNames());
                var calls = snapshot.getAsJsonObject("schedule").getAsJsonArray("stops");
                helper.assertTrue(calls.size() == 4
                        && calls.get(0).getAsJsonObject().get("outgoingColor").getAsString().equals("#408060")
                        && calls.get(1).getAsJsonObject().get("outgoingColor").getAsString().equals("#305080")
                        && calls.get(2).getAsJsonObject().get("outgoingColor").getAsString().equals("#305080")
                        && calls.get(3).getAsJsonObject().get("outgoingColor").getAsString().equals("#408060"),
                    "The passenger route changes colour at the departing junction call in each direction");
            } finally {
                LineDispatch.routes = priorRoutes;
            }
            train.currentStation = track.b.id;
            train.runtime.state = ScheduleRuntime.State.POST_TRANSIT;
            helper.assertTrue(DispatchPlans.beforeDeparture(train), "A stale branch directive cannot release the train onto the main line");
            branch.stopped = true;
            restored.publish(lines);
            helper.assertTrue(DispatchPlans.belongs(train.id, main) && !DispatchPlans.beforeDeparture(train)
                    && train.runtime.schedule == schedule && DispatchPlans.stopAt(train, 3).equals(track.c.id),
                "The main line takes over without replacing the timetable or obeying a stop on the branch");
            main.powered = false;
            restored.publish(lines);
            helper.assertTrue(DispatchPlans.beforeDeparture(train), "The train stays at the junction when the receiving controller loses power");
            main.powered = true;
            train.runtime.currentEntry = 4;
            branch.stopped = false;
            restored.publish(lines);
            helper.assertTrue(DispatchPlans.belongs(train.id, branch) && !DispatchPlans.beforeDeparture(train), "The return handoff restores branch control");
        } finally {
            DispatchPlans.clear();
            DispatchPlans.get(level.getServer()).publish(DispatchData.get(level.getServer()));
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void routesDrawWithoutSchedulesAndUseNavigatorGroups(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "RouteOwner"));
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = UUID.randomUUID();
        line.powered = line.enabled = true;
        var lines = new DispatchData();
        lines.lines.put(line.computer, line);
        var saved = new DispatchPlans();
        var navigator = GlobalSettings.getInstance();
        var tag = navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName("Dispatch " + owner.toString().substring(0, 8)),
            player, Map.of("Single A", new StationTag.StationInfo("1"))));
        try (var track = new SingleTrackDispatchGameTests.Railway(helper)) {
            var input = new JsonObject();
            input.addProperty("service", "Rapid");
            input.addProperty("color", "aa4499");
            var stops = new JsonArray();
            List.of(track.a.id, track.b.id, track.c.id, track.b.id).forEach(id -> stops.add(id.toString()));
            input.add("stops", stops);
            var turnbacks = new JsonArray();
            turnbacks.add(0);
            turnbacks.add(2);
            input.add("turnbacks", turnbacks);
            helper.assertTrue(saved.edit(line, player, 0, "save", input) == Status.SAVED, "A round trip can be registered without a Create schedule");
            DispatchTracks.refresh(lines, saved, 0);
            var diagram = DispatchTracks.diagram(line, List.of());
            helper.assertTrue(diagram.drawable() && diagram.columns() == 3 && diagram.stations().contains(tag.getTagName().get()),
                "The monitor reads physical links and the Navigator group with no trains: " + diagram.columns() + " columns, "
                    + diagram.segments().size() + " segments, " + diagram.stations() + " expected " + tag.getTagName().get()
                    + "; candidate " + DispatchTracks.stationOption(track.a));
            helper.assertTrue(DispatchTracks.stationOption(track.a).contains(" · 1"), "The editor gets platform numbers from Navigator");
            var plan = saved.definitions(line).getFirst();
            helper.assertTrue(plan.passengerTerminus(1) == 2 && plan.passengerTerminus(3) == 0, "The destination is the next marked turnback in each direction");

            for (var signal : List.of(track.enterWest, track.exitWest, track.enterEast, track.exitEast)) {
                signal.blockEntities.getFirst().put(BlockPos.ZERO, false);
                signal.blockEntities.getSecond().put(BlockPos.ZERO, false);
            }
            var section = new DispatchTracks.Section(UUID.randomUUID(), track.a.id, track.c.id, DispatchTracks.Mode.SINGLE, null);
            var invalid = new DispatchTracks.Section(UUID.randomUUID(), track.a.id, track.c.id, DispatchTracks.Mode.REFUGE, BlockPos.ZERO);
            var edit = new JsonObject();
            edit.add("track", invalid.json());
            helper.assertTrue(saved.edit(line, player, 1, "track_save", edit) == Status.TRACK_VIA,
                "A waypoint away from both rails cannot be registered");
            var wrongWay = new DispatchTracks.Section(UUID.randomUUID(), track.c.id, track.a.id, DispatchTracks.Mode.DOUBLE, null);
            edit.add("track", wrongWay.json());
            helper.assertTrue(saved.edit(line, player, 1, "track_save", edit) == Status.TRACK_APPROACH
                    && saved.revision(line) == 1 && saved.tracks(line).isEmpty(),
                "Selecting a platform that faces the other way rejects the edit without changing the saved configuration");
            edit.add("track", section.json());
            helper.assertTrue(saved.edit(line, player, 1, "track_save", edit) == Status.SAVED, "The board can register graph-backed single track");
            var restored = DispatchPlans.load(saved.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            helper.assertTrue(restored.tracks(line).equals(List.of(section)) && restored.definitions(line).getFirst().turnbacks().equals(java.util.Set.of(0, 2)),
                "Track type and turnbacks survive a world reload");
            DispatchTracks.refresh(lines, restored, 5);
            diagram = DispatchTracks.diagram(line, List.of());
            helper.assertTrue(diagram.segments().stream().anyMatch(segment -> segment.lane() == DispatchDiagram.SINGLE) && !diagram.signals().isEmpty(),
                "The authored single line and real Create signals are shown");
            var key = DispatchTracks.Key.of(line);
            var single = DispatchTracks.singleSections(key, track.a.id, track.b.id);
            helper.assertTrue(!single.isEmpty() && DispatchTracks.configured(key, track.a.id, track.b.id),
                "A stopping leg using part of the single line is also metered");
            var controller = new SingleTrackDispatch();
            var blocker = track.train(track.b);
            track.westSpan.trains.add(blocker);
            controller.refresh(DispatchTracks.singlePlan(), 5);
            var train = new Train(UUID.randomUUID(), owner, track.graph, List.of(), List.of(), true, 0);
            train.currentStation = track.a.id;
            track.trains.add(train);
            Create.RAILWAYS.trains.put(train.id, train);
            helper.assertTrue(controller.hold(train, single, track.stop(track.b), true, 6),
                "An occupied physical block holds an authored departure");
            var assignment = new JsonObject();
            assignment.addProperty("id", plan.id().toString());
            assignment.addProperty("train", train.id.toString());
            helper.assertTrue(restored.edit(line, player, 2, "assign", assignment) == Status.SAVED, "The service accepts the train");
            var assigned = restored.snapshot(line, player, train.id).getAsJsonArray("plans").get(0).getAsJsonObject().getAsJsonArray("assigned");
            helper.assertTrue(assigned.size() == 1 && assigned.get(0).getAsJsonObject().get("id").getAsString().equals(train.id.toString()),
                "The editor lists assigned trains even before giving them a schedule");
            var schedule = DispatchPlans.compile(plan, train, line.dimension);
            train.runtime.setSchedule(schedule, false);
            train.runtime.currentEntry = 3;
            train.runtime.state = ScheduleRuntime.State.IN_TRANSIT;
            restored.publish(lines);
            helper.assertTrue(RailServices.sign(train.id).destination().equals(track.c.name), "En route, the display shows the upcoming turnback");
            train.runtime.state = ScheduleRuntime.State.POST_TRANSIT;
            restored.publish(lines);
            helper.assertTrue(RailServices.sign(train.id).destination().equals(tag.getTagName().get()), "At the turnback the next direction becomes the destination");
        } finally {
            navigator.removeStationTag(tag.getId());
            DispatchTracks.clear();
            DispatchPlans.get(level.getServer()).publish(DispatchData.get(level.getServer()));
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void sameServiceCanUseMiddleOrOuterTurnbackPlatform(GameTestHelper helper) {
        checkTurnbackPlatform(helper, 0, DispatchDiagram.SINGLE, false);
        checkTurnbackPlatform(helper, 0, DispatchDiagram.SINGLE, true);
        checkTurnbackPlatform(helper, 24, DispatchDiagram.IN_LOOP, false);
        helper.succeed();
    }

    private static void checkTurnbackPlatform(GameTestHelper helper, int bayZ, int expectedLane, boolean secondConnection) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "ShortTurnOwner"));
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = UUID.randomUUID();
        line.powered = line.enabled = true;
        var lines = new DispatchData();
        lines.lines.put(line.computer, line);
        var saved = new DispatchPlans();
        var navigator = GlobalSettings.getInstance();
        var tag = navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName("Branch Centre " + bayZ), player,
            Map.of("Branch B up " + bayZ, new StationTag.StationInfo("1"), "Branch B bay " + bayZ, new StationTag.StationInfo("2"),
                "Branch B down " + bayZ, new StationTag.StationInfo("3"))));
        var trains = new java.util.ArrayList<UUID>();
        try (var track = new DiscoveryRailway(helper)) {
            var westEnd = track.node(-155, 0);
            var west = track.node(-98, 0);
            var east = track.node(56, 0);
            var eastEnd = track.node(109, 0);
            var upIn = track.node(-47, -12);
            var upOut = track.node(6, -12);
            var downIn = track.node(-47, 12);
            var downOut = track.node(6, 12);
            var bayIn = track.node(-39, bayZ);
            var bayEnd = track.node(5, bayZ);
            UUID westBlock = track.block(), eastBlock = track.block(), upBlock = track.block(), downBlock = track.block(), bayBlock = track.block();
            track.connect(westEnd, west, westBlock);
            UUID upperConnector = track.block();
            UUID lowerConnector = track.block();
            if (secondConnection) {
                var upperApproach = track.node(-69, -12);
                var upperSwitch = track.node(-64, -12);
                var lowerApproach = track.node(-69, 12);
                var lowerSwitch = track.node(-64, 12);
                track.connect(west, upperApproach, westBlock);
                track.connect(upperApproach, upperSwitch, westBlock);
                track.connect(upperSwitch, upIn, upBlock);
                track.connect(west, lowerApproach, westBlock);
                track.connect(lowerApproach, lowerSwitch, westBlock);
                track.connect(lowerSwitch, downIn, downBlock);
                track.connect(upperSwitch, bayIn, upperConnector);
                track.connect(lowerSwitch, bayIn, lowerConnector);
            } else {
                track.connect(west, upIn, westBlock);
                track.connect(west, downIn, westBlock);
                track.connect(west, bayIn, westBlock);
            }
            track.connect(upIn, upOut, upBlock);
            track.connect(upOut, east, eastBlock);
            track.connect(downIn, downOut, downBlock);
            track.connect(downOut, east, eastBlock);
            track.connect(east, eastEnd, eastBlock);
            track.connect(bayIn, bayEnd, bayBlock);
            var a = track.station(west, westEnd, 24, "Branch A " + bayZ);
            var up = track.station(upIn, upOut, 26, "Branch B up " + bayZ);
            var c = track.station(east, eastEnd, 23, "Branch C " + bayZ);
            var down = track.station(downOut, downIn, 27, "Branch B down " + bayZ);
            var bay = track.station(bayIn, bayEnd, 31, "Branch B bay " + bayZ);
            var bad = track.station(bayEnd, bayIn, 9, "Wrong way " + bayZ);
            DispatchTracks.refresh(lines, saved, 10);
            var full = operatingPattern("Local", List.of(a, up, c, down), 0, 2);
            helper.assertTrue(saved.edit(line, player, 0, "save", full) == Status.SAVED, "Save the full A–B–C round trip");
            var root = saved.definitions(line).getFirst();
            var invalid = operatingPattern("Unrelated", List.of(a, bad), 0, 1);
            invalid.addProperty("parent", root.id().toString());
            invalid.addProperty("variant", "Wrong direction");
            helper.assertTrue(saved.edit(line, player, saved.revision(line), "save", invalid) == Status.SHORT_UNREACHABLE,
                "Reject a disconnected approach at a bay whose station faces the buffer stop");
            var shortened = operatingPattern("Unrelated", List.of(a, bay), 0, 1);
            shortened.addProperty("parent", root.id().toString());
            shortened.addProperty("variant", "B short turn");
            var status = saved.edit(line, player, saved.revision(line), "save", shortened);
            helper.assertTrue(status == Status.SAVED, "Save a short turn using the sibling platform: " + status);
            helper.assertTrue(saved.edit(line, player, saved.revision(line), "save", shortened) == Status.SHORT_DUPLICATE,
                "Reject duplicate short-turn names within a service");
            var savedVariant = saved.definitions(line).getLast();
            helper.assertTrue(savedVariant.serviceId().equals(root.id()) && savedVariant.reverses().equals(java.util.Set.of(1)),
                "Both schedules share a service, only the intermediate terminus forces reversal");
            var removal = new JsonObject();
            removal.addProperty("id", root.id().toString());
            helper.assertTrue(saved.edit(line, player, saved.revision(line), "delete", removal) == Status.SHORT_PARENT_IN_USE,
                "Removing a service cannot orphan its short-turn assignments");
            full.addProperty("id", root.id().toString());
            full.addProperty("service", "New Local");
            full.addProperty("color", "197062");
            helper.assertTrue(saved.edit(line, player, saved.revision(line), "save", full) == Status.SAVED, "Rename the shared passenger service");
            var fullTrain = new Train(UUID.randomUUID(), owner, track.graph, List.of(), List.of(), true, 0);
            var carriage = new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, new CompoundTag()), null, 0);
            carriage.presentConductors = Couple.create(true, true);
            carriage.getDimensional(level.dimension());
            var shortTrain = new Train(UUID.randomUUID(), owner, track.graph, List.of(carriage), List.of(), true, 0);
            for (var train : List.of(fullTrain, shortTrain)) {
                trains.add(train.id);
                Create.RAILWAYS.trains.put(train.id, train);
                var assignment = new JsonObject();
                assignment.addProperty("id", (train == fullTrain ? root.id() : savedVariant.id()).toString());
                assignment.addProperty("train", train.id.toString());
                helper.assertTrue(saved.edit(line, player, saved.revision(line), "assign", assignment) == Status.SAVED, "Assign each train to its own pattern");
            }
            var restored = DispatchPlans.load(saved.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            DispatchTracks.refresh(lines, restored, 20);
            var diagram = DispatchTracks.diagram(line, List.of());
            var branch = diagram.platforms().stream().filter(platform -> platform.reversal() && platform.name().equals(tag.getTagName().get())).findFirst();
            if (secondConnection) {
                helper.assertTrue(diagram.physicalLayout() && branch.isPresent(), "Use the physical diagram for the bay with two connections");
                float lane = branch.orElseThrow().lane();
                var connectors = diagram.links().stream().filter(link -> upperConnector.equals(link.block()) || lowerConnector.equals(link.block()))
                    .filter(link -> link.lane0() == lane || link.lane1() == lane).map(DispatchDiagram.Link::block).distinct().toList();
                helper.assertTrue(connectors.size() == 2, "A genuine connector is drawn from each side of the middle bay: " + diagram.links());
            } else {
                helper.assertTrue(diagram.columns() == 3 && branch.isPresent() && branch.get().lane() == expectedLane
                        && diagram.links().stream().anyMatch(link -> link.lane0() == expectedLane || link.lane1() == expectedLane),
                    "Display the actual bay beside or between the main tracks: " + diagram.platforms() + " / " + diagram.links());
            }
            var plans = restored.definitions(line);
            fullTrain.runtime.setSchedule(DispatchPlans.compile(plans.getFirst(), fullTrain, line.dimension), false);
            shortTrain.runtime.setSchedule(DispatchPlans.compile(plans.getLast(), shortTrain, line.dimension), false);
            fullTrain.runtime.currentEntry = shortTrain.runtime.currentEntry = 2;
            restored.publish(lines);
            var all = RailServices.sign(fullTrain.id);
            var shortTurn = RailServices.sign(shortTrain.id);
            helper.assertTrue(all.id().equals(shortTurn.id()) && all.name().equals("New Local") && all.color() == shortTurn.color()
                    && all.destination().equals(c.name) && shortTurn.destination().equals(tag.getTagName().get()),
                "Announcements show one service and each train's own destination after reload: " + all + " / " + shortTurn);
            var edge = track.graph.getConnectionsFrom(track.graph.locateNode(bayIn)).get(track.graph.locateNode(bayEnd));
            var lead = carriage.getLeadingPoint();
            lead.node1 = edge.node1;
            lead.node2 = edge.node2;
            lead.edge = edge;
            lead.position = 31;
            var tail = carriage.getTrailingPoint();
            tail.node1 = edge.node1;
            tail.node2 = edge.node2;
            tail.edge = edge;
            tail.position = 29;
            shortTrain.currentStation = bay.id;
            shortTrain.runtime.state = ScheduleRuntime.State.POST_TRANSIT;
            restored.publish(lines);
            helper.assertTrue(RailServices.sign(shortTrain.id).destination().equals(a.name),
                "After reaching the short-turn terminus the display announces the return destination");
            shortTrain.runtime.currentEntry = 1;
            shortTrain.runtime.state = ScheduleRuntime.State.PRE_TRANSIT;
            var path = DispatchPlans.navigate(shortTrain.runtime, a.id);
            helper.assertTrue(path != null && path.distance < 0 && path.destination == a, "The bay leaves with the opposite leading end towards A");
            carriage.presentConductors = Couple.create(true, false);
            helper.assertTrue(DispatchPlans.navigate(shortTrain.runtime, a.id) == null, "No reversal without the other driving cab");
        } finally {
            trains.forEach(Create.RAILWAYS.trains::remove);
            navigator.removeStationTag(tag.getId());
            DispatchPlans.clear();
            DispatchPlans.get(level.getServer()).publish(DispatchData.get(level.getServer()));
        }
    }

    @GameTest(template = "test_empty")
    public static void fourDirectionalTracksStaySeparateAfterReload(GameTestHelper helper) {
        multiTrackDiagram(helper, true, false);
    }

    @GameTest(template = "test_empty")
    public static void passOnlyTracksAreDrawnWithoutPlatformsAndCannotBeStops(GameTestHelper helper) {
        multiTrackDiagram(helper, false, true);
    }

    @GameTest(template = "test_empty")
    public static void stationCanHaveSixParallelTracks(GameTestHelper helper) {
        multiTrackDiagram(helper, true, true);
    }

    private static void multiTrackDiagram(GameTestHelper helper, boolean quadruple, boolean outerPlatforms) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "MultiTrackOwner"));
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = UUID.randomUUID();
        line.powered = line.enabled = true;
        var lines = new DispatchData();
        lines.lines.put(line.computer, line);
        var saved = new DispatchPlans();
        var navigator = GlobalSettings.getInstance();
        var tagIds = new java.util.ArrayList<UUID>();
        var names = new java.util.ArrayList<java.util.Map<String, StationTag.StationInfo>>();
        for (int i = 0; i < 3; i++) {
            names.add(new java.util.LinkedHashMap<>());
        }
        String prefix = quadruple ? outerPlatforms ? "Six Track" : "Quad" : "Bypass";
        var stops = new java.util.ArrayList<GlobalStation>();
        var outer = new java.util.ArrayList<GlobalStation>();
        var passOnly = new java.util.ArrayList<GlobalStation>();
        var signalBlocks = new java.util.HashSet<UUID>();
        try (var track = new DiscoveryRailway(helper)) {
            int tracks = quadruple ? 4 : 2;
            for (int i = 0; i < tracks; i++) {
                int z = quadruple ? 6 * i - 9 : 6 * i - 3;
                var left = track.node(0, z);
                var split = track.node(45, z);
                var join = track.node(215, z);
                var right = track.node(260, z);
                UUID block = track.block();
                signalBlocks.add(block);
                track.connect(left, split, block);
                track.connect(split, join, block);
                track.connect(join, right, block);
                boolean eastbound = i % 2 == 0;
                var a = eastbound ? track.station(left, split, 15, prefix + " A " + i) : track.station(split, left, 30, prefix + " A " + i);
                var b = eastbound ? track.station(split, join, 80, prefix + " B " + i) : track.station(join, split, 90, prefix + " B " + i);
                var c = eastbound ? track.station(join, right, 25, prefix + " C " + i) : track.station(right, join, 20, prefix + " C " + i);
                names.get(0).put(a.name, new StationTag.StationInfo(Integer.toString(i + 1)));
                names.get(1).put(b.name, new StationTag.StationInfo(Integer.toString(i + 1)));
                names.get(2).put(c.name, new StationTag.StationInfo(Integer.toString(i + 1)));
                var kind = quadruple ? DispatchTracks.Mode.QUADRUPLE : DispatchTracks.Mode.THROUGH;
                var from = eastbound ? a : c;
                var to = eastbound ? c : a;
                saveTrack(helper, saved, line, player, from, to, kind, null);
                stops.add(from);
                if (outerPlatforms && (i == 0 || i == tracks - 1)) {
                    passOnly.add(b);
                    int side = z < 0 ? z - 10 : z + 10;
                    var out = track.node(85, side);
                    var in = track.node(175, side);
                    UUID platformBlock = track.block();
                    track.connect(split, out, platformBlock);
                    track.connect(out, in, platformBlock);
                    track.connect(in, join, platformBlock);
                    var platform = eastbound ? track.station(out, in, 40, prefix + " platform " + i)
                        : track.station(in, out, 50, prefix + " platform " + i);
                    names.get(1).put(platform.name, new StationTag.StationInfo(Integer.toString(i + 3)));
                    outer.add(platform);
                    var via = BlockPos.containing(track.origin.add(130, 0, side));
                    saveTrack(helper, saved, line, player, from, to, DispatchTracks.Mode.REFUGE, via);
                }
                stops.add(to);
            }
            for (int i = 0; i < names.size(); i++) {
                var tag = navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName(prefix + " " + (char) ('A' + i)), player, names.get(i)));
                tagIds.add(tag.getId());
            }
            DispatchTracks.refresh(lines, saved, 10);
            if (outerPlatforms) {
                var used = operatingPattern("Conflict", List.of(stops.get(0), passOnly.getFirst(), stops.get(1)), 0, 2);
                helper.assertTrue(saved.edit(line, player, saved.revision(line), "save", used) == Status.SAVED, "Set up an existing through-track stop");
                var rank = new JsonObject();
                rank.addProperty("station", passOnly.getFirst().id.toString());
                rank.addProperty("rank", DispatchPlatforms.PASS_ONLY);
                helper.assertTrue(saved.edit(line, player, saved.revision(line), "platform_rank", rank) == Status.PASS_ONLY_IN_USE,
                    "Changing to pass-only cannot invalidate an existing service");
                var remove = new JsonObject();
                remove.addProperty("id", saved.definitions(line).getFirst().id().toString());
                helper.assertTrue(saved.edit(line, player, saved.revision(line), "delete", remove) == Status.SAVED, "Remove the old stop order");
                passOnly.forEach(station -> setPlatformRank(helper, saved, line, player, station, DispatchPlatforms.PASS_ONLY));
                helper.assertTrue(saved.edit(line, player, saved.revision(line), "save", used) == Status.PASS_ONLY_STOP,
                    "A pass-only track is rejected as a direct scheduled stop");
            }
            var restored = DispatchPlans.load(saved.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            DispatchTracks.refresh(lines, restored, 20);
            restored.publish(lines);
            var diagram = DispatchTracks.diagram(line, List.of());
            helper.assertTrue(diagram.physicalLayout() && diagram.columns() == 3 && DispatchDiagram.load(diagram.save()).equals(diagram),
                "The rail layout and lane positions reach the client after a reload: " + diagram.stations());
            var atB = diagram.platforms().stream().filter(platform -> platform.name().equals(prefix + " B")).toList();
            helper.assertTrue(atB.stream().map(DispatchDiagram.Platform::lane).distinct().count() == tracks,
                "Draw exactly the stopping platforms at the station: " + atB);
            helper.assertTrue(diagram.segments().stream().filter(segment -> segment.x0() < 1 && segment.x1() > 1)
                    .map(DispatchDiagram.Segment::lane).distinct().count() == tracks + outer.size(),
                "Keep each physical rail distinct through the middle station: " + diagram.segments());
            if (outerPlatforms) {
                float top = atB.stream().map(DispatchDiagram.Platform::lane).min(Float::compare).orElseThrow();
                float bottom = atB.stream().map(DispatchDiagram.Platform::lane).max(Float::compare).orElseThrow();
                helper.assertTrue(diagram.segments().stream().anyMatch(segment -> segment.lane() > top && segment.lane() < bottom
                        && signalBlocks.contains(segment.block())) && diagram.links().size() >= 4,
                    "The two inner tracks have no platforms and the outer tracks connect at their actual switches");
                var key = DispatchTracks.Key.of(line);
                helper.assertTrue(passOnly.stream().allMatch(station -> DispatchPlatforms.rank(key, station.id) == 0)
                    && outer.stream().allMatch(station -> DispatchPlatforms.rank(key, station.id) == 1),
                    "Pass-only rules do not disable unassigned platforms at the same station");
                var paths = DispatchTracks.forecastPaths(key, track.graph, stops.get(0).id, stops.get(1).id, line.dimension);
                var through = DispatchTracks.points(track.graph, passOnly.getFirst());
                helper.assertTrue(paths.stream().anyMatch(path -> through.stream().anyMatch(point -> path.progress(point) >= 0)),
                    "The registered through route still guides a train that does not stop at the intermediate station");
            }
        } finally {
            tagIds.forEach(navigator::removeStationTag);
            DispatchPlans.clear();
            DispatchPlans.get(level.getServer()).publish(DispatchData.get(level.getServer()));
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void asymmetricStationShowsDoorSidesAndUnassignedPlatformTracks(GameTestHelper helper) {
        asymmetricStation(helper, false);
    }

    @GameTest(template = "test_empty")
    public static void westboundRegistrationStillDrawsNorthAboveTheMainLine(GameTestHelper helper) {
        asymmetricStation(helper, true);
    }

    @GameTest(template = "test_empty")
    public static void longRouteDiscoversBothMainsAndPassingTracksFromOneRegistration(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "LongLineOwner"));
        var lines = new DispatchData();
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = UUID.randomUUID();
        line.powered = true;
        lines.lines.put(line.computer, line);
        var saved = new DispatchPlans();
        var navigator = GlobalSettings.getInstance();
        var tags = new java.util.ArrayList<UUID>();
        try (var outbound = new DiscoveryRailway(helper); var inbound = new DiscoveryRailway(helper)) {
            var a = outbound.node(-32, 0);
            var afterA = outbound.node(32, 0);
            var split = outbound.node(1040, 0);
            var beforeB = outbound.node(1199, 0);
            var afterB = outbound.node(1201, 0);
            var join = outbound.node(1360, 0);
            var beforeC = outbound.node(2368, 0);
            var c = outbound.node(2432, 0);
            var inSiding = outbound.node(1110, -14);
            var outSiding = outbound.node(1290, -14);
            UUID outwardBlock = outbound.block(), sidingBlock = outbound.block(), inwardBlock = inbound.block();
            var main = List.of(a, afterA, split, beforeB, afterB, join, beforeC, c);
            for (int i = 1; i < main.size(); i++) {
                outbound.connect(main.get(i - 1), main.get(i), outwardBlock);
            }
            outbound.connect(split, inSiding, sidingBlock);
            outbound.connect(inSiding, outSiding, sidingBlock);
            outbound.connect(outSiding, join, sidingBlock);
            var start = outbound.station(a, afterA, 32, "Long A 1");
            var middle = outbound.station(beforeB, afterB, 1, "Long B 1");
            var siding = outbound.station(inSiding, outSiding, 90, "Long B 3");
            var end = outbound.station(beforeC, c, 32, "Long C 1");

            // The opposite main has no crossover at these stations and may be in a separate Create graph.
            var backA = inbound.node(-32, 8);
            var afterBackA = inbound.node(32, 8);
            var beforeBackB = inbound.node(1160, 8);
            var afterBackB = inbound.node(1240, 8);
            var beforeBackC = inbound.node(2368, 8);
            var backC = inbound.node(2432, 8);
            var returnMain = List.of(backA, afterBackA, beforeBackB, afterBackB, beforeBackC, backC);
            for (int i = 1; i < returnMain.size(); i++) {
                inbound.connect(returnMain.get(i - 1), returnMain.get(i), inwardBlock);
            }
            var backStart = inbound.station(afterBackA, backA, 34, "Long A 2");
            var backMiddle = inbound.station(afterBackB, beforeBackB, 42, "Long B 2");
            var backEnd = inbound.station(backC, beforeBackC, 34, "Long C 2");
            var detachedStart = inbound.node(2370, 32);
            var detachedEnd = inbound.node(2420, 32);
            inbound.connect(detachedStart, detachedEnd, inbound.block());
            var detached = inbound.station(detachedStart, detachedEnd, 22, "Long C 3");

            var branch = outbound.node(1520, -55);
            UUID branchBlock = outbound.block();
            outbound.connect(join, branch, branchBlock);
            outbound.station(join, branch, 130, "Unrelated branch station");
            var groups = Map.of("Long A", List.of(start, backStart), "Long B", List.of(middle, backMiddle, siding),
                "Long C", List.of(end, backEnd, detached));
            groups.forEach((label, group) -> {
                var names = new java.util.LinkedHashMap<String, StationTag.StationInfo>();
                group.forEach(station -> names.put(station.name, new StationTag.StationInfo(Integer.toString(names.size() + 1))));
                tags.add(navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName(label), player, names)).getId());
            });
            saveTrack(helper, saved, line, player, start, end, DispatchTracks.Mode.DOUBLE, null);
            DispatchTracks.refresh(lines, saved, 0);
            var diagram = DispatchTracks.diagram(line, List.of());
            helper.assertTrue(diagram.physicalLayout() && diagram.stations().equals(List.of("Long A", "Long B", "Long C")),
                "The physical diagram lists the three station groups without the unrelated branch");
            for (float x : new float[] {.5f, 1.5f}) {
                var tracks = diagram.segments().stream().filter(segment -> segment.x0() <= x && segment.x1() >= x).toList();
                helper.assertTrue(tracks.stream().map(DispatchDiagram.Segment::lane).distinct().count() == 2
                        && tracks.stream().anyMatch(segment -> inwardBlock.equals(segment.block()))
                        && tracks.stream().anyMatch(segment -> outwardBlock.equals(segment.block())),
                    "Each interval shows two level tracks with their own real signal blocks: " + tracks);
            }
            var platforms = diagram.platforms().stream().filter(platform -> platform.name().equals("Long B")).toList();
            helper.assertTrue(platforms.size() == 3 && platforms.stream().map(DispatchDiagram.Platform::lane).distinct().count() == 3,
                "The waiting track has its own platform even when the turnouts are outside the local connector search");
            helper.assertTrue(platforms.stream().allMatch(platform -> platform.x1() - platform.x0() > .15f),
                "Platform bands stay legible even if a station block is on a very short graph edge");
            helper.assertTrue(diagram.links().stream().filter(link -> sidingBlock.equals(link.block())
                    && Math.abs(link.lane0() - link.lane1()) > .5).count() == 2
                    && diagram.links().stream().noneMatch(link -> branchBlock.equals(link.block())),
                "Show both waiting track turnouts and leave the unrelated branch off this route");
            helper.assertTrue(!DispatchTracks.configured(DispatchTracks.Key.of(line), backEnd.id, backMiddle.id),
                "Reading the other main for the diagram does not register it for navigation");
            var old = saved.tracks(line).getFirst();
            var legacy = saved.save(new CompoundTag(), level.registryAccess());
            var list = new ListTag();
            list.add(net.minecraft.nbt.StringTag.valueOf(old.savedJson().toString()));
            legacy.getList("TrackLayouts", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).put("Sections", list);
            helper.assertTrue(DispatchPlans.load(legacy, level.registryAccess()).tracks(line).equals(List.of(old)),
                "A saved section in the older single-platform format still loads");
            var paired = new DispatchTracks.Section(old.id(), List.of(start.id, backStart.id), List.of(end.id, backEnd.id),
                DispatchTracks.Mode.SINGLE, null, true, Map.of(), List.of(), Map.of());
            var edit = new JsonObject();
            var wrongGroup = new DispatchTracks.Section(old.id(), List.of(start.id, middle.id), paired.ends(), paired.mode(),
                null, true, Map.of(), List.of(), Map.of());
            edit.add("track", wrongGroup.json());
            helper.assertTrue(saved.edit(line, player, saved.revision(line), "track_save", edit) == Status.TRACK_ENDPOINT_GROUP,
                "Do not group platforms from different stations into one end");
            var unreachable = new DispatchTracks.Section(old.id(), paired.starts(), List.of(end.id, backEnd.id, detached.id), paired.mode(),
                null, true, Map.of(), List.of(), Map.of());
            edit.add("track", unreachable.json());
            helper.assertTrue(saved.edit(line, player, saved.revision(line), "track_save", edit) == Status.TRACK_ENDPOINT_UNCONNECTED
                    && saved.tracks(line).equals(List.of(old)),
                "An unreachable platform rejects the edit without replacing the saved section");
            edit.add("track", paired.json());
            helper.assertTrue(saved.edit(line, player, saved.revision(line), "track_save", edit) == Status.SAVED,
                "A section can use both starts and both ends even when only two of the four combinations are connected");
            var restored = DispatchPlans.load(saved.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            var section = restored.tracks(line).getFirst();
            helper.assertTrue(section.starts().equals(paired.starts()) && section.ends().equals(paired.ends()) && section.pairReversals().size() == 2,
                "The selected platforms and only their connected pairs survive loading");
            DispatchTracks.refresh(lines, restored, 20);
            helper.assertTrue(DispatchTracks.endpointPlatforms(DispatchTracks.Key.of(line), start.id).contains(backStart.id)
                    && DispatchTracks.endpointPlatforms(DispatchTracks.Key.of(line), end.id).contains(backEnd.id),
                "Either end can offer multiple platforms to the dispatcher");
        } finally {
            tags.forEach(navigator::removeStationTag);
            DispatchPlans.clear();
        }
        helper.succeed();
    }

    private static void asymmetricStation(GameTestHelper helper, boolean westFirst) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "AsymmetricStationOwner"));
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = UUID.randomUUID();
        line.powered = line.enabled = true;
        var lines = new DispatchData();
        lines.lines.put(line.computer, line);
        var saved = new DispatchPlans();
        var navigator = GlobalSettings.getInstance();
        var tags = new java.util.ArrayList<UUID>();
        String middle = "中央";
        try (var track = new DiscoveryRailway(helper)) {
            var a = track.node(0, -4);
            var split = track.node(30, -4);
            var stubSplit = track.node(60, -4);
            var before = track.node(90, -4);
            var after = track.node(160, -4);
            var join = track.node(205, -4);
            var cEnd = track.node(270, -4);
            UUID main = track.block();
            track.connect(a, split, main);
            track.connect(split, stubSplit, main);
            track.connect(stubSplit, before, main);
            track.connect(before, after, main);
            track.connect(after, join, main);
            track.connect(join, cEnd, main);
            var west = track.station(a, split, 15, "Asymmetric A1");
            var island = track.station(before, after, 30, "Asymmetric B1");
            var east = track.station(join, cEnd, 50, "Asymmetric C1");

            var lowerA = track.node(0, 4);
            var lowerFrom = track.node(90, 4);
            var lowerTo = track.node(160, 4);
            var lowerC = track.node(270, 4);
            UUID plain = track.block();
            track.connect(lowerA, lowerFrom, plain);
            track.connect(lowerFrom, lowerTo, plain);
            track.connect(lowerTo, lowerC, plain);
            var westBack = track.station(lowerFrom, lowerA, 75, "Asymmetric A2");
            var closedDoors = track.station(lowerTo, lowerFrom, 40, "Asymmetric B2");
            var eastBack = track.station(lowerC, lowerTo, 15, "Asymmetric C2");

            var loopFrom = track.node(78, -13);
            var loopTo = track.node(163, -13);
            UUID loop = track.block();
            track.connect(split, loopFrom, loop);
            track.connect(loopFrom, loopTo, loop);
            track.connect(loopTo, join, loop);
            var otherIsland = track.station(loopFrom, loopTo, 42, "Asymmetric B3");
            var stubFrom = track.node(106, -24);
            var stubTo = track.node(149, -24);
            UUID stub = track.block();
            track.connect(stubSplit, stubFrom, stub);
            track.connect(stubFrom, stubTo, stub);
            var twoSides = track.station(stubFrom, stubTo, 14, "Asymmetric B4");

            var yard = track.node(160, 28);
            UUID unrelated = track.block();
            track.connect(lowerFrom, yard, unrelated);
            track.station(lowerFrom, yard, 30, "Unrelated yard");
            var groups = Map.of("西口", List.of(west, westBack), middle, List.of(island, closedDoors, otherIsland, twoSides), "東口", List.of(east, eastBack));
            groups.forEach((label, platforms) -> {
                var names = new java.util.LinkedHashMap<String, StationTag.StationInfo>();
                platforms.forEach(station -> names.put(station.name, new StationTag.StationInfo(Integer.toString(names.size() + 1))));
                tags.add(navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName(label), player, names)).getId());
            });
            if (westFirst) {
                saveTrack(helper, saved, line, player, eastBack, westBack, DispatchTracks.Mode.DOUBLE, null);
                saveTrack(helper, saved, line, player, west, east, DispatchTracks.Mode.DOUBLE, null);
            } else {
                saveTrack(helper, saved, line, player, west, east, DispatchTracks.Mode.DOUBLE, null);
                saveTrack(helper, saved, line, player, eastBack, westBack, DispatchTracks.Mode.DOUBLE, null);
            }
            DispatchTracks.refresh(lines, saved, 10);

            var modes = new java.util.HashMap<>(Map.of(island.id, DoorControl.NORTH, otherIsland.id, DoorControl.SOUTH,
                twoSides.id, DoorControl.ALL, closedDoors.id, DoorControl.NONE));
            var diagram = DispatchTracks.diagram(line, List.of(), rememberedDoors(level, modes));
            helper.assertTrue(diagram.physicalLayout() && diagram.stations().equals(List.of("西口", middle, "東口")),
                "The physical layout uses an east-facing axis for either registration order");
            var platforms = diagram.platforms().stream().filter(platform -> platform.name().equals(middle))
                .sorted(java.util.Comparator.comparingDouble(DispatchDiagram.Platform::lane)).toList();
            helper.assertTrue(platforms.stream().map(DispatchDiagram.Platform::sides).toList().equals(List.of(
                    DispatchDiagram.PLATFORM_BOTH, DispatchDiagram.PLATFORM_BELOW, DispatchDiagram.PLATFORM_ABOVE, DispatchDiagram.PLATFORM_NONE)),
                "Each physical platform uses its door direction, including both and none: " + platforms);
            helper.assertTrue(diagram.segments().stream().anyMatch(segment -> stub.equals(segment.block()))
                    && diagram.segments().stream().anyMatch(segment -> loop.equals(segment.block()))
                    && diagram.links().stream().noneMatch(link -> unrelated.equals(link.block())),
                "Draw the connected siding and buffer track without assigning them to a train or including the yard");
            var decoded = DispatchDiagram.load(diagram.save());
            helper.assertTrue(decoded.equals(diagram), "Platform sides and the asymmetric rails reach the client");
            var panel = new DispatchPanel("非対称配線", 0x147869, "running", "08:10", true, 120, true, false, false, 0, 1, 0, 20,
                List.of(), List.of(), decoded);
            var board = new DispatchLayout(panel, 6, 2, DispatchLayout.View.MONITOR);
            var row = board.diagramRows.getFirst();
            float islandGap = (row.y(platforms.get(1).lane()) + row.y(platforms.get(2).lane())) / 2;
            helper.assertTrue(board.unknownPlatformBars.size() == 4, "Stations with no cached door setting have neutral indicators");
            var islandBar = board.platformBars.stream().filter(box -> box.contains(row.x(1), islandGap)).findFirst().orElse(null);
            float left = row.x(Math.max(platforms.get(1).x0(), platforms.get(2).x0()));
            float right = row.x(Math.min(platforms.get(1).x1(), platforms.get(2).x1()));
            helper.assertTrue(board.platformBars.size() == 3 && islandBar != null
                    && Math.abs(islandBar.x() - left) < .0001f && Math.abs(islandBar.right() - right) < .0001f,
                "The facing sides use one rectangle across their common length, and the stub retains both sides");
            modes.put(island.id, DoorControl.SOUTH);
            modes.put(twoSides.id, DoorControl.EAST);
            var changed = DispatchTracks.diagram(line, List.of(), rememberedDoors(level, modes));
            var edited = changed.platforms().stream().filter(platform -> platform.name().equals(middle))
                .sorted(java.util.Comparator.comparingDouble(DispatchDiagram.Platform::lane)).toList();
            helper.assertTrue(edited.get(2).sides() == DispatchDiagram.PLATFORM_BELOW && edited.getFirst().sides() == DispatchDiagram.PLATFORM_NONE
                    && changed.segments().equals(diagram.segments()), "Door settings change live and a door facing along the rail adds no lateral band");
        } finally {
            tags.forEach(navigator::removeStationTag);
            DispatchPlans.clear();
        }
        helper.succeed();
    }

    private static StationDoors rememberedDoors(ServerLevel level, Map<UUID, DoorControl> modes) {
        var root = new CompoundTag();
        var entries = new ListTag();
        modes.forEach((station, mode) -> {
            var entry = new CompoundTag();
            entry.putUUID("Id", station);
            entry.putString("Mode", mode.name());
            entries.add(entry);
        });
        root.put("Stations", entries);
        return StationDoors.load(root, level.registryAccess());
    }

    private static void saveTrack(GameTestHelper helper, DispatchPlans plans, DispatchData.Line line, net.minecraft.world.entity.player.Player player,
                                  GlobalStation from, GlobalStation to, DispatchTracks.Mode mode, BlockPos via) {
        var setting = new JsonObject();
        var section = new DispatchTracks.Section(UUID.randomUUID(), from.id, to.id, mode, via, true, Map.of(), List.of());
        setting.add("track", section.json());
        var status = plans.edit(line, player, plans.revision(line), "track_save", setting);
        helper.assertTrue(status == Status.SAVED, "Register " + mode + " for " + from.name + ": " + status);
    }

    private static JsonObject operatingPattern(String service, List<GlobalStation> stations, int first, int last) {
        var input = new JsonObject();
        input.addProperty("service", service);
        input.addProperty("color", "32ab70");
        var stops = new JsonArray();
        stations.forEach(station -> stops.add(station.id.toString()));
        input.add("stops", stops);
        var turnbacks = new JsonArray();
        turnbacks.add(first);
        turnbacks.add(last);
        input.add("turnbacks", turnbacks);
        return input;
    }

    @GameTest(template = "test_empty")
    public static void priorityAtATerminusUsesAnotherPlatformAndLetsTheRapidLeaveFirst(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "TerminalOwner"));
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        var other = new DispatchData.Line(UUID.randomUUID(), owner, line.dimension, BlockPos.ZERO);
        line.route = UUID.randomUUID();
        other.route = UUID.randomUUID();
        line.powered = line.enabled = true;
        var lines = new DispatchData();
        lines.lines.put(line.computer, line);
        lines.lines.put(other.computer, other);
        var saved = new DispatchPlans();
        var navigator = GlobalSettings.getInstance();
        var tag = navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName("Priority Terminal"), player, Map.of(
            "Priority terminal main", new StationTag.StationInfo("1"), "Priority terminal refuge", new StationTag.StationInfo("2"),
            "Priority terminal reserve", new StationTag.StationInfo("3"), "Priority terminal other", new StationTag.StationInfo("4"))));
        var trains = new java.util.ArrayList<UUID>();
        try (var track = new DiscoveryRailway(helper)) {
            var approach = track.node(-110, 0);
            var junction = track.node(-55, 0);
            track.connect(approach, junction, track.block());
            var origin = track.station(junction, approach, 28, "Priority Start");
            var terminal = new java.util.ArrayList<GlobalStation>();
            var names = List.of("main", "refuge", "reserve", "other");
            for (int i = 0; i < names.size(); i++) {
                var start = track.node(-6, (i - 1) * 9);
                var end = track.node(40, (i - 1) * 9);
                track.connect(junction, start, track.block());
                track.connect(start, end, track.block());
                terminal.add(track.station(start, end, 24, "Priority terminal " + names.get(i)));
            }
            var section = new DispatchTracks.Section(UUID.randomUUID(), List.of(origin.id), terminal.subList(0, 3).stream().map(station -> station.id).toList(),
                DispatchTracks.Mode.DOUBLE, null, true, Map.of(), List.of(), Map.of());
            var edit = new JsonObject();
            edit.add("track", section.json());
            helper.assertTrue(saved.edit(line, player, saved.revision(line), "track_save", edit) == Status.SAVED,
                "Register three arriving platforms in one end of a section");
            DispatchTracks.refresh(lines, saved, 10);
            var platform = new JsonObject();
            platform.addProperty("station", terminal.get(3).id.toString());
            platform.addProperty("rank", 1);
            helper.assertTrue(saved.edit(other, player, saved.revision(other), "platform_rank", platform) == Status.SAVED,
                "Save the platform rank independently for the other line");
            var localInput = operatingPattern("Local", List.of(origin, terminal.getFirst()), 0, 1);
            var rapidInput = operatingPattern("Rapid", List.of(origin, terminal.getFirst()), 0, 1);
            rapidInput.addProperty("priority", "20");
            helper.assertTrue(saved.edit(line, player, saved.revision(line), "save", localInput) == Status.SAVED, "Save the local service");
            helper.assertTrue(saved.edit(line, player, saved.revision(line), "save", rapidInput) == Status.SAVED, "Save the rapid service");
            var restored = DispatchPlans.load(saved.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            DispatchTracks.refresh(lines, restored, 20);
            var localPlan = restored.definitions(line).stream().filter(plan -> plan.service().equals("Local")).findFirst().orElseThrow();
            var rapidPlan = restored.definitions(line).stream().filter(plan -> plan.service().equals("Rapid")).findFirst().orElseThrow();
            helper.assertTrue(rapidPlan.priority() == 20 && localPlan.priority() == 0, "Priorities survive save and load");
            var local = terminalTrain(track, terminal.getFirst().edgeLocation.getFirst(), terminal.getFirst().edgeLocation.getSecond(), 24, owner, .11f);
            var rapid = terminalTrain(track, approach, junction, 40, owner, 1f);
            for (var train : List.of(local, rapid)) {
                trains.add(train.id);
                Create.RAILWAYS.trains.put(train.id, train);
                var plan = train == local ? localPlan : rapidPlan;
                var assign = new JsonObject();
                assign.addProperty("id", plan.id().toString());
                assign.addProperty("train", train.id.toString());
                helper.assertTrue(restored.edit(line, player, restored.revision(line), "assign", assign) == Status.SAVED, "Assign each train");
                train.runtime.setSchedule(DispatchPlans.compile(plan, train, line.dimension), false);
            }
            var key = DispatchTracks.Key.of(line);
            helper.assertTrue(DispatchPlatforms.order(2, true) < DispatchPlatforms.order(1, true), "Yielding gives the refuge first choice");
            local.currentStation = terminal.getFirst().id;
            local.runtime.currentEntry = 1;
            rapid.runtime.currentEntry = 2;
            Create.RAILWAYS.signalEdgeGroups.get(track.blocks.get(2)).trains.add(local);
            restored.publish(lines);
            helper.assertTrue(DispatchPlatforms.rank(key, terminal.get(3).id) == 0
                    && DispatchPlatforms.rank(DispatchTracks.Key.of(other), terminal.getFirst().id) == 0, "Each line is restricted to its own platforms");
            var unconfigured = new DispatchTracks.Key(UUID.randomUUID(), UUID.randomUUID());
            helper.assertTrue(DispatchPlatforms.rank(unconfigured, terminal.getFirst().id) == 1,
                "Another controller's booking cannot invalidate the planned platform of an unconfigured line");
            var path = DispatchPlans.navigate(rapid.runtime, terminal.getFirst().id);
            helper.assertTrue(path != null && terminal.subList(1, 3).contains(path.destination),
                "A rapid approaching an occupied platform selects another registered terminal platform without separate ranks");
            var secondBlock = Create.RAILWAYS.signalEdgeGroups.get(track.blocks.get(path.destination == terminal.get(1) ? 4 : 6));
            secondBlock.trains.add(local);
            var fallback = DispatchPlans.navigate(rapid.runtime, terminal.getFirst().id);
            helper.assertTrue(fallback != null && terminal.subList(1, 3).contains(fallback.destination) && fallback.destination != path.destination,
                "If both eligible platforms are occupied, use the remaining registered track");
            secondBlock.trains.clear();
            path = DispatchPlans.navigate(rapid.runtime, terminal.getFirst().id);
            rapid.navigation.startNavigation(path);
            restored.publish(lines);
            helper.assertTrue(DispatchPlans.waitForHigher(local), "A rapid that would catch the local leaves the terminal first");
            rapid.navigation.waitingForSignal = net.createmod.catnip.data.Pair.of(UUID.randomUUID(), true);
            rapid.navigation.ticksWaitingForSignal = 4_000;
            restored.publish(lines);
            helper.assertFalse(DispatchPlans.waitForHigher(local), "A delayed rapid lets the local leave if it can clear the next leg");
            rapid.navigation.destination = null;
            rapid.navigation.waitingForSignal = null;
            rapid.currentStation = origin.id;
            restored.publish(lines);
            helper.assertTrue(DispatchPlans.waitForHigher(local), "The priority train is already considered while standing at the previous station");
            rapid.currentStation = null;
            restored.publish(lines);
            helper.assertFalse(DispatchPlans.waitForHigher(local), "With no approaching rapid, the local can leave");
        } finally {
            trains.forEach(Create.RAILWAYS.trains::remove);
            navigator.removeStationTag(tag.getId());
            DispatchPlans.clear();
            DispatchPlans.get(level.getServer()).publish(DispatchData.get(level.getServer()));
        }
        helper.succeed();
    }

    private static Train terminalTrain(DiscoveryRailway track, TrackNodeLocation from, TrackNodeLocation to, double position, UUID owner, float cruise) {
        var carriage = new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, new CompoundTag()), null, 0);
        carriage.presentConductors = Couple.create(true, true);
        carriage.getDimensional(track.level.dimension());
        placeCarriage(track, carriage, from, to, position);
        return new Train(UUID.randomUUID(), owner, track.graph, List.of(carriage), List.of(), true, 0) {
            @Override public float maxSpeed() { return cruise; }
            @Override public float acceleration() { return .01f; }
        };
    }

    private static void placeCarriage(DiscoveryRailway track, Carriage carriage, TrackNodeLocation from, TrackNodeLocation to, double position) {
        var edge = track.graph.getConnectionsFrom(track.graph.locateNode(from)).get(track.graph.locateNode(to));
        var lead = carriage.getLeadingPoint();
        var tail = carriage.getTrailingPoint();
        lead.node1 = tail.node1 = edge.node1;
        lead.node2 = tail.node2 = edge.node2;
        lead.edge = tail.edge = edge;
        lead.position = position;
        tail.position = position - 2;
    }

    @GameTest(template = "test_empty")
    public static void turnsViaSidingOrReversesOnTheMainThroughACrossover(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "TurnbackOperator"));
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = UUID.randomUUID();
        line.powered = line.enabled = true;
        var lines = new DispatchData();
        lines.lines.put(line.computer, line);
        var saved = new DispatchPlans();
        var trains = new java.util.ArrayList<UUID>();
        try (var track = new DiscoveryRailway(helper)) {
            var west = track.node(-185, 0);
            var junction = track.node(-150, 0);
            var crossover = track.node(-50, 0);
            var throat = track.node(0, 0);
            var buffer = track.node(65, 0);
            var returnEast = track.node(-53, 12);
            var returnWest = track.node(-95, 12);
            track.connect(junction, west);
            track.connect(junction, crossover);
            track.connect(crossover, throat);
            track.connect(throat, buffer);
            track.connect(throat, returnEast);
            track.connect(returnEast, returnWest);
            track.connect(returnWest, junction);
            track.connect(crossover, returnWest);
            var a = track.station(junction, west, 25, "Turnback A");
            var arrival = track.station(crossover, throat, 25, "Turnback B arrivals");
            var departure = track.station(returnEast, returnWest, 18, "Turnback B departures");
            var siding = track.station(throat, buffer, 40, "Turnback siding");
            var wrongDirection = track.station(buffer, throat, 20, "Wrong side of siding");
            var returnCall = track.station(returnWest, junction, 18, "Return through crossover");
            DispatchTracks.refresh(lines, saved, 1);
            var viaSiding = operatingPattern("Siding Local", List.of(a, arrival, siding, departure), 0, 2);
            viaSiding.add("reverses", indices(2));
            viaSiding.add("technicalStops", indices(2));
            var invalid = operatingPattern("Wrong direction", List.of(a, arrival, wrongDirection, departure), 0, 2);
            invalid.add("reverses", indices(2));
            invalid.add("technicalStops", indices(2));
            helper.assertTrue(saved.edit(line, player, 0, "save", invalid) == Status.SIDING_ROUTE,
                "Reject a siding that cannot be entered from the arrival platform in the direction of arrival");
            var status = saved.edit(line, player, 0, "save", viaSiding);
            helper.assertTrue(status == Status.SAVED, "Siding has a valid forward entry and reversed exit: " + status);
            var main = operatingPattern("Main Local", List.of(a, arrival, returnCall), 0, 1);
            main.add("reverses", indices(1));
            status = saved.edit(line, player, saved.revision(line), "save", main);
            helper.assertTrue(status == Status.SAVED, "A revenue platform can reverse through the crossover: " + status);

            var train = terminalTrain(track, crossover, throat, 25, owner, .5f);
            var direct = terminalTrain(track, crossover, throat, 25, owner, .5f);
            for (var unit : List.of(train, direct)) {
                unit.currentStation = arrival.id;
                trains.add(unit.id);
                Create.RAILWAYS.trains.put(unit.id, unit);
                var assignment = new JsonObject();
                assignment.addProperty("id", saved.definitions(line).stream()
                    .filter(plan -> plan.service().equals(unit == train ? "Siding Local" : "Main Local")).findFirst().orElseThrow().id().toString());
                assignment.addProperty("train", unit.id.toString());
                helper.assertTrue(saved.edit(line, player, saved.revision(line), "assign", assignment) == Status.SAVED, "Assign test train");
            }
            var restored = DispatchPlans.load(saved.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            var sidingPlan = restored.definitions(line).stream().filter(plan -> plan.service().equals("Siding Local")).findFirst().orElseThrow();
            var mainPlan = restored.definitions(line).stream().filter(plan -> plan.service().equals("Main Local")).findFirst().orElseThrow();
            helper.assertTrue(sidingPlan.siding(2) && mainPlan.reverses().equals(java.util.Set.of(1)), "Both settings survive saving a main service");
            DispatchTracks.refresh(lines, restored, 2);
            train.runtime.setSchedule(DispatchPlans.compile(sidingPlan, train, line.dimension), false);
            direct.runtime.setSchedule(DispatchPlans.compile(mainPlan, direct, line.dimension), false);
            restored.publish(lines);
            helper.assertTrue(DispatchPlans.arrivalOnly(train, 2) && DispatchPlans.technicalStop(train, 3)
                && !DispatchPlans.arrivalOnly(train, 4) && !DispatchPlans.arrivalOnly(direct, 2),
                "Only the siding service hides departures from the arrival-only stop and the non-passenger siding");
            direct.navigation.destination = siding;
            siding.reserveFor(direct);
            helper.assertTrue(DispatchPlans.navigate(train.runtime, siding.id) == null, "Wait at the arrival platform while another train is routed into the siding");
            siding.cancelReservation(direct);
            direct.navigation.destination = null;
            var path = DispatchPlans.navigate(train.runtime, siding.id);
            helper.assertTrue(path != null && path.distance > 0 && path.destination == siding, "Enter the siding without changing ends at arrivals");
            path = DispatchPlans.navigate(direct.runtime, returnCall.id);
            helper.assertTrue(path != null && path.distance < 0 && path.destination == returnCall, "The main platform reverses through the crossover");
            var carriage = train.carriages.getFirst();
            placeCarriage(track, carriage, throat, buffer, 40);
            train.currentStation = siding.id;
            train.runtime.currentEntry = 4;
            restored.publish(lines);
            path = DispatchPlans.navigate(train.runtime, departure.id);
            helper.assertTrue(path != null && path.distance < 0 && path.destination == departure, "Reverse only at the siding and reach the assigned departure platform");
            carriage.presentConductors = Couple.create(true, false);
            helper.assertTrue(DispatchPlans.navigate(train.runtime, departure.id) == null, "Do not start reverse departure without the second conductor");
            var diagram = DispatchTracks.diagram(line, List.of());
            helper.assertTrue(diagram.platforms().stream().anyMatch(platform -> platform.name().equals(siding.name)
                && platform.reversal() && platform.sides() == DispatchDiagram.PLATFORM_NONE), "Draw the siding with the reversal symbol and without passenger platform bands");
            helper.assertTrue(diagram.platforms().stream().anyMatch(platform -> platform.name().equals(arrival.name) && platform.reversal()),
                "Draw the reversal on the main platform too");
        } finally {
            trains.forEach(Create.RAILWAYS.trains::remove);
            DispatchPlans.clear();
            DispatchPlans.get(level.getServer()).publish(DispatchData.get(level.getServer()));
        }
        helper.succeed();
    }

    private static JsonArray indices(int index) {
        var values = new JsonArray();
        values.add(index);
        return values;
    }

    @GameTest(template = "test_empty")
    public static void forecastsAllFollowingTrainsToTheNextUsableRefuge(GameTestHelper helper) {
        forecastFollowingTrains(helper, 1);
    }

    @GameTest(template = "test_empty")
    public static void forecastsAnExpressDuringDwellOnAPassOnlyTrack(GameTestHelper helper) {
        forecastFollowingTrains(helper, DispatchPlatforms.PASS_ONLY);
    }

    @GameTest(template = "test_empty")
    public static void waitsForAnExpressSkippingTheStationOnASpareTrack(GameTestHelper helper) {
        forecastFollowingTrains(helper, 3);
    }

    private static void forecastFollowingTrains(GameTestHelper helper, int mainRank) {
        boolean bypass = mainRank == DispatchPlatforms.PASS_ONLY;
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "ForecastOwner"));
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = UUID.randomUUID();
        line.powered = line.enabled = true;
        line.defaultDwell = bypass ? 300 : 0;
        var lines = new DispatchData();
        lines.lines.put(line.computer, line);
        var saved = new DispatchPlans();
        var navigator = GlobalSettings.getInstance();
        var tags = new java.util.ArrayList<UUID>();
        var trains = new java.util.ArrayList<UUID>();
        try (var track = new DiscoveryRailway(helper)) {
            var west = track.node(-2_200, 0);
            var split = track.node(-100, 0);
            track.connect(west, split, track.block());
            var a = track.station(west, split, 2_075, "Forecast A");
            var bStart = track.node(-50, 0);
            var bEnd = track.node(40, 0);
            var bSplit = track.node(-50, 12);
            var bJoin = track.node(40, 12);
            var meet = track.node(85, 0);
            track.connect(split, bStart, track.block());
            track.connect(split, bSplit, track.block());
            track.connect(bStart, bEnd, track.block());
            track.connect(bSplit, bJoin, track.block());
            track.connect(bEnd, meet, track.block());
            track.connect(bJoin, meet, track.block());
            var b = track.station(bStart, bEnd, 27, "Forecast B main");
            var refuge = track.station(bSplit, bJoin, 27, "Forecast B refuge");
            var cStart = track.node(160, 0);
            var cEnd = track.node(235, 0);
            var cSplit = track.node(160, 8);
            var cJoin = track.node(235, 8);
            var east = track.node(300, 0);
            track.connect(meet, cStart, track.block());
            track.connect(meet, cSplit, track.block());
            track.connect(cStart, cEnd, track.block());
            track.connect(cSplit, cJoin, track.block());
            track.connect(cEnd, east, track.block());
            track.connect(cJoin, east, track.block());
            var c = track.station(cStart, cEnd, 30, "Forecast C main");
            var nearRefuge = track.station(cSplit, cJoin, 30, "Forecast C refuge");
            var halfway = track.node(700, 0);
            var last = track.node(1_500, 0);
            track.connect(east, halfway, track.block());
            track.connect(halfway, last, track.block());
            var d = track.station(east, halfway, 350, "Forecast D");
            var e = track.station(halfway, last, 640, "Forecast E");
            var back = track.station(last, halfway, 120, "Forecast E return");
            for (var platforms : List.of(List.of(b, refuge), List.of(c, nearRefuge))) {
                var tag = navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName(platforms.getFirst().name), player,
                    Map.of(platforms.getFirst().name, new StationTag.StationInfo("1"),
                        platforms.getLast().name, new StationTag.StationInfo("2"))));
                tags.add(tag.getId());
            }
            DispatchTracks.refresh(lines, saved, 10);
            setPlatformRank(helper, saved, line, player, b, mainRank);
            setPlatformRank(helper, saved, line, player, refuge, bypass ? 1 : 2);
            var localStop = bypass ? refuge : b;
            var low = operatingPattern("Forecast Local", List.of(a, localStop, c, d, e, back), 0, 4);
            var medium = operatingPattern("Forecast Rapid", List.of(a, e, back), 0, 1);
            var high = operatingPattern("Forecast Special", List.of(a, e, back), 0, 1);
            medium.addProperty("priority", "10");
            high.addProperty("priority", "20");
            for (var input : List.of(low, medium, high)) {
                helper.assertTrue(saved.edit(line, player, saved.revision(line), "save", input) == Status.SAVED, "Save each service");
            }
            DispatchTracks.refresh(lines, saved, 20);
            var local = terminalTrain(track, west, split, 2_075, owner, .25f);
            local.currentStation = a.id;
            var rapid = terminalTrain(track, west, split, 350, owner, 1f);
            var special = terminalTrain(track, west, split, 420, owner, 1.2f);
            var fleet = List.of(local, rapid, special);
            var services = List.of("Forecast Local", "Forecast Rapid", "Forecast Special");
            for (int i = 0; i < fleet.size(); i++) {
                var train = fleet.get(i);
                var name = services.get(i);
                var service = saved.definitions(line).stream().filter(plan -> plan.service().equals(name)).findFirst().orElseThrow();
                trains.add(train.id);
                Create.RAILWAYS.trains.put(train.id, train);
                var input = new JsonObject();
                input.addProperty("id", service.id().toString());
                input.addProperty("train", train.id.toString());
                helper.assertTrue(saved.edit(line, player, saved.revision(line), "assign", input) == Status.SAVED, "Assign the train");
                train.runtime.setSchedule(DispatchPlans.compile(service, train, line.dimension), false);
                train.runtime.currentEntry = 2;
            }
            saved.publish(lines);
            for (var fast : List.of(rapid, special)) {
                var path = DispatchPlans.navigate(fast.runtime, e.id);
                helper.assertTrue(path != null && path.distance > 1_000, "The following train starts beyond the old range");
                fast.navigation.startNavigation(path);
            }
            special.navigation.waitingForSignal = net.createmod.catnip.data.Pair.of(UUID.randomUUID(), true);
            special.navigation.ticksWaitingForSignal = bypass ? 60_000 : 12_000;
            saved.publish(lines);
            if (bypass) {
                var wait = DispatchOvertakes.decision(local, 1, true);
                helper.assertTrue(wait.isPresent() && wait.get().berth().equals(refuge.id) && wait.get().passing() < 6_000,
                    "The through-only train passes during the local's dwell and triggers a refuge decision");
            }
            var path = DispatchPlans.navigate(local.runtime, localStop.id);
            helper.assertTrue(path != null && path.destination == refuge,
                "The ordinary train enters the refuge when the distant rapid can catch it before the long section ends");
            if (mainRank == 3) {
                var refuges = DispatchPlatforms.shelters(local, DispatchTracks.Key.of(line), b.id);
                helper.assertTrue(refuges.size() == 2 && refuges.getFirst().id.equals(refuge.id) && refuges.getLast().id.equals(b.id),
                    "A spare platform follows the refuge platforms as a place to wait for an express");
            }
            if (mainRank == 1) {
                // Create navigates again after a long wait at a signal, and the reservation the train left in the refuge block still
                // stands. The train keeps the refuge it chose instead of falling back to the main platform it would have blocked.
                var point = DispatchTracks.points(track.graph, refuge).getFirst();
                var group = Create.RAILWAYS.signalEdgeGroups.get(point.edge().getEdgeData().getGroupAtPosition(track.graph, point.distance()));
                helper.assertTrue(group != null && !group.fallbackGroup, "The refuge has a signal block of its own");
                group.reserved = new com.simibubi.create.content.trains.signal.SignalBoundary();
                local.currentStation = null;
                saved.publish(lines);
                helper.assertFalse(DispatchPlatforms.available(local, refuge), "A reserved block is busy for a train that did not choose it");
                helper.assertTrue(DispatchPlatforms.available(local, refuge, true), "The train that chose the platform may enter it");
                helper.assertTrue(DispatchOvertakes.decision(local, 1, true).isEmpty(), "A busy refuge gives no overtake decision");
                var again = DispatchPlans.navigate(local.runtime, localStop.id);
                helper.assertTrue(again != null && again.destination == refuge, "A train on its way keeps the platform it chose");
                group.reserved = null;
                // The ordinary train standing in this block, with the rapid held at the signal in front of it, blocks the rapid.
                var edge = point.edge();
                var signal = com.simibubi.create.content.trains.graph.EdgePointType.SIGNAL.create();
                signal.setId(UUID.randomUUID());
                signal.setLocation(net.createmod.catnip.data.Couple.create(edge.node1.getLocation(), edge.node2.getLocation()), 1);
                signal.setGroup(true, group.id);
                signal.setGroup(false, group.id);
                track.graph.addPoint(com.simibubi.create.content.trains.graph.EdgePointType.SIGNAL, signal);
                local.currentStation = refuge.id;
                group.trains.add(local);
                var savedWait = rapid.navigation.waitingForSignal;
                int savedTicks = rapid.navigation.ticksWaitingForSignal;
                double savedSpeed = rapid.speed;
                rapid.speed = 0;
                rapid.navigation.waitingForSignal = net.createmod.catnip.data.Pair.of(signal.id, true);
                rapid.navigation.ticksWaitingForSignal = 100;
                saved.publish(lines);
                helper.assertTrue(DispatchPlans.blocksHigher(local), "A higher train waiting for the block the local stands in is blocked by it");
                rapid.navigation.ticksWaitingForSignal = 5;
                helper.assertFalse(DispatchPlans.blocksHigher(local), "A short wait at the signal is no block");
                rapid.navigation.ticksWaitingForSignal = 100;
                group.trains.remove(local);
                helper.assertFalse(DispatchPlans.blocksHigher(local), "A local outside the block does not hold the rapid");
                rapid.navigation.waitingForSignal = savedWait;
                rapid.navigation.ticksWaitingForSignal = savedTicks;
                rapid.speed = savedSpeed;
                local.currentStation = a.id;
                saved.publish(lines);
            }
            local.currentStation = refuge.id;
            local.runtime.currentEntry = 3;
            saved.publish(lines);
            helper.assertTrue(DispatchPlans.waitForHigher(local),
                "The local waits for the rapid travelling A to E without calling at the refuge station");
            if (mainRank == 3) {
                var through = track.graph.getConnectionsFrom(track.graph.locateNode(bStart)).get(track.graph.locateNode(bEnd));
                var carriage = rapid.carriages.getFirst();
                var head = carriage.getLeadingPoint();
                var tail = carriage.getTrailingPoint();
                head.node1 = tail.node1 = through.node1;
                head.node2 = tail.node2 = through.node2;
                head.edge = tail.edge = through;
                head.position = 65;
                tail.position = 63;
                rapid.speed = 1;
                saved.publish(lines);
                helper.assertFalse(DispatchPlans.waitForHigher(local), "Once the rapid has passed the station it no longer holds the local");
                helper.succeed();
                return;
            }
            if (bypass) {
                UUID block = track.blocks.getFirst();
                line.closedBlocks.add(block);
                LineDispatch.publishClosures(lines);
                var outsider = new Train(UUID.randomUUID(), UUID.randomUUID(), track.graph, List.of(), List.of(), false, 0);
                helper.assertTrue(LineDispatch.blockClosed(block, local) && !LineDispatch.blockClosed(block, outsider),
                    "A closure by the local controller does not restrict unrelated trains");
                line.closedBlocks.clear();
                LineDispatch.publishClosures(lines);
                helper.succeed();
                return;
            }
            rapid.navigation.waitingForSignal = net.createmod.catnip.data.Pair.of(UUID.randomUUID(), true);
            rapid.navigation.ticksWaitingForSignal = 12_000;
            saved.publish(lines);
            helper.assertFalse(DispatchPlans.waitForHigher(local), "The already waiting train may leave as soon as both forecasts are safe");
            rapid.navigation.waitingForSignal = null;
            saved.publish(lines);
            helper.assertTrue(DispatchPlans.waitForHigher(local), "A recovering rapid can again catch the ordinary train");
            rapid.speed = 1;
            saved.publish(lines);
            helper.assertTrue(DispatchPlans.waitForHigher(local), "A rapid already running keeps holding the ordinary train");
            rapid.speed = 0;
            saved.publish(lines);
            setPlatformRank(helper, saved, line, player, c, 1);
            setPlatformRank(helper, saved, line, player, nearRefuge, 2);
            saved.publish(lines);
            helper.assertFalse(DispatchPlans.waitForHigher(local), "With an earlier reachable refuge the ordinary train may leave");
        } finally {
            trains.forEach(Create.RAILWAYS.trains::remove);
            tags.forEach(navigator::removeStationTag);
            DispatchPlans.clear();
            DispatchPlans.get(level.getServer()).publish(DispatchData.get(level.getServer()));
        }
        helper.succeed();
    }

    private static void setPlatformRank(GameTestHelper helper, DispatchPlans saved, DispatchData.Line line,
                                        net.minecraft.world.entity.player.Player player, GlobalStation platform, int rank) {
        var setting = new JsonObject();
        setting.addProperty("station", platform.id.toString());
        setting.addProperty("rank", rank);
        helper.assertTrue(saved.edit(line, player, saved.revision(line), "platform_rank", setting) == Status.SAVED, "Set the platform rank");
    }

    @GameTest(template = "test_empty")
    public static void technicalStopsStayInTheTimetableButDoNotAnnounceOrOpenDoors(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "CabinOwner"));
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = UUID.randomUUID();
        var saved = new DispatchPlans();
        try (var track = new SingleTrackDispatchGameTests.Railway(helper)) {
            var input = new JsonObject();
            input.addProperty("service", "Local");
            input.addProperty("color", "349450");
            var stops = new JsonArray();
            List.of(track.a.id, track.b.id, track.c.id, track.b.id).forEach(id -> stops.add(id.toString()));
            input.add("stops", stops);
            var technical = new JsonArray();
            technical.add(1);
            input.add("technicalStops", technical);
            helper.assertTrue(saved.edit(line, player, 0, "save", input) == Status.SAVED, "The editor saves a technical stop");
            var restored = DispatchPlans.load(saved.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            var plan = restored.definitions(line).getFirst();
            helper.assertTrue(plan.technicalStops().equals(java.util.Set.of(1)), "The designation survives save/load and distinguishes repeated calls");
            var train = new Train(UUID.randomUUID(), owner, track.graph, List.of(), List.of(), true, 0);
            track.trains.add(train);
            Create.RAILWAYS.trains.put(train.id, train);
            train.runtime.setSchedule(DispatchPlans.compile(plan, train, line.dimension), false);
            train.runtime.currentEntry = 2;
            train.runtime.state = ScheduleRuntime.State.IN_TRANSIT;
            train.navigation.destination = track.b;
            var doors = new StationDoors();
            var names = new StationNames();
            var snapshot = TrainSnapshot.create(train, new TrainJourney(), 0, doors, names);
            helper.assertTrue(snapshot.getAsJsonObject("nextStation").get("name").getAsString().equals(track.c.name)
                    && snapshot.get("distanceMeters").isJsonNull() && snapshot.getAsJsonObject("schedule").get("totalStops").getAsInt() == 3,
                "On-board LCDs skip only the operational call when listing stops and the next passenger station");
            train.currentStation = track.b.id;
            train.runtime.state = ScheduleRuntime.State.POST_TRANSIT;
            train.navigation.destination = null;
            helper.assertTrue(DispatchPlans.atTechnicalStop(train) && net.createtraincontrol.train.TrainBrakeRelease.doors(train) < 0,
                "The train stops operationally with its automatic passenger doors shut");
            snapshot = TrainSnapshot.create(train, new TrainJourney(), 1, doors, names);
            helper.assertTrue(snapshot.get("currentStation").isJsonNull() && snapshot.get("departureSeconds").isJsonNull(),
                "No current station or departure countdown is announced for a technical call");
            var station = de.mrjulsen.crn.api.core.ref.StationRef.of(track.b.name);
            var entry = new de.mrjulsen.crn.api.core.snapshot.BoardEntry(train.id, UUID.randomUUID(), "Local", 1,
                de.mrjulsen.crn.api.core.ref.LineRef.NONE, de.mrjulsen.crn.api.core.ref.TrainCategoryRef.NONE,
                de.mrjulsen.crn.api.core.ref.LineRef.NONE, de.mrjulsen.crn.api.core.ref.TrainCategoryRef.NONE,
                station, station, station, "", station, de.mrjulsen.crn.core.timing.StopTimes.UNKNOWN,
                new de.mrjulsen.crn.core.timing.StopTimes(100, 200, 200), de.mrjulsen.crn.core.train.ServiceState.IN_SERVICE,
                de.mrjulsen.crn.api.core.StopVisitState.UPCOMING, 2, 0, false, false, false, List.of(), List.of());
            var board = StationBoards.snapshot(new StationTarget("name", track.b.name), track.b.name, 0, "ok", List.of(entry), names);
            helper.assertTrue(board.getAsJsonArray("entries").isEmpty(), "A departure board omits this train's operational call");
            train.runtime.currentEntry = 4;
            helper.assertTrue(!DispatchPlans.atTechnicalStop(train), "The return visit to the same platform handles passengers");
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void trackTypeChangesAtAnIntermediateStation(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "SectionOwner"));
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = UUID.randomUUID();
        var lines = new DispatchData();
        lines.lines.put(line.computer, line);
        var saved = new DispatchPlans();
        try (var track = new SingleTrackDispatchGameTests.Railway(helper)) {
            var first = new DispatchTracks.Section(UUID.randomUUID(), track.a.id, track.b.id, DispatchTracks.Mode.SINGLE, null);
            var second = new DispatchTracks.Section(UUID.randomUUID(), track.b.id, track.c.id, DispatchTracks.Mode.DOUBLE, null);
            var edit = new JsonObject();
            for (var section : List.of(first, second, first)) {
                edit.add("track", section.json());
                helper.assertTrue(saved.edit(line, player, saved.revision(line), "track_save", edit) == Status.SAVED,
                    "Each side of the intermediate station can be saved and edited independently");
            }
            var restored = DispatchPlans.load(saved.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            helper.assertTrue(restored.tracks(line).equals(List.of(first, second)), "Edits and reloads preserve the registered order");
            DispatchTracks.refresh(lines, restored, 0);
            var diagram = DispatchTracks.diagram(line, List.of());
            helper.assertTrue(diagram.stations().equals(List.of(track.a.name, track.b.name, track.c.name)),
                "The three stations are ordered without a service or a train");
            helper.assertTrue(diagram.links().stream().anyMatch(link -> link.lane0() == DispatchDiagram.SINGLE
                    && link.lane1() == DispatchDiagram.OUT_MAIN), "The monitor connects the two track types at the shared station");
            var key = DispatchTracks.Key.of(line);
            helper.assertTrue(!DispatchTracks.singleSections(key, track.a.id, track.b.id).isEmpty()
                    && DispatchTracks.singleSections(key, track.b.id, track.c.id).isEmpty(), "Only the single-track side is metered");

            var reversed = new DispatchTracks.Section(first.id(), track.b.id, track.a.id, DispatchTracks.Mode.SINGLE, null);
            edit.add("track", reversed.json());
            helper.assertTrue(restored.edit(line, player, restored.revision(line), "track_save", edit) == Status.SAVED,
                "A shared single track can be registered in either order even when the destination platform faces the other way");
            DispatchTracks.refresh(lines, restored, 1);
            var train = track.train(track.b);
            helper.assertTrue(DispatchTracks.navigate(key, track.b.id, track.a, train).path() == null,
                "The registered geometry cannot override Create's station arrival direction");
        } finally {
            DispatchTracks.clear();
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void discoveredSwitchbackRegistersAndDraws(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "SwitchbackOwner"));
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = UUID.randomUUID();
        var lines = new DispatchData();
        lines.lines.put(line.computer, line);
        var saved = new DispatchPlans();
        try (var track = new DiscoveryRailway(helper)) {
            var west = track.node(-60, 0);
            var fork = track.node(0, 0);
            var buffer = track.node(60, 0);
            var branch = track.node(-60, 20);
            track.connect(west, fork);
            track.connect(fork, buffer);
            track.connect(fork, branch);
            var start = track.station(west, fork, 15, "Switchback A");
            var turn = track.station(fork, buffer, 40, "Switchback B");
            var end = track.station(fork, branch, 45, "Switchback C");
            var section = new DispatchTracks.Section(UUID.randomUUID(), start.id, end.id, DispatchTracks.Mode.SINGLE, null,
                true, Map.of(), List.of());
            helper.assertTrue(DispatchTracks.resolve(section, RailServices.stationIndex(), line.dimension) == null,
                "The branch cannot be taken directly in the direction of travel");
            var preview = saved.trackPreview(line, section.json()).getAsJsonArray("intermediate");
            helper.assertTrue(preview.size() == 1 && preview.get(0).getAsJsonObject().get("id").getAsString().equals(turn.id.toString())
                    && preview.get(0).getAsJsonObject().get("reversal").getAsBoolean(), "The preview finds the exact reversing station");
            var input = new JsonObject();
            input.add("track", section.json());
            helper.assertTrue(saved.edit(line, player, 0, "track_save", input) == Status.SAVED, "An end-to-end switchback can be registered");
            var restored = DispatchPlans.load(saved.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            helper.assertTrue(restored.tracks(line).getFirst().reversals().equals(List.of(turn.id)), "The reversing call survives reload");
            DispatchTracks.refresh(lines, restored, 0);
            var diagram = DispatchTracks.diagram(line, List.of());
            helper.assertTrue(diagram.stations().equals(List.of(start.name, turn.name, end.name))
                    && diagram.platforms().stream().anyMatch(platform -> platform.name().equals(turn.name) && platform.reversal())
                    && diagram.links().stream().anyMatch(link -> link.lane1() == DispatchDiagram.OUT_LOOP),
                "The reversing station sits on a spur with a direction-change marker");
            helper.assertTrue(DispatchDiagram.load(diagram.save()).platforms().stream().anyMatch(DispatchDiagram.Platform::reversal),
                "The marker survives LCD state synchronisation");
        } finally {
            DispatchTracks.clear();
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void passingLoopRequiresTwoIndependentPlatformBlocks(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "PassingOwner"));
        var line = new DispatchData.Line(UUID.randomUUID(), owner, level.dimension().location().toString(), BlockPos.ZERO);
        line.route = UUID.randomUUID();
        var lines = new DispatchData();
        lines.lines.put(line.computer, line);
        var saved = new DispatchPlans();
        var navigator = GlobalSettings.getInstance();
        var tag = navigator.registerStationTag(new StationTag(UUID.randomUUID(), new TagName("Passing station"), player,
            Map.of("Passing 1", new StationTag.StationInfo("1"), "Passing 2", new StationTag.StationInfo("2"))));
        try (var track = new DiscoveryRailway(helper)) {
            var left = track.node(-100, 0);
            var west = track.node(-60, 0);
            var homeIn = track.node(-20, 0);
            var homeOut = track.node(20, 0);
            var loopIn = track.node(-20, 12);
            var loopOut = track.node(20, 12);
            var east = track.node(60, 0);
            var right = track.node(100, 0);
            UUID westBlock = track.block(), eastBlock = track.block(), mainBlock = track.block(), loopBlock = track.block();
            track.connect(left, west, westBlock);
            track.connect(west, homeIn, westBlock);
            track.connect(homeIn, homeOut, mainBlock);
            track.connect(homeOut, east, eastBlock);
            track.connect(west, loopIn, westBlock);
            track.connect(loopIn, loopOut, loopBlock);
            track.connect(loopOut, east, eastBlock);
            track.connect(east, right, eastBlock);
            var start = track.station(left, west, 12, "Passing A");
            var primary = track.station(homeIn, homeOut, 20, "Passing 1");
            var alternate = track.station(loopOut, loopIn, 20, "Passing 2");
            var end = track.station(east, right, 25, "Passing C");
            DispatchTracks.refresh(lines, saved, 0);
            var section = new DispatchTracks.Section(UUID.randomUUID(), start.id, end.id, DispatchTracks.Mode.SINGLE, null,
                true, Map.of(primary.id, alternate.id), List.of());
            var preview = saved.trackPreview(line, section.json()).getAsJsonArray("intermediate");
            helper.assertTrue(preview.size() == 1 && preview.get(0).getAsJsonObject().getAsJsonArray("alternatives").size() == 1,
                "A platform on a signalled loop is shown beside the automatically detected station");
            var input = new JsonObject();
            input.add("track", section.json());
            helper.assertTrue(saved.edit(line, player, 0, "track_save", input) == Status.SAVED, "The meeting platform can be saved");
            var restored = DispatchPlans.load(saved.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            DispatchTracks.refresh(lines, restored, 1);
            var diagram = DispatchTracks.diagram(line, List.of());
            helper.assertTrue(diagram.columns() == 3 && diagram.platforms().stream().filter(platform -> platform.name().equals("Passing station"))
                    .map(DispatchDiagram.Platform::lane).distinct().count() == 2, "The diagram shows both passing platforms at the same station: " + diagram.stations() + " / " + diagram.platforms());
            helper.assertTrue(diagram.links().stream().filter(link -> link.lane0() == DispatchDiagram.SINGLE
                    || link.lane1() == DispatchDiagram.SINGLE).mapToDouble(link -> link.lane0() == DispatchDiagram.SINGLE ? link.x0() : link.x1())
                    .distinct().count() == 2
                && diagram.segments().stream().noneMatch(segment -> segment.lane() == DispatchDiagram.SINGLE
                    && segment.x0() < 1 && segment.x1() > 1), "Both platforms share two clear turnouts without a phantom through lane");
            var key = DispatchTracks.Key.of(line);
            var first = DispatchTracks.singleSections(key, start.id, primary.id);
            var second = DispatchTracks.singleSections(key, end.id, alternate.id);
            helper.assertTrue(!first.isEmpty() && !second.isEmpty(), "Both physical approaches are checked by single-track control");
            var control = new SingleTrackDispatch();
            control.refresh(DispatchTracks.singlePlan(), 2);
            var a = new Train(UUID.randomUUID(), owner, track.graph, List.of(), List.of(), true, 0);
            var c = new Train(UUID.randomUUID(), owner, track.graph, List.of(), List.of(), true, 0);
            a.currentStation = start.id;
            c.currentStation = end.id;
            helper.assertTrue(!control.hold(a, first, null, true, 2) && !control.hold(c, second, null, true, 2),
                "Opposing arrivals can reserve distinct blocks at the same time");
            track.setBlock(loopIn, loopOut, mainBlock);
            helper.assertTrue(restored.edit(line, player, restored.revision(line), "track_save", input) == Status.TRACK_PASSING,
                "Platforms in the same signal block cannot be registered for a meet");
        } finally {
            navigator.removeStationTag(tag.getId());
            DispatchTracks.clear();
        }
        helper.succeed();
    }

    private static final class DiscoveryRailway implements AutoCloseable {
        private final TrackGraph graph = new TrackGraph();
        private final ServerLevel level;
        private final Vec3 origin;
        private final java.util.ArrayList<UUID> blocks = new java.util.ArrayList<>();

        private DiscoveryRailway(GameTestHelper helper) {
            level = helper.getLevel();
            origin = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
            Create.RAILWAYS.trackNetworks.put(graph.id, graph);
        }

        private TrackNodeLocation.DiscoveredLocation node(double x, double z) {
            var node = new TrackNodeLocation.DiscoveredLocation(level, origin.add(x, 0, z))
                .withNormal(new Vec3(0, 1, 0))
                .materialA(TrackMaterial.ANDESITE);
            graph.createNodeIfAbsent(node);
            return node;
        }

        private UUID block() {
            var group = new SignalEdgeGroup(UUID.randomUUID());
            Create.RAILWAYS.signalEdgeGroups.put(group.id, group);
            blocks.add(group.id);
            return group.id;
        }

        private void connect(TrackNodeLocation.DiscoveredLocation a,
                             TrackNodeLocation.DiscoveredLocation b) {
            graph.connectNodes(level, a, b, null);
        }

        private void connect(TrackNodeLocation.DiscoveredLocation a,
                             TrackNodeLocation.DiscoveredLocation b, UUID block) {
            connect(a, b);
            setBlock(a, b, block);
        }

        private void setBlock(TrackNodeLocation a,
                              TrackNodeLocation b, UUID block) {
            var first = graph.locateNode(a);
            var second = graph.locateNode(b);
            graph.getConnectionsFrom(first).get(second).getEdgeData().setSingleSignalGroup(graph, block);
            graph.getConnectionsFrom(second).get(first).getEdgeData().setSingleSignalGroup(graph, block);
        }

        private GlobalStation station(TrackNodeLocation a,
                TrackNodeLocation b, double distance, String name) {
            var type = EdgePointType.STATION;
            var station = type.create();
            station.setId(UUID.randomUUID());
            station.setLocation(Couple.create(a, b), distance);
            station.name = name;
            graph.addPoint(type, station);
            return station;
        }

        @Override
        public void close() {
            Create.RAILWAYS.trackNetworks.remove(graph.id);
            blocks.forEach(Create.RAILWAYS.signalEdgeGroups::remove);
        }
    }

    @GameTest(template = "test_empty")
    public static void auditFixesKeepTheEditorAndLayoutSafe(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "AuditOwner"));
        String dimension = level.dimension().location().toString();
        var line = new DispatchData.Line(UUID.randomUUID(), owner, dimension, BlockPos.ZERO);
        line.route = UUID.randomUUID();
        line.powered = line.enabled = true;
        var other = new DispatchData.Line(UUID.randomUUID(), owner, dimension, BlockPos.ZERO);
        other.route = UUID.randomUUID();
        var lines = new DispatchData();
        lines.lines.put(line.computer, line);
        var saved = new DispatchPlans();
        try (var track = new SingleTrackDispatchGameTests.Railway(helper)) {
            // A list that starts mid-line still draws both ends: B, then turnbacks C and A.
            var input = new JsonObject();
            input.addProperty("service", "Local");
            input.addProperty("color", "336699");
            var stops = new JsonArray();
            List.of(track.b.id, track.c.id, track.a.id).forEach(id -> stops.add(id.toString()));
            input.add("stops", stops);
            var turnbacks = new JsonArray();
            turnbacks.add(1);
            turnbacks.add(2);
            input.add("turnbacks", turnbacks);
            helper.assertTrue(saved.edit(line, player, 0, "save", input) == Status.SAVED, "A service starting between turnbacks is saved");
            DispatchTracks.refresh(lines, saved, 0);
            var diagram = DispatchTracks.diagram(line, List.of());
            helper.assertTrue(diagram.columns() == 3, "Both directions of a rotated stop list are drawn: " + diagram.columns() + " columns");

            // Each line keeps its own edit number.
            long first = saved.revision(line);
            helper.assertTrue(first > 0 && saved.revision(other) == 0, "An edit on one line does not change another line's revision");
            var section = new DispatchTracks.Section(UUID.randomUUID(), track.a.id, track.c.id, DispatchTracks.Mode.SINGLE, null);
            var edit = new JsonObject();
            edit.add("track", section.json());
            helper.assertTrue(saved.edit(line, player, first, "track_save", edit) == Status.SAVED, "Single track is saved");
            var contradiction = new DispatchTracks.Section(UUID.randomUUID(), track.a.id, track.c.id, DispatchTracks.Mode.DOUBLE, null);
            edit.add("track", contradiction.json());
            helper.assertTrue(saved.edit(line, player, saved.revision(line), "track_save", edit) == Status.TRACK_CONFLICT,
                "The same platforms cannot also be double track");

            // Search, labels and every referenced station's name reach the editor.
            var snapshot = saved.snapshot(line, player, null, track.c.name, "");
            var listed = snapshot.getAsJsonArray("stations");
            helper.assertTrue(listed.size() == 1 && listed.get(0).getAsJsonObject().get("id").getAsString().equals(track.c.id.toString())
                    && listed.get(0).getAsJsonObject().get("label").getAsString().equals(track.c.name),
                "A server search narrows the station list and sends the passenger name");
            helper.assertTrue(snapshot.getAsJsonObject("known").has(track.a.id.toString()) && snapshot.toString().length() <= DispatchPlans.VIEW_LIMIT,
                "Stations used by services keep their names outside the search");

            // A rebuilt track piece makes a departure wait for the next layout instead of failing.
            var key = DispatchTracks.Key.of(line);
            DispatchTracks.refresh(lines, saved, 5);
            var train = new Train(UUID.randomUUID(), owner, track.graph, List.of(), List.of(), true, 0);
            Create.RAILWAYS.trackNetworks.remove(track.graph.id);
            var route = DispatchTracks.navigate(key, track.a.id, track.c, train);
            Create.RAILWAYS.trackNetworks.put(track.graph.id, track.graph);
            helper.assertTrue(route.waiting() && route.path() == null, "A changed connection waits for the layout");
            DispatchTracks.refresh(lines, saved, 6);
            var path = DispatchTracks.resolve(section, Map.of(track.a.id, track.a, track.c.id, track.c), dimension);
            helper.assertTrue(path != null && path.intact(), "The connection is read again from the track");
            helper.assertTrue(DispatchTracks.singleSections(key, track.a.id, track.c.id, 1).getFirst().endsWith("#1"),
                "A departure from the other side of the platform is metered as its own section");

            // A disassembled train's assignment is released after a while.
            var gone = new Train(UUID.randomUUID(), owner, track.graph, List.of(), List.of(), true, 0);
            Create.RAILWAYS.trains.put(gone.id, gone);
            track.trains.add(gone);
            var plan = saved.definitions(line).getFirst();
            var assignment = new JsonObject();
            assignment.addProperty("id", plan.id().toString());
            assignment.addProperty("train", gone.id.toString());
            saved.edit(line, player, saved.revision(line), "assign", assignment);
            Create.RAILWAYS.trains.remove(gone.id);
            DispatchTracks.refresh(lines, saved, 10);
            saved.publish(lines);
            helper.assertTrue(saved.snapshot(line, player, null).getAsJsonArray("plans").get(0).getAsJsonObject().get("assignedCount").getAsInt() == 1,
                "A briefly missing train keeps its assignment");
            DispatchTracks.refresh(lines, saved, 10 + DispatchPlans.ORPHAN_TICKS);
            saved.publish(lines);
            helper.assertTrue(saved.snapshot(line, player, null).getAsJsonArray("plans").get(0).getAsJsonObject().get("assignedCount").getAsInt() == 0,
                "A train missing for five minutes is unassigned");
        } finally {
            DispatchTracks.clear();
            DispatchPlans.get(level.getServer()).publish(DispatchData.get(level.getServer()));
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void centralPlanPersistsAndNavigatesToTheExactPlatform(GameTestHelper helper) {
        var level = helper.getLevel();
        var owner = UUID.randomUUID();
        var player = FakePlayerFactory.get(level, new GameProfile(owner, "DispatchOwner"));
        var stranger = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "Stranger"));
        var dimension = level.dimension().location().toString();
        var lines = new DispatchData();
        var line = new DispatchData.Line(UUID.randomUUID(), owner, dimension, BlockPos.ZERO);
        line.route = UUID.randomUUID();
        line.powered = line.enabled = true;
        lines.lines.put(line.computer, line);
        try (var track = new SingleTrackDispatchGameTests.Railway(helper)) {
            track.b.name = track.c.name;
            var carriage = new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, new CompoundTag()), null, 0);
            var train = new Train(UUID.randomUUID(), owner, track.graph, List.of(carriage), List.of(), true, 0);
            for (var point : List.of(carriage.getLeadingPoint(), carriage.getTrailingPoint())) {
                point.node1 = track.edge.node1;
                point.node2 = track.edge.node2;
                point.edge = track.edge;
                point.position = 5;
            }
            carriage.presentConductors = Couple.create(true, true);
            carriage.getDimensional(level).positionAnchor = track.edge.getPosition(track.graph, .05);
            train.currentStation = track.a.id;
            track.trains.add(train);
            Create.RAILWAYS.trains.put(train.id, train);
            for (var signal : List.of(track.enterWest, track.exitWest, track.enterEast, track.exitEast)) {
                signal.blockEntities.getFirst().put(BlockPos.ZERO, false);
                signal.blockEntities.getSecond().put(BlockPos.ZERO, false);
            }
            var plans = new DispatchPlans();
            var input = new JsonObject();
            input.addProperty("service", "Rapid test");
            input.addProperty("destination", "Far terminal");
            input.addProperty("color", "55bb99");
            var stops = new JsonArray();
            List.of(track.a.id, track.c.id, track.b.id).forEach(id -> stops.add(id.toString()));
            input.add("stops", stops);
            helper.assertTrue(plans.edit(line, player, 0, "save", input) == Status.SAVED, "An owner can save ordered stops using physical station UUIDs");
            String id = plans.snapshot(line, player, null).getAsJsonArray("plans").get(0).getAsJsonObject().get("id").getAsString();
            var assignment = new JsonObject();
            assignment.addProperty("id", id);
            assignment.addProperty("train", train.id.toString());
            helper.assertTrue(plans.edit(line, stranger, 1, "assign", assignment) == Status.INVALID, "Another player cannot assign this train");
            helper.assertTrue(plans.edit(line, player, 0, "assign", assignment) == Status.CONFLICT, "An old editor cannot overwrite a newer change");
            helper.assertTrue(plans.edit(line, player, 1, "assign", assignment) == Status.SAVED, "The train can be assigned to the saved service");
            var restored = DispatchPlans.load(plans.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            restored.publish(lines);
            try {
                var sign = RailServices.upcoming(train.id, 0, null, null);
                helper.assertTrue(sign.name().equals("Rapid test") && sign.destination().equals("Far terminal"),
                    "The persisted dispatch settings are the source for both public signs");
                var optIn = new Schedule();
                optIn.entries.add(new ScheduleEntry(new DispatchFollowInstruction(), List.of()));
                train.runtime.setSchedule(optIn, false);
                train.runtime.tick(level);
                var compiled = train.runtime.schedule;
                helper.assertTrue(compiled != optIn && compiled.cyclic && DispatchPlans.stopAt(train, train.runtime.currentEntry).equals(track.c.id),
                    "The native runtime installs the plan and starts at the next platform after the current stop");
                helper.assertTrue(DispatchPlans.beforeDeparture(train), "The train waits for the new timetable to be published");
                DispatchPlans.published(train.id, compiled);
                train.runtime.tick(level);
                helper.assertTrue(train.navigation.destination == track.c, "Native pathfinding uses the selected UUID instead of a nearer station with the same name");
                var returned = Schedule.fromTag(level.registryAccess(), compiled.write(level.registryAccess()));
                helper.assertTrue(DispatchPlans.follows(returned) && returned.entries.get(2).instruction.getData().getUUID(DispatchPlans.STATION).equals(track.c.id),
                    "An installed timetable keeps its delegation and exact stations through a save");
            } finally {
                DispatchPlans.get(level.getServer()).publish(DispatchData.get(level.getServer()));
            }
        }
        helper.succeed();
    }
}
