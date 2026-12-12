package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;

/** Compares the physical rail coverage of registered diagrams at the ends of each drawn track. */
final class DispatchContinuations {
    private static final double EPSILON = .001;

    record Exit(float x, float lane, boolean right, UUID route) { }
    private record Span(double from, double to) { }
    private record End(TrackGraph graph, TrackEdge edge, double distance, RailDiagram.Position point, boolean right) { }

    private DispatchContinuations() { }

    static List<Exit> find(List<RailDiagram.Placement> tracks, Map<UUID, List<RailDiagram.Placement>> otherRoutes) {
        if (otherRoutes.isEmpty()) {
            return List.of();
        }
        var ends = new LinkedHashSet<End>();
        var own = coverage(tracks, ends);
        var result = new LinkedHashSet<Exit>();
        otherRoutes.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(other -> {
            var target = coverage(other.getValue(), null);
            for (var end : ends) {
                if (connects(end, own, target)) {
                    result.add(new Exit(end.point().x(), end.point().lane(), end.right(), other.getKey()));
                }
            }
        });
        return result.stream().sorted(Comparator.comparingDouble(Exit::x).thenComparingDouble(Exit::lane)
            .thenComparing(Exit::route)).limit(DispatchDiagram.MAX_CONTINUATIONS).toList();
    }

    private static boolean connects(End end, Map<TrackEdge, List<Span>> own, Map<TrackEdge, List<Span>> target) {
        if (end.distance() < end.edge().getLength() - EPSILON) {
            return continues(target, end.edge(), end.distance()) && !continues(own, end.edge(), end.distance());
        }
        for (var next : end.graph().getConnectionsFrom(end.edge().node2).values()) {
            if (!next.isInterDimensional() && continues(target, next, 0) && !continues(own, next, 0)
                    && RailSectionGraph.sameRailSystem(end.edge(), next) && end.edge().canTravelTo(next)) {
                return true;
            }
        }
        return false;
    }

    private static boolean continues(Map<TrackEdge, List<Span>> tracks, TrackEdge edge, double distance) {
        return tracks.getOrDefault(edge, List.of()).stream().anyMatch(span -> span.from() <= distance + EPSILON && span.to() > distance + EPSILON);
    }

    private static Map<TrackEdge, List<Span>> coverage(List<RailDiagram.Placement> tracks, LinkedHashSet<End> ends) {
        var result = new HashMap<TrackEdge, List<Span>>();
        for (var placement : tracks) {
            if (!placement.drawn()) {
                continue;
            }
            var path = placement.path();
            var branch = placement.branch();
            double start = branch == null ? 0 : Math.max(0, branch.knots().getFirst().distance() - placement.offset());
            double end = branch == null ? path.length() : Math.min(path.length(), branch.knots().getLast().distance() - placement.offset());
            for (var range : path.ranges().values()) {
                double from = Math.max(range.from(), range.from() + start - range.offset());
                double to = Math.min(range.to(), range.from() + end - range.offset());
                if (to - from <= EPSILON) {
                    continue;
                }
                var edge = range.edge();
                var reverse = path.graph().getConnectionsFrom(edge.node2).get(edge.node1);
                result.computeIfAbsent(edge, unused -> new ArrayList<>()).add(new Span(from, to));
                if (reverse != null) {
                    result.computeIfAbsent(reverse, unused -> new ArrayList<>()).add(new Span(edge.getLength() - to, edge.getLength() - from));
                }
                if (ends == null) {
                    continue;
                }
                var a = placement.position((range.offset() + from - range.from()) / path.length());
                var b = placement.position((range.offset() + to - range.from()) / path.length());
                if (a != null && b != null && Math.abs(a.x() - b.x()) > 1e-5) {
                    ends.add(new End(path.graph(), edge, to, b, b.x() > a.x()));
                    if (reverse != null) {
                        ends.add(new End(path.graph(), reverse, edge.getLength() - from, a, a.x() > b.x()));
                    }
                }
            }
        }
        return result;
    }
}
