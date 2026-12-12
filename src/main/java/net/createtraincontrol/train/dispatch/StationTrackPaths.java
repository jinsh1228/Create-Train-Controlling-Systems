package net.createtraincontrol.train.dispatch;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.world.phys.Vec3;

/** Finds additional physical tracks for the monitor between consecutive registered station groups. */
final class StationTrackPaths {
    private static final double MAX_DISTANCE_FROM_ROUTE = 96;

    record Stations(String first, String last) { }
    record Sample(double distance, Vec3 point) { }
    private record Platform(TrackGraph graph, List<RailSectionGraph.Point> sides) { }
    private record Chord(Vec3 from, Vec3 delta) {
        double distanceSquared(Vec3 point) {
            Vec3 local = point.subtract(from);
            double fraction = Math.clamp(local.dot(delta) / delta.lengthSqr(), 0, 1);
            return local.subtract(delta.scale(fraction)).lengthSqr();
        }
    }

    private StationTrackPaths() { }

    static Map<Stations, RailSectionGraph.Path> sections(List<RailDiagram.Placement> paths, List<String> columns) {
        var sections = new LinkedHashMap<Stations, RailSectionGraph.Path>();
        for (var placement : paths) {
            int first = (int) placement.start(), last = (int) placement.end();
            if (Math.abs(first - last) != 1) {
                continue;
            }
            var path = first < last ? placement.path() : RailSectionGraph.reverse(placement.path());
            if (path != null) {
                sections.merge(new Stations(columns.get(Math.min(first, last)), columns.get(Math.max(first, last))), path,
                    (a, b) -> a.length() <= b.length() ? a : b);
            }
        }
        return sections;
    }

    static List<RailSectionGraph.Path> parallel(Map<Stations, RailSectionGraph.Path> sections, Map<UUID, GlobalStation> stations,
                                                Map<UUID, RailDiagram.StationName> names) {
        if (sections.isEmpty() || names.isEmpty()) {
            return List.of();
        }
        var groups = new HashMap<String, List<UUID>>();
        names.forEach((id, name) -> groups.computeIfAbsent(name.key(), unused -> new ArrayList<>()).add(id));
        if (groups.values().stream().noneMatch(group -> group.size() > 1)) {
            return List.of();
        }
        var platforms = new HashMap<UUID, Platform>();
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var station : graph.getPoints(EdgePointType.STATION)) {
                if (stations.get(station.id) == station && station.edgeLocation != null) {
                    platforms.put(station.id, new Platform(graph, DispatchTracks.points(graph, station)));
                }
            }
        }
        var result = new ArrayList<RailSectionGraph.Path>();
        for (var section : sections.entrySet()) {
            var reference = section.getValue();
            var first = groups.getOrDefault(section.getKey().first(), List.of());
            var last = groups.getOrDefault(section.getKey().last(), List.of());
            if (first.isEmpty() || last.isEmpty() || first.size() == 1 && last.size() == 1) {
                continue;
            }
            var startSide = direction(reference.entry());
            var endSide = direction(reference.exit());
            var geometry = chords(reference);
            var from = points(first, platforms, startSide, geometry);
            var to = points(last, platforms, endSide, geometry);
            var stationEdges = new HashSet<TrackEdge>();
            from.keySet().forEach(point -> stationEdges.add(point.edge()));
            to.keySet().forEach(point -> stationEdges.add(point.edge()));
            var dimension = reference.entry().edge().node1.getLocation().getDimension();
            var nearby = new HashMap<TrackEdge, Boolean>();
            Predicate<TrackEdge> allowed = edge -> nearby.computeIfAbsent(edge, next -> !next.isInterDimensional()
                && next.node1.getLocation().getDimension().equals(dimension) && next.node2.getLocation().getDimension().equals(dimension)
                && RailSectionGraph.sameRailSystem(reference.entry().edge(), next)
                && (stationEdges.contains(next) || close(geometry, next.node1.getLocation().getLocation())
                    && close(geometry, next.node2.getLocation().getLocation())));
            // Find a route for each platform from either end. Including every platform pairing would
            // also select gratuitous crossovers where both tracks already have a direct connection.
            shortest(from, to, allowed, geometry, reference.length(), result);
        }
        return result;
    }

    private static Map<RailSectionGraph.Point, TrackGraph> points(List<UUID> ids, Map<UUID, Platform> platforms, Vec3 heading,
                                                                 List<Chord> geometry) {
        var result = new LinkedHashMap<RailSectionGraph.Point, TrackGraph>();
        for (UUID id : ids.stream().sorted().toList()) {
            var platform = platforms.get(id);
            if (platform != null) {
                for (var point : platform.sides()) {
                    if (direction(point).dot(heading) > .25 && close(geometry, at(platform.graph(), point.edge(), point.distance()))) {
                        result.put(point, platform.graph());
                    }
                }
            }
        }
        return result;
    }

    private static void shortest(Map<RailSectionGraph.Point, TrackGraph> from, Map<RailSectionGraph.Point, TrackGraph> to,
                                 Predicate<TrackEdge> allowed, List<Chord> geometry, double length, List<RailSectionGraph.Path> paths) {
        var incoming = new LinkedHashMap<RailSectionGraph.Point, RailSectionGraph.Path>();
        for (var start : from.entrySet()) {
            var graph = start.getValue();
            if (!allowed.test(start.getKey().edge())) {
                continue;
            }
            RailSectionGraph.Path outgoing = null;
            for (var target : to.entrySet()) {
                if (target.getValue() != graph || !allowed.test(target.getKey().edge())) {
                    continue;
                }
                var path = RailSectionGraph.shortest(graph, start.getKey(), target.getKey(), allowed);
                if (path != null && path.length() <= length * 1.25 + MAX_DISTANCE_FROM_ROUTE
                        && samples(path).stream().allMatch(point -> close(geometry, point.point()))) {
                    if (outgoing == null || path.length() < outgoing.length()) {
                        outgoing = path;
                    }
                    incoming.merge(target.getKey(), path, (a, b) -> a.length() <= b.length() ? a : b);
                }
            }
            if (outgoing != null) {
                paths.add(outgoing);
            }
        }
        incoming.values().stream().distinct().sorted(Comparator.comparingDouble(RailSectionGraph.Path::length)).forEach(paths::add);
    }

    private static Vec3 direction(RailSectionGraph.Point point) {
        return point.edge().getDirectionAt(point.distance()).multiply(1, 0, 1).normalize();
    }

    private static boolean close(List<Chord> chords, Vec3 point) {
        return chords.stream().anyMatch(chord -> chord.distanceSquared(point) <= MAX_DISTANCE_FROM_ROUTE * MAX_DISTANCE_FROM_ROUTE);
    }

    private static List<Chord> chords(RailSectionGraph.Path path) {
        var chords = new ArrayList<Chord>();
        var samples = samples(path);
        for (int i = 1; i < samples.size(); i++) {
            Vec3 from = samples.get(i - 1).point();
            Vec3 delta = samples.get(i).point().subtract(from);
            if (delta.lengthSqr() > 1e-6) {
                chords.add(new Chord(from, delta));
            }
        }
        return chords;
    }

    static List<Sample> samples(RailSectionGraph.Path path) {
        var samples = new ArrayList<Sample>();
        for (var edge : RailSectionGraph.edges(path)) {
            var range = path.ranges().get(edge);
            double length = range.to() - range.from();
            if (samples.isEmpty()) {
                samples.add(new Sample(0, at(path.graph(), edge, range.from())));
            }
            int steps = edge.isTurn() ? Math.clamp((int) Math.ceil(length / 8), 1, 24) : 1;
            for (int i = 1; i <= steps; i++) {
                double offset = length * i / steps;
                samples.add(new Sample(range.offset() + offset, at(path.graph(), edge, range.from() + offset)));
            }
        }
        return samples;
    }

    static Vec3 at(TrackGraph graph, TrackEdge edge, double distance) {
        return edge.getPosition(graph, distance / edge.getLength());
    }
}
