package net.createtraincontrol.train.dispatch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.world.phys.Vec3;

/** Builds station schematics from the actual rails, including connections to nearby paths and platforms. */
final class StationTrackDiagram {
    private static final double EPSILON = .001;
    private static final int CONNECTOR_LENGTH = 96;
    private static final int CONNECTOR_SEARCH = 192;
    private static final double STATION_TAIL = 8;
    private static final double MIN_LANE_SPACING = .75;
    private static final double STATION_APPROACH = 96;
    private static final double MAX_STRAIGHT_OFFSET = 32;

    record Layout(List<RailDiagram.Placement> tracks, List<RailDiagram.PlatformSite> platforms,
                  Map<UUID, RailDiagram.Position> stops) { }

    private record Span(double from, double to) { }
    private record Rail(TrackGraph graph, TrackEdge edge, List<Span> spans) {
        Vec3 point(double distance) {
            if (distance <= EPSILON) {
                return edge.node1.getLocation().getLocation();
            }
            if (distance >= edge.getLength() - EPSILON) {
                return edge.node2.getLocation().getLocation();
            }
            return edge.getPosition(graph, distance / edge.getLength());
        }
    }
    private record Stop(GlobalStation station, String column, Rail rail, double distance) { }
    private record Step(TrackEdge edge, Step prior, double length) { }
    private record Guide(Vec3 start, Vec3 direction, float a, float b, double from, double to, double length) {
        Guide(Vec3 start, Vec3 direction, float a, float b) {
            this(start, direction, a, b, 0, direction.horizontalDistance(), direction.horizontalDistance());
        }

        double column(double fraction) {
            double at = from + fraction * (to - from);
            // Only the first and last pieces of a curved interval can extend past its endpoints.
            if (from > EPSILON) {
                at = Math.max(from, at);
            }
            if (to < length - EPSILON) {
                at = Math.min(to, at);
            }
            return a + stationScale(at / length, length) * (b - a);
        }
    }
    private record Axis(Vec3 start, Vec3 direction) {
        Vec3 nearest(Vec3 point) {
            return start.add(direction.scale(point.subtract(start).dot(direction)));
        }
    }
    private record Extension(TrackGraph graph, TrackEdge edge, double until) { }
    private record Projection(double x, double lateral, Vec3 axis) { }
    private record Lane(TrackGraph graph, float level) { }
    private record Stroke(RailDiagram.Placement placement, TrackNode from, TrackNode to, RailDiagram.Position left, RailDiagram.Position right) {
        float rise() {
            return right.lane() - left.lane();
        }
    }

    private StationTrackDiagram() { }

    static Layout build(List<RailDiagram.Placement> paths, List<String> columns, Map<UUID, GlobalStation> stations,
                        Map<UUID, RailDiagram.StationName> names, RailDiagram.Topology topology, boolean required) {
        var railIndex = new LinkedHashMap<TrackEdge, Rail>();
        var bayKeys = new HashSet<String>();
        topology.turnbacks().forEach(bay -> {
            bayKeys.add(bay.arrival());
            bayKeys.add(bay.departure());
        });
        var bayNodes = new HashSet<TrackNode>();
        var otherNodes = new HashSet<TrackNode>();
        for (var path : paths) {
            var nodes = bayKeys.contains(path.key()) ? bayNodes : otherNodes;
            for (var edge : RailSectionGraph.edges(path.path())) {
                var range = path.path().ranges().get(edge);
                add(railIndex, path.path().graph(), edge, range.from(), range.to());
                if (range.from() <= EPSILON) {
                    nodes.add(edge.node1);
                }
                if (range.to() >= edge.getLength() - EPSILON) {
                    nodes.add(edge.node2);
                }
            }
        }
        bayNodes.removeAll(otherNodes);
        var sections = StationTrackPaths.sections(paths, columns);
        int registeredRails = railIndex.size();
        if (topology.meetings().isEmpty() && topology.switches().isEmpty()) {
            for (var path : StationTrackPaths.parallel(sections, stations, names)) {
                for (var edge : RailSectionGraph.edges(path)) {
                    var range = path.ranges().get(edge);
                    add(railIndex, path.graph(), edge, range.from(), range.to());
                }
            }
        }
        var stops = stops(railIndex, stations, names);
        var connectors = connectors(railIndex, stops, stations.keySet());
        if (!required && railIndex.size() == registeredRails && (topology.turnbacks().isEmpty() ? connectors.isEmpty()
                : connectors.keySet().stream().noneMatch(edge -> bayNodes.contains(edge.node1) || bayNodes.contains(edge.node2)))) {
            return null;
        }
        connectors.values().forEach(extension -> add(railIndex, extension.graph(), extension.edge(), 0, extension.until()));
        stops = stops(railIndex, stations, names);
        orientColumns(columns, stops);
        var guides = guides(columns, stops, railIndex, sections);
        if (guides.isEmpty()) {
            return null;
        }

        var levels = new ArrayList<Double>();
        for (var stop : stops) {
            levels.add(project(guides, stop.rail().point(stop.distance())).lateral());
        }
        for (var rail : railIndex.values()) {
            for (var span : rail.spans()) {
                var a = project(guides, rail.point(span.from()));
                var b = project(guides, rail.point(span.to()));
                // The ends of a turnout are interpolated between tracks. Only the running rails
                // and the platforms establish lanes of their own.
                if (Math.abs(a.lateral() - b.lateral()) < MIN_LANE_SPACING / 2) {
                    levels.add((a.lateral() + b.lateral()) / 2);
                }
            }
        }
        var lanes = lanes(levels);
        var placements = new ArrayList<RailDiagram.Placement>();
        for (var rail : railIndex.values()) {
            for (var span : merge(rail.spans())) {
                var edge = rail.edge();
                var from = new RailSectionGraph.Point(edge, span.from());
                var to = new RailSectionGraph.Point(edge, span.to());
                var path = RailSectionGraph.path(rail.graph(), List.of(edge), from, to);
                if (path == null) {
                    continue;
                }
                var knots = new ArrayList<RailDiagram.Knot>();
                var first = position(guides, lanes, rail.point(span.from()));
                var last = position(guides, lanes, rail.point(span.to()));
                knots.add(new RailDiagram.Knot(0, first));
                // Keep curves schematic. Sample a return curve only if its projected ends nearly coincide.
                if (edge.isTurn() && Math.abs(first.x() - last.x()) < .02 && Math.abs(first.lane() - last.lane()) < .1) {
                    for (int i = 1; i < 4; i++) {
                        double at = i * path.length() / 4;
                        knots.add(new RailDiagram.Knot(at, position(guides, lanes, rail.point(span.from() + at))));
                    }
                }
                knots.add(new RailDiagram.Knot(path.length(), last));
                var placement = new RailDiagram.Placement("rail/" + placements.size(), path, first.x(), last.x(), 0, last.x() >= first.x(),
                    true, new RailDiagram.Branch(knots), 0);
                placements.add(placement);
            }
        }

        boolean longRoute = sections.values().stream().anyMatch(path -> path.length() >= 2 * STATION_APPROACH);
        if (longRoute) {
            alignTurnouts(placements);
        }
        var runs = longRoute ? horizontalRuns(placements) : Map.<Lane, List<Span>>of();
        var byEdge = new HashMap<TrackEdge, List<RailDiagram.Placement>>();
        for (var placement : placements) {
            byEdge.computeIfAbsent(placement.path().entry().edge(), unused -> new ArrayList<>()).add(placement);
        }
        var platforms = new ArrayList<RailDiagram.PlatformSite>();
        var marks = new HashMap<UUID, RailDiagram.Position>();
        for (var stop : stops) {
            // Use the same curve interpolation as the signal and train markers.
            var at = new RailSectionGraph.Point(stop.rail().edge(), stop.distance());
            for (var placement : byEdge.getOrDefault(at.edge(), List.of())) {
                double progress = placement.path().progress(at);
                if (progress < 0) {
                    continue;
                }
                var point = placement.position(progress);
                marks.put(stop.station().id, point);
                boolean reversal = topology.reversals().contains(stop.station().id)
                    || topology.turnbacks().stream().anyMatch(track -> track.platform().equals(stop.station().id));
                if (!topology.passOnly().contains(stop.station().id)) {
                    var knots = placement.branch().knots();
                    var run = runs.getOrDefault(new Lane(placement.path().graph(), point.lane()), List.of()).stream()
                        .filter(span -> point.x() >= span.from() && point.x() <= span.to()).findFirst().orElse(null);
                    // A station block may be on a very short edge between graph nodes. Extend its
                    // band along the visible level track so it is still legible on a long route.
                    if (run == null) {
                        var positions = knots.stream().mapToDouble(knot -> knot.position().x()).summaryStatistics();
                        run = new Span(positions.getMin(), positions.getMax());
                    }
                    float left = Math.max(point.x() - .12f, (float) run.from());
                    float right = Math.min(point.x() + .12f, (float) run.to());
                    if (right > left) {
                        var world = stop.rail().point(stop.distance());
                        var axis = project(guides, world).axis();
                        var tangent = at.edge().getDirectionAt(at.distance());
                        double along = tangent.x * axis.x + tangent.z * axis.z;
                        var forward = Math.abs(along) < EPSILON ? axis : tangent.scale(along < 0 ? -1 : 1);
                        platforms.add(new RailDiagram.PlatformSite(new DispatchDiagram.Platform(left, right, point.lane(), stop.column(), reversal),
                            stop.station().id, forward));
                    }
                }
                break;
            }
        }
        return new Layout(List.copyOf(placements), List.copyOf(platforms), Map.copyOf(marks));
    }

    /** Collapse consecutive offsets of the same rail into one diagonal, keeping the real split and stop points. */
    private static void alignTurnouts(List<RailDiagram.Placement> placements) {
        var strokes = new ArrayList<Stroke>();
        var successors = new HashMap<TrackNode, List<Stroke>>();
        for (var placement : placements) {
            var path = placement.path();
            var edge = path.entry().edge();
            if (placement.branch().knots().size() != 2 || Math.abs(placement.start() - placement.end()) < 1e-6
                    || edge.getEdgeData().getPoints().stream().anyMatch(GlobalStation.class::isInstance)) {
                continue;
            }
            var a = path.entry().distance() <= EPSILON ? edge.node1 : null;
            var b = path.exit().distance() >= edge.getLength() - EPSILON ? edge.node2 : null;
            var stroke = placement.outbound() ? new Stroke(placement, a, b, placement.position(0), placement.position(1))
                : new Stroke(placement, b, a, placement.position(1), placement.position(0));
            strokes.add(stroke);
            if (stroke.from() != null) {
                successors.computeIfAbsent(stroke.from(), unused -> new ArrayList<>()).add(stroke);
            }
        }
        strokes.sort(Comparator.comparingDouble(stroke -> stroke.left().x()));
        var replacements = new HashMap<RailDiagram.Placement, RailDiagram.Placement>();
        for (var first : strokes) {
            if (Math.abs(first.rise()) < EPSILON || replacements.containsKey(first.placement())) {
                continue;
            }
            var chain = new ArrayList<Stroke>();
            chain.add(first);
            int lastRise = 0;
            for (var last = first; last.to() != null && last.placement().path().graph().getConnectionsFrom(last.to()).size() == 2;) {
                var candidates = successors.getOrDefault(last.to(), List.of());
                if (candidates.size() != 1) {
                    break;
                }
                var next = candidates.getFirst();
                if (!next.left().equals(last.right()) || next.right().x() - first.left().x() > .65f
                        || next.rise() * first.rise() < -EPSILON || replacements.containsKey(next.placement())) {
                    break;
                }
                chain.add(next);
                if (Math.abs(next.rise()) >= EPSILON) {
                    lastRise = chain.size() - 1;
                }
                last = next;
            }
            if (lastRise == 0) {
                continue;
            }
            var end = chain.get(lastRise).right();
            float slope = (end.lane() - first.left().lane()) / (end.x() - first.left().x());
            for (var stroke : chain.subList(0, lastRise + 1)) {
                var placement = stroke.placement();
                var a = new RailDiagram.Position(placement.start(), first.left().lane() + (placement.start() - first.left().x()) * slope);
                var b = new RailDiagram.Position(placement.end(), first.left().lane() + (placement.end() - first.left().x()) * slope);
                a = a.x() == first.left().x() ? first.left() : a.x() == end.x() ? end : a;
                b = b.x() == first.left().x() ? first.left() : b.x() == end.x() ? end : b;
                var branch = new RailDiagram.Branch(List.of(new RailDiagram.Knot(0, a), new RailDiagram.Knot(placement.path().length(), b)));
                replacements.put(placement, new RailDiagram.Placement(placement.key(), placement.path(), placement.start(), placement.end(),
                    placement.lane(), placement.outbound(), placement.drawn(), branch, 0));
            }
        }
        placements.replaceAll(placement -> replacements.getOrDefault(placement, placement));
    }

    private static Map<Lane, List<Span>> horizontalRuns(List<RailDiagram.Placement> placements) {
        var runs = new HashMap<Lane, List<Span>>();
        for (var placement : placements) {
            var knots = placement.branch().knots();
            float lane = knots.getFirst().position().lane();
            if (knots.stream().allMatch(knot -> knot.position().lane() == lane)) {
                float from = Math.min(placement.start(), placement.end());
                float to = Math.max(placement.start(), placement.end());
                runs.computeIfAbsent(new Lane(placement.path().graph(), lane), unused -> new ArrayList<>()).add(new Span(from, to));
            }
        }
        runs.replaceAll((lane, spans) -> merge(spans));
        return runs;
    }

    private static void add(Map<TrackEdge, Rail> rails, TrackGraph graph, TrackEdge edge, double from, double to) {
        var reverse = graph.getConnectionsFrom(edge.node2).get(edge.node1);
        var rail = rails.get(reverse);
        if (rail != null && !rail.spans().isEmpty()) {
            rail.spans().add(new Span(edge.getLength() - to, edge.getLength() - from));
            return;
        }
        rail = rails.computeIfAbsent(edge, key -> new Rail(graph, key, new ArrayList<>()));
        rail.spans().add(new Span(from, to));
    }

    private static List<Span> merge(List<Span> spans) {
        var result = new ArrayList<Span>();
        for (var span : spans.stream().sorted(Comparator.comparingDouble(Span::from)).toList()) {
            if (!result.isEmpty() && span.from() <= result.getLast().to() + EPSILON) {
                var previous = result.removeLast();
                result.add(new Span(previous.from(), Math.max(previous.to(), span.to())));
            } else {
                result.add(span);
            }
        }
        return result;
    }

    private static List<Stop> stops(Map<TrackEdge, Rail> rails, Map<UUID, GlobalStation> stations, Map<UUID, RailDiagram.StationName> names) {
        var stops = new LinkedHashMap<UUID, Stop>();
        for (var rail : rails.values()) {
            for (var point : rail.edge().getEdgeData().getPoints()) {
                if (!(point instanceof GlobalStation station) || !stations.containsKey(station.id)) {
                    continue;
                }
                double at = station.getLocationOn(rail.edge());
                if (rail.spans().stream().anyMatch(span -> at >= span.from() - EPSILON && at <= span.to() + EPSILON)) {
                    String column = names.containsKey(station.id) ? names.get(station.id).key() : station.name;
                    stops.putIfAbsent(station.id, new Stop(station, column, rail, at));
                }
            }
        }
        return List.copyOf(stops.values());
    }

    /** The longest direction of the diagram reads eastwards or southwards, even for a reversed timetable. */
    private static void orientColumns(List<String> columns, List<Stop> stops) {
        Vec3 first = null;
        Vec3 last = null;
        for (String column : columns) {
            var locations = stops.stream().filter(stop -> stop.column().equals(column)).toList();
            if (locations.isEmpty()) {
                continue;
            }
            Vec3 total = Vec3.ZERO;
            for (var stop : locations) {
                total = total.add(stop.rail().point(stop.distance()));
            }
            last = total.scale(1d / locations.size());
            if (first == null) {
                first = last;
            }
        }
        if (first != null) {
            Vec3 direction = last.subtract(first);
            double axis = Math.abs(direction.x) >= Math.abs(direction.z) ? direction.x : direction.z;
            if (axis < 0) {
                java.util.Collections.reverse(columns);
            }
        }
    }

    private static List<Guide> guides(List<String> columns, List<Stop> stops, Map<TrackEdge, Rail> rails,
                                      Map<StationTrackPaths.Stations, RailSectionGraph.Path> sections) {
        var totals = new HashMap<String, Vec3>();
        var counts = new HashMap<String, Integer>();
        for (var stop : stops) {
            totals.merge(stop.column(), stop.rail().point(stop.distance()), Vec3::add);
            counts.merge(stop.column(), 1, Integer::sum);
        }
        var anchors = new LinkedHashMap<Integer, Vec3>();
        var radii = new HashMap<Integer, Double>();
        for (int i = 0; i < columns.size(); i++) {
            String column = columns.get(i);
            if (!totals.containsKey(column)) {
                continue;
            }
            var center = totals.get(column).scale(1d / counts.get(column));
            anchors.put(i, center);
            radii.put(i, stops.stream().filter(stop -> stop.column().equals(column))
                .mapToDouble(stop -> stop.rail().point(stop.distance()).distanceTo(center)).max().orElse(0));
        }
        if (anchors.size() < 2) {
            return singleStationGuide(rails);
        }
        var guides = new ArrayList<Guide>();
        var points = new ArrayList<>(anchors.entrySet());
        var reference = new RailSectionGraph.Path[points.size() - 1];
        var axes = new Axis[reference.length];
        for (int i = 0; i < reference.length; i++) {
            var start = points.get(i);
            var end = points.get(i + 1);
            var first = columns.get(start.getKey());
            var last = columns.get(end.getKey());
            var path = sections.get(new StationTrackPaths.Stations(first, last));
            if (path == null) {
                var reverse = sections.get(new StationTrackPaths.Stations(last, first));
                path = reverse == null ? null : RailSectionGraph.reverse(reverse);
            }
            reference[i] = path;
            var axis = straightAxis(path, end.getValue().subtract(start.getValue()));
            var prior = i == 0 ? null : axes[i - 1];
            // Keep one datum through consecutive straight sections, including staggered platforms.
            axes[i] = axis != null && prior != null && axis.direction().dot(prior.direction()) > .99999
                    && prior.nearest(axis.start()).subtract(axis.start()).horizontalDistanceSqr() < MAX_STRAIGHT_OFFSET * MAX_STRAIGHT_OFFSET
                ? prior : axis;
        }
        Vec3 previous = points.getFirst().getValue();
        for (int i = 1; i < points.size(); i++) {
            int a = points.get(i - 1).getKey(), b = points.get(i).getKey();
            var current = points.get(i);
            Vec3 center = current.getValue();
            var path = reference[i - 1];
            var axis = axes[i - 1];
            if (axis != null) {
                var start = axis.nearest(previous);
                var end = axis.nearest(center);
                guides.add(new Guide(start, end.subtract(start), a, b));
                previous = center;
                continue;
            }
            if (path != null && path.length() >= 2 * STATION_APPROACH) {
                // A long bend follows the actual running track. Measuring all offsets from a
                // single chord through the bend would turn its geographic curve into extra lanes.
                var before = i >= 2 ? axes[i - 2] : null;
                var after = i < axes.length ? axes[i] : null;
                var samples = StationTrackPaths.samples(path).stream().map(sample -> new StationTrackPaths.Sample(sample.distance(),
                    align(align(sample.point(), before, sample.distance()), after, path.length() - sample.distance()))).toList();
                for (int step = 1; step < samples.size(); step++) {
                    var start = samples.get(step - 1);
                    var end = samples.get(step);
                    var direction = end.point().subtract(start.point());
                    if (direction.horizontalDistanceSqr() > EPSILON) {
                        guides.add(new Guide(start.point(), direction, a, b, start.distance(), end.distance(), path.length()));
                    }
                }
                previous = center;
                continue;
            }
            if (i + 1 < points.size()) {
                // An extra platform on just one side moves the station centroid, not the main line.
                Vec3 before = points.get(i - 1).getValue();
                Vec3 chord = points.get(i + 1).getValue().subtract(before);
                if (chord.lengthSqr() > EPSILON) {
                    double along = center.subtract(before).dot(chord) / chord.lengthSqr();
                    Vec3 projected = before.add(chord.scale(Math.clamp(along, 0, 1)));
                    if (along > 0 && along < 1 && projected.distanceTo(center) <= radii.get(current.getKey()) + 2) {
                        center = projected;
                    }
                }
            }
            if (previous.distanceToSqr(center) > EPSILON) {
                guides.add(new Guide(previous, center.subtract(previous), points.get(i - 1).getKey(), current.getKey()));
            }
            previous = center;
        }
        return guides;
    }

    private static Vec3 align(Vec3 point, Axis axis, double distance) {
        if (axis == null || distance >= 3 * STATION_APPROACH) {
            return point;
        }
        var projection = axis.nearest(point);
        var shift = projection.subtract(point).multiply(1, 0, 1);
        if (shift.horizontalDistanceSqr() > MAX_STRAIGHT_OFFSET * MAX_STRAIGHT_OFFSET) {
            return point;
        }
        // The straight and curved intervals share an axis across the station throat. Fade
        // back to the actual running track beyond the throat, before the bend itself.
        double blend = Math.clamp(3 - distance / STATION_APPROACH, 0, 1);
        return point.add(shift.scale(blend));
    }

    private static Axis straightAxis(RailSectionGraph.Path path, Vec3 heading) {
        if (path == null || heading.horizontalDistance() < 2 * STATION_APPROACH) {
            return null;
        }
        var ranges = path.ranges().values();
        var longest = ranges.stream().max(Comparator.comparingDouble(range -> range.to() - range.from())).orElseThrow();
        var center = position(path, longest, (longest.from() + longest.to()) / 2);
        var direction = position(path, longest, longest.to()).subtract(position(path, longest, longest.from())).multiply(1, 0, 1).normalize();
        if (direction.dot(heading) < 0) {
            direction = direction.reverse();
        }
        var axis = new Axis(center, direction);
        if (direction.dot(heading.multiply(1, 0, 1).normalize()) < .98 || ranges.stream().anyMatch(range -> {
            for (double at : new double[] {range.from(), (range.from() + range.to()) / 2, range.to()}) {
                var point = position(path, range, at);
                if (axis.nearest(point).subtract(point).horizontalDistanceSqr() > MAX_STRAIGHT_OFFSET * MAX_STRAIGHT_OFFSET) {
                    return true;
                }
            }
            return false;
        })) {
            return null;
        }
        return axis;
    }

    private static Vec3 position(RailSectionGraph.Path path, RailSectionGraph.Range range, double distance) {
        return range.edge().getPosition(path.graph(), distance / range.edge().getLength());
    }

    private static List<Guide> singleStationGuide(Map<TrackEdge, Rail> rails) {
        var points = new ArrayList<Vec3>();
        for (var rail : rails.values()) {
            for (var span : rail.spans()) {
                points.add(rail.point(span.from()));
                points.add(rail.point(span.to()));
            }
        }
        if (points.isEmpty()) {
            return List.of();
        }
        var x = Comparator.comparingDouble((Vec3 point) -> point.x);
        var z = Comparator.comparingDouble((Vec3 point) -> point.z);
        var a = points.stream().min(x).orElseThrow();
        var b = points.stream().max(x).orElseThrow();
        var c = points.stream().min(z).orElseThrow();
        var d = points.stream().max(z).orElseThrow();
        if (d.z - c.z > b.x - a.x) {
            a = c;
            b = d;
        }
        return a.distanceToSqr(b) > EPSILON ? List.of(new Guide(a, b.subtract(a), -.42f, .42f)) : List.of();
    }

    private static Projection project(List<Guide> guides, Vec3 point) {
        double best = Double.POSITIVE_INFINITY;
        Projection result = null;
        for (var guide : guides) {
            var direction = guide.direction();
            var delta = point.subtract(guide.start());
            double t = delta.dot(direction) / direction.lengthSqr();
            double error = delta.subtract(direction.scale(Math.clamp(t, 0, 1))).lengthSqr();
            if (error >= best) {
                continue;
            }
            best = error;
            var right = new Vec3(-direction.z, 0, direction.x).normalize();
            double x = Math.clamp(guide.column(t), guides.getFirst().a() - .45, guides.getLast().b() + .45);
            result = new Projection(x, delta.dot(right), direction);
        }
        return result;
    }

    /** Give station approaches room for their turnouts on diagrams of kilometre-long intervals. */
    private static double stationScale(double fraction, double length) {
        double approach = STATION_APPROACH / length;
        double width = .22;
        if (approach >= width) {
            return fraction;
        }
        if (fraction <= approach) {
            return fraction / approach * width;
        }
        if (fraction >= 1 - approach) {
            return 1 - (1 - fraction) / approach * width;
        }
        return width + (fraction - approach) * (1 - 2 * width) / (1 - 2 * approach);
    }

    /** Pack widely spaced platforms without losing their order. A switch can freely lie between two lanes. */
    private static List<Double> lanes(List<Double> positions) {
        var levels = new ArrayList<Double>();
        for (double position : positions.stream().sorted().toList()) {
            if (levels.isEmpty() || position - levels.getLast() >= MIN_LANE_SPACING) {
                levels.add(position);
            }
        }
        return levels;
    }

    private static RailDiagram.Position position(List<Guide> guides, List<Double> lanes, Vec3 point) {
        var projected = project(guides, point);
        double lateral = projected.lateral();
        float lane = 0;
        if (lanes.size() > 1) {
            int upper = 1;
            while (upper < lanes.size() - 1 && lanes.get(upper) < lateral) {
                upper++;
            }
            double low = lanes.get(upper - 1);
            double high = lanes.get(upper);
            if (Math.abs(lateral - low) < MIN_LANE_SPACING / 2) {
                lateral = low;
            } else if (Math.abs(lateral - high) < MIN_LANE_SPACING / 2) {
                lateral = high;
            }
            lane = (float) (upper - 1 + Math.clamp((lateral - low) / (high - low), 0, 1));
            lane *= Math.min(1f, (DispatchDiagram.PHYSICAL_LANES - 1f) / (lanes.size() - 1));
        }
        return new RailDiagram.Position((float) projected.x(), lane);
    }

    private static Map<TrackEdge, Extension> connectors(Map<TrackEdge, Rail> rails, List<Stop> stops, Set<UUID> stations) {
        var approaches = new LinkedHashMap<TrackNode, List<TrackEdge>>();
        var graphs = new HashMap<TrackNode, TrackGraph>();
        for (var rail : List.copyOf(rails.values())) {
            var edge = rail.edge();
            var back = rail.graph().getConnectionsFrom(edge.node2).get(edge.node1);
            if (back != null && rail.spans().stream().anyMatch(span -> span.from() <= EPSILON)) {
                approaches.computeIfAbsent(edge.node1, unused -> new ArrayList<>()).add(back);
                graphs.put(edge.node1, rail.graph());
            }
            if (rail.spans().stream().anyMatch(span -> span.to() >= edge.getLength() - EPSILON)) {
                approaches.computeIfAbsent(edge.node2, unused -> new ArrayList<>()).add(edge);
                graphs.put(edge.node2, rail.graph());
            }
        }
        var stationPositions = stops.stream().map(stop -> stop.rail().point(stop.distance())).toList();
        var connectors = new LinkedHashMap<TrackEdge, Extension>();
        for (var entry : approaches.entrySet()) {
            var node = entry.getKey();
            var graph = graphs.get(node);
            if (graph.getConnectionsFrom(node).size() < 3 && graph.getConnectionsFrom(node).values().stream().allMatch(edge ->
                    rails.containsKey(edge) || rails.containsKey(graph.getConnectionsFrom(edge.node2).get(node)))) {
                continue;
            }
            if (stationPositions.stream().noneMatch(pos -> pos.distanceToSqr(node.getLocation().getLocation()) <= CONNECTOR_LENGTH * CONNECTOR_LENGTH)) {
                continue;
            }
            var queue = new ArrayDeque<Step>();
            var shortest = new HashMap<TrackEdge, Double>();
            for (var approach : entry.getValue()) {
                queue.add(new Step(approach, null, 0));
            }
            int visited = 0;
            while (!queue.isEmpty() && visited++ < CONNECTOR_SEARCH) {
                var current = queue.remove();
                var end = current.edge().node2;
                if (current.prior() != null) {
                    // A platform on a branch can be a destination even when it has no train assigned.
                    double spare = CONNECTOR_LENGTH - current.prior().length();
                    double lastPlatform = -1;
                    for (var point : current.edge().getEdgeData().getPoints()) {
                        if (point instanceof GlobalStation && stations.contains(point.id)) {
                            double at = point.getLocationOn(current.edge());
                            if (at <= spare) {
                                lastPlatform = Math.max(lastPlatform, at);
                            }
                        }
                    }
                    if (lastPlatform >= 0) {
                        boolean buffer = current.length() <= CONNECTOR_LENGTH
                            && graph.getConnectionsFrom(end).values().stream().noneMatch(next ->
                                !next.isInterDimensional() && current.edge().canTravelTo(next));
                        double until = buffer ? current.edge().getLength() : Math.min(current.edge().getLength(), Math.min(spare, lastPlatform + STATION_TAIL));
                        addConnector(connectors, graph, current, until);
                    }
                }
                if (current.prior() != null && approaches.containsKey(end)) {
                    if (end != node && current.length() <= CONNECTOR_LENGTH && approaches.get(end).stream().map(approach -> graph.getConnectionsFrom(end).get(approach.node1))
                            .anyMatch(next -> next != null && current.edge().canTravelTo(next))) {
                        addConnector(connectors, graph, current, current.edge().getLength());
                    }
                    continue;
                }
                if (current.length() >= CONNECTOR_LENGTH) {
                    continue;
                }
                for (var next : graph.getConnectionsFrom(end).values()) {
                    var reverse = graph.getConnectionsFrom(next.node2).get(end);
                    double length = current.length() + next.getLength();
                    if (next.isInterDimensional() || rails.containsKey(next) || rails.containsKey(reverse)
                            || !current.edge().canTravelTo(next) || shortest.getOrDefault(next, Double.POSITIVE_INFINITY) <= length) {
                        continue;
                    }
                    shortest.put(next, length);
                    queue.add(new Step(next, current, length));
                }
            }
        }
        return connectors;
    }

    private static void addConnector(Map<TrackEdge, Extension> connectors, TrackGraph graph, Step tail, double until) {
        for (var step = tail; step.prior() != null; step = step.prior()) {
            var edge = step.edge();
            var prior = connectors.get(edge);
            if (prior == null || until > prior.until()) {
                connectors.put(edge, new Extension(graph, edge, until));
            }
            until = step.prior().edge().getLength();
        }
    }
}
