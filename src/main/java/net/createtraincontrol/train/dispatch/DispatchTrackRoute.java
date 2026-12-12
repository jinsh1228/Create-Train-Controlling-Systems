package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.function.Predicate;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

final class DispatchTrackRoute {
    private static final double EPSILON = .0001;
    private static final int SEARCH_LIMIT = 8192;
    private static final double REVERSE_COST = 128;

    record Leg(UUID from, UUID to, RailSectionGraph.Path path, boolean reversesAtEnd) { }
    private record State(RailSectionGraph.Point point, boolean passedWaypoint) { }
    private record Step(State state, double cost, Step prior, Platform reversal) { }
    private record Platform(GlobalStation station, RailSectionGraph.Point point, RailSectionGraph.Point reverse) { }
    private record Destination(Step step, RailSectionGraph.Point point, double cost) { }

    private DispatchTrackRoute() { }

    static Map<DispatchTracks.Endpoints, List<Leg>> variants(DispatchTracks.Section section, Map<UUID, GlobalStation> stations, String dimension) {
        var result = new java.util.LinkedHashMap<DispatchTracks.Endpoints, List<Leg>>();
        for (var pair : section.pairs()) {
            var legs = find(section.forPair(pair), stations, dimension);
            if (!legs.isEmpty()) {
                result.put(pair, legs);
            }
        }
        return result;
    }

    static boolean covers(DispatchTracks.Section section, java.util.Set<DispatchTracks.Endpoints> paths) {
        var starts = new java.util.HashSet<UUID>();
        var ends = new java.util.HashSet<UUID>();
        for (var pair : paths) {
            starts.add(pair.from());
            ends.add(pair.to());
        }
        return starts.containsAll(section.starts()) && ends.containsAll(section.ends());
    }

    static List<Leg> find(DispatchTracks.Section section, Map<UUID, GlobalStation> stations, String dimension) {
        var direct = DispatchTracks.resolve(section, stations, dimension);
        if (direct != null) {
            return split(section.from(), section.to(), direct, false);
        }
        var from = stations.get(section.from());
        var to = stations.get(section.to());
        if (from == null || to == null || from.edgeLocation == null || to.edgeLocation == null) {
            return List.of();
        }
        ResourceKey<Level> level = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dimension));
        Predicate<TrackEdge> allowed = edge -> !edge.isInterDimensional() && edge.node1.getLocation().getDimension().equals(level);
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            if (graph.getPoint(EdgePointType.STATION, from.id) != from || graph.getPoint(EdgePointType.STATION, to.id) != to) {
                continue;
            }
            var via = section.via() == null ? List.<RailSectionGraph.Point>of() : DispatchTracks.near(graph, section.via(), level);
            if (section.via() != null && via.isEmpty()) {
                continue;
            }
            var ends = DispatchTracks.points(graph, to).stream().filter(point -> allowed.test(point.edge())
                && (section.mode() == DispatchTracks.Mode.SINGLE || to.canApproachFrom(point.edge().node2))).toList();
            var turns = new HashMap<TrackEdge, List<Platform>>();
            for (var station : graph.getPoints(EdgePointType.STATION)) {
                if (station == from || station == to || station.edgeLocation == null) {
                    continue;
                }
                var points = DispatchTracks.points(graph, station);
                if (points.size() != 2) {
                    continue;
                }
                for (int i = 0; i < 2; i++) {
                    var point = points.get(i);
                    if (allowed.test(point.edge()) && station.canApproachFrom(point.edge().node2)) {
                        turns.computeIfAbsent(point.edge(), ignored -> new ArrayList<>())
                            .add(new Platform(station, point, points.get(1 - i)));
                    }
                }
            }
            var goal = search(graph, DispatchTracks.points(graph, from).stream().filter(point -> allowed.test(point.edge())).toList(),
                ends, turns, via, allowed);
            if (goal != null) {
                return reconstruct(graph, from.id, to.id, goal);
            }
        }
        return List.of();
    }

    private static Destination search(TrackGraph graph, List<RailSectionGraph.Point> starts, List<RailSectionGraph.Point> ends,
                                      Map<TrackEdge, List<Platform>> turns, List<RailSectionGraph.Point> via, Predicate<TrackEdge> allowed) {
        var queue = new PriorityQueue<>(Comparator.comparingDouble(Step::cost)
            .thenComparing(step -> step.state().point().edge().node2.getLocation().toString()));
        var best = new HashMap<State, Double>();
        for (var start : starts) {
            offer(queue, best, new Step(new State(start, via.isEmpty()), 0, null, null));
        }
        Destination goal = null;
        for (int scanned = 0; !queue.isEmpty() && scanned < SEARCH_LIMIT; scanned++) {
            var step = queue.remove();
            if (goal != null && step.cost() >= goal.cost()) {
                break;
            }
            if (step.cost() > best.get(step.state())) {
                continue;
            }
            var point = step.state().point();
            var edge = point.edge();
            for (var end : ends) {
                if (edge == end.edge() && end.distance() >= point.distance()
                        && passed(step.state(), end.distance(), via)) {
                    double cost = step.cost() + end.distance() - point.distance();
                    if (goal == null || cost < goal.cost()) {
                        goal = new Destination(step, end, cost);
                    }
                }
            }
            for (var turn : turns.getOrDefault(edge, List.of())) {
                if (turn.point().distance() < point.distance()) {
                    continue;
                }
                var state = new State(turn.reverse(), passed(step.state(), turn.point().distance(), via));
                offer(queue, best, new Step(state, step.cost() + turn.point().distance() - point.distance() + REVERSE_COST, step, turn));
            }
            boolean passed = passed(step.state(), edge.getLength(), via);
            for (var next : graph.getConnectionsFrom(edge.node2).values()) {
                if (allowed.test(next) && RailSectionGraph.sameRailSystem(edge, next) && edge.canTravelTo(next)) {
                    var state = new State(new RailSectionGraph.Point(next, 0), passed);
                    offer(queue, best, new Step(state, step.cost() + edge.getLength() - point.distance(), step, null));
                }
            }
        }
        return goal;
    }

    private static boolean passed(State state, double distance, List<RailSectionGraph.Point> via) {
        return state.passedWaypoint() || via.stream().anyMatch(point -> point.edge() == state.point().edge()
            && point.distance() >= state.point().distance() - EPSILON && point.distance() <= distance + EPSILON);
    }

    private static void offer(PriorityQueue<Step> queue, Map<State, Double> best, Step step) {
        if (step.cost() < best.getOrDefault(step.state(), Double.POSITIVE_INFINITY)) {
            best.put(step.state(), step.cost());
            queue.add(step);
        }
    }

    private static List<Leg> reconstruct(TrackGraph graph, UUID from, UUID to, Destination goal) {
        var chunks = new ArrayList<Leg>();
        var edges = new ArrayList<TrackEdge>();
        var end = goal.point();
        UUID endId = to;
        boolean reversal = false;
        for (Step at = goal.step(); at != null; at = at.prior()) {
            edges.add(at.state().point().edge());
            if (at.reversal() != null || at.prior() == null) {
                UUID startId = at.reversal() == null ? from : at.reversal().station().id;
                var path = RailSectionGraph.path(graph, edges.reversed(), at.state().point(), end);
                if (path == null || startId.equals(endId)) {
                    return List.of();
                }
                chunks.add(new Leg(startId, endId, path, reversal));
                if (at.reversal() != null) {
                    end = at.reversal().point();
                    endId = startId;
                    reversal = true;
                    edges.clear();
                }
            }
        }
        var legs = new ArrayList<Leg>();
        for (var chunk : chunks.reversed()) {
            legs.addAll(split(chunk.from(), chunk.to(), chunk.path(), chunk.reversesAtEnd()));
        }
        return legs.size() < LineDispatch.MAX_STOPS ? List.copyOf(legs) : List.of();
    }

    private static List<Leg> split(UUID from, UUID to, RailSectionGraph.Path path, boolean reverse) {
        var legs = new ArrayList<Leg>();
        var edges = new ArrayList<>(RailSectionGraph.edges(path));
        if (edges.getFirst() != path.entry().edge()) {
            edges.addFirst(path.entry().edge());
        }
        if (edges.getLast() != path.exit().edge()) {
            edges.addLast(path.exit().edge());
        }
        var start = path.entry();
        UUID startId = from;
        int first = 0;
        for (int i = 0; i < edges.size(); i++) {
            var edge = edges.get(i);
            var range = path.ranges().get(edge);
            if (range == null) {
                continue;
            }
            var platforms = edge.getEdgeData().getPoints().stream().filter(GlobalStation.class::isInstance).map(GlobalStation.class::cast)
                .filter(station -> !station.id.equals(from) && !station.id.equals(to))
                .sorted(Comparator.comparingDouble((GlobalStation station) -> station.getLocationOn(edge)).thenComparing(station -> station.id)).toList();
            for (var station : platforms) {
                double distance = station.getLocationOn(edge);
                double offset = range.offset() + distance - range.from();
                if (distance < range.from() - EPSILON || distance > range.to() + EPSILON
                        || offset <= EPSILON || offset >= path.length() - EPSILON) {
                    continue;
                }
                var point = new RailSectionGraph.Point(edge, distance);
                var part = RailSectionGraph.path(path.graph(), edges.subList(first, i + 1), start, point);
                if (part != null) {
                    legs.add(new Leg(startId, station.id, part, false));
                    start = point;
                    startId = station.id;
                    first = i;
                }
            }
        }
        var last = RailSectionGraph.path(path.graph(), edges.subList(first, edges.size()), start, path.exit());
        if (last != null) {
            legs.add(new Leg(startId, to, last, reverse));
        }
        return legs.size() < LineDispatch.MAX_STOPS ? List.copyOf(legs) : List.of();
    }
}
