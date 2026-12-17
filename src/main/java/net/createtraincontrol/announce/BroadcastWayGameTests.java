package net.createtraincontrol.announce;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.track.TrackMaterial;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.createmod.catnip.data.Couple;
import net.createtraincontrol.CreateTrainControl;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The approach and passing broadcasts' look along a train's way: the stations it passes and the train detectors. */
@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class BroadcastWayGameTests {
    @GameTest(template = "test_empty")
    public static void wayListsPassedStationsAndDetectorsBeforeTheStop(GameTestHelper helper) {
        var level = helper.getLevel();
        var graph = new TrackGraph();
        Create.RAILWAYS.trackNetworks.put(graph.id, graph);
        UUID detector = UUID.randomUUID();
        TrainSignals signals = TrainSignals.get(level.getServer());
        try {
            Vec3 origin = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 2, 2)));
            var a = node(level, graph, origin, 0);
            var b = node(level, graph, origin, 100);
            graph.connectNodes(level, a, b, null);
            GlobalStation left = station(graph, a, b, 10, "Left");
            GlobalStation passed = station(graph, a, b, 40, "Passed");
            GlobalStation stop = station(graph, a, b, 90, "Stop");
            var observer = EdgePointType.OBSERVER.create();
            observer.setId(detector);
            observer.setLocation(Couple.create(a, b), 60);
            graph.addPoint(EdgePointType.OBSERVER, observer);
            signals.setChannel(detector, "test");

            Train train = train(graph, a, b, 10.5);
            train.navigation.destination = stop;
            train.navigation.distanceToDestination = 79.5;
            List<GlobalStation> way = TrainBroadcasts.way(level.getServer(), train, stop, left.id);
            helper.assertTrue(way.equals(Arrays.asList(passed, null, stop)),
                "Leaving Left: Passed, then the detector, then the stop, not the station just left: " + names(way));

            Train beyond = train(graph, a, b, 65);
            beyond.navigation.destination = stop;
            beyond.navigation.distanceToDestination = 25;
            helper.assertTrue(TrainBroadcasts.way(level.getServer(), beyond, stop, null).equals(List.of(stop)),
                "Past the detector only the stop is ahead");
            helper.succeed();
        } finally {
            signals.remove(detector);
            Create.RAILWAYS.trackNetworks.remove(graph.id);
        }
    }

    private static String names(List<GlobalStation> way) {
        return way.stream().map(station -> station == null ? "detector" : station.name).toList().toString();
    }

    private static TrackNodeLocation.DiscoveredLocation node(net.minecraft.server.level.ServerLevel level, TrackGraph graph, Vec3 origin, double x) {
        var node = new TrackNodeLocation.DiscoveredLocation(level, origin.add(x, 0, 0)).withNormal(new Vec3(0, 1, 0)).materialA(TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(node);
        return node;
    }

    private static GlobalStation station(TrackGraph graph, TrackNodeLocation a, TrackNodeLocation b, double distance, String name) {
        GlobalStation station = EdgePointType.STATION.create();
        station.setId(UUID.randomUUID());
        station.setLocation(Couple.create(a, b), distance);
        station.name = name;
        graph.addPoint(EdgePointType.STATION, station);
        return station;
    }

    private static Train train(TrackGraph graph, TrackNodeLocation from, TrackNodeLocation to, double position) {
        var carriage = new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, new CompoundTag()), null, 0);
        var edge = graph.getConnectionsFrom(graph.locateNode(from)).get(graph.locateNode(to));
        var lead = carriage.getLeadingPoint();
        var tail = carriage.getTrailingPoint();
        lead.node1 = tail.node1 = edge.node1;
        lead.node2 = tail.node2 = edge.node2;
        lead.edge = tail.edge = edge;
        lead.position = position;
        tail.position = position - 2;
        return new Train(UUID.randomUUID(), UUID.randomUUID(), graph, List.of(carriage), List.of(), true, 0);
    }
}
