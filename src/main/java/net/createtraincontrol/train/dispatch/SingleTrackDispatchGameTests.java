package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.CreateTrainControl;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.destination.ChangeTitleInstruction;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.track.TrackMaterial;

import net.createfrontier.CreateFrontier;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SingleTrackDispatchGameTests {
    @GameTest(template = "test_empty")
    public static void opposingDeparturesQueueAndReleaseAfterTheRearClears(GameTestHelper helper) {
        try (var track = new Railway(helper)) {
            var east = track.train(track.a);
            var west = track.train(track.b);
            var other = track.train(track.b);
            var dispatch = track.dispatch;
            track.westSpan.trains.add(other);
            other.occupiedSignalBlocks.put(track.westSpan.id, track.enterWest.id);
            dispatch.refresh(track.plan, 10);
            helper.assertTrue(dispatch.hold(east, List.of("ab"), track.stop(track.b), true, 10),
                "An unmanaged train with its rear in the single block holds the following train at the station");
            helper.assertTrue(dispatch.hold(west, List.of("ba"), track.stop(track.a), true, 11),
                "The opposing train also waits before it books a path");
            other.backSignalListener().test(0d, Pair.of(track.exitWest, Couple.create(track.edge.node1, track.edge.node2)));
            helper.assertFalse(other.occupiedSignalBlocks.containsKey(track.westSpan.id),
                "Create itself releases the block on the rear signal event");
            track.westSpan.trains.clear();
            dispatch.refresh(track.plan, 15);
            helper.assertTrue(dispatch.hold(west, List.of("ba"), track.stop(track.a), true, 15), "The older clear request goes first");
            helper.assertFalse(dispatch.hold(east, List.of("ab"), track.stop(track.b), true, 15), "The first request may depart");
            helper.assertTrue(dispatch.hold(west, List.of("ba"), track.stop(track.a), true, 15),
                "The claim closes the same-tick gap before the train has booked a Create signal");
            east.navigation.destination = track.b;
            east.currentStation = null;
            east.speed = .5;
            east.occupiedSignalBlocks.put(track.westSpan.id, track.enterWest.id);
            track.westSpan.trains.add(east);
            dispatch.refresh(track.plan, 20);
            helper.assertTrue(dispatch.hold(west, List.of("ba"), track.stop(track.a), true, 20),
                "The actual occupied block takes over from the provisional departure claim");
            east.backSignalListener().test(0d, Pair.of(track.exitWest, Couple.create(track.edge.node1, track.edge.node2)));
            track.westSpan.trains.clear();
            dispatch.refresh(track.plan, 25);
            helper.assertFalse(dispatch.hold(west, List.of("ba"), track.stop(track.a), true, 25),
                "The opposing train can now leave its platform");
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void partialSingleTrackChecksSignalAndReceivingBlockWithoutChangingThem(GameTestHelper helper) {
        try (var track = new Railway(helper)) {
            var local = track.train(track.a);
            var out = track.train(track.c);
            var dispatch = track.dispatch;
            track.enterWest.blockEntities.get(track.enterWest.isPrimary(track.edge.node2)).put(BlockPos.ZERO, true);
            track.arrival.trains.add(out);
            dispatch.refresh(track.plan, 100);
            helper.assertFalse(dispatch.hold(local, List.of("double"), null, true, 100),
                "An ordinary double-track leg receives no single-track hold");
            helper.assertTrue(dispatch.hold(local, List.of("double", "ab"), track.stop(track.b), true, 100),
                "A double-track approach does not cause a departure into a closed single-track entrance");
            helper.assertTrue(dispatch.status(local.id, List.of("ab")) == SingleTrackDispatch.State.SIGNAL
                    && track.enterWest.isForcedRed(track.edge.node2) && local.navigation.waitingForSignal == null,
                "The board reads the native stop signal without simulating a red signal or starting the train");
            track.enterWest.blockEntities.get(track.enterWest.isPrimary(track.edge.node2)).clear();
            dispatch.refresh(track.plan, 105);
            helper.assertTrue(dispatch.hold(local, List.of("ab"), track.stop(track.b), true, 105),
                "With the single block clear, the occupied receiving platform still prevents an approach stop");
            track.arrival.trains.clear();
            track.arrival.reserved = track.exitWest;
            dispatch.refresh(track.plan, 108);
            helper.assertTrue(RailServices.connected(track.paths, List.of("ab", "link", "bc"))
                    && dispatch.hold(local, List.of("ab", "link", "bc"), track.stop(track.c), true, 108),
                "An occupied double-track transition prevents stopping at the exit of the first single-track section");
            track.arrival.reserved = null;
            track.eastSpan.reserved = track.exitEast;
            dispatch.refresh(track.plan, 110);
            helper.assertTrue(dispatch.hold(local, List.of("ab", "link", "bc"), track.stop(track.c), true, 110),
                "A through train needs all single blocks through to its next stop, including the farther reservation");
            helper.assertTrue(track.eastSpan.reserved == track.exitEast, "The dispatch has not touched the native reservation");
            track.eastSpan.reserved = null;
            dispatch.refresh(track.plan, 115);
            helper.assertFalse(dispatch.hold(local, List.of("ab", "link", "bc"), track.stop(track.c), true, 115),
                "Disjoint sequential sections can be claimed as a single departure");
            helper.assertTrue(dispatch.hold(out, List.of("cb"), track.stop(track.b), true, 115),
                "Another route shares the same claim on the far single-track section");
            local.derailed = true;
            dispatch.refresh(track.plan, 120);
            helper.assertFalse(dispatch.hold(out, List.of("cb"), track.stop(track.b), true, 120),
                "A derailed train releases only its unused departure claims");
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void singleTrackRejectsBrokenGeometryOrMissingSignalsAndRecovers(GameTestHelper helper) {
        try (var track = new Railway(helper)) {
            var train = track.train(track.a);
            var dispatch = track.dispatch;
            helper.assertTrue(track.plan.resolved().equals(java.util.Set.of("west", "east")), "Both directions resolve to each native block");
            var wrong = new java.util.HashMap<>(track.paths);
            wrong.put("ba", track.paths.get("cb"));
            var broken = SingleTrackDispatch.resolve(track.config, wrong, track.stations);
            helper.assertTrue(broken.resolved().equals(java.util.Set.of("east")), "A path on different rails is not the reverse route");
            dispatch.refresh(broken, 200);
            helper.assertTrue(dispatch.hold(train, List.of("ab"), track.stop(track.b), false, 200)
                    && dispatch.status(train.id, List.of("ab")) == SingleTrackDispatch.State.CHECK,
                "Unresolved geometry stops additional automatic departures with a diagnostic");
            Create.RAILWAYS.signalEdgeGroups.remove(track.westSpan.id);
            dispatch.refresh(track.plan, 205);
            helper.assertTrue(dispatch.hold(train, List.of("ab"), track.stop(track.b), true, 205),
                "A removed signal block invalidates a cached clearance immediately");
            Create.RAILWAYS.signalEdgeGroups.put(track.westSpan.id, track.westSpan);
            dispatch.refresh(track.plan, 210);
            helper.assertFalse(dispatch.hold(train, List.of("ab"), track.stop(track.b), true, 210),
                "Restoring the native block allows automatic dispatch to resume");
            var saved = DispatchPanel.load(DispatchPanel.serviceExample().save());
            helper.assertTrue(saved.selectedTrain().run().singleTrack().equals("single_wait"), "LCD packets carry the waiting reason");
            helper.assertTrue(new UUID(0, 1).equals(saved.selectedTrain().run().train()) && saved.selectedTrain().run().choiceKey().equals("short"),
                "The LCD retains the displayed pattern key and train ID when the choices are refreshed independently");
        }
        helper.succeed();
    }

    @GameTest(template = "test_empty")
    public static void brokenTrafficSampleAndPathRetriesKeepTheOriginalClaims(GameTestHelper helper) {
        try (var track = new Railway(helper)) {
            var east = track.train(track.a);
            var west = track.train(track.b);
            var dispatch = track.dispatch;
            dispatch.refresh(track.plan, 0);
            helper.assertFalse(dispatch.hold(east, List.of("ab"), track.stop(track.b), true, 0), "East is admitted first");
            track.westSpan.trains = new java.util.AbstractSet<>() {
                @Override public java.util.Iterator<Train> iterator() { throw new java.util.ConcurrentModificationException(); }
                @Override public int size() { return 1; }
            };
            helper.assertFalse(dispatch.refresh(track.plan, 5), "An incomplete occupancy sample is discarded");
            helper.assertTrue(dispatch.hold(west, List.of("ba"), track.stop(track.a), true, 5), "A failed collection keeps the outstanding claim");
            track.westSpan.trains = new java.util.HashSet<>();
            for (long time = 10; time <= 600; time += 5) {
                dispatch.refresh(track.plan, time);
                helper.assertFalse(dispatch.hold(east, List.of("ab"), track.stop(track.b), true, time), "The original admission can retry");
                helper.assertTrue(dispatch.hold(west, List.of("ba"), track.stop(track.a), true, time), "Opposing train stays queued");
            }
            dispatch.refresh(track.plan, 605);
            helper.assertTrue(dispatch.hold(east, List.of("ab"), track.stop(track.b), true, 605), "An unchanged failed path cannot renew the expired grant");
            helper.assertFalse(dispatch.hold(west, List.of("ba"), track.stop(track.a), true, 605), "The waiting train gets the released block");
        }
        helper.succeed();
    }

    static final class Railway implements AutoCloseable {
        final TrackGraph graph = new TrackGraph();
        final TrackEdge edge;
        final TrackNodeLocation.DiscoveredLocation from, to;
        final SignalEdgeGroup left = group(), westSpan = group(), arrival = group(), eastSpan = group(), right = group();
        final SignalBoundary enterWest, exitWest, enterEast, exitEast;
        final GlobalStation a, b, c;
        final Map<UUID, GlobalStation> stations;
        final Map<String, RailSectionGraph.Path> paths;
        final String input;
        final RailServiceConfig config;
        final SingleTrackDispatch.Plan plan;
        final SingleTrackDispatch dispatch = new SingleTrackDispatch();
        final java.util.List<Train> trains = new java.util.ArrayList<>();

        Railway(GameTestHelper helper) {
            var level = helper.getLevel();
            var origin = helper.absolutePos(new BlockPos(2, 2, 2));
            var pos = Vec3.atBottomCenterOf(origin);
            from = new TrackNodeLocation.DiscoveredLocation(level, pos).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
            to = new TrackNodeLocation.DiscoveredLocation(level, pos.add(100, 0, 0)).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
            graph.createNodeIfAbsent(from);
            graph.createNodeIfAbsent(to);
            graph.connectNodes(level, from, to, null);
            edge = graph.getConnectionsFrom(graph.locateNode(from)).get(graph.locateNode(to));
            enterWest = signal(10, left, westSpan);
            exitWest = signal(40, westSpan, arrival);
            enterEast = signal(60, arrival, eastSpan);
            exitEast = signal(90, eastSpan, right);
            a = station(4, "Single A");
            b = station(50, "Single B");
            c = station(96, "Single C");
            stations = Map.of(a.id, a, b.id, b, c.id, c);
            int x = origin.getX();
            input = """
                {"routes":{"line":{}},"sections":{
                  "ab":{"anchors":[[%1$d,%6$d,%7$d,"east"],[%2$d,%6$d,%7$d,"east"]]},
                  "ba":{"anchors":[[%2$d,%6$d,%7$d,"west"],[%1$d,%6$d,%7$d,"west"]]},
                  "link":{"anchors":[[%2$d,%6$d,%7$d,"east"],[%3$d,%6$d,%7$d,"east"]]},
                  "bc":{"anchors":[[%3$d,%6$d,%7$d,"east"],[%4$d,%6$d,%7$d,"east"]]},
                  "cb":{"anchors":[[%4$d,%6$d,%7$d,"west"],[%3$d,%6$d,%7$d,"west"]]}},
                 "singleTracks":{"west":{"forward":"ab","reverse":"ba"},"east":{"forward":"bc","reverse":"cb"}},
                 "patterns":{"all":{"cyclic":false,"destination":"%10$s","calls":[
                   {"station":"%8$s","route":"line","sections":["ab"]},{"station":"%9$s","route":"line","sections":["bc"]},
                   {"station":"%10$s","route":"line"}]},
                   "direct":{"cyclic":false,"destination":"%10$s","calls":[
                   {"station":"%8$s","route":"line","sections":["ab","link","bc"]},{"station":"%10$s","route":"line"}]}}}
                """.formatted(x + 11, x + 39, x + 61, x + 89, x, origin.getY(), origin.getZ(), a.id, b.id, c.id);
            config = RailServiceConfig.read(input);
            Create.RAILWAYS.trackNetworks.put(graph.id, graph);
            paths = RailSectionGraph.resolve(config.sections().values());
            plan = SingleTrackDispatch.resolve(config, paths, stations);
        }

        private static SignalEdgeGroup group() {
            var group = new SignalEdgeGroup(UUID.randomUUID());
            Create.RAILWAYS.signalEdgeGroups.put(group.id, group);
            return group;
        }

        private SignalBoundary signal(int position, SignalEdgeGroup before, SignalEdgeGroup after) {
            var signal = EdgePointType.SIGNAL.create();
            signal.setId(UUID.randomUUID());
            signal.setLocation(Couple.create(from, to), position);
            signal.setGroupAndUpdate(edge.node1, before.id);
            signal.setGroupAndUpdate(edge.node2, after.id);
            graph.addPoint(EdgePointType.SIGNAL, signal);
            return signal;
        }

        private GlobalStation station(int position, String name) {
            var station = EdgePointType.STATION.create();
            station.setId(UUID.randomUUID());
            station.setLocation(Couple.create(from, to), position);
            station.name = name;
            graph.addPoint(EdgePointType.STATION, station);
            return station;
        }

        RailServiceConfig.Call stop(GlobalStation station) {
            return config.patterns().get("all").calls().stream().filter(call -> call.station().equals(station.id)).findFirst().orElseThrow();
        }

        Train train(GlobalStation station) {
            var train = new Train(UUID.randomUUID(), UUID.randomUUID(), graph, List.of(), List.of(), true, 0);
            train.currentStation = station.id;
            var schedule = new Schedule();
            schedule.entries.add(new ScheduleEntry(new ChangeTitleInstruction(), List.of()));
            train.runtime.setSchedule(schedule, false);
            trains.add(train);
            Create.RAILWAYS.trains.put(train.id, train);
            return train;
        }

        @Override
        public void close() {
            trains.forEach(train -> Create.RAILWAYS.trains.remove(train.id));
            Create.RAILWAYS.trackNetworks.remove(graph.id);
            List.of(left, westSpan, arrival, eastSpan, right).forEach(group -> Create.RAILWAYS.signalEdgeGroups.remove(group.id));
        }
    }
}
