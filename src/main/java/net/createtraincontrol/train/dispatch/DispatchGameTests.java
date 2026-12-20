package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;

import net.createfrontier.computer.ControlComputerEntity;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.graph.DiscoveredPath;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.ChangeTitleInstruction;
import com.simibubi.create.content.trains.track.TrackMaterial;

import net.createfrontier.CreateFrontier;
import net.createtraincontrol.gametest.TrainTractionGameTests;
import net.createfrontier.registry.FSBlocks;
import net.createtraincontrol.train.TrainAir;
import net.createtraincontrol.train.TrainProtection;
import net.createtraincontrol.train.TrainTraction;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DispatchGameTests {
    @GameTest(template = "test_empty")
    public static void closedSignalBlockDeniesEntryAndLetsOccupantsLeave(GameTestHelper helper) {
        var id = UUID.randomUUID();
        var entering = new Train(UUID.randomUUID(), UUID.randomUUID(), new TrackGraph(), List.of(), List.of(), false, 0);
        var leaving = new Train(UUID.randomUUID(), UUID.randomUUID(), new TrackGraph(), List.of(), List.of(), false, 0);
        var block = new com.simibubi.create.content.trains.signal.SignalEdgeGroup(id);
        var boundary = EdgePointType.SIGNAL.create();
        var data = DispatchData.get(helper.getLevel().getServer());
        var computer = UUID.randomUUID();
        var line = new DispatchData.Line(computer, entering.owner, "minecraft:overworld", BlockPos.ZERO);
        line.route = UUID.randomUUID();
        line.powered = line.enabled = true;
        Create.RAILWAYS.signalEdgeGroups.put(id, block);
        data.lines.put(computer, line);
        try {
            line.closedBlocks.add(id);
            LineDispatch.publishClosures(data);
            helper.assertFalse(block.isOccupiedUnless(boundary), "A private closure does not change the network signal");
            helper.assertFalse(block.isOccupiedUnless(leaving), "An unrelated train can still enter");
            line.admin = true;
            LineDispatch.publishClosures(data);
            helper.assertTrue(block.isOccupiedUnless(boundary), "The signal protects the closed group");
            helper.assertTrue(block.isOccupiedUnless(entering), "An outside train cannot enter");
            line.powered = false;
            LineDispatch.publishClosures(data);
            helper.assertFalse(block.isOccupiedUnless(entering), "An unpowered controller cannot keep the network closed");
            line.powered = true;
            LineDispatch.publishClosures(data);
            block.trains.add(leaving);
            helper.assertFalse(block.isOccupiedUnless(leaving), "The train already inside can leave");
            block.trains.clear();
            line.closedBlocks.remove(id);
            LineDispatch.publishClosures(data);
            helper.assertFalse(block.isOccupiedUnless(entering), "Reopening restores the real occupancy check");
        } finally {
            data.lines.remove(computer);
            Create.RAILWAYS.signalEdgeGroups.remove(id);
            LineDispatch.publishClosures(data);
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void spacingDelayMovesOutOfTheScheduleAndSurvivesReload(GameTestHelper helper) {
        var level = helper.getLevel();
        var train = new Train(UUID.randomUUID(), UUID.randomUUID(), new TrackGraph(), List.of(), List.of(), false, 0);
        var saved = DispatchData.get(level.getServer());
        var schedule = new Schedule();
        var entry = new ScheduleEntry();
        entry.instruction = new ChangeTitleInstruction();
        schedule.entries.add(entry);
        train.runtime.setSchedule(schedule, false);
        var delay = new net.minecraft.nbt.CompoundTag();
        delay.putUUID("Train", train.id);
        delay.putDouble("Ticks", 192.5);
        entry.instruction.getData().put("CfsDispatchSpacingDelay", delay);
        helper.assertTrue(LineDispatch.migrateSpacing(train) == 192.5 && !entry.instruction.getData().contains("CfsDispatchSpacingDelay"),
            "Migrate spacing from an old schedule into saved dispatch state once");
        var restored = DispatchData.load(saved.save(new net.minecraft.nbt.CompoundTag(), level.registryAccess()), level.registryAccess());
        helper.assertTrue(restored.spacing.getOrDefault(train.id, 0d) == 192.5, "The train delay survives save and reload outside the timetable");
        saved.spacing.remove(train.id);
        saved.setDirty();
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void savedStopBlocksTheRealScheduleHookBeforeNavigation(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var graph = new TrackGraph();
        Vec3 origin = Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
        var first = new TrackNodeLocation.DiscoveredLocation(level, origin)
            .withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        var last = new TrackNodeLocation.DiscoveredLocation(level, origin.add(0, 0, 10))
            .withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(first);
        graph.createNodeIfAbsent(last);
        graph.connectNodes(level, first, last, null);
        var station = EdgePointType.STATION.create();
        station.setId(UUID.randomUUID());
        station.setLocation(Couple.create(first, last), 3);
        graph.addPoint(EdgePointType.STATION, station);

        UUID owner = UUID.randomUUID();
        var train = new Train(UUID.randomUUID(), owner, graph, List.of(), List.of(), false, 0);
        train.currentStation = station.id;
        var schedule = new Schedule();
        schedule.cyclic = true;
        var instruction = new ChangeTitleInstruction();
        instruction.getData().putString("Text", "Departing");
        schedule.entries.add(new ScheduleEntry(instruction, List.of()));
        train.runtime.setSchedule(schedule, false);

        var data = DispatchData.get(server);
        UUID computer = UUID.randomUUID();
        var line = new DispatchData.Line(computer, owner, level.dimension().location().toString(), helper.absolutePos(BlockPos.ZERO));
        line.enabled = true;
        line.stopped = true;
        line.route = UUID.randomUUID();
        line.suspended.add(train.id);
        data.lines.put(computer, line);
        var started = new ServerStartedEvent(server);
        try {
            LineDispatch.started(started);
            station.blockEntityDimension = Level.NETHER;
            helper.assertFalse(LineDispatch.hold(train, level), "A saved hold cannot stop a train after it crosses into another dimension");
            station.blockEntityDimension = level.dimension();
            train.runtime.tick(level);
            helper.assertTrue(train.runtime.currentEntry == 0 && train.navigation.destination == null && train.getCurrentStation() == station,
                "A stored stop holds the actual schedule at the platform before it starts an instruction");
            line.stopped = false;
            LineDispatch.started(started);
            train.runtime.tick(level);
            helper.assertTrue(train.runtime.currentEntry == 1, "Resume releases the existing schedule without replacing it");
        } finally {
            data.lines.remove(computer);
            LineDispatch.started(started);
        }
        helper.succeed();
    }

    /** "Depart now" on the operation panel ends a timed wait at once, and the forecast counts the wait down until then. */
    @GameTest(template = "test_empty")
    public static void departNowEndsTheTimedWaitAndTheForecastCountsItDown(GameTestHelper helper) {
        var level = helper.getLevel();
        var graph = new TrackGraph();
        Vec3 origin = Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
        var first = new TrackNodeLocation.DiscoveredLocation(level, origin)
            .withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        var last = new TrackNodeLocation.DiscoveredLocation(level, origin.add(0, 0, 10))
            .withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(first);
        graph.createNodeIfAbsent(last);
        graph.connectNodes(level, first, last, null);
        var station = EdgePointType.STATION.create();
        station.setId(UUID.randomUUID());
        station.setLocation(Couple.create(first, last), 3);
        graph.addPoint(EdgePointType.STATION, station);
        var train = new Train(UUID.randomUUID(), UUID.randomUUID(), graph, List.of(), List.of(), false, 0);
        train.currentStation = station.id;
        var delay = new com.simibubi.create.content.trains.schedule.condition.ScheduledDelay();
        delay.getData().putInt("Value", 30);
        var redstone = new com.simibubi.create.content.trains.schedule.condition.StationPoweredCondition();
        var schedule = new Schedule();
        schedule.cyclic = true;
        var instruction = new ChangeTitleInstruction();
        instruction.getData().putString("Text", "Departing");
        schedule.entries.add(new ScheduleEntry(instruction, List.of(List.of(redstone), List.of(delay))));
        train.runtime.setSchedule(schedule, false);
        var runtime = train.runtime;
        runtime.state = ScheduleRuntime.State.POST_TRANSIT;
        runtime.conditionProgress = new java.util.ArrayList<>(List.of(0, 0));
        var waited = new CompoundTag();
        waited.putInt("Time", 100);
        runtime.conditionContext = new java.util.ArrayList<>(List.of(new CompoundTag(), waited));
        int total = delay.totalWaitTicks();
        long now = level.getGameTime();
        helper.assertTrue(LineDispatch.conditionTicks(List.of(List.of(redstone)), List.of(0), List.of(new CompoundTag())) == -1,
            "A redstone condition has no time");
        int seconds = LineDispatch.departureSeconds(train, now);
        helper.assertTrue(total > 100 && seconds == (total - 100 + 19) / 20,
            "The forecast is the timed group's wait left, not the redstone group's: " + seconds + " s of " + total + " ticks");
        helper.assertTrue(LineDispatch.forceDeparture(train) && LineDispatch.forced(train), "A standing train can be told to leave");
        runtime.tick(level);
        helper.assertTrue(runtime.currentEntry == 1 && runtime.state == ScheduleRuntime.State.PRE_TRANSIT,
            "Depart now counts the wait conditions as met: entry " + runtime.currentEntry + ", " + runtime.state);
        train.currentStation = null;
        helper.assertFalse(LineDispatch.forced(train) || LineDispatch.departureSeconds(train, now) != -1,
            "Once it has left, the order is forgotten and no departure is forecast");
        helper.succeed();
    }

    /** ⑮ (CFS computer platform, D19・D24): a stopped computer holds every train, and starting it again releases none of them. */
    @GameTest(template = "test_empty")
    public static void aStoppedComputerHoldsEveryTrainUntilTheOperatorReleasesThem(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var graph = new TrackGraph();
        Vec3 origin = Vec3.atCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
        var first = new TrackNodeLocation.DiscoveredLocation(level, origin)
            .withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        var last = new TrackNodeLocation.DiscoveredLocation(level, origin.add(0, 0, 10))
            .withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(first);
        graph.createNodeIfAbsent(last);
        graph.connectNodes(level, first, last, null);
        var station = EdgePointType.STATION.create();
        station.setId(UUID.randomUUID());
        station.setLocation(Couple.create(first, last), 3);
        graph.addPoint(EdgePointType.STATION, station);
        station.blockEntityDimension = level.dimension();

        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        var computer = net.createfrontier.gametest.ComputerFixtures.rack(helper, new BlockPos(4, 2, 3), Direction.SOUTH, player);
        computer.tick();
        var console = DispatchConsole.of(computer);
        var line = console.line();
        helper.assertTrue(line != null && line.powered, "The running rack keeps its railway line");
        line.route = UUID.randomUUID();
        line.enabled = true;

        Train[] trains = new Train[2];
        for (int i = 0; i < trains.length; i++) {
            var train = new Train(UUID.randomUUID(), player.getUUID(), graph, List.of(), List.of(), false, 0);
            train.currentStation = station.id;
            var schedule = new Schedule();
            schedule.cyclic = true;
            var instruction = new ChangeTitleInstruction();
            instruction.getData().putString("Text", "Departing");
            schedule.entries.add(new ScheduleEntry(instruction, List.of()));
            train.runtime.setSchedule(schedule, false);
            trains[i] = train;
        }
        var started = new ServerStartedEvent(server);
        var data = DispatchData.get(server);
        try {
            var a = new BlockPos(1, 2, 3);
            var b = new BlockPos(2, 2, 3);
            var monitor = DispatchLayout.View.MONITOR;
            var control = DispatchLayout.View.OPERATION;
            var second = UUID.randomUUID();
            var priorRoutes = LineDispatch.routes;
            try {
                LineDispatch.routes = List.of(new LineDispatch.Route(line.route, "Main", 0x2288bb),
                    new LineDispatch.Route(second, "Branch", 0xff5522));
                var layout = new DispatchLayout(console.panel(), 6, 2, monitor);
                var state = net.createfrontier.registry.FSBlocks.DISPLAY_BOARD.get().defaultBlockState();
                var boardA = new net.createfrontier.displayboard.DisplayBoardBlockEntity(a, state);
                var boardB = new net.createfrontier.displayboard.DisplayBoardBlockEntity(b, state);
                var monitorApp = net.createfrontier.api.computer.DesktopApps.get(RailDesktopApps.MONITOR);
                var controlApp = net.createfrontier.api.computer.DesktopApps.get(RailDesktopApps.CONTROL);
                monitorApp.click(new net.createfrontier.api.computer.DesktopApps.Click(computer, boardA, player, a,
                    layout.lineNext.centerX(), layout.lineNext.centerY(), 6, 2, monitorApp.snapshot(computer, boardA)));
                helper.assertTrue(RailDesktopApps.panel(monitorApp.snapshot(computer, boardA)).line().equals("Branch")
                        && RailDesktopApps.panel(controlApp.snapshot(computer, boardA)).line().equals("Main")
                        && RailDesktopApps.panel(monitorApp.snapshot(computer, boardB)).line().equals("Main"),
                    "The desktop sends the correct route to each board and app");
                helper.assertTrue(console.display(a, monitor).line().route.equals(second)
                        && console.display(a, control).line() == line && console.display(b, monitor).line() == line,
                    "Changing an enabled monitor only changes that board and app");
                var panel = new DispatchLayout(console.panel(), 5, 2, control);
                controlApp.click(new net.createfrontier.api.computer.DesktopApps.Click(computer, boardB, player, b,
                    panel.lineNext.centerX(), panel.lineNext.centerY(), 5, 2, controlApp.snapshot(computer, boardB)));
                var branch = console.display(b, control);
                helper.assertTrue(branch == console.display(a, monitor), "Both views resolve the same route controller");
                var controls = new DispatchLayout(branch.panel(), 5, 2, control);
                branch.click(player, controls.control.centerX(), controls.control.centerY(), 5, 2, control, b);
                helper.assertTrue(branch.line().enabled && line.enabled, "Two routes can run simultaneously");
                branch.click(player, controls.intervalUp.centerX(), controls.intervalUp.centerY(), 5, 2, control, b);
                helper.assertTrue(branch.line().interval == 125 && line.interval == 120, "Independent headways");
                branch.click(player, controls.linePrevious.centerX(), controls.linePrevious.centerY(), 5, 2, control, b);
                helper.assertTrue(console.display(b, control) == console && branch.line().enabled,
                    "Leaving a control panel does not disable its route");
            } finally {
                LineDispatch.routes = priorRoutes;
            }
            var branchLine = console.display(a, monitor).line();
            computer.stop(net.createfrontier.api.computer.ComputerPower.Stop.SHUTDOWN);
            helper.assertTrue(line.stopped && !line.powered && branchLine.stopped && !branchLine.powered,
                "A shutdown holds all controlled lines");
            // The dispatcher adds every train of the route to the held line on its next pass; the test has no navigator.
            for (var train : trains) line.suspended.add(train.id);
            LineDispatch.started(started);
            for (var train : trains) {
                train.runtime.tick(level);
                helper.assertTrue(train.runtime.currentEntry == 0 && train.getCurrentStation() == station,
                    "Every train stays at its platform while the computer is off");
            }
            computer.bootNow();
            computer.setVoltageSquared(14400);
            computer.tick();
            helper.assertTrue(line.powered && line.stopped, "Starting the computer again releases no train (D24)");
            LineDispatch.started(started);
            for (var train : trains) {
                train.runtime.tick(level);
                helper.assertTrue(train.runtime.currentEntry == 0, "A started computer keeps every train held until the operator releases it");
            }
            console.toggleHold(trains[0].id);
            helper.assertTrue(!line.holds(trains[0].id) && line.holds(trains[1].id), "Resume train releases that train alone");
            LineDispatch.started(started);
            trains[0].runtime.tick(level);
            trains[1].runtime.tick(level);
            helper.assertTrue(trains[0].runtime.currentEntry == 1 && trains[1].runtime.currentEntry == 0,
                "The released train departs and the other stays held");
            var restored = DispatchData.load(data.save(new CompoundTag(), level.registryAccess()), level.registryAccess());
            var reloaded = restored.lines.get(line.computer);
            var branchCopy = restored.lines.get(branchLine.computer);
            helper.assertTrue(branchCopy != null && branchCopy.rack.equals(line.computer) && branchCopy.stopped
                    && branchCopy.interval == 125 && second.equals(reloaded.selections.get(new DispatchData.Display(a, monitor))),
                "The other line and its display assignment survive a reload");
            helper.assertTrue(reloaded != null && reloaded.stopped && !reloaded.holds(trains[0].id) && reloaded.holds(trains[1].id),
                "A reload keeps the line held and the train released");
            computer.stop(net.createfrontier.api.computer.ComputerPower.Stop.OUTAGE);
            helper.assertTrue(line.holds(trains[0].id), "Another stop holds the released train again");
            computer.bootNow();
            console.releaseLine();
            helper.assertTrue(!line.holds(trains[0].id) && !line.holds(trains[1].id) && branchLine.stopped,
                "Resume line releases only the selected line");
            // CFS 1.0.10: a rack that overheats stops like an outage and holds every train.
            computer.stop(net.createfrontier.api.computer.ComputerPower.Stop.OVERHEAT);
            helper.assertTrue(line.holds(trains[0].id) && line.holds(trains[1].id), "An overheat stop holds every train");
            computer.bootNow();
            console.releaseLine();
            DispatchConsole.EXTENSION.removed(computer, false);
            helper.assertTrue(!data.lines.containsKey(line.computer) && !data.lines.containsKey(branchLine.computer),
                "Removing the rack unregisters every route");
        } finally {
            data.lines.values().removeIf(value -> value.rack.equals(line.computer));
            LineDispatch.started(started);
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void computersOnOneRouteShareItsSettings(GameTestHelper helper) {
        var data = DispatchData.get(helper.getLevel().getServer());
        UUID route = UUID.randomUUID();
        var first = new DispatchData.Line(UUID.randomUUID(), UUID.randomUUID(), "minecraft:overworld", BlockPos.ZERO);
        var second = new DispatchData.Line(UUID.randomUUID(), first.owner, "minecraft:overworld", BlockPos.ZERO);
        first.route = route;
        first.enabled = true;
        first.interval = 300;
        first.defaultDwell = 40;
        first.dwell.put("a/b", 15);
        data.lines.put(first.computer, first);
        data.lines.put(second.computer, second);
        try {
            second.route = route;
            data.adoptTargets(second);
            helper.assertTrue(second.interval == 300 && second.defaultDwell == 40 && second.dwell.equals(first.dwell),
                "A computer switched to the route takes its targets");
            second.interval = 60;
            data.shareTargets(second);
            helper.assertTrue(first.interval == 60, "An edit on one computer reaches the others on the route");
            helper.assertTrue(data.controller(route) == first, "The enabled computer controls the shared plans");
            helper.assertTrue(DispatchTracks.Key.of(first).equals(DispatchTracks.Key.of(second)), "Both computers read the same plans and tracks");
        } finally {
            data.lines.remove(first.computer);
            data.lines.remove(second.computer);
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void removingACopyBeforeItsFirstTickKeepsTheOriginalDispatchSettings(GameTestHelper helper) {
        var level = helper.getLevel();
        var at = new BlockPos(1, 2, 1);
        var other = at.east();
        helper.setBlock(at, CTBlocks.DISPATCH_COMPUTER.get());
        helper.setBlock(other, CTBlocks.DISPATCH_COMPUTER.get());
        var original = (ControlComputerEntity) helper.getBlockEntity(at);
        var copy = (ControlComputerEntity) helper.getBlockEntity(other);
        original.setOwner(UUID.randomUUID());
        original.tick();
        var nbt = original.saveWithoutMetadata(level.registryAccess());
        var id = nbt.getUUID("DispatchId");
        var data = DispatchData.get(level.getServer());
        var line = data.lines.get(id);
        helper.assertTrue(line != null, "The original has registered its line data");
        line.stopped = true;
        copy.loadWithComponents(nbt, level.registryAccess());
        helper.setBlock(other, Blocks.AIR);
        helper.assertTrue(data.lines.get(id) == line && line.stopped, "Removing a copy cannot release the original computer's saved stop");
        helper.setBlock(at, Blocks.AIR);
        helper.assertFalse(data.lines.containsKey(id), "Removing the original releases its own line data");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void readsActualAtsBrakingAndSignedLimitForTheBoard(GameTestHelper helper) {
        var rig = TrainTractionGameTests.rig(helper, 1, CTBlocks.UNDERFLOOR_ATS.get().defaultBlockState(),
            CTBlocks.UNDERFLOOR_DIESEL.get().defaultBlockState());
        var train = rig.train();
        try {
            TrainTraction.update(helper.getLevel(), train);
            TrainProtection.survey(train, true);
            helper.assertTrue(LineDispatch.readProtection(train).ats() == DispatchPanel.Protection.ATS_OFF,
                "An installed unit without auxiliary power is shown as unpowered");
            TrainTraction.state(train).controlPower = true;
            TrainTraction.state(train).air.mainReservoir(600);
            TrainProtection.survey(train, true);
            helper.assertTrue(LineDispatch.readProtection(train).ats() == DispatchPanel.Protection.TRACTION_AIR,
                "A powered unit on a train whose traction is cut by low air is not shown as unpowered");
            TrainTraction.state(train).air.mainReservoir(TrainAir.FULL);
            TrainTraction.state(train).potentialWatts = 1000;
            TrainTraction.state(train).protection.restore(new double[] {45 / 72d, TrainProtection.NONE});
            train.speed = 1;
            TrainProtection.survey(train, true);
            var live = LineDispatch.readProtection(train);
            helper.assertTrue(live.ats() == DispatchPanel.Protection.ATS_BRAKING && live.limit() == 45,
                "The display reads ATS applying the brakes above its active 45 km/h limit");
            train.speed = .25;
            TrainProtection.survey(train, true);
            helper.assertTrue(LineDispatch.readProtection(train).ats() == DispatchPanel.Protection.ATS_READY,
                "The ATS indication reflects the release below the pattern");
        } finally {
            TrainTraction.invalidate(train);
            rig.entities().forEach(entity -> entity.discard());
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void sharedSectionCarriesFourSlotsWhileOuterSectionCarriesTwo(GameTestHelper helper) {
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var d = UUID.randomUUID();
        var config = RailServiceConfig.read("""
            {"routes":{"main":{}},"services":{"local":{"name":"普通"}},
             "sections":{
               "ab":{"anchors":[[0,2,0,"east"],[10,2,0,"east"]],"period":720,"departures":4,"order":["long","short","long","short"]},
               "bd":{"anchors":[[10,2,0,"east"],[20,2,0,"east"]],"period":720,"departures":2}},
             "patterns":{
               "short":{"service":"local","destination":"%2$s","cyclic":false,"calls":[{"station":"%1$s","route":"main","sections":["ab"]},{"station":"%2$s","route":"main","turnback":true}]},
               "long":{"service":"local","destination":"%3$s","cyclic":false,"calls":[{"station":"%1$s","route":"main","sections":["ab"]},{"station":"%2$s","route":"main","sections":["bd"]},{"station":"%3$s","route":"main"}]}}}
            """.formatted(a, b, d));
        var common = config.sections().get("ab");
        var outer = config.sections().get("bd");
        helper.assertTrue(common.interval() == 3600 && outer.interval() == 7200, "The same frame carries four common and two outer departures");
        helper.assertTrue(RailServices.inDepartureSlot(common, "long", 0) && !RailServices.inDepartureSlot(common, "short", 0)
                && RailServices.inDepartureSlot(common, "short", 3600) && RailServices.inDepartureSlot(common, "long", 7200)
                && RailServices.inDepartureSlot(common, "short", 10800) && RailServices.inDepartureSlot(common, "long", 14400),
            "The common section alternates long and turnback services across repeated frames");
        var first = EdgePointType.STATION.create();
        var turnback = EdgePointType.STATION.create();
        var terminus = EdgePointType.STATION.create();
        first.name = "A";
        turnback.name = "B";
        terminus.name = "D";
        var stations = java.util.Map.of(a, first, b, turnback, d, terminus);
        var schedule = new Schedule();
        schedule.cyclic = false;
        for (String name : List.of("A", "B", "D")) {
            var destination = new com.simibubi.create.content.trains.schedule.destination.DestinationInstruction();
            destination.getData().putString("Text", name);
            schedule.entries.add(new ScheduleEntry(destination, List.of()));
        }
        helper.assertTrue(RailServices.match(config.patterns().get("long"), schedule, stations).equals(List.of(0, 1, 2))
                && RailServices.match(config.patterns().get("short"), schedule, stations) == null,
            "The assigned terminal only applies when the actual Create schedule matches it");
        helper.assertTrue(DispatchPanel.load(DispatchPanel.serviceExample().save()).selectedTrain().run().target() == 4,
            "The operation board transmits the number of departures without losing its selected service");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void trackSectionsFollowDirectedCreateEdgesWithinTheirAnchors(GameTestHelper helper) {
        var level = helper.getLevel();
        var graph = new TrackGraph();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        Vec3 a = Vec3.atBottomCenterOf(origin);
        var first = new TrackNodeLocation.DiscoveredLocation(level, a).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        var last = new TrackNodeLocation.DiscoveredLocation(level, a.add(24, 0, 0)).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(first);
        graph.createNodeIfAbsent(last);
        graph.connectNodes(level, first, last, null);
        var edge = graph.getConnectionsFrom(graph.locateNode(first)).get(graph.locateNode(last));
        var reverse = graph.getConnectionsFrom(graph.locateNode(last)).get(graph.locateNode(first));
        var dimension = level.dimension().location();
        var one = new RailServiceConfig.Section("ab", "A–B", dimension, "", RailServiceConfig.Role.MAIN, List.of(
            new RailServiceConfig.Anchor(origin.east(2), net.minecraft.core.Direction.EAST),
            new RailServiceConfig.Anchor(origin.east(12), net.minecraft.core.Direction.EAST)), 0, 0, List.of());
        var two = new RailServiceConfig.Section("bd", "B–D", dimension, "", RailServiceConfig.Role.THROUGH, List.of(
            new RailServiceConfig.Anchor(origin.east(12), net.minecraft.core.Direction.EAST),
            new RailServiceConfig.Anchor(origin.east(22), net.minecraft.core.Direction.EAST)), 0, 0, List.of());
        com.simibubi.create.Create.RAILWAYS.trackNetworks.put(graph.id, graph);
        try {
            var resolved = RailSectionGraph.resolve(List.of(one, two));
            var ab = resolved.get("ab");
            var bd = resolved.get("bd");
            helper.assertTrue(ab != null && bd != null && RailSectionGraph.joins(ab, bd), "Both connected physical sections resolve");
            helper.assertTrue(Math.abs(ab.progress(new RailSectionGraph.Point(edge, 7)) - .5) < .01
                    && ab.progress(new RailSectionGraph.Point(edge, 15)) < 0
                    && ab.progress(new RailSectionGraph.Point(reverse, 17)) < 0,
                "Physical position respects each end anchor and the selected direction");
            helper.assertFalse(ab.contains(new RailSectionGraph.Ends(new RailSectionGraph.Point(edge, 7),
                new RailSectionGraph.Point(edge, 1), 0)), "A train with its rear outside a path is not clear in that section");
            graph.disconnectNodes(graph.locateNode(first), graph.locateNode(last));
            helper.assertFalse(ab.live(), "Track edits invalidate the resolved path before rebuilding it");
            helper.assertTrue(RailSectionGraph.resolve(List.of(one, two)).isEmpty(), "An erased track cannot keep issuing service instructions");
        } finally {
            com.simibubi.create.Create.RAILWAYS.trackNetworks.remove(graph.id);
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void ambiguousJunctionRequiresWaypointsAndRejectsDisconnectedLegs(GameTestHelper helper) {
        var level = helper.getLevel();
        var graph = new TrackGraph();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        Vec3 start = Vec3.atBottomCenterOf(origin);
        var nodes = List.of(start, start.add(8, 0, 0), start.add(16, 0, 0), start.add(16, 0, 2), start.add(24, 0, 0), start.add(32, 0, 0))
            .stream().map(point -> new TrackNodeLocation.DiscoveredLocation(level, point)
                .withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE)).toList();
        nodes.forEach(graph::createNodeIfAbsent);
        for (var pair : List.of(new int[] {0, 1}, new int[] {1, 2}, new int[] {2, 4}, new int[] {1, 3}, new int[] {3, 4}, new int[] {4, 5})) {
            graph.connectNodes(level, nodes.get(pair[0]), nodes.get(pair[1]), null);
        }
        var entry = new RailServiceConfig.Anchor(origin.east(3), Direction.EAST);
        var main = new RailServiceConfig.Anchor(origin.east(12), Direction.EAST);
        var refuge = new RailServiceConfig.Anchor(origin.east(12).south(), Direction.EAST);
        var exit = new RailServiceConfig.Anchor(origin.east(29), Direction.EAST);
        var across = section(helper, "across", entry, exit);
        var through = section(helper, "through", entry, main, exit);
        var siding = section(helper, "siding", entry, refuge, exit);
        var entrance = new RailServiceConfig.Anchor(origin.east(6), Direction.EAST);
        var merge = new RailServiceConfig.Anchor(origin.east(27), Direction.EAST);
        var approach = section(helper, "approach", entry, entrance);
        var straight = section(helper, "straight", entrance, main, merge);
        var clear = section(helper, "clear", merge, exit);
        var gap = section(helper, "gap", new RailServiceConfig.Anchor(origin.east(30), Direction.EAST),
            new RailServiceConfig.Anchor(origin.east(31), Direction.EAST));
        com.simibubi.create.Create.RAILWAYS.trackNetworks.put(graph.id, graph);
        try {
            var resolved = RailSectionGraph.resolve(List.of(across, through, siding, gap, approach, straight, clear));
            helper.assertFalse(resolved.containsKey("across"), "Two real routes between the same anchors cannot be selected by guesswork");
            helper.assertTrue(resolved.containsKey("through") && resolved.containsKey("siding"), "A waypoint distinguishes each route");
            helper.assertFalse(RailServices.connected(resolved, List.of("through", "gap")),
                "A gap between resolved sections still invalidates the complete leg");
            var branch = graph.getConnectionsFrom(graph.locateNode(nodes.get(1))).get(graph.locateNode(nodes.get(3)));
            var inside = new RailSectionGraph.Point(branch, branch.getLength() / 2);
            helper.assertTrue(resolved.get("siding").progress(inside) >= 0 && resolved.get("through").progress(inside) < 0,
                "A train on the refuge does not count as occupying the through track");
            var approachPath = resolved.get("approach");
            var throughPath = resolved.get("straight");
            var clearPath = resolved.get("clear");
            helper.assertTrue(approachPath != null && throughPath != null && clearPath != null, "The three parts of the passing route resolve");
            var train = new Train(UUID.randomUUID(), UUID.randomUUID(), graph, List.of(), List.of(), false, 0);
            var destination = EdgePointType.STATION.create();
            var switchToMain = Couple.create(graph.locateNode(nodes.get(1)), graph.locateNode(nodes.get(2)));
            train.navigation.startNavigation(new DiscoveredPath(25, 25, List.of(switchToMain), destination));
            var reservation = net.createmod.catnip.data.Pair.of(UUID.randomUUID(), true);
            train.navigation.waitingForSignal = reservation;
            helper.assertTrue(RailSectionGraph.follows(train, approachPath.entry(), throughPath, clearPath, approachPath),
                "The actual native navigation selects the expected passing track");
            helper.assertTrue(RailSectionGraph.follows(train, approachPath.entry(), throughPath, clearPath, approachPath)
                    && train.navigation.waitingForSignal == reservation,
                "Reading the passing track neither consumes the selected switch nor releases a red signal");
            var switchToRefuge = Couple.create(graph.locateNode(nodes.get(1)), graph.locateNode(nodes.get(3)));
            train.navigation.startNavigation(new DiscoveredPath(25, 25, List.of(switchToRefuge), destination));
            helper.assertFalse(RailSectionGraph.follows(train, approachPath.entry(), throughPath, clearPath, approachPath),
                "The local must not wait for a train which was sent through its refuge instead");
        } finally {
            com.simibubi.create.Create.RAILWAYS.trackNetworks.remove(graph.id);
        }
        helper.succeed();
    }

    private static RailServiceConfig.Section section(GameTestHelper helper, String key, RailServiceConfig.Anchor... anchors) {
        return new RailServiceConfig.Section(key, key, helper.getLevel().dimension().location(), "", RailServiceConfig.Role.MAIN,
            List.of(anchors), 0, 0, List.of());
    }

    @GameTest(template = "test_empty")
    public static void destinationSwitchIsDeniedForImpossibleOrUnsafeTrainStates(GameTestHelper helper) {
        var level = helper.getLevel();
        var graph = new TrackGraph();
        var station = EdgePointType.STATION.create();
        station.setId(UUID.randomUUID());
        var pos = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
        var from = new TrackNodeLocation.DiscoveredLocation(level, pos).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        var to = new TrackNodeLocation.DiscoveredLocation(level, pos.add(16, 0, 0)).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(from);
        graph.createNodeIfAbsent(to);
        graph.connectNodes(level, from, to, null);
        station.setLocation(Couple.create(from, to), 8);
        graph.addPoint(EdgePointType.STATION, station);
        var owner = UUID.randomUUID();
        var train = new Train(UUID.randomUUID(), owner, graph, List.of(), List.of(), false, 0);
        train.currentStation = station.id;
        var schedule = new Schedule();
        schedule.entries.add(new ScheduleEntry(new ChangeTitleInstruction(), List.of()));
        train.runtime.setSchedule(schedule, false);
        var request = new RailServiceData.Request("long", station.id, owner, false);
        helper.assertTrue(RailServices.canChangeSchedule(train, request), "The actual schedule is idle at the requested platform");
        helper.assertFalse(RailServices.canChangeSchedule(train, new RailServiceData.Request("long", station.id, UUID.randomUUID(), false)),
            "A stale request by a different owner cannot change a train");
        helper.assertFalse(RailServices.canChangeSchedule(train, new RailServiceData.Request("long", UUID.randomUUID(), owner, true)),
            "Operator authority cannot skip the matching platform check");
        train.navigation.waitingForSignal = net.createmod.catnip.data.Pair.of(UUID.randomUUID(), true);
        helper.assertFalse(RailServices.canChangeSchedule(train, request), "Even an inconsistent at-platform red signal state blocks changes");
        train.navigation.waitingForSignal = null;
        train.runtime.state = ScheduleRuntime.State.POST_TRANSIT;
        helper.assertFalse(RailServices.canChangeSchedule(train, request), "Create's current wait conditions are preserved");
        train.runtime.state = ScheduleRuntime.State.PRE_TRANSIT;
        train.speed = -.01;
        helper.assertFalse(RailServices.canChangeSchedule(train, request), "A backward creep is motion even with a current station");
        train.speed = 0;
        train.manualTick = true;
        helper.assertFalse(RailServices.canChangeSchedule(train, request), "Timetable updates leave a manually operated train alone");
        train.manualTick = false;
        train.derailed = true;
        helper.assertFalse(RailServices.canChangeSchedule(train, request), "A derailed train cannot receive a new route");
        helper.assertTrue(train.runtime.schedule == schedule && train.navigation.destination == null,
            "Failed conditions leave the schedule and native navigation unchanged");
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void malformedRailwayReloadLeavesTheAcceptedConfigurationInUse(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var source = server.createCommandSourceStack();
        var file = server.getWorldPath(LevelResource.ROOT).resolve("serverconfig/cfs-rail-services.json");
        var saved = RailServiceData.get(server);
        String before = saved.configuration;
        try {
            Files.createDirectories(file.getParent());
            byte[] original = Files.exists(file) ? Files.readAllBytes(file) : null;
            try {
                var commands = server.getCommands().getDispatcher();
                String valid = "{\"routes\":{\"test_line\":{\"name\":\"Test line\"}}}";
                Files.writeString(file, valid);
                helper.assertTrue(commands.execute("cfsdispatch reload", source) == 1 && valid.equals(saved.configuration),
                    "The admin reload imports a valid new railway");
                for (String invalid : List.of("{", "{\"sections\":{\"missing\":{\"anchors\":[[0,1,0,\"up\"],[1,1,0,\"east\"]]}}}")) {
                    Files.writeString(file, invalid);
                    helper.assertTrue(commands.execute("cfsdispatch reload", source) == 0 && valid.equals(saved.configuration),
                        "Syntax damage and an impossible anchor cannot overwrite the accepted configuration");
                }
            } finally {
                if (original == null) {
                    Files.deleteIfExists(file);
                } else {
                    Files.write(file, original);
                }
            }
        } catch (IOException | com.mojang.brigadier.exceptions.CommandSyntaxException exception) {
            throw new AssertionError(exception);
        } finally {
            saved.configuration = before;
            saved.setDirty();
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void fourNativeTrainsCountOnceOnSharedTrackAndTwoReachTheOuterSection(GameTestHelper helper) {
        var level = helper.getLevel();
        var graph = new TrackGraph();
        var origin = helper.absolutePos(new BlockPos(2, 2, 2));
        var point = Vec3.atBottomCenterOf(origin);
        var from = new TrackNodeLocation.DiscoveredLocation(level, point).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        var to = new TrackNodeLocation.DiscoveredLocation(level, point.add(40, 0, 0)).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(from);
        graph.createNodeIfAbsent(to);
        graph.connectNodes(level, from, to, null);
        var edge = graph.getConnectionsFrom(graph.locateNode(from)).get(graph.locateNode(to));
        var names = List.of("Dispatch A", "Dispatch B", "Dispatch D");
        var stops = new java.util.ArrayList<UUID>();
        for (int i = 0; i < names.size(); i++) {
            var station = EdgePointType.STATION.create();
            station.name = names.get(i);
            station.setId(UUID.randomUUID());
            station.setLocation(Couple.create(from, to), 2 + i * 16);
            graph.addPoint(EdgePointType.STATION, station);
            stops.add(station.id);
        }
        var trains = new java.util.ArrayList<Train>();
        var assignments = new com.google.gson.JsonObject();
        for (int i = 0; i < 4; i++) {
            var car = new Carriage(new CarriageBogey(com.simibubi.create.AllBlocks.SMALL_BOGEY.get(), false, new CompoundTag()), null, 0);
            var train = new Train(UUID.randomUUID(), UUID.randomUUID(), graph, List.of(car), List.of(), true, 0);
            var schedule = new Schedule();
            boolean longRun = i % 2 == 0;
            schedule.cyclic = !longRun;
            for (String name : names.subList(0, longRun ? 3 : 2)) {
                var destination = new com.simibubi.create.content.trains.schedule.destination.DestinationInstruction();
                destination.getData().putString("Text", name);
                schedule.entries.add(new ScheduleEntry(destination, List.of()));
            }
            train.runtime.setSchedule(schedule, false);
            trains.add(train);
            assignments.addProperty(train.id.toString(), longRun ? "long" : "short");
            com.simibubi.create.Create.RAILWAYS.trains.put(train.id, train);
        }
        var saved = RailServiceData.get(level.getServer());
        String previous = saved.configuration;
        var format = """
            {"routes":{"main":{},"outer":{}},"services":{"local":{"name":"普通"}},
             "sections":{
              "ab":{"route":"main","anchors":[[%4$d,%5$d,%6$d,"east"],[%7$d,%5$d,%6$d,"east"]],"departures":4,"period":720},
              "ba":{"route":"main","anchors":[[%7$d,%5$d,%6$d,"west"],[%4$d,%5$d,%6$d,"west"]],"departures":2,"period":720},
              "bd":{"route":"outer","anchors":[[%7$d,%5$d,%6$d,"east"],[%8$d,%5$d,%6$d,"east"]],"departures":2,"period":720}},
             "patterns":{
              "long":{"service":"local","destination":"%3$s","cyclic":false,"calls":[
               {"station":"%1$s","route":"main","sections":["ab"]},{"station":"%2$s","route":"outer","sections":["bd"]},{"station":"%3$s","route":"outer"}]},
              "short":{"service":"local","destination":"%2$s","calls":[
               {"station":"%1$s","route":"main","sections":["ab"]},{"station":"%2$s","route":"main","sections":["ba"],"turnback":true,"destination":"%1$s"}]}},
             "trains":%9$s}
            """;
        long tick = level.getGameTime();
        com.simibubi.create.Create.RAILWAYS.trackNetworks.put(graph.id, graph);
        try {
            saved.configuration = format.formatted(stops.get(0), stops.get(1), stops.get(2), origin.getX() + 2, origin.getY(), origin.getZ(),
                origin.getX() + 18, origin.getX() + 34, assignments);
            RailServices.update(level.getServer(), tick);
            helper.assertTrue(trains.stream().allMatch(train -> RailServices.managed(train.id)), "Actual Create timetables bind to both registered patterns");
            for (int i = 0; i < trains.size(); i++) {
                for (int moment = 0; moment < 7; moment++) {
                    move(trains.get(i), edge, stops, i % 2 == 0, moment, tick + 3600L * i + moment);
                }
            }
            long end = tick + 10806;
            helper.assertTrue(RailServices.sectionDepartures("ab", end) == 4 && RailServices.sectionDepartures("bd", end) == 2
                    && RailServices.sectionDepartures("ba", end) == 2,
                "Four share the outbound section, two enter the second route and the two short trains return separately");
            helper.assertTrue(RailServices.sectionDepartures("ab", end + 14_400) == 0,
                "Historic crossings expire outside the selected frame");
        } finally {
            saved.configuration = previous;
            trains.forEach(train -> com.simibubi.create.Create.RAILWAYS.trains.remove(train.id));
            com.simibubi.create.Create.RAILWAYS.trackNetworks.remove(graph.id);
            RailServices.update(level.getServer(), tick);
        }
        helper.succeed();
    }

    private static void move(Train train, com.simibubi.create.content.trains.graph.TrackEdge edge, List<UUID> stops,
                             boolean longRun, int moment, long tick) {
        // The replay includes a point outside the configured path and a return to it before the next platform.
        double position = switch (moment) {
            case 0, 2 -> 1;
            case 1, 3 -> 5;
            case 4 -> 18;
            default -> longRun ? 22 : 15;
        };
        var car = train.carriages.getFirst();
        var head = car.getLeadingPoint();
        var tail = car.getTrailingPoint();
        for (var point : List.of(head, tail)) {
            point.edge = edge;
            point.node1 = edge.node1;
            point.node2 = edge.node2;
        }
        head.position = position;
        tail.position = Math.max(0, position - 1);
        train.speed = moment >= 5 && !longRun ? -.25 : .25;
        train.currentStation = moment == 0 ? stops.getFirst() : moment == 4 ? stops.get(1) : null;
        train.runtime.state = train.currentStation == null ? ScheduleRuntime.State.IN_TRANSIT : ScheduleRuntime.State.POST_TRANSIT;
        train.runtime.currentEntry = moment == 0 ? 0 : moment < 5 ? 1 : longRun ? 2 : 0;
        RailServices.observe(train, tick);
    }
}
