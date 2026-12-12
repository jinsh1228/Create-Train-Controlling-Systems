package net.createtraincontrol.train.dispatch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.function.Predicate;

import com.simibubi.create.Create;
import net.createmod.catnip.data.Pair;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

final class RailSectionGraph {
    private static final double EPSILON = .0001;
    private RailSectionGraph() { }

    record Point(TrackEdge edge, double distance) { }
    record Ends(Point head, Point tail, long tick) { }
    record Range(TrackEdge edge, double from, double to, double offset) { }
    record Path(TrackGraph graph, Map<TrackEdge, Range> ranges, double length, Point entry, Point exit, int checksum) {
        double progress(Point point) {
            if (point == null) {
                return -1;
            }
            Range range = ranges.get(point.edge());
            if (range == null || point.distance() < range.from() - EPSILON || point.distance() > range.to() + EPSILON) {
                return -1;
            }
            return Math.clamp((range.offset() + point.distance() - range.from()) / length, 0, 1);
        }

        boolean contains(Ends ends) {
            return ends != null && progress(ends.head()) >= 0 && progress(ends.tail()) >= 0;
        }

        boolean live() {
            return graph.getChecksum() == checksum && intact();
        }

        /** The same track pieces still exist, even if other track on the network changed. */
        boolean intact() {
            return Create.RAILWAYS.trackNetworks.get(graph.id) == graph
                && ranges.keySet().stream().allMatch(edge -> graph.getConnectionsFrom(edge.node1).get(edge.node2) == edge);
        }
    }
    private record Located(TrackGraph graph, Point point, double error) { }
    private record Straight(TrackGraph graph, TrackEdge edge, Vec3 from, Vec3 delta) { }
    private record Step(TrackEdge edge, double cost) { }

    /** Bounded directed path search between real graph points, including curves. */
    static Path shortest(TrackGraph graph, Point from, Point to, Predicate<TrackEdge> allowed) {
        if (from.edge() == to.edge()) {
            return from.distance() < to.distance() ? path(graph, List.of(from.edge()), from, to) : null;
        }
        var queue = new PriorityQueue<>(Comparator.comparingDouble(Step::cost).thenComparing(step -> step.edge().node2.getLocation().toString()));
        var distances = new HashMap<TrackEdge, Double>();
        var previous = new HashMap<TrackEdge, TrackEdge>();
        queue.add(new Step(from.edge(), from.edge().getLength() - from.distance()));
        distances.put(from.edge(), queue.peek().cost());
        int visited = 0;
        while (!queue.isEmpty() && visited < 4096) {
            var step = queue.remove();
            if (step.cost() > distances.get(step.edge())) {
                continue;
            }
            visited++;
            if (step.edge() == to.edge()) {
                var edges = new ArrayList<TrackEdge>();
                for (var edge = to.edge(); edge != null; edge = previous.get(edge)) {
                    edges.add(edge);
                }
                return path(graph, edges.reversed(), from, to);
            }
            for (var next : graph.getConnectionsFrom(step.edge().node2).values()) {
                if (next.isInterDimensional() || !allowed.test(next) || !sameRailSystem(step.edge(), next)
                        || !step.edge().canTravelTo(next)) {
                    continue;
                }
                double cost = step.cost() + (next == to.edge() ? to.distance() : next.getLength());
                if (cost < distances.getOrDefault(next, Double.MAX_VALUE)) {
                    distances.put(next, cost);
                    previous.put(next, step.edge());
                    queue.add(new Step(next, cost));
                }
            }
        }
        return null;
    }

    static Path path(TrackGraph graph, List<TrackEdge> edges, Point first, Point last) {
        var ranges = new java.util.LinkedHashMap<TrackEdge, Range>();
        double length = 0;
        for (int i = 0; i < edges.size(); i++) {
            var edge = edges.get(i);
            double from = i == 0 ? first.distance() : 0;
            double to = i + 1 == edges.size() ? last.distance() : edge.getLength();
            if (to - from <= EPSILON) {
                continue;
            }
            if (ranges.putIfAbsent(edge, new Range(edge, from, to, length)) != null) {
                return null;
            }
            length += to - from;
        }
        return length <= EPSILON ? null : new Path(graph, Map.copyOf(ranges), length, first, last, graph.getChecksum());
    }

    static boolean sameRailSystem(TrackEdge first, TrackEdge next) {
        return net.createtraincontrol.train.MonorailPower.isMonorail(first) == net.createtraincontrol.train.MonorailPower.isMonorail(next);
    }

    static List<TrackEdge> edges(Path path) {
        return path.ranges().values().stream().sorted(Comparator.comparingDouble(Range::offset)).map(Range::edge).toList();
    }

    static Path reverse(Path path) {
        var graph = path.graph();
        var reversed = new ArrayList<TrackEdge>();
        for (var edge : edges(path).reversed()) {
            var back = graph.getConnectionsFrom(edge.node2).get(edge.node1);
            if (back == null) {
                return null;
            }
            reversed.add(back);
        }
        var a = reversed.getFirst();
        var b = reversed.getLast();
        return path(graph, reversed, new Point(a, a.getLength() - path.exit().distance()),
            new Point(b, b.getLength() - path.entry().distance()));
    }

    static Ends train(Train train, long tick) {
        if (train.graph == null || train.carriages.isEmpty() || train.derailed) {
            return new Ends(null, null, tick);
        }
        var first = train.carriages.getFirst().getLeadingPoint();
        var last = train.carriages.getLast().getTrailingPoint();
        boolean backwards = train.speed < -EPSILON || Math.abs(train.speed) <= EPSILON && train.navigation.destinationBehindTrain;
        return new Ends(point(train.graph, backwards ? last : first, backwards), point(train.graph, backwards ? first : last, backwards), tick);
    }

    private static Point point(TrackGraph graph, TravellingPoint point, boolean backwards) {
        if (point.edge == null || point.edge.isInterDimensional()) {
            return null;
        }
        if (!backwards) {
            return new Point(point.edge, point.position);
        }
        TrackEdge back = graph.getConnectionsFrom(point.edge.node2).get(point.edge.node1);
        return back == null ? null : new Point(back, back.getLength() - point.position);
    }

    /** Read the switches already chosen by Create without moving the train or consuming its navigation path. */
    static Path runningPath(Train train, Point head, List<Point> targets) {
        if (head == null || targets.isEmpty()) {
            return null;
        }
        var choices = train.navigation.controlSignalScout();
        var edges = new ArrayList<TrackEdge>();
        var visited = new HashSet<TrackEdge>();
        TrackEdge edge = head.edge();
        while (edge != null && edges.size() < 4096 && visited.add(edge)) {
            edges.add(edge);
            for (var target : targets) {
                if (target.edge() == edge && (edge != head.edge() || target.distance() > head.distance() + EPSILON)) {
                    return path(train.graph, edges, head, target);
                }
            }
            var current = edge;
            var options = train.graph.getConnectionsFrom(edge.node2).entrySet().stream().filter(option ->
                option.getKey() != current.node1 && !option.getValue().isInterDimensional() && current.canTravelTo(option.getValue())).toList();
            var next = options.isEmpty() ? null : options.size() == 1 ? options.getFirst()
                : choices.apply(train.graph, Pair.of(true, options));
            edge = next == null ? null : next.getValue();
        }
        return null;
    }

    static Map<String, Path> resolve(Collection<RailServiceConfig.Section> sections) {
        if (sections.isEmpty()) {
            return Map.of();
        }
        Map<ResourceLocation, List<Straight>> tracks = new HashMap<>();
        Set<ResourceLocation> dimensions = new HashSet<>();
        sections.forEach(section -> dimensions.add(section.dimension()));
        for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var location : graph.getNodes()) {
                var dimension = location.getDimension().location();
                if (!dimensions.contains(dimension)) {
                    continue;
                }
                for (TrackEdge edge : graph.getConnectionsFrom(graph.locateNode(location)).values()) {
                    if (!edge.isInterDimensional() && !edge.isTurn()) {
                        Vec3 from = edge.getPosition(null, 0);
                        tracks.computeIfAbsent(dimension, ignored -> new ArrayList<>())
                            .add(new Straight(graph, edge, from, edge.getPosition(null, 1).subtract(from)));
                    }
                }
            }
        }
        var paths = new HashMap<String, Path>();
        for (var section : sections) {
            Path path = resolve(section, tracks.getOrDefault(section.dimension(), List.of()));
            if (path != null) {
                paths.put(section.key(), path);
            }
        }
        return Map.copyOf(paths);
    }

    private static Located locate(RailServiceConfig.Anchor anchor, List<Straight> tracks) {
        Vec3 center = Vec3.atBottomCenterOf(anchor.pos());
        Vec3 heading = Vec3.atLowerCornerOf(anchor.facing().getNormal());
        Located best = null;
        boolean ambiguous = false;
        for (Straight candidate : tracks) {
            Vec3 delta = candidate.delta();
            if (delta.lengthSqr() < EPSILON || delta.multiply(1, 0, 1).normalize().dot(heading) < .65) {
                continue;
            }
            double t = Math.clamp(center.subtract(candidate.from()).dot(delta) / delta.lengthSqr(), 0, 1);
            Vec3 difference = center.subtract(candidate.from().add(delta.scale(t)));
            double error = difference.horizontalDistanceSqr();
            if (error > .065 || Math.abs(difference.y) > .65) {
                continue;
            }
            error += difference.y * difference.y;
            if (best == null || error + EPSILON < best.error()) {
                best = new Located(candidate.graph(), new Point(candidate.edge(), t * candidate.edge().getLength()), error);
                ambiguous = false;
            } else if (Math.abs(error - best.error()) <= EPSILON) {
                ambiguous = true;
            }
        }
        return ambiguous ? null : best;
    }

    private static Path resolve(RailServiceConfig.Section section, List<Straight> tracks) {
        var anchors = new ArrayList<Located>();
        for (var anchor : section.anchors()) {
            var located = locate(anchor, tracks);
            if (located == null || !anchors.isEmpty() && located.graph() != anchors.getFirst().graph()) {
                return null;
            }
            anchors.add(located);
        }
        TrackGraph graph = anchors.getFirst().graph();
        var ranges = new HashMap<TrackEdge, Range>();
        double offset = 0;
        for (int index = 1; index < anchors.size(); index++) {
            Point first = anchors.get(index - 1).point();
            Point last = anchors.get(index).point();
            List<TrackEdge> path = unique(graph, first, last);
            if (path.isEmpty()) {
                return null;
            }
            for (int i = 0; i < path.size(); i++) {
                TrackEdge edge = path.get(i);
                double from = i == 0 ? first.distance() : 0;
                double to = i == path.size() - 1 ? last.distance() : edge.getLength();
                if (to - from <= EPSILON) {
                    continue;
                }
                Range prior = ranges.get(edge);
                if (prior != null && (i != 0 || Math.abs(prior.to() - from) > EPSILON || Math.abs(prior.offset() + prior.to() - prior.from() - offset) > EPSILON)) {
                    return null;
                }
                ranges.put(edge, prior == null ? new Range(edge, from, to, offset) : new Range(edge, prior.from(), to, prior.offset()));
                offset += to - from;
            }
        }
        return offset < EPSILON ? null : new Path(graph, Map.copyOf(ranges), offset,
            anchors.getFirst().point(), anchors.getLast().point(), graph.getChecksum());
    }

    static boolean joins(Path first, Path second) {
        var a = first.exit();
        var b = second.entry();
        if (first.graph() != second.graph()) {
            return false;
        }
        if (a.edge() == b.edge()) {
            return Math.abs(b.distance() - a.distance()) < .05;
        }
        return a.edge().node2 == b.edge().node1 && a.edge().canTravelTo(b.edge())
            && a.edge().getLength() - a.distance() < .05 && b.distance() < .05;
    }

    static boolean opposite(Path forward, Path reverse) {
        if (forward == null || reverse == null || forward.graph() != reverse.graph() || forward.ranges().size() != reverse.ranges().size()) {
            return false;
        }
        for (var range : forward.ranges().values()) {
            var edge = range.edge();
            var back = forward.graph().getConnectionsFrom(edge.node2).get(edge.node1);
            var other = back == null ? null : reverse.ranges().get(back);
            if (other == null || Math.abs(edge.getLength() - range.to() - other.from()) > .05
                    || Math.abs(edge.getLength() - range.from() - other.to()) > .05) {
                return false;
            }
        }
        return true;
    }

    static boolean follows(Train train, Point point, Path through, Path exit, Path approach) {
        if (point == null || train.navigation.destination == null || train.graph != approach.graph()
                || !joins(approach, through) || !joins(through, exit)) {
            return false;
        }
        var path = new ArrayList<TrackEdge>();
        for (Path segment : List.of(approach, through, exit)) {
            for (var range : segment.ranges().values().stream().sorted(java.util.Comparator.comparingDouble(Range::offset)).toList()) {
                if (path.isEmpty() || path.getLast() != range.edge()) {
                    path.add(range.edge());
                }
            }
        }
        int start = path.indexOf(point.edge());
        if (start < 0 || path.size() - start > 128) {
            return false;
        }
        // The scout selects from a private copy of Create's chosen switches.
        var choose = train.navigation.controlSignalScout();
        for (int index = start + 1; index < path.size(); index++) {
            var edge = path.get(index - 1);
            var options = train.graph.getConnectionsFrom(edge.node2).entrySet().stream().filter(option -> option.getKey() != edge.node1
                && edge.canTravelTo(option.getValue())).toList();
            if (options.isEmpty()) {
                return false;
            }
            var picked = options.size() == 1 ? options.getFirst() : choose.apply(train.graph, Pair.of(true, options));
            if (picked.getValue() != path.get(index)) {
                return false;
            }
        }
        return true;
    }

    static List<TrackEdge> unique(TrackGraph graph, Point first, Point last) {
        if (first.edge() == last.edge()) {
            return last.distance() > first.distance() ? List.of(first.edge()) : List.of();
        }
        var path = search(graph, first.edge(), last.edge());
        if (path.isEmpty()) {
            return path;
        }
        var indices = new HashMap<TrackEdge, Integer>();
        for (int i = 0; i < path.size(); i++) {
            indices.put(path.get(i), i);
        }
        // Walk backward from every possible point where a detour could rejoin the path.
        // Process the latest exits first, and visit each off-path edge only once.
        var visited = new HashSet<TrackEdge>();
        var queue = new ArrayDeque<TrackEdge>();
        for (int exit = path.size() - 1; exit > 0; exit--) {
            queue.add(path.get(exit));
            while (!queue.isEmpty()) {
                var step = queue.removeFirst();
                for (var backward : graph.getConnectionsFrom(step.node1).values()) {
                    var incoming = graph.getConnectionsFrom(backward.node2).get(step.node1);
                    if (incoming == null || incoming.isInterDimensional() || !incoming.canTravelTo(step)) {
                        continue;
                    }
                    Integer index = indices.get(incoming);
                    if (index != null) {
                        if (index < exit && (index + 1 != exit || step != path.get(exit))) {
                            return List.of();
                        }
                    } else if (visited.add(incoming)) {
                        queue.addLast(incoming);
                    }
                }
            }
        }
        return path;
    }

    private static List<TrackEdge> search(TrackGraph graph, TrackEdge start, TrackEdge target) {
        var queue = new ArrayDeque<TrackEdge>();
        var previous = new HashMap<TrackEdge, TrackEdge>();
        queue.add(start);
        previous.put(start, null);
        while (!queue.isEmpty()) {
            TrackEdge edge = queue.remove();
            if (edge == target) {
                var path = new ArrayList<TrackEdge>();
                for (TrackEdge step = edge; step != null; step = previous.get(step)) {
                    path.add(step);
                }
                return path.reversed();
            }
            for (TrackEdge next : graph.getConnectionsFrom(edge.node2).values()) {
                if (!next.isInterDimensional() && edge.canTravelTo(next) && !previous.containsKey(next)) {
                    previous.put(next, edge);
                    queue.add(next);
                }
            }
        }
        return List.of();
    }
}
