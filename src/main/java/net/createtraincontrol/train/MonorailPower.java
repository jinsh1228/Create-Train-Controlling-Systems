package net.createtraincontrol.train;

import net.createtraincontrol.registry.CTBlocks;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import com.george_vi.electroenergetics.devices.device.SimulatedDeviceType;
import com.george_vi.electroenergetics.events.AddToElectricGraphEvent;
import com.george_vi.electroenergetics.foundation.device.SimpleNonTickingElectricalDevice;
import com.george_vi.electroenergetics.foundation.nodes.AttachedNode;
import com.george_vi.electroenergetics.foundation.nodes.InWorldNode;
import com.george_vi.electroenergetics.foundation.nodes.Node;
import com.george_vi.electroenergetics.mixin_interfaces.ICEETrainExtension;
import com.george_vi.electroenergetics.simulation.CircuitBuilder;
import com.george_vi.electroenergetics.simulation.electrical_properties.ElectricalProperties;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackGraphHelper;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import net.createfrontier.registry.FSBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Each continuous monorail beam carries a supply and a return conductor in CEE's circuit. */
public final class MonorailPower {
    private static final ResourceLocation MONORAIL = ResourceLocation.fromNamespaceAndPath("railways", "monorail");
    private static final double OHMS_PER_BLOCK = .00005;
    private static final double CONTACT_OHMS = .0001;
    private static final int MAX_EDGES = 4096;

    private record Poles(Node supply, Node returnPath) { }
    private record Position(TrackGraph graph, TrackEdge edge, double distance) { }
    private record Tap(double distance, Poles poles) { }
    record VoltageTap(double fraction, Node supply, Node returnPath) { }
    private record Rail(TrackEdge first, TrackEdge last) { }
    private record Layout(ResourceKey<Level> dimension, int checksum, long tick,
                          Map<TrackEdge, Rail> rails, Map<TrackEdge, List<TrackEdge>> neighbours) { }
    private static final Map<TrackGraph, Layout> LAYOUTS = new HashMap<>();

    private MonorailPower() { }

    public static boolean isMonorail(TrackEdge edge) {
        return edge != null && !edge.isInterDimensional() && edge.getTrackMaterial().trackType.id.equals(MONORAIL);
    }

    private static TrackEdge reverse(TrackGraph graph, TrackEdge edge) {
        return graph.getConnectionsFrom(edge.node2).get(edge.node1);
    }

    private static TrackEdge canonical(TrackGraph graph, TrackEdge edge) {
        return edge.node1.getNetId() < edge.node2.getNetId() ? edge : reverse(graph, edge);
    }

    private static Position locate(TrackGraph graph, TrackEdge edge, double distance) {
        if (!isMonorail(edge) || !isMonorail(reverse(graph, edge))) {
            return null;
        }
        var rail = canonical(graph, edge);
        double position = Math.clamp(distance, 0, edge.getLength());
        return new Position(graph, rail, rail == edge ? position : edge.getLength() - position);
    }

    private static boolean inLevel(TrackEdge edge, Level level) {
        return edge != null && edge.node1.getLocation().getDimension().equals(level.dimension())
            && edge.node2.getLocation().getDimension().equals(level.dimension());
    }

    /** The installation is saved by CEE. Retain the last valid graph attachment while its chunk is unloaded. */
    public static final class Feeder extends SimpleNonTickingElectricalDevice {
        private Position position;
        private int checksum;
        private long recheck;
        private String shape = "";

        public Feeder(Level level, BlockPos pos, DevicesSavedData data, SimulatedDeviceType<?> type) {
            super(level, pos, data, type);
        }

        @Override
        public boolean shouldRemove(BlockState oldState, BlockState newState) {
            return oldState.getBlock() != newState.getBlock();
        }

        @Override
        public void write(CompoundTag tag) {
            tag.putString("Shape", shape);
        }

        @Override
        public void read(CompoundTag tag) {
            shape = tag.getString("Shape");
        }

        @Override
        public void update() {
            position = null;
            recheck = 0;
        }

        private Position position(ServerLevel world) {
            long now = world.getGameTime();
            var state = world.isLoaded(pos) ? world.getBlockState(pos) : null;
            if (state != null && !state.is(CTBlocks.MONORAIL_FEED.get())) {
                update();
                return null;
            }
            if (position != null && Create.RAILWAYS.trackNetworks.get(position.graph().id) == position.graph()
                    && position.graph().getConnectionsFrom(position.edge().node1).get(position.edge().node2) == position.edge()
                    && position.graph().getChecksum() == checksum && (state == null || now < recheck)) {
                return position;
            }
            if (position == null && now < recheck) {
                return null;
            }
            recheck = now + 20;
            position = null;
            if (state != null) {
                var current = state.getValue(TrackBlock.SHAPE);
                shape = current.getSerializedName();
                if (current != TrackShape.XO && current != TrackShape.ZO) {
                    return null;
                }
                var found = TrackGraphHelper.getGraphLocationAt(world, pos, Direction.AxisDirection.POSITIVE, current.getAxes().getFirst());
                if (found != null) {
                    position = locate(found.graph, found.graph.getConnection(found.edge.map(found.graph::locateNode)), found.position);
                }
            }
            if (position == null && (shape.equals("xo") || shape.equals("zo"))) {
                position = locateStraight(world);
            }
            if (position != null) {
                checksum = position.graph().getChecksum();
            }
            return position;
        }

        private Position locateStraight(ServerLevel world) {
            Vec3 at = Vec3.atBottomCenterOf(pos);
            for (var graph : Create.RAILWAYS.trackNetworks.values()) {
                for (var node : graph.getNodes()) {
                    for (TrackEdge edge : graph.getConnectionsFrom(graph.locateNode(node)).values()) {
                        if (!isMonorail(edge) || !inLevel(edge, world) || edge.isTurn() || canonical(graph, edge) != edge) {
                            continue;
                        }
                        Vec3 start = edge.getPosition(graph, 0);
                        Vec3 axis = edge.getPosition(graph, 1).subtract(start);
                        if (Math.abs(axis.y) > .001 || (shape.equals("xo") ? Math.abs(axis.z) > .001 : Math.abs(axis.x) > .001)) {
                            continue;
                        }
                        double fraction = at.subtract(start).dot(axis) / axis.lengthSqr();
                        if (fraction >= 0 && fraction <= 1 && start.add(axis.scale(fraction)).distanceToSqr(at) < 1e-6) {
                            return locate(graph, edge, fraction * edge.getLength());
                        }
                    }
                }
            }
            return null;
        }
    }

    static void connect(AddToElectricGraphEvent event) {
        if (CTBlocks.MONORAIL_FEED == null) {
            return;
        }
        var taps = new HashMap<TrackGraph, Map<TrackEdge, List<Tap>>>();
        for (var device : DevicesSavedData.load(event.level).getDevices()) {
            if (!(device instanceof Feeder feeder)) {
                continue;
            }
            var top = new Poles(new InWorldNode(0, feeder.pos), new InWorldNode(1, feeder.pos));
            var bottom = new Poles(new InWorldNode(2, feeder.pos), new InWorldNode(3, feeder.pos));
            if (!event.sd.hasNode((InWorldNode) top.supply()) || !event.sd.hasNode((InWorldNode) bottom.supply())) {
                continue;
            }
            link(event.builder, top, bottom, CONTACT_OHMS);
            var position = feeder.position(event.level);
            if (position != null) {
                addTap(taps.computeIfAbsent(position.graph(), ignored -> new HashMap<>()), position, top);
            }
        }
        if (taps.isEmpty()) {
            LAYOUTS.values().removeIf(layout -> layout.dimension().equals(event.level.dimension()));
            MonorailContacts.clear(event.level);
            return;
        }
        LAYOUTS.keySet().removeIf(graph -> Create.RAILWAYS.trackNetworks.get(graph.id) != graph);
        var trains = new HashMap<TrackGraph, List<Train>>();
        for (var train : Create.RAILWAYS.trains.values()) {
            if (!train.derailed && taps.containsKey(train.graph)) {
                trains.computeIfAbsent(train.graph, ignored -> new ArrayList<>()).add(train);
            }
        }
        int[] nextNode = {0};
        var electricalRails = new HashMap<TrackEdge, MonorailContacts.Rail>();
        for (var entry : taps.entrySet()) {
            var graph = entry.getKey();
            var contacts = entry.getValue();
            var layout = layout(graph, event.level);
            Set<TrackEdge> live = connected(graph, layout, contacts.keySet());
            if (live.isEmpty()) {
                continue;
            }
            for (var train : trains.getOrDefault(graph, List.of())) {
                attachTrain(event, train, live, contacts);
            }
            var joints = new HashMap<TrackEdge, Poles>();
            for (var edge : live) {
                var rail = layout.rails().get(edge);
                var first = joints.computeIfAbsent(rail.first(), ignored -> railPoles(nextNode[0]++));
                var last = joints.computeIfAbsent(rail.last(), ignored -> railPoles(nextNode[0]++));
                double before = 0;
                var previous = first;
                var voltages = new ArrayList<VoltageTap>();
                voltages.add(voltageTap(0, first));
                var onRail = contacts.get(edge);
                if (onRail != null) {
                    onRail.sort(Comparator.comparingDouble(Tap::distance));
                    for (var tap : onRail) {
                        link(event.builder, previous, tap.poles(), resistance(tap.distance() - before));
                        previous = tap.poles();
                        before = tap.distance();
                        voltages.add(voltageTap(before / edge.getLength(), previous));
                    }
                }
                link(event.builder, previous, last, resistance(edge.getLength() - before));
                voltages.add(voltageTap(1, last));
                electricalRails.put(edge, new MonorailContacts.Rail(graph, voltages));
            }
        }
        MonorailContacts.update(event, electricalRails);
    }

    private static VoltageTap voltageTap(double fraction, Poles poles) {
        return new VoltageTap(fraction, poles.supply(), poles.returnPath());
    }

    private static Poles railPoles(int id) {
        return new Poles(new AttachedNode(id, "CFSMonorailSupply"), new AttachedNode(id, "CFSMonorailReturn"));
    }

    private static double resistance(double length) {
        return Math.max(CONTACT_OHMS, length * OHMS_PER_BLOCK);
    }

    private static void link(CircuitBuilder builder, Poles first, Poles next, double ohms) {
        if (!first.equals(next)) {
            builder.connect(first.supply(), next.supply(), ElectricalProperties.resistor(ohms));
            builder.connect(first.returnPath(), next.returnPath(), ElectricalProperties.resistor(ohms));
        }
    }

    private static void addTap(Map<TrackEdge, List<Tap>> taps, Position position, Poles poles) {
        taps.computeIfAbsent(position.edge(), ignored -> new ArrayList<>()).add(new Tap(position.distance(), poles));
    }

    private static void attachTrain(AddToElectricGraphEvent event, Train train, Set<TrackEdge> live, Map<TrackEdge, List<Tap>> contacts) {
        var state = TrainTraction.state(train);
        if (state == null || state.ratedElectric <= 0) {
            return;
        }
        var data = ((ICEETrainExtension) train).getElectricTrainData();
        if (data.trainNode != null && data.wireCutHandle != null) {
            return; // CEE already attached an active pantograph.
        }
        for (var carriage : train.carriages) {
            for (var bogey : List.of(carriage.getLeadingPoint(), carriage.getTrailingPoint())) {
                var position = pickup(train, bogey, live, event.level);
                if (position == null) {
                    continue;
                }
                var id = "CFSMonorailTrain/" + train.id;
                data.trainNode = new AttachedNode(0, id);
                data.groundNode = new AttachedNode(1, id);
                data.connectedWireState = event.sd.wireSimulationState;
                addTap(contacts, position, new Poles(data.trainNode, data.groundNode));
                return; // A consist must not electrically bridge isolated rail circuits.
            }
        }
    }

    private static Position pickup(Train train, TravellingPoint point, Set<TrackEdge> live, ServerLevel level) {
        if (!inLevel(point.edge, level)) {
            return null;
        }
        var position = locate(train.graph, point.edge, point.position);
        return position != null && live.contains(position.edge()) ? position : null;
    }

    private static Set<TrackEdge> connected(TrackGraph graph, Layout layout, Set<TrackEdge> seeds) {
        var live = new HashSet<TrackEdge>();
        var queue = new ArrayDeque<TrackEdge>();
        seeds.stream().filter(layout.rails()::containsKey).forEach(queue::add);
        while (!queue.isEmpty()) {
            var edge = queue.remove();
            if (graph.getConnectionsFrom(edge.node1).get(edge.node2) == edge && live.add(edge)) {
                if (live.size() > MAX_EDGES) {
                    return Set.of();
                }
                queue.addAll(layout.neighbours().get(edge));
            }
        }
        return live;
    }

    private static Layout layout(TrackGraph graph, ServerLevel level) {
        int checksum = graph.getChecksum();
        long tick = level.getGameTime();
        var cached = LAYOUTS.get(graph);
        if (cached != null && cached.dimension().equals(level.dimension()) && cached.checksum() == checksum && tick - cached.tick() < 20) {
            return cached;
        }
        var ports = new HashMap<TrackEdge, TrackEdge>();
        var rails = new HashMap<TrackEdge, Rail>();
        for (var location : graph.getNodes()) {
            var node = graph.locateNode(location);
            var outward = graph.getConnectionsFrom(node).values().stream()
                .filter(edge -> isMonorail(edge) && inLevel(edge, level) && isMonorail(reverse(graph, edge))).toList();
            for (int i = 0; i < outward.size(); i++) {
                var arm = outward.get(i);
                ports.put(arm, arm);
                for (int j = 0; j < i; j++) {
                    var other = outward.get(j);
                    // Valid continuations join conductors. Crossing tracks sharing a node remain insulated.
                    if (reverse(graph, arm).canTravelTo(other) || reverse(graph, other).canTravelTo(arm)) {
                        ports.put(root(ports, other), root(ports, arm));
                    }
                }
            }
        }
        var byJoint = new HashMap<TrackEdge, List<TrackEdge>>();
        for (var edge : ports.keySet()) {
            if (canonical(graph, edge) == edge) {
                var first = root(ports, edge);
                var last = root(ports, reverse(graph, edge));
                rails.put(edge, new Rail(first, last));
                byJoint.computeIfAbsent(first, ignored -> new ArrayList<>()).add(edge);
                byJoint.computeIfAbsent(last, ignored -> new ArrayList<>()).add(edge);
            }
        }
        var neighbours = new HashMap<TrackEdge, List<TrackEdge>>();
        rails.forEach((edge, rail) -> {
            var adjacent = new ArrayList<>(byJoint.get(rail.first()));
            adjacent.addAll(byJoint.get(rail.last()));
            neighbours.put(edge, adjacent);
        });
        var rebuilt = new Layout(level.dimension(), checksum, tick, rails, neighbours);
        LAYOUTS.put(graph, rebuilt);
        return rebuilt;
    }

    private static TrackEdge root(Map<TrackEdge, TrackEdge> ports, TrackEdge arm) {
        while (ports.get(arm) != arm) {
            arm = ports.get(arm);
        }
        return arm;
    }

    static void clear() {
        LAYOUTS.clear();
        MonorailContacts.clear();
    }
}
