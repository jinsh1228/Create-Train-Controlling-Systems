package net.createtraincontrol.train.dispatch;

import net.createtraincontrol.CreateTrainControl;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonParser;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.TrackMaterial;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DispatchDiagramGameTests {
    private DispatchDiagramGameTests() { }

    /**
     * A local and a rapid share the approach and the exit of a passing track: the local's leg runs through the refuge,
     * the rapid's through the main track. The diagram puts the refuge on the passing lane beside the main track, joins
     * them with turnouts, and places a train standing on the refuge there.
     */
    @GameTest(template = "test_empty")
    public static void passingTrackIsDrawnBesideTheMainTrackWithItsTrain(GameTestHelper helper) {
        if (!net.createtraincontrol.compat.Mods.NAVIGATOR) {
            helper.succeed();
            return;
        }
        passingTrack(helper, false);
    }

    @GameTest(template = "test_empty")
    public static void passingTrackAcrossStationCallsStaysConnected(GameTestHelper helper) {
        passingTrack(helper, true);
    }

    private static void passingTrack(GameTestHelper helper, boolean split) {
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
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var c = UUID.randomUUID();
        String json = """
            {"routes":{"main":{"name":"本線"}},
             "services":{"local":{"name":"普通","shortName":"普"},"rapid":{"name":"快速","shortName":"快"}},
             "sections":{
               "approach":{"route":"main","anchors":[%1$s,%2$s]},
               "straight":{"route":"main","role":"through","anchors":[%2$s,%3$s,%4$s]},
               "siding":{"route":"main","role":"refuge","anchors":[%2$s,%5$s,%4$s]},
               "clear":{"route":"main","anchors":[%4$s,%6$s]}},
             "patterns":{
               "local":{"service":"local","destination":"%8$s","cyclic":false,"calls":[
                 {"station":"%7$s","route":"main","sections":["approach","siding","clear"]},{"station":"%8$s","route":"main"}]},
               "rapid":{"service":"rapid","destination":"%8$s","cyclic":false,"calls":[
                 {"station":"%7$s","route":"main","sections":["approach","straight","clear"]},{"station":"%8$s","route":"main"}]}}}
            """.formatted(anchor(origin.east(3)), anchor(origin.east(6)), anchor(origin.east(12)), anchor(origin.east(27)),
                anchor(origin.east(12).south()), anchor(origin.east(29)), a, c);
        var definition = JsonParser.parseString(json).getAsJsonObject();
        if (split) {
            var parts = definition.getAsJsonObject("sections");
            var lead = parts.getAsJsonObject("approach").deepCopy();
            lead.add("anchors", JsonParser.parseString("[%s,%s]".formatted(anchor(origin.east(6)), anchor(origin.east(12).south()))));
            parts.add("lead", lead);
            var tail = lead.deepCopy();
            tail.add("anchors", JsonParser.parseString("[%s,%s]".formatted(anchor(origin.east(20).south()), anchor(origin.east(27)))));
            parts.add("tail", tail);
            parts.getAsJsonObject("siding").add("anchors", JsonParser.parseString("[%s,%s]"
                .formatted(anchor(origin.east(12).south()), anchor(origin.east(20).south()))));
            definition.getAsJsonObject("patterns").getAsJsonObject("local").add("calls", JsonParser.parseString("""
                [{"station":"%s","route":"main","sections":["approach","lead"]},
                 {"station":"%s","route":"main","sections":["siding","tail","clear"]},
                 {"station":"%s","route":"main"}]
                """.formatted(a, b, c)));
            definition.add("refuges", JsonParser.parseString("""
                [{"local":"local","express":"rapid","platform":"siding","approach":"approach","through":"straight","exit":"clear"}]
                """));
        }
        var config = RailServiceConfig.read(definition.toString());
        var branch = graph.getConnectionsFrom(graph.locateNode(nodes.get(1))).get(graph.locateNode(nodes.get(3)));
        var platformStation = EdgePointType.STATION.create();
        platformStation.name = "B";
        platformStation.setLocation(net.createmod.catnip.data.Couple.create(nodes.get(1), nodes.get(3)), branch.getLength() * .9);
        var first = EdgePointType.STATION.create();
        var last = EdgePointType.STATION.create();
        first.name = "A";
        last.name = "C";
        Map<UUID, com.simibubi.create.content.trains.station.GlobalStation> stations = Map.of(a, first, b, platformStation, c, last);
        com.simibubi.create.Create.RAILWAYS.trackNetworks.put(graph.id, graph);
        try {
            var paths = RailSectionGraph.resolve(config.sections().values());
            helper.assertTrue(paths.keySet().containsAll(List.of("approach", "straight", "siding", "clear")), "Every section of the line resolves");
            var onSiding = new RailSectionGraph.Point(branch, branch.getLength() * .9);
            var positions = new java.util.ArrayList<>(List.of(new RailDiagram.Where(onSiding, null, null), new RailDiagram.Where(null, a, true)));
            if (split) {
                positions.add(new RailDiagram.Where(new RailSectionGraph.Point(branch, branch.getLength() / 5), null, null));
            }
            RailDiagram.clear();
            var diagram = RailDiagram.build(config, paths, stations, "main", positions);
            var names = split ? List.of("A", "B", "C") : List.of("A", "C");
            helper.assertTrue(diagram.stations().equals(names), "The stops become columns in order");
            helper.assertTrue(diagram.segments().stream().anyMatch(segment -> segment.lane() == DispatchDiagram.OUT_LOOP)
                    && diagram.segments().stream().anyMatch(segment -> segment.lane() == DispatchDiagram.OUT_MAIN),
                "The refuge runs on the passing lane beside the outbound main track");
            helper.assertTrue(diagram.segments().stream().allMatch(segment -> segment.x0() >= -1e-4f && segment.x1() <= names.size() - 1 + 1e-4f
                    && segment.x0() <= segment.x1()), "Every block lies between the two stations of its leg");
            helper.assertTrue(diagram.links().stream().anyMatch(link -> link.lane0() == DispatchDiagram.OUT_MAIN && link.lane1() == DispatchDiagram.OUT_LOOP)
                    && diagram.links().stream().anyMatch(link -> link.lane0() == DispatchDiagram.OUT_LOOP && link.lane1() == DispatchDiagram.OUT_MAIN),
                "Turnouts lead into and out of the passing track");
            var onLoop = diagram.marks().stream().filter(mark -> mark.train() == 0).findFirst().orElse(null);
            helper.assertTrue(onLoop != null && onLoop.lane() == DispatchDiagram.OUT_LOOP && onLoop.x() > 0 && onLoop.x() < names.size() - 1 && onLoop.outbound(),
                "A train on the refuge is drawn on the passing track between the stations");
            var atPlatform = diagram.marks().stream().filter(mark -> mark.train() == 1).findFirst().orElse(null);
            helper.assertTrue(atPlatform != null && Math.abs(atPlatform.x()) < .2f, "A train standing off the registered track is drawn at its platform");
            helper.assertTrue(DispatchDiagram.load(diagram.save()).equals(diagram), "The board receives the diagram unchanged");
            if (split) {
                for (var link : diagram.links()) {
                    helper.assertTrue(covered(diagram, link.x0(), link.lane0()) && covered(diagram, link.x1(), link.lane1()),
                        "Each turnout ends on its actual track in the schematic");
                }
                var turning = diagram.marks().stream().filter(mark -> mark.train() == 2).findFirst().orElseThrow();
                helper.assertTrue(turning.lane() > DispatchDiagram.OUT_LOOP && turning.lane() < DispatchDiagram.OUT_MAIN,
                    "A train on the turnout tracks the diagonal between lanes");
                helper.assertTrue(diagram.platforms().stream().anyMatch(platform -> platform.name().equals("B") && platform.lane() == DispatchDiagram.OUT_LOOP),
                    "An intermediate station is attached to its physical passing track");
                var signal = EdgePointType.SIGNAL.create();
                signal.setId(UUID.randomUUID());
                signal.setLocation(net.createmod.catnip.data.Couple.create(nodes.get(0), nodes.get(1)), 5);
                var east = graph.locateNode(nodes.get(1));
                signal.blockEntities.get(!signal.isPrimary(east)).put(origin, false);
                graph.addPoint(EdgePointType.SIGNAL, signal);
                var signalled = RailDiagram.build(config, paths, stations, "main", positions);
                helper.assertTrue(signalled.signals().stream().anyMatch(point -> !point.visible()),
                    "A physical signal still separates blocks on a route that faces the back of its lamp");
                helper.succeed();
                return;
            }

            // An unregistered track between the main and the passing track (a crossover) is drawn between the two lanes.
            graph.connectNodes(level, nodes.get(2), nodes.get(3), null);
            RailDiagram.clear();
            var crossed = RailDiagram.build(config, paths, stations, "main", positions);
            var added = new java.util.ArrayList<>(crossed.links());
            added.removeAll(diagram.links());
            helper.assertTrue(added.size() == 1 && java.util.Set.of(added.getFirst().lane0(), added.getFirst().lane1())
                    .equals(java.util.Set.of((float) DispatchDiagram.OUT_MAIN, (float) DispatchDiagram.OUT_LOOP))
                    && added.getFirst().x0() > .2f && added.getFirst().x0() < .8f,
                "A crossover between the main and the passing track is drawn once, midway between the stations: " + added);
            graph.disconnectNodes(graph.locateNode(nodes.get(2)), graph.locateNode(nodes.get(3)));
            RailDiagram.clear();

            var stops = List.of(new DispatchPanel.Stop("A", "A", -1, -1, false), new DispatchPanel.Stop("C", "C", -1, -1, false));
            var trains = List.of(new DispatchPanel.Train("C", DispatchPanel.OFF_MAP, "waiting", "", 0, "", false, -1, 0, false, true, false),
                new DispatchPanel.Train("C", DispatchPanel.OFF_MAP, "station", "", 0, "", true, -1, 0, false, true, false));
            var panel = new DispatchPanel("本線", 0x62c5af, "running", "", true, 120, true, false, false, 0, 1, 0, 20, stops, trains, diagram);
            var layout = new DispatchLayout(DispatchPanel.load(panel.save()), 8, 3, DispatchLayout.View.MONITOR);
            helper.assertTrue(layout.diagram && !layout.diagramRows.isEmpty() && layout.trains.size() == 2 && layout.stripTrains.isEmpty(),
                "The monitor lays out the diagram with both trains on it");
            var platform = layout.platforms.stream().filter(slot -> slot.name().equals("C")).findFirst().orElseThrow();
            var hit = layout.hit(platform.box().centerX(), platform.box().centerY());
            helper.assertTrue(hit != null && hit.action() == DispatchLayout.Action.STATION && hit.index() == 1,
                "A click on a platform box selects that station's stop");
            var slot = layout.trains.getFirst();
            var picked = layout.hit(slot.tag().centerX(), slot.tag().centerY());
            helper.assertTrue(picked != null && picked.action() == DispatchLayout.Action.TRAIN && picked.index() == slot.index(),
                "A click on a train label selects that train");

            first.setId(a);
            first.setLocation(net.createmod.catnip.data.Couple.create(nodes.get(0), nodes.get(1)), 3);
            last.setId(c);
            last.setLocation(net.createmod.catnip.data.Couple.create(nodes.get(4), nodes.get(5)), 5);
            graph.addPoint(EdgePointType.STATION, first);
            graph.addPoint(EdgePointType.STATION, last);
            var dimension = level.dimension().location().toString();
            var through = DispatchTracks.resolve(new DispatchTracks.Section(UUID.randomUUID(), a, c, DispatchTracks.Mode.THROUGH,
                origin.east(12)), stations, dimension);
            var refuge = DispatchTracks.resolve(new DispatchTracks.Section(UUID.randomUUID(), a, c, DispatchTracks.Mode.REFUGE,
                origin.east(12).south()), stations, dimension);
            helper.assertTrue(through != null && refuge != null && !through.ranges().containsKey(branch) && refuge.ranges().containsKey(branch),
                "Picking two waypoints on the control panel resolves distinct routes from the same platforms");
        } finally {
            com.simibubi.create.Create.RAILWAYS.trackNetworks.remove(graph.id);
            RailDiagram.clear();
        }
        helper.succeed();
    }

    private static boolean covered(DispatchDiagram diagram, float x, float lane) {
        return diagram.segments().stream().anyMatch(segment -> segment.lane() == lane && x >= segment.x0() - .0001f && x <= segment.x1() + .0001f);
    }

    /** Example boards keep their diagrams through the board's data packet, with one mark for each train. */
    @GameTest(template = "test_empty")
    public static void exampleDiagramSurvivesTheBoardPacket(GameTestHelper helper) {
        if (!net.createtraincontrol.compat.Mods.NAVIGATOR) {
            helper.succeed();
            return;
        }
        var panel = DispatchPanel.diagramExample(true, true);
        var loaded = DispatchPanel.load(panel.save());
        helper.assertTrue(loaded.equals(panel), "Every diagram element, train name and service colour reaches the board");
        var layout = new DispatchLayout(loaded, 6, 2, DispatchLayout.View.MONITOR);
        helper.assertTrue(layout.fits && layout.diagram && layout.trains.size() == loaded.trains().size(),
            "The smallest monitor still shows every train of the example");
        helper.assertTrue(layout.platforms.stream().anyMatch(DispatchLayout.PlatformSlot::selected), "The selected station is highlighted");
        String passingStation = loaded.diagram().stations().get(2);
        helper.assertTrue(layout.platforms.stream().filter(slot -> slot.name().equals(passingStation)).count() == 1,
            "A station with passing and through platforms in both directions has only one label");
        helper.succeed();
    }

    private static String anchor(BlockPos pos) {
        return "[%d,%d,%d,\"east\"]".formatted(pos.getX(), pos.getY(), pos.getZ());
    }
}
